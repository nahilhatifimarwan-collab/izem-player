package com.example.miplayerv13.components

import android.os.Build
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.structuralEqualityPolicy
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.ResolvedTextDirection
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

internal const val BITCHORD_UNSUNG_ALPHA = 0.45f
internal const val BITCHORD_INACTIVE_SCALE = 0.98f
internal const val BITCHORD_LYRIC_SETTLE_MS = 400
internal val BITCHORD_LYRIC_EASING = CubicBezierEasing(0.41f, 0f, 0.12f, 0.99f)
internal val BITCHORD_LINE_FALLOFF_ALPHA = floatArrayOf(1f, 0.74f, 0.60f, 0.48f, 0.40f, 0.34f)

private val WIPE_FEATHER = 30.dp
private val WORD_RISE = 2.dp
private val GLOW_RADIUS = 6.dp
private val GLOW_ROOM = 8.dp
private const val GROW_HEADROOM = 3f

private const val PHASE_BEFORE = 0
private const val PHASE_MOVING = 1
private const val PHASE_AFTER = 2

private const val RISE_MS = 700f
private const val RISE_MIN_MS = 250f
private const val LIFT_QUICK_MS = 150f
private const val LIFT_HELD_MS = 900f
private const val LIFT_FLOOR = 0.25f

private const val GROW_MAX_CHARS = 7
private const val GROW_MIN_SOLO_MS = 1_100L
private const val GROW_MIN_SHORT_MS = 1_360L
private const val GROW_SHORT_STEP_MS = 140L
private const val GROW_MIN_FOUR_MS = 1_050L
private const val GROW_MIN_LONG_MS = 900L
private const val GROW_MS_PER_CHAR = 200L

private const val GROW_DECAY_LONG_CHARS = 5
private const val GROW_DECAY_QUICK_MS = 1_200f
private const val GROW_DECAY_QUICK_FLOOR_MS = 800f
private const val GROW_DECAY_LONG = 0.4f
private const val GROW_DECAY_QUICK = 0.3f
private const val GROW_DECAY_QUICK_TINY = 0.1f
private const val GROW_DECAY_MAX = 0.7f

private const val GROW_STAGGER = 0.09f
private const val GROW_SPAN = 1.5f
private const val GROW_IN = 0.25f
private const val GROW_HOLD = 0.30f
private const val GROW_OUT = 0.75f
private const val GROW_REST = 1f
private const val GROW_RAMP_MIN_MS = 400f
private const val GROW_RAMP_MAX_MS = 3_000f
private const val GROW_BASE_SHORT = 0.05f
private const val GROW_BASE_LONG = 0.04f
private const val GROW_SCALE_RANGE = 0.08f
private const val GROW_SCALE_CEILING = 0.1f
private const val GROW_SCALE_TRIM = 0.98f
private const val GROW_SHIFT_EM = 25f / 34f
private const val GROW_BLOOM_FLOOR = 0.35f
private const val GROW_BLOOM_RANGE = 0.45f
private const val GROW_BLOOM_PACE_MS = 1_500f
private const val GROW_BLOOM_PACE_MAX = 1.1f
private const val GROW_BLOOM_SHORT = 0.85f
private const val GROW_BLOOM_LONG = 1.1f
private const val GROW_LIFT_PACE_MS = 2_000f
private const val GROW_LIFT_FLOOR = 0.3f

private fun smoothstep(fraction: Float): Float = fraction * fraction * (3f - 2f * fraction)

private fun Char.isBlockScript(): Boolean =
    this in '\u4E00'..'\u9FFF' ||
        this in '\u3040'..'\u309F' ||
        this in '\u30A0'..'\u30FF' ||
        this in '\uAC00'..'\uD7AF'

private fun Char.isJoinedScript(): Boolean = this in '\u0590'..'\u08FF'

private fun canWordGrow(text: String, startMs: Long, endMs: Long): Boolean {
    val length = text.length
    if (length == 0 || length > GROW_MAX_CHARS) return false
    if ('-' in text || text.any { it.isBlockScript() || it.isJoinedScript() }) return false
    val held = endMs - startMs
    return when {
        length == 1 -> held >= GROW_MIN_SOLO_MS
        length <= 3 -> held >= GROW_MIN_SHORT_MS + (length - 2) * GROW_SHORT_STEP_MS
        length == 4 -> held >= GROW_MIN_FOUR_MS
        else -> held >= GROW_MIN_LONG_MS && held >= length * GROW_MS_PER_CHAR
    }
}

