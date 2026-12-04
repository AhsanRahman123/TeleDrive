package com.drdisagree.teledrive.presentation.preview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc189 Note 11 — the pure settle-sharp math (PdfHiRes.kt): zoom
 * buckets, render widths, the full-page pixel cap with the
 * visible-region fallback, region quantization and region cache keys.
 * The binding rule is full quality: the cap never lowers the quality
 * of what is on screen, it only switches the render from full-page to
 * visible-region at native resolution.
 */
class PdfHiResTest {

    @Test
    fun `normal zoom settles into the 1x bucket, never base-only`() {
        // vc207: vc206 returned bucket 0 for every scale <= 1.05, so
        // the settled tile pipeline never ran at normal zoom and the
        // screen kept only the fixed-width base render — blurry text
        // at 1x by construction. Bucket 10 (1.0x) is now the floor
        // for every reachable scale (the viewer clamps scale >= 1).
        assertEquals(10, pdfZoomBucketTenths(1f))
        assertEquals(10, pdfZoomBucketTenths(1.05f))
        assertEquals(10, pdfZoomBucketTenths(0.95f))
        // Below the viewer's minimum scale the pure function stays
        // total: bucket 0 exists only for unreachable scales.
        assertEquals(0, pdfZoomBucketTenths(0.5f))
    }

    @Test
    fun `buckets step by half steps with the bias`() {
        assertEquals(15, pdfZoomBucketTenths(1.06f))
        assertEquals(15, pdfZoomBucketTenths(1.5f))
        assertEquals(20, pdfZoomBucketTenths(2f))
        // The -0.05 bias: both sides of the 2.5 boundary land in 2.5,
        // so consecutive settles near the boundary cannot thrash.
        assertEquals(25, pdfZoomBucketTenths(2.49f))
        assertEquals(25, pdfZoomBucketTenths(2.51f))
        assertEquals(30, pdfZoomBucketTenths(2.99f))
        assertEquals(30, pdfZoomBucketTenths(3f))
    }

    @Test
    fun `buckets clamp at the viewer maximum`() {
        assertEquals(60, pdfZoomBucketTenths(6f))
        assertEquals(60, pdfZoomBucketTenths(10f))
    }

    @Test
    fun `render width scales with the bucket`() {
        assertEquals(1080, pdfRenderWidthPx(0))
        assertEquals(1620, pdfRenderWidthPx(15))
        assertEquals(2160, pdfRenderWidthPx(20))
        assertEquals(6480, pdfRenderWidthPx(60))
    }

    @Test
    fun `A4 plans stay full-page until the cap`() {
        // A4 at 72 dpi points: 595 x 842.
        val bucket20 = pdfHiResPlan(595, 842, 20)
        assertEquals(PdfRenderKind.FULL_PAGE, bucket20.kind)
        assertEquals(2160, bucket20.renderWidth)
        assertEquals(3056, bucket20.renderHeight)

        // vc191 Note 9: the full-page threshold is 12 MP (was 24 MP in
        // vc189 — a 24 MP cap permits a ~92 MB single bitmap, a root
        // cause of the deep-zoom crash). Bucket 2.5 (2700 x 3820 =
        // 10.3 MP) is the last full-page plan for A4; bucket 3.0
        // (3240 x 4585 = 14.9 MP) goes to a visible-region render at
        // the same pixels-per-point, so on-screen quality is unchanged.
        val bucket25 = pdfHiResPlan(595, 842, 25)
        assertEquals(PdfRenderKind.FULL_PAGE, bucket25.kind)
        assertEquals(2700, bucket25.renderWidth)

        val bucket30 = pdfHiResPlan(595, 842, 30)
        assertEquals(PdfRenderKind.VISIBLE_REGION, bucket30.kind)
        assertEquals(3240, bucket30.renderWidth)

        // Bucket 4.0: width hits the 4320 cap exactly, and the pixel
        // count (4320 x 6113 = 26.4 MP) exceeds 12 MP -> region plan.
        val bucket40 = pdfHiResPlan(595, 842, 40)
        assertEquals(PdfRenderKind.VISIBLE_REGION, bucket40.kind)
        assertEquals(4320, bucket40.renderWidth)
    }

