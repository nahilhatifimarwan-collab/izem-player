package com.example.miplayerv13.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.media.AudioManager
import android.net.Uri
import android.os.Bundle
import android.os.Parcel
import androidx.annotation.OptIn
import androidx.core.content.ContextCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.DeviceInfo
import androidx.media3.common.ForwardingPlayer
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Metadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.text.Cue
import androidx.media3.common.text.CueGroup
import androidx.media3.common.util.BitmapLoader
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSourceBitmapLoader
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import java.util.IdentityHashMap
import kotlin.math.roundToInt
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.CommandButton
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import com.example.miplayerv13.audio.DjMixCurve
import com.example.miplayerv13.audio.DjMixVisualState
import com.example.miplayerv13.audio.DjTrackAnalysis
import com.example.miplayerv13.audio.DjTrackAnalyzer
import com.example.miplayerv13.audio.DjTransitionFilterProcessor
import com.example.miplayerv13.audio.DjTransitionStyle
import com.example.miplayerv13.audio.DjVisualFeed
import com.example.miplayerv13.audio.IzemAutoMixPlanner
import com.example.miplayerv13.data.IzemDiagnostics
import com.example.miplayerv13.audio.ReplayGainAudioProcessor
import com.example.miplayerv13.audio.buildDjAwareExoPlayer
import com.example.miplayerv13.widgets.IzemWidgetHelper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicInteger

data class ServicePlaybackSnapshot(
    val isPlaying: Boolean = false,
    val playWhenReady: Boolean = false,
    val playbackState: Int = Player.STATE_IDLE,
    val playbackSuppressionReason: Int = Player.PLAYBACK_SUPPRESSION_REASON_NONE,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val mediaId: String? = null
)

@OptIn(UnstableApi::class)
class MediaPlaybackService : MediaSessionService() {

    private var mediaSession: MediaSession? = null
    private lateinit var activeDeck: ExoPlayer
    private var standbyDeck: ExoPlayer? = null
    private var activeFilter = DjTransitionFilterProcessor()
    private var standbyFilter = DjTransitionFilterProcessor()
    private var activeReplayGain = ReplayGainAudioProcessor()
    private var standbyReplayGain = ReplayGainAudioProcessor()
    private val transitionEpoch = AtomicInteger(0)

    private val musicAudioAttributes = AudioAttributes.Builder()
        .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
        .setUsage(C.USAGE_MEDIA)
        .build()

    private val activeDeckListener = object : Player.Listener {
        override fun onAudioSessionIdChanged(audioSessionId: Int) {
            _audioSessionId.value = audioSessionId
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            publishPlaybackSnapshot(activeDeck)
            IzemWidgetHelper.updateAllWidgets(this@MediaPlaybackService)
            IzemLockScreenOverlayService.sync(
                this@MediaPlaybackService,
                getSharedPreferences("izem_studio_prefs", MODE_PRIVATE).getBoolean("lock_screen_overlay_enabled", false)
            )
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            publishPlaybackSnapshot(activeDeck)
        }

        override fun onPlaybackSuppressionReasonChanged(playbackSuppressionReason: Int) {
            publishPlaybackSnapshot(activeDeck)
        }

        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            publishPlaybackSnapshot(activeDeck)
            IzemWidgetHelper.updateAllWidgets(this@MediaPlaybackService)
            IzemLockScreenOverlayService.sync(
                this@MediaPlaybackService,
                getSharedPreferences("izem_studio_prefs", MODE_PRIVATE).getBoolean("lock_screen_overlay_enabled", false)
            )
        }

        override fun onPlaybackStateChanged(playbackState: Int) {
            publishPlaybackSnapshot(activeDeck)
            IzemWidgetHelper.updateAllWidgets(this@MediaPlaybackService)
        }

        override fun onPositionDiscontinuity(
            oldPosition: Player.PositionInfo,
            newPosition: Player.PositionInfo,
            reason: Int
        ) {
            publishPlaybackSnapshot(activeDeck)
        }

