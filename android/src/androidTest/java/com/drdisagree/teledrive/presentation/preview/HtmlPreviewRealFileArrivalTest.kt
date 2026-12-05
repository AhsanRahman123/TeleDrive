package com.drdisagree.teledrive.presentation.preview

import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * vc211 — INSTRUMENTATION (device/emulator only): the vc210 field crash
 * with Pranto's REAL files, in both production host shapes.
 *
 * The vc210 log (2026-12-06 02:19:30 / 02:21:59 / 02:23:47) shows the
 * `IllegalStateException: LayoutNode should be attached to an owner`
 * death now happening on ARRIVAL at an HTML file — no interaction, no
 * switch needed — where vc208/vc209 needed interact-then-switch. The
 * files are the two documents inside NAVELLA.zip he was opening (see
 * assets/html-repro/PROVENANCE.md for names, sizes, SHA-256 and how they
 * were fetched byte-identical from the channel):
 *
 *  - `app_reinstall_tracker.html` (102,290 B): a JS-rendered checklist —
 *    checkboxes (`input[data-check]`) are built by an inline script, with
 *    a live progress counter (`#doneCount`). (The file also attempts
 *    localStorage persistence — `app-reinstall-tracker-v1` — behind
 *    try/catch; production's opaque-origin load makes storage throw, the
 *    file tolerates it, and this test asserts DOM behaviour only.)
 *  - `PoliticalScience4_Ka.html` (117,461 B): study cards with 87 static
 *    checkboxes (`input[data-tick]`; the file likewise try/catches its
 *    `polsci4-ka-v1` localStorage use).
 *
 * Test 1 mirrors the IN-ZIP host (ArchiveEntryPreviewOverlay): the pager
 * slot is `key(entryIndex) { HtmlPreview(...) }`, a switch disposes the
 * old WebView and composes a fresh one. It drives arrival → tick → switch
 * → tick → back (fresh load, interactive again) for ≥10 cycles.
 *
 * Test 2 mirrors the FILES host (PreviewPage's Html branch): the page is
 * composed FIRST as a loading placeholder and the HtmlPreview only
 * arrives when the async resolve publishes the content — the exact
 * arrival shape of the vc210 deaths — repeated ≥10 times, forcing a full
 * draw between arrivals. Reaching the end of either test at all is the
 * no-crash assertion: the field failure kills the whole process inside a
 * draw traversal, which fails the instrumentation run.
 *
 * Neither test runs in the build VM (no Android test graph there); the
 * CI emulator-smoke job runs this class (see
 * .github/workflows/android-preview.yml).
 */
@RunWith(AndroidJUnit4::class)
class HtmlPreviewRealFileArrivalTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val trackerHtml: String by lazy { readAsset("html-repro/app_reinstall_tracker.html") }
    private val kaHtml: String by lazy { readAsset("html-repro/PoliticalScience4_Ka.html") }

    private fun readAsset(path: String): String =
        InstrumentationRegistry.getInstrumentation().context.assets
            .open(path).bufferedReader(Charsets.UTF_8).use { it.readText() }

    // Simulated pager/overlay slot state (test 1) and Files-page content
    // state (test 2). Writing them is the simulated navigation.
    private var entryIndex by mutableStateOf(0)
    private var filesContent by mutableStateOf<FilesContent>(FilesContent.Loading)

    private sealed interface FilesContent {
        data object Loading : FilesContent
        data class Html(val html: String) : FilesContent
    }

    private fun findWebView(): WebView? {
        var found: WebView? = null
        composeRule.activityRule.scenario.onActivity { activity ->
            fun walk(view: View) {
                if (view is WebView) found = view
                if (view is ViewGroup) {
                    for (i in 0 until view.childCount) walk(view.getChildAt(i))
                }
            }
            walk(activity.window.decorView)
        }
        return found
    }

    /** Runs [script] in the current WebView and returns its string result. */
    private fun eval(script: String): String {
        val webView = findWebView() ?: error("no WebView in the hierarchy")
        val latch = CountDownLatch(1)
        val result = AtomicReference<String?>(null)
        webView.post {
            webView.evaluateJavascript(script) { value ->
                result.set(value)
                latch.countDown()
            }
        }
        assertTrue("evaluateJavascript timed out: $script", latch.await(10, TimeUnit.SECONDS))
        return result.get()?.removeSurrounding("\"") ?: ""
    }

    /** Forces at least one full window draw of the current composition. */
    private fun forceDraw() {
        composeRule.activityRule.scenario.onActivity { activity ->
            activity.window.decorView.invalidate()
        }
        composeRule.waitForIdle()
    }

    /**
     * Waits until the WebView shows a document whose title is [title] AND
     * its interactive DOM is up: [readyScript] must evaluate to "true"
     * (for the tracker, its script must first RENDER the checkboxes — a
     * bare readyState=complete fires before that render settles).
     */
    private fun awaitPage(title: String, readyScript: String) {
        val deadline = System.currentTimeMillis() + 20_000
        while (System.currentTimeMillis() < deadline) {
            val t = runCatching { eval("document.title") }.getOrNull()
            val ready = runCatching { eval(readyScript) }.getOrNull()
            if (t == title && ready == "true") return
            Thread.sleep(100)
        }
        error("page '$title' never became interactive (title=${runCatching { eval("document.title") }})")
    }

    private fun awaitTracker() = awaitPage(
        title = "App Reinstall Tracker",
        readyScript = "document.querySelectorAll('input[data-check]').length > 0 ? 'true' : 'false'"
    )

    private fun awaitKa() = awaitPage(
        title = "রাষ্ট্রবিজ্ঞান ৪র্থ পত্র — ক-বিভাগ",
        // 87 real <input data-tick> elements exist in the file's markup (a
        // raw text search finds 89 "data-tick" occurrences — the other two
        // are inside the file's own <script> strings). vc211 CI run
        // 47571925729 proved the >= 89 threshold unreachable on a fully
        // rendered page; the page was fine, the probe was wrong.
        readyScript = "document.querySelectorAll('input[data-tick]').length >= 87 ? 'true' : 'false'"
    )

    private fun tickTrackerFirst() {
        eval("document.querySelector('input[data-check]').click(); 'clicked'")
    }

    private fun tickKaFirst() {
        eval("document.querySelector('input[data-tick=\"ka-1\"]').click(); 'clicked'")
    }

    @Test
    fun realFilesArrivalTickSwitchAndBackInZipShape() {
        val documents = listOf(trackerHtml, kaHtml)
        entryIndex = 0
        composeRule.setContent {
            MaterialTheme {
                // Production shape (ArchiveEntryPreviewOverlay, vc188
                // Note 14): keyed by entry, so a switch destroys the old
                // WebView and creates a fresh one — never a reload.
                key(entryIndex) {
                    HtmlPreview(html = documents[entryIndex])
                }
            }
        }

        // ARRIVAL at the tracker (the vc211 crash point: first open).
        awaitTracker()
        forceDraw()

        // Interact: tick the first app — script + counter.
        // NOTE (vc211 CI evidence): production loads documents with a null
        // base URL (opaque origin), where Chromium localStorage access
        // throws; both field files tolerate that by design (their storage
        // calls are try/catch-wrapped) and keep their state in the DOM.
        // Persistence across WebView recreation is therefore NOT part of
        // the production contract and is not asserted here — the DOM
        // counter is the interaction proof.
        tickTrackerFirst()
        assertEquals("1", eval("document.getElementById('doneCount').textContent.trim()"))
        val firstWebView = findWebView()
        assertNotNull(firstWebView)

        // Switch to the study-cards entry: old WebView disposed, fresh one.
        entryIndex = 1
        composeRule.waitForIdle()
        awaitKa()
        forceDraw()
        assertTrue(
            "a switch must create a FRESH WebView, not reload the old one",
            findWebView() !== firstWebView
        )
        tickKaFirst()
        assertEquals(
            "true",
            eval("document.querySelector('input[data-tick=\"ka-1\"]').checked ? 'true' : 'false'")
        )

        // Back to the tracker: a fresh WebView with a fresh load (opaque
        // origin — no localStorage restore, see the note above). It must
        // arrive, draw and answer; tick it again to prove interactivity
        // after the switch back.
        entryIndex = 0
        composeRule.waitForIdle()
        awaitTracker()
        forceDraw()
        assertEquals("0", eval("document.getElementById('doneCount').textContent.trim()"))
        tickTrackerFirst()
        assertEquals("1", eval("document.getElementById('doneCount').textContent.trim()"))

        // Ten more arrival→tick→switch cycles across both real files.
        repeat(10) { cycle ->
            entryIndex = 1
            composeRule.waitForIdle()
            awaitKa()
            forceDraw()
            entryIndex = 0
            composeRule.waitForIdle()
            awaitTracker()
            forceDraw()
            assertEquals(
                "cycle $cycle: tracker still alive and answering after the switch back",
                "0",
                eval("document.getElementById('doneCount').textContent.trim()")
            )
        }
    }

    @Test
    fun realFileArrivalIntoComposedFilesPageRepeatedly() {
        filesContent = FilesContent.Loading
        composeRule.setContent {
            MaterialTheme {
                // Production shape (PreviewPage's Html branch in the Files
                // pager): the page slot is composed as a placeholder while
                // the content resolves, then the SAME slot (no key) swaps
                // to the HtmlPreview when the content publishes.
                Box(modifier = Modifier.fillMaxSize()) {
                    when (val content = filesContent) {
                        is FilesContent.Loading -> Text("Loading")
                        is FilesContent.Html -> HtmlPreview(html = content.html)
                    }
                }
            }
        }
        composeRule.waitForIdle()

        // Ten arrivals of the real tracker into the already-composed
        // page, a full draw forced after each — the vc210 field shape
        // (crash on arrival, before any interaction).
        repeat(10) { cycle ->
            filesContent = FilesContent.Html(trackerHtml)
            composeRule.waitForIdle()
            awaitTracker()
            forceDraw()
            assertTrue(
                "cycle $cycle: tracker interactive after arrival",
                eval("document.querySelectorAll('input[data-check]').length > 0 ? 'true' : 'false'") == "true"
            )
            filesContent = FilesContent.Loading
            composeRule.waitForIdle()
            forceDraw()
        }

        // And the same arrival shape for the study-cards file.
        filesContent = FilesContent.Html(kaHtml)
        composeRule.waitForIdle()
        awaitKa()
        forceDraw()
        tickKaFirst()
        assertEquals(
            "true",
            eval("document.querySelector('input[data-tick=\"ka-1\"]').checked ? 'true' : 'false'")
        )
    }
}
