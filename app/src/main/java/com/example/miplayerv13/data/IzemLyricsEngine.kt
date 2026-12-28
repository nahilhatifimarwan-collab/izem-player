package com.example.miplayerv13.data

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import com.example.miplayerv13.components.EnhancedLrcParser
import com.example.miplayerv13.components.LyricLine
import com.example.miplayerv13.components.LyricWord
import com.example.miplayerv13.components.parseLrcText
import com.example.miplayerv13.components.splitBackingVocals
import com.example.miplayerv13.database.TrackEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

enum class IzemLyricsSourcePreference(val id: String) {
    AUTO("auto"),
    EMBEDDED("embedded"),
    TTML("ttml"),
    LYRICS_PLUS("lyricsplus"),
    LRCLIB("lrclib")
}

internal fun lyricsSourcePrefKeyForTrack(trackUri: String?): String {
    val clean = trackUri?.trim().orEmpty()
    return if (clean.isEmpty()) "lyrics_source_default" else "lyrics_source_track_${clean.hashCode()}"
}

internal fun parseLyricsSourcePreference(raw: String?): IzemLyricsSourcePreference =
    IzemLyricsSourcePreference.entries.firstOrNull { it.id.equals(raw?.trim(), ignoreCase = true) }
        ?: IzemLyricsSourcePreference.AUTO

/**
 * Motor multi-proveedor de letras sincronizadas para IZEM.
 * Cascada sin claves API (inspirada en la arquitectura de BitChord):
 * 1. Archivos locales (.ttml / .lrc) junto al audio (file:// y SAF DocumentFile)
 * 2. Caché estructurado JSON v6 (preserva palabras y sílabas exactas)
 * 3. BetterLyrics TTML (Apple Music / QQ Music word-by-word XML)
 * 4. LyricsPlus multi-mirror concurrente (Musixmatch / Apple / Spotify word-sync)
 * 5. LRCLIB (Enhanced LRC y fallback sincronizado por línea / texto)
 *
 * Regla estricta: NUNCA se inventan timestamps palabra por palabra.
 */
object IzemLyricsEngine {

    private const val CACHE_PREFIX = "lrc_v6_"
    private const val LEGACY_CACHE_PREFIX = "lrc_v5_"
    private const val USER_AGENT = "IzemPlayer/1.10 (Android)"
    private const val HTTP_TIMEOUT_MS = 3200

    private val BETTER_LYRICS_ENDPOINTS = listOf(
        "https://lyrics-api.boidu.dev/getLyrics",
        "https://lyrics-api.boidu.dev/qq/getLyrics"
    )

    private val LYRICSPLUS_MIRRORS = listOf(
        "https://lyricsplus.prjktla.my.id/v2/lyrics/get",
        "https://lyricsplus.atomix.one/v2/lyrics/get",
        "https://lyricsplus.binimum.org/v2/lyrics/get"
    )

    data class TimedRun(
        val startMs: Long,
        val endMs: Long,
        val rawText: String
    )

    data class LyricsLoadResult(
        val lines: List<LyricLine>,
        val sourceLabel: String
    )

    fun invalidateTrackLyricsCache(context: Context, track: TrackEntity, durationMs: Long) {
        try {
            val effectiveDurMs = if (durationMs > 0L) durationMs else track.durationMs
            val sig = buildCacheSignature(track, effectiveDurMs)
            File(context.filesDir, "${CACHE_PREFIX}${sig}.json").delete()
            File(context.filesDir, "${LEGACY_CACHE_PREFIX}${sig}.lrc").delete()
            File(context.filesDir, "${LEGACY_CACHE_PREFIX}${sig}.txt").delete()
            if (track.durationMs > 0L && track.durationMs != effectiveDurMs) {
                val trackSig = buildCacheSignature(track, track.durationMs)
                File(context.filesDir, "${CACHE_PREFIX}${trackSig}.json").delete()
                File(context.filesDir, "${LEGACY_CACHE_PREFIX}${trackSig}.lrc").delete()
                File(context.filesDir, "${LEGACY_CACHE_PREFIX}${trackSig}.txt").delete()
            }
        } catch (_: Exception) {
        }
    }

    fun invalidateV6Cache(context: Context, track: TrackEntity, durationMs: Long) {
        invalidateTrackLyricsCache(context, track, durationMs)
    }

    suspend fun loadUnifiedLyrics(
        context: Context,
        track: TrackEntity?,
        durationMs: Long,
        onlineEnabled: Boolean
    ): Pair<List<LyricLine>, String> {
        val result = loadBestLyrics(context, track, durationMs, onlineEnabled)
        return result.lines to result.sourceLabel
    }

    /**
     * Carga progresiva sin bloqueo de red:
     * 1) Lee de inmediato letras incrustadas del archivo (palabra por palabra, frase por frase o sin sincronizar)
     *    y archivos locales (.ttml / .lrc), invocando [onImmediateLocal] en <30ms.
     * 2) Sólo busca en red si no hay letra local o si la incrustada es sin sincronizar y está habilitada la red.
     */
    suspend fun loadLyricsProgressive(
        context: Context,
        track: TrackEntity?,
        durationMs: Long,
        onlineEnabled: Boolean,
        preferredSource: IzemLyricsSourcePreference = IzemLyricsSourcePreference.AUTO,
        onImmediateLocal: (LyricsLoadResult) -> Unit
    ): LyricsLoadResult? = withContext(Dispatchers.IO) {
        if (track == null) {
            return@withContext LyricsLoadResult(
                parsePlainLyricsLines("Selecciona una pista en Izem para mostrar su letra"),
                "Sin pista activa"
            )
        }

        val effectiveDurMs = when {
            track.durationMs > 0L -> track.durationMs
            durationMs > 0L -> durationMs
            else -> 0L
        }

        if (preferredSource != IzemLyricsSourcePreference.AUTO) {
            val manualResult = loadLyricsFromSpecificSource(
                context = context,
                track = track,
                effectiveDurMs = effectiveDurMs,
                preferredSource = preferredSource
            )
            return@withContext manualResult?.let {
                it.copy(lines = splitBackingVocals(it.lines))
            }
        }

        val embedded = EmbeddedLyricsExtractor.extractFromUri(context, track.uri, effectiveDurMs)
        currentCoroutineContext().ensureActive()
        val sidecar = loadLocalSidecarLyrics(context, track, effectiveDurMs)
        currentCoroutineContext().ensureActive()

        if (sidecar != null && sidecar.lines.any { it.words.isNotEmpty() }) {
            return@withContext sidecar
        }
        if (embedded != null && embedded.isSynced && embedded.lines.isNotEmpty()) {
            return@withContext LyricsLoadResult(embedded.lines, embedded.sourceLabel)
        }
        if (sidecar != null) {
            return@withContext sidecar
        }
        if (embedded != null && embedded.lines.isNotEmpty()) {
            val localUnsynced = LyricsLoadResult(embedded.lines, embedded.sourceLabel)
            withContext(Dispatchers.Main) {
                onImmediateLocal(localUnsynced)
            }
            if (!onlineEnabled) {
                return@withContext localUnsynced
            }
        }

        val finalNet = loadBestLyricsAfterLocal(context, track, effectiveDurMs, onlineEnabled, embedded, sidecar)
        // Si ya mostramos letras incrustadas sin sincronizar, no reemplazar por otra letra sin tiempos de red
        if (embedded != null && embedded.lines.isNotEmpty() && finalNet.lines.none { it.startMs >= 0L }) {
            return@withContext LyricsLoadResult(embedded.lines, embedded.sourceLabel)
        }
        finalNet
    }

