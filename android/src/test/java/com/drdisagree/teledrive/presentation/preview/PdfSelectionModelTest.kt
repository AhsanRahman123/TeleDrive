package com.drdisagree.teledrive.presentation.preview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc221 — host pins for the per-char selection model (report 140):
 * canonical order is geometric (stream order cannot corrupt a
 * range), hit-testing reads the printed boxes, and the highlight /
 * handles / copied text all derive from the same cells.
 *
 * Fixture geometry: a synthetic page in fractions. Line height
 * 0.02, char width 0.01, lines at tops 0.10 / 0.20 / 0.30.
 */
class PdfSelectionModelTest {

    private fun lineCells(
        text: String,
        top: Float,
        leftStart: Float = 0.10f,
        charWidth: Float = 0.01f,
        lineHeight: Float = 0.02f
    ): List<PdfCharCell> = text.mapIndexed { i, ch ->
        PdfCharCell(
            char = ch,
            left = leftStart + charWidth * i,
            top = top,
            right = leftStart + charWidth * (i + 1),
            bottom = top + lineHeight
        )
    }

    private fun modelOf(vararg lines: List<PdfCharCell>): PdfTextModel =
        pdfBuildTextModel(lines.flatMap { it })

    // ---------------------------------------------------------------
    // Canonical order: stream order must not matter
    // ---------------------------------------------------------------

    @Test
    fun streamOrderDoesNotCorruptReadingOrder() {
        val line1 = lineCells("alpha one", top = 0.10f)
        val line2 = lineCells("bravo two", top = 0.20f)
        val line3 = lineCells("charlie three", top = 0.30f)
        // Feed the lines in the scrambled order a content stream can
        // produce (the vc220 field defect).
        val model = modelOf(line3, line1, line2)
        assertEquals("alpha one\nbravo two\ncharlie three", model.pageText)
        assertEquals(listOf(0, 9, 18), model.lineStarts)
    }

    @Test
    fun charsWithinALineSortLeftToRight() {
        val line = lineCells("abc", top = 0.10f)
        val model = modelOf(listOf(line[2], line[0], line[1]))
        assertEquals("abc", model.pageText)
    }

    // ---------------------------------------------------------------
    // Hit testing: the pressed cell is the selected cell
    // ---------------------------------------------------------------

    @Test
    fun hitCellFindsThePressedCharacter() {
        val model = modelOf(lineCells("hello world", top = 0.10f))
        // 'w' is index 6, box x in [0.16, 0.17], y in [0.10, 0.12].
        assertEquals(6, model.hitCell(0.165f, 0.11f))
        // First and last chars.
        assertEquals(0, model.hitCell(0.105f, 0.11f))
        assertEquals(10, model.hitCell(0.205f, 0.11f))
    }

    @Test
    fun hitCellInTheGapBetweenLinesPicksTheNearestLine() {
        val model = modelOf(
            lineCells("upper", top = 0.10f),
            lineCells("lower", top = 0.20f)
        )
        // Just below the upper line (gap) — nearer to 'upper'.
        val hit = model.hitCell(0.12f, 0.132f)
        assertTrue(hit != null && model.lineOf(hit) == 0)
        // Just above the lower line — nearer to 'lower'.
        val hit2 = model.hitCell(0.12f, 0.188f)
        assertTrue(hit2 != null && model.lineOf(hit2) == 1)
    }

    @Test
    fun hitCellInOpenMarginSelectsNothing() {
        val model = modelOf(lineCells("hello", top = 0.10f))
        assertNull(model.hitCell(0.90f, 0.90f))
        assertNull(model.hitCell(0.50f, 0.11f))
    }

