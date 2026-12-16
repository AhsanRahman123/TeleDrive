package com.drdisagree.teledrive.presentation.navigation

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * vc238 slice A item 2: the nav pill is permanent at the bottom and
 * never moves; the mini-player overlays ABOVE it with an 8dp gap.
 * Content inset is dynamic so the last row, selection bar and
 * snackbar scroll/stack clear of both. Nav-hidden screens get the
 * mini-player at inset+12dp and a matching content inset. Desktop
 * (mini never visible) sees exactly the old values.
 */
class BottomStackInsetTest {

    @Test
    fun `nav only keeps the old 88dp inset`() {
        assertEquals(88.dp, bottomStackContentInset(navVisible = true, miniVisible = false))
        assertEquals(BottomBarHeight, bottomStackContentInset(true, false))
    }

    @Test
    fun `nav plus mini adds the 72dp mini stack`() {
        // 88 (nav) + 64 (mini) + 8 (gap) = 160.
        assertEquals(160.dp, bottomStackContentInset(navVisible = true, miniVisible = true))
    }

    @Test
    fun `mini alone on nav-hidden screens insets like the nav`() {
        // 12 margin + 64 mini + 12 clear = 88, same shape as the nav.
        assertEquals(88.dp, bottomStackContentInset(navVisible = false, miniVisible = true))
    }

    @Test
    fun `neither means no inset - desktop and plain screens unchanged`() {
        assertEquals(0.dp, bottomStackContentInset(navVisible = false, miniVisible = false))
    }

    @Test
    fun `mini sits 8dp above the nav pill top`() {
        // Nav pill top is 12 margin + 64 height = 76 above the system
        // inset; mini bottom padding 84 = 76 + 8 gap.
        assertEquals(84.dp, miniPlayerBottomPadding(navVisible = true))
        assertEquals(12.dp + 64.dp + MiniPlayerGap, miniPlayerBottomPadding(true))
    }

    @Test
    fun `mini on nav-hidden screens sits at inset plus 12`() {
        assertEquals(12.dp, miniPlayerBottomPadding(navVisible = false))
    }

    @Test
    fun `mini height and stack constants`() {
        assertEquals(64.dp, MiniPlayerHeight)
        assertEquals(8.dp, MiniPlayerGap)
        assertEquals(72.dp, MiniPlayerStackHeight)
        assertEquals(MiniPlayerHeight + MiniPlayerGap, MiniPlayerStackHeight)
    }

    @Test
    fun `bubble clearance follows presence and lift, not nav inset`() {
        // Checker fail: nav-hidden Transfers inset 0 reserved 0 while
        // the dock top floats 252dp up. Presence-driven now.
        assertEquals(
            256.dp,
            transferBubbleDockClearance(0.dp, bubblePresent = true)
        )
        assertEquals(
            168.dp,
            transferBubbleDockClearance(88.dp, bubblePresent = true)
        )
        assertEquals(
            168.dp,
            transferBubbleDockClearance(
                160.dp, bubblePresent = true, miniVisible = true
            )
        )
        // Nav-hidden + mini: inset 88, bubble lifted 72 more.
        assertEquals(
            240.dp,
            transferBubbleDockClearance(
                88.dp, bubblePresent = true, miniVisible = true
            )
        )
        assertEquals(
            232.dp,
            transferBubbleDockClearance(
                88.dp, bubblePresent = true, selectionLift = 64.dp
            )
        )
        // No bubble: nothing, whatever the inset (desktop rail form).
        assertEquals(
            0.dp,
            transferBubbleDockClearance(0.dp, bubblePresent = false)
        )
        assertEquals(
            0.dp,
            transferBubbleDockClearance(88.dp, bubblePresent = false)
        )
    }
}
