package com.drdisagree.teledrive.presentation.gallery

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc232 — the Gallery header auto-hide decision, pinned pure: scrolling
 * down past the accumulated threshold hides the header stack, scrolling
 * back up past it shows it, jitter and direction changes never flip it,
 * a fast fling flips it on little drag, typing in the header blocks it,
 * and show() (top of list / empty / focus) always brings it back.
 * Delta sign is the nested-scroll convention: negative = scrolling down
 * through the results, positive = scrolling back up.
 */
class GalleryHeaderAutoHidePolicyTest {

    private fun state() = GalleryHeaderAutoHideState(thresholdPx = 80f)

    @Test
    fun `scroll down past the threshold hides, small scrolls do not`() {
        val state = state()
        assertTrue(state.visible)
        state.onScrollDelta(-30f)
        state.onScrollDelta(-30f)
        assertTrue("below the threshold the header stays", state.visible)
        state.onScrollDelta(-30f)
        assertFalse("accumulated scroll down hides the header", state.visible)
    }

    @Test
    fun `scroll up past the threshold shows it again`() {
        val state = state()
        state.onScrollDelta(-100f)
        assertFalse(state.visible)
        state.onScrollDelta(30f)
        assertFalse("a small scroll up does not pop it back", state.visible)
        state.onScrollDelta(60f)
        assertTrue("accumulated scroll up shows the header", state.visible)
    }

    @Test
    fun `changing direction resets the accumulator`() {
        val state = state()
        state.onScrollDelta(-70f)
        state.onScrollDelta(10f)
        state.onScrollDelta(-70f)
        assertTrue("jitter around one spot never hides the header", state.visible)
        state.onScrollDelta(-20f)
        assertFalse(state.visible)
    }

    @Test
    fun `fast fling flips it, slow release does not`() {
        val state = state()
        state.onFling(-500f)
        assertTrue(state.visible)
        state.onFling(-2000f)
        assertFalse("a fast flick down hides the header", state.visible)
        state.onFling(500f)
        assertFalse(state.visible)
        state.onFling(2000f)
        assertTrue("a fast flick back up shows the header", state.visible)
    }

    @Test
    fun `typing in the header blocks hiding`() {
        val state = state()
        state.interactionBlocked = true
        state.onScrollDelta(-500f)
        state.onFling(-3000f)
        assertTrue(
            "grid scrolling must not hide the header while typing in it",
            state.visible
        )
        state.interactionBlocked = false
        state.onScrollDelta(-100f)
        assertFalse("once unblocked, scrolling down hides it again", state.visible)
    }

    @Test
    fun `show brings it back and clears partial accumulation`() {
        val state = state()
        state.onScrollDelta(-100f)
        assertFalse(state.visible)
        state.show()
        assertTrue("top of the list always shows the header", state.visible)
        state.onScrollDelta(-70f)
        state.show()
        state.onScrollDelta(-70f)
        assertTrue("show() cleared the partial scroll-down", state.visible)
    }
}
