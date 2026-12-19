package com.example.miplayerv13.audio

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import androidx.compose.runtime.Immutable
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import com.example.miplayerv13.data.DirectAudioTags
import com.example.miplayerv13.database.TrackEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.tan
import kotlin.math.tanh

enum class ReplayGainMode(
    val label: String,
    val subtitle: String
) {
    OFF("Desactivado", "Reproducción a ganancia nativa sin ajuste"),
    TRACK("Pista", "Equilibra cada canción de forma independiente"),
    ALBUM("Álbum", "Preserva la dinámica relativa entre pistas del disco"),
    AUTO("Auto", "Álbum en reproducción secuencial, Pista en mezclas")
}

@Immutable
data class ReplayGainMetadata(
    val trackGainDb: Float? = null,
    val trackPeak: Float? = null,
    val albumGainDb: Float? = null,
    val albumPeak: Float? = null,
    val r128TrackGainQ78: Int? = null,
    val r128AlbumGainQ78: Int? = null,
    val measuredIntegratedLufs: Float? = null,
    val measuredPeak: Float? = null
) {
    val hasAnyTagOrMeasurement: Boolean
        get() = trackGainDb != null ||
            albumGainDb != null ||
            r128TrackGainQ78 != null ||
            r128AlbumGainQ78 != null ||
            measuredIntegratedLufs != null
}

enum class SleepTimerMode(val label: String) {
    OFF("Apagado"),
    COUNTDOWN("Temporizador"),
    END_OF_TRACK("Al terminar la canción"),
    END_OF_ALBUM("Al terminar el álbum")
}

@Immutable
data class SleepTimerUiState(
    val mode: SleepTimerMode = SleepTimerMode.OFF,
    val remainingSeconds: Int = 0,
    val totalSeconds: Int = 0,
    val isFadingOut: Boolean = false,
    val fadeProgress: Float = 0f,
    val remainingAlbumTracks: Int = 0,
    val targetAlbumName: String = ""
) {
    val isActive: Boolean
        get() = mode != SleepTimerMode.OFF
}

const val ANALOG_SLEEP_FADE_DURATION_MS = 20_000L
const val TRACK_END_FADE_DURATION_MS = 8_000L

/**
 * Curva analógica cosenoidal al cuadrado (fade-out nocturno suave sin saltos bruscos de dB).
 */
fun computeAnalogFadeGain(progress: Float): Float {
    val p = progress.coerceIn(0f, 1f)
    val cosHalf = 0.5f * (1f + cos(p * PI.toFloat()))
    return (cosHalf * cosHalf).coerceIn(0f, 1f)
}

fun countRemainingTracksInAlbum(queue: List<TrackEntity>, currentIndex: Int): Int {
    if (queue.isEmpty() || currentIndex !in queue.indices) return 0
    val currentAlbum = queue[currentIndex].album.trim().lowercase(Locale.ROOT)
    if (currentAlbum.isBlank()) return 0
    var count = 0
    for (i in (currentIndex + 1) until queue.size) {
        val candidate = queue[i].album.trim().lowercase(Locale.ROOT)
        if (candidate == currentAlbum) {
            count++
        } else {
            break
        }
    }
    return count
}

fun isLastTrackOfCurrentAlbum(queue: List<TrackEntity>, currentIndex: Int): Boolean {
    if (queue.isEmpty() || currentIndex !in queue.indices) return true
    return countRemainingTracksInAlbum(queue, currentIndex) == 0
}

object ReplayGainCalculator {
    const val TARGET_LUFS_RG2 = -18.0f
    const val MAX_TRUE_PEAK_LINEAR = 0.9885f // -0.1 dBFS

    private val GAIN_REGEX = Regex("""([+-]?\d+(?:[.,]\d+)?)""")

    fun parseGainDbString(raw: String?): Float? {
        if (raw.isNullOrBlank()) return null
        val match = GAIN_REGEX.find(raw.trim()) ?: return null
        val value = match.groupValues[1].replace(',', '.').toFloatOrNull() ?: return null
        if (!value.isFinite() || value < -30f || value > 30f) return null
        return value
    }

