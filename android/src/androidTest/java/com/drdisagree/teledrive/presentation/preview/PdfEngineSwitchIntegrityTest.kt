package com.drdisagree.teledrive.presentation.preview

import android.graphics.Bitmap
import android.graphics.Color
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.drdisagree.teledrive.domain.model.PdfEngine
import com.drdisagree.teledrive.domain.repository.SettingsRepository
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeout
import org.junit.AfterClass
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext

/**
 * vc219 (report 135) — the engine-switch integrity gate, built on
 * Pranto's vc218 field verdict: "none of those engines are working
 * and that select text is also a useless feature."
 *
 * Forensics found the label was honest but the machinery behind it
 * was not, in three code-proven ways (all invisible to the vc213
 * suites, which never asserted post-switch behaviour):
 *
 *  1. The tile orchestrator was keyed by path alone and captured
 *     the FIRST session: after any engine switch (or open Retry)
 *     it rendered through the closed old session forever, so the
 *     zoom never sharpened again under either label.
 *  2. The base-page cache key ignored the engine: after a switch,
 *     already-visited pages served the OLD engine's bitmap and
 *     text segments as the new engine's.
 *  3. Nothing in the viewer logged anything, and every failure
 *     path swallowed silently.
 *
 * This suite pins the fixed behaviour end-to-end on the shipped
 * fixtures (API 31 emulator — the same surface the field defect
 * was reported against, minus the device itself):
 *
 *  a. [eachEngine_rendersNonBlank] — a page renders non-blank
 *     under EACH engine, on the scanned excerpt and the text book.
 *  b. [session_reportsItsOwnEngine] — a session opened for an
 *     engine identifies AS that engine (the observability surface
 *     the fix adds: session.engine, also what the viewer log and
 *     the cache key read).
 *  c. [pdfium_extractsFixtureText_builtinEmptyBelowApi35] — text
 *     extraction under PDFium returns the text fixture's known
 *     text ("SMOKE PAGE 1"); the built-in engine honestly returns
 *     empty below API 35.
 *  d. [switch_activeEngineProvable_andZoomSharpensAfterSwitch] —
 *     the field scenario in one composition: open on Built-in,
 *     zoom, switch to PDFium mid-viewing, and WITHOUT any further
 *     gesture a tile pass must complete through the NEW session
 *     (the vc219 root-cause regression), and selection must then
 *     show the PDFium text layer (the active engine proven by its
 *     extraction, not its label). Then switch BACK to Built-in:
 *     a tile pass must complete again and the selection overlay
 *     must honestly disappear (with the explanatory pill in its
 *     place).
 *
 *     vc220: selection is AUTOMATIC — there is no Select-text
 *     toggle to tap any more. The selection legs below drive a
 *     long-press (and small drag) directly on the page, which is
 *     the only way selection (or the no-text pill) surfaces now.
 *
 *     The tile-pass proof is the viewer's own render-path marker:
 *     the test installs a recording [SafeLog] sink and waits for
 *     PdfViewerLog's "tile pass complete engine=<X>" line — a line
 *     the orchestrator can only emit after publishing a complete
 *     tile pass rendered through the session it is bound to. (An
 *     earlier draft of this test compared capture sharpness
 *     across zooms; run 47838209193 showed whole-capture Laplacian
 *     variance at a fixed 270-px downscale measures the frame's
 *     edge DENSITY, not the render resolution — the zoomed value
 *     sat at exactly 389.137… for 30 s while the 1x value was
 *     2157.6 — so pixel statistics are printed for the record
 *     only and never asserted.)
 */
@RunWith(AndroidJUnit4::class)
class PdfEngineSwitchIntegrityTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    companion object {
        private const val EXCERPT_NAME = "pdfium-book-excerpt.pdf"
        private const val SMOKE_BOOK_NAME = "smoke-book.pdf"

