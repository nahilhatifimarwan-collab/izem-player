package com.example.miplayerv13.data

import android.content.Context
import android.net.Uri
import android.util.Base64
import com.example.miplayerv13.audio.ReplayGainCalculator
import java.io.BufferedInputStream
import java.io.ByteArrayInputStream
import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.nio.charset.Charset
import java.util.Locale
import kotlin.math.min

/**
 * Lector directo en Kotlin puro para etiquetas embebidas de audio local sin depender de MediaStore:
 * - FLAC (`fLaC`): `STREAMINFO` (duración real, Hz, bits/sample) + `VORBIS_COMMENT`
 *   (`TITLE`, `ARTIST`, `ALBUMARTIST`, `ALBUM`, `TRACKNUMBER`, `DISCNUMBER`, `DATE`/`YEAR`, `GENRE`) + `PICTURE`
 * - OGG / OPUS (`OggS`): `OpusHead`/`OpusTags` y `\x01vorbis`/`\x03vorbis`
 * - MP3 (`ID3v2.2 / v2.3 / v2.4`): `TIT2`, `TPE1`, `TPE2`, `TALB`, `TRCK`, `TPOS`, `TYER`/`TDRC`, `TCON`, `TLEN`, `TXXX`, `APIC`
 * - M4A / MP4 / ALAC (`ftyp`): `mvhd` + `ilst` (`©nam`, `©ART`, `aART`, `©alb`, `trkn`, `disk`, `©day`, `©gen`, `covr`)
 */
data class DirectAudioTags(
    val title: String? = null,
    val artist: String? = null,
    val albumArtist: String? = null,
    val album: String? = null,
    val trackNumber: Int = 0,
    val discNumber: Int = 1,
    val year: String = "",
    val genre: String = "",
    val durationMs: Long = 0L,
    val sampleRateHz: Int = 0,
    val bitDepth: Int = 0,
    val bitrateKbps: Int = 0,
    val pictureBytes: ByteArray? = null,
    val formatLabel: String = "",
    val replayGainTrackDb: Float? = null,
    val replayGainTrackPeak: Float? = null,
    val replayGainAlbumDb: Float? = null,
    val replayGainAlbumPeak: Float? = null
)

object DirectAudioTagReader {

    private const val MAX_METADATA_READ_BYTES = 24 * 1024 * 1024
    private const val MAX_MDAT_SKIP_BYTES = 512L * 1024L * 1024L

    private val ID3V1_GENRES = arrayOf(
        "Blues", "Classic Rock", "Country", "Dance", "Disco", "Funk", "Grunge", "Hip-Hop",
        "Jazz", "Metal", "New Age", "Oldies", "Other", "Pop", "R&B", "Rap", "Reggae", "Rock",
        "Techno", "Industrial", "Alternative", "Ska", "Death Metal", "Pranks", "Soundtrack",
        "Euro-Techno", "Ambient", "Trip-Hop", "Vocal", "Jazz+Funk", "Fusion", "Trance",
        "Classical", "Instrumental", "Acid", "House", "Game", "Sound Clip", "Gospel", "Noise",
        "AlternRock", "Bass", "Soul", "Punk", "Space", "Meditative", "Instrumental Pop",
        "Instrumental Rock", "Ethnic", "Gothic", "Darkwave", "Techno-Industrial", "Electronic",
        "Pop-Folk", "Eurodance", "Dream", "Southern Rock", "Comedy", "Cult", "Gangsta",
        "Top 40", "Christian Rap", "Pop/Funk", "Jungle", "Native American", "Cabaret",
        "New Wave", "Psychedelic", "Rave", "Showtunes", "Trailer", "Lo-Fi", "Tribal",
        "Acid Punk", "Acid Jazz", "Polka", "Retro", "Musical", "Rock & Roll", "Hard Rock",
        "Folk", "Folk-Rock", "National Folk", "Swing", "Fast Fusion", "Bebob", "Latin",
        "Revival", "Celtic", "Bluegrass", "Avantgarde", "Gothic Rock", "Progressive Rock",
        "Psychedelic Rock", "Symphonic Rock", "Slow Rock", "Big Band", "Chorus",
        "Easy Listening", "Acoustic", "Humour", "Speech", "Chanson", "Opera", "Chamber Music",
        "Sonata", "Symphony", "Booty Bass", "Primus", "Porn Groove", "Satire", "Slow Jam",
        "Club", "Tango", "Samba", "Folklore", "Ballad", "Power Ballad", "Rhythmic Soul",
        "Freestyle", "Duet", "Punk Rock", "Drum Solo", "A capella", "Euro-House", "Dance Hall",
        "Goa", "Drum & Bass", "Club-House", "Hardcore", "Terror", "Indie", "BritPop"
    )

    internal fun normalizeGenreValue(raw: String?): String {
        val clean = raw?.trim().orEmpty()
        if (clean.isEmpty()) return ""
        val parenMatch = Regex("^\\((\\d{1,3})\\)(.*)$").find(clean)
        if (parenMatch != null) {
            val idx = parenMatch.groupValues[1].toIntOrNull()
            val tail = parenMatch.groupValues[2].trim()
            if (tail.isNotEmpty() && !tail.startsWith("(")) return tail
            if (idx != null && idx in ID3V1_GENRES.indices) return ID3V1_GENRES[idx]
        }
        val numericIdx = clean.toIntOrNull()
        if (numericIdx != null && numericIdx in ID3V1_GENRES.indices) {
            return ID3V1_GENRES[numericIdx]
        }
        return clean
    }

    fun readFromUri(
        context: Context,
        uriString: String?,
        fallbackFilePath: String? = null,
        fileSizeBytes: Long = 0L
    ): DirectAudioTags? {
        if (uriString.isNullOrBlank() && fallbackFilePath.isNullOrBlank()) return null
        return try {
            val fileCandidate = when {
                !fallbackFilePath.isNullOrBlank() -> File(fallbackFilePath).takeIf { it.exists() && it.canRead() }
                !uriString.isNullOrBlank() && uriString.startsWith("file://") ->
                    Uri.parse(uriString).path?.let { File(it) }?.takeIf { it.exists() && it.canRead() }
                !uriString.isNullOrBlank() && !uriString.contains("://") ->
                    File(uriString).takeIf { it.exists() && it.canRead() }
                else -> null
            }
            if (fileCandidate != null) {
                val ext = fileCandidate.extension
                val sz = if (fileSizeBytes > 0L) fileSizeBytes else fileCandidate.length()
                val primary = FileInputStream(fileCandidate).use { fis ->
                    readFromSeekableFileInputStream(fis, ext, sz)
                }
                val id3v1 = if (ext.equals("mp3", ignoreCase = true) && sz >= 128L) {
                    readId3v1FromFile(fileCandidate, sz)
                } else null
                if (primary != null) {
                    return if (id3v1 != null) mergeMissingTags(primary, id3v1) else primary
                }
                return id3v1
            }
            val parsed = uriString?.let { Uri.parse(it) } ?: return null
            val ext = CatalogDeduplicator.extractDecodedFileName(uriString).substringAfterLast('.', "")
            val pfdResult = runCatching {
                context.contentResolver.openFileDescriptor(parsed, "r")?.use { pfd ->
                    val sz = if (fileSizeBytes > 0L) fileSizeBytes else pfd.statSize.coerceAtLeast(0L)
                    FileInputStream(pfd.fileDescriptor).use { fis ->
                        readFromSeekableFileInputStream(fis, ext, sz)
                    }
                }
            }.getOrNull()
            if (pfdResult != null) return pfdResult

            val stream = context.contentResolver.openInputStream(parsed) ?: return null
            BufferedInputStream(stream, 32 * 1024).use {
                readFromStream(it, ext, fileSizeBytes)
            }
        } catch (_: Throwable) {
            null
        }
    }

    fun hasVerifiableAudioHeader(
        context: Context,
        uriString: String?,
        fallbackFilePath: String? = null
    ): Boolean {
        if (uriString.isNullOrBlank() && fallbackFilePath.isNullOrBlank()) return false
        return try {
            val fileCandidate = when {
                !fallbackFilePath.isNullOrBlank() -> File(fallbackFilePath).takeIf { it.exists() && it.canRead() }
                !uriString.isNullOrBlank() && uriString.startsWith("file://") ->
                    Uri.parse(uriString).path?.let { File(it) }?.takeIf { it.exists() && it.canRead() }
                !uriString.isNullOrBlank() && !uriString.contains("://") ->
                    File(uriString).takeIf { it.exists() && it.canRead() }
                else -> null
            }
            val buf = ByteArray(64 * 1024)
            val n = if (fileCandidate != null) {
                FileInputStream(fileCandidate).use { fis -> readUpTo(fis, buf, buf.size) }
            } else {
                val parsed = uriString?.let { Uri.parse(it) } ?: return false
                context.contentResolver.openInputStream(parsed)?.use { s ->
                    readUpTo(s, buf, buf.size)
                } ?: 0
            }
            hasVerifiableAudioHeaderBytes(buf, n)
        } catch (_: Throwable) {
            false
        }
    }

    internal fun hasVerifiableAudioHeaderBytes(buf: ByteArray, len: Int): Boolean {
        val safeLen = len.coerceAtMost(buf.size)
        if (safeLen < 4) return false

        var firstNonZero = -1
        for (i in 0 until safeLen) {
            if (buf[i] != 0.toByte()) {
                firstNonZero = i
                break
            }
        }
        if (firstNonZero == -1) return false

        if (isKnownContainerMagic(buf, safeLen, 0)) return true

        // Check for valid consecutive MPEG or ADTS AAC frames inside the probe window
        return findConsecutiveMpegFrames(buf, safeLen) != null || findConsecutiveAdtsFrames(buf, safeLen)
    }

    private fun isKnownContainerMagic(buf: ByteArray, len: Int, off: Int): Boolean {
        if (off + 4 > len) return false
        val b0 = buf[off].toInt() and 0xFF
        val b1 = buf[off + 1].toInt() and 0xFF
        val b2 = buf[off + 2].toInt() and 0xFF
        val b3 = buf[off + 3].toInt() and 0xFF
        val m4 = String(buf, off, 4, Charsets.ISO_8859_1)
        if (m4 == "fLaC" || m4 == "OggS" || m4 == "DSD " || m4 == "FRM8" ||
            m4 == "MAC " || m4 == "wvpk" || m4 == "MPCK" || m4 == "#!AM" || m4.startsWith("ID3")
        ) {
            return true
        }
        if (m4.startsWith("MP+") || (b0 == 0x23 && b1 == 0x21 && b2 == 0x41 && b3 == 0x4D)) return true
        // EBML / Matroska / WebM
        if (b0 == 0x1A && b1 == 0x45 && b2 == 0xDF && b3 == 0xA3) return true
        // RIFF .... WAVE
        if (m4 == "RIFF" && off + 12 <= len && String(buf, off + 8, 4, Charsets.ISO_8859_1) == "WAVE") return true
        // FORM .... AIFF / AIFC
        if (m4 == "FORM" && off + 12 <= len) {
            val formSub = String(buf, off + 8, 4, Charsets.ISO_8859_1)
            if (formSub == "AIFF" || formSub == "AIFC") return true
        }
        // MP4 / M4A / ALAC: ....ftyp
        if (off + 8 <= len && String(buf, off + 4, 4, Charsets.ISO_8859_1) == "ftyp") return true
        // ASF / WMA GUID: 30 26 B2 75 8E 66 CF 11
        if (off + 8 <= len &&
            b0 == 0x30 && b1 == 0x26 && b2 == 0xB2 && b3 == 0x75 &&
            (buf[off + 4].toInt() and 0xFF) == 0x8E &&
            (buf[off + 5].toInt() and 0xFF) == 0x66 &&
            (buf[off + 6].toInt() and 0xFF) == 0xCF &&
            (buf[off + 7].toInt() and 0xFF) == 0x11
        ) {
            return true
        }
        return false
    }

