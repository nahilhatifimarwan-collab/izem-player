package com.example.miplayerv13.data

import com.example.miplayerv13.database.TrackEntity
import java.net.URLDecoder
import kotlin.math.abs

data class OmittedTrackEntry(
    val displayName: String,
    val uriOrPath: String,
    val reason: String,
    val durationMs: Long = 0L,
    val timestampMs: Long = System.currentTimeMillis()
)

data class AlbumGroup(
    val name: String,
    val artist: String,
    val year: String,
    val coverArt: String?,
    val tracks: List<TrackEntity>
)

object CatalogDeduplicator {

    private val VERSION_QUALIFIERS = listOf(
        "remix", "live", "en vivo", "directo", "acoustic", "acústico", "unplugged",
        "remaster", "remastered", "explicit", "clean", "radio edit", "instrumental",
        "demo", "deluxe", "edition", "edición", "version", "versión", "vip", "extended",
        "club mix", "dub", "sped up", "slowed", "reverb", "acapella", "karaoke"
    )

    private val VALID_AUDIO_EXTENSIONS = setOf(
        "mp3", "m4a", "flac", "ogg", "opus", "wav", "aac", "wma",
        "alac", "aiff", "aif", "dsd", "dff", "dsf", "m4b", "ape", "wv", "mpc", "amr", "3ga",
        "mp2", "mp1", "mpa", "oga", "spx", "caf", "mka", "ec3", "ac4", "ac3"
    )

    private val FORBIDDEN_NON_AUDIO_EXTENSIONS = setOf(
        "jpg", "jpeg", "jpe", "jfif", "png", "webp", "gif", "bmp", "heic", "heif", "ico", "svg",
        "tiff", "tif", "thm", "dng", "raw", "mpo", "psd", "avif", "jxl",
        "mp4", "mkv", "avi", "mov", "wmv", "flv", "webm", "m4v", "3gp", "3g2", "ts",
        "mpg", "mpeg", "vob", "m2ts", "mts", "rmvb", "ogv", "ogm",
        "lrc", "ttml", "txt", "srt", "vtt", "xml", "json", "pdf", "nfo", "cue",
        "html", "htm", "css", "js", "csv", "doc", "docx", "xls", "xlsx", "ppt", "pptx",
        "m3u", "m3u8", "pls", "xspf", "asx", "wpl", "log", "md5", "sfv", "url", "lnk",
        "db", "ini", "tmp", "bak", "bin", "dat", "part", "crdownload", "download",
        "zip", "rar", "7z", "gz", "tar", "bz2", "xz", "iso", "dmg", "exe", "dll", "msi",
        "bat", "sh", "apk", "sqlite", "nomedia", "ds_store"
    )

    /** Detects WhatsApp/Telegram/recorder voice notes by file name only (never by parent folder). */
    fun isVoiceNoteFileName(name: String?): Boolean {
        val lower = name?.trim()?.lowercase().orEmpty()
        if (lower.isEmpty()) return false
        return lower.startsWith("aud-") ||
            lower.startsWith("ptt-") ||
            lower.startsWith("rec-") ||
            lower.startsWith("voice-") ||
            lower.startsWith("whatsapp ptt") ||
            lower.startsWith("whatsapp audio") ||
            lower.startsWith("whatsapp voice") ||
            lower.startsWith("voice message") ||
            lower.startsWith("nota de voz") ||
            Regex("^audio[_ -]?\\d{4}-\\d{2}-\\d{2}").containsMatchIn(lower)
    }

    fun isValidAudioExtension(ext: String): Boolean =
        ext.trim().lowercase() in VALID_AUDIO_EXTENSIONS

    private val EXCLUDED_PATH_FRAGMENTS = listOf(
        "/.thumbnails/", "/android/data/", "/android/obb/", "/.trash", "/.trashed-",
        "/dcim/", "/pictures/", "/movies/", "/@eadir/", "/\$recycle.bin/"
    )

    private val EXACT_JUNK_NAMES = setOf(
        "thumbs.db", "desktop.ini", ".ds_store", ".nomedia", "folder.jpg", "cover.jpg", "front.jpg"
    )

