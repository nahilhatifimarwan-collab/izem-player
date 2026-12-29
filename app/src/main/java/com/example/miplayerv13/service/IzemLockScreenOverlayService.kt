package com.example.miplayerv13.service

import android.app.KeyguardManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Outline
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.ClipDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewOutlineProvider
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import com.example.miplayerv13.R
import com.example.miplayerv13.components.IzemLyricClock
import com.example.miplayerv13.components.IzemLyricClockReading
import com.example.miplayerv13.components.LyricLine
import com.example.miplayerv13.data.IzemLyricsEngine
import com.example.miplayerv13.database.TrackEntity
import com.example.miplayerv13.viewmodel.lyricsOffsetPrefKeyForTrack
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

/**
 * Pure Kotlin guard helper (100% JVM-testable).
 * Overlay only displays when explicitly enabled, permission is granted, device is locked,
 * and playback is active.
 */
fun shouldShowLockScreenOverlay(
    enabled: Boolean,
    hasOverlayPermission: Boolean,
    isKeyguardLocked: Boolean,
    isPlaying: Boolean
): Boolean = enabled && hasOverlayPermission && isKeyguardLocked && isPlaying

/**
 * Pure Kotlin helper (100% JVM-testable) resolving the active + upcoming synced lyric line
 * for the lock screen mini-app. Returns null when no synced timestamps exist.
 */
internal fun resolveLockScreenLyricPair(
    lines: List<LyricLine>,
    positionMs: Long,
    offsetMs: Long = 0L
): Pair<String, String>? {
    val timed = lines.filter { it.startMs >= 0L && it.rawText.isNotBlank() }
    if (timed.isEmpty()) return null
    val eff = (positionMs + offsetMs).coerceAtLeast(0L)
    val idx = timed.indexOfLast { eff >= it.startMs }
    return if (idx < 0) {
        timed.first().rawText.trim() to timed.getOrNull(1)?.rawText?.trim().orEmpty()
    } else {
        timed[idx].rawText.trim() to timed.getOrNull(idx + 1)?.rawText?.trim().orEmpty()
    }
}

/**
 * Optional BitChord-style Lock Screen Mini-App Overlay using `SYSTEM_ALERT_WINDOW`
 * ("Display over other apps"). 100% opt-in, battery-aware, and safe for Win.apk.
 */
class IzemLockScreenOverlayService : Service() {

    private var windowManager: WindowManager? = null
    private var overlayView: FrameLayout? = null
    private var vinylSpinContainer: FrameLayout? = null
    private var centerArtView: ImageView? = null
    private var titleView: TextView? = null
    private var artistView: TextView? = null
    private var lyricContainer: LinearLayout? = null
    private var activeLyricView: TextView? = null
    private var nextLyricView: TextView? = null
    private var progressBar: ProgressBar? = null
    private var elapsedTimeView: TextView? = null
    private var totalTimeView: TextView? = null
    private var playPauseBtn: ImageButton? = null

    private var receiverRegistered = false
    private var isScreenInteractive = true
    private var loadedTrackId: String? = null
    private var loadedLyrics: List<LyricLine> = emptyList()
    private var loadedOffsetMs: Long = 0L
    private var lastArtUri: String? = null
    private var vinylAngleDeg: Float = 0f
    private var vinylOmegaDegPerSec: Float = 0f
    private var lastTickNs: Long = 0L
    private var discontinuityCounter: Long = 0L
    private var lyricClock = IzemLyricClock(0L)

    private val mainHandler = Handler(Looper.getMainLooper())
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var trackAssetJob: Job? = null
    private var snapshotJob: Job? = null

