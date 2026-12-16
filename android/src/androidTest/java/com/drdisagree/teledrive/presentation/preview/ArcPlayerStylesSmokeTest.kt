package com.drdisagree.teledrive.presentation.preview

import android.content.ContentValues
import android.graphics.Bitmap
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.click
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.media3.exoplayer.ExoPlayer
import androidx.test.platform.app.InstrumentationRegistry
import com.drdisagree.teledrive.domain.model.PlayerTheme
import java.io.File
import java.io.FileOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * vc235: composition-level proof for the Arc player themes, modelled on
 * [AltPlayerStylesSmokeTest]. The Arc audio layout is a pure renderer
 * over AltPlayerState/Actions (the same seam as the Limusic styles),
 * so it composes without a player; taps are asserted through the
 * actions counters and the sheets through their test tags.
 *
 * The Arc video chrome takes a live media3 Player, not a state
 * snapshot — there is no FakePlayer / media3-test-utils in this
 * project — so the video leg composes [ArcVideoControls] over a real
 * idle ExoPlayer, exactly the precedent AudioPlayerLayoutSmokeTest
 * set for the stock chrome. No media item is loaded; the assertions
 * cover the chrome's tags and the more-controls panel opening, which
 * need no playback. Routing (which pages Arc owns) is pinned by the
 * ViewerSideArrowsTest unit tests for arcVideoOwnsChrome /
 * archiveEntryUsesArcVideo.
 *
 * Evidence screenshots land in the app external cache under
 * vc235-evidence and are exported to Pictures/vc235-evidence (the
 * vc225 pattern), so CI / a phone run leaves arc-audio.png and
 * arc-audio-timer.png behind.
 */
class ArcPlayerStylesSmokeTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private class Counter {
        var playPause = 0
        var timerMinutes = mutableListOf<Int>()
        var speeds = mutableListOf<Float>()
        var seeks = mutableListOf<Long>()
        var floatingChanges = mutableListOf<Boolean>()
    }

    private fun state(
        title: String = "Test Song",
        isPlaying: Boolean = true
    ): AltPlayerState = AltPlayerState(
        isPlaying = isPlaying,
        ended = false,
        buffering = false,
        positionMs = 30_000L,
        durationMs = 180_000L,
        bufferedMs = 60_000L,
        title = title,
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
    )

    private fun actions(counter: Counter, tokens: PlayerTokens): AltPlayerActions =
        AltPlayerActions(
            onPlayPause = { counter.playPause++ },
            onNext = { },
            onPrevious = { },
            onSeekTo = { counter.seeks += it },
            onSeekBy = { },
            onToggleShuffle = { },
            onToggleRepeatAll = { },
            onToggleRepeatOne = { },
            onSetSpeed = { counter.speeds += it },
            onSetVolume = { },
            onSetSleepTimerMinutes = { counter.timerMinutes += it },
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

    private fun composeArcAudio(
        counter: Counter,
        glass: Boolean = false,
        size: DpSize? = null,
        light: Boolean = false,
        title: String = "Test Song",
        isPlaying: Boolean = true
    ) {
        composeRule.setContent {
            MaterialTheme {
                val tokens = when {
                    glass -> playerTokens(PlayerTokenVariant.TRANSPARENT)
                    light -> playerTokens(PlayerTheme.LIGHT, true)
                    else -> playerTokens(PlayerTheme.DARK, true)
                }
                if (size != null) {
                    Box(modifier = Modifier.size(size)) {
                        ArcAudioPlayerLayout(state(title, isPlaying), actions(counter, tokens))
                    }
                } else {
                    ArcAudioPlayerLayout(state(title, isPlaying), actions(counter, tokens))
                }
            }
        }
        composeRule.waitForIdle()
    }

    @Test
    fun arcAudioRendersPillTimerSpeedQueueAndPlayFires() {
        val counter = Counter()
        composeArcAudio(counter)

        composeRule.onNodeWithTag("arc-audio-root").assertIsDisplayed()
        composeRule.onAllNodesWithTag("arc-audio-pill").assertCountEquals(1)
        composeRule.onAllNodesWithTag("arc-audio-timer").assertCountEquals(1)
        composeRule.onAllNodesWithTag("arc-audio-speed").assertCountEquals(1)
        composeRule.onAllNodesWithTag("arc-audio-queue-btn").assertCountEquals(1)
        composeRule.onNodeWithText("Test Song").assertIsDisplayed()

        composeRule.onNodeWithTag("arc-audio-play").performClick()
        composeRule.waitForIdle()
        assertEquals(1, counter.playPause)

        saveEvidenceScreenshot("arc-audio.png", fromRoot = true)
    }

    @Test
    fun arcAudioTimerTapOpensTimerSheet() {
        val counter = Counter()
        composeArcAudio(counter)

        composeRule.onNodeWithTag("arc-audio-timer").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(ARC_TIMER_SHEET_TAG).assertIsDisplayed()

        // The sheet is a separate window, so the evidence shot is a
        // whole-screen capture rather than onRoot().captureToImage().
        saveEvidenceScreenshot("arc-audio-timer.png", fromRoot = false)
    }

    @Test
    fun arcAudioSpeedTapOpensSpeedSheet() {
        val counter = Counter()
        composeArcAudio(counter)

        composeRule.onNodeWithTag("arc-audio-speed").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(ARC_SPEED_SHEET_TAG).assertIsDisplayed()
        saveEvidenceScreenshot("audio-speed-sheet.png", fromRoot = false)
    }

    @Test
    fun arcAudioRendersWithGlassTokens() {
        val counter = Counter()
        // The TRANSPARENT (dark glass) token variant: Arc consumes
        // PlayerTokens like every other layout, so the glass matrix
        // must compose unchanged — root + pill on screen is the proof.
        composeArcAudio(counter, glass = true)

        composeRule.onNodeWithTag("arc-audio-root").assertIsDisplayed()
        composeRule.onAllNodesWithTag("arc-audio-pill").assertCountEquals(1)
        composeRule.onNodeWithTag("arc-audio-play").performClick()
        composeRule.waitForIdle()
        assertEquals(1, counter.playPause)
        saveEvidenceScreenshot("audio-portrait-glass.png", fromRoot = true)
    }

    /**
     * vc237: Arc landscape — cover present in the left half, the whole
     * control stack (title/action row/seek/pill) in the right column,
     * seek thumb a bounded round knob. The vc236 portrait column in
     * landscape dropped the cover entirely and stretched the controls
     * full-width with a vertical-bar thumb.
     */
    @Test
    fun arcAudioLandscapeHasArtworkLeftAndControlsRight() {
        val counter = Counter()
        composeArcAudio(
            counter,
            size = DpSize(800.dp, 360.dp),
            title = "A Very Long Song Title That Keeps Going And Going"
        )

        composeRule.onNodeWithTag("arc-audio-landscape").assertIsDisplayed()
        composeRule.onNodeWithTag("arc-audio-artwork").assertIsDisplayed()
        composeRule.onNodeWithTag("arc-audio-pill").assertIsDisplayed()
        composeRule.onNodeWithTag("arc-audio-timer").assertIsDisplayed()
        composeRule.onNodeWithTag("arc-audio-speed").assertIsDisplayed()
        composeRule.onNodeWithTag("arc-audio-seek").assertIsDisplayed()

        val density = composeRule.density.density
        val artwork = composeRule.onNodeWithTag("arc-audio-artwork")
            .fetchSemanticsNode().boundsInRoot
        val pill = composeRule.onNodeWithTag("arc-audio-pill")
            .fetchSemanticsNode().boundsInRoot
        val title = composeRule.onNodeWithTag("arc-audio-title")
            .fetchSemanticsNode().boundsInRoot
        // Cover is a real square in the left half, controls right of it.
        assertTrue("artwork width ${artwork.width / density}dp", artwork.width / density > 150f)
        assertEquals(artwork.width, artwork.height, 2f)
        assertTrue("pill right of artwork", pill.left > artwork.right)
        assertTrue("title right of artwork", title.left > artwork.right)
        // Pill keeps its 50 dp height (vc236 landscape squashed it).
        assertEquals(50f, pill.height / density, 2f)

        assertSeekThumbBounded()
        saveEvidenceScreenshot("audio-landscape-dark.png", fromRoot = true)
    }

    @Test
    fun arcAudioLandscapeLightGlassRenders() {
        val counter = Counter()
        composeArcAudio(counter, size = DpSize(800.dp, 360.dp), light = true)

        composeRule.onNodeWithTag("arc-audio-artwork").assertIsDisplayed()
        composeRule.onNodeWithTag("arc-audio-pill").assertIsDisplayed()
        assertSeekThumbBounded()
        saveEvidenceScreenshot("audio-landscape-light.png", fromRoot = true)
    }

    /**
     * vc237: portrait long title stays inside the content bounds (the
     * marquee clips at the padded column edge, not the screen edge)
     * and the seek thumb is the bounded Arc knob in portrait too.
     */
    @Test
    fun arcAudioPortraitLongTitleStaysInBoundsAndThumbBounded() {
        val counter = Counter()
        composeArcAudio(
            counter,
            size = DpSize(360.dp, 800.dp),
            light = true,
            title = "A Very Long Song Title That Keeps Going And Going And Going"
        )

        composeRule.onNodeWithTag("arc-audio-artwork").assertIsDisplayed()
        val density = composeRule.density.density
        val root = composeRule.onNodeWithTag("arc-audio-root")
            .fetchSemanticsNode().boundsInRoot
        val title = composeRule.onNodeWithTag("arc-audio-title")
            .fetchSemanticsNode().boundsInRoot
        assertTrue("title left inset", title.left - root.left >= 15f * density)
        assertTrue("title right inset", root.right - title.right >= 15f * density)

        assertSeekThumbBounded()
        saveEvidenceScreenshot("audio-portrait-light.png", fromRoot = true)
    }

    @Test
    fun arcAudioPortraitDarkRenders() {
        val counter = Counter()
        composeArcAudio(counter, size = DpSize(360.dp, 800.dp))

        composeRule.onNodeWithTag("arc-audio-artwork").assertIsDisplayed()
        composeRule.onNodeWithTag("arc-audio-pill").assertIsDisplayed()
        assertSeekThumbBounded()
        saveEvidenceScreenshot("audio-portrait-dark.png", fromRoot = true)
    }

    /** The seek thumb is Arc's 20 dp round knob, never the tall bar. */
    private fun assertSeekThumbBounded() {
        val density = composeRule.density.density
        // The slider merges its semantics, so the thumb tag only
        // exists in the unmerged tree.
        val thumb = composeRule
            .onNodeWithTag("arc-audio-seek-thumb", useUnmergedTree = true)
            .fetchSemanticsNode().boundsInRoot
        val widthDp = thumb.width / density
        val heightDp = thumb.height / density
        assertTrue("thumb width ${widthDp}dp", widthDp in 16f..24f)
        assertTrue("thumb height ${heightDp}dp", heightDp in 16f..24f)
    }

    @Test
    fun arcVideoControlsRenderAndMorePanelOpens() {
        composeRule.setContent {
            MaterialTheme {
                val context = LocalContext.current
                val player = remember { ExoPlayer.Builder(context).build() }
                DisposableEffect(player) {
                    onDispose { player.release() }
                }
                val session = remember { PlayerSession() }
                Box(modifier = Modifier.fillMaxSize()) {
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
                        title = "movie.mp4",
                        isFavourite = false,
                        onToggleFavourite = { },
                        onShare = { },
                        onShowInfo = { },
                        onRename = { },
                        onDelete = { }
                    )
                }
            }
        }
        composeRule.waitForIdle()

        composeRule.onNodeWithTag("arc-video-root").assertIsDisplayed()
        composeRule.onAllNodesWithTag("arc-video-pill").assertCountEquals(1)
        composeRule.onAllNodesWithTag("arc-video-queue-btn").assertCountEquals(1)
        composeRule.onAllNodesWithTag("arc-video-more").assertCountEquals(1)

        composeRule.onNodeWithTag("arc-video-more").performClick()
        composeRule.waitForIdle()
        // The more-controls panel's own cells.
        composeRule.onNodeWithText("Equalizer").assertIsDisplayed()
        composeRule.onNodeWithText("AB Repeat").assertIsDisplayed()
    }

    /**
     * vc237 evidence: Arc video chrome over a bright (white) scene —
     * the pairing that washed out in vc236 — in Dark, Light and glass,
     * plus the More panel and Speed/Audio/Subtitle sheets. Portrait
     * next/prev cells must be equal full-size cells (the vc236 speck).
     */
    private fun composeArcVideo(
        theme: PlayerTheme,
        size: DpSize,
        counter: Counter? = null
    ) {
        composeRule.setContent {
            MaterialTheme {
                val context = LocalContext.current
                val player = remember { ExoPlayer.Builder(context).build() }
                DisposableEffect(player) {
                    onDispose { player.release() }
                }
                val session = remember { PlayerSession() }
                Box(
                    modifier = Modifier
                        .size(size)
                        .background(Color.White)
                ) {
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
                        playerTheme = theme,
                        title = "A Very Long Movie File Name That Must " +
                            "Ellipsise On Its Own Line.mkv",
                        isFavourite = false,
                        onToggleFavourite = { },
                        onShare = { },
                        onShowInfo = { },
                        onRename = { },
                        onDelete = { },
                        floatingWindow = true,
                        onFloatingWindowChange = { value ->
                            counter?.floatingChanges?.add(value)
                        }
                    )
                }
            }
        }
        composeRule.waitForIdle()
    }

    /**
     * vc238 item 1: Arc audio tap-to-seek. A tap fires change+finish
     * in one frame; exactly one seek must commit (playing and
     * paused), and a drag commits exactly one seek on release.
     */
    @Test
    fun arcAudioSeekTapAndDragEachCommitExactlyOneSeek() {
        val counter = Counter()
        composeArcAudio(counter, size = DpSize(360.dp, 800.dp))

        // Tap at 75% of the 180s harness track (~135s).
        composeRule.onNodeWithTag("arc-audio-seek").performTouchInput {
            click(Offset(width * 0.75f, height / 2f))
        }
        composeRule.waitForIdle()
        assertEquals("one seek after tap: ${counter.seeks}", 1, counter.seeks.size)
        assertTrue(
            "tap seek ${counter.seeks[0]} near 135s",
            counter.seeks[0] in 120_000L..150_000L
        )

        // Tap near the start: the seek row includes the -10s/+10s
        // buttons, so 20% of the row is ~10% of the track (~18s).
        composeRule.onNodeWithTag("arc-audio-seek").performTouchInput {
            click(Offset(width * 0.20f, height / 2f))
        }
        composeRule.waitForIdle()
        assertEquals(2, counter.seeks.size)
        assertTrue(
            "tap seek ${counter.seeks[1]} near 18s",
            counter.seeks[1] in 3_000L..45_000L
        )

        // Drag to ~75%: exactly one further seek, on release.
        composeRule.onNodeWithTag("arc-audio-seek").performTouchInput {
            swipe(
                start = Offset(width * 0.20f, height / 2f),
                end = Offset(width * 0.75f, height / 2f),
                durationMillis = 400
            )
        }
        composeRule.waitForIdle()
        assertEquals("one seek after drag: ${counter.seeks}", 3, counter.seeks.size)
        assertTrue(
            "drag seek ${counter.seeks[2]} near 135s",
            counter.seeks[2] in 115_000L..155_000L
        )
    }

    @Test
    fun arcAudioSeekTapWhilePausedCommitsOneSeek() {
        val counter = Counter()
        composeArcAudio(counter, size = DpSize(360.dp, 800.dp), isPlaying = false)
        composeRule.onNodeWithTag("arc-audio-seek").performTouchInput {
            click(Offset(width * 0.75f, height / 2f))
        }
        composeRule.waitForIdle()
        assertEquals(1, counter.seeks.size)
        assertTrue(counter.seeks[0] in 120_000L..150_000L)
    }

    /**
     * vc239: portrait rail is bare rotate/mute/camera (no discs,
     * tags present in portrait), the More grid has the Floating
     * window switch wired to its callback, and Back from the open
     * More panel closes the panel only — the player stays.
     */
    @Test
    fun arcVideoRailFloatingCellAndBackClosesMoreOnly() {
        val counter = Counter()
        composeArcVideo(PlayerTheme.LIGHT, DpSize(360.dp, 800.dp), counter)
        composeRule.onAllNodesWithTag("arc-video-rail-rotate").assertCountEquals(1)
        composeRule.onAllNodesWithTag("arc-video-rail-volume").assertCountEquals(1)
        composeRule.onAllNodesWithTag("arc-video-rail-camera").assertCountEquals(1)

        composeRule.onNodeWithTag("arc-video-more").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Floating window").assertIsDisplayed()
        composeRule.onNodeWithText("Floating window").performClick()
        composeRule.waitForIdle()
        assertEquals(listOf(false), counter.floatingChanges)

        // Back closes the More panel only; the player remains.
        composeRule.activity.onBackPressedDispatcher.onBackPressed()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Floating window").assertDoesNotExist()
        composeRule.onNodeWithTag("arc-video-root").assertIsDisplayed()
    }

    @Test
    fun arcVideoPortraitDarkOverBrightSceneNextCellFullSize() {
        composeArcVideo(PlayerTheme.DARK, DpSize(360.dp, 800.dp))
        composeRule.onNodeWithTag("arc-video-root").assertIsDisplayed()
        val density = composeRule.density.density
        val prev = composeRule.onNodeWithTag("arc-video-prev")
            .fetchSemanticsNode().boundsInRoot
        val next = composeRule.onNodeWithTag("arc-video-next")
            .fetchSemanticsNode().boundsInRoot
        assertTrue("next width ${next.width / density}dp", next.width / density > 40f)
        assertEquals(prev.width, next.width, 2f)
        saveEvidenceScreenshot("video-portrait-dark-bright.png", fromRoot = true)

        composeRule.onNodeWithTag("arc-video-more").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Equalizer").assertIsDisplayed()
        saveEvidenceScreenshot("video-more-dark.png", fromRoot = true)
    }

    @Test
    fun arcVideoPortraitLightOverBrightSceneAndSpeedSheet() {
        composeArcVideo(PlayerTheme.LIGHT, DpSize(360.dp, 800.dp))
        composeRule.onNodeWithTag("arc-video-pill").assertIsDisplayed()
        saveEvidenceScreenshot("video-portrait-light-bright.png", fromRoot = true)

        composeRule.onNodeWithTag("arc-video-speed").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag(ARC_SPEED_SHEET_TAG).assertIsDisplayed()
        saveEvidenceScreenshot("video-speed-light.png", fromRoot = false)
    }

    @Test
    fun arcVideoPortraitGlassOverBrightSceneAndAudioSheet() {
        composeArcVideo(PlayerTheme.TRANSPARENT, DpSize(360.dp, 800.dp))
        composeRule.onNodeWithTag("arc-video-pill").assertIsDisplayed()
        saveEvidenceScreenshot("video-portrait-glass-bright.png", fromRoot = true)

        // vc238 More truth: with no audio tracks the Audio-track
        // button is hidden, never a dead control; the CC sheet is
        // the glass sheet proof here.
        composeRule.onAllNodesWithTag("arc-video-audio-track")
            .assertCountEquals(0)
        composeRule.onNodeWithTag("arc-video-cc").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Subtitle").assertIsDisplayed()
        saveEvidenceScreenshot("video-subtitle-sheet-glass.png", fromRoot = false)
    }

    @Test
    fun arcVideoSubtitleSheetDark() {
        composeArcVideo(PlayerTheme.DARK, DpSize(360.dp, 800.dp))
        composeRule.onNodeWithTag("arc-video-cc").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Subtitle").assertIsDisplayed()
        saveEvidenceScreenshot("video-subtitle-sheet-dark.png", fromRoot = false)
    }

    @Test
    fun arcVideoWideDarkOverBrightScene() {
        composeArcVideo(PlayerTheme.DARK, DpSize(800.dp, 360.dp))
        composeRule.onNodeWithTag("arc-video-pill").assertIsDisplayed()
        saveEvidenceScreenshot("video-wide-dark-bright.png", fromRoot = true)
    }

    /**
     * vc225 evidence pattern: write the PNG into the app external
     * cache under vc235-evidence, then export a copy to
     * Pictures/vc235-evidence via MediaStore so it survives outside
     * the app sandbox (CI pulls that folder).
     */
    private fun saveEvidenceScreenshot(name: String, fromRoot: Boolean) {
        val bitmap: Bitmap = if (fromRoot) {
            composeRule.onRoot().captureToImage().asAndroidBitmap()
        } else {
            InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
        }
        assertTrue("evidence $name captured", bitmap.width > 0 && bitmap.height > 0)

        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val dir = File(context.externalCacheDir, "vc235-evidence")
        dir.mkdirs()
        val file = File(dir, name)
        FileOutputStream(file).use { stream ->
            bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream)
        }
        assertTrue(
            "evidence saved: ${file.absolutePath}",
            file.exists() && file.length() > 0
        )
        println("ArcPlayerStyles[screenshot] $name path=${file.absolutePath}")

        runCatching {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, name)
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/vc235-evidence")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                values
            )!!
            resolver.openOutputStream(uri)!!.use { out ->
                file.inputStream().use { it.copyTo(out) }
            }
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            println("ArcPlayerStyles[screenshot] $name exported: $uri")
        }
    }
}
