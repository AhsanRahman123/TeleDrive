package com.drdisagree.teledrive.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc240 stock-video glass tray: merged loop, pin migration and the
 * fixed-row geometry (no scroll) the tray layout is built from.
 */
class PlayerTrayTest {

    // ---- merged loop -------------------------------------------------

    @Test fun loopTapCyclesOffAllOneOffAndLongPressReverses() {
        assertEquals(PlayerLoopState.ALL, PlayerLoopState.OFF.next())
        assertEquals(PlayerLoopState.ONE, PlayerLoopState.ALL.next())
        assertEquals(PlayerLoopState.OFF, PlayerLoopState.ONE.next())
        assertEquals(PlayerLoopState.ONE, PlayerLoopState.OFF.previous())
        assertEquals(PlayerLoopState.OFF, PlayerLoopState.ALL.previous())
        assertEquals(PlayerLoopState.ALL, PlayerLoopState.ONE.previous())
    }

    @Test fun loopStateReadsExistingRepeatFlags() {
        assertEquals(PlayerLoopState.OFF, PlayerLoopState.from(repeatAll = false, repeatOne = false))
        assertEquals(PlayerLoopState.ALL, PlayerLoopState.from(repeatAll = true, repeatOne = false))
        assertEquals(PlayerLoopState.ONE, PlayerLoopState.from(repeatAll = false, repeatOne = true))
        // The flags are mutually exclusive everywhere they are written;
        // if both ever read true, repeat-one is the player's own mode.
        assertEquals(PlayerLoopState.ONE, PlayerLoopState.from(repeatAll = true, repeatOne = true))
    }

    // ---- pin migration ------------------------------------------------

    @Test fun defaultPinsAreTenWithOneLoop() {
        assertEquals(10, PlayerTopRowCodec.DEFAULT.size)
        assertEquals(1, PlayerTopRowCodec.DEFAULT.count { it == PlayerTopRowButton.LOOP })
        assertEquals(PlayerTopRowCodec.DEFAULT, PlayerTopRowCodec.parse(""))
    }

    @Test fun storedRepeatPinsMigrateToOneLoopAtFirstOccurrence() {
        assertEquals(
            listOf(
                PlayerTopRowButton.SPEED,
                PlayerTopRowButton.LOOP,
                PlayerTopRowButton.SLEEP_TIMER,
                PlayerTopRowButton.MORE
            ),
            PlayerTopRowCodec.parse("SPEED,REPEAT_ALL,REPEAT_ONE,SLEEP_TIMER,MORE")
        )
        // Custom order is preserved: the loop lands where the first of
        // the two old pins sat, the second occurrence drops.
        assertEquals(
            listOf(
                PlayerTopRowButton.MORE,
                PlayerTopRowButton.LOOP,
                PlayerTopRowButton.SPEED
            ),
            PlayerTopRowCodec.parse("MORE,REPEAT_ONE,SPEED,REPEAT_ALL")
        )
        assertEquals(
            listOf(PlayerTopRowButton.LOOP),
            PlayerTopRowCodec.parse("REPEAT_ONE")
        )
        // A stored LOOP plus a legacy pin still yields one LOOP.
        assertEquals(
            listOf(PlayerTopRowButton.LOOP, PlayerTopRowButton.LOCK),
            PlayerTopRowCodec.parse("LOOP,REPEAT_ALL,LOCK")
        )
        assertEquals(
            "SPEED,LOOP,MORE",
            PlayerTopRowCodec.serialize(
                PlayerTopRowCodec.parse("SPEED,REPEAT_ALL,REPEAT_ONE,MORE")
            )
        )
    }

    @Test fun legacyRepeatButtonColoursMigrateToLoop() {
        val parsed = PlayerCustomColorsCodec.parse(
            "button.REPEAT_ALL=FF112233;buttonActive.REPEAT_ONE=FF445566"
        )
        assertEquals(0xFF112233L, parsed["button.LOOP"])
        assertEquals(0xFF445566L, parsed["buttonActive.LOOP"])
        // An explicit LOOP colour wins over a legacy one.
        val explicit = PlayerCustomColorsCodec.parse(
            "button.REPEAT_ALL=FF112233;button.LOOP=FF778899"
        )
        assertEquals(0xFF778899L, explicit["button.LOOP"])
    }

    // ---- geometry ------------------------------------------------------

    private fun portraitWidths(labels: List<String?>): List<Int> =
        labels.map { PlayerTrayGeometry.cellWidthDp(it, landscape = false) }

    /** Default tray labels at rest: speed 1x, Fit, no timer countdown. */
    private val defaultLabels = listOf<String?>(
        "1x", null, null, "Fit", null, null, null, null, null, null
    )

    @Test fun portraitDefaultIsExactlyTwoFixedRows() {
        val rows = PlayerTrayGeometry.rows(
            cellWidthsDp = portraitWidths(defaultLabels),
            innerWidthDp = PlayerTrayGeometry.portraitInnerWidthDp(screenWidthDp = 360),
            gapDp = PlayerTrayGeometry.PORTRAIT_GAP_DP,
            maxPerRow = PlayerTrayGeometry.PORTRAIT_MAX_PER_ROW
        )
        assertEquals(2, rows.size)
        assertEquals(listOf(0, 1, 2, 3, 4), rows[0])
        assertEquals(listOf(5, 6, 7, 8, 9), rows[1])
        assertEquals(116, PlayerTrayGeometry.trayHeightDp(rows.size, landscape = false))
    }