private fun liftHeightForDuration(startMs: Long, endMs: Long): Float {
    val held = (endMs - startMs).toFloat()
    val through = ((held - LIFT_QUICK_MS) / (LIFT_HELD_MS - LIFT_QUICK_MS)).coerceIn(0f, 1f)
    return LIFT_FLOOR + (1f - LIFT_FLOOR) * smoothstep(through)
}

private fun decayRate(length: Int, heldMs: Float): Float {
    val long = length > GROW_DECAY_LONG_CHARS
    val quick = heldMs < GROW_DECAY_QUICK_MS
    if (!long && !quick) return 0f
    var strength = 0f
    if (long) {
        strength += minOf((length - GROW_DECAY_LONG_CHARS) / 5f, 1f) * GROW_DECAY_LONG
    }
    if (quick) {
        val short = maxOf(0f, 1f - (heldMs - GROW_DECAY_QUICK_FLOOR_MS) / 400f)
        strength += short * if (length > 3) GROW_DECAY_QUICK else GROW_DECAY_QUICK_TINY
    }
    return minOf(strength, GROW_DECAY_MAX)
}

class CharGrowth {
    var scale: Float = 1f
    var shift: Float = 0f
    var rise: Float = 0f
    var bloom: Float = 0f
}

data class BitChordWordSpan(
    val index: Int,
    val text: String,
    val range: IntRange,
    val startMs: Long,
    val endMs: Long
)

class BitChordGrowingWord(
    val index: Int,
    text: String,
    val startMs: Long,
    val endMs: Long
) {
    private val chars: Int = text.length
    private val scalePeak = FloatArray(chars)
    private val shiftPeak = FloatArray(chars)
    private val risePeak = FloatArray(chars)
    private val bloomPeak = FloatArray(chars)
    val restsAtMs: Long

    init {
        val held = (endMs - startMs).coerceAtLeast(1L).toFloat()
        val earned = ((held - GROW_RAMP_MIN_MS) / (GROW_RAMP_MAX_MS - GROW_RAMP_MIN_MS))
            .coerceIn(0f, 1f)
            .let { it * it * it }
        val decay = decayRate(chars, held)
        val bloomPace = minOf(GROW_BLOOM_PACE_MAX, held / GROW_BLOOM_PACE_MS)
        val bloomSpread = when {
            chars <= 3 -> GROW_BLOOM_SHORT
            chars >= 6 -> GROW_BLOOM_LONG
            else -> 1f
        }
        val base = if (chars <= 3) GROW_BASE_SHORT else GROW_BASE_LONG
        val liftPace = (held / GROW_LIFT_PACE_MS).coerceIn(GROW_LIFT_FLOOR, 1f)

        for (i in 0 until chars) {
            val place = if (chars > 1) i.toFloat() / (chars - 1) else 0f
            val reach = earned * (1f - place * decay)
            val s = 1f + base + reach * GROW_SCALE_RANGE
            scalePeak[i] = s * GROW_SCALE_TRIM
            bloomPeak[i] = (GROW_BLOOM_FLOOR + reach * GROW_BLOOM_RANGE) * bloomPace * bloomSpread
            risePeak[i] = ((s - 1f) / GROW_SCALE_CEILING) * liftPace
            val centre = (i + 0.5f) / chars
            shiftPeak[i] = (centre - 0.5f) * 2f * (s - 1f) * GROW_SHIFT_EM * GROW_SCALE_TRIM
        }
        val last = (chars - 1).coerceAtLeast(0) * GROW_STAGGER + GROW_SPAN
        restsAtMs = startMs + (held * last).toLong()
    }

    fun sampleInto(charIndex: Int, positionMs: Long, into: CharGrowth) {
        if (charIndex !in 0 until chars) {
            into.scale = 1f; into.shift = 0f; into.rise = 0f; into.bloom = 0f
            return
        }
        val span = (endMs - startMs).coerceAtLeast(1L).toFloat()
        val elapsed = positionMs - startMs - charIndex * span * GROW_STAGGER
        val phase = (elapsed / (span * GROW_SPAN)).coerceIn(0f, 1f)
        val peakScale = scalePeak[charIndex]
        when {
            phase < GROW_IN -> {
                val t = smoothstep(phase / GROW_IN)
                into.scale = 1f + (peakScale - 1f) * t
                into.shift = shiftPeak[charIndex] * t
                into.rise = risePeak[charIndex] * t
                into.bloom = bloomPeak[charIndex] * t
            }
            phase < GROW_HOLD -> {
                into.scale = peakScale
                into.shift = shiftPeak[charIndex]
                into.rise = risePeak[charIndex]
                into.bloom = bloomPeak[charIndex]
            }
            phase < GROW_OUT -> {
                val t = smoothstep((phase - GROW_HOLD) / (GROW_OUT - GROW_HOLD))
                into.scale = peakScale + (1f - peakScale) * t
                into.shift = shiftPeak[charIndex] * (1f - t)
                into.rise = risePeak[charIndex] + (GROW_REST - risePeak[charIndex]) * t
                into.bloom = bloomPeak[charIndex] * (1f - t)
            }
            else -> {
                into.scale = 1f
                into.shift = 0f
                into.rise = GROW_REST
                into.bloom = 0f
            }
        }
    }
}

