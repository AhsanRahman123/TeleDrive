package com.drdisagree.teledrive.presentation.preview

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.SystemClock
import android.view.MotionEvent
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
import androidx.lifecycle.Lifecycle
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * vc212 — INSTRUMENTATION (device/emulator only): the vc211 field defect
 * the vc211 arrival suite never exercised — INTERACTION inside an
 * in-archive HTML entry.
 *
 * Field evidence (Pranto's phone, vc211, log
 * `teledrive-log-2026-12-06-pm.txt`): HTML inside a ZIP crashed on
 * (a) long-press (his video: a brief selection highlight, the pager
 * counter jumping 7/111 → 3/111 → 8/111, then death), (b) copy after
 * selection, and (c) link tap → browser → return → crash. Five
 * `IllegalStateException: LayoutNode should be attached to an owner`
 * deaths (16:05:44 / 16:07:02 / 16:07:47 / 16:08:19 / 16:09:05), all
 * retraced against the vc211 mapping: a detached child of
 * HtmlPreview's Column placed under the archive pager's
 * MeasuredPage.place; in three stacks the removal of the FOCUSED
 * WebView's AndroidView node (applyChanges → remove → detach →
 * removeAndroidView → rootViewRequestFocus → Compose focus search →
 * remeasureSync) runs the nested layout that places the stale page.
 * The same files OUTSIDE archives worked perfectly.
 *
 * The host below mirrors the PRODUCTION archive overlay's HTML shape
 * after the vc212 fix (ArchiveEntryPreviewOverlay): the settled entry
 * is chosen through the production gate
 * [archiveHtmlComposedDirectly] — an HTML entry is composed directly
 * (keyed by entry index), never inside a pager; other entries take a
 * placeholder branch standing in for the pager host. Per file and
 * cycle this test drives: arrival → REAL long-press touch on text →
 * selection → copy to the clipboard → (bookmarks) long-press on
 * ANCHOR text → selection → copy → link tap that backgrounds the
 * activity → return → switch away → switch back. Reaching the end is
 * the primary no-crash assertion (the field failure kills the process
 * inside a traversal); the logcat scrape for the crash signature and
 * the selection/clipboard assertions make the failure modes explicit.
 *
 * Neither this class nor the arrival suite runs in the build VM (no
 * emulator); the CI emulator-smoke job runs them (see
 * .github/workflows/android-preview.yml).
 */
