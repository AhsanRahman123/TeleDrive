package com.drdisagree.teledrive.presentation.preview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc269 image-viewer restore pure logic. The vc263 recording defects
 * pinned here: chrome stack persistent over every image (no auto-hide
 * ever existed), favourite snackbar covering the filmstrip (snackbar
 * padding never learned the vc242 tray), zoom slider jumping to
 * extreme crops (fraction linear in user zoom: 10% travel = ~4x on a
 * camera photo), and a full-screen Opening page between images.
 */
class ImageChromeLogicTest {

    // ---- auto-hide ----

    @Test
    fun `image chrome auto-hides only on a settled image with no dialog`() {
        assertTrue(
            shouldAutoHideImageChrome(
                settledIsImage = true,
                chromeVisible = true,
                dialogOpen = false,
                archivePreviewOpen = false
            )
        )
        // Video/audio/doc chrome is locked ground: never auto-hidden here.
        assertFalse(
            shouldAutoHideImageChrome(
                settledIsImage = false,
                chromeVisible = true,
                dialogOpen = false,
                archivePreviewOpen = false
            )
        )
        // Already hidden stays hidden (swipe never resurrects chrome).
        assertFalse(
            shouldAutoHideImageChrome(
                settledIsImage = true,
                chromeVisible = false,
                dialogOpen = false,
                archivePreviewOpen = false
            )
        )
        // Info sheet / trash confirm / rename open: chrome stays put.
        assertFalse(
            shouldAutoHideImageChrome(
                settledIsImage = true,
                chromeVisible = true,
                dialogOpen = true,
                archivePreviewOpen = false
            )
        )
        // In-archive image keeps its overlay chrome behaviour.
        assertFalse(
            shouldAutoHideImageChrome(
                settledIsImage = true,
                chromeVisible = true,
                dialogOpen = false,
                archivePreviewOpen = true
            )
        )
    }

    @Test
    fun `auto-hide delay is a calm few seconds`() {
        assertTrue(IMAGE_CHROME_AUTO_HIDE_MS in 2_500L..5_000L)
    }

    // ---- snackbar clearance above the bottom stack ----

    @Test
    fun `snackbar clears filmstrip toolbar and slider stack`() {
        // Portrait stack: 16 margin + 68 tray + 8 + 48 toolbar + 8 +
        // 40 slider = 188dp; snackbar bottom padding must reach the
        // slider top so a favourite message never covers the strip.
        assertEquals(188, imageSnackbarBottomPaddingDp(filmstripShown = true, isLandscape = false))
        // Landscape: 16 + 56 + 8 + 48 + 8 + 40 = 176.
        assertEquals(176, imageSnackbarBottomPaddingDp(filmstripShown = true, isLandscape = true))
        // No strip (single image / setting off / chrome hidden):
        // clear slider+toolbar only: 16 + 48 + 8 + 40 = 112.
        assertEquals(112, imageSnackbarBottomPaddingDp(filmstripShown = false, isLandscape = false))
    }

    // ---- geometric zoom slider ----

    @Test
    fun `slider fraction maps geometrically in user zoom`() {
        val maxUserZoom = 30f // camera photo: baseZoom 0.2, max final 6
        assertEquals(1f, userZoomForSliderFraction(0f, maxUserZoom), 0.001f)
        assertEquals(maxUserZoom, userZoomForSliderFraction(1f, maxUserZoom), 0.01f)
        // Half travel is the geometric middle (~5.5x), not 15.5x.
        assertEquals(5.477f, userZoomForSliderFraction(0.5f, maxUserZoom), 0.01f)
        // Quarter travel is a gentle ~2.3x, not the old ~8x jump.
        assertEquals(2.34f, userZoomForSliderFraction(0.25f, maxUserZoom), 0.01f)
        // First 10% no longer quadruples the picture.
        assertTrue(userZoomForSliderFraction(0.1f, maxUserZoom) < 1.6f)
    }

    @Test
    fun `slider fraction round-trips and clamps`() {
        val maxUserZoom = 30f
        for (fraction in listOf(0f, 0.1f, 0.25f, 0.5f, 0.75f, 1f)) {
            val userZoom = userZoomForSliderFraction(fraction, maxUserZoom)
            assertEquals(fraction, sliderFractionForUserZoom(userZoom, maxUserZoom), 0.001f)
        }
        assertEquals(0f, sliderFractionForUserZoom(1f, maxUserZoom), 0.001f)
        assertEquals(1f, sliderFractionForUserZoom(999f, maxUserZoom), 0.001f)
        assertEquals(1f, userZoomForSliderFraction(-1f, maxUserZoom), 0.001f)
        // Degenerate max (small image already at fit=max): no travel.
        assertEquals(1f, userZoomForSliderFraction(0.5f, 1f), 0.001f)
        assertEquals(0f, sliderFractionForUserZoom(1f, 1f), 0.001f)
        // Double-tap 2x lands at a sane thumb position, not pinned left.
        val doubleTapFraction = sliderFractionForUserZoom(2f, maxUserZoom)
        assertTrue(doubleTapFraction in 0.15f..0.30f)
    }

    // ---- loading page between images ----

    @Test
    fun `image loading never uses the full-screen Opening page`() {
        assertEquals(
            ImageLoadingStyle.THUMBNAIL_BACKDROP,
            imageLoadingStyle(isImage = true)
        )
        assertEquals(
            ImageLoadingStyle.FULL_SCREEN,
            imageLoadingStyle(isImage = false)
        )
    }
}
