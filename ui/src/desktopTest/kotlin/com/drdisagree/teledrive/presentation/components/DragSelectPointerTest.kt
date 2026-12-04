package com.drdisagree.teledrive.presentation.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import com.drdisagree.teledrive.presentation.files.fileTabDragSource
import com.drdisagree.teledrive.presentation.files.keepFilesSelectionMode
import org.junit.Rule
import org.junit.Test

@OptIn(ExperimentalTestApi::class)
class DragSelectPointerTest {

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun `mouse drag selects every item crossed by the pointer`() {
        var selected by mutableStateOf(emptySet<Int>())
        var rangeBase by mutableStateOf(emptySet<Int>())
        var selectionMode by mutableStateOf(false)
        var rangeGestureActive by mutableStateOf(false)

        rule.setContent {
            val gridState = rememberLazyGridState()
            val dragSelect = rememberDragSelect(
                gridState = gridState,
                onStart = {
                    rangeBase = selected
                    rangeGestureActive = true
                    selectionMode = true
                },
                isSelected = { it in selected },
                onRange = { range, shouldSelect ->
                    selected = if (shouldSelect) {
                        rangeBase + range
                    } else {
                        rangeBase - range.toSet()
                    }
                    selectionMode = keepFilesSelectionMode(
                        rangeSelectionActive = rangeGestureActive,
                        selectedFileCount = selected.size,
                        selectedFolderCount = 0
                    )
                },
                onEnd = {
                    rangeGestureActive = false
                    selectionMode = keepFilesSelectionMode(
                        rangeSelectionActive = false,
                        selectedFileCount = selected.size,
                        selectedFolderCount = 0
                    )
                }
            )
            Column {
                Text(
                    text = selected.size.toString(),
                    modifier = Modifier.testTag("selected-count")
                )
                Text(
                    text = selectionMode.toString(),
                    modifier = Modifier.testTag("selection-mode")
                )
                LazyVerticalGrid(
                    state = gridState,
                    columns = GridCells.Fixed(1),
                    modifier = Modifier
                        .size(width = 180.dp, height = 220.dp)
                        .testTag("selection-grid")
                        .then(dragSelect)
                ) {
                    items((0 until 5).toList()) { index ->
                        Box(
                            Modifier
                                .size(width = 180.dp, height = 60.dp)
                                .background(if (index in selected) Color.Blue else Color.Gray)
                                .testTag("item-$index")
                        )
                    }
                }
            }
        }

        rule.onNodeWithTag("selection-grid").performMouseInput {
            moveTo(androidx.compose.ui.geometry.Offset(50f, 30f))
            press()
            moveTo(androidx.compose.ui.geometry.Offset(50f, 150f), delayMillis = 100)
            release()
        }
        rule.waitForIdle()

        rule.onNodeWithTag("selected-count").assertTextEquals("3")
        rule.onNodeWithTag("selection-mode").assertTextEquals("true")
        assertEquals(setOf(0, 1, 2), selected)
        assertFalse(rangeGestureActive)
        assertTrue(selectionMode)
    }
    @Test
    fun `dragging upward from a selected row deselects the crossed range`() {
        var selected by mutableStateOf(setOf(0, 1, 2))
        var rangeBase by mutableStateOf(setOf(0, 1, 2))

        rule.setContent {
            val gridState = rememberLazyGridState()
            val dragSelect = rememberDragSelect(
                gridState = gridState,
                onStart = { rangeBase = selected },
                isSelected = { it in selected },
                onRange = { range, shouldSelect ->
                    selected = if (shouldSelect) rangeBase + range else rangeBase - range.toSet()
                },
                onEnd = {},
                resolveNearestVisibleItem = true
            )
            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Fixed(1),
                modifier = Modifier
                    .size(width = 180.dp, height = 220.dp)
                    .testTag("reverse-selection-grid")
                    .then(dragSelect)
            ) {
                items((0 until 5).toList()) { index ->
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(60.dp)
                            .background(if (index in selected) Color.Blue else Color.Gray)
                    )
                }
            }
        }

        rule.onNodeWithTag("reverse-selection-grid").performMouseInput {
            moveTo(Offset(90f, 150f))
            press()
            moveTo(Offset(90f, 30f), delayMillis = 100)
            release()
        }
        rule.waitForIdle()

        assertEquals(emptySet<Int>(), selected)
    }

    @OptIn(ExperimentalFoundationApi::class)
    @Test
    fun `mouse drag adds to an existing Files selection across real row gestures`() {
        var selected by mutableStateOf(setOf(0, 1))
        var rangeBase by mutableStateOf(setOf(0, 1))
        var selectionMode by mutableStateOf(true)
        var rangeGestureActive by mutableStateOf(false)
        var clicks = 0
        var longClicks = 0

        rule.setContent {
            val gridState = rememberLazyGridState()
            val dragSelect = rememberDragSelect(
                gridState = gridState,
                onStart = {
                    rangeBase = selected
                    rangeGestureActive = true
                    selectionMode = true
                },
                isSelected = { it in selected },
                onRange = { range, shouldSelect ->
                    selected = if (shouldSelect) {
                        rangeBase + range
                    } else {
                        rangeBase - range.toSet()
                    }
                    selectionMode = keepFilesSelectionMode(
                        rangeSelectionActive = rangeGestureActive,
                        selectedFileCount = selected.size,
                        selectedFolderCount = 0
                    )
                },
                onEnd = {
                    rangeGestureActive = false
                    selectionMode = keepFilesSelectionMode(
                        rangeSelectionActive = false,
                        selectedFileCount = selected.size,
                        selectedFolderCount = 0
                    )
                },
                mouseDragAddsToSelection = true,
                resolveNearestVisibleItem = true
            )
            Column {
                Text(
                    text = selected.size.toString(),
                    modifier = Modifier.testTag("files-selected-count")
                )
                LazyVerticalGrid(
                    state = gridState,
                    columns = GridCells.Fixed(1),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .size(width = 180.dp, height = 220.dp)
                        .testTag("files-selection-grid")
                        .then(dragSelect)
                ) {
                    items((0 until 5).toList()) { index ->
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(60.dp)
                                .background(if (index in selected) Color.Blue else Color.Gray)
                                .testTag("files-row-$index")
                                .fileTabDragSource { "test-file-$index" }
                                .combinedClickable(
                                    onClick = { clicks++ },
                                    onLongClick = { longClicks++ }
                                )
                        )
                    }
                }
            }
        }

        rule.onNodeWithTag("files-selection-grid").performMouseInput {
            moveTo(Offset(100f, 30f))
            press()
            // Cross a row gap and continue into the third row. The gap must not terminate
            // the range, and an already-selected anchor must not invert it into deselection.
            moveTo(Offset(100f, 65f), delayMillis = 50)
            moveTo(Offset(100f, 95f), delayMillis = 50)
            moveTo(Offset(100f, 155f), delayMillis = 50)
            release()
        }
        rule.waitForIdle()

        rule.onNodeWithTag("files-selected-count").assertTextEquals("3")
        assertEquals(setOf(0, 1, 2), selected)
        assertFalse(rangeGestureActive)
        assertTrue(selectionMode)
        assertEquals(0, clicks)
        assertEquals(0, longClicks)
    }


    @Test
    fun `mouse drag keeps extending while auto scrolling through bottom padding`() {
        var selected by mutableStateOf(emptySet<Int>())
        var rangeBase by mutableStateOf(emptySet<Int>())
        var gridStateSnapshot: androidx.compose.foundation.lazy.grid.LazyGridState? = null

        rule.setContent {
            val gridState = rememberLazyGridState()
            gridStateSnapshot = gridState
            val dragSelect = rememberDragSelect(
                gridState = gridState,
                onStart = { rangeBase = selected },
                isSelected = { it in selected },
                onRange = { range, shouldSelect ->
                    selected = if (shouldSelect) {
                        rangeBase + range
                    } else {
                        rangeBase - range.toSet()
                    }
                },
                onEnd = {},
                mouseDragAddsToSelection = true,
                resolveNearestVisibleItem = true,
                processReleasePosition = true
            )
            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Fixed(1),
                contentPadding = PaddingValues(bottom = 100.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .size(width = 180.dp, height = 220.dp)
                    .testTag("edge-scroll-grid")
                    .then(dragSelect)
            ) {
                items((0 until 30).toList()) { index ->
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(60.dp)
                            .background(Color.Gray)
                    )
                }
            }
        }

        rule.onNodeWithTag("edge-scroll-grid").performMouseInput {
            moveTo(Offset(90f, 30f))
            press()
            // Keep the button down at the very bottom edge. Auto-scroll must keep
            // mapping that point to the nearest visible row and extending the range.
            // (vc191: the edge zone is 12.5% of the viewport with a depthRatio^10
            // step curve, so the strong scroll lives at the very edge — y=218 of
            // the 220px viewport — not spread over the old fixed 88.dp zone.)
            moveTo(Offset(90f, 218f))
            // Advance event time with the pointer still held at the edge.
            moveTo(Offset(90f, 218f), delayMillis = 900)
            release()
        }
        rule.waitForIdle()

        assertTrue("the grid should have auto-scrolled", (gridStateSnapshot?.firstVisibleItemIndex ?: 0) > 0)
        assertTrue("the selection should grow with the scroll", selected.size > 3)
    }

    @Test
    fun `Trash grid drag from a selected anchor deselects the crossed range like Files`() {
        var selected by mutableStateOf(setOf(0, 1, 2))
        var rangeBase by mutableStateOf(setOf(0, 1, 2))

        rule.setContent {
            val gridState = rememberLazyGridState()
            val dragSelect = rememberDragSelect(
                gridState = gridState,
                onStart = { rangeBase = selected },
                isSelected = { it in selected },
                onRange = { range, shouldSelect ->
                    selected = if (shouldSelect) {
                        rangeBase + range
                    } else {
                        rangeBase - range.toSet()
                    }
                },
                onEnd = {},
                mouseDragAddsToSelection = false,
                resolveNearestVisibleItem = true,
                processReleasePosition = true
            )
            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Fixed(1),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .size(width = 180.dp, height = 220.dp)
                    .testTag("trash-selection-grid")
                    .then(dragSelect)
            ) {
                items((0 until 5).toList()) { index ->
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(60.dp)
                            .background(if (index in selected) Color.Blue else Color.Gray)
                    )
                }
            }
        }

        rule.onNodeWithTag("trash-selection-grid").performMouseInput {
            moveTo(Offset(90f, 30f))
            press()
            // Move inside the range, then change to the last row without sending a move
            // event. The release event itself must include that final endpoint.
            moveTo(Offset(90f, 90f), delayMillis = 100)
            updatePointerTo(Offset(90f, 170f))
            release()
        }
        rule.waitForIdle()

        assertEquals(emptySet<Int>(), selected)
    }

    @Test
    fun `Trash grid drag from an unselected anchor adds the crossed range like Files`() {
        var selected by mutableStateOf(setOf(0, 1))
        var rangeBase by mutableStateOf(setOf(0, 1))

        rule.setContent {
            val gridState = rememberLazyGridState()
            val dragSelect = rememberDragSelect(
                gridState = gridState,
                onStart = { rangeBase = selected },
                isSelected = { it in selected },
                onRange = { range, shouldSelect ->
                    selected = if (shouldSelect) {
                        rangeBase + range
                    } else {
                        rangeBase - range.toSet()
                    }
                },
                onEnd = {},
                mouseDragAddsToSelection = false,
                resolveNearestVisibleItem = true,
                processReleasePosition = true
            )
            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Fixed(1),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .size(width = 180.dp, height = 360.dp)
                    .testTag("trash-selection-grid-add")
                    .then(dragSelect)
            ) {
                items((0 until 5).toList()) { index ->
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(60.dp)
                            .background(if (index in selected) Color.Blue else Color.Gray)
                    )
                }
            }
        }

        rule.onNodeWithTag("trash-selection-grid-add").performMouseInput {
            moveTo(Offset(90f, 150f))
            press()
            moveTo(Offset(90f, 230f), delayMillis = 100)
            // The final row is delivered by mouse-up, not by a move event.
            updatePointerTo(Offset(90f, 310f))
            release()
        }
        rule.waitForIdle()

        assertEquals(setOf(0, 1, 2, 3, 4), selected)
    }

    @OptIn(ExperimentalFoundationApi::class)
    @Test
    fun `touch long press then one fast slide paints the whole crossed range`() {
        var selected by mutableStateOf(emptySet<Int>())
        var rangeBase by mutableStateOf(emptySet<Int>())
        val paintHistory = mutableListOf<Set<Int>>()

        rule.setContent {
            val gridState = rememberLazyGridState()
            val dragSelect = rememberDragSelect(
                gridState = gridState,
                onStart = { rangeBase = selected },
                isSelected = { it in selected },
                onRange = { range, shouldSelect ->
                    selected = if (shouldSelect) {
                        rangeBase + range
                    } else {
                        rangeBase - range.toSet()
                    }
                    paintHistory += selected
                },
                onEnd = {},
                // Files-style wiring: nearest-item hit testing, no release-position opt-in.
                resolveNearestVisibleItem = true
            )
            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Fixed(1),
                modifier = Modifier
                    .size(width = 180.dp, height = 360.dp)
                    .testTag("touch-selection-grid")
                    .then(dragSelect)
            ) {
                items((0 until 5).toList()) { index ->
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(60.dp)
                            .background(if (index in selected) Color.Blue else Color.Gray)
                            .testTag("touch-item-$index")
                            // Real rows carry a combinedClickable whose no-op long-click
                            // leaves the long-press to the container gesture.
                            .combinedClickable(onClick = {}, onLongClick = {})
                    )
                }
            }
        }

        // Single-call gesture (down -> advance past the long-press timeout -> slide
        // -> up): on this branch's compose-ui-test version a held pointer keeps the
        // helper's per-frame paint loop alive, so the staged down/waitForIdle idiom
        // never fires the long-press. Mid-gesture states are read from paintHistory.
        rule.onNodeWithTag("touch-selection-grid").performTouchInput {
            // Press and hold on the first row: the long-press anchors the gesture there.
            down(Offset(90f, 30f))
            advanceEventTime(1_000)
            // One fast slide straight to the fourth row, the way a quick flick after
            // a hold reaches the app as very few move events: every crossed row must
            // be painted, not just the anchor and the row under the finger at the end.
            moveBy(Offset(0f, 180f))
            up()
        }
        rule.waitForIdle()
        val sequence = paintHistory.fold(listOf<Set<Int>>()) { acc, value ->
            if (acc.lastOrNull() == value) acc else acc + listOf(value)
        }
        assertEquals(setOf(0), sequence.first())
        assertEquals(setOf(0, 1, 2, 3), selected)
    }

    @OptIn(ExperimentalFoundationApi::class)
    @Test
    fun `touch hold selects only the anchor and bounds hit testing has no half row lag`() {
        var selected by mutableStateOf(emptySet<Int>())
        var rangeBase by mutableStateOf(emptySet<Int>())
        val paintHistory = mutableListOf<Set<Int>>()

        rule.setContent {
            val gridState = rememberLazyGridState()
            val dragSelect = rememberDragSelect(
                gridState = gridState,
                onStart = { rangeBase = selected },
                isSelected = { it in selected },
                onRange = { range, shouldSelect ->
                    selected = if (shouldSelect) {
                        rangeBase + range
                    } else {
                        rangeBase - range.toSet()
                    }
                    paintHistory += selected
                },
                onEnd = {},
                resolveNearestVisibleItem = true
            )
            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Fixed(1),
                modifier = Modifier
                    .size(width = 180.dp, height = 360.dp)
                    .testTag("touch-overshoot-grid")
                    .then(dragSelect)
            ) {
                items((0 until 5).toList()) { index ->
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(60.dp)
                            .background(if (index in selected) Color.Blue else Color.Gray)
                            .combinedClickable(onClick = {}, onLongClick = {})
                    )
                }
            }
        }

        // Single-call gesture (see the fast-slide test for why); mid-gesture states
        // are read from paintHistory.
        rule.onNodeWithTag("touch-overshoot-grid").performTouchInput {
            // Hold in the LOWER half of the first row (row 0 spans y 0..60). A
            // stationary hold must select exactly that one row: entry is
            // slop-guarded, so the hold itself is what paints — the "hold one row,
            // two get ticked" defect from the V2 test video has no source here.
            down(Offset(90f, 50f))
            advanceEventTime(1_000)
            // The thumb settles a few pixels but stays INSIDE the anchor row
            // (y 50 -> 55): still the anchor alone.
            moveBy(Offset(0f, 5f))
            // vc191 hit-testing is plain BOUNDS (the centre-crossing end test is
            // deleted): the first pixels inside the next row (y 65, row 1 spans
            // 60..120) already join the range — no half-row lag in either
            // direction, exactly as the SelectionTracker model paints.
            moveBy(Offset(0f, 10f))
            up()
        }
        rule.waitForIdle()
        val sequence = paintHistory.fold(listOf<Set<Int>>()) { acc, value ->
            if (acc.lastOrNull() == value) acc else acc + listOf(value)
        }
        assertEquals(listOf(setOf(0), setOf(0, 1)), sequence)
        assertEquals(setOf(0, 1), selected)
    }

    @OptIn(ExperimentalFoundationApi::class)
    @Test
    fun `touch hold then lift from a drifted position still selects only the anchor`() {
        var selected by mutableStateOf(emptySet<Int>())
        var rangeBase by mutableStateOf(emptySet<Int>())
        val paintHistory = mutableListOf<Set<Int>>()

        rule.setContent {
            val gridState = rememberLazyGridState()
            val dragSelect = rememberDragSelect(
                gridState = gridState,
                onStart = { rangeBase = selected },
                isSelected = { it in selected },
                onRange = { range, shouldSelect ->
                    selected = if (shouldSelect) {
                        rangeBase + range
                    } else {
                        rangeBase - range.toSet()
                    }
                    paintHistory += selected
                },
                onEnd = {},
                // Files-style wiring: nearest-item hit testing, no release-position opt-in.
                resolveNearestVisibleItem = true
            )
            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Fixed(1),
                modifier = Modifier
                    .size(width = 180.dp, height = 360.dp)
                    .testTag("touch-liftoff-grid")
                    .then(dragSelect)
            ) {
                items((0 until 5).toList()) { index ->
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(60.dp)
                            .background(if (index in selected) Color.Blue else Color.Gray)
                            .combinedClickable(onClick = {}, onLongClick = {})
                    )
                }
            }
        }

        // Single-call gesture (see the fast-slide test for why); every paint is
        // read from paintHistory.
        rule.onNodeWithTag("touch-liftoff-grid").performTouchInput {
            // Hold in the LOWER half of the first row (row 0 spans y 0..60, center
            // 30): exactly the anchor is selected.
            down(Offset(90f, 50f))
            advanceEventTime(1_000)
            // The thumb peels downward as it lifts, so the release event reports a
            // position past the next row's center (row 1 spans y 60..120, center 90)
            // even though no move event ever went there. That lift point is not a
            // drag endpoint, so the selection must remain the anchor alone.
            // (Regression test: a hold-and-lift must not add the row under the
            // anchor.)
            updatePointerTo(0, Offset(90f, 100f))
            up()
        }
        rule.waitForIdle()
        assertTrue(paintHistory.isNotEmpty())
        assertTrue(paintHistory.all { it == setOf(0) })
        assertEquals(setOf(0), selected)
    }

    @OptIn(ExperimentalFoundationApi::class)
    @Test
    fun `touch long press slide from a selected row erases the crossed range`() {
        var selected by mutableStateOf(setOf(0, 1, 2, 3))
        var rangeBase by mutableStateOf(setOf(0, 1, 2, 3))
        val paintHistory = mutableListOf<Set<Int>>()

        rule.setContent {
            val gridState = rememberLazyGridState()
            val dragSelect = rememberDragSelect(
                gridState = gridState,
                onStart = { rangeBase = selected },
                isSelected = { it in selected },
                onRange = { range, shouldSelect ->
                    selected = if (shouldSelect) {
                        rangeBase + range
                    } else {
                        rangeBase - range.toSet()
                    }
                    paintHistory += selected
                },
                onEnd = {},
                resolveNearestVisibleItem = true
            )
            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Fixed(1),
                modifier = Modifier
                    .size(width = 180.dp, height = 360.dp)
                    .testTag("touch-erase-grid")
                    .then(dragSelect)
            ) {
                items((0 until 5).toList()) { index ->
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(60.dp)
                            .background(if (index in selected) Color.Blue else Color.Gray)
                            .combinedClickable(onClick = {}, onLongClick = {})
                    )
                }
            }
        }

        // Single-call gesture (see the fast-slide test for why). With the long-press
        // actually elapsed, the first paint re-applies the anchor row alone from the
        // snapshot — erasing exactly that row, as a real on-device hold does. (The
        // staged version of this test asserted the pre-gesture state at this point,
        // because its hold never elapsed under the old test clock.)
        rule.onNodeWithTag("touch-erase-grid").performTouchInput {
            down(Offset(90f, 30f))
            advanceEventTime(1_000)
            moveBy(Offset(0f, 120f))
            up()
        }
        rule.waitForIdle()
        val sequence = paintHistory.fold(listOf<Set<Int>>()) { acc, value ->
            if (acc.lastOrNull() == value) acc else acc + listOf(value)
        }
        assertEquals(setOf(1, 2, 3), sequence.first())
        assertEquals(setOf(3), selected)
    }

    // ------------------------------------------------------- vc191 S5 additions

    /** Shared grid harness for the vc191 touch tests below. */
    @OptIn(ExperimentalFoundationApi::class)
    private fun touchGridHarness(
        tag: String,
        selectedState: androidx.compose.runtime.MutableState<Set<Int>>,
        paintHistory: MutableList<Set<Int>>,
        rowClicks: MutableSet<Int>? = null,
        processReleasePosition: Boolean = false
    ) {
        rule.setContent {
            val gridState = rememberLazyGridState()
            var rangeBase by remember { mutableStateOf(emptySet<Int>()) }
            val dragSelect = rememberDragSelect(
                gridState = gridState,
                onStart = { rangeBase = selectedState.value },
                isSelected = { it in selectedState.value },
                onRange = { range, shouldSelect ->
                    selectedState.value = if (shouldSelect) {
                        rangeBase + range
                    } else {
                        rangeBase - range.toSet()
                    }
                    paintHistory += selectedState.value
                },
                onEnd = {},
                resolveNearestVisibleItem = true,
                processReleasePosition = processReleasePosition
            )
            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Fixed(1),
                modifier = Modifier
                    .size(width = 180.dp, height = 360.dp)
                    .testTag(tag)
                    .then(dragSelect)
            ) {
                items((0 until 5).toList()) { index ->
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(60.dp)
                            .background(
                                if (index in selectedState.value) Color.Blue else Color.Gray
                            )
                            .combinedClickable(
                                onClick = { rowClicks?.add(index) },
                                onLongClick = {}
                            )
                    )
                }
            }
        }
        rule.waitForIdle()
    }

    @Test
    fun `touch paint down slide back erases from the far end and repaints in one hold`() {
        val selectedState = mutableStateOf(emptySet<Int>())
        val paintHistory = mutableListOf<Set<Int>>()
        touchGridHarness("touch-repaint-grid", selectedState, paintHistory)

        rule.onNodeWithTag("touch-repaint-grid").performTouchInput {
            down(Offset(90f, 30f))
            advanceEventTime(1_000)
            // Paint down to row 3 (centre y=210).
            moveBy(Offset(0f, 180f))
            // Slide back to row 1 (y=90): rows 2 and 3 un-paint from the far end.
            moveBy(Offset(0f, -120f))
            // Repaint down to row 2 (y=150) in the SAME continuous hold.
            moveBy(Offset(0f, 60f))
            up()
        }
        rule.waitForIdle()
        val sequence = paintHistory.fold(listOf<Set<Int>>()) { acc, value ->
            if (acc.lastOrNull() == value) acc else acc + listOf(value)
        }
        assertEquals(
            listOf(setOf(0), setOf(0, 1, 2, 3), setOf(0, 1), setOf(0, 1, 2)),
            sequence
        )
        // The selection stays exactly as painted on release.
        assertEquals(setOf(0, 1, 2), selectedState.value)
    }

    @Test
    fun `touch erase retreat restores a pre-existing selected row that leaves the range`() {
        // Rows 3 and 4 are selected before the gesture. The long-press lands on
        // row 3 (selected, so NO endpoint fill — fill only triggers on unselected
        // targets) and the drag erases.
        val selectedState = mutableStateOf(setOf(3, 4))
        val paintHistory = mutableListOf<Set<Int>>()
        touchGridHarness("touch-restore-grid", selectedState, paintHistory)

        rule.onNodeWithTag("touch-restore-grid").performTouchInput {
            down(Offset(90f, 210f))
            advanceEventTime(1_000)
            // Slide down over row 4 (y=270): both rows erase.
            moveBy(Offset(0f, 60f))
            // Retreat to the anchor row (y=210): row 4 leaves the range and must
            // be RESTORED to its pre-drag selected state, not left toggled off.
            moveBy(Offset(0f, -60f))
            up()
        }
        rule.waitForIdle()
        val sequence = paintHistory.fold(listOf<Set<Int>>()) { acc, value ->
            if (acc.lastOrNull() == value) acc else acc + listOf(value)
        }
        assertEquals(listOf(setOf(4), emptySet(), setOf(4)), sequence)
        assertEquals(setOf(4), selectedState.value)
    }

    @Test
    fun `touch long press on a selected bottom row then drag up paints rows OFF symmetrically`() {
        // vc200 Item 10b: reverse drag-unselect in the upward direction — the
        // anchor is the BOTTOM row and the finger drags up. Mechanics must be
        // identical to the select case and to the downward erase case: every
        // crossed row paints OFF, rows never crossed stay selected. The
        // harness rows carry the touch-guarded (no-op) long-click that Files
        // rows, Gallery album cards and — after the vc200 fix — Gallery media
        // rows use on touch platforms, so the row's own click handling cannot
        // flip the anchor before the drag reads isSelected(anchor).
        val selectedState = mutableStateOf(setOf(0, 1, 2, 3))
        val paintHistory = mutableListOf<Set<Int>>()
        touchGridHarness("touch-erase-up-grid", selectedState, paintHistory)

        rule.onNodeWithTag("touch-erase-up-grid").performTouchInput {
            // Anchor on row 3 (centre y=210, selected -> shouldSelect=false).
            down(Offset(90f, 210f))
            advanceEventTime(1_000)
            // Drag up over rows 2 and 1 (row 1 centre y=90): range 1..3 erases,
            // row 0 was never crossed and stays selected.
            moveBy(Offset(0f, -120f))
            up()
        }
        rule.waitForIdle()
        assertEquals(setOf(0), selectedState.value)
    }

    @Test
    fun `touch erase drag reversal mid-drag restores rows that leave the range to their snapshot state`() {
        // vc200 Item 10b: direction reversal during an UNSELECT drag. Rows are
        // painted from snapshot - provisionalRange (the VMs' extendRangeSelection
        // over the start-of-gesture base), never toggled, so a row that leaves
        // the range on retreat returns to its snapshot state — here, selected.
        val selectedState = mutableStateOf(setOf(0, 1, 2, 3))
        val paintHistory = mutableListOf<Set<Int>>()
        touchGridHarness("touch-erase-reversal-grid", selectedState, paintHistory)

        rule.onNodeWithTag("touch-erase-reversal-grid").performTouchInput {
            // Anchor on row 0 (centre y=30, selected -> erase drag).
            down(Offset(90f, 30f))
            advanceEventTime(1_000)
            // Drag down to row 3 (y=210): the whole block paints OFF.
            moveBy(Offset(0f, 180f))
            // Reverse back up to row 1 (y=90): rows 2 and 3 leave the range and
            // must be RESTORED to selected, not left toggled off.
            moveBy(Offset(0f, -120f))
            up()
        }
        rule.waitForIdle()
        val sequence = paintHistory.fold(listOf<Set<Int>>()) { acc, value ->
            if (acc.lastOrNull() == value) acc else acc + listOf(value)
        }
        assertEquals(
            listOf(setOf(1, 2, 3), emptySet(), setOf(2, 3)),
            sequence
        )
        assertEquals(setOf(2, 3), selectedState.value)
    }

    @Test
    fun `touch long press on an unselected row fills to the nearest selected neighbour`() {
        // Endpoint fill: row 0 is already selected; a long-press (no slide) on
        // row 2 fills the closed interval 0..2 in one gesture.
        val selectedState = mutableStateOf(setOf(0))
        val paintHistory = mutableListOf<Set<Int>>()
        touchGridHarness("touch-fill-grid", selectedState, paintHistory)

        rule.onNodeWithTag("touch-fill-grid").performTouchInput {
            down(Offset(90f, 150f))
            advanceEventTime(1_000)
            up()
        }
        rule.waitForIdle()
        assertEquals(setOf(0, 1, 2), selectedState.value)
    }

    @Test
    fun `touch long press fills one-sided when the only neighbour is above`() {
        // Rows 2,3 selected; long-press row 0: no neighbour below the target, so
        // the target itself is that bound and the fill runs 0..2.
        val selectedState = mutableStateOf(setOf(2, 3))
        val paintHistory = mutableListOf<Set<Int>>()
        touchGridHarness("touch-fill-one-sided-grid", selectedState, paintHistory)

        rule.onNodeWithTag("touch-fill-one-sided-grid").performTouchInput {
            down(Offset(90f, 30f))
            advanceEventTime(1_000)
            up()
        }
        rule.waitForIdle()
        assertEquals(setOf(0, 1, 2, 3), selectedState.value)
    }

    @OptIn(ExperimentalFoundationApi::class)
    @Test
    fun `picker shaped tap with a selection active toggles the folder row instead of navigating`() {
        // The upload-picker tap rule (AndroidUploadPickerDialog.entryTap): with a
        // selection active, tapping ANY row — folder or file — toggles it; only
        // with an empty selection does a folder tap navigate. This harness wires
        // the picker-shaped list (processReleasePosition = true) with folder rows
        // carrying that exact rule, proving the drag-select helper attached to
        // the list does not swallow or convert the tap.
        var selected by mutableStateOf(setOf(0))
        var navigated = 0
        rule.setContent {
            val listState = androidx.compose.foundation.lazy.rememberLazyListState()
            var rangeBase by remember { mutableStateOf(emptySet<Int>()) }
            val dragSelect = rememberDragSelect(
                listState = listState,
                onStart = { rangeBase = selected },
                isSelected = { it in selected },
                onRange = { range, shouldSelect ->
                    selected = if (shouldSelect) rangeBase + range else rangeBase - range.toSet()
                },
                onEnd = {},
                resolveNearestVisibleItem = true,
                processReleasePosition = true
            )
            androidx.compose.foundation.lazy.LazyColumn(
                state = listState,
                modifier = Modifier
                    .size(width = 360.dp, height = 400.dp)
                    .testTag("picker-tap-list")
                    .then(dragSelect),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                items((0 until 5).toList()) { index ->
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(56.dp)
                            .testTag("picker-tap-row-$index")
                            .combinedClickable(
                                onClick = {
                                    // Folder-row tap: toggle while a selection is
                                    // active, navigate only when none is.
                                    if (selected.isNotEmpty()) {
                                        selected = if (index in selected) {
                                            selected - index
                                        } else {
                                            selected + index
                                        }
                                    } else {
                                        navigated++
                                    }
                                },
                                onLongClick = {}
                            )
                    )
                }
            }
        }
        rule.waitForIdle()

        // Selection active ({0}): tapping folder row 2 toggles it IN.
        rule.onNodeWithTag("picker-tap-row-2").performTouchInput { down(center)
            up() }
        rule.waitForIdle()
        assertEquals(setOf(0, 2), selected)
        assertEquals(0, navigated)

        // Tapping the selected folder row 0 toggles it OUT — still no navigation.
        rule.onNodeWithTag("picker-tap-row-0").performTouchInput { down(center)
            up() }
        rule.waitForIdle()
        assertEquals(setOf(2), selected)
        assertEquals(0, navigated)

        // Control: with the selection cleared, a folder tap navigates again.
        rule.runOnIdle { selected = emptySet() }
        rule.waitForIdle()
        rule.onNodeWithTag("picker-tap-row-1").performTouchInput { down(center)
            up() }
        rule.waitForIdle()
        assertEquals(1, navigated)
        assertEquals(emptySet<Int>(), selected)
    }

    @Test
    fun `a second finger during a touch drag does not select the item under it`() {
        val selectedState = mutableStateOf(emptySet<Int>())
        val paintHistory = mutableListOf<Set<Int>>()
        val rowClicks = mutableSetOf<Int>()
        touchGridHarness("touch-multitouch-grid", selectedState, paintHistory, rowClicks)

        rule.onNodeWithTag("touch-multitouch-grid").performTouchInput {
            // First finger: long-press row 0 and slide to row 1.
            down(0, Offset(90f, 30f))
            advanceEventTime(1_000)
            moveBy(0, Offset(0f, 60f))
            // Second finger lands on row 3 and lifts while the drag is running.
            // It must be consumed and ignored: no row click, no silent selection.
            down(1, Offset(90f, 210f))
            advanceEventTime(50)
            up(1)
            up(0)
        }
        rule.waitForIdle()
        assertEquals(setOf(0, 1), selectedState.value)
        assertTrue("second finger reached a row click: $rowClicks", 3 !in rowClicks)
    }
}