    private suspend fun loadLyricsFromSpecificSource(
        context: Context,
        track: TrackEntity,
        effectiveDurMs: Long,
        preferredSource: IzemLyricsSourcePreference
    ): LyricsLoadResult? {
        val cleanTitle = stripTitleJunk(track.title)
        val cleanArtist = cleanArtistName(track.artist)
        val cleanAlbum = cleanAlbumName(track.album)
        val durationSec = if (effectiveDurMs > 0L) (effectiveDurMs / 1000L).toInt() else 0

        return when (preferredSource) {
            IzemLyricsSourcePreference.AUTO -> null
            IzemLyricsSourcePreference.EMBEDDED -> {
                val embedded = EmbeddedLyricsExtractor.extractFromUri(context, track.uri, effectiveDurMs)
                if (embedded != null && embedded.lines.isNotEmpty()) {
                    LyricsLoadResult(embedded.lines, embedded.sourceLabel)
                } else {
                    loadLocalSidecarLyrics(context, track, effectiveDurMs)
                }
            }
            IzemLyricsSourcePreference.TTML -> {
                if (cleanTitle.isBlank() || cleanArtist.isBlank()) null
                else fetchBetterLyricsTtml(cleanTitle, cleanArtist, cleanAlbum, durationSec)
            }
            IzemLyricsSourcePreference.LYRICS_PLUS -> {
                if (cleanTitle.isBlank() || cleanArtist.isBlank()) null
                else fetchLyricsPlusParallel(cleanTitle, cleanArtist, cleanAlbum, durationSec)
            }
            IzemLyricsSourcePreference.LRCLIB -> {
                if (cleanTitle.isBlank()) null
                else fetchLrcLib(
                    rawTitle = track.title.trim(),
                    cleanTitle = cleanTitle,
                    cleanArtist = cleanArtist,
                    cleanAlbum = cleanAlbum,
                    durationSec = durationSec,
                    durationMs = effectiveDurMs
                )
            }
        }
    }

    suspend fun loadBestLyrics(
        context: Context,
        track: TrackEntity?,
        durationMs: Long,
        onlineEnabled: Boolean
    ): LyricsLoadResult = withContext(Dispatchers.IO) {
        if (track == null) {
            return@withContext LyricsLoadResult(
                parsePlainLyricsLines("Selecciona una pista en Izem para mostrar su letra"),
                "Sin pista activa"
            )
        }

        val effectiveDurMs = when {
            track.durationMs > 0L -> track.durationMs
            durationMs > 0L -> durationMs
            else -> 0L
        }

        val embedded = EmbeddedLyricsExtractor.extractFromUri(context, track.uri, effectiveDurMs)
        currentCoroutineContext().ensureActive()
        val sidecar = loadLocalSidecarLyrics(context, track, effectiveDurMs)
        currentCoroutineContext().ensureActive()

        loadBestLyricsAfterLocal(context, track, effectiveDurMs, onlineEnabled, embedded, sidecar)
    }

