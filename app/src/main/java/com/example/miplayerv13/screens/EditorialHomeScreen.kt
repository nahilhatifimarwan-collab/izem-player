package com.example.miplayerv13.screens

import androidx.compose.ui.res.stringResource
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.miplayerv13.R
import com.example.miplayerv13.data.CatalogDeduplicator
import com.example.miplayerv13.utils.izemStr
import com.example.miplayerv13.components.IzemLogoBadge
import com.example.miplayerv13.components.IzemMiniWaveVisualizer
import com.example.miplayerv13.components.appleSpringInteractive
import com.example.miplayerv13.database.TrackEntity
import com.example.miplayerv13.ui.liquidglass.ContinuousSquircle
import com.example.miplayerv13.ui.theme.IzemTheme
import java.util.Calendar
import kotlin.math.cos
import kotlin.math.sin

/**
 * IZEM INICIO — Sunlit Atelier & Oak Console Composition
 *
 * Completely distinct visual composition:
 * - Clean Apple Music display greeting ("Escuchar") with utility triggers (Search, Theme, Folder, Settings)
 * - Sculptural Light Oak Turntable Console hero with independent jacket + spinning platter
 * - Editorial Studio Split: Top album spotlight + Wrapped Story oak slate
 * - Oak-shelved horizontal LP sleeve collection (titles clean below art, zero dark card wrappers)
 * - Borderless hairline typographic recent tracks ledger
 */