data class BitChordLineMetrics(
    val text: String,
    val timeMs: Long,
    val endMs: Long,
    val animatesFromMs: Long,
    val animatesUntilMs: Long,
    val wordSpans: List<BitChordWordSpan>,
    val sweepRanges: List<IntRange>,
    val growingWords: List<BitChordGrowingWord>
) {
    fun isLifted(positionMs: Long): Boolean {
        val first = wordSpans.firstOrNull() ?: return false
        if (positionMs <= first.startMs) return false
        return positionMs < wordSpans.last().endMs + RISE_MS.toLong() || isGrowing(positionMs)
    }

    fun isGrowing(positionMs: Long): Boolean = growingWords.any {
        positionMs >= it.startMs && positionMs <= it.restsAtMs
    }

    fun growingAt(index: Int): BitChordGrowingWord? =
        growingWords.firstOrNull { it.index == index }

    fun wordFall(index: Int, positionMs: Long): Float {
        val span = wordSpans.getOrNull(index) ?: return 0f
        val falling = (1f - (positionMs - span.endMs) / RISE_MS).coerceIn(0f, 1f)
        return liftHeightForDuration(span.startMs, span.endMs) * smoothstep(falling)
    }
}

fun buildBitChordLineMetrics(line: LyricLine): BitChordLineMetrics {
    val cleanWords = line.words.mapNotNull { w ->
        val trimmed = w.text.trim()
        if (trimmed.isEmpty()) null else LyricWord(trimmed, w.startMs, maxOf(w.startMs, w.endMs))
    }

    // Attempt sequential alignment inside line.rawText; fall back to space-joined words if misaligned
    var displayText = line.rawText.trim()
    val spans = mutableListOf<BitChordWordSpan>()
    var searchOffset = 0
    var matchedAll = displayText.isNotEmpty() && cleanWords.isNotEmpty()

    if (matchedAll) {
        cleanWords.forEachIndexed { idx, w ->
            val foundAt = displayText.indexOf(w.text, searchOffset)
            if (foundAt < 0) {
                matchedAll = false
                return@forEachIndexed
            }
            val end = foundAt + w.text.length
            spans += BitChordWordSpan(idx, w.text, foundAt until end, w.startMs, w.endMs)
            searchOffset = end
        }
    }

    if (!matchedAll && cleanWords.isNotEmpty()) {
        spans.clear()
        val sb = StringBuilder()
        cleanWords.forEachIndexed { idx, w ->
            if (idx > 0) sb.append(' ')
            val start = sb.length
            sb.append(w.text)
            val end = sb.length
            spans += BitChordWordSpan(idx, w.text, start until end, w.startMs, w.endMs)
        }
        displayText = sb.toString()
    }

    val startTimeMs = minOf(line.startMs.coerceAtLeast(0L), spans.firstOrNull()?.startMs ?: line.startMs.coerceAtLeast(0L))
    val endTimeMs = maxOf(line.endMs, spans.lastOrNull()?.endMs ?: line.endMs)
    val growing = spans.mapNotNull { span ->
        if (canWordGrow(span.text, span.startMs, span.endMs)) {
            BitChordGrowingWord(span.index, span.text, span.startMs, span.endMs)
        } else null
    }
    val settledMs = spans.lastOrNull()?.let { it.endMs + RISE_MS.toLong() } ?: endTimeMs
    val grownMs = growing.maxOfOrNull { it.restsAtMs } ?: Long.MIN_VALUE

    return BitChordLineMetrics(
        text = displayText,
        timeMs = line.startMs.coerceAtLeast(0L),
        endMs = endTimeMs,
        animatesFromMs = startTimeMs,
        animatesUntilMs = maxOf(endTimeMs, settledMs, grownMs),
        wordSpans = spans,
        sweepRanges = spans.map { it.range },
        growingWords = growing
    )
}

