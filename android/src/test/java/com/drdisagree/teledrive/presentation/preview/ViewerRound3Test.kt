package com.drdisagree.teledrive.presentation.preview

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc186 round 3 (A3/A7/A8/A11): the pure logic behind the viewer fixes —
 * the tap-to-toggle state flip every player surface now routes through,
 * the linear header step + enablement the Previous/Next buttons use, the
 * text pinch's settle-into-scale commit, and the PDF zoom/clamp math the
 * gesture handler spends drags with. Gesture consumption itself is a
 * pointer-input behaviour and is argued in the round report, not here.
 */
class ViewerRound3Test {

    // ---- A3: tap-to-toggle ----

    @Test
    fun `a tap hides visible controls and the next tap shows them again`() {
        assertFalse(toggledControlsVisible(true))
        assertTrue(toggledControlsVisible(false))
        // Two taps return to the starting state on every surface.
        assertTrue(toggledControlsVisible(toggledControlsVisible(true)))
        assertFalse(toggledControlsVisible(toggledControlsVisible(false)))
    }

    // ---- vc188 Note 10: in-zip overlay header visibility ----

    @Test
    fun `in-zip header follows the controls state on media entries only`() {
        val image = ArchiveEntryPreview.Image("a.jpg", "/tmp/a.jpg", 0)
        val audio = ArchiveEntryPreview.Audio("a.mp3", "/tmp/a.mp3", 1)
        val video = ArchiveEntryPreview.Video("a.mp4", "/tmp/a.mp4", 2)
        for (media in listOf(image, audio, video)) {
            assertTrue(archiveOverlayHeaderVisible(media, overlayControlsVisible = true))
            assertFalse(archiveOverlayHeaderVisible(media, overlayControlsVisible = false))
        }
        // Non-media entries can never lose their header — the controls state
        // persists across entry switches, so a hidden-controls video swiped
        // away from must not strand a text/PDF/placeholder entry headerless.
        val text = ArchiveEntryPreview.Text("a.txt", "hello", 3)
        val pdf = ArchiveEntryPreview.Pdf("a.pdf", "/tmp/a.pdf", 4)
        val placeholder = ArchiveEntryPreview.VideoPlaceholder("b.mp4", 5, 4096L)
        for (other in listOf(text, pdf, placeholder)) {
            assertTrue(archiveOverlayHeaderVisible(other, overlayControlsVisible = true))
            assertTrue(archiveOverlayHeaderVisible(other, overlayControlsVisible = false))
        }
    }

    // ---- A11: header step target ----

    @Test
    fun `header step moves one page in the counter sequence`() {
        assertEquals(3, viewerStepTarget(currentPage = 4, pageCount = 47, delta = -1))
        assertEquals(5, viewerStepTarget(currentPage = 4, pageCount = 47, delta = 1))
    }

    @Test
    fun `header step is a no-op at the ends instead of wrapping`() {
        assertNull(viewerStepTarget(currentPage = 0, pageCount = 47, delta = -1))
        assertNull(viewerStepTarget(currentPage = 46, pageCount = 47, delta = 1))
        assertNull(viewerStepTarget(currentPage = 0, pageCount = 1, delta = 1))
        assertNull(viewerStepTarget(currentPage = 0, pageCount = 0, delta = 1))
        assertNull(viewerStepTarget(currentPage = 4, pageCount = 47, delta = 0))
    }

    // ---- A11: header enablement mirrors the step ----

    @Test
    fun `header buttons are enabled exactly where a step exists`() {
        for (count in 1..8) {
            for (page in 0 until count) {
                assertEquals(
                    viewerStepTarget(page, count, -1) != null,
                    viewerHasPreviousFile(page)
                )
                assertEquals(
                    viewerStepTarget(page, count, 1) != null,
                    viewerHasNextFile(page, count)
                )
            }
        }
        assertFalse(viewerHasNextFile(0, 0))
        assertFalse(viewerHasPreviousFile(0))
        assertTrue(viewerHasNextFile(0, 2))
    }

    // ---- A7: text pinch settle ----

    @Test
    fun `text pinch settles by committing the transient factor once`() {
        assertEquals(1f, settledTextScale(1f, 1f), 0f)
        assertEquals(2f, settledTextScale(1f, 2f), 0.001f)
        assertEquals(1.5f, settledTextScale(3f, 0.5f), 0.001f)
    }

    @Test
    fun `text pinch settle clamps to the shared persisted range`() {
        assertEquals(TEXT_PREVIEW_SCALE_MAX, settledTextScale(2f, 4f), 0f)
        assertEquals(TEXT_PREVIEW_SCALE_MIN, settledTextScale(1f, 0.1f), 0f)
        // A settle never produces a scale the buttons/persistence reject.
        assertEquals(
            clampTextPreviewScale(1.3f * 1.4f),
            settledTextScale(1.3f, 1.4f),
            0f
        )
    }

    // ---- A7/A8: PDF zoom target + offset clamp ----

    @Test
    fun `pdf zoom target multiplies and clamps to the viewer range`() {
        assertEquals(1f, pdfZoomTarget(1f, 1f), 0f)
        assertEquals(2f, pdfZoomTarget(1f, 2f), 0.001f)
        assertEquals(1f, pdfZoomTarget(2f, 0.1f), 0f)
        assertEquals(6f, pdfZoomTarget(4f, 4f), 0f)
    }

    @Test
    fun `pdf offset is locked at zero while unzoomed`() {
        val viewport = IntSize(1000, 2000)
        assertEquals(Offset.Zero, clampPdfOffset(Offset(300f, -500f), 1f, viewport))
        assertEquals(Offset.Zero, clampPdfOffset(Offset(-9999f, 9999f), 1f, viewport))
    }

