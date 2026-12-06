package com.drdisagree.teledrive.presentation.preview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc212 — the pure PDF page-text model behind the selection overlay:
 * what Copy would put on the clipboard for a whole page
 * ([pdfPageText]) and for a drag rect ([pdfSelectedText]). The
 * extraction itself (PdfRenderer.Page.getTextContents, API 35+) is
 * platform code and not host-testable; everything that decides the
 * resulting TEXT is pinned here.
 */
class PdfPageTextTest {

    private fun seg(text: String, left: Float, top: Float, right: Float, bottom: Float) =
        PdfTextSegment(text, left, top, right, bottom)

    @Test
    fun `segments on one line join with a space`() {
        val segments = listOf(
            seg("Hello", 0.10f, 0.10f, 0.30f, 0.13f),
            seg("world", 0.32f, 0.10f, 0.52f, 0.13f)
        )
        assertEquals("Hello world", pdfPageText(segments))
    }

    @Test
    fun `a new line starts a new output line`() {
        val segments = listOf(
            seg("First line", 0.10f, 0.10f, 0.60f, 0.13f),
            seg("Second line", 0.10f, 0.20f, 0.65f, 0.23f)
        )
        assertEquals("First line\nSecond line", pdfPageText(segments))
    }

    @Test
    fun `blank segments contribute nothing and no text means empty`() {
        assertEquals("", pdfPageText(emptyList()))
        assertEquals(
            "Only",
            pdfPageText(
                listOf(
                    seg("  ", 0.10f, 0.10f, 0.20f, 0.13f),
                    seg("Only", 0.10f, 0.20f, 0.30f, 0.23f)
                )
            )
        )
        assertFalse(pdfPageHasText(emptyList()))
        assertFalse(pdfPageHasText(listOf(seg(" ", 0f, 0f, 1f, 1f))))
        assertTrue(pdfPageHasText(listOf(seg("x", 0f, 0f, 1f, 1f))))
    }

    @Test
    fun `existing whitespace at a join is not doubled`() {
        val segments = listOf(
            seg("Hello ", 0.10f, 0.10f, 0.30f, 0.13f),
            seg("world", 0.32f, 0.10f, 0.52f, 0.13f)
        )
        assertEquals("Hello world", pdfPageText(segments))
    }

    @Test
    fun `rect selection keeps only segments whose centre is inside`() {
        val segments = listOf(
            seg("keep", 0.10f, 0.10f, 0.30f, 0.13f),
            seg("drop", 0.60f, 0.10f, 0.80f, 0.13f),
            seg("also keep", 0.10f, 0.20f, 0.40f, 0.23f)
        )
        // Rect covers the left column only (either corner order).
        val rect = PdfTextRect(0.45f, 0.30f, 0.05f, 0.05f)
        assertEquals("keep\nalso keep", pdfSelectedText(segments, rect))
    }

    @Test
    fun `rect selection over everything equals the whole page text`() {
        val segments = listOf(
            seg("One", 0.10f, 0.10f, 0.30f, 0.13f),
            seg("Two", 0.10f, 0.20f, 0.30f, 0.23f)
        )
        val all = PdfTextRect(0f, 0f, 1f, 1f)
        assertEquals(pdfPageText(segments), pdfSelectedText(segments, all))
        assertEquals("", pdfSelectedText(segments, PdfTextRect(0.9f, 0.9f, 1f, 1f)))
    }

    @Test
    fun `line sharing uses centre distance under half the taller height`() {
        val a = seg("a", 0f, 0.10f, 0.2f, 0.14f) // centre .12, height .04
        val b = seg("b", 0f, 0.11f, 0.2f, 0.15f) // centre .13 — same line
        val c = seg("c", 0f, 0.30f, 0.2f, 0.34f) // centre .32 — other line
        assertTrue(pdfSegmentsShareLine(a, b))
        assertFalse(pdfSegmentsShareLine(a, c))
    }
}
