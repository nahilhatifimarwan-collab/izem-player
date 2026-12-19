package com.example.miplayerv13.data

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.example.miplayerv13.database.TrackEntity

data class PlaylistImportEntry(
    val rawTitle: String? = null,
    val rawArtist: String? = null,
    val rawLocation: String = ""
)

data class ParsedPlaylistImport(
    val name: String,
    val entries: List<PlaylistImportEntry>
)

data class PlaylistImportResult(
    val playlistName: String,
    val matchedTracks: List<TrackEntity>,
    val totalEntries: Int
)

/**
 * Importador de playlists locales (.m3u, .m3u8, .pls, .txt) con emparejado contra el catálogo actual.
 */
object PlaylistImporter {

    fun importFromUri(
        context: Context,
        uri: Uri,
        catalog: List<TrackEntity>
    ): PlaylistImportResult? {
        val displayName = resolveDisplayName(context, uri)
            ?.substringBeforeLast('.')
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?: "Playlist importada"

        val content = context.contentResolver.openInputStream(uri)?.use { stream ->
            stream.bufferedReader(Charsets.UTF_8).readText()
        } ?: return null

        val parsed = parsePlaylistText(content, fallbackName = displayName)
        val matched = matchEntriesToCatalog(parsed.entries, catalog)
        return PlaylistImportResult(
            playlistName = parsed.name.ifBlank { displayName },
            matchedTracks = matched,
            totalEntries = parsed.entries.size
        )
    }

    fun parsePlaylistText(rawContent: String, fallbackName: String = "Playlist importada"): ParsedPlaylistImport {
        val lines = rawContent
            .removePrefix("\uFEFF")
            .replace("\r\n", "\n")
            .replace('\r', '\n')
            .split('\n')

        val isPls = lines.any { it.trim().equals("[playlist]", ignoreCase = true) } ||
            lines.any { it.trim().startsWith("File1=", ignoreCase = true) }
        if (isPls) {
            return parsePls(lines, fallbackName)
        }

        var playlistName = fallbackName.trim().ifBlank { "Playlist importada" }
        var pendingArtist: String? = null
        var pendingTitle: String? = null
        val entries = mutableListOf<PlaylistImportEntry>()

        for (rawLine in lines) {
            val line = rawLine.trim()
            if (line.isBlank()) continue

            when {
                line.startsWith("#PLAYLIST:", ignoreCase = true) -> {
                    val customName = line.substringAfter(':').trim()
                    if (customName.isNotBlank()) playlistName = customName
                }
                line.startsWith("#EXTINF:", ignoreCase = true) -> {
                    val info = line.substringAfter(',', "").trim()
                    if (" - " in info) {
                        pendingArtist = info.substringBefore(" - ").trim()
                        pendingTitle = info.substringAfter(" - ").trim()
                    } else if (info.isNotBlank()) {
                        pendingTitle = info
                        pendingArtist = null
                    }
                }
                line.startsWith("#") -> continue
                else -> {
                    if (pendingTitle != null || pendingArtist != null) {
                        entries += PlaylistImportEntry(
                            rawTitle = pendingTitle,
                            rawArtist = pendingArtist,
                            rawLocation = line
                        )
                        pendingTitle = null
                        pendingArtist = null
                    } else if (" - " in line && !line.contains("/") && !line.contains("\\")) {
                        entries += PlaylistImportEntry(
                            rawArtist = line.substringBefore(" - ").trim(),
                            rawTitle = line.substringAfter(" - ").trim(),
                            rawLocation = ""
                        )
                    } else {
                        entries += PlaylistImportEntry(
                            rawTitle = extractTitleFromLocation(line),
                            rawLocation = line
                        )
                    }
                }
            }
        }

        return ParsedPlaylistImport(name = playlistName, entries = entries)
    }

