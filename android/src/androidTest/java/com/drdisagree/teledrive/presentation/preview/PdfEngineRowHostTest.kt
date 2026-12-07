package com.drdisagree.teledrive.presentation.preview

import android.graphics.Bitmap
import android.graphics.Color
import androidx.activity.ComponentActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.drdisagree.teledrive.domain.model.PdfEngine
import com.drdisagree.teledrive.domain.repository.SettingsRepository
import com.drdisagree.teledrive.presentation.theme.space
import java.io.File
import java.io.FileOutputStream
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
 * vc218 ITEM B — the invisible PDF Engine row, reproduced and gated
 * through the REAL hosts.
 *
 * Field defect (vc217, phone-verified on BOTH hosts): PdfPreview's
 * "Engine: Built-in/PDFium" + "Select text" TopEnd row is nowhere
 * visible in PreviewScreen's folder pager or in LocalPreviewScreen,
 * although the bare-composable tests (PdfiumEngineReproTest) pass —
 * those compose PdfPreview alone in a ComponentActivity with NO host
 * chrome over it.
 *
 * This class composes the row through the hosts as shipped:
 *  a. [pagerHost_engineRowVisibleBelowTopBar] — PreviewScreen's own
 *     chrome geometry: Scaffold(contentWindowInsets = 0), a
 *     full-bleed HorizontalPager page (here: the PdfPreview itself,
 *     which is what the pager page renders for a PDF), and the
 *     vc214 OPAQUE TopAppBar as an AnimatedVisibility overlay aligned
 *     TopCenter, composed AFTER the pager (higher z-order).
 *  b. [localHost_engineRowVisibleBelowTopBar] — the REAL
 *     LocalPreviewScreen composable, unmodified, fed the fixture.
 *  c. [archiveHost_engineRowVisibleBelowHeader] — the in-archive
 *     overlay's chrome geometry (ArchiveEntryPreviewOverlay): a
 *     full-bleed pager page plus the vc214 OPAQUE Surface header
 *     (systemBars-top inset + 56dp row) aligned TopCenter after it.
 *
 * Visibility is asserted three ways, because semantics alone cannot
 * see occlusion (a covered node still "exists" and even reports
 * bounds):
 *  1. GEOMETRY: the Engine node's boundsInRoot must start at or
 *     below the host bar's bottom edge and lie inside the root.
 *  2. PIXELS: a root screenshot is captured and saved; the fraction
 *     of pixels inside the Engine text rect that differ from the
 *     bar's own surface colour must be > 0.5% — a row rendered UNDER
 *     an opaque bar leaves that rect a uniform bar colour (0%),
 *     visible text ink scores several percent.
 *  3. MENU: tapping Engine must open the engine menu (the
 *     "PDFium (new)" item appears) — the A/B must be usable, not
 *     just painted.
 * Every measurement is println'd with the PdfEngineRow prefix; the
 * CI androidTest reports are how the numbers are read.
 */