    fun parsePeakLinear(raw: String?): Float? {
        if (raw.isNullOrBlank()) return null
        val match = GAIN_REGEX.find(raw.trim()) ?: return null
        val value = match.groupValues[1].replace(',', '.').toFloatOrNull() ?: return null
        if (!value.isFinite() || value < 0.0001f || value > 4.0f) return null
        return value
    }

    /**
     * RFC 7845 Opus/R128 Q7.8 fixed-point referenced to -23 LUFS -> convert to ReplayGain2 -18 LUFS (+5 dB).
     */
    fun parseR128Q78ToGainDb(raw: String?): Float? {
        val q78 = raw?.trim()?.toIntOrNull() ?: return null
        val rgDb = (q78 / 256.0f) + 5.0f
        return if (rgDb.isFinite() && rgDb in -30f..30f) rgDb else null
    }

    /**
     * Apple SoundCheck (`iTunNORM`): hex tokens referencing 1000 mW RMS (-18 LUFS approx).
     */
    fun parseAppleSoundCheckToGainDb(raw: String?): Float? {
        if (raw.isNullOrBlank()) return null
        val tokens = raw.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        if (tokens.size < 2) return null
        val w0 = tokens[0].toLongOrNull(16)?.coerceAtLeast(1L) ?: return null
        val w1 = tokens[1].toLongOrNull(16)?.coerceAtLeast(1L) ?: return null
        val ref = max(w0, w1).toDouble()
        val gainDb = (10.0 * log10(1000.0 / ref)).toFloat()
        return gainDb.takeIf { it.isFinite() }?.coerceIn(-24f, 12f)
    }

    fun computeEffectiveGainDb(
        meta: ReplayGainMetadata,
        mode: ReplayGainMode,
        isSequentialAlbumContext: Boolean,
        preampDb: Float = 0f,
        preventClipping: Boolean = true
    ): Float {
        if (mode == ReplayGainMode.OFF) return 0f

        val preferAlbum = when (mode) {
            ReplayGainMode.OFF -> return 0f
            ReplayGainMode.ALBUM -> true
            ReplayGainMode.TRACK -> false
            ReplayGainMode.AUTO -> isSequentialAlbumContext
        }

        val trackTagDb = meta.trackGainDb ?: meta.r128TrackGainQ78?.let { (it / 256f) + 5.0f }
        val albumTagDb = meta.albumGainDb ?: meta.r128AlbumGainQ78?.let { (it / 256f) + 5.0f }

        var rawGainDb: Float? = if (preferAlbum) {
            albumTagDb ?: trackTagDb
        } else {
            trackTagDb ?: albumTagDb
        }

        if (rawGainDb == null && meta.measuredIntegratedLufs != null &&
            meta.measuredIntegratedLufs.isFinite() && meta.measuredIntegratedLufs > -70f
        ) {
            rawGainDb = TARGET_LUFS_RG2 - meta.measuredIntegratedLufs
        }

        val targetDb = ((rawGainDb ?: 0f) + preampDb).coerceIn(-18f, 12f)

        if (!preventClipping) return targetDb

        val relevantPeak = when {
            preferAlbum && albumTagDb != null -> meta.albumPeak ?: meta.trackPeak ?: meta.measuredPeak
            else -> meta.trackPeak ?: meta.albumPeak ?: meta.measuredPeak
        } ?: meta.measuredPeak

        if (relevantPeak != null && relevantPeak > 0.001f) {
            val maxAllowedLinear = MAX_TRUE_PEAK_LINEAR / relevantPeak
            val maxAllowedDb = (20.0 * log10(maxAllowedLinear.toDouble())).toFloat()
            if (targetDb > maxAllowedDb) {
                return maxAllowedDb.coerceIn(-18f, 12f)
            }
        }
        return targetDb
    }

