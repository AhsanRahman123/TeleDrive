package com.drdisagree.teledrive.presentation.components

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * vc205 (report 84 note 7): the range-fill button toggles like Select
 * all — a second tap on the untouched fill unselects everything.
 *
 * Planted-failure note: with [rangeFillTapAction] reduced to always
 * FILL (the vc203 behaviour), [secondTapOnTheFillClears] fails; with
 * it reduced to "clear whenever the selection is a complete range",
 * [aHandBuiltCompleteRangeStillFills] fails. The toggle is keyed to
 * the fill's own result, and these tests pin both halves.
 */
class RangeFillToggleTest {

    private val fill = setOf("b", "c", "d") to setOf("f1")

    @Test
    fun secondTapOnTheFillClears() {
        assertEquals(
            RangeFillTap.CLEAR,
            rangeFillTapAction(fill, fill.first, fill.second)
        )
    }

    @Test
    fun firstTapFills() {
        assertEquals(
            RangeFillTap.FILL,
            rangeFillTapAction(null, setOf("b", "d"), emptySet())
        )
    }

    @Test
    fun aHandBuiltCompleteRangeStillFills() {
        // The same sets, but NOT produced by the button (no memory):
        // the tap must fill (a no-op), never clear a selection the
        // user built by hand.
        assertEquals(
            RangeFillTap.FILL,
            rangeFillTapAction(null, fill.first, fill.second)
        )
    }

    @Test
    fun anyChangeAfterTheFillDisarmsTheToggle() {
        // One extra item selected after the fill: the caller drops
        // the memory, and the tap fills again rather than clearing.
        assertEquals(
            RangeFillTap.FILL,
            rangeFillTapAction(null, fill.first + "e", fill.second)
        )
        // A stale memory that no longer matches also fills.
        assertEquals(
            RangeFillTap.FILL,
            rangeFillTapAction(fill, fill.first - "c", fill.second)
        )
    }

    @Test
    fun emptySelectionFills() {
        assertEquals(
            RangeFillTap.FILL,
            rangeFillTapAction(null, emptySet(), emptySet())
        )
    }
}
