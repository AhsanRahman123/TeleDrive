package com.drdisagree.teledrive.presentation.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * vc205 item 8 — FAITHFUL REPRODUCTION attempt for Pranto's third
 * reverse-unselect failure (report 84 + the 2026-12-04 recording:
 * starting from 6 selected, an upward press-drag from a selected row
 * ran the count 6 → 5 → 4 → 6 → 7 → 8 — rows toggled back ON and the
 * gesture started SELECTING).
 *
 * The earlier pointer tests used bare Box rows. This harness rebuilds
 * the row the way Files actually composes a folder row in selection
 * mode — the two in-app pointer consumers that coexist with the grid's
 * drag-select detector on every row:
 *  - the row's own combinedClickable, whose long-click is the
 *    touch-guarded no-op Files installs on Android, and
 *  - the real SelectionCheckbox (a toggleable with its own 48 dp
 *    target) shown because selection mode is on,
 * wired to a Files-shaped selection model: a start-of-gesture snapshot
 * base, ranges applied as base ± range, folder keys "folder-<id>".
 *
 * If this test passes on the shipped code, the in-app gesture path —
 * detector, rows, checkbox, snapshot model — is exonerated as a whole
 * and the device failure's remaining cause sits outside this path
 * (see report 86). If it fails, the failing ingredient is in the row
 * stack and the fix belongs there.
 */
@OptIn(ExperimentalTestApi::class, ExperimentalFoundationApi::class)
class DragSelectFilesRowReproTest {

    @get:Rule
    val rule = createComposeRule()

    @Test
    fun `upward erase drag over real Files row ingredients never re-selects`() {
        var selected by mutableStateOf(setOf(0, 1, 2, 3, 4, 5))
        var rangeBase by mutableStateOf(emptySet<Int>())
        val countHistory = mutableListOf<Int>()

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
                    countHistory += selected.size
                },
                onEnd = {}
            )
            LazyVerticalGrid(
                state = gridState,
                columns = GridCells.Fixed(1),
                modifier = Modifier
                    .size(width = 200.dp, height = 480.dp)
                    .testTag("repro-grid")
                    .then(dragSelect)
            ) {
                items((0 until 8).toList(), key = { "folder-f$it" }) { index ->
                    val isSel = index in selected
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(60.dp)
                            .background(if (isSel) Color.Blue else Color.Gray)
                            .combinedClickable(
                                onClick = {},
                                // Files on touch platforms: the row long-click is
                                // guarded off; drag-select owns the long press.
                                onLongClick = {}
                            )
                    ) {
                        // Selection mode is on (6 selected): the checkbox
                        // is composed on every row, as in Files.
                        SelectionCheckbox(
                            checked = isSel,
                            onClick = {
                                selected = if (index in selected) {
                                    selected - index
                                } else {
                                    selected + index
                                }
                            }
                        )
                        Box(Modifier.size(48.dp))
                        Text("folder $index")
                    }
                }
            }
        }

        rule.onNodeWithTag("repro-grid").performTouchInput {
            // Anchor: row 4 centre (selected) — the recording's gesture:
            // press-drag UPWARD from a selected row.
            down(Offset(150f, 270f))
            advanceEventTime(1_000)
            // Step up through rows 3, 2, 1 (centres 210, 150, 90).
            moveBy(Offset(0f, -60f))
            advanceEventTime(120)
            moveBy(Offset(0f, -60f))
            advanceEventTime(120)
            moveBy(Offset(0f, -60f))
            advanceEventTime(120)
            up()
        }
        rule.waitForIdle()

        // The mode must have stayed UNSELECT for the whole drag: the
        // count may only fall from 6, never climb (the recording's
        // 6 → 7 → 8 is the failure signature), and rows 1..4 end
        // unselected while the never-crossed rows 0 and 5 stay selected.
        assertTrue(
            "count climbed during an unselect drag: $countHistory",
            countHistory.all { it <= 6 }
        )
        assertEquals(setOf(0, 5), selected)
    }
}
