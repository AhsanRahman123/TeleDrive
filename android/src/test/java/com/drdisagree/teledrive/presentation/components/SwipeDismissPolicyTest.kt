package com.drdisagree.teledrive.presentation.components

import androidx.compose.material3.SnackbarDuration
import com.drdisagree.teledrive.presentation.common.snackbarDurationFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc231 — the swipe-release decision and the duration policy, pinned
 * pure: past 35% of the card's width always dismisses, a fast fling
 * in the drag direction dismisses with less travel, everything else
 * snaps back; plain messages get the standard short duration and
 * only action messages get the longer one.
 */
class SwipeDismissPolicyTest {

    @Test
    fun `drag past the width fraction dismisses either direction`() {
        assertTrue(snackbarSwipeShouldDismiss(offsetPx = 400f, widthPx = 1000, velocityPxPerSec = 0f))
        assertTrue(snackbarSwipeShouldDismiss(offsetPx = -400f, widthPx = 1000, velocityPxPerSec = 0f))
        assertTrue(snackbarSwipeShouldDismiss(offsetPx = 350f, widthPx = 1000, velocityPxPerSec = 0f))
    }

    @Test
    fun `short slow drag snaps back`() {
        assertFalse(snackbarSwipeShouldDismiss(offsetPx = 100f, widthPx = 1000, velocityPxPerSec = 0f))
        assertFalse(snackbarSwipeShouldDismiss(offsetPx = -349f, widthPx = 1000, velocityPxPerSec = 300f))
        assertFalse(snackbarSwipeShouldDismiss(offsetPx = 0f, widthPx = 1000, velocityPxPerSec = 0f))
    }

    @Test
    fun `fast fling in the drag direction dismisses with less travel`() {
        assertTrue(snackbarSwipeShouldDismiss(offsetPx = 100f, widthPx = 1000, velocityPxPerSec = 2000f))
        assertTrue(snackbarSwipeShouldDismiss(offsetPx = -100f, widthPx = 1000, velocityPxPerSec = -2000f))
    }

    @Test
    fun `fling against the drag or without travel does not dismiss`() {
        // Velocity opposite to the drag: the user is pulling it back.
        assertFalse(snackbarSwipeShouldDismiss(offsetPx = 100f, widthPx = 1000, velocityPxPerSec = -2000f))
        // A flick with almost no travel (e.g. on the action button).
        assertFalse(snackbarSwipeShouldDismiss(offsetPx = 20f, widthPx = 1000, velocityPxPerSec = 3000f))
    }

    @Test
    fun `unmeasured card never dismisses`() {
        assertFalse(snackbarSwipeShouldDismiss(offsetPx = 500f, widthPx = 0, velocityPxPerSec = 5000f))
    }

    @Test
    fun `plain messages are short, action messages are long`() {
        assertEquals(SnackbarDuration.Short, snackbarDurationFor(hasAction = false))
        assertEquals(SnackbarDuration.Long, snackbarDurationFor(hasAction = true))
    }
}
