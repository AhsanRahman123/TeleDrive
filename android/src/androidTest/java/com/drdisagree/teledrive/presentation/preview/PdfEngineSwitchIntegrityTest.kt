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
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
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
 *     zoom (tiles land, sharpness measured), switch to PDFium
 *     mid-viewing, and WITHOUT any further gesture the zoom must
 *     sharpen again through the NEW session (the vc219 root-cause
 *     regression), and Select text must then show the PDFium text
 *     layer (the active engine proven by its extraction, not its
 *     label). Then switch BACK to Built-in: tiles must land again
 *     and the selection overlay must honestly disappear (with the
 *     explanatory pill in its place).
 */
@RunWith(AndroidJUnit4::class)
class PdfEngineSwitchIntegrityTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    companion object {
        private const val EXCERPT_NAME = "pdfium-book-excerpt.pdf"
        private const val SMOKE_BOOK_NAME = "smoke-book.pdf"
        private const val SELECT_LABEL = "Select text"
        private const val DONE_LABEL = "Done"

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
     * Poll the on-screen sharpness until it reaches [minValue] or
     * [timeoutMs] elapses; returns the last measured value. On the
     * vc218-defective code the post-switch poll NEVER reaches the
     * threshold: the orchestrator is dead, the zoom stays an
     * upscale of the 1080-px base render, and its variance sits far
     * below the native-resolution value.
     */
    private fun pollSharpness(label: String, minValue: Double, timeoutMs: Long): Double {
        val startedAt = System.currentTimeMillis()
        var last = 0.0
        while (true) {
            composeRule.waitForIdle()
            last = laplacianVariance(captureRoot())
            val elapsed = System.currentTimeMillis() - startedAt
            println("PdfSwitchIntegrity[$label] t=${elapsed}ms sharpness=$last (need >= $minValue)")
            if (last >= minValue) return last
            if (elapsed >= timeoutMs) return last
            Thread.sleep(500)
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

        setEngine(PdfEngine.BUILTIN)
        composeRule.setContent {
            MaterialTheme {
                PdfPreview(path = smokeBook.absolutePath)
            }
        }
        waitForPage()
        Thread.sleep(1_000)
        composeRule.waitForIdle()
        val sharp1x = laplacianVariance(captureRoot())
        println("PdfSwitchIntegrity[d] BUILTIN 1x sharpness=$sharp1x")
        assertTrue("[d] 1x page must have measurable content", sharp1x > 0.0)

        // Zoom to 2.5x (the viewer's double-tap cycle) on Built-in:
        // the orchestrator is alive on the first session, tiles land.
        composeRule.onRoot().performTouchInput { doubleClick(center) }
        composeRule.waitForIdle()
        val builtinZoomSharp = pollSharpness(
            "builtin-zoom", minValue = 0.4 * sharp1x, timeoutMs = 30_000
        )
        println("PdfSwitchIntegrity[d] BUILTIN zoomed sharpness=$builtinZoomSharp")
        assertTrue(
            "[d] Built-in zoom must sharpen via tiles before the switch " +
                "(baseline for the post-switch comparison): " +
                "sharp=$builtinZoomSharp 1x=$sharp1x",
            builtinZoomSharp >= 0.4 * sharp1x
        )

        // Selection under Built-in at API 31: NO overlay (the honest
        // ceiling) and the explanatory pill IS shown — never the
        // vc218 silent nothing.
        composeRule.onNodeWithText(SELECT_LABEL).performClick()
        composeRule.waitForIdle()
        Thread.sleep(1_000)
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText("SMOKE", substring = true)
            .assertCountEquals(0)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            composeRule.onNodeWithText("Built-in engine", substring = true)
                .assertExists()
        }
        composeRule.onNodeWithText(DONE_LABEL).performClick()
        composeRule.waitForIdle()

        // THE SWITCH — mid-viewing, still zoomed, no further gesture.
        // On the defective code the tile orchestrator keeps the
        // closed Built-in session and the zoom NEVER sharpens again.
        setEngine(PdfEngine.PDFIUM)
        waitForReopen("to-pdfium")
        waitForPage()
        val pdfiumZoomSharp = pollSharpness(
            "pdfium-after-switch", minValue = 0.6 * builtinZoomSharp, timeoutMs = 45_000
        )
        println(
            "PdfSwitchIntegrity[d] PDFIUM-after-switch zoomed sharpness=$pdfiumZoomSharp " +
                "(builtin zoomed was $builtinZoomSharp)"
        )
        assertTrue(
            "[d] after switching to PDFIUM the still-zoomed page must sharpen " +
                "again through the NEW session with no further gesture " +
                "(sharp=$pdfiumZoomSharp, need >= ${0.6 * builtinZoomSharp}) — " +
                "on the vc218 code the orchestrator stayed bound to the closed " +
                "Built-in session and this never recovered",
            pdfiumZoomSharp >= 0.6 * builtinZoomSharp
        )

        // The active engine proven by its EXTRACTION, not its label:
        // Select text now surfaces the PDFium text layer on screen.
        composeRule.onNodeWithText(SELECT_LABEL).performClick()
        composeRule.waitForIdle()
        try {
            composeRule.waitUntil(timeoutMillis = 20_000) {
                composeRule.onAllNodesWithText("SMOKE", substring = true)
                    .fetchSemanticsNodes().isNotEmpty()
            }
        } catch (e: Throwable) {
            fail(
                "[d] after switching to PDFIUM, Select text must show the " +
                    "PDFium text layer ('SMOKE…' overlay) on the text fixture: " +
                    "${e.message}"
            )
        }
        println("PdfSwitchIntegrity[d] PDFIUM selection overlay present after switch")
        composeRule.onNodeWithText(DONE_LABEL).performClick()
        composeRule.waitForIdle()

        // Switch BACK: tiles must land again under Built-in, and the
        // selection overlay must honestly disappear (pill returns).
        setEngine(PdfEngine.BUILTIN)
        waitForReopen("back-to-builtin")
        waitForPage()
        val builtinAgainSharp = pollSharpness(
            "builtin-after-switch-back",
            minValue = 0.6 * builtinZoomSharp,
            timeoutMs = 45_000
        )
        println("PdfSwitchIntegrity[d] BUILTIN-after-switch-back sharpness=$builtinAgainSharp")
        assertTrue(
            "[d] after switching BACK to Built-in the zoom must sharpen " +
                "again (sharp=$builtinAgainSharp, need >= ${0.6 * builtinZoomSharp})",
            builtinAgainSharp >= 0.6 * builtinZoomSharp
        )
        composeRule.onNodeWithText(SELECT_LABEL).performClick()
        composeRule.waitForIdle()
        Thread.sleep(1_000)
        composeRule.waitForIdle()
        composeRule.onAllNodesWithText("SMOKE", substring = true)
            .assertCountEquals(0)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            composeRule.onNodeWithText("Built-in engine", substring = true)
                .assertExists()
        }
        composeRule.onNodeWithText(DONE_LABEL).performClick()
        composeRule.waitForIdle()
        println("PdfSwitchIntegrity[d] both directions verified")
    }
}
