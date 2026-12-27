package com.example.miplayerv13.widgets

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RadialGradient
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.net.Uri
import android.widget.RemoteViews
import androidx.core.content.ContextCompat
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.example.miplayerv13.MainActivity
import com.example.miplayerv13.R
import com.example.miplayerv13.components.ANALOG_PLATTER_TILT_DEG
import com.example.miplayerv13.components.ANALOG_VINYL_LABEL_RATIO
import com.example.miplayerv13.components.applySmokedAcrylicMaskToLid
import com.example.miplayerv13.components.computeAnalogPlatterProjection
import com.example.miplayerv13.components.computeEaselDestinationQuad
import com.example.miplayerv13.components.computeRoomCropRect
import com.example.miplayerv13.components.computeTurntableForegroundRect
import com.example.miplayerv13.components.extractTonearmOverlayFromTurntable
import com.example.miplayerv13.components.formatCoverMetaLine
import com.example.miplayerv13.database.AppDatabase
import com.example.miplayerv13.service.MediaPlaybackService
import com.example.miplayerv13.viewmodel.sanitizePlaylistEntryTitle
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

object IzemWidgetHelper {

    const val ACTION_PLAY_PAUSE = "com.example.miplayerv13.ACTION_PLAY_PAUSE"
    const val ACTION_NEXT = "com.example.miplayerv13.ACTION_NEXT"
    const val ACTION_PREV = "com.example.miplayerv13.ACTION_PREV"
    const val ACTION_TOGGLE_FAVORITE = "com.example.miplayerv13.ACTION_TOGGLE_FAVORITE"

    private const val PREFS_NAME = "izem_widget_cache"
    private const val KEY_TITLE = "last_title"
    private const val KEY_ARTIST = "last_artist"
    private const val KEY_ALBUM = "last_album"
    private const val KEY_YEAR = "last_year"
    private const val KEY_FORMAT = "last_format"
    private const val KEY_ART_URI = "last_art_uri"
    private const val KEY_IS_PLAYING = "last_is_playing"
    private const val KEY_IS_FAVORITE = "last_is_favorite"

    private const val AUDIO_DSP_PREFS = "izem_audio_dsp_prefs"
    private const val FAVORITES_PLAYLIST_KEY = "Favoritos Izem"

    internal const val WIDGET_3D_MAX_WIDTH_PX = 360
    internal const val WIDGET_3D_MAX_HEIGHT_PX = 220

    internal fun estimateRgb565Bytes(widthPx: Int, heightPx: Int): Int =
        widthPx.coerceAtLeast(0) * heightPx.coerceAtLeast(0) * 2

    private val widgetScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    @Volatile
    private var widgetUpdateJob: Job? = null

