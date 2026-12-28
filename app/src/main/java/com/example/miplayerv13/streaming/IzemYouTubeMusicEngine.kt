package com.example.miplayerv13.streaming

import com.example.miplayerv13.database.TrackEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

const val IZEM_YT_SCHEME = "izem-yt://"

fun isYouTubeStreamUri(uri: String?): Boolean =
    uri != null && uri.startsWith(IZEM_YT_SCHEME, ignoreCase = true)

fun extractYouTubeVideoId(uri: String?): String? {
    if (!isYouTubeStreamUri(uri)) return null
    val id = uri!!.substring(IZEM_YT_SCHEME.length).trim()
    return id.takeIf { it.isNotEmpty() }
}

fun buildYouTubeStreamUri(videoId: String): String = "$IZEM_YT_SCHEME${videoId.trim()}"

/**
 * Upscales Google/YouTube Music thumbnail URLs to crisp 544x544 square artwork
 * (matching BitChord's square cover standard).
 */
internal fun upscaleYtThumbnailUrl(rawUrl: String?): String? {
    val u = rawUrl?.trim().orEmpty()
    if (u.isEmpty()) return null
    val normalized = if (u.startsWith("//")) "https:$u" else u
    return when {
        normalized.contains("lh3.googleusercontent.com") || normalized.contains("yt3.ggpht.com") -> {
            val base = normalized.substringBefore("=")
            "$base=w544-h544-l90-rj"
        }
        normalized.contains("i.ytimg.com/vi/") -> {
            normalized.replace("hqdefault.jpg", "maxresdefault.jpg")
                .replace("mqdefault.jpg", "hqdefault.jpg")
        }
        else -> normalized
    }
}

/**
 * Parses YouTube Music duration text (`"3:45"`, `"1:02:10"`) into milliseconds.
 */
internal fun parseYtDurationTextMs(raw: String?): Long {
    val clean = raw?.trim().orEmpty()
    if (clean.isEmpty()) return 0L
    val parts = clean.split(":").mapNotNull { it.trim().toLongOrNull() }
    return when (parts.size) {
        2 -> (parts[0] * 60L + parts[1]) * 1000L
        3 -> (parts[0] * 3600L + parts[1] * 60L + parts[2]) * 1000L
        else -> 0L
    }
}

enum class YtSearchFilter(val params: String?) {
    ALL(null),
    SONGS("EgWKAQIIAWoKEAkQBRAKEAMQBA%3D%3D"),
    ALBUMS("EgWKAQIYAWoKEAkQBRAKEAMQBA%3D%3D"),
    ARTISTS("EgWKAQIgAWoKEAkQBRAKEAMQBA%3D%3D"),
    PLAYLISTS("EgWKAQIoAWoKEAkQBRAKEAMQBA%3D%3D")
}

enum class YtBrowseKind { ALBUM, ARTIST, PLAYLIST }

data class YtBrowseCard(
    val browseId: String,
    val title: String,
    val subtitle: String,
    val artworkUrl: String?,
    val kind: YtBrowseKind
)

data class YtSearchResults(
    val songs: List<TrackEntity> = emptyList(),
    val albums: List<YtBrowseCard> = emptyList(),
    val artists: List<YtBrowseCard> = emptyList(),
    val playlists: List<YtBrowseCard> = emptyList()
)

data class YtShelf(
    val title: String,
    val songs: List<TrackEntity> = emptyList(),
    val cards: List<YtBrowseCard> = emptyList()
)

data class ResolvedAudioStream(
    val videoId: String,
    val url: String,
    val mimeType: String,
    val bitrateKbps: Int,
    val userAgent: String,
    val origin: String? = null,
    val expiresAtEpochSec: Long = 0L
) {
    fun isExpired(nowEpochSec: Long = System.currentTimeMillis() / 1000L): Boolean =
        expiresAtEpochSec > 0L && nowEpochSec >= (expiresAtEpochSec - 120L)
}

internal data class YtPlayerIdentity(
    val clientName: String,
    val clientVersion: String,
    val userAgent: String,
    val origin: String? = null,
    val clientIdHeader: String? = null
)

