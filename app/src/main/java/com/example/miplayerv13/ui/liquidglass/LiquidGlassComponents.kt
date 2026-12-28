package com.example.miplayerv13.ui.liquidglass

import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.miplayerv13.components.IzemLogoBadge
import com.example.miplayerv13.components.IzemTokens
import com.example.miplayerv13.screens.NavSection
import com.example.miplayerv13.ui.liquidglass.backdrop.Backdrop
import com.example.miplayerv13.ui.liquidglass.backdrop.backdrops.layerBackdrop
import com.example.miplayerv13.ui.liquidglass.backdrop.backdrops.rememberLayerBackdrop
import com.example.miplayerv13.ui.liquidglass.backdrop.drawBackdrop
import com.example.miplayerv13.ui.liquidglass.backdrop.effects.lens
import com.example.miplayerv13.ui.liquidglass.backdrop.highlight.Highlight
import com.example.miplayerv13.ui.theme.IzemTheme
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Botón con física táctil de Cristal Líquido Real.
 * Al tocarlo o arrastrar el dedo, el cristal se deforma de manera elástica y viscoelástica
 * con resistencia tanh y dilatación angular atan2, emitiendo un destello cáustico de luz.
 */
@Composable
fun LiquidGlassButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 22.dp,
    tintColor: Color = Color.White,
    topAlpha: Float = 0.25f,
    borderAlpha: Float = 0.45f,
    elasticity: Float = 1.0f,
    content: @Composable () -> Unit
) {
    val highlight = rememberInteractiveHighlight()
    val context = androidx.compose.ui.platform.LocalContext.current
    val isLight = !com.example.miplayerv13.ui.theme.IzemTheme.colors.isDark

    Box(
        modifier = modifier
            .realLiquidGlass(
                cornerRadius = cornerRadius,
                topAlpha = topAlpha,
                borderAlpha = borderAlpha,
                tintColor = tintColor,
                interactiveHighlight = highlight,
                enableElasticPhysics = true,
                maxDragDp = 5f * elasticity,
                isLightTheme = isLight
            )
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {
                    com.example.miplayerv13.utils.IzemHaptics.click(context)
                    onClick()
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        content()
    }
}

/**
 * Rail de Navegación Lateral Flotante con Físicas Fluidas de Cristal Líquido.
 * Incorpora un selector líquido deslizante que se estira según la velocidad vertical
 * del movimiento entre secciones y rebota con amortiguación natural.
 */
@Composable
fun LiquidGlassNavRail(
    currentSection: NavSection,
    onSectionSelected: (NavSection) -> Unit,
    isExpanded: Boolean,
    onToggleExpanded: () -> Unit,
    accentColor: Color,
    sfProFont: FontFamily,
    modifier: Modifier = Modifier,
    backdrop: Backdrop? = LocalIzemAppBackdrop.current
) {
    val sections = NavSection.entries
    val selectedIndex = sections.indexOf(currentSection).coerceAtLeast(0)
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val context = androidx.compose.ui.platform.LocalContext.current
    var lastHapticIndex by remember { mutableIntStateOf(selectedIndex) }

    val dampedDrag = remember(scope) {
        DampedDragAnimation(
            animationScope = scope,
            initialValue = selectedIndex.toFloat(),
            valueRange = 0f..(sections.size - 1).toFloat(),
            visibilityThreshold = 0.001f,
            initialScale = 1f,
            pressedScale = 1.25f,
            onDragStopped = {
                val target = targetValue.roundToInt().coerceIn(0, sections.size - 1)
                animateToValue(target.toFloat())
                com.example.miplayerv13.utils.IzemHaptics.click(context)
                onSectionSelected(sections[target])
            },
            onDrag = { dragAmount ->
                val itemHeightPx = with(density) { 48.dp.toPx() }
                val nextVal = (targetValue + dragAmount.y / itemHeightPx).coerceIn(0f, (sections.size - 1).toFloat())
                val rounded = nextVal.roundToInt()
                if (rounded != lastHapticIndex) {
                    lastHapticIndex = rounded
                    com.example.miplayerv13.utils.IzemHaptics.tick(context)
                }
                updateValue(nextVal)
            }
        )
    }

    LaunchedEffect(currentSection) {
        val idx = sections.indexOf(currentSection)
        if (idx >= 0 && idx != dampedDrag.targetValue.roundToInt()) {
            dampedDrag.animateToValue(idx.toFloat())
        }
    }

    val railHighlight = rememberInteractiveHighlight()
    val isLight = !IzemTheme.colors.isDark
    val capabilities = LocalIzemGlassCapabilities.current
    val useGlassExport = backdrop != null &&
        capabilities.effectiveProfile != IzemPerformanceProfile.ECO &&
        capabilities.renderEffectSupported
    val railShape = remember { RoundedCornerShape(26.dp) }

    Column(
        modifier = modifier
            .then(
                if (!useGlassExport) {
                    Modifier.shadow(24.dp, railShape, spotColor = Color.Black)
                } else {
                    Modifier
                }
            )
            .liquidGlass(
                cornerRadius = 26.dp,
                topAlpha = if (isExpanded) 0.30f else 0.18f,
                bottomAlpha = 0.08f,
                borderAlpha = 0.44f,
                tintColor = accentColor,
                isLightTheme = isLight,
                shape = railShape,
                backdrop = backdrop
            )
            .then(railHighlight.modifier)
            .then(railHighlight.gestureModifier)
            .padding(vertical = 10.dp, horizontal = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        // Cabecera / Botón de toggle (Logo Izem o Cerrar)
        Box(
            modifier = Modifier
                .size(38.dp)
                .clip(CircleShape)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onToggleExpanded
                ),
            contentAlignment = Alignment.Center
        ) {
            if (isExpanded) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Cerrar menú",
                    tint = Color.White,
                    modifier = Modifier.size(19.dp)
                )
            } else {
                IzemLogoBadge(size = 34.dp, accentColor = accentColor)
            }
        }

        // Contenedor de pestañas con indicador de cristal líquido flotante
        Box(
            modifier = Modifier.then(dampedDrag.modifier)
        ) {
            val itemHeight = 38.dp
            val itemHeightPx = with(density) { itemHeight.toPx() + 4.dp.toPx() }

            // Píldora de cristal líquido deslizante
            Box(
                modifier = Modifier
                    .offset {
                        IntOffset(
                            x = 0,
                            y = (dampedDrag.value * itemHeightPx).roundToInt()
                        )
                    }
                    .graphicsLayer {
                        val vel = (dampedDrag.velocity / 12f).coerceIn(-0.30f, 0.30f)
                        scaleY = dampedDrag.scaleY * (1f + abs(vel) * 0.45f)
                        scaleX = dampedDrag.scaleX * (1f - abs(vel) * 0.15f)
                    }
                    .height(itemHeight)
                    .then(
                        if (isExpanded) Modifier.fillMaxWidth() else Modifier.width(38.dp)
                    )
                    .clip(RoundedCornerShape(16.dp))
                    .drawWithCache {
                        val pillBrush = Brush.linearGradient(
                            colors = listOf(
                                accentColor.copy(alpha = 0.38f),
                                accentColor.copy(alpha = 0.16f)
                            ),
                            start = Offset(0f, 0f),
                            end = Offset(size.width, size.height)
                        )
                        val borderBrush = Brush.linearGradient(
                            colors = listOf(
                                Color.White.copy(alpha = 0.60f),
                                accentColor.copy(alpha = 0.70f)
                            )
                        )
                        onDrawBehind {
                            drawRoundRect(
                                brush = pillBrush,
                                cornerRadius = CornerRadius(16.dp.toPx(), 16.dp.toPx())
                            )
                            drawRoundRect(
                                brush = borderBrush,
                                cornerRadius = CornerRadius(16.dp.toPx(), 16.dp.toPx()),
                                style = Stroke(width = 1.2.dp.toPx())
                            )
                        }
                    }
            )

            // Columna de secciones
            Column(
                verticalArrangement = Arrangement.spacedBy(4.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                sections.forEachIndexed { index, section ->
                    val isSelected = currentSection == section
                    val icon = when (section) {
                        NavSection.HOME -> Icons.Rounded.Home
                        NavSection.STREAMING -> Icons.Rounded.Public
                        NavSection.ALBUMS -> Icons.Rounded.Album
                        NavSection.TRACKS -> Icons.Rounded.MusicNote
                        NavSection.YEARS -> Icons.Rounded.CalendarMonth
                        NavSection.ARTISTS -> Icons.Rounded.Person
                        NavSection.FAVORITES -> Icons.Rounded.Favorite
                        NavSection.PLAYLISTS -> Icons.Rounded.LibraryMusic
                        NavSection.QUEUE -> Icons.AutoMirrored.Rounded.QueueMusic
                        NavSection.SETTINGS -> Icons.Rounded.Tune
                    }

                    Row(
                        modifier = Modifier
                            .height(itemHeight)
                            .clip(RoundedCornerShape(16.dp))
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null
                            ) {
                                com.example.miplayerv13.utils.IzemHaptics.click(context)
                                onSectionSelected(section)
                            }
                            .padding(horizontal = if (isExpanded) 12.dp else 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = icon,
                            contentDescription = section.title,
                            tint = if (isSelected) accentColor else IzemTokens.TextSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                        if (isExpanded) {
                            Text(
                                text = section.title,
                                color = if (isSelected) IzemTokens.TextPrimary else IzemTokens.TextSecondary,
                                fontFamily = sfProFont,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                fontSize = 13.sp,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
}

data class BottomNavItem(
    val section: NavSection,
    val icon: ImageVector
)

/**
 * Barra de Navegación Inferior Flotante de Cristal Líquido (Liquid Glass Bottom Bar).
 * Inspirada en SimpMusic / Kyant con deslizador de refracción líquida continua.
 */
@Composable
fun LiquidGlassBottomBar(
    currentSection: NavSection,
    onSectionSelected: (NavSection) -> Unit,
    accentColor: Color,
    modifier: Modifier = Modifier,
    backdrop: Backdrop? = LocalIzemAppBackdrop.current
) {
    val items = remember {
        listOf(
            BottomNavItem(NavSection.HOME, Icons.Rounded.Home),
            BottomNavItem(NavSection.ARTISTS, Icons.Rounded.Person),
            BottomNavItem(NavSection.ALBUMS, Icons.Rounded.Album),
            BottomNavItem(NavSection.PLAYLISTS, Icons.Rounded.LibraryMusic),
            BottomNavItem(NavSection.SETTINGS, Icons.Rounded.Tune)
        )
    }

    val selectedIdx = items.indexOfFirst { it.section == currentSection }.coerceAtLeast(0)
    val scope = rememberCoroutineScope()
    val context = androidx.compose.ui.platform.LocalContext.current
    var lastHapticBottomIdx by remember { mutableIntStateOf(selectedIdx) }

    val dampedDrag = remember(scope) {
        DampedDragAnimation(
            animationScope = scope,
            initialValue = selectedIdx.toFloat(),
            valueRange = 0f..(items.size - 1).toFloat(),
            visibilityThreshold = 0.001f,
            initialScale = 1f,
            pressedScale = 1.20f,
            onDragStopped = {
                val target = targetValue.roundToInt().coerceIn(0, items.size - 1)
                animateToValue(target.toFloat())
                com.example.miplayerv13.utils.IzemHaptics.click(context)
                onSectionSelected(items[target].section)
            },
            onDrag = { dragAmount ->
                val nextVal = (targetValue + dragAmount.x / 60f).coerceIn(0f, (items.size - 1).toFloat())
                val rounded = nextVal.roundToInt()
                if (rounded != lastHapticBottomIdx) {
                    lastHapticBottomIdx = rounded
                    com.example.miplayerv13.utils.IzemHaptics.tick(context)
                }
                updateValue(nextVal)
            }
        )
    }

    LaunchedEffect(currentSection) {
        val idx = items.indexOfFirst { it.section == currentSection }
        if (idx >= 0 && idx != dampedDrag.targetValue.roundToInt()) {
            dampedDrag.animateToValue(idx.toFloat())
        }
    }

    val isLight = !IzemTheme.colors.isDark
    val capabilities = LocalIzemGlassCapabilities.current
    val useGlassExport = backdrop != null &&
        capabilities.effectiveProfile != IzemPerformanceProfile.ECO &&
        capabilities.renderEffectSupported
    val usePillLens = useGlassExport &&
        capabilities.effectiveProfile == IzemPerformanceProfile.STUDIO &&
        capabilities.lensShaderSupported &&
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
    val barShape = remember { RoundedCornerShape(32.dp) }
    val pillShape = remember { RoundedCornerShape(26.dp) }
    val barGlassBackdrop = rememberLayerBackdrop()
    val itemsBackdrop = rememberLayerBackdrop()

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(64.dp)
            .padding(horizontal = 20.dp)
            .then(
                if (!useGlassExport) {
                    Modifier.shadow(24.dp, barShape, spotColor = Color.Black)
                } else {
                    Modifier
                }
            )
            .liquidGlass(
                cornerRadius = 32.dp,
                topAlpha = 0.24f,
                bottomAlpha = 0.08f,
                borderAlpha = 0.45f,
                tintColor = accentColor,
                isLightTheme = isLight,
                shape = barShape,
                backdrop = backdrop,
                exportedBackdrop = if (useGlassExport) barGlassBackdrop else null,
                blurRadius = 12.dp,
                refractionHeight = 16.dp,
                refractionAmount = 22.dp,
                chromaticAberration = true,
                enableLens = true
            )
            .padding(4.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        val tabWidth = (maxWidth - 8.dp) / items.size

        // Píldora de cristal líquido deslizante
        val pillOffsetModifier = Modifier
            .offset {
                IntOffset(
                    x = (dampedDrag.value * tabWidth.toPx()).roundToInt(),
                    y = 0
                )
            }
            .width(tabWidth)
            .fillMaxHeight()
        val pillLayerBlock: androidx.compose.ui.graphics.GraphicsLayerScope.() -> Unit = {
            val vel = (dampedDrag.velocity / 12f).coerceIn(-0.30f, 0.30f)
            scaleX = dampedDrag.scaleX * (1f + abs(vel) * 0.45f)
            scaleY = dampedDrag.scaleY * (1f - abs(vel) * 0.15f)
        }

        if (usePillLens) {
            val nonNullBackdrop = backdrop!!
            val pillBackdrop = remember(nonNullBackdrop, barGlassBackdrop, itemsBackdrop, accentColor) {
                LayeredBarPillBackdrop(nonNullBackdrop, barGlassBackdrop, itemsBackdrop) {
                    accentColor.copy(alpha = 0.24f)
                }
            }
            Box(
                modifier = pillOffsetModifier
                    .drawBackdrop(
                        backdrop = pillBackdrop,
                        shape = { pillShape },
                        effects = {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                lens(
                                    refractionHeight = 10.dp.toPx(),
                                    refractionAmount = 14.dp.toPx(),
                                    depthEffect = true,
                                    chromaticAberration = true
                                )
                            }
                        },
                        highlight = { Highlight.Default.copy(alpha = 0.72f) },
                        shadow = { null },
                        layerBlock = pillLayerBlock
                    )
                    .liquidGlassSpecularRim(
                        shape = pillShape,
                        tintColor = accentColor,
                        isLightTheme = isLight,
                        edgeBorderAlpha = 0.72f
                    )
            )
        } else {
            Box(
                modifier = pillOffsetModifier
                    .graphicsLayer(pillLayerBlock)
                    .clip(pillShape)
                    .drawWithCache {
                        val brush = Brush.linearGradient(
                            colors = listOf(
                                accentColor.copy(alpha = 0.32f),
                                accentColor.copy(alpha = 0.14f)
                            )
                        )
                        val border = Brush.linearGradient(
                            colors = listOf(
                                Color.White.copy(alpha = 0.65f),
                                accentColor.copy(alpha = 0.75f)
                            )
                        )
                        onDrawBehind {
                            drawRoundRect(brush = brush, cornerRadius = CornerRadius(26.dp.toPx(), 26.dp.toPx()))
                            drawRoundRect(brush = border, cornerRadius = CornerRadius(26.dp.toPx(), 26.dp.toPx()), style = Stroke(width = 1.2.dp.toPx()))
                        }
                    }
            )
        }

        Row(
            modifier = Modifier
                .fillMaxSize()
                .then(if (useGlassExport) Modifier.layerBackdrop(itemsBackdrop) else Modifier)
                .then(dampedDrag.modifier),
            horizontalArrangement = Arrangement.SpaceAround,
            verticalAlignment = Alignment.CenterVertically
        ) {
            items.forEachIndexed { index, item ->
                val isSelected = currentSection == item.section
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(24.dp))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {
                            com.example.miplayerv13.utils.IzemHaptics.click(context)
                            onSectionSelected(item.section)
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = item.icon,
                        contentDescription = item.section.title,
                        tint = if (isSelected) accentColor else IzemTokens.TextSecondary,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }
    }
}
