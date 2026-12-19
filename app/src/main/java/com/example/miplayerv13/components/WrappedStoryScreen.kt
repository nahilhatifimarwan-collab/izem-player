package com.example.miplayerv13.components

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Color as AndroidColor
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.miplayerv13.data.WrappedDaypartBreakdown
import com.example.miplayerv13.data.WrappedOverviewData
import com.example.miplayerv13.data.WrappedPeriod
import com.example.miplayerv13.database.TopItemStat
import com.example.miplayerv13.database.TrackEntity
import com.example.miplayerv13.ui.liquidglass.ContinuousSquircle
import com.example.miplayerv13.ui.liquidglass.LocalIzemGlassConfig
import com.example.miplayerv13.ui.liquidglass.backdrop.backdrops.layerBackdrop
import com.example.miplayerv13.ui.liquidglass.backdrop.backdrops.rememberLayerBackdrop
import com.example.miplayerv13.ui.liquidglass.izemRealBackdropGlass
import com.example.miplayerv13.ui.theme.IzemTheme
import com.example.miplayerv13.utils.IzemHaptics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.cos
import kotlin.math.sin

data class WrappedStats(
    val totalMinutes: Long,
    val topArtists: List<Pair<String, Long>>,
    val topTracks: List<Pair<String, Long>>,
    val dominantGenre: String
)

private data class WrappedSlidePalette(
    val bgTop: Color,
    val bgBottom: Color,
    val accent: Color,
    val secondary: Color
)

private fun slidePaletteForIndex(index: Int): WrappedSlidePalette = when (index) {
    0 -> WrappedSlidePalette(Color(0xFF1A1008), Color(0xFF0A0604), Color(0xFFFFB454), Color(0xFFE05D44))
    1 -> WrappedSlidePalette(Color(0xFF0E1B22), Color(0xFF070C10), Color(0xFF5CE1E6), Color(0xFFFFB454))
    2 -> WrappedSlidePalette(Color(0xFF24101C), Color(0xFF0C060A), Color(0xFFFF6B9D), Color(0xFFFFD166))
    3 -> WrappedSlidePalette(Color(0xFF121E16), Color(0xFF070C09), Color(0xFF6EF2A5), Color(0xFFE9C46A))
    4 -> WrappedSlidePalette(Color(0xFF1B152B), Color(0xFF090710), Color(0xFFB39DFF), Color(0xFFFF9F68))
    5 -> WrappedSlidePalette(Color(0xFF2A140E), Color(0xFF0E0705), Color(0xFFFF9F43), Color(0xFFFF5E7E))
    6 -> WrappedSlidePalette(Color(0xFF0E1E1D), Color(0xFF050D0D), Color(0xFF4FD1C5), Color(0xFFF6AD55))
    else -> WrappedSlidePalette(Color(0xFF1D1510), Color(0xFF0B0806), Color(0xFFDFBE91), Color(0xFFFF7B54))
}

/**
 * Experiencia completa IZEM WRAPPED 2.0 inspirada en Spotify Wrapped:
 * resumen interactivo honesto + historias cinéticas multi-paleta + tarjeta póster PNG compartible.
 */
