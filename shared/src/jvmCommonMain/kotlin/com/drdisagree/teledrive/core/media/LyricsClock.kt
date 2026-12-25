package com.drdisagree.teledrive.core.media

import java.util.concurrent.atomic.AtomicLong

/**
 * vc265 speed standard (ytm-rs study §4, clean-room behaviour):
 * the lyric clock tracks AUDIBLE sound, not the player's raw
 * position. Player position samples arrive periodically; between
 * samples the clock extrapolates (capped), subtracts measured
 * output latency, eases toward truth, never runs backwards, and
 * snaps only when the error is large (a seek / track change the
 * caller did not announce via [reset]).
 *
 * Pure and deterministic: all times are caller-supplied monotonic
 * milliseconds, so host tests prove the arithmetic exactly. The
 * player UI feeds samples and reads [positionAt] per frame; when
 * hidden/backgrounded nothing reads it and nothing draws — the
 * background advance logic runs undrawn in the controller.
 */
class LyricsClock(
    /** Extrapolation cap between samples (study: 250 ms). */
    private val extrapolationCapMs: Long = 250L,
    /** Error beyond which the clock snaps instead of easing. */
    private val snapThresholdMs: Long = 250L
) {
    private var anchorPositionMs: Long = 0L
    private var anchorAtMs: Long = 0L
    private var playing: Boolean = false
    private var latencyMs: Long = 0L
    private var lastDisplayedMs: Long = 0L
    private var hasSample: Boolean = false

    /**
     * A fresh player position sample. [outputLatencyMs] is the
     * measured delay between the player's position and audible
     * sound (output buffer etc.); the audible position lags the
     * raw position by that much.
     */
    fun sample(
        positionMs: Long,
        sampledAtMs: Long,
        isPlaying: Boolean,
        outputLatencyMs: Long = 0L,
        /**
         * vc265 presentation lead (Metrolist study, clean-room):
         * frame scan-out latency, capped at 120 ms and scaled by
         * playback speed. The display position runs ahead by the
         * lead so the lit line lands on screen when it is heard.
         */
        presentationLeadMs: Long = 0L,
        playbackSpeed: Float = 1.0f
    ) {
        val lead = (presentationLeadMs.coerceIn(0L, MAX_PRESENTATION_LEAD_MS) *
            playbackSpeed).toLong()
        val audible = (positionMs - outputLatencyMs + lead).coerceAtLeast(0L)
        if (!hasSample) {
            anchorPositionMs = audible
            anchorAtMs = sampledAtMs
            lastDisplayedMs = audible
            hasSample = true
        } else {
            val predicted = extrapolatedAt(sampledAtMs)
            val error = audible - predicted
            when {
                // Large error: seek/track change — snap to truth.
                kotlin.math.abs(error) > snapThresholdMs -> {
                    anchorPositionMs = audible
                    anchorAtMs = sampledAtMs
                    lastDisplayedMs = audible
                }
                // Small error: ease — move the anchor only part of
                // the way, so the sweep never jumps or runs back.
                else -> {
                    anchorPositionMs = predicted + error / 2
                    anchorAtMs = sampledAtMs
                }
            }
        }
        playing = isPlaying
        latencyMs = outputLatencyMs
    }

    /** Announced seek / new track: the next sample is truth. */
    fun reset() {
        hasSample = false
        playing = false
        lastDisplayedMs = 0L
        anchorPositionMs = 0L
        anchorAtMs = 0L
    }

    private fun extrapolatedAt(nowMs: Long): Long {
        if (!playing) return anchorPositionMs
        val elapsed = (nowMs - anchorAtMs).coerceIn(0L, extrapolationCapMs)
        return anchorPositionMs + elapsed
    }

    /**
     * Audible position at [nowMs]: extrapolated (capped),
     * latency-corrected via the anchor, and never backwards from
     * the last displayed value except after a snap/reset.
     */
    fun positionAt(nowMs: Long): Long {
        if (!hasSample) return 0L
        val extrapolated = extrapolatedAt(nowMs)
        val displayed = maxOf(extrapolated, lastDisplayedMs)
        lastDisplayedMs = displayed
        return displayed
    }

    companion object {
        /** Presentation-lead cap (study: 120 ms). */
        const val MAX_PRESENTATION_LEAD_MS = 120L
    }
}

/**
 * vc265 generation counter: every new load/seek/identity bumps the
 * generation; work captured under an older generation is stale and
 * dropped by construction instead of racing the current one.
 */
class GenerationCounter {
    private val value = AtomicLong(0L)

    /** Start a new generation; returns its id. */
    fun next(): Long = value.incrementAndGet()

    fun current(): Long = value.get()

    fun isCurrent(generation: Long): Boolean = value.get() == generation
}
