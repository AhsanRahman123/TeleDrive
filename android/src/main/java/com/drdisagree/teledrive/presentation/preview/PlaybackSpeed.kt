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

/**
 * Parse a custom-input value; null when the text is not a usable number
 * OR is outside [MIN_SPEED]..[MAX_SPEED] (vc238 item 10: out-of-range
 * input is an error the sheet shows, never a silent clamp to a speed
 * the user did not type).
 */
fun parseCustomSpeed(text: String): Float? =
    text.trim().toFloatOrNull()?.takeIf { it.isFinite() && it in MIN_SPEED..MAX_SPEED }

fun speedLabel(speed: Float): String =
    if (speed % 1f == 0f) "${speed.toInt()}x" else "${speed}x"

/**
 * Outcome of one speed commit: what was asked, what the player actually
 * reports afterwards, and whether they agree. vc235 item 5: a commit that
 * cannot reach the player must say so — the label may never show a speed
 * that is not playing.
 */
data class SpeedCommitResult(
    val requested: Float,
    val actual: Float,
    val applied: Boolean
)

/**
 * The single speed commit path. [writeSession] and [writePlayer] are the
 * two sides of the postcondition `session.speed == player speed`;
 * [writePlayer] writes to the CURRENT player instance (resolved by the
 * caller at commit time, never a captured stale one) and returns the
 * player's read-back speed. The commit is verified against that
 * read-back: on mismatch it retries once, then reverts the session to
 * the speed actually playing and reports [SpeedCommitResult.applied]
 * false instead of silently showing a speed that is not playing.
 * [log] receives one line per commit (requested -> actual) for the
 * exported app log.
 */
class SpeedCommitter(
    private val writeSession: (Float) -> Unit,
    private val writePlayer: (Float) -> Float,
    private val log: (String) -> Unit = {}
) {
    fun commit(rawValue: Float): SpeedCommitResult {
        val value = clampSpeed(rawValue)
        writeSession(value)
        var actual = writePlayer(value)
        if (!speedsAgree(value, actual)) {
            // One retry: a player mid-rebuild can drop the first write.
            actual = writePlayer(value)
        }
        val applied = speedsAgree(value, actual)
        if (!applied) {
            // Truthful display: the session goes back to what is playing.
            writeSession(clampSpeed(actual))
        }
        log(
            "speed commit requested=${speedLabel(value)} actual=${speedLabel(actual)} " +
                "applied=$applied"
        )
        return SpeedCommitResult(requested = value, actual = actual, applied = applied)
    }
}

/** Float-tolerant speed equality (playbackParameters round-trips). */
fun speedsAgree(first: Float, second: Float): Boolean = abs(first - second) < 0.001f