    fun extractDecodedFileName(uriOrPath: String): String {
        val noQuery = uriOrPath.substringBefore('?').substringBefore('#')
        val decodedFull = try {
            URLDecoder.decode(noQuery, "UTF-8")
        } catch (_: Exception) {
            noQuery
        }
        val afterSlash = decodedFull.replace('\\', '/').substringAfterLast('/')
        val afterColon = if (afterSlash.contains(':')) afterSlash.substringAfterLast(':') else afterSlash
        return afterColon.trim()
    }

    private fun extractTrailingExtension(fileName: String): String {
        val dotIdx = fileName.lastIndexOf('.')
        if (dotIdx <= 0 || dotIdx == fileName.lastIndex) return ""
        val candidate = fileName.substring(dotIdx + 1).lowercase()
        return if (candidate.length in 1..8 && candidate.all { it.isLetterOrDigit() || it == '_' }) candidate else ""
    }

    private fun hasJunkFileName(fileName: String): Boolean {
        val lower = fileName.trim().lowercase()
        if (lower.isEmpty()) return false
        return lower.startsWith(".") ||
            lower.startsWith("albumart") ||
            lower.contains(".trashed-") ||
            lower in EXACT_JUNK_NAMES
    }

    /**
     * Strict validation ensuring images (.jpg, .png), videos, macOS/Windows sidecars (._*, Thumbs.db),
     * thumbnails (AlbumArt_*), and system/text files NEVER appear as tracks, while preserving
     * valid audio tracks whose DISPLAY_NAME lacks an extension (e.g. "08. P.Y.T.").
     */
    fun isStrictlyAudioFile(
        nameOrUri: String?,
        mimeType: String?,
        secondaryPathOrUri: String? = null
    ): Boolean {
        val mime = mimeType?.trim()?.lowercase().orEmpty()
        if (mime.startsWith("image/") ||
            mime.startsWith("video/") ||
            mime.startsWith("text/") ||
            mime.startsWith("font/") ||
            mime == "application/pdf" ||
            mime == "application/zip" ||
            mime == "application/octet-stream" && nameOrUri.isNullOrBlank() && secondaryPathOrUri.isNullOrBlank()
        ) {
            return false
        }

        val candidates = listOfNotNull(nameOrUri, secondaryPathOrUri)
            .map { it.trim() }
            .filter { it.isNotEmpty() }

        for (raw in candidates) {
            val pathLower = try {
                URLDecoder.decode(raw, "UTF-8")
            } catch (_: Exception) {
                raw
            }.replace('\\', '/').lowercase()
            if (EXCLUDED_PATH_FRAGMENTS.any { pathLower.contains(it) }) return false

            val name = extractDecodedFileName(raw).lowercase()
            if (hasJunkFileName(name)) return false

            val ext = extractTrailingExtension(name)
            if (ext in FORBIDDEN_NON_AUDIO_EXTENSIONS) {
                return false
            }
        }

        for (raw in candidates) {
            val ext = extractTrailingExtension(extractDecodedFileName(raw))
            if (ext in VALID_AUDIO_EXTENSIONS) {
                return true
            }
        }

        val isAudioMime = mime.startsWith("audio/") ||
            mime in setOf("application/ogg", "application/x-flac", "application/flac", "application/x-alac")
        if (isAudioMime) {
            // Accept MediaStore/SAF items without explicit extension (or titles ending in ". T."),
            // but reject explicit >=2-char unknown extensions even if a provider mislabels MIME as audio/*.
            val explicitExts = candidates
                .map { extractTrailingExtension(extractDecodedFileName(it)) }
                .filter { it.isNotEmpty() }
            if (explicitExts.any { it.length >= 2 && it !in VALID_AUDIO_EXTENSIONS }) {
                return false
            }
            return explicitExts.none { it in FORBIDDEN_NON_AUDIO_EXTENSIONS }
        }
        return false
    }

