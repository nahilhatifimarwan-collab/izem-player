package com.example.miplayerv13.data

import android.content.SharedPreferences
import com.example.miplayerv13.database.PlaybackHistoryEvent
import com.example.miplayerv13.database.TrackEntity

data class BackupCategorySelection(
    val includeTracksMetadata: Boolean = true,
    val includePlaybackHistory: Boolean = true,
    val includePlaylistsAndFavorites: Boolean = true,
    val includeSettingsAndDsp: Boolean = true,
    val includeUserProfile: Boolean = true
)

data class BackupPreviewStats(
    val tracksCount: Int = 0,
    val historyEventsCount: Int = 0,
    val playlistsCount: Int = 0,
    val settingsCount: Int = 0,
    val estimatedBytes: Long = 0L
)

enum class BackupImportStrategy(val label: String, val description: String) {
    MERGE_SAFE(
        "Combinar (Recomendado)",
        "Conserva pistas editadas manualmente, añade faltantes y preserva historial actual"
    ),
    REPLACE_SELECTED(
        "Reemplazar seleccionados",
        "Restaura exactamente las categorías marcadas de la copia de seguridad"
    )
}

data class ParsedBackupSummary(
    val schemaVersion: Int,
    val exportedAtMs: Long,
    val tracks: List<TrackEntity>,
    val historyEvents: List<PlaybackHistoryEvent>,
    val playlistNames: List<String>,
    val playlistSongsMap: Map<String, String>,
    val playlistCoversMap: Map<String, String>,
    val studioSettings: Map<String, Any>,
    val dspSettings: Map<String, Any>,
    val playlistDescriptionsMap: Map<String, String> = emptyMap(),
    val playlistTagsMap: Map<String, String> = emptyMap(),
    val userProfile: IzemUserProfile? = null,
    val sourceApp: String = "IZEM"
)

sealed class BackupValidationResult {
    data class Valid(val summary: ParsedBackupSummary) : BackupValidationResult()
    data class Invalid(val errorMessage: String) : BackupValidationResult()
}

/**
 * Manual, local-only JSON backup builder & validator for Izem.
 * Uses pure-Kotlin RFC 8259 JSON serialization & parsing so it runs deterministically
 * across both Android devices and JVM unit tests with zero external dependencies.
 */
object IzemBackupManager {

    const val CURRENT_SCHEMA_VERSION = 1
    private const val APP_MAGIC = "IZEM_AUDIO_BACKUP"

    fun estimateBackupSize(
        tracks: List<TrackEntity>,
        historyEvents: List<PlaybackHistoryEvent>,
        playlistCount: Int,
        selection: BackupCategorySelection
    ): BackupPreviewStats {
        var bytes = 240L
        val tCount = if (selection.includeTracksMetadata) tracks.size else 0
        val hCount = if (selection.includePlaybackHistory) historyEvents.size else 0
        val pCount = if (selection.includePlaylistsAndFavorites) playlistCount else 0
        val sCount = if (selection.includeSettingsAndDsp) 22 else 0

        if (selection.includeTracksMetadata) bytes += tCount * 310L
        if (selection.includePlaybackHistory) bytes += hCount * 220L
        if (selection.includePlaylistsAndFavorites) bytes += pCount * 480L
        if (selection.includeSettingsAndDsp) bytes += 1200L

        return BackupPreviewStats(
            tracksCount = tCount,
            historyEventsCount = hCount,
            playlistsCount = pCount,
            settingsCount = sCount,
            estimatedBytes = bytes
        )
    }

    fun exportToJsonString(
        tracks: List<TrackEntity>,
        historyEvents: List<PlaybackHistoryEvent>,
        playlistNames: List<String>,
        playlistSongsMap: Map<String, String>,
        playlistCoversMap: Map<String, String>,
        studioPrefs: SharedPreferences?,
        dspPrefs: SharedPreferences?,
        selection: BackupCategorySelection,
        nowMs: Long = System.currentTimeMillis(),
        playlistDescriptionsMap: Map<String, String> = emptyMap(),
        playlistTagsMap: Map<String, String> = emptyMap(),
        userProfile: IzemUserProfile? = null
    ): String {
        val root = linkedMapOf<String, Any?>(
            "app" to APP_MAGIC,
            "compatibleWith" to "BitChord",
            "schemaVersion" to CURRENT_SCHEMA_VERSION,
            "exportedAtMs" to nowMs,
            "includesAudioFiles" to false
        )

        if (selection.includeTracksMetadata) {
            root["tracks"] = tracks.map { t ->
                linkedMapOf<String, Any?>(
                    "uri" to t.uri,
                    "title" to t.title,
                    "artist" to t.artist,
                    "album" to t.album,
                    "year" to t.year,
                    "albumArtPath" to (t.albumArtPath ?: ""),
                    "format" to t.format,
                    "playCount" to t.playCount,
                    "isFavorite" to t.isFavorite,
                    "trackNumber" to t.trackNumber,
                    "discNumber" to t.discNumber,
                    "genre" to t.genre,
                    "durationMs" to t.durationMs,
                    "fileSizeBytes" to t.fileSizeBytes,
                    "isManuallyEdited" to t.isManuallyEdited,
                    "bitrateKbps" to t.bitrateKbps,
                    "sampleRateHz" to t.sampleRateHz,
                    "bitDepth" to t.bitDepth,
                    "albumArtist" to t.albumArtist
                )
            }
        }

        if (selection.includePlaybackHistory) {
            root["playbackHistory"] = historyEvents.map { e ->
                linkedMapOf<String, Any?>(
                    "trackUri" to e.trackUri,
                    "title" to e.title,
                    "artist" to e.artist,
                    "album" to e.album,
                    "year" to e.year,
                    "durationMs" to e.durationMs,
                    "listenedMs" to e.listenedMs,
                    "timestampMs" to e.timestampMs,
                    "genre" to e.genre,
                    "countsAsPlay" to e.countsAsPlay
                )
            }
        }

        if (selection.includePlaylistsAndFavorites) {
            root["playlists"] = linkedMapOf<String, Any?>(
                "names" to playlistNames.toList(),
                "songsMap" to playlistSongsMap.toMap(),
                "coversMap" to playlistCoversMap.toMap(),
                "descriptionsMap" to playlistDescriptionsMap.toMap(),
                "tagsMap" to playlistTagsMap.toMap()
            )
        }

        if (selection.includeUserProfile && userProfile != null) {
            root["userProfile"] = userProfile.toJsonMap()
        }

        if (selection.includeSettingsAndDsp) {
            root["studioSettings"] = serializePrefsMap(studioPrefs, excludePlaylistKeys = false)
            root["dspSettings"] = serializePrefsMap(dspPrefs, excludePlaylistKeys = true)
        }

        return encodeJsonValue(root, indent = 0)
    }

