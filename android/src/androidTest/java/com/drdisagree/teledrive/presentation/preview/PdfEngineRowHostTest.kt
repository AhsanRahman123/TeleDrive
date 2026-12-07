package com.drdisagree.teledrive.presentation.preview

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
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext

/**
 * vc220 — the PDF engine choice MOVED to Settings, and this class's
 * contract inverted.
 *
 * vc218/vc219 history: this suite proved the "Engine: Built-in/
 * PDFium" + "Select text" TopEnd row was VISIBLE and tappable in
 * the three real hosts (folder pager PreviewScreen geometry, the
 * real LocalPreviewScreen, the in-archive overlay geometry) — the
 * row had composed under the hosts' opaque top bars and was
 * unreachable on the phone.
 *
 * vc220 removes the row from the viewer entirely (the choice now
 * lives in Settings → Playback → "PDF engine"; text selection is
 * automatic). The new contract, asserted through the SAME three
 * hosts so no host can quietly regrow viewer chrome:
 *
 *  1. NO engine UI in the viewer: with a PDF open, no "Engine:"
 *     text and no "Select text" text exists anywhere in any host.
 *  2. The viewer honours the persisted preference: with
 *     pdfEngine=PDFIUM persisted before composing, the opened
 *     session IS PDFium — proven by the viewer's own PdfViewerLog
 *     "session opened engine=PDFIUM" line (the seam
 *     PdfEngineSwitchIntegrityTest uses), not by any label.
 *  3. The Settings choice persists: writing pdfEngine=PDFIUM
 *     through SettingsRepository.update (exactly what the new
 *     Settings row's onSelect does) is readable back from the
 *     preferences flow. NOTE: no settings compose harness exists
 *     in androidTest (nothing composes SettingsSectionScreen), so
 *     the row itself is covered at repository level here; the
 *     row's UI is a verbatim copy of the preview-background
 *     ChoiceDialog pattern beside it.
 */
@OptIn(ExperimentalMaterial3Api::class)
@RunWith(AndroidJUnit4::class)
class PdfEngineRowHostTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    companion object {
        private const val SMOKE_BOOK_NAME = "smoke-book.pdf"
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

    private fun setEngine(engine: PdfEngine) {
        val repo = GlobalContext.get().get<SettingsRepository>()
        runBlocking {
            repo.update { it.copy(pdfEngine = engine) }
            withTimeout(15_000) { repo.preferences.first { it.pdfEngine == engine } }
        }
        println("PdfEngineRow[vc220] engine pref set to $engine")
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

    /** Contract 1: neither the engine control nor the toggle exists. */
    private fun assertNoViewerEngineUi(label: String) {
        waitForPage()
        composeRule.onAllNodesWithText("Engine:", substring = true)
            .assertCountEquals(0)
        composeRule.onAllNodesWithText("Select text", substring = true)
            .assertCountEquals(0)
        println("PdfEngineRow[vc220/$label] no Engine:/Select text UI in viewer")
    }

    // -----------------------------------------------------------------
    // 1a. Folder pager host (PreviewScreen chrome geometry)
    // -----------------------------------------------------------------

    @Test(timeout = 300_000)
    fun pagerHost_noEngineUiInViewer() {
        val fixture = localFixture(SMOKE_BOOK_NAME)
        setEngine(PdfEngine.BUILTIN)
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
                                )
                            )
                        }
                    }
                }
            }
        }
        assertNoViewerEngineUi("pager")
    }

    // -----------------------------------------------------------------
    // 1b. Local preview host (the REAL LocalPreviewScreen)
    // -----------------------------------------------------------------

    @Test(timeout = 300_000)
    fun localHost_noEngineUiInViewer() {
        val fixture = localFixture(SMOKE_BOOK_NAME)
        setEngine(PdfEngine.BUILTIN)
        composeRule.setContent {
            MaterialTheme {
                LocalPreviewScreen(
                    localPath = fixture.absolutePath,
                    displayName = SMOKE_BOOK_NAME,
                    onBack = {}
                )
            }
        }
        assertNoViewerEngineUi("local")
    }

    // -----------------------------------------------------------------
    // 1c. In-archive host (ArchiveEntryPreviewOverlay chrome geometry)
    // -----------------------------------------------------------------

    @Composable
    private fun ArchiveHeaderReplica(name: String) {
        // The overlay's header as shipped (vc214): an opaque Surface
        // band, systemBars-top inset only, xs padding, back arrow +
        // name column. Height below the status bar: 48 + 2*4 = 56dp.
        Surface(
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxWidth()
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
    fun archiveHost_noEngineUiInViewer() {
        val fixture = localFixture(SMOKE_BOOK_NAME)
        setEngine(PdfEngine.BUILTIN)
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
        assertNoViewerEngineUi("archive")
    }

    // -----------------------------------------------------------------
    // 2. The viewer honours the persisted preference
    // -----------------------------------------------------------------

    private val pdfLogLines = java.util.Collections.synchronizedList(
        mutableListOf<String>()
    )

    @Test(timeout = 300_000)
    fun viewer_opensPdfium_whenPreferencePersisted() {
        val fixture = localFixture(SMOKE_BOOK_NAME)
        com.drdisagree.teledrive.core.common.SafeLog.sink =
            com.drdisagree.teledrive.core.common.LogSink { _, tag, message, _ ->
                if (tag == PdfViewerLog.TAG) pdfLogLines += message
            }
        setEngine(PdfEngine.PDFIUM)
        composeRule.setContent {
            MaterialTheme {
                PdfPreview(path = fixture.absolutePath)
            }
        }
        waitForPage()
        val startedAt = System.currentTimeMillis()
        while (true) {
            val snapshot = synchronized(pdfLogLines) { pdfLogLines.toList() }
            if (snapshot.any { it.contains("session opened engine=PDFIUM") }) {
                println("PdfEngineRow[vc220] session opened as PDFIUM from persisted pref")
                return
            }
            if (System.currentTimeMillis() - startedAt >= 60_000) {
                fail(
                    "no 'session opened engine=PDFIUM' log line within 60s — " +
                        "the viewer did not honour the persisted preference. " +
                        "Recorded PdfViewer lines: $snapshot"
                )
            }
            Thread.sleep(250)
        }
    }

    // -----------------------------------------------------------------
    // 3. The Settings write path persists (repository level — see doc)
    // -----------------------------------------------------------------

    @Test(timeout = 120_000)
    fun settingsWrite_pdfEngine_persistsThroughRepository() {
        val repo = GlobalContext.get().get<SettingsRepository>()
        runBlocking {
            // Exactly the Settings row's onSelect write.
            repo.update { it.copy(pdfEngine = PdfEngine.PDFIUM) }
            val written = withTimeout(15_000) {
                repo.preferences.first { it.pdfEngine == PdfEngine.PDFIUM }
            }
            assertEquals(PdfEngine.PDFIUM, written.pdfEngine)
            // And back — the row offers both engines.
            repo.update { it.copy(pdfEngine = PdfEngine.BUILTIN) }
            val back = withTimeout(15_000) {
                repo.preferences.first { it.pdfEngine == PdfEngine.BUILTIN }
            }
            assertEquals(PdfEngine.BUILTIN, back.pdfEngine)
        }
        println("PdfEngineRow[vc220] pdfEngine write/read-back verified both ways")
    }
}
