package com.drdisagree.teledrive.presentation.preview

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.SystemClock
import android.util.Log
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
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.drdisagree.teledrive.core.files.archiveTextReadLimitBytes
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.FixMethodOrder
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters

/**
 * vc214 — INSTRUMENTATION (device/emulator only): the 16 MB-class
 * in-archive HTML that opens BLANK on Pranto's phone, and the anchor
 * long-press selection fix, on the REAL field file.
 *
 * The asset `html-repro/bookmarks_full.html` is Pranto's real
 * `bookmarks.html` from inside NAVELLA.zip (17,507,361 bytes unpacked,
 * 3,467,797 packed, CRC32-verified at fetch; see PROVENANCE.md): a
 * Netscape bookmark export with 18,675 anchors and no scripts. On his
 * phone (vc213 field report) it opens in the archive host as a
 * completely white page — chrome present, no crash, content never
 * appears — while small in-archive HTMLs work and the same file class
 * works outside the zip.
 *
 * Root cause (code-traced, see report 116b): both routes feed the
 * identical HtmlPreview/`loadDataWithBaseURL` call; the ONLY producer
 * difference for this file was the read budget — the standalone HTML
 * route caps at 10 MiB (PreviewContentResolver.HTML_PREVIEW_LIMIT,
 * phone-verified working), the in-archive producer read at the generic
 * 32 MiB text budget and handed the WebView the whole 17.5 MB string,
 * which his WebView build commits as a silent blank page. The vc214
 * fix reads an in-archive HTML entry at the standalone budget
 * ([archiveTextReadLimitBytes], HtmlArchiveLoadPolicy).
 *
 * Test a_ is the ACCEPTANCE leg: it reproduces the production
 * in-archive producer exactly (budgeted read of the real bytes,
 * truncated flag set) and drives the result through the production
 * archive host shape (vc212 gate: HTML composed directly, keyed by
 * entry), asserting NON-BLANK three ways — DOM title/body text, an
 * anchor count in the thousands, and pixel sampling of the drawn
 * WebView — plus an anchor long-press on this very page producing the
 * link text as a native selection (item 1-HTML), a switch away/back,
 * and the LayoutNode logcat scrape.
 *
 * Test b_ is a CHARACTERIZATION leg (diagnostic, not an acceptance
 * gate): it feeds the FULL 17.5 MB string — the pre-fix producer's
 * output — through the same host and LOGS what this WebView build
 * does with it (title, body text length, non-white pixel fraction).
 * Either outcome is evidence (blank here = the size ceiling reproduces
 * on the CI build; rendered here = the ceiling is specific to the
 * phone's build); the test itself asserts only that the app survives
 * and no LayoutNode crash signature appears.
 *
 * Neither leg runs in the build VM (no emulator); the CI
 * emulator-smoke job runs this class (see
 * .github/workflows/android-preview.yml).
 */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class HtmlPreviewArchiveLargeHtmlTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private val assetBytes: ByteArray by lazy {
        InstrumentationRegistry.getInstrumentation().context.assets
            .open("html-repro/bookmarks_full.html").use { it.readBytes() }
    }

    private var preview by mutableStateOf<ArchiveEntryPreview>(
        ArchiveEntryPreview.Text(name = "other.txt", text = "other entry", entryIndex = 0)
    )

    private fun setUpHost() {
        composeRule.setContent {
            MaterialTheme {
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
        assertTrue("evaluateJavascript timed out: $script", latch.await(15, TimeUnit.SECONDS))
        return result.get()?.removeSurrounding("\"") ?: ""
    }

    /** Polls the DOM body text length until it exceeds [minChars] or the deadline passes; returns the last seen length. */
    private fun awaitBodyText(minChars: Int, timeoutMs: Long): Int {
        val deadline = System.currentTimeMillis() + timeoutMs
        var last = -1
        while (System.currentTimeMillis() < deadline) {
            last = runCatching {
                eval("document.body ? document.body.innerText.length : -1").toIntOrNull() ?: -1
            }.getOrDefault(-1)
            if (last > minChars) return last
            Thread.sleep(500)
        }
        return last
    }

    /** Fraction of sampled pixels of the drawn WebView that are not (near-)white. */
    private fun nonWhitePixelFraction(): Double {
        val webView = findWebView() ?: error("no WebView in the hierarchy")
        var fraction = -1.0
        composeRule.activityRule.scenario.onActivity {
            val width = webView.width.coerceAtLeast(1)
            val height = webView.height.coerceAtLeast(1)
            val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
            webView.draw(Canvas(bitmap))
            var total = 0
            var nonWhite = 0
            var y = 0
            while (y < height) {
                var x = 0
                while (x < width) {
                    val pixel = bitmap.getPixel(x, y)
                    total++
                    val r = android.graphics.Color.red(pixel)
                    val g = android.graphics.Color.green(pixel)
                    val b = android.graphics.Color.blue(pixel)
                    if (r < 240 || g < 240 || b < 240) nonWhite++
                    x += 8
                }
                y += 8
            }
            fraction = if (total == 0) 0.0 else nonWhite.toDouble() / total
            bitmap.recycle()
        }
        return fraction
    }

    /** A real long-press on the first anchor; returns the resulting DOM selection text. */
    private fun longPressFirstAnchor(): String {
        val webView = findWebView() ?: error("no WebView in the hierarchy")
        eval("document.querySelector('a').scrollIntoView({block:'center'}); 'scrolled'")
        Thread.sleep(300)
        val rect = eval(
            "(()=>{const r=document.querySelector('a').getBoundingClientRect();" +
                "return r.left+','+r.top+','+r.width+','+r.height})()"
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
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val downTime = SystemClock.uptimeMillis()
        instrumentation.sendPointerSync(
            MotionEvent.obtain(downTime, downTime, MotionEvent.ACTION_DOWN, x, y, 0)
        )
        Thread.sleep(900)
        instrumentation.sendPointerSync(
            MotionEvent.obtain(downTime, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, x, y, 0)
        )
        Thread.sleep(500)
        composeRule.waitForIdle()
        return eval("window.getSelection() ? window.getSelection().toString() : ''")
    }

    private fun assertNoLayoutNodeCrashInLogcat() {
        val process = Runtime.getRuntime().exec(arrayOf("logcat", "-d", "-t", "3000"))
        val log = process.inputStream.bufferedReader().readText()
        process.waitFor()
        assertFalse(
            "logcat contains the LayoutNode-owner crash signature",
            log.contains("LayoutNode should be attached")
        )
    }

    @Test
    fun a_largeInArchiveHtmlRendersAtProductionBudget() {
        Runtime.getRuntime().exec("logcat -c").waitFor()
        // The field file, byte-pinned (PROVENANCE.md).
        assertEquals(17_507_361, assetBytes.size)

        // The production in-archive producer (PreviewViewModel
        // PREVIEW_TEXT), reproduced exactly: the vc214 budget for an
        // HTML entry, the truncated flag, a UTF-8 decode of the bounded
        // byte read.
        val limit = archiveTextReadLimitBytes(isHtml = true)
        val truncated = assetBytes.size > limit
        assertTrue("the field file must exceed the HTML budget", truncated)
        val text = String(assetBytes.copyOf(limit), Charsets.UTF_8)

        setUpHost()
        preview = ArchiveEntryPreview.Text(
            name = "bookmarks.html",
            text = text,
            entryIndex = 7,
            isHtml = true,
            truncated = truncated
        )
        composeRule.waitForIdle()

        // NON-BLANK, leg 1: DOM — title, a large body text, thousands
        // of anchors (11,044 of the file's 18,675 anchors sit inside
        // the budget).
        val bodyLength = awaitBodyText(minChars = 50_000, timeoutMs = 90_000)
        assertTrue(
            "budgeted in-archive bookmarks.html must render body text, got length $bodyLength",
            bodyLength > 50_000
        )
        assertEquals("Bookmarks", eval("document.title"))
        val anchorCount = eval("document.querySelectorAll('a').length").toIntOrNull() ?: -1
        assertTrue("expected thousands of anchors, got $anchorCount", anchorCount > 5_000)
        assertTrue(
            "an early link text must be present in the rendered body",
            eval("document.body.innerText.includes('ID Card Scanner Pro')") == "true"
        )

        // NON-BLANK, leg 2: pixels — the drawn WebView must not be a
        // white rectangle.
        val fraction = nonWhitePixelFraction()
        Log.i(TAG, "budgeted load: bodyLength=$bodyLength anchors=$anchorCount nonWhite=$fraction")
        assertTrue("drawn WebView must not be blank (non-white fraction $fraction)", fraction > 0.01)

        // Item 1-HTML on this very page: a long-press on an anchor
        // must produce a native selection OF THE LINK TEXT (the whole
        // anchor text via the vc214 listener's DOM selection, or at
        // minimum a word of it on builds whose native path starts
        // selection itself).
        val anchorText = eval("document.querySelector('a').textContent.trim()")
        assertTrue("first anchor must have text", anchorText.isNotBlank())
        val selection = longPressFirstAnchor()
        assertTrue(
            "anchor long-press must select link text (anchor='$anchorText', selection='$selection')",
            selection.isNotBlank() && anchorText.contains(selection.trim()) ||
                selection.contains(anchorText.take(20))
        )

        // Switch away and back — the settled entry must re-render.
        preview = ArchiveEntryPreview.Text(name = "other.txt", text = "other entry", entryIndex = 0)
        composeRule.waitForIdle()
        preview = ArchiveEntryPreview.Text(
            name = "bookmarks.html",
            text = text,
            entryIndex = 7,
            isHtml = true,
            truncated = truncated
        )
        composeRule.waitForIdle()
        assertTrue(
            "re-arrival after switch must render body text again",
            awaitBodyText(minChars = 50_000, timeoutMs = 90_000) > 50_000
        )
        assertNoLayoutNodeCrashInLogcat()
    }

    @Test
    fun b_fullSizeInArchiveHtmlCharacterization() {
        Runtime.getRuntime().exec("logcat -c").waitFor()
        // The PRE-FIX producer's output: the whole 17.5 MB string.
        val fullText = String(assetBytes, Charsets.UTF_8)
        setUpHost()
        preview = ArchiveEntryPreview.Text(
            name = "bookmarks.html",
            text = fullText,
            entryIndex = 9,
            isHtml = true,
            truncated = false
        )
        composeRule.waitForIdle()
        val bodyLength = awaitBodyText(minChars = 50_000, timeoutMs = 90_000)
        val title = runCatching { eval("document.title") }.getOrDefault("<eval failed>")
        val fraction = runCatching { nonWhitePixelFraction() }.getOrDefault(-1.0)
        // Diagnostic only — either outcome is evidence about this
        // WebView build's loadData size ceiling (see the class KDoc).
        Log.i(
            TAG,
            "FULL-SIZE characterization: bodyLength=$bodyLength title='$title' nonWhite=$fraction"
        )
        assertNoLayoutNodeCrashInLogcat()
    }

    private companion object {
        const val TAG = "Vc214LargeHtml"
    }
}