    fun dbToLinear(gainDb: Float): Float {
        if (!gainDb.isFinite()) return 1.0f
        return 10.0.pow(gainDb.coerceIn(-30f, 18f) / 20.0).toFloat()
    }
}

/**
 * Medidor real EBU R128 / ITU-R BS.1770-4 (filtrado K-weighting de 2 etapas + puertas -70 LUFS y -10 LU)
 * con caché persistente ligera en `filesDir` para evitar decodificar PCM dos veces por la misma pista.
 */
object EbuR128Analyzer {
    private const val CACHE_FILE_NAME = "izem_replaygain_cache_v1.json"
    private const val MAX_CACHE_ENTRIES = 1200

    private val memoryCache = ConcurrentHashMap<String, ReplayGainMetadata>()
    private val decodeMutex = Mutex()
    @Volatile
    private var cacheLoaded = false

    private fun ensureCacheLoaded(context: Context) {
        if (cacheLoaded) return
        synchronized(this) {
            if (cacheLoaded) return
            runCatching {
                val file = File(context.filesDir, CACHE_FILE_NAME)
                if (file.exists()) {
                    val root = JSONObject(file.readText())
                    val keys = root.keys()
                    while (keys.hasNext()) {
                        val key = keys.next()
                        val obj = root.optJSONObject(key) ?: continue
                        val lufs = if (obj.has("lufs")) obj.optDouble("lufs").toFloat() else null
                        val peak = if (obj.has("peak")) obj.optDouble("peak").toFloat() else null
                        if (lufs != null && lufs.isFinite()) {
                            memoryCache[key] = ReplayGainMetadata(
                                measuredIntegratedLufs = lufs,
                                measuredPeak = peak?.takeIf { it.isFinite() && it > 0f }
                            )
                        }
                    }
                }
            }
            cacheLoaded = true
        }
    }

    private fun persistCache(context: Context) {
        runCatching {
            val root = JSONObject()
            val entries = memoryCache.entries.take(MAX_CACHE_ENTRIES)
            for ((k, v) in entries) {
                val lufs = v.measuredIntegratedLufs ?: continue
                val obj = JSONObject()
                obj.put("lufs", lufs.toDouble())
                v.measuredPeak?.let { obj.put("peak", it.toDouble()) }
                root.put(k, obj)
            }
            File(context.filesDir, CACHE_FILE_NAME).writeText(root.toString())
        }
    }

    private fun cacheKey(uriString: String, fileSizeBytes: Long): String =
        "${uriString}_$fileSizeBytes"

    fun metadataFromTags(tags: DirectAudioTags?): ReplayGainMetadata? {
        if (tags == null) return null
        if (tags.replayGainTrackDb == null && tags.replayGainAlbumDb == null &&
            tags.replayGainTrackPeak == null && tags.replayGainAlbumPeak == null
        ) {
            return null
        }
        return ReplayGainMetadata(
            trackGainDb = tags.replayGainTrackDb,
            trackPeak = tags.replayGainTrackPeak,
            albumGainDb = tags.replayGainAlbumDb,
            albumPeak = tags.replayGainAlbumPeak
        )
    }

    suspend fun analyzeOrGetCached(
        context: Context,
        uriString: String,
        fileSizeBytes: Long,
        embeddedTags: DirectAudioTags?
    ): ReplayGainMetadata {
        val tagMeta = metadataFromTags(embeddedTags)
        if (tagMeta != null && (tagMeta.trackGainDb != null || tagMeta.albumGainDb != null)) {
            return tagMeta
        }

        ensureCacheLoaded(context)
        val key = cacheKey(uriString, fileSizeBytes)
        memoryCache[key]?.let { cached ->
            return ReplayGainMetadata(
                trackGainDb = tagMeta?.trackGainDb,
                trackPeak = tagMeta?.trackPeak,
                albumGainDb = tagMeta?.albumGainDb,
                albumPeak = tagMeta?.albumPeak,
                measuredIntegratedLufs = cached.measuredIntegratedLufs,
                measuredPeak = cached.measuredPeak
            )
        }

        val measured = withContext(Dispatchers.Default) {
            decodeMutex.withLock {
                currentCoroutineContext().ensureActive()
                memoryCache[key]?.let { return@withLock it }
                val decoded = sampleTrackLoudnessPcm(context, uriString)
                if (decoded != null) {
                    memoryCache[key] = decoded
                    persistCache(context)
                }
                decoded
            }
        }

        return ReplayGainMetadata(
            trackGainDb = tagMeta?.trackGainDb,
            trackPeak = tagMeta?.trackPeak,
            albumGainDb = tagMeta?.albumGainDb,
            albumPeak = tagMeta?.albumPeak,
            measuredIntegratedLufs = measured?.measuredIntegratedLufs,
            measuredPeak = measured?.measuredPeak
        )
    }

