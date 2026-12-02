package com.drdisagree.teledrive.presentation.preview

/**
 * vc191 Note 9 (S9) — tiling + render-lifecycle gates for the settled
 * PDF re-render. Diagnosis: D-pdf.md in the vc191 round record.
 *
 * vc189 rendered each settled page as ONE bitmap: up to ~92 MB at the
 * 24 MP cap (3780×5348 ≈ 77 MB for A4 at bucket 3.5), with stale
 * renders running to completion behind the render mutex and cache
 * eviction recycling bitmaps still on screen — OOM crash, ghost
 * layers, lag on the itel S23.
 *
 * The fix keeps the settled render's pixels-per-point EXACTLY the
 * vc189 value (the tile matrices in PdfPreview use the same scale the
 * single-bitmap render used; tiles only partition the same target
 * area), and changes only granularity and lifecycle:
 *  - every settled render is a grid of tiles, each at most
 *    [PDF_TILE_MAX_DIM_PX] per side (≤ 4 MP / 16 MB per bitmap);
 *  - a render whose bucket/region is no longer the settled one is
 *    skipped BEFORE allocating ([pdfRenderIsCurrent], checked again
 *    inside the render mutex);
 *  - cache eviction never recycles a displayed entry (pinning, in
 *    PdfPageCache.kt).
 *
 * Everything here is platform-free so the grid / budget / gate logic
 * is host-testable (PdfTilesTest).
 */

/** Max side of one settled-render tile, in pixels. 2048 is within the
 * texture limits of every GPU this app targets, including the itel
 * S23's Mali, and bounds one tile bitmap to 2048×2048×4 = 16 MB. */
internal const val PDF_TILE_MAX_DIM_PX = 2048

/** Bytes of one ARGB_8888 bitmap of [widthPx] × [heightPx]. */
internal fun pdfBitmapBytes(widthPx: Int, heightPx: Int): Long =
    widthPx.toLong() * heightPx.toLong() * 4L

/**
 * Worst-case bytes of ONE settled entry under the current caps: the
 * full-page and region paths both stop at [PDF_HIRES_MAX_PIXELS]
 * pixels, so no settled entry — tiled or not — can exceed this.
 */
internal fun pdfWorstCaseSettledEntryBytes(): Long =
    PDF_HIRES_MAX_PIXELS * 4L

/** One tile of a settled render: a pixel rect inside the render's
 * target bitmap space (the vc189 single-bitmap size for the same
 * page/bucket/region). Tiles partition that space exactly. */
internal data class PdfTileRect(
    val leftPx: Int,
    val topPx: Int,
    val widthPx: Int,
    val heightPx: Int
)

/**
 * The tile grid over a [widthPx] × [heightPx] target area: row-major,
 * every tile at most [maxDimPx] per side, edge tiles clipped to the
 * area, tiles disjoint and covering the area exactly. A degenerate
 * area yields no tiles.
 */
internal fun pdfTileGrid(
    widthPx: Int,
    heightPx: Int,
    maxDimPx: Int = PDF_TILE_MAX_DIM_PX
): List<PdfTileRect> {
    if (widthPx <= 0 || heightPx <= 0 || maxDimPx <= 0) return emptyList()
    val tiles = mutableListOf<PdfTileRect>()
    var top = 0
    while (top < heightPx) {
        val h = minOf(maxDimPx, heightPx - top)
        var left = 0
        while (left < widthPx) {
            val w = minOf(maxDimPx, widthPx - left)
            tiles += PdfTileRect(leftPx = left, topPx = top, widthPx = w, heightPx = h)
            left += w
        }
        top += h
    }
    return tiles
}

/** Total bitmap bytes of a tile grid. */
internal fun pdfTileSetBytes(tiles: List<PdfTileRect>): Long =
    tiles.sumOf { pdfBitmapBytes(it.widthPx, it.heightPx) }

/**
 * Where one [tile] of a render lands on the page, as page fractions:
 * [area] is the page-fraction rect the whole render covers (the full
 * page for a full-page render, the visible region for a region
 * render) and [areaWidthPx]/[areaHeightPx] are that render's target
 * bitmap size. The result is the tile's share of [area].
 */
internal fun pdfTileBounds(
    area: PdfRegionSpec,
    areaWidthPx: Int,
    areaHeightPx: Int,
    tile: PdfTileRect
): PdfRegionSpec {
    if (areaWidthPx <= 0 || areaHeightPx <= 0) return area
    val areaW = area.right - area.left
    val areaH = area.bottom - area.top
    return PdfRegionSpec(
        left = area.left + tile.leftPx.toFloat() / areaWidthPx * areaW,
        top = area.top + tile.topPx.toFloat() / areaHeightPx * areaH,
        right = area.left + (tile.leftPx + tile.widthPx).toFloat() / areaWidthPx * areaW,
        bottom = area.top + (tile.topPx + tile.heightPx).toFloat() / areaHeightPx * areaH
    )
}

/**
 * The render-lifecycle gate: is [requested] still the settled render
 * the viewer wants? Checked before a render starts AND inside the
 * render mutex before allocating (vc191: a queued render that a
 * newer settle superseded returns without rendering — in vc189 it
 * ran to completion, allocating up to ~92 MB, and was discarded
 * only afterwards). Also used as the publish gate after rendering.
 */
internal fun pdfRenderIsCurrent(
    requested: PdfPageKey,
    currentBucketTenths: Int,
    currentRegion: PdfRegionSpec?
): Boolean =
    requested.bucketTenths == currentBucketTenths &&
        requested.regionKey == (currentRegion?.let(::pdfRegionKey) ?: -1)
