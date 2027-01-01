package com.example.miplayerv13.audio

import android.content.Context
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Handler
import androidx.compose.runtime.Immutable
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.decoder.ffmpeg.FfmpegAudioRenderer
import androidx.media3.decoder.ffmpeg.FfmpegLibrary
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.audio.AudioRendererEventListener
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * DJ AutoMix transition styles modeled after BitChord's Dual-Deck Crossfade &
 * 24 dB/oct State-Variable Transition Filter architecture.
 */
enum class DjTransitionStyle(
    val label: String,
    val summary: String
) {
    OFF("Estándar", "Sin mezcla DJ automática entre pistas"),
    AUTO("DJ AutoMix", "Analiza BPM, silencios y elige mezcla óptima"),
    EQUAL_POWER("Equal-Power", "Cruce de energía constante con headroom 0 dB"),
    FILTER_SWEEP("Filter Sweep", "Barrido LPF 7kHz→300Hz y HPF entrada estilo BitChord"),
    BASS_SWAP("Bass Swap", "Intercambio de graves a 200Hz manteniendo ambos faders"),
    ECHO_OUT("Echo Out", "Cola de eco nítida y intercambio previo de subgraves")
}

@Immutable
data class DjTrackAnalysis(
    val uri: String,
    val durationMs: Long,
    val bpm: Float = 0f,
    val cueInMs: Long = 0L,
    val fadeOutEndMs: Long = durationMs,
    val energyDb: Float = -14f,
    val waveformBars: List<Float> = emptyList()
)

@Immutable
data class DjMixVisualState(
    val isMixing: Boolean = false,
    val progress: Float = 0f,
    val style: DjTransitionStyle = DjTransitionStyle.OFF,
    val outgoingTitle: String = "",
    val incomingTitle: String = "",
    val outgoingLowPassHz: Float = 20_000f,
    val incomingHighPassHz: Float = 20f,
    val outgoingBpm: Float = 0f,
    val incomingBpm: Float = 0f,
    val tempoMatchRate: Float = 1f,
    val beatMatched: Boolean = false,
    val incomingCueMs: Long = 0L,
    val outgoingBars: List<Float> = emptyList(),
    val incomingBars: List<Float> = emptyList(),
    val headroomTrim: Float = 1f
)

object DjVisualFeed {
    private val _state = MutableStateFlow(DjMixVisualState())
    val state: StateFlow<DjMixVisualState> = _state.asStateFlow()

    fun update(state: DjMixVisualState) {
        _state.value = state
    }

    fun clear() {
        _state.value = DjMixVisualState()
    }
}

/**
 * Pure Kotlin transition curves, headroom compensation, beat-match ratio and filter math
 * aligned faithfully with BitChord's `CrossfadeController`.
 */
object DjMixCurve {

    const val OPEN_LOW_PASS_HZ = 20_000f
    const val OFF_HIGH_PASS_HZ = 20f
    const val HANDOFF_AT = 0.5f

    // BitChord transition constants
    const val FILTER_ENTRY_HZ = 7_000.0
    const val FILTER_FLOOR_HZ = 300.0
    const val FILTER_SWEEP_SHAPE = 0.75
    const val ENTRY_HIGH_PASS_HZ = 1_200.0
    const val ENTRY_OPEN_BY = 0.60
    const val ENTRY_SHAPE = 0.35
    const val BASS_SWAP_HZ = 200.0
    const val BASS_SWAP_WIDTH = 0.10
    const val FILTER_BASS_SWAP_AT = 0.50
    const val FILTER_FALL_SHAPE = 1.6f
    const val FILTER_RISE_SHAPE = 0.8f
    const val BLEND_ENTRY_HIGH_PASS_HZ = 520.0
    const val BLEND_ENTRY_OPEN_BY = 0.45
    const val BLEND_EXIT_FROM = 0.30
    const val BLEND_EXIT_LOW_PASS_HZ = 2_200.0
    const val ECHO_AT = 0.55
    const val ECHO_FROM = 0.45
    const val ECHO_KILL = 0.25
    const val ECHO_LEVEL = 0.5f
    const val ECHO_DECAY = 0.4f

    /**
     * BitChord's coherent-sum headroom trim: divides by gain sum whenever sum > 1.0
     * so bass swaps or dual-fader holds never clip past full scale.
     */
    fun crossfadeHeadroom(incomingGain: Float, outgoingGain: Float): Float {
        val sum = incomingGain.coerceAtLeast(0f) + outgoingGain.coerceAtLeast(0f)
        return if (sum <= 1f) 1f else 1f / sum
    }

    fun computeEqualPowerGains(progress: Float): Pair<Float, Float> {
        val p = progress.coerceIn(0f, 1f)
        val angle = p * (PI.toFloat() / 2f)
        val outGain = cos(angle).coerceIn(0f, 1f)
        val inGain = sin(angle).coerceIn(0f, 1f)
        return outGain to inGain
    }

