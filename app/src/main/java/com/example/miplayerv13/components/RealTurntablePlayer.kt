package com.example.miplayerv13.components

import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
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
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.rememberAsyncImagePainter
import com.example.miplayerv13.R
import com.example.miplayerv13.data.rememberResolvedAlbumArt
import com.example.miplayerv13.database.TrackEntity
import com.example.miplayerv13.screens.NavSection
import com.example.miplayerv13.ui.liquidglass.ContinuousSquircle
import com.example.miplayerv13.ui.liquidglass.backdrop.backdrops.layerBackdrop
import com.example.miplayerv13.ui.liquidglass.backdrop.backdrops.rememberLayerBackdrop
import com.example.miplayerv13.ui.liquidglass.izemRealBackdropGlass
import com.example.miplayerv13.ui.theme.AppFonts
import com.example.miplayerv13.ui.theme.IzemTheme
import com.example.miplayerv13.utils.IzemHaptics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.sin

// Constantes calibrables para el brazo fonocaptor 2D del tocadiscos vertical (tonearm.png 682x1024)
private const val TONEARM_ASSET_ASPECT = 682f / 1024f
private const val TONEARM_PIVOT_FRACTION_X = 0.513f
private const val TONEARM_PIVOT_FRACTION_Y = 0.260f
private const val TONEARM_REST_ANGLE_DEG = -18f
private const val TONEARM_PLAY_START_DEG = 10f
private const val TONEARM_PLAY_END_DEG = 28f

enum class TurntableLayoutMode {
    AUTO,
    VERTICAL,
    HORIZONTAL
}

/**
 * IZEM Editorial Sketch Turntable Stage:
 * - Adaptive Landscape / Split:
 *   Left tinted WCAG AA rail (with soft bottom faded cover blend + >=48dp ergonomics)
 *   Upper-Right clean 1:1 square album jacket (zero clutter badges)
 *   Lower-Right 2.5D blonde oak turntable plinth + GPU-spun vinyl + calibrated S-tonearm
 * - Clean Stacked Vertical mode:
 *   Top WCAG AA cover-tinted header + 1:1 clean album jacket + 2.5D oak turntable deck.
 */
