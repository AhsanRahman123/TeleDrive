package com.drdisagree.teledrive.presentation.preview

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.IntSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import kotlin.math.abs
import org.junit.Test
import com.drdisagree.teledrive.presentation.components.scrollbarScrollOffsetForThumb
import com.drdisagree.teledrive.presentation.components.scrollbarThumbGeometry

/**
 * vc237 — the pure core behind the document viewers' browser-grade zoom
 * (DocZoom.kt): focal-anchored pinch, pan/scroll clamps, total-zoom
 * bounds, selection-glue geometry, and line-break invariance.
 *
 * PLANTED-FAILURE DISCIPLINE (each property names the break that turns
 * it red):
 *  - focal fixed-point: dropping the centroid anchor (scaling about the
 *    origin, the naive graphicsLayer) misses by hundreds of px;
 *  - glue: placing the highlight from a settled snapshot instead of the
 *    live transform (the vc228 PDF defect) leaves it at the old screen
 *    rect while the words move — the glue test measures exactly that
 *    distance;
 *  - line-break invariance: making the layout width a function of the
 *    scale (font-size zoom) changes the width the text wraps at.
 */
class DocZoomTest {

    private val viewport = IntSize(1000, 2000)
    // A tall document laid out at the viewport width, as DocZoomSurface
    // measures it: width == viewport width, height far beyond it.
    private val content = IntSize(1000, 8000)

    private fun event(
        pressed: Int = 2,
        prev: Int = 2,
        zoom: Float = 1f,
        pan: Offset = Offset.Zero,
        centroid: Offset = Offset(500f, 1000f)
    ) = PinchEvent(
        pressedCount = pressed,
        prevPressedCount = prev,
        zoom = zoom,
        pan = pan,
        centroid = centroid
    )

    // ---- line-break invariance (the no-reflow law) ----

    @Test
    fun `layout width and line breaks are invariant across zoom levels`() {
        // The document is measured at the viewport width at EVERY zoom:
        // fit, deep in, and zoomed out below fit. Same layout width =>
        // same wrap points => same line count and word positions; only
        // the layer transform changes. PLANTED FAILURE: returning
        // (viewportWidth / scale) or (viewportWidth * scale) here — the
        // font-zoom mechanism — turns this red immediately.
        for (scale in listOf(0.23f, 0.7f, 1f, 1.25f, 2.5f, 5f)) {
            assertEquals(
                "layout width at scale=$scale",
                viewport.width,
                docLayoutWidthPx(viewport.width, scale)
            )
        }
        // And a zoom step never changes the content size it clamps
        // against: the step is a pure transform over the fixed layout.
        val step = docZoomStep(
            scale = 1f,
            offset = Offset(0f, -3000f),
            event = event(zoom = 2f),
            baseScale = 1f,
            contentSize = content,
            viewportSize = viewport
        )
        assertEquals(2f, step.scale, 0f)
        // Content height in screen space is exactly scale x layout
        // height — no re-layout grew or shrank the document.
        assertEquals(
            content.height * 2f,
            docContentToScreen(Offset(0f, content.height.toFloat()), step.scale, step.offset).y -
                docContentToScreen(Offset.Zero, step.scale, step.offset).y,
            0.01f
        )
    }

    // ---- focal pinch maths ----