    fun saveTrackState(
        context: Context,
        title: String,
        artist: String,
        artUri: String?,
        isPlaying: Boolean,
        album: String = "",
        year: String = "",
        format: String = "",
        isFavorite: Boolean? = null
    ) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().apply {
            putString(KEY_TITLE, title)
            putString(KEY_ARTIST, artist)
            putString(KEY_ALBUM, album)
            putString(KEY_YEAR, year)
            putString(KEY_FORMAT, format)
            putString(KEY_ART_URI, artUri)
            putBoolean(KEY_IS_PLAYING, isPlaying)
            if (isFavorite != null) {
                putBoolean(KEY_IS_FAVORITE, isFavorite)
            }
            apply()
        }
    }

    private fun isTitleMarkedFavorite(context: Context, title: String): Boolean {
        val cleanTitle = sanitizePlaylistEntryTitle(title)
        if (cleanTitle.isBlank()) return false
        val audioPrefs = context.getSharedPreferences(AUDIO_DSP_PREFS, Context.MODE_PRIVATE)
        val rawFavs = audioPrefs.getString("pl_songs_$FAVORITES_PLAYLIST_KEY", null)
        if (rawFavs != null) {
            val entries = rawFavs.split("|").filter { it.isNotBlank() }
            if (entries.contains(cleanTitle)) return true
        }
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(KEY_IS_FAVORITE, false) && rawFavs == null
    }

    private fun toggleFavoriteFromWidget(context: Context, onComplete: () -> Unit) {
        widgetScope.launch {
            var nowFav: Boolean? = null
            try {
                val widgetPrefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                val player = MediaPlaybackService.instance?.player
                val currentTitle = player?.currentMediaItem?.mediaMetadata?.title?.toString()
                    ?.takeIf { it.isNotBlank() }
                    ?: widgetPrefs.getString(KEY_TITLE, "")
                    ?: ""
                val cleanTitle = sanitizePlaylistEntryTitle(currentTitle)
                if (cleanTitle.isNotBlank()) {
                    val audioPrefs = context.getSharedPreferences(AUDIO_DSP_PREFS, Context.MODE_PRIVATE)
                    val savedPlaylists = (audioPrefs.getString("saved_playlists", "") ?: "")
                        .split("|")
                        .filter { it.isNotBlank() }
                        .toMutableList()
                    if (!savedPlaylists.contains(FAVORITES_PLAYLIST_KEY)) {
                        savedPlaylists.add(0, FAVORITES_PLAYLIST_KEY)
                    }
                    val currentEntries = (audioPrefs.getString("pl_songs_$FAVORITES_PLAYLIST_KEY", "") ?: "")
                        .split("|")
                        .filter { it.isNotBlank() }
                        .toMutableList()
                    val toggled = if (currentEntries.contains(cleanTitle)) {
                        currentEntries.remove(cleanTitle)
                        false
                    } else {
                        currentEntries.add(cleanTitle)
                        true
                    }
                    nowFav = toggled
                    audioPrefs.edit()
                        .putString("saved_playlists", savedPlaylists.joinToString("|"))
                        .putString("pl_songs_$FAVORITES_PLAYLIST_KEY", currentEntries.joinToString("|"))
                        .commit()
                    widgetPrefs.edit().putBoolean(KEY_IS_FAVORITE, toggled).commit()

                    runCatching {
                        val dao = AppDatabase.getDatabase(context.applicationContext).trackDao()
                        dao.getAllTracks()
                            .filter { sanitizePlaylistEntryTitle(it.title) == cleanTitle || it.title == currentTitle }
                            .forEach { track ->
                                if (track.isFavorite != toggled) {
                                    dao.updateTrack(track.copy(isFavorite = toggled))
                                }
                            }
                    }
                }
            } finally {
                updateAllWidgets(
                    context = context,
                    overrideIsFavorite = nowFav,
                    onComplete = onComplete
                )
            }
        }
    }

    fun handleWidgetAction(context: Context, action: String, onComplete: () -> Unit = {}) {
        if (action == ACTION_TOGGLE_FAVORITE) {
            toggleFavoriteFromWidget(context, onComplete)
            return
        }

        val service = MediaPlaybackService.instance
        val player = service?.player

        if (player != null) {
            try {
                if (player.mediaItemCount == 0 && action == ACTION_PLAY_PAUSE) {
                    launchMainApp(context)
                } else {
                    dispatchPlayerAction(player, action)
                    updateAllWidgets(context)
                }
            } finally {
                onComplete()
            }
        } else {
            try {
                val sessionToken = SessionToken(context, ComponentName(context, MediaPlaybackService::class.java))
                val controllerFuture = MediaController.Builder(context, sessionToken).buildAsync()
                controllerFuture.addListener({
                    try {
                        val controller = controllerFuture.get()
                        if (controller.mediaItemCount == 0 && action == ACTION_PLAY_PAUSE) {
                            launchMainApp(context)
                        } else {
                            dispatchPlayerAction(controller, action)
                            updateAllWidgets(context)
                        }
                    } catch (_: Exception) {
                        if (action == ACTION_PLAY_PAUSE) launchMainApp(context)
                    } finally {
                        runCatching { MediaController.releaseFuture(controllerFuture) }
                        onComplete()
                    }
                }, ContextCompat.getMainExecutor(context))
            } catch (_: Exception) {
                if (action == ACTION_PLAY_PAUSE) launchMainApp(context)
                onComplete()
            }
        }
    }

    private fun launchMainApp(context: Context) {
        runCatching {
            val launch = Intent(context, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
            context.startActivity(launch)
        }
    }

    private fun dispatchPlayerAction(player: androidx.media3.common.Player, action: String) {
        when (action) {
            ACTION_PLAY_PAUSE -> {
                if (player.isPlaying) {
                    player.pause()
                } else {
                    if (player.playbackState == androidx.media3.common.Player.STATE_IDLE) {
                        player.prepare()
                    }
                    player.play()
                }
            }
            ACTION_NEXT -> {
                if (player.hasNextMediaItem()) player.seekToNextMediaItem() else player.seekToNext()
            }
            ACTION_PREV -> {
                if (player.hasPreviousMediaItem()) player.seekToPreviousMediaItem() else player.seekToPrevious()
            }
        }
    }

    fun updateAllWidgets(
        context: Context,
        overrideTitle: String? = null,
        overrideArtist: String? = null,
        overrideArtUri: String? = null,
        overrideIsPlaying: Boolean? = null,
        overrideAlbum: String? = null,
        overrideYear: String? = null,
        overrideFormat: String? = null,
        overrideIsFavorite: Boolean? = null,
        onComplete: () -> Unit = {}
    ) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val player = MediaPlaybackService.instance?.player

        val metadata = player?.currentMediaItem?.mediaMetadata
        val title = overrideTitle
            ?: metadata?.title?.toString()
            ?: prefs.getString(KEY_TITLE, "Izem Audio")
            ?: "Izem Audio"

        val artist = overrideArtist
            ?: metadata?.artist?.toString()
            ?: prefs.getString(KEY_ARTIST, "Toca para abrir Izem")
            ?: "Toca para abrir Izem"

        val album = overrideAlbum
            ?: metadata?.albumTitle?.toString()
            ?: prefs.getString(KEY_ALBUM, "")
            ?: ""

        val year = overrideYear
            ?: metadata?.recordingYear?.takeIf { it > 0 }?.toString()
            ?: prefs.getString(KEY_YEAR, "")
            ?: ""

        val format = overrideFormat
            ?: prefs.getString(KEY_FORMAT, "")
            ?: ""

        val artUri = overrideArtUri
            ?: metadata?.artworkUri?.toString()
            ?: prefs.getString(KEY_ART_URI, null)

        val isPlaying = overrideIsPlaying ?: (player?.isPlaying == true)
        val isFavorite = overrideIsFavorite ?: isTitleMarkedFavorite(context, title)

        saveTrackState(context, title, artist, artUri, isPlaying, album, year, format, isFavorite)

        val appWidgetManager = runCatching { AppWidgetManager.getInstance(context) }.getOrNull() ?: run {
            onComplete()
            return
        }
        val compactIds = runCatching {
            appWidgetManager.getAppWidgetIds(
                ComponentName(context, IzemCompactWidgetProvider::class.java)
            )
        }.getOrDefault(IntArray(0))
        val mediumIds = runCatching {
            appWidgetManager.getAppWidgetIds(
                ComponentName(context, IzemMediumWidgetProvider::class.java)
            )
        }.getOrDefault(IntArray(0))
        val clockIds = runCatching {
            appWidgetManager.getAppWidgetIds(
                ComponentName(context, IzemTurntableClockWidgetProvider::class.java)
            )
        }.getOrDefault(IntArray(0))
        val turntable3dIds = runCatching {
            appWidgetManager.getAppWidgetIds(
                ComponentName(context, IzemTurntable3dWidgetProvider::class.java)
            )
        }.getOrDefault(IntArray(0))
        val appleGlassIds = runCatching {
            appWidgetManager.getAppWidgetIds(
                ComponentName(context, IzemAppleGlassWidgetProvider::class.java)
            )
        }.getOrDefault(IntArray(0))
        if (compactIds.isEmpty() && mediumIds.isEmpty() && clockIds.isEmpty() && turntable3dIds.isEmpty() && appleGlassIds.isEmpty()) {
            onComplete()
            return
        }

        val needs3d = turntable3dIds.isNotEmpty()
        val needsClock = clockIds.isNotEmpty()
        val needsMedium = mediumIds.isNotEmpty()
        val needsCompact = compactIds.isNotEmpty()
        val needsAppleGlass = appleGlassIds.isNotEmpty()

        widgetUpdateJob?.cancel()
        widgetUpdateJob = widgetScope.launch {
            try {
                val rawBitmap = decodeRawArtBitmap(context, artUri, 240)
                val roundedArtBitmap = if (needsCompact || needsMedium || needsAppleGlass) {
                    rawBitmap?.let { getCroppedRoundedBitmap(it, it.width * 0.14f) }
                } else null
                val vinylBitmap = if (needsMedium) {
                    renderGroovedVinylDiscBitmap(rawBitmap, 180)
                } else null
                val accentColor = extractBoundedAccentColor(rawBitmap)
                val turntableSceneBitmap = if (needsClock) {
                    renderTurntableSceneBitmap(
                        artBitmap = rawBitmap,
                        isPlaying = isPlaying,
                        accentColor = accentColor,
                        widthPx = 380,
                        heightPx = 196
                    )
                } else null
                val turntable3dSceneBitmap = if (needs3d) {
                    render3dTurntableWidgetBitmap(
                        context = context,
                        artBitmap = rawBitmap,
                        isPlaying = isPlaying,
                        widthPx = WIDGET_3D_MAX_WIDTH_PX,
                        heightPx = WIDGET_3D_MAX_HEIGHT_PX
                    )
                } else null
                val nuvioBgBitmap = if (needs3d) {
                    renderNuvioWidgetBackgroundBitmap(
                        accentColor = accentColor,
                        widthPx = 160,
                        heightPx = 110
                    )
                } else null
                val appleGlassBgBitmap = if (needsAppleGlass) {
                    renderAppleGlassWidgetBitmap(
                        artBitmap = rawBitmap,
                        accentColor = accentColor,
                        widthPx = 320,
                        heightPx = 152
                    )
                } else null
                val metaLine = formatCoverMetaLine(artist, album, year, format)
                val cleanYear = year.trim().takeIf { it.isNotBlank() && it != "----" && it != "0" }
                val cleanFmt = format.trim().uppercase()
                val widget3dMetaLine = listOfNotNull(cleanYear, cleanFmt.takeIf { it.isNotBlank() })
                    .joinToString(" · ")
                    .ifBlank { metaLine }

                withContext(Dispatchers.Main) {
                    // 1. Compact Widget
                    for (id in compactIds) {
                        runCatching {
                            val views = RemoteViews(context.packageName, R.layout.widget_compact_layout)
                            setupCompactViews(context, views, title, artist, roundedArtBitmap, isPlaying)
                            appWidgetManager.updateAppWidget(id, views)
                        }
                    }

                    // 2. Medium Widget (Sleeve + Real Grooved Vinyl Disc)
                    if (vinylBitmap != null) {
                        for (id in mediumIds) {
                            runCatching {
                                val views = RemoteViews(context.packageName, R.layout.widget_medium_layout)
                                setupMediumViews(context, views, title, artist, roundedArtBitmap, vinylBitmap, isPlaying)
                                appWidgetManager.updateAppWidget(id, views)
                            }
                        }
                    }

                    // 3. Large Turntable Clock Widget (Light Oak Plinth + LP Jacket + Grooved Vinyl + Tonearm + Live System Clock)
                    if (turntableSceneBitmap != null) {
                        for (id in clockIds) {
                            runCatching {
                                val views = RemoteViews(context.packageName, R.layout.widget_turntable_clock_layout)
                                setupTurntableClockViews(context, views, title, artist, turntableSceneBitmap, accentColor, isPlaying)
                                appWidgetManager.updateAppWidget(id, views)
                            }
                        }
                    }

                    // 4. 2.5D Analog Room Turntable Widget (Warm Night Room + Easel + Turntable + Favorite Sync)
                    if (turntable3dSceneBitmap != null && nuvioBgBitmap != null) {
                        for (id in turntable3dIds) {
                            runCatching {
                                val views = RemoteViews(context.packageName, R.layout.widget_turntable_3d_layout)
                                setupTurntable3dViews(
                                    context = context,
                                    views = views,
                                    metaLine = widget3dMetaLine,
                                    title = title,
                                    artist = artist,
                                    sceneBitmap = turntable3dSceneBitmap,
                                    bgBitmap = nuvioBgBitmap,
                                    isPlaying = isPlaying,
                                    isFavorite = isFavorite
                                )
                                appWidgetManager.updateAppWidget(id, views)
                            }
                        }
                    }

                    // 5. Apple Melt Liquid Glass Widget (4x2 resizable)
                    if (appleGlassBgBitmap != null) {
                        for (id in appleGlassIds) {
                            runCatching {
                                val views = RemoteViews(context.packageName, R.layout.widget_apple_glass_layout)
                                setupAppleGlassViews(
                                    context = context,
                                    views = views,
                                    badge = widget3dMetaLine.ifBlank { "IZEM · HI-FI" },
                                    title = title,
                                    artist = artist,
                                    artBitmap = roundedArtBitmap,
                                    bgBitmap = appleGlassBgBitmap,
                                    isPlaying = isPlaying,
                                    isFavorite = isFavorite
                                )
                                appWidgetManager.updateAppWidget(id, views)
                            }
                        }
                    }
                }
            } finally {
                runCatching { onComplete() }
            }
        }
    }

    private fun setupAppleGlassViews(
        context: Context,
        views: RemoteViews,
        badge: String,
        title: String,
        artist: String,
        artBitmap: Bitmap?,
        bgBitmap: Bitmap,
        isPlaying: Boolean,
        isFavorite: Boolean
    ) {
        views.setTextViewText(R.id.widget_glass_badge, badge)
        views.setTextViewText(R.id.widget_glass_title, title)
        views.setTextViewText(R.id.widget_glass_artist, artist)
        views.setImageViewBitmap(R.id.widget_glass_bg, bgBitmap)
        if (artBitmap != null) {
            views.setImageViewBitmap(R.id.widget_glass_art, artBitmap)
        } else {
            views.setImageViewResource(R.id.widget_glass_art, R.drawable.ic_launcher_foreground)
        }
        views.setImageViewResource(
            R.id.widget_glass_play_btn,
            if (isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
        )
        views.setImageViewResource(
            R.id.widget_glass_fav_btn,
            if (isFavorite) android.R.drawable.btn_star_big_on else android.R.drawable.btn_star_big_off
        )

        val openAppIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            context, 501, openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        views.setOnClickPendingIntent(R.id.widget_glass_root, openPending)
        views.setOnClickPendingIntent(R.id.widget_glass_art, openPending)

        fun actionPending(reqCode: Int, action: String): PendingIntent {
            val intent = Intent(context, IzemWidgetActionReceiver::class.java).apply { this.action = action }
            return PendingIntent.getBroadcast(
                context, reqCode, intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }
        views.setOnClickPendingIntent(R.id.widget_glass_prev_btn, actionPending(502, ACTION_PREV))
        views.setOnClickPendingIntent(R.id.widget_glass_play_btn, actionPending(503, ACTION_PLAY_PAUSE))
        views.setOnClickPendingIntent(R.id.widget_glass_next_btn, actionPending(504, ACTION_NEXT))
        views.setOnClickPendingIntent(R.id.widget_glass_fav_btn, actionPending(505, ACTION_TOGGLE_FAVORITE))
    }

    private fun renderAppleGlassWidgetBitmap(
        artBitmap: Bitmap?,
        accentColor: Int,
        widthPx: Int,
        heightPx: Int
    ): Bitmap {
        val out = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.RGB_565)
        val c = Canvas(out)
        val r = Color.red(accentColor)
        val g = Color.green(accentColor)
        val b = Color.blue(accentColor)

        if (artBitmap != null && !artBitmap.isRecycled) {
            val soft = Bitmap.createScaledBitmap(artBitmap, 32, 16, true)
            c.drawBitmap(soft, null, RectF(0f, 0f, widthPx.toFloat(), heightPx.toFloat()), Paint(Paint.FILTER_BITMAP_FLAG))
            soft.recycle()
        }
        val grad = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, widthPx.toFloat(), heightPx.toFloat(),
                intArrayOf(
                    Color.argb(150, (r * 0.48f).toInt(), (g * 0.48f).toInt(), (b * 0.48f).toInt()),
                    Color.argb(210, 18, 13, 10)
                ),
                null,
                Shader.TileMode.CLAMP
            )
        }
        c.drawRect(0f, 0f, widthPx.toFloat(), heightPx.toFloat(), grad)

        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2f
            color = Color.argb(72, 255, 226, 192)
        }
        c.drawRoundRect(RectF(2f, 2f, widthPx - 2f, heightPx - 2f), 26f, 26f, borderPaint)
        return out
    }

    private fun setupCompactViews(
        context: Context,
        views: RemoteViews,
        title: String,
        artist: String,
        artBitmap: Bitmap?,
        isPlaying: Boolean
    ) {
        views.setTextViewText(R.id.widget_compact_title, title)
        views.setTextViewText(R.id.widget_compact_artist, artist)

        if (artBitmap != null) {
            views.setImageViewBitmap(R.id.widget_compact_art, artBitmap)
        } else {
            views.setImageViewResource(R.id.widget_compact_art, R.drawable.ic_launcher_foreground)
        }

        val playIconRes = if (isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
        views.setImageViewResource(R.id.widget_compact_play_btn, playIconRes)

        val pOpen = PendingIntent.getActivity(
            context, 100, Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        views.setOnClickPendingIntent(R.id.widget_compact_root, pOpen)

        val pPlay = PendingIntent.getBroadcast(
            context, 101,
            Intent(context, IzemWidgetActionReceiver::class.java).apply { action = ACTION_PLAY_PAUSE },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        views.setOnClickPendingIntent(R.id.widget_compact_play_btn, pPlay)
    }

    private fun setupMediumViews(
        context: Context,
        views: RemoteViews,
        title: String,
        artist: String,
        artBitmap: Bitmap?,
        vinylBitmap: Bitmap,
        isPlaying: Boolean
    ) {
        views.setTextViewText(R.id.widget_medium_title, title)
        views.setTextViewText(R.id.widget_medium_artist, artist)

        if (artBitmap != null) {
            views.setImageViewBitmap(R.id.widget_medium_art, artBitmap)
        } else {
            views.setImageViewResource(R.id.widget_medium_art, R.drawable.ic_launcher_foreground)
        }
        views.setImageViewBitmap(R.id.widget_medium_vinyl, vinylBitmap)

        val playIconRes = if (isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
        views.setImageViewResource(R.id.widget_medium_play_btn, playIconRes)

        val pOpen = PendingIntent.getActivity(
            context, 200, Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        views.setOnClickPendingIntent(R.id.widget_medium_root, pOpen)

        val pPrev = PendingIntent.getBroadcast(
            context, 201,
            Intent(context, IzemWidgetActionReceiver::class.java).apply { action = ACTION_PREV },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        views.setOnClickPendingIntent(R.id.widget_medium_prev_btn, pPrev)

        val pPlay = PendingIntent.getBroadcast(
            context, 202,
            Intent(context, IzemWidgetActionReceiver::class.java).apply { action = ACTION_PLAY_PAUSE },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        views.setOnClickPendingIntent(R.id.widget_medium_play_btn, pPlay)

        val pNext = PendingIntent.getBroadcast(
            context, 203,
            Intent(context, IzemWidgetActionReceiver::class.java).apply { action = ACTION_NEXT },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        views.setOnClickPendingIntent(R.id.widget_medium_next_btn, pNext)
    }

    private fun setupTurntableClockViews(
        context: Context,
        views: RemoteViews,
        title: String,
        artist: String,
        turntableSceneBitmap: Bitmap,
        accentColor: Int,
        isPlaying: Boolean
    ) {
        views.setTextViewText(R.id.widget_turntable_title, title)
        views.setTextViewText(R.id.widget_turntable_artist, artist)
        views.setTextViewText(
            R.id.widget_turntable_status,
            if (isPlaying) "REPRODUCIENDO · 33 ⅓ RPM" else "EN PAUSA · IZEM"
        )
        views.setTextColor(R.id.widget_turntable_status, accentColor)
        views.setImageViewBitmap(R.id.widget_turntable_art, turntableSceneBitmap)

        val playIconRes = if (isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
        views.setImageViewResource(R.id.widget_turntable_play, playIconRes)

        val pOpen = PendingIntent.getActivity(
            context, 300, Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        views.setOnClickPendingIntent(R.id.widget_turntable_root, pOpen)

        val pPrev = PendingIntent.getBroadcast(
            context, 301,
            Intent(context, IzemWidgetActionReceiver::class.java).apply { action = ACTION_PREV },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        views.setOnClickPendingIntent(R.id.widget_turntable_prev, pPrev)

        val pPlay = PendingIntent.getBroadcast(
            context, 302,
            Intent(context, IzemWidgetActionReceiver::class.java).apply { action = ACTION_PLAY_PAUSE },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        views.setOnClickPendingIntent(R.id.widget_turntable_play, pPlay)

        val pNext = PendingIntent.getBroadcast(
            context, 303,
            Intent(context, IzemWidgetActionReceiver::class.java).apply { action = ACTION_NEXT },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        views.setOnClickPendingIntent(R.id.widget_turntable_next, pNext)
    }

    private fun setupTurntable3dViews(
        context: Context,
        views: RemoteViews,
        metaLine: String,
        title: String,
        artist: String,
        sceneBitmap: Bitmap,
        bgBitmap: Bitmap,
        isPlaying: Boolean,
        isFavorite: Boolean
    ) {
        views.setTextViewText(
            R.id.widget_3d_status,
            if (isPlaying) "IZEM · Reproduciendo" else "IZEM · Pausado"
        )
        views.setTextViewText(R.id.widget_3d_meta, metaLine)
        views.setTextViewText(R.id.widget_3d_title, title)
        views.setTextViewText(R.id.widget_3d_artist, artist)
        views.setImageViewBitmap(R.id.widget_3d_bg, bgBitmap)
        views.setImageViewBitmap(R.id.widget_3d_scene, sceneBitmap)

        views.setImageViewResource(
            R.id.widget_3d_fav,
            if (isFavorite) R.drawable.ic_widget_fav_filled else R.drawable.ic_widget_fav_border
        )
        views.setInt(
            R.id.widget_3d_fav,
            "setColorFilter",
            if (isFavorite) 0xFFFFB74D.toInt() else 0xFFF7F4EE.toInt()
        )

        val playIconRes = if (isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
        views.setImageViewResource(R.id.widget_3d_play, playIconRes)

        val pOpen = PendingIntent.getActivity(
            context, 310, Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        views.setOnClickPendingIntent(R.id.widget_3d_root, pOpen)
        views.setOnClickPendingIntent(R.id.widget_3d_scene, pOpen)

        val pFav = PendingIntent.getBroadcast(
            context, 314,
            Intent(context, IzemWidgetActionReceiver::class.java).apply { action = ACTION_TOGGLE_FAVORITE },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        views.setOnClickPendingIntent(R.id.widget_3d_fav, pFav)

        val pPrev = PendingIntent.getBroadcast(
            context, 311,
            Intent(context, IzemWidgetActionReceiver::class.java).apply { action = ACTION_PREV },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        views.setOnClickPendingIntent(R.id.widget_3d_prev, pPrev)

        val pPlay = PendingIntent.getBroadcast(
            context, 312,
            Intent(context, IzemWidgetActionReceiver::class.java).apply { action = ACTION_PLAY_PAUSE },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        views.setOnClickPendingIntent(R.id.widget_3d_play, pPlay)

        val pNext = PendingIntent.getBroadcast(
            context, 313,
            Intent(context, IzemWidgetActionReceiver::class.java).apply { action = ACTION_NEXT },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        views.setOnClickPendingIntent(R.id.widget_3d_next, pNext)
    }

    private fun renderNuvioWidgetBackgroundBitmap(
        accentColor: Int,
        widthPx: Int,
        heightPx: Int
    ): Bitmap {
        val output = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.RGB_565)
        val canvas = Canvas(output)
        val hsv = FloatArray(3)
        Color.colorToHSV(accentColor, hsv)
        val topTint = Color.HSVToColor(floatArrayOf(hsv[0], (hsv[1] * 0.85f).coerceIn(0.28f, 0.78f), 0.28f))
        val midTint = Color.HSVToColor(floatArrayOf(hsv[0], (hsv[1] * 0.70f).coerceIn(0.20f, 0.65f), 0.14f))
        val bottomTint = 0xFF0C0E14.toInt()

        val rect = RectF(0f, 0f, widthPx.toFloat(), heightPx.toFloat())
        val radius = 16f
        val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = LinearGradient(
                0f, 0f, widthPx.toFloat() * 0.45f, heightPx.toFloat(),
                intArrayOf(topTint, midTint, bottomTint),
                floatArrayOf(0f, 0.52f, 1f),
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRoundRect(rect, radius, radius, bgPaint)

        val bloomPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = RadialGradient(
                widthPx * 0.18f, heightPx * 0.15f, widthPx * 0.75f,
                intArrayOf((accentColor and 0x00FFFFFF) or 0x44000000, 0x00000000),
                null,
                Shader.TileMode.CLAMP
            )
        }
        canvas.drawRoundRect(rect, radius, radius, bloomPaint)

        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.25f
            color = (accentColor and 0x00FFFFFF) or 0x55000000
        }
        canvas.drawRoundRect(RectF(0.6f, 0.6f, widthPx - 0.6f, heightPx - 0.6f), radius, radius, borderPaint)
        return output
    }

    private fun render3dTurntableWidgetBitmap(
        context: Context,
        artBitmap: Bitmap?,
        isPlaying: Boolean,
        widthPx: Int,
        heightPx: Int
    ): Bitmap {
        val safeW = widthPx.coerceIn(180, WIDGET_3D_MAX_WIDTH_PX)
        val safeH = heightPx.coerceIn(110, WIDGET_3D_MAX_HEIGHT_PX)
        val output = Bitmap.createBitmap(safeW, safeH, Bitmap.Config.RGB_565)
        val canvas = Canvas(output)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        val roomBmp = BitmapFactory.decodeResource(
            context.resources,
            R.drawable.room_back,
            BitmapFactory.Options().apply { inSampleSize = 2 }
        ) ?: return renderTurntableSceneBitmap(artBitmap, isPlaying, extractBoundedAccentColor(artBitmap), safeW, safeH)

        val rawTt = BitmapFactory.decodeResource(
            context.resources,
            R.drawable.turntable_foreground,
            BitmapFactory.Options().apply {
                inSampleSize = 2
                inMutable = true
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
        )
        val ttMutable = rawTt?.let {
            if (it.isMutable) it else it.copy(Bitmap.Config.ARGB_8888, true).also { rawTt.recycle() }
        }?.also { applySmokedAcrylicMaskToLid(it) }
        val armBmp = ttMutable?.let { extractTonearmOverlayFromTurntable(it) }
        val vinylBmp = BitmapFactory.decodeResource(
            context.resources,
            R.drawable.vinyl_disc,
            BitmapFactory.Options().apply { inSampleSize = 4 }
        )

        try {
            val roomRect = computeRoomCropRect(safeW.toFloat(), safeH.toFloat())
            val roomDst = RectF(
                roomRect.left,
                roomRect.top,
                roomRect.left + roomRect.width,
                roomRect.top + roomRect.height
            )
            canvas.drawBitmap(roomBmp, null, roomDst, paint)

            // Warm candlelight ambiance over left candle and wood desk
            val candleGlow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(
                    roomRect.left + roomRect.width * 0.22f,
                    roomRect.top + roomRect.height * 0.56f,
                    roomRect.width * 0.52f,
                    intArrayOf(0x36FFAE5E, 0x00000000),
                    null,
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawRect(0f, 0f, safeW.toFloat(), safeH.toFloat(), candleGlow)

            // Album sleeve on wooden easel via 4-point perspective quad
            if (artBitmap != null && !artBitmap.isRecycled) {
                val quad = computeEaselDestinationQuad(roomRect)
                val srcPoly = floatArrayOf(
                    0f, 0f,
                    artBitmap.width.toFloat(), 0f,
                    artBitmap.width.toFloat(), artBitmap.height.toFloat(),
                    0f, artBitmap.height.toFloat()
                )
                val polyM = Matrix()
                if (polyM.setPolyToPoly(srcPoly, 0, quad, 0, 4)) {
                    val quadPath = Path().apply {
                        moveTo(quad[0], quad[1])
                        lineTo(quad[2], quad[3])
                        lineTo(quad[4], quad[5])
                        lineTo(quad[6], quad[7])
                        close()
                    }
                    canvas.save()
                    canvas.clipPath(quadPath)
                    canvas.drawBitmap(artBitmap, polyM, paint)
                    val bottomEdgeY = maxOf(quad[5], quad[7])
                    val easelShadow = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        shader = LinearGradient(
                            0f, bottomEdgeY - roomRect.height * 0.045f,
                            0f, bottomEdgeY,
                            intArrayOf(0x00000000, 0x5E140903),
                            null,
                            Shader.TileMode.CLAMP
                        )
                    }
                    canvas.drawRect(0f, bottomEdgeY - roomRect.height * 0.05f, safeW.toFloat(), bottomEdgeY + 2f, easelShadow)
                    canvas.restore()

                    val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        style = Paint.Style.STROKE
                        strokeWidth = 1.2f
                        color = 0x52FFEBD0.toInt()
                    }
                    canvas.drawPath(quadPath, rim)
                }
            }

            // Turntable foreground with smoked translucent lid
            val ttRect = computeTurntableForegroundRect(roomRect)
            val ttDst = RectF(
                ttRect.left,
                ttRect.top,
                ttRect.left + ttRect.width,
                ttRect.top + ttRect.height
            )
            if (ttMutable != null) {
                canvas.drawBitmap(ttMutable, null, ttDst, paint)
            }

            // Perspective vinyl platter + clean circular album label (no text)
            val platter = computeAnalogPlatterProjection(roomRect)
            if (vinylBmp != null) {
                val vSize = 256
                val vCombined = Bitmap.createBitmap(vSize, vSize, Bitmap.Config.ARGB_8888)
                val vc = Canvas(vCombined)
                vc.drawBitmap(vinylBmp, null, RectF(0f, 0f, vSize.toFloat(), vSize.toFloat()), paint)
                if (artBitmap != null && !artBitmap.isRecycled) {
                    val circ = getCircularBitmap(artBitmap)
                    val lr = (vSize * ANALOG_VINYL_LABEL_RATIO) * 0.5f
                    val hc = vSize * 0.5f
                    vc.drawBitmap(circ, null, RectF(hc - lr, hc - lr, hc + lr, hc + lr), paint)
                    circ.recycle()
                }
                val ovalM = Matrix().apply {
                    val halfV = vSize * 0.5f
                    postTranslate(-halfV, -halfV)
                    postRotate(if (isPlaying) 24f else 0f)
                    postScale(
                        platter.diameterPx / vSize.toFloat(),
                        (platter.diameterPx * platter.scaleY) / vSize.toFloat()
                    )
                    postRotate(ANALOG_PLATTER_TILT_DEG)
                    postTranslate(platter.centerX, platter.centerY)
                }
                canvas.drawBitmap(vCombined, ovalM, paint)
                vCombined.recycle()

                // Fixed anisotropic reflection + chrome spindle
                val rx = platter.diameterPx * 0.49f
                val ry = rx * platter.scaleY
                val glarePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = SweepGradient(
                        platter.centerX,
                        platter.centerY,
                        intArrayOf(
                            0x00FFFFFF,
                            0x1CFFEBD2,
                            0x00FFFFFF,
                            0x14FFFFFF,
                            0x00FFFFFF
                        ),
                        floatArrayOf(0f, 0.16f, 0.38f, 0.70f, 1f)
                    )
                }
                canvas.save()
                canvas.rotate(ANALOG_PLATTER_TILT_DEG, platter.centerX, platter.centerY)
                canvas.drawOval(
                    RectF(
                        platter.centerX - rx,
                        platter.centerY - ry,
                        platter.centerX + rx,
                        platter.centerY + ry
                    ),
                    glarePaint
                )
                canvas.restore()
            }

            val spR = (platter.diameterPx * 0.015f).coerceIn(1.6f, 3.6f)
            val spPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFDADFE6.toInt() }
            canvas.drawOval(
                RectF(
                    platter.spindleX - spR,
                    platter.spindleY - spR * 1.45f,
                    platter.spindleX + spR,
                    platter.spindleY + spR * 0.65f
                ),
                spPaint
            )

            // Tonearm extracted overlay above the spinning vinyl
            if (armBmp != null) {
                canvas.drawBitmap(armBmp, null, ttDst, paint)
            }

            // Subtle corner vignette for crisp edge contrast in launcher
            val vignette = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(
                    safeW * 0.5f,
                    safeH * 0.5f,
                    maxOf(safeW, safeH) * 0.72f,
                    intArrayOf(0x00000000, 0x38050302),
                    floatArrayOf(0.62f, 1.0f),
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawRect(0f, 0f, safeW.toFloat(), safeH.toFloat(), vignette)
        } finally {
            runCatching { roomBmp.recycle() }
            runCatching { ttMutable?.recycle() }
            runCatching { armBmp?.recycle() }
            runCatching { vinylBmp?.recycle() }
        }
        return output
    }

    /**
     * Renders an authentic grooved vinyl LP with concentric tracks, optical sheen,
     * center printed label (from album art when available) and steel spindle.
     */
    private fun renderGroovedVinylDiscBitmap(artBitmap: Bitmap?, sizePx: Int): Bitmap {
        val output = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        drawVinylRecordOnCanvas(
            canvas = canvas,
            cx = sizePx / 2f,
            cy = sizePx / 2f,
            radius = sizePx * 0.48f,
            artBitmap = artBitmap
        )
        return output
    }

    /**
     * Renders the flagship Light Oak Turntable + Independent LP Sleeve + Physical Platter
     * product scene for the Large Turntable Clock Widget.
     */
    private fun renderTurntableSceneBitmap(
        artBitmap: Bitmap?,
        isPlaying: Boolean,
        accentColor: Int,
        widthPx: Int,
        heightPx: Int
    ): Bitmap {
        val output = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.RGB_565)
        val canvas = Canvas(output)

        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val w = widthPx.toFloat()
        val h = heightPx.toFloat()

        // 1. Warm oak shelf deck base + subtle ambient light halo
        p.shader = LinearGradient(
            0f, 0f, 0f, h,
            intArrayOf(0xFFE7D3B3.toInt(), 0xFFD9BE96.toInt(), 0xFFC7A678.toInt()),
            null, Shader.TileMode.CLAMP
        )
        canvas.drawRoundRect(RectF(2f, 2f, w - 2f, h - 2f), 22f, 22f, p)
        p.shader = null

        // Subtle horizontal oak grain striations
        val grainPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.1f
            color = 0x26926F43
        }
        for (i in 1..14) {
            val y = (h / 15f) * i
            val path = Path().apply {
                moveTo(4f, y)
                cubicTo(w * 0.3f, y + 3f * sin(i.toDouble()).toFloat(), w * 0.7f, y - 3f * cos(i.toDouble()).toFloat(), w - 4f, y)
            }
            canvas.drawPath(path, grainPaint)
        }

        // Gentle bounded artwork ambient glow around platter
        val platterCx = w * 0.67f
        val platterCy = h * 0.52f
        val platterR = h * 0.43f
        p.shader = RadialGradient(
            platterCx, platterCy, platterR * 1.35f,
            intArrayOf((accentColor and 0x00FFFFFF) or 0x33000000, 0x00000000),
            null, Shader.TileMode.CLAMP
        )
        canvas.drawCircle(platterCx, platterCy, platterR * 1.35f, p)
        p.shader = null

        // 2. Left: Independent LP Cardboard Sleeve with peeking edge + drop shadow
        val sleeveSize = h * 0.76f
        val sleeveLeft = w * 0.06f
        val sleeveTop = (h - sleeveSize) / 2f
        val sleeveRect = RectF(sleeveLeft, sleeveTop, sleeveLeft + sleeveSize, sleeveTop + sleeveSize)

        val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x45000000
        }
        canvas.drawRoundRect(
            RectF(sleeveRect.left + 4f, sleeveRect.top + 6f, sleeveRect.right + 6f, sleeveRect.bottom + 8f),
            14f, 14f, shadowPaint
        )

        if (artBitmap != null) {
            val cropped = getCroppedRoundedBitmap(
                Bitmap.createScaledBitmap(artBitmap, sleeveSize.toInt().coerceAtLeast(32), sleeveSize.toInt().coerceAtLeast(32), true),
                14f
            )
            canvas.drawBitmap(cropped, sleeveRect.left, sleeveRect.top, null)
        } else {
            p.color = 0xFF231D17.toInt()
            canvas.drawRoundRect(sleeveRect, 14f, 14f, p)
            p.color = 0xFFD9B382.toInt()
            p.style = Paint.Style.STROKE
            p.strokeWidth = 2f
            canvas.drawCircle(sleeveRect.centerX(), sleeveRect.centerY(), sleeveSize * 0.24f, p)
            p.style = Paint.Style.FILL
        }

        // Cardboard spine highlight on sleeve left edge
        val spinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x55FFF9EF
            style = Paint.Style.STROKE
            strokeWidth = 2.5f
        }
        canvas.drawLine(sleeveRect.left + 3f, sleeveRect.top + 8f, sleeveRect.left + 3f, sleeveRect.bottom - 8f, spinePaint)

        // 3. Right: Recessed Aluminum Platter + Grooved Vinyl LP Disc
        p.color = 0x443E2B17
        canvas.drawCircle(platterCx + 2f, platterCy + 4f, platterR + 4f, p)
        p.shader = LinearGradient(
            platterCx - platterR, platterCy - platterR,
            platterCx + platterR, platterCy + platterR,
            intArrayOf(0xFFE2E6EC.toInt(), 0xFFA2ABB8.toInt(), 0xFF6B7280.toInt()),
            null, Shader.TileMode.CLAMP
        )
        canvas.drawCircle(platterCx, platterCy, platterR, p)
        p.shader = null

        drawVinylRecordOnCanvas(
            canvas = canvas,
            cx = platterCx,
            cy = platterCy,
            radius = platterR * 0.93f,
            artBitmap = artBitmap
        )

        // 4. Right corner: Articulated Tonearm pivoting onto groove (playing) or cradle (paused)
        val pivotX = w * 0.91f
        val pivotY = h * 0.16f
        val armAngleRad = if (isPlaying) Math.toRadians(136.0) else Math.toRadians(104.0)
        val armLength = platterR * 1.15f
        val headX = pivotX + (cos(armAngleRad) * armLength).toFloat()
        val headY = pivotY + (sin(armAngleRad) * armLength).toFloat()

        // Counterweight backstub
        val backX = pivotX - (cos(armAngleRad) * 14f).toFloat()
        val backY = pivotY - (sin(armAngleRad) * 14f).toFloat()

        // Arm drop shadow
        val armShadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0x45000000
            strokeWidth = 5f
            strokeCap = Paint.Cap.ROUND
        }
        canvas.drawLine(pivotX + 2f, pivotY + 3f, headX + 2f, headY + 3f, armShadowPaint)

        // Metallic arm rod
        val armPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = 0xFFDADDE2.toInt()
            strokeWidth = 4.2f
            strokeCap = Paint.Cap.ROUND
        }
        canvas.drawLine(backX, backY, headX, headY, armPaint)

        // Gimbal pivot base & cap
        p.color = 0xFF374151.toInt()
        canvas.drawCircle(pivotX, pivotY, 11f, p)
        p.color = 0xFFE5E7EB.toInt()
        canvas.drawCircle(pivotX, pivotY, 6f, p)

        // Counterweight cylinder + cartridge headshell
        p.color = 0xFF22262E.toInt()
        canvas.drawCircle(backX, backY, 7.5f, p)
        canvas.drawCircle(headX, headY, 5.5f, p)
        p.color = accentColor
        canvas.drawCircle(headX, headY, 2.2f, p)

        return output
    }

    private fun drawVinylRecordOnCanvas(
        canvas: Canvas,
        cx: Float,
        cy: Float,
        radius: Float,
        artBitmap: Bitmap?
    ) {
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        p.shader = RadialGradient(
            cx, cy, radius,
            intArrayOf(0xFF1E2128.toInt(), 0xFF0E1014.toInt(), 0xFF15181F.toInt()),
            floatArrayOf(0f, 0.72f, 1f),
            Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, radius, p)
        p.shader = null

        // Concentric analog grooves
        val groovePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 0.75f
            color = 0x26FFFFFF
        }
        val labelRadius = radius * 0.36f
        val grooveCount = 12
        for (i in 1..grooveCount) {
            val r = labelRadius + ((radius * 0.94f - labelRadius) * (i / grooveCount.toFloat()))
            groovePaint.color = if (i % 3 == 0) 0x30FFFFFF else 0x18FFFFFF
            canvas.drawCircle(cx, cy, r, groovePaint)
        }

        // Stationary room specular reflection wedges
        p.shader = SweepGradient(
            cx, cy,
            intArrayOf(0x00FFFFFF, 0x26FFFFFF, 0x00FFFFFF, 0x1EFFFFFF, 0x00FFFFFF),
            floatArrayOf(0.05f, 0.18f, 0.34f, 0.68f, 0.88f)
        )
        canvas.drawCircle(cx, cy, radius * 0.95f, p)
        p.shader = null

        // Center printed vinyl label
        if (artBitmap != null) {
            val labelDiam = (labelRadius * 2f).toInt().coerceAtLeast(16)
            val scaled = Bitmap.createScaledBitmap(artBitmap, labelDiam, labelDiam, true)
            val circular = getCircularBitmap(scaled)
            canvas.drawBitmap(circular, cx - labelRadius, cy - labelRadius, null)
        } else {
            p.color = 0xFFD9872E.toInt()
            canvas.drawCircle(cx, cy, labelRadius, p)
        }

        // Spindle cap & hole
        p.color = 0xFFE5E7EB.toInt()
        canvas.drawCircle(cx, cy, radius * 0.08f, p)
        p.color = 0xFF111318.toInt()
        canvas.drawCircle(cx, cy, radius * 0.03f, p)
    }

    private fun extractBoundedAccentColor(bitmap: Bitmap?): Int {
        if (bitmap == null || bitmap.isRecycled) return 0xFF8C5A2B.toInt()
        var tiny: Bitmap? = null
        return try {
            tiny = Bitmap.createScaledBitmap(bitmap, 8, 8, true)
            var rSum = 0L
            var gSum = 0L
            var bSum = 0L
            var count = 0
            for (x in 0 until 8) {
                for (y in 0 until 8) {
                    val px = tiny.getPixel(x, y)
                    rSum += Color.red(px)
                    gSum += Color.green(px)
                    bSum += Color.blue(px)
                    count++
                }
            }
            val hsv = FloatArray(3)
            Color.RGBToHSV((rSum / count).toInt(), (gSum / count).toInt(), (bSum / count).toInt(), hsv)
            hsv[1] = hsv[1].coerceIn(0.35f, 0.78f)
            hsv[2] = hsv[2].coerceIn(0.28f, 0.56f) // Dark enough for high contrast on Light Oak
            Color.HSVToColor(hsv)
        } catch (_: Exception) {
            0xFF8C5A2B.toInt()
        } finally {
            if (tiny != null && tiny !== bitmap) {
                runCatching { tiny.recycle() }
            }
        }
    }

    private fun decodeRawArtBitmap(context: Context, artUriString: String?, maxDim: Int): Bitmap? {
        if (artUriString.isNullOrBlank()) return null
        fun openStream(): java.io.InputStream? {
            val uri = Uri.parse(artUriString)
            return when (uri.scheme) {
                "content" -> context.contentResolver.openInputStream(uri)
                "file" -> File(uri.path ?: "").takeIf { it.exists() }?.inputStream()
                else -> File(artUriString).takeIf { it.exists() }?.inputStream()
            }
        }
        return try {
            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            openStream()?.use { BitmapFactory.decodeStream(it, null, boundsOpts) }
            val rawW = boundsOpts.outWidth
            val rawH = boundsOpts.outHeight
            if (rawW <= 0 || rawH <= 0) return null

            var sampleSize = 1
            while (maxOf(rawW, rawH) / sampleSize > maxDim * 2) {
                sampleSize *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val decoded = openStream()?.use { BitmapFactory.decodeStream(it, null, decodeOpts) } ?: return null
            val side = minOf(decoded.width, decoded.height)
            val x0 = (decoded.width - side) / 2
            val y0 = (decoded.height - side) / 2
            val square = if (decoded.width == decoded.height) decoded else {
                Bitmap.createBitmap(decoded, x0, y0, side, side).also { decoded.recycle() }
            }
            if (square.width == maxDim && square.height == maxDim) {
                square
            } else {
                Bitmap.createScaledBitmap(square, maxDim, maxDim, true).also {
                    if (it !== square) square.recycle()
                }
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun getCircularBitmap(bitmap: Bitmap): Bitmap {
        val output = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val r = bitmap.width / 2f
        canvas.drawCircle(r, r, r, paint)
        paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
        canvas.drawBitmap(bitmap, 0f, 0f, paint)
        return output
    }

    private fun getCroppedRoundedBitmap(bitmap: Bitmap, cornerRadius: Float): Bitmap {
        val output = Bitmap.createBitmap(bitmap.width, bitmap.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val paint = Paint().apply {
            isAntiAlias = true
            color = -0x1
        }
        val rect = Rect(0, 0, bitmap.width, bitmap.height)
        val rectF = RectF(rect)

        canvas.drawRoundRect(rectF, cornerRadius, cornerRadius, paint)
        paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
        canvas.drawBitmap(bitmap, rect, rect, paint)
        return output
    }
}
