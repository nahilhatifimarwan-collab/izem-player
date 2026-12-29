package com.example.miplayerv13.data

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

enum class LinerNotesSource(val badgeLabel: String) {
    EMBEDDED("Incrustado en archivo"),
    ONLINE_GROQ("AI · Groq"),
    ONLINE_WIKIPEDIA("Online · Wikipedia"),
    ONLINE_ITUNES("Online · iTunes"),
    NONE("Sin notas disponibles")
}

data class AlbumLinerNotesResult(
    val text: String,
    val copyrightOrLabel: String = "",
    val source: LinerNotesSource
)

/**
 * Album Booklet Liner Notes repository.
 * STRICT RULE: Always reads embedded file tags/comments FIRST; only queries online
 * (Wikipedia REST es -> en, plus iTunes album copyright) if embedded notes are missing.
 */
object AlbumLinerNotesRepository {

    private val memoryCache = ConcurrentHashMap<String, AlbumLinerNotesResult>()

    /**
     * Pure Kotlin priority resolver so JVM tests can verify embedded-always-first semantics.
     */
    fun resolveLinerNotesPriority(
        embeddedNotes: String?,
        onlineSummary: String?,
        onlineCopyright: String? = null,
        groqNotes: String? = null
    ): AlbumLinerNotesResult {
        val cleanEmbedded = embeddedNotes?.trim().orEmpty()
        if (cleanEmbedded.length >= 16) {
            return AlbumLinerNotesResult(
                text = cleanEmbedded,
                copyrightOrLabel = onlineCopyright?.trim().orEmpty(),
                source = LinerNotesSource.EMBEDDED
            )
        }
        val cleanGroq = groqNotes?.trim().orEmpty()
        if (cleanGroq.length >= 20) {
            return AlbumLinerNotesResult(
                text = cleanGroq,
                copyrightOrLabel = onlineCopyright?.trim().orEmpty(),
                source = LinerNotesSource.ONLINE_GROQ
            )
        }
        val cleanWiki = onlineSummary?.trim().orEmpty()
        if (cleanWiki.length >= 20) {
            return AlbumLinerNotesResult(
                text = cleanWiki,
                copyrightOrLabel = onlineCopyright?.trim().orEmpty(),
                source = LinerNotesSource.ONLINE_WIKIPEDIA
            )
        }
        val cleanCopy = onlineCopyright?.trim().orEmpty()
        if (cleanCopy.isNotBlank()) {
            return AlbumLinerNotesResult(
                text = cleanCopy,
                copyrightOrLabel = "",
                source = LinerNotesSource.ONLINE_ITUNES
            )
        }
        return AlbumLinerNotesResult(
            text = "",
            copyrightOrLabel = "",
            source = LinerNotesSource.NONE
        )
    }

    /**
     * Pure Kotlin Wikipedia REST summary parser (extracts "extract" without org.json).
     */
    fun parseWikipediaExtract(jsonBody: String): String? {
        if (jsonBody.isBlank()) return null
        val type = OnlineMetadataEnricher.extractJsonString(jsonBody, "type")
        if (type == "disambiguation") return null
        return OnlineMetadataEnricher.extractJsonString(jsonBody, "extract")
            ?.trim()
            ?.takeIf { it.length >= 20 }
    }