    private fun mergeMissingTags(primary: DirectAudioTags, fallback: DirectAudioTags): DirectAudioTags {
        return primary.copy(
            title = primary.title?.takeIf { it.isNotBlank() } ?: fallback.title,
            artist = primary.artist?.takeIf { it.isNotBlank() } ?: fallback.artist,
            albumArtist = primary.albumArtist?.takeIf { it.isNotBlank() } ?: fallback.albumArtist,
            album = primary.album?.takeIf { it.isNotBlank() } ?: fallback.album,
            trackNumber = if (primary.trackNumber > 0) primary.trackNumber else fallback.trackNumber,
            discNumber = if (primary.discNumber > 1) primary.discNumber else fallback.discNumber,
            year = primary.year.ifBlank { fallback.year },
            genre = primary.genre.ifBlank { fallback.genre },
            durationMs = if (primary.durationMs > 0L) primary.durationMs else fallback.durationMs,
            sampleRateHz = if (primary.sampleRateHz > 0) primary.sampleRateHz else fallback.sampleRateHz,
            bitDepth = if (primary.bitDepth > 0) primary.bitDepth else fallback.bitDepth,
            bitrateKbps = if (primary.bitrateKbps > 0) primary.bitrateKbps else fallback.bitrateKbps,
            pictureBytes = primary.pictureBytes ?: fallback.pictureBytes,
            formatLabel = primary.formatLabel.ifBlank { fallback.formatLabel },
            replayGainTrackDb = primary.replayGainTrackDb ?: fallback.replayGainTrackDb,
            replayGainTrackPeak = primary.replayGainTrackPeak ?: fallback.replayGainTrackPeak,
            replayGainAlbumDb = primary.replayGainAlbumDb ?: fallback.replayGainAlbumDb,
            replayGainAlbumPeak = primary.replayGainAlbumPeak ?: fallback.replayGainAlbumPeak
        )
    }

    private fun isEbmlMagic(hdr: ByteArray, len: Int): Boolean =
        len >= 4 &&
            (hdr[0].toInt() and 0xFF) == 0x1A &&
            (hdr[1].toInt() and 0xFF) == 0x45 &&
            (hdr[2].toInt() and 0xFF) == 0xDF &&
            (hdr[3].toInt() and 0xFF) == 0xA3

    private fun readFromSeekableFileInputStream(
        fis: FileInputStream,
        extensionHint: String,
        fileSizeBytes: Long
    ): DirectAudioTags? {
        val ch = fis.channel
        val startPos = runCatching { ch.position() }.getOrDefault(0L)
        val hdr = ByteArray(12)
        val read = readUpTo(fis, hdr, 12)
        if (read < 4) return null
        runCatching { ch.position(startPos) }

        val magic4 = String(hdr, 0, 4, Charsets.ISO_8859_1)
        val ext = extensionHint.trim().lowercase(Locale.ROOT)
        if (isEbmlMagic(hdr, read)) {
            return BufferedInputStream(fis, 32 * 1024).let { parseEbmlAudio(it, fileSizeBytes) }
        }
        val isMp4 = (read >= 8 && String(hdr, 4, 4, Charsets.ISO_8859_1) == "ftyp") ||
            ext == "m4a" || ext == "mp4" || ext == "alac" || ext == "m4b"
        if (isMp4) {
            return parseMp4Seekable(fis, fileSizeBytes)
        }
        if (!magic4.startsWith("ID3") && ext == "mp3") {
            return BufferedInputStream(fis, 32 * 1024).let { parseRawMp3FrameHeader(it, fileSizeBytes) }
        }
        return BufferedInputStream(fis, 32 * 1024).let { buffered ->
            readFromStream(buffered, ext, fileSizeBytes)
        }
    }

    private fun readId3v1FromFile(file: File, fileSizeBytes: Long): DirectAudioTags? {
        return try {
            java.io.RandomAccessFile(file, "r").use { raf ->
                if (raf.length() < 128L) return null
                raf.seek(raf.length() - 128L)
                val buf = ByteArray(128)
                raf.readFully(buf)
                parseId3v1Bytes(buf, fileSizeBytes)
            }
        } catch (_: Exception) {
            null
        }
    }

    internal fun parseId3v1Bytes(buf: ByteArray, fileSizeBytes: Long = 0L): DirectAudioTags? {
        if (buf.size < 128 || String(buf, 0, 3, Charsets.ISO_8859_1) != "TAG") return null
        fun cleanField(offset: Int, len: Int): String? {
            var end = offset
            val max = offset + len
            while (end < max && buf[end] != 0.toByte()) end++
            if (end <= offset) return null
            val raw = String(buf, offset, end - offset, Charsets.ISO_8859_1)
            return CatalogDeduplicator.repairMojibakeSafely(raw).trim().takeIf { it.isNotBlank() }
        }
        val title = cleanField(3, 30)
        val artist = cleanField(33, 30)
        val album = cleanField(63, 30)
        val year = CatalogDeduplicator.sanitizeVerifiedYear(cleanField(93, 4))
        val track = if (buf[125] == 0.toByte() && (buf[126].toInt() and 0xFF) > 0) {
            buf[126].toInt() and 0xFF
        } else 0
        val genreIdx = buf[127].toInt() and 0xFF
        val genre = if (genreIdx in ID3V1_GENRES.indices) ID3V1_GENRES[genreIdx] else ""
        if (title == null && artist == null && album == null) return null
        return DirectAudioTags(
            title = title,
            artist = artist,
            album = album,
            trackNumber = track,
            year = year,
            genre = genre,
            formatLabel = "MP3"
        )
    }

    fun readFromStream(
        rawStream: InputStream,
        extensionHint: String = "",
        fileSizeBytes: Long = 0L
    ): DirectAudioTags? {
        val buffered = if (rawStream is BufferedInputStream) rawStream else BufferedInputStream(rawStream, 32 * 1024)
        buffered.mark(16)
        val hdr = ByteArray(12)
        val read = readUpTo(buffered, hdr, 12)
        if (read < 4) return null
        buffered.reset()

        val magic4 = String(hdr, 0, 4, Charsets.ISO_8859_1)
        val ext = extensionHint.trim().lowercase(Locale.ROOT)
        return when {
            isEbmlMagic(hdr, read) || ext == "mka" || ext == "webm" -> parseEbmlAudio(buffered, fileSizeBytes)
            magic4 == "fLaC" || ext == "flac" -> parseFlac(buffered, fileSizeBytes)
            magic4.startsWith("ID3") -> parseId3v2(buffered, fileSizeBytes, ext)
            ext == "mp3" -> parseRawMp3FrameHeader(buffered, fileSizeBytes)
            magic4 == "OggS" || ext == "ogg" || ext == "oga" || ext == "opus" -> parseOgg(buffered, ext)
            magic4 == "RIFF" || ext == "wav" -> parseWav(buffered, fileSizeBytes)
            magic4 == "FORM" || ext == "aiff" || ext == "aif" -> parseAiff(buffered, fileSizeBytes)
            (read >= 8 && String(hdr, 4, 4, Charsets.ISO_8859_1) == "ftyp") ||
                ext == "m4a" || ext == "mp4" || ext == "alac" || ext == "m4b" -> parseMp4(buffered, fileSizeBytes)
            else -> null
        }
    }

    // -------------------------------------------------------------------------
    // 1. FLAC (STREAMINFO + VORBIS_COMMENT + PICTURE)
    // -------------------------------------------------------------------------

    private fun parseFlac(stream: InputStream, fileSizeBytes: Long): DirectAudioTags? {
        val magic = ByteArray(4)
        if (readUpTo(stream, magic, 4) < 4 || String(magic, Charsets.ISO_8859_1) != "fLaC") return null

        var sampleRateHz = 0
        var bitDepth = 0
        var durationMs = 0L
        var bitrateKbps = 0
        var comments = VorbisTagAcc()
        var pictureBytes: ByteArray? = null

        while (true) {
            val b0 = stream.read()
            if (b0 < 0) break
            val isLast = (b0 and 0x80) != 0
            val blockType = b0 and 0x7F
            val lenBytes = ByteArray(3)
            if (readUpTo(stream, lenBytes, 3) < 3) break
            val blockLen = ((lenBytes[0].toInt() and 0xFF) shl 16) or
                ((lenBytes[1].toInt() and 0xFF) shl 8) or
                (lenBytes[2].toInt() and 0xFF)

            if (blockLen in 1..MAX_METADATA_READ_BYTES && (blockType == 0 || blockType == 4 || blockType == 6)) {
                val payload = readExact(stream, blockLen) ?: break
                when (blockType) {
                    0 -> if (payload.size >= 18) {
                        // STREAMINFO bytes 10..17: 20b sampleRate, 3b channels-1, 5b bps-1, 36b totalSamples
                        val packed = ((payload[10].toLong() and 0xFF) shl 56) or
                            ((payload[11].toLong() and 0xFF) shl 48) or
                            ((payload[12].toLong() and 0xFF) shl 40) or
                            ((payload[13].toLong() and 0xFF) shl 32) or
                            ((payload[14].toLong() and 0xFF) shl 24) or
                            ((payload[15].toLong() and 0xFF) shl 16) or
                            ((payload[16].toLong() and 0xFF) shl 8) or
                            (payload[17].toLong() and 0xFF)
                        sampleRateHz = ((packed ushr 44) and 0xFFFFFL).toInt()
                        bitDepth = (((packed ushr 36) and 0x1FL).toInt() + 1)
                        val totalSamples = packed and 0xFFFFFFFFFL
                        if (sampleRateHz > 0 && totalSamples > 0L) {
                            durationMs = (totalSamples * 1000L) / sampleRateHz
                            if (fileSizeBytes > 0L && durationMs > 0L) {
                                bitrateKbps = ((fileSizeBytes * 8L) / durationMs).toInt()
                            }
                        }
                    }
                    4 -> comments = parseVorbisCommentBlock(payload)
                    6 -> if (pictureBytes == null) {
                        pictureBytes = parseFlacPictureBlock(payload)
                    }
                }
            } else if (blockLen > 0) {
                skipFully(stream, blockLen.toLong())
            }

            if (isLast) break
        }

        val finalTitle = comments.title?.takeIf { it.isNotBlank() }
        val finalArtist = comments.artist?.takeIf { it.isNotBlank() }
        val finalAlbumArtist = comments.albumArtist?.takeIf { it.isNotBlank() }
        val finalAlbum = comments.album?.takeIf { it.isNotBlank() }
        if (finalTitle == null && finalArtist == null && finalAlbum == null && durationMs == 0L && pictureBytes == null &&
            comments.replayGainTrackDb == null && comments.replayGainAlbumDb == null
        ) {
            return null
        }

        return DirectAudioTags(
            title = finalTitle,
            artist = finalArtist,
            albumArtist = finalAlbumArtist,
            album = finalAlbum,
            trackNumber = comments.trackNumber,
            discNumber = comments.discNumber.coerceAtLeast(1),
            year = CatalogDeduplicator.sanitizeVerifiedYear(comments.year),
            genre = comments.genre.orEmpty(),
            durationMs = durationMs,
            sampleRateHz = sampleRateHz,
            bitDepth = bitDepth,
            bitrateKbps = bitrateKbps,
            pictureBytes = pictureBytes,
            formatLabel = "FLAC",
            replayGainTrackDb = comments.replayGainTrackDb,
            replayGainTrackPeak = comments.replayGainTrackPeak,
            replayGainAlbumDb = comments.replayGainAlbumDb,
            replayGainAlbumPeak = comments.replayGainAlbumPeak
        )
    }