    fun isValidPersistedTrack(track: TrackEntity): Boolean {
        val uriDecodedLower = try {
            URLDecoder.decode(track.uri, "UTF-8")
        } catch (_: Exception) {
            track.uri
        }.replace('\\', '/').lowercase().trim()

        if (uriDecodedLower.contains("content://media/external/images/") ||
            uriDecodedLower.contains("content://media/external/video/") ||
            EXCLUDED_PATH_FRAGMENTS.any { uriDecodedLower.contains(it) }
        ) {
            return false
        }

        val fileName = extractDecodedFileName(track.uri).lowercase()
        if (hasJunkFileName(fileName)) return false

        val ext = extractTrailingExtension(fileName)
        if (ext in FORBIDDEN_NON_AUDIO_EXTENSIONS) return false

        val lowerTitle = track.title.trim().lowercase()
        if (lowerTitle.startsWith("._") || lowerTitle.startsWith("albumart") || lowerTitle.contains(".trashed-")) {
            return false
        }
        val titleExt = extractTrailingExtension(lowerTitle)
        if (titleExt in FORBIDDEN_NON_AUDIO_EXTENSIONS) {
            return false
        }
        if (track.format.trim().lowercase() in FORBIDDEN_NON_AUDIO_EXTENSIONS) {
            return false
        }
        // Android MediaStore audio content URIs end with numeric row IDs (no file extension)
        if (uriDecodedLower.startsWith("content://media/") && uriDecodedLower.contains("/audio/")) {
            return true
        }
        if (ext in VALID_AUDIO_EXTENSIONS) return true
        // Numeric/opaque SAF URIs without extension: never discard valid audio tracks even with 0 bitrate or no cover;
        // only reject bogus unknown/empty AAC thumbnail rows lacking audio metadata/duration.
        if (ext.isEmpty()) {
            val strongAudioFormats = setOf(
                "MP3", "FLAC", "WAV", "OGG", "OPUS", "ALAC", "ATMOS",
                "WMA", "AIFF", "DSD", "MKA", "MPC", "M4A"
            )
            val fmtUp = track.format.uppercase()
            if (fmtUp in strongAudioFormats) return true
            val hasAudioSignals = track.durationMs > 0L || track.bitrateKbps > 0 || track.sampleRateHz > 0
            return fmtUp == "AAC" && hasAudioSignals
        }
        return false
    }

    fun normalizeGroupingText(input: String?): String =
        input.orEmpty().replace(Regex("\\s+"), " ").trim().lowercase()

    /**
     * Parses ID3 / Vorbis track strings such as "04/09", "4 of 12", "#04", or "04" into 4.
     */
    fun parseTrackNumber(raw: String?): Int {
        if (raw.isNullOrBlank()) return 0
        val head = raw.trim().substringBefore('/').substringBefore(" of ").trim()
        return head.toIntOrNull()?.coerceAtLeast(0)
            ?: Regex("\\d+").find(head)?.value?.toIntOrNull()?.coerceAtLeast(0)
            ?: 0
    }

    /**
     * Agrupa pistas por ALBUM_ARTIST (si existe) + ALBUM normalizado (.trim(), minúsculas y
     * espacios colapsados) para evitar que colaboraciones en ARTIST dividan un mismo disco,
     * ordenando siempre numéricamente (disco -> trackNumber -> respaldo natural).
     */
    fun groupTracksIntoAlbums(
        tracks: List<TrackEntity>,
        naturalOrderFn: (String) -> String = { it.substringAfterLast('/').lowercase() }
    ): List<AlbumGroup> {
        if (tracks.isEmpty()) return emptyList()

        // Paso 1: reunir álbumes normalizados y detectar si hay múltiples albumArtists distintos bajo un mismo título
        val byNormAlbum = tracks.groupBy {
            normalizeGroupingText(it.album.ifBlank { "Álbum local" })
        }

        val grouped = mutableListOf<List<TrackEntity>>()
        byNormAlbum.values.forEach { albumCandidates ->
            val explicitAlbumArtists = albumCandidates
                .map { normalizeGroupingText(it.albumArtist) }
                .filter { it.isNotEmpty() && it != "artista desconocido" }
                .distinct()

            if (explicitAlbumArtists.size <= 1) {
                grouped.add(albumCandidates)
            } else {
                val subMap = linkedMapOf<String, MutableList<TrackEntity>>()
                for (t in albumCandidates) {
                    val aa = normalizeGroupingText(t.albumArtist)
                    val targetKey = when {
                        aa.isNotEmpty() && aa != "artista desconocido" -> aa
                        else -> explicitAlbumArtists.firstOrNull { known ->
                            normalizeGroupingText(t.artist).contains(known)
                        } ?: explicitAlbumArtists.first()
                    }
                    subMap.getOrPut(targetKey) { mutableListOf() }.add(t)
                }
                grouped.addAll(subMap.values)
            }
        }

        return grouped.map { rawList ->
            val ordered = rawList.sortedWith(
                compareBy<TrackEntity> { it.discNumber.coerceAtLeast(1) }
                    .thenBy { if (it.trackNumber > 0) it.trackNumber else Int.MAX_VALUE }
                    .thenBy { naturalOrderFn(it.uri) }
                    .thenBy { it.title.lowercase() }
            )
            val canonicalAlbumName = ordered
                .mapNotNull { t -> t.album.replace(Regex("\\s+"), " ").trim().takeIf { it.isNotBlank() } }
                .groupingBy { it }
                .eachCount()
                .maxByOrNull { it.value }
                ?.key ?: "Álbum local"

            val canonicalAlbumArtist = ordered
                .mapNotNull { t ->
                    t.albumArtist.replace(Regex("\\s+"), " ").trim()
                        .takeIf { it.isNotBlank() && !it.equals("Artista desconocido", ignoreCase = true) }
                }
                .groupingBy { it }
                .eachCount()
                .maxByOrNull { it.value }
                ?.key
                ?: ordered.firstOrNull {
                    it.artist.isNotBlank() && !it.artist.equals("Artista desconocido", ignoreCase = true)
                }?.artist?.replace(Regex("\\s+"), " ")?.trim()
                ?: "Varios Artistas"

            val albumYear = ordered.firstOrNull {
                it.year.isNotBlank() && it.year != "Sin año" && it.year != "----"
            }?.year ?: ""

            AlbumGroup(
                name = canonicalAlbumName,
                artist = canonicalAlbumArtist,
                year = albumYear,
                coverArt = ordered.firstOrNull { !it.albumArtPath.isNullOrBlank() }?.albumArtPath,
                tracks = ordered
            )
        }.sortedBy { it.name.lowercase() }
    }

