package com.example.miplayerv13.audio

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import com.example.miplayerv13.data.IzemDiagnostics
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.FloatBuffer
import java.security.MessageDigest
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

sealed interface AiModelState {
    data object Missing : AiModelState
    data class Downloading(val fraction: Float) : AiModelState
    data object Ready : AiModelState
    data class Failed(val reason: String) : AiModelState
}

/**
 * On-demand manager for BitChord-1.12's `Beat This!` ONNX neural beat/downbeat model
 * (`beat_this_final0_q8.onnx`, 23 MB, MIT-licensed).
 * Never bundled inside the APK — downloaded into `filesDir` only when requested,
 * verified against exact size and SHA-256 before activation.
 */
object IzemAiModelManager {

    const val MODEL_FILE_NAME = "beat_this_final0_q8.onnx"
    const val MODEL_BYTES = 23_138_816L
    const val MODEL_SHA256 = "7801f9c1adfd5ff193f37ececa3320bf1fda1ddee2bf7de341cea4c25ffd0acd"
    private const val MODEL_URL =
        "https://github.com/TeamBitChord/BitChord/releases/latest/download/model_beat_this_final0_q8.onnx"
    private const val MAX_REDIRECTS = 6

    private val _state = MutableStateFlow<AiModelState>(AiModelState.Missing)
    val state: StateFlow<AiModelState> = _state.asStateFlow()

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()
    private var downloadJob: Job? = null

    fun modelFile(context: Context): File = File(context.applicationContext.filesDir, MODEL_FILE_NAME)

    fun isReady(context: Context): Boolean {
        val f = modelFile(context)
        return f.isFile && f.length() == MODEL_BYTES
    }

    fun refreshState(context: Context) {
        synchronized(lock) {
            if (downloadJob?.isActive == true) return
            _state.value = if (isReady(context)) AiModelState.Ready else AiModelState.Missing
        }
    }

    fun startDownload(context: Context) {
        val appContext = context.applicationContext
        synchronized(lock) {
            if (isReady(appContext)) {
                _state.value = AiModelState.Ready
                return
            }
            if (downloadJob?.isActive == true) return
            _state.value = AiModelState.Downloading(0f)
            downloadJob = scope.launch {
                val target = modelFile(appContext)
                val tmp = File(appContext.filesDir, "$MODEL_FILE_NAME.part")
                try {
                    IzemDiagnostics.record("AutoMixAI", "Starting Beat This! ONNX download")
                    downloadWithRedirects(MODEL_URL, tmp) { received, total ->
                        val denom = if (total > 0L) total else MODEL_BYTES
                        val frac = (received.toFloat() / denom.toFloat()).coerceIn(0f, 0.99f)
                        _state.value = AiModelState.Downloading(frac)
                    }
                    if (tmp.length() != MODEL_BYTES) {
                        throw IllegalStateException("Size mismatch: ${tmp.length()} != $MODEL_BYTES")
                    }
                    val actualHash = sha256Hex(tmp)
                    if (!actualHash.equals(MODEL_SHA256, ignoreCase = true)) {
                        throw IllegalStateException("SHA-256 mismatch")
                    }
                    if (target.exists()) target.delete()
                    if (!tmp.renameTo(target)) {
                        tmp.copyTo(target, overwrite = true)
                        tmp.delete()
                    }
                    _state.value = AiModelState.Ready
                    IzemDiagnostics.record("AutoMixAI", "Beat This! model ready & verified")
                } catch (e: Exception) {
                    runCatching { tmp.delete() }
                    val msg = e.message?.takeIf { it.isNotBlank() } ?: e.javaClass.simpleName
                    _state.value = AiModelState.Failed(msg)
                    IzemDiagnostics.record("AutoMixAI", "Download failed: $msg")
                }
            }
        }
    }

    fun deleteModel(context: Context) {
        val appContext = context.applicationContext
        synchronized(lock) {
            if (downloadJob?.isActive == true) return
            IzemAiBeatTracker.release()
            runCatching { modelFile(appContext).delete() }
            runCatching { File(appContext.filesDir, "$MODEL_FILE_NAME.part").delete() }
            _state.value = AiModelState.Missing
            IzemDiagnostics.record("AutoMixAI", "Beat This! model deleted")
        }
    }

