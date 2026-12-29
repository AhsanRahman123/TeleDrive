package com.drdisagree.teledrive.presentation

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.drdisagree.teledrive.presentation.island.IslandSettings
import com.drdisagree.teledrive.presentation.island.IslandSettingsStore
import com.drdisagree.teledrive.presentation.preview.BackgroundPlaybackController
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/**
 * vc273 slice A instrumented proofs: stay-expanded across
 * next, seek slider ownership, numeric readouts, picker
 * form, hidden-dot tap area, compact card minimum.
 * Coordinate touches only (vc270 lesson).
 */
class IslandVc273UiTest {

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
        IslandCustomizeScroll.portraitState
            .dispatchRawDelta(-100_000f)
    }

    private fun park(
        controller: BackgroundPlaybackController,
        fileId: String,
        title: String,
        seek: (Long) -> Unit = {}
    ) {
        controller.park(
            BackgroundPlaybackController.ParkedPlayback(
                fileId = fileId,
                title = title,
                isAudio = true,
                player = Any(),
                isPlaying = { true },
                play = { },
                pause = { },
                release = { },
                currentPositionMs = { 30_000L },
                seekToMs = seek,
                durationMs = { 200_000L },
                volume = { 0.8f },
                setVolume = { }
            )
        )
    }

    private fun summary() =
        com.drdisagree.teledrive.presentation.transfers
            .TransferBubbleSummary(
                hasUnfinishedWork = true,
                counts = com.drdisagree.teledrive.presentation
                    .transfers.TransferProgressCounts(),
                overallProgress = 0.5f,
                uploadingActive = 1,
                uploadingSpeedBytesPerSecond = 1000,
                uploadingTransferredBytes = 500,
                uploadingTotalBytes = 1000,
                downloadingActive = 0,
                downloadingSpeedBytesPerSecond = 0,
                downloadingTransferredBytes = 0,
                downloadingTotalBytes = 0,
                queuedCount = 0, pausedCount = 0,
                uploadedTotalBytes = 0, downloadedTotalBytes = 0,
                anyRunning = true, anyQueued = false,
                runningCount = 1
            )

    @Test
    fun expandedStaysExpandedAcrossNext() {
        val controller = BackgroundPlaybackController()
        park(controller, "file-a", "Artist One - Song One.mp3")
        controller.registerAdvanceHandler(
            com.drdisagree.teledrive.presentation.preview
                .QueueAdvanceHandler(
                    queueFileIds = setOf("file-a", "file-b"),
                    currentFileId = { controller.parked?.fileId },
                    advance = {
                        park(
                            controller, "file-b",
                            "Artist Two - Song Two.mp3"
                        )
                        com.drdisagree.teledrive.presentation
                            .preview.AdvanceOutcome.ADVANCED
                    },
                    // vc273 point 14: next is greyed/disabled
                    // when the handler reports no next; this
                    // queue has one.
                    hasNext = { controller.parked?.fileId == "file-a" },
                    hasPrevious = { controller.parked?.fileId == "file-b" }
                )
            )
        composeRule.setContent {
            MaterialTheme {
                Box(Modifier.size(DpSize(360.dp, 800.dp))) {
                    IslandPlayer(
                        controller = controller,
                        playerStyle = "ARC",
                        onOpen = {}
                    )
                }
            }
        }
        composeRule.onNodeWithTag("island-pill")
            .performTouchInput { click(center) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("island-expanded")
            .assertIsDisplayed()
        // Next from expanded: must stay expanded (point 3).
        composeRule.onNodeWithTag("mini-player-next")
            .performTouchInput { click(center) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("island-expanded")
            .assertIsDisplayed()
        composeRule.onAllNodesWithTag("island-pill")
            .assertCountEquals(0)
        composeRule.onNodeWithText("Song Two").assertIsDisplayed()
        composeRule.onNodeWithTag(
            "island-artist", useUnmergedTree = true
        ).assertIsDisplayed()
        composeRule.onNodeWithText("Artist Two")
            .assertIsDisplayed()
    }

    @Test
    fun seekDragOwnsGestureAndDoesNotFlipPage() {
        val controller = BackgroundPlaybackController()
        var seekTarget: Long? = null
        park(controller, "file-a", "Song.mp3") { seekTarget = it }
        composeRule.setContent {
            MaterialTheme {
                Box(Modifier.size(DpSize(360.dp, 800.dp))) {
                    IslandPlayer(
                        controller = controller,
                        playerStyle = "ARC",
                        onOpen = {},
                        transferSummary = summary()
                    )
                }
            }
        }
        // Auto-pop lands on transfers; go to media page.
        composeRule.onNodeWithTag("island-dot-media")
            .performTouchInput { click(center) }
        composeRule.waitForIdle()
        // Slow horizontal drag across the seek bar.
        composeRule.onNodeWithTag("mini-player-seek")
            .performTouchInput {
                swipe(
                    Offset(width * 0.25f, height * 0.5f),
                    Offset(width * 0.85f, height * 0.5f),
                    900L
                )
            }
        composeRule.waitForIdle()
        // Still on media, seek committed near the finger.
        composeRule.onNodeWithTag("mini-player-seek")
            .assertIsDisplayed()
        composeRule.onAllNodesWithTag("island-transfers-tab")
            .assertCountEquals(0)
        assertTrue(
            "seek committed: $seekTarget",
            (seekTarget ?: 0L) > 100_000L
        )
        // Volume + seek numeric readouts visible.
        composeRule.onNodeWithTag("island-volume-value")
            .assertIsDisplayed()
        composeRule.onNodeWithTag("island-seek-value")
            .assertIsDisplayed()
    }

    @Test
    fun customizeReadoutsPickerAndCompactCard() {
        val controller = BackgroundPlaybackController()
        park(controller, "file-a", "Song.mp3")
        val context = androidx.test.platform.app
            .InstrumentationRegistry.getInstrumentation()
            .targetContext
        IslandSettingsStore.update(
            context,
            IslandSettings.DEFAULT.copy(
                autoCollapseSeconds = 0,
                cardWidthPercent = 55f,
                cardScalePercent = 60f,
                opacityPercent = 80f
            )
        )
        composeRule.setContent {
            MaterialTheme {
                Box(Modifier.size(DpSize(360.dp, 800.dp))) {
                    IslandPlayer(
                        controller = controller,
                        playerStyle = "ARC",
                        onOpen = {}
                    )
                }
            }
        }
        composeRule.onNodeWithTag("island-pill")
            .performTouchInput { click(center) }
        composeRule.waitForIdle()
        // vc278 card width floor 80%/240dp: a 55% setting is
        // clamped so every control stays reachable; card is
        // still under full 360dp width.
        val card = composeRule.onNodeWithTag("island-expanded")
            .fetchSemanticsNode().boundsInRoot
        // boundsInRoot is pixels; compare in dp.
        val cardWidthDp = card.width / composeRule.density.density
        assertTrue(
            "compact card width ${cardWidthDp}dp",
            cardWidthDp in 240f..330f
        )
        composeRule.onNodeWithTag("island-customize")
            .performTouchInput { click(center) }
        composeRule.waitForIdle()
        // Every slider readout present with its unit.
        for (tag in listOf(
            "island-set-thickness-value",
            "island-set-cardwidth-value",
            "island-set-cardscale-value",
            "island-set-opacity-value"
        )) {
            composeRule.onNodeWithTag(tag).performScrollTo()
            composeRule.onNodeWithTag(tag).assertIsDisplayed()
        }
        // Opacity readout 80% (picker transparency may also
        // read 80%; at least one must be displayed).
        assertTrue(
            composeRule.onAllNodesWithText("80%")
                .fetchSemanticsNodes().isNotEmpty()
        )
        composeRule.onAllNodesWithText("80%")[0]
            .assertIsDisplayed()
        // Picker form: SV square + hue + hex display.
        composeRule.onNodeWithContentDescription(
            "Saturation and brightness square"
        ).performScrollTo()
        composeRule.onNodeWithContentDescription(
            "Saturation and brightness square"
        ).assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Hue slider")
            .performScrollTo()
        composeRule.onNodeWithContentDescription("Hue slider")
            .assertIsDisplayed()
        composeRule.onNodeWithText("#FFFFFF").performScrollTo()
        composeRule.onNodeWithText("#FFFFFF").assertIsDisplayed()
        // Picking a shade applies CUSTOM live + recent saved.
        composeRule.onNodeWithContentDescription(
            "Background shade 8"
        ).performScrollTo()
        composeRule.onNodeWithContentDescription(
            "Background shade 8"
        ).performTouchInput { click(center) }
        composeRule.waitForIdle()
        assertEquals(
            com.drdisagree.teledrive.presentation.island
                .IslandAppearance.CUSTOM,
            IslandSettingsStore.settings.value.appearance
        )
        assertTrue(
            IslandSettingsStore.settings.value
                .recentColors.isNotEmpty()
        )
    }

    @Test
    fun hiddenDotTinyVisualFullTapArea() {
        val controller = BackgroundPlaybackController()
        park(controller, "file-a", "Song.mp3")
        controller.hideMiniBar()
        composeRule.setContent {
            MaterialTheme {
                Box(Modifier.size(DpSize(360.dp, 800.dp))) {
                    MiniPlayerShowPill(
                        controller = controller, navVisible = false
                    )
                }
            }
        }
        val tap = composeRule.onNodeWithTag("island-hidden-dot")
            .fetchSemanticsNode().boundsInRoot
        val visual = composeRule
            .onNodeWithTag(
                "island-hidden-dot-visual", useUnmergedTree = true
            )
            .fetchSemanticsNode().boundsInRoot
        // boundsInRoot is pixels; compare in dp.
        val density = composeRule.density.density
        assertTrue(
            "tap area $tap", tap.width / density >= 44f
        )
        assertTrue(
            "visual $visual", visual.width / density <= 14f
        )
        composeRule.onNodeWithTag("island-hidden-dot")
            .performTouchInput { click(center) }
        composeRule.waitForIdle()
        assertTrue(!controller.miniBarHidden)
    }
}