    @Test
    fun `pinch keeps the content point under the centroid fixed`() {
        // For every combination: the content point under the centroid
        // before the event lands on centroid + pan after it. PLANTED
        // FAILURE: scaling about the origin (offset unchanged) or about
        // the centre misses this by (centroid x (zoom-1)) — hundreds of
        // px on this grid; the anchored formula misses by <0.01px.
        for (scale in listOf(0.7f, 1f, 2f, 4f)) {
            for (zoom in listOf(0.6f, 0.9f, 1.1f, 1.8f)) {
                for (centroid in listOf(
                    Offset(100f, 200f), Offset(500f, 1000f),
                    Offset(900f, 1800f), Offset(0f, 0f)
                )) {
                    val offset = docClampOffset(
                        Offset(-200f, -2500f), scale, content, viewport
                    )
                    val pan = Offset(15f, -10f)
                    val underFingers = docScreenToContent(centroid, scale, offset)
                    val step = docZoomStep(
                        scale, offset,
                        event(zoom = zoom, pan = pan, centroid = centroid),
                        baseScale = 1f,
                        contentSize = content,
                        viewportSize = viewport
                    )
                    // Only assert the fixed point where the clamp did
                    // not legitimately override it (content edge).
                    val unclamped = centroid + pan - underFingers * step.scale
                    if (docClampOffset(unclamped, step.scale, content, viewport) == unclamped) {
                        val after = docContentToScreen(underFingers, step.scale, step.offset)
                        assertEquals(
                            "x scale=$scale zoom=$zoom centroid=$centroid",
                            centroid.x + pan.x, after.x, 0.01f
                        )
                        assertEquals(
                            "y scale=$scale zoom=$zoom centroid=$centroid",
                            centroid.y + pan.y, after.y, 0.01f
                        )
                    }
                }
            }
        }
    }

    @Test
    fun `pinch clamps at the deep total and the floor, without drift`() {
        // Base 1: transform may reach 5 (deep, past the recording's
        // ~4x) and no further; pushing against the clamp spends nothing
        // and does not drift the offset.
        var scale = 1f
        var offset = Offset(0f, -1000f)
        repeat(20) {
            val step = docZoomStep(
                scale, offset, event(zoom = 1.5f),
                baseScale = 1f, contentSize = content, viewportSize = viewport
            )
            scale = step.scale
            offset = step.offset
        }
        assertEquals(DOC_ZOOM_TOTAL_MAX, scale, 0f)
        val atMax = docZoomStep(
            scale, offset, event(zoom = 1.5f),
            baseScale = 1f, contentSize = content, viewportSize = viewport
        )
        assertFalse(atMax.spendsDrag)
        assertEquals(offset, atMax.offset)

        // Zooming back out returns through fit to the 0.7 total floor.
        repeat(40) {
            val step = docZoomStep(
                scale, offset, event(zoom = 0.6f),
                baseScale = 1f, contentSize = content, viewportSize = viewport
            )
            scale = step.scale
            offset = step.offset
        }
        assertEquals(DOC_ZOOM_TOTAL_MIN, scale, 0.001f)
        // Below fit the narrower page centres horizontally.
        assertEquals((viewport.width - content.width * scale) / 2f, offset.x, 0.01f)
    }

    @Test
    fun `a large base size still zooms out to the same total floor`() {
        // Document opened at the old persisted 300% base: transform 1 is
        // total 3, pinch-out reaches total 0.7 (transform 0.7/3), and
        // pinch-in caps at total 5 — the range is on the TOTAL, so no
        // opening size traps the reader.
        val range = docTransformScaleRange(baseScale = 3f)
        assertEquals(DOC_ZOOM_TOTAL_MIN / 3f, range.start, 0.001f)
        assertEquals(DOC_ZOOM_TOTAL_MAX / 3f, range.endInclusive, 0.001f)
        assertEquals(range.start, clampDocTransformScale(0.01f, baseScale = 3f), 0f)
        assertEquals(range.endInclusive, clampDocTransformScale(99f, baseScale = 3f), 0f)
    }