    /**
     * Exporta una copia compatible con BitChord (.json) preservando playlists,
     * favoritos, historial de escucha, metadatos de pistas y ajustes seguros (sin claves secretas).
     */
    fun exportToBitChordJsonString(
        tracks: List<TrackEntity>,
        historyEvents: List<PlaybackHistoryEvent>,
        playlistNames: List<String>,
        playlistSongsMap: Map<String, String>,
        playlistCoversMap: Map<String, String>,
        studioPrefs: SharedPreferences?,
        dspPrefs: SharedPreferences?,
        selection: BackupCategorySelection,
        nowMs: Long = System.currentTimeMillis(),
        playlistDescriptionsMap: Map<String, String> = emptyMap(),
        playlistTagsMap: Map<String, String> = emptyMap(),
        userProfile: IzemUserProfile? = null
    ): String {
        val root = linkedMapOf<String, Any?>(
            "app" to "BitChord",
            "exportedBy" to "IZEM",
            "schemaVersion" to CURRENT_SCHEMA_VERSION,
            "exportedAtMs" to nowMs,
            "includesAudioFiles" to false
        )

        if (selection.includeTracksMetadata) {
            root["tracks"] = tracks.map { t ->
                linkedMapOf<String, Any?>(
                    "uri" to t.uri,
                    "path" to t.uri,
                    "title" to t.title,
                    "artist" to t.artist,
                    "album" to t.album,
                    "albumArtist" to t.albumArtist,
                    "year" to t.year,
                    "durationMs" to t.durationMs,
                    "playCount" to t.playCount,
                    "isFavorite" to t.isFavorite,
                    "trackNumber" to t.trackNumber,
                    "discNumber" to t.discNumber,
                    "genre" to t.genre,
                    "format" to t.format,
                    "bitrateKbps" to t.bitrateKbps,
                    "sampleRateHz" to t.sampleRateHz,
                    "bitDepth" to t.bitDepth,
                    "fileSizeBytes" to t.fileSizeBytes,
                    "isManuallyEdited" to t.isManuallyEdited,
                    "albumArtPath" to (t.albumArtPath ?: "")
                )
            }
        }

        if (selection.includePlaylistsAndFavorites) {
            val favs = linkedSetOf<String>()
            tracks.filter { it.isFavorite }.forEach { t ->
                if (t.title.isNotBlank()) favs.add(t.title)
            }
            playlistSongsMap["Favoritos Izem"].orEmpty()
                .split("|")
                .map { it.trim() }
                .filter { it.isNotBlank() }
                .forEach { favs.add(it) }
            root["favorites"] = favs.toList()

            root["playlists"] = playlistNames.mapNotNull { name ->
                val cleanName = name.trim()
                if (cleanName.isBlank()) return@mapNotNull null
                val items = playlistSongsMap[name].orEmpty()
                    .split("|")
                    .map { it.trim() }
                    .filter { it.isNotBlank() }
                linkedMapOf<String, Any?>(
                    "name" to cleanName,
                    "tracks" to items,
                    "description" to playlistDescriptionsMap[name].orEmpty(),
                    "cover" to playlistCoversMap[name].orEmpty(),
                    "tags" to playlistTagsMap[name].orEmpty()
                )
            }
        }

        if (selection.includePlaybackHistory) {
            root["listeningHistory"] = historyEvents.map { e ->
                linkedMapOf<String, Any?>(
                    "trackUri" to e.trackUri,
                    "title" to e.title,
                    "artist" to e.artist,
                    "album" to e.album,
                    "year" to e.year,
                    "durationMs" to e.durationMs,
                    "listenedMs" to e.listenedMs,
                    "playedAt" to e.timestampMs,
                    "timestampMs" to e.timestampMs,
                    "genre" to e.genre,
                    "countsAsPlay" to e.countsAsPlay
                )
            }
        }

        if (selection.includeSettingsAndDsp) {
            val flatSettings = linkedMapOf<String, Any?>()
            serializeFlatPrefsMap(studioPrefs, excludePlaylistKeys = false).forEach { (k, v) ->
                flatSettings[k] = v
            }
            serializeFlatPrefsMap(dspPrefs, excludePlaylistKeys = true).forEach { (k, v) ->
                flatSettings[k] = v
            }
            // Alias estándar de BitChord para interoperabilidad directa
            (flatSettings["crossfade_sec"] as? Number)?.toInt()?.let {
                flatSettings["crossfadeSeconds"] = it
            }
            (flatSettings["dj_automix_enabled"] as? Boolean)?.let {
                flatSettings["automix"] = it
            }
            (flatSettings["gapless_enabled"] as? Boolean)?.let {
                flatSettings["gapless"] = it
            }
            (flatSettings["replaygain_enabled"] as? Boolean)?.let {
                flatSettings["replayGain"] = it
            }
            (flatSettings["eq_enabled"] as? Boolean)?.let {
                flatSettings["eqEnabled"] = it
            }
            (flatSettings["lockscreen_overlay_enabled"] as? Boolean)?.let {
                flatSettings["lockScreenOverlay"] = it
            }
            root["settings"] = flatSettings
        }

        if (selection.includeUserProfile && userProfile != null) {
            root["profile"] = userProfile.toJsonMap()
        }

        return encodeJsonValue(root, indent = 0)
    }

