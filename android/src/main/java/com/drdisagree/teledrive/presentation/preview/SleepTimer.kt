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
