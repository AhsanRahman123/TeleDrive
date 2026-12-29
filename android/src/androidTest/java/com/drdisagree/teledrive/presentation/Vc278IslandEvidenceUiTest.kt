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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.unit.dp
import com.drdisagree.teledrive.presentation.components
    .DesktopScrollEdgeControls
import com.drdisagree.teledrive.presentation.island.IslandSettings
import com.drdisagree.teledrive.presentation.island.IslandSettingsStore
import com.drdisagree.teledrive.presentation.transfers
    .TransferBubbleSummary
import com.drdisagree.teledrive.presentation.transfers
    .TransferDirectionCounts
import com.drdisagree.teledrive.presentation.transfers
    .TransferProgressCounts
import java.io.File
import java.io.FileOutputStream
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/**
 * vc278 island evidence at phone width 360x806: reserved
 * band keeps title/search/Sort clear of pill and card,
 * Customize preview truth, pause/cancel exits, pressed
 * pill/card feedback follows the rounded shape (Note 31),
 * smaller scroll pill. Screenshots to Pictures/vc278-evidence.
 */
class Vc278IslandEvidenceUiTest {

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
        overallProgress = 0.4f,
        uploadingActive = 1,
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
        val dir = File("/sdcard/Pictures/vc278-evidence")
        dir.mkdirs()
        FileOutputStream(File(dir, name)).use { out ->
            bitmap.compress(
                android.graphics.Bitmap.CompressFormat.PNG, 100, out
            )
        }
    }

    private fun host() {
        composeRule.setContent {
            MaterialTheme {
                Box(
                    Modifier
                        .size(width = 360.dp, height = 806.dp)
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
                            Column(Modifier.fillMaxSize()) {
                                Text(
                                    "Pranto Drive",
                                    modifier = Modifier
                                        .padding(16.dp)
                                        .testTag("home-title")
                                )
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp)
                                        .height(48.dp)
                                        .background(Color(0xFFE8E8E8))
                                        .testTag("search-row"),
                                    contentAlignment =
                                        Alignment.CenterStart
                                ) {
                                    Text(
                                        "Search    Sort",
                                        modifier = Modifier
                                            .padding(start = 12.dp)
                                    )
                                }
                                val listState =
                                    rememberLazyListState()
                                DesktopScrollEdgeControls(
                                    state = listState,
                                    modifier = Modifier
                                        .padding(16.dp)
                                )
                            }
                        }
                    )
                }
            }
        }
    }

    private fun assertClear(tag: String) {
        val island = composeRule.onNodeWithTag("island-overlay")
            .fetchSemanticsNode().boundsInRoot
        val other = composeRule.onNodeWithTag(tag)
            .fetchSemanticsNode().boundsInRoot
        assertTrue(
            "$tag top ${other.top} under island ${island.bottom}",
            other.top >= island.bottom - 1f
        )
    }

    @Test
    fun bandKeepsTitleSearchClearAndExitsWork() {
        host()
        composeRule.onNodeWithTag("transfer-island-expanded")
            .assertIsDisplayed()
        composeRule.waitForIdle()
        assertClear("home-title")
        assertClear("search-row")
        // Pause/cancel + Customize + X exits present (Note 56).
        composeRule.onNodeWithTag("island-transfers-pause-all")
            .assertIsDisplayed()
        composeRule.onNodeWithTag("island-transfers-cancel-all")
            .assertIsDisplayed()
        composeRule.onNodeWithTag("transfer-island-customize")
            .assertIsDisplayed()
        composeRule.onNodeWithTag("transfer-island-hide-dot")
            .assertIsDisplayed()
        shot("01-card-band-clear.png")
        // Customize preview truth (Note 58).
        composeRule.onNodeWithTag("transfer-island-customize")
            .performTouchInput { click(center) }
        composeRule.onNodeWithTag("island-customize-preview")
            .assertIsDisplayed()
        // Liquid frost is a later slider row: scroll the
        // customize panel to it (reachable, not clipped dead).
        composeRule.onNodeWithText("Liquid frost", substring = true)
            .performScrollTo()
        composeRule.onNodeWithText("Liquid frost", substring = true)
            .assertIsDisplayed()
        shot("02-customize-preview.png")
        composeRule.onNodeWithTag("transfer-island-customize")
            .performTouchInput { click(center) }
        // Pressed card button: rounded feedback only.
        composeRule.onNodeWithTag("island-transfers-pause-all")
            .performTouchInput { down(center) }
        composeRule.waitForIdle()
        shot("03-card-button-pressed.png")
        composeRule.onNodeWithTag("island-transfers-pause-all")
            .performTouchInput { up() }
        // Collapse to pill: still clear, pause in pill.
        composeRule.onNodeWithTag("transfer-island-collapse")
            .performTouchInput { click(center) }
        composeRule.onNodeWithTag("transfer-island")
            .assertIsDisplayed()
        composeRule.onNodeWithTag("transfer-pill-pause")
            .assertIsDisplayed()
        composeRule.waitForIdle()
        Thread.sleep(600)
        composeRule.waitForIdle()
        assertClear("home-title")
        assertClear("search-row")
        shot("04-pill-band-clear.png")
        // Pressed pill follows pill shape.
        composeRule.onNodeWithTag("transfer-island")
            .performTouchInput { down(center) }
        composeRule.waitForIdle()
        shot("05-pill-pressed.png")
        composeRule.onNodeWithTag("transfer-island")
            .performTouchInput { up() }
        // Smaller scroll pill visual, touch halves intact.
        val pill = composeRule.onNodeWithTag("scroll-edge-pill")
            .fetchSemanticsNode().boundsInRoot
        val pillHeightDp = pill.height / composeRule.density.density
        assertTrue(
            "scroll pill height ${pillHeightDp}dp",
            pillHeightDp <= 50f
        )
    }
}
