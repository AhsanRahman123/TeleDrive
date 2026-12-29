package com.drdisagree.teledrive.presentation.preview

import com.drdisagree.teledrive.presentation.common.Formatters
import kotlin.math.abs

/**
 * vc263 mini seek: pure mapping behind the mini bar's and the
 * floating video window's seek row. The contract mirrors the full
 * players exactly — Arc audio's fraction slider (value = scrub or
 * live position over duration, disabled while duration is
 * unknown) with the stock/Arc-video PendingScrub commit: tap =
 * change + finish in one frame = one seek at the tapped fraction;
 * drag = thumb/label follow the finger, one seek on release.
 * Seeks go through the parked player's existing seekToMs seam
 * only; no loading/streaming path is touched.
 */

/** ExoPlayer's unknown duration (C.TIME_UNSET) and the parked
 * default (-1) both normalise to 0 = unknown, never a fake total. */
internal fun miniSeekDurationMs(rawDurationMs: Long): Long =
    if (rawDurationMs > 0L) rawDurationMs else 0L

internal fun miniSeekEnabled(durationMs: Long): Boolean =
    durationMs > 0L

internal fun miniSeekFraction(positionMs: Long, durationMs: Long): Float =
    if (durationMs > 0L) {
        (positionMs.toFloat() / durationMs).coerceIn(0f, 1f)
    } else {
        0f
    }

/** Tap/drag fraction -> seek target; null while duration unknown. */
internal fun miniSeekTargetMs(fraction: Float, durationMs: Long): Long? =
    if (durationMs > 0L) {
        (fraction.coerceIn(0f, 1f) * durationMs).toLong()
            .coerceIn(0L, durationMs)
    } else {
        null
    }

/**
 * What the thumb and position label show: the finger while
 * scrubbing, the committed target while the seek settles (so the
 * thumb never jumps back to the pre-seek poll), else the live
 * position clamped to the track.
 */
internal fun miniSeekShownMs(
    scrubMs: Long?,
    committedMs: Long?,
    positionMs: Long,
    durationMs: Long
): Long {
    val shown = scrubMs ?: committedMs ?: positionMs
    return if (durationMs > 0L) {
        shown.coerceIn(0L, durationMs)
    } else {
        shown.coerceAtLeast(0L)
    }
}

/** The committed target holds until the poll lands near it —
 * near, not past: a backward seek's pre-seek poll is already
 * "past" the target and must not settle it. The row also times
 * the hold out, so a seek the player could not honour (live
 * edge, error) returns to the honest live position. */
internal fun miniSeekCommittedSettled(
    committedMs: Long,
    polledPositionMs: Long
): Boolean = abs(polledPositionMs - committedMs) <= 1_500L

internal fun miniSeekPositionLabel(positionMs: Long): String =
    Formatters.duration(positionMs.coerceAtLeast(0L))

/** Unknown duration reads honestly, never as a fake 0:00 total. */
internal fun miniSeekDurationLabel(durationMs: Long): String =
    if (durationMs > 0L) Formatters.duration(durationMs) else "--:--"

/**
 * vc278 (Notes 8/53): the full players' seek display contract,
 * same rules as the mini seek above. Unknown duration (<= 0,
 * incl. ExoPlayer TIME_UNSET) is honest: seek disabled, thumb
 * parked at the start (fraction 0, never clamped to the far
 * right), remaining/total "--:--" (never "-00:00" / "0:00"
 * while a deep resume position is already known). Elapsed
 * stays truthful. When duration lands the fraction/remaining
 * correct in one step. Display math only — streaming, resume
 * seek order and decoder routes are locked ground.
 */
internal data class VideoSeekDisplay(
    val shownMs: Long,
    val durationMs: Long,
    val fraction: Float,
    val enabled: Boolean,
    val elapsedLabel: String,
    val remainingLabel: String,
    val totalLabel: String
)

internal fun videoSeekDisplay(
    positionMs: Long,
    rawDurationMs: Long,
    scrubMs: Long? = null
): VideoSeekDisplay {
    val durationMs = miniSeekDurationMs(rawDurationMs)
    val shownMs = miniSeekShownMs(scrubMs, null, positionMs, durationMs)
    val known = durationMs > 0L
    return VideoSeekDisplay(
        shownMs = shownMs,
        durationMs = durationMs,
        fraction = miniSeekFraction(shownMs, durationMs),
        enabled = known,
        elapsedLabel = miniSeekPositionLabel(shownMs),
        remainingLabel = if (known) {
            "-" + Formatters.duration(
                (durationMs - shownMs).coerceAtLeast(0L)
            )
        } else {
            "--:--"
        },
        totalLabel = miniSeekDurationLabel(durationMs)
    )
}

/**
 * vc278 (Notes 8/53): poster hold gate. The thumbnail poster
 * stays until the first frame actually renders for this
 * player/file — video size arriving is not a picture — and
 * returns on ENDED instead of a black shutter. A failed
 * player shows its error surface, not a poster over it.
 */
internal fun videoPosterVisible(
    sized: Boolean,
    firstFrameRendered: Boolean,
    ended: Boolean,
    failed: Boolean
): Boolean = !failed && (ended || !firstFrameRendered)
