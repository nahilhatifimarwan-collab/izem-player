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
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.miplayerv13.data.IzemLyricsEngine
import com.example.miplayerv13.database.TrackEntity
import com.example.miplayerv13.ui.liquidglass.ContinuousSquircle
import com.example.miplayerv13.ui.theme.IzemTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

// =========================================================================================
// MODELOS Y FUNCIONES PURAS (100% TESTEABLES EN JVM)
// =========================================================================================

enum class ShareCardTheme(val label: String) {
    APPLE_MELT("Apple Melt"),
    WARM_VINYL("Vinilo Cálido"),
    LIQUID_GLASS("Liquid Glass"),
    IVORY_PRESS("Marfil")
}

enum class ShareCardAspect(val label: String, val widthPx: Int, val heightPx: Int) {
    STORY_9_16("Story 9:16", 1080, 1920),
    SQUARE_1_1("Cuadrado 1:1", 1080, 1080)
}

/**
 * Alterna la selección de un verso respetando un máximo [maxLines] y devolviendo los índices
 * ordenados cronológicamente (ascendente).
 */
internal fun toggleLyricLineSelection(
    selected: List<Int>,
    index: Int,
    maxLines: Int = 4
): List<Int> {
    if (index < 0) return selected
    val next = selected.toMutableList()
    if (next.contains(index)) {
        next.remove(index)
    } else {
        if (next.size >= maxLines.coerceAtLeast(1)) {
            next.removeAt(0)
        }
        next.add(index)
    }
    return next.distinct().sorted()
}

/** Extrae las frases finales limpias para la tarjeta: prioriza cita libre o los versos marcados. */
internal fun extractCleanQuoteLines(
    allLines: List<String>,
    selectedIndices: List<Int>,
    customQuote: String,
    maxLines: Int = 4
): List<String> {
    val cleanCustom = customQuote.trim()
    if (cleanCustom.isNotEmpty()) {
        return cleanCustom.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .take(maxLines)
            .toList()
    }
    return selectedIndices
        .distinct()
        .sorted()
        .mapNotNull { idx -> allLines.getOrNull(idx)?.trim()?.takeIf { it.isNotEmpty() } }
        .take(maxLines)
}

// =========================================================================================
// SCREENSHOT STUDIO — TARJETAS ESTÉTICAS DE CANCIÓN Y LETRAS (PNG 1080×1920 / 1080×1080)
// =========================================================================================

