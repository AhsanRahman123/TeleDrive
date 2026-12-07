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
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.drdisagree.teledrive.core.files.TextArrowInsetPolicy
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
 * vc218 — INSTRUMENTATION (device/emulator only; CI smoke job):
 * items D and E of the vc218 round, against the REAL production
 * [HtmlPreview] composable.
 *
 * ITEM D — HTML LINK COPY. Field evidence (Pranto's phone, vc217):
 * long-pressing a LINK in a bookmark HTML file shows the vc214 DOM
 * selection highlight but NO ActionMode toolbar ever appears (no
 * Copy, no Select all) — his WebView build does not raise the
 * ActionMode for a programmatic DOM selection — while plain-text
 * selection in the same viewer raises a working toolbar. The vc218
 * mechanism therefore never depends on the ActionMode: the existing
 * scoped anchor long-click listener ALSO copies the hit test's URL
 * straight to the clipboard and shows a "Link copied" toast
 * (HtmlSelectionPolicy.ANCHOR_LONG_PRESS_COPIES_LINK_URL). This suite
 * pins, with REAL long-press gestures:
 *  (a) long-press on an anchor → the clipboard holds the anchor's
 *      HREF directly — no toolbar interaction, no execCommand('copy')
 *      anywhere in this test — and the vc214 DOM selection still
 *      exists over the link text;
 *  (b) long-press on PLAIN text → selection starts as before and the
 *      clipboard is NOT touched by the direct-copy path (the sentinel
 *      survives): the copy shortcut is scoped to anchors only;
 *  (c) a TAP on a (fragment) anchor stays inside the page and the
 *      clipboard is untouched — tap behaviour is the unchanged vc209
 *      routing (an https tap's external hand-off is that same
 *      byte-identical routing code and is not re-proven here).
 *
 * ITEM E — SIDE-ARROW INSET. The second test composes [HtmlPreview]
 * with the exact horizontal inset modifier the PreviewScreen HTML
 * route now applies (TextArrowInsetPolicy band) and pins that the
 * WebView really is narrowed by the band on both sides, the page
 * still renders its content, and the item-D long-press copy still
 * works inside the inset container (gesture coordinates are read
 * from the view's real on-screen location).
 *
 * HONEST LIMIT: the CI emulator's WebView build is not Pranto's
 * phone build. These tests prove the app-side mechanism (listener →
 * clipboard) on the emulator's build; whether his build's hit test
 * reports SRC_ANCHOR_TYPE with the same extra is the same assumption
 * vc214 already shipped on and his vc217 video confirms the
 * selection half of it fires. The phone verdict is still owed.
 */
@RunWith(AndroidJUnit4::class)
class HtmlLinkCopyTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private var insetHost by mutableStateOf(false)

    /** Bumping this disposes and recreates the WebView (fresh page,
     *  no leftover selection state) inside the single setContent the
     *  compose rule allows per activity. */
    private var pageKey by mutableStateOf(0)

    /** The WebView is composed only after a state swap, never in the
     *  activity's first composition — the archive interaction suite's
     *  host shape (its preview starts as a placeholder entry and the
     *  HTML entry is published into it). A WebView created in the
     *  first composition of a fresh activity never starts a platform
     *  plain-text selection from the synthetic stream on this
     *  emulator build; composed after a swap, it does (every archive
     *  cycle). vc218 integration harness shape, assertions unchanged. */
    private var pageShown by mutableStateOf(false)

    private fun setPage() {
        composeRule.setContent {
            MaterialTheme {
                Box(modifier = Modifier.fillMaxSize()) {
                    if (pageShown) {
                        key(pageKey) {
                            if (insetHost) {
                                HtmlPreview(
                                    html = PAGE,
                                    modifier = Modifier.padding(
                                        horizontal = TextArrowInsetPolicy.textInsetDp().dp
                                    )
                                )
                            } else {
                                HtmlPreview(html = PAGE)
                            }
                        }
                    } else {
                        Text("placeholder")
                    }
                }
            }
        }
        pageShown = true
        composeRule.waitForIdle()
        awaitTitle(PAGE_TITLE)
    }

    private fun reloadPage() {
        pageShown = false
        composeRule.waitForIdle()
        pageKey++
        pageShown = true
        composeRule.waitForIdle()
        awaitTitle(PAGE_TITLE)
        // document.title is readable before the body has laid out;
        // wait until #plain has a real rect so the long-press
        // coordinates are computed against the final layout.
        val deadline = System.currentTimeMillis() + 10_000
        while (System.currentTimeMillis() < deadline) {
            val height = runCatching {
                eval(
                    "(()=>{const r=document.querySelector('#plain')" +
                        ".getBoundingClientRect(); return ''+r.height})()"
                ).toDouble()
            }.getOrNull() ?: 0.0
            if (height > 0.0) return
            Thread.sleep(100)
        }
        error("page never laid out #plain")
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

    /** Centre of [cssSelector] in raw screen pixels, via the view's
     *  real on-screen location — correct under the item-E inset too. */
    private fun elementScreenCentre(cssSelector: String): Pair<Float, Float> {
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
        var scale = 1f
        composeRule.activityRule.scenario.onActivity {
            webView.getLocationOnScreen(location)
            @Suppress("DEPRECATION")
            scale = webView.scale
        }
        val x = (location[0] + (rect[0] + rect[2] / 2) * scale).toFloat()
        val y = (location[1] + (rect[1] + rect[3] / 2) * scale).toFloat()
        return x to y
    }

    private fun realLongPress(cssSelector: String) {
        val (x, y) = elementScreenCentre(cssSelector)
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val downTime = SystemClock.uptimeMillis()
        instrumentation.sendPointerSync(
            MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, x, y, 0)
        )
        Thread.sleep(900) // past the platform long-press timeout
        instrumentation.sendPointerSync(
            MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, x, y, 0)
        )
        Thread.sleep(500)
        composeRule.waitForIdle()
    }

    private fun realTap(cssSelector: String) {
        val (x, y) = elementScreenCentre(cssSelector)
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val downTime = SystemClock.uptimeMillis()
        instrumentation.sendPointerSync(
            MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, x, y, 0)
        )
        instrumentation.sendPointerSync(
            MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, x, y, 0)
        )
        Thread.sleep(400)
        composeRule.waitForIdle()
    }

    private fun setClipboard(text: String) {
        composeRule.activityRule.scenario.onActivity { activity ->
            val clipboard =
                activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("sentinel", text))
        }
    }

    private fun clipboardText(): String {
        var text = ""
        composeRule.activityRule.scenario.onActivity { activity ->
            val clipboard =
                activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            text = clipboard.primaryClip
                ?.takeIf { it.itemCount > 0 }
                ?.getItemAt(0)?.coerceToText(activity)?.toString() ?: ""
        }
        return text
    }

    @Test
    fun anchorLongPressCopiesHrefDirectly_plainLongPressDoesNot_tapStaysInside() {
        Runtime.getRuntime().exec("logcat -c").waitFor()
        insetHost = false
        setPage()

        // (a) ANCHOR long-press → clipboard holds the HREF, with no
        // toolbar interaction and no execCommand anywhere.
        setClipboard(SENTINEL)
        realLongPress("#link")
        assertEquals(
            "anchor long-press must copy the link URL straight to the clipboard",
            LINK_URL, clipboardText()
        )
        // The vc214 DOM selection still exists over the link text.
        val selection = eval("window.getSelection() ? window.getSelection().toString() : ''")
        assertTrue(
            "the vc214 DOM selection must still cover the link text, got '$selection'",
            selection.contains("Vc218LinkText")
        )

        // (b) PLAIN-text long-press → selection starts, clipboard NOT
        // touched by the direct-copy path.
        // vc218 (integration): the page is recreated FRESH for this
        // leg (keyed reload — the compose rule allows only one
        // setContent per activity). Leg (a) leaves the WebView
        // holding the app-made DOM selection (and its selection UI
        // state); a second long-press into that lingering selection
        // state does not start a fresh platform selection on the CI
        // emulator's WebView build (leg (b) read an empty selection
        // in run 47770464396, while the identical raw stream starts
        // selections in the archive suite, whose cycles each load a
        // fresh page for the same reason). Assertions unchanged.
        reloadPage()
        setClipboard(SENTINEL)
        // The WebView must hold View focus for the platform's
        // long-press selection to engage — the exact precondition
        // the archive interaction suite applies before every one of
        // its (passing) plain-text long-press cycles ("The WebView
        // must hold View focus after a tap, as it did in the field").
        // Without it, the synthetic long-press starts no Blink
        // selection on this emulator build (legs in runs
        // 47770464396/47775263215/47778114192 all read '').
        composeRule.activityRule.scenario.onActivity {
            findWebView()?.requestFocus()
        }
        realLongPress("#plain")
        // Poll the read briefly: on a slow emulator the selection
        // can land a moment after the gesture returns. The assertion
        // is unchanged — a selection must exist; only the read waits.
        var plainSelection = ""
        val readDeadline = System.currentTimeMillis() + 3_000
        while (System.currentTimeMillis() < readDeadline) {
            plainSelection =
                eval("window.getSelection() ? window.getSelection().toString() : ''")
            if (plainSelection.isNotBlank()) break
            Thread.sleep(150)
        }
        // TEMP DIAGNOSTIC (vc218 integration, to be removed): dump the
        // state that decides whether the platform selection can start.
        run {
            val wv = findWebView()
            val loc = IntArray(2)
            var focus = false
            var scaleF = -1f
            composeRule.activityRule.scenario.onActivity {
                wv?.getLocationOnScreen(loc)
                focus = wv?.hasFocus() ?: false
                @Suppress("DEPRECATION")
                scaleF = wv?.scale ?: -1f
            }
            val rect = eval(
                "(()=>{const r=document.querySelector('#plain')" +
                    ".getBoundingClientRect(); return r.left+','+r.top+','+r.width+','+r.height})()"
            )
            val docFocus = eval("''+document.hasFocus()")
            val active = eval("document.activeElement ? document.activeElement.tagName : 'none'")
            android.util.Log.e(
                "VC218DIAG",
                "loc=${loc.contentToString()} scale=$scaleF viewFocus=$focus " +
                    "docFocus=$docFocus active=$active rect=$rect sel='$plainSelection'"
            )
        }
        assertTrue(
            "plain-text long-press must still start a selection, got '$plainSelection'",
            plainSelection.isNotBlank()
        )
        assertEquals(
            "plain-text long-press must not trigger the anchor copy path",
            SENTINEL, clipboardText()
        )

        // (c) TAP on a fragment anchor → stays in the page, no copy.
        setClipboard(SENTINEL)
        realTap("#frag")
        awaitTitle(PAGE_TITLE)
        assertEquals(
            "a tap must never copy",
            SENTINEL, clipboardText()
        )

        val process = Runtime.getRuntime().exec(arrayOf("logcat", "-d", "-t", "2000"))
        val log = process.inputStream.bufferedReader().readText()
        process.waitFor()
        assertFalse(
            "logcat contains the LayoutNode-owner crash signature",
            log.contains("LayoutNode should be attached")
        )
    }

    @Test
    fun insetHost_webViewIsNarrowedByArrowBand_pageRendersAndLinkCopyStillWorks() {
        insetHost = true
        setPage()

        val webView = findWebView() ?: error("no WebView in the hierarchy")
        var viewWidth = 0
        var screenWidth = 0
        var density = 1f
        composeRule.activityRule.scenario.onActivity { activity ->
            viewWidth = webView.width
            screenWidth = activity.resources.displayMetrics.widthPixels
            density = activity.resources.displayMetrics.density
        }
        val insetPx = (TextArrowInsetPolicy.textInsetDp() * density).toInt()
        assertTrue(
            "inset host: WebView width $viewWidth must be the screen width $screenWidth " +
                "minus both arrow bands (${2 * insetPx}px), within tolerance",
            viewWidth in (screenWidth - 2 * insetPx - 4)..(screenWidth - 2 * insetPx + 4)
        )
        // The page still renders inside the narrowed viewport.
        assertTrue(
            "inset host: page content must render",
            eval("document.body ? document.body.innerText : ''").contains("Vc218LinkText")
        )
        // Item D still works inside the inset container.
        setClipboard(SENTINEL)
        realLongPress("#link")
        assertEquals(
            "inset host: anchor long-press must still copy the link URL",
            LINK_URL, clipboardText()
        )
    }

    private companion object {
        const val PAGE_TITLE = "Vc218 Link Copy"
        const val LINK_URL = "https://example.com/vc218-link-target"
        const val SENTINEL = "vc218-sentinel-clip"
        val PAGE = """
            <!DOCTYPE html>
            <html>
            <head><title>$PAGE_TITLE</title></head>
            <body>
              <p id="plain">PlainTextMarker alpha bravo charlie delta echo foxtrot golf hotel</p>
              <p><a id="link" href="$LINK_URL">Vc218LinkText</a></p>
              <p><a id="frag" href="#plain">FragmentJumpText</a></p>
            </body>
            </html>
        """.trimIndent()
    }
}
