package com.example.miplayerv13.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update

@Dao
interface TrackDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insertTrack(track: TrackEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun insertTracks(tracks: List<TrackEntity>): List<Long>

    @Update
    fun updateTrack(track: TrackEntity): Int

    @Query("UPDATE tracks SET playCount = playCount + 1 WHERE uri = :uri")
    fun incrementPlayCount(uri: String): Int

    @Query("SELECT * FROM tracks")
    fun getAllTracks(): List<TrackEntity>

    @Query("SELECT * FROM tracks WHERE uri = :uri LIMIT 1")
    fun getTrackByUri(uri: String): TrackEntity?

    @Query("SELECT * FROM tracks ORDER BY playCount DESC LIMIT :limit")
    fun getTopTracks(limit: Int): List<TrackEntity>

    @Query("SELECT * FROM tracks WHERE isFavorite = 1")
    fun getFavorites(): List<TrackEntity>

    @Query("DELETE FROM tracks WHERE uri = :uri")
    fun deleteTrackByUri(uri: String): Int
}
