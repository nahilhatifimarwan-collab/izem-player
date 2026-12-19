package com.example.miplayerv13.data

import android.content.Context
import android.media.AudioFormat
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import com.example.miplayerv13.database.TrackEntity
import kotlin.math.abs

data class AudioTechnicalInfo(
    val sampleRateHz: Int = 0,
    val bitDepth: Int = 0,
    val bitrateKbps: Int = 0,
    val durationMs: Long = 0L,
    val formatLabel: String = ""
) {
    val isLosslessFormat: Boolean
        get() {
            val u = formatLabel.uppercase()
            return u.contains("FLAC") || u.contains("WAV") || u.contains("ALAC") ||
                u.contains("AIFF") || u.contains("DSD")
        }

    /** True only when real verified hardware/file specs exceed CD 44.1kHz/16-bit quality. */
    val isVerifiedHiRes: Boolean
        get() = sampleRateHz > 48000 || bitDepth > 16
}

object AudioTechnicalInfoExtractor {

    fun extractFromUri(
        context: Context,
        uriString: String,
        fallbackFormat: String = ""
    ): AudioTechnicalInfo {
        var sampleRateHz = 0
        var bitDepth = 0
        var bitrateKbps = 0
        var durationMs = 0L
        var mime = ""

        val extractor = MediaExtractor()
        try {
            val uri = Uri.parse(uriString)
            extractor.setDataSource(context, uri, null)
            for (i in 0 until extractor.trackCount) {
                val trackFormat = extractor.getTrackFormat(i)
                val trackMime = trackFormat.getString(MediaFormat.KEY_MIME)?.lowercase().orEmpty()
                if (trackMime.startsWith("audio/")) {
                    mime = trackMime
                    if (trackFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                        sampleRateHz = trackFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(0)
                    }
                    if (trackFormat.containsKey(MediaFormat.KEY_BIT_RATE)) {
                        val bps = trackFormat.getInteger(MediaFormat.KEY_BIT_RATE)
                        if (bps > 0) bitrateKbps = bps / 1000
                    }
                    if (trackFormat.containsKey(MediaFormat.KEY_DURATION)) {
                        val us = trackFormat.getLong(MediaFormat.KEY_DURATION)
                        if (us > 0L) durationMs = us / 1000L
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N &&
                        trackFormat.containsKey(MediaFormat.KEY_PCM_ENCODING)
                    ) {
                        bitDepth = when (trackFormat.getInteger(MediaFormat.KEY_PCM_ENCODING)) {
                            AudioFormat.ENCODING_PCM_8BIT -> 8
                            AudioFormat.ENCODING_PCM_16BIT -> 16
                            AudioFormat.ENCODING_PCM_FLOAT -> 32
                            AudioFormat.ENCODING_PCM_24BIT_PACKED -> 24
                            AudioFormat.ENCODING_PCM_32BIT -> 32
                            else -> 0
                        }
                    }
                    if (bitDepth == 0 && trackFormat.containsKey("bits-per-sample")) {
                        bitDepth = trackFormat.getInteger("bits-per-sample").coerceAtLeast(0)
                    }
                    break
                }
            }
        } catch (_: Exception) {
        } finally {
            try { extractor.release() } catch (_: Exception) {}
        }

        if (bitrateKbps == 0 || durationMs == 0L || sampleRateHz == 0) {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, Uri.parse(uriString))
                if (bitrateKbps == 0) {
                    val bps = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITRATE)?.toIntOrNull()
                    if (bps != null && bps > 0) bitrateKbps = bps / 1000
                }
                if (durationMs == 0L) {
                    val ms = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
                    if (ms != null && ms > 0L) durationMs = ms
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && sampleRateHz == 0) {
                    val sr = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_SAMPLERATE)?.toIntOrNull()
                    if (sr != null && sr > 0) sampleRateHz = sr
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && bitDepth == 0) {
                    val bd = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_BITS_PER_SAMPLE)?.toIntOrNull()
                    if (bd != null && bd > 0) bitDepth = bd
                }
                if (mime.isEmpty()) {
                    mime = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE)?.lowercase().orEmpty()
                }
            } catch (_: Exception) {
            } finally {
                try { retriever.release() } catch (_: Exception) {}
            }
        }

        val resolvedFormat = when {
            mime.contains("eac3") ||
                mime.contains("ec-3") ||
                mime.contains("ac4") ||
                mime.contains("ac-4") ||
                mime.contains("atmos") ||
                uriString.contains("atmos", ignoreCase = true) ||
                uriString.endsWith(".ec3", ignoreCase = true) ||
                uriString.endsWith(".ac4", ignoreCase = true) -> "ATMOS"
            mime.contains("flac") -> "FLAC"
            mime.contains("wav") || mime.contains("raw") -> "WAV"
            mime.contains("alac") -> "ALAC"
            mime.contains("opus") -> "OPUS"
            mime.contains("vorbis") || mime.contains("ogg") -> "OGG"
            mime.contains("mpeg") || mime.contains("mp3") -> "MP3"
            mime.contains("mp4a") || mime.contains("aac") -> "AAC"
            fallbackFormat.isNotBlank() -> fallbackFormat
            else -> ""
        }

        return AudioTechnicalInfo(
            sampleRateHz = sampleRateHz,
            bitDepth = bitDepth,
            bitrateKbps = bitrateKbps,
            durationMs = durationMs,
            formatLabel = resolvedFormat
        )
    }

    /**
     * Deterministic Smart Shuffle that prevents duplicate consecutive artists/tracks
     * and stays reproducible given a catalog & anchor track URI.
     */
    fun buildDeterministicSmartShuffleQueue(
        catalog: List<TrackEntity>,
        anchorTrackUri: String
    ): List<TrackEntity> {
        if (catalog.size <= 1) return catalog
        val uniqueTracks = catalog.distinctBy { it.uri }
        val anchor = uniqueTracks.firstOrNull { it.uri == anchorTrackUri }
        val remaining = uniqueTracks.filter { it.uri != anchor?.uri }.toMutableList()

        // Deterministic sort seeded softly by anchor URI hash to vary meaningfully per starting track
        val seedHash = anchorTrackUri.hashCode().toLong()
        remaining.sortBy { t ->
            val mixed = ((t.uri.hashCode().toLong() * 6364136223846793005L) xor seedHash)
            mixed
        }

        // Greedy spacing pass to avoid consecutive tracks by the same artist where possible
        val ordered = mutableListOf<TrackEntity>()
        if (anchor != null) ordered.add(anchor)

        while (remaining.isNotEmpty()) {
            val lastArtist = ordered.lastOrNull()?.artist?.lowercase()?.trim()
            val candidateIndex = remaining.indexOfFirst {
                lastArtist.isNullOrEmpty() || !it.artist.lowercase().trim().equals(lastArtist)
            }.let { idx -> if (idx >= 0) idx else 0 }
            ordered.add(remaining.removeAt(candidateIndex))
        }
        return ordered
    }
}