    private class VorbisTagAcc(
        var title: String? = null,
        var artist: String? = null,
        var albumArtist: String? = null,
        var album: String? = null,
        var trackNumber: Int = 0,
        var discNumber: Int = 1,
        var year: String? = null,
        var genre: String? = null,
        var pictureBytes: ByteArray? = null,
        var replayGainTrackDb: Float? = null,
        var replayGainTrackPeak: Float? = null,
        var replayGainAlbumDb: Float? = null,
        var replayGainAlbumPeak: Float? = null
    )

    private fun parseVorbisCommentBlock(data: ByteArray, offsetStart: Int = 0): VorbisTagAcc {
        val acc = VorbisTagAcc()
        var pos = offsetStart
        if (pos + 4 > data.size) return acc
        val vendorLen = readUInt32LE(data, pos)
        pos += 4
        if (vendorLen < 0 || pos + vendorLen + 4 > data.size) return acc
        pos += vendorLen
        val count = readUInt32LE(data, pos)
        pos += 4

        val artistValues = mutableListOf<String>()
        val albumArtistValues = mutableListOf<String>()

        for (i in 0 until min(count, 256)) {
            if (pos + 4 > data.size) break
            val entryLen = readUInt32LE(data, pos)
            pos += 4
            if (entryLen <= 0 || pos + entryLen > data.size) break
            val raw = String(data, pos, entryLen, Charsets.UTF_8)
            pos += entryLen

            val eq = raw.indexOf('=')
            if (eq <= 0) continue
            val key = raw.substring(0, eq).trim().uppercase(Locale.ROOT)
            val valStr = CatalogDeduplicator.repairMojibakeSafely(raw.substring(eq + 1)).trim()
            if (valStr.isBlank()) continue

            when (key) {
                "TITLE" -> if (acc.title == null) acc.title = valStr
                "ARTIST", "PERFORMER" -> artistValues.add(valStr)
                "ALBUMARTIST", "ALBUM ARTIST", "ALBUM_ARTIST", "ENSEMBLE" -> albumArtistValues.add(valStr)
                "ALBUM" -> if (acc.album == null) acc.album = valStr
                "TRACKNUMBER", "TRACK" -> if (acc.trackNumber == 0) {
                    acc.trackNumber = CatalogDeduplicator.parseTrackNumber(valStr)
                }
                "DISCNUMBER", "DISC" -> {
                    val d = CatalogDeduplicator.parseTrackNumber(valStr)
                    if (d > 0) acc.discNumber = d
                }
                "DATE", "YEAR", "ORIGINALDATE", "ORIGINALYEAR" -> if (acc.year == null) acc.year = valStr
                "GENRE" -> if (acc.genre == null) acc.genre = normalizeGenreValue(valStr)
                "METADATA_BLOCK_PICTURE" -> if (acc.pictureBytes == null) {
                    runCatching {
                        val decoded = Base64.decode(valStr, Base64.DEFAULT)
                        acc.pictureBytes = parseFlacPictureBlock(decoded)
                    }
                }
                "REPLAYGAIN_TRACK_GAIN" -> if (acc.replayGainTrackDb == null) {
                    acc.replayGainTrackDb = ReplayGainCalculator.parseGainDbString(valStr)
                }
                "REPLAYGAIN_TRACK_PEAK" -> if (acc.replayGainTrackPeak == null) {
                    acc.replayGainTrackPeak = ReplayGainCalculator.parsePeakLinear(valStr)
                }
                "REPLAYGAIN_ALBUM_GAIN" -> if (acc.replayGainAlbumDb == null) {
                    acc.replayGainAlbumDb = ReplayGainCalculator.parseGainDbString(valStr)
                }
                "REPLAYGAIN_ALBUM_PEAK" -> if (acc.replayGainAlbumPeak == null) {
                    acc.replayGainAlbumPeak = ReplayGainCalculator.parsePeakLinear(valStr)
                }
                "R128_TRACK_GAIN" -> if (acc.replayGainTrackDb == null) {
                    acc.replayGainTrackDb = ReplayGainCalculator.parseR128Q78ToGainDb(valStr)
                }
                "R128_ALBUM_GAIN" -> if (acc.replayGainAlbumDb == null) {
                    acc.replayGainAlbumDb = ReplayGainCalculator.parseR128Q78ToGainDb(valStr)
                }
            }
        }

        if (artistValues.isNotEmpty()) {
            acc.artist = artistValues.distinct().joinToString(" & ")
        }
        if (albumArtistValues.isNotEmpty()) {
            acc.albumArtist = albumArtistValues.distinct().joinToString(" & ")
        }
        return acc
    }

    private fun parseFlacPictureBlock(data: ByteArray): ByteArray? {
        if (data.size < 32) return null
        var pos = 4 // pictureType
        val mimeLen = readUInt32BE(data, pos)
        if (mimeLen < 0L || mimeLen > data.size - 32) return null
        pos += 4 + mimeLen.toInt()
        if (pos < 0 || pos + 4 > data.size) return null
        val descLen = readUInt32BE(data, pos)
        if (descLen < 0L || descLen > data.size - pos - 20) return null
        pos += 4 + descLen.toInt() + 16 // width, height, depth, colors
        if (pos < 0 || pos + 4 > data.size) return null
        val picLen = readUInt32BE(data, pos)
        pos += 4
        if (picLen <= 0L || picLen > data.size - pos) return null
        return data.copyOfRange(pos, pos + picLen.toInt())
    }

    // -------------------------------------------------------------------------
    // 2. OGG / OPUS
    // -------------------------------------------------------------------------

    private fun parseOgg(stream: InputStream, ext: String): DirectAudioTags? {
        var sampleRateHz = if (ext == "opus") 48_000 else 0
        var formatLabel = if (ext == "opus") "OPUS" else "OGG"
        var comments = VorbisTagAcc()
        val packetBuf = java.io.ByteArrayOutputStream()
        var pagesSeen = 0

        while (pagesSeen < 16) {
            val pageHdr = ByteArray(27)
            if (readUpTo(stream, pageHdr, 27) < 27) break
            if (String(pageHdr, 0, 4, Charsets.ISO_8859_1) != "OggS") break
            val segCount = pageHdr[26].toInt() and 0xFF
            val segTable = readExact(stream, segCount) ?: break
            val payloadSize = segTable.sumOf { it.toInt() and 0xFF }
            val pagePayload = if (payloadSize > 0 && payloadSize <= MAX_METADATA_READ_BYTES) {
                readExact(stream, payloadSize) ?: break
            } else break
            pagesSeen++

            var offset = 0
            for (seg in segTable) {
                val len = seg.toInt() and 0xFF
                if (len > 0 && offset + len <= pagePayload.size) {
                    packetBuf.write(pagePayload, offset, len)
                }
                offset += len
                if (len < 255) {
                    val pkt = packetBuf.toByteArray()
                    packetBuf.reset()
                    if (pkt.size >= 8 && String(pkt, 0, 8, Charsets.ISO_8859_1) == "OpusHead") {
                        formatLabel = "OPUS"
                        sampleRateHz = 48_000
                    } else if (pkt.size >= 8 && String(pkt, 0, 8, Charsets.ISO_8859_1) == "OpusTags") {
                        formatLabel = "OPUS"
                        comments = parseVorbisCommentBlock(pkt, 8)
                        pagesSeen = 99
                        break
                    } else if (pkt.size >= 16 && pkt[0] == 1.toByte() &&
                        String(pkt, 1, 6, Charsets.ISO_8859_1) == "vorbis"
                    ) {
                        formatLabel = "OGG"
                        sampleRateHz = readUInt32LE(pkt, 12)
                    } else if (pkt.size >= 11 && pkt[0] == 3.toByte() &&
                        String(pkt, 1, 6, Charsets.ISO_8859_1) == "vorbis"
                    ) {
                        formatLabel = "OGG"
                        comments = parseVorbisCommentBlock(pkt, 7)
                        pagesSeen = 99
                        break
                    }
                }
            }
        }

        if (comments.title == null && comments.artist == null && comments.album == null &&
            comments.replayGainTrackDb == null && comments.replayGainAlbumDb == null
        ) return null
        return DirectAudioTags(
            title = comments.title,
            artist = comments.artist,
            albumArtist = comments.albumArtist,
            album = comments.album,
            trackNumber = comments.trackNumber,
            discNumber = comments.discNumber.coerceAtLeast(1),
            year = CatalogDeduplicator.sanitizeVerifiedYear(comments.year),
            genre = comments.genre.orEmpty(),
            sampleRateHz = sampleRateHz,
            pictureBytes = comments.pictureBytes,
            formatLabel = formatLabel,
            replayGainTrackDb = comments.replayGainTrackDb,
            replayGainTrackPeak = comments.replayGainTrackPeak,
            replayGainAlbumDb = comments.replayGainAlbumDb,
            replayGainAlbumPeak = comments.replayGainAlbumPeak
        )
    }

    // -------------------------------------------------------------------------
    // 3. MP3 ID3v2.2 / v2.3 / v2.4
    // -------------------------------------------------------------------------