    /**
     * Repairs only provable UTF-8-as-Latin-1 mojibake while leaving clean Spanish,
     * Arabic, Japanese, Cyrillic, or other Unicode metadata untouched.
     */
    fun repairMojibakeSafely(input: String?): String {
        if (input.isNullOrBlank()) return ""
        val trimmed = input.trim()
        val hasClassicLatin1Mojibake = trimmed.contains("Ã") || trimmed.contains("Â") || trimmed.contains("â€")
        if (!hasClassicLatin1Mojibake) return trimmed

        return try {
            val allInLatin1 = trimmed.all { it.code in 0..255 }
            if (!allInLatin1) return trimmed
            val bytes = trimmed.toByteArray(Charsets.ISO_8859_1)
            val decoded = String(bytes, Charsets.UTF_8)
            if (decoded.contains('\uFFFD') || decoded == trimmed) trimmed else decoded.trim()
        } catch (_: Exception) {
            trimmed
        }
    }

    /**
     * Validates a year strictly from verified metadata tags. Never infers from song titles
     * or hardcoded artist/album guesses.
     */
    fun sanitizeVerifiedYear(rawYear: String?): String {
        if (rawYear.isNullOrBlank()) return ""
        val match = Regex("\\b(19[0-9]\\d|20[0-2]\\d)\\b").find(rawYear.trim())
        return match?.value ?: ""
    }

    fun extractVersionTokens(text: String): Set<String> {
        val lower = text.lowercase()
        return VERSION_QUALIFIERS.filter { q ->
            Regex("\\b${Regex.escape(q)}\\b").containsMatchIn(lower)
        }.toSet()
    }

