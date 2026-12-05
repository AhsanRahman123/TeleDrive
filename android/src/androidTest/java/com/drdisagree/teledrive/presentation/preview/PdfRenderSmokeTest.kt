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
import androidx.compose.ui.test.onNodeWithContentDescription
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
     * Writes a PDF whose pages carry a fine vertical-stripe
     * band (3 pt stripes, 56..556 pt across a 612 pt page) and
     * NOTHING else. The stripes are the sharpness probe: rendered
     * at the displayed resolution they stay near-black / near-white
     * with hundreds of luminance transitions per row; rendered at
     * a lower resolution and upscaled (the vc206-at-1x shape on any
     * viewport whose width is not exactly the base render's fixed
     * 1080 px, and the base budget ladder's degraded widths
     * everywhere) they collapse toward mid-grey.
     *
     * The pages deliberately carry no text: [stripeBandStats]
     * scores a capture by its best 20-row window over the whole
     * frame, and a dense text line is a competing
     * high-min(dark, bright) texture — host-harness runs of the
     * corrected gate showed a text window out-scoring the
     * upscaled band (min(dark, bright) 0.420 vs the band's 0.411)
     * and reporting the TEXT's transitions and mid-grey in place
     * of the band's. With the band as the page's only texture,
     * the best window is the band.
     */
    private fun generateStripeFixturePdf(): File {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val file = File(context.cacheDir, "pdf-sharpness-fixture.pdf")
        val document = PdfDocument()
        try {
            val black = Paint().apply { color = Color.BLACK }
            val white = Paint().apply { color = Color.WHITE }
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
     * Stripe-band statistics of a capture's strongest stripe window.
     * [windowTop] is the first row of that window in the capture, so
     * a failing gate can save the EXACT rows it scored (see
     * [dumpGateEvidence]) instead of asking the next diagnosis to
     * re-derive them from aggregate numbers.
     */
    private data class StripeBandStats(
        val dark: Double,
        val bright: Double,
        val transitions: Double,
        val midGrey: Double,
        val windowTop: Int
    )

    /**
     * Stripe-band statistics for one capture: sliding a 20-row
     * window over the capture's central x-range (inside the stripe
     * band horizontally wherever the page sits vertically), returns
     * the (nearBlackFraction, nearWhiteFraction,
     * avgTransitionsPerRow, midGreyFraction) of the window with the
     * strongest stripe signal. Mid-grey is the fraction of sampled
     * pixels with luminance in [60, 195] — neither near-black nor
     * near-white; it is what separates a native render from an
     * upscale (see [stripeSharpAtScale]).
     */
    private fun stripeBandStats(bitmap: android.graphics.Bitmap): StripeBandStats {
        val w = bitmap.width
        val h = bitmap.height
        val x0 = (w * 0.15f).toInt()
        val x1 = (w * 0.85f).toInt()
        val span = x1 - x0
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        val darkRow = DoubleArray(h)
        val brightRow = DoubleArray(h)
        val midRow = DoubleArray(h)
        val transRow = DoubleArray(h)
        for (y in 0 until h) {
            var dark = 0
            var bright = 0
            var mid = 0
            var trans = 0
            var prevAbove = -1
            val rowOff = y * w
            for (x in x0 until x1) {
                val p = pixels[rowOff + x]
                val lum = (Color.red(p) + Color.green(p) + Color.blue(p)) / 3
                if (lum < 60) dark++
                if (lum > 195) bright++
                if (lum in 60..195) mid++
                val above = if (lum > 128) 1 else 0
                if (prevAbove >= 0 && above != prevAbove) trans++
                prevAbove = above
            }
            darkRow[y] = dark.toDouble() / span
            brightRow[y] = bright.toDouble() / span
            midRow[y] = mid.toDouble() / span
            transRow[y] = trans.toDouble()
        }
        val window = 20
        var best = StripeBandStats(0.0, 0.0, 0.0, 0.0, 0)
        var bestScore = -1.0
        var dSum = 0.0
        var bSum = 0.0
        var mSum = 0.0
        var tSum = 0.0
        for (y in 0 until h) {
            dSum += darkRow[y]
            bSum += brightRow[y]
            mSum += midRow[y]
            tSum += transRow[y]
            if (y >= window) {
                dSum -= darkRow[y - window]
                bSum -= brightRow[y - window]
                mSum -= midRow[y - window]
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
                    best = StripeBandStats(d, b, tSum / window, mSum / window, y - window + 1)
                }
            }
        }
        return best
    }

    /** The original triple, kept for the 1x gate's assertions. */
    private fun stripeStats(bitmap: android.graphics.Bitmap): Triple<Double, Double, Double> {
        val stats = stripeBandStats(bitmap)
        return Triple(stats.dark, stats.bright, stats.transitions)
    }

    /**
     * Scale-aware stripe sharpness (report 97): is this capture's
     * stripe band a NATIVE render at [scale], not an upscale of a
     * lower-resolution one?
     *
     * The dark/bright cores are scale-invariant (~0.5 each for a
     * sharp band at any scale) and stay required. The other two
     * criteria are the scale-aware pair:
     *
     *  - transitions/row: the stripe period is 6 pt on a 612 pt
     *    page; sampled over the central 70% of the capture width,
     *    the expectation is 0.7 / (3/612) / scale = 142.8/scale
     *    for ANY crisp binarising render, native or upscaled (an
     *    upscale preserves the threshold crossings — host-harness
     *    measurement: 57.0 for both shapes at 2.5x). The old fixed
     *    > 120 threshold was calibrated at 1x and is
     *    arithmetically unreachable at 2.5x (142.8/2.5 ≈ 57) —
     *    report 97 flaw 1. Bound: half the expectation,
     *    > 0.5 * 142.8/scale (≈ > 28.6 at 2.5x). This criterion
     *    rejects mush; it cannot by itself reject an upscale.
     *
     *  - mid-grey fraction: the discriminator transitions cannot
     *    provide — recalibrated in run 47521966444 (report 99)
     *    from the REAL pipeline's measurement, after the first
     *    calibration failed on a healthy viewer. The history
     *    matters, because the wrong constant looked principled:
     *
     *    The host harness (coverage-AA synthetic renders) models
     *    every stripe edge as a ~1.3 display-px ramp at EVERY
     *    scale, so its native mid-grey falls as 0.13/scale
     *    (0.132 at 1x, 0.052 at 2.5x) and the original bound was
     *    2.1 * 0.13/scale = 0.109 at 2.5x. The real pipeline
     *    disagrees: in CI run 47521966444 the settled bucket-25
     *    render measured midGrey = 0.1290 on all 40 zoom polls,
     *    bit-identical, while dark (0.4261), bright (0.4449) and
     *    transitions (51.3, vs the 2.5x expectation ~57 and the
     *    28.6 bound) all sat at their correct 2.5x values. Only
     *    the mid-grey criterion failed. The alternative readings
     *    are excluded by those same numbers: a frame actually at
     *    ~1x would count ~135 transitions, not 51.3 (transitions
     *    pin the geometry to 2.5x); a window straddling band and
     *    margin would skew bright >> dark (measured dark ~ bright
     *    and dark + bright + midGrey = 1.0000 — the window is the
     *    band); a never-replaced upscale placeholder is the
     *    harness's 0.167 shape, not 0.129, and report 97 section 3
     *    traced the bucket-25 set admitted, rendered and
     *    published per tile. What remains is the ramp width:
     *    midGrey ~ (2 edges * ramp * 0.53) / period with the
     *    period 26.5 px at 2.5x, so the harness's native implies
     *    a 1.3 px ramp, its upscale a 4.2 px ramp, and the REAL
     *    native render a ~3.2 px ramp — Pdfium's AGG rasteriser,
     *    the tile bitmap's composition and the emulator's
     *    capture readback simply anti-alias wider than a box
     *    coverage model. A wider ramp raises mid-grey while
     *    leaving the binarised transitions and the dark/bright
     *    cores untouched: exactly the observed pattern.
     *
     *    New calibration, from measured points only. Real native
     *    at 2.5x: 0.1290, i.e. a scale-factored constant of
     *    0.1290 * 2.5 = 0.3225. Harness upscale of the 1x base at
     *    2.5x: 0.167, factored 0.4175 (an upscaled degraded-width
     *    base: 0.335, factored 0.84). The bound is the midpoint
     *    of the two factored constants: 0.37/scale = 0.148 at
     *    2.5x. The headroom is stated plainly because it is
     *    THIN: the bound sits 1.147x above the measured native
     *    value and 1.128x below the harness upscale — the total
     *    native<->upscale separation on this statistic is only
     *    1.29x, so no bound can do better than ~1.15x per side.
     *    (The degraded-base upscale is rejected with 2.26x
     *    headroom.) A two-scale transitions comparison was
     *    considered and rejected as the replacement: transitions
     *    are identical for native and upscale at the same scale
     *    (57.0 for both in the harness — crossings survive
     *    resampling), so comparing scales measures zoom
     *    geometry, not render provenance. The thin margin is
     *    precisely why a failing gate now saves the scored
     *    window itself ([dumpGateEvidence]): the next
     *    disagreement is settled by looking at the pixels, not
     *    by re-deriving constants from aggregate stats.
     *
     * The mid-grey discrimination only exists because scale > 1
     * separates the shapes; this predicate is calibrated for the
     * scroll gate's 2.5x and is not a general 1x test (the 1x
     * gate keeps its own triple in [assertSharpAt1x]).
     */
    private fun stripeSharpAtScale(stats: StripeBandStats, scale: Double): Boolean {
        val transitionsBound = 0.5 * 142.8 / scale
        val midGreyBound = 0.37 / scale
        return stats.dark > 0.25 && stats.bright > 0.25 &&
            stats.transitions > transitionsBound && stats.midGrey < midGreyBound
    }

    /**
     * Directories a failing gate writes its evidence PNGs to, in
     * preference order:
     *
     *  1. the `additionalTestOutputDir` instrumentation argument,
     *     when AGP supplies it — files written there are pulled
     *     back to the host under
     *     `android/build/outputs/androidTest-results/` (every file
     *     below it), one of
     *     the paths the CI `emulator-smoke-evidence` artifact
     *     collects (see .github/workflows/android-preview.yml);
     *  2. the app's external files dir — this project's existing
     *     on-device screenshot location (the
     *     AudioPlayerLayoutSmokeTest pattern), kept so the files
     *     exist on the device even when channel 1 is absent.
     *
     * Every write is logged with its absolute path; the per-test
     * logcat is itself collected as CI evidence, so the paths are
     * findable from the run either way.
     */
    private fun gateEvidenceDirs(): List<File> {
        val dirs = mutableListOf<File>()
        InstrumentationRegistry.getArguments()
            .getString("additionalTestOutputDir")
            ?.let { dirs += File(it) }
        InstrumentationRegistry.getInstrumentation().targetContext
            .getExternalFilesDir(null)?.let { dirs += it }
        return dirs
    }

    /**
     * Saves SEEABLE evidence for a failed gate stage: the full
     * captured frame and the EXACT scored window (the 20 rows
     * [StripeBandStats.windowTop] covers, over the scorer's
     * x in [15%, 85%] span) as PNGs, and logs the capture's
     * dimensions and the window's coordinates alongside the stats.
     *
     * Why this exists (report 99): run 47521966444's corrected
     * gate failed on mid-grey alone, and the only evidence was
     * four aggregate numbers — the diagnosis had to reason about
     * edge ramps it could not see. A gate whose failures cannot
     * be LOOKED at forces blind recalibration; this dump is the
     * fix for that, and it never throws: evidence-saving must not
     * change how the gate itself fails.
     */
    private fun dumpGateEvidence(
        tag: String,
        capture: android.graphics.Bitmap,
        stats: StripeBandStats
    ) {
        try {
            val w = capture.width
            val h = capture.height
            val x0 = (w * 0.15f).toInt()
            val x1 = (w * 0.85f).toInt()
            val top = stats.windowTop.coerceIn(0, (h - 1).coerceAtLeast(0))
            val bottom = (top + 20).coerceAtMost(h)
            println(
                "PdfGateEvidence[$tag]: capture=${w}x${h} " +
                    "scoredWindow=x[$x0..$x1] y[$top..$bottom] " +
                    "dark=${stats.dark} bright=${stats.bright} " +
                    "transitions=${stats.transitions} midGrey=${stats.midGrey}"
            )
            if (x1 <= x0 || bottom <= top) {
                println("PdfGateEvidence[$tag]: degenerate window, frame only")
            }
            for (dir in gateEvidenceDirs()) {
                try {
                    val frameFile = File(dir, "pdf-gate-$tag-frame.png")
                    FileOutputStream(frameFile).use { out ->
                        capture.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, out)
                    }
                    println("PdfGateEvidence[$tag]: wrote ${frameFile.absolutePath}")
                    if (x1 > x0 && bottom > top) {
                        val windowBitmap = android.graphics.Bitmap.createBitmap(
                            capture, x0, top, x1 - x0, bottom - top
                        )
                        val windowFile = File(dir, "pdf-gate-$tag-window.png")
                        FileOutputStream(windowFile).use { out ->
                            windowBitmap.compress(
                                android.graphics.Bitmap.CompressFormat.PNG, 100, out
                            )
                        }
                        println("PdfGateEvidence[$tag]: wrote ${windowFile.absolutePath}")
                    }
                } catch (t: Throwable) {
                    println("PdfGateEvidence[$tag]: write to $dir failed: ${t.message}")
                }
            }
        } catch (t: Throwable) {
            println("PdfGateEvidence[$tag]: dump failed: ${t.message}")
        }
    }

    /**
     * The scroll gate's step-3 capture: the first available page
     * node's region (a smaller readback than the full root on the
     * emulator, whose capture cadence decides how many attempts
     * fit the gate's window); falls back to the root capture when
     * no page node can be captured. Returns the bitmap and a label
     * saying which path produced it, for the attempt log.
     */
    private fun capturePageBitmap(): Pair<android.graphics.Bitmap, String> {
        for (label in listOf("Page 2", "Page 3", "Page 1")) {
            try {
                val bitmap = composeRule.onNodeWithContentDescription(label)
                    .captureToImage().asAndroidBitmap()
                if (bitmap.width > 0 && bitmap.height > 0) return bitmap to "node:$label"
            } catch (t: Throwable) {
                // Node absent or not capturable — try the next one.
            }
        }
        return composeRule.onRoot().captureToImage().asAndroidBitmap() to "root"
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
     * the displayed base is an upscale of the 1x render and the
     * stripe probe can tell base from native tiles):
     *  1. open the stripe fixture and double-tap ON page 1's stripe
     *     band to 2.5x (the viewer's double-tap anchors the tapped
     *     content point under the tap, so the band stays in frame);
     *     first assert the band IS in frame — dark and bright
     *     cores present — under its own failure message, then poll
     *     until the band is sharp at 2.5x under the scale-aware
     *     predicate ([stripeSharpAtScale]);
     *  2. drag up in one gesture, bringing page 2's stripe band
     *     into view, and release;
     *  3. capture back-to-back from release (page-node captures,
     *     attempts logged) and require a sharp frame whose
     *     capture COMPLETES strictly before PDF_SETTLE_DELAY_MS
     *     (300 ms) plus a conservative floor for rendering AND
     *     atomically publishing one whole 2.5x tile set
     *     (1 200 ms): the earliest instant a settle-only pipeline
     *     could possibly show a native frame. Polling continues
     *     to 6 s for diagnostics only, so the log always shows
     *     when sharpness actually arrived.
     *
     * What this gate proves: on vc208 the dragged-into-view band
     * is natively sharp earlier than any settle-scheduled
     * whole-set render could make it — its tiles were rendered
     * during the drag or in the immediate stop pass, not after a
     * settle. What it does NOT prove: the exact millisecond tiles
     * land mid-gesture (captures only exist after release), and
     * the discrimination rests on the 1 200 ms floor — if a
     * future pipeline rendered a whole ~5.7 MP set faster than
     * that after the settle delay, the per-attempt arrival times
     * printed by step 3 are the evidence to judge by, not this
     * assertion alone.
     *
     * History (report 97): the first version of this gate failed
     * in CI on a healthy viewer, twice over, before ever reaching
     * step 3 — (i) it required transitions/row > 120 at 2.5x,
     * where the fixture's stripe geometry caps ANY render at
     * 142.8/2.5 ≈ 57 (the threshold was calibrated at 1x);
     * (ii) it double-tapped the screen CENTRE, anchoring
     * page-fraction y ≈ 0.86 and moving page 1's band
     * (y 0.101–0.404) entirely out of frame, so a framing failure
     * masqueraded as a render failure — and its zoom poll printed
     * nothing, so the CI evidence could not even say which
     * criterion had failed. All three defects are fixed here; the
     * corrected scoring and gate logic were validated host-side
     * against synthetic native / upscaled / degraded captures
     * and against settle-only vs live behaviour models (step 1
     * passes on both, step 3 passes only on the live model)
     * before this version ever ran in CI.
     *
     * Run 47521966444 (report 99): the corrected gate reached
     * step 1 WITH stats and failed there again — on the mid-grey
     * bound alone. The settled native render measured
     * midGrey = 0.1290 (40/40 polls bit-identical) against the
     * harness-calibrated bound 0.109: the synthetic coverage-AA
     * model's ~1.3 px edge ramp does not describe the real
     * Pdfium + composition + capture chain (~3.2 px effective
     * ramp). The bound is now calibrated from that real
     * measurement (see [stripeSharpAtScale] for the full
     * derivation and its honestly thin headroom), and both
     * stages save their frame + scored window as PNG evidence
     * on failure ([dumpGateEvidence]) so no future failure of
     * this gate is ever again a numbers-only mystery.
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

        // 1. Zoom to 2.5x by double-tapping ON page 1's stripe
        // band. The tap point comes from the page node's own
        // bounds, so no layout inset can shift it off the band;
        // the band spans y 80..320 pt of the 792 pt page, so its
        // centre sits at fraction 200/792 of the page's height.
        val pageBounds = composeRule.onNodeWithContentDescription("Page 1")
            .fetchSemanticsNode().boundsInRoot
        val bandTap = Offset(
            pageBounds.left + pageBounds.width * 0.5f,
            pageBounds.top + pageBounds.height * (200f / 792f)
        )
        composeRule.onRoot().performTouchInput { doubleClick(bandTap) }
        composeRule.waitForIdle()

        // Poll the zoomed view, printing the stripe stats on
        // EVERY poll. Framing (a band is in frame at all) is
        // tracked separately from sharpness and asserted under
        // its own message below.
        val zoomDeadline = System.currentTimeMillis() + 25_000
        var bandInFrame = false
        var zoomedSharp = false
        var zoomPolls = 0
        var lastZoomCapture: android.graphics.Bitmap? = null
        var lastZoomStats: StripeBandStats? = null
        while (System.currentTimeMillis() < zoomDeadline && !zoomedSharp) {
            Thread.sleep(500)
            composeRule.waitForIdle()
            zoomPolls++
            val capture = composeRule.onRoot().captureToImage().asAndroidBitmap()
            val stats = stripeBandStats(capture)
            lastZoomCapture = capture
            lastZoomStats = stats
            println(
                "PdfSharpness[zoom-poll-$zoomPolls]: dark=${stats.dark} bright=${stats.bright} " +
                    "transitions=${stats.transitions} midGrey=${stats.midGrey} " +
                    "capture=${capture.width}x${capture.height} windowTop=${stats.windowTop}"
            )
            if (stats.dark > 0.25 && stats.bright > 0.25) bandInFrame = true
            zoomedSharp = stripeSharpAtScale(stats, 2.5)
        }
        if (!zoomedSharp) {
            // The poll exhausted: save the final poll's frame and
            // its exact scored window BEFORE asserting, so this
            // failure is diagnosable from pixels, not just stats
            // (report 99).
            val c = lastZoomCapture
            val s = lastZoomStats
            if (c != null && s != null) dumpGateEvidence("zoom-poll-exhausted", c, s)
        }
        assertTrue(
            "stripe band not in frame after zoom — the double-tap anchoring/framing " +
                "is broken (a framing failure, not a render failure)",
            bandInFrame
        )
        assertTrue("page 1 band never became sharp at 2.5x", zoomedSharp)

        // 2. One long drag up: page 2's band enters the viewport.
        // The swipe heights come from the root node's own bounds:
        // this project's TouchInjectionScope exposes `center` but
        // no `size`, so `size.height` inside performTouchInput
        // does not resolve here (CI, after b40f6936).
        val rootHeightPx = composeRule.onRoot().fetchSemanticsNode().boundsInRoot.height
        composeRule.onRoot().performTouchInput {
            swipe(
                Offset(center.x, rootHeightPx * 0.85f),
                Offset(center.x, rootHeightPx * 0.22f),
                900
            )
        }
        val releasedAt = System.currentTimeMillis()

        // 3. Sharp must already be there before a settle pipeline
        // could have produced it: PDF_SETTLE_DELAY_MS (300 ms)
        // plus a 1 200 ms floor for one whole-set render +
        // atomic publish. Strictly before — at exactly that
        // instant a settle pipeline could already have published.
        // Attempts keep logging until 6 s (diagnostics only) so a
        // failure shows when sharpness actually arrived.
        val settlePlusFloorMs = 300L + 1_200L
        var firstSharpAtMs = -1L
        var attempts = 0
        var lastScrollCapture: android.graphics.Bitmap? = null
        var lastScrollStats: StripeBandStats? = null
        val diagnosticDeadline = releasedAt + 6_000
        while (System.currentTimeMillis() < diagnosticDeadline) {
            attempts++
            val captureStart = System.currentTimeMillis()
            val (capture, via) = capturePageBitmap()
            val captureDone = System.currentTimeMillis()
            val stats = stripeBandStats(capture)
            lastScrollCapture = capture
            lastScrollStats = stats
            val sharp = stripeSharpAtScale(stats, 2.5)
            println(
                "PdfScrollPeriod[$attempts]: via=$via captureMs=${captureDone - captureStart} " +
                    "doneAtMs=${captureDone - releasedAt} dark=${stats.dark} bright=${stats.bright} " +
                    "transitions=${stats.transitions} midGrey=${stats.midGrey} sharp=$sharp " +
                    "capture=${capture.width}x${capture.height} windowTop=${stats.windowTop}"
            )
            if (sharp) {
                firstSharpAtMs = captureDone - releasedAt
                break
            }
            Thread.sleep(40)
        }
        if (!(firstSharpAtMs >= 0 && firstSharpAtMs < settlePlusFloorMs)) {
            // Same seeable-evidence rule as the zoom poll: the
            // last diagnostic capture and its scored window are
            // saved before the assertion throws (report 99).
            val c = lastScrollCapture
            val s = lastScrollStats
            if (c != null && s != null) dumpGateEvidence("scroll-period", c, s)
        }
        assertTrue(
            "no sharp frame completed within ${settlePlusFloorMs}ms of scroll end " +
                "($attempts captures, first sharp at ${firstSharpAtMs}ms) — tiles were " +
                "not rendered during the scroll (vc207 settle-only shape)",
            firstSharpAtMs >= 0 && firstSharpAtMs < settlePlusFloorMs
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