    private fun parseId3v2(stream: InputStream, fileSizeBytes: Long, ext: String): DirectAudioTags? {
        val hdr = ByteArray(10)
        if (readUpTo(stream, hdr, 10) < 10) return null
        if (hdr[0] != 'I'.code.toByte() || hdr[1] != 'D'.code.toByte() || hdr[2] != '3'.code.toByte()) {
            return null
        }
        val major = hdr[3].toInt() and 0xFF
        val flags = hdr[5].toInt() and 0xFF
        val tagSize = readSynchsafe32(hdr, 6)
        if (tagSize <= 0 || tagSize > MAX_METADATA_READ_BYTES) return null

        val body = readExact(stream, tagSize) ?: return null
        var pos = 0
        if ((flags and 0x40) != 0 && body.size >= 4) {
            val extLen = if (major >= 4) readSynchsafe32(body, 0) else readUInt32BE(body, 0).toInt()
            pos += extLen.coerceIn(0, body.size)
        }

        var title: String? = null
        var artist: String? = null
        var albumArtist: String? = null
        var album: String? = null
        var trackNumber = 0
        var discNumber = 1
        var year: String? = null
        var genre: String? = null
        var durationMs = 0L
        var pictureBytes: ByteArray? = null
        var detectedMp4Format = "M4A"
        var replayGainTrackDb: Float? = null
        var replayGainTrackPeak: Float? = null
        var replayGainAlbumDb: Float? = null
        var replayGainAlbumPeak: Float? = null

        if (major == 2) {
            while (pos + 6 <= body.size) {
                val id = String(body, pos, 3, Charsets.ISO_8859_1)
                if (id.all { it == '\u0000' }) break
                val size = ((body[pos + 3].toInt() and 0xFF) shl 16) or
                    ((body[pos + 4].toInt() and 0xFF) shl 8) or
                    (body[pos + 5].toInt() and 0xFF)
                val end = pos + 6 + size
                if (size <= 0 || end > body.size) break
                when (id) {
                    "TT2" -> title = readId3TextFrame(body, pos + 6, end)
                    "TP1" -> artist = readId3TextFrame(body, pos + 6, end)
                    "TP2" -> albumArtist = readId3TextFrame(body, pos + 6, end)
                    "TAL" -> album = readId3TextFrame(body, pos + 6, end)
                    "TRK" -> trackNumber = CatalogDeduplicator.parseTrackNumber(readId3TextFrame(body, pos + 6, end))
                    "TPA" -> {
                        val d = CatalogDeduplicator.parseTrackNumber(readId3TextFrame(body, pos + 6, end))
                        if (d > 0) discNumber = d
                    }
                    "TYE" -> year = readId3TextFrame(body, pos + 6, end)
                    "TCO" -> genre = readId3TextFrame(body, pos + 6, end)
                }
                pos = end
            }
        } else {
            while (pos + 10 <= body.size) {
                val id = String(body, pos, 4, Charsets.ISO_8859_1)
                if (id.all { it == '\u0000' }) break
                val size = if (major >= 4) {
                    val hasHighBit = ((body[pos + 4].toInt() or body[pos + 5].toInt() or
                        body[pos + 6].toInt() or body[pos + 7].toInt()) and 0x80) != 0
                    val sync = readSynchsafe32(body, pos + 4)
                    val raw32 = readUInt32BE(body, pos + 4).toInt()
                    val rem = body.size - pos - 10
                    val syncOk = !hasHighBit && sync in 1..rem && isLikelyValidId3Next(body, pos + 10 + sync)
                    val rawOk = raw32 in 1..rem && isLikelyValidId3Next(body, pos + 10 + raw32)
                    when {
                        hasHighBit && raw32 in 1..rem -> raw32
                        syncOk -> sync
                        rawOk -> raw32
                        !hasHighBit && sync in 1..rem -> sync
                        else -> raw32
                    }
                } else {
                    readUInt32BE(body, pos + 4).toInt()
                }
                val fFlags = ((body[pos + 8].toInt() and 0xFF) shl 8) or (body[pos + 9].toInt() and 0xFF)
                val end = pos + 10 + size
                if (size <= 0 || end > body.size) break
                var pStart = pos + 10
                var pEnd = end
                // Skip compressed or encrypted frames safely
                val isCompressedOrEncrypted = if (major >= 4) {
                    (fFlags and 0x000C) != 0
                } else {
                    (fFlags and 0x00C0) != 0
                }
                if (isCompressedOrEncrypted) {
                    pos = end
                    continue
                }
                // Strip Grouping Identity byte if present
                val hasGrouping = if (major >= 4) (fFlags and 0x0040) != 0 else (fFlags and 0x0020) != 0
                if (hasGrouping && pStart < pEnd) {
                    pStart += 1
                }
                // Strip ID3v2.4 Data Length Indicator (4 synchsafe bytes before payload/unsync)
                val hasDataLengthIndicator = major >= 4 && (fFlags and 0x0001) != 0
                if (hasDataLengthIndicator && pStart + 4 <= pEnd) {
                    pStart += 4
                }
                val hasUnsync = (flags and 0x80) != 0 || (major >= 4 && (fFlags and 0x0002) != 0)
                val frameBuf = if (hasUnsync) {
                    val un = unsyncId3(body, pStart, pEnd)
                    pStart = 0
                    pEnd = un.size
                    un
                } else body

                when (id) {
                    "TIT2" -> title = readId3TextFrame(frameBuf, pStart, pEnd) ?: title
                    "TPE1" -> artist = readId3TextFrame(frameBuf, pStart, pEnd) ?: artist
                    "TPE2" -> albumArtist = readId3TextFrame(frameBuf, pStart, pEnd) ?: albumArtist
                    "TALB" -> album = readId3TextFrame(frameBuf, pStart, pEnd) ?: album
                    "TRCK" -> if (trackNumber == 0) {
                        trackNumber = CatalogDeduplicator.parseTrackNumber(readId3TextFrame(frameBuf, pStart, pEnd))
                    }
                    "TPOS" -> {
                        val d = CatalogDeduplicator.parseTrackNumber(readId3TextFrame(frameBuf, pStart, pEnd))
                        if (d > 0) discNumber = d
                    }
                    "TDRC", "TYER", "TDRL" -> if (year == null) {
                        year = readId3TextFrame(frameBuf, pStart, pEnd)
                    }
                    "TCON" -> if (genre == null) {
                        genre = normalizeGenreValue(readId3TextFrame(frameBuf, pStart, pEnd))
                    }
                    "TLEN" -> if (durationMs == 0L) {
                        durationMs = readId3TextFrame(frameBuf, pStart, pEnd)?.toLongOrNull()?.coerceAtLeast(0L) ?: 0L
                    }
                    "TXXX" -> {
                        val pair = readId3TxxxPair(frameBuf, pStart, pEnd)
                        if (pair != null) {
                            when (pair.first.trim().uppercase(Locale.ROOT)) {
                                "ALBUMARTIST", "ALBUM ARTIST", "ALBUM_ARTIST" ->
                                    if (albumArtist == null) albumArtist = pair.second
                                "ORIGINALYEAR", "ORIGINALDATE", "YEAR", "DATE" ->
                                    if (year == null) year = pair.second
                                "ARTISTS" ->
                                    if (artist == null) artist = pair.second
                                "REPLAYGAIN_TRACK_GAIN" ->
                                    if (replayGainTrackDb == null) replayGainTrackDb = ReplayGainCalculator.parseGainDbString(pair.second)
                                "REPLAYGAIN_TRACK_PEAK" ->
                                    if (replayGainTrackPeak == null) replayGainTrackPeak = ReplayGainCalculator.parsePeakLinear(pair.second)
                                "REPLAYGAIN_ALBUM_GAIN" ->
                                    if (replayGainAlbumDb == null) replayGainAlbumDb = ReplayGainCalculator.parseGainDbString(pair.second)
                                "REPLAYGAIN_ALBUM_PEAK" ->
                                    if (replayGainAlbumPeak == null) replayGainAlbumPeak = ReplayGainCalculator.parsePeakLinear(pair.second)
                            }
                        }
                    }
                    "APIC" -> if (pictureBytes == null) {
                        pictureBytes = readId3Apic(frameBuf, pStart, pEnd)
                    }
                }
                pos = end
            }
        }

        val bitrateKbps = if (fileSizeBytes > 0L && durationMs > 0L) {
            ((fileSizeBytes * 8L) / durationMs).toInt()
        } else 0

        if (title == null && artist == null && album == null && pictureBytes == null &&
            replayGainTrackDb == null && replayGainAlbumDb == null
        ) return null
        return DirectAudioTags(
            title = title,
            artist = artist,
            albumArtist = albumArtist,
            album = album,
            trackNumber = trackNumber,
            discNumber = discNumber,
            year = CatalogDeduplicator.sanitizeVerifiedYear(year),
            genre = normalizeGenreValue(genre),
            durationMs = durationMs,
            bitrateKbps = bitrateKbps,
            pictureBytes = pictureBytes,
            formatLabel = when (ext) {
                "flac" -> "FLAC"
                "wav" -> "WAV"
                "aiff", "aif" -> "AIFF"
                else -> "MP3"
            },
            replayGainTrackDb = replayGainTrackDb,
            replayGainTrackPeak = replayGainTrackPeak,
            replayGainAlbumDb = replayGainAlbumDb,
            replayGainAlbumPeak = replayGainAlbumPeak
        )
    }

    private fun readId3TextFrame(buf: ByteArray, start: Int, end: Int): String? {
        if (start >= end) return null
        val enc = buf[start].toInt() and 0xFF
        val decoded = decodeId3String(buf, start + 1, end, enc)
        val multiParts = decoded
            .split('\u0000')
            .map { CatalogDeduplicator.repairMojibakeSafely(it.replace(Regex("\\s+"), " ").trim()) }
            .filter { it.isNotBlank() }
            .distinct()
        return multiParts.joinToString(", ").takeIf { it.isNotBlank() }
    }

    private fun readId3TxxxPair(buf: ByteArray, start: Int, end: Int): Pair<String, String>? {
        if (start + 2 >= end) return null
        val enc = buf[start].toInt() and 0xFF
        val dEnd = findNullTerminatorEnd(buf, start + 1, end, enc) ?: return null
        val rawEnd = if (enc == 1 || enc == 2) (dEnd - 2).coerceAtLeast(start + 1) else (dEnd - 1).coerceAtLeast(start + 1)
        val desc = decodeId3String(buf, start + 1, rawEnd, enc).trim()
        val value = decodeId3String(buf, dEnd, end, enc).trim('\u0000', ' ')
        return if (desc.isNotBlank() && value.isNotBlank()) desc to CatalogDeduplicator.repairMojibakeSafely(value) else null
    }

    private fun readId3Apic(buf: ByteArray, start: Int, end: Int): ByteArray? {
        if (start + 4 >= end) return null
        val enc = buf[start].toInt() and 0xFF
        var pos = start + 1
        while (pos < end && buf[pos] != 0.toByte()) pos++
        pos++ // null after mime
        if (pos >= end) return null
        pos++ // picture type byte
        val descEnd = findNullTerminatorEnd(buf, pos, end, enc) ?: return null
        if (descEnd >= end) return null
        return buf.copyOfRange(descEnd, end)
    }

    // -------------------------------------------------------------------------
    // 4. MP4 / M4A / ALAC (mvhd + stsd/alac + udta/meta/ilst + freeform ----)
    // -------------------------------------------------------------------------

    private fun parseMp4Seekable(fis: FileInputStream, fileSizeBytes: Long): DirectAudioTags? {
        val ch = fis.channel
        val totalSize = runCatching { ch.size() }.getOrDefault(0L).let { if (it > 0L) it else fileSizeBytes }
        var pos = 0L
        var moovBytes: ByteArray? = null
        val atomHdr = ByteArray(8)
        val extHdr = ByteArray(8)

        while (totalSize <= 0L || pos + 8L <= totalSize) {
            ch.position(pos)
            if (readUpTo(fis, atomHdr, 8) < 8) break
            var size = readUInt32BE(atomHdr, 0)
            val name = String(atomHdr, 4, 4, Charsets.ISO_8859_1)
            var hdrLen = 8L
            if (size == 1L) {
                if (readUpTo(fis, extHdr, 8) < 8) break
                size = readUInt64BE(extHdr, 0)
                hdrLen = 16L
            } else if (size == 0L) {
                if (totalSize > pos) size = totalSize - pos else break
            }
            if (size < hdrLen) break
            val bodyLen = size - hdrLen
            if (name == "moov") {
                if (bodyLen in 1..MAX_METADATA_READ_BYTES.toLong()) {
                    moovBytes = readExact(fis, bodyLen.toInt())
                }
                break
            }
            pos += size
        }
        val moov = moovBytes ?: return null
        return parseMp4MoovBytes(moov, fileSizeBytes)
    }