    /**
     * Determines whether two TrackEntity records actually point to the same underlying recording
     * represented via different Android URIs (e.g. MediaStore vs SAF), while protecting distinct
     * versions (Live, Remix, Remaster, Explicit, different album pressing or duration).
     */
    fun isLikelySameFileDuplicate(a: TrackEntity, b: TrackEntity): Boolean {
        if (a.uri == b.uri) return true

        val aGenericTitle = a.title.isBlank() || a.title.equals("Pista sin título", ignoreCase = true)
        val bGenericTitle = b.title.isBlank() || b.title.equals("Pista sin título", ignoreCase = true)
        if (aGenericTitle || bGenericTitle) {
            val nameA = extractDecodedFileName(a.uri).lowercase()
            val nameB = extractDecodedFileName(b.uri).lowercase()
            if (nameA != nameB || nameA.isBlank()) return false
            return durationsMatch(a.durationMs, b.durationMs) && sizesMatch(a.fileSizeBytes, b.fileSizeBytes)
        }

        if (!a.title.trim().equals(b.title.trim(), ignoreCase = true)) return false
        if (!a.artist.trim().equals(b.artist.trim(), ignoreCase = true)) return false

        // Different albums (when both have real album names) -> keep separate!
        val albA = a.album.trim()
        val albB = b.album.trim()
        val bothAlbumsKnown = albA.isNotBlank() && albB.isNotBlank() &&
            !albA.equals("Álbum local", ignoreCase = true) &&
            !albB.equals("Álbum local", ignoreCase = true)
        if (bothAlbumsKnown && !albA.equals(albB, ignoreCase = true)) return false

        if (a.trackNumber > 0 && b.trackNumber > 0 && a.trackNumber != b.trackNumber) return false
        if (a.discNumber > 0 && b.discNumber > 0 && a.discNumber != b.discNumber) return false

        // Version/edition mismatch in title/album/filename -> keep separate!
        val qualA = extractVersionTokens("${a.title} ${a.album} ${extractDecodedFileName(a.uri)}")
        val qualB = extractVersionTokens("${b.title} ${b.album} ${extractDecodedFileName(b.uri)}")
        if (qualA != qualB) return false

        // Noticeable duration delta -> different master or edit!
        if (!durationsMatch(a.durationMs, b.durationMs)) return false

        // Distinct formats (e.g., FLAC vs MP3) must never be merged as duplicates across MediaStore/SAF
        val sameFormat = a.format.equals(b.format, ignoreCase = true) ||
            a.format.isBlank() || b.format.isBlank()
        if (!sameFormat) return false

        // Distinct file sizes (when both known and format matches) -> distinct quality/rip!
        if (a.format.equals(b.format, ignoreCase = true) &&
            a.fileSizeBytes > 0L && b.fileSizeBytes > 0L &&
            abs(a.fileSizeBytes - b.fileSizeBytes) > 16_384L
        ) {
            return false
        }

        // Finally require either identical filename stem OR one is MediaStore + one is SAF/file URI
        val stemA = extractDecodedFileName(a.uri).substringBeforeLast('.').lowercase()
        val stemB = extractDecodedFileName(b.uri).substringBeforeLast('.').lowercase()
        val schemesDiffer = (a.uri.startsWith("content://media/") != b.uri.startsWith("content://media/"))
        return stemA == stemB || schemesDiffer
    }

    private fun durationsMatch(dA: Long, dB: Long): Boolean {
        if (dA <= 0L || dB <= 0L) return true
        return abs(dA - dB) <= 2500L
    }

    private fun sizesMatch(sA: Long, sB: Long): Boolean {
        if (sA <= 0L || sB <= 0L) return true
        return abs(sA - sB) <= 8192L
    }

