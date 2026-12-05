package com.drdisagree.teledrive.presentation.preview

import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * vc189 Note 21 — INSTRUMENTATION (device/emulator only): the switch-after-
 * interaction crash class itself, which no host test can prove (a host JVM
 * has no WebView). Mirrors the production composition in PreviewScreen: the
 * pager wraps each in-zip HTML entry in `key(entryIndex)`, so switching
 * entries disposes the old [HtmlPreview] — running its quiesce-then-destroy
 * `onRelease` — and composes a fresh one.
 *
 * Script (D-note21 (e).3): compose checklist A → drive a REAL checkbox click
 * in the page → assert the page's counter and localStorage updated (the page
 * is now a BUSY renderer: pending JS/storage/compositor work, exactly the
 * field state) → switch to checklist B (disposal + destroy of A) → assert no
 * crash, B is composed and its own checkbox works → switch back to A →
 * assert A's tick was restored from localStorage (the quiesce blank-load is
 * the flush-friendly path; a lost tick here fails ledger property 5).
 * Repeated tick→switch cycles close the test.
 *
 * Planted-failure protocol (D-note21 (e).4): in a scratch build, revert
 * `HtmlPreview.onRelease` to the vc188 body (bare destroy, client swapped
 * first) and run this test in a loop (≥50 cycles on the lowest-RAM device
 * available). If the old body cannot be made to fail, record that honestly —
 * the crash is rarer than the loop and the logcat capture carries the proof.
 * The host-side pin with teeth is TextPreviewsTest's teardown-order test:
 * moving the client swap before the blank load in the FIXED body fails it.
 *
 * vc210 update: the release under test is now the vc210 sequence
 * (clearFocus → stop → pause → clear download listener → destroy, real
 * client throughout, no blank load / manual detach / client swap), and
 * the host pin is TextPreviewsTest's vc210 sequence tests. The second
 * test below adds the FOCUSED state the vc208/vc209 field repro
 * requires. Neither test runs in the build VM (no Android test graph
 * there) — CI/device execution is owed, as with the original.
 */
