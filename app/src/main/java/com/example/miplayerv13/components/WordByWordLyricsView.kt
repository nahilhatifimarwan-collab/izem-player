package com.example.miplayerv13.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.miplayerv13.LineLyric
import com.example.miplayerv13.utils.IzemHaptics

/**
 * Vista de letras interactiva sincronizada palabra por palabra (Apple Music / Spotify Style).
 * Soporta scroll automático por resortes, iluminación dinámica de palabras y salto táctil (tap-to-seek)
 * con respuesta háptica hábil.
 */
@Composable
fun WordByWordLyricsView(
    lyrics: List<LineLyric>,
    currentPlaybackTimeMs: Long = 0L,
    positionProvider: () -> Long = { currentPlaybackTimeMs },
    onSeekTo: (Long) -> Unit,
    modifier: Modifier = Modifier,
    activeColor: Color = Color.White,
    inactiveColor: Color = Color.White.copy(alpha = 0.35f),
    fontFamily: FontFamily = FontFamily.Default
) {
    val context = LocalContext.current
    val listState = rememberLazyListState()

    if (lyrics.isEmpty()) {
        Box(
            modifier = modifier.fillMaxSize(),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = "Sin letra sincronizada disponible",
                color = Color.White.copy(alpha = 0.5f),
                fontFamily = fontFamily,
                fontSize = 16.sp,
                fontWeight = FontWeight.Medium
            )
        }
        return
    }

    val currentPosProvider by rememberUpdatedState(positionProvider)
    val currentLineIndex by remember(lyrics) {
        derivedStateOf {
            val pos = currentPosProvider()
            val foundIndex = lyrics.indexOfFirst { pos in it.startTimeMs..it.endTimeMs }
            if (foundIndex != -1) foundIndex else lyrics.indexOfLast { pos >= it.endTimeMs }
        }
    }

    LaunchedEffect(currentLineIndex) {
        if (currentLineIndex >= 0 && !listState.isScrollInProgress) {
            listState.animateScrollToItem(
                index = (currentLineIndex - 2).coerceAtLeast(0)
            )
        }
    }

    LazyColumn(
        state = listState,
        modifier = modifier.fillMaxWidth(),
        contentPadding = PaddingValues(vertical = 120.dp, horizontal = 24.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        itemsIndexed(lyrics) { index, line ->
            val isCurrentLine = index == currentLineIndex
            val alpha by animateColorAsState(
                targetValue = if (isCurrentLine) activeColor else inactiveColor,
                animationSpec = tween(durationMillis = 200),
                label = "LineColor"
            )

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) {
                        IzemHaptics.click(context)
                        onSeekTo(line.startTimeMs)
                    }
                    .padding(vertical = 4.dp, horizontal = 6.dp)
            ) {
                if (isCurrentLine && line.isWordSynced) {
                    val posMs = currentPosProvider()
                    val text = buildAnnotatedString {
                        line.words.forEachIndexed { wIdx, wordInfo ->
                            val isWordPassed = posMs >= wordInfo.endTimeMs
                            val isWordActive = posMs in wordInfo.startTimeMs..wordInfo.endTimeMs
                            val wordColor = when {
                                isWordPassed -> activeColor
                                isWordActive -> {
                                    val spanDur = (wordInfo.endTimeMs - wordInfo.startTimeMs).coerceAtLeast(80L)
                                    val t = ((posMs - wordInfo.startTimeMs).toFloat() / spanDur)
                                        .coerceIn(0.30f, 1f)
                                    lerp(inactiveColor, activeColor, t)
                                }
                                else -> inactiveColor
                            }
                            withStyle(
                                style = SpanStyle(
                                    color = wordColor,
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 24.sp
                                )
                            ) {
                                append(wordInfo.word)
                            }
                            if (wIdx + 1 < line.words.size) append(" ")
                        }
                    }
                    Text(
                        text = text,
                        modifier = Modifier.fillMaxWidth(),
                        lineHeight = 34.sp,
                        fontFamily = fontFamily
                    )
                } else {
                    Text(
                        text = line.displayText,
                        color = if (isCurrentLine) activeColor else alpha,
                        fontWeight = if (isCurrentLine) FontWeight.Bold else FontWeight.Medium,
                        fontSize = if (isCurrentLine) 24.sp else 20.sp,
                        lineHeight = 34.sp,
                        fontFamily = fontFamily,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}
