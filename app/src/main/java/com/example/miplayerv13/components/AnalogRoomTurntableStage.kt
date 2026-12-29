package com.example.miplayerv13.components

import androidx.compose.ui.res.stringResource
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Color as AndroidColor
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path as AndroidPath
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Cast
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.LibraryMusic
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.miplayerv13.R
import com.example.miplayerv13.audio.computeCandleFlickerFactor
import com.example.miplayerv13.audio.computeTonearmAngleDeg
import com.example.miplayerv13.audio.computeWarmLampDimFactor
import com.example.miplayerv13.data.RediscoverEngine
import com.example.miplayerv13.data.rememberResolvedAlbumArt
import com.example.miplayerv13.database.TrackEntity
import com.example.miplayerv13.screens.NavSection
import com.example.miplayerv13.ui.liquidglass.ContinuousSquircle
import com.example.miplayerv13.ui.liquidglass.backdrop.backdrops.layerBackdrop
import com.example.miplayerv13.ui.liquidglass.backdrop.backdrops.rememberLayerBackdrop
import com.example.miplayerv13.ui.liquidglass.izemRealBackdropGlass
import com.example.miplayerv13.ui.theme.IzemTheme
import com.example.miplayerv13.utils.IzemHaptics
import com.example.miplayerv13.utils.izemStr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

// =========================================================================================
// CONSTANTES CALIBRABLES DE LA ESCENA 2.5D ANALÓGICA (room_back + turntable_foreground)
// Coordenadas medidas y normalizadas [0..1] sobre dimensiones base 576 x 1024 px.
// Ajusta estos valores si cambias la fotografía base o quieres afinar al píxel.
// =========================================================================================
internal const val ANALOG_ROOM_W = 576f
internal const val ANALOG_ROOM_H = 1024f

// 4 vértices del caballete de madera trasero en room_back.jpg (orden: TL, TR, BR, BL)
internal const val EASEL_TL_X = 234f / ANALOG_ROOM_W
internal const val EASEL_TL_Y = 340f / ANALOG_ROOM_H
internal const val EASEL_TR_X = 424f / ANALOG_ROOM_W
internal const val EASEL_TR_Y = 342f / ANALOG_ROOM_H
internal const val EASEL_BR_X = 434f / ANALOG_ROOM_W
internal const val EASEL_BR_Y = 550f / ANALOG_ROOM_H
internal const val EASEL_BL_X = 226f / ANALOG_ROOM_W
internal const val EASEL_BL_Y = 548f / ANALOG_ROOM_H

// Posición y escala relativa de turntable_foreground.png sobre la mesa de madera
internal const val TURNTABLE_FG_SCALE = 1.0f
internal const val TURNTABLE_FG_OFFSET_X = 0.0f
internal const val TURNTABLE_FG_OFFSET_Y = 0.085f

// Elipse y perspectiva del plato giratorio en turntable_foreground.png (576 x 1024)
internal const val ANALOG_PLATTER_CX = 357f / ANALOG_ROOM_W
internal const val ANALOG_PLATTER_CY = 644f / ANALOG_ROOM_H
internal const val ANALOG_PLATTER_WIDTH_RATIO = 386f / ANALOG_ROOM_W
internal const val ANALOG_PLATTER_SCALE_Y = 152f / 386f
internal const val ANALOG_PLATTER_TILT_DEG = -1.2f
internal const val ANALOG_VINYL_LABEL_RATIO = 0.35f
internal const val ANALOG_SPINDLE_CX = 355f / ANALOG_ROOM_W
internal const val ANALOG_SPINDLE_CY = 626f / ANALOG_ROOM_H

// Fracción vertical sobre la que la tapa abierta de metacrilato se vuelve translúcida
internal const val ANALOG_LID_CUTOFF_Y = 0.545f
internal const val ANALOG_COVER_CACHE_PX = 800
internal const val ANALOG_FILM_GRAIN_ALPHA = 0.04f

// Coordenadas medidas sobre room_back.jpg / turntable_foreground.png (576 x 1024) para vela viva y cardán del brazo
internal const val ANALOG_CANDLE_FLAME_X = 122f / ANALOG_ROOM_W
internal const val ANALOG_CANDLE_FLAME_Y = 520f / ANALOG_ROOM_H
internal const val ANALOG_TONEARM_PIVOT_X = 576f / ANALOG_ROOM_W
internal const val ANALOG_TONEARM_PIVOT_Y = 622f / ANALOG_ROOM_H

internal data class AnalogRect(
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float
)

internal data class AnalogPlatterProjection(
    val centerX: Float,
    val centerY: Float,
    val diameterPx: Float,
    val scaleY: Float,
    val tiltDeg: Float,
    val spindleX: Float,
    val spindleY: Float
)

/** Calcula el rectángulo ContentScale.Crop de `room_back` (576x1024) centrado sobre caballete y plato. */
internal fun computeRoomCropRect(
    canvasW: Float,
    canvasH: Float,
    imgW: Float = ANALOG_ROOM_W,
    imgH: Float = ANALOG_ROOM_H,
    verticalBias: Float = 0.48f
): AnalogRect {
    if (canvasW <= 0f || canvasH <= 0f || imgW <= 0f || imgH <= 0f) {
        return AnalogRect(0f, 0f, imgW, imgH)
    }
    val scale = maxOf(canvasW / imgW, canvasH / imgH)
    val drawW = imgW * scale
    val drawH = imgH * scale
    val left = (canvasW - drawW) * 0.5f
    val top = (canvasH - drawH) * verticalBias.coerceIn(0f, 1f)
    return AnalogRect(left = left, top = top, width = drawW, height = drawH)
}

/**
 * Encuadre centrado para el escenario 2.5D en horizontal (landscape):
 * evita el zoom excesivo de `ContentScale.Crop` sobre la foto vertical (576x1024)
 * para que tanto el caballete como el plato/brazo queden completos y centrados.
 */
internal fun computeLandscapeRoomSubjectRect(
    canvasW: Float,
    canvasH: Float,
    imgW: Float = ANALOG_ROOM_W,
    imgH: Float = ANALOG_ROOM_H,
    verticalBias: Float = 0.56f
): AnalogRect {
    if (canvasW <= 0f || canvasH <= 0f || imgW <= 0f || imgH <= 0f) {
        return AnalogRect(0f, 0f, imgW, imgH)
    }
    if (canvasW <= canvasH) {
        return computeRoomCropRect(canvasW, canvasH, imgW, imgH, verticalBias)
    }
    val coverScale = maxOf(canvasW / imgW, canvasH / imgH)
    val subjectFitScale = canvasH / (imgH * 0.64f)
    val scale = minOf(coverScale, subjectFitScale).coerceAtLeast(canvasH / imgH)
    val drawW = imgW * scale
    val drawH = imgH * scale
    val rawLeft = canvasW * 0.5f - drawW * 0.54f
    val left = if (drawW >= canvasW) {
        rawLeft.coerceIn(canvasW - drawW, 0f)
    } else {
        rawLeft.coerceIn(0f, canvasW - drawW)
    }
    val top = (canvasH * 0.50f - drawH * 0.585f).coerceIn(canvasH - drawH, 0f)
    return AnalogRect(left = left, top = top, width = drawW, height = drawH)
}

/** Calcula el rectángulo de destino de `turntable_foreground.png` dentro del espacio de `roomRect`. */
internal fun computeTurntableForegroundRect(roomRect: AnalogRect): AnalogRect {
    val w = roomRect.width * TURNTABLE_FG_SCALE
    val h = roomRect.height * TURNTABLE_FG_SCALE
    val left = roomRect.left + roomRect.width * (TURNTABLE_FG_OFFSET_X + (1f - TURNTABLE_FG_SCALE) * 0.5f)
    val top = roomRect.top + roomRect.height * (TURNTABLE_FG_OFFSET_Y + (1f - TURNTABLE_FG_SCALE) * 0.5f)
    return AnalogRect(left = left, top = top, width = w, height = h)
}

/** Cuadrilátero 4-puntos para `Matrix.setPolyToPoly` sobre el caballete trasero. */
internal fun computeEaselDestinationQuad(roomRect: AnalogRect): FloatArray {
    return floatArrayOf(
        roomRect.left + EASEL_TL_X * roomRect.width, roomRect.top + EASEL_TL_Y * roomRect.height,
        roomRect.left + EASEL_TR_X * roomRect.width, roomRect.top + EASEL_TR_Y * roomRect.height,
        roomRect.left + EASEL_BR_X * roomRect.width, roomRect.top + EASEL_BR_Y * roomRect.height,
        roomRect.left + EASEL_BL_X * roomRect.width, roomRect.top + EASEL_BL_Y * roomRect.height
    )
}

/** Proyección del plato giratorio, vinilo y eje metálico en coordenadas de pantalla. */
internal fun computeAnalogPlatterProjection(roomRect: AnalogRect): AnalogPlatterProjection {
    val fg = computeTurntableForegroundRect(roomRect)
    return AnalogPlatterProjection(
        centerX = fg.left + ANALOG_PLATTER_CX * fg.width,
        centerY = fg.top + ANALOG_PLATTER_CY * fg.height,
        diameterPx = ANALOG_PLATTER_WIDTH_RATIO * fg.width,
        scaleY = ANALOG_PLATTER_SCALE_Y,
        tiltDeg = ANALOG_PLATTER_TILT_DEG,
        spindleX = fg.left + ANALOG_SPINDLE_CX * fg.width,
        spindleY = fg.top + ANALOG_SPINDLE_CY * fg.height
    )
}

/**
 * Convierte el gris neutro claro de la tapa de metacrilato en cristal ahumado translúcido real
 * dejando intactos los píxeles ya transparentes y el marco oscuro o bisagras.
 */
