package com.example.miplayerv13.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import androidx.compose.runtime.Immutable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.tanh

@Immutable
data class CozyLightingConfig(
    val warmLampEnabled: Boolean = false,
    val lampIntensity: Float = 0.85f,
    val rainEnabled: Boolean = false,
    val rainVolume: Float = 0.35f,
    val vinylCrackleEnabled: Boolean = false,
    val vinylCrackleVolume: Float = 0.25f
)

/**
 * Modulación orgánica multi-armónica de llama de vela para la vela roja analógica.
 * Oscila suavemente dentro de `[0.84f .. 1.14f]`.
 */
fun computeCandleFlickerFactor(timeSec: Float): Float {
    val t = if (timeSec.isFinite()) timeSec else 0f
    val mod = 0.99f +
        0.075f * sin(t * 3.1f) +
        0.045f * sin(t * 7.3f + 0.9f) +
        0.025f * sin(t * 13.7f + 2.1f)
    return mod.coerceIn(0.84f, 1.14f)
}

/**
 * Atenuación combinada del modo Lámpara Cálida (`0f` si apagada) y del fade nocturno del Sleep Timer.
 */
fun computeWarmLampDimFactor(
    warmLampEnabled: Boolean,
    lampIntensity: Float,
    sleepFadeProgress: Float
): Float {
    if (!warmLampEnabled) return 0f
    val base = if (lampIntensity.isFinite()) lampIntensity.coerceIn(0.25f, 1f) else 0.85f
    val fade = if (sleepFadeProgress.isFinite()) sleepFadeProgress.coerceIn(0f, 1f) else 0f
    return (base * (1f - fade * 0.85f)).coerceIn(0f, 1f)
}

/**
 * Ángulo articulado del brazo fonocaptor respecto a su postura de reproducción en `turntable_foreground.png`:
 * - En pausa: levantado hacia el exterior (`-5.5°`)
 * - Reproduciendo: acompaña suavemente el avance de la pista desde el borde externo (`0.0°`) hacia el interior (`+4.5°`).
 */
fun computeTonearmAngleDeg(isPlaying: Boolean, trackProgress: Float): Float {
    if (!isPlaying) return -5.5f
    val p = if (trackProgress.isFinite()) trackProgress.coerceIn(0f, 1f) else 0f
    return (p * 4.5f).coerceIn(0f, 4.5f)
}

internal class CozySynthState(
    var seed: Long = 0x5DEECE66DL,
    var b0: Float = 0f,
    var b1: Float = 0f,
    var b2: Float = 0f,
    var b3: Float = 0f,
    var b4: Float = 0f,
    var b5: Float = 0f,
    var b6: Float = 0f,
    var rainLp: Float = 0f,
    var swellPhase: Float = 0f,
    var crackleEnv: Float = 0f,
    var dropEnv: Float = 0f,
    var dropFreqPhase: Float = 0f,
    var rumblePhase: Float = 0f
)

/**
 * Sintetizador procedimental PCM-16 a 22.05 kHz de bajo consumo:
 * - Lluvia en la ventana: ruido rosa Paul Kellet filtrado paso-bajo cálido (~1.4 kHz) + suave vaivén + gotas sutiles.
 * - Vinilo analógico: calor sub-armónico de surco + micro-chisporroteo espaciado sin clics molestos.
 */