    /**
     * Returns headroom-trimmed `(outgoingDeckVolume, incomingDeckVolume, headroomTrim)`
     * matching BitChord's style-specific fader curves (`mixRise` / `mixFall` / `echoOut`).
     */
    fun computeDeckVolumes(style: DjTransitionStyle, progress: Float): Triple<Float, Float, Float> {
        val p = progress.coerceIn(0f, 1f)
        val (plainOut, plainIn) = computeEqualPowerGains(p)
        val rawOut: Float
        val rawIn: Float
        val acousticOutLevel: Float

        when (style) {
            DjTransitionStyle.OFF, DjTransitionStyle.EQUAL_POWER -> {
                rawOut = plainOut
                rawIn = plainIn
                acousticOutLevel = rawOut
            }
            DjTransitionStyle.FILTER_SWEEP, DjTransitionStyle.AUTO -> {
                rawOut = cos(p.pow(FILTER_FALL_SHAPE) * (PI.toFloat() / 2f)).coerceIn(0f, 1f)
                rawIn = sin(p.pow(FILTER_RISE_SHAPE) * (PI.toFloat() / 2f)).coerceIn(0f, 1f)
                acousticOutLevel = rawOut
            }
            DjTransitionStyle.BASS_SWAP -> {
                val swapAt = 0.55f
                val fallFrom = 0.45f
                val djIn = if (p >= swapAt) 1f else sin((p / swapAt).coerceIn(0f, 1f) * (PI.toFloat() / 2f))
                val djOut = if (p <= fallFrom) 1f else cos(((p - fallFrom) / (1f - fallFrom)).coerceIn(0f, 1f) * (PI.toFloat() / 2f))
                val holdBlend = 0.85f
                rawIn = plainIn + (djIn - plainIn) * holdBlend
                rawOut = plainOut + (djOut - plainOut) * holdBlend
                acousticOutLevel = rawOut
            }
            DjTransitionStyle.ECHO_OUT -> {
                // Outgoing player volume stays up so DSP echo repeats decay smoothly over incoming
                rawOut = 1f
                rawIn = plainIn
                val dry = echoDryLevel(p)
                val sinceEcho = ((p - ECHO_AT.toFloat()) * 4f).coerceAtLeast(0f)
                val wet = if (p >= ECHO_AT.toFloat()) (ECHO_LEVEL * ECHO_DECAY.pow(sinceEcho)) else 0f
                acousticOutLevel = maxOf(dry, wet)
            }
        }

        val headroom = crossfadeHeadroom(rawIn, acousticOutLevel)
        val deckOut = (rawOut * headroom).coerceIn(0f, 1f)
        val deckIn = (rawIn * headroom).coerceIn(0f, 1f)
        return Triple(deckOut, deckIn, headroom)
    }

    fun echoDryLevel(progress: Float): Float {
        val p = progress.toDouble().coerceIn(0.0, 1.0)
        return (1.0 - ((p - ECHO_AT) / ECHO_KILL).coerceIn(0.0, 1.0)).toFloat()
    }

    fun echoSendLevel(progress: Float): Float {
        val p = progress.toDouble().coerceIn(0.0, 1.0)
        if (p < ECHO_FROM || p >= ECHO_AT) return 0f
        return ((p - ECHO_FROM) / (ECHO_AT - ECHO_FROM)).toFloat().coerceIn(0f, 1f)
    }

    /**
     * Exponential geometric interpolation matching human logarithmic frequency perception.
     */
    fun logSweepHz(startHz: Float, endHz: Float, t: Float): Float {
        val clamped = t.coerceIn(0f, 1f)
        val lo = startHz.coerceAtLeast(20f)
        val hi = endHz.coerceAtLeast(20f)
        return (lo * exp((ln(hi / lo) * clamped).toDouble())).toFloat()
    }

    private fun glide(from: Double, to: Double, amount: Double): Float =
        (from * (to / from).pow(amount.coerceIn(0.0, 1.0))).toFloat()

    private fun bassCutoffHz(amount: Double): Float =
        glide(OFF_HIGH_PASS_HZ.toDouble(), BASS_SWAP_HZ, amount)

    private fun entryHighPassHz(progress: Float, topHz: Double, openBy: Double): Float {
        val remaining = (1.0 - progress.toDouble() / openBy).coerceIn(0.0, 1.0)
        return glide(OFF_HIGH_PASS_HZ.toDouble(), topHz, remaining.pow(ENTRY_SHAPE))
    }

    /**
     * Returns `(outgoingLowPassHz, outgoingHighPassHz, incomingLowPassHz, incomingHighPassHz)`
     * matching BitChord's complementary frequency handoff curves.
     */
    fun computeDualFilterCutoffs(style: DjTransitionStyle, progress: Float): FloatArray {
        val p = progress.coerceIn(0f, 1f)
        return when (style) {
            DjTransitionStyle.OFF, DjTransitionStyle.EQUAL_POWER -> {
                floatArrayOf(OPEN_LOW_PASS_HZ, OFF_HIGH_PASS_HZ, OPEN_LOW_PASS_HZ, OFF_HIGH_PASS_HZ)
            }
            DjTransitionStyle.FILTER_SWEEP, DjTransitionStyle.AUTO -> {
                val outLp = glide(FILTER_ENTRY_HZ, FILTER_FLOOR_HZ, p.toDouble().pow(FILTER_SWEEP_SHAPE))
                val handover = ((p.toDouble() - (FILTER_BASS_SWAP_AT - BASS_SWAP_WIDTH)) / BASS_SWAP_WIDTH).coerceIn(0.0, 1.0)
                val outHp = bassCutoffHz(handover)
                val inEntryHp = entryHighPassHz(p, ENTRY_HIGH_PASS_HZ, ENTRY_OPEN_BY)
                val inHp = maxOf(inEntryHp, bassCutoffHz(1.0 - handover))
                floatArrayOf(outLp, outHp, OPEN_LOW_PASS_HZ, inHp)
            }
            DjTransitionStyle.BASS_SWAP -> {
                val handover = ((p.toDouble() - (0.55 - BASS_SWAP_WIDTH)) / BASS_SWAP_WIDTH).coerceIn(0.0, 1.0)
                val exitAmount = ((p.toDouble() - BLEND_EXIT_FROM) / (1.0 - BLEND_EXIT_FROM)).coerceIn(0.0, 1.0)
                val outLp = glide(OPEN_LOW_PASS_HZ.toDouble(), BLEND_EXIT_LOW_PASS_HZ, exitAmount)
                val outHp = bassCutoffHz(handover)
                val inHp = maxOf(
                    bassCutoffHz(1.0 - handover),
                    entryHighPassHz(p, BLEND_ENTRY_HIGH_PASS_HZ, BLEND_ENTRY_OPEN_BY)
                )
                floatArrayOf(outLp, outHp, OPEN_LOW_PASS_HZ, inHp)
            }
            DjTransitionStyle.ECHO_OUT -> {
                // Outgoing stays bright for crisp echo repeats while sub-bass swaps early at ECHO_AT
                val handover = ((p.toDouble() - (ECHO_AT - BASS_SWAP_WIDTH)) / BASS_SWAP_WIDTH).coerceIn(0.0, 1.0)
                val outHp = bassCutoffHz(handover)
                val inHp = maxOf(
                    bassCutoffHz(1.0 - handover),
                    entryHighPassHz(p, 520.0, 0.40)
                )
                floatArrayOf(OPEN_LOW_PASS_HZ, outHp, OPEN_LOW_PASS_HZ, inHp)
            }
        }
    }

