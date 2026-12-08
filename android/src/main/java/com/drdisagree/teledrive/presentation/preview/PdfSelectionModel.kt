package com.drdisagree.teledrive.presentation.preview

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * vc221 — the per-character text model behind the viewer's selection
 * layer: one [PdfCharCell] per extracted character, carrying the
 * character's OWN page-fraction rect (the printed glyph box, from
 * FPDFText char boxes on the PDFium path; platform chunk bounds
 * subdivided uniformly on the Built-in API-35 path).
 *
 * Why this exists (report 140): the vc212/vc220 overlay re-typeset
 * each line in the app font inside a Compose `SelectionContainer`.
 * Two geometry defects followed by construction: (1) the container
 * ranges over selectables in COMPOSITION order, and FPDFText rects
 * arrive in content-stream order — for producer PDFs whose stream
 * order is not visual reading order, a drag selected a visually
 * disjoint set of lines and the handles anchored to the range's
 * logical ends instead of the highlight's; (2) Compose hit-tests
 * against its own re-typeset layout, whose advance widths drift
 * from the printed glyphs by whole characters across a line (the
 * field frame where pressing "installed" selected "stalled").
 *
 * This model removes both by construction: canonical order is built
 * GEOMETRICALLY (lines grouped by vertical overlap, sorted
 * top-to-bottom; cells sorted left-to-right within a line), hit
 * testing is a point-in-rect lookup over the printed boxes, and the
 * highlight, the handles and the copied text all derive from the
 * same cells — they cannot disagree.
 *
 * Pure Kotlin (no Android/Compose types), host-tested like
 * [PdfPageText].
 */
internal data class PdfCharCell(
    val char: Char,
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    val centerX: Float get() = (left + right) / 2f
    val centerY: Float get() = (top + bottom) / 2f

    fun contains(x: Float, y: Float): Boolean =
        x >= left && x <= right && y >= top && y <= bottom

    /** Distance from a point to this rect (0 when inside). */
    fun distanceTo(x: Float, y: Float): Float {
        val dx = when {
            x < left -> left - x
            x > right -> x - right
            else -> 0f
        }
        val dy = when {
            y < top -> top - y
            y > bottom -> y - bottom
            else -> 0f
        }
        return kotlin.math.sqrt(dx * dx + dy * dy)
    }
}

/**
 * A page's text as canonical cells. Indices into [cells] ARE the
 * selection currency: a selection is an IntRange over canonical
 * indices, and every visual (highlight rects, handle anchors) and
 * textual (copied string) product derives from it.
 */
