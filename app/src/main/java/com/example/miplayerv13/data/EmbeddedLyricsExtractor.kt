package com.example.miplayerv13.data

import android.content.Context
import android.net.Uri
import com.example.miplayerv13.components.EnhancedLrcParser
import com.example.miplayerv13.components.LyricLine
import com.example.miplayerv13.components.LyricWord
import com.example.miplayerv13.toLyricLine
import java.io.BufferedInputStream
import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.nio.charset.Charset
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/**
 * Lector nativo sin dependencias para letras incrustadas directamente en archivos de audio:
 * - MP3 (ID3v2.2 / v2.3 / v2.4: USLT, ULT, SYLT con marcas en ms, y TXXX LYRICS/UNSYNCEDLYRICS/SYNCEDLYRICS)
 * - M4A / MP4 / ALAC (átomo ©lyr dentro de moov/udta/meta/ilst)
 * - FLAC (bloque VORBIS_COMMENT: LYRICS, UNSYNCEDLYRICS, SYNCEDLYRICS)
 * - OGG / OPUS (cabeceras Vorbis/Opus comment)
 *
 * Detecta automáticamente si el contenido incrustado incluye LRC/A2 LRC o TTML sincronizados.
 */
object EmbeddedLyricsExtractor {

    private const val MAX_TAG_BUFFER_BYTES = 12 * 1024 * 1024

    data class EmbeddedLyricsResult(
        val lines: List<LyricLine>,
        val sourceLabel: String,
        val isSynced: Boolean
    )

    fun extractFromUri(context: Context, uriString: String, durationMs: Long = 0L): EmbeddedLyricsResult? {
        if (uriString.isBlank()) return null
        return try {
            val uri = Uri.parse(uriString)
            val stream = when (uri.scheme) {
                "file" -> {
                    val path = uri.path ?: return null
                    val f = File(path)
                    if (!f.exists() || !f.canRead()) return null
                    BufferedInputStream(FileInputStream(f), 16 * 1024)
                }
                "content" -> {
                    context.contentResolver.openInputStream(uri)?.let { BufferedInputStream(it, 16 * 1024) }
                        ?: return null
                }
                else -> {
                    val f = File(uriString)
                    if (f.exists() && f.canRead()) BufferedInputStream(FileInputStream(f), 16 * 1024) else return null
                }
            }
            stream.use { extractFromStream(it, uriString.substringAfterLast('.', ""), durationMs) }
        } catch (_: Exception) {
            null
        }
    }

    fun extractFromStream(
        rawStream: InputStream,
        extensionHint: String = "",
        durationMs: Long = 0L
    ): EmbeddedLyricsResult? {
        val buffered = if (rawStream is BufferedInputStream) rawStream else BufferedInputStream(rawStream, 16 * 1024)
        buffered.mark(16)
        val header = ByteArray(12)
        val readCount = readUpTo(buffered, header, 12)
        if (readCount < 4) return null
        buffered.reset()

        val magic4 = String(header, 0, 4, Charsets.ISO_8859_1)
        return when {
            magic4.startsWith("ID3") -> parseId3v2Stream(buffered, durationMs)
            magic4 == "fLaC" -> parseFlacStream(buffered, durationMs)
            magic4 == "OggS" -> parseOggStream(buffered, durationMs)
            readCount >= 8 && String(header, 4, 4, Charsets.ISO_8859_1) == "ftyp" -> parseMp4Stream(buffered, durationMs)
            extensionHint.equals("mp3", ignoreCase = true) -> parseId3v2Stream(buffered, durationMs)
            extensionHint.equals("flac", ignoreCase = true) -> parseFlacStream(buffered, durationMs)
            extensionHint.equals("m4a", ignoreCase = true) || extensionHint.equals("mp4", ignoreCase = true) ->
                parseMp4Stream(buffered, durationMs)
            else -> null
        }
    }

    // -------------------------------------------------------------------------
    // 1. MP3 ID3v2.2 / v2.3 / v2.4 (USLT, ULT, SYLT, TXXX)
    // -------------------------------------------------------------------------