fun computeRevealedChars(metrics: BitChordLineMetrics, positionMs: Long): Float {
    val spans = metrics.wordSpans
    if (spans.isEmpty()) {
        return if (positionMs >= metrics.timeMs) metrics.text.length.toFloat() else 0f
    }
    spans.forEachIndexed { idx, span ->
        if (positionMs < span.startMs) return span.range.first.toFloat()
        if (positionMs < span.endMs) {
            val dur = (span.endMs - span.startMs).coerceAtLeast(1L)
            val through = (positionMs - span.startMs).toFloat() / dur
            return span.range.first + through * (span.range.last + 1 - span.range.first)
        }
        val next = spans.getOrNull(idx + 1)
        if (next != null && positionMs < next.startMs) {
            val end = span.range.last + 1
            val gapStart = next.range.first
            val pause = (next.startMs - span.endMs).coerceAtLeast(1L)
            val through = (positionMs - span.endMs).toFloat() / pause
            return end + through * (gapStart - end).coerceAtLeast(0)
        }
    }
    return metrics.text.length.toFloat()
}

fun computeWordLift(span: BitChordWordSpan, positionMs: Long): Float {
    val riseMs = (span.endMs - span.startMs).toFloat().coerceIn(RISE_MIN_MS, RISE_MS)
    val rising = ((positionMs - span.startMs) / riseMs).coerceIn(0f, 1f)
    val falling = (1f - (positionMs - span.endMs) / RISE_MS).coerceIn(0f, 1f)
    return liftHeightForDuration(span.startMs, span.endMs) * smoothstep(minOf(rising, falling))
}

/**
 * Renderizado palabra a palabra exacto al estilo BitChord:
 * - Copia atenuada (0.45f) debajo + copia iluminada encima barrida con frente difuminado de 30.dp.
 * - Cada palabra activa se eleva suavemente 2.dp con smoothstep cúbico.
 * - Las palabras sostenidas animan carácter a carácter (swell + apertura + halo en API 31+).
 * - Aislado por `phase`: las líneas que no están cantándose no leen el reloj ni invalidan el árbol.
 */
