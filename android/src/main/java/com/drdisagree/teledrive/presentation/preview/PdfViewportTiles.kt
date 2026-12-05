package com.drdisagree.teledrive.presentation.preview

import kotlin.math.ceil
import kotlin.math.floor

/**
 * vc206 (report 87 note 5) — the PDF reading surface rebuilt on the
 * IMAGE VIEWER's memory disciplines. The image viewer (ZoomableImage,
 * Telephoto) survives arbitrarily large images because of three
 * rules, and this file is those rules restated for PDF pages:
 *
 *  1. SUBSAMPLING: what is rendered is bounded by the VIEWPORT, not
 *     by the source. A tile set for one page never exceeds
 *     [PDF_TILE_PIXELS_PER_PAGE] pixels, however large the page is
 *     and however deep the zoom — the visible region is rendered at
 *     the zoom's pixels-per-point, and the region SHRINKS as zoom
 *     grows, so the product (region area x zoom^2) stays ~constant
 *     at roughly the viewport's own pixel count.
 *  2. TILING: the region is rendered as tiles of at most
 *     [PDF_VIEWPORT_TILE_MAX_DIM_PX] per side, so no single bitmap is large
 *     and a tile set can be dropped tile by tile.
 *  3. HARD LEDGER, NO PIN EXCEPTION: every tile set's bytes are
 *     reserved in [PdfTileSetLedger] BEFORE the first tile is
 *     allocated, and the ledger's ceiling is absolute — a set that
 *     does not fit is not rendered (the base render stays on
 *     screen), never rendered-then-hoped. There is no "displayed
 *     entries may exceed the budget" clause anywhere in this design:
 *     the displayed sets are bounded BY CONSTRUCTION (rule 1), so
 *     the ledger never has to choose between the ceiling and the
 *     screen.
 *
 * Why vc205's ledger did not hold (the mechanism this replaces):
 * vc205 reserved bytes honestly, but the THING being reserved was a
 * full-page render whose size grows with page area x zoom^2
 * (41.25 MB for one A4 page at bucket 2.5; the 12 MP cap = 48 MB at
 * bucket 6). While reading zoomed, every pause over the 300 ms
 * settle delay published a NEW bucket/region per visible page, so
 * the viewer churned multi-tens-of-MB tile sets continuously; the
 * displayed set could not be evicted (pinned), the incoming set
 * double-resided beside it, and the ledger counted only the bitmaps'
 * byteCount — not PdfRenderer's native (pdfium) render scratch, nor
 * the GPU texture copy the hardware renderer uploads for every
 * displayed bitmap. 96 MB of ledger bytes therefore meant far more
 * than 96 MB of real native memory on the itel S23, and the process
 * died natively ("Pranto Drive keeps stopping") mid-reading. The
 * ledger was not lying about what it counted; it was counting the
 * wrong quantity, because the render model itself was unbounded in
 * everything except that one number.
 *
 * Everything in this file is platform-free and host-testable
 * (PdfViewportTilesTest).
 */

/** Max side of one viewport tile, in pixels: 1024x1024x4 = 4 MB per
 * tile bitmap, half the linear size (a quarter of the bytes) of the
 * vc191 tile cap — smaller tiles mean finer eviction granularity
 * and a smaller transient peak while a set renders tile by tile. */
internal const val PDF_VIEWPORT_TILE_MAX_DIM_PX = 1024

/**
 * The hard per-page pixel cap for one settled tile set: 6 MP
 * (24 MB). A phone viewport is ~2.6 MP (1080x2400); the visible
 * region of ONE page can cover at most the whole viewport, so
 * rendering it at native resolution needs ~2.6 MP, and the tile
 * region around it (visible x 1.5 per axis, see
 * [PDF_TILE_REGION_MARGIN]) needs ~5.9 MP — the cap sits just
 * above that, so at phone viewports the visible region renders at
 * FULL native pixels-per-point at every zoom, and the cap binds
 * only for larger viewports / extreme aspects. Compare vc205: one
 * settled entry could be 12 MP (48 MB) and a full page at bucket
 * 2.5 was 10.3 MP on its way there.
 */