internal fun computeSmokedAcrylicPixel(argb: Int): Int {
    val a = (argb ushr 24) and 0xFF
    if (a < 24) return argb
    val r = (argb ushr 16) and 0xFF
    val g = (argb ushr 8) and 0xFF
    val b = argb and 0xFF
    val maxC = maxOf(r, g, b)
    val minC = minOf(r, g, b)
    val sat = maxC - minC
    val luma = (r * 30 + g * 59 + b * 11) / 100
    val isBluishFringe = b > r + 10 && sat in 18..95 && luma >= 92
    return if (sat <= 34 && luma >= 145) {
        val t = ((luma - 145) / 110f).coerceIn(0f, 1f)
        val newAlpha = (84f - 46f * t).roundToInt().coerceIn(28, 92)
        (newAlpha shl 24) or (44 shl 16) or (38 shl 8) or 34
    } else if (isBluishFringe) {
        // Limpia el halo azulado/gris dentado del borde de la tapa transparente
        val neutral = ((r + g + luma) / 3).coerceIn(32, 96)
        val newAlpha = (a * 0.28f).roundToInt().coerceIn(0, 72)
        (newAlpha shl 24) or (neutral shl 16) or ((neutral - 2).coerceAtLeast(0) shl 8) or (neutral - 6).coerceAtLeast(0)
    } else if (sat <= 38 && luma in 115..144) {
        val newAlpha = (a * 0.45f).roundToInt().coerceIn(40, 145)
        (newAlpha shl 24) or (r shl 16) or (g shl 8) or b
    } else {
        argb
    }
}

internal fun applySmokedAcrylicMaskToLid(bitmap: Bitmap) {
    val w = bitmap.width
    val h = bitmap.height
    val cutoffY = (h * ANALOG_LID_CUTOFF_Y).toInt().coerceIn(0, h)
    if (w <= 0 || cutoffY <= 0) return
    val row = IntArray(w)
    for (y in 0 until cutoffY) {
        bitmap.getPixels(row, 0, w, 0, y, w, 1)
        for (x in 0 until w) {
            row[x] = computeSmokedAcrylicPixel(row[x])
        }
        bitmap.setPixels(row, 0, w, 0, y, w, 1)
    }
    // Segunda pasada ultra-suave de anti-aliasing sobre el borde alfa de la tapa acrílica
    if (w >= 3 && cutoffY >= 3) {
        val buf = IntArray(w * cutoffY)
        val out = IntArray(w * cutoffY)
        repeat(2) {
            bitmap.getPixels(buf, 0, w, 0, 0, w, cutoffY)
            System.arraycopy(buf, 0, out, 0, buf.size)
            for (y in 1 until cutoffY - 1) {
                val rowOff = y * w
                for (x in 1 until w - 1) {
                    val c = buf[rowOff + x]
                    val aC = (c ushr 24) and 0xFF
                    val aL = (buf[rowOff + x - 1] ushr 24) and 0xFF
                    val aR = (buf[rowOff + x + 1] ushr 24) and 0xFF
                    val aU = (buf[rowOff - w + x] ushr 24) and 0xFF
                    val aD = (buf[rowOff + w + x] ushr 24) and 0xFF
                    val maxDiff = maxOf(abs(aC - aL), abs(aC - aR), abs(aC - aU), abs(aC - aD))
                    if (maxDiff > 16) {
                        val avgA = (aC * 2 + aL + aR + aU + aD) / 6
                        out[rowOff + x] = (avgA shl 24) or (c and 0x00FFFFFF)
                    }
                }
            }
            bitmap.setPixels(out, 0, w, 0, 0, w, cutoffY)
        }
    }
}

internal fun buildAnalogQualitySubtitle(
    artist: String,
    year: String,
    format: String,
    bitDepth: Int,
    sampleRateHz: Int
): String {
    val cleanArtist = artist.trim().ifBlank { "Artista desconocido" }
    val cleanYear = year.trim().takeIf { it.isNotBlank() && it != "----" && it != "0" }
    val cleanFmt = format.trim().ifBlank { "AUDIO" }.uppercase()
    val quality = buildString {
        append(cleanFmt)
        if (bitDepth > 0 && sampleRateHz > 0) {
            val khz = if (sampleRateHz % 1000 == 0) "${sampleRateHz / 1000} kHz" else "${sampleRateHz / 1000f} kHz"
            append(" $bitDepth-bit/$khz")
        } else if (bitDepth > 0) {
            append(" $bitDepth-bit")
        }
    }
    return listOfNotNull(cleanArtist, cleanYear, quality).joinToString(" · ")
}

private class AnalogRoomStaticAssets(
    val roomBackBmp: Bitmap,
    val turntableFgBmp: Bitmap,
    val tonearmOverlayBmp: Bitmap,
    val vinylDiscImg: ImageBitmap,
    val grainTileBmp: Bitmap
) {
    fun recycleAll() {
        runCatching { if (!roomBackBmp.isRecycled) roomBackBmp.recycle() }
        runCatching { if (!turntableFgBmp.isRecycled) turntableFgBmp.recycle() }
        runCatching { if (!tonearmOverlayBmp.isRecycled) tonearmOverlayBmp.recycle() }
        runCatching { if (!grainTileBmp.isRecycled) grainTileBmp.recycle() }
    }
}

private data class AnalogTrackVisualCache(
    val trackKey: String,
    val easelCoverBmp: Bitmap?,
    val labelCoverImg: ImageBitmap?,
    val palette: NuvioAtmosphericPalette
) {
    fun recycleAll() {
        runCatching { if (easelCoverBmp != null && !easelCoverBmp.isRecycled) easelCoverBmp.recycle() }
    }
}

@Composable
private fun rememberAnalogRoomAssets(context: Context): AnalogRoomStaticAssets? {
    var assets by remember { mutableStateOf<AnalogRoomStaticAssets?>(null) }

    LaunchedEffect(Unit) {
        val loaded = withContext(Dispatchers.Default) {
            val room = BitmapFactory.decodeResource(context.resources, R.drawable.room_back) ?: return@withContext null
            val fgRaw = BitmapFactory.decodeResource(context.resources, R.drawable.turntable_foreground) ?: run {
                room.recycle()
                return@withContext null
            }

            // Extraer silueta exacta del brazo/cápsula antes de modificar la tapa
            val tonearmBmp = extractTonearmOverlayFromTurntable(fgRaw)

            val fgMutable = fgRaw.copy(Bitmap.Config.ARGB_8888, true)
            if (fgMutable !== fgRaw && !fgRaw.isRecycled) fgRaw.recycle()
            applySmokedAcrylicMaskToLid(fgMutable)
            // Supersampling bilineal 1.5x–2x para eliminar dientes de sierra al escalar en pantallas HiDPI
            val canSupersample = Runtime.getRuntime().maxMemory() > 256L * 1024L * 1024L
            val fgFinal = if (canSupersample && fgMutable.width <= 720) {
                val scaled = runCatching {
                    Bitmap.createScaledBitmap(fgMutable, (fgMutable.width * 1.5f).roundToInt(), (fgMutable.height * 1.5f).roundToInt(), true)
                }.getOrNull()
                if (scaled != null && scaled !== fgMutable) {
                    fgMutable.recycle()
                    scaled
                } else fgMutable
            } else fgMutable
            val tonearmFinal = if (canSupersample && tonearmBmp.width <= 720) {
                val scaled = runCatching {
                    Bitmap.createScaledBitmap(tonearmBmp, (tonearmBmp.width * 1.5f).roundToInt(), (tonearmBmp.height * 1.5f).roundToInt(), true)
                }.getOrNull()
                if (scaled != null && scaled !== tonearmBmp) {
                    tonearmBmp.recycle()
                    scaled
                } else tonearmBmp
            } else tonearmBmp
            runCatching { fgFinal.setHasMipMap(true) }
            runCatching { room.setHasMipMap(true) }
            runCatching { tonearmFinal.setHasMipMap(true) }

            val vinylRaw = BitmapFactory.decodeResource(
                context.resources,
                R.drawable.vinyl_disc,
                BitmapFactory.Options().apply {
                    inSampleSize = 1
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }
            ) ?: Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
            runCatching { vinylRaw.setHasMipMap(true) }

            val grainBmp = buildDeterministic35mmGrainTile(128)
            AnalogRoomStaticAssets(
                roomBackBmp = room,
                turntableFgBmp = fgFinal,
                tonearmOverlayBmp = tonearmFinal,
                vinylDiscImg = vinylRaw.asImageBitmap(),
                grainTileBmp = grainBmp
            )
        }
        val old = assets
        assets = loaded
        if (old != null && old !== loaded) {
            old.recycleAll()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            assets?.recycleAll()
            assets = null
        }
    }
    return assets
}