    suspend fun loadAlbumLinerNotes(
        context: Context,
        trackUri: String?,
        albumTitle: String,
        artistName: String,
        onlineAllowed: Boolean = true,
        groqApiKey: String? = null
    ): AlbumLinerNotesResult = withContext(Dispatchers.IO) {
        val cacheKey = "${albumTitle.trim().lowercase()}|${artistName.trim().lowercase()}|${trackUri.orEmpty()}"
        memoryCache[cacheKey]?.let { return@withContext it }

        // 1. ALWAYS inspect embedded file metadata/comment/compilation notes first
        val embedded = extractEmbeddedNotes(context, trackUri)
        if (!embedded.isNullOrBlank() && embedded.length >= 16) {
            val result = resolveLinerNotesPriority(embeddedNotes = embedded, onlineSummary = null)
            memoryCache[cacheKey] = result
            return@withContext result
        }

        if (!onlineAllowed || albumTitle.isBlank()) {
            return@withContext AlbumLinerNotesResult("", "", LinerNotesSource.NONE)
        }

        // 2. Check SharedPreferences lightweight cache
        val prefs = context.getSharedPreferences("izem_liner_notes_cache", Context.MODE_PRIVATE)
        val prefKey = "note_${(albumTitle + "|" + artistName).lowercase().hashCode()}"
        val cachedText = prefs.getString(prefKey, null)
        val cachedCopy = prefs.getString("${prefKey}_copy", "") ?: ""
        val cachedSrcName = prefs.getString("${prefKey}_src", null)
        if (!cachedText.isNullOrBlank() && cachedSrcName != null) {
            val src = LinerNotesSource.entries.find { it.name == cachedSrcName } ?: LinerNotesSource.ONLINE_WIKIPEDIA
            val restored = AlbumLinerNotesResult(cachedText, cachedCopy, src)
            memoryCache[cacheKey] = restored
            return@withContext restored
        }

        // 3. Online fallback: Groq AI (if user configured key) -> Wikipedia REST (es -> en) -> iTunes copyright
        val cleanAlbum = OnlineMetadataEnricher.cleanQueryToken(albumTitle)
        val cleanArtist = OnlineMetadataEnricher.cleanQueryToken(artistName)
        val effectiveGroqKey = groqApiKey?.trim()?.takeIf { it.isNotEmpty() }
            ?: context.getSharedPreferences("izem_studio_prefs", Context.MODE_PRIVATE)
                .getString("groq_api_key", "")?.trim()?.takeIf { it.isNotEmpty() }
        val langTag = java.util.Locale.getDefault().language.ifBlank { "en" }
        val groqSummary = if (effectiveGroqKey != null) {
            fetchGroqAlbumNotes(cleanAlbum, cleanArtist, effectiveGroqKey, langTag)
        } else null
        val wikiSummary = if (groqSummary.isNullOrBlank()) fetchWikipediaAlbumSummary(cleanAlbum, cleanArtist) else null
        val itunesCopy = fetchItunesAlbumCopyright(cleanAlbum, cleanArtist)

        val resolved = resolveLinerNotesPriority(
            embeddedNotes = embedded,
            onlineSummary = wikiSummary,
            onlineCopyright = itunesCopy,
            groqNotes = groqSummary
        )

        if (resolved.source != LinerNotesSource.NONE && resolved.text.isNotBlank()) {
            memoryCache[cacheKey] = resolved
            prefs.edit()
                .putString(prefKey, resolved.text)
                .putString("${prefKey}_copy", resolved.copyrightOrLabel)
                .putString("${prefKey}_src", resolved.source.name)
                .apply()
        }
        resolved
    }