@Composable
fun EditorialHomeScreen(
    allTracks: List<TrackEntity>,
    currentTrack: TrackEntity?,
    isPlaying: Boolean,
    activeAccent: Color,
    sfProFont: FontFamily,
    onTrackSelect: (TrackEntity) -> Unit,
    onOpenFullPlayer: () -> Unit,
    onNavigateToAlbums: () -> Unit,
    onNavigateToArtists: () -> Unit,
    onOpenSettings: () -> Unit,
    onTogglePlay: () -> Unit,
    onOpenSearch: () -> Unit = {},
    onToggleAppearance: () -> Unit = {},
    onOpenFolderPicker: () -> Unit = {},
    onLoadDemoTracks: () -> Unit = {},
    onOpenWrappedStory: () -> Unit = {},
    onOpenAlbum: (String) -> Unit = {},
    onOpenArtist: (String) -> Unit = {},
    ownerDisplayName: String = "",
    modifier: Modifier = Modifier
) {
    val colors = IzemTheme.colors

    val currentHour = remember { Calendar.getInstance().get(Calendar.HOUR_OF_DAY) }
    val greeting = when (currentHour) {
        in 6..12 -> stringResource(R.string.home_greeting_morning)
        in 13..20 -> stringResource(R.string.home_greeting_afternoon)
        else -> stringResource(R.string.home_greeting_evening)
    }

    val albums = remember(allTracks) {
        CatalogDeduplicator.groupTracksIntoAlbums(
            tracks = allTracks.filter { it.album.isNotBlank() && it.album != "Álbum local" }
        )
            .map { grp ->
                val head = grp.tracks.first().copy(artist = grp.artist, album = grp.name)
                head to (grp.coverArt to grp.tracks.size)
            }
            .take(12)
    }

    val topMostPlayedTrack = remember(allTracks) {
        allTracks.maxByOrNull { it.playCount }
    }

    val recentTracks = remember(allTracks) {
        allTracks.take(12)
    }

    val artists = remember(allTracks) {
        allTracks
            .filter { it.artist.isNotBlank() && it.artist != "Artista desconocido" }
            .groupBy { it.artist }
            .values
            .mapNotNull { it.firstOrNull() }
            .take(10)
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 164.dp),
        verticalArrangement = Arrangement.spacedBy(22.dp)
    ) {
        // 1. Clean Apple-inspired Top Bar
        item(key = "home_header") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        text = if (ownerDisplayName.isNotBlank() && ownerDisplayName != "Mi Estudio Izem") {
                            "$greeting, $ownerDisplayName"
                        } else greeting,
                        color = colors.textSecondary,
                        fontFamily = sfProFont,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = izemStr(R.string.home_title_listen),
                        color = colors.textPrimary,
                        fontFamily = sfProFont,
                        fontSize = 27.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.7).sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Botón de lupa prominente con acabado Liquid Glass
                    val glassShape = ContinuousSquircle(18.dp)
                    Row(
                        modifier = Modifier
                            .height(46.dp)
                            .shadow(10.dp, glassShape, spotColor = activeAccent.copy(alpha = 0.28f))
                            .clip(glassShape)
                            .background(
                                Brush.verticalGradient(
                                    listOf(
                                        Color.White.copy(alpha = if (colors.isDark) 0.22f else 0.78f),
                                        colors.surfaceElevated.copy(alpha = if (colors.isDark) 0.68f else 0.88f)
                                    )
                                )
                            )
                            .border(
                                1.dp,
                                Color.White.copy(alpha = if (colors.isDark) 0.34f else 0.72f),
                                glassShape
                            )
                            .clickable(onClick = onOpenSearch)
                            .padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = izemStr(R.string.action_search),
                            tint = colors.textPrimary,
                            modifier = Modifier.size(23.dp)
                        )
                        Text(
                            text = izemStr(R.string.action_search),
                            color = colors.textPrimary,
                            fontFamily = sfProFont,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                    }
                    HomeUtilityIcon(
                        icon = if (colors.isDark) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                        contentDescription = stringResource(R.string.common_toggle_theme),
                        onClick = onToggleAppearance
                    )
                    HomeUtilityIcon(
                        icon = Icons.Rounded.CreateNewFolder,
                        contentDescription = stringResource(R.string.common_add_folder),
                        onClick = onOpenFolderPicker
                    )
                }
            }
        }

        // 2. Sculptural Open Scandinavian Oak Turntable Console Preview
        item(key = "home_turntable_console") {
            EditorialTurntableHero(
                track = currentTrack ?: allTracks.firstOrNull(),
                hasActivePlayback = currentTrack != null,
                isPlaying = isPlaying,
                activeAccent = activeAccent,
                sfProFont = sfProFont,
                onOpenPlayer = {
                    if (currentTrack != null) {
                        onOpenFullPlayer()
                    } else if (allTracks.isNotEmpty()) {
                        onTrackSelect(allTracks.first())
                        onOpenFullPlayer()
                    }
                },
                onTogglePlay = {
                    if (currentTrack != null) {
                        onTogglePlay()
                    } else if (allTracks.isNotEmpty()) {
                        onTrackSelect(allTracks.first())
                    }
                }
            )
        }

        // 3. Asymmetric Studio Split Bento (Top Rotation + Wrapped Capsule)
        if (allTracks.isNotEmpty()) {
            item(key = "home_studio_split") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(164.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Left: Top Rotation Highlight
                    val highlight = topMostPlayedTrack ?: allTracks.first()
                    Box(
                        modifier = Modifier
                            .weight(1.15f)
                            .fillMaxHeight()
                            .clip(ContinuousSquircle(20.dp))
                            .background(colors.surface)
                            .border(0.75.dp, colors.divider, ContinuousSquircle(20.dp))
                            .appleSpringInteractive(enabled = true) { onTrackSelect(highlight) }
                            .padding(14.dp)
                    ) {
                        Column(
                            modifier = Modifier.fillMaxSize(),
                            verticalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.Top
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(56.dp)
                                        .clip(ContinuousSquircle(12.dp))
                                        .background(colors.surfaceElevated),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (highlight.albumArtPath != null) {
                                        AsyncImage(
                                            model = highlight.albumArtPath,
                                            contentDescription = highlight.title,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    } else {
                                        Icon(
                                            Icons.Rounded.Album,
                                            contentDescription = null,
                                            tint = colors.oakGrain,
                                            modifier = Modifier.size(28.dp)
                                        )
                                    }
                                }
                                Icon(
                                    imageVector = Icons.Rounded.PlayCircleFilled,
                                    contentDescription = stringResource(R.string.action_play),
                                    tint = colors.accentText,
                                    modifier = Modifier.size(28.dp)
                                )
                            }

                            Spacer(modifier = Modifier.height(14.dp))

                            Column {
                                Text(
                                    text = stringResource(R.string.home_in_rotation),
                                    color = colors.textSecondary,
                                    fontFamily = sfProFont,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Medium
                                )
                                Text(
                                    text = highlight.title,
                                    color = colors.textPrimary,
                                    fontFamily = sfProFont,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = highlight.artist.ifBlank { "Biblioteca Izem" },
                                    color = colors.textSecondary,
                                    fontFamily = sfProFont,
                                    fontSize = 12.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    // Right: Oak Library Pulse & Wrapped Trigger
                    Column(
                        modifier = Modifier
                            .weight(0.95f)
                            .fillMaxHeight(),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(ContinuousSquircle(18.dp))
                                .background(
                                    Brush.linearGradient(
                                        listOf(Color(0xFFEBDAC0), Color(0xFFD6B990))
                                    )
                                )
                                .appleSpringInteractive(enabled = true) { onOpenWrappedStory() }
                                .padding(14.dp)
                        ) {
                            Column {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = "Wrapped",
                                        color = Color(0xFF282017),
                                        fontFamily = sfProFont,
                                        fontSize = 15.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Icon(
                                        imageVector = Icons.Rounded.AutoAwesome,
                                        contentDescription = null,
                                        tint = Color(0xFF4A3722),
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = stringResource(R.string.home_wrapped_sub),
                                    color = Color(0xFF5D4830),
                                    fontFamily = sfProFont,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .clip(ContinuousSquircle(18.dp))
                                .background(colors.surface)
                                .border(0.75.dp, colors.divider, ContinuousSquircle(18.dp))
                                .appleSpringInteractive(enabled = true) { onNavigateToAlbums() }
                                .padding(14.dp)
                        ) {
                            Column(
                                modifier = Modifier.fillMaxSize(),
                                verticalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "${allTracks.size}",
                                    color = colors.textPrimary,
                                    fontFamily = sfProFont,
                                    fontSize = 24.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = (-0.5).sp
                                )
                                Text(
                                    text = stringResource(R.string.home_tracks_in_archive),
                                    color = colors.textSecondary,
                                    fontFamily = sfProFont,
                                    fontSize = 11.5.sp,
                                    fontWeight = FontWeight.Medium
                                )
                            }
                        }
                    }
                }
            }
        }

        // 4. Oak-Shelved Vinyl Sleeve Gallery
        if (albums.isNotEmpty()) {
            item(key = "home_vinyl_shelf") {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.home_vinyl_shelf),
                            color = colors.textPrimary,
                            fontFamily = sfProFont,
                            fontSize = 21.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-0.4).sp
                        )
                        Text(
                            text = stringResource(R.string.home_see_all),
                            color = colors.accentText,
                            fontFamily = sfProFont,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.clickable { onNavigateToAlbums() }
                        )
                    }

                    Column {
                        LazyRow(
                            horizontalArrangement = Arrangement.spacedBy(16.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            itemsIndexed(albums, key = { idx, pair -> "shelf_${idx}_${pair.first.uri}" }) { _, (albumTrack, meta) ->
                                val (artPath, count) = meta
                                Column(
                                    modifier = Modifier
                                        .width(142.dp)
                                        .appleSpringInteractive(enabled = true) {
                                            onOpenAlbum(albumTrack.album)
                                        }
                                ) {
                                    // Sleeve with subtle LP vinyl disc emerging on top edge
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(148.dp)
                                    ) {
                                        // Black vinyl rim peeking behind top edge
                                        Box(
                                            modifier = Modifier
                                                .size(122.dp)
                                                .align(Alignment.TopCenter)
                                                .clip(CircleShape)
                                                .background(Color(0xFF141519))
                                                .border(0.75.dp, Color.White.copy(alpha = 0.16f), CircleShape)
                                        )

                                        // Front cardboard sleeve
                                        Box(
                                            modifier = Modifier
                                                .size(136.dp)
                                                .align(Alignment.BottomCenter)
                                                .shadow(
                                                    elevation = if (colors.isDark) 14.dp else 10.dp,
                                                    shape = ContinuousSquircle(12.dp),
                                                    spotColor = Color.Black.copy(alpha = 0.35f)
                                                )
                                                .clip(ContinuousSquircle(12.dp))
                                                .background(colors.surfaceElevated)
                                                .border(0.75.dp, colors.oakBorder, ContinuousSquircle(12.dp)),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            if (artPath != null) {
                                                AsyncImage(
                                                    model = artPath,
                                                    contentDescription = albumTrack.album,
                                                    contentScale = ContentScale.Crop,
                                                    modifier = Modifier.fillMaxSize()
                                                )
                                            } else {
                                                Icon(
                                                    imageVector = Icons.Rounded.Album,
                                                    contentDescription = null,
                                                    tint = colors.oakGrain,
                                                    modifier = Modifier.size(44.dp)
                                                )
                                            }
                                        }
                                    }

                                    Spacer(modifier = Modifier.height(8.dp))

                                    Text(
                                        text = albumTrack.album,
                                        color = colors.textPrimary,
                                        fontFamily = sfProFont,
                                        fontSize = 13.5.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${albumTrack.artist.ifBlank { stringResource(R.string.common_various) }} · $count",
                                        color = colors.textSecondary,
                                        fontFamily = sfProFont,
                                        fontSize = 11.5.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(8.dp))

                        // Delicate Scandinavian oak shelf plank accent line
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(3.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(
                                    Brush.horizontalGradient(
                                        listOf(
                                            colors.oakMid.copy(alpha = 0.65f),
                                            colors.oakGrain.copy(alpha = 0.30f),
                                            Color.Transparent
                                        )
                                    )
                                )
                        )
                    }
                }
            }
        }

        // 5. Artist Portrait Medallions
        if (artists.isNotEmpty()) {
            item(key = "home_artists") {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.nav_artists),
                            color = colors.textPrimary,
                            fontFamily = sfProFont,
                            fontSize = 21.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-0.4).sp
                        )
                        Text(
                            text = stringResource(R.string.home_explore),
                            color = colors.accentText,
                            fontFamily = sfProFont,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.clickable { onNavigateToArtists() }
                        )
                    }

                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        itemsIndexed(artists, key = { idx, t -> "home_art_${idx}_${t.uri}" }) { _, artistTrack ->
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier
                                    .width(84.dp)
                                    .appleSpringInteractive(enabled = true) { onOpenArtist(artistTrack.artist) }
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(76.dp)
                                        .shadow(
                                            elevation = if (colors.isDark) 10.dp else 6.dp,
                                            shape = CircleShape,
                                            spotColor = Color.Black.copy(alpha = 0.28f)
                                        )
                                        .clip(CircleShape)
                                        .background(colors.surfaceElevated)
                                        .border(1.2.dp, colors.oakBorder, CircleShape),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (artistTrack.albumArtPath != null) {
                                        AsyncImage(
                                            model = artistTrack.albumArtPath,
                                            contentDescription = artistTrack.artist,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    } else {
                                        Text(
                                            text = artistTrack.artist.firstOrNull()?.uppercase() ?: "?",
                                            color = colors.textPrimary,
                                            fontFamily = sfProFont,
                                            fontSize = 24.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }

                                Spacer(modifier = Modifier.height(6.dp))

                                Text(
                                    text = artistTrack.artist,
                                    color = colors.textPrimary,
                                    fontFamily = sfProFont,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }

        // 6. Clean Apple-style Hairline Listening Ledger (NO repeating boxes!)
        if (recentTracks.isNotEmpty()) {
            item(key = "home_recent_header") {
                Text(
                    text = stringResource(R.string.home_recent_collection),
                    color = colors.textPrimary,
                    fontFamily = sfProFont,
                    fontSize = 21.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.4).sp
                )
            }

            itemsIndexed(recentTracks, key = { idx, t -> "rec_${idx}_${t.uri}" }) { _, track ->
                val isCurrent = currentTrack?.uri == track.uri
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(ContinuousSquircle(12.dp))
                            .background(
                                if (isCurrent) colors.accent.copy(alpha = 0.12f) else Color.Transparent
                            )
                            .appleSpringInteractive(enabled = true) { onTrackSelect(track) }
                            .padding(horizontal = 4.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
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
                                Icon(
                                    imageVector = Icons.Rounded.MusicNote,
                                    contentDescription = null,
                                    tint = colors.oakGrain,
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }

                        Spacer(modifier = Modifier.width(12.dp))

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = track.title,
                                color = if (isCurrent) colors.accentText else colors.textPrimary,
                                fontFamily = sfProFont,
                                fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.SemiBold,
                                fontSize = 14.5.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Spacer(modifier = Modifier.height(2.dp))
                            val subtitleAlbum = if (track.album.isNotBlank() && track.album != "Álbum local") " · ${track.album}" else ""
                            Text(
                                text = "${track.artist.ifBlank { stringResource(R.string.common_unknown_artist) }}$subtitleAlbum",
                                color = colors.textSecondary,
                                fontFamily = sfProFont,
                                fontSize = 12.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        if (isCurrent) {
                            IzemMiniWaveVisualizer(
                                isPlaying = isPlaying,
                                accentColor = colors.accentText,
                                modifier = Modifier.padding(end = 6.dp)
                            )
                        } else if (track.format.isNotBlank()) {
                            Text(
                                text = track.format.uppercase(),
                                color = colors.textMuted,
                                fontFamily = FontFamily.Monospace,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Medium,
                                modifier = Modifier.padding(end = 6.dp)
                            )
                        }
                    }

                    HorizontalDivider(
                        color = colors.divider,
                        modifier = Modifier.padding(start = 64.dp)
                    )
                }
            }
        } else {
            item(key = "home_empty_library") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(ContinuousSquircle(22.dp))
                        .background(colors.surface)
                        .border(0.75.dp, colors.divider, ContinuousSquircle(22.dp))
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = stringResource(R.string.home_empty_title),
                        color = colors.textPrimary,
                        fontFamily = sfProFont,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = stringResource(R.string.home_empty_sub),
                        color = colors.textSecondary,
                        fontFamily = sfProFont,
                        fontSize = 13.sp,
                        lineHeight = 18.sp
                    )
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(ContinuousSquircle(14.dp))
                                .background(colors.accentText)
                                .clickable { onLoadDemoTracks() }
                                .padding(vertical = 12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = stringResource(R.string.home_load_sample),
                                color = colors.surface,
                                fontFamily = sfProFont,
                                fontSize = 13.5.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(ContinuousSquircle(14.dp))
                                .background(colors.surfaceElevated)
                                .border(0.75.dp, colors.divider, ContinuousSquircle(14.dp))
                                .clickable { onOpenFolderPicker() }
                                .padding(vertical = 11.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = stringResource(R.string.home_choose_folder),
                                color = colors.textPrimary,
                                fontFamily = sfProFont,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeUtilityIcon(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    onClick: () -> Unit
) {
    val colors = IzemTheme.colors
    Box(
        modifier = Modifier
            .size(34.dp)
            .clip(CircleShape)
            .background(colors.surface)
            .border(0.75.dp, colors.divider, CircleShape)
            .appleSpringInteractive(enabled = true) { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = colors.textPrimary,
            modifier = Modifier.size(17.dp)
        )
    }
}

/**
 * Open Light Oak Turntable Console Showcase rendered directly on Home ("Escuchar").
 * Shows an independent tilted LP cardboard jacket on the left + sunken spinning platter & tonearm on the right.
 */
@Composable
fun EditorialTurntableHero(
    track: TrackEntity?,
    hasActivePlayback: Boolean = track != null,
    isPlaying: Boolean,
    activeAccent: Color,
    sfProFont: FontFamily,
    onOpenPlayer: () -> Unit,
    onTogglePlay: () -> Unit
) {
    val spinAngle = if (hasActivePlayback && isPlaying) {
        val infiniteTransition = rememberInfiniteTransition(label = "HomeConsoleSpin")
        val deg by infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 2200, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "ConsoleVinylAngle"
        )
        deg
    } else {
        0f
    }

    val colors = IzemTheme.colors

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .shadow(
                elevation = if (colors.isDark) 24.dp else 16.dp,
                shape = ContinuousSquircle(26.dp),
                spotColor = Color.Black.copy(alpha = 0.35f)
            )
            .clip(ContinuousSquircle(26.dp))
            .border(
                width = 1.dp,
                brush = Brush.verticalGradient(
                    listOf(Color(0xFFFFF8EC).copy(alpha = 0.72f), Color(0xFF9C794D).copy(alpha = 0.32f))
                ),
                shape = ContinuousSquircle(26.dp)
            )
            .clickable { onOpenPlayer() }
    ) {
        // Scandinavian Light Oak Plinth Console Background
        Canvas(modifier = Modifier.matchParentSize()) {
            drawRect(
                brush = Brush.verticalGradient(
                    listOf(
                        Color(0xFFEBDAC0),
                        Color(0xFFD7BC94),
                        Color(0xFFC4A376)
                    )
                )
            )

            val grain = Color(0xFF967247).copy(alpha = 0.24f)
            val h = size.height
            val w = size.width
            for (i in 0..12) {
                val yBase = (h / 12f) * i
                val path = Path().apply {
                    moveTo(0f, yBase)
                    cubicTo(
                        w * 0.25f, yBase + 4f * sin(i * 1.1f).toFloat(),
                        w * 0.65f, yBase - 4f * cos(i * 0.8f).toFloat(),
                        w, yBase + 3f * sin(i * 0.6f).toFloat()
                    )
                }
                drawPath(path, color = grain, style = Stroke(width = 1.dp.toPx()))
            }

            drawRect(
                brush = Brush.verticalGradient(
                    0.0f to Color.White.copy(alpha = 0.32f),
                    0.08f to Color.Transparent,
                    0.90f to Color.Transparent,
                    1.0f to Color(0xFF3E2D1A).copy(alpha = 0.22f)
                )
            )
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                    Text(
                        text = if (hasActivePlayback && isPlaying) "Sonando en plato" else "Tocadiscos de roble",
                        color = Color(0xFF5D462B),
                        fontFamily = sfProFont,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Spacer(modifier = Modifier.height(3.dp))
                    Text(
                        text = track?.title ?: "Listo para reproducir",
                        color = Color(0xFF1A1510),
                        fontFamily = sfProFont,
                        fontSize = 17.5.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        lineHeight = 21.sp
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = track?.artist ?: stringResource(R.string.home_open_physical_player),
                        color = Color(0xFF53402A),
                        fontFamily = sfProFont,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                // Compact Duo Vignette: Mini Sleeve + Spinning Platter with Tonearm
                Box(
                    modifier = Modifier
                        .width(114.dp)
                        .height(88.dp),
                    contentAlignment = Alignment.CenterEnd
                ) {
                    // Spinning Platter + Tonearm
                    Box(
                        modifier = Modifier.size(86.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(82.dp)
                                .shadow(10.dp, CircleShape, spotColor = Color.Black.copy(alpha = 0.5f))
                                .clip(CircleShape)
                                .background(Color(0xFF0E0F13))
                                .border(1.5.dp, Color(0xFFD2D6DE), CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                val r = size.minDimension / 2f
                                val c = Offset(size.width / 2f, size.height / 2f)
                                for (i in 1..7) {
                                    drawCircle(
                                        color = Color.White.copy(alpha = if (i % 2 == 0) 0.13f else 0.05f),
                                        radius = r * (0.44f + i * 0.065f),
                                        center = c,
                                        style = Stroke(width = 0.7.dp.toPx())
                                    )
                                }
                            }

                            Box(
                                modifier = Modifier
                                    .size(32.dp)
                                    .then(if (isPlaying) Modifier.graphicsLayer { rotationZ = spinAngle } else Modifier)
                                    .clip(CircleShape)
                                    .background(activeAccent.copy(alpha = 0.85f))
                                    .border(0.8.dp, Color.White.copy(alpha = 0.45f), CircleShape),
                                contentAlignment = Alignment.Center
                            ) {
                                if (track?.albumArtPath != null) {
                                    AsyncImage(
                                        model = track.albumArtPath,
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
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

                        // Miniature brushed chrome tonearm overlay
                        Canvas(modifier = Modifier.fillMaxSize()) {
                            val pivot = Offset(size.width * 0.86f, size.height * 0.14f)
                            val deg = if (isPlaying) 28f else 6f
                            rotate(degrees = deg, pivot = pivot) {
                                drawLine(
                                    color = Color(0xFF1F2229),
                                    start = pivot,
                                    end = Offset(pivot.x, pivot.y + size.height * 0.54f),
                                    strokeWidth = 3.dp.toPx(),
                                    cap = StrokeCap.Round
                                )
                                drawLine(
                                    color = Color(0xFFE5E7EB),
                                    start = pivot,
                                    end = Offset(pivot.x, pivot.y + size.height * 0.52f),
                                    strokeWidth = 1.6.dp.toPx(),
                                    cap = StrokeCap.Round
                                )
                            }
                            drawCircle(Color(0xFF2B2E36), radius = 5.5.dp.toPx(), center = pivot)
                        }
                    }

                    // Physical Raised Sleeve Thumbnail leaning beside platter
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomStart)
                            .size(54.dp)
                            .shadow(12.dp, ContinuousSquircle(10.dp), spotColor = Color.Black.copy(alpha = 0.45f))
                            .clip(ContinuousSquircle(10.dp))
                            .background(Color(0xFF282017))
                            .border(0.75.dp, Color.White.copy(alpha = 0.48f), ContinuousSquircle(10.dp)),
                        contentAlignment = Alignment.Center
                    ) {
                        if (track?.albumArtPath != null) {
                            AsyncImage(
                                model = track.albumArtPath,
                                contentDescription = track.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            IzemLogoBadge(size = 38.dp, accentColor = Color(0xFFD6B990))
                        }
                    }
                }
            }

            // Bottom Console Transport Action Strip
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(Color(0xFF211B14))
                        .clickable { onTogglePlay() }
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = null,
                            tint = Color(0xFFF5EBD8),
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = if (isPlaying) "Pausar" else "Reproducir",
                            color = Color(0xFFF5EBD8),
                            fontFamily = sfProFont,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = stringResource(R.string.home_open_stage_25d),
                        color = Color(0xFF473623),
                        fontFamily = sfProFont,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                    Icon(
                        imageVector = Icons.Rounded.NorthEast,
                        contentDescription = null,
                        tint = Color(0xFF473623),
                        modifier = Modifier.size(15.dp)
                    )
                }
            }
        }
    }
}
