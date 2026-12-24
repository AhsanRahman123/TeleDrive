package com.drdisagree.teledrive.presentation.preview

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * vc212 (vc211 Note 3) — production-route pins for TXT/MD selection.
 *
 * The selection behaviour itself is Compose UI (not host-testable);
 * what host tests CAN pin is that the production composables are
 * actually built from selectable primitives — the vc211 defect was
 * precisely that they were not: the text went through `ClickableText`
 * (which never participates in selection) with no `SelectionContainer`
 * anywhere. These pins read the shipped sources and fail if a future
 * edit quietly returns a text surface to a non-selectable primitive.
 * (File lookup walks up from the test working directory, so the test
 * runs from either the module dir or the repo root.)
 */
class TextSelectionRouteTest {

    private fun source(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir")).absoluteFile
        while (dir != null) {
            val candidate = File(dir, relative)
            if (candidate.isFile) return candidate.readText()
            dir = dir.parentFile
        }
        error("source not found walking up from user.dir: $relative")
    }

    private val linkedText by lazy {
        source("ui/src/jvmCommonMain/kotlin/com/drdisagree/teledrive/presentation/common/LinkedText.kt")
    }
    private val markdownText by lazy {
        source("ui/src/jvmCommonMain/kotlin/com/drdisagree/teledrive/presentation/common/MarkdownText.kt")
    }
    private val largeTextPreview by lazy {
        source("android/src/main/java/com/drdisagree/teledrive/presentation/preview/LargeTextPreview.kt")
    }
    private val previewScreen by lazy {
        source("android/src/main/java/com/drdisagree/teledrive/presentation/preview/PreviewScreen.kt")
    }
    private val docSelection by lazy {
        source("android/src/main/java/com/drdisagree/teledrive/presentation/preview/DocSelection.kt")
    }
    private val docZoom by lazy {
        source("android/src/main/java/com/drdisagree/teledrive/presentation/preview/DocZoom.kt")
    }

    @Test
    fun `plain text renders through a selectable Text with link annotations, never ClickableText`() {
        // vc214 SUPERSEDES the mechanism half of this pin (see the
        // vc214 pins below): LinkAnnotation.Clickable is GONE — it
        // starved long-press selection on link spans. The vc212 core
        // (selectable Text, never ClickableText) still holds.
        assertFalse(linkedText.contains("ClickableText("))
        assertTrue(linkedText.contains("Text("))
    }

    @Test
    fun `markdown lines render through a selectable Text with link annotations, never ClickableText`() {
        assertFalse(markdownText.contains("ClickableText("))
    }

    // ---- vc214 (item 1): styled spans + observe-only tap ----

    private val linkTapText by lazy {
        source("ui/src/jvmCommonMain/kotlin/com/drdisagree/teledrive/presentation/common/LinkTapText.kt")
    }
    private val appTextToolbar by lazy {
        source("android/src/main/java/com/drdisagree/teledrive/presentation/AppTextToolbar.kt")
    }
    private val mainActivity by lazy {
        source("android/src/main/java/com/drdisagree/teledrive/presentation/MainActivity.kt")
    }

    @Test
    fun `vc214 no LinkAnnotation remains in the text composables`() {
        // (The name survives in explanatory comments; the API use —
        // a construction call or an import — must not.)
        assertFalse(linkedText.contains("LinkAnnotation.Clickable("))
        assertFalse(markdownText.contains("LinkAnnotation.Clickable("))
        assertFalse(linkedText.contains("import androidx.compose.ui.text.LinkAnnotation"))
        assertFalse(markdownText.contains("import androidx.compose.ui.text.LinkAnnotation"))
        assertFalse(linkedText.contains("withLink"))
        assertFalse(markdownText.contains("withLink"))
    }

    @Test
    fun `vc214 linked and markdown text render through LinkTapText with pure ranges`() {
        assertTrue(linkedText.contains("LinkTapText("))
        assertTrue(linkedText.contains("textLinkRanges"))
        assertTrue(markdownText.contains("LinkTapText("))
        assertTrue(markdownText.contains("TextLinkRange"))
    }

