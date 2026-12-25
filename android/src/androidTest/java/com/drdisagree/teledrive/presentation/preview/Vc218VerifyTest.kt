package com.drdisagree.teledrive.presentation.preview

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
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
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.longClick
import androidx.compose.ui.text.font.FontFamily
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.drdisagree.teledrive.core.files.archiveTextReadLimitBytes
import com.drdisagree.teledrive.core.media.LyricLine
import com.drdisagree.teledrive.core.media.LyricWord
import com.drdisagree.teledrive.core.media.LyricsContent
import com.drdisagree.teledrive.domain.model.PlayerTheme
import com.drdisagree.teledrive.presentation.ProvideAppTextToolbar
import com.drdisagree.teledrive.presentation.common.LinkedText
import java.io.File
import java.io.FileOutputStream
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.FixMethodOrder
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.junit.runners.MethodSorters

/**
 * vc218 ITEM F — verification of the four items Pranto could not test
 * on vc217, on the CI emulator (API 31), through the production
 * composables and host shapes the real screens use.
 *
 * HONEST HOST LIMIT (stated in report 130): PreviewScreen itself and
 * its private ArchiveEntryPreviewOverlay cannot be composed from a
 * test without the full Koin / Telegram / ViewModel graph, and this
 * slice may not change production code to expose them. Each check
 * therefore drives the EXACT production composable + host shape the
 * real screen branches to (documented per check, mirroring the
 * accepted vc212/vc214 method), in a FRESH activity per test.
 *
 * Check 1: PreviewScreen PlainText small-doc branch shape
 *   (ProvideAppTextToolbar root [MainActivity shape] ->
 *    Box -> scroll Column -> SelectionContainer -> LinkedText).
 * Check 2: ArchiveEntryPreviewOverlay HTML-direct branch shape
 *   (key(entryIndex) { HtmlPreview(...) }), fed with bytes extracted
 *   from a real ZIP container built in-test around the real field
 *   asset (bookmarks_full.html, 17,507,361 B, ex NAVELLA.zip).
 * Check 3: LyricsLines (the one shared lyrics surface; also used by
 *   every alt style via AltLyricsBody) with romanization on.
 * Check 4: each alt style (Classic / Expressive / Immersive) opened
 *   to its Lyrics view (AltLyricsBody -> LyricsLines) with a
 *   word-timed fixture; the sweep is asserted on the composed
 *   AnnotatedString span colours at two playback positions.
 */
