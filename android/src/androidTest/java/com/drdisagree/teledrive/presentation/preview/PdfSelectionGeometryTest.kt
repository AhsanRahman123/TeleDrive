package com.drdisagree.teledrive.presentation.preview

import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.drdisagree.teledrive.domain.model.PdfEngine
import com.drdisagree.teledrive.domain.repository.SettingsRepository
import java.io.File
import kotlin.math.abs
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext

/**
 * vc221 — selection GEOMETRY through the real viewer (report 140).
 * The vc220 suites proved a selection SURFACES; this suite proves
 * it is the RIGHT selection: generated Courier fixtures put words
 * at EXACT nominal positions (Courier advances every glyph by
 * exactly 0.6 em, so a word's nominal span is arithmetic, not
 * estimation), and each leg asserts, through the viewer's own
 * semantics seams:
 *
 *  - the selected string EQUALS the pressed word (the layer's
 *    "pdf-selection" node carries it);
 *  - the highlight's on-screen bounds match the word's nominal
 *    char-rect span within tolerance (0.35 char width horizontally,
 *    0.6 em vertically — the slack is the glyph outline vs advance
 *    box difference, not layout drift);
 *  - the handles' anchors sit on the word's true ends (a handle
 *    node's top-centre is its anchor by construction);
 *  - a duplicate-word fixture proves the pressed INSTANCE is the
 *    selected one;
 *  - a handle drag extends the selection char by char over the
 *    text actually under the handle.
 *
 * Legs run at 100%, ~175% (pinch) and 250% (the double-tap cycle),
 * and after scrolling. Fixture A's lines are emitted in scrambled
 * content-stream order (3, 1, 2) — the order that corrupted the
 * vc220 overlay's ranges; the geometric model must not care.
 */