    private fun parseMp4(stream: InputStream, fileSizeBytes: Long): DirectAudioTags? {
        var moovBytes: ByteArray? = null
        while (true) {
            val atomHdr = ByteArray(8)
            if (readUpTo(stream, atomHdr, 8) < 8) break
            var size = readUInt32BE(atomHdr, 0)
            val name = String(atomHdr, 4, 4, Charsets.ISO_8859_1)
            var hdrLen = 8
            if (size == 1L) {
                val ext = ByteArray(8)
                if (readUpTo(stream, ext, 8) < 8) break
                size = readUInt64BE(ext, 0)
                hdrLen = 16
            } else if (size == 0L) {
                break
            }
            val bodyLen = (size - hdrLen).coerceAtLeast(0L)
            if (name == "moov" && bodyLen <= MAX_METADATA_READ_BYTES) {
                moovBytes = readExact(stream, bodyLen.toInt())
                break
            } else if (name == "mdat") {
                if (bodyLen > MAX_MDAT_SKIP_BYTES) break
                skipFully(stream, bodyLen)
            } else {
                if (bodyLen > MAX_MDAT_SKIP_BYTES) break
                skipFully(stream, bodyLen)
            }
        }

        val moov = moovBytes ?: return null
        return parseMp4MoovBytes(moov, fileSizeBytes)
    }

    private fun isAsciiFourCc(buf: ByteArray, offset: Int): Boolean {
        if (offset < 0 || offset + 4 > buf.size) return false
        for (i in 0 until 4) {
            val c = buf[offset + i].toInt() and 0xFF
            if (c !in 0x20..0x7E && c != 0xA9) return false
        }
        return true
    }

    private fun parseMp4MoovBytes(moov: ByteArray, fileSizeBytes: Long): DirectAudioTags? {
        var title: String? = null
        var artist: String? = null
        var composer: String? = null
        var albumArtist: String? = null
        var album: String? = null
        var trackNumber = 0
        var discNumber = 1
        var year: String? = null
        var genre: String? = null
        var durationMs = 0L
        var sampleRateHz = 0
        var bitDepth = 0
        var mdhdTimescale = 0
        var pictureBytes: ByteArray? = null
        var detectedMp4Format = "M4A"
        var replayGainTrackDb: Float? = null
        var replayGainTrackPeak: Float? = null
        var replayGainAlbumDb: Float? = null
        var replayGainAlbumPeak: Float? = null

        fun parseAlacMagicCookie(buf: ByteArray, start: Int, end: Int) {
            var p = start
            while (p + 8 <= end) {
                val boxSz = readUInt32BE(buf, p).toInt()
                val boxName = String(buf, p + 4, 4, Charsets.ISO_8859_1)
                if (boxSz < 8 || p + boxSz > end) break
                if (boxName.equals("alac", ignoreCase = true) && p + 36 <= p + boxSz) {
                    // FullBox: size(4) + 'alac'(4) + versionFlags(4) + ALACSpecificConfig(24 bytes)
                    val cfgPos = p + 12
                    val cookieDepth = buf[cfgPos + 5].toInt() and 0xFF
                    val cookieRate = readUInt32BE(buf, cfgPos + 20).toInt()
                    if (cookieDepth in 8..32) bitDepth = cookieDepth
                    if (cookieRate in 8_000..384_000) sampleRateHz = cookieRate
                    return
                }
                p += boxSz
            }
        }

        fun parseItunesFreeform(buf: ByteArray, start: Int, end: Int) {
            var pos = start
            var meanStr = ""
            var nameStr = ""
            var valStr: String? = null
            while (pos + 8 <= end) {
                val sz = readUInt32BE(buf, pos).toInt()
                val atom = String(buf, pos + 4, 4, Charsets.ISO_8859_1)
                if (sz < 8 || pos + sz > end) break
                when (atom) {
                    "mean" -> if (pos + 12 < pos + sz) {
                        meanStr = String(buf, pos + 12, sz - 12, Charsets.UTF_8).trim()
                    }
                    "name" -> if (pos + 12 < pos + sz) {
                        nameStr = String(buf, pos + 12, sz - 12, Charsets.UTF_8).trim()
                    }
                    "data" -> if (pos + 16 <= pos + sz) {
                        val indicator = buf[pos + 11].toInt() and 0xFF
                        val cs = if (indicator == 2) Charsets.UTF_16BE else Charsets.UTF_8
                        valStr = CatalogDeduplicator.repairMojibakeSafely(
                            String(buf, pos + 16, sz - 16, cs)
                        ).trim().takeIf { it.isNotBlank() }
                    }
                }
                pos += sz
            }
            val value = valStr ?: return
            if (meanStr.isNotBlank() && !meanStr.contains("iTunes", ignoreCase = true) && !meanStr.contains("apple", ignoreCase = true)) {
                // Allow standard Picard/ffmpeg freeform tags regardless of mean namespace
            }
            when (nameStr.uppercase(Locale.ROOT)) {
                "ALBUMARTIST", "ALBUM ARTIST", "ALBUM_ARTIST" -> if (albumArtist == null) albumArtist = value
                "ARTISTS", "ARTIST" -> if (artist == null) artist = value
                "ORIGINALYEAR", "ORIGINALDATE", "DATE", "YEAR" -> if (year == null) year = value
                "GENRE" -> if (genre == null) genre = normalizeGenreValue(value)
                "TITLE" -> if (title == null) title = value
                "ALBUM" -> if (album == null) album = value
                "TRACKNUMBER" -> if (trackNumber == 0) trackNumber = CatalogDeduplicator.parseTrackNumber(value)
                "DISCNUMBER" -> {
                    val d = CatalogDeduplicator.parseTrackNumber(value)
                    if (d > 0) discNumber = d
                }
                "REPLAYGAIN_TRACK_GAIN" -> if (replayGainTrackDb == null) {
                    replayGainTrackDb = ReplayGainCalculator.parseGainDbString(value)
                }
                "REPLAYGAIN_TRACK_PEAK" -> if (replayGainTrackPeak == null) {
                    replayGainTrackPeak = ReplayGainCalculator.parsePeakLinear(value)
                }
                "REPLAYGAIN_ALBUM_GAIN" -> if (replayGainAlbumDb == null) {
                    replayGainAlbumDb = ReplayGainCalculator.parseGainDbString(value)
                }
                "REPLAYGAIN_ALBUM_PEAK" -> if (replayGainAlbumPeak == null) {
                    replayGainAlbumPeak = ReplayGainCalculator.parsePeakLinear(value)
                }
                "ITUNNORM" -> if (replayGainTrackDb == null) {
                    replayGainTrackDb = ReplayGainCalculator.parseAppleSoundCheckToGainDb(value)
                }
            }
        }

        fun walkBoxes(buf: ByteArray, start: Int, end: Int, depth: Int = 0) {
            if (depth > 8) return
            var pos = start
            while (pos + 8 <= end) {
                val szLong = readUInt32BE(buf, pos)
                val sz = szLong.toInt()
                val box = String(buf, pos + 4, 4, Charsets.ISO_8859_1)
                if (szLong < 8L || sz < 8 || pos + sz > end) break
                val cStart = pos + 8
                val cEnd = pos + sz
                when (box) {
                    "mvhd" -> if (cStart + 20 <= cEnd) {
                        val ver = buf[cStart].toInt() and 0xFF
                        if (ver == 0 && cStart + 20 <= cEnd) {
                            val scale = readUInt32BE(buf, cStart + 12)
                            val dur = readUInt32BE(buf, cStart + 16)
                            if (scale > 0L && dur > 0L) durationMs = (dur * 1000L) / scale
                        } else if (ver == 1 && cStart + 32 <= cEnd) {
                            val scale = readUInt32BE(buf, cStart + 20)
                            val dur = readUInt64BE(buf, cStart + 24)
                            if (scale > 0L && dur > 0L) durationMs = (dur * 1000L) / scale
                        }
                    }
                    "mdhd" -> if (cStart + 20 <= cEnd) {
                        val ver = buf[cStart].toInt() and 0xFF
                        val scale = if (ver == 0) readUInt32BE(buf, cStart + 12) else if (ver == 1 && cStart + 24 <= cEnd) readUInt32BE(buf, cStart + 20) else 0L
                        if (scale in 8_000L..384_000L && mdhdTimescale == 0) {
                            mdhdTimescale = scale.toInt()
                        }
                        if (durationMs == 0L && scale > 0L) {
                            val dur = if (ver == 0) readUInt32BE(buf, cStart + 16) else if (ver == 1 && cStart + 32 <= cEnd) readUInt64BE(buf, cStart + 24) else 0L
                            if (dur > 0L) durationMs = (dur * 1000L) / scale
                        }
                    }
                    "udta", "ilst", "trak", "mdia", "minf", "stbl" -> walkBoxes(buf, cStart, cEnd, depth + 1)
                    "stsd" -> if (cStart + 16 <= cEnd) {
                        var sPos = cStart + 8 // skip version/flags(4) + entry_count(4)
                        while (sPos + 8 <= cEnd) {
                            val entrySz = readUInt32BE(buf, sPos).toInt()
                            val codecFourCc = String(buf, sPos + 4, 4, Charsets.ISO_8859_1)
                            if (entrySz < 8 || sPos + entrySz > cEnd) break
                            val entryEnd = sPos + entrySz
                            if (sPos + 36 <= entryEnd) {
                                // AudioSampleEntry: sampleSize at +24 (uint16), sampleRate 16.16 at +32 (uint16 integer part)
                                val entrySampleSize = ((buf[sPos + 24].toInt() and 0xFF) shl 8) or (buf[sPos + 25].toInt() and 0xFF)
                                val entryRateHi = ((buf[sPos + 32].toInt() and 0xFF) shl 8) or (buf[sPos + 33].toInt() and 0xFF)
                                if (bitDepth == 0 && entrySampleSize in setOf(8, 16, 20, 24, 32)) {
                                    bitDepth = entrySampleSize
                                }
                                if (sampleRateHz == 0 && entryRateHi in 8_000..65_535) {
                                    sampleRateHz = entryRateHi
                                }
                            }
                            when (codecFourCc.lowercase(Locale.ROOT)) {
                                "ec-3", "ac-4", "dec3", "dac4" -> detectedMp4Format = "ATMOS"
                                "alac" -> {
                                    if (detectedMp4Format != "ATMOS") detectedMp4Format = "ALAC"
                                    if (sPos + 36 < entryEnd) {
                                        parseAlacMagicCookie(buf, sPos + 36, entryEnd)
                                    }
                                }
                                "flac", "fLaC".lowercase(Locale.ROOT) -> if (detectedMp4Format != "ATMOS") detectedMp4Format = "FLAC"
                                "opus" -> if (detectedMp4Format != "ATMOS") detectedMp4Format = "OPUS"
                            }
                            if (detectedMp4Format != "ATMOS") {
                                val entryTail = String(buf, sPos + 8, (entrySz - 8).coerceAtMost(256), Charsets.ISO_8859_1)
                                if ("dec3" in entryTail || "dac4" in entryTail || "ec-3" in entryTail || "ac-4" in entryTail) {
                                    detectedMp4Format = "ATMOS"
                                }
                            }
                            sPos = entryEnd
                        }
                    }
                    "meta" -> {
                        // Support both ISO FullBox meta (4-byte version/flags) and QuickTime meta (0-byte header)
                        val directChildLooksValid = cStart + 8 <= cEnd &&
                            readUInt32BE(buf, cStart) in 8L..(cEnd - cStart).toLong() &&
                            isAsciiFourCc(buf, cStart + 4)
                        val offsetMeta = if (directChildLooksValid) cStart else cStart + 4
                        if (offsetMeta + 8 <= cEnd) walkBoxes(buf, offsetMeta, cEnd, depth + 1)
                    }
                    "\u00A9nam" -> title = readMp4DataText(buf, cStart, cEnd) ?: title
                    "\u00A9ART" -> artist = readMp4DataText(buf, cStart, cEnd) ?: artist
                    "\u00A9wrt" -> composer = readMp4DataText(buf, cStart, cEnd) ?: composer
                    "aART" -> albumArtist = readMp4DataText(buf, cStart, cEnd) ?: albumArtist
                    "\u00A9alb" -> album = readMp4DataText(buf, cStart, cEnd) ?: album
                    "\u00A9day" -> year = readMp4DataText(buf, cStart, cEnd) ?: year
                    "\u00A9gen" -> genre = normalizeGenreValue(readMp4DataText(buf, cStart, cEnd)) .ifEmpty { genre }
                    "gnre" -> if (genre.isNullOrBlank()) {
                        val bin = readMp4DataRaw(buf, cStart, cEnd)
                        if (bin != null && bin.size >= 2) {
                            val code = (((bin[0].toInt() and 0xFF) shl 8) or (bin[1].toInt() and 0xFF)) - 1
                            if (code in ID3V1_GENRES.indices) {
                                genre = ID3V1_GENRES[code]
                            }
                        }
                    }
                    "trkn" -> {
                        val bin = readMp4DataRaw(buf, cStart, cEnd)
                        if (bin != null && bin.size >= 4) {
                            val n = ((bin[2].toInt() and 0xFF) shl 8) or (bin[3].toInt() and 0xFF)
                            if (n > 0) trackNumber = n
                        }
                    }
                    "disk" -> {
                        val bin = readMp4DataRaw(buf, cStart, cEnd)
                        if (bin != null && bin.size >= 4) {
                            val d = ((bin[2].toInt() and 0xFF) shl 8) or (bin[3].toInt() and 0xFF)
                            if (d > 0) discNumber = d
                        }
                    }
                    "covr" -> if (pictureBytes == null) {
                        pictureBytes = readMp4DataRaw(buf, cStart, cEnd)
                    }
                    "----" -> parseItunesFreeform(buf, cStart, cEnd)
                }
                pos += sz
            }
        }
        walkBoxes(moov, 0, moov.size)

        if (sampleRateHz == 0 && mdhdTimescale > 0) {
            sampleRateHz = mdhdTimescale
        }
        if (detectedMp4Format != "ALAC" && detectedMp4Format != "FLAC") {
            // Lossy AAC/Atmos does not have true PCM bit depth
            bitDepth = 0
        }
        val finalArtist = artist ?: composer
        val bitrateKbps = if (fileSizeBytes > 0L && durationMs > 0L) {
            ((fileSizeBytes * 8L) / durationMs).toInt()
        } else 0

        if (title == null && finalArtist == null && album == null && durationMs == 0L && pictureBytes == null &&
            detectedMp4Format == "M4A" && replayGainTrackDb == null && replayGainAlbumDb == null
        ) {
            return null
        }
        return DirectAudioTags(
            title = title,
            artist = finalArtist,
            albumArtist = albumArtist,
            album = album,
            trackNumber = trackNumber,
            discNumber = discNumber,
            year = CatalogDeduplicator.sanitizeVerifiedYear(year),
            genre = genre.orEmpty(),
            durationMs = durationMs,
            sampleRateHz = sampleRateHz,
            bitDepth = bitDepth,
            bitrateKbps = bitrateKbps,
            pictureBytes = pictureBytes,
            formatLabel = detectedMp4Format,
            replayGainTrackDb = replayGainTrackDb,
            replayGainTrackPeak = replayGainTrackPeak,
            replayGainAlbumDb = replayGainAlbumDb,
            replayGainAlbumPeak = replayGainAlbumPeak
        )
    }