internal fun synthesizeCozyFramePcm16(
    out: ShortArray,
    rainGain: Float,
    crackleGain: Float,
    state: CozySynthState,
    sampleRateHz: Int = 22_050
) {
    val safeRain = if (rainGain.isFinite()) rainGain.coerceIn(0f, 1f) else 0f
    val safeCrackle = if (crackleGain.isFinite()) crackleGain.coerceIn(0f, 1f) else 0f
    if (safeRain <= 0.0005f && safeCrackle <= 0.0005f) {
        out.fill(0)
        return
    }

    val sr = sampleRateHz.coerceAtLeast(8_000).toFloat()
    val twoPiOverSr = (2.0 * PI / sr.toDouble()).toFloat()
    val rainCutoffAlpha = 0.24f // corte cálido ~1.1 kHz @ 22.05 kHz
    var s = state.seed

    for (i in out.indices) {
        s = (s * 6364136223846793005L + 1442695040888963407L)
        val whiteA = ((((s ushr 40) and 0xFFFFFFL).toFloat() / 8388608f) - 1f)
        s = (s * 6364136223846793005L + 1442695040888963407L)
        val rndUnit = (((s ushr 40) and 0xFFFFFFL).toFloat() / 16777216f)

        // Filtro Paul Kellet aproximado de ruido rosa (1/f)
        state.b0 = 0.99886f * state.b0 + whiteA * 0.0555179f
        state.b1 = 0.99332f * state.b1 + whiteA * 0.0750759f
        state.b2 = 0.96900f * state.b2 + whiteA * 0.1538520f
        state.b3 = 0.86650f * state.b3 + whiteA * 0.3104856f
        state.b4 = 0.55000f * state.b4 + whiteA * 0.5329522f
        state.b5 = -0.7616f * state.b5 - whiteA * 0.0168980f
        val pink = (state.b0 + state.b1 + state.b2 + state.b3 + state.b4 + state.b5 + state.b6 + whiteA * 0.5362f) * 0.11f
        state.b6 = whiteA * 0.115926f

        var mix = 0f
        if (safeRain > 0.0005f) {
            state.rainLp += (pink - state.rainLp) * rainCutoffAlpha
            state.swellPhase = (state.swellPhase + 0.17f * twoPiOverSr) % (2f * PI.toFloat())
            val swell = 0.84f + 0.16f * sin(state.swellPhase)

            // Gota ocasional resonando suavemente en el cristal (~3 gotas/seg promedio)
            if (rndUnit < 0.00014f && state.dropEnv < 0.05f) {
                state.dropEnv = 0.30f + 0.25f * (rndUnit * 7000f).coerceIn(0f, 1f)
            }
            state.dropFreqPhase = (state.dropFreqPhase + 720f * twoPiOverSr) % (2f * PI.toFloat())
            val dropSig = state.dropEnv * sin(state.dropFreqPhase)
            state.dropEnv *= 0.994f

            mix += (state.rainLp * 0.28f * swell + dropSig * 0.045f) * safeRain
        }

        if (safeCrackle > 0.0005f) {
            // Rumor mecánico ultra-suave del motor a 33 1/3 RPM (fundamental suave 55 Hz)
            state.rumblePhase = (state.rumblePhase + 55f * twoPiOverSr) % (2f * PI.toFloat())
            val motorWarmth = sin(state.rumblePhase) * 0.012f

            // Micro-chisporroteos analógicos espaciados de surco cálido
            if (rndUnit > 0.99962f) {
                val burstAmp = 0.18f + 0.35f * ((rndUnit - 0.99962f) / 0.00038f).coerceIn(0f, 1f)
                state.crackleEnv = if ((s and 1L) == 0L) burstAmp else -burstAmp * 0.8f
            }
            val crackleSig = state.crackleEnv
            state.crackleEnv *= 0.91f

            mix += (pink * 0.032f + motorWarmth + crackleSig * 0.18f) * safeCrackle
        }

        val limited = tanh(mix.toDouble()).toFloat().coerceIn(-0.98f, 0.98f)
        out[i] = (limited * 32767f).toInt().coerceIn(-32767, 32767).toShort()
    }
    state.seed = s
}

/**
 * Motor autónomo de ambiente nocturno ("Lluvia en ventana + Vinilo cálido").
 * Solo instancia y ejecuta un AudioTrack mono de bajo consumo (22.05 kHz) mientras el usuario
 * tiene la reproducción activa y alguno de los ambientes habilitado.
 */
class IzemCozyAmbienceEngine {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var synthJob: Job? = null

    @Volatile
    private var playbackActive = false

    @Volatile
    private var rainEnabled = false

    @Volatile
    private var rainVolume = 0.35f

    @Volatile
    private var crackleEnabled = false

    @Volatile
    private var crackleVolume = 0.25f

    @Volatile
    private var sleepFadeGain = 1.0f

    fun configure(
        rainEnabled: Boolean,
        rainVolume: Float,
        crackleEnabled: Boolean,
        crackleVolume: Float
    ) {
        this.rainEnabled = rainEnabled
        this.rainVolume = rainVolume.coerceIn(0f, 1f)
        this.crackleEnabled = crackleEnabled
        this.crackleVolume = crackleVolume.coerceIn(0f, 1f)
        syncEngineLifecycle()
    }

    fun setPlaybackActive(active: Boolean) {
        if (playbackActive != active) {
            playbackActive = active
            syncEngineLifecycle()
        }
    }

    fun setSleepFadeGain(gain: Float) {
        sleepFadeGain = gain.coerceIn(0f, 1f)
    }

    private fun shouldRunAudio(): Boolean {
        if (!playbackActive) return false
        val hasRain = rainEnabled && rainVolume > 0.01f
        val hasCrackle = crackleEnabled && crackleVolume > 0.01f
        return hasRain || hasCrackle
    }

    @Synchronized
    private fun syncEngineLifecycle() {
        val wantRun = shouldRunAudio()
        if (!wantRun) {
            synthJob?.cancel()
            synthJob = null
            return
        }
        if (synthJob?.isActive == true) return

        synthJob = scope.launch {
            val sr = 22_050
            val minBufBytes = AudioTrack.getMinBufferSize(
                sr,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(2048)
            val frameShorts = (minBufBytes / 2).coerceIn(1024, 4096)
            val buffer = ShortArray(frameShorts)
            val state = CozySynthState()

            var track: AudioTrack? = null
            try {
                track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                            .build()
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .setSampleRate(sr)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build()
                    )
                    .setBufferSizeInBytes(frameShorts * 2 * 2)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build()
                track.play()

                while (isActive && shouldRunAudio()) {
                    val fade = sleepFadeGain
                    val effRain = if (rainEnabled) rainVolume * fade else 0f
                    val effCrackle = if (crackleEnabled) crackleVolume * fade else 0f
                    synthesizeCozyFramePcm16(
                        out = buffer,
                        rainGain = effRain,
                        crackleGain = effCrackle,
                        state = state,
                        sampleRateHz = sr
                    )
                    track.write(buffer, 0, buffer.size)
                }
            } catch (_: Throwable) {
            } finally {
                runCatching { track?.pause() }
                runCatching { track?.flush() }
                runCatching { track?.release() }
            }
        }
    }

    fun release() {
        playbackActive = false
        synthJob?.cancel()
        synthJob = null
        scope.cancel()
    }
}
