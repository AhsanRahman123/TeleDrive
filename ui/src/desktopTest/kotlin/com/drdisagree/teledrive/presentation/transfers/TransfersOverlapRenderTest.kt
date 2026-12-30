package com.drdisagree.teledrive.presentation.transfers

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.drdisagree.teledrive.domain.model.TransferTypeFilter
import com.drdisagree.teledrive.presentation.components.DesktopScrollEdgeControls
import com.drdisagree.teledrive.presentation.components.DesktopVerticalScrollbar
import com.drdisagree.teledrive.presentation.theme.TeleDriveTheme
import java.io.File
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * vc260 Transfers overlap proof at phone sizes (360x800 portrait,
 * 800x360 landscape).
 *
 * The real [TransfersScreen] needs its ViewModel/Koin graph, so this
 * fixture composes the REAL extracted toolbar and section header inside
 * the exact fixed geometry the screen now uses (Scaffold + TopAppBar,
 * Box padded by the Scaffold top inset, explicit contentPadding with
 * [TRANSFERS_SCROLL_PILL_TOP_CLEARANCE], real scroll pill + scrollbar),
 * and source guards below tie that geometry to Transfers/Channels/Trash
 * so the fixture cannot drift from the screens it stands for.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalTestApi::class)
class TransfersOverlapRenderTest {

    @get:Rule
    val rule = createComposeRule()