/**
 * vc202 W5 — device-shaped mirror tests. The vc200 harness grids had no
 * content padding, no row spacing and one-jump slides; Pranto's phone runs
 * the Files arrangement (12.dp content padding, 10.dp row spacing, tall
 * rows) and a real thumb slides SLOWLY, in many small move events. These
 * tests reproduce that shape and pin the spec he restated at 23:28: the
 * unselect drag is the EXACT mirror of the select drag — same anchor rule,
 * same range painting in both directions — and what a drag paints is what
 * stays selected on release (no restore-on-lift).
 *
 * Row geometry (density 1.0 in the harness): row i spans
 * y = 12 + i * 74 .. +64, so centres are row0=44, row1=118, row2=192.
 */
@OptIn(ExperimentalTestApi::class, ExperimentalFoundationApi::class)
class DragSelectDeviceShapeTest {

    @get:Rule
    val rule = createComposeRule()

    private val selectedState = mutableStateOf(emptySet<Int>())
    private val paintHistory = mutableListOf<Set<Int>>()

    private fun deviceGrid(tag: String) {
        rule.setContent {
            val gridState = rememberLazyGridState()
            var rangeBase by remember { mutableStateOf(emptySet<Int>()) }
            val dragSelect = rememberDragSelect(
                gridState = gridState,
                onStart = { rangeBase = selectedState.value },
                isSelected = { it in selectedState.value },
                onRange = { range, shouldSelect ->
                    selectedState.value = if (shouldSelect) {
                        rangeBase + range
                    } else {
                        rangeBase - range.toSet()
                    }
                    paintHistory += selectedState.value
                },
                onEnd = {},
                // Files wiring: nearest-item hit testing, no release opt-in.
                resolveNearestVisibleItem = true
            )
            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Fixed(1),
                modifier = Modifier
                    .size(width = 360.dp, height = 640.dp)
                    .testTag(tag)
                    .then(dragSelect),
                contentPadding = PaddingValues(
                    start = 12.dp, end = 12.dp, top = 12.dp, bottom = 100.dp
                ),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                items((0 until 6).toList()) { index ->
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(64.dp)
                            .background(
                                if (index in selectedState.value) Color.Blue else Color.Gray
                            )
                            .combinedClickable(onClick = {}, onLongClick = {})
                    )
                }
            }
        }
        rule.waitForIdle()
    }

    /** A slow thumb slide: [steps] small moves with time passing between. */
    private fun androidx.compose.ui.test.TouchInjectionScope.slowSlide(totalDy: Float, steps: Int = 9) {
        val step = totalDy / steps
        repeat(steps) {
            moveBy(Offset(0f, step))
            advanceEventTime(80)
        }
    }

    @Test
    fun `slow slide select paints the crossed range and keeps it on release`() {
        selectedState.value = emptySet()
        deviceGrid("device-select-grid")

        rule.onNodeWithTag("device-select-grid").performTouchInput {
            down(Offset(180f, 118f)) // row 1 centre
            advanceEventTime(1_000)
            slowSlide(74f) // -> row 2 centre
            up()
        }
        rule.waitForIdle()
        assertEquals(setOf(1, 2), selectedState.value)
    }

    @Test
    fun `slow slide unselect is the exact mirror of select over the same path`() {
        // Same gesture as the select test, starting from the full block:
        // rows 1..2 paint OFF, rows outside the path keep their state, and
        // the erased state SURVIVES the release (vc200 reverted it on lift).
        selectedState.value = setOf(0, 1, 2, 3)
        deviceGrid("device-unselect-grid")

        rule.onNodeWithTag("device-unselect-grid").performTouchInput {
            down(Offset(180f, 118f)) // row 1 centre, selected -> erase drag
            advanceEventTime(1_000)
            slowSlide(74f) // -> row 2 centre
            up()
        }
        rule.waitForIdle()
        val sequence = paintHistory.fold(listOf<Set<Int>>()) { acc, value ->
            if (acc.lastOrNull() == value) acc else acc + listOf(value)
        }
        assertEquals(setOf(0, 2, 3), sequence.first())
        assertEquals(setOf(0, 3), selectedState.value)
    }

    @Test
    fun `slow slide unselect bottom to top erases the same range`() {
        // His words: "bottom to top way and also top to bottom way" — the
        // upward erase over rows 2..1 must land on the identical end state
        // as the downward erase in the mirror test.
        selectedState.value = setOf(0, 1, 2, 3)
        deviceGrid("device-unselect-up-grid")

        rule.onNodeWithTag("device-unselect-up-grid").performTouchInput {
            down(Offset(180f, 192f)) // row 2 centre, selected -> erase drag
            advanceEventTime(1_000)
            slowSlide(-74f) // -> row 1 centre
            up()
        }
        rule.waitForIdle()
        assertEquals(setOf(0, 3), selectedState.value)
    }

    @Test
    fun `slow slide select bottom to top paints the same range as top to bottom`() {
        selectedState.value = emptySet()
        deviceGrid("device-select-up-grid")

        rule.onNodeWithTag("device-select-up-grid").performTouchInput {
            down(Offset(180f, 192f)) // row 2 centre
            advanceEventTime(1_000)
            slowSlide(-74f) // -> row 1 centre
            up()
        }
        rule.waitForIdle()
        assertEquals(setOf(1, 2), selectedState.value)
    }
}