/**
 * Pure Kotlin YouTube Music InnerTube engine for IZEM Streaming Player.
 * Inspired by BitChord-1.12 (`Innertube.kt`, `PlayerClient.kt`, `InnertubeParser.kt`):
 * - Uses `WEB_REMIX` for search, browse, charts/explore, and radio up-next.
 * - Uses native client cascade (`ANDROID_VR` -> `IOS` -> `ANDROID_MUSIC`) with `visitorData`
 *   to obtain direct adaptive audio stream URLs and exact matching `User-Agent` headers.
 * - Zero third-party HTTP/JSON dependencies: 100% JVM unit-testable.
 */
object IzemYouTubeMusicEngine {

    private const val MUSIC_API_BASE = "https://music.youtube.com/youtubei/v1"
    private const val YOUTUBE_API_BASE = "https://www.youtube.com/youtubei/v1"
    private const val MUSIC_ORIGIN = "https://music.youtube.com"
    private const val WEB_USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/141.0.0.0 Safari/537.36"
    private const val WEB_REMIX_VERSION = "1.20260707.12.00"
    private const val CONNECT_TIMEOUT_MS = 8_000
    private const val READ_TIMEOUT_MS = 10_000

    private val STREAM_CLIENTS = listOf(
        YtPlayerIdentity(
            clientName = "ANDROID_VR",
            clientVersion = "1.65.10",
            userAgent = "com.google.android.apps.youtube.vr.oculus/1.65.10 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip",
            clientIdHeader = "28"
        ),
        YtPlayerIdentity(
            clientName = "IOS",
            clientVersion = "21.26.4",
            userAgent = "com.google.ios.youtube/21.26.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)",
            clientIdHeader = "5"
        ),
        YtPlayerIdentity(
            clientName = "ANDROID_MUSIC",
            clientVersion = "8.39.42",
            userAgent = "com.google.android.apps.youtube.music/8.39.42 (Linux; U; Android 15; en_US; Pixel 9 Pro; Build/AP4A.250205.002) gzip",
            clientIdHeader = "21"
        )
    )

    private val visitorMutex = Mutex()
    @Volatile
    private var cachedVisitorData: String? = null
    private val streamCache = ConcurrentHashMap<String, ResolvedAudioStream>()

    fun clearStreamCache() {
        streamCache.clear()
    }

    suspend fun ensureVisitorData(forceRefresh: Boolean = false): String? {
        if (!forceRefresh && !cachedVisitorData.isNullOrBlank()) return cachedVisitorData
        return visitorMutex.withLock {
            if (!forceRefresh && !cachedVisitorData.isNullOrBlank()) return@withLock cachedVisitorData
            val minted = withContext(Dispatchers.IO) {
                runCatching {
                    val body = """{"context":{"client":{"clientName":"WEB_REMIX","clientVersion":"$WEB_REMIX_VERSION","hl":"en","gl":"US"}}}"""
                    val resp = postJson(
                        url = "$MUSIC_API_BASE/visitor_id?prettyPrint=false",
                        body = body,
                        userAgent = WEB_USER_AGENT,
                        origin = MUSIC_ORIGIN,
                        clientId = "67",
                        clientVersion = WEB_REMIX_VERSION
                    )
                    val root = parseJsonValue(resp) as? Map<*, *>
                    val responseCtx = root?.get("responseContext") as? Map<*, *>
                    responseCtx?.get("visitorData")?.toString()?.takeIf { it.isNotBlank() }
                }.getOrNull()
            }
            if (!minted.isNullOrBlank()) cachedVisitorData = minted
            cachedVisitorData
        }
    }

