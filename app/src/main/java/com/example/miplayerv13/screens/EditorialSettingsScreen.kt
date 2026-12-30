package com.example.miplayerv13.screens

import androidx.compose.ui.res.stringResource
import android.content.Context
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.FactCheck
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.miplayerv13.R
import com.example.miplayerv13.audio.AiModelState
import com.example.miplayerv13.audio.DjTransitionStyle
import com.example.miplayerv13.audio.IzemAiModelManager
import com.example.miplayerv13.data.IzemDiagnostics
import com.example.miplayerv13.utils.IzemLanguageMode
import com.example.miplayerv13.utils.izemStr
import com.example.miplayerv13.audio.ReplayGainMode
import com.example.miplayerv13.components.AnimatedCoverStyle
import com.example.miplayerv13.components.IzemAppearanceMode
import com.example.miplayerv13.components.IzemLogoBadge
import com.example.miplayerv13.components.IzemSettingsState
import com.example.miplayerv13.components.IzemThemeMode
import com.example.miplayerv13.components.MetricSpeedAndPitchCard
import com.example.miplayerv13.components.appleSpringInteractive
import com.example.miplayerv13.components.argbToHsv
import com.example.miplayerv13.components.formatHexColor
import com.example.miplayerv13.components.hsvToRgbArgb
import com.example.miplayerv13.components.parseHexColorArgb
import com.example.miplayerv13.data.BackupCategorySelection
import com.example.miplayerv13.data.BackupImportStrategy
import com.example.miplayerv13.data.BackupPreviewStats
import com.example.miplayerv13.data.BackupValidationResult
import com.example.miplayerv13.data.OmittedTrackEntry
import coil.compose.AsyncImage
import com.example.miplayerv13.data.IzemUserProfile
import com.example.miplayerv13.data.ParsedBackupSummary
import com.example.miplayerv13.database.TrackEntity
import com.example.miplayerv13.ui.liquidglass.ContinuousSquircle
import com.example.miplayerv13.ui.liquidglass.IzemPerformanceProfile
import com.example.miplayerv13.ui.liquidglass.LocalIzemGlassCapabilities
import com.example.miplayerv13.ui.theme.IzemTheme
import com.example.miplayerv13.widgets.IzemWidgetHelper
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class SettingsSubScreen(val titleRes: Int) {
    HUB(R.string.settings_sub_hub),
    APPEARANCE(R.string.settings_sub_appearance),
    AUDIO(R.string.settings_sub_audio),
    LIBRARY(R.string.settings_sub_library),
    OMITTED(R.string.settings_sub_omitted),
    PERFORMANCE(R.string.settings_sub_performance),
    WRAPPED_PRIVACY(R.string.settings_sub_wrapped),
    BACKUP(R.string.settings_sub_backup),
    WIDGETS(R.string.settings_sub_widgets)
}

/**
 * IZEM AJUSTES — Clean Modular Category Inspector.
 *
 * Organized into focused sub-screens per §7 & §13:
 * Appearance, Audio & Playback/DSP, Library & Lyrics (+ Omitted files viewer),
 * Adaptive Performance Profiles, Widgets, Wrapped & Privacy, and Local Backup Export/Import.
 */