@Composable
fun RealTurntablePlayer(
    albumArtUrl: String?,
    trackUri: String? = null,
    trackTitle: String,
    trackArtist: String,
    trackAlbum: String = "",
    trackFormat: String = "FLAC",
    isPlaying: Boolean,
    currentPositionMs: Long = 0L,
    totalDurationMs: Long = 0L,
    positionProvider: () -> Long = { currentPositionMs },
    durationProvider: () -> Long = { totalDurationMs },
    isVisible: Boolean = true,
    accentColor: Color,
    secondaryColor: Color = Color.Transparent,
    isFavorite: Boolean = false,
    onTogglePlay: () -> Unit,
    onToggleFavorite: () -> Unit = {},
    onSeekTo: (Float) -> Unit = {},
    onToggleLyrics: () -> Unit = {},
    onToggleQueue: () -> Unit = {},
    onPreviousTrack: () -> Unit = {},
    onNextTrack: () -> Unit = {},
    previousAlbumArtUrl: String? = null,
    nextAlbumArtUrl: String? = null,
    layoutMode: TurntableLayoutMode = TurntableLayoutMode.AUTO,
    showLyricsSplitInDuo: Boolean = false,
    lyricsContent: (@Composable () -> Unit)? = null,
    currentTrack: TrackEntity? = null,
    upcomingQueue: List<TrackEntity> = emptyList(),
    trackYear: String = "",
    trackBitDepth: Int = 0,
    trackSampleRateHz: Int = 0,
    isShuffleEnabled: Boolean = false,
    isRepeatOne: Boolean = false,
    onToggleShuffle: () -> Unit = {},
    onToggleRepeat: () -> Unit = {},
    onPlayQueueTrack: (TrackEntity) -> Unit = {},
    onNavigateSection: (NavSection) -> Unit = {},
    warmLampMode: Boolean = false,
    lampIntensity: Float = 0.85f,
    rainAmbienceEnabled: Boolean = false,
    sleepFadeProgress: Float = 0f,
    onInspectEaselCover: (() -> Unit)? = null,
    onCaptureSnapshot: (() -> Unit)? = null,
    onOpenCastToTv: (() -> Unit)? = null,
    onMinimize: (() -> Unit)? = null,
    onSwitchToCoverMode: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
    fontFamily: FontFamily = AppFonts.getSFPro(LocalContext.current)
) {
    @Suppress("UNUSED_VARIABLE")
    val unusedTrackFormat = trackFormat
    @Suppress("UNUSED_VARIABLE")
    val unusedPrevArt = previousAlbumArtUrl
    @Suppress("UNUSED_VARIABLE")
    val unusedNextArt = nextAlbumArtUrl
    @Suppress("UNUSED_VARIABLE")
    val unusedQueueCallback = onToggleQueue

    val configuration = LocalConfiguration.current
    val colors = IzemTheme.colors
    val reduceMotion = rememberSystemReduceMotion()
    val resolvedAlbumArt = rememberResolvedAlbumArt(albumArtUrl, trackUri)
    val railPalette = remember(accentColor, colors.isDark) {
        computeWcagRailPalette(accentColor, colors.isDark)
    }
    @Suppress("UNUSED_VARIABLE")
    val unusedPalette = railPalette

    val isLandscape = when (layoutMode) {
        TurntableLayoutMode.HORIZONTAL -> true
        TurntableLayoutMode.VERTICAL -> false
        TurntableLayoutMode.AUTO -> configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    }

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val stageMaxWidth = maxWidth
        val stageMaxHeight = maxHeight
        val effectiveLandscape = isLandscape ||
            (layoutMode == TurntableLayoutMode.AUTO && stageMaxWidth > stageMaxHeight * 1.1f)

        if (effectiveLandscape) {
            AnalogRoomLandscapePlayer(
                currentTrack = currentTrack,
                albumArtUrl = resolvedAlbumArt,
                trackTitle = trackTitle,
                trackArtist = trackArtist,
                trackYear = trackYear,
                trackFormat = trackFormat,
                trackBitDepth = trackBitDepth,
                trackSampleRateHz = trackSampleRateHz,
                isPlaying = isPlaying,
                isVisible = isVisible,
                isLyricsVisible = showLyricsSplitInDuo,
                lyricsContent = lyricsContent,
                positionProvider = positionProvider,
                durationProvider = durationProvider,
                isFavorite = isFavorite,
                isShuffleEnabled = isShuffleEnabled,
                isRepeatOne = isRepeatOne,
                upcomingQueue = upcomingQueue,
                sfProFont = fontFamily,
                onTogglePlay = onTogglePlay,
                onPreviousTrack = onPreviousTrack,
                onNextTrack = onNextTrack,
                onSeekTo = onSeekTo,
                onToggleFavorite = onToggleFavorite,
                onToggleShuffle = onToggleShuffle,
                onToggleRepeat = onToggleRepeat,
                onToggleLyrics = onToggleLyrics,
                onPlayQueueTrack = onPlayQueueTrack,
                onNavigateSection = onNavigateSection,
                warmLampMode = warmLampMode,
                lampIntensity = lampIntensity,
                rainAmbienceEnabled = rainAmbienceEnabled,
                sleepFadeProgress = sleepFadeProgress,
                onInspectEaselCover = onInspectEaselCover,
                onCaptureSnapshot = onCaptureSnapshot,
                onOpenCastToTv = onOpenCastToTv,
                onMinimize = onMinimize,
                onSwitchToCoverMode = onSwitchToCoverMode,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            AnalogRoomPortraitPlayer(
                trackUri = trackUri ?: currentTrack?.uri,
                albumArtUrl = resolvedAlbumArt,
                trackTitle = trackTitle,
                trackArtist = trackArtist,
                trackYear = trackYear,
                trackFormat = trackFormat,
                trackBitDepth = trackBitDepth,
                trackSampleRateHz = trackSampleRateHz,
                isPlaying = isPlaying,
                isVisible = isVisible,
                isLyricsVisible = showLyricsSplitInDuo,
                lyricsContent = lyricsContent,
                positionProvider = positionProvider,
                durationProvider = durationProvider,
                accentColor = accentColor,
                isFavorite = isFavorite,
                isShuffleEnabled = isShuffleEnabled,
                isRepeatOne = isRepeatOne,
                reduceMotion = reduceMotion,
                fontFamily = fontFamily,
                onTogglePlay = onTogglePlay,
                onPreviousTrack = onPreviousTrack,
                onNextTrack = onNextTrack,
                onSeekTo = onSeekTo,
                onToggleFavorite = onToggleFavorite,
                onToggleShuffle = onToggleShuffle,
                onToggleRepeat = onToggleRepeat,
                onToggleLyrics = onToggleLyrics,
                warmLampMode = warmLampMode,
                lampIntensity = lampIntensity,
                rainAmbienceEnabled = rainAmbienceEnabled,
                sleepFadeProgress = sleepFadeProgress,
                onInspectEaselCover = onInspectEaselCover,
                onCaptureSnapshot = onCaptureSnapshot,
                onOpenCastToTv = onOpenCastToTv,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

@Composable
private fun Portrait3dTurntableView(
    albumArtUrl: String?,
    trackTitle: String,
    trackArtist: String,
    trackAlbum: String,
    trackYear: String,
    trackFormat: String,
    isPlaying: Boolean,
    isVisible: Boolean,
    isLyricsVisible: Boolean,
    lyricsContent: (@Composable () -> Unit)?,
    positionProvider: () -> Long,
    durationProvider: () -> Long,
    accentColor: Color,
    secondaryColor: Color,
    isFavorite: Boolean,
    isShuffleEnabled: Boolean,
    isRepeatOne: Boolean,
    reduceMotion: Boolean,
    fontFamily: FontFamily,
    onTogglePlay: () -> Unit,
    onPreviousTrack: () -> Unit,
    onNextTrack: () -> Unit,
    onSeekTo: (Float) -> Unit,
    onToggleFavorite: () -> Unit,
    onToggleShuffle: () -> Unit,
    onToggleRepeat: () -> Unit,
    onToggleLyrics: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val colors = IzemTheme.colors

    val platterAngleState = remember { mutableFloatStateOf(0f) }
    val angularVelState = remember { mutableFloatStateOf(0f) }
    val tonearmEngagementState = remember { mutableFloatStateOf(if (isPlaying) 1f else 0f) }

    val playingState by rememberUpdatedState(isPlaying)
    val visibleState by rememberUpdatedState(isVisible)
    val reduceMotionState by rememberUpdatedState(reduceMotion)

    LaunchedEffect(Unit) {
        while (true) {
            val targetArm = if (playingState) 1f else 0f
            val settled = !visibleState ||
                (!playingState && angularVelState.floatValue <= 0.1f && abs(targetArm - tonearmEngagementState.floatValue) <= 0.002f)
            if (settled) {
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

    val coverMetaLine = remember(trackArtist, trackAlbum, trackYear, trackFormat) {
        formatCoverMetaLine(trackArtist, trackAlbum, trackYear, trackFormat)
    }
    val blurredLyricsCover = rememberPreBlurredCoverBitmap(
        albumArtUri = if (isLyricsVisible) albumArtUrl else null,
        targetSizePx = 220,
        blurRadius = 22
    )
    val glowAccent = remember(accentColor, colors.accentText) {
        if (colors.isDark) accentColor else colors.accentText
    }
    val controlsSurfaceTint = remember(colors.surface, secondaryColor, colors.isDark) {
        val baseTint = if (secondaryColor != Color.Transparent) {
            androidx.compose.ui.graphics.lerp(colors.surface, secondaryColor, if (colors.isDark) 0.20f else 0.14f)
        } else colors.surface
        baseTint.copy(alpha = if (colors.isDark) 0.78f else 0.88f)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // 1. Encima: ÚNICAMENTE Artista · Álbum · Año · Formato
        CleanCoverMetaStrip(
            metaText = coverMetaLine,
            inkColor = colors.textSecondary,
            surfaceColor = colors.surface.copy(alpha = if (colors.isDark) 0.56f else 0.78f),
            borderColor = colors.divider,
            fontFamily = fontFamily
        )

        Spacer(modifier = Modifier.height(6.dp))

        // 2. Centro: Escenario 3D interactivo con soporte 1:1 y vinilo/brazo 3D (o letras con blur fuerte)
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            contentAlignment = Alignment.Center
        ) {
            Turntable3dInteractiveStage(
                albumArtUri = albumArtUrl,
                isPlaying = isPlaying,
                platterAngleState = platterAngleState,
                tonearmEngagementState = tonearmEngagementState,
                positionProvider = positionProvider,
                durationProvider = durationProvider,
                onTogglePlay = {
                    IzemHaptics.click(context)
                    onTogglePlay()
                },
                modifier = Modifier.fillMaxSize()
            )

            androidx.compose.animation.AnimatedVisibility(
                visible = isLyricsVisible && lyricsContent != null,
                enter = fadeIn(tween(240)),
                exit = fadeOut(tween(180)),
                modifier = Modifier
                    .fillMaxSize()
                    .clip(ContinuousSquircle(22.dp))
                    .border(0.8.dp, colors.divider, ContinuousSquircle(22.dp))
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
                                        listOf(glowAccent.copy(alpha = 0.45f), Color(0xFF12100E))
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
                                        Color(0xFF0C0A08).copy(alpha = 0.54f),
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

        Spacer(modifier = Modifier.height(8.dp))

        // 3. Abajo: Únicamente lo de siempre (título, artista, barra de progreso y skips/play/shuffle/repeat)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(ContinuousSquircle(22.dp))
                .background(controlsSurfaceTint)
                .border(0.9.dp, colors.oakBorder, ContinuousSquircle(22.dp))
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        text = trackTitle.ifBlank { "Sin reproducción" },
                        color = colors.textPrimary,
                        fontFamily = fontFamily,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.3).sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = trackArtist.ifBlank { "Artista desconocido" },
                        color = colors.textSecondary,
                        fontFamily = fontFamily,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(
                                if (isLyricsVisible) glowAccent.copy(alpha = 0.22f)
                                else colors.surfaceElevated
                            )
                            .clickable {
                                IzemHaptics.tick(context)
                                onToggleLyrics()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Lyrics,
                            contentDescription = "Letras",
                            tint = if (isLyricsVisible) glowAccent else colors.textPrimary,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(colors.surfaceElevated)
                            .clickable {
                                IzemHaptics.click(context)
                                onToggleFavorite()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                            contentDescription = "Favorito",
                            tint = if (isFavorite) Color(0xFFE11D48) else colors.textPrimary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            Glowing3dProgressBar(
                positionProvider = positionProvider,
                durationProvider = durationProvider,
                glowAccent = glowAccent,
                primaryInk = colors.textPrimary,
                secondaryInk = colors.textSecondary,
                sfProFont = fontFamily,
                onSeekTo = onSeekTo
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Control3dIconBtn(
                    active = isShuffleEnabled,
                    accent = glowAccent,
                    ink = colors.textSecondary,
                    onClick = {
                        IzemHaptics.tick(context)
                        onToggleShuffle()
                    }
                ) { tint ->
                    Icon(Icons.Rounded.Shuffle, "Aleatorio", tint = tint, modifier = Modifier.size(20.dp))
                }

                Control3dIconBtn(
                    active = false,
                    accent = glowAccent,
                    ink = colors.textPrimary,
                    onClick = {
                        IzemHaptics.tick(context)
                        onPreviousTrack()
                    }
                ) { tint ->
                    Icon(Icons.Rounded.SkipPrevious, "Anterior", tint = tint, modifier = Modifier.size(28.dp))
                }

                Box(
                    modifier = Modifier
                        .size(56.dp)
                        .shadow(10.dp, CircleShape, spotColor = glowAccent.copy(alpha = 0.45f))
                        .clip(CircleShape)
                        .background(colors.textPrimary)
                        .appleSpringInteractive(enabled = !reduceMotion) {
                            IzemHaptics.click(context)
                            onTogglePlay()
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                        contentDescription = if (isPlaying) "Pausar" else "Reproducir",
                        tint = colors.surface,
                        modifier = Modifier.size(28.dp)
                    )
                }

                Control3dIconBtn(
                    active = false,
                    accent = glowAccent,
                    ink = colors.textPrimary,
                    onClick = {
                        IzemHaptics.tick(context)
                        onNextTrack()
                    }
                ) { tint ->
                    Icon(Icons.Rounded.SkipNext, "Siguiente", tint = tint, modifier = Modifier.size(28.dp))
                }

                Control3dIconBtn(
                    active = isRepeatOne,
                    accent = glowAccent,
                    ink = colors.textSecondary,
                    onClick = {
                        IzemHaptics.tick(context)
                        onToggleRepeat()
                    }
                ) { tint ->
                    Icon(
                        imageVector = if (isRepeatOne) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                        contentDescription = "Repetir",
                        tint = tint,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
        }
    }
}

/**
 * Formatea estrictamente la línea limpia encima de la portada:
 * `Artista · Álbum · Año · FORMATO` (ej. `Michael Jackson · Thriller · 1982 · FLAC` / `ATMOS` / `MP3`).
 */
internal fun formatCoverMetaLine(
    artist: String,
    album: String,
    year: String,
    format: String
): String {
    val cleanArtist = artist.trim()
        .takeIf { it.isNotBlank() && !it.equals("Artista desconocido", ignoreCase = true) }
    val cleanAlbum = album.trim()
        .takeIf {
            it.isNotBlank() &&
                !it.equals("Álbum local", ignoreCase = true) &&
                !it.equals("Album local", ignoreCase = true)
        }
    val cleanYear = year.trim()
        .takeIf { it.isNotBlank() && it != "----" && it != "0" }
    val cleanFormat = format.trim()
        .takeIf { it.isNotBlank() }
        ?.uppercase()

    return listOfNotNull(cleanArtist, cleanAlbum, cleanYear, cleanFormat)
        .joinToString(" · ")
        .ifBlank { artist.trim().ifBlank { cleanFormat ?: "Izem Audio" } }
}

/**
 * Franja minimalista encima de la portada: muestra ÚNICAMENTE `Artista · Álbum · Año · Formato`.
 */
@Composable
internal fun CleanCoverMetaStrip(
    metaText: String,
    inkColor: Color,
    surfaceColor: Color,
    borderColor: Color,
    fontFamily: FontFamily,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(surfaceColor)
            .border(0.75.dp, borderColor, RoundedCornerShape(14.dp))
            .padding(horizontal = 12.dp, vertical = 6.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = metaText,
            color = inkColor,
            fontFamily = fontFamily,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Funda protagonista limpia en proporción 1:1 cuadrada ("PORTADA VINILO"),
 * sombra de contacto sutil y cero badges ni texto decorativo superpuesto.
 */
@Composable
private fun CleanSquareVinylJacket(
    albumArtUrl: String?,
    trackTitle: String,
    isDarkTheme: Boolean,
    oakBorder: Color,
    surfaceElevated: Color,
    oakGrain: Color,
    accentColor: Color,
    showLyricsOverlay: Boolean = false,
    lyricsContent: (@Composable () -> Unit)? = null,
    onToggleLyrics: () -> Unit = {},
    onPreviousTrack: () -> Unit,
    onNextTrack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val currentOnPrev by rememberUpdatedState(onPreviousTrack)
    val currentOnNext by rememberUpdatedState(onNextTrack)
    var totalDrag by remember { mutableFloatStateOf(0f) }
    val blurredCover = rememberPreBlurredCoverBitmap(
        albumArtUri = if (showLyricsOverlay) albumArtUrl else null,
        targetSizePx = 190,
        blurRadius = 22
    )

    BoxWithConstraints(
        modifier = modifier
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = { totalDrag = 0f },
                    onDragCancel = { totalDrag = 0f },
                    onDragEnd = {
                        if (totalDrag > 56f) {
                            IzemHaptics.tick(context)
                            currentOnPrev()
                        } else if (totalDrag < -56f) {
                            IzemHaptics.tick(context)
                            currentOnNext()
                        }
                        totalDrag = 0f
                    },
                    onHorizontalDrag = { _, dragAmount -> totalDrag += dragAmount }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        val squareSide = minOf(maxWidth, maxHeight * 0.92f).coerceAtLeast(120.dp)
        val jacketShape = remember { ContinuousSquircle(18.dp) }

        // Sombra de contacto sutil bajo la carátula cuadrada
        if (!showLyricsOverlay) {
            Box(
                modifier = Modifier
                    .width(squareSide * 0.92f)
                    .height(18.dp)
                    .offset(y = squareSide * 0.49f)
                    .background(
                        Brush.radialGradient(
                            listOf(
                                Color.Black.copy(alpha = if (isDarkTheme) 0.44f else 0.18f),
                                Color.Transparent
                            )
                        )
                    )
            )
        }

        Box(
            modifier = Modifier
                .then(
                    if (showLyricsOverlay) Modifier.fillMaxSize().padding(horizontal = 4.dp, vertical = 2.dp)
                    else Modifier.size(squareSide)
                )
                .shadow(
                    elevation = if (isDarkTheme) 22.dp else 14.dp,
                    shape = jacketShape,
                    spotColor = Color.Black.copy(alpha = 0.42f)
                )
                .clip(jacketShape)
                .background(surfaceElevated)
                .border(0.85.dp, oakBorder, jacketShape)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) {
                    if (!showLyricsOverlay) {
                        IzemHaptics.tick(context)
                        onToggleLyrics()
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            Crossfade(
                targetState = albumArtUrl,
                animationSpec = tween(durationMillis = 420),
                label = "SquareJacketCrossfade"
            ) { artModel ->
                if (artModel != null) {
                    Image(
                        painter = rememberAsyncImagePainter(artModel),
                        contentDescription = trackTitle.ifBlank { "Portada del álbum" },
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
                            tint = oakGrain,
                            modifier = Modifier.size(56.dp)
                        )
                    }
                }
            }

            // Cuando el usuario abre Letras: cubre toda la portada con un blur fuerte + scrim legible
            AnimatedVisibility(
                visible = showLyricsOverlay && lyricsContent != null,
                enter = fadeIn(tween(240)),
                exit = fadeOut(tween(180)),
                modifier = Modifier.fillMaxSize()
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    if (blurredCover != null) {
                        Image(
                            bitmap = blurredCover,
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
                                        listOf(accentColor.copy(alpha = 0.42f), Color(0xFF14110F))
                                    )
                                )
                        )
                    }

                    // Velo de contraste uniforme sobre el desenfoque fuerte para legibilidad WCAG
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    listOf(
                                        Color(0xFF0C0A08).copy(alpha = 0.56f),
                                        Color(0xFF100E0C).copy(alpha = 0.44f),
                                        Color(0xFF0A0908).copy(alpha = 0.62f)
                                    )
                                )
                            )
                    )

                    lyricsContent?.invoke()
                }
            }
        }
    }
}

@Composable
private fun OakBridgeSeam(
    isVertical: Boolean,
    oakGrain: Color,
    textPrimary: Color
) {
    val modifier = if (isVertical) {
        Modifier
            .fillMaxHeight(0.82f)
            .padding(horizontal = 8.dp)
            .width(2.dp)
    } else {
        Modifier
            .fillMaxWidth(0.90f)
            .padding(vertical = 4.dp)
            .height(2.5.dp)
    }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(2.dp))
            .background(
                if (isVertical) {
                    Brush.verticalGradient(
                        listOf(
                            Color.Transparent,
                            oakGrain.copy(alpha = 0.30f),
                            textPrimary.copy(alpha = 0.14f),
                            oakGrain.copy(alpha = 0.30f),
                            Color.Transparent
                        )
                    )
                } else {
                    Brush.horizontalGradient(
                        listOf(
                            Color.Transparent,
                            oakGrain.copy(alpha = 0.32f),
                            textPrimary.copy(alpha = 0.15f),
                            oakGrain.copy(alpha = 0.32f),
                            Color.Transparent
                        )
                    )
                }
            )
    )
}

/**
 * Physical Light Oak Plinth Turntable Deck:
 * - Zero Compose recompositions per frame: spin rotation executes inside Modifier.graphicsLayer,
 *   plinth grain & concentric grooves are cached inside Modifier.drawWithCache, and the tonearm
 *   reads interpolated engagement & deferred playback position directly in Canvas draw phase.
 * - Single frame loop sleeps completely when paused or offscreen (0 wakeups).
 */
@Composable
fun MdTurntableDeck(
    albumArtUrl: String?,
    trackUri: String? = null,
    trackTitle: String,
    trackArtist: String,
    isPlaying: Boolean,
    currentPositionMs: Long = 0L,
    totalDurationMs: Long = 0L,
    positionProvider: () -> Long = { currentPositionMs },
    durationProvider: () -> Long = { totalDurationMs },
    isVisible: Boolean = true,
    accentColor: Color,
    secondaryColor: Color,
    isFavorite: Boolean,
    onTogglePlay: () -> Unit,
    onToggleFavorite: () -> Unit,
    onSeekTo: (Float) -> Unit,
    onToggleLyrics: () -> Unit,
    onToggleQueue: () -> Unit,
    onPreviousTrack: () -> Unit = {},
    onNextTrack: () -> Unit = {},
    isCompactPortrait: Boolean = true,
    fontFamily: FontFamily,
    modifier: Modifier = Modifier
) {
    @Suppress("UNUSED_VARIABLE")
    val unusedSecondary = secondaryColor
    @Suppress("UNUSED_VARIABLE")
    val unusedArtist = trackArtist

    val context = LocalContext.current
    val colors = IzemTheme.colors
    val reduceMotion = rememberSystemReduceMotion()
    val effectiveAlbumArt = rememberResolvedAlbumArt(albumArtUrl, trackUri)

    val currentPosProvider by rememberUpdatedState(positionProvider)
    val currentDurProvider by rememberUpdatedState(durationProvider)
    val playingState by rememberUpdatedState(isPlaying)
    val visibleState by rememberUpdatedState(isVisible)
    val reduceMotionState by rememberUpdatedState(reduceMotion)

    // Animation state holders read exclusively in graphicsLayer & Canvas draw lambdas (never in composition)
    val platterAngleState = remember { mutableFloatStateOf(0f) }
    val angularVelState = remember { mutableFloatStateOf(0f) }
    val tonearmEngagementState = remember { mutableFloatStateOf(if (isPlaying) 1f else 0f) }
    val needleDriftState = remember { mutableFloatStateOf(0f) }

    LaunchedEffect(Unit) {
        var driftPhase = 0f
        while (true) {
            val armTarget = if (playingState) 1f else 0f
            val isSettled = !visibleState ||
                (!playingState &&
                    angularVelState.floatValue <= 0.1f &&
                    abs(armTarget - tonearmEngagementState.floatValue) <= 0.002f)
            if (isSettled) {
                if (!playingState) {
                    angularVelState.floatValue = 0f
                    tonearmEngagementState.floatValue = 0f
                } else {
                    tonearmEngagementState.floatValue = 1f
                }
                needleDriftState.floatValue = 0f
                snapshotFlow {
                    visibleState && (
                        (playingState && !reduceMotionState) ||
                            angularVelState.floatValue > 0.1f ||
                            abs((if (playingState) 1f else 0f) - tonearmEngagementState.floatValue) > 0.002f
                        )
                }.first { it }
            }

            var lastFrameNs = withFrameNanos { it }
            while (visibleState) {
                val targetArm = if (playingState) 1f else 0f
                val needFrame = (playingState && !reduceMotionState) ||
                    angularVelState.floatValue > 0.1f ||
                    abs(targetArm - tonearmEngagementState.floatValue) > 0.002f
                if (!needFrame) break

                withFrameNanos { frameNs ->
                    val dt = ((frameNs - lastFrameNs) / 1_000_000_000f).coerceIn(0f, 0.05f)
                    lastFrameNs = frameNs

                    val targetOmega = when {
                        !playingState -> 0f
                        reduceMotionState -> 0f
                        else -> 200f
                    }
                    val spinK = if (playingState) 4.6f else 3.2f
                    angularVelState.floatValue += (targetOmega - angularVelState.floatValue) * (1f - exp(-spinK * dt))
                    if (angularVelState.floatValue > 0.1f) {
                        platterAngleState.floatValue = (platterAngleState.floatValue + angularVelState.floatValue * dt) % 360f
                    } else if (!playingState) {
                        angularVelState.floatValue = 0f
                    }

                    val armK = if (reduceMotionState) 20f else 8.2f
                    tonearmEngagementState.floatValue += (targetArm - tonearmEngagementState.floatValue) * (1f - exp(-armK * dt))
                    if (abs(targetArm - tonearmEngagementState.floatValue) <= 0.002f) {
                        tonearmEngagementState.floatValue = targetArm
                    }

                    if (playingState && !reduceMotionState) {
                        driftPhase = (driftPhase + dt * 1.96f) % (2f * PI.toFloat())
                        needleDriftState.floatValue = 0.16f * sin(driftPhase)
                    } else {
                        needleDriftState.floatValue = 0f
                    }
                }
            }
        }
    }

    val deckSceneBackdrop = rememberLayerBackdrop()
    val deckShape = remember { ContinuousSquircle(28.dp) }

    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .shadow(
                elevation = if (colors.isDark) 24.dp else 16.dp,
                shape = deckShape,
                spotColor = Color.Black.copy(alpha = 0.42f)
            )
            .clip(deckShape)
            .border(
                width = 1.dp,
                brush = Brush.verticalGradient(
                    listOf(
                        Color(0xFFFFF8EC).copy(alpha = 0.72f),
                        Color(0xFF9C794D).copy(alpha = 0.35f)
                    )
                ),
                shape = deckShape
            ),
        contentAlignment = Alignment.Center
    ) {
        val deckWidth = maxWidth
        val deckHeight = maxHeight
        val rightCapsuleClearance = if (isCompactPortrait) 16.dp else 78.dp
        val bottomSeekClearance = if (isCompactPortrait) 98.dp else 44.dp
        val usableWidth = (deckWidth - rightCapsuleClearance).coerceAtLeast(150.dp)
        val usableHeight = (deckHeight - bottomSeekClearance).coerceAtLeast(136.dp)

        val platterDiameter = minOf(usableWidth * 0.88f, usableHeight * 0.92f, 260.dp).coerceAtLeast(134.dp)
        // Plato metálico ~3.5-4% mayor que el vinilo; galleta limpia del ~35% del disco
        val vinylDiameter = platterDiameter * 0.962f
        val labelDiameter = vinylDiameter * 0.35f
        val spindleDiameter = (vinylDiameter * 0.036f).coerceIn(7.dp, 12.dp)

        val platterShiftX = if (isCompactPortrait) -(platterDiameter * 0.06f) else -(rightCapsuleClearance * 0.44f)
        val platterShiftY = if (isCompactPortrait) -(bottomSeekClearance * 0.44f) else -(bottomSeekClearance * 0.38f)

        // Pre-decodificar y pre-desenfocar sombra del brazo una sola vez en IO para 60 FPS sin RenderEffect.blur() vivo
        var vinylDiscImg by remember { mutableStateOf<ImageBitmap?>(null) }
        var tonearmImg by remember { mutableStateOf<ImageBitmap?>(null) }
        var tonearmShadowImg by remember { mutableStateOf<ImageBitmap?>(null) }

        LaunchedEffect(context) {
            withContext(Dispatchers.IO) {
                val discOpts = BitmapFactory.Options().apply { inSampleSize = 2 }
                val rawDisc = BitmapFactory.decodeResource(context.resources, R.drawable.vinyl_disc, discOpts)
                if (rawDisc != null) {
                    vinylDiscImg = rawDisc.asImageBitmap()
                }
                val armOpts = BitmapFactory.Options().apply { inSampleSize = 2 }
                val rawArm = BitmapFactory.decodeResource(context.resources, R.drawable.tonearm, armOpts)
                if (rawArm != null) {
                    tonearmImg = rawArm.asImageBitmap()
                    val shBmp = IzemBitmapEffects.createPreBlurredShadowBitmap(
                        src = rawArm,
                        targetWidth = (rawArm.width * 0.65f).toInt().coerceAtLeast(32),
                        targetHeight = (rawArm.height * 0.65f).toInt().coerceAtLeast(32),
                        blurRadius = 6,
                        alphaInt = 96
                    )
                    tonearmShadowImg = shBmp.asImageBitmap()
                }
            }
        }

        Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            // CAPA 1 ESTÁTICA: Sólo la madera + viñeta capturada por deckSceneBackdrop (0 invalidaciones a 60 FPS!)
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .layerBackdrop(deckSceneBackdrop)
            ) {
                Image(
                    painter = painterResource(id = R.drawable.wood_bg),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                Spacer(
                    modifier = Modifier
                        .fillMaxSize()
                        .drawWithCache {
                            val w = size.width
                            val h = size.height
                            val platterCenter = Offset(
                                x = w / 2f + platterShiftX.toPx(),
                                y = h / 2f + platterShiftY.toPx()
                            )
                            val platterRadiusPx = (platterDiameter / 2f).toPx()
                            val vignetteGrad = Brush.radialGradient(
                                0.45f to Color.Transparent,
                                1.00f to Color.Black.copy(alpha = 0.36f),
                                center = Offset(w / 2f, h / 2f),
                                radius = maxOf(w, h) * 0.72f
                            )
                            val wellShadow = Brush.radialGradient(
                                colors = listOf(
                                    Color.Black.copy(alpha = 0.56f),
                                    Color.Black.copy(alpha = 0.24f),
                                    Color.Transparent
                                ),
                                center = platterCenter + Offset(0f, 3.dp.toPx()),
                                radius = platterRadiusPx + 12.dp.toPx()
                            )
                            val bevelGrad = Brush.verticalGradient(
                                0.0f to Color.White.copy(alpha = 0.28f),
                                0.04f to Color.Transparent,
                                0.94f to Color.Transparent,
                                1.0f to Color.Black.copy(alpha = 0.42f)
                            )
                            onDrawBehind {
                                drawRect(brush = vignetteGrad)
                                drawCircle(
                                    brush = wellShadow,
                                    radius = platterRadiusPx + 12.dp.toPx(),
                                    center = platterCenter + Offset(0f, 3.dp.toPx())
                                )
                                drawRect(brush = bevelGrad)
                            }
                        }
                )
            }

            // CAPA 2 + CAPA 3 + CAPA 4: Plato metálico fijo + Vinilo giratorio con portada limpia sin texto + Brillo/Eje fijo
            Box(
                modifier = Modifier
                    .size(platterDiameter)
                    .offset(x = platterShiftX, y = platterShiftY)
                    .shadow(18.dp, CircleShape, spotColor = Color.Black),
                contentAlignment = Alignment.Center
            ) {
                // CAPA 2: Plato metálico cepillado fijo (~3-4% mayor que el vinilo)
                Spacer(
                    modifier = Modifier
                        .fillMaxSize()
                        .drawWithCache {
                            val radius = size.minDimension / 2f
                            val center = Offset(size.width / 2f, size.height / 2f)
                            val metalRim = Brush.sweepGradient(
                                0.00f to Color(0xFF686D78),
                                0.22f to Color(0xFFE6E9F0),
                                0.48f to Color(0xFF32363E),
                                0.75f to Color(0xFFEDF0F5),
                                1.00f to Color(0xFF686D78),
                                center = center
                            )
                            val innerRecess = radius - 3.dp.toPx()
                            onDrawBehind {
                                drawCircle(brush = metalRim, radius = radius, center = center)
                                drawCircle(color = Color(0xFF141519), radius = innerRecess, center = center)
                            }
                        }
                )

                // CAPA 3: Conjunto giratorio GPU puro (sin clip exterior sobre capa rotada = máximo 60/120 FPS)
                Box(
                    modifier = Modifier
                        .size(vinylDiameter)
                        .graphicsLayer { rotationZ = platterAngleState.floatValue }
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {
                            IzemHaptics.click(context)
                            onTogglePlay()
                        },
                    contentAlignment = Alignment.Center
                ) {
                    val discBmp = vinylDiscImg
                    if (discBmp != null) {
                        Image(
                            bitmap = discBmp,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Image(
                            painter = painterResource(id = R.drawable.vinyl_disc),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }

                    // Portada circular (~35% del diámetro) — estrictamente SIN texto encima
                    Box(
                        modifier = Modifier
                            .size(labelDiameter)
                            .clip(CircleShape)
                            .background(Color(0xFF1A1B20))
                            .border(0.9.dp, Color.White.copy(alpha = 0.28f), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Crossfade(
                            targetState = effectiveAlbumArt,
                            animationSpec = tween(durationMillis = 420),
                            label = "VinylLabelCrossfade"
                        ) { artModel ->
                            if (artModel != null) {
                                Image(
                                    painter = rememberAsyncImagePainter(artModel),
                                    contentDescription = trackTitle.ifBlank { "Portada" },
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(
                                            Brush.radialGradient(
                                                listOf(accentColor.copy(alpha = 0.72f), Color(0xFF18191F))
                                            )
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Album,
                                        contentDescription = null,
                                        tint = Color.White.copy(alpha = 0.55f),
                                        modifier = Modifier.size(labelDiameter * 0.42f)
                                    )
                                }
                            }
                        }
                    }
                }

                // CAPA 4: Acabado físico FIJO (no gira con el vinilo: reflejo anisotrópico 6-10% + eje cromado central)
                Spacer(
                    modifier = Modifier
                        .size(vinylDiameter)
                        .drawWithCache {
                            val radius = size.minDimension / 2f
                            val center = Offset(size.width / 2f, size.height / 2f)
                            val fixedSheenGrad = Brush.sweepGradient(
                                0.00f to Color.White.copy(alpha = 0.09f),
                                0.08f to Color.Transparent,
                                0.22f to Color.White.copy(alpha = 0.07f),
                                0.34f to Color.Transparent,
                                0.50f to Color.White.copy(alpha = 0.10f),
                                0.60f to Color.Transparent,
                                0.76f to Color.White.copy(alpha = 0.07f),
                                0.88f to Color.Transparent,
                                1.00f to Color.White.copy(alpha = 0.09f),
                                center = center
                            )
                            onDrawBehind {
                                drawCircle(brush = fixedSheenGrad, radius = radius, center = center)
                            }
                        }
                )

                // Eje cromado fijo central (~3% del disco) con sombra proyectada fija
                Box(
                    modifier = Modifier
                        .size(spindleDiameter)
                        .shadow(4.dp, CircleShape, spotColor = Color.Black)
                        .clip(CircleShape)
                        .background(
                            Brush.radialGradient(
                                0.0f to Color.White,
                                0.55f to Color(0xFF9CA3AF),
                                1.0f to Color(0xFF343842)
                            )
                        )
                        .border(0.6.dp, Color.Black.copy(alpha = 0.65f), CircleShape)
                )
            }

            // CAPA 5: Brazo fonocaptor real con sombra pre-desenfocada (0 blur GPU en runtime) y TransformOrigin calibrado
            val armImgHeight = (vinylDiameter * 0.90f).coerceAtMost(deckHeight - 16.dp).coerceAtLeast(110.dp)
            val armImgWidth = armImgHeight * TONEARM_ASSET_ASPECT
            val pivotTargetX = (deckWidth / 2f + platterShiftX + vinylDiameter * 0.46f)
                .coerceAtMost(deckWidth - rightCapsuleClearance - 16.dp)
            val pivotTargetY = (deckHeight / 2f + platterShiftY - vinylDiameter * 0.34f)
                .coerceAtLeast(16.dp)
            val armOffsetX = pivotTargetX - armImgWidth * TONEARM_PIVOT_FRACTION_X
            val armOffsetY = pivotTargetY - armImgHeight * TONEARM_PIVOT_FRACTION_Y

            val computeTonearmAngle: () -> Float = {
                val engagement = tonearmEngagementState.floatValue
                val durMs = currentDurProvider()
                val posMs = currentPosProvider()
                val progress = if (durMs > 0L) (posMs.toFloat() / durMs).coerceIn(0f, 1f) else 0f
                val playDeg = TONEARM_PLAY_START_DEG + (TONEARM_PLAY_END_DEG - TONEARM_PLAY_START_DEG) * progress
                TONEARM_REST_ANGLE_DEG + (playDeg - TONEARM_REST_ANGLE_DEG) * engagement +
                    needleDriftState.floatValue
            }

            // Sombra pre-desenfocada en CPU una sola vez (0 RenderEffect blur frame a frame!)
            tonearmShadowImg?.let { shBmp ->
                Image(
                    bitmap = shBmp,
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .offset(x = armOffsetX - 6.dp, y = armOffsetY + 8.dp)
                        .size(width = armImgWidth, height = armImgHeight)
                        .graphicsLayer {
                            rotationZ = computeTonearmAngle()
                            transformOrigin = TransformOrigin(TONEARM_PIVOT_FRACTION_X, TONEARM_PIVOT_FRACTION_Y)
                        }
                )
            }

            // Brazo metálico fotorrealista sobre su cardán
            val armBmp = tonearmImg
            if (armBmp != null) {
                Image(
                    bitmap = armBmp,
                    contentDescription = "Brazo fonocaptor",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .offset(x = armOffsetX, y = armOffsetY)
                        .size(width = armImgWidth, height = armImgHeight)
                        .graphicsLayer {
                            rotationZ = computeTonearmAngle()
                            transformOrigin = TransformOrigin(TONEARM_PIVOT_FRACTION_X, TONEARM_PIVOT_FRACTION_Y)
                        }
                )
            } else {
                Image(
                    painter = painterResource(id = R.drawable.tonearm),
                    contentDescription = "Brazo fonocaptor",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .offset(x = armOffsetX, y = armOffsetY)
                        .size(width = armImgWidth, height = armImgHeight)
                        .graphicsLayer {
                            rotationZ = computeTonearmAngle()
                            transformOrigin = TransformOrigin(TONEARM_PIVOT_FRACTION_X, TONEARM_PIVOT_FRACTION_Y)
                        }
                )
            }
        }

        // LAYER 4: Floating Liquid Glass Controls (horizontal bottom dock in optimized Portrait, right capsule otherwise)
        if (isCompactPortrait) {
            val dockShape = remember { ContinuousSquircle(26.dp) }
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 44.dp, start = 14.dp, end = 14.dp)
                    .shadow(14.dp, dockShape, spotColor = Color.Black.copy(alpha = 0.38f))
                    .izemRealBackdropGlass(
                        backdrop = deckSceneBackdrop,
                        shape = dockShape,
                        tintColor = colors.oakLight,
                        isLightTheme = !colors.isDark,
                        surfaceAlpha = if (colors.isDark) 0.50f else 0.62f,
                        blurDp = 10.dp,
                        refractionHeightDp = 16.dp,
                        refractionAmountDp = 22.dp
                    )
                    .border(
                        width = 0.9.dp,
                        brush = Brush.linearGradient(
                            listOf(
                                Color.White.copy(alpha = if (colors.isDark) 0.52f else 0.88f),
                                Color.White.copy(alpha = if (colors.isDark) 0.14f else 0.32f)
                            )
                        ),
                        shape = dockShape
                    )
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    CapsuleDeckIconButton(
                        size = 42.dp,
                        reduceMotion = reduceMotion,
                        onClick = {
                            IzemHaptics.tick(context)
                            onToggleLyrics()
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Lyrics,
                            contentDescription = "Letras",
                            tint = Color(0xFFFFF8EE),
                            modifier = Modifier.size(19.dp)
                        )
                    }

                    CapsuleDeckIconButton(
                        size = 42.dp,
                        reduceMotion = reduceMotion,
                        onClick = {
                            IzemHaptics.tick(context)
                            onPreviousTrack()
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SkipPrevious,
                            contentDescription = "Anterior",
                            tint = Color(0xFFFFF8EE),
                            modifier = Modifier.size(22.dp)
                        )
                    }

                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .shadow(8.dp, CircleShape, spotColor = Color.Black.copy(alpha = 0.40f))
                            .clip(CircleShape)
                            .background(Color(0xFF1F1B16))
                            .border(0.8.dp, Color.White.copy(alpha = 0.30f), CircleShape)
                            .appleSpringInteractive(enabled = !reduceMotion) {
                                IzemHaptics.click(context)
                                onTogglePlay()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (isPlaying) "Pausar" else "Reproducir",
                            tint = Color(0xFFF6ECDD),
                            modifier = Modifier.size(24.dp)
                        )
                    }

                    CapsuleDeckIconButton(
                        size = 42.dp,
                        reduceMotion = reduceMotion,
                        onClick = {
                            IzemHaptics.tick(context)
                            onNextTrack()
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SkipNext,
                            contentDescription = "Siguiente",
                            tint = Color(0xFFFFF8EE),
                            modifier = Modifier.size(22.dp)
                        )
                    }

                    CapsuleDeckIconButton(
                        size = 42.dp,
                        reduceMotion = reduceMotion,
                        onClick = {
                            IzemHaptics.tick(context)
                            onToggleQueue()
                        }
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                            contentDescription = "Cola",
                            tint = Color(0xFFFFF8EE),
                            modifier = Modifier.size(19.dp)
                        )
                    }

                    CapsuleDeckIconButton(
                        size = 42.dp,
                        reduceMotion = reduceMotion,
                        onClick = {
                            IzemHaptics.click(context)
                            onToggleFavorite()
                        }
                    ) {
                        val heartColor by animateColorAsState(
                            targetValue = if (isFavorite) Color(0xFFE11D48) else Color(0xFFFFF8EE),
                            label = "DeckHeartTint"
                        )
                        Icon(
                            imageVector = if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                            contentDescription = "Favorito",
                            tint = heartColor,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }
            }
        } else {
            val compactCapsule = deckHeight < 270.dp
            val capsuleBtnSize = if (compactCapsule) 48.dp else 48.dp
            val playPauseSize = if (compactCapsule) 56.dp else 58.dp
            val capsuleSpacing = if (compactCapsule) 2.dp else 4.dp

            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 8.dp, bottom = 20.dp)
                    .shadow(14.dp, ContinuousSquircle(28.dp), spotColor = Color.Black.copy(alpha = 0.38f))
                    .izemRealBackdropGlass(
                        backdrop = deckSceneBackdrop,
                        shape = ContinuousSquircle(28.dp),
                        tintColor = colors.oakLight,
                        isLightTheme = !colors.isDark,
                        surfaceAlpha = if (colors.isDark) 0.46f else 0.56f,
                        blurDp = 8.dp,
                        refractionHeightDp = 12.dp,
                        refractionAmountDp = 16.dp
                    )
                    .padding(vertical = 4.dp, horizontal = 4.dp)
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(capsuleSpacing)
                ) {
                    CapsuleDeckIconButton(
                        size = capsuleBtnSize,
                        reduceMotion = reduceMotion,
                        onClick = {
                            IzemHaptics.tick(context)
                            onToggleLyrics()
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Lyrics,
                            contentDescription = "Letras",
                            tint = colors.textPrimary,
                            modifier = Modifier.size(19.dp)
                        )
                    }

                    CapsuleDeckIconButton(
                        size = capsuleBtnSize,
                        reduceMotion = reduceMotion,
                        onClick = {
                            IzemHaptics.tick(context)
                            onToggleQueue()
                        }
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                            contentDescription = "Cola",
                            tint = colors.textPrimary,
                            modifier = Modifier.size(19.dp)
                        )
                    }

                    CapsuleDeckIconButton(
                        size = capsuleBtnSize,
                        reduceMotion = reduceMotion,
                        onClick = {
                            IzemHaptics.click(context)
                            onToggleFavorite()
                        }
                    ) {
                        val heartColor by animateColorAsState(
                            targetValue = if (isFavorite) Color(0xFFE11D48) else colors.textPrimary,
                            label = "DeckHeartTint"
                        )
                        Icon(
                            imageVector = if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                            contentDescription = "Favorito",
                            tint = heartColor,
                            modifier = Modifier.size(19.dp)
                        )
                    }

                    Box(
                        modifier = Modifier
                            .size(playPauseSize)
                            .shadow(8.dp, CircleShape, spotColor = Color.Black.copy(alpha = 0.35f))
                            .clip(CircleShape)
                            .background(Color(0xFF1F1B16))
                            .appleSpringInteractive(enabled = !reduceMotion) {
                                IzemHaptics.click(context)
                                onTogglePlay()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (isPlaying) "Pausar" else "Reproducir",
                            tint = Color(0xFFF6ECDD),
                            modifier = Modifier.size(25.dp)
                        )
                    }
                }
            }
        }

        // LAYER 5: Leaf Oak Seek Rail reading position solely inside Canvas draw & 1Hz derived timestamps
        TurntableOakSeekRail(
            positionProvider = currentPosProvider,
            durationProvider = currentDurProvider,
            onSeekTo = onSeekTo,
            fontFamily = fontFamily,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 2.dp)
        )
    }
}

