package com.drdisagree.teledrive.core.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc202 W7 (note 12): the PiP window could not be kept bigger — it grew
 * for a moment, then snapped back to the small default size. AOSP
 * computes PiP bounds (default AND maximum) from the aspect ratio the
 * app currently publishes, and a params update carrying a changed
 * aspect ratio recomputes the bounds toward the default size. The
 * defence is param discipline: publish only on a GENUINE ratio change.
 * These tests pin that pure logic (Int pairs, no android.util.Rational,
 * so they run on the plain JVM).
 */
class PipPolicyTest {

    // --- aspect-ratio clamping: the system rejects anything outside
    // 1:2.39 .. 2.39:1, so out-of-range ratios clamp to the bound. ---

    @Test
    fun `in-range ratio passes through unchanged`() {
        assertEquals(1920 to 1080, PipAspectRatio.clamped(1920, 1080))
        assertEquals(1080 to 1920, PipAspectRatio.clamped(1080, 1920))
        assertEquals(1000 to 1000, PipAspectRatio.clamped(1000, 1000))
    }

    @Test
    fun `too-wide ratio clamps to 239 to 100`() {
        assertEquals(239 to 100, PipAspectRatio.clamped(3000, 1080))
        assertEquals(239 to 100, PipAspectRatio.clamped(3840, 1000))
        // 2560x1080 is 2.370:1 — wide, but inside the 2.39 bound.
        assertEquals(2560 to 1080, PipAspectRatio.clamped(2560, 1080))
    }

    @Test
    fun `too-tall ratio clamps to 100 to 239`() {
        assertEquals(100 to 239, PipAspectRatio.clamped(1080, 3000))
        assertEquals(100 to 239, PipAspectRatio.clamped(1000, 3840))
        // 1080x2560 is 0.4219:1 — tall, but inside the 1:2.39 bound.
        assertEquals(1080 to 2560, PipAspectRatio.clamped(1080, 2560))
    }

    @Test
    fun `ratios exactly at the bounds pass through`() {
        assertEquals(239 to 100, PipAspectRatio.clamped(239, 100))
        assertEquals(100 to 239, PipAspectRatio.clamped(100, 239))
    }

    @Test
    fun `non-positive dimensions have no PiP ratio`() {
        assertNull(PipAspectRatio.clamped(0, 1080))
        assertNull(PipAspectRatio.clamped(1920, 0))
        assertNull(PipAspectRatio.clamped(-1, 1080))
    }

    // --- ratio equality is by value, not by the raw numbers: a stream
    // re-reporting the same picture at a different coded size must NOT
    // count as a change (that is what used to reset the window). ---

    @Test
    fun `same ratio at different coded sizes is the same ratio`() {
        assertTrue(PipAspectRatio.sameRatio(1920 to 1080, 1280 to 720))
        assertTrue(PipAspectRatio.sameRatio(640 to 480, 1024 to 768))
        assertFalse(PipAspectRatio.sameRatio(1920 to 1080, 1440 to 1080))
    }

    // --- publish discipline: only a genuine change may push new
    // PictureInPictureParams to the system while PiP is up. ---

    @Test
    fun `publish only on a genuine ratio change`() {
        assertFalse(PipPolicy.shouldPublish(null, null))
        assertTrue(PipPolicy.shouldPublish(null, 1920 to 1080))
        assertTrue(PipPolicy.shouldPublish(1920 to 1080, null))
        assertFalse(PipPolicy.shouldPublish(1920 to 1080, 1920 to 1080))
        // Same picture, re-reported at a different coded size: no publish.
        assertFalse(PipPolicy.shouldPublish(1920 to 1080, 1280 to 720))
        // A real change of picture shape: publish.
        assertTrue(PipPolicy.shouldPublish(1920 to 1080, 1080 to 1920))
        assertTrue(PipPolicy.shouldPublish(1920 to 1080, 1440 to 1080))
    }

    // --- in-PiP actions: play/pause always; prev/next only when the
    // player actually has them; never more than the phone cap of 3. ---

    @Test
    fun `pip actions are prev, play-pause, next filtered by availability`() {
        assertEquals(
            listOf(PipPlaybackAction.PLAY_PAUSE),
            PipPolicy.actionSelection(hasPrevious = false, hasNext = false)
        )
        assertEquals(
            listOf(
                PipPlaybackAction.PREVIOUS,
                PipPlaybackAction.PLAY_PAUSE,
                PipPlaybackAction.NEXT
            ),
            PipPolicy.actionSelection(hasPrevious = true, hasNext = true)
        )
        assertEquals(
            listOf(PipPlaybackAction.PLAY_PAUSE, PipPlaybackAction.NEXT),
            PipPolicy.actionSelection(hasPrevious = false, hasNext = true)
        )
        assertEquals(
            listOf(PipPlaybackAction.PREVIOUS, PipPlaybackAction.PLAY_PAUSE),
            PipPolicy.actionSelection(hasPrevious = true, hasNext = false)
        )
    }

    // --- entry gate: the user's PiP toggle is one of the conditions,
    // alongside system support, a non-secure window and a live video. ---

    @Test
    fun `enter requires toggle on, support, non-secure window and a video`() {
        assertTrue(
            PipPolicy.shouldEnter(
                userEnabled = true, systemSupported = true,
                secureWindow = false, hasVideo = true
            )
        )
        assertFalse(
            PipPolicy.shouldEnter(
                userEnabled = false, systemSupported = true,
                secureWindow = false, hasVideo = true
            )
        )
        assertFalse(
            PipPolicy.shouldEnter(
                userEnabled = true, systemSupported = false,
                secureWindow = false, hasVideo = true
            )
        )
        assertFalse(
            PipPolicy.shouldEnter(
                userEnabled = true, systemSupported = true,
                secureWindow = true, hasVideo = true
            )
        )
        assertFalse(
            PipPolicy.shouldEnter(
                userEnabled = true, systemSupported = true,
                secureWindow = false, hasVideo = false
            )
        )
    }
}