@Composable
fun IzemWrappedExperienceScreen(
    overview: WrappedOverviewData,
    selectedPeriod: WrappedPeriod,
    wrappedEnabled: Boolean,
    allTracks: List<TrackEntity>,
    activeAccent: Color,
    sfProFont: FontFamily,
    onSelectPeriod: (WrappedPeriod) -> Unit,
    onPlayTrack: (TrackEntity) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = IzemTheme.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showStories by remember { mutableStateOf(false) }
    var isExportingPoster by remember { mutableStateOf(false) }

    BackHandler(enabled = true) {
        if (showStories) showStories = false else onClose()
    }

    val topTrackArtwork = remember(overview, allTracks) {
        val topTitle = overview.topTracks.firstOrNull()?.name
        allTracks.firstOrNull { it.title == topTitle && it.albumArtPath != null }?.albumArtPath
            ?: allTracks.firstOrNull { it.albumArtPath != null }?.albumArtPath
    }

    val dateFormatter = remember { SimpleDateFormat("dd MMM yyyy", Locale("es", "ES")) }
    val coverageLabel = remember(overview.coverageStartMs, wrappedEnabled) {
        when {
            !wrappedEnabled -> "Registro pausado en Ajustes · mostrando histórico guardado"
            overview.coverageStartMs > 0L -> "Datos locales desde ${dateFormatter.format(Date(overview.coverageStartMs))}"
            else -> "El registro inicia al escuchar al menos 30 s de una canción"
        }
    }

    if (showStories) {
        WrappedStoryScreenFromOverview(
            overview = overview,
            allTracks = allTracks,
            topArtwork = topTrackArtwork,
            activeAccent = activeAccent,
            fontFamily = sfProFont,
            onPlayTrack = onPlayTrack,
            onClose = { showStories = false }
        )
        return
    }

    val wrappedBgBackdrop = rememberLayerBackdrop {
        drawRect(colors.background)
        drawContent()
    }

    Box(modifier = modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .layerBackdrop(wrappedBgBackdrop)
        ) {
            if (topTrackArtwork != null) {
                AsyncImage(
                    model = topTrackArtwork,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(360.dp)
                        .blur(95.dp)
                        .graphicsLayer { alpha = if (colors.isDark) 0.28f else 0.14f }
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            listOf(
                                activeAccent.copy(alpha = if (colors.isDark) 0.22f else 0.10f),
                                colors.background.copy(alpha = 0.92f),
                                colors.background
                            )
                        )
                    )
            )
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
            contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 82.dp, bottom = 44.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item(key = "wrap_hdr") {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = "Izem Wrapped",
                        color = colors.textPrimary,
                        fontFamily = sfProFont,
                        fontSize = 34.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = (-1.0).sp
                    )
                    Text(
                        text = "${overview.period.subtitle} · $coverageLabel",
                        color = colors.textSecondary,
                        fontFamily = sfProFont,
                        fontSize = 12.5.sp
                    )
                }
            }

            // Banner Hero para lanzar Historias estilo Spotify Wrapped + Compartir
            item(key = "wrap_hero_launch") {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(ContinuousSquircle(26.dp))
                        .background(
                            Brush.linearGradient(
                                listOf(Color(0xFF28160C), Color(0xFF562B1A), Color(0xFFD9872E))
                            )
                        )
                        .border(1.dp, Color(0x55FFDFBA), ContinuousSquircle(26.dp))
                        .clickable { showStories = true }
                        .padding(20.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(
                            modifier = Modifier.weight(1f).padding(end = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Text(
                                text = "HISTORIA INTERACTIVA · ${overview.period.label.uppercase()}",
                                color = Color(0xFFFFE5C2),
                                fontFamily = sfProFont,
                                fontSize = 10.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 1.sp
                            )
                            Text(
                                text = "Reproduce tu Wrapped",
                                color = Color.White,
                                fontFamily = sfProFont,
                                fontSize = 22.sp,
                                fontWeight = FontWeight.Black,
                                letterSpacing = (-0.5).sp
                            )
                            Text(
                                text = if (overview.hasEnoughData) {
                                    "${overview.totalMinutes} min · ${overview.audioPersona.title} · póster compartible"
                                } else {
                                    "Escucha 30 s de música para empezar a construir tu historia"
                                },
                                color = Color.White.copy(alpha = 0.85f),
                                fontFamily = sfProFont,
                                fontSize = 12.sp
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(52.dp)
                                .clip(CircleShape)
                                .background(Color.White),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                Icons.Rounded.PlayArrow,
                                contentDescription = "Ver Historias Wrapped",
                                tint = Color(0xFF1A120C),
                                modifier = Modifier.size(28.dp)
                            )
                        }
                    }
                }
            }

            // Filtros de periodo
            item(key = "wrap_periods") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        items(WrappedPeriod.entries) { period ->
                            val selected = period == selectedPeriod
                            val pillBg by animateColorAsState(
                                targetValue = if (selected) colors.oakLight else colors.surface,
                                label = "WrapPeriodBg"
                            )
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(pillBg)
                                    .border(0.75.dp, if (selected) colors.oakBorder else colors.divider, CircleShape)
                                    .clickable { onSelectPeriod(period) }
                                    .padding(horizontal = 14.dp, vertical = 8.dp)
                            ) {
                                Text(
                                    text = period.label,
                                    color = if (selected) Color(0xFF1A1713) else colors.textSecondary,
                                    fontFamily = sfProFont,
                                    fontSize = 12.5.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                )
                            }
                        }
                    }
                    if (overview.hasEnoughData) {
                        IconButton(
                            enabled = !isExportingPoster,
                            onClick = {
                                scope.launch {
                                    isExportingPoster = true
                                    shareOrSaveWrappedPoster(
                                        context = context,
                                        overview = overview,
                                        artworkPath = topTrackArtwork,
                                        saveOnly = false
                                    )
                                    isExportingPoster = false
                                }
                            },
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(colors.surface)
                                .border(0.75.dp, colors.divider, CircleShape)
                        ) {
                            Icon(Icons.Rounded.Share, "Compartir póster Wrapped", tint = colors.textPrimary, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }

            // Grid principal de métricas reales
            item(key = "wrap_headline_grid") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        WrappedMetricCard(
                            label = "Tiempo real",
                            value = "${overview.totalMinutes} min",
                            detail = "${overview.equivalentVinylSides} caras de LP aprox.",
                            accent = colors.accentText,
                            sfProFont = sfProFont,
                            modifier = Modifier.weight(1f)
                        )
                        WrappedMetricCard(
                            label = "Racha máxima",
                            value = "${overview.longestStreakDays} días",
                            detail = "${overview.activeDaysCount} días con música",
                            accent = colors.oakMid,
                            sfProFont = sfProFont,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        WrappedMetricCard(
                            label = "Escuchas válidas",
                            value = "${overview.validPlays}",
                            detail = "${overview.uniqueTracksCount} temas · ${overview.uniqueArtistsCount} artistas",
                            accent = colors.accentText,
                            sfProFont = sfProFont,
                            modifier = Modifier.weight(1f)
                        )
                        WrappedMetricCard(
                            label = "Fidelidad Hi-Fi",
                            value = if (overview.dominantFormat.isNotBlank()) "${overview.losslessSharePercent}%" else "—",
                            detail = if (overview.dominantFormat.isNotBlank()) "Lossless · Top ${overview.dominantFormat}" else "Sin datos de formato",
                            accent = colors.oakMid,
                            sfProFont = sfProFont,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }

            if (!overview.hasEnoughData) {
                item(key = "wrap_empty") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(ContinuousSquircle(22.dp))
                            .background(colors.surface)
                            .border(0.75.dp, colors.divider, ContinuousSquircle(22.dp))
                            .padding(22.dp)
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(
                                text = "Todavía sin suficientes datos en «${overview.period.label}»",
                                color = colors.textPrimary,
                                fontFamily = sfProFont,
                                fontWeight = FontWeight.Bold,
                                fontSize = 16.sp
                            )
                            Text(
                                text = "Izem solo cuenta reproducciones reales: al pausar o saltar rápido no infla minutos ni inventa métricas pasadas.",
                                color = colors.textSecondary,
                                fontFamily = sfProFont,
                                fontSize = 13.sp,
                                lineHeight = 19.sp
                            )
                        }
                    }
                }
            } else {
                // Tarjeta de Personalidad Sonora
                item(key = "wrap_persona_card") {
                    val p = overview.audioPersona
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(ContinuousSquircle(24.dp))
                            .background(
                                Brush.linearGradient(
                                    listOf(
                                        activeAccent.copy(alpha = if (colors.isDark) 0.24f else 0.14f),
                                        colors.surface
                                    )
                                )
                            )
                            .border(0.9.dp, activeAccent.copy(alpha = 0.42f), ContinuousSquircle(24.dp))
                            .padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(Icons.Rounded.AutoAwesome, null, tint = colors.accentText, modifier = Modifier.size(18.dp))
                            Text(
                                text = "TU PERSONALIDAD SONORA",
                                color = colors.accentText,
                                fontFamily = sfProFont,
                                fontSize = 10.5.sp,
                                fontWeight = FontWeight.Bold,
                                letterSpacing = 1.sp
                            )
                        }
                        Text(
                            text = p.title,
                            color = colors.textPrimary,
                            fontFamily = sfProFont,
                            fontSize = 23.sp,
                            fontWeight = FontWeight.Black
                        )
                        Text(
                            text = p.tagline,
                            color = colors.textSecondary,
                            fontFamily = sfProFont,
                            fontSize = 13.sp,
                            lineHeight = 18.sp
                        )
                        WrappedDaypartBarRow(
                            daypart = overview.daypartBreakdown,
                            accent = colors.accentText,
                            sfProFont = sfProFont
                        )
                    }
                }

                // Ritmo diario real
                if (overview.dailyStats.isNotEmpty()) {
                    item(key = "wrap_daily_bars") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(ContinuousSquircle(22.dp))
                                .background(colors.surface)
                                .border(0.75.dp, colors.divider, ContinuousSquircle(22.dp))
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(Icons.Rounded.BarChart, null, tint = colors.accentText, modifier = Modifier.size(18.dp))
                                    Text(
                                        text = "Ritmo diario real",
                                        color = colors.textPrimary,
                                        fontFamily = sfProFont,
                                        fontWeight = FontWeight.SemiBold,
                                        fontSize = 14.sp
                                    )
                                }
                                Text(
                                    text = "Pico: ${overview.peakDayMinutes} min",
                                    color = colors.textSecondary,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 11.5.sp,
                                    style = TextStyle(fontFeatureSettings = "tnum")
                                )
                            }
                            val slice = overview.dailyStats.takeLast(14)
                            val maxDayMs = slice.maxOfOrNull { it.listenedMs }?.coerceAtLeast(1L) ?: 1L
                            Canvas(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(68.dp)
                            ) {
                                val count = slice.size.coerceAtLeast(1)
                                val gap = 6.dp.toPx()
                                val barW = ((size.width - gap * (count - 1)) / count).coerceAtLeast(4.dp.toPx())
                                slice.forEachIndexed { idx, stat ->
                                    val frac = (stat.listenedMs.toFloat() / maxDayMs).coerceIn(0.08f, 1f)
                                    val bh = size.height * frac
                                    val x = idx * (barW + gap)
                                    drawRoundRect(
                                        color = if (stat.dayEpoch == overview.peakDayEpoch) activeAccent else colors.oakMid.copy(alpha = 0.72f),
                                        topLeft = Offset(x, size.height - bh),
                                        size = Size(barW, bh),
                                        cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
                                    )
                                }
                            }
                        }
                    }
                }

                // Top Canciones
                if (overview.topTracks.isNotEmpty()) {
                    item(key = "wrap_tracks_hdr") {
                        Text(
                            text = "Canciones más escuchadas",
                            color = colors.textPrimary,
                            fontFamily = sfProFont,
                            fontSize = 19.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    itemsIndexed(overview.topTracks, key = { i, item -> "wt_${i}_${item.name}" }) { idx, stat ->
                        val matchTrack = remember(stat.name, allTracks) {
                            allTracks.firstOrNull { it.title == stat.name }
                        }
                        WrappedRankedRow(
                            rank = idx + 1,
                            title = stat.name,
                            subtitle = matchTrack?.artist ?: "${stat.count} reproducciones",
                            statBadge = "${(stat.totalTimeMs / 60_000L)}m · ${stat.count}×",
                            artPath = matchTrack?.albumArtPath,
                            sfProFont = sfProFont,
                            onClick = { if (matchTrack != null) onPlayTrack(matchTrack) }
                        )
                    }
                }

                // Top Artistas
                if (overview.topArtists.isNotEmpty()) {
                    item(key = "wrap_artists_hdr") {
                        Text(
                            text = "Artistas principales",
                            color = colors.textPrimary,
                            fontFamily = sfProFont,
                            fontSize = 19.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(top = 6.dp)
                        )
                    }
                    itemsIndexed(overview.topArtists, key = { i, item -> "wa_${i}_${item.name}" }) { idx, stat ->
                        val art = remember(stat.name, allTracks) {
                            allTracks.firstOrNull { it.artist == stat.name && it.albumArtPath != null }?.albumArtPath
                        }
                        WrappedRankedRow(
                            rank = idx + 1,
                            title = stat.name,
                            subtitle = "${stat.count} reproducciones válidas",
                            statBadge = "${(stat.totalTimeMs / 60_000L)} min",
                            artPath = art,
                            sfProFont = sfProFont,
                            isCircularArt = true,
                            onClick = {}
                        )
                    }
                }

                // Top Álbumes
                if (overview.topAlbums.isNotEmpty()) {
                    item(key = "wrap_albums_hdr") {
                        Text(
                            text = "Álbumes destacados",
                            color = colors.textPrimary,
                            fontFamily = sfProFont,
                            fontSize = 19.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(top = 6.dp)
                        )
                    }
                    itemsIndexed(overview.topAlbums, key = { i, item -> "walb_${i}_${item.name}" }) { idx, stat ->
                        val art = remember(stat.name, allTracks) {
                            allTracks.firstOrNull { it.album == stat.name && it.albumArtPath != null }?.albumArtPath
                        }
                        WrappedRankedRow(
                            rank = idx + 1,
                            title = stat.name,
                            subtitle = "${stat.count} escuchas válidas",
                            statBadge = "${(stat.totalTimeMs / 60_000L)} min",
                            artPath = art,
                            sfProFont = sfProFont,
                            onClick = {}
                        )
                    }
                }

                // Géneros verificados
                if (overview.topGenres.isNotEmpty()) {
                    item(key = "wrap_genres") {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(ContinuousSquircle(24.dp))
                                .background(colors.surface)
                                .border(0.75.dp, colors.divider, ContinuousSquircle(24.dp))
                                .padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = "Géneros etiquetados",
                                color = colors.textPrimary,
                                fontFamily = sfProFont,
                                fontWeight = FontWeight.Bold,
                                fontSize = 16.sp
                            )
                            overview.topGenres.forEach { g ->
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Text(g.name, color = colors.textPrimary, fontFamily = sfProFont, fontSize = 14.sp)
                                    Text(
                                        "${g.totalTimeMs / 60_000L} min",
                                        color = colors.accentText,
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 13.sp,
                                        style = TextStyle(fontFeatureSettings = "tnum")
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Top Floating Liquid Glass Chrome
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp)
                .align(Alignment.TopCenter),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                modifier = Modifier
                    .izemRealBackdropGlass(
                        backdrop = wrappedBgBackdrop,
                        shape = ContinuousSquircle(24.dp),
                        tintColor = colors.oakMid,
                        isLightTheme = !colors.isDark,
                        surfaceAlpha = if (colors.isDark) 0.48f else 0.68f,
                        blurDp = 12.dp,
                        refractionHeightDp = 18.dp,
                        refractionAmountDp = 24.dp
                    )
                    .padding(horizontal = 18.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                IzemLogoBadge(size = 24.dp, accentColor = activeAccent)
                Text(
                    text = "RECAP LOCAL",
                    color = colors.textPrimary,
                    fontFamily = sfProFont,
                    fontWeight = FontWeight.Bold,
                    fontSize = 12.sp,
                    letterSpacing = 0.8.sp
                )
            }

            Box(
                modifier = Modifier
                    .size(42.dp)
                    .izemRealBackdropGlass(
                        backdrop = wrappedBgBackdrop,
                        shape = CircleShape,
                        tintColor = colors.oakMid,
                        isLightTheme = !colors.isDark,
                        surfaceAlpha = if (colors.isDark) 0.48f else 0.68f,
                        blurDp = 12.dp,
                        refractionHeightDp = 18.dp,
                        refractionAmountDp = 24.dp
                    )
                    .clickable { onClose() },
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.Close, "Cerrar Wrapped", tint = colors.textPrimary, modifier = Modifier.size(19.dp))
            }
        }
    }
}