internal const val PDF_TILE_PIXELS_PER_PAGE = 6_000_000L

/**
 * The hard ceiling on ALL tile sets held at once, in bytes:
 * 52 MB. With the per-page cap at 24 MB, this admits two
 * full-viewport pages plus a partial third — everything that can
 * actually be on screen — and nothing more. Combined with the base
 * cache's own 40 MB bound the viewer's total bitmap ceiling is
 * 92 MB, under vc205's (fictional-in-practice) 96 MB, and this time
 * the displayed content is inside the bound by construction.
 */
internal const val PDF_TILE_SET_BUDGET_BYTES = 52L * 1024 * 1024

/**
 * How far beyond the strictly visible region a tile set reaches:
 * the visible fraction is expanded by this fraction OF THE VISIBLE
 * SIZE on each side (so the region is the visible area x 1.5 per
 * axis, clamped to the page), at every zoom — a page-fraction
 * margin would explode in screen terms at deep zoom, a
 * visible-fraction margin stays proportional to the viewport. The
 * margin is the pan headroom: small pans after a settle stay
 * inside the rendered region (still sharp) instead of immediately
 * falling back to the base render, exactly like the image viewer's
 * tile grid over-fetching around the viewport.
 */
internal const val PDF_TILE_REGION_MARGIN = 0.25f

/** Region quantization step for settle stability: sixteenths of
 * a page. Far finer than vc191's half-page steps (which forced a
 * region render to cover up to 4x the visible area at deep zoom),
 * coarse enough that sub-step pans reuse the same set. */
internal const val PDF_TILE_REGION_STEPS = 16

/**
 * The region of one page a settled tile set covers: the page's
 * visible fraction (computed in the viewport model's coordinates,
 * the same inverse transform as [pdfVisibleRegionViewport]),
 * expanded by [PDF_TILE_REGION_MARGIN] of the visible size on
 * each side, then quantized OUTWARD to [PDF_TILE_REGION_STEPS]
 * steps so the
 * region (and its key) is stable across small pans. Degenerate
 * inputs yield the full page.
 */
internal fun pdfViewportTileRegion(
    viewport: androidx.compose.ui.unit.IntSize,
    scale: Float,
    offset: androidx.compose.ui.geometry.Offset,
    pageLeft: Int,
    pageTop: Int,
    pageWidth: Int,
    pageHeight: Int
): PdfRegionSpec {
    val full = PdfRegionSpec(0f, 0f, 1f, 1f)
    if (scale <= 0f || viewport.width <= 0 || viewport.height <= 0 ||
        pageWidth <= 0 || pageHeight <= 0
    ) {
        return full
    }
    val visibleLeft = -offset.x / scale
    val visibleRight = (viewport.width - offset.x) / scale
    val visibleTop = -offset.y / scale
    val visibleBottom = (viewport.height - offset.y) / scale
    var left = ((visibleLeft - pageLeft) / pageWidth).coerceIn(0f, 1f)
    var right = ((visibleRight - pageLeft) / pageWidth).coerceIn(0f, 1f)
    var top = ((visibleTop - pageTop) / pageHeight).coerceIn(0f, 1f)
    var bottom = ((visibleBottom - pageTop) / pageHeight).coerceIn(0f, 1f)
    // Margin first (a fraction of the VISIBLE size on each side),
    // then outward quantization: the rendered region always
    // CONTAINS the visible region.
    val marginX = (right - left) * PDF_TILE_REGION_MARGIN
    val marginY = (bottom - top) * PDF_TILE_REGION_MARGIN
    left = (left - marginX).coerceIn(0f, 1f)
    top = (top - marginY).coerceIn(0f, 1f)
    right = (right + marginX).coerceIn(0f, 1f)
    bottom = (bottom + marginY).coerceIn(0f, 1f)
    val steps = PDF_TILE_REGION_STEPS.toFloat()
    left = floor(left * steps) / steps
    top = floor(top * steps) / steps
    right = ceil(right * steps) / steps
    bottom = ceil(bottom * steps) / steps
    if (right <= left) {
        if (right < 1f) right += 1f / steps else left -= 1f / steps
    }
    if (bottom <= top) {
        if (bottom < 1f) bottom += 1f / steps else top -= 1f / steps
    }
    return PdfRegionSpec(
        left = left.coerceIn(0f, 1f),
        top = top.coerceIn(0f, 1f),
        right = right.coerceIn(0f, 1f),
        bottom = bottom.coerceIn(0f, 1f)
    )
}