    private fun isSecretPrefKey(k: String): Boolean {
        return k == "groq_api_key" ||
            k.contains("api_key", ignoreCase = true) ||
            k.contains("key", ignoreCase = true) ||
            k.contains("secret", ignoreCase = true) ||
            k.contains("token", ignoreCase = true) ||
            k.contains("password", ignoreCase = true) ||
            k.contains("auth", ignoreCase = true)
    }

    private fun serializeFlatPrefsMap(
        prefs: SharedPreferences?,
        excludePlaylistKeys: Boolean
    ): Map<String, Any?> {
        if (prefs == null) return emptyMap()
        val out = linkedMapOf<String, Any?>()
        prefs.all.forEach { (k, v) ->
            if (isSecretPrefKey(k)) return@forEach
            if (excludePlaylistKeys && (
                    k == "saved_playlists" ||
                        k.startsWith("pl_songs_") ||
                        k.startsWith("pl_cover_") ||
                        k.startsWith("pl_desc_") ||
                        k.startsWith("pl_tags_")
                    )
            ) {
                return@forEach
            }
            if (v is Boolean || v is Int || v is Long || v is Float || v is String) {
                out[k] = v
            }
        }
        return out
    }

    private fun serializePrefsMap(
        prefs: SharedPreferences?,
        excludePlaylistKeys: Boolean
    ): Map<String, Any?> {
        if (prefs == null) return emptyMap()
        val out = linkedMapOf<String, Any?>()
        prefs.all.forEach { (k, v) ->
            if (isSecretPrefKey(k)) {
                return@forEach
            }
            if (excludePlaylistKeys && (
                    k == "saved_playlists" ||
                        k.startsWith("pl_songs_") ||
                        k.startsWith("pl_cover_") ||
                        k.startsWith("pl_desc_") ||
                        k.startsWith("pl_tags_")
                    )
            ) {
                return@forEach
            }
            val typeName = when (v) {
                is Boolean -> "Boolean"
                is Int -> "Int"
                is Long -> "Long"
                is Float -> "Float"
                is String -> "String"
                else -> null
            }
            if (typeName != null) {
                out[k] = linkedMapOf<String, Any?>("type" to typeName, "value" to v)
            }
        }
        return out
    }

