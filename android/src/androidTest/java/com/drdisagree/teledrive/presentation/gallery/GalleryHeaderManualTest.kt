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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeDown
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * vc233 — Gallery header manual control on the real composed pieces
 * GalleryScreen uses ([GalleryCollapsibleHeader] + [GalleryHeaderManualState]
 * wrapping a header shaped like the real one: tabs row, search box, filter
 * chips and the expanded Advanced filters panel, over a results grid).
 * The vc232 scroll-driven auto-hide is removed; pinned here:
 *  - one tap on the strip collapses the whole stack and the grid grows;
 *    the slim strip is all that remains of the header;
 *  - scrolling the grid down, back up, and all the way to the top does
 *    NOT reopen it (and scrolling never collapses an expanded header);
 *  - expanding restores search text, filter values and the panel's
 *    expanded state exactly as left;
 *  - the collapsed choice persists across leaving and returning to
 *    Gallery (the harness disposes the Gallery composition and rebuilds
 *    the state from the persisted value, as the preference does);
 *  - switching Gallery tabs does not reopen it;
 *  - while collapsed with a filter/search narrowing results, the strip
 *    shows the "Filters on" sign; with nothing narrowing, it does not.
 */
@RunWith(AndroidJUnit4::class)
class GalleryHeaderManualTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private class Harness(
        val gridState: LazyGridState,
        val scope: CoroutineScope,
        val persistedCollapsed: AtomicBoolean,
        val setInGallery: (Boolean) -> Unit,
        val setTab: (String) -> Unit
    )

    private fun setGalleryContent(): AtomicReference<Harness> {
        val harnessRef = AtomicReference<Harness>()
        val persistedCollapsed = AtomicBoolean(false)
        composeRule.setContent {
            MaterialTheme {
                GalleryHarness(harnessRef, persistedCollapsed)
            }
        }
        composeRule.onNodeWithText("Advanced filters").assertIsDisplayed()
        composeRule.onNodeWithText("Hide filters and search").assertIsDisplayed()
        return harnessRef
    }

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun GalleryHarness(
        harnessRef: AtomicReference<Harness>,
        persistedCollapsed: AtomicBoolean
    ) {
        var inGallery by remember { mutableStateOf(true) }
        var tab by remember { mutableStateOf("All") }
        val gridState = rememberLazyGridState()
        val scope = rememberCoroutineScope()
        harnessRef.set(
            Harness(
                gridState = gridState,
                scope = scope,
                persistedCollapsed = persistedCollapsed,
                setInGallery = { inGallery = it },
                setTab = { tab = it }
            )
        )
        if (!inGallery) {
            // Left Gallery: its whole composition is disposed, exactly as
            // bottom-bar navigation pops the Gallery entry.
            Text("Elsewhere")
            return
        }
        // Rebuilt from the persisted choice on every entry to Gallery.
        val headerState = remember {
            GalleryHeaderManualState(
                initialCollapsed = persistedCollapsed.get(),
                onCollapsedChange = { persistedCollapsed.set(it) }
            )
        }
        var searchQuery by remember { mutableStateOf("") }
        var extension by remember { mutableStateOf("jpg") }
        var advancedExpanded by remember { mutableStateOf(true) }
        val hasActiveFilters = searchQuery.isNotBlank() || extension.isNotBlank()
        Column(modifier = Modifier.fillMaxSize()) {
            GalleryCollapsibleHeader(
                collapsed = headerState.collapsed,
                onToggle = headerState::toggle,
                hasActiveFilters = hasActiveFilters,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
                    Text("Tab: $tab")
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

    private fun tapStrip() {
        composeRule.onNodeWithTag(GALLERY_HEADER_STRIP_TAG).performClick()
        composeRule.waitForIdle()
    }

    private fun swipeGridUp() {
        composeRule.onNodeWithTag("results-grid").performTouchInput {
            swipeUp(startY = height * 0.8f, endY = height * 0.2f, durationMillis = 500)
        }
        composeRule.waitForIdle()
    }

    private fun swipeGridDown() {
        composeRule.onNodeWithTag("results-grid").performTouchInput {
            swipeDown(startY = height * 0.2f, endY = height * 0.8f, durationMillis = 500)
        }
        composeRule.waitForIdle()
    }

    private fun waitHeaderGone() {
        composeRule.waitUntil(timeoutMillis = 5_000) {
            composeRule.onAllNodesWithText("Advanced filters")
                .fetchSemanticsNodes().isEmpty()
        }
    }

    private fun assertHeaderCollapsed(harness: AtomicReference<Harness>) {
        waitHeaderGone()
        composeRule.onNodeWithText("Advanced filters").assertDoesNotExist()
        composeRule.onNodeWithTag("search-field").assertDoesNotExist()
        // Only the slim strip remains, offering the way back.
        composeRule.onNodeWithTag(GALLERY_HEADER_STRIP_TAG).assertIsDisplayed()
        composeRule.onNodeWithText("Show filters and search").assertIsDisplayed()
        assertTrue(harness.get().persistedCollapsed.get())
    }

    @Test
    fun collapseHidesStackAndGridGrows() {
        val harness = setGalleryContent()
        val gridHeightBefore = composeRule.onNodeWithTag("results-grid")
            .fetchSemanticsNode().boundsInRoot.height
        tapStrip()
        assertHeaderCollapsed(harness)
        val gridHeightAfter = composeRule.onNodeWithTag("results-grid")
            .fetchSemanticsNode().boundsInRoot.height
        assertTrue(
            "grid grows into the header's space ($gridHeightBefore -> $gridHeightAfter)",
            gridHeightAfter > gridHeightBefore + 100f
        )
    }

    @Test
    fun scrollingNeverMovesTheHeaderEitherWay() {
        val harness = setGalleryContent()
        // Expanded: scrolling down and back up must not collapse it
        // (the vc232 auto-hide behaviour is gone).
        swipeGridUp()
        assertTrue(
            "the grid really scrolled down",
            harness.get().gridState.firstVisibleItemIndex > 0
        )
        composeRule.onNodeWithText("Advanced filters").assertIsDisplayed()
        swipeGridDown()
        composeRule.onNodeWithText("Advanced filters").assertIsDisplayed()

        // Collapsed by his tap: scrolling down, back up, and all the way
        // to the very top must not reopen it.
        tapStrip()
        assertHeaderCollapsed(harness)
        swipeGridUp()
        assertHeaderCollapsed(harness)
        swipeGridDown()
        assertHeaderCollapsed(harness)
        composeRule.runOnIdle {
            val h = harness.get()
            h.scope.launch { h.gridState.scrollToItem(0) }
        }
        composeRule.waitUntil(timeoutMillis = 5_000) {
            harness.get().gridState.firstVisibleItemIndex == 0 &&
                harness.get().gridState.firstVisibleItemScrollOffset == 0
        }
        composeRule.waitForIdle()
        assertHeaderCollapsed(harness)
    }

    @Test
    fun expandRestoresValuesExactlyAsLeft() {
        setGalleryContent()
        composeRule.onNodeWithTag("search-field").performTextInput("cat")
        composeRule.waitForIdle()
        composeRule.onNodeWithText("jpg").assertIsDisplayed()
        tapStrip()
        waitHeaderGone()
        tapStrip()
        // Panel still expanded, extension and search text exactly as left.
        composeRule.onNodeWithText("Advanced filters").assertIsDisplayed()
        composeRule.onNodeWithText("Extension").assertIsDisplayed()
        composeRule.onNodeWithText("jpg").assertIsDisplayed()
        composeRule.onNodeWithText("cat").assertIsDisplayed()
        composeRule.onNodeWithText("Hide filters and search").assertIsDisplayed()
    }

    @Test
    fun collapsedPersistsAcrossLeavingAndReturning() {
        val harness = setGalleryContent()
        tapStrip()
        assertHeaderCollapsed(harness)
        composeRule.runOnIdle { harness.get().setInGallery(false) }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Elsewhere").assertIsDisplayed()
        composeRule.runOnIdle { harness.get().setInGallery(true) }
        composeRule.waitForIdle()
        assertHeaderCollapsed(harness)

        // And the expanded choice persists the same way.
        tapStrip()
        composeRule.onNodeWithText("Advanced filters").assertIsDisplayed()
        assertFalse(harness.get().persistedCollapsed.get())
        composeRule.runOnIdle { harness.get().setInGallery(false) }
        composeRule.waitForIdle()
        composeRule.runOnIdle { harness.get().setInGallery(true) }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Advanced filters").assertIsDisplayed()
        composeRule.onNodeWithText("Hide filters and search").assertIsDisplayed()
    }

    @Test
    fun tabSwitchDoesNotReopenCollapsedHeader() {
        val harness = setGalleryContent()
        tapStrip()
        assertHeaderCollapsed(harness)
        // Switching Gallery tabs (e.g. entering Gallery on the Albums
        // tab) must not reopen the header he put away.
        composeRule.runOnIdle { harness.get().setTab("Albums") }
        composeRule.waitForIdle()
        assertHeaderCollapsed(harness)
        tapStrip()
        composeRule.onNodeWithText("Tab: Albums").assertIsDisplayed()
        assertEquals(false, harness.get().persistedCollapsed.get())
    }

    @Test
    fun activeFilterSignShowsWhileCollapsedOnlyWhenNarrowing() {
        setGalleryContent()
        // Extension "jpg" is set: collapsing must show the sign.
        tapStrip()
        waitHeaderGone()
        composeRule.onNodeWithText("Filters on").assertIsDisplayed()
        // The dot merges into the strip's clickable semantics, so it
        // exists rather than reporting its own displayed bounds; the
        // "Filters on" text above is the displayed sign.
        assertTrue(
            composeRule.onNodeWithTag(GALLERY_HEADER_FILTERS_ON_TAG)
                .fetchSemanticsNode() != null
        )
        // Expanded, the sign is not needed and not shown.
        tapStrip()
        composeRule.onNodeWithText("Advanced filters").assertIsDisplayed()
        composeRule.onNodeWithText("Filters on").assertDoesNotExist()
        // Clear the filter: collapsing now shows no sign.
        composeRule.onNodeWithTag("extension-field").performTextReplacement("")
        composeRule.waitForIdle()
        tapStrip()
        waitHeaderGone()
        composeRule.onNodeWithText("Show filters and search").assertIsDisplayed()
        composeRule.onNodeWithText("Filters on").assertDoesNotExist()
        composeRule.onNodeWithTag(GALLERY_HEADER_FILTERS_ON_TAG).assertDoesNotExist()
    }
}