    @Test
    fun duplicateWordInstancesAreDistinctCells() {
        // The same word three times on one page (the geometry
        // suite's duplicate fixture, at model level).
        val model = modelOf(
            lineCells("ECHO here", top = 0.10f),
            lineCells("and ECHO there", top = 0.20f),
            lineCells("finally ECHO", top = 0.30f)
        )
        val first = model.wordRange(model.hitCell(0.115f, 0.11f)!!)
        val second = model.wordRange(model.hitCell(0.145f, 0.21f)!!)
        val third = model.wordRange(model.hitCell(0.185f, 0.31f)!!)
        assertEquals("ECHO", model.textInRange(first))
        assertEquals("ECHO", model.textInRange(second))
        assertEquals("ECHO", model.textInRange(third))
        // Same text, three DIFFERENT ranges — the pressed instance
        // is the selected instance.
        assertTrue(first.first < second.first && second.first < third.first)
        assertEquals(model.cells[first.first].top, 0.10f, 1e-6f)
        assertEquals(model.cells[second.first].top, 0.20f, 1e-6f)
        assertEquals(model.cells[third.first].top, 0.30f, 1e-6f)
    }

    // ---------------------------------------------------------------
    // Word expansion, range text, highlight, handles
    // ---------------------------------------------------------------

    @Test
    fun wordRangeExpandsToWhitespaceAndLineEdges() {
        val model = modelOf(lineCells("the quick brown", top = 0.10f))
        // 'u' in "quick" (index 5).
        assertEquals(4..8, model.wordRange(5))
        // The space itself selects just itself.
        assertEquals(3..3, model.wordRange(3))
        // Line-edge words stop at the line's ends.
        assertEquals(0..2, model.wordRange(0))
        assertEquals(10..14, model.wordRange(14))
    }

    @Test
    fun textInRangeJoinsLinesWithNewline() {
        val model = modelOf(
            lineCells("first line", top = 0.10f),
            lineCells("second one", top = 0.20f)
        )
        val all = 0 until model.cells.size
        assertEquals("first line\nsecond one", model.textInRange(all.first..all.last))
        // A partial range crossing the boundary.
        val cross = model.wordRange(8).first..model.wordRange(12).last
        assertEquals("line\nsecond", model.textInRange(cross))
    }

    @Test
    fun highlightRectsArePerLineUnionsOfTheRange() {
        val model = modelOf(
            lineCells("aaaa bbbb", top = 0.10f),
            lineCells("cccc dddd", top = 0.20f)
        )
        val rects = model.highlightRects(2..12)
        assertEquals(2, rects.size)
        // Line 1 part: chars 2..8 -> x [0.12, 0.19], y [0.10, 0.12].
        assertEquals(0.12f, rects[0].left, 1e-6f)
        assertEquals(0.19f, rects[0].right, 1e-6f)
        assertEquals(0.10f, rects[0].top, 1e-6f)
        // Line 2 part: chars 9..12 -> x [0.10, 0.14], y [0.20, 0.22].
        assertEquals(0.10f, rects[1].left, 1e-6f)
        assertEquals(0.14f, rects[1].right, 1e-6f)
        assertEquals(0.20f, rects[1].top, 1e-6f)
    }

    @Test
    fun handlesAnchorToTheTrueRangeEnds() {
        val model = modelOf(lineCells("hello world", top = 0.10f))
        val range = model.wordRange(6)
        val (sx, sy) = model.startHandle(range)
        val (ex, ey) = model.endHandle(range)
        // "world" spans x [0.16, 0.21] on the line y [0.10, 0.12].
        assertEquals(0.16f, sx, 1e-6f)
        assertEquals(0.12f, sy, 1e-6f)
        assertEquals(0.21f, ex, 1e-6f)
        assertEquals(0.12f, ey, 1e-6f)
    }

    // ---------------------------------------------------------------
    // Robustness of the builder
    // ---------------------------------------------------------------

    @Test
    fun degenerateSpaceRectIsRepairedNotDropped() {
        val cells = lineCells("a b", top = 0.10f).toMutableList()
        cells[1] = PdfCharCell(' ', 0f, 0f, 0f, 0f)
        val model = pdfBuildTextModel(cells)
        assertEquals("a b", model.pageText)
        assertEquals(1..1, model.wordRange(1))
    }

