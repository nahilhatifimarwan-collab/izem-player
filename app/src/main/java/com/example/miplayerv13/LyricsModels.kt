package com.example.miplayerv13

import com.example.miplayerv13.components.LyricLine
import com.example.miplayerv13.components.LyricWord

/**
 * Modelos de letras sincronizadas palabra por palabra (Word-by-word Lyrics) y por líneas.
 * Regla de oro de Izem: NUNCA INVENTAR TIMESTAMPS.
 * Si words está vacío, la letra se sincroniza a nivel de línea completa.
 */
data class WordLyric(
    val word: String,
    val startTimeMs: Long,
    val endTimeMs: Long
)

data class LineLyric(
    val words: List<WordLyric> = emptyList(),
    val startTimeMs: Long = words.firstOrNull()?.startTimeMs ?: 0L,
    val endTimeMs: Long = words.lastOrNull()?.endTimeMs ?: 0L,
    val rawText: String = ""
) {
    val isWordSynced: Boolean get() = words.isNotEmpty()
    val displayText: String get() = if (rawText.isNotBlank()) rawText else words.joinToString(" ") { it.word }
}

/**
 * Conversores bidireccionales con los modelos de IzemStudioEngine
 */
fun LyricLine.toLineLyric(): LineLyric {
    val wordLyrics = if (words.isNotEmpty()) {
        words.map { WordLyric(it.text, it.startMs, it.endMs) }
    } else {
        emptyList()
    }
    return LineLyric(
        words = wordLyrics,
        startTimeMs = startMs,
        endTimeMs = endMs,
        rawText = rawText
    )
}

fun LineLyric.toLyricLine(): LyricLine {
    val fullText = displayText
    val izemWords = words.map { LyricWord(text = it.word, startMs = it.startTimeMs, endMs = it.endTimeMs) }
    return LyricLine(
        startMs = startTimeMs,
        endMs = endTimeMs,
        rawText = fullText,
        words = izemWords
    )
}
