package com.drdisagree.teledrive.presentation.transfers

import com.drdisagree.teledrive.presentation.common.Formatters
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * vc234 (bubble-badge round, merged): the queued-count badge shows the
 * actual number uncapped — never "99+" — and the pill widens to fit it
 * (field screenshot 2026-12-12; Pranto's order the same day). The badge
 * branch shipped without a test; this pins the formatter half of it.
 * The pill layout half (sibling of the circular Surface, TopEnd,
 * wrapContentWidth unbounded) is in TransferWidgetOverlay.TransferBubble.
 */
class TransferBadgeCountTest {

    @Test
    fun `badge shows the actual queued number uncapped`() {
        assertEquals("1", Formatters.badgeCount(1))
        assertEquals("9", Formatters.badgeCount(9))
        assertEquals("57", Formatters.badgeCount(57))
        assertEquals("99", Formatters.badgeCount(99))
        assertEquals("100", Formatters.badgeCount(100))
        assertEquals("107", Formatters.badgeCount(107))
        assertEquals("131", Formatters.badgeCount(131))
        assertEquals("1234", Formatters.badgeCount(1234))
        assertEquals("10000", Formatters.badgeCount(10000))
    }
}