    suspend fun searchMusic(
        query: String,
        filter: YtSearchFilter = YtSearchFilter.ALL
    ): YtSearchResults = withContext(Dispatchers.IO) {
        val clean = query.trim()
        if (clean.isEmpty()) return@withContext YtSearchResults()
        val visitor = ensureVisitorData()
        val hl = Locale.getDefault().language.ifBlank { "en" }
        val gl = Locale.getDefault().country.ifBlank { "US" }
        val paramsJson = filter.params?.let { ""","params":"$it"""" }.orEmpty()
        val visitorJson = visitor?.let { ""","visitorData":"${escapeJson(it)}"""" }.orEmpty()
        val body = """{"context":{"client":{"clientName":"WEB_REMIX","clientVersion":"$WEB_REMIX_VERSION","hl":"$hl","gl":"$gl"$visitorJson}},"query":"${escapeJson(clean)}"$paramsJson}"""

        val resp = runCatching {
            postJson(
                url = "$MUSIC_API_BASE/search?prettyPrint=false",
                body = body,
                userAgent = WEB_USER_AGENT,
                origin = MUSIC_ORIGIN,
                clientId = "67",
                clientVersion = WEB_REMIX_VERSION,
                visitorData = visitor
            )
        }.getOrNull() ?: return@withContext YtSearchResults()

        parseSearchResponseJson(resp)
    }

    suspend fun fetchExploreShelves(): List<YtShelf> = withContext(Dispatchers.IO) {
        val visitor = ensureVisitorData()
        val hl = Locale.getDefault().language.ifBlank { "en" }
        val gl = Locale.getDefault().country.ifBlank { "US" }
        val visitorJson = visitor?.let { ""","visitorData":"${escapeJson(it)}"""" }.orEmpty()
        val body = """{"context":{"client":{"clientName":"WEB_REMIX","clientVersion":"$WEB_REMIX_VERSION","hl":"$hl","gl":"$gl"$visitorJson}},"browseId":"FEmusic_explore"}"""

        val resp = runCatching {
            postJson(
                url = "$MUSIC_API_BASE/browse?prettyPrint=false",
                body = body,
                userAgent = WEB_USER_AGENT,
                origin = MUSIC_ORIGIN,
                clientId = "67",
                clientVersion = WEB_REMIX_VERSION,
                visitorData = visitor
            )
        }.getOrNull() ?: return@withContext emptyList()

        parseExploreShelvesJson(resp)
    }

    suspend fun fetchBrowseTracks(browseId: String): List<TrackEntity> = withContext(Dispatchers.IO) {
        val cleanId = browseId.trim()
        if (cleanId.isEmpty()) return@withContext emptyList()
        val visitor = ensureVisitorData()
        val hl = Locale.getDefault().language.ifBlank { "en" }
        val gl = Locale.getDefault().country.ifBlank { "US" }
        val visitorJson = visitor?.let { ""","visitorData":"${escapeJson(it)}"""" }.orEmpty()
        val body = """{"context":{"client":{"clientName":"WEB_REMIX","clientVersion":"$WEB_REMIX_VERSION","hl":"$hl","gl":"$gl"$visitorJson}},"browseId":"${escapeJson(cleanId)}"}"""

        val resp = runCatching {
            postJson(
                url = "$MUSIC_API_BASE/browse?prettyPrint=false",
                body = body,
                userAgent = WEB_USER_AGENT,
                origin = MUSIC_ORIGIN,
                clientId = "67",
                clientVersion = WEB_REMIX_VERSION,
                visitorData = visitor
            )
        }.getOrNull() ?: return@withContext emptyList()

        parseSearchResponseJson(resp).songs
    }

    suspend fun fetchRadioUpNext(videoId: String): List<TrackEntity> = withContext(Dispatchers.IO) {
        val cleanId = videoId.trim()
        if (cleanId.isEmpty()) return@withContext emptyList()
        val visitor = ensureVisitorData()
        val hl = Locale.getDefault().language.ifBlank { "en" }
        val gl = Locale.getDefault().country.ifBlank { "US" }
        val visitorJson = visitor?.let { ""","visitorData":"${escapeJson(it)}"""" }.orEmpty()
        val body = """{"context":{"client":{"clientName":"WEB_REMIX","clientVersion":"$WEB_REMIX_VERSION","hl":"$hl","gl":"$gl"$visitorJson}},"videoId":"${escapeJson(cleanId)}","playlistId":"RDAMVM${escapeJson(cleanId)}","isAudioOnly":true}"""

        val resp = runCatching {
            postJson(
                url = "$MUSIC_API_BASE/next?prettyPrint=false",
                body = body,
                userAgent = WEB_USER_AGENT,
                origin = MUSIC_ORIGIN,
                clientId = "67",
                clientVersion = WEB_REMIX_VERSION,
                visitorData = visitor
            )
        }.getOrNull() ?: return@withContext emptyList()

        parseRadioNextJson(resp)
    }

    /**
     * Resolves a direct playable audio stream URL for [videoId] using BitChord's native
     * InnerTube client cascade (`ANDROID_VR` -> `IOS` -> `ANDROID_MUSIC`).
     */
    suspend fun resolveAudioStream(
        videoId: String,
        forceRefresh: Boolean = false
    ): ResolvedAudioStream? = withContext(Dispatchers.IO) {
        val cleanId = videoId.trim()
        if (cleanId.isEmpty()) return@withContext null

        if (!forceRefresh) {
            streamCache[cleanId]?.let { cached ->
                if (!cached.isExpired()) return@withContext cached
            }
        }

        val visitor = ensureVisitorData(forceRefresh = forceRefresh)
        for (client in STREAM_CLIENTS) {
            val visitorJson = visitor?.let { ""","visitorData":"${escapeJson(it)}"""" }.orEmpty()
            val body = """{"context":{"client":{"clientName":"${client.clientName}","clientVersion":"${client.clientVersion}","hl":"en","gl":"US"$visitorJson}},"videoId":"${escapeJson(cleanId)}","contentCheckOk":true,"racyCheckOk":true}"""
            val resp = runCatching {
                postJson(
                    url = "$YOUTUBE_API_BASE/player?prettyPrint=false",
                    body = body,
                    userAgent = client.userAgent,
                    origin = client.origin,
                    clientId = client.clientIdHeader,
                    clientVersion = client.clientVersion,
                    visitorData = visitor
                )
            }.getOrNull() ?: continue

            val resolved = parseBestAudioStreamJson(resp, cleanId, client)
            if (resolved != null) {
                streamCache[cleanId] = resolved
                return@withContext resolved
            }
        }
        null
    }

    /**
     * Blocking variant for ExoPlayer's background loader thread (`DataSource.open`).
     */
    fun resolveAudioStreamBlocking(videoId: String): ResolvedAudioStream? {
        val cleanId = videoId.trim()
        if (cleanId.isEmpty()) return null
        streamCache[cleanId]?.let { cached ->
            if (!cached.isExpired()) return cached
        }
        return kotlinx.coroutines.runBlocking {
            resolveAudioStream(cleanId, forceRefresh = false)
        }
    }

    // =========================================================================
    // Pure Kotlin JSON Parsers (100% JVM unit-testable)
    // =========================================================================

    internal fun parseBestAudioStreamJson(
        jsonText: String,
        videoId: String,
        client: YtPlayerIdentity
    ): ResolvedAudioStream? {
        val root = runCatching { parseJsonValue(jsonText) as? Map<*, *> }.getOrNull() ?: return null
        val playability = root["playabilityStatus"] as? Map<*, *>
        val status = playability?.get("status")?.toString()
        if (status != null && !status.equals("OK", ignoreCase = true)) return null

        val streamingData = root["streamingData"] as? Map<*, *> ?: return null
        val adaptive = (streamingData["adaptiveFormats"] as? List<*>) ?: emptyList<Any?>()
        val formats = (streamingData["formats"] as? List<*>) ?: emptyList<Any?>()
        val all = adaptive + formats

        val candidates = all.mapNotNull { entry ->
            val o = entry as? Map<*, *> ?: return@mapNotNull null
            val mime = o["mimeType"]?.toString().orEmpty()
            if (!mime.startsWith("audio/", ignoreCase = true)) return@mapNotNull null
            val url = o["url"]?.toString()?.trim().orEmpty()
            if (url.isEmpty()) return@mapNotNull null
            val bitrate = ((o["bitrate"] as? Number)?.toInt() ?: (o["averageBitrate"] as? Number)?.toInt() ?: 0) / 1000
            val isOpus = mime.contains("opus", ignoreCase = true) || mime.contains("webm", ignoreCase = true)
            val expireSec = extractExpireEpochSec(url)
            val stream = ResolvedAudioStream(
                videoId = videoId,
                url = url,
                mimeType = mime.substringBefore(";").trim(),
                bitrateKbps = bitrate.coerceAtLeast(64),
                userAgent = client.userAgent,
                origin = client.origin,
                expiresAtEpochSec = expireSec
            )
            // Prefer Opus/WebM and highest audio bitrate
            val rank = (if (isOpus) 10_000 else 0) + bitrate
            rank to stream
        }

        return candidates.maxByOrNull { it.first }?.second
    }

    internal fun extractExpireEpochSec(url: String): Long {
        val match = Regex("""[?&]expire=(\d+)""").find(url) ?: return 0L
        return match.groupValues[1].toLongOrNull() ?: 0L
    }

    internal fun parseSearchResponseJson(jsonText: String): YtSearchResults {
        val root = runCatching { parseJsonValue(jsonText) }.getOrNull() ?: return YtSearchResults()
        val songs = mutableListOf<TrackEntity>()
        val albums = mutableListOf<YtBrowseCard>()
        val artists = mutableListOf<YtBrowseCard>()
        val playlists = mutableListOf<YtBrowseCard>()
        val seenSongs = HashSet<String>()
        val seenBrowse = HashSet<String>()

        val renderers = collectNodesByKey(root, "musicResponsiveListItemRenderer")
        for (renderer in renderers) {
            val map = renderer as? Map<*, *> ?: continue
            val browseCard = parseBrowseCard(map)
            if (browseCard != null) {
                if (seenBrowse.add(browseCard.browseId)) {
                    when (browseCard.kind) {
                        YtBrowseKind.ALBUM -> albums.add(browseCard)
                        YtBrowseKind.ARTIST -> artists.add(browseCard)
                        YtBrowseKind.PLAYLIST -> playlists.add(browseCard)
                    }
                }
                continue
            }
            val song = parseResponsiveSong(map)
            if (song != null && seenSongs.add(song.uri)) {
                songs.add(song)
            }
        }

        // Also collect two-row items (albums/playlists/songs in browse/explore)
        val twoRowItems = collectNodesByKey(root, "musicTwoRowItemRenderer")
        for (item in twoRowItems) {
            val map = item as? Map<*, *> ?: continue
            val parsed = parseTwoRowItem(map)
            when (parsed) {
                is TrackEntity -> if (seenSongs.add(parsed.uri)) songs.add(parsed)
                is YtBrowseCard -> if (seenBrowse.add(parsed.browseId)) {
                    when (parsed.kind) {
                        YtBrowseKind.ALBUM -> albums.add(parsed)
                        YtBrowseKind.ARTIST -> artists.add(parsed)
                        YtBrowseKind.PLAYLIST -> playlists.add(parsed)
                    }
                }
            }
        }

        return YtSearchResults(
            songs = songs,
            albums = albums,
            artists = artists,
            playlists = playlists
        )
    }

    internal fun parseExploreShelvesJson(jsonText: String): List<YtShelf> {
        val root = runCatching { parseJsonValue(jsonText) }.getOrNull() ?: return emptyList()
        val carousels = collectNodesByKey(root, "musicCarouselShelfRenderer")
        val shelves = mutableListOf<YtShelf>()
        for (carouselAny in carousels) {
            val carousel = carouselAny as? Map<*, *> ?: continue
            val header = carousel["header"] as? Map<*, *>
            val headerRenderer = header?.get("musicCarouselShelfBasicHeaderRenderer") as? Map<*, *>
            val title = extractRunsText(headerRenderer?.get("title")).ifBlank { continue }
            val contents = carousel["contents"] as? List<*> ?: continue
            val songs = mutableListOf<TrackEntity>()
            val cards = mutableListOf<YtBrowseCard>()
            for (c in contents) {
                val cm = c as? Map<*, *> ?: continue
                (cm["musicResponsiveListItemRenderer"] as? Map<*, *>)?.let { r ->
                    parseResponsiveSong(r)?.let { songs.add(it) }
                }
                (cm["musicTwoRowItemRenderer"] as? Map<*, *>)?.let { t ->
                    when (val parsed = parseTwoRowItem(t)) {
                        is TrackEntity -> songs.add(parsed)
                        is YtBrowseCard -> cards.add(parsed)
                    }
                }
            }
            if (songs.isNotEmpty() || cards.isNotEmpty()) {
                shelves.add(YtShelf(title = title, songs = songs, cards = cards))
            }
        }
        return shelves
    }

    internal fun parseRadioNextJson(jsonText: String): List<TrackEntity> {
        val root = runCatching { parseJsonValue(jsonText) }.getOrNull() ?: return emptyList()
        val panels = collectNodesByKey(root, "playlistPanelVideoRenderer")
        val seen = HashSet<String>()
        val result = mutableListOf<TrackEntity>()
        for (pAny in panels) {
            val p = pAny as? Map<*, *> ?: continue
            val videoId = p["videoId"]?.toString()?.trim().orEmpty()
            if (videoId.isEmpty() || !seen.add(videoId)) continue
            val title = extractRunsText(p["title"]).ifBlank { continue }
            val byline = extractRunsText(p["shortBylineText"]).ifBlank { extractRunsText(p["longBylineText"]) }
            val artist = byline.substringBefore("•").trim().ifBlank { "YouTube Music" }
            val durMs = parseYtDurationTextMs(extractRunsText(p["lengthText"]))
            val thumb = upscaleYtThumbnailUrl(extractLastThumbnailUrl(p["thumbnail"]))
            result.add(
                TrackEntity(
                    uri = buildYouTubeStreamUri(videoId),
                    title = title,
                    artist = artist,
                    album = "YouTube Music",
                    year = "",
                    albumArtPath = thumb,
                    format = "STREAM",
                    durationMs = durMs
                )
            )
        }
        return result
    }

    private fun parseResponsiveSong(map: Map<*, *>): TrackEntity? {
        val playlistItemData = map["playlistItemData"] as? Map<*, *>
        val overlay = map["overlay"] as? Map<*, *>
        val videoId = playlistItemData?.get("videoId")?.toString()?.trim()
            ?: findFirstStringByKey(overlay, "videoId")
            ?: findFirstStringByKey(map["flexColumns"], "videoId")
            ?: return null
        if (videoId.isBlank()) return null

        val flexColumns = map["flexColumns"] as? List<*> ?: emptyList<Any?>()
        val title = extractFlexColumnText(flexColumns.getOrNull(0)).ifBlank { return null }
        val subtitleParts = extractFlexColumnRuns(flexColumns.getOrNull(1))
            .map { it.trim() }
            .filter { it.isNotBlank() && it != "•" && it != "·" }

        var durationMs = 0L
        val nonDurParts = mutableListOf<String>()
        for (part in subtitleParts) {
            val d = parseYtDurationTextMs(part)
            if (d > 0L && durationMs == 0L) {
                durationMs = d
            } else if (!part.equals("Song", ignoreCase = true) && !part.equals("Canción", ignoreCase = true) && !part.equals("Video", ignoreCase = true)) {
                nonDurParts.add(part)
            }
        }
        if (durationMs == 0L) {
            val fixedCols = map["fixedColumns"] as? List<*>
            val fixedText = extractFlexColumnText(fixedCols?.firstOrNull())
            durationMs = parseYtDurationTextMs(fixedText)
        }

        val artist = nonDurParts.getOrNull(0)?.ifBlank { null } ?: "YouTube Music"
        val album = nonDurParts.getOrNull(1)?.ifBlank { null } ?: "YouTube Music"
        val thumb = upscaleYtThumbnailUrl(extractLastThumbnailUrl(map["thumbnail"]))

        return TrackEntity(
            uri = buildYouTubeStreamUri(videoId),
            title = title,
            artist = artist,
            album = album,
            year = "",
            albumArtPath = thumb,
            format = "STREAM",
            durationMs = durationMs
        )
    }

    private fun parseBrowseCard(map: Map<*, *>): YtBrowseCard? {
        val nav = map["navigationEndpoint"] as? Map<*, *> ?: return null
        val browseEp = nav["browseEndpoint"] as? Map<*, *> ?: return null
        val browseId = browseEp["browseId"]?.toString()?.trim().orEmpty()
        if (browseId.isEmpty()) return null
        val pageType = findFirstStringByKey(browseEp, "pageType").orEmpty()
        val kind = when {
            pageType.contains("ALBUM", ignoreCase = true) || browseId.startsWith("MPREb_") -> YtBrowseKind.ALBUM
            pageType.contains("ARTIST", ignoreCase = true) || browseId.startsWith("UC") -> YtBrowseKind.ARTIST
            pageType.contains("PLAYLIST", ignoreCase = true) || browseId.startsWith("VL") -> YtBrowseKind.PLAYLIST
            else -> return null
        }
        val flexColumns = map["flexColumns"] as? List<*> ?: emptyList<Any?>()
        val title = extractFlexColumnText(flexColumns.getOrNull(0)).ifBlank { return null }
        val subtitle = extractFlexColumnText(flexColumns.getOrNull(1))
        val thumb = upscaleYtThumbnailUrl(extractLastThumbnailUrl(map["thumbnail"]))
        return YtBrowseCard(browseId = browseId, title = title, subtitle = subtitle, artworkUrl = thumb, kind = kind)
    }

    private fun parseTwoRowItem(map: Map<*, *>): Any? {
        val title = extractRunsText(map["title"]).ifBlank { return null }
        val subtitle = extractRunsText(map["subtitle"])
        val thumb = upscaleYtThumbnailUrl(extractLastThumbnailUrl(map["thumbnailRenderer"]))
        val nav = map["navigationEndpoint"] as? Map<*, *> ?: return null

        val watchEp = nav["watchEndpoint"] as? Map<*, *>
        val videoId = watchEp?.get("videoId")?.toString()?.trim()
        if (!videoId.isNullOrBlank()) {
            val artist = subtitle.substringBefore("•").trim().ifBlank { "YouTube Music" }
            return TrackEntity(
                uri = buildYouTubeStreamUri(videoId),
                title = title,
                artist = artist,
                album = "YouTube Music",
                year = "",
                albumArtPath = thumb,
                format = "STREAM"
            )
        }

        val browseEp = nav["browseEndpoint"] as? Map<*, *> ?: return null
        val browseId = browseEp["browseId"]?.toString()?.trim().orEmpty()
        if (browseId.isEmpty()) return null
        val pageType = findFirstStringByKey(browseEp, "pageType").orEmpty()
        val kind = when {
            pageType.contains("ALBUM", ignoreCase = true) || browseId.startsWith("MPREb_") -> YtBrowseKind.ALBUM
            pageType.contains("ARTIST", ignoreCase = true) || browseId.startsWith("UC") -> YtBrowseKind.ARTIST
            else -> YtBrowseKind.PLAYLIST
        }
        return YtBrowseCard(browseId = browseId, title = title, subtitle = subtitle, artworkUrl = thumb, kind = kind)
    }

    private fun extractFlexColumnText(col: Any?): String {
        val m = col as? Map<*, *> ?: return ""
        val inner = (m["musicResponsiveListItemFlexColumnRenderer"]
            ?: m["musicResponsiveListItemFixedColumnRenderer"]) as? Map<*, *> ?: return ""
        return extractRunsText(inner["text"])
    }

    private fun extractFlexColumnRuns(col: Any?): List<String> {
        val m = col as? Map<*, *> ?: return emptyList()
        val inner = (m["musicResponsiveListItemFlexColumnRenderer"]
            ?: m["musicResponsiveListItemFixedColumnRenderer"]) as? Map<*, *> ?: return emptyList()
        val textObj = inner["text"] as? Map<*, *> ?: return emptyList()
        val runs = textObj["runs"] as? List<*> ?: return emptyList()
        return runs.mapNotNull { (it as? Map<*, *>)?.get("text")?.toString() }
    }

    private fun extractRunsText(node: Any?): String {
        val m = node as? Map<*, *> ?: return ""
        m["simpleText"]?.toString()?.let { if (it.isNotBlank()) return it }
        val runs = m["runs"] as? List<*> ?: return ""
        return runs.mapNotNull { (it as? Map<*, *>)?.get("text")?.toString() }.joinToString("").trim()
    }

    private fun extractLastThumbnailUrl(node: Any?): String? {
        val thumbs = collectNodesByKey(node, "thumbnails")
        var bestUrl: String? = null
        var bestWidth = -1
        for (listAny in thumbs) {
            val list = listAny as? List<*> ?: continue
            for (tAny in list) {
                val t = tAny as? Map<*, *> ?: continue
                val u = t["url"]?.toString()?.takeIf { it.isNotBlank() } ?: continue
                val w = (t["width"] as? Number)?.toInt() ?: 0
                if (w >= bestWidth) {
                    bestWidth = w
                    bestUrl = u
                }
            }
        }
        return bestUrl
    }

    private fun collectNodesByKey(node: Any?, targetKey: String, out: MutableList<Any> = mutableListOf()): List<Any> {
        when (node) {
            is Map<*, *> -> {
                node.forEach { (k, v) ->
                    if (k?.toString() == targetKey && v != null) {
                        out.add(v)
                    }
                    collectNodesByKey(v, targetKey, out)
                }
            }
            is List<*> -> {
                node.forEach { collectNodesByKey(it, targetKey, out) }
            }
        }
        return out
    }

    private fun findFirstStringByKey(node: Any?, targetKey: String): String? {
        when (node) {
            is Map<*, *> -> {
                node[targetKey]?.toString()?.takeIf { it.isNotBlank() }?.let { return it }
                for (v in node.values) {
                    findFirstStringByKey(v, targetKey)?.let { return it }
                }
            }
            is List<*> -> {
                for (v in node) {
                    findFirstStringByKey(v, targetKey)?.let { return it }
                }
            }
        }
        return null
    }

    private fun postJson(
        url: String,
        body: String,
        userAgent: String,
        origin: String? = null,
        clientId: String? = null,
        clientVersion: String? = null,
        visitorData: String? = null
    ): String {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            setRequestProperty("User-Agent", userAgent)
            setRequestProperty("Accept", "application/json")
            origin?.let {
                setRequestProperty("Origin", it)
                setRequestProperty("Referer", "$it/")
            }
            clientId?.let { setRequestProperty("X-YouTube-Client-Name", it) }
            clientVersion?.let { setRequestProperty("X-YouTube-Client-Version", it) }
            visitorData?.let { setRequestProperty("X-Goog-Visitor-Id", it) }
        }
        return try {
            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { it.write(body) }
            val stream = if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream
            if (stream == null) "" else BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private fun escapeJson(s: String): String = buildString {
        s.forEach { ch ->
            when (ch) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> append(ch)
            }
        }
    }

    // Minimal pure-Kotlin RFC 8259 JSON parser (runs identically on Android & JVM unit tests)
    internal fun parseJsonValue(src: String): Any? = JsonCursor(src).parseValue()

    private class JsonCursor(private val src: String) {
        private var pos = 0

        fun parseValue(): Any? {
            skipWs()
            if (pos >= src.length) return null
            return when (src[pos]) {
                '{' -> parseObj()
                '[' -> parseArr()
                '"' -> parseStr()
                't', 'f' -> parseBool()
                'n' -> parseNull()
                else -> parseNum()
            }
        }

        private fun skipWs() {
            while (pos < src.length && src[pos].isWhitespace()) pos++
        }

        private fun parseObj(): Map<String, Any?> {
            pos++
            val map = linkedMapOf<String, Any?>()
            skipWs()
            if (pos < src.length && src[pos] == '}') { pos++; return map }
            while (pos < src.length) {
                skipWs()
                if (pos >= src.length || src[pos] != '"') break
                val k = parseStr()
                skipWs()
                if (pos < src.length && src[pos] == ':') pos++
                map[k] = parseValue()
                skipWs()
                if (pos < src.length && src[pos] == ',') { pos++; continue }
                if (pos < src.length && src[pos] == '}') { pos++; break }
                break
            }
            return map
        }

        private fun parseArr(): List<Any?> {
            pos++
            val list = mutableListOf<Any?>()
            skipWs()
            if (pos < src.length && src[pos] == ']') { pos++; return list }
            while (pos < src.length) {
                list.add(parseValue())
                skipWs()
                if (pos < src.length && src[pos] == ',') { pos++; continue }
                if (pos < src.length && src[pos] == ']') { pos++; break }
                break
            }
            return list
        }

        private fun parseStr(): String {
            pos++
            val sb = StringBuilder()
            while (pos < src.length) {
                val c = src[pos++]
                when (c) {
                    '"' -> return sb.toString()
                    '\\' -> if (pos < src.length) {
                        when (val e = src[pos++]) {
                            '"', '\\', '/' -> sb.append(e)
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> if (pos + 4 <= src.length) {
                                sb.append(src.substring(pos, pos + 4).toInt(16).toChar())
                                pos += 4
                            }
                            else -> sb.append(e)
                        }
                    }
                    else -> sb.append(c)
                }
            }
            return sb.toString()
        }

        private fun parseBool(): Boolean {
            return if (src.startsWith("true", pos)) { pos += 4; true }
            else { pos += 5; false }
        }

        private fun parseNull(): Any? {
            if (src.startsWith("null", pos)) pos += 4
            return null
        }

        private fun parseNum(): Number {
            val start = pos
            if (pos < src.length && src[pos] == '-') pos++
            var isFloat = false
            while (pos < src.length && src[pos].isDigit()) pos++
            if (pos < src.length && src[pos] == '.') {
                isFloat = true; pos++
                while (pos < src.length && src[pos].isDigit()) pos++
            }
            if (pos < src.length && (src[pos] == 'e' || src[pos] == 'E')) {
                isFloat = true; pos++
                if (pos < src.length && (src[pos] == '+' || src[pos] == '-')) pos++
                while (pos < src.length && src[pos].isDigit()) pos++
            }
            val token = src.substring(start, pos)
            return if (isFloat) token.toDoubleOrNull() ?: 0.0 else token.toLongOrNull() ?: 0L
        }
    }
}
