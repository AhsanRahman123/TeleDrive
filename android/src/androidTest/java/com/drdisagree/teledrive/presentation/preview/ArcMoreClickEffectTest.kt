package com.drdisagree.teledrive.presentation.preview

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.media3.exoplayer.ExoPlayer
import com.drdisagree.teledrive.core.media.LyricsContent
import com.drdisagree.teledrive.domain.model.PlayerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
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
        val lyricsVisible = mutableListOf<Boolean>()
        val lyricsOffsets = mutableListOf<Long>()
        val backgroundChanges = mutableListOf<Boolean>()
        val floatingChanges = mutableListOf<Boolean>()
    }

    private fun compose(
        counter: Counter,
        withLyrics: Boolean = false,
        lyricsSyncOffsetMs: Long = 0L
    ) {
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
                            lyricsState = if (withLyrics) {
                                LyricsState.Found(
                                    LyricsContent.fromText(
                                        "[00:01.00]First fixture line\n" +
                                            "[00:05.50]Second fixture line"
                                    )!!
                                )
                            } else {
                                null
                            },
                            lyricsPositionMs = 30_000L,
                            lyricsSyncOffsetMs = lyricsSyncOffsetMs,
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
                            onSetLyricsVisible = {
                                counter.lyricsVisible += it
                            },
                            onSetLyricsSyncOffsetMs = {
                                counter.lyricsOffsets += it
                            },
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

    /**
     * Checker planted-defect gap: audio Favorites row, header Info,
     * lyrics toggle + offset steps/reset were never click-proved.
     * Every row tapped once, effect asserted; a dead row goes red.
     */
    @Test
    fun moreFavoritesInfoAndLyricsRowsFire() {
        val counter = Counter()
        compose(counter, withLyrics = true, lyricsSyncOffsetMs = 300L)

        // Favorites row opens the Favorites sheet; its row toggles.
        openMore()
        composeRule.onNodeWithTag("arc-overflow-favorites")
            .performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Tap to add to Favorites")
            .assertIsDisplayed()
        composeRule.onNodeWithText("Tap to add to Favorites")
            .performClick()
        composeRule.waitForIdle()
        assertEquals(1, counter.favourite)

        // Header Info icon fires and closes the sheet.
        openMore()
        composeRule.onNodeWithContentDescription("Properties")
            .performClick()
        composeRule.waitForIdle()
        assertEquals(1, counter.info)
        composeRule.onNodeWithTag("arc-overflow-title")
            .assertDoesNotExist()

        // Show-lyrics toggle fires once per tap, sheet stays open.
        openMore()
        composeRule.onNodeWithText("Show lyrics")
            .performScrollTo().performClick()
        composeRule.waitForIdle()
        assertEquals(listOf(false), counter.lyricsVisible)

        // Offset row expands; steps and reset fire exact values
        // from the 300ms starting offset.
        composeRule.onNodeWithText("Lyrics sync offset (all songs)")
            .performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("+0.5s").performScrollTo()
            .performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("-0.1s").performScrollTo()
            .performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Reset offset").performScrollTo()
            .performClick()
        composeRule.waitForIdle()
        assertEquals(listOf(800L, 200L, 0L), counter.lyricsOffsets)

        // Lyrics row opens the lyrics sheet with the fixture line.
        composeRule.onNodeWithTag("arc-overflow-lyrics")
            .performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("First fixture line")
            .assertIsDisplayed()
    }

    private fun composeVideo(counter: Counter) {
        composeRule.setContent {
            MaterialTheme {
                val context = LocalContext.current
                val player = remember { ExoPlayer.Builder(context).build() }
                DisposableEffect(player) {
                    onDispose { player.release() }
                }
                val session = remember { PlayerSession() }
                Box(modifier = Modifier.size(DpSize(360.dp, 800.dp))) {
                    ArcVideoControls(
                        player = player,
                        session = session,
                        hasNextFile = true,
                        queueItems = listOf("movie.mp4", "second.mp4"),
                        currentQueueIndex = 0,
                        visible = true,
                        resizeMode = PlayerResizeMode.FIT,
                        onCycleResizeMode = { },
                        onInteraction = { },
                        playerTheme = PlayerTheme.DARK,
                        title = "movie.mp4",
                        isFavourite = false,
                        onToggleFavourite = { counter.favourite++ },
                        onShare = { counter.share++ },
                        onShowInfo = { counter.info++ },
                        onRename = { counter.rename++ },
                        onDelete = { counter.delete++ },
                        backgroundPlayback = false,
                        onBackgroundPlaybackChange = {
                            counter.backgroundChanges += it
                        },
                        floatingWindow = true,
                        onFloatingWindowChange = {
                            counter.floatingChanges += it
                        }
                    )
                }
            }
        }
        composeRule.waitForIdle()
    }

    private fun openVideoMore() {
        composeRule.onNodeWithTag("arc-video-more").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("arc-video-more-panel")
            .assertIsDisplayed()
    }

    private fun cell(label: String) =
        composeRule.onNodeWithTag("arc-video-more-cell-$label")

    private fun cellActive(label: String): Boolean =
        cell(label).fetchSemanticsNode().config[
            androidx.compose.ui.semantics.SemanticsProperties
                .StateDescription
        ] == "active"

    /**
     * Checker planted-defect gap: every Arc video More cell tapped
     * once with its effect asserted (counter, sheet, label or active
     * state) — a planted dead Mirror/Share/Properties cell goes red.
     * Also pins the design fix: panel wraps its grid (not 92% of the
     * window) and last-row cells keep the fixed 4-column width.
     */
    @Test
    fun videoMoreEveryCellFiresAndGridAligns() {
        val counter = Counter()
        composeVideo(counter)
        openVideoMore()

        // Design alignment: 13 cells (vc239 Night Mode removed),
        // panel height wraps the grid
        // well under 92% of 800dp; last-row cell width == first-row.
        val density = composeRule.density.density
        val panel = composeRule.onNodeWithTag("arc-video-more-panel")
            .fetchSemanticsNode().boundsInRoot
        assertTrue(
            "panel height ${panel.height / density}dp wraps grid",
            panel.height / density < 0.92f * 800f - 40f
        )
        val firstCell = cell("Background Play")
            .fetchSemanticsNode().boundsInRoot
        val lastCell = cell("Favorites")
            .fetchSemanticsNode().boundsInRoot
        assertEquals(firstCell.width, lastCell.width, 2f)
        // Dedupe: no duplicate Favorite cell beside Favorites.
        composeRule.onAllNodesWithTag("arc-video-more-cell-Favorite")
            .assertCountEquals(0)

        // Toggle cells that keep the panel open: active state flips.
        cell("Background Play").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf(true), counter.backgroundChanges)
        cell("Floating window").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf(false), counter.floatingChanges)
        // vc239: Night Mode removed completely — no cell, no slider,
        // grid reflows with no hole (Timer follows Equalizer).
        composeRule.onAllNodesWithTag("arc-video-more-cell-Night Mode")
            .assertCountEquals(0)
        composeRule.onAllNodesWithText("Night").assertCountEquals(0)
        cell("Loop").performClick()
        composeRule.waitForIdle()
        cell("Loop all").assertIsDisplayed()
        assertTrue("shuffle inactive first", !cellActive("Shuffle"))
        cell("Shuffle").performClick()
        composeRule.waitForIdle()
        assertTrue("shuffle active after tap", cellActive("Shuffle"))

        // Mirror flips and closes the panel so the flip is visible;
        // reopening shows it active, second tap reverses.
        assertTrue("mirror inactive first", !cellActive("Mirror"))
        cell("Mirror").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("arc-video-more-panel")
            .assertDoesNotExist()
        openVideoMore()
        assertTrue("mirror active after tap", cellActive("Mirror"))
        cell("Mirror").performClick()
        composeRule.waitForIdle()
        openVideoMore()
        assertTrue("mirror reverses", !cellActive("Mirror"))

        // Sheet cells: Equalizer, Timer, AB Repeat open their
        // surfaces; Back returns to the player.
        cell("Equalizer").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(ARC_EQ_SHEET_TAG).assertIsDisplayed()
        composeRule.activity.onBackPressedDispatcher.onBackPressed()
        composeRule.waitForIdle()
        openVideoMore()
        cell("Timer").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(ARC_TIMER_SHEET_TAG)
            .assertIsDisplayed()
        composeRule.activity.onBackPressedDispatcher.onBackPressed()
        composeRule.waitForIdle()
        openVideoMore()
        cell("AB Repeat").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Set A").assertIsDisplayed()
        composeRule.activity.onBackPressedDispatcher.onBackPressed()
        composeRule.waitForIdle()

        // Host-action cells: counter fires, panel closes, reopen.
        openVideoMore()
        cell("Properties").performClick()
        composeRule.waitForIdle()
        assertEquals(1, counter.info)
        openVideoMore()
        cell("Share").performClick()
        composeRule.waitForIdle()
        assertEquals(1, counter.share)
        openVideoMore()
        cell("Delete").performClick()
        composeRule.waitForIdle()
        assertEquals(1, counter.delete)
        openVideoMore()
        cell("Rename").performClick()
        composeRule.waitForIdle()
        assertEquals(1, counter.rename)

        // Favorites opens its sheet; the sheet row toggles.
        openVideoMore()
        cell("Favorites").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Tap to add to Favorites")
            .assertIsDisplayed()
        composeRule.onNodeWithText("Tap to add to Favorites")
            .performClick()
        composeRule.waitForIdle()
        assertEquals(1, counter.favourite)
    }
}
