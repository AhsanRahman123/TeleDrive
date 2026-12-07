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
 * render mutex, at base-render time. On API < 35 the BUILT-IN
 * engine's page honestly has NO segments and the selection overlay
 * never appears for it; no text is faked (no OCR).
 *
 * vc213: the PDFIUM engine (PdfEngine.kt) feeds this same model
 * from FPDFText at every API level — its rects are converted by
 * [pdfiumRectToSegment] and grouped into lines by
 * [pdfGroupSegmentsIntoLines] below. See `PdfTextSelectionPolicy`
 * in the shared module.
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

/**
 * vc213 — convert one FPDFText rect to a [PdfTextSegment]. FPDFText
 * rects live in PAGE space: points, BOTTOM-left origin, so the rect
 * arrives as (left, bottom, right, top) in points with top > bottom.
 * The segment space is page FRACTIONS with a TOP-left origin:
 * left/w, 1 − top/h, right/w, 1 − bottom/h — the y-flip is the whole
 * point of this function. Degenerate pages/rects yield null.
 */
internal fun pdfiumRectToSegment(
    text: String,
    left: Float,
    bottom: Float,
    right: Float,
    top: Float,
    pageWidth: Float,
    pageHeight: Float
): PdfTextSegment? {
    if (pageWidth <= 0f || pageHeight <= 0f) return null
    if (right <= left || top <= bottom) return null
    if (text.isBlank()) return null
    return PdfTextSegment(
        text = text,
        left = (left / pageWidth).coerceIn(0f, 1f),
        top = (1f - top / pageHeight).coerceIn(0f, 1f),
        right = (right / pageWidth).coerceIn(0f, 1f),
        bottom = (1f - bottom / pageHeight).coerceIn(0f, 1f)
    )
}

/**
 * vc221 — convert one FPDFText CHAR BOX to a [PdfCharCell]. Same
 * space contract as [pdfiumRectToSegment] (page points, bottom-left
 * origin, y-flip into top-left fractions) but char-level: blank
 * characters (spaces) are KEPT — they carry word structure — and a
 * degenerate box is passed through for the model builder to repair
 * against its neighbour (see pdfBuildTextModel), because a dropped
 * char would shift every later index in the page's text.
 */
internal fun pdfiumCharBoxToCell(
    char: Char,
    left: Float,
    bottom: Float,
    right: Float,
    top: Float,
    pageWidth: Float,
    pageHeight: Float
): PdfCharCell? {
    if (pageWidth <= 0f || pageHeight <= 0f) return null
    return PdfCharCell(
        char = char,
        left = (left / pageWidth).coerceIn(0f, 1f),
        top = (1f - top / pageHeight).coerceIn(0f, 1f),
        right = (right / pageWidth).coerceIn(0f, 1f),
        bottom = (1f - bottom / pageHeight).coerceIn(0f, 1f)
    )
}

/**
 * vc213 — group raw FPDFText rect segments (reading order) into
 * LINE segments for the selection overlay: consecutive segments that
 * share a visual line ([pdfSegmentsShareLine]) merge into one
 * segment whose bounds are the union and whose text is the parts
 * joined exactly as [pdfPageText] joins same-line segments (a single
 * space unless either side already carries whitespace). FPDFText
 * rect granularity varies by producer (word-ish, run-ish, sometimes
 * char-ish); the overlay draws one selectable Text per segment, so
 * ungrouped char rects would make selection unusable, while a
 * page-level rect would select whole pages at a touch. Line
 * segments mirror what the built-in API-35 path produces.
 */
internal fun pdfGroupSegmentsIntoLines(
    segments: List<PdfTextSegment>
): List<PdfTextSegment> {
    val lines = mutableListOf<PdfTextSegment>()
    for (segment in segments) {
        if (segment.text.isBlank()) continue
        val last = lines.lastOrNull()
        if (last != null && pdfSegmentsShareLine(last, segment)) {
            // Separator by horizontal gap: fine-grained (char-level)
            // rects of one word sit almost touching, so a small gap
            // relative to the line height joins with NO separator —
            // an unconditional space would copy out as
            // "T h e q u i c k ..." (vc213 CI evidence). A real word
            // gap is wide relative to the glyph height and still
            // earns its single space.
            val gap = segment.left - last.right
            val height = maxOf(last.height, segment.height)
            val joined = when {
                last.text.endsWith(' ') || segment.text.startsWith(' ') ->
                    last.text + segment.text
                gap < 0.18f * height -> last.text + segment.text
                else -> last.text + " " + segment.text
            }
            lines[lines.lastIndex] = PdfTextSegment(
                text = joined,
                left = minOf(last.left, segment.left),
                top = minOf(last.top, segment.top),
                right = maxOf(last.right, segment.right),
                bottom = maxOf(last.bottom, segment.bottom)
            )
        } else {
            lines += segment
        }
    }
    return lines
}
