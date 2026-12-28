package com.example.miplayerv13.streaming

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.MediaFormat
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.downloader.Downloader
import org.schabi.newpipe.extractor.downloader.Request
import org.schabi.newpipe.extractor.downloader.Response
import org.schabi.newpipe.extractor.exceptions.AccountTerminatedException
import org.schabi.newpipe.extractor.exceptions.AgeRestrictedContentException
import org.schabi.newpipe.extractor.exceptions.GeographicRestrictionException
import org.schabi.newpipe.extractor.exceptions.PaidContentException
import org.schabi.newpipe.extractor.exceptions.PrivateContentException
import org.schabi.newpipe.extractor.exceptions.ReCaptchaException
import org.schabi.newpipe.extractor.exceptions.UnsupportedContentInCountryException
import org.schabi.newpipe.extractor.exceptions.YoutubeMusicPremiumContentException
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/**
 * Multi-tier YouTube Music audio stream resolver modeled after BitChord-1.12 (`StreamResolver.kt`):
 * 1. Fetches real `visitorData` from `https://www.youtube.com/sw.js_data`.
 * 2. Tier 1 (fast path): native InnerTube `/youtubei/v1/player` (`ANDROID_VR` -> `IOS`).
 * 3. Tier 2 (failsafe): NewPipeExtractor v0.26.3 (`StreamExtractor.audioStreams`), solving JS
 *    `signatureCipher` and `n`-parameter throttling automatically via Rhino.
 * 4. Byte `probe()` past the 1 MiB googlevideo auth boundary before caching or returning any URL.
 *
 * Pure JVM (no Android framework dependencies).
 */
object IzemStreamResolver {

    private const val YOUTUBE_API_BASE = "https://www.youtube.com/youtubei/v1"
    private const val SW_JS_DATA_URL = "https://www.youtube.com/sw.js_data"
    private const val NEXT_ENDPOINT = "/youtubei/v1/next"
    private const val EMPTY_NEXT_RESPONSE =
        """{"responseContext":{},"contents":{},"currentVideoEndpoint":{},"trackingParams":""}"""
    private const val URL_TTL_MS = 20L * 60L * 1000L
    private const val MAX_REMEMBERED = 32
    private const val AUTH_BOUNDARY_BYTES = 1024L * 1024L
    private const val PROBE_READ_BYTES = 16L * 1024L
    private const val EXTRACTION_ATTEMPTS = 3
    private const val EXTRACTION_RETRY_MS = 800L
    private val JSON_MEDIA_TYPE = "application/json; charset=UTF-8".toMediaType()
    private val VISITOR_DATA_REGEX = Regex("""Cg[A-Za-z0-9_%-]{40,}""")
    private val REFUSAL_CODES = setOf(403, 404, 410)

    private val NATIVE_FAST_CLIENTS = listOf(
        YtPlayerIdentity(
            clientName = IzemPlayerClient.ANDROID_VR.clientName,
            clientVersion = IzemPlayerClient.ANDROID_VR.clientVersion,
            userAgent = IzemPlayerClient.ANDROID_VR.userAgent,
            clientIdHeader = "28"
        ),
        YtPlayerIdentity(
            clientName = IzemPlayerClient.IOS.clientName,
            clientVersion = IzemPlayerClient.IOS.clientVersion,
            userAgent = IzemPlayerClient.IOS.userAgent,
            clientIdHeader = "5"
        )
    )

    private class CachedStream(val stream: ResolvedAudioStream, val storedAtMs: Long)

    private val resolverScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val visitorMutex = Mutex()
    private val extractionGate = Mutex()
    private val inFlight = ConcurrentHashMap<String, Deferred<ResolvedAudioStream>>()
    private val cache = ConcurrentHashMap<String, CachedStream>()

    @Volatile
    private var cachedVisitorData: String? = null

    private val newPipeInit by lazy {
        NewPipe.init(OkHttpNewPipeDownloader())
    }