    @Test
    fun `oversize pages go to region renders`() {
        // A very tall page: even bucket 2.0 blows the pixel cap
        // (2160 x 12960 = 28 MP > 24 MP).
        val plan = pdfHiResPlan(1000, 6000, 20)
        assertEquals(PdfRenderKind.VISIBLE_REGION, plan.kind)
    }

    @Test
    fun `degenerate page sizes fall back to a full-page plan`() {
        val plan = pdfHiResPlan(0, 0, 20)
        assertEquals(PdfRenderKind.FULL_PAGE, plan.kind)
        assertEquals(2160, plan.renderWidth)
        assertEquals(2160, plan.renderHeight)
    }

    @Test
    fun `region render size is the region share of the full-page size`() {
        val region = PdfRegionSpec(0f, 0f, 0.5f, 0.5f)
        val (width, height) = pdfRegionRenderSizePx(595, 842, 40, region)
        assertEquals(2160, width)
        assertEquals(3057, height)
    }

    @Test
    fun `region render size respects the pixel cap`() {
        val region = PdfRegionSpec(0f, 0f, 1f, 1f)
        val (width, height) = pdfRegionRenderSizePx(595, 842, 60, region)
        assertTrue(width.toLong() * height <= PDF_HIRES_MAX_PIXELS)
        assertTrue(width >= 1 && height >= 1)
    }

    @Test
    fun `visible region at scale 1 is the whole page`() {
        val region = pdfVisibleRegion(
            viewportWidth = 1080, viewportHeight = 2400,
            scale = 1f, offsetX = 0f, offsetY = 0f,
            itemLeft = 0, itemTop = 200, itemWidth = 1080, itemHeight = 1528
        )
        assertEquals(PdfRegionSpec(0f, 0f, 1f, 1f), region)
    }

    @Test
    fun `visible region is quantized to half-page steps`() {
        // At 2x with no pan, the visible window is the centre quarter
        // of the layout; mapped onto a page that fills the viewport
        // width and is 2000 px tall starting at y=200, then expanded
        // outward to half steps.
        val region = pdfVisibleRegion(
            viewportWidth = 1000, viewportHeight = 1000,
            scale = 2f, offsetX = 0f, offsetY = 0f,
            itemLeft = 0, itemTop = 0, itemWidth = 1000, itemHeight = 1000
        )
        // Exact visible fractions are 0.25..0.75 on both axes; the
        // quantization expands them to 0..1.
        assertEquals(PdfRegionSpec(0f, 0f, 1f, 1f), region)

        val panned = pdfVisibleRegion(
            viewportWidth = 1000, viewportHeight = 1000,
            scale = 2f, offsetX = -500f, offsetY = 0f,
            itemLeft = 0, itemTop = 0, itemWidth = 1000, itemHeight = 1000
        )
        // Panning left by half the viewport moves the window to the
        // page's right portion: fractions 0.5..1.0 before quantization.
        assertEquals(0.5f, panned.left)
        assertEquals(1f, panned.right)
    }

    @Test
    fun `visible region never comes back empty`() {
        val region = pdfVisibleRegion(
            viewportWidth = 1000, viewportHeight = 1000,
            scale = 6f, offsetX = 2400f, offsetY = 2400f,
            itemLeft = 0, itemTop = 0, itemWidth = 1000, itemHeight = 1000
        )
        assertTrue(region.right > region.left)
        assertTrue(region.bottom > region.top)
        assertTrue(region.left >= 0f && region.right <= 1f)
        assertTrue(region.top >= 0f && region.bottom <= 1f)
    }

    @Test
    fun `region keys are stable and distinct`() {
        val top = PdfRegionSpec(0f, 0f, 1f, 0.5f)
        val bottom = PdfRegionSpec(0f, 0.5f, 1f, 1f)
        val left = PdfRegionSpec(0f, 0f, 0.5f, 1f)
        assertEquals(pdfRegionKey(top), pdfRegionKey(top.copy()))
        assertNotEquals(pdfRegionKey(top), pdfRegionKey(bottom))
        assertNotEquals(pdfRegionKey(top), pdfRegionKey(left))
        assertNotEquals(pdfRegionKey(bottom), pdfRegionKey(left))
    }
}