    @Test
    fun `transition and deadband events spend nothing`() {
        val offset = Offset(-100f, -500f)
        // Second finger landing / leaving: placement artefacts.
        assertFalse(
            docZoomStep(
                2f, offset, event(pressed = 2, prev = 1, zoom = 3f, pan = Offset(400f, 400f)),
                1f, content, viewport
            ).spendsDrag
        )
        assertFalse(
            docZoomStep(
                2f, offset, event(pressed = 1, prev = 2, zoom = 0.4f, pan = Offset(-400f, 0f)),
                1f, content, viewport
            ).spendsDrag
        )
        // Sub-deadband zoom jitter with no pan: nothing.
        val jitter = docZoomStep(2f, offset, event(zoom = 1.002f), 1f, content, viewport)
        assertFalse(jitter.spendsDrag)
        assertEquals(2f, jitter.scale, 0f)
        assertEquals(offset, jitter.offset)
    }

    // ---- pan / scroll clamps ----

    @Test
    fun `one finger pan scrolls at fit and pans while zoomed, clamped to the content`() {
        // At fit: vertical drag scrolls the tall document; horizontal
        // drag moves nothing (page exactly viewport-wide, x locked).
        val scrolled = docZoomStep(
            1f, Offset.Zero,
            event(pressed = 1, prev = 1, pan = Offset(300f, -800f)),
            1f, content, viewport
        )
        assertTrue(scrolled.spendsDrag)
        assertEquals(Offset(0f, -800f), scrolled.offset)

        // Scroll clamps at the document end: offset.y >= viewport - height.
        val atEnd = docZoomStep(
            1f, Offset(0f, -5900f),
            event(pressed = 1, prev = 1, pan = Offset(0f, -5000f)),
            1f, content, viewport
        )
        assertEquals(Offset(0f, -6000f), atEnd.offset)
        // Already at the edge, a further drag spends nothing (the
        // gesture is left for whoever else wants it).
        val pastEnd = docZoomStep(
            1f, atEnd.offset,
            event(pressed = 1, prev = 1, pan = Offset(0f, -100f)),
            1f, content, viewport
        )
        assertFalse(pastEnd.spendsDrag)

        // Zoomed 2.5x: both axes pan, clamped to the scaled content.
        val panned = docZoomStep(
            2.5f, Offset(-500f, -5000f),
            event(pressed = 1, prev = 1, pan = Offset(-10000f, 10000f)),
            1f, content, viewport
        )
        assertEquals(
            Offset(viewport.width - content.width * 2.5f, 0f),
            panned.offset
        )
    }

    // ---- vc239 slice B: small-document zoom must not stick ----

    @Test
    fun `clamp is continuous across fit for a short document`() {
        // PLANTED FAILURE: restoring the scale==1 top special case
        // (y=0 only at exactly fit, centred either side) makes the
        // 0.999/1.001 offsets jump ~half the viewport from the fit
        // offset and turns this red. The clamp must move <1px per
        // 0.001 of scale across fit, on both axes.
        val short = IntSize(1000, 600)
        val below = docClampOffset(Offset.Zero, 0.999f, short, viewport)
        val atFit = docClampOffset(Offset.Zero, 1f, short, viewport)
        val above = docClampOffset(Offset.Zero, 1.001f, short, viewport)
        assertTrue("y below->fit ${below.y} -> ${atFit.y}", abs(below.y - atFit.y) < 1f)
        assertTrue("y fit->above ${atFit.y} -> ${above.y}", abs(above.y - atFit.y) < 1f)
        assertTrue("x below->fit ${below.x} -> ${atFit.x}", abs(below.x - atFit.x) < 1f)
        assertTrue("x fit->above ${atFit.x} -> ${above.x}", abs(above.x - atFit.x) < 1f)
        assertEquals(0f, atFit.y, 0.01f)
    }

