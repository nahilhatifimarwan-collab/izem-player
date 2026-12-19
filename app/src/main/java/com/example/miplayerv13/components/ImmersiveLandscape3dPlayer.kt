package com.example.miplayerv13.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.SweepGradient
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.rememberAsyncImagePainter
import com.example.miplayerv13.R
import com.example.miplayerv13.data.rememberResolvedAlbumArt
import com.example.miplayerv13.database.TrackEntity
import com.example.miplayerv13.screens.NavSection
import com.example.miplayerv13.ui.liquidglass.ContinuousSquircle
import com.example.miplayerv13.ui.theme.IzemTheme
import com.example.miplayerv13.utils.IzemHaptics
import com.example.miplayerv13.utils.formatTime
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot

// =========================================================================================
// CONSTANTES CALIBRABLES AL PÍXEL PARA EL ESCENARIO 3D (turntable_3d_base + turntable_3d_tonearm)
// Medidas normalizadas [0f..1f] relativas a turntable_3d_base.png (1024x576) y
// turntable_3d_tonearm.png (1024x1024).
// =========================================================================================
private const val SCENE_3D_BASE_W = 1024f
private const val SCENE_3D_BASE_H = 576f

// Recorte útil del viewport sobre turntable_3d_base para enmarcar soporte 1:1 y plato sin cortes
private const val SCENE_3D_CROP_LEFT = 0.340f
private const val SCENE_3D_CROP_TOP = 0.110f
private const val SCENE_3D_CROP_RIGHT = 1.000f
private const val SCENE_3D_CROP_BOTTOM = 0.975f

// 4 vértices en perspectiva del soporte trasero de madera (orden: TL, TR, BR, BL)
private const val STAND_3D_TL_X = 382f / SCENE_3D_BASE_W
private const val STAND_3D_TL_Y = 186f / SCENE_3D_BASE_H
private const val STAND_3D_TR_X = 553f / SCENE_3D_BASE_W
private const val STAND_3D_TR_Y = 106f / SCENE_3D_BASE_H
private const val STAND_3D_BR_X = 597f / SCENE_3D_BASE_W
private const val STAND_3D_BR_Y = 216f / SCENE_3D_BASE_H
private const val STAND_3D_BL_X = 426f / SCENE_3D_BASE_W
private const val STAND_3D_BL_Y = 296f / SCENE_3D_BASE_H

// Elipse calibrada del plato metálico/vinilo giratorio y eje central (spindle)
private const val PLATTER_3D_CENTER_X = 729f / SCENE_3D_BASE_W
private const val PLATTER_3D_CENTER_Y = 292.5f / SCENE_3D_BASE_H
private const val PLATTER_3D_RX = 160f / SCENE_3D_BASE_W
private const val PLATTER_3D_RY = 97f / SCENE_3D_BASE_H
private const val PLATTER_3D_LABEL_RATIO = 0.35f
private const val SPINDLE_3D_CENTER_X = 730.5f / SCENE_3D_BASE_W
private const val SPINDLE_3D_CENTER_Y = 285f / SCENE_3D_BASE_H

// Anclaje sobre la base metálica de turntable_3d_base + pivote del cardán dentro de turntable_3d_tonearm
private const val ARM_3D_MOUNT_X = 685f / SCENE_3D_BASE_W
private const val ARM_3D_MOUNT_Y = 192f / SCENE_3D_BASE_H
private const val ARM_3D_PIVOT_X = 715f / 1024f
private const val ARM_3D_PIVOT_Y = 346f / 1024f
private const val ARM_3D_WIDTH_RATIO = 0.285f
private const val ARM_3D_REST_DEG = 6f
private const val ARM_3D_PLAY_START_DEG = -16f
private const val ARM_3D_PLAY_END_DEG = -32f

/**
 * BLOQUE 4: Modo Horizontal Inmersivo 3D Dinámico (Landscape — para todas las canciones).
 *
 * Columna izquierda (~42%):
 * - Barra lateral minimalista vertical pegada al borde izquierdo (Inicio, Música, Ajustes)
 * - Encabezado con título + metadatos (Artista · Año · Formato/Calidad)
 * - Carátula cuadrada fundida en degradado hacia las siguientes 3 pistas
 * - Tarjeta translúcida inferior con scrubber brillante (`tnum`) y controles completos
 *
 * Columna derecha (~58%):
 * - Escenario 3D interactivo usando `turntable_3d_base`, portada en soporte (`Matrix.setPolyToPoly`),
 *   vinilo y galleta girando en inclinación perspectiva a 33⅓ RPM con inercia, brillo fijo y
 *   `turntable_3d_tonearm` animado en capa superior.
 */
