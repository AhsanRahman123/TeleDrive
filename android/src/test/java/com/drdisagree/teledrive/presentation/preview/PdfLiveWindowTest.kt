package com.drdisagree.teledrive.presentation.preview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc208 (Moon+ REA blueprint §5/§10) — pins for the LIVE window
 * scheduling model that replaces vc207's settle-only tile pipeline:
 *
 *  1. the render window is computed from the LIVE offset (during
 *     motion, not at settle): visible pages plus ~one screenful of
 *     overscan on both sides, plus one extra screenful in the
 *     scroll direction;
 *  2. the window is BOUNDED (PDF_LIVE_WINDOW_MAX_PAGES) however
 *     long the book is — a fling never queues the whole book, and
 *     what is dropped is farthest from the viewport;
 *  3. render order is centre-out: the page nearest the viewport
 *     centre is first, and the settle order puts visible pages
 *     strictly before overscan pages;
 *  4. publication is PER TILE: tiles appear individually as they
 *     land, the previous pass's tiles stay composed underneath
 *     until the new pass completes, and a stale-generation tile
 *     result is rejected unpublished;
 *  5. cancellation: a page's work is dropped once it leaves the
 *     window beyond the exit hysteresis, and kept while it is
 *     within it.
 *
 * PLANTED FAILURE: every function pinned here is new in vc208 —
 * this suite does not compile against the vc207 pure files (the
 * vc207 tree has no PdfLiveWindow.kt and no live-window, token or
 * per-tile-publication API at all: its orchestrator requested
 * tiles only from the settle detector and published whole sets
 * atomically). See the slice report for the A/B compile run.
 */
class PdfLiveWindowTest {

    // A 20-page book: 1500 px pages, 8 px spacing, 100 px top pad —
    // the content-space shape pdfContentLayout produces for a
    // 1080 px-wide viewport.
    private val pageHeight = 1500
    private val spacing = 8
    private val tops: List<Int> = (0 until 20).map { 100 + it * (pageHeight + spacing) }
    private val heights: List<Int> = List(20) { pageHeight }
    private val viewportHeight = 2400

    /** Content offsetY (the viewer's offset.y) that puts [page]'s top at the viewport top. */
    private fun offsetForPageTop(page: Int, scale: Float = 1f): Float = -tops[page] * scale

    @Test
    fun `live window contains visible pages plus one screenful of overscan each way`() {
        // Page 5 at the viewport top, scale 1, no scroll direction:
        // visible content spans pages 5-6 (2400 px over 1508 px
        // pages); one screenful (2400 content px) of overscan each
        // way reaches pages 3-4 above and 7-8 below.
        val window = pdfLiveWindowPages(
            tops, heights, scale = 1f,
            offsetY = offsetForPageTop(5),
            viewportHeight = viewportHeight,
            scrollDirection = 0
        )
        assertTrue("visible page 5 in window", 5 in window)
        assertTrue("visible page 6 in window", 6 in window)
        assertTrue("overscan above reaches page 4", 4 in window)
        assertTrue("overscan above reaches page 3", 3 in window)
        assertTrue("overscan below reaches page 7", 7 in window)
        assertTrue("overscan below reaches page 8", 8 in window)
        assertFalse("page 0 is far outside the window", 0 in window)
        assertFalse("page 15 is far outside the window", 15 in window)
    }

    @Test
    fun `live window extends one extra screenful in the scroll direction`() {
        // Half-screen base overscan, so the page bound does not eat
        // the directional difference this test measures.
        val still = pdfLiveWindowPages(
            tops, heights, 1f, offsetForPageTop(5), viewportHeight,
            scrollDirection = 0, overscanScreens = 0.5f
        )
        val down = pdfLiveWindowPages(
            tops, heights, 1f, offsetForPageTop(5), viewportHeight,
            scrollDirection = 1, overscanScreens = 0.5f
        )
        val up = pdfLiveWindowPages(
            tops, heights, 1f, offsetForPageTop(5), viewportHeight,
            scrollDirection = -1, overscanScreens = 0.5f
        )
        // Scrolling down pre-renders farther below than the still
        // window; scrolling up pre-renders farther above.
        assertTrue("down-scroll window reaches farther down", down.max() > still.max())
        assertTrue("up-scroll window reaches farther up", up.min() < still.min())
    }

    @Test
    fun `live window recomputes from the live offset during motion`() {
        // Two mid-scroll offsets a half page apart must already
        // produce different windows — the vc207 settle-only pipeline
        // produced NO window at all until the scroll stopped.
        val a = pdfLiveWindowPages(
            tops, heights, 1f, offsetForPageTop(5) - 700f, viewportHeight, scrollDirection = 1
        )
        val b = pdfLiveWindowPages(
            tops, heights, 1f, offsetForPageTop(10) - 700f, viewportHeight, scrollDirection = 1
        )
        assertTrue("window follows the live offset", 5 in a && 10 in b)
        assertFalse("windows at different offsets differ trivially", a == b)
    }

    @Test
    fun `live window is bounded however long the book is`() {
        val bigTops = (0 until 500).map { 100 + it * (pageHeight + spacing) }
        val bigHeights = List(500) { pageHeight }
        val window = pdfLiveWindowPages(
            bigTops, bigHeights, 1f,
            offsetY = -bigTops[250].toFloat(),
            viewportHeight = viewportHeight,
            scrollDirection = 1
        )
        assertTrue(
            "window never exceeds the page bound (${window.size})",
            window.size <= PDF_LIVE_WINDOW_MAX_PAGES
        )
        assertTrue("the page at the viewport is kept", 250 in window)
        assertFalse("distant pages are dropped, not queued", 100 in window || 400 in window)
    }

