package com.drdisagree.teledrive.presentation.transfers

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * vc238 slice E (Pranto screenshot 2026-12-16 03:35, Transfers screen): the
 * 64 dp bubble drew fixed-size count text wider than the circle's inner
 * chord, so CircleShape clipped it ("62 of" / "26 left" cut), the queued
 * badge sat on the ring over the text corner, and the Transfers list had no
 * bottom inset for the floating stack at all. These tests pin the pure
 * geometry the fix renders from: measured text auto-shrinks to the chord at
 * its own height inside the ring, the badge straddles the top-end perimeter
 * clear of every text line, the clamp keeps bubble + badge fully on screen
 * at every edge (portrait and landscape), and the dock clearance the lists
 * reserve actually clears the bubble's default spot.
 *
 * Measured widths below are dp at the app's type scale (labelLarge 12.6 sp
 * bold, labelMedium 10.8 sp bold, labelSmall 9.9 sp, TeleDriveTypography
 * 0.9x) including the direction icon, rounded up — the composable measures
 * the real text with TextMeasurer and feeds the same [TransferBubbleFit]
 * functions, so a wider font only shrinks the scale further.
 */
class TransferBubbleFitTest {

    // Line centre offsets from the bubble centre at base size: single
    // direction = labelLarge line (lineHeight 18 sp) over labelSmall
    // (14.4 sp); both directions = two labelMedium lines (14.4 sp) over a
    // labelSmall percent line. The composable derives offsets from the
    // measured line heights the same way.
    private fun singleLines(mainWidth: Float, subWidth: Float) = listOf(
        TransferBubbleFit.Line(mainWidth, -8.1f),
        TransferBubbleFit.Line(subWidth, 8.1f)
    )

    private fun bothLines(upWidth: Float, downWidth: Float, percentWidth: Float) = listOf(
        TransferBubbleFit.Line(upWidth, -14.4f),
        TransferBubbleFit.Line(downWidth, 0f),
        TransferBubbleFit.Line(percentWidth, 14.4f)
    )

    @Test
    fun `screenshot counts shrink to fit inside the ring instead of clipping`() {
        // The field case: "62 of 88" + arrow icon at labelLarge bold and
        // "26 left - 70%" at labelSmall. At scale 1 both are wider than the
        // chord at their height — that is the clip in the screenshot.
        val lines = singleLines(mainWidth = 68f, subWidth = 62f)
        for (line in lines) {
            assertTrue(
                "precondition: unscaled line must overflow its chord",
                line.measuredWidthDp > TransferBubbleFit.chordWidthDp(line.centerOffsetDp)
            )
        }
        val scale = TransferBubbleFit.fitScale(lines)
        assertTrue(scale < 1f)
        for (line in lines) {
            assertTrue(
                line.measuredWidthDp * scale <=
                    TransferBubbleFit.chordWidthDp(line.centerOffsetDp) + 0.001f
            )
        }
    }

    @Test
    fun `one two three and long digit counts all fit with truthful text`() {
        // Widths grow with digit count; the scale, never the number, gives.
        val cases = listOf(
            singleLines(34f, 40f),   // 1 of 9 / 8 left - 11%
            singleLines(68f, 62f),   // 62 of 88 / 26 left - 70%
            singleLines(84f, 74f),   // 123 of 456 / 333 left - 27%
            singleLines(104f, 88f),  // 1234 of 5678 / 4444 left - 22%
            singleLines(124f, 102f), // 12345 of 67890 / 55555 left - 18%
            bothLines(44f, 44f, 30f),
            bothLines(62f, 58f, 34f),
            bothLines(78f, 74f, 34f),
            bothLines(96f, 92f, 34f)
        )
        for (lines in cases) {
            val scale = TransferBubbleFit.fitScale(lines)
            assertTrue("scale must stay positive", scale > 0f)
            assertTrue("scale never enlarges past the design size", scale <= 1f)
            for (line in lines) {
                assertTrue(
                    "line ${line.measuredWidthDp}dp at scale $scale must fit chord " +
                        "${TransferBubbleFit.chordWidthDp(line.centerOffsetDp)}dp",
                    line.measuredWidthDp * scale <=
                        TransferBubbleFit.chordWidthDp(line.centerOffsetDp) + 0.001f
                )
            }
        }
    }