@Composable
fun ImmersiveLandscape3dPlayer(
    currentTrack: TrackEntity?,
    albumArtUrl: String?,
    trackTitle: String,
    trackArtist: String,
    trackAlbum: String,
    trackYear: String,
    trackFormat: String,
    trackBitDepth: Int,
    trackSampleRateHz: Int,
    isPlaying: Boolean,
    isVisible: Boolean,
    isLyricsVisible: Boolean = false,
    lyricsContent: (@Composable () -> Unit)? = null,
    positionProvider: () -> Long,
    durationProvider: () -> Long,
    isFavorite: Boolean,
    isShuffleEnabled: Boolean,
    isRepeatOne: Boolean,
    upcomingQueue: List<TrackEntity>,
    sfProFont: FontFamily,
    onTogglePlay: () -> Unit,
    onPreviousTrack: () -> Unit,
    onNextTrack: () -> Unit,
    onSeekTo: (Float) -> Unit,
    onToggleFavorite: () -> Unit,
    onToggleShuffle: () -> Unit,
    onToggleRepeat: () -> Unit,
    onToggleLyrics: () -> Unit,
    onPlayQueueTrack: (TrackEntity) -> Unit,
    onNavigateSection: (NavSection) -> Unit,
    modifier: Modifier = Modifier
) {
    @Suppress("UNUSED_VARIABLE")
    val unusedBitDepth = trackBitDepth
    @Suppress("UNUSED_VARIABLE")
    val unusedSampleRate = trackSampleRateHz
    @Suppress("UNUSED_VARIABLE")
    val unusedQueue = upcomingQueue
    @Suppress("UNUSED_VARIABLE")
    val unusedPlayQueue = onPlayQueueTrack

    val context = LocalContext.current
    val colors = IzemTheme.colors
    val reduceMotion = rememberSystemReduceMotion()
    val effectiveAlbumArt = rememberResolvedAlbumArt(albumArtUrl, currentTrack?.uri)
    val blurredLyricsCover = rememberPreBlurredCoverBitmap(
        albumArtUri = if (isLyricsVisible) effectiveAlbumArt else null,
        targetSizePx = 200,
        blurRadius = 22
    )

    // 1. Sistema de color dinámico global (animado suavemente ~500ms al cambiar de canción)
    var extractedPalette by remember {
        mutableStateOf(
            NuvioAtmosphericPalette(
                vibrantAccent = Color(0xFFD9872E),
                secondaryTint = Color(0xFF9C794D),
                deepAtmosphere = Color(0xFF14110E)
            )
        )
    }

    LaunchedEffect(effectiveAlbumArt) {
        extractedPalette = withContext(Dispatchers.IO) {
            extractNuvioPaletteFromArt(context, effectiveAlbumArt)
        }
    }

    val colorAnimSpec = remember { tween<Color>(durationMillis = 500, easing = FastOutSlowInEasing) }
    val rawAccent by animateColorAsState(extractedPalette.vibrantAccent, colorAnimSpec, label = "L3dAccent")
    val railPalette = remember(rawAccent, colors.isDark) {
        computeWcagRailPalette(rawAccent, colors.isDark)
    }
    val bgTopTarget = if (colors.isDark) {
        lerp(extractedPalette.deepAtmosphere, rawAccent, 0.22f)
    } else {
        lerp(colors.background, rawAccent, 0.14f)
    }
    val bgBottomTarget = if (colors.isDark) {
        Color(0xFF090A0E)
    } else {
        lerp(colors.background, Color(0xFFEAE0CF), 0.35f)
    }
    val animatedBgTop by animateColorAsState(bgTopTarget, colorAnimSpec, label = "L3dBgTop")
    val animatedBgBottom by animateColorAsState(bgBottomTarget, colorAnimSpec, label = "L3dBgBottom")
    val animatedSidebarTint by animateColorAsState(railPalette.containerTint, colorAnimSpec, label = "L3dSidebar")
    val animatedControlsTint by animateColorAsState(
        lerp(railPalette.containerBottomTint, rawAccent, 0.16f),
        colorAnimSpec,
        label = "L3dControls"
    )
    val animatedSliderGlow by animateColorAsState(rawAccent, colorAnimSpec, label = "L3dGlow")

    val primaryInk = if (colors.isDark) Color(0xFFF6F5F1) else Color(0xFF171411)
    val secondaryInk = if (colors.isDark) Color(0xFFCDC6BA) else Color(0xFF4D4235)

    // 2. Física unificada a 60 FPS para vinilo (33 1/3 RPM + inercia) y brazo 3D
    val platterAngleState = remember { mutableFloatStateOf(0f) }
    val angularVelState = remember { mutableFloatStateOf(0f) }
    val tonearmEngagementState = remember { mutableFloatStateOf(if (isPlaying) 1f else 0f) }

    val playingState by rememberUpdatedState(isPlaying)
    val visibleState by rememberUpdatedState(isVisible)
    val reduceMotionState by rememberUpdatedState(reduceMotion)

    LaunchedEffect(Unit) {
        while (true) {
            val targetArm = if (playingState) 1f else 0f
            val isSettled = !visibleState ||
                (!playingState && angularVelState.floatValue <= 0.1f && abs(targetArm - tonearmEngagementState.floatValue) <= 0.002f)
            if (isSettled) {
                if (!playingState) {
                    angularVelState.floatValue = 0f
                    tonearmEngagementState.floatValue = 0f
                } else {
                    tonearmEngagementState.floatValue = 1f
                }
                snapshotFlow {
                    visibleState && (
                        (playingState && !reduceMotionState) ||
                            angularVelState.floatValue > 0.1f ||
                            abs((if (playingState) 1f else 0f) - tonearmEngagementState.floatValue) > 0.002f
                        )
                }.first { it }
            }

            var lastNs = withFrameNanos { it }
            while (visibleState) {
                val armTgt = if (playingState) 1f else 0f
                val need = (playingState && !reduceMotionState) ||
                    angularVelState.floatValue > 0.1f ||
                    abs(armTgt - tonearmEngagementState.floatValue) > 0.002f
                if (!need) break

                withFrameNanos { nowNs ->
                    val dt = ((nowNs - lastNs) / 1_000_000_000f).coerceIn(0f, 0.05f)
                    lastNs = nowNs

                    val targetOmega = if (playingState && !reduceMotionState) 200f else 0f
                    val spinK = if (playingState) 4.6f else 3.1f
                    angularVelState.floatValue += (targetOmega - angularVelState.floatValue) * (1f - exp(-spinK * dt))
                    if (angularVelState.floatValue > 0.1f) {
                        platterAngleState.floatValue = (platterAngleState.floatValue + angularVelState.floatValue * dt) % 360f
                    } else if (!playingState) {
                        angularVelState.floatValue = 0f
                    }

                    val armK = if (reduceMotionState) 20f else 7.8f
                    tonearmEngagementState.floatValue += (armTgt - tonearmEngagementState.floatValue) * (1f - exp(-armK * dt))
                    if (abs(armTgt - tonearmEngagementState.floatValue) <= 0.002f) {
                        tonearmEngagementState.floatValue = armTgt
                    }
                }
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(animatedBgTop, animatedBgBottom)))
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // COLUMNA IZQUIERDA (~42%): Sidebar minimalista + Metadata + Cover -> 3 próximas + Controles
            Row(
                modifier = Modifier
                    .weight(0.42f)
                    .fillMaxHeight(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Barra lateral minimalista vertical pegada al borde izquierdo (Liquid Glass más gordita y brillante)
                val railGlassShape = remember { ContinuousSquircle(26.dp) }
                val railRimBrush = remember(colors.isDark) {
                    Brush.linearGradient(
                        listOf(
                            Color.White.copy(alpha = if (colors.isDark) 0.56f else 0.90f),
                            Color.White.copy(alpha = if (colors.isDark) 0.14f else 0.36f),
                            Color.White.copy(alpha = if (colors.isDark) 0.32f else 0.68f)
                        )
                    )
                }
                Column(
                    modifier = Modifier
                        .width(58.dp)
                        .fillMaxHeight()
                        .shadow(if (colors.isDark) 18.dp else 10.dp, railGlassShape, spotColor = Color.Black.copy(alpha = 0.28f))
                        .clip(railGlassShape)
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    lerp(animatedSidebarTint, Color.White, if (colors.isDark) 0.20f else 0.45f)
                                        .copy(alpha = if (colors.isDark) 0.78f else 0.90f),
                                    animatedSidebarTint.copy(alpha = if (colors.isDark) 0.64f else 0.80f)
                                )
                            )
                        )
                        .border(1.dp, railRimBrush, railGlassShape)
                        .padding(vertical = 10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Sidebar3dIconItem(
                            icon = Icons.Rounded.Home,
                            label = "Inicio",
                            ink = railPalette.primaryInk,
                            onClick = { onNavigateSection(NavSection.HOME) }
                        )
                        Sidebar3dIconItem(
                            icon = Icons.Rounded.LibraryMusic,
                            label = "Música",
                            ink = railPalette.primaryInk,
                            onClick = { onNavigateSection(NavSection.TRACKS) }
                        )
                        Sidebar3dIconItem(
                            icon = Icons.Rounded.Settings,
                            label = "Ajustes",
                            ink = railPalette.primaryInk,
                            onClick = { onNavigateSection(NavSection.SETTINGS) }
                        )
                    }

                    Sidebar3dIconItem(
                        icon = Icons.Rounded.Lyrics,
                        label = "Letras",
                        ink = if (isLyricsVisible) rawAccent else railPalette.primaryInk,
                        onClick = onToggleLyrics
                    )
                }

                // Contenido principal izquierdo
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    // 1. Encabezado limpio sobre la portada: SOLO Artista · Álbum · Año · Formato
                    val coverMetaLine = remember(trackArtist, trackAlbum, trackYear, trackFormat) {
                        formatCoverMetaLine(trackArtist, trackAlbum, trackYear, trackFormat)
                    }
                    Text(
                        text = coverMetaLine,
                        color = secondaryInk,
                        fontFamily = sfProFont,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 2.dp, vertical = 2.dp)
                    )

                    Spacer(modifier = Modifier.height(6.dp))

                    // 2. ÚNICAMENTE la carátula 1:1 limpia (sin cola ni texto encima), o letras con blur fuerte al abrir
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .aspectRatio(1f, matchHeightConstraintsFirst = true)
                                .shadow(16.dp, ContinuousSquircle(18.dp), spotColor = Color.Black.copy(alpha = 0.42f))
                                .clip(ContinuousSquircle(18.dp))
                                .background(animatedControlsTint.copy(alpha = 0.55f))
                                .border(0.85.dp, Color.White.copy(alpha = 0.22f), ContinuousSquircle(18.dp))
                                .then(
                                    if (!isLyricsVisible) {
                                        Modifier.clickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = null
                                        ) {
                                            IzemHaptics.tick(context)
                                            onToggleLyrics()
                                        }
                                    } else {
                                        Modifier
                                    }
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            Crossfade(
                                targetState = effectiveAlbumArt,
                                animationSpec = tween(420),
                                label = "LandscapeLeftCoverFade"
                            ) { art ->
                                if (art != null) {
                                    Image(
                                        painter = rememberAsyncImagePainter(art),
                                        contentDescription = trackTitle,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                } else {
                                    Box(
                                        modifier = Modifier.fillMaxSize(),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Album,
                                            contentDescription = null,
                                            tint = secondaryInk.copy(alpha = 0.6f),
                                            modifier = Modifier.size(48.dp)
                                        )
                                    }
                                }
                            }

                            // Overlay de letras cubriendo la portada con un blur fuerte
                            androidx.compose.animation.AnimatedVisibility(
                                visible = isLyricsVisible && lyricsContent != null,
                                enter = fadeIn(tween(240)),
                                exit = fadeOut(tween(180)),
                                modifier = Modifier.fillMaxSize()
                            ) {
                                Box(modifier = Modifier.fillMaxSize()) {
                                    if (blurredLyricsCover != null) {
                                        Image(
                                            bitmap = blurredLyricsCover,
                                            contentDescription = null,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .graphicsLayer {
                                                    scaleX = 1.12f
                                                    scaleY = 1.12f
                                                }
                                        )
                                    } else {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .background(
                                                    Brush.verticalGradient(
                                                        listOf(rawAccent.copy(alpha = 0.45f), Color(0xFF12100E))
                                                    )
                                                )
                                        )
                                    }
                                    Box(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .background(
                                                Brush.verticalGradient(
                                                    listOf(
                                                        Color(0xFF0C0A08).copy(alpha = 0.56f),
                                                        Color(0xFF100E0C).copy(alpha = 0.46f),
                                                        Color(0xFF0A0908).copy(alpha = 0.64f)
                                                    )
                                                )
                                            )
                                    )
                                    lyricsContent?.invoke()
                                }
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    // 3. Tarjeta flotante translúcida inferior: título + barra brillante + Shuffle, Prev, Play, Next, Repeat, Fav
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(ContinuousSquircle(20.dp))
                            .background(animatedControlsTint.copy(alpha = if (colors.isDark) 0.72f else 0.84f))
                            .border(0.8.dp, Color.White.copy(alpha = if (colors.isDark) 0.16f else 0.45f), ContinuousSquircle(20.dp))
                            .padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        Text(
                            text = trackTitle.ifBlank { "Sin reproducción" },
                            color = primaryInk,
                            fontFamily = sfProFont,
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-0.2).sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Glowing3dProgressBar(
                            positionProvider = positionProvider,
                            durationProvider = durationProvider,
                            glowAccent = animatedSliderGlow,
                            primaryInk = primaryInk,
                            secondaryInk = secondaryInk,
                            sfProFont = sfProFont,
                            onSeekTo = onSeekTo
                        )

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Control3dIconBtn(
                                active = isShuffleEnabled,
                                accent = animatedSliderGlow,
                                ink = secondaryInk,
                                onClick = {
                                    IzemHaptics.tick(context)
                                    onToggleShuffle()
                                }
                            ) { tint ->
                                Icon(Icons.Rounded.Shuffle, "Aleatorio", tint = tint, modifier = Modifier.size(18.dp))
                            }

                            Control3dIconBtn(
                                active = false,
                                accent = animatedSliderGlow,
                                ink = primaryInk,
                                onClick = {
                                    IzemHaptics.tick(context)
                                    onPreviousTrack()
                                }
                            ) { tint ->
                                Icon(Icons.Rounded.SkipPrevious, "Anterior", tint = tint, modifier = Modifier.size(22.dp))
                            }

                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .shadow(8.dp, CircleShape, spotColor = animatedSliderGlow.copy(alpha = 0.45f))
                                    .clip(CircleShape)
                                    .background(primaryInk)
                                    .appleSpringInteractive(enabled = !reduceMotion) {
                                        IzemHaptics.click(context)
                                        onTogglePlay()
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                    contentDescription = if (isPlaying) "Pausar" else "Reproducir",
                                    tint = animatedBgBottom,
                                    modifier = Modifier.size(24.dp)
                                )
                            }

                            Control3dIconBtn(
                                active = false,
                                accent = animatedSliderGlow,
                                ink = primaryInk,
                                onClick = {
                                    IzemHaptics.tick(context)
                                    onNextTrack()
                                }
                            ) { tint ->
                                Icon(Icons.Rounded.SkipNext, "Siguiente", tint = tint, modifier = Modifier.size(22.dp))
                            }

                            Control3dIconBtn(
                                active = isRepeatOne,
                                accent = animatedSliderGlow,
                                ink = secondaryInk,
                                onClick = {
                                    IzemHaptics.tick(context)
                                    onToggleRepeat()
                                }
                            ) { tint ->
                                Icon(
                                    imageVector = if (isRepeatOne) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                                    contentDescription = "Repetir",
                                    tint = tint,
                                    modifier = Modifier.size(18.dp)
                                )
                            }

                            Control3dIconBtn(
                                active = isFavorite,
                                accent = Color(0xFFE11D48),
                                ink = secondaryInk,
                                onClick = {
                                    IzemHaptics.click(context)
                                    onToggleFavorite()
                                }
                            ) { tint ->
                                Icon(
                                    imageVector = if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                    contentDescription = "Favorito",
                                    tint = tint,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.width(8.dp))

            // COLUMNA DERECHA (~58%): Escenario 3D interactivo fotorrealista por capas
            Turntable3dInteractiveStage(
                albumArtUri = effectiveAlbumArt,
                isPlaying = isPlaying,
                platterAngleState = platterAngleState,
                tonearmEngagementState = tonearmEngagementState,
                positionProvider = positionProvider,
                durationProvider = durationProvider,
                onTogglePlay = {
                    IzemHaptics.click(context)
                    onTogglePlay()
                },
                modifier = Modifier
                    .weight(0.58f)
                    .fillMaxHeight()
            )
        }
    }
}