    @Test
    fun `short document zoom round trip returns the anchor at every base`() {
        // Bases 0.7 (Pranto's phone), 1 and 2: fit is transform 1 at
        // every base. Zooming in three rungs and back out must land
        // on the exact starting offset (<2px), with the word back
        // where it started — no top snap, no drift. The transform
        // leg runs at every base; the BUTTON leg runs at 0.7 and 1,
        // whose totals are ladder rungs (2.0 is not a rung — button
        // steps from it land on 1.953, the ladder's own rule).
        val short = IntSize(1000, 600)
        val ink = Rect(136f, 200f, 240f, 240f)
        val wordCentre = Offset(188f, 220f)
        for (base in listOf(0.7f, 1f, 2f)) {
            var scale = 1f
            var offset = Offset.Zero
            val startScreen = docContentToScreen(wordCentre, scale, offset)
            for (target in listOf(1.25f, 1.5625f, 1.953125f, 1.5625f, 1.25f, 1f)) {
                val step = docZoomTo(
                    scale, offset, target, Offset(500f, 1000f), base,
                    short, viewport, ink
                )
                scale = step.scale
                offset = step.offset
            }
            assertEquals("base $base scale", 1f, scale, 0.001f)
            assertTrue(
                "base $base offset $offset",
                abs(offset.x) < 2f && abs(offset.y) < 2f
            )
            val endScreen = docContentToScreen(wordCentre, scale, offset)
            assertTrue(
                "base $base anchor $startScreen -> $endScreen",
                (endScreen - startScreen).getDistance() < 2f
            )
        }
        for (base in listOf(0.7f, 1f)) {
            val state = DocZoomState(initialBaseScale = base)
            state.viewportSize = viewport
            state.contentSize = short
            state.inkBounds = ink
            repeat(3) { state.zoomIn() }
            assertTrue("base $base button zoomed", state.scale > 1.7f)
            repeat(3) { state.zoomOut() }
            assertEquals("base $base button scale", 1f, state.scale, 0.001f)
            assertTrue(
                "base $base button offset ${state.offset}",
                abs(state.offset.x) < 2f && abs(state.offset.y) < 2f
            )
        }
    }

    @Test
    fun `short line ink is never walked off the left edge`() {
        // One short line in a full-width layout: centre-focal button
        // zoom solved offset.x=-750 at 2.5x, walking the word off
        // screen. With the ink bounds known, the clamp keeps the
        // whole ink inside the viewport whenever it fits.
        val short = IntSize(1000, 600)
        val ink = Rect(136f, 200f, 240f, 240f)
        val step = docZoomTo(
            scale = 1f, offset = Offset.Zero, targetScale = 2.5f,
            focal = Offset(500f, 1000f), baseScale = 1f,
            contentSize = short, viewportSize = viewport, inkBounds = ink
        )
        val inkLeft = ink.left * step.scale + step.offset.x
        val inkRight = ink.right * step.scale + step.offset.x
        assertTrue("ink left $inkLeft", inkLeft >= 0f)
        assertTrue("ink right $inkRight", inkRight <= viewport.width.toFloat())
    }

    @Test
    fun `reset to fit lands a short document exactly at the top`() {
        val state = DocZoomState(initialBaseScale = 0.7f)
        state.viewportSize = viewport
        state.contentSize = IntSize(1000, 600)
        state.scale = 2f
        state.offset = Offset(-300f, 400f)
        state.resetToFit()
        assertEquals(1f, state.scale, 0f)
        assertEquals(Offset.Zero, state.offset)
    }

    @Test
    fun `one chrome owner page across every pager frame`() {
        // Mid-transition currentPage flips at the halfway point
        // while settledPage stays on the outgoing page: the title,
        // counter and zoom pill must keep exactly one owner (the
        // settled page) at every frame, and every neighbour page is
        // blank chrome-wise (no second pill, no spinner page).
        for (current in listOf(1, 2, 3)) {
            assertEquals(2, viewerChromeOwnerPage(settledPage = 2, pageCount = 5))
            val owners = (0 until 5).count {
                viewerPageShowsChrome(it, settledPage = 2, pageCount = 5)
            }
            assertEquals("current=$current owners", 1, owners)
            assertTrue(viewerPageShowsChrome(2, settledPage = 2, pageCount = 5))
            assertFalse(
                "neighbour current=$current blank",
                viewerPageShowsChrome(current, settledPage = 2, pageCount = 5) &&
                    current != 2
            )
        }
        // Owner is always a real page, even if settled reports past
        // the end while the list shrinks.
        assertEquals(4, viewerChromeOwnerPage(settledPage = 9, pageCount = 5))
        assertEquals(0, viewerChromeOwnerPage(settledPage = -1, pageCount = 5))
    }