    @Test
    fun `vc214 tap observer never consumes a pointer change`() {
        // The observe-only contract: the observer watches the Initial
        // pass and must contain no consume call anywhere — a single
        // consume would put it back in competition with selection.
        assertTrue(linkTapText.contains("PointerEventPass.Initial"))
        assertFalse(linkTapText.contains(".consume()"))
        assertFalse(linkTapText.contains("consumeAllChanges"))
    }

    // ---- vc214 (item 2): app-provided deterministic TextToolbar ----

    @Test
    fun `vc214 app provides its TextToolbar at the activity root`() {
        assertTrue(mainActivity.contains("ProvideAppTextToolbar"))
        assertTrue(appTextToolbar.contains("TextToolbar"))
        // The determinism contract: menu rebuilt on create AND prepare.
        assertTrue(appTextToolbar.contains("onCreateActionMode"))
        assertTrue(appTextToolbar.contains("onPrepareActionMode"))
        assertTrue(appTextToolbar.contains("rebuildMenu"))
    }

    // ---- vc214 (item 5): text routes inset by the arrow band ----

    @Test
    fun `vc214 text routes use the arrow-inset padding, non-text routes keep the old one`() {
        // vc260: definition + Files sole-URL + Files small + archive
        // overlay small = 4 mentions (large text keeps its own padding).
        val mentions = previewScreen.split("previewDocPagePadding").size - 1
        assertTrue("expected >= 4 previewDocPagePadding mentions, found $mentions", mentions >= 4)
        assertTrue(previewScreen.contains("TextArrowInsetPolicy"))
        // The archive LIST (a non-text route) keeps the plain padding.
        // vc241: it arrives via the listContentPadding parameter whose
        // default is the plain padding (local browser passes its own).
        assertTrue(previewScreen.contains("listContentPadding: PaddingValues = previewContentPadding()"))
        assertTrue(previewScreen.contains("contentPadding = listContentPadding"))
    }

    // ---- vc218: the text inset is the policy total alone, no space.lg on top ----

    @Test
    fun `vc218 text padding uses the arrow inset alone without the old space lg addition`() {
        // vc214's banana: `space.lg + TextArrowInsetPolicy.textInsetDp()`
        // = 64dp per side. vc218: textInsetDp() (52dp = 48 band + 4
        // breathing) IS the whole horizontal inset.
        assertTrue(previewScreen.contains("horizontal = TextArrowInsetPolicy.textInsetDp().dp"))
        assertFalse(previewScreen.contains("space.lg + TextArrowInsetPolicy"))
    }

    // ---- vc238 item 15: app-owned selection replaces the container ----

    @Test
    fun `vc238 large text uses the own selection controller, no SelectionContainer`() {
        assertFalse(largeTextPreview.contains("SelectionContainer {"))
        assertTrue(largeTextPreview.contains("DocSelectionController"))
        assertTrue(largeTextPreview.contains("DocSelectionOverlay"))
        // Select all copies the whole document, not one chunk.
        assertTrue(largeTextPreview.contains("wholeDocumentText"))
    }

    @Test
    fun `vc238 small-document routes use DocZoomSurface own selection`() {
        assertFalse(previewScreen.contains("SelectionContainer {"))
        // Files route + archive overlay route both render through
        // DocZoomSurface, which hosts the selection controller.
        val count = previewScreen.split("DocZoomSurface(").size - 1
        assertTrue("expected >= 2 DocZoomSurface uses, found $count", count >= 2)
        // Text nodes register with the host through LinkTapText.
        assertTrue(linkTapText.contains("rememberSelectableTextNode"))
    }

    @Test
    fun `vc238 tap-empty-clear observes the Final pass so chrome taps never clear`() {
        // Initial-pass tap-clear cannot tell a zoom-pill / Copy-pill
        // tap from an empty-space tap (the click has not consumed
        // anything yet); the Final pass can.
        assertTrue(docSelection.contains("PointerEventPass.Final"))
        assertTrue(docSelection.contains("fun Modifier.docSelectionTapClear"))
        assertTrue(docZoom.contains("docSelectionTapClear(selection)"))
        assertTrue(largeTextPreview.contains("docSelectionTapClear(selection)"))
        // The pill registers its bounds; presses on it are chrome.
        assertTrue(docSelection.contains("controller.pillBounds"))
        assertTrue(docZoom.contains("selection.isOnPill(downPosition)"))
        assertTrue(largeTextPreview.contains("selection.isOnPill(downPosition)"))
    }
}