    private class OkHttpNewPipeDownloader : Downloader() {
        override fun execute(request: Request): Response {
            // Short-circuit /youtubei/v1/next — NewPipe fetches it inside fetchPage() solely for
            // related videos we never read, and it frequently stalls for 7-12s.
            if (NEXT_ENDPOINT in request.url()) {
                return Response(200, "OK", emptyMap(), EMPTY_NEXT_RESPONSE, request.url())
            }

            val builder = okhttp3.Request.Builder()
                .method(request.httpMethod(), request.dataToSend()?.toRequestBody())
                .url(request.url())

            var hasUserAgent = false
            request.headers().forEach { (name, values) ->
                if (name.equals("User-Agent", ignoreCase = true) && values.isNotEmpty()) {
                    hasUserAgent = true
                }
                when {
                    values.size > 1 -> {
                        builder.removeHeader(name)
                        values.forEach { builder.addHeader(name, it) }
                    }
                    values.size == 1 -> builder.header(name, values[0])
                }
            }
            if (!hasUserAgent) {
                builder.header("User-Agent", IzemPlayerClient.WEB_USER_AGENT)
            }

            IzemStreamingHttp.extractorClient.newCall(builder.build()).execute().use { response ->
                if (response.code == 429) {
                    throw ReCaptchaException("reCaptcha Challenge requested", request.url())
                }
                return Response(
                    response.code,
                    response.message,
                    response.headers.toMultimap(),
                    response.body?.string(),
                    response.request.url.toString()
                )
            }
        }
    }

    internal fun extractVisitorDataFromSwJs(body: String): String? {
        if (body.isBlank()) return null
        return VISITOR_DATA_REGEX.find(body)?.value
    }

