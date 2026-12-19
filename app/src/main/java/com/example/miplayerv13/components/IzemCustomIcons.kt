package com.example.miplayerv13.components

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp

@Composable
fun AmbientMeshBackground() {
    val infiniteTransition = rememberInfiniteTransition(label = "AmbientMesh")
    val shift1 by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(14000, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "Orb1"
    )
    val shift2 by infiniteTransition.animateFloat(
        initialValue = 1f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(
            animation = tween(18000, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "Orb2"
    )

    Canvas(modifier = Modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height

        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color(0xFF7C3AED).copy(alpha = 0.32f),
                    Color.Transparent
                ),
                center = Offset(w * (0.2f + 0.5f * shift1), h * (0.18f + 0.2f * shift2)),
                radius = w * 0.85f
            ),
            radius = w * 0.85f,
            center = Offset(w * (0.2f + 0.5f * shift1), h * (0.18f + 0.2f * shift2))
        )

        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color(0xFF0EA5E9).copy(alpha = 0.24f),
                    Color.Transparent
                ),
                center = Offset(w * (0.8f - 0.4f * shift1), h * (0.55f + 0.2f * shift1)),
                radius = w * 0.9f
            ),
            radius = w * 0.9f,
            center = Offset(w * (0.8f - 0.4f * shift1), h * (0.55f + 0.2f * shift1))
        )

        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(
                    Color(0xFFE11D48).copy(alpha = 0.22f),
                    Color.Transparent
                ),
                center = Offset(w * (0.35f + 0.3f * shift2), h * 0.82f),
                radius = w * 0.75f
            ),
            radius = w * 0.75f,
            center = Offset(w * (0.35f + 0.3f * shift2), h * 0.82f)
        )
    }
}

@Composable
fun LiquidPillSeekBar(
    progress: Float,
    onSeek: (Float) -> Unit,
    trackColor: Color = Color.White.copy(alpha = 0.24f),
    fillColor: Color = Color.White
) {
    LiquidPillSeekBarDeferred(
        progressProvider = { progress },
        onSeek = onSeek,
        trackColor = trackColor,
        fillColor = fillColor
    )
}

@Composable
fun LiquidPillSeekBarDeferred(
    progressProvider: () -> Float,
    onSeek: (Float) -> Unit,
    trackColor: Color = Color.White.copy(alpha = 0.24f),
    fillColor: Color = Color.White
) {
    val currentOnSeek by rememberUpdatedState(onSeek)
    val currentProgressProvider by rememberUpdatedState(progressProvider)
    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(progressProvider().coerceIn(0f, 1f)) }

    val barThickness by animateDpAsState(
        targetValue = if (isDragging) 11.dp else 7.dp,
        animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium),
        label = "SeekPillThickness"
    )

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .pointerInput(Unit) {
                detectTapGestures { offset ->
                    val fraction = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                    currentOnSeek(fraction)
                }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { startOffset ->
                        isDragging = true
                        dragFraction = (startOffset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                    },
                    onDragEnd = {
                        currentOnSeek(dragFraction)
                        isDragging = false
                    },
                    onDragCancel = {
                        isDragging = false
                    },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        dragFraction = (change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                    }
                )
            }
    ) {
        val displayProgress = if (isDragging) {
            dragFraction
        } else {
            currentProgressProvider().coerceIn(0f, 1f)
        }
        val barHeight = barThickness.toPx()
        val yOffset = (size.height - barHeight) / 2f
        val corner = CornerRadius(barHeight / 2f, barHeight / 2f)

        drawRoundRect(
            color = trackColor,
            topLeft = Offset(0f, yOffset),
            size = Size(size.width, barHeight),
            cornerRadius = corner
        )

        val activeWidth = (size.width * displayProgress).coerceAtLeast(barHeight)
        drawRoundRect(
            color = fillColor,
            topLeft = Offset(0f, yOffset),
            size = Size(activeWidth, barHeight),
            cornerRadius = corner
        )
    }
}