    private fun parsePls(lines: List<String>, fallbackName: String): ParsedPlaylistImport {
        val files = linkedMapOf<Int, String>()
        val titles = linkedMapOf<Int, String>()
        var playlistName = fallbackName.trim().ifBlank { "Playlist importada" }

        for (rawLine in lines) {
            val line = rawLine.trim()
            if (line.isBlank() || line.startsWith("[")) continue
            val eq = line.indexOf('=')
            if (eq <= 0) continue
            val key = line.substring(0, eq).trim()
            val value = line.substring(eq + 1).trim()
            when {
                key.startsWith("File", ignoreCase = true) -> {
                    val idx = key.substring(4).toIntOrNull()
                    if (idx != null && value.isNotBlank()) files[idx] = value
                }
                key.startsWith("Title", ignoreCase = true) -> {
                    val idx = key.substring(5).toIntOrNull()
                    if (idx != null && value.isNotBlank()) titles[idx] = value
                }
                key.equals("PlaylistName", ignoreCase = true) && value.isNotBlank() -> {
                    playlistName = value
                }
            }
        }

        val allIndices = (files.keys + titles.keys).distinct().sorted()
        val entries = allIndices.mapNotNull { idx ->
            val loc = files[idx].orEmpty()
            val rawT = titles[idx]
            if (loc.isBlank() && rawT.isNullOrBlank()) null
            else if (rawT != null && " - " in rawT) {
                PlaylistImportEntry(
                    rawArtist = rawT.substringBefore(" - ").trim(),
                    rawTitle = rawT.substringAfter(" - ").trim(),
                    rawLocation = loc
                )
            } else {
                PlaylistImportEntry(
                    rawTitle = rawT ?: extractTitleFromLocation(loc),
                    rawLocation = loc
                )
            }
        }
        return ParsedPlaylistImport(name = playlistName, entries = entries)
    }

    fun matchEntriesToCatalog(
        entries: List<PlaylistImportEntry>,
        catalog: List<TrackEntity>
    ): List<TrackEntity> {
        if (entries.isEmpty() || catalog.isEmpty()) return emptyList()
        val matched = mutableListOf<TrackEntity>()
        val seenUris = hashSetOf<String>()

        fun addIfUnique(track: TrackEntity) {
            if (seenUris.add(track.uri)) matched += track
        }

        for (entry in entries) {
            val locFileName = extractFileName(entry.rawLocation)
            val normLocName = normalizeKey(locFileName.substringBeforeLast('.'))
            val normEntryTitle = normalizeKey(entry.rawTitle.orEmpty())
            val normEntryArtist = normalizeKey(entry.rawArtist.orEmpty())

            // 1. Exact decoded filename / URI segment match
            val byFile = if (locFileName.isNotBlank()) {
                catalog.firstOrNull { track ->
                    val uriFile = normalizeKey(CatalogDeduplicator.extractDecodedFileName(track.uri).substringBeforeLast('.'))
                    uriFile.isNotBlank() && (uriFile == normLocName || track.uri.endsWith(locFileName, ignoreCase = true))
                }
            } else null
            if (byFile != null) {
                addIfUnique(byFile)
                continue
            }

            // 2. Artist + Title match
            val byArtistTitle = if (normEntryTitle.isNotBlank() && normEntryArtist.isNotBlank()) {
                catalog.firstOrNull { track ->
                    normalizeKey(track.title) == normEntryTitle &&
                        normalizeKey(track.artist).contains(normEntryArtist)
                }
            } else null
            if (byArtistTitle != null) {
                addIfUnique(byArtistTitle)
                continue
            }

            // 3. Exact or fuzzy title match
            val candidateKey = normEntryTitle.ifBlank { normLocName }
            if (candidateKey.isNotBlank()) {
                val byTitle = catalog.firstOrNull { track ->
                    val tKey = normalizeKey(track.title)
                    tKey == candidateKey || (candidateKey.length >= 4 && tKey.contains(candidateKey))
                }
                if (byTitle != null) addIfUnique(byTitle)
            }
        }
        return matched
    }

    private fun extractFileName(location: String): String {
        if (location.isBlank()) return ""
        val decoded = CatalogDeduplicator.extractDecodedFileName(location)
        return decoded.substringAfterLast('/').substringAfterLast('\\').trim()
    }

    private fun extractTitleFromLocation(location: String): String {
        val fileName = extractFileName(location).substringBeforeLast('.').trim()
        return fileName.replace(Regex("^(\\d+[-_\\s.]+)"), "").trim()
    }

    private fun normalizeKey(raw: String): String = raw
        .lowercase()
        .replace(Regex("[\\s\\-_.,'\"()\\[\\]]+"), " ")
        .trim()

    private fun resolveDisplayName(context: Context, uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/')
}
