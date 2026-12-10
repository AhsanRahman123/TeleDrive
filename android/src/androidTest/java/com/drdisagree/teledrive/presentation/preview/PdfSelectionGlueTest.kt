package com.drdisagree.teledrive.presentation.preview

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.performTouchInput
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
 * vc229 — SELECTION GLUE evidence.
 *
 * The vc228 field defect: with a selection ACTIVE, pinch-zooming
 * or panning slid the highlight + handles off the words; they
 * snapped back only when the gesture settled. Root cause: the
 * vc227 overlay box was placed from a settled-transform snapshot
 * frozen during gestures, with no residual-transform layer, while
 * the page bitmap moved on the live transform.
 *
 * This suite measures the selection WHILE the gesture pointers
 * are still held down (the only moment the defect exists — after
 * settle even the old code re-baked onto the words):
 *  - select SECOND at 100%; record handle anchors (semantics
 *    seam), the highlight tint bounds and the glyph-ink cluster
 *    of the word (screenshot scans, independent of the overlay);
 *  - pinch to ~1.8x and HOLD: anchors must already have spread
 *    with the zoom, the tint must bracket the same ink cluster,
 *    and the anchors must sit on the tint's ends;
 *  - release: anchors/tint must NOT snap (held vs settled
 *    positions within a few px);
 *  - pan and HOLD: anchors must already have moved with the
 *    page (delta matching the tint/ink delta), ink still
 *    bracketed; release again with no snap;
 *  - the pill's Copy still returns exactly "SECOND" — the same
 *    glyphs were selected throughout.
 * Screenshots at both zooms (held + settled) are exported to
 * Pictures/vc225-evidence like the handle suite's.
 */
