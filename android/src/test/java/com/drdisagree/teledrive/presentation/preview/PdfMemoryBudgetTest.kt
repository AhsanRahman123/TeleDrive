package com.drdisagree.teledrive.presentation.preview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc205 (report 84 note 3) — the memory-bound arithmetic behind the
 * global PDF bitmap budget. vc203's PDFs opened but the app
 * force-closed while scrolling / staying in a scanned book. The
 * proven mechanism, in numbers for a scanned A4 page (595x842 pt)
 * on the itel S23:
 *
 *  - base render: 1080 x 1528 px = 6,600,960 bytes; up to 4 pages
 *    composed at scale 1 (visible + overscan 1) = 26.4 MB pinned;
 *  - hi-res at bucket 2.5 (the double-tap mid level): a FULL-PAGE
 *    2700 x 3820 render = 41,256,000 bytes per entry. Two
 *    settle-visible pages are BOTH pinned, so the "64 MB" hi-res
 *    cache holds 82.5 MB and its put loop can evict nothing;
 *  - bucket-6 region entries cap at 12 MP = 48,000,000 bytes each:
 *    three pinned = 144 MB in the same "64 MB" cache;
 *  - the in-flight tile set (up to 48 MB) was in NO budget.
 *  Worst case before vc205: 48 + 144 + 48 = ~240 MB of bitmaps.
 *
 * These tests pin the fix: one PdfBitmapBudget of
 * PDF_GLOBAL_BITMAP_BUDGET_BYTES across base + hi-res + in-flight,
 * reserved before allocation, with renders degrading (never
 * exceeding) when the budget is tight.
 */
class PdfMemoryBudgetTest {

    // A4 in points, the scanned-book page class from the report.
    private val a4Width = 595
    private val a4Height = 842

    private fun baseBytes(): Long {
        val height = (a4Height * (PDF_BASE_RENDER_WIDTH.toFloat() / a4Width))
            .toInt().coerceAtLeast(1)
        return pdfBitmapBytes(PDF_BASE_RENDER_WIDTH, height)
    }

    @Test
    fun `the convicted pre-vc205 arithmetic is real`() {
        // Base A4 page and the bucket-2.5 full-page hi-res entry.
        assertEquals(6_600_960L, baseBytes())
        val bucket25 = pdfHiResPlan(a4Width, a4Height, 25)
        assertEquals(PdfRenderKind.FULL_PAGE, bucket25.kind)
        val entryBytes = pdfBitmapBytes(bucket25.renderWidth, bucket25.renderHeight)
        assertEquals(41_256_000L, entryBytes)
        // Two pinned entries alone exceed the hi-res cache's own
        // 64 MB budget — the put loop's "no legal victim" overflow.
        assertTrue(2 * entryBytes > PDF_HIRES_CACHE_MAX_BYTES)
        // Three worst-case (12 MP) entries: 144 MB in that cache.
        assertEquals(48_000_000L, pdfWorstCaseSettledEntryBytes())
        assertTrue(3 * pdfWorstCaseSettledEntryBytes() > PDF_HIRES_CACHE_MAX_BYTES)
        // And the old claimed ceiling (48 + 64) never counted the
        // in-flight render at all.
        assertTrue(
            PDF_PAGE_CACHE_MAX_BYTES_FOR_TEST + PDF_HIRES_CACHE_MAX_BYTES +
                pdfWorstCaseSettledEntryBytes() > PDF_GLOBAL_BITMAP_BUDGET_BYTES
        )
    }

    @Test
    fun `budget acquire is atomic and never exceeds the ceiling`() {
        val budget = PdfBitmapBudget(maxBytes = 100)
        assertTrue(budget.tryAcquire(60))
        assertFalse(budget.tryAcquire(41))
        assertEquals(60L, budget.reservedBytes)
        assertEquals(40L, budget.availableBytes)
        assertTrue(budget.tryAcquire(40))
        assertEquals(100L, budget.reservedBytes)
        assertFalse(budget.tryAcquire(1))
        assertFalse(budget.tryAcquire(-1))
        budget.release(40)
        assertEquals(60L, budget.reservedBytes)
        assertTrue(budget.tryAcquire(40))
        // Over-release clamps at zero instead of going negative
        // (which would silently raise the ceiling).
        budget.release(10_000)
        assertEquals(0L, budget.reservedBytes)
        assertEquals(100L, budget.availableBytes)
    }

    @Test
    fun `global budget bounds the convicted scroll session`() {
        // Simulate the field session against the production
        // constants: scroll at scale 1 (4 base pages composed), then
        // settle at bucket 2.5 for two visible pages, with one
        // in-flight render — every allocation reserving first.
        val budget = PdfBitmapBudget(PDF_GLOBAL_BITMAP_BUDGET_BYTES)
        val base = baseBytes()
        repeat(4) { assertTrue("base page $it must fit", budget.tryAcquire(base)) }
        val hiResBytes = pdfBitmapBytes(2700, 3820)
        assertTrue(budget.tryAcquire(hiResBytes)) // first settled page, full quality
        // The second settled page does NOT fit at full quality beside
        // the first — this is exactly where vc203 grew past 64 MB in
        // the hi-res cache alone. The budget refuses, and the render
        // degrades to the pixels the budget actually has.
        assertFalse(budget.tryAcquire(hiResBytes))
        val degradedPixels = budget.availableBytes / 4
        assertTrue(degradedPixels >= PDF_HIRES_MIN_PIXELS)
        val degraded = pdfSettledTargetSizePx(a4Width, a4Height, 25, null, degradedPixels)
        val degradedBytes = pdfBitmapBytes(degraded.first, degraded.second)
        assertTrue(degradedBytes <= budget.availableBytes)
        assertTrue(budget.tryAcquire(degradedBytes))
        // The invariant the whole fix rests on:
        assertTrue(budget.reservedBytes <= PDF_GLOBAL_BITMAP_BUDGET_BYTES)
        // And nothing further — not even one more base page — can be
        // allocated until something is released (evicted/recycled).
        assertFalse(budget.tryAcquire(base))
        budget.release(hiResBytes)
        assertTrue(budget.tryAcquire(base))
    }

