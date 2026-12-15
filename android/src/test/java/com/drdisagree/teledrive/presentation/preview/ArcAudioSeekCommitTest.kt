package com.drdisagree.teledrive.presentation.preview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * vc238 slice A item 1: Arc audio tap-to-seek. A tap fires
 * onValueChange + onValueChangeFinished before recomposition can
 * deliver the hoisted scrubMs back into ArcAudioSeek, so the commit
 * must read a synchronous pending holder written by onValueChange
 * itself — never the captured composition parameter. These pin the
 * holder's contract: tap commits exactly once, drag commits the
 * last value exactly once, a finish with no change commits nothing.
 */
class ArcAudioSeekCommitTest {

    @Test
    fun tapCommitsExactlyOnce() {
        val pending = PendingScrub()
        // Tap at 75% of a 180s track: one value change, then finish
        // in the same frame (the vc237 failure sequence).
        pending.onValueChange(135_000L)
        assertEquals(135_000L, pending.finish())
        // A second finish (or a recomposed callback) must not seek again.
        assertNull(pending.finish())
    }

    @Test
    fun tapNearStartCommits() {
        val pending = PendingScrub()
        pending.onValueChange(18_000L)
        assertEquals(18_000L, pending.finish())
        assertNull(pending.finish())
    }

    @Test
    fun dragCommitsLastValueExactlyOnce() {
        val pending = PendingScrub()
        pending.onValueChange(40_000L)
        pending.onValueChange(90_000L)
        pending.onValueChange(135_000L)
        assertEquals(135_000L, pending.finish())
        assertNull(pending.finish())
    }

    @Test
    fun finishWithoutChangeCommitsNothing() {
        val pending = PendingScrub()
        assertNull(pending.finish())
    }

    @Test
    fun nextGestureAfterCommitStartsClean() {
        val pending = PendingScrub()
        pending.onValueChange(135_000L)
        assertEquals(135_000L, pending.finish())
        pending.onValueChange(18_000L)
        assertEquals(18_000L, pending.finish())
        assertNull(pending.finish())
    }
}