@RunWith(AndroidJUnit4::class)
class PdfSelectionGlueTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private companion object {
        const val PAGE_W = 612.0
        const val PAGE_H = 792.0
        const val FONT_SIZE = 20.0
    }

    // ---------------- fixture (same generator as the handle suite)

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
        val dst = File(context.cacheDir, "vc229-glue-a.pdf")
        dst.writeBytes(buildPdf(listOf(line3, line1, line2)))
        assertTrue("fixture must be non-empty", dst.length() > 0)
        return dst
    }

    // ---------------- driving / measuring helpers

    private fun rootNode() = composeRule.onAllNodes(isRoot()).onFirst()

    private fun captureRoot(): Bitmap =
        rootNode().captureToImage().asAndroidBitmap()

    private fun pageRect(): Rect {
        val layer = composeRule.onAllNodesWithContentDescription("pdf-page-layer")
            .fetchSemanticsNodes()
        assertTrue("pdf-page-layer node must exist", layer.isNotEmpty())
        return layer.first().boundsInRoot
    }

    private fun pointFor(pageXpt: Double, baselineYpt: Double): Offset {
        val rect = pageRect()
        val fx = (pageXpt / PAGE_W).toFloat()
        val fy = ((PAGE_H - baselineYpt) / PAGE_H).toFloat()
        return Offset(rect.left + fx * rect.width, rect.top + fy * rect.height)
    }

    private data class Anchors(val start: Offset, val end: Offset) {
        val span: Float get() = end.x - start.x
        val mid: Offset get() = Offset((start.x + end.x) / 2f, (start.y + end.y) / 2f)
    }

    private fun anchors(tag: String): Anchors {
        val deadline = System.currentTimeMillis() + 10_000
        while (true) {
            val nodes = composeRule
                .onAllNodesWithContentDescription("pdf-page-layer")
                .fetchSemanticsNodes()
            for (node in nodes) {
                val s = runCatching { node.config[PdfStartHandleAnchorKey] }
                    .getOrNull() ?: continue
                val e = runCatching { node.config[PdfEndHandleAnchorKey] }
                    .getOrNull() ?: continue
                val a = Anchors(s, e)
                println("PdfSelectionGlue[$tag] anchors start=$s end=$e span=${a.span}")
                return a
            }
            if (System.currentTimeMillis() >= deadline) break
            Thread.sleep(250)
            composeRule.waitForIdle()
        }
        fail("[$tag] overlay published no handle anchors within 10s")
        throw AssertionError("unreachable")
    }

    /**
     * Highlight tint bounds from a screenshot: the highlight is the
     * theme primary at 35% over the white page — a pale purple
     * (default light primary #6750A4 -> ~(202,194,223): blue well
     * above red/green, red still bright). Solid handles (red ~103)
     * and the pill's surfaceVariant (blue-red ~5) are excluded by
     * the thresholds. This scan is independent of the overlay's
     * own semantics, so it measures where the highlight was
     * actually drawn.
     */
    private fun tintBounds(bmp: Bitmap, anchors: Anchors): Rect? {
        // Windowed around the anchors and row-density gated: the
        // pill's anti-aliased label text produces sparse pixels in
        // the same colour family, but only the highlight forms
        // dense rows (>=30% of the span) across the word. Validated
        // offline on run 48530608891's screenshot: tint x 257..379
        // against anchors 256.6..379.8.
        val span = anchors.span
        val x0 = (anchors.start.x - 0.4f * span).toInt().coerceAtLeast(0)
        val x1 = (anchors.end.x + 0.4f * span).toInt()
            .coerceAtMost(bmp.width - 1)
        val y0 = (anchors.mid.y - 0.6f * span).toInt().coerceAtLeast(0)
        val y1 = (anchors.mid.y + 0.15f * span).toInt()
            .coerceAtMost(bmp.height - 1)
        if (x1 <= x0 || y1 <= y0) return null
        val w = x1 - x0 + 1
        val px = IntArray(w * (y1 - y0 + 1))
        bmp.getPixels(px, 0, w, x0, y0, w, y1 - y0 + 1)
        var left = Int.MAX_VALUE
        var top = Int.MAX_VALUE
        var right = Int.MIN_VALUE
        var bottom = Int.MIN_VALUE
        for (y in 0..(y1 - y0)) {
            var rowLeft = Int.MAX_VALUE
            var rowRight = Int.MIN_VALUE
            var count = 0
            for (x in 0 until w) {
                val p = px[y * w + x]
                val r = Color.red(p)
                val g = Color.green(p)
                val b = Color.blue(p)
                if (r in 150..235 && b - r >= 12 && b - g >= 16) {
                    count++
                    if (x0 + x < rowLeft) rowLeft = x0 + x
                    if (x0 + x > rowRight) rowRight = x0 + x
                }
            }
            if (count >= 0.3f * span) {
                if (rowLeft < left) left = rowLeft
                if (rowRight > right) right = rowRight
                if (y0 + y < top) top = y0 + y
                if (y0 + y > bottom) bottom = y0 + y
            }
        }
        if (right == Int.MIN_VALUE) return null
        return Rect(left.toFloat(), top.toFloat(), right.toFloat(), bottom.toFloat())
    }

    /**
     * The glyph-ink cluster nearest [nearX] in the horizontal band
     * above the anchor line: dark-pixel column projection, clusters
     * split by >=11% of the span of empty columns (the inter-word
     * spaces; letter gaps inside a word are narrower). This is
     * the word's actual ink on screen, wherever the page bitmap
     * currently sits — the ground truth the highlight must bracket.
     */
    private fun inkCluster(bmp: Bitmap, anchors: Anchors): Rect? {
        val span = anchors.span
        val yTop = (anchors.mid.y - 0.42f * span).toInt().coerceAtLeast(0)
        val yBot = (anchors.mid.y + 0.04f * span).toInt()
            .coerceAtMost(bmp.height - 1)
        if (yBot <= yTop) return null
        val w = bmp.width
        val colInk = BooleanArray(w)
        val rowTop = IntArray(w) { Int.MAX_VALUE }
        val rowBot = IntArray(w) { Int.MIN_VALUE }
        val px = IntArray(w * (yBot - yTop + 1))
        bmp.getPixels(px, 0, w, 0, yTop, w, yBot - yTop + 1)
        for (y in 0..(yBot - yTop)) {
            for (x in 0 until w) {
                val p = px[y * w + x]
                if (Color.red(p) < 150 && Color.green(p) < 150 &&
                    Color.blue(p) < 150
                ) {
                    colInk[x] = true
                    if (yTop + y < rowTop[x]) rowTop[x] = yTop + y
                    if (yTop + y > rowBot[x]) rowBot[x] = yTop + y
                }
            }
        }
        var best: Rect? = null
        var bestDist = Float.MAX_VALUE
        var x = 0
        while (x < w) {
            if (!colInk[x]) {
                x++
                continue
            }
            var end = x
            var gap = 0
            var probe = x
            while (probe < w) {
                if (colInk[probe]) {
                    end = probe
                    gap = 0
                } else {
                    gap++
                    if (gap >= maxOf(6, (0.11f * span).toInt())) break
                }
                probe++
            }
            var top = Int.MAX_VALUE
            var bot = Int.MIN_VALUE
            for (cx in x..end) {
                if (rowTop[cx] < top) top = rowTop[cx]
                if (rowBot[cx] > bot) bot = rowBot[cx]
            }
            val rect = Rect(
                x.toFloat(), top.toFloat(), end.toFloat(), bot.toFloat()
            )
            val dist = abs(rect.center.x - anchors.mid.x)
            if (rect.width > 0.3f * span && dist < bestDist) {
                bestDist = dist
                best = rect
            }
            x = end + 1
        }
        return best
    }

    private data class Stage(
        val tag: String,
        val anchors: Anchors,
        val tint: Rect,
        val ink: Rect
    )

    private fun measure(tag: String): Stage {
        composeRule.waitForIdle()
        val a = anchors(tag)
        val bmp = captureRoot()
        val tint = tintBounds(bmp, a)
        assertTrue("[$tag] highlight tint must be visible", tint != null)
        val ink = inkCluster(bmp, a)
        assertTrue("[$tag] glyph ink cluster must be visible", ink != null)
        val stage = Stage(tag, a, tint!!, ink!!)
        println(
            "PdfSelectionGlue[$tag] tint=${stage.tint} ink=${stage.ink} " +
                "inkCentreOffset=${stage.ink.center.x - stage.tint.center.x} " +
                "startAnchorToTintLeft=${a.start.x - stage.tint.left} " +
                "endAnchorToTintRight=${a.end.x - stage.tint.right}"
        )
        // The highlight brackets the same glyphs: ink centred in
        // the tint, anchors on the tint's ends.
        assertTrue(
            "[$tag] ink centre ${stage.ink.center.x} must sit in the " +
                "highlight centre ${stage.tint.center.x} " +
                "(>${0.08f * a.span + 6f}px off — highlight slid off the word)",
            abs(stage.ink.center.x - stage.tint.center.x) <=
                0.08f * a.span + 6f
        )
        assertTrue(
            "[$tag] start anchor ${a.start.x} must sit on the highlight " +
                "left ${stage.tint.left} (±10px)",
            abs(a.start.x - stage.tint.left) <= 10f
        )
        assertTrue(
            "[$tag] end anchor ${a.end.x} must sit on the highlight " +
                "right ${stage.tint.right} (±10px)",
            abs(a.end.x - stage.tint.right) <= 10f
        )
        return stage
    }

    private fun assertNoSnap(held: Stage, settled: Stage) {
        val dStart = settled.anchors.start - held.anchors.start
        val dEnd = settled.anchors.end - held.anchors.end
        val dTint = settled.tint.center - held.tint.center
        println(
            "PdfSelectionGlue[${held.tag}->${settled.tag}] settle deltas " +
                "start=$dStart end=$dEnd tintCentre=$dTint"
        )
        assertTrue(
            "[${held.tag}] start anchor snapped $dStart at settle (>8px)",
            dStart.getDistance() <= 8f
        )
        assertTrue(
            "[${held.tag}] end anchor snapped $dEnd at settle (>8px)",
            dEnd.getDistance() <= 8f
        )
        assertTrue(
            "[${held.tag}] highlight snapped $dTint at settle (>8px)",
            dTint.getDistance() <= 8f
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
        println("PdfSelectionGlue[screenshot] $name ok=$ok path=${file.absolutePath}")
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
                println("PdfSelectionGlue[screenshot] $name exported: $uri")
            }.onFailure {
                println(
                    "PdfSelectionGlue[screenshot] $name export FAILED: ${it.message}"
                )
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

    private fun pressSecond() {
        val point = pointFor(180.0, 640.0)
        composeRule.mainClock.advanceTimeBy(400)
        composeRule.waitForIdle()
        rootNode().performTouchInput { down(point) }
        composeRule.mainClock.advanceTimeBy(1_200)
        composeRule.waitForIdle()
        rootNode().performTouchInput { up() }
        composeRule.waitForIdle()
        Thread.sleep(400)
        composeRule.waitForIdle()
    }

    private fun copyAndRead(tag: String): String {
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        val copy = device.wait(Until.findObject(By.text("Copy")), 8_000)
        assertTrue("[$tag] the pill must offer Copy", copy != null)
        clearClipboard()
        copy!!.click()
        Thread.sleep(500)
        val text = clipboardText()
        println("PdfSelectionGlue[$tag] clipboard after Copy: '$text'")
        return text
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

    // ---------------- the glue test

    @Test(timeout = 600_000)
    fun selectionStaysGlued_duringPinchAndPan_noSnapAtSettle() {
        openPdf()

        // ---------- 100%: select SECOND, selection stays live
        pressSecond()
        screenshot("pdf-glue-100.png")
        val s100 = measure("glue-100")
        assertTrue(
            "[glue-100] highlight width ${s100.tint.width} must be one " +
                "word at 100% (75..220px)",
            s100.tint.width in 75f..220f
        )

        // ---------- pinch to ~1.6x, pointers HELD. Fingers start
        // well clear of both handles (a first down inside the grab
        // slop makes the gesture selection-owned and the injected
        // pinch never becomes a transform — run 48536466998:
        // anchors byte-identical after the held pinch), and the
        // whole pinch is one injection block, the geometry suite's
        // proven pinch-with-selection-live shape.
        val centre = Offset(
            s100.anchors.mid.x,
            s100.anchors.mid.y + 220f
        )
        rootNode().performTouchInput {
            down(0, centre - Offset(150f, 0f))
            down(1, centre + Offset(150f, 0f))
            advanceEventTime(60)
            for (i in 1..6) {
                moveBy(0, Offset(-16f, 0f))
                moveBy(1, Offset(16f, 0f))
                advanceEventTime(50)
            }
        }
        composeRule.waitForIdle()
        Thread.sleep(400)
        composeRule.waitForIdle()
        // Pointers still down: this is the defect's moment.
        screenshot("pdf-glue-zoom-held.png")
        val sZoomHeld = measure("glue-zoom-held")
        val zoomRatio = sZoomHeld.anchors.span / s100.anchors.span
        println(
            "PdfSelectionGlue[zoom] held span ratio=$zoomRatio " +
                "tint width ratio=${sZoomHeld.tint.width / s100.tint.width}"
        )
        assertTrue(
            "[glue-zoom-held] anchors must ALREADY have spread with the " +
                "held pinch (span ratio $zoomRatio, want 1.35..2.2) — " +
                "a ratio near 1 means the overlay waited for settle",
            zoomRatio in 1.35f..2.2f
        )

        // ---------- release: no snap at settle
        rootNode().performTouchInput {
            up(0); up(1)
        }
        composeRule.waitForIdle()
        Thread.sleep(2_500)
        composeRule.waitForIdle()
        screenshot("pdf-glue-zoom-settled.png")
        val sZoomSettled = measure("glue-zoom-settled")
        assertNoSnap(sZoomHeld, sZoomSettled)

        // ---------- pan (-150,-100), pointer HELD
        val root = rootNode().fetchSemanticsNode().boundsInRoot
        val panFrom = Offset(
            sZoomSettled.tint.center.x,
            minOf(root.height - 140f, sZoomSettled.tint.bottom + 340f)
        )
        rootNode().performTouchInput {
            down(panFrom)
            advanceEventTime(40)
            for (i in 1..6) {
                moveBy(Offset(-25f, -100f / 6f))
                advanceEventTime(50)
            }
        }
        composeRule.waitForIdle()
        Thread.sleep(400)
        composeRule.waitForIdle()
        screenshot("pdf-glue-pan-held.png")
        val sPanHeld = measure("glue-pan-held")
        val anchorDelta = sPanHeld.anchors.mid - sZoomSettled.anchors.mid
        val tintDelta = sPanHeld.tint.center - sZoomSettled.tint.center
        val inkDelta = sPanHeld.ink.center - sZoomSettled.ink.center
        println(
            "PdfSelectionGlue[pan] held deltas anchor=$anchorDelta " +
                "tint=$tintDelta ink=$inkDelta"
        )
        assertTrue(
            "[glue-pan-held] anchors must ALREADY have moved with the " +
                "held pan (delta $anchorDelta, want magnitude >=50px)",
            anchorDelta.getDistance() >= 50f
        )
        assertTrue(
            "[glue-pan-held] anchor delta $anchorDelta must match the " +
                "page ink delta $inkDelta (±10px)",
            (anchorDelta - inkDelta).getDistance() <= 10f
        )

        // ---------- release: no snap; same glyphs still selected
        rootNode().performTouchInput { up() }
        composeRule.waitForIdle()
        Thread.sleep(1_500)
        composeRule.waitForIdle()
        screenshot("pdf-glue-pan-settled.png")
        val sPanSettled = measure("glue-pan-settled")
        assertNoSnap(sPanHeld, sPanSettled)
        assertTrue(
            "[glue-final] Copy must return exactly 'SECOND' — the same " +
                "glyphs stayed selected through zoom and pan",
            copyAndRead("glue-final") == "SECOND"
        )
        println(
            "PdfSelectionGlue DONE: glued during held pinch + pan, " +
                "no settle snap, clipboard 'SECOND'"
        )
    }
}
