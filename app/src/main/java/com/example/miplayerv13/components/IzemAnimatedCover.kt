package com.example.miplayerv13.components

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.example.miplayerv13.R
import com.example.miplayerv13.data.AlbumLinerNotesRepository
import com.example.miplayerv13.utils.izemStr
import com.example.miplayerv13.data.AlbumLinerNotesResult
import com.example.miplayerv13.data.LinerNotesSource
import com.example.miplayerv13.database.TrackEntity
import com.example.miplayerv13.ui.liquidglass.ContinuousSquircle
import com.example.miplayerv13.ui.theme.IzemTheme
import com.example.miplayerv13.utils.formatTime
import kotlinx.coroutines.flow.first
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

// =========================================================================================
// 1. MODELOS Y MATEMÁTICA PURA DE PORTADAS ANIMADAS (100% TESTEABLE EN JVM)
// =========================================================================================

enum class AnimatedCoverStyle(val label: String, val subtitle: String) {
    OFF("Estática", "Portada fija sin movimiento"),
    LIVING_BREATH("Respiración Viva", "Zoom cinematográfico suave al ritmo"),
    HOLOGRAPHIC_FOIL("Lámina Vinilo", "Movimiento vivo 3D + reflejo especular físico")
}

data class AnimatedCoverTransform(
    val scale: Float,
    val translationXRatio: Float,
    val translationYRatio: Float,
    val rotationXDeg: Float,
    val rotationYDeg: Float,
    val sheenProgress: Float,
    val auraAlpha: Float
)

internal fun computeAnimatedCoverTransform(
    phaseSec: Float,
    activityFactor: Float,
    style: AnimatedCoverStyle,
    reduceMotion: Boolean
): AnimatedCoverTransform {
    val safePhase = if (phaseSec.isFinite()) phaseSec else 0f
    val act = if (activityFactor.isFinite()) activityFactor.coerceIn(0f, 1f) else 0f
    if (reduceMotion || style == AnimatedCoverStyle.OFF || act <= 0.001f) {
        return AnimatedCoverTransform(
            scale = 1f,
            translationXRatio = 0f,
            translationYRatio = 0f,
            rotationXDeg = 0f,
            rotationYDeg = 0f,
            sheenProgress = -1f,
            auraAlpha = 0f
        )
    }

    val breathWave = 0.5f + 0.5f * sin(safePhase * 0.58f)
    val scale = 1f + (0.015f + 0.040f * breathWave) * act
    val tx = sin(safePhase * 0.31f) * 0.014f * act
    val ty = cos(safePhase * 0.24f) * 0.012f * act

    return when (style) {
        AnimatedCoverStyle.OFF -> AnimatedCoverTransform(1f, 0f, 0f, 0f, 0f, -1f, 0f)
        AnimatedCoverStyle.LIVING_BREATH -> AnimatedCoverTransform(
            scale = scale,
            translationXRatio = tx,
            translationYRatio = ty,
            rotationXDeg = 0f,
            rotationYDeg = 0f,
            sheenProgress = -1f,
            auraAlpha = (0.14f + 0.14f * breathWave) * act
        )
        AnimatedCoverStyle.HOLOGRAPHIC_FOIL -> {
            val cycleSec = 7.5f
            val mod = ((safePhase % cycleSec) + cycleSec) % cycleSec
            val sheen = if (mod in 0f..1.8f) mod / 1.8f else -1f
            val rotX = cos(safePhase * 0.42f) * 2.2f * act
            val rotY = sin(safePhase * 0.37f) * 2.4f * act
            AnimatedCoverTransform(
                scale = scale,
                translationXRatio = tx,
                translationYRatio = ty,
                rotationXDeg = rotX,
                rotationYDeg = rotY,
                sheenProgress = sheen,
                auraAlpha = (0.18f + 0.20f * breathWave) * act
            )
        }
    }
}

/**
 * Determina si el punto (px, py) cae dentro del cuadrilátero [quad] de 8 floats (TL, TR, BR, BL),
 * soportando tanto orden horario como antihorario.
 */
internal fun isPointInsideQuad(px: Float, py: Float, quad: FloatArray): Boolean {
    if (quad.size < 8) return false
    var hasPos = false
    var hasNeg = false
    for (i in 0 until 4) {
        val x1 = quad[i * 2]
        val y1 = quad[i * 2 + 1]
        val ni = (i + 1) % 4
        val x2 = quad[ni * 2]
        val y2 = quad[ni * 2 + 1]
        val cross = (x2 - x1) * (py - y1) - (y2 - y1) * (px - x1)
        if (cross > 0f) hasPos = true
        if (cross < 0f) hasNeg = true
        if (hasPos && hasNeg) return false
    }
    return hasPos || hasNeg
}