    @Suppress("UNCHECKED_CAST")
    fun validateBackupJson(jsonText: String): BackupValidationResult {
        return try {
            val root = PureJsonParser(jsonText).parseValue() as? Map<String, Any?>
                ?: return BackupValidationResult.Invalid("El contenido raíz no es un objeto JSON válido.")
            val appField = root["app"]?.toString()
            if (appField != APP_MAGIC) {
                val sourceHint = listOfNotNull(
                    appField,
                    root["source"]?.toString(),
                    root["exporter"]?.toString(),
                    root["exportedBy"]?.toString()
                ).any { it.contains("bitchord", ignoreCase = true) }
                val hasMusicBackupKeys = appField == null && listOf(
                    "playlists", "favorites", "likedSongs", "likedTracks",
                    "history", "listeningHistory", "playHistory", "playbackHistory",
                    "tracks", "songs", "library", "settings", "preferences"
                ).any { root.containsKey(it) }
                return if (sourceHint || hasMusicBackupKeys) {
                    parseBitChordBackup(root)
                } else {
                    BackupValidationResult.Invalid("El archivo no corresponde a una copia válida de Izem o BitChord.")
                }
            }
            val schema = asInt(root["schemaVersion"], -1)
            if (schema !in 1..CURRENT_SCHEMA_VERSION) {
                return BackupValidationResult.Invalid("Versión de copia ($schema) incompatible con esta versión de Izem.")
            }
            val exportedAt = asLong(root["exportedAtMs"], 0L)

            val tracks = (root["tracks"] as? List<*>)?.mapNotNull { entry ->
                val o = entry as? Map<String, Any?> ?: return@mapNotNull null
                val uri = o["uri"]?.toString().orEmpty()
                if (uri.isBlank()) return@mapNotNull null
                TrackEntity(
                    uri = uri,
                    title = o["title"]?.toString()?.ifBlank { "Pista sin título" } ?: "Pista sin título",
                    artist = o["artist"]?.toString()?.ifBlank { "Artista desconocido" } ?: "Artista desconocido",
                    album = o["album"]?.toString()?.ifBlank { "Álbum local" } ?: "Álbum local",
                    year = o["year"]?.toString().orEmpty(),
                    albumArtPath = o["albumArtPath"]?.toString()?.takeIf { it.isNotBlank() },
                    format = o["format"]?.toString().orEmpty(),
                    playCount = asInt(o["playCount"], 0),
                    isFavorite = asBool(o["isFavorite"], false),
                    trackNumber = asInt(o["trackNumber"], 0),
                    discNumber = asInt(o["discNumber"], 1),
                    genre = o["genre"]?.toString().orEmpty(),
                    durationMs = asLong(o["durationMs"], 0L),
                    fileSizeBytes = asLong(o["fileSizeBytes"], 0L),
                    isManuallyEdited = asBool(o["isManuallyEdited"], false),
                    bitrateKbps = asInt(o["bitrateKbps"], 0),
                    sampleRateHz = asInt(o["sampleRateHz"], 0),
                    bitDepth = asInt(o["bitDepth"], 0),
                    albumArtist = o["albumArtist"]?.toString().orEmpty()
                )
            } ?: emptyList()

            val history = (root["playbackHistory"] as? List<*>)?.mapNotNull { entry ->
                val o = entry as? Map<String, Any?> ?: return@mapNotNull null
                val uri = o["trackUri"]?.toString().orEmpty()
                if (uri.isBlank()) return@mapNotNull null
                PlaybackHistoryEvent(
                    trackUri = uri,
                    title = o["title"]?.toString().orEmpty(),
                    artist = o["artist"]?.toString().orEmpty(),
                    album = o["album"]?.toString().orEmpty(),
                    year = o["year"]?.toString().orEmpty(),
                    durationMs = asLong(o["durationMs"], 0L),
                    listenedMs = asLong(o["listenedMs"], 0L),
                    timestampMs = asLong(o["timestampMs"], 0L),
                    genre = o["genre"]?.toString().orEmpty(),
                    countsAsPlay = asBool(o["countsAsPlay"], true)
                )
            } ?: emptyList()

            val plNames = mutableListOf<String>()
            val plSongs = mutableMapOf<String, String>()
            val plCovers = mutableMapOf<String, String>()
            val plDescs = mutableMapOf<String, String>()
            val plTags = mutableMapOf<String, String>()
            (root["playlists"] as? Map<String, Any?>)?.let { plObj ->
                (plObj["names"] as? List<*>)?.forEach { n ->
                    val clean = n?.toString()?.trim().orEmpty()
                    if (clean.isNotBlank()) plNames.add(clean)
                }
                (plObj["songsMap"] as? Map<String, Any?>)?.forEach { (k, v) ->
                    if (v != null) plSongs[k] = v.toString()
                }
                (plObj["coversMap"] as? Map<String, Any?>)?.forEach { (k, v) ->
                    if (v != null) plCovers[k] = v.toString()
                }
                (plObj["descriptionsMap"] as? Map<String, Any?>)?.forEach { (k, v) ->
                    if (v != null) plDescs[k] = v.toString()
                }
                (plObj["tagsMap"] as? Map<String, Any?>)?.forEach { (k, v) ->
                    if (v != null) plTags[k] = v.toString()
                }
            }

            val parsedUserProfile = (root["userProfile"] as? Map<String, Any?>)?.let {
                IzemUserProfile.fromJsonMap(it)
            }

            val studioMap = parsePrefsMap(root["studioSettings"] as? Map<String, Any?>)
            val dspMap = parsePrefsMap(root["dspSettings"] as? Map<String, Any?>)

            BackupValidationResult.Valid(
                ParsedBackupSummary(
                    schemaVersion = schema,
                    exportedAtMs = exportedAt,
                    tracks = tracks,
                    historyEvents = history,
                    playlistNames = plNames,
                    playlistSongsMap = plSongs,
                    playlistCoversMap = plCovers,
                    studioSettings = studioMap,
                    dspSettings = dspMap,
                    playlistDescriptionsMap = plDescs,
                    playlistTagsMap = plTags,
                    userProfile = parsedUserProfile,
                    sourceApp = "IZEM"
                )
            )
        } catch (e: Exception) {
            BackupValidationResult.Invalid("Archivo JSON dañado o con estructura inválida: ${e.message ?: "error de lectura"}")
        }
    }