    @Test
    fun `a short document top-aligns at fit and centres when zoomed`() {
        val short = IntSize(1000, 600)
        assertEquals(
            Offset(0f, 0f),
            docClampOffset(Offset(0f, -400f), 1f, short, viewport)
        )
        // vc238 item 14: zoomed in 3x the scaled height (1800) is
        // still under the viewport (2000), so the document CENTRES
        // vertically (vc237 forced the top, snapping the page on
        // every button press) while panning horizontally as usual.
        assertEquals(
            Offset(-500f, 100f),
            docClampOffset(Offset(-500f, -200f), 3f, short, viewport)
        )
        // At 4x the scaled height (2400) passes the viewport and the
        // same document pans vertically too.
        assertEquals(
            Offset(-500f, -200f),
            docClampOffset(Offset(-500f, -200f), 4f, short, viewport)
        )
    }

    // ---- selection glue geometry ----

    @Test
    fun `selection rect rides the live transform through zoom and pan`() {
        // A selected word's rect in content space (where the
        // SelectionContainer draws its highlight, inside the layer).
        val wordLeft = 200f
        val wordTop = 3400f
        val wordRight = 420f
        val wordBottom = 3460f

        var scale = 1f
        var offset = Offset(0f, -3000f)
        fun screenRect(): List<Offset> = listOf(
            docContentToScreen(Offset(wordLeft, wordTop), scale, offset),
            docContentToScreen(Offset(wordRight, wordBottom), scale, offset)
        )
        val atFit = screenRect()
        assertEquals(Offset(200f, 400f), atFit[0])
        assertEquals(Offset(420f, 460f), atFit[1])

        // Pinch deep in, focal on the word, then pan: the highlight
        // rect must still bracket exactly the same content rect —
        // width/height scaled by the zoom, position by the transform.
        val zoomed = docZoomStep(
            scale, offset,
            event(zoom = 3f, centroid = Offset(310f, 430f)),
            baseScale = 1f, contentSize = content, viewportSize = viewport
        )
        scale = zoomed.scale
        offset = zoomed.offset
        val panned = docZoomStep(
            scale, offset,
            event(pressed = 1, prev = 1, pan = Offset(-120f, 80f)),
            baseScale = 1f, contentSize = content, viewportSize = viewport
        )
        scale = panned.scale
        offset = panned.offset

        val after = screenRect()
        assertEquals((wordRight - wordLeft) * scale, after[1].x - after[0].x, 0.01f)
        assertEquals((wordBottom - wordTop) * scale, after[1].y - after[0].y, 0.01f)
        // Inverse-transforming the screen rect returns the word's exact
        // content rect: highlight and glyphs cannot disagree.
        assertEquals(
            Offset(wordLeft, wordTop),
            docScreenToContent(after[0], scale, offset)
        )
        assertEquals(
            Offset(wordRight, wordBottom),
            docScreenToContent(after[1], scale, offset)
        )
        // PLANTED FAILURE (the vc228 settled-snapshot defect): a
        // highlight placed from the pre-gesture transform would still
        // sit at atFit — measurably off the words after this gesture.
        // This distance is what the glue eliminates; if the placement
        // ever stops reading the live transform, the rect stops moving
        // with the words and this assertion's premise inverts.
        assertTrue(
            "highlight must move with the words, not stay at the settled rect",
            (after[0] - atFit[0]).getDistance() > 100f
        )

        // Pinch back out to fit: the rect returns to its fit position
        // (two-way door — zoom in and out are exact inverses here).
        val back = docZoomTo(
            scale, offset,
            targetScale = 1f,
            focal = Offset(310f, 430f),
            baseScale = 1f, contentSize = content, viewportSize = viewport
        )
        val restoredTop = docContentToScreen(
            Offset(wordLeft, wordTop), back.scale, back.offset
        )
        // Same size as at fit, and the word is back under the focal
        // point's content position (pan history aside, size is exact).
        assertEquals(1f, back.scale, 0f)
        assertEquals(
            wordRight - wordLeft,
            docContentToScreen(Offset(wordRight, wordTop), back.scale, back.offset).x -
                restoredTop.x,
            0.01f
        )
    }