    @Test
    fun `small counts render at full design size`() {
        assertEquals(1f, TransferBubbleFit.fitScale(singleLines(30f, 34f)), 0.001f)
        assertEquals(1f, TransferBubbleFit.fitScale(emptyList()), 0.001f)
    }

    @Test
    fun `chord narrows away from centre and vanishes outside the ring`() {
        val centre = TransferBubbleFit.chordWidthDp(0f)
        assertTrue(centre > TransferBubbleFit.chordWidthDp(10f))
        assertTrue(TransferBubbleFit.chordWidthDp(10f) > TransferBubbleFit.chordWidthDp(20f))
        assertEquals(0f, TransferBubbleFit.chordWidthDp(40f), 0.001f)
        // Inner diameter minus safety on both sides.
        assertEquals(
            TransferBubbleFit.innerRadiusDp * 2f - TransferBubbleFit.TEXT_SAFETY_DP * 2f,
            centre,
            0.001f
        )
    }

    @Test
    fun `badge clears every text line at one to four digits`() {
        // Badge pill widths: min 20 dp, growing with the label (border incl).
        for (badgeWidth in listOf(20f, 27f, 34f, 41f)) {
            val badge = TransferBubbleFit.badgeRect(badgeWidth)
            // Single-direction and both-directions text columns at base
            // heights; scaled text is only shorter and narrower.
            val textRects = listOf(
                TransferBubbleFit.textLineRect(44f, -8.1f, 16.2f),
                TransferBubbleFit.textLineRect(44f, 8.1f, 14.4f),
                TransferBubbleFit.textLineRect(38f, -14.4f, 14.4f),
                TransferBubbleFit.textLineRect(44f, 0f, 14.4f),
                TransferBubbleFit.textLineRect(34f, 14.4f, 14.4f)
            )
            for (text in textRects) {
                assertFalse(
                    "badge $badge must not intersect text $text",
                    badge.intersects(text)
                )
            }
            // The badge still straddles the circle: its closest corner is
            // inside the outer radius, so it reads attached, not floating.
            val dx = badge.left - TransferBubbleLayout.BUBBLE_SIZE_DP / 2f
            val dy = badge.bottom - TransferBubbleLayout.BUBBLE_SIZE_DP / 2f
            assertTrue(
                "badge must overlap the circle edge",
                dx * dx + dy * dy <
                    (TransferBubbleLayout.BUBBLE_SIZE_DP / 2f) *
                    (TransferBubbleLayout.BUBBLE_SIZE_DP / 2f)
            )
        }
    }

    @Test
    fun `clamp keeps bubble and badge fully on screen at every edge`() {
        // Portrait and landscape windows.
        for ((w, h) in listOf(400f to 800f, 800f to 400f, 360f to 640f, 640f to 360f)) {
            for ((x, y) in listOf(
                -500f to -500f, 10_000f to -500f, -500f to 10_000f, 10_000f to 10_000f
            )) {
                val clamped = TransferBubbleLayout.clampOffset(x, y, w, h)
                val badge = TransferBubbleFit.badgeRect(27f)
                assertTrue(clamped.x >= 0f)
                assertTrue(clamped.y + badge.top >= 0f)
                assertTrue(clamped.x + badge.right <= w + 0.001f)
                assertTrue(clamped.y + TransferBubbleLayout.BUBBLE_SIZE_DP <= h + 0.001f)
            }
        }
    }

