package com.example.miplayerv13.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

data class OnlineTrackMetadataCandidate(
    val title: String,
    val artist: String,
    val album: String,
    val year: String,
    val trackNumber: Int,
    val discNumber: Int,
    val genre: String,
    val artworkUrl600: String?
)

/**
 * Public, zero-API-key metadata lookup & artwork enricher powered by iTunes Search API.
 * Uses pure Kotlin string parsing so JVM unit tests run without org.json / Android stubs.
 */
object OnlineMetadataEnricher {

    private const val ITUNES_SEARCH_URL = "https://itunes.apple.com/search"
    private const val CONNECT_TIMEOUT_MS = 6_000
    private const val READ_TIMEOUT_MS = 6_000

    /**
     * Pure Kotlin parser for iTunes Search API JSON response.
     * Safe for JVM unit tests (no org.json dependency).
     */
    fun parseItunesSearchResponse(jsonBody: String): List<OnlineTrackMetadataCandidate> {
        if (jsonBody.isBlank()) return emptyList()
        val resultsStart = jsonBody.indexOf("\"results\"")
        if (resultsStart < 0) return emptyList()
        val arrayStart = jsonBody.indexOf('[', resultsStart)
        if (arrayStart < 0) return emptyList()

        val objects = splitTopLevelJsonObjects(jsonBody, arrayStart)
        return objects.mapNotNull { obj ->
            val title = extractJsonString(obj, "trackName") ?: return@mapNotNull null
            val artist = extractJsonString(obj, "artistName").orEmpty()
            val album = extractJsonString(obj, "collectionName").orEmpty()
            val releaseDate = extractJsonString(obj, "releaseDate").orEmpty()
            val year = Regex("\\b(19|20)\\d{2}\\b").find(releaseDate)?.value.orEmpty()
            val trackNo = extractJsonInt(obj, "trackNumber") ?: 0
            val discNo = extractJsonInt(obj, "discNumber") ?: 1
            val genre = extractJsonString(obj, "primaryGenreName").orEmpty()
            val rawArt = extractJsonString(obj, "artworkUrl100")
            val art600 = rawArt
                ?.replace("100x100bb.jpg", "600x600bb.jpg")
                ?.replace("100x100bb.png", "600x600bb.png")
                ?.takeIf { it.startsWith("http") }

            OnlineTrackMetadataCandidate(
                title = title,
                artist = artist,
                album = album,
                year = year,
                trackNumber = trackNo,
                discNumber = discNo,
                genre = genre,
                artworkUrl600 = art600
            )
        }
    }

    suspend fun searchMetadataOnline(
        title: String,
        artist: String,
        album: String = "",
        limit: Int = 5
    ): List<OnlineTrackMetadataCandidate> = withContext(Dispatchers.IO) {
        val cleanTitle = cleanQueryToken(title)
        val cleanArtist = cleanQueryToken(artist)
        val cleanAlbum = cleanQueryToken(album)
        val term = listOf(cleanArtist, cleanTitle, cleanAlbum.takeIf { cleanTitle.isBlank() }.orEmpty())
            .filter { it.isNotBlank() }
            .joinToString(" ")
            .trim()
        if (term.isBlank()) return@withContext emptyList()

        val encoded = runCatching { URLEncoder.encode(term, "UTF-8") }.getOrNull() ?: return@withContext emptyList()
        val urlStr = "$ITUNES_SEARCH_URL?term=$encoded&media=music&entity=song&limit=${limit.coerceIn(1, 10)}"

        val body = httpGetString(urlStr) ?: return@withContext emptyList()
        parseItunesSearchResponse(body)
    }

    suspend fun downloadArtworkToCache(
        context: Context,
        artworkUrl: String,
        trackKey: String
    ): String? = withContext(Dispatchers.IO) {
        if (!artworkUrl.startsWith("http")) return@withContext null
        runCatching {
            val dir = File(context.filesDir, "online_artwork").apply { mkdirs() }
            val safeName = trackKey.hashCode().toUInt().toString(16) + ".jpg"
            val outFile = File(dir, safeName)
            val conn = (URL(artworkUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                requestMethod = "GET"
                setRequestProperty("User-Agent", "IZEM-HiFi-Player/1.0")
            }
            try {
                if (conn.responseCode !in 200..299) return@withContext null
                conn.inputStream.use { input ->
                    outFile.outputStream().use { output ->
                        input.copyTo(output)
                    }
                }
            } finally {
                conn.disconnect()
            }
            if (outFile.exists() && outFile.length() > 1024L) {
                "file://${outFile.absolutePath}"
            } else null
        }.getOrNull()
    }

    internal fun httpGetString(urlStr: String): String? {
        return runCatching {
            val conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                connectTimeout = CONNECT_TIMEOUT_MS
                readTimeout = READ_TIMEOUT_MS
                requestMethod = "GET"
                setRequestProperty("User-Agent", "IZEM-HiFi-Player/1.0")
                setRequestProperty("Accept", "application/json")
            }
            try {
                if (conn.responseCode !in 200..299) return@runCatching null
                conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            } finally {
                conn.disconnect()
            }
        }.getOrNull()
    }

