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
        // vc201: this is once more ONE event with zoom = 2f, as before
        // vc200. vc200 split it into a two-event stream because its
        // per-event clamp capped one event at 1.5x; vc201 removed that
        // clamp (it discarded genuine travel — see pdfEventZoom), so a
        // single event spends its full ratio again and the anchor
        // property is pinned in its original single-event form.
        val step = pdfGestureStep(
            scale = 1f,
            offset = Offset.Zero,
            event = pdfEvent(
                pressed = 2,
                prev = 2,
                zoom = 2f,
                centroid = Offset(750f, 1000f)
            ),
            viewport = pdfViewport
        )
        assertEquals(2f, step.scale, 0.0001f)
        // The offset equals the double-tap formula to float precision,
        // so the components are compared with a tolerance, not exactly.
        val expectedOffset =
            clampPdfOffset(Offset((500f - 750f) * (2f - 1f), 0f), 2f, pdfViewport)
        assertEquals(expectedOffset.x, step.offset.x, 0.01f)
        assertEquals(expectedOffset.y, step.offset.y, 0.01f)
        assertTrue(step.spendsDrag)
    }

    // ---- vc201: pdfEventZoom (raw ratios; vc200's guards removed) ----

    @Test
    fun `pdf event zoom passes genuine ratios through untouched`() {
        // Sub-0.3% increments are real finger travel at high polling
        // rates; vc200's deadband dropped them permanently (each
        // event's ratio is measured from the previous event's span,
        // so a dropped increment is never repaid) — the zoom lag.
        assertEquals(1.002f, pdfEventZoom(1.002f), 0f)
        assertEquals(0.998f, pdfEventZoom(0.998f), 0f)
        assertEquals(1f, pdfEventZoom(1f), 0f)
        assertEquals(1.2f, pdfEventZoom(1.2f), 0.0001f)
        assertEquals(0.85f, pdfEventZoom(0.85f), 0.0001f)
        // A large one-event ratio is spent as reported; the only
        // bound is the viewer's overall 1..6 scale clamp in
        // pdfZoomTarget (vc200's 1.5x per-event clamp is gone).
        assertEquals(6f, pdfEventZoom(6f), 0f)
        assertEquals(0.1f, pdfEventZoom(0.1f), 0.0001f)
        // Degenerate ratios spend nothing instead of poisoning the scale.
        assertEquals(1f, pdfEventZoom(0f), 0f)
        assertEquals(1f, pdfEventZoom(-2f), 0f)
    }

    @Test
    fun `pdf slow pinch travel is spent in full`() {
        // THE vc201 headline pin: 200 events of 1.001 — every single
        // one of them inside vc200's 0.3% deadband, so vc200 spent
        // NONE of this travel and the view stayed at 1x while the
        // fingers travelled 22%. Raw spending must land on the full
        // product.
        var scale = 1f
        var offset = Offset.Zero
        repeat(200) {
            val step = pdfGestureStep(
                scale = scale,
                offset = offset,
                event = pdfEvent(pressed = 2, prev = 2, zoom = 1.001f),
                viewport = pdfViewport
            )
            scale = step.scale
            offset = step.offset
        }
        assertEquals(Math.pow(1.001, 200.0).toFloat(), scale, 0.005f)
        assertEquals(Offset.Zero, offset)
    }

    @Test
    fun `pdf pinch gain is proportional over a synthetic event stream`() {
        // Forty honest events of 1.03 must land on 1.03^40 — the span
        // ratio the fingers actually travelled, never a multiple of it
        // (the vc194 race multiplied raw per-event ratios, artefacts
        // included, straight into the scale).
        var scale = 1f
        var offset = Offset.Zero
        repeat(40) {
            val step = pdfGestureStep(
                scale = scale,
                offset = offset,
                event = pdfEvent(pressed = 2, prev = 2, zoom = 1.03f),
                viewport = pdfViewport
            )
            scale = step.scale
            offset = step.offset
        }
        val expected = Math.pow(1.03, 40.0).toFloat()
        assertEquals(expected, scale, 0.01f)
        assertTrue(scale < expected * 1.5f)
        // Centroid never moved and started at the centre: no drift.
        assertEquals(Offset.Zero, offset)
    }

    @Test
    fun `pdf pinch jitter stream stays bounded at the start scale`() {
        // High-polling-rate span jitter is zero-mean; under raw
        // accumulation (vc201) it is a bounded random walk around the
        // true scale, not a race: 200 alternating ±0.2% events end
        // within a fraction of a percent of 1. (vc200 pinned "exactly
        // 1 via the deadband"; the vc194 race this jitter was blamed
        // for was the transition artefacts, guarded since vc188.)
        var scale = 1f
        var offset = Offset.Zero
        repeat(200) { i ->
            val step = pdfGestureStep(
                scale = scale,
                offset = offset,
                event = pdfEvent(
                    pressed = 2,
                    prev = 2,
                    zoom = if (i % 2 == 0) 1.002f else 0.998f
                ),
                viewport = pdfViewport
            )
            scale = step.scale
            offset = step.offset
        }
        assertEquals(1f, scale, 0.01f)
        assertEquals(Offset.Zero, offset)
    }

    @Test
    fun `pdf single large event spends fully up to the overall scale clamp`() {
        // vc201: no per-event bound — one 6x event amid an honest
        // 1.05 stream spends its whole ratio, and only the viewer's
        // overall 1..6 scale range bounds the result. (vc200 pinned
        // the opposite: the event bounded to its 1.5x clamp.)
        var scale = 1f
        var offset = Offset.Zero
        fun stream(zoom: Float) {
            val step = pdfGestureStep(
                scale = scale,
                offset = offset,
                event = pdfEvent(pressed = 2, prev = 2, zoom = zoom),
                viewport = pdfViewport
            )
            scale = step.scale
            offset = step.offset
        }
        repeat(12) { stream(1.05f) }
        stream(6f)
        assertEquals(6f, scale, 0.001f)
        repeat(12) { stream(1.05f) }
        assertEquals(6f, scale, 0.001f)
    }

    // ---- vc201: PdfStepHoldback (one-event holdback) ----

    @Test
    fun `pdf holdback applies each step one event late and loses no travel`() {
        // A synthetic pinch driven through step + holdback exactly as
        // the handler drives it: each step is computed from the held
        // step's result and applied when the next event releases it.
        // After 40 events one step is still held (applied travel is
        // 39 events); one trailing genuine event releases it too, so
        // the total travel equals the raw product — the holdback
        // delays application by one event, it discards nothing
        // genuine.
        val holdback = PdfStepHoldback()
        var scale = 1f
        var offset = Offset.Zero
        fun drive(zoom: Float) {
            val held = holdback.pending
            val step = pdfGestureStep(
                scale = held?.scale ?: scale,
                offset = held?.offset ?: offset,
                event = pdfEvent(pressed = 2, prev = 2, zoom = zoom),
                viewport = pdfViewport
            )
            holdback.rotate(step)?.let {
                scale = it.scale
                offset = it.offset
            }
        }
        repeat(40) { drive(1.03f) }
        assertEquals(Math.pow(1.03, 39.0).toFloat(), scale, 0.01f)
        drive(1f)
        assertEquals(Math.pow(1.03, 40.0).toFloat(), scale, 0.01f)
        assertEquals(Offset.Zero, offset)
    }

    @Test
    fun `pdf holdback discards the held step on a transition`() {
        // The lift-off shape: genuine steps flow, one step is held,
        // then the finger count changes. The held step — computed
        // from the last two-finger event, whose measured span may
        // already be collapsing as the finger leaves — is discarded
        // unapplied, so release itself cannot move the view. This is
        // the protection vc200's per-event clamp provided, kept
        // without taxing any genuine event.
        val holdback = PdfStepHoldback()
        var scale = 1f
        var offset = Offset.Zero
        fun drive(zoom: Float) {
            val held = holdback.pending
            val step = pdfGestureStep(
                scale = held?.scale ?: scale,
                offset = held?.offset ?: offset,
                event = pdfEvent(pressed = 2, prev = 2, zoom = zoom),
                viewport = pdfViewport
            )
            holdback.rotate(step)?.let {
                scale = it.scale
                offset = it.offset
            }
        }
        repeat(10) { drive(1.1f) }
        val appliedBefore = scale
        assertEquals(Math.pow(1.1, 9.0).toFloat(), appliedBefore, 0.001f)
        holdback.discard()
        assertEquals(appliedBefore, scale, 0f)
        assertEquals(null, holdback.pending)
        // The next genuine step computes from the APPLIED state, not
        // from the discarded step's result.
        val step = pdfGestureStep(
            scale = scale,
            offset = offset,
            event = pdfEvent(pressed = 2, prev = 2, zoom = 1.1f),
            viewport = pdfViewport
        )
        assertEquals(appliedBefore * 1.1f, step.scale, 0.001f)
    }

    @Test
    fun `pdf centroid fixed point holds across a moving pinch stream`() {
        // The layer transform model (as in TextPinchTest): the content
        // point under the centroid before each event must land on
        // centroid + pan after it, event after event — the vc194
        // "visible region migrates while the fingers stay put" fault
        // is this property failing (there, via the column scrolling
        // under the layer; the handler now locks that out, and this
        // pins the step-level half of the property).
        fun contentAt(screen: Offset, scale: Float, offset: Offset): Offset =
            pdfCentre + (screen - pdfCentre - offset) / scale
        fun screenOf(content: Offset, scale: Float, offset: Offset): Offset =
            pdfCentre + (content - pdfCentre) * scale + offset

        var scale = 1.2f
        var offset = Offset(30f, -40f)
        var centroid = Offset(620f, 880f)
        val zooms = listOf(1.05f, 1.08f, 0.97f, 1.12f, 1.04f, 0.95f, 1.1f, 1.06f)
        for (zoom in zooms) {
            val pan = Offset(14f, -9f)
            val before = contentAt(centroid, scale, offset)
            val step = pdfGestureStep(
                scale = scale,
                offset = offset,
                event = pdfEvent(
                    pressed = 2,
                    prev = 2,
                    zoom = zoom,
                    pan = pan,
                    centroid = centroid
                ),
                viewport = pdfViewport
            )
            val after = screenOf(before, step.scale, step.offset)
            assertEquals(centroid.x + pan.x, after.x, 0.5f)
            assertEquals(centroid.y + pan.y, after.y, 0.5f)
            scale = step.scale
            offset = step.offset
            centroid += pan
        }
    }

    @Test
    fun `pdf no event stream can push the offset past the clamp bound`() {
        var scale = 3f
        var offset = Offset.Zero
        val maxX = pdfViewport.width * (3f - 1f) / 2f
        val maxY = pdfViewport.height * (3f - 1f) / 2f
        val pans = listOf(
            Offset(10000f, 0f), Offset(0f, 10000f), Offset(-10000f, -10000f),
            Offset(5000f, -8000f), Offset(-9999f, 12345f)
        )
        for (pan in pans) {
            val step = pdfGestureStep(
                scale = scale,
                offset = offset,
                event = pdfEvent(pressed = 2, prev = 2, pan = pan),
                viewport = pdfViewport
            )
            assertTrue(kotlin.math.abs(step.offset.x) <= maxX)
            assertTrue(kotlin.math.abs(step.offset.y) <= maxY)
            offset = step.offset
        }
    }

    @Test
    fun `pdf release events change nothing by themselves`() {
        // The lift-off artefact (vc194 snap on release): the 2-to-1
        // transition itself — even carrying a huge artefact zoom and
        // pan — is a pure no-op at the step level, and the last
        // two-finger event before it never reaches the view at all:
        // the handler's holdback discards it at the transition (see
        // `pdf holdback discards the held step on a transition`). So
        // ending the gesture cannot move the view — in vc201 exactly,
        // where vc200 could only bound the artefact's step to 1.5x.
        val start = pdfGestureStep(
            scale = 4f,
            offset = Offset(120f, -300f),
            event = pdfEvent(
                pressed = 1,
                prev = 2,
                zoom = 0.2f,
                pan = Offset(-450f, 300f),
                centroid = Offset(900f, 1900f)
            ),
            viewport = pdfViewport
        )
        assertEquals(4f, start.scale, 0f)
        assertEquals(Offset(120f, -300f), start.offset)
        assertFalse(start.spendsDrag)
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
