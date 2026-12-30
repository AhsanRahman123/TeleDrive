package com.drdisagree.teledrive.presentation

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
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
 * vc279 evidence at phone width 360x806: island preset files
 * (Note 63) inside Customize — Save preset writes a named
 * preset chip, tapping it applies, Delete removes it, and
 * Export/Import file entries are present. Screenshots to
 * Pictures/vc279-evidence.
 */
class Vc279EvidenceUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @Before
    fun resetState() {
        val context = androidx.test.platform.app
            .InstrumentationRegistry.getInstrumentation()
            .targetContext
        IslandSettingsStore.update(
            context,
            IslandSettings.DEFAULT.copy(autoCollapseSeconds = 0)
        )
        File(context.filesDir, "island-presets").deleteRecursively()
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
        val dir = File("/sdcard/Pictures/vc279-evidence")
        dir.mkdirs()
        FileOutputStream(File(dir, name)).use { out ->
            bitmap.compress(
                android.graphics.Bitmap.CompressFormat.PNG, 100, out
            )
        }
    }

    @Test
    fun presetFilesSaveApplyDeleteInsideCustomize() {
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
                                    modifier = Modifier.padding(16.dp)
                                )
                            }
                        }
                    )
                }
            }
        }
        composeRule.onNodeWithTag("transfer-island-expanded")
            .assertIsDisplayed()
        composeRule.onNodeWithTag("transfer-island-customize")
            .performTouchInput { click(center) }
        composeRule.onNodeWithTag("island-customize-preview")
            .assertIsDisplayed()
        // Presets live at the panel bottom: reachable by scroll.
        composeRule.onNodeWithText("Presets (saved as files)")
            .performScrollTo()
        composeRule.onNodeWithText("Presets (saved as files)")
            .assertIsDisplayed()
        composeRule.onNodeWithTag("island-preset-save")
            .performScrollTo()
        composeRule.onNodeWithTag("island-preset-save")
            .assertIsDisplayed()
        composeRule.onNodeWithTag("island-preset-export-file")
            .performScrollTo()
        composeRule.onNodeWithTag("island-preset-export-file")
            .assertIsDisplayed()
        composeRule.onNodeWithTag("island-preset-import-file")
            .performScrollTo()
        composeRule.onNodeWithTag("island-preset-import-file")
            .assertIsDisplayed()
        composeRule.waitForIdle()
        shot("01-presets-panel.png")
        // Guardian vc279: genuine held frame. The old capture
        // waited for idle after down(), which let the press
        // settle back to the resting frame (02 was byte-equal
        // to 01). Hold the pointer down with the clock under
        // test control, advance only into the pressed
        // animation, and capture while still held.
        composeRule.mainClock.autoAdvance = false
        composeRule.onNodeWithTag("island-preset-save")
            .performTouchInput { down(center) }
        composeRule.mainClock.advanceTimeBy(160)
        shot("02-preset-save-pressed.png")
        composeRule.onNodeWithTag("island-preset-save")
            .performTouchInput { up() }
        composeRule.mainClock.autoAdvance = true
        composeRule.waitForIdle()
        // The press released as a tap: Preset 1 file saved.
        composeRule.onNodeWithTag("island-preset-Preset 1")
            .performScrollTo()
        composeRule.onNodeWithTag("island-preset-Preset 1")
            .assertIsDisplayed()
        composeRule.onNodeWithTag("island-preset-delete-Preset 1")
            .performScrollTo()
        composeRule.onNodeWithTag("island-preset-delete-Preset 1")
            .assertIsDisplayed()
        composeRule.waitForIdle()
        shot("03-preset-saved.png")
        // Apply it back, then delete it (reverse path).
        composeRule.onNodeWithTag("island-preset-Preset 1")
            .performTouchInput { click(center) }
        composeRule.onNodeWithText("Applied preset Preset 1")
            .performScrollTo()
        composeRule.onNodeWithText("Applied preset Preset 1")
            .assertIsDisplayed()
        composeRule.onNodeWithTag("island-preset-delete-Preset 1")
            .performScrollTo()
        composeRule.onNodeWithTag("island-preset-delete-Preset 1")
            .performTouchInput { click(center) }
        composeRule.waitForIdle()
        assertTrue(
            composeRule.onAllNodes(
                androidx.compose.ui.test.hasTestTag(
                    "island-preset-Preset 1"
                )
            ).fetchSemanticsNodes().isEmpty()
        )
        shot("04-preset-deleted.png")
    }
}
