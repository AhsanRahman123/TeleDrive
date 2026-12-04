package com.drdisagree.teledrive.presentation.preview

import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt

/**
 * vc189 Note 11 — PDF full quality at rest: the pure math behind the
 * settle-sharp re-render. Everything in this file is platform-free so
 * the bucket / cap / region logic is host-testable (PdfHiResTest).
 *
 * The binding rule is FULL QUALITY, nothing reduced for speed: the
 * motion path (pinch/scroll, transform-only graphicsLayer writes over
 * the base render) is untouched, and when the view settles the visible
 * pages are re-rendered at the settled zoom bucket so the pixels on
 * screen are real rendered pixels, not an upscale of the base bitmap.
 * The only cap is a memory cap on a single FULL-PAGE render; above it
 * the visible region is rendered at native resolution instead, so
 * on-screen pixels are still always full-resolution.
 */

/** How long scale/offset/scroll must stay quiet before pages re-render. */
internal const val PDF_SETTLE_DELAY_MS = 300L

/** The base render width every bucket is a multiple of (PdfPreview's TARGET_WIDTH). */
internal const val PDF_BASE_RENDER_WIDTH = 1080

/**
 * Hard memory cap for one settled render: ~12 megapixels (48 MB of
 * bitmap). vc189 set this at 24 MP, which permits a single ~92 MB
 * bitmap — a root cause of the vc190 Note 9 crash on the itel S23
 * (see D-pdf.md). vc191 lowers the FULL-PAGE threshold to 12 MP:
 * above it the visible region is rendered instead, at the SAME
 * pixels-per-point, so on-screen quality is unchanged; the region
 * render size cap in [pdfRegionRenderSizePx] follows the same
 * constant. Settled renders are additionally tiled (PdfTiles.kt), so
 * no single bitmap exceeds 2048 px per side whatever this cap is.
 */
internal const val PDF_HIRES_MAX_PIXELS = 12_000_000L

/** Hard memory cap for one full-page hi-res render's width. */
internal const val PDF_HIRES_MAX_WIDTH = 4320

/** Hi-res cache bounds: 3 entries / 64 MB, split from the base cache so
 * hi-res renders can never evict the base pages scrolling depends on.
 * Combined with the base cache (8 pages / 48 MB) the PDF bitmap ceiling
 * is ~112 MB, per-PDF and freed when the viewer closes. */
internal const val PDF_HIRES_CACHE_MAX_ENTRIES = 3
internal const val PDF_HIRES_CACHE_MAX_BYTES = 64L * 1024 * 1024

/**
 * vc205 (report 84 note 3) — the HARD global ceiling on PDF bitmap
 * memory for one viewer, enforced by [PdfBitmapBudget] across the
 * base cache + the hi-res cache + the in-flight render combined.
 *
 * Why the old "~112 MB ceiling" (48 base + 64 hi-res) was not a
 * ceiling — the arithmetic that convicts it, for a scanned A4 book
 * (595x842 pt) on the itel S23:
 *  - base page: 1080 x 1528 px = 6.60 MB; up to 4 pages are composed
 *    at scale 1 (visible + 1 overscan each way) = 26.4 MB pinned.
 *  - hi-res entry at bucket 2.5 (the double-tap mid level): a
 *    FULL-PAGE 2700 x 3820 render = 41.25 MB. Two settle-visible
 *    pages = 82.5 MB, BOTH PINNED (displayed), so the 64 MB hi-res
 *    cache's put loop finds no legal victim and keeps both — the
 *    cache is 18.5 MB over its own budget with no bound on the
 *    mechanism (bucket 6 region entries cap at 48 MB each: two
 *    pinned = 96 MB, three = 144 MB).
 *  - the in-flight render is in NO cache: a tile set accumulates up
 *    to PDF_HIRES_MAX_PIXELS x 4 = 48 MB on top of whatever the
 *    caches already hold.
 *  Total worst case before vc205: 48 (base) + 144 (pinned hi-res)
 *  + 48 (in-flight) = 240 MB of bitmaps on a ~4 GB RAM phone whose
 *  per-app native allocation is far below that — force close while
 *  scrolling or even while staying zoomed in a book, exactly the
 *  field report. 96 MB sits under the old CLAIMED ceiling while
 *  now being a real one: every allocation reserves against it
 *  first, and a render that does not fit degrades in resolution
 *  (see [PDF_HIRES_MIN_PIXELS]) instead of exceeding it.
 */