@Composable
internal fun Sidebar3dIconItem(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    ink: Color,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .sizeIn(minWidth = 48.dp, minHeight = 48.dp)
            .clip(ContinuousSquircle(14.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 6.dp, horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(icon, contentDescription = label, tint = ink, modifier = Modifier.size(19.dp))
        Text(
            text = label,
            color = ink.copy(alpha = 0.85f),
            fontSize = 8.5.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1
        )
    }
}

@Composable
internal fun Control3dIconBtn(
    active: Boolean,
    accent: Color,
    ink: Color,
    onClick: () -> Unit,
    iconContent: @Composable (Color) -> Unit
) {
    Box(
        modifier = Modifier
            .size(38.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        iconContent(if (active) accent else ink)
    }
}

@Composable
internal fun Glowing3dProgressBar(
    positionProvider: () -> Long,
    durationProvider: () -> Long,
    glowAccent: Color,
    primaryInk: Color,
    secondaryInk: Color,
    sfProFont: FontFamily,
    onSeekTo: (Float) -> Unit
) {
    val context = LocalContext.current
    val currentOnSeek by rememberUpdatedState(onSeekTo)
    val currentPositionProvider by rememberUpdatedState(positionProvider)
    val currentDurationProvider by rememberUpdatedState(durationProvider)
    var isDragging by remember { mutableStateOf(false) }
    val dragFracState = remember { mutableFloatStateOf(0f) }

    val displayedSec by remember {
        derivedStateOf {
            val dur = currentDurationProvider()
            if (isDragging && dur > 0L) ((dragFracState.floatValue * dur).toLong() / 1000L).coerceAtLeast(0L)
            else (currentPositionProvider() / 1000L).coerceAtLeast(0L)
        }
    }
    val totalSec by remember {
        derivedStateOf { (currentDurationProvider() / 1000L).coerceAtLeast(0L) }
    }

    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(26.dp)
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val durMs = currentDurationProvider()
                        if (durMs > 0L && size.width > 0) {
                            try {
                                var next = (down.position.x / size.width).coerceIn(0f, 1f)
                                dragFracState.floatValue = next
                                isDragging = true
                                IzemHaptics.tick(context)
                                var lastEmit = System.currentTimeMillis()
                                currentOnSeek(next)
                                val pid = down.id
                                while (true) {
                                    val ev = awaitPointerEvent()
                                    val ch = ev.changes.firstOrNull { it.id == pid } ?: break
                                    if (!ch.pressed) break
                                    next = (ch.position.x / size.width).coerceIn(0f, 1f)
                                    dragFracState.floatValue = next
                                    val now = System.currentTimeMillis()
                                    if (now - lastEmit >= 95L) {
                                        lastEmit = now
                                        currentOnSeek(next)
                                    }
                                    ch.consume()
                                }
                                currentOnSeek(dragFracState.floatValue)
                            } finally {
                                isDragging = false
                            }
                        }
                    }
                }
        ) {
            val dur = currentDurationProvider()
            val pos = currentPositionProvider()
            val prog = if (isDragging) dragFracState.floatValue else if (dur > 0L) (pos.toFloat() / dur).coerceIn(0f, 1f) else 0f

            val h = if (isDragging) 6.dp.toPx() else 4.dp.toPx()
            val cy = size.height / 2f
            val cr = CornerRadius(h / 2f, h / 2f)

            drawRoundRect(
                color = primaryInk.copy(alpha = 0.18f),
                topLeft = Offset(0f, cy - h / 2f),
                size = Size(size.width, h),
                cornerRadius = cr
            )
            val fillW = (size.width * prog).coerceIn(0f, size.width)
            // Soft outer halo glow
            drawRoundRect(
                color = glowAccent.copy(alpha = 0.34f),
                topLeft = Offset(0f, cy - h * 0.9f),
                size = Size(fillW, h * 1.8f),
                cornerRadius = cr
            )
            drawRoundRect(
                color = glowAccent,
                topLeft = Offset(0f, cy - h / 2f),
                size = Size(fillW, h),
                cornerRadius = cr
            )
            if (dur > 0L) {
                val r = if (isDragging) 6.5.dp.toPx() else 5.dp.toPx()
                val cx = fillW.coerceIn(r, (size.width - r).coerceAtLeast(r))
                drawCircle(color = primaryInk, radius = r, center = Offset(cx, cy))
                drawCircle(color = glowAccent, radius = r, center = Offset(cx, cy), style = Stroke(1.4.dp.toPx()))
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = (displayedSec * 1000L).formatTime(),
                color = secondaryInk,
                fontFamily = sfProFont,
                fontSize = 10.5.sp,
                style = TextStyle(fontFeatureSettings = "tnum")
            )
            val remSec = (totalSec - displayedSec).coerceAtLeast(0L)
            Text(
                text = "-${(remSec * 1000L).formatTime()}",
                color = secondaryInk,
                fontFamily = sfProFont,
                fontSize = 10.5.sp,
                style = TextStyle(fontFeatureSettings = "tnum")
            )
        }
    }
}

