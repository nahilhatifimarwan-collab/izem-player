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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.miplayerv13.components.IzemMiniWaveVisualizer
import com.example.miplayerv13.components.appleSpringInteractive
import com.example.miplayerv13.database.TrackEntity
import com.example.miplayerv13.ui.liquidglass.ContinuousSquircle
import com.example.miplayerv13.ui.theme.IzemTheme

data class YearVintageData(
    val year: String,
    val trackCount: Int,
    val albumCovers: List<String>,
    val tracks: List<TrackEntity>
)

private val DECADE_ORDER = listOf("2020s", "2010s", "2000s", "1990s", "1980s", "1970s", "1960s", "Clásicos")
private val VERIFIED_YEAR_REGEX = Regex("\\b(19[5-9]\\d|20[0-2]\\d)\\b")

private fun resolveTrackYearBucket(
    track: TrackEntity,
    resolveYear: (String, String, String, String) -> String
): String {
    val explicitYear = VERIFIED_YEAR_REGEX.find(track.year)?.value
    val fallbackYear = VERIFIED_YEAR_REGEX.find("${track.album} ${track.title}")?.value
        ?: resolveYear(track.title, track.artist, track.album, track.year)
            .takeIf { it.toIntOrNull() != null }
    return explicitYear ?: fallbackYear ?: "Sin año"
}

internal fun decadeOfVerifiedYear(yearInt: Int): String = when {
    yearInt < 1960 -> "Clásicos"
    yearInt < 1970 -> "1960s"
    yearInt < 1980 -> "1970s"
    yearInt < 1990 -> "1980s"
    yearInt < 2000 -> "1990s"
    yearInt < 2010 -> "2000s"
    yearInt < 2020 -> "2010s"
    else -> "2020s"
}

/**
 * IZEM AÑOS — Chronological Archival Spine & Liner-Note Pressings Timeline.
 *
 * Distinct visual structure:
 * - Left continuous vertical brass/oak spine line with circular era node markers
 * - Monumental decade numerals anchored at each node
 * - Horizontal scrollable liner-note cards showing stacked album artwork + verified year
 * - Honest isolation: tracks without a valid embedded year never pollute decade buckets
 */