    /**
     * Cálculo puro BS.1770-4 / EBU R128 sobre PCM intercalado [-1f..1f].
     * Devuelve `(integratedLufs, linearPeak)`.
     */
    fun measurePcmLoudnessLufs(
        samples: FloatArray,
        sampleRate: Int,
        channels: Int
    ): Pair<Float, Float> {
        val chCount = channels.coerceIn(1, 8)
        val sr = sampleRate.coerceIn(8_000, 384_000)
        val totalFrames = samples.size / chCount
        if (totalFrames <= 0) return -18.0f to 0.5f

        var linearPeak = 0f
        for (s in samples) {
            val a = abs(s)
            if (a > linearPeak) linearPeak = a
        }

        // Etapa 1: Pre-filtro High-Shelf (+4.0 dB @ 1681.974 Hz, Q = 0.707175)
        val k1 = tan(PI * min(1681.974450955533, sr * 0.44) / sr.toDouble())
        val vH = 10.0.pow(3.999843853973347 / 20.0)
        val vB = vH.pow(0.4996667741545416)
        val q1 = 0.7071752369554196
        val a0_1 = 1.0 + k1 / q1 + k1 * k1
        val b0_1 = ((vH + vB * k1 / q1 + k1 * k1) / a0_1).toFloat()
        val b1_1 = (2.0 * (k1 * k1 - vH) / a0_1).toFloat()
        val b2_1 = ((vH - vB * k1 / q1 + k1 * k1) / a0_1).toFloat()
        val a1_1 = (2.0 * (k1 * k1 - 1.0) / a0_1).toFloat()
        val a2_1 = ((1.0 - k1 / q1 + k1 * k1) / a0_1).toFloat()

        // Etapa 2: RLB High-Pass (fc = 38.135 Hz, Q = 0.500327)
        val k2 = tan(PI * min(38.13547087602444, sr * 0.44) / sr.toDouble())
        val q2 = 0.5003270373238773
        val a0_2 = 1.0 + k2 / q2 + k2 * k2
        val b0_2 = (1.0 / a0_2).toFloat()
        val b1_2 = (-2.0 / a0_2).toFloat()
        val b2_2 = (1.0 / a0_2).toFloat()
        val a1_2 = (2.0 * (k2 * k2 - 1.0) / a0_2).toFloat()
        val a2_2 = ((1.0 - k2 / q2 + k2 * k2) / a0_2).toFloat()

        val blockFrames = ((sr * 0.4).toInt()).coerceAtLeast(1)
        val hopFrames = ((sr * 0.1).toInt()).coerceAtLeast(1)
        val blockEnergies = mutableListOf<Double>()

        val z1_1 = FloatArray(chCount)
        val z2_1 = FloatArray(chCount)
        val z1_2 = FloatArray(chCount)
        val z2_2 = FloatArray(chCount)

        val ringSquares = DoubleArray(chCount * blockFrames)
        var ringWriteIdx = 0
        var accumulatedFrames = 0
        var sinceLastHop = 0
        val chSums = DoubleArray(chCount)

        var totalWeightedEnergy = 0.0

        fun channelWeight(ch: Int): Double {
            return when {
                chCount >= 6 && ch == 3 -> 0.0 // LFE excluido en 5.1+
                ch >= 3 -> 1.41
                else -> 1.0
            }
        }

        for (f in 0 until totalFrames) {
            val baseIdx = f * chCount
            for (ch in 0 until chCount) {
                val x = samples[baseIdx + ch]
                // Direct Form II Transposed para biquad 1
                val y1 = b0_1 * x + z1_1[ch]
                z1_1[ch] = b1_1 * x - a1_1 * y1 + z2_1[ch]
                z2_1[ch] = b2_1 * x - a2_1 * y1

                // Direct Form II Transposed para biquad 2
                val y2 = b0_2 * y1 + z1_2[ch]
                z1_2[ch] = b1_2 * y1 - a1_2 * y2 + z2_2[ch]
                z2_2[ch] = b2_2 * y1 - a2_2 * y2

                val sq = (y2 * y2).toDouble()
                val ringPos = ch * blockFrames + ringWriteIdx
                if (accumulatedFrames >= blockFrames) {
                    chSums[ch] -= ringSquares[ringPos]
                }
                ringSquares[ringPos] = sq
                chSums[ch] += sq
                totalWeightedEnergy += sq * channelWeight(ch)
            }

            ringWriteIdx = (ringWriteIdx + 1) % blockFrames
            accumulatedFrames++
            sinceLastHop++

            if (accumulatedFrames >= blockFrames && sinceLastHop >= hopFrames) {
                sinceLastHop = 0
                var blockMeanPower = 0.0
                for (ch in 0 until chCount) {
                    blockMeanPower += (chSums[ch] / blockFrames.toDouble()) * channelWeight(ch)
                }
                if (blockMeanPower > 1e-12) {
                    blockEnergies.add(blockMeanPower)
                }
            }
        }

        if (blockEnergies.isEmpty()) {
            val avgPower = (totalWeightedEnergy / totalFrames.toDouble()).coerceAtLeast(1e-10)
            val lufs = (-0.691 + 10.0 * log10(avgPower)).toFloat().coerceIn(-70f, 0f)
            return lufs to linearPeak.coerceAtLeast(0.001f)
        }

        // Puerta absoluta: -70 LUFS (equivale a potencia >= 10^((-70 + 0.691)/10))
        val absThresholdPower = 10.0.pow((-70.0 + 0.691) / 10.0)
        val absGated = blockEnergies.filter { it >= absThresholdPower }
        if (absGated.isEmpty()) {
            return -70.0f to linearPeak.coerceAtLeast(0.001f)
        }

        val absMean = absGated.average()
        val relLufs = -0.691 + 10.0 * log10(absMean)
        val relThresholdPower = 10.0.pow(((relLufs - 10.0) + 0.691) / 10.0)
        val relGated = absGated.filter { it >= relThresholdPower }
        val finalPower = if (relGated.isNotEmpty()) relGated.average() else absMean
        val integratedLufs = (-0.691 + 10.0 * log10(finalPower.coerceAtLeast(1e-10))).toFloat().coerceIn(-70f, 0f)

        return integratedLufs to linearPeak.coerceAtLeast(0.001f)
    }

