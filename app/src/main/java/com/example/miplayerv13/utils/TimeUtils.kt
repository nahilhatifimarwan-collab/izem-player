package com.example.miplayerv13.utils

import java.util.Locale

/**
 * Convierte una duración en milisegundos a formato MM:SS.
 */
fun Long.formatTime(): String {
    val totalSeconds = (this / 1000).coerceAtLeast(0)
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    return String.format(Locale.getDefault(), "%02d:%02d", minutes, seconds)
}

object TimeUtils {
    fun formatDuration(ms: Long): String = ms.formatTime()
}
