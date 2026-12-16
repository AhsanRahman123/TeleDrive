package com.drdisagree.teledrive.presentation.preview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc238 slice A item 5: floating-window geometry — pinch width
 * clamped 40-92% of screen width with height capped near 60% of
 * screen height, aspect from the actual video, drag clamped fully
 * on-screen (8dp margins, below the status bar, bottom above the
 * nav clearance), centroid-anchored pinch, double-tap
 * default<->large. Pure dp math; the composable only applies it.
 */
class FloatingWindowLayoutTest {

    // Portrait phone 360x800, status 24, gesture nav inset 24.
    private val w = 360f
    private val h = 800f
    private val status = 24f
    private val nav = 24f
    private val aspect169 = 16f / 9f

    @Test
    fun defaultSizeIsTodays252dpWindow() {
        val fraction = FloatingWindowLayout.defaultWidthFraction(w, h, aspect169)
        assertEquals(252f / 360f, fraction, 0.001f)
    }

    @Test
    fun pinchWidthClampsTo40And92Percent() {
        assertEquals(
            0.40f,
            FloatingWindowLayout.clampWidthFraction(0.10f, w, h, aspect169),
            0.001f
        )
        assertEquals(
            0.92f,
            FloatingWindowLayout.clampWidthFraction(1.50f, w, h, aspect169),
            0.001f
        )
        assertEquals(
            0.70f,
            FloatingWindowLayout.clampWidthFraction(0.70f, w, h, aspect169),
            0.001f
        )
    }

    @Test
    fun heightCapLimitsWidthForTallVideo() {
        // Portrait 9:16 video on a 360x800 screen: 92% width would be
        // 331dp wide x 589dp tall = 74% of height. Cap ~60% (480dp)
        // limits width to 480 * 9/16 = 270dp = 75% of screen width.
        val tall = 9f / 16f
        val fraction = FloatingWindowLayout.clampWidthFraction(0.92f, w, h, tall)
        assertEquals(270f / 360f, fraction, 0.01f)
        val height = FloatingWindowLayout.heightFor(fraction * w, tall)
        assertTrue("height $height <= 60% of $h", height <= 0.60f * h + 0.5f)
    }

    @Test
    fun heightCapWinsOverMinimumWidthOnShortScreens() {
        // Landscape 800x360, square video: 40% width = 320dp tall,
        // over the 60% cap (216dp). The cap wins; the window stays
        // fully usable instead of covering the frame.
        val fraction = FloatingWindowLayout.clampWidthFraction(0.40f, 800f, 360f, 1f)
        assertEquals(216f / 800f, fraction, 0.01f)
    }

    @Test
    fun aspectFallsBackTo16by9() {
        assertEquals(aspect169, FloatingWindowLayout.aspectOrFallback(0, 0, 1f), 0.001f)
        assertEquals(aspect169, FloatingWindowLayout.aspectOrFallback(1920, 0, 1f), 0.001f)
        assertEquals(4f / 3f, FloatingWindowLayout.aspectOrFallback(1440, 1080, 1f), 0.001f)
        // Pixel aspect ratio is part of the displayed shape.
        assertEquals(
            720f * 1.5f / 480f,
            FloatingWindowLayout.aspectOrFallback(720, 480, 1.5f),
            0.001f
        )
    }

    @Test
    fun defaultSpotIsBottomEndAboveNav() {
        val fraction = FloatingWindowLayout.defaultWidthFraction(w, h, aspect169)
        val width = fraction * w
        val height = FloatingWindowLayout.heightFor(width, aspect169)
        val pos = FloatingWindowLayout.defaultPosition(
            screenWidthDp = w,
            screenHeightDp = h,
            windowWidthDp = width,
            windowHeightDp = height,
            statusInsetDp = status,
            navInsetDp = nav
        )
        // 12dp end margin; bottom edge 8dp above the nav pill top
        // (nav top = inset + 12 + 64 from the screen bottom).
        assertEquals(w - 12f - width, pos.x, 0.5f)
        assertEquals(h - (nav + 12f + 64f + 8f) - height, pos.y, 0.5f)
    }

    @Test
    fun dragClampsFullyOnScreen() {
        val width = 252f
        val height = FloatingWindowLayout.heightFor(width, aspect169)
        val clamped = FloatingWindowLayout.clampPosition(
            x = -500f, y = -500f,
            screenWidthDp = w, screenHeightDp = h,
            windowWidthDp = width, windowHeightDp = height,
            statusInsetDp = status, navInsetDp = nav
        )
        assertEquals(8f, clamped.x, 0.001f)
        assertEquals(status + 8f, clamped.y, 0.001f)

        val clamped2 = FloatingWindowLayout.clampPosition(
            x = 5000f, y = 5000f,
            screenWidthDp = w, screenHeightDp = h,
            windowWidthDp = width, windowHeightDp = height,
            statusInsetDp = status, navInsetDp = nav
        )
        assertEquals(w - 8f - width, clamped2.x, 0.001f)
        // Bottom stays above the nav clearance (inset + 84).
        assertEquals(h - (nav + 84f) - height, clamped2.y, 0.001f)
    }