    /**
     * Backward-compatible 2-cutoff signature `(outgoingLowPassHz, incomingHighPassHz)`.
     */
    fun computeFilterCutoffs(style: DjTransitionStyle, progress: Float): Pair<Float, Float> {
        val c = computeDualFilterCutoffs(style, progress)
        return c[0] to c[3]
    }

    /**
     * Returns matched tempo multiplier if within ±12% tolerance (supporting half/double octave fold),
     * or `null` when tempi cannot be beatmatched cleanly (BitChord-grade beatmatch policy).
     */
    fun findCompatibleBeatMatchRate(outgoingBpm: Float, incomingBpm: Float): Float? {
        if (outgoingBpm !in 55f..195f || incomingBpm !in 55f..195f) return null
        val candidates = listOf(incomingBpm, incomingBpm * 2f, incomingBpm * 0.5f)
        val bestRatio = candidates
            .map { eff -> outgoingBpm / eff }
            .minByOrNull { abs(1f - it) } ?: return null
        return bestRatio.takeIf { it in 0.88f..1.12f }
    }

    /**
     * BitChord-style symmetric dual-deck BPM tempo ramp:
     * returns `(outgoingSpeedMultiplier, incomingSpeedMultiplier)` at blend progress `p` in `0..1`.
     * - Compatible tempi (±12% with octave fold): outgoing eases from `1.0` toward the geometric
     *   midpoint BPM during `0..0.55`, while incoming locks to outgoing's live BPM and eases
     *   smoothly back to `1.0` during `0.55..1.0`.
     * - Incompatible tempi: both stay at `1.0f`.
     */
    fun computeSymmetricBeatMatchRates(
        outgoingBpm: Float,
        incomingBpm: Float,
        progress: Float
    ): Pair<Float, Float> {
        val ratio = findCompatibleBeatMatchRate(outgoingBpm, incomingBpm) ?: return 1f to 1f
        val p = progress.coerceIn(0f, 1f)
        val halfShiftIn = sqrt(ratio.toDouble()).toFloat()
        val halfShiftOut = (1f / halfShiftIn).coerceIn(0.90f, 1.10f)
        val outRampT = (p / 0.55f).coerceIn(0f, 1f)
        val outRate = 1f + (halfShiftOut - 1f) * outRampT
        val inRate = if (p <= 0.55f) {
            (ratio * outRate).coerceIn(0.88f, 1.12f)
        } else {
            val recoverT = ((p - 0.55f) / 0.45f).coerceIn(0f, 1f)
            val startAtHandoff = (ratio * halfShiftOut).coerceIn(0.88f, 1.12f)
            startAtHandoff + (1f - startAtHandoff) * recoverT
        }
        return outRate.coerceIn(0.90f, 1.10f) to inRate.coerceIn(0.88f, 1.12f)
    }

    /**
     * Computes incoming tempo-lock speed multiplier for beatmatching within ±8% tolerance
     * (supporting half/double BPM octave folding, matching BitChord's tempo compatibility policy).
     */
    fun computeBeatMatchRate(outgoingBpm: Float, incomingBpm: Float): Float {
        return findCompatibleBeatMatchRate(outgoingBpm, incomingBpm) ?: 1f
    }

    /**
     * Resolves AUTO style using real BPM compatibility when analyzed:
     * compatible tempi (±8%) -> BASS_SWAP (BitChord DJ_BLEND),
     * divergent analyzed tempi -> FILTER_SWEEP (BitChord DJ_FILTER),
     * otherwise deterministic phrase variety.
     */
    fun resolveAutoStyle(
        requested: DjTransitionStyle,
        outgoingTitle: String,
        incomingTitle: String,
        trackDurationMs: Long,
        outgoingBpm: Float = 0f,
        incomingBpm: Float = 0f
    ): DjTransitionStyle {
        if (requested != DjTransitionStyle.AUTO) return requested
        if (trackDurationMs in 1L..25_000L) return DjTransitionStyle.EQUAL_POWER

        if (findCompatibleBeatMatchRate(outgoingBpm, incomingBpm) != null) {
            return DjTransitionStyle.BASS_SWAP
        }
        if (outgoingBpm in 60f..190f && incomingBpm in 60f..190f) {
            return DjTransitionStyle.FILTER_SWEEP
        }
        val hash = ((outgoingTitle.hashCode() * 31) xor incomingTitle.hashCode()) and 0x7FFFFFFF
        return when (hash % 3) {
            0 -> DjTransitionStyle.FILTER_SWEEP
            1 -> DjTransitionStyle.BASS_SWAP
            else -> DjTransitionStyle.ECHO_OUT
        }
    }
}

