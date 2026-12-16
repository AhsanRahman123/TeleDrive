package com.drdisagree.teledrive.presentation.preview

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test
import kotlin.math.abs

/**
 * vc238 item 14 — zoom buttons as first-class zoom. PLANTED FAILURES:
 * focal at Offset.Zero (page flies), clamp forcing short documents to
 * the top at any scale (vc237 RC3), percent truncated instead of
 * rounded, and a base-scale change recreating state at fit (RC4).
 */
class DocZoomButtonsTest {

    private val viewport = IntSize(1000, 2000)
    private val tall = IntSize(1000, 8000)
    private val short = IntSize(1000, 600)

    @Test
    fun `short document centres when zoomed and sits at top at fit`() {
        // vc239 slice B: this is the END of a continuous blend, not
        // a scale==1 special case — at 0.999/1.001 the offset is
        // within 1px of fit (DocZoomTest continuity), and by one
        // ladder rung (1.25) the short document is fully centred.
        val fit = docClampOffset(Offset(0f, 500f), 1f, short, viewport)
        assertEquals(0f, fit.y, 0f)
        val zoomed = docClampOffset(Offset(0f, 0f), 1.25f, short, viewport)
        // Scaled height 750 in a 2000 viewport: centred, not top-pinned.
        assertEquals((2000f - 750f) / 2f, zoomed.y, 0.01f)
        val midway = docClampOffset(Offset(0f, 0f), 1.118f, short, viewport)
        assertTrue(
            "blend is gradual, midway y=${midway.y}",
            midway.y > 0f && midway.y < (2000f - 600f * 1.118f) / 2f
        )
    }

    @Test
    fun `zoom in then out is an exact reverse on a tall document`() {
        val state = DocZoomState(1f)
        state.viewportSize = viewport
        state.contentSize = tall
        state.scale = 1.25f
        state.offset = Offset(-125f, -3000f)
        val startScale = state.scale
        val startOffset = state.offset
        state.zoomIn()
        state.zoomOut()
        assertEquals(startScale, state.scale, 0.0001f)
        assertEquals(startOffset.x, state.offset.x, 0.01f)
        assertEquals(startOffset.y, state.offset.y, 0.01f)
    }

    @Test
    fun `short document fit zoom in zoom out returns exactly to fit top`() {
        val state = DocZoomState(1f)
        state.viewportSize = viewport
        state.contentSize = short
        state.zoomIn()
        assertTrue(state.offset.y > 0f) // centred while zoomed
        state.zoomOut()
        assertEquals(1f, state.scale, 0.0001f)
        assertEquals(0f, state.offset.y, 0.01f)
    }

    @Test
    fun `first press after pinch snaps to the ladder`() {
        // Pinch left the total at 219%: in goes to the next rung
        // (244%), out to the rung below (195%), never 219 x 1.25.
        assertEquals(2.4414062f, docLadderTotal(2.19f, zoomIn = true), 0.0001f)
        assertEquals(1.953125f, docLadderTotal(2.19f, zoomIn = false), 0.0001f)
        assertEquals(1.25f, docLadderTotal(1f, zoomIn = true), 0.0001f)
        assertEquals(0.8f, docLadderTotal(1f, zoomIn = false), 0.0001f)
        // Bounds clamp to the total range.
        assertEquals(DOC_ZOOM_TOTAL_MAX, docLadderTotal(4.9f, zoomIn = true), 0.0001f)
        assertEquals(DOC_ZOOM_TOTAL_MIN, docLadderTotal(0.71f, zoomIn = false), 0.0001f)
    }

    @Test
    fun `percent is rounded not truncated`() {
        assertEquals(219, docZoomPercent(2.194f))
        assertEquals(220, docZoomPercent(2.1951f))
        assertEquals(100, docZoomPercent(1f))
        assertEquals(70, docZoomPercent(0.7f))
    }

    @Test
    fun `selection centre is the focal and stays stationary`() {
        val state = DocZoomState(1f)
        state.viewportSize = viewport
        state.contentSize = tall
        state.scale = 1f
        state.offset = Offset(0f, -3000f)
        // The selected word sits at screen (300, 400), off-centre.
        state.selectionCentre = { Offset(300f, 400f) }
        val focal = Offset(300f, 400f)
        val contentBefore = docScreenToContent(focal, state.scale, state.offset)
        state.zoomIn()
        val screenAfter = docContentToScreen(contentBefore, state.scale, state.offset)
        assertTrue(abs(screenAfter.x - focal.x) < 1f)
        assertTrue(abs(screenAfter.y - focal.y) < 1f)
    }

