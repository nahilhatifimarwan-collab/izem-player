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
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.miplayerv13.components.IzemMiniWaveVisualizer
import com.example.miplayerv13.components.appleSpringInteractive
import com.example.miplayerv13.database.TrackEntity
import com.example.miplayerv13.ui.liquidglass.ContinuousSquircle
import com.example.miplayerv13.ui.theme.IzemTheme
import kotlin.math.abs

data class ArtistData(
    val name: String,
    val trackCount: Int,
    val albumCount: Int,
    val avatarArt: String?,
    val sampleAlbumCovers: List<String>,
    val tracks: List<TrackEntity>
)

private val kMonogramTones = listOf(
    Color(0xFF4A3D32),
    Color(0xFF35443C),
    Color(0xFF3B4052),
    Color(0xFF533938),
    Color(0xFF443B4E),
    Color(0xFF364549)
)

/**
 * IZEM ARTISTAS — Monographic Circular Portrait Atelier.
 *
 * Distinct visual structure from Albums & Tracks:
 * - Zero rectangular box cages: artists appear as pure large circular portraits with brushed oak
 *   medallion frames sitting directly on the Warm Ivory / Deep Obsidian open canvas
 * - Spotlight Lead Artist monograph feature at top
 * - Virtualized LazyColumn 2-column portrait pairs (fixes previous un-virtualized forEach bug!)
 * - Clean detail view with horizontal discography sleeves linking straight to Albums
 */
