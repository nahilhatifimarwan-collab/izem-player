package com.example.miplayerv13.ui.liquidglass

import android.graphics.RenderEffect
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.GraphicsLayerScope
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.node.requireGraphicsContext
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.util.fastCoerceAtMost
import com.example.miplayerv13.ui.liquidglass.backdrop.Backdrop
import com.example.miplayerv13.ui.liquidglass.backdrop.backdrops.LayerBackdrop
import com.example.miplayerv13.ui.theme.IzemTheme
import org.intellij.lang.annotations.Language
import kotlin.math.ceil
import kotlin.math.min

/**
 * Reusable Liquid Glass modifier unifying:
 * - Real-time optical backdrop refraction, blur & chromatic aberration via Kyant0/backdrop
 *   whenever a captured [backdrop] is provided (Option A).
 * - Native API-tiered standalone glass layer (AGSL convex lens + RGB chromatic dispersion +
 *   RenderEffect chain on API 33+, RenderEffect blur on API 31–32, frosted gradient +
 *   diagonal specular rim on API < 31) when used without an external backdrop (Option B).
 */
@Composable
fun Modifier.liquidGlass(
    cornerRadius: Dp = 24.dp,
    topAlpha: Float = 0.24f,
    bottomAlpha: Float = 0.08f,
    borderAlpha: Float = 0.56f,
    tintColor: Color = IzemTheme.colors.oakMid,
    isLightTheme: Boolean = !IzemTheme.colors.isDark,
    shape: CornerBasedShape = remember(cornerRadius) { ContinuousSquircle(cornerRadius) },
    backdrop: Backdrop? = LocalIzemAppBackdrop.current,
    exportedBackdrop: LayerBackdrop? = null,
    blurRadius: Dp = 10.dp,
    refractionHeight: Dp = 16.dp,
    refractionAmount: Dp = 20.dp,
    chromaticAberration: Boolean = true,
    enableLens: Boolean = true,
    layerBlock: (GraphicsLayerScope.() -> Unit)? = null
): Modifier {
    val capabilities = LocalIzemGlassCapabilities.current
    val glassConfig = LocalIzemGlassConfig.current

    if (backdrop != null &&
        capabilities.renderEffectSupported &&
        capabilities.effectiveProfile != IzemPerformanceProfile.ECO
    ) {
        val surfaceAlpha = remember(topAlpha, bottomAlpha) {
            ((topAlpha + bottomAlpha) * 1.15f).coerceIn(0.24f, 0.78f)
        }
        return this.izemRealBackdropGlass(
            backdrop = backdrop,
            shape = shape,
            tintColor = tintColor,
            isLightTheme = isLightTheme,
            exportedBackdrop = exportedBackdrop,
            surfaceAlpha = surfaceAlpha,
            blurDp = blurRadius,
            refractionHeightDp = refractionHeight,
            refractionAmountDp = refractionAmount,
            enableLens = enableLens,
            chromaticAberration = chromaticAberration,
            edgeBorderAlpha = borderAlpha,
            layerBlock = layerBlock
        )
    }

    val effectiveAlpha = remember(topAlpha, bottomAlpha, glassConfig.opacityMultiplier, isLightTheme) {
        val base = ((topAlpha + bottomAlpha) * 1.25f * glassConfig.opacityMultiplier).coerceIn(0.22f, 0.90f)
        if (isLightTheme) base.coerceAtLeast(0.60f) else base
    }
    val surfaceBrush = remember(isLightTheme, effectiveAlpha, tintColor) {
        buildIzemGlassSurfaceBrush(
            isLightTheme = isLightTheme,
            effectiveAlpha = effectiveAlpha,
            tintColor = tintColor
        )
    }

    val plateModifier = this
        .clip(shape)
        .then(
            if (layerBlock != null) {
                Modifier.graphicsLayer(layerBlock)
            } else {
                Modifier
            }
        )
        .then(
            if (capabilities.renderEffectSupported && capabilities.effectiveProfile != IzemPerformanceProfile.ECO) {
                val density = LocalDensity.current
                val blurPx = with(density) { (blurRadius * glassConfig.blurMultiplier.coerceIn(0.4f, 1.8f)).toPx() }
                val lensHeightPx = with(density) { refractionHeight.toPx() }
                val lensAmountPx = with(density) { refractionAmount.toPx() }
                val enableAgsl = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    capabilities.lensShaderSupported &&
                    enableLens &&
                    capabilities.effectiveProfile == IzemPerformanceProfile.STUDIO
                NativeGlassPlateElement(
                    shape = shape,
                    surfaceBrush = surfaceBrush,
                    tintColor = tintColor,
                    isLightTheme = isLightTheme,
                    blurPx = blurPx,
                    refractionHeightPx = lensHeightPx,
                    refractionAmountPx = lensAmountPx,
                    enableAgslLens = enableAgsl,
                    chromaticAberration = chromaticAberration
                )
            } else {
                // API < 31 or ECO: pure frosted translucent gradient without RenderEffect/AGSL
                Modifier.background(brush = surfaceBrush, shape = shape)
            }
        )
        .liquidGlassSpecularRim(
            shape = shape,
            tintColor = tintColor,
            isLightTheme = isLightTheme,
            edgeBorderAlpha = borderAlpha
        )

    return plateModifier
}