/** Calcula etiqueta física de LP: "Cara A · Surco 01" / "Disco 2 · Cara B · Surco 08". */
internal fun resolveVinylSideLabel(
    trackIndexInAlbum: Int,
    totalAlbumTracks: Int,
    discNumber: Int = 1
): String {
    val safeTotal = totalAlbumTracks.coerceAtLeast(1)
    val safeIndex = trackIndexInAlbum.coerceIn(0, safeTotal - 1)
    val sideASize = (safeTotal + 1) / 2
    val side = if (safeIndex < sideASize) "Cara A" else "Cara B"
    val groove = (safeIndex + 1).toString().padStart(2, '0')
    val discPrefix = if (discNumber > 1) "Disco $discNumber · " else ""
    return "$discPrefix$side · Surco $groove"
}

// =========================================================================================
// 2. COMPOSABLE GPU DE PORTADA ANIMADA (0 RECOMPOSICIONES POR FRAME)
// =========================================================================================

@Composable
fun IzemAnimatedAlbumCover(
    artworkModel: Any?,
    contentDescription: String?,
    isPlaying: Boolean,
    isVisible: Boolean = true,
    style: AnimatedCoverStyle = AnimatedCoverStyle.HOLOGRAPHIC_FOIL,
    accentColor: Color,
    cornerRadius: Dp = 24.dp,
    showBookletHint: Boolean = false,
    onOpenBooklet: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val colors = IzemTheme.colors
    val reduceMotion = rememberSystemReduceMotion()
    val density = LocalDensity.current.density

    val phaseSecState = remember { mutableFloatStateOf(0f) }
    val activityState = remember { mutableFloatStateOf(if (isPlaying && !reduceMotion && style != AnimatedCoverStyle.OFF) 1f else 0f) }

    val playingState by rememberUpdatedState(isPlaying)
    val visibleState by rememberUpdatedState(isVisible)
    val reduceState by rememberUpdatedState(reduceMotion)
    val styleState by rememberUpdatedState(style)

    LaunchedEffect(Unit) {
        while (true) {
            val activeNow = visibleState && !reduceState && styleState != AnimatedCoverStyle.OFF
            val needsLoop = activeNow && (playingState || activityState.floatValue > 0.005f)
            if (!needsLoop) {
                if (!playingState || reduceState || styleState == AnimatedCoverStyle.OFF) {
                    activityState.floatValue = 0f
                }
                snapshotFlow {
                    visibleState && !reduceState && styleState != AnimatedCoverStyle.OFF &&
                        (playingState || activityState.floatValue > 0.005f)
                }.first { it }
            }

            var lastNs = withFrameNanos { it }
            while (visibleState && !reduceState && styleState != AnimatedCoverStyle.OFF) {
                if (!playingState && activityState.floatValue <= 0.005f) {
                    activityState.floatValue = 0f
                    break
                }
                withFrameNanos { nowNs ->
                    val dt = ((nowNs - lastNs) / 1_000_000_000f).coerceIn(0f, 0.05f)
                    lastNs = nowNs
                    val targetAct = if (playingState) 1f else 0f
                    val k = if (playingState) 3.2f else 2.6f
                    activityState.floatValue += (targetAct - activityState.floatValue) * (1f - exp(-k * dt))
                    phaseSecState.floatValue = (phaseSecState.floatValue + dt) % 3600f
                }
            }
        }
    }

    val shape = remember(cornerRadius) { ContinuousSquircle(cornerRadius) }

    Box(
        modifier = modifier
            .graphicsLayer {
                val t = computeAnimatedCoverTransform(
                    phaseSec = phaseSecState.floatValue,
                    activityFactor = activityState.floatValue,
                    style = styleState,
                    reduceMotion = reduceState
                )
                cameraDistance = 12f * density
                rotationX = t.rotationXDeg
                rotationY = t.rotationYDeg
            }
    ) {
        // Halo cromático vivo tras la carátula (sin recomposición)
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = 1.09f
                    scaleY = 1.09f
                    val t = computeAnimatedCoverTransform(
                        phaseSec = phaseSecState.floatValue,
                        activityFactor = activityState.floatValue,
                        style = styleState,
                        reduceMotion = reduceState
                    )
                    alpha = t.auraAlpha
                }
        ) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(accentColor.copy(alpha = 0.65f), Color.Transparent),
                    center = Offset(size.width * 0.5f, size.height * 0.55f),
                    radius = size.minDimension * 0.62f
                )
            )
        }

        // Funda física recortada + zoom cinematográfico + reflejo especular
        Box(
            modifier = Modifier
                .fillMaxSize()
                .shadow(
                    elevation = if (colors.isDark) 26.dp else 18.dp,
                    shape = shape,
                    spotColor = Color.Black.copy(alpha = 0.42f)
                )
                .clip(shape)
                .background(colors.surfaceElevated)
                .border(0.9.dp, colors.oakBorder, shape),
            contentAlignment = Alignment.Center
        ) {
            Crossfade(
                targetState = artworkModel,
                animationSpec = tween(durationMillis = 420),
                label = "AnimatedCoverCrossfade",
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        val t = computeAnimatedCoverTransform(
                            phaseSec = phaseSecState.floatValue,
                            activityFactor = activityState.floatValue,
                            style = styleState,
                            reduceMotion = reduceState
                        )
                        scaleX = t.scale
                        scaleY = t.scale
                        translationX = size.width * t.translationXRatio
                        translationY = size.height * t.translationYRatio
                    }
            ) { resolvedModel ->
                if (resolvedModel != null) {
                    AsyncImage(
                        model = resolvedModel,
                        contentDescription = contentDescription,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Brush.linearGradient(listOf(colors.oakLight.copy(alpha = 0.25f), colors.surfaceElevated))),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.MusicNote,
                            contentDescription = null,
                            tint = colors.oakGrain,
                            modifier = Modifier.size(68.dp)
                        )
                    }
                }
            }

            // Capa física fija de lomo de cartón, bisel superior y destello holográfico
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .drawWithContent {
                        drawContent()
                        val w = size.width
                        val h = size.height
                        if (w <= 0f || h <= 0f) return@drawWithContent

                        // Hendidura sutil de lomo izquierdo de funda de vinilo
                        drawRect(
                            brush = Brush.horizontalGradient(
                                colors = listOf(
                                    Color.Black.copy(alpha = 0.22f),
                                    Color.White.copy(alpha = 0.10f),
                                    Color.Transparent
                                ),
                                startX = 0f,
                                endX = w * 0.065f
                            )
                        )

                        // Luz especular superior sutil
                        drawRect(
                            brush = Brush.verticalGradient(
                                colors = listOf(
                                    Color.White.copy(alpha = 0.12f),
                                    Color.Transparent
                                ),
                                startY = 0f,
                                endY = h * 0.14f
                            )
                        )

                        val t = computeAnimatedCoverTransform(
                            phaseSec = phaseSecState.floatValue,
                            activityFactor = activityState.floatValue,
                            style = styleState,
                            reduceMotion = reduceState
                        )
                        if (t.sheenProgress in 0f..1f) {
                            val bandCenter = -w * 0.35f + (w * 1.7f) * t.sheenProgress
                            val bandWidth = w * 0.34f
                            drawRect(
                                brush = Brush.linearGradient(
                                    colors = listOf(
                                        Color.Transparent,
                                        Color(0xFFFFF4DC).copy(alpha = 0.24f),
                                        accentColor.copy(alpha = 0.14f),
                                        Color.Transparent
                                    ),
                                    start = Offset(bandCenter - bandWidth, 0f),
                                    end = Offset(bandCenter + bandWidth, h)
                                )
                            )
                        }
                    }
            )

            if (showBookletHint && onOpenBooklet != null) {
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(10.dp)
                        .clip(CircleShape)
                        .background(Color(0xB8140E09))
                        .border(0.75.dp, Color(0x55FFDFBA), CircleShape)
                        .clickable { onOpenBooklet() }
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoStories,
                        contentDescription = "Abrir libreto del álbum",
                        tint = Color(0xFFFFF4E3),
                        modifier = Modifier.size(13.dp)
                    )
                    Text(
                        text = "Libreto",
                        color = Color(0xFFFFF4E3),
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }
        }
    }
}

