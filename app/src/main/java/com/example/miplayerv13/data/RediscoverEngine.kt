package com.example.miplayerv13.data

import com.example.miplayerv13.database.PlaybackHistoryEvent
import com.example.miplayerv13.database.TrackEntity

data class RediscoverHistoryItem(
    val track: TrackEntity,
    val lastPlayedAtMs: Long,
    val playCount: Int
)

/**
 * Pure Kotlin engine for Visual Listening History & "Rediscover" forgotten gems.
 * 100% JVM-testable (no Android framework dependencies).
 */
object RediscoverEngine {

    /**
     * Resolves swipe gesture direction on the album cover / turntable stage.
     * Returns -1 for previous track (swipe right), +1 for next track (swipe left), or 0 for ignore.
     */
    fun resolveCoverSwipeAction(totalDragX: Float, thresholdPx: Float): Int {
        if (thresholdPx <= 0f) return 0
        return when {
            totalDragX <= -thresholdPx -> 1   // Swipe left -> Next
            totalDragX >= thresholdPx -> -1   // Swipe right -> Previous
            else -> 0
        }
    }

    /**
     * Picks "Forgotten Gems": tracks that were never played recently (older than minAgeDays or never played),
     * sorted to surface favorites, older-last-played tracks, and lossless editions first.
     */
    fun buildRediscoverPicks(
        allTracks: List<TrackEntity>,
        historyEvents: List<PlaybackHistoryEvent>,
        nowMs: Long,
        minAgeDays: Int = 7,
        limit: Int = 18
    ): List<TrackEntity> {
        if (allTracks.isEmpty()) return emptyList()
        val lastPlayedByUri = mutableMapOf<String, Long>()
        for (ev in historyEvents) {
            val prev = lastPlayedByUri[ev.trackUri] ?: 0L
            if (ev.timestampMs > prev) {
                lastPlayedByUri[ev.trackUri] = ev.timestampMs
            }
        }
        val minAgeMs = minAgeDays.toLong() * 86_400_000L
        val forgotten = allTracks.distinctBy { it.uri }.filter { track ->
            val last = lastPlayedByUri[track.uri] ?: 0L
            last == 0L || (nowMs - last) >= minAgeMs
        }
        val pool = forgotten.ifEmpty { allTracks.distinctBy { it.uri } }
        return pool.sortedWith(
            compareBy<TrackEntity> { lastPlayedByUri[it.uri] ?: 0L }
                .thenByDescending { it.isFavorite }
                .thenByDescending {
                    val f = it.format.uppercase()
                    f.contains("FLAC") || f.contains("ALAC") || f.contains("WAV")
                }
                .thenBy { it.title.lowercase() }
        ).take(limit.coerceIn(1, 50))
    }

    /**
     * Builds a distinct recent listening timeline ordered by most recent play first.
     */
    fun buildRecentHistoryTimeline(
        allTracks: List<TrackEntity>,
        historyEvents: List<PlaybackHistoryEvent>,
        limit: Int = 30
    ): List<RediscoverHistoryItem> {
        if (allTracks.isEmpty() || historyEvents.isEmpty()) return emptyList()
        val trackByUri = allTracks.associateBy { it.uri }
        val lastByUri = mutableMapOf<String, Long>()
        val countByUri = mutableMapOf<String, Int>()
        for (ev in historyEvents) {
            val prev = lastByUri[ev.trackUri] ?: 0L
            if (ev.timestampMs > prev) lastByUri[ev.trackUri] = ev.timestampMs
            countByUri[ev.trackUri] = (countByUri[ev.trackUri] ?: 0) + 1
        }
        return lastByUri.entries
            .sortedByDescending { it.value }
            .mapNotNull { (uri, ts) ->
                val tr = trackByUri[uri] ?: return@mapNotNull null
                RediscoverHistoryItem(
                    track = tr,
                    lastPlayedAtMs = ts,
                    playCount = countByUri[uri] ?: 1
                )
            }
            .take(limit.coerceIn(1, 100))
    }

    /**
     * Formats relative elapsed time cleanly in English or Spanish for history rows.
     */
    fun formatRelativeDayLabel(timestampMs: Long, nowMs: Long, isSpanish: Boolean): String {
        if (timestampMs <= 0L) return if (isSpanish) "Nunca escuchada" else "Never played"
        val diffMs = (nowMs - timestampMs).coerceAtLeast(0L)
        val hours = diffMs / 3_600_000L
        val days = diffMs / 86_400_000L
        return when {
            hours < 1L -> if (isSpanish) "Hace un momento" else "Just now"
            hours < 24L -> if (isSpanish) "Hoy · hace ${hours}h" else "Today · ${hours}h ago"
            days == 1L -> if (isSpanish) "Ayer" else "Yesterday"
            days < 30L -> if (isSpanish) "Hace $days días" else "$days days ago"
            else -> {
                val months = (days / 30L).coerceAtLeast(1L)
                if (isSpanish) "Hace $months mes${if (months > 1) "es" else ""}" else "$months mo ago"
            }
        }
    }
}
