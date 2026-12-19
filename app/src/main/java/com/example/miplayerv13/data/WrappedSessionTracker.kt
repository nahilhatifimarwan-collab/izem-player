package com.example.miplayerv13.data

import com.example.miplayerv13.database.DailyListeningStat
import com.example.miplayerv13.database.PlaybackHistoryEvent
import com.example.miplayerv13.database.TopItemStat
import com.example.miplayerv13.database.TrackEntity
import java.util.Calendar
import java.util.TimeZone
import kotlin.math.roundToInt

enum class WrappedPeriod(val label: String, val subtitle: String) {
    WEEK("Semana", "Últimos 7 días"),
    MONTH("Mes", "Últimos 30 días"),
    YEAR("Año", "Año en curso"),
    ALL_TIME("Histórico", "Desde el primer registro")
}

data class WrappedDaypartBreakdown(
    val morningMinutes: Long = 0L,   // 06:00 - 11:59
    val afternoonMinutes: Long = 0L, // 12:00 - 17:59
    val eveningMinutes: Long = 0L,   // 18:00 - 22:59
    val nightMinutes: Long = 0L,     // 23:00 - 05:59
    val dominantPhaseLabel: String = "Equilibrado"
) {
    val totalMinutes: Long
        get() = morningMinutes + afternoonMinutes + eveningMinutes + nightMinutes
}

data class WrappedAudioPersona(
    val code: String = "CURATOR",
    val title: String = "Curador Sonoro",
    val tagline: String = "Cada sesión construye tu archivo personal.",
    val loyaltyScore: Float = 0.5f,
    val nocturnalScore: Float = 0.5f,
    val albumDepthScore: Float = 0.5f
)

data class WrappedOverviewData(
    val period: WrappedPeriod = WrappedPeriod.MONTH,
    val coverageStartMs: Long = 0L,
    val totalMinutes: Long = 0L,
    val validPlays: Int = 0,
    val uniqueTracksCount: Int = 0,
    val topTracks: List<TopItemStat> = emptyList(),
    val topArtists: List<TopItemStat> = emptyList(),
    val topAlbums: List<TopItemStat> = emptyList(),
    val topGenres: List<TopItemStat> = emptyList(),
    val dailyStats: List<DailyListeningStat> = emptyList(),
    val peakDayEpoch: Long = 0L,
    val peakDayMinutes: Long = 0L,
    val activeDaysCount: Int = 0,
    // Analítica Wrapped 2.0 (valores por defecto seguros)
    val uniqueArtistsCount: Int = 0,
    val uniqueAlbumsCount: Int = 0,
    val longestStreakDays: Int = 0,
    val currentStreakDays: Int = 0,
    val topArtistSharePercent: Int = 0,
    val topArtistMinutes: Long = 0L,
    val dominantDecade: String = "",
    val losslessSharePercent: Int = 0,
    val dominantFormat: String = "",
    val equivalentVinylSides: Int = 0,
    val daypartBreakdown: WrappedDaypartBreakdown = WrappedDaypartBreakdown(),
    val audioPersona: WrappedAudioPersona = WrappedAudioPersona()
) {
    val hasEnoughData: Boolean
        get() = totalMinutes > 0L || validPlays > 0
}

data class CompletedListeningSession(
    val trackUri: String,
    val title: String,
    val artist: String,
    val album: String,
    val year: String,
    val genre: String,
    val durationMs: Long,
    val listenedMs: Long,
    val countsAsPlay: Boolean,
    val startedAtMs: Long,
    val endedAtMs: Long
)

/** Calcula (racha más larga, racha de cierre más reciente) en días calendario consecutivos. */
internal fun computeListeningStreaks(dayEpochsSorted: List<Long>): Pair<Int, Int> {
    if (dayEpochsSorted.isEmpty()) return 0 to 0
    val uniqueDays = dayEpochsSorted.distinct().sorted()
    var longest = 1
    var run = 1
    for (i in 1 until uniqueDays.size) {
        if (uniqueDays[i] == uniqueDays[i - 1] + 1L) {
            run++
            if (run > longest) longest = run
        } else {
            run = 1
        }
    }
    return longest to run
}

