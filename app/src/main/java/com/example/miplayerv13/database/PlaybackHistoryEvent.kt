package com.example.miplayerv13.database

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Evento individual de sesión de escucha real para Wrapped y estadísticas locales.
 * Registra exclusivamente tiempo real de reproducción en primer/segundo plano activo
 * y marca `countsAsPlay = true` únicamente cuando supera el umbral de escucha válida.
 */
@Entity(
    tableName = "playback_history",
    indices = [
        Index(value = ["trackUri"]),
        Index(value = ["artist"]),
        Index(value = ["timestampMs"])
    ]
)
data class PlaybackHistoryEvent(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val trackUri: String,
    val title: String,
    val artist: String,
    val album: String,
    val year: String,
    val durationMs: Long,
    val listenedMs: Long,
    val timestampMs: Long = System.currentTimeMillis(),
    val genre: String = "",
    val countsAsPlay: Boolean = true
)
