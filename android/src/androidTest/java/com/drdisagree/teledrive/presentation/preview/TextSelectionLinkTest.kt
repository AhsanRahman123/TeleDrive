package com.drdisagree.teledrive.presentation.preview

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.text.font.FontFamily
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.drdisagree.teledrive.presentation.ProvideAppTextToolbar
import com.drdisagree.teledrive.presentation.common.LinkedText
import com.drdisagree.teledrive.presentation.common.MarkdownText
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import androidx.test.ext.junit.runners.AndroidJUnit4

/**
 * vc214 — INSTRUMENTATION (device/emulator only; CI smoke job):
 * items 1 and 2 of the vc214 text round, driven against the REAL
 * production composables ([LinkedText] / [MarkdownText] — the exact
 * composables both text routes render) under the production host
 * shape (an ancestor [SelectionContainer], the app-provided
 * [ProvideAppTextToolbar] at the root — the MainActivity shape).
 *
 * Field defect being pinned (Pranto's phone, vc212 build): plain text
 * selects and copies, but LINK text never engages selection — the
 * vc212 LinkAnnotation.Clickable installed the foundation text
 * layer's own press detector on the text node, which starved the
 * SelectionContainer's long-press detector on link spans. vc214
 * renders links as styled spans only and opens them through an
 * observe-only tap observer (LinkTapText). These tests pin, per
 * format and route shape:
 *  (a) long-press ON A LINK → selection starts → toolbar Copy →
 *      the link text reaches the clipboard;
 *  (b) TAP on a link → the open callback fires with the normalized
 *      URL (and a tap on plain text fires nothing);
 *  (c) FIRST-OPEN toolbar: in a FRESH activity, with no prior
 *      navigation, the first long-press's toolbar already offers
 *      BOTH Copy and Select all (the vc214 item-2 defect offered
 *      only Select all on first open under the platform toolbar).
 *
 * The in-archive cases use the archive overlay's text-branch shape
 * (SelectionContainer { Column { … } } in a full-size Box — the
 * ArchiveEntryPreviewOverlay composition, mirrored like the vc212
 * archive HTML test mirrors its host; the composables under test are
 * the production ones the overlay renders).
 */
