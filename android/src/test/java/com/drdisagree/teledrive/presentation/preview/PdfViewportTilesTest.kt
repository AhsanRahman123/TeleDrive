package com.drdisagree.teledrive.presentation.preview

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc206 (report 87 note 5) — the memory accounting behind the
 * image-viewer rebuild of the PDF surface. vc205's 96 MB ledger did
 * not hold on the itel S23: it fed FULL-PAGE settled renders whose
 * size grows with page area x zoom^2, re-rendered on every reading
 * pause, double-residing beside the pinned set they replaced, while
 * PdfRenderer's native scratch and the GPU texture copies sat in no
 * ledger at all.
 *
 * These tests pin the replacement invariants:
 *  1. one page's tile set is hard-capped at PDF_TILE_PIXELS_PER_PAGE
 *     for EVERY page size and EVERY zoom (the subsampling invariant:
 *     rendered pixels are bounded by the viewport, not the source);
 *  2. at ordinary zooms the set renders the visible region at FULL
 *     native pixels-per-point — the cap binds only when the region
 *     x zoom product would exceed it, never as a steady-state
 *     downscale (no quality loss when zoomed);
 *  3. the tile region always CONTAINS the visible region (plus the
 *     pan margin), quantized outward to sixteenth-page steps;
 *  4. the tile ledger is absolute — admission is binary, there is
 *     no pin exception, and a whole reading session's sets (two
 *     full-viewport pages + partials, replaced repeatedly) never
 *     push it past PDF_TILE_SET_BUDGET_BYTES;
 *  5. PLANTED FAILURE (the vc205 path): the old full-page target
 *     for the same book page at the same zoom EXCEEDS the new
 *     per-page cap by an order of magnitude — if the viewer ever
 *     returns to full-page settled renders, test 1's production
 *     path produces the vc205 numbers and this suite goes red.
 */
class PdfViewportTilesTest {

    // The field book's page class: scanned A4, 595x842 pt, laid out
    // at a 1080 px-wide viewport (content height 1528 px).
    private val a4ContentWidth = 1080
    private val a4ContentHeight = 1528
    private val viewport = IntSize(1080, 2400)

    private fun regionAt(scale: Float, offset: Offset, pageTop: Int = 0): PdfRegionSpec =
        pdfViewportTileRegion(
            viewport = viewport,
            scale = scale,
            offset = offset,
            pageLeft = 0,
            pageTop = pageTop,
            pageWidth = a4ContentWidth,
            pageHeight = a4ContentHeight
        )

    @Test
    fun `tile set pixels are capped for every page size and zoom`() {
        // Page sizes from a paperback to a scanned atlas page, zooms
        // across the viewer's whole 1..6 range, regions from a
        // corner to the full page: the cap never yields.
        val pageSizes = listOf(595 to 842, 612 to 792, 1240 to 1754, 2480 to 3508, 4000 to 4000)
        val regions = listOf(
            PdfRegionSpec(0f, 0f, 1f, 1f),
            PdfRegionSpec(0f, 0f, 0.5f, 0.5f),
            PdfRegionSpec(0.25f, 0.25f, 0.75f, 0.9f),
            PdfRegionSpec(0.9f, 0.9f, 1f, 1f)
        )
        for ((pw, ph) in pageSizes) {
            // Content size at a 1080-wide layout for this aspect.
            val contentH = a4ContentWidth * ph / pw
            for (scale in listOf(1.5f, 2.5f, 4f, 6f)) {
                for (region in regions) {
                    val (w, h) = pdfViewportTileTargetSizePx(
                        a4ContentWidth, contentH, scale, region
                    )
                    assertTrue(
                        "page ${pw}x$ph scale $scale region $region -> ${w}x$h",
                        w.toLong() * h <= PDF_TILE_PIXELS_PER_PAGE
                    )
                    assertTrue(w >= 1 && h >= 1)
                }
            }
        }
    }