@Composable
fun EditorialYearsScreen(
    allTracks: List<TrackEntity>,
    currentTrackTitle: String,
    isPlaying: Boolean,
    activeAccent: Color,
    sfProFont: FontFamily,
    selectedYear: String?,
    onSelectYear: (String?) -> Unit,
    onPlayTrack: (TrackEntity, List<TrackEntity>) -> Unit,
    onPlayYear: (List<TrackEntity>) -> Unit,
    onAddToQueue: (TrackEntity) -> Unit,
    resolveYear: (String, String, String, String) -> String,
    modifier: Modifier = Modifier
) {
    val colors = IzemTheme.colors

    if (selectedYear != null) {
        val yearTracks = remember(allTracks, selectedYear) {
            allTracks.filter { track ->
                resolveTrackYearBucket(track, resolveYear) == selectedYear
            }
        }
        EditorialYearDetailView(
            year = selectedYear,
            tracks = yearTracks,
            currentTrackTitle = currentTrackTitle,
            isPlaying = isPlaying,
            activeAccent = activeAccent,
            sfProFont = sfProFont,
            onBack = { onSelectYear(null) },
            onPlayTrack = { track -> onPlayTrack(track, yearTracks) },
            onPlayAll = { onPlayYear(yearTracks) },
            onAddToQueue = onAddToQueue,
            modifier = modifier
        )
        return
    }

    val partitioned = remember(allTracks) {
        val dated = mutableMapOf<String, MutableList<TrackEntity>>()
        val undated = mutableListOf<TrackEntity>()

        allTracks.forEach { track ->
            val bucket = resolveTrackYearBucket(track, resolveYear)
            if (bucket != "Sin año") {
                dated.getOrPut(bucket) { mutableListOf() }.add(track)
            } else {
                undated.add(track)
            }
        }

        val entries = dated.map { (yr, list) ->
            YearVintageData(
                year = yr,
                trackCount = list.size,
                albumCovers = list.mapNotNull { it.albumArtPath }.distinct().take(3),
                tracks = list
            )
        }.sortedByDescending { it.year.toIntOrNull() ?: 0 }

        entries to undated
    }

    val yearEntries = partitioned.first
    val undatedTracks = partitioned.second

    val decadeBuckets = remember(yearEntries) {
        val map = linkedMapOf<String, List<YearVintageData>>()
        for (decade in DECADE_ORDER) {
            val matching = yearEntries.filter { entry ->
                val y = entry.year.toIntOrNull()
                y != null && decadeOfVerifiedYear(y) == decade
            }
            if (matching.isNotEmpty()) map[decade] = matching
        }
        map
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 164.dp)
    ) {
        // Header
        item(key = "years_header") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp, bottom = 18.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom
            ) {
                Text(
                    text = stringResource(R.string.nav_years),
                    color = colors.textPrimary,
                    fontFamily = sfProFont,
                    fontSize = 30.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.8).sp
                )
                Text(
                    text = if (yearEntries.isNotEmpty()) stringResource(R.string.years_verified_count, yearEntries.size) else stringResource(R.string.years_chrono_archive),
                    color = colors.textSecondary,
                    fontFamily = sfProFont,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }

        if (decadeBuckets.isEmpty() && undatedTracks.isNotEmpty()) {
            item(key = "years_empty_dated") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(ContinuousSquircle(20.dp))
                        .background(colors.surface)
                        .border(0.75.dp, colors.divider, ContinuousSquircle(20.dp))
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.HistoryToggleOff,
                        contentDescription = null,
                        tint = colors.oakGrain,
                        modifier = Modifier.size(36.dp)
                    )
                    Text(
                        text = stringResource(R.string.years_no_tags_title),
                        color = colors.textPrimary,
                        fontFamily = sfProFont,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = stringResource(R.string.years_no_tags_sub),
                        color = colors.textSecondary,
                        fontFamily = sfProFont,
                        fontSize = 13.sp
                    )
                }
            }
        }

        // Chronological Spine Decade Sections
        val bucketList = decadeBuckets.entries.toList()
        bucketList.forEachIndexed { idx, (decade, entries) ->
            item(key = "decade_${decade}") {
                val decadeTotal = entries.sumOf { it.trackCount }
                val isLast = idx == bucketList.lastIndex && undatedTracks.isEmpty()

                val spineColor = colors.oakBorder
                val nodeFillColor = colors.oakMid
                val nodeStrokeColor = colors.surface

                // Note: NEVER use height(IntrinsicSize.Min) around a LazyRow (SubcomposeLayout throws on intrinsic pass)
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .drawBehind {
                            val spineX = 12.dp.toPx()
                            val nodeY = 20.dp.toPx()
                            val nodeR = 5.5.dp.toPx()
                            if (!isLast) {
                                drawLine(
                                    color = spineColor,
                                    start = Offset(spineX, nodeY + nodeR + 4.dp.toPx()),
                                    end = Offset(spineX, size.height),
                                    strokeWidth = 2.dp.toPx()
                                )
                            }
                            drawCircle(
                                color = nodeStrokeColor,
                                radius = nodeR + 2.dp.toPx(),
                                center = Offset(spineX, nodeY)
                            )
                            drawCircle(
                                color = nodeFillColor,
                                radius = nodeR,
                                center = Offset(spineX, nodeY)
                            )
                        }
                        .padding(start = 32.dp, bottom = 26.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Bottom
                    ) {
                        Text(
                            text = if (decade == "Clásicos") stringResource(R.string.years_classics) else decade,
                            color = colors.textPrimary,
                            fontFamily = sfProFont,
                            fontSize = 36.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-1.2).sp
                        )
                        Text(
                            text = stringResource(R.string.common_tracks_short, decadeTotal),
                            color = colors.textSecondary,
                            fontFamily = sfProFont,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(bottom = 6.dp)
                        )
                    }

                    Spacer(modifier = Modifier.height(10.dp))

                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        items(entries, key = { "yr_card_${it.year}" }) { vintage ->
                            YearPressingLinerCard(
                                vintage = vintage,
                                sfProFont = sfProFont,
                                onClick = { onSelectYear(vintage.year) }
                            )
                        }
                    }
                }
            }
        }

        // Honest isolated footer drawer for untagged tracks
        if (undatedTracks.isNotEmpty()) {
            item(key = "undated_footer") {
                Spacer(modifier = Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(ContinuousSquircle(18.dp))
                        .background(colors.surface)
                        .border(0.75.dp, colors.divider, ContinuousSquircle(18.dp))
                        .appleSpringInteractive(enabled = true) { onSelectYear("Sin año") }
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(40.dp)
                                .clip(ContinuousSquircle(10.dp))
                                .background(colors.surfaceElevated),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Inventory2,
                                contentDescription = null,
                                tint = colors.textSecondary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Column {
                            Text(
                                text = stringResource(R.string.years_undated_title),
                                color = colors.textPrimary,
                                fontFamily = sfProFont,
                                fontSize = 14.5.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = stringResource(R.string.years_undated_count, undatedTracks.size),
                                color = colors.textSecondary,
                                fontFamily = sfProFont,
                                fontSize = 12.sp
                            )
                        }
                    }
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = stringResource(R.string.years_view_undated),
                        tint = colors.textSecondary
                    )
                }
            }
        }
    }
}

