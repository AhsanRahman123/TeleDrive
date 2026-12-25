package com.drdisagree.teledrive.presentation.preview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * vc219 (item B) — production-route pin for the REMOVAL of the vc218
 * item-E side-arrow inset from the HTML routes.
 *
 * vc218 applied a 52 dp container inset (TextArrowInsetPolicy padding)
 * to both HTML routes in PreviewScreen — the standalone Files route
 * (PreviewPage's Html branch) and the vc212 archive direct-HTML branch
 * (ArchiveEntryPreviewOverlay). Pranto's vc218 phone test showed the
 * narrowed WebView viewport breaking real pages: link text clipped
 * mid-word at the right edge at 136% zoom, a bookmarks page squeezed
 * into the left ~60% of the screen with a huge white right band and a
 * mid-screen scrollbar, and his exam-HTML cards crushed with body
 * text clipped at the left edge. His order: "make it like before" —
 * the vc217 geometry, where the WebView takes the full width.
 *
 * This replaces vc218's HtmlArrowInsetRouteTest (which pinned the
 * inset's presence). What host tests CAN pin is the call-site shape:
 * neither HTML call site passes a modifier to HtmlPreview any more,
 * and the only remaining TextArrowInsetPolicy use in PreviewScreen is
 * the text routes' padding helper (unchanged since vc214). The
 * instrumented half (pages render unclipped at 87/100/136% textZoom,
 * link identity under long-press) is HtmlLayoutAndLinkIdentityTest in
 * androidTest, run by the CI smoke job.
 */
class HtmlNoArrowInsetRouteTest {

    private fun source(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir")).absoluteFile
        while (dir != null) {
            val candidate = File(dir, relative)
            if (candidate.isFile) return candidate.readText()
            dir = dir.parentFile
        }
        error("source not found walking up from user.dir: $relative")
    }

    private val previewScreen by lazy {
        source("android/src/main/java/com/drdisagree/teledrive/presentation/preview/PreviewScreen.kt")
    }

    private val htmlPreview by lazy {
        source("android/src/main/java/com/drdisagree/teledrive/presentation/preview/HtmlPreview.kt")
    }

    @Test
    fun `neither production HTML route insets HtmlPreview by the arrow band`() {
        assertEquals(
            "the vc218 item-E inset markers must be gone from PreviewScreen",
            0, previewScreen.split("vc218 (item E)").size - 1
        )
        // vc240: the standalone route goes through HtmlHostWithLoading,
        // whose HtmlPreview call still passes no modifier (vc217 width);
        // only the onPageFinished loading seam and the vc265 Find
        // registration seam were added.
        assertTrue(
            "standalone HTML host must call HtmlPreview with no modifier",
            previewScreen.contains(
                "HtmlPreview(\n            html = html,\n            truncated = truncated,\n            textScale = textScale,\n            onPageFinished = { pageFinished = true },\n            findRegistrar = findRegistrar\n        )"
            )
        )
        // The archive direct route keeps its vc217/vc212 shape: the
        // three named arguments and no modifier argument.
        val archiveCall = previewScreen.substringAfter("key(directHtmlEntry.entryIndex) {")
            .substringBefore("HtmlPreview(")
        assertTrue(archiveCall.isNotEmpty())
        val archiveArgs = previewScreen.substringAfter("key(directHtmlEntry.entryIndex) {")
            .substringAfter("HtmlPreview(")
            .substringBefore(")")
        assertTrue(
            "archive HTML route must pass html/truncated/textScale and no modifier, got: $archiveArgs",
            archiveArgs.contains("html = directHtmlEntry.text") &&
                archiveArgs.contains("truncated = directHtmlEntry.truncated") &&
                archiveArgs.contains("textScale = overlayTextScale") &&
                !archiveArgs.contains("modifier")
        )
        // The policy value survives ONLY in the text routes' padding
        // helper — the HTML routes no longer consume it.
        assertEquals(
            "TextArrowInsetPolicy.textInsetDp().dp must remain only in the text padding helper",
            3, previewScreen.split("TextArrowInsetPolicy.textInsetDp().dp").size - 1
        )
    }

    @Test
    fun `the frozen HtmlPreview gains no inset or layout change of its own`() {
        // Item B is a call-site removal in PreviewScreen: the frozen
        // viewer must not grow any arrow-band knowledge.
        assertTrue(
            "HtmlPreview.kt must stay free of TextArrowInsetPolicy",
            !htmlPreview.contains("TextArrowInsetPolicy")
        )
    }
}