@RunWith(AndroidJUnit4::class)
class PdfSelectionGeometryTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private companion object {
        const val PAGE_W = 612.0
        const val PAGE_H = 792.0
        const val FONT_SIZE = 20.0
        const val CHAR_W = 12.0 // Courier: 0.6 em at 20pt
    }

    // ---------------------------------------------------------------
    // Fixture generation: a minimal, xref-correct PDF with Courier
    // text placed by Tm at exact points.
    // ---------------------------------------------------------------

    private data class Line(val text: String, val x: Double, val baselineY: Double)

    private fun buildPdf(linesInStreamOrder: List<Line>): ByteArray {
        val content = StringBuilder()
        for (line in linesInStreamOrder) {
            val escaped = line.text
                .replace("\\", "\\\\").replace("(", "\\(").replace(")", "\\)")
            content.append(
                "BT /F1 $FONT_SIZE Tf 1 0 0 1 ${line.x} ${line.baselineY} " +
                    "Tm ($escaped) Tj ET\n"
            )
        }
        val objects = listOf(
            "<< /Type /Catalog /Pages 2 0 R >>",
            "<< /Type /Pages /Kids [3 0 R] /Count 1 >>",
            "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 $PAGE_W $PAGE_H] " +
                "/Resources << /Font << /F1 4 0 R >> >> /Contents 5 0 R >>",
            "<< /Type /Font /Subtype /Type1 /BaseFont /Courier " +
                "/Encoding /WinAnsiEncoding >>",
            "<< /Length ${content.length} >>\nstream\n$content\nendstream"
        )
        val out = StringBuilder("%PDF-1.4\n")
        val offsets = ArrayList<Int>()
        objects.forEachIndexed { i, body ->
            offsets += out.length
            out.append("${i + 1} 0 obj\n$body\nendobj\n")
        }
        val xrefPos = out.length
        out.append("xref\n0 ${objects.size + 1}\n")
        out.append("0000000000 65535 f \n")
        for (offset in offsets) {
            out.append(String.format("%010d 00000 n \n", offset))
        }
        out.append(
            "trailer\n<< /Size ${objects.size + 1} /Root 1 0 R >>\n" +
                "startxref\n$xrefPos\n%%EOF"
        )
        return out.toString().toByteArray(Charsets.US_ASCII)
    }

    /** Fixture A: three lines, stream order scrambled (3, 1, 2). */
    private fun fixtureA(): File {
        val line1 = Line("ALPHA FIRST LINE", 72.0, 700.0)
        val line2 = Line("BRAVO SECOND WORD", 72.0, 640.0)
        val line3 = Line("CHARLIE THIRD PART", 72.0, 580.0)
        return writeFixture("vc221-geometry-a.pdf", buildPdf(listOf(line3, line1, line2)))
    }

    /** Fixture B: the word ECHO at three different positions. */
    private fun fixtureB(): File {
        val lines = listOf(
            Line("ECHO ONE", 72.0, 700.0),     // ECHO spans x [72, 120]
            Line("TWO ECHO", 72.0, 620.0),     // ECHO spans x [120, 168]
            Line("THREE ECHO", 72.0, 540.0)    // ECHO spans x [144, 192]
        )
        return writeFixture("vc221-geometry-b.pdf", buildPdf(lines))
    }

    private fun writeFixture(name: String, bytes: ByteArray): File {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dst = File(context.cacheDir, name)
        dst.writeBytes(bytes)
        assertTrue("fixture $name must be non-empty", dst.length() > 0)
        return dst
    }

    // ---------------------------------------------------------------
    // Driving helpers
    // ---------------------------------------------------------------

    private fun setEngine(engine: PdfEngine) {
        val repo = GlobalContext.get().get<SettingsRepository>()
        runBlocking {
            repo.update { it.copy(pdfEngine = engine) }
            withTimeout(15_000) { repo.preferences.first { it.pdfEngine == engine } }
        }
    }

    private fun openViewer(fixture: File) {
        setEngine(PdfEngine.PDFIUM)
        composeRule.setContent {
            MaterialTheme {
                PdfPreview(path = fixture.absolutePath)
            }
        }
        // The page renders, then its text layer composes.
        try {
            composeRule.waitUntil(timeoutMillis = 60_000) {
                composeRule.onAllNodesWithText("ALPHA", substring = true)
                    .fetchSemanticsNodes().isNotEmpty() ||
                    composeRule.onAllNodesWithText("ECHO", substring = true)
                        .fetchSemanticsNodes().isNotEmpty()
            }
        } catch (e: Throwable) {
            fail("text layer never composed: ${e.message}")
        }
        composeRule.waitForIdle()
    }

    /** The page's on-screen rect (root px) AT SCALE 1 — the only
     * state where a container node's semantics bounds are a valid
     * ruler: under zoom the page container nodes (base Image,
     * selection-layer root) keep reporting their layout size
     * (CI-proven, runs 47906834995 / 47924950992: 1080 wide at
     * 2.5x) while the leaf highlight/handle nodes track the true
     * transform. Used only for 100% legs and press points before
     * any zoom; the zoom/scroll legs assert transform consistency
     * between the tracked leaf nodes instead. */
    private fun pageRect(): androidx.compose.ui.geometry.Rect {
        val layer = composeRule.onAllNodesWithContentDescription("pdf-page-layer")
            .fetchSemanticsNodes()
        if (layer.isNotEmpty()) return layer.first().boundsInRoot
        val nodes = composeRule.onAllNodesWithContentDescription("Page 1")
            .fetchSemanticsNodes()
        assertTrue("Page 1 node must exist", nodes.isNotEmpty())
        return nodes.first().boundsInRoot
    }

    /** Root-px point for a page-point position (PDF points, origin
     * bottom-left as in the fixture's Tm placement). */
    private fun pointFor(pageXpt: Double, baselineYpt: Double): Offset {
        val rect = pageRect()
        val fx = (pageXpt / PAGE_W).toFloat()
        val fy = ((PAGE_H - baselineYpt) / PAGE_H).toFloat()
        return Offset(rect.left + fx * rect.width, rect.top + fy * rect.height)
    }

    private fun longPressAt(point: Offset, dragTo: Offset? = null) {
        composeRule.onRoot().performTouchInput {
            down(point)
            advanceEventTime(700)
            if (dragTo != null) {
                moveTo(dragTo)
                advanceEventTime(100)
            }
            up()
        }
        composeRule.waitForIdle()
    }

    private fun selectedText(): String? {
        val nodes = composeRule.onAllNodesWithContentDescription("pdf-selection")
            .fetchSemanticsNodes()
        if (nodes.isEmpty()) return null
        val texts = nodes.first().config
            .getOrElse(SemanticsProperties.Text) { emptyList() }
        return texts.joinToString("") { it.text }
    }

    private fun waitForSelection(expected: String, timeoutMs: Long = 20_000) {
        try {
            composeRule.waitUntil(timeoutMillis = timeoutMs) {
                selectedText() == expected
            }
        } catch (e: Throwable) {
            fail("selection never became '$expected' (now '${selectedText()}')")
        }
        composeRule.waitForIdle()
    }

    /**
     * Assert the highlight + handles sit on the nominal span
     * [x0pt, x1pt] of the line whose baseline is [baselineYpt].
     * Tolerances: 0.35 char width horizontally, 0.6 em vertically.
     */
    private fun assertGeometryOnWord(x0pt: Double, x1pt: Double, baselineYpt: Double) {
        val rect = pageRect()
        val charWPx = (CHAR_W / PAGE_W * rect.width).toFloat()
        val fontPx = (FONT_SIZE / PAGE_H * rect.height).toFloat()
        val tolX = 0.35f * charWPx
        val tolY = 0.6f * fontPx
        val expectLeft = rect.left + (x0pt / PAGE_W * rect.width).toFloat()
        val expectRight = rect.left + (x1pt / PAGE_W * rect.width).toFloat()
        // Char boxes hug the glyphs: top ≈ baseline + ascent (0.75
        // em), bottom ≈ baseline − descent (0.25 em).
        val expectTop = rect.top +
            ((PAGE_H - baselineYpt - 0.75 * FONT_SIZE) / PAGE_H * rect.height).toFloat()
        val expectBottom = rect.top +
            ((PAGE_H - baselineYpt + 0.25 * FONT_SIZE) / PAGE_H * rect.height).toFloat()

        val highlights = composeRule.onAllNodesWithContentDescription("pdf-highlight")
            .fetchSemanticsNodes()
        assertTrue("a highlight must be composed", highlights.isNotEmpty())
        val union = highlights.map { it.boundsInRoot }.reduce { a, b ->
            androidx.compose.ui.geometry.Rect(
                minOf(a.left, b.left), minOf(a.top, b.top),
                maxOf(a.right, b.right), maxOf(a.bottom, b.bottom)
            )
        }
        assertTrue(
            "highlight left ${union.left} vs expected $expectLeft (tol $tolX)",
            abs(union.left - expectLeft) <= tolX
        )
        assertTrue(
            "highlight right ${union.right} vs expected $expectRight (tol $tolX)",
            abs(union.right - expectRight) <= tolX
        )
        assertTrue(
            "highlight top ${union.top} vs expected $expectTop (tol $tolY)",
            abs(union.top - expectTop) <= tolY
        )
        assertTrue(
            "highlight bottom ${union.bottom} vs expected $expectBottom (tol $tolY)",
            abs(union.bottom - expectBottom) <= tolY
        )

        val start = composeRule.onNodeWithContentDescription("pdf-handle-start")
            .fetchSemanticsNode().boundsInRoot
        val end = composeRule.onNodeWithContentDescription("pdf-handle-end")
            .fetchSemanticsNode().boundsInRoot
        // A handle's anchor is its top-centre by construction.
        assertTrue(
            "start handle x ${start.center.x} vs word left $expectLeft (tol $tolX)",
            abs(start.center.x - expectLeft) <= tolX
        )
        assertTrue(
            "start handle top ${start.top} vs word bottom $expectBottom (tol $tolY)",
            abs(start.top - expectBottom) <= tolY
        )
        assertTrue(
            "end handle x ${end.center.x} vs word right $expectRight (tol $tolX)",
            abs(end.center.x - expectRight) <= tolX
        )
        assertTrue(
            "end handle top ${end.top} vs word bottom $expectBottom (tol $tolY)",
            abs(end.top - expectBottom) <= tolY
        )
    }

    /** Union of the live highlight boxes (root px). Highlight and
     * handle nodes are leaves inside the page transform and their
     * bounds track it — unlike the page container nodes, whose
     * semantics bounds stay at layout size under zoom (CI-proven,
     * run 47924950992). The zoom/scroll legs therefore assert
     * transform CONSISTENCY between these tracked nodes instead of
     * absolute positions. */
    private fun highlightUnion(): androidx.compose.ui.geometry.Rect {
        val highlights = composeRule.onAllNodesWithContentDescription("pdf-highlight")
            .fetchSemanticsNodes()
        assertTrue("a highlight must be composed", highlights.isNotEmpty())
        return highlights.map { it.boundsInRoot }.reduce { a, b ->
            androidx.compose.ui.geometry.Rect(
                minOf(a.left, b.left), minOf(a.top, b.top),
                maxOf(a.right, b.right), maxOf(a.bottom, b.bottom)
            )
        }
    }

    /** Handles glued to the highlight's ends: each handle's
     * top-centre sits on the highlight's bottom corner. */
    private fun assertHandlesOnHighlight(
        h: androidx.compose.ui.geometry.Rect,
        tolX: Float,
        tolY: Float
    ) {
        val start = composeRule.onNodeWithContentDescription("pdf-handle-start")
            .fetchSemanticsNode().boundsInRoot
        val end = composeRule.onNodeWithContentDescription("pdf-handle-end")
            .fetchSemanticsNode().boundsInRoot
        assertTrue(
            "start handle x ${start.center.x} vs highlight left ${h.left} (tol $tolX)",
            abs(start.center.x - h.left) <= tolX
        )
        assertTrue(
            "start handle top ${start.top} vs highlight bottom ${h.bottom} (tol $tolY)",
            abs(start.top - h.bottom) <= tolY
        )
        assertTrue(
            "end handle x ${end.center.x} vs highlight right ${h.right} (tol $tolX)",
            abs(end.center.x - h.right) <= tolX
        )
        assertTrue(
            "end handle top ${end.top} vs highlight bottom ${h.bottom} (tol $tolY)",
            abs(end.top - h.bottom) <= tolY
        )
    }

    /** Dismiss the live selection with a plain tap on an empty
     * corner (the viewer's dismiss-on-new-gesture behaviour). Done
     * before zoom gestures: a tap near a live handle is claimed by
     * the handle gate by design and would never reach the viewer's
     * double-tap zoom. */
    private fun clearSelection() {
        composeRule.onRoot().performTouchInput {
            down(Offset(36f, 36f)); up()
        }
        composeRule.waitForIdle()
    }

    /**
     * Bring the viewer to a verified 100% state for [word] (the
     * double-tap cycle is 1 -> 2.5 -> 6 -> 1, and a previous leg's
     * zoom can persist into this leg's composition in the CI
     * host): press the word, and while the 100% geometry model
     * does not hold, clear and cycle the zoom with a double-tap.
     * Leaves NO selection behind.
     */
    private fun ensureAt100Percent(
        word: String,
        pressXpt: Double,
        baselineYpt: Double,
        x0pt: Double,
        x1pt: Double
    ) {
        repeat(4) {
            try {
                longPressAt(pointFor(pressXpt, baselineYpt))
                waitForSelection(word, 4_000)
                assertGeometryOnWord(x0pt, x1pt, baselineYpt)
                clearSelection()
                return
            } catch (e: Throwable) {
                if (selectedText() != null) clearSelection()
                val p = pointFor(pressXpt, baselineYpt)
                composeRule.onRoot().performTouchInput {
                    down(p); up()
                    advanceEventTime(50)
                    down(p); up()
                }
                composeRule.waitForIdle()
                Thread.sleep(500)
                composeRule.waitForIdle()
            }
        }
        fail("could not bring the viewer to a verified 100% state for '$word'")
    }

    /**
     * Probe-press for [word] around (cx, cy): the centre first,
     * then a line above/below. Returns the found selection's
     * highlight union, or null. A probe that selects a different
     * word is cleared before the next probe.
     */
    private fun probeSelect(
        word: String,
        cx: Float,
        cy: Float
    ): androidx.compose.ui.geometry.Rect? {
        for (dy in listOf(0f, 130f, -130f, 260f, -260f)) {
            try {
                longPressAt(Offset(cx, cy + dy))
                waitForSelection(word, 2_500)
                return highlightUnion()
            } catch (e: Throwable) {
                if (selectedText() != null) clearSelection()
            }
        }
        return null
    }

    /**
     * The zoom-transform proof: given the same word's highlight
     * before (h1) and after (h2) a zoom, the scale from the
     * heights (widths can be window-clipped at high zoom) must be
     * in [sMin, sMax], and every unclipped edge must solve to the
     * SAME anchor point: h2.edge = A + (h1.edge - A) * s — a pure
     * uniform zoom, no shear, no per-edge drift. When
     * [centre] is non-null (double-tap: the anchor is the tap
     * point by construction) the solved anchor must also sit on
     * it within [anchorTolPx]. For a pinch the anchor is the
     * viewer's own navigation choice (pre-existing transform
     * behaviour, outside the selection layer's fence — CI run
     * 47940038838 solved it at (325, 136) for a centroid of
     * (318, 445): the word still scaled perfectly uniformly,
     * which is the selection-geometry invariant), so only the
     * anchors' mutual agreement is asserted.
     */
    private fun assertZoomTransform(
        h1: androidx.compose.ui.geometry.Rect,
        h2: androidx.compose.ui.geometry.Rect,
        centre: Offset?,
        sMin: Float,
        sMax: Float,
        anchorTolPx: Float
    ) {
        val s = h2.height / h1.height
        assertTrue("achieved zoom $s must be in [$sMin, $sMax]", s in sMin..sMax)
        val root = composeRule.onRoot().fetchSemanticsNode().boundsInRoot
        fun anchor(edge1: Float, edge2: Float) = (edge2 - s * edge1) / (1f - s)
        val anchorsX = mutableListOf<Float>()
        val anchorsY = mutableListOf<Float>()
        if (h2.left > 0f) anchorsX += anchor(h1.left, h2.left)
        if (h2.right < root.width) anchorsX += anchor(h1.right, h2.right)
        if (h2.top > 0f) anchorsY += anchor(h1.top, h2.top)
        if (h2.bottom < root.height) anchorsY += anchor(h1.bottom, h2.bottom)
        assertTrue("at least one x anchor must be solvable", anchorsX.isNotEmpty())
        assertTrue("at least one y anchor must be solvable", anchorsY.isNotEmpty())
        val spreadX = anchorsX.max() - anchorsX.min()
        val spreadY = anchorsY.max() - anchorsY.min()
        assertTrue(
            "x anchors $anchorsX must agree (spread $spreadX, tol $anchorTolPx)",
            spreadX <= anchorTolPx
        )
        assertTrue(
            "y anchors $anchorsY must agree (spread $spreadY, tol $anchorTolPx)",
            spreadY <= anchorTolPx
        )
        if (centre != null) {
            for (ax in anchorsX) {
                assertTrue(
                    "anchor x $ax vs centre ${centre.x} (tol $anchorTolPx)",
                    abs(ax - centre.x) <= anchorTolPx
                )
            }
            for (ay in anchorsY) {
                assertTrue(
                    "anchor y $ay vs centre ${centre.y} (tol $anchorTolPx)",
                    abs(ay - centre.y) <= anchorTolPx
                )
            }
        }
        println(
            "PdfSelectionGeometry[zoom] s=$s anchorsX=$anchorsX anchorsY=$anchorsY centre=$centre"
        )
    }

    // ---------------------------------------------------------------
    // Legs
    // ---------------------------------------------------------------

    @Test(timeout = 300_000)
    fun pressAt100Percent_selectsThePressedWord() {
        openViewer(fixtureA())
        ensureAt100Percent("SECOND", 180.0, 640.0, 144.0, 216.0)
        // "SECOND": x [144, 216] on the baseline-640 line; press its
        // centre char (x=180pt, on the baseline).
        longPressAt(pointFor(180.0, 640.0))
        waitForSelection("SECOND")
        assertGeometryOnWord(144.0, 216.0, 640.0)
        println("PdfSelectionGeometry[100%] pressed word selected, geometry on it")
    }

    @Test(timeout = 300_000)
    fun pressAt250Percent_selectsThePressedWord() {
        openViewer(fixtureA())
        ensureAt100Percent("SECOND", 180.0, 640.0, 144.0, 216.0)
        longPressAt(pointFor(180.0, 640.0))
        waitForSelection("SECOND")
        val h1 = highlightUnion()
        val c = h1.center
        println("PdfSelectionGeometry[250%] at 100%: highlight=$h1")
        clearSelection()
        // Double-tap ON the word: the viewer zooms to 2.5x anchored
        // on the tap point (the cycle is 1 -> 2.5 -> 6 -> 1, and
        // the prelude verified the 1x start).
        composeRule.onRoot().performTouchInput {
            down(c); up()
            advanceEventTime(50)
            down(c); up()
        }
        composeRule.waitForIdle()
        Thread.sleep(600) // zoom animation (250ms) + settle
        composeRule.waitForIdle()
        // The word's centre is the anchor, so it stays at c; probe
        // there first — the pressed word must be the selected one.
        val h2p = probeSelect("SECOND", c.x, c.y)
        assertTrue("SECOND must be selectable at 2.5x around $c", h2p != null)
        val h2 = h2p!!
        println("PdfSelectionGeometry[250%] zoomed: highlight=$h2")
        // Double-tap anchoring is exact by construction (CI-proven
        // at 6x: solved anchor == tap point to the pixel), so the
        // anchor tolerance is a tight 0.35 char at the new scale.
        val s = h2.height / h1.height
        assertZoomTransform(h1, h2, c, 2.2f, 2.8f, 0.35f * (h1.width / 6f) * s)
        assertHandlesOnHighlight(
            h2, 0.35f * (h1.width / 6f) * s, 0.6f * h1.height * s
        )
        println("PdfSelectionGeometry[250%] pressed word selected, geometry glued at zoom")
    }

    @Test(timeout = 300_000)
    fun pressAt175Percent_selectsThePressedWord() {
        openViewer(fixtureA())
        ensureAt100Percent("SECOND", 180.0, 640.0, 144.0, 216.0)
        longPressAt(pointFor(180.0, 640.0))
        waitForSelection("SECOND")
        val h1 = highlightUnion()
        val c = h1.center
        println("PdfSelectionGeometry[175%] at 100%: highlight=$h1")
        clearSelection()
        // Pinch about the word's centre: fingers 100px apart move
        // to 180px apart in small steps (nominal 1.8x; touch slop
        // eats some, so the achieved scale is measured from the
        // highlight itself).
        composeRule.onRoot().performTouchInput {
            down(0, c - Offset(50f, 0f))
            down(1, c + Offset(50f, 0f))
            advanceEventTime(40)
            for (i in 1..4) {
                moveBy(0, Offset(-10f, 0f))
                moveBy(1, Offset(10f, 0f))
                advanceEventTime(30)
            }
            up(0); up(1)
        }
        composeRule.waitForIdle()
        Thread.sleep(400)
        composeRule.waitForIdle()
        // Probe for the word around its centre — the pressed word
        // must be the selected one at the new scale.
        val h2p = probeSelect("SECOND", c.x, c.y)
        assertTrue("SECOND must be selectable after the pinch around $c", h2p != null)
        val h2 = h2p!!
        println("PdfSelectionGeometry[175%] zoomed: highlight=$h2")
        // Pinch: the selection invariant is that the highlight
        // transforms as ONE uniform zoom (all solved anchors
        // agree); where the viewer anchors a pinch is its own
        // pre-existing navigation behaviour (see the helper doc).
        val s = h2.height / h1.height
        assertZoomTransform(h1, h2, null, 1.25f, 2.1f, 0.35f * (h1.width / 6f) * s + 20f)
        assertHandlesOnHighlight(
            h2, 0.35f * (h1.width / 6f) * s, 0.6f * h1.height * s
        )
        println("PdfSelectionGeometry[175%] pressed word selected, geometry glued at zoom")
    }

    @Test(timeout = 300_000)
    fun duplicateWord_thePressedInstanceIsSelected() {
        openViewer(fixtureB())
        ensureAt100Percent("ECHO", 144.0, 620.0, 120.0, 168.0)
        // The SECOND "ECHO": x [120, 168], baseline 620; press its
        // centre (x=144pt).
        longPressAt(pointFor(144.0, 620.0))
        waitForSelection("ECHO")
        // Bounds prove the instance: they must sit on the second
        // ECHO's span, not the first's [72, 120] or third's [144, 192].
        assertGeometryOnWord(120.0, 168.0, 620.0)
        println("PdfSelectionGeometry[dup] second ECHO instance selected")
    }

    @Test(timeout = 300_000)
    fun handleDrag_extendsCharByChar() {
        openViewer(fixtureA())
        ensureAt100Percent("SECOND", 180.0, 640.0, 144.0, 216.0)
        longPressAt(pointFor(180.0, 640.0))
        waitForSelection("SECOND")
        // Drag the END handle to the middle of the 'O' in "WORD"
        // (x=246pt on the same line): the selection must extend
        // char by char to "SECOND WO".
        val endHandle = composeRule.onNodeWithContentDescription("pdf-handle-end")
            .fetchSemanticsNode().boundsInRoot
        val grab = Offset(endHandle.center.x, endHandle.top + 2f)
        val target = pointFor(246.0, 640.0)
        composeRule.onRoot().performTouchInput {
            down(grab)
            advanceEventTime(60)
            moveTo(Offset((grab.x + target.x) / 2f, target.y))
            advanceEventTime(60)
            moveTo(target)
            advanceEventTime(60)
            up()
        }
        composeRule.waitForIdle()
        waitForSelection("SECOND WO")
        println("PdfSelectionGeometry[handle] end handle extended char by char")
    }

    @Test(timeout = 300_000)
    fun scrollThenPressAt250_selectsThePressedWord() {
        openViewer(fixtureA())
        ensureAt100Percent("THIRD", 198.0, 580.0, 168.0, 228.0)
        // "THIRD" at 100%: x [168, 228], baseline 580.
        longPressAt(pointFor(198.0, 580.0))
        waitForSelection("THIRD")
        assertGeometryOnWord(168.0, 228.0, 580.0)
        val h1 = highlightUnion()
        val c = h1.center
        println("PdfSelectionGeometry[scroll] at 100%: highlight=$h1")
        clearSelection()
        // Double-tap zoom (2.5x) anchored on the word's centre.
        composeRule.onRoot().performTouchInput {
            down(c); up()
            advanceEventTime(50)
            down(c); up()
        }
        composeRule.waitForIdle()
        Thread.sleep(600)
        composeRule.waitForIdle()
        val h2p = probeSelect("THIRD", c.x, c.y)
        assertTrue("THIRD must be selectable at 2.5x around $c", h2p != null)
        val h2 = h2p!!
        println("PdfSelectionGeometry[scroll] zoomed: highlight=$h2")
        val s = h2.height / h1.height
        assertTrue("achieved zoom $s must be ~2.5x", s in 2.2f..2.8f)
        clearSelection()
        // Scroll: a reader's upward drag in small steps (content
        // follows the finger; slow enough not to fling far).
        val root = composeRule.onRoot().fetchSemanticsNode().boundsInRoot
        val start = Offset(root.center.x, root.center.y)
        composeRule.onRoot().performTouchInput {
            down(start)
            for (i in 1..6) {
                moveTo(start - Offset(0f, i * 40f))
                advanceEventTime(40)
            }
            up()
        }
        composeRule.waitForIdle()
        Thread.sleep(800) // any residual fling decays
        composeRule.waitForIdle()
        // A vertical scroll preserves the word's x and width; only
        // its y moved with the content, by an amount the test does
        // not assume. Probe down the word's own column for it —
        // each probe that lands on another word is cleared and the
        // search continues upward (the drag moved content up).
        var found: androidx.compose.ui.geometry.Rect? = null
        var y = h2.center.y
        var probes = 0
        while (found == null && probes < 24) {
            longPressAt(Offset(h2.center.x, y))
            composeRule.waitForIdle()
            if (selectedText() == "THIRD") {
                found = highlightUnion()
            } else {
                if (selectedText() != null) clearSelection()
                y -= 26f
                probes++
            }
        }
        assertTrue(
            "THIRD must be findable on its column after the scroll",
            found != null
        )
        val h3 = found!!
        println("PdfSelectionGeometry[scroll] after scroll: highlight=$h3 (probes=$probes)")
        val tolX = 0.35f * (h2.width / 5f) // "THIRD" = 5 chars
        val tolY = 0.6f * h2.height
        assertTrue(
            "scrolled left ${h3.left} vs ${h2.left} (tol $tolX)",
            abs(h3.left - h2.left) <= tolX
        )
        assertTrue(
            "scrolled right ${h3.right} vs ${h2.right} (tol $tolX)",
            abs(h3.right - h2.right) <= tolX
        )
        assertTrue(
            "scrolled width ${h3.width} vs ${h2.width} (tol $tolX)",
            abs(h3.width - h2.width) <= tolX
        )
        assertHandlesOnHighlight(h3, tolX, tolY)
        println("PdfSelectionGeometry[scroll] pressed word selected after scroll, geometry glued")
    }
}
