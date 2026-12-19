package com.example.miplayerv13.components

import com.example.miplayerv13.LineLyric
import com.example.miplayerv13.WordLyric
import com.example.miplayerv13.data.IzemLyricsEngine
import kotlin.math.min

/**
 * Analizador de letras enriquecidas A2 LRC (<mm:ss.xx>palabra) y LRC estándar
 * con soporte para líneas multi-marca ([t1][t2]estribillo), [offset:+/-ms] y sílabas.
 */
object EnhancedLrcParser {

    private val OFFSET_REGEX = Regex("""^\[offset:\s*([+-]?\d+)\s*]$""", RegexOption.IGNORE_CASE)
    private val LEADING_STAMP_REGEX = Regex("""\[(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?]""")
    private val WORD_REGEX = Regex("""<(\d{1,3}):(\d{2})(?:[.:](\d{1,3}))?>([^<]*)""")

    fun parse(lrcContent: String): List<LineLyric> {
        if (lrcContent.isBlank()) return emptyList()

        val parsedLines = mutableListOf<LineLyric>()
        val rawLines = lrcContent.lineSequence()
            .mapIndexed { idx, s -> if (idx == 0) s.removePrefix("\uFEFF").trim() else s.trim() }
            .filter { it.isNotBlank() }
            .toList()

        var globalOffsetMs = 0L
        val matchedRows = mutableListOf<ParsedRow>()

        for (line in rawLines) {
            OFFSET_REGEX.matchEntire(line)?.let { om ->
                globalOffsetMs = om.groupValues[1].toLongOrNull() ?: 0L
                continue
            }

            // Extraer TODAS las marcas iniciales [mm:ss.xx][mm:ss.yy]Texto (LRC comprimido)
            var cursor = 0
            val lineStamps = mutableListOf<Long>()
            while (cursor < line.length) {
                val m = LEADING_STAMP_REGEX.find(line, cursor)
                if (m == null || m.range.first != cursor) break
                val t = (parseStamp(m.groupValues[1], m.groupValues[2], m.groupValues[3]) + globalOffsetMs)
                    .coerceAtLeast(0L)
                lineStamps.add(t)
                cursor = m.range.last + 1
            }

            // Soporte para A2 LRC sin [mm:ss.xx] inicial (p. ej. "<00:12.30>Baby <00:12.70>be")
            if (lineStamps.isEmpty()) {
                val directWordMatches = WORD_REGEX.findAll(line).toList()
                if (directWordMatches.isNotEmpty() && directWordMatches.first().range.first <= 2) {
                    val fm = directWordMatches.first()
                    val firstTime = (parseStamp(fm.groupValues[1], fm.groupValues[2], fm.groupValues[3]) + globalOffsetMs)
                        .coerceAtLeast(0L)
                    matchedRows.add(
                        ParsedRow(
                            timeMs = firstTime,
                            wordMatches = directWordMatches,
                            wordShiftMs = 0L,
                            rawRest = line
                        )
                    )
                }
                continue
            }

            var rest = line.substring(cursor)
            var wordMatches = WORD_REGEX.findAll(rest).toList()

            // Soporte para formato karaoke por palabra con corchetes intercalados: "[00:10.00]I [00:10.40]want [00:10.80]to"
            if (wordMatches.isEmpty() && lineStamps.size == 1 && LEADING_STAMP_REGEX.containsMatchIn(rest)) {
                val rebuilt = buildString {
                    val leadRaw = LEADING_STAMP_REGEX.find(line)?.let {
                        "<${it.groupValues[1]}:${it.groupValues[2]}${if (it.groupValues[3].isNotEmpty()) ".${it.groupValues[3]}" else ""}>"
                    }.orEmpty()
                    append(leadRaw)
                    append(
                        LEADING_STAMP_REGEX.replace(rest) { bm ->
                            "<${bm.groupValues[1]}:${bm.groupValues[2]}${if (bm.groupValues[3].isNotEmpty()) ".${bm.groupValues[3]}" else ""}>"
                        }
                    )
                }
                val bracketConverted = WORD_REGEX.findAll(rebuilt).toList()
                if (bracketConverted.size >= 2) {
                    rest = rebuilt
                    wordMatches = bracketConverted
                }
            }

            if (wordMatches.isNotEmpty() && lineStamps.size > 1) {
                val baseStamp = lineStamps.first()
                for (stamp in lineStamps) {
                    matchedRows.add(
                        ParsedRow(
                            timeMs = stamp,
                            wordMatches = wordMatches,
                            wordShiftMs = stamp - baseStamp,
                            rawRest = rest
                        )
                    )
                }
            } else {
                for (stamp in lineStamps) {
                    matchedRows.add(
                        ParsedRow(
                            timeMs = stamp,
                            wordMatches = wordMatches,
                            wordShiftMs = 0L,
                            rawRest = rest
                        )
                    )
                }
            }
        }

        if (matchedRows.isEmpty()) return emptyList()
        matchedRows.sortBy { it.timeMs }

        for (i in matchedRows.indices) {
            val row = matchedRows[i]
            val nextRowTimeMs = matchedRows.getOrNull(i + 1)?.timeMs ?: (row.timeMs + 4000L)

            if (row.wordMatches.isNotEmpty()) {
                val runs = mutableListOf<IzemLyricsEngine.TimedRun>()
                var pendingSpace = false

                // Preservar texto inicial antes de la primera etiqueta <t>
                val firstTagStartIdx = row.wordMatches.first().range.first
                if (firstTagStartIdx > 0) {
                    val prefixRaw = decodeEntities(row.rawRest.substring(0, firstTagStartIdx))
                    if (prefixRaw.isNotBlank()) {
                        val fm = row.wordMatches.first()
                        val firstWordStamp = (parseStamp(fm.groupValues[1], fm.groupValues[2], fm.groupValues[3]) + globalOffsetMs + row.wordShiftMs)
                            .coerceAtLeast(row.timeMs)
                        runs.add(
                            IzemLyricsEngine.TimedRun(
                                startMs = row.timeMs,
                                endMs = maxOf(firstWordStamp, row.timeMs + 80L),
                                rawText = prefixRaw
                            )
                        )
                    } else if (prefixRaw.any(Char::isWhitespace)) {
                        pendingSpace = true
                    }
                }

                for (j in row.wordMatches.indices) {
                    val m = row.wordMatches[j]
                    val wordStart = (parseStamp(m.groupValues[1], m.groupValues[2], m.groupValues[3]) + globalOffsetMs + row.wordShiftMs)
                        .coerceAtLeast(0L)
                    val decoded = decodeEntities(m.groupValues[4])
                    if (decoded.isBlank()) {
                        if (decoded.any(Char::isWhitespace)) pendingSpace = true
                        continue
                    }

                    val wordEnd = if (j + 1 < row.wordMatches.size) {
                        (parseStamp(
                            row.wordMatches[j + 1].groupValues[1],
                            row.wordMatches[j + 1].groupValues[2],
                            row.wordMatches[j + 1].groupValues[3]
                        ) + globalOffsetMs + row.wordShiftMs).coerceAtLeast(wordStart + 40L)
                    } else {
                        min(maxOf(nextRowTimeMs - 80L, wordStart + 350L), wordStart + 2500L)
                    }

                    val runText = if (pendingSpace && !decoded.first().isWhitespace()) " $decoded" else decoded
                    pendingSpace = false
                    runs.add(IzemLyricsEngine.TimedRun(wordStart, wordEnd, runText))
                }

                val wordsList = IzemLyricsEngine.wordsFromRuns(runs, spacingIsExplicit = true)
                    .map { WordLyric(it.text, it.startMs, it.endMs) }
                if (wordsList.isNotEmpty()) {
                    parsedLines.add(
                        LineLyric(
                            words = wordsList,
                            startTimeMs = minOf(row.timeMs, wordsList.first().startTimeMs),
                            endTimeMs = maxOf(wordsList.last().endTimeMs, wordsList.first().startTimeMs + 300L),
                            rawText = wordsList.joinToString(" ") { it.word }
                        )
                    )
                }
            } else {
                val cleanedText = decodeEntities(row.rawRest).trim()
                if (cleanedText.isNotBlank()) {
                    parsedLines.add(
                        LineLyric(
                            words = emptyList(),
                            startTimeMs = row.timeMs,
                            endTimeMs = min(maxOf(nextRowTimeMs - 100L, row.timeMs + 400L), row.timeMs + 6500L),
                            rawText = cleanedText
                        )
                    )
                }
            }
        }

        return parsedLines
    }

    private fun parseStamp(minutes: String, seconds: String, fraction: String): Long {
        val fractionMs = when (fraction.length) {
            1 -> (fraction.toLongOrNull() ?: 0L) * 100L
            2 -> (fraction.toLongOrNull() ?: 0L) * 10L
            3 -> fraction.toLongOrNull() ?: 0L
            else -> 0L
        }
        return minutes.toLong() * 60_000L + seconds.toLong() * 1_000L + fractionMs
    }

    fun decodeEntities(text: String): String {
        if ('&' !in text) return text
        return text
            .replace(Regex("&#x([0-9a-fA-F]+);")) { it.groupValues[1].toInt(16).toChar().toString() }
            .replace(Regex("&#(\\d+);")) { it.groupValues[1].toInt().toChar().toString() }
            .replace("&apos;", "'")
            .replace("&quot;", "\"")
            .replace("&nbsp;", " ")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&amp;", "&")
    }

    private data class ParsedRow(
        val timeMs: Long,
        val wordMatches: List<MatchResult>,
        val wordShiftMs: Long,
        val rawRest: String
    )
}
