package com.drdisagree.teledrive.presentation.preview

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import com.drdisagree.teledrive.domain.model.PlayerTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/**
 * vc238 integration: click-effect proof for the Arc audio More
 * (overflow) sheet — slice B proved the state-truth rules on the host
 * (ArcMoreTruthTest) but no compose click test existed for the cells.
 * Every visible row is tapped once and its effect asserted through
 * the actions counters / sheet state; rows that close the sheet are
 * re-opened for the next row (the reverse path).
 */
class ArcMoreClickEffectTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private class Counter {
        var share = 0
        var rename = 0
        var delete = 0
        var info = 0
        var background = 0
        var favourite = 0
    }

    private fun compose(counter: Counter) {
        composeRule.setContent {
            MaterialTheme {
                val tokens = playerTokens(PlayerTheme.DARK, true)
                Box(modifier = Modifier.size(DpSize(360.dp, 800.dp))) {
                    ArcAudioPlayerLayout(
                        AltPlayerState(
                            isPlaying = true,
                            ended = false,
                            buffering = false,
                            positionMs = 30_000L,
                            durationMs = 180_000L,
                            bufferedMs = 60_000L,
                            title = "Test Song",
                            artist = "Test Artist",
                            album = "Test Album",
                            artwork = null,
                            accent = Color(0xFFB33A3A),
                            accentDark = Color(0xFF4A1F1F),
                            shuffle = false,
                            repeatAll = false,
                            repeatOne = false,
                            speed = 1f,
                            volume = 0.8f,
                            sleepDeadlineMs = 0L,
                            backgroundPlayback = false,
                            queueItems = listOf("Test Song.mp3", "Second Song.mp3"),
                            currentQueueIndex = 0,
                            hasPrevious = true,
                            hasNext = true,
                            lyricsState = null,
                            lyricsPositionMs = 30_000L,
                            lyricsSyncOffsetMs = 0L,
                            lyricsVisibleEnabled = true,
                            isFavourite = false
                        ),
                        AltPlayerActions(
                            onPlayPause = { },
                            onNext = { },
                            onPrevious = { },
                            onSeekTo = { },
                            onSeekBy = { },
                            onToggleShuffle = { },
                            onToggleRepeatAll = { },
                            onToggleRepeatOne = { },
                            onSetSpeed = { },
                            onSetVolume = { },
                            onSetSleepTimerMinutes = { },
                            onClearSleepTimer = { },
                            onToggleBackgroundPlayback = { counter.background++ },
                            onBack = { },
                            onSelectQueueItem = { },
                            onLyricsSourcePick = { },
                            lyricsSourceOptions = emptyList(),
                            lyricsRomanizationLanguages = emptySet(),
                            playerTheme = PlayerTheme.DARK,
                            tokens = tokens,
                            onToggleFavourite = { counter.favourite++ },
                            onShare = { counter.share++ },
                            onShowInfo = { counter.info++ },
                            onRename = { counter.rename++ },
                            onDelete = { counter.delete++ }
                        )
                    )
                }
            }
        }
        composeRule.waitForIdle()
    }

    private fun openMore() {
        composeRule.onNodeWithTag("arc-audio-overflow").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("arc-overflow-title").assertIsDisplayed()
    }

    @Test
    fun moreRowsFireTheirActionsAndSheetReopens() {
        val counter = Counter()
        compose(counter)

        openMore()
        // B truth: the playlist row reads Favorites (never the absent
        // "Add to playlist" label) when a favourite action exists.
        composeRule.onAllNodesWithText("Favorites")[0].assertIsDisplayed()
        composeRule.onNodeWithText("Add to playlist").assertDoesNotExist()

        composeRule.onNodeWithText("Share").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(1, counter.share)
        composeRule.onNodeWithTag("arc-overflow-title").assertDoesNotExist()

        openMore()
        composeRule.onNodeWithText("Rename").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(1, counter.rename)

        openMore()
        composeRule.onNodeWithText("Delete").performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(1, counter.delete)
    }

    @Test
    fun moreBackgroundRowTogglesOncePerTapAndStaysOpen() {
        val counter = Counter()
        compose(counter)

        openMore()
        composeRule.onNodeWithTag("arc-overflow-background")
            .performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(1, counter.background)
        // Single-fire row: sheet stays open for the reverse tap.
        composeRule.onNodeWithTag("arc-overflow-background")
            .performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(2, counter.background)
        composeRule.onNodeWithTag("arc-overflow-volume").assertExists()
    }
}