internal fun buildIzemGlassSurfaceBrush(
    isLightTheme: Boolean,
    effectiveAlpha: Float,
    tintColor: Color
): Brush {
    val baseGlassColor = if (isLightTheme) {
        Color(0xFFFAF5EA)
    } else {
        Color(0xFF141821)
    }
    return Brush.verticalGradient(
        colors = listOf(
            baseGlassColor.copy(alpha = (effectiveAlpha + 0.08f).coerceAtMost(0.95f)),
            tintColor.copy(alpha = (effectiveAlpha * 0.24f).coerceIn(0.03f, 0.28f)),
            baseGlassColor.copy(alpha = effectiveAlpha)
        )
    )
}

/**
 * Diagonal specular highlight rim (`Brush.linearGradient` brighter top-left, smoother bottom-right),
 * cached per surface size inside `drawWithCache` to avoid per-frame allocations.
 */
fun Modifier.liquidGlassSpecularRim(
    shape: Shape,
    tintColor: Color,
    isLightTheme: Boolean,
    edgeBorderAlpha: Float = if (isLightTheme) 0.70f else 0.42f,
    strokeWidth: Dp = 0.85.dp
): Modifier = this.drawWithCache {
    val outline = shape.createOutline(size, layoutDirection, this)
    val rimBrush = Brush.linearGradient(
        colors = listOf(
            Color.White.copy(alpha = edgeBorderAlpha.coerceIn(0.25f, 0.94f)),
            tintColor.copy(alpha = (edgeBorderAlpha * 0.46f).coerceIn(0.10f, 0.58f)),
            if (isLightTheme) {
                Color(0xFF9C794D).copy(alpha = (edgeBorderAlpha * 0.30f).coerceIn(0.08f, 0.34f))
            } else {
                Color.White.copy(alpha = (edgeBorderAlpha * 0.16f).coerceIn(0.05f, 0.18f))
            }
        ),
        start = Offset.Zero,
        end = Offset(size.width, size.height)
    )
    val stroke = Stroke(width = strokeWidth.toPx())
    onDrawWithContent {
        drawContent()
        drawOutline(
            outline = outline,
            brush = rimBrush,
            style = stroke
        )
    }
}