@Composable
private fun WrappedDaypartBarRow(
    daypart: WrappedDaypartBreakdown,
    accent: Color,
    sfProFont: FontFamily
) {
    val colors = IzemTheme.colors
    val total = daypart.totalMinutes.coerceAtLeast(1L).toFloat()
    val items = listOf(
        "Mañana" to daypart.morningMinutes,
        "Tarde" to daypart.afternoonMinutes,
        "Noche" to daypart.eveningMinutes,
        "Madrugada" to daypart.nightMinutes
    )
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = "Franja favorita: ${daypart.dominantPhaseLabel}",
            color = colors.textPrimary,
            fontFamily = sfProFont,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold
        )
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(CircleShape)
                .background(colors.divider.copy(alpha = 0.35f)),
            horizontalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            val palette = listOf(Color(0xFFFFD166), Color(0xFFFF9F68), accent, Color(0xFF7B61FF))
            items.forEachIndexed { idx, (_, mins) ->
                val w = (mins / total).coerceAtLeast(0.02f)
                Box(
                    modifier = Modifier
                        .weight(w)
                        .fillMaxHeight()
                        .background(if (mins > 0L) palette[idx] else Color.Transparent)
                )
            }
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            items.forEach { (label, mins) ->
                Text(
                    text = "$label ${mins}m",
                    color = colors.textSecondary,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 9.5.sp,
                    style = TextStyle(fontFeatureSettings = "tnum")
                )
            }
        }
    }
}

