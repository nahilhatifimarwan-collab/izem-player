package com.example.miplayerv13.components

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil.compose.rememberAsyncImagePainter

@Composable
fun VinylDisk(
    albumArtUrl: String?,
    isPlaying: Boolean,
    scaleFactor: Float = 1.0f,
    modifier: Modifier = Modifier
) {
    val infiniteTransition = rememberInfiniteTransition(label = "VinylRotation")
    val rotationAngle by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 9000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "Angle"
    )

    val tonearmAngle by animateFloatAsState(
        targetValue = if (isPlaying) 24f else 2f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioLowBouncy,
            stiffness = Spring.StiffnessLow
        ),
        label = "TonearmSpring"
    )

    val animatedScale by animateFloatAsState(
        targetValue = scaleFactor.coerceIn(0.75f, 1.22f),
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessLow
        ),
        label = "VinylScale"
    )

    val currentRotation = if (isPlaying) rotationAngle else 0f
    val containerSize = (310f * animatedScale).dp
    val diskSize = (284f * animatedScale).dp
    val coverSize = (114f * animatedScale).dp
    val holeSize = (22f * animatedScale).dp

    Box(
        modifier = modifier.size(containerSize),
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size(diskSize)
                .shadow(32.dp, CircleShape, spotColor = Color.Black)
                .graphicsLayer { rotationZ = currentRotation }
                .clip(CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val radius = size.minDimension / 2f
                val center = Offset(size.width / 2f, size.height / 2f)

                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color(0xFF1E1E22),
                            Color(0xFF0E0E11),
                            Color(0xFF050507)
                        ),
                        center = center,
                        radius = radius
                    ),
                    radius = radius,
                    center = center
                )

                drawCircle(
                    brush = Brush.sweepGradient(
                        0.0f to Color.Transparent,
                        0.12f to Color.White.copy(alpha = 0.12f),
                        0.25f to Color.Transparent,
                        0.50f to Color.Transparent,
                        0.62f to Color.White.copy(alpha = 0.12f),
                        0.75f to Color.Transparent,
                        1.0f to Color.Transparent,
                        center = center
                    ),
                    radius = radius,
                    center = center
                )

                val grooveCount = 22
                val innerLimit = radius * 0.44f
                val outerLimit = radius * 0.95f
                val step = (outerLimit - innerLimit) / grooveCount

                for (i in 0..grooveCount) {
                    val grooveRadius = innerLimit + (i * step)
                    val alpha = if (i % 3 == 0) 0.09f else 0.04f
                    drawCircle(
                        color = Color.White.copy(alpha = alpha),
                        radius = grooveRadius,
                        center = center,
                        style = Stroke(width = 1.dp.toPx())
                    )
                }

                drawCircle(
                    brush = Brush.linearGradient(
                        colors = listOf(
                            Color.White.copy(alpha = 0.35f),
                            Color.Transparent,
                            Color.White.copy(alpha = 0.12f)
                        )
                    ),
                    radius = radius - 1.dp.toPx(),
                    center = center,
                    style = Stroke(width = 1.5.dp.toPx())
                )

                drawCircle(
                    color = Color(0xFFD4AF37).copy(alpha = 0.45f),
                    radius = radius * 0.41f,
                    center = center,
                    style = Stroke(width = 1.5.dp.toPx())
                )
            }

            if (albumArtUrl != null) {
                Image(
                    painter = rememberAsyncImagePainter(albumArtUrl),
                    contentDescription = "Carátula de álbum",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(coverSize)
                        .clip(CircleShape)
                        .border(1.5.dp, Color.White.copy(alpha = 0.25f), CircleShape)
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(coverSize)
                        .clip(CircleShape)
                        .background(
                            Brush.radialGradient(
                                listOf(Color(0xFF3A3A44), Color(0xFF18181C))
                            )
                        )
                        .border(1.5.dp, Color.White.copy(alpha = 0.2f), CircleShape)
                )
            }

            Box(
                modifier = Modifier
                    .size(holeSize)
                    .clip(CircleShape)
                    .background(Color(0xFF09090C))
                    .border(2.dp, Color(0xFFB0B5BC).copy(alpha = 0.6f), CircleShape)
            )
        }

        Canvas(modifier = Modifier.fillMaxSize()) {
            val pivotX = size.width * 0.88f
            val pivotY = size.height * 0.14f
            val pivot = Offset(pivotX, pivotY)

            drawCircle(
                color = Color.Black.copy(alpha = 0.55f),
                radius = 24.dp.toPx() * animatedScale,
                center = pivot + Offset(0f, 4.dp.toPx())
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0xFF50545C), Color(0xFF23252A), Color(0xFF141518)),
                    center = pivot,
                    radius = 22.dp.toPx() * animatedScale
                ),
                radius = 22.dp.toPx() * animatedScale,
                center = pivot
            )
            drawCircle(
                color = Color.White.copy(alpha = 0.25f),
                radius = 22.dp.toPx() * animatedScale,
                center = pivot,
                style = Stroke(width = 1.dp.toPx())
            )

            rotate(degrees = tonearmAngle, pivot = pivot) {
                drawRoundRect(
                    brush = Brush.horizontalGradient(
                        listOf(Color(0xFF2C2E33), Color(0xFF70757F), Color(0xFF2C2E33))
                    ),
                    topLeft = Offset(pivotX - (9.dp.toPx() * animatedScale), pivotY - (28.dp.toPx() * animatedScale)),
                    size = Size(18.dp.toPx() * animatedScale, 20.dp.toPx() * animatedScale),
                    cornerRadius = CornerRadius(4.dp.toPx())
                )

                val armPath = Path().apply {
                    moveTo(pivotX, pivotY - (8.dp.toPx() * animatedScale))
                    lineTo(pivotX, pivotY + (18.dp.toPx() * animatedScale))
                    cubicTo(
                        pivotX, pivotY + (65.dp.toPx() * animatedScale),
                        pivotX - (18.dp.toPx() * animatedScale), pivotY + (105.dp.toPx() * animatedScale),
                        pivotX - (14.dp.toPx() * animatedScale), pivotY + (148.dp.toPx() * animatedScale)
                    )
                    lineTo(pivotX - (24.dp.toPx() * animatedScale), pivotY + (172.dp.toPx() * animatedScale))
                }

                drawPath(
                    path = armPath,
                    color = Color.Black.copy(alpha = 0.45f),
                    style = Stroke(width = 7.dp.toPx() * animatedScale, cap = StrokeCap.Round)
                )

                drawPath(
                    path = armPath,
                    brush = Brush.linearGradient(
                        colors = listOf(
                            Color(0xFFE5E7EB),
                            Color(0xFF9CA3AF),
                            Color(0xFFD1D5DB)
                        )
                    ),
                    style = Stroke(width = 4.5.dp.toPx() * animatedScale, cap = StrokeCap.Round)
                )

                val headX = pivotX - (24.dp.toPx() * animatedScale)
                val headY = pivotY + (172.dp.toPx() * animatedScale)
                drawCircle(
                    color = Color(0xFF18191C),
                    radius = 7.dp.toPx() * animatedScale,
                    center = Offset(headX, headY)
                )
                drawCircle(
                    color = if (isPlaying) Color(0xFF38BDF8) else Color.White.copy(alpha = 0.4f),
                    radius = 2.5.dp.toPx() * animatedScale,
                    center = Offset(headX, headY)
                )

                drawCircle(
                    brush = Brush.radialGradient(
                        listOf(Color(0xFFE5E7EB), Color(0xFF4B5563)),
                        center = pivot,
                        radius = 10.dp.toPx() * animatedScale
                    ),
                    radius = 10.dp.toPx() * animatedScale,
                    center = pivot
                )
            }
        }
    }
}