    @Test
    fun `capped size is a hard bound and a no-op under the cap`() {
        assertEquals(2700 to 3820, pdfCappedSizePx(2700, 3820, PDF_HIRES_MAX_PIXELS))
        for (cap in listOf(10_000_000L, 5_000_000L, 1_000_000L, 100L, 1L)) {
            val (w, h) = pdfCappedSizePx(2700, 3820, cap)
            assertTrue("cap $cap: ${w}x$h", w.toLong() * h <= cap)
            assertTrue(w >= 1 && h >= 1)
        }
        // Degenerate: one side alone over the cap.
        val (w, h) = pdfCappedSizePx(100_000, 10, 1_000L)
        assertTrue(w.toLong() * h <= 1_000L)
        assertEquals(1 to 1, pdfCappedSizePx(0, 100, 1_000L))
    }

    @Test
    fun `settled target size matches the pre-vc205 sizes at full budget`() {
        // Full-page plan: exactly the plan size (no quality change).
        val plan25 = pdfHiResPlan(a4Width, a4Height, 25)
        assertEquals(
            plan25.renderWidth to plan25.renderHeight,
            pdfSettledTargetSizePx(a4Width, a4Height, 25, null)
        )
        // Region path: exactly pdfRegionRenderSizePx at the default cap.
        val region = PdfRegionSpec(0f, 0f, 0.5f, 0.5f)
        assertEquals(
            pdfRegionRenderSizePx(a4Width, a4Height, 40, region),
            pdfSettledTargetSizePx(a4Width, a4Height, 40, region)
        )
        // A degraded cap shrinks the SAME area proportionally.
        val (w, h) = pdfSettledTargetSizePx(a4Width, a4Height, 25, null, 2_500_000L)
        assertTrue(w.toLong() * h <= 2_500_000L)
        assertTrue(w < plan25.renderWidth && h < plan25.renderHeight)
    }

    @Test
    fun `base width ladder degrades only under pressure`() {
        val full = baseBytes()
        // Full width whenever it fits — degradation is never the
        // steady state.
        assertEquals(
            PDF_BASE_RENDER_WIDTH,
            pdfBaseRenderWidthForBudget(a4Width, a4Height, full)
        )
        assertEquals(
            PDF_BASE_RENDER_WIDTH,
            pdfBaseRenderWidthForBudget(a4Width, a4Height, PDF_GLOBAL_BITMAP_BUDGET_BYTES)
        )
        // Tight budgets step down the ladder; every rung's true byte
        // count (the render's own float-scale formula) fits.
        for (available in listOf(3_000_000L, 1_000_000L)) {
            val width = pdfBaseRenderWidthForBudget(a4Width, a4Height, available)
            assertTrue(width != null && width < PDF_BASE_RENDER_WIDTH)
            val height = (a4Height * (width!!.toFloat() / a4Width)).toInt().coerceAtLeast(1)
            assertTrue(pdfBitmapBytes(width, height) <= available)
        }
        // Below the narrowest rung: no render, never an over-budget one.
        assertNull(pdfBaseRenderWidthForBudget(a4Width, a4Height, 100_000L))
        assertNull(pdfBaseRenderWidthForBudget(0, 0, PDF_GLOBAL_BITMAP_BUDGET_BYTES))
    }

    @Test
    fun `worst case under the new ceiling is the ceiling`() {
        // The strongest statement the new design allows: no matter
        // how the caches pin entries, total PDF bitmap memory is
        // bounded by the budget constant, which is itself under the
        // old (fictional) 112 MB claim and far under the convicted
        // ~240 MB worst case.
        assertEquals(96L * 1024 * 1024, PDF_GLOBAL_BITMAP_BUDGET_BYTES)
        assertTrue(
            PDF_GLOBAL_BITMAP_BUDGET_BYTES <
                PDF_PAGE_CACHE_MAX_BYTES_FOR_TEST + PDF_HIRES_CACHE_MAX_BYTES
        )
        // A single worst-case hi-res entry plus the full composed
        // base window still fits, so full quality remains reachable
        // in the common cases (the budget binds only under pressure).
        val budget = PdfBitmapBudget(PDF_GLOBAL_BITMAP_BUDGET_BYTES)
        repeat(4) { assertTrue(budget.tryAcquire(baseBytes())) }
        assertTrue(budget.tryAcquire(pdfWorstCaseSettledEntryBytes()))
        assertTrue(budget.reservedBytes <= PDF_GLOBAL_BITMAP_BUDGET_BYTES)
    }
}

/** The base cache's byte bound (private in PdfPreview.kt) restated
 * for the arithmetic above: 48 MB, as documented in PdfHiRes.kt. */
private const val PDF_PAGE_CACHE_MAX_BYTES_FOR_TEST = 48L * 1024 * 1024
