package com.drdisagree.teledrive.presentation.preview

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.unit.IntSize
import com.drdisagree.teledrive.presentation.common.markdownPlainText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc238 item 15 — own TXT/MD selection (PDF vc227 single-owner
 * pattern). PLANTED FAILURES: joining nodes with an injected newline
 * (vc237 MD copy), including the truncated notice, a tap on empty
 * space keeping the selection (vc237 TXT), handles sized by the zoom
 * transform (blobs), a toolbar above the header, and a magnifier
 * centred anywhere but the finger's character.
 */
class DocSelectionTest {

    private fun node(id: Long, text: String, separator: String) =
        SelectableNodeText(id, text, separator)

    @Test
    fun `copy join is exact with no injected newline`() {
        // MD: two paragraph lines and a blank line between blocks.
        val nodes = listOf(
            node(1, "first line", ""),
            node(2, "second line", "\n"),
            node(3, "new paragraph", "\n\n")
        )
        val all = docSelectionCopyText(
            nodes,
            DocNodeOffset(1, 0),
            DocNodeOffset(3, 13)
        )
        assertEquals("first line\nsecond line\n\nnew paragraph", all)
        // Partial: from mid first line to mid second.
        val partial = docSelectionCopyText(
            nodes,
            DocNodeOffset(1, 6),
            DocNodeOffset(2, 6)
        )
        assertEquals("line\nsecond", partial)
        // Reverse drag copies in document order.
        val reversed = docSelectionCopyText(
            nodes,
            DocNodeOffset(2, 6),
            DocNodeOffset(1, 6)
        )
        assertEquals(partial, reversed)
    }

    @Test
    fun `txt single node copy is byte exact`() {
        val text = "a\n\nb  c\n"
        val nodes = listOf(node(1, text, ""))
        assertEquals(
            text,
            docSelectionCopyText(nodes, DocNodeOffset(1, 0), DocNodeOffset(1, text.length))
        )
    }

    @Test
    fun `markdown plain text matches the rendered copy join`() {
        val md = "# Title\n\nHello **bold** and [link](https://x.test)\n- item one\n\n```\ncode\n```"
        assertEquals(
            "Title\n\nHello bold and link\nitem one\n\ncode",
            markdownPlainText(md)
        )
    }

    @Test
    fun `markdown plain text with leading blanks has no leading separator`() {
        assertEquals("Title", markdownPlainText("\n\n# Title"))
        assertEquals(
            "Title\n\nBody",
            markdownPlainText("\n\n# Title\n\nBody")
        )
    }

    @Test
    fun `end handle sits on the last selected character`() {
        // Exclusive end offset 11 in a 17-char node: the tip belongs
        // to character 10, not the first unselected character 11.
        assertEquals(10, docEndCharIndex(11, 17))
        assertEquals(16, docEndCharIndex(17, 17))
        assertEquals(0, docEndCharIndex(0, 17))
        assertEquals(0, docEndCharIndex(1, 1))
    }

    @Test
    fun `tap empty anywhere clears and tap on text keeps`() {
        // Node bounds 0..1000 x 0..100, the line's text ends at x=300
        // (a short line inside a full-width node: the vc237 TXT case).
        val bounds = Rect(0f, 0f, 1000f, 100f)
        assertTrue(docTapOnText(Offset(150f, 50f), bounds, lineRightPx = 300f))
        // Empty space at the short line's end: not text, clears.
        assertFalse(docTapOnText(Offset(600f, 50f), bounds, lineRightPx = 300f))
        // Below the document: not text, clears.
        assertFalse(docTapOnText(Offset(150f, 500f), bounds, lineRightPx = 300f))
        // Between blocks (outside every node): clears.
        assertFalse(docTapOnText(Offset(150f, 150f), bounds, lineRightPx = 300f))
        // Indented line (list item): the indent before the first
        // character is empty space, not text.
        assertFalse(
            docTapOnText(
                Offset(50f, 50f), bounds,
                lineRightPx = 300f, lineLeftPx = 100f
            )
        )
        assertTrue(
            docTapOnText(
                Offset(150f, 50f), bounds,
                lineRightPx = 300f, lineLeftPx = 100f
            )
        )
    }

    @Test
    fun `handles are constant size and tips glued at any zoom`() {
        // The handle is drawn in screen space at a constant dp size;
        // only its tip follows the transform. At 100% and 219% the
        // radius is identical and the tip is exactly the char corner.
        val charBox = Rect(200f, 3400f, 220f, 3430f)
        val density = 2.625f
        val radius = docHandleRadiusPx(density)
        assertEquals(11f * density, radius, 0.01f)
        for ((scale, offset) in listOf(
            1f to Offset(0f, -3000f),
            2.19f to Offset(-400f, -6500f)
        )) {
            val tip = docHandleTip(charBox, startHandle = true, scale, offset)
            assertEquals(charBox.left * scale + offset.x, tip.x, 0.01f)
            assertEquals(charBox.bottom * scale + offset.y, tip.y, 0.01f)
            val endTip = docHandleTip(charBox, startHandle = false, scale, offset)
            assertEquals(charBox.right * scale + offset.x, endTip.x, 0.01f)
        }
    }

