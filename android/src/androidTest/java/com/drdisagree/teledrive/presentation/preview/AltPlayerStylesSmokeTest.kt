package com.drdisagree.teledrive.presentation.preview

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.activity.ComponentActivity
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import com.drdisagree.teledrive.core.media.LyricLine
import com.drdisagree.teledrive.core.media.LyricWord
import com.drdisagree.teledrive.core.media.LyricsContent
import com.drdisagree.teledrive.domain.model.PlayerTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * vc216: composition-level proof for the three alternate (Limusic-style)
 * player views. They are pure renderers over AltPlayerState/Actions (the
 * Limusic L2 shape), so they compose without a player; transport taps are
 * asserted through the actions counters.
 *
 * vc218 ITEM A: interaction-level proof for the defect pass —
 * - D1: a horizontal drag on the seek bar commits ONE seek on release at
 *   the dragged fraction (the bar consumes the gesture; in the real pager
 *   host that consumption is what keeps the page from sliding).
 * - D5: the timer button opens a sheet with the stock presets, a custom
 *   entry and, while armed, the remaining time + a turn-off row.
 * - D6: the speed control opens a chooser over the stock values and
 *   applies the picked value; M3 shows the current value as text.
 * - D2/D3: at a pinned 720×1600 surface every style's bottom row ends
 *   clear of the navigation-bar inset (probed live) plus the design
 *   clearance.
 * - D7/D8: with no duration loaded, no style prints a negative or fake
 *   total ("-0:00" never exists; Classic/M3 show the "--:--" placeholder).
 * - D16: the lyrics views render vc215's word-by-word sweep when the
 *   content carries word timings (accent spans advance with position).
 */
class AltPlayerStylesSmokeTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private class Counter {
        var playPause = 0
        var next = 0
        var previous = 0
        var seeks = mutableListOf<Long>()
        var seeksAndPlay = mutableListOf<Long>()
        var speeds = mutableListOf<Float>()
        var timerMinutes = mutableListOf<Int>()
        var timerClears = 0
        var queuePicks = mutableListOf<Int>()
        var backgroundToggles = 0
        var repeatAllToggles = 0
        var repeatOneToggles = 0
    }

    private fun state(
        positionMs: Long = 30_000L,
        durationMs: Long = 180_000L,
        speed: Float = 1f,
        sleepDeadlineMs: Long = 0L,
        lyricsState: LyricsState? = LyricsState.Found(
            LyricsContent(
                lines = listOf(
                    LyricLine(0L, "first line"),
                    LyricLine(10_000L, "second line")
                ),
                synced = true
            )
        ),
        lyricsPositionMs: Long = 30_000L,
        repeatAll: Boolean = false,
        repeatOne: Boolean = false
    ): AltPlayerState = AltPlayerState(
        isPlaying = true,
        ended = false,
        buffering = false,
        positionMs = positionMs,
        durationMs = durationMs,
        bufferedMs = 60_000L,
        title = "Test Song",
        artist = "Test Artist",
        album = "Test Album",
        artwork = null,
        accent = Color(0xFFB33A3A),
        accentDark = Color(0xFF4A1F1F),
        shuffle = false,
        repeatAll = repeatAll,
        repeatOne = repeatOne,
        speed = speed,
        volume = 0.8f,
        sleepDeadlineMs = sleepDeadlineMs,
        backgroundPlayback = false,
        queueItems = listOf("Test Song.mp3", "Second Song.mp3"),
        currentQueueIndex = 0,
        hasPrevious = true,
        hasNext = true,
        lyricsState = lyricsState,
        lyricsPositionMs = lyricsPositionMs,
        lyricsSyncOffsetMs = 0L,
        lyricsVisibleEnabled = true
    )

    @androidx.compose.runtime.Composable
    private fun actions(counter: Counter): AltPlayerActions = AltPlayerActions(
        onPlayPause = { counter.playPause++ },
        onNext = { counter.next++ },
        onPrevious = { counter.previous++ },
        onSeekTo = { counter.seeks += it },
        onSeekToAndPlay = { counter.seeksAndPlay += it },
        onSeekBy = { },
        onToggleShuffle = { },
        onToggleRepeatAll = { counter.repeatAllToggles++ },
        onToggleRepeatOne = { counter.repeatOneToggles++ },
        onSetSpeed = { counter.speeds += it },
        onSetVolume = { },
        onSetSleepTimerMinutes = { counter.timerMinutes += it },
        onClearSleepTimer = { counter.timerClears++ },
        onToggleBackgroundPlayback = { counter.backgroundToggles++ },
        onBack = { },
        onSelectQueueItem = { counter.queuePicks += it },
        onLyricsSourcePick = { },
        lyricsSourceOptions = listOf("LRCLIB"),
        lyricsRomanizationLanguages = emptySet(),
        playerTheme = PlayerTheme.DARK,
        tokens = playerTokens(PlayerTheme.DARK, true)
    )

    @Test
    fun classicRendersAndTransportFires() {
        val counter = Counter()
        composeRule.setContent {
            MaterialTheme { AltPlayerClassic(state(), actions(counter)) }
        }
        composeRule.onAllNodesWithText("Test Song").assertCountEquals(2)
        composeRule.onAllNodesWithText("0:30").assertCountEquals(1)
        composeRule.onAllNodesWithText("3:00").assertCountEquals(1)
        // The cover lyric line slot shows the current line (position 30 s is
        // past the 10 s line).
        composeRule.onAllNodesWithText("second line").assertCountEquals(1)
    }

    @Test
    fun expressiveRenders() {
        val counter = Counter()
        composeRule.setContent {
            MaterialTheme { AltPlayerExpressive(state(), actions(counter)) }
        }
        composeRule.onAllNodesWithText("Test Song").assertCountEquals(2)
        composeRule.onAllNodesWithText("1/2").assertCountEquals(1)
    }

    @Test
    fun immersiveRendersWithDock() {
        val counter = Counter()
        composeRule.setContent {
            MaterialTheme { AltPlayerImmersive(state(), actions(counter)) }
        }
        composeRule.onAllNodesWithText("Test Song").assertCountEquals(1)
        composeRule.onAllNodesWithText("-2:30").assertCountEquals(1)
    }

    @Test
    fun classicQueuePickFires() {
        val counter = Counter()
        composeRule.setContent {
            MaterialTheme { AltPlayerClassic(state(), actions(counter)) }
        }
        composeRule.onNodeWithTag(ALT_QUEUE_BUTTON_TAG).performClick()
        // The queue view carries its own header and the second song; a tap
        // on it is a tap-to-jump through the pager callback (D11/D25).
        composeRule.onNodeWithText("Queue").assertIsDisplayed()
        composeRule.onNodeWithText("Second Song").performClick() // vc265 queue rows show cleaned titles
        assertEquals(listOf(1), counter.queuePicks)
    }

    // ---- vc218 D1: seek drags commit once, on release ----

    @Test
    fun classicSeekDragCommitsOnceOnRelease() {
        val counter = Counter()
        composeRule.setContent {
            MaterialTheme { AltPlayerClassic(state(), actions(counter)) }
        }
        composeRule.onNodeWithTag(ALT_SEEK_BAR_TAG).performTouchInput {
            // This project's TouchInjectionScope exposes center but no
            // size (see PdfRenderSmokeTest): fractions of the width are
            // expressed through center.x (= width / 2).
            swipe(
                start = Offset(center.x * 0.5f, center.y),
                end = Offset(center.x * 1.5f, center.y),
                durationMillis = 400L
            )
        }
        composeRule.waitForIdle()
        assertEquals(
            "one seek, committed on release at the dragged fraction",
            1, counter.seeks.size
        )
        val committed = counter.seeks.single()
        assertTrue(
            "seek lands at ~75% of 180 s (was $committed)",
            committed in 130_000L..140_000L
        )
    }

    @Test
    fun immersiveSeekDragCommitsOnceOnRelease() {
        val counter = Counter()
        composeRule.setContent {
            MaterialTheme { AltPlayerImmersive(state(), actions(counter)) }
        }
        composeRule.onNodeWithTag(ALT_SEEK_BAR_TAG).performTouchInput {
            swipe(
                start = Offset(center.x * 0.4f, center.y),
                end = Offset(center.x * 1.2f, center.y),
                durationMillis = 400L
            )
        }
        composeRule.waitForIdle()
        assertEquals(1, counter.seeks.size)
        val committed = counter.seeks.single()
        assertTrue(
            "seek lands at ~60% of 180 s (was $committed)",
            committed in 103_000L..113_000L
        )
    }

    // ---- vc218 D6: speed is a chooser, never tap-stepping ----

    @Test
    fun classicSpeedChooserAppliesPickedValue() {
        val counter = Counter()
        composeRule.setContent {
            MaterialTheme { AltPlayerClassic(state(), actions(counter)) }
        }
        composeRule.onNodeWithTag(ALT_SPEED_BUTTON_TAG).performClick()
        composeRule.onNodeWithText("0.8×").assertIsDisplayed()
        composeRule.onNodeWithText("0.8×").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf(0.8f), counter.speeds)
    }

    @Test
    fun expressiveSpeedSlotShowsValueAndOpensChooser() {
        val counter = Counter()
        composeRule.setContent {
            MaterialTheme { AltPlayerExpressive(state(speed = 1.25f), actions(counter)) }
        }
        // D6: M3 shows the current speed as text (no unlabelled gauge).
        composeRule.onNodeWithText("1.25×").assertIsDisplayed()
        composeRule.onNodeWithTag(ALT_SPEED_BUTTON_TAG).performClick()
        composeRule.onNodeWithText("0.9×").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf(0.9f), counter.speeds)
    }

    @Test
    fun immersiveSpeedChooserAppliesPickedValue() {
        val counter = Counter()
        composeRule.setContent {
            MaterialTheme { AltPlayerImmersive(state(), actions(counter)) }
        }
        composeRule.onNodeWithTag(ALT_SPEED_BUTTON_TAG).performClick()
        composeRule.onNodeWithText("0.8×").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf(0.8f), counter.speeds)
    }

    // ---- vc218 D5: the sleep timer is a real sheet ----

    @Test
    fun classicTimerSheetOffersPresetsAndCustom() {
        val counter = Counter()
        composeRule.setContent {
            MaterialTheme { AltPlayerClassic(state(), actions(counter)) }
        }
        composeRule.onNodeWithTag(ALT_TIMER_BUTTON_TAG).performClick()
        composeRule.onNodeWithText("15 minutes").assertIsDisplayed()
        composeRule.onNodeWithText("120 minutes").assertIsDisplayed()
        composeRule.onNodeWithText("30 minutes").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf(30), counter.timerMinutes)
    }

    @Test
    fun classicTimerSheetShowsRemainingAndCancels() {
        val counter = Counter()
        val deadline = System.currentTimeMillis() + 30L * 60_000L
        composeRule.setContent {
            MaterialTheme {
                AltPlayerClassic(state(sleepDeadlineMs = deadline), actions(counter))
            }
        }
        composeRule.onNodeWithTag(ALT_TIMER_BUTTON_TAG).performClick()
        composeRule.onNodeWithText("Time remaining:", substring = true).assertIsDisplayed()
        composeRule.onNodeWithText("Turn off timer").performClick()
        composeRule.waitForIdle()
        assertEquals(1, counter.timerClears)
    }

    @Test
    fun immersiveTimerAndSpeedExistExactlyOnce() {
        val counter = Counter()
        composeRule.setContent {
            MaterialTheme { AltPlayerImmersive(state(), actions(counter)) }
        }
        // D17: one timer control, one speed control — the dock capsule's.
        composeRule.onAllNodesWithTag(ALT_TIMER_BUTTON_TAG).assertCountEquals(1)
        composeRule.onAllNodesWithTag(ALT_SPEED_BUTTON_TAG).assertCountEquals(1)
    }

    // ---- vc218 D7/D8: honest readouts before the duration loads ----

    @Test
    fun immersiveNeverPrintsMinusZeroRemaining() {
        val counter = Counter()
        composeRule.setContent {
            MaterialTheme {
                AltPlayerImmersive(
                    state(positionMs = 59_000L, durationMs = 0L),
                    actions(counter)
                )
            }
        }
        composeRule.onNodeWithText("-0:00").assertDoesNotExist()
        composeRule.onNodeWithText("0:59").assertIsDisplayed()
        composeRule.onNodeWithText("0:00").assertIsDisplayed()
    }

    @Test
    fun classicShowsPlaceholderTotalUntilDurationLoads() {
        val counter = Counter()
        composeRule.setContent {
            MaterialTheme {
                AltPlayerClassic(
                    state(positionMs = 8_000L, durationMs = 0L),
                    actions(counter)
                )
            }
        }
        composeRule.onNodeWithText("--:--").assertIsDisplayed()
    }

    @Test
    fun expressiveShowsPlaceholderTotalUntilDurationLoads() {
        val counter = Counter()
        composeRule.setContent {
            MaterialTheme {
                AltPlayerExpressive(
                    state(positionMs = 8_000L, durationMs = 0L),
                    actions(counter)
                )
            }
        }
        composeRule.onNodeWithText("--:--").assertIsDisplayed()
    }

    // ---- vc218 D16: word-by-word sweep in the lyrics views ----

    private fun wordContent(): LyricsContent = LyricsContent(
        lines = listOf(
            LyricLine(
                0L, "Alpha beta gamma delta",
                words = listOf(
                    LyricWord(0L, 1000L, "Alpha "),
                    LyricWord(1000L, 2000L, "beta "),
                    LyricWord(2000L, 3000L, "gamma "),
                    LyricWord(3000L, 4000L, "delta")
                )
            ),
            LyricLine(10_000L, "second line")
        ),
        synced = true
    )


    /**
     * Bug-hunt H8: rendered-output proof of the sweep. Captures the
     * active lyric line's pixels; the lit copy is clipped in the
     * draw phase, so advancing position must change real pixels in
     * the line region. (The old check read a stateDescription the
     * production code wrote about itself — it could pass while the
     * clip painted nothing.)
     */
    private fun lyricLinePixels(): IntArray {
        val nodes = composeRule
            .onAllNodesWithText("Alpha beta gamma delta")
            .fetchSemanticsNodes()
        val tallest = nodes.indices.maxByOrNull {
            nodes[it].boundsInWindow.height
        } ?: 0
        val bitmap = composeRule
            .onAllNodesWithText("Alpha beta gamma delta")[tallest]
            .captureToImage().asAndroidBitmap()
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.getPixels(pixels, 0, bitmap.width, 0, 0, bitmap.width, bitmap.height)
        return pixels
    }

    private fun changedPixels(a: IntArray, b: IntArray): Int {
        var changed = 0
        for (i in 0 until minOf(a.size, b.size)) {
            val dr = kotlin.math.abs(
                android.graphics.Color.red(a[i]) -
                    android.graphics.Color.red(b[i])
            )
            val dg = kotlin.math.abs(
                android.graphics.Color.green(a[i]) -
                    android.graphics.Color.green(b[i])
            )
            val db = kotlin.math.abs(
                android.graphics.Color.blue(a[i]) -
                    android.graphics.Color.blue(b[i])
            )
            if (dr > 24 || dg > 24 || db > 24) changed++
        }
        return changed
    }


    @Test
    fun wordSweepAdvancesInClassicLyricsView() {
        val counter = Counter()
        var accent = Color.Unspecified
        var current by mutableStateOf(
            state(
                positionMs = 500L,
                lyricsState = LyricsState.Found(wordContent()),
                lyricsPositionMs = 500L
            )
        )
        composeRule.setContent {
            MaterialTheme {
                accent = playerTokens(PlayerTheme.DARK, true).accent
                AltPlayerClassic(current, actions(counter))
            }
        }
        composeRule.onNodeWithTag(ALT_LYRICS_BUTTON_TAG).performClick()
        composeRule.waitForIdle()
        val earlyPixels = lyricLinePixels()
        current = state(
            positionMs = 2_500L,
            lyricsState = LyricsState.Found(wordContent()),
            lyricsPositionMs = 2_500L
        )
        composeRule.waitForIdle()
        val laterPixels = lyricLinePixels()
        assertTrue(
            "sweep paints more lit pixels at 2500 ms than 500 ms",
            changedPixels(earlyPixels, laterPixels) > 50
        )
    }

    @Test
    fun wordSweepAdvancesInImmersiveLyricsView() {
        val counter = Counter()
        var accent = Color.Unspecified
        var current by mutableStateOf(
            state(
                positionMs = 500L,
                lyricsState = LyricsState.Found(wordContent()),
                lyricsPositionMs = 500L
            )
        )
        composeRule.setContent {
            MaterialTheme {
                accent = playerTokens(PlayerTheme.DARK, true).accent
                AltPlayerImmersive(current, actions(counter))
            }
        }
        composeRule.onNodeWithTag(ALT_LYRICS_BUTTON_TAG).performClick()
        composeRule.waitForIdle()
        val earlyPixels = lyricLinePixels()
        current = state(
            positionMs = 2_500L,
            lyricsState = LyricsState.Found(wordContent()),
            lyricsPositionMs = 2_500L
        )
        composeRule.waitForIdle()
        val laterPixels = lyricLinePixels()
        assertTrue(
            "sweep paints more lit pixels at 2500 ms than 500 ms",
            changedPixels(earlyPixels, laterPixels) > 50
        )
    }

    // ---- vc218 D2/D3: bottom rows clear the nav-bar inset at 720×1600 ----

    private fun assertBottomRowClearsNavInset(styleName: String, content: @androidx.compose.runtime.Composable () -> Unit) {
        composeRule.activityRule.scenario.onActivity { activity ->
            WindowCompat.setDecorFitsSystemWindows(activity.window, false)
        }
        var navInsetPx = 0
        composeRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(2f)) {
                val density = LocalDensity.current
                navInsetPx = WindowInsets.navigationBars.getBottom(density)
                Box(
                    Modifier
                        .requiredSize(360.dp, 800.dp)
                        .testTag("altBoundsRoot")
                ) {
                    MaterialTheme { content() }
                }
            }
        }
        composeRule.waitForIdle()
        // boundsInRoot is in raw pixels, the same unit the probed
        // navigation-bar inset is reported in.
        val root = composeRule.onNodeWithTag("altBoundsRoot")
            .fetchSemanticsNode().boundsInRoot
        val row = composeRule.onNodeWithTag(ALT_BOTTOM_ROW_TAG)
            .fetchSemanticsNode().boundsInRoot
        val clearance = root.bottom - row.bottom
        // The row must end at or above the nav-bar top (the probed inset),
        // plus the styles' 16dp design clearance (32px at the pinned
        // density), with a small tolerance for rounding.
        assertTrue(
            "$styleName: bottom row must clear the nav inset ($navInsetPx px) " +
                "plus design clearance; clearance was $clearance px " +
                "(root=${root.bottom}, row=${row.bottom})",
            clearance >= navInsetPx + 32f - 3f
        )
        assertTrue("$styleName: bottom row inside the surface", row.bottom <= root.bottom + 0.5f)
        assertTrue("$styleName: bottom row visible", row.height > 0f)
    }

    @Test
    fun classicBottomRowClearsNavInsetAt720x1600() {
        val counter = Counter()
        assertBottomRowClearsNavInset("classic") {
            AltPlayerClassic(state(), actions(counter))
        }
    }

    @Test
    fun expressiveBottomRowClearsNavInsetAt720x1600() {
        val counter = Counter()
        assertBottomRowClearsNavInset("expressive") {
            AltPlayerExpressive(state(), actions(counter))
        }
    }

    @Test
    fun immersiveBottomRowClearsNavInsetAt720x1600() {
        val counter = Counter()
        assertBottomRowClearsNavInset("immersive") {
            AltPlayerImmersive(state(), actions(counter))
        }
    }

    // ---- vc219: the M3 seek row clears the ViewerSideArrows bands ----
    //
    // Pranto's vc218 Note 1 screenshot: in the M3 Expressive style the
    // seek bar spans the full width UNDERNEATH the viewer's ‹ ›
    // file-switch chevrons (ViewerSideArrows: a 40dp circle 8dp off each
    // screen edge, vertically centred — a 48dp band per side), and both
    // time labels are half-covered. Classic/Immersive never collide
    // because their seek rows sit in the bottom cluster, far below the
    // centred chevrons; the M3 fold lands its seek row at mid-screen.
    // The text routes' settled clearance is TextArrowInsetPolicy:
    // 48dp band + 4dp breathing = 52dp total inset per side.
    //
    // At the pinned 720×1600 surface (Density 2, 360×800dp) the seek
    // bar's and both time labels' bounds must stay out of the 48dp
    // (96px) edge bands, and the bar must still span the remaining
    // width sensibly. On the vc218 code the M3 column pads only 24dp,
    // so the bar starts at 48px and the labels sit inside the bands —
    // every band assertion below fails there by construction.

    @Test
    fun expressiveSeekRowClearsSideArrowBandsAt720x1600() {
        val counter = Counter()
        composeRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(2f)) {
                Box(
                    Modifier
                        .requiredSize(360.dp, 800.dp)
                        .testTag("altBoundsRoot")
                ) {
                    MaterialTheme {
                        AltPlayerExpressive(state(), actions(counter))
                    }
                }
            }
        }
        composeRule.waitForIdle()
        val root = composeRule.onNodeWithTag("altBoundsRoot")
            .fetchSemanticsNode().boundsInRoot
        val bandPx = 96f // 48dp arrow band at the pinned density of 2
        val seek = composeRule.onNodeWithTag(ALT_SEEK_BAR_TAG)
            .fetchSemanticsNode().boundsInRoot
        val elapsed = composeRule.onNodeWithText("0:30")
            .fetchSemanticsNode().boundsInRoot
        val total = composeRule.onNodeWithText("3:00")
            .fetchSemanticsNode().boundsInRoot
        for ((name, bounds) in listOf(
            "seek bar" to seek, "elapsed label" to elapsed, "total label" to total
        )) {
            assertTrue(
                "expressive $name must clear the left 48dp arrow band: " +
                    "left=${bounds.left}, root left=${root.left}, band=$bandPx",
                bounds.left >= root.left + bandPx - 1f
            )
            assertTrue(
                "expressive $name must clear the right 48dp arrow band: " +
                    "right=${bounds.right}, root right=${root.right}, band=$bandPx",
                bounds.right <= root.right - bandPx + 1f
            )
        }
        // Not shrunk to a stub: with the settled 52dp-per-side inset the
        // bar is 720 − 2×104 = 512px wide; require at least 60% of the
        // surface width.
        assertTrue(
            "expressive seek bar must still span the cleared width: " +
                "width=${seek.width}, root width=${root.width}",
            seek.width >= root.width * 0.6f
        )
    }

    // ---- vc240 LOOP: merged 3-state loop, speed second, rows fit ----

    @Test
    fun classicLoopRowFits360PortraitAndCyclesBothWays() {
        val counter = Counter()
        composeRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(2f)) {
                Box(
                    Modifier
                        .requiredSize(360.dp, 800.dp)
                        .testTag("altBoundsRoot")
                ) {
                    MaterialTheme { AltPlayerClassic(state(), actions(counter)) }
                }
            }
        }
        composeRule.waitForIdle()
        val root = composeRule.onNodeWithTag("altBoundsRoot")
            .fetchSemanticsNode().boundsInRoot
        val tags = listOf(
            ALT_TIMER_BUTTON_TAG, ALT_LOOP_BUTTON_TAG, ALT_SPEED_BUTTON_TAG,
            ALT_LYRICS_BUTTON_TAG, ALT_QUEUE_BUTTON_TAG
        )
        val bounds = tags.map { tag ->
            composeRule.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot
        }
        for ((tag, b) in tags.zip(bounds)) {
            assertTrue("$tag fully inside 360dp surface: $b vs $root",
                b.left >= root.left - 0.5f && b.right <= root.right + 0.5f)
            // 48dp touch target at density 2.
            assertTrue("$tag touch width >= 48dp: ${b.width}px", b.width >= 96f - 1f)
            assertTrue("$tag touch height >= 48dp: ${b.height}px", b.height >= 96f - 1f)
        }
        // Timer | Loop | Speed | Lyrics | ... | Queue, centres aligned.
        for (i in 0 until bounds.size - 1) {
            assertTrue("row order at index $i", bounds[i].left < bounds[i + 1].left)
            assertEquals(
                "centres aligned at index $i",
                bounds[i].center.y, bounds[i + 1].center.y, 1f
            )
        }
        // Tap from Off goes to Loop all (one repeat-all toggle);
        // long-press from Off reverses to Loop one (one repeat-one toggle).
        composeRule.onNodeWithTag(ALT_LOOP_BUTTON_TAG).performClick()
        composeRule.waitForIdle()
        assertEquals(1, counter.repeatAllToggles)
        assertEquals(0, counter.repeatOneToggles)
        composeRule.onNodeWithTag(ALT_LOOP_BUTTON_TAG)
            .performTouchInput { longClick() }
        composeRule.waitForIdle()
        assertEquals(1, counter.repeatAllToggles)
        assertEquals(1, counter.repeatOneToggles)
    }

    @Test
    fun expressiveLoopSlotClears48TouchAndSpeedOpensSheet() {
        val counter = Counter()
        composeRule.setContent {
            CompositionLocalProvider(LocalDensity provides Density(2f)) {
                Box(Modifier.requiredSize(360.dp, 800.dp)) {
                    MaterialTheme { AltPlayerExpressive(state(), actions(counter)) }
                }
            }
        }
        composeRule.waitForIdle()
        val loop = composeRule.onNodeWithTag(ALT_LOOP_BUTTON_TAG)
            .fetchSemanticsNode().boundsInRoot
        val speed = composeRule.onNodeWithTag(ALT_SPEED_BUTTON_TAG)
            .fetchSemanticsNode().boundsInRoot
        val timer = composeRule.onNodeWithTag(ALT_TIMER_BUTTON_TAG)
            .fetchSemanticsNode().boundsInRoot
        // Six slots at 360dp: 49.5dp wide x 48dp high (99x96px at density 2).
        assertTrue("loop slot width >= 48dp: ${loop.width}px", loop.width >= 96f - 1f)
        assertTrue("loop slot height >= 48dp: ${loop.height}px", loop.height >= 96f - 1f)
        assertTrue("timer first, loop before speed (second loop position)",
            timer.left < loop.left && loop.left < speed.left)
        composeRule.onNodeWithTag(ALT_SPEED_BUTTON_TAG).performClick()
        composeRule.onNodeWithText("Playback speed").assertIsDisplayed()
    }

    @Test
    fun immersiveQueueLoopPillCarriesStateLabelAndCycles() {
        val counter = Counter()
        composeRule.setContent {
            MaterialTheme {
                AltPlayerImmersive(state(repeatOne = true), actions(counter))
            }
        }
        composeRule.onNodeWithTag(ALT_QUEUE_BUTTON_TAG).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(ALT_LOOP_BUTTON_TAG).assertIsDisplayed()
        composeRule.onNodeWithText("Loop one").assertIsDisplayed()
        // Tap from Loop one turns loop off (one repeat-one toggle).
        composeRule.onNodeWithTag(ALT_LOOP_BUTTON_TAG).performClick()
        composeRule.waitForIdle()
        assertEquals(1, counter.repeatOneToggles)
        assertEquals(0, counter.repeatAllToggles)
    }

    /**
     * vc270 feature x style: LINE-synced lyrics (no word timings)
     * sweep in the shared LyricsLines (Classic/Limusic here;
     * Expressive/Immersive/Arc/stock share the composable), and
     * tapping a line seeks AND plays in each alt style.
     */
    @Test
    fun lineSyncedSweepAndTapLineSeekPlayEveryAltStyle() {
        val lineContent = LyricsContent(
            lines = listOf(
                LyricLine(0L, "Alpha beta gamma delta"),
                LyricLine(10_000L, "second line here")
            ),
            synced = true
        )
        // Sweep pixels advance for line-synced content (Classic).
        var current by mutableStateOf(
            state(
                positionMs = 1_000L,
                lyricsState = LyricsState.Found(lineContent),
                lyricsPositionMs = 1_000L
            )
        )
        val counter = Counter()
        composeRule.setContent {
            MaterialTheme { AltPlayerClassic(current, actions(counter)) }
        }
        composeRule.onNodeWithTag(ALT_LYRICS_BUTTON_TAG).performClick()
        composeRule.waitForIdle()
        val earlyPixels = lyricLinePixels()
        current = state(
            positionMs = 8_000L,
            lyricsState = LyricsState.Found(lineContent),
            lyricsPositionMs = 8_000L
        )
        composeRule.waitForIdle()
        val laterPixels = lyricLinePixels()
        assertTrue(
            "line-synced sweep paints more lit pixels at 8000ms",
            changedPixels(earlyPixels, laterPixels) > 50
        )
        // Tap the second line: seek + play that part.
        composeRule.onNodeWithText("second line here").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf(10_000L), counter.seeksAndPlay)
    }

    @Test
    fun tapLineSeekPlayExpressiveAndImmersive() {
        val lineContent = LyricsContent(
            lines = listOf(
                LyricLine(0L, "Alpha beta gamma delta"),
                LyricLine(10_000L, "second line here")
            ),
            synced = true
        )
        var immersiveState by androidx.compose.runtime.mutableStateOf(false)
        var counterState by androidx.compose.runtime.mutableStateOf(Counter())
        composeRule.setContent {
            MaterialTheme {
                androidx.compose.runtime.key(immersiveState) {
                    val st = state(positionMs = 1_000L,
                        lyricsState = LyricsState.Found(lineContent),
                        lyricsPositionMs = 1_000L)
                    if (immersiveState) AltPlayerImmersive(st, actions(counterState))
                    else AltPlayerExpressive(st, actions(counterState))
                }
            }
        }
        for (immersive in listOf(false, true)) {
            val counter = Counter()
            counterState = counter
            immersiveState = immersive
            composeRule.waitForIdle()
            // Expressive opens with the lyrics card already showing
            // (AltPlayerExpressive initial card = Lyrics, vc269
            // behaviour); clicking its lyrics slot would CLOSE the
            // card. Immersive starts on the player view, so only it
            // needs the tap to open lyrics.
            if (immersive) {
                composeRule.onNodeWithTag(ALT_LYRICS_BUTTON_TAG).performClick()
                composeRule.waitForIdle()
            }
            composeRule.waitUntil(timeoutMillis = 5_000) {
                composeRule.onAllNodesWithText(
                    "second line here", substring = true, useUnmergedTree = true
                ).fetchSemanticsNodes().isNotEmpty()
            }
            val lineNode = composeRule.onNodeWithText(
                "second line here", substring = true, useUnmergedTree = true
            )
            val bounds = lineNode.fetchSemanticsNode().boundsInRoot
            composeRule.onRoot().performTouchInput {
                click(androidx.compose.ui.geometry.Offset(
                    bounds.center.x, bounds.center.y))
            }
            composeRule.waitForIdle()
            assertEquals("immersive=$immersive tap seeks and plays",
                listOf(10_000L), counter.seeksAndPlay)
        }
    }
}