    private suspend fun loadBestLyricsAfterLocal(
        context: Context,
        track: TrackEntity,
        effectiveDurMs: Long,
        onlineEnabled: Boolean,
        embedded: EmbeddedLyricsExtractor.EmbeddedLyricsResult?,
        sidecar: LyricsLoadResult?
    ): LyricsLoadResult {
        // Si el sidecar local tiene word-sync (TTML/A2), gana siempre
        if (sidecar != null && sidecar.lines.any { it.words.isNotEmpty() }) {
            return sidecar
        }
        // Si las letras incrustadas están sincronizadas (SYLT / LRC / TTML incrustados), úsalas al instante
        if (embedded != null && embedded.isSynced && embedded.lines.isNotEmpty()) {
            return LyricsLoadResult(embedded.lines, embedded.sourceLabel)
        }
        // Si hay sidecar .lrc/.ttml local sincronizado, devolverlo antes de red
        if (sidecar != null) {
            return sidecar
        }

        if (onlineEnabled) {
            val sig = buildCacheSignature(track, effectiveDurMs)
            val cacheFile = File(context.filesDir, "${CACHE_PREFIX}${sig}.json")

            // 2. Leer caché v6 estructurado si existe y es válido
            readStructuredCache(cacheFile)?.let { cached ->
                val isUnknownPlaceholder = cached.sourceLabel.contains("Sin letra", ignoreCase = true)
                val cacheHasTiming = cached.lines.any { it.startMs >= 0L || it.words.isNotEmpty() }
                if (!isUnknownPlaceholder && cached.lines.isNotEmpty() && (cacheHasTiming || embedded == null)) {
                    return cached
                }
            }

            val cleanTitle = stripTitleJunk(track.title)
            if (cleanTitle.isNotBlank() && !cleanTitle.equals("Audio Local", ignoreCase = true)) {
                val cleanArtist = cleanArtistName(track.artist)
                val primaryArtist = stripFeaturedArtists(cleanArtist)
                val cleanAlbum = cleanAlbumName(track.album)
                val durationSec = if (effectiveDurMs > 0L) (effectiveDurMs / 1000L).toInt() else 0

                val queryVariants = buildList {
                    add(Triple(cleanTitle, cleanArtist, cleanAlbum))
                    val rawTitleClean = track.title.trim()
                    if (!rawTitleClean.equals(cleanTitle, ignoreCase = true)) {
                        add(Triple(rawTitleClean, cleanArtist, cleanAlbum))
                    }
                    if (primaryArtist.isNotBlank() && !primaryArtist.equals(cleanArtist, ignoreCase = true)) {
                        add(Triple(cleanTitle, primaryArtist, ""))
                    }
                }.distinct()

                var bestLineFallback: LyricsLoadResult? = null

                // 3. BetterLyrics TTML (Apple Music / QQ Music word-sync)
                for ((qTitle, qArtist, qAlbum) in queryVariants) {
                    currentCoroutineContext().ensureActive()
                    if (qArtist.isBlank()) continue
                    val better = fetchBetterLyricsTtml(qTitle, qArtist, qAlbum, durationSec)
                    if (better != null && better.lines.isNotEmpty()) {
                        if (better.lines.any { it.words.isNotEmpty() }) {
                            writeStructuredCache(cacheFile, better)
                            return better
                        }
                        if (bestLineFallback == null) bestLineFallback = better
                    }
                }

                // 4. LyricsPlus multi-mirror race (Apple / Musixmatch / Spotify word-sync)
                for ((qTitle, qArtist, qAlbum) in queryVariants) {
                    currentCoroutineContext().ensureActive()
                    if (qArtist.isBlank()) continue
                    val plus = fetchLyricsPlusParallel(qTitle, qArtist, qAlbum, durationSec)
                    if (plus != null && plus.lines.isNotEmpty()) {
                        if (plus.lines.any { it.words.isNotEmpty() }) {
                            writeStructuredCache(cacheFile, plus)
                            return plus
                        }
                        if (bestLineFallback == null) bestLineFallback = plus
                    }
                }

                // 5. LRCLIB (Enhanced LRC con tiempos de palabra o LRC por línea / texto plano)
                currentCoroutineContext().ensureActive()
                val lrcLibResult = fetchLrcLib(
                    rawTitle = track.title.trim(),
                    cleanTitle = cleanTitle,
                    cleanArtist = cleanArtist,
                    cleanAlbum = cleanAlbum,
                    durationSec = durationSec,
                    durationMs = effectiveDurMs
                )
                if (lrcLibResult != null && lrcLibResult.lines.isNotEmpty()) {
                    if (lrcLibResult.lines.any { it.words.isNotEmpty() }) {
                        writeStructuredCache(cacheFile, lrcLibResult)
                        return lrcLibResult
                    }
                    val hasSyncedLrcLib = lrcLibResult.lines.any { it.startMs >= 0L }
                    val chosen = when {
                        hasSyncedLrcLib -> lrcLibResult
                        bestLineFallback != null -> bestLineFallback
                        embedded != null -> LyricsLoadResult(embedded.lines, embedded.sourceLabel)
                        else -> lrcLibResult
                    }
                    if (chosen.sourceLabel != embedded?.sourceLabel) {
                        writeStructuredCache(cacheFile, chosen)
                    }
                    return chosen
                }

                if (bestLineFallback != null) {
                    writeStructuredCache(cacheFile, bestLineFallback)
                    return bestLineFallback
                }
            }
        }

        if (embedded != null && embedded.lines.isNotEmpty()) {
            return LyricsLoadResult(embedded.lines, embedded.sourceLabel)
        }

        return LyricsLoadResult(
            parsePlainLyricsLines("No se encontró letra disponible para «${track.title}»"),
            "Sin letra disponible"
        )
    }

    // -------------------------------------------------------------------------
    // Local sidecars (.ttml / .lrc)
    // -------------------------------------------------------------------------

    private fun loadLocalSidecarLyrics(
        context: Context,
        track: TrackEntity,
        effectiveDurMs: Long
    ): LyricsLoadResult? {
        try {
            val uri = Uri.parse(track.uri)
            if (uri.scheme == "file") {
                val audioFile = File(uri.path ?: "")
                val parent = audioFile.parentFile
                val base = audioFile.nameWithoutExtension
                if (parent != null && base.isNotBlank()) {
                    val ttmlFile = File(parent, "$base.ttml")
                    if (ttmlFile.exists()) {
                        val parsed = parseTtml(ttmlFile.readText(), effectiveDurMs)
                        if (parsed.isNotEmpty()) return LyricsLoadResult(parsed, "TTML Local")
                    }
                    val lrcFile = File(parent, "$base.lrc")
                    if (lrcFile.exists()) {
                        val parsed = parseLrcText(lrcFile.readText(), effectiveDurMs)
                        if (parsed.isNotEmpty()) return LyricsLoadResult(parsed, "LRC Local")
                    }
                }
            } else if (uri.scheme == "content") {
                val docFile = DocumentFile.fromSingleUri(context, uri)
                val docName = docFile?.name
                val baseName = docName?.substringBeforeLast('.')
                val parent = docFile?.parentFile
                if (!baseName.isNullOrBlank() && parent != null) {
                    parent.findFile("$baseName.ttml")?.takeIf { it.exists() }?.let { sibTtml ->
                        val text = context.contentResolver.openInputStream(sibTtml.uri)
                            ?.bufferedReader()?.use { it.readText() }
                        if (!text.isNullOrBlank()) {
                            val parsed = parseTtml(text, effectiveDurMs)
                            if (parsed.isNotEmpty()) return LyricsLoadResult(parsed, "TTML en carpeta")
                        }
                    }
                    parent.findFile("$baseName.lrc")?.takeIf { it.exists() }?.let { sibLrc ->
                        val text = context.contentResolver.openInputStream(sibLrc.uri)
                            ?.bufferedReader()?.use { it.readText() }
                        if (!text.isNullOrBlank()) {
                            val parsed = parseLrcText(text, effectiveDurMs)
                            if (parsed.isNotEmpty()) return LyricsLoadResult(parsed, "LRC en carpeta")
                        }
                    }
                }
            }
        } catch (_: Exception) {
        }
        return null
    }

    // -------------------------------------------------------------------------
    // Remote Providers
    // -------------------------------------------------------------------------

    private suspend fun fetchBetterLyricsTtml(
        title: String,
        artist: String,
        album: String,
        durationSec: Int
    ): LyricsLoadResult? {
        val params = buildString {
            append("?s=").append(urlEnc(title))
            append("&a=").append(urlEnc(artist))
            if (durationSec > 0) append("&d=").append(durationSec)
            if (album.isNotBlank()) append("&al=").append(urlEnc(album))
        }

        for ((index, base) in BETTER_LYRICS_ENDPOINTS.withIndex()) {
            currentCoroutineContext().ensureActive()
            val body = httpGet("$base$params") ?: continue
            val ttml = runCatching {
                JSONObject(body).optString("ttml", "").trim()
            }.getOrNull().orEmpty()
            if (ttml.isBlank() || ttml == "null") continue

            val parsed = parseTtml(ttml, durationSec * 1000L)
            if (parsed.isNotEmpty()) {
                val label = if (index == 0) "BetterLyrics" else "BetterLyrics QQ"
                return LyricsLoadResult(parsed, label)
            }
        }
        return null
    }