@RunWith(AndroidJUnit4::class)
class HtmlPreviewTeardownTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    // The pager slot: which entry is composed, and its document. Writing
    // entryIndex is the simulated header ‹ › switch.
    private var entryIndex by mutableStateOf(0)

    private fun checklist(marker: String) = """
        <!DOCTYPE html><html><head><meta charset="utf-8"><title>$marker</title></head>
        <body><h1>$marker</h1><div id="counter">0</div>
        <label><input type="checkbox" id="item-1" onchange="toggleItem(this)"> Item 1</label>
        <script>
        function render() {
          var state = {};
          try { state = JSON.parse(localStorage.getItem('checklist') || '{}'); } catch (e) {}
          var n = 0; for (var k in state) { if (state[k]) n++; }
          document.getElementById('counter').textContent = String(n);
        }
        function toggleItem(box) {
          try {
            var state = JSON.parse(localStorage.getItem('checklist') || '{}');
            state[box.id] = box.checked;
            localStorage.setItem('checklist', JSON.stringify(state));
          } catch (e) {}
          render();
        }
        window.addEventListener('DOMContentLoaded', function () {
          try {
            var state = JSON.parse(localStorage.getItem('checklist') || '{}');
            Object.keys(state).forEach(function (id) {
              var box = document.getElementById(id);
              if (box) box.checked = !!state[id];
            });
          } catch (e) {}
          render();
        });
        </script></body></html>
    """.trimIndent()

    private val documents = listOf(checklist("CHECKLIST-A"), checklist("CHECKLIST-B"))

    private fun composePagerSlot() {
        composeRule.setContent {
            MaterialTheme {
                // Production shape (PreviewScreen, vc188 Note 14): keyed by
                // entry, so a switch destroys the old WebView and creates a
                // fresh one — never a reload in place.
                key(entryIndex) {
                    HtmlPreview(html = documents[entryIndex])
                }
            }
        }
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
        // evaluateJavascript returns JSON-encoded strings: strip the quotes.
        return result.get()?.removeSurrounding("\"") ?: ""
    }

    private fun awaitPage(marker: String) {
        val deadline = System.currentTimeMillis() + 15_000
        while (System.currentTimeMillis() < deadline) {
            val ready = runCatching { eval("document.readyState") }.getOrNull()
            val title = runCatching { eval("document.title") }.getOrNull()
            if (ready == "complete" && title == marker) return
            Thread.sleep(100)
        }
        error("page $marker never finished loading (title=${runCatching { eval("document.title") }})")
    }

    private fun tickFirstBox() {
        eval("document.getElementById('item-1').click(); 'clicked'")
    }

    @Test
    fun tickThenSwitchDestroysSafelyAndReturnRestoresTheTick() {
        entryIndex = 0
        composePagerSlot()
        awaitPage("CHECKLIST-A")

        // Interact: a real checkbox click — the page's script runs, the
        // counter repaints and localStorage is written. This is the busy
        // renderer state the field crash needs.
        tickFirstBox()
        assertEquals("1", eval("document.getElementById('counter').textContent"))
        assertEquals(
            "true",
            eval("JSON.parse(localStorage.getItem('checklist') || '{}')['item-1'] === true ? 'true' : 'false'")
        )
        val firstWebView = findWebView()
        assertNotNull(firstWebView)

        // Switch: entry 0 leaves composition, its WebView is quiesced and
        // destroyed, entry 1 composes a fresh one. Reaching the next line at
        // all is the no-crash assertion — the vc188 failure killed the whole
        // process here ("Pranto Drive keeps stopping").
        entryIndex = 1
        composeRule.waitForIdle()
        awaitPage("CHECKLIST-B")
        assertTrue(
            "a switch must create a FRESH WebView, not reload the old one",
            findWebView() !== firstWebView
        )

        // The replacement document is interactive too (interactivity is a
        // requirement, never disabled as a fix).
        tickFirstBox()
        assertEquals("1", eval("document.getElementById('counter').textContent"))

        // Back to A: the tick made before the first switch must be restored
        // from localStorage — quiesce must not outrun the storage flush.
        entryIndex = 0
        composeRule.waitForIdle()
        awaitPage("CHECKLIST-A")
        assertEquals(
            "true",
            eval("document.getElementById('item-1').checked ? 'true' : 'false'")
        )
        assertEquals("1", eval("document.getElementById('counter').textContent"))

        // Rapid tick→switch cycles: the crash was a race, so once is not
        // evidence. Ten more round trips, ticking on every visit.
        repeat(10) { cycle ->
            entryIndex = 1
            composeRule.waitForIdle()
            awaitPage("CHECKLIST-B")
            tickFirstBox()
            entryIndex = 0
            composeRule.waitForIdle()
            awaitPage("CHECKLIST-A")
            assertEquals(
                "cycle $cycle: page A still alive and answering after the switch back",
                "CHECKLIST-A",
                eval("document.title")
            )
        }
    }

    /**
     * vc210: the field repro in its exact shape — the WebView must HOLD
     * FOCUS at the moment of the switch (a tap/click inside the page is
     * what gives it focus; view-only visits never crashed), and the
     * vc208/vc209 deaths are the Compose `LayoutNode should be attached
     * to an owner` exception during the draw that follows disposal.
     * Also pins vc210 item 2: the WebView must NOT carry a software
     * layer (the vc209 mitigation that caused the reported lag and did
     * not stop the crash).
     */
    @Test
    fun focusedTickThenSwitchDoesNotCrashAndLayerIsHardware() {
        entryIndex = 0
        composePagerSlot()
        awaitPage("CHECKLIST-A")

        val webView = findWebView()
        assertNotNull(webView)
        assertFalse(
            "vc210: the preview WebView must not render in a software layer",
            webView!!.layerType == View.LAYER_TYPE_SOFTWARE
        )

        // Give the WebView real input focus, then tick — the busy,
        // focused state the field crash needs.
        composeRule.activityRule.scenario.onActivity {
            assertTrue("WebView must accept focus for this repro", webView.requestFocus())
        }
        composeRule.waitForIdle()
        tickFirstBox()
        assertEquals("1", eval("document.getElementById('counter').textContent"))
        assertTrue("the ticked WebView must hold focus at switch time", webView.isFocused)

        // Switch while focused: disposal runs the vc210 release
        // (clearFocus first). Reaching the assertions below at all is
        // the no-crash assertion for the LayoutNode-owner class.
        entryIndex = 1
        composeRule.waitForIdle()
        awaitPage("CHECKLIST-B")
        tickFirstBox()
        assertEquals("1", eval("document.getElementById('counter').textContent"))

        // Focused rapid cycles, mirroring a user stepping through files.
        repeat(10) {
            entryIndex = 0
            composeRule.waitForIdle()
            awaitPage("CHECKLIST-A")
            entryIndex = 1
            composeRule.waitForIdle()
            awaitPage("CHECKLIST-B")
        }
    }
}