    private fun parseId3v2Stream(stream: InputStream, durationMs: Long): EmbeddedLyricsResult? {
        val hdr = ByteArray(10)
        if (!readExact(stream, hdr, 10)) return null
        if (hdr[0] != 'I'.code.toByte() || hdr[1] != 'D'.code.toByte() || hdr[2] != '3'.code.toByte()) return null

        val majorVer = hdr[3].toInt() and 0xFF
        if (majorVer !in 2..4) return null
        val globalFlags = hdr[5].toInt() and 0xFF
        val globalUnsync = (globalFlags and 0x80) != 0
        val hasExtended = (globalFlags and 0x40) != 0 && majorVer >= 3
        val tagSize = readSyncSafeInt(hdr, 6).coerceIn(0, MAX_TAG_BUFFER_BYTES)
        if (tagSize <= 0) return null

        val rawTag = ByteArray(tagSize)
        val actuallyRead = readUpTo(stream, rawTag, tagSize)
        if (actuallyRead <= 0) return null

        val data = if (globalUnsync && majorVer < 4) deUnsynchronize(rawTag, actuallyRead) else rawTag.copyOf(actuallyRead)
        var pos = 0

        if (hasExtended && pos + 4 <= data.size) {
            val extSize = if (majorVer == 4) {
                readSyncSafeInt(data, pos)
            } else {
                readIntBE(data, pos) + 4
            }
            if (extSize in 4..(data.size - pos)) {
                pos += extSize
            }
        }

        var bestSylt: EmbeddedLyricsResult? = null
        val priorityTextCandidates = mutableListOf<String>()
        val textCandidates = mutableListOf<String>()

        while (pos < data.size) {
            if (data[pos] == 0.toByte()) break

            if (majorVer == 2) {
                if (pos + 6 > data.size) break
                val frameId = String(data, pos, 3, Charsets.ISO_8859_1)
                val frameSize = ((data[pos + 3].toInt() and 0xFF) shl 16) or
                    ((data[pos + 4].toInt() and 0xFF) shl 8) or
                    (data[pos + 5].toInt() and 0xFF)
                pos += 6
                if (frameSize <= 0 || pos + frameSize > data.size) break
                if (frameId == "ULT") {
                    extractUsltText(data, pos, pos + frameSize)?.let { textCandidates.add(it) }
                }
                pos += frameSize
            } else {
                if (pos + 10 > data.size) break
                val frameId = String(data, pos, 4, Charsets.ISO_8859_1)
                if (!frameId.all { it in 'A'..'Z' || it in '0'..'9' }) break

                var frameSize = if (majorVer == 4) {
                    val hasHighBit = ((data[pos + 4].toInt() or data[pos + 5].toInt() or
                        data[pos + 6].toInt() or data[pos + 7].toInt()) and 0x80) != 0
                    val sync = readSyncSafeInt(data, pos + 4)
                    val raw32 = readIntBE(data, pos + 4)
                    val rem = data.size - pos - 10
                    val syncValid = !hasHighBit && sync in 1..rem && isLikelyNextId3Frame(data, pos + 10 + sync)
                    val rawValid = raw32 in 1..rem && isLikelyNextId3Frame(data, pos + 10 + raw32)
                    when {
                        hasHighBit && raw32 in 1..rem -> raw32
                        syncValid -> sync
                        rawValid -> raw32
                        !hasHighBit && sync in 1..rem -> sync
                        raw32 in 1..rem -> raw32
                        else -> sync
                    }
                } else {
                    readIntBE(data, pos + 4)
                }
                val flagsLow = data[pos + 9].toInt() and 0xFF
                pos += 10
                if (frameSize <= 0 || pos + frameSize > data.size) break

                val frameEnd = pos + frameSize
                var payloadStart = pos
                var payloadEnd = frameEnd

                val skipCompressedOrEncrypted = if (majorVer == 3) {
                    (flagsLow and 0xC0) != 0
                } else {
                    (flagsLow and 0x0C) != 0
                }

                if (!skipCompressedOrEncrypted) {
                    val frameBytes = if (majorVer == 4 && (flagsLow and 0x02) != 0) {
                        val slice = deUnsynchronize(data.copyOfRange(payloadStart, payloadEnd), payloadEnd - payloadStart)
                        payloadStart = 0
                        payloadEnd = slice.size
                        slice
                    } else {
                        data
                    }
                    if (majorVer == 3 && (flagsLow and 0x20) != 0 && payloadStart + 1 <= payloadEnd) {
                        payloadStart += 1
                    } else if (majorVer == 4) {
                        if ((flagsLow and 0x40) != 0 && payloadStart + 1 <= payloadEnd) payloadStart += 1
                        if ((flagsLow and 0x01) != 0 && payloadStart + 4 <= payloadEnd) payloadStart += 4
                    }

                    when (frameId) {
                        "USLT" -> extractUsltText(frameBytes, payloadStart, payloadEnd)?.let { textCandidates.add(it) }
                        "SYLT" -> {
                            val syltLines = extractSyltLines(frameBytes, payloadStart, payloadEnd, durationMs)
                            if (syltLines.isNotEmpty() && bestSylt == null) {
                                val hasWordSync = syltLines.any { it.words.isNotEmpty() }
                                bestSylt = EmbeddedLyricsResult(
                                    lines = syltLines,
                                    sourceLabel = if (hasWordSync) "Incrustada · Palabra a palabra" else "Incrustada · Frase por frase",
                                    isSynced = true
                                )
                            }
                        }
                        "TXXX" -> extractTxxxLyrics(frameBytes, payloadStart, payloadEnd)?.let { (isPriority, txt) ->
                            if (isPriority) priorityTextCandidates.add(txt) else textCandidates.add(txt)
                        }
                    }
                }
                pos = frameEnd
            }
        }

        val parsedPriority = priorityTextCandidates.mapNotNull { parseTagText(it, durationMs) }
        val parsedTextCandidates = textCandidates.mapNotNull { parseTagText(it, durationMs) }
        val allParsed = parsedPriority + parsedTextCandidates
        // Prefer BITCHORD_LYRICS or word-synced USLT/TXXX over basic SYLT, otherwise SYLT, otherwise plain
        parsedPriority.firstOrNull { res -> res.lines.any { it.words.isNotEmpty() } }?.let { return it }
        parsedPriority.firstOrNull { it.isSynced }?.let { return it }
        val bestWordSynced = allParsed.firstOrNull { res -> res.lines.any { it.words.isNotEmpty() } }
        if (bestWordSynced != null) return bestWordSynced
        if (bestSylt != null) return bestSylt
        return allParsed.firstOrNull { it.isSynced } ?: allParsed.firstOrNull()
    }