    private suspend fun fetchLyricsPlusParallel(
        title: String,
        artist: String,
        album: String,
        durationSec: Int
    ): LyricsLoadResult? = withTimeoutOrNull(HTTP_TIMEOUT_MS + 400L) {
        val params = buildString {
            append("?title=").append(urlEnc(title))
            append("&artist=").append(urlEnc(artist))
            if (album.isNotBlank()) append("&album=").append(urlEnc(album))
            if (durationSec > 0) append("&duration=").append(durationSec)
            append("&source=apple,lyricsplus,musixmatch,spotify,deezer")
        }

        coroutineScope {
            val channel = Channel<LyricsLoadResult?>(LYRICSPLUS_MIRRORS.size)
            val jobs = LYRICSPLUS_MIRRORS.map { mirrorBase ->
                async(Dispatchers.IO) {
                    val parsed = try {
                        val body = httpGet("$mirrorBase$params")
                        if (!body.isNullOrBlank()) parseLyricsPlusJson(body, durationSec * 1000L) else null
                    } catch (ce: kotlinx.coroutines.CancellationException) {
                        throw ce
                    } catch (_: Exception) {
                        null
                    }
                    channel.trySend(parsed)
                }
            }

            var bestFallback: LyricsLoadResult? = null
            var completed = 0
            try {
                while (completed < jobs.size) {
                    val candidate = channel.receive()
                    completed++
                    if (candidate != null && candidate.lines.isNotEmpty()) {
                        if (candidate.lines.any { it.words.isNotEmpty() }) {
                            jobs.forEach { it.cancel() }
                            return@coroutineScope candidate
                        }
                        if (bestFallback == null) bestFallback = candidate
                    }
                }
            } finally {
                channel.close()
                jobs.forEach { it.cancel() }
            }
            bestFallback
        }
    }

    internal fun parseLyricsPlusJson(jsonBody: String, trackDurationMs: Long): LyricsLoadResult? {
        return runCatching {
            val root = JSONObject(jsonBody)
            val lyricsArr = root.optJSONArray("lyrics") ?: return null
            if (lyricsArr.length() == 0) return null

            val syncType = root.optString("type", "")
            val parsedLines = mutableListOf<LyricLine>()

            for (i in 0 until lyricsArr.length()) {
                val item = lyricsArr.optJSONObject(i) ?: continue
                val startMs = item.optLong("time", -1L)
                val durMs = item.optLong("duration", 0L).coerceAtLeast(0L)
                val lineText = decodeXmlEntities(item.optString("text", "")).trim()
                val syllabusArr = item.optJSONArray("syllabus")

                val runs = mutableListOf<TimedRun>()
                if (syllabusArr != null && syllabusArr.length() > 0) {
                    var pendingSpace = false
                    for (j in 0 until syllabusArr.length()) {
                        val syl = syllabusArr.optJSONObject(j) ?: continue
                        val sStart = syl.optLong("time", -1L)
                        val sDur = syl.optLong("duration", 0L).coerceAtLeast(40L)
                        val rawSylText = decodeXmlEntities(syl.optString("text", ""))
                        if (rawSylText.isBlank()) {
                            pendingSpace = true
                            continue
                        }
                        if (sStart >= 0L) {
                            val textWithGap = if (pendingSpace && !rawSylText.first().isWhitespace()) {
                                " $rawSylText"
                            } else {
                                rawSylText
                            }
                            pendingSpace = false
                            runs.add(
                                TimedRun(
                                    startMs = sStart,
                                    endMs = (sStart + sDur).coerceAtLeast(sStart + 40L),
                                    rawText = textWithGap
                                )
                            )
                        }
                    }
                }

                val explicitSpacing = runs.any { r -> r.rawText.any(Char::isWhitespace) }
                val words = if (runs.isNotEmpty() && syncType != "Line") {
                    finalizeLineWords(wordsFromRuns(runs, spacingIsExplicit = explicitSpacing), lineText)
                } else {
                    emptyList()
                }

                val resolvedStart = when {
                    startMs >= 0L -> startMs
                    words.isNotEmpty() -> words.first().startMs
                    else -> -1L
                }
                val resolvedEnd = when {
                    resolvedStart >= 0L && durMs > 0L -> resolvedStart + durMs
                    words.isNotEmpty() -> words.last().endMs
                    else -> -1L
                }

                val display = lineText.ifBlank { words.joinToString(" ") { it.text } }
                if (display.isNotBlank() && resolvedStart >= 0L) {
                    parsedLines.add(
                        LyricLine(
                            startMs = resolvedStart,
                            endMs = maxOf(resolvedEnd, resolvedStart + 350L),
                            rawText = display,
                            words = words
                        )
                    )
                }
            }

            if (parsedLines.isEmpty()) return null
            // Asegurar que las líneas sin duración no invadan la siguiente
            val normalized = normalizeLineEndBounds(parsedLines, trackDurationMs)
            val providerSource = root.optJSONObject("metadata")?.optString("source", "")
                ?.takeIf { it.isNotBlank() }
                ?.replaceFirstChar { it.uppercaseChar() }
                ?: "LyricsPlus"
            LyricsLoadResult(normalized, providerSource)
        }.getOrNull()
    }

