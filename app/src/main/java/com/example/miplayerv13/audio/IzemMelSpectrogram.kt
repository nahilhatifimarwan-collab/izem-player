package com.example.miplayerv13.audio

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Pure Kotlin log-mel front end matching BitChord / Beat This! (CPJKU, ISMIR 2024):
 * - Sample rate: 22,050 Hz mono float PCM
 * - FFT size: 1024 (periodic Hann window, reflect center padding of 512 samples)
 * - Hop length: 441 samples (exact 50 FPS)
 * - Mel bands: 128 Slaney-scale triangular filters (30 Hz..11,000 Hz, area-normalized)
 * - Compression: ln(1 + 1000 * magnitude)
 *
 * 100% pure Kotlin / JVM-testable (zero Android dependencies).
 */
object IzemMelSpectrogram {

    const val SAMPLE_RATE = 22_050
    const val N_FFT = 1024
    const val HOP = 441
    const val N_MELS = 128
    const val F_MIN = 30.0
    const val F_MAX = 11_000.0
    const val FRAME_RATE = SAMPLE_RATE.toDouble() / HOP.toDouble() // 50.0 fps
    private const val HALF_FFT = N_FFT / 2
    private const val NUM_BINS = HALF_FFT + 1 // 513

    data class Spectrogram(val values: FloatArray, val frames: Int, val mels: Int = N_MELS) {
        val durationSeconds: Double get() = frames / FRAME_RATE

        override fun equals(other: Any?): Boolean =
            this === other || (other is Spectrogram && frames == other.frames && mels == other.mels && values.contentEquals(other.values))

        override fun hashCode(): Int = 31 * (31 * values.contentHashCode() + frames) + mels
    }

    private val hannWindow: FloatArray by lazy {
        FloatArray(N_FFT) { n ->
            (0.5 * (1.0 - cos(2.0 * PI * n / N_FFT))).toFloat()
        }
    }

