package com.example.miplayerv13.screens

import androidx.compose.ui.res.stringResource
import android.app.Activity
import android.content.Context
import android.content.res.Configuration
import android.media.AudioManager
import androidx.activity.compose.BackHandler
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ViewSidebar
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import coil.compose.AsyncImage
import com.example.miplayerv13.R
import com.example.miplayerv13.audio.DjTransitionStyle
import com.example.miplayerv13.audio.SleepTimerMode
import com.example.miplayerv13.components.*
import com.example.miplayerv13.audio.IzemSmartShuffleEngine
import com.example.miplayerv13.data.AudioTechnicalInfoExtractor
import com.example.miplayerv13.data.IzemDiagnostics
import com.example.miplayerv13.data.rememberResolvedAlbumArt
import com.example.miplayerv13.database.AppDatabase
import com.example.miplayerv13.database.PlaybackHistoryEvent
import com.example.miplayerv13.database.TrackEntity
import com.example.miplayerv13.ui.liquidglass.*
import com.example.miplayerv13.ui.liquidglass.backdrop.backdrops.layerBackdrop
import com.example.miplayerv13.ui.liquidglass.backdrop.backdrops.rememberLayerBackdrop
import com.example.miplayerv13.ui.theme.AppFonts
import com.example.miplayerv13.ui.theme.IzemDarkColorScheme
import com.example.miplayerv13.ui.theme.IzemLightColorScheme
import com.example.miplayerv13.ui.theme.IzemTheme
import com.example.miplayerv13.ui.theme.LocalIzemColors
import com.example.miplayerv13.ui.theme.buildIzemThemeColors
import com.example.miplayerv13.utils.IzemHaptics
import com.example.miplayerv13.utils.LocalIzemResources
import com.example.miplayerv13.utils.createLocalizedContextAndConfig
import com.example.miplayerv13.utils.izemStr
import com.example.miplayerv13.viewmodel.PlayerViewModel
import com.example.miplayerv13.viewmodel.TrackSortOrder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class NavSection(val title: String) {
    HOME("Home"),
    ALBUMS("Albums"),
    TRACKS("Tracks"),
    YEARS("Years"),
    ARTISTS("Artists"),
    FAVORITES("Favorites"),
    PLAYLISTS("Playlists"),
    QUEUE("Queue"),
    SETTINGS("Settings")
}

@Composable
@ReadOnlyComposable
fun NavSection.localizedTitle(): String = when (this) {
    NavSection.HOME -> izemStr(R.string.nav_home)
    NavSection.ALBUMS -> izemStr(R.string.nav_albums)
    NavSection.TRACKS -> izemStr(R.string.nav_tracks)
    NavSection.YEARS -> izemStr(R.string.nav_years)
    NavSection.ARTISTS -> izemStr(R.string.nav_artists)
    NavSection.FAVORITES -> izemStr(R.string.nav_favorites)
    NavSection.PLAYLISTS -> izemStr(R.string.nav_playlists)
    NavSection.QUEUE -> izemStr(R.string.nav_queue)
    NavSection.SETTINGS -> izemStr(R.string.nav_settings)
}

