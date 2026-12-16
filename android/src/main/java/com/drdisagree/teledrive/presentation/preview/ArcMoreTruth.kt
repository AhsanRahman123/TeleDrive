package com.drdisagree.teledrive.presentation.preview

import kotlin.math.roundToInt

/**
 * vc238 slice B item 10: the pure state-truth rules behind the Arc More
 * grid, shared by the video panel and the audio layout so a cell can
 * never highlight a state that is not actually in effect. Every rule
 * here is host-tested in ArcMoreTruthTest.
 */

/** AB repeat is only active with both points set and B after A. */
internal fun abRepeatActive(aMs: Long, bMs: Long): Boolean = aMs >= 0L && bMs > aMs

/**
 * vc241: where the AB watcher must seek at [positionMs] — back to A
 * once playback reaches B, null while inside the loop or disarmed.
 * One pure rule for the Arc in-player watcher and the parked guard,
 * so both fire on exactly the same condition.
 */
internal fun abRepeatSeekTarget(aMs: Long, bMs: Long, positionMs: Long): Long? =
    if (abRepeatActive(aMs, bMs) && positionMs >= bMs) aMs else null

/** Set B is only meaningful once A exists and playback has passed it. */
internal fun abSetBEnabled(aMs: Long, positionMs: Long): Boolean =
    aMs >= 0L && positionMs > aMs

/** Why Set B is unavailable, spoken in the panel instead of silence. */
internal fun abSetBHint(aMs: Long, positionMs: Long): String? = when {
    aMs < 0L -> "Set A first, then set B after it."
    positionMs <= aMs -> "B must be after A — play past A, then set B."
    else -> null
}

internal enum class ArcLoopMode { OFF, ALL, ONE }

/**
 * The one loop state. A dual repeatAll+repeatOne (reachable before vc238
 * through the queue sheet toggle) reads as ONE and the next cycle step
 * clears both — the dual state can never persist through a tap.
 */
internal fun arcLoopMode(repeatAll: Boolean, repeatOne: Boolean): ArcLoopMode = when {
    repeatOne -> ArcLoopMode.ONE
    repeatAll -> ArcLoopMode.ALL
    else -> ArcLoopMode.OFF
}

/** Loop cell cycle: off -> all -> one -> off. */
internal fun nextArcLoopMode(repeatAll: Boolean, repeatOne: Boolean): ArcLoopMode =
    when (arcLoopMode(repeatAll, repeatOne)) {
        ArcLoopMode.OFF -> ArcLoopMode.ALL
        ArcLoopMode.ALL -> ArcLoopMode.ONE
        ArcLoopMode.ONE -> ArcLoopMode.OFF
    }

/**
 * Queue-sheet repeat-all toggle: turning all on clears one, turning it
 * off leaves one untouched only when it was the sole state — the result
 * is never both.
 */
internal fun toggledRepeatAll(repeatAll: Boolean, repeatOne: Boolean): ArcLoopMode =
    if (repeatAll && !repeatOne) ArcLoopMode.OFF else ArcLoopMode.ALL

/** Shuffle can only do something with more than one queue item. */
internal fun arcShuffleCapable(queueSize: Int): Boolean = queueSize > 1

/**
 * Speed stepper: exact 0.1 grid, no float drift (1.1 + 0.1 + 0.1 must
 * read 1.3, not 1.3000001), clamped to the speed invariant.
 */
internal fun steppedArcSpeed(speed: Float, direction: Int): Float {
    if (direction == 0) return clampSpeed(speed)
    val tenths = (speed * 10f).roundToInt() + direction.coerceIn(-1, 1)
    return clampSpeed(tenths / 10f)
}

/**
 * Which timer radio is selected: the armed preset the user picked last
 * (remembered in the session), the end-of-track row, or Turn off. A
 * custom value selects no preset — the countdown text carries it.
 */
internal fun arcTimerPresetSelected(
    presetMinutes: Int,
    armedPresetMinutes: Int,
    deadlineMs: Long,
    endOfTrackSelected: Boolean
): Boolean = !endOfTrackSelected && deadlineMs > 0L && armedPresetMinutes == presetMinutes

/** Labels that must never appear: missing-by-design, no dead cell. */
internal val ARC_ABSENT_LABELS: List<String> = listOf(
    "Decoder",
    "Feedback",
    "Import subtitles",
    "Download subtitles",
    "Subtitle sync",
    "Audio sync",
    "Add to playlist",
    // vc239: removed from Arc video More; must not return.
    "Night Mode"
)
