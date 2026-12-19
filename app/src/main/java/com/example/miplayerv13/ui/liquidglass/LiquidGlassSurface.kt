package com.example.miplayerv13.ui.liquidglass

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.miplayerv13.ui.liquidglass.backdrop.Backdrop
import com.example.miplayerv13.ui.liquidglass.backdrop.backdrops.LayerBackdrop
import com.example.miplayerv13.ui.theme.IzemTheme
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.tanh

/**
 * Adaptive Liquid Glass modifier that resolves Warm Ivory frosted glass vs Dark Studio obsidian glass
 * automatically from LocalIzemColors.
 */
@Composable
fun Modifier.adaptiveLiquidGlass(
    cornerRadius: Dp = 22.dp,
    topAlpha: Float = 0.22f,
    bottomAlpha: Float = 0.08f,
    borderAlpha: Float = 0.40f,
    tintColor: Color = IzemTheme.colors.accent,
    glassDensity: Float = 1.0f,
    interactiveHighlight: InteractiveHighlight? = null,
    enableElasticPhysics: Boolean = true,
    maxDragDp: Float = 6f,
    backdrop: Backdrop? = null,
    exportedBackdrop: LayerBackdrop? = null
): Modifier {
    val isLight = !IzemTheme.colors.isDark
    val config = LocalIzemGlassConfig.current
    val shape = remember(cornerRadius) { ContinuousSquircle(cornerRadius) }
    if (backdrop != null) {
        val activeHighlight = if (enableElasticPhysics && !config.reduceMotion) interactiveHighlight else null
        val elasticLayerBlock = remember(activeHighlight, maxDragDp) {
            if (activeHighlight == null) {
                null
            } else {
                val block: androidx.compose.ui.graphics.GraphicsLayerScope.() -> Unit = {
                    applyLiquidElasticTransform(
                        highlight = activeHighlight,
                        elasticity = 0.85f,
                        maxDragDp = maxDragDp
                    )
                }
                block
            }
        }
        val base = this.izemRealBackdropGlass(
            backdrop = backdrop,
            shape = shape,
            tintColor = tintColor,
            isLightTheme = isLight,
            exportedBackdrop = exportedBackdrop,
            surfaceAlpha = ((topAlpha + bottomAlpha) * 1.15f).coerceIn(0.24f, 0.72f),
            edgeBorderAlpha = borderAlpha,
            layerBlock = elasticLayerBlock
        )
        return if (interactiveHighlight != null) {
            base
                .then(interactiveHighlight.modifier)
                .then(interactiveHighlight.gestureModifier)
        } else {
            base
        }
    }
    return this.realLiquidGlass(
        cornerRadius = cornerRadius,
        topAlpha = topAlpha,
        bottomAlpha = bottomAlpha,
        borderAlpha = borderAlpha,
        tintColor = tintColor,
        glassDensity = glassDensity * config.opacityMultiplier,
        interactiveHighlight = interactiveHighlight,
        enableElasticPhysics = enableElasticPhysics && !config.reduceMotion,
        maxDragDp = maxDragDp,
        isLightTheme = isLight
    )
}

/**
 * Optical Liquid Glass surface with multi-layer refraction:
 * 1. Frosted base (pearlescent warm ivory or deep smoked obsidian)
 * 2. Chromatic accent refraction sweep
 * 3. Decentered caustic light lens
 * 4. 4-stop Fresnel specular bevel
 * Paired with non-linear tanh viscoelastic touch physics when interactiveHighlight is supplied.
 */
