package com.drdisagree.teledrive.presentation.preview

/**
 * vc212 (vc211 Note 3) — the PDF page text model behind the viewer's
 * selection overlay: the document's OWN text for one page, as segments
 * with page-fraction bounds (the same fraction space [PdfLink] uses),
 * in reading order (the platform returns text contents ordered left to
 * right, top to bottom).
 *
 * Where the segments come from — and where they cannot: the viewer
 * renders with the framework `PdfRenderer`, which before Android 15
 * (API 35) exposes only bitmap rendering and link rectangles. API 35
 * added `PdfRenderer.Page.getTextContents()` returning
 * `PdfPageTextContent` (text + bounds) — the same Android V feature set
 * the viewer's link support (`linksOf` in PdfPreview.kt) already gates
 * on. `PdfPreview` extracts segments through that API, inside the
 * render mutex, at base-render time. On API < 35 a page honestly has
 * NO segments and the selection overlay never appears: the build
 * carries no text-extraction library (no PDFBox/iText/MuPDF in
 * gradle/libs.versions.toml), and no text is faked (no OCR). See
 * `PdfTextSelectionPolicy` in the shared module.
 *
 * This file is pure (no Android types) so host tests pin the joining
 * and the rect-selection logic — the parts that decide what Copy
 * actually puts on the clipboard.
 */
internal data class PdfTextSegment(
    val text: String,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f
    val height: Float get() = bottom - top
}

/** A drag rectangle in page-fraction coordinates (any corner order). */
internal data class PdfTextRect(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    fun normalized(): PdfTextRect = PdfTextRect(
        left = minOf(left, right), top = minOf(top, bottom),
        right = maxOf(left, right), bottom = maxOf(top, bottom)
    )

    fun contains(x: Float, y: Float): Boolean {
        val n = normalized()
        return x >= n.left && x <= n.right && y >= n.top && y <= n.bottom
    }
}

/**
 * Two segments are on the same visual line when their vertical centres
 * differ by less than half the taller segment's height.
 */
internal fun pdfSegmentsShareLine(a: PdfTextSegment, b: PdfTextSegment): Boolean {
    val tolerance = maxOf(a.height, b.height) / 2f
    return kotlin.math.abs(a.centerY - b.centerY) < tolerance
}

/**
 * Join [segments] (already in reading order) into page text: segments
 * sharing a line join with a single space (unless either side already
 * carries whitespace at the join), a new line starts a new output line.
 * Empty/blank segments contribute nothing.
 */
internal fun pdfPageText(segments: List<PdfTextSegment>): String {
    val lines = mutableListOf<String>()
    var current = StringBuilder()
    var previous: PdfTextSegment? = null
    for (segment in segments) {
        val text = segment.text
        if (text.isBlank()) continue
        val prev = previous
        if (prev == null) {
            current.append(text)
        } else if (pdfSegmentsShareLine(prev, segment)) {
            if (!current.endsWith(' ') && !text.startsWith(' ')) current.append(' ')
            current.append(text)
        } else {
            lines += current.toString()
            current = StringBuilder(text)
        }
        previous = segment
    }
    if (current.isNotEmpty()) lines += current.toString()
    return lines.joinToString("\n")
}

/**
 * The text a drag over [rect] selects: every segment whose CENTRE lies
 * inside the (normalized) rect, kept in reading order and joined by
 * [pdfPageText]. Centre-based inclusion is deliberate — a segment is
 * either clearly grabbed or not, so a drag edge never slices a word
 * box in half and produces a half-included line.
 */
internal fun pdfSelectedText(segments: List<PdfTextSegment>, rect: PdfTextRect): String =
    pdfPageText(segments.filter { rect.contains(it.centerX, it.centerY) })

/** True when the page carries any selectable text at all. */
internal fun pdfPageHasText(segments: List<PdfTextSegment>): Boolean =
    segments.any { it.text.isNotBlank() }
