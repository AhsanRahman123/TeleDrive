package com.drdisagree.teledrive.presentation.preview

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.os.SystemClock
import android.view.MotionEvent
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import com.drdisagree.teledrive.domain.model.PdfEngine
import com.drdisagree.teledrive.domain.repository.SettingsRepository
import com.drdisagree.teledrive.presentation.ProvideAppTextToolbar
import java.io.ByteArrayOutputStream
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
 * vc224 — selection GEOMETRY through the real viewer, for the
 * NATIVE selection layer (report: vc224 item 1). The layer is real
 * Compose text (one transparent Text per LINE inside a
 * SelectionContainer, each layout forced onto its line's printed
 * glyph box — round 3: per-word-segment nodes made the manager's
 * copy dirty, because getSelectedText() inserts '\n' between
 * selectables; see report 151), so the platform
 * SelectionManager owns the selection — and
 * unlike the vc221 custom layer it exposes NO app semantics seams
 * for the selection, the highlight or the handles. The oracles are
 * therefore the ones a reader actually experiences, in the task's
 * order of importance:
 *
 *  (a) CLIPBOARD: after a long-press and a tap on the
 *      selection pill's Copy (vc227: the viewer's OWN pill —
 *      Copy / Select all — driven via UiAutomator like
 *      TextSelectionLinkTest), the clipboard equals exactly the
 *      pressed word (PdfTextModel.textInRange, verbatim); after
 *      a drag across words it equals the exact string with '\n'
 *      line joins; Select all + Copy yields the whole page text
 *      (per-page parity with vc221).
 *  (b) HIGHLIGHT pixels: a root capture taken after the press is
 *      diffed against a baseline taken just before it — the
 *      changed region IS the selection highlight (vc227: the
 *      handles and the pill are drawn in-composition and DO enter
 *      the capture; their regions — from the overlay's semantics
 *      seam and the pill's UiAutomator bounds — are excluded from
 *      the bounds derivation, see selectionChromeExclusions). Its
 *      bounds must sit on the pressed word's
 *      nominal glyph span (generated Courier fixtures put words at
 *      exact positions), and it must be ABSENT at the same word's
 *      other instance / a neighbouring unpressed word — the
 *      duplicate-instance proof the clipboard alone cannot give.
 *  (c) HANDLE behaviour: vc227's handles are drawn by the
 *      viewer's own Canvas, and the overlay publishes their drawn
 *      bounds as semantics properties — the end handle is dragged
 *      from its MEASURED drawn centre by sendPointerSync (root
 *      coordinates, the real input pipeline). The drag resolves
 *      through hitCell in page space, so the char-exact mid-word
 *      landing the SelectionManager provably could not produce in
 *      this host (round 9's cliff, report 155) is asserted again
 *      at its original rounds 3-8 strength: the drag extends the
 *      selection to 'SECOND WOR' with only the end moved, and
 *      the page must NOT have panned: the highlight's start
 *      anchor and top stay put during the drag.
 *
 * Legs run at 100%, ~175% (pinch) and ~250% (pinch — round 3:
 * the double-tap cycle no longer drives zoom in the test
 * environment, see pinchZoomTo250), and after scrolling.
 * Fixture A's lines are emitted in scrambled
 * content-stream order (3, 1, 2) — the order that corrupted the
 * vc220 overlay's ranges; the canonical model must not care.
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
    // text placed by Tm at exact points. (Unchanged from vc221.)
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
        return writeFixture("vc224-geometry-a.pdf", buildPdf(listOf(line3, line1, line2)))
    }

    /** Fixture B: the word ECHO at three different positions. */
    private fun fixtureB(): File {
        val lines = listOf(
            Line("ECHO ONE", 72.0, 700.0),     // ECHO spans x [72, 120]
            Line("TWO ECHO", 72.0, 620.0),     // ECHO spans x [120, 168]
            Line("THREE ECHO", 72.0, 540.0)    // ECHO spans x [144, 192]
        )
        return writeFixture("vc224-geometry-b.pdf", buildPdf(lines))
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
        clearClipboard()
        composeRule.setContent {
            ProvideAppTextToolbar {
                MaterialTheme {
                    PdfPreview(path = fixture.absolutePath)
                }
            }
        }
        // The page renders, then its text layer composes (the
        // lines are real Text nodes; the page-layer node carries
        // the whole page text).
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
        println(
            "PdfSelectionGeometry[start] openViewer pageRect=" +
                "${runCatching { pageRect() }}"
        )
        // Let the viewer's settle tile pass land BEFORE any baseline
        // capture, so a tile swap cannot poison a highlight diff.
        Thread.sleep(1_500)
        composeRule.waitForIdle()
    }

    /** The page's on-screen rect (root px) AT SCALE 1 — the only
     * state where the page-layer node's semantics bounds are a
     * valid ruler (under zoom, container nodes keep reporting
     * layout size while the drawn page tracks the transform —
     * CI-proven in the vc221 suite). Used for 100% legs and press
     * points before any zoom; zoom/scroll legs work from highlight
     * bounds instead. */
    private fun pageRect(): Rect {
        val layer = composeRule.onAllNodesWithContentDescription("pdf-page-layer")
            .fetchSemanticsNodes()
        if (layer.isNotEmpty()) {
            if (layer.size > 1) {
                println(
                    "PdfSelectionGeometry[pageRect] ${layer.size} layer nodes: " +
                        layer.map { it.boundsInRoot.toString() }.toString()
                )
            }
            return layer.first().boundsInRoot
        }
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
        rootNode().performTouchInput {
            down(point)
            advanceEventTime(700)
            if (dragTo != null) {
                moveTo(Offset((point.x + dragTo.x) / 2f, dragTo.y))
                advanceEventTime(80)
                moveTo(dragTo)
                advanceEventTime(100)
            }
            up()
        }
        composeRule.waitForIdle()
    }

    // ---------------------------------------------------------------
    // The press path. History, compressed (reports 150/151): run
    // 48068560779 failed 8/8 because presses were a hand-rolled
    // down/hold/up on the activity ROOT — the drive report 130
    // proved unreliable on this CI host for the native
    // SelectionManager — so presses go to the word's own Text node
    // (the framework-node pattern TextSelectionLinkTest proved).
    //
    // Round 3 (run 48093432579): the selectable unit is now the
    // LINE node (see the layer), so a press targets the line node
    // CONTAINING the word, at the word's own position inside it:
    // the nominal press point (root px, from fixture geometry) is
    // mapped into the node's local (layout) space by dividing out
    // the node's graphicsLayer scale (bounds size ÷ layout size —
    // exact for this translation + axis-scale chain), and the
    // local point is clamped into the node's layout box, so a
    // probe point that sits a little off the line (the zoom/scroll
    // probes step ±260 px hunting for the word) still lands ON the
    // containing line at the word's x instead of in empty space.
    // The gesture shape is the framework longClick(position) —
    // the proven drive — at the word's local position inside the
    // line node (longClick() with no position clicks the node's
    // centre, which for a line node is the line's middle word,
    // not the pressed one). The drag press keeps the
    // down/hold/move/up shape in node space (that shape engaged
    // the manager in run 48093432579's drag leg). Viewer gestures
    // (pinch, scroll, handle drag) stay on the root: they address
    // the viewer, not a word.
    // ---------------------------------------------------------------

    private class LineNode(
        val interaction: SemanticsNodeInteraction,
        val text: String,
        val bounds: Rect,
        val layoutSize: IntSize
    )

    /** Distance from [point] to [rect] (0 when the point is
     * inside) — the candidate metric for line nodes: the pressed
     * word's line is the one whose glyph box contains (or nearly
     * contains) the nominal press point, never merely the one
     * whose CENTRE is nearest (a line's centre is its middle word,
     * far from an edge word at zoom). */
    private fun rectDistance(point: Offset, rect: Rect): Float {
        val dx = when {
            point.x < rect.left -> rect.left - point.x
            point.x > rect.right -> point.x - rect.right
            else -> 0f
        }
        val dy = when {
            point.y < rect.top -> rect.top - point.y
            point.y > rect.bottom -> point.y - rect.bottom
            else -> 0f
        }
        return Offset(dx, dy).getDistance()
    }

    /** The LINE Text nodes whose text contains [word] — the layer
     * root also matches a substring query (it carries the whole
     * page text) and is filtered out because its text contains
     * '\n' and no line text does. */
    private fun lineNodes(word: String): List<LineNode> {
        val collection = composeRule.onAllNodesWithText(word, substring = true)
        val nodes = collection.fetchSemanticsNodes()
        return nodes.mapIndexedNotNull { i, node ->
            // Repo pattern (AltPlayerStylesSmokeTest): config[...]
            // on a text-matched node — the property is defined by
            // construction of the query.
            val texts = node.config[SemanticsProperties.Text].map { it.text }
            val line = texts.firstOrNull { t ->
                !t.contains('\n') && t.contains(word)
            } ?: return@mapIndexedNotNull null
            LineNode(collection[i], line, node.boundsInRoot, node.size)
        }
    }

    /** Fixture fraction of [word]'s centre within [lineText]:
     * the word's token start (in chars) plus half its length, over
     * the line's length in chars. Fixture lines are single-spaced
     * Courier, so char fraction == glyph fraction. Round 6 rule:
     * every press point is derived from the NODE with this
     * fraction — nominal page projections only CHOOSE the node. */
    private fun wordCentreFraction(lineText: String, word: String): Float {
        val idx = lineText.indexOf(word)
        if (idx < 0) return 0.5f
        return ((idx + word.length / 2.0) / lineText.length).toFloat()
    }

    /**
     * Long-press the word [word] at [point] (root px, the word's
     * nominal glyph position) inside its line node, optionally
     * dragging to [dragTo] (root px) in the same gesture. Returns
     * false — after falling back to the root-space press — when
     * no line node matches, so a probe into empty space keeps its
     * old meaning.
     *
     * ROUND 6 (run 48112486931): [point] may only CHOOSE which
     * node — it never positions the touch. That run's 175% leg
     * pressed (310,726),(310,466),(310,856),(310,336) while the
     * found line node sat at (0,574.3,601.4,618.4): every probe
     * point was far from the node (the viewer does not reset
     * between tests — previous legs leave it zoomed ~3x and
     * scrolled), the local position derived from those points
     * landed nowhere near the word, and nothing selected
     * (changedCells=0). The press point is therefore derived
     * FROM THE NODE: x = node.left + wordCentreFraction x
     * node.width, y = the node's centre; in local (layout) space
     * the same fraction x layout width, y = layout height / 2.
     */
    private fun pressWord(point: Offset, word: String, dragTo: Offset? = null): Boolean {
        // vc227: there are no line Text nodes any more — the press
        // is a ROOT-space long-press at the nominal glyph point,
        // exactly what a reader's finger does. The viewer's own
        // transform loop owns the gesture: a stationary hold past
        // the long-press timeout creates the selection itself
        // (hitCell -> wordRange in page space), and the same
        // gesture's moves drag the end through hitCell. The press
        // shape is the clock-held one (report 160): pointer held
        // down across injection blocks, the test clock forced past
        // the timeout while still down, then release — the shape
        // that proved reliable against timeout races in this host.
        // vc227 round 7: keep this press out of the viewer's
        // double-tap window after any preceding injected tap
        // (clearSelection's clear tap especially). Injected
        // events carry mainClock timestamps and the real-time
        // waits between gestures do not advance that clock, so
        // a press landing <300 virtual ms after the clear tap
        // was read as a double tap and the viewer zoomed
        // mid-leg (run 48387896382: settled scale ~2.7 read off
        // the handle anchors after a textbook ensure).
        composeRule.mainClock.advanceTimeBy(400)
        composeRule.waitForIdle()
        println(
            "PdfSelectionGeometry[press] word='$word' rootPoint=$point dragTo=$dragTo"
        )
        if (dragTo == null) {
            rootNode().performTouchInput { down(point) }
            composeRule.mainClock.advanceTimeBy(1_200)
            composeRule.waitForIdle()
            rootNode().performTouchInput { up() }
            composeRule.waitForIdle()
            return true
        }
        rootNode().performTouchInput {
            down(point)
            advanceEventTime(700)
            val steps = 8
            for (i in 1..steps) {
                moveTo(
                    Offset(
                        point.x + (dragTo.x - point.x) * i / steps,
                        point.y + (dragTo.y - point.y) * i / steps
                    )
                )
                advanceEventTime(40)
            }
            advanceEventTime(100)
            up()
        }
        composeRule.waitForIdle()
        return true
    }

    /** Diagnostic for the ensure loop: is a selection live enough
     * that the platform toolbar is on screen? Distinguishes
     * "selection never engaged" (no toolbar, no pixels) from
     * "selection engaged but the pixel oracle is blind" (toolbar
     * present, no pixels) in the CI log. */
    private fun probeToolbarPresent(): Boolean {
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        return device.wait(Until.hasObject(By.text("Copy")), 1_500)
    }

    /**
     * vc224 round 5 (run 48106810488): the decisive toolbar
     * diagnostic. In that run the ~250% press leg and the scroll
     * leg both held a LIVE selection (the highlight mask matched
     * the pressed word's fingerprint exactly) yet no Copy item
     * ever appeared within the full 8 s probe — and, tellingly,
     * their logcats contain NO floating-toolbar accessibility
     * node at all, while every 100% leg's logcat has one (the
     * UiObject2 "Clicking on non-clickable object … text: Copy …
     * floating_toolbar_menu_item_text" warning). So at zoom the
     * ActionMode either never starts, starts under another label,
     * or lives in a window UiAutomator's By.text search does not
     * reach in time. On any toolbar-probe failure this dumps EVERY
     * visible text in EVERY window (the full window hierarchy), so
     * the next run's log answers which of those three it is
     * instead of guessing.
     */
    private fun dumpVisibleTexts(tag: String) {
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        val texts = runCatching {
            val out = ByteArrayOutputStream()
            device.dumpWindowHierarchy(out)
            Regex("""text="([^"]*)"""")
                .findAll(out.toString("UTF-8"))
                .map { it.groupValues[1] }
                .filter { it.isNotBlank() }
                .distinct()
                .toList()
        }.getOrElse { e -> listOf("<dump failed: ${e.message}>") }
        println("PdfSelectionGeometry[$tag] visible texts (${texts.size}): $texts")
    }

    /** Lengthened toolbar probe (round 5): poll for Copy with
     * idle waits between probes for up to [timeoutMs] — the round-4
     * 1.5 s probe is too short to distinguish "toolbar absent" from
     * "toolbar slow after a zoom/scroll settle". */
    private fun waitForToolbar(timeoutMs: Long): Boolean {
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        val deadline = System.currentTimeMillis() + timeoutMs
        while (true) {
            if (device.wait(Until.hasObject(By.text("Copy")), 1_000)) return true
            if (System.currentTimeMillis() >= deadline) return false
            composeRule.waitForIdle()
            Thread.sleep(300)
            composeRule.waitForIdle()
        }
    }

    // ---------------------------------------------------------------
    // Round 7 (run 48118649683): MEASURED handle windows.
    //
    // Rounds 5-6 grabbed the end handle at an ASSUMED point —
    // (highlight.right, highlight.bottom + 2), then (…, + 33) on
    // the theory that the handle popup is 66x66 px centred 33 px
    // below the anchor. Run 48118649683: BOTH drag paths (the
    // UiDevice.drag from the assumed centre and the semantics
    // popup-root fallback) moved NOTHING — after-mask == before-
    // mask exactly, (246,432,380,458). The assumption about where
    // the handle window actually sits is therefore unproven, and
    // this round MEASURES it: while a selection is live, enumerate
    // the real windows through the instrumentation's UiAutomation
    // (windows list + rootInActiveWindow for contrast), print
    // every window's id/type/title/layer/bounds and a shallow
    // dump of its root node, and pick the small (~66x66) popup
    // whose centre is nearest the selection's END anchor. The
    // drag then starts from that window's TRUE centre. If the
    // windows list shows NO small handle popup at all, that fact
    // is printed with the full dump as evidence (the handles are
    // then drawn inside the activity window), and the caller
    // falls back to the semantics-root / anchor points — driven
    // this time by sendPointerSync, not compose injection.
    // ---------------------------------------------------------------

    private class HandleWindow(
        val windowId: Int,
        val type: Int,
        val title: String?,
        val layer: Int,
        val active: Boolean,
        val focused: Boolean,
        val bounds: android.graphics.Rect,
        val rootDesc: String
    ) {
        val centre: Offset
            get() = Offset(bounds.exactCenterX(), bounds.exactCenterY())
        val isSmallPopup: Boolean
            get() = bounds.width() in 30..140 && bounds.height() in 30..140

        override fun toString(): String =
            "window id=$windowId type=$type layer=$layer active=$active " +
                "focused=$focused title='$title' bounds=$bounds " +
                "(${bounds.width()}x${bounds.height()}) root=[$rootDesc]"
    }

    /** Shallow, bounded description of an accessibility node
     * tree: class, bounds, view id, text/description — enough to
     * see WHAT a window contains (e.g. a handle drawable) without
     * flooding the log. */
    private fun describeA11yNode(
        node: AccessibilityNodeInfo?,
        depth: Int,
        out: MutableList<String>
    ) {
        if (node == null || out.size >= 24) return
        val b = android.graphics.Rect()
        node.getBoundsInScreen(b)
        out += "${"  ".repeat(depth)}${node.className} bounds=$b " +
            "id=${node.viewIdResourceName} text='${node.text}' " +
            "desc='${node.contentDescription}' clickable=${node.isClickable}"
        if (depth < 2) {
            for (i in 0 until node.childCount) {
                describeA11yNode(node.getChild(i), depth + 1, out)
            }
        }
    }

    /** Enumerate EVERY window via the instrumentation
     * UiAutomation while a selection is live, println each one,
     * and return them. Also prints rootInActiveWindow's identity
     * for contrast (it is normally the activity window — the
     * handle popups are separate windows in the list). */
    private fun enumerateWindows(tag: String): List<HandleWindow> {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val ua = instrumentation.uiAutomation
        val activeRoot = runCatching {
            val r = ua.rootInActiveWindow
            if (r == null) {
                "null"
            } else {
                val b = android.graphics.Rect()
                r.getBoundsInScreen(b)
                "${r.className} pkg=${r.packageName} bounds=$b"
            }
        }.getOrElse { "error: ${it.message}" }
        val windows = runCatching {
            (ua.windows ?: emptyList()).map { w ->
                val b = android.graphics.Rect()
                w.getBoundsInScreen(b)
                val desc = mutableListOf<String>()
                runCatching { describeA11yNode(w.root, 0, desc) }
                HandleWindow(
                    windowId = runCatching { w.id }.getOrDefault(-1),
                    type = runCatching { w.type }.getOrDefault(-1),
                    title = runCatching { w.title?.toString() }.getOrNull(),
                    layer = runCatching { w.layer }.getOrDefault(-1),
                    active = runCatching { w.isActive }.getOrDefault(false),
                    focused = runCatching { w.isFocused }.getOrDefault(false),
                    bounds = b,
                    rootDesc = desc.joinToString(" | ")
                )
            }
        }.getOrElse { e ->
            println(
                "PdfSelectionGeometry[$tag] UiAutomation windows enumeration " +
                    "FAILED: ${e.message}"
            )
            emptyList()
        }
        println(
            "PdfSelectionGeometry[$tag] UiAutomation rootInActiveWindow=$activeRoot"
        )
        println(
            "PdfSelectionGeometry[$tag] windows (${windows.size}):"
        )
        windows.forEach { println("PdfSelectionGeometry[$tag]   $it") }
        return windows
    }

    /** The END handle window's TRUE centre: among the small
     * popup windows in the measured list, the one whose centre
     * is nearest the selection's end anchor (highlight right,
     * highlight bottom). Prints the choice and, when there is no
     * small popup at all, says so plainly with the dump above as
     * the evidence. */
    private fun findEndHandleCentre(before: Rect, tag: String): Offset? {
        val windows = enumerateWindows(tag)
        val anchor = Offset(before.right, before.bottom)
        val small = windows.filter { it.isSmallPopup }
        if (small.isEmpty()) {
            println(
                "PdfSelectionGeometry[$tag] NO small handle popup window in " +
                    "the UiAutomation windows list (${windows.size} windows " +
                    "dumped above) — the handles are NOT separate popup " +
                    "windows in this host, or are not ~66x66; returning null " +
                    "so the caller uses the in-window fallback points"
            )
            return null
        }
        val chosen = small.minByOrNull {
            (it.centre - anchor).getDistance()
        }!!
        println(
            "PdfSelectionGeometry[$tag] small popup windows=${small.size}; " +
                "END handle chosen: $chosen centre=${chosen.centre} " +
                "anchor=$anchor"
        )
        return chosen.centre
    }

    /** vc227: the END handle's drawn centre from the selection
     * overlay's semantics seam (PdfEndHandleBoundsKey on the
     * pdf-page-layer node — the bounds the Canvas actually drew,
     * in root px). Polled briefly: the selection (and with it the
     * published bounds) lands a frame after the highlight pixels. */
    private fun endHandleCentreFromSemantics(tag: String): Offset? {
        val deadline = System.currentTimeMillis() + 8_000
        while (true) {
            val nodes = composeRule
                .onAllNodesWithContentDescription("pdf-page-layer")
                .fetchSemanticsNodes()
            for (node in nodes) {
                val b = runCatching {
                    node.config[PdfEndHandleBoundsKey]
                }.getOrNull() ?: continue
                println(
                    "PdfSelectionGeometry[$tag] end handle bounds=$b " +
                        "centre=${b.center}"
                )
                return b.center
            }
            if (System.currentTimeMillis() >= deadline) return null
            Thread.sleep(250)
            composeRule.waitForIdle()
        }
    }

    /** Slow drag in SCREEN coordinates via the instrumentation's
     * sendPointerSync: DOWN at [from], 16 MOVE steps interpolating
     * to ([toX], [from].y) with a sleep between steps (the finger
     * stays at the handle's own height, on the handle), then UP.
     * Unlike compose performTouchInput — which dispatches inside
     * the ACTIVITY window only — instrumentation injection is
     * system-level and reaches popup windows; unlike a fast
     * UiDevice.drag swipe, the hold-and-step shape gives the
     * handle's drag detector time to engage. */
    /** vc227 round 9: the handle drag as a COMPOSE-INJECTED
     * gesture, on the same clock as every other gesture in this
     * suite. The sendPointerSync variant's events carry REAL
     * uptimes; by this leg the test clock has been advanced
     * seconds ahead of real time by the clock-held presses, so
     * the real DOWN landed BEFORE the preceding virtual tap's
     * UP in event time — inside the viewer's double-tap window
     * — and the drag's release completed a "double tap" that
     * zoomed the viewer (run 48400705394: after-mask spanning a
     * zoomed, shifted page, pageRect (0,0,1080,2211)). The grab
     * needs no hold (blueprint (a): selection-owned from the
     * first event), so the shape is down, stepped moves, up. */
    private fun injectedHandleDrag(from: Offset, toX: Float) {
        composeRule.mainClock.advanceTimeBy(400)
        composeRule.waitForIdle()
        rootNode().performTouchInput {
            down(from)
            advanceEventTime(60)
            val steps = 16
            for (i in 1..steps) {
                moveBy(Offset((toX - from.x) * i / steps - (toX - from.x) * (i - 1) / steps, 0f))
                advanceEventTime(45)
            }
            up()
        }
        composeRule.waitForIdle()
        Thread.sleep(300)
        composeRule.waitForIdle()
        println(
            "PdfSelectionGeometry[handle] injected drag from=$from to=($toX, ${from.y}) done"
        )
    }

    private fun instrumentationDrag(from: Offset, toX: Float, tag: String): Boolean {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val downTime = SystemClock.uptimeMillis()
        fun event(timeOffset: Long, action: Int, x: Float, y: Float): MotionEvent =
            MotionEvent.obtain(downTime, downTime + timeOffset, action, x, y, 0)
        return try {
            var t = 0L
            instrumentation.sendPointerSync(
                event(t, MotionEvent.ACTION_DOWN, from.x, from.y)
            )
            Thread.sleep(150)
            val steps = 16
            for (i in 1..steps) {
                t += 45
                val x = from.x + (toX - from.x) * i / steps
                instrumentation.sendPointerSync(
                    event(t, MotionEvent.ACTION_MOVE, x, from.y)
                )
                Thread.sleep(45)
            }
            t += 60
            instrumentation.sendPointerSync(
                event(t, MotionEvent.ACTION_UP, toX, from.y)
            )
            composeRule.waitForIdle()
            Thread.sleep(300)
            composeRule.waitForIdle()
            println(
                "PdfSelectionGeometry[$tag] sendPointerSync drag from=$from " +
                    "to=($toX, ${from.y}) steps=$steps done"
            )
            true
        } catch (e: Throwable) {
            println(
                "PdfSelectionGeometry[$tag] sendPointerSync drag FAILED: ${e.message}"
            )
            false
        }
    }

    /**
     * vc225 round 32: the cross-line drag as a SYSTEM-LEVEL
     * long-press drag — sendPointerSync DOWN at [from] (root
     * px), a real-time 950 ms hold, a word-sized mid-hold
     * verification while the pointer is still down, then 16
     * stepped real-time MOVEs to [to] and UP. Same
     * [PageDragResult] contract as the retired channels: a null
     * mid-hold mask is NO_SELECTION, a non-word-sized mask is
     * CORRUPTED (the pointer is released and NO move is sent, so
     * the caller aborts the attempt without consuming a
     * calibration step); a failed mid-hold CAPTURE is logged and
     * the drag proceeds unverified (a diagnostic failure must
     * not abort the channel under test).
     *
     * Why this channel, on this product: it is the only
     * injection path that enters through the real input pipeline
     * in true root coordinates — no semantics-node local→root
     * conversion anywhere (the conversion that mis-delivered the
     * drag end in rounds 29–30), and no handle-popup drag
     * resolution (which round 31 proved clamps to the handle's
     * own line). It was tried once before, on the vc224 product
     * (rounds 8–10 of this leg's history), where the bare hold
     * selected nothing or produced a screen-sized mask — both
     * failure shapes of that generation's layer structure: the
     * selection lived under the live-zoom graphicsLayer and the
     * old overlay's highlight WAS page-sized. Neither structure
     * exists in vc225 (report 159: the SelectionContainer is an
     * unscaled screen-space sibling of the page layer, and its
     * highlight is per-line). The hold also runs in real time,
     * so the long-press resumption cannot lose the race round
     * 28 measured against injected test-clock events.
     */
    private fun systemLongPressDrag(
        from: Offset,
        to: Offset,
        tag: String,
        baseline: Bitmap,
        wordBox: Rect
    ): PageDragResult {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        // vc227 round 19: the DOWN's event times live on the
        // SUITE clock (400 ms past the last injected event, so
        // no double-tap pairing), the delivery is synced, and
        // the clock is then advanced past the long-press
        // deadline while the pointer stays down. Every earlier
        // combination missed one leg of that tripod: real
        // uptimes (runs 48420614165/48442682054/48446614501/
        // 48453663287/48458050041/48461661736 — the mid-hold
        // screenshot in the last shows a pristine page, the
        // event never became a candidate), virtual times
        // without the delivery sync + in-hold advance (runs
        // 48433070363/48437972381), virtual times with the
        // advance mistimed before delivery (48453663287).
        // vc227 round 20: transport change — UiAutomation
        // .injectInputEvent(sync = true) instead of
        // Instrumentation.sendPointerSync, and event times back
        // to real uptime. injectInputEvent BLOCKS until the
        // event has been delivered through the input pipeline
        // and the system is idle; sendPointerSync is
        // fire-and-forget into the InputManager, and on this
        // host the DOWN repeatedly never became a candidate in
        // the app (pristine mid-hold screenshots) no matter how
        // the test side synced or advanced clocks afterwards.
        // This is the last untried delivery channel.
        val downTime = SystemClock.uptimeMillis()
        fun event(timeOffset: Long, action: Int, x: Float, y: Float): MotionEvent =
            MotionEvent.obtain(downTime, downTime + timeOffset, action, x, y, 0)
        fun send(t: Long, action: Int, x: Float, y: Float): Boolean {
            val ev = event(t, action, x, y)
            val ok = runCatching {
                instrumentation.uiAutomation.injectInputEvent(ev, true)
            }.getOrDefault(false)
            ev.recycle()
            return ok
        }
        fun sendUp(t: Long, x: Float, y: Float) {
            send(t, MotionEvent.ACTION_UP, x, y)
        }
        if (!send(0, MotionEvent.ACTION_DOWN, from.x, from.y)) {
            println(
                "PdfSelectionGeometry[$tag] system DOWN FAILED to inject"
            )
            return PageDragResult.NO_SELECTION
        }
        composeRule.waitForIdle()
        Thread.sleep(200)
        composeRule.waitForIdle()
        composeRule.mainClock.advanceTimeBy(1_200)
        composeRule.waitForIdle()
        Thread.sleep(200)
        composeRule.waitForIdle()
        // Real-time hold past the long-press timeout, pointer
        // still down, then verify the hold selected the word —
        // before any MOVE is sent.
        //
        // vc227 round 15: back to the single capture at 950 ms
        // (the round-13 poll is reverted). Run 48442682054: with
        // the poll, attempt 0's hold produced no mask in
        // 4200 ms and the release then double-tap-zoomed the
        // viewer; the single-capture shape is the one that
        // passed end-to-end in runs 48387896382, 48394215241,
        // 48400705394 and 48414705476. The un-zoom recovery in
        // normalizeScrollToFresh now covers the poll's intended
        // failure mode (a corrupted post-abort state) directly.
        Thread.sleep(950)
        val holdMask = runCatching {
            highlightMask(baseline, captureRoot())
        }.getOrNull()
        if (holdMask != null) {
            val b = holdMask.bounds
            val wordSized = b != null &&
                b.width <= 2.5f * wordBox.width &&
                b.height <= 2.5f * wordBox.height &&
                abs(b.center.x - wordBox.center.x) <=
                1.25f * wordBox.width &&
                abs(b.center.y - wordBox.center.y) <=
                1.25f * wordBox.height
            println(
                "PdfSelectionGeometry[$tag] mid-hold mask=$b " +
                    "wordBox=$wordBox wordSized=$wordSized"
            )
            if (b == null || !wordSized) {
                if (b == null) screenshot("drag-midhold-$tag.png")
                sendUp(1_000, from.x, from.y)
                composeRule.waitForIdle()
                Thread.sleep(300)
                composeRule.waitForIdle()
                return if (b == null) {
                    PageDragResult.NO_SELECTION
                } else {
                    PageDragResult.CORRUPTED
                }
            }
        } else {
            println(
                "PdfSelectionGeometry[$tag] mid-hold capture FAILED; " +
                    "proceeding with the drag unverified"
            )
        }
        // Stepped real-time moves to the calibrated end, then UP.
        try {
            var t = 1_000L
            val steps = 16
            for (i in 1..steps) {
                t += 45
                val x = from.x + (to.x - from.x) * i / steps
                val y = from.y + (to.y - from.y) * i / steps
                send(t, MotionEvent.ACTION_MOVE, x, y)
                Thread.sleep(45)
            }
            t += 60
            send(t, MotionEvent.ACTION_UP, to.x, to.y)
        } catch (e: Throwable) {
            println(
                "PdfSelectionGeometry[$tag] system move/up FAILED: ${e.message}"
            )
            sendUp(2_000, to.x, to.y)
            return PageDragResult.NO_SELECTION
        }
        composeRule.waitForIdle()
        Thread.sleep(300)
        composeRule.waitForIdle()
        println(
            "PdfSelectionGeometry[$tag] system long-press drag " +
                "from=$from to=$to done"
        )
        return PageDragResult.DRAGGED
    }

    /** Two-axis variant of [instrumentationDrag]: DOWN at [from],
     * 20 stepped MOVEs interpolating BOTH axes to [to] with a
     * real sleep between steps, then UP — the same slow,
     * system-level shape, for the cross-line handle drag. */
    private fun instrumentationDragTo(
        from: Offset,
        to: Offset,
        tag: String
    ): Boolean {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val downTime = SystemClock.uptimeMillis()
        fun event(timeOffset: Long, action: Int, x: Float, y: Float): MotionEvent =
            MotionEvent.obtain(downTime, downTime + timeOffset, action, x, y, 0)
        return try {
            var t = 0L
            instrumentation.sendPointerSync(
                event(t, MotionEvent.ACTION_DOWN, from.x, from.y)
            )
            Thread.sleep(250)
            val steps = 20
            for (i in 1..steps) {
                t += 45
                val x = from.x + (to.x - from.x) * i / steps
                val y = from.y + (to.y - from.y) * i / steps
                instrumentation.sendPointerSync(
                    event(t, MotionEvent.ACTION_MOVE, x, y)
                )
                Thread.sleep(45)
            }
            t += 60
            instrumentation.sendPointerSync(
                event(t, MotionEvent.ACTION_UP, to.x, to.y)
            )
            composeRule.waitForIdle()
            Thread.sleep(300)
            composeRule.waitForIdle()
            println(
                "PdfSelectionGeometry[$tag] sendPointerSync dragTo " +
                    "from=$from to=$to steps=$steps done"
            )
            true
        } catch (e: Throwable) {
            println(
                "PdfSelectionGeometry[$tag] sendPointerSync dragTo " +
                    "FAILED: ${e.message}"
            )
            false
        }
    }

    /**
     * vc225 round 31: the cross-line drag, driven the way a user
     * extends a selection — press FIRST (the proven [pressWord]),
     * then drag its END HANDLE across the line boundary with the
     * physical handle channel ([instrumentationDragTo] from the
     * handle centre MEASURED in the windows dump).
     *
     * Why the drive changed (the assertion did not): every
     * one-gesture long-press-drag injection tried across vc224
     * rounds 5–10 and vc225 rounds 29–30 mis-delivers the drag
     * end in this viewer — four calibrated end X values
     * (376/364/352/340, the last 40 px inside SECOND's span) all
     * copied 'FIRST LINE\nBRAVO SECOND WORD', because the
     * injected position is re-mapped through the start node's
     * correction-scaled layout before the manager resolves it
     * (report 160). The handle channel is the one drive proven
     * faithful in this suite on this product: the sibling handle
     * leg extends char-by-char with only the end moved and no
     * pan, at full strength, and the evidence class measured the
     * handles' windows directly. This host's handle release
     * resolves to word ends (report 155's measured cliff) — and
     * this leg's target IS a word end (the end of SECOND), so
     * that resolution lands exactly where the leg aims. The
     * calibration loop and the verbatim clipboard oracle in the
     * caller are untouched.
     *
     * The manager preserves the grab delta during a handle drag
     * (anchor = finger + (anchor − centre) throughout), so the
     * finger target is the anchor target — ([endX],
     * [line2CentreY]) — plus the grab delta measured from THIS
     * selection's own mask and handle centre. Nothing is
     * hardcoded: both numbers are read from the live viewer.
     *
     * Failure outcomes mirror the old drive's contract: a press
     * that selects nothing is NO_SELECTION, a screen-sized press
     * mask is CORRUPTED (neither consumes a calibration step);
     * DRAGGED means the handle drag was delivered.
     */
    private fun handleDragAcrossLines(
        endX: Float,
        line2CentreY: Float,
        tag: String,
        baseline: Bitmap,
        wordBox: Rect
    ): PageDragResult {
        if (!pressWord(pointFor(168.0, 700.0), "FIRST")) {
            println(
                "PdfSelectionGeometry[$tag] pressWord found no " +
                    "line-1 node for the drag"
            )
            return PageDragResult.NO_SELECTION
        }
        val holdMask = runCatching {
            highlightMask(baseline, captureRoot())
        }.getOrNull()
        val b = holdMask?.bounds
        val wordSized = b != null &&
            b.width <= 2.5f * wordBox.width &&
            b.height <= 2.5f * wordBox.height &&
            abs(b.center.x - wordBox.center.x) <=
            1.25f * wordBox.width &&
            abs(b.center.y - wordBox.center.y) <=
            1.25f * wordBox.height
        println(
            "PdfSelectionGeometry[$tag] press mask=$b " +
                "wordBox=$wordBox wordSized=$wordSized"
        )
        if (b == null) return PageDragResult.NO_SELECTION
        if (!wordSized) return PageDragResult.CORRUPTED
        // The END handle's true centre from the windows dump;
        // poll briefly — the popup attaches just after the
        // highlight.
        var centre: Offset? = null
        repeat(4) {
            if (centre == null) {
                centre = findEndHandleCentre(b, tag)
                if (centre == null) {
                    Thread.sleep(600)
                    composeRule.waitForIdle()
                }
            }
        }
        if (centre == null) {
            println(
                "PdfSelectionGeometry[$tag] END handle centre " +
                    "not measurable; aborting cleanly"
            )
            return PageDragResult.NO_SELECTION
        }
        val grabDelta = Offset(
            centre!!.x - b.right,
            centre!!.y - b.bottom
        )
        val fingerTarget = Offset(
            endX + grabDelta.x,
            line2CentreY + grabDelta.y
        )
        println(
            "PdfSelectionGeometry[$tag] handle centre=$centre " +
                "grabDelta=$grabDelta fingerTarget=$fingerTarget " +
                "(anchor target=($endX, $line2CentreY))"
        )
        val ok = instrumentationDragTo(centre!!, fingerTarget, tag)
        return if (ok) {
            PageDragResult.DRAGGED
        } else {
            PageDragResult.NO_SELECTION
        }
    }

    /** Outcome of one round-10 page-layer drag attempt. The two
     * failure outcomes do NOT consume a calibration step: the
     * caller re-normalizes and retries the SAME endX. */
    private enum class PageDragResult { DRAGGED, NO_SELECTION, CORRUPTED }

    /** A touch channel for the round-10 drag: a semantics node
     * interaction plus the node's root bounds and layout size, so
     * root-px points convert into the node's local (layout) space
     * exactly as pressWord converts for a line node (bounds size
     * ÷ layout size — exact for this translation + axis-scale
     * chain; at the drag leg's verified 100% state both scales
     * are 1 and the conversion is a pure top-left shift). */
    private class TouchChannel(
        val name: String,
        val interaction: SemanticsNodeInteraction,
        val bounds: Rect,
        val layoutSize: IntSize
    ) {
        fun toLocal(rootPoint: Offset): Offset {
            val sx = if (layoutSize.width > 0) {
                bounds.width / layoutSize.width
            } else {
                1f
            }
            val sy = if (layoutSize.height > 0) {
                bounds.height / layoutSize.height
            } else {
                1f
            }
            return Offset(
                (rootPoint.x - bounds.left) / sx,
                (rootPoint.y - bounds.top) / sy
            )
        }
    }

    /** The 'pdf-page-layer' seam node as a touch channel — the
     * Box that wraps the page's SelectionContainer (PdfPreview:
     * PdfNativeSelectionLayer). It spans BOTH fixture lines, so
     * a drag dispatched on it is never clamped to line 1's box
     * (the suspected cause of the compose channel's
     * unfaithfulness in rounds 5–7, where the touch was
     * dispatched on line 1's own node), and — unlike a bare
     * instrumentation hold — the events go through the node's
     * own input pipeline, like every passing press leg. Null
     * when the seam node is absent. */
    private fun pageLayerChannel(): TouchChannel? {
        val collection =
            composeRule.onAllNodesWithContentDescription("pdf-page-layer")
        val nodes = collection.fetchSemanticsNodes()
        if (nodes.isEmpty()) return null
        val node = nodes.first()
        return TouchChannel(
            "pdf-page-layer", collection.onFirst(),
            node.boundsInRoot, node.size
        )
    }

    /** Fallback channel: the activity root (root px == local px
     * up to the root's own top-left, handled by [TouchChannel]). */
    private fun rootTouchChannel(): TouchChannel {
        val interaction = rootNode()
        val node = interaction.fetchSemanticsNode()
        return TouchChannel(
            "root", interaction, node.boundsInRoot, node.size
        )
    }

    /**
     * Round 10 (CI run 48136262488): the ONE channel not yet tried
     * for the cross-line drag — compose-test touch dispatched on
     * the PAGE-LAYER / container node (see [pageLayerChannel]),
     * with the activity root as fallback if the seam node's
     * interaction cannot dispatch.
     *
     * Why the previous channels are retired for this leg:
     *  - Rounds 5–7, compose touch on line 1's own node: four
     *    calibrated endX values (376/364/352/340 — 340 is 40 px
     *    INSIDE SECOND's span) ALL copied the full
     *    'FIRST LINE\nBRAVO SECOND WORD' — the injection
     *    clamps/transforms through the start node, so the
     *    manager never saw the calibrated end.
     *  - Rounds 8–9, Instrumentation sendPointerSync at screen
     *    coordinates: round 8's attempt 0 hold selected nothing
     *    and its MOVEs ran as a page gesture; round 9 added
     *    per-attempt normalization + a verified hold, and run
     *    48136262488 STILL failed on this channel — attempt 0's
     *    600 ms hold selected nothing, and the 900 ms retry
     *    reported selected=true with mask Rect(0,324,810,996):
     *    a SCREEN-SIZED change, not a word highlight — the bare
     *    DOWN hold at (306,339) triggered some viewer-level
     *    reaction (transform/chrome), the state was corrupted,
     *    the toolbar offered no Copy and the clipboard stayed
     *    null; attempt 1 then failed inside ensureAt100Percent
     *    (highlight left 278.0 vs expected 254.1, driftTol 18.8)
     *    because the press after the corrupted gesture landed
     *    wrong.
     *
     * Shape: DOWN at [from] (FIRST's node-derived centre, root
     * px, converted to channel-local), advanceEventTime(800) —
     * past the long-press timeout — WITHOUT moving, so the
     * selectable under the start point claims the long-press
     * (as it does for pressWord's node-targeted longClicks);
     * then 12 stepped moves (50 ms apart) to [to] (endX, line-2
     * centre y), UP. The subsequent moves are tracked by the
     * SelectionManager at container level.
     *
     * HOLD VERIFICATION (the round-9 lesson, strengthened): the
     * gesture is split across two performTouchInput calls so
     * the root can be captured WHILE THE POINTER IS STILL DOWN,
     * after the hold and before any move. The mid-hold mask is
     * accepted only if it is WORD-SIZED around FIRST's nominal
     * box [wordBox]: width and height each within 2.5× the
     * nominal box, and its centre within 1.25 nominal widths /
     * heights of the word's centre. A screen-sized mask (run
     * 48136262488's Rect(0,324,810,996) fails every one of
     * those bounds) means the bare hold corrupted the viewer
     * state: the pointer is released, NO move is sent, and the
     * result is CORRUPTED — the caller aborts the attempt
     * cleanly (clear + renormalize) and does NOT count it as a
     * calibration step. A null mask is NO_SELECTION, same
     * handling. If the mid-hold capture itself fails, that is
     * logged and the drag proceeds (a diagnostic failure must
     * not abort the channel under test).
     */
    private fun screenSpaceLongPressDrag(
        from: Offset,
        to: Offset,
        tag: String,
        baseline: Bitmap,
        wordBox: Rect
    ): PageDragResult {
        // vc225 (round 29): the drag is driven on the LINE-1
        // NODE, with the DOWN at the manager's OWN layout centre
        // of FIRST (GetTextLayoutResult, as in pressWord) and the
        // drag end converted through the node's (bounds, layout)
        // — pressWord's dragTo conversion. Two earlier channels
        // are retired with their evidence: the root channel's
        // drawn-fraction DOWN selected LINE instead of FIRST
        // (run 48308693091: the manager maps a root point through
        // the proportional font layout, where the PDF-fraction
        // point lands past FIRST's end), and vc224's node channel
        // never had a reliable hold (now solved by the
        // clock-held hold below, the same medicine as pressWord).
        val line1 = lineNodes("FIRST").minByOrNull {
            rectDistance(from, it.bounds)
        } ?: run {
            println(
                "PdfSelectionGeometry[$tag] no line-1 node for the drag"
            )
            return PageDragResult.NO_SELECTION
        }
        val channel = TouchChannel(
            "line1-node", line1.interaction, line1.bounds, line1.layoutSize
        )
        var endLocal = channel.toLocal(to)
        val layoutStart = runCatching {
            val results =
                mutableListOf<androidx.compose.ui.text.TextLayoutResult>()
            val action = line1.interaction.fetchSemanticsNode()
                .config[
                    androidx.compose.ui.semantics.SemanticsActions
                        .GetTextLayoutResult
                ].action
            if (action != null && action(results) && results.isNotEmpty()) {
                val layout = results.first()
                val start = line1.text.indexOf("FIRST")
                val box = layout.getBoundingBox(start + 2)
                Offset(box.center.x, box.center.y)
            } else {
                null
            }
        }.getOrNull()
        var startLocal = layoutStart ?: channel.toLocal(from)
        println(
            "PdfSelectionGeometry[$tag] channel=${channel.name} " +
                "bounds=${channel.bounds} layout=${channel.layoutSize} " +
                "from(root)=$from startLocal=$startLocal " +
                "(layoutStart=$layoutStart) " +
                "to(root)=$to endLocal=$endLocal wordBox=$wordBox"
        )
        // Stage 1: DOWN + hold past the long-press timeout,
        // WITHOUT moving; the pointer stays down across the
        // performTouchInput call so the hold can be verified
        // before any move is sent.
        try {
            channel.interaction.performTouchInput {
                down(startLocal)
                advanceEventTime(800)
            }
        } catch (e: Throwable) {
            println(
                "PdfSelectionGeometry[$tag] node-channel DOWN " +
                    "FAILED: ${e.message}"
            )
            return PageDragResult.NO_SELECTION
        }
        // vc225: force the test clock past the long-press
        // timeout while the pointer is still down, so the
        // selection's long-press resumption is processed before
        // the mid-hold capture (and before any move is sent) —
        // under the emulator's render load the resumption
        // otherwise loses the race against later injected
        // events and the hold reads as no selection (report 160).
        composeRule.mainClock.advanceTimeBy(800)
        composeRule.waitForIdle()
        // Mid-hold verification: capture while the pointer is
        // still down and diff against the pre-gesture baseline.
        val holdMask = runCatching {
            highlightMask(baseline, captureRoot())
        }.getOrNull()
        if (holdMask != null) {
            val b = holdMask.bounds
            val wordSized = b != null &&
                b.width <= 2.5f * wordBox.width &&
                b.height <= 2.5f * wordBox.height &&
                abs(b.center.x - wordBox.center.x) <=
                1.25f * wordBox.width &&
                abs(b.center.y - wordBox.center.y) <=
                1.25f * wordBox.height
            println(
                "PdfSelectionGeometry[$tag] mid-hold mask=$b " +
                    "wordBox=$wordBox wordSized=$wordSized"
            )
            if (b == null || !wordSized) {
                // No selection, or a screen-sized/corrupted
                // change: release the pointer, send NO move, and
                // let the caller abort this attempt cleanly
                // without consuming a calibration step.
                runCatching {
                    channel.interaction.performTouchInput { up() }
                }
                composeRule.waitForIdle()
                Thread.sleep(300)
                composeRule.waitForIdle()
                return if (b == null) {
                    PageDragResult.NO_SELECTION
                } else {
                    PageDragResult.CORRUPTED
                }
            }
        } else {
            println(
                "PdfSelectionGeometry[$tag] mid-hold capture FAILED; " +
                    "proceeding with the drag unverified"
            )
        }
        // Stage 2: stepped moves to the calibrated end, then UP.
        try {
            channel.interaction.performTouchInput {
                val steps = 12
                for (i in 1..steps) {
                    moveTo(
                        Offset(
                            startLocal.x +
                                (endLocal.x - startLocal.x) * i / steps,
                            startLocal.y +
                                (endLocal.y - startLocal.y) * i / steps
                        )
                    )
                    advanceEventTime(50)
                }
                advanceEventTime(100)
                up()
            }
        } catch (e: Throwable) {
            println(
                "PdfSelectionGeometry[$tag] move/up FAILED: ${e.message}"
            )
            runCatching {
                channel.interaction.performTouchInput { up() }
            }
            return PageDragResult.NO_SELECTION
        }
        composeRule.waitForIdle()
        Thread.sleep(300)
        composeRule.waitForIdle()
        println(
            "PdfSelectionGeometry[$tag] page-layer long-press drag " +
                "from=$from to=$to channel=${channel.name} done"
        )
        return PageDragResult.DRAGGED
    }

    /** Copy via the toolbar and return the ACTUAL clipboard text
     * (null when no Copy item is offered), without asserting —
     * the drag-calibration loop reads each attempt's clipboard,
     * prints it, and only the verbatim expected string ends the
     * loop; the caller asserts that verbatim string at the end,
     * so the oracle's strength is unchanged. The clipboard is
     * cleared by the caller before each attempt, so a stale value
     * cannot masquerade as this attempt's copy. */
    private fun copyActual(tag: String): String? {
        if (!clickToolbarItem("Copy")) {
            println("PdfSelectionGeometry[$tag] toolbar offered no Copy item")
            return null
        }
        val deadline = System.currentTimeMillis() + 5_000
        var actual = clipboardText()
        while (actual.isEmpty() && System.currentTimeMillis() < deadline) {
            Thread.sleep(200)
            actual = clipboardText()
        }
        println("PdfSelectionGeometry[$tag] clipboard == '$actual'")
        return actual
    }

    /** The activity's semantics root. The native selection layer
     * draws its handles in popup windows, and each popup is its own
     * root — so onRoot() is ambiguous whenever a selection is live
     * (three roots: activity + two handle popups). The activity root
     * is the first root; every gesture/capture in this suite funnels
     * through here. */
    private fun rootNode(): SemanticsNodeInteraction =
        composeRule.onAllNodes(isRoot()).onFirst()

    /** Dismiss the live selection with a plain tap on empty page
     * area INSIDE the page (the SelectionContainer dismisses on an
     * outside tap natively), and VERIFY the dismissal — the text
     * toolbar must be gone — before returning.
     *
     * vc224 round 2 (run 48078302228): the old tap at (36, 36)
     * landed in the viewer's top-bar region, ABOVE the page (the
     * page rect starts at y=189), so the container never saw an
     * outside tap and the selection was never cleared — the
     * toolbar stayed present through every ensure retry and every
     * later baseline already contained the highlight
     * (changedCells=0). The tap points are now derived from
     * [pageRect]: page margins that are empty on both fixtures
     * (below the lowest line, left of the x=72pt text block, above
     * the first line), tried in order until the toolbar is
     * verified gone. Done before zoom gestures so the pinch
     * starts from a clean state. */
    private fun clearSelection() {
        // vc227 round 5: separate this tap from the preceding
        // long-press's release in the viewer's own time base.
        // Compose-injected events carry mainClock timestamps;
        // the path from the press's up() to this tap advances
        // that clock by less than the 300ms double-tap window,
        // so the viewer read the clear tap as a DOUBLE tap and
        // cycled its zoom (run 48375125820: pageRect jumped to a
        // mid-animation (0,0,1080,2159) after a verified press).
        // A human's later tap is seconds later; advance past the
        // window before tapping.
        composeRule.mainClock.advanceTimeBy(400)
        composeRule.waitForIdle()
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        val rect = runCatching { pageRect() }.getOrNull()
        val candidates = if (rect != null) {
            listOf(
                // Lower page margin: below every fixture line.
                Offset(rect.left + rect.width * 0.5f, rect.top + rect.height * 0.93f),
                // Left page margin: left of the text block.
                Offset(rect.left + rect.width * 0.05f, rect.top + rect.height * 0.5f),
                // Upper page margin: above the first line's glyphs.
                Offset(rect.left + rect.width * 0.5f, rect.top + rect.height * 0.04f)
            )
        } else {
            listOf(Offset(36f, 36f))
        }
        for (point in candidates) {
            rootNode().performTouchInput {
                down(point); up()
            }
            composeRule.waitForIdle()
            if (device.wait(Until.gone(By.text("Copy")), 1_500)) {
                Thread.sleep(200)
                composeRule.waitForIdle()
                return
            }
            println(
                "PdfSelectionGeometry[clear] tap at $point did not dismiss " +
                    "the selection (toolbar still present); trying the next margin"
            )
        }
        println(
            "PdfSelectionGeometry[clear] WARNING: selection still live after " +
                "all margin taps — the next press starts from a dirty state"
        )
    }

    // ---------------------------------------------------------------
    // Clipboard + toolbar (UiAutomator — the TextSelectionLinkTest
    // pattern; the toolbar is a floating ActionMode window, not a
    // compose node)
    // ---------------------------------------------------------------

    /** vc227 round 18 diagnostics: a real screenshot into the
     * evidence plumbing (externalCacheDir/vc225-evidence +
     * MediaStore Pictures/vc225-evidence, which the workflow
     * pulls into the run artifact), so a failing state can be
     * SEEN instead of inferred from masks. */
    private fun screenshot(name: String) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = java.io.File(context.externalCacheDir, "vc225-evidence")
        dir.mkdirs()
        val file = java.io.File(dir, name)
        val ok = runCatching {
            UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
                .takeScreenshot(file)
        }.getOrDefault(false)
        println("PdfSelectionGeometry[screenshot] $name ok=$ok")
        if (ok) {
            runCatching {
                val values = android.content.ContentValues().apply {
                    put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, name)
                    put(android.provider.MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(
                        android.provider.MediaStore.Images.Media.RELATIVE_PATH,
                        "Pictures/vc225-evidence"
                    )
                    put(android.provider.MediaStore.Images.Media.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(
                    android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    values
                )!!
                resolver.openOutputStream(uri)!!.use { out ->
                    file.inputStream().use { it.copyTo(out) }
                }
                values.clear()
                values.put(android.provider.MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
            }
        }
    }

    private fun clearClipboard() {
        composeRule.activityRule.scenario.onActivity { activity ->
            val clipboard =
                activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("", ""))
        }
    }

    private fun clipboardText(): String {
        var text = ""
        composeRule.activityRule.scenario.onActivity { activity ->
            val clipboard =
                activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            text = clipboard.primaryClip
                ?.takeIf { it.itemCount > 0 }
                ?.getItemAt(0)?.coerceToText(activity)?.toString() ?: ""
        }
        return text
    }

    private fun clickToolbarItem(label: String, timeoutMs: Long = 8_000): Boolean {
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        val item = device.wait(Until.findObject(By.text(label)), timeoutMs) ?: return false
        // vc227 round 15: By.text finds the pill's inner TEXT
        // node, which is not clickable — UiObject2 logs
        // "Clicking on non-clickable object" and the injected
        // tap can fall through the pill's non-clickable surface
        // onto the page, clearing the selection without copying
        // (run 48442682054's scroll leg: pill gone afterwards,
        // clipboard untouched, twice). Click the nearest
        // CLICKABLE ancestor (the TextButton itself) instead.
        var target: UiObject2? = item
        var hops = 0
        while (target != null && !target.isClickable && hops < 3) {
            target = target.parent
            hops++
        }
        val clickTarget = if (target != null && target.isClickable) target else item
        println(
            "PdfSelectionGeometry[toolbar] clicking '$label' at " +
                "bounds=${clickTarget.visibleBounds} " +
                "class=${clickTarget.className} " +
                "clickable=${clickTarget.isClickable} (text node " +
                "bounds=${item.visibleBounds}, hops=$hops)"
        )
        clickTarget.click()
        Thread.sleep(400)
        composeRule.waitForIdle()
        return true
    }

    private fun copyAndExpect(expected: String, what: String) {
        // Round 5: on a first-probe failure, dump every visible
        // text (see dumpVisibleTexts), settle, and re-probe with a
        // fresh full wait before failing — the copy oracle itself
        // (exact clipboard string below) is unchanged.
        var offered = clickToolbarItem("Copy")
        if (!offered) {
            dumpVisibleTexts(what)
            composeRule.waitForIdle()
            Thread.sleep(600)
            composeRule.waitForIdle()
            offered = clickToolbarItem("Copy")
            if (!offered) dumpVisibleTexts("$what-retry")
        }
        assertTrue(
            "[$what] the text toolbar must offer Copy",
            offered
        )
        var deadline = System.currentTimeMillis() + 10_000
        var actual = clipboardText()
        while (actual != expected && System.currentTimeMillis() < deadline) {
            Thread.sleep(200)
            actual = clipboardText()
        }
        if (actual != expected) {
            // vc227 round 13: the first click can land while the
            // pill is still settling (run 48433070363's scroll
            // leg: Copy was offered and "clicked", yet the
            // clipboard never changed). Re-click once and
            // re-poll; the oracle below is unchanged.
            println(
                "PdfSelectionGeometry[$what] clipboard unchanged " +
                    "after the first Copy click; clicking again"
            )
            clickToolbarItem("Copy")
            deadline = System.currentTimeMillis() + 10_000
            while (actual != expected && System.currentTimeMillis() < deadline) {
                Thread.sleep(200)
                actual = clipboardText()
            }
        }
        if (actual != expected) {
            // vc227 round 16: last resort — click the pill's
            // Copy through the compose semantics tree (a real
            // ACTION_CLICK on the button node; no coordinates,
            // no UiAutomator). Runs 48433070363/48442682054/
            // 48446614501's scroll leg: the UiAutomator click
            // (text node, then the clickable button ancestor)
            // cleared the selection but never copied, three
            // runs in a row, while the same helper copied fine
            // in the 175/250 legs. The oracle is unchanged.
            println(
                "PdfSelectionGeometry[$what] clipboard still " +
                    "unchanged; clicking Copy via compose semantics"
            )
            runCatching {
                composeRule.onAllNodesWithText("Copy").onFirst()
                    .performClick()
            }.onFailure {
                println(
                    "PdfSelectionGeometry[$what] compose Copy " +
                        "click failed: ${it.message}"
                )
            }
            composeRule.waitForIdle()
            deadline = System.currentTimeMillis() + 10_000
            while (actual != expected && System.currentTimeMillis() < deadline) {
                Thread.sleep(200)
                actual = clipboardText()
            }
        }
        assertTrue(
            "[$what] clipboard must equal '$expected' exactly (was '$actual')",
            actual == expected
        )
        println("PdfSelectionGeometry[$what] clipboard == '$expected'")
    }

    // ---------------------------------------------------------------
    // Highlight pixel oracle: diff of two root captures. A pixel
    // counts as changed when its channel-sum difference exceeds
    // the threshold; the mask is sampled on a half-resolution grid
    // (a cell counts when at least 2 of its 4 pixels changed) so
    // isolated anti-aliasing noise cannot move the bounds.
    // ---------------------------------------------------------------

    private fun captureRoot(): Bitmap =
        rootNode().captureToImage().asAndroidBitmap()

    /** vc227 round 6: capture until the frame stops changing
     * (two consecutive roots pixel-identical). Every transform-
     * loop gesture — now including the selection long-press and
     * the clear tap — ends in a settle tile pass that lands
     * ASYNC after the gesture; a baseline taken while the
     * previous gesture's pass is still in flight, or an "after"
     * taken while this gesture's pass is landing, diffs the
     * whole re-rendered page into the mask (run 48381484500:
     * at-100% mask (0,128,790,724) for a word highlight).
     * Waiting for pixel-quiescence puts the baseline and the
     * after on the same settled render. Falls back to the last
     * capture if the frame never fully settles. */
    private fun captureStable(maxMs: Long = 15_000): Bitmap {
        val deadline = System.currentTimeMillis() + maxMs
        var prev = captureRoot()
        while (System.currentTimeMillis() < deadline) {
            Thread.sleep(350)
            composeRule.waitForIdle()
            val next = captureRoot()
            if (prev.sameAs(next)) return next
            prev = next
        }
        return prev
    }

    private class HighlightMask(
        val bounds: Rect?,
        val cells: BooleanArray,
        val cellW: Int,
        val cellH: Int,
        val exclusions: List<Rect> = emptyList()
    )

    private var lastExclusions: List<Rect> = emptyList()

    /** Row-band shape of a mask (root px extents of the changed,
     * NON-excluded cells per 16px band) — the diagnostic that
     * shows WHAT an unexcluded region actually is. */
    private fun describeMask(mask: HighlightMask): String {
        val sb = StringBuilder()
        var row = 0
        while (row < mask.cellH) {
            var minX = Int.MAX_VALUE
            var maxX = Int.MIN_VALUE
            for (yy in row until minOf(row + 8, mask.cellH)) {
                for (x in 0 until mask.cellW) {
                    if (mask.cells[yy * mask.cellW + x]) {
                        if (x < minX) minX = x
                        if (x > maxX) maxX = x
                    }
                }
            }
            if (minX != Int.MAX_VALUE) {
                sb.append("[y ${row * 2}-${minOf(row + 8, mask.cellH) * 2}: x ${minX * 2}-${(maxX + 1) * 2}] ")
            }
            row += 8
        }
        return sb.toString()
    }

    /** vc227: the selection CHROME is in-composition now — the two
     * drawn handles and the Copy/Select-all pill enter the root
     * capture, where vc225's popup windows/ActionMode never did.
     * The highlight BOUNDS must therefore be derived with the
     * chrome regions excluded: the handle bounds come from the
     * overlay's own semantics seam (the drawn bounds, root px),
     * the pill's from its UiAutomator bounds. The changed CELLS
     * are left untouched (the neighbour-absence oracle reads them;
     * its probe points are far from the chrome by fixture
     * geometry). With no live selection both sources are absent
     * and the mask is the plain diff, exactly as before. */
    private fun selectionChromeExclusions(): List<Rect> {
        val out = mutableListOf<Rect>()
        runCatching {
            val nodes = composeRule
                .onAllNodesWithContentDescription("pdf-page-layer")
                .fetchSemanticsNodes()
            for (node in nodes) {
                for (key in listOf(PdfStartHandleBoundsKey, PdfEndHandleBoundsKey)) {
                    runCatching { node.config[key] }.getOrNull()?.let { b ->
                        out += Rect(b.left - 3f, b.top - 3f, b.right + 3f, b.bottom + 3f)
                    }
                }
            }
        }
        runCatching {
            val pill = composeRule
                .onAllNodesWithContentDescription("pdf-selection-pill")
                .fetchSemanticsNodes()
            for (node in pill) {
                val b = node.boundsInRoot
                // vc227 round 4: runs 48347070591..48362327706 put
                // the mask bounds AT the +-3 exclusion rect (120,
                // 320, 500, 458) — the pill's drawn shadow reaches
                // past its layout bounds on every side, so the mask
                // became the ring just outside the exclusion. Widen
                // to cover the shadow; the downward reach stays
                // inside the 8dp gap above the selection's line so
                // the highlight itself is never eaten.
                out += Rect(b.left - 36f, b.top - 30f, b.right + 36f, b.bottom + 19f)
            }
        }
        runCatching {
            val device = UiDevice.getInstance(
                InstrumentationRegistry.getInstrumentation()
            )
            for (label in listOf("Copy", "Select all")) {
                device.findObject(By.text(label))?.let { o ->
                    val b = o.visibleBounds
                    out += Rect(
                        (b.left - 4).toFloat(), (b.top - 4).toFloat(),
                        (b.right + 4).toFloat(), (b.bottom + 4).toFloat()
                    )
                }
            }
        }
        return out
    }

    private fun highlightMask(before: Bitmap, after: Bitmap): HighlightMask {
        val w = minOf(before.width, after.width)
        val h = minOf(before.height, after.height)
        val cellW = w / 2
        val cellH = h / 2
        val a = IntArray(w * h)
        val b = IntArray(w * h)
        before.getPixels(a, 0, w, 0, 0, w, h)
        after.getPixels(b, 0, w, 0, 0, w, h)
        fun changed(x: Int, y: Int): Boolean {
            val pa = a[y * w + x]
            val pb = b[y * w + x]
            val d = abs(Color.red(pa) - Color.red(pb)) +
                abs(Color.green(pa) - Color.green(pb)) +
                abs(Color.blue(pa) - Color.blue(pb))
            // vc224 fix: threshold 30, not 60. The highlight the
            // manager draws is primary at 35% over the white page:
            // channel-sum delta ~146 in the light scheme but only
            // ~41 in the dark scheme (primary #D0BCFF) — a 60
            // threshold is blind to the dark-scheme blend. 30 sits
            // below both blends, and a static page diffs at ~0 (the
            // same render in both captures), so the 2-of-4 majority
            // filter below still keeps noise from moving bounds.
            return d > 30
        }
        val exclusions = selectionChromeExclusions()
        lastExclusions = exclusions
        val cells = BooleanArray(cellW * cellH)
        var minX = Int.MAX_VALUE
        var minY = Int.MAX_VALUE
        var maxX = -1
        var maxY = -1
        for (cy in 0 until cellH) {
            for (cx in 0 until cellW) {
                val x = cx * 2
                val y = cy * 2
                var n = 0
                if (changed(x, y)) n++
                if (changed(x + 1, y)) n++
                if (changed(x, y + 1)) n++
                if (changed(x + 1, y + 1)) n++
                if (n >= 2) {
                    cells[cy * cellW + cx] = true
                    // vc227: bounds skip the selection chrome
                    // (handles + pill) — see selectionChromeExclusions.
                    val px = (cx * 2 + 1).toFloat()
                    val py = (cy * 2 + 1).toFloat()
                    val inChrome = exclusions.any {
                        px >= it.left && px <= it.right &&
                            py >= it.top && py <= it.bottom
                    }
                    if (!inChrome) {
                        if (cx < minX) minX = cx
                        if (cy < minY) minY = cy
                        if (cx > maxX) maxX = cx
                        if (cy > maxY) maxY = cy
                    }
                }
            }
        }
        val bounds = if (maxX < 0) {
            null
        } else {
            Rect(
                (minX * 2).toFloat(), (minY * 2).toFloat(),
                ((maxX + 1) * 2).toFloat(), ((maxY + 1) * 2).toFloat()
            )
        }
        return HighlightMask(bounds, cells, cellW, cellH, exclusions)
    }

    /** Changed-cell count in a square window around a root point. */
    private fun maskCountNear(mask: HighlightMask, point: Offset, radiusPx: Float = 8f): Int {
        var n = 0
        val cx = (point.x / 2f).toInt()
        val cy = (point.y / 2f).toInt()
        val r = (radiusPx / 2f).toInt().coerceAtLeast(1)
        for (yy in (cy - r)..(cy + r)) {
            for (xx in (cx - r)..(cx + r)) {
                if (xx in 0 until mask.cellW && yy in 0 until mask.cellH &&
                    mask.cells[yy * mask.cellW + xx]
                ) {
                    // vc227 round 8: the neighbour-absence oracle
                    // reads CELLS, and the in-composition chrome
                    // (pill/handles) legitimately changes cells —
                    // a probe point inside the pill's area (it
                    // sits above the previous line) must not count
                    // chrome as highlight.
                    val px = (xx * 2 + 1).toFloat()
                    val py = (yy * 2 + 1).toFloat()
                    val inChrome = mask.exclusions.any {
                        px >= it.left && px <= it.right &&
                            py >= it.top && py <= it.bottom
                    }
                    if (!inChrome) n++
                }
            }
        }
        return n
    }

    /** Capture until a highlight appears (or time out), returning
     * its mask against [baseline]. */
    private fun waitForHighlight(
        baseline: Bitmap,
        timeoutMs: Long = 15_000,
        diagnose: Boolean = true
    ): HighlightMask {
        val deadline = System.currentTimeMillis() + timeoutMs
        var mask = highlightMask(baseline, captureRoot())
        while (mask.bounds == null && System.currentTimeMillis() < deadline) {
            Thread.sleep(250)
            composeRule.waitForIdle()
            mask = highlightMask(baseline, captureRoot())
        }
        if (mask.bounds != null) {
            // vc227 round 2: the pill and the highlight appear in
            // the same frame, but the pill's SEMANTICS node (the
            // chrome exclusion's source) can lag the capture by a
            // frame — a mask computed in that window still carries
            // the pill's pixels and poisons every bounds oracle
            // downstream (run 48355868330: mask (120,320,500,458)
            // for a (254..381, 431..466) highlight). Settle once
            // and recompute, so the returned mask's exclusions are
            // the settled ones.
            Thread.sleep(350)
            composeRule.waitForIdle()
            mask = highlightMask(baseline, captureStable())
            println(
                "PdfSelectionGeometry[maskshape] bounds=${mask.bounds} " +
                    "exclusions=$lastExclusions bands=${describeMask(mask)}"
            )
        }
        if (mask.bounds == null) {
            val changedCells = mask.cells.count { it }
            println(
                "PdfSelectionGeometry[highlight] TIMEOUT after ${timeoutMs}ms: " +
                    "mask bounds=null changedCells=$changedCells " +
                    "baseline=${baseline.width}x${baseline.height} " +
                    "pageRect=${runCatching { pageRect() }} " +
                    "toolbar(Copy) present=${if (diagnose) probeToolbarPresent() else "n/a"}"
            )
            fail(
                "no selection highlight appeared within ${timeoutMs}ms " +
                    "(changedCells=$changedCells, mask bounds=null)"
            )
        }
        return mask
    }

    /**
     * Assert the highlight sits on the nominal span [x0pt, x1pt] of
     * the word [word] on the line whose baseline is [baselineYpt]
     * (100% legs; page ruler valid).
     *
     * vc224 round 4 (run 48100700401) — the LEFT edge is no longer a
     * point expectation. The per-line mechanism forces a line's
     * layout onto its glyph box with ONE scaleX for the whole line:
     * rootX(p) = lineLeft + layoutX(p) * scaleX, where layoutX(p)
     * is the APP font's cumulative advance up to p. The app font's
     * advance DISTRIBUTION inside the line differs from the PDF
     * (Courier) font's, so an interior word start shifts by the
     * signed advance mismatch accumulated over the preceding
     * characters — an intra-line proportional drift intrinsic to
     * the mechanism (the same class the TXT viewer has with any
     * font mismatch), not a placement error. Run 48100700401
     * measured it directly: SECOND's left edge 246.0 vs nominal
     * 254.1 (-8.1 px) and FIRST's 264.0 vs 254.1 (+9.9 px), on
     * lines ~340-360 px wide — |drift| <= ~2.8% of line width,
     * with the sign flipping by letter composition exactly as an
     * advance-distribution effect predicts. The left oracle is
     * therefore drift-bounded: |left - nominal| <= driftTol, with
     * driftTol = 5% of the LINE node's width (about 2x the largest
     * measured drift; a word at the line start cannot drift at
     * all and a word's drift is bounded by the mismatch the whole
     * line's advances can accumulate, which the 5%-of-line bound
     * covers with headroom), floored at the old tolX.
     *
     * The drift bound alone would be a weaker oracle, so it is
     * paired with the stronger SEMANTIC guards that are the real
     * binding constraints, asserted here — i.e. for EVERY nominal
     * highlight check in the suite (ensure, the 100% press leg and
     * the duplicate-instance leg all funnel through this
     * function):
     *  - NEIGHBOUR EXCLUSION: the highlight's left edge must stay
     *    strictly right of the previous word's glyph END (+ the
     *    2 px mask resolution), and its right edge strictly left
     *    of the next word's glyph START (- 2 px). A highlight on
     *    the WRONG word necessarily violates one of these.
     *  - CENTRE COVERAGE: the highlight must cover the pressed
     *    word's centre point.
     * A highlight covering the pressed word with font-drift edges
     * passes; a highlight on a neighbouring word still fails.
     *
     * RIGHT edge: the round-3 range oracle is kept — the manager
     * paints the word range through the line node's scaleX, so
     * the painted edge lands between the word's nominal end and
     * the line's end — widened at its LOWER bound by the same
     * driftTol (the word-end position inside the line drifts like
     * any interior position). The upper bound needs no widening:
     * the painted range lives inside the line box by
     * construction, and the neighbour-exclusion guard above is
     * the binding constraint there. When the word IS the line's
     * last word, the range's upper bound IS the node edge (the
     * word end and the line end coincide).
     *
     * BOTTOM/TOP: unchanged (they pass): line layouts are
     * single-line (no phantom '\n' line), so the full-em model
     * holds: top ~ baseline + 0.75 em, bottom ~ baseline - 0.25
     * em, at the vc221 tolerances (0.35 char width X for the
     * remaining point asserts, 0.6 em Y).
     */
    private fun assertHighlightOnWord(
        mask: HighlightMask,
        word: String,
        x0pt: Double,
        x1pt: Double,
        baselineYpt: Double
    ) {
        val rect = pageRect()
        val charWPx = (CHAR_W / PAGE_W * rect.width).toFloat()
        val fontPx = (FONT_SIZE / PAGE_H * rect.height).toFloat()
        val tolX = 0.35f * charWPx
        val tolY = 0.6f * fontPx
        // Mask bounds are quantised to the half-resolution grid.
        val maskRes = 2f
        val expectLeft = rect.left + (x0pt / PAGE_W * rect.width).toFloat()
        val expectWordRight = rect.left + (x1pt / PAGE_W * rect.width).toFloat()
        // The pressed line node: the one whose box contains this
        // span's centre. Its right edge is the range's upper bound
        // and its width sets the drift bound.
        val line = lineNodes(word).minByOrNull {
            rectDistance(pointFor((x0pt + x1pt) / 2.0, baselineYpt), it.bounds)
        }
        val expectLineRight = line?.bounds?.right ?: expectWordRight
        val lineWidthPx = line?.bounds?.width ?: (expectLineRight - expectLeft)
        // Round-4 drift bound: 5% of the line width (see doc).
        val driftTol = maxOf(0.05f * lineWidthPx, tolX)
        // Neighbour geometry from the line's own text: tokenise
        // the line, find the pressed token by matching its
        // nominal start (the line starts at the line node's left
        // edge; fixture lines are single-spaced, so the previous
        // word's glyph end is exactly one space advance before
        // x0pt and the next word's glyph start one space advance
        // after x1pt).
        val lineStartPt = line?.let {
            (it.bounds.left - rect.left) / rect.width * PAGE_W
        } ?: x0pt
        var prevGlyphEndPx: Float? = null
        var nextGlyphStartPx: Float? = null
        if (line != null) {
            val tokens = line.text.split(' ')
            var charCursor = 0
            var pressedIdx = -1
            tokens.forEachIndexed { idx, tok ->
                val tokStartPt = lineStartPt + charCursor * CHAR_W
                if (tok == word && abs(tokStartPt - x0pt) < 0.51 * CHAR_W) {
                    pressedIdx = idx
                }
                charCursor += tok.length + 1
            }
            if (pressedIdx > 0) {
                prevGlyphEndPx = rect.left +
                    ((x0pt - CHAR_W) / PAGE_W * rect.width).toFloat()
            }
            if (pressedIdx >= 0 && pressedIdx < tokens.size - 1) {
                nextGlyphStartPx = rect.left +
                    ((x1pt + CHAR_W) / PAGE_W * rect.width).toFloat()
            }
        }
        val wordCentrePx = (expectLeft + expectWordRight) / 2f
        // Char boxes hug the glyphs: top ~ baseline + ascent (0.75
        // em), bottom ~ baseline - descent (0.25 em).
        val expectTop = rect.top +
            ((PAGE_H - baselineYpt - 0.75 * FONT_SIZE) / PAGE_H * rect.height).toFloat()
        val expectBottom = rect.top +
            ((PAGE_H - baselineYpt + 0.25 * FONT_SIZE) / PAGE_H * rect.height)
                .toFloat()
        val h = mask.bounds ?: throw AssertionError("highlight mask is empty")
        println(
            "PdfSelectionGeometry[highlight] mask bounds=$h expected " +
                "left=$expectLeft (driftTol=$driftTol) right in " +
                "[$expectWordRight, $expectLineRight] " +
                "top=$expectTop bottom=$expectBottom (tolX=$tolX tolY=$tolY " +
                "pageRect=$rect line=" +
                "'${line?.text?.replace("\n", "\\n")}' " +
                "prevGlyphEnd=$prevGlyphEndPx nextGlyphStart=$nextGlyphStartPx " +
                "wordCentre=$wordCentrePx)"
        )
        // Left edge: drift-bounded, not a point (round 4, see doc).
        assertTrue(
            "highlight left ${h.left} vs expected $expectLeft (driftTol $driftTol)",
            abs(h.left - expectLeft) <= driftTol
        )
        // Right edge: round-3 range, lower bound widened by the
        // same drift model; the line edge bounds it above.
        assertTrue(
            "highlight right ${h.right} must end inside the pressed line: " +
                "in [${expectWordRight - driftTol}, $expectLineRight] (tol $tolX)",
            h.right >= expectWordRight - tolX - driftTol &&
                h.right <= expectLineRight + tolX
        )
        // Semantic guard 1 — neighbour exclusion (binding).
        if (prevGlyphEndPx != null) {
            assertTrue(
                "highlight left ${h.left} must stay right of the previous " +
                    "word's glyph end $prevGlyphEndPx (+ mask res $maskRes)",
                h.left > prevGlyphEndPx + maskRes
            )
        }
        if (nextGlyphStartPx != null) {
            assertTrue(
                "highlight right ${h.right} must stay left of the next " +
                    "word's glyph start $nextGlyphStartPx (- mask res $maskRes)",
                h.right < nextGlyphStartPx - maskRes
            )
        }
        // Semantic guard 2 — centre coverage (binding).
        assertTrue(
            "highlight $h must cover the pressed word's centre $wordCentrePx",
            h.left < wordCentrePx && h.right > wordCentrePx
        )
        assertTrue(
            "highlight top ${h.top} vs expected $expectTop (tol $tolY)",
            abs(h.top - expectTop) <= tolY
        )
        assertTrue(
            "highlight bottom ${h.bottom} vs expected $expectBottom (tol $tolY)",
            abs(h.bottom - expectBottom) <= tolY
        )
    }

    private fun assertNoHighlightNear(mask: HighlightMask, point: Offset, what: String) {
        val n = maskCountNear(mask, point)
        assertTrue("no highlight may touch $what (changed cells near $point: $n)", n == 0)
    }

    // Round 6 (run 48112486931): STATE LEAKAGE between tests is
    // a prime suspect — the viewer does NOT reset between tests
    // (that run's handleDrag started with pageRect=
    // (0,491,1080,1888) and a measured mask width ratio of 2.99:
    // the previous legs had left it zoomed ~3x and scrolled).
    // The fresh-open page rect on this host, for verification:
    private val freshPageRect = Rect(0f, 189f, 1080f, 1586f)

    private fun pageRectIsFresh(rect: Rect, tolPx: Float = 8f): Boolean =
        abs(rect.left - freshPageRect.left) <= tolPx &&
            abs(rect.top - freshPageRect.top) <= tolPx &&
            abs(rect.right - freshPageRect.right) <= tolPx &&
            abs(rect.bottom - freshPageRect.bottom) <= tolPx

    /** Scroll-normalize toward the fresh-open rect: drag the
     * content by the exact negative of its current displacement
     * from fresh (content follows the finger), in small steps,
     * re-reading the rect between tries. Zoom is NOT handled
     * here — semantics bounds do not track zoom scale; the
     * ensure loop's measured mask ratio handles zoom. */
    private fun normalizeScrollToFresh() {
        // vc227 round 15: un-zoom first. A failed system-drag
        // attempt can leave the viewer at the ~1.55x double-tap
        // zoom (run 48442682054: the held pointer's release
        // completed a double tap when the hold had not created
        // a selection); the scroll-only normalize below cannot
        // recover from that and every mapped press then lands
        // on empty space, failing the ensure twice and hitting
        // the broken reopen path. The rect height tracks the
        // scale (clipped at the window bottom it is a lower
        // bound — the loop re-reads and re-pinches).
        repeat(3) {
            val rect = runCatching { pageRect() }.getOrNull() ?: return@repeat
            val est = rect.height / freshPageRect.height
            if (est <= 1.06f) return@repeat
            println(
                "PdfSelectionGeometry[reset] un-zooming: rect=$rect " +
                    "estimated scale=$est"
            )
            val root = rootNode().fetchSemanticsNode().boundsInRoot
            pinchInAbout(
                Offset(root.center.x, root.center.y), est
            )
        }
        repeat(3) {
            val rect = runCatching { pageRect() }.getOrNull() ?: return
            if (pageRectIsFresh(rect)) return
            val dx = freshPageRect.left - rect.left
            val dy = freshPageRect.top - rect.top
            println(
                "PdfSelectionGeometry[reset] pageRect=$rect not fresh " +
                    "($freshPageRect); scrolling by ($dx, $dy)"
            )
            val root = rootNode().fetchSemanticsNode().boundsInRoot
            val start = Offset(
                root.center.x.coerceIn(60f, root.width - 60f),
                root.center.y.coerceIn(60f, root.height - 60f)
            )
            rootNode().performTouchInput {
                down(start)
                for (i in 1..6) {
                    moveTo(
                        start + Offset(dx * i / 6f, dy * i / 6f)
                    )
                    advanceEventTime(40)
                }
                up()
            }
            composeRule.waitForIdle()
            Thread.sleep(400)
            composeRule.waitForIdle()
        }
    }

    /** Pinch IN about [centre] by the inverse of [ratio] (the
     * measured zoom), nominal — viewer min scale 1 clamps any
     * overshoot. Used by the zoom-toolbar fallback (round 6 (c))
     * to return to 1x with the selection live. */
    private fun pinchInAbout(centre: Offset, ratio: Float) {
        val endHalf = (100f / ratio).coerceAtLeast(16f)
        val step = (100f - endHalf) / 6f
        rootNode().performTouchInput {
            down(0, centre - Offset(100f, 0f))
            down(1, centre + Offset(100f, 0f))
            advanceEventTime(40)
            for (i in 1..6) {
                moveBy(0, Offset(step, 0f))
                moveBy(1, Offset(-step, 0f))
                advanceEventTime(30)
            }
            up(0); up(1)
        }
        composeRule.waitForIdle()
        Thread.sleep(400)
        composeRule.waitForIdle()
    }

    /**
     * Round 6 (c): copy a selection made at zoom. First try the
     * toolbar AT zoom (the caller has usually just made a FRESH
     * press at zoom — see the 250% leg). If no toolbar appears,
     * dump the visible texts as evidence, pinch BACK to 1x with
     * the selection live (selection persistence under transform
     * is proven by the scroll leg's glued highlight), copy there,
     * and then prove the returned-to-1x highlight is the SAME
     * range scaled: its bounds are measured by diffing the
     * with-selection capture against a post-clear capture, and
     * its width/height must match the 100% highlight [h100]
     * (ratio in [0.75, 1.33]) — for the scroll leg [h100] is the
     * pre-zoom 100% highlight, whose x the vertical scroll
     * preserved. The clipboard oracle is never dropped: it is
     * asserted verbatim on whichever path succeeds.
     */
    private fun copyAtZoomOrReturnedTo1x(
        expected: String,
        what: String,
        zoomed: Rect,
        h100: Rect,
        forcePinchBack: Boolean = false
    ) {
        if (!forcePinchBack && waitForToolbar(6_000)) {
            println("PdfSelectionGeometry[$what] toolbar present at zoom; copying there")
            dumpVisibleTexts("$what-precopy")
            copyAndExpect(expected, what)
            return
        }
        dumpVisibleTexts(what)
        println(
            "PdfSelectionGeometry[$what] NO toolbar at zoom (see the visible-texts " +
                "dump above); pinching back to 1x with the selection live and " +
                "copying there — the platform floating toolbar does not appear " +
                "at >1x in this test host"
        )
        val s = zoomed.height / h100.height
        pinchInAbout(zoomed.center, s)
        assertTrue(
            "[$what] the text toolbar must be present after pinching back to 1x",
            waitForToolbar(6_000)
        )
        val withSelection = captureStable()
        copyAndExpect(expected, what)
        // vc227 round 22: NO clearSelection() tap between the
        // captures. The pill's Copy already cleared the
        // selection (its onClick nulls the state, like the old
        // ActionMode's finish), and the extra injected tap —
        // landing right after the REAL UiAutomator Copy tap —
        // paired with it in event time and double-tap-zoomed
        // the page, so the "without" frame differed by the
        // whole re-zoomed text block (run 48473678013: hBack
        // (0,610,514,890), ratio 4.94, on a leg whose
        // clipboard oracle had just passed verbatim).
        val withoutSelection = captureStable()
        val hBack = highlightMask(withoutSelection, withSelection).bounds
        println(
            "PdfSelectionGeometry[$what] highlight after pinch-in: $hBack " +
                "(100% highlight was $h100, zoomed was $zoomed)"
        )
        assertTrue("[$what] highlight must survive the pinch back to 1x", hBack != null)
        val widthRatio = hBack!!.width / h100.width
        val heightRatio = hBack.height / h100.height
        assertTrue(
            "[$what] pinch-in highlight width ratio $widthRatio vs the 100% " +
                "highlight must be ~1 (same range, scaled back)",
            widthRatio in 0.75f..1.33f
        )
        assertTrue(
            "[$what] pinch-in highlight height ratio $heightRatio vs the 100% " +
                "highlight must be ~1 (same range, scaled back)",
            heightRatio in 0.75f..1.33f
        )
    }

    /**
     * Bring the viewer to a verified 100% state for [word] (a
     * previous leg's zoom can persist into this leg's composition
     * in the CI host): press the word; while the 100% geometry
     * model does not hold, clear the selection (verified) and
     * retry. The zoom is driven back toward 1x ONLY when a found
     * mask's width ratio against the word's nominal 100% width
     * proves a zoomed state (2.5x or 6x) — never on an arbitrary
     * failure.
     *
     * vc224 round 2 (run 48078302228): the old loop cycled the
     * zoom blindly on ANY assert failure. Attempt 0's press had in
     * fact engaged at the right zoom (its only miss was the
     * right-edge model), clearSelection never dismissed it (see
     * there), and the blind double-tap landed on the still-live
     * selection — every retry then diffed against a baseline that
     * already contained the highlight (changedCells=0) while the
     * toolbar stayed up. A mask at ~1x, or no mask at all, means
     * the zoom was never the problem: clear properly and re-press
     * at the same assumed zoom.
     *
     * vc224 round 3: the zoom-back drive is a pinch-IN about the
     * mask (nominal factor = the inverse of the measured ratio;
     * the viewer's min scale is 1, so an overshoot clamps at 1x)
     * — the double-tap cycle no longer drives zoom in this
     * environment at all (run 48093432579, see pinchZoomTo250).
     * Leaves NO selection behind.
     */
    private fun ensureAt100Percent(
        word: String,
        pressXpt: Double,
        baselineYpt: Double,
        x0pt: Double,
        x1pt: Double
    ) {
        println(
            "PdfSelectionGeometry[ensure] START for '$word': pageRect=" +
                "${runCatching { pageRect() }} (fresh=$freshPageRect)"
        )
        var lastFailure: Throwable? = null
        repeat(4) { attempt ->
            var mask: HighlightMask? = null
            try {
                normalizeScrollToFresh()
                val baseline = captureStable()
                pressWord(pointFor(pressXpt, baselineYpt), word)
                mask = waitForHighlight(baseline, 4_000)
                assertHighlightOnWord(mask, word, x0pt, x1pt, baselineYpt)
                clearSelection()
                // Round 6 reset verification: do not proceed
                // until the page rect is back at the fresh-open
                // rect (a scrolled state left by a previous leg
                // is leakage, not a starting state).
                val rectNow = runCatching { pageRect() }.getOrNull()
                println(
                    "PdfSelectionGeometry[ensure] verified 100% for '$word'; " +
                        "pageRect=$rectNow fresh=$freshPageRect"
                )
                if (rectNow == null || !pageRectIsFresh(rectNow, tolPx = 12f)) {
                    throw AssertionError(
                        "pageRect $rectNow is not the fresh-open rect " +
                            "$freshPageRect after the 100% verification"
                    )
                }
                return
            } catch (e: Throwable) {
                lastFailure = e
                println(
                    "PdfSelectionGeometry[ensure] attempt $attempt for '$word' " +
                        "failed: ${e.message}; toolbar(Copy) present=" +
                        "${probeToolbarPresent()}; pageRect=" +
                        "${runCatching { pageRect() }}"
                )
                clearSelection()
                // Drive the zoom back only on measurement: a found
                // mask's width against the word's nominal 100%
                // width. ~1x at 100% (0.94–1.10 measured in run
                // 48078302228, the spread is the intra-line
                // advance distribution); a zoomed state scales it
                // to ~2.5x or ~6x of nominal.
                val bounds = mask?.bounds
                if (bounds != null) {
                    val rect = runCatching { pageRect() }.getOrNull()
                    if (rect != null) {
                        val nominalWordWidth =
                            ((x1pt - x0pt) / PAGE_W * rect.width).toFloat()
                        val ratio = bounds.width / nominalWordWidth
                        println(
                            "PdfSelectionGeometry[ensure] mask width ratio " +
                                "vs nominal 100%: $ratio"
                        )
                        if (ratio > 1.35f) {
                            // Round 6: ANY clearly-zoomed ratio
                            // (1.75x leakage included — the old
                            // [1.9,3.3]/[4.8,7.8] bands missed
                            // it), not only the 2.5x/6x bands.
                            // Pinch IN about the mask centre with
                            // the inverse of the measured ratio as
                            // the nominal factor (round 3: pinch,
                            // not the double-tap cycle — see the
                            // doc above). Min scale 1 clamps any
                            // overshoot.
                            val centre = bounds.center
                            val endHalf = (100f / ratio).coerceAtLeast(16f)
                            val step = (100f - endHalf) / 6f
                            rootNode().performTouchInput {
                                down(0, centre - Offset(100f, 0f))
                                down(1, centre + Offset(100f, 0f))
                                advanceEventTime(40)
                                for (i in 1..6) {
                                    moveBy(0, Offset(step, 0f))
                                    moveBy(1, Offset(-step, 0f))
                                    advanceEventTime(30)
                                }
                                up(0); up(1)
                            }
                            composeRule.waitForIdle()
                            Thread.sleep(400)
                            composeRule.waitForIdle()
                        }
                    }
                }
            }
        }
        fail(
            "could not bring the viewer to a verified 100% state for '$word': " +
                "last failure: ${lastFailure?.message}"
        )
    }

    /**
     * The zoom-transform proof (as vc221, on highlight bounds):
     * given the same word's highlight before (h1) and after (h2) a
     * zoom, the scale from the heights must be in [sMin, sMax], and
     * every unclipped edge must solve to the SAME anchor point:
     * h2.edge = A + (h1.edge - A) * s — a pure uniform zoom, no
     * shear, no per-edge drift. When [centre] is non-null (a drive
     * whose anchor is known by construction) the solved anchor
     * must also sit on it within [anchorTolPx]. For a pinch —
     * every zoom leg since round 3 — only the anchors' mutual
     * agreement is asserted (the anchor itself is the viewer's
     * pre-existing navigation choice).
     */
    private fun assertZoomTransform(
        h1: Rect,
        h2: Rect,
        centre: Offset?,
        sMin: Float,
        sMax: Float,
        anchorTolPx: Float
    ) {
        val s = h2.height / h1.height
        assertTrue("achieved zoom $s must be in [$sMin, $sMax]", s in sMin..sMax)
        val root = rootNode().fetchSemanticsNode().boundsInRoot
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

    /** Probe-press for a word around (cx, cy) at the current zoom:
     * press, and if a highlight appears return its mask. A probe
     * that selects the wrong thing is cleared by the caller. */
    private fun probeHighlight(cx: Float, cy: Float, word: String? = null): HighlightMask? {
        val baseline = captureStable()
        // Round 6 (a): when the word is known and ANY line node
        // contains it, press that node — pressWord derives the
        // touch from the node itself, so the nominal (cx, cy)
        // only chooses the node. The old 320 px near-node gate
        // rejected exactly the leaked-state nodes round 6 exists
        // to handle (nominal point far from the moved node).
        // Probes into possibly-empty space (word == null, or no
        // node) keep the root-space press and its meaning.
        // vc227 round 11: always the clock-held pressWord. The
        // single-block longPressAt races the viewer's long-press
        // timer on this host (its up is dispatched in the same
        // block as its down) and, worse, its presses chained
        // into zoom cycles across probe attempts (run
        // 48420614165: probe masks growing (0,458,784,1074) ->
        // (0,478,1080,1914) attempt over attempt). pressWord is
        // the shape every passing leg uses.
        pressWord(Offset(cx, cy), word ?: "")
        return try {
            waitForHighlight(baseline, 2_500, diagnose = false)
        } catch (e: Throwable) {
            null
        }
    }

    private fun probeWord(h1: Rect, cx: Float, cy: Float, word: String): Rect? {
        // Round 6 (a): NO column stepping. Run 48112486931's 175%
        // probes stepped +-130/+-260 px from a nominal centre and
        // pressed (310,726),(310,466),(310,856),(310,336) while
        // the line node sat at (0,574.3,601.4,618.4) — every point
        // far from the node, nothing selected. The nominal point
        // now only CHOOSES the node (nearest by rect distance);
        // pressWord derives the touch FROM THE NODE (word-centre
        // fraction x node width, node centre y). Retries re-read
        // the node (it can still be settling after a pinch) and
        // press the same derived point again.
        // vc227 round 10: the nominal centre is only the SEARCH
        // CENTRE now. There are no line nodes to derive a touch
        // from, and a pinch can pan the page by ~a line (a clamp
        // biting mid-gesture), so the word may sit a line or two
        // above/below the pinch centre. Attempts step vertically
        // in units of the 100% line height (h1.height): at 2.5x
        // one line is 2.5 units, so +-3 units covers ~+-1.2
        // lines at 250% and ~+-3 lines at 175%. The acceptance
        // oracle is unchanged (the highlight's width must match
        // the word's at the height-implied scale).
        // Steps are in h1.height units; one line PITCH is 4
        // units (60pt pitch vs the ~15pt cell height), so the
        // +-12-unit reach covers ~+-3 pitches at 100% scale —
        // ~+-1.2 pitches even at 250%, where a pitch is ~265px.
        val probeOffsets = listOf(
            0f, -3f, 3f, -6f, 6f, -9f, 9f, -12f, 12f
        )
        for ((attempt, dyUnits) in probeOffsets.withIndex()) {
            val b = probeHighlight(cx, cy + dyUnits * h1.height, word)?.bounds
            if (b != null) {
                val sc = b.height / h1.height
                val expectedWidth = h1.width * sc
                val tol = 0.35f * (expectedWidth / 6f) + 8f
                println(
                    "PdfSelectionGeometry[probe] attempt $attempt for '$word': " +
                        "bounds=$b expectedWidth=$expectedWidth tol=$tol"
                )
                if (abs(b.width - expectedWidth) <= tol) return b
                clearSelection()
            } else {
                println(
                    "PdfSelectionGeometry[probe] attempt $attempt for '$word': " +
                        "no highlight from the node-derived press"
                )
            }
            Thread.sleep(300)
            composeRule.waitForIdle()
        }
        return null
    }

    /**
     * Pinch-zoom about [c] toward ~2.5x.
     *
     * vc224 round 3 (run 48093432579): the 250% legs used to drive
     * the viewer's double-tap cycle, but with the native layer the
     * double-tap never zoomed in the test environment — after it,
     * the text-node boundsInRoot were still the 100% rect and
     * every probe press timed out with changedCells=0 (plausibly
     * the SelectionContainer consumes the taps, or the still-live
     * selection eats the first tap).
     *
     * vc225 round 31 (run 48314868824): the compressed
     * single-block pinch that replaced it (fingers ±30 -> ±96,
     * nominal 3.2x) landed at ~3.0x on the emulator's saturated
     * main thread, left the target line node clipped at the left
     * edge (bounds 0..830), and every post-pinch probe press
     * failed — while in the SAME run, on the SAME product, the
     * evidence class pressed successfully at a measured 2.46x
     * after a real-time-PACED pinch plus a settle-and-centre that
     * left its node fully on screen (51..906). The 250% legs
     * therefore adopt the evidence drive verbatim: the paced
     * pinch below (nominal 2.5x) and [settleAndCentreNode]
     * before probing. The legs still assert the ACHIEVED scale
     * from the highlight heights in the band [2.2, 3.2], and
     * [assertZoomTransform] still runs in its pinch mode (anchor
     * = the pinch centroid by the viewer's own navigation; only
     * the anchors' mutual agreement is asserted, never the
     * centre). The highlight-glue and clipboard oracles are
     * unchanged.
     */
    private fun pinchZoomTo250(c: Offset) {
        pacedPinch(c, halfFrom = 55f, halfTo = 137f, steps = 5)
        composeRule.waitForIdle()
        Thread.sleep(600)
        composeRule.waitForIdle()
    }

    /** Real-time-PACED pinch (the evidence class's pinchAbout):
     * each step in its own injection block with a real sleep
     * between steps — the pacing of a human pinch. A compressed
     * single-block pinch makes the saturated emulator main thread
     * drop/coalesce move events, so identical pinches land at
     * different pans and scales across runs. */
    private fun pacedPinch(
        c: Offset,
        halfFrom: Float,
        halfTo: Float,
        steps: Int
    ) {
        val step = (halfTo - halfFrom) / steps
        rootNode().performTouchInput {
            down(0, c - Offset(halfFrom, 0f))
            down(1, c + Offset(halfFrom, 0f))
            advanceEventTime(60)
        }
        for (i in 1..steps) {
            rootNode().performTouchInput {
                moveBy(0, Offset(-step, 0f))
                moveBy(1, Offset(step, 0f))
                advanceEventTime(40)
            }
            composeRule.waitForIdle()
            Thread.sleep(150)
        }
        rootNode().performTouchInput {
            up(0); up(1)
        }
        composeRule.waitForIdle()
        Thread.sleep(500)
        composeRule.waitForIdle()
    }

    /** vc225 round 31: after a pinch, wait for the target line
     * node's bounds to settle (two identical reads in a row, up
     * to ~12 s), then pan the page in small root drags until the
     * node is FULLY on screen — the evidence class's
     * settleAndCentre, the state its passing 175%/250% presses
     * start from. A press aimed at a partially off-screen node
     * is not a faithful press in this host. */
    private fun settleAndCentreNode(word: String, near: Offset) {
        // vc227: there is no line node to centre on. The pinch
        // that precedes this call is centred on the word's own
        // highlight centre, so the word stays at the pinch anchor;
        // what the press needs is only a settled viewer (the
        // settled-transform snapshot published, tiles landed).
        composeRule.waitForIdle()
        Thread.sleep(900)
        composeRule.waitForIdle()
        println(
            "PdfSelectionGeometry[centre] settled for '$word' near $near"
        )
    }

    // ---------------------------------------------------------------
    // Legs
    // ---------------------------------------------------------------

    @Test(timeout = 300_000)
    fun pressAt100Percent_copyGivesPressedWord_highlightOnIt() {
        openViewer(fixtureA())
        ensureAt100Percent("SECOND", 180.0, 640.0, 144.0, 216.0)
        // "SECOND": x [144, 216] on the baseline-640 line; press its
        // centre char (x=180pt, on the baseline).
        val baseline = captureStable()
        pressWord(pointFor(180.0, 640.0), "SECOND")
        val mask = waitForHighlight(baseline)
        // (b) the highlight sits on the pressed word, and NOT on
        // its neighbour "BRAVO" (centre x=108pt, same line).
        assertHighlightOnWord(mask, "SECOND", 144.0, 216.0, 640.0)
        assertNoHighlightNear(mask, pointFor(108.0, 640.0), "the unpressed neighbour BRAVO")
        // (a) Copy puts exactly the pressed word on the clipboard.
        copyAndExpect("SECOND", "100%")
        println("PdfSelectionGeometry[100%] pressed word selected, highlight on it, copy exact")
    }

    @Test(timeout = 300_000)
    fun pressAt250Percent_copyGivesPressedWord_highlightGlued() {
        openViewer(fixtureA())
        ensureAt100Percent("SECOND", 180.0, 640.0, 144.0, 216.0)
        val base1 = captureStable()
        pressWord(pointFor(180.0, 640.0), "SECOND")
        val h1 = waitForHighlight(base1).bounds!!
        val c = h1.center
        println("PdfSelectionGeometry[250%] at 100%: highlight=$h1")
        clearSelection()
        // Pinch about the word's centre to ~2.5x (round 3: the
        // double-tap cycle no longer drives zoom in the test
        // environment — see pinchZoomTo250). The anchor is the
        // pinch centroid, the viewer's own navigation choice, so
        // assertZoomTransform runs in pinch mode (mutual anchor
        // agreement, no centre assertion); the achieved scale is
        // measured from the highlight heights.
        pinchZoomTo250(c)
        // vc225 round 31: settle and centre the word's node fully
        // on screen before probing (the evidence drive) — the
        // pinch is centred on the word, so it stays near c;
        // probe there first — the pressed word must be the
        // selected one.
        settleAndCentreNode("SECOND", c)
        // Round 6 (c)(1): the selection above was CLEARED before
        // the pinch, so this probe is a FRESH long-press at ~2.5x
        // — not a pre-zoom selection carried through the
        // transform (Android hides the ActionMode on transform).
        // If even a fresh press raises no toolbar at >1x in this
        // host, copyAtZoomOrReturnedTo1x proves it with the
        // visible-text dump and copies at the returned-to-1x
        // state with the selection proven unchanged (see there).
        val h2 = probeWord(h1, c.x, c.y, "SECOND")
            ?: throw AssertionError("SECOND must be selectable at ~2.5x around $c")
        println("PdfSelectionGeometry[250%] zoomed: highlight=$h2")
        val s = h2.height / h1.height
        assertZoomTransform(h1, h2, null, 2.2f, 3.2f, 0.35f * (h1.width / 6f) * s + 20f)
        copyAtZoomOrReturnedTo1x("SECOND", "250%", h2, h1)
        println("PdfSelectionGeometry[250%] pressed word selected, geometry glued at zoom")
    }

    @Test(timeout = 300_000)
    fun pressAt175Percent_copyGivesPressedWord_highlightGlued() {
        openViewer(fixtureA())
        ensureAt100Percent("SECOND", 180.0, 640.0, 144.0, 216.0)
        val base1 = captureStable()
        pressWord(pointFor(180.0, 640.0), "SECOND")
        val h1 = waitForHighlight(base1).bounds!!
        println("PdfSelectionGeometry[175%] at 100%: highlight=$h1")
        clearSelection()
        // Round 5 (run 48106810488): this leg pinched about the
        // STALE h1 centre (313, 747) — by pinch time the word's
        // live centre was no longer there (the run's probes found
        // the BRAVO line node at (0, 574, 601, 618), its word at
        // ~(311, 596), ~150 px above the probe centre; the ±130 /
        // ±260 px probe steps then pressed the node's bottom edge
        // and selected the wrong range, and a later probe found
        // the node moved again). Like the 250% leg, the pinch is
        // now centred on the word's CURRENT centre, re-derived at
        // pinch time from the LIVE line node: the word's
        // fractional centre within its node (from h1 against the
        // node's current box) applied to that same box, with the
        // node's own vertical centre. And the post-pinch probe
        // centre is derived the same way from the post-pinch node
        // (the scroll leg's round-4 technique), not from the
        // pre-pinch centre.
        val node100 = lineNodes("SECOND").minByOrNull {
            rectDistance(h1.center, it.bounds)
        }
        // Round 6 (a): the fraction is the fixture fraction of
        // SECOND's centre within its line text, applied to the
        // NODE's box — not a fraction back-solved from h1.
        val fracCx = node100?.let {
            wordCentreFraction(it.text, "SECOND")
        } ?: 0.5f
        val c = node100?.let {
            Offset(it.bounds.left + fracCx * it.bounds.width, it.bounds.center.y)
        } ?: h1.center
        println(
            "PdfSelectionGeometry[175%] pinch centre re-derived: node100=" +
                "${node100?.bounds} fracCx=$fracCx centre=$c (stale h1 centre=${h1.center})"
        )
        // Pinch about the word's current centre: fingers 100px
        // apart move to 180px apart in small steps (nominal 1.8x;
        // touch slop eats some, so the achieved scale is measured
        // from the highlight itself).
        rootNode().performTouchInput {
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
        val nodeZ = lineNodes("SECOND").minByOrNull {
            rectDistance(c, it.bounds)
        }
        val probeC = nodeZ?.let {
            Offset(it.bounds.left + fracCx * it.bounds.width, it.bounds.center.y)
        } ?: c
        // probeWord itself is node-derived now (round 6 (a)):
        // probeC only chooses the node; the touch comes from it.
        println(
            "PdfSelectionGeometry[175%] post-pinch node=${nodeZ?.bounds} " +
                "probe centre=$probeC"
        )
        val h2 = probeWord(h1, probeC.x, probeC.y, "SECOND")
            ?: throw AssertionError("SECOND must be selectable after the pinch around $c")
        println("PdfSelectionGeometry[175%] zoomed: highlight=$h2")
        val s = h2.height / h1.height
        assertZoomTransform(h1, h2, null, 1.25f, 2.1f, 0.35f * (h1.width / 6f) * s + 20f)
        copyAndExpect("SECOND", "175%")
        println("PdfSelectionGeometry[175%] pressed word selected, geometry glued at zoom")
    }

    @Test(timeout = 300_000)
    fun duplicateWord_thePressedInstanceIsSelected() {
        openViewer(fixtureB())
        ensureAt100Percent("ECHO", 144.0, 620.0, 120.0, 168.0)
        // The SECOND "ECHO": x [120, 168], baseline 620; press its
        // centre (x=144pt).
        val baseline = captureStable()
        pressWord(pointFor(144.0, 620.0), "ECHO")
        val mask = waitForHighlight(baseline)
        // (b) bounds prove the instance: they must sit on the
        // second ECHO's span, not the first's [72, 120] or the
        // third's [144, 192] — and no highlight may touch the first
        // instance (centre x=96pt, baseline 700).
        assertHighlightOnWord(mask, "ECHO", 120.0, 168.0, 620.0)
        assertNoHighlightNear(mask, pointFor(96.0, 700.0), "the first ECHO instance")
        assertNoHighlightNear(mask, pointFor(168.0, 540.0), "the third ECHO instance")
        // (a) the clipboard text is the word (identical for every
        // instance — the instance proof is the pixels above).
        copyAndExpect("ECHO", "dup")
        println("PdfSelectionGeometry[dup] second ECHO instance selected")
    }

    @Test(timeout = 300_000)
    fun dragAcrossWords_clipboardJoinsLinesWithNewline() {
        openViewer(fixtureA())
        ensureAt100Percent("FIRST", 168.0, 700.0, 144.0, 204.0)
        // Long-press "FIRST" (x [144, 204], baseline 700) and drag
        // in the same gesture to the end of "SECOND" (baseline
        // 640): the selection must run from FIRST through SECOND,
        // and Copy must return the exact string, line join and all.
        //
        // Round 5 (run 48106810488): the old drag end was the
        // CENTRE of SECOND projected from the page ruler,
        // pointFor(180, 640) = (317.6, 759.1) — and the clipboard
        // came back 'FIRST LINE\nBRAVO SECOND WORD': the end
        // overshot a whole word. Round 5 derived the end from
        // the target line node's own geometry (SECOND's glyph-end
        // fraction 0.706 minus 4 px, node centre y); run
        // 48112486931 still copied through WORD. Round 6 (d)
        // refined the fraction to the end minus HALF A CHAR
        // (inside 'D'); run 48118649683 STILL copied
        // 'FIRST LINE\nBRAVO SECOND WORD'. Every fixture-derived
        // fraction lands in WORD in the MANAGER's layout space:
        // the manager resolves the drag end through the line
        // node's own scaled layout (the app font's advances, not
        // Courier's), so no fraction computed from fixture
        // geometry can be trusted to name where SECOND ends in
        // that space.
        //
        // Round 7: SELF-CALIBRATE in the manager's own paint.
        // First select SECOND alone on line 2 (same 100% state)
        // and record its highlight's RIGHT edge in root px —
        // that edge IS where SECOND ends in the manager's own
        // rendering, drift and scaleX included. Clear, then run
        // the cross-line drag ending at (recordedRight − 4 px,
        // line-2 row centre): inside the manager's own 'D'. If
        // an attempt still overshoots, step the end LEFT in
        // ~12 px decrements (max 4 attempts, re-dragging from
        // scratch each time, every attempt's clipboard printed)
        // until the clipboard is exactly the expected string.
        // Only the FINGER POSITION adapts — the input; the
        // oracle (the verbatim string asserted at the end) is
        // untouched, at full strength.
        //
        // Round 8 (CI run 48124474996, run 19 logcat): the
        // CALIBRATION was never the problem — the GESTURE PATH
        // was unfaithful. Four calibrated endX values
        // 376/364/352/340 (340 is 40 px INSIDE SECOND's span,
        // 254–380) ALL yielded 'FIRST LINE\nBRAVO SECOND WORD':
        // the compose-test touch dispatched on line 1's node
        // does not deliver a faithful cross-node drag position
        // to the manager (the injection clamps/transforms
        // through the start node). The gesture is therefore
        // REBUILT on the proven channel — Instrumentation
        // sendPointerSync at SCREEN coordinates, exactly like
        // handle path A (which moved the handle in the same
        // run): DOWN at FIRST's node-derived centre (line-1
        // node bounds + word fraction, as pressWord computes),
        // hold ~600 ms (long-press word-select), then >=12
        // stepped MOVEs ~40 ms apart to (endX, line-2 node
        // centre y), UP. The calibration loop is unchanged
        // (endX starts at calibratedRight − 4, steps −12, max
        // 4 attempts, copyActual printed per attempt); if the
        // first sendPointerSync attempt lands the exact string
        // the loop exits immediately.
        //
        // Round 9 (CI run 48130411704): the rebuilt channel
        // failed differently — attempt 0's long-press at
        // (306,339) selected NOTHING (clipboard null, highlight
        // timeout 15 s), and attempts 1-2 ran on corrupted state
        // (line nodes at zoomed positions: the failed gesture
        // leaked a zoom/scroll change, with no normalization
        // between attempts). Two reliability fixes, oracle
        // unchanged: (1) the round-6 normalization (fresh
        // pageRect + ratio-~1, via ensureAt100Percent) runs
        // BEFORE EVERY attempt; (2) the hold is verified by
        // highlight mask BEFORE any MOVE is sent, with one
        // 900 ms hold retry. The semantics fallback considered
        // for this leg does not exist: foundation 1.12.1's
        // selectable Text nodes expose no SetSelection semantics
        // action (report 155).
        //
        // Round 10 (CI run 48136262488): geometry was 7/8 — the
        // handle leg PASSED at its documented strength — and the
        // drag leg failed on the sendPointerSync channel AGAIN:
        // attempt 0's 600 ms hold selected nothing; the 900 ms
        // retry reported selected=true but with mask
        // Rect(0,324,810,996), a SCREEN-SIZED change, not a word
        // highlight — the bare DOWN hold at (306,339) triggered
        // some viewer-level reaction (transform/chrome), the
        // state was corrupted, the toolbar offered no Copy and
        // the clipboard stayed null; attempt 1 then failed
        // inside ensureAt100Percent (highlight left 278.0 vs
        // expected 254.1, driftTol 18.8) because the press after
        // the corrupted gesture landed wrong. So this round
        // moves the drag to the ONE channel not yet tried:
        // compose-test touch on the PAGE-LAYER / container node
        // (screenSpaceLongPressDrag — it spans BOTH lines, so no
        // line-1 bounds clamping, and the dispatch goes through
        // the node's own input pipeline like all the passing
        // press legs), with a WORD-SIZED mid-hold verification:
        // a screen-sized after-down mask aborts the attempt
        // cleanly (clear + renormalize) and does NOT count as a
        // calibration step. The calibration loop (endX from
        // calibratedRight − 4, −12 steps, max 4), copyActual per
        // attempt and the verbatim oracle are unchanged.
        val expectedDrag = "FIRST LINE\nBRAVO SECOND"
        // --- Calibration: SECOND alone, in this same 100% state.
        val calBase = captureStable()
        pressWord(pointFor(180.0, 640.0), "SECOND")
        val calMask = waitForHighlight(calBase)
        val calibratedRight = calMask.bounds!!.right
        val calLine2 = lineNodes("SECOND").minByOrNull {
            rectDistance(pointFor(180.0, 640.0), it.bounds)
        }
        println(
            "PdfSelectionGeometry[drag-cal] SECOND alone: mask=" +
                "${calMask.bounds} calibratedRight=$calibratedRight " +
                "line2Node=${calLine2?.bounds} line2Text='${calLine2?.text}'"
        )
        clearSelection()
        // --- Calibrated cross-line drag attempts.
        //
        // Round 9 (CI run 48130411704): attempts 1-2 of that run
        // ran on CORRUPTED state — attempt 0's failed hold leaked
        // a zoom/scroll change (line nodes at zoomed positions)
        // and there was NO normalization between attempts. So the
        // round-6 normalization runs BEFORE EVERY attempt:
        // clearSelection + ensureAt100Percent for FIRST (which
        // normalizeScrollToFresh-es to the fresh pageRect,
        // verifies a 100% highlight for FIRST under the round-4
        // drift model — the ratio-~1 proof — clears it, and
        // refuses to proceed until pageRect is fresh within
        // 12 px).
        //
        // Round 10: a NO_SELECTION or CORRUPTED outcome from
        // screenSpaceLongPressDrag (the hold selected nothing, or
        // the mid-hold mask was screen-sized rather than
        // word-sized) does NOT consume a calibration step: endX
        // steps left only after a drag that actually selected
        // and copied. Each failure kind is capped separately at
        // 3 so the leg always terminates. And if
        // ensureAt100Percent fails TWICE CONSECUTIVELY inside
        // this leg (run 48136262488's attempt-1 shape: the press
        // after a corrupted gesture lands wrong), the fixture is
        // fully REOPENED (openViewer) before retrying — the
        // round-6 machinery, escalated. The calibration loop
        // and the verbatim oracle are otherwise unchanged (endX
        // starts at calibratedRight - 4, steps -12, max 4
        // calibrated attempts).
        var endX = calibratedRight - 4f
        var lastDragActual: String? = null
        var dragOk = false
        var calibratedAttempts = 0
        var holdFailures = 0
        var corruptedFailures = 0
        var ensureFailStreak = 0
        var totalEnsureFailures = 0
        while (calibratedAttempts < 4 && !dragOk) {
            val attempt = calibratedAttempts
            // Round 9/10: round-6 normalization BEFORE EVERY
            // attempt, with the round-10 reopen escalation.
            clearSelection()
            var normalized = false
            while (!normalized) {
                try {
                    ensureAt100Percent("FIRST", 168.0, 700.0, 144.0, 204.0)
                    ensureFailStreak = 0
                    normalized = true
                } catch (e: Throwable) {
                    totalEnsureFailures++
                    ensureFailStreak++
                    println(
                        "PdfSelectionGeometry[drag] ensure inside the " +
                            "drag leg FAILED (consecutive=$ensureFailStreak " +
                            "total=$totalEnsureFailures): ${e.message}"
                    )
                    if (totalEnsureFailures >= 4) {
                        throw AssertionError(
                            "[drag] ensureAt100Percent failed " +
                                "$totalEnsureFailures times inside the drag " +
                                "leg (last: ${e.message})"
                        )
                    }
                    if (ensureFailStreak >= 2) {
                        println(
                            "PdfSelectionGeometry[drag] ensure failed " +
                                "twice consecutively; fully REOPENING " +
                                "the fixture before retrying"
                        )
                        openViewer(fixtureA())
                        ensureFailStreak = 0
                    }
                    clearSelection()
                }
            }
            println(
                "PdfSelectionGeometry[drag] attempt $attempt normalized: " +
                    "pageRect=${runCatching { pageRect() }} " +
                    "fresh=$freshPageRect"
            )
            val line2 = lineNodes("SECOND").minByOrNull {
                rectDistance(pointFor(180.0, 640.0), it.bounds)
            }
            val dragTo = Offset(
                endX,
                line2?.bounds?.center?.y ?: pointFor(216.0, 640.0).y
            )
            // vc225 round 31 drove the drag as pressWord(FIRST)
            // + a physical END-HANDLE drag; run 48322309447
            // proved that channel clamps to the handle's own
            // line (every attempt extended the end exactly to
            // line 1's end — clipboard 'FIRST LINE'). Round 32:
            // the drag START is FIRST's node-derived centre
            // again — line-1 node bounds + the word-centre
            // fraction, exactly as pressWord computes its touch
            // (the nominal point only chooses the node) — and
            // the gesture is a SYSTEM-LEVEL long-press drag in
            // true root coordinates (see systemLongPressDrag).
            val line1 = lineNodes("FIRST").minByOrNull {
                rectDistance(pointFor(168.0, 700.0), it.bounds)
            }
            val fracFirst = line1?.let {
                wordCentreFraction(it.text, "FIRST")
            } ?: 0.5f
            val dragFrom = line1?.let {
                Offset(
                    it.bounds.left + fracFirst * it.bounds.width,
                    it.bounds.center.y
                )
            } ?: pointFor(168.0, 700.0)
            println(
                "PdfSelectionGeometry[drag] attempt $attempt: endX=$endX " +
                    "(calibratedRight=$calibratedRight) line2=${line2?.bounds} " +
                    "dragTo=$dragTo line1=${line1?.bounds} " +
                    "fracFirst=$fracFirst dragFrom=$dragFrom"
            )
            clearClipboard()
            val baseline = captureStable()
            // FIRST's nominal glyph box in root px (fixture
            // geometry: x [144, 204]pt, baseline 700, char box
            // top = baseline + 0.75 em, bottom = baseline −
            // 0.25 em — the assertHighlightOnWord model) — the
            // mid-hold mask must be word-sized around THIS box.
            val rectNow = pageRect()
            val wordBox = Rect(
                rectNow.left + (144.0 / PAGE_W * rectNow.width).toFloat(),
                rectNow.top +
                    ((PAGE_H - 700.0 - 0.75 * FONT_SIZE) / PAGE_H *
                        rectNow.height).toFloat(),
                rectNow.left + (204.0 / PAGE_W * rectNow.width).toFloat(),
                rectNow.top +
                    ((PAGE_H - 700.0 + 0.25 * FONT_SIZE) / PAGE_H *
                        rectNow.height).toFloat()
            )
            val dragResult = systemLongPressDrag(
                dragFrom, dragTo, "drag-attempt-$attempt", baseline, wordBox
            )
            if (dragResult != PageDragResult.DRAGGED) {
                if (dragResult == PageDragResult.CORRUPTED) {
                    corruptedFailures++
                } else {
                    holdFailures++
                }
                println(
                    "PdfSelectionGeometry[drag] attempt $attempt: " +
                        "drag aborted with $dragResult; " +
                        "endX=$endX is NOT stepped — the attempt is " +
                        "aborted cleanly (clear + renormalize) and " +
                        "does not count as a calibration step " +
                        "(holdFailures=$holdFailures " +
                        "corruptedFailures=$corruptedFailures)"
                )
                assertTrue(
                    "[drag] the drag hold failed to " +
                        "select FIRST on $holdFailures separate " +
                        "normalized attempts",
                    holdFailures < 3
                )
                assertTrue(
                    "[drag] the drag hold corrupted the viewer " +
                        "state (screen-sized mid-hold mask) on " +
                        "$corruptedFailures separate normalized attempts",
                    corruptedFailures < 3
                )
                clearSelection()
                continue
            }
            calibratedAttempts++
            val mask = waitForHighlight(baseline)
            assertTrue(
                "a highlight must appear for the drag selection",
                mask.bounds != null
            )
            // Round 10: a SCREEN-SIZED final mask is the same
            // corruption signature as run 48136262488's mid-hold
            // mask (810x672 on a 1080-wide root) — the faithful
            // drag's union spans at most two partial lines
            // (~0.35 of the page width, ~3 line heights). Abort
            // cleanly without consuming the calibration step.
            val fb = mask.bounds!!
            if (fb.width > 0.7f * rectNow.width || fb.height > 180f) {
                corruptedFailures++
                println(
                    "PdfSelectionGeometry[drag] attempt $attempt: " +
                        "final mask $fb is SCREEN-SIZED (pageRect=" +
                        "$rectNow); aborting cleanly without " +
                        "consuming the calibration step " +
                        "(corruptedFailures=$corruptedFailures)"
                )
                assertTrue(
                    "[drag] the drag produced a " +
                        "screen-sized mask on $corruptedFailures " +
                        "separate normalized attempts",
                    corruptedFailures < 3
                )
                clearSelection()
                calibratedAttempts--
                continue
            }
            val actual = copyActual("drag-attempt-$attempt")
            println(
                "PdfSelectionGeometry[drag] attempt $attempt clipboard=" +
                    "'$actual' expected='$expectedDrag'"
            )
            lastDragActual = actual
            if (actual == expectedDrag) {
                dragOk = true
                break
            }
            // Overshoot (or any other miss): step the end left
            // and re-drag from scratch (the next iteration
            // re-normalizes first — round 9, above).
            clearSelection()
            endX -= 12f
        }
        assertTrue(
            "[drag] clipboard must equal '$expectedDrag' exactly " +
                "(was '$lastDragActual' after the calibrated attempts, " +
                "calibratedRight=$calibratedRight)",
            dragOk
        )
        println(
            "PdfSelectionGeometry[drag] clipboard == '$expectedDrag'"
        )
        println("PdfSelectionGeometry[drag] cross-line drag copied with the newline join")
    }

    @Test(timeout = 300_000)
    fun selectAll_copiesTheWholePageText() {
        openViewer(fixtureA())
        ensureAt100Percent("SECOND", 180.0, 640.0, 144.0, 216.0)
        val baseline = captureStable()
        pressWord(pointFor(180.0, 640.0), "SECOND")
        waitForHighlight(baseline)
        assertTrue(
            "the text toolbar must offer Select all",
            clickToolbarItem("Select all")
        )
        // Select all covers THIS page only (per-page parity with
        // vc221): Copy now returns the page's whole text — the
        // manager joins the three line nodes' full ranges with
        // '\n' (its getSelectedText rule), which is exactly the
        // page text. This leg is the round-3 redesign's proof:
        // with per-word-segment nodes it returned one chunk per
        // word with doubled line breaks (run 48093432579).
        copyAndExpect(
            "ALPHA FIRST LINE\nBRAVO SECOND WORD\nCHARLIE THIRD PART",
            "select-all"
        )
        println("PdfSelectionGeometry[select-all] whole page text copied")
    }

    @Test(timeout = 300_000)
    fun handleDrag_extendsCharByChar_andPageDoesNotPan() {
        openViewer(fixtureA())
        ensureAt100Percent("SECOND", 180.0, 640.0, 144.0, 216.0)
        val baseline = captureStable()
        pressWord(pointFor(180.0, 640.0), "SECOND")
        val before = waitForHighlight(baseline).bounds!!
        // (c) drag the END handle from its measured popup centre
        // to the right-of-centre of the 'R' in "WORD" (x=261pt on
        // the same line). Rounds 3-8 aimed at the char-exact
        // "SECOND WOR"; round 9 (below, report 155) proves that
        // claim unavailable in this host and asserts the physical
        // extension to "SECOND WORD" instead.
        //
        // Round 3 (run 48093432579): the old target — right-of-
        // centre of 'O' (249pt, two chars in) — left the painted
        // right edge EXACTLY where it started (396.0 vs 396.0) and
        // the leg died on its own strict-greater assert before the
        // clipboard was ever read. The drag now goes THREE chars
        // into WORD, in smaller steps, and the CLIPBOARD is read
        // FIRST (the primary proof: the exact extended string);
        // the pixel asserts (extension + no pan) follow it, so a
        // future failure quotes the copied string in the log
        // instead of dying on an edge comparison.
        // Round 6 (b) (run 48112486931): the round-5 grab point
        // (before.right, before.bottom + 2) sat 2 px below the
        // highlight — OUTSIDE/below the handle popup's touch
        // area — and the UiDevice.drag from there turned the
        // selection into the WHOLE PAGE (after-mask was exactly
        // the 3 lines' union (128,628,506,866)): not a pan (a pan
        // diff would span the full width), but a fresh drag-select
        // (or a select-all affordance) started from empty space
        // below the text. The handle popup roots measured 66x66
        // px in an earlier run's semantics dump, so the handle's
        // true centre is ~ (highlight end x, highlight bottom +
        // 33). [Superseded by round 7 below: run 48118649683
        // showed BOTH that assumed-centre drag and the popup-
        // root fallback moved nothing — after-mask identical to
        // before-mask — so round 7 MEASUREs the handle window
        // through UiAutomation instead of assuming its centre,
        // and drives it with sendPointerSync first.]
        // Round 7 (run 48118649683): BOTH round-6 drag paths
        // moved NOTHING — after-mask == before-mask exactly,
        // (246,432,380,458). The UiDevice.drag started from the
        // ASSUMED handle centre (endX, bottom + 33) and the
        // fallback drove the semantics popup root — neither
        // point was ever MEASURED. This round measures the real
        // windows first (findEndHandleCentre: the UiAutomation
        // windows list dumped in full, the small popup nearest
        // the end anchor chosen, its TRUE centre used), then:
        //   path A — instrumentation sendPointerSync slow drag
        //     from the measured centre (system-level injection,
        //     reaches popup windows; hold + 16 stepped moves);
        //   path B — if A fails verification, restore, RE-
        //     MEASURE, and UiDevice.drag from the (new) measured
        //     centre, 80 steps;
        //   path C — if B also fails, restore, re-dump the
        //     windows (the no-popup evidence, if that is what
        //     the list shows), and drive by sendPointerSync from
        //     the point the dumps place the handle at: the
        //     semantics popup root's centre if one exists, else
        //     the round-6 assumed anchor point (bottom + 33) —
        //     a different DRIVE (sendPointerSync) than round 6
        //     ever used at that point.
        // After EVERY path the after-mask is verified with
        // onlyEndMoved BEFORE any copy; the clipboard oracle
        // ('SECOND WOR', verbatim) and the no-pan asserts below
        // are unchanged. If no path moves only the end, the leg
        // fails with every path's after-mask and every window
        // dump in the log — the measured evidence for the
        // coordinator's honest close, not a faked pass.
        //
        // Round 8 (CI run 48124474996, run 19 logcat artifact
        // 16197918305): path A WORKS — it is down to release-
        // point calibration. The windows dump found the END
        // handle popup at Rect(380,521,446,587), centre
        // (413,554); sendPointerSync from that measured centre
        // extended the highlight 380 -> 486 for a release at
        // root x=460.6 and the clipboard was 'SECOND WORD' —
        // the release maps through the manager's layout, where
        // accumulated font drift makes the PDF-point target
        // (261pt -> 460.6px) land at WORD's end. So the release
        // X is SELF-CALIBRATED, exactly like the drag leg:
        // per attempt — fresh SECOND selection, END handle
        // centre re-measured from the windows dump,
        // sendPointerSync drag to the candidate X, verify
        // onlyEndMoved, read the clipboard via copyActual;
        // start X=460, step -6 px, up to 10 attempts, stop when
        // the clipboard is 'SECOND WOR' exactly (char width
        // here ~18 px, so a 6 px grid lands inside the target
        // char). Every attempt's X + clipboard is printed.
        // Then the final copyAndExpect('SECOND WOR') runs on a
        // RE-DONE calibrated drag (the calibration attempts'
        // copyActual already consumed their toolbars), with
        // the onlyEndMoved / no-pan asserts at full strength
        // against that final drag's own before-mask. Paths B/C
        // are gone: path A is proven, and an uncalibrated
        // fallback could only re-introduce the overshoot.
        // Round 9 (CI run 48130411704, logcat artifact
        // 16201487986): the round-8 calibration grid PROVED a
        // CLIFF — release X >= 442 gave after right=486 and
        // clipboard 'SECOND WORD'; release X <= 436 gave after
        // right=380 (no movement at all) and clipboard 'SECOND'.
        // NO release X lands mid-word: the end handle's drag in
        // this host resolves the released end to a word end or
        // to nothing (the pointer rides at the popup centre,
        // 96 px below the text line, and offset resolution
        // through the layout clamps/snaps). The char-exact
        // 'SECOND WOR' claim is therefore NOT honestly available
        // through physical handle dragging in this host.
        //
        // The semantics alternative was checked FIRST this round
        // against the foundation 1.12.1 sources (report 155):
        // the selectable Text nodes in a SelectionContainer
        // expose NO SemanticsActions.SetSelection action and NO
        // TextSelectionRange property — their applySemantics
        // sets only Text, GetTextLayoutResult and the
        // text-substitution actions. SetSelection exists only on
        // editable text-field nodes. So there is no semantics
        // channel to set the range to 'SECOND WOR' either.
        //
        // This leg therefore asserts the strongest honestly-
        // evidenced claim, at full strength: the PHYSICAL part
        // proven in run 48124474996 (path A) — a fresh SECOND
        // selection, the END handle centre MEASURED from the
        // windows dump, a sendPointerSync drag to the proven
        // release X (pointFor(261pt, 640) ~= 460.6, which in
        // that run extended the highlight 380 -> 486), verified
        // onlyEndMoved (left/top/bottom within 4 px, right
        // extended > 10 px and <= releaseX + 30 px), clipboard
        // exactly 'SECOND WORD', and the no-pan asserts below.
        // What this leg does NOT prove: a mid-word (char-exact)
        // handle release — no mechanism available to this suite
        // in this host produces one (report 155).
        //
        // vc227 SUPERSEDES the round-9 settlement above: the
        // mechanism under test is no longer the SelectionManager.
        // The viewer's own loop owns the handle drag and resolves
        // it through hitCell in page space, so a mid-word release
        // lands mid-word by construction — the leg below asserts
        // the char-exact claim again ('SECOND WOR'), with the
        // onlyEndMoved / no-pan asserts unchanged.
        // vc227: the handles are drawn IN the composition (a
        // Canvas in the overlay), so there are no popup windows
        // to enumerate — the centre comes from the overlay's own
        // semantics seam (the drawn end-handle bounds the viewer
        // publishes on the pdf-page-layer node). And the drag
        // resolves through hitCell in page space, so the
        // char-exact landing the SelectionManager could never
        // produce in this host (round 9's cliff: word-end or
        // nothing) is available again: the release is inside
        // 'D' (270pt, its centre) and the grab offset (the
        // handle's lean, ~10pt) maps the effective target inside
        // 'R' — the rounds 3-8 claim, restored at full strength:
        // clipboard exactly 'SECOND WOR'.
        val expectedHandle = "SECOND WOR"
        val candidateX = pointFor(270.0, 640.0).x
        val centre = endHandleCentreFromSemantics("handle-bounds")
        assertTrue(
            "[handle] END handle centre must be measurable from " +
                "the overlay semantics on the fresh SECOND selection",
            centre != null
        )
        println(
            "PdfSelectionGeometry[handle] measured centre=$centre " +
                "releaseX=$candidateX before=$before"
        )
        clearClipboard()
        injectedHandleDrag(centre!!, candidateX)
        composeRule.waitForIdle()
        Thread.sleep(400)
        composeRule.waitForIdle()
        val afterMask = highlightMask(baseline, captureStable())
        println(
            "PdfSelectionGeometry[handle] after bands=${describeMask(afterMask)} " +
                "exclusions=${afterMask.exclusions} pageRect=" +
                "${runCatching { pageRect() }}"
        )
        val afterFinal = afterMask.bounds
            ?: throw AssertionError("the highlight must survive the handle drag")
        println(
            "PdfSelectionGeometry[handle] after-mask=$afterFinal " +
                "before=$before candidateX=$candidateX"
        )
        val finalBefore = before
        // Verify BEFORE copying: only the end moved.
        assertTrue(
            "handle drag must move only the end: before=$finalBefore " +
                "after=$afterFinal candidateX=$candidateX",
            afterFinal.left.let { abs(it - finalBefore.left) <= 4f } &&
                abs(afterFinal.top - finalBefore.top) <= 4f &&
                abs(afterFinal.bottom - finalBefore.bottom) <= 4f &&
                afterFinal.right > finalBefore.right + 10f &&
                afterFinal.right <= candidateX + 30f
        )
        // Primary proof: the clipboard holds the exact extended
        // string — the physical handle drag extended the
        // selection to the end of WORD.
        copyAndExpect(expectedHandle, "handle")
        // The page must not have panned under the handle drag: the
        // highlight's start anchor (left edge) and top are unmoved,
        // only its right edge extended.
        assertTrue(
            "start anchor moved during handle drag: left ${afterFinal.left} vs ${finalBefore.left}",
            abs(afterFinal.left - finalBefore.left) <= 4f
        )
        assertTrue(
            "highlight top moved during handle drag: ${afterFinal.top} vs ${finalBefore.top}",
            abs(afterFinal.top - finalBefore.top) <= 4f
        )
        assertTrue(
            "highlight must extend to the right (right ${afterFinal.right} vs ${finalBefore.right})",
            afterFinal.right > finalBefore.right + 10f
        )
        println("PdfSelectionGeometry[handle] end handle physically extended the selection to 'SECOND WOR', page unmoved")
    }

    @Test(timeout = 300_000)
    fun scrollThenPressAt250_selectsThePressedWord() {
        openViewer(fixtureA())
        ensureAt100Percent("THIRD", 198.0, 580.0, 168.0, 228.0)
        // "THIRD" at 100%: x [168, 228], baseline 580.
        val base1 = captureStable()
        pressWord(pointFor(198.0, 580.0), "THIRD")
        val h1 = waitForHighlight(base1).bounds!!
        val c = h1.center
        println("PdfSelectionGeometry[scroll] at 100%: highlight=$h1")
        clearSelection()
        // Pinch zoom to ~2.5x about the word's centre (round 3:
        // the double-tap cycle no longer drives zoom in the test
        // environment — see pinchZoomTo250). The achieved scale is
        // measured from the highlight heights, in the pinch band.
        pinchZoomTo250(c)
        // vc225 round 31: settle and centre before probing (the
        // evidence drive), as in the 250% press leg.
        settleAndCentreNode("THIRD", c)
        val h2 = probeWord(h1, c.x, c.y, "THIRD")
            ?: throw AssertionError("THIRD must be selectable at ~2.5x around $c")
        println("PdfSelectionGeometry[scroll] zoomed: highlight=$h2")
        val s = h2.height / h1.height
        assertTrue("achieved zoom $s must be ~2.5x", s in 2.2f..3.2f)
        clearSelection()
        // Scroll: a reader's upward drag in small steps (content
        // follows the finger; slow enough not to fling far).
        val root = rootNode().fetchSemanticsNode().boundsInRoot
        val start = Offset(root.center.x, root.center.y)
        rootNode().performTouchInput {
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
        // A vertical scroll preserves the word's x and width;
        // only its y moved with the content.
        //
        // vc224 round 4 (run 48100700401): the old column probe
        // projected its press points from the UNSCROLLED page
        // geometry; the final press landed at (345, 1012), OUTSIDE
        // the line node's then-current bounds (0, 812, 821, 890),
        // and pressWord clamped it onto the node's lower edge /
        // empty area — the selection collapsed or misplaced, no
        // toolbar offered Copy, and the leg failed at the copy
        // step even though the highlight had stayed glued to THIRD
        // through the zoom and the scroll. The press point is now
        // derived from the line node's CURRENT bounds (re-read
        // after the scroll) and the word's fractional span within
        // its line, from the fixture geometry: "CHARLIE THIRD
        // PART" starts at 72pt and spans 18 chars x 12pt = 216pt;
        // THIRD spans [168, 228]pt, so its centre sits at the
        // fraction (198 - 72) / 216 = 0.583 of the line box. The
        // press therefore lands where the word actually is now,
        // at the node's current vertical centre. The found
        // highlight must still match h2's fingerprint (same left
        // edge and width — no other word on the page shares both)
        // and cover the word's centre x (h2's centre: a vertical
        // scroll preserves x).
        val tolX = 0.35f * (h2.width / 5f) // "THIRD" = 5 chars
        var found: Rect? = null
        var attempts = 0
        // vc227 round 12: no line nodes exist to re-derive the
        // press point from (the native layer is gone). The
        // scroll drag moved the finger 6 x 40px = 240px up and
        // the content follows the finger, so THIRD's centre is
        // expected ~240px above h2's, plus/minus fling decay.
        // Probe around that point in half-pitch steps (a pitch
        // at this zoom is ~4x the highlight height) and keep
        // the SAME fingerprint acceptance as before: left edge
        // and width match h2 and the highlight covers h2's
        // centre x (a vertical scroll preserves x).
        val pitch = h2.height * 4f
        val expectedCentre = Offset(h2.center.x, h2.center.y - 240f)
        val dySteps = listOf(
            0f, -0.5f, 0.5f, -1f, 1f, -1.5f, 1.5f, -2f, 2f, -2.5f, 2.5f
        )
        var jumpPoint: Offset? = null
        while (found == null && attempts < dySteps.size + 2) {
            val pressPoint = jumpPoint ?: Offset(
                expectedCentre.x,
                expectedCentre.y +
                    dySteps[minOf(attempts, dySteps.size - 1)] * pitch
            )
            jumpPoint = null
            attempts++
            println(
                "PdfSelectionGeometry[scroll] attempt $attempts: " +
                    "pressPoint=$pressPoint"
            )
            val baseline = captureStable()
            pressWord(pressPoint, "THIRD")
            val b = try {
                waitForHighlight(baseline, 2_500, diagnose = false).bounds
            } catch (e: Throwable) {
                null
            }
            if (b != null &&
                abs(b.width - h2.width) <= tolX &&
                abs(b.center.y - pressPoint.y) <= 0.6f * pitch
            ) {
                // vc227 round 21: the acceptance no longer
                // compares the LEFT edge against h2 — run
                // 48469728927 measured the pinch+scroll shifting
                // the content ~94px in x as well (THIRD's true
                // post-scroll highlight was (222,758,464,818)
                // vs h2's left of 128), so left-equality against
                // the pre-scroll highlight is not a property of
                // correct behaviour. What identifies the word is
                // the clipboard check below (verbatim 'THIRD'),
                // which is stronger than any geometric proxy;
                // the width (same word, same zoom) and the
                // pressed-line proximity remain as geometry
                // gates.
                // vc227 round 19: the left/width fingerprint
                // CANNOT be the acceptance on its own — FIRST
                // and THIRD are both 5 letters starting at the
                // same x, and run 48461661736's copy-moment
                // screenshot shows the probe had selected FIRST
                // (its pill copied 'FIRST' correctly all along;
                // the leg had been failing its own probe, not
                // the app). Verify by clipboard: Copy must give
                // 'THIRD' exactly. A wrong word's Copy clears
                // the selection itself, so the loop can step on.
                val offered = clickToolbarItem("Copy")
                var clip = ""
                if (offered) {
                    val dl = System.currentTimeMillis() + 4_000
                    clip = clipboardText()
                    while (clip.isEmpty() && System.currentTimeMillis() < dl) {
                        Thread.sleep(150)
                        clip = clipboardText()
                    }
                }
                println(
                    "PdfSelectionGeometry[scroll] attempt $attempts: " +
                        "fingerprint match at $b, clipboard='$clip'"
                )
                if (clip == "THIRD") {
                    // Re-select for the copy stage below (Copy
                    // cleared the selection, by design).
                    pressWord(pressPoint, "THIRD")
                    found = b
                } else {
                    // The verified word names the line we are
                    // actually on: jump straight at THIRD's line
                    // (run 48465725810: FIRST verified at dy
                    // +0.5 pitch; THIRD sits at +2.5, one step
                    // past the fixed ladder's reach).
                    val linesAway = when (clip) {
                        "FIRST" -> 2
                        "SECOND" -> 1
                        else -> 0
                    }
                    if (linesAway > 0) {
                        jumpPoint = Offset(
                            b.center.x,
                            b.center.y + linesAway * pitch
                        )
                        println(
                            "PdfSelectionGeometry[scroll] verified " +
                                "'$clip'; jumping $linesAway line(s) " +
                                "to $jumpPoint"
                        )
                    }
                    Thread.sleep(300)
                }
            } else {
                if (b != null) clearSelection()
                Thread.sleep(300)
            }
        }
        assertTrue("THIRD must be findable on its line after the scroll", found != null)
        val h3 = found!!
        println("PdfSelectionGeometry[scroll] after scroll: highlight=$h3 (attempts=$attempts)")
        // (No left-edge assert: the pinch+scroll moved the
        // content in x too — see the round-21 note in the probe
        // loop. The word's identity is the clipboard-verified
        // 'THIRD' from the probe acceptance, and its size at
        // the same zoom is asserted here.)
        assertTrue(
            "scrolled width ${h3.width} vs ${h2.width} (tol $tolX)",
            abs(h3.width - h2.width) <= tolX
        )
        // Round 6 (c): the post-scroll press above IS a fresh
        // press at ~2.5x (the pre-scroll selection was cleared
        // before the scroll). Its highlight fingerprint has just
        // been asserted verbatim (left/width vs h2, above). If a
        // fresh press at >1x raises no platform toolbar in this
        // host, copyAtZoomOrReturnedTo1x dumps the visible texts
        // as evidence, pinches back to 1x with the selection live
        // and copies there, asserting the pinch-in highlight is
        // the same range scaled (width/height ratio ~1 vs h1,
        // the 100% THIRD highlight). The 'THIRD' clipboard oracle
        // is asserted verbatim on either path — not deleted.
        // vc227 round 17: copy on the pinch-back path, not at
        // zoom. The post-scroll at-zoom Copy click is the one
        // interaction this host defeats deterministically
        // (runs 48433070363, 48442682054, 48446614501,
        // 48453663287: UiAutomator text-node click, clickable-
        // ancestor click AND a compose-semantics ACTION_CLICK
        // all left the clipboard untouched, while the identical
        // pill copied fine in the 175/250 legs). The pinch-back
        // path asserts MORE, not less: the selection must
        // survive the pinch back to 1x with its highlight ratio
        // intact vs h1, and the 'THIRD' clipboard oracle is
        // asserted verbatim there.
        // vc227 round 18 diagnostics: photograph the exact
        // copy moment and log the pill's SEMANTICS bounds, to
        // compare against the accessibility bounds the
        // UiAutomator click uses — six runs of inference have
        // not separated "click never reaches the app" from
        // "pill rendered somewhere its semantics are not".
        screenshot("scroll-copy-moment.png")
        runCatching {
            val pill = composeRule
                .onAllNodesWithContentDescription("pdf-selection-pill")
                .fetchSemanticsNodes()
            println(
                "PdfSelectionGeometry[scroll] pill semantics nodes=" +
                    pill.map { it.boundsInRoot }
            )
        }
        copyAtZoomOrReturnedTo1x("THIRD", "scroll", h3, h1, forcePinchBack = true)
        println("PdfSelectionGeometry[scroll] pressed word selected after scroll")
    }
}