    private fun downloadWithRedirects(
        startUrl: String,
        dest: File,
        onProgress: (Long, Long) -> Unit
    ) {
        var currentUrl = startUrl
        repeat(MAX_REDIRECTS) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 15_000
                readTimeout = 30_000
                setRequestProperty("User-Agent", "IZEM-Android")
            }
            try {
                val code = conn.responseCode
                if (code in listOf(301, 302, 303, 307, 308)) {
                    val loc = conn.getHeaderField("Location")
                        ?: throw IllegalStateException("Redirect missing Location header")
                    currentUrl = URL(URL(currentUrl), loc).toString()
                    return@repeat
                }
                if (code !in 200..299) {
                    throw IllegalStateException("HTTP $code")
                }
                val total = conn.contentLengthLong
                var received = 0L
                var lastReport = 0L
                conn.inputStream.use { input ->
                    FileOutputStream(dest).use { output ->
                        val buf = ByteArray(32 * 1024)
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            output.write(buf, 0, n)
                            received += n
                            if (received - lastReport >= 128 * 1024L || received == total) {
                                lastReport = received
                                onProgress(received, total)
                            }
                        }
                    }
                }
                return
            } finally {
                conn.disconnect()
            }
        }
        throw IllegalStateException("Too many redirects")
    }

    private fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                digest.update(buf, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}

/**
 * Neural Beat & Downbeat tracker powered by BitChord's `Beat This!` ONNX model.
 * Pure post-processing helpers (`pickPeaks`, `tempoFromBeats`, `gridConfidence`) are JVM-testable.
 */
object IzemAiBeatTracker {

    const val CHUNK_FRAMES = 1500
    const val BORDER_FRAMES = 6
    private const val PEAK_WINDOW = 7
    private const val MIN_BEATS = 8
    private const val MIN_TEMPO = 40.0
    private const val MAX_TEMPO = 220.0

    data class AiBeatGrid(
        val beats: List<Double>,
        val downbeats: List<Double>,
        val bpm: Double,
        val beatInterval: Double,
        val firstBeat: Double,
        val confidence: Double
    )

    @Volatile
    private var session: OrtSession? = null
    private val lock = Any()

    private fun getOrOpenSession(context: Context): OrtSession? {
        session?.let { return it }
        synchronized(lock) {
            session?.let { return it }
            if (!IzemAiModelManager.isReady(context)) return null
            val path = IzemAiModelManager.modelFile(context).absolutePath
            return runCatching {
                val threads = Runtime.getRuntime().availableProcessors().coerceIn(1, 2)
                runCatching { openSession(path, threads, OrtSession.SessionOptions.OptLevel.ALL_OPT) }
                    .recoverCatching { openSession(path, threads, OrtSession.SessionOptions.OptLevel.BASIC_OPT) }
                    .getOrThrow()
                    .also { session = it }
            }.onFailure {
                IzemDiagnostics.record("AutoMixAI", "ONNX session failed: ${it.message}")
            }.getOrNull()
        }
    }

    private fun openSession(
        path: String,
        threads: Int,
        level: OrtSession.SessionOptions.OptLevel
    ): OrtSession {
        return OrtSession.SessionOptions().use { options ->
            options.setIntraOpNumThreads(threads)
            options.setOptimizationLevel(level)
            options.setCPUArenaAllocator(false)
            options.setMemoryPatternOptimization(false)
            OrtEnvironment.getEnvironment().createSession(path, options)
        }
    }

    fun release() {
        synchronized(lock) {
            runCatching { session?.close() }
            session = null
        }
    }

    /**
     * Tracks beats & downbeats from mono 22,050 Hz PCM. Returns null safely on any failure so
     * AutoMix falls back cleanly without interrupting playback.
     */
    @Suppress("UNCHECKED_CAST")
    fun track(context: Context, pcm22k: FloatArray, offsetSeconds: Double = 0.0): AiBeatGrid? {
        val spectrogram = IzemMelSpectrogram.compute(pcm22k) ?: return null

        val beatLogits = FloatArray(spectrogram.frames)
        val downbeatLogits = FloatArray(spectrogram.frames)
        val ok = synchronized(lock) {
            val activeSession = getOrOpenSession(context) ?: return@synchronized false
            runCatching {
                val env = OrtEnvironment.getEnvironment()
                val mels = spectrogram.mels
                val inputName = activeSession.inputNames.first()
                val stride = CHUNK_FRAMES - 2 * BORDER_FRAMES
                var start = 0
                while (start < spectrogram.frames) {
                    val length = min(CHUNK_FRAMES, spectrogram.frames - start)
                    if (length <= 2 * BORDER_FRAMES && start > 0) break
                    val chunk = spectrogram.values.copyOfRange(start * mels, (start + length) * mels)
                    val shape = longArrayOf(1, length.toLong(), mels.toLong())
                    OnnxTensor.createTensor(env, FloatBuffer.wrap(chunk), shape).use { tensor ->
                        activeSession.run(mapOf(inputName to tensor)).use { outputs ->
                            val beat = (outputs.get(0).value as Array<FloatArray>)[0]
                            val down = (outputs.get(1).value as Array<FloatArray>)[0]
                            val keepFrom = if (start == 0) 0 else BORDER_FRAMES
                            val keepTo = if (start + length >= spectrogram.frames) length else length - BORDER_FRAMES
                            for (i in keepFrom until keepTo) {
                                val t = start + i
                                if (t >= beatLogits.size) break
                                beatLogits[t] = beat[i]
                                downbeatLogits[t] = down[i]
                            }
                        }
                    }
                    if (start + length >= spectrogram.frames) break
                    start += stride
                }
                true
            }.onFailure {
                IzemDiagnostics.record("AutoMixAI", "ONNX inference error: ${it.message}")
            }.getOrDefault(false)
        }

        if (!ok) return null
        val fps = IzemMelSpectrogram.FRAME_RATE
        val beatFrames = pickPeaks(beatLogits)
        val beats = beatFrames.map { it / fps + offsetSeconds }
        if (beats.size < MIN_BEATS) return null
        val bpm = tempoFromBeats(beats)
        if (bpm <= 0.0) return null

        val downbeats = pickPeaks(downbeatLogits)
            .map { it / fps + offsetSeconds }
            .map { time -> beats.minByOrNull { abs(it - time) } ?: beats.first() }
            .distinct()
            .sorted()

        val conf = gridConfidence(
            beats = beats,
            peakLogits = beatFrames.map { f -> beatLogits.getOrElse(f.roundToInt()) { 0f }.toDouble() }
        )
        IzemDiagnostics.record(
            "AutoMixAI",
            "Beat This! BPM=%.1f beats=%d downbeats=%d conf=%.2f".format(bpm, beats.size, downbeats.size, conf)
        )
        return AiBeatGrid(
            beats = beats,
            downbeats = downbeats,
            bpm = bpm,
            beatInterval = 60.0 / bpm,
            firstBeat = beats.first(),
            confidence = conf
        )
    }