    private suspend fun fetchLrcLib(
        rawTitle: String,
        cleanTitle: String,
        cleanArtist: String,
        cleanAlbum: String,
        durationSec: Int,
        durationMs: Long
    ): LyricsLoadResult? {
        return try {
            val encTitle = urlEnc(cleanTitle)
            val encArtist = urlEnc(cleanArtist)
            val url = "https://lrclib.net/api/search?track_name=$encTitle&artist_name=$encArtist"
            val body = httpGet(url) ?: return null
            val jsonArray = JSONArray(body)

            var bestSyncedScore = Int.MIN_VALUE
            var bestSyncedLrc: String? = null
            var bestPlainScore = Int.MIN_VALUE
            var bestPlainLyrics: String? = null

            val cleanTitleLower = cleanTitle.lowercase(Locale.ROOT)
            val rawTitleLower = rawTitle.lowercase(Locale.ROOT)
            val cleanArtistLower = cleanArtist.lowercase(Locale.ROOT)
            val cleanAlbumLower = cleanAlbum.lowercase(Locale.ROOT)

            for (i in 0 until jsonArray.length()) {
                val obj = jsonArray.optJSONObject(i) ?: continue
                val candTitle = obj.optString("trackName", "").trim().lowercase(Locale.ROOT)
                val candArtist = obj.optString("artistName", "").trim().lowercase(Locale.ROOT)
                val candAlbum = obj.optString("albumName", "").trim().lowercase(Locale.ROOT)
                val candDur = obj.optDouble("duration", 0.0).toInt()
                val synced = obj.optString("syncedLyrics", "")
                val plain = obj.optString("plainLyrics", "")

                if (durationSec > 0 && candDur > 0 && abs(candDur - durationSec) > 15) {
                    continue
                }

                var score = 0
                if (candTitle == cleanTitleLower || candTitle == rawTitleLower) score += 40
                if (cleanArtistLower.isNotBlank() && candArtist.contains(cleanArtistLower)) score += 30
                if (cleanAlbumLower.isNotBlank() && candAlbum == cleanAlbumLower) score += 25
                if (durationSec > 0 && candDur > 0) {
                    score += (20 - abs(candDur - durationSec)).coerceAtLeast(0)
                }

                if (synced.isNotBlank() && synced != "null" && score > bestSyncedScore) {
                    bestSyncedScore = score
                    bestSyncedLrc = synced
                }
                if (plain.isNotBlank() && plain != "null" && score > bestPlainScore) {
                    bestPlainScore = score
                    bestPlainLyrics = plain
                }
            }

            if (!bestSyncedLrc.isNullOrBlank()) {
                val parsed = parseLrcText(bestSyncedLrc, durationMs)
                if (parsed.isNotEmpty()) return LyricsLoadResult(parsed, "LRCLIB")
            }
            if (!bestPlainLyrics.isNullOrBlank()) {
                val parsedPlain = parsePlainLyricsLines(bestPlainLyrics)
                if (parsedPlain.isNotEmpty()) return LyricsLoadResult(parsedPlain, "LRCLIB")
            }
            null
        } catch (ce: kotlin.coroutines.cancellation.CancellationException) {
            throw ce
        } catch (_: Exception) {
            null
        }
    }

    // -------------------------------------------------------------------------
    // Pure Kotlin TTML Parser (Apple Music / BetterLyrics / QQ TTML XML)
    // Runs on Android AND plain JVM unit tests without android.util.Xml mocks.
    // -------------------------------------------------------------------------

    fun parseTtml(ttmlXml: String, totalDurationMs: Long = 0L): List<LyricLine> {
        if (ttmlXml.isBlank()) return emptyList()

        val rootTickRate = extractTickRate(ttmlXml)
        val lines = mutableListOf<LyricLine>()

        data class SpanFrame(
            val startMs: Long,
            val endMs: Long,
            val role: String,
            val isExcludedRole: Boolean,
            var hasChildTimedSpan: Boolean = false
        )

        var bodyDivSkipDepth = 0
        var inParagraph = false
        var pStartMs = -1L
        var pEndMs = -1L
        val pPlainText = StringBuilder()
        val pBgText = StringBuilder()
        val pRuns = mutableListOf<TimedRun>()
        var pendingSpaceBetweenSpans = false
        val spanStack = ArrayDeque<SpanFrame>()
        val currentSpanText = StringBuilder()

        fun flushSpanTextToParentOrRuns(frame: SpanFrame) {
            val raw = decodeXmlEntities(currentSpanText.toString())
            currentSpanText.clear()
            if (frame.isExcludedRole || frame.role == "x-bg") return

            if (!frame.hasChildTimedSpan && frame.startMs >= 0L) {
                if (raw.isBlank()) {
                    if (raw.any(Char::isWhitespace)) pendingSpaceBetweenSpans = true
                } else {
                    val effectiveText = if (pendingSpaceBetweenSpans && !raw.first().isWhitespace()) {
                        " $raw"
                    } else {
                        raw
                    }
                    pendingSpaceBetweenSpans = false
                    val resolvedEnd = when {
                        frame.endMs > frame.startMs -> frame.endMs
                        pEndMs > frame.startMs -> min(frame.startMs + 2500L, pEndMs)
                        else -> frame.startMs + 450L
                    }
                    pRuns.add(TimedRun(frame.startMs, max(resolvedEnd, frame.startMs + 40L), effectiveText))
                }
            }
        }

        val tokens = tokenizeXml(ttmlXml)
        for (token in tokens) {
            when (token) {
                is XmlToken.StartTag -> {
                    val tag = token.localName
                    val role = token.attr("role").lowercase(Locale.ROOT)

                    if (tag == "div" && (role == "translation" || role == "romanization" || bodyDivSkipDepth > 0)) {
                        bodyDivSkipDepth++
                        continue
                    }
                    if (bodyDivSkipDepth > 0) continue

                    if (tag == "p") {
                        inParagraph = true
                        pStartMs = parseTtmlTimestamp(token.attr("begin"), rootTickRate)
                        pEndMs = resolveEndTime(token.attr("end"), token.attr("dur"), pStartMs, rootTickRate)
                        pPlainText.clear()
                        pBgText.clear()
                        pRuns.clear()
                        spanStack.clear()
                        currentSpanText.clear()
                        pendingSpaceBetweenSpans = false

                        if (token.selfClosing) {
                            inParagraph = false
                        }
                    } else if (inParagraph && tag == "br") {
                        if (spanStack.isEmpty()) {
                            pPlainText.append(' ')
                            pendingSpaceBetweenSpans = true
                        }
                    } else if (inParagraph && tag == "span") {
                        val parentExcluded = spanStack.any { it.isExcludedRole }
                        val isExcluded = parentExcluded || role == "x-translation" || role == "x-roman" || role == "translation" || role == "romanization"
                        val sStart = parseTtmlTimestamp(token.attr("begin"), rootTickRate)
                        val sEnd = resolveEndTime(token.attr("end"), token.attr("dur"), sStart, rootTickRate)

                        if (sStart >= 0L && !isExcluded) {
                            spanStack.forEach { it.hasChildTimedSpan = true }
                        }

                        if (!token.selfClosing) {
                            // Any buffered plain text inside a wrapper <span> before this child span marks spacing
                            if (currentSpanText.any(Char::isWhitespace)) {
                                pendingSpaceBetweenSpans = true
                            }
                            currentSpanText.clear()
                            spanStack.addLast(SpanFrame(sStart, sEnd, role, isExcluded))
                        }
                    }
                }

                is XmlToken.Text -> {
                    if (bodyDivSkipDepth > 0 || !inParagraph) continue
                    val decoded = decodeXmlEntities(token.text)
                    val insideExcluded = spanStack.any { it.isExcludedRole }
                    if (insideExcluded) continue

                    val insideBg = spanStack.any { it.role == "x-bg" }
                    if (insideBg) {
                        pBgText.append(decoded)
                        continue
                    }

                    pPlainText.append(decoded)
                    if (spanStack.isNotEmpty()) {
                        currentSpanText.append(decoded)
                    } else if (decoded.any(Char::isWhitespace)) {
                        pendingSpaceBetweenSpans = true
                    }
                }

                is XmlToken.EndTag -> {
                    val tag = token.localName
                    if (tag == "div" && bodyDivSkipDepth > 0) {
                        bodyDivSkipDepth--
                        continue
                    }
                    if (bodyDivSkipDepth > 0) continue

                    if (inParagraph && tag == "span") {
                        val closed = spanStack.removeLastOrNull()
                        if (closed != null) {
                            flushSpanTextToParentOrRuns(closed)
                        }
                    } else if (inParagraph && tag == "p") {
                        // Cerrar cualquier span huérfano por robustez
                        while (spanStack.isNotEmpty()) {
                            flushSpanTextToParentOrRuns(spanStack.removeLast())
                        }

                        val rawParagraph = normalizeWhitespace(pPlainText.toString())
                        val words = if (pRuns.isNotEmpty()) {
                            finalizeLineWords(wordsFromRuns(pRuns, spacingIsExplicit = true), rawParagraph)
                        } else {
                            emptyList()
                        }

                        val finalText = rawParagraph.ifBlank { words.joinToString(" ") { it.text } }
                        val finalStart = when {
                            words.isNotEmpty() && pStartMs >= 0L -> min(pStartMs, words.first().startMs)
                            words.isNotEmpty() -> words.first().startMs
                            else -> pStartMs
                        }
                        val finalEnd = when {
                            words.isNotEmpty() && pEndMs > 0L -> max(pEndMs, words.last().endMs)
                            words.isNotEmpty() -> words.last().endMs
                            pEndMs > finalStart -> pEndMs
                            finalStart >= 0L -> finalStart + 3500L
                            else -> -1L
                        }

                        if (finalText.isNotBlank() && finalStart >= 0L) {
                            val bgNormalized = normalizeWhitespace(pBgText.toString()).takeIf { it.isNotBlank() }
                            lines.add(
                                LyricLine(
                                    startMs = finalStart,
                                    endMs = max(finalEnd, finalStart + 350L),
                                    rawText = finalText,
                                    words = words,
                                    backgroundText = bgNormalized
                                )
                            )
                        }
                        inParagraph = false
                    }
                }
            }
        }

        if (lines.isEmpty()) return emptyList()
        return normalizeLineEndBounds(lines.sortedBy { it.startMs }, totalDurationMs)
    }