    private fun readMp4DataRaw(buf: ByteArray, start: Int, end: Int): ByteArray? {
        var pos = start
        while (pos + 8 <= end) {
            val sz = readUInt32BE(buf, pos).toInt()
            val name = String(buf, pos + 4, 4, Charsets.ISO_8859_1)
            if (sz < 8 || pos + sz > end) break
            if (name == "data" && pos + 16 <= pos + sz) {
                return buf.copyOfRange(pos + 16, pos + sz)
            }
            pos += sz
        }
        return null
    }

    private fun readMp4DataText(buf: ByteArray, start: Int, end: Int): String? {
        var pos = start
        while (pos + 8 <= end) {
            val sz = readUInt32BE(buf, pos).toInt()
            val name = String(buf, pos + 4, 4, Charsets.ISO_8859_1)
            if (sz < 8 || pos + sz > end) break
            if (name == "data" && pos + 16 <= pos + sz) {
                val indicator = buf[pos + 11].toInt() and 0xFF
                val cs = if (indicator == 2) Charsets.UTF_16BE else Charsets.UTF_8
                val str = String(buf, pos + 16, sz - 16, cs)
                return CatalogDeduplicator.repairMojibakeSafely(str).trim('\u0000', ' ').takeIf { it.isNotBlank() }
            }
            pos += sz
        }
        return null
    }

    // -------------------------------------------------------------------------
    // 5. WAV (RIFF/WAVE + fmt + LIST INFO + embedded ID3v2) & AIFF (FORM/AIFF + COMM + ID3v2)
    // -------------------------------------------------------------------------

    private fun parseWav(stream: InputStream, fileSizeBytes: Long): DirectAudioTags? {
        val hdr = ByteArray(12)
        if (readUpTo(stream, hdr, 12) < 12) return null
        if (String(hdr, 0, 4, Charsets.ISO_8859_1) != "RIFF" || String(hdr, 8, 4, Charsets.ISO_8859_1) != "WAVE") {
            return null
        }
        var sampleRateHz = 0
        var bitDepth = 0
        var byteRate = 0L
        var dataBytes = 0L
        var infoTitle: String? = null
        var infoArtist: String? = null
        var infoAlbum: String? = null
        var infoYear: String? = null
        var infoGenre: String? = null
        var infoTrack = 0
        var id3Tags: DirectAudioTags? = null

        val chunkHdr = ByteArray(8)
        while (readUpTo(stream, chunkHdr, 8) == 8) {
            val id = String(chunkHdr, 0, 4, Charsets.ISO_8859_1)
            val sz = readUInt32LE(chunkHdr, 4).toLong() and 0xFFFFFFFFL
            val padded = sz + (sz and 1L)
            when {
                id == "fmt " && sz in 16..256 -> {
                    val fmt = readExact(stream, sz.toInt()) ?: break
                    sampleRateHz = readUInt32LE(fmt, 4)
                    byteRate = readUInt32LE(fmt, 8).toLong() and 0xFFFFFFFFL
                    bitDepth = ((fmt[14].toInt() and 0xFF) or ((fmt[15].toInt() and 0xFF) shl 8))
                    if (padded > sz) skipFully(stream, 1L)
                }
                id == "data" -> {
                    dataBytes = sz
                    if (padded > MAX_MDAT_SKIP_BYTES) break
                    skipFully(stream, padded)
                }
                id == "LIST" && sz in 4..65_536 -> {
                    val listBuf = readExact(stream, sz.toInt()) ?: break
                    if (padded > sz) skipFully(stream, 1L)
                    if (String(listBuf, 0, 4, Charsets.ISO_8859_1) == "INFO") {
                        var p = 4
                        while (p + 8 <= listBuf.size) {
                            val subId = String(listBuf, p, 4, Charsets.ISO_8859_1)
                            val subSz = readUInt32LE(listBuf, p + 4)
                            if (subSz < 0 || p + 8 + subSz > listBuf.size) break
                            val txt = CatalogDeduplicator.repairMojibakeSafely(
                                String(listBuf, p + 8, subSz, Charsets.UTF_8).trim('\u0000', ' ')
                            ).takeIf { it.isNotBlank() }
                            if (txt != null) {
                                when (subId) {
                                    "INAM" -> if (infoTitle == null) infoTitle = txt
                                    "IART" -> if (infoArtist == null) infoArtist = txt
                                    "IPRD" -> if (infoAlbum == null) infoAlbum = txt
                                    "ICRD" -> if (infoYear == null) infoYear = txt
                                    "IGNR" -> if (infoGenre == null) infoGenre = normalizeGenreValue(txt)
                                    "ITRK", "IPRT" -> if (infoTrack == 0) infoTrack = CatalogDeduplicator.parseTrackNumber(txt)
                                }
                            }
                            p += 8 + subSz + (subSz and 1)
                        }
                    }
                }
                (id.equals("id3 ", ignoreCase = true) || id.equals("id3", ignoreCase = true)) && sz in 10..MAX_METADATA_READ_BYTES.toLong() -> {
                    val id3Buf = readExact(stream, sz.toInt()) ?: break
                    if (padded > sz) skipFully(stream, 1L)
                    id3Tags = parseId3v2(ByteArrayInputStream(id3Buf), fileSizeBytes, "wav")
                }
                else -> {
                    if (padded > MAX_MDAT_SKIP_BYTES) break
                    skipFully(stream, padded)
                }
            }
        }

        val durationMs = if (byteRate > 0L && dataBytes > 0L) (dataBytes * 1000L) / byteRate else (id3Tags?.durationMs ?: 0L)
        val bitrateKbps = if (byteRate > 0L) ((byteRate * 8L) / 1000L).toInt() else (id3Tags?.bitrateKbps ?: 0)
        if (sampleRateHz == 0 && id3Tags == null && infoTitle == null) return null
        return DirectAudioTags(
            title = id3Tags?.title ?: infoTitle,
            artist = id3Tags?.artist ?: infoArtist,
            albumArtist = id3Tags?.albumArtist,
            album = id3Tags?.album ?: infoAlbum,
            trackNumber = if ((id3Tags?.trackNumber ?: 0) > 0) id3Tags!!.trackNumber else infoTrack,
            discNumber = id3Tags?.discNumber ?: 1,
            year = id3Tags?.year?.ifBlank { null } ?: CatalogDeduplicator.sanitizeVerifiedYear(infoYear),
            genre = id3Tags?.genre?.ifBlank { null } ?: infoGenre.orEmpty(),
            durationMs = durationMs,
            sampleRateHz = sampleRateHz,
            bitDepth = bitDepth,
            bitrateKbps = bitrateKbps,
            pictureBytes = id3Tags?.pictureBytes,
            formatLabel = "WAV"
        )
    }