/**
 * Lightweight on-device PCM analyzer modeled after BitChord's `TrackAnalyzer`:
 * decodes head & tail sections via `MediaExtractor` + `MediaCodec` to compute:
 * - true `cueInMs` (skipping leading digital silence)
 * - true `fadeOutEndMs` (trimming dead trailing silence so transitions hit seamlessly)
 * - autocorrelation BPM estimate
 * - normalized 28-bin visual waveform envelope
 */
object DjTrackAnalyzer {

    private const val DISK_CACHE_FILE = "izem_dj_cache_v1.json"
    private const val MAX_CACHE_ENTRIES = 200

    private val cache = ConcurrentHashMap<String, DjTrackAnalysis>()
    private val keyCache = ConcurrentHashMap<String, DjTrackAnalysis>()
    private val analysisMutex = Mutex()

    @Volatile
    private var diskLoaded = false

    fun getCached(uri: String): DjTrackAnalysis? = cache[uri]

    private fun buildDiskKey(uri: String, fileSizeBytes: Long, knownDurationMs: Long): String {
        return "$uri|$fileSizeBytes|$knownDurationMs"
    }

    private fun ensureDiskCacheLoaded(context: Context) {
        if (diskLoaded) return
        synchronized(this) {
            if (diskLoaded) return
            try {
                val file = File(context.filesDir, DISK_CACHE_FILE)
                if (file.exists() && file.length() > 0L) {
                    val root = JSONObject(file.readText())
                    val entries = root.optJSONObject("entries")
                    if (entries != null) {
                        val keys = entries.keys()
                        while (keys.hasNext()) {
                            val k = keys.next()
                            val obj = entries.optJSONObject(k) ?: continue
                            val uri = obj.optString("uri", "").ifBlank { continue }
                            val durMs = obj.optLong("durationMs", 0L)
                            val bpm = obj.optDouble("bpm", 0.0).toFloat()
                            val cueInMs = obj.optLong("cueInMs", 0L)
                            val fadeOutEndMs = obj.optLong("fadeOutEndMs", durMs)
                            val energyDb = obj.optDouble("energyDb", -14.0).toFloat()
                            val barsArr = obj.optJSONArray("waveformBars")
                            val bars = if (barsArr != null) {
                                List(barsArr.length()) { idx -> barsArr.optDouble(idx, 0.0).toFloat() }
                            } else emptyList()
                            val item = DjTrackAnalysis(
                                uri = uri,
                                durationMs = durMs,
                                bpm = bpm,
                                cueInMs = cueInMs,
                                fadeOutEndMs = fadeOutEndMs,
                                energyDb = energyDb,
                                waveformBars = bars
                            )
                            keyCache[k] = item
                            cache[uri] = item
                        }
                    }
                }
            } catch (_: Exception) {
            } finally {
                diskLoaded = true
            }
        }
    }

    private fun persistEntryToDisk(context: Context, compositeKey: String, analysis: DjTrackAnalysis) {
        synchronized(this) {
            try {
                keyCache[compositeKey] = analysis
                cache[analysis.uri] = analysis
                if (keyCache.size > MAX_CACHE_ENTRIES) {
                    val firstKey = keyCache.keys.firstOrNull()
                    if (firstKey != null) keyCache.remove(firstKey)
                }
                val root = JSONObject()
                val entries = JSONObject()
                for ((k, v) in keyCache) {
                    val obj = JSONObject()
                        .put("uri", v.uri)
                        .put("durationMs", v.durationMs)
                        .put("bpm", v.bpm.toDouble())
                        .put("cueInMs", v.cueInMs)
                        .put("fadeOutEndMs", v.fadeOutEndMs)
                        .put("energyDb", v.energyDb.toDouble())
                    if (v.waveformBars.isNotEmpty()) {
                        val arr = JSONArray()
                        v.waveformBars.forEach { b -> arr.put(b.toDouble()) }
                        obj.put("waveformBars", arr)
                    }
                    entries.put(k, obj)
                }
                root.put("version", 1)
                root.put("entries", entries)
                File(context.filesDir, DISK_CACHE_FILE).writeText(root.toString())
            } catch (_: Exception) {
            }
        }
    }

    suspend fun analyzeTrack(
        context: Context,
        uriString: String,
        knownDurationMs: Long,
        fileSizeBytes: Long = 0L
    ): DjTrackAnalysis = withContext(Dispatchers.Default) {
        val appContext = context.applicationContext
        ensureDiskCacheLoaded(appContext)
        val compositeKey = buildDiskKey(uriString, fileSizeBytes, knownDurationMs)
        keyCache[compositeKey]?.let { if (it.durationMs > 0L) return@withContext it }
        cache[uriString]?.let { if (it.durationMs > 0L && fileSizeBytes == 0L) return@withContext it }

        val fallback = DjTrackAnalysis(
            uri = uriString,
            durationMs = knownDurationMs.coerceAtLeast(0L),
            fadeOutEndMs = knownDurationMs.coerceAtLeast(0L)
        )
        if (uriString.isBlank()) return@withContext fallback

        analysisMutex.withLock {
            currentCoroutineContext().ensureActive()
            keyCache[compositeKey]?.let { if (it.durationMs > 0L) return@withLock it }

            val extractor = MediaExtractor()
            try {
                extractor.setDataSource(appContext, Uri.parse(uriString), null)
                var audioTrackIndex = -1
                var format: MediaFormat? = null
                for (i in 0 until extractor.trackCount) {
                    val tf = extractor.getTrackFormat(i)
                    val mime = tf.getString(MediaFormat.KEY_MIME)?.lowercase().orEmpty()
                    if (mime.startsWith("audio/")) {
                        audioTrackIndex = i
                        format = tf
                        break
                    }
                }
                if (audioTrackIndex < 0 || format == null) {
                    cache[uriString] = fallback
                    return@withLock fallback
                }

                extractor.selectTrack(audioTrackIndex)
                val durMs = if (format.containsKey(MediaFormat.KEY_DURATION)) {
                    (format.getLong(MediaFormat.KEY_DURATION) / 1000L).coerceAtLeast(knownDurationMs)
                } else knownDurationMs

                val sampleRate = if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                    format.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceIn(8_000, 192_000)
                } else 44_100
                val channels = if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                    format.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 8)
                } else 2

