package com.drdisagree.teledrive.presentation.gallery

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * vc232 — Gallery header auto-hide on the real composed pieces
 * GalleryScreen uses ([GalleryAutoHideHeader] wrapping the header stack,
 * the observing nested-scroll connection on the results grid, and the
 * show-at-top effect), with a header shaped like the real one: tabs row,
 * search box, filter chips and the expanded Advanced filters panel.
 *
 * Pinned here:
 *  - scrolling down hides the whole stack and the grid grows into the
 *    freed space (no jump: the grid's top follows the header away);
 *  - scrolling back up (still well below the top) brings it back;
 *  - returning to the very top shows it even without a scroll-up delta
 *    (programmatic scroll emits no nested-scroll delta, so only the
 *    at-top rule can show it);
 *  - filter/search state and the panel's expanded state survive
 *    hide/show exactly as left;
 *  - while interaction is blocked (typing in the header, keyboard up —
 *    GalleryScreen sets the same flag from focus + IME inset) grid
 *    scrolling cannot hide it.
 */
@RunWith(AndroidJUnit4::class)
class GalleryHeaderAutoHideTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private class Harness(
        val state: GalleryHeaderAutoHideState,
        val gridState: LazyGridState,
        val scope: CoroutineScope,
        val clearFocus: () -> Unit
    )

    private fun setGalleryContent(): AtomicReference<Harness> {
        val harnessRef = AtomicReference<Harness>()
        composeRule.setContent {
            MaterialTheme {
                GalleryHarness(harnessRef)
            }
        }
        composeRule.onNodeWithText("Advanced filters").assertIsDisplayed()
        return harnessRef
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun GalleryHarness(harnessRef: AtomicReference<Harness>) {
        val state = remember { GalleryHeaderAutoHideState(thresholdPx = 80f) }
        val gridState = rememberLazyGridState()
        val scope = rememberCoroutineScope()
        val focusManager = LocalFocusManager.current
        harnessRef.set(Harness(state, gridState, scope) { focusManager.clearFocus() })
        val connection = rememberGalleryHeaderScrollConnection(state)
        val atTop by remember(gridState) {
            derivedStateOf {
                gridState.firstVisibleItemIndex == 0 &&
                    gridState.firstVisibleItemScrollOffset == 0
            }
        }
        GalleryHeaderShowAtTopEffect(atTop = atTop, state = state)
        var searchQuery by remember { mutableStateOf("") }
        var extension by remember { mutableStateOf("jpg") }
        var advancedExpanded by remember { mutableStateOf(true) }
        Column(modifier = Modifier.fillMaxSize()) {
            GalleryAutoHideHeader(
                visible = state.visible,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
                    Text("All Photos Videos Albums")
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        modifier = Modifier.fillMaxWidth().testTag("search-field"),
                        singleLine = true,
                        placeholder = { Text("Search gallery") }
                    )
                    FilterChip(
                        selected = advancedExpanded,
                        onClick = { advancedExpanded = !advancedExpanded },
                        label = { Text("Advanced filters") }
                    )
                    if (advancedExpanded) {
                        OutlinedTextField(
                            value = extension,
                            onValueChange = { extension = it },
                            modifier = Modifier.fillMaxWidth().testTag("extension-field"),
                            singleLine = true,
                            label = { Text("Extension") }
                        )
                        Text("Min size (MB)  Max size (MB)  Modified from  Modified to")
                    }
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .nestedScroll(connection)
                    .testTag("results-grid")
            ) {
                LazyVerticalGrid(
                    state = gridState,
                    columns = GridCells.Fixed(3),
                    modifier = Modifier.fillMaxSize()
                ) {
                    items(240) { index ->
                        Box(modifier = Modifier.height(80.dp)) {
                            Text("Item $index")
                        }
                    }
                }
            }
        }
    }

    private fun swipeGridUp() {
        composeRule.onNodeWithTag("results-grid").performTouchInput {
            swipeUp(startY = height * 0.8f, endY = height * 0.2f, durationMillis = 500)
        }
        composeRule.waitForIdle()
    }

    private fun waitHeaderGone() {
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("Advanced filters")
                .fetchSemanticsNodes().isEmpty()
        }
    }

    @Test
    fun scrollDownHidesHeaderAndGridGrows() {
        val harness = setGalleryContent()
        val gridHeightBefore = composeRule.onNodeWithTag("results-grid")
            .fetchSemanticsNode().boundsInRoot.height
        swipeGridUp()
        waitHeaderGone()
        composeRule.onNodeWithText("Advanced filters").assertDoesNotExist()
        composeRule.onNodeWithTag("search-field").assertDoesNotExist()
        assertTrue(
            "the grid really scrolled down",
            harness.get().gridState.firstVisibleItemIndex > 0
        )
        val gridHeightAfter = composeRule.onNodeWithTag("results-grid")
            .fetchSemanticsNode().boundsInRoot.height
        assertTrue(
            "grid grows into the header's space ($gridHeightBefore -> $gridHeightAfter)",
            gridHeightAfter > gridHeightBefore + 100f
        )
    }

    @Test
    fun scrollUpShowsHeaderAgainBelowTheTop() {
        val harness = setGalleryContent()
        swipeGridUp()
        waitHeaderGone()
        // A slow, short scroll back up: past the show threshold but
        // nowhere near the top, so only the scroll-up rule can show it.
        composeRule.onNodeWithTag("results-grid").performTouchInput {
            swipeDown(startY = centerY, endY = centerY + 250f, durationMillis = 600)
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Advanced filters").assertIsDisplayed()
        assertTrue(
            "header returned while still below the top",
            harness.get().gridState.firstVisibleItemIndex > 0
        )
    }

    @Test
    fun returningToTopShowsHeader() {
        val harness = setGalleryContent()
        swipeGridUp()
        waitHeaderGone()
        composeRule.runOnIdle {
            val h = harness.get()
            h.scope.launch { h.gridState.scrollToItem(0) }
        }
        composeRule.waitUntil(timeoutMillis = 5_000) {
            harness.get().gridState.firstVisibleItemIndex == 0 &&
                composeRule.onAllNodesWithText("Advanced filters")
                    .fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithText("Advanced filters").assertIsDisplayed()
        assertEquals(0, harness.get().gridState.firstVisibleItemScrollOffset)
    }

    @Test
    fun filterStateSurvivesHideAndShow() {
        val harness = setGalleryContent()
        composeRule.onNodeWithTag("search-field").performTextInput("cat")
        // Done typing: drop focus/keyboard before browsing, as on the phone.
        composeRule.runOnIdle { harness.get().clearFocus() }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("jpg").assertIsDisplayed()
        swipeGridUp()
        waitHeaderGone()
        composeRule.onNodeWithTag("results-grid").performTouchInput {
            swipeDown(startY = centerY, endY = centerY + 250f, durationMillis = 600)
        }
        composeRule.waitForIdle()
        // Panel still expanded, extension and search text exactly as left.
        composeRule.onNodeWithText("Advanced filters").assertIsDisplayed()
        composeRule.onNodeWithText("Extension").assertIsDisplayed()
        composeRule.onNodeWithText("jpg").assertIsDisplayed()
        composeRule.onNodeWithText("cat").assertIsDisplayed()
    }

    @Test
    fun typingBlockKeepsHeaderWhileGridScrolls() {
        val harness = setGalleryContent()
        composeRule.runOnIdle { harness.get().state.interactionBlocked = true }
        swipeGridUp()
        assertTrue(
            "the grid really scrolled under the blocked header",
            harness.get().gridState.firstVisibleItemIndex > 0
        )
        composeRule.onNodeWithText("Advanced filters").assertIsDisplayed()
        composeRule.runOnIdle { harness.get().state.interactionBlocked = false }
        swipeGridUp()
        waitHeaderGone()
    }
}
