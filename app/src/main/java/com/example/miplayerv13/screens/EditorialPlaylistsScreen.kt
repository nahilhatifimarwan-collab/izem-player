package com.example.miplayerv13.screens

import androidx.compose.ui.res.stringResource
import com.example.miplayerv13.R
import com.example.miplayerv13.utils.izemStr
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.miplayerv13.components.IzemMiniWaveVisualizer
import com.example.miplayerv13.components.appleSpringInteractive
import com.example.miplayerv13.data.AiPlaylistConstraints
import com.example.miplayerv13.data.AiPlaylistDraft
import com.example.miplayerv13.data.IzemPlaylistMood
import com.example.miplayerv13.data.MoodPlaylistGenerator
import com.example.miplayerv13.data.PlaylistEnergyArc
import com.example.miplayerv13.data.PlaylistImporter
import com.example.miplayerv13.database.TrackEntity
import com.example.miplayerv13.ui.liquidglass.ContinuousSquircle
import com.example.miplayerv13.ui.theme.IzemTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * IZEM PLAYLISTS — Tactile Archival Binders & Fold-Out Mixtapes.
 *
 * Distinct visual structure:
 * - Zero 4dp left-border stripes or generic card lists
 * - Header displays crisp "+ Nueva" capsule button beside title
 * - Lead Highlighted Playlist renders as a horizontal Fold-Out Sleeve showing 2x2 mosaic + preview
 *   track list
 * - Grid below presents stacked folder binders (subtle index tab silhouette behind 2x2 square art)
 */
