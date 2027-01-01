package com.example.miplayerv13.service

import android.app.KeyguardManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Lyrics
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.miplayerv13.R
import com.example.miplayerv13.components.IzemLyricClock
import com.example.miplayerv13.components.IzemLyricClockReading
import com.example.miplayerv13.components.LyricLine
import com.example.miplayerv13.data.IzemLyricsEngine
import com.example.miplayerv13.database.TrackEntity
import com.example.miplayerv13.ui.theme.AppFonts
import com.example.miplayerv13.viewmodel.lyricsOffsetPrefKeyForTrack
import com.example.miplayerv13.widgets.IzemWidgetHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

/**
 * Full-screen Lock Screen Turntable Activity (`showWhenLocked="true"`).
 * Renders the spinning vinyl disc with the active cover centered and ONLY two clean
 * corner buttons: Lyrics (left) and Heart / Favorite (right), plus dismiss & controls.
 *
 * Works reliably on Android 10–15 where `TYPE_APPLICATION_OVERLAY` is hidden behind Keyguard.
 */
class IzemLockScreenActivity : ComponentActivity() {

    private var unlockReceiverRegistered = false

    private val unlockReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_USER_PRESENT) {
                finish()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                setShowWhenLocked(true)
            } else {
                @Suppress("DEPRECATION")
                window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED)
            }
        }

        runCatching {
            val filter = IntentFilter(Intent.ACTION_USER_PRESENT)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                registerReceiver(unlockReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                registerReceiver(unlockReceiver, filter)
            }
            unlockReceiverRegistered = true
        }

        setContent {
            IzemLockScreenTurntableContent(
                onDismiss = { finish() }
            )
        }
    }

    override fun onResume() {
        super.onResume()
        val km = runCatching { getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager }.getOrNull()
        val enabled = getSharedPreferences("izem_studio_prefs", Context.MODE_PRIVATE)
            .getBoolean("lock_screen_overlay_enabled", false)
        if (!enabled || (km != null && !km.isKeyguardLocked)) {
            finish()
        }
    }

    override fun onDestroy() {
        if (unlockReceiverRegistered) {
            runCatching { unregisterReceiver(unlockReceiver) }
            unlockReceiverRegistered = false
        }
        super.onDestroy()
    }
}

