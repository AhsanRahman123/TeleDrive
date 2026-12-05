package com.drdisagree.teledrive.core.files

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TextPreviewsTest {

    // ---- B6 JSON ----

    @Test
    fun jsonMinifiedIsPrettyPrinted() {
        val out = prettyPrintJson("""{"a":1,"b":[1,2],"c":{"d":true}}""")
        assertTrue(out, out.contains("\n  \"a\": 1"))
        assertTrue(out, out.contains("\"b\": [\n    1,\n    2\n  ]"))
    }

    @Test
    fun jsonInvalidIsIdentity() {
        val raw = "{not json"
        assertEquals(raw, prettyPrintJson(raw))
        assertEquals("", prettyPrintJson(""))
    }

    @Test
    fun jsonTopLevelArrayAndScalar() {
        assertTrue(prettyPrintJson("[1,2]").contains("\n"))
        assertEquals("42", prettyPrintJson("42"))
    }

    // ---- B6 XML ----

    @Test
    fun xmlNestingIndentsAndTextOnlyStaysInline() {
        val out = prettyPrintXml("<root><a>hello</a><b><c>deep</c></b></root>")
        assertEquals(
            "<root>\n  <a>hello</a>\n  <b>\n    <c>deep</c>\n  </b>\n</root>",
            out
        )
    }

    @Test
    fun xmlSelfClosingCommentCdataAndDeclaration() {
        val out = prettyPrintXml(
            """<?xml version="1.0"?><root><!-- note --><empty/><![CDATA[<raw>]]></root>"""
        )
        val lines = out.lines()
        assertEquals("""<?xml version="1.0"?>""", lines[0])
        assertTrue(out, lines.any { it.trim() == "<!-- note -->" })
        assertTrue(out, lines.any { it.trim() == "<empty/>" })
        assertTrue(out, lines.any { it.trim() == "<![CDATA[<raw>]]>" })
    }

    @Test
    fun xmlBrokenIsIdentity() {
        val raw = "<root><unclosed"
        assertEquals(raw, prettyPrintXml(raw))
        assertEquals("plain text", prettyPrintXml("plain text"))
    }

    @Test
    fun formatDispatchOnlyForJsonAndXml() {
        assertTrue(formatPreviewText("""{"a":1}""", "application/json").contains("\n"))
        assertTrue(formatPreviewText("<a><b>x</b></a>", "application/xml").contains("\n  <b>x</b>"))
        assertTrue(formatPreviewText("<a><b>x</b></a>", "image/svg+xml").contains("\n"))
        assertEquals("hello", formatPreviewText("hello", "text/plain"))
        // XHTML is HTML, not XML-pretty-printed.
        assertEquals("<a><b>x</b></a>", formatPreviewText("<a><b>x</b></a>", "application/xhtml+xml"))
    }

    // ---- B7 subtitles ----

    @Test
    fun srtCleaned() {
        val srt = "1\n00:00:01,000 --> 00:00:02,500\nHello <i>world</i>\n\n" +
            "2\n00:00:03,000 --> 00:00:04,000\nSecond line one\nsecond line two\n"
        assertEquals("Hello world\n\nSecond line one\nsecond line two", subtitleToCleanText(srt))
    }

    @Test
    fun vttHeaderNoteAndSettingsDropped() {
        val vtt = "WEBVTT\n\nNOTE this is a note\nspanning lines\n\n" +
            "cue-1\n00:00:01.000 --> 00:00:02.000 align:start position:0%\n<v Alice>Hi</v>\n"
        assertEquals("Hi", subtitleToCleanText(vtt))
    }

    @Test
    fun subtitleMimeAndTextRouting() {
        assertEquals("application/x-subrip", MimeTypes.fromFileName("a/b.SRT"))
        assertEquals("text/vtt", MimeTypes.fromFileName("a/b.vtt"))
        assertTrue(MimeTypes.isSubtitle(MimeTypes.fromFileName("x.srt")))
        assertTrue(MimeTypes.isText(MimeTypes.fromFileName("x.srt")))
        assertTrue(MimeTypes.isText(MimeTypes.fromFileName("x.vtt")))
    }

    // ---- B2 navigation policy ----

    @Test
    fun htmlNavigationRefusedExceptInitialLoad() {
        assertFalse(htmlNavigationAllowed("https://example.com"))
        assertFalse(htmlNavigationAllowed("http://example.com"))
        assertFalse(htmlNavigationAllowed("file:///etc/passwd"))
        assertFalse(htmlNavigationAllowed(null))
        assertTrue(htmlNavigationAllowed("about:blank"))
    }

    // ---- Round 3 A10: same-document fragment taps stay inside the page ----

    @Test
    fun htmlNavigationAllowsSameDocumentFragmentsOnly() {
        // A checklist's table-of-contents tap resolves to about:blank#item-52:
        // it scrolls within the loaded document and must not be refused.
        assertTrue(htmlNavigationAllowed("about:blank#item-52"))
        assertTrue(htmlNavigationAllowed("about:blank#"))
        // Anything that would leave the document is still refused, fragments
        // on foreign origins included.
        assertFalse(htmlNavigationAllowed("https://example.com/page#item-52"))
        assertFalse(htmlNavigationAllowed("about:blanket#item-52"))
        assertFalse(htmlNavigationAllowed("intent://scan#Intent;scheme=zxing;end"))
        assertFalse(htmlNavigationAllowed("tel:+123"))
        assertFalse(htmlNavigationAllowed(""))
    }

    // ---- vc209 item 6a: link routing — real links leave, fragments stay, the rest stays blocked ----

    @Test
    fun htmlLinkRoutingSendsWebMailAndTelLinksExternal() {
        assertEquals(HtmlLinkDecision.EXTERNAL, HtmlLinkRouting.decide("https://example.com/page"))
        assertEquals(HtmlLinkDecision.EXTERNAL, HtmlLinkRouting.decide("http://example.com"))
        assertEquals(HtmlLinkDecision.EXTERNAL, HtmlLinkRouting.decide("mailto:someone@example.com"))
        assertEquals(HtmlLinkDecision.EXTERNAL, HtmlLinkRouting.decide("tel:+123456"))
        // Scheme matching is case-insensitive and trims, like the navigation policy.
        assertEquals(HtmlLinkDecision.EXTERNAL, HtmlLinkRouting.decide("  HTTPS://example.com  "))
        assertEquals(HtmlLinkDecision.EXTERNAL, HtmlLinkRouting.decide("MailTo:someone@example.com"))
    }

    @Test
    fun htmlLinkRoutingKeepsSameDocumentNavigationInternal() {
        assertEquals(HtmlLinkDecision.INTERNAL, HtmlLinkRouting.decide("about:blank"))
        assertEquals(HtmlLinkDecision.INTERNAL, HtmlLinkRouting.decide("about:blank#item-52"))
        assertEquals(HtmlLinkDecision.INTERNAL, HtmlLinkRouting.decide("data:text/html,<p>hi</p>"))
    }

    @Test
    fun htmlLinkRoutingFragmentOnForeignOriginIsExternalNotInternal() {
        // A fragment does not keep a foreign URL inside the document: the
        // navigation leaves the loaded page, so it routes like any web link.
        assertEquals(
            HtmlLinkDecision.EXTERNAL,
            HtmlLinkRouting.decide("https://example.com/page#item-52")
        )
    }

    @Test
    fun htmlLinkRoutingBlocksEverythingElse() {
        assertEquals(HtmlLinkDecision.BLOCKED, HtmlLinkRouting.decide("file:///etc/passwd"))
        assertEquals(HtmlLinkDecision.BLOCKED, HtmlLinkRouting.decide("content://com.example.provider/file"))
        assertEquals(HtmlLinkDecision.BLOCKED, HtmlLinkRouting.decide("intent://scan#Intent;scheme=zxing;end"))
        assertEquals(HtmlLinkDecision.BLOCKED, HtmlLinkRouting.decide("javascript:alert(1)"))
        assertEquals(HtmlLinkDecision.BLOCKED, HtmlLinkRouting.decide("about:blanket#item-52"))
        assertEquals(HtmlLinkDecision.BLOCKED, HtmlLinkRouting.decide(null))
        assertEquals(HtmlLinkDecision.BLOCKED, HtmlLinkRouting.decide(""))
        assertEquals(HtmlLinkDecision.BLOCKED, HtmlLinkRouting.decide("   "))
    }

    @Test
    fun htmlLinkRoutingInternalIsExactlyTheNavigationPolicy() {
        // The INTERNAL set must never drift from htmlNavigationAllowed: the
        // client's onPageStarted defence and the subresource/teardown
        // contracts are all pinned against that one set.
        val samples = listOf(
            "about:blank", "about:blank#x", "data:text/html,hi",
            "https://example.com", "http://example.com", "mailto:a@b.c",
            "tel:+1", "file:///x", "intent://x", "javascript:x", "", "about:blanket"
        )
        for (sample in samples) {
            assertEquals(
                "internal mismatch for $sample",
                htmlNavigationAllowed(sample),
                HtmlLinkRouting.decide(sample) == HtmlLinkDecision.INTERNAL
            )
        }
    }

    // ---- vc209 item 1a: render policy — software layer + bounded renderer recreation ----

    @Test
    fun htmlRenderPolicyBoundsRasterAndRendererRecreation() {
        assertTrue(HtmlRenderPolicy.SOFTWARE_LAYER)
        assertEquals(1, HtmlRenderPolicy.MAX_RENDERER_RECREATIONS)
    }

    // ---- vc209 item 6b: selection contract — long-press reaches the WebView unconsumed ----

    @Test
    fun htmlSelectionPolicyKeepsLongPressUnconsumed() {
        assertTrue(HtmlSelectionPolicy.LONG_CLICKABLE)
        assertFalse(HtmlSelectionPolicy.CONSUMING_LONG_CLICK_LISTENER_INSTALLED)
    }

    // ---- Round 3 A10: subresource policy ----

    @Test
    fun htmlSubresourcesOnlyWhatTheDocumentCarries() {
        assertTrue(htmlSubresourceAllowed("data:image/png;base64,iVBORw0KGgo="))
        assertTrue(htmlSubresourceAllowed("data:text/css;base64,Ym9keXt9"))
        assertTrue(htmlSubresourceAllowed("about:blank"))
        assertFalse(htmlSubresourceAllowed("https://example.com/tracker.png"))
        assertFalse(htmlSubresourceAllowed("http://example.com/style.css"))
        assertFalse(htmlSubresourceAllowed("file:///data/data/com.example/secret"))
        assertFalse(htmlSubresourceAllowed("content://com.example.provider/file"))
        assertFalse(htmlSubresourceAllowed(null))
        assertFalse(htmlSubresourceAllowed(""))
    }

    // ---- Round 3 A10: WebView settings posture ----

    @Test
    fun htmlWebViewPolicyRunsPageScriptsButKeepsEveryRouteOutClosed() {
        // On, so script-rendered / script-driven pages (checklists) render
        // completely and their checkboxes work.
        assertTrue(HtmlWebViewPolicy.JAVA_SCRIPT_ENABLED)
        assertTrue(HtmlWebViewPolicy.DOM_STORAGE_ENABLED)
        // Off/blocked: no route from the page to files, content providers,
        // the network, other windows, or autoplay.
        assertFalse(HtmlWebViewPolicy.ALLOW_FILE_ACCESS)
        assertFalse(HtmlWebViewPolicy.ALLOW_CONTENT_ACCESS)
        assertFalse(HtmlWebViewPolicy.ALLOW_FILE_ACCESS_FROM_FILE_URLS)
        assertFalse(HtmlWebViewPolicy.ALLOW_UNIVERSAL_ACCESS_FROM_FILE_URLS)
        assertTrue(HtmlWebViewPolicy.BLOCK_NETWORK_LOADS)
        assertFalse(HtmlWebViewPolicy.JAVA_SCRIPT_CAN_OPEN_WINDOWS_AUTOMATICALLY)
        assertFalse(HtmlWebViewPolicy.SUPPORT_MULTIPLE_WINDOWS)
        assertTrue(HtmlWebViewPolicy.MEDIA_PLAYBACK_REQUIRES_USER_GESTURE)
    }

    // ---- vc208: HTML button zoom — shared scale → WebView textZoom percent ----

    @Test
    fun textZoomPercentMapsTheScaleLinearly() {
        assertEquals(100, textZoomPercentForScale(1f))
        assertEquals(125, textZoomPercentForScale(1.25f))
        assertEquals(200, textZoomPercentForScale(2f))
        assertEquals(250, textZoomPercentForScale(2.5f))
    }

    @Test
    fun textZoomPercentCoversEveryTxtButtonStepValue() {
        // The exact scales the TXT zoom buttons step through from 1.0
        // (×1.25 per press in, ÷1.25 per press out, clamped 0.7–3.0):
        // HTML must land on the same sizes, in percent.
        assertEquals(70, textZoomPercentForScale(0.7f))
        assertEquals(80, textZoomPercentForScale(0.8f))
        assertEquals(100, textZoomPercentForScale(1f))
        assertEquals(125, textZoomPercentForScale(1.25f))
        assertEquals(156, textZoomPercentForScale(1.5625f))
        assertEquals(195, textZoomPercentForScale(1.953125f))
        assertEquals(244, textZoomPercentForScale(2.4414062f))
        assertEquals(300, textZoomPercentForScale(3f))
    }

    @Test
    fun textZoomPercentClampsAtBothEndsOfTheSharedRange() {
        // The ends are the TXT clamp itself (0.7× / 3.0×): at the bounds the
        // percent is exact, and anything beyond — a stale persisted value —
        // coerces to the same ends instead of escaping the range.
        assertEquals(70, textZoomPercentForScale(0.7f))
        assertEquals(300, textZoomPercentForScale(3f))
        assertEquals(70, textZoomPercentForScale(0.5f))
        assertEquals(70, textZoomPercentForScale(0f))
        assertEquals(300, textZoomPercentForScale(4f))
        assertEquals(300, textZoomPercentForScale(99f))
    }

    @Test
    fun textZoomPercentRoundsToTheNearestPercent() {
        assertEquals(133, textZoomPercentForScale(1.333f))
        assertEquals(86, textZoomPercentForScale(0.864f))
    }

    // ---- vc189 Note 21: quiesce-then-destroy teardown order ----

    @Test
    fun htmlReleaseStepsAreTheExactQuiesceThenDestroySequence() {
        assertEquals(
            listOf(
                HtmlReleaseStep.STOP_LOADING,
                HtmlReleaseStep.LOAD_BLANK,
                HtmlReleaseStep.PAUSE,
                HtmlReleaseStep.DETACH_FROM_PARENT,
                HtmlReleaseStep.SWAP_CLIENT,
                HtmlReleaseStep.CLEAR_DOWNLOAD_LISTENER,
                HtmlReleaseStep.DESTROY
            ),
            HtmlTeardownPolicy.RELEASE_STEPS
        )
    }

    @Test
    fun htmlReleaseQuiescesBeforeTheBareClientIsInstalled() {
        val steps = HtmlTeardownPolicy.RELEASE_STEPS
        // The blank load and the pause must land while the REAL client (the
        // one whose onRenderProcessGone returns true) is still installed:
        // swapping the bare client in first re-opens the vc188 crash window.
        assertTrue(steps.indexOf(HtmlReleaseStep.LOAD_BLANK) < steps.indexOf(HtmlReleaseStep.SWAP_CLIENT))
        assertTrue(steps.indexOf(HtmlReleaseStep.PAUSE) < steps.indexOf(HtmlReleaseStep.SWAP_CLIENT))
        assertTrue(steps.indexOf(HtmlReleaseStep.STOP_LOADING) < steps.indexOf(HtmlReleaseStep.LOAD_BLANK))
    }

    @Test
    fun htmlReleaseDetachesAndSwapsBeforeDestroyWhichIsLastAndUnique() {
        val steps = HtmlTeardownPolicy.RELEASE_STEPS
        assertTrue(steps.indexOf(HtmlReleaseStep.DETACH_FROM_PARENT) < steps.indexOf(HtmlReleaseStep.DESTROY))
        assertTrue(steps.indexOf(HtmlReleaseStep.SWAP_CLIENT) < steps.indexOf(HtmlReleaseStep.DESTROY))
        assertTrue(steps.indexOf(HtmlReleaseStep.CLEAR_DOWNLOAD_LISTENER) < steps.indexOf(HtmlReleaseStep.DESTROY))
        assertEquals(HtmlReleaseStep.DESTROY, steps.last())
        assertEquals("destroy must run exactly once", 1, steps.count { it == HtmlReleaseStep.DESTROY })
        assertEquals("no step may repeat", steps.size, steps.toSet().size)
    }

    @Test
    fun htmlQuiesceUrlIsTheBlankPageTheSubresourcePolicyAlreadyAllows() {
        assertEquals("about:blank", HtmlTeardownPolicy.QUIESCE_URL)
        assertTrue(htmlSubresourceAllowed(HtmlTeardownPolicy.QUIESCE_URL))
        assertTrue(htmlNavigationAllowed(HtmlTeardownPolicy.QUIESCE_URL))
    }

    // ---- vc189 Note 21: ghost-flicker repaint contract ----

    @Test
    fun htmlRepaintPolicyForcesOneCleanRepaintBehindAnOpaqueSurface() {
        assertTrue(HtmlRepaintPolicy.OPAQUE_BACKGROUND)
        assertTrue(HtmlRepaintPolicy.INVALIDATE_ON_PAGE_FINISHED)
    }
}
