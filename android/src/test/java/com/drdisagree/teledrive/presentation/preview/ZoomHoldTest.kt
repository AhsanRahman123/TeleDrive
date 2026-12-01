package com.drdisagree.teledrive.presentation.preview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc189 Note 10 — the hold-zoom step math (ZoomHold.kt): the tick
 * rate, the in/out inverse symmetry, and the min/max clamp that stops
 * the hold loop. PLANTED FAILURE: if holdZoomAtBound stopped reporting
 * the bound (e.g. always returned false), the loop would call zoomBy
 * forever at max scale and the clamp tests below would fail.
 */
class ZoomHoldTest {

    @Test
    fun `one second of ticks doubles or halves the scale`() {
        var inProduct = 1f
        var outProduct = 1f
        var elapsed = 0L
        while (elapsed < 1000L) {
            inProduct *= holdZoomTickFactor(direction = 1)
            outProduct *= holdZoomTickFactor(direction = -1)
            elapsed += HOLD_ZOOM_TICK_MS
        }
        // 63 ticks x 16 ms = 1008 ms at 2x per second.
        assertEquals(2.0, inProduct.toDouble(), 0.05)
        assertEquals(0.5, outProduct.toDouble(), 0.02)
    }

    @Test
    fun `in and out ticks are exact inverses`() {
        val product = holdZoomTickFactor(1) * holdZoomTickFactor(-1)
        assertEquals(1.0, product.toDouble(), 0.0001)
    }

    @Test
    fun `direction zero and non-positive ticks do not move`() {
        assertEquals(1f, holdZoomTickFactor(0))
        assertEquals(1f, holdZoomTickFactor(1, tickMs = 0L))
        assertEquals(1f, holdZoomTickFactor(-1, tickMs = -16L))
    }

    @Test
    fun `longer ticks move proportionally more`() {
        assertTrue(holdZoomTickFactor(1, tickMs = 32L) > holdZoomTickFactor(1, tickMs = 16L))
        assertTrue(holdZoomTickFactor(-1, tickMs = 32L) < holdZoomTickFactor(-1, tickMs = 16L))
    }

    @Test
    fun `clamp stops zoom-in at max scale`() {
        assertTrue(holdZoomAtBound(zoomFraction = 1f, direction = 1))
        assertFalse(holdZoomAtBound(zoomFraction = 0.99f, direction = 1))
        assertFalse(holdZoomAtBound(zoomFraction = 0f, direction = 1))
    }

    @Test
    fun `clamp stops zoom-out at min scale`() {
        assertTrue(holdZoomAtBound(zoomFraction = 0f, direction = -1))
        assertFalse(holdZoomAtBound(zoomFraction = 0.01f, direction = -1))
        assertFalse(holdZoomAtBound(zoomFraction = 1f, direction = -1))
    }

    @Test
    fun `unknown zoom fraction is never treated as at the bound`() {
        // Before the image is laid out Telephoto reports null; a hold
        // must still be allowed to start in either direction.
        assertFalse(holdZoomAtBound(zoomFraction = null, direction = 1))
        assertFalse(holdZoomAtBound(zoomFraction = null, direction = -1))
    }

    @Test
    fun `tap factor is the historical button step`() {
        assertEquals(1.2f, HOLD_ZOOM_TAP_FACTOR)
    }
}