    // -------------------------------------------------------------------------
    // Word / Syllable Merging
    // -------------------------------------------------------------------------

    fun wordsFromRuns(runs: List<TimedRun>, spacingIsExplicit: Boolean): List<LyricWord> {
        if (runs.isEmpty()) return emptyList()
        if (!spacingIsExplicit) {
            return runs.mapNotNull { r ->
                val txt = r.rawText.trim()
                if (txt.isEmpty()) null else LyricWord(
                    text = txt,
                    startMs = r.startMs.coerceAtLeast(0L),
                    endMs = max(r.endMs, r.startMs + 40L)
                )
            }
        }

        val merged = mutableListOf<LyricWord>()
        var bufText = StringBuilder()
        var wordStart = -1L
        var wordEnd = -1L
        var prevEndedWithSpace = true
        var prevEndedCjk = false

        fun commitCurrentWord() {
            val cleaned = bufText.toString().trim()
            if (cleaned.isNotEmpty() && wordStart >= 0L) {
                merged.add(
                    LyricWord(
                        text = cleaned,
                        startMs = wordStart,
                        endMs = max(wordEnd, wordStart + 40L)
                    )
                )
            }
            bufText = StringBuilder()
            wordStart = -1L
            wordEnd = -1L
        }

        for (run in runs) {
            val raw = run.rawText
            if (raw.isEmpty()) continue
            if (raw.isBlank()) {
                prevEndedWithSpace = true
                continue
            }

            val hasLeadingSpace = raw.first().isWhitespace()
            val hasTrailingSpace = raw.last().isWhitespace()
            val core = raw.trim()
            val firstChar = core.first()
            val lastChar = core.last()
            val curStartsCjk = isCjkChar(firstChar)
            val curPunctOnly = core.all { !it.isLetterOrDigit() }

            val shouldSplitBeforeCur = when {
                wordStart < 0L -> false
                prevEndedWithSpace || hasLeadingSpace -> true
                curPunctOnly -> false
                prevEndedCjk && curStartsCjk -> true
                else -> false
            }

            if (shouldSplitBeforeCur) {
                commitCurrentWord()
            }

            if (wordStart < 0L) {
                wordStart = run.startMs.coerceAtLeast(0L)
                wordEnd = max(run.endMs, wordStart + 40L)
            } else {
                wordStart = min(wordStart, run.startMs.coerceAtLeast(0L))
                wordEnd = max(wordEnd, run.endMs)
            }
            bufText.append(core)
            prevEndedWithSpace = hasTrailingSpace
            prevEndedCjk = isCjkChar(lastChar)
        }
        commitCurrentWord()
        return merged
    }

    /**
     * Si una línea entera vino como un solo TimedRun con varias palabras separadas por espacio
     * (es decir, el proveedor sincronizó toda la frase junta, no palabra a palabra),
     * evitamos inventar tiempos y la degradamos honestamente a sincronización por línea.
     */
    private fun finalizeLineWords(words: List<LyricWord>, rawLineText: String): List<LyricWord> {
        if (words.isEmpty()) return emptyList()
        if (words.size == 1 && words.first().text.trim().contains(' ') && rawLineText.trim().contains(' ')) {
            return emptyList()
        }
        return words
    }

    private fun normalizeLineEndBounds(lines: List<LyricLine>, totalDurationMs: Long): List<LyricLine> {
        if (lines.isEmpty()) return emptyList()
        return lines.mapIndexed { idx, line ->
            val nextStart = lines.getOrNull(idx + 1)?.startMs
            val capEnd = when {
                nextStart != null && nextStart > line.startMs -> min(line.endMs, nextStart + 180L)
                totalDurationMs > line.startMs -> min(line.endMs, totalDurationMs)
                else -> line.endMs
            }
            val safeEnd = max(capEnd, line.startMs + 350L)
            val clampedWords = line.words.map { w ->
                LyricWord(w.text, w.startMs, max(w.endMs, w.startMs + 40L))
            }
            line.copy(endMs = safeEnd, words = clampedWords)
        }
    }

