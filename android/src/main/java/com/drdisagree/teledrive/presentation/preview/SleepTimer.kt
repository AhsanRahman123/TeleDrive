package com.drdisagree.teledrive.presentation.preview

/**
 * vc191 Note 17 — sleep timer durations (pure, host-testable; mirrors the
 * Note 24 double-tap interval pattern in PlayerDoubleTap.kt: presets plus a
 * Custom free entry parsed by a pure function).
 *
 * The timer engine itself is deadline-based (PlayerSession holds an
 * absolute deadline; PlayerControls counts it down), so it already accepts
 * ANY duration — a custom value needs no engine change, only this parse
 * seam and the sheet row that uses it.
 */

/** Presets offered alongside Custom (the sheet's long-standing list). */
val SLEEP_TIMER_PRESET_MINUTES: List<Int> = listOf(15, 30, 45, 60, 90, 120)

/** Sane ceiling for a custom sleep timer: 24 hours. */
const val MAX_SLEEP_TIMER_MINUTES = 24 * 60

/**
 * Note 17 custom free entry: parses a user-typed minutes value.
 * Returns null for blank/non-numeric/zero/negative input and for anything
 * above the 24 h ceiling (caller shows an error); valid values are
 * 1..[MAX_SLEEP_TIMER_MINUTES].
 */
fun parseSleepTimerMinutes(text: String): Int? {
    val value = text.trim().toIntOrNull() ?: return null
    return value.takeIf { it in 1..MAX_SLEEP_TIMER_MINUTES }
}

/** Deadline for a timer of [minutes] started at [nowMillis]. */
fun sleepTimerDeadlineFor(nowMillis: Long, minutes: Int): Long =
    nowMillis + minutes * 60_000L

/**
 * vc200 Item 11: milliseconds left on a timer with deadline
 * [deadlineMillis] at [nowMillis], clamped at 0 — a passed deadline (or
 * the unset deadline 0) reads as no time left, never negative.
 */
fun sleepTimerRemainingMillis(deadlineMillis: Long, nowMillis: Long): Long =
    (deadlineMillis - nowMillis).coerceAtLeast(0L)

/**
 * vc241: the deadline has been reached. Wall-clock, exactly like the
 * in-player effects (an absolute deadline counted down with delay):
 * pausing playback does not stretch the timer, parked or not. The
 * unset deadline 0 is never due.
 */
fun sleepTimerDue(deadlineMillis: Long, nowMillis: Long): Boolean =
    deadlineMillis > 0L && nowMillis >= deadlineMillis

/**
 * vc200 Item 11: the live countdown text for [remainingMillis] —
 * `mm:ss` under an hour, `h:mm:ss` at an hour and beyond. A positive
 * sub-second remainder still reads `0:01` (the timer is armed until it
 * fires), so the display reaches `0:00` only at/past the deadline.
 * Pure and unit-tested; the composable ticks it once per second from
 * the deadline.
 */
fun formatSleepTimerRemaining(remainingMillis: Long): String {
    if (remainingMillis <= 0L) return "0:00"
    val totalSeconds = (remainingMillis + 999L) / 1_000L
    val hours = totalSeconds / 3_600L
    val minutes = (totalSeconds % 3_600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        "%d:%02d:%02d".format(hours, minutes, seconds)
    } else {
        "%02d:%02d".format(minutes, seconds)
    }
}
