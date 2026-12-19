package com.example.miplayerv13.components

import android.media.audiofx.Visualizer
import android.os.Handler
import android.os.Looper
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Visualizador FFT de hardware estrictamente real conectado al audioSessionId del reproductor.
 * Desactivado por defecto según política de batería e integridad de Izem: nunca sintetiza
 * barras aleatorias ni ondas simuladas si Android o el permiso RECORD_AUDIO impiden leer FFT.
 */
@Composable
fun IzemFftVisualizer(
    audioSessionId: Int,
    isPlaying: Boolean,
    enabled: Boolean = false,
    modifier: Modifier = Modifier,
    barCount: Int = 32,
    accentColor: Color = Color(0xFFD9872E),
    unavailableTextColor: Color = Color(0xFF9CA3AF),
    barWidth: Dp = 4.dp,
    barSpacing: Dp = 3.dp,
    maxBarHeight: Dp = 56.dp
) {
    if (!enabled) return

    val magnitudes = remember(barCount) { mutableStateListOf<Float>().apply { repeat(barCount) { add(0f) } } }
    var isHardwareVisualizerActive by remember { mutableStateOf(false) }
    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    DisposableEffect(audioSessionId, isPlaying, enabled) {
        var visualizer: Visualizer? = null
        isHardwareVisualizerActive = false

        if (enabled && audioSessionId > 0 && isPlaying) {
            var created: Visualizer? = null
            try {
                created = Visualizer(audioSessionId)
                created.captureSize = Visualizer.getCaptureSizeRange()[0].coerceAtLeast(64)
                created.setDataCaptureListener(
                    object : Visualizer.OnDataCaptureListener {
                        override fun onWaveFormDataCapture(
                            v: Visualizer?,
                            waveform: ByteArray?,
                            samplingRate: Int
                        ) {}

                        override fun onFftDataCapture(
                            v: Visualizer?,
                            fft: ByteArray?,
                            samplingRate: Int
                        ) {
                            if (fft == null || fft.isEmpty()) return
                            val n = fft.size / 2
                            val step = (n / barCount).coerceAtLeast(1)
                            val nextBars = FloatArray(barCount)
                            var anyEnergy = false
                            for (i in 0 until barCount) {
                                val index = (i * step * 2).coerceIn(0, fft.size - 2)
                                val real = fft[index].toFloat()
                                val imag = fft[index + 1].toFloat()
                                val mag = (hypot(real.toDouble(), imag.toDouble()) / 128f).toFloat()
                                    .coerceIn(0.02f, 1f)
                                if (mag > 0.03f) anyEnergy = true
                                nextBars[i] = mag
                            }
                            mainHandler.post {
                                for (i in 0 until barCount) {
                                    val current = magnitudes.getOrElse(i) { 0.02f }
                                    magnitudes[i] = (current * 0.4f + nextBars[i] * 0.6f).coerceIn(0.02f, 1f)
                                }
                                if (anyEnergy || isPlaying) {
                                    isHardwareVisualizerActive = true
                                }
                            }
                        }
                    },
                    Visualizer.getMaxCaptureRate() / 2,
                    false,
                    true
                )
                created.enabled = true
                visualizer = created
            } catch (_: Exception) {
                runCatching { created?.enabled = false }
                runCatching { created?.release() }
                isHardwareVisualizerActive = false
                visualizer = null
            }
        }

        onDispose {
            mainHandler.removeCallbacksAndMessages(null)
            try {
                visualizer?.enabled = false
                visualizer?.release()
            } catch (_: Exception) {}
            isHardwareVisualizerActive = false
        }
    }

    if (!isPlaying) return

    if (!isHardwareVisualizerActive) {
        Box(
            modifier = modifier
                .fillMaxWidth()
                .height(28.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "FFT hardware no disponible en esta sesión o sin permiso RECORD_AUDIO",
                color = unavailableTextColor,
                fontSize = 11.sp,
                fontFamily = FontFamily.SansSerif
            )
        }
        return
    }

    Canvas(modifier = modifier.height(maxBarHeight)) {
        val totalWidth = barCount * (barWidth.toPx() + barSpacing.toPx()) - barSpacing.toPx()
        val startX = (size.width - totalWidth) / 2f
        val maxHeightPx = size.height

        for (i in 0 until barCount) {
            val mag = magnitudes.getOrElse(i) { 0.02f }
            val currentBarHeight = (maxHeightPx * mag).coerceAtLeast(3.dp.toPx())
            val x = startX + i * (barWidth.toPx() + barSpacing.toPx())
            val y = maxHeightPx - currentBarHeight

            drawRoundRect(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        Color.White,
                        accentColor,
                        accentColor.copy(alpha = 0.35f)
                    ),
                    startY = y,
                    endY = maxHeightPx
                ),
                topLeft = Offset(x, y),
                size = Size(barWidth.toPx(), currentBarHeight),
                cornerRadius = CornerRadius(barWidth.toPx() / 2f, barWidth.toPx() / 2f)
            )
        }
    }
}

/**
 * Compact status indicator bars while playing cleanly (no fake FFT claim; purely playback state pulse).
 */
@Composable
fun IzemMiniWaveVisualizer(
    isPlaying: Boolean,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    if (!isPlaying) {
        Row(
            modifier = modifier.height(14.dp),
            horizontalArrangement = Arrangement.spacedBy(2.5.dp),
            verticalAlignment = Alignment.Bottom
        ) {
            repeat(3) {
                Box(
                    modifier = Modifier
                        .width(3.dp)
                        .height(4.dp)
                        .clip(RoundedCornerShape(1.5.dp))
                        .background(accentColor.copy(alpha = 0.55f))
                )
            }
        }
        return
    }

    val infiniteTransition = rememberInfiniteTransition(label = "MiniWaveTransition")
    val wavePhaseState = infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 6.2831855f,
        animationSpec = infiniteRepeatable(
            animation = tween(1100, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "MiniWavePhase"
    )

    // Renderizado exclusivamente en fase draw (0 recomposiciones / 0 pases layout a 60 FPS)
    Canvas(
        modifier = modifier
            .width(19.5.dp)
            .height(18.dp)
    ) {
        val barW = 3.dp.toPx()
        val gap = 2.5.dp.toPx()
        val phase = wavePhaseState.value
        val cr = CornerRadius(barW / 2f, barW / 2f)
        for (i in 0 until 4) {
            val scale = ((sin((phase + i * 1.2f).toDouble()).toFloat() + 1f) * 0.5f).coerceIn(0.25f, 1f)
            val barH = (16.dp.toPx() * scale).coerceAtLeast(3.dp.toPx())
            drawRoundRect(
                color = accentColor,
                topLeft = Offset(i * (barW + gap), size.height - barH),
                size = Size(barW, barH),
                cornerRadius = cr
            )
        }
    }
}