    private fun parseBitChordBackup(root: Map<String, Any?>): BackupValidationResult {
        return try {
            val schema = asInt(root["schemaVersion"] ?: root["version"], 1).coerceAtLeast(1)
            val exportedAt = asLong(
                root["exportedAtMs"] ?: root["exportedAt"] ?: root["timestampMs"] ?: root["timestamp"],
                0L
            )

            // 1) Favorites / Liked Songs (strings or track objects)
            val favoriteRefs = linkedSetOf<String>()
            val rawFavs = (root["favorites"] ?: root["likedSongs"] ?: root["likedTracks"]) as? List<*>
            rawFavs?.forEach { item ->
                when (item) {
                    is String -> item.trim().takeIf { it.isNotBlank() }?.let { favoriteRefs.add(it) }
                    is Map<*, *> -> {
                        val ref = (item["title"] ?: item["name"] ?: item["uri"] ?: item["path"])?.toString()?.trim()
                        if (!ref.isNullOrBlank()) favoriteRefs.add(ref)
                    }
                }
            }
            val favLowerSet = favoriteRefs.map { it.lowercase() }.toHashSet()

            // 2) Tracks / Songs / Library
            val rawTracks = (root["tracks"] ?: root["songs"] ?: root["library"]) as? List<*>
            val tracks = rawTracks?.mapNotNull { entry ->
                val o = entry as? Map<String, Any?> ?: return@mapNotNull null
                val uri = (o["uri"] ?: o["path"] ?: o["filePath"] ?: o["contentUri"] ?: o["id"])
                    ?.toString()?.trim().orEmpty()
                val title = (o["title"] ?: o["name"])?.toString()?.trim().orEmpty()
                if (uri.isBlank()) return@mapNotNull null
                val artist = (o["artist"] ?: o["artistName"])?.toString()?.ifBlank { "Artista desconocido" }
                    ?: "Artista desconocido"
                val album = (o["album"] ?: o["albumName"])?.toString()?.ifBlank { "Álbum local" }
                    ?: "Álbum local"
                val isFavFlag = asBool(o["isFavorite"] ?: o["favorite"] ?: o["liked"], false) ||
                    uri.lowercase() in favLowerSet ||
                    (title.isNotBlank() && title.lowercase() in favLowerSet)
                TrackEntity(
                    uri = uri,
                    title = title.ifBlank { "Pista sin título" },
                    artist = artist,
                    album = album,
                    year = (o["year"] ?: o["releaseYear"])?.toString().orEmpty(),
                    albumArtPath = (o["albumArtPath"] ?: o["artworkUri"] ?: o["coverUri"])
                        ?.toString()?.takeIf { it.isNotBlank() },
                    format = (o["format"] ?: o["codec"])?.toString().orEmpty(),
                    playCount = asInt(o["playCount"] ?: o["plays"], 0),
                    isFavorite = isFavFlag,
                    trackNumber = asInt(o["trackNumber"] ?: o["track"], 0),
                    discNumber = asInt(o["discNumber"] ?: o["disc"], 1),
                    genre = o["genre"]?.toString().orEmpty(),
                    durationMs = asLong(o["durationMs"] ?: o["duration"], 0L),
                    fileSizeBytes = asLong(o["fileSizeBytes"] ?: o["fileSize"], 0L),
                    isManuallyEdited = asBool(o["isManuallyEdited"], false),
                    bitrateKbps = asInt(o["bitrateKbps"] ?: o["bitrate"], 0),
                    sampleRateHz = asInt(o["sampleRateHz"] ?: o["sampleRate"], 0),
                    bitDepth = asInt(o["bitDepth"], 0),
                    albumArtist = (o["albumArtist"] ?: o["album_artist"])?.toString().orEmpty()
                )
            } ?: emptyList()

            // 3) Listening / Playback History
            val rawHistory = (root["playbackHistory"] ?: root["listeningHistory"] ?: root["playHistory"] ?: root["history"]) as? List<*>
            val history = (rawHistory?.mapNotNull { entry ->
                val o = entry as? Map<String, Any?> ?: return@mapNotNull null
                val uri = (o["trackUri"] ?: o["uri"] ?: o["path"] ?: o["filePath"] ?: o["songId"])
                    ?.toString()?.trim().orEmpty()
                if (uri.isBlank()) return@mapNotNull null
                val durationMs = asLong(o["durationMs"] ?: o["duration"], 0L)
                val listenedMs = asLong(o["listenedMs"] ?: o["playTimeMs"] ?: o["playedMs"], durationMs)
                val ts = asLong(o["timestampMs"] ?: o["timestamp"] ?: o["playedAt"] ?: o["dateMs"], 0L)
                PlaybackHistoryEvent(
                    trackUri = uri,
                    title = (o["title"] ?: o["trackTitle"] ?: o["name"])?.toString().orEmpty(),
                    artist = (o["artist"] ?: o["artistName"])?.toString().orEmpty(),
                    album = (o["album"] ?: o["albumName"])?.toString().orEmpty(),
                    year = (o["year"] ?: o["releaseYear"])?.toString().orEmpty(),
                    durationMs = durationMs,
                    listenedMs = listenedMs,
                    timestampMs = ts,
                    genre = o["genre"]?.toString().orEmpty(),
                    countsAsPlay = asBool(o["countsAsPlay"] ?: o["completed"], true)
                )
            } ?: emptyList()).toMutableList()

            // BitChord-1.12 monthly StoredBucket format: root["listening"] = [{ "month": "YYYY-MM", "tracks": [...] }]
            (root["listening"] as? List<*>)?.forEach { bucketAny ->
                val bucket = bucketAny as? Map<*, *> ?: return@forEach
                val monthStr = bucket["month"]?.toString().orEmpty()
                val monthFallbackTs = parseMonthMidpointEpochMs(monthStr)
                (bucket["tracks"] as? List<*>)?.forEach { trAny ->
                    val t = trAny as? Map<*, *> ?: return@forEach
                    val uri = (t["id"] ?: t["uri"] ?: t["videoId"] ?: t["path"])?.toString()?.trim().orEmpty()
                    val title = (t["title"] ?: t["name"])?.toString()?.trim().orEmpty()
                    if (uri.isBlank() && title.isBlank()) return@forEach
                    val plays = asInt(t["plays"], 1)
                    val listenedMs = asLong(t["ms"] ?: t["listenedMs"], 0L)
                    history.add(
                        PlaybackHistoryEvent(
                            trackUri = uri.ifBlank { "bitchord:$title" },
                            title = title,
                            artist = (t["artist"] ?: t["artistName"])?.toString().orEmpty(),
                            album = (t["album"] ?: t["albumName"])?.toString().orEmpty(),
                            year = if (monthStr.length >= 4) monthStr.take(4) else "",
                            durationMs = listenedMs,
                            listenedMs = listenedMs,
                            timestampMs = monthFallbackTs,
                            genre = t["genre"]?.toString().orEmpty(),
                            countsAsPlay = plays > 0
                        )
                    )
                }
            }

            // 4) Playlists (supports BitChord List<Map> AND IZEM/generic Map)
            val plNames = mutableListOf<String>()
            val plSongs = mutableMapOf<String, String>()
            val plCovers = mutableMapOf<String, String>()
            val plDescs = mutableMapOf<String, String>()
            val plTags = mutableMapOf<String, String>()

            fun sanitizeItem(raw: String): String = raw.replace("|", " ").trim()

            fun extractPlaylistItems(rawItems: Any?): List<String> {
                val list = rawItems as? List<*> ?: return emptyList()
                return list.mapNotNull { item ->
                    when (item) {
                        is String -> sanitizeItem(item).takeIf { it.isNotBlank() }
                        is Map<*, *> -> {
                            val label = (item["title"] ?: item["name"] ?: item["uri"] ?: item["path"])?.toString()
                            label?.let { sanitizeItem(it) }?.takeIf { it.isNotBlank() }
                        }
                        else -> null
                    }
                }
            }

            when (val rawPlaylists = root["playlists"]) {
                is List<*> -> {
                    rawPlaylists.forEach { elem ->
                        val o = elem as? Map<*, *> ?: return@forEach
                        val name = (o["name"] ?: o["title"])?.toString()?.trim().orEmpty()
                        if (name.isBlank()) return@forEach
                        if (name !in plNames) plNames.add(name)
                        val items = extractPlaylistItems(o["tracks"] ?: o["songs"] ?: o["items"])
                        if (items.isNotEmpty()) plSongs[name] = items.joinToString("|")
                        val cov = (o["cover"] ?: o["coverUri"] ?: o["artwork"])?.toString()?.trim()
                        if (!cov.isNullOrBlank()) plCovers[name] = cov
                        val desc = o["description"]?.toString()?.trim()
                        if (!desc.isNullOrBlank()) plDescs[name] = desc
                        val tags = o["tags"]?.toString()?.trim()
                        if (!tags.isNullOrBlank()) plTags[name] = tags
                    }
                }
                is Map<*, *> -> {
                    val hasIzemShape = rawPlaylists.containsKey("names") || rawPlaylists.containsKey("songsMap")
                    if (hasIzemShape) {
                        (rawPlaylists["names"] as? List<*>)?.forEach { n ->
                            val clean = n?.toString()?.trim().orEmpty()
                            if (clean.isNotBlank() && clean !in plNames) plNames.add(clean)
                        }
                        (rawPlaylists["songsMap"] as? Map<*, *>)?.forEach { (k, v) ->
                            val key = k?.toString() ?: return@forEach
                            if (v != null) plSongs[key] = v.toString()
                        }
                        (rawPlaylists["coversMap"] as? Map<*, *>)?.forEach { (k, v) ->
                            val key = k?.toString() ?: return@forEach
                            if (v != null) plCovers[key] = v.toString()
                        }
                        (rawPlaylists["descriptionsMap"] as? Map<*, *>)?.forEach { (k, v) ->
                            val key = k?.toString() ?: return@forEach
                            if (v != null) plDescs[key] = v.toString()
                        }
                        (rawPlaylists["tagsMap"] as? Map<*, *>)?.forEach { (k, v) ->
                            val key = k?.toString() ?: return@forEach
                            if (v != null) plTags[key] = v.toString()
                        }
                    } else {
                        rawPlaylists.forEach { (k, v) ->
                            val name = k?.toString()?.trim().orEmpty()
                            if (name.isBlank()) return@forEach
                            if (name !in plNames) plNames.add(name)
                            val items = extractPlaylistItems(v)
                            if (items.isNotEmpty()) plSongs[name] = items.joinToString("|")
                        }
                    }
                }
            }

            if (favoriteRefs.isNotEmpty()) {
                val favPlName = "Favoritos Izem"
                val existingFavs = plSongs[favPlName].orEmpty().split("|").map { it.trim() }.filter { it.isNotBlank() }
                val mergedFavs = (existingFavs + favoriteRefs.map { sanitizeItem(it) }.filter { it.isNotBlank() }).distinct()
                if (favPlName !in plNames) plNames.add(favPlName)
                plSongs[favPlName] = mergedFavs.joinToString("|")
            }

            // 5) Settings & Preferences (supports flat and typed maps; strips secrets)
            val studioMap = parseFlexiblePrefsMap(root["studioSettings"] as? Map<*, *>).toMutableMap()
            val dspMap = parseFlexiblePrefsMap(root["dspSettings"] as? Map<*, *>).toMutableMap()
            val combinedRaw = parseFlexiblePrefsMap((root["settings"] ?: root["preferences"]) as? Map<*, *>)
            combinedRaw.forEach { (k, v) ->
                when (k) {
                    "crossfade", "crossfadeSeconds", "crossfadeDuration" -> {
                        val sec = when (v) {
                            is Number -> v.toInt()
                            is String -> v.toIntOrNull()
                            else -> null
                        }
                        if (sec != null) dspMap["crossfade_sec"] = sec
                    }
                    "automix", "autoMixEnabled", "djAutoMix" -> {
                        val enabled = asBool(v, false)
                        dspMap["dj_automix_enabled"] = enabled
                    }
                    "gapless", "gaplessPlayback" -> {
                        dspMap["gapless_enabled"] = asBool(v, false)
                    }
                    "replayGain", "replayGainEnabled" -> {
                        dspMap["replaygain_enabled"] = asBool(v, false)
                    }
                    "eqEnabled", "equalizerEnabled" -> {
                        dspMap["eq_enabled"] = asBool(v, false)
                    }
                    "lockScreenOverlay", "showOnLockScreen" -> {
                        studioMap["lockscreen_overlay_enabled"] = asBool(v, false)
                    }
                    else -> {
                        if (!dspMap.containsKey(k) && !studioMap.containsKey(k)) {
                            studioMap[k] = v
                        }
                    }
                }
            }

            // 6) Profile
            val rawProfile = (root["userProfile"] ?: root["profile"] ?: root["account"]) as? Map<*, *>
            val parsedUserProfile = rawProfile?.let { p ->
                val normalized = linkedMapOf<String, Any?>(
                    "displayName" to (p["displayName"] ?: p["name"] ?: p["username"] ?: "Oyente Izem"),
                    "handle" to (p["handle"] ?: p["username"] ?: "@izem"),
                    "bio" to (p["bio"] ?: ""),
                    "signatureQuote" to (p["signatureQuote"] ?: p["quote"] ?: ""),
                    "avatarPath" to (p["avatarPath"] ?: p["avatar"] ?: ""),
                    "createdAtMs" to asLong(p["createdAtMs"], 0L)
                )
                IzemUserProfile.fromJsonMap(normalized)
            }

            BackupValidationResult.Valid(
                ParsedBackupSummary(
                    schemaVersion = schema,
                    exportedAtMs = exportedAt,
                    tracks = tracks,
                    historyEvents = history,
                    playlistNames = plNames,
                    playlistSongsMap = plSongs,
                    playlistCoversMap = plCovers,
                    studioSettings = studioMap,
                    dspSettings = dspMap,
                    playlistDescriptionsMap = plDescs,
                    playlistTagsMap = plTags,
                    userProfile = parsedUserProfile,
                    sourceApp = "BitChord"
                )
            )
        } catch (e: Exception) {
            BackupValidationResult.Invalid("Copia de BitChord inválida: ${e.message ?: "error de lectura"}")
        }
    }