    // ---- pill steps / state ----

    @Test
    fun `pill steps multiply and divide the total, clamped at both ends`() {
        val state = DocZoomState(initialBaseScale = 1f)
        state.viewportSize = viewport
        state.contentSize = content
        assertEquals(1f, state.totalScale, 0f)
        assertFalse(state.isZoomed)
        state.zoomIn()
        assertEquals(TEXT_ZOOM_STEP_FACTOR, state.totalScale, 0.001f)
        assertTrue(state.isZoomed)
        state.zoomOut()
        assertEquals(1f, state.totalScale, 0.001f)
        repeat(30) { state.zoomIn() }
        assertEquals(DOC_ZOOM_TOTAL_MAX, state.totalScale, 0.001f)
        repeat(60) { state.zoomOut() }
        assertEquals(DOC_ZOOM_TOTAL_MIN, state.totalScale, 0.001f)
    }

    @Test
    fun `reset to fit keeps the reading position`() {
        val state = DocZoomState(initialBaseScale = 1.25f)
        state.viewportSize = viewport
        state.contentSize = content
        state.scale = 3f
        state.offset = Offset(-800f, -9000f)
        state.resetToFit()
        assertEquals(1f, state.scale, 0f)
        assertEquals(1.25f, state.totalScale, 0f)
        // x back to the fit lock, y clamped into the fit scroll range
        // (never past the document end, never floating).
        assertEquals(0f, state.offset.x, 0f)
        assertTrue(state.offset.y in -6000f..0f)
    }

    // ---- vc260 slice C: inset-aware clamp / reset / go-to / scrollbar ----

    // Status+bar over the top, nav+zoom-pill over the bottom.
    private val topInset = 300f
    private val bottomInset = 200f
    // Visible band: 2000 - 300 - 200 = 1500px.

    @Test
    fun `inset clamp keeps tall document below header at 0_7 1 and 5`() {
        // PLANTED FAILURE: the old clamp (offset.y max 0, header
        // clearance as in-layer padding) lets the top lines sit
        // under the opaque bar at 70% — max y here must be the
        // top inset at EVERY scale, and the bottom bound must
        // keep the content end above the bottom inset.
        for (scale in listOf(0.7f, 1f, 5f)) {
            val atTop = docClampOffset(
                Offset(0f, 10_000f), scale, content, viewport,
                null, topInset, bottomInset
            )
            assertEquals("scale $scale top", topInset, atTop.y, 0.01f)
            val atBottom = docClampOffset(
                Offset(0f, -100_000f), scale, content, viewport,
                null, topInset, bottomInset
            )
            assertEquals(
                "scale $scale bottom",
                viewport.height - bottomInset - content.height * scale,
                atBottom.y, 0.01f
            )
            // A pan past the top spends nothing once at the bound.
            val past = docZoomStep(
                scale, atTop,
                event(pressed = 1, prev = 1, pan = Offset(0f, 500f)),
                baseScale = 1f, contentSize = content,
                viewportSize = viewport,
                topInsetPx = topInset, bottomInsetPx = bottomInset
            )
            assertEquals("scale $scale past top", topInset, past.offset.y, 0.01f)
        }
    }

