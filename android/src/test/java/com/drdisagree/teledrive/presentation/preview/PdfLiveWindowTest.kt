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

    // ---------------------------------------------------------------
    // vc209 pins (video forensics §3/§5: G1/G5 patchwork waves and
    // late pop-ins, G3 ghost layer, G4 white flash on open).
    //
    // PLANTED FAILURE: every API pinned below is new in vc209 —
    // compiled against the vc208 pure files this suite FAILS TO
    // COMPILE (unresolved: visibleTiles/heldTiles on the state,
    // pdfVisibleTileIndices, pdfCentreOutTileOrder,
    // pdfPreviousLayerVisible, pdfPageShowsLoading,
    // pdfOpenLoadingVisible, pdfStrictVisibleRegion): vc208's
    // reducer published every tile the moment it landed, which is
    // exactly the G1 defect. See the slice note for the A/B run.
    // ---------------------------------------------------------------

    @Test
    fun `visible tiles are held until the visible set completes then publish as one wave`() {
        val token = PdfTileToken(generation = 1, bucketTenths = 20, regionKey = 3)
        // 4 tiles; tiles 0 and 1 are the strictly-visible set.
        var state = pdfBeginTilePass<String>(
            null, token, expectedTiles = 4, visibleTiles = setOf(0, 1)
        )
        state = pdfPublishTile(state, tileIndex = 0, tile = "v0", token = token)
        // Landed but NOT published: the visible region keeps
        // showing the previous layer/base, not a half-sharp wave.
        assertTrue(state.tiles.isEmpty())
        assertEquals(mapOf(0 to "v0"), state.heldTiles)
        assertFalse(state.isComplete)
        // An overscan tile landing mid-hold publishes immediately
        // (per-tile publication for overscan is unchanged).
        state = pdfPublishTile(state, tileIndex = 3, tile = "o3", token = token)
        assertEquals(mapOf(3 to "o3"), state.tiles)
        assertEquals(mapOf(0 to "v0"), state.heldTiles)
        // The last visible tile flushes the whole set in one step.
        state = pdfPublishTile(state, tileIndex = 1, tile = "v1", token = token)
        assertEquals(mapOf(0 to "v0", 1 to "v1", 3 to "o3"), state.tiles)
        assertTrue(state.heldTiles.isEmpty())
        // Held tiles count as landed: only tile 2 is still missing.
        assertEquals(listOf(2), pdfMissingTileIndices(state))
    }

    @Test
    fun `previous layer survives the visible flush and drops only at full completion`() {
        val token1 = PdfTileToken(generation = 1, bucketTenths = 10, regionKey = 1)
        val token2 = PdfTileToken(generation = 2, bucketTenths = 20, regionKey = 2)
        var first = pdfBeginTilePass<String>(null, token1, expectedTiles = 2)
        first = pdfPublishTile(first, 0, "a0", token1)
        first = pdfPublishTile(first, 1, "a1", token1)
        var state = pdfBeginTilePass(first, token2, expectedTiles = 3, visibleTiles = setOf(0))
        assertEquals(listOf("a0", "a1"), state.previous)
        // The single visible tile completes the visible set at
        // once (a one-tile set flushes on its own arrival)...
        state = pdfPublishTile(state, 0, "b0", token2)
        assertEquals(mapOf(0 to "b0"), state.tiles)
        // ...but the previous layer still covers the overscan
        // tiles that have not landed yet.
        assertEquals(listOf("a0", "a1"), state.previous)
        state = pdfPublishTile(state, 1, "b1", token2)
        state = pdfPublishTile(state, 2, "b2", token2)
        assertTrue(state.isComplete)
        assertTrue(state.previous.isEmpty())
    }

    @Test
    fun `a stale tile cannot complete the visible set`() {
        val token = PdfTileToken(generation = 1, bucketTenths = 20, regionKey = 3)
        val stale = PdfTileToken(generation = 2, bucketTenths = 20, regionKey = 3)
        var state = pdfBeginTilePass<String>(
            null, token, expectedTiles = 2, visibleTiles = setOf(0, 1)
        )
        state = pdfPublishTile(state, 0, "v0", token)
        val rejected = pdfPublishTile(state, 1, "stale", stale)
        assertSame(state, rejected)
        assertEquals(mapOf(0 to "v0"), rejected.heldTiles)
        assertTrue(rejected.tiles.isEmpty())
    }

    @Test
    fun `a resumed pass releases held tiles that left the visible set`() {
        val token = PdfTileToken(generation = 1, bucketTenths = 20, regionKey = 3)
        var state = pdfBeginTilePass<String>(
            null, token, expectedTiles = 3, visibleTiles = setOf(0, 1)
        )
        state = pdfPublishTile(state, 0, "v0", token)
        assertEquals(mapOf(0 to "v0"), state.heldTiles)
        // The view scrolled: tile 0 is overscan now, tile 1 still
        // visible. The held tile must not stay stranded — it
        // publishes as overscan, and tile 1 becomes a one-tile
        // visible set that flushes on arrival.
        val resumed = pdfBeginTilePass(state, token, expectedTiles = 3, visibleTiles = setOf(1))
        assertEquals(mapOf(0 to "v0"), resumed.tiles)
        assertTrue(resumed.heldTiles.isEmpty())
        val done = pdfPublishTile(resumed, 1, "v1", token)
        assertEquals(mapOf(0 to "v0", 1 to "v1"), done.tiles)
    }

    @Test
    fun `an overscan-only page publishes per tile exactly as vc208`() {
        val token = PdfTileToken(generation = 1, bucketTenths = 20, regionKey = 3)
        var state = pdfBeginTilePass<String>(null, token, expectedTiles = 2)
        state = pdfPublishTile(state, 1, "t1", token)
        assertEquals(mapOf(1 to "t1"), state.tiles)
        assertTrue(state.heldTiles.isEmpty())
    }

    @Test
    fun `visible tile indices are exactly the tiles intersecting the visible rect`() {
        // Target 2000x2000 over the full page, 1024 px tiles:
        // a 2x2 grid (indices row-major 0,1 / 2,3).
        val grid = pdfTileGrid(2000, 2000, 1024)
        assertEquals(4, grid.size)
        val full = PdfRegionSpec(0f, 0f, 1f, 1f)
        // Visible = bottom-right quadrant only.
        val visible = pdfVisibleTileIndices(
            grid, 2000, 2000, full, PdfRegionSpec(0.6f, 0.6f, 1f, 1f)
        )
        assertEquals(setOf(3), visible)
        // Visible = left half: tiles 0 and 2 (tile 1 starts at
        // 1024/2000 = 0.512, just past the half).
        assertEquals(
            setOf(0, 2),
            pdfVisibleTileIndices(grid, 2000, 2000, full, PdfRegionSpec(0f, 0f, 0.5f, 1f))
        )
        // A degenerate visible rect disables batching (empty set).
        assertTrue(
            pdfVisibleTileIndices(grid, 2000, 2000, full, PdfRegionSpec(0.5f, 0.5f, 0.5f, 0.9f))
                .isEmpty()
        )
    }

    @Test
    fun `centre-out order serves the tiles nearest the focus first`() {
        // 3 tiles in a row over the full page (3072x1024 target).
        val grid = pdfTileGrid(3072, 1024, 1024)
        assertEquals(3, grid.size)
        val full = PdfRegionSpec(0f, 0f, 1f, 1f)
        // Focus on the right tile: order is 2, 1, 0 — vc208's grid
        // order would have rendered the far tile 0 first.
        assertEquals(
            listOf(2, 1, 0),
            pdfCentreOutTileOrder(
                listOf(0, 1, 2), grid, 3072, 1024, full,
                focus = PdfRegionSpec(0.7f, 0f, 1f, 1f)
            )
        )
        // Focus in the middle: the middle tile leads.
        assertEquals(
            1,
            pdfCentreOutTileOrder(
                listOf(0, 1, 2), grid, 3072, 1024, full,
                focus = PdfRegionSpec(0.4f, 0f, 0.6f, 1f)
            ).first()
        )
    }

    @Test
    fun `previous layer is clipped to the current region and covered tiles leave it`() {
        val topHalf = PdfRegionSpec(0f, 0f, 1f, 0.5f)
        val bottomHalf = PdfRegionSpec(0f, 0.5f, 1f, 1f)
        val previous = listOf(topHalf, bottomHalf)
        // Current region is the top half only (the view moved):
        // the stale bottom-half copy is never drawn (G3).
        assertEquals(
            listOf(0),
            pdfPreviousLayerVisible(previous, landedBounds = emptyList(), clip = topHalf)
        )
        // Once a landed tile covers the top half, its previous
        // tile leaves the draw list too — no double-draw.
        assertEquals(
            emptyList<Int>(),
            pdfPreviousLayerVisible(previous, landedBounds = listOf(topHalf), clip = topHalf)
        )
        // A landed tile that only PARTLY covers a previous tile
        // does not remove it (the uncovered part is still the
        // only copy of that area).
        assertEquals(
            listOf(0),
            pdfPreviousLayerVisible(
                previous,
                landedBounds = listOf(PdfRegionSpec(0f, 0f, 0.5f, 0.5f)),
                clip = topHalf
            )
        )
    }

    // ---------------------------------------------------------------
    // vc210 pins (his vc209 verdict: fast, but the flicker tail
    // after each gesture remains — G1 across page boundaries, G5
    // stragglers behind margin work, G3 union-coverage residual).
    //
    // PLANTED FAILURE: pdfPassRenderOrder / PdfPageRenderWork /
    // PdfTileWorkItem / pdfSyncFillApplies / pdfRectCoveredByUnion
    // are new in vc210 — this suite does not compile against the
    // vc209 pure files. The union-coverage pin below uses ONLY
    // the pre-existing pdfPreviousLayerVisible API, so compiled
    // against vc209 on its own it FAILS BY ASSERTION (vc209's
    // single-tile containment keeps the covered-by-union tile in
    // the draw list). See the slice note for both A/B runs.
    // ---------------------------------------------------------------

    @Test
    fun `pass order fills every visible tile of every page before any margin tile`() {
        // Two visible pages, each with visible and margin work,
        // plus an overscan page with only margin work. vc209's
        // page-by-page walk produced: 5v, 5m, 6v, 6m, 7m — page
        // 6's visible wave waited behind page 5's margin tiles.
        val order = pdfPassRenderOrder(
            listOf(
                PdfPageRenderWork(pageIndex = 5, visibleMissing = listOf(1, 0), otherMissing = listOf(2, 3)),
                PdfPageRenderWork(pageIndex = 6, visibleMissing = listOf(4), otherMissing = listOf(5)),
                PdfPageRenderWork(pageIndex = 7, visibleMissing = emptyList(), otherMissing = listOf(0, 1))
            )
        )
        assertEquals(
            listOf(
                PdfTileWorkItem(5, 1, syncFill = true),
                PdfTileWorkItem(5, 0, syncFill = true),
                PdfTileWorkItem(6, 4, syncFill = true),
                PdfTileWorkItem(5, 2, syncFill = false),
                PdfTileWorkItem(5, 3, syncFill = false),
                PdfTileWorkItem(6, 5, syncFill = false),
                PdfTileWorkItem(7, 0, syncFill = false),
                PdfTileWorkItem(7, 1, syncFill = false)
            ),
            order
        )
        // The phase split is exact: every sync-fill item precedes
        // every phase-2 item.
        val lastFill = order.indexOfLast { it.syncFill }
        val firstRest = order.indexOfFirst { !it.syncFill }
        assertTrue("phase 1 strictly before phase 2", lastFill < firstRest)
    }

    @Test
    fun `pass order preserves prepared order within a page and handles empty work`() {
        // Centre-out order inside a page's visible list is the
        // caller's (prepared) order — the phase builder must not
        // re-sort it.
        val order = pdfPassRenderOrder(
            listOf(
                PdfPageRenderWork(pageIndex = 2, visibleMissing = listOf(3, 1, 2), otherMissing = emptyList())
            )
        )
        assertEquals(listOf(3, 1, 2), order.map { it.tileIndex })
        assertTrue(pdfPassRenderOrder(emptyList()).isEmpty())
        assertTrue(
            pdfPassRenderOrder(
                listOf(PdfPageRenderWork(0, emptyList(), emptyList()))
            ).isEmpty()
        )
    }

    @Test
    fun `sync fill applies only when motion has ended at a stable transform`() {
        assertTrue(pdfSyncFillApplies(gestureActive = false, transformMovedDuringCoalesce = false))
        // A gesture in flight is a motion pass, however stable.
        assertFalse(pdfSyncFillApplies(gestureActive = true, transformMovedDuringCoalesce = false))
        // The transform moved during the coalesce window (a fling
        // still passing through): motion pass, per-tile publish.
        assertFalse(pdfSyncFillApplies(gestureActive = false, transformMovedDuringCoalesce = true))
        assertFalse(pdfSyncFillApplies(gestureActive = true, transformMovedDuringCoalesce = true))
    }

    @Test
    fun `previous layer drops a tile covered by the union of landed tiles`() {
        val full = PdfRegionSpec(0f, 0f, 1f, 1f)
        val topHalf = PdfRegionSpec(0f, 0f, 1f, 0.5f)
        val bottomHalf = PdfRegionSpec(0f, 0.5f, 1f, 1f)
        // The new grid covers the old full-page tile with two
        // half tiles TOGETHER; neither contains it alone. vc209's
        // single-tile containment kept the old tile in the draw
        // list for the whole pass (double-draw under opaque
        // replacements); union coverage drops it.
        assertEquals(
            emptyList<Int>(),
            pdfPreviousLayerVisible(
                previousBounds = listOf(full),
                landedBounds = listOf(topHalf, bottomHalf),
                clip = full
            )
        )
        // A union with a gap does NOT cover: the old tile stays
        // for the uncovered band.
        assertEquals(
            listOf(0),
            pdfPreviousLayerVisible(
                previousBounds = listOf(full),
                landedBounds = listOf(topHalf),
                clip = full
            )
        )
    }

    @Test
    fun `rect covered by union needs every part covered`() {
        val full = PdfRegionSpec(0f, 0f, 1f, 1f)
        val quadrants = listOf(
            PdfRegionSpec(0f, 0f, 0.5f, 0.5f),
            PdfRegionSpec(0.5f, 0f, 1f, 0.5f),
            PdfRegionSpec(0f, 0.5f, 0.5f, 1f),
            PdfRegionSpec(0.5f, 0.5f, 1f, 1f)
        )
        assertTrue(pdfRectCoveredByUnion(full, quadrants))
        // Missing one quadrant leaves its corner uncovered.
        assertFalse(pdfRectCoveredByUnion(full, quadrants.drop(1)))
        // A single containing rect still covers (the vc209 case).
        assertTrue(pdfRectCoveredByUnion(PdfRegionSpec(0.2f, 0.2f, 0.4f, 0.4f), listOf(full)))
        // Disjoint rects cover nothing; a degenerate target is
        // never "covered" (it stays drawable, as in vc209).
        assertFalse(
            pdfRectCoveredByUnion(
                full, listOf(PdfRegionSpec(2f, 2f, 3f, 3f))
            )
        )
        assertFalse(
            pdfRectCoveredByUnion(PdfRegionSpec(0.5f, 0.5f, 0.5f, 0.9f), quadrants)
        )
        assertFalse(pdfRectCoveredByUnion(full, emptyList()))
    }

    // ---------------------------------------------------------------
    // vc211 pins (report 107b: M1 held-tile flush deadlock, M2
    // previous-layer collapse, batch publication coherence,
    // time-to-sharp after motion ends, zoom-end priority).
    //
    // PLANTED FAILURE: the held-deadlock pins (i–iii), the
    // string previous-merge pin and the time-to-sharp simulation
    // use ONLY the vc210 API, so compiled against vc210's reducer
    // they FAIL BY ASSERTION (held tiles stay unpublished, the
    // previous layer collapses to the partial pass, the visible
    // set never reaches published within the step bound). The
    // batch pins and the bounds-merge pin use the new vc211 API
    // (pdfPublishTiles / boundsOf) and fail to compile against
    // vc210. See the slice report for both A/B runs.
    // ---------------------------------------------------------------

    @Test
    fun `held deadlock - resume redefining the visible set to exactly the held set flushes it`() {
        val token = PdfTileToken(generation = 1, bucketTenths = 20, regionKey = 3)
        // Visible set is {0,1,2}; tiles 0 and 1 land and are held
        // (tile 2 still missing) when the pass is cancelled.
        var state = pdfBeginTilePass<String>(
            null, token, expectedTiles = 4, visibleTiles = setOf(0, 1, 2)
        )
        state = pdfPublishTile(state, 0, "v0", token)
        state = pdfPublishTile(state, 1, "v1", token)
        assertEquals(mapOf(0 to "v0", 1 to "v1"), state.heldTiles)
        assertTrue(state.tiles.isEmpty())
        // A micro-scroll shifts the strict-visible rect: tile 2
        // leaves the visible set. The held set {0,1} now IS the
        // whole visible set — vc210 left it held forever (no
        // missing work is ever queued for held tiles); the
        // resume must flush it in this same step.
        val resumed = pdfBeginTilePass(state, token, expectedTiles = 4, visibleTiles = setOf(0, 1))
        assertEquals(mapOf(0 to "v0", 1 to "v1"), resumed.tiles)
        assertTrue(resumed.heldTiles.isEmpty())
        assertEquals(listOf(2, 3), pdfMissingTileIndices(resumed))
    }

    @Test
    fun `held deadlock - resume shrinking the visible set to a subset of held flushes the remainder`() {
        val token = PdfTileToken(generation = 1, bucketTenths = 20, regionKey = 3)
        var state = pdfBeginTilePass<String>(
            null, token, expectedTiles = 4, visibleTiles = setOf(0, 1, 2)
        )
        state = pdfPublishTile(state, 0, "v0", token)
        state = pdfPublishTile(state, 1, "v1", token)
        // The view scrolled so only tile 1 is still visible:
        // tile 0 is released as overscan AND tile 1 — the whole
        // new visible set, already held — must flush with it,
        // not stay held waiting for an arrival that may never
        // come (tile 1 is excluded from the missing list).
        val resumed = pdfBeginTilePass(state, token, expectedTiles = 4, visibleTiles = setOf(1))
        assertEquals(mapOf(0 to "v0", 1 to "v1"), resumed.tiles)
        assertTrue(resumed.heldTiles.isEmpty())
    }

    @Test
    fun `held deadlock - an overscan arrival after held completion flushes the held set`() {
        val token = PdfTileToken(generation = 1, bucketTenths = 20, regionKey = 3)
        var state = pdfBeginTilePass<String>(
            null, token, expectedTiles = 4, visibleTiles = setOf(0, 1, 2)
        )
        state = pdfPublishTile(state, 0, "v0", token)
        state = pdfPublishTile(state, 1, "v1", token)
        state = pdfBeginTilePass(state, token, expectedTiles = 4, visibleTiles = setOf(0, 1))
        // An overscan tile lands next. vc210 checked visible-set
        // completion only on visible arrivals, so the completed
        // held set stayed invisible behind this arrival too.
        state = pdfPublishTile(state, 3, "o3", token)
        assertEquals(mapOf(0 to "v0", 1 to "v1", 3 to "o3"), state.tiles)
        assertTrue(state.heldTiles.isEmpty())
    }

    @Test
    fun `previous layer merges across token changes instead of collapsing to the partial pass`() {
        val tokenA = PdfTileToken(generation = 1, bucketTenths = 10, regionKey = 1)
        val tokenB = PdfTileToken(generation = 2, bucketTenths = 10, regionKey = 2)
        val tokenC = PdfTileToken(generation = 3, bucketTenths = 10, regionKey = 3)
        // Pass A completes with two sharp tiles.
        var state = pdfBeginTilePass<String>(null, tokenA, expectedTiles = 2)
        state = pdfPublishTile(state, 0, "a0", tokenA)
        state = pdfPublishTile(state, 1, "a1", tokenA)
        assertTrue(state.isComplete)
        // Pass B (region step) lands ONE tile, then is superseded.
        state = pdfBeginTilePass(state, tokenB, expectedTiles = 2)
        assertEquals(listOf("a0", "a1"), state.previous)
        state = pdfPublishTile(state, 0, "b0", tokenB)
        // Pass C begins: vc210's previous became just {b0} — A's
        // full sharp layer was discarded and the page fell back
        // to base blur. The merged layer keeps A's tiles AND
        // B's, newest last.
        val passC = pdfBeginTilePass(state, tokenC, expectedTiles = 2)
        assertEquals(listOf("a0", "a1", "b0"), passC.previous)
        // Held tiles of the outgoing pass merge in too.
        var held = pdfBeginTilePass<String>(
            null, tokenA, expectedTiles = 3, visibleTiles = setOf(0, 1)
        )
        held = pdfPublishTile(held, 0, "h0", tokenA)
        assertEquals(mapOf(0 to "h0"), held.heldTiles)
        val demoted = pdfBeginTilePass(held, tokenB, expectedTiles = 3)
        assertEquals(listOf("h0"), demoted.previous)
    }

    /** A tile with bounds, for the merge de-duplication pin. */
    private data class BoundedTile(val name: String, val bounds: PdfRegionSpec)

    @Test
    fun `previous merge de-duplicates by bounds keeping the newest copy last`() {
        val left = PdfRegionSpec(0f, 0f, 0.5f, 1f)
        val right = PdfRegionSpec(0.5f, 0f, 1f, 1f)
        val tokenA = PdfTileToken(generation = 1, bucketTenths = 10, regionKey = 1)
        val tokenB = PdfTileToken(generation = 2, bucketTenths = 20, regionKey = 1)
        val tokenC = PdfTileToken(generation = 3, bucketTenths = 20, regionKey = 2)
        var state = pdfBeginTilePass<BoundedTile>(
            null, tokenA, expectedTiles = 2, boundsOf = { it.bounds }
        )
        state = pdfPublishTile(state, 0, BoundedTile("a-left", left), tokenA)
        state = pdfPublishTile(state, 1, BoundedTile("a-right", right), tokenA)
        // Pass B re-renders the left half at the new bucket.
        state = pdfBeginTilePass(state, tokenB, expectedTiles = 2, boundsOf = { it.bounds })
        state = pdfPublishTile(state, 0, BoundedTile("b-left", left), tokenB)
        // Pass C: the merged previous holds ONE left tile — the
        // newest (b-left), in the last position for its bounds —
        // plus the still-unreplaced right tile. No stale copy of
        // the left half survives underneath its replacement.
        val passC = pdfBeginTilePass(state, tokenC, expectedTiles = 2, boundsOf = { it.bounds })
        assertEquals(listOf("a-right", "b-left"), passC.previous.map { it.name })
    }

    @Test
    fun `batch publication applies a page burst as one state equal to the sequential fold`() {
        val token = PdfTileToken(generation = 1, bucketTenths = 20, regionKey = 3)
        val begun = pdfBeginTilePass<String>(
            null, token, expectedTiles = 4, visibleTiles = setOf(0, 1)
        )
        val burst = mapOf(0 to "v0", 1 to "v1", 3 to "o3")
        val batched = pdfPublishTiles(begun, burst, token)
        var sequential = begun
        for ((index, tile) in burst) {
            sequential = pdfPublishTile(sequential, index, tile, token)
        }
        assertEquals(sequential, batched)
        // The one returned state already exposes the complete
        // visible set — no intermediate state of the burst can
        // show a half-sharp visible region.
        assertEquals(mapOf(0 to "v0", 1 to "v1", 3 to "o3"), batched.tiles)
        assertTrue(batched.heldTiles.isEmpty())
        // A stale-token burst changes nothing and returns the
        // same instance (the caller recycles the tiles).
        val stale = PdfTileToken(generation = 9, bucketTenths = 20, regionKey = 3)
        assertSame(begun, pdfPublishTiles(begun, burst, stale))
    }

    @Test
    fun `batch publication never exposes a partial visible set`() {
        val token = PdfTileToken(generation = 1, bucketTenths = 20, regionKey = 3)
        val begun = pdfBeginTilePass<String>(
            null, token, expectedTiles = 4, visibleTiles = setOf(0, 1)
        )
        // Half the visible set in one burst: the single returned
        // state holds it (nothing visible-sharp yet), exactly as
        // the sequential reducer would — coherence means the
        // burst is never observed half-applied, not that holds
        // are skipped.
        val partial = pdfPublishTiles(begun, mapOf(0 to "v0"), token)
        assertTrue(partial.tiles.isEmpty())
        assertEquals(mapOf(0 to "v0"), partial.heldTiles)
        // The completing burst flushes the whole set at once.
        val done = pdfPublishTiles(partial, mapOf(1 to "v1"), token)
        assertEquals(mapOf(0 to "v0", 1 to "v1"), done.tiles)
        assertTrue(done.heldTiles.isEmpty())
    }

    @Test
    fun `zoom end - the first new-bucket visible set publishes complete in one batch step`() {
        val oldToken = PdfTileToken(generation = 1, bucketTenths = 10, regionKey = 1)
        val newToken = PdfTileToken(generation = 2, bucketTenths = 25, regionKey = 1)
        var state = pdfBeginTilePass<String>(null, oldToken, expectedTiles = 2)
        state = pdfPublishTile(state, 0, "old0", oldToken)
        state = pdfPublishTile(state, 1, "old1", oldToken)
        // Zoom ends at the new bucket: the old sharp layer stays
        // as placeholder (merged previous), phase 1 renders the
        // visible set at the new bucket...
        state = pdfBeginTilePass(state, newToken, expectedTiles = 3, visibleTiles = setOf(0, 1))
        assertEquals(listOf("old0", "old1"), state.previous)
        // ...a late old-bucket result is rejected unpublished...
        assertSame(state, pdfPublishTiles(state, mapOf(0 to "stale"), oldToken))
        // ...and the first completed new-bucket visible set
        // publishes in ONE batch step (the M1 flush: nothing is
        // left held behind).
        val filled = pdfPublishTiles(state, mapOf(0 to "n0", 1 to "n1"), newToken)
        assertEquals(mapOf(0 to "n0", 1 to "n1"), filled.tiles)
        assertTrue(filled.heldTiles.isEmpty())
        assertEquals(listOf("old0", "old1"), filled.previous)
        assertEquals(listOf(2), pdfMissingTileIndices(filled))
    }

    @Test
    fun `time to sharp - a scroll-pause-scroll script reaches at-scale sharp within bounded steps after motion ends`() {
        // In-test driver mirroring the orchestrator's pure half:
        // prep (pdfBeginTilePass) -> two-phase order
        // (pdfPassRenderOrder) -> publish one tile per scheduler
        // tick, with scripted cancellations and region-step
        // token changes between ticks. Two visible pages, four
        // tiles each, visible set {0,1} per page.
        val pages = listOf(5, 6)
        val states = mutableMapOf<Int, PdfPageTileState<String>>()
        // Motion: a pass under token 1 begins for both pages —
        // page 5's strict-visible set is {0,1,2}, page 6's is
        // {0,1} — and lands page 5's first two visible tiles,
        // then a micro-scroll emission cancels it.
        val token1 = PdfTileToken(generation = 1, bucketTenths = 20, regionKey = 1)
        states[6] = pdfBeginTilePass(
            null, token1, expectedTiles = 4, visibleTiles = setOf(0, 1)
        )
        states[5] = pdfBeginTilePass(
            null, token1, expectedTiles = 4, visibleTiles = setOf(0, 1, 2)
        )
        states[5] = pdfPublishTile(states.getValue(5), 0, "p5t0", token1)
        states[5] = pdfPublishTile(states.getValue(5), 1, "p5t1", token1)
        // The resume under the SAME token redefines page 5's
        // visible set to {0,1} (the strict rect shifted): the
        // held pair is the whole set now. Motion then ends with
        // NO token change to rescue the held tiles by demotion
        // — the exact M1 configuration: if the resume did not
        // flush them, nothing ever will, because the missing
        // list excludes held tiles.
        states[5] = pdfBeginTilePass(
            states.getValue(5), token1, expectedTiles = 4, visibleTiles = setOf(0, 1)
        )
        // Motion ends. The driver now renders ONLY the missing
        // tiles, phase 1 (visible) first, one per tick.
        var ticks = 0
        val tickBound = 16
        while (ticks <= tickBound) {
            val work = pages.map { page ->
                val missing = pdfMissingTileIndices(states.getValue(page))
                PdfPageRenderWork(
                    pageIndex = page,
                    visibleMissing = missing.filter { it in setOf(0, 1) },
                    otherMissing = missing.filter { it !in setOf(0, 1) }
                )
            }
            val order = pdfPassRenderOrder(work)
            if (order.isEmpty()) break
            val item = order.first()
            states[item.pageIndex] = pdfPublishTile(
                states.getValue(item.pageIndex),
                item.tileIndex,
                "p${item.pageIndex}t${item.tileIndex}",
                token1
            )
            ticks++
            // The assertion that matters, checked after EVERY
            // tick once phase 1 is done: the visible sets are
            // published, not stranded in held.
            val phase1Left = pdfPassRenderOrder(
                pages.map { page ->
                    val missing = pdfMissingTileIndices(states.getValue(page))
                    PdfPageRenderWork(page, missing.filter { it in setOf(0, 1) }, emptyList())
                }
            )
            if (phase1Left.isEmpty()) {
                for (page in pages) {
                    assertTrue(
                        "page $page visible set published after $ticks ticks",
                        setOf(0, 1).all { it in states.getValue(page).tiles }
                    )
                    assertTrue(states.getValue(page).heldTiles.isEmpty())
                }
            }
        }
        assertTrue("sharp within the tick bound ($ticks <= $tickBound)", ticks <= tickBound)
        for (page in pages) {
            assertTrue("page $page complete", states.getValue(page).isComplete)
        }
    }

    @Test
    fun `open state shows loading until the first content lands, never bare white`() {
        // Page area: loading while neither base nor tiles exist,
        // gone the moment either lands (G4).
        assertTrue(pdfPageShowsLoading(hasBase = false, hasTileContent = false))
        assertFalse(pdfPageShowsLoading(hasBase = true, hasTileContent = false))
        assertFalse(pdfPageShowsLoading(hasBase = false, hasTileContent = true))
        assertFalse(pdfPageShowsLoading(hasBase = true, hasTileContent = true))
        // Viewer level: loading for the whole open state.
        assertTrue(pdfOpenLoadingVisible(sessionReady = false, pageSizesReady = false))
        assertTrue(pdfOpenLoadingVisible(sessionReady = true, pageSizesReady = false))
        assertTrue(pdfOpenLoadingVisible(sessionReady = false, pageSizesReady = true))
        assertFalse(pdfOpenLoadingVisible(sessionReady = true, pageSizesReady = true))
    }
}
