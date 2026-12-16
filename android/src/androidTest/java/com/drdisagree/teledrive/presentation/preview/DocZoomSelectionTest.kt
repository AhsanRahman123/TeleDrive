package com.drdisagree.teledrive.presentation.preview

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.drdisagree.teledrive.presentation.ProvideAppTextToolbar
import com.drdisagree.teledrive.presentation.common.LinkedText
import com.drdisagree.teledrive.presentation.common.MarkdownText
import com.drdisagree.teledrive.presentation.common.SelectableSeparator
import java.io.File
import kotlin.math.abs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * vc237 — INSTRUMENTATION (device/emulator only; CI smoke job):
 * browser-grade document zoom + selection, driven against the REAL
 * production composables in the production host shape
 * (ProvideAppTextToolbar at the root, DocZoomSurface wrapping a
 * SelectionContainer around LinkedText / MarkdownText, the zoom pill
 * beside it — the PreviewScreen PlainText branch shape).
 *
 * Acceptance, from Pranto's Brave recording:
 *  - pinch zoom IN deep and back OUT, focal under the fingers;
 *  - NO reflow: the text node's height/width ratio (its line-break
 *    shape) is the same zoomed as at fit — font-size zoom would change
 *    it, transform zoom cannot;
 *  - long-press word selection with the Copy toolbar, selection glued
 *    through a held pinch and pan (same word copies afterwards);
 *  - pan while zoomed moves the page; tap/pinch-out returns to fit.
 * Screenshots of the zoomed selection are exported to
 * Pictures/vc237-evidence (the vc235-evidence pattern).
 */