    internal fun cleanQueryToken(raw: String): String {
        return raw
            .replace(Regex("\\.(mp3|flac|m4a|alac|wav|ogg|opus|aac)$", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\([^)]*(remaster|live|preview|demo|edit|mix|version|deluxe)[^)]*\\)", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\[[^]]*]"), "")
            .replace("_", " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .let { if (it.equals("Artista desconocido", true) || it.equals("Desconocido", true)) "" else it }
    }

    internal fun splitTopLevelJsonObjects(json: String, arrayStartIdx: Int): List<String> {
        val objects = mutableListOf<String>()
        var i = arrayStartIdx + 1
        val len = json.length
        var inString = false
        var escape = false
        var depth = 0
        var objStart = -1

        while (i < len) {
            val c = json[i]
            if (escape) {
                escape = false
            } else if (c == '\\' && inString) {
                escape = true
            } else if (c == '"') {
                inString = !inString
            } else if (!inString) {
                when (c) {
                    '{' -> {
                        if (depth == 0) objStart = i
                        depth++
                    }
                    '}' -> {
                        depth--
                        if (depth == 0 && objStart >= 0) {
                            objects.add(json.substring(objStart, i + 1))
                            objStart = -1
                        }
                    }
                    ']' -> if (depth == 0) break
                }
            }
            i++
        }
        return objects
    }

    internal fun extractJsonString(jsonObj: String, key: String): String? {
        val needle = "\"$key\""
        var idx = jsonObj.indexOf(needle)
        while (idx >= 0) {
            var pos = idx + needle.length
            while (pos < jsonObj.length && jsonObj[pos].isWhitespace()) pos++
            if (pos < jsonObj.length && jsonObj[pos] == ':') {
                pos++
                while (pos < jsonObj.length && jsonObj[pos].isWhitespace()) pos++
                if (pos < jsonObj.length && jsonObj[pos] == '"') {
                    return readJsonStringLiteral(jsonObj, pos)
                }
                return null
            }
            idx = jsonObj.indexOf(needle, idx + needle.length)
        }
        return null
    }

    internal fun extractJsonInt(jsonObj: String, key: String): Int? {
        val needle = "\"$key\""
        var idx = jsonObj.indexOf(needle)
        while (idx >= 0) {
            var pos = idx + needle.length
            while (pos < jsonObj.length && jsonObj[pos].isWhitespace()) pos++
            if (pos < jsonObj.length && jsonObj[pos] == ':') {
                pos++
                while (pos < jsonObj.length && jsonObj[pos].isWhitespace()) pos++
                val start = pos
                while (pos < jsonObj.length && (jsonObj[pos].isDigit() || jsonObj[pos] == '-')) pos++
                return jsonObj.substring(start, pos).toIntOrNull()
            }
            idx = jsonObj.indexOf(needle, idx + needle.length)
        }
        return null
    }

    private fun readJsonStringLiteral(src: String, openQuoteIdx: Int): String {
        val sb = StringBuilder()
        var i = openQuoteIdx + 1
        while (i < src.length) {
            val c = src[i]
            if (c == '\\' && i + 1 < src.length) {
                when (val next = src[i + 1]) {
                    '"' -> sb.append('"')
                    '\\' -> sb.append('\\')
                    '/' -> sb.append('/')
                    'n' -> sb.append('\n')
                    'r' -> sb.append('\r')
                    't' -> sb.append('\t')
                    'u' -> {
                        if (i + 5 < src.length) {
                            val code = src.substring(i + 2, i + 6).toIntOrNull(16)
                            if (code != null) {
                                sb.append(code.toChar())
                                i += 4
                            }
                        }
                    }
                    else -> sb.append(next)
                }
                i += 2
            } else if (c == '"') {
                break
            } else {
                sb.append(c)
                i++
            }
        }
        return sb.toString()
    }
}
