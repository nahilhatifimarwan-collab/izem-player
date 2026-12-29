package com.example.miplayerv13.screens

import com.example.miplayerv13.R
import androidx.compose.ui.res.stringResource
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.miplayerv13.components.AnimatedCoverStyle
import com.example.miplayerv13.components.IzemAlbumLayoutMode
import com.example.miplayerv13.components.IzemAnimatedAlbumCover
import com.example.miplayerv13.components.IzemMiniWaveVisualizer
import com.example.miplayerv13.components.IzemSleeveBookletSheet
import com.example.miplayerv13.components.appleSpringInteractive
import com.example.miplayerv13.data.CatalogDeduplicator
import com.example.miplayerv13.database.TrackEntity
import com.example.miplayerv13.ui.liquidglass.ContinuousSquircle
import com.example.miplayerv13.ui.theme.IzemTheme
import com.example.miplayerv13.utils.formatTime

/** Intermediate album data model */
data class AlbumItemData(
    val name: String,
    val artist: String,
    val year: String,
    val coverArt: String?,
    val tracks: List<TrackEntity>
)

/**
 * IZEM ÁLBUMES — Vinyl Crate Shelf, Asymmetric Magazine & Catalog List.
 *
 * Completely replaces generic rounded cards:
 * - Persisted view-mode switcher in header: Estantería (Record Shelf) | Revista | Lista
 * - Featured Gatefold Hero: square cardboard sleeve with a physical LP disc emerging horizontally
 * - Record Bins placed on subtle oak shelf plank lines with labels printed cleanly on the canvas below
 * - Album Detail: full-bleed atmospheric header + physical LP sleeve + vinyl record + real multidisc
 *   track ordering (strictly discNumber -> trackNumber -> filename natural fallback, never alpha!).
 */
internal fun <T> buildAlbumShelfRows(albumList: List<T>, leadAlbum: T?): List<List<T>> =
    albumList.filterNot { it === leadAlbum }.chunked(2)