    /**
     * Planted regression: unmerge the loop (an 11th default control)
     * and the portrait tray must NOT still claim two rows — the extra
     * cell wraps to a third row, which is what makes this test red if
     * the merge is ever undone.
     */
    @Test fun plantedUnmergedLoopWrapsToThirdPortraitRow() {
        val unmerged = defaultLabels.toMutableList().apply { add(6, null) }
        assertEquals(11, unmerged.size)
        val rows = PlayerTrayGeometry.rows(
            cellWidthsDp = portraitWidths(unmerged),
            innerWidthDp = PlayerTrayGeometry.portraitInnerWidthDp(screenWidthDp = 360),
            gapDp = PlayerTrayGeometry.PORTRAIT_GAP_DP,
            maxPerRow = PlayerTrayGeometry.PORTRAIT_MAX_PER_ROW
        )
        assertEquals(3, rows.size)
        assertEquals(listOf(10), rows[2])
    }

    @Test fun portraitTimerCountdownAndQueueLabelStillTwoRows() {
        // Row 2 with a live countdown instead of the bare timer cell.
        val withTimer = defaultLabels.toMutableList().apply { this[6] = "59:59" }
        val timerRows = PlayerTrayGeometry.rows(
            portraitWidths(withTimer),
            PlayerTrayGeometry.portraitInnerWidthDp(360),
            PlayerTrayGeometry.PORTRAIT_GAP_DP,
            PlayerTrayGeometry.PORTRAIT_MAX_PER_ROW
        )
        assertEquals(2, timerRows.size)
        // Every cell stays inside the tray inner width, never clipped.
        timerRows.forEach { row ->
            val width = row.sumOf { portraitWidths(withTimer)[it] } +
                PlayerTrayGeometry.PORTRAIT_GAP_DP * (row.size - 1)
            assertTrue(width <= PlayerTrayGeometry.portraitInnerWidthDp(360))
        }
        assertTrue(
            PlayerTrayGeometry.cellWidthDp("613/613", landscape = false) >=
                PlayerTrayGeometry.TOUCH_CELL_DP
        )
    }

    @Test fun portraitAllPinsVisibleNeverClipped() {
        // All 16 merged pins with their widest resting labels.
        val labels = listOf<String?>(
            "1x", null, null, "Fit", null, null, null, null, null, null,
            "Best fit", null, "10s", null, "613/613", null
        )
        assertEquals(PlayerTopRowButton.entries.size, labels.size)
        val widths = portraitWidths(labels)
        val rows = PlayerTrayGeometry.rows(
            widths,
            PlayerTrayGeometry.portraitInnerWidthDp(360),
            PlayerTrayGeometry.PORTRAIT_GAP_DP,
            PlayerTrayGeometry.PORTRAIT_MAX_PER_ROW
        )
        // All visible: every index placed exactly once, in order.
        assertEquals(labels.indices.toList(), rows.flatten())
        rows.forEach { row ->
            val width = row.sumOf { widths[it] } +
                PlayerTrayGeometry.PORTRAIT_GAP_DP * (row.size - 1)
            assertTrue("row $row width $width", width <= PlayerTrayGeometry.portraitInnerWidthDp(360))
            assertTrue(row.size <= PlayerTrayGeometry.PORTRAIT_MAX_PER_ROW)
        }
    }

    @Test fun landscapeDefaultIsOneSlimRowClearOfBothGestureInsets() {
        val widths = defaultLabels.map {
            PlayerTrayGeometry.cellWidthDp(it, landscape = true)
        }
        // Nav/gesture inset on the left, then on the right (rotation
        // both directions): one row either way, tray 48dp tall.
        listOf(48 to 0, 0 to 48, 24 to 24).forEach { (start, end) ->
            val inner = PlayerTrayGeometry.landscapeInnerWidthDp(
                screenWidthDp = 800, startInsetDp = start, endInsetDp = end
            )
            val rows = PlayerTrayGeometry.rows(
                widths, inner, PlayerTrayGeometry.LANDSCAPE_GAP_DP, maxPerRow = Int.MAX_VALUE
            )
            assertEquals("insets $start/$end", 1, rows.size)
            val rowWidth = widths.sum() +
                PlayerTrayGeometry.LANDSCAPE_GAP_DP * (widths.size - 1)
            assertTrue(rowWidth <= inner)
        }
        assertEquals(48, PlayerTrayGeometry.trayHeightDp(1, landscape = true))
    }

    @Test fun landscapeBottomBandIsSlimWithTouchPreserved() {
        assertTrue(PlayerTrayGeometry.landscapeBottomBandDp() <= 110)
        assertEquals(48, PlayerTrayGeometry.TOUCH_CELL_DP)
        assertFalse(PlayerTrayGeometry.landscapeBottomBandDp() <= 0)
    }
}
