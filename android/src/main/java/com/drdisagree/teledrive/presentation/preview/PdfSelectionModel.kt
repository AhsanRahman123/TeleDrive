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

    companion object {
        /** A press farther than this (in median line heights) from
         * every cell means "no text here", not "nearest text". */
        const val NEAREST_CELL_MAX_LINE_HEIGHTS = 0.75f

        /** Floor for the tolerance when a page's lines are hairline. */
        const val MIN_LINE_HEIGHT_FRACTION = 0.004f
    }
}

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