internal fun extractTonearmOverlayFromTurntable(src: Bitmap): Bitmap {
    val w = src.width
    val h = src.height
    val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val c = AndroidCanvas(out)
    val pts = floatArrayOf(
        374f / ANALOG_ROOM_W, 650f / ANALOG_ROOM_H,
        458f / ANALOG_ROOM_W, 646f / ANALOG_ROOM_H,
        506f / ANALOG_ROOM_W, 642f / ANALOG_ROOM_H,
        552f / ANALOG_ROOM_W, 616f / ANALOG_ROOM_H,
        576f / ANALOG_ROOM_W, 602f / ANALOG_ROOM_H,
        576f / ANALOG_ROOM_W, 652f / ANALOG_ROOM_H,
        534f / ANALOG_ROOM_W, 672f / ANALOG_ROOM_H,
        476f / ANALOG_ROOM_W, 682f / ANALOG_ROOM_H,
        444f / ANALOG_ROOM_W, 692f / ANALOG_ROOM_H,
        370f / ANALOG_ROOM_W, 694f / ANALOG_ROOM_H
    )
    val path = AndroidPath().apply {
        moveTo(pts[0] * w, pts[1] * h)
        var i = 2
        while (i < pts.size) {
            lineTo(pts[i] * w, pts[i + 1] * h)
            i += 2
        }
        close()
    }
    c.save()
    c.clipPath(path)
    c.drawBitmap(src, 0f, 0f, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
    c.restore()
    return out
}

private fun buildDeterministic35mmGrainTile(size: Int): Bitmap {
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val pixels = IntArray(size * size)
    var seed = 0x5DEECE66DL
    for (i in pixels.indices) {
        seed = (seed * 6364136223846793005L + 1442695040888963407L)
        val v = ((seed ushr 24) and 0xFFL).toInt()
        val a = if ((i and 1) == 0) 210 else 130
        pixels[i] = (a shl 24) or (v shl 16) or (v shl 8) or v
    }
    bmp.setPixels(pixels, 0, size, 0, 0, size, size)
    return bmp
}

private fun createWarmEaselCoverBitmap(rawSquare: Bitmap): Bitmap {
    val blurred = IzemBitmapEffects.stackBlurBitmap(rawSquare, 2)
    val out = Bitmap.createBitmap(blurred.width, blurred.height, Bitmap.Config.ARGB_8888)
    val canvas = AndroidCanvas(out)
    val warmCm = ColorMatrix(
        floatArrayOf(
            1.06f, 0.03f, 0.00f, 0f, 8f,
            0.02f, 0.99f, 0.00f, 0f, 3f,
            0.00f, 0.02f, 0.86f, 0f, -6f,
            0f, 0f, 0f, 1f, 0f
        )
    )
    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
        colorFilter = ColorMatrixColorFilter(warmCm)
    }
    canvas.drawBitmap(blurred, 0f, 0f, paint)
    if (blurred !== rawSquare && !blurred.isRecycled) blurred.recycle()

    // Sombra suave inferior en apoyo sobre listón + calidez sutil desde la vela izquierda
    val edgeLight = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = LinearGradient(
            0f, out.height * 0.5f, out.width * 0.55f, out.height * 0.5f,
            intArrayOf(0x34FFAE5E, 0x00000000),
            null,
            Shader.TileMode.CLAMP
        )
    }
    canvas.drawRect(0f, 0f, out.width.toFloat(), out.height.toFloat(), edgeLight)

    val bottomShadow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = LinearGradient(
            0f, out.height * 0.78f, 0f, out.height.toFloat(),
            intArrayOf(0x00000000, 0x58140903),
            null,
            Shader.TileMode.CLAMP
        )
    }
    canvas.drawRect(0f, out.height * 0.78f, out.width.toFloat(), out.height.toFloat(), bottomShadow)
    return out
}

@Composable
private fun rememberCachedAnalogTrackVisuals(
    context: Context,
    trackKey: String,
    albumArtUri: String?
): AnalogTrackVisualCache {
    var cache by remember {
        mutableStateOf(
            AnalogTrackVisualCache(
                trackKey = "",
                easelCoverBmp = null,
                labelCoverImg = null,
                palette = NuvioAtmosphericPalette(
                    vibrantAccent = Color(0xFFD9872E),
                    secondaryTint = Color(0xFF9C794D),
                    deepAtmosphere = Color(0xFF140D08)
                )
            )
        )
    }

    LaunchedEffect(trackKey, albumArtUri) {
        val nextCache = withContext(Dispatchers.Default) {
            val palette = extractNuvioPaletteFromArt(context, albumArtUri)
            val square = IzemBitmapEffects.decodeScaledSquareAlbumBitmap(
                context = context,
                uriStr = albumArtUri,
                targetMaxPx = ANALOG_COVER_CACHE_PX
            )
            if (square == null) {
                return@withContext AnalogTrackVisualCache(
                    trackKey = trackKey,
                    easelCoverBmp = null,
                    labelCoverImg = null,
                    palette = palette
                )
            }
            val easelBmp = createWarmEaselCoverBitmap(square)
            runCatching { easelBmp.setHasMipMap(true) }
            val labelSrc = Bitmap.createScaledBitmap(square, 320, 320, true)
            val circularLabel = cropBitmapCircle(labelSrc)
            runCatching { circularLabel.setHasMipMap(true) }
            if (labelSrc !== square && !labelSrc.isRecycled) labelSrc.recycle()
            if (!square.isRecycled) square.recycle()

            AnalogTrackVisualCache(
                trackKey = trackKey,
                easelCoverBmp = easelBmp,
                labelCoverImg = circularLabel.asImageBitmap(),
                palette = palette
            )
        }
        val prev = cache
        cache = nextCache
        if (prev.easelCoverBmp != null && prev.easelCoverBmp !== nextCache.easelCoverBmp) {
            // Wait 2 render frames so HWUI finishes drawing previous bitmap before recycling
            withFrameNanos { }
            withFrameNanos { }
            prev.recycleAll()
        }
    }

    return cache
}

private fun cropBitmapCircle(src: Bitmap): Bitmap {
    val size = minOf(src.width, src.height)
    val output = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = AndroidCanvas(output)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    val r = size / 2f
    canvas.drawCircle(r, r, r, paint)
    paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
    canvas.drawBitmap(src, 0f, 0f, paint)
    return output
}

