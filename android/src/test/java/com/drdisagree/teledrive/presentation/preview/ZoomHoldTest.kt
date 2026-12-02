package com.drdisagree.teledrive.presentation.preview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc189 Note 10 / vc191 Note 3 — the hold-zoom math (ZoomHold.kt).
 *
 * vc191 Note 3 replaced the vc189 exponential tick model (2x per
 * second, applied as animated zoomBy ticks — the "micro scale" crawl
 * on the phone) with the PC viewer's own scroll-zoom model, measured
 * from DesktopPreviewScreen.kt: a fixed 0.08 zoomFraction step per
 * wheel notch, fraction mapped LINEARLY to scale
 * (zoomFactor = 1 + (max - 1) * fraction), steps applied with
 * SnapSpec(). A hold is a steady scroll: 0.5 of the full fraction
 * range per second, so min-to-max takes 2 seconds.
 *
 * PLANTED FAILURE: if the per-second rate were halved (or the old
 * exponential model restored), the travel-time tests below fail; if
 * holdZoomAtBound stopped reporting the bound, the clamp tests fail
 * and the wiring loop would call zoomTo forever at max scale.
 */
class ZoomHoldTest {

    @Test
    fun `pc per-notch step is the desktop scroll step`() {
        // DesktopPreviewScreen.kt, VerticalZoomSlider scroll handler:
        // val step = if (delta < 0f) 0.08f else -0.08f
        assertEquals(0.08f, PC_SCROLL_FRACTION_STEP_PER_NOTCH)
        // The full min-to-max range is 12.5 notches on the PC.
        assertEquals(12.5f, 1f / PC_SCROLL_FRACTION_STEP_PER_NOTCH, 0.001f)
    }

    @Test
    fun `one tick advances one sixtieth of the per-second rate`() {
        val start = 0.25f
        val expected = HOLD_ZOOM_FRACTION_PER_SECOND * (HOLD_ZOOM_TICK_MS / 1000f)
        assertEquals(
            start + expected,
            holdZoomTargetFraction(start, direction = 1),
            0.0001f
        )
        assertEquals(
            start - expected,
            holdZoomTargetFraction(start, direction = -1),
            0.0001f
        )
    }

    @Test
    fun `two seconds of holding travels the full range in both directions`() {
        var fraction = 0f
        var elapsed = 0L
        while (elapsed < 2000L) {
            fraction = holdZoomTargetFraction(fraction, direction = 1)
            elapsed += HOLD_ZOOM_TICK_MS
        }
        // 125 ticks x 16 ms = 2000 ms at 0.5 fraction per second.
        assertEquals(1f, fraction, 0.001f)

        elapsed = 0L
        while (elapsed < 2000L) {
            fraction = holdZoomTargetFraction(fraction, direction = -1)
            elapsed += HOLD_ZOOM_TICK_MS
        }
        assertEquals(0f, fraction, 0.001f)
    }

    @Test
    fun `one second of holding travels half the range from any start`() {
        for (start in listOf(0f, 0.2f, 0.5f)) {
            var fraction = start
            var elapsed = 0L
            while (elapsed < 1000L) {
                fraction = holdZoomTargetFraction(fraction, direction = 1)
                elapsed += HOLD_ZOOM_TICK_MS
            }
            assertEquals(
                (start + HOLD_ZOOM_FRACTION_PER_SECOND).coerceAtMost(1f),
                fraction,
                0.01f
            )
        }
    }

    @Test
    fun `in and out ticks cancel exactly`() {
        val start = 0.4f
        val roundTrip = holdZoomTargetFraction(
            holdZoomTargetFraction(start, direction = 1),
            direction = -1
        )
        assertEquals(start, roundTrip, 0.0001f)
    }

    @Test
    fun `targets clamp at both bounds and never overshoot`() {
        assertEquals(1f, holdZoomTargetFraction(0.999f, direction = 1))
        assertEquals(0f, holdZoomTargetFraction(0.001f, direction = -1))
        assertEquals(1f, holdZoomTargetFraction(1f, direction = 1))
        assertEquals(0f, holdZoomTargetFraction(0f, direction = -1))
    }

    @Test
    fun `direction zero and non-positive ticks do not move`() {
        assertEquals(0.3f, holdZoomTargetFraction(0.3f, direction = 0))
        assertEquals(0.3f, holdZoomTargetFraction(0.3f, direction = 1, tickMs = 0L))
        assertEquals(0.3f, holdZoomTargetFraction(0.3f, direction = -1, tickMs = -16L))
    }

    @Test
    fun `longer ticks move proportionally more`() {
        val oneFrame = holdZoomTargetFraction(0f, direction = 1, tickMs = 16L)
        val twoFrames = holdZoomTargetFraction(0f, direction = 1, tickMs = 32L)
        assertEquals(oneFrame * 2f, twoFrames, 0.0001f)
    }

    @Test
    fun `fraction to scale is the pc linear map`() {
        // Desktop: zoomFactor = 1 + 3 * fraction at maxZoomFactor 4.
        assertEquals(1f, holdZoomScaleForFraction(0f, maxZoomFactor = 4f))
        assertEquals(2.5f, holdZoomScaleForFraction(0.5f, maxZoomFactor = 4f), 0.0001f)
        assertEquals(4f, holdZoomScaleForFraction(1f, maxZoomFactor = 4f))
        // Android engine maximum is 6x (ZoomableImage MAX_ZOOM).
        assertEquals(1f, holdZoomScaleForFraction(0f, maxZoomFactor = 6f))
        assertEquals(3.5f, holdZoomScaleForFraction(0.5f, maxZoomFactor = 6f), 0.0001f)
        assertEquals(6f, holdZoomScaleForFraction(1f, maxZoomFactor = 6f))
        // Out-of-range fractions clamp instead of exceeding the engine range.
        assertEquals(6f, holdZoomScaleForFraction(2f, maxZoomFactor = 6f))
        assertEquals(1f, holdZoomScaleForFraction(-1f, maxZoomFactor = 6f))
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
