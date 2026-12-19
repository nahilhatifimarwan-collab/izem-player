package com.example.miplayerv13.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [TrackEntity::class, PlaybackHistoryEvent::class],
    version = 6,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {

    abstract fun trackDao(): TrackDao
    abstract fun playbackHistoryDao(): PlaybackHistoryDao

    companion object {
        @Volatile
        private var INSTANCE: AppDatabase? = null

        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                try { db.execSQL("ALTER TABLE tracks ADD COLUMN trackNumber INTEGER NOT NULL DEFAULT 0") } catch (_: Exception) {}
                try { db.execSQL("ALTER TABLE tracks ADD COLUMN discNumber INTEGER NOT NULL DEFAULT 1") } catch (_: Exception) {}
            }
        }

        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                try {
                    db.execSQL(
                        """
                        CREATE TABLE IF NOT EXISTS `playback_history` (
                            `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                            `trackUri` TEXT NOT NULL,
                            `title` TEXT NOT NULL,
                            `artist` TEXT NOT NULL,
                            `album` TEXT NOT NULL,
                            `year` TEXT NOT NULL,
                            `durationMs` INTEGER NOT NULL,
                            `listenedMs` INTEGER NOT NULL,
                            `timestampMs` INTEGER NOT NULL
                        )
                        """.trimIndent()
                    )
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_playback_history_trackUri` ON `playback_history` (`trackUri`)")
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_playback_history_artist` ON `playback_history` (`artist`)")
                    db.execSQL("CREATE INDEX IF NOT EXISTS `index_playback_history_timestampMs` ON `playback_history` (`timestampMs`)")
                } catch (_: Exception) {}
            }
        }

        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                val trackAlterStatements = listOf(
                    "ALTER TABLE tracks ADD COLUMN genre TEXT NOT NULL DEFAULT ''",
                    "ALTER TABLE tracks ADD COLUMN durationMs INTEGER NOT NULL DEFAULT 0",
                    "ALTER TABLE tracks ADD COLUMN fileSizeBytes INTEGER NOT NULL DEFAULT 0",
                    "ALTER TABLE tracks ADD COLUMN isManuallyEdited INTEGER NOT NULL DEFAULT 0",
                    "ALTER TABLE tracks ADD COLUMN bitrateKbps INTEGER NOT NULL DEFAULT 0",
                    "ALTER TABLE tracks ADD COLUMN sampleRateHz INTEGER NOT NULL DEFAULT 0",
                    "ALTER TABLE tracks ADD COLUMN bitDepth INTEGER NOT NULL DEFAULT 0",
                    "CREATE INDEX IF NOT EXISTS `index_tracks_album` ON `tracks` (`album`)",
                    "CREATE INDEX IF NOT EXISTS `index_tracks_artist` ON `tracks` (`artist`)"
                )
                trackAlterStatements.forEach { sql ->
                    try { db.execSQL(sql) } catch (_: Exception) {}
                }
                val historyAlterStatements = listOf(
                    "ALTER TABLE playback_history ADD COLUMN genre TEXT NOT NULL DEFAULT ''",
                    "ALTER TABLE playback_history ADD COLUMN countsAsPlay INTEGER NOT NULL DEFAULT 1"
                )
                    historyAlterStatements.forEach { sql ->
                        try { db.execSQL(sql) } catch (_: Exception) {}
                    }
                }
            }

            val MIGRATION_5_6 = object : Migration(5, 6) {
                override fun migrate(db: SupportSQLiteDatabase) {
                    try { db.execSQL("ALTER TABLE tracks ADD COLUMN albumArtist TEXT NOT NULL DEFAULT ''") } catch (_: Exception) {}
                    try { db.execSQL("CREATE INDEX IF NOT EXISTS `index_tracks_albumArtist` ON `tracks` (`albumArtist`)") } catch (_: Exception) {}
                }
            }

        fun getDatabase(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                val instance = Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "miplayer_database"
                )
                    .addMigrations(MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6)
                    .build()
                INSTANCE = instance
                instance
            }
        }
    }
}
