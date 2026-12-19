package com.example.miplayerv13.data

import com.example.miplayerv13.database.TrackEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

enum class IzemPlaylistMood(
    val label: String,
    val subtitle: String,
    val defaultPlaylistName: String
) {
    RAINY_COZY("Lluvia & Lámpara", "Cálida e íntima para escuchar a gusto", "Lluvia & Lámpara Cálida"),
    ENERGY("Energía", "Ritmo alto y pop para subir el pulso", "Modo Energía"),
    FOCUS("Enfoque", "Estudio, instrumentales y calma continua", "Sesión Enfoque"),
    NIGHT_CHILL("Nocturno", "Madrugada suave, R&B y soul", "Sesión Nocturna"),
    NOSTALGIA("Clásicos", "Joyas de los 70s, 80s y 90s", "Clásicos Eternos"),
    HIFI_STUDIO("Audiófilo", "FLAC, ATMOS, ALAC y máxima fidelidad", "Estudio Hi-Fi")
}

data class MoodPlaylistResult(
    val playlistName: String,
    val tracks: List<TrackEntity>,
    val poweredByGroq: Boolean,
    val groqError: String? = null,
    val aiProviderLabel: String = if (poweredByGroq) "Groq IA" else "Motor local"
)

enum class PlaylistEnergyArc(val label: String, val description: String) {
    STEADY_FLOW("Fluido", "Transición orgánica equilibrada"),
    IN_CRESCENDO("In Crescendo", "Arranca íntimo y sube la energía"),
    NIGHT_LANDING("Aterrizaje", "Baja revoluciones hacia el final")
}

data class AiPlaylistConstraints(
    val targetTrackCount: Int = 16,
    val onlyLossless: Boolean = false,
    val decadeFilter: String = "",
    val boostFavorites: Boolean = true,
    val seedQuery: String = "",
    val energyArc: PlaylistEnergyArc = PlaylistEnergyArc.STEADY_FLOW
)

data class CuratedDraftTrack(
    val track: TrackEntity,
    val reasonBadge: String
)

data class AiPlaylistDraft(
    val suggestedName: String,
    val suggestedDescription: String,
    val suggestedTags: String,
    val items: List<CuratedDraftTrack>,
    val poweredByGroq: Boolean,
    val groqNote: String? = null,
    val aiProviderLabel: String = if (poweredByGroq) "Groq IA" else "Motor local"
)

/**
 * Generador inteligente de playlists por Mood:
 * - Motor local 100% offline usando etiquetas reales (género, año, formato, título, duración).
 * - IA Pública gratuita sin API key (Pollinations.ai OpenAI-compatible) como opción lista para usar.
 * - Integración opcional con la API de Groq (`llama-3.1-8b-instant`) si el usuario aporta su API Key.
 */
object MoodPlaylistGenerator {

    private const val GROQ_ENDPOINT = "https://api.groq.com/openai/v1/chat/completions"
    private const val GROQ_MODEL = "llama-3.1-8b-instant"
    private const val POLLINATIONS_ENDPOINT = "https://text.pollinations.ai/openai"
    private const val POLLINATIONS_MODEL = "openai"

    /**
     * Pure Kotlin parser for extracting valid track indices from an AI JSON reply
     * (handles markdown code fences, prose around JSON, and out-of-range filtering).
     */
    fun extractTrackIndicesFromAiJson(rawContent: String, maxIndex: Int): List<Int> {
        if (rawContent.isBlank() || maxIndex < 0) return emptyList()
        val arrayMatch = Regex("\"indices\"\\s*:\\s*\\[([^]]*)]").find(rawContent)
            ?: Regex("\\[([0-9,\\s]+)]").find(rawContent)
            ?: return emptyList()
        val seen = hashSetOf<Int>()
        return arrayMatch.groupValues[1]
            .split(',')
            .mapNotNull { it.trim().toIntOrNull() }
            .filter { it in 0..maxIndex && seen.add(it) }
    }

