package com.drdisagree.teledrive.presentation.preview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc191 Note 9 (S9) — the tiling + budget + lifecycle-gate math behind
 * the settled PDF render (PdfTiles.kt). The defect (D-pdf.md): vc189's
 * settled renders were single bitmaps up to ~92 MB (24 MP cap), stale
 * renders ran to completion, and eviction recycled displayed bitmaps.
 * These tests pin the invariants the fix rests on:
 *  - tiles partition the vc189 target area exactly, none over the
 *    per-tile dimension cap;
 *  - the worst-case settled entry stays under the pixel-cap budget,
 *    computed in bytes;
 *  - the staleness gate accepts only the currently settled key.
 */
class PdfTilesTest {

    @Test
    fun `tiles partition the target area exactly`() {
        // A4 at vc189's bucket 3.5 full-page size: 3780 x 5348.
        val tiles = pdfTileGrid(3780, 5348)
        assertEquals(3780L * 5348L, tiles.sumOf { it.widthPx.toLong() * it.heightPx })
        tiles.forEach { tile ->
            assertTrue(tile.leftPx >= 0 && tile.topPx >= 0)
            assertTrue(tile.leftPx + tile.widthPx <= 3780)
            assertTrue(tile.topPx + tile.heightPx <= 5348)
            assertTrue(tile.widthPx in 1..PDF_TILE_MAX_DIM_PX)
            assertTrue(tile.heightPx in 1..PDF_TILE_MAX_DIM_PX)
        }
        // Disjoint: no two tiles overlap.
        for (i in tiles.indices) {
            for (j in i + 1 until tiles.size) {
                val a = tiles[i]
                val b = tiles[j]
                val overlap = a.leftPx < b.leftPx + b.widthPx &&
                    b.leftPx < a.leftPx + a.widthPx &&
                    a.topPx < b.topPx + b.heightPx &&
                    b.topPx < a.topPx + a.heightPx
                assertFalse("tiles $i and $j overlap", overlap)
            }
        }
    }

    @Test
    fun `small areas are a single tile and degenerate areas are empty`() {
        assertEquals(
            listOf(PdfTileRect(0, 0, 1080, 1528)),
            pdfTileGrid(1080, 1528)
        )
        assertEquals(
            listOf(PdfTileRect(0, 0, PDF_TILE_MAX_DIM_PX, PDF_TILE_MAX_DIM_PX)),
            pdfTileGrid(PDF_TILE_MAX_DIM_PX, PDF_TILE_MAX_DIM_PX)
        )
        assertTrue(pdfTileGrid(0, 100).isEmpty())
        assertTrue(pdfTileGrid(100, 0).isEmpty())
    }

    @Test
    fun `no single tile bitmap exceeds the per-tile byte cap`() {
        val cap = pdfBitmapBytes(PDF_TILE_MAX_DIM_PX, PDF_TILE_MAX_DIM_PX)
        assertEquals(16L * 1024 * 1024, cap)
        // The largest target the caps allow: a 12 MP region render.
        val (w, h) = pdfRegionRenderSizePx(595, 842, 60, PdfRegionSpec(0f, 0f, 1f, 1f))
        pdfTileGrid(w, h).forEach { tile ->
            assertTrue(pdfBitmapBytes(tile.widthPx, tile.heightPx) <= cap)
        }
    }

    @Test
    fun `worst-case settled entry bytes stay under the pixel-cap budget`() {
        // Worst full-page entry: exactly at the pixel cap.
        val worstFullPage = pdfHiResPlan(1000, 1000, 35) // 3780x3780 = 14.3MP -> region; use A4 2.5
        assertEquals(PdfRenderKind.VISIBLE_REGION, worstFullPage.kind)
        val a4Bucket25 = pdfHiResPlan(595, 842, 25)
        assertEquals(PdfRenderKind.FULL_PAGE, a4Bucket25.kind)
        val fullTiles = pdfTileGrid(a4Bucket25.renderWidth, a4Bucket25.renderHeight)
        assertTrue(pdfTileSetBytes(fullTiles) <= pdfWorstCaseSettledEntryBytes())

        // Worst region entry: pdfRegionRenderSizePx shrinks to the cap,
        // so its tile set can never exceed cap pixels = cap*4 bytes.
        val (w, h) = pdfRegionRenderSizePx(595, 842, 60, PdfRegionSpec(0f, 0f, 1f, 1f))
        assertTrue(w.toLong() * h <= PDF_HIRES_MAX_PIXELS)
        val regionTiles = pdfTileGrid(w, h)
        assertEquals(w.toLong() * h * 4L, pdfTileSetBytes(regionTiles))
        assertTrue(pdfTileSetBytes(regionTiles) <= pdfWorstCaseSettledEntryBytes())
        assertEquals(PDF_HIRES_MAX_PIXELS * 4L, pdfWorstCaseSettledEntryBytes())
        assertEquals(48_000_000L, pdfWorstCaseSettledEntryBytes())
    }

    @Test
    fun `tile bounds are the tile share of the covered area`() {
        val full = PdfRegionSpec(0f, 0f, 1f, 1f)
        val tiles = pdfTileGrid(4096, 2048)
        assertEquals(2, tiles.size)
        assertEquals(
            PdfRegionSpec(0f, 0f, 0.5f, 1f),
            pdfTileBounds(full, 4096, 2048, tiles[0])
        )
        assertEquals(
            PdfRegionSpec(0.5f, 0f, 1f, 1f),
            pdfTileBounds(full, 4096, 2048, tiles[1])
        )
        // Region area: tiles map into the region's fractions, not the page's.
        val region = PdfRegionSpec(0f, 0.5f, 1f, 1f)
        val regionTiles = pdfTileGrid(2048, 2048)
        assertEquals(
            PdfRegionSpec(0f, 0.5f, 1f, 1f),
            pdfTileBounds(region, 2048, 2048, regionTiles.single())
        )
    }

    @Test
    fun `render gate accepts only the currently settled key`() {
        val region = PdfRegionSpec(0f, 0f, 0.5f, 0.5f)
        val fullPageKey = PdfPageKey(pageIndex = 3, bucketTenths = 30, regionKey = -1)
        assertTrue(pdfRenderIsCurrent(fullPageKey, currentBucketTenths = 30, currentRegion = null))
        // A newer settle at another bucket supersedes it.
        assertFalse(pdfRenderIsCurrent(fullPageKey, currentBucketTenths = 35, currentRegion = null))
        // Settled back to base: no hi-res render is current.
        assertFalse(pdfRenderIsCurrent(fullPageKey, currentBucketTenths = 0, currentRegion = null))

        val regionKey = PdfPageKey(
            pageIndex = 3,
            bucketTenths = 30,
            regionKey = pdfRegionKey(region)
        )
        assertTrue(pdfRenderIsCurrent(regionKey, currentBucketTenths = 30, currentRegion = region))
        // Same bucket but the pan moved the region: stale.
        assertFalse(
            pdfRenderIsCurrent(
                regionKey,
                currentBucketTenths = 30,
                currentRegion = PdfRegionSpec(0.5f, 0f, 1f, 0.5f)
            )
        )
        // A full-page key is not current when a region is settled.
        assertFalse(pdfRenderIsCurrent(fullPageKey, currentBucketTenths = 30, currentRegion = region))
    }
}