internal class PdfTextModel internal constructor(
    val cells: List<PdfCharCell>,
    /** Canonical index of the first cell of each line. */
    val lineStarts: List<Int>,
    /** Line index per canonical cell index. */
    private val cellLine: IntArray,
    /** The page's text: lines joined by '\n', cells verbatim. */
    val pageText: String,
    /** Median line height in page fractions (hit-test tolerance). */
    val medianLineHeight: Float
) {
    val isEmpty: Boolean get() = cells.isEmpty()

    fun lineOf(cellIndex: Int): Int = cellLine[cellIndex]

    /** The line's union rect in page fractions. */
    fun lineRect(line: Int): PdfTextRect {
        val start = lineStarts[line]
        val end = if (line + 1 < lineStarts.size) lineStarts[line + 1] else cells.size
        var l = Float.POSITIVE_INFINITY
        var t = Float.POSITIVE_INFINITY
        var r = Float.NEGATIVE_INFINITY
        var b = Float.NEGATIVE_INFINITY
        for (i in start until end) {
            val c = cells[i]
            l = min(l, c.left); t = min(t, c.top)
            r = max(r, c.right); b = max(b, c.bottom)
        }
        return PdfTextRect(l, t, r, b)
    }

    /**
     * The cell a press at page-fraction ([x], [y]) means: the cell
     * whose rect contains the point; otherwise the nearest cell,
     * accepted only within [NEAREST_CELL_MAX_LINE_HEIGHTS] median
     * line heights (a press in open margin selects nothing rather
     * than grabbing a far-away line). Ties break toward the earlier
     * canonical cell, so the result is deterministic.
     */
    fun hitCell(x: Float, y: Float): Int? {
        if (cells.isEmpty()) return null
        var containing = -1
        var containingArea = Float.POSITIVE_INFINITY
        for (i in cells.indices) {
            val c = cells[i]
            if (c.contains(x, y)) {
                val area = max(c.width, 0f) * max(c.height, 0f)
                if (area < containingArea) {
                    containingArea = area
                    containing = i
                }
            }
        }
        if (containing >= 0) return containing
        var nearest = -1
        var nearestDistance = Float.POSITIVE_INFINITY
        for (i in cells.indices) {
            val d = cells[i].distanceTo(x, y)
            if (d < nearestDistance) {
                nearestDistance = d
                nearest = i
            }
        }
        val limit = NEAREST_CELL_MAX_LINE_HEIGHTS * max(medianLineHeight, MIN_LINE_HEIGHT_FRACTION)
        return if (nearest >= 0 && nearestDistance <= limit) nearest else null
    }

    /**
     * The word around [cellIndex]: the maximal run of non-whitespace
     * cells on the same line containing it. Pressing a whitespace
     * cell selects just that cell (there is no word to mean).
     */
    fun wordRange(cellIndex: Int): IntRange {
        val cell = cells[cellIndex]
        if (cell.char.isWhitespace()) return cellIndex..cellIndex
        val line = cellLine[cellIndex]
        var start = cellIndex
        while (start > 0 && cellLine[start - 1] == line &&
            !cells[start - 1].char.isWhitespace()
        ) start--
        var end = cellIndex
        while (end < cells.size - 1 && cellLine[end + 1] == line &&
            !cells[end + 1].char.isWhitespace()
        ) end++
        return start..end
    }

    /** The text a range copies: its cells, '\n' where the line changes. */
    fun textInRange(range: IntRange): String {
        if (cells.isEmpty() || range.first > range.last) return ""
        val sb = StringBuilder()
        var prevLine = -1
        for (i in range) {
            val line = cellLine[i]
            if (prevLine >= 0 && line != prevLine) sb.append('\n')
            sb.append(cells[i].char)
            prevLine = line
        }
        return sb.toString()
    }

    /** One union rect per line the range touches — the highlight. */
    fun highlightRects(range: IntRange): List<PdfTextRect> {
        if (cells.isEmpty() || range.first > range.last) return emptyList()
        val rects = ArrayList<PdfTextRect>()
        var lineStart = range.first
        for (i in range.first..range.last) {
            if (i > range.first && cellLine[i] != cellLine[lineStart]) {
                rects += unionRect(lineStart, i - 1)
                lineStart = i
            }
        }
        rects += unionRect(lineStart, range.last)
        return rects
    }

    private fun unionRect(from: Int, to: Int): PdfTextRect {
        var l = Float.POSITIVE_INFINITY
        var t = Float.POSITIVE_INFINITY
        var r = Float.NEGATIVE_INFINITY
        var b = Float.NEGATIVE_INFINITY
        for (i in from..to) {
            val c = cells[i]
            l = min(l, c.left); t = min(t, c.top)
            r = max(r, c.right); b = max(b, c.bottom)
        }
        return PdfTextRect(l, t, r, b)
    }

    /** Handle anchors in page fractions: start = first cell's
     * bottom-left, end = last cell's bottom-right. */
    fun startHandle(range: IntRange): Pair<Float, Float> =
        cells[range.first].let { it.left to it.bottom }

    fun endHandle(range: IntRange): Pair<Float, Float> =
        cells[range.last].let { it.right to it.bottom }

    /**
     * vc224 — the word segmentation the native selection layer
     * renders: one [PdfWordSegment] per word, in canonical order.
     * Each segment carries its word PLUS the whitespace cells that
     * follow it on the same line (up to the next word, or to the
     * line's end for the line's last word); the LAST segment of
     * each line except the page's last line additionally carries a
     * trailing '\n'. Whitespace before a line's first word is
     * carried as a prefix of that first segment, and a line with no
     * word at all (all whitespace) becomes a single segment holding
     * the whole line — so the segments partition the page's cells
     * exactly, and joining their texts in order reproduces
     * [pageText] character for character. That invariant is what
     * lets the platform SelectionManager's copy (a concatenation of
     * per-segment substrings, with nothing inserted between
     * selectables) return the page's true text, spaces and line
     * joins included.
     *
     * Each segment's rect is the union of ALL its carried cells
     * (word + spaces): the box the segment's transparent Text node
     * is forced onto, so the manager's layout geometry lands on the
     * printed glyphs.
     */
    fun wordSegments(): List<PdfWordSegment> {
        if (cells.isEmpty()) return emptyList()
        val segments = ArrayList<PdfWordSegment>()
        val lineCount = lineStarts.size
        for (line in 0 until lineCount) {
            val lineStart = lineStarts[line]
            val lineEnd =
                if (line + 1 < lineCount) lineStarts[line + 1] else cells.size
            val isLastLine = line == lineCount - 1
            var i = lineStart
            var firstOnLine = true
            while (i < lineEnd) {
                if (cells[i].char.isWhitespace()) {
                    i++
                    continue
                }
                // Word run [i, wordEnd), then its trailing
                // whitespace run [wordEnd, trailEnd).
                var wordEnd = i
                while (wordEnd < lineEnd &&
                    !cells[wordEnd].char.isWhitespace()
                ) wordEnd++
                var trailEnd = wordEnd
                while (trailEnd < lineEnd &&
                    cells[trailEnd].char.isWhitespace()
                ) trailEnd++
                // The line's first segment also carries the
                // whitespace before the word, so no cell is lost.
                val segStart = if (firstOnLine) lineStart else i
                val text = StringBuilder()
                for (k in segStart until trailEnd) text.append(cells[k].char)
                if (!isLastLine && trailEnd == lineEnd) text.append('\n')
                segments += PdfWordSegment(
                    text = text.toString(),
                    rect = unionRect(segStart, trailEnd - 1),
                    startIndex = segStart,
                    endIndex = trailEnd - 1
                )
                firstOnLine = false
                i = trailEnd
            }
            if (firstOnLine && lineEnd > lineStart) {
                // A whitespace-only line: one segment holding the
                // whole line, so its cells (and its line join)
                // survive reconstruction.
                val text = StringBuilder()
                for (k in lineStart until lineEnd) text.append(cells[k].char)
                if (!isLastLine) text.append('\n')
                segments += PdfWordSegment(
                    text = text.toString(),
                    rect = unionRect(lineStart, lineEnd - 1),
                    startIndex = lineStart,
                    endIndex = lineEnd - 1
                )
            }
        }
        return segments
    }

    /**
     * vc224 round 3 — the LINE view of the page: one [PdfLineText]
     * per canonical line, in reading order. [PdfLineText.text] is
     * the line's exact slice of [pageText] (its cells verbatim —
     * single internal spaces as extracted, NO synthetic '\n': the
     * line joins are not part of any line's text), and its rect is
     * the line's union glyph box ([lineRect]).
     *
     * Why the selection layer renders lines, not the word segments
     * above (CI run 48093432579): the platform SelectionManager's
     * copy is NOT a plain concatenation of per-node substrings —
     * `getSelectedText()` appends each selectable's selected range
     * and inserts a '\n' BETWEEN selectables. With one node per
     * word segment, a cross-word copy therefore came back dirty
     * (run evidence: drag 'FIRST  \n\nBRAVO  SECOND ' for the
     * expected 'FIRST LINE\nBRAVO SECOND'; select-all shattered
     * into one chunk per word with doubled line breaks), because
     * every segment boundary injected a newline and each segment's
     * own trailing space / '\n' rode along verbatim. With one node
     * per line, a selection's copy is: the start line's substring,
     * one manager-inserted '\n' per line boundary, the end line's
     * substring — exactly the page text a TXT-viewer copy returns,
     * which is the mechanism the user asked for. Joining these
     * line texts with '\n' reproduces [pageText] exactly (the
     * host tests pin that, mirroring the manager's join rule).
     *
     * [wordSegments] is retained: its host tests stay green and
     * the segmentation remains available, but the layer no longer
     * renders it.
     */
    fun lines(): List<PdfLineText> {
        if (cells.isEmpty()) return emptyList()
        val result = ArrayList<PdfLineText>(lineStarts.size)
        for (line in lineStarts.indices) {
            val start = lineStarts[line]
            val end =
                if (line + 1 < lineStarts.size) lineStarts[line + 1] else cells.size
            val text = StringBuilder()
            for (i in start until end) text.append(cells[i].char)
            result += PdfLineText(
                text = text.toString(),
                rect = lineRect(line),
                startIndex = start,
                endIndex = end - 1
            )
        }
        return result
    }

    companion object {
        /** A press farther than this (in median line heights) from
         * every cell means "no text here", not "nearest text". */
        const val NEAREST_CELL_MAX_LINE_HEIGHTS = 0.75f

        /** Floor for the tolerance when a page's lines are hairline. */
        const val MIN_LINE_HEIGHT_FRACTION = 0.004f
    }
}