private class NativeGlassPlateElement(
    val shape: CornerBasedShape,
    val surfaceBrush: Brush,
    val tintColor: Color,
    val isLightTheme: Boolean,
    val blurPx: Float,
    val refractionHeightPx: Float,
    val refractionAmountPx: Float,
    val enableAgslLens: Boolean,
    val chromaticAberration: Boolean
) : ModifierNodeElement<NativeGlassPlateNode>() {

    override fun create(): NativeGlassPlateNode = NativeGlassPlateNode(
        shape = shape,
        surfaceBrush = surfaceBrush,
        tintColor = tintColor,
        isLightTheme = isLightTheme,
        blurPx = blurPx,
        refractionHeightPx = refractionHeightPx,
        refractionAmountPx = refractionAmountPx,
        enableAgslLens = enableAgslLens,
        chromaticAberration = chromaticAberration
    )

    override fun update(node: NativeGlassPlateNode) {
        val changed = node.shape != shape ||
            node.tintColor != tintColor ||
            node.isLightTheme != isLightTheme ||
            node.blurPx != blurPx ||
            node.refractionHeightPx != refractionHeightPx ||
            node.refractionAmountPx != refractionAmountPx ||
            node.enableAgslLens != enableAgslLens ||
            node.chromaticAberration != chromaticAberration
        node.shape = shape
        node.surfaceBrush = surfaceBrush
        node.tintColor = tintColor
        node.isLightTheme = isLightTheme
        node.blurPx = blurPx
        node.refractionHeightPx = refractionHeightPx
        node.refractionAmountPx = refractionAmountPx
        node.enableAgslLens = enableAgslLens
        node.chromaticAberration = chromaticAberration
        if (changed) {
            node.markEffectDirty()
        }
        node.invalidateDraw()
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "nativeGlassPlate"
        properties["enableAgslLens"] = enableAgslLens
        properties["chromaticAberration"] = chromaticAberration
        properties["blurPx"] = blurPx
    }

    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is NativeGlassPlateElement) return false
        return shape == other.shape &&
            surfaceBrush == other.surfaceBrush &&
            tintColor == other.tintColor &&
            isLightTheme == other.isLightTheme &&
            blurPx == other.blurPx &&
            refractionHeightPx == other.refractionHeightPx &&
            refractionAmountPx == other.refractionAmountPx &&
            enableAgslLens == other.enableAgslLens &&
            chromaticAberration == other.chromaticAberration
    }

    override fun hashCode(): Int {
        var result = shape.hashCode()
        result = 31 * result + surfaceBrush.hashCode()
        result = 31 * result + tintColor.hashCode()
        result = 31 * result + isLightTheme.hashCode()
        result = 31 * result + blurPx.hashCode()
        result = 31 * result + refractionHeightPx.hashCode()
        result = 31 * result + refractionAmountPx.hashCode()
        result = 31 * result + enableAgslLens.hashCode()
        result = 31 * result + chromaticAberration.hashCode()
        return result
    }
}