@Composable
fun PlayerScreen(
    viewModel: PlayerViewModel,
    onOpenFolderPicker: () -> Unit
) {
    val context = LocalContext.current
    val view = LocalView.current
    val sfProFont = remember(context) { AppFonts.getSFPro(context) }
    val audioManager = remember { context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager }

    val izemSettings = remember { IzemSettingsState(context) }

    var currentSection by remember { mutableStateOf(NavSection.HOME) }
    var isSidebarExpanded by remember { mutableStateOf(false) }
    var selectedArtist by remember { mutableStateOf<String?>(null) }
    var selectedAlbum by remember { mutableStateOf<String?>(null) }
    var selectedYear by remember { mutableStateOf<String?>(null) }
    var selectedPlaylist by remember { mutableStateOf<String?>(null) }
    var showSearchOverlay by remember { mutableStateOf(false) }

    var selectedMood by remember { mutableStateOf(IzemMood.ALL) }
    var smartShuffleEnabled by remember { mutableStateOf(false) }
    val recentHistoryUris = remember { mutableStateListOf<String>() }
    var pendingCrashReport by remember { mutableStateOf(IzemDiagnostics.peekPendingCrashReport(context)) }
    var crashCopied by remember { mutableStateOf(false) }

    var trackForContextMenu by remember { mutableStateOf<TrackEntity?>(null) }
    var trackToEditMetadata by remember { mutableStateOf<TrackEntity?>(null) }

    var showNewPlaylistDialog by remember { mutableStateOf(false) }
    var newPlaylistTitle by remember { mutableStateOf("") }

    var showFullPlayer by remember { mutableStateOf(false) }
    var showTurntableMode by remember { mutableStateOf(true) }
    var manualTurntableOrientation by remember { mutableStateOf(TurntableLayoutMode.AUTO) }
    var showCornerLyricsOverlay by remember { mutableStateOf(false) }
    var showQuickToolsPanel by remember { mutableStateOf(false) }
    var showControlSheet by remember { mutableStateOf(false) }
    var showSleepTimerSheet by remember { mutableStateOf(false) }
    var showCozyAtmosphereSheet by remember { mutableStateOf(false) }
    var showSleeveBookletSheet by remember { mutableStateOf(false) }
    var showAudioProfilesSheet by remember { mutableStateOf(false) }
    var showCastToTvSheet by remember { mutableStateOf(false) }
    var showDriveMode by remember { mutableStateOf(false) }
    var showRediscoverSheet by remember { mutableStateOf(false) }
    var rediscoverHistoryEvents by remember { mutableStateOf<List<PlaybackHistoryEvent>>(emptyList()) }
    var showScreenshotStudioSheet by remember { mutableStateOf(false) }
    var screenshotInitialLines by remember { mutableStateOf<List<String>>(emptyList()) }
    var screenshotInitialIndex by remember { mutableIntStateOf(-1) }
    var showWrappedStoryScreen by remember { mutableStateOf(false) }
    var isFavoriteLocal by remember(viewModel.trackTitle) {
        mutableStateOf(viewModel.isTrackFavorite(viewModel.trackTitle))
    }
    var speakerActive by remember { mutableStateOf(false) }

    val systemIsDark = isSystemInDarkTheme()
    val effectiveIsDark = if (izemSettings.warmLampMode) true else when (izemSettings.appearanceMode) {
        IzemAppearanceMode.SYSTEM -> systemIsDark
        IzemAppearanceMode.LIGHT_IVORY -> false
        IzemAppearanceMode.DARK_OBSIDIAN -> true
    }

    val allTracks = viewModel.trackList
    val currentTrackObj = viewModel.currentTrackObj ?: allTracks.find { it.title == viewModel.trackTitle }
    val resolvedGlobalArt = rememberResolvedAlbumArt(viewModel.trackAlbumArt, currentTrackObj?.uri)

    var nuvioPalette by remember {
        mutableStateOf(
            NuvioAtmosphericPalette(
                vibrantAccent = Color(0xFFD9872E),
                secondaryTint = Color(0xFF9C794D),
                deepAtmosphere = Color(0xFF0E1015)
            )
        )
    }

    LaunchedEffect(resolvedGlobalArt) {
        val path = resolvedGlobalArt
        nuvioPalette = withContext(Dispatchers.IO) {
            extractNuvioPaletteFromArt(context, path)
        }
    }

    val isDynamicTheme = izemSettings.themeMode == IzemThemeMode.NUVIO_DYNAMIC
    val isCustomHexTheme = izemSettings.themeMode == IzemThemeMode.CUSTOM_HEX
    val customPalette = remember(izemSettings.customAccentHex, isCustomHexTheme) {
        if (isCustomHexTheme) {
            val argb = parseHexColorArgb(izemSettings.customAccentHex) ?: 0xFF38BDF8L
            deriveCustomPaletteColors(argb)
        } else null
    }
    val rawTargetAccent = when {
        isDynamicTheme -> nuvioPalette.vibrantAccent
        customPalette != null -> customPalette.first
        else -> izemSettings.themeMode.baseColor
    }
    val rawTargetSecondary = when {
        isDynamicTheme -> nuvioPalette.secondaryTint
        customPalette != null -> customPalette.second
        else -> izemSettings.themeMode.baseColor
    }
    val rawTargetDeep = when {
        isDynamicTheme -> nuvioPalette.deepAtmosphere
        customPalette != null -> customPalette.third
        else -> izemSettings.themeMode.baseColor
    }

    val activeAccent by animateColorAsState(
        targetValue = rawTargetAccent,
        animationSpec = tween(durationMillis = 700, easing = FastOutSlowInEasing),
        label = "AccentColorTransition"
    )

    val activeSecondaryTint by animateColorAsState(
        targetValue = rawTargetSecondary,
        animationSpec = tween(durationMillis = 700, easing = FastOutSlowInEasing),
        label = "SecondaryTintTransition"
    )

    val activeDeepAtmosphere by animateColorAsState(
        targetValue = rawTargetDeep,
        animationSpec = tween(durationMillis = 700, easing = FastOutSlowInEasing),
        label = "DeepAtmosphereTransition"
    )

    val dynamicIzemColors = remember(
        effectiveIsDark,
        activeAccent,
        activeSecondaryTint,
        activeDeepAtmosphere,
        izemSettings.nuvioTintIntensity,
        izemSettings.warmLampMode
    ) {
        buildIzemThemeColors(
            isDark = effectiveIsDark,
            accentColor = activeAccent,
            secondaryTint = activeSecondaryTint,
            deepAtmosphere = activeDeepAtmosphere,
            tintIntensity = izemSettings.nuvioTintIntensity,
            warmLampMode = izemSettings.warmLampMode
        )
    }

    // Adapt Android status & nav bar icon luminance to match Warm Ivory or Deep Obsidian mode cleanly
    SideEffect {
        runCatching {
            val window = (context as? Activity)?.window
            if (window != null) {
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !effectiveIsDark
                controller.isAppearanceLightNavigationBars = !effectiveIsDark
            }
        }
    }

    val cycleAppearanceMode: () -> Unit = {
        val next = when (izemSettings.appearanceMode) {
            IzemAppearanceMode.SYSTEM -> IzemAppearanceMode.LIGHT_IVORY
            IzemAppearanceMode.LIGHT_IVORY -> IzemAppearanceMode.DARK_OBSIDIAN
            IzemAppearanceMode.DARK_OBSIDIAN -> IzemAppearanceMode.SYSTEM
        }
        izemSettings.updateAppearanceMode(next)
    }

    val hasInternalDetailOpen = (currentSection == NavSection.ALBUMS && selectedAlbum != null) ||
        (currentSection == NavSection.ARTISTS && selectedArtist != null) ||
        (currentSection == NavSection.YEARS && selectedYear != null) ||
        (currentSection == NavSection.PLAYLISTS && selectedPlaylist != null)

    val canInterceptBack = showWrappedStoryScreen ||
        showScreenshotStudioSheet ||
        showSleeveBookletSheet ||
        showAudioProfilesSheet ||
        showCastToTvSheet ||
        showDriveMode ||
        showRediscoverSheet ||
        showSleepTimerSheet ||
        showCozyAtmosphereSheet ||
        trackToEditMetadata != null ||
        showControlSheet ||
        showQuickToolsPanel ||
        showSearchOverlay ||
        showFullPlayer ||
        isSidebarExpanded ||
        trackForContextMenu != null ||
        showNewPlaylistDialog ||
        hasInternalDetailOpen

    BackHandler(enabled = canInterceptBack) {
        when {
            showWrappedStoryScreen -> showWrappedStoryScreen = false
            showScreenshotStudioSheet -> showScreenshotStudioSheet = false
            showSleeveBookletSheet -> showSleeveBookletSheet = false
            showAudioProfilesSheet -> showAudioProfilesSheet = false
            showCastToTvSheet -> showCastToTvSheet = false
            showDriveMode -> showDriveMode = false
            showRediscoverSheet -> showRediscoverSheet = false
            showSleepTimerSheet -> showSleepTimerSheet = false
            showCozyAtmosphereSheet -> showCozyAtmosphereSheet = false
            trackToEditMetadata != null -> trackToEditMetadata = null
            trackForContextMenu != null -> trackForContextMenu = null
            showNewPlaylistDialog -> showNewPlaylistDialog = false
            showControlSheet -> showControlSheet = false
            showQuickToolsPanel -> showQuickToolsPanel = false
            showSearchOverlay -> {
                viewModel.updateSearchQuery("")
                showSearchOverlay = false
            }
            showFullPlayer && showCornerLyricsOverlay -> showCornerLyricsOverlay = false
            showFullPlayer -> showFullPlayer = false
            isSidebarExpanded -> isSidebarExpanded = false
            currentSection == NavSection.ALBUMS && selectedAlbum != null -> selectedAlbum = null
            currentSection == NavSection.ARTISTS && selectedArtist != null -> selectedArtist = null
            currentSection == NavSection.YEARS && selectedYear != null -> selectedYear = null
            currentSection == NavSection.PLAYLISTS && selectedPlaylist != null -> selectedPlaylist = null
        }
    }

    LaunchedEffect(
        izemSettings.rainAmbienceEnabled,
        izemSettings.rainAmbienceVolume,
        izemSettings.vinylCrackleEnabled,
        izemSettings.vinylCrackleVolume
    ) {
        viewModel.updateCozyAmbience(
            rainEnabled = izemSettings.rainAmbienceEnabled,
            rainVolume = izemSettings.rainAmbienceVolume,
            crackleEnabled = izemSettings.vinylCrackleEnabled,
            crackleVolume = izemSettings.vinylCrackleVolume
        )
    }

    LaunchedEffect(currentTrackObj?.uri) {
        currentTrackObj?.uri?.let { activeUri ->
            recentHistoryUris.remove(activeUri)
            recentHistoryUris.add(0, activeUri)
            if (recentHistoryUris.size > 15) {
                recentHistoryUris.removeAt(recentHistoryUris.lastIndex)
            }
        }
    }

    val triggerSmartNext: () -> Unit = {
        if (viewModel.manualUpNextCount > 0 && viewModel.upcomingQueueTracks.isNotEmpty()) {
            viewModel.playNext()
        } else if (smartShuffleEnabled && allTracks.size > 1) {
            val baseQueue = viewModel.currentQueue.ifEmpty { allTracks }
            val smartOrder = IzemSmartShuffleEngine.buildSmartShuffleQueue(
                tracks = baseQueue,
                currentTrack = currentTrackObj ?: allTracks.first(),
                recentUris = recentHistoryUris.toSet()
            )
            val curIdx = smartOrder.indexOfFirst { it.uri == currentTrackObj?.uri }
            val nextTarget = smartOrder.getOrNull(if (curIdx >= 0) (curIdx + 1) % smartOrder.size else 0)
            if (nextTarget != null) viewModel.playTrack(nextTarget, smartOrder) else viewModel.playNext()
        } else {
            viewModel.playNext()
        }
    }

    val configuration = LocalConfiguration.current
    val isLibraryShieldActive = isSidebarExpanded || showNewPlaylistDialog || showSearchOverlay
    val isLibraryPlayingVisualsActive = viewModel.isPlaying && !showFullPlayer
    val preBlurredLibraryCover = rememberPreBlurredCoverBitmap(
        albumArtUri = resolvedGlobalArt,
        targetSizePx = 72,
        blurRadius = 14
    )
    val libraryBlurRadius by animateDpAsState(
        targetValue = if (isLibraryShieldActive) (16f * izemSettings.blurIntensityMultiplier).dp else 0.dp,
        animationSpec = tween(durationMillis = 260, easing = FastOutSlowInEasing),
        label = "LibraryFocusBlur"
    )
    val libraryShieldAlpha by animateFloatAsState(
        targetValue = if (isSidebarExpanded) (if (effectiveIsDark) 0.52f else 0.24f) else 0f,
        animationSpec = tween(durationMillis = 220),
        label = "LibraryShieldAlpha"
    )

    val playerBlurRadius by animateDpAsState(
        targetValue = if (showControlSheet) (20f * izemSettings.blurIntensityMultiplier).dp else 0.dp,
        animationSpec = tween(durationMillis = 240, easing = FastOutSlowInEasing),
        label = "PlayerFocusBlur"
    )

    val currentTrackYear = remember(currentTrackObj?.year, viewModel.trackYear, viewModel.trackTitle, viewModel.trackAlbum) {
        resolveTrackYear(
            viewModel.trackTitle,
            viewModel.trackArtist,
            viewModel.trackAlbum,
            currentTrackObj?.year ?: viewModel.trackYear
        )
    }

    val glassCapabilities = remember(izemSettings.performanceProfile, izemSettings.reduceMotion) {
        resolveIzemGlassCapabilities(
            context = context,
            requestedProfile = izemSettings.performanceProfile,
            reduceMotion = izemSettings.reduceMotion
        )
    }
    val glassRenderConfig = remember(
        izemSettings.glassOpacityMultiplier,
        izemSettings.blurIntensityMultiplier,
        izemSettings.reduceMotion
    ) {
        IzemGlassRenderConfig(
            opacityMultiplier = izemSettings.glassOpacityMultiplier,
            blurMultiplier = izemSettings.blurIntensityMultiplier,
            reduceMotion = izemSettings.reduceMotion
        )
    }
    val appBackdrop = rememberLayerBackdrop {
        drawRect(dynamicIzemColors.background)
        drawContent()
    }

    val localizedResources = remember(context, izemSettings.languageMode) {
        createLocalizedContextAndConfig(context, izemSettings.languageMode).first.resources
    }

    CompositionLocalProvider(
        LocalIzemColors provides dynamicIzemColors,
        LocalIzemAppBackdrop provides appBackdrop,
        LocalIzemGlassCapabilities provides glassCapabilities,
        LocalIzemGlassConfig provides glassRenderConfig,
        LocalIzemResources provides localizedResources
    ) {
        MaterialTheme(
            colorScheme = if (effectiveIsDark) IzemDarkColorScheme else IzemLightColorScheme
        ) {
        val colors = IzemTheme.colors

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(colors.background)
        ) {
            // Recorded base canvas (Aura + Library Views) sampled cleanly by floating Liquid Glass
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .layerBackdrop(appBackdrop)
            ) {
            // 1. Theme-Responsive Environmental Ambient Aura (pre-blurred CPU bitmap, 0 RenderEffect overhead)
            val tintFactor = (izemSettings.nuvioTintIntensity / 1.25f).coerceIn(0f, 1.35f)
            if (colors.isDark) {
                if (preBlurredLibraryCover != null && tintFactor > 0.05f) {
                    Image(
                        bitmap = preBlurredLibraryCover,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer { alpha = (0.34f * tintFactor).coerceAtMost(0.44f) }
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    activeDeepAtmosphere.copy(alpha = (0.76f * tintFactor).coerceIn(0.15f, 0.90f)),
                                    activeSecondaryTint.copy(alpha = (0.20f * tintFactor).coerceIn(0f, 0.28f)),
                                    colors.background.copy(alpha = 0.88f),
                                    colors.background
                                )
                            )
                        )
                )
            } else {
                // Warm Ivory Daylight wash + Nuvio cover ambient bloom (full-bleed, zero horizontal cut line)
                if (preBlurredLibraryCover != null && tintFactor > 0.05f) {
                    Image(
                        bitmap = preBlurredLibraryCover,
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .fillMaxSize()
                            .graphicsLayer { alpha = (0.24f * tintFactor).coerceAtMost(0.32f) }
                    )
                }
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                listOf(
                                    activeAccent.copy(alpha = (0.22f * tintFactor).coerceIn(0f, 0.30f)),
                                    activeSecondaryTint.copy(alpha = (0.12f * tintFactor).coerceIn(0f, 0.18f)),
                                    colors.background.copy(alpha = 0.90f),
                                    colors.background
                                )
                            )
                        )
                )
            }

            // 2. Main Navigation Destination Content (uses rail inset on left in both portrait & landscape)
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .blur(libraryBlurRadius)
                    .statusBarsPadding()
                    .padding(start = 64.dp)
            ) {
                when (currentSection) {
                    NavSection.HOME -> {
                        EditorialHomeScreen(
                            allTracks = allTracks,
                            currentTrack = currentTrackObj,
                            isPlaying = isLibraryPlayingVisualsActive,
                            activeAccent = activeAccent,
                            sfProFont = sfProFont,
                            onTrackSelect = { track -> viewModel.playTrack(track) },
                            onOpenFullPlayer = { showFullPlayer = true },
                            onNavigateToAlbums = { currentSection = NavSection.ALBUMS },
                            onNavigateToArtists = { currentSection = NavSection.ARTISTS },
                            onOpenSettings = { currentSection = NavSection.SETTINGS },
                            onTogglePlay = { viewModel.togglePlayPause() },
                            onOpenSearch = { showSearchOverlay = true },
                            onToggleAppearance = cycleAppearanceMode,
                            onOpenFolderPicker = onOpenFolderPicker,
                            onLoadDemoTracks = { viewModel.loadDemoTracks() },
                            onOpenWrappedStory = { showWrappedStoryScreen = true },
                            ownerDisplayName = viewModel.userProfile.displayName,
                            onOpenAlbum = { albumName ->
                                selectedAlbum = albumName
                                currentSection = NavSection.ALBUMS
                            },
                            onOpenArtist = { artistName ->
                                selectedArtist = artistName
                                currentSection = NavSection.ARTISTS
                            }
                        )
                    }

                    NavSection.ALBUMS -> {
                        EditorialAlbumsScreen(
                            allTracks = allTracks,
                            currentTrackTitle = viewModel.trackTitle,
                            isPlaying = isLibraryPlayingVisualsActive,
                            activeAccent = activeAccent,
                            sfProFont = sfProFont,
                            selectedAlbum = selectedAlbum,
                            onSelectAlbum = { selectedAlbum = it },
                            onPlayTrack = { track, list -> viewModel.playTrack(track, list) },
                            onPlayAlbum = { albumTracks ->
                                if (albumTracks.isNotEmpty()) viewModel.playTrack(albumTracks.first(), albumTracks)
                            },
                            onAddToQueue = { track -> viewModel.enqueueAddToQueue(track) },
                            layoutMode = izemSettings.albumLayoutMode,
                            onLayoutModeChange = { izemSettings.updateAlbumLayoutMode(it) },
                            animatedCoverStyle = izemSettings.animatedCoverStyle,
                            naturalOrderFn = { uri -> viewModel.naturalOrderKey(uri) },
                            onMoreOptions = { trackForContextMenu = it }
                        )
                    }

                    NavSection.TRACKS -> {
                        EditorialTracksScreen(
                            tracks = allTracks,
                            currentTrackTitle = viewModel.trackTitle,
                            isPlaying = isLibraryPlayingVisualsActive,
                            currentSortOrder = viewModel.sortOrder,
                            activeAccent = activeAccent,
                            sfProFont = sfProFont,
                            onTrackSelect = { track, list -> viewModel.playTrack(track, list) },
                            onShuffleAll = {
                                if (allTracks.isNotEmpty()) {
                                    smartShuffleEnabled = true
                                    val shuffled = IzemSmartShuffleEngine.buildSmartShuffleQueue(
                                        tracks = allTracks,
                                        recentUris = recentHistoryUris.toSet()
                                    )
                                    viewModel.playTrack(shuffled.first(), shuffled)
                                }
                            },
                            onSortChange = { viewModel.updateSortOrder(it) },
                            onAddToQueue = { track -> viewModel.enqueueAddToQueue(track) },
                            onToggleFavorite = { track ->
                                viewModel.toggleTrackFavorite(track.title)
                                isFavoriteLocal = viewModel.isTrackFavorite(viewModel.trackTitle)
                            },
                            isFavorite = { title -> viewModel.isTrackFavorite(title) },
                            onMoreOptions = { trackForContextMenu = it }
                        )
                    }

                    NavSection.ARTISTS -> {
                        EditorialArtistsScreen(
                            allTracks = allTracks,
                            currentTrackTitle = viewModel.trackTitle,
                            isPlaying = isLibraryPlayingVisualsActive,
                            activeAccent = activeAccent,
                            sfProFont = sfProFont,
                            selectedArtist = selectedArtist,
                            onSelectArtist = { selectedArtist = it },
                            onPlayTrack = { track, list -> viewModel.playTrack(track, list) },
                            onPlayAllArtist = { artistTracks ->
                                if (artistTracks.isNotEmpty()) viewModel.playTrack(artistTracks.first(), artistTracks)
                            },
                            onSelectAlbum = { albumName ->
                                selectedAlbum = albumName
                                currentSection = NavSection.ALBUMS
                            },
                            onAddToQueue = { track -> viewModel.enqueueAddToQueue(track) }
                        )
                    }

                    NavSection.YEARS -> {
                        EditorialYearsScreen(
                            allTracks = allTracks,
                            currentTrackTitle = viewModel.trackTitle,
                            isPlaying = isLibraryPlayingVisualsActive,
                            activeAccent = activeAccent,
                            sfProFont = sfProFont,
                            selectedYear = selectedYear,
                            onSelectYear = { selectedYear = it },
                            onPlayTrack = { track, list -> viewModel.playTrack(track, list) },
                            onPlayYear = { yrTracks ->
                                if (yrTracks.isNotEmpty()) viewModel.playTrack(yrTracks.first(), yrTracks)
                            },
                            onAddToQueue = { track -> viewModel.enqueueAddToQueue(track) },
                            resolveYear = { title, artist, album, yr ->
                                resolveTrackYear(title, artist, album, yr)
                            }
                        )
                    }

                    NavSection.FAVORITES -> {
                        val favTracks = remember(allTracks, isFavoriteLocal, viewModel.playlistSongsMap["Favoritos Izem"]) {
                            allTracks.filter { viewModel.isTrackFavorite(it.title) }
                        }

                        EditorialFavoritesScreen(
                            favoriteTracks = favTracks,
                            currentTrackTitle = viewModel.trackTitle,
                            isPlaying = isLibraryPlayingVisualsActive,
                            activeAccent = activeAccent,
                            sfProFont = sfProFont,
                            onTrackSelect = { track, list -> viewModel.playTrack(track, list) },
                            onPlayAll = {
                                if (favTracks.isNotEmpty()) viewModel.playTrack(favTracks.first(), favTracks)
                            },
                            onShuffleAll = {
                                if (favTracks.isNotEmpty()) {
                                    smartShuffleEnabled = true
                                    val shuffled = IzemSmartShuffleEngine.buildSmartShuffleQueue(
                                        tracks = favTracks,
                                        recentUris = recentHistoryUris.toSet()
                                    )
                                    viewModel.playTrack(shuffled.first(), shuffled)
                                }
                            },
                            onToggleFavorite = { track ->
                                viewModel.toggleTrackFavorite(track.title)
                                isFavoriteLocal = viewModel.isTrackFavorite(viewModel.trackTitle)
                            },
                            onAddToQueue = { track -> viewModel.enqueueAddToQueue(track) },
                            onMoreOptions = { trackForContextMenu = it }
                        )
                    }

                    NavSection.PLAYLISTS -> {
                        EditorialPlaylistsScreen(
                            playlistNames = viewModel.playlistNames.sortedBy { it.lowercase() },
                            playlistSongsMap = viewModel.playlistSongsMap,
                            playlistCoversMap = viewModel.playlistCoversMap,
                            playlistDescriptionsMap = viewModel.playlistDescriptionsMap,
                            playlistTagsMap = viewModel.playlistTagsMap,
                            userHandle = viewModel.userProfile.handle,
                            onUpdatePlaylistDetails = { oldName, newName, desc, tags, coverUri ->
                                viewModel.updatePlaylistDetails(oldName, newName, desc, tags, coverUri)
                            },
                            onSaveCuratedPlaylist = { name, desc, tags, coverUri, tracks ->
                                viewModel.createCustomCuratedPlaylist(name, desc, tags, coverUri, tracks)
                            },
                            onAddTracksBatchToPlaylist = { pName, tracks ->
                                viewModel.addTracksBatchToPlaylist(pName, tracks)
                            },
                            allTracks = allTracks,
                            currentTrackTitle = viewModel.trackTitle,
                            isPlaying = isLibraryPlayingVisualsActive,
                            activeAccent = activeAccent,
                            sfProFont = sfProFont,
                            selectedPlaylist = selectedPlaylist,
                            onSelectPlaylist = { selectedPlaylist = it },
                            onCreateNewPlaylist = { showNewPlaylistDialog = true },
                            onDeletePlaylist = { pName -> viewModel.deletePlaylist(pName) },
                            onSetPlaylistCover = { pName, uriStr -> viewModel.setPlaylistCustomCover(pName, uriStr) },
                            onMoveTrackInPlaylist = { pName, from, to -> viewModel.movePlaylistTrack(pName, from, to) },
                            groqApiKey = izemSettings.groqApiKey,
                            onSaveGroqApiKey = { izemSettings.updateGroqApiKey(it) },
                            onCreatePlaylistWithTracks = { name, list -> viewModel.createPlaylistWithTracks(name, list) },
                            onPlayTrack = { track, list -> viewModel.playTrack(track, list) },
                            onPlayPlaylist = { pTracks ->
                                if (pTracks.isNotEmpty()) viewModel.playTrack(pTracks.first(), pTracks)
                            },
                            onRemoveFromPlaylist = { pName, trackTitle ->
                                viewModel.removeTrackFromPlaylist(pName, trackTitle)
                            },
                            onAddToQueue = { track -> viewModel.enqueueAddToQueue(track) }
                        )
                    }

                    NavSection.QUEUE -> {
                        EditorialQueueScreen(
                            currentTrack = currentTrackObj,
                            upcomingTracks = viewModel.upcomingQueueTracks,
                            manualUpNextCount = viewModel.manualUpNextCount,
                            gaplessEnabled = viewModel.gaplessEnabled,
                            sleepTimerState = viewModel.sleepTimerState,
                            isPlaying = isLibraryPlayingVisualsActive,
                            activeAccent = activeAccent,
                            sfProFont = sfProFont,
                            onPlayUpcoming = { track -> viewModel.playTrack(track) },
                            onMoveUpcoming = { from, to -> viewModel.moveUpcomingQueueItem(from, to) },
                            onRemoveUpcoming = { idx -> viewModel.removeUpcomingQueueItem(idx) },
                            onClearManualQueue = { viewModel.clearManualUpNext() },
                            onOpenFullPlayer = { showFullPlayer = true }
                        )
                    }

                    NavSection.SETTINGS -> {
                        EditorialSettingsScreen(
                            settings = izemSettings,
                            allTracks = allTracks,
                            omittedTracks = viewModel.omittedTracks,
                            wrappedEnabled = viewModel.wrappedEnabled,
                            onSetWrappedEnabled = { en, del -> viewModel.setWrappedTrackingEnabled(en, del) },
                            onClearOmittedLog = { viewModel.clearOmittedLog() },
                            currentSpeed = viewModel.playbackSpeed,
                            currentPitch = viewModel.playbackPitch,
                            onSpeedChange = { viewModel.setSpeedMetric(it) },
                            onPitchChange = { viewModel.setPitchMetric(it) },
                            onResetSpeedPitch = { viewModel.resetSpeedAndPitch() },
                            onClearLyricsCache = { viewModel.clearLyricsCache() },
                            onCrossfadeChange = { viewModel.updateCrossfadeSeconds(it) },
                            djStyle = viewModel.djStyle,
                            onDjStyleChange = { viewModel.updateDjStyle(it) },
                            onLoadDemoTracks = { viewModel.loadDemoTracks() },
                            onGaplessChange = { viewModel.updateGaplessEnabled(it) },
                            replayGainMode = viewModel.replayGainMode,
                            activeReplayGainDb = viewModel.activeReplayGainDb,
                            onReplayGainModeChange = { viewModel.updateReplayGainMode(it) },
                            onReplayGainChange = { viewModel.updateReplayGain(it) },
                            onVinylWarmthChange = { viewModel.updateVinylWarmth(it) },
                            onOpenWrappedStory = { showWrappedStoryScreen = true },
                            onOpenAudioProfiles = { showAudioProfilesSheet = true },
                            activeAudioProfileLabel = "${viewModel.activeSoundProfileName()} · ${viewModel.activeOutputRoute.shortBadge}",
                            userProfile = viewModel.userProfile,
                            onUpdateUserProfile = { name, handle, bio, quote, avatarUri ->
                                viewModel.updateUserProfile(name, handle, bio, quote, avatarUri)
                            },
                            onBuildJsonPreview = { viewModel.buildLivePersonalJsonPreview() },
                            onOpenFolderPicker = onOpenFolderPicker,
                            onRescanLibrary = { viewModel.purgeJunkAndRescan() },
                            onEnrichMetadataOnline = { onProg -> viewModel.enrichMissingMetadataOnline(onProg) },
                            selectedMusicRootPath = viewModel.selectedMusicRootPath,
                            suggestedMusicPaths = remember(viewModel.selectedMusicRootPath) {
                                viewModel.getSuggestedMusicPaths()
                            },
                            onSelectMusicRootPath = { viewModel.setCustomMusicRootPath(it) },
                            onBuildBackupPreview = { sel -> viewModel.buildBackupPreview(sel) },
                            onExportBackup = { uri, sel -> viewModel.exportBackupToUri(uri, sel) },
                            onExportBitChordBackup = { uri, sel -> viewModel.exportBitChordBackupToUri(uri, sel) },
                            onValidateBackup = { uri -> viewModel.validateBackupUri(uri) },
                            onApplyBackupImport = { sum, strat ->
                                val ok = viewModel.applyBackupImport(sum, strat)
                                if (ok) {
                                    izemSettings.reloadFromPrefs()
                                }
                                ok
                            },
                            activeAccent = activeAccent,
                            sfProFont = sfProFont,
                            allowBackHandler = !canInterceptBack
                        )
                    }
                }
            }
            } // End recorded base canvas

            // 3. Floating Liquid Glass Mini-Player (beneath dimming shield & expanded nav rail)
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .fillMaxWidth()
            ) {
                if (viewModel.trackTitle.isNotEmpty() && !showFullPlayer) {
                    val miniPlayerHighlight = rememberInteractiveHighlight()
                    val miniPlayerShape = remember { ContinuousSquircle(24.dp) }
                    val miniPlayerCaps = LocalIzemGlassCapabilities.current
                    val needsExternalShadow = !miniPlayerCaps.renderEffectSupported ||
                        miniPlayerCaps.effectiveProfile == IzemPerformanceProfile.ECO
                    val miniArtUri = rememberResolvedAlbumArt(
                        albumArtUrl = viewModel.trackAlbumArt,
                        trackUri = currentTrackObj?.uri
                    )
                    val cleanMiniTitle = remember(viewModel.trackTitle, viewModel.trackArtist) {
                        cleanMiniPlayerTitle(viewModel.trackTitle, viewModel.trackArtist)
                    }

                    Box(
                        modifier = Modifier
                            .padding(
                                start = 66.dp,
                                end = 14.dp,
                                bottom = 10.dp
                            )
                            .fillMaxWidth()
                            .then(if (isSidebarExpanded) Modifier.blur(10.dp) else Modifier)
                            .then(
                                if (needsExternalShadow) {
                                    Modifier.shadow(
                                        elevation = if (colors.isDark) 24.dp else 14.dp,
                                        shape = miniPlayerShape,
                                        spotColor = colors.glassShadow
                                    )
                                } else {
                                    Modifier
                                }
                            )
                            .adaptiveLiquidGlass(
                                cornerRadius = 24.dp,
                                topAlpha = 0.30f * izemSettings.glassOpacityMultiplier,
                                bottomAlpha = 0.14f,
                                borderAlpha = 0.56f,
                                tintColor = colors.oakMid,
                                interactiveHighlight = miniPlayerHighlight,
                                enableElasticPhysics = izemSettings.appleSpringPhysics,
                                maxDragDp = 4f,
                                backdrop = appBackdrop
                            )
                            .clickable { showFullPlayer = true }
                            .padding(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // Thumbnail sleeve + subtle peeking mini vinyl edge
                            Box(
                                modifier = Modifier
                                    .width(44.dp)
                                    .height(40.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(32.dp)
                                        .align(Alignment.CenterEnd)
                                        .clip(CircleShape)
                                        .background(Color(0xFF14151A))
                                        .border(0.6.dp, Color.White.copy(alpha = 0.25f), CircleShape)
                                )
                                Box(
                                    modifier = Modifier
                                        .size(38.dp)
                                        .align(Alignment.CenterStart)
                                        .clip(ContinuousSquircle(10.dp))
                                        .background(colors.surfaceElevated),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (miniArtUri != null) {
                                        AsyncImage(
                                            model = miniArtUri,
                                            contentDescription = null,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    } else {
                                        IzemLogoBadge(size = 34.dp, accentColor = colors.oakMid)
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.width(10.dp))

                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = cleanMiniTitle,
                                    color = colors.textPrimary,
                                    fontFamily = sfProFont,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 13.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = viewModel.trackArtist.ifBlank { "Artista desconocido" },
                                    color = colors.textSecondary,
                                    fontFamily = sfProFont,
                                    fontSize = 11.5.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }

                            Spacer(modifier = Modifier.width(8.dp))

                            LiquidGlassButton(
                                onClick = { viewModel.togglePlayPause() },
                                modifier = Modifier.size(44.dp),
                                cornerRadius = 22.dp,
                                tintColor = colors.oakLight,
                                topAlpha = 0.26f,
                                borderAlpha = 0.44f
                            ) {
                                Icon(
                                    imageVector = if (viewModel.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                    contentDescription = stringResource(R.string.common_play_pause),
                                    tint = colors.textPrimary,
                                    modifier = Modifier.size(22.dp)
                                )
                            }

                            Spacer(modifier = Modifier.width(8.dp))

                            LiquidGlassButton(
                                onClick = { triggerSmartNext() },
                                modifier = Modifier.size(44.dp),
                                cornerRadius = 22.dp,
                                tintColor = colors.oakLight,
                                topAlpha = 0.26f,
                                borderAlpha = 0.44f
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.SkipNext,
                                    contentDescription = stringResource(R.string.action_next),
                                    tint = colors.textPrimary,
                                    modifier = Modifier.size(21.dp)
                                )
                            }
                        }
                    }
                }
            }

            // 4. Dimming Shield when Rail is Expanded
            if (isSidebarExpanded) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = libraryShieldAlpha))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) { isSidebarExpanded = false }
                )
            }

            // 5. Floating Lateral Navigation Rail (Liquid Glass, Portrait & Landscape)
            Box(
                modifier = Modifier
                    .align(Alignment.CenterStart)
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(start = 4.dp)
            ) {
                EditorialNavRail(
                    currentSection = currentSection,
                    onSectionSelected = { section ->
                        currentSection = section
                        selectedArtist = null
                        selectedAlbum = null
                        selectedYear = null
                        selectedPlaylist = null
                        isSidebarExpanded = false
                    },
                    isExpanded = isSidebarExpanded,
                    onToggleExpanded = { isSidebarExpanded = !isSidebarExpanded },
                    activeAccent = activeAccent,
                    sfProFont = sfProFont,
                    isPlaying = isLibraryPlayingVisualsActive,
                    appearanceMode = izemSettings.appearanceMode,
                    onCycleAppearance = cycleAppearanceMode,
                    onOpenSearch = {
                        isSidebarExpanded = false
                        showSearchOverlay = true
                    }
                )
            }

            // 6. Full-Screen Reconstructed Open Turntable & Classic Player
            AnimatedVisibility(
                visible = showFullPlayer,
                enter = slideInVertically(
                    initialOffsetY = { it },
                    animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)
                ) + fadeIn(),
                exit = slideOutVertically(targetOffsetY = { it }) + fadeOut()
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(colors.background)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {}
                ) {
                    val canUseWide3d = configuration.screenWidthDp >= 560
                    val isLandscapePlayer = configuration.orientation == Configuration.ORIENTATION_LANDSCAPE ||
                        (manualTurntableOrientation == TurntableLayoutMode.HORIZONTAL && canUseWide3d)
                    val isImmersive3dActive = (showTurntableMode || configuration.orientation == Configuration.ORIENTATION_LANDSCAPE) &&
                        isLandscapePlayer
                    val playerBackdrop = rememberLayerBackdrop {
                        drawRect(colors.background)
                        drawContent()
                    }
                    val isFullBleedTurntable = showTurntableMode || configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .blur(playerBlurRadius)
                    ) {
                        if (!isImmersive3dActive && !isFullBleedTurntable) {
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .layerBackdrop(playerBackdrop)
                            ) {
                                if (preBlurredLibraryCover != null) {
                                    Image(
                                        bitmap = preBlurredLibraryCover,
                                        contentDescription = null,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .graphicsLayer { alpha = if (colors.isDark) 0.34f else 0.18f }
                                    )
                                }

                                Box(
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .background(
                                            Brush.verticalGradient(
                                                if (colors.isDark) {
                                                    listOf(
                                                        activeDeepAtmosphere.copy(alpha = 0.92f),
                                                        Color(0xFF0E1015).copy(alpha = 0.90f),
                                                        Color(0xFF0A0C10)
                                                    )
                                                } else {
                                                    listOf(
                                                        activeAccent.copy(alpha = 0.10f),
                                                        colors.background.copy(alpha = 0.92f),
                                                        colors.background
                                                    )
                                                }
                                            )
                                        )
                                )
                            }
                        }

                        if (isFullBleedTurntable) {
                            val activeList = if (viewModel.currentQueue.isNotEmpty()) viewModel.currentQueue else allTracks
                            val currentIndex = currentTrackObj?.uri?.let { curUri ->
                                activeList.indexOfFirst { it.uri == curUri }.takeIf { it >= 0 }
                            } ?: activeList.indexOfFirst { it.title == viewModel.trackTitle }
                            val previousTrack = if (currentIndex > 0) activeList.getOrNull(currentIndex - 1) else activeList.lastOrNull()
                            val upcomingQueueDisplay = remember(viewModel.upcomingQueueTracks) {
                                viewModel.upcomingQueueTracks.take(4)
                            }
                            val nextTrack = upcomingQueueDisplay.firstOrNull()
                                ?: if (currentIndex >= 0 && currentIndex + 1 < activeList.size) activeList.getOrNull(currentIndex + 1)
                                else activeList.firstOrNull()

                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .layerBackdrop(playerBackdrop)
                            ) {
                                RealTurntablePlayer(
                                    albumArtUrl = viewModel.trackAlbumArt,
                                    trackUri = currentTrackObj?.uri,
                                    trackTitle = viewModel.trackTitle,
                                    trackArtist = viewModel.trackArtist,
                                    trackAlbum = viewModel.trackAlbum,
                                    trackFormat = viewModel.trackFormat,
                                    isPlaying = viewModel.isPlaying,
                                    positionProvider = { viewModel.currentPosition },
                                    durationProvider = { viewModel.totalDuration },
                                    isVisible = showFullPlayer,
                                    accentColor = activeAccent,
                                    secondaryColor = nuvioPalette.secondaryTint,
                                    isFavorite = isFavoriteLocal,
                                    onTogglePlay = { viewModel.togglePlayPause() },
                                    onToggleFavorite = {
                                        isFavoriteLocal = viewModel.toggleTrackFavorite(viewModel.trackTitle)
                                    },
                                    onSeekTo = { newProg -> viewModel.seekTo(newProg) },
                                    onToggleLyrics = { showCornerLyricsOverlay = !showCornerLyricsOverlay },
                                    onToggleQueue = {
                                        currentSection = NavSection.QUEUE
                                        showFullPlayer = false
                                    },
                                    onPreviousTrack = { viewModel.playPrevious() },
                                    onNextTrack = { triggerSmartNext() },
                                    previousAlbumArtUrl = previousTrack?.albumArtPath,
                                    nextAlbumArtUrl = nextTrack?.albumArtPath,
                                    layoutMode = manualTurntableOrientation,
                                    showLyricsSplitInDuo = showCornerLyricsOverlay,
                                    lyricsContent = {
                                        AuraSyncLyricsView(
                                            track = currentTrackObj,
                                            positionProvider = { viewModel.currentPosition },
                                            durationProvider = { viewModel.totalDuration },
                                            positionSampledAtMsProvider = { viewModel.positionSampledAtMs },
                                            discontinuityProvider = { viewModel.positionDiscontinuity },
                                            isPlaying = viewModel.isPlaying,
                                            isVisible = showFullPlayer && showCornerLyricsOverlay,
                                            overBlurredCover = true,
                                            accentColor = activeAccent,
                                            musixmatchEnabled = izemSettings.musixmatchSyncEnabled,
                                            sfProFont = sfProFont,
                                            lyricsOffsetMs = viewModel.lyricsOffsetMs,
                                            playbackSpeed = viewModel.playbackSpeed,
                                            onAdjustOffsetMs = { viewModel.adjustLyricsOffset(it) },
                                            onResetOffset = { viewModel.resetLyricsOffset() },
                                            onSeekToMs = { targetMs ->
                                                val dur = viewModel.totalDuration
                                                if (dur > 0) {
                                                    viewModel.seekTo(targetMs.toFloat() / dur)
                                                }
                                            },
                                            onClose = { showCornerLyricsOverlay = false },
                                            onOpenScreenshotStudio = { lines, idx ->
                                                screenshotInitialLines = lines
                                                screenshotInitialIndex = idx
                                                showScreenshotStudioSheet = true
                                            },
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    },
                                    currentTrack = currentTrackObj,
                                    upcomingQueue = upcomingQueueDisplay,
                                    trackYear = currentTrackYear,
                                    trackBitDepth = viewModel.currentBitDepth,
                                    trackSampleRateHz = viewModel.currentSampleRate,
                                    isShuffleEnabled = smartShuffleEnabled,
                                    isRepeatOne = viewModel.isRepeatOne,
                                    onToggleShuffle = { smartShuffleEnabled = !smartShuffleEnabled },
                                    onToggleRepeat = { viewModel.toggleRepeatOne() },
                                    onPlayQueueTrack = { chosen -> viewModel.playTrack(chosen, activeList) },
                                    onNavigateSection = { sec ->
                                        currentSection = sec
                                        showFullPlayer = false
                                    },
                                    warmLampMode = izemSettings.warmLampMode,
                                    lampIntensity = izemSettings.warmLampIntensity,
                                    rainAmbienceEnabled = izemSettings.rainAmbienceEnabled,
                                    sleepFadeProgress = viewModel.sleepTimerState.fadeProgress,
                                    onInspectEaselCover = { showSleeveBookletSheet = true },
                                    onCaptureSnapshot = {
                                        screenshotInitialLines = emptyList()
                                        screenshotInitialIndex = -1
                                        showScreenshotStudioSheet = true
                                    },
                                    onOpenCastToTv = { showCastToTvSheet = true },
                                    onMinimize = { showFullPlayer = false },
                                    onSwitchToCoverMode = { showTurntableMode = false },
                                    fontFamily = sfProFont,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }

                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .statusBarsPadding()
                                .navigationBarsPadding()
                                .padding(horizontal = if (isFullBleedTurntable) 12.dp else 22.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            if (!isImmersive3dActive) {
                            // Streamlined Apple Player Top Chrome
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 8.dp, bottom = 6.dp, start = 4.dp, end = 4.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(CircleShape)
                                        .background(if (isFullBleedTurntable) Color(0x9E140E09) else colors.surface)
                                        .border(0.75.dp, if (isFullBleedTurntable) Color(0x42FFDFBA) else colors.divider, CircleShape)
                                        .clickable { showFullPlayer = false },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.KeyboardArrowDown,
                                        contentDescription = stringResource(R.string.player_minimize),
                                        tint = if (isFullBleedTurntable) Color(0xFFFFF6EA) else colors.textPrimary,
                                        modifier = Modifier.size(22.dp)
                                    )
                                }

                                // Unified Segmented Mode Switch: Tocadiscos | Portada (más aire y tipografía limpia)
                                Row(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(if (isFullBleedTurntable) Color(0x8A140E09) else colors.surface)
                                        .padding(3.dp),
                                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .background(if (showTurntableMode) colors.oakLight else Color.Transparent)
                                            .clickable { showTurntableMode = true }
                                            .padding(horizontal = 13.dp, vertical = 6.dp)
                                    ) {
                                        Text(
                                            text = izemStr(R.string.player_mode_turntable),
                                            color = if (showTurntableMode) Color(0xFF1A1713) else if (isFullBleedTurntable) Color(0xFFE7D3BA) else colors.textSecondary,
                                            fontFamily = FontFamily.SansSerif,
                                            fontSize = 12.sp,
                                            letterSpacing = 0.sp,
                                            fontWeight = if (showTurntableMode) FontWeight.Bold else FontWeight.Medium,
                                            maxLines = 1
                                        )
                                    }

                                    Box(
                                        modifier = Modifier
                                            .clip(CircleShape)
                                            .background(if (!showTurntableMode) colors.oakLight else Color.Transparent)
                                            .clickable { showTurntableMode = false }
                                            .padding(horizontal = 13.dp, vertical = 6.dp)
                                    ) {
                                        Text(
                                            text = izemStr(R.string.player_mode_cover),
                                            color = if (!showTurntableMode) Color(0xFF1A1713) else if (isFullBleedTurntable) Color(0xFFE7D3BA) else colors.textSecondary,
                                            fontFamily = FontFamily.SansSerif,
                                            fontSize = 12.sp,
                                            letterSpacing = 0.sp,
                                            fontWeight = if (!showTurntableMode) FontWeight.Bold else FontWeight.Medium,
                                            maxLines = 1
                                        )
                                    }
                                }

                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    if (showTurntableMode && (canUseWide3d || configuration.orientation == Configuration.ORIENTATION_LANDSCAPE)) {
                                        Box(
                                            modifier = Modifier
                                                .size(34.dp)
                                                .clip(CircleShape)
                                                .background(
                                                    if (manualTurntableOrientation == TurntableLayoutMode.HORIZONTAL) colors.oakLight
                                                    else Color(0x9E140E09)
                                                )
                                                .border(0.75.dp, Color(0x42FFDFBA), CircleShape)
                                                .clickable {
                                                    manualTurntableOrientation =
                                                        if (manualTurntableOrientation == TurntableLayoutMode.HORIZONTAL) {
                                                            TurntableLayoutMode.VERTICAL
                                                        } else {
                                                            TurntableLayoutMode.HORIZONTAL
                                                        }
                                                },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = if (manualTurntableOrientation == TurntableLayoutMode.HORIZONTAL) {
                                                    Icons.AutoMirrored.Rounded.ViewSidebar
                                                } else {
                                                    Icons.Rounded.Splitscreen
                                                },
                                                contentDescription = stringResource(R.string.player_switch_clamshell_cd),
                                                tint = if (manualTurntableOrientation == TurntableLayoutMode.HORIZONTAL) {
                                                    Color(0xFF1A1713)
                                                } else {
                                                    Color(0xFFFFF6EA)
                                                },
                                                modifier = Modifier.size(17.dp)
                                            )
                                        }
                                    }

                                    val isCozyAnyActive = izemSettings.warmLampMode ||
                                        izemSettings.rainAmbienceEnabled ||
                                        izemSettings.vinylCrackleEnabled
                                    Box(
                                        modifier = Modifier
                                            .size(34.dp)
                                            .clip(CircleShape)
                                            .background(
                                                if (isCozyAnyActive) Color(0xFFE8A252).copy(alpha = 0.28f)
                                                else if (isFullBleedTurntable) Color(0x9E140E09) else colors.surface
                                            )
                                            .border(
                                                0.75.dp,
                                                if (isCozyAnyActive) Color(0xFFE8A252).copy(alpha = 0.65f) else if (isFullBleedTurntable) Color(0x42FFDFBA) else colors.divider,
                                                CircleShape
                                            )
                                            .clickable {
                                                IzemHaptics.tick(context)
                                                showCozyAtmosphereSheet = true
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Lightbulb,
                                            contentDescription = stringResource(R.string.player_warm_atmosphere),
                                            tint = if (isCozyAnyActive) Color(0xFFF5C37F) else if (isFullBleedTurntable) Color(0xFFFFF6EA) else colors.textPrimary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }

                                    Box(
                                        modifier = Modifier
                                            .size(34.dp)
                                            .clip(CircleShape)
                                            .background(if (isFullBleedTurntable) Color(0x9E140E09) else colors.surface)
                                            .border(0.75.dp, if (isFullBleedTurntable) Color(0x42FFDFBA) else colors.divider, CircleShape)
                                            .clickable { showQuickToolsPanel = !showQuickToolsPanel },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.MoreHoriz,
                                            contentDescription = stringResource(R.string.player_quick_tools),
                                            tint = if (showQuickToolsPanel) colors.accentText else if (isFullBleedTurntable) Color(0xFFFFF6EA) else colors.textPrimary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }

                                    Box(
                                        modifier = Modifier
                                            .size(34.dp)
                                            .clip(CircleShape)
                                            .background(if (isFullBleedTurntable) Color(0x9E140E09) else colors.surface)
                                            .border(0.75.dp, if (isFullBleedTurntable) Color(0x42FFDFBA) else colors.divider, CircleShape)
                                            .clickable { showControlSheet = true },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Tune,
                                            contentDescription = stringResource(R.string.player_sound_settings),
                                            tint = if (isFullBleedTurntable) Color(0xFFFFF6EA) else colors.textPrimary,
                                            modifier = Modifier.size(18.dp)
                                        )
                                    }
                                }
                            }
                            } // end if (!isImmersive3dActive)

                            val djMixState by viewModel.djMixState.collectAsState()
                            if (djMixState.isMixing) {
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 6.dp, vertical = 4.dp)
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(colors.surfaceElevated)
                                        .border(0.75.dp, activeAccent.copy(alpha = 0.55f), RoundedCornerShape(16.dp))
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalArrangement = Arrangement.spacedBy(5.dp)
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.GraphicEq,
                                            contentDescription = null,
                                            tint = colors.accentText,
                                            modifier = Modifier.size(14.dp)
                                        )
                                        val bpmTag = when {
                                            djMixState.beatMatched && djMixState.outgoingBpm > 0f && djMixState.incomingBpm > 0f ->
                                                " · ${djMixState.outgoingBpm.toInt()}⇄${djMixState.incomingBpm.toInt()} BPM"
                                            djMixState.incomingCueMs > 250L -> " · Cue"
                                            else -> ""
                                        }
                                        Text(
                                            text = "DJ ${djMixState.style.label}$bpmTag: ${djMixState.outgoingTitle} → ${djMixState.incomingTitle}",
                                            color = colors.textPrimary,
                                            fontFamily = sfProFont,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Text(
                                            text = "${(djMixState.progress * 100).toInt()}%",
                                            color = colors.accentText,
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 11.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }

                                    // Dual-deck waveform crossfade meter inspired by BitChord MixWaveform
                                    val barCount = 28
                                    val outBars = djMixState.outgoingBars
                                    val inBars = djMixState.incomingBars
                                    Canvas(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(18.dp)
                                    ) {
                                        val spacing = 2.dp.toPx()
                                        val barW = ((size.width - spacing * (barCount - 1)) / barCount).coerceAtLeast(2f)
                                        val midIdx = (djMixState.progress * barCount).toInt().coerceIn(0, barCount)
                                        for (i in 0 until barCount) {
                                            val outAmp = outBars.getOrElse(i) { 0.35f + 0.35f * kotlin.math.sin(i * 0.6f).let { kotlin.math.abs(it) } }
                                            val inAmp = inBars.getOrElse(i) { 0.32f + 0.38f * kotlin.math.cos(i * 0.5f).let { kotlin.math.abs(it) } }
                                            val isIncomingZone = i < midIdx
                                            val amp = if (isIncomingZone) inAmp else outAmp
                                            val h = (amp * size.height).coerceIn(3f, size.height.coerceAtLeast(3f))
                                            val x = i * (barW + spacing)
                                            val y = (size.height - h) / 2f
                                            val barColor = if (isIncomingZone) {
                                                activeAccent.copy(alpha = 0.92f)
                                            } else {
                                                colors.textMuted.copy(alpha = (1f - djMixState.progress * 0.6f).coerceIn(0.25f, 0.85f))
                                            }
                                            drawRoundRect(
                                                color = barColor,
                                                topLeft = Offset(x, y),
                                                size = androidx.compose.ui.geometry.Size(barW, h),
                                                cornerRadius = androidx.compose.ui.geometry.CornerRadius(barW / 2f, barW / 2f)
                                            )
                                        }
                                        val cursorX = (djMixState.progress.coerceIn(0f, 1f) * size.width)
                                        drawLine(
                                            color = colors.accentText,
                                            start = Offset(cursorX, 0f),
                                            end = Offset(cursorX, size.height),
                                            strokeWidth = 1.5.dp.toPx()
                                        )
                                    }

                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        val lpText = if (djMixState.outgoingLowPassHz >= 18_500f) "Full" else "${djMixState.outgoingLowPassHz.toInt()} Hz"
                                        val hpText = if (djMixState.incomingHighPassHz <= 26f) "Full" else "${djMixState.incomingHighPassHz.toInt()} Hz"
                                        Text(
                                            text = stringResource(R.string.player_dj_lpf_hpf, lpText, hpText),
                                            color = colors.textSecondary,
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 9.5.sp
                                        )
                                        Text(
                                            text = "Headroom ${(djMixState.headroomTrim * 100).toInt()}%",
                                            color = colors.textSecondary,
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 9.5.sp
                                        )
                                    }
                                }
                            }

                            if (isImmersive3dActive) {
                                Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                                    Row(
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(top = 4.dp, end = 6.dp),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(34.dp)
                                                .clip(CircleShape)
                                                .background(Color(0x9E140E09))
                                                .border(0.75.dp, Color(0x42FFDFBA), CircleShape)
                                                .clickable { showControlSheet = true },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(Icons.Rounded.Tune, "Ajustes de sonido", tint = Color(0xFFFFF6EA), modifier = Modifier.size(17.dp))
                                        }
                                        Box(
                                            modifier = Modifier
                                                .size(34.dp)
                                                .clip(CircleShape)
                                                .background(Color(0x9E140E09))
                                                .border(0.75.dp, Color(0x42FFDFBA), CircleShape)
                                                .clickable {
                                                    if (manualTurntableOrientation == TurntableLayoutMode.HORIZONTAL &&
                                                        configuration.orientation != Configuration.ORIENTATION_LANDSCAPE
                                                    ) {
                                                        manualTurntableOrientation = TurntableLayoutMode.AUTO
                                                    } else {
                                                        showFullPlayer = false
                                                    }
                                                },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(Icons.Rounded.KeyboardArrowDown, "Minimizar", tint = Color(0xFFFFF6EA), modifier = Modifier.size(20.dp))
                                        }
                                    }
                                }
                            } else if (!isFullBleedTurntable) {
                                // Clean Editorial Classic Cover Player (Warm Ivory / Deep Obsidian Adaptive)
                                Spacer(modifier = Modifier.weight(0.22f))

                                val classicMetaLine = remember(
                                    viewModel.trackArtist,
                                    viewModel.trackAlbum,
                                    currentTrackYear,
                                    viewModel.trackFormat
                                ) {
                                    formatCoverMetaLine(
                                        artist = viewModel.trackArtist,
                                        album = viewModel.trackAlbum,
                                        year = currentTrackYear,
                                        format = viewModel.trackFormat
                                    )
                                }
                                CleanCoverMetaStrip(
                                    metaText = classicMetaLine,
                                    inkColor = colors.textSecondary,
                                    surfaceColor = colors.surface.copy(alpha = if (colors.isDark) 0.48f else 0.72f),
                                    borderColor = colors.divider,
                                    fontFamily = sfProFont,
                                    modifier = Modifier.padding(bottom = 10.dp)
                                )

                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .weight(2.2f, fill = false),
                                    contentAlignment = Alignment.Center
                                ) {
                                    var isCoverPressed by remember { mutableStateOf(false) }
                                    val coverScale by animateFloatAsState(
                                        targetValue = if (isCoverPressed) 0.96f else 1f,
                                        animationSpec = spring(
                                            dampingRatio = Spring.DampingRatioLowBouncy,
                                            stiffness = Spring.StiffnessMedium
                                        ),
                                        label = "ClassicCoverSpring"
                                    )
                                    val classicAlbumArt = rememberResolvedAlbumArt(
                                        albumArtUrl = viewModel.trackAlbumArt,
                                        trackUri = currentTrackObj?.uri
                                    )
                                    val classicBlurredArt = rememberPreBlurredCoverBitmap(
                                        albumArtUri = if (showCornerLyricsOverlay) classicAlbumArt else null,
                                        targetSizePx = 210,
                                        blurRadius = 22
                                    )

                                    Box(
                                        modifier = Modifier
                                            .then(
                                                if (showCornerLyricsOverlay) Modifier.fillMaxSize()
                                                else Modifier
                                                    .sizeIn(maxWidth = 274.dp, maxHeight = 274.dp)
                                                    .fillMaxWidth(0.76f)
                                                    .aspectRatio(1f)
                                            )
                                            .graphicsLayer {
                                                scaleX = coverScale
                                                scaleY = coverScale
                                            }
                                            .shadow(
                                                elevation = if (colors.isDark) 28.dp else 18.dp,
                                                shape = ContinuousSquircle(24.dp),
                                                spotColor = Color.Black.copy(alpha = 0.40f)
                                            )
                                            .clip(ContinuousSquircle(24.dp))
                                            .background(colors.surfaceElevated)
                                            .border(0.9.dp, colors.oakBorder, ContinuousSquircle(24.dp))
                                            .then(
                                                if (!showCornerLyricsOverlay) {
                                                    Modifier.pointerInput(Unit) {
                                                        detectTapGestures(
                                                            onPress = {
                                                                isCoverPressed = true
                                                                tryAwaitRelease()
                                                                isCoverPressed = false
                                                            },
                                                            onTap = {
                                                                IzemHaptics.tick(context)
                                                                showCornerLyricsOverlay = true
                                                            }
                                                        )
                                                    }
                                                } else Modifier
                                            ),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (!showCornerLyricsOverlay) {
                                            IzemAnimatedAlbumCover(
                                                artworkModel = classicAlbumArt,
                                                contentDescription = viewModel.trackTitle,
                                                isPlaying = viewModel.isPlaying,
                                                isVisible = showFullPlayer && !showTurntableMode,
                                                style = izemSettings.animatedCoverStyle,
                                                accentColor = activeAccent,
                                                cornerRadius = 24.dp,
                                                showBookletHint = true,
                                                onOpenBooklet = { showSleeveBookletSheet = true },
                                                modifier = Modifier.fillMaxSize()
                                            )
                                        } else {
                                            Crossfade(
                                                targetState = classicAlbumArt,
                                                animationSpec = tween(durationMillis = 420),
                                                label = "ClassicCoverCrossfade"
                                            ) { resolvedModel ->
                                                if (resolvedModel != null) {
                                                    AsyncImage(
                                                        model = resolvedModel,
                                                        contentDescription = viewModel.trackTitle,
                                                        contentScale = ContentScale.Crop,
                                                        modifier = Modifier.fillMaxSize()
                                                    )
                                                } else {
                                                    Box(
                                                        modifier = Modifier.fillMaxSize(),
                                                        contentAlignment = Alignment.Center
                                                    ) {
                                                        Icon(
                                                            imageVector = Icons.Rounded.MusicNote,
                                                            contentDescription = null,
                                                            tint = colors.oakGrain,
                                                            modifier = Modifier.size(72.dp)
                                                        )
                                                    }
                                                }
                                            }
                                        }

                                        androidx.compose.animation.AnimatedVisibility(
                                            visible = showCornerLyricsOverlay,
                                            enter = fadeIn(tween(240)),
                                            exit = fadeOut(tween(180)),
                                            modifier = Modifier.fillMaxSize()
                                        ) {
                                            Box(modifier = Modifier.fillMaxSize()) {
                                                if (classicBlurredArt != null) {
                                                    Image(
                                                        bitmap = classicBlurredArt,
                                                        contentDescription = null,
                                                        contentScale = ContentScale.Crop,
                                                        modifier = Modifier
                                                            .fillMaxSize()
                                                            .graphicsLayer {
                                                                scaleX = 1.12f
                                                                scaleY = 1.12f
                                                            }
                                                    )
                                                } else {
                                                    Box(
                                                        modifier = Modifier
                                                            .fillMaxSize()
                                                            .background(
                                                                Brush.verticalGradient(
                                                                    listOf(activeAccent.copy(alpha = 0.45f), Color(0xFF12100E))
                                                                )
                                                            )
                                                    )
                                                }
                                                Box(
                                                    modifier = Modifier
                                                        .fillMaxSize()
                                                        .background(
                                                            Brush.verticalGradient(
                                                                listOf(
                                                                    Color(0xFF0C0A08).copy(alpha = 0.56f),
                                                                    Color(0xFF100E0C).copy(alpha = 0.46f),
                                                                    Color(0xFF0A0908).copy(alpha = 0.64f)
                                                                )
                                                            )
                                                        )
                                                )
                                                AuraSyncLyricsView(
                                                    track = currentTrackObj,
                                                    positionProvider = { viewModel.currentPosition },
                                                    durationProvider = { viewModel.totalDuration },
                                                    positionSampledAtMsProvider = { viewModel.positionSampledAtMs },
                                                    discontinuityProvider = { viewModel.positionDiscontinuity },
                                                    isPlaying = viewModel.isPlaying,
                                                    isVisible = showFullPlayer && showCornerLyricsOverlay,
                                                    overBlurredCover = true,
                                                    accentColor = activeAccent,
                                                    musixmatchEnabled = izemSettings.musixmatchSyncEnabled,
                                                    sfProFont = sfProFont,
                                                    lyricsOffsetMs = viewModel.lyricsOffsetMs,
                                                    playbackSpeed = viewModel.playbackSpeed,
                                                    onAdjustOffsetMs = { viewModel.adjustLyricsOffset(it) },
                                                    onResetOffset = { viewModel.resetLyricsOffset() },
                                                    onSeekToMs = { targetMs ->
                                                        val dur = viewModel.totalDuration
                                                        if (dur > 0) {
                                                            viewModel.seekTo(targetMs.toFloat() / dur)
                                                        }
                                                    },
                                                    onClose = { showCornerLyricsOverlay = false },
                                                    onOpenScreenshotStudio = { lines, idx ->
                                                        screenshotInitialLines = lines
                                                        screenshotInitialIndex = idx
                                                        showScreenshotStudioSheet = true
                                                    },
                                                    modifier = Modifier.fillMaxSize()
                                                )
                                            }
                                        }
                                    }
                                }

                                Spacer(modifier = Modifier.weight(0.55f))

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .weight(1f)
                                            .padding(end = 12.dp)
                                    ) {
                                        Text(
                                            text = viewModel.trackTitle.ifEmpty { stringResource(R.string.player_no_playback) },
                                            color = colors.textPrimary,
                                            fontFamily = sfProFont,
                                            fontSize = 23.sp,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Spacer(modifier = Modifier.height(3.dp))
                                        val yearSuffix = if (currentTrackYear.isNotBlank() && currentTrackYear != "Sin año" && currentTrackYear != "----") " · $currentTrackYear" else ""
                                        Text(
                                            text = "${viewModel.trackArtist.ifEmpty { stringResource(R.string.common_unknown_artist) }}$yearSuffix",
                                            color = colors.textSecondary,
                                            fontFamily = sfProFont,
                                            fontSize = 15.sp,
                                            fontWeight = FontWeight.Medium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }

                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Box(
                                            modifier = Modifier
                                                .size(48.dp)
                                                .clip(CircleShape)
                                                .background(colors.surface)
                                                .border(0.75.dp, colors.divider, CircleShape)
                                                .clickable { showCornerLyricsOverlay = !showCornerLyricsOverlay },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Lyrics,
                                                contentDescription = stringResource(R.string.player_utility_lyrics),
                                                tint = if (showCornerLyricsOverlay) colors.accentText else colors.textPrimary,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }

                                        Box(
                                            modifier = Modifier
                                                .size(48.dp)
                                                .clip(CircleShape)
                                                .background(colors.surface)
                                                .border(0.75.dp, colors.divider, CircleShape)
                                                .clickable {
                                                    isFavoriteLocal = viewModel.toggleTrackFavorite(viewModel.trackTitle)
                                                },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = if (isFavoriteLocal) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                                                contentDescription = stringResource(R.string.action_favorite),
                                                tint = if (isFavoriteLocal) Color(0xFFE11D48) else colors.textPrimary,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }
                                    }
                                }

                                Spacer(modifier = Modifier.height(14.dp))

                                if (izemSettings.fftVisualizerEnabled) {
                                    IzemFftVisualizer(
                                        audioSessionId = viewModel.activeAudioSessionId,
                                        isPlaying = viewModel.isPlaying,
                                        enabled = true,
                                        accentColor = colors.accentText,
                                        unavailableTextColor = colors.textMuted,
                                        maxBarHeight = 42.dp,
                                        modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)
                                    )
                                }

                                ClassicEditorialProgressSection(
                                    positionProvider = { viewModel.currentPosition },
                                    durationProvider = { viewModel.totalDuration },
                                    onSeekTo = { newProg -> viewModel.seekTo(newProg) },
                                    formatSeconds = { sec -> viewModel.formatTime(sec * 1000L) },
                                    trackColor = colors.divider.copy(alpha = 0.25f),
                                    fillColor = colors.textPrimary,
                                    textSecondary = colors.textSecondary,
                                    sfProFont = sfProFont,
                                    badgeContent = {
                                        HiResAudioBadge(
                                            format = viewModel.trackFormat,
                                            sampleRateHz = viewModel.currentSampleRate,
                                            bitDepth = viewModel.currentBitDepth,
                                            bitrateKbps = viewModel.currentBitrateKbps,
                                            audioSessionId = viewModel.activeAudioSessionId,
                                            eqPreset = viewModel.eqPresetName,
                                            accentColor = colors.accentText,
                                            fontFamily = sfProFont
                                        )
                                    }
                                )

                                Spacer(modifier = Modifier.height(22.dp))

                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceEvenly,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    IconButton(
                                        onClick = {
                                            if (viewModel.totalDuration > 0L) {
                                                val target = (viewModel.currentPosition - 10000L).coerceAtLeast(0L)
                                                viewModel.seekTo(target.toFloat() / viewModel.totalDuration)
                                            }
                                        }
                                    ) {
                                        Icon(Icons.Rounded.Replay10, "-10s", tint = colors.textSecondary, modifier = Modifier.size(24.dp))
                                    }

                                    Box(
                                        modifier = Modifier
                                            .size(52.dp)
                                            .clip(CircleShape)
                                            .clickable { viewModel.playPrevious() },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        DoubleSkipIcon(isForward = false, tint = colors.textPrimary)
                                    }

                                    Box(
                                        modifier = Modifier
                                            .size(60.dp)
                                            .shadow(14.dp, CircleShape, spotColor = Color.Black.copy(alpha = 0.25f))
                                            .clip(CircleShape)
                                            .background(colors.textPrimary)
                                            .appleSpringInteractive(enabled = izemSettings.appleSpringPhysics) {
                                                IzemHaptics.click(context)
                                                viewModel.togglePlayPause()
                                            },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        PlayPauseHeroIcon(isPlaying = viewModel.isPlaying, tint = colors.surface)
                                    }

                                    Box(
                                        modifier = Modifier
                                            .size(52.dp)
                                            .clip(CircleShape)
                                            .clickable { triggerSmartNext() },
                                        contentAlignment = Alignment.Center
                                    ) {
                                        DoubleSkipIcon(isForward = true, tint = colors.textPrimary)
                                    }

                                    IconButton(
                                        onClick = {
                                            if (viewModel.totalDuration > 0L) {
                                                val target = (viewModel.currentPosition + 10000L).coerceAtMost(viewModel.totalDuration)
                                                viewModel.seekTo(target.toFloat() / viewModel.totalDuration)
                                            }
                                        }
                                    ) {
                                        Icon(Icons.Rounded.Forward10, "+10s", tint = colors.textSecondary, modifier = Modifier.size(24.dp))
                                    }
                                }

                                Spacer(modifier = Modifier.height(20.dp))

                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(bottom = 18.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Box(
                                            modifier = Modifier
                                                .size(48.dp)
                                                .clip(CircleShape)
                                                .background(colors.surface)
                                                .border(0.75.dp, colors.divider, CircleShape)
                                                .clickable {
                                                    currentSection = NavSection.QUEUE
                                                    showFullPlayer = false
                                                },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            QueueCustomIcon(tint = colors.textPrimary)
                                        }

                                        Box(
                                            modifier = Modifier
                                                .size(48.dp)
                                                .clip(CircleShape)
                                                .background(if (smartShuffleEnabled) colors.oakLight else colors.surface)
                                                .border(0.75.dp, colors.divider, CircleShape)
                                                .clickable { smartShuffleEnabled = !smartShuffleEnabled },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.Shuffle,
                                                contentDescription = stringResource(R.string.player_smart_shuffle),
                                                tint = if (smartShuffleEnabled) Color(0xFF1A1713) else colors.textSecondary,
                                                modifier = Modifier.size(20.dp)
                                            )
                                        }

                                        Box(
                                            modifier = Modifier
                                                .size(48.dp)
                                                .clip(CircleShape)
                                                .background(if (viewModel.sleepTimerState.isActive) colors.oakLight else colors.surface)
                                                .border(0.75.dp, colors.divider, CircleShape)
                                                .clickable { showSleepTimerSheet = true },
                                            contentAlignment = Alignment.Center
                                        ) {
                                            CrescentMoonIcon(
                                                active = viewModel.sleepTimerState.isActive,
                                                tintColor = if (viewModel.sleepTimerState.isActive) Color(0xFF1A1713) else colors.textPrimary
                                            )
                                        }
                                    }

                                    Row(
                                        modifier = Modifier
                                            .height(48.dp)
                                            .clip(CircleShape)
                                            .background(if (speakerActive) colors.oakLight else colors.surface)
                                            .border(0.75.dp, colors.divider, CircleShape)
                                            .clickable {
                                                speakerActive = !speakerActive
                                                @Suppress("DEPRECATION")
                                                audioManager?.isSpeakerphoneOn = speakerActive
                                            }
                                            .padding(horizontal = 14.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        SpeakerBoxIcon(tint = if (speakerActive) Color(0xFF1A1713) else colors.textPrimary)
                                        Text(
                                            text = if (speakerActive) "Altavoz" else "Salida audio",
                                            color = if (speakerActive) Color(0xFF1A1713) else colors.textPrimary,
                                            fontFamily = sfProFont,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Medium
                                        )
                                    }
                                }
                            }
                        }
                    }

                    // 6b. Compact Liquid Glass Quick-Tools Lateral Panel (never hides Turntable!)
                    AnimatedVisibility(
                        visible = showQuickToolsPanel,
                        enter = fadeIn() + slideInHorizontally(initialOffsetX = { it }),
                        exit = fadeOut() + slideOutHorizontally(targetOffsetX = { it }),
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .statusBarsPadding()
                            .padding(top = 58.dp, end = 12.dp)
                    ) {
                        Column(
                            modifier = Modifier
                                .widthIn(min = 216.dp, max = 256.dp)
                                .shadow(20.dp, ContinuousSquircle(20.dp), spotColor = Color.Black.copy(alpha = 0.40f))
                                .clip(ContinuousSquircle(20.dp))
                                .background(colors.surface.copy(alpha = 0.96f))
                                .border(0.9.dp, colors.divider, ContinuousSquircle(20.dp))
                                .padding(8.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            QuickToolActionRow(
                                icon = Icons.Rounded.Lyrics,
                                label = izemStr(if (showCornerLyricsOverlay) R.string.player_hide_lyrics else R.string.player_show_lyrics),
                                sfProFont = sfProFont,
                                active = showCornerLyricsOverlay,
                                onClick = {
                                    showCornerLyricsOverlay = !showCornerLyricsOverlay
                                    showQuickToolsPanel = false
                                }
                            )
                            QuickToolActionRow(
                                icon = Icons.Rounded.Edit,
                                label = izemStr(R.string.player_edit_metadata),
                                sfProFont = sfProFont,
                                active = false,
                                onClick = {
                                    trackToEditMetadata = currentTrackObj
                                    showQuickToolsPanel = false
                                }
                            )
                            QuickToolActionRow(
                                icon = Icons.Rounded.PhotoCamera,
                                label = izemStr(R.string.player_capture_card),
                                sfProFont = sfProFont,
                                active = false,
                                onClick = {
                                    screenshotInitialLines = emptyList()
                                    screenshotInitialIndex = -1
                                    showScreenshotStudioSheet = true
                                    showQuickToolsPanel = false
                                }
                            )
                            QuickToolActionRow(
                                icon = Icons.Rounded.AutoStories,
                                label = izemStr(R.string.player_booklet_hifi),
                                sfProFont = sfProFont,
                                active = false,
                                onClick = {
                                    showSleeveBookletSheet = true
                                    showQuickToolsPanel = false
                                }
                            )
                            QuickToolActionRow(
                                icon = Icons.Rounded.Cast,
                                label = izemStr(R.string.player_cast_to_tv),
                                sfProFont = sfProFont,
                                active = false,
                                onClick = {
                                    showCastToTvSheet = true
                                    showQuickToolsPanel = false
                                }
                            )
                            QuickToolActionRow(
                                icon = Icons.Rounded.DirectionsCar,
                                label = if (izemSettings.languageMode == com.example.miplayerv13.utils.IzemLanguageMode.ES) "Modo Coche" else "Drive Mode",
                                sfProFont = sfProFont,
                                active = showDriveMode,
                                onClick = {
                                    showDriveMode = true
                                    showQuickToolsPanel = false
                                }
                            )
                            QuickToolActionRow(
                                icon = Icons.Rounded.History,
                                label = if (izemSettings.languageMode == com.example.miplayerv13.utils.IzemLanguageMode.ES) "Historial / Redescubrir" else "History & Rediscover",
                                sfProFont = sfProFont,
                                active = false,
                                onClick = {
                                    showRediscoverSheet = true
                                    showQuickToolsPanel = false
                                }
                            )
                            if (izemSettings.isAdvancedMode) {
                                QuickToolActionRow(
                                    icon = Icons.Rounded.Headphones,
                                    label = izemStr(R.string.player_profile_label, viewModel.activeSoundProfileName()),
                                    sfProFont = sfProFont,
                                    active = viewModel.autoProfileByRouteEnabled,
                                    onClick = {
                                        showAudioProfilesSheet = true
                                        showQuickToolsPanel = false
                                    }
                                )
                                QuickToolActionRow(
                                    icon = Icons.Rounded.Tune,
                                    label = izemStr(R.string.player_eq_dsp),
                                    sfProFont = sfProFont,
                                    active = false,
                                    onClick = {
                                        showControlSheet = true
                                        showQuickToolsPanel = false
                                    }
                                )
                            }
                            QuickToolActionRow(
                                icon = Icons.Rounded.GraphicEq,
                                label = izemStr(if (viewModel.isAutoMixEnabled) R.string.player_automix_on else R.string.player_automix_off),
                                sfProFont = sfProFont,
                                active = viewModel.isAutoMixEnabled,
                                onClick = {
                                    viewModel.toggleAutoMix(!viewModel.isAutoMixEnabled)
                                }
                            )
                            QuickToolActionRow(
                                icon = Icons.Rounded.Shuffle,
                                label = izemStr(if (smartShuffleEnabled) R.string.player_shuffle_on else R.string.player_smart_shuffle),
                                sfProFont = sfProFont,
                                active = smartShuffleEnabled,
                                onClick = {
                                    smartShuffleEnabled = !smartShuffleEnabled
                                    showQuickToolsPanel = false
                                }
                            )
                            QuickToolActionRow(
                                icon = Icons.Rounded.Lightbulb,
                                label = izemStr(R.string.player_warm_atmosphere),
                                sfProFont = sfProFont,
                                active = izemSettings.warmLampMode ||
                                    izemSettings.rainAmbienceEnabled ||
                                    izemSettings.vinylCrackleEnabled,
                                onClick = {
                                    showCozyAtmosphereSheet = true
                                    showQuickToolsPanel = false
                                }
                            )
                            QuickToolActionRow(
                                icon = Icons.Rounded.Bedtime,
                                label = if (viewModel.sleepTimerState.isActive) {
                                    when (viewModel.sleepTimerState.mode) {
                                        SleepTimerMode.END_OF_TRACK -> izemStr(R.string.player_sleep_end_track)
                                        SleepTimerMode.END_OF_ALBUM -> izemStr(R.string.player_sleep_end_album)
                                        else -> izemStr(R.string.player_sleep_minutes, viewModel.sleepTimerRemainingMinutes)
                                    }
                                } else {
                                    izemStr(R.string.player_sleep_timer)
                                },
                                sfProFont = sfProFont,
                                active = viewModel.sleepTimerState.isActive,
                                onClick = {
                                    showSleepTimerSheet = true
                                    showQuickToolsPanel = false
                                }
                            )
                            QuickToolActionRow(
                                icon = Icons.Rounded.AutoAwesome,
                                label = izemStr(R.string.player_open_wrapped),
                                sfProFont = sfProFont,
                                active = false,
                                onClick = {
                                    showQuickToolsPanel = false
                                    showWrappedStoryScreen = true
                                }
                            )
                        }
                    }

                    // 7. Equalizer & Speed/Pitch Modal Sheet inside Player
                    AnimatedVisibility(
                        visible = showControlSheet,
                        enter = fadeIn() + slideInVertically(initialOffsetY = { it / 2 }),
                        exit = fadeOut() + slideOutVertically(targetOffsetY = { it / 2 })
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.Black.copy(alpha = 0.50f))
                                .clickable { showControlSheet = false },
                            contentAlignment = Alignment.BottomCenter
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth(0.94f)
                                    .widthIn(max = 400.dp)
                                    .heightIn(max = 490.dp)
                                    .navigationBarsPadding()
                                    .padding(bottom = 14.dp)
                                    .shadow(24.dp, ContinuousSquircle(24.dp), spotColor = Color.Black.copy(alpha = 0.50f))
                                    .clip(ContinuousSquircle(24.dp))
                                    .background(colors.surface.copy(alpha = 0.96f))
                                    .border(1.dp, colors.divider, ContinuousSquircle(24.dp))
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null
                                    ) {}
                                    .verticalScroll(rememberScrollState())
                                    .padding(horizontal = 15.dp, vertical = 14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Text(
                                        text = izemStr(R.string.player_eq_and_tempo),
                                        color = colors.textPrimary,
                                        fontFamily = sfProFont,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 18.sp,
                                        modifier = Modifier.weight(1f)
                                    )
                                    Switch(
                                        checked = viewModel.eqEnabled,
                                        onCheckedChange = { viewModel.setEqualizerEnabled(it) },
                                        colors = SwitchDefaults.colors(
                                            checkedThumbColor = colors.surface,
                                            checkedTrackColor = colors.accentText
                                        )
                                    )
                                    IconButton(onClick = { showControlSheet = false }) {
                                        Icon(Icons.Rounded.Close, "Cerrar", tint = colors.textPrimary)
                                    }
                                }

                                // Acceso rápido a Perfiles de Audio y Auto-EQ por dispositivo
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(ContinuousSquircle(14.dp))
                                        .background(colors.surface)
                                        .border(0.75.dp, colors.divider, ContinuousSquircle(14.dp))
                                        .clickable {
                                            showControlSheet = false
                                            showAudioProfilesSheet = true
                                        }
                                        .padding(horizontal = 12.dp, vertical = 9.dp),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(Icons.Rounded.Headphones, null, tint = colors.accentText, modifier = Modifier.size(16.dp))
                                        Text(
                                            text = stringResource(R.string.player_profile_label, viewModel.activeSoundProfileName()),
                                            color = colors.textPrimary,
                                            fontFamily = sfProFont,
                                            fontSize = 12.5.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                    }
                                    Text(
                                        text = stringResource(R.string.player_route_configure, viewModel.activeOutputRoute.shortBadge),
                                        color = colors.accentText,
                                        fontFamily = sfProFont,
                                        fontSize = 11.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }

                                MetricSpeedAndPitchCard(
                                    currentSpeed = viewModel.playbackSpeed,
                                    currentPitch = viewModel.playbackPitch,
                                    onSpeedChange = { viewModel.setSpeedMetric(it) },
                                    onPitchChange = { viewModel.setPitchMetric(it) },
                                    onReset = { viewModel.resetSpeedAndPitch() },
                                    sfProFont = sfProFont,
                                    activeAccent = activeAccent,
                                    isEmbedded = true
                                )

                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(ContinuousSquircle(18.dp))
                                        .background(colors.surface)
                                        .border(0.75.dp, colors.divider, ContinuousSquircle(18.dp))
                                        .padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = izemStr(R.string.player_eq_5_band),
                                            color = colors.textPrimary,
                                            fontFamily = sfProFont,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = viewModel.eqPresetName,
                                            color = colors.accentText,
                                            fontFamily = sfProFont,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }

                                    val freqLabels = listOf("60Hz", "230Hz", "910Hz", "3.6kHz", "14kHz")
                                    freqLabels.forEachIndexed { idx, freq ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth().height(26.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = freq,
                                                color = colors.textSecondary,
                                                fontSize = 11.sp,
                                                fontFamily = FontFamily.Monospace,
                                                modifier = Modifier.width(48.dp)
                                            )
                                            Slider(
                                                value = viewModel.eqBandGainsDb[idx],
                                                onValueChange = { newDb -> viewModel.setEqualizerBand(idx, newDb) },
                                                enabled = viewModel.eqEnabled,
                                                valueRange = -12f..12f,
                                                modifier = Modifier.weight(1f),
                                                colors = SliderDefaults.colors(
                                                    thumbColor = colors.textPrimary,
                                                    activeTrackColor = colors.accentText,
                                                    inactiveTrackColor = colors.divider.copy(alpha = 0.25f)
                                                )
                                            )
                                            val dbInt = viewModel.eqBandGainsDb[idx].toInt()
                                            Text(
                                                text = if (dbInt > 0) "+${dbInt}dB" else "${dbInt}dB",
                                                color = colors.textPrimary,
                                                fontSize = 11.sp,
                                                fontFamily = FontFamily.Monospace,
                                                textAlign = TextAlign.End,
                                                modifier = Modifier.width(42.dp)
                                            )
                                        }
                                    }

                                    val presets = listOf("Izem Studio", "Plano", "Graves", "Voces", "Acústico", "Cálido")
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        items(presets) { preset ->
                                            val isSelected = viewModel.eqPresetName == preset
                                            Box(
                                                modifier = Modifier
                                                    .clip(CircleShape)
                                                    .background(
                                                        if (isSelected) colors.textPrimary else colors.surfaceElevated
                                                    )
                                                    .clickable { viewModel.applyEqualizerPreset(preset) }
                                                    .padding(horizontal = 12.dp, vertical = 6.dp)
                                            ) {
                                                Text(
                                                    text = preset,
                                                    color = if (isSelected) colors.surface else colors.textPrimary,
                                                    fontFamily = sfProFont,
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.SemiBold
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 8. Instant Multi-Category Search Sheet Overlay (keeps main screens spotless!)
            AnimatedVisibility(
                visible = showSearchOverlay,
                enter = fadeIn(tween(200)),
                exit = fadeOut(tween(180))
            ) {
                IzemGlobalSearchOverlay(
                    query = viewModel.searchQuery,
                    onQueryChange = { viewModel.updateSearchQuery(it) },
                    allTracks = allTracks,
                    playlistNames = viewModel.playlistNames,
                    sfProFont = sfProFont,
                    onSelectTrack = { track ->
                        viewModel.playTrack(track)
                        showSearchOverlay = false
                    },
                    onSelectAlbum = { album ->
                        selectedAlbum = album
                        currentSection = NavSection.ALBUMS
                        showSearchOverlay = false
                    },
                    onSelectArtist = { artist ->
                        selectedArtist = artist
                        currentSection = NavSection.ARTISTS
                        showSearchOverlay = false
                    },
                    onSelectPlaylist = { pl ->
                        selectedPlaylist = pl
                        currentSection = NavSection.PLAYLISTS
                        showSearchOverlay = false
                    },
                    onSelectYear = { yr ->
                        selectedYear = yr
                        currentSection = NavSection.YEARS
                        showSearchOverlay = false
                    },
                    onClose = {
                        viewModel.updateSearchQuery("")
                        showSearchOverlay = false
                    }
                )
            }

            // 9. Context Menu Dialog
            val selectedTrackForMenu = trackForContextMenu
            if (selectedTrackForMenu != null) {
                val upcomingIdxForMenu = viewModel.upcomingQueueTracks.indexOfFirst { it.uri == selectedTrackForMenu.uri }
                val isInUpcomingManual = upcomingIdxForMenu in 0 until viewModel.manualUpNextCount
                TrackContextMenuDialog(
                    track = selectedTrackForMenu,
                    playlistNames = viewModel.playlistNames,
                    isInQueue = isInUpcomingManual,
                    isFavorite = viewModel.isTrackFavorite(selectedTrackForMenu.title),
                    currentPlaylistName = selectedPlaylist,
                    activeAccent = activeAccent,
                    sfProFont = sfProFont,
                    onDismiss = { trackForContextMenu = null },
                    onPlayNext = { viewModel.enqueuePlayNext(selectedTrackForMenu) },
                    onToggleQueue = {
                        if (isInUpcomingManual && upcomingIdxForMenu >= 0) {
                            viewModel.removeUpcomingQueueItem(upcomingIdxForMenu)
                        } else {
                            viewModel.enqueueAddToQueue(selectedTrackForMenu)
                        }
                    },
                    onToggleFavorite = {
                        viewModel.toggleTrackFavorite(selectedTrackForMenu.title)
                        isFavoriteLocal = viewModel.isTrackFavorite(viewModel.trackTitle)
                    },
                    onAddToPlaylist = { pName ->
                        viewModel.addTrackToPlaylist(pName, selectedTrackForMenu.title)
                    },
                    onRemoveFromCurrentPlaylist = if (selectedPlaylist != null) {
                        { viewModel.removeTrackFromPlaylist(selectedPlaylist!!, selectedTrackForMenu.title) }
                    } else null,
                    onCreateNewPlaylist = { showNewPlaylistDialog = true },
                    onEditMetadata = { trackToEditMetadata = selectedTrackForMenu }
                )
            }

            // 9b. Manual Metadata Editor Dialog
            val trackForEdit = trackToEditMetadata
            if (trackForEdit != null) {
                TrackMetadataEditorDialog(
                    track = trackForEdit,
                    sfProFont = sfProFont,
                    onDismiss = { trackToEditMetadata = null },
                    onSave = { newTitle, newArtist, newAlbum, newYear, newTrackNum, newDiscNum, newGenre, customArtUri ->
                        viewModel.updateTrackMetadataOverride(
                            uri = trackForEdit.uri,
                            newTitle = newTitle,
                            newArtist = newArtist,
                            newAlbum = newAlbum,
                            newYear = newYear,
                            newTrackNum = newTrackNum,
                            newDiscNum = newDiscNum,
                            newGenre = newGenre,
                            customArtUriString = customArtUri
                        )
                        trackToEditMetadata = null
                    }
                )
            }

            // 10. Create Playlist Dialog
            if (showNewPlaylistDialog) {
                AlertDialog(
                    onDismissRequest = { showNewPlaylistDialog = false },
                    containerColor = colors.surface,
                    shape = ContinuousSquircle(22.dp),
                    title = {
                        Text(
                            text = stringResource(R.string.player_new_playlist_title),
                            color = colors.textPrimary,
                            fontFamily = sfProFont,
                            fontWeight = FontWeight.Bold
                        )
                    },
                    text = {
                        OutlinedTextField(
                            value = newPlaylistTitle,
                            onValueChange = { newPlaylistTitle = it },
                            placeholder = { Text(stringResource(R.string.player_new_playlist_hint), color = colors.textMuted) },
                            singleLine = true,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedTextColor = colors.textPrimary,
                                unfocusedTextColor = colors.textPrimary
                            )
                        )
                    },
                    confirmButton = {
                        TextButton(
                            onClick = {
                                val clean = newPlaylistTitle.trim()
                                if (clean.isNotEmpty()) {
                                    viewModel.createPlaylist(clean)
                                    newPlaylistTitle = ""
                                    showNewPlaylistDialog = false
                                }
                            }
                        ) {
                            Text(stringResource(R.string.common_create), color = colors.accentText, fontWeight = FontWeight.Bold)
                        }
                    },
                    dismissButton = {
                        TextButton(onClick = { showNewPlaylistDialog = false }) {
                            Text(stringResource(R.string.action_cancel), color = colors.textSecondary)
                        }
                    }
                )
            }

            // 10a. Local Crash Recovery Dialog (only shown if previous run crashed)
            val crashReport = pendingCrashReport
            if (crashReport != null) {
                AlertDialog(
                    onDismissRequest = {
                        IzemDiagnostics.dismissPendingCrashReport(context)
                        pendingCrashReport = null
                    },
                    containerColor = colors.surface,
                    shape = ContinuousSquircle(24.dp),
                    title = {
                        Text(
                            text = stringResource(R.string.crash_dialog_title),
                            color = colors.textPrimary,
                            fontFamily = sfProFont,
                            fontWeight = FontWeight.Bold
                        )
                    },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(
                                text = stringResource(R.string.crash_dialog_sub),
                                color = colors.textSecondary,
                                fontFamily = sfProFont,
                                fontSize = 13.sp
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 100.dp, max = 220.dp)
                                    .clip(ContinuousSquircle(12.dp))
                                    .background(colors.surfaceElevated)
                                    .border(0.75.dp, colors.divider, ContinuousSquircle(12.dp))
                                    .verticalScroll(rememberScrollState())
                                    .padding(10.dp)
                            ) {
                                Text(
                                    text = crashReport,
                                    color = colors.textPrimary,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 10.sp,
                                    lineHeight = 14.sp
                                )
                            }
                        }
                    },
                    confirmButton = {
                        TextButton(
                            onClick = {
                                runCatching {
                                    val cm = context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                                    cm?.setPrimaryClip(android.content.ClipData.newPlainText("IZEM Crash Log", crashReport))
                                }
                                crashCopied = true
                            }
                        ) {
                            Text(
                                text = if (crashCopied) stringResource(R.string.crash_copied_feedback) else stringResource(R.string.crash_copy_btn),
                                color = colors.accentText,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    },
                    dismissButton = {
                        TextButton(
                            onClick = {
                                IzemDiagnostics.dismissPendingCrashReport(context)
                                pendingCrashReport = null
                                crashCopied = false
                            }
                        ) {
                            Text(
                                text = stringResource(R.string.crash_continue_btn),
                                color = colors.textSecondary
                            )
                        }
                    }
                )
            }

            // 10b. Nocturnal Analog Sleep Timer Sheet
            if (showSleepTimerSheet) {
                SleepTimerAnalogSheet(
                    state = viewModel.sleepTimerState,
                    currentAlbum = viewModel.trackAlbum,
                    sfProFont = sfProFont,
                    onSelectMinutes = { mins -> viewModel.setSleepTimerMinutes(mins) },
                    onSelectEndOfTrack = { viewModel.setSleepTimerEndOfTrack() },
                    onSelectEndOfAlbum = { viewModel.setSleepTimerEndOfAlbum() },
                    onExtendMinutes = { mins -> viewModel.extendSleepTimer(mins) },
                    onCancel = { viewModel.cancelSleepTimer() },
                    onDismiss = { showSleepTimerSheet = false }
                )
            }

            // 10c. Nocturnal Warm Lamp, Rain & Vinyl Atmosphere Sheet
            if (showCozyAtmosphereSheet) {
                CozyLampAtmosphereSheet(
                    warmLampEnabled = izemSettings.warmLampMode,
                    lampIntensity = izemSettings.warmLampIntensity,
                    rainEnabled = izemSettings.rainAmbienceEnabled,
                    rainVolume = izemSettings.rainAmbienceVolume,
                    crackleEnabled = izemSettings.vinylCrackleEnabled,
                    crackleVolume = izemSettings.vinylCrackleVolume,
                    vinylWarmthEnabled = viewModel.vinylWarmthEnabled,
                    sfProFont = sfProFont,
                    onWarmLampToggle = { izemSettings.updateWarmLampMode(it) },
                    onLampIntensityChange = { izemSettings.updateWarmLampIntensity(it) },
                    onRainChange = { en, vol -> izemSettings.updateRainAmbience(en, vol) },
                    onCrackleChange = { en, vol -> izemSettings.updateVinylCrackle(en, vol) },
                    onVinylWarmthChange = {
                        izemSettings.updateVinylWarmth(it)
                        viewModel.updateVinylWarmth(it)
                    },
                    onDismiss = { showCozyAtmosphereSheet = false }
                )
            }

            // 10d. Libreto / Funda Física Interactiva 3D (Cara A / Cara B + Ficha Hi-Fi)
            if (showSleeveBookletSheet) {
                val bookletAlbumName = viewModel.trackAlbum.ifBlank { currentTrackObj?.album.orEmpty() }
                val bookletTracks = remember(bookletAlbumName, allTracks, currentTrackObj) {
                    if (bookletAlbumName.isNotBlank()) {
                        allTracks.filter { it.album.equals(bookletAlbumName, ignoreCase = true) }
                            .ifEmpty { listOfNotNull(currentTrackObj) }
                    } else {
                        listOfNotNull(currentTrackObj)
                    }
                }
                IzemSleeveBookletSheet(
                    albumTitle = bookletAlbumName,
                    artist = viewModel.trackArtist,
                    year = currentTrackYear,
                    genre = viewModel.trackGenre,
                    artworkModel = resolvedGlobalArt,
                    currentTrack = currentTrackObj,
                    albumTracks = bookletTracks,
                    sampleRateHz = viewModel.currentSampleRate,
                    bitDepth = viewModel.currentBitDepth,
                    bitrateKbps = viewModel.currentBitrateKbps,
                    replayGainDb = viewModel.activeReplayGainDb,
                    activeProfileName = viewModel.activeSoundProfileName(),
                    coverStyle = izemSettings.animatedCoverStyle,
                    isPlaying = viewModel.isPlaying,
                    accentColor = activeAccent,
                    sfProFont = sfProFont,
                    onPlayTrack = { chosen ->
                        viewModel.playTrack(chosen, bookletTracks)
                        showSleeveBookletSheet = false
                    },
                    onDismiss = { showSleeveBookletSheet = false }
                )
            }

            // 10e. Perfiles de Audio y Auto-EQ por dispositivo
            if (showAudioProfilesSheet) {
                IzemAudioProfilesSheet(
                    activeRoute = viewModel.activeOutputRoute,
                    activeProfileId = viewModel.activeProfileId,
                    autoProfileEnabled = viewModel.autoProfileByRouteEnabled,
                    customProfiles = viewModel.customSoundProfiles,
                    routeAssignedProfiles = viewModel.routeAssignedProfiles,
                    sfProFont = sfProFont,
                    onToggleAutoProfile = { viewModel.setAutoProfileByRoute(it) },
                    onApplyProfile = { profile -> viewModel.applySoundProfile(profile) },
                    onAssignRouteProfile = { route, profId -> viewModel.assignProfileToRoute(route, profId) },
                    onSaveCurrentAsProfile = { name -> viewModel.saveCurrentAsCustomProfile(name) },
                    onDeleteCustomProfile = { id -> viewModel.deleteCustomProfile(id) },
                    onDismiss = { showAudioProfilesSheet = false }
                )
            }

            // 10f. Screenshot Studio (Tarjetas PNG de canción / versos)
            if (showScreenshotStudioSheet) {
                IzemScreenshotStudioSheet(
                    track = currentTrackObj,
                    trackTitle = viewModel.trackTitle,
                    trackArtist = viewModel.trackArtist,
                    trackAlbum = viewModel.trackAlbum,
                    trackYear = currentTrackYear,
                    trackFormat = viewModel.trackFormat,
                    artworkModel = resolvedGlobalArt,
                    accentColor = activeAccent,
                    userHandle = viewModel.userProfile.handle,
                    initialLyricLines = screenshotInitialLines,
                    initialActiveLineIndex = screenshotInitialIndex,
                    musixmatchEnabled = izemSettings.musixmatchSyncEnabled,
                    sfProFont = sfProFont,
                    onDismiss = { showScreenshotStudioSheet = false }
                )
            }

            // 10g. Enviar a TV (Cast / Miracast / Salidas)
            if (showCastToTvSheet) {
                IzemCastToTvSheet(
                    currentTrack = currentTrackObj,
                    trackTitle = viewModel.trackTitle,
                    trackArtist = viewModel.trackArtist,
                    accentColor = activeAccent,
                    sfProFont = sfProFont,
                    onDismiss = { showCastToTvSheet = false }
                )
            }

            // 10h. Historial visual y "Redescubrir" (#14)
            if (showRediscoverSheet) {
                LaunchedEffect(Unit) {
                    rediscoverHistoryEvents = withContext(Dispatchers.IO) {
                        runCatching {
                            AppDatabase.getDatabase(context).playbackHistoryDao().getRecentEvents(400)
                        }.getOrDefault(emptyList())
                    }
                }
                IzemRediscoverSheet(
                    allTracks = allTracks,
                    historyEvents = rediscoverHistoryEvents,
                    accentColor = activeAccent,
                    isSpanish = izemSettings.languageMode == com.example.miplayerv13.utils.IzemLanguageMode.ES,
                    sfProFont = sfProFont,
                    onPlayTrack = { track, queue ->
                        viewModel.playTrack(track, queue)
                    },
                    onDismiss = { showRediscoverSheet = false }
                )
            }

            // 10i. Modo Coche / Conducción (#13)
            AnimatedVisibility(
                visible = showDriveMode,
                enter = fadeIn(tween(220)),
                exit = fadeOut(tween(180))
            ) {
                IzemDriveModeScreen(
                    artworkModel = resolvedGlobalArt,
                    trackTitle = viewModel.trackTitle,
                    trackArtist = viewModel.trackArtist,
                    isPlaying = viewModel.isPlaying,
                    isFavorite = isFavoriteLocal,
                    positionProvider = { viewModel.currentPosition },
                    durationProvider = { viewModel.totalDuration },
                    accentColor = activeAccent,
                    isSpanish = izemSettings.languageMode == com.example.miplayerv13.utils.IzemLanguageMode.ES,
                    onTogglePlay = { viewModel.togglePlayPause() },
                    onPreviousTrack = { viewModel.playPrevious() },
                    onNextTrack = triggerSmartNext,
                    onToggleFavorite = {
                        isFavoriteLocal = viewModel.toggleTrackFavorite(viewModel.trackTitle)
                    },
                    onSeekTo = { fraction -> viewModel.seekTo(fraction) },
                    onExit = { showDriveMode = false }
                )
            }

            // 11. Wrapped Overview & Stories Fullscreen Experience
            AnimatedVisibility(
                visible = showWrappedStoryScreen,
                enter = fadeIn(tween(350)),
                exit = fadeOut(tween(350))
            ) {
                LaunchedEffect(Unit) {
                    viewModel.refreshWrappedOverview()
                }
                IzemWrappedExperienceScreen(
                    overview = viewModel.wrappedOverview,
                    selectedPeriod = viewModel.wrappedPeriod,
                    wrappedEnabled = viewModel.wrappedEnabled,
                    allTracks = allTracks,
                    activeAccent = activeAccent,
                    sfProFont = sfProFont,
                    onSelectPeriod = { viewModel.selectWrappedPeriod(it) },
                    onPlayTrack = { track ->
                        viewModel.playTrack(track)
                        showWrappedStoryScreen = false
                    },
                    onClose = { showWrappedStoryScreen = false }
                )
            }
        }
        }
    }
}