    private fun parseAiff(stream: InputStream, fileSizeBytes: Long): DirectAudioTags? {
        val hdr = ByteArray(12)
        if (readUpTo(stream, hdr, 12) < 12) return null
        val formType = String(hdr, 8, 4, Charsets.ISO_8859_1)
        if (String(hdr, 0, 4, Charsets.ISO_8859_1) != "FORM" || (formType != "AIFF" && formType != "AIFC")) {
            return null
        }
        var bitDepth = 0
        var id3Tags: DirectAudioTags? = null
        val chunkHdr = ByteArray(8)
        while (readUpTo(stream, chunkHdr, 8) == 8) {
            val id = String(chunkHdr, 0, 4, Charsets.ISO_8859_1)
            val sz = readUInt32BE(chunkHdr, 4)
            val padded = sz + (sz and 1L)
            when {
                id == "COMM" && sz in 18..128 -> {
                    val comm = readExact(stream, sz.toInt()) ?: break
                    if (padded > sz) skipFully(stream, 1L)
                    bitDepth = ((comm[6].toInt() and 0xFF) shl 8) or (comm[7].toInt() and 0xFF)
                }
                id.trim().equals("ID3", ignoreCase = true) && sz in 10..MAX_METADATA_READ_BYTES.toLong() -> {
                    val id3Buf = readExact(stream, sz.toInt()) ?: break
                    if (padded > sz) skipFully(stream, 1L)
                    id3Tags = parseId3v2(ByteArrayInputStream(id3Buf), fileSizeBytes, "aiff")
                }
                else -> {
                    if (padded > MAX_MDAT_SKIP_BYTES) break
                    skipFully(stream, padded)
                }
            }
        }
        if (id3Tags == null && bitDepth == 0) return null
        return (id3Tags ?: DirectAudioTags()).copy(
            bitDepth = if (bitDepth > 0) bitDepth else (id3Tags?.bitDepth ?: 0),
            formatLabel = "AIFF"
        )
    }

    // -------------------------------------------------------------------------
    // 6. EBML / Matroska / WebM Audio & Raw MP3 Frame Parsers
    // -------------------------------------------------------------------------

    private data class EbmlVint(val value: Long, val length: Int, val rawId: Long, val isUnknown: Boolean)

    private fun readEbmlVint(stream: InputStream): EbmlVint? {
        val first = stream.read()
        if (first < 0) return null
        var mask = 0x80
        var len = 1
        while (len <= 8 && (first and mask) == 0) {
            mask = mask shr 1
            len++
        }
        if (len > 8) return null
        var value = (first and (mask - 1)).toLong()
        var rawId = first.toLong()
        var allOnes = (first and (mask - 1)) == (mask - 1)
        for (i in 1 until len) {
            val b = stream.read()
            if (b < 0) return null
            value = (value shl 8) or b.toLong()
            rawId = (rawId shl 8) or b.toLong()
            if (b != 0xFF) allOnes = false
        }
        return EbmlVint(value = value, length = len, rawId = rawId, isUnknown = allOnes)
    }

    private fun readEbmlVintFromBytes(buf: ByteArray, pos: Int, end: Int): EbmlVint? {
        if (pos >= end) return null
        val first = buf[pos].toInt() and 0xFF
        var mask = 0x80
        var len = 1
        while (len <= 8 && (first and mask) == 0) {
            mask = mask shr 1
            len++
        }
        if (len > 8 || pos + len > end) return null
        var value = (first and (mask - 1)).toLong()
        var rawId = first.toLong()
        var allOnes = (first and (mask - 1)) == (mask - 1)
        for (i in 1 until len) {
            val b = buf[pos + i].toInt() and 0xFF
            value = (value shl 8) or b.toLong()
            rawId = (rawId shl 8) or b.toLong()
            if (b != 0xFF) allOnes = false
        }
        return EbmlVint(value = value, length = len, rawId = rawId, isUnknown = allOnes)
    }

    private fun readEbmlUInt(buf: ByteArray, pos: Int, len: Int): Long {
        var v = 0L
        for (i in 0 until len.coerceAtMost(8)) {
            v = (v shl 8) or (buf[pos + i].toInt() and 0xFF).toLong()
        }
        return v
    }

    private fun readEbmlFloat(buf: ByteArray, pos: Int, len: Int): Double {
        return when (len) {
            4 -> java.lang.Float.intBitsToFloat(readUInt32BE(buf, pos).toInt()).toDouble()
            8 -> java.lang.Double.longBitsToDouble(readUInt64BE(buf, pos))
            else -> 0.0
        }
    }

    private fun parseEbmlAudio(stream: InputStream, fileSizeBytes: Long): DirectAudioTags? {
        val headerId = readEbmlVint(stream) ?: return null
        if (headerId.rawId != 0x1A45DFA3L) return null
        val headerSize = readEbmlVint(stream) ?: return null
        if (headerSize.isUnknown || headerSize.value !in 0..65_536L) return null
        skipFully(stream, headerSize.value)

        var timecodeScaleNs = 1_000_000L
        var rawDurationTicks = 0.0
        var codecId = ""
        var sampleRateHz = 0
        var bitDepth = 0
        var title: String? = null
        var artist: String? = null
        var albumArtist: String? = null
        var album: String? = null
        var year: String? = null
        var genre: String? = null
        var trackNumber = 0

        fun parseInfoBytes(buf: ByteArray) {
            var p = 0
            while (p < buf.size) {
                val id = readEbmlVintFromBytes(buf, p, buf.size) ?: break
                p += id.length
                val sz = readEbmlVintFromBytes(buf, p, buf.size) ?: break
                p += sz.length
                if (sz.isUnknown || sz.value < 0 || p + sz.value > buf.size) break
                val sLen = sz.value.toInt()
                when (id.rawId) {
                    0x2AD7B1L -> {
                        val scale = readEbmlUInt(buf, p, sLen)
                        if (scale > 0L) timecodeScaleNs = scale
                    }
                    0x4489L -> rawDurationTicks = readEbmlFloat(buf, p, sLen)
                }
                p += sLen
            }
        }

        fun parseAudioSettingsBytes(buf: ByteArray, start: Int, end: Int) {
            var p = start
            while (p < end) {
                val id = readEbmlVintFromBytes(buf, p, end) ?: break
                p += id.length
                val sz = readEbmlVintFromBytes(buf, p, end) ?: break
                p += sz.length
                if (sz.isUnknown || sz.value < 0 || p + sz.value > end) break
                val sLen = sz.value.toInt()
                when (id.rawId) {
                    0xB5L -> {
                        val sr = readEbmlFloat(buf, p, sLen).toInt()
                        if (sr > 0) sampleRateHz = sr
                    }
                    0x6264L -> {
                        val bd = readEbmlUInt(buf, p, sLen).toInt()
                        if (bd > 0) bitDepth = bd
                    }
                }
                p += sLen
            }
        }

        fun parseTrackEntryBytes(buf: ByteArray, start: Int, end: Int) {
            var p = start
            while (p < end) {
                val id = readEbmlVintFromBytes(buf, p, end) ?: break
                p += id.length
                val sz = readEbmlVintFromBytes(buf, p, end) ?: break
                p += sz.length
                if (sz.isUnknown || sz.value < 0 || p + sz.value > end) break
                val sLen = sz.value.toInt()
                when (id.rawId) {
                    0x86L -> if (codecId.isBlank()) {
                        codecId = String(buf, p, sLen, Charsets.UTF_8).trim('\u0000', ' ')
                    }
                    0xE1L -> parseAudioSettingsBytes(buf, p, p + sLen)
                }
                p += sLen
            }
        }

        fun parseTracksBytes(buf: ByteArray) {
            var p = 0
            while (p < buf.size) {
                val id = readEbmlVintFromBytes(buf, p, buf.size) ?: break
                p += id.length
                val sz = readEbmlVintFromBytes(buf, p, buf.size) ?: break
                p += sz.length
                if (sz.isUnknown || sz.value < 0 || p + sz.value > buf.size) break
                val sLen = sz.value.toInt()
                if (id.rawId == 0xAEL) {
                    parseTrackEntryBytes(buf, p, p + sLen)
                }
                p += sLen
            }
        }

        fun parseSimpleTag(buf: ByteArray, start: Int, end: Int) {
            var p = start
            var tagName = ""
            var tagValue = ""
            while (p < end) {
                val id = readEbmlVintFromBytes(buf, p, end) ?: break
                p += id.length
                val sz = readEbmlVintFromBytes(buf, p, end) ?: break
                p += sz.length
                if (sz.isUnknown || sz.value < 0 || p + sz.value > end) break
                val sLen = sz.value.toInt()
                when (id.rawId) {
                    0x45A3L -> tagName = String(buf, p, sLen, Charsets.UTF_8).trim('\u0000', ' ')
                    0x4487L -> tagValue = CatalogDeduplicator.repairMojibakeSafely(
                        String(buf, p, sLen, Charsets.UTF_8).trim('\u0000', ' ')
                    )
                    0x67C8L -> parseSimpleTag(buf, p, p + sLen)
                }
                p += sLen
            }
            if (tagName.isNotBlank() && tagValue.isNotBlank()) {
                when (tagName.trim().uppercase(Locale.ROOT)) {
                    "TITLE" -> if (title == null) title = tagValue
                    "ARTIST" -> if (artist == null) artist = tagValue
                    "ALBUM_ARTIST", "ALBUMARTIST" -> if (albumArtist == null) albumArtist = tagValue
                    "ALBUM" -> if (album == null) album = tagValue
                    "DATE_RELEASED", "DATE_RECORDED", "DATE", "YEAR" -> if (year == null) year = tagValue
                    "GENRE" -> if (genre == null) genre = normalizeGenreValue(tagValue)
                    "TRACKNUMBER", "PART_NUMBER", "TRACK" -> if (trackNumber == 0) {
                        trackNumber = CatalogDeduplicator.parseTrackNumber(tagValue)
                    }
                }
            }
        }

        fun parseTagsBytes(buf: ByteArray, start: Int = 0, end: Int = buf.size) {
            var p = start
            while (p < end) {
                val id = readEbmlVintFromBytes(buf, p, end) ?: break
                p += id.length
                val sz = readEbmlVintFromBytes(buf, p, end) ?: break
                p += sz.length
                if (sz.isUnknown || sz.value < 0 || p + sz.value > end) break
                val sLen = sz.value.toInt()
                when (id.rawId) {
                    0x7373L -> parseTagsBytes(buf, p, p + sLen)
                    0x67C8L -> parseSimpleTag(buf, p, p + sLen)
                }
                p += sLen
            }
        }

        val maxInspectBytes = 2 * 1024 * 1024L
        var safetyElements = 0
        while (safetyElements++ < 2048) {
            val elId = readEbmlVint(stream) ?: break
            val elSz = readEbmlVint(stream) ?: break
            when (elId.rawId) {
                0x18538067L -> {
                    // Segment wrapper: descend directly into children
                }
                0x1F43B675L -> {
                    // Cluster starts media payload; stop reading header/tags
                    break
                }
                0x1549A966L -> {
                    if (elSz.isUnknown || elSz.value !in 1..maxInspectBytes) break
                    val buf = readExact(stream, elSz.value.toInt()) ?: break
                    parseInfoBytes(buf)
                }
                0x1654AE6BL -> {
                    if (elSz.isUnknown || elSz.value !in 1..maxInspectBytes) break
                    val buf = readExact(stream, elSz.value.toInt()) ?: break
                    parseTracksBytes(buf)
                }
                0x1254C367L -> {
                    if (elSz.isUnknown || elSz.value !in 1..maxInspectBytes) break
                    val buf = readExact(stream, elSz.value.toInt()) ?: break
                    parseTagsBytes(buf)
                }
                else -> {
                    if (elSz.isUnknown || elSz.value > MAX_MDAT_SKIP_BYTES) break
                    skipFully(stream, elSz.value)
                }
            }
        }

        val durationMs = if (rawDurationTicks > 0.0 && timecodeScaleNs > 0L) {
            ((rawDurationTicks * timecodeScaleNs.toDouble()) / 1_000_000.0).toLong().coerceAtLeast(0L)
        } else 0L
        val formatLabel = when {
            codecId.contains("OPUS", ignoreCase = true) -> "OPUS"
            codecId.contains("VORBIS", ignoreCase = true) -> "OGG"
            codecId.contains("FLAC", ignoreCase = true) -> "FLAC"
            codecId.contains("ALAC", ignoreCase = true) -> "ALAC"
            codecId.contains("MPEG/L3", ignoreCase = true) -> "MP3"
            codecId.contains("AAC", ignoreCase = true) -> "AAC"
            codecId.contains("EAC3", ignoreCase = true) || codecId.contains("AC4", ignoreCase = true) -> "ATMOS"
            else -> "M4A"
        }
        val bitrateKbps = if (durationMs > 0L && fileSizeBytes > 0L) {
            ((fileSizeBytes * 8L) / durationMs).toInt().coerceAtLeast(0)
        } else 0

        if (durationMs <= 0L && codecId.isBlank() && sampleRateHz == 0 && title == null) return null
        return DirectAudioTags(
            title = title,
            artist = artist,
            albumArtist = albumArtist,
            album = album,
            trackNumber = trackNumber,
            year = CatalogDeduplicator.sanitizeVerifiedYear(year),
            genre = genre.orEmpty(),
            durationMs = durationMs,
            sampleRateHz = sampleRateHz,
            bitDepth = bitDepth,
            bitrateKbps = bitrateKbps,
            formatLabel = formatLabel
        )
    }

