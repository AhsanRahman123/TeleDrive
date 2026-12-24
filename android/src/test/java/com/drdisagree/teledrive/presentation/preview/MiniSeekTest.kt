package com.drdisagree.teledrive.presentation.preview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc263 mini seek: the mini bar / floating window seek contract,
 * mirroring the full players (Arc audio fraction slider, stock/Arc
 * video PendingScrub commit-on-release). Tap lands at the tapped
 * fraction, drag shows the finger position and commits once on
 * release, unknown duration is an honest disabled state.
 */
class MiniSeekTest {

    @Test
    fun unknownDurationIsDisabledAndNeverFaked() {
        // ExoPlayer reports C.TIME_UNSET (Long.MIN_VALUE + 1) and
        // the parked default is -1; both normalise to unknown.
        assertEquals(0L, miniSeekDurationMs(Long.MIN_VALUE + 1L))
        assertEquals(0L, miniSeekDurationMs(-1L))
        assertEquals(0L, miniSeekDurationMs(0L))
        assertEquals(180_000L, miniSeekDurationMs(180_000L))
        assertFalse(miniSeekEnabled(0L))
        assertTrue(miniSeekEnabled(180_000L))
        assertEquals(0f, miniSeekFraction(90_000L, 0L), 0.0001f)
        assertNull(miniSeekTargetMs(0.5f, 0L))
        assertEquals("--:--", miniSeekDurationLabel(0L))
    }

    @Test
    fun tapFractionMapsToPosition() {
        val duration = 200_000L
        assertEquals(0L, miniSeekTargetMs(0f, duration))
        assertEquals(50_000L, miniSeekTargetMs(0.25f, duration))
        assertEquals(100_000L, miniSeekTargetMs(0.5f, duration))
        assertEquals(200_000L, miniSeekTargetMs(1f, duration))
        // Out-of-range fractions clamp, never overshoot the track.
        assertEquals(0L, miniSeekTargetMs(-0.2f, duration))
        assertEquals(200_000L, miniSeekTargetMs(1.4f, duration))
    }

    @Test
    fun fractionFromPositionClamps() {
        assertEquals(0.25f, miniSeekFraction(50_000L, 200_000L), 0.0001f)
        assertEquals(0f, miniSeekFraction(-5_000L, 200_000L), 0.0001f)
        assertEquals(1f, miniSeekFraction(250_000L, 200_000L), 0.0001f)
    }

    @Test
    fun scrubPositionWinsOverPolledPosition() {
        // Dragging (paused or playing): the thumb/label follow the
        // finger, not the 500ms poll.
        assertEquals(
            120_000L,
            miniSeekShownMs(
                scrubMs = 120_000L,
                committedMs = null,
                positionMs = 30_000L,
                durationMs = 200_000L
            )
        )
        // After release the committed target holds until the poll
        // catches up, so the thumb never jumps back.
        assertEquals(
            120_000L,
            miniSeekShownMs(
                scrubMs = null,
                committedMs = 120_000L,
                positionMs = 30_000L,
                durationMs = 200_000L
            )
        )
        // Settled: live position again, clamped to the track.
        assertEquals(
            31_000L,
            miniSeekShownMs(null, null, 31_000L, 200_000L)
        )
        assertEquals(
            200_000L,
            miniSeekShownMs(null, null, 999_000L, 200_000L)
        )
        assertEquals(0L, miniSeekShownMs(null, null, -1L, 0L))
    }

    @Test
    fun committedSeekSettlesWhenPollCatchesUp() {
        assertFalse(miniSeekCommittedSettled(120_000L, 30_000L))
        assertTrue(miniSeekCommittedSettled(120_000L, 119_000L))
        assertTrue(miniSeekCommittedSettled(120_000L, 120_500L))
        // A backward seek's pre-seek poll is past the target and
        // must NOT settle it; the row's timeout covers the rest.
        assertFalse(miniSeekCommittedSettled(30_000L, 120_000L))
        assertFalse(miniSeekCommittedSettled(120_000L, 125_000L))
    }

    @Test
    fun labelsAreHonest() {
        assertEquals("1:30", miniSeekPositionLabel(90_000L))
        assertEquals("0:00", miniSeekPositionLabel(-1L))
        assertEquals("3:20", miniSeekDurationLabel(200_000L))
    }
}