@Composable
fun EditorialAlbumsScreen(
    allTracks: List<TrackEntity>,
    currentTrackTitle: String,
    isPlaying: Boolean,
    activeAccent: Color,
    sfProFont: FontFamily,
    selectedAlbum: String?,
    onSelectAlbum: (String?) -> Unit,
    onPlayTrack: (TrackEntity, List<TrackEntity>) -> Unit,
    onPlayAlbum: (List<TrackEntity>) -> Unit,
    onAddToQueue: (TrackEntity) -> Unit,
    layoutMode: IzemAlbumLayoutMode = IzemAlbumLayoutMode.SHELF,
    onLayoutModeChange: (IzemAlbumLayoutMode) -> Unit = {},
    animatedCoverStyle: AnimatedCoverStyle = AnimatedCoverStyle.HOLOGRAPHIC_FOIL,
    naturalOrderFn: (String) -> String = { it.substringAfterLast("/").lowercase() },
    onMoreOptions: ((TrackEntity) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val colors = IzemTheme.colors

    val albumList = remember(allTracks) {
        CatalogDeduplicator.groupTracksIntoAlbums(
            tracks = allTracks,
            naturalOrderFn = naturalOrderFn
        ).map { grp ->
            AlbumItemData(
                name = grp.name,
                artist = grp.artist,
                year = grp.year,
                coverArt = grp.coverArt,
                tracks = grp.tracks
            )
        }
    }

    if (selectedAlbum != null) {
        val targetAlbumKey = CatalogDeduplicator.normalizeGroupingText(selectedAlbum)
        val matchedAlbum = albumList.firstOrNull {
            CatalogDeduplicator.normalizeGroupingText(it.name) == targetAlbumKey
        }
        val albumTracks = matchedAlbum?.tracks ?: emptyList()

        EditorialAlbumDetailView(
            albumTitle = matchedAlbum?.name ?: selectedAlbum,
            artist = matchedAlbum?.artist ?: "Artista desconocido",
            year = matchedAlbum?.year.orEmpty(),
            coverArt = matchedAlbum?.coverArt,
            tracks = albumTracks,
            currentTrackTitle = currentTrackTitle,
            isPlaying = isPlaying,
            activeAccent = activeAccent,
            sfProFont = sfProFont,
            onBack = { onSelectAlbum(null) },
            onPlayTrack = { track -> onPlayTrack(track, albumTracks) },
            onPlayAlbum = { onPlayAlbum(albumTracks) },
            onShuffleAlbum = {
                val shuf = albumTracks.shuffled()
                if (shuf.isNotEmpty()) onPlayAlbum(shuf)
            },
            onAddToQueue = onAddToQueue,
            animatedCoverStyle = animatedCoverStyle,
            onMoreOptions = onMoreOptions,
            modifier = modifier
        )
        return
    }

    fun albumIsPlaying(album: AlbumItemData): Boolean =
        currentTrackTitle.isNotBlank() && isPlaying && album.tracks.any { it.title == currentTrackTitle }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 164.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // 1. Clean Display Header + Mode Switcher
        item(key = "albums_header") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Bottom
                ) {
                    Text(
                        text = stringResource(R.string.nav_albums),
                        color = colors.textPrimary,
                        fontFamily = sfProFont,
                        fontSize = 30.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.8).sp
                    )
                    Text(
                        text = stringResource(R.string.albums_editions_count, albumList.size),
                        color = colors.textSecondary,
                        fontFamily = sfProFont,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                }

                // Segmented View Switcher
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(ContinuousSquircle(14.dp))
                        .background(colors.surface)
                        .border(0.75.dp, colors.divider, ContinuousSquircle(14.dp))
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    IzemAlbumLayoutMode.entries.forEach { mode ->
                        val selected = layoutMode == mode
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(ContinuousSquircle(10.dp))
                                .background(
                                    if (selected) colors.oakLight else Color.Transparent
                                )
                                .clickable { onLayoutModeChange(mode) }
                                .padding(vertical = 8.dp, horizontal = 4.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = mode.label,
                                color = if (selected) Color(0xFF1A1713) else colors.textSecondary,
                                fontFamily = sfProFont,
                                fontSize = 11.5.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }

        when (layoutMode) {
            IzemAlbumLayoutMode.SHELF -> {
                // Featured Physical Gatefold Vinyl Banner
                val leadAlbum = albumList.maxByOrNull { it.tracks.size } ?: albumList.firstOrNull()
                if (leadAlbum != null) {
                    item(key = "shelf_gatefold") {
                        GatefoldFeaturedBanner(
                            album = leadAlbum,
                            isCurrentlyPlaying = albumIsPlaying(leadAlbum),
                            isPlaying = isPlaying,
                            sfProFont = sfProFont,
                            onSelect = { onSelectAlbum(leadAlbum.name) },
                            onPlay = { onPlayAlbum(leadAlbum.tracks) }
                        )
                    }
                }

                // Physical Record Shelf Rows (2 per oak shelf ledge)
                val shelfRows = buildAlbumShelfRows(albumList, leadAlbum)
                itemsIndexed(shelfRows, key = { idx, row -> "shelf_${idx}_${row.first().name}" }) { _, rowAlbums ->
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            rowAlbums.forEach { album ->
                                VinylSleeveShelfTile(
                                    album = album,
                                    isCurrentlyPlaying = albumIsPlaying(album),
                                    sfProFont = sfProFont,
                                    onClick = { onSelectAlbum(album.name) },
                                    modifier = Modifier.weight(1f)
                                )
                            }
                            if (rowAlbums.size == 1) {
                                Spacer(modifier = Modifier.weight(1f))
                            }
                        }

                        // Warm Scandinavian oak plank line under each crate row
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(3.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(
                                    Brush.horizontalGradient(
                                        listOf(
                                            colors.oakMid.copy(alpha = 0.55f),
                                            colors.oakGrain.copy(alpha = 0.25f)
                                        )
                                    )
                                )
                        )
                    }
                }
            }

            IzemAlbumLayoutMode.MAGAZINE -> {
                val chunks = albumList.chunked(6)
                chunks.forEachIndexed { chunkIdx, chunk ->
                    val hero = chunk.getOrNull(0)
                    if (hero != null) {
                        item(key = "mag_hero_${chunkIdx}_${hero.name}") {
                            MagazineHeroBanner(
                                album = hero,
                                isCurrentlyPlaying = albumIsPlaying(hero),
                                sfProFont = sfProFont,
                                onClick = { onSelectAlbum(hero.name) },
                                onPlay = { onPlayAlbum(hero.tracks) }
                            )
                        }
                    }

                    val dual = chunk.drop(1).take(2)
                    if (dual.isNotEmpty()) {
                        item(key = "mag_dual_$chunkIdx") {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                dual.forEach { album ->
                                    VinylSleeveShelfTile(
                                        album = album,
                                        isCurrentlyPlaying = albumIsPlaying(album),
                                        sfProFont = sfProFont,
                                        onClick = { onSelectAlbum(album.name) },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                                if (dual.size == 1) Spacer(modifier = Modifier.weight(1f))
                            }
                        }
                    }

                    val tri = chunk.drop(3).take(3)
                    if (tri.isNotEmpty()) {
                        item(key = "mag_tri_$chunkIdx") {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                tri.forEach { album ->
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .appleSpringInteractive(enabled = true) { onSelectAlbum(album.name) }
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .aspectRatio(1f)
                                                .clip(ContinuousSquircle(12.dp))
                                                .background(colors.surfaceElevated)
                                        ) {
                                            if (album.coverArt != null) {
                                                AsyncImage(
                                                    model = album.coverArt,
                                                    contentDescription = album.name,
                                                    contentScale = ContentScale.Crop,
                                                    modifier = Modifier.fillMaxSize()
                                                )
                                            }
                                        }
                                        Spacer(modifier = Modifier.height(5.dp))
                                        Text(
                                            text = album.name,
                                            color = colors.textPrimary,
                                            fontFamily = sfProFont,
                                            fontSize = 11.5.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                repeat(3 - tri.size) {
                                    Spacer(modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }
                }
            }

            IzemAlbumLayoutMode.LIST -> {
                itemsIndexed(albumList, key = { idx, a -> "list_${idx}_${a.name}" }) { _, album ->
                    val playingThis = albumIsPlaying(album)
                    Column(modifier = Modifier.fillMaxWidth()) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(ContinuousSquircle(12.dp))
                                .background(
                                    if (playingThis) colors.accent.copy(alpha = 0.12f) else Color.Transparent
                                )
                                .appleSpringInteractive(enabled = true) { onSelectAlbum(album.name) }
                                .padding(horizontal = 4.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(56.dp)
                                    .clip(ContinuousSquircle(10.dp))
                                    .background(colors.surfaceElevated)
                                    .border(0.75.dp, colors.oakBorder, ContinuousSquircle(10.dp)),
                                contentAlignment = Alignment.Center
                            ) {
                                if (album.coverArt != null) {
                                    AsyncImage(
                                        model = album.coverArt,
                                        contentDescription = album.name,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                } else {
                                    Icon(Icons.Rounded.Album, null, tint = colors.oakGrain, modifier = Modifier.size(24.dp))
                                }
                            }

                            Spacer(modifier = Modifier.width(12.dp))

                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = album.name,
                                    color = if (playingThis) colors.accentText else colors.textPrimary,
                                    fontFamily = sfProFont,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                val meta = buildString {
                                    append(album.artist)
                                    if (album.year.isNotBlank()) append(" · ${album.year}")
                                    append(" · ${album.tracks.size} pistas")
                                }
                                Text(
                                    text = meta,
                                    color = colors.textSecondary,
                                    fontFamily = sfProFont,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(colors.surfaceSubtle)
                                    .clickable { onPlayAlbum(album.tracks) },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.PlayArrow,
                                    contentDescription = stringResource(R.string.albums_play_album),
                                    tint = colors.textPrimary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        HorizontalDivider(
                            color = colors.divider,
                            modifier = Modifier.padding(start = 72.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GatefoldFeaturedBanner(
    album: AlbumItemData,
    isCurrentlyPlaying: Boolean,
    isPlaying: Boolean,
    sfProFont: FontFamily,
    onSelect: () -> Unit,
    onPlay: () -> Unit
) {
    val colors = IzemTheme.colors
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .clip(ContinuousSquircle(22.dp))
            .background(colors.surface)
            .border(0.75.dp, colors.oakBorder, ContinuousSquircle(22.dp))
            .appleSpringInteractive(enabled = true) { onSelect() }
            .padding(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Physical LP Sleeve + Peeking Vinyl Record on the right
            Box(
                modifier = Modifier
                    .width(108.dp)
                    .height(92.dp)
            ) {
                // Vinyl disc emerging from right pocket
                Box(
                    modifier = Modifier
                        .size(82.dp)
                        .align(Alignment.CenterEnd)
                        .shadow(8.dp, CircleShape)
                        .clip(CircleShape)
                ) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val r = size.minDimension / 2f
                        val c = Offset(size.width / 2f, size.height / 2f)
                        drawCircle(Color(0xFF121318), radius = r, center = c)
                        for (g in 1..6) {
                            drawCircle(
                                Color.White.copy(alpha = 0.12f),
                                radius = r * (0.5f + g * 0.065f),
                                center = c,
                                style = Stroke(0.7.dp.toPx())
                            )
                        }
                        drawCircle(colors.oakMid, radius = r * 0.34f, center = c)
                    }
                }

                // Cardboard sleeve front
                Box(
                    modifier = Modifier
                        .size(90.dp)
                        .align(Alignment.CenterStart)
                        .shadow(12.dp, ContinuousSquircle(10.dp), spotColor = Color.Black.copy(alpha = 0.4f))
                        .clip(ContinuousSquircle(10.dp))
                        .background(colors.surfaceElevated)
                        .border(0.75.dp, colors.oakBorder, ContinuousSquircle(10.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    if (album.coverArt != null) {
                        AsyncImage(
                            model = album.coverArt,
                            contentDescription = album.name,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    } else {
                        Icon(Icons.Rounded.Album, null, tint = colors.oakGrain, modifier = Modifier.size(36.dp))
                    }
                }
            }

            Spacer(modifier = Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = if (album.year.isNotBlank()) stringResource(R.string.albums_edition_year, album.year) else stringResource(R.string.albums_edition_featured),
                    color = colors.textSecondary,
                    fontFamily = sfProFont,
                    fontSize = 11.5.sp,
                    fontWeight = FontWeight.Medium
                )
                Spacer(modifier = Modifier.height(3.dp))
                Text(
                    text = album.name,
                    color = colors.textPrimary,
                    fontFamily = sfProFont,
                    fontSize = 19.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = stringResource(R.string.albums_artist_tracks, album.artist, album.tracks.size),
                    color = colors.textSecondary,
                    fontFamily = sfProFont,
                    fontSize = 12.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(10.dp))
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(if (isCurrentlyPlaying) colors.accent else colors.textPrimary)
                        .clickable { onPlay() }
                        .padding(horizontal = 14.dp, vertical = 7.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(
                            imageVector = if (isCurrentlyPlaying && isPlaying) Icons.Rounded.GraphicEq else Icons.Rounded.PlayArrow,
                            contentDescription = stringResource(R.string.albums_play_album),
                            tint = if (isCurrentlyPlaying) colors.onAccent else colors.surface,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = if (isCurrentlyPlaying && isPlaying) "Sonando" else "Reproducir",
                            color = if (isCurrentlyPlaying) colors.onAccent else colors.surface,
                            fontFamily = sfProFont,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun VinylSleeveShelfTile(
    album: AlbumItemData,
    isCurrentlyPlaying: Boolean,
    sfProFont: FontFamily,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = IzemTheme.colors
    Column(
        modifier = modifier.appleSpringInteractive(enabled = true) { onClick() }
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(0.95f)
        ) {
            // Subtle vinyl disc top silhouette behind square LP jacket
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.84f)
                    .aspectRatio(1f)
                    .align(Alignment.TopCenter)
                    .clip(CircleShape)
                    .background(Color(0xFF141519))
                    .border(0.6.dp, Color.White.copy(alpha = 0.14f), CircleShape)
            )

            // Main square album sleeve sitting cleanly at bottom of tile
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1f)
                    .align(Alignment.BottomCenter)
                    .shadow(
                        elevation = if (colors.isDark) 12.dp else 8.dp,
                        shape = ContinuousSquircle(12.dp),
                        spotColor = Color.Black.copy(alpha = 0.35f)
                    )
                    .clip(ContinuousSquircle(12.dp))
                    .background(colors.surfaceElevated)
                    .border(
                        width = if (isCurrentlyPlaying) 1.5.dp else 0.75.dp,
                        color = if (isCurrentlyPlaying) colors.accentText else colors.oakBorder,
                        shape = ContinuousSquircle(12.dp)
                    ),
                contentAlignment = Alignment.Center
            ) {
                if (album.coverArt != null) {
                    AsyncImage(
                        model = album.coverArt,
                        contentDescription = album.name,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(Icons.Rounded.Album, null, tint = colors.oakGrain, modifier = Modifier.size(44.dp))
                }
            }
        }

        Spacer(modifier = Modifier.height(7.dp))
        Text(
            text = album.name,
            color = if (isCurrentlyPlaying) colors.accentText else colors.textPrimary,
            fontFamily = sfProFont,
            fontSize = 13.5.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = if (album.year.isNotBlank()) "${album.artist} · ${album.year}" else album.artist,
            color = colors.textSecondary,
            fontFamily = sfProFont,
            fontSize = 11.5.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun MagazineHeroBanner(
    album: AlbumItemData,
    isCurrentlyPlaying: Boolean,
    sfProFont: FontFamily,
    onClick: () -> Unit,
    onPlay: () -> Unit
) {
    val colors = IzemTheme.colors
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(248.dp)
            .shadow(16.dp, ContinuousSquircle(20.dp), spotColor = Color.Black.copy(alpha = 0.45f))
            .clip(ContinuousSquircle(20.dp))
            .appleSpringInteractive(enabled = true) { onClick() }
    ) {
        if (album.coverArt != null) {
            AsyncImage(
                model = album.coverArt,
                contentDescription = album.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Brush.linearGradient(listOf(colors.oakLight, colors.oakMid))),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.Album, null, tint = colors.oakGrain, modifier = Modifier.size(64.dp))
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.65f)
                .align(Alignment.BottomCenter)
                .background(
                    Brush.verticalGradient(
                        listOf(Color.Transparent, Color(0xFF0D0F14).copy(alpha = 0.92f))
                    )
                )
        )

        Row(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = album.name,
                    color = Color.White,
                    fontFamily = sfProFont,
                    fontSize = 21.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = stringResource(R.string.albums_artist_tracks, album.artist, album.tracks.size),
                    color = Color.White.copy(alpha = 0.78f),
                    fontFamily = sfProFont,
                    fontSize = 13.sp,
                    maxLines = 1
                )
            }

            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(CircleShape)
                    .background(if (isCurrentlyPlaying) colors.accent else colors.oakLight)
                    .clickable { onPlay() },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = stringResource(R.string.action_play),
                    tint = Color(0xFF1A1713),
                    modifier = Modifier.size(22.dp)
                )
            }
        }
    }
}

@Composable
internal fun EditorialAlbumDetailView(
    albumTitle: String,
    artist: String,
    year: String,
    coverArt: String?,
    tracks: List<TrackEntity>,
    currentTrackTitle: String,
    isPlaying: Boolean,
    activeAccent: Color,
    sfProFont: FontFamily,
    onBack: () -> Unit,
    onPlayTrack: (TrackEntity) -> Unit,
    onPlayAlbum: () -> Unit,
    onShuffleAlbum: () -> Unit,
    onAddToQueue: (TrackEntity) -> Unit,
    animatedCoverStyle: AnimatedCoverStyle = AnimatedCoverStyle.HOLOGRAPHIC_FOIL,
    onMoreOptions: ((TrackEntity) -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val colors = IzemTheme.colors
    var showBookletSheet by remember { mutableStateOf(false) }
    val discGroups = remember(tracks) {
        tracks.groupBy { it.discNumber.coerceAtLeast(1) }.toSortedMap()
    }
    val hasMultipleDiscs = discGroups.size > 1

    Box(modifier = modifier.fillMaxSize()) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 164.dp)
    ) {
        // Back Button Bar — aligned strictly to the 18.dp edge grid
        item(key = "detail_back") {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .padding(start = 18.dp, top = 8.dp, bottom = 8.dp)
                    .heightIn(min = 48.dp)
                    .clip(CircleShape)
                    .background(colors.surface)
                    .border(0.75.dp, colors.divider, CircleShape)
                    .clickable { onBack() }
                    .padding(horizontal = 14.dp, vertical = 8.dp)
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = stringResource(R.string.albums_back_to_albums),
                    tint = colors.textPrimary,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.nav_albums),
                    color = colors.textPrimary,
                    fontFamily = sfProFont,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }

        // Physical Gatefold Artwork + Independent Vinyl Showcase
        item(key = "detail_hero") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    modifier = Modifier
                        .width(260.dp)
                        .height(210.dp),
                    contentAlignment = Alignment.CenterStart
                ) {
                    // Vinyl emerging behind sleeve
                    Box(
                        modifier = Modifier
                            .size(186.dp)
                            .align(Alignment.CenterEnd)
                            .shadow(14.dp, CircleShape)
                            .clip(CircleShape)
                    ) {
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val r = size.minDimension / 2f
                            val c = Offset(size.width / 2f, size.height / 2f)
                            drawCircle(Color(0xFF111217), radius = r, center = c)
                            for (g in 1..10) {
                                drawCircle(
                                    Color.White.copy(alpha = if (g % 2 == 0) 0.14f else 0.06f),
                                    radius = r * (0.44f + g * 0.05f),
                                    center = c,
                                    style = Stroke(0.75.dp.toPx())
                                )
                            }
                            drawCircle(colors.oakMid, radius = r * 0.34f, center = c)
                        }
                    }

                    // Main animated album cover sleeve (tocar abre libreto físico 3D)
                    val isThisAlbumPlaying = isPlaying && tracks.any { it.title == currentTrackTitle }
                    IzemAnimatedAlbumCover(
                        artworkModel = coverArt,
                        contentDescription = albumTitle,
                        isPlaying = isThisAlbumPlaying,
                        isVisible = true,
                        style = animatedCoverStyle,
                        accentColor = activeAccent,
                        cornerRadius = 14.dp,
                        showBookletHint = true,
                        onOpenBooklet = { showBookletSheet = true },
                        modifier = Modifier
                            .size(204.dp)
                            .align(Alignment.CenterStart)
                            .clickable { showBookletSheet = true }
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))

                Text(
                    text = albumTitle,
                    color = colors.textPrimary,
                    fontFamily = sfProFont,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.5).sp
                )
                Spacer(modifier = Modifier.height(2.dp))
                val metaText = if (year.isNotBlank()) "$artist · $year · ${tracks.size} pistas"
                else "$artist · ${tracks.size} pistas"
                Text(
                    text = metaText,
                    color = colors.textSecondary,
                    fontFamily = sfProFont,
                    fontSize = 13.5.sp,
                    fontWeight = FontWeight.Medium
                )

                Spacer(modifier = Modifier.height(16.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(ContinuousSquircle(14.dp))
                            .background(colors.textPrimary)
                            .appleSpringInteractive(enabled = true) { onPlayAlbum() }
                            .padding(vertical = 12.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.PlayArrow,
                            contentDescription = stringResource(R.string.action_play),
                            tint = colors.surface,
                            modifier = Modifier.size(19.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.action_play),
                            color = colors.surface,
                            fontFamily = sfProFont,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }

                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .clip(ContinuousSquircle(14.dp))
                            .background(colors.surface)
                            .border(0.75.dp, colors.divider, ContinuousSquircle(14.dp))
                            .appleSpringInteractive(enabled = true) {
                                onShuffleAlbum()
                            }
                            .padding(vertical = 12.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Shuffle,
                            contentDescription = stringResource(R.string.action_shuffle),
                            tint = colors.textPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.action_shuffle),
                            color = colors.textPrimary,
                            fontFamily = sfProFont,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }

        // Multidisc-aware track list
        discGroups.forEach { (discNum, discTracks) ->
            if (hasMultipleDiscs) {
                item(key = "disc_hdr_$discNum") {
                    Text(
                        text = stringResource(R.string.albums_disc_number, discNum),
                        color = colors.textSecondary,
                        fontFamily = sfProFont,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(start = 18.dp, top = 16.dp, bottom = 6.dp)
                    )
                }
            }

            itemsIndexed(discTracks, key = { idx, t -> "detail_trk_${discNum}_${idx}_${t.uri}" }) { _, track ->
                val isCurrent = track.title == currentTrackTitle
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(if (isCurrent) colors.accent.copy(alpha = 0.12f) else Color.Transparent)
                            .clickable { onPlayTrack(track) }
                            .padding(horizontal = 18.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier.width(30.dp),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            if (isCurrent && isPlaying) {
                                IzemMiniWaveVisualizer(isPlaying = true, accentColor = colors.accentText)
                            } else {
                                Text(
                                    text = if (track.trackNumber > 0) String.format("%02d", track.trackNumber) else "•",
                                    color = if (isCurrent) colors.accentText else colors.textMuted,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }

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
                                text = track.artist.ifBlank { artist },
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
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Medium,
                                style = TextStyle(fontFeatureSettings = "tnum")
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                        }

                        if (track.format.isNotBlank()) {
                            Text(
                                text = track.format.uppercase(),
                                color = colors.textMuted,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.sp
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                        }

                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(CircleShape)
                                .clickable { onMoreOptions?.invoke(track) ?: onAddToQueue(track) },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.MoreVert,
                                contentDescription = stringResource(R.string.common_add_to_queue),
                                tint = colors.textSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    HorizontalDivider(
                        color = colors.divider,
                        modifier = Modifier.padding(start = 48.dp, end = 18.dp)
                    )
                }
            }
        }
    }

    if (showBookletSheet) {
        val activeObj = tracks.firstOrNull { it.title == currentTrackTitle } ?: tracks.firstOrNull()
        IzemSleeveBookletSheet(
            albumTitle = albumTitle,
            artist = artist,
            year = year,
            genre = activeObj?.genre.orEmpty(),
            artworkModel = coverArt,
            currentTrack = activeObj,
            albumTracks = tracks,
            sampleRateHz = activeObj?.sampleRateHz ?: 0,
            bitDepth = activeObj?.bitDepth ?: 0,
            bitrateKbps = activeObj?.bitrateKbps ?: 0,
            replayGainDb = 0f,
            activeProfileName = "",
            coverStyle = animatedCoverStyle,
            isPlaying = isPlaying && tracks.any { it.title == currentTrackTitle },
            accentColor = activeAccent,
            sfProFont = sfProFont,
            onPlayTrack = { chosen ->
                onPlayTrack(chosen)
                showBookletSheet = false
            },
            onDismiss = { showBookletSheet = false }
        )
    }
    }
}