    private fun extractUsltText(buf: ByteArray, start: Int, end: Int): String? {
        if (start + 4 >= end) return null
        val encoding = buf[start].toInt() and 0xFF
        val contentStart = start + 4 // encoding(1) + language(3)
        val inheritedLittleEndian = detectUtf16LittleEndian(buf, contentStart, end)
        val descEnd = findNullTerminatorEnd(buf, contentStart, end, encoding) ?: contentStart
        val candidate = if (descEnd < end) {
            decodeId3String(buf, descEnd, end, encoding, inheritedLittleEndian).trim('\u0000', ' ', '\r', '\n')
        } else ""
        if (candidate.isNotBlank()) return candidate

        // Algunos taggers omiten el descriptor nulo y solo ponen '\0' final tras la letra
        val whole = decodeId3String(buf, contentStart, end, encoding, inheritedLittleEndian)
            .trim('\u0000', ' ', '\r', '\n')
        return if (whole.contains('\n') || whole.length > 24) whole else null
    }

    private fun extractTxxxLyrics(buf: ByteArray, start: Int, end: Int): Pair<Boolean, String>? {
        if (start + 2 >= end) return null
        val encoding = buf[start].toInt() and 0xFF
        val descStart = start + 1
        val descEnd = findNullTerminatorEnd(buf, descStart, end, encoding) ?: return null
        val descRawEnd = if (encoding == 1 || encoding == 2) (descEnd - 2).coerceAtLeast(descStart) else (descEnd - 1).coerceAtLeast(descStart)
        val leHint = detectUtf16LittleEndian(buf, descStart, end)
        val desc = decodeId3String(buf, descStart, descRawEnd, encoding, leHint).trim().uppercase(Locale.ROOT)
        val priorityKeys = setOf("BITCHORD_LYRICS", "BITCHORD LYRICS")
        val validKeys = priorityKeys + setOf(
            "LYRICS", "UNSYNCEDLYRICS", "UNSYNCED LYRICS", "UNSYNCED_LYRICS", "LYRICS_UNSYNCED",
            "SYNCEDLYRICS", "SYNCED LYRICS", "SYNCED_LYRICS", "LYRICS_SYNCED",
            "UNSYNCHRONISED LYRICS", "SYNCHRONISED LYRICS", "LYRIC", "LRC", "ITUNESLYRICS"
        )
        if (desc !in validKeys) return null
        val value = decodeId3String(buf, descEnd, end, encoding, leHint).trim('\u0000', ' ', '\r', '\n').ifBlank { null }
            ?: return null
        return (desc in priorityKeys) to value
    }