@Composable
private fun AnalogRoomTurntableCanvas(
    assets: AnalogRoomStaticAssets?,
    trackVisual: AnalogTrackVisualCache,
    isPlaying: Boolean,
    isVisible: Boolean,
    verticalBias: Float,
    reduceMotion: Boolean,
    warmLampMode: Boolean = false,
    lampIntensity: Float = 0.85f,
    rainAmbienceEnabled: Boolean = false,
    sleepFadeProgress: Float = 0f,
    positionProvider: () -> Long = { 0L },
    durationProvider: () -> Long = { 0L },
    onSeekTo: (Float) -> Unit = {},
    onTogglePlay: () -> Unit,
    onPreviousTrack: (() -> Unit)? = null,
    onNextTrack: (() -> Unit)? = null,
    onDoubleTapFavorite: (() -> Unit)? = null,
    onInspectEaselCover: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val viewConfig = LocalViewConfiguration.current
    val platterAngleState = remember { mutableFloatStateOf(0f) }
    val angularVelState = remember { mutableFloatStateOf(0f) }
    val ambientClockSec = remember { mutableFloatStateOf(0f) }
    val touchSpinOffsetDeg = remember { mutableFloatStateOf(0f) }

    val playingState by rememberUpdatedState(isPlaying)
    val visibleState by rememberUpdatedState(isVisible)
    val reduceMotionState by rememberUpdatedState(reduceMotion)
    val warmLampState by rememberUpdatedState(warmLampMode)
    val rainState by rememberUpdatedState(rainAmbienceEnabled)
    val currentPosProvider by rememberUpdatedState(positionProvider)
    val currentDurProvider by rememberUpdatedState(durationProvider)
    val currentOnSeek by rememberUpdatedState(onSeekTo)
    val currentOnTogglePlay by rememberUpdatedState(onTogglePlay)
    val currentOnInspectEasel by rememberUpdatedState(onInspectEaselCover)

    val lampFactor by animateFloatAsState(
        targetValue = computeWarmLampDimFactor(warmLampMode, lampIntensity, sleepFadeProgress),
        animationSpec = tween(durationMillis = 650, easing = FastOutSlowInEasing),
        label = "WarmLampFactor"
    )
    val tonearmProgressTarget by remember {
        derivedStateOf {
            val dur = currentDurProvider()
            val pos = currentPosProvider()
            if (dur > 0L) ((pos.toFloat() / dur.toFloat()) * 100f).roundToInt().coerceIn(0, 100) / 100f else 0f
        }
    }
    val tonearmAngleDeg by animateFloatAsState(
        targetValue = computeTonearmAngleDeg(isPlaying, tonearmProgressTarget),
        animationSpec = spring(dampingRatio = 0.85f, stiffness = 220f),
        label = "AnalogTonearmAngle"
    )

    LaunchedEffect(Unit) {
        while (true) {
            val needAmbient = warmLampState || rainState
            val settled = !visibleState ||
                reduceMotionState ||
                (!playingState && angularVelState.floatValue <= 0.1f && !needAmbient)
            if (settled) {
                if (!playingState || reduceMotionState) {
                    angularVelState.floatValue = 0f
                }
                snapshotFlow {
                    visibleState && !reduceMotionState &&
                        (playingState || angularVelState.floatValue > 0.1f || warmLampState || rainState)
                }.first { it }
            }

            var lastNs = withFrameNanos { it }
            while (visibleState && !reduceMotionState) {
                val activeSpin = playingState || angularVelState.floatValue > 0.1f
                val activeAmbient = warmLampState || rainState
                if (!activeSpin && !activeAmbient) break
                withFrameNanos { nowNs ->
                    val dt = ((nowNs - lastNs) / 1_000_000_000f).coerceIn(0f, 0.05f)
                    lastNs = nowNs
                    ambientClockSec.floatValue = (ambientClockSec.floatValue + dt) % 6_000f
                    // 33 1/3 RPM = 200 deg/sec con aceleración e inercia exponencial orgánica
                    val targetOmega = if (playingState) 200f else 0f
                    val spinK = if (playingState) 4.4f else 2.8f
                    angularVelState.floatValue += (targetOmega - angularVelState.floatValue) * (1f - exp(-spinK * dt))
                    if (angularVelState.floatValue > 0.1f) {
                        platterAngleState.floatValue = (platterAngleState.floatValue + angularVelState.floatValue * dt) % 360f
                    } else if (!playingState) {
                        angularVelState.floatValue = 0f
                    }
                }
            }
        }
    }

    var stageSize by remember { mutableStateOf(IntSize.Zero) }
    val roomRect = remember(stageSize, verticalBias) {
        if (stageSize.width > stageSize.height) {
            computeLandscapeRoomSubjectRect(
                canvasW = stageSize.width.toFloat(),
                canvasH = stageSize.height.toFloat(),
                verticalBias = verticalBias
            )
        } else {
            computeRoomCropRect(
                canvasW = stageSize.width.toFloat(),
                canvasH = stageSize.height.toFloat(),
                verticalBias = verticalBias
            )
        }
    }
    val fgRect = remember(roomRect) { computeTurntableForegroundRect(roomRect) }
    val platterProj = remember(roomRect) { computeAnalogPlatterProjection(roomRect) }
    val easelQuad = remember(roomRect) { computeEaselDestinationQuad(roomRect) }

    val bmpPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG or Paint.DITHER_FLAG) }
    val polyMatrix = remember { Matrix() }

    // Pinceles y partículas pre-asignados para garantizar 0 asignaciones por frame a 120 FPS
    val candleGlowPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG) }
    val lampPoolPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG) }
    val darkMaskPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG) }
    val dustPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG) }
    val rainStreakPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND } }
    val dustSeeds = remember {
        FloatArray(14 * 4) { idx ->
            val mote = idx / 4
            when (idx % 4) {
                0 -> ((mote * 73 + 19) % 100) / 100f // x norm
                1 -> ((mote * 41 + 11) % 100) / 100f // y norm
                2 -> 0.55f + ((mote * 29) % 100) / 160f // speed
                else -> 1.4f + (mote % 3) * 0.7f // radius dp-ish
            }
        }
    }
    val rainSeeds = remember {
        FloatArray(16 * 3) { idx ->
            val drop = idx / 3
            when (idx % 3) {
                0 -> ((drop * 67 + 13) % 100) / 100f // x norm
                1 -> ((drop * 37 + 7) % 100) / 100f  // phase offset
                else -> 0.45f + ((drop * 23) % 100) / 180f // fall speed
            }
        }
    }

    val currentOnPrevTrack by rememberUpdatedState(onPreviousTrack)
    val currentOnNextTrack by rememberUpdatedState(onNextTrack)
    val currentOnDoubleTapFav by rememberUpdatedState(onDoubleTapFavorite)
    var lastTapUpMs by remember { mutableLongStateOf(0L) }

    Box(
        modifier = modifier
            .onSizeChanged { stageSize = it }
            .pointerInput(platterProj, stageSize) {
                val slop = viewConfig.touchSlop
                val longPressMs = viewConfig.longPressTimeoutMillis
                val doubleTapMs = viewConfig.doubleTapTimeoutMillis
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val downTimeMs = System.currentTimeMillis()
                    val dxNorm = (down.position.x - platterProj.centerX) / (platterProj.diameterPx * 0.58f).coerceAtLeast(1f)
                    val dyNorm = (down.position.y - platterProj.centerY) / (platterProj.diameterPx * platterProj.scaleY * 0.72f).coerceAtLeast(1f)
                    val insidePlatter = hypot(dxNorm, dyNorm) <= 1.18f
                    val durMs = currentDurProvider()

                    // Anchor progress fraction ONCE at gesture down so scrubbing never drifts while playing
                    val anchorFrac = if (durMs > 0L) (currentPosProvider().toFloat() / durMs.toFloat()).coerceIn(0f, 1f) else 0f
                    var totalDragX = 0f
                    var totalMove = 0f
                    var isScratching = false
                    var isSwiping = false
                    var pendingFrac = anchorFrac
                    var lastHapticStep = (pendingFrac * 24f).toInt()

                    while (true) {
                        val ev = awaitPointerEvent()
                        val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                        if (!ch.pressed) break
                        val delta = ch.positionChange()
                        totalMove += hypot(delta.x, delta.y)
                        totalDragX += delta.x

                        if (!isScratching && !isSwiping && totalMove > slop) {
                            if (insidePlatter && durMs > 0L) {
                                isScratching = true
                                IzemHaptics.tick(context)
                            } else {
                                isSwiping = true
                            }
                        }
                        if (isScratching) {
                            ch.consume()
                            val dragSpan = (stageSize.width * 0.65f).coerceAtLeast(180f)
                            pendingFrac = (anchorFrac + totalDragX / dragSpan).coerceIn(0f, 1f)
                            touchSpinOffsetDeg.floatValue = (totalDragX * 0.42f).coerceIn(-120f, 120f)
                            val step = (pendingFrac * 24f).toInt()
                            if (step != lastHapticStep) {
                                lastHapticStep = step
                                IzemHaptics.tick(context)
                            }
                        }
                    }

                    touchSpinOffsetDeg.floatValue = 0f
                    val heldMs = System.currentTimeMillis() - downTimeMs
                    if (isScratching) {
                        currentOnSeek(pendingFrac)
                    } else if (isSwiping) {
                        val action = RediscoverEngine.resolveCoverSwipeAction(totalDragX, 90f)
                        if (action == 1 && currentOnNextTrack != null) {
                            IzemHaptics.tick(context)
                            currentOnNextTrack?.invoke()
                        } else if (action == -1 && currentOnPrevTrack != null) {
                            IzemHaptics.tick(context)
                            currentOnPrevTrack?.invoke()
                        }
                    } else if (totalMove <= slop * 1.4f) {
                        val inspect = currentOnInspectEasel
                        if (heldMs >= longPressMs && inspect != null) {
                            IzemHaptics.click(context)
                            inspect()
                        } else if (currentOnDoubleTapFav != null && (downTimeMs - lastTapUpMs) in 40L..doubleTapMs) {
                            lastTapUpMs = 0L
                            IzemHaptics.click(context)
                            currentOnDoubleTapFav?.invoke()
                        } else {
                            lastTapUpMs = System.currentTimeMillis()
                            if (inspect != null && isPointInsideQuad(down.position.x, down.position.y, easelQuad)) {
                                IzemHaptics.tick(context)
                                inspect()
                            } else {
                                currentOnTogglePlay()
                            }
                        }
                    }
                }
            }
    ) {
        if (assets != null && stageSize.width > 0 && stageSize.height > 0) {
            // CAPA 1 + CAPA 2 + CAPA 3: Habitación cálida + Portada en caballete + Base/Tapa tocadiscos
            Canvas(modifier = Modifier.fillMaxSize()) {
                drawIntoCanvas { canvas ->
                    val nc = canvas.nativeCanvas

                    // Capa 1: room_back (vela roja, estantería, caballete vacío)
                    if (!assets.roomBackBmp.isRecycled) {
                        val hasSideMargins = roomRect.left > 1f || roomRect.left + roomRect.width < size.width - 1f
                        if (hasSideMargins) {
                            val bgCover = computeRoomCropRect(size.width, size.height, verticalBias = verticalBias)
                            val ambientPaint = Paint(bmpPaint).apply { alpha = 95 }
                            nc.drawBitmap(
                                assets.roomBackBmp,
                                null,
                                RectF(bgCover.left, bgCover.top, bgCover.left + bgCover.width, bgCover.top + bgCover.height),
                                ambientPaint
                            )
                        }
                        nc.drawBitmap(
                            assets.roomBackBmp,
                            null,
                            RectF(roomRect.left, roomRect.top, roomRect.left + roomRect.width, roomRect.top + roomRect.height),
                            bmpPaint
                        )
                        if (hasSideMargins) {
                            val featherPx = (roomRect.width * 0.10f).coerceAtLeast(18f)
                            val leftEdgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                shader = LinearGradient(
                                    roomRect.left, 0f, roomRect.left + featherPx, 0f,
                                    0xCC0E0906.toInt(), 0x000E0906,
                                    Shader.TileMode.CLAMP
                                )
                            }
                            nc.drawRect(roomRect.left, 0f, roomRect.left + featherPx, size.height, leftEdgePaint)
                            val rightX = roomRect.left + roomRect.width
                            val rightEdgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                shader = LinearGradient(
                                    rightX - featherPx, 0f, rightX, 0f,
                                    0x000E0906, 0xCC0E0906.toInt(),
                                    Shader.TileMode.CLAMP
                                )
                            }
                            nc.drawRect(rightX - featherPx, 0f, rightX, size.height, rightEdgePaint)
                        }
                    }

                    // Capa 2: Portada dinámica deformada en 4 puntos sobre el caballete trasero
                    val easelBmp = trackVisual.easelCoverBmp
                    if (easelBmp != null && !easelBmp.isRecycled) {
                        val srcPoly = floatArrayOf(
                            0f, 0f,
                            easelBmp.width.toFloat(), 0f,
                            easelBmp.width.toFloat(), easelBmp.height.toFloat(),
                            0f, easelBmp.height.toFloat()
                        )
                        if (polyMatrix.setPolyToPoly(srcPoly, 0, easelQuad, 0, 4)) {
                            val quadPath = AndroidPath().apply {
                                moveTo(easelQuad[0], easelQuad[1])
                                lineTo(easelQuad[2], easelQuad[3])
                                lineTo(easelQuad[4], easelQuad[5])
                                lineTo(easelQuad[6], easelQuad[7])
                                close()
                            }
                            // Sombra proyectada sobre el listón inferior del caballete
                            val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                                color = 0x70110803.toInt()
                            }
                            nc.save()
                            nc.translate(2f, 5f)
                            nc.drawPath(quadPath, shadowPaint)
                            nc.restore()

                            nc.save()
                            nc.clipPath(quadPath)
                            nc.drawBitmap(easelBmp, polyMatrix, bmpPaint)
                            nc.restore()
                        }
                    }

                    // Capa 3: turntable_foreground con tapa de metacrilato translúcida y chasis
                    if (!assets.turntableFgBmp.isRecycled) {
                        nc.drawBitmap(
                            assets.turntableFgBmp,
                            null,
                            RectF(fgRect.left, fgRect.top, fgRect.left + fgRect.width, fgRect.top + fgRect.height),
                            bmpPaint
                        )
                    }
                }
            }

            // CAPA 4 (Única animación continua a 60–120 FPS): Vinilo + Galleta sin texto en perspectiva GPU
            val discSizePx = platterProj.diameterPx.roundToInt().coerceAtLeast(32)
            Box(
                modifier = Modifier
                    .offset {
                        IntOffset(
                            (platterProj.centerX - discSizePx * 0.5f).roundToInt(),
                            (platterProj.centerY - discSizePx * 0.5f).roundToInt()
                        )
                    }
                    .size(
                        width = with(androidx.compose.ui.platform.LocalDensity.current) { discSizePx.toDp() },
                        height = with(androidx.compose.ui.platform.LocalDensity.current) { discSizePx.toDp() }
                    )
                    .graphicsLayer {
                        scaleY = platterProj.scaleY
                        rotationZ = platterProj.tiltDeg
                    },
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            rotationZ = (platterAngleState.floatValue + touchSpinOffsetDeg.floatValue) % 360f
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        bitmap = assets.vinylDiscImg,
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        filterQuality = FilterQuality.High,
                        modifier = Modifier.fillMaxSize()
                    )
                    val labelImg = trackVisual.labelCoverImg
                    if (labelImg != null) {
                        Image(
                            bitmap = labelImg,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            filterQuality = FilterQuality.High,
                            modifier = Modifier
                                .fillMaxSize(ANALOG_VINYL_LABEL_RATIO)
                                .clip(CircleShape)
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxSize(ANALOG_VINYL_LABEL_RATIO)
                                .clip(CircleShape)
                                .background(trackVisual.palette.vibrantAccent)
                        )
                    }
                }
            }

            // CAPA 5: Brazo articulado + husillo cromado + llama viva de vela + lámpara nocturna + lluvia bokeh + motas cálidas + grano 35mm
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .drawWithCache {
                        val grainShader = if (!assets.grainTileBmp.isRecycled) {
                            BitmapShader(assets.grainTileBmp, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT)
                        } else null
                        val grainPaint = Paint().apply {
                            shader = grainShader
                            alpha = (ANALOG_FILM_GRAIN_ALPHA * 255f).roundToInt().coerceIn(4, 24)
                        }
                        val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            shader = SweepGradient(
                                platterProj.centerX,
                                platterProj.centerY,
                                intArrayOf(
                                    0x00FFFFFF,
                                    0x2CFFD7A3,
                                    0x00FFFFFF,
                                    0x1EFFF3E0,
                                    0x00FFFFFF
                                ),
                                floatArrayOf(0.06f, 0.22f, 0.40f, 0.72f, 0.90f)
                            )
                        }
                        val candleX = roomRect.left + ANALOG_CANDLE_FLAME_X * roomRect.width
                        val candleY = roomRect.top + ANALOG_CANDLE_FLAME_Y * roomRect.height
                        val candleRadius = (roomRect.width * 0.44f).coerceAtLeast(80f)
                        candleGlowPaint.shader = RadialGradient(
                            candleX,
                            candleY,
                            candleRadius,
                            intArrayOf(0x88FF9E44.toInt(), 0x36FF7B24.toInt(), 0x00000000),
                            floatArrayOf(0f, 0.45f, 1f),
                            Shader.TileMode.CLAMP
                        )

                        val lampCenterX = (candleX + platterProj.centerX) * 0.48f
                        val lampCenterY = (candleY + platterProj.centerY) * 0.48f
                        val lampRadius = (maxOf(size.width, size.height) * 0.65f).coerceAtLeast(160f)
                        lampPoolPaint.shader = RadialGradient(
                            lampCenterX,
                            lampCenterY,
                            lampRadius,
                            intArrayOf(0x66FFAE5E, 0x26FF8833, 0x00000000),
                            floatArrayOf(0f, 0.50f, 1f),
                            Shader.TileMode.CLAMP
                        )
                        darkMaskPaint.shader = RadialGradient(
                            lampCenterX,
                            lampCenterY,
                            lampRadius * 1.15f,
                            intArrayOf(0x00000000, 0x7A050302, 0xCE030201.toInt()),
                            floatArrayOf(0.28f, 0.72f, 1f),
                            Shader.TileMode.CLAMP
                        )

                        val spW = (platterProj.diameterPx * 0.016f).coerceIn(2.5f, 5.5f)
                        val spH = spW * 2.1f
                        val spBody = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            shader = LinearGradient(
                                platterProj.spindleX - spW,
                                platterProj.spindleY,
                                platterProj.spindleX + spW,
                                platterProj.spindleY,
                                intArrayOf(0xFF4B4F57.toInt(), 0xFFF3F4F6.toInt(), 0xFF6B7280.toInt()),
                                null,
                                Shader.TileMode.CLAMP
                            )
                        }

                        val armPivotX = fgRect.left + ANALOG_TONEARM_PIVOT_X * fgRect.width
                        val armPivotY = fgRect.top + ANALOG_TONEARM_PIVOT_Y * fgRect.height

                        onDrawBehind {
                            val clockSec = ambientClockSec.floatValue
                            val flicker = if (reduceMotionState) 1f else computeCandleFlickerFactor(clockSec)
                            val curLamp = lampFactor
                            val armDeg = tonearmAngleDeg

                            drawIntoCanvas { canvas ->
                                val nc = canvas.nativeCanvas
                                val rx = platterProj.diameterPx * 0.5f
                                val ry = rx * platterProj.scaleY

                                // Oscurecimiento nocturno + cono cálido de lámpara sobre habitación y plato
                                if (curLamp > 0.01f) {
                                    darkMaskPaint.alpha = (curLamp * 235f).roundToInt().coerceIn(0, 245)
                                    nc.drawRect(0f, 0f, size.width, size.height, darkMaskPaint)

                                    lampPoolPaint.alpha = (curLamp * (175f + 42f * flicker)).roundToInt().coerceIn(0, 255)
                                    nc.drawRect(0f, 0f, size.width, size.height, lampPoolPaint)
                                }

                                // Resplandor vivo de la vela roja izquierda
                                candleGlowPaint.alpha = ((110f + curLamp * 115f) * flicker).roundToInt().coerceIn(40, 255)
                                nc.drawCircle(candleX, candleY, candleRadius, candleGlowPaint)

                                // Gotas sutiles de lluvia nocturna bokeh en el tercio superior oscuro
                                if (rainState && !reduceMotionState) {
                                    rainStreakPaint.strokeWidth = 1.6f
                                    val bandH = (roomRect.top + roomRect.height * 0.42f).coerceAtLeast(size.height * 0.28f)
                                    for (d in 0 until 16) {
                                        val baseX = rainSeeds[d * 3] * size.width
                                        val phase = rainSeeds[d * 3 + 1]
                                        val speed = rainSeeds[d * 3 + 2]
                                        val tY = (phase + clockSec * speed * 0.24f) % 1f
                                        val yPos = tY * bandH
                                        val xPos = baseX - tY * 18f
                                        rainStreakPaint.color = 0xFFFFFFFF.toInt()
                                        rainStreakPaint.alpha = ((1f - tY) * (20 + (curLamp * 16).toInt())).toInt().coerceIn(6, 40)
                                        nc.drawLine(xPos, yPos, xPos - 4f, yPos + 14f, rainStreakPaint)
                                    }
                                }

                                // Reflejo cálido estacionario de la vela sobre los surcos (NO gira con el disco)
                                sheenPaint.alpha = (180 + (curLamp * 65f * flicker).toInt()).coerceIn(140, 255)
                                nc.save()
                                nc.rotate(platterProj.tiltDeg, platterProj.centerX, platterProj.centerY)
                                nc.drawOval(
                                    RectF(
                                        platterProj.centerX - rx * 0.96f,
                                        platterProj.centerY - ry * 0.96f,
                                        platterProj.centerX + rx * 0.96f,
                                        platterProj.centerY + ry * 0.96f
                                    ),
                                    sheenPaint
                                )
                                nc.restore()

                                // Brazo fonocaptor articulado alrededor del cardán derecho
                                if (!assets.tonearmOverlayBmp.isRecycled) {
                                    nc.save()
                                    nc.rotate(armDeg, armPivotX, armPivotY)
                                    nc.drawBitmap(
                                        assets.tonearmOverlayBmp,
                                        null,
                                        RectF(fgRect.left, fgRect.top, fgRect.left + fgRect.width, fgRect.top + fgRect.height),
                                        bmpPaint
                                    )
                                    nc.restore()
                                }

                                // Spindle central cromado fijo
                                nc.drawRoundRect(
                                    RectF(
                                        platterProj.spindleX - spW,
                                        platterProj.spindleY - spH * 0.35f,
                                        platterProj.spindleX + spW,
                                        platterProj.spindleY + spH * 0.65f
                                    ),
                                    spW,
                                    spW,
                                    spBody
                                )

                                // Motas doradas flotando suavemente dentro de la luz de lámpara
                                if (curLamp > 0.15f && !reduceMotionState) {
                                    dustPaint.color = 0xFFFFD8A8.toInt()
                                    for (m in 0 until 14) {
                                        val bIdx = m * 4
                                        val spd = dustSeeds[bIdx + 2]
                                        val rad = dustSeeds[bIdx + 3]
                                        val px = ((dustSeeds[bIdx] + sin(clockSec * 0.25f * spd + m) * 0.045f) * size.width)
                                        val py = (((dustSeeds[bIdx + 1] - clockSec * 0.015f * spd) % 1f + 1f) % 1f) * size.height * 0.72f
                                        dustPaint.alpha = (curLamp * flicker * (28f + 24f * sin(clockSec * 1.4f + m))).roundToInt().coerceIn(8, 72)
                                        nc.drawCircle(px, py, rad, dustPaint)
                                    }
                                }

                                // Textura sutil de grano 35mm (alpha = 0.04f)
                                if (grainShader != null) {
                                    nc.drawRect(0f, 0f, size.width, size.height, grainPaint)
                                }
                            }
                        }
                    }
            ) {}
        }
    }
}