@Composable
private fun WrappedMetricCard(
    label: String,
    value: String,
    detail: String,
    accent: Color,
    sfProFont: FontFamily,
    modifier: Modifier = Modifier
) {
    val colors = IzemTheme.colors
    Column(
        modifier = modifier
            .height(114.dp)
            .clip(ContinuousSquircle(24.dp))
            .background(colors.surface)
            .border(0.75.dp, colors.divider, ContinuousSquircle(24.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            text = label,
            color = colors.textSecondary,
            fontFamily = sfProFont,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Column {
            Text(
                text = value,
                color = accent,
                fontFamily = sfProFont,
                fontSize = 23.sp,
                fontWeight = FontWeight.Black,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                style = TextStyle(fontFeatureSettings = "tnum")
            )
            Text(
                text = detail,
                color = colors.textMuted,
                fontFamily = sfProFont,
                fontSize = 10.5.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun WrappedRankedRow(
    rank: Int,
    title: String,
    subtitle: String,
    statBadge: String,
    artPath: String?,
    sfProFont: FontFamily,
    isCircularArt: Boolean = false,
    onClick: () -> Unit
) {
    val colors = IzemTheme.colors
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(ContinuousSquircle(14.dp))
                .clickable(onClick = onClick)
                .padding(vertical = 8.dp, horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = rank.toString().padStart(2, '0'),
                color = colors.oakMid,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                fontSize = 13.sp,
                style = TextStyle(fontFeatureSettings = "tnum"),
                modifier = Modifier.width(28.dp)
            )
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .clip(if (isCircularArt) CircleShape else ContinuousSquircle(10.dp))
                    .background(colors.surfaceElevated),
                contentAlignment = Alignment.Center
            ) {
                if (artPath != null) {
                    AsyncImage(model = artPath, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                } else {
                    Icon(Icons.Rounded.MusicNote, null, tint = colors.oakGrain, modifier = Modifier.size(20.dp))
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                Text(
                    text = title,
                    color = colors.textPrimary,
                    fontFamily = sfProFont,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    color = colors.textSecondary,
                    fontFamily = sfProFont,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = statBadge,
                color = colors.accentText,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.SemiBold,
                fontSize = 11.5.sp,
                style = TextStyle(fontFeatureSettings = "tnum")
            )
        }
        HorizontalDivider(color = colors.divider.copy(alpha = 0.55f), modifier = Modifier.padding(start = 74.dp))
    }
}

// =========================================================================================
// HISTORIAS CINÉTICAS ESTILO SPOTIFY WRAPPED (7-8 DIAPOSITIVAS + PÓSTER COMPARTIBLE)
// =========================================================================================

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun WrappedStoryScreenFromOverview(
    overview: WrappedOverviewData,
    allTracks: List<TrackEntity>,
    topArtwork: String?,
    activeAccent: Color,
    fontFamily: FontFamily,
    onPlayTrack: ((TrackEntity) -> Unit)? = null,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val hasVerifiedGenre = overview.topGenres.isNotEmpty()
    val slideTypes = remember(hasVerifiedGenre) {
        buildList {
            add("INTRO")
            add("MINUTES_CLOCK")
            add("TOP_ARTIST")
            add("TOP_TRACK")
            add("ALBUM_HIFI")
            add("PERSONA")
            if (hasVerifiedGenre) add("GENRES")
            add("POSTER")
        }
    }
    val pagesCount = slideTypes.size

    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val glassConfig = LocalIzemGlassConfig.current

    BackHandler(enabled = true) { onClose() }
    val pagerState = rememberPagerState(pageCount = { pagesCount })
    val pageProgress = remember { Animatable(0f) }
    var isPaused by remember { mutableStateOf(false) }
    val isPosterSlide = slideTypes.getOrNull(pagerState.currentPage) == "POSTER"

    // No autocerrar cuando el usuario está en la tarjeta póster final para compartir/guardar con calma
    LaunchedEffect(pagerState.currentPage, isPaused, isPosterSlide, glassConfig.reduceMotion) {
        if (!isPaused && !isPosterSlide) {
            pageProgress.snapTo(0f)
            pageProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = if (glassConfig.reduceMotion) 9000 else 6500, easing = LinearEasing)
            )
            if (pagerState.currentPage < pagesCount - 1) {
                IzemHaptics.tick(context)
                pagerState.animateScrollToPage(pagerState.currentPage + 1)
            }
        } else if (isPosterSlide) {
            pageProgress.snapTo(1f)
        }
    }

    val currentPalette = slidePaletteForIndex(pagerState.currentPage)
    val bgTop by animateColorAsState(currentPalette.bgTop, tween(520), label = "WrapTop")
    val bgBottom by animateColorAsState(currentPalette.bgBottom, tween(520), label = "WrapBottom")
    val slideAccent by animateColorAsState(currentPalette.accent, tween(520), label = "WrapAccent")
    val slideSecondary by animateColorAsState(currentPalette.secondary, tween(520), label = "WrapSec")

    val bgClockSec = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(glassConfig.reduceMotion) {
        if (glassConfig.reduceMotion) return@LaunchedEffect
        var lastNs = withFrameNanos { it }
        while (true) {
            withFrameNanos { nowNs ->
                val dt = ((nowNs - lastNs) / 1_000_000_000f).coerceIn(0f, 0.05f)
                lastNs = nowNs
                bgClockSec.floatValue = (bgClockSec.floatValue + dt) % 3600f
            }
        }
    }

    val storyBgBackdrop = rememberLayerBackdrop {
        drawRect(bgBottom)
        drawContent()
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(pagerState.currentPage, isPosterSlide) {
                detectTapGestures(
                    onPress = {
                        if (!isPosterSlide) {
                            isPaused = true
                            tryAwaitRelease()
                            isPaused = false
                        }
                    },
                    onTap = { offset ->
                        if (isPosterSlide) return@detectTapGestures
                        val w = size.width
                        if (offset.x < w * 0.30f) {
                            if (pagerState.currentPage > 0) {
                                scope.launch {
                                    IzemHaptics.tick(context)
                                    pagerState.animateScrollToPage(pagerState.currentPage - 1)
                                }
                            }
                        } else if (offset.x > w * 0.70f) {
                            if (pagerState.currentPage < pagesCount - 1) {
                                scope.launch {
                                    IzemHaptics.tick(context)
                                    pagerState.animateScrollToPage(pagerState.currentPage + 1)
                                }
                            }
                        }
                    }
                )
            }
    ) {
        // Fondo cinético animado por paleta
        Box(
            modifier = Modifier
                .fillMaxSize()
                .layerBackdrop(storyBgBackdrop)
        ) {
            if (topArtwork != null) {
                AsyncImage(
                    model = topArtwork,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .blur(95.dp)
                        .graphicsLayer { alpha = 0.24f }
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Brush.verticalGradient(listOf(bgTop.copy(alpha = 0.88f), bgBottom)))
            )
            // Anillos orbitales geométricos tipo Spotify Wrapped
            Canvas(modifier = Modifier.fillMaxSize()) {
                val t = bgClockSec.floatValue
                val cx = size.width * (0.5f + 0.14f * sin(t * 0.32f))
                val cy = size.height * (0.42f + 0.08f * cos(t * 0.26f))
                val baseR = size.minDimension * 0.42f
                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(slideAccent.copy(alpha = 0.30f), Color.Transparent),
                        center = Offset(cx, cy),
                        radius = baseR * 1.4f
                    ),
                    center = Offset(cx, cy),
                    radius = baseR * 1.4f
                )
                for (i in 1..4) {
                    val rr = baseR * (0.55f + i * 0.26f)
                    drawCircle(
                        color = (if (i % 2 == 0) slideSecondary else slideAccent).copy(alpha = 0.14f - i * 0.02f),
                        radius = rr,
                        center = Offset(size.width * 0.5f, size.height * 0.48f),
                        style = Stroke(width = (1.8f + (i % 2) * 1.2f).dp.toPx())
                    )
                }
            }
        }

        // Contenido por diapositiva
        HorizontalPager(state = pagerState, modifier = Modifier.fillMaxSize()) { page ->
            val type = slideTypes[page]
            val pPal = slidePaletteForIndex(page)
            val isActivePage = pagerState.currentPage == page
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(start = 20.dp, end = 20.dp, top = 78.dp, bottom = 28.dp),
                contentAlignment = Alignment.Center
            ) {
                when (type) {
                    "INTRO" -> StoryIntroPosterBand(overview, pPal, fontFamily)
                    "MINUTES_CLOCK" -> StoryMinutesAndClockBand(overview, pPal, isActivePage, fontFamily)
                    "TOP_ARTIST" -> StoryTopArtistsBand(overview, allTracks, pPal, isActivePage, fontFamily)
                    "TOP_TRACK" -> StoryTopTracksBand(overview.topTracks, allTracks, pPal, fontFamily, onPlayTrack)
                    "ALBUM_HIFI" -> StoryAlbumAndHiFiBand(overview, allTracks, pPal, fontFamily)
                    "PERSONA" -> StoryPersonaCollectorBand(overview, pPal, isActivePage, fontFamily)
                    "GENRES" -> StoryVerifiedGenreBand(overview.topGenres, pPal, isActivePage, fontFamily)
                    "POSTER" -> StoryShareablePosterBand(
                        overview = overview,
                        topArtwork = topArtwork,
                        accent = activeAccent,
                        fontFamily = fontFamily,
                        onDone = onClose
                    )
                }
            }
        }

        // Barras de progreso superiores y cierre
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp)
                .align(Alignment.TopCenter)
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                repeat(pagesCount) { index ->
                    val prog = when {
                        index < pagerState.currentPage -> 1f
                        index == pagerState.currentPage -> pageProgress.value
                        else -> 0f
                    }
                    LinearProgressIndicator(
                        progress = { prog },
                        modifier = Modifier
                            .weight(1f)
                            .height(3.dp)
                            .clip(RoundedCornerShape(2.dp)),
                        color = Color.White,
                        trackColor = Color.White.copy(alpha = 0.25f)
                    )
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    IzemLogoBadge(size = 26.dp, accentColor = slideAccent)
                    Text(
                        text = "IZEM WRAPPED · ${overview.period.label.uppercase()}",
                        color = Color.White,
                        fontFamily = fontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 11.5.sp,
                        letterSpacing = 1.sp
                    )
                }
                IconButton(
                    onClick = onClose,
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.16f))
                ) {
                    Icon(Icons.Rounded.Close, "Cerrar historias", tint = Color.White, modifier = Modifier.size(19.dp))
                }
            }
        }
    }
}