    fun generateLocalMoodPlaylist(
        mood: IzemPlaylistMood,
        customPrompt: String,
        catalog: List<TrackEntity>,
        maxTracks: Int = 18
    ): List<TrackEntity> {
        if (catalog.isEmpty()) return emptyList()
        val promptTokens = customPrompt.lowercase()
            .split(Regex("[\\s,;:.!?]+"))
            .filter { it.length >= 3 }

        val scored = catalog.distinctBy { it.uri }.map { track ->
            val genre = track.genre.lowercase()
            val title = track.title.lowercase()
            val artist = track.artist.lowercase()
            val album = track.album.lowercase()
            val format = track.format.uppercase()
            val yearInt = track.year.trim().take(4).toIntOrNull() ?: 0
            val durSec = track.durationMs / 1000L

            var score = 0
            when (mood) {
                IzemPlaylistMood.RAINY_COZY -> {
                    if (genre.containsAny("soul", "r&b", "jazz", "acoustic", "ambient", "chill", "ballad", "lo-fi", "lofi", "indie")) score += 45
                    if (title.containsAny("rain", "night", "moon", "human", "lady", "love", "warm", "slow", "dream", "blue", "home")) score += 30
                    if (durSec in 170L..360L) score += 12
                    if (genre.containsAny("metal", "hardcore", "edm", "dubstep", "punk")) score -= 25
                }
                IzemPlaylistMood.ENERGY -> {
                    if (genre.containsAny("pop", "dance", "disco", "funk", "electronic", "hip", "rock", "house", "synth")) score += 45
                    if (title.containsAny("beat", "dance", "thriller", "start", "fire", "run", "power", "billie", "electric")) score += 30
                    if (durSec in 140L..290L) score += 10
                }
                IzemPlaylistMood.FOCUS -> {
                    if (genre.containsAny("instrumental", "classical", "ambient", "jazz", "soundtrack", "piano", "study", "lofi", "acoustic")) score += 50
                    if (durSec >= 180L) score += 15
                    if (title.containsAny("theme", "prelude", "interlude", "ambient", "score", "piano")) score += 25
                }
                IzemPlaylistMood.NIGHT_CHILL -> {
                    if (genre.containsAny("r&b", "soul", "chill", "synthwave", "jazz", "downtempo", "trip", "slow")) score += 45
                    if (title.containsAny("night", "midnight", "moon", "dark", "star", "dream", "late", "shadow")) score += 30
                    if (durSec >= 180L) score += 10
                }
                IzemPlaylistMood.NOSTALGIA -> {
                    if (yearInt in 1950..1999) score += 60
                    else if (yearInt in 2000..2009) score += 25
                    if (genre.containsAny("classic", "retro", "disco", "80s", "90s", "soul", "rock")) score += 20
                }
                IzemPlaylistMood.HIFI_STUDIO -> {
                    when {
                        format.contains("ATMOS") -> score += 80
                        format.contains("FLAC") || format.contains("ALAC") || format.contains("DSD") -> score += 70
                        format.contains("WAV") || format.contains("AIFF") -> score += 65
                        track.bitDepth > 16 || track.sampleRateHz > 48_000 -> score += 40
                    }
                    if (track.bitrateKbps >= 800) score += 20
                }
            }

            // Custom user prompt keyword boost
            for (tok in promptTokens) {
                if (title.contains(tok)) score += 35
                if (artist.contains(tok)) score += 35
                if (album.contains(tok)) score += 25
                if (genre.contains(tok)) score += 30
            }

            if (track.isFavorite) score += 8
            track to score
        }

        val positives = scored.filter { it.second > 0 }.sortedByDescending { it.second }.map { it.first }
        return if (positives.isNotEmpty()) {
            positives.take(maxTracks)
        } else {
            catalog.distinctBy { it.uri }.take(maxTracks)
        }
    }