    @Test
    fun `toolbar pill is clamped below the header and inside the viewport`() {
        val viewport = IntSize(1000, 2000)
        val pill = IntSize(320, 110)
        // Selection near the top, under a 180px header: pill goes
        // below the selection instead of under the header.
        val nearTop = docToolbarPosition(
            selectionTopLeft = Offset(400f, 200f),
            selectionBottomRight = Offset(600f, 260f),
            pillSize = pill,
            viewportSize = viewport,
            headerInsetPx = 180f,
            marginPx = 12f
        )
        assertTrue(nearTop.y >= 180f)
        assertEquals(260f + 12f, nearTop.y, 0.01f)
        // Selection mid-screen: pill above it, x centred and clamped.
        val mid = docToolbarPosition(
            selectionTopLeft = Offset(900f, 1000f),
            selectionBottomRight = Offset(990f, 1060f),
            pillSize = pill,
            viewportSize = viewport,
            headerInsetPx = 180f,
            marginPx = 12f
        )
        assertEquals(1000f - 110f - 12f, mid.y, 0.01f)
        assertTrue(mid.x + pill.width <= viewport.width)
        assertTrue(mid.x >= 0f)
    }

    @Test
    fun `magnifier is centred on the finger character`() {
        val charCentre = Offset(410f, 900f)
        val centre = docMagnifierCentre(charCentre, radiusPx = 100f, liftPx = 150f)
        // The lens sits above the finger; the character it magnifies
        // is the one under the finger, mapped to the lens centre.
        assertEquals(charCentre.x, centre.x, 0.01f)
        assertEquals(charCentre.y - 150f, centre.y, 0.01f)
        val mapped = docMagnifierMapPoint(
            point = charCentre,
            charCentre = charCentre,
            lensCentre = centre,
            magnification = 1.6f
        )
        assertEquals(centre.x, mapped.x, 0.01f)
        assertEquals(centre.y, mapped.y, 0.01f)
    }

    @Test
    fun `toolbar margin is density scaled and pill stays fully inside`() {
        // vc239 slice B: the margin arrives in px converted from
        // 12dp by the caller (density 2.625 -> 31.5px, not raw
        // 12px), and the pill is coerced fully inside the viewport
        // above the navigation inset on every branch.
        val viewport = IntSize(1000, 2000)
        val pill = IntSize(320, 110)
        val margin = 12f * 2.625f
        val nearBottom = docToolbarPosition(
            selectionTopLeft = Offset(400f, 1950f),
            selectionBottomRight = Offset(600f, 1990f),
            pillSize = pill,
            viewportSize = viewport,
            headerInsetPx = 180f,
            marginPx = margin,
            bottomInsetPx = 100f
        )
        assertTrue("x inside ${nearBottom.x}", nearBottom.x >= 0f &&
            nearBottom.x + pill.width <= viewport.width)
        assertTrue(
            "y inside above nav ${nearBottom.y}",
            nearBottom.y >= 180f &&
                nearBottom.y + pill.height <= viewport.height - 100f
        )
        // Select-all fallback anchor: a point one margin above the
        // nav inset; the pill lands above it, fully inside.
        val anchorY = viewport.height - 100f - margin
        val selectAll = docToolbarPosition(
            selectionTopLeft = Offset(500f, anchorY),
            selectionBottomRight = Offset(500f, anchorY),
            pillSize = pill,
            viewportSize = viewport,
            headerInsetPx = 180f,
            marginPx = margin,
            bottomInsetPx = 100f
        )
        assertTrue(
            "select-all pill inside $selectAll",
            selectAll.x >= 0f && selectAll.x + pill.width <= viewport.width &&
                selectAll.y >= 180f &&
                selectAll.y + pill.height <= viewport.height - 100f
        )
        // Below-selection branch honours the dp margin exactly.
        val below = docToolbarPosition(
            selectionTopLeft = Offset(400f, 200f),
            selectionBottomRight = Offset(600f, 260f),
            pillSize = pill,
            viewportSize = viewport,
            headerInsetPx = 180f,
            marginPx = margin,
            bottomInsetPx = 100f
        )
        assertEquals(260f + margin, below.y, 0.01f)
    }

    @Test
    fun `magnifier is 32dp radius 56dp lift and clears the pill`() {
        // vc239 slice B: smaller lens, and its rect never intersects
        // the Copy pill or leaves the viewport, wherever the finger
        // character and pill sit.
        assertEquals(32f, DOC_MAGNIFIER_RADIUS_DP, 0f)
        assertEquals(56f, DOC_MAGNIFIER_LIFT_DP, 0f)
        val density = 2.625f
        val radius = DOC_MAGNIFIER_RADIUS_DP * density
        val lift = DOC_MAGNIFIER_LIFT_DP * density
        val viewport = IntSize(1000, 2000)
        val pills = listOf(
            Rect(340f, 700f, 660f, 810f),
            Rect(0f, 180f, 320f, 290f),
            Rect(680f, 1790f, 1000f, 1900f),
            Rect(340f, 945f, 660f, 1055f)
        )
        for (pill in pills) {
            for (cx in listOf(0f, 120f, 500f, 880f, 1000f)) {
                for (cy in listOf(200f, 700f, 1000f, 1500f, 1990f)) {
                    val centre = docMagnifierCentre(
                        charCentre = Offset(cx, cy),
                        radiusPx = radius,
                        liftPx = lift,
                        viewportSize = viewport,
                        pillBounds = pill
                    )
                    val lens = Rect(
                        centre.x - radius, centre.y - radius,
                        centre.x + radius, centre.y + radius
                    )
                    assertTrue(
                        "lens $lens inside viewport (char $cx,$cy pill $pill)",
                        lens.left >= 0f && lens.top >= 0f &&
                            lens.right <= viewport.width &&
                            lens.bottom <= viewport.height
                    )
                    assertFalse(
                        "lens $lens must not intersect pill $pill (char $cx,$cy)",
                        lens.overlaps(pill)
                    )
                }
            }
        }
    }

    @Test
    fun `word range expands to the word under the finger`() {
        val text = "hello brave world"
        assertEquals(6..10, docWordRangeAt(text, 8))
        assertEquals(0..4, docWordRangeAt(text, 0))
        assertEquals(12..16, docWordRangeAt(text, 16))
    }
}