internal const val PDF_GLOBAL_BITMAP_BUDGET_BYTES = 96L * 1024 * 1024

/**
 * vc205: below this many pixels a degraded hi-res render is not
 * worth allocating at all (the base render already shows the page);
 * the settle simply keeps the base bitmap for that page.
 */
internal const val PDF_HIRES_MIN_PIXELS = 1_000_000L

/**
 * The render bucket for a settled [scale], in tenths (10 = 1.0x,
 * 15 = 1.5x, 20 = 2.0x, ...). Buckets step by 0.5 with a -0.05 bias so a
 * settle just under a half-step (2.49x) still lands in the 2.5 bucket
 * instead of thrashing between two renders on consecutive settles.
 * The result is clamped to the viewer's 6x maximum.
 *
 * vc207: bucket 0 ("base render only") is gone from the reachable
 * range. vc206 returned 0 for every scale <= 1.05, so at NORMAL zoom
 * the settled-sharp tile pipeline never ran at all: the screen showed
 * only the base render — a fixed [PDF_BASE_RENDER_WIDTH] px bitmap
 * whose width is chosen by the base budget ladder and can only ever
 * degrade DOWN from 1080 (see [pdfBaseRenderWidthForBudget]) — while
 * the page's displayed size is the viewport's width, whatever that
 * is. Text at 1x was therefore an up/down-scaled fixed bitmap, blurry
 * by construction (his vc206 field verdict). Now a settle at ~1x
 * lands in bucket 10 and the viewport-tile pipeline renders the
 * visible region at exactly the displayed pixels-per-point
 * (pdfViewportTileTargetSizePx at scale 1.0), like every other zoom.
 * Scales below 0.95 keep bucket 0; the viewer clamps scale to >= 1
 * (pdfZoomTarget), so that branch is unreachable in practice and
 * exists only so the pure function stays total.
 */
internal fun pdfZoomBucketTenths(scale: Float): Int {
    if (scale < 0.95f) return 0
    val steps = ceil((scale.toDouble() - 0.05) * 2.0).toInt()
    return (steps * 5).coerceIn(10, 60)
}

/** The pixel width a page is rendered at for [bucketTenths] (bucket 0 = base width). */
internal fun pdfRenderWidthPx(bucketTenths: Int): Int =
    if (bucketTenths <= 0) {
        PDF_BASE_RENDER_WIDTH
    } else {
        (PDF_BASE_RENDER_WIDTH * bucketTenths / 10.0).roundToInt()
    }

/** Whether a render is a whole page or only the visible region of it. */
internal enum class PdfRenderKind { FULL_PAGE, VISIBLE_REGION }

/**
 * The render plan for one page at one bucket: [renderWidth] /
 * [renderHeight] are the FULL-PAGE pixel size at that bucket (for a
 * [PdfRenderKind.VISIBLE_REGION] plan they are the virtual full-page
 * size the region is cut from; the region bitmap itself is sized by
 * [pdfRegionRenderSizePx]).
 */
internal data class PdfRenderPlan(
    val kind: PdfRenderKind,
    val renderWidth: Int,
    val renderHeight: Int
)

/**
 * Full-page plan for a page of [pageWidth] x [pageHeight] points at
 * [bucketTenths], downgraded to a visible-region plan only when the
 * full-page render would exceed the pixel or width cap. A degenerate
 * page size falls back to a square full-page plan (real pages always
 * report positive dimensions; this only guards the math).
 */
internal fun pdfHiResPlan(pageWidth: Int, pageHeight: Int, bucketTenths: Int): PdfRenderPlan {
    val width = pdfRenderWidthPx(bucketTenths)
    if (pageWidth <= 0 || pageHeight <= 0) {
        return PdfRenderPlan(PdfRenderKind.FULL_PAGE, width, width)
    }
    val height = (width.toLong() * pageHeight / pageWidth).toInt().coerceAtLeast(1)
    val pixels = width.toLong() * height
    val kind = if (width <= PDF_HIRES_MAX_WIDTH && pixels <= PDF_HIRES_MAX_PIXELS) {
        PdfRenderKind.FULL_PAGE
    } else {
        PdfRenderKind.VISIBLE_REGION
    }
    return PdfRenderPlan(kind, width, height)
}

