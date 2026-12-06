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
 * vc209 (his vc208 phone verdict, video forensics §3/§5): the live
 * model above is kept — its wins are protected (no crash, rest
 * pages sharp and stable, median time-to-sharp ~0.05 s) — and its
 * measured cost side is mitigated here:
 *  - G1/G5 (patchwork sharpening in waves ~0.2–0.3 s apart, late
 *    single-region pop-ins): per-tile publication is now BATCHED
 *    for the strictly-visible tiles of a visible page — they land
 *    in [PdfPageTileState.heldTiles] and publish together the
 *    moment the visible set completes, over the previous layer
 *    that keeps showing meanwhile — while overscan/off-screen
 *    tiles still publish one by one the moment they land. The
 *    hold is bounded by the visible set of ONE page (a handful of
 *    tiles), never by the whole window. Within a page, tiles also
 *    render CENTRE-OUT from the visible rect ([pdfCentreOutTileOrder])
 *    instead of grid order, so the visible set finishes as one
 *    fast wave instead of a top-to-bottom instalment plan.
 *  - G3 (ghost/double-drawn content): the previous layer's draw
 *    list is now a pure decision ([pdfPreviousLayerVisible]): a
 *    previous tile is drawn only while it intersects the CURRENT
 *    pass's region (the current visible page rect, margins
 *    included) and is not yet fully covered by a landed current
 *    tile — and PdfPage draws it inside the same page layer and
 *    the same clip as the live tiles, so no stale-region copy can
 *    paint outside the current page viewport.
 *  - G4 (blank white flash on open/switch): the open/loading
 *    decision is pure ([pdfPageShowsLoading] /
 *    [pdfOpenLoadingVisible]) — a page area shows the viewer's
 *    loading state until its first base or tile content lands,
 *    never bare white.
 *
 * vc210 (his vc209 phone verdict: "very fast, but the flickering
 * still arrives, it's not so stable" — every remaining artifact
 * is in the post-gesture tail, forensics §4): vc209 batched the
 * visible set of ONE page, but the orchestrator still rendered
 * page-by-page, so a second visible page's visible tiles waited
 * behind the first page's MARGIN tiles, and the two pages'
 * waves landed ~0.2–0.3 s apart — patchwork across the page
 * boundary, plus stragglers from margin work interleaved with
 * visible work. This round adds the blueprint's gl_sync
 * discipline (§5, §10 item 7) as pure scheduling:
 *  - TWO-PHASE PASS ORDER ([pdfPassRenderOrder]): phase 1 is
 *    ONLY the strictly-visible missing tiles of ALL visible
 *    pages (the synchronous fill); phase 2 is everything else
 *    (margin tiles, overscan pages). No non-visible tile may
 *    render ahead of a visible one, on any page.
 *  - VIEWPORT-COHERENT PUBLICATION: when motion has ended
 *    ([pdfSyncFillApplies] — no gesture in flight and the
 *    transform did not move during the coalesce window), the
 *    orchestrator holds phase-1 tiles and publishes them in ONE
 *    burst through [pdfPublishTile] when the fill completes,
 *    so every visible page's held set flushes in the same
 *    publication step instead of page-by-page waves. During
 *    motion nothing changes: per-tile publication as vc208/209.
 *  - G3 residual: [pdfPreviousLayerVisible]'s coverage test is
 *    now UNION coverage ([pdfRectCoveredByUnion]) — vc209 dropped
 *    a previous tile only when ONE landed tile contained it, so
 *    after a zoom change (different grid) a previous tile covered
 *    by two or four new tiles stayed in the draw list for the
 *    whole pass, double-drawing under its replacements.
 *
 * vc211 (his vc210 phone verdict: no crash, scroll speed fine,
 * but blur is the COMMON state — pages sharpen eventually, very
 * slowly — plus a slight residual flicker; diagnosis report
 * 107b, mechanisms M1–M5): the render scale and the displayed-set
 * eviction rule were DISPROVED as causes; the defects were in
 * this reducer's publication discipline:
 *  - M1 (held-tile flush deadlock): a held visible set could
 *    become complete by REDEFINITION (a resume under a shifted
 *    strict-visible rect, or an overscan arrival) without any
 *    code path flushing it — the sharp tiles sat rendered but
 *    unpublished while [pdfMissingTileIndices] excluded them, so
 *    no future work was ever queued for them. Fixed by making
 *    flush-if-complete a reducer INVARIANT
 *    ([pdfFlushHeldIfComplete]): it is applied at the end of
 *    every publication step and of the resume split, so no state
 *    can sit on a complete-but-held visible set.
 *  - M2 (previous-layer collapse): a token change demoted ONLY
 *    the partial pass's landed tiles to [PdfPageTileState.previous],
 *    discarding the older, fuller previous layer — sharp
 *    placeholder coverage shrank to one tile and the rest fell
 *    back to base blur, and each collapse/re-land read as
 *    flicker. The token-change branch now MERGES layers
 *    (old previous + landed + held, de-duplicated by tile
 *    bounds, newest last): a partial pass can only ADD coverage.
 *  - Batch publication ([pdfPublishTiles]): the sync-fill burst
 *    applies a page's whole burst list through the reducer and
 *    returns ONE state, so the orchestrator writes state once
 *    per page — no intermediate held/partial states of a burst
 *    are observable (publication coherence, G-family guard).
 *  Motion per-tile publication, budgets, the window and gesture
 *  code are UNTOUCHED (vc208/vc210's praised speed is protected).
 *  M3 (full-region re-render per region step) and M4
 *  (collectLatest cancellation + phase-1 serial sum) are
 *  MITIGATED, not eliminated: their products are no longer lost
 *  or hidden — landed work stays visible via the merge + flush
 *  above — but the region model itself is pinned by
 *  PdfViewportTilesTest and a page-fixed block grid is out of
 *  this slice's scope. The CPU PdfRenderer ceiling stands: no
 *  GPU parity is claimed.
 *
 * vc212 (his vc211 phone verdict: sharpness FIXED and phone-
 * verified — "the sharpness stays, zoom in/out works" — the ONLY
 * remaining PDF defect is flicker: "random glitches, it's not
 * stable"): with M1/M2 closed, the residual flicker seam is the
 * region-step republication churn inside M3. The render token
 * carries the regionKey, so EVERY 1/16-page region step at an
 * UNCHANGED zoom bucket began a new pass: the whole published
 * sharp set was demoted to the previous layer, the whole shifted
 * region was re-rendered (tile indices are grid-relative to the
 * region, so no landed tile is ever reused across a step), and
 * the visible area was re-published with new tile instances
 * rasterized under a shifted render matrix — the drawn tile
 * covering every visible sub-area swapped at every step even
 * though the required quality never changed. At reading scroll
 * pace that is a full-visible-area raster swap every ~1/16 page,
 * plus a full region of serial renders per step feeding M4's
 * cancel/retry cycle. Fixed at the seam by REGION REUSE
 * ([pdfPassRegionReusable]): while the live pass's bucket is
 * unchanged and its region still CONTAINS the strictly-visible
 * rect, the orchestrator keeps the existing region (and hence
 * its token, grid and landed tiles) — no demotion, no re-render,
 * no re-publication; a new pass begins only when the visible
 * rect leaves the covered region or the bucket changes. This is
 * the Moon+ block-persistence rule (blueprint §5/§6: a block
 * with a texture is drawn, never re-rendered on revisit) applied
 * at this viewer's region granularity; the region model itself
 * (PdfViewportTiles) is untouched. Publication monotonicity
 * follows: at a constant bucket, the tile drawn over any visible
 * sub-area cannot be replaced while the region covering it is
 * still the live pass's region.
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
 *
 * vc209: [visibleTiles] is the subset of this pass's tiles that
 * intersect the page's strictly-visible rect (empty for an
 * overscan-only page), and [heldTiles] is where a landed visible
 * tile waits until its visible set-mates have all landed
 * ([pdfPublishTile] flushes the whole held set into [tiles] in
 * one step — G1's coherent visible wave). [region] is the pass's
 * render region, kept so the previous layer can be clipped to
 * the current visible page rect ([pdfPreviousLayerVisible]).
 */
internal data class PdfPageTileState<T>(
    val token: PdfTileToken,
    val tiles: Map<Int, T> = emptyMap(),
    val expectedTiles: Int = 0,
    val previous: List<T> = emptyList(),
    val visibleTiles: Set<Int> = emptySet(),
    val heldTiles: Map<Int, T> = emptyMap(),
    val region: PdfRegionSpec? = null
) {
    /** True once every tile of the current pass has been published. */
    val isComplete: Boolean
        get() = expectedTiles > 0 && heldTiles.isEmpty() && tiles.size >= expectedTiles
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
    expectedTiles: Int,
    visibleTiles: Set<Int> = emptySet(),
    region: PdfRegionSpec? = null,
    boundsOf: (T) -> PdfRegionSpec? = { null }
): PdfPageTileState<T> {
    if (current != null && current.token == token) {
        if (current.expectedTiles == expectedTiles &&
            current.visibleTiles == visibleTiles &&
            current.region == region
        ) {
            return current
        }
        // vc209: a resume under a refreshed visible set must not
        // strand held tiles: a held tile the new set no longer
        // counts as visible publishes immediately (it is overscan
        // now, and overscan publishes per tile); the rest stay
        // held for the new set's completion.
        val released = current.heldTiles.filterKeys { it !in visibleTiles }
        val stillHeld = current.heldTiles.filterKeys { it in visibleTiles }
        // vc211 (M1): the redefinition itself can COMPLETE the
        // visible set — the new set may be exactly (or a subset
        // of) what is already held. vc210 never flushed that
        // case: the held tiles sat unpublished indefinitely
        // because pdfMissingTileIndices excludes held tiles, so
        // no future arrival for the page was guaranteed. The
        // flush-if-complete invariant is applied to the resumed
        // state before it is returned.
        return pdfFlushHeldIfComplete(
            current.copy(
                expectedTiles = expectedTiles,
                visibleTiles = visibleTiles,
                region = region,
                tiles = current.tiles + released,
                heldTiles = stillHeld
            )
        )
    }
    // vc211 (M2): the previous layer MERGES, never collapses.
    // vc210 demoted only the outgoing pass's landed tiles, so a
    // pass that landed even ONE tile before being superseded
    // shrank the placeholder layer to that one tile and the
    // older full layer was discarded — the page fell back to
    // base blur over almost its whole area, and every collapse /
    // re-land was a flicker event. The merged layer is the old
    // previous layer, then the outgoing pass's published tiles,
    // then its held tiles, de-duplicated by tile bounds
    // ([boundsOf]; tiles without bounds de-duplicate by identity
    // of the tile value itself) keeping the NEWEST copy LAST —
    // PdfPage draws the list in order, later on top, so the
    // freshest copy of each area wins. A partial pass can now
    // only ADD placeholder coverage, never remove it.
    val previousLayer: List<T> = when {
        current == null -> emptyList()
        else -> {
            val merged = LinkedHashMap<Any, T>()
            fun addMerged(tile: T) {
                val key: Any = boundsOf(tile) ?: tile as Any
                merged.remove(key)
                merged[key] = tile
            }
            current.previous.forEach(::addMerged)
            current.tiles.values.forEach(::addMerged)
            current.heldTiles.values.forEach(::addMerged)
            merged.values.toList()
        }
    }
    return PdfPageTileState(
        token = token,
        tiles = emptyMap(),
        expectedTiles = expectedTiles,
        previous = previousLayer,
        visibleTiles = visibleTiles,
        region = region
    )
}

/**
 * vc211 (M1) — the flush-if-complete INVARIANT: if a state's
 * held tiles, together with its already-published tiles, cover
 * the whole (in-range) visible set, and at least one visible
 * tile is actually held, the held tiles flush into
 * [PdfPageTileState.tiles] in this one step — dropping the
 * previous layer iff the pass is thereby complete, exactly as
 * the completing visible arrival does in [pdfPublishTile].
 * Every reducer path that can leave a complete-but-held set
 * behind (both publication branches, the resume split) applies
 * this before returning, so the deadlock is impossible by
 * construction rather than by enumerating its triggers.
 * Returns the SAME instance when no flush applies.
 */
private fun <T> pdfFlushHeldIfComplete(
    state: PdfPageTileState<T>
): PdfPageTileState<T> {
    if (state.heldTiles.isEmpty()) return state
    val visibleSet = state.visibleTiles.filter { it in 0 until state.expectedTiles }
    if (visibleSet.isEmpty()) return state
    if (visibleSet.none { it in state.heldTiles }) return state
    val landed = state.tiles.keys + state.heldTiles.keys
    if (!visibleSet.all { it in landed }) return state
    val nextTiles = state.tiles + state.heldTiles
    val complete = state.expectedTiles > 0 && nextTiles.size >= state.expectedTiles
    return state.copy(
        tiles = nextTiles,
        heldTiles = emptyMap(),
        previous = if (complete) emptyList() else state.previous
    )
}

/**
 * The publication reducer: one finished tile arrives.
 *
 * vc208's rule, kept for OVERSCAN tiles: the tile is added to
 * [PdfPageTileState.tiles] immediately — composition can show it
 * the moment it lands while its neighbours are still rendering.
 *
 * vc209's rule for VISIBLE tiles (G1/G5): a tile in the state's
 * [PdfPageTileState.visibleTiles] set is HELD in
 * [PdfPageTileState.heldTiles] — rendered, accepted, but not yet
 * composed — until every visible tile of the pass has landed;
 * the arrival that completes the visible set flushes ALL held
 * tiles into [PdfPageTileState.tiles] in this one step, so the
 * visible region sharpens coherently over the previous layer
 * instead of in per-tile waves. The hold is bounded by the
 * visible set of this one page only; overscan tiles are never
 * held, and a page with an empty visible set (overscan-only, or
 * a degenerate visible rect) publishes exactly as vc208 did.
 *
 * A tile whose [token] is not the state's current token is a
 * STALE result (its page left the window, or a newer bucket/region
 * superseded it): the SAME state instance is returned unchanged
 * and the caller must discard (recycle) the tile unpublished —
 * including when the stale tile would have completed the visible
 * set. A tile index already published or held is likewise a
 * duplicate: same instance, caller recycles. When the arriving
 * tile completes the whole pass, the previous layer is dropped —
 * every region now has its replacement.
 */
internal fun <T> pdfPublishTile(
    state: PdfPageTileState<T>,
    tileIndex: Int,
    tile: T,
    token: PdfTileToken
): PdfPageTileState<T> {
    if (!pdfTileResultIsCurrent(token, state.token)) return state
    if (state.tiles.containsKey(tileIndex) || state.heldTiles.containsKey(tileIndex)) {
        return state
    }
    val visibleSet = state.visibleTiles.filter { it in 0 until state.expectedTiles }
    if (tileIndex in visibleSet) {
        val landed = state.tiles.keys + state.heldTiles.keys + tileIndex
        if (!visibleSet.all { it in landed }) {
            // Visible set still incomplete: hold this tile. The
            // previous layer (and the base render) keep showing
            // the visible region meanwhile.
            return pdfFlushHeldIfComplete(
                state.copy(heldTiles = state.heldTiles + (tileIndex to tile))
            )
        }
        // This arrival completes the visible set: flush every
        // held tile plus this one as ONE publication step.
        val nextTiles = state.tiles + state.heldTiles + (tileIndex to tile)
        val complete = state.expectedTiles > 0 && nextTiles.size >= state.expectedTiles
        return state.copy(
            tiles = nextTiles,
            heldTiles = emptyMap(),
            previous = if (complete) emptyList() else state.previous
        )
    }
    val nextTiles = state.tiles + (tileIndex to tile)
    val complete = state.expectedTiles > 0 && state.heldTiles.isEmpty() &&
        nextTiles.size >= state.expectedTiles
    // vc211 (M1): an OVERSCAN arrival must also run the
    // flush-if-complete invariant — vc210 checked completion
    // only inside the visible-arrival branch, so a held set
    // that was already complete (e.g. completed by a resume
    // redefinition) was never flushed by later overscan work.
    return pdfFlushHeldIfComplete(
        state.copy(
            tiles = nextTiles,
            previous = if (complete) emptyList() else state.previous
        )
    )
}

/**
 * vc211 — the BATCH publication reducer for the sync-fill
 * burst: applies [pdfPublishTile] over a page's whole burst
 * list ([tiles], tileIndex → tile, all rendered under [token])
 * and returns ONE resulting state. The fold is internal: no
 * intermediate held/partial state is ever returned, so a caller
 * that writes the result once exposes the burst as a single
 * publication step for the page — every visible tile of the
 * burst appears together, or (for a stale token / all-duplicate
 * burst) nothing changes and the SAME instance is returned so
 * the caller can recycle the unpublished tiles. Publication
 * coherence guard for the G family: a burst can never be
 * observed half-applied.
 */
internal fun <T> pdfPublishTiles(
    state: PdfPageTileState<T>,
    tiles: Map<Int, T>,
    token: PdfTileToken
): PdfPageTileState<T> {
    var next = state
    for ((tileIndex, tile) in tiles) {
        next = pdfPublishTile(next, tileIndex, tile, token)
    }
    return next
}

/**
 * The tile indices of a pass that still need rendering: the full
 * grid `0 until [expectedTiles]` minus the ones already published
 * OR held (a held tile has landed — re-rendering it would only
 * produce a duplicate the reducer rejects). The orchestrator
 * renders exactly these, checking the token between tiles — a
 * pass resumed after a window change re-renders only what is
 * actually missing.
 */
internal fun pdfMissingTileIndices(state: PdfPageTileState<*>): List<Int> =
    (0 until state.expectedTiles).filter {
        it !in state.tiles.keys && it !in state.heldTiles.keys
    }

/** Whether two page-fraction rects overlap with positive area. */
private fun pdfRectsIntersect(a: PdfRegionSpec, b: PdfRegionSpec): Boolean =
    a.left < b.right && a.right > b.left && a.top < b.bottom && a.bottom > b.top

/**
 * vc210 (G3) — [target] minus [cutter], as 0–4 positive-area
 * rects (the standard rectangle difference: full-height strips
 * left/right of the intersection, plus the intersection's own
 * column above/below it). Disjoint rects return [target] whole.
 */
private fun pdfRectSubtract(
    target: PdfRegionSpec,
    cutter: PdfRegionSpec
): List<PdfRegionSpec> {
    val ix0 = maxOf(target.left, cutter.left)
    val iy0 = maxOf(target.top, cutter.top)
    val ix1 = minOf(target.right, cutter.right)
    val iy1 = minOf(target.bottom, cutter.bottom)
    if (ix0 >= ix1 || iy0 >= iy1) return listOf(target)
    val out = ArrayList<PdfRegionSpec>(4)
    if (target.left < ix0) {
        out += PdfRegionSpec(target.left, target.top, ix0, target.bottom)
    }
    if (ix1 < target.right) {
        out += PdfRegionSpec(ix1, target.top, target.right, target.bottom)
    }
    if (target.top < iy0) {
        out += PdfRegionSpec(ix0, target.top, ix1, iy0)
    }
    if (iy1 < target.bottom) {
        out += PdfRegionSpec(ix0, iy1, ix1, target.bottom)
    }
    return out.filter { it.right > it.left && it.bottom > it.top }
}

/**
 * vc210 (G3) — whether the UNION of [covering] rects fully covers
 * [target]: every point of [target] lies in at least one covering
 * rect. Computed by successive subtraction ([pdfRectSubtract]);
 * covering rects are expanded by a small epsilon first, absorbing
 * the float seams between adjacent tile edges (the same epsilon
 * discipline as the vc209 single-rect containment this replaces).
 * This is the common case after a zoom change: the new bucket's
 * grid differs from the old pass's, so one previous tile is
 * typically covered by two or four new tiles TOGETHER and by no
 * single one of them.
 */
internal fun pdfRectCoveredByUnion(
    target: PdfRegionSpec,
    covering: List<PdfRegionSpec>
): Boolean {
    if (target.right <= target.left || target.bottom <= target.top) return false
    val eps = 0.0001f
    var remaining = listOf(target)
    for (rect in covering) {
        if (remaining.isEmpty()) break
        val expanded = PdfRegionSpec(
            rect.left - eps, rect.top - eps, rect.right + eps, rect.bottom + eps
        )
        remaining = remaining.flatMap { pdfRectSubtract(it, expanded) }
    }
    return remaining.isEmpty()
}

/**
 * vc209 (G1/G5) — which tiles of a pass grid intersect the page's
 * strictly-visible rect: the batching set for [pdfPublishTile].
 * Tile bounds come from [pdfTileBounds] (the tile's page-fraction
 * rect inside the pass's render [area]), so this is the same
 * page-fraction space the compositor draws in. A degenerate
 * [visible] rect (zero area — the page is not actually on screen)
 * yields the empty set, which disables batching for the pass:
 * every tile publishes per tile, exactly as vc208.
 */
internal fun pdfVisibleTileIndices(
    grid: List<PdfTileRect>,
    areaWidthPx: Int,
    areaHeightPx: Int,
    area: PdfRegionSpec,
    visible: PdfRegionSpec
): Set<Int> {
    if (visible.right <= visible.left || visible.bottom <= visible.top) return emptySet()
    return grid.indices.filter { index ->
        pdfRectsIntersect(
            pdfTileBounds(area, areaWidthPx, areaHeightPx, grid[index]),
            visible
        )
    }.toSet()
}

/**
 * vc209 (G1/G5) — the render order for one page's missing tiles:
 * CENTRE-OUT from [focus] (the strictly-visible rect for a
 * visible page, the render region itself for an overscan page),
 * nearest tile centre first, index order breaking ties. vc208
 * rendered a page's tiles in grid (row-major) order, so a stop's
 * sharpening wave walked the page top-to-bottom in instalments
 * and the far row could land ~1 s late (the G5 pop-ins); with
 * centre-out order the visible set is served first and finishes
 * as one fast wave, and [pdfPublishTile]'s visible-set hold makes
 * that wave publish coherently.
 */
internal fun pdfCentreOutTileOrder(
    indices: List<Int>,
    grid: List<PdfTileRect>,
    areaWidthPx: Int,
    areaHeightPx: Int,
    area: PdfRegionSpec,
    focus: PdfRegionSpec
): List<Int> {
    if (indices.size <= 1) return indices
    val focusX = (focus.left + focus.right) / 2f
    val focusY = (focus.top + focus.bottom) / 2f
    return indices.sortedWith(compareBy({ index ->
        val bounds = pdfTileBounds(area, areaWidthPx, areaHeightPx, grid[index])
        val dx = (bounds.left + bounds.right) / 2f - focusX
        val dy = (bounds.top + bounds.bottom) / 2f - focusY
        dx * dx + dy * dy
    }, { it }))
}

/**
 * vc209 (G3) — which of the PREVIOUS pass's tiles may still be
 * drawn, as indices into [previousBounds] (page-fraction rects,
 * the same space the live tiles are drawn in — the previous
 * layer shares the live layer's page-space→screen transform by
 * construction, both being children of the one page layer).
 *
 * A previous tile is drawn only while BOTH hold:
 *  - it intersects [clip], the CURRENT pass's region (the current
 *    visible page rect, margins included): a tile from a stale
 *    region that the view has moved away from is never painted —
 *    vc208 drew every previous tile unconditionally for the whole
 *    pass, so a superseded region's copy stayed on screen outside
 *    the current page viewport, the offset second copy in the
 *    field frames;
 *  - the landed current tiles do not yet fully cover it: once
 *    its replacement has landed, the old tile underneath is a
 *    pure double-draw (its uncovered slivers are exactly the
 *    ghost edges), so it leaves the draw list the moment it is
 *    covered.
 *
 * vc210: "covered" is UNION coverage ([pdfRectCoveredByUnion]),
 * not vc209's single-tile containment — after a zoom change the
 * new grid rarely aligns with the old, so a previous tile is
 * covered by several landed tiles together; under the old test
 * it stayed in the draw list (double-drawn under opaque
 * replacements) for the whole pass.
 */
internal fun pdfPreviousLayerVisible(
    previousBounds: List<PdfRegionSpec>,
    landedBounds: List<PdfRegionSpec>,
    clip: PdfRegionSpec
): List<Int> = previousBounds.indices.filter { index ->
    val bounds = previousBounds[index]
    pdfRectsIntersect(bounds, clip) &&
        !pdfRectCoveredByUnion(bounds, landedBounds)
}

/**
 * vc209 (G4) — whether one page's area shows the viewer's loading
 * state: until the page has ANY content of its own — its base
 * render ([hasBase]) or any tile content, current or previous
 * ([hasTileContent]) — the page area is the loading state, never
 * bare white. The moment either lands, the loading state leaves
 * and never returns for that page.
 */
internal fun pdfPageShowsLoading(hasBase: Boolean, hasTileContent: Boolean): Boolean =
    !hasBase && !hasTileContent

/**
 * vc209 (G4) — whether the viewer as a whole is still in its
 * open state (session not open yet, or the page-dimensions
 * pre-pass has not landed): the full-area loading state shows
 * for the whole of it, so a file open/switch never presents a
 * bare white viewer before the first page can be placed.
 */
internal fun pdfOpenLoadingVisible(sessionReady: Boolean, pageSizesReady: Boolean): Boolean =
    !sessionReady || !pageSizesReady

/**
 * vc210 — one page's prepared work for a single orchestrator
 * pass: the still-missing tiles split into the STRICTLY-VISIBLE
 * ones ([visibleMissing], in the order they should render —
 * centre-out, as the orchestrator computed them) and everything
 * else ([otherMissing]: the same page's margin tiles; for an
 * overscan-only page this is the whole list and [visibleMissing]
 * is empty). The split is what the two-phase order below is
 * built from.
 */
internal data class PdfPageRenderWork(
    val pageIndex: Int,
    val visibleMissing: List<Int>,
    val otherMissing: List<Int>
)

/** vc210 — one tile render in a pass, in execution order.
 * [syncFill] marks phase-1 (strictly-visible) work: the fill
 * that must complete before any phase-2 tile renders. */
internal data class PdfTileWorkItem(
    val pageIndex: Int,
    val tileIndex: Int,
    val syncFill: Boolean
)

/**
 * vc210 (G1/G5, blueprint gl_sync) — the execution order for one
 * orchestrator pass over [work] (pages already in settle
 * priority order: visible pages first, centre-out):
 *
 *  - PHASE 1 — every page's [PdfPageRenderWork.visibleMissing],
 *    page by page in work order, each page's tiles in their
 *    prepared (centre-out) order. This is the synchronous fill:
 *    when motion ends, the tiles the user is actually looking at
 *    — across ALL visible pages — render before anything else.
 *  - PHASE 2 — every page's [PdfPageRenderWork.otherMissing],
 *    same page order: margin tiles and overscan pages, the
 *    pan-headroom work, which the user cannot see yet.
 *
 * vc209's pass rendered page-by-page through each page's FULL
 * region, so the second visible page's visible wave waited
 * behind the first page's margin tiles and the two waves landed
 * apart — patchwork across the page boundary in the post-gesture
 * tail. Under this order the visible set of the whole viewport
 * is the first work the render thread touches after a stop, and
 * no straggler can be queued behind off-screen work.
 */
internal fun pdfPassRenderOrder(work: List<PdfPageRenderWork>): List<PdfTileWorkItem> {
    val out = ArrayList<PdfTileWorkItem>()
    for (page in work) {
        for (tileIndex in page.visibleMissing) {
            out += PdfTileWorkItem(page.pageIndex, tileIndex, syncFill = true)
        }
    }
    for (page in work) {
        for (tileIndex in page.otherMissing) {
            out += PdfTileWorkItem(page.pageIndex, tileIndex, syncFill = false)
        }
    }
    return out
}

/**
 * vc210 — whether a pass is the motion-end SYNC FILL, the pass
 * whose phase-1 tiles the orchestrator collects and publishes in
 * one viewport-wide burst (see the file header): motion has
 * ended — no gesture is in flight — AND the transform did not
 * move during the pass's coalesce window, i.e. this pass is
 * working on the position the view actually came to rest at,
 * not on a position a fling is still passing through. A pass
 * that fails either test is a motion pass and keeps vc208/209's
 * immediate per-tile publication, so nothing about scroll speed
 * or during-motion sharpening changes.
 */
internal fun pdfSyncFillApplies(
    gestureActive: Boolean,
    transformMovedDuringCoalesce: Boolean
): Boolean = !gestureActive && !transformMovedDuringCoalesce

/**
 * vc212 — whether the orchestrator may keep a page's EXISTING
 * pass region (and with it the pass's token, tile grid and every
 * landed tile) for the current transform, instead of beginning a
 * new pass under the freshly computed region.
 *
 * Reuse is allowed only while BOTH hold:
 *  - the zoom bucket is unchanged ([PdfPageTileState.token]'s
 *    bucket equals [bucketTenths]): a bucket change is a quality
 *    change — the new scale's tiles must render (sharpness is
 *    protected ground; reuse must never keep a lower-bucket
 *    render on screen at a higher zoom);
 *  - the existing pass's region still CONTAINS the page's
 *    current strictly-visible rect ([strictVisible], the
 *    unquantized rect the user is actually looking at): every
 *    visible sub-area is then already covered by the live pass's
 *    grid at the current bucket, so a new pass could only
 *    re-render and re-publish equivalent content — the region-
 *    step republication churn this rule exists to stop.
 *
 * Anything else — no existing pass, no recorded region, a null
 * or degenerate [strictVisible] (an overscan-only page, whose
 * region steps keep vc208's per-step behaviour), or a visible
 * rect that has scrolled even a hair outside the covered region
 * — returns false and the orchestrator takes the ordinary
 * new-pass path. Containment is the union-coverage test
 * ([pdfRectCoveredByUnion]) against the single region rect, so
 * it carries that test's float-seam epsilon discipline.
 */
internal fun pdfPassRegionReusable(
    existing: PdfPageTileState<*>?,
    bucketTenths: Int,
    strictVisible: PdfRegionSpec?
): Boolean {
    if (existing == null) return false
    if (existing.token.bucketTenths != bucketTenths) return false
    val region = existing.region ?: return false
    val visible = strictVisible ?: return false
    if (visible.right <= visible.left || visible.bottom <= visible.top) return false
    return pdfRectCoveredByUnion(visible, listOf(region))
}