@Composable
private fun YearPressingLinerCard(
    vintage: YearVintageData,
    sfProFont: FontFamily,
    onClick: () -> Unit
) {
    val colors = IzemTheme.colors
    Column(
        modifier = Modifier
            .width(114.dp)
            .clip(ContinuousSquircle(16.dp))
            .background(colors.surface)
            .border(0.75.dp, colors.oakBorder, ContinuousSquircle(16.dp))
            .appleSpringInteractive(enabled = true) { onClick() }
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Artwork cover stack
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(82.dp),
            contentAlignment = Alignment.Center
        ) {
            if (vintage.albumCovers.isNotEmpty()) {
                if (vintage.albumCovers.size > 1) {
                    AsyncImage(
                        model = vintage.albumCovers[1],
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(66.dp)
                            .offset(x = 12.dp, y = (-4).dp)
                            .clip(ContinuousSquircle(9.dp))
                            .border(0.5.dp, colors.divider, ContinuousSquircle(9.dp))
                    )
                }
                AsyncImage(
                    model = vintage.albumCovers[0],
                    contentDescription = vintage.year,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(72.dp)
                        .offset(x = if (vintage.albumCovers.size > 1) (-8).dp else 0.dp, y = 2.dp)
                        .shadow(8.dp, ContinuousSquircle(10.dp))
                        .clip(ContinuousSquircle(10.dp))
                        .border(0.75.dp, colors.oakBorder, ContinuousSquircle(10.dp))
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(72.dp)
                        .clip(ContinuousSquircle(10.dp))
                        .background(colors.surfaceElevated),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.Album, null, tint = colors.oakGrain, modifier = Modifier.size(30.dp))
                }
            }
        }

        Column {
            Text(
                text = if (vintage.year == "Sin año") stringResource(R.string.years_no_year) else vintage.year,
                color = colors.textPrimary,
                fontFamily = sfProFont,
                fontSize = 19.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.5).sp
            )
            Text(
                text = stringResource(R.string.common_tracks_short, vintage.trackCount),
                color = colors.textSecondary,
                fontFamily = sfProFont,
                fontSize = 11.5.sp
            )
        }
    }
}

@Composable
internal fun EditorialYearDetailView(
    year: String,
    tracks: List<TrackEntity>,
    currentTrackTitle: String,
    isPlaying: Boolean,
    activeAccent: Color,
    sfProFont: FontFamily,
    onBack: () -> Unit,
    onPlayTrack: (TrackEntity) -> Unit,
    onPlayAll: () -> Unit,
    onAddToQueue: (TrackEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = IzemTheme.colors
    val covers = remember(tracks) { tracks.mapNotNull { it.albumArtPath }.distinct().take(3) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 164.dp)
    ) {
        item(key = "yr_detail_back") {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .padding(start = 18.dp, top = 8.dp, bottom = 8.dp)
                    .heightIn(min = 48.dp)
                    .clip(CircleShape)
                    .background(colors.surface)
                    .border(0.75.dp, colors.divider, CircleShape)
                    .clickable { onBack() }
                    .padding(horizontal = 12.dp, vertical = 7.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = stringResource(R.string.years_back_to_years),
                    tint = colors.textPrimary,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.nav_years),
                    color = colors.textPrimary,
                    fontFamily = sfProFont,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }

        item(key = "yr_detail_hero") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 10.dp)
            ) {
                Text(
                    text = if (year == "Sin año") stringResource(R.string.years_no_year) else year,
                    color = colors.oakGrain,
                    fontFamily = sfProFont,
                    fontSize = if (year.length <= 4) 60.sp else 36.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-2.0).sp
                )
                Text(
                    text = stringResource(R.string.years_recordings_count, tracks.size),
                    color = colors.textSecondary,
                    fontFamily = sfProFont,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium
                )

                if (covers.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(14.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        covers.forEach { cover ->
                            AsyncImage(
                                model = cover,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(72.dp)
                                    .clip(ContinuousSquircle(12.dp))
                                    .border(0.75.dp, colors.oakBorder, ContinuousSquircle(12.dp))
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(16.dp))

                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(colors.textPrimary)
                        .appleSpringInteractive(enabled = true) { onPlayAll() }
                        .padding(horizontal = 20.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        tint = colors.surface,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = stringResource(R.string.years_play_year),
                        color = colors.surface,
                        fontFamily = sfProFont,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        itemsIndexed(tracks, key = { idx, t -> "yr_trk_${idx}_${t.uri}" }) { _, track ->
            val isCurrent = track.title == currentTrackTitle
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(if (isCurrent) colors.accent.copy(alpha = 0.12f) else Color.Transparent)
                        .clickable { onPlayTrack(track) }
                        .padding(horizontal = 18.dp, vertical = 11.dp),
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
                            Icon(Icons.Rounded.MusicNote, null, tint = colors.oakGrain, modifier = Modifier.size(20.dp))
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

                    if (isCurrent && isPlaying) {
                        IzemMiniWaveVisualizer(isPlaying = true, accentColor = colors.accentText)
                        Spacer(modifier = Modifier.width(6.dp))
                    }

                    Icon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = stringResource(R.string.common_add_to_queue),
                        tint = colors.textSecondary,
                        modifier = Modifier
                            .size(30.dp)
                            .clickable { onAddToQueue(track) }
                            .padding(5.dp)
                    )
                }
                HorizontalDivider(
                    color = colors.divider,
                    modifier = Modifier.padding(start = 74.dp, end = 18.dp)
                )
            }
        }
    }
}