internal fun resolveWrappedAudioPersona(
    totalMinutes: Long,
    topArtistSharePercent: Int,
    losslessSharePercent: Int,
    daypart: WrappedDaypartBreakdown,
    uniqueTracksCount: Int,
    uniqueAlbumsCount: Int
): WrappedAudioPersona {
    val totalDaypart = daypart.totalMinutes.coerceAtLeast(1L).toFloat()
    val nocturnalScore = ((daypart.eveningMinutes + daypart.nightMinutes).toFloat() / totalDaypart).coerceIn(0f, 1f)
    val loyaltyScore = (topArtistSharePercent / 100f).coerceIn(0f, 1f)
    val tracksPerAlbum = if (uniqueAlbumsCount > 0) uniqueTracksCount.toFloat() / uniqueAlbumsCount.toFloat() else 1f
    val albumDepthScore = (tracksPerAlbum / 6f).coerceIn(0f, 1f)

    return when {
        totalMinutes < 3L -> WrappedAudioPersona(
            code = "CURATOR",
            title = "Curador Sonoro",
            tagline = "Tus primeras escuchas están definiendo tu firma musical.",
            loyaltyScore = loyaltyScore,
            nocturnalScore = nocturnalScore,
            albumDepthScore = albumDepthScore
        )
        daypart.nightMinutes * 100L / totalDaypart.toLong().coerceAtLeast(1L) >= 35L || nocturnalScore >= 0.62f ->
            WrappedAudioPersona(
                code = "NOCTURNE",
                title = "Noctámbulo Analógico",
                tagline = "Cuando cae la noche y se enciende la lámpara cálida, tu música cobra vida.",
                loyaltyScore = loyaltyScore,
                nocturnalScore = nocturnalScore,
                albumDepthScore = albumDepthScore
            )
        albumDepthScore >= 0.60f && uniqueAlbumsCount >= 1 ->
            WrappedAudioPersona(
                code = "ALBUM_PURIST",
                title = "Purista del Álbum",
                tagline = "Disfrutas los discos de principio a fin, surco a surco y sin prisas.",
                loyaltyScore = loyaltyScore,
                nocturnalScore = nocturnalScore,
                albumDepthScore = albumDepthScore
            )
        loyaltyScore >= 0.42f ->
            WrappedAudioPersona(
                code = "DEVOTEE",
                title = "Devoto Fiel",
                tagline = "Cuando conectas con un artista, no sueltas el botón de repetir.",
                loyaltyScore = loyaltyScore,
                nocturnalScore = nocturnalScore,
                albumDepthScore = albumDepthScore
            )
        losslessSharePercent >= 55 ->
            WrappedAudioPersona(
                code = "AUDIOPHILE",
                title = "Coleccionista Hi-Fi",
                tagline = "Tu biblioteca apuesta por el detalle puro y la escucha sin compresión.",
                loyaltyScore = loyaltyScore,
                nocturnalScore = nocturnalScore,
                albumDepthScore = albumDepthScore
            )
        else ->
            WrappedAudioPersona(
                code = "EXPLORER",
                title = "Explorador Incansable",
                tagline = "Saltas entre épocas, estilos y estados de ánimo con oído abierto.",
                loyaltyScore = loyaltyScore,
                nocturnalScore = nocturnalScore,
                albumDepthScore = albumDepthScore
            )
    }
}

private fun isLosslessFormatLabel(fmt: String): Boolean {
    val u = fmt.uppercase()
    return u.contains("FLAC") || u.contains("ALAC") || u.contains("WAV") ||
        u.contains("AIFF") || u.contains("DSD") || u.contains("ATMOS")
}

/**
 * Pure deterministic playback session tracker for Wrapped.
 *
 * Strictly accumulates actual active playing duration (`isPlaying == true`) using
 * bounded wall-clock deltas so pauses, seeks, crossfade overlaps, or opening a track
 * without listening NEVER inflate minutes or play counts.
 */