@Composable
fun EditorialArtistsScreen(
    allTracks: List<TrackEntity>,
    currentTrackTitle: String,
    isPlaying: Boolean,
    activeAccent: Color,
    sfProFont: FontFamily,
    selectedArtist: String?,
    onSelectArtist: (String?) -> Unit,
    onPlayTrack: (TrackEntity, List<TrackEntity>) -> Unit,
    onPlayAllArtist: (List<TrackEntity>) -> Unit,
    onSelectAlbum: (String) -> Unit,
    onAddToQueue: (TrackEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = IzemTheme.colors

    if (selectedArtist != null) {
        val targetArtistKey = selectedArtist.replace(Regex("\\s+"), " ").trim().lowercase()
        val artistTracks = remember(allTracks, targetArtistKey) {
            allTracks.filter {
                val artKey = (if (it.artist.isBlank()) "Artista desconocido" else it.artist)
                    .replace(Regex("\\s+"), " ").trim().lowercase()
                val albArtKey = it.albumArtist.replace(Regex("\\s+"), " ").trim().lowercase()
                artKey == targetArtistKey || albArtKey == targetArtistKey
            }
        }
        val artistAlbums = remember(artistTracks) {
            artistTracks
                .groupBy {
                    (if (it.album.isBlank()) "Álbum local" else it.album)
                        .replace(Regex("\\s+"), " ").trim().lowercase()
                }
                .map { (_, tracks) ->
                    val displayName = tracks.firstNotNullOfOrNull { t ->
                        t.album.replace(Regex("\\s+"), " ").trim().takeIf { it.isNotBlank() }
                    } ?: "Álbum local"
                    Pair(displayName, tracks.firstOrNull { it.albumArtPath != null }?.albumArtPath)
                }
        }
        val avatarArt = artistTracks.firstOrNull { it.albumArtPath != null }?.albumArtPath

        EditorialArtistDetailView(
            artistName = selectedArtist,
            avatarArt = avatarArt,
            albums = artistAlbums,
            tracks = artistTracks,
            currentTrackTitle = currentTrackTitle,
            isPlaying = isPlaying,
            activeAccent = activeAccent,
            sfProFont = sfProFont,
            onBack = { onSelectArtist(null) },
            onPlayTrack = { track -> onPlayTrack(track, artistTracks) },
            onPlayAll = { onPlayAllArtist(artistTracks) },
            onSelectAlbum = onSelectAlbum,
            onAddToQueue = onAddToQueue,
            modifier = modifier
        )
        return
    }

    val artistList = remember(allTracks) {
        allTracks
            .groupBy {
                (if (it.artist.isBlank()) "Artista desconocido" else it.artist)
                    .replace(Regex("\\s+"), " ").trim().lowercase()
            }
            .map { (_, tracks) ->
                val canonicalName = tracks
                    .mapNotNull { t -> t.artist.replace(Regex("\\s+"), " ").trim().takeIf { it.isNotBlank() } }
                    .groupingBy { it }
                    .eachCount()
                    .maxByOrNull { it.value }
                    ?.key ?: "Artista desconocido"
                val albums = tracks.map {
                    (if (it.album.isBlank()) "Álbum local" else it.album)
                        .replace(Regex("\\s+"), " ").trim().lowercase()
                }.distinct()
                val coverArt = tracks.firstOrNull { it.albumArtPath != null }?.albumArtPath
                ArtistData(
                    name = canonicalName,
                    trackCount = tracks.size,
                    albumCount = albums.size,
                    avatarArt = coverArt,
                    sampleAlbumCovers = tracks.mapNotNull { it.albumArtPath }.distinct().take(3),
                    tracks = tracks
                )
            }
            .sortedBy { it.name.lowercase() }
    }

    val spotlightArtist = remember(artistList) {
        artistList.maxByOrNull { it.tracks.sumOf { t -> t.playCount.coerceAtLeast(1) } }
    }
    val remainingArtists = remember(artistList, spotlightArtist) {
        if (spotlightArtist == null) artistList else artistList.filter { it.name != spotlightArtist.name }
    }
    val artistRows = remember(remainingArtists) { remainingArtists.chunked(2) }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 164.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        // Header
        item(key = "artists_header") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom
            ) {
                Text(
                    text = stringResource(R.string.nav_artists),
                    color = colors.textPrimary,
                    fontFamily = sfProFont,
                    fontSize = 30.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.8).sp
                )
                Text(
                    text = stringResource(R.string.artists_count_sub, artistList.size),
                    color = colors.textSecondary,
                    fontFamily = sfProFont,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }

        // Featured Artist Spotlight Monograph
        if (spotlightArtist != null) {
            item(key = "artists_spotlight") {
                val isActive = spotlightArtist.tracks.any { it.title == currentTrackTitle }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(ContinuousSquircle(24.dp))
                        .background(colors.surface)
                        .border(0.75.dp, colors.oakBorder, ContinuousSquircle(24.dp))
                        .appleSpringInteractive(enabled = true) { onSelectArtist(spotlightArtist.name) }
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    ArtistPortraitCircle(
                        artist = spotlightArtist,
                        diameter = 86.dp,
                        isActive = isActive,
                        sfProFont = sfProFont
                    )

                    Spacer(modifier = Modifier.width(16.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.artists_in_spotlight),
                            color = colors.accentText,
                            fontFamily = sfProFont,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = spotlightArtist.name,
                            color = colors.textPrimary,
                            fontFamily = sfProFont,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = stringResource(R.string.artists_albums_tracks, spotlightArtist.albumCount, spotlightArtist.trackCount),
                            color = colors.textSecondary,
                            fontFamily = sfProFont,
                            fontSize = 12.5.sp
                        )
                    }

                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(colors.textPrimary)
                            .clickable { onPlayAllArtist(spotlightArtist.tracks) },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = stringResource(R.string.artists_play_artist),
                            tint = colors.surface,
                            modifier = Modifier.size(21.dp)
                        )
                    }
                }
            }
        }

        // Virtualized Circular Medallion Rows (Staggered alternating ring diameters)
        itemsIndexed(artistRows, key = { idx, row -> "row_${idx}_${row.first().name}" }) { _, pair ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                pair.forEachIndexed { colIdx, artist ->
                    val isActive = artist.tracks.any { it.title == currentTrackTitle }
                    val size = if (colIdx == 0) 108.dp else 98.dp
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier
                            .weight(1f)
                            .padding(top = if (colIdx == 1) 14.dp else 0.dp)
                            .appleSpringInteractive(enabled = true) { onSelectArtist(artist.name) }
                    ) {
                        ArtistPortraitCircle(
                            artist = artist,
                            diameter = size,
                            isActive = isActive,
                            sfProFont = sfProFont
                        )
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = artist.name,
                            color = if (isActive) colors.accentText else colors.textPrimary,
                            fontFamily = sfProFont,
                            fontSize = 14.5.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center
                        )
                        Text(
                            text = stringResource(R.string.artists_albums_short_tracks, artist.albumCount, artist.trackCount),
                            color = colors.textSecondary,
                            fontFamily = sfProFont,
                            fontSize = 11.5.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center
                        )
                    }
                }
                if (pair.size == 1) Spacer(modifier = Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun ArtistPortraitCircle(
    artist: ArtistData,
    diameter: Dp,
    isActive: Boolean,
    sfProFont: FontFamily
) {
    val colors = IzemTheme.colors
    val tone = kMonogramTones[abs(artist.name.hashCode()) % kMonogramTones.size]
    val monogram = artist.name.firstOrNull()?.uppercaseChar()?.toString() ?: "?"

    Box(modifier = Modifier.size(diameter)) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .shadow(
                    elevation = if (colors.isDark) 14.dp else 8.dp,
                    shape = CircleShape,
                    spotColor = Color.Black.copy(alpha = 0.35f)
                )
                .clip(CircleShape)
                .background(if (artist.avatarArt != null) colors.surfaceElevated else tone)
                .border(
                    width = if (isActive) 2.5.dp else 1.2.dp,
                    color = if (isActive) colors.accentText else colors.oakBorder,
                    shape = CircleShape
                ),
            contentAlignment = Alignment.Center
        ) {
            if (artist.avatarArt != null) {
                AsyncImage(
                    model = artist.avatarArt,
                    contentDescription = artist.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Text(
                    text = monogram,
                    color = Color(0xFFF7F4EE),
                    fontFamily = sfProFont,
                    fontSize = (diameter.value * 0.34f).sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        if (isActive) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(4.dp)
                    .size(16.dp)
                    .clip(CircleShape)
                    .background(colors.accentText)
                    .border(2.dp, colors.surface, CircleShape)
            )
        }
    }
}

@Composable
internal fun EditorialArtistDetailView(
    artistName: String,
    avatarArt: String?,
    albums: List<Pair<String, String?>>,
    tracks: List<TrackEntity>,
    currentTrackTitle: String,
    isPlaying: Boolean,
    activeAccent: Color,
    sfProFont: FontFamily,
    onBack: () -> Unit,
    onPlayTrack: (TrackEntity) -> Unit,
    onPlayAll: () -> Unit,
    onSelectAlbum: (String) -> Unit,
    onAddToQueue: (TrackEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = IzemTheme.colors
    val monogram = artistName.firstOrNull()?.uppercaseChar()?.toString() ?: "?"
    val tone = kMonogramTones[abs(artistName.hashCode()) % kMonogramTones.size]

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 164.dp)
    ) {
        item(key = "artist_detail_back") {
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
                    contentDescription = stringResource(R.string.artists_back_to_artists),
                    tint = colors.textPrimary,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.nav_artists),
                    color = colors.textPrimary,
                    fontFamily = sfProFont,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }

        item(key = "artist_detail_hero") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .size(134.dp)
                        .shadow(16.dp, CircleShape, spotColor = Color.Black.copy(alpha = 0.4f))
                        .clip(CircleShape)
                        .background(if (avatarArt != null) colors.surfaceElevated else tone)
                        .border(1.5.dp, colors.oakBorder, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    if (avatarArt != null) {
                        AsyncImage(
                            model = avatarArt,
                            contentDescription = artistName,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Text(
                            text = monogram,
                            color = Color(0xFFF7F4EE),
                            fontFamily = sfProFont,
                            fontSize = 48.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                Text(
                    text = artistName,
                    color = colors.textPrimary,
                    fontFamily = sfProFont,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.6).sp,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = stringResource(R.string.artists_albums_songs, albums.size, tracks.size),
                    color = colors.textSecondary,
                    fontFamily = sfProFont,
                    fontSize = 13.5.sp
                )

                Spacer(modifier = Modifier.height(14.dp))

                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(colors.textPrimary)
                        .appleSpringInteractive(enabled = true) { onPlayAll() }
                        .padding(horizontal = 24.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        tint = colors.surface,
                        modifier = Modifier.size(19.dp)
                    )
                    Text(
                        text = stringResource(R.string.artists_play_artist),
                        color = colors.surface,
                        fontFamily = sfProFont,
                        fontSize = 13.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }

        if (albums.isNotEmpty()) {
            item(key = "artist_discography") {
                Column(modifier = Modifier.padding(top = 16.dp, bottom = 10.dp)) {
                    Text(
                        text = stringResource(R.string.artists_discography),
                        color = colors.textPrimary,
                        fontFamily = sfProFont,
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 6.dp)
                    )
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 18.dp),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(albums, key = { "disc_${it.first}" }) { (albumName, cover) ->
                            Column(
                                modifier = Modifier
                                    .width(108.dp)
                                    .appleSpringInteractive(enabled = true) { onSelectAlbum(albumName) }
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(108.dp)
                                        .clip(ContinuousSquircle(12.dp))
                                        .background(colors.surfaceElevated)
                                        .border(0.75.dp, colors.oakBorder, ContinuousSquircle(12.dp)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (cover != null) {
                                        AsyncImage(
                                            model = cover,
                                            contentDescription = albumName,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    } else {
                                        Icon(Icons.Rounded.Album, null, tint = colors.oakGrain, modifier = Modifier.size(34.dp))
                                    }
                                }
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = albumName,
                                    color = colors.textPrimary,
                                    fontFamily = sfProFont,
                                    fontSize = 12.5.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }

        item(key = "artist_tracks_hdr") {
            Text(
                text = stringResource(R.string.nav_tracks),
                color = colors.textPrimary,
                fontFamily = sfProFont,
                fontSize = 19.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 18.dp, top = 12.dp, bottom = 6.dp)
            )
        }

        itemsIndexed(tracks, key = { idx, t -> "art_trk_${idx}_${t.uri}" }) { _, track ->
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
                            text = track.album.ifBlank { stringResource(R.string.common_local_album) },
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