/**
 * vc209 (G1) — the page's STRICTLY visible fraction: the same
 * inverse-transform computation as [pdfViewportTileRegion] but
 * WITHOUT the pan margin and WITHOUT the outward quantization.
 * This is the rect the user is actually looking at, used to pick
 * the visible tile set ([pdfVisibleTileIndices]) whose coherent
 * publication vc209 batches: the margin/quantization in the
 * render region exist to give pans headroom, but batching to
 * THAT rect would hold tiles the user cannot see yet and delay
 * the wave for no benefit. A page that does not intersect the
 * viewport yields a degenerate (zero-area) rect, which the
 * batching rule reads as "no visible set — publish per tile".
 * Degenerate inputs yield the full page, like the region fn.
 */
internal fun pdfStrictVisibleRegion(
    viewport: androidx.compose.ui.unit.IntSize,
    scale: Float,
    offset: androidx.compose.ui.geometry.Offset,
    pageLeft: Int,
    pageTop: Int,
    pageWidth: Int,
    pageHeight: Int
): PdfRegionSpec {
    val full = PdfRegionSpec(0f, 0f, 1f, 1f)
    if (scale <= 0f || viewport.width <= 0 || viewport.height <= 0 ||
        pageWidth <= 0 || pageHeight <= 0
    ) {
        return full
    }
    val visibleLeft = -offset.x / scale
    val visibleRight = (viewport.width - offset.x) / scale
    val visibleTop = -offset.y / scale
    val visibleBottom = (viewport.height - offset.y) / scale
    return PdfRegionSpec(
        left = ((visibleLeft - pageLeft) / pageWidth).coerceIn(0f, 1f),
        top = ((visibleTop - pageTop) / pageHeight).coerceIn(0f, 1f),
        right = ((visibleRight - pageLeft) / pageWidth).coerceIn(0f, 1f),
        bottom = ((visibleBottom - pageTop) / pageHeight).coerceIn(0f, 1f)
    )
}

/** The cache-key code for a sixteenth-step [region]: each edge is
 * a step count in 0..16, packed in base 32 so distinct regions
 * never share a key. (pdfRegionKey's half-step packing cannot
 * represent sixteenth steps, hence this sibling.) */
internal fun pdfViewportTileRegionKey(region: PdfRegionSpec): Int {
    val l = (region.left * PDF_TILE_REGION_STEPS).toInt()
    val t = (region.top * PDF_TILE_REGION_STEPS).toInt()
    val r = (region.right * PDF_TILE_REGION_STEPS).toInt()
    val b = (region.bottom * PDF_TILE_REGION_STEPS).toInt()
    return l + t * 32 + r * 1024 + b * 32768
}

/**
 * The pixel size of one page's settled tile set: the [region]'s
 * share of the page, rendered at the settled zoom's
 * pixels-per-point. The page's content-space size is
 * [pageContentWidthPx] x [pageContentHeightPx] (layout pixels at
 * scale 1); at [scale] one content pixel is [scale] screen pixels,
 * so the region's native-resolution size is region-fraction x
 * content-size x scale on each axis — then HARD-CAPPED at
 * [PDF_TILE_PIXELS_PER_PAGE] by [pdfCappedSizePx]. The cap is the
 * subsampling invariant stated as code: whatever the page size and
 * whatever the zoom, one page's tile set is at most 4 MP.
 */