/**
 * vc224 — one word of a page, as the native selection layer renders
 * it: the segment's [text] (the word, its trailing whitespace, a
 * leading-whitespace prefix on a line's first segment, and a
 * trailing '\n' on a line's last segment — see
 * [PdfTextModel.wordSegments]), the union [rect] of its cells in
 * page fractions, and the canonical cell range it covers
 * ([startIndex]..[endIndex], the synthetic '\n' excluded).
 */
internal data class PdfWordSegment(
    val text: String,
    val rect: PdfTextRect,
    val startIndex: Int,
    val endIndex: Int
)

/**
 * vc224 round 3 — one canonical line of a page, as the native
 * selection layer renders it: the line's exact [text] (its slice
 * of [PdfTextModel.pageText], no trailing '\n' — see
 * [PdfTextModel.lines]), the line's union glyph [rect] in page
 * fractions, and the canonical cell range it covers
 * ([startIndex]..[endIndex]).
 */
internal data class PdfLineText(
    val text: String,
    val rect: PdfTextRect,
    val startIndex: Int,
    val endIndex: Int
)

/**
 * Build the canonical model from raw extracted cells (any order —
 * the PDFium stream order included). Stream control characters
 * ('\n', '\r', NUL) carry no geometry and are dropped; a cell with a
 * degenerate rect (some space glyphs) inherits a zero-width box at
 * the previous raw cell's right edge on that cell's vertical span,
 * so word text and ordering survive it.
 */