class WrappedSessionTracker(
    private val minValidPlayMs: Long = 30_000L,
    private val shortTrackFraction: Double = 0.50,
    private val minShortPlayMs: Long = 10_000L,
    private val minRecordSessionMs: Long = 3_000L
) {
    private var activeUri: String? = null
    private var activeTitle: String = ""
    private var activeArtist: String = ""
    private var activeAlbum: String = ""
    private var activeYear: String = ""
    private var activeGenre: String = ""
    private var activeDurationMs: Long = 0L
    private var accumulatedMs: Long = 0L
    private var startedAtMs: Long = 0L
    private var lastTickClockMs: Long = -1L

    fun onPlaybackHeartbeat(
        trackUri: String?,
        title: String,
        artist: String,
        album: String,
        year: String,
        genre: String,
        durationMs: Long,
        isPlaying: Boolean,
        nowClockMs: Long,
        trackingEnabled: Boolean = true
    ): CompletedListeningSession? {
        if (!trackingEnabled) {
            lastTickClockMs = -1L
            return flushSession(nowClockMs)
        }

        if (trackUri.isNullOrBlank()) {
            lastTickClockMs = -1L
            return flushSession(nowClockMs)
        }

        var completed: CompletedListeningSession? = null
        if (activeUri != null && activeUri != trackUri) {
            completed = flushSession(nowClockMs)
        }

        if (activeUri == null) {
            activeUri = trackUri
            activeTitle = title
            activeArtist = artist
            activeAlbum = album
            activeYear = year
            activeGenre = genre
            activeDurationMs = durationMs.coerceAtLeast(0L)
            accumulatedMs = 0L
            startedAtMs = nowClockMs
            lastTickClockMs = if (isPlaying) nowClockMs else -1L
            return completed
        }

        if (durationMs > 0L) activeDurationMs = durationMs
        if (genre.isNotBlank()) activeGenre = genre
        if (title.isNotBlank()) activeTitle = title
        if (artist.isNotBlank()) activeArtist = artist
        if (album.isNotBlank()) activeAlbum = album
        if (year.isNotBlank()) activeYear = year

        if (isPlaying) {
            if (lastTickClockMs > 0L && nowClockMs >= lastTickClockMs) {
                val delta = (nowClockMs - lastTickClockMs).coerceIn(0L, 2500L)
                accumulatedMs += delta
            }
            lastTickClockMs = nowClockMs
        } else {
            lastTickClockMs = -1L
        }

        return completed
    }

    fun flushSession(nowClockMs: Long): CompletedListeningSession? {
        val uri = activeUri ?: return null
        val listened = accumulatedMs
        val dur = activeDurationMs
        val valid = isValidPlay(listened, dur)

        val result = if (listened >= minRecordSessionMs) {
            CompletedListeningSession(
                trackUri = uri,
                title = activeTitle,
                artist = activeArtist,
                album = activeAlbum,
                year = activeYear,
                genre = activeGenre,
                durationMs = dur,
                listenedMs = listened,
                countsAsPlay = valid,
                startedAtMs = startedAtMs,
                endedAtMs = nowClockMs
            )
        } else null

        reset()
        return result
    }

    fun reset() {
        activeUri = null
        activeTitle = ""
        activeArtist = ""
        activeAlbum = ""
        activeYear = ""
        activeGenre = ""
        activeDurationMs = 0L
        accumulatedMs = 0L
        startedAtMs = 0L
        lastTickClockMs = -1L
    }

    fun isValidPlay(listenedMs: Long, durationMs: Long): Boolean {
        if (listenedMs <= 0L) return false
        return if (durationMs in 1L until 60_000L) {
            val required = maxOf(minShortPlayMs, (durationMs * shortTrackFraction).toLong())
            listenedMs >= required
        } else {
            listenedMs >= minValidPlayMs
        }
    }

    companion object {
        fun periodStartMs(period: WrappedPeriod, nowMs: Long = System.currentTimeMillis()): Long {
            val cal = Calendar.getInstance(TimeZone.getDefault()).apply { timeInMillis = nowMs }
            return when (period) {
                WrappedPeriod.WEEK -> nowMs - 7L * 86_400_000L
                WrappedPeriod.MONTH -> nowMs - 30L * 86_400_000L
                WrappedPeriod.YEAR -> {
                    cal.set(Calendar.DAY_OF_YEAR, 1)
                    cal.set(Calendar.HOUR_OF_DAY, 0)
                    cal.set(Calendar.MINUTE, 0)
                    cal.set(Calendar.SECOND, 0)
                    cal.set(Calendar.MILLISECOND, 0)
                    cal.timeInMillis
                }
                WrappedPeriod.ALL_TIME -> 0L
            }
        }

        fun computeOverviewFromEvents(
            events: List<PlaybackHistoryEvent>,
            period: WrappedPeriod,
            earliestRecordedMs: Long,
            nowMs: Long = System.currentTimeMillis(),
            catalog: List<TrackEntity> = emptyList()
        ): WrappedOverviewData {
            val sinceMs = periodStartMs(period, nowMs)
            val filtered = events.filter { it.timestampMs >= sinceMs && it.listenedMs > 0L }
            if (filtered.isEmpty()) {
                return WrappedOverviewData(
                    period = period,
                    coverageStartMs = earliestRecordedMs
                )
            }

            val totalMs = filtered.sumOf { it.listenedMs }
            val totalMinutes = totalMs / 60_000L
            val validPlays = filtered.count { it.countsAsPlay }
            val uniqueTracks = filtered.map { it.trackUri }.distinct().size

            val topTracks = filtered.groupBy { it.title.ifBlank { "Pista" } }
                .map { (k, list) ->
                    TopItemStat(k, list.count { it.countsAsPlay }, list.sumOf { it.listenedMs })
                }
                .sortedWith(compareByDescending<TopItemStat> { it.totalTimeMs }.thenByDescending { it.count })
                .take(8)

            val artistGroups = filtered
                .filter { it.artist.isNotBlank() && !it.artist.equals("Artista desconocido", ignoreCase = true) }
                .groupBy { it.artist }
            val uniqueArtistsCount = artistGroups.size
            val topArtists = artistGroups
                .map { (k, list) ->
                    TopItemStat(k, list.count { it.countsAsPlay }, list.sumOf { it.listenedMs })
                }
                .sortedWith(compareByDescending<TopItemStat> { it.totalTimeMs }.thenByDescending { it.count })
                .take(8)

            val albumGroups = filtered
                .filter { it.album.isNotBlank() && !it.album.equals("Álbum local", ignoreCase = true) }
                .groupBy { it.album }
            val uniqueAlbumsCount = albumGroups.size
            val topAlbums = albumGroups
                .map { (k, list) ->
                    TopItemStat(k, list.count { it.countsAsPlay }, list.sumOf { it.listenedMs })
                }
                .sortedWith(compareByDescending<TopItemStat> { it.totalTimeMs }.thenByDescending { it.count })
                .take(8)

            val topGenres = filtered
                .filter { it.genre.isNotBlank() && !it.genre.equals("Desconocido", ignoreCase = true) }
                .groupBy { it.genre }
                .map { (k, list) ->
                    TopItemStat(k, list.count { it.countsAsPlay }, list.sumOf { it.listenedMs })
                }
                .sortedWith(compareByDescending<TopItemStat> { it.totalTimeMs }.thenByDescending { it.count })
                .take(5)

            val dailyMap = filtered.groupBy { it.timestampMs / 86_400_000L }
            val dailyStats = dailyMap.entries
                .sortedBy { it.key }
                .map { (day, list) ->
                    DailyListeningStat(
                        dayEpoch = day,
                        listenedMs = list.sumOf { it.listenedMs },
                        validPlays = list.count { it.countsAsPlay }
                    )
                }
            val peakDay = dailyStats.maxByOrNull { it.listenedMs }
            val (longestStreak, latestRunStreak) = computeListeningStreaks(dailyStats.map { it.dayEpoch })

            val topArtistStat = topArtists.firstOrNull()
            val topArtistMinutes = (topArtistStat?.totalTimeMs ?: 0L) / 60_000L
            val topArtistSharePercent = if (topArtistStat != null && totalMs > 0L) {
                ((topArtistStat.totalTimeMs * 100f) / totalMs.toFloat()).roundToInt().coerceIn(0, 100)
            } else 0

            // Franjas horarias locales
            val cal = Calendar.getInstance(TimeZone.getDefault())
            var morningMs = 0L
            var afternoonMs = 0L
            var eveningMs = 0L
            var nightMs = 0L
            filtered.forEach { ev ->
                cal.timeInMillis = ev.timestampMs
                when (cal.get(Calendar.HOUR_OF_DAY)) {
                    in 6..11 -> morningMs += ev.listenedMs
                    in 12..17 -> afternoonMs += ev.listenedMs
                    in 18..22 -> eveningMs += ev.listenedMs
                    else -> nightMs += ev.listenedMs
                }
            }
            val dominantPhase = listOf(
                "Mañana" to morningMs,
                "Tarde" to afternoonMs,
                "Noche" to eveningMs,
                "Madrugada" to nightMs
            ).maxByOrNull { it.second }?.takeIf { it.second > 0L }?.first ?: "Equilibrado"

            val daypart = WrappedDaypartBreakdown(
                morningMinutes = morningMs / 60_000L,
                afternoonMinutes = afternoonMs / 60_000L,
                eveningMinutes = eveningMs / 60_000L,
                nightMinutes = nightMs / 60_000L,
                dominantPhaseLabel = dominantPhase
            )

            // Década dominante verificada
            val decadeTotals = mutableMapOf<String, Long>()
            filtered.forEach { ev ->
                val y = Regex("""\b(19\d{2}|20\d{2})\b""").find(ev.year)?.groupValues?.getOrNull(1)?.toIntOrNull()
                if (y != null && y in 1900..2099) {
                    val decadeLabel = "${(y / 10) * 10}s"
                    decadeTotals[decadeLabel] = (decadeTotals[decadeLabel] ?: 0L) + ev.listenedMs
                }
            }
            val dominantDecade = decadeTotals.maxByOrNull { it.value }?.key.orEmpty()

            // Fidelidad Lossless y formato dominante cruzado con el catálogo
            val formatByUri = if (catalog.isNotEmpty()) {
                catalog.associate { it.uri to it.format.uppercase() }
            } else emptyMap()
            var matchedFormatMs = 0L
            var losslessMs = 0L
            val formatTotals = mutableMapOf<String, Long>()
            if (formatByUri.isNotEmpty()) {
                filtered.forEach { ev ->
                    val fmt = formatByUri[ev.trackUri].orEmpty()
                    if (fmt.isNotBlank()) {
                        matchedFormatMs += ev.listenedMs
                        formatTotals[fmt] = (formatTotals[fmt] ?: 0L) + ev.listenedMs
                        if (isLosslessFormatLabel(fmt)) {
                            losslessMs += ev.listenedMs
                        }
                    }
                }
            }
            val losslessSharePercent = if (matchedFormatMs > 0L) {
                ((losslessMs * 100f) / matchedFormatMs.toFloat()).roundToInt().coerceIn(0, 100)
            } else 0
            val dominantFormat = formatTotals.maxByOrNull { it.value }?.key.orEmpty()

            val persona = resolveWrappedAudioPersona(
                totalMinutes = totalMinutes,
                topArtistSharePercent = topArtistSharePercent,
                losslessSharePercent = losslessSharePercent,
                daypart = daypart,
                uniqueTracksCount = uniqueTracks,
                uniqueAlbumsCount = uniqueAlbumsCount
            )

            return WrappedOverviewData(
                period = period,
                coverageStartMs = if (earliestRecordedMs > 0L) earliestRecordedMs else (filtered.minOfOrNull { it.timestampMs } ?: 0L),
                totalMinutes = totalMinutes,
                validPlays = validPlays,
                uniqueTracksCount = uniqueTracks,
                topTracks = topTracks,
                topArtists = topArtists,
                topAlbums = topAlbums,
                topGenres = topGenres,
                dailyStats = dailyStats,
                peakDayEpoch = peakDay?.dayEpoch ?: 0L,
                peakDayMinutes = (peakDay?.listenedMs ?: 0L) / 60_000L,
                activeDaysCount = dailyStats.size,
                uniqueArtistsCount = uniqueArtistsCount,
                uniqueAlbumsCount = uniqueAlbumsCount,
                longestStreakDays = longestStreak,
                currentStreakDays = latestRunStreak,
                topArtistSharePercent = topArtistSharePercent,
                topArtistMinutes = topArtistMinutes,
                dominantDecade = dominantDecade,
                losslessSharePercent = losslessSharePercent,
                dominantFormat = dominantFormat,
                equivalentVinylSides = (totalMinutes / 22L).toInt(),
                daypartBreakdown = daypart,
                audioPersona = persona
            )
        }
    }
}