private data class Prebaked3dStage(
    val stageW: Int,
    val stageH: Int,
    val sceneScale: Float,
    val baseAndStandBmp: Bitmap,
    val platterOverlayBmp: Bitmap,
    val vinylAndLabelBmp: Bitmap,
    val platterCx: Float,
    val platterCy: Float,
    val platterRx: Float,
    val platterRy: Float,
    val armMountX: Float,
    val armMountY: Float,
    val armPivotPxX: Float,
    val armPivotPxY: Float,
    val scaledArmBmp: Bitmap?,
    val armShadowBmp: Bitmap?
) {
    fun recycleAll() {
        runCatching { if (!baseAndStandBmp.isRecycled) baseAndStandBmp.recycle() }
        runCatching { if (!platterOverlayBmp.isRecycled) platterOverlayBmp.recycle() }
        runCatching { if (!vinylAndLabelBmp.isRecycled) vinylAndLabelBmp.recycle() }
        runCatching { scaledArmBmp?.let { if (!it.isRecycled) it.recycle() } }
        runCatching { armShadowBmp?.let { if (!it.isRecycled) it.recycle() } }
    }
}

/**
 * Escenario 3D interactivo por capas pre-compuesto en caché a 60 FPS reales:
 * cero clipPath, cero shaders por frame y cero asignaciones dentro del ciclo draw.
 * Incluye cálculo exacto 1:1 en perspectiva para la funda apoyada en el soporte de madera.
 */
