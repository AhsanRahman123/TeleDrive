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

    // ---- vc200 Item 6: user-zoom space (the base-zoom fix) ----
    //
    // PLANTED FAILURE: if the hold loop again fed the base-zoom = 1
    // map (holdZoomScaleForFraction) to Telephoto's zoomTo — whose
    // factor is a FINAL zoom, a ratio of the content's original size —
    // the "old map" test below shows the first tick alone overshooting
    // the target fraction by more than 17x at a typical photo base
    // zoom; if holdZoomNextUserZoom travelled in final-zoom space
    // instead, the symmetric-travel tests would land on different
    // user zooms for different base zooms and go red.

    @Test
    fun `max user zoom is the final-zoom maximum divided by the base zoom`() {
        // A camera photo fitted into the viewport: base 0.25, max 6.
        assertEquals(24f, holdZoomMaxUserZoom(baseZoom = 0.25f, maxFinalZoom = 6f), 0.001f)
        // The PC viewer's case: content fills its bounds, base 1.
        assertEquals(6f, holdZoomMaxUserZoom(baseZoom = 1f, maxFinalZoom = 6f), 0.001f)
        // A small image upscaled by Fit: base 2 still leaves travel.
        assertEquals(3f, holdZoomMaxUserZoom(baseZoom = 2f, maxFinalZoom = 6f), 0.001f)
        // Degenerate bases report no travel instead of dividing by zero.
        assertEquals(1f, holdZoomMaxUserZoom(baseZoom = 0f, maxFinalZoom = 6f), 0f)
        assertEquals(1f, holdZoomMaxUserZoom(baseZoom = -1f, maxFinalZoom = 6f), 0f)
    }

    @Test
    fun `fraction and user zoom are exact inverses at any max user zoom`() {
        for (maxUser in listOf(3f, 6f, 24f, 44.4f)) {
            for (fraction in listOf(0f, 0.25f, 0.5f, 0.9f, 1f)) {
                val user = holdZoomUserZoomForFraction(fraction, maxUser)
                assertEquals(fraction, holdZoomFractionForUserZoom(user, maxUser), 0.0001f)
            }
            // Fit is user zoom 1 (fraction 0); the maximum is fraction 1.
            assertEquals(1f, holdZoomUserZoomForFraction(0f, maxUser), 0f)
            assertEquals(maxUser, holdZoomUserZoomForFraction(1f, maxUser), 0.0001f)
            assertEquals(0f, holdZoomFractionForUserZoom(1f, maxUser), 0f)
            assertEquals(1f, holdZoomFractionForUserZoom(maxUser, maxUser), 0f)
        }
    }

    @Test
    fun `the old base-1 map overshoots the first tick at a photo base zoom`() {
        // What vc191's loop did on its first hold-in tick from fit:
        // target fraction 0.008 -> zoomTo(1 + 5 x 0.008) as a FINAL
        // zoom. At base zoom 0.25 that final zoom is user zoom
        // 1.04 / 0.25 = 4.16, whose fraction is ~0.137 — over 17x the
        // intended step, in one tick. That is the hold-in race, stated
        // in the engine's own numbers.
        val baseZoom = 0.25f
        val maxUser = holdZoomMaxUserZoom(baseZoom, maxFinalZoom = 6f)
        val firstTickFinal = holdZoomScaleForFraction(0.008f, maxZoomFactor = 6f)
        val landedFraction = holdZoomFractionForUserZoom(firstTickFinal / baseZoom, maxUser)
        assertTrue(landedFraction > 0.1f)
        // The user-zoom step lands on the intended fraction exactly.
        val stepped = holdZoomNextUserZoom(1f, maxUser, direction = 1)
        assertEquals(0.008f, holdZoomFractionForUserZoom(stepped, maxUser), 0.0001f)
    }

    @Test
    fun `simulated hold travels the full range symmetrically at any base zoom`() {
        // A fake engine whose user zoom is set by the loop's own math
        // (zoomBy ratio target/current lands exactly on target): the
        // full range must take the same 2 s in both directions and
        // end exactly at the bounds, whatever the photo's base zoom.
        for (baseZoom in listOf(1f, 0.3f, 0.135f)) {
            val maxUser = holdZoomMaxUserZoom(baseZoom, maxFinalZoom = 6f)
            var user = 1f
            var elapsed = 0L
            while (elapsed < 2000L) {
                user = holdZoomNextUserZoom(user, maxUser, direction = 1)
                elapsed += HOLD_ZOOM_TICK_MS
            }
            assertEquals("base $baseZoom in", maxUser, user, 0.001f)
            elapsed = 0L
            while (elapsed < 2000L) {
                user = holdZoomNextUserZoom(user, maxUser, direction = -1)
                elapsed += HOLD_ZOOM_TICK_MS
            }
            assertEquals("base $baseZoom out", 1f, user, 0.001f)
        }
    }

    @Test
    fun `simulated hold out from a pinch position reaches fit by travelled steps`() {
        // The vc194 snap scenario: hold-out starting mid-range must
        // pass through every intermediate fraction — the step before
        // fit is one tick away from it, never a jump.
        val maxUser = holdZoomMaxUserZoom(baseZoom = 0.25f, maxFinalZoom = 6f)
        var user = holdZoomUserZoomForFraction(0.4f, maxUser)
        var previousFraction = 0.4f
        var ticks = 0
        while (holdZoomFractionForUserZoom(user, maxUser) > 0f && ticks < 1000) {
            user = holdZoomNextUserZoom(user, maxUser, direction = -1)
            val fraction = holdZoomFractionForUserZoom(user, maxUser)
            assertTrue(fraction < previousFraction)
            assertTrue(previousFraction - fraction <= 0.0081f)
            previousFraction = fraction
            ticks++
        }
        assertEquals(1f, user, 0.001f)
        // 0.4 of the range at 0.5 per second is 0.8 s of holding
        // (50 ticks of 16 ms; one tick of slack for float dust).
        assertTrue(ticks in 50..51)
    }

    @Test
    fun `in and out user-zoom ticks cancel exactly`() {
        val maxUser = 24f
        val start = holdZoomUserZoomForFraction(0.4f, maxUser)
        val roundTrip = holdZoomNextUserZoom(
            holdZoomNextUserZoom(start, maxUser, direction = 1),
            maxUser,
            direction = -1
        )
        assertEquals(start, roundTrip, 0.0001f)
    }
}
