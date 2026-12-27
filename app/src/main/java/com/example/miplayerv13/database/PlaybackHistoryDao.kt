package com.example.miplayerv13.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query

data class TopItemStat(
    val name: String,
    val count: Int,
    val totalTimeMs: Long
)

data class DailyListeningStat(
    val dayEpoch: Long,
    val listenedMs: Long,
    val validPlays: Int
)

@Dao
interface PlaybackHistoryDao {

    @Insert
    fun insertEvent(event: PlaybackHistoryEvent): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insertEvents(events: List<PlaybackHistoryEvent>): List<Long>

    @Query("SELECT * FROM playback_history ORDER BY timestampMs DESC")
    fun getAllEvents(): List<PlaybackHistoryEvent>

    @Query("SELECT * FROM playback_history ORDER BY timestampMs DESC LIMIT :limit")
    fun getRecentEvents(limit: Int): List<PlaybackHistoryEvent>

    @Query("SELECT COALESCE(MIN(timestampMs), 0) FROM playback_history WHERE listenedMs > 0")
    fun getEarliestTimestamp(): Long

    @Query("SELECT COUNT(*) FROM playback_history WHERE countsAsPlay = 1 AND timestampMs >= :sinceMs")
    fun getValidPlaysSince(sinceMs: Long): Int

    @Query("SELECT COALESCE(SUM(listenedMs), 0) FROM playback_history WHERE timestampMs >= :sinceMs")
    fun getTotalListenedTimeSince(sinceMs: Long): Long

    @Query("SELECT COUNT(*) FROM playback_history WHERE countsAsPlay = 1")
    fun getTotalPlays(): Int

    @Query("SELECT COALESCE(SUM(listenedMs), 0) FROM playback_history")
    fun getTotalListenedTimeMs(): Long

    @Query(
        "SELECT title AS name, SUM(CASE WHEN countsAsPlay = 1 THEN 1 ELSE 0 END) AS count, " +
            "SUM(listenedMs) AS totalTimeMs FROM playback_history " +
            "WHERE timestampMs >= :sinceMs AND listenedMs > 0 " +
            "GROUP BY title ORDER BY totalTimeMs DESC, count DESC LIMIT :limit"
    )
    fun getTopTracksSince(sinceMs: Long, limit: Int): List<TopItemStat>

    @Query(
        "SELECT artist AS name, SUM(CASE WHEN countsAsPlay = 1 THEN 1 ELSE 0 END) AS count, " +
            "SUM(listenedMs) AS totalTimeMs FROM playback_history " +
            "WHERE timestampMs >= :sinceMs AND artist != 'Artista desconocido' AND artist != '' AND listenedMs > 0 " +
            "GROUP BY artist ORDER BY totalTimeMs DESC, count DESC LIMIT :limit"
    )
    fun getTopArtistsSince(sinceMs: Long, limit: Int): List<TopItemStat>

    @Query(
        "SELECT album AS name, SUM(CASE WHEN countsAsPlay = 1 THEN 1 ELSE 0 END) AS count, " +
            "SUM(listenedMs) AS totalTimeMs FROM playback_history " +
            "WHERE timestampMs >= :sinceMs AND album != 'Álbum local' AND album != '' AND listenedMs > 0 " +
            "GROUP BY album ORDER BY totalTimeMs DESC, count DESC LIMIT :limit"
    )
    fun getTopAlbumsSince(sinceMs: Long, limit: Int): List<TopItemStat>

    @Query(
        "SELECT genre AS name, SUM(CASE WHEN countsAsPlay = 1 THEN 1 ELSE 0 END) AS count, " +
            "SUM(listenedMs) AS totalTimeMs FROM playback_history " +
            "WHERE timestampMs >= :sinceMs AND genre != '' AND genre != 'Desconocido' AND listenedMs > 0 " +
            "GROUP BY genre ORDER BY totalTimeMs DESC, count DESC LIMIT :limit"
    )
    fun getTopGenresSince(sinceMs: Long, limit: Int): List<TopItemStat>

    @Query(
        "SELECT (timestampMs / 86400000) AS dayEpoch, SUM(listenedMs) AS listenedMs, " +
            "SUM(CASE WHEN countsAsPlay = 1 THEN 1 ELSE 0 END) AS validPlays " +
            "FROM playback_history WHERE timestampMs >= :sinceMs " +
            "GROUP BY dayEpoch ORDER BY dayEpoch ASC"
    )
    fun getDailyStatsSince(sinceMs: Long): List<DailyListeningStat>

    @Query("SELECT title AS name, SUM(CASE WHEN countsAsPlay = 1 THEN 1 ELSE 0 END) AS count, SUM(listenedMs) AS totalTimeMs FROM playback_history WHERE listenedMs > 0 GROUP BY title HAVING SUM(CASE WHEN countsAsPlay = 1 THEN 1 ELSE 0 END) > 0 ORDER BY totalTimeMs DESC, count DESC LIMIT :limit")
    fun getTopTracks(limit: Int): List<TopItemStat>

    @Query("SELECT artist AS name, SUM(CASE WHEN countsAsPlay = 1 THEN 1 ELSE 0 END) AS count, SUM(listenedMs) AS totalTimeMs FROM playback_history WHERE artist != 'Artista desconocido' AND artist != '' AND listenedMs > 0 GROUP BY artist HAVING SUM(CASE WHEN countsAsPlay = 1 THEN 1 ELSE 0 END) > 0 ORDER BY totalTimeMs DESC, count DESC LIMIT :limit")
    fun getTopArtists(limit: Int): List<TopItemStat>

    @Query("SELECT album AS name, SUM(CASE WHEN countsAsPlay = 1 THEN 1 ELSE 0 END) AS count, SUM(listenedMs) AS totalTimeMs FROM playback_history WHERE album != 'Álbum local' AND album != '' AND listenedMs > 0 GROUP BY album HAVING SUM(CASE WHEN countsAsPlay = 1 THEN 1 ELSE 0 END) > 0 ORDER BY totalTimeMs DESC, count DESC LIMIT :limit")
    fun getTopAlbums(limit: Int): List<TopItemStat>

    @Query("DELETE FROM playback_history")
    fun clearHistory(): Int
}
