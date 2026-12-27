package com.example.miplayerv13.service

import android.app.KeyguardManager
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.WindowManager
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView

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
 * Optional BitChord-style Lock Screen Overlay Player using `SYSTEM_ALERT_WINDOW`
 * ("Display over other apps"). 100% opt-in and guarded against Win.apk / non-overlay runtimes.
 */
class IzemLockScreenOverlayService : Service() {

    private var windowManager: WindowManager? = null
    private var overlayView: LinearLayout? = null
    private var titleView: TextView? = null
    private var artistView: TextView? = null
    private var playPauseBtn: ImageButton? = null
    private var receiverRegistered = false

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_ON -> refreshOverlayVisibility()
                Intent.ACTION_USER_PRESENT -> hideOverlay()
                Intent.ACTION_SCREEN_OFF -> refreshOverlayVisibility()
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
        } else {
            hideOverlay()
        }
    }

    private fun dp(value: Int): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), resources.displayMetrics).toInt()

    private fun showOrUpdateOverlay() {
        val wm = windowManager ?: return
        val player = MediaPlaybackService.instance?.player ?: return
        val meta = player.currentMediaItem?.mediaMetadata
        val title = meta?.title?.toString()?.ifBlank { "IZEM" } ?: "IZEM"
        val artist = meta?.artist?.toString()?.ifBlank { "Hi-Fi Audio" } ?: "Hi-Fi Audio"

        if (overlayView == null) {
            val container = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(16), dp(12), dp(12), dp(12))
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(24).toFloat()
                    setColor(0xEE18130F.toInt())
                    setStroke(dp(1), 0x55E8A252.toInt())
                }
            }

            val textCol = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                    marginEnd = dp(8)
                }
            }
            val tvTitle = TextView(this).apply {
                text = title
                setTextColor(Color.WHITE)
                textSize = 15f
                typeface = Typeface.DEFAULT_BOLD
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            val tvArtist = TextView(this).apply {
                text = artist
                setTextColor(0xFFE0C9AE.toInt())
                textSize = 12f
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            textCol.addView(tvTitle)
            textCol.addView(tvArtist)

            fun makeIconBtn(iconRes: Int, desc: String, onClick: () -> Unit): ImageButton =
                ImageButton(this).apply {
                    setImageResource(iconRes)
                    setColorFilter(Color.WHITE)
                    background = GradientDrawable().apply {
                        shape = GradientDrawable.OVAL
                        setColor(0x28FFFFFF)
                    }
                    scaleType = ImageView.ScaleType.CENTER_INSIDE
                    contentDescription = desc
                    layoutParams = LinearLayout.LayoutParams(dp(40), dp(40)).apply {
                        marginStart = dp(6)
                    }
                    setOnClickListener { onClick() }
                }

            val prevBtn = makeIconBtn(android.R.drawable.ic_media_previous, "Previous") {
                MediaPlaybackService.instance?.player?.let { p ->
                    if (p.hasPreviousMediaItem()) p.seekToPreviousMediaItem() else p.seekToPrevious()
                }
                updateOverlayContent()
            }
            val ppBtn = makeIconBtn(
                if (player.isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play,
                "Play / Pause"
            ) {
                MediaPlaybackService.instance?.player?.let { p ->
                    if (p.isPlaying) p.pause() else p.play()
                }
                updateOverlayContent()
            }
            val nextBtn = makeIconBtn(android.R.drawable.ic_media_next, "Next") {
                MediaPlaybackService.instance?.player?.let { p ->
                    if (p.hasNextMediaItem()) p.seekToNextMediaItem() else p.seekToNext()
                }
                updateOverlayContent()
            }
            val closeBtn = makeIconBtn(android.R.drawable.ic_menu_close_clear_cancel, "Close") {
                hideOverlay()
            }

            container.addView(textCol)
            container.addView(prevBtn)
            container.addView(ppBtn)
            container.addView(nextBtn)
            container.addView(closeBtn)

            val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            } else {
                @Suppress("DEPRECATION")
                WindowManager.LayoutParams.TYPE_SYSTEM_ALERT
            }

            @Suppress("DEPRECATION")
            val params = WindowManager.LayoutParams(
                (resources.displayMetrics.widthPixels * 0.92f).toInt(),
                WindowManager.LayoutParams.WRAP_CONTENT,
                overlayType,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
                y = dp(96)
            }

            val added = runCatching { wm.addView(container, params) }.isSuccess
            if (added) {
                overlayView = container
                titleView = tvTitle
                artistView = tvArtist
                playPauseBtn = ppBtn
            }
        } else {
            updateOverlayContent()
        }
    }

    private fun updateOverlayContent() {
        val player = MediaPlaybackService.instance?.player ?: return
        val meta = player.currentMediaItem?.mediaMetadata
        titleView?.text = meta?.title?.toString()?.ifBlank { "IZEM" } ?: "IZEM"
        artistView?.text = meta?.artist?.toString()?.ifBlank { "Hi-Fi Audio" } ?: "Hi-Fi Audio"
        playPauseBtn?.setImageResource(
            if (player.isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
        )
    }

    private fun hideOverlay() {
        val view = overlayView ?: return
        runCatching { windowManager?.removeView(view) }
        overlayView = null
        titleView = null
        artistView = null
        playPauseBtn = null
    }

    override fun onDestroy() {
        hideOverlay()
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
            runCatching {
                val intent = Intent(context, IzemLockScreenOverlayService::class.java).apply {
                    action = if (enabled) ACTION_REFRESH else ACTION_STOP
                }
                if (enabled) {
                    context.startService(intent)
                } else {
                    context.stopService(intent)
                }
            }
        }
    }
}