    @Test
    fun `inset clamp short document rests below header and centres in visible band`() {
        val short = IntSize(1000, 200)
        // At fit (transform 1, whatever the base total — 0.7
        // included): first line below the bar, exactly topInset.
        assertEquals(
            topInset,
            docClampOffset(
                Offset.Zero, 1f, short, viewport, null, topInset, bottomInset
            ).y,
            0.01f
        )
        // Zoomed out to 0.7 transform and in to 5: still short
        // (140 / 1000 scaled vs 1500 visible), centred in the
        // VISIBLE band, never under the bar.
        for (scale in listOf(0.7f, 5f)) {
            val y = docClampOffset(
                Offset.Zero, scale, short, viewport, null, topInset, bottomInset
            ).y
            val centre = topInset + (1500f - short.height * scale) / 2f
            assertEquals("scale $scale centre", centre, y, 0.01f)
            assertTrue("scale $scale below header", y >= topInset)
        }
        // Continuity across fit with insets (vc239 slice B law).
        val below = docClampOffset(
            Offset.Zero, 0.999f, short, viewport, null, topInset, bottomInset
        )
        val above = docClampOffset(
            Offset.Zero, 1.001f, short, viewport, null, topInset, bottomInset
        )
        assertTrue(abs(below.y - topInset) < 1f)
        assertTrue(abs(above.y - topInset) < 1f)
    }

    @Test
    fun `inset reset lands short at visible top and tall in visible range`() {
        val short = IntSize(1000, 600)
        assertEquals(
            topInset,
            docResetOffset(
                Offset(-300f, 400f), short, viewport, null, topInset, bottomInset
            ).y,
            0.01f
        )
        val tallReset = docResetOffset(
            Offset(0f, -100_000f), content, viewport, null, topInset, bottomInset
        )
        assertEquals(
            viewport.height - bottomInset - content.height,
            tallReset.y, 0.01f
        )
        // State path: reset-to-fit with insets reported.
        val state = DocZoomState(initialBaseScale = 0.7f)
        state.viewportSize = viewport
        state.contentSize = short
        state.topInsetPx = topInset
        state.bottomInsetPx = bottomInset
        state.scale = 2f
        state.offset = Offset(-300f, 400f)
        state.resetToFit()
        assertEquals(1f, state.scale, 0f)
        assertEquals(topInset, state.offset.y, 0.01f)
    }

    @Test
    fun `go-to targets are the clamp bounds tall and short`() {
        for (scale in listOf(0.7f, 1f, 5f)) {
            val top = docGoToTopOffset(
                Offset(-100f, -3000f), scale, content, viewport,
                null, topInset, bottomInset
            )
            assertEquals("scale $scale go top", topInset, top.y, 0.01f)
            val bottom = docGoToBottomOffset(
                Offset(-100f, -3000f), scale, content, viewport,
                null, topInset, bottomInset
            )
            assertEquals(
                "scale $scale go bottom",
                viewport.height - bottomInset - content.height * scale,
                bottom.y, 0.01f
            )
        }
        // Short: both targets are the resting position.
        val short = IntSize(1000, 200)
        val rest = docClampOffset(
            Offset.Zero, 1f, short, viewport, null, topInset, bottomInset
        )
        assertEquals(
            rest.y,
            docGoToTopOffset(
                Offset.Zero, 1f, short, viewport, null, topInset, bottomInset
            ).y,
            0.01f
        )
        assertEquals(
            rest.y,
            docGoToBottomOffset(
                Offset.Zero, 1f, short, viewport, null, topInset, bottomInset
            ).y,
            0.01f
        )
    }