                // Decode head window (0..10s) for accurate Cue-In (and AI BPM for shorter 10..28s tracks)
                val wantAiPcm = IzemAiModelManager.isReady(appContext)
                val aiPcmCap = 28 * sampleRate
                val aiPcmBuffer = if (wantAiPcm) PcmCaptureBuffer(aiPcmCap, sampleRate) else null
                val useBodyForAi = durMs > 28_000L
                val headRms = decodeEnergyFrames(
                    extractor = extractor,
                    format = format,
                    initialSampleRate = sampleRate,
                    initialChannels = channels,
                    startMs = 0L,
                    spanMs = 10_000L,
                    pcmOut = if (!useBodyForAi && durMs >= 10_000L) aiPcmBuffer else null
                )
                currentCoroutineContext().ensureActive()

                // Decode musical body window (22% into track, 22s span) for accurate BPM (skips beatless intros)
                val bodyStartMs = if (durMs > 38_000L) (durMs * 22L / 100L).coerceAtMost(durMs - 24_000L) else 0L
                val bodyRms = if (useBodyForAi) {
                    decodeEnergyFrames(
                        extractor = extractor,
                        format = format,
                        initialSampleRate = sampleRate,
                        initialChannels = channels,
                        startMs = bodyStartMs,
                        spanMs = 22_000L,
                        pcmOut = aiPcmBuffer
                    )
                } else headRms
                currentCoroutineContext().ensureActive()

                // Decode tail window (last 14s) for true FadeOutEnd (skipping dead outro silence)
                val tailStartMs = (durMs - 14_000L).coerceAtLeast(0L)
                val tailRms = if (durMs > 18_000L) {
                    decodeEnergyFrames(extractor, format, sampleRate, channels, tailStartMs, 14_000L)
                } else headRms
                currentCoroutineContext().ensureActive()

                val frameStepMs = 20f
                val peakRms = (headRms + bodyRms + tailRms).maxOrNull()?.coerceAtLeast(1e-5f) ?: 0.25f
                val silenceThresh = maxOf(0.004f, peakRms * 0.03f)

                var firstActiveIdx = 0
                for (i in headRms.indices) {
                    if (headRms[i] >= silenceThresh) {
                        firstActiveIdx = i
                        break
                    }
                }
                val cueInMs = (firstActiveIdx * frameStepMs).toLong()
                    .coerceIn(0L, (durMs / 5L).coerceAtMost(5_500L))

                val tailWindowStart = if (durMs > 18_000L) tailStartMs else 0L
                var lastActiveOffset = tailRms.lastIndex.coerceAtLeast(0)
                for (i in tailRms.indices.reversed()) {
                    if (tailRms[i] >= silenceThresh) {
                        lastActiveOffset = i
                        break
                    }
                }
                val candidateEnd = tailWindowStart + ((lastActiveOffset + 1) * frameStepMs).toLong()
                val fadeOutEndMs = if (durMs > 12_000L && candidateEnd in (durMs - 11_000L)..durMs) {
                    candidateEnd.coerceAtLeast(durMs - 9_000L)
                } else durMs

                // Prefer BitChord's Beat This! ONNX neural beat/downbeat model when downloaded
                val aiOffsetSeconds = if (useBodyForAi) bodyStartMs / 1000.0 else 0.0
                val aiBpm = if (aiPcmBuffer != null && aiPcmBuffer.count >= aiPcmBuffer.sampleRate * 4) {
                    val mono = aiPcmBuffer.toTrimmedArray()
                    val pcm22k = IzemMelSpectrogram.resampleTo22050(mono, aiPcmBuffer.sampleRate)
                    IzemAiBeatTracker.track(appContext, pcm22k, aiOffsetSeconds)?.bpm?.toFloat()
                } else null

                val bpm = aiBpm?.takeIf { it > 0f }
                    ?: estimateBpmFromRms(bodyRms, frameStepMs).takeIf { it > 0f }
                    ?: estimateBpmFromRms(headRms, frameStepMs)
                val waveform = downsampleBars(if (bodyRms.size >= 28) bodyRms else headRms, 28)
                val avgRms = if (bodyRms.isEmpty()) 0.2f else bodyRms.average().toFloat().coerceAtLeast(1e-4f)
                val energyDb = (20.0 * log10(avgRms.toDouble())).toFloat().coerceIn(-60f, 0f)