    @Test
    fun `visible region renders at full native resolution at reading zooms`() {
        // Zoom 2.5 on page 1 at the top: the visible fraction is
        // 1/2.5 wide and 2400/(1528*2.5) tall; with the margin the
        // region is bigger, but its native size (region x content x
        // zoom) still fits under the cap, so the target must be
        // EXACTLY that native size — no downscale, no quality loss.
        val region = regionAt(scale = 2.5f, offset = Offset.Zero)
        val (w, h) = pdfViewportTileTargetSizePx(
            a4ContentWidth, a4ContentHeight, 2.5f, region
        )
        val nativeW = (a4ContentWidth * (region.right - region.left) * 2.5f).toInt()
        val nativeH = (a4ContentHeight * (region.bottom - region.top) * 2.5f).toInt()
        assertEquals(nativeW, w)
        assertEquals(nativeH, h)
        assertTrue(w.toLong() * h <= PDF_TILE_PIXELS_PER_PAGE)
    }

    @Test
    fun `tile region contains the visible region plus margin, quantized outward`() {
        // Page 2 (top at 1536 content px), zoomed 3x, panned so the
        // viewport shows content y in [2000, 2800].
        val scale = 3f
        // Offset y -6000 at scale 3 puts content y=2000 at the top.
        val region = regionAt(scale = scale, offset = Offset(-200f, -6000f), pageTop = 1536)
        // Visible fraction of page 2: top = (2000-1536)/1528 = 0.303,
        // bottom = (2800-1536)/1528 = 0.827 (viewport height 2400/3 =
        // 800 content px). The region must cover it, with margin.
        assertTrue(region.top <= 0.303f)
        assertTrue(region.bottom >= 0.827f)
        assertTrue(region.left <= 200f / 3f / a4ContentWidth + 0.001f)
        // Quantized to eighth steps.
        for (edge in listOf(region.left, region.top, region.right, region.bottom)) {
            val steps = (edge * PDF_TILE_REGION_STEPS).toDouble()
            assertEquals(steps, kotlin.math.round(steps), 0.001)
        }
        // And the key packs the quantized region losslessly.
        assertEquals(
            pdfViewportTileRegionKey(region),
            pdfViewportTileRegionKey(region.copy())
        )
    }

    @Test
    fun `region keys are distinct for distinct sixteenth-step regions`() {
        val a = PdfRegionSpec(0f, 0f, 0.5f, 0.5f)
        val b = PdfRegionSpec(0.0625f, 0f, 0.5f, 0.5f)
        val c = PdfRegionSpec(0f, 0f, 0.5f, 0.5625f)
        val keys = setOf(
            pdfViewportTileRegionKey(a),
            pdfViewportTileRegionKey(b),
            pdfViewportTileRegionKey(c)
        )
        assertEquals(3, keys.size)
    }

    @Test
    fun `ledger admission is binary and absolute`() {
        val ledger = PdfTileSetLedger(maxBytes = 100)
        assertTrue(ledger.tryAcquire(60))
        assertFalse(ledger.tryAcquire(41))
        assertEquals(60L, ledger.reservedBytes)
        assertTrue(ledger.tryAcquire(40))
        assertFalse(ledger.tryAcquire(1))
        assertFalse(ledger.tryAcquire(-1))
        ledger.release(40)
        assertTrue(ledger.tryAcquire(40))
        ledger.release(10_000)
        assertEquals(0L, ledger.reservedBytes)
    }

    @Test
    fun `a long zoomed reading session never exceeds the tile budget`() {
        // Simulate the field session against the production
        // constants: settle at 2.5x on two visible pages, then keep
        // reading — pan (new regions), settle again, page turn —
        // each new set admitted only after the replaced/stale sets
        // are released, exactly as the orchestrator does.
        val ledger = PdfTileSetLedger()
        fun setBytes(scale: Float, offset: Offset, pageTop: Int): Long {
            val region = regionAt(scale, offset, pageTop)
            val (w, h) = pdfViewportTileTargetSizePx(
                a4ContentWidth, a4ContentHeight, scale, region
            )
            return pdfViewportTileSetBytes(w, h)
        }
        val held = mutableMapOf<Int, Long>()
        fun settle(scale: Float, offsetY: Float) {
            val visible = listOf(0, 1)
            // Drop stale sets first (the orchestrator's first
            // admission step for pages no longer settled-visible).
            val stale = held.keys.filter { it !in visible }
            stale.forEach { ledger.release(held.remove(it)!!) }
            for (page in visible) {
                val bytes = setBytes(scale, Offset(0f, offsetY), pageTop = page * 1536)
                val old = held.remove(page)
                if (!ledger.tryAcquire(bytes)) {
                    // The orchestrator's second step: drop the page's
                    // own previous set and retry. With nothing held
                    // for the page there is nothing to drop, and the
                    // set MUST fit a budget that holds at most the
                    // on-screen pages — fail loudly if it cannot.
                    if (old == null) {
                        throw AssertionError(
                            "tile set of $bytes bytes for page $page fits nowhere"
                        )
                    }
                    ledger.release(old)
                    assertTrue(ledger.tryAcquire(bytes))
                } else if (old != null) {
                    ledger.release(old)
                }
                held[page] = bytes
            }
            assertTrue(ledger.reservedBytes <= PDF_TILE_SET_BUDGET_BYTES)
        }
        settle(2.5f, 0f)
        settle(2.5f, -1200f)
        settle(4f, -2400f)
        settle(6f, -3600f)
        settle(6f, -4800f)
        settle(2.5f, -6000f)
        // Two pages' sets are all that is ever held.
        assertEquals(2, held.size)
        assertTrue(ledger.reservedBytes <= 2 * PDF_TILE_PIXELS_PER_PAGE * 4)
    }

