package com.drdisagree.teledrive.presentation.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DragSelectionRangeTest {

    @Test
    fun `dragging downward selects the inclusive anchor to pointer range`() {
        assertEquals(2..7, dragSelectionRange(anchorIndex = 2, currentIndex = 7))
    }

    @Test
    fun `dragging upward selects the same inclusive range in reverse`() {
        assertEquals(2..7, dragSelectionRange(anchorIndex = 7, currentIndex = 2))
    }

    @Test
    fun `stationary drag selects only the anchor item`() {
        assertEquals(4..4, dragSelectionRange(anchorIndex = 4, currentIndex = 4))
    }
}

/**
 * Ledger suite for the vc191 S5 state logic: endpoint fill (Solid/ZArchiver form)
 * and the SelectionTracker-style provisional drag (snapshot + provisional range).
 * The retreat tests are planted-failure checks: an implementation that TOGGLES rows
 * as the finger crosses them (instead of recomputing painted = snapshot ± range)
 * fails them, because a toggled row that leaves the range stays flipped.
 */
class DragSelectStateLogicTest {

    // ------------------------------------------------------------ endpoint fill

    @Test
    fun `endpoint fill - nothing selected means no fill`() {
        assertNull(endpointFillRange(emptySet(), target = 3))
        assertEquals(emptySet<Int>(), endpointFillSelection(emptySet(), target = 3))
    }

    @Test
    fun `endpoint fill - target already selected means no fill`() {
        assertNull(endpointFillRange(setOf(1, 2, 3), target = 2))
    }

    @Test
    fun `endpoint fill - fills the closed interval between the nearest selected neighbours`() {
        assertEquals(2..8, endpointFillRange(setOf(2, 8, 20), target = 5))
        assertEquals(
            setOf(2, 3, 4, 5, 6, 7, 8, 20),
            endpointFillSelection(setOf(2, 8, 20), target = 5)
        )
    }

    @Test
    fun `endpoint fill - the target itself bounds a side with no selected neighbour`() {
        // Neighbour only below: fill runs target..neighbour.
        assertEquals(5..9, endpointFillRange(setOf(9, 12), target = 5))
        // Neighbour only above: fill runs neighbour..target.
        assertEquals(1..5, endpointFillRange(setOf(1), target = 5))
    }

    @Test
    fun `endpoint fill - add-only, selections outside the interval are untouched`() {
        val before = setOf(0, 3, 10)
        val after = endpointFillSelection(before, target = 6)
        assertEquals(setOf(0, 3, 4, 5, 6, 7, 8, 9, 10), after)
        assertTrue(after.containsAll(before))
    }

    // ------------------------------------------------------- provisional drag

    @Test
    fun `provisional - painting downward produces one contiguous block`() {
        val drag = ProvisionalDragSelection(snapshot = emptySet(), anchorIndex = 2, shouldSelect = true)
        assertEquals(setOf(2), drag.painted())
        assertEquals(setOf(2, 3, 4, 5, 6), drag.paintTo(6))
    }

    @Test
    fun `provisional - sliding back erases from the far end and restores snapshot state`() {
        // Row 5 was already selected before the drag; rows 3,4,6,7 were not.
        val drag = ProvisionalDragSelection(snapshot = setOf(5), anchorIndex = 2, shouldSelect = true)
        assertEquals(setOf(2, 3, 4, 5, 6, 7, 8), drag.paintTo(8))
        // Retreat to 3: rows 4,6,7,8 must return to their snapshot state
        // (unselected), while the pre-selected row 5 — now outside the range —
        // must SURVIVE. A toggle-based painter flips 5 off here and fails.
        assertEquals(setOf(2, 3, 5), drag.paintTo(3))
    }

    @Test
    fun `provisional - repainting within one continuous hold repaints the crossed rows`() {
        val drag = ProvisionalDragSelection(snapshot = emptySet(), anchorIndex = 1, shouldSelect = true)
        drag.paintTo(4)
        assertEquals(setOf(1), drag.paintTo(1))
        assertEquals(setOf(1, 2, 3), drag.paintTo(3))
    }

    @Test
    fun `provisional - commit keeps exactly the painted selection`() {
        val drag = ProvisionalDragSelection(snapshot = setOf(9), anchorIndex = 2, shouldSelect = true)
        drag.paintTo(5)
        drag.paintTo(4)
        assertEquals(setOf(2, 3, 4, 9), drag.commit())
    }

    @Test
    fun `provisional - cancel discards the range and restores the snapshot exactly`() {
        val drag = ProvisionalDragSelection(snapshot = setOf(1, 7), anchorIndex = 3, shouldSelect = true)
        drag.paintTo(6)
        assertEquals(setOf(1, 7), drag.cancel())
    }