    private val tickRunnable = object : Runnable {
        override fun run() {
            if (overlayView == null || !isScreenInteractive) return
            stepVisualFrame()
            mainHandler.postDelayed(this, 33L) // ~30 FPS lightweight lock screen cadence
        }
    }

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_ON -> {
                    isScreenInteractive = true
                    refreshOverlayVisibility()
                }
                Intent.ACTION_USER_PRESENT -> {
                    isScreenInteractive = true
                    hideOverlay()
                }
                Intent.ACTION_SCREEN_OFF -> {
                    isScreenInteractive = false
                    stopTicker()
                    refreshOverlayVisibility()
                }
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = runCatching { getSystemService(Context.WINDOW_SERVICE) as? WindowManager }.getOrNull()
        runCatching {
            val filter = IntentFilter().apply {
                addAction(Intent.ACTION_SCREEN_ON)
                addAction(Intent.ACTION_SCREEN_OFF)
                addAction(Intent.ACTION_USER_PRESENT)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(screenReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                registerReceiver(screenReceiver, filter)
            }
            receiverRegistered = true
        }
        snapshotJob = serviceScope.launch {
            MediaPlaybackService.playbackSnapshot.collect {
                if (overlayView != null && isScreenInteractive) {
                    updateOverlayMetadataAndControls()
                }
            }
        }
        refreshOverlayVisibility()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_HIDE -> hideOverlay()
            ACTION_STOP -> {
                hideOverlay()
                stopSelf()
            }
            else -> refreshOverlayVisibility()
        }
        return START_STICKY
    }

    private fun refreshOverlayVisibility() {
        val prefs = getSharedPreferences("izem_studio_prefs", Context.MODE_PRIVATE)
        val enabled = prefs.getBoolean("lock_screen_overlay_enabled", false)
        val hasPerm = runCatching { Settings.canDrawOverlays(this) }.getOrDefault(false)
        val km = runCatching { getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager }.getOrNull()
        val locked = km?.isKeyguardLocked == true
        val player = MediaPlaybackService.instance?.player
        val playing = player?.isPlaying == true || player?.playWhenReady == true

        if (shouldShowLockScreenOverlay(enabled, hasPerm, locked, playing)) {
            showOrUpdateOverlay()
            if (isScreenInteractive) startTicker() else stopTicker()
        } else {
            hideOverlay()
        }
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), resources.displayMetrics).toInt()

    private fun startTicker() {
        mainHandler.removeCallbacks(tickRunnable)
        lastTickNs = System.nanoTime()
        mainHandler.post(tickRunnable)
    }

    private fun stopTicker() {
        mainHandler.removeCallbacks(tickRunnable)
        lastTickNs = 0L
    }

    private fun showOrUpdateOverlay() {
        val wm = windowManager ?: return
        val player = MediaPlaybackService.instance?.player ?: return

        if (overlayView == null) {
            val rootCard = FrameLayout(this).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(28).toFloat()
                    setColor(0xF0120E0B.toInt())
                    setStroke(dp(1), 0x55E8A252.toInt())
                }
            }

            val body = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                setPadding(dp(20), dp(18), dp(20), dp(18))
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT
                )
            }

            // 1. Mini tocadiscos (vinyl_disc + portada circular sin texto)
            val discSize = dp(132)
            val labelSize = dp(52)
            val spinContainer = FrameLayout(this).apply {
                layoutParams = LinearLayout.LayoutParams(discSize, discSize).apply {
                    topMargin = dp(4)
                    bottomMargin = dp(12)
                }
            }
            val vinylImg = ImageView(this).apply {
                setImageResource(R.drawable.vinyl_disc)
                scaleType = ImageView.ScaleType.FIT_CENTER
                layoutParams = FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
            }
            val artImg = ImageView(this).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(0xFF281F18.toInt())
                }
                clipToOutline = true
                outlineProvider = object : ViewOutlineProvider() {
                    override fun getOutline(view: View, outline: Outline) {
                        outline.setOval(0, 0, view.width, view.height)
                    }
                }
                layoutParams = FrameLayout.LayoutParams(labelSize, labelSize, Gravity.CENTER)
            }
            val spindle = View(this).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(0xFFD8D4CE.toInt())
                }
                layoutParams = FrameLayout.LayoutParams(dp(6), dp(6), Gravity.CENTER)
            }
            spinContainer.addView(vinylImg)
            spinContainer.addView(artImg)
            spinContainer.addView(spindle)

            // 2. Título + artista
            val tvTitle = TextView(this).apply {
                setTextColor(0xFFFFF6EA.toInt())
                textSize = 16.5f
                typeface = Typeface.DEFAULT_BOLD
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                gravity = Gravity.CENTER_HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            }
            val tvArtist = TextView(this).apply {
                setTextColor(0xFFDCC6AA.toInt())
                textSize = 12.5f
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                gravity = Gravity.CENTER_HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(2) }
            }

            // 3. Bloque compacto de letras sincronizadas (actual destacada + siguiente tenue)
            val lyrBox = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER_HORIZONTAL
                visibility = View.GONE
                setPadding(dp(8), dp(10), dp(8), dp(6))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            }
            val tvActiveLyric = TextView(this).apply {
                setTextColor(0xFFFFF6EA.toInt())
                textSize = 13.5f
                typeface = Typeface.DEFAULT_BOLD
                maxLines = 2
                ellipsize = TextUtils.TruncateAt.END
                gravity = Gravity.CENTER_HORIZONTAL
            }
            val tvNextLyric = TextView(this).apply {
                setTextColor(0x8CE0C9AE.toInt())
                textSize = 11.5f
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                gravity = Gravity.CENTER_HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(3) }
            }
            lyrBox.addView(tvActiveLyric)
            lyrBox.addView(tvNextLyric)

            // 4. Barra de progreso fina + tiempos en cifras tabulares (tnum)
            val bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
                max = 1000
                progress = 0
                val trackBg = GradientDrawable().apply {
                    cornerRadius = dp(4).toFloat()
                    setColor(0x33FFFFFF)
                }
                val trackFill = ClipDrawable(
                    GradientDrawable().apply {
                        cornerRadius = dp(4).toFloat()
                        setColor(0xFFE8A252.toInt())
                    },
                    Gravity.START,
                    ClipDrawable.HORIZONTAL
                )
                progressDrawable = LayerDrawable(arrayOf(trackBg, trackFill)).apply {
                    setId(0, android.R.id.background)
                    setId(1, android.R.id.progress)
                }
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    dp(4)
                ).apply { topMargin = dp(12) }
            }

            val timeRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(4) }
            }
            val tvElapsed = TextView(this).apply {
                text = "0:00"
                setTextColor(0xBBDCC6AA.toInt())
                textSize = 11f
                fontFeatureSettings = "tnum"
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            val tvTotal = TextView(this).apply {
                text = "0:00"
                setTextColor(0xBBDCC6AA.toInt())
                textSize = 11f
                fontFeatureSettings = "tnum"
                gravity = Gravity.END
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            timeRow.addView(tvElapsed)
            timeRow.addView(tvTotal)

            // 5. Controles táctiles (Anterior, Play/Pausa destacado, Siguiente)
            val controlsRow = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { topMargin = dp(10) }
            }

            fun makeControlBtn(iconRes: Int, sizeDp: Int, fillArgb: Int, tintArgb: Int, desc: String, onClick: () -> Unit): ImageButton =
                ImageButton(this).apply {
                    setImageResource(iconRes)
                    setColorFilter(tintArgb)
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(fillArgb)
                    }
                    scaleType = ImageView.ScaleType.CENTER_INSIDE
                    contentDescription = desc
                    layoutParams = LinearLayout.LayoutParams(dp(sizeDp), dp(sizeDp)).apply {
                        marginStart = dp(10)
                        marginEnd = dp(10)
                    }
                    setOnClickListener { onClick() }
                }

            val prevBtn = makeControlBtn(
                android.R.drawable.ic_media_previous, 46, 0x22FFFFFF, Color.WHITE, "Previous"
            ) {
                MediaPlaybackService.instance?.player?.let { p ->
                    if (p.hasPreviousMediaItem()) p.seekToPreviousMediaItem() else p.seekToPrevious()
                }
                discontinuityCounter++
                updateOverlayMetadataAndControls()
            }
            val ppBtn = makeControlBtn(
                if (player.isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                56, 0xFFFFF4E3.toInt(), 0xFF1A120C.toInt(), "Play / Pause"
            ) {
                MediaPlaybackService.instance?.player?.let { p ->
                    if (p.isPlaying) p.pause() else p.play()
                }
                updateOverlayMetadataAndControls()
            }
            val nextBtn = makeControlBtn(
                android.R.drawable.ic_media_next, 46, 0x22FFFFFF, Color.WHITE, "Next"
            ) {
                MediaPlaybackService.instance?.player?.let { p ->
                    if (p.hasNextMediaItem()) p.seekToNextMediaItem() else p.seekToNext()
                }
                discontinuityCounter++
                updateOverlayMetadataAndControls()
            }
            controlsRow.addView(prevBtn)
            controlsRow.addView(ppBtn)
            controlsRow.addView(nextBtn)

            body.addView(spinContainer)
            body.addView(tvTitle)
            body.addView(tvArtist)
            body.addView(lyrBox)
            body.addView(bar)
            body.addView(timeRow)
            body.addView(controlsRow)

            // Botón discreto de cerrar (✕) arriba a la derecha
            val closeBtn = TextView(this).apply {
                text = "✕"
                setTextColor(0xCCD8C2A8.toInt())
                textSize = 15f
                gravity = Gravity.CENTER
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(0x22FFFFFF)
                }
                layoutParams = FrameLayout.LayoutParams(dp(32), dp(32), Gravity.TOP or Gravity.END).apply {
                    topMargin = dp(12)
                    marginEnd = dp(12)
                }
                setOnClickListener { hideOverlay() }
            }

            rootCard.addView(body)
            rootCard.addView(closeBtn)

            val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_SYSTEM_ALERT
            }

            @Suppress("DEPRECATION")
            val params = WindowManager.LayoutParams(
                (resources.displayMetrics.widthPixels * 0.88f).toInt(),
                WindowManager.LayoutParams.WRAP_CONTENT,
                overlayType,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                y = dp(76)
            }

            val added = runCatching { wm.addView(rootCard, params) }.isSuccess
            if (added) {
                overlayView = rootCard
                vinylSpinContainer = spinContainer
                centerArtView = artImg
                titleView = tvTitle
                artistView = tvArtist
                lyricContainer = lyrBox
                activeLyricView = tvActiveLyric
                nextLyricView = tvNextLyric
                progressBar = bar
                elapsedTimeView = tvElapsed
                totalTimeView = tvTotal
                playPauseBtn = ppBtn
                updateOverlayMetadataAndControls()
            }
        } else {
            updateOverlayMetadataAndControls()
        }
    }

    private fun updateOverlayMetadataAndControls() {
        val player = MediaPlaybackService.instance?.player ?: return
        val item = player.currentMediaItem
        val meta = item?.mediaMetadata
        val title = meta?.title?.toString()?.ifBlank { "IZEM" } ?: "IZEM"
        val artist = meta?.artist?.toString()?.ifBlank { "Hi-Fi Audio" } ?: "Hi-Fi Audio"
        val album = meta?.albumTitle?.toString().orEmpty()
        val mediaId = item?.mediaId?.ifBlank { null } ?: "$title|$artist"
        val artUriStr = meta?.artworkUri?.toString()
        val durMs = player.duration.takeIf { it > 0L && it != androidx.media3.common.C.TIME_UNSET } ?: 0L

        titleView?.text = title
        artistView?.text = artist
        playPauseBtn?.setImageResource(
            if (player.isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
        )

        if (mediaId != loadedTrackId) {
            loadedTrackId = mediaId
            discontinuityCounter++
            lyricClock = IzemLyricClock(player.currentPosition.coerceAtLeast(0L))
            loadedLyrics = emptyList()
            lyricContainer?.visibility = View.GONE

            val mainPrefs = getSharedPreferences("izem_prefs", Context.MODE_PRIVATE)
            val key = lyricsOffsetPrefKeyForTrack(mediaId)
            loadedOffsetMs = if (mainPrefs.contains(key)) {
                mainPrefs.getLong(key, 0L)
            } else {
                mainPrefs.getLong("lyrics_offset_ms", 0L)
            }

            trackAssetJob?.cancel()
            trackAssetJob = serviceScope.launch {
                val trackStub = TrackEntity(
                    uri = mediaId,
                    title = title,
                    artist = artist,
                    album = album,
                    year = "",
                    albumArtPath = artUriStr,
                    format = "",
                    durationMs = durMs
                )
                val lyr = withContext(Dispatchers.IO) {
                    runCatching {
                        IzemLyricsEngine.loadBestLyrics(
                            context = this@IzemLockScreenOverlayService,
                            track = trackStub,
                            durationMs = durMs,
                            onlineEnabled = false
                        ).lines
                    }.getOrDefault(emptyList())
                }
                if (loadedTrackId == mediaId) {
                    loadedLyrics = lyr
                }
            }
        }

        if (artUriStr != lastArtUri) {
            lastArtUri = artUriStr
            serviceScope.launch {
                val bmp = withContext(Dispatchers.IO) { loadScaledArtBitmap(artUriStr) }
                if (lastArtUri == artUriStr) {
                    if (bmp != null) {
                        centerArtView?.setImageBitmap(bmp)
                    } else {
                        centerArtView?.setImageResource(android.R.drawable.ic_media_play)
                    }
                }
            }
        }
    }

    private fun loadScaledArtBitmap(uriStr: String?): Bitmap? {
        if (uriStr.isNullOrBlank()) return null
        return runCatching {
            val opts = BitmapFactory.Options().apply { inSampleSize = 2 }
            val raw = when {
                uriStr.startsWith("file://") -> BitmapFactory.decodeFile(Uri.parse(uriStr).path, opts)
                uriStr.startsWith("/") -> BitmapFactory.decodeFile(File(uriStr).absolutePath, opts)
                else -> contentResolver.openInputStream(Uri.parse(uriStr))?.use {
                    BitmapFactory.decodeStream(it, null, opts)
                }
            } ?: return null
            val target = 180
            if (raw.width > target || raw.height > target) {
                Bitmap.createScaledBitmap(raw, target, target, true).also {
                    if (it !== raw) raw.recycle()
                }
            } else raw
        }.getOrNull()
    }

    private fun stepVisualFrame() {
        val player = MediaPlaybackService.instance?.player ?: return
        val nowNs = System.nanoTime()
        val dtSec = if (lastTickNs > 0L) ((nowNs - lastTickNs) / 1_000_000_000f).coerceIn(0f, 0.1f) else 0.033f
        lastTickNs = nowNs

        val playing = player.isPlaying
        val targetOmega = if (playing) 200f else 0f // 33 1/3 RPM = 200 deg/s
        val lerpK = if (playing) 5f else 3f
        vinylOmegaDegPerSec += (targetOmega - vinylOmegaDegPerSec) * (dtSec * lerpK).coerceIn(0f, 1f)
        if (vinylOmegaDegPerSec > 0.2f) {
            vinylAngleDeg = (vinylAngleDeg + vinylOmegaDegPerSec * dtSec) % 360f
            vinylSpinContainer?.rotation = vinylAngleDeg
        }

        val rawPos = player.currentPosition.coerceAtLeast(0L)
        val dur = player.duration.takeIf { it > 0L && it != androidx.media3.common.C.TIME_UNSET } ?: 0L
        val nowMs = nowNs / 1_000_000.0
        val syncedPos = lyricClock.frame(
            nowMs = nowMs,
            reading = IzemLyricClockReading(
                positionMs = rawPos,
                sampledAtMs = nowMs,
                discontinuity = discontinuityCounter,
                isPlaying = playing
            )
        )

        if (dur > 0L) {
            progressBar?.progress = ((syncedPos.toDouble() / dur.toDouble()) * 1000.0).toInt().coerceIn(0, 1000)
            elapsedTimeView?.text = formatClockMs(syncedPos)
            totalTimeView?.text = formatClockMs(dur)
        } else {
            progressBar?.progress = 0
            elapsedTimeView?.text = formatClockMs(syncedPos)
            totalTimeView?.text = "0:00"
        }

        val pair = resolveLockScreenLyricPair(loadedLyrics, syncedPos, loadedOffsetMs)
        if (pair != null) {
            lyricContainer?.visibility = View.VISIBLE
            activeLyricView?.text = pair.first
            nextLyricView?.text = pair.second
            nextLyricView?.visibility = if (pair.second.isNotBlank()) View.VISIBLE else View.GONE
        } else {
            lyricContainer?.visibility = View.GONE
        }
    }

    private fun formatClockMs(ms: Long): String {
        val sec = (ms / 1000L).coerceAtLeast(0L)
        return String.format(Locale.US, "%d:%02d", sec / 60L, sec % 60L)
    }

    private fun hideOverlay() {
        stopTicker()
        val view = overlayView ?: return
        runCatching { windowManager?.removeView(view) }
        overlayView = null
        vinylSpinContainer = null
        centerArtView = null
        titleView = null
        artistView = null
        lyricContainer = null
        activeLyricView = null
        nextLyricView = null
        progressBar = null
        elapsedTimeView = null
        totalTimeView = null
        playPauseBtn = null
    }

    override fun onDestroy() {
        hideOverlay()
        trackAssetJob?.cancel()
        snapshotJob?.cancel()
        serviceScope.cancel()
        if (receiverRegistered) {
            runCatching { unregisterReceiver(screenReceiver) }
            receiverRegistered = false
        }
        super.onDestroy()
    }

    companion object {
        const val ACTION_REFRESH = "com.example.miplayerv13.overlay.REFRESH"
        const val ACTION_HIDE = "com.example.miplayerv13.overlay.HIDE"
        const val ACTION_STOP = "com.example.miplayerv13.overlay.STOP"

        fun sync(context: Context, enabled: Boolean) {
            // Lock screen presentation is now driven by IzemLockScreenActivity launched safely
            // from the foreground MediaPlaybackService on ACTION_SCREEN_ON (works on Android 10-15
            // without background startService() crashes or Keyguard-hidden overlays).
            if (!enabled) {
                runCatching {
                    context.stopService(Intent(context, IzemLockScreenOverlayService::class.java))
                }
            }
        }
    }
}
