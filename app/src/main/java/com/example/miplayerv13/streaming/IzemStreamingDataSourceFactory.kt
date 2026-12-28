package com.example.miplayerv13.streaming

import android.content.Context
import android.net.Uri
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.TransferListener
import java.io.IOException

/**
 * Transparent Media3 DataSource.Factory that:
 * - Passes local `file://` and `content://` URIs straight to `DefaultDataSource` (zero overhead).
 * - Resolves `izem-yt://<videoId>` URIs on ExoPlayer's loader thread via [IzemYouTubeMusicEngine]
 *   and opens an authenticated-header `DefaultHttpDataSource` matching the minting client's
 *   exact `User-Agent` (preventing googlevideo 403 / throttling).
 */
@UnstableApi
class IzemStreamingDataSourceFactory(
    private val context: Context
) : DataSource.Factory {

    private val localFactory = DefaultDataSource.Factory(context)

    override fun createDataSource(): DataSource = IzemStreamingDataSource(localFactory.createDataSource())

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

            val resolved = IzemYouTubeMusicEngine.resolveAudioStreamBlocking(videoId)
                ?: throw IOException("Unable to resolve YouTube Music audio stream for $videoId")

            val headers = buildMap {
                put("User-Agent", resolved.userAgent)
                resolved.origin?.let {
                    put("Origin", it)
                    put("Referer", "$it/")
                }
            }
            val httpSource = DefaultHttpDataSource.Factory()
                .setUserAgent(resolved.userAgent)
                .setAllowCrossProtocolRedirects(true)
                .setConnectTimeoutMs(10_000)
                .setReadTimeoutMs(15_000)
                .setDefaultRequestProperties(headers)
                .createDataSource()

            listeners.forEach { httpSource.addTransferListener(it) }
            activeDelegate = httpSource

            val streamSpec = dataSpec.buildUpon()
                .setUri(Uri.parse(resolved.url))
                .build()
            return httpSource.open(streamSpec)
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            return activeDelegate?.read(buffer, offset, length) ?: -1
        }

        override fun getUri(): Uri? = activeDelegate?.uri

        override fun close() {
            runCatching { activeDelegate?.close() }
            activeDelegate = null
        }
    }
}
