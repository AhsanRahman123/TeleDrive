package com.drdisagree.teledrive.presentation.preview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc213 — the pure half of the PDFium text feed: FPDFText rect ->
 * segment conversion (page space, bottom-left origin, points ->
 * page fractions, top-left origin) and the line grouping the
 * selection overlay consumes. The native extraction itself
 * (PdfPage.openTextPage etc.) is platform code and not host-testable;
 * everything that decides the resulting segments is pinned here.
 */
class PdfEngineTextTest {

    private fun seg(text: String, left: Float, top: Float, right: Float, bottom: Float) =
        PdfTextSegment(text, left, top, right, bottom)

    // A4 page: 595 x 842 points.
    @Test
    fun `fpdf rect converts with the y-flip`() {
        // A line near the TOP of the page in reading terms: in page
        // space (bottom-left origin) it sits HIGH — bottom=800, top=820.
        val segment = pdfiumRectToSegment(
            text = "Hello",
            left = 59.5f, bottom = 800f, right = 297.5f, top = 820f,
            pageWidth = 595f, pageHeight = 842f
        )!!
        assertEquals(0.1f, segment.left, 0.001f)
        assertEquals(0.5f, segment.right, 0.001f)
        // Fraction top = 1 - 820/842 (near 0: top of the page).
        assertEquals(1f - 820f / 842f, segment.top, 0.001f)
        assertEquals(1f - 800f / 842f, segment.bottom, 0.001f)
        assertTrue(segment.top < segment.bottom)
    }

    @Test
    fun `fpdf rect at the page bottom lands at the fraction bottom`() {
        val segment = pdfiumRectToSegment(
            text = "Footer",
            left = 0f, bottom = 0f, right = 595f, top = 42f,
            pageWidth = 595f, pageHeight = 842f
        )!!
        assertEquals(1f, segment.bottom, 0.001f)
        assertEquals(1f - 42f / 842f, segment.top, 0.001f)
        assertEquals(0f, segment.left, 0.001f)
        assertEquals(1f, segment.right, 0.001f)
    }

    @Test
    fun `degenerate rects pages and blank text yield no segment`() {
        assertNull(
            pdfiumRectToSegment("x", 10f, 10f, 10f, 20f, 595f, 842f) // right <= left
        )
        assertNull(
            pdfiumRectToSegment("x", 10f, 20f, 30f, 20f, 595f, 842f) // top <= bottom
        )
        assertNull(
            pdfiumRectToSegment("x", 10f, 10f, 30f, 20f, 0f, 842f) // no page width
        )
        assertNull(
            pdfiumRectToSegment("  ", 10f, 10f, 30f, 20f, 595f, 842f) // blank text
        )
    }

    @Test
    fun `out of page rects clamp into the fraction space`() {
        val segment = pdfiumRectToSegment(
            text = "Wide",
            left = -50f, bottom = -10f, right = 700f, top = 900f,
            pageWidth = 595f, pageHeight = 842f
        )!!
        assertEquals(0f, segment.left, 0.001f)
        assertEquals(1f, segment.right, 0.001f)
        assertEquals(0f, segment.top, 0.001f)
        assertEquals(1f, segment.bottom, 0.001f)
    }

    @Test
    fun `same-line segments group into one line segment`() {
        val grouped = pdfGroupSegmentsIntoLines(
            listOf(
                seg("Hello", 0.10f, 0.10f, 0.30f, 0.13f),
                seg("world", 0.32f, 0.10f, 0.52f, 0.13f),
                seg("Next line", 0.10f, 0.20f, 0.60f, 0.23f)
            )
        )
        assertEquals(2, grouped.size)
        assertEquals("Hello world", grouped[0].text)
        assertEquals(0.10f, grouped[0].left, 0.001f)
        assertEquals(0.52f, grouped[0].right, 0.001f)
        assertEquals("Next line", grouped[1].text)
    }

    @Test
    fun `grouping does not double spaces and skips blanks`() {
        val grouped = pdfGroupSegmentsIntoLines(
            listOf(
                seg("Hello ", 0.10f, 0.10f, 0.30f, 0.13f),
                seg("", 0.31f, 0.10f, 0.32f, 0.13f),
                seg("world", 0.32f, 0.10f, 0.52f, 0.13f)
            )
        )
        assertEquals(1, grouped.size)
        assertEquals("Hello world", grouped[0].text)
    }

    @Test
    fun `grouped lines still join through pdfPageText as separate lines`() {
        val grouped = pdfGroupSegmentsIntoLines(
            listOf(
                seg("Hello", 0.10f, 0.10f, 0.30f, 0.13f),
                seg("world", 0.32f, 0.10f, 0.52f, 0.13f),
                seg("Next line", 0.10f, 0.20f, 0.60f, 0.23f)
            )
        )
        assertEquals("Hello world\nNext line", pdfPageText(grouped))
    }
}