                val result = DjTrackAnalysis(
                    uri = uriString,
                    durationMs = durMs,
                    bpm = bpm,
                    cueInMs = cueInMs,
                    fadeOutEndMs = fadeOutEndMs,
                    energyDb = energyDb,
                    waveformBars = waveform
                )
                persistEntryToDisk(appContext, compositeKey, result)
                result
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                cache[uriString] = fallback
                fallback
            } finally {
                runCatching { extractor.release() }
            }
        }
    }

    private suspend fun decodeEnergyFrames(
        extractor: MediaExtractor,
        format: MediaFormat,
        initialSampleRate: Int,
        initialChannels: Int,
        startMs: Long,
        spanMs: Long,
        pcmOut: PcmCaptureBuffer? = null
    ): FloatArray {
        val mime = format.getString(MediaFormat.KEY_MIME) ?: return FloatArray(0)
        var codec: MediaCodec? = null
        val rmsList = ArrayList<Float>(1024)
        var currentSampleRate = initialSampleRate
        var currentChannels = initialChannels
        var blockSqSum = 0.0
        var blockSamples = 0

        try {
            extractor.seekTo(startMs * 1000L, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()

            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var targetFramesPerBin = (currentSampleRate * 0.020f).toInt().coerceAtLeast(128)
            val maxWallDeadline = System.currentTimeMillis() + 1_800L
            val endUs = (startMs + spanMs) * 1000L

            while (!outputDone && System.currentTimeMillis() < maxWallDeadline) {
                currentCoroutineContext().ensureActive()
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(4_000L)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx)
                        val sampleSize = if (inBuf != null) extractor.readSampleData(inBuf, 0) else -1
                        val ptsUs = extractor.sampleTime
                        if (sampleSize < 0 || ptsUs > endUs) {
                            codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            codec.queueInputBuffer(inIdx, 0, sampleSize, ptsUs, 0)
                            extractor.advance()
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(info, 4_000L)
                when {
                    outIdx >= 0 -> {
                        val outBuf = codec.getOutputBuffer(outIdx)
                        if (outBuf != null && info.size > 0) {
                            outBuf.position(info.offset)
                            outBuf.limit(info.offset + info.size)
                            val sBuf = outBuf.order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                            val count = sBuf.remaining()
                            var i = 0
                            while (i + currentChannels - 1 < count) {
                                var mono = 0f
                                for (c in 0 until currentChannels) {
                                    mono += sBuf.get(i + c) / 32768f
                                }
                                mono /= currentChannels.toFloat()
                                pcmOut?.append(mono)
                                blockSqSum += (mono * mono).toDouble()
                                blockSamples++
                                if (blockSamples >= targetFramesPerBin) {
                                    rmsList.add(sqrt(blockSqSum / blockSamples).toFloat())
                                    blockSqSum = 0.0
                                    blockSamples = 0
                                }
                                i += currentChannels
                            }
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0 || rmsList.size >= 950) {
                            outputDone = true
                        }
                    }
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        val newFmt = codec.outputFormat
                        if (newFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            currentSampleRate = newFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceAtLeast(8_000)
                            targetFramesPerBin = (currentSampleRate * 0.020f).toInt().coerceAtLeast(128)
                            pcmOut?.sampleRate = currentSampleRate
                        }
                        if (newFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            currentChannels = newFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 8)
                        }
                    }
                }
            }
            if (blockSamples > 0) {
                rmsList.add(sqrt(blockSqSum / blockSamples).toFloat())
            }
        } catch (_: Exception) {
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
        }
        return rmsList.toFloatArray()
    }

    private fun estimateBpmFromRms(rms: FloatArray, stepMs: Float): Float {
        if (rms.size < 160) return 0f
        val flux = FloatArray(rms.size)
        for (i in 1 until rms.size) {
            flux[i] = max(0f, rms[i] - rms[i - 1])
        }
        val minBpm = 68f
        val maxBpm = 172f
        val minLag = ((60_000f / maxBpm) / stepMs).toInt().coerceAtLeast(10)
        val maxLag = ((60_000f / minBpm) / stepMs).toInt().coerceAtMost(rms.size / 2)
        if (maxLag <= minLag) return 0f

        var bestLag = 0
        var bestScore = -1.0
        for (lag in minLag..maxLag) {
            var corr = 0.0
            for (i in 0 until (flux.size - lag)) {
                corr += flux[i] * flux[i + lag]
            }
            val bpm = 60_000f / (lag * stepMs)
            // Gentle dance-tempo octave prior (88..155 BPM) matching BitChord heuristic
            val weight = if (bpm in 88f..155f) 1.12 else 0.96
            val weighted = corr * weight
            if (weighted > bestScore) {
                bestScore = weighted
                bestLag = lag
            }
        }
        if (bestLag <= 0 || bestScore <= 1e-6) return 0f
        return (60_000f / (bestLag * stepMs)).roundToInt().toFloat()
    }

    private fun downsampleBars(rms: FloatArray, barCount: Int): List<Float> {
        if (rms.isEmpty() || barCount <= 0) return emptyList()
        val maxVal = rms.maxOrNull()?.coerceAtLeast(1e-4f) ?: 1f
        val out = ArrayList<Float>(barCount)
        val step = rms.size.toFloat() / barCount.toFloat()
        for (b in 0 until barCount) {
            val from = (b * step).toInt().coerceIn(0, rms.lastIndex)
            val to = ((b + 1) * step).toInt().coerceIn(from + 1, rms.size)
            var peak = 0f
            for (k in from until to) {
                if (rms[k] > peak) peak = rms[k]
            }
            out.add((peak / maxVal).coerceIn(0.10f, 1f))
        }
        return out
    }
}

/**
 * 24 dB/octave cascaded trapezoidal state-variable Butterworth filter + feedback echo tail,
 * inspired by BitChord's TransitionFilterProcessor.
 */
@UnstableApi
class DjTransitionFilterProcessor : BaseAudioProcessor() {