    private fun parseMonthMidpointEpochMs(monthStr: String): Long {
        val parts = monthStr.split("-")
        val year = parts.getOrNull(0)?.toIntOrNull() ?: return 0L
        val month = parts.getOrNull(1)?.toIntOrNull()?.coerceIn(1, 12) ?: return 0L
        val cal = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")).apply {
            clear()
            set(year, month - 1, 15, 12, 0, 0)
        }
        return cal.timeInMillis
    }

    private fun parseFlexiblePrefsMap(raw: Map<*, *>?): Map<String, Any> {
        if (raw == null) return emptyMap()
        val result = mutableMapOf<String, Any>()
        raw.forEach { (rawKey, v) ->
            val k = rawKey?.toString() ?: return@forEach
            if (isSecretPrefKey(k) || v == null) return@forEach
            if (v is Map<*, *>) {
                val type = v["type"]?.toString()
                val inner = v["value"] ?: return@forEach
                val parsed: Any? = when (type) {
                    "Boolean", "bool" -> asBool(inner, false)
                    "Int", "int" -> asInt(inner, 0)
                    "Long", "long" -> asLong(inner, 0L)
                    "Float", "float", "Double", "double" -> (inner as? Number)?.toFloat() ?: inner.toString().toFloatOrNull()
                    "String", "string" -> inner.toString()
                    else -> null
                }
                if (parsed != null) result[k] = parsed
            } else {
                when (v) {
                    is Boolean -> result[k] = v
                    is Long -> if (v in Int.MIN_VALUE..Int.MAX_VALUE) result[k] = v.toInt() else result[k] = v
                    is Int -> result[k] = v
                    is Double -> result[k] = v.toFloat()
                    is Float -> result[k] = v
                    is String -> result[k] = v
                }
            }
        }
        return result
    }

    @Suppress("UNCHECKED_CAST")
    private fun parsePrefsMap(raw: Map<String, Any?>?): Map<String, Any> {
        if (raw == null) return emptyMap()
        val result = mutableMapOf<String, Any>()
        raw.forEach { (k, v) ->
            val entry = v as? Map<String, Any?> ?: return@forEach
            val type = entry["type"]?.toString()
            val value = entry["value"] ?: return@forEach
            val parsed: Any? = when (type) {
                "Boolean" -> asBool(value, false)
                "Int" -> asInt(value, 0)
                "Long" -> asLong(value, 0L)
                "Float", "Double" -> (value as? Number)?.toFloat() ?: value.toString().toFloatOrNull()
                "String" -> value.toString()
                else -> null
            }
            if (parsed != null) result[k] = parsed
        }
        return result
    }

    fun applyPrefsMap(prefs: SharedPreferences, values: Map<String, Any>) {
        if (values.isEmpty()) return
        val ed = prefs.edit()
        values.forEach { (k, v) ->
            when (v) {
                is Boolean -> ed.putBoolean(k, v)
                is Int -> ed.putInt(k, v)
                is Long -> ed.putLong(k, v)
                is Float -> ed.putFloat(k, v)
                is String -> ed.putString(k, v)
            }
        }
        ed.apply()
    }

    private fun asInt(v: Any?, default: Int): Int = when (v) {
        is Number -> v.toInt()
        is String -> v.toIntOrNull() ?: default
        else -> default
    }

    private fun asLong(v: Any?, default: Long): Long = when (v) {
        is Number -> v.toLong()
        is String -> v.toLongOrNull() ?: default
        else -> default
    }

    private fun asBool(v: Any?, default: Boolean): Boolean = when (v) {
        is Boolean -> v
        is String -> v.toBooleanStrictOrNull() ?: default
        else -> default
    }

    // ---- Pure Kotlin RFC 8259 JSON Serializer & Recursive Descent Parser ----

    private fun encodeJsonValue(value: Any?, indent: Int): String = when (value) {
        null -> "null"
        is Boolean, is Int, is Long, is Float, is Double -> value.toString()
        is String -> buildString {
            append('"')
            value.forEach { ch ->
                when (ch) {
                    '"' -> append("\\\"")
                    '\\' -> append("\\\\")
                    '\b' -> append("\\b")
                    '\u000C' -> append("\\f")
                    '\n' -> append("\\n")
                    '\r' -> append("\\r")
                    '\t' -> append("\\t")
                    else -> if (ch.code < 0x20) append(String.format("\\u%04x", ch.code)) else append(ch)
                }
            }
            append('"')
        }
        is Map<*, *> -> {
            if (value.isEmpty()) "{}" else buildString {
                append("{\n")
                val pad = "  ".repeat(indent + 1)
                val entries = value.entries.toList()
                entries.forEachIndexed { idx, (k, v) ->
                    append(pad)
                    append(encodeJsonValue(k.toString(), indent + 1))
                    append(": ")
                    append(encodeJsonValue(v, indent + 1))
                    if (idx < entries.lastIndex) append(',')
                    append('\n')
                }
                append("  ".repeat(indent))
                append('}')
            }
        }
        is List<*> -> {
            if (value.isEmpty()) "[]" else buildString {
                append("[\n")
                val pad = "  ".repeat(indent + 1)
                value.forEachIndexed { idx, elem ->
                    append(pad)
                    append(encodeJsonValue(elem, indent + 1))
                    if (idx < value.lastIndex) append(',')
                    append('\n')
                }
                append("  ".repeat(indent))
                append(']')
            }
        }
        else -> encodeJsonValue(value.toString(), indent)
    }

    private class PureJsonParser(private val src: String) {
        private var pos = 0

        fun parseValue(): Any? {
            skipWhitespace()
            if (pos >= src.length) throw IllegalArgumentException("Unexpected end of JSON")
            return when (val ch = src[pos]) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> parseString()
                't', 'f' -> parseBoolean()
                'n' -> parseNull()
                '-', in '0'..'9' -> parseNumber()
                else -> throw IllegalArgumentException("Unexpected char '$ch' at $pos")
            }
        }

        private fun skipWhitespace() {
            while (pos < src.length && src[pos].isWhitespace()) pos++
        }

        private fun parseObject(): Map<String, Any?> {
            pos++ // '{'
            skipWhitespace()
            val map = linkedMapOf<String, Any?>()
            if (pos < src.length && src[pos] == '}') {
                pos++
                return map
            }
            while (true) {
                skipWhitespace()
                if (pos >= src.length || src[pos] != '"') throw IllegalArgumentException("Expected key at $pos")
                val key = parseString()
                skipWhitespace()
                if (pos >= src.length || src[pos] != ':') throw IllegalArgumentException("Expected ':' at $pos")
                pos++
                val valObj = parseValue()
                map[key] = valObj
                skipWhitespace()
                when {
                    pos < src.length && src[pos] == ',' -> pos++
                    pos < src.length && src[pos] == '}' -> {
                        pos++
                        return map
                    }
                    else -> throw IllegalArgumentException("Expected ',' or '}' at $pos")
                }
            }
        }

        private fun parseArray(): List<Any?> {
            pos++ // '['
            skipWhitespace()
            val list = mutableListOf<Any?>()
            if (pos < src.length && src[pos] == ']') {
                pos++
                return list
            }
            while (true) {
                list.add(parseValue())
                skipWhitespace()
                when {
                    pos < src.length && src[pos] == ',' -> pos++
                    pos < src.length && src[pos] == ']' -> {
                        pos++
                        return list
                    }
                    else -> throw IllegalArgumentException("Expected ',' or ']' at $pos")
                }
            }
        }

        private fun parseString(): String {
            pos++ // '"'
            val sb = StringBuilder()
            while (pos < src.length) {
                val ch = src[pos++]
                when (ch) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (pos >= src.length) throw IllegalArgumentException("Unterminated escape")
                        when (val esc = src[pos++]) {
                            '"', '\\', '/' -> sb.append(esc)
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (pos + 4 > src.length) throw IllegalArgumentException("Invalid \\u escape")
                                val hex = src.substring(pos, pos + 4).toInt(16)
                                sb.append(hex.toChar())
                                pos += 4
                            }
                            else -> throw IllegalArgumentException("Unknown escape '\\$esc'")
                        }
                    }
                    else -> sb.append(ch)
                }
            }
            throw IllegalArgumentException("Unterminated string")
        }

        private fun parseBoolean(): Boolean {
            return if (src.startsWith("true", pos)) {
                pos += 4
                true
            } else if (src.startsWith("false", pos)) {
                pos += 5
                false
            } else {
                throw IllegalArgumentException("Invalid boolean at $pos")
            }
        }

        private fun parseNull(): Any? {
            if (src.startsWith("null", pos)) {
                pos += 4
                return null
            }
            throw IllegalArgumentException("Invalid literal at $pos")
        }

        private fun parseNumber(): Number {
            val start = pos
            if (src[pos] == '-') pos++
            while (pos < src.length && src[pos].isDigit()) pos++
            var isFloat = false
            if (pos < src.length && src[pos] == '.') {
                isFloat = true
                pos++
                while (pos < src.length && src[pos].isDigit()) pos++
            }
            if (pos < src.length && (src[pos] == 'e' || src[pos] == 'E')) {
                isFloat = true
                pos++
                if (pos < src.length && (src[pos] == '+' || src[pos] == '-')) pos++
                while (pos < src.length && src[pos].isDigit()) pos++
            }
            val token = src.substring(start, pos)
            return if (isFloat) token.toDouble() else token.toLong()
        }
    }
}