    @Composable
    private fun Fixture(widthDp: Int, heightDp: Int) {
        val listState = rememberLazyListState()
        Box(modifier = Modifier.size(widthDp.dp, heightDp.dp)) {
            Scaffold(
                topBar = {
                    TopAppBar(
                        title = { Text("Transfers") },
                        modifier = Modifier.testTag("fixture-appbar")
                    )
                }
            ) { padding ->
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(top = padding.calculateTopPadding())
                        .testTag("transfers-viewport")
                ) {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize().padding(end = 10.dp),
                        contentPadding = PaddingValues(
                            start = 16.dp,
                            end = 16.dp,
                            top = TRANSFERS_SCROLL_PILL_TOP_CLEARANCE,
                            bottom = 16.dp
                        )
                    ) {
                        item(key = "transfer-toolbar") {
                            TransfersToolbar(
                                speedLimitBanner = null,
                                searchQuery = "",
                                onSearchQueryChange = {},
                                typeFilter = TransferTypeFilter.ALL,
                                onTypeFilterChange = {},
                                sortOrder = "STATUS",
                                onSortOrderChange = {},
                                allVisibleSelected = false,
                                selectionEnabled = true,
                                onSelectVisibleChange = {},
                                shownText = "Showing first 200 of 12,408 transfers — scroll to load more · 3 selected",
                                headerCountsLabel =
                                    "6 uploading · 6 downloading · 12,396 queued · max 6",
                                progressCounts = TransferProgressCounts(
                                    uploading = TransferDirectionCounts(
                                        done = 1_204, left = 11_204
                                    ),
                                    downloading = TransferDirectionCounts(
                                        done = 55, left = 120
                                    )
                                ),
                                hasSelection = true,
                                canPauseSelected = true,
                                canResumeSelected = true,
                                canRetrySelected = true,
                                canCancelSelected = true,
                                canRemoveSelected = true,
                                onPauseSelected = {},
                                onResumeSelected = {},
                                onRetrySelected = {},
                                onCancelSelected = {},
                                onRemoveSelected = {},
                                onClearSelection = {}
                            )
                        }
                        item(key = "header-failed") {
                            TransfersSectionHeader(
                                title = "Failed transfers with a very long section " +
                                    "title that must ellipsize on one line",
                                headerActions = {
                                    TextButton(onClick = {}) { Text("Retry all") }
                                    TextButton(onClick = {}) { Text("Remove all") }
                                }
                            )
                        }
                        items((1..20).toList(), key = { it }) { number ->
                            Card(
                                modifier = Modifier.fillMaxWidth()
                                    .padding(vertical = 5.dp)
                            ) {
                                Text(
                                    "$number. a_long_transfer_file_name_$number.mp4",
                                    modifier = Modifier.padding(16.dp)
                                )
                            }
                        }
                    }
                    DesktopScrollEdgeControls(
                        state = listState,
                        modifier = Modifier.align(Alignment.TopEnd)
                            .padding(end = 14.dp, top = 8.dp)
                    )
                    DesktopVerticalScrollbar(
                        state = listState,
                        modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight()
                    )
                }
            }
        }
    }

    private fun bounds(tag: String) =
        rule.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot

    @Test
    fun portrait360x800NothingUnderAppBarAndCountsReadable() {
        rule.setContent {
            TeleDriveTheme(darkTheme = false, dynamicColor = false) {
                Surface(modifier = Modifier.fillMaxSize()) { Fixture(360, 800) }
            }
        }
        val appBar = bounds("fixture-appbar")
        val viewport = bounds("transfers-viewport")
        val search = bounds("transfers-search")
        val counts = bounds("transfers-counts")
        val selectVisible = bounds("transfers-select-visible")
        val pill = rule.onNodeWithContentDescription("Go to first item")
            .fetchSemanticsNode().boundsInRoot

        // Viewport, pill and first content all anchor below the TopAppBar.
        assertTrue("viewport top ${viewport.top} < appbar bottom ${appBar.bottom}",
            viewport.top >= appBar.bottom - 1f)
        assertTrue("pill top ${pill.top} < appbar bottom ${appBar.bottom}",
            pill.top >= appBar.bottom - 1f)
        // Toolbar rests clear of the pill (64 dp clearance > 8 + 48).
        assertTrue("search top ${search.top} under pill bottom ${pill.bottom}",
            search.top >= pill.bottom)
        // Search is full width at 360 dp: placeholder fully readable.
        rule.onNodeWithText("Search downloads and transfers").assertIsDisplayed()
        assertTrue("search width ${search.width} squeezed", search.width >= 300f)
        // Counts full width, below the checkbox row, every line shown.
        assertTrue("counts width ${counts.width} != search ${search.width}",
            counts.width >= search.width - 1f)
        assertTrue("counts top ${counts.top} not below select row ${selectVisible.bottom}",
            counts.top >= selectVisible.bottom - 1f)
        rule.onNodeWithText("Showing first 200 of 12,408 transfers — scroll to load more · 3 selected").assertIsDisplayed()
        rule.onNodeWithText("6 uploading · 6 downloading · 12,396 queued · max 6")
            .assertIsDisplayed()
        // Section title one line, actions not pushed off.
        val title = bounds("transfers-section-title")
        // One titleMedium line (~24) + its 8/2 padding; two lines would be ~58.
        assertTrue("section title height ${title.height} wrapped", title.height <= 40f)
        rule.onNodeWithText("Remove all").assertIsDisplayed()
        val removeAll = rule.onNodeWithText("Remove all")
            .fetchSemanticsNode().boundsInRoot
        assertTrue("title right ${title.right} overlaps actions ${removeAll.left}",
            title.right <= removeAll.left + 1f)
        assertTrue("actions right ${removeAll.right} off screen", removeAll.right <= viewport.right + 1f)
    }

    @Test
    fun landscape800x360OneRowSearchAndNothingUnderAppBar() {
        rule.setContent {
            TeleDriveTheme(darkTheme = false, dynamicColor = false) {
                Surface(modifier = Modifier.fillMaxSize()) { Fixture(800, 360) }
            }
        }
        val appBar = bounds("fixture-appbar")
        val viewport = bounds("transfers-viewport")
        val search = bounds("transfers-search")
        val counts = bounds("transfers-counts")
        val pill = rule.onNodeWithContentDescription("Go to first item")
            .fetchSemanticsNode().boundsInRoot
        assertTrue(viewport.top >= appBar.bottom - 1f)
        assertTrue(pill.top >= appBar.bottom - 1f)
        assertTrue(search.top >= pill.bottom)
        // One row again in landscape: search wide, filter beside it.
        assertTrue("landscape search width ${search.width}", search.width >= 400f)
        val filter = rule.onNodeWithText("All files").fetchSemanticsNode().boundsInRoot
        assertTrue("filter not beside search", filter.left >= search.right - 1f)
        assertTrue(counts.width >= search.width)
        rule.onNodeWithText("Showing first 200 of 12,408 transfers — scroll to load more · 3 selected").assertIsDisplayed()
    }

    private fun source(path: String): String =
        listOf(File(path), File("../$path"), File("../../$path"))
            .firstOrNull { it.exists() }?.readText() ?: error("missing $path")

    @Test
    fun screensPadViewportBelowTopAppBar() {
        val base = "ui/src/jvmCommonMain/kotlin/com/drdisagree/teledrive/presentation"
        val transfers = source("$base/transfers/TransfersScreen.kt")
        assertTrue(transfers.contains(".padding(top = padding.calculateTopPadding())"))
        // vc278: island shell band pushes the whole screen;
        // vc280 Note 86: list keeps only the derived small-pill
        // clearance (UiBreathing, 53 dp).
        assertTrue(transfers.contains("top = islandTopClearance"))
        assertTrue(
            transfers.contains(
                "val islandTopClearance = " +
                    "TRANSFERS_SCROLL_PILL_TOP_CLEARANCE"
            )
        )
        assertTrue(transfers.contains("UiBreathing.scrollPillTopClearanceDp().dp"))
        // The old double-counting pattern must not come back.
        assertTrue(!transfers.contains("contentPadding = padding.add("))
        for (screen in listOf("channels/ChannelsScreen.kt", "trash/TrashScreen.kt")) {
            val text = source("$base/$screen")
            assertTrue("$screen viewport not padded below TopAppBar",
                text.contains(".padding(top = padding.calculateTopPadding())"))
            assertTrue("$screen still double-counts Scaffold padding",
                !text.contains("contentPadding = padding.add("))
            assertTrue("$screen missing derived pill clearance",
                text.contains("top = UiBreathing.scrollPillTopClearanceDp().dp"))
        }
    }

    private fun render(name: String, widthDp: Int, heightDp: Int, dark: Boolean) {
        // 2x density: 720x1600 px == 360x800 dp, like the phone.
        val scene = ImageComposeScene(
            width = widthDp * 2,
            height = heightDp * 2,
            density = Density(2f)
        ) {
            TeleDriveTheme(darkTheme = dark, dynamicColor = false) {
                Surface(
                    color = MaterialTheme.colorScheme.background,
                    contentColor = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.fillMaxSize()
                ) { Fixture(widthDp, heightDp) }
            }
        }
        try {
            val data = scene.render().encodeToData(EncodedImageFormat.PNG)
            assertTrue("render produced no PNG for $name", data != null && data.size > 1000)
            val dir = File("build/backup-screenshots").apply { mkdirs() }
            File(dir, "$name.png").writeBytes(data!!.bytes)
        } finally {
            scene.close()
        }
    }

    @Test
    fun renderPortraitLight() = render("vc260-transfers-360x800-light", 360, 800, false)

    @Test
    fun renderPortraitDark() = render("vc260-transfers-360x800-dark", 360, 800, true)

    @Test
    fun renderLandscapeLight() = render("vc260-transfers-800x360-light", 800, 360, false)

    @Test
    fun renderLandscapeDark() = render("vc260-transfers-800x360-dark", 800, 360, true)
}
