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

    @Test
    fun `plain text renders through a selectable Text with link annotations, never ClickableText`() {
        assertFalse(linkedText.contains("ClickableText("))
        assertTrue(linkedText.contains("LinkAnnotation.Clickable"))
        assertTrue(linkedText.contains("Text("))
    }

    @Test
    fun `markdown lines render through a selectable Text with link annotations, never ClickableText`() {
        assertFalse(markdownText.contains("ClickableText("))
        assertTrue(markdownText.contains("LinkAnnotation.Clickable"))
    }

    @Test
    fun `large text wraps each chunk in its own SelectionContainer`() {
        assertTrue(largeTextPreview.contains("SelectionContainer"))
        // The container must be inside the lazy items block (per chunk),
        // not one container around the whole LazyColumn.
        val itemsIndex = largeTextPreview.indexOf("items(ready)")
        val containerIndex = largeTextPreview.indexOf("SelectionContainer", itemsIndex)
        assertTrue("SelectionContainer must appear inside the items block", containerIndex > itemsIndex)
    }

    @Test
    fun `both small-document routes (files and in-archive) wrap a SelectionContainer`() {
        // Files route + archive overlay route = at least two containers
        // in PreviewScreen (the large routes delegate to LargeTextPreview).
        val count = previewScreen.split("SelectionContainer").size - 1
        assertTrue("expected >= 2 SelectionContainer uses in PreviewScreen, found $count", count >= 2)
    }
}