    @Test
    fun streamControlCharactersAreDropped() {
        val cells = lineCells("ab", top = 0.10f) +
            PdfCharCell('\r', 0.12f, 0.10f, 0.13f, 0.12f) +
            PdfCharCell('\n', 0.13f, 0.10f, 0.14f, 0.12f) +
            lineCells("cd", top = 0.20f)
        val model = pdfBuildTextModel(cells)
        assertEquals("ab\ncd", model.pageText)
    }

    @Test
    fun cellsFromChunksSubdivideUniformly() {
        val chunk = PdfTextSegment(
            text = "abcd", left = 0.10f, top = 0.10f, right = 0.18f, bottom = 0.12f
        )
        val cells = pdfCellsFromChunks(listOf(chunk))
        assertEquals(4, cells.size)
        assertEquals(0.12f, cells[1].left, 1e-6f)
        assertEquals(0.14f, cells[1].right, 1e-6f)
        val model = pdfBuildTextModel(cells)
        // The middle of the chunk's printed span hits 'c'.
        assertEquals(2, model.hitCell(0.15f, 0.11f))
        assertEquals("abcd", model.textInRange(model.wordRange(2)))
    }

    // ---------------------------------------------------------------
    // vc224: word segmentation for the native selection layer.
    // Segments joined in order must reproduce pageText EXACTLY, and
    // each segment's rect must be the union of its own cells.
    // ---------------------------------------------------------------

    @Test
    fun wordSegmentsReconstructPageTextExactly() {
        val model = modelOf(
            lineCells("the quick brown", top = 0.10f),
            lineCells("jumps over", top = 0.20f),
            lineCells("lazy", top = 0.30f)
        )
        val segments = model.wordSegments()
        assertEquals(model.pageText, segments.joinToString("") { it.text })
        // "the " / "quick " / "brown\n" / "jumps " / "over\n" / "lazy"
        assertEquals(
            listOf("the ", "quick ", "brown\n", "jumps ", "over\n", "lazy"),
            segments.map { it.text }
        )
    }

    @Test
    fun wordSegmentRectsAreTheUnionOfTheirCells() {
        val model = modelOf(lineCells("the quick", top = 0.10f))
        val segments = model.wordSegments()
        assertEquals(2, segments.size)
        // "the " covers cells 0..3 -> x [0.10, 0.14], y [0.10, 0.12].
        assertEquals(0.10f, segments[0].rect.left, 1e-6f)
        assertEquals(0.14f, segments[0].rect.right, 1e-6f)
        assertEquals(0.10f, segments[0].rect.top, 1e-6f)
        assertEquals(0.12f, segments[0].rect.bottom, 1e-6f)
        assertEquals(0, segments[0].startIndex)
        assertEquals(3, segments[0].endIndex)
        // "quick" covers cells 4..8 -> x [0.14, 0.19].
        assertEquals(0.14f, segments[1].rect.left, 1e-6f)
        assertEquals(0.19f, segments[1].rect.right, 1e-6f)
        assertEquals(4, segments[1].startIndex)
        assertEquals(8, segments[1].endIndex)
    }

    @Test
    fun wordSegmentsKeepLeadingAndTrailingWhitespace() {
        val model = modelOf(
            lineCells("  indented line  ", top = 0.10f),
            lineCells("next", top = 0.20f)
        )
        val segments = model.wordSegments()
        assertEquals(model.pageText, segments.joinToString("") { it.text })
        // The leading spaces ride as a prefix of the first segment;
        // the trailing spaces + line join ride on the last one.
        assertEquals("  indented ", segments.first().text)
        assertEquals("line  \n", segments[1].text)
        assertEquals("next", segments.last().text)
        // Segments partition the cells: contiguous, gapless.
        var expect = 0
        for (segment in segments) {
            assertEquals(expect, segment.startIndex)
            expect = segment.endIndex + 1
        }
        assertEquals(model.cells.size, expect)
    }

