package com.drdisagree.teledrive.presentation.preview

import android.os.Build
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.drdisagree.teledrive.domain.model.PdfEngine
import com.drdisagree.teledrive.domain.repository.SettingsRepository
import java.io.File
import java.io.FileOutputStream
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext

/**
 * vc220 — AUTOMATIC text selection: there is no Select-text mode
 * and no button any more. These tests drive the only gesture a
 * reader makes — a long-press (with a small drag, as when starting
 * a selection) directly on the page — and pin the three surfaces:
 *
 *  a. [textFixture_pdfium_longPress_surfacesSelectionLayer] — the
 *     text fixture under PDFium: after the long-press, the PDFium
 *     text layer ('SMOKE…' overlay nodes, the seam
 *     PdfEngineSwitchIntegrityTest already uses) is on screen. No
 *     mode tap precedes it; there is nothing to tap.
 *  b. [scanFixture_longPress_showsNoTextPill_noSelection] — the
 *     scanned excerpt (no text layer) under PDFium: the long-press
 *     produces NO selection and no crash, and the no-text pill
 *     ("No selectable text on this page") IS composed — it is
 *     long-press-triggered now, not mode-triggered, so its mere
 *     presence after the gesture is the assertion.
 *  c. [textFixture_builtinBelowApi35_longPress_showsSettingsPill] —
 *     the text fixture under Built-in on the CI emulator (API 31,
 *     below 35, where the framework exposes no text): the
 *     long-press shows the pill's BUILT-IN variant, whose text
 *     names Settings ("…switch to PDFium in Settings…"). Asserted
 *     by the variant's distinctive substring ("Built-in engine")
 *     plus the Settings direction, the string-resource seam used
 *     by the integrity suite.
 */
@RunWith(AndroidJUnit4::class)
class PdfAutoSelectionTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    companion object {
        private const val TEXT_BOOK_NAME = "smoke-book.pdf"
        private const val SCAN_BOOK_NAME = "pdfium-book-excerpt.pdf"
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
        assertTrue("fixture $name must copy non-empty", dst.isFile && dst.length() > 0)
        return dst
    }

    private fun setEngine(engine: PdfEngine) {
        val repo = GlobalContext.get().get<SettingsRepository>()
        runBlocking {
            repo.update { it.copy(pdfEngine = engine) }
            withTimeout(15_000) { repo.preferences.first { it.pdfEngine == engine } }
        }
        println("PdfAutoSelection: engine pref set to $engine")
    }

    private fun anyPageNodePresent(): Boolean =
        (1..30).any { page ->
            composeRule
                .onAllNodesWithContentDescription("Page $page")
                .fetchSemanticsNodes()
                .isNotEmpty()
        }

    private fun waitForPage(timeoutMs: Long = 60_000) {
        try {
            composeRule.waitUntil(timeoutMillis = timeoutMs) { anyPageNodePresent() }
        } catch (e: Throwable) {
            fail("no Page node rendered within ${timeoutMs}ms: ${e.message}")
        }
        composeRule.waitForIdle()
    }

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

    private fun waitForText(needle: String, timeoutMs: Long = 20_000): Boolean {
        return try {
            composeRule.waitUntil(timeoutMillis = timeoutMs) {
                composeRule.onAllNodesWithText(needle, substring = true)
                    .fetchSemanticsNodes().isNotEmpty()
            }
            composeRule.waitForIdle()
            true
        } catch (e: Throwable) {
            false
        }
    }

    // -----------------------------------------------------------------
    // a. Text fixture + PDFium: long-press selects with no mode tap
    // -----------------------------------------------------------------

    @Test(timeout = 300_000)
    fun textFixture_pdfium_longPress_surfacesSelectionLayer() {
        val fixture = localFixture(TEXT_BOOK_NAME)
        setEngine(PdfEngine.PDFIUM)
        composeRule.setContent {
            MaterialTheme {
                PdfPreview(path = fixture.absolutePath)
            }
        }
        waitForPage()
        longPressAndSmallDragOnPage()
        assertTrue(
            "[a] after a long-press under PDFIUM the text layer ('SMOKE…') " +
                "must be on screen with no mode tap",
            waitForText("SMOKE")
        )
        println("PdfAutoSelection[a] PDFIUM long-press surfaced the text layer")
    }

    // -----------------------------------------------------------------
    // b. Scan fixture: long-press -> pill, no selection, no crash
    // -----------------------------------------------------------------

    @Test(timeout = 300_000)
    fun scanFixture_longPress_showsNoTextPill_noSelection() {
        val fixture = localFixture(SCAN_BOOK_NAME)
        setEngine(PdfEngine.PDFIUM)
        composeRule.setContent {
            MaterialTheme {
                PdfPreview(path = fixture.absolutePath)
            }
        }
        waitForPage()
        // Before the gesture the pill must NOT be there: it is
        // long-press-triggered, not page-triggered.
        composeRule.onAllNodesWithText("No selectable text", substring = true)
            .assertCountEquals(0)
        longPressAndSmallDragOnPage()
        assertTrue(
            "[b] a long-press on a no-text page must compose the no-text pill",
            waitForText("No selectable text")
        )
        println("PdfAutoSelection[b] scan long-press composed the no-text pill")
    }

    // -----------------------------------------------------------------
    // c. Built-in below API 35: long-press -> Settings pill variant
    // -----------------------------------------------------------------

    @Test(timeout = 300_000)
    fun textFixture_builtinBelowApi35_longPress_showsSettingsPill() {
        assumeTrue(
            "the Built-in no-text variant only exists below API 35",
            Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM
        )
        val fixture = localFixture(TEXT_BOOK_NAME)
        setEngine(PdfEngine.BUILTIN)
        composeRule.setContent {
            MaterialTheme {
                PdfPreview(path = fixture.absolutePath)
            }
        }
        waitForPage()
        longPressAndSmallDragOnPage()
        assertTrue(
            "[c] a long-press under Built-in below API 35 must show the pill",
            waitForText("Built-in engine")
        )
        assertTrue(
            "[c] the Built-in pill variant must name Settings as the way out",
            composeRule.onAllNodesWithText("in Settings", substring = true)
                .fetchSemanticsNodes().isNotEmpty()
        )
        // And honestly no selection layer under Built-in here.
        composeRule.onAllNodesWithText("SMOKE", substring = true)
            .assertCountEquals(0)
        println("PdfAutoSelection[c] Built-in long-press showed the Settings pill")
    }
}
