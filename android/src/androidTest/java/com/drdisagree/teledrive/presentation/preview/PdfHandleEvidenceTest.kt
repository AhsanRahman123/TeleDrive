package com.drdisagree.teledrive.presentation.preview

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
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
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performTouchInput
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
 * vc227 — HANDLE EVIDENCE for the single-owner, index-based
 * selection (blueprint report 163 §4).
 *
 * vc225's version of this class measured the platform
 * SelectionManager's handle POPUP WINDOWS (UiAutomation window
 * enumeration) and demanded parity with the TXT viewer's handles;
 * its other eleven-plus legs were bare-host repros/probes
 * diagnosing why foundation selectables stop answering presses.
 * All of that diagnosed the DISCARDED mechanism and is deleted
 * with it.
 *
 * The vc227 handles are drawn by the viewer's own Canvas inside
 * the selection overlay, and the overlay publishes their DRAWN
 * bounds and anchor points (root px) as semantics properties on
 * the "pdf-page-layer" node (PdfStartHandleBoundsKey /
 * PdfEndHandleBoundsKey / the anchor keys). This class asserts,
 * in the real viewer at 100%, after scroll, at ~175% and at
 * ~250%, against those drawn bounds:
 *  - handle SIZE is constant across zoom and scroll (±6 px) —
 *    the handles are dp-sized by construction;
 *  - the handle CENTRE's offset from its anchor does not drift
 *    (±16 px) — the handles stay glued to the selection ends;
 *  - a handle centre never sits far from its anchor (<=140 px) —
 *    no floating over the top chrome (the vc224 phone symptom).
 * Screenshots of every stage are saved (UiDevice) into the
 * app's external cache dir /vc225-evidence (path kept: the
 * workflow pulls that directory into the run's evidence
 * artifact) and exported to Pictures/vc225-evidence.
 *
 * The TXT cross-line drag platform-truth leg is kept: it runs
 * against a plain SelectionContainer TXT host (not the PDF
 * mechanism) and its printed clipboard remains the platform
 * reference for drag-release landing in this host.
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

    /** See the geometry suite's captureStable: baselines and
     * final frames must sit on the same settled tile render. */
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

    private fun pageRect(): Rect {
        val layer = composeRule.onAllNodesWithContentDescription("pdf-page-layer")
            .fetchSemanticsNodes()
        assertTrue("pdf-page-layer node must exist", layer.isNotEmpty())
        return layer.first().boundsInRoot
    }

    /** Root-px point for a page-point position (PDF points, origin
     * bottom-left as in the fixture's Tm placement), from the
     * CURRENT page rect — the overlay is placed by absolute
     * Layout, so its semantics bounds are the true settled screen
     * rect at any zoom (unlike the vc225 container nodes, which
     * sat under graphicsLayers). */
    private fun pointFor(pageXpt: Double, baselineYpt: Double): Offset {
        val rect = pageRect()
        val fx = (pageXpt / PAGE_W).toFloat()
        val fy = ((PAGE_H - baselineYpt) / PAGE_H).toFloat()
        return Offset(rect.left + fx * rect.width, rect.top + fy * rect.height)
    }

    /** vc227: the selection chrome regions (drawn handle bounds
     * from the semantics seam + the pill's UiAutomator bounds),
     * excluded from highlight-mask BOUNDS so the mask measures
     * the highlight only (the geometry suite's model). */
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

    private fun highlightBounds(baseline: Bitmap, timeoutMs: Long = 12_000): Rect? {
        val deadline = System.currentTimeMillis() + timeoutMs
        var bounds = maskBounds(baseline, captureRoot())
        while (bounds == null && System.currentTimeMillis() < deadline) {
            Thread.sleep(250)
            composeRule.waitForIdle()
            bounds = maskBounds(baseline, captureRoot())
        }
        if (bounds != null) {
            // vc227 round 2: settle + recompute once, so the
            // chrome exclusions come from the settled semantics
            // tree (the pill's node can lag its first captured
            // frame — see the geometry suite's note).
            Thread.sleep(350)
            composeRule.waitForIdle()
            bounds = maskBounds(baseline, captureStable()) ?: bounds
        }
        return bounds
    }

    /** Half-resolution diff mask bounds (geometry suite's model,
     * threshold 30), chrome-excluded. */
    private fun maskBounds(before: Bitmap, after: Bitmap): Rect? {
        val exclusions = selectionChromeExclusions()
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
                    val px = (x + 1).toFloat()
                    val py = (y + 1).toFloat()
                    val inChrome = exclusions.any {
                        px >= it.left && px <= it.right &&
                            py >= it.top && py <= it.bottom
                    }
                    if (!inChrome) {
                        if (x < left) left = x
                        if (y < top) top = y
                        if (x + 2 > right) right = x + 2
                        if (y + 2 > bottom) bottom = y + 2
                    }
                }
                x += 2
            }
            y += 2
        }
        if (right == Int.MIN_VALUE) return null
        return Rect(left.toFloat(), top.toFloat(), right.toFloat(), bottom.toFloat())
    }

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
        // Real-time-PACED pinch: each step in its own injection
        // block with a real sleep between steps, the pacing of a
        // human pinch (a compressed pinch makes the emulator's
        // saturated main thread drop/coalesce move events).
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
        // API 31). Public media survives the uninstall.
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

    /** Copy the live selection through the pill and return the
     * clipboard text — the ground truth of WHAT is selected. */
    private fun copyAndRead(tag: String): String {
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        val copy = device.wait(Until.findObject(By.text("Copy")), 8_000)
        assertTrue("[$tag] the pill must offer Copy", copy != null)
        clearClipboard()
        copy!!.click()
        Thread.sleep(500)
        val text = clipboardText()
        println("PdfHandleEvidence[$tag] clipboard after Copy: '$text'")
        return text
    }

    /**
     * Press SECOND in the PDF viewer and return its highlight
     * bounds, leaving the selection LIVE for the caller's handle
     * measurement. vc227's press is the reader's gesture: a
     * root-space long-press at the word's nominal centre (from
     * the CURRENT page rect — valid at every zoom, see
     * pointFor), clock-held past the long-press timeout (the
     * report-160 shape). The caller then measures the handles on
     * the live selection and verifies the clipboard truth via
     * the pill's Copy (which dismisses the selection — that is
     * why the copy comes after the measurement, not inside the
     * press).
     */
    /** Press for SECOND around [nominal] and return its live
     * highlight bounds. A candidate counts only when the pill's
     * Copy returns exactly "SECOND" (the clipboard is the text
     * oracle — at zoom the pageRect mapping and even the pinch
     * centre can be a line off, because a two-pointer pinch can
     * pan the page by a line when a clamp bites mid-gesture;
     * run 48400705394's pdf-175 anchored press selected
     * 'THIRD'). Copy dismisses the selection, so a verified
     * candidate is re-pressed at the same point, leaving a live
     * selection for the handle measurement. Candidates step
     * vertically by [stepY] (then sideways once), each press
     * clock-separated from the last by 400ms so no two injected
     * gestures can pair into a double tap. The size bands are
     * loose pre-filters so an obvious non-word is not copied;
     * they never accept anything by themselves. */
    private fun pressSecondPdfVerified(
        tag: String,
        nominal: Offset,
        stepY: Float,
        expectedH: ClosedFloatingPointRange<Float>,
        expectedW: ClosedFloatingPointRange<Float>
    ): Rect {
        val w = (expectedW.start + expectedW.endInclusive) / 2f
        val hMid = (expectedH.start + expectedH.endInclusive) / 2f
        // vc227 round 10: steps are in units of the TARGET line
        // height — a pinch can pan the page by ~a full line at
        // the new scale (run 48414705476's pdf-175 search stepped
        // +-34px against a ~46px displacement and found nothing).
        // One line PITCH is ~4x the cell height (60pt vs
        // ~15pt), so +-2.2 hMid in 0.55 steps reaches past one
        // full pitch at the target scale (run 48420614165:
        // pdf-175's word sat exactly one pitch away and every
        // candidate landed on the neighbouring line).
        val offsets = listOf(
            Offset(0f, 0f),
            Offset(0f, -0.55f * hMid),
            Offset(0f, 0.55f * hMid),
            Offset(0f, -1.1f * hMid),
            Offset(0f, 1.1f * hMid),
            Offset(0f, -1.65f * hMid),
            Offset(0f, 1.65f * hMid),
            Offset(0f, -2.2f * hMid),
            Offset(0f, 2.2f * hMid),
            Offset(-0.4f * w, 0f),
            Offset(0.4f * w, 0f)
        )
        for ((i, off) in offsets.withIndex()) {
            val point = nominal + off
            val hl = pressOnceForHighlight(point)
            val sizeOk = hl != null &&
                hl.height in expectedH && hl.width in expectedW
            println(
                "PdfHandleEvidence[$tag] candidate $i at $point: " +
                    "highlight=$hl sizeOk=$sizeOk"
            )
            if (!sizeOk) {
                clearSelection()
                continue
            }
            val copied = copyAndRead(tag)
            println("PdfHandleEvidence[$tag] candidate $i clipboard: '$copied'")
            if (copied != "SECOND") {
                clearSelection()
                continue
            }
            val hl2 = pressOnceForHighlight(point)
            if (hl2 != null) return hl2
            clearSelection()
        }
        fail("[$tag] no candidate produced a verified SECOND selection")
        throw AssertionError("unreachable")
    }

    /** One clock-held long-press at [point]; returns the
     * (chrome-excluded) highlight bounds it produced, or null. */
    private fun pressOnceForHighlight(point: Offset): Rect? {
        composeRule.mainClock.advanceTimeBy(400)
        composeRule.waitForIdle()
        val baseline = captureStable()
        rootNode().performTouchInput { down(point) }
        composeRule.mainClock.advanceTimeBy(1_200)
        composeRule.waitForIdle()
        rootNode().performTouchInput { up() }
        composeRule.waitForIdle()
        return highlightBounds(baseline, 5_000)
    }

    private fun settleAfterPinch(tag: String) {
        Thread.sleep(2_500)
        composeRule.waitForIdle()
        Thread.sleep(800)
        composeRule.waitForIdle()
        println(
            "PdfHandleEvidence[$tag] settled; pageRect=" +
                "${runCatching { pageRect() }}"
        )
    }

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

    private fun measureHandles(tag: String, highlight: Rect): HandleMeasure {
        val deadline = System.currentTimeMillis() + 10_000
        while (true) {
            val nodes = composeRule
                .onAllNodesWithContentDescription("pdf-page-layer")
                .fetchSemanticsNodes()
            for (node in nodes) {
                val startBounds = runCatching {
                    node.config[PdfStartHandleBoundsKey]
                }.getOrNull() ?: continue
                val endBounds = runCatching {
                    node.config[PdfEndHandleBoundsKey]
                }.getOrNull() ?: continue
                val startAnchor = runCatching {
                    node.config[PdfStartHandleAnchorKey]
                }.getOrNull() ?: continue
                val endAnchor = runCatching {
                    node.config[PdfEndHandleAnchorKey]
                }.getOrNull() ?: continue
                val m = HandleMeasure(
                    tag = tag,
                    startSize = android.graphics.Rect(
                        startBounds.left.toInt(), startBounds.top.toInt(),
                        startBounds.right.toInt(), startBounds.bottom.toInt()
                    ),
                    endSize = android.graphics.Rect(
                        endBounds.left.toInt(), endBounds.top.toInt(),
                        endBounds.right.toInt(), endBounds.bottom.toInt()
                    ),
                    startDelta = startBounds.center - startAnchor,
                    endDelta = endBounds.center - endAnchor,
                    highlight = highlight
                )
                println("PdfHandleEvidence[measure] $m")
                return m
            }
            if (System.currentTimeMillis() >= deadline) break
            Thread.sleep(250)
            composeRule.waitForIdle()
        }
        fail("[$tag] the overlay published no handle bounds within 10s")
        throw AssertionError("unreachable")
    }

    private fun assertGlued(base: HandleMeasure, m: HandleMeasure) {
        // Size: constant across zoom/scroll (±6 px).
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
        // Anchor offset: glued — the centre's offset from its
        // anchor must not move with zoom/scroll (±16 px).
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
        // Never floating away from the anchor: the centre must
        // stay within 140 px of it (the vc224 symptom was a
        // handle centre over the top chrome, far from its anchor).
        assertTrue(
            "[${m.tag}] start handle centre must stay within 140px of its anchor",
            m.startDelta.getDistance() <= 140f
        )
        assertTrue(
            "[${m.tag}] end handle centre must stay within 140px of its anchor",
            m.endDelta.getDistance() <= 140f
        )
    }

    // ---------------- the evidence test

    @Test(timeout = 600_000)
    fun pdfHandles_constantSizeAndGlued_atAllZoomsAndAfterScroll() {
        // ---------- PDF, 100%
        openPdf()
        val h100 = pressSecondPdfVerified(
            "pdf-100", pointFor(180.0, 640.0),
            stepY = 17f, expectedH = 16f..46f, expectedW = 75f..200f
        )
        screenshot("pdf-handles-100.png")
        val m100 = measureHandles("pdf-100", h100)
        assertTrue(
            "[pdf-100] the pill's Copy must return exactly 'SECOND'",
            copyAndRead("pdf-100") == "SECOND"
        )
        // Drawn-size sanity: the teardrop is a small constant-size
        // shape (24x27 dp by construction — 48..72 px wide on this
        // host's density class).
        assertTrue(
            "[pdf-100] handle size ${m100.endSize.width()}x${m100.endSize.height()} " +
                "must be the drawn teardrop size (40..110px)",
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
        val hScroll = pressSecondPdfVerified(
            "pdf-scroll", pointFor(180.0, 640.0),
            stepY = 17f, expectedH = 16f..46f, expectedW = 75f..200f
        )
        screenshot("pdf-handles-scroll.png")
        val mScroll = measureHandles("pdf-scroll", hScroll)
        assertTrue(
            "[pdf-scroll] the pill's Copy must return exactly 'SECOND'",
            copyAndRead("pdf-scroll") == "SECOND"
        )
        assertGlued(m100, mScroll)
        clearSelection()

        // ---------- PDF, ~175%
        pinchAbout(hScroll.center, 50f, 90f)
        settleAfterPinch("pdf-175")
        val h175 = pressSecondPdfVerified(
            "pdf-175", hScroll.center,
            stepY = hScroll.height * 0.6f,
            expectedH = (hScroll.height * 1.15f)..(hScroll.height * 2.5f),
            expectedW = (hScroll.width * 1.15f)..(hScroll.width * 2.7f)
        )
        val s175 = h175.height / h100.height
        println("PdfHandleEvidence[pdf-175] achieved zoom from highlight heights: $s175")
        assertTrue("[pdf-175] achieved zoom $s175 must be ~1.75x", s175 in 1.35f..2.2f)
        screenshot("pdf-handles-175.png")
        val m175 = measureHandles("pdf-175", h175)
        assertTrue(
            "[pdf-175] the pill's Copy must return exactly 'SECOND'",
            copyAndRead("pdf-175") == "SECOND"
        )
        assertGlued(m100, m175)
        clearSelection()

        // ---------- PDF, ~250%
        pinchAbout(h175.center, 50f, 72f)
        settleAfterPinch("pdf-250")
        val h250 = pressSecondPdfVerified(
            "pdf-250", h175.center,
            stepY = h175.height * 0.6f,
            expectedH = (h175.height * 1.0f)..(h175.height * 2.3f),
            expectedW = (h175.width * 0.95f)..(h175.width * 2.5f)
        )
        val s250 = h250.height / h100.height
        println("PdfHandleEvidence[pdf-250] achieved zoom from highlight heights: $s250")
        assertTrue("[pdf-250] achieved zoom $s250 must be ~2.5x", s250 in 2.05f..3.4f)
        screenshot("pdf-handles-250.png")
        val m250 = measureHandles("pdf-250", h250)
        assertTrue(
            "[pdf-250] the pill's Copy must return exactly 'SECOND'",
            copyAndRead("pdf-250") == "SECOND"
        )
        assertGlued(m100, m250)
        clearSelection()
        println(
            "PdfHandleEvidence DONE: drawn handles constant + glued " +
                "at 100/scroll/175/250"
        )
    }

    // ---------------- TXT platform truth (kept from vc225)

    private data class IntSize2(val w: Int, val h: Int, val index: Int, val text: String)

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