    private data class MpegFrameInfo(
        val offset: Int,
        val frameLength: Int,
        val sampleRateHz: Int,
        val bitrateKbps: Int,
        val samplesPerFrame: Int
    )

    private val MPEG1_L3_BITRATES = intArrayOf(0, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320, 0)
    private val MPEG2_L3_BITRATES = intArrayOf(0, 8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 144, 160, 0)
    private val MPEG_SAMPLE_RATES = arrayOf(
        intArrayOf(11025, 12000, 8000),   // MPEG 2.5 (ver 0)
        intArrayOf(),                     // reserved (ver 1)
        intArrayOf(22050, 24000, 16000),  // MPEG 2 (ver 2)
        intArrayOf(44100, 48000, 32000)   // MPEG 1 (ver 3)
    )

    private fun parseMpegFrameHeaderAt(buf: ByteArray, off: Int, len: Int): MpegFrameInfo? {
        if (off + 4 > len) return null
        val b0 = buf[off].toInt() and 0xFF
        val b1 = buf[off + 1].toInt() and 0xFF
        val b2 = buf[off + 2].toInt() and 0xFF
        if (b0 != 0xFF || (b1 and 0xE0) != 0xE0) return null
        val version = (b1 shr 3) and 0x03
        val layer = (b1 shr 1) and 0x03
        val bitrateIdx = (b2 shr 4) and 0x0F
        val srIdx = (b2 shr 2) and 0x03
        val padding = (b2 shr 1) and 0x01
        if (version == 1 || layer != 1 || bitrateIdx !in 1..14 || srIdx !in 0..2) return null
        val sampleRate = MPEG_SAMPLE_RATES[version][srIdx]
        val bitrateKbps = if (version == 3) MPEG1_L3_BITRATES[bitrateIdx] else MPEG2_L3_BITRATES[bitrateIdx]
        val samplesPerFrame = if (version == 3) 1152 else 576
        val factor = if (version == 3) 144_000 else 72_000
        val frameLength = (factor * bitrateKbps) / sampleRate + padding
        if (frameLength < 24) return null
        return MpegFrameInfo(off, frameLength, sampleRate, bitrateKbps, samplesPerFrame)
    }

    private fun findConsecutiveMpegFrames(buf: ByteArray, len: Int): MpegFrameInfo? {
        var i = 0
        while (i + 4 <= len) {
            val first = parseMpegFrameHeaderAt(buf, i, len)
            if (first != null) {
                val nextOff = first.offset + first.frameLength
                val second = parseMpegFrameHeaderAt(buf, nextOff, len)
                if (second != null && second.sampleRateHz == first.sampleRateHz) {
                    return first
                }
            }
            i++
        }
        return null
    }

    private fun findConsecutiveAdtsFrames(buf: ByteArray, len: Int): Boolean {
        var i = 0
        while (i + 7 <= len) {
            val b0 = buf[i].toInt() and 0xFF
            val b1 = buf[i + 1].toInt() and 0xFF
            if (b0 == 0xFF && (b1 and 0xF6) == 0xF0) {
                val srIdx = (buf[i + 2].toInt() shr 2) and 0x0F
                val frameLen = (((buf[i + 3].toInt() and 0x03) shl 11) or
                    ((buf[i + 4].toInt() and 0xFF) shl 3) or
                    ((buf[i + 5].toInt() and 0xE0) shr 5))
                if (srIdx <= 12 && frameLen in 7..8192 && i + frameLen + 2 <= len) {
                    val nb0 = buf[i + frameLen].toInt() and 0xFF
                    val nb1 = buf[i + frameLen + 1].toInt() and 0xFF
                    if (nb0 == 0xFF && (nb1 and 0xF6) == 0xF0) return true
                }
            }
            i++
        }
        return false
    }

    private fun parseRawMp3FrameHeader(stream: InputStream, fileSizeBytes: Long): DirectAudioTags? {
        val buf = ByteArray(4096)
        val n = readUpTo(stream, buf, buf.size)
        val frame = findConsecutiveMpegFrames(buf, n) ?: return null
        var durationMs = 0L

        val fStart = frame.offset
        val fEnd = min(n, fStart + frame.frameLength)
        for (p in fStart + 4 until (fEnd - 12)) {
            val tag4 = String(buf, p, 4, Charsets.ISO_8859_1)
            if (tag4 == "Xing" || tag4 == "Info") {
                val flags = readUInt32BE(buf, p + 4)
                if ((flags and 0x01L) != 0L && p + 12 <= fEnd) {
                    val framesCount = readUInt32BE(buf, p + 8)
                    if (framesCount in 1..2_000_000L) {
                        durationMs = (framesCount * frame.samplesPerFrame.toLong() * 1000L) / frame.sampleRateHz.toLong()
                    }
                }
                break
            }
            if (tag4 == "VBRI" && p + 18 <= fEnd) {
                val framesCount = readUInt32BE(buf, p + 14)
                if (framesCount in 1..2_000_000L) {
                    durationMs = (framesCount * frame.samplesPerFrame.toLong() * 1000L) / frame.sampleRateHz.toLong()
                }
                break
            }
        }
        if (durationMs <= 0L && fileSizeBytes > 0L && frame.bitrateKbps > 0) {
            durationMs = (fileSizeBytes * 8L) / frame.bitrateKbps.toLong()
        }
        val effectiveBitrateKbps = if (durationMs > 0L && fileSizeBytes > 0L) {
            ((fileSizeBytes * 8L) / durationMs).toInt().coerceAtLeast(frame.bitrateKbps)
        } else frame.bitrateKbps

        return DirectAudioTags(
            durationMs = durationMs,
            sampleRateHz = frame.sampleRateHz,
            bitDepth = 16,
            bitrateKbps = effectiveBitrateKbps,
            formatLabel = "MP3"
        )
    }

    // -------------------------------------------------------------------------
    // Binary & String Primitives
    // -------------------------------------------------------------------------

    private fun readUpTo(stream: InputStream, dest: ByteArray, len: Int): Int {
        var total = 0
        while (total < len) {
            val r = stream.read(dest, total, len - total)
            if (r <= 0) break
            total += r
        }
        return total
    }

    private fun readExact(stream: InputStream, len: Int): ByteArray? {
        if (len <= 0) return ByteArray(0)
        val out = ByteArray(len)
        return if (readUpTo(stream, out, len) == len) out else null
    }

    private fun skipFully(stream: InputStream, bytes: Long) {
        var rem = bytes
        while (rem > 0L) {
            val skipped = stream.skip(rem)
            if (skipped > 0L) {
                rem -= skipped
            } else {
                if (stream.read() < 0) break
                rem--
            }
        }
    }

    private fun readUInt32LE(b: ByteArray, pos: Int): Int =
        (b[pos].toInt() and 0xFF) or
            ((b[pos + 1].toInt() and 0xFF) shl 8) or
            ((b[pos + 2].toInt() and 0xFF) shl 16) or
            ((b[pos + 3].toInt() and 0xFF) shl 24)

    private fun readUInt32BE(b: ByteArray, pos: Int): Long =
        ((b[pos].toLong() and 0xFF) shl 24) or
            ((b[pos + 1].toLong() and 0xFF) shl 16) or
            ((b[pos + 2].toLong() and 0xFF) shl 8) or
            (b[pos + 3].toLong() and 0xFF)

    private fun readUInt64BE(b: ByteArray, pos: Int): Long =
        (readUInt32BE(b, pos) shl 32) or (readUInt32BE(b, pos + 4) and 0xFFFFFFFFL)

    private fun readSynchsafe32(b: ByteArray, pos: Int): Int =
        ((b[pos].toInt() and 0x7F) shl 21) or
            ((b[pos + 1].toInt() and 0x7F) shl 14) or
            ((b[pos + 2].toInt() and 0x7F) shl 7) or
            (b[pos + 3].toInt() and 0x7F)

    private fun unsyncId3(src: ByteArray, start: Int, end: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream(end - start)
        var i = start
        while (i < end) {
            val b = src[i].toInt() and 0xFF
            out.write(b)
            if (b == 0xFF && i + 1 < end && src[i + 1] == 0.toByte()) {
                i++
            }
            i++
        }
        return out.toByteArray()
    }

    private fun findNullTerminatorEnd(buf: ByteArray, start: Int, end: Int, encoding: Int): Int? {
        if (encoding == 1 || encoding == 2) {
            var p = start
            while (p + 1 < end) {
                if (buf[p] == 0.toByte() && buf[p + 1] == 0.toByte()) return p + 2
                p += 2
            }
        } else {
            for (p in start until end) {
                if (buf[p] == 0.toByte()) return p + 1
            }
        }
        return null
    }

    private fun isLikelyValidId3Next(body: ByteArray, nextPos: Int): Boolean {
        if (nextPos == body.size) return true
        if (nextPos < 0 || nextPos >= body.size) return false
        if (body[nextPos] == 0.toByte()) return true
        if (nextPos + 4 > body.size) return false
        for (i in 0 until 4) {
            val c = body[nextPos + i].toInt() and 0xFF
            if (c !in 'A'.code..'Z'.code && c !in '0'.code..'9'.code) return false
        }
        return true
    }

    private fun decodeId3String(buf: ByteArray, start: Int, end: Int, encoding: Int): String {
        if (start >= end) return ""
        return when (encoding) {
            0 -> String(buf, start, end - start, Charsets.ISO_8859_1)
            1 -> if (end - start >= 2) {
                val b0 = buf[start].toInt() and 0xFF
                val b1 = buf[start + 1].toInt() and 0xFF
                when {
                    b0 == 0xFF && b1 == 0xFE -> String(buf, start + 2, end - start - 2, Charsets.UTF_16LE)
                    b0 == 0xFE && b1 == 0xFF -> String(buf, start + 2, end - start - 2, Charsets.UTF_16BE)
                    b0 != 0 && b1 == 0 -> String(buf, start, end - start, Charsets.UTF_16LE)
                    else -> String(buf, start, end - start, Charsets.UTF_16BE)
                }
            } else ""
            2 -> String(buf, start, end - start, Charsets.UTF_16BE)
            else -> String(buf, start, end - start, Charsets.UTF_8)
        }
    }
}