@Composable
fun BitChordSweptLyricLine(
    line: LyricLine,
    positionProvider: () -> Long,
    style: TextStyle,
    litColor: Color,
    dimAlpha: Float = BITCHORD_UNSUNG_ALPHA,
    glowAlpha: Float = 0.58f,
    reduceMotion: Boolean = false,
    modifier: Modifier = Modifier
) {
    val metrics = remember(line) { buildBitChordLineMetrics(line) }
    var layout by remember(metrics) { mutableStateOf<TextLayoutResult?>(null) }
    val growth = remember { CharGrowth() }

    val phase = remember(metrics) {
        derivedStateOf(structuralEqualityPolicy()) {
            val now = positionProvider()
            when {
                now < metrics.animatesFromMs -> PHASE_BEFORE
                now > metrics.animatesUntilMs -> PHASE_AFTER
                else -> PHASE_MOVING
            }
        }
    }

    val drawnAt: () -> Long = {
        when (phase.value) {
            PHASE_MOVING -> positionProvider()
            PHASE_BEFORE -> metrics.animatesFromMs - 1L
            else -> metrics.animatesUntilMs + 1L
        }
    }

    val feather = phase.value == PHASE_MOVING && !reduceMotion
    val room = Modifier.padding(vertical = GLOW_ROOM / 2f)

    val riseAgainst: (Modifier) -> Modifier = { inner ->
        if (reduceMotion || metrics.wordSpans.isEmpty()) {
            inner
        } else {
            Modifier
                .drawWithContent {
                    val measured = layout
                    if (measured == null) {
                        drawContent()
                    } else {
                        riseWith(
                            layout = measured,
                            metrics = metrics,
                            positionMs = drawnAt(),
                            verticalInset = (GLOW_ROOM / 2f).toPx(),
                            peak = WORD_RISE.toPx(),
                            growth = growth
                        )
                    }
                }
                .then(inner)
        }
    }

    val sweep = Modifier.drawWithContent {
        val pos = drawnAt()
        when {
            pos >= metrics.endMs -> drawContent()
            pos <= metrics.timeMs -> Unit
            else -> layout?.let {
                sweepTo(
                    layout = it,
                    revealedChars = computeRevealedChars(metrics, pos),
                    spans = metrics.sweepRanges,
                    feather = feather,
                    verticalInset = (GLOW_ROOM / 2f).toPx()
                )
            }
        }
    }

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Text(
            text = metrics.text,
            style = style,
            color = litColor.copy(alpha = dimAlpha),
            onTextLayout = { layout = it },
            modifier = riseAgainst(room)
        )

        if (glowAlpha > 0.01f && !reduceMotion && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && phase.value == PHASE_MOVING) {
            Text(
                text = metrics.text,
                style = style,
                color = litColor,
                modifier = Modifier
                    .graphicsLayer { alpha = glowAlpha }
                    .blur(GLOW_RADIUS, BlurredEdgeTreatment.Unbounded)
                    .then(room)
                    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                    .drawWithContent {
                        val measured = layout ?: return@drawWithContent
                        glowGrown(
                            layout = measured,
                            metrics = metrics,
                            positionMs = drawnAt(),
                            verticalInset = (GLOW_ROOM / 2f).toPx(),
                            peak = WORD_RISE.toPx(),
                            growth = growth
                        )
                    }
            )
        }

        Text(
            text = metrics.text,
            style = style,
            color = litColor,
            modifier = riseAgainst(
                Modifier
                    .graphicsLayer {
                        compositingStrategy = if (feather) {
                            CompositingStrategy.Offscreen
                        } else {
                            CompositingStrategy.Auto
                        }
                    }
                    .then(room)
                    .then(sweep)
            )
        )
    }
}

private inline fun ContentDrawScope.clipShiftedDown(
    left: Float,
    top: Float,
    right: Float,
    bottom: Float,
    dy: Float,
    crossinline block: ContentDrawScope.() -> Unit
) {
    clipRect(left = left, top = top, right = right, bottom = bottom + dy) {
        translate(top = dy) {
            this@clipShiftedDown.block()
        }
    }
}

private fun ContentDrawScope.sliceRisen(
    from: Float,
    top: Float,
    to: Float,
    bottom: Float,
    dy: Float
) {
    if (to <= from) return
    clipShiftedDown(left = from, top = top, right = to, bottom = bottom, dy = dy) {
        this@sliceRisen.drawContent()
    }
}

private fun ContentDrawScope.glowGrown(
    layout: TextLayoutResult,
    metrics: BitChordLineMetrics,
    positionMs: Long,
    verticalInset: Float,
    peak: Float,
    growth: CharGrowth
) {
    if (!metrics.isGrowing(positionMs)) return
    val em = layout.layoutInput.style.fontSize.toPx()
    val length = layout.layoutInput.text.length
    for (word in metrics.growingWords) {
        if (positionMs < word.startMs || positionMs > word.restsAtMs) continue
        val span = metrics.wordSpans[word.index].range
        val fall = metrics.wordFall(word.index, positionMs)
        for (char in span.first..minOf(span.last, length - 1)) {
            word.sampleInto(char - span.first, positionMs, growth)
            if (growth.bloom <= 0.01f) continue
            val visualLine = layout.getLineForOffset(char)
            val from = layout.xOn(char, visualLine, 0f)
            val to = layout.xOn(char + 1, visualLine, 0f)
            if (to <= from) continue
            val dx = growth.shift * em
            val dy = -growth.rise * peak * fall
            val rowTop = layout.getLineTop(visualLine) + verticalInset
            val bottom = layout.getLineBottom(visualLine) + verticalInset
            val overhang = (to - from) * (growth.scale - 1f) / 2f
            clipRect(
                left = from - overhang + dx,
                top = rowTop - peak * GROW_HEADROOM,
                right = to + overhang + dx,
                bottom = bottom
            ) {
                translate(left = dx, top = dy) {
                    scale(
                        growth.scale,
                        growth.scale,
                        Offset((from + to) / 2f, (rowTop + bottom) / 2f)
                    ) {
                        this@glowGrown.drawContent()
                    }
                }
                drawRect(
                    color = Color.White.copy(alpha = growth.bloom),
                    blendMode = BlendMode.DstIn
                )
            }
        }
    }
}