@Composable
internal fun Turntable3dInteractiveStage(
    albumArtUri: String?,
    isPlaying: Boolean,
    platterAngleState: MutableFloatState,
    tonearmEngagementState: MutableFloatState,
    positionProvider: () -> Long,
    durationProvider: () -> Long,
    onTogglePlay: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val glassCaps = com.example.miplayerv13.ui.liquidglass.LocalIzemGlassCapabilities.current
    val isEcoLowEnd = glassCaps.effectiveProfile == com.example.miplayerv13.ui.liquidglass.IzemPerformanceProfile.ECO ||
        glassCaps.isLowEndDevice
    var stageSize by remember { mutableStateOf(IntSize.Zero) }

    // Decodificar una sola vez en Dispatchers.IO los assets PNG 3D (con muestreo ligero en gama baja)
    var baseBmp by remember { mutableStateOf<Bitmap?>(null) }
    var tonearm3dBmp by remember { mutableStateOf<Bitmap?>(null) }
    var vinylBmp by remember { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(context, isEcoLowEnd) {
        val loaded = withContext(Dispatchers.IO) {
            val sceneSample = if (isEcoLowEnd) 2 else 1
            Triple(
                BitmapFactory.decodeResource(
                    context.resources,
                    R.drawable.turntable_3d_base,
                    BitmapFactory.Options().apply { inSampleSize = sceneSample }
                ),
                BitmapFactory.decodeResource(
                    context.resources,
                    R.drawable.turntable_3d_tonearm,
                    BitmapFactory.Options().apply { inSampleSize = sceneSample }
                ),
                BitmapFactory.decodeResource(
                    context.resources,
                    R.drawable.vinyl_disc,
                    BitmapFactory.Options().apply { inSampleSize = if (isEcoLowEnd) 4 else 2 }
                )
            )
        }
        val prevBase = baseBmp
        val prevArm = tonearm3dBmp
        val prevVinyl = vinylBmp
        baseBmp = loaded.first
        tonearm3dBmp = loaded.second
        vinylBmp = loaded.third
        withFrameNanos { }
        runCatching { if (prevBase != null && prevBase !== loaded.first && !prevBase.isRecycled) prevBase.recycle() }
        runCatching { if (prevArm != null && prevArm !== loaded.second && !prevArm.isRecycled) prevArm.recycle() }
        runCatching { if (prevVinyl != null && prevVinyl !== loaded.third && !prevVinyl.isRecycled) prevVinyl.recycle() }
    }

    var standCoverBmp by remember { mutableStateOf<Bitmap?>(null) }
    var circleLabelBmp by remember { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(albumArtUri, isEcoLowEnd) {
        val (nextCover, nextLabel) = withContext(Dispatchers.Default) {
            val loaded = decodeScaledAlbumBitmap(context, albumArtUri, targetMaxPx = if (isEcoLowEnd) 256 else 420)
            val label = loaded?.let { createCircularCroppedBitmap(it) }
            loaded to label
        }
        val prevCover = standCoverBmp
        val prevLabel = circleLabelBmp
        standCoverBmp = nextCover
        circleLabelBmp = nextLabel
        withFrameNanos { }
        runCatching { if (prevCover != null && prevCover !== nextCover && !prevCover.isRecycled) prevCover.recycle() }
        runCatching { if (prevLabel != null && prevLabel !== nextLabel && !prevLabel.isRecycled) prevLabel.recycle() }
    }

    // Pre-hornear las capas estáticas (base + carátula en soporte + overlay fijo + disco+galleta + brazo escalado+sombra)
    var bakedStage by remember { mutableStateOf<Prebaked3dStage?>(null) }

    DisposableEffect(Unit) {
        onDispose {
            bakedStage?.recycleAll()
            bakedStage = null
            runCatching { standCoverBmp?.let { if (!it.isRecycled) it.recycle() } }
            standCoverBmp = null
            runCatching { circleLabelBmp?.let { if (!it.isRecycled) it.recycle() } }
            circleLabelBmp = null
            runCatching { baseBmp?.let { if (!it.isRecycled) it.recycle() } }
            baseBmp = null
            runCatching { tonearm3dBmp?.let { if (!it.isRecycled) it.recycle() } }
            tonearm3dBmp = null
            runCatching { vinylBmp?.let { if (!it.isRecycled) it.recycle() } }
            vinylBmp = null
        }
    }

    LaunchedEffect(stageSize, baseBmp, vinylBmp, tonearm3dBmp, standCoverBmp, circleLabelBmp) {
        val w = stageSize.width
        val h = stageSize.height
        val bBase = baseBmp?.takeIf { !it.isRecycled } ?: return@LaunchedEffect
        val bVinyl = vinylBmp?.takeIf { !it.isRecycled } ?: return@LaunchedEffect
        if (w < 64 || h < 64) return@LaunchedEffect

        val nextStage = withContext(Dispatchers.Default) {
            val cropW = (SCENE_3D_CROP_RIGHT - SCENE_3D_CROP_LEFT) * SCENE_3D_BASE_W
            val cropH = (SCENE_3D_CROP_BOTTOM - SCENE_3D_CROP_TOP) * SCENE_3D_BASE_H
            val scale = minOf(w.toFloat() / cropW, h.toFloat() / cropH)
            val drawW = cropW * scale
            val drawH = cropH * scale
            val stageLeft = (w.toFloat() - drawW) / 2f
            val stageTop = (h.toFloat() - drawH) / 2f

            fun mapX(normX: Float): Float = stageLeft + (normX - SCENE_3D_CROP_LEFT) * SCENE_3D_BASE_W * scale
            fun mapY(normY: Float): Float = stageTop + (normY - SCENE_3D_CROP_TOP) * SCENE_3D_BASE_H * scale

            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

            // 1. Base 3D de madera + carátula en perspectiva deformada con Matrix.setPolyToPoly
            val staticBaseOut = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val cBase = android.graphics.Canvas(staticBaseOut)
            val srcCropRect = Rect(
                (SCENE_3D_CROP_LEFT * bBase.width).toInt().coerceIn(0, bBase.width - 1),
                (SCENE_3D_CROP_TOP * bBase.height).toInt().coerceIn(0, bBase.height - 1),
                (SCENE_3D_CROP_RIGHT * bBase.width).toInt().coerceIn(1, bBase.width),
                (SCENE_3D_CROP_BOTTOM * bBase.height).toInt().coerceIn(1, bBase.height)
            )
            val dstSceneRect = RectF(stageLeft, stageTop, stageLeft + drawW, stageTop + drawH)
            cBase.drawBitmap(bBase, srcCropRect, dstSceneRect, paint)

            val cover = standCoverBmp
            if (cover != null && !cover.isRecycled) {
                val baseBlX = mapX(STAND_3D_BL_X); val baseBlY = mapY(STAND_3D_BL_Y)
                val baseBrX = mapX(STAND_3D_BR_X); val baseBrY = mapY(STAND_3D_BR_Y)
                val baseTlX = mapX(STAND_3D_TL_X); val baseTlY = mapY(STAND_3D_TL_Y)
                val sqDst = computeSquareStandQuad(
                    blX = baseBlX, blY = baseBlY,
                    brX = baseBrX, brY = baseBrY,
                    tlX = baseTlX, tlY = baseTlY
                )
                val tlX = sqDst[0]; val tlY = sqDst[1]
                val trX = sqDst[2]; val trY = sqDst[3]
                val brX = sqDst[4]; val brY = sqDst[5]
                val blX = sqDst[6]; val blY = sqDst[7]
                val srcPoly = floatArrayOf(
                    0f, 0f,
                    cover.width.toFloat(), 0f,
                    cover.width.toFloat(), cover.height.toFloat(),
                    0f, cover.height.toFloat()
                )
                val polyM = Matrix()
                if (polyM.setPolyToPoly(srcPoly, 0, sqDst, 0, 4)) {
                    val standQuadPath = Path().apply {
                        moveTo(tlX, tlY); lineTo(trX, trY); lineTo(brX, brY); lineTo(blX, blY); close()
                    }
                    // Sombra sutil detrás de la funda 1:1 sobre el respaldo de madera
                    val sleeveShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = android.graphics.Color.argb(95, 10, 7, 4)
                    }
                    cBase.save()
                    cBase.translate(-3.5f * scale, 4f * scale)
                    cBase.drawPath(standQuadPath, sleeveShadowPaint)
                    cBase.restore()

                    cBase.save()
                    cBase.clipPath(standQuadPath)
                    cBase.drawBitmap(cover, polyM, paint)
                    val shadowPaintStand = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        shader = android.graphics.LinearGradient(
                            (tlX + blX) * 0.5f, tlY,
                            (blX + brX) * 0.5f, (blY + brY) * 0.5f,
                            intArrayOf(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT, android.graphics.Color.argb(96, 12, 8, 5)),
                            floatArrayOf(0f, 0.82f, 1f),
                            android.graphics.Shader.TileMode.CLAMP
                        )
                    }
                    cBase.drawPath(standQuadPath, shadowPaintStand)
                    cBase.restore()

                    // Filo nítido del cartón de la funda 1:1
                    val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        style = Paint.Style.STROKE
                        strokeWidth = 1.4f * scale
                        color = android.graphics.Color.argb(120, 255, 248, 236)
                    }
                    cBase.drawPath(standQuadPath, borderPaint)
                }
            }

            // 2. Disco + galleta circular (~35%, SIN texto) pre-combinados en una sola textura cuadrada 512px
            val platterCx = mapX(PLATTER_3D_CENTER_X)
            val platterCy = mapY(PLATTER_3D_CENTER_Y)
            val platterRx = PLATTER_3D_RX * SCENE_3D_BASE_W * scale
            val platterRy = PLATTER_3D_RY * SCENE_3D_BASE_H * scale

            val vinylTexSize = if (isEcoLowEnd) 256 else 512
            val vinylAndLabel = Bitmap.createBitmap(vinylTexSize, vinylTexSize, Bitmap.Config.ARGB_8888)
            val cVinyl = android.graphics.Canvas(vinylAndLabel)
            cVinyl.drawBitmap(bVinyl, null, RectF(0f, 0f, vinylTexSize.toFloat(), vinylTexSize.toFloat()), paint)
            val labelBmp = circleLabelBmp
            if (labelBmp != null && !labelBmp.isRecycled) {
                val labelRadius = (vinylTexSize * PLATTER_3D_LABEL_RATIO) * 0.5f
                val cxTex = vinylTexSize * 0.5f
                cVinyl.drawBitmap(
                    labelBmp,
                    null,
                    RectF(cxTex - labelRadius, cxTex - labelRadius, cxTex + labelRadius, cxTex + labelRadius),
                    paint
                )
            }

            // 3. Overlay fijo del plato: brillo especular SweepGradient fijo + eje cromado central
            val overlayOut = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val cOverlay = android.graphics.Canvas(overlayOut)
            val ovalBounds = RectF(platterCx - platterRx, platterCy - platterRy, platterCx + platterRx, platterCy + platterRy)
            val ovalPath = Path().apply { addOval(ovalBounds, Path.Direction.CW) }
            cOverlay.save()
            cOverlay.clipPath(ovalPath)
            val sheenPaintFixed = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = SweepGradient(
                    platterCx, platterCy,
                    intArrayOf(
                        Color.White.copy(alpha = 0.09f).toArgb(),
                        Color.Transparent.toArgb(),
                        Color.White.copy(alpha = 0.06f).toArgb(),
                        Color.Transparent.toArgb(),
                        Color.White.copy(alpha = 0.10f).toArgb(),
                        Color.Transparent.toArgb(),
                        Color.White.copy(alpha = 0.09f).toArgb()
                    ),
                    null
                )
            }
            cOverlay.drawOval(ovalBounds, sheenPaintFixed)
            cOverlay.restore()

            val spX = mapX(SPINDLE_3D_CENTER_X)
            val spY = mapY(SPINDLE_3D_CENTER_Y)
            val spR = (platterRx * 0.017f).coerceIn(2.0f, 4.5f)
            val spindlePaintFixed = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = android.graphics.RadialGradient(
                    spX - spR * 0.25f, spY - spR * 0.35f, spR * 1.4f,
                    intArrayOf(android.graphics.Color.rgb(235, 238, 244), android.graphics.Color.rgb(138, 144, 154), android.graphics.Color.rgb(40, 44, 52)),
                    null,
                    android.graphics.Shader.TileMode.CLAMP
                )
            }
            cOverlay.drawOval(RectF(spX - spR, spY - spR * 1.35f, spX + spR, spY + spR * 0.75f), spindlePaintFixed)

            // 4. Brazo 3D pre-escalado a resolución real de pantalla + sombra pre-desenfocada
            val armMountX = mapX(ARM_3D_MOUNT_X)
            val armMountY = mapY(ARM_3D_MOUNT_Y)
            val bArmRaw = tonearm3dBmp
            var scaledArm: Bitmap? = null
            var shadowArm: Bitmap? = null
            var pivX = 0f
            var pivY = 0f
            if (bArmRaw != null && !bArmRaw.isRecycled) {
                val targetArmW = (ARM_3D_WIDTH_RATIO * SCENE_3D_BASE_W * scale).toInt().coerceAtLeast(48)
                val targetArmH = ((targetArmW.toFloat() / bArmRaw.width.toFloat()) * bArmRaw.height).toInt().coerceAtLeast(48)
                scaledArm = Bitmap.createScaledBitmap(bArmRaw, targetArmW, targetArmH, true)
                shadowArm = IzemBitmapEffects.createPreBlurredShadowBitmap(
                    src = scaledArm,
                    targetWidth = targetArmW,
                    targetHeight = targetArmH,
                    blurRadius = 4,
                    alphaInt = 90
                )
                pivX = targetArmW * ARM_3D_PIVOT_X
                pivY = targetArmH * ARM_3D_PIVOT_Y
            }

            Prebaked3dStage(
                stageW = w,
                stageH = h,
                sceneScale = scale,
                baseAndStandBmp = staticBaseOut,
                platterOverlayBmp = overlayOut,
                vinylAndLabelBmp = vinylAndLabel,
                platterCx = platterCx,
                platterCy = platterCy,
                platterRx = platterRx,
                platterRy = platterRy,
                armMountX = armMountX,
                armMountY = armMountY,
                armPivotPxX = pivX,
                armPivotPxY = pivY,
                scaledArmBmp = scaledArm,
                armShadowBmp = shadowArm
            )
        }
        val prevBaked = bakedStage
        bakedStage = nextStage
        withFrameNanos { }
        prevBaked?.recycleAll()
    }

    val bitmapPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG) }
    val spinMatrix = remember { Matrix() }
    val armMatrix = remember { Matrix() }

    Canvas(
        modifier = modifier
            .onSizeChanged { stageSize = it }
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) { onTogglePlay() }
    ) {
        val baked = bakedStage ?: return@Canvas
        drawIntoCanvas { canvas ->
            val nc = canvas.nativeCanvas

            // 1. Base estática completa + soporte con carátula en perspectiva (1 solo blit)
            if (!baked.baseAndStandBmp.isRecycled) {
                nc.drawBitmap(baked.baseAndStandBmp, 0f, 0f, bitmapPaint)
            }

            // 2. Vinilo + galleta central pre-combinados rotando (1 draw sin clipPath ni asignaciones!)
            if (!baked.vinylAndLabelBmp.isRecycled) {
                val halfV = baked.vinylAndLabelBmp.width * 0.5f
                spinMatrix.reset()
                spinMatrix.postTranslate(-halfV, -halfV)
                spinMatrix.postRotate(platterAngleState.floatValue)
                spinMatrix.postScale(baked.platterRx / halfV, baked.platterRy / halfV)
                spinMatrix.postTranslate(baked.platterCx, baked.platterCy)
                nc.drawBitmap(baked.vinylAndLabelBmp, spinMatrix, bitmapPaint)
            }

            // 3. Brillo especular fijo + husillo cromado fijo (1 solo blit)
            if (!baked.platterOverlayBmp.isRecycled) {
                nc.drawBitmap(baked.platterOverlayBmp, 0f, 0f, bitmapPaint)
            }

            // 4. Brazo 3D pre-escalado + sombra pre-desenfocada
            val durMs = durationProvider()
            val posMs = positionProvider()
            val progress = if (durMs > 0L) (posMs.toFloat() / durMs).coerceIn(0f, 1f) else 0f
            val playDeg = ARM_3D_PLAY_START_DEG + (ARM_3D_PLAY_END_DEG - ARM_3D_PLAY_START_DEG) * progress
            val armAngle = ARM_3D_REST_DEG + (playDeg - ARM_3D_REST_DEG) * tonearmEngagementState.floatValue

            val armShadow = baked.armShadowBmp
            if (armShadow != null && !armShadow.isRecycled) {
                armMatrix.reset()
                armMatrix.postTranslate(-baked.armPivotPxX, -baked.armPivotPxY)
                armMatrix.postRotate(armAngle)
                armMatrix.postScale(1f, 0.94f)
                armMatrix.postTranslate(baked.armMountX - 5f * baked.sceneScale, baked.armMountY + 12f * baked.sceneScale)
                nc.drawBitmap(armShadow, armMatrix, bitmapPaint)
            }

            val armBmp = baked.scaledArmBmp
            if (armBmp != null && !armBmp.isRecycled) {
                armMatrix.reset()
                armMatrix.postTranslate(-baked.armPivotPxX, -baked.armPivotPxY)
                armMatrix.postRotate(armAngle)
                armMatrix.postTranslate(baked.armMountX, baked.armMountY)
                nc.drawBitmap(armBmp, armMatrix, bitmapPaint)
            }
        }
    }
}