    @Volatile
    private var targetLowPassHz: Float = DjMixCurve.OPEN_LOW_PASS_HZ

    @Volatile
    private var targetHighPassHz: Float = DjMixCurve.OFF_HIGH_PASS_HZ

    @Volatile
    private var echoEngaged: Boolean = false

    @Volatile
    private var echoDryGain: Float = 1f

    @Volatile
    private var echoSendGain: Float = 0f

    @Volatile
    private var echoDelaySeconds: Float = 0.36f

    private var channels = 0
    private var sampleRate = 0

    private var currentLowPassHz = DjMixCurve.OPEN_LOW_PASS_HZ
    private var currentHighPassHz = DjMixCurve.OFF_HIGH_PASS_HZ

    private var lpIc1 = FloatArray(0)
    private var lpIc2 = FloatArray(0)
    private var hpIc1 = FloatArray(0)
    private var hpIc2 = FloatArray(0)

    private var echoRing = FloatArray(0)
    private var echoWriteIdx = 0
    private var filterDirty = false

    fun setCutoffs(lowPassHz: Float, highPassHz: Float) {
        targetLowPassHz = lowPassHz.coerceIn(120f, DjMixCurve.OPEN_LOW_PASS_HZ)
        targetHighPassHz = highPassHz.coerceIn(DjMixCurve.OFF_HIGH_PASS_HZ, 4_500f)
    }

    fun setEcho(engaged: Boolean, dryGain: Float = 1f, sendGain: Float = 0.5f, delaySeconds: Float = 0.36f) {
        echoEngaged = engaged
        echoDryGain = dryGain.coerceIn(0f, 1f)
        echoSendGain = sendGain.coerceIn(0f, 0.72f)
        echoDelaySeconds = delaySeconds.coerceIn(0.12f, 0.75f)
    }

    fun resetNeutral() {
        targetLowPassHz = DjMixCurve.OPEN_LOW_PASS_HZ
        targetHighPassHz = DjMixCurve.OFF_HIGH_PASS_HZ
        echoEngaged = false
        echoDryGain = 1f
        echoSendGain = 0f
    }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        val supported = inputAudioFormat.encoding == C.ENCODING_PCM_16BIT ||
            inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT
        if (!supported || inputAudioFormat.channelCount !in 1..8 || inputAudioFormat.sampleRate <= 0) {
            return AudioProcessor.AudioFormat.NOT_SET
        }
        channels = inputAudioFormat.channelCount
        sampleRate = inputAudioFormat.sampleRate
        val stateLen = STAGES * channels
        if (lpIc1.size != stateLen) {
            lpIc1 = FloatArray(stateLen)
            lpIc2 = FloatArray(stateLen)
            hpIc1 = FloatArray(stateLen)
            hpIc2 = FloatArray(stateLen)
        }
        return inputAudioFormat
    }

    override fun onFlush() {
        lpIc1.fill(0f)
        lpIc2.fill(0f)
        hpIc1.fill(0f)
        hpIc2.fill(0f)
        echoRing.fill(0f)
        echoWriteIdx = 0
        currentLowPassHz = targetLowPassHz
        currentHighPassHz = targetHighPassHz
        filterDirty = false
    }

    override fun onReset() {
        lpIc1 = FloatArray(0)
        lpIc2 = FloatArray(0)
        hpIc1 = FloatArray(0)
        hpIc2 = FloatArray(0)
        echoRing = FloatArray(0)
        echoWriteIdx = 0
        filterDirty = false
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return

        val outputBuffer = replaceOutputBuffer(remaining).order(ByteOrder.nativeOrder())
        val isFloat = inputAudioFormat.encoding == C.ENCODING_PCM_FLOAT
        val tLp = targetLowPassHz
        val tHp = targetHighPassHz
        val useEcho = echoEngaged

        currentLowPassHz += (tLp - currentLowPassHz) * 0.45f
        currentHighPassHz += (tHp - currentHighPassHz) * 0.45f

        val lpActive = currentLowPassHz < 19_200f
        val hpActive = currentHighPassHz > 28f

        if (!lpActive && !hpActive && !useEcho && !filterDirty) {
            outputBuffer.put(inputBuffer)
            outputBuffer.flip()
            return
        }

        if (!lpActive && !hpActive && !useEcho && filterDirty) {
            lpIc1.fill(0f)
            lpIc2.fill(0f)
            hpIc1.fill(0f)
            hpIc2.fill(0f)
            filterDirty = false
            outputBuffer.put(inputBuffer)
            outputBuffer.flip()
            return
        }

        filterDirty = true
        val sr = sampleRate.coerceAtLeast(8_000).toDouble()

        val lpG = if (lpActive) tan(PI * min(currentLowPassHz.toDouble(), sr * 0.44) / sr).toFloat() else 0f
        val hpG = if (hpActive) tan(PI * min(currentHighPassHz.toDouble(), sr * 0.44) / sr).toFloat() else 0f

        var delayFrames = 0
        if (useEcho) {
            delayFrames = (echoDelaySeconds * sampleRate).toInt().coerceAtLeast(64)
            val neededLen = delayFrames * channels
            if (echoRing.size != neededLen) {
                echoRing = FloatArray(neededLen)
                echoWriteIdx = 0
            }
        } else if (echoRing.isNotEmpty()) {
            echoRing = FloatArray(0)
            echoWriteIdx = 0
        }

        val chCount = channels.coerceAtLeast(1)
        val bytesPerSample = if (isFloat) 4 else 2
        val totalSamples = remaining / bytesPerSample
        val frameCount = totalSamples / chCount
        val inBuf = inputBuffer.duplicate().order(ByteOrder.nativeOrder())

        for (f in 0 until frameCount) {
            for (ch in 0 until chCount) {
                var x = if (isFloat) {
                    inBuf.getFloat()
                } else {
                    inBuf.getShort() / 32768f
                }

                if (lpActive) {
                    for (s in 0 until STAGES) {
                        val idx = s * chCount + ch
                        val k = BUTTERWORTH_K[s]
                        val a1 = 1f / (1f + lpG * (lpG + k))
                        val a2 = lpG * a1
                        val a3 = lpG * a2
                        val v3 = x - lpIc2[idx]
                        val v1 = a1 * lpIc1[idx] + a2 * v3
                        val v2 = lpIc2[idx] + a2 * lpIc1[idx] + a3 * v3
                        lpIc1[idx] = 2f * v1 - lpIc1[idx]
                        lpIc2[idx] = 2f * v2 - lpIc2[idx]
                        x = v2
                    }
                }

                if (hpActive) {
                    for (s in 0 until STAGES) {
                        val idx = s * chCount + ch
                        val k = BUTTERWORTH_K[s]
                        val a1 = 1f / (1f + hpG * (hpG + k))
                        val a2 = hpG * a1
                        val a3 = hpG * a2
                        val v3 = x - hpIc2[idx]
                        val v1 = a1 * hpIc1[idx] + a2 * v3
                        val v2 = hpIc2[idx] + a2 * hpIc1[idx] + a3 * v3
                        hpIc1[idx] = 2f * v1 - hpIc1[idx]
                        hpIc2[idx] = 2f * v2 - hpIc2[idx]
                        x = x - k * v1 - v2
                    }
                }

                if (useEcho && echoRing.isNotEmpty()) {
                    val ringPos = echoWriteIdx * chCount + ch
                    val delayed = echoRing[ringPos]
                    echoRing[ringPos] = (x * echoSendGain + delayed * DjMixCurve.ECHO_DECAY).coerceIn(-1.2f, 1.2f)
                    x = x * echoDryGain + delayed
                }

                val out = x.coerceIn(-1f, 1f)
                if (isFloat) {
                    outputBuffer.putFloat(out)
                } else {
                    outputBuffer.putShort((out * 32767f).toInt().coerceIn(-32768, 32767).toShort())
                }
            }
            if (useEcho && delayFrames > 0) {
                echoWriteIdx = (echoWriteIdx + 1) % delayFrames
            }
        }

        inputBuffer.position(inputBuffer.limit())
        outputBuffer.flip()
    }

    private companion object {
        const val STAGES = 2
        val BUTTERWORTH_K = floatArrayOf(1.847759f, 0.765367f)
    }
}

