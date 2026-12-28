package com.example.miplayerv13.streaming

import android.content.Context
import android.net.Uri
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.okhttp.OkHttpDataSource
import java.io.InterruptedIOException

/**
 * Media3 [DataSource.Factory] for IZEM Streaming Player, modeled after BitChord-1.12's
 * `ChunkedDataSource`:
 * - Passes local `file://` and `content://` URIs straight to [DefaultDataSource] (zero overhead).
 * - Resolves `izem-yt://<videoId>` URIs via [IzemStreamResolver.resolveBlocking] on ExoPlayer's
 *   loader thread.
 * - Opens an [OkHttpDataSource] carrying the exact client headers (`User-Agent`, `Origin`,
 *   `Referer`) matching the URL's `c=`/`cver=` params.
 * - Splits `googlevideo.com` reads into bounded 512 KiB / 1 MiB HTTP `Range` chunks using `clen`
 *   so Google serves at full line rate instead of throttling continuous streams to ~15 kB/s.
 */
@UnstableApi
class IzemStreamingDataSourceFactory(
    private val context: Context
) : DataSource.Factory {

    private val localFactory = DefaultDataSource.Factory(context)

    override fun createDataSource(): DataSource =
        IzemStreamingDataSource(localFactory.createDataSource())

    private class IzemStreamingDataSource(
        private val localDelegate: DataSource
    ) : DataSource {

        private val listeners = mutableListOf<TransferListener>()
        private var activeDelegate: DataSource? = null

        override fun addTransferListener(transferListener: TransferListener) {
            listeners.add(transferListener)
            localDelegate.addTransferListener(transferListener)
        }

        override fun open(dataSpec: DataSpec): Long {
            val uriStr = dataSpec.uri.toString()
            val videoId = extractYouTubeVideoId(uriStr)
            if (videoId == null) {
                activeDelegate = localDelegate
                return localDelegate.open(dataSpec)
            }

            val resolved = IzemStreamResolver.resolveBlocking(videoId)
            val headers = IzemPlayerClient.forStreamUrl(resolved.url).mediaHeaders()

            val okHttpSource = OkHttpDataSource.Factory(IzemStreamingHttp.client)
                .setUserAgent(resolved.userAgent)
                .setDefaultRequestProperties(headers)
                .createDataSource()

            val chunked = IzemChunkedDataSource(
                upstream = okHttpSource,
                chunkBytes = IzemPlayerClient.RANGE_BYTES
            )
            listeners.forEach { chunked.addTransferListener(it) }
            activeDelegate = chunked

            val streamSpec = dataSpec.buildUpon()
                .setUri(Uri.parse(resolved.url))
                .build()
            return chunked.open(streamSpec)
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
            activeDelegate?.read(buffer, offset, length) ?: C.RESULT_END_OF_INPUT

        override fun getUri(): Uri? = activeDelegate?.uri

        override fun getResponseHeaders(): Map<String, List<String>> =
            activeDelegate?.responseHeaders ?: emptyMap()

        override fun close() {
            runCatching { activeDelegate?.close() }
            activeDelegate = null
        }
    }

    /**
     * Bounded-range wrapper mirroring BitChord-1.12's `ChunkedDataSource.kt`.
     */
    private class IzemChunkedDataSource(
        private val upstream: DataSource,
        private val chunkBytes: Long
    ) : DataSource {

        private var baseSpec: DataSpec? = null
        private var position = 0L
        private var bytesRemaining = 0L
        private var chunkRemaining = 0L
        private var chunkOpen = false
        private var rangeBytes = chunkBytes
        private var passthrough = false

        override fun addTransferListener(transferListener: TransferListener) {
            upstream.addTransferListener(transferListener)
        }

        override fun open(dataSpec: DataSpec): Long {
            baseSpec = dataSpec
            position = dataSpec.position

            val total = dataSpec.uri.getQueryParameter("clen")?.toLongOrNull()
            if (total == null) {
                passthrough = true
                chunkOpen = true
                return try {
                    upstream.open(dataSpec)
                } catch (e: Exception) {
                    if (e !is InterruptedIOException) {
                        reportRefusal(dataSpec, e)
                    }
                    throw e
                }
            }

            passthrough = false
            val end = if (dataSpec.length == C.LENGTH_UNSET.toLong()) {
                total
            } else {
                minOf(total, position + dataSpec.length)
            }
            bytesRemaining = (end - position).coerceAtLeast(0L)
            rangeBytes = minOf(chunkBytes, IzemPlayerClient.rangeBytesFor(dataSpec.uri.toString()))
            if (bytesRemaining > 0L) {
                openChunk()
            }
            return bytesRemaining
        }

        private fun openChunk() {
            val length = minOf(rangeBytes, bytesRemaining)
            val spec = requireNotNull(baseSpec).buildUpon()
                .setPosition(position)
                .setLength(length)
                .build()
            try {
                upstream.open(spec)
            } catch (e: Exception) {
                if (e !is InterruptedIOException) {
                    reportRefusal(spec, e)
                }
                throw e
            }
            chunkRemaining = length
            chunkOpen = true
        }

        private fun reportRefusal(spec: DataSpec, e: Exception) {
            if (e is HttpDataSource.InvalidResponseCodeException) {
                IzemStreamResolver.onPlaybackRefused(spec.uri.toString(), e.responseCode)
            }
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            if (passthrough) return upstream.read(buffer, offset, length)
            if (bytesRemaining == 0L) return C.RESULT_END_OF_INPUT

            repeat(MAX_EMPTY_RANGES) {
                if (chunkRemaining == 0L) {
                    closeChunk()
                    openChunk()
                }
                val read = upstream.read(
                    buffer,
                    offset,
                    minOf(length.toLong(), chunkRemaining).toInt()
                )
                if (read != C.RESULT_END_OF_INPUT) {
                    position += read
                    chunkRemaining -= read
                    bytesRemaining -= read
                    return read
                }
                chunkRemaining = 0L
            }
            return C.RESULT_END_OF_INPUT
        }

        private fun closeChunk() {
            if (chunkOpen) {
                runCatching { upstream.close() }
                chunkOpen = false
            }
        }

        override fun getUri(): Uri? = upstream.uri ?: baseSpec?.uri

        override fun getResponseHeaders(): Map<String, List<String>> = upstream.responseHeaders

        override fun close() {
            closeChunk()
            baseSpec = null
            bytesRemaining = 0L
            chunkRemaining = 0L
        }

        private companion object {
            const val MAX_EMPTY_RANGES = 3
        }
    }
}
