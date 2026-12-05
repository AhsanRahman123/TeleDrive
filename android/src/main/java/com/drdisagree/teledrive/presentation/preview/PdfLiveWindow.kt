package com.drdisagree.teledrive.presentation.preview

import kotlin.math.abs

/**
 * vc208 (Moon+ REA blueprint §5/§10 items 3–5, 7, 9) — the LIVE
 * window scheduling model for the PDF tile pipeline.
 *
 * vc207's defect, in one line: tiles were requested ONLY by the
 * settle detector, so during scroll the screen showed the low-res
 * base render, and after each stop there was 0.26–1.37 s of frozen
 * blur followed by a single-frame pop when the page's whole tile
 * set swapped in atomically. Moon+ Reader's model (blueprint §5) is
 * the opposite scheduling around the same kind of renderer:
 *  - the render window is recomputed from the LIVE scroll position
 *    on every frame — viewport plus roughly one screenful of
 *    overscan, more in the scroll direction — and missing tiles
 *    inside it are requested immediately, DURING motion;
 *  - each finished tile is published individually the moment it
 *    lands (per-tile publication, never a whole-set atomic swap);
 *  - work carries a generation token: when a page leaves the
 *    window, its queued work is dropped and a result whose token
 *    is stale is discarded unpublished;
 *  - on stop, a top-priority pass renders still-missing VISIBLE
 *    tiles ahead of any overscan work.
 *
 * This file is the pure, host-testable half of that model: window
 * computation, render ordering, the per-tile publication reducer
 * and the stale-result gate. PdfPreview.kt owns the Android half
 * (the render mutex, PdfRenderer, the Compose state writes). The
 * layout/gesture system is NOT touched by vc208: pages already
 * live in one continuous vertical content space (pdfContentLayout
 * + the single scale/offset pair in PdfPreview), and this file
 * consumes that layout's tops/heights exactly as
 * [pdfVisiblePageIndices] does.
 *
 * Everything here is platform-free (no android / compose imports)
 * so the scheduling logic is host-testable (PdfLiveWindowTest),
 * following the PdfHiRes / PdfViewportTiles pattern.
 */

/**
 * Hard bound on how many pages one live-window pass may queue.
 * A fling races the window past pages faster than the single
 * render thread can serve them; without a bound the pass would
 * queue the whole book. Pages beyond the bound are the FARTHEST
 * from the viewport centre, so what is dropped is exactly what
 * the user is least likely to stop on; the window recomputes on
 * the next frame anyway.
 */
internal const val PDF_LIVE_WINDOW_MAX_PAGES = 6

/**
 * Extra pages of hysteresis on window exit: a page's tile work is
 * cancelled only once the page is this many pages beyond the live
 * window, so a small scroll reversal does not cancel work that is
 * about to be needed again (Moon+ keeps blocks until they leave
 * the expanded window; the hysteresis is that expansion, stated in
 * pages because this viewer's composition window is page-based).
 */
internal const val PDF_LIVE_WINDOW_EXIT_HYSTERESIS_PAGES = 1

/**
 * The render token for one page's tile pass: the window
 * [generation] it was queued under, plus the [bucketTenths] and
 * [regionKey] it renders. A finished tile may be published only
 * while its token still equals the page's current token
 * ([pdfTileResultIsCurrent]) — the pure form of Moon+'s block
 * status check ("if a block is evicted or superseded while
 * rendering, free the result instead of publishing it").
 */
internal data class PdfTileToken(
    val generation: Int,
    val bucketTenths: Int,
    val regionKey: Int
)

/** Whether a tile rendered under [result] may still be published
 * now that the page's live token is [current]. Any drift — a newer
 * window generation, a new zoom bucket, a new region — rejects it. */
internal fun pdfTileResultIsCurrent(result: PdfTileToken, current: PdfTileToken): Boolean =
    result == current