/**
 * Escena Analógica Nocturna 2.5D en modo Vertical (Portrait) con controles translúcidos y
 * letras limpias flotando sobre el frente oscuro del vinilo.
 */
@Composable
fun AnalogRoomPortraitPlayer(
    trackUri: String?,
    albumArtUrl: String?,
    trackTitle: String,
    trackArtist: String,
    trackYear: String,
    trackFormat: String,
    trackBitDepth: Int,
    trackSampleRateHz: Int,
    isPlaying: Boolean,
    isVisible: Boolean,
    isLyricsVisible: Boolean,
    lyricsContent: (@Composable () -> Unit)?,
    positionProvider: () -> Long,
    durationProvider: () -> Long,
    accentColor: Color,
    isFavorite: Boolean,
    isShuffleEnabled: Boolean,
    isRepeatOne: Boolean,
    reduceMotion: Boolean,
    fontFamily: FontFamily,
    onTogglePlay: () -> Unit,
    onPreviousTrack: () -> Unit,
    onNextTrack: () -> Unit,
    onSeekTo: (Float) -> Unit,
    onToggleFavorite: () -> Unit,
    onToggleShuffle: () -> Unit,
    onToggleRepeat: () -> Unit,
    onToggleLyrics: () -> Unit,
    warmLampMode: Boolean = false,
    lampIntensity: Float = 0.85f,
    rainAmbienceEnabled: Boolean = false,
    sleepFadeProgress: Float = 0f,
    onInspectEaselCover: (() -> Unit)? = null,
    onCaptureSnapshot: (() -> Unit)? = null,
    onOpenCastToTv: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val resolvedArt = rememberResolvedAlbumArt(albumArtUrl, trackUri)
    val assets = rememberAnalogRoomAssets(context)
    val trackVisual = rememberCachedAnalogTrackVisuals(
        context = context,
        trackKey = trackUri ?: trackTitle,
        albumArtUri = resolvedArt
    )
    val warmAccent by animateColorAsState(
        targetValue = lerp(trackVisual.palette.vibrantAccent, Color(0xFFFFC978), 0.38f),
        animationSpec = tween(500, easing = FastOutSlowInEasing),
        label = "AnalogPortraitAccent"
    )
    val atmosphereBottom by animateColorAsState(
        targetValue = lerp(Color(0xFF100A06), trackVisual.palette.deepAtmosphere, 0.62f),
        animationSpec = tween(600, easing = FastOutSlowInEasing),
        label = "AnalogPortraitMeltBottom"
    )
    val qualitySubtitle = remember(trackArtist, trackYear, trackFormat, trackBitDepth, trackSampleRateHz) {
        buildAnalogQualitySubtitle(trackArtist, trackYear, trackFormat, trackBitDepth, trackSampleRateHz)
    }

    val portraitBackdrop = rememberLayerBackdrop {
        drawRect(atmosphereBottom)
        drawContent()
    }
    var showHeartBurst by remember { mutableStateOf(false) }
    LaunchedEffect(showHeartBurst) {
        if (showHeartBurst) {
            kotlinx.coroutines.delay(650L)
            showHeartBurst = false
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(atmosphereBottom)
    ) {
        // Capa base registrada para refracción True Liquid Glass (estilo Apple Music Melt)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .layerBackdrop(portraitBackdrop)
                .background(atmosphereBottom)
        ) {
            // Escena fotográfica 2.5D encuadrada arriba/centro para ver caballete + vela + vinilo completos
            AnalogRoomTurntableCanvas(
                assets = assets,
                trackVisual = trackVisual,
                isPlaying = isPlaying,
                isVisible = isVisible,
                verticalBias = 0.50f,
                reduceMotion = reduceMotion,
                warmLampMode = warmLampMode,
                lampIntensity = lampIntensity,
                rainAmbienceEnabled = rainAmbienceEnabled,
                sleepFadeProgress = sleepFadeProgress,
                positionProvider = positionProvider,
                durationProvider = durationProvider,
                onSeekTo = onSeekTo,
                onTogglePlay = {
                    IzemHaptics.click(context)
                    onTogglePlay()
                },
                onPreviousTrack = onPreviousTrack,
                onNextTrack = onNextTrack,
                onDoubleTapFavorite = {
                    onToggleFavorite()
                    showHeartBurst = true
                },
                onInspectEaselCover = onInspectEaselCover,
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(0.74f)
                    .align(Alignment.TopCenter)
            )

            // Fusión atmosférica continua sin cortes duros (Apple Music Melt + baño de luz cálida)
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.0f to Color(0x88090604),
                            0.18f to Color.Transparent,
                            0.46f to Color.Transparent,
                            0.60f to atmosphereBottom.copy(alpha = 0.52f),
                            0.74f to atmosphereBottom.copy(alpha = 0.94f),
                            1.0f to atmosphereBottom
                        )
                    )
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(280.dp)
                    .align(Alignment.BottomCenter)
                    .background(
                        Brush.radialGradient(
                            colors = listOf(warmAccent.copy(alpha = 0.24f), Color.Transparent),
                            center = Offset(480f, 180f),
                            radius = 640f
                        )
                    )
            )
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
        ) {
            // Espacio para el chrome superior flotante
            Spacer(modifier = Modifier.height(50.dp))

            // Zona central despejada: todos los gestos (toque, caballete, plato, swipe, doble toque, long-press)
            // se manejan en AnalogRoomTurntableCanvas sin bloquearse entre hermanos
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center
            ) {
                androidx.compose.animation.AnimatedVisibility(
                    visible = showHeartBurst,
                    enter = fadeIn(tween(150)),
                    exit = fadeOut(tween(420))
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Favorite,
                        contentDescription = null,
                        tint = Color(0xFFFF4D6D),
                        modifier = Modifier.size(72.dp)
                    )
                }
            }

            // Consola inferior en True Liquid Glass fundida sobre la luz cálida de la portada
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 10.dp)
                    .shadow(24.dp, ContinuousSquircle(28.dp), spotColor = Color.Black.copy(alpha = 0.45f))
                    .izemRealBackdropGlass(
                        backdrop = portraitBackdrop,
                        shape = ContinuousSquircle(28.dp),
                        tintColor = warmAccent,
                        isLightTheme = false,
                        surfaceAlpha = 0.36f,
                        blurDp = 18.dp,
                        refractionHeightDp = 20.dp,
                        refractionAmountDp = 26.dp
                    )
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Título con Corazón (Favorito) a la derecha + subtítulo completo sin truncar debajo
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            text = trackTitle.ifBlank { izemStr(R.string.player_no_playback) },
                            color = Color(0xFFFFF8EE),
                            fontFamily = FontFamily.SansSerif,
                            fontSize = 19.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(
                                    if (isFavorite) Color(0xFFE11D48).copy(alpha = 0.18f)
                                    else Color.White.copy(alpha = 0.08f)
                                )
                                .appleSpringInteractive(enabled = !reduceMotion) {
                                    IzemHaptics.click(context)
                                    onToggleFavorite()
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                contentDescription = stringResource(R.string.action_favorite),
                                tint = if (isFavorite) Color(0xFFFF4D6D) else Color(0xFFFFF2DF),
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    Text(
                        text = qualitySubtitle,
                        color = Color(0xFFE9D7C0),
                        fontFamily = FontFamily.SansSerif,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Normal,
                        letterSpacing = 0.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                Glowing3dProgressBar(
                    positionProvider = positionProvider,
                    durationProvider = durationProvider,
                    glowAccent = warmAccent,
                    primaryInk = Color(0xFFFFF8EE),
                    secondaryInk = Color(0xFFDCC7AE),
                    sfProFont = FontFamily.SansSerif,
                    onSeekTo = onSeekTo
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    AnalogControlBtn(
                        active = isShuffleEnabled,
                        activeColor = warmAccent,
                        idleColor = Color(0xFFDCC7AE),
                        onClick = {
                            IzemHaptics.tick(context)
                            onToggleShuffle()
                        }
                    ) { tint ->
                        Icon(Icons.Rounded.Shuffle, "Aleatorio", tint = tint, modifier = Modifier.size(19.dp))
                    }

                    AnalogControlBtn(
                        active = false,
                        activeColor = warmAccent,
                        idleColor = Color(0xFFFFF8EE),
                        onClick = {
                            IzemHaptics.tick(context)
                            onPreviousTrack()
                        }
                    ) { tint ->
                        Icon(Icons.Rounded.SkipPrevious, "Anterior", tint = tint, modifier = Modifier.size(28.dp))
                    }

                    Box(
                        modifier = Modifier
                            .size(58.dp)
                            .shadow(14.dp, CircleShape, spotColor = warmAccent.copy(alpha = 0.50f))
                            .clip(CircleShape)
                            .background(Color(0xF0FFF6EA))
                            .appleSpringInteractive(enabled = !reduceMotion) {
                                IzemHaptics.click(context)
                                onTogglePlay()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (isPlaying) "Pausar" else "Reproducir",
                            tint = Color(0xFF1A120C),
                            modifier = Modifier.size(30.dp)
                        )
                    }

                    AnalogControlBtn(
                        active = false,
                        activeColor = warmAccent,
                        idleColor = Color(0xFFFFF8EE),
                        onClick = {
                            IzemHaptics.tick(context)
                            onNextTrack()
                        }
                    ) { tint ->
                        Icon(Icons.Rounded.SkipNext, "Siguiente", tint = tint, modifier = Modifier.size(28.dp))
                    }

                    AnalogControlBtn(
                        active = isRepeatOne,
                        activeColor = warmAccent,
                        idleColor = Color(0xFFDCC7AE),
                        onClick = {
                            IzemHaptics.tick(context)
                            onToggleRepeat()
                        }
                    ) { tint ->
                        Icon(
                            imageVector = if (isRepeatOne) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                            contentDescription = stringResource(R.string.action_repeat),
                            tint = tint,
                            modifier = Modifier.size(19.dp)
                        )
                    }
                }
            }

            // Barra flotante Liquid Glass dedicada para Letras, Captura y Cast to TV
            Row(
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .padding(bottom = 10.dp)
                    .shadow(16.dp, CircleShape, spotColor = Color.Black.copy(alpha = 0.38f))
                    .izemRealBackdropGlass(
                        backdrop = portraitBackdrop,
                        shape = CircleShape,
                        tintColor = warmAccent,
                        isLightTheme = false,
                        surfaceAlpha = 0.32f,
                        blurDp = 18.dp,
                        refractionHeightDp = 14.dp,
                        refractionAmountDp = 20.dp
                    )
                    .border(0.75.dp, Color.White.copy(alpha = 0.16f), CircleShape)
                    .padding(horizontal = 10.dp, vertical = 5.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                GlassUtilityPillButton(
                    icon = Icons.Rounded.Lyrics,
                    label = izemStr(R.string.player_utility_lyrics),
                    active = isLyricsVisible,
                    activeColor = warmAccent,
                    onClick = {
                        IzemHaptics.tick(context)
                        onToggleLyrics()
                    }
                )
                if (onCaptureSnapshot != null) {
                    GlassUtilityPillButton(
                        icon = Icons.Rounded.PhotoCamera,
                        label = izemStr(R.string.player_utility_capture),
                        active = false,
                        activeColor = warmAccent,
                        onClick = {
                            IzemHaptics.tick(context)
                            onCaptureSnapshot()
                        }
                    )
                }
                if (onOpenCastToTv != null) {
                    GlassUtilityPillButton(
                        icon = Icons.Rounded.Cast,
                        label = izemStr(R.string.player_utility_tv),
                        active = false,
                        activeColor = warmAccent,
                        onClick = {
                            IzemHaptics.tick(context)
                            onOpenCastToTv()
                        }
                    )
                }
            }
        }

        // Overlay de LETRAS A PANTALLA COMPLETA con portada fuertemente desenfocada
        IzemFullScreenLyricsOverlay(
            visible = isLyricsVisible && lyricsContent != null,
            artworkModel = resolvedArt,
            trackTitle = trackTitle,
            trackArtist = trackArtist,
            warmAccent = warmAccent,
            isPlaying = isPlaying,
            positionProvider = positionProvider,
            durationProvider = durationProvider,
            onSeekTo = onSeekTo,
            onTogglePlay = onTogglePlay,
            onCaptureSnapshot = onCaptureSnapshot,
            onClose = onToggleLyrics,
            lyricsContent = lyricsContent
        )
    }
}