    @Test
    fun `visible centre focal excludes the header`() {
        val state = DocZoomState(1f)
        state.viewportSize = viewport
        state.contentSize = tall
        state.headerInsetPx = 200f
        val focal = state.buttonFocal()
        assertEquals(500f, focal.x, 0.01f)
        assertEquals(200f + (2000f - 200f) / 2f, focal.y, 0.01f)
    }

    @Test
    fun `base scale change preserves total and offset`() {
        val state = DocZoomState(1f)
        state.viewportSize = viewport
        state.contentSize = tall
        state.scale = 2f
        state.offset = Offset(-500f, -3000f)
        state.updateBaseScale(1.25f)
        assertEquals(2f, state.totalScale, 0.0001f)
        assertEquals(Offset(-500f, -3000f), state.offset)
    }

    @Test
    fun `animation interpolation keeps the focal stationary at every step`() {
        val focal = Offset(300f, 400f)
        val startScale = 1f
        val startOffset = Offset(0f, -3000f)
        val contentPoint = docScreenToContent(focal, startScale, startOffset)
        for (fraction in listOf(0.25f, 0.5f, 0.75f, 1f)) {
            val step = docZoomInterpolate(
                startScale = startScale,
                startOffset = startOffset,
                targetScale = 1.25f,
                fraction = fraction,
                focal = focal,
                baseScale = 1f,
                contentSize = tall,
                viewportSize = viewport
            )
            val screen = docContentToScreen(contentPoint, step.scale, step.offset)
            assertTrue("fraction $fraction x", abs(screen.x - focal.x) < 1f)
            assertTrue("fraction $fraction y", abs(screen.y - focal.y) < 1f)
        }
        val end = docZoomInterpolate(
            startScale, startOffset, 1.25f, 1f, focal, 1f, tall, viewport
        )
        assertEquals(1.25f, end.scale, 0.0001f)
    }

    @OptIn(ExperimentalCoroutinesApi::class)
    @Test
    fun `rapid double press accumulates two rungs`() = runTest {
        val state = DocZoomState(1f)
        state.viewportSize = viewport
        state.contentSize = tall
        state.animateZoom(this, zoomIn = true)
        // Second press before the first animation lands: it must
        // ladder from the pending rung, not re-target the same one.
        state.animateZoom(this, zoomIn = true)
        advanceTimeBy(1_000L)
        runCurrent()
        assertEquals(1.5625f, state.totalScale, 0.001f)
        // And a rapid in+out pair reverses exactly.
        state.animateZoom(this, zoomIn = true)
        state.animateZoom(this, zoomIn = false)
        advanceTimeBy(1_000L)
        runCurrent()
        assertEquals(1.5625f, state.totalScale, 0.001f)
    }

    @Test
    fun `large text ladder snaps caps and reverses`() {
        // After a pinch to 219% the pill snaps to rungs, capped at
        // the font-scale maximum (300%), never 219 x 1.25.
        assertEquals(2.4414062f, largeTextLadderTotal(2.19f, true), 0.0001f)
        assertEquals(1.953125f, largeTextLadderTotal(2.19f, false), 0.0001f)
        assertEquals(3f, largeTextLadderTotal(2.4414062f, true), 0.0001f)
        assertEquals(2.4414062f, largeTextLadderTotal(3f, false), 0.0001f)
        assertEquals(0.7f, largeTextLadderTotal(0.8f, false), 0.0001f)
        assertEquals(0.8f, largeTextLadderTotal(0.7f, true), 0.0001f)
    }

    @Test
    fun `large text restore offset preserves the visible fraction`() {
        // First visible chunk was 40% scrolled at the old size; at the
        // new chunk height the restore offset is 40% of that height.
        assertEquals(400, largeTextRestoreOffsetPx(0.4f, 1000))
        assertEquals(0, largeTextRestoreOffsetPx(0f, 1000))
        assertEquals(999, largeTextRestoreOffsetPx(1f, 1000).coerceAtMost(999))
    }
}