@OptIn(ExperimentalMaterial3Api::class)
@RunWith(AndroidJUnit4::class)
class PdfEngineRowHostTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    companion object {
        private const val SMOKE_BOOK_NAME = "smoke-book.pdf"
        private const val ENGINE_LABEL = "Engine: Built-in"
        private const val SELECT_LABEL = "Select text"
        private const val PDFIUM_ITEM = "PDFium (new)"
    }

    // -----------------------------------------------------------------
    // Helpers (fixture + engine pref, the PdfiumEngineReproTest posture)
    // -----------------------------------------------------------------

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

    private fun ensureBuiltinEngine() {
        val repo = GlobalContext.get().get<SettingsRepository>()
        runBlocking {
            repo.update { it.copy(pdfEngine = PdfEngine.BUILTIN) }
            withTimeout(15_000) { repo.preferences.first { it.pdfEngine == PdfEngine.BUILTIN } }
        }
    }

    private fun boundsOfText(text: String): Rect? = try {
        composeRule.onNodeWithText(text).fetchSemanticsNode().boundsInRoot
    } catch (t: Throwable) {
        null
    }

    private fun waitForEngineRow(timeoutMs: Long = 60_000) {
        try {
            composeRule.waitUntil(timeoutMillis = timeoutMs) { boundsOfText(ENGINE_LABEL) != null }
        } catch (e: Throwable) {
            fail("Engine row never composed within ${timeoutMs}ms: ${e.message}")
        }
        composeRule.waitForIdle()
    }

    /**
     * Save a root screenshot and measure how much of [rect]'s pixels
     * differ from the reference (host bar) colour sampled at
     * ([refX], [refY]) in the same capture. Returns the differing
     * fraction; also prints the rect and the reference colour.
     */
    private fun screenshotAndInkFraction(label: String, rect: Rect, refX: Int, refY: Int): Double {
        val bitmap = composeRule.onRoot().captureToImage().asAndroidBitmap()
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = File(context.getExternalFilesDir(null), "pdf-engine-row").apply { mkdirs() }
        val out = File(dir, "$label.png")
        FileOutputStream(out).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val ref = bitmap.getPixel(
            refX.coerceIn(0, bitmap.width - 1),
            refY.coerceIn(0, bitmap.height - 1)
        )
        val x0 = rect.left.toInt().coerceIn(0, bitmap.width - 1)
        val x1 = rect.right.toInt().coerceIn(x0 + 1, bitmap.width)
        val y0 = rect.top.toInt().coerceIn(0, bitmap.height - 1)
        val y1 = rect.bottom.toInt().coerceIn(y0 + 1, bitmap.height)
        var sampled = 0
        var ink = 0
        var y = y0
        while (y < y1) {
            var x = x0
            while (x < x1) {
                val p = bitmap.getPixel(x, y)
                sampled++
                if (Math.abs(Color.red(p) - Color.red(ref)) > 24 ||
                    Math.abs(Color.green(p) - Color.green(ref)) > 24 ||
                    Math.abs(Color.blue(p) - Color.blue(ref)) > 24
                ) {
                    ink++
                }
                x += 2
            }
            y += 2
        }
        val fraction = if (sampled == 0) 0.0 else ink.toDouble() / sampled
        println(
            "PdfEngineRow[$label] screenshot=${out.absolutePath} " +
                "size=${bitmap.width}x${bitmap.height} engineRect=$rect " +
                "refColor=${Integer.toHexString(ref)} inkFraction=$fraction " +
                "sampled=$sampled ink=$ink"
        )
        return fraction
    }

    /** The three visibility assertions shared by every host. */
    private fun assertRowVisible(
        label: String,
        barBottomPx: Float,
        refX: Int,
        refY: Int
    ) {
        waitForEngineRow()
        val root = composeRule.onRoot().fetchSemanticsNode().boundsInRoot
        val engine = boundsOfText(ENGINE_LABEL)
            ?: throw AssertionError("Engine node vanished after wait")
        val select = boundsOfText(SELECT_LABEL)
        println(
            "PdfEngineRow[$label] root=$root engine=$engine select=$select " +
                "barBottomPx=$barBottomPx"
        )
        assertTrue(
            "[$label] Engine row must start at/below the host bar bottom " +
                "(engine.top=${engine.top} barBottom=$barBottomPx) — a row above " +
                "that line sits UNDER the opaque host bar",
            engine.top >= barBottomPx - 1f
        )
        assertTrue(
            "[$label] Engine row must lie inside the viewport (root=$root engine=$engine)",
            engine.left >= root.left - 1f && engine.right <= root.right + 1f &&
                engine.top >= root.top - 1f && engine.bottom <= root.bottom + 1f &&
                engine.width > 0f && engine.height > 0f
        )
        assertTrue("[$label] Select text must be composed beside Engine", select != null)
        val ink = screenshotAndInkFraction(label, engine, refX, refY)
        assertTrue(
            "[$label] Engine text must be VISIBLE in the screenshot: inkFraction=$ink " +
                "in its own rect (a row under the opaque bar scores 0.0)",
            ink > 0.005
        )
        // The A/B must be usable: tapping Engine opens the menu.
        composeRule.onNodeWithText(ENGINE_LABEL).performClick()
        try {
            composeRule.waitUntil(timeoutMillis = 15_000) { boundsOfText(PDFIUM_ITEM) != null }
        } catch (e: Throwable) {
            fail("[$label] tapping Engine did not open the engine menu: ${e.message}")
        }
        println("PdfEngineRow[$label] engine menu opened, '${PDFIUM_ITEM}' item present")
    }

    // -----------------------------------------------------------------
    // a. Folder pager host (PreviewScreen chrome geometry)
    // -----------------------------------------------------------------

    @Test(timeout = 300_000)
    fun pagerHost_engineRowVisibleBelowTopBar() {
        val fixture = localFixture(SMOKE_BOOK_NAME)
        ensureBuiltinEngine()
        composeRule.setContent {
            MaterialTheme {
                // PreviewScreen's chrome, as shipped (vc214): the
                // Scaffold takes no window insets, the pager page is
                // full-bleed, and the opaque TopAppBar overlays it.
                Scaffold(contentWindowInsets = WindowInsets(0)) { _ ->
                    Box(modifier = Modifier.fillMaxSize()) {
                        PdfPreview(path = fixture.absolutePath)
                        AnimatedVisibility(
                            visible = true,
                            modifier = Modifier.align(Alignment.TopCenter)
                        ) {
                            TopAppBar(
                                title = { Text(SMOKE_BOOK_NAME) },
                                navigationIcon = {
                                    IconButton(onClick = {}) {
                                        Icon(Icons.AutoMirrored.Filled.ArrowBack, null)
                                    }
                                },
                                colors = TopAppBarDefaults.topAppBarColors(
                                    containerColor = MaterialTheme.colorScheme.surface
                                ),
                                modifier = Modifier.testTag("hostBar")
                            )
                        }
                    }
                }
            }
        }
        val bar = composeRule.onNodeWithTag("hostBar").fetchSemanticsNode().boundsInRoot
        println("PdfEngineRow[pager] hostBar=$bar")
        // Reference colour: inside the bar, right of centre — the
        // bar's own surface, where the row used to hide.
        assertRowVisible(
            label = "pager",
            barBottomPx = bar.bottom,
            refX = (bar.left + bar.width * 0.55f).toInt(),
            refY = (bar.top + bar.height * 0.5f).toInt()
        )
    }

    // -----------------------------------------------------------------
    // b. Local preview host (the REAL LocalPreviewScreen)
    // -----------------------------------------------------------------

    @Test(timeout = 300_000)
    fun localHost_engineRowVisibleBelowTopBar() {
        val fixture = localFixture(SMOKE_BOOK_NAME)
        ensureBuiltinEngine()
        composeRule.setContent {
            MaterialTheme {
                LocalPreviewScreen(
                    localPath = fixture.absolutePath,
                    displayName = SMOKE_BOOK_NAME,
                    onBack = {}
                )
            }
        }
        // The real screen carries no test tag; its bar's bottom is
        // bounded below by its title text node (the title sits
        // inside the bar, so engine.top >= title.bottom is the
        // conservative form of "below the bar").
        waitForEngineRow()
        val title = boundsOfText(SMOKE_BOOK_NAME)
            ?: throw AssertionError("LocalPreviewScreen title never composed")
        println("PdfEngineRow[local] titleNode=$title")
        val root = composeRule.onRoot().fetchSemanticsNode().boundsInRoot
        assertRowVisible(
            label = "local",
            barBottomPx = title.bottom,
            refX = (root.width * 0.5f).toInt(),
            refY = (title.top + title.height * 0.5f).toInt()
        )
    }

    // -----------------------------------------------------------------
    // c. In-archive host (ArchiveEntryPreviewOverlay chrome geometry)
    // -----------------------------------------------------------------

    @Composable
    private fun ArchiveHeaderReplica(name: String) {
        // The overlay's header as shipped (vc214): an opaque Surface
        // band, systemBars-top inset only, xs padding, back arrow +
        // name column. Height below the status bar: 48 + 2*4 = 56dp.
        Surface(
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxWidth().testTag("hostBar")
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .windowInsetsPadding(WindowInsets.systemBars.only(WindowInsetsSides.Top))
                    .padding(horizontal = space.xs, vertical = space.xs)
            ) {
                IconButton(onClick = {}) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, null)
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(text = name, style = MaterialTheme.typography.titleMedium, maxLines = 1)
                }
            }
        }
    }

    @Test(timeout = 300_000)
    fun archiveHost_engineRowVisibleBelowHeader() {
        val fixture = localFixture(SMOKE_BOOK_NAME)
        ensureBuiltinEngine()
        composeRule.setContent {
            MaterialTheme {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.surface)
                ) {
                    PdfPreview(path = fixture.absolutePath)
                    Box(modifier = Modifier.align(Alignment.TopCenter)) {
                        ArchiveHeaderReplica(SMOKE_BOOK_NAME)
                    }
                }
            }
        }
        val bar = composeRule.onNodeWithTag("hostBar").fetchSemanticsNode().boundsInRoot
        println("PdfEngineRow[archive] hostBar=$bar")
        assertRowVisible(
            label = "archive",
            barBottomPx = bar.bottom,
            refX = (bar.left + bar.width * 0.55f).toInt(),
            refY = (bar.top + bar.height * 0.5f).toInt()
        )
    }
}