@Composable
fun EditorialPlaylistsScreen(
    playlistNames: List<String>,
    playlistSongsMap: Map<String, String>,
    allTracks: List<TrackEntity>,
    currentTrackTitle: String,
    isPlaying: Boolean,
    activeAccent: Color,
    sfProFont: FontFamily,
    selectedPlaylist: String?,
    onSelectPlaylist: (String?) -> Unit,
    onCreateNewPlaylist: () -> Unit,
    onDeletePlaylist: (String) -> Unit,
    onPlayTrack: (TrackEntity, List<TrackEntity>) -> Unit,
    onPlayPlaylist: (List<TrackEntity>) -> Unit,
    onRemoveFromPlaylist: (String, String) -> Unit,
    onAddToQueue: (TrackEntity) -> Unit,
    playlistCoversMap: Map<String, String> = emptyMap(),
    playlistDescriptionsMap: Map<String, String> = emptyMap(),
    playlistTagsMap: Map<String, String> = emptyMap(),
    userHandle: String = "",
    onSetPlaylistCover: (String, String?) -> Unit = { _, _ -> },
    onUpdatePlaylistDetails: (String, String, String, String, String?) -> String = { old, _, _, _, _ -> old },
    onSaveCuratedPlaylist: (String, String, String, String?, List<TrackEntity>) -> String = { name, _, _, _, _ -> name },
    onAddTracksBatchToPlaylist: (String, List<TrackEntity>) -> Unit = { _, _ -> },
    onMoveTrackInPlaylist: (String, Int, Int) -> Unit = { _, _, _ -> },
    groqApiKey: String = "",
    onSaveGroqApiKey: (String) -> Unit = {},
    onCreatePlaylistWithTracks: (String, List<TrackEntity>) -> Int = { _, _ -> 0 },
    modifier: Modifier = Modifier
) {
    val colors = IzemTheme.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var selectedMood by remember { mutableStateOf(IzemPlaylistMood.RAINY_COZY) }
    var moodPromptText by remember { mutableStateOf("") }
    var showAiDirectorOptions by remember { mutableStateOf(false) }
    var selectedArc by remember { mutableStateOf(PlaylistEnergyArc.STEADY_FLOW) }
    var targetCount by remember { mutableIntStateOf(16) }
    var onlyLosslessAi by remember { mutableStateOf(false) }
    var selectedDecade by remember { mutableStateOf("Todas") }
    var activeCuratedDraft by remember { mutableStateOf<AiPlaylistDraft?>(null) }
    var draftName by remember { mutableStateOf("") }
    var draftDescription by remember { mutableStateOf("") }
    var draftTags by remember { mutableStateOf("") }
    var draftCoverUri by remember { mutableStateOf<String?>(null) }
    var isGeneratingMood by remember { mutableStateOf(false) }
    var playlistStatusMessage by remember { mutableStateOf<String?>(null) }
    var showGroqDialog by remember { mutableStateOf(false) }
    var draftGroqKey by remember(groqApiKey) { mutableStateOf(groqApiKey) }

    val draftCoverPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) draftCoverUri = uri.toString()
    }

    val importPlaylistLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val res = withContext(Dispatchers.IO) {
                    PlaylistImporter.importFromUri(context, uri, allTracks)
                }
                if (res == null || res.matchedTracks.isEmpty()) {
                    playlistStatusMessage = "No se encontraron coincidencias en tu biblioteca para esa playlist."
                } else {
                    val count = onCreatePlaylistWithTracks(res.playlistName, res.matchedTracks)
                    playlistStatusMessage = "Importada '${res.playlistName}' ($count de ${res.totalEntries} pistas)."
                    onSelectPlaylist(res.playlistName)
                }
            }
        }
    }

    if (selectedPlaylist != null) {
        val rawSongs = playlistSongsMap[selectedPlaylist] ?: ""
        val playlistTrackTitles = remember(rawSongs) {
            rawSongs.split("|").filter { it.isNotBlank() }
        }
        val playlistTracks = remember(playlistTrackTitles, allTracks) {
            playlistTrackTitles.mapNotNull { title -> allTracks.find { it.title == title } }
        }
        val arts = remember(playlistTracks) {
            playlistTracks.mapNotNull { it.albumArtPath }.distinct().take(4)
        }
        val customCover = playlistCoversMap[selectedPlaylist]

        EditorialPlaylistDetailView(
            playlistName = selectedPlaylist,
            description = playlistDescriptionsMap[selectedPlaylist].orEmpty(),
            tags = playlistTagsMap[selectedPlaylist].orEmpty(),
            ownerHandle = userHandle,
            customCover = customCover,
            arts = arts,
            tracks = playlistTracks,
            allCatalogTracks = allTracks,
            currentTrackTitle = currentTrackTitle,
            isPlaying = isPlaying,
            activeAccent = activeAccent,
            sfProFont = sfProFont,
            onBack = { onSelectPlaylist(null) },
            onPlayTrack = { track -> onPlayTrack(track, playlistTracks) },
            onPlayAll = { onPlayPlaylist(playlistTracks) },
            onShuffleAll = {
                val shuf = playlistTracks.shuffled()
                if (shuf.isNotEmpty()) onPlayPlaylist(shuf)
            },
            onDeletePlaylist = {
                onDeletePlaylist(selectedPlaylist)
                onSelectPlaylist(null)
            },
            onSetCustomCover = { uriStr -> onSetPlaylistCover(selectedPlaylist, uriStr) },
            onUpdateDetails = { newName, desc, tags, coverUri ->
                val finalKey = onUpdatePlaylistDetails(selectedPlaylist, newName, desc, tags, coverUri)
                if (finalKey != selectedPlaylist) onSelectPlaylist(finalKey)
            },
            onAddTracksBatch = { chosen -> onAddTracksBatchToPlaylist(selectedPlaylist, chosen) },
            onMoveTrack = { fromIdx, toIdx -> onMoveTrackInPlaylist(selectedPlaylist, fromIdx, toIdx) },
            onRemoveTrack = { trackTitle -> onRemoveFromPlaylist(selectedPlaylist, trackTitle) },
            onAddToQueue = onAddToQueue,
            modifier = modifier
        )
        return
    }

    val enrichedPlaylists = remember(playlistNames.toList(), playlistSongsMap.toMap(), allTracks) {
        playlistNames.map { pName ->
            val titles = playlistSongsMap[pName]?.split("|")?.filter { it.isNotBlank() } ?: emptyList()
            val tracks = titles.mapNotNull { t -> allTracks.find { it.title == t } }
            val arts = tracks.mapNotNull { it.albumArtPath }.distinct().take(4)
            Triple(pName, tracks, arts)
        }
    }

    val featured = enrichedPlaylists.firstOrNull()
    val binderRows = remember(enrichedPlaylists) {
        enrichedPlaylists.drop(1).chunked(2)
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 164.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        // Header with inline "+ Nueva" pill
        item(key = "pl_header") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Text(
                        text = stringResource(R.string.nav_playlists),
                        color = colors.textPrimary,
                        fontFamily = sfProFont,
                        fontSize = 30.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.8).sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = stringResource(R.string.playlists_count_sub, playlistNames.size),
                        color = colors.textSecondary,
                        fontFamily = sfProFont,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(colors.surface)
                            .border(0.75.dp, colors.divider, CircleShape)
                            .appleSpringInteractive(enabled = true) {
                                importPlaylistLauncher.launch(
                                    arrayOf("audio/x-mpegurl", "audio/mpegurl", "application/vnd.apple.mpegurl", "audio/x-scpls", "text/plain", "*/*")
                                )
                            }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FileOpen,
                            contentDescription = stringResource(R.string.playlists_import_cd),
                            tint = colors.textPrimary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = stringResource(R.string.common_import),
                            color = colors.textPrimary,
                            fontFamily = sfProFont,
                            fontSize = 13.5.sp,
                            fontWeight = FontWeight.SemiBold
                        )
                    }

                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(colors.oakLight)
                            .border(0.75.dp, colors.oakBorder, CircleShape)
                            .appleSpringInteractive(enabled = true) { onCreateNewPlaylist() }
                            .padding(horizontal = 18.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = stringResource(R.string.playlists_create_cd),
                            tint = Color(0xFF1A1713),
                            modifier = Modifier.size(19.dp)
                        )
                        Text(
                            text = stringResource(R.string.common_new),
                            color = Color(0xFF1A1713),
                            fontFamily = sfProFont,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }

        // Sección: Crear playlist según Mood (Local o con tu API de Groq)
        item(key = "pl_mood_creator") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(ContinuousSquircle(20.dp))
                    .background(colors.surface)
                    .border(0.8.dp, colors.oakBorder, ContinuousSquircle(20.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.playlists_create_by_mood),
                            color = colors.textPrimary,
                            fontFamily = sfProFont,
                            fontSize = 15.5.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = selectedMood.subtitle,
                            color = colors.textSecondary,
                            fontFamily = sfProFont,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(if (groqApiKey.isNotBlank()) colors.accentText.copy(alpha = 0.16f) else colors.surfaceElevated)
                            .border(0.75.dp, if (groqApiKey.isNotBlank()) colors.accentText.copy(alpha = 0.5f) else colors.divider, CircleShape)
                            .clickable {
                                draftGroqKey = groqApiKey
                                showGroqDialog = true
                            }
                            .padding(horizontal = 10.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = stringResource(R.string.playlists_groq_cd),
                            tint = if (groqApiKey.isNotBlank()) colors.accentText else colors.textSecondary,
                            modifier = Modifier.size(14.dp)
                        )
                        Text(
                            text = izemStr(if (groqApiKey.isNotBlank()) R.string.ai_groq_on_badge else R.string.ai_public_free_badge),
                            color = if (groqApiKey.isNotBlank()) colors.accentText else colors.textSecondary,
                            fontFamily = sfProFont,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }

                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(IzemPlaylistMood.entries, key = { it.name }) { mood ->
                        val active = mood == selectedMood
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(if (active) colors.textPrimary else colors.surfaceElevated)
                                .clickable { selectedMood = mood }
                                .padding(horizontal = 12.dp, vertical = 7.dp)
                        ) {
                            Text(
                                text = mood.label,
                                color = if (active) colors.surface else colors.textPrimary,
                                fontFamily = sfProFont,
                                fontSize = 12.sp,
                                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = moodPromptText,
                        onValueChange = { moodPromptText = it },
                        placeholder = { Text(stringResource(R.string.playlists_mood_hint), fontSize = 12.sp) },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )

                    val aiDraftReadyFmt = stringResource(R.string.ai_draft_ready)
                    val aiDraftLocalReadyFmt = stringResource(R.string.ai_draft_local_ready)
                    Box(
                        modifier = Modifier
                            .clip(ContinuousSquircle(14.dp))
                            .background(colors.accentText)
                            .clickable(enabled = !isGeneratingMood && allTracks.isNotEmpty()) {
                                isGeneratingMood = true
                                scope.launch {
                                    try {
                                        val constraints = AiPlaylistConstraints(
                                            targetTrackCount = targetCount,
                                            onlyLossless = onlyLosslessAi,
                                            decadeFilter = selectedDecade,
                                            boostFavorites = true,
                                            energyArc = selectedArc
                                        )
                                        val draft = MoodPlaylistGenerator.generateSmartDraftWithGroqOrLocal(
                                            mood = selectedMood,
                                            customPrompt = moodPromptText,
                                            constraints = constraints,
                                            catalog = allTracks,
                                            groqApiKey = groqApiKey
                                        )
                                        activeCuratedDraft = draft
                                        draftName = draft.suggestedName
                                        draftDescription = draft.suggestedDescription
                                        draftTags = draft.suggestedTags
                                        draftCoverUri = null
                                        playlistStatusMessage = when {
                                            draft.poweredByGroq -> String.format(aiDraftReadyFmt, draft.aiProviderLabel, draft.items.size)
                                            !draft.groqNote.isNullOrBlank() -> draft.groqNote
                                            else -> String.format(aiDraftLocalReadyFmt, draft.items.size)
                                        }
                                    } catch (ce: kotlin.coroutines.cancellation.CancellationException) {
                                        throw ce
                                    } catch (_: Exception) {
                                        playlistStatusMessage = "No se pudo generar el borrador de playlist."
                                    } finally {
                                        isGeneratingMood = false
                                    }
                                }
                            }
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        if (isGeneratingMood) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = colors.onAccent
                            )
                        } else {
                            Text(
                                text = stringResource(R.string.playlists_curate),
                                color = colors.onAccent,
                                fontFamily = sfProFont,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }

                // Toggle Director IA avanzado (arco de energía, tamaño, Hi-Fi, década)
                Row(
                    modifier = Modifier
                        .clip(CircleShape)
                        .clickable { showAiDirectorOptions = !showAiDirectorOptions }
                        .padding(vertical = 2.dp, horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Icon(
                        imageVector = if (showAiDirectorOptions) Icons.Rounded.ExpandLess else Icons.Rounded.Tune,
                        contentDescription = null,
                        tint = colors.accentText,
                        modifier = Modifier.size(14.dp)
                    )
                    Text(
                        text = if (showAiDirectorOptions) stringResource(R.string.playlists_ai_director_hide) else stringResource(R.string.playlists_ai_director_show),
                        color = colors.accentText,
                        fontFamily = sfProFont,
                        fontSize = 11.5.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }

                if (showAiDirectorOptions) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(PlaylistEnergyArc.entries, key = { it.name }) { arc ->
                                val picked = selectedArc == arc
                                Box(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(if (picked) colors.oakLight else colors.surfaceElevated)
                                        .clickable { selectedArc = arc }
                                        .padding(horizontal = 10.dp, vertical = 5.dp)
                                ) {
                                    Text(
                                        text = arc.label,
                                        color = if (picked) Color(0xFF1A1713) else colors.textSecondary,
                                        fontFamily = sfProFont,
                                        fontSize = 11.sp,
                                        fontWeight = if (picked) FontWeight.Bold else FontWeight.Medium
                                    )
                                }
                            }
                        }
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(listOf(12, 16, 24, 30), key = { it }) { sz ->
                                val picked = targetCount == sz
                                Box(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(if (picked) colors.textPrimary else colors.surfaceElevated)
                                        .clickable { targetCount = sz }
                                        .padding(horizontal = 10.dp, vertical = 5.dp)
                                ) {
                                    Text(
                                        text = stringResource(R.string.playlists_songs_count, sz),
                                        color = if (picked) colors.surface else colors.textSecondary,
                                        fontFamily = sfProFont,
                                        fontSize = 11.sp,
                                        fontWeight = if (picked) FontWeight.Bold else FontWeight.Medium
                                    )
                                }
                            }
                            item(key = "ai_lossless_only") {
                                Box(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(if (onlyLosslessAi) colors.accentText.copy(alpha = 0.22f) else colors.surfaceElevated)
                                        .border(0.75.dp, if (onlyLosslessAi) colors.accentText else colors.divider, CircleShape)
                                        .clickable { onlyLosslessAi = !onlyLosslessAi }
                                        .padding(horizontal = 10.dp, vertical = 5.dp)
                                ) {
                                    Text(
                                        text = stringResource(R.string.playlists_lossless_only),
                                        color = if (onlyLosslessAi) colors.accentText else colors.textSecondary,
                                        fontFamily = sfProFont,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                        }
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(listOf("Todas", "1970s", "1980s", "1990s", "2000s", "2010s", "2020s"), key = { it }) { dec ->
                                val picked = selectedDecade == dec
                                Box(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(if (picked) colors.textPrimary else colors.surfaceElevated)
                                        .clickable { selectedDecade = dec }
                                        .padding(horizontal = 10.dp, vertical = 5.dp)
                                ) {
                                    Text(
                                        text = dec,
                                        color = if (picked) colors.surface else colors.textSecondary,
                                        fontFamily = sfProFont,
                                        fontSize = 11.sp,
                                        fontWeight = if (picked) FontWeight.Bold else FontWeight.Medium
                                    )
                                }
                            }
                        }
                    }
                }

                // Mesa de Curación IA Editable (control total antes de guardar)
                activeCuratedDraft?.let { draft ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(ContinuousSquircle(18.dp))
                            .background(colors.background.copy(alpha = 0.65f))
                            .border(1.dp, colors.accentText.copy(alpha = 0.45f), ContinuousSquircle(18.dp))
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.playlists_curation_table, draft.items.size),
                                color = colors.accentText,
                                fontFamily = sfProFont,
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp
                            )
                            Text(
                                text = stringResource(R.string.common_discard),
                                color = colors.textMuted,
                                fontFamily = sfProFont,
                                fontSize = 11.5.sp,
                                modifier = Modifier.clickable { activeCuratedDraft = null }
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(56.dp)
                                    .clip(ContinuousSquircle(12.dp))
                                    .background(colors.surfaceElevated)
                                    .border(0.75.dp, colors.divider, ContinuousSquircle(12.dp))
                                    .clickable { draftCoverPicker.launch("image/*") },
                                contentAlignment = Alignment.Center
                            ) {
                                if (draftCoverUri != null) {
                                    AsyncImage(model = draftCoverUri, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                } else {
                                    Icon(Icons.Rounded.AddPhotoAlternate, "Elegir portada", tint = colors.accentText, modifier = Modifier.size(22.dp))
                                }
                            }
                            OutlinedTextField(
                                value = draftName,
                                onValueChange = { draftName = it },
                                label = { Text(stringResource(R.string.playlists_field_title), fontSize = 11.sp) },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                        }
                        OutlinedTextField(
                            value = draftDescription,
                            onValueChange = { draftDescription = it },
                            label = { Text(stringResource(R.string.playlists_field_desc), fontSize = 11.sp) },
                            maxLines = 2,
                            modifier = Modifier.fillMaxWidth()
                        )
                        OutlinedTextField(
                            value = draftTags,
                            onValueChange = { draftTags = it },
                            label = { Text(stringResource(R.string.playlists_field_tags), fontSize = 11.sp) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        draft.items.take(8).forEachIndexed { idx, item ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f).padding(end = 6.dp)) {
                                    Text(item.track.title, color = colors.textPrimary, fontFamily = sfProFont, fontSize = 12.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("${item.track.artist} · ${item.reasonBadge}", color = colors.textSecondary, fontFamily = sfProFont, fontSize = 10.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                Icon(
                                    Icons.Rounded.Close,
                                    contentDescription = stringResource(R.string.playlists_remove_draft_cd),
                                    tint = colors.textMuted,
                                    modifier = Modifier
                                        .size(22.dp)
                                        .clickable {
                                            activeCuratedDraft = draft.copy(items = draft.items.filterIndexed { i, _ -> i != idx })
                                        }
                                        .padding(3.dp)
                                )
                            }
                        }
                        if (draft.items.size > 8) {
                            Text(stringResource(R.string.playlists_more_draft_tracks, draft.items.size - 8), color = colors.textMuted, fontFamily = sfProFont, fontSize = 11.sp)
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(CircleShape)
                                    .background(colors.oakLight)
                                    .clickable {
                                        val finalKey = onSaveCuratedPlaylist(
                                            draftName,
                                            draftDescription,
                                            draftTags,
                                            draftCoverUri,
                                            draft.items.map { it.track }
                                        )
                                        playlistStatusMessage = "Guardada '$finalKey' (${draft.items.size} pistas)."
                                        activeCuratedDraft = null
                                        onSelectPlaylist(finalKey)
                                    }
                                    .padding(vertical = 10.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(stringResource(R.string.playlists_save_my_playlist), color = Color(0xFF1A1713), fontFamily = sfProFont, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                            }
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(CircleShape)
                                    .background(colors.textPrimary)
                                    .clickable {
                                        val chosen = draft.items.map { it.track }
                                        val finalKey = onSaveCuratedPlaylist(draftName, draftDescription, draftTags, draftCoverUri, chosen)
                                        activeCuratedDraft = null
                                        if (chosen.isNotEmpty()) onPlayPlaylist(chosen)
                                        onSelectPlaylist(finalKey)
                                    }
                                    .padding(vertical = 10.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(stringResource(R.string.playlists_save_and_play), color = colors.surface, fontFamily = sfProFont, fontSize = 12.5.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }

                if (!playlistStatusMessage.isNullOrBlank()) {
                    Text(
                        text = playlistStatusMessage.orEmpty(),
                        color = colors.accentText,
                        fontFamily = sfProFont,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }

        if (enrichedPlaylists.isEmpty()) {
            item(key = "pl_empty") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 48.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                        contentDescription = null,
                        tint = colors.oakGrain,
                        modifier = Modifier.size(48.dp)
                    )
                    Text(
                        text = stringResource(R.string.playlists_empty_list_title),
                        color = colors.textPrimary,
                        fontFamily = sfProFont,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = stringResource(R.string.playlists_empty_list_sub),
                        color = colors.textSecondary,
                        fontFamily = sfProFont,
                        fontSize = 13.sp
                    )
                }
            }
        } else {
            // Featured Fold-Out Mixtape Card
            if (featured != null) {
                val (pName, pTracks, arts) = featured
                val isCurrent = pTracks.any { it.title == currentTrackTitle }
                item(key = "pl_featured_$pName") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(ContinuousSquircle(22.dp))
                            .background(colors.surface)
                            .border(0.75.dp, colors.oakBorder, ContinuousSquircle(22.dp))
                            .appleSpringInteractive(enabled = true) { onSelectPlaylist(pName) }
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        MosaicCoverSquare(
                            customCover = playlistCoversMap[pName],
                            arts = arts,
                            size = 96.dp,
                            corner = 14.dp
                        )

                        Spacer(modifier = Modifier.width(14.dp))

                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = pName,
                                    color = if (isCurrent) colors.accentText else colors.textPrimary,
                                    fontFamily = sfProFont,
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(CircleShape)
                                        .background(colors.textPrimary)
                                        .clickable { if (pTracks.isNotEmpty()) onPlayPlaylist(pTracks) },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = if (isCurrent && isPlaying) Icons.Rounded.GraphicEq else Icons.Rounded.PlayArrow,
                                        contentDescription = stringResource(R.string.playlists_play_cd),
                                        tint = colors.surface,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }

                            Spacer(modifier = Modifier.height(6.dp))

                            if (pTracks.isEmpty()) {
                                Text(
                                    text = stringResource(R.string.playlists_empty_tap_explore),
                                    color = colors.textSecondary,
                                    fontFamily = sfProFont,
                                    fontSize = 12.sp
                                )
                            } else {
                                pTracks.take(3).forEachIndexed { idx, t ->
                                    Text(
                                        text = "${idx + 1}. ${t.title}",
                                        color = colors.textSecondary,
                                        fontFamily = sfProFont,
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (pTracks.size > 3) {
                                    Text(
                                        text = stringResource(R.string.playlists_more_songs, pTracks.size - 3),
                                        color = colors.textMuted,
                                        fontFamily = sfProFont,
                                        fontSize = 11.sp
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 2-Column Binder Silhouette Tiles
            itemsIndexed(binderRows, key = { idx, row -> "pl_row_${idx}_${row.first().first}" }) { _, pair ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    pair.forEach { (pName, pTracks, arts) ->
                        val isCurrent = pTracks.any { it.title == currentTrackTitle }
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .appleSpringInteractive(enabled = true) { onSelectPlaylist(pName) }
                        ) {
                            // Binder folder silhouette with subtle top oak index tab
                            Box(modifier = Modifier.fillMaxWidth()) {
                                Box(
                                    modifier = Modifier
                                        .width(58.dp)
                                        .height(14.dp)
                                        .clip(RoundedCornerShape(topStart = 8.dp, topEnd = 8.dp))
                                        .background(colors.oakMid.copy(alpha = 0.72f))
                                )

                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 8.dp)
                                        .aspectRatio(1f)
                                        .shadow(
                                            elevation = if (colors.isDark) 12.dp else 8.dp,
                                            shape = ContinuousSquircle(14.dp),
                                            spotColor = Color.Black.copy(alpha = 0.35f)
                                        )
                                        .clip(ContinuousSquircle(14.dp))
                                        .background(colors.surface)
                                        .border(
                                            width = if (isCurrent) 1.5.dp else 0.75.dp,
                                            color = if (isCurrent) colors.accentText else colors.oakBorder,
                                            shape = ContinuousSquircle(14.dp)
                                        )
                                        .padding(4.dp)
                                ) {
                                    MosaicCoverGrid(customCover = playlistCoversMap[pName], arts = arts, corner = 10.dp)

                                    // Play circle overlay bottom right
                                    if (pTracks.isNotEmpty()) {
                                        Box(
                                            modifier = Modifier
                                                .align(Alignment.BottomEnd)
                                                .padding(8.dp)
                                                .size(32.dp)
                                                .clip(CircleShape)
                                                .background(colors.textPrimary.copy(alpha = 0.92f))
                                                .clickable { onPlayPlaylist(pTracks) },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.PlayArrow,
                                                contentDescription = stringResource(R.string.action_play),
                                                tint = colors.surface,
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.height(7.dp))

                            Text(
                                text = pName,
                                color = if (isCurrent) colors.accentText else colors.textPrimary,
                                fontFamily = sfProFont,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = stringResource(R.string.common_tracks_short, pTracks.size),
                                color = colors.textSecondary,
                                fontFamily = sfProFont,
                                fontSize = 11.5.sp
                            )
                        }
                    }
                    if (pair.size == 1) Spacer(modifier = Modifier.weight(1f))
                }
            }
        }
    }

    if (showGroqDialog) {
        AlertDialog(
            onDismissRequest = { showGroqDialog = false },
            containerColor = colors.surface,
            shape = ContinuousSquircle(22.dp),
            title = {
                Text(stringResource(R.string.playlists_groq_dialog_title), color = colors.textPrimary, fontFamily = sfProFont, fontWeight = FontWeight.Bold)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(R.string.playlists_groq_dialog_body),
                        color = colors.textSecondary,
                        fontFamily = sfProFont,
                        fontSize = 12.5.sp
                    )
                    OutlinedTextField(
                        value = draftGroqKey,
                        onValueChange = { draftGroqKey = it },
                        label = { Text("gsk_...", fontSize = 12.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    onSaveGroqApiKey(draftGroqKey)
                    showGroqDialog = false
                }) {
                    Text(stringResource(R.string.action_save), color = colors.accentText, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showGroqDialog = false }) {
                    Text(stringResource(R.string.action_cancel), color = colors.textSecondary)
                }
            }
        )
    }
}

@Composable
private fun MosaicCoverSquare(
    customCover: String? = null,
    arts: List<String?>,
    size: Dp,
    corner: Dp
) {
    val colors = IzemTheme.colors
    Box(
        modifier = Modifier
            .size(size)
            .clip(ContinuousSquircle(corner))
            .background(colors.surfaceElevated)
            .border(0.75.dp, colors.oakBorder, ContinuousSquircle(corner))
    ) {
        MosaicCoverGrid(customCover = customCover, arts = arts, corner = corner)
    }
}

@Composable
private fun MosaicCoverGrid(
    customCover: String? = null,
    arts: List<String?>,
    corner: Dp
) {
    val colors = IzemTheme.colors
    if (!customCover.isNullOrBlank()) {
        AsyncImage(
            model = customCover,
            contentDescription = stringResource(R.string.playlists_custom_cover_cd),
            contentScale = ContentScale.Crop,
            modifier = Modifier
                .fillMaxSize()
                .clip(ContinuousSquircle(corner))
        )
        return
    }
    when {
        arts.isEmpty() -> {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(colors.surfaceElevated),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                    contentDescription = null,
                    tint = colors.oakGrain,
                    modifier = Modifier.size(34.dp)
                )
            }
        }
        arts.size < 4 -> {
            AsyncImage(
                model = arts.first(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .clip(ContinuousSquircle(corner))
            )
        }
        else -> {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(ContinuousSquircle(corner)),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    AsyncImage(model = arts[0], contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.weight(1f).fillMaxHeight())
                    AsyncImage(model = arts[1], contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.weight(1f).fillMaxHeight())
                }
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    AsyncImage(model = arts[2], contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.weight(1f).fillMaxHeight())
                    AsyncImage(model = arts[3], contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.weight(1f).fillMaxHeight())
                }
            }
        }
    }
}

@Composable
internal fun EditorialPlaylistDetailView(
    playlistName: String,
    description: String = "",
    tags: String = "",
    ownerHandle: String = "",
    customCover: String? = null,
    arts: List<String?>,
    tracks: List<TrackEntity>,
    allCatalogTracks: List<TrackEntity> = emptyList(),
    currentTrackTitle: String,
    isPlaying: Boolean,
    activeAccent: Color,
    sfProFont: FontFamily,
    onBack: () -> Unit,
    onPlayTrack: (TrackEntity) -> Unit,
    onPlayAll: () -> Unit,
    onShuffleAll: () -> Unit,
    onDeletePlaylist: () -> Unit,
    onSetCustomCover: (String?) -> Unit = {},
    onUpdateDetails: (String, String, String, String?) -> Unit = { _, _, _, _ -> },
    onAddTracksBatch: (List<TrackEntity>) -> Unit = {},
    onMoveTrack: (Int, Int) -> Unit = { _, _ -> },
    onRemoveTrack: (String) -> Unit,
    onAddToQueue: (TrackEntity) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = IzemTheme.colors
    val isProtected = playlistName == "Favoritos Izem"
    var showEditDetailsDialog by remember { mutableStateOf(false) }
    var editName by remember(playlistName) { mutableStateOf(playlistName) }
    var editDesc by remember(description) { mutableStateOf(description) }
    var editTags by remember(tags) { mutableStateOf(tags) }
    var showAddTracksDialog by remember { mutableStateOf(false) }
    var addSearchQuery by remember { mutableStateOf("") }
    val selectedToAdd = remember { mutableStateListOf<String>() }

    val coverPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) onSetCustomCover(uri.toString())
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(bottom = 164.dp)
    ) {
        item(key = "pl_detail_top") {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(colors.surface)
                        .border(0.75.dp, colors.divider, CircleShape)
                        .clickable { onBack() }
                        .padding(horizontal = 12.dp, vertical = 7.dp)
                ) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Volver", tint = colors.textPrimary, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.nav_playlists), color = colors.textPrimary, fontFamily = sfProFont, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                }

                if (!isProtected) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(colors.surface)
                            .border(0.75.dp, colors.divider, CircleShape)
                            .clickable { onDeletePlaylist() },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = stringResource(R.string.playlists_delete_cd),
                            tint = Color(0xFFE11D48),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }

        item(key = "pl_detail_hero") {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                MosaicCoverSquare(customCover = customCover, arts = arts, size = 186.dp, corner = 20.dp)
                Spacer(modifier = Modifier.height(10.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(colors.surface)
                            .border(0.75.dp, colors.divider, CircleShape)
                            .clickable { coverPicker.launch("image/*") }
                            .padding(horizontal = 12.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp)
                    ) {
                        Icon(Icons.Rounded.Image, null, tint = colors.accentText, modifier = Modifier.size(14.dp))
                        Text(
                            text = if (customCover != null) "Cambiar portada" else "Elegir portada",
                            color = colors.textPrimary,
                            fontFamily = sfProFont,
                            fontSize = 11.5.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                    if (customCover != null) {
                        Box(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(colors.surfaceSubtle)
                                .clickable { onSetCustomCover(null) }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Text(stringResource(R.string.playlists_use_collage), color = colors.textSecondary, fontFamily = sfProFont, fontSize = 11.5.sp)
                        }
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = playlistName,
                    color = colors.textPrimary,
                    fontFamily = sfProFont,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = (-0.5).sp
                )
                val totalMins = remember(tracks) { tracks.sumOf { it.durationMs } / 60_000L }
                val metaSubtitle = buildList {
                    add("${tracks.size} canciones")
                    if (totalMins > 0L) add("$totalMins min")
                    if (ownerHandle.isNotBlank()) add("por $ownerHandle")
                }.joinToString(" · ")
                Text(
                    text = metaSubtitle,
                    color = colors.textSecondary,
                    fontFamily = sfProFont,
                    fontSize = 13.sp
                )
                if (description.isNotBlank()) {
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = description,
                        color = colors.textSecondary,
                        fontFamily = sfProFont,
                        fontSize = 13.sp,
                        lineHeight = 18.sp
                    )
                }
                if (tags.isNotBlank()) {
                    Spacer(modifier = Modifier.height(8.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(tags.split(",").map { it.trim() }.filter { it.isNotEmpty() }.take(6)) { tag ->
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(colors.accentText.copy(alpha = 0.14f))
                                    .padding(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                Text(tag, color = colors.accentText, fontFamily = sfProFont, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(colors.surface)
                            .border(0.75.dp, colors.divider, CircleShape)
                            .clickable {
                                editName = playlistName
                                editDesc = description
                                editTags = tags
                                showEditDetailsDialog = true
                            }
                            .padding(horizontal = 16.dp, vertical = 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        Icon(Icons.Rounded.Edit, null, tint = colors.textPrimary, modifier = Modifier.size(17.dp))
                        Text(stringResource(R.string.playlists_edit_details), color = colors.textPrimary, fontFamily = sfProFont, fontSize = 13.5.sp, fontWeight = FontWeight.SemiBold)
                    }
                    if (allCatalogTracks.isNotEmpty()) {
                        Row(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(colors.surface)
                                .border(0.75.dp, colors.divider, CircleShape)
                                .clickable {
                                    selectedToAdd.clear()
                                    addSearchQuery = ""
                                    showAddTracksDialog = true
                                }
                                .padding(horizontal = 16.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(7.dp)
                        ) {
                            Icon(Icons.Rounded.Add, null, tint = colors.accentText, modifier = Modifier.size(18.dp))
                            Text(stringResource(R.string.playlists_add_songs), color = colors.accentText, fontFamily = sfProFont, fontSize = 13.5.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
                Spacer(modifier = Modifier.height(14.dp))

                if (tracks.isNotEmpty()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 50.dp)
                                .clip(ContinuousSquircle(16.dp))
                                .background(colors.textPrimary)
                                .appleSpringInteractive(enabled = true) { onPlayAll() }
                                .padding(vertical = 14.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Rounded.PlayArrow, null, tint = colors.surface, modifier = Modifier.size(21.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(R.string.action_play), color = colors.surface, fontFamily = sfProFont, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        }

                        Row(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 50.dp)
                                .clip(ContinuousSquircle(16.dp))
                                .background(colors.surface)
                                .border(0.75.dp, colors.divider, ContinuousSquircle(16.dp))
                                .appleSpringInteractive(enabled = true) {
                                    onShuffleAll()
                                }
                                .padding(vertical = 14.dp),
                            horizontalArrangement = Arrangement.Center,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Rounded.Shuffle, null, tint = colors.textPrimary, modifier = Modifier.size(20.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(R.string.action_shuffle), color = colors.textPrimary, fontFamily = sfProFont, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        }

        if (tracks.isEmpty()) {
            item(key = "pl_detail_empty") {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 24.dp, vertical = 32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.QueueMusic,
                        contentDescription = null,
                        tint = colors.oakGrain,
                        modifier = Modifier.size(44.dp)
                    )
                    Text(
                        text = stringResource(R.string.playlists_empty_detail_title),
                        color = colors.textPrimary,
                        fontFamily = sfProFont,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = stringResource(R.string.playlists_empty_detail_sub),
                        color = colors.textSecondary,
                        fontFamily = sfProFont,
                        fontSize = 13.sp
                    )
                }
            }
        }

        itemsIndexed(tracks, key = { idx, t -> "pl_detail_trk_${idx}_${t.uri}" }) { idx, track ->
            val isCurrent = track.title == currentTrackTitle
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(if (isCurrent) colors.accent.copy(alpha = 0.12f) else Color.Transparent)
                        .clickable { onPlayTrack(track) }
                        .padding(horizontal = 18.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(44.dp)
                            .clip(ContinuousSquircle(10.dp))
                            .background(colors.surfaceElevated),
                        contentAlignment = Alignment.Center
                    ) {
                        if (track.albumArtPath != null) {
                            AsyncImage(
                                model = track.albumArtPath,
                                contentDescription = track.title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Icon(Icons.Rounded.MusicNote, null, tint = colors.oakGrain, modifier = Modifier.size(20.dp))
                        }
                    }

                    Spacer(modifier = Modifier.width(12.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = track.title,
                            color = if (isCurrent) colors.accentText else colors.textPrimary,
                            fontFamily = sfProFont,
                            fontSize = 15.sp,
                            fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = track.artist.ifBlank { "Artista desconocido" },
                            color = colors.textSecondary,
                            fontFamily = sfProFont,
                            fontSize = 12.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    if (isCurrent && isPlaying) {
                        IzemMiniWaveVisualizer(isPlaying = true, accentColor = colors.accentText)
                        Spacer(modifier = Modifier.width(6.dp))
                    }

                    if (tracks.size > 1) {
                        Icon(
                            imageVector = Icons.Rounded.KeyboardArrowUp,
                            contentDescription = stringResource(R.string.playlists_move_up_cd),
                            tint = if (idx > 0) colors.textSecondary else colors.divider,
                            modifier = Modifier
                                .size(26.dp)
                                .clickable(enabled = idx > 0) { onMoveTrack(idx, idx - 1) }
                                .padding(3.dp)
                        )
                        Icon(
                            imageVector = Icons.Rounded.KeyboardArrowDown,
                            contentDescription = stringResource(R.string.playlists_move_down_cd),
                            tint = if (idx < tracks.lastIndex) colors.textSecondary else colors.divider,
                            modifier = Modifier
                                .size(26.dp)
                                .clickable(enabled = idx < tracks.lastIndex) { onMoveTrack(idx, idx + 1) }
                                .padding(3.dp)
                        )
                    }

                    Icon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = stringResource(R.string.common_add_to_queue),
                        tint = colors.textSecondary,
                        modifier = Modifier
                            .size(30.dp)
                            .clickable { onAddToQueue(track) }
                            .padding(5.dp)
                    )

                    Icon(
                        imageVector = Icons.Rounded.RemoveCircleOutline,
                        contentDescription = stringResource(R.string.playlists_remove_cd),
                        tint = colors.textMuted,
                        modifier = Modifier
                            .size(30.dp)
                            .clickable { onRemoveTrack(track.title) }
                            .padding(5.dp)
                    )
                }
                HorizontalDivider(
                    color = colors.divider,
                    modifier = Modifier.padding(start = 74.dp, end = 18.dp)
                )
            }
        }
    }

    if (showEditDetailsDialog) {
        AlertDialog(
            onDismissRequest = { showEditDetailsDialog = false },
            containerColor = colors.surface,
            shape = ContinuousSquircle(22.dp),
            title = {
                Text(stringResource(R.string.playlists_edit_dialog_title), color = colors.textPrimary, fontFamily = sfProFont, fontWeight = FontWeight.Bold)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!isProtected) {
                        OutlinedTextField(
                            value = editName,
                            onValueChange = { editName = it },
                            label = { Text(stringResource(R.string.playlists_field_name), fontSize = 12.sp) },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    OutlinedTextField(
                        value = editDesc,
                        onValueChange = { editDesc = it.take(240) },
                        label = { Text(stringResource(R.string.playlists_field_desc), fontSize = 12.sp) },
                        maxLines = 3,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = editTags,
                        onValueChange = { editTags = it.take(120) },
                        label = { Text(stringResource(R.string.playlists_field_tags_example), fontSize = 12.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    onUpdateDetails(editName, editDesc, editTags, null)
                    showEditDetailsDialog = false
                }) {
                    Text(stringResource(R.string.action_save), color = colors.accentText, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showEditDetailsDialog = false }) {
                    Text(stringResource(R.string.action_cancel), color = colors.textSecondary)
                }
            }
        )
    }

    if (showAddTracksDialog) {
        val existingTitles = remember(tracks) { tracks.map { it.title }.toHashSet() }
        val filteredCandidates = remember(addSearchQuery, allCatalogTracks, existingTitles) {
            val q = addSearchQuery.trim()
            allCatalogTracks.filter {
                it.title !in existingTitles && (q.isEmpty() || it.title.contains(q, true) || it.artist.contains(q, true))
            }.take(40)
        }
        AlertDialog(
            onDismissRequest = { showAddTracksDialog = false },
            containerColor = colors.surface,
            shape = ContinuousSquircle(22.dp),
            title = { Text(stringResource(R.string.playlists_add_songs), color = colors.textPrimary, fontFamily = sfProFont, fontWeight = FontWeight.Bold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = addSearchQuery,
                        onValueChange = { addSearchQuery = it },
                        placeholder = { Text(stringResource(R.string.playlists_search_hint), fontSize = 12.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    LazyColumn(modifier = Modifier.heightIn(max = 260.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        items(filteredCandidates, key = { it.uri }) { cand ->
                            val checked = selectedToAdd.contains(cand.uri)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(ContinuousSquircle(10.dp))
                                    .background(if (checked) colors.accentText.copy(alpha = 0.16f) else Color.Transparent)
                                    .clickable {
                                        if (checked) selectedToAdd.remove(cand.uri) else selectedToAdd.add(cand.uri)
                                    }
                                    .padding(horizontal = 8.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    if (checked) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                                    null,
                                    tint = if (checked) colors.accentText else colors.textMuted,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(cand.title, color = colors.textPrimary, fontFamily = sfProFont, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(cand.artist, color = colors.textSecondary, fontFamily = sfProFont, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val chosen = allCatalogTracks.filter { it.uri in selectedToAdd }
                    if (chosen.isNotEmpty()) onAddTracksBatch(chosen)
                    showAddTracksDialog = false
                }) {
                    Text(stringResource(R.string.playlists_add_count, selectedToAdd.size), color = colors.accentText, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showAddTracksDialog = false }) {
                    Text(stringResource(R.string.action_cancel), color = colors.textSecondary)
                }
            }
        )
    }
}