    private val bitRev: IntArray by lazy {
        val table = IntArray(N_FFT)
        var j = 0
        for (i in 1 until N_FFT) {
            var bit = N_FFT shr 1
            while ((j and bit) != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            table[i] = j
        }
        table
    }

    private val twiddleCos: DoubleArray by lazy {
        DoubleArray(HALF_FFT) { k -> cos(-2.0 * PI * k / N_FFT) }
    }

    private val twiddleSin: DoubleArray by lazy {
        DoubleArray(HALF_FFT) { k -> sin(-2.0 * PI * k / N_FFT) }
    }

    // Slaney mel filterbank stored densely as N_MELS rows x [start, weights]
    private class SparseFilter(val startBin: Int, val weights: FloatArray)

    private val melFilters: Array<SparseFilter> by lazy { buildSlaneyFilterbank() }

    private fun hzToMelSlaney(hz: Double): Double {
        val fSp = 200.0 / 3.0
        val minLogHz = 1000.0
        val minLogMel = minLogHz / fSp
        val logStep = ln(6.4) / 27.0
        return if (hz < minLogHz) hz / fSp else minLogMel + ln(hz / minLogHz) / logStep
    }

    private fun melToHzSlaney(mel: Double): Double {
        val fSp = 200.0 / 3.0
        val minLogHz = 1000.0
        val minLogMel = minLogHz / fSp
        val logStep = ln(6.4) / 27.0
        return if (mel < minLogMel) mel * fSp else minLogHz * kotlin.math.exp(logStep * (mel - minLogMel))
    }

    private fun buildSlaneyFilterbank(): Array<SparseFilter> {
        val melMin = hzToMelSlaney(F_MIN)
        val melMax = hzToMelSlaney(F_MAX)
        val melPts = DoubleArray(N_MELS + 2) { i ->
            melToHzSlaney(melMin + (melMax - melMin) * i / (N_MELS + 1))
        }
        val binHz = DoubleArray(NUM_BINS) { k -> k.toDouble() * SAMPLE_RATE / N_FFT }

        return Array(N_MELS) { m ->
            val left = melPts[m]
            val center = melPts[m + 1]
            val right = melPts[m + 2]
            val norm = (2.0 / max(1e-9, right - left)).toFloat()

            var first = -1
            var last = -1
            val raw = FloatArray(NUM_BINS)
            for (k in 0 until NUM_BINS) {
                val f = binHz[k]
                val w = when {
                    f <= left || f >= right -> 0.0
                    f <= center -> (f - left) / max(1e-9, center - left)
                    else -> (right - f) / max(1e-9, right - center)
                }
                if (w > 0.0) {
                    raw[k] = (w.toFloat() * norm)
                    if (first < 0) first = k
                    last = k
                }
            }
            if (first < 0) SparseFilter(0, FloatArray(0))
            else SparseFilter(first, raw.copyOfRange(first, last + 1))
        }
    }

    /**
     * Windowed-sinc anti-aliased resampler from [inputRate] Hz mono float PCM to 22,050 Hz.
     */
    fun resampleTo22050(samples: FloatArray, inputRate: Int): FloatArray {
        if (samples.isEmpty() || inputRate <= 0) return FloatArray(0)
        if (inputRate == SAMPLE_RATE) return samples

        val ratio = inputRate.toDouble() / SAMPLE_RATE.toDouble()
        val outLen = max(1, (samples.size / ratio).toInt())
        val out = FloatArray(outLen)
        val halfTaps = 8
        val cutoff = min(1.0, SAMPLE_RATE.toDouble() / inputRate.toDouble())
        val lastIdx = samples.size - 1

        for (n in 0 until outLen) {
            val center = n * ratio
            val centerInt = center.toInt()
            val start = max(0, centerInt - halfTaps)
            val end = min(lastIdx, centerInt + halfTaps)
            var sum = 0.0
            var wSum = 0.0
            for (k in start..end) {
                val x = (k - center) * cutoff
                val sinc = if (abs(x) < 1e-6) 1.0 else sin(PI * x) / (PI * x)
                val winArg = (k - center + halfTaps) / (2.0 * halfTaps)
                val window = if (winArg in 0.0..1.0) 0.54 - 0.46 * cos(2.0 * PI * winArg) else 0.0
                val w = sinc * window
                sum += samples[k] * w
                wSum += w
            }
            out[n] = if (wSum > 1e-9) (sum / wSum).toFloat() else 0f
        }
        return out
    }

    private fun reflectIndex(idx: Int, size: Int): Int {
        if (size <= 1) return 0
        var i = idx
        while (i < 0 || i >= size) {
            i = if (i < 0) -i else 2 * (size - 1) - i
        }
        return i
    }

    /**
     * Computes flattened `[frames, 128]` log-mel spectrogram for 22,050 Hz mono PCM.
     */
    fun compute(samples22k: FloatArray): Spectrogram? {
        if (samples22k.size < N_FFT) return null
        val paddedLen = samples22k.size + 2 * HALF_FFT
        val frames = 1 + (paddedLen - N_FFT) / HOP
        if (frames <= 0) return null

        val out = FloatArray(frames * N_MELS)
        val re = DoubleArray(N_FFT)
        val im = DoubleArray(N_FFT)
        val mag = FloatArray(NUM_BINS)
        val win = hannWindow
        val filters = melFilters
        val sampleCount = samples22k.size

        for (f in 0 until frames) {
            val frameStart = f * HOP - HALF_FFT
            for (n in 0 until N_FFT) {
                val sIdx = reflectIndex(frameStart + n, sampleCount)
                re[n] = (samples22k[sIdx] * win[n]).toDouble()
                im[n] = 0.0
            }
            fftInPlace(re, im)
            for (k in 0 until NUM_BINS) {
                val rv = re[k]
                val iv = im[k]
                mag[k] = sqrt(rv * rv + iv * iv).toFloat()
            }
            val rowOffset = f * N_MELS
            for (m in 0 until N_MELS) {
                val flt = filters[m]
                var acc = 0f
                val w = flt.weights
                val base = flt.startBin
                for (j in w.indices) {
                    acc += mag[base + j] * w[j]
                }
                out[rowOffset + m] = ln(1f + 1000f * max(0f, acc))
            }
        }
        return Spectrogram(values = out, frames = frames, mels = N_MELS)
    }

    private fun fftInPlace(re: DoubleArray, im: DoubleArray) {
        val rev = bitRev
        for (i in 0 until N_FFT) {
            val j = rev[i]
            if (j > i) {
                val tr = re[i]; re[i] = re[j]; re[j] = tr
                val ti = im[i]; im[i] = im[j]; im[j] = ti
            }
        }
        var size = 2
        while (size <= N_FFT) {
            val half = size shr 1
            val step = N_FFT / size
            var i = 0
            while (i < N_FFT) {
                var k = 0
                for (j in 0 until half) {
                    val wr = twiddleCos[k]
                    val wi = twiddleSin[k]
                    val idx1 = i + j
                    val idx2 = idx1 + half
                    val tr = wr * re[idx2] - wi * im[idx2]
                    val ti = wr * im[idx2] + wi * re[idx2]
                    re[idx2] = re[idx1] - tr
                    im[idx2] = im[idx1] - ti
                    re[idx1] += tr
                    im[idx1] += ti
                    k += step
                }
                i += size
            }
            size = size shl 1
        }
    }
}
