package com.drdisagree.teledrive.presentation.preview

import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.pdf.PdfDocument
import android.os.Debug
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeUp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.io.FileOutputStream
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * vc203 (report 82 note 3) — INSTRUMENTED render proof for the PDF
 * viewer. vc202's viewer opened NOTHING on Pranto's phone: every PDF
 * sat forever on the loading spinner, while all of vc202's host unit
 * tests passed — because they only fed explicit viewports to the pure
 * layout/step helpers and never composed [PdfPreview] itself.
 *
 * Root cause (code-proven): vc202's PdfPreview returned LoadingState
 * whenever the content layout was null; the layout requires
 * viewport.width > 0; and `viewport` was written ONLY by the
 * onSizeChanged of the page Box BELOW that early return — a Box that
 * was therefore never composed. Deterministic deadlock: spinner
 * forever, every file, every device.
 *
 * This test composes the REAL [PdfPreview] surface against a real
 * multi-page PDF generated in-test (PdfDocument: white pages with a
 * large black block and large text — self-contained, no assets, no
 * network) and asserts, in order:
 *  1. a node with the page-1 content description ("Page 1") appears
 *     within 20 s — that node is the rendered page's Image, composed
 *     only after PdfRenderer produced the page bitmap; on the vc202
 *     code this times out because composition never gets past the
 *     loading state;
 *  2. a pixel capture of the composed root is NOT uniform and
 *     contains a substantial number of near-black pixels in the page
 *     area — the page's actual ink reached the screen, not just a
 *     placeholder/blank rect (PdfPage composes an empty Box for an
 *     unrendered page, which carries no content description and no
 *     dark pixels).
 *
 * Planted-failure: restoring the vc202 early return
 * (`if (layout == null) { LoadingState(...); return }` before the
 * measuring Box) makes assertion 1 time out — see the slice report.
 *
 * Run: connectedDebugAndroidTest filtered to this class.
 */
