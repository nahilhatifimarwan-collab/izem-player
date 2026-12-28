package com.example.miplayerv13.screens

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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.miplayerv13.database.TrackEntity
import com.example.miplayerv13.streaming.IzemYouTubeMusicEngine
import com.example.miplayerv13.streaming.YtBrowseCard
import com.example.miplayerv13.streaming.YtBrowseKind
import com.example.miplayerv13.streaming.YtSearchFilter
import com.example.miplayerv13.streaming.YtSearchResults
import com.example.miplayerv13.streaming.YtShelf
import com.example.miplayerv13.ui.liquidglass.ContinuousSquircle
import com.example.miplayerv13.ui.theme.IzemTheme
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * IZEM Streaming Player — YouTube Music Explore, Search & Radio Playback.
 * Uses clean square covers (`RoundedCornerShape(6.dp)`, zero overlays/badges).
 */
@Composable
fun IzemStreamingScreen(
    currentTrackUri: String?,
    activeAccent: Color,
    sfProFont: FontFamily,
    onPlayStreamTrack: (TrackEntity, List<TrackEntity>?) -> Unit,
    playbackErrorMessage: String? = null,
    onDismissPlaybackError: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val colors = IzemTheme.colors
    val scope = rememberCoroutineScope()

    var query by remember { mutableStateOf("") }
    var activeFilter by remember { mutableStateOf(YtSearchFilter.ALL) }
    var isLoading by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    var shelves by remember { mutableStateOf<List<YtShelf>>(emptyList()) }
    var searchResults by remember { mutableStateOf<YtSearchResults?>(null) }

    var openedCard by remember { mutableStateOf<YtBrowseCard?>(null) }
    var openedTracks by remember { mutableStateOf<List<TrackEntity>>(emptyList()) }

    fun loadExplore() {
        scope.launch {
            isLoading = true
            errorMsg = null
            val loaded = IzemYouTubeMusicEngine.fetchExploreShelves()
            shelves = loaded
            if (loaded.isEmpty()) errorMsg = "No connection to YouTube Music. Tap Retry."
            isLoading = false
        }
    }

    fun runSearch(targetFilter: YtSearchFilter = activeFilter) {
        val q = query.trim()
        if (q.isEmpty()) {
            searchResults = null
            return
        }
        scope.launch {
            isLoading = true
            errorMsg = null
            openedCard = null
            val res = IzemYouTubeMusicEngine.searchMusic(q, targetFilter)
            searchResults = res
            if (res.songs.isEmpty() && res.albums.isEmpty() && res.artists.isEmpty() && res.playlists.isEmpty()) {
                errorMsg = "No streaming results for \"$q\"."
            }
            isLoading = false
        }
    }

    fun openBrowse(card: YtBrowseCard) {
        openedCard = card
        openedTracks = emptyList()
        scope.launch {
            isLoading = true
            errorMsg = null
            val tracks = IzemYouTubeMusicEngine.fetchBrowseTracks(card.browseId)
            openedTracks = tracks
            if (tracks.isEmpty()) errorMsg = "No playable tracks found in ${card.title}."
            isLoading = false
        }
    }

    LaunchedEffect(Unit) {
        if (shelves.isEmpty()) loadExplore()
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(horizontal = 16.dp)
    ) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 12.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (openedCard != null) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(colors.surface)
                        .border(0.75.dp, colors.divider, CircleShape)
                        .clickable {
                            openedCard = null
                            openedTracks = emptyList()
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = "Back",
                        tint = colors.textPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = openedCard?.title ?: "IZEM Streaming",
                    color = colors.textPrimary,
                    fontFamily = sfProFont,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = openedCard?.subtitle?.ifBlank { "YouTube Music" } ?: "YouTube Music",
                    color = colors.textSecondary,
                    fontFamily = sfProFont,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        // Liquid Glass Search Bar
        if (openedCard == null) {
            val glassShape = ContinuousSquircle(20.dp)
            OutlinedTextField(
                value = query,
                onValueChange = {
                    query = it
                    if (it.isBlank()) {
                        searchResults = null
                        errorMsg = null
                    }
                },
                placeholder = {
                    Text(
                        "Search songs, albums, artists on YouTube Music...",
                        color = colors.textMuted,
                        fontSize = 13.5.sp
                    )
                },
                singleLine = true,
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.Search,
                        contentDescription = "Search",
                        tint = colors.accentText,
                        modifier = Modifier.size(23.dp)
                    )
                },
                trailingIcon = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = {
                                query = ""
                                searchResults = null
                                errorMsg = null
                            }) {
                                Icon(Icons.Rounded.Clear, "Clear", tint = colors.textSecondary)
                            }
                        }
                        IconButton(onClick = { runSearch() }) {
                            Icon(Icons.Rounded.ArrowForward, "Go", tint = colors.accentText)
                        }
                    }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { runSearch() }),
                shape = glassShape,
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = colors.textPrimary,
                    unfocusedTextColor = colors.textPrimary,
                    focusedContainerColor = colors.surface.copy(alpha = 0.88f),
                    unfocusedContainerColor = colors.surface.copy(alpha = 0.72f),
                    focusedBorderColor = Color.White.copy(alpha = if (colors.isDark) 0.42f else 0.80f),
                    unfocusedBorderColor = Color.White.copy(alpha = if (colors.isDark) 0.22f else 0.55f)
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .shadow(8.dp, glassShape, spotColor = Color.Black.copy(alpha = 0.16f))
            )

            Spacer(modifier = Modifier.height(10.dp))

            // Filter chips
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val filterLabels = listOf(
                    YtSearchFilter.ALL to "All",
                    YtSearchFilter.SONGS to "Songs",
                    YtSearchFilter.ALBUMS to "Albums",
                    YtSearchFilter.ARTISTS to "Artists",
                    YtSearchFilter.PLAYLISTS to "Playlists"
                )
                items(filterLabels) { (f, label) ->
                    val selected = activeFilter == f
                    Box(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(if (selected) colors.textPrimary else colors.surface)
                            .border(0.75.dp, if (selected) colors.textPrimary else colors.divider, CircleShape)
                            .clickable {
                                activeFilter = f
                                if (query.isNotBlank()) runSearch(f)
                            }
                            .padding(horizontal = 14.dp, vertical = 7.dp)
                    ) {
                        Text(
                            text = label,
                            color = if (selected) colors.surface else colors.textPrimary,
                            fontFamily = sfProFont,
                            fontSize = 12.5.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.height(12.dp))
        }

        if (!playbackErrorMessage.isNullOrBlank()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 10.dp)
                    .clip(ContinuousSquircle(14.dp))
                    .background(Color(0xFF4A1F1F).copy(alpha = 0.90f))
                    .border(0.75.dp, Color(0xFFE57373).copy(alpha = 0.55f), ContinuousSquircle(14.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.ErrorOutline,
                    contentDescription = null,
                    tint = Color(0xFFFFB4AB),
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = playbackErrorMessage,
                    color = Color(0xFFFFDAD6),
                    fontFamily = sfProFont,
                    fontSize = 12.5.sp,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = onDismissPlaybackError,
                    modifier = Modifier.size(28.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Dismiss",
                        tint = Color(0xFFFFDAD6),
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }

        if (isLoading) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 28.dp),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(color = activeAccent, strokeWidth = 2.5.dp, modifier = Modifier.size(28.dp))
            }
        }

        if (errorMsg != null && !isLoading) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(errorMsg.orEmpty(), color = colors.textSecondary, fontFamily = sfProFont, fontSize = 13.5.sp)
                Button(
                    onClick = {
                        when {
                            openedCard != null -> openBrowse(openedCard!!)
                            query.isNotBlank() -> runSearch()
                            else -> loadExplore()
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = activeAccent)
                ) {
                    Text("Retry", color = Color(0xFF1A120C), fontWeight = FontWeight.Bold)
                }
            }
        }

        // Content area
        if (openedCard != null) {
            val card = openedCard!!
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 140.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                item(key = "browse_hero") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 8.dp),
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
                            if (!card.artworkUrl.isNullOrBlank()) {
                                AsyncImage(
                                    model = card.artworkUrl,
                                    contentDescription = card.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            } else {
                                Icon(Icons.Rounded.Album, null, tint = colors.oakGrain, modifier = Modifier.size(36.dp))
                            }
                        }
                        if (openedTracks.isNotEmpty()) {
                            Button(
                                onClick = { onPlayStreamTrack(openedTracks.first(), openedTracks) },
                                colors = ButtonDefaults.buttonColors(containerColor = activeAccent)
                            ) {
                                Icon(Icons.Rounded.PlayArrow, null, tint = Color(0xFF1A120C))
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Play All", color = Color(0xFF1A120C), fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
                itemsIndexed(openedTracks, key = { idx, t -> "yt_b_${idx}_${t.uri}" }) { _, track ->
                    StreamingTrackRow(
                        track = track,
                        isActive = track.uri == currentTrackUri,
                        activeAccent = activeAccent,
                        sfProFont = sfProFont,
                        onClick = { onPlayStreamTrack(track, openedTracks) }
                    )
                }
            }
        } else if (searchResults != null) {
            val res = searchResults!!
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 140.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (res.songs.isNotEmpty()) {
                    item {
                        Text("Songs", color = colors.textSecondary, fontFamily = sfProFont, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                    }
                    itemsIndexed(res.songs, key = { idx, t -> "yt_s_${idx}_${t.uri}" }) { _, track ->
                        StreamingTrackRow(
                            track = track,
                            isActive = track.uri == currentTrackUri,
                            activeAccent = activeAccent,
                            sfProFont = sfProFont,
                            onClick = { onPlayStreamTrack(track, null) }
                        )
                    }
                }
                if (res.albums.isNotEmpty()) {
                    item { StreamingCardCarousel("Albums", res.albums, sfProFont, ::openBrowse) }
                }
                if (res.artists.isNotEmpty()) {
                    item { StreamingCardCarousel("Artists", res.artists, sfProFont, ::openBrowse) }
                }
                if (res.playlists.isNotEmpty()) {
                    item { StreamingCardCarousel("Playlists", res.playlists, sfProFont, ::openBrowse) }
                }
            }
        } else {
            // Explore shelves
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 140.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                itemsIndexed(shelves, key = { idx, s -> "shelf_${idx}_${s.title}" }) { _, shelf ->
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = shelf.title,
                            color = colors.textPrimary,
                            fontFamily = sfProFont,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold
                        )
                        if (shelf.cards.isNotEmpty()) {
                            StreamingCardCarousel("", shelf.cards, sfProFont, ::openBrowse)
                        }
                        if (shelf.songs.isNotEmpty()) {
                            shelf.songs.take(6).forEach { track ->
                                StreamingTrackRow(
                                    track = track,
                                    isActive = track.uri == currentTrackUri,
                                    activeAccent = activeAccent,
                                    sfProFont = sfProFont,
                                    onClick = { onPlayStreamTrack(track, null) }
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
private fun StreamingCardCarousel(
    title: String,
    cards: List<YtBrowseCard>,
    sfProFont: FontFamily,
    onCardClick: (YtBrowseCard) -> Unit
) {
    val colors = IzemTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (title.isNotBlank()) {
            Text(title, color = colors.textSecondary, fontFamily = sfProFont, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
        }
        LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            items(cards, key = { it.browseId }) { card ->
                val isArtist = card.kind == YtBrowseKind.ARTIST
                Column(
                    modifier = Modifier
                        .width(128.dp)
                        .clickable { onCardClick(card) },
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(128.dp)
                            .clip(if (isArtist) CircleShape else RoundedCornerShape(6.dp))
                            .background(colors.surfaceElevated),
                        contentAlignment = Alignment.Center
                    ) {
                        if (!card.artworkUrl.isNullOrBlank()) {
                            AsyncImage(
                                model = card.artworkUrl,
                                contentDescription = card.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Icon(
                                imageVector = if (isArtist) Icons.Rounded.Person else Icons.Rounded.Album,
                                contentDescription = null,
                                tint = colors.oakGrain,
                                modifier = Modifier.size(36.dp)
                            )
                        }
                    }
                    Text(
                        text = card.title,
                        color = colors.textPrimary,
                        fontFamily = sfProFont,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (card.subtitle.isNotBlank()) {
                        Text(
                            text = card.subtitle,
                            color = colors.textSecondary,
                            fontFamily = sfProFont,
                            fontSize = 11.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StreamingTrackRow(
    track: TrackEntity,
    isActive: Boolean,
    activeAccent: Color,
    sfProFont: FontFamily,
    onClick: () -> Unit
) {
    val colors = IzemTheme.colors
    val durText = remember(track.durationMs) {
        if (track.durationMs <= 0L) "" else {
            val s = track.durationMs / 1000L
            String.format(Locale.US, "%d:%02d", s / 60L, s % 60L)
        }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(ContinuousSquircle(12.dp))
            .background(if (isActive) activeAccent.copy(alpha = 0.14f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(46.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(colors.surfaceElevated),
            contentAlignment = Alignment.Center
        ) {
            if (!track.albumArtPath.isNullOrBlank()) {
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
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = track.title,
                color = if (isActive) activeAccent else colors.textPrimary,
                fontFamily = sfProFont,
                fontSize = 14.5.sp,
                fontWeight = if (isActive) FontWeight.Bold else FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = track.artist,
                color = colors.textSecondary,
                fontFamily = sfProFont,
                fontSize = 12.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (durText.isNotEmpty()) {
            Text(
                text = durText,
                color = colors.textMuted,
                fontFamily = sfProFont,
                fontSize = 12.sp,
                style = TextStyle(fontFeatureSettings = "tnum")
            )
        }
    }
}