    @Test
    fun `at 1x the tile target is exactly the displayed size`() {
        // vc207 outcome pin: at normal zoom the settled render's
        // pixel size equals the page's on-screen pixel size — the
        // region's fraction of the content size at scale 1.0, NOT
        // the fixed PDF_BASE_RENDER_WIDTH the base path uses. On a
        // 720 px-wide phone viewport the base render is 1080 px
        // (downscaled by the Image) or a degraded ladder width
        // (540/360, upscaled); the tile target is 720 either way.
        val full = PdfRegionSpec(0f, 0f, 1f, 1f)
        assertEquals(
            1080 to 1528,
            pdfViewportTileTargetSizePx(a4ContentWidth, a4ContentHeight, 1f, full)
        )
        assertEquals(
            720 to 1018,
            pdfViewportTileTargetSizePx(720, 1018, 1f, full)
        )
        // A half-page visible region at 1x renders at half the
        // displayed height — viewport-bounded, still native scale.
        val half = PdfRegionSpec(0f, 0f, 1f, 0.5f)
        assertEquals(
            1080 to 764,
            pdfViewportTileTargetSizePx(a4ContentWidth, a4ContentHeight, 1f, half)
        )
        // And the bucket the settle detector publishes at 1x feeds
        // exactly this scale into the target computation.
        assertEquals(10, pdfZoomBucketTenths(1f))
    }

    @Test
    fun `admission never drops a settled or displayed tile set`() {
        // vc207: vc206's admission, when the ledger was full, dropped
        // the requesting page's own DISPLAYED set to make room — a
        // sharp page fell back to the blurry base render, then
        // re-sharpened later (the field flicker). The droppable set
        // may only ever contain pages that are neither settled nor
        // composed/displayed.
        val held = setOf(1, 2, 3, 4, 5)
        val settled = setOf(1, 2)
        val displayed = setOf(2, 3)
        assertEquals(
            setOf(4, 5),
            pdfTileKeysDroppableForAdmission(held, settled, displayed)
        )
        // A displayed-but-not-settled page (overscan composition)
        // keeps its set; a settled-but-not-composed page keeps its
        // set; when everything held is protected, nothing drops and
        // the new set simply waits for a later settle.
        assertEquals(
            emptySet<Int>(),
            pdfTileKeysDroppableForAdmission(setOf(3), settled, displayed)
        )
        assertEquals(
            emptySet<Int>(),
            pdfTileKeysDroppableForAdmission(setOf(1), settled, displayed)
        )
    }

    @Test
    fun `planted failure - the vc205 full-page path violates the per-page cap`() {
        // vc205's settled target for the same A4 page at bucket 2.5
        // (its double-tap mid level): a FULL-PAGE 2700x3820 render.
        val vc205Target = pdfSettledTargetSizePx(595, 842, 25, null)
        val vc205Pixels = vc205Target.first.toLong() * vc205Target.second
        assertEquals(2700L * 3820L, vc205Pixels)
        // That single entry is 2.6x the new per-page cap — the gate
        // above (production pdfViewportTileTargetSizePx) can never
        // produce it. Two such entries (the field session's two
        // visible pages) plus one in-flight set also exceeded what
        // the tile budget admits in total.
        assertTrue(vc205Pixels > PDF_TILE_PIXELS_PER_PAGE)
        assertTrue(2 * vc205Pixels * 4 > PDF_TILE_SET_BUDGET_BYTES)
        // And at bucket 6 the vc205 region path hit its 12 MP cap:
        val vc205Deep = pdfSettledTargetSizePx(
            595, 842, 60, PdfRegionSpec(0f, 0f, 0.5f, 0.5f)
        )
        assertTrue(
            vc205Deep.first.toLong() * vc205Deep.second > PDF_TILE_PIXELS_PER_PAGE
        )
    }