internal fun pdfBuildTextModel(rawCells: List<PdfCharCell>): PdfTextModel {
    // Pass 1: drop control chars, repair degenerate rects in raw
    // (stream-local) order.
    val repaired = ArrayList<PdfCharCell>(rawCells.size)
    var prev: PdfCharCell? = null
    for (cell in rawCells) {
        if (cell.char == '\n' || cell.char == '\r' || cell.char == '\u0000') continue
        val fixed = if (cell.right <= cell.left || cell.bottom <= cell.top) {
            val p = prev
            if (p == null) continue
            PdfCharCell(cell.char, p.right, p.top, p.right, p.bottom)
        } else {
            cell
        }
        repaired += fixed
        prev = fixed
    }
    if (repaired.isEmpty()) {
        return PdfTextModel(emptyList(), emptyList(), IntArray(0), "", 0f)
    }
    // Pass 2: group into lines geometrically. Sort by centre-Y then
    // left; a cell joins the open line when its vertical centre is
    // within half the taller height of the line's running centre
    // (the pdfSegmentsShareLine rule, applied to cells).
    val byY = repaired.sortedWith(compareBy({ it.centerY }, { it.left }))
    val lines = ArrayList<MutableList<PdfCharCell>>()
    var openLine: MutableList<PdfCharCell>? = null
    var openCenterY = 0f
    var openHeight = 0f
    for (cell in byY) {
        val line = openLine
        if (line != null &&
            abs(cell.centerY - openCenterY) < max(openHeight, cell.height) / 2f
        ) {
            line += cell
            openCenterY = line.sumOf { it.centerY.toDouble() }.toFloat() / line.size
            openHeight = max(openHeight, cell.height)
        } else {
            val fresh = mutableListOf(cell)
            lines += fresh
            openLine = fresh
            openCenterY = cell.centerY
            openHeight = cell.height
        }
    }
    // Pass 3: order lines top-to-bottom (by their topmost cell),
    // cells left-to-right; build canonical arrays + page text.
    val orderedLines = lines.sortedBy { line -> line.minOf { it.top } }
    val cells = ArrayList<PdfCharCell>(repaired.size)
    val lineStarts = ArrayList<Int>(orderedLines.size)
    val cellLine = IntArray(repaired.size)
    val text = StringBuilder()
    orderedLines.forEachIndexed { lineIndex, line ->
        lineStarts += cells.size
        if (lineIndex > 0) text.append('\n')
        for (cell in line.sortedBy { it.left }) {
            cellLine[cells.size] = lineIndex
            cells += cell
            text.append(cell.char)
        }
    }
    val heights = cells.map { it.height }.sorted()
    val median = if (heights.isEmpty()) 0f else heights[heights.size / 2]
    return PdfTextModel(cells, lineStarts, cellLine, text.toString(), median)
}

/**
 * Built-in path (API 35+): the platform exposes text in CHUNKS
 * (text + one bounds rect), never per-char boxes. Subdivide each
 * chunk's rect uniformly across its characters: hit-testing, the
 * highlight and the handles all read these same subdivided cells,
 * so the layer stays exactly self-consistent — the pressed cell is
 * the highlighted cell — even though the platform never reveals the
 * true glyph boxes. Chunk bounds arrive in page FRACTIONS already
 * (the same conversion [PdfTextSegment] carries).
 */
internal fun pdfCellsFromChunks(
    chunks: List<PdfTextSegment>
): List<PdfCharCell> {
    val cells = ArrayList<PdfCharCell>()
    for (chunk in chunks) {
        val text = chunk.text
        if (text.isEmpty()) continue
        val step = (chunk.right - chunk.left) / text.length
        text.forEachIndexed { i, ch ->
            cells += PdfCharCell(
                char = ch,
                left = chunk.left + step * i,
                top = chunk.top,
                right = chunk.left + step * (i + 1),
                bottom = chunk.bottom
            )
        }
    }
    return cells
}