@Composable
private fun StoryIntroPosterBand(
    overview: WrappedOverviewData,
    palette: WrappedSlidePalette,
    fontFamily: FontFamily
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(18.dp),
        horizontalAlignment = Alignment.Start
    ) {
        Box(
            modifier = Modifier
                .clip(CircleShape)
                .background(palette.accent.copy(alpha = 0.20f))
                .border(1.dp, palette.accent.copy(alpha = 0.55f), CircleShape)
                .padding(horizontal = 12.dp, vertical = 5.dp)
        ) {
            Text(
                text = "EDICIÓN ${overview.period.label.uppercase()}",
                color = palette.accent,
                fontFamily = fontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 11.sp,
                letterSpacing = 1.2.sp
            )
        }
        Text(
            text = buildAnnotatedString {
                append("Tu historia en\n")
                withStyle(SpanStyle(color = palette.accent)) { append("sonido real.") }
            },
            color = Color.White,
            fontFamily = fontFamily,
            fontSize = 44.sp,
            lineHeight = 48.sp,
            fontWeight = FontWeight.Black,
            letterSpacing = (-1.4).sp
        )
        Text(
            text = "${overview.uniqueTracksCount} canciones · ${overview.uniqueArtistsCount} artistas · ${overview.activeDaysCount} días con música registrada localmente.",
            color = Color.White.copy(alpha = 0.80f),
            fontFamily = fontFamily,
            fontSize = 16.sp,
            lineHeight = 22.sp
        )
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = "Toca a la derecha para avanzar →  ·  Mantén pulsado para pausar",
            color = Color.White.copy(alpha = 0.56f),
            fontFamily = fontFamily,
            fontSize = 12.sp
        )
    }
}

@Composable
private fun StoryMinutesAndClockBand(
    overview: WrappedOverviewData,
    palette: WrappedSlidePalette,
    isActive: Boolean,
    fontFamily: FontFamily
) {
    val animatedMinutes by animateIntAsState(
        targetValue = if (isActive) overview.totalMinutes.toInt() else 0,
        animationSpec = tween(durationMillis = 1000, easing = FastOutSlowInEasing),
        label = "WrappedMinsCounter"
    )
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        Text(
            text = "GIRASTE EL VINILO DURANTE",
            color = palette.accent,
            fontFamily = fontFamily,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.2.sp
        )
        Text(
            text = "$animatedMinutes",
            color = Color.White,
            fontFamily = fontFamily,
            fontSize = 76.sp,
            fontWeight = FontWeight.Black,
            letterSpacing = (-3).sp,
            style = TextStyle(fontFeatureSettings = "tnum")
        )
        Text(
            text = "minutos reales de escucha (${overview.equivalentVinylSides} caras de LP)",
            color = Color.White.copy(alpha = 0.85f),
            fontFamily = fontFamily,
            fontSize = 17.sp,
            fontWeight = FontWeight.Medium
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            StoryMiniStatPill("Racha récord", "${overview.longestStreakDays} días", palette.accent, fontFamily, Modifier.weight(1f))
            StoryMiniStatPill("Mejor día", "${overview.peakDayMinutes} min", palette.secondary, fontFamily, Modifier.weight(1f))
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(ContinuousSquircle(20.dp))
                .background(Color.White.copy(alpha = 0.08f))
                .border(0.75.dp, Color.White.copy(alpha = 0.14f), ContinuousSquircle(20.dp))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text(
                text = "Tu reloj musical · Franja líder: ${overview.daypartBreakdown.dominantPhaseLabel}",
                color = Color.White,
                fontFamily = fontFamily,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.SemiBold
            )
            val d = overview.daypartBreakdown
            val maxM = maxOf(d.morningMinutes, d.afternoonMinutes, d.eveningMinutes, d.nightMinutes, 1L).toFloat()
            listOf(
                "Mañana" to d.morningMinutes,
                "Tarde" to d.afternoonMinutes,
                "Noche" to d.eveningMinutes,
                "Madrugada" to d.nightMinutes
            ).forEach { (lbl, mins) ->
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(lbl, color = Color.White.copy(alpha = 0.78f), fontFamily = fontFamily, fontSize = 11.5.sp, modifier = Modifier.width(74.dp))
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(8.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.12f))
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth((mins / maxM).coerceIn(if (mins > 0L) 0.06f else 0f, 1f))
                                .fillMaxHeight()
                                .clip(CircleShape)
                                .background(if (lbl == d.dominantPhaseLabel) palette.accent else palette.secondary.copy(alpha = 0.72f))
                        )
                    }
                    Text(
                        "${mins}m",
                        color = Color.White,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 11.sp,
                        style = TextStyle(fontFeatureSettings = "tnum"),
                        modifier = Modifier.width(38.dp),
                        textAlign = TextAlign.End
                    )
                }
            }
        }
    }
}

@Composable
private fun StoryMiniStatPill(
    label: String,
    value: String,
    accent: Color,
    fontFamily: FontFamily,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clip(ContinuousSquircle(16.dp))
            .background(Color.White.copy(alpha = 0.09f))
            .border(0.75.dp, accent.copy(alpha = 0.42f), ContinuousSquircle(16.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Text(label, color = Color.White.copy(alpha = 0.70f), fontFamily = fontFamily, fontSize = 11.sp)
        Text(
            value,
            color = accent,
            fontFamily = fontFamily,
            fontSize = 21.sp,
            fontWeight = FontWeight.Black,
            style = TextStyle(fontFeatureSettings = "tnum")
        )
    }
}

@Composable
private fun StoryTopArtistsBand(
    overview: WrappedOverviewData,
    allTracks: List<TrackEntity>,
    palette: WrappedSlidePalette,
    isActive: Boolean,
    fontFamily: FontFamily
) {
    val lead = overview.topArtists.firstOrNull()
    val leadArt = remember(lead, allTracks) {
        allTracks.firstOrNull { it.artist == lead?.name && it.albumArtPath != null }?.albumArtPath
    }
    val pctAnimated by animateIntAsState(
        targetValue = if (isActive) overview.topArtistSharePercent else 0,
        animationSpec = tween(900, easing = FastOutSlowInEasing),
        label = "TopArtistPct"
    )
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "TU ARTISTA #1",
            color = palette.accent,
            fontFamily = fontFamily,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.2.sp
        )
        Box(
            modifier = Modifier
                .size(162.dp)
                .clip(CircleShape)
                .border(3.dp, palette.accent, CircleShape)
                .padding(5.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.10f)),
            contentAlignment = Alignment.Center
        ) {
            if (leadArt != null) {
                AsyncImage(model = leadArt, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            } else {
                Icon(Icons.Rounded.Person, null, tint = palette.accent, modifier = Modifier.size(60.dp))
            }
        }
        Text(
            text = lead?.name ?: "Por descubrir",
            color = Color.White,
            fontFamily = fontFamily,
            fontSize = 30.sp,
            fontWeight = FontWeight.Black,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        if (lead != null) {
            Text(
                text = "${overview.topArtistMinutes} min · $pctAnimated% de toda tu escucha",
                color = palette.secondary,
                fontFamily = fontFamily,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                style = TextStyle(fontFeatureSettings = "tnum")
            )
        }
        Spacer(modifier = Modifier.height(4.dp))
        Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            overview.topArtists.take(5).forEachIndexed { idx, stat ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(ContinuousSquircle(12.dp))
                        .background(Color.White.copy(alpha = if (idx == 0) 0.14f else 0.06f))
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "${idx + 1}. ${stat.name}",
                        color = Color.White,
                        fontFamily = fontFamily,
                        fontSize = 14.sp,
                        fontWeight = if (idx == 0) FontWeight.Bold else FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = "${stat.totalTimeMs / 60_000L} min",
                        color = palette.accent,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.5.sp,
                        style = TextStyle(fontFeatureSettings = "tnum")
                    )
                }
            }
        }
    }
}