    @Test
    fun `total viewer bitmap ceiling is under the vc205 claim`() {
        // Base cache bound (40 MB, PdfPreview) + tile ledger
        // (52 MB), with in-flight renders inside those same
        // reservations: the
        // combined ceiling is a real one this time, because the
        // displayed tile sets are inside the tile ledger by
        // construction (per-page cap x pages-that-fit-on-screen).
        val baseCacheBytes = 40L * 1024 * 1024
        assertTrue(
            baseCacheBytes + PDF_TILE_SET_BUDGET_BYTES <
                PDF_GLOBAL_BITMAP_BUDGET_BYTES
        )
        // Two full-viewport tile sets (the most that can be on
        // screen at once, each at the per-page cap) fit the ledger.
        val ledger = PdfTileSetLedger()
        assertTrue(ledger.tryAcquire(PDF_TILE_PIXELS_PER_PAGE * 4))
        assertTrue(ledger.tryAcquire(PDF_TILE_PIXELS_PER_PAGE * 4))
        assertTrue(ledger.reservedBytes <= PDF_TILE_SET_BUDGET_BYTES)
    }

    // vc209 (G1): the STRICTLY visible fraction — no pan margin,
    // no outward quantization — is what the visible-set batching
    // holds for; it must sit strictly inside the render region
    // computed for the same transform.

    private fun strictAt(scale: Float, offset: Offset, pageTop: Int = 0): PdfRegionSpec =
        pdfStrictVisibleRegion(
            viewport = viewport,
            scale = scale,
            offset = offset,
            pageLeft = 0,
            pageTop = pageTop,
            pageWidth = a4ContentWidth,
            pageHeight = a4ContentHeight
        )

    @Test
    fun `strict visible region has no margin and no quantization`() {
        // Scale 3, content y in [2000, 2800] over page 2 (top
        // 1536, height 1528): the strict fraction is exactly
        // (2000-1536)/1528 .. (2800-1536)/1528 vertically.
        val strict = strictAt(scale = 3f, offset = Offset(-200f, -6000f), pageTop = 1536)
        assertEquals((2000f - 1536f) / 1528f, strict.top, 0.001f)
        assertEquals((2800f - 1536f) / 1528f, strict.bottom, 0.001f)
        assertEquals(200f / 3f / a4ContentWidth, strict.left, 0.001f)
        // NOT on a sixteenth step (the render region's edges are):
        val topSteps = strict.top * PDF_TILE_REGION_STEPS
        assertTrue(kotlin.math.abs(topSteps - kotlin.math.round(topSteps)) > 0.01f)
        // And it is contained in the margined, quantized region.
        val region = regionAt(scale = 3f, offset = Offset(-200f, -6000f), pageTop = 1536)
        assertTrue(region.left <= strict.left && region.top <= strict.top)
        assertTrue(region.right >= strict.right && region.bottom >= strict.bottom)
    }

    @Test
    fun `strict visible region of an off-screen page is degenerate`() {
        // Page 2 far below the viewport at scale 1 (content window
        // [0, 2400], page top 10000): both vertical edges clamp to
        // the same side, so the rect has no area — the batching
        // rule reads that as "no visible set".
        val strict = pdfStrictVisibleRegion(
            viewport = viewport, scale = 1f, offset = Offset.Zero,
            pageLeft = 0, pageTop = 10000,
            pageWidth = a4ContentWidth, pageHeight = a4ContentHeight
        )
        assertTrue(strict.bottom <= strict.top || strict.right <= strict.left)
        // Degenerate inputs still yield the full page, like the
        // region function.
        assertEquals(
            PdfRegionSpec(0f, 0f, 1f, 1f),
            pdfStrictVisibleRegion(
                viewport = IntSize.Zero, scale = 1f, offset = Offset.Zero,
                pageLeft = 0, pageTop = 0,
                pageWidth = a4ContentWidth, pageHeight = a4ContentHeight
            )
        )
    }
}