/**
 * vc203 (report 82 note 7) — the second handler vc202's model did not have.
 * The vc202 harness rows carried `combinedClickable(onClick = {}, onLongClick = {})`
 * and NO checkbox. Real Files/Gallery rows in selection mode carry BOTH:
 * a combinedClickable whose onClick is a TOGGLE (toggleSelection), and a
 * SelectionCheckbox whose Android form is a plain `toggleable` with NO
 * long-press of its own (SelectionCheckbox.kt) — its tap stays pending for
 * the whole hold. DragSelect consumes nothing of the primary pointer before
 * entry (by design, so the row still gets its long-press) and, before vc203,
 * did NOT consume the release that ended the drag either: the checkbox's
 * pending tap completed on that very release and toggled the anchor row back
 * ON after an unselect hold/drag had painted it OFF (and symmetrically
 * toggled a hold-selected row back OFF). These rows reproduce that wiring;
 * the checkbox sits at the row's leading edge (x 0..48, centre x=24), where
 * a thumb holding a list row naturally lands.
 *
 * Planted failure: removing the release consumption in DragSelect's gesture
 * loop turns the two hold-and-lift tests red (the lift toggles the anchor
 * back), while the painted drag itself is unchanged.
 */
@OptIn(ExperimentalTestApi::class, ExperimentalFoundationApi::class)
class DragSelectRowToggleLeakTest {