@Composable
private fun IzemLockScreenTurntableContent(
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val sfProFont = remember(context) { AppFonts.getSFPro(context) }
    val snapshot by MediaPlaybackService.playbackSnapshot.collectAsState()
    val player = MediaPlaybackService.instance?.player
    val mediaItem = player?.currentMediaItem
    val meta = mediaItem?.mediaMetadata

    val title = meta?.title?.toString()?.ifBlank { "IZEM" } ?: "IZEM"
    val artist = meta?.artist?.toString()?.ifBlank { "Hi-Fi Audio" } ?: "Hi-Fi Audio"
    val album = meta?.albumTitle?.toString().orEmpty()
    val mediaId = mediaItem?.mediaId?.ifBlank { null } ?: snapshot.mediaId ?: "$title|$artist"
    val artUriStr = meta?.artworkUri?.toString()
    val isPlaying = snapshot.isPlaying || player?.isPlaying == true
    val durationMs = snapshot.durationMs.coerceAtLeast(player?.duration?.takeIf { it > 0L } ?: 0L)

    val favPrefs = remember(context) { context.getSharedPreferences("izem_prefs", Context.MODE_PRIVATE) }
    var isFavorite by remember(title, mediaId) {
        mutableStateOf(IzemWidgetHelper.isTitleMarkedFavorite(context, title))
    }
    var discontinuity by remember(mediaId) { mutableLongStateOf(0L) }
    var isScrubbing by remember(mediaId) { mutableStateOf(false) }
    var scrubPositionMs by remember(mediaId) { mutableLongStateOf(0L) }
    var showLyrics by remember { mutableStateOf(false) }
    var loadedLyrics by remember(mediaId) { mutableStateOf<List<LyricLine>>(emptyList()) }
    var lyricsOffsetMs by remember(mediaId) {
        val key = lyricsOffsetPrefKeyForTrack(mediaId)
        val off = if (favPrefs.contains(key)) favPrefs.getLong(key, 0L) else favPrefs.getLong("lyrics_offset_ms", 0L)
        mutableLongStateOf(off)
    }

    LaunchedEffect(mediaId, title, artist, durationMs) {
        val stub = TrackEntity(
            uri = mediaId,
            title = title,
            artist = artist,
            album = album,
            year = "",
            albumArtPath = artUriStr,
            format = "",
            durationMs = durationMs
        )
        loadedLyrics = withContext(Dispatchers.IO) {
            runCatching {
                IzemLyricsEngine.loadBestLyrics(
                    context = context,
                    track = stub,
                    durationMs = durationMs,
                    onlineEnabled = false
                ).lines
            }.getOrDefault(emptyList())
        }
    }

    var vinylAngle by remember { mutableFloatStateOf(0f) }
    var vinylOmega by remember { mutableFloatStateOf(0f) }
    var syncedPosMs by remember(mediaId) { mutableLongStateOf(snapshot.positionMs.coerceAtLeast(0L)) }
    val lyricClock = remember(mediaId) { IzemLyricClock(snapshot.positionMs.coerceAtLeast(0L)) }

    LaunchedEffect(isPlaying, mediaId) {
        var lastNs = 0L
        while (true) {
            withFrameNanos { ns ->
                val dt = if (lastNs > 0L) ((ns - lastNs) / 1_000_000_000f).coerceIn(0f, 0.08f) else 0.016f
                lastNs = ns
                val p = MediaPlaybackService.instance?.player
                val playingNow = p?.isPlaying == true
                val targetOmega = if (playingNow) 200f else 0f // 33 1/3 RPM
                val k = if (playingNow) 5f else 3f
                vinylOmega += (targetOmega - vinylOmega) * (dt * k).coerceIn(0f, 1f)
                if (vinylOmega > 0.15f) {
                    vinylAngle = (vinylAngle + vinylOmega * dt) % 360f
                }
                val rawPos = p?.currentPosition?.coerceAtLeast(0L) ?: snapshot.positionMs
                val nowMs = ns / 1_000_000.0
                syncedPosMs = lyricClock.frame(
                    nowMs = nowMs,
                    reading = IzemLyricClockReading(
                        positionMs = rawPos,
                        sampledAtMs = nowMs,
                        discontinuity = discontinuity,
                        isPlaying = playingNow
                    )
                )
            }
        }
    }

    val warmBg = Color(0xFF0E0A07)
    val accentGold = Color(0xFFE8A252)
    val inkWarm = Color(0xFFFFF6EA)
    val inkMuted = Color(0xB8E0C9AE)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(warmBg)
    ) {
        // Soft blurred album backdrop
        if (!artUriStr.isNullOrBlank()) {
            AsyncImage(
                model = artUriStr,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxSize()
                    .blur(if (showLyrics) 44.dp else 28.dp)
                    .graphicsLayer { alpha = if (showLyrics) 0.28f else 0.42f }
            )
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        listOf(
                            warmBg.copy(alpha = 0.55f),
                            warmBg.copy(alpha = 0.35f),
                            warmBg.copy(alpha = 0.88f),
                            warmBg
                        )
                    )
                )
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .padding(horizontal = 24.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Subtle top dismiss row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.12f))
                        .border(0.75.dp, Color.White.copy(alpha = 0.20f), CircleShape)
                        .clickable { onDismiss() },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.action_close),
                        tint = inkWarm,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            // Center Stage: Spinning Vinyl Disc + ONLY 2 corner buttons (Lyrics & Heart)
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center
            ) {
                // Vinyl disc + circular cover center label
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.84f)
                        .aspectRatio(1f)
                        .shadow(28.dp, CircleShape, spotColor = Color.Black.copy(alpha = 0.72f))
                        .graphicsLayer { rotationZ = vinylAngle },
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        painter = painterResource(id = R.drawable.vinyl_disc),
                        contentDescription = null,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize()
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(0.37f)
                            .aspectRatio(1f)
                            .clip(CircleShape)
                            .background(Color(0xFF221A14)),
                        contentAlignment = Alignment.Center
                    ) {
                        if (!artUriStr.isNullOrBlank()) {
                            AsyncImage(
                                model = artUriStr,
                                contentDescription = title,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.MusicNote,
                                contentDescription = null,
                                tint = accentGold.copy(alpha = 0.75f),
                                modifier = Modifier.size(34.dp)
                            )
                        }
                    }
                    // Center spindle hole
                    Box(
                        modifier = Modifier
                            .size(12.dp)
                            .clip(CircleShape)
                            .background(Color(0xFFDCD6CE))
                            .border(1.dp, Color.Black.copy(alpha = 0.45f), CircleShape)
                    )
                }

                // Synced Lyrics overlay when user taps the corner Lyrics button
                androidx.compose.animation.AnimatedVisibility(
                    visible = showLyrics,
                    enter = fadeIn(),
                    exit = fadeOut()
                ) {
                    val pair = resolveLockScreenLyricPair(loadedLyrics, syncedPosMs, lyricsOffsetMs)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(24.dp))
                            .background(warmBg.copy(alpha = 0.84f))
                            .border(1.dp, accentGold.copy(alpha = 0.32f), RoundedCornerShape(24.dp))
                            .clickable { showLyrics = false }
                            .padding(horizontal = 22.dp, vertical = 28.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        if (pair != null) {
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Text(
                                    text = pair.first,
                                    color = inkWarm,
                                    fontFamily = sfProFont,
                                    fontSize = 21.sp,
                                    fontWeight = FontWeight.Bold,
                                    textAlign = TextAlign.Center,
                                    lineHeight = 28.sp
                                )
                                if (pair.second.isNotBlank()) {
                                    Text(
                                        text = pair.second,
                                        color = inkMuted.copy(alpha = 0.72f),
                                        fontFamily = sfProFont,
                                        fontSize = 15.5.sp,
                                        textAlign = TextAlign.Center,
                                        lineHeight = 22.sp
                                    )
                                }
                            }
                        } else {
                            Text(
                                text = stringResource(R.string.lyrics_unavailable),
                                color = inkMuted,
                                fontFamily = sfProFont,
                                fontSize = 14.5.sp,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }

                // Corner button 1 (bottom-left): Lyrics
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(bottom = 12.dp)
                        .size(50.dp)
                        .clip(CircleShape)
                        .background(if (showLyrics) accentGold else Color.White.copy(alpha = 0.14f))
                        .border(0.9.dp, Color.White.copy(alpha = 0.28f), CircleShape)
                        .clickable { showLyrics = !showLyrics },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Lyrics,
                        contentDescription = stringResource(R.string.player_utility_lyrics),
                        tint = if (showLyrics) Color(0xFF1A120C) else inkWarm,
                        modifier = Modifier.size(23.dp)
                    )
                }

                // Corner button 2 (bottom-right): Heart / Favorite
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(bottom = 12.dp)
                        .size(50.dp)
                        .clip(CircleShape)
                        .background(if (isFavorite) Color(0xFFE11D48).copy(alpha = 0.24f) else Color.White.copy(alpha = 0.14f))
                        .border(0.9.dp, if (isFavorite) Color(0xFFFB7185) else Color.White.copy(alpha = 0.28f), CircleShape)
                        .clickable {
                            isFavorite = !isFavorite
                            runCatching {
                                context.sendBroadcast(
                                    Intent(IzemWidgetHelper.ACTION_TOGGLE_FAVORITE).setPackage(context.packageName)
                                )
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                        contentDescription = stringResource(R.string.action_favorite),
                        tint = if (isFavorite) Color(0xFFFB7185) else inkWarm,
                        modifier = Modifier.size(23.dp)
                    )
                }
            }

            // Bottom Track Info + Progress + Controls
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = title,
                    color = inkWarm,
                    fontFamily = sfProFont,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = artist,
                    color = inkMuted,
                    fontFamily = sfProFont,
                    fontSize = 14.5.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center
                )
                Spacer(modifier = Modifier.height(14.dp))

                val displayPosMs = if (isScrubbing) scrubPositionMs else syncedPosMs
                val sliderValue = if (durationMs > 0L) (displayPosMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
                Slider(
                    value = sliderValue,
                    onValueChange = { frac ->
                        if (durationMs > 0L) {
                            isScrubbing = true
                            scrubPositionMs = (frac * durationMs).toLong()
                        }
                    },
                    onValueChangeFinished = {
                        if (durationMs > 0L) {
                            syncedPosMs = scrubPositionMs
                            discontinuity += 1L
                            MediaPlaybackService.instance?.player?.seekTo(scrubPositionMs)
                        }
                        isScrubbing = false
                    },
                    colors = SliderDefaults.colors(
                        thumbColor = inkWarm,
                        activeTrackColor = accentGold,
                        inactiveTrackColor = Color.White.copy(alpha = 0.22f)
                    ),
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = formatLockMs(displayPosMs),
                        color = inkMuted,
                        fontFamily = sfProFont,
                        fontSize = 12.sp,
                        style = TextStyle(fontFeatureSettings = "tnum")
                    )
                    Text(
                        text = formatLockMs(durationMs),
                        color = inkMuted,
                        fontFamily = sfProFont,
                        fontSize = 12.sp,
                        style = TextStyle(fontFeatureSettings = "tnum")
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(24.dp)
                ) {
                    IconButton(
                        onClick = {
                            discontinuity += 1L
                            MediaPlaybackService.instance?.player?.let { p ->
                                if (p.hasPreviousMediaItem()) p.seekToPreviousMediaItem() else p.seekToPrevious()
                            }
                        },
                        modifier = Modifier.size(54.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SkipPrevious,
                            contentDescription = stringResource(R.string.action_previous),
                            tint = inkWarm,
                            modifier = Modifier.size(34.dp)
                        )
                    }

                    Box(
                        modifier = Modifier
                            .size(72.dp)
                            .clip(CircleShape)
                            .background(inkWarm)
                            .clickable {
                                MediaPlaybackService.instance?.player?.let { p ->
                                    if (p.isPlaying) p.pause() else p.play()
                                }
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = stringResource(R.string.common_play_pause),
                            tint = Color(0xFF1A120C),
                            modifier = Modifier.size(36.dp)
                        )
                    }

                    IconButton(
                        onClick = {
                            discontinuity += 1L
                            MediaPlaybackService.instance?.player?.let { p ->
                                if (p.hasNextMediaItem()) p.seekToNextMediaItem() else p.seekToNext()
                            }
                        },
                        modifier = Modifier.size(54.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.SkipNext,
                            contentDescription = stringResource(R.string.action_next),
                            tint = inkWarm,
                            modifier = Modifier.size(34.dp)
                        )
                    }
                }
            }
        }
    }
}

private fun formatLockMs(ms: Long): String {
    val s = (ms / 1000L).coerceAtLeast(0L)
    return String.format(Locale.US, "%d:%02d", s / 60L, s % 60L)
}