    private fun sampleTrackLoudnessPcm(context: Context, uriString: String): ReplayGainMetadata? {
        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            val uri = Uri.parse(uriString)
            if (uri.scheme == "file" || !uriString.contains("://")) {
                val path = uri.path ?: uriString
                val f = File(path)
                if (!f.exists() || !f.canRead()) return null
                extractor.setDataSource(f.absolutePath)
            } else {
                extractor.setDataSource(context, uri, null)
            }

            var trackIdx = -1
            var audioFormat: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME) ?: ""
                if (mime.startsWith("audio/")) {
                    trackIdx = i
                    audioFormat = fmt
                    break
                }
            }
            if (trackIdx < 0 || audioFormat == null) return null
            extractor.selectTrack(trackIdx)

            val mime = audioFormat.getString(MediaFormat.KEY_MIME) ?: return null
            var sr = if (audioFormat.containsKey(MediaFormat.KEY_SAMPLE_RATE)) audioFormat.getInteger(MediaFormat.KEY_SAMPLE_RATE) else 44_100
            var chCount = if (audioFormat.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) audioFormat.getInteger(MediaFormat.KEY_CHANNEL_COUNT) else 2
            val durUs = if (audioFormat.containsKey(MediaFormat.KEY_DURATION)) audioFormat.getLong(MediaFormat.KEY_DURATION) else 0L

            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(audioFormat, null, null, 0)
            codec.start()

            // Muestreamos hasta 3 ventanas (principio, zona central y tercer tercio) de max ~2.5s c/u
            val windowOffsetsUs = when {
                durUs > 45_000_000L -> listOf((durUs * 0.15).toLong(), (durUs * 0.45).toLong(), (durUs * 0.72).toLong())
                durUs > 12_000_000L -> listOf((durUs * 0.25).toLong(), (durUs * 0.60).toLong())
                else -> listOf(0L)
            }

            val maxSamplesPerWindow = sr * chCount * 2 // ~2 s por ventana
            val collected = ArrayList<Float>(maxSamplesPerWindow * windowOffsetsUs.size)
            val bufferInfo = MediaCodec.BufferInfo()
            var isFloatPcm = false

            for (offsetUs in windowOffsetsUs) {
                if (offsetUs > 0L) {
                    extractor.seekTo(offsetUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                } else {
                    extractor.seekTo(0L, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                }
                codec.flush()

                var eos = false
                var windowSamples = 0
                var emptyLoops = 0

                while (windowSamples < maxSamplesPerWindow && emptyLoops < 32) {
                    if (!eos) {
                        val inIdx = codec.dequeueInputBuffer(5_000L)
                        if (inIdx >= 0) {
                            val inBuf = codec.getInputBuffer(inIdx)
                            if (inBuf != null) {
                                val readSize = extractor.readSampleData(inBuf, 0)
                                if (readSize < 0) {
                                    codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                    eos = true
                                } else {
                                    codec.queueInputBuffer(inIdx, 0, readSize, extractor.sampleTime, 0)
                                    extractor.advance()
                                }
                            }
                        }
                    }

                    val outIdx = codec.dequeueOutputBuffer(bufferInfo, 8_000L)
                    when {
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            val outFmt = codec.outputFormat
                            if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                                sr = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                            }
                            if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                                chCount = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                            }
                            if (outFmt.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                                isFloatPcm = outFmt.getInteger(MediaFormat.KEY_PCM_ENCODING) == android.media.AudioFormat.ENCODING_PCM_FLOAT
                            }
                        }
                        outIdx >= 0 -> {
                            emptyLoops = 0
                            val outBuf = codec.getOutputBuffer(outIdx)
                            if (outBuf != null && bufferInfo.size > 0) {
                                outBuf.position(bufferInfo.offset)
                                outBuf.limit(bufferInfo.offset + bufferInfo.size)
                                val dup = outBuf.slice().order(ByteOrder.nativeOrder())
                                if (isFloatPcm) {
                                    val count = dup.remaining() / 4
                                    for (s in 0 until count) {
                                        if (windowSamples >= maxSamplesPerWindow) break
                                        collected.add(dup.getFloat())
                                        windowSamples++
                                    }
                                } else {
                                    val count = dup.remaining() / 2
                                    for (s in 0 until count) {
                                        if (windowSamples >= maxSamplesPerWindow) break
                                        collected.add(dup.getShort() / 32768f)
                                        windowSamples++
                                    }
                                }
                            }
                            codec.releaseOutputBuffer(outIdx, false)
                            if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                        }
                        else -> emptyLoops++
                    }
                }
            }

            if (collected.size < sr * chCount / 4) return null
            val pcmArray = FloatArray(collected.size)
            for (i in collected.indices) pcmArray[i] = collected[i]
            val (lufs, peak) = measurePcmLoudnessLufs(pcmArray, sr, chCount)
            return ReplayGainMetadata(
                measuredIntegratedLufs = lufs,
                measuredPeak = peak
            )
        } catch (_: Throwable) {
            return null
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }
}