@Composable
fun EditorialSettingsScreen(
    settings: IzemSettingsState,
    allTracks: List<TrackEntity>,
    omittedTracks: List<OmittedTrackEntry> = emptyList(),
    wrappedEnabled: Boolean = true,
    onSetWrappedEnabled: (enabled: Boolean, deleteStats: Boolean) -> Unit = { _, _ -> },
    onClearOmittedLog: () -> Unit = {},
    currentSpeed: Float,
    currentPitch: Float,
    onSpeedChange: (Float) -> Unit,
    onPitchChange: (Float) -> Unit,
    onResetSpeedPitch: () -> Unit,
    onClearLyricsCache: () -> Unit,
    onCrossfadeChange: (Int) -> Unit,
    djStyle: DjTransitionStyle = DjTransitionStyle.AUTO,
    onDjStyleChange: (DjTransitionStyle) -> Unit = {},
    onLoadDemoTracks: () -> Unit = {},
    onGaplessChange: (Boolean) -> Unit = {},
    replayGainMode: ReplayGainMode = ReplayGainMode.AUTO,
    activeReplayGainDb: Float = 0f,
    onReplayGainModeChange: (ReplayGainMode) -> Unit = {},
    onReplayGainChange: (Boolean) -> Unit,
    onVinylWarmthChange: (Boolean) -> Unit,
    onOpenWrappedStory: () -> Unit,
    onOpenAudioProfiles: () -> Unit = {},
    activeAudioProfileLabel: String = "",
    userProfile: IzemUserProfile = IzemUserProfile(),
    onUpdateUserProfile: (String, String, String, String, String?) -> Unit = { _, _, _, _, _ -> },
    onBuildJsonPreview: suspend () -> String = { "" },
    onOpenFolderPicker: () -> Unit,
    onRescanLibrary: () -> Unit,
    onEnrichMetadataOnline: suspend ((Int, Int) -> Unit) -> Pair<Int, Int> = { 0 to 0 },
    selectedMusicRootPath: String = "",
    suggestedMusicPaths: List<Pair<String, String>> = emptyList(),
    onSelectMusicRootPath: (String) -> Unit = {},
    onBuildBackupPreview: suspend (BackupCategorySelection) -> BackupPreviewStats = { BackupPreviewStats() },
    onExportBackup: suspend (Uri, BackupCategorySelection) -> Boolean = { _, _ -> false },
    onExportBitChordBackup: suspend (Uri, BackupCategorySelection) -> Boolean = { _, _ -> false },
    onValidateBackup: suspend (Uri) -> BackupValidationResult = { BackupValidationResult.Invalid("No disponible") },
    onApplyBackupImport: suspend (ParsedBackupSummary, BackupImportStrategy) -> Boolean = { _, _ -> false },
    activeAccent: Color,
    sfProFont: FontFamily,
    allowBackHandler: Boolean = true,
    modifier: Modifier = Modifier
) {
    val colors = IzemTheme.colors
    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    val capabilities = LocalIzemGlassCapabilities.current

    var subScreen by remember { mutableStateOf(SettingsSubScreen.HUB) }
    var showProfileEditDialog by remember { mutableStateOf(false) }
    var draftProfName by remember(userProfile.displayName) { mutableStateOf(userProfile.displayName) }
    var draftProfHandle by remember(userProfile.handle) { mutableStateOf(userProfile.handle) }
    var draftProfBio by remember(userProfile.bio) { mutableStateOf(userProfile.bio) }
    var draftProfQuote by remember(userProfile.signatureQuote) { mutableStateOf(userProfile.signatureQuote) }
    var showJsonInspectorDialog by remember { mutableStateOf(false) }
    var liveJsonPreviewText by remember { mutableStateOf("") }
    var cacheClearedFeedback by remember { mutableStateOf(false) }
    var isEnrichingMetadata by remember { mutableStateOf(false) }
    var enrichMetadataStatus by remember { mutableStateOf<String?>(null) }
    var widgetSyncMessage by remember { mutableStateOf<String?>(null) }

    val avatarPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri: Uri? ->
        if (uri != null) {
            onUpdateUserProfile(
                draftProfName,
                draftProfHandle,
                draftProfBio,
                draftProfQuote,
                uri.toString()
            )
        }
    }

    // Wrapped confirmation modal when disabling or clearing
    var showDisableWrappedDialog by remember { mutableStateOf(false) }
    var showMusicPathDialog by remember { mutableStateOf(false) }
    var draftMusicPath by remember(selectedMusicRootPath) { mutableStateOf(selectedMusicRootPath) }

    // Backup state
    var backupSelection by remember { mutableStateOf(BackupCategorySelection()) }
    var backupPreview by remember { mutableStateOf(BackupPreviewStats()) }
    var backupStatusMsg by remember { mutableStateOf<String?>(null) }
    var pendingImportSummary by remember { mutableStateOf<ParsedBackupSummary?>(null) }
    var selectedImportStrategy by remember { mutableStateOf(BackupImportStrategy.MERGE_SAFE) }
    val backupWriteErrMsg = stringResource(R.string.settings_backup_write_error)
    val backupImportRejFmt = stringResource(R.string.settings_backup_import_rejected)
    val backupRestoreOkMsg = stringResource(R.string.settings_backup_restore_ok)
    val backupRestoreErrMsg = stringResource(R.string.settings_backup_restore_err)

    LaunchedEffect(subScreen, backupSelection, allTracks.size) {
        if (subScreen == SettingsSubScreen.BACKUP) {
            backupPreview = onBuildBackupPreview(backupSelection)
        }
    }

    val exportBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val ok = onExportBackup(uri, backupSelection)
                backupStatusMsg = if (ok) {
                    "Copia de seguridad guardada correctamente (solo metadatos y ajustes)."
                } else {
                    backupWriteErrMsg
                }
            }
        }
    }

    val exportBitChordLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                val ok = onExportBitChordBackup(uri, backupSelection)
                backupStatusMsg = if (ok) {
                    "Copia compatible con BitChord guardada correctamente."
                } else {
                    "No se pudo escribir el archivo compatible con BitChord."
                }
            }
        }
    }

    val importBackupLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            scope.launch {
                when (val result = onValidateBackup(uri)) {
                    is BackupValidationResult.Invalid -> {
                        backupStatusMsg = String.format(backupImportRejFmt, result.errorMessage)
                    }
                    is BackupValidationResult.Valid -> {
                        pendingImportSummary = result.summary
                        backupStatusMsg = null
                    }
                }
            }
        }
    }

    BackHandler(enabled = allowBackHandler && subScreen != SettingsSubScreen.HUB) {
        subScreen = if (subScreen == SettingsSubScreen.OMITTED) {
            SettingsSubScreen.LIBRARY
        } else {
            SettingsSubScreen.HUB
        }
    }

    val losslessCount = remember(allTracks) {
        allTracks.count {
            it.format.contains("flac", ignoreCase = true) ||
                it.format.contains("wav", ignoreCase = true) ||
                it.format.contains("alac", ignoreCase = true)
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 8.dp, bottom = 164.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        item(key = "settings_header") {
            if (subScreen == SettingsSubScreen.HUB) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Bottom
                ) {
                    Text(
                        text = izemStr(R.string.settings_title),
                        color = colors.textPrimary,
                        fontFamily = sfProFont,
                        fontSize = 34.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = (-0.8).sp
                    )
                    Text(
                        text = izemStr(R.string.settings_tracks_count, allTracks.size),
                        color = colors.textSecondary,
                        fontFamily = sfProFont,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            } else {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 6.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier
                            .clip(CircleShape)
                            .background(colors.surface)
                            .border(0.75.dp, colors.divider, CircleShape)
                            .clickable {
                                subScreen = if (subScreen == SettingsSubScreen.OMITTED) {
                                    SettingsSubScreen.LIBRARY
                                } else {
                                    SettingsSubScreen.HUB
                                }
                            }
                            .padding(horizontal = 12.dp, vertical = 7.dp)
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.nav_back), tint = colors.textPrimary, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = if (subScreen == SettingsSubScreen.OMITTED) stringResource(R.string.action_back_to_library) else stringResource(R.string.action_back_to_settings),
                            color = colors.textPrimary,
                            fontFamily = sfProFont,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }

                    Text(
                        text = izemStr(subScreen.titleRes),
                        color = colors.textPrimary,
                        fontFamily = sfProFont,
                        fontSize = 19.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }

        when (subScreen) {
            SettingsSubScreen.HUB -> {
                // Mode switch: Esencial | Avanzado (persisted in IzemSettingsState)
                item(key = "experience_mode_toggle") {
                    SettingsGroupBox {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(6.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            listOf(
                                false to izemStr(R.string.settings_mode_essential),
                                true to izemStr(R.string.settings_mode_advanced)
                            ).forEach { (adv, label) ->
                                val selected = settings.isAdvancedMode == adv
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(ContinuousSquircle(12.dp))
                                        .background(if (selected) colors.textPrimary else Color.Transparent)
                                        .clickable { settings.updateAdvancedMode(adv) }
                                        .padding(vertical = 9.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = label,
                                        color = if (selected) colors.surface else colors.textSecondary,
                                        fontFamily = sfProFont,
                                        fontSize = 13.sp,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                    )
                                }
                            }
                        }
                    }
                }

                // 0. Mi Cuenta Local Izem (100% tuya, control total de perfil y JSON)
                item(key = "simple_user_profile") {
                    SettingsGroupBox {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(54.dp)
                                        .clip(CircleShape)
                                        .background(colors.oakLight.copy(alpha = 0.25f))
                                        .border(1.dp, colors.oakBorder, CircleShape)
                                        .clickable { avatarPickerLauncher.launch("image/*") },
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (userProfile.avatarPath.isNotBlank()) {
                                        AsyncImage(
                                            model = userProfile.avatarPath,
                                            contentDescription = stringResource(R.string.settings_avatar_cd),
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    } else {
                                        Icon(Icons.Rounded.Person, null, tint = colors.accentText, modifier = Modifier.size(26.dp))
                                    }
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = userProfile.displayName,
                                        color = colors.textPrimary,
                                        fontFamily = sfProFont,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 16.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = userProfile.handle,
                                        color = colors.accentText,
                                        fontFamily = FontFamily.Monospace,
                                        fontSize = 11.5.sp,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    Text(
                                        text = userProfile.bio,
                                        color = colors.textSecondary,
                                        fontFamily = sfProFont,
                                        fontSize = 11.5.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(CircleShape)
                                        .background(colors.surfaceElevated)
                                        .border(0.75.dp, colors.divider, CircleShape)
                                        .clickable {
                                            draftProfName = userProfile.displayName
                                            draftProfHandle = userProfile.handle
                                            draftProfBio = userProfile.bio
                                            draftProfQuote = userProfile.signatureQuote
                                            showProfileEditDialog = true
                                        }
                                        .padding(vertical = 8.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(izemStr(R.string.profile_edit), color = colors.textPrimary, fontFamily = sfProFont, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                }
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(CircleShape)
                                        .background(colors.oakLight)
                                        .clickable { subScreen = SettingsSubScreen.BACKUP }
                                        .padding(vertical = 8.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(izemStr(R.string.profile_my_json_data), color = Color(0xFF1A1713), fontFamily = sfProFont, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }

                // 1. Apariencia + Idioma (15 idiomas en vivo + Sistema)
                item(key = "simple_language") {
                    SettingsSectionTitle(izemStr(R.string.settings_section_language), sfProFont)
                    SettingsGroupBox {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(IzemLanguageMode.entries, key = { it.name }) { langMode ->
                                val selected = settings.languageMode == langMode
                                val label = if (langMode == IzemLanguageMode.SYSTEM) {
                                    izemStr(R.string.settings_language_system)
                                } else {
                                    langMode.nativeLabel
                                }
                                Box(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(if (selected) colors.textPrimary else colors.surfaceElevated)
                                        .border(
                                            0.75.dp,
                                            if (selected) colors.textPrimary else colors.divider,
                                            CircleShape
                                        )
                                        .clickable { settings.updateLanguageMode(langMode) }
                                        .padding(horizontal = 14.dp, vertical = 8.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = label,
                                        color = if (selected) colors.surface else colors.textPrimary,
                                        fontFamily = sfProFont,
                                        fontSize = 12.5.sp,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                }

                // 1. Apariencia (simple y visual)
                item(key = "simple_appearance") {
                    SettingsSectionTitle(izemStr(R.string.settings_section_appearance), sfProFont)
                    SettingsGroupBox {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                IzemAppearanceMode.entries.forEach { mode ->
                                    val selected = settings.appearanceMode == mode
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(ContinuousSquircle(12.dp))
                                            .background(if (selected) colors.textPrimary else colors.surfaceElevated)
                                            .clickable { settings.updateAppearanceMode(mode) }
                                            .padding(vertical = 10.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = when (mode) {
                                                IzemAppearanceMode.SYSTEM -> izemStr(R.string.settings_theme_system)
                                                IzemAppearanceMode.LIGHT_IVORY -> izemStr(R.string.settings_theme_light)
                                                IzemAppearanceMode.DARK_OBSIDIAN -> izemStr(R.string.settings_theme_dark)
                                            },
                                            color = if (selected) colors.surface else colors.textPrimary,
                                            fontFamily = sfProFont,
                                            fontSize = 12.5.sp,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                        )
                                    }
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                com.example.miplayerv13.components.IzemAlbumLayoutMode.entries.forEach { layoutMode ->
                                    val selected = settings.albumLayoutMode == layoutMode
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(ContinuousSquircle(12.dp))
                                            .background(if (selected) colors.accentText else colors.surfaceElevated)
                                            .clickable { settings.updateAlbumLayoutMode(layoutMode) }
                                            .padding(vertical = 8.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = layoutMode.label,
                                            color = if (selected) colors.surface else colors.textPrimary,
                                            fontFamily = sfProFont,
                                            fontSize = 12.sp,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                        )
                                    }
                                }
                            }
                        }
                        SettingsInsetDivider()
                        SettingsSwitchRow(
                            icon = Icons.Rounded.Palette,
                            iconBg = Color(0xFFD9872E),
                            title = izemStr(R.string.settings_dynamic_color),
                            subtitle = izemStr(R.string.settings_dynamic_color_sub),
                            checked = settings.themeMode == IzemThemeMode.NUVIO_DYNAMIC,
                            onCheckedChange = { useDynamic ->
                                settings.updateThemeMode(
                                    if (useDynamic) IzemThemeMode.NUVIO_DYNAMIC else IzemThemeMode.CUSTOM_HEX
                                )
                            },
                            sfProFont = sfProFont
                        )
                        if (settings.themeMode != IzemThemeMode.NUVIO_DYNAMIC) {
                            SettingsInsetDivider()
                            Column(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 15.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = izemStr(R.string.settings_custom_color_hint),
                                    color = colors.textSecondary,
                                    fontFamily = sfProFont,
                                    fontSize = 11.5.sp
                                )
                                LazyRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    items(IzemThemeMode.entries.filter { it != IzemThemeMode.NUVIO_DYNAMIC }, key = { it.name }) { mode ->
                                        val selected = settings.themeMode == mode
                                        val swatchColor = if (mode == IzemThemeMode.CUSTOM_HEX) {
                                            Color(parseHexColorArgb(settings.customAccentHex) ?: 0xFF38BDF8L)
                                        } else mode.baseColor
                                        Row(
                                            modifier = Modifier
                                                .clip(CircleShape)
                                                .background(if (selected) colors.textPrimary else colors.surfaceElevated)
                                                .clickable { settings.updateThemeMode(mode) }
                                                .padding(horizontal = 11.dp, vertical = 7.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                                        ) {
                                            Box(
                                                modifier = Modifier
                                                    .size(11.dp)
                                                    .clip(CircleShape)
                                                    .background(swatchColor)
                                                    .border(0.75.dp, colors.divider, CircleShape)
                                            )
                                            Text(
                                                text = if (mode == IzemThemeMode.CUSTOM_HEX) settings.customAccentHex else mode.title,
                                                color = if (selected) colors.surface else colors.textPrimary,
                                                fontFamily = if (mode == IzemThemeMode.CUSTOM_HEX) FontFamily.Monospace else sfProFont,
                                                fontSize = 11.5.sp,
                                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                            )
                                        }
                                    }
                                }
                                IzemCustomHexColorPickerCard(
                                    currentHex = settings.customAccentHex,
                                    onHexSelected = { newHex ->
                                        settings.updateCustomAccentHex(newHex)
                                        settings.updateThemeMode(IzemThemeMode.CUSTOM_HEX)
                                    },
                                    sfProFont = sfProFont
                                )
                            }
                        }
                        SettingsInsetDivider()
                        SettingsSliderRow(
                            title = izemStr(R.string.settings_nuvio_intensity),
                            valueText = "${(settings.nuvioTintIntensity * 100).toInt()}%",
                            value = settings.nuvioTintIntensity,
                            range = 0f..1.6f,
                            onValueChange = { settings.updateNuvioTintIntensity(it) },
                            sfProFont = sfProFont
                        )
                        SettingsInsetDivider()
                        SettingsSwitchRow(
                            icon = Icons.Rounded.Lightbulb,
                            iconBg = Color(0xFFE8A252),
                            iconTint = Color(0xFF1A120B),
                            title = izemStr(R.string.settings_warm_lamp),
                            subtitle = izemStr(R.string.settings_warm_lamp_sub),
                            checked = settings.warmLampMode,
                            onCheckedChange = { settings.updateWarmLampMode(it) },
                            sfProFont = sfProFont
                        )
                        SettingsInsetDivider()
                        SettingsSwitchRow(
                            icon = Icons.Rounded.Lock,
                            iconBg = Color(0xFF475569),
                            title = stringResource(R.string.settings_lock_overlay_title),
                            subtitle = stringResource(R.string.settings_lock_overlay_sub),
                            checked = settings.lockScreenOverlayEnabled,
                            onCheckedChange = { wantEnable ->
                                if (wantEnable) {
                                    val canDraw = runCatching {
                                        android.provider.Settings.canDrawOverlays(context)
                                    }.getOrDefault(false)
                                    if (!canDraw) {
                                        runCatching {
                                            val permIntent = android.content.Intent(
                                                android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                                Uri.parse("package:${context.packageName}")
                                            ).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                                            context.startActivity(permIntent)
                                        }
                                    } else {
                                        settings.updateLockScreenOverlayEnabled(true)
                                        com.example.miplayerv13.service.IzemLockScreenOverlayService.sync(context, true)
                                    }
                                } else {
                                    settings.updateLockScreenOverlayEnabled(false)
                                    com.example.miplayerv13.service.IzemLockScreenOverlayService.sync(context, false)
                                }
                            },
                            sfProFont = sfProFont
                        )
                    }
                }

                // Diagnostics & Safe Maintenance (1-tap local log copy + safe cache rebuild)
                item(key = "hub_diagnostics") {
                    DiagnosticsAndMaintenanceSection(
                        onRescan = onRescanLibrary,
                        sfProFont = sfProFont
                    )
                }

                // 2. Audio y DJ (conciso)
                item(key = "simple_audio") {
                    SettingsSectionTitle(izemStr(R.string.settings_section_audio_dj), sfProFont)
                    SettingsGroupBox {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    text = izemStr(R.string.settings_automix_crossfade),
                                    color = colors.textPrimary,
                                    fontFamily = sfProFont,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = if (settings.crossfadeSeconds > 0) "${settings.crossfadeSeconds}s" else "Off",
                                    color = colors.accentText,
                                    fontFamily = sfProFont,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                listOf(0 to "Off", 4 to "4s", 8 to "8s").forEach { (sec, label) ->
                                    val selected = settings.crossfadeSeconds == sec
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(ContinuousSquircle(11.dp))
                                            .background(if (selected) colors.textPrimary else colors.surfaceElevated)
                                            .clickable {
                                                settings.updateCrossfade(sec)
                                                onCrossfadeChange(sec)
                                            }
                                            .padding(vertical = 8.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = label,
                                            color = if (selected) colors.surface else colors.textPrimary,
                                            fontFamily = sfProFont,
                                            fontSize = 12.sp,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                        )
                                    }
                                }
                            }
                        }
                        SettingsInsetDivider()
                        AiBeatModelSettingsRow(sfProFont = sfProFont)
                        SettingsInsetDivider()
                        SettingsSwitchRow(
                            icon = Icons.Rounded.AllInclusive,
                            iconBg = Color(0xFF0E7490),
                            title = izemStr(R.string.settings_gapless),
                            subtitle = izemStr(R.string.settings_gapless_sub),
                            checked = settings.gaplessEnabled,
                            onCheckedChange = {
                                settings.updateGapless(it)
                                onGaplessChange(it)
                            },
                            sfProFont = sfProFont
                        )
                        SettingsInsetDivider()
                        val formattedRgDb = remember(activeReplayGainDb) {
                            String.format(java.util.Locale.US, "%+.1f dB", activeReplayGainDb)
                        }
                        SettingsSwitchRow(
                            icon = Icons.AutoMirrored.Rounded.VolumeUp,
                            iconBg = Color(0xFF2F855A),
                            title = stringResource(R.string.settings_normalize_rg_title),
                            subtitle = if (replayGainMode != ReplayGainMode.OFF) {
                                "${replayGainMode.label} · Ajuste activo: $formattedRgDb"
                            } else {
                                "Equilibra niveles entre discos antiguos y modernos"
                            },
                            checked = settings.replayGainNormalized && replayGainMode != ReplayGainMode.OFF,
                            onCheckedChange = { enabled ->
                                settings.updateReplayGain(enabled)
                                onReplayGainChange(enabled)
                            },
                            sfProFont = sfProFont
                        )
                        if (settings.replayGainNormalized && replayGainMode != ReplayGainMode.OFF) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 14.dp, end = 14.dp, bottom = 12.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                listOf(
                                    ReplayGainMode.AUTO,
                                    ReplayGainMode.TRACK,
                                    ReplayGainMode.ALBUM
                                ).forEach { mode ->
                                    val selected = replayGainMode == mode
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(ContinuousSquircle(11.dp))
                                            .background(if (selected) colors.textPrimary else colors.surfaceElevated)
                                            .clickable {
                                                settings.updateReplayGainMode(mode)
                                                onReplayGainModeChange(mode)
                                            }
                                            .padding(vertical = 7.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = mode.label,
                                            color = if (selected) colors.surface else colors.textPrimary,
                                            fontFamily = sfProFont,
                                            fontSize = 11.5.sp,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                        )
                                    }
                                }
                            }
                        }
                        SettingsInsetDivider()
                        SettingsActionRow(
                            icon = Icons.Rounded.Headphones,
                            iconBg = colors.oakLight,
                            iconTint = Color(0xFF1A1713),
                            title = izemStr(R.string.settings_audio_profiles),
                            subtitle = if (activeAudioProfileLabel.isNotBlank()) stringResource(R.string.settings_audio_profile_active, activeAudioProfileLabel) else stringResource(R.string.settings_audio_profiles_sub),
                            onClick = onOpenAudioProfiles,
                            sfProFont = sfProFont
                        )
                    }
                }

                // 3. Biblioteca y Letras (limpio)
                item(key = "simple_library") {
                    SettingsSectionTitle(izemStr(R.string.settings_section_library_lyrics), sfProFont)
                    SettingsGroupBox {
                        SettingsActionRow(
                            icon = Icons.Rounded.FolderOpen,
                            iconBg = colors.oakLight,
                            iconTint = Color(0xFF1A1713),
                            title = izemStr(R.string.settings_music_folder),
                            subtitle = selectedMusicRootPath.ifBlank { izemStr(R.string.settings_music_folder_auto) },
                            onClick = {
                                draftMusicPath = selectedMusicRootPath
                                showMusicPathDialog = true
                            },
                            sfProFont = sfProFont
                        )
                        SettingsInsetDivider()
                        SettingsActionRow(
                            icon = Icons.Rounded.Refresh,
                            iconBg = Color(0xFF2B6CB0),
                            title = izemStr(R.string.settings_rescan_library),
                            subtitle = izemStr(R.string.settings_rescan_library_sub),
                            onClick = onRescanLibrary,
                            sfProFont = sfProFont
                        )
                        SettingsInsetDivider()
                        SettingsSwitchRow(
                            icon = Icons.Rounded.Lyrics,
                            iconBg = Color(0xFFB83280),
                            title = izemStr(R.string.settings_online_lyrics),
                            subtitle = izemStr(R.string.settings_online_lyrics_sub),
                            checked = settings.musixmatchSyncEnabled,
                            onCheckedChange = { settings.updateMusixmatch(it) },
                            sfProFont = sfProFont
                        )
                    }
                }

                // 4. Wrapped
                item(key = "simple_wrapped") {
                    SettingsSectionTitle(izemStr(R.string.settings_section_wrapped), sfProFont)
                    SettingsGroupBox {
                        SettingsSwitchRow(
                            icon = Icons.Rounded.AutoAwesome,
                            iconBg = Color(0xFFD9872E),
                            title = izemStr(R.string.settings_wrapped_record),
                            subtitle = izemStr(R.string.settings_wrapped_record_sub),
                            checked = wrappedEnabled,
                            onCheckedChange = { wantEnable ->
                                if (wantEnable) {
                                    settings.updateWrappedEnabled(true)
                                    onSetWrappedEnabled(true, false)
                                } else {
                                    showDisableWrappedDialog = true
                                }
                            },
                            sfProFont = sfProFont
                        )
                        SettingsInsetDivider()
                        SettingsActionRow(
                            icon = Icons.Rounded.Insights,
                            iconBg = Color(0xFFEBDAC0),
                            iconTint = Color(0xFF1A1510),
                            title = izemStr(R.string.settings_wrapped_open),
                            subtitle = izemStr(R.string.settings_wrapped_open_sub),
                            onClick = onOpenWrappedStory,
                            sfProFont = sfProFont
                        )
                    }
                }

                // 5. Opciones avanzadas (visibles en modo Avanzado)
                if (settings.isAdvancedMode) {
                    item(key = "simple_advanced_toggle") {
                        SettingsSectionTitle(izemStr(R.string.settings_section_advanced), sfProFont)
                        SettingsGroupBox {
                            SettingsCategoryRow(
                                icon = Icons.Rounded.Palette,
                                iconTint = Color(0xFF8C5A2B),
                                iconBg = Color(0xFFEBDAC0),
                                title = stringResource(R.string.settings_adv_glass_title),
                                valueSummary = if (settings.themeMode == IzemThemeMode.CUSTOM_HEX) {
                                    settings.customAccentHex
                                } else {
                                    settings.themeMode.title.substringBefore(" ")
                                },
                                sfProFont = sfProFont,
                                onClick = { subScreen = SettingsSubScreen.APPEARANCE }
                            )
                            SettingsInsetDivider()
                            SettingsCategoryRow(
                                icon = Icons.Rounded.GraphicEq,
                                iconTint = Color(0xFFF7F4EE),
                                iconBg = Color(0xFFC27227),
                                title = stringResource(R.string.settings_adv_dsp_title),
                                valueSummary = "${djStyle.label} · ${String.format("%.2fx", currentSpeed)}",
                                sfProFont = sfProFont,
                                onClick = { subScreen = SettingsSubScreen.AUDIO }
                            )
                            SettingsInsetDivider()
                            SettingsCategoryRow(
                                icon = Icons.Rounded.LibraryMusic,
                                iconTint = Color(0xFFF7F4EE),
                                iconBg = Color(0xFF2B6CB0),
                                title = stringResource(R.string.settings_adv_library_omitted),
                                valueSummary = "${omittedTracks.size} omitidos",
                                sfProFont = sfProFont,
                                onClick = { subScreen = SettingsSubScreen.LIBRARY }
                            )
                            SettingsInsetDivider()
                            SettingsCategoryRow(
                                icon = Icons.Rounded.Speed,
                                iconTint = Color(0xFFF7F4EE),
                                iconBg = Color(0xFF2F855A),
                                title = stringResource(R.string.settings_adv_perf_title),
                                valueSummary = capabilities.effectiveProfile.label,
                                sfProFont = sfProFont,
                                onClick = { subScreen = SettingsSubScreen.PERFORMANCE }
                            )
                            SettingsInsetDivider()
                            SettingsCategoryRow(
                                icon = Icons.Rounded.SaveAlt,
                                iconTint = Color(0xFF1A1510),
                                iconBg = Color(0xFFDFBE91),
                                title = stringResource(R.string.settings_adv_backup_title),
                                valueSummary = "Exportar o restaurar JSON",
                                sfProFont = sfProFont,
                                onClick = { subScreen = SettingsSubScreen.BACKUP }
                            )
                            SettingsInsetDivider()
                            SettingsCategoryRow(
                                icon = Icons.Rounded.Widgets,
                                iconTint = Color(0xFFF7F4EE),
                                iconBg = Color(0xFF805AD5),
                                title = stringResource(R.string.settings_adv_widgets_title),
                                valueSummary = "Escritorio",
                                sfProFont = sfProFont,
                                onClick = { subScreen = SettingsSubScreen.WIDGETS }
                            )
                        }
                    }
                }
            }

            SettingsSubScreen.APPEARANCE -> {
                item(key = "app_mode") {
                    SettingsSectionTitle(stringResource(R.string.settings_main_theme_section), sfProFont)
                    SettingsGroupBox {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(
                                text = stringResource(R.string.settings_theme_hint),
                                color = colors.textSecondary,
                                fontFamily = sfProFont,
                                fontSize = 12.5.sp
                            )
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                IzemAppearanceMode.entries.forEach { mode ->
                                    val selected = settings.appearanceMode == mode
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(ContinuousSquircle(12.dp))
                                            .background(if (selected) colors.textPrimary else colors.surfaceElevated)
                                            .clickable { settings.updateAppearanceMode(mode) }
                                            .padding(vertical = 11.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = mode.label,
                                            color = if (selected) colors.surface else colors.textPrimary,
                                            fontFamily = sfProFont,
                                            fontSize = 12.sp,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                item(key = "app_accent") {
                    SettingsSectionTitle(stringResource(R.string.settings_accent_section), sfProFont)
                    SettingsGroupBox {
                        LazyRow(
                            contentPadding = PaddingValues(14.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(IzemThemeMode.entries, key = { it.name }) { mode ->
                                val selected = settings.themeMode == mode
                                val swatchColor = if (mode == IzemThemeMode.CUSTOM_HEX) {
                                    Color(parseHexColorArgb(settings.customAccentHex) ?: 0xFF38BDF8L)
                                } else mode.baseColor
                                Row(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(if (selected) colors.textPrimary else colors.surfaceElevated)
                                        .clickable { settings.updateThemeMode(mode) }
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(10.dp)
                                            .clip(CircleShape)
                                            .background(swatchColor)
                                            .border(0.75.dp, colors.divider, CircleShape)
                                    )
                                    Text(
                                        text = if (mode == IzemThemeMode.CUSTOM_HEX) "Libre (${settings.customAccentHex})" else mode.title,
                                        color = if (selected) colors.surface else colors.textPrimary,
                                        fontFamily = sfProFont,
                                        fontSize = 12.sp,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                                    )
                                }
                            }
                        }
                        if (settings.themeMode == IzemThemeMode.CUSTOM_HEX) {
                            SettingsInsetDivider()
                            Box(modifier = Modifier.padding(14.dp)) {
                                IzemCustomHexColorPickerCard(
                                    currentHex = settings.customAccentHex,
                                    onHexSelected = { settings.updateCustomAccentHex(it) },
                                    sfProFont = sfProFont
                                )
                            }
                        }
                    }
                }

                item(key = "app_animated_cover") {
                    SettingsSectionTitle(stringResource(R.string.settings_animated_covers_section), sfProFont)
                    SettingsGroupBox {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Text(
                                text = settings.animatedCoverStyle.subtitle,
                                color = colors.textSecondary,
                                fontFamily = sfProFont,
                                fontSize = 12.5.sp
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                AnimatedCoverStyle.entries.forEach { style ->
                                    val selected = settings.animatedCoverStyle == style
                                    Box(
                                        modifier = Modifier
                                            .weight(1f)
                                            .clip(ContinuousSquircle(12.dp))
                                            .background(if (selected) colors.textPrimary else colors.surfaceElevated)
                                            .clickable { settings.updateAnimatedCoverStyle(style) }
                                            .padding(vertical = 10.dp, horizontal = 4.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = style.label,
                                            color = if (selected) colors.surface else colors.textPrimary,
                                            fontFamily = sfProFont,
                                            fontSize = 11.sp,
                                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                item(key = "app_glass") {
                    SettingsSectionTitle(stringResource(R.string.settings_liquid_glass_section), sfProFont)
                    SettingsGroupBox {
                        SettingsSliderRow(
                            title = stringResource(R.string.settings_glass_density),
                            valueText = String.format("%.1fx", settings.glassOpacityMultiplier),
                            value = settings.glassOpacityMultiplier,
                            range = 0.6f..1.5f,
                            onValueChange = { settings.updateGlassOpacity(it) },
                            sfProFont = sfProFont
                        )
                        SettingsInsetDivider()
                        SettingsSliderRow(
                            title = stringResource(R.string.settings_depth_blur_title),
                            valueText = "${(settings.blurIntensityMultiplier * 100).toInt()}%",
                            value = settings.blurIntensityMultiplier,
                            range = 0.4f..1.5f,
                            onValueChange = { settings.updateBlurIntensity(it) },
                            sfProFont = sfProFont
                        )
                    }
                }
            }

            SettingsSubScreen.AUDIO -> {
                item(key = "audio_dsp") {
                    SettingsSectionTitle(stringResource(R.string.settings_real_dsp_section), sfProFont)
                    SettingsGroupBox {
                        SettingsSwitchRow(
                            icon = Icons.Rounded.Album,
                            iconBg = Color(0xFFD9872E),
                            title = stringResource(R.string.settings_bassboost_title),
                            subtitle = stringResource(R.string.settings_bassboost_sub),
                            checked = settings.vinylAnalogWarmth,
                            onCheckedChange = {
                                settings.updateVinylWarmth(it)
                                onVinylWarmthChange(it)
                            },
                            sfProFont = sfProFont
                        )
                        SettingsInsetDivider()
                        SettingsSwitchRow(
                            icon = Icons.AutoMirrored.Rounded.VolumeUp,
                            iconBg = Color(0xFF2F855A),
                            title = stringResource(R.string.settings_replaygain_title),
                            subtitle = stringResource(R.string.settings_replaygain_sub),
                            checked = settings.replayGainNormalized,
                            onCheckedChange = {
                                settings.updateReplayGain(it)
                                onReplayGainChange(it)
                            },
                            sfProFont = sfProFont
                        )
                        SettingsInsetDivider()
                        SettingsSliderRow(
                            title = stringResource(R.string.settings_crossfade_title),
                            valueText = if (settings.crossfadeSeconds > 0) "${settings.crossfadeSeconds} s" else "Desactivado",
                            value = settings.crossfadeSeconds.toFloat(),
                            range = 0f..10f,
                            steps = 9,
                            onValueChange = {
                                val sec = (it + 0.5f).toInt()
                                settings.updateCrossfade(sec)
                                onCrossfadeChange(sec)
                            },
                            sfProFont = sfProFont
                        )
                        SettingsInsetDivider()
                        SettingsSwitchRow(
                            icon = Icons.Rounded.GraphicEq,
                            iconBg = Color(0xFFC27227),
                            title = stringResource(R.string.settings_automix_smart_title),
                            subtitle = if (djStyle != DjTransitionStyle.OFF) {
                                stringResource(R.string.settings_crossfade_on, settings.crossfadeSeconds.coerceAtLeast(6))
                            } else {
                                stringResource(R.string.settings_crossfade_off)
                            },
                            checked = djStyle != DjTransitionStyle.OFF,
                            onCheckedChange = { enable ->
                                if (enable) {
                                    if (settings.crossfadeSeconds <= 0) {
                                        settings.updateCrossfade(6)
                                        onCrossfadeChange(6)
                                    }
                                    onDjStyleChange(DjTransitionStyle.AUTO)
                                } else {
                                    onDjStyleChange(DjTransitionStyle.OFF)
                                }
                            },
                            sfProFont = sfProFont
                        )
                        SettingsInsetDivider()
                        AiBeatModelSettingsRow(sfProFont = sfProFont)
                        SettingsInsetDivider()
                        SettingsSwitchRow(
                            icon = Icons.Rounded.Equalizer,
                            iconBg = Color(0xFF475569),
                            title = stringResource(R.string.settings_fft_visualizer_title),
                            subtitle = stringResource(R.string.settings_visualizer_sub),
                            checked = settings.fftVisualizerEnabled,
                            onCheckedChange = { settings.updateFftVisualizerEnabled(it) },
                            sfProFont = sfProFont
                        )
                    }
                }

                item(key = "audio_speed_pitch") {
                    SettingsSectionTitle(stringResource(R.string.settings_speed_pitch_section), sfProFont)
                    SettingsGroupBox {
                        Box(modifier = Modifier.padding(14.dp)) {
                            MetricSpeedAndPitchCard(
                                currentSpeed = currentSpeed,
                                currentPitch = currentPitch,
                                onSpeedChange = onSpeedChange,
                                onPitchChange = onPitchChange,
                                onReset = onResetSpeedPitch,
                                sfProFont = sfProFont,
                                activeAccent = activeAccent,
                                isEmbedded = true
                            )
                        }
                    }
                }
            }

            SettingsSubScreen.LIBRARY -> {
                item(key = "lib_sources") {
                    SettingsSectionTitle(stringResource(R.string.settings_folders_scan_section), sfProFont)
                    SettingsGroupBox {
                        SettingsActionRow(
                            icon = Icons.Rounded.FolderOpen,
                            iconBg = colors.oakLight,
                            iconTint = Color(0xFF1A1713),
                            title = stringResource(R.string.settings_music_root_title),
                            subtitle = selectedMusicRootPath.ifBlank { stringResource(R.string.settings_music_folder_auto) },
                            onClick = {
                                draftMusicPath = selectedMusicRootPath
                                showMusicPathDialog = true
                            },
                            sfProFont = sfProFont
                        )
                        SettingsInsetDivider()
                        SettingsActionRow(
                            icon = Icons.Rounded.CreateNewFolder,
                            iconBg = colors.oakMid,
                            iconTint = Color.White,
                            title = stringResource(R.string.settings_add_saf_title),
                            subtitle = stringResource(R.string.settings_add_saf_sub),
                            onClick = onOpenFolderPicker,
                            sfProFont = sfProFont
                        )
                        SettingsInsetDivider()
                        SettingsActionRow(
                            icon = Icons.Rounded.Refresh,
                            iconBg = Color(0xFF2B6CB0),
                            title = stringResource(R.string.settings_rescan_lib_title),
                            subtitle = stringResource(R.string.settings_rescan_sub_safe),
                            onClick = onRescanLibrary,
                            sfProFont = sfProFont
                        )
                        SettingsInsetDivider()
                        val enrichRunningTitle = stringResource(R.string.settings_enrich_online_running)
                        val enrichIdleTitle = stringResource(R.string.settings_enrich_online)
                        val enrichEmptyMsg = stringResource(R.string.settings_enrich_done_empty)
                        val enrichNoneFmt = stringResource(R.string.settings_enrich_done_none)
                        val enrichUpdatedFmt = stringResource(R.string.settings_enrich_done_updated)
                        SettingsActionRow(
                            icon = Icons.Rounded.CloudDownload,
                            iconBg = Color(0xFF0E7490),
                            title = if (isEnrichingMetadata) enrichRunningTitle else enrichIdleTitle,
                            subtitle = enrichMetadataStatus ?: stringResource(R.string.settings_enrich_online_sub),
                            onClick = {
                                if (!isEnrichingMetadata) {
                                    scope.launch {
                                        isEnrichingMetadata = true
                                        enrichMetadataStatus = enrichRunningTitle
                                        val (updated, total) = onEnrichMetadataOnline { done, count ->
                                            enrichMetadataStatus = "$done / $count"
                                        }
                                        enrichMetadataStatus = when {
                                            total == 0 -> enrichEmptyMsg
                                            updated == 0 -> String.format(enrichNoneFmt, total)
                                            else -> String.format(enrichUpdatedFmt, updated, total)
                                        }
                                        isEnrichingMetadata = false
                                    }
                                }
                            },
                            sfProFont = sfProFont
                        )
                        SettingsInsetDivider()
                        SettingsSwitchRow(
                            icon = Icons.Rounded.FilterAlt,
                            iconBg = Color(0xFF4A5568),
                            title = stringResource(R.string.settings_skip_short_title),
                            subtitle = stringResource(R.string.settings_short_filter_sub),
                            checked = settings.skipShortAudioFiles,
                            onCheckedChange = { settings.updateSkipShort(it) },
                            sfProFont = sfProFont
                        )
                        SettingsInsetDivider()
                        SettingsActionRow(
                            icon = Icons.Rounded.LibraryMusic,
                            iconBg = Color(0xFF8B5CF6),
                            title = stringResource(R.string.settings_load_demo_title),
                            subtitle = stringResource(R.string.settings_install_sample_sub),
                            onClick = onLoadDemoTracks,
                            sfProFont = sfProFont
                        )
                        SettingsInsetDivider()
                        SettingsCategoryRow(
                            icon = Icons.AutoMirrored.Rounded.FactCheck,
                            iconTint = Color.White,
                            iconBg = Color(0xFF9C4221),
                            title = stringResource(R.string.settings_view_omitted_title),
                            valueSummary = "${omittedTracks.size} elementos con motivo registrado",
                            sfProFont = sfProFont,
                            onClick = { subScreen = SettingsSubScreen.OMITTED }
                        )
                    }
                }

                item(key = "lib_lyrics") {
                    SettingsSectionTitle(stringResource(R.string.settings_synced_lyrics_section), sfProFont)
                    SettingsGroupBox {
                        SettingsSwitchRow(
                            icon = Icons.Rounded.Lyrics,
                            iconBg = Color(0xFFB83280),
                            title = stringResource(R.string.settings_embedded_online_lyrics_title),
                            subtitle = stringResource(R.string.settings_online_lyrics_detail),
                            checked = settings.musixmatchSyncEnabled,
                            onCheckedChange = { settings.updateMusixmatch(it) },
                            sfProFont = sfProFont
                        )
                        SettingsInsetDivider()
                        SettingsActionRow(
                            icon = Icons.Rounded.DeleteSweep,
                            iconBg = Color(0xFF64748B),
                            title = if (cacheClearedFeedback) stringResource(R.string.settings_lyrics_cache_cleared) else stringResource(R.string.settings_lyrics_cache_clear),
                            subtitle = stringResource(R.string.settings_lyrics_cache_sub),
                            onClick = {
                                onClearLyricsCache()
                                cacheClearedFeedback = true
                            },
                            sfProFont = sfProFont
                        )
                    }
                }
            }

            SettingsSubScreen.OMITTED -> {
                item(key = "omitted_info") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = stringResource(R.string.settings_omitted_count, omittedTracks.size),
                            color = colors.textSecondary,
                            fontFamily = sfProFont,
                            fontSize = 13.sp
                        )
                        if (omittedTracks.isNotEmpty()) {
                            Text(
                                text = stringResource(R.string.settings_omitted_clear),
                                color = colors.accentText,
                                fontFamily = sfProFont,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.clickable { onClearOmittedLog() }
                            )
                        }
                    }
                }
                if (omittedTracks.isEmpty()) {
                    item(key = "omitted_empty") {
                        SettingsGroupBox {
                            Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(stringResource(R.string.settings_omitted_empty_title), color = colors.textPrimary, fontFamily = sfProFont, fontWeight = FontWeight.Bold)
                                Text(
                                    stringResource(R.string.settings_omitted_empty_sub),
                                    color = colors.textSecondary,
                                    fontFamily = sfProFont,
                                    fontSize = 12.5.sp
                                )
                            }
                        }
                    }
                } else {
                    items(omittedTracks, key = { it.uriOrPath }) { item ->
                        SettingsGroupBox {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(item.displayName, color = colors.textPrimary, fontFamily = sfProFont, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                Text(stringResource(R.string.settings_omitted_reason, item.reason), color = colors.accentText, fontFamily = sfProFont, fontSize = 12.sp)
                                Text(item.uriOrPath, color = colors.textMuted, fontFamily = FontFamily.Monospace, fontSize = 10.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }

            SettingsSubScreen.PERFORMANCE -> {
                item(key = "perf_diag") {
                    SettingsSectionTitle(stringResource(R.string.settings_device_caps_section), sfProFont)
                    SettingsGroupBox {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = stringResource(R.string.settings_perf_active_state, capabilities.effectiveProfile.label),
                                color = colors.accentText,
                                fontFamily = sfProFont,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp
                            )
                            Text(
                                text = capabilities.statusDescription,
                                color = colors.textSecondary,
                                fontFamily = sfProFont,
                                fontSize = 12.5.sp
                            )
                        }
                    }
                }

                item(key = "perf_profiles") {
                    SettingsSectionTitle(stringResource(R.string.settings_perf_profile_section), sfProFont)
                    SettingsGroupBox {
                        IzemPerformanceProfile.entries.forEachIndexed { idx, profile ->
                            if (idx > 0) SettingsInsetDivider()
                            val isSelected = settings.performanceProfile == profile
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { settings.updatePerformanceProfile(profile) }
                                    .padding(14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                                    Text(profile.label, color = colors.textPrimary, fontFamily = sfProFont, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                                    Text(profile.summary, color = colors.textSecondary, fontFamily = sfProFont, fontSize = 11.5.sp)
                                }
                                Icon(
                                    imageVector = if (isSelected) Icons.Rounded.RadioButtonChecked else Icons.Rounded.RadioButtonUnchecked,
                                    contentDescription = null,
                                    tint = if (isSelected) colors.accentText else colors.textMuted
                                )
                            }
                        }
                    }
                }

                item(key = "perf_motion") {
                    SettingsSectionTitle(stringResource(R.string.settings_accessibility_section), sfProFont)
                    SettingsGroupBox {
                        SettingsSwitchRow(
                            icon = Icons.Rounded.AccessibilityNew,
                            iconBg = Color(0xFF475569),
                            title = stringResource(R.string.settings_reduce_motion_title),
                            subtitle = stringResource(R.string.settings_perf_reduced_motion_sub),
                            checked = settings.reduceMotion,
                            onCheckedChange = { settings.updateReduceMotion(it) },
                            sfProFont = sfProFont
                        )
                    }
                }
            }

            SettingsSubScreen.WRAPPED_PRIVACY -> {
                item(key = "priv_policy") {
                    SettingsSectionTitle(stringResource(R.string.settings_wrapped_policy_section), sfProFont)
                    SettingsGroupBox {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(stringResource(R.string.settings_wrapped_offline_title), color = colors.textPrimary, fontFamily = sfProFont, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            Text(
                                stringResource(R.string.settings_wrapped_offline_body),
                                color = colors.textSecondary,
                                fontFamily = sfProFont,
                                fontSize = 12.5.sp,
                                lineHeight = 18.sp
                            )
                            HorizontalDivider(color = colors.divider)
                            Text(
                                text = stringResource(R.string.settings_wrapped_online_note),
                                color = colors.textMuted,
                                fontFamily = sfProFont,
                                fontSize = 11.5.sp,
                                lineHeight = 16.sp
                            )
                        }
                    }
                }

                item(key = "priv_wrapped_ctrl") {
                    SettingsSectionTitle(stringResource(R.string.settings_wrapped_mgmt_section), sfProFont)
                    SettingsGroupBox {
                        SettingsSwitchRow(
                            icon = Icons.Rounded.AutoAwesome,
                            iconBg = Color(0xFFD9872E),
                            title = stringResource(R.string.settings_wrapped_record_title),
                            subtitle = stringResource(R.string.settings_wrapped_record_detail),
                            checked = wrappedEnabled,
                            onCheckedChange = { wantEnable ->
                                if (wantEnable) {
                                    settings.updateWrappedEnabled(true)
                                    onSetWrappedEnabled(true, false)
                                } else {
                                    showDisableWrappedDialog = true
                                }
                            },
                            sfProFont = sfProFont
                        )
                        SettingsInsetDivider()
                        SettingsActionRow(
                            icon = Icons.Rounded.Insights,
                            iconBg = Color(0xFF2B6CB0),
                            title = stringResource(R.string.settings_wrapped_view_now),
                            subtitle = stringResource(R.string.settings_wrapped_view_now_sub),
                            onClick = onOpenWrappedStory,
                            sfProFont = sfProFont
                        )
                    }
                }
            }

            SettingsSubScreen.BACKUP -> {
                item(key = "bkp_notice") {
                    SettingsGroupBox {
                        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(stringResource(R.string.settings_backup_card_title), color = colors.textPrimary, fontFamily = sfProFont, fontWeight = FontWeight.Bold, fontSize = 14.5.sp)
                            Text(
                                "Tus archivos MP3/FLAC/WAV no se duplican ni empaquetan: se exportan metadatos, historial, playlists y ajustes. Compatible para importar copias de BitChord y exportar en ambos formatos.",
                                color = colors.textSecondary,
                                fontFamily = sfProFont,
                                fontSize = 12.sp
                            )
                        }
                    }
                }

                item(key = "bkp_checks") {
                    SettingsSectionTitle(stringResource(R.string.settings_backup_export_section), sfProFont)
                    SettingsGroupBox {
                        BackupCheckboxRow(
                            label = "Biblioteca y metadatos manuales",
                            detail = stringResource(R.string.settings_backup_tracks_detail, backupPreview.tracksCount),
                            checked = backupSelection.includeTracksMetadata,
                            onCheckedChange = { backupSelection = backupSelection.copy(includeTracksMetadata = it) },
                            sfProFont = sfProFont
                        )
                        SettingsInsetDivider()
                        BackupCheckboxRow(
                            label = "Historial de escucha y Wrapped",
                            detail = stringResource(R.string.settings_backup_history_detail, backupPreview.historyEventsCount),
                            checked = backupSelection.includePlaybackHistory,
                            onCheckedChange = { backupSelection = backupSelection.copy(includePlaybackHistory = it) },
                            sfProFont = sfProFont
                        )
                        SettingsInsetDivider()
                        BackupCheckboxRow(
                            label = "Playlists, portadas y Favoritos",
                            detail = stringResource(R.string.settings_backup_playlists_detail, backupPreview.playlistsCount),
                            checked = backupSelection.includePlaylistsAndFavorites,
                            onCheckedChange = { backupSelection = backupSelection.copy(includePlaylistsAndFavorites = it) },
                            sfProFont = sfProFont
                        )
                        SettingsInsetDivider()
                        BackupCheckboxRow(
                            label = "Ajustes de estudio y Ecualizador",
                            detail = stringResource(R.string.settings_backup_settings_detail),
                            checked = backupSelection.includeSettingsAndDsp,
                            onCheckedChange = { backupSelection = backupSelection.copy(includeSettingsAndDsp = it) },
                            sfProFont = sfProFont
                        )
                        SettingsInsetDivider()
                        BackupCheckboxRow(
                            label = "Mi cuenta personal local",
                            detail = stringResource(R.string.settings_backup_profile_detail, userProfile.displayName, userProfile.handle),
                            checked = backupSelection.includeUserProfile,
                            onCheckedChange = { backupSelection = backupSelection.copy(includeUserProfile = it) },
                            sfProFont = sfProFont
                        )
                    }
                }

                item(key = "bkp_actions") {
                    val estKb = ((backupPreview.estimatedBytes + 512L) / 1024L).coerceAtLeast(1L)
                    SettingsSectionTitle(stringResource(R.string.settings_backup_est_size, estKb), sfProFont)
                    SettingsGroupBox {
                        SettingsActionRow(
                            icon = Icons.Rounded.UploadFile,
                            iconBg = Color(0xFF2F855A),
                            title = stringResource(R.string.settings_export_json_title),
                            subtitle = stringResource(R.string.settings_backup_export_sub),
                            onClick = {
                                val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
                                exportBackupLauncher.launch("izem_backup_$stamp.json")
                            },
                            sfProFont = sfProFont
                        )
                        SettingsInsetDivider()
                        SettingsActionRow(
                            icon = Icons.Rounded.UploadFile,
                            iconBg = Color(0xFF6B46C1),
                            title = stringResource(R.string.settings_export_bitchord_title),
                            subtitle = stringResource(R.string.settings_backup_bitchord_sub),
                            onClick = {
                                val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
                                exportBitChordLauncher.launch("bitchord_compatible_izem_$stamp.json")
                            },
                            sfProFont = sfProFont
                        )
                        SettingsInsetDivider()
                        SettingsActionRow(
                            icon = Icons.Rounded.Download,
                            iconBg = Color(0xFF2B6CB0),
                            title = stringResource(R.string.settings_import_json_title),
                            subtitle = stringResource(R.string.settings_backup_import_sub),
                            onClick = {
                                importBackupLauncher.launch(arrayOf("application/json", "text/*"))
                            },
                            sfProFont = sfProFont
                        )
                        SettingsInsetDivider()
                        SettingsActionRow(
                            icon = Icons.Rounded.DataObject,
                            iconBg = Color(0xFF8C5A2B),
                            title = stringResource(R.string.settings_inspect_json_title),
                            subtitle = stringResource(R.string.settings_backup_view_json_sub),
                            onClick = {
                                scope.launch {
                                    liveJsonPreviewText = onBuildJsonPreview()
                                    showJsonInspectorDialog = true
                                }
                            },
                            sfProFont = sfProFont
                        )
                    }
                    if (!backupStatusMsg.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            text = backupStatusMsg.orEmpty(),
                            color = colors.accentText,
                            fontFamily = sfProFont,
                            fontSize = 12.5.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 4.dp)
                        )
                    }
                }
            }

            SettingsSubScreen.WIDGETS -> {
                item(key = "wdg_info") {
                    SettingsGroupBox {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(stringResource(R.string.settings_widgets_title), color = colors.textPrimary, fontFamily = sfProFont, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                            Text(
                                stringResource(R.string.settings_widgets_desc),
                                color = colors.textSecondary,
                                fontFamily = sfProFont,
                                fontSize = 12.5.sp,
                                lineHeight = 19.sp
                            )
                        }
                    }
                }
                item(key = "wdg_sync") {
                    SettingsGroupBox {
                        SettingsActionRow(
                            icon = Icons.Rounded.Refresh,
                            iconBg = Color(0xFFD9872E),
                            title = stringResource(R.string.settings_sync_widgets_title),
                            subtitle = widgetSyncMessage ?: stringResource(R.string.settings_widgets_sync_sub),
                            onClick = {
                                IzemWidgetHelper.updateAllWidgets(context)
                                widgetSyncMessage = "Widgets actualizados correctamente"
                            },
                            sfProFont = sfProFont
                        )
                    }
                }
            }
        }
    }

    // Selector rápido de ruta principal de música (§ruta elegida)
    if (showProfileEditDialog) {
        AlertDialog(
            onDismissRequest = { showProfileEditDialog = false },
            containerColor = colors.surface,
            shape = ContinuousSquircle(24.dp),
            title = {
                Text(stringResource(R.string.settings_profile_dialog_title), color = colors.textPrimary, fontFamily = sfProFont, fontWeight = FontWeight.Bold)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = draftProfName,
                        onValueChange = { draftProfName = it.take(48) },
                        label = { Text(stringResource(R.string.settings_profile_name), fontSize = 12.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = draftProfHandle,
                        onValueChange = { draftProfHandle = it.take(24) },
                        label = { Text(stringResource(R.string.settings_profile_handle), fontSize = 12.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = draftProfBio,
                        onValueChange = { draftProfBio = it.take(180) },
                        label = { Text(stringResource(R.string.settings_profile_bio), fontSize = 12.sp) },
                        maxLines = 2,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        value = draftProfQuote,
                        onValueChange = { draftProfQuote = it.take(120) },
                        label = { Text(stringResource(R.string.settings_profile_motto), fontSize = 12.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    TextButton(onClick = { avatarPickerLauncher.launch("image/*") }) {
                        Text(stringResource(R.string.settings_profile_pick_photo), color = colors.accentText, fontWeight = FontWeight.SemiBold)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    onUpdateUserProfile(draftProfName, draftProfHandle, draftProfBio, draftProfQuote, null)
                    showProfileEditDialog = false
                }) {
                    Text(stringResource(R.string.action_save), color = colors.accentText, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showProfileEditDialog = false }) {
                    Text(stringResource(R.string.action_cancel), color = colors.textSecondary)
                }
            }
        )
    }

    if (showJsonInspectorDialog) {
        AlertDialog(
            onDismissRequest = { showJsonInspectorDialog = false },
            containerColor = colors.surface,
            shape = ContinuousSquircle(24.dp),
            title = {
                Text(stringResource(R.string.settings_json_dialog_title), color = colors.textPrimary, fontFamily = sfProFont, fontWeight = FontWeight.Bold)
            },
            text = {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 300.dp)
                        .clip(ContinuousSquircle(12.dp))
                        .background(colors.background)
                        .padding(10.dp)
                ) {
                    item {
                        Text(
                            text = liveJsonPreviewText.take(6000).ifBlank { "{}" },
                            color = colors.textSecondary,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            lineHeight = 14.sp
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    clipboardManager.setText(AnnotatedString(liveJsonPreviewText))
                    backupStatusMsg = "JSON completo copiado al portapapeles."
                    showJsonInspectorDialog = false
                }) {
                    Text(stringResource(R.string.settings_json_copy), color = colors.accentText, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showJsonInspectorDialog = false }) {
                    Text(izemStr(R.string.action_close), color = colors.textSecondary)
                }
            }
        )
    }

    if (showMusicPathDialog) {
        AlertDialog(
            onDismissRequest = { showMusicPathDialog = false },
            containerColor = colors.surface,
            shape = ContinuousSquircle(24.dp),
            title = {
                Text(stringResource(R.string.settings_folder_dialog_title), color = colors.textPrimary, fontFamily = sfProFont, fontWeight = FontWeight.Bold)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    suggestedMusicPaths.forEach { (label, path) ->
                        val active = draftMusicPath == path
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(ContinuousSquircle(12.dp))
                                .background(if (active) colors.surfaceElevated else Color.Transparent)
                                .border(0.75.dp, if (active) colors.oakBorder else colors.divider, ContinuousSquircle(12.dp))
                                .clickable { draftMusicPath = path }
                                .padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (active) Icons.Rounded.RadioButtonChecked else Icons.Rounded.Folder,
                                contentDescription = null,
                                tint = if (active) colors.accentText else colors.textMuted,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(label, color = colors.textPrimary, fontFamily = sfProFont, fontWeight = FontWeight.SemiBold, fontSize = 12.5.sp)
                                Text(path, color = colors.textSecondary, fontFamily = FontFamily.Monospace, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                    OutlinedTextField(
                        value = draftMusicPath,
                        onValueChange = { draftMusicPath = it },
                        label = { Text(stringResource(R.string.settings_folder_manual_label), fontSize = 12.sp) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val chosen = draftMusicPath.trim()
                    if (chosen.isNotBlank()) onSelectMusicRootPath(chosen)
                    showMusicPathDialog = false
                }) {
                    Text(stringResource(R.string.settings_folder_apply_scan), color = colors.accentText, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        showMusicPathDialog = false
                        onOpenFolderPicker()
                    }) {
                        Text(stringResource(R.string.settings_folder_saf_picker), color = colors.textPrimary)
                    }
                    TextButton(onClick = { showMusicPathDialog = false }) {
                        Text(stringResource(R.string.action_cancel), color = colors.textSecondary)
                    }
                }
            }
        )
    }

    // Confirmation dialog when disabling Wrapped: keep vs erase stats (§10)
    if (showDisableWrappedDialog) {
        AlertDialog(
            onDismissRequest = { showDisableWrappedDialog = false },
            containerColor = colors.surface,
            shape = ContinuousSquircle(24.dp),
            title = {
                Text(stringResource(R.string.settings_wrapped_disable_title), color = colors.textPrimary, fontFamily = sfProFont, fontWeight = FontWeight.Bold)
            },
            text = {
                Text(
                    stringResource(R.string.settings_wrapped_disable_body),
                    color = colors.textSecondary,
                    fontFamily = sfProFont,
                    fontSize = 13.5.sp
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    settings.updateWrappedEnabled(false)
                    onSetWrappedEnabled(false, false)
                    showDisableWrappedDialog = false
                }) {
                    Text(stringResource(R.string.settings_wrapped_pause_keep), color = colors.accentText, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        settings.updateWrappedEnabled(false)
                        onSetWrappedEnabled(false, true)
                        showDisableWrappedDialog = false
                    }) {
                        Text(stringResource(R.string.settings_wrapped_pause_delete), color = Color(0xFFE11D48), fontWeight = FontWeight.SemiBold)
                    }
                    TextButton(onClick = { showDisableWrappedDialog = false }) {
                        Text(stringResource(R.string.action_cancel), color = colors.textSecondary)
                    }
                }
            }
        )
    }

    // Safe import validation & conflict resolution modal (§13)
    pendingImportSummary?.let { summary ->
        val dateText = remember(summary.exportedAtMs) {
            if (summary.exportedAtMs > 0L) {
                SimpleDateFormat("dd MMM yyyy HH:mm", Locale("es", "ES")).format(Date(summary.exportedAtMs))
            } else "Fecha desconocida"
        }
        AlertDialog(
            onDismissRequest = { pendingImportSummary = null },
            containerColor = colors.surface,
            shape = ContinuousSquircle(24.dp),
            title = {
                val titleText = if (summary.sourceApp.equals("BitChord", ignoreCase = true)) {
                    "Importar copia de BitChord"
                } else {
                    stringResource(R.string.settings_backup_restore_title, summary.schemaVersion)
                }
                Text(titleText, color = colors.textPrimary, fontFamily = sfProFont, fontWeight = FontWeight.Bold)
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Exportado el $dateText\n• ${summary.tracks.size} pistas · ${summary.historyEvents.size} eventos Wrapped · ${summary.playlistNames.size} playlists",
                        color = colors.textSecondary,
                        fontFamily = sfProFont,
                        fontSize = 12.5.sp
                    )
                    HorizontalDivider(color = colors.divider)
                    BackupImportStrategy.entries.forEach { strat ->
                        val picked = selectedImportStrategy == strat
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(ContinuousSquircle(12.dp))
                                .background(if (picked) colors.surfaceElevated else Color.Transparent)
                                .clickable { selectedImportStrategy = strat }
                                .padding(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                imageVector = if (picked) Icons.Rounded.RadioButtonChecked else Icons.Rounded.RadioButtonUnchecked,
                                contentDescription = null,
                                tint = if (picked) colors.accentText else colors.textMuted,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column {
                                Text(strat.label, color = colors.textPrimary, fontFamily = sfProFont, fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                                Text(strat.description, color = colors.textSecondary, fontFamily = sfProFont, fontSize = 11.5.sp)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val strat = selectedImportStrategy
                    val toApply = summary
                    pendingImportSummary = null
                    scope.launch {
                        val ok = onApplyBackupImport(toApply, strat)
                        backupStatusMsg = if (ok) backupRestoreOkMsg else backupRestoreErrMsg
                        backupPreview = onBuildBackupPreview(backupSelection)
                    }
                }) {
                    Text(stringResource(R.string.action_apply), color = colors.accentText, fontWeight = FontWeight.Bold)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingImportSummary = null }) {
                    Text(stringResource(R.string.action_cancel), color = colors.textSecondary)
                }
            }
        )
    }
}

@Composable
private fun AiBeatModelSettingsRow(sfProFont: FontFamily) {
    val context = LocalContext.current
    val colors = IzemTheme.colors
    val modelState by IzemAiModelManager.state.collectAsState()

    LaunchedEffect(Unit) {
        IzemAiModelManager.refreshState(context)
    }

    val subtitleText = when (val s = modelState) {
        is AiModelState.Ready -> stringResource(R.string.settings_ai_model_ready)
        is AiModelState.Missing -> stringResource(R.string.settings_ai_model_missing)
        is AiModelState.Downloading -> stringResource(R.string.settings_ai_model_downloading, (s.fraction * 100f).toInt().coerceIn(0, 100))
        is AiModelState.Failed -> stringResource(R.string.settings_ai_model_failed, s.reason)
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(ContinuousSquircle(10.dp))
                .background(Color(0xFF7C3AED)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Rounded.AutoAwesome,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(19.dp)
            )
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = stringResource(R.string.settings_ai_model_title),
                color = colors.textPrimary,
                fontFamily = sfProFont,
                fontSize = 14.5.sp,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = subtitleText,
                color = colors.textSecondary,
                fontFamily = sfProFont,
                fontSize = 11.5.sp,
                lineHeight = 15.sp
            )
            if (modelState is AiModelState.Downloading) {
                Spacer(modifier = Modifier.height(4.dp))
                LinearProgressIndicator(
                    progress = { (modelState as AiModelState.Downloading).fraction.coerceIn(0f, 1f) },
                    color = colors.accentText,
                    trackColor = colors.surfaceElevated,
                    modifier = Modifier.fillMaxWidth().height(4.dp).clip(CircleShape)
                )
            }
        }
        when (modelState) {
            is AiModelState.Ready -> {
                TextButton(onClick = { IzemAiModelManager.deleteModel(context) }) {
                    Text(
                        text = stringResource(R.string.settings_ai_model_delete_btn),
                        color = Color(0xFFE11D48),
                        fontFamily = sfProFont,
                        fontSize = 12.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
            is AiModelState.Downloading -> {
                CircularProgressIndicator(
                    color = colors.accentText,
                    strokeWidth = 2.dp,
                    modifier = Modifier.size(20.dp)
                )
            }
            else -> {
                Box(
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(colors.textPrimary)
                        .clickable { IzemAiModelManager.startDownload(context) }
                        .padding(horizontal = 14.dp, vertical = 8.dp)
                ) {
                    Text(
                        text = stringResource(R.string.settings_ai_model_download_btn),
                        color = colors.surface,
                        fontFamily = sfProFont,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

@Composable
private fun DiagnosticsAndMaintenanceSection(
    onRescan: () -> Unit,
    sfProFont: FontFamily
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var diagCopied by remember { mutableStateOf(false) }
    var maintDone by remember { mutableStateOf(false) }
    val copyDoneMsg = stringResource(R.string.settings_diag_copied)
    val copySubMsg = stringResource(R.string.settings_diag_copy_sub)
    val maintDoneMsg = stringResource(R.string.settings_maint_done)
    val maintSubMsg = stringResource(R.string.settings_maint_sub)

    Column {
        SettingsSectionTitle(stringResource(R.string.settings_diag_section), sfProFont)
        SettingsGroupBox {
            Column {
                SettingsActionRow(
                    icon = Icons.Rounded.BugReport,
                    iconBg = Color(0xFF0F766E),
                    title = stringResource(R.string.settings_diag_copy_title),
                    subtitle = if (diagCopied) copyDoneMsg else copySubMsg,
                    onClick = {
                        val report = IzemDiagnostics.buildDiagnosticReport()
                        runCatching {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                            cm?.setPrimaryClip(android.content.ClipData.newPlainText("IZEM Diagnostic Log", report))
                        }
                        diagCopied = true
                    },
                    sfProFont = sfProFont
                )
                SettingsInsetDivider()
                SettingsActionRow(
                    icon = Icons.Rounded.CleaningServices,
                    iconBg = Color(0xFFB45309),
                    title = stringResource(R.string.settings_maint_title),
                    subtitle = if (maintDone) maintDoneMsg else maintSubMsg,
                    onClick = {
                        scope.launch {
                            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                runCatching {
                                    context.getSharedPreferences("izem_liner_notes_cache", Context.MODE_PRIVATE).edit().clear().apply()
                                    java.io.File(context.filesDir, "izem_dj_cache_v1.json").delete()
                                    java.io.File(context.cacheDir, "image_cache").deleteRecursively()
                                    java.io.File(context.filesDir, "lyrics_cache").deleteRecursively()
                                    context.cacheDir.listFiles()?.filter { it.name.endsWith(".lrc") || it.name.endsWith(".txt") }?.forEach { it.delete() }
                                }
                            }
                            IzemDiagnostics.record("Maintenance", "Cleared caches & triggered safe rescan")
                            maintDone = true
                            onRescan()
                        }
                    },
                    sfProFont = sfProFont
                )
            }
        }
    }
}

@Composable
private fun BackupCheckboxRow(
    label: String,
    detail: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    sfProFont: FontFamily
) {
    val colors = IzemTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Checkbox(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = CheckboxDefaults.colors(checkedColor = colors.accentText)
        )
        Column(modifier = Modifier.weight(1f).padding(start = 4.dp)) {
            Text(label, color = colors.textPrimary, fontFamily = sfProFont, fontWeight = FontWeight.SemiBold, fontSize = 13.5.sp)
            Text(detail, color = colors.textSecondary, fontFamily = sfProFont, fontSize = 11.5.sp)
        }
    }
}

@Composable
private fun SettingsSectionTitle(text: String, sfProFont: FontFamily) {
    val colors = IzemTheme.colors
    Text(
        text = text,
        color = colors.textSecondary,
        fontFamily = sfProFont,
        fontSize = 13.sp,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(start = 4.dp, bottom = 6.dp)
    )
}

@Composable
private fun SettingsGroupBox(content: @Composable ColumnScope.() -> Unit) {
    val colors = IzemTheme.colors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(ContinuousSquircle(20.dp))
            .background(colors.surface)
            .border(0.75.dp, colors.divider, ContinuousSquircle(20.dp)),
        content = content
    )
}

@Composable
private fun SettingsCategoryRow(
    icon: ImageVector,
    iconTint: Color,
    iconBg: Color,
    title: String,
    valueSummary: String,
    sfProFont: FontFamily,
    onClick: () -> Unit
) {
    val colors = IzemTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(ContinuousSquircle(9.dp))
                .background(iconBg),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, null, tint = iconTint, modifier = Modifier.size(18.dp))
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = colors.textPrimary, fontFamily = sfProFont, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
            Text(valueSummary, color = colors.textSecondary, fontFamily = sfProFont, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.Rounded.ChevronRight, null, tint = colors.textMuted, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun SettingsSwitchRow(
    icon: ImageVector,
    iconBg: Color,
    iconTint: Color = Color.White,
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    sfProFont: FontFamily
) {
    val colors = IzemTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(ContinuousSquircle(9.dp))
                .background(iconBg),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, null, tint = iconTint, modifier = Modifier.size(18.dp))
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = colors.textPrimary, fontFamily = sfProFont, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = colors.textSecondary, fontFamily = sfProFont, fontSize = 11.5.sp)
        }
        Spacer(modifier = Modifier.width(8.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = colors.surface,
                checkedTrackColor = colors.accentText
            )
        )
    }
}

@Composable
private fun SettingsActionRow(
    icon: ImageVector,
    iconBg: Color,
    iconTint: Color = Color.White,
    title: String,
    subtitle: String,
    onClick: () -> Unit,
    sfProFont: FontFamily
) {
    val colors = IzemTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onClick() }
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(34.dp)
                .clip(ContinuousSquircle(9.dp))
                .background(iconBg),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, null, tint = iconTint, modifier = Modifier.size(18.dp))
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, color = colors.textPrimary, fontFamily = sfProFont, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = colors.textSecondary, fontFamily = sfProFont, fontSize = 11.5.sp)
        }
        Icon(Icons.Rounded.ChevronRight, null, tint = colors.textMuted, modifier = Modifier.size(20.dp))
    }
}

@Composable
private fun SettingsSliderRow(
    title: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int = 0,
    onValueChange: (Float) -> Unit,
    sfProFont: FontFamily
) {
    val colors = IzemTheme.colors
    Column(modifier = Modifier.fillMaxWidth().padding(14.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(title, color = colors.textPrimary, fontFamily = sfProFont, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            Text(valueText, color = colors.accentText, fontFamily = sfProFont, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = range,
            steps = steps,
            colors = SliderDefaults.colors(
                thumbColor = colors.textPrimary,
                activeTrackColor = colors.accentText,
                inactiveTrackColor = colors.divider.copy(alpha = 0.25f)
            )
        )
    }
}

@Composable
private fun SettingsInsetDivider() {
    val colors = IzemTheme.colors
    HorizontalDivider(
        color = colors.divider,
        modifier = Modifier.padding(start = 60.dp, end = 14.dp)
    )
}

@Composable
private fun IzemCustomHexColorPickerCard(
    currentHex: String,
    onHexSelected: (String) -> Unit,
    sfProFont: FontFamily
) {
    val colors = IzemTheme.colors
    var lastEmittedHex by remember { mutableStateOf(currentHex.uppercase()) }
    val initialArgb = remember { parseHexColorArgb(currentHex) ?: 0xFF38BDF8L }
    val initialHsv = remember { argbToHsv(initialArgb) }
    var hexInput by remember { mutableStateOf(currentHex.uppercase()) }
    var hue by remember { mutableFloatStateOf(initialHsv.first) }
    var sat by remember { mutableFloatStateOf(initialHsv.second) }
    var value by remember { mutableFloatStateOf(initialHsv.third.coerceIn(0.20f, 1f)) }
    val parsedArgb = remember(hue, sat, value) { hsvToRgbArgb(hue, sat, value) }

    // Sync only on EXTERNAL changes to currentHex (fixes Hue slider snapping to 0° on #FFFFFF & mid-typing rewrite!)
    LaunchedEffect(currentHex) {
        val norm = currentHex.uppercase()
        if (norm != lastEmittedHex) {
            val extArgb = parseHexColorArgb(norm) ?: return@LaunchedEffect
            val hsv = argbToHsv(extArgb)
            hexInput = norm
            lastEmittedHex = norm
            if (hsv.second > 0.01f) hue = hsv.first
            sat = hsv.second
            value = hsv.third.coerceIn(0.20f, 1f)
        }
    }

    val isHexValid = remember(hexInput) { hexInput.length == 7 && parseHexColorArgb(hexInput) != null }
    val previewColor = remember(hue, sat, value) { Color(parsedArgb) }
    val presets = remember {
        listOf("#FFFFFF", "#FF3B30", "#38BDF8", "#10B981", "#A855F7", "#F59E0B", "#EC4899", "#D4AF37")
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(ContinuousSquircle(14.dp))
            .background(colors.surfaceElevated)
            .border(0.75.dp, colors.divider, ContinuousSquircle(14.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(previewColor)
                    .border(1.5.dp, colors.textPrimary.copy(alpha = 0.35f), CircleShape)
            )
            OutlinedTextField(
                value = hexInput,
                onValueChange = { raw ->
                    val filtered = raw.uppercase().filter { it == '#' || it in '0'..'9' || it in 'A'..'F' }.take(7)
                    hexInput = filtered
                    // Parse only complete #RRGGBB so typing doesn't get rewritten mid-entry
                    if (filtered.length == 7) {
                        val parsed = parseHexColorArgb(filtered)
                        if (parsed != null) {
                            val hsv = argbToHsv(parsed)
                            if (hsv.second > 0.01f) hue = hsv.first
                            sat = hsv.second
                            value = hsv.third.coerceIn(0.20f, 1f)
                            val formatted = formatHexColor(parsed)
                            lastEmittedHex = formatted
                            onHexSelected(formatted)
                        }
                    }
                },
                label = { Text(izemStr(R.string.color_picker_hex_label), fontFamily = sfProFont, fontSize = 11.sp) },
                placeholder = { Text("#FFFFFF", fontFamily = FontFamily.Monospace) },
                isError = !isHexValid,
                singleLine = true,
                textStyle = TextStyle(
                    color = colors.textPrimary,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.Bold,
                    fontSize = 14.sp
                ),
                modifier = Modifier.weight(1f)
            )
        }

        // Quick preset swatches (includes #FFFFFF pure white)
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(presets, key = { it }) { hex ->
                val c = Color(parseHexColorArgb(hex) ?: 0xFFFFFFFFL)
                val selected = formatHexColor(parsedArgb) == hex
                Box(
                    modifier = Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(c)
                        .border(
                            width = if (selected) 2.5.dp else 1.dp,
                            color = if (selected) colors.textPrimary else colors.divider,
                            shape = CircleShape
                        )
                        .clickable {
                            hexInput = hex
                            lastEmittedHex = hex
                            val argb = parseHexColorArgb(hex) ?: 0xFFFFFFFFL
                            val hsv = argbToHsv(argb)
                            if (hsv.second > 0.01f) hue = hsv.first
                            sat = hsv.second
                            value = hsv.third.coerceIn(0.20f, 1f)
                            onHexSelected(hex)
                        }
                )
            }
        }

        // Hue slider with rainbow gradient guide bar
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(izemStr(R.string.color_picker_hue), color = colors.textSecondary, fontFamily = sfProFont, fontSize = 11.5.sp)
                Text("${hue.toInt()}°", color = colors.textPrimary, fontFamily = FontFamily.Monospace, fontSize = 11.5.sp)
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(CircleShape)
                    .background(
                        Brush.horizontalGradient(
                            listOf(
                                Color(0xFFFF0000),
                                Color(0xFFFFFF00),
                                Color(0xFF00FF00),
                                Color(0xFF00FFFF),
                                Color(0xFF0000FF),
                                Color(0xFFFF00FF),
                                Color(0xFFFF0000)
                            )
                        )
                    )
            )
            Slider(
                value = hue,
                onValueChange = { newHue ->
                    hue = newHue
                    val out = formatHexColor(hsvToRgbArgb(newHue, sat, value))
                    hexInput = out
                    lastEmittedHex = out
                    onHexSelected(out)
                },
                valueRange = 0f..360f,
                colors = SliderDefaults.colors(
                    thumbColor = previewColor,
                    activeTrackColor = previewColor.copy(alpha = 0.7f),
                    inactiveTrackColor = colors.divider.copy(alpha = 0.25f)
                )
            )
        }

        // Saturation slider
        Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(izemStr(R.string.color_picker_saturation), color = colors.textSecondary, fontFamily = sfProFont, fontSize = 11.5.sp)
                Text("${(sat * 100).toInt()}%", color = colors.textPrimary, fontFamily = FontFamily.Monospace, fontSize = 11.5.sp)
            }
            Slider(
                value = sat,
                onValueChange = { newSat ->
                    sat = newSat
                    val out = formatHexColor(hsvToRgbArgb(hue, newSat, value))
                    hexInput = out
                    lastEmittedHex = out
                    onHexSelected(out)
                },
                valueRange = 0f..1f,
                colors = SliderDefaults.colors(
                    thumbColor = previewColor,
                    activeTrackColor = previewColor,
                    inactiveTrackColor = colors.divider.copy(alpha = 0.25f)
                )
            )
        }

        // Value/Brightness slider
        Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(izemStr(R.string.color_picker_brightness), color = colors.textSecondary, fontFamily = sfProFont, fontSize = 11.5.sp)
                Text("${(value * 100).toInt()}%", color = colors.textPrimary, fontFamily = FontFamily.Monospace, fontSize = 11.5.sp)
            }
            Slider(
                value = value,
                onValueChange = { newVal ->
                    value = newVal
                    val out = formatHexColor(hsvToRgbArgb(hue, sat, newVal))
                    hexInput = out
                    lastEmittedHex = out
                    onHexSelected(out)
                },
                valueRange = 0.20f..1f,
                colors = SliderDefaults.colors(
                    thumbColor = previewColor,
                    activeTrackColor = previewColor,
                    inactiveTrackColor = colors.divider.copy(alpha = 0.25f)
                )
            )
        }
    }
}