    @Test
    fun wordSegmentsSurviveAWhitespaceOnlyLine() {
        val model = modelOf(
            lineCells("above", top = 0.10f),
            lineCells("   ", top = 0.20f),
            lineCells("below", top = 0.30f)
        )
        val segments = model.wordSegments()
        assertEquals(model.pageText, segments.joinToString("") { it.text })
        assertEquals(listOf("above\n", "   \n", "below"), segments.map { it.text })
    }

    @Test
    fun wordSegmentsOfEmptyModelAreEmpty() {
        assertTrue(pdfBuildTextModel(emptyList()).wordSegments().isEmpty())
    }

    // ---------------------------------------------------------------
    // vc224 round 3: line view for the native selection layer. One
    // node per line is what makes the platform SelectionManager's
    // copy clean: it inserts '\n' BETWEEN selectables, so the
    // line texts must carry NO '\n' of their own, and joining them
    // with '\n' (the manager's rule) must reproduce pageText.
    // ---------------------------------------------------------------

    @Test
    fun linesReconstructPageTextWithTheManagerJoin() {
        val model = modelOf(
            lineCells("the quick brown", top = 0.10f),
            lineCells("jumps over", top = 0.20f),
            lineCells("lazy", top = 0.30f)
        )
        val lines = model.lines()
        assertEquals(
            listOf("the quick brown", "jumps over", "lazy"),
            lines.map { it.text }
        )
        // The manager's copy rule applied to full-line ranges.
        assertEquals(model.pageText, lines.joinToString("\n") { it.text })
        // No line text carries a join of its own.
        assertTrue(lines.none { it.text.contains('\n') })
    }

    @Test
    fun lineRectsAreTheUnionOfTheLineCells() {
        val model = modelOf(
            lineCells("the quick", top = 0.10f),
            lineCells("next", top = 0.20f)
        )
        val lines = model.lines()
        assertEquals(2, lines.size)
        // Line 1: cells 0..8 -> x [0.10, 0.19], y [0.10, 0.12].
        assertEquals(0.10f, lines[0].rect.left, 1e-6f)
        assertEquals(0.19f, lines[0].rect.right, 1e-6f)
        assertEquals(0.10f, lines[0].rect.top, 1e-6f)
        assertEquals(0.12f, lines[0].rect.bottom, 1e-6f)
        assertEquals(0, lines[0].startIndex)
        assertEquals(8, lines[0].endIndex)
        // Line 2: cells 9..12 -> x [0.10, 0.14], y [0.20, 0.22].
        assertEquals(0.10f, lines[1].rect.left, 1e-6f)
        assertEquals(0.14f, lines[1].rect.right, 1e-6f)
        assertEquals(9, lines[1].startIndex)
        assertEquals(12, lines[1].endIndex)
        // Lines partition the cells: contiguous, gapless.
        var expect = 0
        for (line in lines) {
            assertEquals(expect, line.startIndex)
            expect = line.endIndex + 1
        }
        assertEquals(model.cells.size, expect)
    }

    @Test
    fun linesKeepWhitespaceVerbatim() {
        val model = modelOf(
            lineCells("  indented  ", top = 0.10f),
            lineCells("   ", top = 0.20f),
            lineCells("below", top = 0.30f)
        )
        val lines = model.lines()
        // Leading/trailing spaces and a whitespace-only line are
        // exact slices of the page text — nothing trimmed, nothing
        // added — so a copy spanning them stays faithful.
        assertEquals(
            listOf("  indented  ", "   ", "below"),
            lines.map { it.text }
        )
        assertEquals(model.pageText, lines.joinToString("\n") { it.text })
    }

    @Test
    fun linesOfEmptyModelAreEmpty() {
        assertTrue(pdfBuildTextModel(emptyList()).lines().isEmpty())
    }

    @Test
    fun emptyModelIsInert() {
        val model = pdfBuildTextModel(emptyList())
        assertTrue(model.isEmpty)
        assertNull(model.hitCell(0.5f, 0.5f))
        assertEquals("", model.pageText)
        assertTrue(model.highlightRects(0..0).isEmpty())
    }
}
