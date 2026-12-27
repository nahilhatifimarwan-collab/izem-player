package com.example.miplayerv13.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.example.miplayerv13.data.RediscoverEngine
import com.example.miplayerv13.database.PlaybackHistoryEvent
import com.example.miplayerv13.database.TrackEntity
import com.example.miplayerv13.ui.liquidglass.ContinuousSquircle
import com.example.miplayerv13.ui.theme.IzemTheme

/**
 * Visual History & "Rediscover" forgotten gems sheet (#14 Roadmap).
 */
@Composable
fun IzemRediscoverSheet(
    allTracks: List<TrackEntity>,
    historyEvents: List<PlaybackHistoryEvent>,
    accentColor: Color,
    isSpanish: Boolean,
    sfProFont: FontFamily,
    onPlayTrack: (TrackEntity, List<TrackEntity>) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = IzemTheme.colors
    var selectedTab by remember { mutableIntStateOf(0) } // 0 = Rediscover, 1 = History
    val nowMs = remember { System.currentTimeMillis() }

    val rediscoverPicks = remember(allTracks, historyEvents) {
        RediscoverEngine.buildRediscoverPicks(allTracks, historyEvents, nowMs, minAgeDays = 7, limit = 20)
    }
    val historyTimeline = remember(allTracks, historyEvents) {
        RediscoverEngine.buildRecentHistoryTimeline(allTracks, historyEvents, limit = 30)
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.56f))
                .clickable(onClick = onDismiss),
            contentAlignment = Alignment.Center
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth(0.94f)
                    .widthIn(max = 460.dp)
                    .fillMaxHeight(0.80f)
                    .clip(ContinuousSquircle(26.dp))
                    .background(colors.surface.copy(alpha = 0.97f))
                    .border(1.dp, colors.divider, ContinuousSquircle(26.dp))
                    .clickable(enabled = false) {}
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(Icons.Rounded.History, null, tint = colors.accentText, modifier = Modifier.size(22.dp))
                        Text(
                            text = if (isSpanish) "Historial y Redescubrir" else "History & Rediscover",
                            color = colors.textPrimary,
                            fontFamily = sfProFont,
                            fontWeight = FontWeight.Bold,
                            fontSize = 18.sp
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Rounded.Close, "Close", tint = colors.textPrimary)
                    }
                }

                // Segmented tabs: Forgotten Gems | Visual History
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(ContinuousSquircle(14.dp))
                        .background(colors.surfaceElevated)
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    listOf(
                        0 to (if (isSpanish) "Olvidadas (${rediscoverPicks.size})" else "Rediscover (${rediscoverPicks.size})"),
                        1 to (if (isSpanish) "Historial (${historyTimeline.size})" else "History (${historyTimeline.size})")
                    ).forEach { (idx, label) ->
                        val active = selectedTab == idx
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(ContinuousSquircle(10.dp))
                                .background(if (active) colors.textPrimary else Color.Transparent)
                                .clickable { selectedTab = idx }
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = label,
                                color = if (active) colors.surface else colors.textSecondary,
                                fontFamily = sfProFont,
                                fontSize = 12.5.sp,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
                            )
                        }
                    }
                }

                if (selectedTab == 0) {
                    if (rediscoverPicks.isNotEmpty()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(CircleShape)
                                    .background(accentColor)
                                    .clickable {
                                        onPlayTrack(rediscoverPicks.first(), rediscoverPicks)
                                        onDismiss()
                                    }
                                    .padding(vertical = 9.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Rounded.PlayArrow, null, tint = Color(0xFF140F0A), modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = if (isSpanish) "Reproducir todas" else "Play all",
                                    color = Color(0xFF140F0A),
                                    fontFamily = sfProFont,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Row(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(CircleShape)
                                    .background(colors.surfaceElevated)
                                    .border(0.75.dp, colors.divider, CircleShape)
                                    .clickable {
                                        val shuffled = rediscoverPicks.shuffled()
                                        onPlayTrack(shuffled.first(), shuffled)
                                        onDismiss()
                                    }
                                    .padding(vertical = 9.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Rounded.Shuffle, null, tint = colors.textPrimary, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = if (isSpanish) "Aleatorio" else "Shuffle",
                                    color = colors.textPrimary,
                                    fontFamily = sfProFont,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }

                    if (rediscoverPicks.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (isSpanish) "Aún no hay canciones olvidadas en tu biblioteca." else "No forgotten gems found in your library yet.",
                                color = colors.textMuted,
                                fontFamily = sfProFont,
                                fontSize = 13.sp
                            )
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            items(rediscoverPicks, key = { "redisc_${it.uri}" }) { track ->
                                RediscoverTrackRow(
                                    track = track,
                                    metaRight = track.format.uppercase().ifBlank { "AUDIO" },
                                    sfProFont = sfProFont,
                                    onClick = {
                                        onPlayTrack(track, rediscoverPicks)
                                        onDismiss()
                                    }
                                )
                            }
                        }
                    }
                } else {
                    if (historyTimeline.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = if (isSpanish) "Aún no hay escuchas registradas en el historial." else "No listening history recorded yet.",
                                color = colors.textMuted,
                                fontFamily = sfProFont,
                                fontSize = 13.sp
                            )
                        }
                    } else {
                        val queue = historyTimeline.map { it.track }
                        LazyColumn(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            items(historyTimeline, key = { "hist_${it.track.uri}_${it.lastPlayedAtMs}" }) { item ->
                                RediscoverTrackRow(
                                    track = item.track,
                                    metaRight = RediscoverEngine.formatRelativeDayLabel(item.lastPlayedAtMs, nowMs, isSpanish),
                                    sfProFont = sfProFont,
                                    onClick = {
                                        onPlayTrack(item.track, queue)
                                        onDismiss()
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RediscoverTrackRow(
    track: TrackEntity,
    metaRight: String,
    sfProFont: FontFamily,
    onClick: () -> Unit
) {
    val colors = IzemTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(ContinuousSquircle(12.dp))
            .background(colors.surfaceElevated)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(ContinuousSquircle(9.dp))
                .background(colors.surfaceSubtle),
            contentAlignment = Alignment.Center
        ) {
            if (!track.albumArtPath.isNullOrBlank()) {
                AsyncImage(
                    model = track.albumArtPath,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(Icons.Rounded.MusicNote, null, tint = colors.textMuted, modifier = Modifier.size(20.dp))
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = track.title,
                color = colors.textPrimary,
                fontFamily = sfProFont,
                fontWeight = FontWeight.SemiBold,
                fontSize = 13.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = track.artist,
                color = colors.textSecondary,
                fontFamily = sfProFont,
                fontSize = 11.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Text(
            text = metaRight,
            color = colors.accentText,
            fontFamily = sfProFont,
            fontSize = 10.5.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}