    private fun extractSyltLines(buf: ByteArray, start: Int, end: Int, durationMs: Long): List<LyricLine> {
        if (start + 6 >= end) return emptyList()
        val encoding = buf[start].toInt() and 0xFF
        val timeStampFormat = buf[start + 4].toInt() and 0xFF
        if (timeStampFormat != 2) return emptyList() // 2 = milliseconds
        val leHint = detectUtf16LittleEndian(buf, start + 6, end)
        var cursor = findNullTerminatorEnd(buf, start + 6, end, encoding) ?: (start + 6)

        data class SyltToken(val timeMs: Long, val chunk: String)
        val tokens = mutableListOf<SyltToken>()

        while (cursor < end) {
            val termEnd = findNullTerminatorEnd(buf, cursor, end, encoding) ?: break
            val rawStrEnd = if (encoding == 1 || encoding == 2) (termEnd - 2).coerceAtLeast(cursor) else (termEnd - 1).coerceAtLeast(cursor)
            if (termEnd + 4 > end) break
            val textChunk = decodeId3String(buf, cursor, rawStrEnd, encoding, leHint)
            val stampMs = readUInt32BE(buf, termEnd)
            tokens.add(SyltToken(stampMs, textChunk))
            cursor = termEnd + 4
        }
        if (tokens.isEmpty()) return emptyList()

        // Si ningún token trae saltos de línea pero contienen frases completas, emitir frase por frase
        val hasNewlineTokens = tokens.any { '\n' in it.chunk || '\r' in it.chunk }
        if (!hasNewlineTokens && tokens.size >= 2 && tokens.count { it.chunk.trim().contains(' ') } >= (tokens.size / 2).coerceAtLeast(1)) {
            return tokens.mapIndexedNotNull { idx, tok ->
                val cleanPhrase = tok.chunk.replace(Regex("""\s+"""), " ").trim()
                if (cleanPhrase.isBlank()) null
                else {
                    val nxt = tokens.getOrNull(idx + 1)?.timeMs ?: (durationMs.takeIf { it > tok.timeMs } ?: (tok.timeMs + 3500L))
                    LyricLine(
                        startMs = tok.timeMs,
                        endMs = max(min(nxt, tok.timeMs + 6500L), tok.timeMs + 350L),
                        rawText = cleanPhrase,
                        words = emptyList()
                    )
                }
            }
        }

        val builtLines = mutableListOf<LyricLine>()
        val curRuns = mutableListOf<IzemLyricsEngine.TimedRun>()

        fun flushCurLine(nextStartMs: Long) {
            if (curRuns.isEmpty()) return
            val fixedRuns = curRuns.mapIndexed { idx, r ->
                val inferredEnd = curRuns.getOrNull(idx + 1)?.startMs ?: min(max(nextStartMs, r.startMs + 350L), r.startMs + 2500L)
                r.copy(endMs = max(inferredEnd, r.startMs + 40L))
            }
            val explicitSpacing = fixedRuns.any { it.rawText.any(Char::isWhitespace) }
            val words = IzemLyricsEngine.wordsFromRuns(fixedRuns, spacingIsExplicit = explicitSpacing)
            val lineText = fixedRuns.joinToString(if (explicitSpacing) "" else " ") { it.rawText }
                .replace(Regex("""\s+"""), " ")
                .trim()
            if (lineText.isNotBlank()) {
                val finalWords = if (words.size >= 2 || (fixedRuns.size == 1 && !lineText.contains(' ') && words.size == 1)) words else emptyList()
                val startMs = fixedRuns.first().startMs
                val endMs = max(fixedRuns.last().endMs, startMs + 350L)
                builtLines.add(LyricLine(startMs = startMs, endMs = endMs, rawText = lineText, words = finalWords))
            }
            curRuns.clear()
        }

        for (i in tokens.indices) {
            val tok = tokens[i]
            val normalized = tok.chunk.replace("\r\n", "\n").replace('\r', '\n')
            val segments = normalized.split('\n')
            for (sIdx in segments.indices) {
                if (sIdx > 0) {
                    flushCurLine(tok.timeMs)
                }
                val part = segments[sIdx]
                if (part.isNotEmpty()) {
                    curRuns.add(IzemLyricsEngine.TimedRun(tok.timeMs, tok.timeMs + 400L, part))
                }
            }
        }
        flushCurLine(durationMs.takeIf { it > 0L } ?: ((tokens.lastOrNull()?.timeMs ?: 0L) + 3500L))
        return builtLines
    }

    // -------------------------------------------------------------------------
    // 2. FLAC VORBIS_COMMENT Parser
    // -------------------------------------------------------------------------

    private fun parseFlacStream(stream: InputStream, durationMs: Long): EmbeddedLyricsResult? {
        val sig = ByteArray(4)
        if (!readExact(stream, sig, 4)) return null
        if (String(sig, Charsets.ISO_8859_1) != "fLaC") return null

        val header = ByteArray(4)
        while (readExact(stream, header, 4)) {
            val isLast = (header[0].toInt() and 0x80) != 0
            val blockType = header[0].toInt() and 0x7F
            val length = ((header[1].toInt() and 0xFF) shl 16) or
                ((header[2].toInt() and 0xFF) shl 8) or
                (header[3].toInt() and 0xFF)
            if (length < 0) break

            if (blockType == 4 && length <= MAX_TAG_BUFFER_BYTES) {
                val payload = ByteArray(length)
                if (!readExact(stream, payload, length)) break
                val tags = parseVorbisCommentBlock(payload, 0)
                pickBestLyricsFromMap(tags, durationMs)?.let { return it }
            } else {
                if (!skipExactly(stream, length.toLong())) break
            }
            if (isLast) break
        }
        return null
    }

