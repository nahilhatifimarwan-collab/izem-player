package com.example.miplayerv13.viewmodel

import android.app.Application
import android.content.ComponentName
import android.content.ContentUris
import android.content.Context
import android.content.Intent
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.media.MediaMetadataRetriever
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.SystemClock
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.example.miplayerv13.R
import com.example.miplayerv13.audio.ANALOG_SLEEP_FADE_DURATION_MS
import com.example.miplayerv13.audio.AudioOutputRoute
import com.example.miplayerv13.audio.DjMixCurve
import com.example.miplayerv13.audio.DjMixVisualState
import com.example.miplayerv13.audio.DjTrackAnalysis
import com.example.miplayerv13.audio.DjTrackAnalyzer
import com.example.miplayerv13.audio.DjTransitionStyle
import com.example.miplayerv13.audio.DjVisualFeed
import com.example.miplayerv13.audio.EbuR128Analyzer
import com.example.miplayerv13.audio.IzemCozyAmbienceEngine
import com.example.miplayerv13.audio.IzemSoundProfile
import com.example.miplayerv13.audio.IzemSoundProfileCatalog
import com.example.miplayerv13.audio.ReplayGainCalculator
import com.example.miplayerv13.audio.ReplayGainMode
import com.example.miplayerv13.audio.SleepTimerMode
import com.example.miplayerv13.audio.SleepTimerUiState
import com.example.miplayerv13.audio.TRACK_END_FADE_DURATION_MS
import com.example.miplayerv13.audio.classifyOutputDeviceTypes
import com.example.miplayerv13.audio.computeAnalogFadeGain
import com.example.miplayerv13.audio.countRemainingTracksInAlbum
import com.example.miplayerv13.audio.deserializeCustomProfiles
import com.example.miplayerv13.audio.isLastTrackOfCurrentAlbum
import com.example.miplayerv13.audio.serializeCustomProfiles
import com.example.miplayerv13.components.WrappedStats
import com.example.miplayerv13.data.AudioTechnicalInfoExtractor
import com.example.miplayerv13.data.BackupCategorySelection
import com.example.miplayerv13.data.BackupImportStrategy
import com.example.miplayerv13.data.BackupPreviewStats
import com.example.miplayerv13.data.BackupValidationResult
import com.example.miplayerv13.data.CatalogDeduplicator
import com.example.miplayerv13.data.DirectAudioTagReader
import com.example.miplayerv13.data.EmbeddedArtworkResolver
import com.example.miplayerv13.data.IzemBackupManager
import com.example.miplayerv13.data.IzemUserProfile
import com.example.miplayerv13.data.OmittedTrackEntry
import com.example.miplayerv13.data.OnlineMetadataEnricher
import com.example.miplayerv13.data.ParsedBackupSummary
import com.example.miplayerv13.data.WrappedOverviewData
import com.example.miplayerv13.data.WrappedPeriod
import com.example.miplayerv13.data.WrappedSessionTracker
import com.example.miplayerv13.data.normalizeUserHandle
import com.example.miplayerv13.database.AppDatabase
import com.example.miplayerv13.database.PlaybackHistoryEvent
import com.example.miplayerv13.database.TrackEntity
import com.example.miplayerv13.service.MediaPlaybackService
import com.example.miplayerv13.streaming.IzemStreamResolver
import com.example.miplayerv13.streaming.IzemYouTubeMusicEngine
import com.example.miplayerv13.streaming.extractYouTubeVideoId
import com.example.miplayerv13.streaming.isYouTubeStreamUri
import com.example.miplayerv13.widgets.IzemWidgetHelper
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.net.URLDecoder
import java.text.Normalizer
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.minutes
import kotlin.time.Duration.Companion.seconds

internal fun sanitizePlaylistEntryTitle(title: String): String = title.trim().replace("|", "")

internal const val OPTIMISTIC_PLAY_GRACE_MS = 1_500L

internal fun resolveEffectivePlayingState(
    playerIsPlaying: Boolean,
    playWhenReady: Boolean,
    playbackState: Int,
    playbackSuppressionReason: Int = Player.PLAYBACK_SUPPRESSION_REASON_NONE,
    optimisticPlayRequestedAtMs: Long = 0L,
    nowMs: Long = 0L,
    graceWindowMs: Long = OPTIMISTIC_PLAY_GRACE_MS
): Boolean {
    if (playerIsPlaying) return true
    if (playbackState == Player.STATE_ENDED) return false
    if (playWhenReady && playbackSuppressionReason == Player.PLAYBACK_SUPPRESSION_REASON_NONE) {
        if (playbackState == Player.STATE_BUFFERING || playbackState == Player.STATE_READY) {
            return true
        }
    }
    if (optimisticPlayRequestedAtMs > 0L && nowMs >= optimisticPlayRequestedAtMs &&
        (nowMs - optimisticPlayRequestedAtMs) < graceWindowMs
    ) {
        return true
    }
    return false
}

internal fun shouldPollPlaybackProgress(
    uiIsPlaying: Boolean,
    playerIsPlaying: Boolean,
    playWhenReady: Boolean,
    playbackState: Int,
    isAppInForeground: Boolean,
    djArmed: Boolean,
    optimisticPlayPending: Boolean
): Boolean {
    val activelyPlaying = uiIsPlaying ||
        playerIsPlaying ||
        optimisticPlayPending ||
        (playWhenReady && playbackState != Player.STATE_ENDED)
    return activelyPlaying && (isAppInForeground || djArmed)
}

internal fun cleanStemDownloadSuffixes(stem: String): String {
    var s = stem.replace(Regex("\\s+"), " ").trim()
    if (s.isEmpty()) return ""
    val patterns = listOf(
        Regex("(?i)[_\\s-]*spotdown\\.org$"),
        Regex("(?i)\\s*\\((?:official\\s+(?:music\\s+)?video|official\\s+audio|audio\\s+oficial|video\\s+oficial|lyric\\s+video)\\)$"),
        Regex("(?i)\\s*\\[(?:official\\s+(?:music\\s+)?video|official\\s+audio|audio\\s+oficial|video\\s+oficial|lyric\\s+video)\\]$")
    )
    var changed: Boolean
    do {
        changed = false
        for (p in patterns) {
            val next = s.replace(p, "").trim()
            if (next != s) {
                s = next
                changed = true
            }
        }
    } while (changed && s.isNotEmpty())
    return s
}

internal fun inferArtistAndTitleFromStem(stem: String): Pair<String, String> {
    val clean = cleanStemDownloadSuffixes(stem)
    if (clean.isEmpty()) return "" to ""
    val separators = listOf(" - ", " – ", " — ")
    val sep = separators.firstOrNull { clean.contains(it) } ?: return "" to clean
    val left = clean.substringBefore(sep).trim()
    val right = cleanStemDownloadSuffixes(
        clean.substringAfter(sep)
            .replace(Regex("^(\\d+[-_])?\\d{1,3}[\\s._-]+"), "")
            .trim()
    )
    return if (left.length in 2..80 && right.isNotEmpty() && left.any { it.isLetter() }) {
        left to right
    } else {
        "" to clean
    }
}

enum class TrackSortOrder(val label: String) {
    TITLE_ASC("A–Z"),
    TITLE_DESC("Z–A"),
    ARTIST_ASC("Artista"),
    ALBUM_ASC("Álbum"),
    YEAR_DESC("Año")
}

class PlayerViewModel(application: Application) : AndroidViewModel(application) {

    private var controller: MediaController? = null
    private var controllerFuture: ListenableFuture<MediaController>? = null
    private val db = AppDatabase.getDatabase(application)
    private val trackDao = db.trackDao()
    private val historyDao = db.playbackHistoryDao()
    private val prefs = application.getSharedPreferences("izem_audio_dsp_prefs", Context.MODE_PRIVATE)
    private val studioPrefs = application.getSharedPreferences("izem_studio_prefs", Context.MODE_PRIVATE)

    private var hardwareEqualizer: Equalizer? = null
    private var bassBoost: BassBoost? = null
    private var loudnessEnhancer: LoudnessEnhancer? = null
    private var currentAudioSessionId: Int = 0
    private var isCrossfading: Boolean = false
    private var crossfadeJob: Job? = null
    private var progressTrackingJob: Job? = null
    @Volatile
    private var optimisticPlayRequestedAtMs: Long = 0L
    private var pendingPlayRequest: Pair<TrackEntity, List<TrackEntity>?>? = null
    private var pendingTogglePlayOnConnect: Boolean = false
    private val persistenceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var sleepTimerJob: Job? = null
    private var techExtractorJob: Job? = null
    private var djAnalysisJob: Job? = null
    private var djTransitionJob: Job? = null
    private var tempoUnlockJob: Job? = null
    private var replayGainJob: Job? = null
    private var gaplessPauseJob: Job? = null
    private var playerWindowStartIndex: Int = 0
    @Volatile
    private var autoTriggerLockUri: String? = null
    private var snapshotPersistTickCount: Int = 0
    private var isRestoringPersistedState: Boolean = false
    var currentTrackAnalysis by mutableStateOf<DjTrackAnalysis?>(null)
        private set
    var nextTrackAnalysis by mutableStateOf<DjTrackAnalysis?>(null)
        private set
    var isAppInForeground by mutableStateOf(true)
        private set
    var selectedMusicRootPath by mutableStateOf("")
        private set

    private val sessionTracker = WrappedSessionTracker()
    private val cozyAmbienceEngine = IzemCozyAmbienceEngine()
    private val audioManagerRef = application.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
    private var audioDeviceCallback: AudioDeviceCallback? = null

    var activeOutputRoute by mutableStateOf(AudioOutputRoute.SPEAKER)
        private set
    var activeProfileId by mutableStateOf(prefs.getString("active_sound_profile_id", "izem_studio") ?: "izem_studio")
        private set
    var autoProfileByRouteEnabled by mutableStateOf(prefs.getBoolean("auto_profile_by_route", false))
        private set
    val customSoundProfiles = mutableStateListOf<IzemSoundProfile>()
    val routeAssignedProfiles = mutableStateMapOf<AudioOutputRoute, String>()

    var crossfadeSeconds by mutableIntStateOf(studioPrefs.getInt("crossfade_sec", 0))
        private set
    var djStyle by mutableStateOf(
        DjTransitionStyle.entries.find {
            it.name == studioPrefs.getString("dj_transition_style", DjTransitionStyle.AUTO.name)
        } ?: DjTransitionStyle.AUTO
    )
        private set
    val djMixState: kotlinx.coroutines.flow.StateFlow<DjMixVisualState> = DjVisualFeed.state
    var gaplessEnabled by mutableStateOf(studioPrefs.getBoolean("gapless_enabled", true))
        private set
    var replayGainMode by mutableStateOf(
        ReplayGainMode.entries.find {
            it.name == studioPrefs.getString(
                "replay_gain_mode",
                if (studioPrefs.getBoolean("replay_gain", true)) ReplayGainMode.AUTO.name else ReplayGainMode.OFF.name
            )
        } ?: if (studioPrefs.getBoolean("replay_gain", true)) ReplayGainMode.AUTO else ReplayGainMode.OFF
    )
        private set
    var replayGainEnabled by mutableStateOf(studioPrefs.getBoolean("replay_gain", true))
        private set
    var activeReplayGainDb by mutableFloatStateOf(0f)
        private set
    var vinylWarmthEnabled by mutableStateOf(studioPrefs.getBoolean("vinyl_warmth", false))
        private set
    var wrappedEnabled by mutableStateOf(studioPrefs.getBoolean("wrapped_enabled", true))
        private set

    var sleepTimerState by mutableStateOf(SleepTimerUiState())
        private set
    var manualUpNextCount by mutableIntStateOf(0)
        private set
    val upcomingQueueTracks: List<TrackEntity>
        get() = IzemQueueMutator.upcomingTracks(currentQueue, currentTrackIndex)

    var trackList by mutableStateOf<List<TrackEntity>>(emptyList())
        private set
    var isScanning by mutableStateOf(false)
        private set
    var scanProgressText by mutableStateOf("")
        private set
    private val isScanningActive = java.util.concurrent.atomic.AtomicBoolean(false)
    private val scanMutex = Mutex()
    var currentTrackIndex by mutableIntStateOf(-1)
        private set

    val omittedTracks = mutableStateListOf<OmittedTrackEntry>()

    var searchQuery by mutableStateOf("")
        private set

    var sortOrder by mutableStateOf(
        TrackSortOrder.entries.find {
            it.name == prefs.getString("track_sort_order", TrackSortOrder.TITLE_ASC.name)
        } ?: TrackSortOrder.TITLE_ASC
    )
        private set

    val filteredTrackList: List<TrackEntity>
        get() {
            val base = if (searchQuery.isBlank()) {
                trackList
            } else {
                trackList.filter {
                    it.title.contains(searchQuery, ignoreCase = true) ||
                        it.artist.contains(searchQuery, ignoreCase = true) ||
                        it.album.contains(searchQuery, ignoreCase = true) ||
                        it.year.contains(searchQuery, ignoreCase = true)
                }
            }
            return sortTracks(base, sortOrder)
        }

    var isPlaying by mutableStateOf(false)
        private set
    var isRepeatOne by mutableStateOf(false)
        private set
    var playbackState by mutableIntStateOf(Player.STATE_IDLE)
        private set
    var currentPosition by mutableLongStateOf(0L)
        private set
    var totalDuration by mutableLongStateOf(0L)
        private set
    @Volatile
    private var seekGraceUntilMs: Long = 0L
    @Volatile
    private var sleepTimerFinishInFlight: Boolean = false
    var trackTitle by mutableStateOf("")
        private set
    var trackArtist by mutableStateOf("")
        private set
    var trackAlbum by mutableStateOf("")
        private set
    var trackYear by mutableStateOf("")
        private set
    var trackGenre by mutableStateOf("")
        private set
    var trackAlbumArt by mutableStateOf<String?>(null)
        private set
    var trackFormat by mutableStateOf("")
        private set
    var currentQueue by mutableStateOf<List<TrackEntity>>(emptyList())
        private set
    var currentTrackObj by mutableStateOf<TrackEntity?>(null)
        private set

    var streamingErrorMessage by mutableStateOf<String?>(null)
        private set
    private var retriedStreamUri: String? = null

    fun clearStreamingError() {
        streamingErrorMessage = null
    }
    var activeAudioSessionId by mutableIntStateOf(0)
        private set
    var currentSampleRate by mutableIntStateOf(0)
        private set
    var currentBitDepth by mutableIntStateOf(0)
        private set
    var currentBitrateKbps by mutableIntStateOf(0)
        private set

    var playbackSpeed by mutableFloatStateOf(prefs.getFloat("dsp_speed", 1.00f))
        private set
    var playbackPitch by mutableFloatStateOf(prefs.getFloat("dsp_pitch", 1.00f))
        private set

    var eqEnabled by mutableStateOf(prefs.getBoolean("eq_enabled", true))
        private set
    var eqPresetName by mutableStateOf(prefs.getString("eq_preset", "Izem Studio") ?: "Izem Studio")
        private set
    val eqBandGainsDb = mutableStateListOf(
        prefs.getFloat("eq_b0", 2.0f),
        prefs.getFloat("eq_b1", 1.0f),
        prefs.getFloat("eq_b2", 0.0f),
        prefs.getFloat("eq_b3", 1.5f),
        prefs.getFloat("eq_b4", 2.5f)
    )

    var lyricsOffsetMs by mutableLongStateOf(prefs.getLong("lyrics_offset_ms", 0L))
        private set

    var positionSampledAtMs by mutableDoubleStateOf(System.nanoTime() / 1_000_000.0)
        private set

    var positionDiscontinuity by mutableLongStateOf(0L)
        private set

    var sleepTimerRemainingMinutes by mutableIntStateOf(0)
        private set

    val playlistNames = mutableStateListOf<String>()
    val playlistSongsMap = mutableStateMapOf<String, String>()
    val playlistCoversMap = mutableStateMapOf<String, String>()
    val playlistDescriptionsMap = mutableStateMapOf<String, String>()
    val playlistTagsMap = mutableStateMapOf<String, String>()

    var userProfile by mutableStateOf(loadPersistedUserProfile())
        private set

    var wrappedPeriod by mutableStateOf(WrappedPeriod.MONTH)
        private set
    var wrappedOverview by mutableStateOf(WrappedOverviewData())
        private set

    init {
        val savedRoot = prefs.getString("selected_music_root_path", null)?.takeIf { it.isNotBlank() }
        if (savedRoot != null) {
            selectedMusicRootPath = savedRoot
        } else {
            viewModelScope.launch(Dispatchers.IO) {
                val resolved = resolveDefaultMusicRootPath()
                withContext(Dispatchers.Main) {
                    if (selectedMusicRootPath.isBlank()) {
                        selectedMusicRootPath = resolved
                    }
                }
            }
        }
        loadPersistedPlaylists()
        loadPersistedSoundProfiles()
        if (djStyle != DjTransitionStyle.OFF && crossfadeSeconds == 0) {
            crossfadeSeconds = 6
            studioPrefs.edit().putInt("crossfade_sec", 6).apply()
        }
        registerAudioRouteMonitor()
        observeServicePlaybackSnapshot()
        observeCozyPlaybackState()
        connectController()
        startTrackingProgress()
        loadTracks(autoScanIfEmpty = false)
        observeAudioSessionId()
        refreshWrappedOverview()
    }

    private fun isOptimisticPlayActive(nowMs: Long = SystemClock.elapsedRealtime()): Boolean =
        optimisticPlayRequestedAtMs > 0L && (nowMs - optimisticPlayRequestedAtMs) < OPTIMISTIC_PLAY_GRACE_MS

    private fun resolveCommandPlayer(): Player? =
        MediaPlaybackService.instance?.player ?: controller

    private fun resolveLiveStatePlayer(): Player? =
        MediaPlaybackService.instance?.player ?: controller

    private fun syncFromPlayer(player: Player?, forceClearOptimisticOnPause: Boolean = false) {
        if (player == null) return
        val now = SystemClock.elapsedRealtime()
        if (player.isPlaying) {
            optimisticPlayRequestedAtMs = 0L
        } else if (forceClearOptimisticOnPause || player.playbackState == Player.STATE_ENDED) {
            optimisticPlayRequestedAtMs = 0L
        }
        playbackState = player.playbackState
        val pos = player.currentPosition.coerceAtLeast(0L)
        val dur = player.duration.coerceAtLeast(currentTrackObj?.durationMs ?: 0L)
        if (pos > 0L || player.currentMediaItem != null) {
            currentPosition = pos
            positionSampledAtMs = System.nanoTime() / 1_000_000.0
        }
        if (dur > 0L) {
            totalDuration = dur
        }
        isPlaying = resolveEffectivePlayingState(
            playerIsPlaying = player.isPlaying,
            playWhenReady = player.playWhenReady,
            playbackState = player.playbackState,
            playbackSuppressionReason = player.playbackSuppressionReason,
            optimisticPlayRequestedAtMs = optimisticPlayRequestedAtMs,
            nowMs = now
        )
    }

    private fun observeCozyPlaybackState() {
        viewModelScope.launch {
            snapshotFlow { isPlaying }.collect { active ->
                cozyAmbienceEngine.setPlaybackActive(active)
            }
        }
    }

    private fun observeServicePlaybackSnapshot() {
        viewModelScope.launch {
            MediaPlaybackService.playbackSnapshot.collect { snap ->
                if (snap.playbackState == Player.STATE_IDLE &&
                    !snap.isPlaying &&
                    !snap.playWhenReady &&
                    snap.mediaId == null
                ) {
                    return@collect
                }
                val now = SystemClock.elapsedRealtime()
                if (snap.isPlaying || snap.playbackState == Player.STATE_ENDED) {
                    optimisticPlayRequestedAtMs = 0L
                } else if (!snap.playWhenReady &&
                    snap.playbackState == Player.STATE_READY &&
                    !isOptimisticPlayActive(now)
                ) {
                    optimisticPlayRequestedAtMs = 0L
                }
                playbackState = snap.playbackState
                if (isAppInForeground) {
                    if (now >= seekGraceUntilMs && (snap.positionMs > 0L || snap.mediaId != null)) {
                        currentPosition = snap.positionMs.coerceAtLeast(0L)
                        positionSampledAtMs = System.nanoTime() / 1_000_000.0
                    }
                    val fallbackDur = currentTrackObj?.durationMs ?: 0L
                    val resolvedDur = if (snap.durationMs > 0L && snap.durationMs != androidx.media3.common.C.TIME_UNSET) {
                        snap.durationMs
                    } else fallbackDur
                    if (resolvedDur > 0L) {
                        totalDuration = resolvedDur
                    }
                }
                isPlaying = resolveEffectivePlayingState(
                    playerIsPlaying = snap.isPlaying,
                    playWhenReady = snap.playWhenReady,
                    playbackState = snap.playbackState,
                    playbackSuppressionReason = snap.playbackSuppressionReason,
                    optimisticPlayRequestedAtMs = optimisticPlayRequestedAtMs,
                    nowMs = now
                )
            }
        }
    }

    fun setAppForeground(inForeground: Boolean) {
        isAppInForeground = inForeground
        if (inForeground) {
            runCatching {
                syncFromPlayer(resolveLiveStatePlayer())
            }
        } else {
            savePlaybackSnapshot(force = true)
        }
    }

    /**
     * Carga instantánea al abrir la app: si Room ya tiene pistas cacheadas no fuerza
     * un reescaneo lento en cada inicio; solo escanea cuando la biblioteca está vacía o se fuerza.
     */
    fun ensureLibraryLoadedOnLaunch(forceRescan: Boolean = false) {
        viewModelScope.launch(Dispatchers.IO) {
            val cachedCount = runCatching { trackDao.getAllTracks().size }.getOrDefault(0)
            if (shouldTriggerLaunchLibraryScan(cachedCount, forceRescan)) {
                withContext(Dispatchers.Main) {
                    purgeJunkAndRescan()
                }
            } else {
                loadTracks(autoScanIfEmpty = false)
            }
        }
    }

