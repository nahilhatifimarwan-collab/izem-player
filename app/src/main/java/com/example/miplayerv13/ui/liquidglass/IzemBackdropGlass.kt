package com.example.miplayerv13.ui.liquidglass

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.miplayerv13.ui.liquidglass.backdrop.Backdrop
import com.example.miplayerv13.ui.liquidglass.backdrop.backdrops.LayerBackdrop
import com.example.miplayerv13.ui.liquidglass.backdrop.drawBackdrop
import com.example.miplayerv13.ui.liquidglass.backdrop.effects.blur
import com.example.miplayerv13.ui.liquidglass.backdrop.effects.colorControls
import com.example.miplayerv13.ui.liquidglass.backdrop.effects.lens
import com.example.miplayerv13.ui.liquidglass.backdrop.highlight.Highlight
import com.example.miplayerv13.ui.liquidglass.backdrop.highlight.HighlightElement
import com.example.miplayerv13.ui.liquidglass.backdrop.internal.ShapeProvider
import com.example.miplayerv13.ui.liquidglass.backdrop.isRenderEffectSupported
import com.example.miplayerv13.ui.liquidglass.backdrop.isRuntimeShaderSupported
import com.example.miplayerv13.ui.liquidglass.backdrop.shadow.Shadow

enum class IzemPerformanceProfile(
    val label: String,
    val summary: String
) {
    AUTO("Automático", "Detecta API Android, shaders AGSL y RAM disponible"),
    ECO("Ligero (Eco)", "Cristal translúcido sin captura backdrop ni blur GPU"),
    BALANCED("Equilibrado", "Backdrop RenderEffect al 25% y blur moderado"),
    STUDIO("Estudio Completo", "Refracción óptica AGSL, aberración cromática y blur GPU")
}

@Immutable
data class IzemGlassCapabilities(
    val requestedProfile: IzemPerformanceProfile = IzemPerformanceProfile.AUTO,
    val effectiveProfile: IzemPerformanceProfile = IzemPerformanceProfile.BALANCED,
    val renderEffectSupported: Boolean = false,
    val lensShaderSupported: Boolean = false,
    val isLowRamDevice: Boolean = false,
    val isLowEndDevice: Boolean = false,
    val reduceMotion: Boolean = false,
    val statusDescription: String = ""
)

@Immutable
data class IzemGlassRenderConfig(
    val opacityMultiplier: Float = 1.0f,
    val blurMultiplier: Float = 1.0f,
    val reduceMotion: Boolean = false
)

val LocalIzemAppBackdrop = staticCompositionLocalOf<Backdrop?> { null }
val LocalIzemPlayerBackdrop = staticCompositionLocalOf<Backdrop?> { null }
internal val LocalIzemNavGlassExport = compositionLocalOf<LayerBackdrop?> { null }
val LocalIzemGlassCapabilities = staticCompositionLocalOf { IzemGlassCapabilities() }
val LocalIzemGlassConfig = staticCompositionLocalOf { IzemGlassRenderConfig() }

fun resolveIzemGlassCapabilities(
    context: Context,
    requestedProfile: IzemPerformanceProfile,
    reduceMotion: Boolean
): IzemGlassCapabilities {
    val renderSupported = isRenderEffectSupported()
    val shaderSupported = isRuntimeShaderSupported()
    val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
    val lowRam = try {
        val memInfo = ActivityManager.MemoryInfo()
        am?.getMemoryInfo(memInfo)
        val totalMemLow = memInfo.totalMem in 1L..4_200_000_000L
        val cpuLow = Runtime.getRuntime().availableProcessors() <= 4
        am?.isLowRamDevice == true || (am != null && am.memoryClass < 192) || totalMemLow || cpuLow
    } catch (_: Exception) {
        false
    }

    val effective = when (requestedProfile) {
        IzemPerformanceProfile.ECO -> IzemPerformanceProfile.ECO
        IzemPerformanceProfile.BALANCED -> when {
            !renderSupported -> IzemPerformanceProfile.ECO
            else -> IzemPerformanceProfile.BALANCED
        }
        IzemPerformanceProfile.STUDIO -> when {
            !renderSupported -> IzemPerformanceProfile.ECO
            !shaderSupported -> IzemPerformanceProfile.BALANCED
            else -> IzemPerformanceProfile.STUDIO
        }
        IzemPerformanceProfile.AUTO -> when {
            !renderSupported || lowRam -> IzemPerformanceProfile.ECO
            !shaderSupported -> IzemPerformanceProfile.BALANCED
            else -> IzemPerformanceProfile.STUDIO
        }
    }

    val statusText = when {
        !renderSupported -> "Degradado elegante: Android ${Build.VERSION.SDK_INT} sin RenderEffect (requiere API 31+)"
        effective == IzemPerformanceProfile.ECO && lowRam -> "Modo ligero activado por memoria RAM reducida"
        effective == IzemPerformanceProfile.ECO -> "Modo Ligero (Eco): material translúcido con bisel Fresnel"
        effective == IzemPerformanceProfile.BALANCED -> "Backdrop RenderEffect (blur GPU, sin shader de lente)"
        else -> "Liquid Glass AGSL activo (captura backdrop, blur GPU y lente refractiva)"
    }

    return IzemGlassCapabilities(
        requestedProfile = requestedProfile,
        effectiveProfile = effective,
        renderEffectSupported = renderSupported,
        lensShaderSupported = shaderSupported,
        isLowRamDevice = lowRam,
        isLowEndDevice = lowRam,
        reduceMotion = reduceMotion,
        statusDescription = statusText
    )
}