        override fun onPlayerError(error: PlaybackException) {
            IzemDiagnostics.record("MediaService", "PlayerError(${error.errorCodeName}): ${error.message}")
            publishPlaybackSnapshot(activeDeck)
        }
    }

    private fun publishPlaybackSnapshot(deck: Player) {
        runCatching {
            _playbackSnapshot.value = ServicePlaybackSnapshot(
                isPlaying = deck.isPlaying,
                playWhenReady = deck.playWhenReady,
                playbackState = deck.playbackState,
                playbackSuppressionReason = deck.playbackSuppressionReason,
                positionMs = deck.currentPosition.coerceAtLeast(0L),
                durationMs = deck.duration.coerceAtLeast(0L),
                mediaId = deck.currentMediaItem?.mediaId
            )
        }
    }

    companion object {
        /** Instancia activa en memoria del servicio para control síncrono ultra-rápido */
        @Volatile
        var instance: MediaPlaybackService? = null
            private set

        /** Flujo reactivo que expone el audioSessionId real del ExoPlayer activo al ViewModel. */
        private val _audioSessionId = MutableStateFlow(0)
        val audioSessionId: StateFlow<Int> = _audioSessionId.asStateFlow()

        /** Instantánea en tiempo real del deck activo en el servicio para sincronizar ViewModel/UI. */
        private val _playbackSnapshot = MutableStateFlow(ServicePlaybackSnapshot())
        val playbackSnapshot: StateFlow<ServicePlaybackSnapshot> = _playbackSnapshot.asStateFlow()
    }

    override fun onCreate() {
        super.onCreate()
        instance = this

        activeDeck = buildDjAwareExoPlayer(
            context = this,
            filterProcessor = activeFilter,
            handleAudioFocus = true,
            replayGainProcessor = activeReplayGain
        ).apply {
            repeatMode = Player.REPEAT_MODE_ALL
            addListener(activeDeckListener)
        }

        _audioSessionId.value = activeDeck.audioSessionId
        publishPlaybackSnapshot(activeDeck)
        val safeBitmapLoader = createSafeMediaSessionBitmapLoader()
        val favCommand = SessionCommand(ACTION_SESSION_TOGGLE_FAVORITE, Bundle.EMPTY)
        val favButton = CommandButton.Builder()
            .setDisplayName("Favorito")
            .setIconResId(android.R.drawable.btn_star_big_on)
            .setSessionCommand(favCommand)
            .build()
        val sessionCallback = object : MediaSession.Callback {
            override fun onConnect(
                session: MediaSession,
                controller: MediaSession.ControllerInfo
            ): MediaSession.ConnectionResult {
                val base = MediaSession.ConnectionResult.DEFAULT_SESSION_COMMANDS
                val sessionCommands = base.buildUpon().add(favCommand).build()
                return MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                    .setAvailableSessionCommands(sessionCommands)
                    .build()
            }

            override fun onCustomCommand(
                session: MediaSession,
                controller: MediaSession.ControllerInfo,
                customCommand: SessionCommand,
                args: Bundle
            ): ListenableFuture<SessionResult> {
                if (customCommand.customAction == ACTION_SESSION_TOGGLE_FAVORITE) {
                    runCatching {
                        sendBroadcast(
                            Intent(IzemWidgetHelper.ACTION_TOGGLE_FAVORITE).setPackage(packageName)
                        )
                    }
                    return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
                }
                return super.onCustomCommand(session, controller, customCommand, args)
            }
        }
        mediaSession = MediaSession.Builder(this, wrapPlayerForMediaSession(activeDeck))
            .setBitmapLoader(safeBitmapLoader)
            .setCallback(sessionCallback)
            .build()
        mediaSession?.setCustomLayout(listOf(favButton))

        runCatching {
            ContextCompat.registerReceiver(
                this,
                becomingNoisyReceiver,
                IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY),
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            noisyReceiverRegistered = true
        }
        runCatching {
            val screenFilter = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_USER_PRESENT)
            }
            ContextCompat.registerReceiver(
                this,
                lockScreenReceiver,
                screenFilter,
                ContextCompat.RECEIVER_NOT_EXPORTED
            )
            lockScreenReceiverRegistered = true
        }
    }

    private val lockScreenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != Intent.ACTION_SCREEN_ON) return
            val enabled = getSharedPreferences("izem_studio_prefs", MODE_PRIVATE)
                .getBoolean("lock_screen_overlay_enabled", false)
            if (!enabled) return
            val km = runCatching { getSystemService(Context.KEYGUARD_SERVICE) as? android.app.KeyguardManager }.getOrNull()
            val locked = km?.isKeyguardLocked == true
            val playing = runCatching { activeDeck.isPlaying || activeDeck.playWhenReady }.getOrDefault(false)
            if (locked && playing) {
                runCatching {
                    startActivity(
                        Intent(this@MediaPlaybackService, IzemLockScreenActivity::class.java).apply {
                            addFlags(
                                Intent.FLAG_ACTIVITY_NEW_TASK or
                                    Intent.FLAG_ACTIVITY_SINGLE_TOP or
                                    Intent.FLAG_ACTIVITY_NO_USER_ACTION
                            )
                        }
                    )
                }
            }
        }
    }

    private var lockScreenReceiverRegistered: Boolean = false

    private val becomingNoisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                transitionEpoch.incrementAndGet()
                runCatching { standbyDeck?.pause() }
                runCatching { activeDeck.pause() }
                DjVisualFeed.clear()
                publishPlaybackSnapshot(activeDeck)
            }
        }
    }

    private var noisyReceiverRegistered: Boolean = false

    private val ACTION_SESSION_TOGGLE_FAVORITE = "com.example.miplayerv13.TOGGLE_FAVORITE"

    private fun wrapPlayerForMediaSession(delegate: ExoPlayer): Player =
        MediaSessionSafePlayer(delegate)

    private fun createSafeMediaSessionBitmapLoader(): BitmapLoader {
        val parcelSupported = isBitmapParcelSupported()
        val delegate = DataSourceBitmapLoader(this)
        return object : BitmapLoader {
            override fun supportsMimeType(mimeType: String): Boolean {
                return parcelSupported && delegate.supportsMimeType(mimeType)
            }

            override fun decodeBitmap(data: ByteArray): ListenableFuture<Bitmap> {
                // Never decode raw artworkData bytes in MediaSession; only artworkUri is supported
                return Futures.immediateFailedFuture(
                    UnsupportedOperationException("Raw artworkData disabled for MediaSession; use artworkUri")
                )
            }

            override fun loadBitmap(uri: Uri): ListenableFuture<Bitmap> {
                if (!parcelSupported) {
                    return Futures.immediateFailedFuture(
                        UnsupportedOperationException("Bitmap parceling unsupported in host runtime")
                    )
                }
                return delegate.loadBitmap(uri)
            }

            override fun loadBitmapFromMetadata(metadata: MediaMetadata): ListenableFuture<Bitmap>? {
                if (!parcelSupported) return null
                val uri = metadata.artworkUri ?: return null
                return delegate.loadBitmap(uri)
            }
        }
    }

    private fun isBitmapParcelSupported(): Boolean {
        var parcel: Parcel? = null
        var bmp: Bitmap? = null
        return try {
            parcel = Parcel.obtain()
            bmp = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
            bmp.writeToParcel(parcel, 0)
            true
        } catch (_: Throwable) {
            false
        } finally {
            runCatching { bmp?.recycle() }
            runCatching { parcel?.recycle() }
        }
    }

    private fun ensureStandbyDeck(): ExoPlayer {
        return standbyDeck ?: buildDjAwareExoPlayer(
            context = this,
            filterProcessor = standbyFilter,
            handleAudioFocus = false,
            replayGainProcessor = standbyReplayGain
        ).apply {
            repeatMode = Player.REPEAT_MODE_OFF
        }.also { standbyDeck = it }
    }

    fun setActiveReplayGainLinear(linear: Float) {
        activeReplayGain.setReplayGainLinear(linear)
    }

    fun setStandbyReplayGainLinear(linear: Float) {
        standbyReplayGain.setReplayGainLinear(linear)
    }

    fun setSleepFadeGain(gain: Float) {
        activeReplayGain.setSleepFadeGain(gain)
        standbyReplayGain.setSleepFadeGain(gain)
    }

    fun resetSleepFadeGain() {
        activeReplayGain.resetSleepFade()
        standbyReplayGain.resetSleepFade()
    }

    fun setDjAutoMixStandbyEnabled(enabled: Boolean) {
        if (!enabled) {
            cancelActiveDjTransition()
            standbyDeck?.let { deck ->
                runCatching {
                    deck.stop()
                    deck.clearMediaItems()
                    deck.release()
                }
            }
            standbyDeck = null
            standbyFilter.resetNeutral()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        return super.onStartCommand(intent, flags, startId)
    }

    val player: Player?
        get() = mediaSession?.player

    fun cancelActiveDjTransition(
        restoreSpeed: Float = 1f,
        restorePitch: Float = 1f,
        restoreRepeatMode: Int? = null
    ) {
        transitionEpoch.incrementAndGet()
        try {
            standbyDeck?.let { deck ->
                deck.pause()
                deck.stop()
                deck.clearMediaItems()
                deck.volume = 0f
                deck.playbackParameters = PlaybackParameters.DEFAULT
            }
            activeFilter.resetNeutral()
            standbyFilter.resetNeutral()
            activeDeck.volume = 1f
            activeDeck.playbackParameters = PlaybackParameters(
                restoreSpeed.coerceIn(0.25f, 2.5f),
                restorePitch.coerceIn(0.25f, 2.5f)
            )
            if (restoreRepeatMode != null) {
                activeDeck.repeatMode = restoreRepeatMode
            }
        } catch (_: Exception) {}
        DjVisualFeed.clear()
    }

    private fun setSessionOwner(deck: ExoPlayer, ownsFocus: Boolean) {
        try {
            deck.setAudioAttributes(musicAudioAttributes, ownsFocus)
            deck.setHandleAudioBecomingNoisy(ownsFocus)
        } catch (_: Exception) {}
    }

    /**
     * BitChord symmetric Peer-Role Swap at midpoint (`HANDOFF_AT = 0.5f`):
     * transfers audio focus cleanly from outgoing to incoming BEFORE swapping `mediaSession.player`,
     * avoiding any stop, re-buffer, or position reset on the incoming track.
     */
    private fun adoptActiveDeck(
        outgoing: ExoPlayer,
        incoming: ExoPlayer,
        preservedRepeatMode: Int = outgoing.repeatMode,
        preservedShuffle: Boolean = outgoing.shuffleModeEnabled
    ) {
        if (activeDeck === incoming) return
        setSessionOwner(incoming, ownsFocus = true)
        setSessionOwner(outgoing, ownsFocus = false)

        outgoing.removeListener(activeDeckListener)
        outgoing.repeatMode = Player.REPEAT_MODE_OFF
        incoming.repeatMode = preservedRepeatMode
        incoming.shuffleModeEnabled = preservedShuffle

        activeDeck = incoming
        standbyDeck = outgoing
        val tmpFilter = activeFilter
        activeFilter = standbyFilter
        standbyFilter = tmpFilter
        val tmpRg = activeReplayGain
        activeReplayGain = standbyReplayGain
        standbyReplayGain = tmpRg

        incoming.addListener(activeDeckListener)
        mediaSession?.player = wrapPlayerForMediaSession(incoming)
        _audioSessionId.value = incoming.audioSessionId
        publishPlaybackSnapshot(incoming)
        IzemWidgetHelper.updateAllWidgets(this@MediaPlaybackService)
    }

    suspend fun performDualDeckDjTransition(
        incomingQueue: List<MediaItem>,
        incomingStartIndex: Int,
        outgoingUri: String,
        outgoingTitle: String,
        outgoingDurationMs: Long,
        incomingUri: String,
        incomingTitle: String,
        incomingDurationMs: Long,
        requestedStyle: DjTransitionStyle,
        durationMs: Long,
        userSpeed: Float,
        userPitch: Float,
        onMidpointAdopted: () -> Unit,
        onHandoverFallback: (cueInMs: Long) -> Unit
    ) = withContext(Dispatchers.Main) {
        if (incomingQueue.isEmpty() || requestedStyle == DjTransitionStyle.OFF || durationMs <= 0L) {
            onHandoverFallback(0L)
            return@withContext
        }

        val myEpoch = transitionEpoch.incrementAndGet()
        val outDeck = activeDeck
        val preservedRepeatMode = outDeck.repeatMode
        val preservedShuffle = outDeck.shuffleModeEnabled

        // Keep outgoing deck's queue intact (never destructively removeMediaItems before handoff!);
        // only disable repeat temporarily so outDeck won't loop during blend
        outDeck.repeatMode = Player.REPEAT_MODE_OFF

        val inDeck = ensureStandbyDeck()
        val outFilt = activeFilter
        val inFilt = standbyFilter

        // Sequential analysis avoids mutex starvation between outgoing & incoming jobs
        var outAnalysis: DjTrackAnalysis? = DjTrackAnalyzer.getCached(outgoingUri)
        var inAnalysis: DjTrackAnalysis? = DjTrackAnalyzer.getCached(incomingUri)
        if (outAnalysis == null && outgoingUri.isNotBlank()) {
            outAnalysis = withContext(Dispatchers.IO) {
                withTimeoutOrNull(1_600L) {
                    DjTrackAnalyzer.analyzeTrack(this@MediaPlaybackService, outgoingUri, outgoingDurationMs)
                }
            }
        }
        if (transitionEpoch.get() != myEpoch) {
            outDeck.repeatMode = preservedRepeatMode
            return@withContext
        }
        if (inAnalysis == null && incomingUri.isNotBlank()) {
            inAnalysis = withContext(Dispatchers.IO) {
                withTimeoutOrNull(1_600L) {
                    DjTrackAnalyzer.analyzeTrack(this@MediaPlaybackService, incomingUri, incomingDurationMs)
                }
            }
        }

        if (transitionEpoch.get() != myEpoch) {
            outDeck.repeatMode = preservedRepeatMode
            return@withContext
        }

        val outBpm = outAnalysis?.bpm ?: 0f
        val inBpm = inAnalysis?.bpm ?: 0f
        val mixPlan = IzemAutoMixPlanner.planMix(
            outAnalysis = outAnalysis,
            inAnalysis = inAnalysis,
            requestedStyle = requestedStyle,
            outgoingDurationMs = outDeck.duration.coerceAtLeast(outgoingDurationMs),
            maxOverlapMs = durationMs
        )
        val beatMatchRate = mixPlan.tempoMatchRate.toFloat()
        val cueInMs = mixPlan.cueInMs
        val resolvedStyle = mixPlan.style
        IzemDiagnostics.record("AutoMix", "style=${resolvedStyle.name} outBpm=$outBpm inBpm=$inBpm rate=%.3f cue=${cueInMs}ms".format(beatMatchRate))

        var handedOff = false
        try {
            outFilt.resetNeutral()
            inFilt.resetNeutral()
            val initCutoffs = DjMixCurve.computeDualFilterCutoffs(resolvedStyle, 0f)
            outFilt.setCutoffs(initCutoffs[0], initCutoffs[1])
            inFilt.setCutoffs(initCutoffs[2], initCutoffs[3])

            inDeck.stop()
            inDeck.setMediaItems(
                incomingQueue,
                incomingStartIndex.coerceIn(0, incomingQueue.lastIndex),
                cueInMs
            )
            inDeck.playbackParameters = PlaybackParameters(
                (userSpeed * beatMatchRate).coerceIn(0.25f, 2.5f),
                userPitch
            )
            inDeck.volume = 0f
            inDeck.prepare()

            var waitMs = 0L
            while (waitMs < 1_200L && inDeck.playbackState == Player.STATE_BUFFERING && transitionEpoch.get() == myEpoch) {
                delay(15L)
                waitMs += 15L
            }
            if (transitionEpoch.get() != myEpoch) {
                inDeck.stop()
                inDeck.clearMediaItems()
                return@withContext
            }
            if (inDeck.playbackState == Player.STATE_IDLE || inDeck.playerError != null) {
                outFilt.resetNeutral()
                inFilt.resetNeutral()
                outDeck.repeatMode = preservedRepeatMode
                outDeck.volume = 1f
                onHandoverFallback(cueInMs)
                return@withContext
            }

            if (!outDeck.isPlaying || outDeck.playbackState == Player.STATE_ENDED || outDeck.playbackState == Player.STATE_IDLE) {
                handedOff = true
                outFilt.resetNeutral()
                inFilt.resetNeutral()
                inDeck.volume = 1f
                inDeck.playbackParameters = PlaybackParameters(userSpeed, userPitch)
                inDeck.play()
                adoptActiveDeck(
                    outgoing = outDeck,
                    incoming = inDeck,
                    preservedRepeatMode = preservedRepeatMode,
                    preservedShuffle = preservedShuffle
                )
                runCatching {
                    outDeck.pause()
                    outDeck.stop()
                    outDeck.clearMediaItems()
                    outDeck.volume = 0f
                }
                onMidpointAdopted()
                return@withContext
            }

            inDeck.play()

            val totalMs = durationMs.coerceIn(1_500L, 10_000L)
            val stepMs = 30L
            val steps = (totalMs / stepMs).toInt().coerceAtLeast(16)
            val beatSyncDelaySec = if (outBpm in 65f..185f) {
                (30f / outBpm).coerceIn(0.18f, 0.55f)
            } else 0.36f

            for (i in 1..steps) {
                if (transitionEpoch.get() != myEpoch) break
                val p = i.toFloat() / steps.toFloat()

                val (outVol, inVol, headroom) = DjMixCurve.computeDeckVolumes(resolvedStyle, p)
                val cutoffs = DjMixCurve.computeDualFilterCutoffs(resolvedStyle, p)
                val outLp = cutoffs[0]
                val outHp = cutoffs[1]
                val inLp = cutoffs[2]
                val inHp = cutoffs[3]

                outDeck.volume = outVol
                inDeck.volume = inVol
                outFilt.setCutoffs(outLp, outHp)
                inFilt.setCutoffs(inLp, inHp)

                // BitChord-style symmetric dual-deck BPM tempo matching (preserves userPitch)
                val (outTempoRate, inTempoRate) = DjMixCurve.computeSymmetricBeatMatchRates(outBpm, inBpm, p)
                if (outTempoRate != 1f || inTempoRate != 1f) {
                    if (!handedOff) {
                        outDeck.playbackParameters = PlaybackParameters(
                            (userSpeed * outTempoRate).coerceIn(0.25f, 2.5f),
                            userPitch
                        )
                    }
                    inDeck.playbackParameters = PlaybackParameters(
                        (userSpeed * inTempoRate).coerceIn(0.25f, 2.5f),
                        userPitch
                    )
                }

                if (resolvedStyle == DjTransitionStyle.ECHO_OUT && p >= DjMixCurve.ECHO_FROM.toFloat()) {
                    outFilt.setEcho(
                        engaged = true,
                        dryGain = DjMixCurve.echoDryLevel(p),
                        sendGain = DjMixCurve.echoSendLevel(p),
                        delaySeconds = beatSyncDelaySec
                    )
                }

                val outRemainingMs = (outDeck.duration - outDeck.currentPosition).takeIf { outDeck.duration > 0L } ?: Long.MAX_VALUE
                if (!handedOff && (p >= DjMixCurve.HANDOFF_AT || outRemainingMs <= 400L || outDeck.playbackState == Player.STATE_ENDED)) {
                    handedOff = true
                    adoptActiveDeck(
                        outgoing = outDeck,
                        incoming = inDeck,
                        preservedRepeatMode = preservedRepeatMode,
                        preservedShuffle = preservedShuffle
                    )
                    onMidpointAdopted()
                }

                DjVisualFeed.update(
                    DjMixVisualState(
                        isMixing = true,
                        progress = p,
                        style = resolvedStyle,
                        outgoingTitle = outgoingTitle,
                        incomingTitle = incomingTitle,
                        outgoingLowPassHz = outLp,
                        incomingHighPassHz = inHp,
                        outgoingBpm = outBpm,
                        incomingBpm = inBpm,
                        tempoMatchRate = beatMatchRate,
                        beatMatched = (beatMatchRate != 1f && outBpm > 0f && inBpm > 0f) ||
                            (outBpm in 60f..190f && inBpm in 60f..190f && kotlin.math.abs(outBpm - inBpm) <= 8f),
                        incomingCueMs = cueInMs,
                        outgoingBars = outAnalysis?.waveformBars.orEmpty(),
                        incomingBars = inAnalysis?.waveformBars.orEmpty(),
                        headroomTrim = headroom
                    )
                )
                delay(stepMs)
            }

            if (transitionEpoch.get() == myEpoch) {
                if (!handedOff) {
                    handedOff = true
                    adoptActiveDeck(
                        outgoing = outDeck,
                        incoming = inDeck,
                        preservedRepeatMode = preservedRepeatMode,
                        preservedShuffle = preservedShuffle
                    )
                    onMidpointAdopted()
                }
                if (resolvedStyle == DjTransitionStyle.ECHO_OUT) {
                    for (tailStep in 1..6) {
                        if (transitionEpoch.get() != myEpoch) break
                        outDeck.volume = (1f - tailStep / 6f) * 0.45f
                        delay(45L)
                    }
                }
                outDeck.pause()
                outDeck.stop()
                outDeck.clearMediaItems()
                outDeck.volume = 0f
                outDeck.playbackParameters = PlaybackParameters(userSpeed, userPitch)
                outFilt.resetNeutral()
                inFilt.resetNeutral()
                inDeck.volume = 1f
                inDeck.playbackParameters = PlaybackParameters(userSpeed, userPitch)
            }
        } catch (ce: CancellationException) {
            if (transitionEpoch.get() == myEpoch) {
                if (!handedOff) {
                    runCatching {
                        inDeck.stop()
                        inDeck.clearMediaItems()
                        inDeck.volume = 0f
                    }
                    outFilt.resetNeutral()
                    inFilt.resetNeutral()
                    outDeck.repeatMode = preservedRepeatMode
                    outDeck.volume = 1f
                    outDeck.playbackParameters = PlaybackParameters(userSpeed, userPitch)
                } else {
                    runCatching {
                        outDeck.pause()
                        outDeck.stop()
                        outDeck.clearMediaItems()
                        outDeck.volume = 0f
                        outDeck.playbackParameters = PlaybackParameters(userSpeed, userPitch)
                    }
                    outFilt.resetNeutral()
                    inFilt.resetNeutral()
                    inDeck.volume = 1f
                    inDeck.playbackParameters = PlaybackParameters(userSpeed, userPitch)
                }
            }
            throw ce
        } catch (_: Exception) {
            if (transitionEpoch.get() == myEpoch) {
                if (!handedOff) {
                    runCatching {
                        inDeck.stop()
                        inDeck.clearMediaItems()
                    }
                    outFilt.resetNeutral()
                    inFilt.resetNeutral()
                    outDeck.repeatMode = preservedRepeatMode
                    outDeck.volume = 1f
                    outDeck.playbackParameters = PlaybackParameters(userSpeed, userPitch)
                    onHandoverFallback(cueInMs)
                } else {
                    runCatching {
                        outDeck.stop()
                        outDeck.clearMediaItems()
                        outDeck.volume = 0f
                        outDeck.playbackParameters = PlaybackParameters(userSpeed, userPitch)
                    }
                    outFilt.resetNeutral()
                    inFilt.resetNeutral()
                    inDeck.volume = 1f
                    inDeck.playbackParameters = PlaybackParameters(userSpeed, userPitch)
                }
            }
        } finally {
            if (transitionEpoch.get() == myEpoch) {
                DjVisualFeed.clear()
            }
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        return mediaSession
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaSession?.player
        if (player != null) {
            if (!player.playWhenReady || player.mediaItemCount == 0 || player.playbackState == Player.STATE_ENDED) {
                stopSelf()
            }
        }
    }

    override fun onDestroy() {
        if (noisyReceiverRegistered) {
            runCatching { unregisterReceiver(becomingNoisyReceiver) }
            noisyReceiverRegistered = false
        }
        if (lockScreenReceiverRegistered) {
            runCatching { unregisterReceiver(lockScreenReceiver) }
            lockScreenReceiverRegistered = false
        }
        if (instance === this) {
            instance = null
        }
        _audioSessionId.value = 0
        _playbackSnapshot.value = ServicePlaybackSnapshot()
        transitionEpoch.incrementAndGet()
        mediaSession?.run {
            release()
            mediaSession = null
        }
        runCatching { activeDeck.release() }
        runCatching { standbyDeck?.release() }
        standbyDeck = null
        runCatching { com.example.miplayerv13.audio.IzemAiBeatTracker.release() }
        DjVisualFeed.clear()
        super.onDestroy()
    }
}

/**
 * Envuelve el ExoPlayer expuesto a MediaSession para eliminar artworkData (bytes incrustados)
 * de MediaMetadata/MediaItem y evitar serialización directa de imágenes desde MediaSessionLegacyStub,
 * conservando intacto artworkUri, título, artista y álbum.
 */
@OptIn(UnstableApi::class)
internal class MediaSessionSafePlayer(delegate: Player) : ForwardingPlayer(delegate) {

    private val listenerWrappers = IdentityHashMap<Player.Listener, Player.Listener>()

    private fun stripArtworkBytes(meta: MediaMetadata): MediaMetadata {
        return if (meta.artworkData != null) {
            meta.buildUpon().setArtworkData(null, null).build()
        } else {
            meta
        }
    }

    override fun getMediaMetadata(): MediaMetadata = stripArtworkBytes(super.getMediaMetadata())

    override fun getPlaylistMetadata(): MediaMetadata = stripArtworkBytes(super.getPlaylistMetadata())

    override fun getCurrentMediaItem(): MediaItem? {
        val item = super.getCurrentMediaItem() ?: return null
        val meta = item.mediaMetadata
        return if (meta.artworkData != null) {
            item.buildUpon().setMediaMetadata(stripArtworkBytes(meta)).build()
        } else {
            item
        }
    }

    override fun getMediaItemAt(index: Int): MediaItem {
        val item = super.getMediaItemAt(index)
        val meta = item.mediaMetadata
        return if (meta.artworkData != null) {
            item.buildUpon().setMediaMetadata(stripArtworkBytes(meta)).build()
        } else {
            item
        }
    }

    override fun addListener(listener: Player.Listener) {
        val wrapped = synchronized(listenerWrappers) {
            listenerWrappers.getOrPut(listener) {
                SanitizingPlayerListener(this, listener, ::stripArtworkBytes)
            }
        }
        super.addListener(wrapped)
    }

    override fun removeListener(listener: Player.Listener) {
        val wrapped = synchronized(listenerWrappers) { listenerWrappers.remove(listener) }
        super.removeListener(wrapped ?: listener)
    }
}

/**
 * Delega explícitamente TODOS los callbacks de Player.Listener (en Media3 1.4.1 son
 * métodos default de interfaz Java y Kotlin `by` sin -Xjvm-default los omite en bytecode).
 */
@OptIn(UnstableApi::class)
internal class SanitizingPlayerListener(
    private val playerRef: Player,
    private val delegate: Player.Listener,
    private val stripArtworkBytes: (MediaMetadata) -> MediaMetadata
) : Player.Listener {

    override fun onEvents(player: Player, events: Player.Events) =
        delegate.onEvents(playerRef, events)

    override fun onTimelineChanged(timeline: Timeline, reason: Int) =
        delegate.onTimelineChanged(timeline, reason)

    override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
        val safeItem = mediaItem?.let { item ->
            if (item.mediaMetadata.artworkData != null) {
                item.buildUpon()
                    .setMediaMetadata(stripArtworkBytes(item.mediaMetadata))
                    .build()
            } else {
                item
            }
        }
        delegate.onMediaItemTransition(safeItem, reason)
    }

    override fun onTracksChanged(tracks: Tracks) =
        delegate.onTracksChanged(tracks)

    override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) =
        delegate.onMediaMetadataChanged(stripArtworkBytes(mediaMetadata))

    override fun onPlaylistMetadataChanged(mediaMetadata: MediaMetadata) =
        delegate.onPlaylistMetadataChanged(stripArtworkBytes(mediaMetadata))

    override fun onIsLoadingChanged(isLoading: Boolean) =
        delegate.onIsLoadingChanged(isLoading)

    @Suppress("OVERRIDE_DEPRECATION")
    override fun onLoadingChanged(isLoading: Boolean) =
        delegate.onLoadingChanged(isLoading)

    override fun onAvailableCommandsChanged(availableCommands: Player.Commands) =
        delegate.onAvailableCommandsChanged(availableCommands)

    override fun onTrackSelectionParametersChanged(parameters: TrackSelectionParameters) =
        delegate.onTrackSelectionParametersChanged(parameters)

    @Suppress("OVERRIDE_DEPRECATION")
    override fun onPlayerStateChanged(playWhenReady: Boolean, playbackState: Int) =
        delegate.onPlayerStateChanged(playWhenReady, playbackState)

    override fun onPlaybackStateChanged(playbackState: Int) =
        delegate.onPlaybackStateChanged(playbackState)

    override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) =
        delegate.onPlayWhenReadyChanged(playWhenReady, reason)

    override fun onPlaybackSuppressionReasonChanged(playbackSuppressionReason: Int) =
        delegate.onPlaybackSuppressionReasonChanged(playbackSuppressionReason)

    override fun onIsPlayingChanged(isPlaying: Boolean) =
        delegate.onIsPlayingChanged(isPlaying)

    override fun onRepeatModeChanged(repeatMode: Int) =
        delegate.onRepeatModeChanged(repeatMode)

    override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) =
        delegate.onShuffleModeEnabledChanged(shuffleModeEnabled)

    override fun onPlayerError(error: PlaybackException) =
        delegate.onPlayerError(error)

    override fun onPlayerErrorChanged(error: PlaybackException?) =
        delegate.onPlayerErrorChanged(error)

    @Suppress("OVERRIDE_DEPRECATION")
    override fun onPositionDiscontinuity(reason: Int) =
        delegate.onPositionDiscontinuity(reason)

    override fun onPositionDiscontinuity(
        oldPosition: Player.PositionInfo,
        newPosition: Player.PositionInfo,
        reason: Int
    ) = delegate.onPositionDiscontinuity(oldPosition, newPosition, reason)

    override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) =
        delegate.onPlaybackParametersChanged(playbackParameters)

    override fun onSeekBackIncrementChanged(seekBackIncrementMs: Long) =
        delegate.onSeekBackIncrementChanged(seekBackIncrementMs)

    override fun onSeekForwardIncrementChanged(seekForwardIncrementMs: Long) =
        delegate.onSeekForwardIncrementChanged(seekForwardIncrementMs)

    override fun onMaxSeekToPreviousPositionChanged(maxSeekToPreviousPositionMs: Long) =
        delegate.onMaxSeekToPreviousPositionChanged(maxSeekToPreviousPositionMs)

    override fun onAudioSessionIdChanged(audioSessionId: Int) =
        delegate.onAudioSessionIdChanged(audioSessionId)

    override fun onAudioAttributesChanged(audioAttributes: AudioAttributes) =
        delegate.onAudioAttributesChanged(audioAttributes)

    override fun onVolumeChanged(volume: Float) =
        delegate.onVolumeChanged(volume)

    override fun onSkipSilenceEnabledChanged(skipSilenceEnabled: Boolean) =
        delegate.onSkipSilenceEnabledChanged(skipSilenceEnabled)

    override fun onDeviceInfoChanged(deviceInfo: DeviceInfo) =
        delegate.onDeviceInfoChanged(deviceInfo)

    override fun onDeviceVolumeChanged(volume: Int, muted: Boolean) =
        delegate.onDeviceVolumeChanged(volume, muted)

    override fun onVideoSizeChanged(videoSize: VideoSize) =
        delegate.onVideoSizeChanged(videoSize)

    override fun onSurfaceSizeChanged(width: Int, height: Int) =
        delegate.onSurfaceSizeChanged(width, height)

    override fun onRenderedFirstFrame() =
        delegate.onRenderedFirstFrame()

    @Suppress("OVERRIDE_DEPRECATION")
    override fun onCues(cues: MutableList<Cue>) =
        delegate.onCues(cues)

    override fun onCues(cueGroup: CueGroup) =
        delegate.onCues(cueGroup)

    override fun onMetadata(metadata: Metadata) =
        delegate.onMetadata(metadata)
}