private fun ContentDrawScope.riseWith(
    layout: TextLayoutResult,
    metrics: BitChordLineMetrics,
    positionMs: Long,
    verticalInset: Float,
    peak: Float,
    growth: CharGrowth
) {
    if (!metrics.isLifted(positionMs)) {
        drawContent()
        return
    }
    val em = layout.layoutInput.style.fontSize.toPx()
    for (visualLine in 0 until layout.lineCount) {
        val lineStart = layout.getLineStart(visualLine)
        val lineEnd = layout.getLineEnd(visualLine, visibleEnd = true)
        val top = layout.getLineTop(visualLine) + verticalInset
        val bottom = layout.getLineBottom(visualLine) + verticalInset
        var at = lineStart
        var edge = layout.getLineLeft(visualLine)
        for (spanInfo in metrics.wordSpans) {
            val span = spanInfo.range
            val start = maxOf(span.first, lineStart)
            val end = minOf(span.last + 1, lineEnd)
            if (start >= end) continue
            val held = metrics.growingAt(spanInfo.index)?.takeIf { positionMs in it.startMs..it.restsAtMs }
            val lift = computeWordLift(spanInfo, positionMs)
            if (held == null && lift <= 0.01f) continue
            val from = layout.xOn(start, visualLine, 0f)
            val to = layout.xOn(end, visualLine, 0f)
            if (to <= from) continue
            if (start > at) sliceRisen(edge, top, from, bottom, 0f)
            if (held != null) {
                growEach(
                    layout = layout,
                    word = held,
                    metrics = metrics,
                    positionMs = positionMs,
                    visualLine = visualLine,
                    start = start,
                    end = end,
                    top = top,
                    bottom = bottom,
                    peak = peak,
                    em = em,
                    growth = growth
                )
            } else {
                sliceRisen(from, top - peak, to, bottom, -lift * peak)
            }
            at = end
            edge = to
        }
        if (at < lineEnd) {
            sliceRisen(edge, top, layout.getLineRight(visualLine), bottom, 0f)
        }
    }
}

private fun ContentDrawScope.growEach(
    layout: TextLayoutResult,
    word: BitChordGrowingWord,
    metrics: BitChordLineMetrics,
    positionMs: Long,
    visualLine: Int,
    start: Int,
    end: Int,
    top: Float,
    bottom: Float,
    peak: Float,
    em: Float,
    growth: CharGrowth
) {
    val fall = metrics.wordFall(word.index, positionMs)
    val first = metrics.wordSpans[word.index].range.first
    val ceiling = top - peak * GROW_HEADROOM
    val middle = (top + bottom) / 2f
    for (char in start until end) {
        word.sampleInto(char - first, positionMs, growth)
        val from = layout.xOn(char, visualLine, 0f)
        val to = layout.xOn(char + 1, visualLine, 0f)
        if (to <= from) continue
        val dx = growth.shift * em
        val dy = -growth.rise * peak * fall
        val overhang = (to - from) * (growth.scale - 1f) / 2f
        clipShiftedDown(
            left = from - overhang + dx,
            top = ceiling,
            right = to + overhang + dx,
            bottom = bottom,
            dy = dy
        ) {
            translate(left = dx) {
                scale(growth.scale, growth.scale, Offset((from + to) / 2f, middle)) {
                    this@growEach.drawContent()
                }
            }
        }
    }
}

private fun TextLayoutResult.xOn(offset: Int, visualLine: Int, inset: Float): Float {
    val lineStart = getLineStart(visualLine)
    val lineEndVisible = getLineEnd(visualLine, visibleEnd = true)
    val lineLeft = getLineLeft(visualLine) + inset
    val lineRight = getLineRight(visualLine) + inset
    val textLen = layoutInput.text.length
    val rtl = if (textLen == 0) false else {
        getParagraphDirection(lineStart.coerceIn(0, textLen - 1)) == ResolvedTextDirection.Rtl
    }
    return when {
        offset <= lineStart -> if (rtl) lineRight else lineLeft
        offset >= lineEndVisible -> if (rtl) lineLeft else lineRight
        else -> (getHorizontalPosition(offset, usePrimaryDirection = true) + inset)
            .coerceIn(lineLeft, lineRight)
    }
}