private class NativeGlassPlateNode(
    var shape: CornerBasedShape,
    var surfaceBrush: Brush,
    var tintColor: Color,
    var isLightTheme: Boolean,
    var blurPx: Float,
    var refractionHeightPx: Float,
    var refractionAmountPx: Float,
    var enableAgslLens: Boolean,
    var chromaticAberration: Boolean
) : LayoutModifierNode, DrawModifierNode, Modifier.Node() {

    private var plateLayer: GraphicsLayer? = null
    private var cachedWidth = -1f
    private var cachedHeight = -1f
    private var effectDirty = true
    private var runtimeShader: RuntimeShader? = null

    fun markEffectDirty() {
        effectDirty = true
    }

    override fun MeasureScope.measure(
        measurable: Measurable,
        constraints: Constraints
    ): MeasureResult {
        val placeable = measurable.measure(constraints)
        return layout(placeable.width, placeable.height) {
            placeable.place(IntOffset.Zero)
        }
    }

    override fun ContentDrawScope.draw() {
        val layer = plateLayer
        if (layer != null && size.width > 0f && size.height > 0f) {
            if (effectDirty || cachedWidth != size.width || cachedHeight != size.height) {
                cachedWidth = size.width
                cachedHeight = size.height
                effectDirty = false
                updateLayerRenderEffect(layer, layoutDirection)
            }

            val outline = shape.createOutline(size, layoutDirection, this)
            val intSize = IntSize(
                ceil(size.width).toInt().coerceAtLeast(1),
                ceil(size.height).toInt().coerceAtLeast(1)
            )
            val sweepStart = tintColor.copy(alpha = if (isLightTheme) 0.16f else 0.22f)
            val sweepEnd = if (isLightTheme) Color.White.copy(alpha = 0.28f) else tintColor.copy(alpha = 0.08f)

            layer.record(intSize) {
                drawOutline(outline = outline, brush = surfaceBrush)
                // Edge prism pigment variation so AGSL lens + blur yields organic liquid depth
                drawOutline(
                    outline = outline,
                    brush = Brush.linearGradient(
                        colors = listOf(sweepStart, Color.Transparent, sweepEnd),
                        start = Offset.Zero,
                        end = Offset(size.width, size.height)
                    )
                )
            }
            drawLayer(layer)
        }
        drawContent()
    }

    private fun ContentDrawScope.updateLayerRenderEffect(
        layer: GraphicsLayer,
        layoutDirection: LayoutDirection
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
            layer.renderEffect = null
            return
        }
        val blurEffect = if (blurPx >= 0.5f) {
            RenderEffectCompatApi31.createBlurEffect(blurPx)
        } else {
            null
        }
        if (enableAgslLens && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val shader = runtimeShader ?: RuntimeShader(STANDALONE_LIQUID_GLASS_AGSL).also {
                runtimeShader = it
            }
            val maxRadius = min(size.width, size.height) * 0.5f
            val isLtr = layoutDirection == LayoutDirection.Ltr
            val tl = (if (isLtr) shape.topStart else shape.topEnd).toPx(size, this).fastCoerceAtMost(maxRadius)
            val tr = (if (isLtr) shape.topEnd else shape.topStart).toPx(size, this).fastCoerceAtMost(maxRadius)
            val br = (if (isLtr) shape.bottomEnd else shape.bottomStart).toPx(size, this).fastCoerceAtMost(maxRadius)
            val bl = (if (isLtr) shape.bottomStart else shape.bottomEnd).toPx(size, this).fastCoerceAtMost(maxRadius)

            layer.renderEffect = RuntimeShaderEffectCompatApi33.createLensChain(
                shader = shader,
                blurInput = blurEffect,
                width = size.width,
                height = size.height,
                cornerRadii = floatArrayOf(tl, tr, br, bl),
                refractionHeight = refractionHeightPx.coerceAtLeast(1f),
                refractionAmount = -refractionAmountPx,
                chromaticAberration = if (chromaticAberration) 1f else 0f
            )?.asComposeRenderEffect()
        } else {
            layer.renderEffect = blurEffect?.asComposeRenderEffect()
        }
    }

    override fun onAttach() {
        val graphicsContext = requireGraphicsContext()
        plateLayer = graphicsContext.createGraphicsLayer()
        effectDirty = true
    }

    override fun onDetach() {
        val graphicsContext = requireGraphicsContext()
        plateLayer?.let { layer ->
            graphicsContext.releaseGraphicsLayer(layer)
            plateLayer = null
        }
        runtimeShader = null
        effectDirty = true
    }
}