internal fun pdfViewportTileTargetSizePx(
    pageContentWidthPx: Int,
    pageContentHeightPx: Int,
    scale: Float,
    region: PdfRegionSpec
): Pair<Int, Int> {
    if (pageContentWidthPx <= 0 || pageContentHeightPx <= 0 || scale <= 0f) {
        return 1 to 1
    }
    val width = (pageContentWidthPx * (region.right - region.left) * scale)
        .toInt().coerceAtLeast(1)
    val height = (pageContentHeightPx * (region.bottom - region.top) * scale)
        .toInt().coerceAtLeast(1)
    return pdfCappedSizePx(width, height, PDF_TILE_PIXELS_PER_PAGE)
}

/** Bytes of one tile set of [widthPx] x [heightPx] (tiles partition
 * the target exactly, so the target's byte count IS the set's). */
internal fun pdfViewportTileSetBytes(widthPx: Int, heightPx: Int): Long =
    pdfBitmapBytes(widthPx, heightPx)

/**
 * vc207 — which held tile sets may be dropped to make ledger room
 * for a new set: ONLY sets that are neither in the current settled
 * set ([settledKeys]) nor currently composed/displayed
 * ([displayedKeys], the viewer's composition window incl. overscan).
 *
 * vc206's orchestrator, when admission failed, first dropped stale
 * sets and then dropped THE PAGE'S OWN DISPLAYED SET and retried —
 * so a page on screen could lose its sharp layer to admit another
 * page's set, fall back to the blurry base render, and re-sharpen
 * when its own set was re-rendered later: the sharp -> blurry ->
 * sharp oscillation in his vc206 field report ("flickers randomly,
 * won't stay stable"). Under this rule a displayed set is NEVER
 * dropped for admission; if nothing droppable frees enough room,
 * the new set is simply not rendered yet (its page keeps whatever
 * it already shows — its previous set, or the base render) and a
 * later settle retries. A displayed set leaves only by being
 * REPLACED, atomically, by its own page's fully-rendered successor,
 * or when its page leaves the composition window entirely.
 */
internal fun pdfTileKeysDroppableForAdmission(
    heldKeys: Set<Int>,
    settledKeys: Set<Int>,
    displayedKeys: Set<Int>
): Set<Int> = heldKeys - settledKeys - displayedKeys

/**
 * vc206 — the hard ledger for settled tile sets, the tile-side
 * sibling of [PdfBitmapBudget] with one deliberate difference in
 * contract: there is NO pin exception and NO degradation path.
 * Admission is binary — a set is reserved in full before it renders,
 * or it does not render. The displayed sets fit by construction
 * (see the file header), so refusal can only mean "more sets are
 * held than can be on screen" (stale sets of pages scrolled past),
 * which the viewer resolves by dropping stale sets, never by
 * exceeding the ceiling.
 *
 * Synchronized: renders complete on Dispatchers.IO while set
 * replacement happens on the main thread.
 */
internal class PdfTileSetLedger(val maxBytes: Long = PDF_TILE_SET_BUDGET_BYTES) {
    private var reservedInternal = 0L

    val reservedBytes: Long
        @Synchronized get() = reservedInternal

    val availableBytes: Long
        @Synchronized get() = (maxBytes - reservedInternal).coerceAtLeast(0L)

    /** Atomically reserve one tile set's [bytes]; false (no change) if it would exceed the ceiling. */
    @Synchronized
    fun tryAcquire(bytes: Long): Boolean {
        if (bytes < 0L || bytes > maxBytes - reservedInternal) return false
        reservedInternal += bytes
        return true
    }

    /** Return a reservation previously acquired. Over-release clamps at zero. */
    @Synchronized
    fun release(bytes: Long) {
        reservedInternal = (reservedInternal - bytes).coerceAtLeast(0L)
    }
}
