package com.drdisagree.teledrive.presentation.preview

import kotlin.math.abs

/**
 * The playback-speed value path (design-system spec §6.4 / §9 Slice 10d).
 *
 * Pure, framework-free logic so the commit path can be exercised in a
 * scratch harness without Compose or Media3. Every speed-sheet control
 * (preset chip, −/+ stepper, slider-on-release, custom input) commits
 * through [SpeedCommitter], which is the ONE setter path: it writes the
 * session value and the player's playback speed together, clamped to
 * [MIN_SPEED]..[MAX_SPEED]. Nothing else in the sheet writes either one.
 */

/** The fixed preset list — the exact values the app has always offered. */
val PLAYER_SPEEDS: List<Float> = listOf(
    0.5f, 0.6f, 0.7f, 0.8f, 0.9f,
    1f, 1.15f, 1.2f, 1.25f, 1.3f, 1.4f, 1.5f, 1.75f,
    2f, 2.5f, 3f, 4f
)

/** Custom-input bounds (spec §6.4: 0.25–4.0). Also the global speed invariant. */
const val MIN_SPEED: Float = 0.25f
const val MAX_SPEED: Float = 4f

/** Clamp any candidate speed into the invariant range; never ≤ 0, never > 4. */
fun clampSpeed(value: Float): Float =
    if (value.isNaN()) 1f else value.coerceIn(MIN_SPEED, MAX_SPEED)

/** The preset entry nearest to [value] (slider release snaps here). Ties go to the lower entry. */
fun nearestListedSpeed(value: Float, speeds: List<Float> = PLAYER_SPEEDS): Float {
    var best = speeds.first()
    var bestDistance = abs(value - best)
    for (option in speeds.drop(1)) {
        val distance = abs(value - option)
        if (distance < bestDistance) {
            best = option
            bestDistance = distance
        }
    }
    return best
}

/**
 * The preset entry one step from [current] in [direction] (−1 / +1).
 * A custom (non-preset) current value steps to the nearest preset entry on
 * that side. At either end of the list the value stays where it is.
 */
fun steppedSpeed(current: Float, direction: Int, speeds: List<Float> = PLAYER_SPEEDS): Float {
    if (direction == 0) return clampSpeed(current)
    return if (direction < 0) {
        speeds.lastOrNull { it < current } ?: speeds.first()
    } else {
        speeds.firstOrNull { it > current } ?: speeds.last()
    }
}

/** Parse a custom-input value; null when the text is not a usable number. */
fun parseCustomSpeed(text: String): Float? =
    text.trim().toFloatOrNull()?.takeIf { it.isFinite() }

fun speedLabel(speed: Float): String =
    if (speed % 1f == 0f) "${speed.toInt()}x" else "${speed}x"

/**
 * The single speed commit path. [writeSession] and [writePlayer] are the
 * two sides of the postcondition `session.speed == player speed`; both are
 * written synchronously in [commit], so a committed speed is in effect
 * immediately (no restart, no track change).
 */
class SpeedCommitter(
    private val writeSession: (Float) -> Unit,
    private val writePlayer: (Float) -> Unit
) {
    fun commit(rawValue: Float): Float {
        val value = clampSpeed(rawValue)
        writeSession(value)
        writePlayer(value)
        return value
    }
}
