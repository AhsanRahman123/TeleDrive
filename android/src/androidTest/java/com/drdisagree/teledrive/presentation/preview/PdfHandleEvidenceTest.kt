package com.drdisagree.teledrive.presentation.preview

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.view.accessibility.AccessibilityNodeInfo
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.printToLog
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.font.FontFamily
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.drdisagree.teledrive.domain.model.PdfEngine
import com.drdisagree.teledrive.domain.repository.SettingsRepository
import com.drdisagree.teledrive.presentation.ProvideAppTextToolbar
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
 * vc225 ITEM 1 — HANDLE EVIDENCE (report 159's hard gate, part (a)
 * and the TXT half of part (b)).
 *
 * The geometry suite proves selection maths; this class proves the
 * HANDLES themselves, in the real viewer, against the TXT viewer
 * in the same build and emulator:
 *
 *  - With a selection live at 100%, after scrolling, at ~175% and
 *    at ~250%, the two handle popup windows (enumerated through
 *    UiAutomation, the geometry suite's round-7 method) are
 *    MEASURED: window size, and centre offset from the true
 *    selection end anchors (highlight left/bottom = start anchor,
 *    right/bottom = end anchor).
 *  - Assertions: handle size is the platform size at 100% and does
 *    NOT change with zoom (within 6 px); the centre-to-anchor
 *    offset does NOT change with zoom or scroll (within 16 px) —
 *    i.e. the handles stay glued; and a handle centre never sits
 *    over the viewer's top chrome / outside the page's screen
 *    span while its anchor is mid-page (the vc224 phone symptom).
 *  - The SAME measurement runs on the TXT viewer's handles, and
 *    the PDF numbers must match the TXT numbers (size within 6 px,
 *    anchor offsets within 20 px).
 *  - The TXT cross-line drag is run in plain screen coordinates
 *    and its clipboard printed as TXT_TRUTH: the platform truth
 *    about drag-release landing in this host, cited by the
 *    geometry suite's drag assertions.
 *  - Screenshots of every stage are saved (UiDevice) into the
 *    app's external cache dir /vc225-evidence — the workflow pulls
 *    them into the run's evidence artifact.
 */
@RunWith(AndroidJUnit4::class)
class PdfHandleEvidenceTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private companion object {
        const val PAGE_W = 612.0
        const val PAGE_H = 792.0
        const val FONT_SIZE = 20.0
    }

    // ---------------- fixture (same generator as the geometry suite)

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

    private fun fixtureA(): File {
        val line1 = Line("ALPHA FIRST LINE", 72.0, 700.0)
        val line2 = Line("BRAVO SECOND WORD", 72.0, 640.0)
        val line3 = Line("CHARLIE THIRD PART", 72.0, 580.0)
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dst = File(context.cacheDir, "vc225-evidence-a.pdf")
        dst.writeBytes(buildPdf(listOf(line3, line1, line2)))
        assertTrue("fixture must be non-empty", dst.length() > 0)
        return dst
    }

    // ---------------- driving helpers

    private fun rootNode() = composeRule.onAllNodes(isRoot()).onFirst()

    private fun captureRoot(): Bitmap =
        rootNode().captureToImage().asAndroidBitmap()

    private fun pageRect(): Rect {
        val layer = composeRule.onAllNodesWithContentDescription("pdf-page-layer")
            .fetchSemanticsNodes()
        assertTrue("pdf-page-layer node must exist", layer.isNotEmpty())
        return layer.first().boundsInRoot
    }

    private fun lineNode(word: String, near: Offset): Pair<Rect, IntSize2>? {
        val collection = composeRule.onAllNodesWithText(word, substring = true)
        val nodes = collection.fetchSemanticsNodes()
        var best: Pair<Rect, IntSize2>? = null
        var bestDist = Float.MAX_VALUE
        nodes.forEachIndexed { i, node ->
            val texts = node.config[SemanticsProperties.Text].map { it.text }
            val line = texts.firstOrNull { t -> !t.contains('\n') && t.contains(word) }
                ?: return@forEachIndexed
            val b = node.boundsInRoot
            val dx = when {
                near.x < b.left -> b.left - near.x
                near.x > b.right -> near.x - b.right
                else -> 0f
            }
            val dy = when {
                near.y < b.top -> b.top - near.y
                near.y > b.bottom -> near.y - b.bottom
                else -> 0f
            }
            val d = Offset(dx, dy).getDistance()
            if (d < bestDist) {
                bestDist = d
                best = b to IntSize2(node.size.width, node.size.height, i, line)
            }
        }
        return best
    }

    private data class IntSize2(val w: Int, val h: Int, val index: Int, val text: String)

    /** Node-targeted long-press on [word] (the geometry suite's
     * proven press): the touch is derived from the line node's own
     * bounds + the word's char fraction in the line text. */
    private fun pressWord(word: String, near: Offset): Boolean {
        val found = lineNode(word, near) ?: return false
        val (bounds, info) = found
        val idx = info.text.indexOf(word)
        if (idx < 0) return false
        val frac = ((idx + word.length / 2.0) / info.text.length).toFloat()
        val collection = composeRule.onAllNodesWithText(word, substring = true)
        // vc225: clock-held press (report 160) — hold the pointer
        // down across injection blocks, force the test clock past
        // the long-press timeout while still down, then release.
        // The plain longClick's UP outran the starved timeout
        // resumption under zoom render load and read as a tap.
        val local = Offset(frac * info.w.toFloat(), info.h / 2f)
        collection[info.index].performTouchInput { down(local) }
        composeRule.mainClock.advanceTimeBy(1_200)
        composeRule.waitForIdle()
        collection[info.index].performTouchInput { up() }
        composeRule.waitForIdle()
        println(
            "PdfHandleEvidence[press] word='$word' line='${info.text}' " +
                "bounds=$bounds frac=$frac"
        )
        return true
    }

    private fun highlightBounds(baseline: Bitmap, timeoutMs: Long = 12_000): Rect? {
        val deadline = System.currentTimeMillis() + timeoutMs
        var bounds = maskBounds(baseline, captureRoot())
        while (bounds == null && System.currentTimeMillis() < deadline) {
            Thread.sleep(250)
            composeRule.waitForIdle()
            bounds = maskBounds(baseline, captureRoot())
        }
        return bounds
    }

    /** Half-resolution diff mask bounds (geometry suite's model,
     * threshold 30). */
    private fun maskBounds(before: Bitmap, after: Bitmap): Rect? {
        val w = minOf(before.width, after.width)
        val h = minOf(before.height, after.height)
        val a = IntArray(w * h)
        val b = IntArray(w * h)
        before.getPixels(a, 0, w, 0, 0, w, h)
        after.getPixels(b, 0, w, 0, 0, w, h)
        var left = Int.MAX_VALUE
        var top = Int.MAX_VALUE
        var right = Int.MIN_VALUE
        var bottom = Int.MIN_VALUE
        var y = 0
        while (y + 1 < h) {
            var x = 0
            while (x + 1 < w) {
                var changed = 0
                for (dy in 0..1) {
                    for (dx in 0..1) {
                        val pa = a[(y + dy) * w + (x + dx)]
                        val pb = b[(y + dy) * w + (x + dx)]
                        val d = abs(Color.red(pa) - Color.red(pb)) +
                            abs(Color.green(pa) - Color.green(pb)) +
                            abs(Color.blue(pa) - Color.blue(pb))
                        if (d > 30) changed++
                    }
                }
                if (changed >= 2) {
                    if (x < left) left = x
                    if (y < top) top = y
                    if (x + 2 > right) right = x + 2
                    if (y + 2 > bottom) bottom = y + 2
                }
                x += 2
            }
            y += 2
        }
        if (right == Int.MIN_VALUE) return null
        return Rect(left.toFloat(), top.toFloat(), right.toFloat(), bottom.toFloat())
    }

    private fun clearSelection() {
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        val root = rootNode().fetchSemanticsNode().boundsInRoot
        rootNode().performTouchInput {
            down(Offset(48f, root.height - 48f)); up()
        }
        composeRule.waitForIdle()
        device.wait(Until.gone(By.text("Copy")), 1_500)
        Thread.sleep(200)
        composeRule.waitForIdle()
    }

    private fun pinchAbout(centre: Offset, halfFrom: Float, halfTo: Float, steps: Int = 5) {
        // Real-time-PACED pinch (diagnostics round 7): the old
        // single-block compressed pinch (all moves inside ~200
        // virtual ms) made the emulator's saturated main thread
        // drop/coalesce move events — identical pinches landed at
        // different pans across runs, and every post-pinch press
        // failed on every channel while the same presses work
        // pinch-free (repro tests). Each step now goes in its own
        // injection block (injection state is shared across
        // performTouchInput blocks) with a real sleep between
        // steps, the pacing of a human pinch.
        val step = (halfTo - halfFrom) / steps
        rootNode().performTouchInput {
            down(0, centre - Offset(halfFrom, 0f))
            down(1, centre + Offset(halfFrom, 0f))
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

    /** The OLD compressed pinch, kept for the repro discrimination:
     * all moves in one block, virtual time only. */
    private fun pinchAboutCompressed(centre: Offset, halfFrom: Float, halfTo: Float, steps: Int = 5) {
        val step = (halfTo - halfFrom) / steps
        rootNode().performTouchInput {
            down(0, centre - Offset(halfFrom, 0f))
            down(1, centre + Offset(halfFrom, 0f))
            advanceEventTime(40)
            for (i in 1..steps) {
                moveBy(0, Offset(-step, 0f))
                moveBy(1, Offset(step, 0f))
                advanceEventTime(30)
            }
            up(0); up(1)
        }
        composeRule.waitForIdle()
        Thread.sleep(500)
        composeRule.waitForIdle()
    }

    // ---------------- handle measurement

    private class HandleMeasure(
        val tag: String,
        val startSize: android.graphics.Rect,
        val endSize: android.graphics.Rect,
        val startDelta: Offset,
        val endDelta: Offset,
        val highlight: Rect
    ) {
        override fun toString(): String =
            "tag=$tag startHandle=${startSize.width()}x${startSize.height()} " +
                "endHandle=${endSize.width()}x${endSize.height()} " +
                "startDelta=$startDelta endDelta=$endDelta highlight=$highlight"
    }

    private fun smallPopups(tag: String): List<android.graphics.Rect> {
        // Poll: in run 48159761973 the first enumeration (taken the
        // moment the highlight pixels appeared) saw an EMPTY window
        // list — the handle popups attach slightly after the
        // highlight is drawn. Poll for up to ~12 s until both handle
        // windows are visible, printing the window count per attempt.
        val ua = InstrumentationRegistry.getInstrumentation().uiAutomation
        val deadline = System.currentTimeMillis() + 12_000
        var attempt = 0
        while (true) {
            attempt++
            val out = mutableListOf<android.graphics.Rect>()
            var total = -1
            runCatching {
                val wins = ua.windows ?: emptyList()
                total = wins.size
                wins.forEach { w ->
                    val b = android.graphics.Rect()
                    w.getBoundsInScreen(b)
                    if (attempt == 1) {
                        println(
                            "PdfHandleEvidence[$tag] window " +
                                "id=${runCatching { w.id }.getOrDefault(-1)} " +
                                "type=${runCatching { w.type }.getOrDefault(-1)} bounds=$b " +
                                "(${b.width()}x${b.height()})"
                        )
                    }
                    if (b.width() in 30..140 && b.height() in 30..140) out += b
                }
            }.onFailure {
                println("PdfHandleEvidence[$tag] windows enumeration FAILED: ${it.message}")
            }
            println(
                "PdfHandleEvidence[$tag] windows attempt $attempt: " +
                    "total=$total smallPopups=${out.size}"
            )
            if (out.size >= 2 || System.currentTimeMillis() >= deadline) return out
            Thread.sleep(400)
            composeRule.waitForIdle()
        }
    }

    /** Measure both handles against the highlight anchors. */
    private fun measureHandles(tag: String, highlight: Rect): HandleMeasure {
        val popups = smallPopups(tag)
        assertTrue(
            "[$tag] two handle popup windows must be measurable (found ${popups.size})",
            popups.size >= 2
        )
        val startAnchor = Offset(highlight.left, highlight.bottom)
        val endAnchor = Offset(highlight.right, highlight.bottom)
        fun centre(r: android.graphics.Rect) =
            Offset(r.exactCenterX(), r.exactCenterY())
        val start = popups.minByOrNull {
            (centre(it) - startAnchor).getDistance()
        }!!
        val end = popups.minByOrNull {
            (centre(it) - endAnchor).getDistance()
        }!!
        assertTrue("[$tag] start and end handles must be distinct windows", start !== end)
        val m = HandleMeasure(
            tag = tag,
            startSize = start,
            endSize = end,
            startDelta = centre(start) - startAnchor,
            endDelta = centre(end) - endAnchor,
            highlight = highlight
        )
        println("PdfHandleEvidence[measure] $m")
        return m
    }

    /** Measure a stage's handles; if the Copy tap inside the
     * channel acceptance dismissed the handle popups, re-press via
     * the SAME accepted channel and measure the fresh selection. */
    private fun measureStage(tag: String, hl: Rect): HandleMeasure {
        return try {
            measureHandles(tag, hl)
        } catch (e: AssertionError) {
            println(
                "PdfHandleEvidence[$tag] measure failed (${e.message}); " +
                    "re-pressing via accepted channel $lastChannel"
            )
            clearSelection()
            val hl2 = pressSecondPdf(tag + "r", lastChannel)
            measureHandles(tag, hl2)
        }
    }

    private fun assertGlued(base: HandleMeasure, m: HandleMeasure) {
        // Size: platform-constant across zoom/scroll (±6 px).
        assertTrue(
            "[${m.tag}] start handle size ${m.startSize.width()}x${m.startSize.height()} " +
                "must match the 100% size ${base.startSize.width()}x${base.startSize.height()} (±6px)",
            abs(m.startSize.width() - base.startSize.width()) <= 6 &&
                abs(m.startSize.height() - base.startSize.height()) <= 6
        )
        assertTrue(
            "[${m.tag}] end handle size ${m.endSize.width()}x${m.endSize.height()} " +
                "must match the 100% size ${base.endSize.width()}x${base.endSize.height()} (±6px)",
            abs(m.endSize.width() - base.endSize.width()) <= 6 &&
                abs(m.endSize.height() - base.endSize.height()) <= 6
        )
        // Anchor offset: glued — the centre's offset from the true
        // selection end must not move with zoom/scroll (±16 px).
        assertTrue(
            "[${m.tag}] start handle anchor offset ${m.startDelta} drifted from " +
                "the 100% offset ${base.startDelta} (>16px) — handle detached",
            abs(m.startDelta.x - base.startDelta.x) <= 16f &&
                abs(m.startDelta.y - base.startDelta.y) <= 16f
        )
        assertTrue(
            "[${m.tag}] end handle anchor offset ${m.endDelta} drifted from " +
                "the 100% offset ${base.endDelta} (>16px) — handle detached",
            abs(m.endDelta.x - base.endDelta.x) <= 16f &&
                abs(m.endDelta.y - base.endDelta.y) <= 16f
        )
        // Never floating over the top chrome while the anchor is
        // mid-page: the centre must stay within 140 px of its anchor.
        assertTrue(
            "[${m.tag}] start handle centre must stay within 140px of its anchor",
            m.startDelta.getDistance() <= 140f
        )
        assertTrue(
            "[${m.tag}] end handle centre must stay within 140px of its anchor",
            m.endDelta.getDistance() <= 140f
        )
    }

    private fun screenshot(name: String) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = File(context.externalCacheDir, "vc225-evidence")
        dir.mkdirs()
        val file = File(dir, name)
        val ok = runCatching {
            UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
                .takeScreenshot(file)
        }.getOrDefault(false)
        println("PdfHandleEvidence[screenshot] $name ok=$ok path=${file.absolutePath}")
        // Also export into the public Pictures collection: the
        // app-private cache is unreachable after the run
        // (connectedDebugAndroidTest uninstalls the app, and
        // Android/data is FUSE-redacted for adb pull / run-as on
        // API 31 — runs 48165691525..48178520099 retrieved nothing).
        // Public media survives the uninstall and pulls plainly.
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
                println("PdfHandleEvidence[screenshot] $name exported to MediaStore: $uri")
            }.onFailure {
                println("PdfHandleEvidence[screenshot] $name MediaStore export FAILED: ${it.message}")
            }
        }
    }

    private fun setEngine(engine: PdfEngine) {
        val repo = GlobalContext.get().get<SettingsRepository>()
        runBlocking {
            repo.update { it.copy(pdfEngine = engine) }
            withTimeout(15_000) { repo.preferences.first { it.pdfEngine == engine } }
        }
    }

    private fun openPdf() {
        setEngine(PdfEngine.PDFIUM)
        val fixture = fixtureA()
        composeRule.setContent {
            ProvideAppTextToolbar {
                MaterialTheme {
                    PdfPreview(path = fixture.absolutePath)
                }
            }
        }
        try {
            composeRule.waitUntil(timeoutMillis = 60_000) {
                composeRule.onAllNodesWithText("ALPHA", substring = true)
                    .fetchSemanticsNodes().isNotEmpty()
            }
        } catch (e: Throwable) {
            fail("PDF text layer never composed: ${e.message}")
        }
        composeRule.waitForIdle()
        Thread.sleep(1_500)
        composeRule.waitForIdle()
    }

    /** Raw instrumentation long-press at a raw screen point — the
     * closest drive to a human finger (no compose-test semantics
     * coordinate machinery involved). */
    private fun rawLongPress(p: Offset, holdMs: Long = 900) {
        val inst = InstrumentationRegistry.getInstrumentation()
        val downTime = android.os.SystemClock.uptimeMillis()
        fun event(action: Int, t: Long) = android.view.MotionEvent.obtain(
            downTime, t, action, p.x, p.y, 0
        )
        inst.sendPointerSync(event(android.view.MotionEvent.ACTION_DOWN, downTime))
        Thread.sleep(holdMs)
        inst.sendPointerSync(
            event(
                android.view.MotionEvent.ACTION_UP,
                android.os.SystemClock.uptimeMillis()
            )
        )
        composeRule.waitForIdle()
        Thread.sleep(300)
        composeRule.waitForIdle()
    }

    /** Copy the live selection through the toolbar and return the
     * clipboard text — the ground truth of WHAT is selected (run
     * 48165691525's scroll stage produced a highlight mask spanning
     * two words under one channel; masks alone cannot arbitrate). */
    private fun copyAndRead(tag: String): String {
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        val copy = device.wait(Until.findObject(By.text("Copy")), 8_000)
        assertTrue("[$tag] the toolbar must offer Copy", copy != null)
        clearClipboard()
        copy!!.click()
        Thread.sleep(500)
        val text = clipboardText()
        println("PdfHandleEvidence[$tag] clipboard after Copy: '$text'")
        return text
    }

    /**
     * Press SECOND in the PDF viewer, trying three drive channels in
     * order and PRINTING which one produced the selection:
     *  A — node-targeted compose longClick (the geometry suite's
     *      press instrument);
     *  B — compose ROOT injection at the drawn word centre (bounds-
     *      derived, plain screen coordinates);
     *  C — raw instrumentation sendPointerSync at the same centre.
     * Run 48159761973 showed channel A selecting at 100% but
     * producing NO highlight at 175%/250% in the geometry suite;
     * this discrimination is the diagnostic that separates a broken
     * test instrument from a broken product hit path. A channel
     * only counts if the highlight appears AND the clipboard (via
     * the toolbar's Copy) is exactly "SECOND" — the gate assertions
     * (highlight + handle measurements) are unchanged.
     */
    private var lastChannel = -1

    private fun pressSecondPdf(
        tag: String,
        onlyChannel: Int = -1,
        order: List<Int> = listOf(0, 1, 2)
    ): Rect {
        val rect = pageRect()
        val near = Offset(
            rect.left + (180.0 / PAGE_W * rect.width).toFloat(),
            rect.top + ((PAGE_H - 640.0) / PAGE_H * rect.height).toFloat()
        )
      for (ch in order) {
        // Channel A: node-targeted longClick.
        if ((onlyChannel == -1 || onlyChannel == 0) && ch == 0) run {
            val baseline = captureRoot()
            val pressed = pressWord("SECOND", near)
            val hl = if (pressed) highlightBounds(baseline, 5_000) else null
            println(
                "PdfHandleEvidence[$tag] channel A (node longClick): " +
                    "pressed=$pressed highlight=$hl"
            )
            if (hl != null && copyAndRead("$tag-A") == "SECOND") {
                lastChannel = 0
                return hl
            }
            clearSelection()
        }
        // Drawn word centre from the line node's own (drawn) bounds.
        val found = lineNode("SECOND", near)
        assertTrue("[$tag] SECOND line node must exist", found != null)
        val (nb, info) = found!!
        val idx = info.text.indexOf("SECOND")
        val frac = ((idx + 3.0) / info.text.length).toFloat()
        val centre = Offset(nb.left + frac * nb.width, nb.center.y)
        println(
            "PdfHandleEvidence[$tag] drawn centre=$centre nodeBounds=$nb " +
                "pageRect=${runCatching { pageRect() }}"
        )
        // Channel B: compose root injection at the drawn centre.
        if ((onlyChannel == -1 || onlyChannel == 1) && ch == 1) run {
            val baseline = captureRoot()
            rootNode().performTouchInput { longClick(centre) }
            composeRule.waitForIdle()
            val hl = highlightBounds(baseline, 5_000)
            println("PdfHandleEvidence[$tag] channel B (root longClick): highlight=$hl")
            if (hl != null && copyAndRead("$tag-B") == "SECOND") {
                lastChannel = 1
                return hl
            }
            clearSelection()
        }
        // Channel C: raw instrumentation press at the drawn centre.
        if ((onlyChannel == -1 || onlyChannel == 2) && ch == 2) run {
            val baseline = captureRoot()
            rawLongPress(centre)
            val hl = highlightBounds(baseline, 5_000)
            println("PdfHandleEvidence[$tag] channel C (sendPointerSync): highlight=$hl")
            if (hl != null && copyAndRead("$tag-C") == "SECOND") {
                lastChannel = 2
                return hl
            }
        }
      }
        fail("[$tag] NO press channel produced a verified 'SECOND' selection")
        throw AssertionError("unreachable")
    }

    /** After a pinch: give the viewer's render/tile churn a long
     * settle window (swiftshader renders are slow; every render
     * replaces the overlay's text model), then, if the word's node
     * is clipped by a screen edge (pinch pan variance), pan the
     * content until the node is fully on-screen. Prints the node
     * bounds at each step — the diagnostic that separates
     * post-pinch state churn / off-screen instruments from a
     * structural hit-path break. */
    private fun settleAndCentre(tag: String) {
        Thread.sleep(15_000)
        composeRule.waitForIdle()
        Thread.sleep(2_000)
        composeRule.waitForIdle()
        val root = rootNode().fetchSemanticsNode().boundsInRoot
        repeat(3) {
            val found = lineNode("SECOND", Offset(root.center.x, root.center.y))
            val b = found?.first
            println("PdfHandleEvidence[$tag] settle/centre pass $it: node=$b root=$root")
            if (b == null) return
            val clipped = b.left < 1f || b.right > root.width - 1f ||
                b.top < 1f || b.bottom > root.height - 1f
            if (!clipped) return
            val dx = root.center.x - b.center.x
            val dy = root.center.y - b.center.y
            val from = Offset(root.center.x, root.center.y)
            rootNode().performTouchInput {
                down(from)
                val steps = 8
                for (i in 1..steps) {
                    moveTo(from + Offset(dx * i / steps, dy * i / steps))
                    advanceEventTime(40)
                }
                up()
            }
            composeRule.waitForIdle()
            Thread.sleep(1_000)
            composeRule.waitForIdle()
        }
    }

    // ---------------- minimal repro (run 48187414836 follow-up)
    //
    // At 175% in the real viewer, every press channel fails while
    // 100%/scroll are perfect, with the overlay provably placed and
    // sized right. Two candidate mechanisms remain:
    //  (M1) an OVERSIZED, negatively-offset SelectionContainer (the
    //       overlay at zoom: 630x815dp at a negative origin) breaks
    //       Compose's selection hit-testing by itself;
    //  (M2) something in PdfPreview's ancestry (the double-tap
    //       detector / the custom transform loop) blocks presses
    //       after a pinch.
    // These two tests compose the selection structure WITHOUT
    // PdfPreview: the oversized/offset variant mirrors the 175%
    // overlay's geometry; the plain variant mirrors 100%. A node
    // long-press + a root long-press are tried in each, verified by
    // the toolbar clipboard.

    @androidx.compose.runtime.Composable
    private fun ReproLineText() {
        // A line node built the way PdfNativeLineText builds it:
        // measured text forced onto its glyph box by a
        // correction graphicsLayer (origin 0,0).
        val boxWidthDp = 203.7.dp
        val boxHeightDp = 14.8.dp
        val style = androidx.compose.ui.text.TextStyle(fontSize = 17.3.sp)
        val measurer = androidx.compose.ui.text.rememberTextMeasurer()
        val measured = measurer.measure("BRAVO SECOND WORD", style)
        val density = androidx.compose.ui.platform.LocalDensity.current
        val boxWidthPx = with(density) { boxWidthDp.toPx() }
        val boxHeightPx = with(density) { boxHeightDp.toPx() }
        val sx = if (measured.size.width > 0) boxWidthPx / measured.size.width else 1f
        val sy = if (measured.size.height > 0) boxHeightPx / measured.size.height else 1f
        androidx.compose.material3.Text(
            text = "BRAVO SECOND WORD",
            color = androidx.compose.ui.graphics.Color.Black,
            style = style,
            softWrap = false,
            modifier = androidx.compose.ui.Modifier
                .offset(x = 250.dp, y = 300.dp)
                .graphicsLayer {
                    scaleX = sx
                    scaleY = sy
                    transformOrigin = TransformOrigin(0f, 0f)
                }
        )
    }

    @Test(timeout = 300_000)
    fun reproOversizedOffsetContainer_pressSelects() {
        composeRule.setContent {
            ProvideAppTextToolbar {
                MaterialTheme {
                    androidx.compose.foundation.layout.Box(
                        modifier = androidx.compose.ui.Modifier.fillMaxSize()
                    ) {
                        androidx.compose.foundation.layout.Box(
                            modifier = androidx.compose.ui.Modifier
                                .offset(x = (-100).dp, y = 50.dp)
                                .requiredSize(630.dp, 815.dp)
                        ) {
                            SelectionContainer(
                                modifier = androidx.compose.ui.Modifier.fillMaxSize()
                            ) {
                                androidx.compose.foundation.layout.Box(
                                    modifier = androidx.compose.ui.Modifier.fillMaxSize()
                                ) {
                                    ReproLineText()
                                }
                            }
                        }
                    }
                }
            }
        }
        composeRule.waitForIdle()
        reproPressAndReport("repro-oversized")
    }

    @androidx.compose.runtime.Composable
    private fun OversizedReproHost() {
        ProvideAppTextToolbar {
            MaterialTheme {
                androidx.compose.foundation.layout.Box(
                    modifier = androidx.compose.ui.Modifier.fillMaxSize()
                ) {
                    androidx.compose.foundation.layout.Box(
                        modifier = androidx.compose.ui.Modifier
                            .offset(x = (-100).dp, y = 50.dp)
                            .requiredSize(630.dp, 815.dp)
                    ) {
                        SelectionContainer(
                            modifier = androidx.compose.ui.Modifier.fillMaxSize()
                        ) {
                            androidx.compose.foundation.layout.Box(
                                modifier = androidx.compose.ui.Modifier.fillMaxSize()
                            ) {
                                ReproLineText()
                            }
                        }
                    }
                }
            }
        }
    }

    @Test(timeout = 300_000)
    fun reproPinchCompressed_thenPress() {
        composeRule.setContent { OversizedReproHost() }
        composeRule.waitForIdle()
        val found = lineNode("SECOND", Offset(200f, 200f))
        val centre = found?.first?.center ?: Offset(374f, 938f)
        pinchAboutCompressed(centre, 50f, 90f)
        Thread.sleep(1_000)
        composeRule.waitForIdle()
        reproPressAndReport("repro-pinch-compressed")
    }

    @Test(timeout = 300_000)
    fun reproPinchPaced_thenPress() {
        composeRule.setContent { OversizedReproHost() }
        composeRule.waitForIdle()
        val found = lineNode("SECOND", Offset(200f, 200f))
        val centre = found?.first?.center ?: Offset(374f, 938f)
        pinchAbout(centre, 50f, 90f)
        Thread.sleep(1_000)
        composeRule.waitForIdle()
        reproPressAndReport("repro-pinch-paced")
    }

    @Test(timeout = 300_000)
    fun reproPlainContainer_pressSelects() {
        composeRule.setContent {
            ProvideAppTextToolbar {
                MaterialTheme {
                    androidx.compose.foundation.layout.Box(
                        modifier = androidx.compose.ui.Modifier.fillMaxSize()
                    ) {
                        SelectionContainer(
                            modifier = androidx.compose.ui.Modifier.fillMaxSize()
                        ) {
                            androidx.compose.foundation.layout.Box(
                                modifier = androidx.compose.ui.Modifier.fillMaxSize()
                            ) {
                                ReproLineText()
                            }
                        }
                    }
                }
            }
        }
        composeRule.waitForIdle()
        reproPressAndReport("repro-plain")
    }

    private fun reproPressAndReport(tag: String) {
        // Node channel first.
        val found = lineNode("SECOND", Offset(200f, 200f))
        println("PdfHandleEvidence[$tag] line node=$found")
        val baseline = captureRoot()
        val pressed = found != null && pressWord("SECOND", Offset(200f, 200f))
        val hl = if (pressed) highlightBounds(baseline, 5_000) else null
        println("PdfHandleEvidence[$tag] node press: pressed=$pressed highlight=$hl")
        if (hl != null) {
            val clip = runCatching { copyAndRead(tag) }.getOrDefault("<no-copy>")
            println("PdfHandleEvidence[$tag] RESULT node channel clipboard='$clip'")
            return
        }
        // Root channel at the node's drawn centre.
        if (found != null) {
            val (nb, info) = found
            val idx = info.text.indexOf("SECOND")
            val frac = ((idx + 3.0) / info.text.length).toFloat()
            val centre = Offset(nb.left + frac * nb.width, nb.center.y)
            val baseline2 = captureRoot()
            rootNode().performTouchInput { longClick(centre) }
            composeRule.waitForIdle()
            val hl2 = highlightBounds(baseline2, 5_000)
            println("PdfHandleEvidence[$tag] root press at $centre: highlight=$hl2")
            if (hl2 != null) {
                val clip = runCatching { copyAndRead(tag) }.getOrDefault("<no-copy>")
                println("PdfHandleEvidence[$tag] RESULT root channel clipboard='$clip'")
                return
            }
        }
        println("PdfHandleEvidence[$tag] RESULT: NO channel selected")
    }

    // ---------------- size-flip repro (round 19)
    //
    // Both ancestry repros passed (run 48254270813): neither
    // gesture modifier poisons the repro host. The one variable
    // the repro never exercised is a RUNTIME layout change: in
    // the viewer the selectables' layouts are re-measured at the
    // new font size when the zoom settles; in every repro the
    // layout was born at its final size. This test composes the
    // line at the small geometry, presses (must work), flips a
    // state so the SAME composition re-lays-out at the big
    // geometry, and presses again.

    @Test(timeout = 300_000)
    fun reproSizeFlip_thenPress() {
        var zoomed = androidx.compose.runtime.mutableStateOf(false)
        composeRule.setContent {
            ProvideAppTextToolbar {
                MaterialTheme {
                    androidx.compose.foundation.layout.Box(
                        modifier = androidx.compose.ui.Modifier.fillMaxSize()
                    ) {
                        SelectionContainer(
                            modifier = androidx.compose.ui.Modifier.fillMaxSize()
                        ) {
                            androidx.compose.foundation.layout.Box(
                                modifier = androidx.compose.ui.Modifier.fillMaxSize()
                            ) {
                                if (zoomed.value) {
                                    ReproLineText()
                                } else {
                                    androidx.compose.material3.Text(
                                        text = "BRAVO SECOND WORD",
                                        style = androidx.compose.ui.text.TextStyle(
                                            fontSize = 17.3.sp
                                        ),
                                        softWrap = false,
                                        modifier = androidx.compose.ui.Modifier
                                            .offset(x = 74.dp, y = 136.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        composeRule.waitForIdle()
        reproPressAndReport("repro-sizeflip-before")
        composeRule.runOnIdle { zoomed.value = true }
        composeRule.waitForIdle()
        Thread.sleep(1_000)
        composeRule.waitForIdle()
        reproPressAndReport("repro-sizeflip-after")
    }

    // ---------------- ancestry repro (round 18)
    //
    // The oversized repro host selects perfectly, even after a
    // pinch. The viewer at zoom does not, though the overlay is
    // now placed exactly right (raw Layout) and pinch-back to
    // ~100% presses work again (probe-PB green in run 48246730130).
    // What the repro host lacks is the viewer's gesture ANCESTRY:
    // (a) an Initial-pass awaitEachGesture loop that consumes
    // spent drag changes, (b) a detectTapGestures double-tap
    // detector. Each test wraps the repro host in ONE of them,
    // pinches, and presses.

    @Test(timeout = 300_000)
    fun reproWithTransformLoopAncestry_thenPinchPress() {
        composeRule.setContent {
            ProvideAppTextToolbar {
                MaterialTheme {
                    androidx.compose.foundation.layout.Box(
                        modifier = androidx.compose.ui.Modifier
                            .fillMaxSize()
                            .pointerInput(Unit) {
                                awaitEachGesture {
                                    val down = awaitFirstDown(
                                        requireUnconsumed = false,
                                        PointerEventPass.Initial
                                    )
                                    var withinSlop = true
                                    val downPos = down.position
                                    var event = awaitPointerEvent(
                                        PointerEventPass.Initial
                                    )
                                    while (event.changes.any { it.pressed }) {
                                        val pressed = event.changes.filter { it.pressed }
                                        if (pressed.size == 1 &&
                                            (pressed.first().position - downPos)
                                                .getDistance() > viewConfiguration.touchSlop
                                        ) {
                                            withinSlop = false
                                        }
                                        if (!withinSlop) {
                                            event.changes.forEach { it.consume() }
                                        }
                                        event = awaitPointerEvent(
                                            PointerEventPass.Initial
                                        )
                                    }
                                }
                            }
                    ) {
                        OversizedReproHost()
                    }
                }
            }
        }
        composeRule.waitForIdle()
        val found = lineNode("SECOND", Offset(200f, 200f))
        val centre = found?.first?.center ?: Offset(374f, 938f)
        pinchAbout(centre, 50f, 90f)
        Thread.sleep(1_000)
        composeRule.waitForIdle()
        reproPressAndReport("repro-loop-ancestry")
    }

    @Test(timeout = 300_000)
    fun reproWithDoubleTapAncestry_thenPinchPress() {
        composeRule.setContent {
            ProvideAppTextToolbar {
                MaterialTheme {
                    androidx.compose.foundation.layout.Box(
                        modifier = androidx.compose.ui.Modifier
                            .fillMaxSize()
                            .pointerInput(Unit) {
                                detectTapGestures(
                                    onDoubleTap = {}
                                )
                            }
                    ) {
                        OversizedReproHost()
                    }
                }
            }
        }
        composeRule.waitForIdle()
        val found = lineNode("SECOND", Offset(200f, 200f))
        val centre = found?.first?.center ?: Offset(374f, 938f)
        pinchAbout(centre, 50f, 90f)
        Thread.sleep(1_000)
        composeRule.waitForIdle()
        reproPressAndReport("repro-doubletap-ancestry")
    }

    // ---------------- custom-layout repro (round 24)
    //
    // Every failing viewer case since round 17 has the layer
    // placed by the custom raw Layout; every working repro used
    // plain Boxes. This test wraps the oversized repro container
    // in the SAME raw Layout placement the viewer uses (measure
    // fixed at the container's size, place() at its origin)
    // inside a plain root, then pinches and presses.

    @Test(timeout = 300_000)
    fun reproCustomLayout_thenPinchPress() {
        composeRule.setContent {
            ProvideAppTextToolbar {
                MaterialTheme {
                    androidx.compose.foundation.layout.Box(
                        modifier = androidx.compose.ui.Modifier.fillMaxSize()
                    ) {
                        val density = androidx.compose.ui.platform.LocalDensity.current
                        val layW = with(density) { 630.dp.roundToPx() }
                        val layH = with(density) { 815.dp.roundToPx() }
                        val layX = with(density) { (-100).dp.roundToPx() }
                        val layY = with(density) { 50.dp.roundToPx() }
                        androidx.compose.ui.layout.Layout(
                            content = {
                                androidx.compose.foundation.layout.Box(
                                    modifier = androidx.compose.ui.Modifier
                                        .requiredSize(630.dp, 815.dp)
                                ) {
                                    SelectionContainer(
                                        modifier = androidx.compose.ui.Modifier.fillMaxSize()
                                    ) {
                                        androidx.compose.foundation.layout.Box(
                                            modifier = androidx.compose.ui.Modifier.fillMaxSize()
                                        ) {
                                            ReproLineText()
                                        }
                                    }
                                }
                            },
                            modifier = androidx.compose.ui.Modifier.fillMaxSize()
                        ) { measurables, constraints ->
                            val placeable = measurables.single().measure(
                                androidx.compose.ui.unit.Constraints.fixed(layW, layH)
                            )
                            layout(constraints.maxWidth, constraints.maxHeight) {
                                placeable.place(layX, layY)
                            }
                        }
                    }
                }
            }
        }
        composeRule.waitForIdle()
        val found = lineNode("SECOND", Offset(200f, 200f))
        val centre = found?.first?.center ?: Offset(374f, 938f)
        pinchAbout(centre, 50f, 90f)
        Thread.sleep(1_000)
        composeRule.waitForIdle()
        reproPressAndReport("repro-custom-layout")
    }

    // ---------------- zoom-path probes (round 7 follow-up)
    //
    // The repro host proved a pinch (either pacing) does NOT
    // poison later presses, and the oversized container is
    // innocent — the block is inside PdfPreview and bound to the
    // zoomed state. Two probes separate "zoomed state" from
    // "pinch aftermath in this viewer":
    //  DT: zoom by the viewer's own DOUBLE-TAP (to 2.5x, no pinch
    //      anywhere in the session), then press.
    //  PB: pinch to ~175%, pinch BACK to ~100%, then press — if
    //      the press works again, the block follows the zoom
    //      state; if it stays dead, the pinch poisons the session.

    private fun pressViaNode(tag: String): Boolean {
        val rect = pageRect()
        val near = Offset(
            rect.left + (180.0 / PAGE_W * rect.width).toFloat(),
            rect.top + ((PAGE_H - 640.0) / PAGE_H * rect.height).toFloat()
        )
        val baseline = captureRoot()
        val pressed = pressWord("SECOND", near)
        val hl = if (pressed) highlightBounds(baseline, 5_000) else null
        println("PdfHandleEvidence[$tag] node press: pressed=$pressed highlight=$hl")
        if (hl == null) return false
        val clip = runCatching { copyAndRead(tag) }.getOrDefault("<no-copy>")
        println("PdfHandleEvidence[$tag] clipboard='$clip'")
        return clip == "SECOND"
    }

    @Test(timeout = 300_000)
    fun probeDoubleTapZoom_thenPress() {
        openPdf()
        val centre = Offset(317.6f, 444.9f)
        // Double-tap on an EMPTY page area (below the text
        // lines): the earlier attempts tapped ON the word, where
        // the overlay's selectable absorbs the taps before the
        // viewer's double-tap detector can pair them. Two quick
        // compose taps at (540, 1500) — page area with no text —
        // reach the detector cleanly and fire the animated zoom
        // to 2.5x. NO pinch anywhere in this session.
        val tapPoint = Offset(540f, 1500f)
        rootNode().performTouchInput {
            down(tapPoint); up()
            advanceEventTime(90)
            down(tapPoint); up()
        }
        composeRule.waitForIdle()
        Thread.sleep(1_000)
        composeRule.waitForIdle()
        // Wait until the animated zoom lands (line layout grows).
        val deadline = System.currentTimeMillis() + 20_000
        var layoutH = 0
        while (System.currentTimeMillis() < deadline) {
            val n = lineNode("SECOND", centre)
            layoutH = n?.second?.h ?: 0
            if (layoutH >= 60) break
            Thread.sleep(400)
            composeRule.waitForIdle()
        }
        println("PdfHandleEvidence[probe-DT] post-doubleTap line layout height=$layoutH")
        Thread.sleep(3_000)
        composeRule.waitForIdle()
        val ok = pressViaNode("probe-DT")
        println("PdfHandleEvidence[probe-DT] RESULT pressWorks=$ok")
    }

    @Test(timeout = 300_000)
    fun probePinchThenPinchBack_thenPress() {
        openPdf()
        val centre = Offset(317.6f, 444.9f)
        pinchAbout(centre, 50f, 90f)
        Thread.sleep(2_000)
        composeRule.waitForIdle()
        val zoomed = lineNode("SECOND", centre)
        println("PdfHandleEvidence[probe-PB] after pinch out: node=${zoomed?.first}")
        pinchAbout(centre, 90f, 52f)
        Thread.sleep(2_000)
        composeRule.waitForIdle()
        val back = lineNode("SECOND", centre)
        println("PdfHandleEvidence[probe-PB] after pinch back: node=${back?.first}")
        val ok = pressViaNode("probe-PB")
        println("PdfHandleEvidence[probe-PB] RESULT pressWorks=$ok")
    }

    @Test(timeout = 300_000)
    fun probePinchThenPressTwice() {
        openPdf()
        val centre = Offset(317.6f, 444.9f)
        pinchAbout(centre, 50f, 90f)
        Thread.sleep(2_000)
        composeRule.waitForIdle()
        // Ground truth for the post-pinch state: the line node's
        // UNCLIPPED layout origin + size (positionInRoot / size),
        // its clipped drawn bounds, the page image node's
        // position, and a screenshot of what is actually on
        // screen.
        val nodes = composeRule.onAllNodesWithText("SECOND", substring = true)
            .fetchSemanticsNodes()
        nodes.forEach { n ->
            println(
                "Vc225Diag node text='${n.config[SemanticsProperties.Text].firstOrNull()}' " +
                    "positionInRoot=${n.positionInRoot} size=${n.size} " +
                    "boundsInRoot=${n.boundsInRoot}"
            )
        }
        val overlays = composeRule.onAllNodesWithContentDescription("vc225-overlay-root")
            .fetchSemanticsNodes()
        overlays.forEach { n ->
            println(
                "Vc225Diag overlayRoot positionInRoot=${n.positionInRoot} " +
                    "size=${n.size} boundsInRoot=${n.boundsInRoot}"
            )
        }
        val pages = composeRule.onAllNodesWithContentDescription("Page 1")
            .fetchSemanticsNodes()
        pages.forEach { n ->
            println(
                "Vc225Diag pageNode positionInRoot=${n.positionInRoot} " +
                    "size=${n.size} boundsInRoot=${n.boundsInRoot}"
            )
        }
        screenshot("probe-pt-after-pinch.png")
        val first = pressViaNode("probe-PT-first")
        screenshot("probe-pt-after-press.png")
        val second = pressViaNode("probe-PT-second")
        // Real-time hold press (round 23): the compose longClick
        // holds in VIRTUAL event time; if the viewer's selection
        // detector matures its long-press on a real-time delay
        // that the virtual hold never satisfies in this state, a
        // down held 800 REAL ms (separate injection blocks share
        // the pointer state) must select if anything can.
        val nodeNow = lineNode("SECOND", Offset(300f, 600f))
        val nb = nodeNow?.first
        var rtResult = false
        if (nb != null) {
            val centre = Offset(nb.left + 0.529f * nb.width, nb.center.y)
            val baseline = captureRoot()
            rootNode().performTouchInput { down(centre) }
            Thread.sleep(800)
            rootNode().performTouchInput { up() }
            composeRule.waitForIdle()
            val hl = highlightBounds(baseline, 5_000)
            println(
                "PdfHandleEvidence[probe-PT-RT] real-time hold at $centre: highlight=$hl"
            )
            if (hl != null) {
                val clip = runCatching { copyAndRead("probe-PT-RT") }
                    .getOrDefault("<no-copy>")
                println("PdfHandleEvidence[probe-PT-RT] clipboard='$clip'")
                rtResult = clip == "SECOND"
            }
        } else {
            println("PdfHandleEvidence[probe-PT-RT] no line node found")
        }
        // UiAutomator press (round 25): the last human-equivalent
        // drive never tried for a press in this viewer. UiDevice
        // injects at the OS level with real timing and real event
        // batching (the channel vc224's physical handle drags
        // used successfully in this same viewer). A drag from the
        // word's centre to itself over ~2s is a long-press hold.
        var uaResult = false
        val nodeUa = lineNode("SECOND", Offset(300f, 600f))
        val nbUa = nodeUa?.first
        if (nbUa != null) {
            val centre = Offset(nbUa.left + 0.529f * nbUa.width, nbUa.center.y)
            val baseline = captureRoot()
            val device = UiDevice.getInstance(
                InstrumentationRegistry.getInstrumentation()
            )
            val dragged = device.drag(
                centre.x.toInt(), centre.y.toInt(),
                centre.x.toInt(), centre.y.toInt(), 240
            )
            composeRule.waitForIdle()
            Thread.sleep(500)
            composeRule.waitForIdle()
            val hl = highlightBounds(baseline, 5_000)
            println(
                "PdfHandleEvidence[probe-PT-UA] uiautomator hold-drag at $centre: " +
                    "dragged=$dragged highlight=$hl"
            )
            screenshot("probe-pt-after-uiautomator.png")
            if (hl != null) {
                val clip = runCatching { copyAndRead("probe-PT-UA") }
                    .getOrDefault("<no-copy>")
                println("PdfHandleEvidence[probe-PT-UA] clipboard='$clip'")
                uaResult = clip == "SECOND"
            }
        } else {
            println("PdfHandleEvidence[probe-PT-UA] no line node found")
        }
        // Test-clock hold (round 27): keep the pointer DOWN and
        // force the test clock forward past the long-press
        // timeout, checking for the highlight WHILE the pointer
        // is still down. If the selection forms here, the
        // product is correct and every earlier failure was the
        // injected UP outrunning the starved timeout resumption
        // under the emulator's render load.
        var clockResult = false
        val nodeClock = lineNode("SECOND", Offset(300f, 600f))
        val nbClock = nodeClock?.first
        if (nbClock != null) {
            val centre = Offset(nbClock.left + 0.529f * nbClock.width, nbClock.center.y)
            val baseline = captureRoot()
            rootNode().performTouchInput { down(centre) }
            composeRule.mainClock.advanceTimeBy(2_000)
            composeRule.waitForIdle()
            val hl = highlightBounds(baseline, 3_000)
            println(
                "PdfHandleEvidence[probe-PT-CLOCK] clock-held press at $centre: highlight=$hl"
            )
            rootNode().performTouchInput { up() }
            composeRule.waitForIdle()
            if (hl != null) {
                val clip = runCatching { copyAndRead("probe-PT-CLOCK") }
                    .getOrDefault("<no-copy>")
                println("PdfHandleEvidence[probe-PT-CLOCK] clipboard='$clip'")
                clockResult = clip == "SECOND"
            }
        } else {
            println("PdfHandleEvidence[probe-PT-CLOCK] no line node found")
        }
        println(
            "PdfHandleEvidence[probe-PT] RESULT first=$first second=$second " +
                "realtime=$rtResult uiautomator=$uaResult clock=$clockResult"
        )
    }

    @Test(timeout = 420_000)
    fun probePinchThenEngineSwitchThenPress() {
        openPdf()
        val centre = Offset(317.6f, 444.9f)
        pinchAbout(centre, 50f, 90f)
        Thread.sleep(2_000)
        composeRule.waitForIdle()
        val before = pressViaNode("probe-PES-before")
        setEngine(PdfEngine.BUILTIN)
        composeRule.waitUntil(timeoutMillis = 60_000) {
            composeRule.onAllNodesWithText("ALPHA", substring = true)
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.waitForIdle()
        Thread.sleep(2_000)
        setEngine(PdfEngine.PDFIUM)
        composeRule.waitUntil(timeoutMillis = 60_000) {
            composeRule.onAllNodesWithText("ALPHA", substring = true)
                .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.waitForIdle()
        Thread.sleep(2_000)
        composeRule.waitForIdle()
        val after = pressViaNode("probe-PES-after")
        println(
            "PdfHandleEvidence[probe-PES] RESULT before=$before after=$after"
        )
    }

    @Test(timeout = 420_000)
    fun probePinchThenLongWaitThenPress() {
        openPdf()
        val centre = Offset(317.6f, 444.9f)
        pinchAbout(centre, 50f, 90f)
        Thread.sleep(45_000)
        composeRule.waitForIdle()
        val ok = pressViaNode("probe-PLW")
        println("PdfHandleEvidence[probe-PLW] RESULT pressWorks=$ok")
    }

    @Test(timeout = 300_000)
    fun probePinchFarFromText_thenPress() {
        openPdf()
        // Pinch at the page's bottom margin — no text anywhere
        // near the fingers (lines end above y=800 at 100%).
        pinchAbout(Offset(540f, 1800f), 50f, 90f)
        Thread.sleep(2_000)
        composeRule.waitForIdle()
        val ok = pressViaNode("probe-PFAR")
        println("PdfHandleEvidence[probe-PFAR] RESULT pressWorks=$ok")
    }

    @Test(timeout = 300_000)
    fun probePinchThenPan_thenPress() {
        openPdf()
        val centre = Offset(317.6f, 444.9f)
        pinchAbout(centre, 50f, 90f)
        Thread.sleep(1_500)
        composeRule.waitForIdle()
        // A clean single-finger pan (the gesture class that works
        // pinch-free at 100%): drag the content up 200px.
        val root = rootNode().fetchSemanticsNode().boundsInRoot
        val sc = Offset(root.center.x, root.center.y)
        rootNode().performTouchInput {
            down(sc)
            for (i in 1..6) {
                moveTo(sc - Offset(0f, i * 33f))
                advanceEventTime(40)
            }
            up()
        }
        composeRule.waitForIdle()
        Thread.sleep(1_500)
        composeRule.waitForIdle()
        val ok = pressViaNode("probe-PPAN")
        println("PdfHandleEvidence[probe-PPAN] RESULT pressWorks=$ok")
    }

    // ---------------- the evidence test

    @Test(timeout = 600_000)
    fun pdfHandles_matchTxtHandles_atAllZoomsAndAfterScroll() {
        // ---------- PDF, 100%
        openPdf()
        val h100 = pressSecondPdf("pdf-100", order = listOf(2, 0, 1))
        screenshot("pdf-handles-100.png")
        val m100 = measureStage("pdf-100", h100)
        // Platform size sanity: the teardrop popup is a small
        // constant-size window (66x66 on this host in vc224).
        assertTrue(
            "[pdf-100] handle size ${m100.endSize.width()}x${m100.endSize.height()} " +
                "must be the platform teardrop size (40..110px)",
            m100.endSize.width() in 40..110 && m100.endSize.height() in 40..110
        )
        clearSelection()

        // ---------- PDF, after scroll (still 100%)
        val root = rootNode().fetchSemanticsNode().boundsInRoot
        val sc = Offset(root.center.x, root.center.y)
        rootNode().performTouchInput {
            down(sc)
            for (i in 1..6) {
                moveTo(sc - Offset(0f, i * 33f))
                advanceEventTime(40)
            }
            up()
        }
        composeRule.waitForIdle()
        Thread.sleep(800)
        composeRule.waitForIdle()
        val hScroll = pressSecondPdf("pdf-scroll")
        screenshot("pdf-handles-scroll.png")
        val mScroll = measureStage("pdf-scroll", hScroll)
        assertGlued(m100, mScroll)
        clearSelection()

        // ---------- PDF, ~175%
        val node175 = lineNode("SECOND", hScroll.center)
        val c175 = node175?.first?.center ?: hScroll.center
        pinchAbout(c175, 50f, 90f)
        settleAndCentre("pdf-175")
        runCatching {
            rootNode().printToLog("VC225TREE175")
        }.onFailure { println("PdfHandleEvidence tree dump failed: ${it.message}") }
        val h175 = pressSecondPdf("pdf-175", order = listOf(2, 0, 1))
        val s175 = h175.height / h100.height
        println("PdfHandleEvidence[pdf-175] achieved zoom from highlight heights: $s175")
        assertTrue("[pdf-175] achieved zoom $s175 must be ~1.75x", s175 in 1.35f..2.2f)
        screenshot("pdf-handles-175.png")
        val m175 = measureStage("pdf-175", h175)
        assertGlued(m100, m175)
        clearSelection()

        // ---------- PDF, ~250%
        val node250 = lineNode("SECOND", h175.center)
        val c250 = node250?.first?.center ?: h175.center
        pinchAbout(c250, 50f, 72f)
        settleAndCentre("pdf-250")
        val h250 = pressSecondPdf("pdf-250", order = listOf(2, 0, 1))
        val s250 = h250.height / h100.height
        println("PdfHandleEvidence[pdf-250] achieved zoom from highlight heights: $s250")
        assertTrue("[pdf-250] achieved zoom $s250 must be ~2.5x", s250 in 2.05f..3.4f)
        screenshot("pdf-handles-250.png")
        val m250 = measureStage("pdf-250", h250)
        assertGlued(m100, m250)
        clearSelection()

        // ---------- TXT viewer, same build/emulator
        val txt = measureTxtHandles()
        screenshot("txt-handles-100.png")
        println(
            "PdfHandleEvidence[compare] PDF-100 end size=" +
                "${m100.endSize.width()}x${m100.endSize.height()} endDelta=${m100.endDelta}; " +
                "TXT end size=${txt.endSize.width()}x${txt.endSize.height()} " +
                "endDelta=${txt.endDelta}; PDF startDelta=${m100.startDelta} " +
                "TXT startDelta=${txt.startDelta}"
        )
        assertTrue(
            "PDF handle size must match the TXT viewer's (PDF " +
                "${m100.endSize.width()}x${m100.endSize.height()} vs TXT " +
                "${txt.endSize.width()}x${txt.endSize.height()}, ±6px)",
            abs(m100.endSize.width() - txt.endSize.width()) <= 6 &&
                abs(m100.endSize.height() - txt.endSize.height()) <= 6
        )
        assertTrue(
            "PDF end-handle anchor offset ${m100.endDelta} must match the TXT " +
                "viewer's ${txt.endDelta} (±20px)",
            abs(m100.endDelta.x - txt.endDelta.x) <= 20f &&
                abs(m100.endDelta.y - txt.endDelta.y) <= 20f
        )
        assertTrue(
            "PDF start-handle anchor offset ${m100.startDelta} must match the TXT " +
                "viewer's ${txt.startDelta} (±20px)",
            abs(m100.startDelta.x - txt.startDelta.x) <= 20f &&
                abs(m100.startDelta.y - txt.startDelta.y) <= 20f
        )
        println("PdfHandleEvidence DONE: PDF handles match TXT at 100/scroll/175/250")
    }

    /** The TXT reference: the app's own small-text selection shape
     * (SelectionContainer over plain Text lines, monospace) — the
     * same mechanism PreviewScreen's TXT route uses. */
    private fun measureTxtHandles(): HandleMeasure {
        composeRule.setContent {
            ProvideAppTextToolbar {
                MaterialTheme {
                    SelectionContainer {
                        Column {
                            Text(
                                "ALPHA FIRST LINE",
                                style = MaterialTheme.typography.bodyLarge
                                    .copy(fontFamily = FontFamily.Monospace)
                            )
                            Text(
                                "BRAVO SECOND WORD",
                                style = MaterialTheme.typography.bodyLarge
                                    .copy(fontFamily = FontFamily.Monospace)
                            )
                            Text(
                                "CHARLIE THIRD PART",
                                style = MaterialTheme.typography.bodyLarge
                                    .copy(fontFamily = FontFamily.Monospace)
                            )
                        }
                    }
                }
            }
        }
        composeRule.waitForIdle()
        val baseline = captureRoot()
        val near = Offset(300f, 200f)
        assertTrue("[txt] SECOND must be pressable", pressWord("SECOND", near))
        val hl = highlightBounds(baseline)
        assertTrue("[txt] a highlight must appear for SECOND", hl != null)
        val m = measureHandles("txt-100", hl!!)
        println("PdfHandleEvidence[txt] highlight=$hl measure=$m")
        return m
    }

    /**
     * The TXT cross-line drag in plain screen coordinates — the
     * platform-truth leg for drag-release landing. Long-press FIRST
     * on line 1, drag in the same gesture to a point INSIDE the
     * final 'D' of SECOND on line 2 (char fraction from the line
     * node's own bounds), release, Copy, and PRINT the clipboard.
     * The clipboard must be one of the two honest outcomes — the
     * exact mid-word landing 'FIRST LINE\nBRAVO SECOND' or the
     * word-end landing 'FIRST LINE\nBRAVO SECOND WORD' — and which
     * one it is is the TXT_TRUTH this round cites. (No third
     * outcome is acceptable: anything else is a broken drag.)
     */
    @Test(timeout = 300_000)
    fun txtCrossLineDrag_platformTruth() {
        composeRule.setContent {
            ProvideAppTextToolbar {
                MaterialTheme {
                    SelectionContainer {
                        Column {
                            Text(
                                "ALPHA FIRST LINE",
                                style = MaterialTheme.typography.bodyLarge
                                    .copy(fontFamily = FontFamily.Monospace)
                            )
                            Text(
                                "BRAVO SECOND WORD",
                                style = MaterialTheme.typography.bodyLarge
                                    .copy(fontFamily = FontFamily.Monospace)
                            )
                            Text(
                                "CHARLIE THIRD PART",
                                style = MaterialTheme.typography.bodyLarge
                                    .copy(fontFamily = FontFamily.Monospace)
                            )
                        }
                    }
                }
            }
        }
        composeRule.waitForIdle()
        clearClipboard()
        val line1 = lineNode("FIRST", Offset(200f, 100f))
        val line2 = lineNode("SECOND", Offset(200f, 200f))
        assertTrue("[txt-drag] both line nodes must exist", line1 != null && line2 != null)
        val b1 = line1!!.first
        val b2 = line2!!.first
        // FIRST centre: "ALPHA FIRST LINE" — FIRST starts at char 6,
        // centre char 8.5 of 16. SECOND's 'D': "BRAVO SECOND WORD" —
        // SECOND spans chars 6..11, 'D' centre = char 11.5 of 17.
        val from = Offset(b1.left + (8.5f / 16f) * b1.width, b1.center.y)
        val to = Offset(b2.left + (11.5f / 17f) * b2.width, b2.center.y)
        println("PdfHandleEvidence[txt-drag] from=$from to=$to line1=$b1 line2=$b2")
        rootNode().performTouchInput {
            down(from)
            advanceEventTime(800)
            val steps = 12
            for (i in 1..steps) {
                moveTo(
                    Offset(
                        from.x + (to.x - from.x) * i / steps,
                        from.y + (to.y - from.y) * i / steps
                    )
                )
                advanceEventTime(50)
            }
            advanceEventTime(100)
            up()
        }
        composeRule.waitForIdle()
        Thread.sleep(300)
        composeRule.waitForIdle()
        screenshot("txt-drag-result.png")
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        val copy = device.wait(Until.findObject(By.text("Copy")), 8_000)
        assertTrue("[txt-drag] the toolbar must offer Copy after the drag", copy != null)
        copy!!.click()
        Thread.sleep(500)
        val actual = clipboardText()
        println("PdfHandleEvidence TXT_TRUTH clipboard='$actual'")
        assertTrue(
            "[txt-drag] clipboard must be an honest drag outcome " +
                "('FIRST LINE\\nBRAVO SECOND' or 'FIRST LINE\\nBRAVO SECOND WORD'), " +
                "was '$actual'",
            actual == "FIRST LINE\nBRAVO SECOND" ||
                actual == "FIRST LINE\nBRAVO SECOND WORD"
        )
    }

    private fun clearClipboard() {
        composeRule.activityRule.scenario.onActivity { activity ->
            val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE)
                as android.content.ClipboardManager
            clipboard.setPrimaryClip(android.content.ClipData.newPlainText("", ""))
        }
    }

    private fun clipboardText(): String {
        var text = ""
        composeRule.activityRule.scenario.onActivity { activity ->
            val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE)
                as android.content.ClipboardManager
            text = clipboard.primaryClip
                ?.takeIf { it.itemCount > 0 }
                ?.getItemAt(0)?.coerceToText(activity)?.toString() ?: ""
        }
        return text
    }
}