    // -------------------------------------------------------------------------
    // Cache Helpers
    // -------------------------------------------------------------------------

    private fun readStructuredCache(cacheFile: File): LyricsLoadResult? {
        return try {
            if (!cacheFile.exists() || cacheFile.length() == 0L) return null
            val root = JSONObject(cacheFile.readText())
            val source = root.optString("source", "Caché").ifBlank { "Caché" }
            val arr = root.optJSONArray("lines") ?: return null
            val lines = ArrayList<LyricLine>(arr.length())
            for (i in 0 until arr.length()) {
                val lo = arr.optJSONObject(i) ?: continue
                val startMs = lo.optLong("s", -1L)
                val endMs = lo.optLong("e", -1L)
                val text = lo.optString("t", "")
                if (text.isBlank()) continue
                val wordsArr = lo.optJSONArray("w")
                val words = if (wordsArr != null && wordsArr.length() > 0) {
                    List(wordsArr.length()) { wi ->
                        val wo = wordsArr.getJSONObject(wi)
                        LyricWord(
                            text = wo.getString("t"),
                            startMs = wo.getLong("s"),
                            endMs = wo.getLong("e")
                        )
                    }
                } else emptyList()
                lines.add(LyricLine(startMs = startMs, endMs = endMs, rawText = text, words = words))
            }
            if (lines.isEmpty()) null else LyricsLoadResult(lines, source)
        } catch (_: Exception) {
            null
        }
    }

    private fun writeStructuredCache(cacheFile: File, result: LyricsLoadResult) {
        try {
            val root = JSONObject()
            root.put("version", 6)
            root.put("source", result.sourceLabel)
            root.put("savedAt", System.currentTimeMillis())
            val linesArr = JSONArray()
            for (line in result.lines) {
                val lo = JSONObject()
                lo.put("s", line.startMs)
                lo.put("e", line.endMs)
                lo.put("t", line.rawText)
                if (line.words.isNotEmpty()) {
                    val wa = JSONArray()
                    for (w in line.words) {
                        wa.put(
                            JSONObject()
                                .put("t", w.text)
                                .put("s", w.startMs)
                                .put("e", w.endMs)
                        )
                    }
                    lo.put("w", wa)
                }
                linesArr.put(lo)
            }
            root.put("lines", linesArr)
            cacheFile.writeText(root.toString())
        } catch (_: Exception) {
        }
    }

    // -------------------------------------------------------------------------
    // Metadata & HTTP Helpers
    // -------------------------------------------------------------------------

    private fun buildCacheSignature(track: TrackEntity, durationMs: Long): String {
        val durSec = if (durationMs > 0L) (durationMs / 1000L).toInt() else (track.durationMs / 1000L).toInt()
        return "${track.title.trim().lowercase(Locale.ROOT).hashCode()}_${track.artist.trim().lowercase(Locale.ROOT).hashCode()}_${track.album.trim().lowercase(Locale.ROOT).hashCode()}_$durSec"
    }

    private fun stripTitleJunk(raw: String): String {
        return raw
            .replace(Regex("""\(.*?preview.*?\)|\[.*?preview.*?]""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\(.*?remaster.*?\)|\[.*?remaster.*?]""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\(.*?official.*?\)|\[.*?official.*?]""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\(.*?audio.*?\)|\[.*?audio.*?]""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\(.*?video.*?\)|\[.*?video.*?]""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""(?i)\b(remastered|remaster|official|audio|video|hd|hq|preview)\b"""), "")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }

    private fun cleanArtistName(artist: String): String {
        val trimmed = artist.trim()
        if (trimmed.contains("Desconocido", ignoreCase = true) || trimmed.equals("Unknown", ignoreCase = true)) {
            return ""
        }
        return trimmed
    }

    private fun stripFeaturedArtists(artist: String): String {
        return artist
            .replace(Regex("""(?i)\s+(feat\.?|ft\.?|with|x)\s+.*$"""), "")
            .substringBefore(",")
            .substringBefore(";")
            .trim()
    }

    private fun cleanAlbumName(album: String): String {
        val trimmed = album.trim()
        return if (trimmed.isBlank() || trimmed.equals("álbum local", ignoreCase = true)) "" else trimmed
    }

    fun parsePlainLyricsLines(rawPlain: String): List<LyricLine> {
        return rawPlain.lines()
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .map { line -> LyricLine(startMs = -1L, endMs = -1L, rawText = line, words = emptyList()) }
    }

