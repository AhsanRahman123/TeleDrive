package com.drdisagree.teledrive.presentation.preview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * vc218 (item E) — production-route pin for the HTML side-arrow inset.
 *
 * The overlap itself is Compose layout (not host-testable); what host
 * tests CAN pin is that both production HTML routes in PreviewScreen
 * — the standalone Files route and the vc212 archive direct route —
 * actually hand HtmlPreview the ViewerSideArrows band inset
 * (TextArrowInsetPolicy), the same band the text routes inset by
 * since vc214. Before vc218 neither HTML call site passed a modifier
 * at all, so the WebView took the full width and the ‹ › arrows sat
 * on top of page text at the edges (Pranto's vc217 video).
 *
 * The instrumented half (the WebView really is narrowed, the page
 * still renders, link copy still works inside the inset) is
 * HtmlLinkCopyTest in androidTest, run by the CI smoke job.
 */
class HtmlArrowInsetRouteTest {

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
    fun `both production HTML routes inset HtmlPreview by the arrow band`() {
        // The two vc218 call sites (standalone + archive direct) each
        // pass the band as HtmlPreview's modifier. The text routes'
        // padding helper is a third use of the same policy value.
        val uses = previewScreen.split("TextArrowInsetPolicy.textInsetDp().dp").size - 1
        assertTrue(
            "PreviewScreen must apply the arrow-band inset at the two HTML routes " +
                "plus the text padding helper (>= 3 uses), found $uses",
            uses >= 3
        )
        assertEquals(
            "exactly the two HTML routes carry the vc218 item-E inset",
            2, previewScreen.split("vc218 (item E)").size - 1
        )
    }

    @Test
    fun `the frozen HtmlPreview gains no inset or layout change of its own`() {
        // Item E is a call-site fix in PreviewScreen: the frozen
        // viewer must not grow any arrow-band knowledge.
        assertTrue(
            "HtmlPreview.kt must stay free of TextArrowInsetPolicy",
            !htmlPreview.contains("TextArrowInsetPolicy")
        )
    }
}
