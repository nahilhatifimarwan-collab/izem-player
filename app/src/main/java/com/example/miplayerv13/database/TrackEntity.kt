package com.example.miplayerv13.database

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "tracks",
    indices = [
        Index(value = ["album"]),
        Index(value = ["artist"]),
        Index(value = ["albumArtist"])
    ]
)
data class TrackEntity(
    @PrimaryKey val uri: String,
    val title: String,
    val artist: String,
    val album: String,
    val year: String,
    val albumArtPath: String?,
    val format: String,
    val playCount: Int = 0,
    val isFavorite: Boolean = false,
    val trackNumber: Int = 0,
    val discNumber: Int = 1,
    val genre: String = "",
    val durationMs: Long = 0L,
    val fileSizeBytes: Long = 0L,
    val isManuallyEdited: Boolean = false,
    val bitrateKbps: Int = 0,
    val sampleRateHz: Int = 0,
    val bitDepth: Int = 0,
    val albumArtist: String = ""
)