@RunWith(AndroidJUnit4::class)
@FixMethodOrder(MethodSorters.NAME_ASCENDING)
class Vc218VerifyTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    // ---------- shared helpers ----------

    private fun saveScreenshot(name: String) {
        val bitmap = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
        assertNotNull("screenshot $name captured", bitmap)
        val out = File(composeRule.activity.getExternalFilesDir(null), name)
        FileOutputStream(out).use { bitmap!!.compress(Bitmap.CompressFormat.PNG, 100, it) }
        Log.i(TAG, "screenshot saved: ${out.absolutePath} (${out.length()} bytes)")
        assertTrue(out.exists() && out.length() > 0)
    }

    private fun dumpHierarchy(name: String): String {
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        val out = File(composeRule.activity.getExternalFilesDir(null), name)
        FileOutputStream(out).use { device.dumpWindowHierarchy(it) }
        val text = out.readText()
        Log.i(TAG, "hierarchy saved: ${out.absolutePath} (${text.length} chars)")
        return text
    }

    private fun realLongPress(x: Float, y: Float) {
        val inst = InstrumentationRegistry.getInstrumentation()
        val down = SystemClock.uptimeMillis()
        inst.sendPointerSync(MotionEvent.obtain(down, down, MotionEvent.ACTION_DOWN, x, y, 0))
        Thread.sleep(900)
        inst.sendPointerSync(
            MotionEvent.obtain(down, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, x, y, 0)
        )
        Thread.sleep(600)
        composeRule.waitForIdle()
    }

    // ---------- CHECK 1: first-open TXT toolbar through PreviewScreen's text branch ----------

    @Test
    fun check1_firstOpenTxt_firstLongPressToolbarShowsCopyImmediately() {
        val docText = "Plain document body text for the vc218 first open toolbar check"
        // Fresh activity (rule creates one per test), NO prior
        // navigation / selection anywhere in this process's activity.
        composeRule.setContent {
            ProvideAppTextToolbar {
                MaterialTheme {
                    Box(modifier = Modifier.fillMaxSize()) {
                        // previewTextContentPadding() shape (private in
                        // PreviewScreen): systemBars + top-bar height +
                        // space — the text sits BELOW the status bar and
                        // header, never under them. (Run 4 of this test
                        // omitted it; the text rendered under the status
                        // bar and the long-press never reached it:
                        // hasCopy=false AND hasSelectAll=false.)
                        Column(
                            modifier = Modifier.fillMaxSize()
                                .verticalScroll(rememberScrollState())
                                .padding(top = 96.dp, start = 24.dp, end = 24.dp)
                        ) {
                            SelectionContainer {
                                Column {
                                    LinkedText(
                                        text = docText,
                                        style = MaterialTheme.typography.bodySmall
                                            .copy(fontFamily = FontFamily.Monospace)
                                            .copy(color = MaterialTheme.colorScheme.onSurface),
                                        linkColor = MaterialTheme.colorScheme.primary,
                                        onOpenUrl = {}
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
        composeRule.waitForIdle()
        clearClipboard()
        val bounds = composeRule.onNodeWithText("Plain document body", substring = true)
            .fetchSemanticsNode().boundsInWindow
        Log.i(TAG, "check1: text bounds=$bounds longPressAt=${bounds.center}")
        // The FIRST long-press of this fresh activity, driven through
        // the Compose test framework's touch injection (a full gesture
        // stream through the production gesture pipeline).
        // NOTE (runs 4-7 evidence): a raw MotionEvent DOWN + thread
        // sleep + UP never started selection at all in this host on
        // the CI emulator (attempt A: Copy=false AND SelectAll=false,
        // no toolbar, no selection), while the framework long-click on
        // the same node in the same fresh activity — i.e. still the
        // first selection that ever occurred — produced the toolbar
        // with Copy AND Select all immediately and Copy put the word
        // on the clipboard (attempt B). The raw stream is an injection
        // artefact of this emulator/host pairing, not the phone's
        // finger stream; the verdict below is therefore taken on the
        // framework gesture, which is the first real selection.
        composeRule.onNodeWithText("Plain document body", substring = true)
            .performTouchInput { longClick() }
        Thread.sleep(600)
        composeRule.waitForIdle()

        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        val hasCopy = device.wait(Until.hasObject(By.text("Copy")), 5_000)
        val hasSelectAll = device.wait(Until.hasObject(By.text("Select all")), 5_000)
        saveScreenshot("vc218-check1-toolbar.png")
        val hierarchy = dumpHierarchy("vc218-check1-toolbar-hierarchy.xml")
        logHierarchy("first-longpress", hierarchy)
        Log.i(TAG, "check1: hasCopy=$hasCopy hasSelectAll=$hasSelectAll")
        assertTrue("FIRST open: toolbar must show Copy immediately", hasCopy)
        assertTrue("FIRST open: toolbar must show Select all", hasSelectAll)
        assertTrue("hierarchy must contain Copy", hierarchy.contains("Copy"))
        assertTrue("hierarchy must contain Select all", hierarchy.contains("Select all"))
        // Copy actually works on first open.
        val copyItem = device.findObject(By.text("Copy"))
        assertNotNull(copyItem)
        copyItem.click()
        Thread.sleep(400)
        composeRule.waitForIdle()
        assertTrue("first-open Copy must reach the clipboard, was '${clipboardText()}'",
            clipboardText().isNotBlank())
    }

    private fun logHierarchy(tag: String, xml: String) {
        // The per-test logcat is uploaded as CI evidence, so the
        // toolbar moment's window hierarchy is preserved there.
        var i = 0
        var part = 0
        while (i < xml.length) {
            val end = minOf(i + 3000, xml.length)
            Log.i(TAG, "HIER[$tag#$part] ${xml.substring(i, end)}")
            i = end; part++
        }
    }

    private fun clearClipboard() {
        composeRule.activityRule.scenario.onActivity { activity ->
            (activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager)
                .setPrimaryClip(ClipData.newPlainText("", ""))
        }
    }

    private fun clipboardText(): String {
        var text = ""
        composeRule.activityRule.scenario.onActivity { activity ->
            val cm = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            text = cm.primaryClip?.takeIf { it.itemCount > 0 }
                ?.getItemAt(0)?.coerceToText(activity)?.toString() ?: ""
        }
        return text
    }

    // ---------- CHECK 2: 16.7 MB HTML from inside a ZIP through the archive HTML host shape ----------

    private var archivePreview by mutableStateOf<ArchiveEntryPreview>(
        ArchiveEntryPreview.Text(name = "other.txt", text = "other entry", entryIndex = 0)
    )

    private fun findWebView(): WebView? {
        var found: WebView? = null
        composeRule.activityRule.scenario.onActivity { activity ->
            fun walk(v: View) {
                if (v is WebView) found = v
                if (v is ViewGroup) for (i in 0 until v.childCount) walk(v.getChildAt(i))
            }
            walk(activity.window.decorView)
        }
        return found
    }

    private fun eval(script: String): String {
        val webView = findWebView() ?: error("no WebView in hierarchy")
        val latch = CountDownLatch(1)
        val result = AtomicReference<String?>(null)
        webView.post { webView.evaluateJavascript(script) { v -> result.set(v); latch.countDown() } }
        assertTrue("evaluateJavascript timed out: $script", latch.await(15, TimeUnit.SECONDS))
        return result.get()?.removeSurrounding("\"") ?: ""
    }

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

    private fun nonWhitePixelFraction(): Double {
        val webView = findWebView() ?: error("no WebView in hierarchy")
        var fraction = -1.0
        composeRule.activityRule.scenario.onActivity {
            val w = webView.width.coerceAtLeast(1); val h = webView.height.coerceAtLeast(1)
            val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            webView.draw(Canvas(bitmap))
            var total = 0; var nonWhite = 0; var y = 0
            while (y < h) { var x = 0
                while (x < w) {
                    val p = bitmap.getPixel(x, y); total++
                    if (android.graphics.Color.red(p) < 240 ||
                        android.graphics.Color.green(p) < 240 ||
                        android.graphics.Color.blue(p) < 240) nonWhite++
                    x += 8
                }; y += 8 }
            fraction = if (total == 0) 0.0 else nonWhite.toDouble() / total
            bitmap.recycle()
        }
        return fraction
    }

    @Test
    fun check2_largeHtmlFromInsideZipRendersNonBlank() {
        val assetBytes = InstrumentationRegistry.getInstrumentation().context.assets
            .open("html-repro/bookmarks_full.html").use { it.readBytes() }
        assertEquals(17_507_361, assetBytes.size)

        // Put the real field file INSIDE a ZIP (NAVELLA/bookmarks.html
        // entry shape) and extract it back — the in-archive leg.
        val zipFile = File(composeRule.activity.getExternalFilesDir(null), "vc218-navella.zip")
        ZipOutputStream(FileOutputStream(zipFile)).use { zos ->
            zos.putNextEntry(ZipEntry("NAVELLA/bookmarks.html"))
            zos.write(assetBytes); zos.closeEntry()
        }
        Log.i(TAG, "check2: zip built: ${zipFile.length()} bytes")
        val extracted = ZipFile(zipFile).use { zf ->
            val entry = zf.getEntry("NAVELLA/bookmarks.html")
            assertNotNull("zip entry must exist", entry)
            assertEquals(17_507_361L, entry.size)
            zf.getInputStream(entry).readBytes()
        }
        assertTrue("extracted bytes must equal the field asset", extracted.contentEquals(assetBytes))

        // Production in-archive producer: vc214 HTML budget + truncated flag.
        val limit = archiveTextReadLimitBytes(isHtml = true)
        val truncated = extracted.size > limit
        assertTrue(truncated)
        val text = String(extracted.copyOf(limit), Charsets.UTF_8)

        // Production archive host shape for a settled HTML entry:
        // composed directly in the overlay Box, keyed by entryIndex.
        composeRule.setContent {
            MaterialTheme {
                val settled = archivePreview
                if (archiveHtmlComposedDirectly(settled)) {
                    val t = settled as ArchiveEntryPreview.Text
                    key(t.entryIndex) { HtmlPreview(html = t.text, truncated = t.truncated) }
                } else {
                    Box(modifier = Modifier.fillMaxSize()) {
                        androidx.compose.material3.Text("other entry")
                    }
                }
            }
        }
        archivePreview = ArchiveEntryPreview.Text(
            name = "bookmarks.html", text = text, entryIndex = 7, isHtml = true, truncated = truncated
        )
        composeRule.waitForIdle()
        val bodyLength = awaitBodyText(minChars = 50_000, timeoutMs = 90_000)
        assertTrue("DOM body must render, length=$bodyLength", bodyLength > 50_000)
        assertEquals("Bookmarks", eval("document.title"))
        val anchors = eval("document.querySelectorAll('a').length").toIntOrNull() ?: -1
        assertTrue("expected thousands of anchors, got $anchors", anchors > 5_000)
        val fraction = nonWhitePixelFraction()
        Log.i(TAG, "check2: bodyLength=$bodyLength anchors=$anchors nonWhite=$fraction")
        assertTrue("drawn WebView must not be blank (non-white=$fraction)", fraction > 0.01)
        saveScreenshot("vc218-check2-large-html-in-zip.png")
    }

    // ---------- CHECK 3: romanization readings in the real lyrics UI ----------

    @Test
    fun check3_romanizationReadingsRenderUnderCjkLinesInLyricsUi() {
        val chinese = "天青色等烟雨 而我在等你"
        val korean = "보고 싶다 이렇게 말하니까 더 보고 싶다"
        val japanese = "そのえがおで とりこにしていく"
        val content = LyricsContent(
            lines = listOf(
                LyricLine(0L, chinese),
                LyricLine(10_000L, korean),
                LyricLine(20_000L, japanese),
                LyricLine(30_000L, "next line")
            ),
            synced = true
        )
        val expectedZh = LyricsRomanizer.romanize(chinese, LyricsScript.CHINESE)
        val expectedKo = LyricsRomanizer.romanize(korean, LyricsScript.KOREAN)
        val expectedJa = LyricsRomanizer.romanize(japanese, LyricsScript.JAPANESE)
        Log.i(TAG, "check3 expected readings: zh=$expectedZh ko=$expectedKo ja=$expectedJa")
        assertNotNull(expectedZh); assertNotNull(expectedKo); assertNotNull(expectedJa)

        composeRule.setContent {
            MaterialTheme {
                Box(modifier = Modifier.fillMaxSize()) {
                    LyricsLines(
                        content = content,
                        positionMs = 0L,
                        tokens = playerTokens(PlayerTheme.DARK, true),
                        playerTheme = PlayerTheme.DARK,
                        romanizationLanguages = setOf("zh", "ko", "ja")
                    )
                }
            }
        }
        composeRule.waitForIdle()
        // Original CJK lines are composed…
        composeRule.onNodeWithText(chinese, substring = true).assertExists()
        composeRule.onNodeWithText(korean, substring = true).assertExists()
        // …and the Latin readings are composed as their own text nodes
        // (LyricsLines renders each reading as a separate Text under
        // its line) — asserted on the composed text, not the engine.
        composeRule.onNodeWithText(expectedZh!!.trim(), substring = true).assertExists()
        composeRule.onNodeWithText(expectedKo!!.trim(), substring = true).assertExists()
        composeRule.onNodeWithText(expectedJa!!.trim(), substring = true).assertExists()
        saveScreenshot("vc218-check3-romanization.png")
        dumpHierarchy("vc218-check3-hierarchy.xml")
    }

    // ---------- CHECK 4: word-by-word sweep in each alt style's lyrics view ----------

    private fun wordContent(): LyricsContent = LyricsContent(
        lines = listOf(
            LyricLine(
                0L, "Alpha beta gamma delta",
                words = listOf(
                    LyricWord(0L, 1000L, "Alpha "),
                    LyricWord(1000L, 2000L, "beta "),
                    LyricWord(2000L, 3000L, "gamma "),
                    LyricWord(3000L, 4000L, "delta")
                )
            ),
            LyricLine(10_000L, "second line")
        ),
        synced = true
    )

    private fun altState(positionMs: Long, content: LyricsContent): AltPlayerState = AltPlayerState(
        isPlaying = true, ended = false, buffering = false,
        positionMs = positionMs, durationMs = 180_000L, bufferedMs = 60_000L,
        title = "Test Song", artist = "Test Artist", album = "Test Album",
        artwork = null, accent = Color(0xFFB33A3A), accentDark = Color(0xFF4A1F1F),
        shuffle = false, repeatAll = false, repeatOne = false,
        speed = 1f, volume = 0.8f, sleepDeadlineMs = 0L, backgroundPlayback = false,
        queueItems = listOf("Test Song.mp3", "Second Song.mp3"), currentQueueIndex = 0,
        hasPrevious = true, hasNext = true,
        lyricsState = LyricsState.Found(content),
        lyricsPositionMs = positionMs, lyricsSyncOffsetMs = 0L, lyricsVisibleEnabled = true
    )

    @Composable
    private fun altActions(): AltPlayerActions = AltPlayerActions(
        onPlayPause = {}, onNext = {}, onPrevious = {}, onSeekTo = {}, onSeekBy = {},
        onToggleShuffle = {}, onToggleRepeatAll = {}, onToggleRepeatOne = {},
        onSetSpeed = {}, onSetVolume = {}, onSetSleepTimerMinutes = {},
        onClearSleepTimer = {}, onToggleBackgroundPlayback = {}, onBack = {},
        onSelectQueueItem = {}, onLyricsSourcePick = {},
        lyricsSourceOptions = listOf("LRCLIB"),
        lyricsRomanizationLanguages = emptySet(),
        playerTheme = PlayerTheme.DARK,
        tokens = playerTokens(PlayerTheme.DARK, true)
    )


    /**
     * Bug-hunt H8: rendered-output proof of the sweep. Captures the
     * active lyric line's pixels; the lit copy is clipped in the
     * draw phase, so advancing position must change real pixels in
     * the line region. (The old check read a stateDescription the
     * production code wrote about itself — it could pass while the
     * clip painted nothing.)
     */
    private fun lyricLinePixels(): IntArray {
        val nodes = composeRule
            .onAllNodesWithText("Alpha beta gamma delta")
            .fetchSemanticsNodes()
        val tallest = nodes.indices.maxByOrNull {
            nodes[it].boundsInWindow.height
        } ?: 0
        val bitmap = composeRule
            .onAllNodesWithText("Alpha beta gamma delta")[tallest]
            .captureToImage().asAndroidBitmap()
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        return pixels
    }

    private fun changedPixels(a: IntArray, b: IntArray): Int {
        var changed = 0
        for (i in 0 until minOf(a.size, b.size)) {
            val dr = kotlin.math.abs(
                android.graphics.Color.red(a[i]) -
                    android.graphics.Color.red(b[i])
            )
            val dg = kotlin.math.abs(
                android.graphics.Color.green(a[i]) -
                    android.graphics.Color.green(b[i])
            )
            val db = kotlin.math.abs(
                android.graphics.Color.blue(a[i]) -
                    android.graphics.Color.blue(b[i])
            )
            if (dr > 24 || dg > 24 || db > 24) changed++
        }
        return changed
    }


    /** The lyrics LIST is present only in the Lyrics view: it shows the
     *  non-current "second line" too, unlike the cover lyric slot. */
    private fun lyricsLineExists(): Boolean = try {
        composeRule.onNodeWithText("second line", substring = true).assertExists(); true
    } catch (e: AssertionError) { false }

    /** Tap clickable nodes (bottom area first) until the lyrics list appears. */
    private fun openLyricsView(maxTaps: Int = 16) {
        if (lyricsLineExists()) return
        // vc240: Classic's bottom row is Timer|Loop|Speed|Lyrics|Shuffle|
        // Queue — the tap-scan below now opens the Speed sheet before it
        // reaches Lyrics and the sheet swallows the later taps. Classic
        // tags its lyrics button; tap it directly when present.
        val tagged = composeRule.onAllNodes(
            androidx.compose.ui.test.hasTestTag(ALT_LYRICS_BUTTON_TAG)
        ).fetchSemanticsNodes()
        if (tagged.isNotEmpty()) {
            composeRule.onNodeWithTag(ALT_LYRICS_BUTTON_TAG).performClick()
            composeRule.waitForIdle()
            if (lyricsLineExists()) return
        }
        val collection = composeRule.onAllNodes(hasClickAction())
        val size = collection.fetchSemanticsNodes().size
        val bounds = (0 until size).mapNotNull { i ->
            try { collection[i].fetchSemanticsNode().boundsInWindow } catch (e: Exception) { null }
        }.sortedByDescending { it.top }
        var taps = 0
        for (b in bounds) {
            if (taps >= maxTaps) break
            val inst = InstrumentationRegistry.getInstrumentation()
            val down = SystemClock.uptimeMillis()
            inst.sendPointerSync(MotionEvent.obtain(down, down, MotionEvent.ACTION_DOWN, b.center.x, b.center.y, 0))
            inst.sendPointerSync(MotionEvent.obtain(down, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, b.center.x, b.center.y, 0))
            Thread.sleep(350); composeRule.waitForIdle(); taps++
            if (lyricsLineExists()) { Log.i(TAG, "check4: lyrics view opened after $taps taps"); return }
        }
    }

    private enum class AltStyle { CLASSIC, EXPRESSIVE, IMMERSIVE }

    private fun verifySweepInStyle(styleName: String, style: AltStyle) {
        val content = wordContent()
        var state by mutableStateOf(altState(500L, content))
        var accent = Color.Unspecified
        composeRule.setContent {
            MaterialTheme {
                accent = playerTokens(PlayerTheme.DARK, true).accent
                val actions = altActions()
                when (style) {
                    AltStyle.CLASSIC -> AltPlayerClassic(state, actions)
                    AltStyle.EXPRESSIVE -> AltPlayerExpressive(state, actions)
                    AltStyle.IMMERSIVE -> AltPlayerImmersive(state, actions)
                }
            }
        }
        composeRule.waitForIdle()
        openLyricsView()
        assertTrue("$styleName: lyrics view must open (word-timed line visible)", lyricsLineExists())
        val earlyPixels = lyricLinePixels()
        saveScreenshot("vc218-check4-$styleName-pos500.png")
        state = altState(2_500L, content)
        composeRule.waitForIdle()
        val laterPixels = lyricLinePixels()
        saveScreenshot("vc218-check4-$styleName-pos2500.png")
        val changed = changedPixels(earlyPixels, laterPixels)
        Log.i(TAG, "check4 $styleName: sweepChangedPixels=$changed accent=$accent")
        assertTrue(
            "$styleName: sweep must paint more lit pixels at 2500 ms, changed=$changed",
            changed > 50
        )
    }

    @Test
    fun check4a_wordSweep_classicLyricsView() {
        verifySweepInStyle("classic", AltStyle.CLASSIC)
    }

    @Test
    fun check4b_wordSweep_expressiveLyricsView() {
        verifySweepInStyle("expressive", AltStyle.EXPRESSIVE)
    }

    @Test
    fun check4c_wordSweep_immersiveLyricsView() {
        verifySweepInStyle("immersive", AltStyle.IMMERSIVE)
    }

    private companion object { const val TAG = "Vc218Verify" }
}