    private fun extractEmbeddedNotes(context: Context, trackUri: String?): String? {
        if (trackUri.isNullOrBlank()) return null
        return runCatching {
            val uri = Uri.parse(trackUri)
            val mmr = MediaMetadataRetriever()
            try {
                if (uri.scheme == "file" && !uri.path.isNullOrBlank()) {
                    mmr.setDataSource(uri.path)
                } else {
                    mmr.setDataSource(context, uri)
                }
                val writer = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_WRITER)?.trim().orEmpty()
                val composer = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_COMPOSER)?.trim().orEmpty()
                val albumArtist = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST)?.trim().orEmpty()
                val compilation = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_COMPILATION)?.trim().orEmpty()
                // Prefer actual prose notes if present in composer/writer/compilation tags (> 24 chars)
                listOf(writer, composer, compilation)
                    .firstOrNull { it.length >= 24 && !it.equals(albumArtist, true) }
            } finally {
                runCatching { mmr.release() }
            }
        }.getOrNull()
    }

    private fun fetchGroqAlbumNotes(album: String, artist: String, apiKey: String, lang: String): String? {
        if (album.isBlank() && artist.isBlank()) return null
        return runCatching {
            val langName = if (lang.startsWith("es")) "Spanish" else "English"
            val prompt = "Write concise, fascinating vinyl sleeve liner notes (3-4 short sentences, no markdown bullets) in $langName about the album \"$album\" by \"$artist\": mention recording era, production trivia, and what makes it special. Stick strictly to real music history."
            val escapedPrompt = prompt.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ")
            val body = """{"model":"llama-3.1-8b-instant","temperature":0.6,"max_tokens":260,"messages":[{"role":"system","content":"You are a concise, knowledgeable vinyl sleeve liner-notes historian."},{"role":"user","content":"$escapedPrompt"}]}"""
            val conn = (java.net.URL("https://api.groq.com/openai/v1/chat/completions").openConnection() as java.net.HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 7_000
                readTimeout = 10_000
                doOutput = true
                setRequestProperty("Authorization", "Bearer $apiKey")
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            }
            try {
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                if (conn.responseCode !in 200..299) return@runCatching null
                val resp = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                OnlineMetadataEnricher.extractJsonString(resp, "content")
                    ?.replace("\\n", "\n")
                    ?.replace("\\\"", "\"")
                    ?.trim()
                    ?.takeIf { it.length >= 24 }
            } finally {
                conn.disconnect()
            }
        }.getOrNull()
    }

    private fun fetchWikipediaAlbumSummary(album: String, artist: String): String? {
        val candidates = buildList {
            if (album.isNotBlank() && artist.isNotBlank()) {
                add("es" to "$album (álbum de $artist)")
                add("es" to "$album ($artist)")
            }
            if (album.isNotBlank()) {
                add("es" to "$album (álbum)")
                add("es" to album)
            }
            if (album.isNotBlank() && artist.isNotBlank()) {
                add("en" to "$album ($artist album)")
                add("en" to "$album (album)")
            }
            if (album.isNotBlank()) {
                add("en" to album)
            }
        }
        for ((lang, title) in candidates) {
            val slug = runCatching {
                URLEncoder.encode(title.replace(' ', '_'), "UTF-8").replace("+", "_")
            }.getOrNull() ?: continue
            val url = "https://$lang.wikipedia.org/api/rest_v1/page/summary/$slug"
            val body = OnlineMetadataEnricher.httpGetString(url) ?: continue
            val extract = parseWikipediaExtract(body)
            if (!extract.isNullOrBlank()) {
                // Keep only album/music-relevant extracts to avoid unrelated homonyms
                val lower = extract.lowercase()
                val looksMusical = listOf("álbum", "album", "disco", "canción", "song", "música", "music", "band", "cantante", "artist", "lanzado", "released", "studio", "estudio").any { lower.contains(it) } ||
                    (artist.isNotBlank() && lower.contains(artist.lowercase().substringBefore(" ")))
                if (looksMusical) return extract
            }
        }
        return null
    }

    private fun fetchItunesAlbumCopyright(album: String, artist: String): String? {
        val term = listOf(artist, album).filter { it.isNotBlank() }.joinToString(" ").trim()
        if (term.isBlank()) return null
        val encoded = runCatching { URLEncoder.encode(term, "UTF-8") }.getOrNull() ?: return null
        val url = "https://itunes.apple.com/search?term=$encoded&media=music&entity=album&limit=3"
        val body = OnlineMetadataEnricher.httpGetString(url) ?: return null
        val resultsStart = body.indexOf("\"results\"")
        if (resultsStart < 0) return null
        val arrStart = body.indexOf('[', resultsStart)
        if (arrStart < 0) return null
        val objs = OnlineMetadataEnricher.splitTopLevelJsonObjects(body, arrStart)
        for (obj in objs) {
            val copyright = OnlineMetadataEnricher.extractJsonString(obj, "copyright")?.trim().orEmpty()
            val release = OnlineMetadataEnricher.extractJsonString(obj, "releaseDate")?.take(10).orEmpty()
            if (copyright.isNotBlank() || release.isNotBlank()) {
                return buildString {
                    if (release.isNotBlank()) append("Lanzamiento: $release")
                    if (copyright.isNotBlank()) {
                        if (isNotEmpty()) append("\n")
                        append(copyright)
                    }
                }
            }
        }
        return null
    }
}