/**
 * AudioProcessor en tiempo real que aplica normalización ReplayGain / EBU R128 + fade-out analógico
 * del Sleep Timer con rampa suave anti-clics y limitador soft-knee de seguridad a -0.4 dBFS.
 */
@androidx.annotation.OptIn(UnstableApi::class)
class ReplayGainAudioProcessor : BaseAudioProcessor() {

    @Volatile
    private var targetRgLinear: Float = 1.0f

    @Volatile
    private var targetSleepFade: Float = 1.0f

    private var currentTotalGain: Float = 1.0f
    private var channels: Int = 2
    private var sampleRate: Int = 44_100
    private var smoothingCoeff: Float = 0.004f

    fun setReplayGainLinear(linear: Float) {
        targetRgLinear = linear.takeIf { it.isFinite() }?.coerceIn(0.05f, 4.0f) ?: 1.0f
    }

    fun setSleepFadeGain(gain: Float) {
        targetSleepFade = gain.takeIf { it.isFinite() }?.coerceIn(0f, 1.0f) ?: 1.0f
    }

    fun resetSleepFade() {
        targetSleepFade = 1.0f
    }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        val supported = inputAudioFormat.encoding == C.ENCODING_PCM_16BIT ||
            inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT
        if (!supported || inputAudioFormat.channelCount !in 1..8 || inputAudioFormat.sampleRate <= 0) {
            return AudioProcessor.AudioFormat.NOT_SET
        }
        channels = inputAudioFormat.channelCount
        sampleRate = inputAudioFormat.sampleRate
        // Constante de tiempo ~25 ms para transiciones de ganancia imperceptibles
        val rampFrames = (sampleRate * 0.025f).coerceAtLeast(64f)
        smoothingCoeff = (1f / rampFrames).coerceIn(0.0005f, 0.05f)
        return inputAudioFormat
    }

    override fun onFlush() {
        currentTotalGain = (targetRgLinear * targetSleepFade).coerceIn(0f, 4.0f)
    }

    override fun onReset() {
        currentTotalGain = 1.0f
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return

        val outputBuffer = replaceOutputBuffer(remaining).order(ByteOrder.nativeOrder())
        val target = (targetRgLinear * targetSleepFade).coerceIn(0f, 4.0f)

        // Pass-through de coste cero cuando ganancia = 1.0x estable
        if (abs(currentTotalGain - 1.0f) < 0.0005f && abs(target - 1.0f) < 0.0005f) {
            currentTotalGain = 1.0f
            outputBuffer.put(inputBuffer)
            outputBuffer.flip()
            return
        }

        val isFloat = inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT
        val bytesPerSample = if (isFloat) 4 else 2
        val chCount = channels.coerceAtLeast(1)
        val totalSamples = remaining / bytesPerSample
        val frameCount = totalSamples / chCount
        val inBuf = inputBuffer.duplicate().order(ByteOrder.nativeOrder())
        val coeff = smoothingCoeff

        for (f in 0 until frameCount) {
            currentTotalGain += (target - currentTotalGain) * coeff
            val g = currentTotalGain
            for (ch in 0 until chCount) {
                var x = if (isFloat) {
                    inBuf.getFloat()
                } else {
                    inBuf.getShort() / 32768f
                }
                x *= g
                // Limitador soft-knee para evitar saturación digital al realzar grabaciones suaves
                val absX = abs(x)
                if (absX > 0.95f) {
                    val limited = 0.95f + 0.045f * tanh((absX - 0.95f) / 0.045f)
                    x = if (x >= 0f) limited else -limited
                }
                val out = x.coerceIn(-1f, 1f)
                if (isFloat) {
                    outputBuffer.putFloat(out)
                } else {
                    outputBuffer.putShort((out * 32767f).toInt().coerceIn(-32768, 32767).toShort())
                }
            }
        }

        inputBuffer.position(inputBuffer.limit())
        outputBuffer.flip()
    }
}