/**
 * A visible region of a page, as fractions of the page (0..1 on each
 * axis), quantized to half-page steps so panning a few pixels does not
 * produce a new cache key per position.
 */
internal data class PdfRegionSpec(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
)

/**
 * The region of one page that is actually on screen, given the
 * LazyColumn's layer transform (the whole column is scaled by [scale]
 * about the viewport centre and translated by [offsetX]/[offsetY]) and
 * the page item's untransformed layout rect ([itemLeft], [itemTop],
 * [itemWidth], [itemHeight], all in layout pixels, item offsets as
 * reported by the lazy list — relative to the viewport's start edge).
 *
 * The visible window is mapped back through the inverse layer
 * transform into layout coordinates, intersected with the item rect,
 * expressed as page fractions, then expanded outward to half-page
 * steps. Any degenerate input yields the full page.
 */
internal fun pdfVisibleRegion(
    viewportWidth: Int,
    viewportHeight: Int,
    scale: Float,
    offsetX: Float,
    offsetY: Float,
    itemLeft: Int,
    itemTop: Int,
    itemWidth: Int,
    itemHeight: Int
): PdfRegionSpec {
    val full = PdfRegionSpec(0f, 0f, 1f, 1f)
    if (scale <= 0f || viewportWidth <= 0 || viewportHeight <= 0 ||
        itemWidth <= 0 || itemHeight <= 0
    ) {
        return full
    }
    // Inverse of the graphicsLayer transform (scale about the centre,
    // then translate): layout = centre + (screen - centre - offset) / scale.
    val centreX = viewportWidth / 2f
    val centreY = viewportHeight / 2f
    val visibleLeft = centreX + (0f - centreX - offsetX) / scale
    val visibleRight = centreX + (viewportWidth - centreX - offsetX) / scale
    val visibleTop = centreY + (0f - centreY - offsetY) / scale
    val visibleBottom = centreY + (viewportHeight - centreY - offsetY) / scale

    var left = ((visibleLeft - itemLeft) / itemWidth).coerceIn(0f, 1f)
    var right = ((visibleRight - itemLeft) / itemWidth).coerceIn(0f, 1f)
    var top = ((visibleTop - itemTop) / itemHeight).coerceIn(0f, 1f)
    var bottom = ((visibleBottom - itemTop) / itemHeight).coerceIn(0f, 1f)

    // Expand outward to half-page steps so the region (and its cache
    // key) is stable across small pans.
    left = floor(left * 2f) / 2f
    top = floor(top * 2f) / 2f
    right = ceil(right * 2f) / 2f
    bottom = ceil(bottom * 2f) / 2f
    if (right <= left) {
        if (right < 1f) right += 0.5f else left -= 0.5f
    }
    if (bottom <= top) {
        if (bottom < 1f) bottom += 0.5f else top -= 0.5f
    }
    return PdfRegionSpec(
        left = left.coerceIn(0f, 1f),
        top = top.coerceIn(0f, 1f),
        right = right.coerceIn(0f, 1f),
        bottom = bottom.coerceIn(0f, 1f)
    )
}

/**
 * The cache-key code for a quantized [region]: each edge is a half-page
 * step (left/top in {0, 1}, right/bottom in {1, 2} after *2), packed so
 * distinct regions never share a key.
 */
internal fun pdfRegionKey(region: PdfRegionSpec): Int {
    val l = (region.left * 2f).roundToInt()
    val t = (region.top * 2f).roundToInt()
    val r = (region.right * 2f).roundToInt()
    val b = (region.bottom * 2f).roundToInt()
    return l + t * 4 + r * 16 + b * 64
}

/**
 * The pixel size of a region render: the region's share of the virtual
 * full-page size at [bucketTenths], scaled down proportionally only if
 * it would still exceed the pixel cap (a viewport-sized region at
 * bucket resolution is normally far below it). Always at least 1x1.
 */
