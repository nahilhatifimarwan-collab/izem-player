package com.example.miplayerv13.components

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffColorFilter
import android.net.Uri
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import kotlin.math.abs

/**
 * Caché y utilidades de procesamiento bitmap en frío (Dispatchers.IO/Default)
 * para evitar RenderEffect Blur vivo frame-a-frame en portadas, sombras y fondos a 60 FPS.
 */
object IzemBitmapEffects {

    private val blurredCoverCache = object : LruCache<String, ImageBitmap>(18) {}

    fun getCachedBlurredCover(cacheKey: String): ImageBitmap? = blurredCoverCache.get(cacheKey)

    fun putCachedBlurredCover(cacheKey: String, img: ImageBitmap) {
        blurredCoverCache.put(cacheKey, img)
    }

    /**
     * Decodifica y recorta 1:1 una portada desde content://, file:// o ruta local en tamaño acotado.
     */
    fun decodeScaledSquareAlbumBitmap(
        context: Context,
        uriStr: String?,
        targetMaxPx: Int
    ): Bitmap? {
        if (uriStr.isNullOrBlank()) return null
        return try {
            val parsed = Uri.parse(uriStr)
            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            openArtworkStream(context, uriStr, parsed)?.use {
                BitmapFactory.decodeStream(it, null, boundsOpts)
            }
            val maxDim = maxOf(boundsOpts.outWidth, boundsOpts.outHeight)
            if (maxDim <= 0) return null

            var sampleSize = 1
            while (maxDim / sampleSize > targetMaxPx * 2) sampleSize *= 2

            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val raw = openArtworkStream(context, uriStr, parsed)?.use {
                BitmapFactory.decodeStream(it, null, decodeOpts)
            } ?: return null

            val side = minOf(raw.width, raw.height)
            val x0 = (raw.width - side) / 2
            val y0 = (raw.height - side) / 2
            val square = if (raw.width == raw.height) raw else Bitmap.createBitmap(raw, x0, y0, side, side)
            if (square !== raw && !raw.isRecycled) raw.recycle()

            if (square.width <= targetMaxPx) {
                square
            } else {
                val scaled = Bitmap.createScaledBitmap(square, targetMaxPx, targetMaxPx, true)
                if (scaled !== square && !square.isRecycled) square.recycle()
                scaled
            }
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Crea una versión fuertemente desenfocada en CPU (O(W*H) StackBlur) una sola vez
     * por carátula, eliminando por completo el costo de RenderEffect blur en tiempo real.
     */
    fun createBlurredSquareCover(
        context: Context,
        uriStr: String?,
        targetMaxPx: Int,
        blurRadius: Int
    ): ImageBitmap? {
        if (uriStr.isNullOrBlank()) return null
        val key = "$uriStr|$targetMaxPx|$blurRadius"
        blurredCoverCache.get(key)?.let { return it }

        val square = decodeScaledSquareAlbumBitmap(context, uriStr, targetMaxPx) ?: return null
        val blurred = stackBlurBitmap(square, blurRadius)
        if (blurred !== square && !square.isRecycled) square.recycle()
        val img = blurred.asImageBitmap()
        blurredCoverCache.put(key, img)
        return img
    }

    /**
     * Genera una sombra pre-desenfocada para brazos fonocaptores y elementos móviles,
     * evitando `Modifier.blur(...)` en runtime cada frame.
     */
    fun createPreBlurredShadowBitmap(
        src: Bitmap,
        targetWidth: Int,
        targetHeight: Int,
        blurRadius: Int,
        alphaInt: Int = 92
    ): Bitmap {
        val w = targetWidth.coerceAtLeast(8)
        val h = targetHeight.coerceAtLeast(8)
        val scaled = if (src.width == w && src.height == h) src else Bitmap.createScaledBitmap(src, w, h, true)

        val alphaOnly = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c1 = Canvas(alphaOnly)
        val p1 = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply {
            colorFilter = PorterDuffColorFilter(android.graphics.Color.BLACK, PorterDuff.Mode.SRC_IN)
            alpha = alphaInt.coerceIn(0, 255)
        }
        c1.drawBitmap(scaled, 0f, 0f, p1)
        if (scaled !== src && !scaled.isRecycled) scaled.recycle()

        val blurred = stackBlurBitmap(alphaOnly, blurRadius.coerceIn(1, 18))
        if (blurred !== alphaOnly && !alphaOnly.isRecycled) alphaOnly.recycle()
        return blurred
    }

    /**
     * Fast Mario Klingemann StackBlur (O(W*H), independiente del radio, compatible JVM/Android/WinApk).
     */
    fun stackBlurBitmap(sentBitmap: Bitmap, radius: Int): Bitmap {
        val r = radius.coerceIn(1, 64)
        val bitmap = if (sentBitmap.isMutable && sentBitmap.config == Bitmap.Config.ARGB_8888) {
            sentBitmap.copy(Bitmap.Config.ARGB_8888, true)
        } else {
            sentBitmap.copy(Bitmap.Config.ARGB_8888, true)
        } ?: return sentBitmap

        val w = bitmap.width
        val h = bitmap.height
        if (w <= 1 || h <= 1) return bitmap

        val pix = IntArray(w * h)
        bitmap.getPixels(pix, 0, w, 0, 0, w, h)

        val wm = w - 1
        val hm = h - 1
        val wh = w * h
        val div = r + r + 1

        val aArr = IntArray(wh)
        val rArr = IntArray(wh)
        val gArr = IntArray(wh)
        val bArr = IntArray(wh)
        val vmin = IntArray(maxOf(w, h))

        var divsum = (div + 1) shr 1
        divsum *= divsum
        val dv = IntArray(256 * divsum)
        for (i in 0 until 256 * divsum) {
            dv[i] = i / divsum
        }

        val stack = Array(div) { IntArray(4) }
        val r1 = r + 1
        var yw = 0
        var yi = 0

        for (y in 0 until h) {
            var ainsum = 0; var rinsum = 0; var ginsum = 0; var binsum = 0
            var aoutsum = 0; var routsum = 0; var goutsum = 0; var boutsum = 0
            var asum = 0; var rsum = 0; var gsum = 0; var bsum = 0

            for (i in -r..r) {
                val p = pix[yi + i.coerceIn(0, wm)]
                val sir = stack[i + r]
                sir[0] = (p ushr 24) and 0xFF
                sir[1] = (p shr 16) and 0xFF
                sir[2] = (p shr 8) and 0xFF
                sir[3] = p and 0xFF
                val rbs = r1 - abs(i)
                asum += sir[0] * rbs; rsum += sir[1] * rbs; gsum += sir[2] * rbs; bsum += sir[3] * rbs
                if (i > 0) {
                    ainsum += sir[0]; rinsum += sir[1]; ginsum += sir[2]; binsum += sir[3]
                } else {
                    aoutsum += sir[0]; routsum += sir[1]; goutsum += sir[2]; boutsum += sir[3]
                }
            }
            var stackpointer = r
            for (x in 0 until w) {
                aArr[yi] = dv[asum]
                rArr[yi] = dv[rsum]
                gArr[yi] = dv[gsum]
                bArr[yi] = dv[bsum]

                asum -= aoutsum; rsum -= routsum; gsum -= goutsum; bsum -= boutsum

                var stackstart = stackpointer - r + div
                var sir = stack[stackstart % div]
                aoutsum -= sir[0]; routsum -= sir[1]; goutsum -= sir[2]; boutsum -= sir[3]

                if (y == 0) vmin[x] = minOf(x + r + 1, wm)
                val p = pix[yw + vmin[x]]
                sir[0] = (p ushr 24) and 0xFF
                sir[1] = (p shr 16) and 0xFF
                sir[2] = (p shr 8) and 0xFF
                sir[3] = p and 0xFF

                ainsum += sir[0]; rinsum += sir[1]; ginsum += sir[2]; binsum += sir[3]
                asum += ainsum; rsum += rinsum; gsum += ginsum; bsum += binsum

                stackpointer = (stackpointer + 1) % div
                sir = stack[stackpointer % div]
                aoutsum += sir[0]; routsum += sir[1]; goutsum += sir[2]; boutsum += sir[3]
                ainsum -= sir[0]; rinsum -= sir[1]; ginsum -= sir[2]; binsum -= sir[3]
                yi++
            }
            yw += w
        }

        for (x in 0 until w) {
            var ainsum = 0; var rinsum = 0; var ginsum = 0; var binsum = 0
            var aoutsum = 0; var routsum = 0; var goutsum = 0; var boutsum = 0
            var asum = 0; var rsum = 0; var gsum = 0; var bsum = 0
            var yp = -r * w

            for (i in -r..r) {
                val vy = maxOf(0, yp) + x
                val sir = stack[i + r]
                sir[0] = aArr[vy]; sir[1] = rArr[vy]; sir[2] = gArr[vy]; sir[3] = bArr[vy]
                val rbs = r1 - abs(i)
                asum += sir[0] * rbs; rsum += sir[1] * rbs; gsum += sir[2] * rbs; bsum += sir[3] * rbs
                if (i > 0) {
                    ainsum += sir[0]; rinsum += sir[1]; ginsum += sir[2]; binsum += sir[3]
                } else {
                    aoutsum += sir[0]; routsum += sir[1]; goutsum += sir[2]; boutsum += sir[3]
                }
                if (i < hm) yp += w
            }
            yi = x
            var stackpointer = r
            for (y in 0 until h) {
                pix[yi] = (dv[asum] shl 24) or (dv[rsum] shl 16) or (dv[gsum] shl 8) or dv[bsum]
                asum -= aoutsum; rsum -= routsum; gsum -= goutsum; bsum -= boutsum

                val stackstart = stackpointer - r + div
                var sir = stack[stackstart % div]
                aoutsum -= sir[0]; routsum -= sir[1]; goutsum -= sir[2]; boutsum -= sir[3]

                if (x == 0) vmin[y] = minOf(y + r1, hm) * w
                val p = x + vmin[y]
                sir[0] = aArr[p]; sir[1] = rArr[p]; sir[2] = gArr[p]; sir[3] = bArr[p]

                ainsum += sir[0]; rinsum += sir[1]; ginsum += sir[2]; binsum += sir[3]
                asum += ainsum; rsum += rinsum; gsum += ginsum; bsum += binsum

                stackpointer = (stackpointer + 1) % div
                sir = stack[stackpointer]
                aoutsum += sir[0]; routsum += sir[1]; goutsum += sir[2]; boutsum += sir[3]
                ainsum -= sir[0]; rinsum -= sir[1]; ginsum -= sir[2]; binsum -= sir[3]
                yi += w
            }
        }

        bitmap.setPixels(pix, 0, w, 0, 0, w, h)
        return bitmap
    }

    private fun openArtworkStream(context: Context, rawUri: String, parsed: Uri): InputStream? {
        return when (parsed.scheme) {
            "file" -> parsed.path?.let { File(it) }?.takeIf { it.exists() && it.canRead() }?.inputStream()
            null, "" -> File(rawUri).takeIf { it.exists() && it.canRead() }?.inputStream()
            else -> context.contentResolver.openInputStream(parsed)
        }
    }
}

/**
 * Hook composable que devuelve una versión fuertemente desenfocada en caché (CPU StackBlur en IO)
 * sin activar ningún nodo RenderEffect de desenfoque por frame.
 */
@Composable
fun rememberPreBlurredCoverBitmap(
    albumArtUri: String?,
    targetSizePx: Int = 180,
    blurRadius: Int = 20
): ImageBitmap? {
    val context = LocalContext.current
    val key = remember(albumArtUri, targetSizePx, blurRadius) {
        if (albumArtUri.isNullOrBlank()) null else "$albumArtUri|$targetSizePx|$blurRadius"
    }
    var blurred by remember(key) {
        mutableStateOf(key?.let { IzemBitmapEffects.getCachedBlurredCover(it) })
    }

    LaunchedEffect(key) {
        if (albumArtUri.isNullOrBlank()) {
            blurred = null
            return@LaunchedEffect
        }
        val cached = key?.let { IzemBitmapEffects.getCachedBlurredCover(it) }
        if (cached != null) {
            blurred = cached
            return@LaunchedEffect
        }
        blurred = withContext(Dispatchers.IO) {
            IzemBitmapEffects.createBlurredSquareCover(
                context = context,
                uriStr = albumArtUri,
                targetMaxPx = targetSizePx,
                blurRadius = blurRadius
            )
        }
    }

    return blurred
}