    @Test
    fun `provisional - erase drag from a selected anchor restores pre-existing rows on retreat`() {
        // Rows 3..6 all selected; the drag starts on row 3 to ERASE.
        val drag = ProvisionalDragSelection(
            snapshot = setOf(3, 4, 5, 6),
            anchorIndex = 3,
            shouldSelect = false
        )
        // Painted after sliding to 5: range 3..5 erased, only 6 remains.
        assertEquals(setOf(6), drag.paintTo(5))
        // Retreat to the anchor: 4 and 5 were selected before the drag and must
        // come back; a toggle painter would leave them flipped off.
        assertEquals(setOf(4, 5, 6), drag.paintTo(3))
    }

    @Test
    fun `provisional - pre-existing selections outside the range survive the whole drag`() {
        val drag = ProvisionalDragSelection(snapshot = setOf(0, 12), anchorIndex = 4, shouldSelect = true)
        drag.paintTo(8)
        drag.paintTo(4)
        assertEquals(setOf(0, 4, 12), drag.commit())
    }

    // ------------------------------------------------------------ edge scroll

    @Test
    fun `edge scroll - zone is one eighth of the viewport and the middle never scrolls`() {
        // Viewport 800px -> zone 100px per edge.
        assertEquals(0f, edgeScrollAmount(y = 400f, viewportHeight = 800, maxScrollPx = 30f), 0.001f)
        assertEquals(0f, edgeScrollAmount(y = 100f, viewportHeight = 800, maxScrollPx = 30f), 0.001f)
        assertEquals(0f, edgeScrollAmount(y = 700f, viewportHeight = 800, maxScrollPx = 30f), 0.001f)
    }

    @Test
    fun `edge scroll - step reaches the max only at the very edge and is clamped past it`() {
        assertEquals(-30f, edgeScrollAmount(y = 0f, viewportHeight = 800, maxScrollPx = 30f), 0.001f)
        assertEquals(30f, edgeScrollAmount(y = 800f, viewportHeight = 800, maxScrollPx = 30f), 0.001f)
        assertEquals(30f, edgeScrollAmount(y = 900f, viewportHeight = 800, maxScrollPx = 30f), 0.001f)
        assertEquals(-30f, edgeScrollAmount(y = -50f, viewportHeight = 800, maxScrollPx = 30f), 0.001f)
    }

    @Test
    fun `edge scroll - the tenth-power curve stays near zero through most of the zone`() {
        // Halfway into the bottom zone (depth ratio 0.5): 30 * 0.5^10 ≈ 0.029.
        val mid = edgeScrollAmount(y = 750f, viewportHeight = 800, maxScrollPx = 30f)
        assertTrue("mid-zone step $mid must be a small fraction of the max", mid < 0.1f)
        // 90% deep: 30 * 0.9^10 ≈ 10.46.
        val deep = edgeScrollAmount(y = 790f, viewportHeight = 800, maxScrollPx = 30f)
        assertEquals(30f * 0.3487f, deep, 0.05f)
    }

    // -------------------------------------------------------- anchor identity

    @Test
    fun `anchor key - unchanged when the item at the anchor index still carries the key`() {
        val visible = listOf(3 to "a", 4 to "b", 5 to "c")
        assertEquals(4, resolveAnchorIndex(anchorIndex = 4, anchorKey = "b", visibleKeys = visible))
    }

    @Test
    fun `anchor key - follows the key when the dataset shifts under the drag`() {
        val visible = listOf(3 to "a", 4 to "c", 5 to "b")
        assertEquals(5, resolveAnchorIndex(anchorIndex = 4, anchorKey = "b", visibleKeys = visible))
    }

    @Test
    fun `anchor key - falls back to the last index when the key is not visible, and for null keys`() {
        val visible = listOf(3 to "a", 4 to "c")
        assertEquals(4, resolveAnchorIndex(anchorIndex = 4, anchorKey = "b", visibleKeys = visible))
        assertEquals(4, resolveAnchorIndex(anchorIndex = 4, anchorKey = null, visibleKeys = visible))
    }

    // ------------------------------------------- range-fill button (vc200 10a)

    @Test
    fun `extremes fill - two endpoints only fill the whole closed interval between them`() {
        assertEquals(2..8, selectionExtremesFillRange(setOf(2, 8)))
        assertEquals(
            setOf(2, 3, 4, 5, 6, 7, 8),
            fillSelectionBetweenExtremes(setOf(2, 8))
        )
    }