@Composable
fun IzemScreenshotStudioSheet(
    track: TrackEntity?,
    trackTitle: String,
    trackArtist: String,
    trackAlbum: String,
    trackYear: String,
    trackFormat: String,
    artworkModel: String?,
    accentColor: Color,
    userHandle: String,
    initialLyricLines: List<String> = emptyList(),
    initialActiveLineIndex: Int = -1,
    musixmatchEnabled: Boolean = true,
    sfProFont: FontFamily,
    onDismiss: () -> Unit
) {
    val colors = IzemTheme.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var selectedTheme by remember { mutableStateOf(ShareCardTheme.APPLE_MELT) }
    var selectedAspect by remember { mutableStateOf(ShareCardAspect.STORY_9_16) }
    var coverOnlyMode by remember { mutableStateOf(false) }
    var customQuote by remember { mutableStateOf("") }
    var includeSignature by remember { mutableStateOf(userHandle.isNotBlank()) }
    var busyExport by remember { mutableStateOf(false) }

    var loadedLines by remember(track?.uri, initialLyricLines) {
        mutableStateOf(initialLyricLines.filter { it.isNotBlank() })
    }
    var selectedIndices by remember(loadedLines, initialActiveLineIndex) {
        val base = when {
            loadedLines.isEmpty() -> emptyList()
            initialActiveLineIndex in loadedLines.indices -> {
                val end = (initialActiveLineIndex + 1).coerceAtMost(loadedLines.lastIndex)
                (initialActiveLineIndex..end).toList()
            }
            else -> loadedLines.indices.take(2).toList()
        }
        mutableStateOf(base)
    }

    // Si se abre desde fuera de la pantalla de letras, intenta cargarlas automáticamente
    LaunchedEffect(track?.uri) {
        if (loadedLines.isEmpty() && track != null) {
            val fetched = withContext(Dispatchers.IO) {
                runCatching {
                    IzemLyricsEngine.loadUnifiedLyrics(
                        context = context,
                        track = track,
                        durationMs = track.durationMs,
                        onlineEnabled = musixmatchEnabled
                    ).first.map { it.rawText.trim() }.filter { it.isNotEmpty() }
                }.getOrDefault(emptyList())
            }
            if (fetched.isNotEmpty()) {
                loadedLines = fetched
                selectedIndices = fetched.indices.take(2).toList()
            }
        }
    }

    val previewQuoteLines = remember(coverOnlyMode, loadedLines, selectedIndices, customQuote) {
        if (coverOnlyMode) emptyList()
        else extractCleanQuoteLines(loadedLines, selectedIndices, customQuote)
    }

    val signatureLabel = if (includeSignature && userHandle.isNotBlank()) {
        "IZEM · $userHandle"
    } else "IZEM AUDIO"

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.78f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss
            ),
        contentAlignment = Alignment.BottomCenter
    ) {
        val sheetShape = ContinuousSquircle(28.dp)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.92f)
                .navigationBarsPadding()
                .padding(horizontal = 10.dp, vertical = 10.dp)
                .shadow(28.dp, sheetShape)
                .clip(sheetShape)
                .background(colors.surface)
                .border(0.9.dp, colors.oakBorder, sheetShape)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) {}
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Cabecera
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Rounded.PhotoCamera, null, tint = colors.accentText, modifier = Modifier.size(20.dp))
                    Column {
                        Text(
                            text = "Screenshot Studio",
                            color = colors.textPrimary,
                            fontFamily = sfProFont,
                            fontWeight = FontWeight.Bold,
                            fontSize = 18.sp
                        )
                        Text(
                            text = "Crea tu tarjeta PNG de canción o versos",
                            color = colors.textSecondary,
                            fontFamily = sfProFont,
                            fontSize = 11.5.sp
                        )
                    }
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, "Cerrar", tint = colors.textPrimary)
                }
            }

            LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(bottom = 8.dp)
            ) {
                // Vista previa en vivo
                item(key = "ss_preview") {
                    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        val aspectRatio = if (selectedAspect == ShareCardAspect.SQUARE_1_1) 1f else 0.62f
                        ShareCardLivePreview(
                            theme = selectedTheme,
                            artworkModel = artworkModel,
                            title = trackTitle.ifBlank { "Izem Audio" },
                            artist = trackArtist.ifBlank { "Artista" },
                            metaLine = listOfNotNull(
                                trackAlbum.takeIf { it.isNotBlank() },
                                trackYear.takeIf { it.isNotBlank() && it != "Sin año" && it != "----" },
                                trackFormat.takeIf { it.isNotBlank() }?.uppercase()
                            ).joinToString(" · "),
                            quoteLines = previewQuoteLines,
                            signature = signatureLabel,
                            accentColor = accentColor,
                            sfProFont = sfProFont,
                            modifier = Modifier
                                .width(if (selectedAspect == ShareCardAspect.SQUARE_1_1) 256.dp else 232.dp)
                                .aspectRatio(aspectRatio)
                        )
                    }
                }

                // Selector de estilo
                item(key = "ss_themes") {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(ShareCardTheme.entries, key = { it.name }) { theme ->
                            val selected = selectedTheme == theme
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(if (selected) colors.oakLight else colors.surfaceElevated)
                                    .border(0.75.dp, if (selected) colors.oakBorder else colors.divider, CircleShape)
                                    .clickable { selectedTheme = theme }
                                    .padding(horizontal = 12.dp, vertical = 7.dp)
                            ) {
                                Text(
                                    text = theme.label,
                                    color = if (selected) Color(0xFF1A1713) else colors.textPrimary,
                                    fontFamily = sfProFont,
                                    fontSize = 12.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                )
                            }
                        }
                    }
                }

                // Formato + Modo solo portada + Firma
                item(key = "ss_opts") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        ShareCardAspect.entries.forEach { aspect ->
                            val picked = selectedAspect == aspect
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(if (picked) colors.textPrimary else colors.surfaceElevated)
                                    .clickable { selectedAspect = aspect }
                                    .padding(horizontal = 11.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = aspect.label,
                                    color = if (picked) colors.surface else colors.textSecondary,
                                    fontFamily = sfProFont,
                                    fontSize = 11.5.sp,
                                    fontWeight = if (picked) FontWeight.Bold else FontWeight.Medium
                                )
                            }
                        }
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(if (coverOnlyMode) colors.accentText.copy(alpha = 0.20f) else colors.surfaceElevated)
                                .border(0.75.dp, if (coverOnlyMode) colors.accentText else colors.divider, CircleShape)
                                .clickable { coverOnlyMode = !coverOnlyMode }
                                .padding(horizontal = 11.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = "Solo portada",
                                color = if (coverOnlyMode) colors.accentText else colors.textSecondary,
                                fontFamily = sfProFont,
                                fontSize = 11.5.sp,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        if (userHandle.isNotBlank()) {
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(if (includeSignature) colors.accentText.copy(alpha = 0.18f) else colors.surfaceElevated)
                                    .clickable { includeSignature = !includeSignature }
                                    .padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Text(
                                    text = userHandle,
                                    color = if (includeSignature) colors.accentText else colors.textMuted,
                                    fontFamily = sfProFont,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }

                // Texto libre opcional
                if (!coverOnlyMode) {
                    item(key = "ss_custom_quote") {
                        OutlinedTextField(
                            value = customQuote,
                            onValueChange = { customQuote = it.take(180) },
                            placeholder = { Text("O escribe una cita / recuerdo propio (opcional)...", fontSize = 12.sp) },
                            maxLines = 3,
                            shape = ContinuousSquircle(14.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = colors.textPrimary,
                                unfocusedTextColor = colors.textPrimary,
                                focusedBorderColor = colors.accentText,
                                unfocusedBorderColor = colors.divider
                            ),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }

                    if (loadedLines.isNotEmpty() && customQuote.isBlank()) {
                        item(key = "ss_lines_hdr") {
                            Text(
                                text = "Elige hasta 4 versos (${selectedIndices.size}/4)",
                                color = colors.textSecondary,
                                fontFamily = sfProFont,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        itemsIndexed(loadedLines.take(60), key = { idx, _ -> "ss_l_$idx" }) { idx, line ->
                            val picked = selectedIndices.contains(idx)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(ContinuousSquircle(12.dp))
                                    .background(
                                        if (picked) colors.oakLight.copy(alpha = if (colors.isDark) 0.24f else 0.45f)
                                        else colors.surfaceElevated
                                    )
                                    .border(
                                        0.75.dp,
                                        if (picked) colors.accentText else Color.Transparent,
                                        ContinuousSquircle(12.dp)
                                    )
                                    .clickable { selectedIndices = toggleLyricLineSelection(selectedIndices, idx, 4) }
                                    .padding(horizontal = 12.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = if (picked) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                                    contentDescription = null,
                                    tint = if (picked) colors.accentText else colors.textMuted,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = line,
                                    color = colors.textPrimary,
                                    fontFamily = sfProFont,
                                    fontSize = 13.sp,
                                    fontWeight = if (picked) FontWeight.Bold else FontWeight.Normal,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }

            // Botones finales
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(CircleShape)
                        .background(colors.surfaceElevated)
                        .border(0.75.dp, colors.divider, CircleShape)
                        .clickable(enabled = !busyExport) {
                            scope.launch {
                                busyExport = true
                                exportShareCard(
                                    context = context,
                                    theme = selectedTheme,
                                    aspect = selectedAspect,
                                    title = trackTitle.ifBlank { "Izem Audio" },
                                    artist = trackArtist.ifBlank { "Artista" },
                                    metaLine = listOfNotNull(
                                        trackAlbum.takeIf { it.isNotBlank() },
                                        trackYear.takeIf { it.isNotBlank() && it != "Sin año" && it != "----" },
                                        trackFormat.takeIf { it.isNotBlank() }?.uppercase()
                                    ).joinToString(" · "),
                                    quoteLines = previewQuoteLines,
                                    signature = signatureLabel,
                                    artworkPath = artworkModel,
                                    accentArgb = accentColor.toArgb(),
                                    saveOnly = true
                                )
                                busyExport = false
                            }
                        }
                        .padding(vertical = 12.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.Download, null, tint = colors.textPrimary, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Guardar PNG", color = colors.textPrimary, fontFamily = sfProFont, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }

                Row(
                    modifier = Modifier
                        .weight(1f)
                        .clip(CircleShape)
                        .background(colors.oakLight)
                        .clickable(enabled = !busyExport) {
                            scope.launch {
                                busyExport = true
                                exportShareCard(
                                    context = context,
                                    theme = selectedTheme,
                                    aspect = selectedAspect,
                                    title = trackTitle.ifBlank { "Izem Audio" },
                                    artist = trackArtist.ifBlank { "Artista" },
                                    metaLine = listOfNotNull(
                                        trackAlbum.takeIf { it.isNotBlank() },
                                        trackYear.takeIf { it.isNotBlank() && it != "Sin año" && it != "----" },
                                        trackFormat.takeIf { it.isNotBlank() }?.uppercase()
                                    ).joinToString(" · "),
                                    quoteLines = previewQuoteLines,
                                    signature = signatureLabel,
                                    artworkPath = artworkModel,
                                    accentArgb = accentColor.toArgb(),
                                    saveOnly = false
                                )
                                busyExport = false
                            }
                        }
                        .padding(vertical = 12.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.Share, null, tint = Color(0xFF1A1510), modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Compartir", color = Color(0xFF1A1510), fontFamily = sfProFont, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                }
            }
        }
    }
}

@Composable
private fun ShareCardLivePreview(
    theme: ShareCardTheme,
    artworkModel: String?,
    title: String,
    artist: String,
    metaLine: String,
    quoteLines: List<String>,
    signature: String,
    accentColor: Color,
    sfProFont: FontFamily,
    modifier: Modifier = Modifier
) {
    val isLight = theme == ShareCardTheme.IVORY_PRESS
    val primaryInk = if (isLight) Color(0xFF1C1814) else Color(0xFFFFF8EE)
    val secondaryInk = if (isLight) Color(0xFF6B5D4D) else Color(0xFFDCC7AE)
    val shape = ContinuousSquircle(22.dp)

    Box(
        modifier = modifier
            .shadow(20.dp, shape, spotColor = Color.Black.copy(alpha = 0.50f))
            .clip(shape)
            .border(
                1.dp,
                if (isLight) Color(0x336B5D4D) else Color(0x45FFDFBA),
                shape
            )
    ) {
        // Fondo por tema
        when (theme) {
            ShareCardTheme.APPLE_MELT -> {
                if (artworkModel != null) {
                    AsyncImage(
                        model = artworkModel,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .blur(32.dp)
                            .graphicsLayer { scaleX = 1.25f; scaleY = 1.25f }
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                listOf(accentColor.copy(alpha = 0.35f), Color(0xD6120B07))
                            )
                        )
                )
            }
            ShareCardTheme.WARM_VINYL -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Brush.linearGradient(listOf(Color(0xFF1E1109), Color(0xFF361D10), Color(0xFF120B06))))
                )
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val r = size.minDimension * 0.34f
                    val c = Offset(size.width * 0.72f, size.height * 0.30f)
                    drawCircle(Color(0xFF0D0D10), radius = r, center = c)
                    for (g in 1..6) {
                        drawCircle(Color.White.copy(alpha = 0.10f), radius = r * (0.45f + g * 0.08f), center = c, style = Stroke(1f))
                    }
                    drawCircle(accentColor, radius = r * 0.30f, center = c)
                }
            }
            ShareCardTheme.LIQUID_GLASS -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Brush.verticalGradient(listOf(Color(0xFF0F1319), accentColor.copy(alpha = 0.42f), Color(0xFF0A0C10))))
                )
            }
            ShareCardTheme.IVORY_PRESS -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Brush.verticalGradient(listOf(Color(0xFFF7F2E8), Color(0xFFEBE0CC))))
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(16.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(48.dp)
                        .clip(ContinuousSquircle(10.dp))
                        .background(Color.Black.copy(alpha = 0.25f)),
                    contentAlignment = Alignment.Center
                ) {
                    if (artworkModel != null) {
                        AsyncImage(model = artworkModel, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                    } else {
                        Icon(Icons.Rounded.MusicNote, null, tint = secondaryInk, modifier = Modifier.size(22.dp))
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(title, color = primaryInk, fontFamily = sfProFont, fontWeight = FontWeight.Bold, fontSize = 13.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(artist, color = secondaryInk, fontFamily = sfProFont, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (metaLine.isNotBlank()) {
                        Text(metaLine, color = secondaryInk.copy(alpha = 0.78f), fontFamily = FontFamily.Monospace, fontSize = 8.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }

            if (quoteLines.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(5.dp), modifier = Modifier.padding(vertical = 8.dp)) {
                    quoteLines.forEach { line ->
                        Text(
                            text = line,
                            color = primaryInk,
                            fontFamily = sfProFont,
                            fontWeight = FontWeight.Black,
                            fontSize = if (quoteLines.size <= 2) 17.sp else 13.5.sp,
                            lineHeight = if (quoteLines.size <= 2) 21.sp else 17.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            } else if (artworkModel != null) {
                Box(modifier = Modifier.fillMaxWidth().weight(1f).padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
                    AsyncImage(
                        model = artworkModel,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxHeight()
                            .aspectRatio(1f)
                            .clip(ContinuousSquircle(14.dp))
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = signature,
                    color = secondaryInk,
                    fontFamily = FontFamily.Monospace,
                    fontSize = 9.5.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 0.8.sp
                )
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(accentColor)
                )
            }
        }
    }
}

private suspend fun exportShareCard(
    context: Context,
    theme: ShareCardTheme,
    aspect: ShareCardAspect,
    title: String,
    artist: String,
    metaLine: String,
    quoteLines: List<String>,
    signature: String,
    artworkPath: String?,
    accentArgb: Int,
    saveOnly: Boolean
) {
    val uri = withContext(Dispatchers.IO) {
        try {
            val bmp = renderShareCardBitmap(
                context = context,
                theme = theme,
                aspect = aspect,
                title = title,
                artist = artist,
                metaLine = metaLine,
                quoteLines = quoteLines,
                signature = signature,
                artworkPath = artworkPath,
                accentArgb = accentArgb
            )
            val saved = saveCardBitmapToGallery(context, bmp)
            if (!bmp.isRecycled) bmp.recycle()
            saved
        } catch (_: Exception) {
            null
        }
    }

    if (saveOnly) {
        Toast.makeText(
            context,
            if (uri != null) "Tarjeta guardada en Pictures/Izem" else "No se pudo guardar la imagen aquí",
            Toast.LENGTH_SHORT
        ).show()
        return
    }

    if (uri != null) {
        try {
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "image/png"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(shareIntent, "Compartir tarjeta de Izem"))
            return
        } catch (_: Exception) {}
    }

    // Fallback seguro de texto si no existe soporte MediaStore/Image Share (ej. Win.apk)
    try {
        val text = buildString {
            if (quoteLines.isNotEmpty()) appendLine("«${quoteLines.joinToString(" / ")}»")
            appendLine("$title — $artist")
            if (metaLine.isNotBlank()) appendLine(metaLine)
            append(signature)
        }
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, text)
        }
        context.startActivity(Intent.createChooser(intent, "Compartir desde Izem"))
    } catch (_: Exception) {
        Toast.makeText(context, "No hay ninguna app disponible para compartir", Toast.LENGTH_SHORT).show()
    }
}

private fun saveCardBitmapToGallery(context: Context, bmp: Bitmap): Uri? {
    val fileName = "izem_card_${System.currentTimeMillis()}.png"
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

private fun renderShareCardBitmap(
    context: Context,
    theme: ShareCardTheme,
    aspect: ShareCardAspect,
    title: String,
    artist: String,
    metaLine: String,
    quoteLines: List<String>,
    signature: String,
    artworkPath: String?,
    accentArgb: Int
): Bitmap {
    val w = aspect.widthPx
    val h = aspect.heightPx
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val c = AndroidCanvas(bmp)
    val isLight = theme == ShareCardTheme.IVORY_PRESS
    val artBmp = loadCardArtBitmap(context, artworkPath)

    // Fondo
    val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    when (theme) {
        ShareCardTheme.APPLE_MELT -> {
            if (artBmp != null) {
                val blurredBg = Bitmap.createScaledBitmap(artBmp, 160, 160, true)
                c.drawBitmap(blurredBg, null, RectF(0f, 0f, w.toFloat(), h.toFloat()), Paint(Paint.FILTER_BITMAP_FLAG))
                blurredBg.recycle()
            }
            bgPaint.shader = LinearGradient(
                0f, 0f, 0f, h.toFloat(),
                intArrayOf(
                    AndroidColor.argb(120, AndroidColor.red(accentArgb), AndroidColor.green(accentArgb), AndroidColor.blue(accentArgb)),
                    AndroidColor.argb(215, 16, 11, 8)
                ),
                floatArrayOf(0f, 1f),
                Shader.TileMode.CLAMP
            )
            c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), bgPaint)
        }
        ShareCardTheme.WARM_VINYL -> {
            bgPaint.shader = LinearGradient(
                0f, 0f, w.toFloat(), h.toFloat(),
                intArrayOf(AndroidColor.parseColor("#21120A"), AndroidColor.parseColor("#3B2012"), AndroidColor.parseColor("#110A06")),
                null,
                Shader.TileMode.CLAMP
            )
            c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), bgPaint)
            val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(w * 0.72f, h * 0.28f, w * 0.55f, AndroidColor.argb(95, 255, 190, 115), AndroidColor.TRANSPARENT, Shader.TileMode.CLAMP)
            }
            c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), glow)
        }
        ShareCardTheme.LIQUID_GLASS -> {
            bgPaint.shader = LinearGradient(
                0f, 0f, 0f, h.toFloat(),
                intArrayOf(AndroidColor.parseColor("#0F1319"), accentArgb, AndroidColor.parseColor("#090B0E")),
                floatArrayOf(0f, 0.55f, 1f),
                Shader.TileMode.CLAMP
            )
            c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), bgPaint)
        }
        ShareCardTheme.IVORY_PRESS -> {
            bgPaint.shader = LinearGradient(
                0f, 0f, 0f, h.toFloat(),
                intArrayOf(AndroidColor.parseColor("#F7F2E8"), AndroidColor.parseColor("#E8DCC7")),
                null,
                Shader.TileMode.CLAMP
            )
            c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), bgPaint)
        }
    }

    val primary = if (isLight) AndroidColor.parseColor("#1C1814") else AndroidColor.parseColor("#FFF8EE")
    val secondary = if (isLight) AndroidColor.parseColor("#6B5D4D") else AndroidColor.parseColor("#DCC7AE")
    val pad = 88f

    // Carátula y cabecera
    val artSize = if (quoteLines.isEmpty()) 580f else 180f
    if (quoteLines.isEmpty()) {
        val left = (w - artSize) * 0.5f
        val top = if (aspect == ShareCardAspect.SQUARE_1_1) 140f else 420f
        if (artBmp != null) {
            c.drawBitmap(artBmp, null, RectF(left, top, left + artSize, top + artSize), Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        }
        val titleP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = primary; textSize = 62f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textAlign = Paint.Align.CENTER
        }
        val artistP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = secondary; textSize = 38f; textAlign = Paint.Align.CENTER
        }
        c.drawText(title.take(30), w * 0.5f, top + artSize + 100f, titleP)
        c.drawText(artist.take(36), w * 0.5f, top + artSize + 158f, artistP)
    } else {
        val artTop = pad
        if (artBmp != null) {
            c.drawBitmap(artBmp, null, RectF(pad, artTop, pad + artSize, artTop + artSize), Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
        }
        val titleP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = primary; textSize = 48f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val artistP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = secondary; textSize = 34f
        }
        val metaP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = secondary; alpha = 195; textSize = 24f; typeface = Typeface.MONOSPACE
        }
        val textX = pad + artSize + 36f
        c.drawText(title.take(26), textX, artTop + 68f, titleP)
        c.drawText(artist.take(30), textX, artTop + 120f, artistP)
        if (metaLine.isNotBlank()) c.drawText(metaLine.take(34), textX, artTop + 162f, metaP)

        val quotePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = primary
            textSize = if (quoteLines.size <= 2) 76f else 60f
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        val blockText = quoteLines.joinToString("\n\n")
        val layoutWidth = (w - pad * 2).toInt().coerceAtLeast(200)
        val staticLayout = StaticLayout.Builder.obtain(blockText, 0, blockText.length, quotePaint, layoutWidth)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL)
            .setLineSpacing(10f, 1.05f)
            .build()
        val quoteTop = ((h - staticLayout.height) * 0.52f).coerceAtLeast(artTop + artSize + 80f)
        c.save()
        c.translate(pad, quoteTop)
        staticLayout.draw(c)
        c.restore()
    }

    // Pie de firma
    val sigP = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = secondary; textSize = 26f; typeface = Typeface.MONOSPACE; letterSpacing = 0.08f
    }
    c.drawText(signature, pad, h - pad, sigP)
    val dotP = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = accentArgb }
    c.drawCircle(w - pad, h - pad - 10f, 14f, dotP)

    if (artBmp != null && !artBmp.isRecycled) artBmp.recycle()
    return bmp
}

private fun loadCardArtBitmap(context: Context, path: String?): Bitmap? {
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