/**
 * Escena Analógica Nocturna 2.5D en modo Horizontal (Landscape) con barra lateral Liquid Glass,
 * metadatos + siguiente pista + controles a la izquierda y habitación/tocadiscos 2.5D a la derecha.
 */
@Composable
fun AnalogRoomLandscapePlayer(
    currentTrack: TrackEntity?,
    albumArtUrl: String?,
    trackTitle: String,
    trackArtist: String,
    trackYear: String,
    trackFormat: String,
    trackBitDepth: Int,
    trackSampleRateHz: Int,
    isPlaying: Boolean,
    isVisible: Boolean,
    isLyricsVisible: Boolean,
    lyricsContent: (@Composable () -> Unit)?,
    positionProvider: () -> Long,
    durationProvider: () -> Long,
    isFavorite: Boolean,
    isShuffleEnabled: Boolean,
    isRepeatOne: Boolean,
    upcomingQueue: List<TrackEntity>,
    sfProFont: FontFamily,
    onTogglePlay: () -> Unit,
    onPreviousTrack: () -> Unit,
    onNextTrack: () -> Unit,
    onSeekTo: (Float) -> Unit,
    onToggleFavorite: () -> Unit,
    onToggleShuffle: () -> Unit,
    onToggleRepeat: () -> Unit,
    onToggleLyrics: () -> Unit,
    onPlayQueueTrack: (TrackEntity) -> Unit,
    onNavigateSection: (NavSection) -> Unit,
    warmLampMode: Boolean = false,
    lampIntensity: Float = 0.85f,
    rainAmbienceEnabled: Boolean = false,
    sleepFadeProgress: Float = 0f,
    onInspectEaselCover: (() -> Unit)? = null,
    onCaptureSnapshot: (() -> Unit)? = null,
    onOpenCastToTv: (() -> Unit)? = null,
    onMinimize: (() -> Unit)? = null,
    onSwitchToCoverMode: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val colors = IzemTheme.colors
    val reduceMotion = rememberSystemReduceMotion()
    val effectiveAlbumArt = rememberResolvedAlbumArt(albumArtUrl, currentTrack?.uri)
    val assets = rememberAnalogRoomAssets(context)
    val trackVisual = rememberCachedAnalogTrackVisuals(
        context = context,
        trackKey = currentTrack?.uri ?: trackTitle,
        albumArtUri = effectiveAlbumArt
    )

    val animSpec = remember { tween<Color>(500, easing = FastOutSlowInEasing) }
    val warmAccent by animateColorAsState(
        targetValue = lerp(trackVisual.palette.vibrantAccent, Color(0xFFFFC978), 0.34f),
        animationSpec = animSpec,
        label = "AnalogLandAccent"
    )
    val bgTop by animateColorAsState(
        targetValue = lerp(Color(0xFF140D09), trackVisual.palette.deepAtmosphere, 0.42f),
        animationSpec = animSpec,
        label = "AnalogLandBgTop"
    )
    val bgBottom by animateColorAsState(
        targetValue = Color(0xFF0A0705),
        animationSpec = animSpec,
        label = "AnalogLandBgBottom"
    )
    val railPalette = remember(warmAccent) { computeWcagRailPalette(warmAccent, isDark = true) }
    val qualitySubtitle = remember(trackArtist, trackYear, trackFormat, trackBitDepth, trackSampleRateHz) {
        buildAnalogQualitySubtitle(trackArtist, trackYear, trackFormat, trackBitDepth, trackSampleRateHz)
    }
    val nextTrack = upcomingQueue.firstOrNull()

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(bgTop, bgBottom)))
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .displayCutoutPadding()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // COLUMNA IZQUIERDA (~44%): Rail Liquid Glass + Título/Calidad + Siguiente pista + Controles
            Row(
                modifier = Modifier
                    .weight(0.44f)
                    .fillMaxHeight(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val railGlassShape = remember { ContinuousSquircle(26.dp) }
                Column(
                    modifier = Modifier
                        .width(56.dp)
                        .fillMaxHeight()
                        .shadow(16.dp, railGlassShape, spotColor = Color.Black.copy(alpha = 0.45f))
                        .clip(railGlassShape)
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    lerp(railPalette.containerTint, Color.White, 0.14f).copy(alpha = 0.80f),
                                    railPalette.containerBottomTint.copy(alpha = 0.72f)
                                )
                            )
                        )
                        .border(0.9.dp, Color.White.copy(alpha = 0.30f), railGlassShape)
                        .padding(vertical = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Sidebar3dIconItem(
                            icon = Icons.Rounded.Home,
                            label = "Inicio",
                            ink = Color(0xFFFFF6EA),
                            onClick = { onNavigateSection(NavSection.HOME) }
                        )
                        Sidebar3dIconItem(
                            icon = Icons.Rounded.LibraryMusic,
                            label = stringResource(R.string.turntable_music_label),
                            ink = Color(0xFFFFF6EA),
                            onClick = { onNavigateSection(NavSection.TRACKS) }
                        )
                        Sidebar3dIconItem(
                            icon = Icons.Rounded.Settings,
                            label = "Ajustes",
                            ink = Color(0xFFFFF6EA),
                            onClick = { onNavigateSection(NavSection.SETTINGS) }
                        )
                    }
                    Sidebar3dIconItem(
                        icon = Icons.Rounded.Lyrics,
                        label = "Letras",
                        ink = if (isLyricsVisible) warmAccent else Color(0xFFFFF6EA),
                        onClick = onToggleLyrics
                    )
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    verticalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = trackTitle.ifBlank { stringResource(R.string.player_no_playback) },
                            color = Color(0xFFFFF6EA),
                            fontFamily = sfProFont,
                            fontSize = 20.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = (-0.4).sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = qualitySubtitle,
                            color = Color(0xFFDCC6AA),
                            fontFamily = sfProFont,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    // Miniaturización limpia de Siguiente pista (solo si existe)
                    if (nextTrack != null) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(ContinuousSquircle(16.dp))
                                .background(Color(0x881A120D))
                                .border(0.75.dp, Color(0x2EFFDFBA), ContinuousSquircle(16.dp))
                                .clickable {
                                    IzemHaptics.tick(context)
                                    onPlayQueueTrack(nextTrack)
                                }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(38.dp)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color(0xFF231811)),
                                contentAlignment = Alignment.Center
                            ) {
                                if (nextTrack.albumArtPath != null) {
                                    AsyncImage(
                                        model = nextTrack.albumArtPath,
                                        contentDescription = nextTrack.title,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                } else {
                                    Icon(Icons.Rounded.Album, null, tint = Color(0xFFDCC6AA), modifier = Modifier.size(18.dp))
                                }
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.action_next),
                                    color = warmAccent,
                                    fontFamily = sfProFont,
                                    fontSize = 10.5.sp,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "${nextTrack.title} · ${nextTrack.artist}",
                                    color = Color(0xFFF6ECE0),
                                    fontFamily = sfProFont,
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Medium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                                contentDescription = null,
                                tint = Color(0xFFDCC6AA),
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }

                    // Tarjeta flotante translúcida inferior con progreso (`tnum`) y controles
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(ContinuousSquircle(20.dp))
                            .background(Color(0xBA16100B))
                            .border(0.85.dp, Color(0x38FFDFBA), ContinuousSquircle(20.dp))
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Glowing3dProgressBar(
                            positionProvider = positionProvider,
                            durationProvider = durationProvider,
                            glowAccent = warmAccent,
                            primaryInk = Color(0xFFFFF6EA),
                            secondaryInk = Color(0xFFD8C2A8),
                            sfProFont = sfProFont,
                            onSeekTo = onSeekTo
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            AnalogControlBtn(isShuffleEnabled, warmAccent, Color(0xFFD8C2A8), onClick = {
                                IzemHaptics.tick(context); onToggleShuffle()
                            }) { Icon(Icons.Rounded.Shuffle, "Aleatorio", tint = it, modifier = Modifier.size(18.dp)) }

                            AnalogControlBtn(false, warmAccent, Color(0xFFFFF6EA), onClick = {
                                IzemHaptics.tick(context); onPreviousTrack()
                            }) { Icon(Icons.Rounded.SkipPrevious, "Anterior", tint = it, modifier = Modifier.size(22.dp)) }

                            Box(
                                modifier = Modifier
                                    .size(48.dp)
                                    .shadow(8.dp, CircleShape, spotColor = warmAccent.copy(alpha = 0.50f))
                                    .clip(CircleShape)
                                    .background(Color(0xFFFFF4E3))
                                    .appleSpringInteractive(enabled = !reduceMotion) {
                                        IzemHaptics.click(context)
                                        onTogglePlay()
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                    contentDescription = if (isPlaying) "Pausar" else "Reproducir",
                                    tint = Color(0xFF1A120C),
                                    modifier = Modifier.size(24.dp)
                                )
                            }

                            AnalogControlBtn(false, warmAccent, Color(0xFFFFF6EA), onClick = {
                                IzemHaptics.tick(context); onNextTrack()
                            }) { Icon(Icons.Rounded.SkipNext, "Siguiente", tint = it, modifier = Modifier.size(22.dp)) }

                            AnalogControlBtn(isRepeatOne, warmAccent, Color(0xFFD8C2A8), onClick = {
                                IzemHaptics.tick(context); onToggleRepeat()
                            }) {
                                Icon(
                                    imageVector = if (isRepeatOne) Icons.Rounded.RepeatOne else Icons.Rounded.Repeat,
                                    contentDescription = stringResource(R.string.action_repeat),
                                    tint = it,
                                    modifier = Modifier.size(18.dp)
                                )
                            }

                            AnalogControlBtn(isFavorite, Color(0xFFE11D48), Color(0xFFD8C2A8), onClick = {
                                IzemHaptics.click(context); onToggleFavorite()
                            }) {
                                Icon(
                                    imageVector = if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                    contentDescription = stringResource(R.string.action_favorite),
                                    tint = it,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }

            // COLUMNA DERECHA (~56%): Habitación cálida + caballete + vinilo 2.5D + controles flotantes
            Box(
                modifier = Modifier
                    .weight(0.56f)
                    .fillMaxHeight()
                    .clip(ContinuousSquircle(24.dp))
                    .border(0.75.dp, Color(0x28FFDFBA), ContinuousSquircle(24.dp))
            ) {
                AnalogRoomTurntableCanvas(
                    assets = assets,
                    trackVisual = trackVisual,
                    isPlaying = isPlaying,
                    isVisible = isVisible,
                    verticalBias = 0.56f,
                    reduceMotion = reduceMotion,
                    warmLampMode = warmLampMode,
                    lampIntensity = lampIntensity,
                    rainAmbienceEnabled = rainAmbienceEnabled,
                    sleepFadeProgress = sleepFadeProgress,
                    positionProvider = positionProvider,
                    durationProvider = durationProvider,
                    onSeekTo = onSeekTo,
                    onTogglePlay = {
                        IzemHaptics.click(context)
                        onTogglePlay()
                    },
                    onPreviousTrack = onPreviousTrack,
                    onNextTrack = onNextTrack,
                    onDoubleTapFavorite = onToggleFavorite,
                    onInspectEaselCover = onInspectEaselCover,
                    modifier = Modifier.fillMaxSize()
                )

                // Fundido lateral suave hacia la columna izquierda + borde inferior
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.horizontalGradient(
                                0.0f to bgTop.copy(alpha = 0.45f),
                                0.14f to Color.Transparent
                            )
                        )
                )

                if (onMinimize != null || onSwitchToCoverMode != null) {
                    Row(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(10.dp)
                            .clip(CircleShape)
                            .background(Color(0x9E140E09))
                            .border(0.75.dp, Color(0x42FFDFBA), CircleShape)
                            .padding(horizontal = 4.dp, vertical = 3.dp),
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (onSwitchToCoverMode != null) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .clickable {
                                        IzemHaptics.tick(context)
                                        onSwitchToCoverMode()
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Album,
                                    contentDescription = izemStr(R.string.player_mode_cover),
                                    tint = Color(0xFFFFF6EA),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                        if (onMinimize != null) {
                            Box(
                                modifier = Modifier
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .clickable {
                                        IzemHaptics.tick(context)
                                        onMinimize()
                                    },
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.KeyboardArrowDown,
                                    contentDescription = stringResource(R.string.player_minimize),
                                    tint = Color(0xFFFFF6EA),
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                    }
                }
            }
        }

        // Overlay de LETRAS A PANTALLA COMPLETA también en horizontal
        IzemFullScreenLyricsOverlay(
            visible = isLyricsVisible && lyricsContent != null,
            artworkModel = effectiveAlbumArt,
            trackTitle = trackTitle,
            trackArtist = trackArtist,
            warmAccent = warmAccent,
            isPlaying = isPlaying,
            positionProvider = positionProvider,
            durationProvider = durationProvider,
            onSeekTo = onSeekTo,
            onTogglePlay = onTogglePlay,
            onCaptureSnapshot = onCaptureSnapshot,
            onClose = onToggleLyrics,
            lyricsContent = lyricsContent
        )
    }
}

