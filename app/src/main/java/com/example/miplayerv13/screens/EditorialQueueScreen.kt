package com.example.miplayerv13.screens

import com.example.miplayerv13.R
import androidx.compose.ui.res.stringResource
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import coil.compose.AsyncImage
import com.example.miplayerv13.audio.SleepTimerUiState
import com.example.miplayerv13.components.IzemMiniWaveVisualizer
import com.example.miplayerv13.components.appleSpringInteractive
import com.example.miplayerv13.database.TrackEntity
import com.example.miplayerv13.ui.liquidglass.ContinuousSquircle
import com.example.miplayerv13.ui.theme.IzemTheme
import com.example.miplayerv13.utils.IzemHaptics

/**
 * IZEM COLA INTERACTIVA — Cadena de reproducción unificada con Media3:
 * - Cabina activa arriba con disco giratorio.
 * - Bloque prioritario ("A continuación") alimentado por "Reproducir a continuación" / "Añadir a la cola".
 * - Arrastrar desde el tirador izquierdo (`DragHandle`) reordena en tiempo real cualquier tema siguiente
 *   en la cola sincronizada de ExoPlayer sin reiniciar el tema que suena.
 */
@Composable
fun EditorialQueueScreen(
    currentTrack: TrackEntity?,
    upcomingTracks: List<TrackEntity>,
    manualUpNextCount: Int,
    gaplessEnabled: Boolean,
    sleepTimerState: SleepTimerUiState,
    isPlaying: Boolean,
    activeAccent: Color,
    sfProFont: FontFamily,
    onPlayUpcoming: (TrackEntity) -> Unit,
    onMoveUpcoming: (fromUpcomingIdx: Int, toUpcomingIdx: Int) -> Unit,
    onRemoveUpcoming: (upcomingIdx: Int) -> Unit,
    onClearManualQueue: () -> Unit,
    onOpenFullPlayer: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = IzemTheme.colors
    val context = LocalContext.current
    val rowStepPx = with(LocalDensity.current) { 68.dp.toPx() }
    val clampedManualCount = manualUpNextCount.coerceIn(0, upcomingTracks.size)

    var draggedItemKey by remember { mutableStateOf<String?>(null) }
    var dragOffsetY by remember { mutableFloatStateOf(0f) }

    val upcomingKeyed = remember(upcomingTracks) {
        val counts = HashMap<String, Int>(upcomingTracks.size)
        upcomingTracks.map { t ->
            val occ = (counts[t.uri] ?: 0) + 1
            counts[t.uri] = occ
            "q_up_${t.uri}_$occ" to t
        }
    }

    val spinTrans = rememberInfiniteTransition(label = "QueueSpin")
    val spinDeg by spinTrans.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(2400, easing = LinearEasing), RepeatMode.Restart),
        label = "QueueSpinDeg"
    )

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 164.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item(key = "queue_header") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.nav_queue),
                        color = colors.textPrimary,
                        fontFamily = sfProFont,
                        fontSize = 30.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.8).sp
                    )
                    Text(
                        text = buildString {
                            append("${upcomingTracks.size} pistas siguientes")
                            if (gaplessEnabled) append(" · Gapless")
                            if (sleepTimerState.isActive) append(" · Sleep activo")
                        },
                        color = colors.textSecondary,
                        fontFamily = sfProFont,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (clampedManualCount > 0) {
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(colors.oakLight)
                            .clickable { onClearManualQueue() }
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.queue_clear_manual),
                            color = Color(0xFF1A1713),
                            fontFamily = sfProFont,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }

        if (currentTrack != null) {
            item(key = "queue_now_playing") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .shadow(
                            elevation = if (colors.isDark) 16.dp else 10.dp,
                            shape = ContinuousSquircle(22.dp),
                            spotColor = Color.Black.copy(alpha = 0.35f)
                        )
                        .clip(ContinuousSquircle(22.dp))
                        .background(
                            Brush.linearGradient(
                                listOf(Color(0xFFEBDAC0), Color(0xFFD5B78E))
                            )
                        )
                        .border(0.75.dp, colors.oakBorder, ContinuousSquircle(22.dp))
                        .appleSpringInteractive(enabled = true) { onOpenFullPlayer() }
                        .padding(14.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier.size(64.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(64.dp)
                                    .then(if (isPlaying) Modifier.graphicsLayer { rotationZ = spinDeg } else Modifier)
                                    .clip(CircleShape)
                                    .background(Color(0xFF121318))
                                    .border(1.dp, Color.White.copy(alpha = 0.35f), CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                if (currentTrack.albumArtPath != null) {
                                    AsyncImage(
                                        model = currentTrack.albumArtPath,
                                        contentDescription = currentTrack.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .size(34.dp)
                                            .clip(CircleShape)
                                    )
                                }
                                Box(
                                    modifier = Modifier
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(Color.White)
                                )
                            }
                        }

                        Spacer(modifier = Modifier.width(14.dp))

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (isPlaying) "Sonando en cabina" else "En pausa",
                                color = Color(0xFF5D462B),
                                fontFamily = sfProFont,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = currentTrack.title,
                                color = Color(0xFF1A1510),
                                fontFamily = sfProFont,
                                fontSize = 16.5.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = currentTrack.artist.ifBlank { "Artista desconocido" },
                                color = Color(0xFF4B3A26),
                                fontFamily = sfProFont,
                                fontSize = 12.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        if (isPlaying) {
                            IzemMiniWaveVisualizer(
                                isPlaying = true,
                                accentColor = Color(0xFF1A1510),
                                modifier = Modifier.padding(horizontal = 4.dp)
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.OpenInFull,
                                contentDescription = stringResource(R.string.queue_open_player),
                                tint = Color(0xFF1A1510),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }

        if (upcomingKeyed.isEmpty()) {
            item(key = "queue_empty_msg") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 28.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(R.string.queue_empty_hint),
                        color = colors.textSecondary,
                        fontFamily = sfProFont,
                        fontSize = 13.sp
                    )
                }
            }
        } else {
            item(key = "queue_hint_hdr") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (clampedManualCount > 0) {
                            stringResource(R.string.queue_up_next_manual, clampedManualCount)
                        } else {
                            stringResource(R.string.queue_up_next_session)
                        },
                        color = colors.textPrimary,
                        fontFamily = sfProFont,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = stringResource(R.string.queue_drag_hint),
                        color = colors.textMuted,
                        fontFamily = sfProFont,
                        fontSize = 11.5.sp
                    )
                }
            }

            itemsIndexed(
                items = upcomingKeyed.take(60),
                key = { _, (itemKey, _) -> itemKey }
            ) { idx, (itemKey, track) ->
                val isManual = idx < clampedManualCount
                val isDragging = draggedItemKey == itemKey
                val currentIdxState by rememberUpdatedState(idx)
                val maxIdxState by rememberUpdatedState(upcomingKeyed.lastIndex.coerceAtMost(59))
                val onMoveState by rememberUpdatedState(onMoveUpcoming)

                InteractiveQueueTrackRow(
                    position = idx + 1,
                    track = track,
                    isManual = isManual,
                    isDragging = isDragging,
                    dragOffsetY = if (isDragging) dragOffsetY else 0f,
                    hasNext = idx < upcomingKeyed.lastIndex.coerceAtMost(59),
                    accentColor = activeAccent,
                    sfProFont = sfProFont,
                    onPlay = { onPlayUpcoming(track) },
                    onRemove = { onRemoveUpcoming(currentIdxState) },
                    dragHandleModifier = Modifier.pointerInput(itemKey) {
                        detectDragGestures(
                            onDragStart = {
                                draggedItemKey = itemKey
                                dragOffsetY = 0f
                                IzemHaptics.tick(context)
                            },
                            onDrag = { change, dragAmount ->
                                change.consume()
                                dragOffsetY += dragAmount.y
                                val threshold = rowStepPx * 0.65f
                                val from = currentIdxState
                                if (dragOffsetY >= threshold && from < maxIdxState) {
                                    onMoveState(from, from + 1)
                                    dragOffsetY = (dragOffsetY - rowStepPx).coerceIn(-rowStepPx, rowStepPx)
                                    IzemHaptics.tick(context)
                                } else if (dragOffsetY <= -threshold && from > 0) {
                                    onMoveState(from, from - 1)
                                    dragOffsetY = (dragOffsetY + rowStepPx).coerceIn(-rowStepPx, rowStepPx)
                                    IzemHaptics.tick(context)
                                }
                            },
                            onDragEnd = {
                                if (draggedItemKey == itemKey) {
                                    draggedItemKey = null
                                    dragOffsetY = 0f
                                }
                            },
                            onDragCancel = {
                                if (draggedItemKey == itemKey) {
                                    draggedItemKey = null
                                    dragOffsetY = 0f
                                }
                            }
                        )
                    }
                )
            }
        }
    }
}

