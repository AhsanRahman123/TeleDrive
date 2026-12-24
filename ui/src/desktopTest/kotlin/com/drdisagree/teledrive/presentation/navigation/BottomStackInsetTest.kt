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
    fun `nav plus mini adds the 112dp mini stack`() {
        // 88 (nav) + 104 (mini, seek row since vc263) + 8 (gap) = 200.
        assertEquals(200.dp, bottomStackContentInset(navVisible = true, miniVisible = true))
    }

    @Test
    fun `mini alone on nav-hidden screens insets by its own shape`() {
        // 12 margin + 104 mini (vc257) + 12 clear = 128.
        assertEquals(128.dp, bottomStackContentInset(navVisible = false, miniVisible = true))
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
        // vc263: 56 title/transport row + 48 seek row (48dp touch).
        assertEquals(104.dp, MiniPlayerHeight)
        assertEquals(48.dp, MiniPlayerSeekRowHeight)
        assertEquals(8.dp, MiniPlayerGap)
        assertEquals(112.dp, MiniPlayerStackHeight)
        assertEquals(MiniPlayerHeight + MiniPlayerGap, MiniPlayerStackHeight)
    }

    @Test
    fun `widget clearance comes from actual bounds, not a fixed reserve`() {
        // vc263: coordinator publishes the measured clearance;
        // no widget in the bottom zone means zero, and a quiet
        // idle widget reserves only its own height.
        assertEquals(
            0.dp,
            transferBubbleDockClearance(88.dp, bubblePresent = true)
        )
        assertEquals(
            68.dp,
            transferBubbleDockClearance(
                88.dp, bubblePresent = true, actualClearanceDp = 68f
            )
        )
        // No widget present: nothing, whatever was published.
        assertEquals(
            0.dp,
            transferBubbleDockClearance(
                88.dp, bubblePresent = false, actualClearanceDp = 68f
            )
        )
    }
}