    private fun median(values: List<Double>): Double {
        if (values.isEmpty()) return 0.0
        val sorted = values.sorted()
        return sorted[sorted.size / 2]
    }

    /**
     * Local maxima over a 7-frame window with positive logits, collapsed & refined with a
     * parabolic sub-frame fit (BitChord `BeatTracker.pickPeaks`).
     */
    fun pickPeaks(logits: FloatArray): List<Double> {
        val half = PEAK_WINDOW / 2
        val peaks = ArrayList<Int>()
        for (i in logits.indices) {
            if (logits[i] <= 0f) continue
            var isMax = true
            for (off in -half..half) {
                val nb = i + off
                if (nb < 0 || nb >= logits.size) continue
                if (logits[nb] > logits[i]) {
                    isMax = false
                    break
                }
            }
            if (isMax) peaks += i
        }
        val deduped = ArrayList<Int>()
        var idx = 0
        while (idx < peaks.size) {
            var mean = peaks[idx].toDouble()
            var count = 1
            while (idx + 1 < peaks.size && peaks[idx + 1] - mean <= 1) {
                idx++
                count++
                mean += (peaks[idx] - mean) / count
            }
            deduped += mean.roundToInt()
            idx++
        }
        return deduped.map { frame ->
            if (frame <= 0 || frame + 1 >= logits.size) return@map frame.toDouble()
            val left = logits[frame - 1].toDouble()
            val center = logits[frame].toDouble()
            val right = logits[frame + 1].toDouble()
            val denom = left - 2.0 * center + right
            if (abs(denom) <= 1e-9) frame.toDouble()
            else frame + (0.5 * (left - right) / denom).coerceIn(-0.5, 0.5)
        }
    }

    /** Median inter-beat interval converted to BPM, or 0 when outside [40, 220]. */
    fun tempoFromBeats(beats: List<Double>): Double {
        if (beats.size < MIN_BEATS) return 0.0
        val gaps = beats.zipWithNext { l, r -> r - l }
        val rough = median(gaps)
        if (rough <= 0.0) return 0.0
        val kept = gaps.filter { abs(it - rough) <= rough * 0.2 }
        val interval = median(if (kept.size >= 4) kept else gaps)
        if (interval <= 0.0) return 0.0
        val bpm = 60.0 / interval
        return if (bpm in MIN_TEMPO..MAX_TEMPO) bpm else 0.0
    }

    /** Confidence score in [0, 0.95] from beat spacing regularity and peak logit decisiveness. */
    fun gridConfidence(beats: List<Double>, peakLogits: List<Double>): Double {
        if (beats.size < MIN_BEATS) return 0.0
        val gaps = beats.zipWithNext { l, r -> r - l }
        val interval = median(gaps)
        if (interval <= 0.0) return 0.0
        val regular = gaps.count { abs(it - interval) <= interval * 0.1 }.toDouble() / gaps.size
        val strength = 1.0 / (1.0 + exp(-(median(peakLogits) - 0.5)))
        return max(0.0, min(0.95, 0.35 + 0.4 * regular + 0.25 * strength))
    }
}