@Composable
fun AnimatedEqualizerBars(
    isPlaying: Boolean,
    modifier: Modifier = Modifier
) {
    if (!isPlaying) {
        Canvas(modifier = modifier.size(18.dp)) {
            val barW = 3.dp.toPx()
            val gap = ((size.width - barW * 4f) / 3f).coerceAtLeast(1f)
            val barH = size.height * 0.25f
            val cr = CornerRadius(2.dp.toPx(), 2.dp.toPx())
            val color = Color(0xFF38BDF8)
            for (i in 0 until 4) {
                drawRoundRect(
                    color = color,
                    topLeft = Offset(i * (barW + gap), size.height - barH),
                    size = Size(barW, barH),
                    cornerRadius = cr
                )
            }
        }
        return
    }

    val transition = rememberInfiniteTransition(label = "EQ")
    val bar1 = transition.animateFloat(
        initialValue = 0.25f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(420, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "b1"
    )
    val bar2 = transition.animateFloat(
        initialValue = 0.85f, targetValue = 0.2f,
        animationSpec = infiniteRepeatable(tween(560, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "b2"
    )
    val bar3 = transition.animateFloat(
        initialValue = 0.4f, targetValue = 0.95f,
        animationSpec = infiniteRepeatable(tween(380, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "b3"
    )
    val bar4 = transition.animateFloat(
        initialValue = 0.7f, targetValue = 0.3f,
        animationSpec = infiniteRepeatable(tween(490, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "b4"
    )

    Canvas(modifier = modifier.size(18.dp)) {
        val barW = 3.dp.toPx()
        val gap = ((size.width - barW * 4f) / 3f).coerceAtLeast(1f)
        val cr = CornerRadius(2.dp.toPx(), 2.dp.toPx())
        val color = Color(0xFF38BDF8)
        val fractions = floatArrayOf(bar1.value, bar2.value, bar3.value, bar4.value)
        for (i in 0 until 4) {
            val barH = (size.height * fractions[i]).coerceAtLeast(2.dp.toPx())
            drawRoundRect(
                color = color,
                topLeft = Offset(i * (barW + gap), size.height - barH),
                size = Size(barW, barH),
                cornerRadius = cr
            )
        }
    }
}

@Composable
fun WaveformMiniIcon() {
    Canvas(modifier = Modifier.size(13.dp)) {
        val w = size.width
        val h = size.height
        val bars = listOf(0.4f, 0.85f, 1.0f, 0.65f, 0.35f)
        val step = w / bars.size
        bars.forEachIndexed { index, ratio ->
            val x = index * step + step / 2f
            val barH = h * ratio
            drawLine(
                color = Color.White,
                start = Offset(x, (h - barH) / 2f),
                end = Offset(x, (h + barH) / 2f),
                strokeWidth = 1.6.dp.toPx(),
                cap = StrokeCap.Round
            )
        }
    }
}

@Composable
fun PlayPauseHeroIcon(isPlaying: Boolean, tint: Color = Color.White) {
    Canvas(modifier = Modifier.size(34.dp)) {
        val w = size.width
        val h = size.height
        if (isPlaying) {
            val barW = w * 0.27f
            val corner = CornerRadius(4.dp.toPx(), 4.dp.toPx())
            drawRoundRect(
                color = tint,
                topLeft = Offset(w * 0.14f, h * 0.08f),
                size = Size(barW, h * 0.84f),
                cornerRadius = corner
            )
            drawRoundRect(
                color = tint,
                topLeft = Offset(w * 0.59f, h * 0.08f),
                size = Size(barW, h * 0.84f),
                cornerRadius = corner
            )
        } else {
            val path = Path().apply {
                moveTo(w * 0.22f, h * 0.08f)
                lineTo(w * 0.88f, h * 0.50f)
                lineTo(w * 0.22f, h * 0.92f)
                close()
            }
            drawPath(path = path, color = tint)
        }
    }
}

@Composable
fun DoubleSkipIcon(isForward: Boolean, tint: Color = Color.White) {
    Canvas(modifier = Modifier.size(30.dp)) {
        val w = size.width
        val h = size.height

        fun drawTriangle(startX: Float, endX: Float) {
            val path = Path().apply {
                moveTo(startX, h * 0.18f)
                lineTo(endX, h * 0.50f)
                lineTo(startX, h * 0.82f)
                close()
            }
            drawPath(path = path, color = tint)
        }

        if (isForward) {
            drawTriangle(w * 0.08f, w * 0.52f)
            drawTriangle(w * 0.50f, w * 0.94f)
        } else {
            drawTriangle(w * 0.92f, w * 0.48f)
            drawTriangle(w * 0.50f, w * 0.06f)
        }
    }
}

@Composable
fun QueueCustomIcon(tint: Color = Color.White) {
    Canvas(modifier = Modifier.size(18.dp)) {
        val w = size.width
        val h = size.height
        val stroke = 2.dp.toPx()
        drawLine(tint, Offset(0f, h * 0.22f), Offset(w, h * 0.22f), stroke, StrokeCap.Round)
        drawLine(tint, Offset(0f, h * 0.52f), Offset(w * 0.72f, h * 0.52f), stroke, StrokeCap.Round)
        drawLine(tint, Offset(0f, h * 0.82f), Offset(w * 0.55f, h * 0.82f), stroke, StrokeCap.Round)
    }
}

@Composable
fun LyricsBadgeIcon(tint: Color = Color.White) {
    Canvas(modifier = Modifier.size(18.dp)) {
        val w = size.width
        val h = size.height
        drawRoundRect(
            color = tint,
            topLeft = Offset(0f, h * 0.1f),
            size = Size(w, h * 0.72f),
            cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx()),
            style = Stroke(width = 1.7.dp.toPx())
        )
        drawCircle(tint, radius = 1.6.dp.toPx(), center = Offset(w * 0.35f, h * 0.46f))
        drawCircle(tint, radius = 1.6.dp.toPx(), center = Offset(w * 0.65f, h * 0.46f))
    }
}

@Composable
fun CrescentMoonIcon(active: Boolean, tintColor: Color = Color.White) {
    Canvas(modifier = Modifier.size(18.dp)) {
        val tint = if (active) Color(0xFFD9872E) else tintColor
        val w = size.width
        val h = size.height
        val path = Path().apply {
            addArc(
                oval = androidx.compose.ui.geometry.Rect(w * 0.12f, h * 0.12f, w * 0.88f, h * 0.88f),
                startAngleDegrees = 40f,
                sweepAngleDegrees = 255f
            )
        }
        drawPath(
            path = path,
            color = tint,
            style = Stroke(width = 1.8.dp.toPx(), cap = StrokeCap.Round)
        )
    }
}

@Composable
fun SpeakerBoxIcon(tint: Color = Color.White) {
    Canvas(modifier = Modifier.size(16.dp)) {
        val w = size.width
        val h = size.height
        drawRoundRect(
            color = tint,
            topLeft = Offset(w * 0.15f, 0f),
            size = Size(w * 0.70f, h),
            cornerRadius = CornerRadius(2.5.dp.toPx(), 2.5.dp.toPx()),
            style = Stroke(width = 1.6.dp.toPx())
        )
        drawCircle(
            color = tint,
            radius = w * 0.10f,
            center = Offset(w * 0.5f, h * 0.30f)
        )
        drawCircle(
            color = tint,
            radius = w * 0.16f,
            center = Offset(w * 0.5f, h * 0.68f)
        )
    }
}