/**
 * Resolves either genuine Kyant0/backdrop sampled refraction + blur + Fresnel Highlight
 * (when floating outside the recorded backdrop subtree and supported by API/profile),
 * OR graceful lightweight translucent glass without recursive capture loops.
 */
@Composable
fun Modifier.izemRealBackdropGlass(
    backdrop: Backdrop?,
    shape: CornerBasedShape,
    tintColor: Color,
    isLightTheme: Boolean,
    exportedBackdrop: LayerBackdrop? = null,
    surfaceAlpha: Float = if (isLightTheme) 0.56f else 0.42f,
    blurDp: Dp = 10.dp,
    refractionHeightDp: Dp = 16.dp,
    refractionAmountDp: Dp = 20.dp,
    enableLens: Boolean = true,
    chromaticAberration: Boolean = true,
    edgeBorderAlpha: Float = if (isLightTheme) 0.70f else 0.34f,
    layerBlock: (GraphicsLayerScope.() -> Unit)? = null
): Modifier {
    val capabilities = LocalIzemGlassCapabilities.current
    val config = LocalIzemGlassConfig.current
    val density = LocalDensity.current
    val shapeProvider = remember(shape) { ShapeProvider { shape } }

    val effectiveAlpha = remember(surfaceAlpha, config.opacityMultiplier) {
        (surfaceAlpha * config.opacityMultiplier).coerceIn(0.16f, 0.92f)
    }
    val surfaceBrush = remember(isLightTheme, effectiveAlpha, tintColor) {
        buildIzemGlassSurfaceBrush(
            isLightTheme = isLightTheme,
            effectiveAlpha = effectiveAlpha,
            tintColor = tintColor
        )
    }

    // Genuine optical backdrop capture & AGSL/RenderEffect path (strictly for surfaces ABOVE backdrop subtree)
    if (backdrop != null &&
        capabilities.effectiveProfile != IzemPerformanceProfile.ECO &&
        capabilities.renderEffectSupported
    ) {
        val isStudio = capabilities.effectiveProfile == IzemPerformanceProfile.STUDIO &&
            capabilities.lensShaderSupported &&
            enableLens
        val resolutionScale = if (isStudio) 0.33f else 0.25f
        val effectiveBlurDp = (if (isStudio) blurDp.value else blurDp.value * 1.45f) *
            config.blurMultiplier.coerceIn(0.25f, 1.8f)

        val blurPx = with(density) { effectiveBlurDp.dp.toPx() } * resolutionScale
        val lensHeightPx = with(density) { refractionHeightDp.toPx() } * resolutionScale
        val lensAmountPx = with(density) { refractionAmountDp.toPx() } * resolutionScale

        return this
            .drawBackdrop(
                backdrop = backdrop,
                shape = { shape },
                effects = {
                    colorControls(saturation = if (isLightTheme) 1.28f else 1.45f)
                    if (blurPx >= 0.5f) {
                        blur(blurPx)
                    }
                    if (isStudio && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        lens(
                            refractionHeight = lensHeightPx,
                            refractionAmount = lensAmountPx,
                            depthEffect = true,
                            chromaticAberration = chromaticAberration
                        )
                    }
                },
                highlight = {
                    if (isStudio && capabilities.lensShaderSupported) {
                        Highlight.Default.copy(alpha = if (isLightTheme) 0.65f else 0.72f)
                    } else {
                        null
                    }
                },
                shadow = {
                    Shadow.Default.copy(alpha = if (isLightTheme) 0.24f else 0.48f)
                },
                layerBlock = layerBlock,
                onDrawSurface = {
                    drawRect(brush = surfaceBrush, size = size)
                },
                exportedBackdrop = exportedBackdrop,
                backdropScale = resolutionScale
            )
            .liquidGlassSpecularRim(
                shape = shape,
                tintColor = tintColor,
                isLightTheme = isLightTheme,
                edgeBorderAlpha = edgeBorderAlpha
            )
    }

    // Graceful degradation (API < 31, ECO profile, low RAM, or nested non-sampling surface)
    return this
        .then(if (layerBlock != null) Modifier.graphicsLayer(layerBlock) else Modifier)
        .clip(shape)
        .background(brush = surfaceBrush, shape = shape)
        .then(
            if (capabilities.renderEffectSupported && capabilities.lensShaderSupported) {
                HighlightElement(
                    shapeProvider = shapeProvider,
                    highlight = { Highlight.Default.copy(alpha = if (isLightTheme) 0.48f else 0.55f) }
                )
            } else {
                Modifier
            }
        )
        .liquidGlassSpecularRim(
            shape = shape,
            tintColor = tintColor,
            isLightTheme = isLightTheme,
            edgeBorderAlpha = edgeBorderAlpha
        )
}