    suspend fun ensureVisitorData(forceRefresh: Boolean = false): String? {
        if (!forceRefresh && !cachedVisitorData.isNullOrBlank()) return cachedVisitorData
        return visitorMutex.withLock {
            if (!forceRefresh && !cachedVisitorData.isNullOrBlank()) return@withLock cachedVisitorData
            val minted = withContext(Dispatchers.IO) {
                runCatching {
                    val req = okhttp3.Request.Builder()
                        .url(SW_JS_DATA_URL)
                        .header("User-Agent", IzemPlayerClient.WEB_USER_AGENT)
                        .get()
                        .build()
                    IzemStreamingHttp.client.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) return@use null
                        val body = resp.body?.string().orEmpty()
                        extractVisitorDataFromSwJs(body)
                    }
                }.getOrNull()
            }
            if (!minted.isNullOrBlank()) cachedVisitorData = minted
            cachedVisitorData
        }
    }

    fun clearCache() {
        cache.clear()
    }

    fun invalidate(videoId: String) {
        val cleanId = videoId.trim()
        if (cleanId.isNotEmpty()) {
            cache.remove(cleanId)
        }
    }

    fun onPlaybackRefused(url: String, responseCode: Int) {
        if (responseCode !in REFUSAL_CODES) return
        if (url.toHttpUrlOrNull()?.host?.endsWith("googlevideo.com", ignoreCase = true) != true) return
        val matchedKey = cache.entries.firstOrNull { it.value.stream.url == url }?.key ?: return
        cache.remove(matchedKey)
    }

    suspend fun resolve(videoId: String, forceRefresh: Boolean = false): ResolvedAudioStream {
        val cleanId = videoId.trim()
        if (cleanId.isEmpty()) throw IOException("Empty YouTube video ID")

        if (forceRefresh) {
            cache.remove(cleanId)
        } else {
            val now = System.currentTimeMillis()
            cache[cleanId]?.takeIf {
                now - it.storedAtMs < URL_TTL_MS && !it.stream.isExpired()
            }?.let { return it.stream }
        }

        val resolved = coalescedResolve(cleanId, forceRefresh)
        remember(cleanId, resolved)
        return resolved
    }

    fun resolveBlocking(videoId: String): ResolvedAudioStream {
        val cleanId = videoId.trim()
        if (cleanId.isEmpty()) throw IOException("Empty YouTube video ID")
        val now = System.currentTimeMillis()
        cache[cleanId]?.takeIf {
            now - it.storedAtMs < URL_TTL_MS && !it.stream.isExpired()
        }?.let { return it.stream }
        return runBlocking { resolve(cleanId, forceRefresh = false) }
    }

    private suspend fun coalescedResolve(videoId: String, forceRefresh: Boolean): ResolvedAudioStream {
        if (!forceRefresh) {
            inFlight[videoId]?.let { return it.await() }
        }
        val task = resolverScope.async(start = CoroutineStart.LAZY) {
            resolveUncached(videoId, forceRefresh)
        }
        val existing = inFlight.putIfAbsent(videoId, task)
        if (existing != null) {
            task.cancel()
            return existing.await()
        }
        task.invokeOnCompletion { inFlight.remove(videoId, task) }
        task.start()
        return task.await()
    }

    private suspend fun resolveUncached(videoId: String, forceRefresh: Boolean): ResolvedAudioStream {
        // Tier 1: Fast native InnerTube player request + byte probe
        val nativeFailure = try {
            val fast = resolveViaNativeClients(videoId, forceRefresh)
            if (fast != null) return fast
            null
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            e
        }

        // Tier 2: NewPipeExtractor failsafe (handles JS signatureCipher + n-param deobfuscation)
        return try {
            resolveViaNewPipe(videoId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: LinkageError) {
            throw IOException("Stream extractor cannot run on this device: ${e.message}", e)
        } catch (e: Exception) {
            val reason = permanentReason(e)
            if (reason != null) throw IOException(reason, e)
            val detail = e.message?.takeIf { it.isNotBlank() }
                ?: nativeFailure?.message?.takeIf { it.isNotBlank() }
                ?: e.javaClass.simpleName
            throw IOException("Unable to resolve YouTube audio stream for $videoId: $detail", e)
        }
    }

    private suspend fun resolveViaNativeClients(
        videoId: String,
        forceRefresh: Boolean
    ): ResolvedAudioStream? = withContext(Dispatchers.IO) {
        val visitor = ensureVisitorData(forceRefresh = forceRefresh)
        for (client in NATIVE_FAST_CLIENTS) {
            val visitorJson = visitor?.let { ""","visitorData":"${escapeJson(it)}"""" }.orEmpty()
            val body = """{"context":{"client":{"clientName":"${client.clientName}","clientVersion":"${client.clientVersion}","hl":"en","gl":"US"$visitorJson}},"videoId":"${escapeJson(videoId)}","contentCheckOk":true,"racyCheckOk":true}"""

            val reqBuilder = okhttp3.Request.Builder()
                .url("$YOUTUBE_API_BASE/player?prettyPrint=false")
                .post(body.toRequestBody(JSON_MEDIA_TYPE))
                .header("User-Agent", client.userAgent)
                .header("Accept", "application/json")
            client.origin?.let {
                reqBuilder.header("Origin", it)
                reqBuilder.header("Referer", "$it/")
            }
            client.clientIdHeader?.let { reqBuilder.header("X-YouTube-Client-Name", it) }
            reqBuilder.header("X-YouTube-Client-Version", client.clientVersion)
            visitor?.let { reqBuilder.header("X-Goog-Visitor-Id", it) }

            val json = runCatching {
                IzemStreamingHttp.client.newCall(reqBuilder.build()).execute().use { resp ->
                    if (!resp.isSuccessful) return@use null
                    resp.body?.string()
                }
            }.getOrNull() ?: continue

            val candidate = IzemYouTubeMusicEngine.parseBestAudioStreamJson(json, videoId, client)
                ?: continue
            if (probe(candidate.url) == Probe.OK) {
                val matched = IzemPlayerClient.forStreamUrl(candidate.url)
                return@withContext candidate.copy(
                    userAgent = matched.userAgent,
                    origin = matched.origin
                )
            }
        }
        null
    }

    private suspend fun resolveViaNewPipe(videoId: String): ResolvedAudioStream {
        newPipeInit
        var lastError: Exception? = null
        repeat(EXTRACTION_ATTEMPTS) { attempt ->
            if (attempt > 0) delay(EXTRACTION_RETRY_MS * attempt)
            try {
                return extractAndProbeViaNewPipe(videoId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: LinkageError) {
                throw IOException("Extractor cannot run on this device: $e", e)
            } catch (e: Exception) {
                permanentReason(e)?.let { reason ->
                    throw IOException(reason, e)
                }
                lastError = e
            }
        }
        throw lastError ?: IOException("No playable audio streams found for $videoId")
    }

    private suspend fun extractAndProbeViaNewPipe(videoId: String): ResolvedAudioStream =
        extractionGate.withLock {
            withContext(Dispatchers.IO) {
                val extractor = ServiceList.YouTube.getStreamExtractor(
                    "https://www.youtube.com/watch?v=$videoId"
                )
                extractor.fetchPage()

                val candidates = extractor.audioStreams
                    .filter {
                        !it.content.isNullOrBlank() &&
                            it.deliveryMethod == DeliveryMethod.PROGRESSIVE_HTTP
                    }
                    .sortedByDescending { streamRank(it) }

                if (candidates.isEmpty()) {
                    throw IOException("No progressive audio streams returned for $videoId")
                }

                for (audio in candidates) {
                    val url = audio.content
                    if (probe(url) == Probe.OK) {
                        val matched = IzemPlayerClient.forStreamUrl(url)
                        return@withContext ResolvedAudioStream(
                            videoId = videoId,
                            url = url,
                            mimeType = audio.format?.mimeType?.takeIf { it.isNotBlank() } ?: "audio/webm",
                            bitrateKbps = audio.averageBitrate.coerceAtLeast(64),
                            userAgent = matched.userAgent,
                            origin = matched.origin,
                            expiresAtEpochSec = IzemYouTubeMusicEngine.extractExpireEpochSec(url)
                        )
                    }
                }
                throw IOException("All audio streams failed byte probe for $videoId")
            }
        }

    private fun streamRank(stream: AudioStream): Int {
        val formatBonus = when (stream.format) {
            MediaFormat.WEBMA_OPUS -> 10_000
            MediaFormat.M4A -> 5_000
            else -> 0
        }
        return formatBonus + stream.averageBitrate.coerceAtLeast(0)
    }

    private enum class Probe { OK, REFUSED, UNREACHABLE }

    /**
     * Verifies a candidate stream URL serves real audio bytes past the 1 MiB googlevideo auth
     * boundary using the exact headers the player will send.
     */
    private fun probe(url: String): Probe {
        val parsed = url.toHttpUrlOrNull() ?: return Probe.REFUSED
        val length = parsed.queryParameter("clen")?.toLongOrNull()
        val start = if (length != null && length > AUTH_BOUNDARY_BYTES + PROBE_READ_BYTES) {
            AUTH_BOUNDARY_BYTES
        } else {
            0L
        }
        val window = IzemPlayerClient.rangeBytesFor(url)
        val range = when {
            window != Long.MAX_VALUE -> {
                val end = minOf(start + window, length ?: Long.MAX_VALUE) - 1L
                "bytes=$start-${maxOf(start, end)}"
            }
            length != null -> "bytes=$start-${maxOf(start, length - 1L)}"
            else -> "bytes=$start-"
        }
        val builder = okhttp3.Request.Builder()
            .url(url)
            .header("Range", range)
        IzemPlayerClient.forStreamUrl(url).mediaHeaders().forEach { (name, value) ->
            builder.header(name, value)
        }
        return try {
            IzemStreamingHttp.proberClient.newCall(builder.build()).execute().use { response ->
                val contentType = response.header("Content-Type")
                when {
                    response.code in REFUSAL_CODES -> Probe.REFUSED
                    response.code !in 200..299 && response.code != 416 -> Probe.UNREACHABLE
                    contentType?.startsWith("audio/", ignoreCase = true) != true -> Probe.REFUSED
                    response.body?.source()?.request(PROBE_READ_BYTES) != true -> Probe.UNREACHABLE
                    else -> Probe.OK
                }
            }
        } catch (_: Exception) {
            Probe.UNREACHABLE
        }
    }

    private fun permanentReason(e: Throwable): String? = when (e) {
        is AgeRestrictedContentException -> "This track is age-restricted on YouTube."
        is GeographicRestrictionException,
        is UnsupportedContentInCountryException -> "This track isn't available in your country."
        is PaidContentException -> "This track requires paid YouTube access."
        is YoutubeMusicPremiumContentException -> "This track requires YouTube Music Premium."
        is PrivateContentException -> "This track is private."
        is AccountTerminatedException -> "The channel behind this track was terminated."
        else -> e.cause?.takeIf { it !== e }?.let(::permanentReason)
    }

    private fun remember(videoId: String, stream: ResolvedAudioStream) {
        if (cache.size >= MAX_REMEMBERED) {
            val cutoff = System.currentTimeMillis() - URL_TTL_MS
            cache.entries.removeAll { it.value.storedAtMs < cutoff }
            if (cache.size >= MAX_REMEMBERED) cache.clear()
        }
        cache[videoId] = CachedStream(stream, System.currentTimeMillis())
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
}