    suspend fun generateWithGroqOrLocal(
        mood: IzemPlaylistMood,
        customPrompt: String,
        catalog: List<TrackEntity>,
        groqApiKey: String,
        maxTracks: Int = 18
    ): MoodPlaylistResult {
        val trimmedKey = groqApiKey.trim()
        val uniqueCatalog = catalog.distinctBy { it.uri }
        val fallbackName = customPrompt.trim()
            .takeIf { it.isNotBlank() && it.length <= 36 }
            ?: mood.defaultPlaylistName

        if (uniqueCatalog.isEmpty()) {
            return MoodPlaylistResult(
                playlistName = fallbackName,
                tracks = emptyList(),
                poweredByGroq = false,
                aiProviderLabel = "Motor local"
            )
        }

        if (trimmedKey.isNotBlank()) {
            val groqOutcome = withContext(Dispatchers.IO) {
                runCatching {
                    queryOpenAiCompatForIndices(
                        endpoint = GROQ_ENDPOINT,
                        model = GROQ_MODEL,
                        apiKey = trimmedKey,
                        mood = mood,
                        customPrompt = customPrompt,
                        catalog = uniqueCatalog,
                        maxTracks = maxTracks,
                        providerName = "Groq"
                    )
                }.getOrElse {
                    GroqQueryOutcome(errorReason = "Sin conexión con Groq")
                }
            }
            if (groqOutcome.tracks.isNotEmpty()) {
                return MoodPlaylistResult(
                    playlistName = groqOutcome.playlistName.ifBlank { fallbackName },
                    tracks = groqOutcome.tracks,
                    poweredByGroq = true,
                    aiProviderLabel = "Groq IA"
                )
            }
        }

        // Zero-key public AI fallback (Pollinations.ai)
        val publicAiOutcome = withContext(Dispatchers.IO) {
            runCatching {
                queryOpenAiCompatForIndices(
                    endpoint = POLLINATIONS_ENDPOINT,
                    model = POLLINATIONS_MODEL,
                    apiKey = null,
                    mood = mood,
                    customPrompt = customPrompt,
                    catalog = uniqueCatalog,
                    maxTracks = maxTracks,
                    providerName = "IA Pública"
                )
            }.getOrElse {
                GroqQueryOutcome(errorReason = "Sin conexión con IA Pública")
            }
        }
        if (publicAiOutcome.tracks.isNotEmpty()) {
            return MoodPlaylistResult(
                playlistName = publicAiOutcome.playlistName.ifBlank { fallbackName },
                tracks = publicAiOutcome.tracks,
                poweredByGroq = true,
                aiProviderLabel = "IA Pública gratis"
            )
        }

        return MoodPlaylistResult(
            playlistName = fallbackName,
            tracks = generateLocalMoodPlaylist(mood, customPrompt, uniqueCatalog, maxTracks),
            poweredByGroq = false,
            groqError = publicAiOutcome.errorReason,
            aiProviderLabel = "Motor local"
        )
    }

    private data class GroqQueryOutcome(
        val playlistName: String = "",
        val tracks: List<TrackEntity> = emptyList(),
        val errorReason: String? = null
    )

    private fun queryOpenAiCompatForIndices(
        endpoint: String,
        model: String,
        apiKey: String?,
        mood: IzemPlaylistMood,
        customPrompt: String,
        catalog: List<TrackEntity>,
        maxTracks: Int,
        providerName: String
    ): GroqQueryOutcome {
        val sample = catalog.take(120)
        val catalogLines = sample.mapIndexed { idx, tr ->
            "$idx|${tr.title}|${tr.artist}|${tr.genre}|${tr.year}|${tr.format}"
        }.joinToString("\n")

        val userIntent = if (customPrompt.isNotBlank()) {
            "Mood: ${mood.label} (${mood.subtitle}). Petición extra: $customPrompt"
        } else {
            "Mood: ${mood.label} (${mood.subtitle})"
        }

        val prompt = """
            Eres un curador musical para un reproductor Hi-Fi.
            Elige hasta $maxTracks índices del catálogo que encajen mejor con: $userIntent
            Responde EXCLUSIVAMENTE con un JSON válido: {"name":"Nombre corto de la playlist","indices":[0,3,5]}
            Catálogo (idx|titulo|artista|genero|año|formato):
            $catalogLines
        """.trimIndent()

        val body = JSONObject().apply {
            put("model", model)
            put("temperature", 0.4)
            if (!apiKey.isNullOrBlank()) {
                put("response_format", JSONObject().put("type", "json_object"))
            }
            put(
                "messages",
                JSONArray().put(
                    JSONObject()
                        .put("role", "user")
                        .put("content", prompt)
                )
            )
        }

        val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 7000
            readTimeout = 9000
            doOutput = true
            if (!apiKey.isNullOrBlank()) {
                setRequestProperty("Authorization", "Bearer $apiKey")
            }
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            setRequestProperty("User-Agent", "IZEM-HiFi-Player/1.0")
        }