@Composable
private fun TurntableOakSeekRail(
    positionProvider: () -> Long,
    durationProvider: () -> Long,
    onSeekTo: (Float) -> Unit,
    fontFamily: FontFamily,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val currentOnSeekTo by rememberUpdatedState(onSeekTo)
    var isDraggingScrub by remember { mutableStateOf(false) }
    val dragFractionState = remember { mutableFloatStateOf(0f) }

    // Timestamps recompose at most once per second (1Hz) instead of every 65ms
    val displayedSecond by remember {
        derivedStateOf {
            val dur = durationProvider()
            if (isDraggingScrub && dur > 0L) {
                ((dragFractionState.floatValue * dur).toLong() / 1000L).coerceAtLeast(0L)
            } else {
                (positionProvider() / 1000L).coerceAtLeast(0L)
            }
        }
    }
    val totalSecond by remember {
        derivedStateOf { (durationProvider() / 1000L).coerceAtLeast(0L) }
    }

    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = formatTurntableSeconds(displayedSecond),
            color = Color(0xFFF7EFE2),
            fontFamily = fontFamily,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            style = TextStyle(fontFeatureSettings = "tnum")
        )

        Canvas(
            modifier = Modifier
                .weight(1f)
                .height(48.dp)
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown(requireUnconsumed = false)
                        val durMs = durationProvider()
                        if (durMs > 0L && size.width > 0) {
                            try {
                                var nextFrac = (down.position.x / size.width).coerceIn(0f, 1f)
                                dragFractionState.floatValue = nextFrac
                                isDraggingScrub = true
                                IzemHaptics.tick(context)
                                var lastSeekEmitMs = System.currentTimeMillis()
                                currentOnSeekTo(nextFrac)

                                val pid = down.id
                                while (true) {
                                    val event = awaitPointerEvent()
                                    val change = event.changes.firstOrNull { it.id == pid } ?: break
                                    if (!change.pressed) break
                                    nextFrac = (change.position.x / size.width).coerceIn(0f, 1f)
                                    dragFractionState.floatValue = nextFrac
                                    val now = System.currentTimeMillis()
                                    if (now - lastSeekEmitMs >= 110L) {
                                        lastSeekEmitMs = now
                                        currentOnSeekTo(nextFrac)
                                    }
                                    change.consume()
                                }
                                currentOnSeekTo(dragFractionState.floatValue)
                            } finally {
                                isDraggingScrub = false
                            }
                        }
                    }
                }
        ) {
            val durMs = durationProvider()
            val posMs = positionProvider()
            val effectiveProgress = if (isDraggingScrub) {
                dragFractionState.floatValue
            } else if (durMs > 0L) {
                (posMs.toFloat() / durMs).coerceIn(0f, 1f)
            } else 0f

            val trackH = if (isDraggingScrub) 6.dp.toPx() else 4.dp.toPx()
            val cy = size.height / 2f
            val corner = CornerRadius(trackH / 2f, trackH / 2f)

            drawRoundRect(
                color = Color.White.copy(alpha = 0.24f),
                topLeft = Offset(0f, cy - trackH / 2f),
                size = Size(size.width, trackH),
                cornerRadius = corner
            )

            val fillW = (size.width * effectiveProgress).coerceIn(0f, size.width)
            drawRoundRect(
                color = Color(0xFFF7EFE2),
                topLeft = Offset(0f, cy - trackH / 2f),
                size = Size(fillW, trackH),
                cornerRadius = corner
            )

            if (durMs > 0L) {
                val thumbR = if (isDraggingScrub) 6.5.dp.toPx() else 5.dp.toPx()
                val cx = fillW.coerceIn(thumbR, (size.width - thumbR).coerceAtLeast(thumbR))
                drawCircle(
                    color = Color.Black.copy(alpha = 0.35f),
                    radius = thumbR + 1.5.dp.toPx(),
                    center = Offset(cx, cy + 1.dp.toPx())
                )
                drawCircle(
                    color = Color(0xFFFFFBF4),
                    radius = thumbR,
                    center = Offset(cx, cy)
                )
                drawCircle(
                    color = Color(0xFF3E2918),
                    radius = thumbR,
                    center = Offset(cx, cy),
                    style = androidx.compose.ui.graphics.drawscope.Stroke(width = 1.2.dp.toPx())
                )
            }
        }

        val remainingSecond = (totalSecond - displayedSecond).coerceAtLeast(0L)
        Text(
            text = "-${formatTurntableSeconds(remainingSecond)}",
            color = Color(0xFFF7EFE2),
            fontFamily = fontFamily,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            style = TextStyle(fontFeatureSettings = "tnum")
        )
    }
}

@Composable
private fun CapsuleDeckIconButton(
    size: androidx.compose.ui.unit.Dp,
    reduceMotion: Boolean,
    onClick: () -> Unit,
    content: @Composable () -> Unit
) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .appleSpringInteractive(enabled = !reduceMotion) { onClick() },
        contentAlignment = Alignment.Center
    ) {
        content()
    }
}

private fun formatTurntableSeconds(totalSeconds: Long): String {
    val safeSec = totalSeconds.coerceAtLeast(0L)
    val minutes = safeSec / 60L
    val seconds = safeSec % 60L
    return String.format("%02d:%02d", minutes, seconds)
}
