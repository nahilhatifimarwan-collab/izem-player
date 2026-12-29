package com.example.miplayerv13.screens

import com.example.miplayerv13.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.miplayerv13.components.IzemMiniWaveVisualizer
import com.example.miplayerv13.components.appleSpringInteractive
import com.example.miplayerv13.database.TrackEntity
import com.example.miplayerv13.ui.liquidglass.ContinuousSquircle
import com.example.miplayerv13.ui.theme.IzemTheme
import com.example.miplayerv13.utils.formatTime

/**
 * IZEM FAVORITOS — Framed Contact Sheet Vault & Quick-Spin Showcase.
 *
 * Distinct visual structure:
 * - Framed 3x2 archival contact sheet print at top with Warm Oak wax-seal Heart medallion
 * - Top played favorites horizontal quick-spin tokens
 * - Clean numbered ledger below with direct heart unfavorite & context menu actions
 */
@Composable
fun EditorialFavoritesScreen(
    favoriteTracks: List<TrackEntity>,
    currentTrackTitle: String,
    isPlaying: Boolean,
    activeAccent: Color,
    sfProFont: FontFamily,
    onTrackSelect: (TrackEntity, List<TrackEntity>) -> Unit,
    onPlayAll: () -> Unit,
    onShuffleAll: () -> Unit,
    onToggleFavorite: (TrackEntity) -> Unit,
    onAddToQueue: (TrackEntity) -> Unit,
    onMoreOptions: (TrackEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = IzemTheme.colors

    val contactArts: List<String?> = remember(favoriteTracks) {
        if (favoriteTracks.isEmpty()) List(6) { null }
        else {
            val distinct = favoriteTracks.mapNotNull { it.albumArtPath }.distinct()
            val pool = distinct.ifEmpty { favoriteTracks.map { it.albumArtPath } }
            List(6) { idx -> pool[idx % pool.size] }
        }
    }

    val topPlayedFavs = remember(favoriteTracks) {
        favoriteTracks.sortedByDescending { it.playCount }.take(5)
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 164.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Header
        item(key = "fav_header") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom
            ) {
                Text(
                    text = stringResource(R.string.nav_favorites),
                    color = colors.textPrimary,
                    fontFamily = sfProFont,
                    fontSize = 30.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.8).sp
                )
                Text(
                    text = stringResource(R.string.favorites_saved_count, favoriteTracks.size),
                    color = colors.textSecondary,
                    fontFamily = sfProFont,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }

        // Framed 3x2 Contact Sheet Hero with Wax-Seal Heart Medallion
        item(key = "fav_contact_sheet") {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(216.dp)
                    .shadow(
                        elevation = if (colors.isDark) 20.dp else 12.dp,
                        shape = ContinuousSquircle(22.dp),
                        spotColor = Color.Black.copy(alpha = 0.35f)
                    )
                    .clip(ContinuousSquircle(22.dp))
                    .background(colors.surface)
                    .border(1.dp, colors.oakBorder, ContinuousSquircle(22.dp))
                    .padding(8.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(ContinuousSquircle(16.dp)),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    repeat(2) { rowIdx ->
                        Row(
                            modifier = Modifier.weight(1f),
                            horizontalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            repeat(3) { colIdx ->
                                val art = contactArts[rowIdx * 3 + colIdx]
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                        .background(colors.surfaceElevated),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (art != null) {
                                        AsyncImage(
                                            model = art,
                                            contentDescription = null,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Rounded.FavoriteBorder,
                                            contentDescription = null,
                                            tint = colors.oakGrain.copy(alpha = 0.45f),
                                            modifier = Modifier.size(22.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Centered Floating Warm Oak Wax-Seal Medallion
                Box(
                    modifier = Modifier
                        .size(62.dp)
                        .align(Alignment.Center)
                        .shadow(12.dp, CircleShape, spotColor = Color.Black.copy(alpha = 0.4f))
                        .clip(CircleShape)
                        .background(
                            Brush.linearGradient(listOf(Color(0xFFEBDAC0), Color(0xFFD2B284)))
                        )
                        .border(2.dp, colors.surface, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Favorite,
                        contentDescription = null,
                        tint = Color(0xFFB91C3C),
                        modifier = Modifier.size(28.dp)
                    )
                }
            }
        }

        if (favoriteTracks.isEmpty()) {
            item(key = "fav_empty") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = stringResource(R.string.favorites_empty_title),
                        color = colors.textPrimary,
                        fontFamily = sfProFont,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = stringResource(R.string.favorites_empty_sub),
                        color = colors.textSecondary,
                        fontFamily = sfProFont,
                        fontSize = 13.sp,
                        textAlign = TextAlign.Center
                    )
                }
            }
        } else {
            // Dual Action Capsules
            item(key = "fav_actions") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(CircleShape)
                            .background(colors.textPrimary)
                            .appleSpringInteractive(enabled = true) { onPlayAll() }
                            .padding(vertical = 12.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.PlayArrow, null, tint = colors.surface, modifier = Modifier.size(19.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.action_play), color = colors.surface, fontFamily = sfProFont, fontSize = 13.5.sp, fontWeight = FontWeight.Bold)
                    }

                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(CircleShape)
                            .background(colors.surface)
                            .border(0.75.dp, colors.divider, CircleShape)
                            .appleSpringInteractive(enabled = true) { onShuffleAll() }
                            .padding(vertical = 12.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.Shuffle, null, tint = colors.textPrimary, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.action_shuffle), color = colors.textPrimary, fontFamily = sfProFont, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }

            // Most Played Quick-Spin Horizontal Strip
            if (topPlayedFavs.isNotEmpty()) {
                item(key = "fav_quick_spin") {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = stringResource(R.string.favorites_most_played),
                            color = colors.textPrimary,
                            fontFamily = sfProFont,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold
                        )
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            items(topPlayedFavs, key = { "top_fav_${it.uri}" }) { favTrack ->
                                Row(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(colors.surface)
                                        .border(0.75.dp, colors.oakBorder, CircleShape)
                                        .appleSpringInteractive(enabled = true) { onTrackSelect(favTrack, favoriteTracks) }
                                        .padding(start = 5.dp, end = 14.dp, top = 5.dp, bottom = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(32.dp)
                                            .clip(CircleShape)
                                            .background(colors.surfaceElevated),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (favTrack.albumArtPath != null) {
                                            AsyncImage(
                                                model = favTrack.albumArtPath,
                                                contentDescription = null,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                        } else {
                                            Icon(Icons.Rounded.MusicNote, null, tint = colors.oakGrain, modifier = Modifier.size(15.dp))
                                        }
                                    }
                                    Text(
                                        text = favTrack.title,
                                        color = colors.textPrimary,
                                        fontFamily = sfProFont,
                                        fontSize = 12.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.widthIn(max = 120.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Numbered Favorite Track Ledger
            itemsIndexed(favoriteTracks, key = { idx, t -> "fav_${idx}_${t.uri}" }) { index, track ->
                val isCurrent = track.title == currentTrackTitle
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(ContinuousSquircle(10.dp))
                            .background(if (isCurrent) colors.accent.copy(alpha = 0.12f) else Color.Transparent)
                            .clickable { onTrackSelect(track, favoriteTracks) }
                            .padding(horizontal = 4.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier.width(26.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            if (isCurrent && isPlaying) {
                                IzemMiniWaveVisualizer(isPlaying = true, accentColor = colors.accentText)
                            } else {
                                Text(
                                    text = "${index + 1}",
                                    color = if (isCurrent) colors.accentText else colors.textMuted,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.5.sp
                                )
                            }
                        }

                        Spacer(modifier = Modifier.width(6.dp))

                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(ContinuousSquircle(9.dp))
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

                        Spacer(modifier = Modifier.width(12.dp))

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = track.title,
                                color = if (isCurrent) colors.accentText else colors.textPrimary,
                                fontFamily = sfProFont,
                                fontSize = 15.sp,
                                fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.SemiBold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${track.artist.ifBlank { stringResource(R.string.common_unknown_artist) }} · ${track.album}",
                                color = colors.textSecondary,
                                fontFamily = sfProFont,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        if (track.durationMs > 0L) {
                            Text(
                                text = track.durationMs.formatTime(),
                                color = colors.textSecondary,
                                fontFamily = sfProFont,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.Medium,
                                style = TextStyle(fontFeatureSettings = "tnum"),
                                modifier = Modifier.padding(end = 6.dp)
                            )
                        }

                        Icon(
                            imageVector = Icons.Rounded.Favorite,
                            contentDescription = stringResource(R.string.favorites_remove_cd),
                            tint = Color(0xFFE11D48),
                            modifier = Modifier
                                .size(36.dp)
                                .clickable { onToggleFavorite(track) }
                                .padding(7.dp)
                        )

                        Icon(
                            imageVector = Icons.Rounded.MoreVert,
                            contentDescription = stringResource(R.string.common_options),
                            tint = colors.textSecondary,
                            modifier = Modifier
                                .size(36.dp)
                                .clickable { onMoreOptions(track) }
                                .padding(7.dp)
                        )
                    }
                    HorizontalDivider(
                        color = colors.divider,
                        modifier = Modifier.padding(start = 88.dp)
                    )
                }
            }
        }
    }
}
