package com.example.miplayerv13.screens

import com.example.miplayerv13.R
import androidx.compose.ui.res.stringResource
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.text.TextStyle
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
import com.example.miplayerv13.utils.formatTime
import com.example.miplayerv13.viewmodel.TrackSortOrder
import kotlinx.coroutines.launch

private sealed class TrackListItem {
    data class Header(val title: String) : TrackListItem()
    data class Track(val track: TrackEntity, val globalIndex: Int) : TrackListItem()
}

/**
 * IZEM CANCIONES — Apple Music Typographic Index & Finger-Loupe Scrubber.
 *
 * Key architecture differences from all other screens:
 * - Zero cards/boxes around rows: pure open-canvas editorial index separated by indented hairlines
 * - Fixes the previous sorting bug: genuinely respects currentSortOrder (A-Z, Z-A, Artist, Album, Year)
 * - Right-edge interactive finger-drag scrubber with floating Liquid Glass magnification loupe
 * - Optional inline filter input that expands only when requested (no fixed clutter box at top)
 */
@Composable
fun EditorialTracksScreen(
    tracks: List<TrackEntity>,
    currentTrackTitle: String,
    isPlaying: Boolean,
    currentSortOrder: TrackSortOrder,
    activeAccent: Color,
    sfProFont: FontFamily,
    onTrackSelect: (TrackEntity, List<TrackEntity>) -> Unit,
    onShuffleAll: () -> Unit,
    onSortChange: (TrackSortOrder) -> Unit,
    onAddToQueue: (TrackEntity) -> Unit,
    onToggleFavorite: (TrackEntity) -> Unit,
    isFavorite: (String) -> Boolean,
    onMoreOptions: (TrackEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = IzemTheme.colors
    val listState: LazyListState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()
    var showSortMenu by remember { mutableStateOf(false) }
    var showFilterBar by remember { mutableStateOf(false) }
    var localFilter by remember { mutableStateOf("") }
    var scrubbedLetter by remember { mutableStateOf<String?>(null) }
    var scrubberHeightPx by remember { mutableIntStateOf(1) }

    val displayedTracks = remember(tracks, localFilter) {
        if (localFilter.isBlank()) tracks
        else tracks.filter {
            it.title.contains(localFilter, ignoreCase = true) ||
                it.artist.contains(localFilter, ignoreCase = true) ||
                it.album.contains(localFilter, ignoreCase = true)
        }
    }

    val flatItems: List<TrackListItem> = remember(displayedTracks, currentSortOrder) {
        val result = mutableListOf<TrackListItem>()
        var currentGroup = ""
        displayedTracks.forEachIndexed { idx, track ->
            val groupKey = when (currentSortOrder) {
                TrackSortOrder.TITLE_ASC, TrackSortOrder.TITLE_DESC -> {
                    val ch = track.title.trim().firstOrNull()?.uppercaseChar()
                    if (ch != null && ch.isLetter()) ch.toString() else "#"
                }
                TrackSortOrder.ARTIST_ASC -> track.artist.ifBlank { "Artista desconocido" }
                TrackSortOrder.ALBUM_ASC -> track.album.ifBlank { "Álbum local" }
                TrackSortOrder.YEAR_DESC -> track.year.takeIf { it.isNotBlank() && it != "----" } ?: "Sin año"
            }
            if (groupKey != currentGroup) {
                currentGroup = groupKey
                result.add(TrackListItem.Header(groupKey))
            }
            result.add(TrackListItem.Track(track, idx))
        }
        result
    }

    val showAlphaScrubber = currentSortOrder == TrackSortOrder.TITLE_ASC || currentSortOrder == TrackSortOrder.TITLE_DESC
    val letterIndexMap: Map<String, Int> = remember(flatItems, showAlphaScrubber) {
        val map = linkedMapOf<String, Int>()
        if (showAlphaScrubber) {
            flatItems.forEachIndexed { idx, item ->
                if (item is TrackListItem.Header && !map.containsKey(item.title)) {
                    map[item.title] = idx
                }
            }
        }
        map
    }
    val presentLetters = remember(letterIndexMap) { letterIndexMap.keys.toList() }
    val currentLetterIndexMap by rememberUpdatedState(letterIndexMap)
    val currentPresentLetters by rememberUpdatedState(presentLetters)

    Box(modifier = modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 18.dp,
                end = if (showAlphaScrubber) 30.dp else 18.dp,
                top = 8.dp,
                bottom = 164.dp
            )
        ) {
            // Header
            item(key = "tracks_header") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column {
                            Text(
                                text = stringResource(R.string.nav_tracks),
                                color = colors.textPrimary,
                                fontFamily = sfProFont,
                                fontSize = 30.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = (-0.8).sp
                            )
                            Text(
                                text = stringResource(R.string.tracks_count_sort, displayedTracks.size, currentSortOrder.label),
                                color = colors.textSecondary,
                                fontFamily = sfProFont,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium
                            )
                        }

                        Box(
                            modifier = Modifier
                                .size(46.dp)
                                .clip(CircleShape)
                                .background(if (showFilterBar) colors.oakLight else colors.surface)
                                .border(0.75.dp, colors.divider, CircleShape)
                                .clickable {
                                    showFilterBar = !showFilterBar
                                    if (!showFilterBar) localFilter = ""
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (showFilterBar) Icons.Rounded.Close else Icons.Rounded.Search,
                                contentDescription = stringResource(R.string.tracks_filter_cd),
                                tint = if (showFilterBar) Color(0xFF1A1713) else colors.textPrimary,
                                modifier = Modifier.size(21.dp)
                            )
                        }
                    }

                    // Editorial Magazine Featured Spotlight Card
                    val spotlightTrack = displayedTracks.firstOrNull { it.title == currentTrackTitle }
                        ?: displayedTracks.firstOrNull()
                    if (spotlightTrack != null && localFilter.isBlank()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(ContinuousSquircle(20.dp))
                                .background(colors.surface)
                                .border(0.8.dp, colors.divider, ContinuousSquircle(20.dp))
                                .clickable { onTrackSelect(spotlightTrack, displayedTracks) }
                                .padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(92.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(colors.surfaceElevated),
                                contentAlignment = Alignment.Center
                            ) {
                                if (spotlightTrack.albumArtPath != null) {
                                    AsyncImage(
                                        model = spotlightTrack.albumArtPath,
                                        contentDescription = spotlightTrack.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                } else {
                                    Icon(
                                        imageVector = Icons.Rounded.MusicNote,
                                        contentDescription = null,
                                        tint = colors.oakGrain,
                                        modifier = Modifier.size(34.dp)
                                    )
                                }
                            }
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = spotlightTrack.title,
                                    color = colors.textPrimary,
                                    fontFamily = sfProFont,
                                    fontSize = 19.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = spotlightTrack.artist.ifBlank { stringResource(R.string.common_unknown_artist) },
                                    color = colors.textSecondary,
                                    fontFamily = sfProFont,
                                    fontSize = 13.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (spotlightTrack.format.isNotBlank()) {
                                    Text(
                                        text = spotlightTrack.format.uppercase(),
                                        color = colors.accentText,
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 10.5.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }

                    AnimatedVisibility(visible = showFilterBar) {
                        OutlinedTextField(
                            value = localFilter,
                            onValueChange = { localFilter = it },
                            placeholder = {
                                Text(stringResource(R.string.tracks_filter_hint), color = colors.textMuted, fontSize = 13.sp)
                            },
                            singleLine = true,
                            shape = ContinuousSquircle(14.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = colors.textPrimary,
                                unfocusedTextColor = colors.textPrimary,
                                focusedContainerColor = colors.surface,
                                unfocusedContainerColor = colors.surface,
                                focusedBorderColor = colors.oakMid,
                                unfocusedBorderColor = colors.divider
                            ),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    // Action pills: Big comfortable Play + Shuffle + Sort Menu
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 48.dp)
                                .clip(ContinuousSquircle(16.dp))
                                .background(colors.textPrimary)
                                .appleSpringInteractive(enabled = true) { onShuffleAll() }
                                .padding(vertical = 13.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Shuffle,
                                contentDescription = null,
                                tint = colors.surface,
                                modifier = Modifier.size(19.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = stringResource(R.string.action_shuffle),
                                color = colors.surface,
                                fontFamily = sfProFont,
                                fontSize = 14.5.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }

                        Box {
                            Row(
                                modifier = Modifier
                                    .heightIn(min = 48.dp)
                                    .clip(ContinuousSquircle(16.dp))
                                    .background(colors.surface)
                                    .border(0.75.dp, colors.divider, ContinuousSquircle(16.dp))
                                    .clickable { showSortMenu = true }
                                    .padding(horizontal = 16.dp, vertical = 13.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Rounded.Sort,
                                    contentDescription = stringResource(R.string.tracks_sort_cd),
                                    tint = colors.textPrimary,
                                    modifier = Modifier.size(17.dp)
                                )
                                Text(
                                    text = currentSortOrder.label,
                                    color = colors.textPrimary,
                                    fontFamily = sfProFont,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }

                            DropdownMenu(
                                expanded = showSortMenu,
                                onDismissRequest = { showSortMenu = false },
                                modifier = Modifier.background(colors.surface)
                            ) {
                                TrackSortOrder.entries.forEach { order ->
                                    DropdownMenuItem(
                                        text = {
                                            Text(
                                                text = order.label,
                                                fontFamily = sfProFont,
                                                fontWeight = if (order == currentSortOrder) FontWeight.Bold else FontWeight.Medium,
                                                color = if (order == currentSortOrder) colors.accentText else colors.textPrimary
                                            )
                                        },
                                        onClick = {
                                            onSortChange(order)
                                            showSortMenu = false
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Grouped Ledger Rows
            items(
                count = flatItems.size,
                key = { idx ->
                    when (val item = flatItems[idx]) {
                        is TrackListItem.Header -> "hdr_${idx}_${item.title}"
                        is TrackListItem.Track -> "trk_${idx}_${item.track.uri}"
                    }
                }
            ) { idx ->
                when (val item = flatItems[idx]) {
                    is TrackListItem.Header -> {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = if (idx == 0) 4.dp else 18.dp, bottom = 4.dp)
                        ) {
                            Text(
                                text = item.title,
                                color = colors.accentText,
                                fontFamily = sfProFont,
                                fontSize = if (showAlphaScrubber) 24.sp else 17.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = (-0.4).sp
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            HorizontalDivider(color = colors.divider)
                        }
                    }

                    is TrackListItem.Track -> {
                        val track = item.track
                        val isCurrent = track.title == currentTrackTitle
                        val fav = isFavorite(track.title)

                        Column(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(ContinuousSquircle(10.dp))
                                    .background(
                                        if (isCurrent) colors.accent.copy(alpha = 0.12f) else Color.Transparent
                                    )
                                    .clickable { onTrackSelect(track, displayedTracks) }
                                    .padding(horizontal = 6.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(54.dp)
                                        .clip(RoundedCornerShape(6.dp))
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
                                        Icon(
                                            imageVector = Icons.Rounded.MusicNote,
                                            contentDescription = null,
                                            tint = colors.oakGrain,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }

                                    if (isCurrent && isPlaying) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .background(Color.Black.copy(alpha = 0.48f)),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            IzemMiniWaveVisualizer(isPlaying = true, accentColor = Color.White)
                                        }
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
                                    val sub = buildString {
                                        append(track.artist.ifBlank { stringResource(R.string.common_unknown_artist) })
                                        if (track.album.isNotBlank() && track.album != "Álbum local") {
                                            append(" · ${track.album}")
                                        }
                                    }
                                    Text(
                                        text = sub,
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

                                if (track.format.isNotBlank()) {
                                    Text(
                                        text = track.format.uppercase(),
                                        color = colors.textMuted,
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 9.5.sp,
                                        modifier = Modifier.padding(horizontal = 4.dp)
                                    )
                                }

                                Icon(
                                    imageVector = if (fav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                    contentDescription = stringResource(R.string.action_favorite),
                                    tint = if (fav) Color(0xFFE11D48) else colors.textMuted,
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clickable { onToggleFavorite(track) }
                                        .padding(11.dp)
                                )

                                Icon(
                                    imageVector = Icons.Rounded.MoreVert,
                                    contentDescription = stringResource(R.string.common_more_options),
                                    tint = colors.textSecondary,
                                    modifier = Modifier
                                        .size(44.dp)
                                        .clickable { onMoreOptions(track) }
                                        .padding(10.dp)
                                )
                            }
                            HorizontalDivider(
                                color = colors.divider,
                                modifier = Modifier.padding(start = 58.dp)
                            )
                        }
                    }
                }
            }
        }

        // Right-Side Touch & Drag Alphabetical Scrubber
        if (showAlphaScrubber && presentLetters.isNotEmpty()) {
            Column(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 4.dp, top = 48.dp, bottom = 120.dp)
                    .width(22.dp)
                    .clip(RoundedCornerShape(11.dp))
                    .background(colors.surface.copy(alpha = 0.72f))
                    .padding(vertical = 6.dp)
                    .onGloballyPositioned { scrubberHeightPx = it.size.height.coerceAtLeast(1) }
                    .pointerInput(Unit) {
                        detectVerticalDragGestures(
                            onDragEnd = { scrubbedLetter = null },
                            onDragCancel = { scrubbedLetter = null },
                            onVerticalDrag = { change, _ ->
                                change.consume()
                                val letters = currentPresentLetters
                                if (letters.isEmpty()) return@detectVerticalDragGestures
                                val frac = (change.position.y / scrubberHeightPx.toFloat()).coerceIn(0f, 0.999f)
                                val idx = (frac * letters.size).toInt().coerceIn(0, letters.lastIndex)
                                val letter = letters[idx]
                                scrubbedLetter = letter
                                currentLetterIndexMap[letter]?.let { flatIdx ->
                                    coroutineScope.launch { listState.scrollToItem(flatIdx + 1) }
                                }
                            }
                        )
                    },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceEvenly
            ) {
                presentLetters.forEach { letter ->
                    val isActiveLetter = scrubbedLetter == letter
                    Text(
                        text = letter,
                        color = if (isActiveLetter) colors.accentText else colors.textSecondary,
                        fontFamily = sfProFont,
                        fontSize = 9.5.sp,
                        fontWeight = if (isActiveLetter) FontWeight.Bold else FontWeight.Medium,
                        modifier = Modifier
                            .pointerInput(letter) {
                                detectTapGestures {
                                    scrubbedLetter = letter
                                    currentLetterIndexMap[letter]?.let { flatIdx ->
                                        coroutineScope.launch {
                                            listState.animateScrollToItem(flatIdx + 1)
                                            scrubbedLetter = null
                                        }
                                    }
                                }
                            }
                            .padding(vertical = 1.dp)
                    )
                }
            }

            // Magnified Letter Loupe Bubble when dragging finger on A-Z rail
            if (scrubbedLetter != null) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterEnd)
                        .padding(end = 36.dp)
                        .size(52.dp)
                        .shadow(12.dp, ContinuousSquircle(16.dp))
                        .clip(ContinuousSquircle(16.dp))
                        .background(colors.oakLight)
                        .border(1.dp, Color.White.copy(alpha = 0.85f), ContinuousSquircle(16.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = scrubbedLetter ?: "",
                        color = Color(0xFF1A1713),
                        fontFamily = sfProFont,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}
