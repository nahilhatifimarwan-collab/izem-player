package com.example.miplayerv13.screens

import androidx.compose.ui.res.stringResource
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.miplayerv13.R
import com.example.miplayerv13.components.IzemAppearanceMode
import com.example.miplayerv13.utils.izemStr
import com.example.miplayerv13.components.IzemLogoBadge
import com.example.miplayerv13.components.computeWcagRailPalette
import com.example.miplayerv13.ui.liquidglass.ContinuousSquircle
import com.example.miplayerv13.ui.liquidglass.FlatNavSelectionPill
import com.example.miplayerv13.ui.liquidglass.GlassNavSelectionPill
import com.example.miplayerv13.ui.liquidglass.LocalIzemAppBackdrop
import com.example.miplayerv13.ui.liquidglass.LocalIzemGlassCapabilities
import com.example.miplayerv13.ui.liquidglass.LocalIzemGlassConfig
import com.example.miplayerv13.ui.liquidglass.VERTICAL_PILL_GROW_HEIGHT
import com.example.miplayerv13.ui.liquidglass.VERTICAL_PILL_GROW_WIDTH
import com.example.miplayerv13.ui.liquidglass.VerticalGlassPillMotion
import com.example.miplayerv13.ui.liquidglass.backdrop.backdrops.layerBackdrop
import com.example.miplayerv13.ui.liquidglass.backdrop.backdrops.rememberLayerBackdrop
import com.example.miplayerv13.ui.liquidglass.liquidGlass
import com.example.miplayerv13.ui.liquidglass.verticalPillPlacement
import com.example.miplayerv13.ui.theme.IzemTheme
import com.example.miplayerv13.utils.IzemHaptics
import kotlin.math.roundToInt

/**
 * IZEM FLOATING LATERAL NAVIGATION RAIL — Real Kyant0/Backdrop Liquid Glass & Optical Pill Physics.
 *
 * Compact by default (58.dp) on left edge; smoothly expands to 208.dp on logo tap showing icons & titles.
 * - Samples and refracts live underlying app content via LocalIzemAppBackdrop.
 * - Travelling indicator lifts above the rail as a refractive Liquid Glass droplet during clicks & drags,
 *   stretching gently along travel acceleration and settling cleanly onto the active item.
 */
