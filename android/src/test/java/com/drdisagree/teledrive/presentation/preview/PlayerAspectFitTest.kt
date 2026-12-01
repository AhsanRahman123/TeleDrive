package com.drdisagree.teledrive.presentation.preview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc189 Note 29: fittedRect() must preserve the video's original aspect
 * ratio inside any container (fit/letterbox), for landscape, portrait,
 * square and pillarbox cases — and a stretch-to-fill mapping must NOT
 * satisfy these assertions (planted-failure proof, mirrored in the
 * standalone kotlinc harness).
 */
class PlayerAspectFitTest {

    private fun assertPreservesAspect(videoW: Int, videoH: Int, rect: FittedRect) {
        val videoRatio = videoW.toFloat() / videoH
        val rectRatio = rect.width / rect.height
        assertEquals(videoRatio, rectRatio, 0.01f)
    }

    @Test fun landscapeInPortraitLetterboxes() {
        val rect = fittedRect(1920, 1080, 1080, 1920)
        assertEquals(1080f, rect.width, 0.5f)
        assertEquals(607.5f, rect.height, 0.5f)
        assertEquals(0f, rect.left, 0.5f)
        assertEquals((1920f - 607.5f) / 2f, rect.top, 0.5f)
        assertPreservesAspect(1920, 1080, rect)
    }

    @Test fun portraitInLandscapePillarboxes() {
        val rect = fittedRect(1080, 1920, 1920, 1080)
        assertEquals(607.5f, rect.width, 0.5f)
        assertEquals(1080f, rect.height, 0.5f)
        assertEquals((1920f - 607.5f) / 2f, rect.left, 0.5f)
        assertEquals(0f, rect.top, 0.5f)
        assertPreservesAspect(1080, 1920, rect)
    }

    @Test fun squareInWideContainer() {
        val rect = fittedRect(1000, 1000, 1920, 1080)
        assertEquals(1080f, rect.width, 0.5f)
        assertEquals(1080f, rect.height, 0.5f)
        assertPreservesAspect(1000, 1000, rect)
    }

    @Test fun exactFitFillsWithoutDistortion() {
        val rect = fittedRect(1280, 720, 1920, 1080)
        assertEquals(1920f, rect.width, 0.5f)
        assertEquals(1080f, rect.height, 0.5f)
        assertPreservesAspect(1280, 720, rect)
    }

    @Test fun fittedRectNeverExceedsContainer() {
        val cases = listOf(
            intArrayOf(3840, 2160, 720, 1280),
            intArrayOf(720, 1280, 3840, 2160),
            intArrayOf(1440, 1440, 800, 600),
            intArrayOf(640, 480, 1920, 800)
        )
        for ((vw, vh, cw, ch) in cases) {
            val rect = fittedRect(vw, vh, cw, ch)
            assertTrue(rect.width <= cw + 0.5f)
            assertTrue(rect.height <= ch + 0.5f)
            assertPreservesAspect(vw, vh, rect)
        }
    }

    @Test fun degenerateSizesFallBackToContainer() {
        val rect = fittedRect(0, 0, 1080, 1920)
        assertEquals(1080f, rect.width, 0.01f)
        assertEquals(1920f, rect.height, 0.01f)
    }

    /** Planted failure: stretch-to-fill (rect == container) breaks aspect. */
    @Test fun stretchMappingFailsTheFitAssertions() {
        val stretch = FittedRect(1080f, 1920f, 0f, 0f) // 1920x1080 video "fitted" by stretching
        val videoRatio = 1920f / 1080f
        val stretchRatio = stretch.width / stretch.height
        assertTrue(kotlin.math.abs(videoRatio - stretchRatio) > 0.1f)
    }

    @Test fun sessionDefaultsAreFitAndNeutralScale() {
        val session = PlayerSession()
        assertEquals(PlayerResizeMode.FIT, session.resizeMode)
        assertEquals(VideoScalePreset.BEST_FIT, session.videoScale)
    }
}