        return try {
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            val code = conn.responseCode
            if (code !in 200..299) {
                val reason = when (code) {
                    401 -> "API Key de $providerName inválida"
                    429 -> "Límite de $providerName alcanzado"
                    else -> "$providerName HTTP $code"
                }
                return GroqQueryOutcome(errorReason = reason)
            }
            val raw = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val content = JSONObject(raw)
                .getJSONArray("choices")
                .getJSONObject(0)
                .getJSONObject("message")
                .getString("content")
            val validIndices = extractTrackIndicesFromAiJson(content, sample.lastIndex)
            val tracks = validIndices.map { sample[it] }
            val name = Regex("\"name\"\\s*:\\s*\"([^\"]+)\"").find(content)?.groupValues?.get(1)?.trim().orEmpty()
            GroqQueryOutcome(
                playlistName = name,
                tracks = tracks,
                errorReason = if (tracks.isEmpty()) "Respuesta vacía de $providerName" else null
            )
        } catch (_: Exception) {
            GroqQueryOutcome(errorReason = "Sin conexión con $providerName")
        } finally {
            conn.disconnect()
        }
    }

    private fun queryGroqForIndices(
        apiKey: String,
        mood: IzemPlaylistMood,
        customPrompt: String,
        catalog: List<TrackEntity>,
        maxTracks: Int
    ): GroqQueryOutcome {
        return queryOpenAiCompatForIndices(
            endpoint = GROQ_ENDPOINT,
            model = GROQ_MODEL,
            apiKey = apiKey,
            mood = mood,
            customPrompt = customPrompt,
            catalog = catalog,
            maxTracks = maxTracks,
            providerName = "Groq"
        )
    }

    private fun String.containsAny(vararg needles: String): Boolean = needles.any { this.contains(it) }

    private fun isLosslessTrack(track: TrackEntity): Boolean {
        val f = track.format.uppercase()
        return f.contains("FLAC") || f.contains("ALAC") || f.contains("WAV") ||
            f.contains("AIFF") || f.contains("DSD") || f.contains("ATMOS")
    }

    private fun extractYearInt(year: String): Int =
        Regex("""\b(19\d{2}|20\d{2})\b""").find(year)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0

    private fun matchesDecade(track: TrackEntity, decadeFilter: String): Boolean {
        val clean = decadeFilter.trim().lowercase()
        if (clean.isBlank() || clean == "todas") return true
        val y = extractYearInt(track.year)
        if (y !in 1900..2099) return false
        return "${(y / 10) * 10}s" == clean || "${((y / 10) * 10) % 100}s" == clean
    }

    private fun estimateEnergyScore(track: TrackEntity, mood: IzemPlaylistMood): Int {
        val g = track.genre.lowercase()
        val t = track.title.lowercase()
        var score = 50
        if (g.containsAny("dance", "pop", "disco", "funk", "rock", "electro", "hip")) score += 22
        if (g.containsAny("ballad", "ambient", "acoustic", "jazz", "classical", "lofi", "slow")) score -= 22
        if (t.containsAny("remix", "party", "dance", "beat", "run", "fire", "up")) score += 14
        if (t.containsAny("acoustic", "piano", "sleep", "rain", "night", "slow", "moon", "interlude")) score -= 14
        val durSec = track.durationMs / 1000L
        if (durSec in 150L..250L) score += 6
        if (durSec > 320L) score -= 6
        if (mood == IzemPlaylistMood.ENERGY) score += 10
        if (mood == IzemPlaylistMood.RAINY_COZY || mood == IzemPlaylistMood.NIGHT_CHILL) score -= 10
        return score.coerceIn(5, 99)
    }

    /** Ordena pistas aplicando un arco de energía y espaciando artistas repetidos consecutivos. */
    fun applyEnergyArcOrdering(
        tracks: List<TrackEntity>,
        arc: PlaylistEnergyArc,
        mood: IzemPlaylistMood
    ): List<TrackEntity> {
        if (tracks.size <= 2) return tracks
        val scored = when (arc) {
            PlaylistEnergyArc.IN_CRESCENDO -> tracks.sortedBy { estimateEnergyScore(it, mood) }
            PlaylistEnergyArc.NIGHT_LANDING -> tracks.sortedByDescending { estimateEnergyScore(it, mood) }
            PlaylistEnergyArc.STEADY_FLOW -> tracks.sortedBy { it.title.lowercase() }
        }.toMutableList()

        val result = mutableListOf<TrackEntity>()
        while (scored.isNotEmpty()) {
            val lastArtist = result.lastOrNull()?.artist?.lowercase()?.trim()
            val pickIdx = scored.indexOfFirst {
                lastArtist.isNullOrEmpty() || it.artist.lowercase().trim() != lastArtist
            }.let { if (it in 0..3) it else if (it >= 0 && arc == PlaylistEnergyArc.STEADY_FLOW) it else 0 }
            result.add(scored.removeAt(pickIdx))
        }
        return result
    }

    fun buildLocalCuratedDraft(
        mood: IzemPlaylistMood,
        customPrompt: String,
        constraints: AiPlaylistConstraints,
        catalog: List<TrackEntity>
    ): AiPlaylistDraft {
        val unique = catalog.distinctBy { it.uri }
        val filtered = unique.filter { tr ->
            (!constraints.onlyLossless || isLosslessTrack(tr)) &&
                matchesDecade(tr, constraints.decadeFilter)
        }.ifEmpty { unique }

        val seedTokens = constraints.seedQuery.lowercase()
            .split(Regex("[\\s,;:.!?]+"))
            .filter { it.length >= 2 }
        val promptTokens = customPrompt.lowercase()
            .split(Regex("[\\s,;:.!?]+"))
            .filter { it.length >= 3 }

        val rankedBase = generateLocalMoodPlaylist(
            mood = mood,
            customPrompt = listOf(customPrompt, constraints.seedQuery).filter { it.isNotBlank() }.joinToString(" "),
            catalog = filtered,
            maxTracks = filtered.size.coerceAtLeast(constraints.targetTrackCount)
        )
        val rankedWithRemainder = if (rankedBase.size < constraints.targetTrackCount && rankedBase.size < filtered.size) {
            val seen = rankedBase.map { it.uri }.toHashSet()
            rankedBase + filtered.filter { it.uri !in seen }
        } else {
            rankedBase
        }

        val prioritized = rankedWithRemainder.sortedByDescending { tr ->
            var boost = 0
            if (constraints.boostFavorites && tr.isFavorite) boost += 30
            if (seedTokens.isNotEmpty()) {
                val hay = "${tr.title} ${tr.artist} ${tr.album} ${tr.genre}".lowercase()
                boost += seedTokens.count { hay.contains(it) } * 25
            }
            if (promptTokens.isNotEmpty()) {
                val hay = "${tr.title} ${tr.artist} ${tr.album} ${tr.genre}".lowercase()
                boost += promptTokens.count { hay.contains(it) } * 18
            }
            boost
        }.take(constraints.targetTrackCount.coerceIn(4, 50))

        val ordered = applyEnergyArcOrdering(prioritized, constraints.energyArc, mood)
        val items = ordered.map { tr ->
            val hay = "${tr.title} ${tr.artist} ${tr.album} ${tr.genre}".lowercase()
            val badge = when {
                constraints.boostFavorites && tr.isFavorite -> "Favorita"
                seedTokens.any { hay.contains(it) } -> "Semilla"
                promptTokens.any { hay.contains(it) } -> "Afinidad prompt"
                isLosslessTrack(tr) && tr.year.isNotBlank() -> "${tr.format.uppercase()} · ${tr.year.take(4)}"
                isLosslessTrack(tr) -> tr.format.uppercase()
                tr.genre.isNotBlank() -> tr.genre.take(16)
                else -> mood.label
            }
            CuratedDraftTrack(track = tr, reasonBadge = badge)
        }

        val name = customPrompt.trim()
            .takeIf { it.isNotBlank() && it.length <= 36 }
            ?: mood.defaultPlaylistName
        val descParts = buildList {
            add("Curada en modo ${mood.label} con arco ${constraints.energyArc.label.lowercase()}.")
            if (constraints.onlyLossless) add("Selección prioritaria Lossless / Hi-Fi.")
            if (constraints.decadeFilter.isNotBlank() && constraints.decadeFilter != "todas") {
                add("Enfoque ${constraints.decadeFilter}.")
            }
            if (customPrompt.isNotBlank()) add("«${customPrompt.trim().take(72)}»")
        }
        val tags = buildList {
            add(mood.label)
            add(constraints.energyArc.label)
            if (constraints.onlyLossless) add("Hi-Fi")
            if (constraints.decadeFilter.isNotBlank() && constraints.decadeFilter != "todas") add(constraints.decadeFilter)
        }.joinToString(", ")

        return AiPlaylistDraft(
            suggestedName = name,
            suggestedDescription = descParts.joinToString(" "),
            suggestedTags = tags,
            items = items,
            poweredByGroq = false
        )
    }

    suspend fun generateSmartDraftWithGroqOrLocal(
        mood: IzemPlaylistMood,
        customPrompt: String,
        constraints: AiPlaylistConstraints,
        catalog: List<TrackEntity>,
        groqApiKey: String
    ): AiPlaylistDraft {
        val localDraft = buildLocalCuratedDraft(mood, customPrompt, constraints, catalog)
        if (catalog.isEmpty()) return localDraft
        val trimmedKey = groqApiKey.trim()

        val filtered = catalog.distinctBy { it.uri }.filter { tr ->
            (!constraints.onlyLossless || isLosslessTrack(tr)) &&
                matchesDecade(tr, constraints.decadeFilter)
        }.ifEmpty { catalog.distinctBy { it.uri } }.take(120)

        // 1. Groq (if user configured their own API key)
        if (trimmedKey.isNotBlank()) {
            val groqDraft = withContext(Dispatchers.IO) {
                runCatching {
                    queryOpenAiCompatForRichDraft(
                        endpoint = GROQ_ENDPOINT,
                        model = GROQ_MODEL,
                        apiKey = trimmedKey,
                        providerLabel = "Groq IA",
                        mood = mood,
                        customPrompt = customPrompt,
                        constraints = constraints,
                        sample = filtered
                    )
                }.getOrNull()
            }
            if (groqDraft != null) return groqDraft
        }

        // 2. Zero-key Public AI (Pollinations.ai OpenAI-compatible)
        val publicAiDraft = withContext(Dispatchers.IO) {
            runCatching {
                queryOpenAiCompatForRichDraft(
                    endpoint = POLLINATIONS_ENDPOINT,
                    model = POLLINATIONS_MODEL,
                    apiKey = null,
                    providerLabel = "IA Pública gratis",
                    mood = mood,
                    customPrompt = customPrompt,
                    constraints = constraints,
                    sample = filtered
                )
            }.getOrNull()
        }
        if (publicAiDraft != null) return publicAiDraft

        // 3. Offline local intelligent curation
        return localDraft.copy(
            groqNote = "Sin conexión con IA online · usando curación local inteligente",
            aiProviderLabel = "Motor local"
        )
    }

    private fun queryOpenAiCompatForRichDraft(
        endpoint: String,
        model: String,
        apiKey: String?,
        providerLabel: String,
        mood: IzemPlaylistMood,
        customPrompt: String,
        constraints: AiPlaylistConstraints,
        sample: List<TrackEntity>
    ): AiPlaylistDraft? {
        val catalogLines = sample.mapIndexed { idx, tr ->
            "$idx|${tr.title}|${tr.artist}|${tr.genre}|${tr.year}|${tr.format}|${if (tr.isFavorite) "FAV" else ""}"
        }.joinToString("\n")

        val intent = buildString {
            append("Mood: ${mood.label}. Arco de energía: ${constraints.energyArc.label} (${constraints.energyArc.description}).")
            if (constraints.onlyLossless) append(" Prioriza FLAC/ALAC/WAV.")
            if (constraints.decadeFilter.isNotBlank() && constraints.decadeFilter != "todas") append(" Década: ${constraints.decadeFilter}.")
            if (constraints.seedQuery.isNotBlank()) append(" Semilla: ${constraints.seedQuery}.")
            if (customPrompt.isNotBlank()) append(" Petición: $customPrompt.")
        }

        val prompt = """
            Eres un director musical editorial para un reproductor Hi-Fi llamado Izem.
            Elige hasta ${constraints.targetTrackCount.coerceIn(4, 50)} índices del catálogo para: $intent
            Responde EXCLUSIVAMENTE en JSON válido:
            {"name":"Nombre evocador corto","description":"Descripción editorial en español (1 frase)","tags":"tag1, tag2, tag3","indices":[0,3,5]}
            Catálogo (idx|titulo|artista|genero|año|formato|fav):
            $catalogLines
        """.trimIndent()

        val body = JSONObject().apply {
            put("model", model)
            put("temperature", 0.45)
            if (!apiKey.isNullOrBlank()) {
                put("response_format", JSONObject().put("type", "json_object"))
            }
            put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", prompt)))
        }

        val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 7000
            readTimeout = 10000
            doOutput = true
            if (!apiKey.isNullOrBlank()) {
                setRequestProperty("Authorization", "Bearer $apiKey")
            }
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            setRequestProperty("User-Agent", "IZEM-HiFi-Player/1.0")
        }

        return try {
            conn.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            if (conn.responseCode !in 200..299) return null
            val raw = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            val content = JSONObject(raw).getJSONArray("choices").getJSONObject(0).getJSONObject("message").getString("content")
            val validIndices = extractTrackIndicesFromAiJson(content, sample.lastIndex)
            if (validIndices.isEmpty()) return null
            val picked = validIndices.map { sample[it] }
            val ordered = applyEnergyArcOrdering(picked, constraints.energyArc, mood)
            val parsedName = runCatching {
                JSONObject(content.substringAfter("{").substringBeforeLast("}").let { "{$it}" }).optString("name", "")
            }.getOrDefault("").trim()
            val parsedDesc = runCatching {
                JSONObject(content.substringAfter("{").substringBeforeLast("}").let { "{$it}" }).optString("description", "")
            }.getOrDefault("").trim()
            val parsedTags = runCatching {
                JSONObject(content.substringAfter("{").substringBeforeLast("}").let { "{$it}" }).optString("tags", "")
            }.getOrDefault("").trim()
            AiPlaylistDraft(
                suggestedName = parsedName.ifBlank { mood.defaultPlaylistName },
                suggestedDescription = parsedDesc.ifBlank { mood.subtitle },
                suggestedTags = parsedTags.ifBlank { "${mood.label}, ${constraints.energyArc.label}" },
                items = ordered.map { tr ->
                    CuratedDraftTrack(
                        track = tr,
                        reasonBadge = if (isLosslessTrack(tr)) "IA · ${tr.format.uppercase()}" else "Curada por IA"
                    )
                },
                poweredByGroq = true,
                aiProviderLabel = providerLabel
            )
        } catch (_: Exception) {
            null
        } finally {
            conn.disconnect()
        }
    }
}
