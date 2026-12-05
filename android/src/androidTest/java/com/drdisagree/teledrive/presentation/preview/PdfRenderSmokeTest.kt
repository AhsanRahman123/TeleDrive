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
     * Writes a PDF whose first page carries a fine vertical-stripe
     * band (3 pt stripes, 56..556 pt across a 612 pt page) plus text.
     * The stripes are the sharpness probe: rendered at the displayed
     * resolution they stay near-black / near-white with hundreds of
     * luminance transitions per row; rendered at a lower resolution
     * and upscaled (the vc206-at-1x shape on any viewport whose width
     * is not exactly the base render's fixed 1080 px, and the base
     * budget ladder's degraded widths everywhere) they collapse
     * toward mid-grey and the transition count craters.
     */
    private fun generateStripeFixturePdf(): File {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File(context.cacheDir, "pdf-sharpness-fixture.pdf")
        val document = PdfDocument()
        try {
            val black = Paint().apply { color = Color.BLACK }
            val white = Paint().apply { color = Color.WHITE }
            val textPaint = Paint().apply {
                color = Color.BLACK
                textSize = 48f
                isAntiAlias = true
            }
            repeat(3) { index ->
                val pageInfo = PdfDocument.PageInfo.Builder(612, 792, index + 1).create()
                val page = document.startPage(pageInfo)
                page.canvas.drawRect(RectF(0f, 0f, 612f, 792f), white)
                var x = 56f
                var dark = true
                while (x < 556f) {
                    if (dark) page.canvas.drawRect(RectF(x, 80f, x + 3f, 320f), black)
                    x += 3f
                    dark = !dark
                }
                page.canvas.drawText("SHARPNESS PAGE ${index + 1}", 56f, 420f, textPaint)
                page.canvas.drawText("The quick brown fox 0123456789", 56f, 500f, textPaint)
                document.finishPage(page)
            }
            FileOutputStream(file).use { out -> document.writeTo(out) }
        } finally {
            document.close()
        }
        assertTrue("stripe fixture PDF must exist and be non-empty", file.isFile && file.length() > 0)
        return file
    }

    /**
     * Stripe-band statistics for one capture: sliding a 20-row
     * window over the capture's central x-range (inside the stripe
     * band horizontally wherever the page sits vertically), returns
     * (nearBlackFraction, nearWhiteFraction, avgTransitionsPerRow)
     * for the window with the strongest stripe signal.
     */
    private fun stripeStats(bitmap: android.graphics.Bitmap): Triple<Double, Double, Double> {
        val w = bitmap.width
        val h = bitmap.height
        val x0 = (w * 0.15f).toInt()
        val x1 = (w * 0.85f).toInt()
        val span = x1 - x0
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        val darkRow = DoubleArray(h)
        val brightRow = DoubleArray(h)
        val transRow = DoubleArray(h)
        for (y in 0 until h) {
            var dark = 0
            var bright = 0
            var trans = 0
            var prevAbove = -1
            val rowOff = y * w
            for (x in x0 until x1) {
                val p = pixels[rowOff + x]
                val lum = (Color.red(p) + Color.green(p) + Color.blue(p)) / 3
                if (lum < 60) dark++
                if (lum > 195) bright++
                val above = if (lum > 128) 1 else 0
                if (prevAbove >= 0 && above != prevAbove) trans++
                prevAbove = above
            }
            darkRow[y] = dark.toDouble() / span
            brightRow[y] = bright.toDouble() / span
            transRow[y] = trans.toDouble()
        }
        val window = 20
        var best = Triple(0.0, 0.0, 0.0)
        var bestScore = -1.0
        var dSum = 0.0
        var bSum = 0.0
        var tSum = 0.0
        for (y in 0 until h) {
            dSum += darkRow[y]
            bSum += brightRow[y]
            tSum += transRow[y]
            if (y >= window) {
                dSum -= darkRow[y - window]
                bSum -= brightRow[y - window]
                tSum -= transRow[y - window]
            }
            if (y >= window - 1) {
                val d = dSum / window
                val b = bSum / window
                // Score by the weaker of the two fractions: the stripe
                // band is the only region where BOTH near-black and
                // near-white are plentiful (~0.5 each). Scoring by
                // d + b instead was a bug — dark and bright are disjoint
                // classes, so d + b <= 1.0 everywhere and an all-white
                // margin window scores a perfect 1.0 and, being scanned
                // first, always won, reporting dark=0 no matter how
                // sharp the stripes below it were (CI run 47491922604).
                val score = minOf(d, b)
                if (score > bestScore) {
                    bestScore = score
                    best = Triple(d, b, tSum / window)
                }
            }
        }
        return best
    }

    private fun assertSharpAt1x(bitmap: android.graphics.Bitmap, label: String) {
        val (dark, bright, transitions) = stripeStats(bitmap)
        println("PdfSharpness[$label]: dark=$dark bright=$bright transitions/row=$transitions")
        assertTrue(
            "[$label] stripe band must keep near-black cores at 1x " +
                "(dark fraction=$dark) — a low-resolution render upscaled " +
                "washes the stripes toward grey",
            dark > 0.25
        )
        assertTrue(
            "[$label] stripe band must keep near-white cores at 1x (bright fraction=$bright)",
            bright > 0.25
        )
        assertTrue(
            "[$label] stripe band must keep its fine structure at 1x " +
                "(transitions/row=$transitions)",
            transitions > 120.0
        )
    }

    /**
     * vc207 — the 1x outcome gate. vc206 at normal zoom never ran
     * the settled tile pipeline (bucket 0 at scale <= 1.05), so the
     * settled page was only the fixed-1080px base render, and its
     * admission path could drop a page's displayed tile set to admit
     * another page's — sharp -> blurry -> sharp flicker.
     *
     * This test, at 1x with NO zoom and NO input after opening:
     *  1. waits for page 1 and for the settle pipeline to land;
     *  2. asserts the stripe band is SHARP in the capture (rendered
     *     at the displayed resolution, not an upscale);
     *  3. waits 4 more seconds with no input and captures again:
     *     the frame must be pixel-stable (>= 99.9% identical) AND
     *     still sharp — a settled page may not be replaced,
     *     downgraded, or blanked while the user is just reading it.
     *
     * Planted failure: the resolution half is pinned host-side
     * (PdfHiResTest: vc206's pdfZoomBucketTenths(1f) == 0 fails the
     * bucket-10 assertion; PdfViewportTilesTest pins the exact
     * displayed-size target at 720 and 1080 px widths). On the
     * pixel_6 emulator (1080 px wide) vc206's base width coincides
     * with the display width, so this capture alone cannot convict
     * vc206's 1x path — the slice report says so plainly.
     */
    @Test
    fun pdfPreviewAt1xSettlesSharpAndStaysStable() {
        val fixture = generateStripeFixturePdf()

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
        composeRule.waitForIdle()
        // Settle delay is 300 ms; tile renders follow on IO. Give the
        // settle pipeline ample time, polling the capture until the
        // sharp layer is actually on screen.
        var settledBitmap: android.graphics.Bitmap? = null
        val deadline = System.currentTimeMillis() + 25_000
        while (System.currentTimeMillis() < deadline) {
            Thread.sleep(700)
            composeRule.waitForIdle()
            val capture = composeRule.onRoot().captureToImage().asAndroidBitmap()
            val (dark, bright, transitions) = stripeStats(capture)
            if (dark > 0.25 && bright > 0.25 && transitions > 120.0) {
                settledBitmap = capture
                break
            }
            settledBitmap = capture
        }
        val first = settledBitmap ?: throw AssertionError("no capture taken")
        assertSharpAt1x(first, "settled")

        // No input at all for 4 s: just reading. The settled page
        // must not move, swap, downgrade, or blank.
        Thread.sleep(4_000)
        composeRule.waitForIdle()
        val second = composeRule.onRoot().captureToImage().asAndroidBitmap()
        assertSharpAt1x(second, "settled+4s")
        assertTrue(
            "capture size changed while idle (${first.width}x${first.height} -> " +
                "${second.width}x${second.height})",
            first.width == second.width && first.height == second.height
        )
        val a = IntArray(first.width * first.height)
        val b = IntArray(second.width * second.height)
        first.getPixels(a, 0, first.width, 0, 0, first.width, first.height)
        second.getPixels(b, 0, second.width, 0, 0, second.width, second.height)
        var different = 0
        for (i in a.indices) {
            if (a[i] != b[i]) different++
        }
        val diffFraction = different.toDouble() / a.size
        println("PdfStability: differing pixels fraction=$diffFraction")
        assertTrue(
            "a settled page changed under no input: $different of ${a.size} " +
                "pixels differ ($diffFraction)",
            diffFraction < 0.001
        )
    }

    /**
     * vc208 — the SCROLL-PERIOD gate (CI-only; NOT run in the VM —
     * no emulator there, exactly like the rest of this class; the
     * scheduling logic itself is pinned host-side by
     * PdfLiveWindowTest).
     *
     * vc207's defect: tiles were requested ONLY by the settle
     * detector (300 ms of quiet, gesture-free), then rendered
     * sequentially and swapped in whole — 0.26–1.37 s of blur after
     * every stop on Pranto's phone. vc208 requests tiles for the
     * LIVE window during motion and publishes them per tile.
     *
     * This test separates the two pipelines by TIME, at 2.5x (where
     * the base render is an upscale and the stripe probe can tell
     * base from tiles — at 1x on a 1080 px emulator they coincide,
     * see the vc207 gate's note):
     *  1. open the stripe fixture, double-tap to 2.5x, wait until
     *     page 1's band is sharp (the zoomed settle landed);
     *  2. drag up ~1.2 viewport heights in one gesture, bringing
     *     page 2's stripe band into view, and release;
     *  3. capture in a tight loop for the first 250 ms after
     *     release — INSIDE PDF_SETTLE_DELAY_MS (300 ms), so the
     *     settle detector cannot even have published yet, let alone
     *     rendered — and require a sharp frame in that window.
     * On vc207 no sharp frame can exist that early (settle 300 ms
     * + a whole-set render still ahead of it); on vc208 the live
     * pass rendered page 2's tiles during the drag / in the
     * immediate stop pass, so the band is already sharp.
     */
    @Test
    fun pdfPreviewRendersTilesDuringScrollNotOnlyOnSettle() {
        val fixture = generateStripeFixturePdf()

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
        composeRule.waitForIdle()

        // 1. Zoom to 2.5x and wait for the sharp tile layer.
        composeRule.onRoot().performTouchInput { doubleClick(center) }
        composeRule.waitForIdle()
        val zoomDeadline = System.currentTimeMillis() + 25_000
        var zoomedSharp = false
        while (System.currentTimeMillis() < zoomDeadline && !zoomedSharp) {
            Thread.sleep(500)
            composeRule.waitForIdle()
            val capture = composeRule.onRoot().captureToImage().asAndroidBitmap()
            val (dark, bright, transitions) = stripeStats(capture)
            zoomedSharp = dark > 0.25 && bright > 0.25 && transitions > 120.0
        }
        assertTrue("page 1 band never became sharp at 2.5x", zoomedSharp)

        // 2. One long drag up: page 2's band enters the viewport.
        composeRule.onRoot().performTouchInput {
            swipe(
                Offset(center.x, center.y * 1.6f),
                Offset(center.x, center.y * 0.4f),
                900
            )
        }

        // 3. Sharp must already be there within the settle delay.
        val windowDeadline = System.currentTimeMillis() + 250
        var sharpDuringWindow = false
        var attempts = 0
        while (System.currentTimeMillis() < windowDeadline) {
            attempts++
            val capture = composeRule.onRoot().captureToImage().asAndroidBitmap()
            val (dark, bright, transitions) = stripeStats(capture)
            println(
                "PdfScrollPeriod[$attempts]: dark=$dark bright=$bright transitions=$transitions"
            )
            if (dark > 0.25 && bright > 0.25 && transitions > 120.0) {
                sharpDuringWindow = true
                break
            }
            Thread.sleep(40)
        }
        assertTrue(
            "no sharp frame within 250ms of scroll end ($attempts captures) — " +
                "tiles were not rendered during the scroll (vc207 settle-only shape)",
            sharpDuringWindow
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