    @Test
    fun `extremes fill - endpoints with a gap fill the gap and keep selections outside untouched`() {
        // Interior selections do not narrow the interval: the extremes of the
        // whole committed selection bound it.
        assertEquals(2..11, selectionExtremesFillRange(setOf(2, 5, 11)))
        assertEquals(
            setOf(2, 3, 4, 5, 6, 7, 8, 9, 10, 11),
            fillSelectionBetweenExtremes(setOf(2, 5, 11))
        )
    }

    @Test
    fun `extremes fill - an already contiguous selection is a no-op`() {
        val before = setOf(3, 4, 5)
        assertEquals(3..5, selectionExtremesFillRange(before))
        assertEquals(before, fillSelectionBetweenExtremes(before))
    }

    @Test
    fun `extremes fill - a single selected item has no range to fill`() {
        assertNull(selectionExtremesFillRange(setOf(4)))
        assertEquals(setOf(4), fillSelectionBetweenExtremes(setOf(4)))
    }

    @Test
    fun `extremes fill - an empty selection has no range to fill`() {
        assertNull(selectionExtremesFillRange(emptySet()))
        assertEquals(emptySet<Int>(), fillSelectionBetweenExtremes(emptySet()))
    }

    // ------------------------------------- range-fill button, ID space (vc202)

    @Test
    fun `extremes fill ids - closed range between the extremes has no skips`() {
        // The vc200 failure shape: endpoints selected, a middle item left
        // unselected. In ID space the plan is the full ordered slice between
        // the extremes — every id in between, including ones a paging list
        // has not loaded (peek-based planning dropped exactly those).
        val ordered = listOf("a", "b", "c", "d", "e")
        assertEquals(listOf("a", "b", "c", "d"), extremesFillIds(ordered, setOf("a", "d")))
        assertEquals(listOf("b", "c", "d", "e"), extremesFillIds(ordered, setOf("b", "e")))
    }

    @Test
    fun `extremes fill ids - idempotent, a filled range plans itself`() {
        val ordered = listOf("a", "b", "c", "d", "e")
        val first = extremesFillIds(ordered, setOf("a", "d"))!!
        // After committing the first fill the selection is the filled set;
        // planning again must return the identical slice (tapping the button
        // twice changes nothing the second time).
        val second = extremesFillIds(ordered, first.toSet())
        assertEquals(first, second)
        assertEquals(setOf("a", "b", "c", "d"), first.toSet())
    }

    @Test
    fun `extremes fill ids - fewer than two selected in the list has no range`() {
        val ordered = listOf("a", "b", "c")
        assertNull(extremesFillIds(ordered, emptySet()))
        assertNull(extremesFillIds(ordered, setOf("b")))
        // A selected id that is not in this list at all cannot bound a range.
        assertNull(extremesFillIds(ordered, setOf("b", "elsewhere")))
    }

    @Test
    fun `extremes fill ids - interior selections do not narrow the extremes`() {
        val ordered = listOf("a", "b", "c", "d", "e", "f")
        assertEquals(
            listOf("a", "b", "c", "d", "e"),
            extremesFillIds(ordered, setOf("a", "c", "e"))
        )
    }

    @Test
    fun `extremes fill selection - files combined space splits folders and files`() {
        // Files index space: folders first, then files. Extremes can sit in
        // either list; the plan returns each side's ids in order.
        val plan = extremesFillSelection(
            orderedFolderIds = listOf("folder-0", "folder-1"),
            orderedFileIds = listOf("file-0", "file-1", "file-2"),
            selectedFolderIds = setOf("folder-1"),
            selectedFileIds = setOf("file-1")
        )
        assertEquals(listOf("folder-1") to listOf("file-0", "file-1"), plan)
    }

    @Test
    fun `extremes fill selection - fill inside one side only, and no range below two`() {
        assertEquals(
            emptyList<String>() to listOf("file-0", "file-1", "file-2"),
            extremesFillSelection(
                orderedFolderIds = listOf("folder-0"),
                orderedFileIds = listOf("file-0", "file-1", "file-2"),
                selectedFolderIds = emptySet(),
                selectedFileIds = setOf("file-0", "file-2")
            )
        )
        assertNull(
            extremesFillSelection(
                orderedFolderIds = listOf("folder-0"),
                orderedFileIds = listOf("file-0"),
                selectedFolderIds = setOf("folder-0"),
                selectedFileIds = emptySet()
            )
        )
    }

    // -------------------------------------------------------------- snapshot

    @Test
    fun `snapshot - probes exactly the committed selection by index`() {
        val selected = setOf(1, 4)
        assertEquals(selected, selectedIndicesSnapshot(totalItemCount = 6) { it in selected })
        assertEquals(emptySet<Int>(), selectedIndicesSnapshot(totalItemCount = 0) { true })
    }
}