    @get:Rule
    val rule = createComposeRule()

    private val selectedState = mutableStateOf(emptySet<Int>())
    private val paintHistory = mutableListOf<Set<Int>>()

    private fun realRowGrid(tag: String) {
        rule.setContent {
            val gridState = rememberLazyGridState()
            var rangeBase by remember { mutableStateOf(emptySet<Int>()) }
            val toggle: (Int) -> Unit = { index ->
                selectedState.value = if (index in selectedState.value) {
                    selectedState.value - index
                } else {
                    selectedState.value + index
                }
            }
            val dragSelect = rememberDragSelect(
                gridState = gridState,
                onStart = { rangeBase = selectedState.value },
                isSelected = { it in selectedState.value },
                onRange = { range, shouldSelect ->
                    selectedState.value = if (shouldSelect) {
                        rangeBase + range
                    } else {
                        rangeBase - range.toSet()
                    }
                    paintHistory += selectedState.value
                },
                onEnd = {},
                // Files wiring: nearest-item hit testing, no release opt-in.
                resolveNearestVisibleItem = true
            )
            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Fixed(1),
                modifier = Modifier
                    .size(width = 180.dp, height = 360.dp)
                    .testTag(tag)
                    .then(dragSelect)
            ) {
                items((0 until 5).toList()) { index ->
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .height(60.dp)
                            .background(
                                if (index in selectedState.value) Color.Blue else Color.Gray
                            )
                            // Files selection-mode row: click toggles, the
                            // long-click is the touch-guarded no-op.
                            .combinedClickable(
                                onClick = { toggle(index) },
                                onLongClick = {}
                            )
                    ) {
                        // SelectionCheckbox's Android form: a toggleable with
                        // no long-press, wired to the same toggle.
                        Box(
                            Modifier
                                .align(Alignment.CenterStart)
                                .size(48.dp)
                                .toggleable(
                                    value = index in selectedState.value,
                                    role = Role.Checkbox,
                                    onValueChange = { toggle(index) }
                                )
                        )
                    }
                }
            }
        }
        rule.waitForIdle()
    }

    @Test
    fun `touch hold on a selected row checkbox then lift keeps the row unselected`() {
        selectedState.value = setOf(0, 1, 2, 3)
        realRowGrid("leak-unselect-grid")

        rule.onNodeWithTag("leak-unselect-grid").performTouchInput {
            // Press on row 0's checkbox and hold: the drag enters and paints
            // row 0 OFF. The lift must NOT hand the pointer back to the
            // checkbox's pending tap, which would toggle row 0 back ON.
            down(Offset(24f, 30f))
            advanceEventTime(1_000)
            up()
        }
        rule.waitForIdle()
        assertEquals(setOf(1, 2, 3), selectedState.value)
    }

    @Test
    fun `touch hold on an unselected row checkbox then lift keeps the row selected`() {
        selectedState.value = emptySet()
        realRowGrid("leak-select-grid")

        rule.onNodeWithTag("leak-select-grid").performTouchInput {
            down(Offset(24f, 30f))
            advanceEventTime(1_000)
            up()
        }
        rule.waitForIdle()
        assertEquals(setOf(0), selectedState.value)
    }

    @Test
    fun `touch unselect drag starting on a row checkbox paints off and stays off on release`() {
        selectedState.value = setOf(0, 1, 2, 3)
        realRowGrid("leak-unselect-drag-grid")

        rule.onNodeWithTag("leak-unselect-drag-grid").performTouchInput {
            down(Offset(24f, 30f)) // row 0 checkbox
            advanceEventTime(1_000)
            moveBy(Offset(0f, 120f)) // -> row 2 centre
            up()
        }
        rule.waitForIdle()
        assertEquals(setOf(3), selectedState.value)
        // No paint during the drag ever re-checked row 0.
        assertTrue(paintHistory.isNotEmpty())
        assertTrue(paintHistory.all { 0 !in it })
    }
}