@RunWith(AndroidJUnit4::class)
class TextSelectionLinkTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Volatile
    private var openedUrl: String? = null

    private enum class Doc { TXT_ALL_LINK, TXT_MIXED, MD_ALL_LINK, MD_MIXED, PLAIN }

    @Composable
    private fun TextHost(doc: Doc, archiveShape: Boolean) {
        ProvideAppTextToolbar {
            MaterialTheme {
                Box(modifier = Modifier.fillMaxSize()) {
                    SelectionContainer {
                        Column {
                            val style = MaterialTheme.typography.bodySmall
                                .copy(fontFamily = FontFamily.Monospace)
                                .copy(color = MaterialTheme.colorScheme.onSurface)
                            when (doc) {
                                Doc.TXT_ALL_LINK -> LinkedText(
                                    text = ALL_LINK_URL,
                                    style = style,
                                    linkColor = Color(0xFFD81B60),
                                    onOpenUrl = { openedUrl = it }
                                )
                                Doc.TXT_MIXED -> LinkedText(
                                    text = "top\n$MIXED_LINK_URL\nend",
                                    style = style,
                                    linkColor = Color(0xFFD81B60),
                                    onOpenUrl = { openedUrl = it }
                                )
                                Doc.MD_ALL_LINK -> MarkdownText(
                                    text = "[Alpha]($ALL_LINK_URL)",
                                    onOpenUrl = { openedUrl = it }
                                )
                                Doc.MD_MIXED -> MarkdownText(
                                    text = "top\n\n[alpha beta gamma delta epsilon zeta eta theta]" +
                                        "($ALL_LINK_URL)\n\ndone",
                                    onOpenUrl = { openedUrl = it }
                                )
                                Doc.PLAIN -> LinkedText(
                                    text = "Plain document body text for the first open toolbar check",
                                    style = style,
                                    linkColor = Color(0xFFD81B60),
                                    onOpenUrl = { openedUrl = it }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    private fun setDoc(doc: Doc, archiveShape: Boolean = false) {
        openedUrl = null
        clearClipboard()
        composeRule.setContent { TextHost(doc, archiveShape) }
        composeRule.waitForIdle()
    }

    // ---- pointer helpers ----
    //
    // vc214 integration finding (first CI execution of this class):
    // raw MotionEvent injection (sendPointerSync DOWN, Thread.sleep,
    // UP) NEVER started selection — the hierarchy dump on failure
    // showed no ActionMode window and the text node unselected, for
    // link AND plain fixtures alike. The compose test rule's frame
    // clock does not advance during a instrumentation-thread sleep,
    // so the selection detector's long-press timeout (scheduled
    // against that clock) never elapsed before the UP cancelled the
    // press. performTouchInput dispatches through the test input
    // pipeline, which handles the clock correctly — the supported
    // way to drive Compose gestures. The selection TOOLBAR itself is
    // a real Android ActionMode window, so it is still driven and
    // asserted through UiAutomator below.

    private fun longPressNode(nodeText: String) {
        composeRule.onNodeWithText(nodeText, substring = true)
            .performTouchInput { longClick() }
        composeRule.waitForIdle()
    }

    private fun tapNode(nodeText: String) {
        composeRule.onNodeWithText(nodeText, substring = true)
            .performTouchInput { click() }
        composeRule.waitForIdle()
    }

    /** Tap at (xPx, yFraction × node height) inside the named node —
     *  used to tap a specific LINE of a multi-line text node. */
    private fun tapNodeAt(nodeText: String, xPx: Float, yFraction: Float) {
        val node = composeRule.onNodeWithText(nodeText, substring = true)
        val heightPx = node.fetchSemanticsNode().size.height.toFloat()
        node.performTouchInput { click(Offset(xPx, heightPx * yFraction)) }
        composeRule.waitForIdle()
    }

    private fun clickToolbarItem(label: String): Boolean {
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        val item = device.wait(Until.findObject(By.text(label)), 5_000)
        if (item == null) {
            // vc214 integration diagnostics: the first CI execution of
            // this class found no "Copy" object in ANY test. Dump the
            // live window hierarchy into the failure so the next read
            // shows whether an ActionMode exists at all and under what
            // labels its items render.
            val out = java.io.ByteArrayOutputStream()
            device.dumpWindowHierarchy(out)
            val hierarchy = out.toString("UTF-8")
            throw AssertionError(
                "DIAG no UiObject with text '$label'. Hierarchy (first 6000 chars): " +
                    hierarchy.take(6000)
            )
        }
        item.click()
        Thread.sleep(400)
        composeRule.waitForIdle()
        return true
    }

    private fun toolbarHas(label: String): Boolean {
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        return device.wait(Until.hasObject(By.text(label)), 5_000)
    }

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

    private fun awaitOpenedUrl(): String? {
        val deadline = System.currentTimeMillis() + 5_000
        while (System.currentTimeMillis() < deadline) {
            openedUrl?.let { return it }
            Thread.sleep(100)
        }
        return null
    }

    // ---- (a)+(b) TXT, standalone (Files-route shape) ----

    @Test
    fun allLinkTxt_longPressLinkSelectsAndCopies_tapLinkOpens() {
        setDoc(Doc.TXT_ALL_LINK)
        longPressNode(ALL_LINK_URL)
        assertTrue("toolbar must offer Copy after long-pressing a link", clickToolbarItem("Copy"))
        assertTrue(
            "clipboard must contain link text, was '${clipboardText()}'",
            clipboardText().contains("example")
        )
        // TAP on the link → open callback with the normalized URL.
        tapNode(ALL_LINK_URL)
        assertEquals(ALL_LINK_URL, awaitOpenedUrl())
    }

    @Test
    fun mixedTxt_longPressLinkSelectsAndCopies_tapPlainOpensNothing() {
        setDoc(Doc.TXT_MIXED)
        // The node is the whole document; its centre is the middle
        // (link) line's centre by construction of the fixture.
        longPressNode(MIXED_LINK_URL)
        assertTrue("toolbar must offer Copy after long-pressing the link line", clickToolbarItem("Copy"))
        assertTrue(
            "clipboard must contain link text, was '${clipboardText()}'",
            clipboardText().contains("example")
        )
        // TAP on the plain first line → no open.
        tapNodeAt(MIXED_LINK_URL, 20f, 0.16f)
        Thread.sleep(600)
        assertNull("a tap on plain text must not open a URL", openedUrl)
    }

    // ---- (a)+(b) TXT, in-archive overlay shape ----

    @Test
    fun allLinkTxtInArchive_longPressLinkSelectsAndCopies_tapLinkOpens() {
        setDoc(Doc.TXT_ALL_LINK, archiveShape = true)
        longPressNode(ALL_LINK_URL)
        assertTrue("in-archive: toolbar must offer Copy on a link", clickToolbarItem("Copy"))
        assertTrue(
            "in-archive: clipboard must contain link text, was '${clipboardText()}'",
            clipboardText().contains("example")
        )
        tapNode(ALL_LINK_URL)
        assertEquals(ALL_LINK_URL, awaitOpenedUrl())
    }

    // ---- (a)+(b) MD equivalents ----

    @Test
    fun allLinkMd_longPressLinkSelectsAndCopies_tapLinkOpens() {
        setDoc(Doc.MD_ALL_LINK)
        longPressNode("Alpha")
        assertTrue("MD: toolbar must offer Copy after long-pressing a link", clickToolbarItem("Copy"))
        assertTrue(
            "MD: clipboard must contain the link text, was '${clipboardText()}'",
            clipboardText().contains("Alpha")
        )
        tapNode("Alpha")
        assertEquals(ALL_LINK_URL, awaitOpenedUrl())
    }

    @Test
    fun mixedMd_longPressLinkSelectsAndCopies() {
        setDoc(Doc.MD_MIXED)
        longPressNode("alpha beta gamma")
        assertTrue("MD mixed: toolbar must offer Copy on the link line", clickToolbarItem("Copy"))
        val clip = clipboardText().trim()
        assertTrue(
            "MD mixed: clipboard must hold a word of the link text, was '$clip'",
            clip.isNotEmpty() && "alpha beta gamma delta epsilon zeta eta theta".contains(clip)
        )
    }

    // ---- (c) FIRST-OPEN toolbar ----

    @Test
    fun firstOpen_firstLongPressToolbarOffersCopyAndSelectAll() {
        // Fresh activity (the rule creates one per test), no prior
        // navigation anywhere: the FIRST selection's toolbar must
        // already carry the full menu — the vc214 item-2 defect.
        setDoc(Doc.PLAIN)
        longPressNode("Plain document body")
        assertTrue("first open: toolbar must offer Copy", toolbarHas("Copy"))
        assertTrue("first open: toolbar must offer Select all", toolbarHas("Select all"))
        assertNotNull("first open: the Copy item must be clickable", run {
            val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
            device.findObject(By.text("Copy"))
        })
        assertTrue(clickToolbarItem("Copy"))
        assertTrue("first open: Copy must reach the clipboard", clipboardText().isNotBlank())
    }

    private companion object {
        const val ALL_LINK_URL = "https://example.com/alpha"
        const val MIXED_LINK_URL = "https://example.com/alpha-beta-gamma-delta-epsilon"
    }
}