private fun horizontalAt(
    layout: TextLayoutResult,
    chars: Float,
    visualLine: Int,
    spans: List<IntRange>
): Float {
    val lineStart = layout.getLineStart(visualLine)
    val lineEndVisible = layout.getLineEnd(visualLine, visibleEnd = true)
    val lineEndAll = layout.getLineEnd(visualLine, visibleEnd = false)
    val word = spans.firstOrNull { chars >= it.first && chars < it.last + 1 }
    if (word != null && word.first >= lineStart && word.last + 1 <= lineEndVisible) {
        val from = layout.xOn(word.first, visualLine, 0f)
        val to = layout.xOn(word.last + 1, visualLine, 0f)
        return from + (to - from) * (chars - word.first) / (word.last + 1 - word.first)
    }
    val index = chars.toInt().coerceIn(lineStart, lineEndAll)
    val here = layout.xOn(index, visualLine, 0f)
    val rawNext = index + 1
    val textLen = layout.layoutInput.text.length
    val spills = textLen > 0 && layout.getLineForOffset(rawNext.coerceIn(0, textLen)) != visualLine
    val next = if (spills) {
        if (rawNext > lineEndVisible && textLen > 0) {
            val rtl = layout.getParagraphDirection(
                lineStart.coerceIn(0, textLen - 1)
            ) == ResolvedTextDirection.Rtl
            if (rtl) layout.getLineLeft(visualLine) else layout.getLineRight(visualLine)
        } else {
            layout.xOn(rawNext.coerceAtMost(lineEndVisible), visualLine, 0f)
        }
    } else {
        layout.xOn(rawNext, visualLine, 0f)
    }
    return here + (next - here) * (chars - index)
}

private fun ContentDrawScope.sweepTo(
    layout: TextLayoutResult,
    revealedChars: Float,
    spans: List<IntRange>,
    feather: Boolean,
    verticalInset: Float
) {
    if (revealedChars <= 0f) return
    val textLen = layout.layoutInput.text.length
    if (revealedChars >= textLen) {
        drawContent()
        return
    }
    val offset = layout.getLineStart(0).coerceIn(0, (textLen - 1).coerceAtLeast(0))
    val rtl = textLen > 0 && layout.getParagraphDirection(offset) == ResolvedTextDirection.Rtl

    for (visualLine in 0 until layout.lineCount) {
        val lineStart = layout.getLineStart(visualLine)
        val lineEndAll = layout.getLineEnd(visualLine, visibleEnd = false)
        if (revealedChars <= lineStart) return

        val cut = revealedChars < lineEndAll
        val charPos = if (cut) {
            horizontalAt(layout, revealedChars, visualLine, spans)
        } else {
            if (rtl) layout.getLineLeft(visualLine) else layout.getLineRight(visualLine)
        }

        val lineLeft = layout.getLineLeft(visualLine)
        val lineRight = layout.getLineRight(visualLine)
        val safeCharPos = charPos.coerceIn(lineLeft, lineRight)

        val featherPx = if (feather && cut) {
            minOf(
                WIPE_FEATHER.toPx(),
                if (rtl) lineRight - safeCharPos else safeCharPos - lineLeft
            )
        } else 0f
        val lead = if (rtl) {
            (safeCharPos - featherPx).coerceAtLeast(lineLeft)
        } else {
            (safeCharPos + featherPx).coerceAtMost(lineRight)
        }

        val (clipLeft, clipRight) = if (rtl) lead to lineRight else lineLeft to lead
        if (clipLeft >= clipRight) continue

        val top = layout.getLineTop(visualLine) + verticalInset
        val bottom = layout.getLineBottom(visualLine) + verticalInset
        clipRect(left = clipLeft, top = top, right = clipRight, bottom = bottom) {
            this@sweepTo.drawContent()
        }

        if (featherPx < 0.5f) continue

        clipRect(top = top, bottom = bottom) {
            drawRect(
                brush = Brush.horizontalGradient(
                    0f to Color.White,
                    1f to Color.Transparent,
                    startX = safeCharPos,
                    endX = if (rtl) safeCharPos - featherPx else safeCharPos + featherPx
                ),
                blendMode = BlendMode.DstIn
            )
        }
    }
}