    /**
     * Merges a newly scanned or duplicate TrackEntity into an existing one while preserving
     * user-edited metadata, favorites, and play count.
     */
    fun mergePreservingUserData(existing: TrackEntity, incoming: TrackEntity): TrackEntity {
        val mergedPlayCount = maxOf(existing.playCount, incoming.playCount)
        val mergedFavorite = existing.isFavorite || incoming.isFavorite

        if (existing.isManuallyEdited) {
            return existing.copy(
                playCount = mergedPlayCount,
                isFavorite = mergedFavorite,
                albumArtPath = existing.albumArtPath ?: incoming.albumArtPath,
                durationMs = if (existing.durationMs > 0L) existing.durationMs else incoming.durationMs,
                fileSizeBytes = if (existing.fileSizeBytes > 0L) existing.fileSizeBytes else incoming.fileSizeBytes,
                bitrateKbps = if (existing.bitrateKbps > 0) existing.bitrateKbps else incoming.bitrateKbps,
                sampleRateHz = if (existing.sampleRateHz > 0) existing.sampleRateHz else incoming.sampleRateHz,
                bitDepth = if (existing.bitDepth > 0) existing.bitDepth else incoming.bitDepth
            )
        }

        val genericAlbumLabels = setOf(
            "", "álbum local", "album local", "telegram", "telegram audio",
            "telegram documents", "telegram files", "whatsapp audio", "music",
            "música", "download", "downloads", "descargas", "musicas", "músicas"
        )
        fun isPlaceholderTitle(s: String): Boolean =
            s.isBlank() || s.equals("Pista sin título", ignoreCase = true)
        fun isPlaceholderArtist(s: String): Boolean =
            s.isBlank() || s.equals("Artista desconocido", ignoreCase = true) || s.equals("<unknown>", ignoreCase = true)
        fun isPlaceholderAlbum(s: String): Boolean =
            s.trim().lowercase() in genericAlbumLabels || s.equals("<unknown>", ignoreCase = true)

        val resolvedTitle = when {
            !isPlaceholderTitle(incoming.title) -> incoming.title
            else -> existing.title
        }
        val resolvedArtist = when {
            !isPlaceholderArtist(incoming.artist) -> incoming.artist
            else -> existing.artist
        }
        val resolvedAlbum = when {
            !isPlaceholderAlbum(incoming.album) -> incoming.album
            !isPlaceholderAlbum(existing.album) -> existing.album
            else -> incoming.album.ifBlank { existing.album }
        }
        val genericFormats = setOf("", "AAC", "M4A")
        val resolvedFormat = when {
            incoming.format.isNotBlank() && incoming.format.uppercase() !in genericFormats -> incoming.format
            existing.format.isNotBlank() && existing.format.uppercase() !in genericFormats -> existing.format
            incoming.format.isNotBlank() -> incoming.format
            else -> existing.format
        }

        return existing.copy(
            title = resolvedTitle,
            artist = resolvedArtist,
            albumArtist = incoming.albumArtist.ifBlank { existing.albumArtist },
            album = resolvedAlbum,
            year = incoming.year.ifBlank { existing.year },
            albumArtPath = incoming.albumArtPath ?: existing.albumArtPath,
            format = resolvedFormat,
            playCount = mergedPlayCount,
            isFavorite = mergedFavorite,
            trackNumber = if (incoming.trackNumber > 0) incoming.trackNumber else existing.trackNumber,
            discNumber = if (incoming.discNumber > 1) incoming.discNumber else existing.discNumber,
            genre = incoming.genre.ifBlank { existing.genre },
            durationMs = if (incoming.durationMs > 0L) incoming.durationMs else existing.durationMs,
            fileSizeBytes = if (incoming.fileSizeBytes > 0L) incoming.fileSizeBytes else existing.fileSizeBytes,
            bitrateKbps = if (incoming.bitrateKbps > 0) incoming.bitrateKbps else existing.bitrateKbps,
            sampleRateHz = if (incoming.sampleRateHz > 0) incoming.sampleRateHz else existing.sampleRateHz,
            bitDepth = if (incoming.bitDepth > 0) incoming.bitDepth else existing.bitDepth
        )
    }

    /**
     * Deduplicates a list using [isLikelySameFileDuplicate] without merging distinct versions
     * or deleting entries by naïve title|artist collisions.
     */
    fun deduplicateSafely(tracks: List<TrackEntity>): Pair<List<TrackEntity>, List<String>> {
        val kept = mutableListOf<TrackEntity>()
        val duplicateUrisToDrop = mutableListOf<String>()

        for (candidate in tracks) {
            val matchIndex = kept.indexOfFirst { existing -> isLikelySameFileDuplicate(existing, candidate) }
            if (matchIndex < 0) {
                kept.add(candidate)
            } else {
                val existing = kept[matchIndex]
                val preferCandidate = scoreTrackCanonicality(candidate) > scoreTrackCanonicality(existing)
                if (preferCandidate) {
                    duplicateUrisToDrop.add(existing.uri)
                    kept[matchIndex] = mergePreservingUserData(candidate, existing)
                } else {
                    duplicateUrisToDrop.add(candidate.uri)
                    kept[matchIndex] = mergePreservingUserData(existing, candidate)
                }
            }
        }
        return kept to duplicateUrisToDrop.distinct()
    }

    private fun scoreTrackCanonicality(t: TrackEntity): Int {
        var score = 0
        if (t.isManuallyEdited) score += 100
        if (t.isFavorite) score += 20
        if (!t.albumArtPath.isNullOrBlank()) score += 10
        if (t.uri.startsWith("content://media/")) score += 5
        if (t.trackNumber > 0) score += 3
        if (t.year.isNotBlank()) score += 2
        if (t.playCount > 0) score += 1
        return score
    }
}