@Composable
fun EditorialNavRail(
    currentSection: NavSection,
    onSectionSelected: (NavSection) -> Unit,
    isExpanded: Boolean,
    onToggleExpanded: () -> Unit,
    activeAccent: Color,
    sfProFont: FontFamily,
    isPlaying: Boolean = false,
    appearanceMode: IzemAppearanceMode = IzemAppearanceMode.SYSTEM,
    onCycleAppearance: () -> Unit = {},
    onOpenSearch: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val colors = IzemTheme.colors
    val context = LocalContext.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val capabilities = LocalIzemGlassCapabilities.current
    val glassConfig = LocalIzemGlassConfig.current
    val appBackdrop = LocalIzemAppBackdrop.current

    val currentOnSectionSelected by rememberUpdatedState(onSectionSelected)

    val sections = NavSection.entries
    val selectedIndex = sections.indexOf(currentSection).coerceAtLeast(0)
    var lastHapticIdx by remember { mutableIntStateOf(selectedIndex) }

    val itemHeight = 42.dp
    val itemSpacing = 4.dp
    val stepDpValue = itemHeight.value + itemSpacing.value
    val stepPx = with(density) { (itemHeight + itemSpacing).toPx() }
    val itemHeightPx = with(density) { itemHeight.toPx() }
    val growWidthPx = with(density) { VERTICAL_PILL_GROW_WIDTH.toPx() }
    val growHeightPx = with(density) { VERTICAL_PILL_GROW_HEIGHT.toPx() }

    val pillMotion = remember(scope) { VerticalGlassPillMotion(scope, selectedIndex) }
    SideEffect {
        pillMotion.stepDp = stepDpValue
        pillMotion.reduceMotion = glassConfig.reduceMotion || capabilities.reduceMotion
    }

    LaunchedEffect(selectedIndex) {
        lastHapticIdx = selectedIndex
        pillMotion.animateTo(selectedIndex)
    }

    val barGlassBackdrop = rememberLayerBackdrop()
    val navRowsBackdrop = rememberLayerBackdrop()
    val railScrollState = rememberScrollState()
    var rowsContainerWidthPx by remember { mutableIntStateOf(0) }

    val railWidth by animateDpAsState(
        targetValue = if (isExpanded) 208.dp else 58.dp,
        animationSpec = if (pillMotion.reduceMotion) {
            spring(stiffness = Spring.StiffnessHigh)
        } else {
            spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)
        },
        label = "NavRailWidth"
    )

    val shouldSpinCrest = isPlaying && !isExpanded && !pillMotion.reduceMotion
    val crestSpin = if (shouldSpinCrest) {
        val spinTransition = rememberInfiniteTransition(label = "RailCrestSpin")
        val deg by spinTransition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(tween(4200, easing = LinearEasing), RepeatMode.Restart),
            label = "CrestAngle"
        )
        deg
    } else {
        0f
    }

    val railShape = remember { ContinuousSquircle(28.dp) }
    val pillShape = remember { ContinuousSquircle(18.dp) }
    val flatFillColor = if (colors.isDark) {
        lerp(colors.oakLight, Color.White, 0.24f).copy(alpha = 0.34f)
    } else {
        lerp(colors.oakLight, Color.White, 0.45f).copy(alpha = 0.92f)
    }
    val flatBorderColor = if (colors.isDark) {
        Color.White.copy(alpha = 0.58f)
    } else {
        Color.White.copy(alpha = 0.92f)
    }

    val useGlassExport = appBackdrop != null &&
        capabilities.effectiveProfile.name != "ECO" &&
        capabilities.renderEffectSupported

    val railTint = remember(activeAccent, colors.isDark, colors.oakMid) {
        val wcagTint = computeWcagRailPalette(activeAccent, colors.isDark).containerTint
        lerp(colors.oakMid, wcagTint, 0.32f)
    }
    val specularRimBrush = remember(colors.isDark) {
        Brush.linearGradient(
            listOf(
                Color.White.copy(alpha = if (colors.isDark) 0.58f else 0.92f),
                Color.White.copy(alpha = if (colors.isDark) 0.14f else 0.36f),
                Color.White.copy(alpha = if (colors.isDark) 0.34f else 0.70f)
            )
        )
    }

    Column(
        modifier = modifier
            .width(railWidth)
            .then(
                if (!useGlassExport) {
                    Modifier.shadow(
                        elevation = if (colors.isDark) 22.dp else 14.dp,
                        shape = railShape,
                        spotColor = colors.glassShadow,
                        ambientColor = colors.glassShadow
                    )
                } else {
                    Modifier
                }
            )
            .liquidGlass(
                cornerRadius = 28.dp,
                topAlpha = if (colors.isDark) 0.38f else 0.54f,
                bottomAlpha = if (colors.isDark) 0.16f else 0.28f,
                borderAlpha = if (colors.isDark) 0.68f else 0.90f,
                tintColor = railTint,
                isLightTheme = !colors.isDark,
                shape = railShape,
                backdrop = appBackdrop,
                exportedBackdrop = if (useGlassExport) barGlassBackdrop else null,
                blurRadius = 12.dp,
                refractionHeight = 20.dp,
                refractionAmount = 26.dp,
                chromaticAberration = true,
                enableLens = true
            )
            .border(
                width = 1.dp,
                brush = specularRimBrush,
                shape = railShape
            )
            .verticalScroll(railScrollState)
            .padding(vertical = 10.dp, horizontal = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // 1. Crest Toggle Row (Logo / Expand / Collapse)
        val toggleNavMenuCd = if (isExpanded) {
            stringResource(R.string.nav_collapse_menu_cd)
        } else {
            stringResource(R.string.nav_expand_menu_cd)
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(44.dp)
                .clip(pillShape)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    role = Role.Button
                ) {
                    IzemHaptics.tick(context)
                    onToggleExpanded()
                }
                .semantics {
                    contentDescription = toggleNavMenuCd
                }
                .padding(horizontal = if (isExpanded) 8.dp else 0.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = if (isExpanded) Arrangement.SpaceBetween else Arrangement.Center
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier.graphicsLayer {
                        if (shouldSpinCrest) rotationZ = crestSpin
                    }
                ) {
                    IzemLogoBadge(size = 36.dp, accentColor = activeAccent)
                }
                if (isExpanded) {
                    Text(
                        text = "Izem",
                        color = colors.textPrimary,
                        fontFamily = sfProFont,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        letterSpacing = (-0.3).sp
                    )
                }
            }

            if (isExpanded) {
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(colors.surfaceSubtle),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ChevronLeft,
                        contentDescription = stringResource(R.string.nav_collapse_short_cd),
                        tint = colors.textPrimary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(8.dp))
        HorizontalDivider(
            color = colors.divider,
            modifier = Modifier.padding(horizontal = 6.dp)
        )
        Spacer(modifier = Modifier.height(8.dp))

        // 2. Vertical Navigation Destinations with Live Optical Refracted Pill
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .onSizeChanged { rowsContainerWidthPx = it.width }
                .then(
                    if (railScrollState.maxValue == 0) {
                        Modifier.pointerInput(sections.size, stepPx) {
                            var dragSteps = selectedIndex.toFloat()
                            detectVerticalDragGestures(
                                onDragStart = {
                                    dragSteps = pillMotion.position
                                    lastHapticIdx = dragSteps.roundToInt()
                                    pillMotion.startDrag()
                                },
                                onDragEnd = {
                                    val target = dragSteps.roundToInt().coerceIn(0, sections.size - 1)
                                    pillMotion.release(target)
                                    IzemHaptics.click(context)
                                    currentOnSectionSelected(sections[target])
                                },
                                onDragCancel = {
                                    pillMotion.release(selectedIndex)
                                },
                                onVerticalDrag = { change, dragAmount ->
                                    change.consume()
                                    dragSteps = (dragSteps + dragAmount / stepPx)
                                        .coerceIn(0f, (sections.size - 1).toFloat())
                                    val rounded = dragSteps.roundToInt()
                                    if (rounded != lastHapticIdx) {
                                        lastHapticIdx = rounded
                                        IzemHaptics.tick(context)
                                    }
                                    pillMotion.dragTo(dragSteps)
                                }
                            )
                        }
                    } else {
                        Modifier
                    }
                )
        ) {
            val restW = rowsContainerWidthPx.toFloat().coerceAtLeast(1f)
            val restH = itemHeightPx.coerceAtLeast(1f)
            val restSize = Size(restW, restH)
            val liftedSize = Size(restW + growWidthPx, restH + growHeightPx)
            val currentCenter = {
                Offset(
                    x = restW / 2f,
                    y = pillMotion.position * stepPx + restH / 2f
                )
            }

            // Flat pill underneath when resting
            if (pillMotion.isFlat) {
                FlatNavSelectionPill(
                    color = flatFillColor,
                    borderColor = flatBorderColor,
                    shape = pillShape,
                    modifier = Modifier.verticalPillPlacement(
                        center = currentCenter,
                        size = { restSize }
                    )
                )
            }

            // Actual destinations column, recorded so the lifted droplet refracts icons & labels cleanly
            val itemsModifier = if (useGlassExport) {
                Modifier.fillMaxWidth().layerBackdrop(navRowsBackdrop)
            } else {
                Modifier.fillMaxWidth()
            }

            Column(
                verticalArrangement = Arrangement.spacedBy(itemSpacing),
                modifier = itemsModifier
            ) {
                sections.forEach { section ->
                    val isSelected = section == currentSection
                    val iconTint by animateColorAsState(
                        targetValue = when {
                            isSelected && !colors.isDark -> Color(0xFF1A1713)
                            isSelected -> colors.oakLight
                            else -> colors.textSecondary
                        },
                        animationSpec = tween(180),
                        label = "NavIconTint"
                    )

                    val sectionLabel = section.localizedTitle()
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(itemHeight)
                            .clip(pillShape)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                role = Role.Tab
                            ) {
                                IzemHaptics.click(context)
                                onSectionSelected(section)
                            }
                            .semantics {
                                selected = isSelected
                                contentDescription = sectionLabel
                            }
                            .padding(horizontal = if (isExpanded) 12.dp else 0.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = if (isExpanded) Arrangement.Start else Arrangement.Center
                    ) {
                        Icon(
                            imageVector = getSectionIcon(section),
                            contentDescription = null,
                            tint = iconTint,
                            modifier = Modifier.size(21.dp)
                        )

                        if (isExpanded) {
                            Spacer(modifier = Modifier.width(12.dp))
                            Text(
                                text = section.localizedTitle(),
                                color = if (isSelected) {
                                    if (colors.isDark) colors.oakLight else Color(0xFF1A1713)
                                } else {
                                    colors.textPrimary
                                },
                                fontFamily = sfProFont,
                                fontSize = 13.5.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }

            // Lifted optical lens droplet drawn ABOVE the items during motion/drag
            if (!pillMotion.isFlat) {
                GlassNavSelectionPill(
                    motion = pillMotion,
                    fillColor = flatFillColor,
                    borderColor = flatBorderColor,
                    shape = pillShape,
                    barGlass = if (useGlassExport) barGlassBackdrop else null,
                    navRowsBackdrop = if (useGlassExport) navRowsBackdrop else null,
                    modifier = Modifier.verticalPillPlacement(
                        center = currentCenter,
                        size = { pillMotion.liveSize(restSize, liftedSize) }
                    )
                )
            }
        }

        // 3. Expanded Utility Bar: Search & Theme Mode Switcher
        if (isExpanded) {
            Spacer(modifier = Modifier.height(10.dp))
            HorizontalDivider(
                color = colors.divider,
                modifier = Modifier.padding(horizontal = 6.dp)
            )
            Spacer(modifier = Modifier.height(8.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clip(ContinuousSquircle(16.dp))
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                Color.White.copy(alpha = if (colors.isDark) 0.18f else 0.72f),
                                colors.surfaceSubtle.copy(alpha = 0.65f)
                            )
                        )
                    )
                    .border(
                        0.9.dp,
                        Color.White.copy(alpha = if (colors.isDark) 0.30f else 0.65f),
                        ContinuousSquircle(16.dp)
                    )
                    .clickable {
                        IzemHaptics.click(context)
                        onOpenSearch()
                    }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = izemStr(R.string.action_search),
                    tint = colors.textPrimary,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = izemStr(R.string.action_search),
                    color = colors.textPrimary,
                    fontFamily = sfProFont,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.SemiBold
                )
            }

            Spacer(modifier = Modifier.height(6.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(ContinuousSquircle(12.dp))
                    .background(colors.surfaceSubtle.copy(alpha = 0.55f))
                    .clickable {
                        IzemHaptics.tick(context)
                        onCycleAppearance()
                    }
                    .padding(horizontal = 12.dp, vertical = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = if (colors.isDark) Icons.Rounded.DarkMode else Icons.Rounded.LightMode,
                        contentDescription = stringResource(R.string.common_toggle_theme),
                        tint = colors.accentText,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = appearanceMode.label,
                        color = colors.textPrimary,
                        fontFamily = sfProFont,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }
    }
}

private fun getSectionIcon(section: NavSection): ImageVector = when (section) {
    NavSection.HOME -> Icons.Rounded.Home
    NavSection.ALBUMS -> Icons.Rounded.Album
    NavSection.TRACKS -> Icons.Rounded.MusicNote
    NavSection.YEARS -> Icons.Rounded.CalendarMonth
    NavSection.ARTISTS -> Icons.Rounded.Person
    NavSection.FAVORITES -> Icons.Rounded.Favorite
    NavSection.PLAYLISTS -> Icons.AutoMirrored.Rounded.QueueMusic
    NavSection.QUEUE -> Icons.AutoMirrored.Rounded.FormatListBulleted
    NavSection.SETTINGS -> Icons.Rounded.Tune
}

/**
 * Compacta barra de navegación inferior para orientación vertical en móviles:
 * sustituye el rail vertical flotante izquierdo por 5 destinos ergonómicos (>=48dp)
 * con acceso a secciones secundarias vía hoja modal inferior.
 */
@Composable
fun IzemPortraitBottomNavBar(
    currentSection: NavSection,
    onSectionSelected: (NavSection) -> Unit,
    onOpenMoreSheet: () -> Unit,
    activeAccent: Color,
    sfProFont: FontFamily,
    modifier: Modifier = Modifier
) {
    val colors = IzemTheme.colors
    val context = LocalContext.current
    val appBackdrop = LocalIzemAppBackdrop.current
    val railTint = remember(activeAccent, colors.isDark, colors.oakMid) {
        val wcagTint = computeWcagRailPalette(activeAccent, colors.isDark).containerTint
        lerp(colors.oakMid, wcagTint, 0.36f)
    }
    val shape = remember { ContinuousSquircle(24.dp) }
    val primaryTabs = remember {
        listOf(NavSection.HOME, NavSection.ALBUMS, NavSection.TRACKS, NavSection.FAVORITES)
    }
    val secondaryActive = currentSection !in primaryTabs

    Row(
        modifier = modifier
            .fillMaxWidth()
            .shadow(
                elevation = if (colors.isDark) 18.dp else 10.dp,
                shape = shape,
                spotColor = colors.glassShadow
            )
            .liquidGlass(
                cornerRadius = 24.dp,
                topAlpha = if (colors.isDark) 0.42f else 0.72f,
                bottomAlpha = if (colors.isDark) 0.24f else 0.48f,
                borderAlpha = if (colors.isDark) 0.38f else 0.72f,
                tintColor = railTint,
                isLightTheme = !colors.isDark,
                shape = shape,
                backdrop = appBackdrop,
                blurRadius = 10.dp,
                refractionHeight = 12.dp,
                refractionAmount = 16.dp
            )
            .padding(horizontal = 6.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically
    ) {
        primaryTabs.forEach { tab ->
            val selected = currentSection == tab
            PortraitNavTabItem(
                label = tab.localizedTitle(),
                icon = getSectionIcon(tab),
                selected = selected,
                accentColor = colors.accentText,
                activeContainer = colors.oakLight,
                textColor = if (selected) colors.textPrimary else colors.textSecondary,
                sfProFont = sfProFont,
                onClick = {
                    IzemHaptics.tick(context)
                    onSectionSelected(tab)
                },
                modifier = Modifier.weight(1f)
            )
        }

        PortraitNavTabItem(
            label = izemStr(R.string.nav_more),
            icon = Icons.Rounded.GridView,
            selected = secondaryActive,
            accentColor = colors.accentText,
            activeContainer = colors.oakLight,
            textColor = if (secondaryActive) colors.textPrimary else colors.textSecondary,
            sfProFont = sfProFont,
            onClick = {
                IzemHaptics.tick(context)
                onOpenMoreSheet()
            },
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun PortraitNavTabItem(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    accentColor: Color,
    activeContainer: Color,
    textColor: Color,
    sfProFont: FontFamily,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = IzemTheme.colors
    val itemShape = remember { ContinuousSquircle(16.dp) }
    Column(
        modifier = modifier
            .heightIn(min = 50.dp)
            .clip(itemShape)
            .background(if (selected) activeContainer.copy(alpha = if (colors.isDark) 0.24f else 0.65f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp, horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (selected) accentColor else textColor,
            modifier = Modifier.size(20.dp)
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = label,
            color = if (selected) colors.textPrimary else textColor,
            fontFamily = sfProFont,
            fontSize = 10.5.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Menú desplegable inferior Material 3 para destinos secundarios (Ecualizador, Listas, Artistas,
 * Años, Cola, Ajustes, Búsqueda y Apariencia) en móvil vertical.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IzemSecondaryDrawerSheet(
    visible: Boolean,
    currentSection: NavSection,
    appearanceMode: IzemAppearanceMode,
    sfProFont: FontFamily,
    onDismiss: () -> Unit,
    onSelectSection: (NavSection) -> Unit,
    onOpenEqualizer: () -> Unit,
    onOpenSearch: () -> Unit,
    onCycleAppearance: () -> Unit
) {
    if (!visible) return
    val colors = IzemTheme.colors
    val context = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = colors.surface,
        contentColor = colors.textPrimary
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = stringResource(R.string.nav_explore_tools),
                color = colors.textPrimary,
                fontFamily = sfProFont,
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(bottom = 4.dp)
            )

            // Acciones rápidas: Búsqueda + Tema
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 52.dp)
                        .clip(ContinuousSquircle(16.dp))
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    Color.White.copy(alpha = if (colors.isDark) 0.18f else 0.72f),
                                    colors.surfaceElevated.copy(alpha = 0.85f)
                                )
                            )
                        )
                        .border(
                            0.9.dp,
                            Color.White.copy(alpha = if (colors.isDark) 0.30f else 0.65f),
                            ContinuousSquircle(16.dp)
                        )
                        .clickable {
                            IzemHaptics.tick(context)
                            onDismiss()
                            onOpenSearch()
                        }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Rounded.Search, null, tint = colors.accentText, modifier = Modifier.size(22.dp))
                    Text(izemStr(R.string.action_search), color = colors.textPrimary, fontFamily = sfProFont, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
                }

                Row(
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 48.dp)
                        .clip(ContinuousSquircle(14.dp))
                        .background(colors.surfaceElevated)
                        .clickable {
                            IzemHaptics.tick(context)
                            onCycleAppearance()
                        }
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = if (colors.isDark) Icons.Rounded.DarkMode else Icons.Rounded.LightMode,
                        contentDescription = null,
                        tint = colors.accentText,
                        modifier = Modifier.size(19.dp)
                    )
                    Text(
                        text = appearanceMode.label,
                        color = colors.textPrimary,
                        fontFamily = sfProFont,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            // Ecualizador y Studio Audio directo
            DrawerMenuRow(
                title = "Ecualizador y Studio DSP",
                icon = Icons.Rounded.Equalizer,
                selected = false,
                sfProFont = sfProFont,
                onClick = {
                    IzemHaptics.click(context)
                    onDismiss()
                    onOpenEqualizer()
                }
            )

            val secondarySections = remember {
                listOf(
                    NavSection.PLAYLISTS,
                    NavSection.ARTISTS,
                    NavSection.YEARS,
                    NavSection.QUEUE,
                    NavSection.SETTINGS
                )
            }
            secondarySections.forEach { sec ->
                DrawerMenuRow(
                    title = if (sec == NavSection.PLAYLISTS) "Listas (Playlists)" else sec.title,
                    icon = getSectionIcon(sec),
                    selected = currentSection == sec,
                    sfProFont = sfProFont,
                    onClick = {
                        IzemHaptics.tick(context)
                        onSelectSection(sec)
                        onDismiss()
                    }
                )
            }

            Spacer(modifier = Modifier.height(10.dp))
        }
    }
}

@Composable
private fun DrawerMenuRow(
    title: String,
    icon: ImageVector,
    selected: Boolean,
    sfProFont: FontFamily,
    onClick: () -> Unit
) {
    val colors = IzemTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(ContinuousSquircle(14.dp))
            .background(if (selected) colors.accent.copy(alpha = 0.16f) else colors.surfaceSubtle.copy(alpha = 0.45f))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (selected) colors.accentText else colors.textPrimary,
            modifier = Modifier.size(21.dp)
        )
        Text(
            text = title,
            color = if (selected) colors.accentText else colors.textPrimary,
            fontFamily = sfProFont,
            fontSize = 15.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
        )
    }
}
