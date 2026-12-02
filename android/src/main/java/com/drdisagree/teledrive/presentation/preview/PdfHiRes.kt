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
 * The render bucket for a settled [scale], in tenths (0 = base render,
 * 15 = 1.5x, 20 = 2.0x, ...). Buckets step by 0.5 with a -0.05 bias so a
 * settle just under a half-step (2.49x) still lands in the 2.5 bucket
 * instead of thrashing between two renders on consecutive settles.
 * Scales at or below 1.05 stay on the base render (bucket 0); the
 * result is clamped to the viewer's 6x maximum.
 */
internal fun pdfZoomBucketTenths(scale: Float): Int {
    if (scale <= 1.05f) return 0
    val steps = ceil((scale.toDouble() - 0.05) * 2.0).toInt()
    return (steps * 5).coerceIn(15, 60)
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
    region: PdfRegionSpec
): Pair<Int, Int> {
    val plan = pdfHiResPlan(pageWidth, pageHeight, bucketTenths)
    var width = (plan.renderWidth * (region.right - region.left)).roundToInt().coerceAtLeast(1)
    var height = (plan.renderHeight * (region.bottom - region.top)).roundToInt().coerceAtLeast(1)
    val pixels = width.toLong() * height
    if (pixels > PDF_HIRES_MAX_PIXELS) {
        val shrink = kotlin.math.sqrt(PDF_HIRES_MAX_PIXELS.toDouble() / pixels)
        width = (width * shrink).toInt().coerceAtLeast(1)
        height = (height * shrink).toInt().coerceAtLeast(1)
        // Rounding can leave the product a hair over the cap; trim the
        // height (at most a pixel row) so the cap is a hard bound.
        if (width.toLong() * height > PDF_HIRES_MAX_PIXELS) {
            height = (PDF_HIRES_MAX_PIXELS / width).toInt().coerceAtLeast(1)
        }
    }
    return width to height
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