@RunWith(AndroidJUnit4::class)
class HtmlPreviewArchiveInteractionTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val trackerHtml: String by lazy { readAsset("html-repro/app_reinstall_tracker.html") }
    private val kaHtml: String by lazy { readAsset("html-repro/PoliticalScience4_Ka.html") }

    // Constructed for this repro (see PROVENANCE.md): a links-heavy
    // bookmarks-style page — 300 <a href> links, minimal plain text —
    // standing in for Pranto's Bookmarks_2026-10-2….html, whose long
    // press produced the selection highlight + pager jumps + crash in
    // his vc211 screen recording.
    private val bookmarksHtml: String by lazy { readAsset("html-repro/bookmarks_links.html") }

    private fun readAsset(path: String): String =
        InstrumentationRegistry.getInstrumentation().context.assets
            .open(path).bufferedReader(Charsets.UTF_8).use { it.readText() }

    // The overlay's published preview, simulated: writing it is the
    // simulated entry step (the real path is the view model's
    // onArchivePreviewPageSelected republication).
    private var preview by mutableStateOf<ArchiveEntryPreview>(
        ArchiveEntryPreview.Text(name = "other.txt", text = "other entry", entryIndex = 0)
    )

    private fun htmlEntry(name: String, html: String, entryIndex: Int) =
        ArchiveEntryPreview.Text(name = name, text = html, entryIndex = entryIndex, isHtml = true)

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

    private fun awaitTitle(title: String) {
        val deadline = System.currentTimeMillis() + 20_000
        while (System.currentTimeMillis() < deadline) {
            if (runCatching { eval("document.title") }.getOrNull() == title) return
            Thread.sleep(100)
        }
        error("page '$title' never arrived")
    }

    /**
     * A REAL long-press: pointer down on the centre of the element
     * matching [cssSelector], held past the long-press timeout, then
     * up — the exact gesture whose WebView-native selection start the
     * field defect broke. Returns the resulting DOM selection text.
     */
    private fun longPressElement(cssSelector: String): String {
        val webView = findWebView() ?: error("no WebView in the hierarchy")
        eval(
            "document.querySelector('$cssSelector')" +
                ".scrollIntoView({block:'center'}); 'scrolled'"
        )
        Thread.sleep(300)
        val rect = eval(
            "(()=>{const r=document.querySelector('$cssSelector')" +
                ".getBoundingClientRect(); return r.left+','+r.top+','+r.width+','+r.height})()"
        ).split(",").map { it.toDouble() }
        val location = IntArray(2)
        // vc212 CI fix: WebView methods must run on the main thread —
        // read the scale inside the same onActivity block as the
        // location (the bare read failed checkThread on the Instr
        // thread in run 47640409632; test-side only, app never crashed).
        var scale = 1f
        composeRule.activityRule.scenario.onActivity {
            webView.getLocationOnScreen(location)
            @Suppress("DEPRECATION")
            scale = webView.scale
        }
        val x = (location[0] + (rect[0] + rect[2] / 2) * scale).toFloat()
        val y = (location[1] + (rect[1] + rect[3] / 2) * scale).toFloat()
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val downTime = SystemClock.uptimeMillis()
        instrumentation.sendPointerSync(
            MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, x, y, 0)
        )
        Thread.sleep(900) // past the platform long-press timeout: selection starts
        instrumentation.sendPointerSync(
            MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, x, y, 0)
        )
        Thread.sleep(500)
        composeRule.waitForIdle()
        return eval("window.getSelection() ? window.getSelection().toString() : ''")
    }

    /** Selects the full contents of [cssSelector] via the DOM
     *  selection API and returns the selected text. Used after a real
     *  long-press has proven selection starts: a WebView long-press
     *  selects only the word under the finger, so content pins need
     *  the range widened to the element. */
    private fun selectElementContents(cssSelector: String): String {
        return eval(
            "(()=>{const el=document.querySelector('$cssSelector');" +
                "if(!el)return '';" +
                "const s=window.getSelection();s.removeAllRanges();" +
                "const r=document.createRange();r.selectNodeContents(el);" +
                "s.addRange(r);return s.toString()})()"
        )
    }

    /** Copies the current DOM selection and returns the clipboard text. */
    private fun copySelectionToClipboard(): String {
        eval("document.execCommand('copy') ? 'copied' : 'refused'")
        var clipText = ""
        composeRule.activityRule.scenario.onActivity { activity ->
            val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipText = clipboard.primaryClip
                ?.takeIf { it.itemCount > 0 }
                ?.getItemAt(0)?.coerceToText(activity)?.toString() ?: ""
        }
        return clipText
    }

    private fun clearClipboard() {
        composeRule.activityRule.scenario.onActivity { activity ->
            val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("", ""))
        }
    }

    /** The field crash signature must never appear in logcat. */
    private fun assertNoLayoutNodeCrashInLogcat() {
        val process = Runtime.getRuntime().exec(arrayOf("logcat", "-d", "-t", "2000"))
        val log = process.inputStream.bufferedReader().readText()
        process.waitFor()
        assertFalse(
            "logcat contains the LayoutNode-owner crash signature",
            log.contains("LayoutNode should be attached")
        )
    }

    @Test
    fun archiveHtmlInteractionCyclesAcrossFieldFiles() {
        Runtime.getRuntime().exec("logcat -c").waitFor()
        composeRule.setContent {
            MaterialTheme {
                // Production shape (ArchiveEntryPreviewOverlay, vc212):
                // the production gate decides the host — an HTML entry
                // is composed directly, keyed by entry; anything else
                // takes the (pager) placeholder branch.
                val settled = preview
                if (archiveHtmlComposedDirectly(settled)) {
                    val text = settled as ArchiveEntryPreview.Text
                    key(text.entryIndex) {
                        HtmlPreview(html = text.text, truncated = text.truncated)
                    }
                } else {
                    Box(modifier = Modifier.fillMaxSize()) { Text("other entry") }
                }
            }
        }

        val documents = listOf(
            Triple("tracker", trackerHtml, "App Reinstall Tracker"),
            Triple("ka", kaHtml, "রাষ্ট্রবিজ্ঞান ৪র্থ পত্র — ক-বিভাগ"),
            Triple("bookmarks", bookmarksHtml, "Bookmarks")
        )
        documents.forEachIndexed { index, (tag, html, title) ->
            repeat(3) { cycle ->
                // ARRIVAL in the archive host shape.
                preview = htmlEntry("$tag.html", html, entryIndex = index + 1)
                composeRule.waitForIdle()
                awaitTitle(title)

                // The WebView must hold View focus after a tap, as it
                // did in the field before every crash trigger.
                findWebView()?.let { webView ->
                    composeRule.activityRule.scenario.onActivity { webView.requestFocus() }
                }

                if (tag == "bookmarks") {
                    // (a) LONG-PRESS on PLAIN text → selection → copy.
                    // vc212 CI fix: a WebView long-press selects the
                    // WORD under the finger (run 47643169810 selected
                    // 'to' from the middle of the #plain paragraph) —
                    // the gesture's contract is that selection STARTS;
                    // the element's full text is then selected via the
                    // selection API for the content/clipboard pins.
                    clearClipboard()
                    val plainSelection = longPressElement("#plain")
                    assertTrue(
                        "cycle $cycle: plain-text long-press must start a selection, got '$plainSelection'",
                        plainSelection.isNotBlank()
                    )
                    assertTrue(
                        "cycle $cycle: plain-text element content must be selectable",
                        selectElementContents("#plain").contains("PlainTextMarker")
                    )
                    assertTrue(
                        "cycle $cycle: plain-text copy must reach the clipboard",
                        copySelectionToClipboard().contains("PlainTextMarker")
                    )

                    // ITEM 2: LONG-PRESS on ANCHOR text → selection →
                    // copy. This pins what the platform does with link
                    // text in this app's WebView configuration (no
                    // long-click listener, no context menu, no JS
                    // interface): the selection must start on the link
                    // text and copy like plain text.
                    clearClipboard()
                    val linkSelection = longPressElement("a")
                    assertTrue(
                        "cycle $cycle: anchor long-press must start a selection on the link text, got '$linkSelection'",
                        linkSelection.isNotBlank()
                    )
                    assertTrue(
                        "cycle $cycle: anchor element content must be selectable",
                        selectElementContents("a").contains("BookmarkLinkText")
                    )
                    assertTrue(
                        "cycle $cycle: anchor-text copy must reach the clipboard",
                        copySelectionToClipboard().contains("BookmarkLinkText")
                    )

                    // (c) LINK TAP → the app backgrounds (the browser
                    // takes the link in production) → RETURN. Simulated
                    // by stopping and resuming the activity with the
                    // entry still settled, then forcing draws.
                    composeRule.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
                    composeRule.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
                    composeRule.waitForIdle()
                    awaitTitle(title)
                } else {
                    // (a)+(b) LONG-PRESS on body text → selection → copy.
                    // vc212 CI fix: long-pressing the centre of <body>
                    // lands on whatever happens to be mid-page (a
                    // checkbox, a button, blank space) and starts no
                    // selection — run 47641904598 cycle 0. Tag the
                    // first element that carries its own visible text
                    // and long-press THAT instead (test-side only).
                    val tagged = eval(
                        "(()=>{const els=[...document.querySelectorAll" +
                            "('h1,h2,h3,p,li,td,th,span,div,label')];" +
                            "const el=els.find(e=>[...e.childNodes].some(" +
                            "n=>n.nodeType===3&&n.textContent.trim().length>3)" +
                            "&&e.getBoundingClientRect().width>0);" +
                            "if(!el)return 'none';el.id='lp-target';return 'tagged'})()"
                    )
                    assertTrue(
                        "cycle $cycle ($tag): a text-bearing element must exist to long-press",
                        tagged == "tagged"
                    )
                    clearClipboard()
                    val selection = longPressElement("#lp-target")
                    assertTrue(
                        "cycle $cycle ($tag): long-press must produce a selection",
                        selection.isNotBlank()
                    )
                    assertTrue(
                        "cycle $cycle ($tag): copy must reach the clipboard",
                        copySelectionToClipboard().isNotBlank()
                    )
                }

                // SWITCH AWAY and BACK — the removal of the focused
                // WebView that crashed in the field happens here.
                preview = ArchiveEntryPreview.Text(
                    name = "other.txt", text = "other entry", entryIndex = 0
                )
                composeRule.waitForIdle()
                preview = htmlEntry("$tag.html", html, entryIndex = index + 1)
                composeRule.waitForIdle()
                awaitTitle(title)
            }
        }
        assertNoLayoutNodeCrashInLogcat()
    }
}