@Composable
private fun InteractiveQueueTrackRow(
    position: Int,
    track: TrackEntity,
    isManual: Boolean,
    isDragging: Boolean,
    dragOffsetY: Float,
    hasNext: Boolean,
    accentColor: Color,
    sfProFont: FontFamily,
    onPlay: () -> Unit,
    onRemove: () -> Unit,
    dragHandleModifier: Modifier
) {
    val colors = IzemTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .zIndex(if (isDragging) 10f else 0f)
            .graphicsLayer {
                translationY = dragOffsetY
                scaleX = if (isDragging) 1.02f else 1f
                scaleY = if (isDragging) 1.02f else 1f
            }
            .then(
                if (isDragging) {
                    Modifier
                        .shadow(16.dp, ContinuousSquircle(16.dp), spotColor = Color.Black.copy(alpha = 0.4f))
                        .clip(ContinuousSquircle(16.dp))
                        .background(colors.surfaceElevated)
                        .border(1.dp, accentColor.copy(alpha = 0.65f), ContinuousSquircle(16.dp))
                } else {
                    Modifier
                }
            )
            .height(IntrinsicSize.Min)
            .clickable { onPlay() }
            .padding(horizontal = if (isDragging) 6.dp else 0.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Left Connected Patch Chain Rail
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .width(34.dp)
                .fillMaxHeight()
        ) {
            Box(
                modifier = Modifier
                    .size(26.dp)
                    .clip(CircleShape)
                    .background(if (isManual) colors.oakLight else colors.surface)
                    .border(
                        1.dp,
                        if (isManual) colors.oakGrain else colors.divider,
                        CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "$position",
                    color = if (isManual) Color(0xFF1A1713) else colors.textSecondary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            if (hasNext && !isDragging) {
                Box(
                    modifier = Modifier
                        .width(1.5.dp)
                        .weight(1f)
                        .defaultMinSize(minHeight = 20.dp)
                        .background(if (isManual) colors.oakGrain.copy(alpha = 0.45f) else colors.divider)
                )
            }
        }

        Spacer(modifier = Modifier.width(8.dp))

        Row(
            modifier = Modifier
                .weight(1f)
                .padding(bottom = if (isDragging) 4.dp else 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(ContinuousSquircle(10.dp))
                    .background(colors.surfaceElevated),
                contentAlignment = Alignment.Center
            ) {
                if (track.albumArtPath != null) {
                    AsyncImage(
                        model = track.albumArtPath,
                        contentDescription = track.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(Icons.Rounded.MusicNote, null, tint = colors.oakGrain, modifier = Modifier.size(19.dp))
                }
            }

            Spacer(modifier = Modifier.width(10.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = track.title,
                    color = colors.textPrimary,
                    fontFamily = sfProFont,
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val unknownArtistLabel = stringResource(R.string.common_unknown_artist)
                val upNextSuffix = stringResource(R.string.queue_up_next_session)
                Text(
                    text = buildString {
                        append(track.artist.ifBlank { unknownArtistLabel })
                        if (isManual) append(" · ").append(upNextSuffix)
                    },
                    color = if (isManual) colors.accentText else colors.textSecondary,
                    fontFamily = sfProFont,
                    fontSize = 11.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .clickable { onRemove() },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = stringResource(R.string.queue_remove_cd),
                    tint = colors.textSecondary,
                    modifier = Modifier.size(17.dp)
                )
            }

            Box(
                modifier = dragHandleModifier
                    .size(48.dp),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.DragHandle,
                    contentDescription = stringResource(R.string.queue_drag_cd),
                    tint = if (isDragging) accentColor else colors.textSecondary,
                    modifier = Modifier.size(21.dp)
                )
            }
        }
    }
}
