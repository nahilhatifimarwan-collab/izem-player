package com.example.miplayerv13.audio

import kotlin.math.abs

/**
 * Pure Kotlin AutoMix planner modeled after BitChord-1.12's `MixPlanner.kt`.
 * Decides the real DJ transition style, folded tempo-match rate, cue-in offset,
 * and last-quarter trigger point from two tracks' acoustic analysis.
 */
data class IzemAutoMixPlan(
    val style: DjTransitionStyle,
    val tempoMatchRate: Double,
    val beatMatched: Boolean,
    val cueInMs: Long,
    val mixOutTriggerMs: Long,
    val overlapMs: Long
)

object IzemAutoMixPlanner {

    const val MAX_SLOW_DOWN = 0.10
    const val MAX_SPEED_UP = 0.25
    const val CLOSE_TEMPO_DIFF = 0.08
    const val LAST_PART_SHARE = 0.75

    /** Folds half/double time (`raw`, `raw/2`, `raw*2`) to keep stretch closest to `1.0`. */
    fun foldTempoRate(outBpm: Float, inBpm: Float): Double {
        if (outBpm <= 0f || inBpm <= 0f) return 1.0
        val raw = outBpm.toDouble() / inBpm.toDouble()
        return listOf(raw, raw / 2.0, raw * 2.0).minByOrNull { abs(it - 1.0) } ?: 1.0
    }

    /** BitChord stretch guard: incoming track slowed at most 10%, sped up at most 25%. */
    fun stretchAllowed(rate: Double): Boolean =
        if (rate >= 1.0) (rate - 1.0) <= MAX_SPEED_UP else (1.0 - rate) <= MAX_SLOW_DOWN

    fun planMix(
        outAnalysis: DjTrackAnalysis?,
        inAnalysis: DjTrackAnalysis?,
        requestedStyle: DjTransitionStyle,
        outgoingDurationMs: Long,
        maxOverlapMs: Long = 8_000L
    ): IzemAutoMixPlan {
        val safeDur = outgoingDurationMs.coerceAtLeast(0L)
        val clampedOverlap = maxOverlapMs.coerceIn(1_500L, 12_000L)
        val cueInMs = (inAnalysis?.cueInMs ?: 0L).coerceIn(0L, 15_000L)

        val outBpm = outAnalysis?.bpm ?: 0f
        val inBpm = inAnalysis?.bpm ?: 0f
        val hasBpmPair = outBpm >= 50f && inBpm >= 50f
        val foldedRate = if (hasBpmPair) foldTempoRate(outBpm, inBpm) else 1.0
        val canBeatMatch = hasBpmPair && stretchAllowed(foldedRate)
        val tempoDiff = abs(foldedRate - 1.0)

        val energyDrop = if (outAnalysis != null && inAnalysis != null) {
            abs(outAnalysis.energyDb - inAnalysis.energyDb)
        } else 0f

        val chosenStyle = when {
            requestedStyle != DjTransitionStyle.AUTO -> requestedStyle
            energyDrop >= 7f && outAnalysis != null && inAnalysis != null -> DjTransitionStyle.ECHO_OUT
            hasBpmPair && tempoDiff <= CLOSE_TEMPO_DIFF -> DjTransitionStyle.BASS_SWAP
            canBeatMatch -> DjTransitionStyle.FILTER_SWEEP
            hasBpmPair -> DjTransitionStyle.ECHO_OUT
            else -> DjTransitionStyle.EQUAL_POWER
        }

        val overlapMs = when (chosenStyle) {
            DjTransitionStyle.BASS_SWAP -> clampedOverlap.coerceIn(5_000L, 12_000L)
            DjTransitionStyle.FILTER_SWEEP -> clampedOverlap.coerceIn(4_500L, 10_000L)
            DjTransitionStyle.ECHO_OUT -> clampedOverlap.coerceIn(3_000L, 6_500L)
            DjTransitionStyle.EQUAL_POWER -> clampedOverlap.coerceIn(2_500L, 8_000L)
            DjTransitionStyle.OFF -> 0L
            DjTransitionStyle.AUTO -> clampedOverlap
        }

        val effectiveEnd = (outAnalysis?.fadeOutEndMs?.takeIf { it > 0L && it <= safeDur } ?: safeDur)
        val earliestAllowed = (safeDur * LAST_PART_SHARE).toLong()
        val triggerMs = if (safeDur > 0L) {
            (effectiveEnd - overlapMs).coerceIn(earliestAllowed, safeDur)
        } else 0L

        return IzemAutoMixPlan(
            style = chosenStyle,
            tempoMatchRate = if (canBeatMatch) foldedRate else 1.0,
            beatMatched = canBeatMatch,
            cueInMs = cueInMs,
            mixOutTriggerMs = triggerMs,
            overlapMs = overlapMs
        )
    }
}
