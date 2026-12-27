package com.example.miplayerv13.components

import android.app.Activity
import android.content.res.Configuration
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.miplayerv13.ui.liquidglass.ContinuousSquircle
import com.example.miplayerv13.utils.IzemHaptics
import com.example.miplayerv13.utils.formatTime
import kotlinx.coroutines.delay

/**
 * Drive Mode (#13 Roadmap): Minimal, zero-blur, high-contrast interface with oversized
 * touch targets (>= 64–96dp), responsive landscape 2-column layout, smooth live scrubbing,
 * BackHandler support, and keep-screen-on for safe glancing in the car.
 */
@Composable
fun IzemDriveModeScreen(
    artworkModel: String?,
    trackTitle: String,
    trackArtist: String,
    isPlaying: Boolean,
    isFavorite: Boolean,
    positionProvider: () -> Long,
    durationProvider: () -> Long,
    accentColor: Color,
    isSpanish: Boolean,
    onTogglePlay: () -> Unit,
    onPreviousTrack: () -> Unit,
    onNextTrack: () -> Unit,
    onToggleFavorite: () -> Unit,
    onSeekTo: (Float) -> Unit,
    onExit: () -> Unit
) {
    val context = LocalContext.current
    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE

    BackHandler(onBack = onExit)

    DisposableEffect(Unit) {
        val window = (context as? Activity)?.window
        runCatching { window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
        onDispose {
            runCatching { window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
        }
    }

    var isScrubbing by remember { mutableStateOf(false) }
    var scrubFrac by remember { mutableFloatStateOf(0f) }
    var posMs by remember { mutableLongStateOf(positionProvider()) }
    var durMs by remember { mutableLongStateOf(durationProvider().coerceAtLeast(1L)) }

    LaunchedEffect(isPlaying, trackTitle, trackArtist) {
        while (true) {
            if (!isScrubbing) {
                posMs = positionProvider().coerceAtLeast(0L)
                durMs = durationProvider().coerceAtLeast(1L)
            }
            if (!isPlaying) break
            delay(250L)
        }
    }
    val progress = if (isScrubbing) scrubFrac else (posMs.toFloat() / durMs.toFloat()).coerceIn(0f, 1f)
    val displayPosMs = if (isScrubbing) (scrubFrac * durMs).toLong() else posMs

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color(0xFF0A0A0C))
            .statusBarsPadding()
            .navigationBarsPadding()
            .padding(horizontal = 22.dp, vertical = 14.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            // Top bar
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(Icons.Rounded.DirectionsCar, null, tint = accentColor, modifier = Modifier.size(22.dp))
                    Text(
                        text = if (isSpanish) "Modo Coche" else "Drive Mode",
                        color = Color(0xFFF3F4F6),
                        fontFamily = FontFamily.SansSerif,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.Bold
                    )
                }

                Row(
                    modifier = Modifier
                        .height(46.dp)
                        .clip(CircleShape)
                        .background(Color(0xFF1E1E24))
                        .border(1.dp, Color(0xFF3A3A44), CircleShape)
                        .clickable {
                            IzemHaptics.tick(context)
                            onExit()
                        }
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(Icons.Rounded.Close, null, tint = Color.White, modifier = Modifier.size(20.dp))
                    Text(
                        text = if (isSpanish) "Salir" else "Exit",
                        color = Color.White,
                        fontFamily = FontFamily.SansSerif,
                        fontSize = 14.5.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            if (isLandscape) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(top = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(28.dp)
                ) {
                    Column(
                        modifier = Modifier.weight(0.42f),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        DriveCoverBox(artworkModel, accentColor, sizeDp = 156)
                        DriveTitleBlock(trackTitle, trackArtist, isSpanish, isCompact = true)
                    }
                    Column(
                        modifier = Modifier.weight(0.58f),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        DriveProgressSlider(
                            progress = progress,
                            displayPosMs = displayPosMs,
                            durMs = durMs,
                            accentColor = accentColor,
                            onScrubChange = { f ->
                                isScrubbing = true
                                scrubFrac = f
                                posMs = (f * durMs).toLong()
                            },
                            onScrubFinished = {
                                onSeekTo(scrubFrac)
                                isScrubbing = false
                            }
                        )
                        DriveTransportButtons(
                            isPlaying = isPlaying,
                            isFavorite = isFavorite,
                            isSpanish = isSpanish,
                            onPreviousTrack = onPreviousTrack,
                            onTogglePlay = onTogglePlay,
                            onNextTrack = onNextTrack,
                            onToggleFavorite = onToggleFavorite
                        )
                    }
                }
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.SpaceEvenly
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        DriveCoverBox(artworkModel, accentColor, sizeDp = 204)
                        DriveTitleBlock(trackTitle, trackArtist, isSpanish, isCompact = false)
                    }
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        DriveProgressSlider(
                            progress = progress,
                            displayPosMs = displayPosMs,
                            durMs = durMs,
                            accentColor = accentColor,
                            onScrubChange = { f ->
                                isScrubbing = true
                                scrubFrac = f
                                posMs = (f * durMs).toLong()
                            },
                            onScrubFinished = {
                                onSeekTo(scrubFrac)
                                isScrubbing = false
                            }
                        )
                        DriveTransportButtons(
                            isPlaying = isPlaying,
                            isFavorite = isFavorite,
                            isSpanish = isSpanish,
                            onPreviousTrack = onPreviousTrack,
                            onTogglePlay = onTogglePlay,
                            onNextTrack = onNextTrack,
                            onToggleFavorite = onToggleFavorite
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DriveCoverBox(artworkModel: String?, accentColor: Color, sizeDp: Int) {
    Box(
        modifier = Modifier
            .size(sizeDp.dp)
            .clip(ContinuousSquircle(26.dp))
            .background(Color(0xFF18181E))
            .border(1.5.dp, accentColor.copy(alpha = 0.45f), ContinuousSquircle(26.dp)),
        contentAlignment = Alignment.Center
    ) {
        if (!artworkModel.isNullOrBlank()) {
            AsyncImage(
                model = artworkModel,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Icon(Icons.Rounded.MusicNote, null, tint = accentColor, modifier = Modifier.size((sizeDp / 3).dp))
        }
    }
}

@Composable
private fun DriveTitleBlock(trackTitle: String, trackArtist: String, isSpanish: Boolean, isCompact: Boolean) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            text = trackTitle.ifBlank { if (isSpanish) "Sin reproducción" else "Nothing playing" },
            color = Color.White,
            fontFamily = FontFamily.SansSerif,
            fontSize = if (isCompact) 22.sp else 27.sp,
            fontWeight = FontWeight.ExtraBold,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = trackArtist.ifBlank { "IZEM Hi-Fi" },
            color = Color(0xFFB8BCC8),
            fontFamily = FontFamily.SansSerif,
            fontSize = if (isCompact) 15.sp else 18.sp,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun DriveProgressSlider(
    progress: Float,
    displayPosMs: Long,
    durMs: Long,
    accentColor: Color,
    onScrubChange: (Float) -> Unit,
    onScrubFinished: () -> Unit
) {
    Column(modifier = Modifier.fillMaxWidth()) {
        Slider(
            value = progress,
            onValueChange = onScrubChange,
            onValueChangeFinished = onScrubFinished,
            colors = SliderDefaults.colors(
                thumbColor = Color.White,
                activeTrackColor = accentColor,
                inactiveTrackColor = Color(0xFF2E2E38)
            )
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = displayPosMs.formatTime(),
                color = Color(0xFFD0D4DE),
                fontFamily = FontFamily.Monospace,
                fontSize = 14.5.sp,
                style = TextStyle(fontFeatureSettings = "tnum")
            )
            Text(
                text = durMs.formatTime(),
                color = Color(0xFFD0D4DE),
                fontFamily = FontFamily.Monospace,
                fontSize = 14.5.sp,
                style = TextStyle(fontFeatureSettings = "tnum")
            )
        }
    }
}

@Composable
private fun DriveTransportButtons(
    isPlaying: Boolean,
    isFavorite: Boolean,
    isSpanish: Boolean,
    onPreviousTrack: () -> Unit,
    onTogglePlay: () -> Unit,
    onNextTrack: () -> Unit,
    onToggleFavorite: () -> Unit
) {
    val context = LocalContext.current
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceEvenly,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(72.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF1E1E26))
                    .border(1.dp, Color(0xFF3A3A46), CircleShape)
                    .clickable {
                        IzemHaptics.tick(context)
                        onPreviousTrack()
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.SkipPrevious, "Previous", tint = Color.White, modifier = Modifier.size(38.dp))
            }

            Box(
                modifier = Modifier
                    .size(90.dp)
                    .clip(CircleShape)
                    .background(Color.White)
                    .clickable {
                        IzemHaptics.click(context)
                        onTogglePlay()
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                    contentDescription = if (isPlaying) "Pause" else "Play",
                    tint = Color(0xFF0A0A0C),
                    modifier = Modifier.size(48.dp)
                )
            }

            Box(
                modifier = Modifier
                    .size(72.dp)
                    .clip(CircleShape)
                    .background(Color(0xFF1E1E26))
                    .border(1.dp, Color(0xFF3A3A46), CircleShape)
                    .clickable {
                        IzemHaptics.tick(context)
                        onNextTrack()
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Rounded.SkipNext, "Next", tint = Color.White, modifier = Modifier.size(38.dp))
            }
        }

        Row(
            modifier = Modifier
                .height(52.dp)
                .clip(CircleShape)
                .background(if (isFavorite) Color(0xFF3B121E) else Color(0xFF1E1E26))
                .border(1.dp, if (isFavorite) Color(0xFFFF4D6D) else Color(0xFF3A3A46), CircleShape)
                .clickable {
                    IzemHaptics.click(context)
                    onToggleFavorite()
                }
                .padding(horizontal = 24.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                contentDescription = "Favorite",
                tint = if (isFavorite) Color(0xFFFF4D6D) else Color.White,
                modifier = Modifier.size(22.dp)
            )
            Text(
                text = if (isFavorite) {
                    if (isSpanish) "En favoritos" else "Favorited"
                } else {
                    if (isSpanish) "Favorito" else "Favorite"
                },
                color = Color.White,
                fontFamily = FontFamily.SansSerif,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold
            )
        }
    }
}
