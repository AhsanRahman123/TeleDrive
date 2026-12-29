package com.drdisagree.teledrive.presentation

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.drdisagree.teledrive.presentation.island.IslandSettings
import com.drdisagree.teledrive.presentation.island.IslandSettingsStore
import com.drdisagree.teledrive.presentation.navigation.LocalIslandClearance
import com.drdisagree.teledrive.presentation.navigation.ReportIslandHeaderClearance
import com.drdisagree.teledrive.presentation.transfers.TransferBubbleSummary
import com.drdisagree.teledrive.presentation.transfers.TransferDirectionCounts
import com.drdisagree.teledrive.presentation.transfers.TransferProgressCounts
import java.io.File
import java.io.FileOutputStream
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/**
 * vc276 Notes 47/48 instrumented proofs at phone width:
 * pill/card percent and counts agree (40%, 4/5 — never the
 * false 100), the island anchor clears a large Home header
 * expanded and collapsed, the expanded card pushes the
 * Transfers search clear, landscape title clear, pressed
 * pill feedback follows the pill shape. Screenshots to
 * Pictures/vc276-evidence for the gate.
 */
class Vc276IslandTruthUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Before
    fun resetSettings() {
        val context = androidx.test.platform.app
            .InstrumentationRegistry.getInstrumentation()
            .targetContext
        IslandSettingsStore.update(
            context,
            IslandSettings.DEFAULT.copy(autoCollapseSeconds = 0)
        )
    }

    private fun summary() = TransferBubbleSummary(
        hasUnfinishedWork = true,
        counts = TransferProgressCounts(
            uploading = TransferDirectionCounts(done = 4, left = 1)
        ),
        overallProgress = 0.8f,
        uploadingActive = 1,
        // Pranto's network class (10–11 MB/s), not a cap.
        uploadingSpeedBytesPerSecond = 10_400_000L,
        uploadingTransferredBytes = 147_000_000L,
        uploadingTotalBytes = 1_800_000_000L,
        downloadingActive = 0,
        downloadingSpeedBytesPerSecond = 0,
        downloadingTransferredBytes = 0,
        downloadingTotalBytes = 0,
        queuedCount = 0,
        pausedCount = 0,
        uploadedTotalBytes = 0,
        downloadedTotalBytes = 0,
        anyRunning = true,
        anyQueued = false,
        runningCount = 1,
        batchCompletedBytes = 953_000_000L,
        currentName = "big-recording-2026-12-29.mp4",
        truthPercent = 40,
        truthEtaSeconds = 154L
    )

    private fun shot(name: String) {
        val bitmap = composeRule.onRoot().captureToImage()
            .asAndroidBitmap()
        val dir = File("/sdcard/Pictures/vc276-evidence")
        dir.mkdirs()
        FileOutputStream(File(dir, name)).use { out ->
            bitmap.compress(
                android.graphics.Bitmap.CompressFormat.PNG, 100, out
            )
        }
    }

    /**
     * Production shell over a Home-like large header
     * (176 dp incl. status, reporting 152) plus a search row
     * pushed by the expanded-card clearance. Guardian defect
     * 3: [transfers] renders the real Transfers surface shape
     * instead — standard 64 dp "Transfers" bar (no header
     * report, as in TransfersScreen), list top padding
     * max(64, expanded clearance), full-width search, then
     * the filter row — so screenshot 02 is its own surface,
     * not a duplicate of the Home capture.
     */
    private fun host(
        headerDp: androidx.compose.runtime.MutableState<Float>,
        widthDp: Int = 360,
        heightDp: Int = 806,
        transfers: Boolean = false
    ) {
        composeRule.setContent {
            MaterialTheme {
                Box(
                    Modifier
                        .size(width = widthDp.dp, height = heightDp.dp)
                        .background(Color.White)
                ) {
                    IslandReservedShell(
                        islandPresent = true,
                        hidden = false,
                        verticalOffsetDp = 6f,
                        dampingRatio = 0.8f,
                        stiffness = 300f,
                        island = {
                            TransferIsland(
                                summary = summary(),
                                onOpenTransfers = {}
                            )
                        },
                        content = {
                            if (!transfers) {
                                ReportIslandHeaderClearance(
                                    headerDp.value
                                )
                            }
                            val clearance =
                                LocalIslandClearance.current
                            Column(Modifier.fillMaxSize()) {
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .height(
                                            (headerDp.value + 24f).dp
                                        )
                                        .background(
                                            Color(0xFFF3EFFF)
                                        ),
                                    contentAlignment =
                                        Alignment.BottomStart
                                ) {
                                    Text(
                                        if (transfers) {
                                            "Transfers"
                                        } else {
                                            "Pranto Drive"
                                        },
                                        modifier = Modifier
                                            .padding(16.dp)
                                            .testTag(
                                                if (transfers) {
                                                    "transfers-title"
                                                } else {
                                                    "home-title"
                                                }
                                            )
                                    )
                                }
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(
                                            top = if (transfers) {
                                                maxOf(
                                                    64f,
                                                    clearance
                                                        .expandedClearanceDp
                                                ).dp
                                            } else {
                                                clearance
                                                    .expandedClearanceDp.dp
                                            },
                                            start = 16.dp,
                                            end = 16.dp
                                        )
                                        .height(48.dp)
                                        .background(
                                            Color(0xFFE8E8E8)
                                        )
                                        .testTag("transfers-search"),
                                    contentAlignment =
                                        Alignment.CenterStart
                                ) {
                                    Text(
                                        if (transfers) {
                                            "Search downloads " +
                                                "and transfers"
                                        } else {
                                            "Search transfers"
                                        },
                                        modifier = Modifier
                                            .padding(start = 12.dp)
                                    )
                                }
                                if (transfers) {
                                    Box(
                                        Modifier
                                            .fillMaxWidth()
                                            .padding(
                                                top = 10.dp,
                                                start = 16.dp,
                                                end = 16.dp
                                            )
                                            .height(40.dp)
                                            .background(
                                                Color(0xFFE8E8E8)
                                            )
                                            .testTag(
                                                "transfers-filters"
                                            ),
                                        contentAlignment =
                                            Alignment.CenterStart
                                    ) {
                                        Text(
                                            "All files    " +
                                                "Newest first",
                                            modifier = Modifier
                                                .padding(start = 12.dp)
                                        )
                                    }
                                    Text(
                                        "5 shown · 0 selected",
                                        modifier = Modifier
                                            .padding(
                                                top = 10.dp,
                                                start = 16.dp
                                            )
                                    )
                                }
                                Text("Content row one")
                            }
                        }
                    )
                }
            }
        }
    }

    private fun assertIslandBelow(tag: String) {
        val island = composeRule.onNodeWithTag("island-overlay")
            .fetchSemanticsNode().boundsInRoot
        val other = composeRule.onNodeWithTag(tag)
            .fetchSemanticsNode().boundsInRoot
        assert(island.top >= other.bottom - 1f) {
            "island top ${island.top} covers $tag " +
                "bottom ${other.bottom}"
        }
    }

    @Test
    fun percentCountsAgreeAndTitleClearExpandedCollapsed() {
        val header = mutableStateOf(152f)
        host(header)
        // Auto-pop expanded card: true 40%, counts 4/5.
        composeRule.onNodeWithTag("transfer-island-expanded")
            .assertIsDisplayed()
        composeRule.onNodeWithText("Transfers  40%")
            .assertIsDisplayed()
        composeRule.onNodeWithText("4/5 done", substring = true)
            .assertIsDisplayed()
        composeRule.waitForIdle()
        assertIslandBelow("home-title")
        shot("01-card-40pct-home-expanded.png")
        // Expanded card pushes search clear, never covers it.
        val island = composeRule.onNodeWithTag("island-overlay")
            .fetchSemanticsNode().boundsInRoot
        val search = composeRule.onNodeWithTag("transfers-search")
            .fetchSemanticsNode().boundsInRoot
        assert(search.top >= island.bottom - 1f) {
            "search top ${search.top} under card " +
                "bottom ${island.bottom}"
        }
        // Screenshot 02 is the Transfers surface test below
        // (guardian defect 3: it was a duplicate of 01).
        // Collapse to pill: ring number is the same 40.
        composeRule.onNodeWithTag("transfer-island-collapse")
            .performTouchInput { click(center) }
        composeRule.onNodeWithTag("transfer-island")
            .assertIsDisplayed()
        composeRule.onNodeWithText("40").assertIsDisplayed()
        composeRule.onNodeWithText("Up 9.9 MB/s avg · 4/5")
            .assertIsDisplayed()
        composeRule.waitForIdle()
        assertIslandBelow("home-title")
        shot("03-pill-40pct-home-expanded.png")
        // Header collapses while scrolling: island glides up
        // and still clears the title.
        header.value = 64f
        composeRule.waitForIdle()
        Thread.sleep(600)
        composeRule.waitForIdle()
        assertIslandBelow("home-title")
        shot("04-pill-home-collapsed.png")
        // Pressed pill: feedback follows the pill shape.
        composeRule.onNodeWithTag("transfer-island")
            .performTouchInput { down(center) }
        composeRule.waitForIdle()
        shot("05-pill-pressed.png")
        composeRule.onNodeWithTag("transfer-island")
            .performTouchInput { up() }
    }

    // Guardian defect 3: real Transfers surface — expanded
    // card over the standard Transfers bar, search and
    // filter row pushed clear below it, never covered.
    @Test
    fun transfersSearchFiltersClearOfExpandedCard() {
        val header = mutableStateOf(64f)
        host(header, transfers = true)
        composeRule.onNodeWithTag("transfer-island-expanded")
            .assertIsDisplayed()
        composeRule.onNodeWithText("Transfers  40%")
            .assertIsDisplayed()
        composeRule.onNodeWithText(
            "Search downloads and transfers"
        ).assertIsDisplayed()
        composeRule.waitForIdle()
        assertIslandBelow("transfers-title")
        val island = composeRule.onNodeWithTag("island-overlay")
            .fetchSemanticsNode().boundsInRoot
        val search = composeRule.onNodeWithTag("transfers-search")
            .fetchSemanticsNode().boundsInRoot
        val filters = composeRule
            .onNodeWithTag("transfers-filters")
            .fetchSemanticsNode().boundsInRoot
        assert(search.top >= island.bottom - 1f) {
            "search top ${search.top} under card " +
                "bottom ${island.bottom}"
        }
        assert(filters.top >= island.bottom - 1f) {
            "filters top ${filters.top} under card " +
                "bottom ${island.bottom}"
        }
        shot("02-card-search-clear.png")
        // Collapse: search/filters return to normal clearance
        // and stay clear of the pill.
        composeRule.onNodeWithTag("transfer-island-collapse")
            .performTouchInput { click(center) }
        composeRule.onNodeWithTag("transfer-island")
            .assertIsDisplayed()
        composeRule.waitForIdle()
        Thread.sleep(600)
        composeRule.waitForIdle()
        val pill = composeRule.onNodeWithTag("island-overlay")
            .fetchSemanticsNode().boundsInRoot
        val searchAfter = composeRule
            .onNodeWithTag("transfers-search")
            .fetchSemanticsNode().boundsInRoot
        assert(searchAfter.top >= pill.bottom - 1f) {
            "search top ${searchAfter.top} under pill " +
                "bottom ${pill.bottom}"
        }
    }

    @Test
    fun landscapeTitleClear() {
        val header = mutableStateOf(64f)
        host(header, widthDp = 806, heightDp = 360)
        composeRule.onNodeWithTag("transfer-island-expanded")
            .assertIsDisplayed()
        composeRule.waitForIdle()
        assertIslandBelow("home-title")
        shot("06-card-landscape.png")
        composeRule.onNodeWithTag("transfer-island-collapse")
            .performTouchInput { click(center) }
        composeRule.onNodeWithTag("transfer-island")
            .assertIsDisplayed()
        composeRule.waitForIdle()
        assertIslandBelow("home-title")
        shot("07-pill-landscape.png")
    }
}