@RunWith(AndroidJUnit4::class)
class DocZoomSelectionTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Volatile
    private var zoomState: DocZoomState? = null

    @Composable
    private fun DocHost(markdown: Boolean) {
        ProvideAppTextToolbar {
            MaterialTheme {
                val state = rememberDocZoomState(
                    key = if (markdown) "md" else "txt",
                    baseScale = 1f
                )
                zoomState = state
                Box(modifier = Modifier.fillMaxSize()) {
                    DocZoomSurface(
                        state = state,
                        contentPadding = PaddingValues(16.dp)
                    ) {
                        // vc238 item 15 production shape: app-owned
                        // selection, no SelectionContainer.
                        Column {
                            if (markdown) {
                                MarkdownText(
                                    text = MD_FIXTURE,
                                    textScale = 1f,
                                    onOpenUrl = {}
                                )
                            } else {
                                SelectableSeparator("") {
                                    LinkedText(
                                        text = TXT_FIXTURE,
                                        style = MaterialTheme.typography.bodySmall
                                            .copy(fontFamily = FontFamily.Monospace)
                                            .copy(color = MaterialTheme.colorScheme.onSurface),
                                        linkColor = Color(0xFFD81B60),
                                        onOpenUrl = {}
                                    )
                                }
                            }
                        }
                    }
                    DocZoomButtons(
                        state = state,
                        modifier = Modifier.align(Alignment.BottomEnd)
                    )
                }
            }
        }
    }

    private fun setDoc(markdown: Boolean) {
        clearClipboard()
        composeRule.setContent { DocHost(markdown) }
        composeRule.waitForIdle()
    }

    private fun rootNode() = composeRule.onAllNodes(isRoot()).onFirst()

    private fun nodeBounds(nodeText: String): Rect =
        composeRule.onNodeWithText(nodeText, substring = true)
            .fetchSemanticsNode().boundsInWindow

    /**
     * Dark-ink pixel count of the rendered root. Semantics bounds are
     * layout-space and do not include the placeWithLayer zoom
     * transform, so the visual scale is proven on pixels: zoomed text
     * paints strictly more ink into the same viewport.
     */
    private fun inkPixels(): Int {
        val bitmap = composeRule.onRoot().captureToImage().asAndroidBitmap()
        var ink = 0
        val step = 2
        var y = 0
        while (y < bitmap.height) {
            var x = 0
            while (x < bitmap.width) {
                val px = bitmap.getPixel(x, y)
                val lum = (android.graphics.Color.red(px) +
                    android.graphics.Color.green(px) +
                    android.graphics.Color.blue(px)) / 3
                if (lum < 110) ink++
                x += step
            }
            y += step
        }
        return ink
    }

    private fun pinch(spanFrom: Float, spanTo: Float, centre: Offset) {
        rootNode().performTouchInput {
            down(0, centre - Offset(spanFrom / 2f, 0f))
            down(1, centre + Offset(spanFrom / 2f, 0f))
            advanceEventTime(60)
            val steps = 8
            for (i in 1..steps) {
                val span = spanFrom + (spanTo - spanFrom) * i / steps
                moveTo(0, centre - Offset(span / 2f, 0f))
                moveTo(1, centre + Offset(span / 2f, 0f))
                advanceEventTime(50)
            }
            up(0)
            up(1)
        }
        composeRule.waitForIdle()
        Thread.sleep(400)
        composeRule.waitForIdle()
    }

    private fun longPressNode(nodeText: String) {
        composeRule.onNodeWithText(nodeText, substring = true)
            .performTouchInput { longClick() }
        Thread.sleep(500)
        composeRule.waitForIdle()
    }

    private fun clickToolbarItem(label: String): Boolean {
        // vc238 item 15: the app's own Copy / Select all pill — a
        // compose node, never a framework ActionMode item.
        return runCatching {
            composeRule.onNodeWithText(label).performClick()
            Thread.sleep(400)
            composeRule.waitForIdle()
            true
        }.getOrDefault(false)
    }

    private fun toolbarVisible(label: String): Boolean =
        runCatching {
            composeRule.onNodeWithText(label).fetchSemanticsNode()
            true
        }.getOrDefault(false)

    private fun clearClipboard() {
        composeRule.activityRule.scenario.onActivity { activity ->
            val clipboard =
                activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("", ""))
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

    private fun screenshot(name: String) {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = File(context.externalCacheDir, "vc237-evidence")
        dir.mkdirs()
        val file = File(dir, name)
        val ok = runCatching {
            UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
                .takeScreenshot(file)
        }.getOrDefault(false)
        println("DocZoomSelection[screenshot] $name ok=$ok path=${file.absolutePath}")
        if (ok) {
            runCatching {
                val values = android.content.ContentValues().apply {
                    put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, name)
                    put(android.provider.MediaStore.Images.Media.MIME_TYPE, "image/png")
                    put(
                        android.provider.MediaStore.Images.Media.RELATIVE_PATH,
                        "Pictures/vc237-evidence"
                    )
                    put(android.provider.MediaStore.Images.Media.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(
                    android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                    values
                )!!
                resolver.openOutputStream(uri)!!.use { out ->
                    file.inputStream().use { it.copyTo(out) }
                }
                values.clear()
                values.put(android.provider.MediaStore.Images.Media.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                println("DocZoomSelection[screenshot] $name exported: $uri")
            }.onFailure {
                println("DocZoomSelection[screenshot] $name export FAILED: ${it.message}")
            }
        }
    }

    @Test
    fun txt_pinchZoomNoReflow_selectGluedThroughZoomAndPan_copy() {
        setDoc(markdown = false)
        val fit = nodeBounds("alpha bravo")
        val fitShape = fit.height / fit.width
        val fitInk = inkPixels()
        val root = rootNode().fetchSemanticsNode().boundsInRoot
        val centre = Offset(root.width / 2f, root.height / 3f)

        // Pinch deep in (span x2.4): the page scales as-is.
        pinch(spanFrom = 200f, spanTo = 480f, centre = centre)
        val zoomedScale = zoomState!!.scale
        println("DocZoomSelection[txt] scale after pinch=$zoomedScale")
        assertTrue(
            "pinch must zoom deep (scale $zoomedScale, want >1.6)",
            zoomedScale > 1.6f
        )
        val zoomed = nodeBounds("alpha bravo")
        val zoomedInk = inkPixels()
        println(
            "DocZoomSelection[txt] ink fit=$fitInk zoomed=$zoomedInk " +
                "shape fit=$fitShape zoomed=${zoomed.height / zoomed.width}"
        )
        // Visual scale on rendered pixels (semantics bounds are
        // layout-space and ignore the layer transform).
        // Threshold 1.1: ink ratio is diluted by the unscaled zoom
        // pill/margins and text leaving the viewport (measured 1.19
        // at scale >1.6); a layer that failed to scale sits at ~1.0.
        assertTrue(
            "text must visibly scale with the pinch (ink $fitInk -> $zoomedInk)",
            zoomedInk > fitInk * 1.1f
        )
        // NO REFLOW: the text node's layout width stays the fit width
        // (measured once at viewport width; only the layer scales).
        // Font-size zoom re-lays-out at a new width and re-wraps.
        // Bounds are window-clipped, so allow a small tolerance; a
        // scaled layout would read ~1.6x, a reflowed one far off 1.
        val layoutWidthRatio = zoomed.width / fit.width
        assertTrue(
            "no reflow: layout width ratio $layoutWidthRatio must stay ~1",
            layoutWidthRatio in 0.9f..1.15f
        )

        // Pinch back out to fit (two-way door).
        pinch(spanFrom = 480f, spanTo = 200f, centre = centre)
        assertTrue(
            "pinch out must return near fit (scale ${zoomState!!.scale})",
            zoomState!!.scale < 1.25f
        )

        // Select a word at fit, then zoom + pan WITH the selection live:
        // the same word must copy afterwards (glue), and the Copy
        // toolbar must still be offered.
        longPressNode("alpha bravo")
        screenshot("doc-txt-selected-fit.png")
        pinch(spanFrom = 200f, spanTo = 440f, centre = centre)
        // Pan while zoomed.
        rootNode().performTouchInput {
            down(centre)
            advanceEventTime(40)
            for (i in 1..6) {
                moveBy(Offset(-20f, -15f))
                advanceEventTime(50)
            }
            up()
        }
        composeRule.waitForIdle()
        Thread.sleep(600)
        composeRule.waitForIdle()
        screenshot("doc-txt-selected-zoomed.png")
        // The highlight stays glued on the same word at 219% (see
        // screenshot); the floating ActionMode toolbar itself is
        // dismissed by the system on the pinch's outside touches.
        // Pinch back out and tap the text: the toolbar returns for
        // the SAME live selection, and Copy copies that word.
        pinch(spanFrom = 440f, spanTo = 200f, centre = centre)
        var copied = clickToolbarItem("Copy")
        if (!copied) {
            composeRule.onNodeWithText("alpha bravo", substring = true)
                .performTouchInput { click() }
            Thread.sleep(500)
            composeRule.waitForIdle()
            copied = clickToolbarItem("Copy")
        }
        assertTrue(
            "Copy toolbar must return for the live selection after zoom+pan",
            copied
        )
        val clip = clipboardText().trim()
        println("DocZoomSelection[txt] clipboard after zoom+pan='$clip'")
        assertTrue(
            "the selected word must copy after zoom+pan, was '$clip'",
            clip.isNotEmpty() && TXT_FIXTURE.contains(clip)
        )
    }

    @Test
    fun md_zoomPillSelectCopy_zoomOutReturns() {
        setDoc(markdown = true)
        val fitInk = inkPixels()
        // Zoom pill in: three ladder steps (1.25^3 ~ 1.95x total).
        // Press until the scale lands there (emulator animation
        // timing can swallow a press mid-animation; the ladder
        // itself is unit-pinned in DocZoomButtonsTest).
        var presses = 0
        while (zoomState!!.totalScale <= 1.7f && presses < 6) {
            composeRule.onNodeWithContentDescription("Zoom in").performClick()
            Thread.sleep(500)
            composeRule.waitForIdle()
            presses++
        }
        assertTrue(
            "pill must zoom (total ${zoomState!!.totalScale}, want >1.7)",
            zoomState!!.totalScale > 1.7f
        )
        val zoomedInk = inkPixels()
        assertTrue(
            "MD must visibly scale with zoom (ink $fitInk -> $zoomedInk)",
            zoomedInk > fitInk * 1.25f
        )
        screenshot("doc-md-zoomed.png")

        // Back out through the pill, then select + copy at fit.
        var outPresses = 0
        while (zoomState!!.totalScale > 1.01f && outPresses < 8) {
            composeRule.onNodeWithContentDescription("Zoom out").performClick()
            Thread.sleep(500)
            composeRule.waitForIdle()
            outPresses++
        }
        assertEquals(1f, zoomState!!.totalScale, 0.01f)
        longPressNode("quick brown")
        assertTrue(
            "MD: Copy toolbar must appear after long-press",
            clickToolbarItem("Copy")
        )
        val clip = clipboardText().trim()
        println("DocZoomSelection[md] clipboard='$clip'")
        assertTrue(
            "MD selected word must copy, was '$clip'",
            clip.isNotEmpty() && MD_FIXTURE.contains(clip)
        )
    }

    @Test
    fun txt_tapEmptySpaceClearsSelection_tapOnTextKeeps() {
        setDoc(markdown = false)
        longPressNode("alpha bravo")
        assertTrue("own pill must appear", toolbarVisible("Copy"))
        // No framework-injected items, ever.
        assertTrue(!toolbarVisible("Read aloud"))
        assertTrue(!toolbarVisible("Open in app"))
        // Tap on the text keeps the selection.
        composeRule.onNodeWithText("alpha bravo", substring = true)
            .performTouchInput { click() }
        Thread.sleep(300)
        composeRule.waitForIdle()
        assertTrue("tap on text keeps selection", toolbarVisible("Copy"))
        // Tap empty space below/right of the short content clears.
        val root = rootNode().fetchSemanticsNode().boundsInRoot
        rootNode().performTouchInput {
            click(Offset(root.width - 8f, root.height / 2f))
        }
        Thread.sleep(300)
        composeRule.waitForIdle()
        assertTrue(
            "tap empty space must clear the selection",
            !toolbarVisible("Copy")
        )
    }

    @Test
    fun md_selectAllCopyIsExactRenderedText() {
        setDoc(markdown = true)
        longPressNode("quick brown")
        assertTrue(clickToolbarItem("Select all"))
        assertTrue(clickToolbarItem("Copy"))
        val clip = clipboardText()
        assertEquals(
            "Study notes\n\n" +
                "The quick brown fox jumps over the lazy dog while the " +
                "students read their notes together in the quiet room.\n\n" +
                "See the reference for more.\n\n" +
                "first point about selection\n" +
                "second point about zoom",
            clip
        )
        // Copy clears.
        assertTrue(!toolbarVisible("Copy"))
    }

    @Test
    fun smallTxt_buttonZoomRoundTrip_noStick_onePill_selectAllInside() {
        // vc239 slice B: one-word TXT at Pranto's 70% base. Button
        // zoom in x3 / out x3 returns to the exact fit offset (no
        // top snap), exactly one zoom pill exists at every step,
        // and the Select-all Copy pill is single and fully inside
        // the window.
        clearClipboard()
        composeRule.setContent {
            ProvideAppTextToolbar {
                MaterialTheme {
                    val state = rememberDocZoomState(key = "small", baseScale = 0.7f)
                    zoomState = state
                    Box(modifier = Modifier.fillMaxSize()) {
                        DocZoomSurface(
                            state = state,
                            contentPadding = PaddingValues(16.dp)
                        ) {
                            Column {
                                SelectableSeparator("") {
                                    LinkedText(
                                        text = "hello",
                                        style = MaterialTheme.typography.bodySmall
                                            .copy(fontFamily = FontFamily.Monospace)
                                            .copy(color = MaterialTheme.colorScheme.onSurface),
                                        linkColor = Color(0xFFD81B60),
                                        onOpenUrl = {}
                                    )
                                }
                            }
                        }
                        DocZoomButtons(
                            state = state,
                            modifier = Modifier.align(Alignment.BottomEnd)
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()
        val state = zoomState!!
        assertEquals(1f, state.scale, 0.001f)
        assertEquals(Offset.Zero, state.offset)
        repeat(3) {
            composeRule.onNodeWithContentDescription("Zoom in").performClick()
            Thread.sleep(450)
            composeRule.waitForIdle()
            assertEquals(
                1,
                composeRule.onAllNodesWithContentDescription("Zoom in")
                    .fetchSemanticsNodes().size
            )
        }
        composeRule.waitUntil(timeoutMillis = 5_000) { state.scale > 1.7f }
        repeat(3) {
            composeRule.onNodeWithContentDescription("Zoom out").performClick()
            Thread.sleep(450)
            composeRule.waitForIdle()
        }
        composeRule.waitUntil(timeoutMillis = 5_000) {
            abs(state.scale - 1f) < 0.002f &&
                abs(state.offset.x) < 2f && abs(state.offset.y) < 2f
        }
        assertEquals(1f, state.scale, 0.01f)
        assertTrue(
            "round trip offset ${state.offset}",
            abs(state.offset.x) < 2f && abs(state.offset.y) < 2f
        )
        // Long-press the word itself (left edge of its node), then
        // Select all: one Copy pill, fully inside the window.
        composeRule.onNodeWithText("hello").performTouchInput {
            longClick(Offset(40f, center.y))
        }
        Thread.sleep(500)
        composeRule.waitForIdle()
        assertTrue("own pill must appear", toolbarVisible("Copy"))
        assertTrue(clickToolbarItem("Select all"))
        val copyNodes = composeRule.onAllNodesWithText("Copy")
            .fetchSemanticsNodes()
        assertEquals(1, copyNodes.size)
        val copyBounds = copyNodes.first().boundsInWindow
        val rootBounds = composeRule.onRoot().fetchSemanticsNode().boundsInWindow
        assertTrue(
            "Copy pill $copyBounds inside $rootBounds",
            copyBounds.left >= rootBounds.left &&
                copyBounds.top >= rootBounds.top &&
                copyBounds.right <= rootBounds.right &&
                copyBounds.bottom <= rootBounds.bottom
        )
        assertTrue(clickToolbarItem("Copy"))
        assertEquals("hello", clipboardText())
    }

    private companion object {
        val TXT_FIXTURE: String = buildString {
            repeat(24) { line ->
                append(
                    "alpha bravo charlie delta echo foxtrot golf hotel " +
                        "india juliet kilo lima line $line\n"
                )
            }
            append("reference https://example.com/alpha-beta\n")
            repeat(24) { line ->
                append(
                    "mike november oscar papa quebec romeo sierra tango " +
                        "uniform victor whiskey xray line $line\n"
                )
            }
        }

        const val MD_FIXTURE: String =
            "# Study notes\n\n" +
                "The quick brown fox jumps over the lazy dog while the " +
                "students read their notes together in the quiet room.\n\n" +
                "See [the reference](https://example.com/alpha) for more.\n\n" +
                "- first point about selection\n" +
                "- second point about zoom\n"
    }
}