@Composable
private fun QuickToolActionRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    sfProFont: FontFamily,
    active: Boolean,
    onClick: () -> Unit
) {
    val colors = IzemTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(ContinuousSquircle(12.dp))
            .background(if (active) colors.oakLight.copy(alpha = 0.28f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Icon(icon, null, tint = if (active) colors.accentText else colors.textPrimary, modifier = Modifier.size(18.dp))
        Text(
            text = label,
            color = if (active) colors.accentText else colors.textPrimary,
            fontFamily = sfProFont,
            fontSize = 13.sp,
            fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Clean Instant Search Overlay covering songs, albums, artists, playlists, and years without cluttering
 * every navigation destination with a fixed top form box.
 */
internal enum class SearchCategoryFilter(val labelRes: Int) {
    ALL(R.string.search_cat_all),
    TRACKS(R.string.search_cat_tracks),
    ALBUMS(R.string.search_cat_albums),
    ARTISTS(R.string.search_cat_artists),
    PLAYLISTS(R.string.search_cat_playlists),
    YEARS(R.string.search_cat_years)
}

/**
 * Pure JVM search ranking: exact title > title prefix > title contains > artist/album/year match.
 */
internal fun rankSearchTracks(
    query: String,
    tracks: List<TrackEntity>,
    limit: Int = 30
): List<TrackEntity> {
    val q = query.trim().lowercase()
    if (q.isEmpty()) return emptyList()
    return tracks.mapNotNull { track ->
        val tLow = track.title.lowercase()
        val aLow = track.artist.lowercase()
        val albLow = track.album.lowercase()
        val yrLow = track.year.lowercase()
        val score = when {
            tLow == q -> 0
            tLow.startsWith(q) -> 1
            tLow.contains(q) -> 2
            aLow.startsWith(q) || aLow.contains(q) -> 3
            albLow.contains(q) -> 4
            yrLow.contains(q) -> 5
            else -> return@mapNotNull null
        }
        score to track
    }
        .sortedWith(compareBy({ it.first }, { it.second.title.lowercase() }))
        .take(limit)
        .map { it.second }
}

private fun formatSearchDuration(durationMs: Long): String {
    if (durationMs <= 0L) return ""
    val totalSec = durationMs / 1000L
    return String.format(java.util.Locale.US, "%d:%02d", totalSec / 60L, totalSec % 60L)
}

@Composable
private fun IzemGlobalSearchOverlay(
    query: String,
    onQueryChange: (String) -> Unit,
    allTracks: List<TrackEntity>,
    playlistNames: List<String>,
    sfProFont: FontFamily,
    onSelectTrack: (TrackEntity) -> Unit,
    onSelectAlbum: (String) -> Unit,
    onSelectArtist: (String) -> Unit,
    onSelectPlaylist: (String) -> Unit,
    onSelectYear: (String) -> Unit = {},
    onClose: () -> Unit
) {
    val colors = IzemTheme.colors
    val q = query.trim()
    var activeFilter by remember { mutableStateOf(SearchCategoryFilter.ALL) }

    val matchingTracks = remember(q, allTracks) {
        rankSearchTracks(q, allTracks, limit = 30)
    }

    val matchingAlbums = remember(q, allTracks) {
        if (q.isEmpty()) emptyList()
        else allTracks.mapNotNull { it.album.takeIf { a -> a.isNotBlank() && a.contains(q, ignoreCase = true) } }
            .distinct().sortedBy { it.lowercase() }.take(8)
    }

    val matchingArtists = remember(q, allTracks) {
        if (q.isEmpty()) emptyList()
        else allTracks.mapNotNull { it.artist.takeIf { a -> a.isNotBlank() && a.contains(q, ignoreCase = true) } }
            .distinct().sortedBy { it.lowercase() }.take(8)
    }

    val matchingPlaylists = remember(q, playlistNames) {
        if (q.isEmpty()) emptyList()
        else playlistNames.filter { it.contains(q, ignoreCase = true) }.sortedBy { it.lowercase() }
    }

    val matchingYears = remember(q, allTracks) {
        if (q.isEmpty()) emptyList()
        else allTracks.mapNotNull { it.year.takeIf { y -> y.isNotBlank() && y != "Sin año" && y.contains(q, ignoreCase = true) } }
            .distinct().sortedDescending().take(6)
    }

    val quickSuggestions = remember(allTracks) {
        val topArtists = allTracks.mapNotNull { it.artist.takeIf { a -> a.isNotBlank() && a != "Artista desconocido" } }
            .groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(4).map { it.key }
        val topAlbums = allTracks.mapNotNull { it.album.takeIf { a -> a.isNotBlank() && a != "Álbum local" } }
            .distinct().take(4)
        (topArtists + topAlbums).distinct().take(8)
    }

    val artistCoverLookup = remember(allTracks) {
        allTracks.filter { it.artist.isNotBlank() && it.albumArtPath != null }
            .associate { it.artist to it.albumArtPath }
    }

    val albumCoverLookup = remember(allTracks) {
        allTracks.filter { it.album.isNotBlank() && it.albumArtPath != null }
            .associate { it.album to it.albumArtPath }
    }

    val showTracks = (activeFilter == SearchCategoryFilter.ALL || activeFilter == SearchCategoryFilter.TRACKS) && matchingTracks.isNotEmpty()
    val showAlbums = (activeFilter == SearchCategoryFilter.ALL || activeFilter == SearchCategoryFilter.ALBUMS) && matchingAlbums.isNotEmpty()
    val showArtists = (activeFilter == SearchCategoryFilter.ALL || activeFilter == SearchCategoryFilter.ARTISTS) && matchingArtists.isNotEmpty()
    val showPlaylists = (activeFilter == SearchCategoryFilter.ALL || activeFilter == SearchCategoryFilter.PLAYLISTS) && matchingPlaylists.isNotEmpty()
    val showYears = (activeFilter == SearchCategoryFilter.ALL || activeFilter == SearchCategoryFilter.YEARS) && matchingYears.isNotEmpty()
    val anyVisibleResult = showTracks || showAlbums || showArtists || showPlaylists || showYears

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background.copy(alpha = 0.96f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null
            ) {}
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 18.dp, vertical = 12.dp)
        ) {
            // Barra de búsqueda Liquid Glass con lupa grande
            val searchGlassShape = ContinuousSquircle(20.dp)
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    placeholder = { Text(izemStr(R.string.search_placeholder), color = colors.textMuted, fontSize = 14.sp) },
                    singleLine = true,
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Search,
                            contentDescription = null,
                            tint = colors.accentText,
                            modifier = Modifier.size(24.dp)
                        )
                    },
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { onQueryChange("") }) {
                                Icon(Icons.Rounded.Clear, "Borrar", tint = colors.textSecondary)
                            }
                        }
                    },
                    shape = searchGlassShape,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedTextColor = colors.textPrimary,
                        unfocusedTextColor = colors.textPrimary,
                        focusedContainerColor = colors.surface.copy(alpha = 0.85f),
                        unfocusedContainerColor = colors.surface.copy(alpha = 0.72f),
                        focusedBorderColor = Color.White.copy(alpha = if (colors.isDark) 0.42f else 0.80f),
                        unfocusedBorderColor = Color.White.copy(alpha = if (colors.isDark) 0.20f else 0.55f)
                    ),
                    modifier = Modifier
                        .weight(1f)
                        .shadow(10.dp, searchGlassShape, spotColor = Color.Black.copy(alpha = 0.20f))
                )

                Text(
                    text = izemStr(R.string.action_close),
                    color = colors.accentText,
                    fontFamily = sfProFont,
                    fontSize = 14.5.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .clip(ContinuousSquircle(12.dp))
                        .clickable { onClose() }
                        .padding(horizontal = 8.dp, vertical = 12.dp)
                )
            }

            // Pestañas de categoría ordenadas para evitar mezclar resultados
            if (q.isNotEmpty()) {
                Spacer(modifier = Modifier.height(10.dp))
                LazyRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(end = 8.dp)
                ) {
                    val chips = listOf(
                        SearchCategoryFilter.ALL to (matchingTracks.size + matchingAlbums.size + matchingArtists.size + matchingPlaylists.size + matchingYears.size),
                        SearchCategoryFilter.TRACKS to matchingTracks.size,
                        SearchCategoryFilter.ALBUMS to matchingAlbums.size,
                        SearchCategoryFilter.ARTISTS to matchingArtists.size,
                        SearchCategoryFilter.PLAYLISTS to matchingPlaylists.size,
                        SearchCategoryFilter.YEARS to matchingYears.size
                    )
                    items(chips) { (filter, count) ->
                        val selected = activeFilter == filter
                        Row(
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(
                                    if (selected) colors.oakLight
                                    else colors.surface.copy(alpha = 0.78f)
                                )
                                .border(
                                    0.75.dp,
                                    if (selected) colors.oakLight else colors.divider,
                                    CircleShape
                                )
                                .clickable { activeFilter = filter }
                                .padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = izemStr(filter.labelRes),
                                color = if (selected) Color(0xFF1A1713) else colors.textPrimary,
                                fontFamily = sfProFont,
                                fontSize = 13.5.sp,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium
                            )
                            Text(
                                text = "$count",
                                color = if (selected) Color(0xFF1A1713).copy(alpha = 0.72f) else colors.textMuted,
                                fontFamily = sfProFont,
                                fontSize = 11.5.sp,
                                style = TextStyle(fontFeatureSettings = "tnum")
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(14.dp))

            if (q.isEmpty()) {
                Column(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Text(
                        text = izemStr(R.string.search_empty_hint),
                        color = colors.textSecondary,
                        fontFamily = sfProFont,
                        fontSize = 13.5.sp
                    )
                    if (quickSuggestions.isNotEmpty()) {
                        Text(
                            text = izemStr(R.string.search_quick_suggestions),
                            color = colors.textPrimary,
                            fontFamily = sfProFont,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold
                        )
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(quickSuggestions) { term ->
                                Box(
                                    modifier = Modifier
                                        .clip(CircleShape)
                                        .background(colors.surface)
                                        .border(0.75.dp, colors.divider, CircleShape)
                                        .clickable { onQueryChange(term) }
                                        .padding(horizontal = 14.dp, vertical = 9.dp)
                                ) {
                                    Text(
                                        text = term,
                                        color = colors.textPrimary,
                                        fontFamily = sfProFont,
                                        fontSize = 13.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            } else if (!anyVisibleResult) {
                val activeFilterLabel = izemStr(activeFilter.labelRes)
                val noResultsMsg = izemStr(R.string.search_no_results, activeFilterLabel.lowercase(), q)
                Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = noResultsMsg,
                        color = colors.textSecondary,
                        fontFamily = sfProFont,
                        fontSize = 14.sp,
                        textAlign = TextAlign.Center
                    )
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(18.dp),
                    contentPadding = PaddingValues(bottom = 36.dp)
                ) {
                    if (showTracks) {
                        item(key = "srch_group_tracks") {
                            SearchGroupCard(
                                title = izemStr(R.string.search_cat_tracks),
                                count = matchingTracks.size,
                                sfProFont = sfProFont
                            ) {
                                matchingTracks.forEachIndexed { idx, track ->
                                    if (idx > 0) HorizontalDivider(color = colors.divider.copy(alpha = 0.65f), modifier = Modifier.padding(start = 74.dp))
                                    val durText = formatSearchDuration(track.durationMs)
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .heightIn(min = 74.dp)
                                            .clickable { onSelectTrack(track) }
                                            .padding(horizontal = 14.dp, vertical = 12.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(56.dp)
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(colors.surfaceElevated),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            if (track.albumArtPath != null) {
                                                AsyncImage(model = track.albumArtPath, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                            } else {
                                                Icon(Icons.Rounded.MusicNote, null, tint = colors.oakGrain, modifier = Modifier.size(24.dp))
                                            }
                                        }
                                        Spacer(modifier = Modifier.width(14.dp))
                                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                            Text(track.title, color = colors.textPrimary, fontFamily = sfProFont, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            Text("${track.artist} · ${track.album}", color = colors.textSecondary, fontFamily = sfProFont, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                        if (durText.isNotEmpty()) {
                                            Spacer(modifier = Modifier.width(10.dp))
                                            Text(
                                                text = durText,
                                                color = colors.textMuted,
                                                fontFamily = sfProFont,
                                                fontSize = 12.5.sp,
                                                style = TextStyle(fontFeatureSettings = "tnum")
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }

                    if (showAlbums) {
                        item(key = "srch_group_albums") {
                            SearchGroupCard(
                                title = izemStr(R.string.search_cat_albums),
                                count = matchingAlbums.size,
                                sfProFont = sfProFont
                            ) {
                                matchingAlbums.forEachIndexed { idx, album ->
                                    if (idx > 0) HorizontalDivider(color = colors.divider.copy(alpha = 0.65f), modifier = Modifier.padding(start = 52.dp))
                                    val artUrl = albumCoverLookup[album]
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { onSelectAlbum(album) }
                                            .padding(horizontal = 12.dp, vertical = 9.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(38.dp)
                                                .clip(ContinuousSquircle(8.dp))
                                                .background(colors.surfaceElevated),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            if (artUrl != null) {
                                                AsyncImage(model = artUrl, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                            } else {
                                                Icon(Icons.Rounded.Album, null, tint = colors.oakGrain, modifier = Modifier.size(20.dp))
                                            }
                                        }
                                        Spacer(modifier = Modifier.width(12.dp))
                                        Text(album, color = colors.textPrimary, fontFamily = sfProFont, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    }

                    if (showArtists) {
                        item(key = "srch_group_artists") {
                            SearchGroupCard(
                                title = izemStr(R.string.search_cat_artists),
                                count = matchingArtists.size,
                                sfProFont = sfProFont
                            ) {
                                matchingArtists.forEachIndexed { idx, artist ->
                                    if (idx > 0) HorizontalDivider(color = colors.divider.copy(alpha = 0.65f), modifier = Modifier.padding(start = 52.dp))
                                    val artUrl = artistCoverLookup[artist]
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { onSelectArtist(artist) }
                                            .padding(horizontal = 12.dp, vertical = 9.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Box(
                                            modifier = Modifier
                                                .size(36.dp)
                                                .clip(CircleShape)
                                                .background(colors.surfaceElevated),
                                            contentAlignment = Alignment.Center
                                        ) {
                                            if (artUrl != null) {
                                                AsyncImage(model = artUrl, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                            } else {
                                                Icon(Icons.Rounded.Person, null, tint = colors.oakGrain, modifier = Modifier.size(18.dp))
                                            }
                                        }
                                        Spacer(modifier = Modifier.width(12.dp))
                                        Text(artist, color = colors.textPrimary, fontFamily = sfProFont, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    }

                    if (showPlaylists) {
                        item(key = "srch_group_playlists") {
                            SearchGroupCard(
                                title = izemStr(R.string.search_cat_playlists),
                                count = matchingPlaylists.size,
                                sfProFont = sfProFont
                            ) {
                                matchingPlaylists.forEachIndexed { idx, pl ->
                                    if (idx > 0) HorizontalDivider(color = colors.divider.copy(alpha = 0.65f), modifier = Modifier.padding(start = 46.dp))
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { onSelectPlaylist(pl) }
                                            .padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(Icons.Rounded.LibraryMusic, null, tint = colors.oakGrain, modifier = Modifier.size(20.dp))
                                        Spacer(modifier = Modifier.width(12.dp))
                                        Text(pl, color = colors.textPrimary, fontFamily = sfProFont, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                    }

                    if (showYears) {
                        item(key = "srch_group_years") {
                            SearchGroupCard(
                                title = izemStr(R.string.search_cat_years),
                                count = matchingYears.size,
                                sfProFont = sfProFont
                            ) {
                                matchingYears.forEachIndexed { idx, yr ->
                                    if (idx > 0) HorizontalDivider(color = colors.divider.copy(alpha = 0.65f), modifier = Modifier.padding(start = 46.dp))
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { onSelectYear(yr) }
                                            .padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(Icons.Rounded.CalendarMonth, null, tint = colors.oakGrain, modifier = Modifier.size(20.dp))
                                        Spacer(modifier = Modifier.width(12.dp))
                                        Text(yr, color = colors.textPrimary, fontFamily = sfProFont, fontSize = 14.5.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SearchGroupCard(
    title: String,
    count: Int,
    sfProFont: FontFamily,
    content: @Composable ColumnScope.() -> Unit
) {
    val colors = IzemTheme.colors
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = title,
                color = colors.textSecondary,
                fontFamily = sfProFont,
                fontSize = 12.5.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "$count",
                color = colors.textMuted,
                fontFamily = sfProFont,
                fontSize = 11.5.sp,
                style = TextStyle(fontFeatureSettings = "tnum")
            )
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(ContinuousSquircle(18.dp))
                .background(colors.surface)
                .border(0.75.dp, colors.divider, ContinuousSquircle(18.dp)),
            content = content
        )
    }
}

private fun cleanMiniPlayerTitle(title: String, artist: String): String {
    val cleanTitle = title.trim()
    val cleanArtist = artist.trim()
    if (cleanArtist.isBlank() || cleanArtist.equals("Artista desconocido", ignoreCase = true)) {
        return cleanTitle
    }
    val prefixes = listOf("$cleanArtist - ", "$cleanArtist — ", "$cleanArtist – ", "$cleanArtist: ")
    for (p in prefixes) {
        if (cleanTitle.startsWith(p, ignoreCase = true) && cleanTitle.length > p.length) {
            return cleanTitle.substring(p.length).trim()
        }
    }
    return cleanTitle
}

@Composable
private fun ClassicEditorialProgressSection(
    positionProvider: () -> Long,
    durationProvider: () -> Long,
    onSeekTo: (Float) -> Unit,
    formatSeconds: (Long) -> String,
    trackColor: Color,
    fillColor: Color,
    textSecondary: Color,
    sfProFont: FontFamily,
    badgeContent: @Composable () -> Unit
) {
    val currentPositionProvider by rememberUpdatedState(positionProvider)
    val currentDurationProvider by rememberUpdatedState(durationProvider)
    val displayedSecond by remember {
        derivedStateOf { (currentPositionProvider() / 1000L).coerceAtLeast(0L) }
    }
    val totalSecond by remember {
        derivedStateOf { (currentDurationProvider() / 1000L).coerceAtLeast(0L) }
    }

    LiquidPillSeekBarDeferred(
        progressProvider = {
            val dur = currentDurationProvider()
            if (dur > 0L) (currentPositionProvider().toFloat() / dur).coerceIn(0f, 1f) else 0f
        },
        onSeek = onSeekTo,
        trackColor = trackColor,
        fillColor = fillColor
    )

    Spacer(modifier = Modifier.height(6.dp))

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = formatSeconds(displayedSecond),
            color = textSecondary,
            fontSize = 12.sp,
            fontFamily = sfProFont,
            style = TextStyle(fontFeatureSettings = "tnum")
        )

        badgeContent()

        val remainingSecond = (totalSecond - displayedSecond).coerceAtLeast(0L)
        Text(
            text = "-${formatSeconds(remainingSecond)}",
            color = textSecondary,
            fontSize = 12.sp,
            fontFamily = sfProFont,
            style = TextStyle(fontFeatureSettings = "tnum")
        )
    }
}