/**
 * The live render window for the current transform: the visible
 * page indices plus overscan, as an ordered work list.
 *
 * The window in content coordinates is the viewport mapped back
 * through the transform (same inverse as [pdfVisiblePageIndices]),
 * expanded by [overscanScreens] viewport-heights on BOTH sides and
 * by one ADDITIONAL viewport-height in the scroll direction
 * ([scrollDirection]: -1 = toward the document start, +1 = toward
 * the end, 0 = still). Every page whose content rect intersects
 * the expanded window is in the set; the set is then bounded to
 * [PDF_LIVE_WINDOW_MAX_PAGES] pages by dropping the pages farthest
 * from the viewport centre.
 *
 * The returned order is the RENDER order (centre-out, blueprint
 * §10 item 9): visible pages first, nearest the viewport centre
 * first, then overscan pages by the same distance — so the page
 * the user is looking at is never queued behind prefetch work,
 * during motion or at rest.
 */
internal fun pdfLiveWindowPages(
    tops: List<Int>,
    heights: List<Int>,
    scale: Float,
    offsetY: Float,
    viewportHeight: Int,
    scrollDirection: Int,
    overscanScreens: Float = 1f
): List<Int> {
    if (scale <= 0f || viewportHeight <= 0 || tops.isEmpty()) return emptyList()
    val visibleTop = -offsetY / scale
    val visibleBottom = (viewportHeight - offsetY) / scale
    val viewportCentre = (visibleTop + visibleBottom) / 2f
    val viewportContentHeight = visibleBottom - visibleTop
    val expandUp = viewportContentHeight * overscanScreens +
        if (scrollDirection < 0) viewportContentHeight else 0f
    val expandDown = viewportContentHeight * overscanScreens +
        if (scrollDirection > 0) viewportContentHeight else 0f
    val windowTop = visibleTop - expandUp
    val windowBottom = visibleBottom + expandDown
    val inWindow = tops.indices.filter { index ->
        val pageTop = tops[index].toFloat()
        val pageBottom = pageTop + heights.getOrElse(index) { 0 }
        pageBottom > windowTop && pageTop < windowBottom
    }
    val byDistance = inWindow.sortedBy { index ->
        val centre = tops[index] + heights.getOrElse(index) { 0 } / 2f
        abs(centre - viewportCentre)
    }
    return if (byDistance.size <= PDF_LIVE_WINDOW_MAX_PAGES) {
        byDistance
    } else {
        // Keep the nearest pages, then restore render order
        // (nearest-first) over the kept set.
        byDistance.take(PDF_LIVE_WINDOW_MAX_PAGES)
    }
}

/**
 * The settle pass's work list: [visible] pages (in render order)
 * strictly BEFORE any [window] overscan pages. This is blueprint
 * §10 item 7 as an ordering rule — when scrolling stops, the
 * still-missing visible tiles jump the queue; overscan/prefetch
 * work continues only after every visible page is served.
 */
internal fun pdfSettlePriorityOrder(visible: List<Int>, window: List<Int>): List<Int> {
    val seen = LinkedHashSet<Int>()
    seen.addAll(visible)
    seen.addAll(window)
    return seen.toList()
}

/**
 * Which held pages' tile work must be cancelled/dropped because
 * they have left the live window: held pages that are neither in
 * [liveWindow] nor within [PDF_LIVE_WINDOW_EXIT_HYSTERESIS_PAGES]
 * pages (by index distance) of any window page. The hysteresis
 * keeps a page one step outside the window alive across a small
 * reversal; anything farther is stale work the render thread must
 * not spend on (blueprint §5: the queue can never fill up with
 * work the user has already scrolled past).
 */
internal fun pdfPagesToCancel(
    heldPages: Set<Int>,
    liveWindow: Collection<Int>
): Set<Int> {
    if (heldPages.isEmpty()) return emptySet()
    if (liveWindow.isEmpty()) return heldPages
    val windowSet = liveWindow.toSet()
    val minWindow = windowSet.min()
    val maxWindow = windowSet.max()
    return heldPages.filter { page ->
        page !in windowSet &&
            (page < minWindow - PDF_LIVE_WINDOW_EXIT_HYSTERESIS_PAGES ||
                page > maxWindow + PDF_LIVE_WINDOW_EXIT_HYSTERESIS_PAGES)
    }.toSet()
}

