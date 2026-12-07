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

    // ---- vc210 item 2: render policy — hardware layer restored + bounded renderer recreation ----

    @Test
    fun htmlRenderPolicyUsesHardwareLayerAndBoundsRendererRecreation() {
        // vc209's SOFTWARE_LAYER=true is refuted by the vc209 log: every
        // death is the Compose LayoutNode-owner exception, not GPU raster,
        // and the software layer both failed to prevent the 23:33 crash
        // and caused the reported lag. Hardware is the pinned state.
        assertFalse(HtmlRenderPolicy.SOFTWARE_LAYER)
        assertEquals(1, HtmlRenderPolicy.MAX_RENDERER_RECREATIONS)
    }

    // ---- vc210 item 3: zoom reachability — built-in zoom on, buttons hidden, pill untouched ----

    @Test
    fun htmlZoomPolicyEnablesPinchZoomWithHiddenButtons() {
        assertTrue(HtmlWebViewPolicy.SUPPORT_ZOOM)
        assertTrue(HtmlWebViewPolicy.BUILT_IN_ZOOM_CONTROLS)
        assertFalse(HtmlWebViewPolicy.DISPLAY_ZOOM_CONTROLS)
        // Reachability needs the wide-viewport pair the zoom works over.
        assertTrue(HtmlWebViewPolicy.LOAD_WITH_OVERVIEW_MODE)
        assertTrue(HtmlWebViewPolicy.USE_WIDE_VIEW_PORT)
    }

    // ---- vc210 item 1: interop discipline — deferred callbacks, attached-only update ----

    @Test
    fun htmlInteropPolicyDefersCallbacksAndGuardsUpdate() {
        assertTrue(HtmlInteropPolicy.DEFER_CALLBACK_STATE_CHANGES)
        assertTrue(HtmlInteropPolicy.UPDATE_REQUIRES_ATTACHED_VIEW)
        assertTrue(HtmlInteropPolicy.UPDATE_SKIPS_UNCHANGED_TEXT_ZOOM)
    }

    // ---- vc211: arrival crash — the factory must not write snapshot state ----

    @Test
    fun htmlInteropPolicyFactoryWritesNoSnapshotState() {
        // The retraced vc210 arrival crash is a second relayout forced
        // inside one dispatchDraw by the factory's snapshot write; the
        // loaded-document bookkeeping must live outside the snapshot
        // system so neither the factory write nor the update read can
        // invalidate a layout-phase observation.
        assertFalse(HtmlInteropPolicy.FACTORY_WRITES_SNAPSHOT_STATE)
        assertTrue(HtmlInteropPolicy.LOADED_DOCUMENT_TRACKED_OUTSIDE_SNAPSHOT)
    }

    @Test
    fun htmlLoadedDocumentTrackerStartsNeedingTheFirstLoad() {
        val tracker = HtmlLoadedDocumentTracker()
        assertTrue(tracker.needsLoad("<html>first</html>"))
    }

    @Test
    fun htmlLoadedDocumentTrackerSkipsReloadOfTheSameDocument() {
        val tracker = HtmlLoadedDocumentTracker()
        tracker.markLoaded("<html>checklist</html>")
        assertFalse(tracker.needsLoad("<html>checklist</html>"))
    }

    @Test
    fun htmlLoadedDocumentTrackerLoadsADifferentDocumentInTheSameSlot() {
        // The in-zip pager reuses the slot for the next entry: a new
        // document must load, and after loading it the old one must
        // load again if the user steps back.
        val tracker = HtmlLoadedDocumentTracker()
        tracker.markLoaded("<html>entry-a</html>")
        assertTrue(tracker.needsLoad("<html>entry-b</html>"))
        tracker.markLoaded("<html>entry-b</html>")
        assertFalse(tracker.needsLoad("<html>entry-b</html>"))
        assertTrue(tracker.needsLoad("<html>entry-a</html>"))
    }

    @Test
    fun htmlLoadedDocumentTrackerInstancesAreIndependent() {
        // A recreated WebView (renderer recreation) shares the slot's
        // tracker, but a different page's tracker must never be marked
        // by this page's load.
        val first = HtmlLoadedDocumentTracker()
        val second = HtmlLoadedDocumentTracker()
        first.markLoaded("<html>shared-text</html>")
        assertFalse(first.needsLoad("<html>shared-text</html>"))
        assertTrue(second.needsLoad("<html>shared-text</html>"))
    }

    // ---- vc212: in-archive HTML host — composed directly, never inside the pager ----

    @Test
    fun htmlArchiveHostPolicyComposesHtmlDirectlyNotInPager() {
        // The retraced vc211 in-archive interaction crashes need the
        // pager's stale MeasuredPage.place; the policy removes the
        // pager from the HTML host shape entirely.
        assertFalse(HtmlArchiveHostPolicy.HTML_COMPOSED_INSIDE_PAGER)
        assertTrue(HtmlArchiveHostPolicy.HTML_COMPOSED_DIRECTLY_IN_OVERLAY)
    }

    @Test
    fun archiveHtmlComposedDirectlyOnlyForHtmlTextEntries() {
        assertTrue(archiveHtmlComposedDirectly(isHtmlTextEntry = true))
        assertFalse(archiveHtmlComposedDirectly(isHtmlTextEntry = false))
    }

    // ---- vc214 item 3: in-archive HTML read at the standalone HTML budget ----

    @Test
    fun archiveHtmlReadLimitMatchesStandaloneHtmlBudget() {
        // The standalone route's PreviewContentResolver.HTML_PREVIEW_LIMIT
        // is 10 MiB (ui module; the value is duplicated across modules and
        // pinned here). Pranto's field bookmarks.html is 17,507,361 bytes:
        // above this budget, below the old in-archive text budget — the
        // size class that rendered blank in-archive and works standalone.
        assertEquals(10 * 1024 * 1024, HtmlArchiveLoadPolicy.HTML_READ_LIMIT_BYTES)
        assertEquals(
            HtmlArchiveLoadPolicy.HTML_READ_LIMIT_BYTES,
            archiveTextReadLimitBytes(isHtml = true)
        )
        assertTrue(17_507_361 > archiveTextReadLimitBytes(isHtml = true))
    }

    @Test
    fun archiveNonHtmlTextReadLimitUnchanged() {
        assertEquals(32 * 1024 * 1024, HtmlArchiveLoadPolicy.TEXT_READ_LIMIT_BYTES)
        assertEquals(
            HtmlArchiveLoadPolicy.TEXT_READ_LIMIT_BYTES,
            archiveTextReadLimitBytes(isHtml = false)
        )
    }

    // ---- vc209 item 6b: selection contract — long-press reaches the WebView unconsumed ----

    @Test
    fun htmlSelectionPolicyKeepsLongPressUnconsumed() {
        // vc214: narrowed, not repealed — the view stays long-clickable
        // and the one installed listener consumes NOTHING except anchor
        // hits, so a plain-text long-press still reaches the WebView's
        // native selection start unconsumed (the vc209 contract).
        assertTrue(HtmlSelectionPolicy.LONG_CLICKABLE)
        assertTrue(HtmlSelectionPolicy.LONG_CLICK_LISTENER_INSTALLED)
        assertFalse(HtmlSelectionPolicy.LONG_CLICK_CONSUMES_NON_ANCHOR_PRESSES)
        assertTrue(HtmlSelectionPolicy.ANCHOR_LONG_PRESS_SELECTS_LINK_TEXT)
        // vc218 (item D): the anchor branch also copies the link URL
        // directly — the copy path that does not depend on the
        // ActionMode his phone's WebView build never raises for the
        // programmatic selection.
        assertTrue(HtmlSelectionPolicy.ANCHOR_LONG_PRESS_COPIES_LINK_URL)
    }

    @Test
    fun htmlAnchorSelectionScriptSelectsAnchorContentsAtPressPoint() {
        val script = htmlAnchorSelectionScript(120.5f, 340f, "https://example.org/a?b=1")
        assertTrue(script.contains("document.elementFromPoint(120.5,340.0)"))
        assertTrue(script.contains("el.closest('a')"))
        assertTrue(script.contains("r.selectNodeContents(a)"))
        assertTrue(script.contains("l.href==='https://example.org/a?b=1'"))
        assertTrue(script.contains("window.getSelection()"))
    }

    @Test
    fun htmlAnchorSelectionScriptKeysIdentityToHitHrefAndDisambiguatesDuplicatesByPoint() {
        // vc219 (item C): the hit test's href is the pressed link's
        // identity — the point anchor is accepted only when its href
        // EQUALS it, and duplicate-href candidates are resolved by
        // nearest bounding-rect centre to the press point, never by
        // first-in-document order (the vc214 `.find(...)` fallback
        // highlighted an earlier twin of the pressed link).
        val script = htmlAnchorSelectionScript(120.5f, 340f, "https://example.org/a?b=1")
        assertTrue(script.contains("pa.href==='https://example.org/a?b=1'"))
        assertTrue(script.contains(".filter(l=>l.href==='https://example.org/a?b=1')"))
        assertTrue(script.contains("getBoundingClientRect()"))
        assertTrue(script.contains("if(d<bd){bd=d;a=l;}"))
        assertFalse(script.contains(".find(l=>l.href==="))
    }

    @Test
    fun htmlAnchorSelectionScriptEscapesHrefAndToleratesNull() {
        val script = htmlAnchorSelectionScript(-1f, -1f, "https://x.org/it's\\a")
        assertTrue(script.contains("l.href==='https://x.org/it\\'s\\\\a'"))
        val noHref = htmlAnchorSelectionScript(1f, 2f, null)
        assertTrue(noHref.contains("null===null"))
        assertTrue(noHref.contains("document.elementFromPoint(1.0,2.0)"))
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

    // ---- vc210: start-nothing, remove-nothing teardown order ----

    @Test
    fun htmlReleaseStepsAreTheExactVc210Sequence() {
        assertEquals(
            listOf(
                HtmlReleaseStep.CLEAR_FOCUS,
                HtmlReleaseStep.STOP_LOADING,
                HtmlReleaseStep.PAUSE,
                HtmlReleaseStep.CLEAR_DOWNLOAD_LISTENER,
                HtmlReleaseStep.DESTROY
            ),
            HtmlTeardownPolicy.RELEASE_STEPS
        )
    }

    @Test
    fun htmlReleaseClearsFocusFirstAndDestroysLastAndOnce() {
        val steps = HtmlTeardownPolicy.RELEASE_STEPS
        // The field repro requires interaction (focus): focus is the first
        // thing surrendered, before any stop/pause work.
        assertEquals(HtmlReleaseStep.CLEAR_FOCUS, steps.first())
        assertTrue(steps.indexOf(HtmlReleaseStep.STOP_LOADING) < steps.indexOf(HtmlReleaseStep.PAUSE))
        assertTrue(steps.indexOf(HtmlReleaseStep.CLEAR_DOWNLOAD_LISTENER) < steps.indexOf(HtmlReleaseStep.DESTROY))
        assertEquals(HtmlReleaseStep.DESTROY, steps.last())
        assertEquals("destroy must run exactly once", 1, steps.count { it == HtmlReleaseStep.DESTROY })
        assertEquals("no step may repeat", steps.size, steps.toSet().size)
    }

    @Test
    fun htmlReleaseStartsNoLoadAndRemovesNothing() {
        // The vc189 steps that started a navigation (LOAD_BLANK), rearranged
        // the holder's hierarchy (DETACH_FROM_PARENT) or swapped the client
        // (SWAP_CLIENT) no longer exist in the step vocabulary at all — a
        // regression that re-adds one fails compilation here, not just an
        // assertion, because the enum entries themselves are gone.
        val names = HtmlReleaseStep.entries.map { it.name }
        assertFalse(names.contains("LOAD_BLANK"))
        assertFalse(names.contains("DETACH_FROM_PARENT"))
        assertFalse(names.contains("SWAP_CLIENT"))
    }

    // ---- vc189 Note 21: ghost-flicker repaint contract ----

    @Test
    fun htmlRepaintPolicyForcesOneCleanRepaintBehindAnOpaqueSurface() {
        assertTrue(HtmlRepaintPolicy.OPAQUE_BACKGROUND)
        assertTrue(HtmlRepaintPolicy.INVALIDATE_ON_PAGE_FINISHED)
    }

    // ---- vc212 document text selection ----

    @Test
    fun documentSelectionIsPerChunkOnTheLargePathNeverOneGiantText() {
        assertTrue(DocumentTextSelectionPolicy.SELECTION_PER_CHUNK_CONTAINER)
        assertFalse(DocumentTextSelectionPolicy.SINGLE_GIANT_SELECTABLE_TEXT)
    }

    @Test
    fun documentSelectionSelectAllScopeIsHonestPerPath() {
        assertTrue(DocumentTextSelectionPolicy.SELECT_ALL_SPANS_WHOLE_DOCUMENT_SMALL)
        assertFalse(DocumentTextSelectionPolicy.SELECT_ALL_SPANS_WHOLE_DOCUMENT_LARGE)
        assertTrue(DocumentTextSelectionPolicy.IN_ARCHIVE_SELECTION_SAME_PATH)
    }

    @Test
    fun pdfSelectionCeilingIsApi35ForBuiltinAndBundledPdfiumAtAllLevels() {
        // vc213: the API-35 gate now describes the BUILT-IN engine only;
        // the bundled PDFium engine's FPDFText layer has no API gate.
        assertEquals(35, PdfTextSelectionPolicy.TEXT_CONTENTS_MIN_SDK)
        assertTrue(PdfTextSelectionPolicy.BUNDLED_TEXT_EXTRACTION_LIBRARY)
        assertTrue(PdfTextSelectionPolicy.BUNDLED_TEXT_EXTRACTION_ALL_API_LEVELS)
        assertTrue(PdfTextSelectionPolicy.SELECTION_PER_PAGE)
    }

}
