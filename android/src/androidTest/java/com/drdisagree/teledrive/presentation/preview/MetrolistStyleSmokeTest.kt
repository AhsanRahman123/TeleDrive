package com.drdisagree.teledrive.presentation.preview

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.drdisagree.teledrive.core.media.LyricLine
import com.drdisagree.teledrive.core.media.LyricWord
import com.drdisagree.teledrive.core.media.LyricsContent
import com.drdisagree.teledrive.domain.model.PlayerTheme
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.io.FileOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * vc265 Metrolist style composition proof at phone width (360dp):
 * giant labelled Play/Pause pill, connected action row, queue
 * sheet with chips + tinted current row, giant centred lyrics,
 * and the reverse paths (queue close, lyrics back to Playing).
 */
class MetrolistStyleSmokeTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private class Counter {
        var playPause = 0
        var next = 0
        var previous = 0
        var queuePicks = mutableListOf<Int>()
        var shuffle = 0
        var seeksAndPlay = mutableListOf<Long>()
    }

    private fun state(isPlaying: Boolean = false): AltPlayerState =
        AltPlayerState(
            isPlaying = isPlaying,
            ended = false,
            buffering = false,
            positionMs = 16_000L,
            durationMs = 161_000L,
            bufferedMs = 60_000L,
            title = "Bruises",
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
            queueItems = listOf(
                "First Song.mp3", "Bruises.mp3", "Third Song.mp3"
            ),
            currentQueueIndex = 1,
            folderName = "Tina Kitsune",
            hasPrevious = true,
            hasNext = true,
            lyricsState = LyricsState.Found(
                LyricsContent(
                    lines = listOf(
                        LyricLine(0L, "I've spent 22 years of my life"),
                        LyricLine(
                            10_000L,
                            "Trying not to freak out",
                            words = listOf(
                                LyricWord(10_000L, 12_000L, "Trying "),
                                LyricWord(12_000L, 14_000L, "not "),
                                LyricWord(14_000L, 16_000L, "to "),
                                LyricWord(16_000L, 20_000L, "freak out")
                            )
                        ),
                        LyricLine(20_000L, "I go through six moods")
                    ),
                    synced = true
                )
            ),
            lyricsPositionMs = 16_000L,
            lyricsSyncOffsetMs = 0L,
            lyricsVisibleEnabled = true
        )

    @androidx.compose.runtime.Composable
    private fun actions(counter: Counter): AltPlayerActions =
        AltPlayerActions(
            onPlayPause = { counter.playPause++ },
            onNext = { counter.next++ },
            onPrevious = { counter.previous++ },
            onSeekTo = { },
            onSeekToAndPlay = { counter.seeksAndPlay += it },
            onSeekBy = { },
            onToggleShuffle = { counter.shuffle++ },
            onToggleRepeatAll = { },
            onToggleRepeatOne = { },
            onSetSpeed = { },
            onSetVolume = { },
            onSetSleepTimerMinutes = { },
            onClearSleepTimer = { },
            onToggleBackgroundPlayback = { },
            onBack = { },
            onSelectQueueItem = { counter.queuePicks += it },
            onLyricsSourcePick = { },
            lyricsSourceOptions = listOf("LRCLIB"),
            lyricsRomanizationLanguages = emptySet(),
            playerTheme = PlayerTheme.DARK,
            tokens = playerTokens(PlayerTheme.DARK, true)
        )

    @Test
    fun nowPlayingLabelledPillAndTransportFire() {
        val counter = Counter()
        composeRule.setContent {
            MaterialTheme {
                Box(Modifier.requiredSize(360.dp, 740.dp)) {
                    AltPlayerMetrolist(state(), actions(counter))
                }
            }
        }
        composeRule.onNodeWithText("Play").assertIsDisplayed()
        composeRule.onNodeWithTag("metrolist-play-pill").performClick()
        composeRule.onNodeWithTag("metrolist-prev").performClick()
        composeRule.onNodeWithTag("metrolist-next").performClick()
        assertEquals(1, counter.playPause)
        assertEquals(1, counter.previous)
        assertEquals(1, counter.next)
        composeRule.onNodeWithTag("metrolist-action-row")
            .assertIsDisplayed()
        saveEvidenceScreenshot("01-now-playing.png")
    }

    @Test
    fun playingShowsPauseLabel() {
        val counter = Counter()
        composeRule.setContent {
            MaterialTheme {
                Box(Modifier.requiredSize(360.dp, 740.dp)) {
                    AltPlayerMetrolist(state(isPlaying = true), actions(counter))
                }
            }
        }
        composeRule.onNodeWithText("Pause").assertIsDisplayed()
    }

    @Test
    fun queueSheetChipsPickAndClose() {
        val counter = Counter()
        composeRule.setContent {
            MaterialTheme {
                Box(Modifier.requiredSize(360.dp, 740.dp)) {
                    AltPlayerMetrolist(state(), actions(counter))
                }
            }
        }
        composeRule.onNodeWithTag("metrolist-action-0").performClick()
        composeRule.onNodeWithTag("metrolist-queue-sheet")
            .assertIsDisplayed()
        composeRule.onNodeWithText("3 tracks · 2 of 3").assertIsDisplayed()
        composeRule.onNodeWithTag("queue-row-current").assertIsDisplayed()
        // Up next hides the played row, keeps current + next.
        composeRule.onNodeWithTag("metrolist-queue-chip-UP_NEXT")
            .performClick()
        composeRule.onAllNodesWithText("First Song").assertCountEquals(0)
        composeRule.onNodeWithTag("queue-row-2").performClick()
        assertEquals(listOf(2), counter.queuePicks)
        saveEvidenceScreenshot("02-queue-sheet.png")
        composeRule.onNodeWithTag("metrolist-queue-close").performClick()
        composeRule.onNodeWithText("Play").assertIsDisplayed()
    }

    @Test
    fun lyricsViewAndBackToPlaying() {
        val counter = Counter()
        composeRule.setContent {
            MaterialTheme {
                Box(Modifier.requiredSize(360.dp, 740.dp)) {
                    AltPlayerMetrolist(state(), actions(counter))
                }
            }
        }
        composeRule.onNodeWithTag("metrolist-lyrics-toggle")
            .performClick()
        composeRule.onNodeWithTag("metrolist-lyrics-lines")
            .assertIsDisplayed()
        composeRule.onNodeWithText("I've spent 22 years of my life")
            .assertIsDisplayed()
        // Transport stays under the lyrics.
        composeRule.onNodeWithText("Play").assertIsDisplayed()
        saveEvidenceScreenshot("03-lyrics.png")
        composeRule.onNodeWithTag("metrolist-playing-toggle")
            .performClick()
        composeRule.onNodeWithTag("metrolist-cover").assertIsDisplayed()
    }

    @Test
    fun landscapeRendersCoverAndPill() {
        val counter = Counter()
        composeRule.setContent {
            MaterialTheme {
                Box(Modifier.requiredSize(740.dp, 360.dp)) {
                    AltPlayerMetrolist(state(), actions(counter))
                }
            }
        }
        composeRule.onNodeWithTag("metrolist-cover").assertIsDisplayed()
        composeRule.onNodeWithText("Play").assertIsDisplayed()
        saveEvidenceScreenshot("04-landscape.png")
    }

    private fun saveEvidenceScreenshot(name: String) {
        val bitmap = composeRule.onRoot().captureToImage()
            .asAndroidBitmap()
        assertTrue(bitmap.width > 0 && bitmap.height > 0)
        val context = InstrumentationRegistry.getInstrumentation()
            .targetContext
        val dir = File(context.externalCacheDir, "metrolist-evidence")
        dir.mkdirs()
        val file = File(dir, name)
        FileOutputStream(file).use { stream ->
            bitmap.compress(
                android.graphics.Bitmap.CompressFormat.PNG, 100, stream
            )
        }
        assertTrue(file.exists() && file.length() > 0)
        println("MetrolistStyle[screenshot] $name path=${file.absolutePath}")
    }

    /**
     * vc270: header count "2/3 Tina Kitsune" and tapping a synced
     * lyric line seeks AND plays that part.
     */
    @Test
    fun headerCountAndTapLyricLineSeeksAndPlays() {
        val counter = Counter()
        composeRule.setContent {
            MaterialTheme {
                Box(Modifier.requiredSize(360.dp, 740.dp)) {
                    AltPlayerMetrolist(state(), actions(counter))
                }
            }
        }
        composeRule.onNodeWithText("2/3 Tina Kitsune").assertIsDisplayed()
        composeRule.onNodeWithTag("metrolist-lyrics-toggle").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(
            "I go through six moods", substring = true
        ).performClick()
        composeRule.waitForIdle()
        assertEquals(listOf(20_000L), counter.seeksAndPlay)
        saveEvidenceScreenshot("06-lyrics-tap-count.png")
    }
}