private fun decodeScaledAlbumBitmap(context: Context, uriStr: String?, targetMaxPx: Int): Bitmap? {
    if (uriStr.isNullOrBlank()) return null
    return try {
        val parsed = Uri.parse(uriStr)
        val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        openArtworkStream(context, uriStr, parsed)?.use {
            BitmapFactory.decodeStream(it, null, boundsOpts)
        }
        val maxDim = maxOf(boundsOpts.outWidth, boundsOpts.outHeight)
        var sampleSize = 1
        while (maxDim / sampleSize > targetMaxPx * 2) sampleSize *= 2

        val decodeOpts = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val raw = openArtworkStream(context, uriStr, parsed)?.use {
            BitmapFactory.decodeStream(it, null, decodeOpts)
        } ?: return null

        // Recortar cuadrado centrado para encaje limpio 1:1 en soporte y galleta
        val side = minOf(raw.width, raw.height)
        val x0 = (raw.width - side) / 2
        val y0 = (raw.height - side) / 2
        val square = if (raw.width == raw.height) {
            raw
        } else {
            Bitmap.createBitmap(raw, x0, y0, side, side).also {
                if (!raw.isRecycled) raw.recycle()
            }
        }
        if (square.width <= targetMaxPx) {
            square
        } else {
            Bitmap.createScaledBitmap(square, targetMaxPx, targetMaxPx, true).also { scaled ->
                if (scaled !== square && !square.isRecycled) square.recycle()
            }
        }
    } catch (_: Throwable) {
        null
    }
}