    private fun resolveDefaultMusicRootPath(): String {
        val pubMusic = runCatching { Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC) }.getOrNull()
        val extRoot = runCatching { Environment.getExternalStorageDirectory() }.getOrNull()
        val downloadsMusicas = extRoot?.let { File(it, "Download/musicas") }
        return when {
            pubMusic != null && pubMusic.exists() && pubMusic.isDirectory -> File(pubMusic, "Izem").absolutePath
            downloadsMusicas != null && downloadsMusicas.exists() && downloadsMusicas.isDirectory -> downloadsMusicas.absolutePath
            else -> File(getApplication<Application>().filesDir, "izem_demo").absolutePath
        }
    }

    fun getSuggestedMusicPaths(): List<Pair<String, String>> {
        val extRoot = runCatching { Environment.getExternalStorageDirectory() }.getOrNull()
        val pubMusic = runCatching { Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC) }.getOrNull()
        val pubDownloads = runCatching { Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS) }.getOrNull()
        val list = mutableListOf<Pair<String, String>>()
        if (pubMusic != null) {
            list += "Música / Izem (Recomendado)" to File(pubMusic, "Izem").absolutePath
            list += "Carpeta Música (/Music)" to pubMusic.absolutePath
        }
        val dlMusicas = pubDownloads?.let { File(it, "musicas") } ?: extRoot?.let { File(it, "Download/musicas") }
        if (dlMusicas != null) {
            list += "Descargas / musicas" to dlMusicas.absolutePath
        }
        if (pubDownloads != null) {
            list += "Descargas (/Download)" to pubDownloads.absolutePath
        }
        return list.distinctBy { it.second }
    }

    fun setCustomMusicRootPath(path: String) {
        val clean = path.trim()
        if (clean.isBlank()) return
        selectedMusicRootPath = clean
        prefs.edit().putString("selected_music_root_path", clean).apply()
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { File(clean).mkdirs() }
            purgeJunkAndRescan()
        }
    }

    private fun observeAudioSessionId() {
        viewModelScope.launch {
            MediaPlaybackService.audioSessionId.collect { sessionId ->
                activeAudioSessionId = sessionId
                if (sessionId > 0) {
                    initHardwareEqualizer(sessionId)
                }
            }
        }
    }

    private fun cleanSortKey(input: String): String {
        val normalized = Normalizer.normalize(input.trim(), Normalizer.Form.NFD)
            .replace(Regex("\\p{InCombiningDiacriticalMarks}+"), "")
            .lowercase()
        val stripped = normalized.replace(Regex("^[^a-z0-9]+"), "")
        return stripped.ifEmpty { normalized }
    }

    fun naturalOrderKey(uriOrName: String): String {
        val name = try {
            URLDecoder.decode(uriOrName.substringAfterLast("/"), "UTF-8")
        } catch (_: Exception) {
            uriOrName.substringAfterLast("/")
        }
        val match = Regex("^(\\d+)").find(name)
        return if (match != null) {
            match.groupValues[1].padStart(6, '0') + "_" + name.lowercase()
        } else {
            name.lowercase()
        }
    }

    fun cleanMetadataText(input: String?): String {
        if (input.isNullOrBlank()) return ""
        return CatalogDeduplicator.repairMojibakeSafely(input)
    }

    fun extractTrackNumber(rawTrack: String?, fileName: String?, uriString: String): Int {
        val parsed = CatalogDeduplicator.parseTrackNumber(rawTrack)
        if (parsed > 0) return parsed
        val name = fileName ?: Uri.parse(uriString).lastPathSegment ?: ""
        val decoded = try { URLDecoder.decode(name, "UTF-8") } catch (_: Exception) { name }
        val base = decoded.substringBeforeLast(".")
        Regex("^\\d+[-_](\\d{1,3})[\\s._-]+").find(base)?.let {
            it.groupValues.getOrNull(1)?.toIntOrNull()?.let { n -> if (n > 0) return n }
        }
        Regex("^(\\d{1,3})[\\s._-]+").find(base)?.let {
            it.groupValues.getOrNull(1)?.toIntOrNull()?.let { n -> if (n > 0) return n }
        }
        return 0
    }

    fun extractDiscNumber(rawDisc: String?, fileName: String?, uriString: String): Int {
        if (!rawDisc.isNullOrBlank()) {
            val num = rawDisc.substringBefore("/").trim().toIntOrNull()
            if (num != null && num > 0) return num
        }
        val name = fileName ?: Uri.parse(uriString).lastPathSegment ?: ""
        val decoded = try { URLDecoder.decode(name, "UTF-8") } catch (_: Exception) { name }
        val base = decoded.substringBeforeLast(".")
        Regex("^(\\d+)[-_]\\d{1,3}[\\s._-]+").find(base)?.let {
            it.groupValues.getOrNull(1)?.toIntOrNull()?.let { n -> if (n > 0) return n }
        }
        val lower = uriString.lowercase()
        Regex("(?:cd|disc|disco)[%20_\\s-]*(\\d+)").find(lower)?.let {
            it.groupValues.getOrNull(1)?.toIntOrNull()?.let { n -> if (n > 0) return n }
        }
        return 1
    }

    fun getAlbumTracks(albumName: String): List<TrackEntity> {
        val normTarget = CatalogDeduplicator.normalizeGroupingText(cleanMetadataText(albumName))
        val grouped = CatalogDeduplicator.groupTracksIntoAlbums(
            tracks = trackList,
            naturalOrderFn = { naturalOrderKey(it) }
        )
        return grouped.firstOrNull {
            CatalogDeduplicator.normalizeGroupingText(it.name) == normTarget
        }?.tracks ?: emptyList()
    }

    private fun sortTracks(list: List<TrackEntity>, order: TrackSortOrder): List<TrackEntity> {
        return when (order) {
            TrackSortOrder.TITLE_ASC -> list.sortedWith(
                compareBy<TrackEntity> { cleanSortKey(it.title) }
                    .thenBy { cleanSortKey(it.artist) }
            )
            TrackSortOrder.TITLE_DESC -> list.sortedWith(
                compareByDescending<TrackEntity> { cleanSortKey(it.title) }
                    .thenBy { cleanSortKey(it.artist) }
            )
            TrackSortOrder.ARTIST_ASC -> list.sortedWith(
                compareBy<TrackEntity> { cleanSortKey(it.artist) }
                    .thenBy { cleanSortKey(it.album) }
                    .thenBy { it.discNumber }
                    .thenBy { if (it.trackNumber > 0) it.trackNumber else Int.MAX_VALUE }
                    .thenBy { naturalOrderKey(it.uri) }
                    .thenBy { cleanSortKey(it.title) }
            )
            TrackSortOrder.ALBUM_ASC -> list.sortedWith(
                compareBy<TrackEntity> { cleanSortKey(it.album) }
                    .thenBy { it.discNumber }
                    .thenBy { if (it.trackNumber > 0) it.trackNumber else Int.MAX_VALUE }
                    .thenBy { naturalOrderKey(it.uri) }
                    .thenBy { cleanSortKey(it.title) }
            )
            TrackSortOrder.YEAR_DESC -> list.sortedWith(
                compareByDescending<TrackEntity> {
                    it.year.toIntOrNull() ?: 0
                }.thenBy { cleanSortKey(it.title) }
            )
        }
    }

    fun updateSortOrder(newOrder: TrackSortOrder) {
        sortOrder = newOrder
        prefs.edit().putString("track_sort_order", newOrder.name).apply()
        trackList = sortTracks(trackList, newOrder)
    }

    private fun loadPersistedPlaylists() {
        val defaultNames = "Favoritos Izem|Sesión Nocturna"
        val rawNames = prefs.getString("saved_playlists", defaultNames) ?: defaultNames
        val names = rawNames.split("|").map { it.trim() }.filter { it.isNotBlank() }.distinct()
        playlistNames.clear()
        playlistNames.addAll(if (names.isEmpty()) listOf("Favoritos Izem", "Sesión Nocturna") else names)
        playlistCoversMap.clear()
        playlistDescriptionsMap.clear()
        playlistTagsMap.clear()
        playlistNames.forEach { name ->
            playlistSongsMap[name] = prefs.getString("pl_songs_$name", "") ?: ""
            val cover = prefs.getString("pl_cover_$name", "").orEmpty()
            if (cover.isNotBlank()) playlistCoversMap[name] = cover
            val desc = prefs.getString("pl_desc_$name", "").orEmpty()
            if (desc.isNotBlank()) playlistDescriptionsMap[name] = desc
            val tags = prefs.getString("pl_tags_$name", "").orEmpty()
            if (tags.isNotBlank()) playlistTagsMap[name] = tags
        }
    }

    private fun loadPersistedUserProfile(): IzemUserProfile {
        val created = prefs.getLong("profile_created_ms", 0L).let {
            if (it > 0L) it else System.currentTimeMillis().also { now ->
                prefs.edit().putLong("profile_created_ms", now).apply()
            }
        }
        return IzemUserProfile(
            displayName = prefs.getString("profile_display_name", "Mi Estudio Izem").orEmpty().ifBlank { "Mi Estudio Izem" },
            handle = normalizeUserHandle(prefs.getString("profile_handle", "@izem").orEmpty()).ifBlank { "@izem" },
            bio = prefs.getString("profile_bio", "Mi colección personal · 100% local").orEmpty().ifBlank { "Mi colección personal · 100% local" },
            avatarPath = prefs.getString("profile_avatar_path", "").orEmpty(),
            signatureQuote = prefs.getString("profile_quote", "").orEmpty(),
            createdAtMs = created
        )
    }

    fun updateUserProfile(
        displayName: String,
        handle: String,
        bio: String,
        signatureQuote: String,
        newAvatarUri: String?
    ) {
        val cleanName = displayName.trim().take(48).ifEmpty { "Mi Estudio Izem" }
        val cleanHandle = normalizeUserHandle(handle).ifEmpty { "@izem" }
        val cleanBio = bio.trim().take(180).ifEmpty { "Mi colección personal · 100% local" }
        val cleanQuote = signatureQuote.trim().take(120)

        if (newAvatarUri == null) {
            val next = userProfile.copy(
                displayName = cleanName,
                handle = cleanHandle,
                bio = cleanBio,
                signatureQuote = cleanQuote
            )
            userProfile = next
            prefs.edit()
                .putString("profile_display_name", next.displayName)
                .putString("profile_handle", next.handle)
                .putString("profile_bio", next.bio)
                .putString("profile_quote", next.signatureQuote)
                .apply()
            return
        }

        if (newAvatarUri.isBlank()) {
            val next = userProfile.copy(
                displayName = cleanName,
                handle = cleanHandle,
                bio = cleanBio,
                signatureQuote = cleanQuote,
                avatarPath = ""
            )
            userProfile = next
            prefs.edit()
                .putString("profile_display_name", next.displayName)
                .putString("profile_handle", next.handle)
                .putString("profile_bio", next.bio)
                .putString("profile_quote", next.signatureQuote)
                .remove("profile_avatar_path")
                .apply()
            return
        }

        viewModelScope.launch(Dispatchers.IO) {
            val savedPath = copyCustomArtworkToInternal(newAvatarUri, "profile_avatar_${System.currentTimeMillis()}")
                ?: userProfile.avatarPath
            val next = userProfile.copy(
                displayName = cleanName,
                handle = cleanHandle,
                bio = cleanBio,
                signatureQuote = cleanQuote,
                avatarPath = savedPath
            )
            withContext(Dispatchers.Main) { userProfile = next }
            prefs.edit()
                .putString("profile_display_name", next.displayName)
                .putString("profile_handle", next.handle)
                .putString("profile_bio", next.bio)
                .putString("profile_quote", next.signatureQuote)
                .putString("profile_avatar_path", next.avatarPath)
                .apply()
        }
    }

    fun updatePlaylistDetails(
        oldName: String,
        newName: String,
        description: String,
        tags: String,
        newCoverUri: String? = null
    ): String {
        val cleanOld = oldName.trim()
        val isProtected = cleanOld == "Favoritos Izem"
        val cleanNew = if (isProtected) cleanOld else newName.trim().replace("|", "").ifBlank { cleanOld }
        val cleanDesc = description.trim().take(240)
        val cleanTags = tags.trim().take(120)

        val editor = prefs.edit()
        val targetKey = if (cleanNew != cleanOld && !playlistNames.contains(cleanNew)) {
            val idx = playlistNames.indexOf(cleanOld)
            if (idx >= 0) playlistNames[idx] = cleanNew
            val songs = playlistSongsMap.remove(cleanOld).orEmpty()
            playlistSongsMap[cleanNew] = songs
            val oldCover = playlistCoversMap.remove(cleanOld)
            if (!oldCover.isNullOrBlank()) {
                playlistCoversMap[cleanNew] = oldCover
                editor.putString("pl_cover_$cleanNew", oldCover)
            }
            playlistDescriptionsMap.remove(cleanOld)
            playlistTagsMap.remove(cleanOld)
            editor.remove("pl_songs_$cleanOld")
                .remove("pl_cover_$cleanOld")
                .remove("pl_desc_$cleanOld")
                .remove("pl_tags_$cleanOld")
                .putString("saved_playlists", playlistNames.joinToString("|"))
                .putString("pl_songs_$cleanNew", songs)
            cleanNew
        } else cleanOld

        if (cleanDesc.isNotBlank()) {
            playlistDescriptionsMap[targetKey] = cleanDesc
            editor.putString("pl_desc_$targetKey", cleanDesc)
        } else {
            playlistDescriptionsMap.remove(targetKey)
            editor.remove("pl_desc_$targetKey")
        }
        if (cleanTags.isNotBlank()) {
            playlistTagsMap[targetKey] = cleanTags
            editor.putString("pl_tags_$targetKey", cleanTags)
        } else {
            playlistTagsMap.remove(targetKey)
            editor.remove("pl_tags_$targetKey")
        }
        editor.apply()

        if (newCoverUri != null) {
            setPlaylistCustomCover(targetKey, newCoverUri.ifBlank { null })
        }
        return targetKey
    }

    fun createCustomCuratedPlaylist(
        name: String,
        description: String,
        tags: String,
        coverUri: String?,
        tracks: List<TrackEntity>
    ): String {
        val base = name.trim().replace("|", "").ifBlank { "Playlist Curada Izem" }
        createPlaylistWithTracks(base, tracks)
        return updatePlaylistDetails(
            oldName = base,
            newName = base,
            description = description,
            tags = tags,
            newCoverUri = coverUri
        )
    }

    fun addTracksBatchToPlaylist(playlistName: String, tracks: List<TrackEntity>) {
        tracks.forEach { addTrackToPlaylist(playlistName, it.title) }
    }

    fun createPlaylist(name: String) {
        val clean = name.trim().replace("|", "")
        if (clean.isNotEmpty() && !playlistNames.contains(clean)) {
            playlistNames.add(clean)
            playlistSongsMap[clean] = ""
            prefs.edit()
                .putString("saved_playlists", playlistNames.joinToString("|"))
                .putString("pl_songs_$clean", "")
                .apply()
        }
    }

    fun createPlaylistWithTracks(name: String, tracks: List<TrackEntity>): Int {
        val clean = name.trim().replace("|", "").ifBlank { "Mi Playlist Izem" }
        createPlaylist(clean)
        var addedCount = 0
        tracks.forEach { track ->
            if (addTrackToPlaylist(clean, track.title)) {
                addedCount++
            }
        }
        return addedCount
    }

    fun setPlaylistCustomCover(playlistName: String, sourceUriString: String?) {
        val cleanName = playlistName.trim()
        if (cleanName.isBlank()) return
        if (sourceUriString.isNullOrBlank()) {
            playlistCoversMap.remove(cleanName)
            prefs.edit().remove("pl_cover_$cleanName").apply()
            return
        }
        viewModelScope.launch(Dispatchers.IO) {
            val savedPath = copyCustomArtworkToInternal(sourceUriString, "pl_cover_${cleanName.hashCode()}")
            if (savedPath != null) {
                withContext(Dispatchers.Main) {
                    playlistCoversMap[cleanName] = savedPath
                }
                prefs.edit().putString("pl_cover_$cleanName", savedPath).apply()
            }
        }
    }

    fun movePlaylistTrack(playlistName: String, fromIndex: Int, toIndex: Int) {
        val cleanName = playlistName.trim()
        val current = (playlistSongsMap[cleanName] ?: "")
            .split("|")
            .filter { it.isNotBlank() }
            .toMutableList()
        if (fromIndex !in current.indices || toIndex !in current.indices || fromIndex == toIndex) return
        val item = current.removeAt(fromIndex)
        current.add(toIndex, item)
        val joined = current.joinToString("|")
        playlistSongsMap[cleanName] = joined
        prefs.edit().putString("pl_songs_$cleanName", joined).apply()
    }

    private fun sanitizePlaylistEntry(title: String): String = sanitizePlaylistEntryTitle(title)

    fun isTrackFavorite(title: String): Boolean {
        val cleanTitle = sanitizePlaylistEntry(title)
        if (cleanTitle.isBlank()) return false
        val favKey = if (playlistNames.contains("Favoritos Izem")) "Favoritos Izem" else playlistNames.firstOrNull() ?: "Favoritos Izem"
        val favs = (playlistSongsMap[favKey] ?: "").split("|").filter { it.isNotBlank() }
        return favs.contains(cleanTitle)
    }

    fun toggleTrackFavorite(title: String): Boolean {
        val cleanTitle = sanitizePlaylistEntry(title)
        if (cleanTitle.isBlank()) return false
        val favKey = if (playlistNames.contains("Favoritos Izem")) "Favoritos Izem" else "Favoritos Izem"
        if (!playlistNames.contains(favKey)) {
            playlistNames.add(0, favKey)
        }
        val current = (playlistSongsMap[favKey] ?: "")
            .split("|")
            .filter { it.isNotBlank() }
            .toMutableList()
        val nowFav = if (current.contains(cleanTitle)) {
            current.remove(cleanTitle)
            false
        } else {
            current.add(cleanTitle)
            true
        }
        val joined = current.joinToString("|")
        playlistSongsMap[favKey] = joined
        prefs.edit()
            .putString("saved_playlists", playlistNames.joinToString("|"))
            .putString("pl_songs_$favKey", joined)
            .apply()

        viewModelScope.launch(Dispatchers.IO) {
            try {
                trackDao.getAllTracks()
                    .filter { sanitizePlaylistEntry(it.title) == cleanTitle || it.title == title }
                    .forEach { tr ->
                        if (tr.isFavorite != nowFav) {
                            trackDao.updateTrack(tr.copy(isFavorite = nowFav))
                        }
                    }
            } catch (_: Exception) {}
        }
        // Keep in-memory trackList, currentQueue & currentTrackObj immediately in sync
        trackList = trackList.map { tr ->
            if (sanitizePlaylistEntry(tr.title) == cleanTitle || tr.title == title) tr.copy(isFavorite = nowFav) else tr
        }
        currentQueue = currentQueue.map { tr ->
            if (sanitizePlaylistEntry(tr.title) == cleanTitle || tr.title == title) tr.copy(isFavorite = nowFav) else tr
        }
        currentTrackObj?.let { active ->
            if (sanitizePlaylistEntry(active.title) == cleanTitle || active.title == title) {
                currentTrackObj = active.copy(isFavorite = nowFav)
            }
        }
        val activeClean = sanitizePlaylistEntry(trackTitle)
        if (cleanTitle == activeClean || title == trackTitle) {
            IzemWidgetHelper.updateAllWidgets(
                context = getApplication(),
                overrideTitle = trackTitle,
                overrideArtist = trackArtist,
                overrideArtUri = trackAlbumArt,
                overrideIsPlaying = isPlaying,
                overrideAlbum = trackAlbum,
                overrideYear = trackYear,
                overrideFormat = trackFormat,
                overrideIsFavorite = nowFav
            )
        }
        return nowFav
    }

    fun addTrackToPlaylist(playlistName: String, title: String): Boolean {
        val cleanName = sanitizePlaylistEntry(playlistName)
        val cleanTitle = sanitizePlaylistEntry(title)
        if (cleanName.isBlank() || cleanTitle.isBlank()) return false

        val current = (playlistSongsMap[cleanName] ?: "")
            .split("|")
            .filter { it.isNotBlank() }
            .toMutableList()

        if (!current.contains(cleanTitle)) {
            current.add(cleanTitle)
            val joined = current.joinToString("|")
            playlistSongsMap[cleanName] = joined
            prefs.edit().putString("pl_songs_$cleanName", joined).apply()
            return true
        }
        return false
    }

    fun removeTrackFromPlaylist(playlistName: String, title: String): Boolean {
        val cleanName = sanitizePlaylistEntry(playlistName)
        val cleanTitle = sanitizePlaylistEntry(title)
        if (cleanName.isBlank() || cleanTitle.isBlank()) return false

        val current = (playlistSongsMap[cleanName] ?: "")
            .split("|")
            .filter { it.isNotBlank() }
            .toMutableList()

        if (current.contains(cleanTitle)) {
            current.remove(cleanTitle)
            val joined = current.joinToString("|")
            playlistSongsMap[cleanName] = joined
            prefs.edit().putString("pl_songs_$cleanName", joined).apply()
            return true
        }
        return false
    }

    fun isTrackInPlaylist(playlistName: String, title: String): Boolean {
        val cleanName = sanitizePlaylistEntry(playlistName)
        val cleanTitle = sanitizePlaylistEntry(title)
        if (cleanName.isBlank() || cleanTitle.isBlank()) return false
        val current = (playlistSongsMap[cleanName] ?: "")
            .split("|")
            .filter { it.isNotBlank() }
        return current.contains(cleanTitle)
    }

    fun setWrappedTrackingEnabled(enabled: Boolean, deleteExistingStats: Boolean) {
        wrappedEnabled = enabled
        studioPrefs.edit().putBoolean("wrapped_enabled", enabled).apply()
        if (!enabled) {
            sessionTracker.reset()
        }
        if (deleteExistingStats) {
            clearPlaybackHistory()
        }
    }

    fun clearPlaybackHistory() {
        sessionTracker.reset()
        viewModelScope.launch(Dispatchers.IO) {
            try {
                historyDao.clearHistory()
                trackDao.getAllTracks().forEach { t ->
                    if (t.playCount > 0) trackDao.updateTrack(t.copy(playCount = 0))
                }
            } catch (_: Exception) {}
            refreshWrappedOverview()
        }
    }

    fun selectWrappedPeriod(period: WrappedPeriod) {
        wrappedPeriod = period
        refreshWrappedOverview()
    }

    fun refreshWrappedOverview() {
        val selected = wrappedPeriod
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val allEvents = historyDao.getAllEvents()
                val earliest = historyDao.getEarliestTimestamp()
                val summary = WrappedSessionTracker.computeOverviewFromEvents(
                    events = allEvents,
                    period = selected,
                    earliestRecordedMs = earliest,
                    catalog = trackList
                )
                withContext(Dispatchers.Main) {
                    wrappedOverview = summary
                }
            } catch (_: Exception) {}
        }
    }

    fun updateTrackMetadataOverride(
        uri: String,
        newTitle: String,
        newArtist: String,
        newAlbum: String,
        newYear: String,
        newTrackNum: Int,
        newDiscNum: Int,
        newGenre: String = "",
        customArtUriString: String? = null
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            val existing = trackDao.getTrackByUri(uri) ?: return@launch
            val savedArtPath = if (!customArtUriString.isNullOrBlank()) {
                copyCustomArtworkToInternal(customArtUriString, "manual_art_${uri.hashCode()}")
            } else null

            val cleanTitle = newTitle.trim().ifEmpty { existing.title }
            val cleanArtist = newArtist.trim().ifEmpty { "Artista desconocido" }
            val cleanAlbum = newAlbum.trim().ifEmpty { "Álbum local" }
            val cleanYear = CatalogDeduplicator.sanitizeVerifiedYear(newYear)
            val cleanGenre = newGenre.trim()

            val updated = existing.copy(
                title = cleanTitle,
                artist = cleanArtist,
                album = cleanAlbum,
                year = cleanYear,
                trackNumber = newTrackNum.coerceAtLeast(0),
                discNumber = newDiscNum.coerceAtLeast(1),
                genre = cleanGenre,
                albumArtPath = savedArtPath ?: existing.albumArtPath,
                isManuallyEdited = true
            )
            trackDao.updateTrack(updated)

            withContext(Dispatchers.Main) {
                val oldCleanTitle = sanitizePlaylistEntry(existing.title)
                val newCleanTitle = sanitizePlaylistEntry(cleanTitle)
                if (oldCleanTitle.isNotBlank() && newCleanTitle.isNotBlank() && oldCleanTitle != newCleanTitle) {
                    val editor = prefs.edit()
                    var changedPlaylists = false
                    playlistNames.forEach { pName ->
                        val songs = (playlistSongsMap[pName] ?: "").split("|").filter { it.isNotBlank() }
                        if (songs.any { it == oldCleanTitle || it == existing.title }) {
                            val updatedSongs = songs.map { if (it == oldCleanTitle || it == existing.title) newCleanTitle else it }.distinct()
                            val joined = updatedSongs.joinToString("|")
                            playlistSongsMap[pName] = joined
                            editor.putString("pl_songs_$pName", joined)
                            changedPlaylists = true
                        }
                    }
                    if (changedPlaylists) editor.apply()
                }
                val idx = trackList.indexOfFirst { it.uri == uri }
                if (idx >= 0) {
                    val m = trackList.toMutableList()
                    m[idx] = updated
                    trackList = sortTracks(m, sortOrder)
                }
                val qIdx = currentQueue.indexOfFirst { it.uri == uri }
                if (qIdx >= 0) {
                    val qM = currentQueue.toMutableList()
                    qM[qIdx] = updated
                    currentQueue = qM
                }
                if (currentTrackObj?.uri == uri) {
                    currentTrackObj = updated
                    trackTitle = updated.title
                    trackArtist = updated.artist
                    trackAlbum = updated.album
                    trackYear = updated.year
                    trackGenre = updated.genre
                    trackAlbumArt = updated.albumArtPath
                    IzemWidgetHelper.updateAllWidgets(
                        context = getApplication(),
                        overrideTitle = updated.title,
                        overrideArtist = updated.artist,
                        overrideArtUri = updated.albumArtPath,
                        overrideIsPlaying = isPlaying,
                        overrideAlbum = updated.album,
                        overrideYear = updated.year,
                        overrideFormat = updated.format,
                        overrideIsFavorite = isTrackFavorite(updated.title)
                    )
                }
            }
        }
    }

    /**
     * Batch online metadata enricher: scans tracks missing album, year, genre, or artwork
     * and enriches them automatically via iTunes Search API (zero API key, Dispatchers.IO).
     * Never overwrites tracks that were manually edited by the user.
     */
    suspend fun enrichMissingMetadataOnline(
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> }
    ): Pair<Int, Int> = withContext(Dispatchers.IO) {
        val snapshot = trackDao.getAllTracks()
        val candidates = snapshot.filter { t ->
            !t.isManuallyEdited && (
                t.album.isBlank() || t.album.equals("Álbum local", true) ||
                    t.year.isBlank() || t.year == "----" || t.year == "Sin año" ||
                    t.genre.isBlank() ||
                    t.albumArtPath.isNullOrBlank()
                )
        }
        val total = candidates.size
        if (total == 0) {
            withContext(Dispatchers.Main) { onProgress(0, 0) }
            return@withContext 0 to 0
        }
        var updatedCount = 0
        val context = getApplication<Application>()
        candidates.forEachIndexed { index, track ->
            val found = OnlineMetadataEnricher.searchMetadataOnline(
                title = track.title,
                artist = track.artist,
                album = track.album,
                limit = 2
            ).firstOrNull()
            if (found != null) {
                val downloadedArt = if (track.albumArtPath.isNullOrBlank() && !found.artworkUrl600.isNullOrBlank()) {
                    OnlineMetadataEnricher.downloadArtworkToCache(context, found.artworkUrl600, track.uri)
                } else null
                val nextAlbum = if (track.album.isBlank() || track.album.equals("Álbum local", true)) {
                    found.album.ifBlank { track.album }
                } else track.album
                val nextYear = if (track.year.isBlank() || track.year == "----" || track.year == "Sin año") {
                    CatalogDeduplicator.sanitizeVerifiedYear(found.year).ifBlank { track.year }
                } else track.year
                val nextGenre = if (track.genre.isBlank()) found.genre.ifBlank { track.genre } else track.genre
                val nextTrackNo = if (track.trackNumber <= 0 && found.trackNumber > 0) found.trackNumber else track.trackNumber
                val nextArt = downloadedArt ?: track.albumArtPath

                val changed = nextAlbum != track.album ||
                    nextYear != track.year ||
                    nextGenre != track.genre ||
                    nextTrackNo != track.trackNumber ||
                    nextArt != track.albumArtPath
                if (changed) {
                    val updated = track.copy(
                        album = nextAlbum,
                        year = nextYear,
                        genre = nextGenre,
                        trackNumber = nextTrackNo,
                        albumArtPath = nextArt
                    )
                    trackDao.updateTrack(updated)
                    updatedCount++
                    withContext(Dispatchers.Main) {
                        val idx = trackList.indexOfFirst { it.uri == track.uri }
                        if (idx >= 0) {
                            val m = trackList.toMutableList()
                            m[idx] = updated
                            trackList = sortTracks(m, sortOrder)
                        }
                        if (currentTrackObj?.uri == track.uri) {
                            currentTrackObj = updated
                            trackAlbum = updated.album
                            trackYear = updated.year
                            trackGenre = updated.genre
                            trackAlbumArt = updated.albumArtPath
                        }
                    }
                }
            }
            withContext(Dispatchers.Main) { onProgress(index + 1, total) }
            kotlinx.coroutines.delay(250L)
        }
        updatedCount to total
    }

    private fun copyCustomArtworkToInternal(sourceUriString: String, filePrefix: String): String? {
        return try {
            val context = getApplication<Application>()
            val uri = Uri.parse(sourceUriString)
            val bytes = when (uri.scheme) {
                "content" -> context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
                "file" -> File(uri.path ?: "").takeIf { it.exists() }?.readBytes()
                else -> File(sourceUriString).takeIf { it.exists() }?.readBytes()
            } ?: return null
            val outFile = File(context.filesDir, "$filePrefix.jpg")
            outFile.writeBytes(bytes)
            Uri.fromFile(outFile).toString()
        } catch (_: Exception) {
            null
        }
    }

    fun deletePlaylist(name: String) {
        val cleanName = name.trim()
        if (cleanName == "Favoritos Izem") return
        playlistNames.remove(cleanName)
        playlistSongsMap.remove(cleanName)
        playlistCoversMap.remove(cleanName)
        playlistDescriptionsMap.remove(cleanName)
        playlistTagsMap.remove(cleanName)
        prefs.edit()
            .putString("saved_playlists", playlistNames.joinToString("|"))
            .remove("pl_songs_$cleanName")
            .remove("pl_cover_$cleanName")
            .remove("pl_desc_$cleanName")
            .remove("pl_tags_$cleanName")
            .apply()
    }

    fun cycleSleepTimer() {
        val nextMinutes = when (sleepTimerRemainingMinutes) {
            0 -> 15
            15 -> 30
            30 -> 60
            else -> 0
        }
        setSleepTimer(nextMinutes)
    }

    private fun cancelOngoingTransitions() {
        djTransitionJob?.cancel()
        crossfadeJob?.cancel()
        gaplessPauseJob?.cancel()
        MediaPlaybackService.instance?.cancelActiveDjTransition(
            restoreSpeed = playbackSpeed,
            restorePitch = playbackPitch,
            restoreRepeatMode = if (isRepeatOne) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_ALL
        )
        isCrossfading = false
    }

    fun setSleepTimer(minutes: Int) {
        setSleepTimerMinutes(minutes)
    }

    fun setSleepTimerMinutes(minutes: Int) {
        sleepTimerJob?.cancel()
        MediaPlaybackService.instance?.resetSleepFadeGain()
        cozyAmbienceEngine.setSleepFadeGain(1.0f)
        val clampedMin = minutes.coerceAtLeast(0)
        if (clampedMin <= 0) {
            sleepTimerRemainingMinutes = 0
            sleepTimerState = SleepTimerUiState()
            return
        }
        startSleepCountdownSeconds(clampedMin * 60)
    }

    fun extendSleepTimer(extraMinutes: Int = 5) {
        if (sleepTimerState.mode == SleepTimerMode.COUNTDOWN) {
            val nextSeconds = (sleepTimerState.remainingSeconds + extraMinutes * 60).coerceAtLeast(60)
            sleepTimerJob?.cancel()
            MediaPlaybackService.instance?.resetSleepFadeGain()
            cozyAmbienceEngine.setSleepFadeGain(1.0f)
            startSleepCountdownSeconds(nextSeconds)
        } else {
            setSleepTimerMinutes(extraMinutes.coerceAtLeast(5))
        }
    }

    fun setSleepTimerEndOfTrack() {
        sleepTimerJob?.cancel()
        MediaPlaybackService.instance?.resetSleepFadeGain()
        cozyAmbienceEngine.setSleepFadeGain(1.0f)
        sleepTimerRemainingMinutes = 0
        sleepTimerState = SleepTimerUiState(
            mode = SleepTimerMode.END_OF_TRACK,
            remainingSeconds = ((totalDuration - currentPosition).coerceAtLeast(0L) / 1000L).toInt(),
            targetAlbumName = trackAlbum
        )
    }

    fun setSleepTimerEndOfAlbum() {
        sleepTimerJob?.cancel()
        MediaPlaybackService.instance?.resetSleepFadeGain()
        cozyAmbienceEngine.setSleepFadeGain(1.0f)
        val activeQueue = if (currentQueue.isNotEmpty()) currentQueue else filteredTrackList.ifEmpty { trackList }
        val activeIdx = currentTrackObj?.let { tr -> activeQueue.indexOfFirst { it.uri == tr.uri } } ?: currentTrackIndex
        val remainingInAlbum = countRemainingTracksInAlbum(activeQueue, activeIdx)
        sleepTimerRemainingMinutes = 0
        sleepTimerState = SleepTimerUiState(
            mode = SleepTimerMode.END_OF_ALBUM,
            remainingSeconds = ((totalDuration - currentPosition).coerceAtLeast(0L) / 1000L).toInt(),
            remainingAlbumTracks = remainingInAlbum,
            targetAlbumName = trackAlbum
        )
    }

    fun cancelSleepTimer() {
        sleepTimerJob?.cancel()
        MediaPlaybackService.instance?.resetSleepFadeGain()
        cozyAmbienceEngine.setSleepFadeGain(1.0f)
        sleepTimerRemainingMinutes = 0
        sleepTimerState = SleepTimerUiState()
    }

    private fun startSleepCountdownSeconds(totalSeconds: Int) {
        val safeTotal = totalSeconds.coerceAtLeast(1)
        val endClockMs = SystemClock.elapsedRealtime() + safeTotal * 1000L
        sleepTimerRemainingMinutes = ((safeTotal + 59) / 60)
        sleepTimerState = SleepTimerUiState(
            mode = SleepTimerMode.COUNTDOWN,
            remainingSeconds = safeTotal,
            totalSeconds = safeTotal
        )
        sleepTimerJob = viewModelScope.launch {
            while (true) {
                val now = SystemClock.elapsedRealtime()
                val remainingMs = (endClockMs - now).coerceAtLeast(0L)
                if (remainingMs <= 0L) break

                val remSec = ((remainingMs + 999L) / 1000L).toInt()
                sleepTimerRemainingMinutes = ((remSec + 59) / 60).coerceAtLeast(1)

                if (remainingMs <= ANALOG_SLEEP_FADE_DURATION_MS) {
                    val fadeProg = (1f - (remainingMs.toFloat() / ANALOG_SLEEP_FADE_DURATION_MS.toFloat())).coerceIn(0f, 1f)
                    val gain = computeAnalogFadeGain(fadeProg)
                    MediaPlaybackService.instance?.setSleepFadeGain(gain)
                    cozyAmbienceEngine.setSleepFadeGain(gain)
                    sleepTimerState = SleepTimerUiState(
                        mode = SleepTimerMode.COUNTDOWN,
                        remainingSeconds = remSec,
                        totalSeconds = safeTotal,
                        isFadingOut = true,
                        fadeProgress = fadeProg
                    )
                    delay(40.milliseconds)
                } else {
                    sleepTimerState = SleepTimerUiState(
                        mode = SleepTimerMode.COUNTDOWN,
                        remainingSeconds = remSec,
                        totalSeconds = safeTotal,
                        isFadingOut = false,
                        fadeProgress = 0f
                    )
                    val nextWaitMs = minOf(500L, (remainingMs - ANALOG_SLEEP_FADE_DURATION_MS).coerceAtLeast(40L))
                    delay(nextWaitMs.milliseconds)
                }
            }
            finishSleepTimerPause()
        }
    }

    private suspend fun finishSleepTimerPause() {
        sleepTimerRemainingMinutes = 0
        sleepTimerState = SleepTimerUiState()
        optimisticPlayRequestedAtMs = 0L
        isPlaying = false
        cancelOngoingTransitions()
        MediaPlaybackService.instance?.setSleepFadeGain(0f)
        cozyAmbienceEngine.setSleepFadeGain(0f)
        cozyAmbienceEngine.setPlaybackActive(false)
        resolveCommandPlayer()?.pause()
        savePlaybackSnapshot(force = true)
        delay(120.milliseconds)
        MediaPlaybackService.instance?.resetSleepFadeGain()
        cozyAmbienceEngine.setSleepFadeGain(1.0f)
    }

    fun clearLyricsCache() {
        val context = getApplication<Application>()
        viewModelScope.launch(Dispatchers.IO) {
            try {
                context.filesDir.listFiles()?.forEach { file ->
                    if (file.name.startsWith("lrc_")) {
                        file.delete()
                    }
                }
            } catch (_: Exception) {}
        }
    }

    // ---- Audio / DSP Engine ----

    private fun initHardwareEqualizer(audioSessionId: Int) {
        if (audioSessionId <= 0) return
        if (hardwareEqualizer != null && currentAudioSessionId == audioSessionId) {
            applyEqualizerBandsToHardware()
            return
        }
        // Liberar primero los efectos anteriores para no dejar instancias huérfanas tras un Peer-Role Swap
        runCatching { hardwareEqualizer?.release() }
        hardwareEqualizer = null
        runCatching { bassBoost?.release() }
        bassBoost = null
        runCatching { loudnessEnhancer?.release() }
        loudnessEnhancer = null
        currentAudioSessionId = audioSessionId

        var createdEq: Equalizer? = null
        try {
            createdEq = Equalizer(0, audioSessionId)
            createdEq.enabled = eqEnabled
            hardwareEqualizer = createdEq
            applyEqualizerBandsToHardware()
        } catch (_: Exception) {
            runCatching { createdEq?.release() }
            hardwareEqualizer = null
        }

        initHardwareEffects(audioSessionId)
    }

    private fun initHardwareEffects(audioSessionId: Int) {
        if (audioSessionId <= 0) return
        var createdBass: BassBoost? = null
        try {
            createdBass = BassBoost(0, audioSessionId)
            createdBass.enabled = vinylWarmthEnabled
            if (vinylWarmthEnabled) {
                createdBass.setStrength(550.toShort())
            }
            bassBoost = createdBass
        } catch (_: Exception) {
            runCatching { createdBass?.release() }
            bassBoost = null
        }

        var createdLoudness: LoudnessEnhancer? = null
        try {
            // ReplayGain/EBU R128 se procesa ahora de forma real en ReplayGainAudioProcessor;
            // mantenemos LoudnessEnhancer inactivo en neutral para no aplicar ganancia fija artificial.
            createdLoudness = LoudnessEnhancer(audioSessionId)
            createdLoudness.enabled = false
            loudnessEnhancer = createdLoudness
        } catch (_: Exception) {
            runCatching { createdLoudness?.release() }
            loudnessEnhancer = null
        }
    }

    fun updateGaplessEnabled(enabled: Boolean) {
        gaplessEnabled = enabled
        studioPrefs.edit().putBoolean("gapless_enabled", enabled).apply()
    }

    fun updateCozyAmbience(
        rainEnabled: Boolean,
        rainVolume: Float,
        crackleEnabled: Boolean,
        crackleVolume: Float
    ) {
        cozyAmbienceEngine.configure(
            rainEnabled = rainEnabled,
            rainVolume = rainVolume,
            crackleEnabled = crackleEnabled,
            crackleVolume = crackleVolume
        )
        cozyAmbienceEngine.setPlaybackActive(isPlaying)
    }

    private fun syncDjStandbyResources() {
        val active = djStyle != DjTransitionStyle.OFF && crossfadeSeconds > 0
        MediaPlaybackService.instance?.setDjAutoMixStandbyEnabled(active)
    }

    fun updateCrossfadeSeconds(sec: Int) {
        val clamped = sec.coerceIn(0, 10)
        crossfadeSeconds = clamped
        studioPrefs.edit().putInt("crossfade_sec", clamped).apply()
        syncDjStandbyResources()
    }

    val isAutoMixEnabled: Boolean
        get() = djStyle != DjTransitionStyle.OFF && crossfadeSeconds > 0

    fun toggleAutoMix(enabled: Boolean) {
        if (enabled) {
            djStyle = DjTransitionStyle.AUTO
            if (crossfadeSeconds <= 0) {
                crossfadeSeconds = 6
                studioPrefs.edit().putInt("crossfade_sec", 6).apply()
            }
            studioPrefs.edit().putString("dj_transition_style", DjTransitionStyle.AUTO.name).apply()
        } else {
            djStyle = DjTransitionStyle.OFF
            studioPrefs.edit().putString("dj_transition_style", DjTransitionStyle.OFF.name).apply()
        }
        syncDjStandbyResources()
    }

    fun updateDjStyle(style: DjTransitionStyle) {
        djStyle = style
        val ed = studioPrefs.edit().putString("dj_transition_style", style.name)
        if (style != DjTransitionStyle.OFF && crossfadeSeconds <= 0) {
            crossfadeSeconds = 6
            ed.putInt("crossfade_sec", 6)
        }
        ed.apply()
        syncDjStandbyResources()
    }

    fun updateReplayGain(enabled: Boolean) {
        val targetMode = if (enabled) {
            val savedNonOff = ReplayGainMode.entries.find {
                it.name == studioPrefs.getString("replay_gain_last_active_mode", ReplayGainMode.AUTO.name)
            }?.takeIf { it != ReplayGainMode.OFF } ?: ReplayGainMode.AUTO
            savedNonOff
        } else {
            ReplayGainMode.OFF
        }
        updateReplayGainMode(targetMode)
    }

    fun updateReplayGainMode(mode: ReplayGainMode) {
        replayGainMode = mode
        replayGainEnabled = mode != ReplayGainMode.OFF
        studioPrefs.edit().apply {
            putBoolean("replay_gain", replayGainEnabled)
            putString("replay_gain_mode", mode.name)
            if (mode != ReplayGainMode.OFF) {
                putString("replay_gain_last_active_mode", mode.name)
            }
            apply()
        }
        applyReplayGainForTrack(currentTrackObj)
    }

    private fun isSequentialAlbumPlaybackContext(queue: List<TrackEntity>, index: Int, track: TrackEntity): Boolean {
        val albumKey = track.album.trim().lowercase()
        if (albumKey.isBlank() || queue.size <= 1) return false
        val prevSame = index > 0 && queue.getOrNull(index - 1)?.album?.trim()?.lowercase() == albumKey
        val nextSame = index >= 0 && index + 1 < queue.size && queue.getOrNull(index + 1)?.album?.trim()?.lowercase() == albumKey
        return prevSame || nextSame
    }

    fun applyReplayGainForTrack(track: TrackEntity?) {
        replayGainJob?.cancel()
        if (track == null || replayGainMode == ReplayGainMode.OFF) {
            activeReplayGainDb = 0f
            MediaPlaybackService.instance?.setActiveReplayGainLinear(1.0f)
            return
        }
        val activeQueue = if (currentQueue.isNotEmpty()) currentQueue else filteredTrackList.ifEmpty { trackList }
        val activeIdx = activeQueue.indexOfFirst { it.uri == track.uri }.takeIf { it >= 0 } ?: currentTrackIndex
        val sequentialAlbum = isSequentialAlbumPlaybackContext(activeQueue, activeIdx, track)
        val modeSnapshot = replayGainMode

        replayGainJob = viewModelScope.launch(Dispatchers.IO) {
            val app = getApplication<Application>()
            val embeddedTags = runCatching {
                DirectAudioTagReader.readFromUri(app, track.uri, fileSizeBytes = track.fileSizeBytes)
            }.getOrNull()
            val rgMeta = EbuR128Analyzer.analyzeOrGetCached(
                context = app,
                uriString = track.uri,
                fileSizeBytes = track.fileSizeBytes,
                embeddedTags = embeddedTags
            )
            val gainDb = ReplayGainCalculator.computeEffectiveGainDb(
                meta = rgMeta,
                mode = modeSnapshot,
                isSequentialAlbumContext = sequentialAlbum
            )
            val linear = ReplayGainCalculator.dbToLinear(gainDb)
            MediaPlaybackService.instance?.setActiveReplayGainLinear(linear)
            withContext(Dispatchers.Main) {
                if (currentTrackObj?.uri == track.uri) {
                    activeReplayGainDb = gainDb
                }
            }
        }
    }

    // ---- Interactive Queue Engine ----

    fun enqueuePlayNext(track: TrackEntity) {
        val baseQueue = currentQueue.ifEmpty { filteredTrackList.ifEmpty { trackList } }
        if (baseQueue.isEmpty() || currentTrackObj == null) {
            playTrack(track, listOf(track))
            return
        }
        val res = IzemQueueMutator.playNext(baseQueue, currentTrackIndex, manualUpNextCount, track)
        applyQueueMutationResult(res, insertedTrack = track)
    }

    fun enqueueAddToQueue(track: TrackEntity) {
        val baseQueue = currentQueue.ifEmpty { filteredTrackList.ifEmpty { trackList } }
        if (baseQueue.isEmpty() || currentTrackObj == null) {
            playTrack(track, listOf(track))
            return
        }
        val res = IzemQueueMutator.addToQueueEnd(baseQueue, currentTrackIndex, manualUpNextCount, track)
        applyQueueMutationResult(res, insertedTrack = track)
    }

    fun moveUpcomingQueueItem(fromUpcomingIdx: Int, toUpcomingIdx: Int) {
        if (currentQueue.isEmpty()) return
        val res = IzemQueueMutator.moveUpcoming(
            queue = currentQueue,
            currentIndex = currentTrackIndex,
            manualUpNextCount = manualUpNextCount,
            fromUpcomingIdx = fromUpcomingIdx,
            toUpcomingIdx = toUpcomingIdx
        )
        applyQueueMutationResult(res)
    }

    fun removeUpcomingQueueItem(upcomingIdx: Int) {
        if (currentQueue.isEmpty()) return
        val res = IzemQueueMutator.removeUpcoming(
            queue = currentQueue,
            currentIndex = currentTrackIndex,
            manualUpNextCount = manualUpNextCount,
            upcomingIdx = upcomingIdx
        )
        applyQueueMutationResult(res)
    }

    fun clearManualUpNext() {
        if (currentQueue.isEmpty() || manualUpNextCount <= 0) {
            manualUpNextCount = 0
            return
        }
        val removeCount = manualUpNextCount
        val anchorStart = if (currentTrackIndex >= 0) currentTrackIndex + 1 else 0
        val res = IzemQueueMutator.clearManualUpNext(currentQueue, currentTrackIndex, manualUpNextCount)
        currentQueue = res.queue
        manualUpNextCount = 0

        val player = resolveCommandPlayer() ?: return
        runCatching {
            val winStart = anchorStart - playerWindowStartIndex
            repeat(removeCount) {
                if (winStart in 0 until player.mediaItemCount) {
                    player.removeMediaItem(winStart)
                }
            }
        }
        savePlaybackSnapshot(force = true)
    }

    private fun applyQueueMutationResult(res: QueueMutationResult, insertedTrack: TrackEntity? = null) {
        currentQueue = res.queue
        currentTrackIndex = res.currentIndex
        manualUpNextCount = res.manualUpNextCount

        val player = resolveCommandPlayer()
        if (player != null) {
            runCatching {
                when {
                    res.movedFromQueueIndex != null && res.movedToQueueIndex != null -> {
                        val fromWin = res.movedFromQueueIndex - playerWindowStartIndex
                        val toWin = res.movedToQueueIndex - playerWindowStartIndex
                        if (fromWin in 0 until player.mediaItemCount && toWin in 0 until player.mediaItemCount) {
                            player.moveMediaItem(fromWin, toWin)
                        }
                    }
                    else -> {
                        val remIdx = res.removedQueueIndex
                        if (remIdx != null) {
                            val remWin = remIdx - playerWindowStartIndex
                            if (remWin in 0 until player.mediaItemCount) {
                                player.removeMediaItem(remWin)
                            }
                        }
                        val insIdx = res.insertedQueueIndex
                        if (insIdx != null && insertedTrack != null) {
                            val insWin = insIdx - playerWindowStartIndex
                            if (insWin in 0..player.mediaItemCount) {
                                player.addMediaItem(insWin, buildSafeMediaItem(insertedTrack))
                            }
                        }
                    }
                }
            }
        }

        if (sleepTimerState.mode == SleepTimerMode.END_OF_ALBUM) {
            sleepTimerState = sleepTimerState.copy(
                remainingAlbumTracks = countRemainingTracksInAlbum(res.queue, res.currentIndex)
            )
        }
        savePlaybackSnapshot(force = true)
    }

    fun updateVinylWarmth(enabled: Boolean) {
        vinylWarmthEnabled = enabled
        studioPrefs.edit().putBoolean("vinyl_warmth", enabled).apply()
        try {
            bassBoost?.enabled = enabled
            if (enabled) {
                bassBoost?.setStrength(550.toShort())
            }
        } catch (_: Exception) {}
    }

    fun performCrossfadeTransition(onSwitch: () -> Unit) {
        val player = controller
        val sec = crossfadeSeconds
        if (player == null || sec <= 0 || !player.isPlaying) {
            onSwitch()
            return
        }
        crossfadeJob?.cancel()
        crossfadeJob = viewModelScope.launch {
            if (isCrossfading) {
                return@launch
            }
            isCrossfading = true
            try {
                val fadeSteps = 10
                val halfDurationMs = ((sec * 1000L) / 2L).coerceIn(180L, 1200L)
                val stepDelay = halfDurationMs / fadeSteps

                for (i in fadeSteps downTo 1) {
                    player.volume = (i.toFloat() / fadeSteps)
                    delay(stepDelay)
                }

                onSwitch()

                for (i in 1..fadeSteps) {
                    player.volume = (i.toFloat() / fadeSteps)
                    delay(stepDelay)
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
            } finally {
                player.volume = 1.0f
                isCrossfading = false
            }
        }
    }

    fun setEqualizerEnabled(enabled: Boolean) {
        eqEnabled = enabled
        prefs.edit().putBoolean("eq_enabled", enabled).apply()
        try {
            hardwareEqualizer?.enabled = enabled
        } catch (_: Exception) {}
    }

    fun setEqualizerBand(index: Int, gainDb: Float) {
        if (index !in 0..4) return
        val clamped = gainDb.coerceIn(-12f, 12f)
        eqBandGainsDb[index] = clamped
        eqPresetName = "Personalizado"
        prefs.edit()
            .putFloat("eq_b$index", clamped)
            .putString("eq_preset", eqPresetName)
            .apply()
        applyEqualizerBandsToHardware()
    }

    fun applyEqualizerPreset(preset: String) {
        val target = when (preset) {
            "Izem Studio" -> listOf(2.5f, 1.2f, 0.0f, 1.8f, 3.0f)
            "Graves" -> listOf(6.5f, 4.0f, 0.0f, 1.0f, 2.0f)
            "Voces" -> listOf(-1.5f, 1.5f, 5.0f, 4.0f, 1.5f)
            "Acústico" -> listOf(3.0f, 2.0f, 0.5f, 3.0f, 4.0f)
            "Cálido" -> listOf(3.5f, 2.5f, 0.0f, -1.5f, -3.0f)
            else -> listOf(0f, 0f, 0f, 0f, 0f)
        }
        eqPresetName = preset
        val editor = prefs.edit().putString("eq_preset", preset)
        target.forEachIndexed { idx, db ->
            eqBandGainsDb[idx] = db
            editor.putFloat("eq_b$idx", db)
        }
        editor.apply()
        applyEqualizerBandsToHardware()
    }

    private fun loadPersistedSoundProfiles() {
        customSoundProfiles.clear()
        val raw = prefs.getString("custom_sound_profiles_v1", "") ?: ""
        customSoundProfiles.addAll(deserializeCustomProfiles(raw))
        AudioOutputRoute.entries.forEach { route ->
            val key = "route_profile_${route.id}"
            val fallback = IzemSoundProfileCatalog.defaultProfileIdForRoute(route)
            routeAssignedProfiles[route] = prefs.getString(key, fallback) ?: fallback
        }
    }

    private fun persistCustomSoundProfiles() {
        val encoded = serializeCustomProfiles(customSoundProfiles.toList())
        prefs.edit().putString("custom_sound_profiles_v1", encoded).apply()
    }

    private fun registerAudioRouteMonitor() {
        val am = audioManagerRef ?: return
        refreshActiveOutputRoute(applyIfAuto = false)
        try {
            val cb = object : AudioDeviceCallback() {
                override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
                    refreshActiveOutputRoute(applyIfAuto = true)
                }

                override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
                    refreshActiveOutputRoute(applyIfAuto = true)
                }
            }
            audioDeviceCallback = cb
            am.registerAudioDeviceCallback(cb, android.os.Handler(android.os.Looper.getMainLooper()))
        } catch (_: Exception) {
            // Entornos de compatibilidad (p.ej. Win.apk) pueden no implementar AudioDeviceCallback
        }
    }

    private fun unregisterAudioRouteMonitor() {
        val am = audioManagerRef ?: return
        val cb = audioDeviceCallback ?: return
        try {
            am.unregisterAudioDeviceCallback(cb)
        } catch (_: Exception) {}
        audioDeviceCallback = null
    }

    private fun refreshActiveOutputRoute(applyIfAuto: Boolean) {
        val am = audioManagerRef ?: return
        val detected = try {
            val types = am.getDevices(AudioManager.GET_DEVICES_OUTPUTS).map { it.type }.toIntArray()
            classifyOutputDeviceTypes(types)
        } catch (_: Exception) {
            AudioOutputRoute.SPEAKER
        }
        val changed = detected != activeOutputRoute
        activeOutputRoute = detected
        if (applyIfAuto && autoProfileByRouteEnabled && changed) {
            val assignedId = routeAssignedProfiles[detected]
                ?: IzemSoundProfileCatalog.defaultProfileIdForRoute(detected)
            val profile = IzemSoundProfileCatalog.findById(assignedId, customSoundProfiles)
            if (profile != null) {
                applySoundProfile(profile, bindToCurrentRoute = false)
            }
        }
    }

    fun activeSoundProfileName(): String =
        IzemSoundProfileCatalog.findById(activeProfileId, customSoundProfiles)?.name ?: "Personalizado"

    fun setAutoProfileByRoute(enabled: Boolean) {
        autoProfileByRouteEnabled = enabled
        prefs.edit().putBoolean("auto_profile_by_route", enabled).apply()
        if (enabled) {
            refreshActiveOutputRoute(applyIfAuto = false)
            val assignedId = routeAssignedProfiles[activeOutputRoute]
                ?: IzemSoundProfileCatalog.defaultProfileIdForRoute(activeOutputRoute)
            val profile = IzemSoundProfileCatalog.findById(assignedId, customSoundProfiles)
            if (profile != null) {
                applySoundProfile(profile, bindToCurrentRoute = false)
            }
        }
    }

    fun assignProfileToRoute(route: AudioOutputRoute, profileId: String) {
        routeAssignedProfiles[route] = profileId
        prefs.edit().putString("route_profile_${route.id}", profileId).apply()
        if (autoProfileByRouteEnabled && route == activeOutputRoute) {
            IzemSoundProfileCatalog.findById(profileId, customSoundProfiles)?.let {
                applySoundProfile(it, bindToCurrentRoute = false)
            }
        }
    }

    fun applySoundProfile(profile: IzemSoundProfile, bindToCurrentRoute: Boolean = false) {
        activeProfileId = profile.id
        eqEnabled = profile.eqEnabled
        eqPresetName = profile.eqPresetName
        val editor = prefs.edit()
            .putString("active_sound_profile_id", profile.id)
            .putBoolean("eq_enabled", profile.eqEnabled)
            .putString("eq_preset", profile.eqPresetName)
        for (idx in 0..4) {
            val g = profile.eqBandsDb.getOrElse(idx) { 0f }.coerceIn(-12f, 12f)
            eqBandGainsDb[idx] = g
            editor.putFloat("eq_b$idx", g)
        }
        editor.apply()
        applyEqualizerBandsToHardware()
        updateVinylWarmth(profile.vinylWarmth)
        updateReplayGainMode(profile.replayGainMode)
        updateCrossfadeSeconds(profile.crossfadeSec)
        if (bindToCurrentRoute) {
            assignProfileToRoute(activeOutputRoute, profile.id)
        }
    }

    fun saveCurrentAsCustomProfile(name: String) {
        val clean = name.trim().take(28)
        if (clean.isEmpty()) return
        val id = "custom_${System.currentTimeMillis()}"
        val profile = IzemSoundProfile(
            id = id,
            name = clean,
            subtitle = "Guardado desde ${activeOutputRoute.shortBadge}",
            eqEnabled = eqEnabled,
            eqPresetName = clean,
            eqBandsDb = eqBandGainsDb.toList(),
            vinylWarmth = vinylWarmthEnabled,
            replayGainMode = replayGainMode,
            crossfadeSec = crossfadeSeconds,
            isCustom = true
        )
        customSoundProfiles.add(profile)
        activeProfileId = id
        prefs.edit().putString("active_sound_profile_id", id).apply()
        persistCustomSoundProfiles()
    }

    fun deleteCustomProfile(profileId: String) {
        customSoundProfiles.removeAll { it.id == profileId }
        AudioOutputRoute.entries.forEach { route ->
            if (routeAssignedProfiles[route] == profileId) {
                val fallback = IzemSoundProfileCatalog.defaultProfileIdForRoute(route)
                routeAssignedProfiles[route] = fallback
                prefs.edit().putString("route_profile_${route.id}", fallback).apply()
            }
        }
        if (activeProfileId == profileId) {
            activeProfileId = "izem_studio"
            prefs.edit().putString("active_sound_profile_id", activeProfileId).apply()
        }
        persistCustomSoundProfiles()
    }

    private fun applyEqualizerBandsToHardware() {
        val eq = hardwareEqualizer ?: return
        try {
            eq.enabled = eqEnabled
            val numBands = eq.numberOfBands.toInt()
            if (numBands <= 0) return
            val range = eq.bandLevelRange
            val minMb = range[0].toInt()
            val maxMb = range[1].toInt()

            for (bandIdx in 0 until numBands) {
                val mappedUiIndex = ((bandIdx.toFloat() / numBands.coerceAtLeast(1)) * 5f)
                    .toInt()
                    .coerceIn(0, 4)
                val targetMillibels = (eqBandGainsDb[mappedUiIndex] * 100f)
                    .roundToInt()
                    .coerceIn(minMb, maxMb)
                    .toShort()
                eq.setBandLevel(bandIdx.toShort(), targetMillibels)
            }
        } catch (_: Exception) {}
    }

    fun adjustLyricsOffset(deltaMs: Long) {
        lyricsOffsetMs = (lyricsOffsetMs + deltaMs).coerceIn(-5000L, 5000L)
        val key = lyricsOffsetPrefKeyForTrack(currentTrackObj?.uri)
        prefs.edit().putLong(key, lyricsOffsetMs).apply()
    }

    fun resetLyricsOffset() {
        lyricsOffsetMs = 0L
        val key = lyricsOffsetPrefKeyForTrack(currentTrackObj?.uri)
        prefs.edit().putLong(key, 0L).apply()
    }

    private fun connectController() {
        val application = getApplication<Application>()
        try {
            val sessionToken = SessionToken(
                application,
                ComponentName(application, MediaPlaybackService::class.java)
            )
            controllerFuture = MediaController.Builder(application, sessionToken).buildAsync().apply {
                addListener({
                    try {
                        controller = this.get()
                        controller?.repeatMode = Player.REPEAT_MODE_ALL
                        applyPlaybackParameters()
                        applyEqualizerBandsToHardware()
                        syncDjStandbyResources()
                        setupControllerListener()
                        startTrackingProgress()
                        val pendingTrackReq = pendingPlayRequest
                        val pendingToggle = pendingTogglePlayOnConnect
                        pendingPlayRequest = null
                        pendingTogglePlayOnConnect = false
                        if (pendingTrackReq != null) {
                            playTrack(pendingTrackReq.first, pendingTrackReq.second)
                        } else {
                            restoreOrSyncActiveControllerState()
                            applyReplayGainForTrack(currentTrackObj)
                            if (pendingToggle) {
                                togglePlayPause()
                            }
                        }
                    } catch (e: Exception) {
                        e.printStackTrace()
                    }
                }, ContextCompat.getMainExecutor(application))
            }
        } catch (e: Exception) {
            e.printStackTrace()
        }
    }

    private fun restoreOrSyncActiveControllerState() {
        val player = resolveLiveStatePlayer() ?: return
        val currentMedia = player.currentMediaItem
        if (currentMedia != null) {
            val matched = trackList.firstOrNull { it.uri == currentMedia.mediaId }
            if (matched != null) {
                currentTrackObj = matched
                updateCurrentTrackMetadata(matched, trackList.indexOf(matched))
            }
            syncFromPlayer(player)
            return
        }

        val lastUri = prefs.getString("last_track_uri", null)
        if (lastUri.isNullOrBlank()) return
        val savedPos = prefs.getLong("last_position_ms", 0L).coerceAtLeast(0L)
        val savedQueueRaw = prefs.getString("last_queue_uris", "").orEmpty()
        val savedManualUpNext = prefs.getInt("last_manual_up_next_count", 0).coerceAtLeast(0)
        val savedRepeatOne = prefs.getBoolean("last_repeat_one", false)

        viewModelScope.launch(Dispatchers.IO) {
            val all = trackDao.getAllTracks()
            if (all.isEmpty()) return@launch
            val savedQueueUris = savedQueueRaw.split("\n").filter { it.isNotBlank() }
            val byUri = all.associateBy { it.uri }
            val restoredQueue = savedQueueUris.mapNotNull { byUri[it] }.ifEmpty {
                sortTracks(all, sortOrder)
            }
            val targetTrack = byUri[lastUri] ?: return@launch
            val targetIdx = restoredQueue.indexOfFirst { it.uri == targetTrack.uri }.coerceAtLeast(0)
            val maxUpcoming = (restoredQueue.size - targetIdx - 1).coerceAtLeast(0)

            withContext(Dispatchers.Main) {
                isRestoringPersistedState = true
                currentQueue = restoredQueue
                manualUpNextCount = savedManualUpNext.coerceAtMost(maxUpcoming)
                isRepeatOne = savedRepeatOne
                updateCurrentTrackMetadata(targetTrack, targetIdx)
                val windowed = buildWindowedMediaQueue(restoredQueue, targetIdx)
                try {
                    player.setMediaItems(windowed.first, windowed.second, savedPos)
                    player.repeatMode = if (savedRepeatOne) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_ALL
                    player.prepare()
                    // Restore strictly in paused state (never auto-play on app cold launch!)
                    isPlaying = false
                    currentPosition = savedPos
                    positionSampledAtMs = System.nanoTime() / 1_000_000.0
                    positionDiscontinuity++
                    totalDuration = targetTrack.durationMs.coerceAtLeast(savedPos)
                } catch (_: Exception) {}
                isRestoringPersistedState = false
            }
        }
    }

    private fun savePlaybackSnapshot(force: Boolean = false) {
        val uri = currentTrackObj?.uri ?: return
        if (!force && isRestoringPersistedState) return
        val pos = currentPosition.coerceAtLeast(0L)
        val queueJoined = currentQueue.take(150).joinToString("\n") { it.uri }
        prefs.edit()
            .putString("last_track_uri", uri)
            .putLong("last_position_ms", pos)
            .putString("last_queue_uris", queueJoined)
            .putInt("last_manual_up_next_count", manualUpNextCount.coerceAtLeast(0))
            .putBoolean("last_repeat_one", isRepeatOne)
            .apply()
    }

    override fun onCleared() {
        try {
            savePlaybackSnapshot(force = true)
            flushListeningSessionBlockingAsync(updateUi = false)
            techExtractorJob?.cancel()
            djAnalysisJob?.cancel()
            djTransitionJob?.cancel()
            crossfadeJob?.cancel()
            tempoUnlockJob?.cancel()
            sleepTimerJob?.cancel()
            replayGainJob?.cancel()
            gaplessPauseJob?.cancel()
            MediaPlaybackService.instance?.resetSleepFadeGain()
            unregisterAudioRouteMonitor()
            cozyAmbienceEngine.release()
            bassBoost?.release()
            loudnessEnhancer?.release()
            hardwareEqualizer?.release()
            controllerFuture?.let { MediaController.releaseFuture(it) }
            controller?.release()
        } catch (_: Exception) {}
        super.onCleared()
    }

    private fun flushListeningSessionBlockingAsync(updateUi: Boolean = true) {
        val session = sessionTracker.flushSession(SystemClock.elapsedRealtime()) ?: return
        persistCompletedSession(session, updateUi = updateUi)
    }

    private fun persistCompletedSession(
        session: com.example.miplayerv13.data.CompletedListeningSession,
        updateUi: Boolean = true
    ) {
        if (!wrappedEnabled) return
        persistenceScope.launch {
            try {
                historyDao.insertEvent(
                    PlaybackHistoryEvent(
                        trackUri = session.trackUri,
                        title = session.title,
                        artist = session.artist,
                        album = session.album,
                        year = session.year,
                        durationMs = session.durationMs,
                        listenedMs = session.listenedMs,
                        timestampMs = System.currentTimeMillis(),
                        genre = session.genre,
                        countsAsPlay = session.countsAsPlay
                    )
                )
                if (session.countsAsPlay) {
                    trackDao.incrementPlayCount(session.trackUri)
                }
                if (updateUi) {
                    val allEvents = historyDao.getAllEvents()
                    val earliest = historyDao.getEarliestTimestamp()
                    val updatedSummary = WrappedSessionTracker.computeOverviewFromEvents(
                        events = allEvents,
                        period = wrappedPeriod,
                        earliestRecordedMs = earliest,
                        catalog = trackList
                    )
                    withContext(Dispatchers.Main) {
                        wrappedOverview = updatedSummary
                    }
                }
            } catch (_: Exception) {}
        }
    }

    fun updateSearchQuery(query: String) {
        searchQuery = query
    }

    fun setSpeedMetric(newSpeed: Float) {
        tempoUnlockJob?.cancel()
        val rounded = ((newSpeed.coerceIn(0.25f, 2.50f) * 100f).roundToInt()) / 100f
        playbackSpeed = rounded
        prefs.edit().putFloat("dsp_speed", rounded).apply()
        applyPlaybackParameters()
    }

    fun setPitchMetric(newPitch: Float) {
        val rounded = ((newPitch.coerceIn(0.50f, 2.00f) * 100f).roundToInt()) / 100f
        playbackPitch = rounded
        prefs.edit().putFloat("dsp_pitch", rounded).apply()
        applyPlaybackParameters()
    }

    fun resetSpeedAndPitch() {
        tempoUnlockJob?.cancel()
        playbackSpeed = 1.00f
        playbackPitch = 1.00f
        prefs.edit()
            .putFloat("dsp_speed", 1.00f)
            .putFloat("dsp_pitch", 1.00f)
            .apply()
        applyPlaybackParameters()
    }

    private fun applyPlaybackParameters(overrideSpeed: Float? = null) {
        try {
            val effSpeed = (overrideSpeed ?: playbackSpeed).coerceIn(0.25f, 2.50f)
            resolveCommandPlayer()?.playbackParameters = PlaybackParameters(effSpeed, playbackPitch)
        } catch (_: Exception) {}
    }

    private fun recordWrappedHeartbeat(playingNow: Boolean) {
        val activeTrack = currentTrackObj ?: return
        val dur = totalDuration.coerceAtLeast(activeTrack.durationMs)
        val completed = sessionTracker.onPlaybackHeartbeat(
            trackUri = activeTrack.uri,
            title = trackTitle,
            artist = trackArtist,
            album = trackAlbum,
            year = trackYear,
            genre = trackGenre,
            durationMs = dur,
            isPlaying = playingNow,
            nowClockMs = SystemClock.elapsedRealtime(),
            trackingEnabled = wrappedEnabled
        )
        if (completed != null) {
            persistCompletedSession(completed)
        }
    }

    private fun setupControllerListener() {
        controller?.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) {
                val now = SystemClock.elapsedRealtime()
                val p = resolveLiveStatePlayer()
                if (playing) {
                    optimisticPlayRequestedAtMs = 0L
                    isPlaying = true
                    streamingErrorMessage = null
                    retriedStreamUri = null
                } else if (p == null || (!p.playWhenReady && p.playbackState != Player.STATE_BUFFERING && !isOptimisticPlayActive(now))) {
                    optimisticPlayRequestedAtMs = 0L
                    isPlaying = false
                } else {
                    isPlaying = resolveEffectivePlayingState(
                        playerIsPlaying = false,
                        playWhenReady = p.playWhenReady,
                        playbackState = p.playbackState,
                        playbackSuppressionReason = p.playbackSuppressionReason,
                        optimisticPlayRequestedAtMs = optimisticPlayRequestedAtMs,
                        nowMs = now
                    )
                }
                recordWrappedHeartbeat(playing)
                if (!playing && !isPlaying) {
                    savePlaybackSnapshot(force = true)
                }
                if (isPlaying) {
                    val sessionId = MediaPlaybackService.audioSessionId.value
                    if (sessionId > 0) {
                        initHardwareEqualizer(sessionId)
                    } else {
                        applyEqualizerBandsToHardware()
                    }
                }
                if (trackTitle.isNotBlank()) {
                    IzemWidgetHelper.updateAllWidgets(
                        context = getApplication(),
                        overrideTitle = trackTitle,
                        overrideArtist = trackArtist,
                        overrideArtUri = trackAlbumArt,
                        overrideIsPlaying = isPlaying,
                        overrideAlbum = trackAlbum,
                        overrideYear = trackYear,
                        overrideFormat = trackFormat,
                        overrideIsFavorite = isTrackFavorite(trackTitle)
                    )
                }
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                val p = resolveLiveStatePlayer()
                if (!playWhenReady) {
                    optimisticPlayRequestedAtMs = 0L
                    isPlaying = false
                    savePlaybackSnapshot(force = true)
                } else if (p != null) {
                    playbackState = p.playbackState
                    isPlaying = resolveEffectivePlayingState(
                        playerIsPlaying = p.isPlaying,
                        playWhenReady = true,
                        playbackState = p.playbackState,
                        playbackSuppressionReason = p.playbackSuppressionReason,
                        optimisticPlayRequestedAtMs = optimisticPlayRequestedAtMs,
                        nowMs = SystemClock.elapsedRealtime()
                    )
                } else {
                    isPlaying = true
                }
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                if (mediaItem == null) return
                val track = currentQueue.firstOrNull { it.uri == mediaItem.mediaId }
                    ?: trackList.firstOrNull { it.uri == mediaItem.mediaId }
                if (track != null && (!isCrossfading || track.uri != currentTrackObj?.uri)) {
                    val prevIndex = currentTrackIndex
                    if (currentTrackObj != null && currentTrackObj?.uri != track.uri) {
                        recordWrappedHeartbeat(resolveLiveStatePlayer()?.isPlaying == true)
                        flushListeningSessionBlockingAsync()
                    }
                    val index = currentQueue.indexOfFirst { it.uri == track.uri }.takeIf { it != -1 }
                        ?: trackList.indexOfFirst { it.uri == track.uri }.coerceAtLeast(0)
                    if (prevIndex >= 0 && index > prevIndex && manualUpNextCount > 0) {
                        manualUpNextCount = (manualUpNextCount - (index - prevIndex)).coerceAtLeast(0)
                    }

                    // Sleep timer: al terminar la canción o el álbum, pausar exactamente al cruzar el límite
                    if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) {
                        val timerMode = sleepTimerState.mode
                        val reachedEndOfTrack = timerMode == SleepTimerMode.END_OF_TRACK &&
                            currentTrackObj != null && currentTrackObj?.uri != track.uri
                        val leftTargetAlbum = timerMode == SleepTimerMode.END_OF_ALBUM &&
                            sleepTimerState.targetAlbumName.isNotBlank() &&
                            !track.album.trim().equals(sleepTimerState.targetAlbumName.trim(), ignoreCase = true)
                        if (reachedEndOfTrack || leftTargetAlbum) {
                            updateCurrentTrackMetadata(track, index)
                            savePlaybackSnapshot(force = true)
                            cancelSleepTimer()
                            optimisticPlayRequestedAtMs = 0L
                            isPlaying = false
                            resolveCommandPlayer()?.pause()
                            return
                        } else if (timerMode == SleepTimerMode.END_OF_ALBUM) {
                            val activeQ = if (currentQueue.isNotEmpty()) currentQueue else filteredTrackList.ifEmpty { trackList }
                            sleepTimerState = sleepTimerState.copy(
                                remainingAlbumTracks = countRemainingTracksInAlbum(activeQ, index)
                            )
                        }

                        if (!gaplessEnabled && !isCrossfading && sleepTimerState.mode == SleepTimerMode.OFF) {
                            gaplessPauseJob?.cancel()
                            val p = resolveCommandPlayer()
                            if (p != null && p.playWhenReady) {
                                gaplessPauseJob = viewModelScope.launch {
                                    p.pause()
                                    delay(280.milliseconds)
                                    p.play()
                                }
                            }
                        }
                    }

                    updateCurrentTrackMetadata(track, index)
                    savePlaybackSnapshot(force = true)
                }
                val sessionId = MediaPlaybackService.audioSessionId.value
                if (sessionId > 0) {
                    initHardwareEqualizer(sessionId)
                } else {
                    applyEqualizerBandsToHardware()
                }
            }

            override fun onPlaybackStateChanged(state: Int) {
                playbackState = state
                resolveLiveStatePlayer()?.let { p ->
                    val now = SystemClock.elapsedRealtime()
                    if (p.isPlaying) {
                        optimisticPlayRequestedAtMs = 0L
                    } else if (state == Player.STATE_ENDED ||
                        (state == Player.STATE_IDLE && !p.playWhenReady && !isOptimisticPlayActive(now))
                    ) {
                        optimisticPlayRequestedAtMs = 0L
                    }
                    currentPosition = p.currentPosition.coerceAtLeast(0L)
                    totalDuration = p.duration.coerceAtLeast(currentTrackObj?.durationMs ?: 0L)
                    isPlaying = resolveEffectivePlayingState(
                        playerIsPlaying = p.isPlaying,
                        playWhenReady = p.playWhenReady,
                        playbackState = state,
                        playbackSuppressionReason = p.playbackSuppressionReason,
                        optimisticPlayRequestedAtMs = optimisticPlayRequestedAtMs,
                        nowMs = now
                    )
                }
                if (state == Player.STATE_ENDED && !isCrossfading) {
                    optimisticPlayRequestedAtMs = 0L
                    isPlaying = false
                    flushListeningSessionBlockingAsync()
                    playNext()
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                optimisticPlayRequestedAtMs = 0L
                isCrossfading = false
                djTransitionJob?.cancel()
                crossfadeJob?.cancel()
                MediaPlaybackService.instance?.cancelActiveDjTransition()

                val failedTrack = currentTrackObj
                val videoId = extractYouTubeVideoId(failedTrack?.uri)
                if (failedTrack != null && videoId != null && retriedStreamUri != failedTrack.uri) {
                    retriedStreamUri = failedTrack.uri
                    streamingErrorMessage = null
                    IzemStreamResolver.invalidate(videoId)
                    val retryPlayer = resolveCommandPlayer()
                    if (retryPlayer != null) {
                        val resumeMs = currentPosition.coerceAtLeast(0L)
                        runCatching {
                            retryPlayer.setMediaItem(buildSafeMediaItem(failedTrack), resumeMs)
                            retryPlayer.prepare()
                            retryPlayer.playWhenReady = true
                            retryPlayer.play()
                            optimisticPlayRequestedAtMs = SystemClock.elapsedRealtime()
                            isPlaying = true
                            return
                        }
                    }
                }

                isPlaying = false
                if (failedTrack != null && isYouTubeStreamUri(failedTrack.uri)) {
                    streamingErrorMessage = error.cause?.message?.takeIf { it.isNotBlank() }
                        ?: error.message?.takeIf { it.isNotBlank() }
                        ?: "Streaming playback failed"
                }
                IzemWidgetHelper.updateAllWidgets(
                    context = getApplication(),
                    overrideTitle = trackTitle,
                    overrideArtist = trackArtist,
                    overrideArtUri = trackAlbumArt,
                    overrideIsPlaying = false,
                    overrideAlbum = trackAlbum,
                    overrideYear = trackYear,
                    overrideFormat = trackFormat,
                    overrideIsFavorite = isTrackFavorite(trackTitle)
                )
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int
            ) {
                currentPosition = newPosition.positionMs.coerceAtLeast(0L)
                positionSampledAtMs = System.nanoTime() / 1_000_000.0
                positionDiscontinuity++
            }
        })
    }

    private fun updateCurrentTrackMetadata(track: TrackEntity, index: Int) {
        val previousUri = currentTrackObj?.uri
        currentTrackObj = track
        currentTrackIndex = index
        if (track.uri != previousUri) {
            positionDiscontinuity++
            val trackOffsetKey = lyricsOffsetPrefKeyForTrack(track.uri)
            lyricsOffsetMs = (if (prefs.contains(trackOffsetKey)) {
                prefs.getLong(trackOffsetKey, 0L)
            } else {
                prefs.getLong("lyrics_offset_ms", 0L)
            }).coerceIn(-5000L, 5000L)
        }
        trackTitle = track.title
        trackArtist = track.artist
        trackAlbum = track.album
        trackYear = CatalogDeduplicator.sanitizeVerifiedYear(track.year)
        trackGenre = track.genre
        trackFormat = track.format
        trackAlbumArt = track.albumArtPath
        val liveDur = resolveLiveStatePlayer()?.duration?.takeIf {
            it > 0L && it != androidx.media3.common.C.TIME_UNSET
        }
        totalDuration = (liveDur ?: track.durationMs).coerceAtLeast(0L)

        // Show strictly cached real measurements or 0 ("No disponible") — never invent values!
        currentSampleRate = track.sampleRateHz
        currentBitDepth = track.bitDepth
        currentBitrateKbps = track.bitrateKbps

        techExtractorJob?.cancel()
        if (isYouTubeStreamUri(track.uri)) {
            currentTrackAnalysis = null
            nextTrackAnalysis = null
            djAnalysisJob?.cancel()
            return
        }
        techExtractorJob = viewModelScope.launch(Dispatchers.IO) {
            val resolvedArt = EmbeddedArtworkResolver.resolveArtworkUri(
                context = getApplication(),
                trackUri = track.uri,
                currentArtUri = track.albumArtPath
            )
            val extracted = AudioTechnicalInfoExtractor.extractFromUri(
                context = getApplication(),
                uriString = track.uri,
                fallbackFormat = track.format
            )
            withContext(Dispatchers.Main) {
                if (currentTrackObj?.uri == track.uri) {
                    if (resolvedArt != null && resolvedArt != trackAlbumArt) {
                        trackAlbumArt = resolvedArt
                    }
                    if (extracted.sampleRateHz > 0) currentSampleRate = extracted.sampleRateHz
                    if (extracted.bitDepth > 0) currentBitDepth = extracted.bitDepth
                    if (extracted.bitrateKbps > 0) currentBitrateKbps = extracted.bitrateKbps
                    if (extracted.formatLabel.isNotBlank() &&
                        (trackFormat.isBlank() || extracted.formatLabel == "ATMOS" || trackFormat.equals("M4A", ignoreCase = true) && extracted.formatLabel == "ALAC")
                    ) {
                        trackFormat = extracted.formatLabel
                    }
                    if (extracted.durationMs > 0L && totalDuration <= 0L) {
                        totalDuration = extracted.durationMs
                    }
                }
            }
            if (extracted.sampleRateHz > 0 || extracted.bitDepth > 0 || extracted.bitrateKbps > 0 ||
                (extracted.durationMs > 0L && track.durationMs == 0L) ||
                (resolvedArt != null && resolvedArt != track.albumArtPath)
            ) {
                try {
                    val fresh = trackDao.getTrackByUri(track.uri)
                    if (fresh != null) {
                        val updated = fresh.copy(
                            sampleRateHz = if (extracted.sampleRateHz > 0) extracted.sampleRateHz else fresh.sampleRateHz,
                            bitDepth = if (extracted.bitDepth > 0) extracted.bitDepth else fresh.bitDepth,
                            bitrateKbps = if (extracted.bitrateKbps > 0) extracted.bitrateKbps else fresh.bitrateKbps,
                            durationMs = if (extracted.durationMs > 0L && fresh.durationMs == 0L) extracted.durationMs else fresh.durationMs,
                            format = if ((fresh.format.isBlank() || extracted.formatLabel == "ATMOS" || (fresh.format.equals("M4A", ignoreCase = true) && extracted.formatLabel == "ALAC")) &&
                                extracted.formatLabel.isNotBlank()
                            ) extracted.formatLabel else fresh.format,
                            albumArtPath = if (resolvedArt != null && resolvedArt != fresh.albumArtPath) resolvedArt else fresh.albumArtPath
                        )
                        if (updated != fresh) trackDao.updateTrack(updated)
                    }
                } catch (_: Exception) {}
            }
        }

        // Calcular y aplicar ganancia ReplayGain / EBU R128 sin bloquear Main Thread
        applyReplayGainForTrack(track)

        // Pre-analizar pista actual y siguiente en segundo plano para mezcla DJ estilo BitChord
        currentTrackAnalysis = DjTrackAnalyzer.getCached(track.uri)
        val activeQueue = if (currentQueue.isNotEmpty()) currentQueue else filteredTrackList.ifEmpty { trackList }
        val qIdx = activeQueue.indexOfFirst { it.uri == track.uri }.takeIf { it >= 0 } ?: index
        val upcomingTrack = if (activeQueue.size > 1 && qIdx >= 0) {
            activeQueue[(qIdx + 1) % activeQueue.size].takeIf { it.uri != track.uri }
        } else null
        nextTrackAnalysis = upcomingTrack?.let { DjTrackAnalyzer.getCached(it.uri) }

        djAnalysisJob?.cancel()
        djAnalysisJob = viewModelScope.launch(Dispatchers.Default) {
            val app = getApplication<Application>()
            val curAnalysis = DjTrackAnalyzer.analyzeTrack(app, track.uri, track.durationMs, track.fileSizeBytes)
            val nxtAnalysis = upcomingTrack?.let { nxt ->
                DjTrackAnalyzer.analyzeTrack(app, nxt.uri, nxt.durationMs, nxt.fileSizeBytes)
            }
            withContext(Dispatchers.Main) {
                if (currentTrackObj?.uri == track.uri) {
                    currentTrackAnalysis = curAnalysis
                    nextTrackAnalysis = nxtAnalysis
                }
            }
        }
    }

    private fun buildSafeMediaItem(track: TrackEntity): MediaItem {
        val metadataBuilder = MediaMetadata.Builder()
            .setTitle(track.title)
            .setArtist(track.artist)
            .setAlbumTitle(track.album)
            .setDisplayTitle(track.title)

        track.albumArtPath?.let { path ->
            try {
                metadataBuilder.setArtworkUri(Uri.parse(path))
            } catch (_: Exception) {}
        }

        return MediaItem.Builder()
            .setMediaId(track.uri)
            .setUri(track.uri)
            .setMediaMetadata(metadataBuilder.build())
            .build()
    }

    /**
     * Windowed MediaItem queue pushed to ExoPlayer (up to 150 items centered on targetIdx)
     * so Lockscreen, Notification, Bluetooth AVRCP, HyperOS, and Android Widgets work natively.
     */
    private fun buildWindowedMediaQueue(queue: List<TrackEntity>, targetIdx: Int): Pair<List<MediaItem>, Int> {
        if (queue.isEmpty()) {
            playerWindowStartIndex = 0
            return emptyList<MediaItem>() to 0
        }
        val maxWindow = 150
        if (queue.size <= maxWindow) {
            playerWindowStartIndex = 0
            return queue.map { buildSafeMediaItem(it) } to targetIdx.coerceIn(0, queue.lastIndex)
        }
        val half = maxWindow / 2
        val start = (targetIdx - half).coerceIn(0, (queue.size - maxWindow).coerceAtLeast(0))
        val end = (start + maxWindow).coerceAtMost(queue.size)
        val slice = queue.subList(start, end)
        val relativeIdx = (targetIdx - start).coerceIn(0, slice.lastIndex)
        playerWindowStartIndex = start
        return slice.map { buildSafeMediaItem(it) } to relativeIdx
    }

    fun togglePlayPause() {
        val player = resolveCommandPlayer()
        if (player == null) {
            pendingTogglePlayOnConnect = true
            connectController()
            return
        }
        try {
            if (player.mediaItemCount == 0) {
                val fallbackTrack = currentTrackObj ?: filteredTrackList.firstOrNull() ?: trackList.firstOrNull()
                if (fallbackTrack != null) {
                    playTrack(fallbackTrack, currentQueue.ifEmpty { trackList })
                } else {
                    optimisticPlayRequestedAtMs = 0L
                    isPlaying = false
                }
                return
            }
            val currentlyPlaying = isPlaying ||
                player.isPlaying ||
                (player.playWhenReady && player.playbackState == Player.STATE_BUFFERING)
            val targetIsPlaying = !currentlyPlaying
            if (targetIsPlaying) {
                if (player.playbackState == Player.STATE_ENDED) {
                    player.seekToDefaultPosition()
                } else if (player.playbackState == Player.STATE_IDLE) {
                    player.prepare()
                }
                if (sleepTimerState.isFadingOut) {
                    cancelSleepTimer()
                } else {
                    MediaPlaybackService.instance?.resetSleepFadeGain()
                }
                // En Media3, play() es asíncrono y player.isPlaying puede seguir en false en la línea siguiente.
                optimisticPlayRequestedAtMs = SystemClock.elapsedRealtime()
                isPlaying = true
                player.playWhenReady = true
                player.play()
            } else {
                optimisticPlayRequestedAtMs = 0L
                isPlaying = false
                cancelOngoingTransitions()
                player.pause()
                savePlaybackSnapshot(force = true)
            }
            IzemWidgetHelper.updateAllWidgets(
                context = getApplication(),
                overrideTitle = trackTitle,
                overrideArtist = trackArtist,
                overrideArtUri = trackAlbumArt,
                overrideIsPlaying = targetIsPlaying,
                overrideAlbum = trackAlbum,
                overrideYear = trackYear,
                overrideFormat = trackFormat,
                overrideIsFavorite = isTrackFavorite(trackTitle)
            )
        } catch (e: Exception) {
            optimisticPlayRequestedAtMs = 0L
            isPlaying = false
            e.printStackTrace()
        }
    }

    fun toggleRepeatOne() {
        isRepeatOne = !isRepeatOne
        resolveCommandPlayer()?.repeatMode = if (isRepeatOne) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_ALL
    }

    fun playNext() {
        val activeList = if (currentQueue.isNotEmpty()) currentQueue else filteredTrackList.ifEmpty { trackList }
        if (activeList.isEmpty()) return
        val currentUri = currentTrackObj?.uri ?: ""
        val currentInActive = activeList.indexOfFirst { it.uri == currentUri }
            .takeIf { it != -1 } ?: activeList.indexOfFirst { it.title == trackTitle }
        val nextIndex = if (currentInActive == -1) 0 else (currentInActive + 1) % activeList.size
        playTrack(activeList[nextIndex], queue = null)
    }

    fun playPrevious() {
        val activeList = if (currentQueue.isNotEmpty()) currentQueue else filteredTrackList.ifEmpty { trackList }
        if (activeList.isEmpty()) return
        val p = resolveCommandPlayer()
        if (p != null && p.currentPosition > 3500L) {
            cancelOngoingTransitions()
            seekGraceUntilMs = SystemClock.elapsedRealtime() + 450L
            currentPosition = 0L
            positionSampledAtMs = System.nanoTime() / 1_000_000.0
            positionDiscontinuity++
            p.seekTo(0L)
            return
        }
        val currentUri = currentTrackObj?.uri ?: ""
        val currentInActive = activeList.indexOfFirst { it.uri == currentUri }
            .takeIf { it != -1 } ?: activeList.indexOfFirst { it.title == trackTitle }
        var prevIndex = currentInActive - 1
        if (prevIndex < 0) prevIndex = activeList.size - 1
        playTrack(activeList[prevIndex], queue = null)
    }

    fun seekTo(fraction: Float) {
        val player = resolveCommandPlayer() ?: return
        try {
            cancelOngoingTransitions()
            val liveDur = player.duration.takeIf { it > 0L && it != androidx.media3.common.C.TIME_UNSET }
            val trackDur = (currentTrackObj?.durationMs ?: 0L).takeIf { it > 0L }
            val duration = liveDur ?: trackDur ?: totalDuration
            if (duration > 0L) {
                val target = (fraction.coerceIn(0f, 1f) * duration).toLong()
                seekGraceUntilMs = SystemClock.elapsedRealtime() + 450L
                currentPosition = target
                positionSampledAtMs = System.nanoTime() / 1_000_000.0
                positionDiscontinuity++
                totalDuration = duration
                if ((duration - target) > 3_000L) {
                    autoTriggerLockUri = null
                }
                player.seekTo(target)
                savePlaybackSnapshot(force = true)
            }
        } catch (_: Exception) {}
    }

    fun formatTime(ms: Long): String {
        if (ms <= 0L) return "0:00"
        val totalSeconds = ms / 1000
        val minutes = totalSeconds / 60
        val seconds = totalSeconds % 60
        return String.format("%d:%02d", minutes, seconds)
    }

    fun loadTracks(autoScanIfEmpty: Boolean = false, forceDuringScan: Boolean = false) {
        viewModelScope.launch(Dispatchers.IO) {
            if (!forceDuringScan && isScanningActive.get()) return@launch
            val rawTracks = try {
                trackDao.getAllTracks()
            } catch (_: Exception) {
                emptyList()
            }
            if (rawTracks.isEmpty()) {
                withContext(Dispatchers.Main) {
                    trackList = emptyList()
                }
                if (autoScanIfEmpty && !isScanningActive.get()) {
                    scanMediaStore()
                }
                return@launch
            }
            // Self-heal Room: purge non-audio/corrupt entries and vanished file:// entries
            val appContext = getApplication<Application>()
            val validTracks = mutableListOf<TrackEntity>()
            rawTracks.forEach { t ->
                val isValidMeta = CatalogDeduplicator.isValidPersistedTrack(t)
                val contentMime = if (isValidMeta && t.uri.startsWith("content://") && !t.uri.contains("/audio/")) {
                    runCatching { appContext.contentResolver.getType(Uri.parse(t.uri))?.lowercase() }.getOrNull()
                } else null
                val contentName = if (isValidMeta && t.uri.startsWith("content://") && !t.uri.contains("/audio/") && !t.uri.contains(".")) {
                    runCatching { DocumentFile.fromSingleUri(appContext, Uri.parse(t.uri))?.name }.getOrNull()
                } else null
                val passesContentCheck = when {
                    contentMime != null && (contentMime.startsWith("image/") || contentMime.startsWith("video/") || contentMime.startsWith("text/")) -> false
                    contentName != null && !CatalogDeduplicator.isStrictlyAudioFile(contentName, contentMime, t.uri) -> false
                    else -> true
                }
                val fileCheckOk = if (t.uri.startsWith("file://")) {
                    val p = Uri.parse(t.uri).path
                    val exists = p != null && File(p).exists()
                    val unverifiedEmpty = exists && t.durationMs <= 0L && t.sampleRateHz == 0 && t.bitrateKbps == 0 &&
                        !DirectAudioTagReader.hasVerifiableAudioHeader(appContext, t.uri, p)
                    exists && !unverifiedEmpty
                } else {
                    true
                }
                if (isValidMeta && passesContentCheck && fileCheckOk) {
                    validTracks.add(t)
                } else {
                    runCatching { trackDao.deleteTrackByUri(t.uri) }
                }
            }
            val toUpdateInDb = mutableListOf<TrackEntity>()
            val normalized = validTracks.map { t ->
                if (t.isManuallyEdited) {
                    t
                } else {
                    val rawCleanTitle = cleanMetadataText(t.title).replace(Regex("\\s+"), " ").trim().ifEmpty { "Pista sin título" }
                    val rawCleanArtist = cleanMetadataText(t.artist).replace(Regex("\\s+"), " ").trim().ifEmpty { "Artista desconocido" }
                    val (healedArtist, healedTitle) = if (rawCleanArtist == "Artista desconocido") {
                        val (a, ti) = inferArtistAndTitleFromStem(rawCleanTitle)
                        if (a.isNotBlank() && ti.isNotBlank()) a to ti else rawCleanArtist to rawCleanTitle
                    } else {
                        rawCleanArtist to rawCleanTitle
                    }
                    val cleanTitle = healedTitle
                    val cleanArtist = healedArtist
                    val bogusAlbumNames = setOf(
                        "telegram", "telegram audio", "telegram documents", "telegram files",
                        "whatsapp audio", "musicas", "músicas", "music", "música",
                        "download", "downloads", "descargas"
                    )
                    val cleanAlbum = cleanMetadataText(t.album).replace(Regex("\\s+"), " ").trim()
                        .takeIf { it.isNotBlank() && it.lowercase() !in bogusAlbumNames } ?: "Álbum local"
                    val cleanYear = CatalogDeduplicator.sanitizeVerifiedYear(t.year)
                    val inferredTrackNum = if (t.trackNumber > 0) t.trackNumber else extractTrackNumber(null, null, t.uri)
                    val inferredDiscNum = if (t.discNumber > 0) t.discNumber else extractDiscNumber(null, null, t.uri)

                    val needsDbUpdate = t.year == "----" ||
                        t.title != cleanTitle ||
                        t.artist != cleanArtist ||
                        t.album != cleanAlbum ||
                        t.year != cleanYear ||
                        t.trackNumber != inferredTrackNum ||
                        t.discNumber != inferredDiscNum

                    val updated = t.copy(
                        title = cleanTitle,
                        artist = cleanArtist,
                        album = cleanAlbum,
                        year = cleanYear,
                        trackNumber = inferredTrackNum,
                        discNumber = inferredDiscNum
                    )
                    if (needsDbUpdate) {
                        toUpdateInDb.add(updated)
                    }
                    updated
                }
            }

            if (toUpdateInDb.isNotEmpty()) {
                try {
                    toUpdateInDb.forEach { trackDao.updateTrack(it) }
                } catch (_: Exception) {}
            }

            // Canonical safe deduplication: merges ONLY proven identical files (MediaStore vs SAF),
            // never merges distinct versions (remix/live/remaster/different duration or album).
            val (deduped, dropUris) = CatalogDeduplicator.deduplicateSafely(normalized)
            if (dropUris.isNotEmpty()) {
                try {
                    trackDao.insertTracks(deduped)
                    dropUris.forEach { trackDao.deleteTrackByUri(it) }
                } catch (_: Exception) {}
            }

            val currentOrder = TrackSortOrder.entries.find {
                it.name == prefs.getString("track_sort_order", TrackSortOrder.TITLE_ASC.name)
            } ?: TrackSortOrder.TITLE_ASC
            val sorted = sortTracks(deduped, currentOrder)
            withContext(Dispatchers.Main) {
                trackList = sorted
            }
        }
    }

    fun isAudioFile(name: String?, mimeType: String?, pathOrUri: String? = null): Boolean {
        return CatalogDeduplicator.isStrictlyAudioFile(name, mimeType, pathOrUri)
    }

    private fun saveSafFolderUri(uriString: String) {
        val ctx = getApplication<Application>()
        runCatching {
            ctx.contentResolver.takePersistableUriPermission(
                uriString.toUri(),
                Intent.FLAG_GRANT_READ_URI_PERMISSION
            )
        }
        val existing = studioPrefs.getStringSet("saved_saf_folders", emptySet())?.toMutableSet() ?: mutableSetOf()
        if (existing.add(uriString)) {
            studioPrefs.edit().putStringSet("saved_saf_folders", existing).apply()
        }
    }

    private fun recordOmittedFile(displayName: String, uriOrPath: String, reason: String, durationMs: Long = 0L) {
        viewModelScope.launch(Dispatchers.Main) {
            if (omittedTracks.none { it.uriOrPath == uriOrPath }) {
                if (omittedTracks.size >= 250) omittedTracks.removeAt(0)
                omittedTracks.add(OmittedTrackEntry(displayName, uriOrPath, reason, durationMs))
            }
        }
    }

    fun clearOmittedLog() {
        omittedTracks.clear()
    }

    fun registerAndScanDirectory(uriString: String) {
        saveSafFolderUri(uriString)
        scanDirectory(uriString)
    }

    fun purgeJunkAndRescan() {
        omittedTracks.clear()
        viewModelScope.launch(Dispatchers.IO) {
            scanMutex.withLock {
                isScanningActive.set(true)
                withContext(Dispatchers.Main) {
                    isScanning = true
                    scanProgressText = "Limpiando archivos no válidos…"
                }
                try {
                    val context = getApplication<Application>()
                    trackDao.getAllTracks().forEach { t ->
                        val invalidMeta = !CatalogDeduplicator.isValidPersistedTrack(t)
                        val invalidSafDoc = if (!invalidMeta && t.uri.startsWith("content://") && !t.uri.contains("/audio/")) {
                            val mime = runCatching { context.contentResolver.getType(Uri.parse(t.uri))?.lowercase() }.getOrNull()
                            val docName = runCatching { DocumentFile.fromSingleUri(context, Uri.parse(t.uri))?.name }.getOrNull()
                            (mime != null && (mime.startsWith("image/") || mime.startsWith("video/") || mime.startsWith("text/"))) ||
                                (docName != null && !isAudioFile(docName, mime, t.uri))
                        } else false
                        if (invalidMeta || invalidSafDoc) {
                            runCatching { trackDao.deleteTrackByUri(t.uri) }
                        }
                    }
                    runMediaStoreScanLocked()

                    val persistedSaf = runCatching {
                        context.contentResolver.persistedUriPermissions
                            .filter { it.isReadPermission }
                            .map { it.uri.toString() }
                    }.getOrDefault(emptyList())
                    val rawSavedFolders = (studioPrefs.getStringSet("saved_saf_folders", emptySet()).orEmpty() + persistedSaf)
                        .distinct()
                    val dedupedSafFolders = mutableListOf<String>()
                    val seenFolderKeys = mutableSetOf<String>()
                    for (folderUriStr in rawSavedFolders) {
                        val uri = folderUriStr.toUri()
                        val localDir = resolveTreeUriToLocalDir(context, uri)
                        val key = if (localDir != null) {
                            "dir:" + runCatching { localDir.canonicalPath }.getOrDefault(localDir.absolutePath).lowercase()
                        } else {
                            val docId = runCatching { DocumentsContract.getTreeDocumentId(uri) }.getOrNull().orEmpty()
                            val docName = runCatching { DocumentFile.fromTreeUri(context, uri)?.name }.getOrNull().orEmpty()
                            "doc:${docId.ifBlank { folderUriStr }}|${docName.lowercase()}"
                        }
                        if (seenFolderKeys.add(key)) {
                            dedupedSafFolders.add(folderUriStr)
                        }
                    }
                    if (dedupedSafFolders.isNotEmpty() || rawSavedFolders.isNotEmpty()) {
                        studioPrefs.edit().putStringSet("saved_saf_folders", dedupedSafFolders.toSet()).apply()
                    }
                    val skipShort = studioPrefs.getBoolean("skip_short", true)
                    val allExisting = trackDao.getAllTracks().toMutableList()
                    for (folderUri in dedupedSafFolders) {
                        runCatching {
                            scanSafTreeLocked(context, folderUri.toUri(), skipShort, allExisting)
                        }
                    }
                } finally {
                    isScanningActive.set(false)
                    withContext(Dispatchers.Main) {
                        isScanning = false
                        scanProgressText = ""
                        loadTracks(autoScanIfEmpty = false, forceDuringScan = true)
                    }
                }
            }
        }
    }

    fun scanMediaStore() {
        viewModelScope.launch(Dispatchers.IO) {
            scanMutex.withLock {
                isScanningActive.set(true)
                withContext(Dispatchers.Main) {
                    isScanning = true
                    scanProgressText = "Iniciando escaneo local…"
                }
                try {
                    runMediaStoreScanLocked()
                } finally {
                    isScanningActive.set(false)
                    withContext(Dispatchers.Main) {
                        isScanning = false
                        scanProgressText = ""
                        loadTracks(autoScanIfEmpty = false, forceDuringScan = true)
                    }
                }
            }
        }
    }

    private suspend fun runMediaStoreScanLocked() = withContext(Dispatchers.IO) {
        val skipShortClips = studioPrefs.getBoolean("skip_short", true)
        val context = getApplication<Application>()
        val allExistingTracks = trackDao.getAllTracks().toMutableList()
        try {
                val projectionList = mutableListOf(
                    MediaStore.Audio.Media._ID,
                    MediaStore.Audio.Media.TITLE,
                    MediaStore.Audio.Media.ARTIST,
                    MediaStore.Audio.Media.ALBUM,
                    MediaStore.Audio.Media.ALBUM_ID,
                    MediaStore.Audio.Media.DURATION,
                    MediaStore.Audio.Media.DATA,
                    MediaStore.Audio.Media.TRACK,
                    MediaStore.Audio.Media.YEAR,
                    MediaStore.Audio.Media.MIME_TYPE,
                    MediaStore.Audio.Media.DISPLAY_NAME,
                    MediaStore.Audio.Media.SIZE,
                    "album_artist"
                )
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    projectionList.add(MediaStore.Audio.Media.GENRE)
                }

                val selection = buildString {
                    append("(${MediaStore.Audio.Media.IS_ALARM} = 0 OR ${MediaStore.Audio.Media.IS_ALARM} IS NULL)")
                    append(" AND (${MediaStore.Audio.Media.IS_NOTIFICATION} = 0 OR ${MediaStore.Audio.Media.IS_NOTIFICATION} IS NULL)")
                    append(" AND (${MediaStore.Audio.Media.IS_RINGTONE} = 0 OR ${MediaStore.Audio.Media.IS_RINGTONE} IS NULL)")
                }

                val albumArtBaseUri = Uri.parse("content://media/external/audio/albumart")
                var processed = 0

                context.contentResolver.query(
                    MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                    projectionList.toTypedArray(),
                    selection,
                    null,
                    "${MediaStore.Audio.Media.TITLE} ASC"
                )?.use { cursor ->
                    val idCol = cursor.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                    val titleCol = cursor.getColumnIndex(MediaStore.Audio.Media.TITLE)
                    val artistCol = cursor.getColumnIndex(MediaStore.Audio.Media.ARTIST)
                    val albumCol = cursor.getColumnIndex(MediaStore.Audio.Media.ALBUM)
                    val albumIdCol = cursor.getColumnIndex(MediaStore.Audio.Media.ALBUM_ID)
                    val durationCol = cursor.getColumnIndex(MediaStore.Audio.Media.DURATION)
                    val dataCol = cursor.getColumnIndex(MediaStore.Audio.Media.DATA)
                    val trackCol = cursor.getColumnIndex(MediaStore.Audio.Media.TRACK)
                    val yearCol = cursor.getColumnIndex(MediaStore.Audio.Media.YEAR)
                    val mimeCol = cursor.getColumnIndex(MediaStore.Audio.Media.MIME_TYPE)
                    val nameCol = cursor.getColumnIndex(MediaStore.Audio.Media.DISPLAY_NAME)
                    val sizeCol = cursor.getColumnIndex(MediaStore.Audio.Media.SIZE)
                    val albumArtistCol = cursor.getColumnIndex("album_artist")
                    val genreCol = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        cursor.getColumnIndex(MediaStore.Audio.Media.GENRE)
                    } else -1

                    val totalCount = cursor.count
                    while (cursor.moveToNext()) {
                        processed++
                        if (processed % 25 == 0) {
                            viewModelScope.launch(Dispatchers.Main) {
                                scanProgressText = "Analizando $processed de $totalCount…"
                            }
                        }

                        val id = cursor.getLong(idCol)
                        val contentUri = ContentUris.withAppendedId(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, id).toString()
                        val rawTitle = if (titleCol >= 0) cursor.getString(titleCol) else null
                        val rawArtist = if (artistCol >= 0) cursor.getString(artistCol) else null
                        val rawAlbum = if (albumCol >= 0) cursor.getString(albumCol) else null
                        val albumId = if (albumIdCol >= 0) cursor.getLong(albumIdCol) else 0L
                        var durationMs = if (durationCol >= 0) cursor.getLong(durationCol) else 0L
                        val dataPath = if (dataCol >= 0) cursor.getString(dataCol) else null
                        val rawTrack = if (trackCol >= 0) cursor.getInt(trackCol) else 0
                        val rawYearInt = if (yearCol >= 0) cursor.getInt(yearCol) else 0
                        val mime = if (mimeCol >= 0) cursor.getString(mimeCol)?.lowercase() ?: "" else ""
                        val displayName = if (nameCol >= 0) cursor.getString(nameCol) else null
                        val sizeBytes = if (sizeCol >= 0) cursor.getLong(sizeCol) else 0L
                        val rawAlbumArtist = if (albumArtistCol >= 0) cursor.getString(albumArtistCol) else null
                        val rawGenre = if (genreCol >= 0) cursor.getString(genreCol) else null

                        val dataFileName = dataPath?.replace('\\', '/')?.substringAfterLast('/')
                        val effectiveName = dataFileName?.takeIf { it.contains('.') } ?: displayName ?: dataFileName ?: "audio"
                        if (!isAudioFile(effectiveName, mime, dataPath ?: contentUri)) {
                            recordOmittedFile(effectiveName, dataPath ?: contentUri, "Formato/MIME no soportado ($mime)", durationMs)
                            continue
                        }

                        val pathLower = (dataPath ?: "").replace('\\', '/').lowercase()
                        val excludedFolderReason = when {
                            pathLower.contains("/whatsapp/media/whatsapp voice notes") ||
                                pathLower.contains("/whatsapp voice notes") -> "Notas de voz de WhatsApp"
                            pathLower.contains("/telegram/telegram voice") ||
                                pathLower.contains("/telegram voice") -> "Notas de voz de Telegram"
                            pathLower.contains("/sound recorder") || pathLower.contains("/voice recorder") -> "Grabadora del sistema"
                            pathLower.contains("/call_rec") -> "Grabación de llamadas"
                            pathLower.contains("/notifications") || pathLower.contains("/ringtones") || pathLower.contains("/alarms") -> "Tono o alarma del sistema"
                            pathLower.contains("/android/data") || pathLower.contains("/android/obb") || pathLower.contains("/.thumbnails") -> "Carpeta oculta o caché de app"
                            else -> null
                        }
                        if (excludedFolderReason != null) {
                            recordOmittedFile(effectiveName, dataPath ?: contentUri, excludedFolderReason, durationMs)
                            continue
                        }

                        if (skipShortClips && durationMs in 1..4999L) {
                            recordOmittedFile(effectiveName, dataPath ?: contentUri, "Clip demasiado corto (< 5 s)", durationMs)
                            continue
                        }

                        if (CatalogDeduplicator.isVoiceNoteFileName(effectiveName)) {
                            recordOmittedFile(effectiveName, dataPath ?: contentUri, "Prefijo de nota de voz", durationMs)
                            continue
                        }

                        // Leer etiquetas embebidas directamente (Vorbis FLAC/OGG / ID3 MP3 / MP4) sin depender únicamente de MediaStore
                        val directTags = DirectAudioTagReader.readFromUri(
                            context = context,
                            uriString = contentUri,
                            fallbackFilePath = dataPath,
                            fileSizeBytes = sizeBytes
                        )
                        if (directTags != null && directTags.durationMs > 0L) {
                            durationMs = directTags.durationMs
                        }
                        if (directTags == null && durationMs <= 0L &&
                            !DirectAudioTagReader.hasVerifiableAudioHeader(context, contentUri, dataPath)
                        ) {
                            recordOmittedFile(effectiveName, dataPath ?: contentUri, "Archivo dañado o vacío", durationMs)
                            continue
                        }

                        val filenameStemRaw = cleanStemDownloadSuffixes(
                            effectiveName.substringBeforeLast(".")
                                .let { s -> if (!s.contains(' ') && s.count { it == '_' } >= 2) s.replace('_', ' ') else s }
                                .replace(Regex("^(\\d+[-_])?\\d{1,3}[\\s._-]+"), "")
                                .trim()
                        )
                        val (stemInferredArtist, stemInferredTitle) = inferArtistAndTitleFromStem(filenameStemRaw)
                        val filenameFallbackTitle = stemInferredTitle.ifEmpty { filenameStemRaw.ifEmpty { "Pista sin título" } }

                        val genericFolders = setOf(
                            "", "music", "música", "musicas", "músicas", "download", "downloads",
                            "descargas", "audio", "primary", "sdcard", "0",
                            "telegram", "telegram audio", "telegram documents", "telegram files", "whatsapp audio"
                        )
                        val parentDirName = dataPath?.replace('\\', '/')?.substringBeforeLast('/')?.substringAfterLast('/')?.trim().orEmpty()
                        val folderAlbumFallback = parentDirName.takeIf { it.lowercase() !in genericFolders }.orEmpty()

                        val preferredArtist = directTags?.artist?.takeIf { it.isNotBlank() }
                            ?: rawArtist?.takeIf { !it.equals("<unknown>", ignoreCase = true) && it.isNotBlank() }
                            ?: stemInferredArtist.takeIf { it.isNotBlank() }
                        val cleanArtist = cleanMetadataText(preferredArtist)
                            .replace(Regex("\\s+"), " ").trim()
                            .ifEmpty { "Artista desconocido" }

                        val rawTitleLooksLikeUntaggedFilename = directTags?.title.isNullOrBlank() &&
                            rawArtist.let { it.isNullOrBlank() || it.equals("<unknown>", ignoreCase = true) } &&
                            stemInferredArtist.isNotBlank() &&
                            stemInferredTitle.isNotBlank()
                        val preferredTitle = directTags?.title?.takeIf { it.isNotBlank() }
                            ?: if (rawTitleLooksLikeUntaggedFilename) stemInferredTitle else rawTitle
                        val cleanTitle = cleanMetadataText(preferredTitle)
                            .replace(Regex("\\s+"), " ").trim()
                            .ifEmpty { filenameFallbackTitle }

                        val preferredAlbumArtist = directTags?.albumArtist?.takeIf { it.isNotBlank() }
                            ?: rawAlbumArtist?.takeIf { !it.equals("<unknown>", ignoreCase = true) }
                        val cleanAlbumArtist = cleanMetadataText(preferredAlbumArtist)
                            .replace(Regex("\\s+"), " ").trim()

                        val preferredAlbum = directTags?.album?.takeIf { it.isNotBlank() }
                            ?: rawAlbum?.takeIf { !it.equals("<unknown>", ignoreCase = true) && !genericFolders.contains(it.trim().lowercase()) }
                        val cleanAlbum = cleanMetadataText(preferredAlbum)
                            .replace(Regex("\\s+"), " ").trim()
                            .ifEmpty { folderAlbumFallback.ifEmpty { "Álbum local" } }

                        val cleanYear = directTags?.year?.takeIf { it.isNotBlank() }
                            ?: if (rawYearInt in 1900..2029) rawYearInt.toString() else ""
                        val preferredGenre = directTags?.genre?.takeIf { it.isNotBlank() } ?: rawGenre
                        val cleanGenre = cleanMetadataText(preferredGenre).replace(Regex("\\s+"), " ").trim()

                        val trackNum = when {
                            directTags != null && directTags.trackNumber > 0 -> directTags.trackNumber
                            rawTrack > 0 -> if (rawTrack >= 1000) rawTrack % 1000 else rawTrack
                            else -> extractTrackNumber(null, effectiveName, dataPath ?: contentUri)
                        }
                        val discNum = when {
                            directTags != null && directTags.discNumber > 1 -> directTags.discNumber
                            rawTrack >= 1000 -> rawTrack / 1000
                            else -> extractDiscNumber(null, effectiveName, dataPath ?: contentUri)
                        }

                        val folderCoverUri = if (!dataPath.isNullOrBlank()) {
                            runCatching {
                                val parent = File(dataPath).parentFile
                                parent?.listFiles()?.firstOrNull { f ->
                                    if (!f.isFile) return@firstOrNull false
                                    val n = f.name.lowercase()
                                    (n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".png") || n.endsWith(".webp")) &&
                                        (n.startsWith("cover") || n.startsWith("folder") || n.startsWith("front") || n.startsWith("album"))
                                }?.let { Uri.fromFile(it).toString() }
                            }.getOrNull()
                        } else null

                        var artUriStr: String? = null
                        val picBytes = directTags?.pictureBytes
                        if (picBytes != null && picBytes.isNotEmpty()) {
                            val artFile = File(context.cacheDir, "art_${contentUri.hashCode()}.jpg")
                            if (!artFile.exists() || artFile.length() == 0L) {
                                runCatching { artFile.writeBytes(picBytes) }
                            }
                            if (artFile.exists() && artFile.length() > 0L) {
                                artUriStr = Uri.fromFile(artFile).toString()
                            }
                        }
                        if (artUriStr == null) {
                            val candidateArtUri = when {
                                albumId > 0 -> ContentUris.withAppendedId(albumArtBaseUri, albumId).toString()
                                else -> folderCoverUri
                            }
                            artUriStr = EmbeddedArtworkResolver.resolveArtworkUri(
                                context = context,
                                trackUri = contentUri,
                                currentArtUri = candidateArtUri,
                                fallbackFilePath = dataPath
                            ) ?: folderCoverUri ?: candidateArtUri
                        }

                        val rawFmt = directTags?.formatLabel?.takeIf { it.isNotBlank() }
                        val isAtmos = rawFmt == "ATMOS" ||
                            mime.contains("eac3") || mime.contains("ec-3") || mime.contains("ac4") || mime.contains("ac-4") ||
                            mime.contains("atmos") || effectiveName.contains("atmos", ignoreCase = true) ||
                            effectiveName.endsWith(".ec3", ignoreCase = true) || effectiveName.endsWith(".ac4", ignoreCase = true)
                        val format = when {
                            isAtmos -> "ATMOS"
                            rawFmt != null -> rawFmt
                            mime.contains("flac") || effectiveName.endsWith(".flac", ignoreCase = true) -> "FLAC"
                            mime.contains("wav") || effectiveName.endsWith(".wav", ignoreCase = true) -> "WAV"
                            mime.contains("alac") || effectiveName.endsWith(".alac", ignoreCase = true) -> "ALAC"
                            mime.contains("opus") || effectiveName.endsWith(".opus", ignoreCase = true) -> "OPUS"
                            mime.contains("ogg") || effectiveName.endsWith(".ogg", ignoreCase = true) -> "OGG"
                            mime.contains("mp3") || effectiveName.endsWith(".mp3", ignoreCase = true) -> "MP3"
                            effectiveName.endsWith(".dsf", ignoreCase = true) || effectiveName.endsWith(".dff", ignoreCase = true) -> "DSD"
                            else -> "AAC"
                        }

                        val incoming = TrackEntity(
                            uri = contentUri,
                            title = cleanTitle,
                            artist = cleanArtist,
                            album = cleanAlbum,
                            year = cleanYear,
                            albumArtPath = artUriStr,
                            format = format,
                            trackNumber = trackNum,
                            discNumber = discNum,
                            genre = cleanGenre,
                            durationMs = durationMs,
                            fileSizeBytes = sizeBytes,
                            bitrateKbps = directTags?.bitrateKbps ?: 0,
                            sampleRateHz = directTags?.sampleRateHz ?: 0,
                            bitDepth = directTags?.bitDepth ?: 0,
                            albumArtist = cleanAlbumArtist
                        )

                        val existing = allExistingTracks.firstOrNull {
                            it.uri == contentUri ||
                                (dataPath != null && it.uri == dataPath) ||
                                CatalogDeduplicator.isLikelySameFileDuplicate(it, incoming)
                        }

                        if (existing == null) {
                            trackDao.insertTrack(incoming)
                            allExistingTracks.add(incoming)
                        } else if (existing.uri != contentUri && dataPath != null && existing.uri == dataPath) {
                            val migrated = CatalogDeduplicator.mergePreservingUserData(
                                existing.copy(uri = contentUri),
                                incoming
                            )
                            trackDao.deleteTrackByUri(existing.uri)
                            trackDao.insertTrack(migrated)
                            allExistingTracks.removeAll { it.uri == existing.uri }
                            allExistingTracks.add(migrated)
                        } else {
                            val merged = CatalogDeduplicator.mergePreservingUserData(existing, incoming)
                            if (merged != existing) {
                                trackDao.updateTrack(merged)
                                val idx = allExistingTracks.indexOfFirst { it.uri == existing.uri }
                                if (idx >= 0) allExistingTracks[idx] = merged
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }

            // Fallback directo sobre carpetas estándar legibles (resuelve archivos que MediaStore aún no indexó,
            // p.ej. álbumes completos copiados recientemente o montados en Win.apk)
            scanStandardStorageDirectoriesLocked(context, skipShortClips, allExistingTracks)
    }

    private suspend fun scanStandardStorageDirectoriesLocked(
        context: Context,
        skipShortClips: Boolean,
        existingTracks: MutableList<TrackEntity>
    ) {
        val extRoot = runCatching { Environment.getExternalStorageDirectory() }.getOrNull()
        val chosenDir = selectedMusicRootPath.takeIf { it.isNotBlank() }?.let { File(it) }
        val pubDownloads = runCatching { Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS) }.getOrNull()
        val candidateRoots = listOfNotNull(
            chosenDir,
            runCatching { Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC) }.getOrNull(),
            pubDownloads?.let { File(it, "musicas") },
            pubDownloads?.let { File(it, "Telegram") },
            extRoot?.let { File(it, "Download/musicas") },
            extRoot?.let { File(it, "Download/Telegram") },
            extRoot?.let { File(it, "Telegram/Telegram Audio") },
            extRoot?.let { File(it, "Telegram/Telegram Documents") },
            extRoot?.let { File(it, "Telegram") },
            extRoot?.let { File(it, "Music/Telegram") },
            extRoot?.let { File(it, "Music") },
            pubDownloads,
            extRoot?.let { File(it, "Download") },
            extRoot?.let { File(it, "Downloads") },
            extRoot?.let { File(it, "Audio") }
        ).distinctBy { runCatching { it.canonicalPath }.getOrDefault(it.absolutePath) }
            .filter { it.exists() && it.isDirectory && it.canRead() }

        val appFilesCanonical = runCatching { context.filesDir.canonicalPath }.getOrNull()
        val skippedDirNames = setOf(
            "android", ".thumbnails", ".trash", "whatsapp voice notes", "telegram voice",
            "ringtones", "notifications", "alarms", "dcim", "pictures", "movies",
            "node_modules", ".git", ".gradle", "build", "dist", "target", "venv",
            "__pycache__", "gamedata", "gta-vc", "rockstar", "bitchord-1.10.1", "instalador dependencias",
            "vhs_processor_portable", "kindle studio", "estudios"
        )

        suspend fun walkDir(dir: File, depth: Int, inheritedCover: String?) {
            if (depth > 8) return
            val dirCanonical = runCatching { dir.canonicalPath }.getOrDefault(dir.absolutePath)
            if (appFilesCanonical != null && dirCanonical.startsWith(appFilesCanonical)) return
            val dirLower = dir.name.trim().lowercase()
            if (dirLower.startsWith(".") || dirLower in skippedDirNames) return

            val children = runCatching { dir.listFiles() }.getOrNull() ?: return
            val coverUri = children.firstOrNull { f ->
                if (!f.isFile) return@firstOrNull false
                val n = f.name.lowercase()
                (n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".png") || n.endsWith(".webp")) &&
                    (n.startsWith("cover") || n.startsWith("folder") || n.startsWith("front") || n.startsWith("album") || n == "${dirLower}.jpg")
            }?.let { Uri.fromFile(it).toString() } ?: inheritedCover

            for (child in children) {
                if (child.isDirectory) {
                    walkDir(child, depth + 1, coverUri)
                } else if (child.isFile) {
                    if (CatalogDeduplicator.isVoiceNoteFileName(child.name)) continue
                    if (isAudioFile(child.name, null, child.absolutePath)) {
                        val fileUri = Uri.fromFile(child)
                        val fileUriStr = fileUri.toString()
                        val existingMatch = existingTracks.firstOrNull {
                            it.uri == fileUriStr || it.uri == child.absolutePath
                        }
                        val needsEnrichment = existingMatch == null ||
                            existingMatch.artist == "Artista desconocido" ||
                            existingMatch.albumArtist.isBlank() ||
                            existingMatch.album == "Álbum local" ||
                            existingMatch.album.lowercase() in setOf(
                                "telegram", "telegram audio", "telegram documents", "telegram files",
                                "musicas", "músicas", "music", "música", "download", "downloads", "descargas"
                            ) ||
                            existingMatch.format in setOf("AAC", "M4A") ||
                            existingMatch.sampleRateHz == 0 ||
                            existingMatch.durationMs == 0L ||
                            existingMatch.trackNumber == 0
                        if (needsEnrichment) {
                            extractAndSaveMetadata(
                                fileUri = fileUri,
                                fileName = child.name,
                                fileSizeBytes = child.length(),
                                context = context,
                                skipShortClips = skipShortClips,
                                existingTracks = existingTracks,
                                folderName = dir.name.trim(),
                                folderCoverUri = coverUri
                            )
                        }
                    }
                }
            }
        }

        for (root in candidateRoots) {
            walkDir(root, 0, null)
        }
    }

    fun scanDirectory(uriString: String) {
        saveSafFolderUri(uriString)
        val uri = uriString.toUri()
        val context = getApplication<Application>()
        val skipShortClips = studioPrefs.getBoolean("skip_short", true)

        viewModelScope.launch(Dispatchers.IO) {
            scanMutex.withLock {
                isScanningActive.set(true)
                withContext(Dispatchers.Main) {
                    isScanning = true
                    scanProgressText = "Escaneando carpeta autorizada…"
                }
                try {
                    val existing = trackDao.getAllTracks().toMutableList()
                    scanSafTreeLocked(context, uri, skipShortClips, existing)
                } finally {
                    isScanningActive.set(false)
                    withContext(Dispatchers.Main) {
                        isScanning = false
                        scanProgressText = ""
                        loadTracks(autoScanIfEmpty = false, forceDuringScan = true)
                    }
                }
            }
        }
    }

    private val safExcludedFolderNames = setOf(
        "android", ".thumbnails", ".trash", "whatsapp voice notes", "telegram voice",
        "ringtones", "notifications", "alarms", "dcim", "pictures", "movies",
        "sound recorder", "voice recorder", "call_rec", "node_modules", ".git", "build"
    )

    private fun isSafVoiceNoteName(name: String?): Boolean =
        CatalogDeduplicator.isVoiceNoteFileName(name)

    private data class SafScanResult(
        val foundAnyEntry: Boolean,
        val hadQueryError: Boolean
    )

    private fun resolveTreeUriToLocalDir(context: Context, treeUri: Uri): File? {
        val docId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull() ?: return null
        val extRoot = runCatching { Environment.getExternalStorageDirectory() }.getOrNull()

        if (docId.startsWith("primary:", ignoreCase = true) && extRoot != null) {
            val relPath = docId.substringAfter(':').trim('/')
            val candidate = if (relPath.isEmpty()) extRoot else File(extRoot, relPath)
            return candidate.takeIf { it.exists() && it.isDirectory && it.canRead() }
        }

        if (docId.contains(':') && !docId.startsWith("macapk:", ignoreCase = true)) {
            val vol = docId.substringBefore(':').trim('/')
            val relPath = docId.substringAfter(':').trim('/')
            if (vol.isNotEmpty() && !vol.contains('/')) {
                val volDir = if (relPath.isEmpty()) File("/storage/$vol") else File("/storage/$vol/$relPath")
                if (volDir.exists() && volDir.isDirectory && volDir.canRead()) {
                    return volDir
                }
            }
        }

        // Fallback via public DocumentFile name matching standard storage directories (e.g. Win.apk opaque tree IDs)
        val docName = runCatching { DocumentFile.fromTreeUri(context, treeUri)?.name?.trim() }
            .getOrNull()
            ?.takeIf { it.isNotBlank() }
            ?: return null
        val pubDownloads = runCatching { Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS) }.getOrNull()
        val pubMusic = runCatching { Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC) }.getOrNull()
        val selectedRoot = selectedMusicRootPath.takeIf { it.isNotBlank() }?.let { File(it) }

        val candidates = listOfNotNull(
            selectedRoot?.takeIf { it.name.equals(docName, ignoreCase = true) },
            selectedRoot?.let { File(it, docName) },
            pubDownloads?.let { File(it, docName) },
            pubDownloads?.let { File(it, "musicas/$docName") },
            pubMusic?.let { File(it, docName) },
            extRoot?.let { File(it, docName) },
            extRoot?.let { File(it, "Download/$docName") },
            extRoot?.let { File(it, "Download/musicas/$docName") },
            extRoot?.let { File(it, "Music/$docName") },
            extRoot?.let { File(it, "Telegram/$docName") }
        )
        return candidates.firstOrNull { it.exists() && it.isDirectory && it.canRead() }
    }

    private suspend fun scanSafTreeLocked(
        context: Context,
        treeUri: Uri,
        skipShortClips: Boolean,
        existingTracks: MutableList<TrackEntity>
    ) {
        var safResult = SafScanResult(foundAnyEntry = false, hadQueryError = false)
        val rootDocId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull()
        if (!rootDocId.isNullOrBlank()) {
            safResult = scanSafDocumentsContract(
                treeUri = treeUri,
                parentDocId = rootDocId,
                folderName = rootDocId.substringAfterLast(':').substringAfterLast('/').trim(),
                context = context,
                skipShortClips = skipShortClips,
                existingTracks = existingTracks,
                depth = 0,
                inheritedCoverUri = null
            )
        }
        if (!safResult.foundAnyEntry && !safResult.hadQueryError) {
            val rootFolder = runCatching { DocumentFile.fromTreeUri(context, treeUri) }.getOrNull()
            if (rootFolder != null && rootFolder.exists()) {
                val foundLegacy = scanFolderRecursively(rootFolder, context, skipShortClips, existingTracks)
                safResult = safResult.copy(foundAnyEntry = foundLegacy)
            }
        }
        if (!safResult.foundAnyEntry) {
            resolveTreeUriToLocalDir(context, treeUri)?.let { localDir ->
                walkSafLocalDir(localDir, 0, null, context, skipShortClips, existingTracks)
            }
        }
    }

    private suspend fun scanSafDocumentsContract(
        treeUri: Uri,
        parentDocId: String,
        folderName: String,
        context: Context,
        skipShortClips: Boolean,
        existingTracks: MutableList<TrackEntity>,
        depth: Int,
        inheritedCoverUri: String?
    ): SafScanResult {
        if (depth > 8) return SafScanResult(foundAnyEntry = false, hadQueryError = false)
        val folderLower = folderName.trim().lowercase()
        if (folderLower.startsWith(".") || folderLower in safExcludedFolderNames || folderLower.startsWith(".trash")) {
            return SafScanResult(foundAnyEntry = false, hadQueryError = false)
        }

        val childrenUri = runCatching {
            DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        }.getOrNull() ?: return SafScanResult(foundAnyEntry = false, hadQueryError = true)

        data class ChildEntry(
            val docId: String,
            val name: String,
            val mime: String,
            val sizeBytes: Long,
            val docUri: Uri
        )

        val entries = mutableListOf<ChildEntry>()
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
            DocumentsContract.Document.COLUMN_SIZE
        )
        var hadQueryError = false
        val cursorQueried = try {
            context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                val idIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val mimeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_MIME_TYPE)
                val sizeIdx = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                while (cursor.moveToNext()) {
                    val docId = if (idIdx >= 0) cursor.getString(idIdx) else null
                    if (docId.isNullOrBlank()) continue
                    val dispName = if (nameIdx >= 0) cursor.getString(nameIdx).orEmpty() else ""
                    val mime = if (mimeIdx >= 0) cursor.getString(mimeIdx).orEmpty() else ""
                    val size = if (sizeIdx >= 0) cursor.getLong(sizeIdx) else 0L
                    val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                    entries.add(ChildEntry(docId, dispName, mime, size, docUri))
                }
                true
            } ?: false
        } catch (_: Throwable) {
            hadQueryError = true
            false
        }

        if (!cursorQueried) {
            return SafScanResult(foundAnyEntry = false, hadQueryError = hadQueryError)
        }

        val localCoverUri = entries.firstOrNull { e ->
            if (e.mime == DocumentsContract.Document.MIME_TYPE_DIR) return@firstOrNull false
            val n = e.name.lowercase()
            val isImg = n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".png") || n.endsWith(".webp")
            isImg && (n.startsWith("cover") || n.startsWith("folder") || n.startsWith("front") || n.startsWith("album") || n == "$folderLower.jpg")
        }?.docUri?.toString()
            ?: entries.firstOrNull { e ->
                val n = e.name.lowercase()
                e.mime != DocumentsContract.Document.MIME_TYPE_DIR &&
                    (n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".png")) && !n.startsWith("._")
            }?.docUri?.toString()
            ?: inheritedCoverUri

        var processed = 0
        for (entry in entries) {
            if (entry.mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                scanSafDocumentsContract(
                    treeUri = treeUri,
                    parentDocId = entry.docId,
                    folderName = entry.name.trim(),
                    context = context,
                    skipShortClips = skipShortClips,
                    existingTracks = existingTracks,
                    depth = depth + 1,
                    inheritedCoverUri = localCoverUri
                )
            } else {
                processed++
                if (processed % 15 == 0) {
                    val label = folderName.ifBlank { "SAF" }
                    viewModelScope.launch(Dispatchers.Main) {
                        scanProgressText = "SAF ($label): $processed de ${entries.size}…"
                    }
                }
                if (isSafVoiceNoteName(entry.name)) {
                    recordOmittedFile(entry.name, entry.docUri.toString(), "Nota de voz omitida")
                    continue
                }
                if (isAudioFile(entry.name, entry.mime, entry.docUri.toString())) {
                    extractAndSaveMetadata(
                        fileUri = entry.docUri,
                        fileName = entry.name,
                        fileSizeBytes = entry.sizeBytes,
                        context = context,
                        skipShortClips = skipShortClips,
                        existingTracks = existingTracks,
                        folderName = folderName,
                        folderCoverUri = localCoverUri
                    )
                } else {
                    recordOmittedFile(
                        displayName = entry.name.ifBlank { "Archivo" },
                        uriOrPath = entry.docUri.toString(),
                        reason = "Archivo no audio omitido (${entry.mime.ifBlank { "sin MIME" }})"
                    )
                }
            }
        }
        return SafScanResult(foundAnyEntry = entries.isNotEmpty(), hadQueryError = false)
    }

    private suspend fun walkSafLocalDir(
        dir: File,
        depth: Int,
        inheritedCover: String?,
        context: Context,
        skipShortClips: Boolean,
        existingTracks: MutableList<TrackEntity>
    ) {
        if (depth > 8) return
        val dirLower = dir.name.trim().lowercase()
        if (dirLower.startsWith(".") || dirLower in safExcludedFolderNames) return
        val children = runCatching { dir.listFiles() }.getOrNull() ?: return
        val coverUri = children.firstOrNull { f ->
            if (!f.isFile) return@firstOrNull false
            val n = f.name.lowercase()
            (n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".png") || n.endsWith(".webp")) &&
                (n.startsWith("cover") || n.startsWith("folder") || n.startsWith("front") || n.startsWith("album") || n == "$dirLower.jpg")
        }?.let { Uri.fromFile(it).toString() } ?: inheritedCover

        for (child in children) {
            if (child.isDirectory) {
                walkSafLocalDir(child, depth + 1, coverUri, context, skipShortClips, existingTracks)
            } else if (child.isFile) {
                if (isSafVoiceNoteName(child.name)) continue
                if (isAudioFile(child.name, null, child.absolutePath)) {
                    extractAndSaveMetadata(
                        fileUri = Uri.fromFile(child),
                        fileName = child.name,
                        fileSizeBytes = child.length(),
                        context = context,
                        skipShortClips = skipShortClips,
                        existingTracks = existingTracks,
                        folderName = dir.name.trim(),
                        folderCoverUri = coverUri
                    )
                }
            }
        }
    }

    private suspend fun scanFolderRecursively(
        folder: DocumentFile,
        context: Context,
        skipShortClips: Boolean,
        existingTracks: MutableList<TrackEntity>,
        inheritedCoverUri: String? = null,
        depth: Int = 0
    ): Boolean {
        if (depth > 8) return false
        val folderName = folder.name?.trim().orEmpty()
        val folderNameLower = folderName.lowercase()
        if (folderNameLower.startsWith(".") || folderNameLower in safExcludedFolderNames || folderNameLower.startsWith(".trash")) {
            return false
        }

        val children = runCatching { folder.listFiles() }.getOrElse { emptyArray() }
        if (children.isEmpty()) return false

        // Use any cover.jpg / folder.jpg / front.jpg inside the album directory STRICTLY as cover art fallback
        val localCoverUri = children.firstOrNull { f ->
            if (!f.isFile) return@firstOrNull false
            val n = f.name?.lowercase().orEmpty()
            val isImg = n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".png") || n.endsWith(".webp")
            isImg && (n.startsWith("cover") || n.startsWith("folder") || n.startsWith("front") || n.startsWith("album") || n == "${folderNameLower}.jpg")
        }?.uri?.toString()
            ?: children.firstOrNull { f ->
                val n = f.name?.lowercase().orEmpty()
                f.isFile && (n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".png")) && !n.startsWith("._")
            }?.uri?.toString()
            ?: inheritedCoverUri

        children.forEach { file ->
            if (file.isDirectory) {
                scanFolderRecursively(file, context, skipShortClips, existingTracks, localCoverUri, depth + 1)
            } else if (file.isFile) {
                if (isSafVoiceNoteName(file.name)) {
                    recordOmittedFile(file.name ?: "Archivo", file.uri.toString(), "Nota de voz omitida")
                    return@forEach
                }
                if (isAudioFile(file.name, file.type, file.uri.toString())) {
                    extractAndSaveMetadata(
                        fileUri = file.uri,
                        fileName = file.name,
                        fileSizeBytes = file.length(),
                        context = context,
                        skipShortClips = skipShortClips,
                        existingTracks = existingTracks,
                        folderName = folderName,
                        folderCoverUri = localCoverUri
                    )
                } else {
                    recordOmittedFile(
                        displayName = file.name ?: "Archivo",
                        uriOrPath = file.uri.toString(),
                        reason = "Archivo no audio omitido (${file.type ?: "sin MIME"})"
                    )
                }
            }
        }
        return true
    }

    private suspend fun extractAndSaveMetadata(
        fileUri: Uri,
        fileName: String?,
        fileSizeBytes: Long,
        context: Context,
        skipShortClips: Boolean,
        existingTracks: MutableList<TrackEntity>,
        folderName: String = "",
        folderCoverUri: String? = null
    ) {
        withContext(Dispatchers.IO) {
            val uriStr = fileUri.toString()
            val decodedFileName = CatalogDeduplicator.extractDecodedFileName(fileName ?: fileUri.lastPathSegment ?: "")
            val ext = decodedFileName.substringAfterLast('.', "").lowercase()

            val directTags = DirectAudioTagReader.readFromUri(
                context = context,
                uriString = uriStr,
                fallbackFilePath = if (fileUri.scheme == "file") fileUri.path else null,
                fileSizeBytes = fileSizeBytes
            )

            var durationMs = directTags?.durationMs ?: 0L
            var rawTrackNum: String? = null
            var rawDiscNum: String? = null
            var rawTitle: String? = directTags?.title
            var rawArtist: String? = directTags?.artist
            var rawAlbumArtist: String? = directTags?.albumArtist
            var rawAlbum: String? = directTags?.album
            var rawGenre: String? = directTags?.genre?.takeIf { it.isNotBlank() }
            var rawYear: String? = directTags?.year?.takeIf { it.isNotBlank() }
            var mime = ""
            var embeddedPicture: ByteArray? = directTags?.pictureBytes

            if (durationMs <= 0L || rawTitle.isNullOrBlank() || rawArtist.isNullOrBlank() ||
                rawAlbum.isNullOrBlank() || embeddedPicture == null || directTags == null
            ) {
                val retriever = MediaMetadataRetriever()
                try {
                    retriever.setDataSource(context, fileUri)
                    if (durationMs <= 0L) {
                        durationMs = runCatching { retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull() ?: 0L }.getOrDefault(0L)
                    }
                    rawTrackNum = runCatching { retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_CD_TRACK_NUMBER) }.getOrNull()
                    rawDiscNum = runCatching { retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DISC_NUMBER) }.getOrNull()
                    if (rawTitle.isNullOrBlank()) rawTitle = runCatching { retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE) }.getOrNull()
                    if (rawArtist.isNullOrBlank()) {
                        rawArtist = runCatching {
                            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST)
                                ?: retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST)
                        }.getOrNull()
                    }
                    if (rawAlbumArtist.isNullOrBlank()) {
                        rawAlbumArtist = runCatching { retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUMARTIST) }.getOrNull()
                    }
                    if (rawAlbum.isNullOrBlank()) rawAlbum = runCatching { retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM) }.getOrNull()
                    if (rawGenre.isNullOrBlank()) rawGenre = runCatching { retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_GENRE) }.getOrNull()
                    if (rawYear.isNullOrBlank()) {
                        rawYear = runCatching {
                            retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_YEAR)
                                ?: retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DATE)
                        }.getOrNull()
                    }
                    mime = runCatching { retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_MIMETYPE)?.lowercase() }.getOrNull().orEmpty()
                    if (embeddedPicture == null) {
                        embeddedPicture = runCatching { retriever.embeddedPicture }.getOrNull()
                    }
                } catch (_: Exception) {
                    // Non-fatal: continue with direct tags + filename fallback
                } finally {
                    try { retriever.release() } catch (_: Exception) {}
                }
            }

            if (!isAudioFile(fileName ?: decodedFileName, mime.ifEmpty { null }, uriStr)) {
                recordOmittedFile(fileName ?: decodedFileName, uriStr, "No es audio válido ($mime)")
                return@withContext
            }

            val techFallback = if (directTags != null && directTags.sampleRateHz > 0) null else {
                runCatching { AudioTechnicalInfoExtractor.extractFromUri(context, uriStr, ext.uppercase()) }.getOrNull()
            }
            if (durationMs <= 0L && techFallback != null && techFallback.durationMs > 0L) {
                durationMs = techFallback.durationMs
            }

            if (directTags == null &&
                durationMs <= 0L &&
                (techFallback == null || (techFallback.durationMs <= 0L && techFallback.sampleRateHz <= 0)) &&
                !DirectAudioTagReader.hasVerifiableAudioHeader(
                    context = context,
                    uriString = uriStr,
                    fallbackFilePath = if (fileUri.scheme == "file") fileUri.path else null
                )
            ) {
                recordOmittedFile(fileName ?: decodedFileName, uriStr, "Archivo dañado o vacío (sin audio válido)")
                return@withContext
            }

            if (skipShortClips && durationMs in 1..4999L) {
                recordOmittedFile(fileName ?: decodedFileName, uriStr, "Clip demasiado corto (< 5 s)", durationMs)
                return@withContext
            }

            val trackNum = if (directTags != null && directTags.trackNumber > 0) {
                directTags.trackNumber
            } else {
                extractTrackNumber(rawTrackNum, decodedFileName, uriStr)
            }
            val discNum = if (directTags != null && directTags.discNumber > 1) {
                directTags.discNumber
            } else {
                extractDiscNumber(rawDiscNum, decodedFileName, uriStr)
            }

            val cleanedStem = cleanStemDownloadSuffixes(
                decodedFileName.substringBeforeLast(".")
                    .let { s -> if (!s.contains(' ') && s.count { it == '_' } >= 2) s.replace('_', ' ') else s }
                    .replace(Regex("^(\\d+[-_])?\\d{1,3}[\\s._-]+"), "")
                    .trim()
            )
            val (stemArtist, stemTitle) = inferArtistAndTitleFromStem(cleanedStem)
            val fallbackTitle = stemTitle.ifEmpty {
                cleanedStem.ifEmpty { decodedFileName.substringBeforeLast(".").ifEmpty { "Pista sin título" } }
            }

            val genericFolders = setOf(
                "", "music", "música", "musicas", "músicas", "download", "downloads",
                "descargas", "audio", "primary", "sdcard", "0",
                "telegram", "telegram audio", "telegram documents", "telegram files", "whatsapp audio"
            )
            val folderAlbumFallback = folderName.takeIf { it.lowercase() !in genericFolders }.orEmpty()

            val effectiveRawArtist = rawArtist?.takeIf { it.isNotBlank() && !it.equals("<unknown>", ignoreCase = true) }
                ?: stemArtist.takeIf { it.isNotBlank() }
            val rawTitleIsJustFilename = directTags?.title.isNullOrBlank() &&
                rawArtist.let { it.isNullOrBlank() || it.equals("<unknown>", ignoreCase = true) } &&
                stemArtist.isNotBlank() && stemTitle.isNotBlank()
            val effectiveRawTitle = if (rawTitleIsJustFilename) stemTitle else rawTitle

            val title = (if (!effectiveRawTitle.isNullOrBlank()) cleanMetadataText(effectiveRawTitle) else fallbackTitle)
                .replace(Regex("\\s+"), " ").trim().ifEmpty { fallbackTitle }
            val artist = (if (!effectiveRawArtist.isNullOrBlank()) cleanMetadataText(effectiveRawArtist) else "Artista desconocido")
                .replace(Regex("\\s+"), " ").trim().ifEmpty { "Artista desconocido" }
            val albumArtist = cleanMetadataText(rawAlbumArtist).replace(Regex("\\s+"), " ").trim()
            val album = (if (!rawAlbum.isNullOrBlank()) cleanMetadataText(rawAlbum) else folderAlbumFallback)
                .replace(Regex("\\s+"), " ").trim()
                .ifEmpty { folderAlbumFallback.ifEmpty { "Álbum local" } }
            val genre = cleanMetadataText(rawGenre).replace(Regex("\\s+"), " ").trim()
            val year = CatalogDeduplicator.sanitizeVerifiedYear(rawYear)

            var artPath: String? = null
            if (embeddedPicture != null && embeddedPicture.isNotEmpty()) {
                val safeName = uriStr.hashCode().toString()
                val cacheArtFile = File(context.cacheDir, "art_$safeName.jpg")
                if (!cacheArtFile.exists() || cacheArtFile.length() == 0L) {
                    runCatching { cacheArtFile.writeBytes(embeddedPicture) }
                }
                if (cacheArtFile.exists() && cacheArtFile.length() > 0L) {
                    artPath = Uri.fromFile(cacheArtFile).toString()
                }
            } else if (!folderCoverUri.isNullOrBlank()) {
                artPath = folderCoverUri
            }

            val rawFmt = directTags?.formatLabel?.takeIf { it.isNotBlank() }
            val isAtmos = rawFmt == "ATMOS" ||
                mime.contains("eac3") || mime.contains("ec-3") || mime.contains("ac4") || mime.contains("ac-4") ||
                mime.contains("atmos") || decodedFileName.contains("atmos", ignoreCase = true) ||
                ext == "ec3" || ext == "ac4"
            val techFmt = techFallback?.formatLabel?.takeIf { it.isNotBlank() }
            val format = when {
                isAtmos -> "ATMOS"
                rawFmt == "ALAC" || techFmt == "ALAC" || mime.contains("alac") || ext == "alac" -> "ALAC"
                rawFmt != null && rawFmt != "M4A" -> rawFmt
                techFmt != null && techFmt != "M4A" -> techFmt
                mime.contains("flac") || ext == "flac" -> "FLAC"
                mime.contains("wav") || mime.contains("raw") || ext == "wav" -> "WAV"
                mime.contains("opus") || ext == "opus" -> "OPUS"
                mime.contains("ogg") || ext == "ogg" -> "OGG"
                mime.contains("mpeg") || mime.contains("mp3") || ext == "mp3" -> "MP3"
                mime.contains("wma") || ext == "wma" -> "WMA"
                ext == "aiff" || ext == "aif" -> "AIFF"
                ext == "dsf" || ext == "dff" -> "DSD"
                rawFmt != null -> rawFmt
                ext == "m4a" || ext == "m4b" -> "M4A"
                else -> "AAC"
            }

            val incoming = TrackEntity(
                uri = uriStr,
                title = title,
                artist = artist,
                album = album,
                year = year,
                albumArtPath = artPath,
                format = format,
                trackNumber = trackNum,
                discNumber = discNum,
                genre = genre,
                durationMs = durationMs,
                fileSizeBytes = fileSizeBytes,
                bitrateKbps = directTags?.bitrateKbps?.takeIf { it > 0 } ?: (techFallback?.bitrateKbps ?: 0),
                sampleRateHz = directTags?.sampleRateHz?.takeIf { it > 0 } ?: (techFallback?.sampleRateHz ?: 0),
                bitDepth = directTags?.bitDepth?.takeIf { it > 0 } ?: (techFallback?.bitDepth ?: 0),
                albumArtist = albumArtist
            )

            try {
                val existing = existingTracks.firstOrNull {
                    it.uri == uriStr || CatalogDeduplicator.isLikelySameFileDuplicate(it, incoming)
                } ?: trackDao.getTrackByUri(uriStr)

                if (existing == null) {
                    trackDao.insertTrack(incoming)
                    existingTracks.add(incoming)
                } else {
                    val merged = CatalogDeduplicator.mergePreservingUserData(existing, incoming)
                    if (merged != existing) {
                        trackDao.updateTrack(merged)
                        val idx = existingTracks.indexOfFirst { it.uri == existing.uri }
                        if (idx >= 0) existingTracks[idx] = merged
                    }
                }
            } catch (e: Exception) {
                recordOmittedFile(
                    displayName = fileName ?: uriStr,
                    uriOrPath = uriStr,
                    reason = "Error guardando en catálogo (${e.javaClass.simpleName})"
                )
            }
        }
    }

    fun playStreamTrack(track: TrackEntity, queue: List<TrackEntity>? = null) {
        streamingErrorMessage = null
        retriedStreamUri = null
        val initialQueue = queue?.takeIf { it.isNotEmpty() } ?: listOf(track)
        playTrack(track, queue = initialQueue)

        if (queue == null) {
            val videoId = extractYouTubeVideoId(track.uri) ?: return
            viewModelScope.launch(Dispatchers.IO) {
                val radio = IzemYouTubeMusicEngine.fetchRadioUpNext(videoId)
                    .filter { it.uri != track.uri }
                    .distinctBy { it.uri }
                if (radio.isEmpty()) return@launch
                withContext(Dispatchers.Main) {
                    if (currentTrackObj?.uri != track.uri) return@withContext
                    val existingUris = currentQueue.map { it.uri }.toHashSet()
                    val toAdd = radio.filter { it.uri !in existingUris }
                    if (toAdd.isNotEmpty()) {
                        currentQueue = currentQueue + toAdd
                        val player = resolveCommandPlayer()
                        runCatching {
                            player?.addMediaItems(toAdd.map { buildSafeMediaItem(it) })
                        }
                    }
                }
            }
        }
    }

    fun playTrack(track: TrackEntity, queue: List<TrackEntity>? = null, autoDjTrigger: Boolean = false) {
        // Flush any completed session before transitioning manually; always stop stale fade jobs
        djTransitionJob?.cancel()
        crossfadeJob?.cancel()
        if (!autoDjTrigger) {
            flushListeningSessionBlockingAsync()
            MediaPlaybackService.instance?.cancelActiveDjTransition()
            isCrossfading = false
            autoTriggerLockUri = null
        }
        tempoUnlockJob?.cancel()

        val outgoingTrack = currentTrackObj
        val outgoingTitleSnapshot = trackTitle
        val outgoingDurationSnapshot = totalDuration.coerceAtLeast(outgoingTrack?.durationMs ?: 0L)

        if (queue != null && queue.isNotEmpty()) {
            currentQueue = queue
            manualUpNextCount = 0
        } else if (currentQueue.none { it.uri == track.uri }) {
            currentQueue = filteredTrackList.ifEmpty { trackList }
            manualUpNextCount = 0
        }
        val activeQueue = currentQueue.ifEmpty { listOf(track) }
        val index = activeQueue.indexOfFirst { it.uri == track.uri }.takeIf { it != -1 } ?: 0
        if (queue == null && currentTrackIndex >= 0 && index > currentTrackIndex && manualUpNextCount > 0) {
            manualUpNextCount = (manualUpNextCount - (index - currentTrackIndex)).coerceAtLeast(0)
        }
        if (!autoDjTrigger) {
            autoTriggerLockUri = null
            if (sleepTimerState.isFadingOut) {
                cancelSleepTimer()
            }
        }

        val commitIncomingUiMetadata = {
            if (autoDjTrigger) {
                flushListeningSessionBlockingAsync()
            }
            updateCurrentTrackMetadata(track, index)
            savePlaybackSnapshot(force = true)
            val sessionId = MediaPlaybackService.audioSessionId.value
            if (sessionId > 0) {
                initHardwareEqualizer(sessionId)
            } else {
                applyEqualizerBandsToHardware()
            }
            IzemWidgetHelper.updateAllWidgets(
                context = getApplication(),
                overrideTitle = track.title,
                overrideArtist = track.artist,
                overrideArtUri = track.albumArtPath,
                overrideIsPlaying = controller?.isPlaying == true,
                overrideAlbum = track.album,
                overrideYear = track.year,
                overrideFormat = track.format,
                overrideIsFavorite = isTrackFavorite(track.title)
            )
        }

        if (!autoDjTrigger) {
            updateCurrentTrackMetadata(track, index)
        }

        val player = resolveCommandPlayer()
        if (player == null) {
            pendingPlayRequest = track to queue
            connectController()
            return
        }
        val (windowedItems, windowIdx) = buildWindowedMediaQueue(activeQueue, index)
        val startPlayback: (Long) -> Unit = { startPosMs ->
            val clampedStartMs = startPosMs.coerceAtLeast(0L)
            try {
                if (autoDjTrigger && currentTrackObj?.uri != track.uri) {
                    commitIncomingUiMetadata()
                }
                player.setMediaItems(windowedItems, windowIdx, clampedStartMs)
                player.prepare()
                applyPlaybackParameters()
                val sessionId = MediaPlaybackService.audioSessionId.value
                if (sessionId > 0) {
                    initHardwareEqualizer(sessionId)
                } else {
                    applyEqualizerBandsToHardware()
                }
                // Media3 prepara/arranca de forma asíncrona: marcar estado optimista hasta que onIsPlayingChanged confirme
                optimisticPlayRequestedAtMs = SystemClock.elapsedRealtime()
                currentPosition = clampedStartMs
                positionSampledAtMs = System.nanoTime() / 1_000_000.0
                positionDiscontinuity++
                if (track.durationMs > 0L) {
                    totalDuration = track.durationMs
                }
                isPlaying = true
                player.playWhenReady = true
                player.play()
                savePlaybackSnapshot(force = true)
                IzemWidgetHelper.updateAllWidgets(
                    context = getApplication(),
                    overrideTitle = track.title,
                    overrideArtist = track.artist,
                    overrideArtUri = track.albumArtPath,
                    overrideIsPlaying = true,
                    overrideAlbum = track.album,
                    overrideYear = track.year,
                    overrideFormat = track.format,
                    overrideIsFavorite = isTrackFavorite(track.title)
                )
            } catch (e: Exception) {
                e.printStackTrace()
                try {
                    player.setMediaItem(buildSafeMediaItem(track), clampedStartMs)
                    player.prepare()
                    applyPlaybackParameters()
                    applyEqualizerBandsToHardware()
                    optimisticPlayRequestedAtMs = SystemClock.elapsedRealtime()
                    currentPosition = clampedStartMs
                    positionSampledAtMs = System.nanoTime() / 1_000_000.0
                    positionDiscontinuity++
                    isPlaying = true
                    player.playWhenReady = true
                    player.play()
                } catch (_: Exception) {
                    optimisticPlayRequestedAtMs = 0L
                    isPlaying = false
                }
            }
        }

        val service = MediaPlaybackService.instance
        val requestedOverlapMs = (crossfadeSeconds * 1000L).coerceIn(1_500L, 10_000L)
        val canDualDeckMix = autoDjTrigger &&
            isPlaying &&
            crossfadeSeconds > 0 &&
            !isCrossfading &&
            djStyle != DjTransitionStyle.OFF &&
            service != null &&
            outgoingTrack?.uri != track.uri

        if (canDualDeckMix) {
            val djService = service!!
            isCrossfading = true
            djTransitionJob = viewModelScope.launch {
                try {
                    djService.performDualDeckDjTransition(
                        incomingQueue = windowedItems,
                        incomingStartIndex = windowIdx,
                        outgoingUri = outgoingTrack?.uri.orEmpty(),
                        outgoingTitle = outgoingTitleSnapshot.ifBlank { outgoingTrack?.title ?: track.title },
                        outgoingDurationMs = outgoingDurationSnapshot,
                        incomingUri = track.uri,
                        incomingTitle = track.title,
                        incomingDurationMs = track.durationMs,
                        requestedStyle = djStyle,
                        durationMs = requestedOverlapMs,
                        userSpeed = playbackSpeed,
                        userPitch = playbackPitch,
                        onMidpointAdopted = {
                            if (autoDjTrigger) {
                                commitIncomingUiMetadata()
                            } else {
                                val sessionId = MediaPlaybackService.audioSessionId.value
                                if (sessionId > 0) initHardwareEqualizer(sessionId) else applyEqualizerBandsToHardware()
                                savePlaybackSnapshot(force = true)
                            }
                            syncFromPlayer(resolveLiveStatePlayer())
                        },
                        onHandoverFallback = { cueInMs ->
                            startPlayback(cueInMs)
                        }
                    )
                } finally {
                    isCrossfading = false
                }
            }
        } else if (autoDjTrigger && isPlaying && crossfadeSeconds > 0 && !isCrossfading) {
            performCrossfadeTransition { startPlayback(0L) }
        } else {
            startPlayback(0L)
        }
    }

    private fun startTrackingProgress() {
        progressTrackingJob?.cancel()
        progressTrackingJob = viewModelScope.launch {
            while (true) {
                val djArmed = crossfadeSeconds > 0 && djStyle != DjTransitionStyle.OFF
                val livePlayer = resolveLiveStatePlayer()
                val nowLoop = SystemClock.elapsedRealtime()
                val shouldPoll = shouldPollPlaybackProgress(
                    uiIsPlaying = isPlaying,
                    playerIsPlaying = livePlayer?.isPlaying == true,
                    playWhenReady = livePlayer?.playWhenReady == true,
                    playbackState = livePlayer?.playbackState ?: playbackState,
                    isAppInForeground = isAppInForeground,
                    djArmed = djArmed,
                    optimisticPlayPending = isOptimisticPlayActive(nowLoop)
                )
                if (!shouldPoll) {
                    snapshotFlow {
                        val armedNow = crossfadeSeconds > 0 && djStyle != DjTransitionStyle.OFF
                        val p = resolveLiveStatePlayer()
                        val poll = shouldPollPlaybackProgress(
                            uiIsPlaying = isPlaying,
                            playerIsPlaying = p?.isPlaying == true,
                            playWhenReady = p?.playWhenReady == true,
                            playbackState = p?.playbackState ?: playbackState,
                            isAppInForeground = isAppInForeground,
                            djArmed = armedNow,
                            optimisticPlayPending = isOptimisticPlayActive()
                        )
                        poll
                    }.first { it }
                }

                var nextPollMs = 65L
                try {
                    resolveLiveStatePlayer()?.let { p ->
                        val now = SystemClock.elapsedRealtime()
                        val pos = p.currentPosition.coerceAtLeast(0L)
                        val liveDur = p.duration.takeIf { it > 0L && it != androidx.media3.common.C.TIME_UNSET }
                        val dur = liveDur ?: (currentTrackObj?.durationMs ?: 0L).coerceAtLeast(0L)
                        val rawPlaying = p.isPlaying
                        if (rawPlaying) {
                            optimisticPlayRequestedAtMs = 0L
                        } else if (p.playbackState == Player.STATE_ENDED ||
                            (!p.playWhenReady && !isOptimisticPlayActive(now))
                        ) {
                            optimisticPlayRequestedAtMs = 0L
                        }
                        if (isAppInForeground) {
                            if (now >= seekGraceUntilMs) {
                                currentPosition = pos
                                positionSampledAtMs = System.nanoTime() / 1_000_000.0
                            }
                            if (dur > 0L) {
                                totalDuration = dur
                            }
                        }
                        playbackState = p.playbackState
                        val effectivePlaying = resolveEffectivePlayingState(
                            playerIsPlaying = rawPlaying,
                            playWhenReady = p.playWhenReady,
                            playbackState = p.playbackState,
                            playbackSuppressionReason = p.playbackSuppressionReason,
                            optimisticPlayRequestedAtMs = optimisticPlayRequestedAtMs,
                            nowMs = now
                        )
                        if (isPlaying != effectivePlaying) {
                            isPlaying = effectivePlaying
                        }

                        val activeTrack = currentTrackObj
                        val completed = sessionTracker.onPlaybackHeartbeat(
                            trackUri = activeTrack?.uri,
                            title = trackTitle,
                            artist = trackArtist,
                            album = trackAlbum,
                            year = trackYear,
                            genre = trackGenre,
                            durationMs = dur,
                            isPlaying = rawPlaying,
                            nowClockMs = now,
                            trackingEnabled = wrappedEnabled
                        )
                        if (completed != null) {
                            persistCompletedSession(completed)
                        }

                        if (rawPlaying) {
                            snapshotPersistTickCount++
                            if (snapshotPersistTickCount % 55 == 0) {
                                savePlaybackSnapshot()
                            }

                            // Atenuación analógica automática al final de la pista o último tema del álbum
                            val timerMode = sleepTimerState.mode
                            if (timerMode == SleepTimerMode.END_OF_TRACK || timerMode == SleepTimerMode.END_OF_ALBUM) {
                                val activeQueueForTimer = if (currentQueue.isNotEmpty()) currentQueue else filteredTrackList.ifEmpty { trackList }
                                val timerIdx = activeTrack?.let { t ->
                                    activeQueueForTimer.indexOfFirst { it.uri == t.uri }.takeIf { it >= 0 }
                                } ?: currentTrackIndex
                                val shouldFadeNow = timerMode == SleepTimerMode.END_OF_TRACK ||
                                    isLastTrackOfCurrentAlbum(activeQueueForTimer, timerIdx)
                                val remainingTrackMs = (dur - pos).coerceAtLeast(0L)
                                val remTrackSec = ((remainingTrackMs + 999L) / 1000L).toInt()
                                val remAlbum = if (timerMode == SleepTimerMode.END_OF_ALBUM) {
                                    countRemainingTracksInAlbum(activeQueueForTimer, timerIdx)
                                } else 0

                                if (shouldFadeNow && dur > 3_000L && remainingTrackMs <= TRACK_END_FADE_DURATION_MS) {
                                    if (remainingTrackMs <= 180L) {
                                        if (!sleepTimerFinishInFlight) {
                                            sleepTimerFinishInFlight = true
                                            viewModelScope.launch {
                                                try {
                                                    finishSleepTimerPause()
                                                } finally {
                                                    sleepTimerFinishInFlight = false
                                                }
                                            }
                                        }
                                    } else {
                                        val prog = (1f - (remainingTrackMs.toFloat() / TRACK_END_FADE_DURATION_MS.toFloat())).coerceIn(0f, 1f)
                                        val gain = computeAnalogFadeGain(prog)
                                        MediaPlaybackService.instance?.setSleepFadeGain(gain)
                                        cozyAmbienceEngine.setSleepFadeGain(gain)
                                        sleepTimerState = sleepTimerState.copy(
                                            remainingSeconds = remTrackSec,
                                            isFadingOut = true,
                                            fadeProgress = prog,
                                            remainingAlbumTracks = remAlbum
                                        )
                                    }
                                } else {
                                    sleepTimerState = sleepTimerState.copy(
                                        remainingSeconds = remTrackSec,
                                        isFadingOut = false,
                                        fadeProgress = 0f,
                                        remainingAlbumTracks = remAlbum
                                    )
                                }
                            }

                            if (crossfadeSeconds > 0 && djStyle != DjTransitionStyle.OFF && !isRepeatOne && !isCrossfading && dur > 8_000L && activeTrack != null && pos > 2_000L) {
                                val remainingMs = dur - pos
                                val activeQueue = if (currentQueue.isNotEmpty()) currentQueue else filteredTrackList.ifEmpty { trackList }
                                val curIdx = activeQueue.indexOfFirst { it.uri == activeTrack.uri }
                                val upcomingTrack = if (activeQueue.size > 1 && curIdx >= 0) {
                                    activeQueue[(curIdx + 1) % activeQueue.size].takeIf { it.uri != activeTrack.uri }
                                } else null

                                val outAnalysis = currentTrackAnalysis ?: DjTrackAnalyzer.getCached(activeTrack.uri)
                                val trailingSilenceMs = if (outAnalysis != null && outAnalysis.fadeOutEndMs in (dur - 11_000L)..dur) {
                                    (dur - outAnalysis.fadeOutEndMs).coerceIn(0L, 9_000L)
                                } else 0L
                                val baseOverlapMs = (crossfadeSeconds * 1000L).coerceIn(1_500L, 10_000L)
                                val triggerRemainingMs = (baseOverlapMs + trailingSilenceMs).coerceAtMost((dur * 45L) / 100L)

                                if (activeTrack.uri == autoTriggerLockUri && remainingMs > triggerRemainingMs + 2500L) {
                                    autoTriggerLockUri = null
                                }
                                if (upcomingTrack != null &&
                                    activeTrack.uri != autoTriggerLockUri &&
                                    remainingMs in 1..triggerRemainingMs
                                ) {
                                    autoTriggerLockUri = activeTrack.uri
                                    playTrack(upcomingTrack, queue = null, autoDjTrigger = true)
                                }
                                if (!isAppInForeground) {
                                    nextPollMs = if (remainingMs <= triggerRemainingMs + 6_000L) 85L else 320L
                                }
                            } else if (!isAppInForeground) {
                                nextPollMs = 320L
                            }
                        }
                    }
                } catch (_: Exception) {}
                delay(nextPollMs.milliseconds)
            }
        }
    }

    private fun resolvePreferredDemoDirectory(app: Application): File {
        val selectedCandidate = selectedMusicRootPath.takeIf { it.isNotBlank() }?.let { raw ->
            val f = File(raw)
            if (f.name.equals("Izem", ignoreCase = true)) f else File(f, "Izem")
        }
        val publicMusicIzem = runCatching {
            File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC), "Izem")
        }.getOrNull()
        val appExtMusicIzem = app.getExternalFilesDir(Environment.DIRECTORY_MUSIC)?.let { File(it, "Izem") }
        val internalFallback = File(app.filesDir, "izem_demo")

        for (candidate in listOfNotNull(selectedCandidate, publicMusicIzem, appExtMusicIzem, internalFallback)) {
            val ok = runCatching {
                if (!candidate.exists()) candidate.mkdirs()
                val probe = File(candidate, ".izem_write_probe")
                probe.writeText("ok")
                probe.delete()
                candidate.exists() && candidate.canWrite()
            }.getOrDefault(false)
            if (ok) return candidate
        }
        return internalFallback.apply { mkdirs() }
    }

    fun loadDemoTracks() {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val app = getApplication<Application>()
                val demoDir = resolvePreferredDemoDirectory(app)
                val legacyDir = File(app.filesDir, "izem_demo")

                // Limpiar antiguas demos WAV/M4A de versiones previas para no duplicar en catálogo
                trackDao.getAllTracks()
                    .filter {
                        (it.uri.contains("izem_demo_") && it.uri.endsWith(".wav")) ||
                            (it.uri.contains("izem_mj_") && it.uri.endsWith(".m4a"))
                    }
                    .forEach { old ->
                        runCatching { trackDao.deleteTrackByUri(old.uri) }
                    }
                if (legacyDir.exists()) {
                    listOf("izem_mj_baby_be_mine.m4a", "izem_mj_billie_jean.m4a").forEach { oldName ->
                        runCatching { File(legacyDir, oldName).delete() }
                    }
                }

                val coverFile = File(demoDir, "cover.jpg")
                if (!coverFile.exists() || coverFile.length() == 0L) {
                    app.resources.openRawResource(R.drawable.izem_mj_thriller_cover).use { input ->
                        coverFile.outputStream().use { output -> input.copyTo(output) }
                    }
                }
                val coverUriStr = Uri.fromFile(coverFile).toString()

                data class MjSpec(
                    val resId: Int,
                    val fileName: String,
                    val title: String,
                    val trackNumber: Int,
                    val fallbackDurationMs: Long,
                    val fallbackBitrateKbps: Int
                )
                val specs = listOf(
                    MjSpec(R.raw.izem_mj_baby_be_mine, "02 - Baby Be Mine.mp3", "Baby Be Mine", 2, 262_000L, 64),
                    MjSpec(R.raw.izem_mj_billie_jean, "06 - Billie Jean (Preview).mp3", "Billie Jean (Preview)", 6, 30_000L, 96)
                )

                val existingMap = trackDao.getAllTracks().associateBy { it.uri }
                val toInsert = mutableListOf<TrackEntity>()
                specs.forEach { spec ->
                    val outFile = File(demoDir, spec.fileName)
                    if (!outFile.exists() || outFile.length() == 0L) {
                        app.resources.openRawResource(spec.resId).use { input ->
                            outFile.outputStream().use { output -> input.copyTo(output) }
                        }
                    }
                    val uri = Uri.fromFile(outFile)
                    val uriStr = uri.toString()
                    val tech = AudioTechnicalInfoExtractor.extractFromUri(app, uriStr)
                    var realDurationMs = spec.fallbackDurationMs
                    val mmr = MediaMetadataRetriever()
                    try {
                        mmr.setDataSource(app, uri)
                        val dur = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
                        if (dur != null && dur > 0L) realDurationMs = dur
                    } catch (_: Exception) {
                    } finally {
                        runCatching { mmr.release() }
                    }

                    val entity = TrackEntity(
                        uri = uriStr,
                        title = spec.title,
                        artist = "Michael Jackson",
                        album = "Thriller",
                        albumArtPath = coverUriStr,
                        year = "1982",
                        trackNumber = spec.trackNumber,
                        format = "MP3",
                        genre = "Pop / Post-Disco",
                        durationMs = realDurationMs,
                        fileSizeBytes = outFile.length(),
                        bitrateKbps = if (tech.bitrateKbps > 0) tech.bitrateKbps else spec.fallbackBitrateKbps,
                        sampleRateHz = if (tech.sampleRateHz > 0) tech.sampleRateHz else 44_100,
                        bitDepth = if (tech.bitDepth > 0) tech.bitDepth else 16,
                        albumArtist = "Michael Jackson"
                    )
                    if (!existingMap.containsKey(uriStr)) {
                        toInsert.add(entity)
                    } else {
                        val existing = existingMap[uriStr]!!
                        if (existing.format != "MP3" || existing.albumArtPath != coverUriStr) {
                            runCatching { trackDao.updateTrack(CatalogDeduplicator.mergePreservingUserData(existing, entity)) }
                        }
                    }
                }
                if (toInsert.isNotEmpty()) {
                    trackDao.insertTracks(toInsert)
                }
                val refreshed = trackDao.getAllTracks().filter { CatalogDeduplicator.isValidPersistedTrack(it) }
                withContext(Dispatchers.Main) {
                    trackList = sortTracks(refreshed, sortOrder)
                    if (currentQueue.isEmpty()) currentQueue = trackList
                }
            } catch (_: Exception) {}
        }
    }

    // ---- Manual Backup Preview / Export / Validate / Import ----

    suspend fun buildBackupPreview(selection: BackupCategorySelection): BackupPreviewStats {
        val plCount = withContext(Dispatchers.Main) { playlistNames.size }
        return withContext(Dispatchers.IO) {
            val tracks = try { trackDao.getAllTracks() } catch (_: Exception) { emptyList() }
            val history = try { historyDao.getAllEvents() } catch (_: Exception) { emptyList() }
            IzemBackupManager.estimateBackupSize(
                tracks = tracks,
                historyEvents = history,
                playlistCount = plCount,
                selection = selection
            )
        }
    }

    suspend fun buildLivePersonalJsonPreview(): String {
        val (namesSnap, songsSnap, coversSnap, descSnap, tagsSnap) = withContext(Dispatchers.Main) {
            listOf(playlistNames.toList(), playlistSongsMap.toMap(), playlistCoversMap.toMap(), playlistDescriptionsMap.toMap(), playlistTagsMap.toMap())
        }
        val profileSnap = userProfile
        return withContext(Dispatchers.IO) {
            val tracks = try { trackDao.getAllTracks() } catch (_: Exception) { emptyList() }
            val history = try { historyDao.getAllEvents() } catch (_: Exception) { emptyList() }
            @Suppress("UNCHECKED_CAST")
            IzemBackupManager.exportToJsonString(
                tracks = tracks,
                historyEvents = history,
                playlistNames = namesSnap as List<String>,
                playlistSongsMap = songsSnap as Map<String, String>,
                playlistCoversMap = coversSnap as Map<String, String>,
                studioPrefs = studioPrefs,
                dspPrefs = prefs,
                selection = BackupCategorySelection(),
                playlistDescriptionsMap = descSnap as Map<String, String>,
                playlistTagsMap = tagsSnap as Map<String, String>,
                userProfile = profileSnap
            )
        }
    }

    suspend fun exportBackupToUri(
        targetUri: Uri,
        selection: BackupCategorySelection
    ): Boolean {
        val (namesSnap, songsSnap, coversSnap) = withContext(Dispatchers.Main) {
            Triple(playlistNames.toList(), playlistSongsMap.toMap(), playlistCoversMap.toMap())
        }
        val (descsSnap, tagsSnap, profileSnap) = withContext(Dispatchers.Main) {
            Triple(playlistDescriptionsMap.toMap(), playlistTagsMap.toMap(), userProfile)
        }
        return withContext(Dispatchers.IO) {
            try {
                val tracks = trackDao.getAllTracks()
                val history = historyDao.getAllEvents()
                val json = IzemBackupManager.exportToJsonString(
                    tracks = tracks,
                    historyEvents = history,
                    playlistNames = namesSnap,
                    playlistSongsMap = songsSnap,
                    playlistCoversMap = coversSnap,
                    studioPrefs = studioPrefs,
                    dspPrefs = prefs,
                    selection = selection,
                    playlistDescriptionsMap = descsSnap,
                    playlistTagsMap = tagsSnap,
                    userProfile = profileSnap
                )
                getApplication<Application>().contentResolver.openOutputStream(targetUri)?.use { out ->
                    out.write(json.toByteArray(Charsets.UTF_8))
                    out.flush()
                } ?: return@withContext false
                true
            } catch (_: Exception) {
                false
            }
        }
    }

    suspend fun exportBitChordBackupToUri(
        targetUri: Uri,
        selection: BackupCategorySelection
    ): Boolean {
        val (namesSnap, songsSnap, coversSnap) = withContext(Dispatchers.Main) {
            Triple(playlistNames.toList(), playlistSongsMap.toMap(), playlistCoversMap.toMap())
        }
        val (descsSnap, tagsSnap, profileSnap) = withContext(Dispatchers.Main) {
            Triple(playlistDescriptionsMap.toMap(), playlistTagsMap.toMap(), userProfile)
        }
        return withContext(Dispatchers.IO) {
            try {
                val tracks = trackDao.getAllTracks()
                val history = historyDao.getAllEvents()
                val json = IzemBackupManager.exportToBitChordJsonString(
                    tracks = tracks,
                    historyEvents = history,
                    playlistNames = namesSnap,
                    playlistSongsMap = songsSnap,
                    playlistCoversMap = coversSnap,
                    studioPrefs = studioPrefs,
                    dspPrefs = prefs,
                    selection = selection,
                    playlistDescriptionsMap = descsSnap,
                    playlistTagsMap = tagsSnap,
                    userProfile = profileSnap
                )
                getApplication<Application>().contentResolver.openOutputStream(targetUri)?.use { out ->
                    out.write(json.toByteArray(Charsets.UTF_8))
                    out.flush()
                } ?: return@withContext false
                true
            } catch (_: Exception) {
                false
            }
        }
    }

    suspend fun validateBackupUri(sourceUri: Uri): BackupValidationResult = withContext(Dispatchers.IO) {
        try {
            val text = getApplication<Application>().contentResolver.openInputStream(sourceUri)?.use { input ->
                input.bufferedReader(Charsets.UTF_8).readText()
            } ?: return@withContext BackupValidationResult.Invalid("No se pudo abrir el archivo de respaldo.")
            IzemBackupManager.validateBackupJson(text)
        } catch (e: Exception) {
            BackupValidationResult.Invalid("Error al leer el archivo: ${e.message ?: "desconocido"}")
        }
    }

    suspend fun applyBackupImport(
        summary: ParsedBackupSummary,
        strategy: BackupImportStrategy
    ): Boolean {
        val (namesSnap, songsSnap) = withContext(Dispatchers.Main) {
            playlistNames.toList() to playlistSongsMap.toMap()
        }
        return withContext(Dispatchers.IO) {
            try {
                if (summary.tracks.isNotEmpty()) {
                    val existingTracks = trackDao.getAllTracks()
                    val existingByUri = existingTracks.associateBy { it.uri }
                    if (strategy == BackupImportStrategy.REPLACE_SELECTED) {
                        val incomingUris = summary.tracks.map { it.uri }.toHashSet()
                        existingTracks.forEach { old ->
                            if (old.uri !in incomingUris) {
                                trackDao.deleteTrackByUri(old.uri)
                            }
                        }
                    }
                    summary.tracks.forEach { incoming ->
                        val current = existingByUri[incoming.uri]
                        if (current == null || strategy == BackupImportStrategy.REPLACE_SELECTED) {
                            trackDao.insertTrack(incoming)
                        } else {
                            val merged = CatalogDeduplicator.mergePreservingUserData(current, incoming)
                            trackDao.updateTrack(merged)
                        }
                    }
                }

                if (summary.historyEvents.isNotEmpty()) {
                    if (strategy == BackupImportStrategy.REPLACE_SELECTED) {
                        historyDao.clearHistory()
                        historyDao.insertEvents(summary.historyEvents)
                    } else {
                        val existingKeys = historyDao.getAllEvents()
                            .map { "${it.trackUri}_${it.timestampMs}" }
                            .toHashSet()
                        val toAdd = summary.historyEvents.filter { "${it.trackUri}_${it.timestampMs}" !in existingKeys }
                        if (toAdd.isNotEmpty()) historyDao.insertEvents(toAdd)
                    }
                }

                if (summary.playlistNames.isNotEmpty()) {
                    val mergedNames = if (strategy == BackupImportStrategy.REPLACE_SELECTED) {
                        summary.playlistNames.distinct()
                    } else {
                        (namesSnap + summary.playlistNames).distinct()
                    }
                    val editor = prefs.edit().putString("saved_playlists", mergedNames.joinToString("|"))
                    if (strategy == BackupImportStrategy.REPLACE_SELECTED) {
                        val mergedSet = mergedNames.toHashSet()
                        namesSnap.forEach { oldName ->
                            if (oldName !in mergedSet) {
                                editor.remove("pl_songs_$oldName")
                                editor.remove("pl_cover_$oldName")
                            }
                        }
                    }
                    summary.playlistNames.forEach { pName ->
                        val incomingSongs = summary.playlistSongsMap[pName].orEmpty().split("|").filter { it.isNotBlank() }
                        val finalSongs = if (strategy == BackupImportStrategy.REPLACE_SELECTED) {
                            incomingSongs
                        } else {
                            val cur = songsSnap[pName].orEmpty().split("|").filter { it.isNotBlank() }
                            (cur + incomingSongs).distinct()
                        }
                        editor.putString("pl_songs_$pName", finalSongs.joinToString("|"))
                        val cov = summary.playlistCoversMap[pName]
                        if (!cov.isNullOrBlank()) editor.putString("pl_cover_$pName", cov)
                        val desc = summary.playlistDescriptionsMap[pName]
                        if (!desc.isNullOrBlank()) editor.putString("pl_desc_$pName", desc)
                        val tags = summary.playlistTagsMap[pName]
                        if (!tags.isNullOrBlank()) editor.putString("pl_tags_$pName", tags)
                    }
                    editor.apply()
                    withContext(Dispatchers.Main) {
                        loadPersistedPlaylists()
                    }
                }

                summary.userProfile?.let { importedProfile ->
                    prefs.edit()
                        .putString("profile_display_name", importedProfile.displayName)
                        .putString("profile_handle", importedProfile.handle)
                        .putString("profile_bio", importedProfile.bio)
                        .putString("profile_quote", importedProfile.signatureQuote)
                        .putString("profile_avatar_path", importedProfile.avatarPath)
                        .putLong("profile_created_ms", if (importedProfile.createdAtMs > 0L) importedProfile.createdAtMs else System.currentTimeMillis())
                        .apply()
                    withContext(Dispatchers.Main) {
                        userProfile = importedProfile
                    }
                }

                if (summary.studioSettings.isNotEmpty()) {
                    IzemBackupManager.applyPrefsMap(studioPrefs, summary.studioSettings)
                }
                if (summary.dspSettings.isNotEmpty()) {
                    IzemBackupManager.applyPrefsMap(prefs, summary.dspSettings)
                }

                withContext(Dispatchers.Main) {
                    reloadSettingsFromPrefs()
                }
                loadTracks()
                refreshWrappedOverview()
                true
            } catch (_: Exception) {
                false
            }
        }
    }

    fun reloadSettingsFromPrefs() {
        crossfadeSeconds = studioPrefs.getInt("crossfade_sec", 0).coerceIn(0, 10)
        djStyle = DjTransitionStyle.entries.find {
            it.name == studioPrefs.getString("dj_transition_style", DjTransitionStyle.AUTO.name)
        } ?: DjTransitionStyle.AUTO
        gaplessEnabled = studioPrefs.getBoolean("gapless_enabled", true)
        replayGainEnabled = studioPrefs.getBoolean("replay_gain", true)
        replayGainMode = ReplayGainMode.entries.find {
            it.name == studioPrefs.getString(
                "replay_gain_mode",
                if (replayGainEnabled) ReplayGainMode.AUTO.name else ReplayGainMode.OFF.name
            )
        } ?: if (replayGainEnabled) ReplayGainMode.AUTO else ReplayGainMode.OFF
        vinylWarmthEnabled = studioPrefs.getBoolean("vinyl_warmth", false)
        wrappedEnabled = studioPrefs.getBoolean("wrapped_enabled", true)
        playbackSpeed = prefs.getFloat("dsp_speed", 1.00f).coerceIn(0.25f, 2.50f)
        playbackPitch = prefs.getFloat("dsp_pitch", 1.00f).coerceIn(0.50f, 2.00f)
        eqEnabled = prefs.getBoolean("eq_enabled", true)
        eqPresetName = prefs.getString("eq_preset", "Izem Studio") ?: "Izem Studio"
        val defaultBands = listOf(2.0f, 1.0f, 0.0f, 1.5f, 2.5f)
        for (i in 0..4) {
            eqBandGainsDb[i] = prefs.getFloat("eq_b$i", defaultBands[i]).coerceIn(-12f, 12f)
        }
        sortOrder = TrackSortOrder.entries.find {
            it.name == prefs.getString("track_sort_order", TrackSortOrder.TITLE_ASC.name)
        } ?: TrackSortOrder.TITLE_ASC
        lyricsOffsetMs = prefs.getLong("lyrics_offset_ms", 0L).coerceIn(-5000L, 5000L)

        applyPlaybackParameters()
        applyEqualizerBandsToHardware()
        updateReplayGainMode(replayGainMode)
        updateVinylWarmth(vinylWarmthEnabled)
        syncDjStandbyResources()
    }

    /** Backwards-compatible summary model for WrappedStoryScreen, computed strictly from real data. */
    fun getWrappedStats(): WrappedStats {
        val ov = wrappedOverview
        val topArtists = ov.topArtists.take(5).map { it.name to (it.totalTimeMs / 60_000L).coerceAtLeast(0L) }
        val topTracks = ov.topTracks.take(5).map { it.name to it.count.toLong().coerceAtLeast(0L) }
        val verifiedGenre = ov.topGenres.firstOrNull()?.name.orEmpty()
        return WrappedStats(
            totalMinutes = ov.totalMinutes,
            topArtists = topArtists,
            topTracks = topTracks,
            dominantGenre = verifiedGenre
        )
    }
}

/**
 * Pure JVM helper for startup library policy:
 * skips expensive storage rescans when Room already holds cached tracks.
 */
internal fun shouldTriggerLaunchLibraryScan(
    cachedTrackCount: Int,
    forceRescanRequested: Boolean = false
): Boolean = forceRescanRequested || cachedTrackCount <= 0

/**
 * Pure JVM helper for per-track lyrics sync offset storage.
 * Falls back to the global `"lyrics_offset_ms"` key when no track URI is active.
 */
internal fun lyricsOffsetPrefKeyForTrack(trackUri: String?): String {
    val clean = trackUri?.trim().orEmpty()
    return if (clean.isEmpty()) "lyrics_offset_ms" else "lyrics_offset_track_${clean.hashCode()}"
}