    // -------------------------------------------------------------------------
    // 3. OGG / OPUS Vorbis Comment Parser (reensamblado de paquetes por página OggS)
    // -------------------------------------------------------------------------

    private fun parseOggStream(stream: InputStream, durationMs: Long): EmbeddedLyricsResult? {
        val packetBuf = java.io.ByteArrayOutputStream()
        var pagesSeen = 0
        while (pagesSeen < 32) {
            val pageHdr = ByteArray(27)
            if (!readExact(stream, pageHdr, 27)) break
            if (String(pageHdr, 0, 4, Charsets.ISO_8859_1) != "OggS") break
            val segCount = pageHdr[26].toInt() and 0xFF
            val segTable = ByteArray(segCount)
            if (!readExact(stream, segTable, segCount)) break
            val payloadSize = segTable.sumOf { it.toInt() and 0xFF }
            if (payloadSize < 0 || payloadSize > MAX_TAG_BUFFER_BYTES) break
            val pagePayload = ByteArray(payloadSize)
            if (payloadSize > 0 && !readExact(stream, pagePayload, payloadSize)) break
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
                    if (pkt.size >= 8 && String(pkt, 0, 8, Charsets.ISO_8859_1) == "OpusTags") {
                        val tags = parseVorbisCommentBlock(pkt, 8)
                        pickBestLyricsFromMap(tags, durationMs)?.let { return it }
                        return null
                    } else if (pkt.size >= 7 && pkt[0] == 0x03.toByte() &&
                        String(pkt, 1, 6, Charsets.ISO_8859_1) == "vorbis"
                    ) {
                        val tags = parseVorbisCommentBlock(pkt, 7)
                        pickBestLyricsFromMap(tags, durationMs)?.let { return it }
                        return null
                    }
                }
            }
        }
        return null
    }

    private fun parseVorbisCommentBlock(data: ByteArray, startOffset: Int): Map<String, MutableList<String>> {
        val result = LinkedHashMap<String, MutableList<String>>()
        var pos = startOffset
        if (pos + 4 > data.size) return result
        val vendorLen = readIntLE(data, pos)
        pos += 4
        if (vendorLen < 0 || pos + vendorLen + 4 > data.size) return result
        pos += vendorLen
        val count = readIntLE(data, pos).coerceIn(0, 4096)
        pos += 4
        val acceptedKeys = setOf(
            "BITCHORD_LYRICS", "BITCHORD LYRICS",
            "LYRICS", "LYRIC", "LRC",
            "UNSYNCEDLYRICS", "UNSYNCED LYRICS", "UNSYNCED_LYRICS", "LYRICS_UNSYNCED", "UNSYNCHRONISED LYRICS",
            "SYNCEDLYRICS", "SYNCED LYRICS", "SYNCED_LYRICS", "LYRICS_SYNCED", "SYNCHRONISED LYRICS",
            "SYLT", "USLT"
        )
        for (i in 0 until count) {
            if (pos + 4 > data.size) break
            val commentLen = readIntLE(data, pos)
            pos += 4
            if (commentLen < 0 || pos + commentLen > data.size) break
            val entry = String(data, pos, commentLen, Charsets.UTF_8)
            pos += commentLen
            val eq = entry.indexOf('=')
            if (eq > 0) {
                val key = entry.substring(0, eq).trim().uppercase(Locale.ROOT)
                val value = entry.substring(eq + 1)
                if (key in acceptedKeys && value.isNotBlank()) {
                    result.getOrPut(key) { mutableListOf() }.add(value)
                }
            }
        }
        return result
    }

    // -------------------------------------------------------------------------
    // 4. MP4 / M4A (moov -> udta -> meta -> ilst -> ©lyr / ---- BITCHORD_LYRICS) Parser
    // -------------------------------------------------------------------------

    private fun parseMp4Stream(stream: InputStream, durationMs: Long): EmbeddedLyricsResult? {
        val candidates = mutableListOf<Pair<Boolean, String>>()
        walkMp4Boxes(stream, Long.MAX_VALUE, depth = 0, candidates = candidates)
        if (candidates.isEmpty()) return null
        val priorityParsed = candidates.filter { it.first }.mapNotNull { parseTagText(it.second, durationMs) }
        val otherParsed = candidates.filterNot { it.first }.mapNotNull { parseTagText(it.second, durationMs) }
        val allParsed = priorityParsed + otherParsed
        return priorityParsed.firstOrNull { r -> r.lines.any { it.words.isNotEmpty() } }
            ?: priorityParsed.firstOrNull { it.isSynced }
            ?: allParsed.firstOrNull { r -> r.lines.any { it.words.isNotEmpty() } }
            ?: allParsed.firstOrNull { it.isSynced }
            ?: allParsed.firstOrNull()
    }

    private fun walkMp4Boxes(
        stream: InputStream,
        remainingInContainer: Long,
        depth: Int,
        candidates: MutableList<Pair<Boolean, String>>
    ) {
        if (depth > 6) return
        var left = remainingInContainer
        val boxHdr = ByteArray(8)
        while (left >= 8L) {
            if (!readExact(stream, boxHdr, 8)) return
            val size32 = readUInt32BE(boxHdr, 0)
            val boxType = String(boxHdr, 4, 4, Charsets.ISO_8859_1)

            var headerBytes = 8L
            val boxSize: Long = when (size32) {
                0L -> left
                1L -> {
                    val ext = ByteArray(8)
                    if (!readExact(stream, ext, 8)) return
                    headerBytes = 16L
                    readLongBE(ext, 0)
                }
                else -> size32
            }
            if (boxSize < headerBytes) return
            val payloadSize = (boxSize - headerBytes).coerceAtLeast(0L)
            if (left != Long.MAX_VALUE && boxSize > left) return

            val isLyrBox = (boxHdr[4] == 0xA9.toByte() && boxType.substring(1) == "lyr") || boxType == "----"
            when {
                isLyrBox && boxType != "----" -> {
                    if (payloadSize in 16L..MAX_TAG_BUFFER_BYTES.toLong()) {
                        val payload = ByteArray(payloadSize.toInt())
                        if (!readExact(stream, payload, payload.size)) return
                        extractMp4DataAtomText(payload)?.let { rawLyrics ->
                            candidates.add(false to rawLyrics)
                        }
                    } else {
                        if (!skipExactly(stream, payloadSize)) return
                    }
                }
                boxType == "----" -> {
                    if (payloadSize in 24L..MAX_TAG_BUFFER_BYTES.toLong()) {
                        val payload = ByteArray(payloadSize.toInt())
                        if (!readExact(stream, payload, payload.size)) return
                        extractMp4FreeformLyrics(payload)?.let { candidates.add(it) }
                    } else {
                        if (!skipExactly(stream, payloadSize)) return
                    }
                }
                boxType == "meta" -> {
                    // FullBox: skip 4-byte version/flags before child atoms
                    if (payloadSize >= 4L) {
                        if (!skipExactly(stream, 4L)) return
                        walkMp4Boxes(stream, payloadSize - 4L, depth + 1, candidates)
                    } else {
                        if (!skipExactly(stream, payloadSize)) return
                    }
                }
                boxType == "moov" || boxType == "udta" || boxType == "ilst" -> {
                    walkMp4Boxes(stream, payloadSize, depth + 1, candidates)
                }
                else -> {
                    if (!skipExactly(stream, payloadSize)) return
                }
            }

            if (left != Long.MAX_VALUE) {
                left -= boxSize
            }
        }
    }

    private fun extractMp4FreeformLyrics(payload: ByteArray): Pair<Boolean, String>? {
        var pos = 0
        var nameStr = ""
        val priorityKeys = setOf("BITCHORD_LYRICS", "BITCHORD LYRICS")
        val validKeys = priorityKeys + setOf("LYRICS", "SYNCEDLYRICS", "UNSYNCEDLYRICS", "LYRIC", "LRC")
        while (pos + 8 <= payload.size) {
            val sz = readUInt32BE(payload, pos).toInt()
            val tp = String(payload, pos + 4, 4, Charsets.ISO_8859_1)
            if (sz < 8 || pos + sz > payload.size) break
            when (tp) {
                "name" -> if (sz > 12) {
                    nameStr = String(payload, pos + 12, sz - 12, Charsets.UTF_8).trim().uppercase(Locale.ROOT)
                }
                "data" -> if (sz > 16 && nameStr in validKeys) {
                    val text = extractMp4DataAtomText(payload.copyOfRange(pos, pos + sz))
                    if (!text.isNullOrBlank()) return (nameStr in priorityKeys) to text
                }
            }
            pos += sz
        }
        return null
    }

    private fun extractMp4DataAtomText(payload: ByteArray): String? {
        var pos = 0
        while (pos + 8 <= payload.size) {
            val sz = readUInt32BE(payload, pos).toInt()
            val tp = String(payload, pos + 4, 4, Charsets.ISO_8859_1)
            if (sz < 8 || pos + sz > payload.size) break
            if (tp == "data" && sz > 16) {
                val typeIndicator = ((payload[pos + 9].toInt() and 0xFF) shl 16) or
                    ((payload[pos + 10].toInt() and 0xFF) shl 8) or
                    (payload[pos + 11].toInt() and 0xFF)
                val charset = if (typeIndicator == 2) Charsets.UTF_16BE else Charsets.UTF_8
                return String(payload, pos + 16, sz - 16, charset).trim('\u0000').ifBlank { null }
            }
            pos += sz
        }
        return null
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private fun pickBestLyricsFromMap(tags: Map<String, MutableList<String>>, durationMs: Long): EmbeddedLyricsResult? {
        if (tags.isEmpty()) return null
        val orderedKeys = listOf(
            "BITCHORD_LYRICS", "BITCHORD LYRICS",
            "SYNCEDLYRICS", "SYNCED LYRICS", "SYNCED_LYRICS", "LYRICS_SYNCED", "SYNCHRONISED LYRICS", "SYLT",
            "LYRICS", "LYRIC", "LRC",
            "UNSYNCEDLYRICS", "UNSYNCED LYRICS", "UNSYNCED_LYRICS", "LYRICS_UNSYNCED", "UNSYNCHRONISED LYRICS", "USLT"
        )
        val parsed = orderedKeys.flatMap { key ->
            tags[key].orEmpty().mapNotNull { value ->
                value.takeIf { it.isNotBlank() }?.let { parseTagText(it, durationMs) }
            }
        }
        return parsed.firstOrNull { r -> r.lines.any { it.words.isNotEmpty() } }
            ?: parsed.firstOrNull { it.isSynced }
            ?: parsed.firstOrNull()
    }

    internal fun parseTagText(rawInput: String, durationMs: Long): EmbeddedLyricsResult? {
        val cleaned = rawInput.removePrefix("\uFEFF").trim('\u0000', ' ', '\r', '\n')
        if (cleaned.isBlank()) return null

        if (cleaned.contains("<tt", ignoreCase = true) || cleaned.contains("<p begin=", ignoreCase = true)) {
            val ttmlLines = IzemLyricsEngine.parseTtml(cleaned, durationMs)
            if (ttmlLines.isNotEmpty()) {
                val hasWords = ttmlLines.any { it.words.isNotEmpty() }
                val hasTiming = ttmlLines.any { it.startMs >= 0L }
                return EmbeddedLyricsResult(
                    lines = ttmlLines,
                    sourceLabel = when {
                        hasWords -> "Incrustada · Palabra a palabra"
                        hasTiming -> "Incrustada · Frase por frase"
                        else -> "Incrustada · Sin sincronización"
                    },
                    isSynced = hasTiming
                )
            }
        }

        val lrcLines = EnhancedLrcParser.parse(cleaned).map { it.toLyricLine() }
        if (lrcLines.isNotEmpty()) {
            val hasWords = lrcLines.any { it.words.isNotEmpty() }
            return EmbeddedLyricsResult(
                lines = lrcLines,
                sourceLabel = if (hasWords) "Incrustada · Palabra a palabra" else "Incrustada · Frase por frase",
                isSynced = true
            )
        }

        val plainLines = IzemLyricsEngine.parsePlainLyricsLines(cleaned)
        if (plainLines.isEmpty()) return null
        return EmbeddedLyricsResult(
            lines = plainLines,
            sourceLabel = "Incrustada · Sin sincronización",
            isSynced = false
        )
    }

    private fun isLikelyNextId3Frame(data: ByteArray, offset: Int): Boolean {
        if (offset == data.size) return true
        if (offset < 0 || offset >= data.size) return false
        if (data[offset] == 0.toByte()) return true
        if (offset + 4 > data.size) return false
        for (i in 0 until 4) {
            val c = data[offset + i].toInt() and 0xFF
            val isOk = (c in 'A'.code..'Z'.code) || (c in '0'.code..'9'.code)
            if (!isOk) return false
        }
        return true
    }

    private fun detectUtf16LittleEndian(buf: ByteArray, start: Int, end: Int): Boolean {
        if (start + 1 >= end) return true
        val b0 = buf[start].toInt() and 0xFF
        val b1 = buf[start + 1].toInt() and 0xFF
        if (b0 == 0xFF && b1 == 0xFE) return true
        if (b0 == 0xFE && b1 == 0xFF) return false
        return if (end - start >= 6) {
            // Comprobar patrón LE vs BE tras BOM opcional de descriptor
            var scan = start
            while (scan + 1 < end && buf[scan] == 0.toByte() && buf[scan + 1] == 0.toByte()) scan += 2
            if (scan + 1 < end && (buf[scan].toInt() and 0xFF) == 0xFF && (buf[scan + 1].toInt() and 0xFF) == 0xFE) true
            else if (scan + 1 < end && (buf[scan].toInt() and 0xFF) == 0xFE && (buf[scan + 1].toInt() and 0xFF) == 0xFF) false
            else buf[start] != 0.toByte() && buf[start + 1] == 0.toByte()
        } else {
            true
        }
    }

    private fun decodeId3String(
        buf: ByteArray,
        start: Int,
        end: Int,
        encoding: Int,
        littleEndianHint: Boolean = true
    ): String {
        if (start >= end) return ""
        return when (encoding) {
            0 -> String(buf, start, end - start, Charset.forName("ISO-8859-1"))
            1 -> {
                if (end - start >= 2) {
                    val b0 = buf[start].toInt() and 0xFF
                    val b1 = buf[start + 1].toInt() and 0xFF
                    when {
                        b0 == 0xFF && b1 == 0xFE -> String(buf, start + 2, end - start - 2, Charsets.UTF_16LE)
                        b0 == 0xFE && b1 == 0xFF -> String(buf, start + 2, end - start - 2, Charsets.UTF_16BE)
                        b0 != 0 && b1 == 0 -> String(buf, start, end - start, Charsets.UTF_16LE)
                        b0 == 0 && b1 != 0 -> String(buf, start, end - start, Charsets.UTF_16BE)
                        littleEndianHint -> String(buf, start, end - start, Charsets.UTF_16LE)
                        else -> String(buf, start, end - start, Charsets.UTF_16BE)
                    }
                } else ""
            }
            2 -> String(buf, start, end - start, Charsets.UTF_16BE)
            else -> String(buf, start, end - start, Charsets.UTF_8)
        }
    }

    private fun findNullTerminatorEnd(buf: ByteArray, start: Int, end: Int, encoding: Int): Int? {
        if (start >= end) return null
        return if (encoding == 1 || encoding == 2) {
            var i = start
            while (i + 1 < end) {
                if (buf[i] == 0.toByte() && buf[i + 1] == 0.toByte()) {
                    return i + 2
                }
                i += 2
            }
            null
        } else {
            var i = start
            while (i < end) {
                if (buf[i] == 0.toByte()) return i + 1
                i++
            }
            null
        }
    }

    private fun deUnsynchronize(buf: ByteArray, length: Int): ByteArray {
        val out = ByteArray(length)
        var j = 0
        var i = 0
        while (i < length) {
            val b = buf[i]
            out[j++] = b
            if ((b.toInt() and 0xFF) == 0xFF && i + 1 < length && buf[i + 1] == 0.toByte()) {
                i += 2
            } else {
                i++
            }
        }
        return out.copyOf(j)
    }

    private fun readSyncSafeInt(buf: ByteArray, off: Int): Int {
        return ((buf[off].toInt() and 0x7F) shl 21) or
            ((buf[off + 1].toInt() and 0x7F) shl 14) or
            ((buf[off + 2].toInt() and 0x7F) shl 7) or
            (buf[off + 3].toInt() and 0x7F)
    }

    private fun readIntBE(buf: ByteArray, off: Int): Int {
        return ((buf[off].toInt() and 0xFF) shl 24) or
            ((buf[off + 1].toInt() and 0xFF) shl 16) or
            ((buf[off + 2].toInt() and 0xFF) shl 8) or
            (buf[off + 3].toInt() and 0xFF)
    }

    private fun readUInt32BE(buf: ByteArray, off: Int): Long {
        return ((buf[off].toLong() and 0xFFL) shl 24) or
            ((buf[off + 1].toLong() and 0xFFL) shl 16) or
            ((buf[off + 2].toLong() and 0xFFL) shl 8) or
            (buf[off + 3].toLong() and 0xFFL)
    }

    private fun readLongBE(buf: ByteArray, off: Int): Long {
        var v = 0L
        for (i in 0 until 8) {
            v = (v shl 8) or (buf[off + i].toLong() and 0xFFL)
        }
        return v
    }

    private fun readIntLE(buf: ByteArray, off: Int): Int {
        return (buf[off].toInt() and 0xFF) or
            ((buf[off + 1].toInt() and 0xFF) shl 8) or
            ((buf[off + 2].toInt() and 0xFF) shl 16) or
            ((buf[off + 3].toInt() and 0xFF) shl 24)
    }

    private fun readUpTo(stream: InputStream, dst: ByteArray, len: Int): Int {
        var total = 0
        while (total < len) {
            val r = stream.read(dst, total, len - total)
            if (r <= 0) break
            total += r
        }
        return total
    }

    private fun readExact(stream: InputStream, dst: ByteArray, len: Int): Boolean {
        return readUpTo(stream, dst, len) == len
    }

    private fun skipExactly(stream: InputStream, bytesToSkip: Long): Boolean {
        var remaining = bytesToSkip
        while (remaining > 0L) {
            val skipped = stream.skip(remaining)
            if (skipped > 0L) {
                remaining -= skipped
            } else {
                if (stream.read() < 0) return false
                remaining--
            }
        }
        return true
    }
}
