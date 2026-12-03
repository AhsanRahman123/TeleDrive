package com.drdisagree.teledrive.presentation.preview

/**
 * vc189 Notes 24+25 — pure double-tap logic (no Android/Compose deps, host-testable).
 *
 * Zone geometry (Note 25, CALCULATED, binding):
 * fractions of width, rotation-invariant (same in portrait and landscape):
 * centre = middle 40% (x fraction 0.30–0.70), sides 30% each.
 * Rationale: at the itel S23 width (~360dp portrait) centre = 144dp
 * (blind-hittable, way above the 48dp minimum), sides = 108dp each;
 * thumb tap scatter is ~±5% of width, so a centre tap lands ≥25 points
 * from either boundary and a side tap ≥20 points from the centre
 * boundary — misclassification needs a >20-point placement error.
 * Equal thirds were rejected: a 120dp centre with boundaries at
 * 33%/67% puts habitual centre-screen taps within scatter of a seek
 * boundary, and a wrong seek is costlier than a wrong pause.
 */
enum class DoubleTapZone { LEFT, CENTRE, RIGHT }

const val DOUBLE_TAP_CENTRE_START = 0.30
const val DOUBLE_TAP_CENTRE_END = 0.70

/** Zone for a tap at horizontal fraction [xFraction] of the width (clamped to 0..1). */
fun doubleTapZone(xFraction: Double): DoubleTapZone {
    val x = xFraction.coerceIn(0.0, 1.0)
    return when {
        x < DOUBLE_TAP_CENTRE_START -> DoubleTapZone.LEFT
        x <= DOUBLE_TAP_CENTRE_END -> DoubleTapZone.CENTRE
        else -> DoubleTapZone.RIGHT
    }
}

/** Note 24: any value from 1s upward, no preset ceiling. Stored values are sanitised to >=1. */
fun sanitizeDoubleTapSeekSeconds(seconds: Int): Int = seconds.coerceAtLeast(1)

/**
 * vc203 Note 12 addendum: the number the on-screen rewind /
 * fast-forward transport buttons DISPLAY. It is the set interval
 * itself — 5 shows "5", 10 shows "10", a custom value shows that
 * value — never a baked-in "10" (the old buttons used the static
 * Replay10 / Forward10 glyphs and a fixed 10_000 ms step while the
 * setting said 5). The label and the jump come from the same
 * sanitised value, so what the button shows is what it does.
 */
fun seekStepLabel(seconds: Int): String = sanitizeDoubleTapSeekSeconds(seconds).toString()

/** vc203 Note 12 addendum: the transport buttons' jump, from the same set interval. */
fun seekStepMillis(seconds: Int): Long = sanitizeDoubleTapSeekSeconds(seconds).toLong() * 1_000L

/**
 * Note 24 custom free entry: parses a user-typed seconds value.
 * Returns null for blank/non-numeric/zero/negative input (caller shows an error);
 * valid values are >= 1 with no upper ceiling.
 */
fun parseDoubleTapSeekSeconds(text: String): Int? {
    val value = text.trim().toIntOrNull() ?: return null
    return value.takeIf { it >= 1 }
}

/** Presets offered alongside Custom (Note 24: MUST include 5s and 10s). */
val DOUBLE_TAP_SEEK_PRESETS: List<Int> = listOf(5, 10)

const val DEFAULT_DOUBLE_TAP_SEEK_SECONDS = 10
