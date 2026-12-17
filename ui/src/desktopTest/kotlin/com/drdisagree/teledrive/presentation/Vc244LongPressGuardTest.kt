package com.drdisagree.teledrive.presentation

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performMouseInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.drdisagree.teledrive.presentation.components.rememberDragSelect
import com.drdisagree.teledrive.presentation.platform.LocalPlatformCapabilities
import com.drdisagree.teledrive.presentation.platform.PlatformCapabilities
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * vc244 fault 7: on touch platforms the container drag-select owns the
 * long-press (it paints the range from the anchor's selected state),
 * so a row's own unguarded onLongClick toggle raced it and could
 * invert the gesture. Files and Gallery already guard with
 * `if (!touchRangeSelection)`; Search, Collection, Trash and Recent
 * were the surfaces that did not.
 *
 * The real screens need a Koin graph and their ViewModels to compose,
 * so — following AlbumSelectionPointerTest's precedent — this pointer
 * half replicates the guarded row wiring over the REAL
 * rememberDragSelect; the source half locking every production row
 * on the four screens to that exact guarded form runs in the Android
 * unit gate (Vc244LongPressGuardSourceTest).
 */
@OptIn(ExperimentalTestApi::class, ExperimentalFoundationApi::class)
class Vc244LongPressGuardTest {

    @get:Rule
    val rule = createComposeRule()

    private fun capabilities(touch: Boolean) = object : PlatformCapabilities {
        override val supportsAutoBackup: Boolean = false
        override val requiresPermissions: Boolean = false
        override val supportsPullToRefresh: Boolean = false
        override val supportsAppLock: Boolean = false
        override val supportsScreenCaptureBlocking: Boolean = false
        override val supportsDynamicColor: Boolean = false
        override val supportsTouchSelectionActionBar: Boolean = touch
    }

    // ---- pointer half: the guarded wiring over real drag-select ----

    private class RowHarness {
        var selection by mutableStateOf(emptySet<String>())
        var rangeBase: Set<String>? = null
        val opened = mutableListOf<String>()

        fun toggle(id: String) {
            selection = if (id in selection) selection - id else selection + id
        }
    }

    private fun setGuardedRows(touch: Boolean, harness: RowHarness) {
        val ids = listOf("row-0", "row-1", "row-2")
        rule.setContent {
            CompositionLocalProvider(LocalPlatformCapabilities provides capabilities(touch)) {
                val listState = rememberLazyListState()
                val touchRangeSelection =
                    LocalPlatformCapabilities.current.supportsTouchSelectionActionBar
                val selectionMode = harness.selection.isNotEmpty()
                val dragSelect = rememberDragSelect(
                    listState = listState,
                    onStart = { harness.rangeBase = harness.selection },
                    isSelected = { index ->
                        ids.getOrNull(index)?.let { it in harness.selection } == true
                    },
                    onRange = { range, shouldSelect ->
                        val base = harness.rangeBase
                        if (base != null) {
                            val rangeIds = range.mapNotNull { ids.getOrNull(it) }
                            harness.selection =
                                if (shouldSelect) base + rangeIds else base - rangeIds.toSet()
                        }
                    },
                    onEnd = { harness.rangeBase = null }
                )
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .size(width = 240.dp, height = 360.dp)
                        .testTag("guarded-rows")
                        .then(dragSelect)
                ) {
                    itemsIndexed(ids, key = { _, id -> id }) { _, id ->
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(60.dp)
                                .testTag("guarded-$id")
                                .combinedClickable(
                                    onClick = {
                                        if (selectionMode) harness.toggle(id)
                                        else harness.opened += id
                                    },
                                    onLongClick = {
                                        if (!touchRangeSelection) harness.toggle(id)
                                    }
                                )
                        )
                    }
                }
            }
        }
    }

    @Test
    fun `touch hold selects exactly once and stays selected after lift`() {
        val harness = RowHarness()
        setGuardedRows(touch = true, harness = harness)

        rule.onNodeWithTag("guarded-rows").performTouchInput {
            down(Offset(100f, 30f))
            advanceEventTime(1_000)
            up()
        }
        rule.waitForIdle()
        assertEquals(setOf("row-0"), harness.selection)
        assertTrue(harness.opened.isEmpty())

        // Tap on the selected row unselects it; nothing opens.
        rule.onNodeWithTag("guarded-row-0").performTouchInput {
            down(center)
            up()
        }
        rule.waitForIdle()
        assertEquals(emptySet<String>(), harness.selection)
        assertTrue(harness.opened.isEmpty())
    }

    @Test
    fun `desktop mouse hold still toggles the row`() {
        val harness = RowHarness()
        setGuardedRows(touch = false, harness = harness)

        rule.onNodeWithTag("guarded-row-1").performMouseInput {
            moveTo(center)
            press()
            advanceEventTime(1_000)
            release()
        }
        rule.waitForIdle()
        assertEquals(setOf("row-1"), harness.selection)
        assertTrue(harness.opened.isEmpty())
    }
}
