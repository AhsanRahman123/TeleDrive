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
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.drdisagree.teledrive.core.files.htmlAnchorSelectionScript
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * vc219 — INSTRUMENTATION (device/emulator only; CI smoke job):
 * items B and C of the vc219 round, against the REAL production
 * [HtmlPreview] composable in a FULL-WIDTH host (the production
 * geometry after item B removed the vc218 side-arrow inset from both
 * HTML routes in PreviewScreen; the call-site shape itself is pinned
 * by HtmlNoArrowInsetRouteTest, which fails against the vc218 code).
 *
 * ITEM B — NO CLIPPING AT ANY ZOOM. Two fixture pages in the shape of
 * Pranto's field files — a DENSE-LINKS page (a bookmarks export: one
 * link per line, several duplicate hrefs in a row) and a CARD page
 * (his exam HTML: white cards, 17px/1.8 body text) — are rendered at
 * textZoom 87 / 100 / 136% (the pill scales 0.87 / 1.0 / 1.36). At
 * every zoom the test asserts, in the page's own DOM, that nothing
 * overflows horizontally: document scrollWidth must not exceed the
 * layout viewport width, every anchor's rect and both card rects
 * must lie inside the viewport, and the last-line sentinel must be
 * fully inside it. On his phone the vc218 inset produced exactly the
 * opposite (mid-word clipping at the right edge, a page squeezed
 * into the left ~60%, cards clipped at the left edge).
 *
 * ITEM C — LINK IDENTITY. On the dense page, a REAL long-press on a
 * specific link must make THAT link both the copied one (clipboard
 * == its URL) and the highlighted one (the DOM selection's rect
 * overlaps the pressed link's own rect). The pressed link is the
 * MIDDLE of three anchors sharing one duplicate href — the vc214
 * script's first-in-document fallback highlighted the first twin —
 * and the check runs at all three zooms. A second, deterministic
 * leg drives the production [htmlAnchorSelectionScript] with a press
 * point that DISAGREES with the hit href (point on a neighbouring
 * link with a different URL, href of the duplicate set): the vc214
 * script selected the pointed neighbour (highlight != copy); the
 * vc219 script must select the duplicate nearest the point, whose
 * href equals the copied URL.
 *
 * HONEST LIMIT: the CI emulator's WebView build is not Pranto's
 * phone build; the phone's inset layout breakage and hit-test
 * divergence may not reproduce byte-for-byte here. These tests pin
 * the app-side geometry and the selection identity contract on the
 * emulator's build; the phone verdict is still owed.
 */
@RunWith(AndroidJUnit4::class)
class HtmlLayoutAndLinkIdentityTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private var pageShown by mutableStateOf(false)
    private var pageKey by mutableIntStateOf(0)
    private var pageHtml by mutableStateOf("")
    private var pageTitle by mutableStateOf("")
    private var pageScale by mutableFloatStateOf(1f)

    private fun setHost() {
        composeRule.setContent {
            MaterialTheme {
                Box(modifier = Modifier.fillMaxSize()) {
                    if (pageShown) {
                        key(pageKey) {
                            HtmlPreview(html = pageHtml, textScale = pageScale)
                        }
                    } else {
                        Text("placeholder")
                    }
                }
            }
        }
    }

    /** Fresh WebView (key bump) showing [html] at [scale]. */
    private fun showPage(html: String, title: String, scale: Float) {
        pageHtml = html
        pageTitle = title
        pageScale = scale
        pageKey++
        pageShown = true
        composeRule.waitForIdle()
        awaitTitle(title)
        // Same-title transitions (same page, next zoom) cannot be
        // awaited by title: poll until the LIVE view actually carries
        // the target textZoom, so no assertion runs against the
        // previous zoom's layout.
        awaitTextZoom((scale * 100).toInt())
        Thread.sleep(400) // let the page lay out at the target textZoom
        composeRule.waitForIdle()
    }

    private fun awaitTextZoom(percent: Int) {
        val deadline = System.currentTimeMillis() + 20_000
        while (System.currentTimeMillis() < deadline) {
            val webView = findWebView()
            var zoom = -1
            if (webView != null) {
                composeRule.activityRule.scenario.onActivity {
                    zoom = webView.settings.textZoom
                }
            }
            if (zoom == percent) return
            Thread.sleep(100)
        }
        error("WebView textZoom never became $percent")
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

    /** [selection, target, other] rects as left/top/width/height CSS px. */
    private fun selectionAndRects(targetSelector: String, otherSelector: String): List<Double> {
        val raw = eval(
            "(()=>{const s=window.getSelection();" +
                "if(!s||s.rangeCount===0)return 'none';" +
                "const r=s.getRangeAt(0).getBoundingClientRect();" +
                "const t=document.querySelector('$targetSelector').getBoundingClientRect();" +
                "const o=document.querySelector('$otherSelector').getBoundingClientRect();" +
                "return [r.left,r.top,r.width,r.height," +
                "t.left,t.top,t.width,t.height," +
                "o.left,o.top,o.width,o.height].join(',')})()"
        )
        assertTrue("a DOM selection must exist after the long-press", raw != "none")
        return raw.split(",").map { it.toDouble() }
    }

    private fun overlaps(a: List<Double>, b: List<Double>): Boolean =
        a[0] < b[0] + b[2] && a[0] + a[2] > b[0] && a[1] < b[1] + b[3] && a[1] + a[3] > b[1]

    @Test
    fun denseAndCardPages_doNotClipHorizontally_at87_100_136() {
        setHost()
        val failures = mutableListOf<String>()
        for (scale in listOf(0.87f, 1.0f, 1.36f)) {
            val zoom = (scale * 100).toInt()
            showPage(DENSE_PAGE, DENSE_TITLE, scale)
            val dense = eval(
                "(()=>{const iw=window.innerWidth;" +
                    "const sw=Math.max(document.documentElement.scrollWidth," +
                    "document.body?document.body.scrollWidth:0);" +
                    "let worst=0;document.querySelectorAll('a').forEach(a=>{" +
                    "const r=a.getBoundingClientRect();" +
                    "if(r.right>worst)worst=r.right;});" +
                    "const last=document.querySelector('#lastline').getBoundingClientRect();" +
                    "return iw+','+sw+','+worst+','+last.left+','+last.right})()"
            ).split(",").map { it.toDouble() }
            if (dense[1] > dense[0] + 1) {
                failures += "dense @$zoom%: scrollWidth ${dense[1]} > innerWidth ${dense[0]}"
            }
            if (dense[2] > dense[0] + 1) {
                failures += "dense @$zoom%: an anchor's right edge ${dense[2]} exceeds innerWidth ${dense[0]}"
            }
            if (dense[3] < -1 || dense[4] > dense[0] + 1) {
                failures += "dense @$zoom%: last line spans ${dense[3]}..${dense[4]} outside 0..${dense[0]}"
            }

            showPage(CARD_PAGE, CARD_TITLE, scale)
            val card = eval(
                "(()=>{const iw=window.innerWidth;" +
                    "const sw=Math.max(document.documentElement.scrollWidth," +
                    "document.body?document.body.scrollWidth:0);" +
                    "const c=document.querySelector('#card1').getBoundingClientRect();" +
                    "const t=document.querySelector('#cardtext').getBoundingClientRect();" +
                    "return iw+','+sw+','+c.left+','+c.right+','+t.left+','+t.right})()"
            ).split(",").map { it.toDouble() }
            if (card[1] > card[0] + 1) {
                failures += "card @$zoom%: scrollWidth ${card[1]} > innerWidth ${card[0]}"
            }
            if (card[2] < -1 || card[3] > card[0] + 1) {
                failures += "card @$zoom%: card spans ${card[2]}..${card[3]} outside 0..${card[0]} " +
                    "(the vc218 exam-card crush)"
            }
            if (card[4] < card[2] - 1 || card[5] > card[3] + 1) {
                failures += "card @$zoom%: card body text ${card[4]}..${card[5]} escapes the card ${card[2]}..${card[3]}"
            }
        }
        assertTrue(
            "pages must not clip horizontally at any zoom:\n" + failures.joinToString("\n"),
            failures.isEmpty()
        )
    }

    @Test
    fun longPress_middleDuplicateLink_copiesAndHighlightsThatLink_atEveryZoom() {
        setHost()
        for (scale in listOf(0.87f, 1.0f, 1.36f)) {
            val zoom = (scale * 100).toInt()
            showPage(DENSE_PAGE, DENSE_TITLE, scale)

            // The MIDDLE duplicate: clipboard and highlight must both
            // name dupB — not its first twin dupA.
            setClipboard(SENTINEL)
            realLongPress("#dupB")
            assertEquals(
                "@$zoom%: clipboard must hold the pressed link's URL",
                DUP_URL, clipboardText()
            )
            val rects = selectionAndRects("#dupB", "#dupA")
            val selection = rects.subList(0, 4)
            val dupB = rects.subList(4, 8)
            val dupA = rects.subList(8, 12)
            assertTrue(
                "@$zoom%: selection rect $selection must overlap the PRESSED link's rect $dupB",
                overlaps(selection, dupB)
            )
            assertTrue(
                "@$zoom%: selection rect $selection must NOT overlap the first twin's rect $dupA",
                !overlaps(selection, dupA)
            )

            // A unique link further down: same identity contract.
            setClipboard(SENTINEL)
            realLongPress("#uniq")
            assertEquals(
                "@$zoom%: clipboard must hold the unique link's URL",
                UNIQ_URL, clipboardText()
            )
            val uniqRects = selectionAndRects("#uniq", "#dupB")
            assertTrue(
                "@$zoom%: selection must overlap the unique link's own rect",
                overlaps(uniqRects.subList(0, 4), uniqRects.subList(4, 8))
            )
        }
    }

    @Test
    fun selectionScript_pointDisagreeingWithHitHref_stillSelectsTheHitLink() {
        // Deterministic leg for the item-C mechanism: the press point
        // sits on a NEIGHBOUR link whose URL differs from the hit
        // test's href (the value the clipboard receives). The vc214
        // script followed the point and highlighted the neighbour;
        // the vc219 script must highlight a link whose href IS the
        // hit href — the duplicate nearest the point (#dupB, one line
        // below the neighbour; #dupA is four lines above it).
        setHost()
        showPage(DENSE_PAGE, DENSE_TITLE, 1.0f)
        val neighbour = eval(
            "(()=>{const r=document.querySelector('#neighbour').getBoundingClientRect();" +
                "return (r.left+r.width/2)+','+(r.top+r.height/2)})()"
        ).split(",").map { it.toFloat() }
        eval(htmlAnchorSelectionScript(neighbour[0], neighbour[1], DUP_URL))
        val selectedHref = eval(
            "(()=>{const s=window.getSelection();" +
                "if(!s||s.rangeCount===0)return 'none';" +
                "let n=s.getRangeAt(0).commonAncestorContainer;" +
                "if(n.nodeType===3)n=n.parentElement;" +
                "const a=n.closest?n.closest('a'):null;return a?a.href:'none'})()"
        )
        assertEquals(
            "the highlighted link's href must equal the copied (hit-test) href",
            DUP_URL, selectedHref
        )
        val rects = selectionAndRects("#dupB", "#dupA")
        assertTrue(
            "the selection must land on the duplicate nearest the point (#dupB), " +
                "not the first twin (#dupA)",
            overlaps(rects.subList(0, 4), rects.subList(4, 8)) &&
                !overlaps(rects.subList(0, 4), rects.subList(8, 12))
        )
    }

    private companion object {
        const val DENSE_TITLE = "Vc219 Dense Links"
        const val CARD_TITLE = "Vc219 Cards"
        const val DUP_URL = "https://example.com/vc219-dup-target"
        const val UNIQ_URL = "https://example.com/vc219-unique-target"
        const val SENTINEL = "vc219-sentinel-clip"

        // Bookmarks-export shape: one link per line. The duplicate
        // set sits near the top — dupA, three filler lines, the
        // neighbour (different URL), then dupB and dupC — so all three
        // twins are on screen together at every zoom.
        val DENSE_PAGE = """
            <!DOCTYPE html>
            <html>
            <head><title>$DENSE_TITLE</title>
            <meta name="viewport" content="width=device-width, initial-scale=1"></head>
            <body style="margin:8px;font-family:sans-serif;">
              <p style="margin:2px 0"><a id="dupA" href="$DUP_URL">DupLink Alpha first twin</a></p>
              <p style="margin:2px 0"><a href="https://example.com/f1">Filler one link text</a></p>
              <p style="margin:2px 0"><a href="https://example.com/f2">Filler two link text</a></p>
              <p style="margin:2px 0"><a href="https://example.com/f3">Filler three link text</a></p>
              <p style="margin:2px 0"><a id="neighbour" href="https://example.com/neighbour">Neighbour link text</a></p>
              <p style="margin:2px 0"><a id="dupB" href="$DUP_URL">DupLink Bravo second twin</a></p>
              <p style="margin:2px 0"><a id="dupC" href="$DUP_URL">DupLink Charlie third twin</a></p>
              <p style="margin:2px 0"><a id="uniq" href="$UNIQ_URL">UniqueLink delta target</a></p>
              <p style="margin:2px 0"><a href="https://example.com/f4">Filler four link text with several trailing words</a></p>
              <p style="margin:2px 0"><a href="https://example.com/f5">Filler five link text with several trailing words</a></p>
              <p style="margin:2px 0"><a href="https://example.com/f6">Filler six link text with several trailing words</a></p>
              <p style="margin:2px 0"><a href="https://example.com/f7">Filler seven link text with several trailing words</a></p>
              <p id="lastline">ZZLASTLINE final sentinel words that wrap inside the viewport</p>
            </body>
            </html>
        """.trimIndent()

        // Exam-HTML shape: white cards on a cream page, 17px/1.8 text.
        val CARD_PAGE = """
            <!DOCTYPE html>
            <html>
            <head><title>$CARD_TITLE</title>
            <meta name="viewport" content="width=device-width, initial-scale=1">
            <style>
              body{margin:0;background:#F6F4EE;font-family:sans-serif;}
              .card{background:#FFFFFF;border-radius:12px;padding:16px;margin:12px;}
              .card p{font-size:17px;line-height:1.8;margin:0;}
            </style></head>
            <body>
              <div class="card" id="card1"><p id="cardtext">CardBodyMarker alpha bravo
              charlie delta echo foxtrot golf hotel india juliet kilo lima mike november
              oscar papa quebec romeo sierra tango uniform victor whiskey xray yankee zulu
              and several more plain words to wrap across the full card width.</p></div>
              <div class="card" id="card2"><p>SecondCardMarker short body text.</p></div>
            </body>
            </html>
        """.trimIndent()
    }
}
