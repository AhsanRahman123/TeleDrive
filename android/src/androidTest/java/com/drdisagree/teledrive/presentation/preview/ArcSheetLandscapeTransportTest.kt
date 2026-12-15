package com.drdisagree.teledrive.presentation.preview

import android.content.pm.ActivityInfo
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.click
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.test.espresso.Espresso.pressBack
import com.drdisagree.teledrive.domain.model.PlayerTheme
import kotlin.math.abs
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * vc238 items 11+12, composition proof on the real Arc audio layout:
 *
 * Item 11 — in landscape (the activity really rotated, so the sheet
 * dialog sees a landscape configuration) the overflow sheet is width
 * capped, its rows scroll under the pinned track title, every row is
 * reachable, and the volume row never overlaps the Lyrics row (the
 * vc237 clip/overlap). Portrait keeps every row visible at once.
 * Timer/EQ/Queue sheets still open in landscape without a
 * double-scroll crash. Dismiss works by back, scrim and drag.
 *
 * Item 12 — on the first file (hasPrevious=false, position 02:19)
 * the pill Previous is enabled, full strength (its segment pixel
 * matches the play segment's), and fires; Next at the last file is
 * disabled with its segment equally full strength (glyph-only dim).
 */
class ArcSheetLandscapeTransportTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private class Counter {
        var previous = 0
        var next = 0
    }

    @After
    fun restoreOrientation() {
        composeRule.activity.requestedOrientation =
            ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
    }

    private fun setOrientation(landscape: Boolean) {
        composeRule.activity.requestedOrientation = if (landscape) {
            ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        } else {
            ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        }
        composeRule.waitUntil(timeoutMillis = 10_000) {
            val metrics = composeRule.activity.resources.displayMetrics
            if (landscape) metrics.widthPixels > metrics.heightPixels
            else metrics.heightPixels > metrics.widthPixels
        }
    }

    private fun state(hasPrevious: Boolean, hasNext: Boolean) = AltPlayerState(
        isPlaying = true,
        ended = false,
        buffering = false,
        // Pranto's field case: first file, 02:19 in.
        positionMs = 139_000L,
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
        hasPrevious = hasPrevious,
        hasNext = hasNext,
        lyricsState = LyricsState.None,
        lyricsPositionMs = 139_000L,
        lyricsSyncOffsetMs = 0L,
        lyricsVisibleEnabled = true,
        isFavourite = false
    )

    private fun composeArcAudio(
        counter: Counter,
        variant: PlayerTokenVariant = PlayerTokenVariant.DARK,
        hasPrevious: Boolean = false,
        hasNext: Boolean = false
    ) {
        composeRule.setContent {
            MaterialTheme {
                val tokens = playerTokens(variant)
                ArcAudioPlayerLayout(
                    state(hasPrevious, hasNext),
                    AltPlayerActions(
                        onPlayPause = { },
                        onNext = { counter.next++ },
                        onPrevious = { counter.previous++ },
                        onSeekTo = { },
                        onSeekBy = { },
                        onToggleShuffle = { },
                        onToggleRepeatAll = { },
                        onToggleRepeatOne = { },
                        onSetSpeed = { },
                        onSetVolume = { },
                        onSetSleepTimerMinutes = { },
                        onClearSleepTimer = { },
                        onToggleBackgroundPlayback = { },
                        onBack = { },
                        onSelectQueueItem = { },
                        onLyricsSourcePick = { },
                        lyricsSourceOptions = emptyList(),
                        lyricsRomanizationLanguages = emptySet(),
                        playerTheme = PlayerTheme.DARK,
                        tokens = tokens,
                        onToggleFavourite = { },
                        onShare = { },
                        onShowInfo = { },
                        onRename = { },
                        onDelete = { }
                    )
                )
            }
        }
        composeRule.waitForIdle()
    }

    private fun openOverflow() {
        composeRule.onNodeWithTag("arc-audio-overflow").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(ARC_SHEET_SCROLL_TAG).assertIsDisplayed()
    }

    private fun assertLandscapeOverflowReachable() {
        openOverflow()
        val density = composeRule.density.density
        // Sheet width bounded by the 420 dp landscape cap (the scroll
        // body spans the sheet), never the full 806 dp slab.
        val body = composeRule.onNodeWithTag(ARC_SHEET_SCROLL_TAG)
            .fetchSemanticsNode().boundsInRoot
        assertTrue(
            "sheet body width ${body.width / density}dp",
            body.width / density <= 421f
        )
        // Every row reachable by scrolling; the title stays pinned.
        composeRule.onNodeWithTag(ARC_SHEET_SCROLL_TAG)
            .performScrollToNode(hasTestTag("arc-overflow-volume"))
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("arc-overflow-volume").assertIsDisplayed()
        composeRule.onNodeWithTag("arc-overflow-background").assertIsDisplayed()
        composeRule.onNodeWithTag("arc-overflow-title").assertIsDisplayed()
        // No overlap: the volume row sits below the Lyrics row, never
        // drawn over it (the vc237 landscape defect).
        val lyrics = composeRule.onNodeWithTag("arc-overflow-lyrics")
            .fetchSemanticsNode().boundsInRoot
        val volume = composeRule.onNodeWithTag("arc-overflow-volume")
            .fetchSemanticsNode().boundsInRoot
        assertTrue(
            "volume top ${volume.top} vs lyrics bottom ${lyrics.bottom}",
            volume.top >= lyrics.bottom - 1f
        )
        // And back up: the first rows are reachable again.
        composeRule.onNodeWithTag(ARC_SHEET_SCROLL_TAG)
            .performScrollToNode(hasTestTag("arc-overflow-lyrics"))
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("arc-overflow-lyrics").assertIsDisplayed()
    }

    @Test
    fun landscapeOverflowDark() {
        setOrientation(landscape = true)
        composeArcAudio(Counter(), PlayerTokenVariant.DARK)
        assertLandscapeOverflowReachable()
    }

    @Test
    fun landscapeOverflowLight() {
        setOrientation(landscape = true)
        composeArcAudio(Counter(), PlayerTokenVariant.LIGHT)
        assertLandscapeOverflowReachable()
    }

    @Test
    fun landscapeOverflowGlass() {
        setOrientation(landscape = true)
        composeArcAudio(Counter(), PlayerTokenVariant.TRANSPARENT)
        assertLandscapeOverflowReachable()
    }

    @Test
    fun portraitOverflowAllRowsVisibleWithoutScroll() {
        setOrientation(landscape = false)
        composeArcAudio(Counter(), PlayerTokenVariant.DARK)
        openOverflow()
        // Portrait regression: every row on screen at once.
        // vc238 B truth: the row reads Favorites; "Add to playlist"
        // is an absent-by-design label.
        composeRule.onAllNodesWithText("Favorites")[0].assertIsDisplayed()
        composeRule.onNodeWithText("Add to playlist").assertDoesNotExist()
        composeRule.onNodeWithTag("arc-overflow-lyrics").assertIsDisplayed()
        composeRule.onNodeWithTag("arc-overflow-background").assertIsDisplayed()
        composeRule.onNodeWithTag("arc-overflow-volume").assertIsDisplayed()
    }

    @Test
    fun landscapeLyricsSheetFitsWindow() {
        setOrientation(landscape = true)
        composeArcAudio(Counter(), PlayerTokenVariant.DARK)
        openOverflow()
        composeRule.onNodeWithTag(ARC_SHEET_SCROLL_TAG)
            .performScrollToNode(hasTestTag("arc-overflow-lyrics"))
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("arc-overflow-lyrics").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("arc-sheet-title").assertIsDisplayed()
        // The sheet is its own window (two roots), so pin the title
        // inside the landscape window height directly.
        val title = composeRule.onNodeWithTag("arc-sheet-title")
            .fetchSemanticsNode().boundsInRoot
        assertTrue("title top ${title.top}", title.top >= 0f)
        assertTrue(
            "title bottom ${title.bottom} within window",
            title.bottom <= 1080f + 1f
        )
    }

    @Test
    fun landscapeTimerEqQueueSheetsOpenWithoutDoubleScrollCrash() {
        setOrientation(landscape = true)
        composeArcAudio(Counter(), PlayerTokenVariant.DARK)
        // Timer (internal scroll).
        composeRule.onNodeWithTag("arc-audio-timer").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(ARC_TIMER_SHEET_TAG).assertIsDisplayed()
        pressBack()
        composeRule.waitForIdle()
        // Queue (LazyColumn).
        composeRule.onNodeWithTag("arc-audio-queue-btn").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(ARC_QUEUE_SHEET_TAG).assertIsDisplayed()
        pressBack()
        composeRule.waitForIdle()
        // Equalizer (internal scroll; unavailable-session message in
        // the test, still through the scaffold).
        composeRule.onNodeWithTag("arc-audio-eq").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(ARC_EQ_SHEET_TAG).assertIsDisplayed()
        pressBack()
        composeRule.waitForIdle()
        // Speed (scaffold scroll).
        composeRule.onNodeWithTag("arc-audio-speed").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(ARC_SPEED_SHEET_TAG).assertIsDisplayed()
        pressBack()
        composeRule.waitForIdle()
    }

    @Test
    fun landscapeOverflowDismissByBack() {
        setOrientation(landscape = true)
        composeArcAudio(Counter())
        openOverflow()
        pressBack()
        composeRule.waitForIdle()
        assertEquals(
            0,
            composeRule.onAllNodesWithTag(ARC_SHEET_SCROLL_TAG)
                .fetchSemanticsNodes().size
        )
    }

    @Test
    fun landscapeOverflowDismissByScrim() {
        setOrientation(landscape = true)
        composeArcAudio(Counter())
        openOverflow()
        // Tap the scrim far from the centred, capped sheet (offset
        // from the sheet body, landing top-left of the window).
        // Tap the window's top-left corner, far from the centred
        // capped sheet: the scrim owns that point.
        val sheetBounds = composeRule
            .onAllNodesWithTag(ARC_SHEET_SCROLL_TAG)[0]
            .fetchSemanticsNode().boundsInRoot
        composeRule.onAllNodesWithTag(ARC_SHEET_SCROLL_TAG)[0]
            .performTouchInput {
                click(
                    androidx.compose.ui.geometry.Offset(
                        -sheetBounds.left + 24f,
                        -sheetBounds.top + 24f
                    )
                )
            }
        composeRule.waitForIdle()
        assertEquals(
            0,
            composeRule.onAllNodesWithTag(ARC_SHEET_SCROLL_TAG)
                .fetchSemanticsNodes().size
        )
    }

    @Test
    fun landscapeOverflowDismissByDrag() {
        setOrientation(landscape = true)
        composeArcAudio(Counter())
        openOverflow()
        composeRule.onNodeWithTag("arc-overflow-title").performTouchInput {
            swipe(
                start = center,
                end = androidx.compose.ui.geometry.Offset(center.x, center.y + 900f),
                durationMillis = 400
            )
        }
        composeRule.waitForIdle()
        assertEquals(
            0,
            composeRule.onAllNodesWithTag(ARC_SHEET_SCROLL_TAG)
                .fetchSemanticsNodes().size
        )
    }

    @Test
    fun firstFilePreviousEnabledFullStrengthAndFires() {
        setOrientation(landscape = false)
        val counter = Counter()
        composeArcAudio(counter, hasPrevious = false, hasNext = false)
        composeRule.onNodeWithTag("arc-audio-prev").assertIsEnabled()
        composeRule.onNodeWithTag("arc-audio-next").assertIsNotEnabled()
        composeRule.onNodeWithTag("arc-audio-prev").performClick()
        composeRule.waitForIdle()
        assertEquals(1, counter.previous)
        assertEquals(0, counter.next)

        // Segment strength: the Previous and Next cell corners match
        // the Play cell's fill — no whole-segment dimming anywhere.
        val image = composeRule.onNodeWithTag("arc-audio-pill").captureToImage()
        val cellWidth = image.width / 5
        fun cornerArgb(cell: Int): Int {
            val pixels = IntArray(1)
            // Cell centre horizontally, near the top edge vertically —
            // above the centred glyph, inside the segment fill.
            image.readPixels(
                pixels,
                startX = cell * cellWidth + cellWidth / 2,
                startY = (image.height * 0.1f).toInt(),
                width = 1, height = 1
            )
            return pixels[0]
        }
        val play = cornerArgb(2)
        for (cell in listOf(1, 3)) {
            val argb = cornerArgb(cell)
            for (shift in listOf(24, 16, 8, 0)) {
                val diff = abs(((argb shr shift) and 0xFF) - ((play shr shift) and 0xFF))
                assertTrue("cell $cell shift $shift diff $diff", diff <= 8)
            }
        }
        // Sanity: the sampled fill is a real colour, not transparent.
        assertTrue(((play shr 24) and 0xFF) > 0)
        assertEquals(Color(play).toArgb(), play)
    }
}