// =========================================================================================
// 3. LIBRETO / FUNDA FÍSICA INTERACTIVA 3D (GIRO 180° ANVERSO <-> CONTRAPORTADA)
// =========================================================================================

@Composable
fun IzemSleeveBookletSheet(
    albumTitle: String,
    artist: String,
    year: String,
    genre: String,
    artworkModel: Any?,
    currentTrack: TrackEntity?,
    albumTracks: List<TrackEntity>,
    sampleRateHz: Int,
    bitDepth: Int,
    bitrateKbps: Int,
    replayGainDb: Float,
    activeProfileName: String,
    coverStyle: AnimatedCoverStyle,
    isPlaying: Boolean,
    accentColor: Color,
    sfProFont: FontFamily,
    onPlayTrack: (TrackEntity) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val colors = IzemTheme.colors
    val haptics = LocalHapticFeedback.current
    val density = LocalDensity.current.density

    var isFlippedToBack by remember { mutableStateOf(false) }
    var linerNotes by remember(currentTrack?.uri, albumTitle, artist) { mutableStateOf<AlbumLinerNotesResult?>(null) }
    var isLoadingNotes by remember(currentTrack?.uri, albumTitle, artist) { mutableStateOf(false) }
    LaunchedEffect(isFlippedToBack, currentTrack?.uri, albumTitle, artist) {
        if (isFlippedToBack && linerNotes == null && !isLoadingNotes) {
            isLoadingNotes = true
            linerNotes = AlbumLinerNotesRepository.loadAlbumLinerNotes(
                context = context,
                trackUri = currentTrack?.uri,
                albumTitle = albumTitle,
                artistName = artist,
                onlineAllowed = true
            )
            isLoadingNotes = false
        }
    }
    val flipRotation by animateFloatAsState(
        targetValue = if (isFlippedToBack) 180f else 0f,
        animationSpec = spring(dampingRatio = 0.82f, stiffness = 240f),
        label = "SleeveFlipRotation"
    )

    val orderedTracks = remember(albumTracks) {
        albumTracks.sortedWith(
            compareBy<TrackEntity> { it.discNumber.coerceAtLeast(1) }
                .thenBy { if (it.trackNumber > 0) it.trackNumber else Int.MAX_VALUE }
                .thenBy { it.title.lowercase() }
        )
    }
    val currentIdx = remember(orderedTracks, currentTrack?.uri) {
        orderedTracks.indexOfFirst { it.uri == currentTrack?.uri }.coerceAtLeast(0)
    }
    val sideLabel = remember(currentIdx, orderedTracks.size, currentTrack?.discNumber) {
        resolveVinylSideLabel(
            trackIndexInAlbum = currentIdx,
            totalAlbumTracks = orderedTracks.size.coerceAtLeast(1),
            discNumber = currentTrack?.discNumber ?: 1
        )
    }

    val verifiedSpecs = remember(currentTrack, sampleRateHz, bitDepth, bitrateKbps, replayGainDb, activeProfileName) {
        buildList {
            val fmt = currentTrack?.format?.uppercase().orEmpty()
            if (fmt.isNotBlank()) add("Formato" to fmt)
            val sr = sampleRateHz.takeIf { it > 0 } ?: currentTrack?.sampleRateHz ?: 0
            if (sr > 0) add("Frecuencia" to String.format("%.1f kHz", sr / 1000f))
            val bd = bitDepth.takeIf { it > 0 } ?: currentTrack?.bitDepth ?: 0
            if (bd > 0) add("Resolución" to "$bd-bit")
            val br = bitrateKbps.takeIf { it > 0 } ?: currentTrack?.bitrateKbps ?: 0
            if (br > 0) add("Bitrate" to "$br kbps")
            val sizeBytes = currentTrack?.fileSizeBytes ?: 0L
            if (sizeBytes > 0L) add("Tamaño" to String.format("%.1f MB", sizeBytes / (1024f * 1024f)))
            if (abs(replayGainDb) > 0.05f) {
                val sign = if (replayGainDb > 0f) "+" else ""
                add("ReplayGain" to String.format("%s%.1f dB", sign, replayGainDb))
            }
            if (activeProfileName.isNotBlank()) add("Perfil Audio" to activeProfileName)
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.78f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss
                ),
            contentAlignment = Alignment.Center
        ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 16.dp)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) {},
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Cabecera compacta
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = izemStr(if (isFlippedToBack) R.string.booklet_back_tag else R.string.booklet_front_tag),
                        color = Color(0xFFE7D3BA),
                        fontFamily = sfProFont,
                        fontSize = 10.5.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.1.sp
                    )
                    Text(
                        text = albumTitle.ifBlank { currentTrack?.title ?: "Álbum" },
                        color = Color.White,
                        fontFamily = sfProFont,
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.14f))
                ) {
                    Icon(Icons.Rounded.Close, "Cerrar libreto", tint = Color.White, modifier = Modifier.size(19.dp))
                }
            }

            // Funda 3D con giro de 180° en eje Y
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 340.dp, max = 460.dp)
                    .graphicsLayer {
                        cameraDistance = 14f * density
                        rotationY = flipRotation
                    },
                contentAlignment = Alignment.Center
            ) {
                if (flipRotation <= 90f) {
                    // ANVERSO (0°)
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .clickable {
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                isFlippedToBack = true
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        IzemAnimatedAlbumCover(
                            artworkModel = artworkModel,
                            contentDescription = albumTitle,
                            isPlaying = isPlaying,
                            isVisible = true,
                            style = coverStyle,
                            accentColor = accentColor,
                            cornerRadius = 20.dp,
                            modifier = Modifier
                                .fillMaxWidth(0.92f)
                                .aspectRatio(1f)
                        )
                    }
                } else {
                    // REVERSO (180° contrarrotado para texto legible)
                    val backShape = ContinuousSquircle(22.dp)
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer { rotationY = 180f }
                            .shadow(24.dp, backShape, spotColor = Color.Black.copy(alpha = 0.6f))
                            .clip(backShape)
                            .background(
                                Brush.verticalGradient(
                                    listOf(Color(0xFF1E1914), Color(0xFF14110E))
                                )
                            )
                            .border(1.dp, Color(0x45DFBE91), backShape)
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        // Título editorial + Cara A/B
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Top
                        ) {
                            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                                Text(
                                    text = albumTitle.ifBlank { "Álbum local" },
                                    color = Color(0xFFFFF6EA),
                                    fontFamily = sfProFont,
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val meta = buildList {
                                    if (artist.isNotBlank()) add(artist)
                                    if (year.isNotBlank() && year != "Sin año" && year != "----") add(year)
                                    if (genre.isNotBlank() && !genre.equals("Desconocido", true)) add(genre)
                                }.joinToString(" · ")
                                Text(
                                    text = meta,
                                    color = Color(0xFFCBB69E),
                                    fontFamily = sfProFont,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color(0x28DFBE91))
                                    .border(0.75.dp, Color(0x55DFBE91), RoundedCornerShape(8.dp))
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            ) {
                                Text(
                                    text = sideLabel,
                                    color = Color(0xFFDFBE91),
                                    fontFamily = sfProFont,
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.Bold,
                                    style = TextStyle(fontFeatureSettings = "tnum")
                                )
                            }
                        }

                        // Ficha técnica verificada
                        if (verifiedSpecs.isNotEmpty()) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(ContinuousSquircle(14.dp))
                                    .background(Color.White.copy(alpha = 0.05f))
                                    .border(0.75.dp, Color.White.copy(alpha = 0.10f), ContinuousSquircle(14.dp))
                                    .padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                verifiedSpecs.chunked(2).forEach { pair ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                                    ) {
                                        pair.forEach { (k, v) ->
                                            Row(
                                                modifier = Modifier.weight(1f),
                                                horizontalArrangement = Arrangement.SpaceBetween
                                            ) {
                                                Text(k, color = Color(0xFF9E8E7C), fontFamily = sfProFont, fontSize = 11.sp)
                                                Text(
                                                    text = v,
                                                    color = Color(0xFFFFF2E2),
                                                    fontFamily = FontFamily.Monospace,
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.SemiBold,
                                                    style = TextStyle(fontFeatureSettings = "tnum")
                                                )
                                            }
                                        }
                                        if (pair.size == 1) Spacer(modifier = Modifier.weight(1f))
                                    }
                                }
                            }
                        }

                        // Lista de surcos Cara A / Cara B
                        val sideASize = (orderedTracks.size + 1) / 2
                        Text(
                            text = "ÍNDICE DEL VINILO (${orderedTracks.size} PISTAS)",
                            color = Color(0xFFDFBE91),
                            fontFamily = sfProFont,
                            fontSize = 10.5.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.9.sp
                        )

                        LazyColumn(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            item(key = "booklet_liner_notes") {
                                val loaded = linerNotes
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(bottom = 10.dp)
                                        .clip(ContinuousSquircle(12.dp))
                                        .background(Color.White.copy(alpha = 0.06f))
                                        .border(0.75.dp, Color(0x28DFBE91), ContinuousSquircle(12.dp))
                                        .padding(11.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = izemStr(R.string.booklet_liner_notes_title),
                                            color = Color(0xFFDFBE91),
                                            fontFamily = sfProFont,
                                            fontSize = 9.5.sp,
                                            fontWeight = FontWeight.Bold,
                                            letterSpacing = 0.8.sp
                                        )
                                        if (loaded != null && loaded.source != LinerNotesSource.NONE) {
                                            Text(
                                                text = loaded.source.badgeLabel,
                                                color = if (loaded.source == LinerNotesSource.EMBEDDED) Color(0xFF86EFAC) else Color(0xFF93C5FD),
                                                fontFamily = sfProFont,
                                                fontSize = 9.5.sp,
                                                fontWeight = FontWeight.SemiBold
                                            )
                                        }
                                    }
                                    when {
                                        isLoadingNotes -> {
                                            Text(
                                                text = izemStr(R.string.booklet_notes_loading),
                                                color = Color(0xFFA89989),
                                                fontFamily = sfProFont,
                                                fontSize = 11.5.sp
                                            )
                                        }
                                        loaded != null && loaded.text.isNotBlank() -> {
                                            Text(
                                                text = loaded.text,
                                                color = Color(0xFFE7DED3),
                                                fontFamily = sfProFont,
                                                fontSize = 11.5.sp,
                                                lineHeight = 16.sp,
                                                maxLines = 6,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                            if (loaded.copyrightOrLabel.isNotBlank()) {
                                                Text(
                                                    text = loaded.copyrightOrLabel,
                                                    color = Color(0xFF9E8E7C),
                                                    fontFamily = sfProFont,
                                                    fontSize = 10.sp,
                                                    lineHeight = 13.sp
                                                )
                                            }
                                        }
                                        else -> {
                                            Text(
                                                text = izemStr(R.string.booklet_notes_empty),
                                                color = Color(0xFF9E8E7C),
                                                fontFamily = sfProFont,
                                                fontSize = 11.sp
                                            )
                                        }
                                    }
                                }
                            }
                            itemsIndexed(
                                orderedTracks,
                                key = { idx, t -> "booklet_${idx}_${t.uri}" }
                            ) { idx, track ->
                                if (idx == 0 || idx == sideASize) {
                                    Text(
                                        text = izemStr(if (idx == 0) R.string.booklet_side_a else R.string.booklet_side_b),
                                        color = Color(0xFF9E8E7C),
                                        fontFamily = sfProFont,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        letterSpacing = 0.8.sp,
                                        modifier = Modifier.padding(top = if (idx == 0) 0.dp else 8.dp, bottom = 3.dp)
                                    )
                                }
                                val isActive = track.uri == currentTrack?.uri
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(ContinuousSquircle(10.dp))
                                        .background(if (isActive) accentColor.copy(alpha = 0.22f) else Color.Transparent)
                                        .clickable { onPlayTrack(track) }
                                        .padding(horizontal = 8.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = (idx + 1).toString().padStart(2, '0'),
                                        color = if (isActive) Color(0xFFFFD8A6) else Color(0xFF8C7D6C),
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        style = TextStyle(fontFeatureSettings = "tnum"),
                                        modifier = Modifier.width(26.dp)
                                    )
                                    Text(
                                        text = track.title,
                                        color = if (isActive) Color.White else Color(0xFFE7DED3),
                                        fontFamily = sfProFont,
                                        fontSize = 13.sp,
                                        fontWeight = if (isActive) FontWeight.Bold else FontWeight.Normal,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f).padding(end = 8.dp)
                                    )
                                    if (track.durationMs > 0L) {
                                        Text(
                                            text = track.durationMs.formatTime(),
                                            color = Color(0xFFA89989),
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 11.sp,
                                            style = TextStyle(fontFeatureSettings = "tnum")
                                        )
                                    }
                                }
                                if (idx < orderedTracks.lastIndex && idx + 1 != sideASize) {
                                    HorizontalDivider(color = Color.White.copy(alpha = 0.06f))
                                }
                            }
                        }
                    }
                }
            }

            // Botón principal de giro
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(Color(0xFFDFBE91))
                    .clickable {
                        haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        isFlippedToBack = !isFlippedToBack
                    }
                    .padding(horizontal = 20.dp, vertical = 11.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Flip,
                    contentDescription = null,
                    tint = Color(0xFF1A1510),
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = izemStr(if (isFlippedToBack) R.string.booklet_flip_to_front else R.string.booklet_flip_to_back),
                    color = Color(0xFF1A1510),
                    fontFamily = sfProFont,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
    }
}