internal fun pdfRegionRenderSizePx(
    pageWidth: Int,
    pageHeight: Int,
    bucketTenths: Int,
    region: PdfRegionSpec,
    maxPixels: Long = PDF_HIRES_MAX_PIXELS
): Pair<Int, Int> {
    val plan = pdfHiResPlan(pageWidth, pageHeight, bucketTenths)
    val width = (plan.renderWidth * (region.right - region.left)).roundToInt().coerceAtLeast(1)
    val height = (plan.renderHeight * (region.bottom - region.top)).roundToInt().coerceAtLeast(1)
    return pdfCappedSizePx(width, height, maxPixels)
}

/**
 * vc205: shrink [widthPx] x [heightPx] proportionally so the pixel
 * count is at most [maxPixels] — a HARD bound (integer trimming
 * after the sqrt shrink guarantees width*height <= maxPixels,
 * including the degenerate case of one side alone exceeding the
 * cap). Sizes already under the cap are returned unchanged, so at
 * full budget every render keeps its exact vc189/vc191 size.
 */
internal fun pdfCappedSizePx(widthPx: Int, heightPx: Int, maxPixels: Long): Pair<Int, Int> {
    if (widthPx <= 0 || heightPx <= 0 || maxPixels <= 0L) return 1 to 1
    var width = widthPx
    var height = heightPx
    val pixels = width.toLong() * height
    if (pixels <= maxPixels) return width to height
    val shrink = kotlin.math.sqrt(maxPixels.toDouble() / pixels)
    width = (width * shrink).toInt().coerceAtLeast(1)
    height = (height * shrink).toInt().coerceAtLeast(1)
    if (width.toLong() * height > maxPixels) {
        height = (maxPixels / width).toInt().coerceAtLeast(1)
    }
    if (width.toLong() * height > maxPixels) {
        width = (maxPixels / height).toInt().coerceAtLeast(1)
    }
    return width to height
}

/**
 * vc205: the exact target bitmap size (width, height) of one settled
 * render — the same computation [renderSettledTiles] performs, so
 * the caller can reserve the tile set's exact byte count in the
 * global budget BEFORE any tile is allocated. [maxPixels] is the
 * admission cap for this render: PDF_HIRES_MAX_PIXELS at full
 * budget, lower when the budget degrades the render.
 */
internal fun pdfSettledTargetSizePx(
    pageWidth: Int,
    pageHeight: Int,
    bucketTenths: Int,
    region: PdfRegionSpec?,
    maxPixels: Long = PDF_HIRES_MAX_PIXELS
): Pair<Int, Int> {
    val plan = pdfHiResPlan(pageWidth, pageHeight, bucketTenths)
    return if (region == null && plan.kind == PdfRenderKind.FULL_PAGE) {
        pdfCappedSizePx(plan.renderWidth, plan.renderHeight, maxPixels)
    } else {
        pdfRegionRenderSizePx(
            pageWidth, pageHeight, bucketTenths,
            region ?: PdfRegionSpec(0f, 0f, 1f, 1f),
            maxPixels
        )
    }
}

/**
 * vc205: the widest base render (from the viewer's degradation
 * ladder) whose bitmap fits in [availableBytes], or null if even
 * the narrowest does not. The height uses the base path's exact
 * float-scale formula, so the byte count checked here is the byte
 * count the render will allocate. Full width is returned whenever
 * it fits — degradation is a memory-pressure fallback only, never
 * the steady state.
 */
internal fun pdfBaseRenderWidthForBudget(
    pageWidth: Int,
    pageHeight: Int,
    availableBytes: Long,
    targetWidth: Int = PDF_BASE_RENDER_WIDTH
): Int? {
    if (pageWidth <= 0 || pageHeight <= 0 || targetWidth <= 0) return null
    val ladder = listOf(
        targetWidth,
        targetWidth * 2 / 3,
        targetWidth / 2,
        targetWidth / 3,
        targetWidth / 4
    ).distinct()
    for (width in ladder) {
        val height = (pageHeight * (width.toFloat() / pageWidth)).toInt().coerceAtLeast(1)
        if (width.toLong() * height * 4L <= availableBytes) return width
    }
    return null
}

/**
 * What the settle detector last published: the settled zoom [bucketTenths]
 * and, per visible page index, the visible-region spec for pages whose
 * plan is a region render (null = full-page plan). A page absent from
 * [regions] was not visible at settle time and keeps its base render.
 */
internal data class PdfSettledZoom(
    val bucketTenths: Int,
    val regions: Map<Int, PdfRegionSpec?>
)