        @JvmStatic
        @AfterClass
        fun resetEnginePref() {
            try {
                val repo = GlobalContext.get().get<SettingsRepository>()
                runBlocking { repo.update { it.copy(pdfEngine = PdfEngine.BUILTIN) } }
                println("PdfSwitchIntegrity: engine pref reset to BUILTIN after class")
            } catch (t: Throwable) {
                println("PdfSwitchIntegrity: after-class pref reset failed: ${t.message}")
            }
        }
    }

    // -----------------------------------------------------------------
    // Helpers (the PdfiumEngineReproTest patterns)
    // -----------------------------------------------------------------

    private fun setEngine(engine: PdfEngine) {
        val repo = GlobalContext.get().get<SettingsRepository>()
        runBlocking {
            repo.update { it.copy(pdfEngine = engine) }
            withTimeout(15_000) {
                repo.preferences.first { it.pdfEngine == engine }
            }
        }
        println("PdfSwitchIntegrity: engine pref set to $engine")
    }

    private fun localFixture(name: String): File {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dst = File(context.cacheDir, name)
        if (dst.isFile && dst.length() > 0) return dst
        try {
            InstrumentationRegistry.getInstrumentation().context.assets
                .open(name).use { input ->
                    FileOutputStream(dst).use { out -> input.copyTo(out) }
                }
        } catch (t: Throwable) {
            fail("fixture $name not readable from test assets: ${t.message}")
        }
        assertTrue(
            "fixture $name must copy to cache non-empty",
            dst.isFile && dst.length() > 0
        )
        return dst
    }

    private fun anyPageNodePresent(): Boolean =
        (1..30).any { page ->
            composeRule
                .onAllNodesWithContentDescription("Page $page")
                .fetchSemanticsNodes()
                .isNotEmpty()
        }

    private fun waitForPage(timeoutMs: Long = 30_000) {
        try {
            composeRule.waitUntil(timeoutMillis = timeoutMs) { anyPageNodePresent() }
        } catch (e: Throwable) {
            fail("no Page node rendered within ${timeoutMs}ms: ${e.message}")
        }
        composeRule.waitForIdle()
    }

    /**
     * Wait for the viewer to actually TEAR DOWN for a reopen (page
     * nodes gone — the session went null and the loading state owns
     * the screen) before [waitForPage] is trusted again: without
     * this, a post-switch waitForPage can return instantly on the
     * OLD session's still-composed pages and the sharpness poll
     * would measure the pre-switch view. Tolerant by design (the
     * extraction assertions are the identity gate); a miss is
     * recorded, not failed.
     */
    private fun waitForReopen(label: String, timeoutMs: Long = 20_000) {
        try {
            composeRule.waitUntil(timeoutMillis = timeoutMs) { !anyPageNodePresent() }
            println("PdfSwitchIntegrity[$label] viewer tore down for reopen")
        } catch (e: Throwable) {
            println(
                "PdfSwitchIntegrity[$label] page nodes never disappeared " +
                    "within ${timeoutMs}ms (recorded): ${e.message}"
            )
        }
        composeRule.waitForIdle()
    }

    /**
     * vc220: a long-press (held past the long-press timeout) with a
     * small drag, centred on the root — the gesture that surfaces
     * selection on a text page and the no-text pill on a page
     * without extractable text, now that there is no mode toggle.
     */
    private fun longPressAndSmallDragOnPage() {
        composeRule.onRoot().performTouchInput {
            down(center)
            advanceEventTime(700)
            moveTo(center + Offset(40f, 0f))
            advanceEventTime(100)
            up()
        }
        composeRule.waitForIdle()
    }

    /** Wait for the no-text pill (its Built-in variant) to appear. */
    private fun waitForBuiltinPill(timeoutMs: Long = 20_000) {
        try {
            composeRule.waitUntil(timeoutMillis = timeoutMs) {
                composeRule.onAllNodesWithText("Built-in engine", substring = true)
                    .fetchSemanticsNodes().isNotEmpty()
            }
        } catch (e: Throwable) {
            fail("the Built-in no-text pill never appeared: ${e.message}")
        }
        composeRule.waitForIdle()
    }

    private fun captureRoot(): Bitmap =
        composeRule.onRoot().captureToImage().asAndroidBitmap()

    /** Laplacian-variance sharpness of a capture (ReproTest's). */
    private fun laplacianVariance(source: Bitmap): Double {
        val targetW = 270
        val targetH = (source.height.toDouble() * targetW / source.width)
            .toInt().coerceAtLeast(2)
        val small = Bitmap.createScaledBitmap(source, targetW, targetH, true)
        val w = small.width
        val h = small.height
        val grey = DoubleArray(w * h)
        val pixels = IntArray(w * h)
        small.getPixels(pixels, 0, w, 0, 0, w, h)
        for (i in pixels.indices) {
            val p = pixels[i]
            grey[i] = 0.299 * Color.red(p) + 0.587 * Color.green(p) + 0.114 * Color.blue(p)
        }
        if (small !== source) small.recycle()
        var sum = 0.0
        var count = 0
        val lap = DoubleArray(w * h)
        for (yy in 1 until h - 1) {
            for (xx in 1 until w - 1) {
                val i = yy * w + xx
                val v = 4 * grey[i] - grey[i - 1] - grey[i + 1] - grey[i - w] - grey[i + w]
                lap[i] = v
                sum += v
                count++
            }
        }
        if (count == 0) return 0.0
        val mean = sum / count
        var varSum = 0.0
        for (yy in 1 until h - 1) {
            for (xx in 1 until w - 1) {
                val d = lap[yy * w + xx] - mean
                varSum += d * d
            }
        }
        return varSum / count
    }

    /**
     * The recorded PdfViewer log lines (the test installs a
     * recording SafeLog sink — see the class doc for why the
     * tile-pass proof rides on the viewer's own render-path
     * marker instead of pixel statistics).
     */
    private val pdfLogLines = java.util.Collections.synchronizedList(
        mutableListOf<String>()
    )

    private fun installPdfLogRecorder() {
        com.drdisagree.teledrive.core.common.SafeLog.sink =
            com.drdisagree.teledrive.core.common.LogSink { _, tag, message, _ ->
                if (tag == PdfViewerLog.TAG) pdfLogLines += message
            }
    }

    /**
     * Wait until a recorded PdfViewer line contains [needle]
     * (e.g. "tile pass complete engine=PDFIUM"). On the
     * vc218-defective code the post-switch wait NEVER succeeds:
     * the orchestrator stays bound to the closed first session,
     * no tile pass ever completes through the new engine, and
     * the line is never written.
     */
    private fun awaitPdfLog(label: String, needle: String, timeoutMs: Long = 60_000) {
        val startedAt = System.currentTimeMillis()
        while (true) {
            val snapshot = synchronized(pdfLogLines) { pdfLogLines.toList() }
            if (snapshot.any { it.contains(needle) }) {
                println("PdfSwitchIntegrity[$label] log line landed: '$needle'")
                return
            }
            val elapsed = System.currentTimeMillis() - startedAt
            if (elapsed >= timeoutMs) {
                fail(
                    "[$label] no PdfViewer log line containing '$needle' within " +
                        "${timeoutMs}ms. Recorded PdfViewer lines: $snapshot"
                )
            }
            Thread.sleep(250)
        }
    }

    private fun renderPage0(engine: PdfEngine, path: String): Bitmap {
        val mutex = Mutex()
        val session = openPdfSession(path, engine, mutex)
        try {
            return runBlocking {
                mutex.withLock {
                    session.withPage(0) { ops ->
                        val targetW = 306
                        val targetH = (targetW.toDouble() * ops.height / ops.width)
                            .toInt().coerceAtLeast(1)
                        val bitmap = Bitmap.createBitmap(
                            targetW, targetH, Bitmap.Config.ARGB_8888
                        )
                        bitmap.eraseColor(Color.WHITE)
                        ops.renderFull(bitmap)
                        bitmap
                    }
                }
            }
        } finally {
            session.closeDrained {}
        }
    }

    private fun nonWhiteFraction(bitmap: Bitmap): Double {
        var sampled = 0
        var nonWhite = 0
        var y = 0
        while (y < bitmap.height) {
            var x = 0
            while (x < bitmap.width) {
                val p = bitmap.getPixel(x, y)
                sampled++
                if (Color.red(p) < 248 || Color.green(p) < 248 || Color.blue(p) < 248) {
                    nonWhite++
                }
                x += 2
            }
            y += 2
        }
        return if (sampled == 0) 0.0 else nonWhite.toDouble() / sampled
    }

    private fun segmentsVia(engine: PdfEngine, path: String): List<PdfTextSegment> {
        val mutex = Mutex()
        val session = openPdfSession(path, engine, mutex)
        try {
            return runBlocking {
                mutex.withLock {
                    session.withPage(0) { ops -> ops.textSegments() }
                }
            }
        } finally {
            session.closeDrained {}
        }
    }

    // -----------------------------------------------------------------
    // a. Non-blank render under EACH engine
    // -----------------------------------------------------------------

    @Test(timeout = 300_000)
    fun eachEngine_rendersNonBlank() {
        for (fixture in listOf(EXCERPT_NAME, SMOKE_BOOK_NAME)) {
            val file = localFixture(fixture)
            for (engine in PdfEngine.entries) {
                val bitmap = renderPage0(engine, file.absolutePath)
                val fraction = nonWhiteFraction(bitmap)
                println(
                    "PdfSwitchIntegrity[a] $fixture engine=$engine nonWhiteFrac=$fraction"
                )
                assertTrue(
                    "[a] $fixture page 0 must render non-blank under $engine " +
                        "(nonWhiteFrac=$fraction)",
                    fraction > 0.01
                )
            }
        }
    }

    // -----------------------------------------------------------------
    // b. A session identifies as the engine it was opened for
    // -----------------------------------------------------------------

    @Test(timeout = 120_000)
    fun session_reportsItsOwnEngine() {
        val file = localFixture(SMOKE_BOOK_NAME)
        for (engine in PdfEngine.entries) {
            val mutex = Mutex()
            val session = openPdfSession(file.absolutePath, engine, mutex)
            try {
                println(
                    "PdfSwitchIntegrity[b] requested=$engine session.engine=${session.engine}"
                )
                assertTrue(
                    "[b] a session opened for $engine must report engine=$engine " +
                        "(got ${session.engine}) — the label must never be the " +
                        "only evidence of the active engine",
                    session.engine == engine
                )
            } finally {
                session.closeDrained {}
            }
        }
    }

    // -----------------------------------------------------------------
    // c. Extraction: PDFium returns the fixture's known text
    // -----------------------------------------------------------------

    @Test(timeout = 300_000)
    fun pdfium_extractsFixtureText_builtinEmptyBelowApi35() {
        val file = localFixture(SMOKE_BOOK_NAME)

        val pdfiumSegments = segmentsVia(PdfEngine.PDFIUM, file.absolutePath)
        println(
            "PdfSwitchIntegrity[c] PDFIUM segments=${pdfiumSegments.size}: " +
                pdfiumSegments.joinToString(" | ") { "'${it.text}'" }
        )
        assertTrue(
            "[c] PDFIUM textSegments() must be non-empty on the text fixture",
            pdfiumSegments.isNotEmpty()
        )
        val joined = pdfPageText(pdfiumSegments).filter { !it.isWhitespace() }
        println("PdfSwitchIntegrity[c] PDFIUM page text (stripped): '$joined'")
        assertTrue(
            "[c] PDFIUM extraction must contain the fixture's known text " +
                "'SMOKEPAGE1' (whitespace-stripped; got '$joined')",
            joined.contains("SMOKEPAGE1")
        )
        val selected = pdfSelectedText(pdfiumSegments, PdfTextRect(0f, 0f, 1f, 1f))
            .filter { !it.isWhitespace() }
        assertTrue(
            "[c] selecting the whole page under PDFIUM must yield the known " +
                "text (got '$selected')",
            selected.contains("SMOKEPAGE1")
        )

        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            val builtinSegments = segmentsVia(PdfEngine.BUILTIN, file.absolutePath)
            println("PdfSwitchIntegrity[c] BUILTIN segments=${builtinSegments.size}")
            assertTrue(
                "[c] BUILTIN textSegments() must be EMPTY below API 35 " +
                    "(the framework exposes no text there — the honest " +
                    "ceiling the selection pill now names)",
                builtinSegments.isEmpty()
            )
        }
    }

    // -----------------------------------------------------------------
    // d. The field scenario: switch mid-viewing, zoom must re-sharpen
    // -----------------------------------------------------------------

    @Test(timeout = 900_000)
    fun switch_activeEngineProvable_andZoomSharpensAfterSwitch() {
        val smokeBook = localFixture(SMOKE_BOOK_NAME)
        installPdfLogRecorder()

        setEngine(PdfEngine.BUILTIN)
        composeRule.setContent {
            MaterialTheme {
                PdfPreview(path = smokeBook.absolutePath)
            }
        }
        waitForPage()
        awaitPdfLog("builtin-open", "session opened engine=BUILTIN")
        Thread.sleep(1_000)
        composeRule.waitForIdle()
        println(
            "PdfSwitchIntegrity[d] BUILTIN 1x sharpness(recorded)=" +
                laplacianVariance(captureRoot())
        )

        // Zoom to 2.5x (the viewer's double-tap cycle) on Built-in:
        // the orchestrator is alive on the first session, and a tile
        // pass completes through it — the baseline the switch legs
        // are compared against.
        pdfLogLines.clear()
        composeRule.onRoot().performTouchInput { doubleClick(center) }
        composeRule.waitForIdle()
        awaitPdfLog("builtin-zoom", "tile pass complete engine=BUILTIN")
        println(
            "PdfSwitchIntegrity[d] BUILTIN zoomed sharpness(recorded)=" +
                laplacianVariance(captureRoot())
        )

        // Selection under Built-in at API 31: NO overlay (the honest
        // ceiling) and a long-press summons the explanatory pill —
        // never the vc218 silent nothing. vc220: no toggle tap; the
        // long-press alone must do it.
        longPressAndSmallDragOnPage()
        composeRule.onAllNodesWithText("SMOKE", substring = true)
            .assertCountEquals(0)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            waitForBuiltinPill()
        }

        // THE SWITCH — mid-viewing, still zoomed, no further gesture.
        // On the defective code the tile orchestrator keeps the
        // closed Built-in session: no tile pass ever completes
        // through PDFium and the zoom stays an upscale forever.
        pdfLogLines.clear()
        setEngine(PdfEngine.PDFIUM)
        waitForReopen("to-pdfium")
        waitForPage()
        awaitPdfLog("pdfium-open", "session opened engine=PDFIUM")
        awaitPdfLog("pdfium-after-switch", "tile pass complete engine=PDFIUM")
        println(
            "PdfSwitchIntegrity[d] PDFIUM-after-switch zoomed sharpness(recorded)=" +
                laplacianVariance(captureRoot())
        )

        // The active engine proven by its EXTRACTION, not its label:
        // a long-press on the page now surfaces the PDFium text
        // layer on screen (vc220: no toggle — the overlay is live
        // whenever the page carries text, and the long-press is
        // what the reader actually does to select it).
        longPressAndSmallDragOnPage()
        try {
            composeRule.waitUntil(timeoutMillis = 20_000) {
                composeRule.onAllNodesWithText("SMOKE", substring = true)
                    .fetchSemanticsNodes().isNotEmpty()
            }
        } catch (e: Throwable) {
            fail(
                "[d] after switching to PDFIUM, a long-press must surface " +
                    "the PDFium text layer ('SMOKE…' overlay) on the text " +
                    "fixture: ${e.message}"
            )
        }
        println("PdfSwitchIntegrity[d] PDFIUM selection overlay present after switch")

        // Switch BACK: a tile pass must complete again under
        // Built-in, and the selection overlay must honestly
        // disappear (pill returns).
        pdfLogLines.clear()
        setEngine(PdfEngine.BUILTIN)
        waitForReopen("back-to-builtin")
        waitForPage()
        awaitPdfLog("builtin-reopen", "session opened engine=BUILTIN")
        awaitPdfLog("builtin-after-switch-back", "tile pass complete engine=BUILTIN")
        println(
            "PdfSwitchIntegrity[d] BUILTIN-after-switch-back sharpness(recorded)=" +
                laplacianVariance(captureRoot())
        )
        longPressAndSmallDragOnPage()
        composeRule.onAllNodesWithText("SMOKE", substring = true)
            .assertCountEquals(0)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            waitForBuiltinPill()
        }
        println("PdfSwitchIntegrity[d] both directions verified")
    }
}