@Composable
private fun StoryTopTracksBand(
    topTracks: List<TopItemStat>,
    allTracks: List<TrackEntity>,
    palette: WrappedSlidePalette,
    fontFamily: FontFamily,
    onPlayTrack: ((TrackEntity) -> Unit)?
) {
    val lead = topTracks.firstOrNull()
    val leadTrackObj = remember(lead, allTracks) {
        allTracks.firstOrNull { it.title == lead?.name }
    }
    val maxTime = topTracks.maxOfOrNull { it.totalTimeMs }?.coerceAtLeast(1L) ?: 1L

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "TU CANCIÓN EN BUCLE",
            color = palette.accent,
            fontFamily = fontFamily,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.2.sp
        )
        IzemAnimatedAlbumCover(
            artworkModel = leadTrackObj?.albumArtPath,
            contentDescription = lead?.name,
            isPlaying = true,
            isVisible = true,
            style = AnimatedCoverStyle.HOLOGRAPHIC_FOIL,
            accentColor = palette.accent,
            cornerRadius = 20.dp,
            modifier = Modifier.size(164.dp)
        )
        Text(
            text = lead?.name ?: "Aún sin tema protagonista",
            color = Color.White,
            fontFamily = fontFamily,
            fontSize = 24.sp,
            fontWeight = FontWeight.Black,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        if (lead != null && leadTrackObj != null && onPlayTrack != null) {
            Row(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(palette.accent)
                    .clickable { onPlayTrack(leadTrackObj) }
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Icon(Icons.Rounded.PlayArrow, null, tint = Color(0xFF0E1410), modifier = Modifier.size(18.dp))
                Text(
                    text = "Reproducir himno (${lead.count}×)",
                    color = Color(0xFF0E1410),
                    fontFamily = fontFamily,
                    fontSize = 12.5.sp,
                    fontWeight = FontWeight.Bold,
                    style = TextStyle(fontFeatureSettings = "tnum")
                )
            }
        }
        Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            topTracks.take(5).forEachIndexed { idx, stat ->
                val frac = (stat.totalTimeMs.toFloat() / maxTime.toFloat()).coerceIn(0.12f, 1f)
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(
                            text = "${idx + 1}. ${stat.name}",
                            color = Color.White,
                            fontFamily = fontFamily,
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = "${stat.count}× · ${stat.totalTimeMs / 60_000L}m",
                            color = palette.secondary,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 11.5.sp,
                            style = TextStyle(fontFeatureSettings = "tnum")
                        )
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.12f))
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(frac)
                                .fillMaxHeight()
                                .clip(CircleShape)
                                .background(if (idx == 0) palette.accent else palette.secondary.copy(alpha = 0.72f))
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StoryAlbumAndHiFiBand(
    overview: WrappedOverviewData,
    allTracks: List<TrackEntity>,
    palette: WrappedSlidePalette,
    fontFamily: FontFamily
) {
    val topAlbum = overview.topAlbums.firstOrNull()
    val albumArt = remember(topAlbum, allTracks) {
        allTracks.firstOrNull { it.album == topAlbum?.name && it.albumArtPath != null }?.albumArtPath
    }
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "TU ÁLBUM Y ÉPOCA",
            color = palette.accent,
            fontFamily = fontFamily,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.2.sp
        )
        Box(
            modifier = Modifier
                .size(176.dp)
                .clip(ContinuousSquircle(22.dp))
                .border(1.5.dp, palette.accent.copy(alpha = 0.55f), ContinuousSquircle(22.dp))
                .background(Color.White.copy(alpha = 0.08f)),
            contentAlignment = Alignment.Center
        ) {
            if (albumArt != null) {
                AsyncImage(model = albumArt, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            } else {
                Icon(Icons.Rounded.Album, null, tint = palette.accent, modifier = Modifier.size(64.dp))
            }
        }
        Text(
            text = topAlbum?.name ?: "Tu biblioteca local",
            color = Color.White,
            fontFamily = fontFamily,
            fontSize = 26.sp,
            fontWeight = FontWeight.Black,
            textAlign = TextAlign.Center
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (overview.dominantDecade.isNotBlank()) {
                StoryMiniStatPill("Década favorita", overview.dominantDecade, palette.accent, fontFamily, Modifier.weight(1f))
            }
            if (overview.dominantFormat.isNotBlank()) {
                StoryMiniStatPill(
                    "Lossless (${overview.dominantFormat})",
                    "${overview.losslessSharePercent}%",
                    palette.secondary,
                    fontFamily,
                    Modifier.weight(1f)
                )
            }
        }
        Text(
            text = "${overview.uniqueAlbumsCount} álbumes distintos escuchados en este periodo.",
            color = Color.White.copy(alpha = 0.78f),
            fontFamily = fontFamily,
            fontSize = 14.sp,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun StoryPersonaCollectorBand(
    overview: WrappedOverviewData,
    palette: WrappedSlidePalette,
    isActive: Boolean,
    fontFamily: FontFamily
) {
    val persona = overview.audioPersona
    val loyaltyAnim by animateIntAsState(if (isActive) (persona.loyaltyScore * 100).toInt() else 0, tween(900), label = "PLoy")
    val noctAnim by animateIntAsState(if (isActive) (persona.nocturnalScore * 100).toInt() else 0, tween(900), label = "PNoc")
    val depthAnim by animateIntAsState(if (isActive) (persona.albumDepthScore * 100).toInt() else 0, tween(900), label = "PDep")

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(ContinuousSquircle(28.dp))
            .background(Color.White.copy(alpha = 0.08f))
            .border(1.5.dp, palette.accent.copy(alpha = 0.65f), ContinuousSquircle(28.dp))
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(Icons.Rounded.AutoAwesome, null, tint = palette.accent, modifier = Modifier.size(44.dp))
        Text(
            text = "PERSONALIDAD SONORA",
            color = palette.accent,
            fontFamily = fontFamily,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.4.sp
        )
        Text(
            text = persona.title,
            color = Color.White,
            fontFamily = fontFamily,
            fontSize = 31.sp,
            fontWeight = FontWeight.Black,
            textAlign = TextAlign.Center,
            lineHeight = 35.sp
        )
        Text(
            text = persona.tagline,
            color = Color.White.copy(alpha = 0.84f),
            fontFamily = fontFamily,
            fontSize = 14.5.sp,
            textAlign = TextAlign.Center,
            lineHeight = 20.sp
        )
        Column(modifier = Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            PersonaGaugeRow("Fidelidad al #1", loyaltyAnim, palette.accent, fontFamily)
            PersonaGaugeRow("Escucha nocturna", noctAnim, palette.secondary, fontFamily)
            PersonaGaugeRow("Profundidad de álbum", depthAnim, Color.White, fontFamily)
        }
    }
}

@Composable
private fun PersonaGaugeRow(label: String, percent: Int, color: Color, fontFamily: FontFamily) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, color = Color.White.copy(alpha = 0.82f), fontFamily = fontFamily, fontSize = 12.sp)
            Text(
                "$percent%",
                color = color,
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
                style = TextStyle(fontFeatureSettings = "tnum")
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(7.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.14f))
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth((percent / 100f).coerceIn(0.03f, 1f))
                    .fillMaxHeight()
                    .clip(CircleShape)
                    .background(color)
            )
        }
    }
}

