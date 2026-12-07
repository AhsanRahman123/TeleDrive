package com.drdisagree.teledrive.core.files

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc214 (item 1) — pins for the pure link model behind the TXT/MD
 * viewers' new link mechanism (styled spans + observe-only tap).
 * The ranges MUST reproduce the vc212 LinkAnnotation walk exactly:
 * same pattern, same trailing-punctuation trim, same normalization —
 * a tap must open byte-identically what the annotation listener
 * opened, and a long-press must be able to select/copy the same text.
 */
class TextLinksTest {

    @Test
    fun noLinksYieldsNoRanges() {
        assertTrue(textLinkRanges("just plain text, nothing else").isEmpty())
        assertTrue(textLinkRanges("").isEmpty())
    }

    @Test
    fun allLinkTextIsOneRangeCoveringTheWholeLink() {
        val text = "https://example.com/alpha"
        val ranges = textLinkRanges(text)
        assertEquals(1, ranges.size)
        assertEquals(TextLinkRange(0, text.length, "https://example.com/alpha"), ranges[0])
    }

    @Test
    fun wwwLinkIsNormalizedWithHttps() {
        val ranges = textLinkRanges("see www.example.com/page now")
        assertEquals(1, ranges.size)
        assertEquals("https://www.example.com/page", ranges[0].url)
        assertEquals(4, ranges[0].start)
        assertEquals(4 + "www.example.com/page".length, ranges[0].end)
    }

    @Test
    fun trailingPunctuationIsTrimmedFromTheRangeButStaysInTheText() {
        val text = "go to https://example.com/a, then rest"
        val ranges = textLinkRanges(text)
        assertEquals(1, ranges.size)
        assertEquals("https://example.com/a", ranges[0].url)
        // The range ends BEFORE the comma: the comma is plain text.
        assertEquals(',', text[ranges[0].end])
        assertEquals("https://example.com/a", text.substring(ranges[0].start, ranges[0].end))
    }

    @Test
    fun multipleLinksKeepDocumentOrderAndOffsets() {
        val text = "https://a.example/1 and www.b.example/2 end"
        val ranges = textLinkRanges(text)
        assertEquals(2, ranges.size)
        assertEquals("https://a.example/1", ranges[0].url)
        assertEquals(0, ranges[0].start)
        assertEquals("https://www.b.example/2", ranges[1].url)
        assertEquals(text.indexOf("www.b.example/2"), ranges[1].start)
    }

    @Test
    fun urlAtResolvesInsideAndRejectsBoundaries() {
        val ranges = textLinkRanges("x https://example.com/alpha y")
        val link = ranges.single()
        assertEquals(link.url, textLinkUrlAt(ranges, link.start))
        assertEquals(link.url, textLinkUrlAt(ranges, link.end - 1))
        // End is exclusive: the offset at end is the plain char after.
        assertNull(textLinkUrlAt(ranges, link.end))
        assertNull(textLinkUrlAt(ranges, link.start - 1))
        assertNull(textLinkUrlAt(ranges, 0))
        assertNull(textLinkUrlAt(emptyList(), 3))
    }

    @Test
    fun linkPolicyPinsTheVc214Mechanism() {
        assertTrue(LinkTextPolicy.LINKS_ARE_STYLED_SPANS)
        assertTrue(LinkTextPolicy.LINK_TAP_OBSERVE_ONLY)
        assertTrue(LinkTextPolicy.SELECTION_OWNS_LONG_PRESS)
        assertEquals(false, LinkTextPolicy.LINKS_ARE_LINK_ANNOTATIONS)
    }

    @Test
    fun toolbarPolicyPinsDeterministicMenu() {
        assertTrue(TextToolbarPolicy.APP_PROVIDED)
        assertTrue(TextToolbarPolicy.MENU_REBUILT_ON_CREATE_AND_PREPARE)
        assertTrue(TextToolbarPolicy.COPY_WHENEVER_CALLBACK_PRESENT)
    }

    @Test
    fun arrowInsetBandIsCirclePlusEdgeGap() {
        assertEquals(40, TextArrowInsetPolicy.ARROW_CIRCLE_DP)
        assertEquals(8, TextArrowInsetPolicy.ARROW_EDGE_GAP_DP)
        assertEquals(48, TextArrowInsetPolicy.ARROW_BAND_DP)
    }

    @Test
    fun textInsetIsBandPlusSmallBreathingMarginOnly() {
        // vc218: textInsetDp() is the TOTAL per-side inset from the
        // screen edge — the arrow band plus a small breathing margin,
        // NOT the band plus a full space.lg (16dp): vc214's call site
        // added space.lg on top of the old 48 and produced the 64dp
        // "banana" column Pranto rejected in vc217.
        assertEquals(4, TextArrowInsetPolicy.BREATHING_MARGIN_DP)
        assertEquals(52, TextArrowInsetPolicy.textInsetDp())
        assertEquals(
            TextArrowInsetPolicy.ARROW_BAND_DP + TextArrowInsetPolicy.BREATHING_MARGIN_DP,
            TextArrowInsetPolicy.textInsetDp()
        )
        // Clears the arrow band (text never runs under a circle)…
        assertTrue(TextArrowInsetPolicy.textInsetDp() > TextArrowInsetPolicy.ARROW_BAND_DP)
        // …by less than a full space.lg, so the column stays wide.
        assertTrue(TextArrowInsetPolicy.textInsetDp() < TextArrowInsetPolicy.ARROW_BAND_DP + 16)
    }
}