    private suspend fun httpGet(urlStr: String): String? {
        currentCoroutineContext().ensureActive()
        var conn: HttpURLConnection? = null
        val cancelHandle = currentCoroutineContext()[Job]?.invokeOnCompletion { cause ->
            if (cause != null) {
                runCatching { conn?.disconnect() }
            }
        }
        return try {
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = HTTP_TIMEOUT_MS
                readTimeout = HTTP_TIMEOUT_MS
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Accept", "application/json, text/plain, */*")
            }
            currentCoroutineContext().ensureActive()
            if (conn.responseCode in 200..299) {
                conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            } else null
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            null
        } finally {
            cancelHandle?.dispose()
            runCatching { conn?.disconnect() }
        }
    }

    private fun urlEnc(s: String): String = URLEncoder.encode(s, "UTF-8")

    // -------------------------------------------------------------------------
    // Lightweight Pure-Kotlin XML Tokenizer + TTML Time Parsers
    // -------------------------------------------------------------------------

    private sealed interface XmlToken {
        data class StartTag(val localName: String, val attrs: Map<String, String>, val selfClosing: Boolean) : XmlToken {
            fun attr(localKey: String): String = attrs[localKey].orEmpty()
        }
        data class EndTag(val localName: String) : XmlToken
        data class Text(val text: String) : XmlToken
    }

    private fun extractTickRate(xml: String): Long {
        val m = Regex("""tickRate\s*=\s*["'](\d+)["']""").find(xml)
        return m?.groupValues?.getOrNull(1)?.toLongOrNull()?.takeIf { it > 0L } ?: 1000L
    }

    private fun tokenizeXml(xml: String): List<XmlToken> {
        val tokens = mutableListOf<XmlToken>()
        val len = xml.length
        var i = 0
        while (i < len) {
            val lt = xml.indexOf('<', i)
            if (lt < 0) {
                val tail = xml.substring(i)
                if (tail.isNotEmpty()) tokens.add(XmlToken.Text(tail))
                break
            }
            if (lt > i) {
                tokens.add(XmlToken.Text(xml.substring(i, lt)))
            }
            if (xml.startsWith("<!--", lt)) {
                val endComment = xml.indexOf("-->", lt + 4)
                i = if (endComment >= 0) endComment + 3 else len
                continue
            }
            if (xml.startsWith("<![CDATA[", lt)) {
                val endCdata = xml.indexOf("]]>", lt + 9)
                val endIdx = if (endCdata >= 0) endCdata else len
                tokens.add(XmlToken.Text(xml.substring(lt + 9, endIdx)))
                i = if (endCdata >= 0) endCdata + 3 else len
                continue
            }
            if (xml.startsWith("<?", lt) || xml.startsWith("<!", lt)) {
                val gt = xml.indexOf('>', lt + 2)
                i = if (gt >= 0) gt + 1 else len
                continue
            }

            // Buscar '>' fuera de comillas en atributos
            var cur = lt + 1
            var quote: Char? = null
            var gt = -1
            while (cur < len) {
                val ch = xml[cur]
                if (quote != null) {
                    if (ch == quote) quote = null
                } else {
                    if (ch == '"' || ch == '\'') quote = ch
                    else if (ch == '>') {
                        gt = cur
                        break
                    }
                }
                cur++
            }
            if (gt < 0) break

            val rawInside = xml.substring(lt + 1, gt).trim()
            if (rawInside.startsWith("/")) {
                val name = rawInside.substring(1).trim().substringAfter(':').lowercase(Locale.ROOT)
                tokens.add(XmlToken.EndTag(name))
            } else if (rawInside.isNotEmpty()) {
                val selfClosing = rawInside.endsWith("/")
                val body = if (selfClosing) rawInside.dropLast(1).trim() else rawInside
                val firstSpace = body.indexOfFirst { it.isWhitespace() }
                val rawName = if (firstSpace < 0) body else body.substring(0, firstSpace)
                val localName = rawName.substringAfter(':').lowercase(Locale.ROOT)
                val attrText = if (firstSpace < 0) "" else body.substring(firstSpace + 1)
                val attrs = parseXmlAttributes(attrText)
                tokens.add(XmlToken.StartTag(localName, attrs, selfClosing))
            }
            i = gt + 1
        }
        return tokens
    }

    private val ATTR_REGEX = Regex("""([A-Za-z_][\w:.-]*)\s*=\s*("([^"]*)"|'([^']*)')""")

    private fun parseXmlAttributes(attrText: String): Map<String, String> {
        if (attrText.isBlank()) return emptyMap()
        val map = LinkedHashMap<String, String>()
        for (m in ATTR_REGEX.findAll(attrText)) {
            val localKey = m.groupValues[1].substringAfter(':').lowercase(Locale.ROOT)
            val value = m.groupValues[3].ifEmpty { m.groupValues[4] }
            map[localKey] = decodeXmlEntities(value)
        }
        return map
    }

    private fun resolveEndTime(endAttr: String, durAttr: String, startMs: Long, tickRate: Long): Long {
        val explicitEnd = parseTtmlTimestamp(endAttr, tickRate)
        if (explicitEnd >= 0L) return explicitEnd
        if (startMs >= 0L) {
            val durMs = parseTtmlTimestamp(durAttr, tickRate)
            if (durMs > 0L) return startMs + durMs
        }
        return -1L
    }

    internal fun parseTtmlTimestamp(rawInput: String, tickRate: Long = 1000L): Long {
        val raw = rawInput.trim()
        if (raw.isEmpty()) return -1L

        return when {
            raw.endsWith("ms", ignoreCase = true) -> {
                raw.dropLast(2).toDoubleOrNull()?.toLong() ?: -1L
            }
            raw.endsWith("s", ignoreCase = true) -> {
                (raw.dropLast(1).toDoubleOrNull()?.times(1000.0))?.toLong() ?: -1L
            }
            raw.endsWith("m", ignoreCase = true) -> {
                (raw.dropLast(1).toDoubleOrNull()?.times(60_000.0))?.toLong() ?: -1L
            }
            raw.endsWith("h", ignoreCase = true) -> {
                (raw.dropLast(1).toDoubleOrNull()?.times(3_600_000.0))?.toLong() ?: -1L
            }
            raw.endsWith("t", ignoreCase = true) -> {
                val ticks = raw.dropLast(1).toDoubleOrNull() ?: return -1L
                ((ticks / tickRate.coerceAtLeast(1L).toDouble()) * 1000.0).toLong()
            }
            ':' in raw -> {
                val parts = raw.split(':')
                when (parts.size) {
                    2 -> {
                        val min = parts[0].toLongOrNull() ?: return -1L
                        val sec = parts[1].toDoubleOrNull() ?: return -1L
                        min * 60_000L + (sec * 1000.0).toLong()
                    }
                    3 -> {
                        val hr = parts[0].toLongOrNull() ?: return -1L
                        val min = parts[1].toLongOrNull() ?: return -1L
                        val sec = parts[2].toDoubleOrNull() ?: return -1L
                        hr * 3_600_000L + min * 60_000L + (sec * 1000.0).toLong()
                    }
                    4 -> {
                        val hr = parts[0].toLongOrNull() ?: return -1L
                        val min = parts[1].toLongOrNull() ?: return -1L
                        val sec = parts[2].toLongOrNull() ?: return -1L
                        val frames = parts[3].toLongOrNull() ?: 0L
                        hr * 3_600_000L + min * 60_000L + sec * 1000L + (frames * 1000L / 30L)
                    }
                    else -> -1L
                }
            }
            else -> {
                (raw.toDoubleOrNull()?.times(1000.0))?.toLong() ?: -1L
            }
        }
    }

    private fun decodeXmlEntities(text: String): String {
        if ('&' !in text) return text
        return EnhancedLrcParser.decodeEntities(text)
    }

    private fun normalizeWhitespace(text: String): String {
        return text.replace(Regex("""\s+"""), " ").trim()
    }

    private fun isCjkChar(c: Char): Boolean {
        val code = c.code
        return (code in 0x4E00..0x9FFF) ||
            (code in 0x3400..0x4DBF) ||
            (code in 0x3040..0x309F) ||
            (code in 0x30A0..0x30FF) ||
            (code in 0xAC00..0xD7AF)
    }
}