@RequiresApi(Build.VERSION_CODES.S)
private object RenderEffectCompatApi31 {
    fun createBlurEffect(radiusPx: Float): RenderEffect =
        RenderEffect.createBlurEffect(radiusPx, radiusPx, Shader.TileMode.CLAMP)
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private object RuntimeShaderEffectCompatApi33 {
    fun createLensChain(
        shader: RuntimeShader,
        blurInput: RenderEffect?,
        width: Float,
        height: Float,
        cornerRadii: FloatArray,
        refractionHeight: Float,
        refractionAmount: Float,
        chromaticAberration: Float
    ): RenderEffect? {
        shader.setFloatUniform("size", width, height)
        shader.setFloatUniform("cornerRadii", cornerRadii)
        shader.setFloatUniform("refractionHeight", refractionHeight)
        shader.setFloatUniform("refractionAmount", refractionAmount)
        shader.setFloatUniform("chromaticAberration", chromaticAberration)
        val lensEffect = RenderEffect.createRuntimeShaderEffect(shader, "content")
        return if (blurInput != null) {
            RenderEffect.createChainEffect(lensEffect, blurInput)
        } else {
            lensEffect
        }
    }
}

@Language("AGSL")
private const val STANDALONE_LIQUID_GLASS_AGSL = """
uniform shader content;
uniform float2 size;
uniform float4 cornerRadii;
uniform float refractionHeight;
uniform float refractionAmount;
uniform float chromaticAberration;

float radiusAt(float2 coord, float4 radii) {
    if (coord.x >= 0.0) {
        return (coord.y <= 0.0) ? radii.y : radii.z;
    } else {
        return (coord.y <= 0.0) ? radii.x : radii.w;
    }
}

float sdRoundedRect(float2 coord, float2 halfSize, float radius) {
    float2 cornerCoord = abs(coord) - (halfSize - float2(radius));
    float outside = length(max(cornerCoord, 0.0)) - radius;
    float inside = min(max(cornerCoord.x, cornerCoord.y), 0.0);
    return outside + inside;
}

float2 gradSdRoundedRect(float2 coord, float2 halfSize, float radius) {
    float2 cornerCoord = abs(coord) - (halfSize - float2(radius));
    float2 positiveCorner = max(cornerCoord, 0.0);
    if ((cornerCoord.x >= 0.0 || cornerCoord.y >= 0.0) && dot(positiveCorner, positiveCorner) > 0.0001) {
        return sign(coord) * normalize(positiveCorner);
    } else {
        float gradX = step(cornerCoord.y, cornerCoord.x);
        return sign(coord) * float2(gradX, 1.0 - gradX);
    }
}

float circleMap(float x) {
    return 1.0 - sqrt(1.0 - x * x);
}

half4 main(float2 coord) {
    float2 halfSize = max(size * 0.5, float2(1.0));
    float2 centeredCoord = coord - halfSize;
    float radius = radiusAt(centeredCoord, cornerRadii);

    float sd = sdRoundedRect(centeredCoord, halfSize, radius);
    if (-sd >= refractionHeight) {
        return content.eval(coord);
    }
    sd = min(sd, 0.0);

    float d = circleMap(1.0 - (-sd / refractionHeight)) * refractionAmount;
    float gradRadius = min(radius * 1.5, min(halfSize.x, halfSize.y));
    float2 radialDir = (dot(centeredCoord, centeredCoord) > 0.0001) ? normalize(centeredCoord) : float2(0.0);
    float2 rawGrad = gradSdRoundedRect(centeredCoord, halfSize, gradRadius) + radialDir;
    float2 grad = (dot(rawGrad, rawGrad) > 0.0001) ? normalize(rawGrad) : float2(0.0);

    float2 refractedCoord = coord + d * grad;
    if (chromaticAberration <= 0.0) {
        return content.eval(refractedCoord);
    }

    float dispersionIntensity = chromaticAberration * ((centeredCoord.x * centeredCoord.y) / (halfSize.x * halfSize.y));
    float2 dispersed = d * grad * dispersionIntensity * 0.65;
    half4 rSample = content.eval(refractedCoord + dispersed);
    half4 gSample = content.eval(refractedCoord);
    half4 bSample = content.eval(refractedCoord - dispersed);
    half alpha = (rSample.a + gSample.a + bSample.a) / 3.0;
    return half4(rSample.r, gSample.g, bSample.b, alpha);
}
"""

internal class LayeredBarPillBackdrop(
    private val page: Backdrop,
    private val bar: Backdrop,
    private val items: Backdrop,
    private val fill: () -> Color
) : Backdrop {

    override val isCoordinatesDependent: Boolean = true

    override fun DrawScope.drawBackdrop(
        density: Density,
        coordinates: LayoutCoordinates?,
        layerBlock: (GraphicsLayerScope.() -> Unit)?
    ) {
        with(page) { drawBackdrop(density, coordinates, layerBlock) }
        with(bar) { drawBackdrop(density, coordinates, layerBlock) }
        val color = fill()
        if (color.alpha > 0f) {
            drawRect(
                color = color,
                topLeft = Offset(-size.width, -size.height),
                size = Size(size.width * 3f, size.height * 3f)
            )
        }
        with(items) { drawBackdrop(density, coordinates, layerBlock) }
    }
}
