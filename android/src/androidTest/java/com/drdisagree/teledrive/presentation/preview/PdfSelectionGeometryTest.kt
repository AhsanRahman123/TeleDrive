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

    /** The page's CURRENT on-screen rect (root px). Measured on
     * the selection layer's root node: the base Image's semantics
     * bounds do NOT track the page graphicsLayer under zoom in
     * this Compose version (proven in CI run 47906834995 attempt
     * 4: the Image stayed 1080 wide at 2.5x while the highlight
     * moved by exactly the true zoom-about-tap transform), so the
     * Image is only the scale-1 fallback. */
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

    // ---------------------------------------------------------------
    // Legs
    // ---------------------------------------------------------------

    @Test(timeout = 300_000)
    fun pressAt100Percent_selectsThePressedWord() {
        openViewer(fixtureA())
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
        // Double-tap on the word cycles the viewer to 2.5x, anchored
        // on the tap point.
        val widthAtOpen = pageRect().width
        val before = pointFor(180.0, 640.0)
        composeRule.onRoot().performTouchInput {
            down(before); up()
            advanceEventTime(50)
            down(before); up()
        }
        composeRule.waitForIdle()
        Thread.sleep(600) // zoom animation (250ms) + settle
        composeRule.waitForIdle()
        assertTrue(
            "page ruler must track the zoom (was $widthAtOpen, now ${pageRect().width})",
            pageRect().width > 1.8f * widthAtOpen
        )
        longPressAt(pointFor(180.0, 640.0))
        waitForSelection("SECOND")
        assertGeometryOnWord(144.0, 216.0, 640.0)
        println("PdfSelectionGeometry[250%] pressed word selected, geometry on it")
    }

    @Test(timeout = 300_000)
    fun pressAt175Percent_selectsThePressedWord() {
        openViewer(fixtureA())
        // Pinch around the word: two pointers 80px apart move to
        // 140px apart = 1.75x, centroid on the word.
        val centre = pointFor(180.0, 640.0)
        composeRule.onRoot().performTouchInput {
            down(0, centre - Offset(40f, 0f))
            down(1, centre + Offset(40f, 0f))
            advanceEventTime(50)
            moveBy(0, Offset(-30f, 0f))
            moveBy(1, Offset(30f, 0f))
            advanceEventTime(50)
            up(0); up(1)
        }
        composeRule.waitForIdle()
        Thread.sleep(400)
        composeRule.waitForIdle()
        longPressAt(pointFor(180.0, 640.0))
        waitForSelection("SECOND")
        assertGeometryOnWord(144.0, 216.0, 640.0)
        println("PdfSelectionGeometry[175%] pressed word selected, geometry on it")
    }

    @Test(timeout = 300_000)
    fun duplicateWord_thePressedInstanceIsSelected() {
        openViewer(fixtureB())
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
        // Zoom to 2.5x on "THIRD" (baseline 580), then scroll so
        // the geometry must be read from the MOVED page, then press.
        val third = pointFor(198.0, 580.0)
        composeRule.onRoot().performTouchInput {
            down(third); up()
            advanceEventTime(50)
            down(third); up()
        }
        composeRule.waitForIdle()
        Thread.sleep(600)
        composeRule.waitForIdle()
        // Scroll up by a third of the screen in small steps (a
        // reader's drag, slow enough not to fling far).
        val rectBefore = pageRect()
        composeRule.onRoot().performTouchInput {
            val start = Offset(rectBefore.center.x, rectBefore.center.y)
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
        longPressAt(pointFor(198.0, 580.0))
        waitForSelection("THIRD")
        assertGeometryOnWord(168.0, 228.0, 580.0)
        println("PdfSelectionGeometry[scroll] pressed word selected after scroll")
    }
}