@Composable
private fun StoryVerifiedGenreBand(
    genres: List<TopItemStat>,
    palette: WrappedSlidePalette,
    isActive: Boolean,
    fontFamily: FontFamily
) {
    val maxMs = genres.maxOfOrNull { it.totalTimeMs }?.coerceAtLeast(1L) ?: 1L
    val top = genres.firstOrNull()
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Icon(Icons.Rounded.GraphicEq, null, tint = palette.accent, modifier = Modifier.size(40.dp))
        Text(
            text = "GÉNEROS ETIQUETADOS",
            color = palette.accent,
            fontFamily = fontFamily,
            fontSize = 11.5.sp,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.2.sp
        )
        Text(
            text = top?.name.orEmpty(),
            color = Color.White,
            fontFamily = fontFamily,
            fontSize = 38.sp,
            fontWeight = FontWeight.Black
        )
        genres.take(5).forEachIndexed { idx, g ->
            val targetFrac = if (isActive) (g.totalTimeMs.toFloat() / maxMs.toFloat()).coerceIn(0.10f, 1f) else 0.05f
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("${idx + 1}. ${g.name}", color = Color.White, fontFamily = fontFamily, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        "${g.totalTimeMs / 60_000L} min",
                        color = palette.secondary,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 12.sp,
                        style = TextStyle(fontFeatureSettings = "tnum")
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.14f))
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(targetFrac)
                            .fillMaxHeight()
                            .clip(CircleShape)
                            .background(if (idx == 0) palette.accent else palette.secondary.copy(alpha = 0.8f))
                    )
                }
            }
        }
    }
}