/**
 * vc203 (report 82 note 7) — the latched paint decision. Pranto's 23:27
 * recording (report 79): drag-select reaches 9, then his unselect attempts
 * flicker 9 -> 8 -> 7 -> 6 -> 7 -> 8 -> 7, individual rows toggling OFF and
 * back ON instead of a clean paint-off. The mechanism: the paint decision was
 * re-derivable from LIVE state during the drag — a row the drag has just
 * painted OFF reads as "unselected", so a live re-derivation flips an unselect
 * drag into a select drag and the crossed rows come back ON one by one.
 * These tests pin the fix: mode and painted selection are pure functions of
 * (latched mode, drag-start snapshot, current index) via
 * [dragPaintShouldSelect] / [dragPaintedSelection]. Planted failure: deriving
 * the mode from the live painted set instead of the snapshot (the pre-vc203
 * fallback) turns the flicker-sequence test red, because after the first
 * paint the anchor reads unselected and every later step selects.
 */
class DragPaintLatchTest {

    @Test
    fun `paint mode - a selected anchor unselects and an unselected anchor selects`() {
        val snapshot = setOf(0, 1, 2, 3, 4, 5, 6, 7, 8)
        assertEquals(false, dragPaintShouldSelect(snapshot, anchorIndex = 4))
        assertEquals(true, dragPaintShouldSelect(snapshot, anchorIndex = 12))
        assertEquals(true, dragPaintShouldSelect(emptySet(), anchorIndex = 0))
    }

    @Test
    fun `unselect flicker sequence - crossed rows stay off, the mode never flips, the end state is exact`() {
        // The recording's shape: 9 selected; the unselect drag anchors on
        // a=3 and crosses b=4 and c=5, including a re-cross of b and c (the
        // finger passes back over b on its way to c again, and both paint
        // drivers re-apply the same positions repeatedly).
        val snapshot = (0..8).toSet()
        val anchor = 3
        val mode = dragPaintShouldSelect(snapshot, anchor)
        assertEquals(false, mode)

        val currents = listOf(3, 4, 5, 5, 4, 5, 5)
        var live = snapshot
        for (current in currents) {
            // The mode is latched ONCE from the snapshot. Re-deriving it from
            // the live painted set at any step after the first paint would
            // flip it (the anchor is already painted off, so live derivation
            // says "select") — assert the latched value is the one used.
            assertEquals(false, dragPaintShouldSelect(snapshot, anchor))
            live = dragPaintedSelection(snapshot, anchor, current, mode)
            if (current == 5) {
                // Whenever the range covers a..c, exactly {a, b, c} are off —
                // no crossed row is ever back ON while the range covers it.
                assertEquals(setOf(0, 1, 2, 6, 7, 8), live)
            }
        }
        // End state: exactly {a, b, c} off, everything else untouched.
        assertEquals(setOf(0, 1, 2, 6, 7, 8), live)
    }

    @Test
    fun `unselect flicker sequence bottom to top - the same rows end off`() {
        // His spec: bottom-to-top must mirror top-to-bottom exactly.
        val snapshot = (0..8).toSet()
        val anchor = 5
        val mode = dragPaintShouldSelect(snapshot, anchor)
        var live = snapshot
        for (current in listOf(5, 4, 3, 3, 4, 3)) {
            live = dragPaintedSelection(snapshot, anchor, current, mode)
            if (current == 3) {
                assertEquals(setOf(0, 1, 2, 6, 7, 8), live)
            }
        }
        assertEquals(setOf(0, 1, 2, 6, 7, 8), live)
    }

    @Test
    fun `select mirror - the same path in select mode ends with exactly the crossed rows on`() {
        val snapshot = emptySet<Int>()
        val anchor = 3
        val mode = dragPaintShouldSelect(snapshot, anchor)
        assertEquals(true, mode)
        var live = snapshot
        for (current in listOf(3, 4, 5, 5, 4, 5)) {
            live = dragPaintedSelection(snapshot, anchor, current, mode)
            if (current == 5) assertEquals(setOf(3, 4, 5), live)
        }
        assertEquals(setOf(3, 4, 5), live)
    }

    @Test
    fun `painted selection - re-crossing a row inside the range is a no-op, never a toggle`() {
        // A toggle painter flips the row on every crossing; the range painter
        // recomputes from the snapshot, so crossing the same row any number
        // of times lands on the same painted set.
        val snapshot = setOf(0, 1, 2, 3)
        val once = dragPaintedSelection(snapshot, anchorIndex = 0, currentIndex = 2, shouldSelect = false)
        val thrice = listOf(1, 2, 1, 2, 1, 2).fold(snapshot) { _, current ->
            dragPaintedSelection(snapshot, anchorIndex = 0, currentIndex = current, shouldSelect = false)
        }
        assertEquals(setOf(3), once)
        assertEquals(once, thrice)
    }
}