    @Test
    fun pinchAnchorsCentroid() {
        // Window at (50, 400) sized 200x112.5; pinch x1.5 around a
        // centroid at (150, 456.25) — the window centre — so the new
        // 300-wide window stays centred on the same point.
        val result = FloatingWindowLayout.pinch(
            currentFraction = 200f / w,
            currentX = 50f, currentY = 400f,
            centroidX = 150f, centroidY = 456.25f,
            zoom = 1.5f, panX = 0f, panY = 0f,
            screenWidthDp = w, screenHeightDp = h,
            aspect = aspect169,
            statusInsetDp = status, navInsetDp = nav
        )
        assertEquals(300f / w, result.widthFraction, 0.001f)
        // Anchored x would be 150 - 100*1.5 = 0; the 8dp margin clamps it.
        assertEquals(8f, result.x, 0.01f)
        val newHeight = FloatingWindowLayout.heightFor(300f, aspect169)
        assertEquals(456.25f - newHeight / 2f, result.y, 1f)
    }

    @Test
    fun pinchOutThenInReturnsToStart() {
        val start = FloatingWindowLayout.pinch(
            currentFraction = 0.70f, currentX = 60f, currentY = 420f,
            centroidX = 186f, centroidY = 490f,
            zoom = 1.2f, panX = 0f, panY = 0f,
            screenWidthDp = w, screenHeightDp = h,
            aspect = aspect169, statusInsetDp = status, navInsetDp = nav
        )
        val back = FloatingWindowLayout.pinch(
            currentFraction = start.widthFraction,
            currentX = start.x, currentY = start.y,
            centroidX = 186f, centroidY = 490f,
            zoom = 1f / 1.2f, panX = 0f, panY = 0f,
            screenWidthDp = w, screenHeightDp = h,
            aspect = aspect169, statusInsetDp = status, navInsetDp = nav
        )
        assertEquals(0.70f, back.widthFraction, 0.001f)
        assertEquals(60f, back.x, 1f)
        assertEquals(420f, back.y, 1f)
    }

    @Test
    fun doubleTapTogglesDefaultAndLarge() {
        val default = FloatingWindowLayout.defaultWidthFraction(w, h, aspect169)
        val large = FloatingWindowLayout.largeWidthFraction(w, h, aspect169)
        assertEquals(0.92f, large, 0.001f)
        assertEquals(
            large,
            FloatingWindowLayout.doubleTapTarget(default, w, h, aspect169),
            0.001f
        )
        assertEquals(
            default,
            FloatingWindowLayout.doubleTapTarget(large, w, h, aspect169),
            0.001f
        )
        // From a mid pinch size, double-tap goes large first.
        assertEquals(
            large,
            FloatingWindowLayout.doubleTapTarget(0.55f, w, h, aspect169),
            0.001f
        )
    }

    @Test
    fun floatingVisibilityPolicy() {
        // ON + Background Play + parked video + no full player = float.
        assertTrue(
            FloatingWindowPolicy.shouldFloat(
                floatingWindowOn = true, backgroundPlayOn = true,
                hasParkedPlayback = true, parkedIsAudio = false,
                fullPlayerOnScreen = false
            )
        )
        // Toggle OFF = audio mini bar instead, never float.
        assertTrue(
            !FloatingWindowPolicy.shouldFloat(
                floatingWindowOn = false, backgroundPlayOn = true,
                hasParkedPlayback = true, parkedIsAudio = false,
                fullPlayerOnScreen = false
            )
        )
        // Audio never floats; Background Play OFF parks nothing.
        assertTrue(
            !FloatingWindowPolicy.shouldFloat(true, true, true, true, false)
        )
        assertTrue(
            !FloatingWindowPolicy.shouldFloat(true, false, true, false, false)
        )
        assertTrue(
            !FloatingWindowPolicy.shouldFloat(true, true, false, false, false)
        )
        assertTrue(
            !FloatingWindowPolicy.shouldFloat(true, true, true, false, true)
        )
    }

    @Test
    fun rotateReclampsDisplayFraction() {
        // Checker: displayFraction was remember(parked) only, so a
        // portrait-large fraction stayed huge in landscape. The
        // displayed fraction is now clampWidthFraction(raw, live
        // size, aspect) every composition; pin that geometry.
        val aspect = 16f / 9f
        val portraitLarge = FloatingWindowLayout.largeWidthFraction(
            360f, 800f, aspect
        )
        // Same raw fraction, landscape window: height cap wins.
        val landscape = FloatingWindowLayout.clampWidthFraction(
            portraitLarge, 800f, 360f, aspect
        )
        val landscapeHeight = FloatingWindowLayout.heightFor(
            landscape * 800f, aspect
        )
        assertTrue(
            "landscape height $landscapeHeight <= 60% of 360",
            landscapeHeight <= 0.60f * 360f + 0.01f
        )
        assertTrue(landscape < portraitLarge)
        // Rotating back restores the raw chosen fraction (raw state
        // is preserved; only the display clamps).
        assertEquals(
            portraitLarge,
            FloatingWindowLayout.clampWidthFraction(
                portraitLarge, 360f, 800f, aspect
            ),
            0.001f
        )
        // Tall video aspect change also re-clamps.
        val tall = FloatingWindowLayout.clampWidthFraction(
            portraitLarge, 360f, 800f, 0.5f
        )
        assertTrue(
            FloatingWindowLayout.heightFor(tall * 360f, 0.5f) <=
                0.60f * 800f + 0.01f
        )
    }
}