    @Test
    fun `render order is centre-out with the looked-at page first`() {
        val window = pdfLiveWindowPages(
            tops, heights, 1f, offsetForPageTop(5), viewportHeight, scrollDirection = 0
        )
        // Page 5 fills most of the viewport; its centre is nearest
        // the viewport centre, so it renders first.
        assertEquals(5, window.first())
        // Distances from the viewport centre grow monotonically
        // along the work list.
        val centre = 5 * (pageHeight + spacing) + 100 + viewportHeight / 2f
        val distances = window.map { kotlin.math.abs(tops[it] + pageHeight / 2f - centre) }
        assertEquals(distances.sorted(), distances)
    }

    @Test
    fun `settle order puts visible pages strictly before overscan`() {
        val order = pdfSettlePriorityOrder(
            visible = listOf(6, 5),
            window = listOf(5, 6, 7, 4, 8, 3)
        )
        assertEquals(listOf(6, 5, 7, 4, 8, 3), order)
    }

    @Test
    fun `tiles publish individually and the previous layer survives until completion`() {
        val token1 = PdfTileToken(generation = 1, bucketTenths = 10, regionKey = 7)
        val token2 = PdfTileToken(generation = 2, bucketTenths = 20, regionKey = 9)
        var state = pdfBeginTilePass<String>(null, token1, expectedTiles = 2)
        state = pdfPublishTile(state, tileIndex = 0, tile = "a0", token = token1)
        // One tile landed: it is visible on its own, the set is not
        // complete, nothing waited for tile 1 (no atomic swap).
        assertEquals(mapOf(0 to "a0"), state.tiles)
        assertFalse(state.isComplete)
        state = pdfPublishTile(state, tileIndex = 1, tile = "a1", token = token1)
        assertTrue(state.isComplete)

        // A new pass (zoom change) must NOT clear the old tiles:
        // they become the previous layer, composed underneath.
        val next = pdfBeginTilePass(state, token2, expectedTiles = 2)
        assertEquals(listOf("a0", "a1"), next.previous)
        assertTrue(next.tiles.isEmpty())
        var filled = pdfPublishTile(next, tileIndex = 1, tile = "b1", token = token2)
        // Mid-pass: previous layer still there for the missing half.
        assertEquals(listOf("a0", "a1"), filled.previous)
        filled = pdfPublishTile(filled, tileIndex = 0, tile = "b0", token = token2)
        assertTrue(filled.isComplete)
        // Pass complete: every region has its replacement, the
        // previous layer is finally dropped.
        assertTrue(filled.previous.isEmpty())
        assertEquals(mapOf(0 to "b0", 1 to "b1"), filled.tiles)
    }

    @Test
    fun `a stale generation tile result is rejected unpublished`() {
        val token1 = PdfTileToken(generation = 1, bucketTenths = 10, regionKey = 7)
        val token2 = PdfTileToken(generation = 2, bucketTenths = 10, regionKey = 7)
        var state = pdfBeginTilePass<String>(null, token1, expectedTiles = 2)
        state = pdfPublishTile(state, tileIndex = 0, tile = "a0", token = token1)
        // The window moved on (generation 2): a late tile from
        // generation 1 must not be published into the new state.
        val rejected = pdfPublishTile(state, tileIndex = 1, tile = "stale", token = token2)
        assertSame(state, rejected)
        assertFalse(pdfTileResultIsCurrent(token2, token1))
        assertTrue(pdfTileResultIsCurrent(token1, token1))
        // A different region or bucket under the same generation is
        // stale too.
        assertFalse(
            pdfTileResultIsCurrent(
                PdfTileToken(1, 20, 7), PdfTileToken(1, 10, 7)
            )
        )
    }

    @Test
    fun `missing tile indices are exactly the unpublished ones`() {
        val token = PdfTileToken(generation = 3, bucketTenths = 10, regionKey = 1)
        var state = pdfBeginTilePass<String>(null, token, expectedTiles = 4)
        assertEquals(listOf(0, 1, 2, 3), pdfMissingTileIndices(state))
        state = pdfPublishTile(state, tileIndex = 2, tile = "t2", token = token)
        state = pdfPublishTile(state, tileIndex = 0, tile = "t0", token = token)
        assertEquals(listOf(1, 3), pdfMissingTileIndices(state))
    }

    @Test
    fun `pages outside the window beyond hysteresis are cancelled, inside are kept`() {
        val held = setOf(1, 3, 4, 5, 6, 7, 9, 12)
        val window = listOf(5, 6, 4, 7)
        val cancel = pdfPagesToCancel(held, window)
        // Window spans 4..7; hysteresis 1 keeps 3 (one before 4)
        // and 8 would stay too — 9 is two past 7, so it goes,
        // along with the distant 1 and 12.
        assertEquals(setOf(1, 9, 12), cancel)
        // An empty window (viewer closed / bucket 0) cancels all.
        assertEquals(held, pdfPagesToCancel(held, emptyList()))
        // Nothing held, nothing to cancel.
        assertTrue(pdfPagesToCancel(emptySet(), window).isEmpty())
    }

    @Test
    fun `beginning a pass under the same completed token is a no-op`() {
        val token = PdfTileToken(generation = 1, bucketTenths = 10, regionKey = 7)
        var state = pdfBeginTilePass<String>(null, token, expectedTiles = 1)
        state = pdfPublishTile(state, tileIndex = 0, tile = "only", token = token)
        val again = pdfBeginTilePass(state, token, expectedTiles = 1)
        assertSame(state, again)
    }
}