    @Test
    fun `drag to each edge and back keeps the free position`() {
        // Reverse path: parking at an edge, then dragging back to the
        // middle, lands exactly where the user put it (vc214 free position,
        // no snap); only the badge overhang is reserved at top/right.
        val start = TransferBubbleLayout.defaultOffset(400f, 800f)
        val topRight = TransferBubbleLayout.movedBy(start, 10_000f, -10_000f, 400f, 800f)
        assertEquals(
            400f - TransferBubbleLayout.BUBBLE_SIZE_DP - TransferBubbleFit.BADGE_OVERHANG_DP,
            topRight.x, 0.001f
        )
        assertEquals(TransferBubbleFit.BADGE_OVERHANG_DP, topRight.y, 0.001f)
        val back = TransferBubbleLayout.movedBy(
            topRight, start.x - topRight.x, start.y - topRight.y, 400f, 800f
        )
        assertEquals(start.x, back.x, 0.001f)
        assertEquals(start.y, back.y, 0.001f)
        // A stored position from before the badge reserve is re-clamped,
        // not reset to the default.
        val stored = TransferBubbleLayout.sanitizePosition(
            BubbleOffset(336f, 0f), 400f, 800f
        )
        assertEquals(topRight.x, stored.x, 0.001f)
        assertEquals(TransferBubbleFit.BADGE_OVERHANG_DP, stored.y, 0.001f)
    }

    @Test
    fun `dock clearance clears the default bubble spot above the bottom bar`() {
        // Overlay stack from the window bottom: bottom-bar inset (88 dp
        // nav pill; slice A grows it with the mini-player) + shell lift
        // margin (100 - 88) + FAB zone (88) + bubble (64). The clearance a
        // list reserves above its bottom-bar inset must cover everything
        // above the inset, so the last row can scroll clear of the bubble
        // at its default dock.
        val aboveInset = (100f - 88f) +
            TransferBubbleLayout.fabTopFromBottomDp +
            TransferBubbleLayout.FAB_CLEARANCE_DP +
            TransferBubbleLayout.BUBBLE_SIZE_DP
        assertTrue(
            TransferBubbleFit.dockClearanceDp(88f, bubblePresent = true) >= aboveInset
        )
        // Checker geometry at inset=0 (nav-hidden Transfers/Search/
        // Collection/Trash/Recent): the dock top is still 252dp up, so
        // the full 256dp total is reserved above the zero inset.
        assertEquals(
            256f,
            TransferBubbleFit.dockClearanceDp(0f, bubblePresent = true),
            0.001f
        )
        // Nav-hidden + mini: inset 128 but bubble lifts 112 more (vc257).
        assertEquals(
            240f,
            TransferBubbleFit.dockClearanceDp(
                128f, bubblePresent = true, miniVisible = true
            ),
            0.001f
        )
        // Nav + mini: inset and lift grow together, floor holds.
        assertEquals(
            168f,
            TransferBubbleFit.dockClearanceDp(
                200f, bubblePresent = true, miniVisible = true
            ),
            0.001f
        )
        // Selection bar lift raises the bubble over Files.
        assertEquals(
            232f,
            TransferBubbleFit.dockClearanceDp(
                88f, bubblePresent = true, selectionLiftDp = 64f
            ),
            0.001f
        )
        // No bubble (disabled / desktop rail): nothing reserved.
        assertEquals(
            0f,
            TransferBubbleFit.dockClearanceDp(0f, bubblePresent = false),
            0.001f
        )
        assertEquals(
            0f,
            TransferBubbleFit.dockClearanceDp(88f, bubblePresent = false),
            0.001f
        )
        // The default spot itself sits inside that reserved zone.
        val windowHeight = 800f - 100f
        val def = TransferBubbleLayout.defaultOffset(400f, windowHeight)
        val bubbleTopFromWindowBottom = 800f - def.y
        assertTrue(
            abs(bubbleTopFromWindowBottom - (88f + aboveInset)) < 0.001f
        )
    }
}