    @Test
    fun `pdf offset clamps at the zoomed page edge`() {
        val viewport = IntSize(1000, 2000)
        // At scale 2 the layer may move at most half the viewport per axis.
        assertEquals(
            Offset(500f, -1000f),
            clampPdfOffset(Offset(900f, -4000f), 2f, viewport)
        )
        // Inside the range the offset passes through untouched — this is
        // what makes a zoomed pan "spend" the drag in the A8 handler, while
        // a pan already at the edge returns the current offset unchanged
        // and the handler leaves that drag for the pager.
        assertEquals(
            Offset(120f, -80f),
            clampPdfOffset(Offset(120f, -80f), 2f, viewport)
        )
        val atEdge = clampPdfOffset(Offset(500f, 0f), 2f, viewport)
        assertEquals(atEdge, clampPdfOffset(atEdge + Offset(50f, 0f), 2f, viewport))
    }

    // ---- vc188 Note 11: pdfGestureStep (transition guard + anchoring) ----

    private val pdfViewport = IntSize(1000, 2000)
    private val pdfCentre = Offset(500f, 1000f)

    private fun pdfEvent(
        pressed: Int,
        prev: Int,
        zoom: Float = 1f,
        pan: Offset = Offset.Zero,
        centroid: Offset = pdfCentre
    ) = PinchEvent(
        pressedCount = pressed,
        prevPressedCount = prev,
        zoom = zoom,
        pan = pan,
        centroid = centroid
    )

    @Test
    fun `pdf 2-to-1 transition event leaves the offset untouched`() {
        // The sticky-pan spike: on the transition the centroid teleports
        // to the remaining finger and calculatePan reports a huge pan.
        // The step must ignore the event entirely — no offset change, and
        // nothing spent (it falls through like an unspent drag).
        val step = pdfGestureStep(
            scale = 2f,
            offset = Offset(100f, -50f),
            event = pdfEvent(pressed = 1, prev = 2, pan = Offset(-450f, 300f)),
            viewport = pdfViewport
        )
        assertEquals(2f, step.scale, 0f)
        assertEquals(Offset(100f, -50f), step.offset)
        assertFalse(step.spendsDrag)
    }

    @Test
    fun `pdf 1-to-2 transition event contributes no zoom`() {
        val step = pdfGestureStep(
            scale = 1f,
            offset = Offset.Zero,
            event = pdfEvent(pressed = 2, prev = 1, zoom = 2.5f),
            viewport = pdfViewport
        )
        assertEquals(1f, step.scale, 0f)
        assertEquals(Offset.Zero, step.offset)
        assertFalse(step.spendsDrag)
    }

    @Test
    fun `pdf pinch anchors on the centroid like the double tap does`() {
        // Pinching x2 with the fingers at (750, 1000) must move the offset
        // by exactly what the double-tap handler computes for the same
        // focus: (centre - tap) x (target - 1), clamped.
        val step = pdfGestureStep(
            scale = 1f,
            offset = Offset.Zero,
            event = pdfEvent(pressed = 2, prev = 2, zoom = 2f, centroid = Offset(750f, 1000f)),
            viewport = pdfViewport
        )
        assertEquals(2f, step.scale, 0f)
        assertEquals(
            clampPdfOffset(Offset((500f - 750f) * (2f - 1f), 0f), 2f, pdfViewport),
            step.offset
        )
        assertTrue(step.spendsDrag)
    }

    @Test
    fun `pdf A8 spend rule is unchanged by the step extraction`() {
        // Scale 1, one finger: a swipe spends nothing and escapes.
        val swipe = pdfGestureStep(
            scale = 1f,
            offset = Offset.Zero,
            event = pdfEvent(pressed = 1, prev = 1, pan = Offset(120f, 0f)),
            viewport = pdfViewport
        )
        assertFalse(swipe.spendsDrag)
        assertEquals(Offset.Zero, swipe.offset)
        // Zoomed, one finger, pan inside the range: the transform spends it.
        val pan = pdfGestureStep(
            scale = 2f,
            offset = Offset.Zero,
            event = pdfEvent(pressed = 1, prev = 1, pan = Offset(50f, 0f)),
            viewport = pdfViewport
        )
        assertTrue(pan.spendsDrag)
        assertEquals(Offset(50f, 0f), pan.offset)
        // Zoomed but already clamped at the edge: the same pan spends
        // nothing, so the swipe still escapes to the pager.
        val atEdge = pdfGestureStep(
            scale = 2f,
            offset = Offset(500f, 0f),
            event = pdfEvent(pressed = 1, prev = 1, pan = Offset(50f, 0f)),
            viewport = pdfViewport
        )
        assertFalse(atEdge.spendsDrag)
        assertEquals(Offset(500f, 0f), atEdge.offset)
    }

    // ---- vc188 Note 11: placeholder ratio (cold scroll) ----

    @Test
    fun `pdf placeholder uses the real page ratio once dimensions are known`() {
        assertEquals(612f / 792f, pdfPlaceholderRatio(612, 792), 0.0001f)
        assertEquals(1f, pdfPlaceholderRatio(1000, 1000), 0f)
        // Falls back to the historical 0.7 guess only for unknown/broken dims.
        assertEquals(0.7f, pdfPlaceholderRatio(0, 792), 0f)
        assertEquals(0.7f, pdfPlaceholderRatio(612, 0), 0f)
        assertEquals(0.7f, pdfPlaceholderRatio(-612, -792), 0f)
    }
}