@Composable
private fun GlassUtilityPillButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    active: Boolean,
    activeColor: Color,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .height(36.dp)
            .clip(CircleShape)
            .background(if (active) activeColor.copy(alpha = 0.28f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = label,
            tint = if (active) activeColor else Color(0xFFFFF2DF),
            modifier = Modifier.size(16.dp)
        )
        Text(
            text = label,
            color = if (active) activeColor else Color(0xFFFFF2DF),
            fontFamily = FontFamily.SansSerif,
            fontSize = 11.5.sp,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
            letterSpacing = 0.sp,
            maxLines = 1
        )
    }
}

@Composable
private fun IzemFullScreenLyricsOverlay(
    visible: Boolean,
    artworkModel: String?,
    trackTitle: String,
    trackArtist: String,
    warmAccent: Color,
    isPlaying: Boolean,
    positionProvider: () -> Long,
    durationProvider: () -> Long,
    onSeekTo: (Float) -> Unit,
    onTogglePlay: () -> Unit,
    onCaptureSnapshot: (() -> Unit)?,
    onClose: () -> Unit,
    lyricsContent: (@Composable () -> Unit)?
) {
    val context = LocalContext.current
    AnimatedVisibility(
        visible = visible && lyricsContent != null,
        enter = fadeIn(tween(260)),
        exit = fadeOut(tween(200)),
        modifier = Modifier.fillMaxSize()
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF0E0906))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null
                ) {}
        ) {
            if (!artworkModel.isNullOrBlank()) {
                coil.compose.AsyncImage(
                    model = artworkModel,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxSize()
                        .blur(42.dp)
                        .graphicsLayer { alpha = 0.58f }
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0.0f to Color(0xB8090604),
                            0.35f to Color(0x9E090604),
                            1.0f to Color(0xDC090604)
                        )
                    )
            )
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(horizontal = 18.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (!artworkModel.isNullOrBlank()) {
                        coil.compose.AsyncImage(
                            model = artworkModel,
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(42.dp)
                                .clip(ContinuousSquircle(10.dp))
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = trackTitle.ifBlank { "Letras" },
                            color = Color(0xFFFFF8EE),
                            fontFamily = FontFamily.SansSerif,
                            fontSize = 15.5.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 0.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = trackArtist.ifBlank { "IZEM" },
                            color = Color(0xFFDCC7AE),
                            fontFamily = FontFamily.SansSerif,
                            fontSize = 12.sp,
                            letterSpacing = 0.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (onCaptureSnapshot != null) {
                        Box(
                            modifier = Modifier
                                .size(38.dp)
                                .clip(CircleShape)
                                .background(Color.White.copy(alpha = 0.14f))
                                .clickable {
                                    IzemHaptics.tick(context)
                                    onCaptureSnapshot()
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Rounded.PhotoCamera, izemStr(R.string.player_capture_lyric), tint = Color(0xFFFFF6EA), modifier = Modifier.size(18.dp))
                        }
                    }
                    Box(
                        modifier = Modifier
                            .size(38.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.14f))
                            .clickable {
                                IzemHaptics.tick(context)
                                onClose()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.Close, izemStr(R.string.player_close_lyrics), tint = Color(0xFFFFF6EA), modifier = Modifier.size(20.dp))
                    }
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    lyricsContent?.invoke()
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Box(modifier = Modifier.weight(1f)) {
                        Glowing3dProgressBar(
                            positionProvider = positionProvider,
                            durationProvider = durationProvider,
                            glowAccent = warmAccent,
                            primaryInk = Color(0xFFFFF8EE),
                            secondaryInk = Color(0xFFDCC7AE),
                            sfProFont = FontFamily.SansSerif,
                            onSeekTo = onSeekTo
                        )
                    }
                    Box(
                        modifier = Modifier
                            .size(46.dp)
                            .clip(CircleShape)
                            .background(Color(0xF0FFF6EA))
                            .clickable {
                                IzemHaptics.click(context)
                                onTogglePlay()
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (isPlaying) "Pausar" else "Reproducir",
                            tint = Color(0xFF1A120C),
                            modifier = Modifier.size(24.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AnalogControlBtn(
    active: Boolean,
    activeColor: Color,
    idleColor: Color,
    onClick: () -> Unit,
    iconContent: @Composable (Color) -> Unit
) {
    Box(
        modifier = Modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        iconContent(if (active) activeColor else idleColor)
    }
}
