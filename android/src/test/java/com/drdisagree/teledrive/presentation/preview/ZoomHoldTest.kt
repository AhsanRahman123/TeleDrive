package com.drdisagree.teledrive.presentation.preview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc189 Note 10 / vc191 Note 3 — the hold-zoom math (ZoomHold.kt).
 *
 * vc202 Note 13 DECLARED RE-PINS: the tests that pinned the vc191
 * fraction-linear TRAVEL LAW (full range in exactly 2 s, half range
 * in 1 s, per-tick fraction steps of the PC scroll rate) are removed
 * and replaced by the multiplicative-law tests at the bottom of this
 * class. Reason: that law is the note-13 defect itself — travelling
 * linearly in fraction space makes the relative speed proportional
 * to (maxUserZoom - 1), which the photo's fit scale sets, so the
 * same hold raced on landscape wallpapers and crawled on portrait
 * pictures. The vc200 Item 6 pins (user-zoom space, maxUserZoom,
 * fraction/userZoom inverses, bound clamps, tap factor, the old
 * base-1 map's overshoot) are UNCHANGED: the vc202 law keeps that
 * plumbing and only replaces the rate.
 *
 * PLANTED FAILURE: if buttonZoomTargetUserZoom travelled linearly
 * in fraction space again (the old law), the one-second invariance
 * tests below land on a different user zoom for every base zoom and
 * go red; if the step were defined in final-zoom space, the depth
 * invariance test goes red.
 *
 * vc203 Note 9 DECLARED RE-PINS: HOLD_ZOOM_FACTOR_PER_SECOND moves
 * 2.0 -> 3.9 (the geometric middle of the old ~1.5x/s..~10x/s range;
 * vc202's 2.0 was uniformly too slow on device). The one-second
 * invariance tests read the constant itself, so they re-pin
 * automatically; the two places that hard-coded consequences of
 * 2.0 — the hold-out tick count from fraction 0.4 (~209 ticks at
 * 2.0x/s, ~107 at 3.9x/s) — are re-pinned below with the arithmetic
 * stated. No other pin changes: the law, the space and the tap
 * factor are untouched.
 */
class ZoomHoldTest {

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
    // zoom; if the travel were computed in final-zoom space instead,
    // the symmetric-travel tests would land on different user zooms
    // for different base zooms and go red.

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
        // The vc202 step from fit is one small multiplicative tick:
        // its fraction is far below even the old intended 0.008.
        val stepped = buttonZoomTargetUserZoom(1f, maxUser, direction = 1)
        assertTrue(holdZoomFractionForUserZoom(stepped, maxUser) < 0.001f)
    }

    // ---- vc202 Note 13 / vc203 Note 9: the multiplicative rate ----
    //
    // The old fraction-linear law's one-second travel from fit, for
    // comparison: userZoom = 1 + (maxUser - 1) x 0.5 — 11.2 for a
    // landscape wallpaper (base 0.281), 2.5 for a portrait screenshot
    // (base 1.5). The tests below pin the replacement: one second of
    // holding lands on xHOLD_ZOOM_FACTOR_PER_SECOND (or its
    // reciprocal) for EVERY base zoom. vc203: that factor is 3.9,
    // the geometric middle of the old 1.5..10 range — pinned here
    // directly so a silent drift back toward either end goes red.

    /** Simulates [millis] of hold ticks from [start] and returns the user zoom reached. */
    private fun simulateHold(start: Float, maxUser: Float, direction: Int, millis: Long): Float {
        var user = start
        var elapsed = 0L
        while (elapsed < millis) {
            user = buttonZoomTargetUserZoom(user, maxUser, direction)
            elapsed += HOLD_ZOOM_TICK_MS
        }
        return user
    }

    @Test
    fun `the rate constant is the geometric middle of the old slow and fast cases`() {
        // sqrt(1.5 x 10) = 3.873 — vc203 Note 9's declared middle.
        assertEquals(3.9f, HOLD_ZOOM_FACTOR_PER_SECOND, 0.0001f)
        assertEquals(
            kotlin.math.sqrt(1.5 * 10.0).toFloat(),
            HOLD_ZOOM_FACTOR_PER_SECOND,
            0.05f
        )
    }

    @Test
    fun `one second of holding in multiplies the user zoom by the rate at any base zoom`() {
        // Base zooms: huge landscape wallpaper (0.135, 0.281), camera
        // portrait (0.36), exact-fit screenshot (1.0), upscaled small
        // portrait (1.5, 2.16). The old law landed each of these
        // somewhere different; the screen-term law must not.
        // vc203 tolerance note: the simulated second is 63 ticks =
        // 1008 ms, so the landed factor is rate^1.008 (3.943 at 3.9),
        // one tick past the exact second — the 0.06 tolerance is that
        // one-tick overshoot, not slack in the law.
        for (baseZoom in listOf(0.135f, 0.281f, 0.36f, 1.0f, 1.5f, 2.16f)) {
            val maxUser = holdZoomMaxUserZoom(baseZoom, maxFinalZoom = 6f)
            val after = simulateHold(1f, maxUser, direction = 1, millis = 1000L)
            // vc203 re-pin: at base 2.16 the engine's own max user
            // zoom is 6 / 2.16 = 2.78 — BELOW one second's travel at
            // 3.9x/s — so that case lands on the max and stays (the
            // clamp deciding is correct there; at vc202's 2.0x/s the
            // range was never exhausted inside a second).
            val expected = minOf(HOLD_ZOOM_FACTOR_PER_SECOND, maxUser)
            assertEquals("base $baseZoom", expected, after, 0.06f)
        }
    }

    @Test
    fun `one second of holding out divides the user zoom by the rate at any depth and base zoom`() {
        for (baseZoom in listOf(0.135f, 0.281f, 1.0f, 1.5f)) {
            val maxUser = holdZoomMaxUserZoom(baseZoom, maxFinalZoom = 6f)
            // vc203 re-pin: the start must sit more than one rate-step
            // above fit — at 3.9x/s, one second out from vc202's 3.6
            // start lands BELOW fit (3.6 / 3.94 < 1) and the clamp to
            // fit, not the rate, decides the result. Starting at
            // 2 x the rate keeps the whole second inside the range at
            // every base zoom (or at the max where the range is small).
            val start = (HOLD_ZOOM_FACTOR_PER_SECOND * 2f).coerceAtMost(maxUser)
            val after = simulateHold(start, maxUser, direction = -1, millis = 1000L)
            assertEquals("base $baseZoom", start / HOLD_ZOOM_FACTOR_PER_SECOND, after, 0.05f)
        }
    }

    @Test
    fun `the relative step is identical at any zoom depth`() {
        // Screen-term speed means the RATIO of one tick never changes
        // with depth — the property the fraction law lacked (its ratio
        // decayed as 1/userZoom while its absolute step grew with the
        // picture's range).
        val maxUser = 44.4f
        val step = buttonZoomStepFactor()
        for (current in listOf(1.05f, 1.5f, 3f, 9f, 27f)) {
            val target = buttonZoomTargetUserZoom(current, maxUser, direction = 1)
            assertEquals("depth $current", step, target / current, 0.0001f)
            val out = buttonZoomTargetUserZoom(current, maxUser, direction = -1)
            assertEquals("depth $current out", 1f / step, out / current, 0.0001f)
        }
    }

    @Test
    fun `in and out ticks cancel exactly under the multiplicative law`() {
        val maxUser = 24f
        val start = 2.3f
        val roundTrip = buttonZoomTargetUserZoom(
            buttonZoomTargetUserZoom(start, maxUser, direction = 1),
            maxUser,
            direction = -1
        )
        assertEquals(start, roundTrip, 0.0001f)
    }

    @Test
    fun `button targets clamp at max user zoom and at fit`() {
        val maxUser = 24f
        assertEquals(maxUser, buttonZoomTargetUserZoom(maxUser, maxUser, direction = 1))
        assertEquals(maxUser, buttonZoomTargetUserZoom(maxUser * 0.999f, maxUser, direction = 1)
            .coerceAtMost(maxUser))
        assertEquals(1f, buttonZoomTargetUserZoom(1f, maxUser, direction = -1))
        // One tick out from just above fit lands exactly on fit —
        // never below it, so the wiring's reset fires from one step
        // away, as the vc200 contract requires.
        assertEquals(1f, buttonZoomTargetUserZoom(1.005f, maxUser, direction = -1))
        // Direction zero and degenerate ranges do not move.
        assertEquals(2f, buttonZoomTargetUserZoom(2f, maxUser, direction = 0))
        assertEquals(1f, buttonZoomTargetUserZoom(1f, 1f, direction = 1))
    }

    @Test
    fun `simulated hold out from a pinch position reaches fit by travelled steps`() {
        // The vc194 snap scenario, under the vc202 law: hold-out
        // starting mid-range must pass through every intermediate
        // zoom — each tick divides by the same step factor, and the
        // final landing is exactly fit, one step away from the
        // previous position, never a jump.
        val maxUser = holdZoomMaxUserZoom(baseZoom = 0.25f, maxFinalZoom = 6f)
        var user = holdZoomUserZoomForFraction(0.4f, maxUser)
        val step = buttonZoomStepFactor()
        var ticks = 0
        while (user > 1f && ticks < 1000) {
            val previous = user
            user = buttonZoomTargetUserZoom(user, maxUser, direction = -1)
            assertTrue(user < previous)
            if (user > 1f) {
                assertEquals(step, previous / user, 0.001f)
            } else {
                // The landing step starts less than one full step
                // above fit.
                assertTrue(previous < step * 1.001f)
            }
            ticks++
        }
        assertEquals(1f, user, 0f)
        // vc203 re-pin (declared in the class header): at 3.9x/s the
        // per-tick step is 3.9^(16/1000) ~ 1.0220, so log_step(10.2)
        // ~ 107 ticks of 16 ms (~1.7 s from fraction 0.4 of this
        // range; at vc202's 2.0x/s it was ~209 ticks / ~3.3 s). The
        // travel time follows from the fixed rate, it is not a
        // separate per-picture number.
        assertTrue(ticks in 100..115)
    }
}