private fun openArtworkStream(context: Context, rawUri: String, parsed: Uri): java.io.InputStream? {
    return when (parsed.scheme) {
        "file" -> parsed.path?.let { File(it) }?.takeIf { it.exists() && it.canRead() }?.inputStream()
        null, "" -> File(rawUri).takeIf { it.exists() && it.canRead() }?.inputStream()
        else -> context.contentResolver.openInputStream(parsed)
    }
}

private fun createCircularCroppedBitmap(squareSrc: Bitmap): Bitmap {
    val size = minOf(squareSrc.width, squareSrc.height)
    val output = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = android.graphics.Canvas(output)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    val r = size / 2f
    canvas.drawCircle(r, r, r, paint)
    paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
    canvas.drawBitmap(squareSrc, 0f, 0f, paint)
    return output
}

/**
 * Calcula un cuadrilátero exactamente 1:1 en perspectiva apoyado sobre la ranura inferior
 * del soporte de madera (`BL -> BR`), evitando que la carátula quede estirada horizontalmente.
 * Devuelve `[tlX, tlY, trX, trY, brX, brY, blX, blY]`.
 */
internal fun computeSquareStandQuad(
    blX: Float,
    blY: Float,
    brX: Float,
    brY: Float,
    tlX: Float,
    tlY: Float,
    horizontalInsetFraction: Float = 0.11f
): FloatArray {
    val baseDx = brX - blX
    val baseDy = brY - blY
    val baseLen = hypot(baseDx, baseDy).coerceAtLeast(1f)
    val upDx = tlX - blX
    val upDy = tlY - blY
    val upLen = hypot(upDx, upDy).coerceAtLeast(1f)
    val upUx = upDx / upLen
    val upUy = upDy / upLen

    val inset = horizontalInsetFraction.coerceIn(0f, 0.35f)
    val sqBlX = blX + baseDx * inset
    val sqBlY = blY + baseDy * inset
    val sqBrX = blX + baseDx * (1f - inset)
    val sqBrY = blY + baseDy * (1f - inset)
    val squareSide = baseLen * (1f - 2f * inset)

    val sqTlX = sqBlX + upUx * squareSide
    val sqTlY = sqBlY + upUy * squareSide
    val sqTrX = sqBrX + upUx * squareSide
    val sqTrY = sqBrY + upUy * squareSide

    return floatArrayOf(sqTlX, sqTlY, sqTrX, sqTrY, sqBrX, sqBrY, sqBlX, sqBlY)
}