@androidx.annotation.OptIn(UnstableApi::class)
fun buildDjAwareExoPlayer(
    context: Context,
    filterProcessor: DjTransitionFilterProcessor,
    handleAudioFocus: Boolean,
    replayGainProcessor: ReplayGainAudioProcessor = ReplayGainAudioProcessor()
): ExoPlayer {
    val renderersFactory = object : DefaultRenderersFactory(context) {
        override fun buildAudioSink(
            context: Context,
            enableFloatOutput: Boolean,
            enableAudioTrackPlaybackParams: Boolean
        ): AudioSink {
            return DefaultAudioSink.Builder(context)
                .setEnableFloatOutput(enableFloatOutput)
                .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                .setAudioProcessors(arrayOf(replayGainProcessor, filterProcessor))
                .build()
        }

        override fun buildAudioRenderers(
            context: Context,
            extensionRendererMode: Int,
            mediaCodecSelector: MediaCodecSelector,
            enableDecoderFallback: Boolean,
            audioSink: AudioSink,
            eventHandler: Handler,
            eventListener: AudioRendererEventListener,
            out: ArrayList<Renderer>
        ) {
            super.buildAudioRenderers(
                context,
                extensionRendererMode,
                mediaCodecSelector,
                enableDecoderFallback,
                audioSink,
                eventHandler,
                eventListener,
                out
            )
            // Append BitChord's vendored FFmpeg audio renderer last so platform decoders win
            // whenever available, while ALAC, AC-3, E-AC-3 (Atmos), AC-4, TrueHD & DTS play natively.
            runCatching {
                if (FfmpegLibrary.isAvailable()) {
                    out.add(FfmpegAudioRenderer(eventHandler, eventListener, audioSink))
                }
            }
        }
    }
        .setEnableDecoderFallback(true)
        .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER)
    val gaplessLoadControl = DefaultLoadControl.Builder()
        .setBufferDurationsMs(15_000, 50_000, 500, 1_500)
        .setBackBuffer(5_000, true)
        .build()
    return ExoPlayer.Builder(context, renderersFactory)
        .setLoadControl(gaplessLoadControl)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                .setUsage(C.USAGE_MEDIA)
                .build(),
            handleAudioFocus
        )
        .setHandleAudioBecomingNoisy(handleAudioFocus)
        .build()
}

/**
 * Primitive float PCM buffer avoiding boxed `ArrayList<Float>` heap bloat (~16-20 MB -> ~3.8 MB)
 * while tracking the actual decoded output sample rate reported by MediaCodec.
 */
internal class PcmCaptureBuffer(capacity: Int, initialSampleRate: Int) {
    val samples: FloatArray = FloatArray(capacity.coerceAtLeast(0))
    var count: Int = 0
        private set
    var sampleRate: Int = initialSampleRate

    fun append(sample: Float) {
        if (count < samples.size) {
            samples[count] = sample
            count++
        }
    }

    fun toTrimmedArray(): FloatArray = samples.copyOf(count)
}