/**
 * One page's tile state in the per-tile publication model: the
 * [token] the current pass renders under, the tiles published SO
 * FAR for it ([tiles], tileIndex → tile, updated one tile at a
 * time as renders land), how many tiles the pass expects in total
 * ([expectedTiles]), and the PREVIOUS pass's tiles ([previous]),
 * kept composed underneath while the new pass fills in — the
 * Moon+ zoom-placeholder rule (blueprint §6): a new render pass
 * never clears what is on screen; each region's old tile stays
 * until its replacement lands, and [previous] is dropped only
 * when the new pass is complete.
 */
internal data class PdfPageTileState<T>(
    val token: PdfTileToken,
    val tiles: Map<Int, T> = emptyMap(),
    val expectedTiles: Int = 0,
    val previous: List<T> = emptyList()
) {
    /** True once every tile of the current pass has been published. */
    val isComplete: Boolean get() = expectedTiles > 0 && tiles.size >= expectedTiles
}

/**
 * Begin a new pass for a page: the state's current tiles become
 * the [PdfPageTileState.previous] layer (kept composed, never
 * cleared first), and the new pass starts empty under [token]
 * expecting [expectedTiles] tiles. Beginning a pass under the
 * token the state ALREADY carries is a resume, not a restart: the
 * published tiles are kept (only the expected count is refreshed),
 * so a window recompute mid-pass never throws away landed tiles.
 */
internal fun <T> pdfBeginTilePass(
    current: PdfPageTileState<T>?,
    token: PdfTileToken,
    expectedTiles: Int
): PdfPageTileState<T> {
    if (current != null && current.token == token) {
        return if (current.expectedTiles == expectedTiles) {
            current
        } else {
            current.copy(expectedTiles = expectedTiles)
        }
    }
    val previousLayer: List<T> = when {
        current == null -> emptyList()
        current.tiles.isNotEmpty() -> current.tiles.values.toList()
        else -> current.previous
    }
    return PdfPageTileState(
        token = token,
        tiles = emptyMap(),
        expectedTiles = expectedTiles,
        previous = previousLayer
    )
}

/**
 * The per-tile publication reducer: one finished tile arrives.
 * Returns the new state with exactly that tile added — every other
 * tile (and the previous layer) untouched, so composition can show
 * this tile the moment it lands while its neighbours are still
 * rendering (blueprint §10 item 4: never hold a whole visible set
 * hostage to its slowest member).
 *
 * A tile whose [token] is not the state's current token is a
 * STALE result (its page left the window, or a newer bucket/region
 * superseded it): the SAME state instance is returned unchanged
 * and the caller must discard (recycle) the tile unpublished.
 * When the arriving tile completes the pass, the previous layer
 * is dropped — every region now has its replacement.
 */
internal fun <T> pdfPublishTile(
    state: PdfPageTileState<T>,
    tileIndex: Int,
    tile: T,
    token: PdfTileToken
): PdfPageTileState<T> {
    if (!pdfTileResultIsCurrent(token, state.token)) return state
    if (state.tiles.containsKey(tileIndex)) return state
    val nextTiles = state.tiles + (tileIndex to tile)
    val complete = state.expectedTiles > 0 && nextTiles.size >= state.expectedTiles
    return state.copy(
        tiles = nextTiles,
        previous = if (complete) emptyList() else state.previous
    )
}

/**
 * The tile indices of a pass that still need rendering: the full
 * grid `0 until [expectedTiles]` minus the ones already published.
 * The orchestrator renders exactly these, in order, checking the
 * token between tiles — a pass resumed after a window change
 * re-renders only what is actually missing.
 */
internal fun pdfMissingTileIndices(state: PdfPageTileState<*>): List<Int> =
    (0 until state.expectedTiles).filter { it !in state.tiles.keys }