fun Modifier.realLiquidGlass(
    cornerRadius: Dp = 22.dp,
    topAlpha: Float = 0.22f,
    bottomAlpha: Float = 0.08f,
    borderAlpha: Float = 0.40f,
    tintColor: Color = Color.White,
    glassDensity: Float = 1.0f,
    interactiveHighlight: InteractiveHighlight? = null,
    enableElasticPhysics: Boolean = true,
    maxDragDp: Float = 6f,
    isLightTheme: Boolean = false
): Modifier {
    val shape = ContinuousSquircle(cornerRadius)

    val visualModifier = this
        .clip(shape)
        .drawWithCache {
            val radiusPx = cornerRadius.toPx()
            val corner = CornerRadius(radiusPx, radiusPx)
            val strokeWidthPx = 1.0.dp.toPx()

            val effTop = (topAlpha * glassDensity).coerceIn(0.04f, 0.95f)
            val effBottom = (bottomAlpha * glassDensity).coerceIn(0.02f, 0.85f)
            val effBorder = (borderAlpha * glassDensity).coerceIn(0.08f, 0.92f)

            val baseSurfaceBrush = if (isLightTheme) {
                Brush.verticalGradient(
                    colors = listOf(
                        Color(0xFFFFFCF6).copy(alpha = (0.86f * glassDensity).coerceIn(0.65f, 0.96f)),
                        Color(0xFFF0E6D4).copy(alpha = (0.78f * glassDensity).coerceIn(0.55f, 0.92f))
                    )
                )
            } else {
                Brush.verticalGradient(
                    colors = listOf(
                        Color(0xFF1A1F2B).copy(alpha = (0.78f * glassDensity).coerceIn(0.45f, 0.94f)),
                        Color(0xFF0E1118).copy(alpha = (0.90f * glassDensity).coerceIn(0.55f, 0.98f))
                    )
                )
            }

            val tintRefractionBrush = Brush.linearGradient(
                colors = if (isLightTheme) {
                    listOf(
                        tintColor.copy(alpha = (effTop * 0.34f).coerceIn(0.03f, 0.16f)),
                        Color.Transparent,
                        Color(0xFFD4B895).copy(alpha = (effBottom * 0.55f).coerceIn(0.04f, 0.22f))
                    )
                } else {
                    listOf(
                        tintColor.copy(alpha = effTop * 0.65f),
                        Color.Transparent,
                        tintColor.copy(alpha = effBottom * 0.40f)
                    )
                },
                start = Offset(0f, 0f),
                end = Offset(size.width, size.height)
            )

            val specularCausticLens = Brush.radialGradient(
                colors = listOf(
                    Color.White.copy(alpha = if (isLightTheme) 0.55f else (effTop * 0.50f).coerceIn(0.04f, 0.32f)),
                    tintColor.copy(alpha = (effTop * 0.18f).coerceIn(0.02f, 0.14f)),
                    Color.Transparent
                ),
                center = Offset(size.width * 0.20f, 0f),
                radius = max(size.width, size.height) * 0.85f
            )

            val fresnelSpecularRim = if (isLightTheme) {
                Brush.linearGradient(
                    colors = listOf(
                        Color.White.copy(alpha = 0.95f),
                        Color(0xFFC5A882).copy(alpha = (effBorder * 0.65f).coerceIn(0.18f, 0.55f)),
                        Color.White.copy(alpha = 0.35f),
                        Color(0xFF9E7C52).copy(alpha = 0.22f)
                    ),
                    start = Offset(0f, 0f),
                    end = Offset(size.width, size.height)
                )
            } else {
                Brush.linearGradient(
                    colors = listOf(
                        Color.White.copy(alpha = (effBorder * 1.15f).coerceIn(0.12f, 0.90f)),
                        tintColor.copy(alpha = effBorder * 0.65f),
                        Color.White.copy(alpha = 0.06f),
                        tintColor.copy(alpha = effBorder * 0.35f)
                    ),
                    start = Offset(0f, 0f),
                    end = Offset(size.width, size.height)
                )
            }

            onDrawBehind {
                drawRoundRect(brush = baseSurfaceBrush, cornerRadius = corner)
                drawRoundRect(brush = tintRefractionBrush, cornerRadius = corner)
                drawRoundRect(brush = specularCausticLens, cornerRadius = corner)
                drawRoundRect(
                    brush = fresnelSpecularRim,
                    cornerRadius = corner,
                    style = Stroke(width = strokeWidthPx)
                )
            }
        }

    return if (interactiveHighlight != null) {
        val interactiveMod = visualModifier
            .then(interactiveHighlight.modifier)
            .then(interactiveHighlight.gestureModifier)

        if (enableElasticPhysics) {
            interactiveMod.graphicsLayer {
                val width = size.width
                val height = size.height
                if (width <= 0f || height <= 0f) return@graphicsLayer

                val progress = interactiveHighlight.pressProgress
                val scale = 1f + (maxDragDp.dp.toPx() / height) * progress

                val maxOffset = size.minDimension * 0.35f
                val initialDerivative = 0.08f
                val offset = interactiveHighlight.offset

                translationX = maxOffset * tanh(initialDerivative * offset.x / maxOffset.coerceAtLeast(1f))
                translationY = maxOffset * tanh(initialDerivative * offset.y / maxOffset.coerceAtLeast(1f))

                val maxDragScale = (maxDragDp.dp.toPx()) / height
                val offsetAngle = atan2(offset.y, offset.x)

                val stretchX = maxDragScale * abs(cos(offsetAngle) * offset.x / size.maxDimension.coerceAtLeast(1f)) * (width / height).coerceAtMost(1f)
                val stretchY = maxDragScale * abs(sin(offsetAngle) * offset.y / size.maxDimension.coerceAtLeast(1f)) * (height / width).coerceAtMost(1f)

                scaleX = (scale + stretchX).coerceIn(0.85f, 1.25f)
                scaleY = (scale + stretchY).coerceIn(0.85f, 1.25f)
            }
        } else {
            interactiveMod
        }
    } else {
        visualModifier
    }
}

@Composable
fun RealLiquidGlassBox(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 22.dp,
    topAlpha: Float = 0.22f,
    bottomAlpha: Float = 0.08f,
    borderAlpha: Float = 0.40f,
    tintColor: Color = IzemTheme.colors.accent,
    glassDensity: Float = 1.0f,
    enablePhysics: Boolean = true,
    onClick: (() -> Unit)? = null,
    content: @Composable () -> Unit
) {
    val highlight = rememberInteractiveHighlight()
    val isLight = !IzemTheme.colors.isDark

    val clickModifier = if (onClick != null) {
        Modifier.clickable(
            interactionSource = remember { MutableInteractionSource() },
            indication = null,
            onClick = onClick
        )
    } else {
        Modifier
    }

    Box(
        modifier = modifier
            .realLiquidGlass(
                cornerRadius = cornerRadius,
                topAlpha = topAlpha,
                bottomAlpha = bottomAlpha,
                borderAlpha = borderAlpha,
                tintColor = tintColor,
                glassDensity = glassDensity,
                interactiveHighlight = if (enablePhysics) highlight else null,
                enableElasticPhysics = enablePhysics,
                isLightTheme = isLight
            )
            .then(clickModifier),
        contentAlignment = Alignment.Center
    ) {
        content()
    }
}