@Composable
private fun StoryShareablePosterBand(
    overview: WrappedOverviewData,
    topArtwork: String?,
    accent: Color,
    fontFamily: FontFamily,
    onDone: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Póster resumen coleccionable 9:16
        val cardShape = ContinuousSquircle(26.dp)
        Column(
            modifier = Modifier
                .fillMaxWidth(0.92f)
                .shadow(28.dp, cardShape, spotColor = Color.Black.copy(alpha = 0.65f))
                .clip(cardShape)
                .background(
                    Brush.linearGradient(
                        listOf(Color(0xFF1F130B), Color(0xFF3A1E14), accent.copy(alpha = 0.80f))
                    )
                )
                .border(1.2.dp, Color(0x66FFDFBA), cardShape)
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    IzemLogoBadge(size = 24.dp, accentColor = Color(0xFFFFDFBA))
                    Text(
                        text = "IZEM WRAPPED",
                        color = Color(0xFFFFF4E3),
                        fontFamily = fontFamily,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Black,
                        letterSpacing = 1.2.sp
                    )
                }
                Text(
                    text = overview.period.label.uppercase(),
                    color = Color(0xFFFFDFBA),
                    fontFamily = FontFamily.Monospace,
                    fontSize = 10.5.sp,
                    fontWeight = FontWeight.Bold
                )
            }

            if (topArtwork != null) {
                AsyncImage(
                    model = topArtwork,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .size(116.dp)
                        .align(Alignment.CenterHorizontally)
                        .clip(ContinuousSquircle(16.dp))
                        .border(1.dp, Color.White.copy(alpha = 0.35f), ContinuousSquircle(16.dp))
                )
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("TOP ARTISTAS", color = Color(0xFFFFDFBA), fontFamily = fontFamily, fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
                    overview.topArtists.take(5).forEachIndexed { idx, s ->
                        Text(
                            "${idx + 1}. ${s.name}",
                            color = Color.White,
                            fontFamily = fontFamily,
                            fontSize = 11.5.sp,
                            fontWeight = if (idx == 0) FontWeight.Bold else FontWeight.Normal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text("TOP CANCIONES", color = Color(0xFFFFDFBA), fontFamily = fontFamily, fontSize = 9.5.sp, fontWeight = FontWeight.Bold)
                    overview.topTracks.take(5).forEachIndexed { idx, s ->
                        Text(
                            "${idx + 1}. ${s.name}",
                            color = Color.White,
                            fontFamily = fontFamily,
                            fontSize = 11.5.sp,
                            fontWeight = if (idx == 0) FontWeight.Bold else FontWeight.Normal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            HorizontalDivider(color = Color.White.copy(alpha = 0.20f))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Bottom
            ) {
                Column {
                    Text("MINUTOS REALES", color = Color.White.copy(alpha = 0.70f), fontFamily = fontFamily, fontSize = 9.5.sp)
                    Text(
                        "${overview.totalMinutes} min",
                        color = Color.White,
                        fontFamily = fontFamily,
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Black,
                        style = TextStyle(fontFeatureSettings = "tnum")
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text("PERSONALIDAD", color = Color.White.copy(alpha = 0.70f), fontFamily = fontFamily, fontSize = 9.5.sp)
                    Text(
                        overview.audioPersona.title,
                        color = Color(0xFFFFDFBA),
                        fontFamily = fontFamily,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        // Botones de acción: Compartir & Guardar PNG
        Row(
            modifier = Modifier.fillMaxWidth(0.92f),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .clip(CircleShape)
                    .background(Color(0xFFDFBE91))
                    .clickable(enabled = !busy) {
                        scope.launch {
                            busy = true
                            shareOrSaveWrappedPoster(context, overview, topArtwork, saveOnly = false)
                            busy = false
                        }
                    }
                    .padding(vertical = 12.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Rounded.Share, null, tint = Color(0xFF1A1510), modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Compartir", color = Color(0xFF1A1510), fontFamily = fontFamily, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
            }

            Row(
                modifier = Modifier
                    .weight(1f)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.14f))
                    .border(0.75.dp, Color.White.copy(alpha = 0.30f), CircleShape)
                    .clickable(enabled = !busy) {
                        scope.launch {
                            busy = true
                            shareOrSaveWrappedPoster(context, overview, topArtwork, saveOnly = true)
                            busy = false
                        }
                    }
                    .padding(vertical = 12.dp),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Rounded.Download, null, tint = Color.White, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Guardar PNG", color = Color.White, fontFamily = fontFamily, fontWeight = FontWeight.Bold, fontSize = 13.5.sp)
            }
        }

        Text(
            text = "Volver al resumen",
            color = Color.White.copy(alpha = 0.72f),
            fontFamily = fontFamily,
            fontSize = 12.5.sp,
            modifier = Modifier
                .clip(CircleShape)
                .clickable { onDone() }
                .padding(horizontal = 14.dp, vertical = 6.dp)
        )
    }
}

// =========================================================================================
// EXPORTACIÓN NATIVA DEL PÓSTER PNG (1080×1920) A MEDIASTORE / SHARE SHEET
// =========================================================================================

private suspend fun shareOrSaveWrappedPoster(
    context: Context,
    overview: WrappedOverviewData,
    artworkPath: String?,
    saveOnly: Boolean
) {
    val resultUri = withContext(Dispatchers.IO) {
        try {
            val bmp = renderWrappedSharePosterBitmap(context, overview, artworkPath)
            val saved = savePosterBitmapToGallery(context, bmp, overview.period.label)
            if (!bmp.isRecycled) bmp.recycle()
            saved
        } catch (_: Exception) {
            null
        }
    }

    if (saveOnly) {
        Toast.makeText(
            context,
            if (resultUri != null) "Póster guardado en Pictures/Izem" else "No se pudo guardar el póster en este dispositivo",
            Toast.LENGTH_SHORT
        ).show()
        return
    }

    if (resultUri != null) {
        try {
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "image/png"
                putExtra(Intent.EXTRA_STREAM, resultUri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(shareIntent, "Compartir Izem Wrapped"))
            return
        } catch (_: Exception) {}
    }

    // Fallback seguro a texto enriquecido si MediaStore / Share de imagen no está disponible (ej. Win.apk)
    try {
        val text = buildString {
            appendLine("IZEM WRAPPED · ${overview.period.label}")
            appendLine("${overview.totalMinutes} min reales · ${overview.validPlays} escuchas válidas")
            appendLine("Personalidad: ${overview.audioPersona.title}")
            overview.topArtists.firstOrNull()?.let { appendLine("Artista #1: ${it.name}") }
            overview.topTracks.firstOrNull()?.let { appendLine("Canción #1: ${it.name}") }
        }
        val textIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        context.startActivity(Intent.createChooser(textIntent, "Compartir Izem Wrapped"))
    } catch (_: Exception) {
        Toast.makeText(context, "No hay ninguna app disponible para compartir", Toast.LENGTH_SHORT).show()
    }
}

private fun savePosterBitmapToGallery(context: Context, bmp: Bitmap, periodLabel: String): Uri? {
    val fileName = "izem_wrapped_${periodLabel.lowercase(Locale.ROOT)}_${System.currentTimeMillis()}.png"
    val resolver = context.contentResolver
    val values = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
        put(MediaStore.Images.Media.MIME_TYPE, "image/png")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Izem")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
    }
    val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return null
    resolver.openOutputStream(uri)?.use { out ->
        bmp.compress(Bitmap.CompressFormat.PNG, 95, out)
    } ?: return null
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        values.clear()
        values.put(MediaStore.Images.Media.IS_PENDING, 0)
        resolver.update(uri, values, null, null)
    }
    return uri
}

private fun renderWrappedSharePosterBitmap(
    context: Context,
    overview: WrappedOverviewData,
    artworkPath: String?
): Bitmap {
    val w = 1080
    val h = 1920
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val c = AndroidCanvas(bmp)

    // Fondo degradado editorial cálido
    val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = LinearGradient(
            0f, 0f, w.toFloat(), h.toFloat(),
            intArrayOf(AndroidColor.parseColor("#1A1008"), AndroidColor.parseColor("#3E1F13"), AndroidColor.parseColor("#D9872E")),
            floatArrayOf(0f, 0.58f, 1f),
            Shader.TileMode.CLAMP
        )
    }
    c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), bgPaint)

    // Aros decorativos
    val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f
        color = AndroidColor.argb(40, 255, 223, 186)
    }
    c.drawCircle(w * 0.5f, 540f, 340f, ringPaint)
    c.drawCircle(w * 0.5f, 540f, 440f, ringPaint)

    // Cabecera
    val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = AndroidColor.parseColor("#FFDFBA")
        textSize = 34f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        letterSpacing = 0.14f
        textAlign = Paint.Align.CENTER
    }
    c.drawText("IZEM WRAPPED · ${overview.period.label.uppercase()}", w * 0.5f, 170f, labelPaint)

    // Portada #1
    val artBmp = loadPosterArtwork(context, artworkPath)
    val coverSize = 520f
    val coverLeft = (w - coverSize) * 0.5f
    val coverTop = 270f
    if (artBmp != null) {
        val dst = RectF(coverLeft, coverTop, coverLeft + coverSize, coverTop + coverSize)
        c.drawBitmap(artBmp, null, dst, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        if (!artBmp.isRecycled) artBmp.recycle()
    } else {
        val phPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = AndroidColor.argb(90, 255, 223, 186) }
        c.drawRoundRect(coverLeft, coverTop, coverLeft + coverSize, coverTop + coverSize, 36f, 36f, phPaint)
    }

    // Columnas Top Artistas / Top Canciones
    val colHdr = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = AndroidColor.parseColor("#FFDFBA")
        textSize = 28f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    val rowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = AndroidColor.WHITE
        textSize = 31f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.NORMAL)
    }
    val startY = 930f
    c.drawText("TOP ARTISTAS", 96f, startY, colHdr)
    c.drawText("TOP CANCIONES", 564f, startY, colHdr)
    overview.topArtists.take(5).forEachIndexed { idx, s ->
        val txt = "${idx + 1}. ${s.name.take(22)}"
        c.drawText(txt, 96f, startY + 62f + idx * 54f, rowPaint)
    }
    overview.topTracks.take(5).forEachIndexed { idx, s ->
        val txt = "${idx + 1}. ${s.name.take(22)}"
        c.drawText(txt, 564f, startY + 62f + idx * 54f, rowPaint)
    }

    // Métricas inferiores
    val bigPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = AndroidColor.WHITE
        textSize = 104f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = AndroidColor.argb(215, 255, 244, 227)
        textSize = 30f
    }
    c.drawText("${overview.totalMinutes} min", 96f, 1540f, bigPaint)
    c.drawText("Minutos reales de escucha · ${overview.validPlays} reproducciones", 96f, 1595f, subPaint)
    c.drawText("Personalidad: ${overview.audioPersona.title}", 96f, 1680f, labelPaint.apply { textAlign = Paint.Align.LEFT; textSize = 38f; letterSpacing = 0f })
    if (overview.longestStreakDays > 0) {
        c.drawText("Racha récord: ${overview.longestStreakDays} días · Lossless: ${overview.losslessSharePercent}%", 96f, 1745f, subPaint)
    }
    return bmp
}

private fun loadPosterArtwork(context: Context, path: String?): Bitmap? {
    if (path.isNullOrBlank()) return null
    return try {
        when {
            path.startsWith("content://") || path.startsWith("file://") -> {
                context.contentResolver.openInputStream(Uri.parse(path))?.use { BitmapFactory.decodeStream(it) }
            }
            else -> {
                val f = File(path)
                if (f.exists()) BitmapFactory.decodeFile(f.absolutePath) else null
            }
        }
    } catch (_: Exception) {
        null
    }
}

/** Backwards-compatible wrapper if called strictly with WrappedStats. */
@Composable
fun WrappedStoryScreen(
    stats: WrappedStats,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
    fontFamily: FontFamily = FontFamily.Default
) {
    val mapped = remember(stats) {
        WrappedOverviewData(
            period = WrappedPeriod.ALL_TIME,
            totalMinutes = stats.totalMinutes,
            validPlays = stats.topTracks.sumOf { it.second }.toInt(),
            uniqueTracksCount = stats.topTracks.size,
            topTracks = stats.topTracks.map { TopItemStat(it.first, it.second.toInt(), it.second * 60_000L) },
            topArtists = stats.topArtists.map { TopItemStat(it.first, 1, it.second * 60_000L) },
            topGenres = if (stats.dominantGenre.isNotBlank()) listOf(TopItemStat(stats.dominantGenre, 1, stats.totalMinutes * 60_000L)) else emptyList()
        )
    }
    WrappedStoryScreenFromOverview(
        overview = mapped,
        allTracks = emptyList(),
        topArtwork = null,
        activeAccent = Color(0xFFD9872E),
        fontFamily = fontFamily,
        onClose = onClose,
        modifier = modifier
    )
}