@RunWith(AndroidJUnit4::class)
class PdfRenderSmokeTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    /**
     * Writes a [pages]-page PDF of LARGE dense pages (1224x1584 pt —
     * twice the linear size of the default fixture, with several
     * ink blocks per page) and returns its file. This is the
     * scanned-book shape from the vc206 field report: big pages
     * whose full-page renders are tens of MB, so a viewer that
     * renders pages instead of viewport regions grows exactly the
     * way vc205 did.
     */
    private fun generateLargeFixturePdf(pages: Int = 30): File {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File(context.cacheDir, "pdf-long-session-fixture-$pages.pdf")
        val document = PdfDocument()
        try {
            val blockPaint = Paint().apply { color = Color.BLACK }
            val textPaint = Paint().apply {
                color = Color.BLACK
                textSize = 64f
                isAntiAlias = true
            }
            repeat(pages) { index ->
                val pageInfo = PdfDocument.PageInfo.Builder(1224, 1584, index + 1).create()
                val page = document.startPage(pageInfo)
                // Four dense blocks per page: ink across the whole
                // page, so any rendered region contains real pixels.
                for (row in 0 until 4) {
                    val top = 80f + row * 380f
                    page.canvas.drawRect(RectF(80f, top, 1144f, top + 240f), blockPaint)
                }
                page.canvas.drawText("LONG SESSION PAGE ${index + 1}", 80f, 1560f, textPaint)
                document.finishPage(page)
            }
            FileOutputStream(file).use { out -> document.writeTo(out) }
        } finally {
            document.close()
        }
        assertTrue("large fixture PDF must exist and be non-empty", file.isFile && file.length() > 0)
        return file
    }

    /** Total PSS of this process in KB, or -1 if unavailable. */
    private fun totalPssKb(): Int {
        val info = Debug.MemoryInfo()
        Debug.getMemoryInfo(info)
        return info.totalPss
    }

    /** Writes a [pages]-page PDF (612x792 pt pages, black block + text) and returns its file. */
    private fun generateFixturePdf(pages: Int = 3): File {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File(context.cacheDir, "pdf-render-smoke-fixture-$pages.pdf")
        val document = PdfDocument()
        try {
            val blockPaint = Paint().apply { color = Color.BLACK }
            val textPaint = Paint().apply {
                color = Color.BLACK
                textSize = 48f
                isAntiAlias = true
            }
            repeat(pages) { index ->
                val pageInfo = PdfDocument.PageInfo.Builder(612, 792, index + 1).create()
                val page = document.startPage(pageInfo)
                // A solid black block covering the top third of the page:
                // unambiguous ink for the pixel assertion below.
                page.canvas.drawRect(RectF(56f, 56f, 556f, 300f), blockPaint)
                page.canvas.drawText("RENDER SMOKE PAGE ${index + 1}", 56f, 420f, textPaint)
                page.canvas.drawText("The quick brown fox 0123456789", 56f, 500f, textPaint)
                document.finishPage(page)
            }
            FileOutputStream(file).use { out -> document.writeTo(out) }
        } finally {
            document.close()
        }
        assertTrue("fixture PDF must exist and be non-empty", file.isFile && file.length() > 0)
        return file
    }

    @Test
    fun pdfPreviewActuallyRendersPagePixels() {
        val fixture = generateFixturePdf()

        composeRule.setContent {
            MaterialTheme {
                PdfPreview(path = fixture.absolutePath)
            }
        }

        // 1. The rendered page's Image node must appear. On vc202 this
        // never happens (permanent loading spinner).
        try {
            composeRule.waitUntil(timeoutMillis = 20_000) {
                composeRule
                    .onAllNodesWithContentDescription("Page 1")
                    .fetchSemanticsNodes()
                    .isNotEmpty()
            }
        } catch (e: Throwable) {
            fail("Page 1 never rendered within 20s — the viewer is stuck " +
                "(vc202 spinner deadlock shape): ${e.message}")
        }
        composeRule.waitForIdle()

        // 2. Pixel proof: capture the root and require real ink — many
        // near-black pixels (the fixture's black block + text) and a
        // non-uniform frame (page white + ink + background).
        val bitmap = composeRule.onRoot().captureToImage().asAndroidBitmap()
        val width = bitmap.width
        val height = bitmap.height
        assertTrue("capture must have real size", width > 100 && height > 100)
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        var dark = 0
        val distinct = HashSet<Int>()
        for (p in pixels) {
            distinct.add(p)
            val r = Color.red(p)
            val g = Color.green(p)
            val b = Color.blue(p)
            if (r < 40 && g < 40 && b < 40) dark++
        }
        val darkFraction = dark.toDouble() / pixels.size
        assertTrue(
            "expected the fixture's black block/text on screen " +
                "(dark pixel fraction=$darkFraction, distinct colors=${distinct.size})",
            darkFraction > 0.02
        )
        assertTrue(
            "frame must not be uniform (distinct colors=${distinct.size})",
            distinct.size > 4
        )
    }

    /**
     * vc205 (report 84 note 3) — the crash slice's scroll pass: a
     * 12-page PDF, composed for real, then driven through repeated
     * programmatic upward swipes (the viewer's own single-finger
     * scroll path). The vc203-on-device failure was a force close
     * while scrolling / staying in a book, from unbounded bitmap
     * memory (see PdfMemoryBudgetTest for the arithmetic); this
     * pass asserts the viewer survives the scroll, keeps rendering
     * (some page's Image node is present at the end), and that a
     * later page actually reaches the screen — scrolling rendered
     * new pages instead of wedging or blanking.
     *
     * This is a smoke pass, not the memory proof: the hard bound is
     * proven by the host-side budget arithmetic; the device-owed
     * remainder (a real 38 MB scanned book on the itel S23) is in
     * the slice report.
     */
    @Test
    fun pdfPreviewSurvivesMultiPageScrollPass() {
        val fixture = generateFixturePdf(pages = 12)

        composeRule.setContent {
            MaterialTheme {
                PdfPreview(path = fixture.absolutePath)
            }
        }
        try {
            composeRule.waitUntil(timeoutMillis = 20_000) {
                composeRule
                    .onAllNodesWithContentDescription("Page 1")
                    .fetchSemanticsNodes()
                    .isNotEmpty()
            }
        } catch (e: Throwable) {
            fail("Page 1 never rendered within 20s: ${e.message}")
        }

        // Scroll through the book: eight full upward swipes with
        // idle waits between them, so base renders, cache evictions
        // and windowed composition all cycle repeatedly.
        repeat(8) {
            composeRule.onRoot().performTouchInput { swipeUp() }
            composeRule.waitForIdle()
            Thread.sleep(250)
        }
        composeRule.waitForIdle()

        // Survival + progress: the viewer is still alive (this test
        // running at all proves no process crash) and SOME page is
        // rendered — and it is no longer page 1 alone at the top:
        // at least one later page's node must have been composed
        // during the pass (fetch all page nodes that exist now).
        val laterPages = (2..12).count { page ->
            composeRule
                .onAllNodesWithContentDescription("Page $page")
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        assertTrue(
            "expected a later page to be composed after scrolling (found $laterPages)",
            laterPages >= 1
        )
    }

    /**
     * vc206 (report 87 note 5) — the LONG zoomed reading session +
     * file-switch gate. vc205 crashed on the itel S23 mid-reading,
     * zoomed into a 38.6 MB / 58-page scanned book, and again when
     * switching PDF -> TXT. This test drives the same shape against
     * a 30-page large-page fixture:
     *
     *  1. open, double-tap to the 2.5x mid level (the viewer's own
     *     double-tap cycle), then read: repeated upward + sideways
     *     swipes with idle waits, so settle after settle publishes
     *     new tile regions while zoomed — the exact vc205 churn;
     *  2. double-tap again to 6x (max), keep panning and reading;
     *  3. switch the composed content PDF -> text -> PDF -> text ->
     *     PDF rapidly (state-driven content swap inside one
     *     setContent, the pager's disposal shape), each switch
     *     disposing the whole PDF surface while tile renders may be
     *     in flight — the vc205 use-after-close shape;
     *  4. after the final switch back, page 1 must render again.
     *
     * Survival is the primary assertion: a native crash or OOM kill
     * (the field failure) terminates the test process and fails the
     * run. The hard memory bound itself is proven host-side by
     * PdfViewportTilesTest (rendered pixels are viewport-capped by
     * construction); here PSS is sampled before/after and asserted
     * only against catastrophic growth (> 350 MB over the session),
     * so the gate cannot flake on emulator noise.
     *
     * Planted failure: against the vc205 code this session is the
     * field repro in miniature — full-page settled renders of
     * 2448x3168 px pages at bucket 2.5 are ~31 MB per page before
     * the region path, the switch disposes the renderer under
     * in-flight renders, and the process dies or the PSS bound
     * trips. See the slice report for the A/B run.
     */
    @Test
    fun pdfPreviewSurvivesLongZoomedSessionAndFileSwitching() {
        val fixture = generateLargeFixturePdf(pages = 30)
        var showPdf by mutableStateOf(true)

        composeRule.setContent {
            MaterialTheme {
                if (showPdf) {
                    PdfPreview(path = fixture.absolutePath)
                } else {
                    Box(modifier = Modifier.fillMaxSize()) {
                        Text("PLAIN TEXT FILE CONTENT")
                    }
                }
            }
        }
        try {
            composeRule.waitUntil(timeoutMillis = 20_000) {
                composeRule
                    .onAllNodesWithContentDescription("Page 1")
                    .fetchSemanticsNodes()
                    .isNotEmpty()
            }
        } catch (e: Throwable) {
            fail("Page 1 never rendered within 20s: ${e.message}")
        }
        composeRule.waitForIdle()
        val pssBeforeKb = totalPssKb()

        // 1. Double-tap to 2.5x, then read while zoomed: many
        // settle-separated swipes in both axes.
        composeRule.onRoot().performTouchInput { doubleClick(center) }
        composeRule.waitForIdle()
        Thread.sleep(600)
        repeat(10) { i ->
            composeRule.onRoot().performTouchInput { swipeUp() }
            composeRule.waitForIdle()
            Thread.sleep(400)
            if (i % 3 == 0) {
                composeRule.onRoot().performTouchInput {
                    swipe(Offset(center.x * 0.8f, center.y), Offset(center.x * 0.3f, center.y), 400)
                }
                composeRule.waitForIdle()
                Thread.sleep(400)
            }
        }

        // 2. Double-tap to 6x max, keep reading zoomed deep.
        composeRule.onRoot().performTouchInput { doubleClick(center) }
        composeRule.waitForIdle()
        Thread.sleep(600)
        repeat(6) {
            composeRule.onRoot().performTouchInput { swipeUp() }
            composeRule.waitForIdle()
            Thread.sleep(400)
        }

        // Still alive and rendering some page after the zoomed read.
        val anyPage = (1..30).any { page ->
            composeRule
                .onAllNodesWithContentDescription("Page $page")
                .fetchSemanticsNodes()
                .isNotEmpty()
        }
        assertTrue("expected a rendered page after the zoomed session", anyPage)

        // 3. Rapid file switching PDF -> text -> PDF -> text -> PDF.
        repeat(2) {
            composeRule.runOnIdle { showPdf = false }
            composeRule.waitForIdle()
            composeRule.onNodeWithText("PLAIN TEXT FILE CONTENT").assertExists()
            Thread.sleep(300)
            composeRule.runOnIdle { showPdf = true }
            try {
                composeRule.waitUntil(timeoutMillis = 20_000) {
                    composeRule
                        .onAllNodesWithContentDescription("Page 1")
                        .fetchSemanticsNodes()
                        .isNotEmpty()
                }
            } catch (e: Throwable) {
                fail("Page 1 never re-rendered after file switch: ${e.message}")
            }
            composeRule.waitForIdle()
            Thread.sleep(300)
        }

        // 4. Bounded memory: no catastrophic growth across the whole
        // session (the bound itself is proven host-side; this only
        // trips on a runaway).
        val pssAfterKb = totalPssKb()
        if (pssBeforeKb > 0 && pssAfterKb > 0) {
            val growthMb = (pssAfterKb - pssBeforeKb) / 1024
            println("PdfLongSession PSS growth: ${growthMb}MB ($pssBeforeKb -> $pssAfterKb KB)")
            assertTrue(
                "PSS grew by ${growthMb}MB across the zoomed session + switches",
                growthMb < 350
            )
        }
    }
}
