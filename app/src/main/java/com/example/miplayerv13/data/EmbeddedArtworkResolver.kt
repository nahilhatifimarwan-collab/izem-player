package com.example.miplayerv13.data

import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Collections

/**
 * Resuelve la carátula del audio sin depender únicamente de MediaStore (album_id):
 * si albumArtUri es nulo o no se puede abrir (p.ej. content://.../albumart sin caché o Win.apk),
 * extrae retriever.embeddedPicture en Dispatchers.IO y lo guarda en cacheDir.
 */
object EmbeddedArtworkResolver {

    private const val NONE_SENTINEL = "__NO_EMBEDDED_ART__"
    private const val MAX_CACHE_ENTRIES = 512
    private val cacheLock = Any()
    private val resolvedCache: MutableMap<String, String> = Collections.synchronizedMap(
        object : LinkedHashMap<String, String>(64, 0.75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?): Boolean =
                size > MAX_CACHE_ENTRIES
        }
    )

    suspend fun resolveArtworkUri(
        context: Context,
        trackUri: String?,
        currentArtUri: String?,
        fallbackFilePath: String? = null
    ): String? = withContext(Dispatchers.IO) {
        val sourceKey = trackUri?.takeIf { it.isNotBlank() } ?: fallbackFilePath?.takeIf { it.isNotBlank() }
        val cacheKey = "${sourceKey.orEmpty()}|${currentArtUri.orEmpty()}"
        val cached = synchronized(cacheLock) { resolvedCache[cacheKey] }
        if (cached != null) {
            if (cached == NONE_SENTINEL) return@withContext null
            val valid = if (cached.startsWith("file://")) {
                val p = Uri.parse(cached).path
                !p.isNullOrBlank() && File(p).let { it.exists() && it.length() > 0L }
            } else {
                true
            }
            if (valid) return@withContext cached
            synchronized(cacheLock) { resolvedCache.remove(cacheKey) }
        }

        if (!currentArtUri.isNullOrBlank() && isArtworkUriReadable(context, currentArtUri)) {
            synchronized(cacheLock) { resolvedCache[cacheKey] = currentArtUri }
            return@withContext currentArtUri
        }

        if (sourceKey == null) {
            return@withContext null
        }

        val cacheFile = File(context.cacheDir, "art_${sourceKey.hashCode()}.jpg")
        if (cacheFile.exists() && cacheFile.length() > 0L) {
            val fileUri = Uri.fromFile(cacheFile).toString()
            synchronized(cacheLock) { resolvedCache[cacheKey] = fileUri }
            return@withContext fileUri
        }

        val embeddedBytes = extractEmbeddedPictureBytes(context, trackUri, fallbackFilePath)
        if (embeddedBytes != null && embeddedBytes.isNotEmpty()) {
            val tmpFile = File(context.cacheDir, "art_${sourceKey.hashCode()}_${Thread.currentThread().id}.tmp")
            val saved = runCatching {
                tmpFile.writeBytes(embeddedBytes)
                val moved = if (cacheFile.exists() && cacheFile.length() > 0L) {
                    tmpFile.delete()
                    true
                } else if (tmpFile.renameTo(cacheFile)) {
                    true
                } else {
                    tmpFile.copyTo(cacheFile, overwrite = true)
                    tmpFile.delete()
                    true
                }
                moved && cacheFile.exists() && cacheFile.length() > 0L
            }.getOrElse {
                runCatching { tmpFile.delete() }
                false
            }
            if (saved) {
                val fileUri = Uri.fromFile(cacheFile).toString()
                synchronized(cacheLock) { resolvedCache[cacheKey] = fileUri }
                return@withContext fileUri
            }
        }

        synchronized(cacheLock) { resolvedCache[cacheKey] = NONE_SENTINEL }
        null
    }

    private fun isArtworkUriReadable(context: Context, uriString: String): Boolean {
        return try {
            val parsed = Uri.parse(uriString)
            when (parsed.scheme) {
                "file" -> {
                    val p = parsed.path ?: return false
                    val f = File(p)
                    f.exists() && f.length() > 0L
                }
                "content" -> {
                    context.contentResolver.openInputStream(parsed)?.use { stream ->
                        stream.read() >= 0
                    } ?: false
                }
                else -> {
                    val f = File(uriString)
                    f.exists() && f.length() > 0L
                }
            }
        } catch (_: Throwable) {
            false
        }
    }

    private fun extractEmbeddedPictureBytes(
        context: Context,
        trackUri: String?,
        fallbackFilePath: String?
    ): ByteArray? {
        val retriever = MediaMetadataRetriever()
        return try {
            var dataSourceReady = false
            if (!fallbackFilePath.isNullOrBlank()) {
                val f = File(fallbackFilePath)
                if (f.exists() && f.canRead()) {
                    retriever.setDataSource(f.absolutePath)
                    dataSourceReady = true
                }
            }
            if (!dataSourceReady && !trackUri.isNullOrBlank()) {
                val parsed = Uri.parse(trackUri)
                when (parsed.scheme) {
                    "file" -> {
                        val p = parsed.path
                        if (!p.isNullOrBlank() && File(p).exists()) {
                            retriever.setDataSource(p)
                            dataSourceReady = true
                        }
                    }
                    null, "" -> {
                        val f = File(trackUri)
                        if (f.exists()) {
                            retriever.setDataSource(f.absolutePath)
                            dataSourceReady = true
                        }
                    }
                    else -> {
                        retriever.setDataSource(context, parsed)
                        dataSourceReady = true
                    }
                }
            }
            if (dataSourceReady) retriever.embeddedPicture else null
        } catch (_: Throwable) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }
}

@Composable
fun rememberResolvedAlbumArt(
    albumArtUrl: String?,
    trackUri: String?
): String? {
    val context = LocalContext.current
    var resolvedArt by remember(albumArtUrl, trackUri) { mutableStateOf(albumArtUrl) }

    LaunchedEffect(albumArtUrl, trackUri) {
        val better = EmbeddedArtworkResolver.resolveArtworkUri(
            context = context,
            trackUri = trackUri,
            currentArtUri = albumArtUrl
        )
        if (better != null && better != resolvedArt) {
            resolvedArt = better
        }
    }

    return resolvedArt
}