    @Test
    fun `scrollbar fraction maps offset range through shared geometry`() {
        val scale = 1f
        val range = docVerticalOffsetRange(
            scale, content, viewport, topInset, bottomInset
        )
        assertEquals(topInset, range.endInclusive, 0.01f)
        assertEquals(
            viewport.height - bottomInset - content.height,
            range.start, 0.01f
        )
        val span = range.endInclusive - range.start
        // Top / middle / bottom scroll distances.
        assertEquals(0f, docScrollOffsetPx(range.endInclusive, range), 0.01f)
        assertEquals(span, docScrollOffsetPx(range.start, range), 0.01f)
        assertEquals(
            span / 2f,
            docScrollOffsetPx(range.endInclusive - span / 2f, range),
            0.01f
        )
        // Inverse is exact and clamps outside the range.
        assertEquals(
            range.start, docOffsetYForScrollPx(span + 999f, range), 0.01f
        )
        assertEquals(
            range.endInclusive, docOffsetYForScrollPx(-999f, range), 0.01f
        )
        // Shared thumb geometry over the visible band: thumb at
        // track top at scroll 0, at track bottom at full scroll,
        // sized visible/scaled-content.
        val visible = 1500
        val scaledContent = content.height
        val atTop = scrollbarThumbGeometry(scaledContent, visible, 0)
        assertTrue(atTop.visible)
        assertEquals(0f, atTop.offsetFraction, 0.001f)
        assertEquals(
            visible.toFloat() / scaledContent, atTop.sizeFraction, 0.001f
        )
        val atBottom = scrollbarThumbGeometry(
            scaledContent, visible, span.toInt()
        )
        assertEquals(
            1f - atBottom.sizeFraction, atBottom.offsetFraction, 0.001f
        )
        // Drag inverse: thumb at half travel -> half the scroll
        // range -> offset.y halfway between the bounds.
        val halfScroll = scrollbarScrollOffsetForThumb(
            thumbOffsetFraction = (1f - atTop.sizeFraction) / 2f,
            sizeFraction = atTop.sizeFraction,
            contentSize = scaledContent,
            viewportSize = visible
        )
        assertEquals(span / 2f, halfScroll, 1f)
        assertEquals(
            range.endInclusive - span / 2f,
            docOffsetYForScrollPx(halfScroll, range),
            1f
        )
        // Short document: no scroll range, scrollbar hidden.
        val shortRange = docVerticalOffsetRange(
            1f, IntSize(1000, 200), viewport, topInset, bottomInset
        )
        assertEquals(shortRange.start, shortRange.endInclusive, 0.01f)
        assertFalse(scrollbarThumbGeometry(200, visible, 0).visible)
    }

    @Test
    fun `opening landing puts tall document top below header`() {
        // vc260 emulator failure (DocScrollChromeHostTest): the
        // opening effect bare-clamped the fresh offset, and 0 is
        // already inside the tall clamp range (max = topInset), so
        // the document opened at offset.y 0 with its first lines
        // under the opaque bar. The landing must place the top at
        // the inset; later inset changes keep a top-sitting
        // document glued to the top and never yank a mid-document
        // reading position.
        val state = DocZoomState(initialBaseScale = 0.7f)
        state.viewportSize = viewport
        state.contentSize = content
        assertEquals(0f, state.offset.y, 0f)
        state.landInVisibleBand(topInset, bottomInset)
        assertEquals(topInset, state.offset.y, 0.01f)
        // Bar grows while sitting at the top: follows the bound.
        state.landInVisibleBand(topInset + 100f, bottomInset)
        assertEquals(topInset + 100f, state.offset.y, 0.01f)
        // Mid-document: an inset change clamps, never re-tops.
        state.offset = Offset(0f, -3000f)
        state.landInVisibleBand(topInset, bottomInset)
        assertEquals(-3000f, state.offset.y, 0.01f)
        // Short document lands at its resting position below the bar.
        val short = DocZoomState(initialBaseScale = 0.7f)
        short.viewportSize = viewport
        short.contentSize = IntSize(1000, 200)
        short.landInVisibleBand(topInset, bottomInset)
        assertEquals(topInset, short.offset.y, 0.01f)
    }
}
