package com.drdisagree.teledrive.presentation.preview

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * vc203 Note 12 addendum: the main player's on-screen rewind /
 * fast-forward buttons showed "10" (the static Replay10 / Forward10
 * glyphs) and jumped a fixed 10 s while the player's own setting
 * said 5 s. The buttons now draw [seekStepLabel] as text and jump
 * [seekStepMillis] — both derived from the same sanitised setting
 * value, so the displayed number and the jump can never disagree.
 *
 * PLANTED FAILURE: restoring a fixed "10" label or a fixed
 * 10_000 ms step reddens the 5 s and custom-value pins below.
 */
class SeekStepLabelTest {

    @Test
    fun `label shows the set value for presets and custom values`() {
        assertEquals("5", seekStepLabel(5))
        assertEquals("10", seekStepLabel(10))
        assertEquals("45", seekStepLabel(45))
        assertEquals("1", seekStepLabel(1))
    }

    @Test
    fun `millis jump by the set value`() {
        assertEquals(5_000L, seekStepMillis(5))
        assertEquals(10_000L, seekStepMillis(10))
        assertEquals(45_000L, seekStepMillis(45))
    }

    @Test
    fun `label and jump agree and both sanitise like the gesture`() {
        for (seconds in listOf(0, -3, 1, 5, 10, 30, 90)) {
            assertEquals(
                sanitizeDoubleTapSeekSeconds(seconds).toString(),
                seekStepLabel(seconds)
            )
            assertEquals(
                sanitizeDoubleTapSeekSeconds(seconds).toLong() * 1_000L,
                seekStepMillis(seconds)
            )
        }
    }
}
