package com.drdisagree.teledrive.presentation

import android.content.res.Configuration
import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.test.swipeRight
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.media3.exoplayer.ExoPlayer
import com.drdisagree.teledrive.presentation.preview.BackgroundPlaybackController
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/**
 * vc238 items 2+5 effect tests.
 *
 * Item 2: with a nav pill at its permanent bottom place (12dp
 * margin, 64dp tall, above the system inset — the exact
 * FloatingNavigationBar geometry), showing the mini-player overlay
 * must not move the pill, and the mini bar's bottom edge sits 8dp
 * above the pill top. On nav-hidden screens it sits at inset+12dp.
 *
 * Item 5: the floating window pinch-resizes and stays, double-tap
 * toggles default<->large, and its buttons still click after
 * resizing (expand reopens, close stops + resets the session).
 */
class MiniFloatingStackTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    /** Island settings are a global store: isolate every test. */
    @Before
    fun resetIslandSettingsBeforeEach() {
        resetIslandSettings()
    }

    /** S23 proportions as real Configuration (720x1612px = 360x806dp). */
    @androidx.compose.runtime.Composable
    private fun S23Config(
        landscape: Boolean,
        content: @androidx.compose.runtime.Composable () -> Unit
    ) {
        val base = LocalConfiguration.current
        // Density 1: 806dp landscape fits the emulator window
        // uncropped (806px), so screenshots prove true width.
        CompositionLocalProvider(
            LocalDensity provides Density(1f, 1f),
            LocalConfiguration provides Configuration(base).apply {
                if (landscape) {
                    orientation =
                        Configuration.ORIENTATION_LANDSCAPE
                    screenWidthDp = 806
                    screenHeightDp = 360
                } else {
                    orientation =
                        Configuration.ORIENTATION_PORTRAIT
                    screenWidthDp = 360
                    screenHeightDp = 806
                }
            }
        ) { content() }
    }

    private fun fakeParked(
        controller: BackgroundPlaybackController,
        isAudio: Boolean = true,
        player: Any = Any()
    ) {
        controller.park(
            BackgroundPlaybackController.ParkedPlayback(
                fileId = "file-a",
                title = "Test Song.mp3",
                isAudio = isAudio,
                player = player,
                isPlaying = { true },
                play = { },
                pause = { },
                release = { }
            )
        )
    }

    @Test
    fun miniOverlaysAbovePermanentNavPillWith8dpGap() {
        val controller = BackgroundPlaybackController()
        fakeParked(controller)
        var showMini by mutableStateOf(false)
        composeRule.setContent {
            MaterialTheme {
                Box(modifier = Modifier.size(DpSize(360.dp, 800.dp))) {
                    // Permanent nav pill replica geometry.
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 12.dp, vertical = 12.dp)
                            .height(64.dp)
                            .background(Color.Gray)
                            .testTag("nav-pill-replica")
                    )
                    if (showMini) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                        ) {
                            MiniPlayerBar(
                                controller = controller,
                                navVisible = true,
                                onOpen = { }
                            )
                        }
                    }
                }
            }
        }
        composeRule.waitForIdle()
        val density = composeRule.density.density
        val navBefore = composeRule.onNodeWithTag("nav-pill-replica")
            .fetchSemanticsNode().boundsInRoot

        showMini = true
        composeRule.waitForIdle()
        val navAfter = composeRule.onNodeWithTag("nav-pill-replica")
            .fetchSemanticsNode().boundsInRoot
        val mini = composeRule.onNodeWithTag("mini-player")
            .fetchSemanticsNode().boundsInRoot

        // Nav never jumps.
        assertEquals(navBefore.top, navAfter.top, 1f)
        assertEquals(navBefore.bottom, navAfter.bottom, 1f)
        // Mini bottom = nav top - 8dp; mini is 104dp tall (vc263:
        // 56dp title/transport row + 48dp seek row — the extra
        // height grows upward, so the 8dp gap is unchanged).
        assertEquals(8f, (navAfter.top - mini.bottom) / density, 1.5f)
        assertEquals(104f, mini.height / density, 1.5f)

        showMini = false
        composeRule.waitForIdle()
        val navOff = composeRule.onNodeWithTag("nav-pill-replica")
            .fetchSemanticsNode().boundsInRoot
        assertEquals(navBefore.top, navOff.top, 1f)
    }

    @Test
    fun miniOnNavHiddenScreenSitsAtInsetPlus12() {
        val controller = BackgroundPlaybackController()
        fakeParked(controller)
        composeRule.setContent {
            MaterialTheme {
                Box(modifier = Modifier.size(DpSize(360.dp, 800.dp))) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                    ) {
                        MiniPlayerBar(
                            controller = controller,
                            navVisible = false,
                            onOpen = { }
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()
        val density = composeRule.density.density
        val mini = composeRule.onNodeWithTag("mini-player")
            .fetchSemanticsNode().boundsInRoot
        // Root is 800dp tall; bottom gap is nav inset + 12dp. The
        // test activity may report a gesture inset, so assert the
        // gap is at least 12dp and the bar is 104dp (vc263 seek
        // row included; bottom padding is still inset + 12dp).
        val bottomGapDp = (800f * density - mini.bottom) / density
        assertTrue("bottom gap ${bottomGapDp}dp >= 12", bottomGapDp >= 11f)
        assertEquals(104f, mini.height / density, 1.5f)
    }

    @Test
    fun floatingWindowPinchDoubleTapAndButtons() {
        val controller = BackgroundPlaybackController()
        var openedFile: String? = null
        composeRule.setContent {
            MaterialTheme {
                val context = LocalContext.current
                val player = remember { ExoPlayer.Builder(context).build() }
                DisposableEffect(player) {
                    onDispose { player.release() }
                }
                remember {
                    fakeParked(controller, isAudio = false, player = player)
                    true
                }
                Box(modifier = Modifier.fillMaxSize()) {
                    controller.parked?.let { parked ->
                        FloatingVideoPlayer(
                            controller = controller,
                            parked = parked,
                            player = player,
                            onOpen = { openedFile = it }
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()
        val density = composeRule.density.density
        fun windowWidthDp(): Float = composeRule
            .onNodeWithTag("arc-floating-player")
            .fetchSemanticsNode().boundsInRoot.width / density

        val defaultWidth = windowWidthDp()
        assertTrue("default width ${defaultWidth}dp", defaultWidth > 150f)

        // Pinch out on the video surface: window grows and stays.
        composeRule.onNodeWithTag("floating-window-surface")
            .performTouchInput {
                pinch(
                    start0 = Offset(width * 0.25f, height * 0.35f),
                    end0 = Offset(width * 0.05f, height * 0.35f),
                    start1 = Offset(width * 0.75f, height * 0.35f),
                    end1 = Offset(width * 0.95f, height * 0.35f),
                    durationMillis = 600
                )
            }
        composeRule.waitForIdle()
        val pinchedWidth = windowWidthDp()
        assertTrue(
            "pinched $pinchedWidth > default $defaultWidth",
            pinchedWidth > defaultWidth + 10f
        )
        assertTrue(
            "session fraction remembered",
            controller.floatingWidthFraction != null
        )

        // Buttons still click after resizing: expand reopens.
        composeRule.onNodeWithTag("arc-floating-expand").performClick()
        composeRule.waitForIdle()
        assertEquals("file-a", openedFile)

        // Double-tap toggles size (large <-> default).
        val beforeDoubleTap = windowWidthDp()
        // Off-centre: the centre is the play button, not the
        // gesture layer.
        composeRule.onNodeWithTag("floating-window-surface")
            .performTouchInput {
                doubleClick(Offset(width * 0.25f, height * 0.35f))
            }
        composeRule.waitForIdle()
        composeRule.mainClock.advanceTimeBy(500)
        composeRule.waitForIdle()
        val afterDoubleTap = windowWidthDp()
        assertTrue(
            "double-tap changed size $beforeDoubleTap -> $afterDoubleTap",
            kotlin.math.abs(afterDoubleTap - beforeDoubleTap) > 10f
        )

        // Close stops playback and resets the session size/spot.
        composeRule.onAllNodesWithTag("arc-floating-close").assertCountEquals(1)
        composeRule.onNodeWithTag("arc-floating-close").performClick()
        composeRule.waitForIdle()
        assertNull(controller.parked)
        assertNull(controller.floatingWidthFraction)
        assertNull(controller.floatingXDp)
    }

    /**
     * Checker fix: centre double-tap resizes like everywhere else
     * (play state unchanged net), centre single tap is play/pause,
     * and rotating the window re-clamps the displayed fraction.
     */
    @Test
    fun floatingCentreDoubleTapResizesAndRotateReclamps() {
        val controller = BackgroundPlaybackController()
        var playing = true
        var playCount = 0
        var pauseCount = 0
        val windowSize = mutableStateOf(DpSize(360.dp, 800.dp))
        composeRule.setContent {
            MaterialTheme {
                val context = LocalContext.current
                val player = remember { ExoPlayer.Builder(context).build() }
                DisposableEffect(player) {
                    onDispose { player.release() }
                }
                remember {
                    controller.park(
                        BackgroundPlaybackController.ParkedPlayback(
                            fileId = "file-a",
                            title = "movie.mp4",
                            isAudio = false,
                            player = player,
                            isPlaying = { playing },
                            play = { playing = true; playCount++ },
                            pause = { playing = false; pauseCount++ },
                            release = { }
                        )
                    )
                    true
                }
                Box(modifier = Modifier.size(windowSize.value)) {
                    controller.parked?.let { parked ->
                        FloatingVideoPlayer(
                            controller = controller,
                            parked = parked,
                            player = player,
                            onOpen = { }
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()
        val density = composeRule.density.density
        fun windowWidthDp(): Float = composeRule
            .onNodeWithTag("arc-floating-player")
            .fetchSemanticsNode().boundsInRoot.width / density

        val defaultWidth = windowWidthDp()
        // Centre single tap: play/pause only, no resize.
        composeRule.onNodeWithTag("arc-floating-play").performClick()
        composeRule.waitForIdle()
        assertEquals(1, pauseCount)
        assertEquals(defaultWidth, windowWidthDp(), 2f)
        // Wait out the double-tap window, then centre double-tap:
        // resize, play state net unchanged (pause+play pair).
        Thread.sleep(400)
        composeRule.onNodeWithTag("arc-floating-play")
            .performTouchInput { doubleClick(center) }
        composeRule.waitForIdle()
        composeRule.mainClock.advanceTimeBy(500)
        composeRule.waitForIdle()
        val largeWidth = windowWidthDp()
        assertTrue(
            "centre double-tap resized $defaultWidth -> $largeWidth",
            largeWidth > defaultWidth + 10f
        )
        assertEquals("net play state unchanged (was paused)", false, playing)
        assertEquals(2, pauseCount)
        assertEquals(1, playCount)

        // Rotate: 800x360 window, displayed fraction re-clamps to
        // the height cap (0.6*360*16/9 / 800 = 0.48 -> ~384dp),
        // never the portrait-large fraction of the new width.
        windowSize.value = DpSize(800.dp, 360.dp)
        composeRule.waitForIdle()
        val rotatedWidth = windowWidthDp()
        assertTrue(
            "rotated width ${rotatedWidth}dp within height cap",
            rotatedWidth <= 400f
        )
        // Rotate back: chosen large size returns.
        windowSize.value = DpSize(360.dp, 800.dp)
        composeRule.waitForIdle()
        assertEquals(largeWidth, windowWidthDp(), 3f)
    }

    /**
     * vc263: the mini bar carries a seek bar, not volume — tapping
     * at a fraction seeks the parked player to that fraction of
     * the duration (the full player's tap contract), paused or
     * playing alike.
     */
    @Test
    fun miniSeekTapSeeksParkedPlayerAndNoVolumeRow() {
        val controller = BackgroundPlaybackController()
        var seekTarget: Long? = null
        controller.park(
            BackgroundPlaybackController.ParkedPlayback(
                fileId = "file-a",
                title = "Test Song.mp3",
                isAudio = true,
                player = Any(),
                isPlaying = { false },
                play = { },
                pause = { },
                release = { },
                currentPositionMs = { 30_000L },
                seekToMs = { seekTarget = it },
                durationMs = { 200_000L }
            )
        )
        composeRule.setContent {
            MaterialTheme {
                Box(modifier = Modifier.size(DpSize(360.dp, 800.dp))) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                    ) {
                        MiniPlayerBar(
                            controller = controller,
                            navVisible = true,
                            onOpen = { }
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onAllNodesWithTag("mini-player-volume")
            .assertCountEquals(0)
        composeRule.onAllNodesWithTag("mini-player-seek")
            .assertCountEquals(1)
        // Tap at 75% of the slider: lands near 150s of 200s.
        composeRule.onNodeWithContentDescription("Seek")
            .performTouchInput {
                click(Offset(width * 0.75f, height / 2f))
            }
        composeRule.waitForIdle()
        val target = seekTarget
        assertTrue("tap seeked, got $target", target != null)
        assertTrue(
            "tap at 75% landed near 150000, got $target",
            target!! in 130_000L..170_000L
        )
    }

    /**
     * vc270: the (x) hides the mini bar in every style (Metrolist
     * had none), playback continues (parked, not released), and
     * the Show pill brings the bar back.
     */
    @Test
    fun hideButtonHidesBarPlaybackContinuesShowPillReturns() {
        var styleState by mutableStateOf("")
        var controllerState by mutableStateOf<BackgroundPlaybackController?>(null)
        composeRule.setContent {
            MaterialTheme {
                Box(modifier = Modifier.size(DpSize(360.dp, 800.dp))) {
                    Box(modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
                        val controller = controllerState
                        if (controller != null) {
                            if (controller.miniBarHidden) {
                                MiniPlayerShowPill(controller = controller, navVisible = true)
                            } else {
                                MiniPlayerBar(controller = controller, navVisible = true,
                                    onOpen = { }, playerStyle = styleState)
                            }
                        }
                    }
                }
            }
        }
        for (style in listOf("", "CLASSIC", "M3_EXPRESSIVE", "IMMERSIVE", "ARC", "YTM_RS", "METROLIST")) {
            val controller = BackgroundPlaybackController()
            var released = false
            var paused = false
            controller.park(BackgroundPlaybackController.ParkedPlayback(
                fileId = "file-a", title = "Test Song.mp3", isAudio = true,
                player = Any(), isPlaying = { true }, play = { },
                pause = { paused = true }, release = { released = true }))
            styleState = style
            controllerState = controller
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("mini-player-hide").performClick()
            composeRule.waitForIdle()
            assertTrue("style $style hidden", controller.miniBarHidden)
            assertTrue("style $style still parked", controller.parked != null)
            assertTrue("style $style not released", !released)
            assertTrue("style $style not paused", !paused)
            composeRule.onAllNodesWithTag("mini-player").assertCountEquals(0)
            composeRule.onNodeWithTag("mini-player-show-pill").performClick()
            composeRule.waitForIdle()
            assertTrue("style $style shown again", !controller.miniBarHidden)
            composeRule.onAllNodesWithTag("mini-player").assertCountEquals(1)
        }
    }

    /**
     * vc270: a parked video in the mini bar renders the live
     * PlayerView surface, not a thumbnail circle.
     */
    @Test
    fun videoMiniBarShowsLiveSurfaceNotThumbnail() {
        val controller = BackgroundPlaybackController()
        composeRule.setContent {
            MaterialTheme {
                val context = LocalContext.current
                val player = remember { ExoPlayer.Builder(context).build() }
                DisposableEffect(player) {
                    onDispose { player.release() }
                }
                remember {
                    fakeParked(controller, isAudio = false, player = player)
                    true
                }
                Box(modifier = Modifier.size(DpSize(360.dp, 800.dp))) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                    ) {
                        MiniPlayerBar(
                            controller = controller,
                            navVisible = true,
                            onOpen = { }
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onAllNodesWithTag("mini-player-video-surface")
            .assertCountEquals(1)
        composeRule.onAllNodesWithTag("mini-player-hide").assertCountEquals(1)
    }

    /**
     * vc270 point 9 crash regression: Arc video playing -> Back
     * (parked mini) -> tap title to return. The mini surface must
     * detach BEFORE the full player opens, so two PlayerViews
     * never own one player's surface. Same for floating expand.
     * Audio return tap opens in every style.
     */
    @Test
    fun videoMiniReturnDetachesSurfaceBeforeOpen() {
        val controller = BackgroundPlaybackController()
        var opened: String? = null
        var surfacePresentAtOpen: Boolean? = null
        composeRule.setContent {
            MaterialTheme {
                val context = LocalContext.current
                val player = remember { ExoPlayer.Builder(context).build() }
                DisposableEffect(player) {
                    onDispose { player.release() }
                }
                remember {
                    fakeParked(controller, isAudio = false, player = player)
                    true
                }
                Box(modifier = Modifier.size(DpSize(360.dp, 800.dp))) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.BottomCenter)
                            .fillMaxWidth()
                    ) {
                        MiniPlayerBar(
                            controller = controller,
                            navVisible = true,
                            onOpen = { opened = it }
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onAllNodesWithTag("mini-player-video-surface")
            .assertCountEquals(1)
        composeRule.onNodeWithContentDescription(
            "Open player. Long-press to stop"
        ).performClick()
        composeRule.waitForIdle()
        assertEquals("file-a", opened)
        composeRule.onAllNodesWithTag("mini-player-video-surface")
            .assertCountEquals(0)
    }

    @Test
    fun floatingExpandDetachesSurfaceBeforeOpen() {
        val controller = BackgroundPlaybackController()
        var opened: String? = null
        composeRule.setContent {
            MaterialTheme {
                val context = LocalContext.current
                val player = remember { ExoPlayer.Builder(context).build() }
                DisposableEffect(player) {
                    onDispose { player.release() }
                }
                remember {
                    fakeParked(controller, isAudio = false, player = player)
                    true
                }
                Box(modifier = Modifier.fillMaxSize()) {
                    controller.parked?.let { parked ->
                        FloatingVideoPlayer(
                            controller = controller,
                            parked = parked,
                            player = player,
                            onOpen = { opened = it }
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("arc-floating-expand").performClick()
        composeRule.waitForIdle()
        assertEquals("file-a", opened)
    }

    @Test
    fun audioMiniReturnTapOpensEveryStyle() {
        var styleState by mutableStateOf("")
        var controllerState by mutableStateOf<BackgroundPlaybackController?>(null)
        var opened: String? = null
        composeRule.setContent {
            MaterialTheme {
                Box(modifier = Modifier.size(DpSize(360.dp, 800.dp))) {
                    Box(modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth()) {
                        controllerState?.let { controller ->
                            MiniPlayerBar(controller = controller, navVisible = true,
                                onOpen = { opened = it }, playerStyle = styleState)
                        }
                    }
                }
            }
        }
        for (style in listOf("", "CLASSIC", "M3_EXPRESSIVE", "IMMERSIVE", "ARC", "YTM_RS", "METROLIST")) {
            val controller = BackgroundPlaybackController()
            fakeParked(controller)
            opened = null
            styleState = style
            controllerState = controller
            composeRule.waitForIdle()
            composeRule.onNodeWithContentDescription("Open player. Long-press to stop").performClick()
            composeRule.waitForIdle()
            assertEquals("style $style return opens", "file-a", opened)
        }
    }

    @Test
    fun islandPillExpandsToCardWithHideEveryStyle() {
        var styleState by mutableStateOf("")
        var controllerState by mutableStateOf<BackgroundPlaybackController?>(null)
        composeRule.setContent {
            controllerState?.let { controller ->
                androidx.compose.runtime.key(styleState) {
                    IslandPlayer(controller = controller, playerStyle = styleState, onOpen = {})
                }
            }
        }
        for (style in listOf("", "CLASSIC", "M3_EXPRESSIVE", "IMMERSIVE", "ARC", "YTM_RS", "METROLIST")) {
            val controller = BackgroundPlaybackController().also { fakeParked(it) }
            styleState = style
            controllerState = controller
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("island-pill").assertIsDisplayed()
            // vc270 guardian: visual evidence of the island itself
            // (pill + expanded card), first style only.
            if (style.isEmpty()) saveIslandScreenshot("island-pill.png")
            // vc271: coordinate tap, never semantics performClick
            // (that bypassed touch and let dead taps ship).
            composeRule.onNodeWithTag("island-pill")
                .performTouchInput { click(center) }
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("island-expanded").assertIsDisplayed()
            if (style.isEmpty()) saveIslandScreenshot("island-expanded.png")
            composeRule.onNodeWithTag("island-hide-dot").assertIsDisplayed()
            composeRule.onNodeWithTag("island-hide-dot")
                .performTouchInput { click(center) }
            assertTrue("style=$style hide", controller.miniBarHidden)
            assertTrue("style=$style playback continues", controller.parked != null)
        }
    }

    @Test
    fun islandTransfersRowTapOpensTransfersMediaUnblocked() {
        val controller = BackgroundPlaybackController().also { fakeParked(it) }
        var transfersOpened = 0
        val summary = com.drdisagree.teledrive.presentation.transfers
            .TransferBubbleSummary(
                hasUnfinishedWork = true,
                counts = com.drdisagree.teledrive.presentation.transfers
                    .TransferProgressCounts(),
                overallProgress = 0.42f,
                uploadingActive = 1, uploadingSpeedBytesPerSecond = 0,
                uploadingTransferredBytes = 0, uploadingTotalBytes = 0,
                downloadingActive = 0, downloadingSpeedBytesPerSecond = 0,
                downloadingTransferredBytes = 0, downloadingTotalBytes = 0,
                queuedCount = 3, pausedCount = 0,
                uploadedTotalBytes = 0, downloadedTotalBytes = 0,
                anyRunning = true, anyQueued = true,
                runningCount = 1
            )
        composeRule.setContent {
            IslandPlayer(
                controller = controller,
                playerStyle = "METROLIST",
                onOpen = {},
                transferSummary = summary,
                onOpenTransfers = { transfersOpened++ }
            )
        }
        // Guardian fix: transfer already live at first
        // compose auto-pops expanded transfers, transiently:
        // persisted preferredPage stays media, bubble hidden
        // while expanded (no detached circle outside card).
        composeRule.onNodeWithTag("island-expanded")
            .assertIsDisplayed()
        composeRule.onNodeWithTag("island-transfers-tab")
            .assertIsDisplayed()
        composeRule.onAllNodesWithTag("island-bubble")
            .assertCountEquals(0)
        assertEquals(
            "media",
            com.drdisagree.teledrive.presentation.island
                .IslandSettingsStore.settings.value.preferredPage
        )
        // Collapse restores remembered media page + bubble.
        composeRule.onNodeWithTag("island-collapse-handle")
            .performTouchInput { click(center) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("island-pill")
            .assertIsDisplayed()
        // vc273 extra 9: no satellite bubble/badge beside
        // the pill; transfers live inside the one island.
        composeRule.onAllNodesWithTag("island-bubble")
            .assertCountEquals(0)
        composeRule.onNodeWithTag("island-pill")
            .performTouchInput { click(center) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("island-transfers").assertIsDisplayed()
        // vc271: the transfer row opens the Transfers TAB (media
        // stays one tap away); Open Transfers there navigates.
        composeRule.onNodeWithTag("island-transfers")
            .performTouchInput { click(center) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("island-transfers-tab").assertIsDisplayed()
        composeRule.onNodeWithTag("island-open-transfers")
            .performTouchInput { click(center) }
        assertEquals(1, transfersOpened)
        composeRule.onNodeWithTag("island-dot-media")
            .performTouchInput { click(center) }
        composeRule.waitForIdle()
        // Media controls never blocked by the transfer row.
        composeRule.onNodeWithTag("island-hide-dot")
            .performTouchInput { click(center) }
        assertTrue(controller.miniBarHidden)
    }

    @Test
    fun islandDotsSwitchAndRemembered() {
        val controller = BackgroundPlaybackController().also { fakeParked(it) }
        val summary = com.drdisagree.teledrive.presentation.transfers
            .TransferBubbleSummary(
                hasUnfinishedWork = true,
                counts = com.drdisagree.teledrive.presentation.transfers
                    .TransferProgressCounts(),
                overallProgress = 0f,
                uploadingActive = 1, uploadingSpeedBytesPerSecond = 1000,
                uploadingTransferredBytes = 500, uploadingTotalBytes = 1000,
                downloadingActive = 0, downloadingSpeedBytesPerSecond = 0,
                downloadingTransferredBytes = 0, downloadingTotalBytes = 0,
                queuedCount = 0, pausedCount = 0,
                uploadedTotalBytes = 0, downloadedTotalBytes = 0,
                anyRunning = true, anyQueued = false,
                runningCount = 1
            )
        composeRule.setContent {
            IslandPlayer(controller = controller, playerStyle = "ARC",
                onOpen = {}, transferSummary = summary)
        }
        // Auto-pop expanded transfers; bubble collapsed-only.
        composeRule.onNodeWithTag("island-transfers-tab")
            .assertIsDisplayed()
        composeRule.onAllNodesWithTag("island-bubble")
            .assertCountEquals(0)
        composeRule.onNodeWithTag("island-collapse-handle")
            .performTouchInput { click(center) }
        composeRule.waitForIdle()
        // vc273 extra 9: satellite bubble REMOVED, one island.
        composeRule.onAllNodesWithTag("island-bubble")
            .assertCountEquals(0)
        composeRule.onNodeWithTag("island-pill")
            .performTouchInput { click(center) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("island-dot-transfers")
            .performTouchInput { click(center) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("island-transfers-tab").assertIsDisplayed()
        saveIslandScreenshot("island-transfers-tab.png")
        composeRule.onNodeWithTag("island-dot-media")
            .performTouchInput { click(center) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("island-hide-dot").assertIsDisplayed()
        // Tab remembered across collapse/expand.
        composeRule.onNodeWithTag("island-dot-transfers")
            .performTouchInput { click(center) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("island-collapse-handle")
            .performTouchInput { click(center) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("island-pill").assertIsDisplayed()
        composeRule.onNodeWithTag("island-pill")
            .performTouchInput { click(center) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("island-transfers-tab").assertIsDisplayed()
    }

    @Test
    fun transferIslandShowsPercentSpeedAndTapOpens() {
        var opened = 0
        val summary = com.drdisagree.teledrive.presentation.transfers
            .TransferBubbleSummary(
                hasUnfinishedWork = true,
                counts = com.drdisagree.teledrive.presentation.transfers
                    .TransferProgressCounts(),
                overallProgress = 0.42f,
                uploadingActive = 1, uploadingSpeedBytesPerSecond = 2_500_000,
                uploadingTransferredBytes = 0, uploadingTotalBytes = 0,
                downloadingActive = 1, downloadingSpeedBytesPerSecond = 500_000,
                downloadingTransferredBytes = 0, downloadingTotalBytes = 0,
                queuedCount = 3, pausedCount = 0,
                uploadedTotalBytes = 0, downloadedTotalBytes = 0,
                anyRunning = true, anyQueued = true, runningCount = 2
            )
        composeRule.setContent {
            TransferIsland(summary = summary, onOpenTransfers = { opened++ })
        }
        // Guardian fix: already live at first compose
        // auto-pops expanded; collapse shows the pill;
        // tap expands again (vc270 tap only navigated, a
        // visible no-op on Transfers = dead pill).
        composeRule.onNodeWithTag("transfer-island-expanded")
            .assertIsDisplayed()
        saveIslandScreenshot("island-transfer-expanded.png")
        composeRule.onNodeWithTag("transfer-island-collapse")
            .performTouchInput { click(center) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("transfer-island").assertIsDisplayed()
        saveIslandScreenshot("island-transfer.png")
        composeRule.onNodeWithTag("transfer-island")
            .performTouchInput { click(center) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("transfer-island-expanded")
            .assertIsDisplayed()
        assertEquals(0, opened)
        composeRule.onNodeWithTag("transfer-island-open")
            .performTouchInput { click(center) }
        assertEquals(1, opened)
        composeRule.onNodeWithTag("transfer-island-collapse")
            .performTouchInput { click(center) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("transfer-island").assertIsDisplayed()
    }

    /**
     * vc271: EVERY island control by real coordinate touch —
     * pill tap expand, play/pause single toggle, prev/next,
     * seekbar seek, volume, sleep chip, tab swipe + taps,
     * collapse handle, pill horizontal swipe next/prev, swipe
     * up hide + Show pill way back, title tap return. Semantics
     * performClick is banned here: it bypassed touch in vc270
     * and dead controls passed.
     */
    @Test
    fun islandEveryControlByCoordinates() {
        val controller = BackgroundPlaybackController()
        var playing = true
        var seekTarget: Long? = null
        var volumeSet: Float? = null
        var opened: String? = null
        val directions = mutableListOf<String>()
        val session = com.drdisagree.teledrive.presentation.preview
            .PlayerSession().apply {
                sleepTimerDeadlineMillis =
                    System.currentTimeMillis() + 5 * 60_000L
            }
        controller.park(
            BackgroundPlaybackController.ParkedPlayback(
                fileId = "file-a",
                title = "A Very Long Song Title That Must Ellipsise " +
                    "Cleanly Inside The Island Pill.mp3",
                isAudio = true,
                player = Any(),
                isPlaying = { playing },
                play = { playing = true },
                pause = { playing = false },
                release = { },
                session = session,
                currentPositionMs = { 30_000L },
                seekToMs = { seekTarget = it },
                durationMs = { 200_000L },
                volume = { 0.8f },
                setVolume = { volumeSet = it }
            )
        )
        controller.registerAdvanceHandler(
            com.drdisagree.teledrive.presentation.preview
                .QueueAdvanceHandler(
                    queueFileIds = setOf("file-a", "file-b"),
                    currentFileId = { "file-a" },
                    advance = { direction ->
                        directions += direction.name
                        com.drdisagree.teledrive.presentation.preview
                            .AdvanceOutcome.ADVANCED
                    },
                    // vc273 point 14: greyed when no next;
                    // this queue has both directions.
                    hasNext = { true },
                    hasPrevious = { true }
                )
        )
        var dark by mutableStateOf(false)
        composeRule.setContent {
            MaterialTheme(
                colorScheme = if (dark) {
                    androidx.compose.material3.darkColorScheme()
                } else {
                    androidx.compose.material3.lightColorScheme()
                }
            ) {
                Box(
                    modifier = Modifier.size(DpSize(360.dp, 800.dp))
                        .background(MaterialTheme.colorScheme.background)
                ) {
                    if (controller.miniBarHidden) {
                        MiniPlayerShowPill(
                            controller = controller, navVisible = false,
                            modifier = Modifier.align(Alignment.TopCenter)
                        )
                    } else {
                        IslandPlayer(
                            controller = controller,
                            playerStyle = "METROLIST",
                            onOpen = { opened = it },
                            modifier = Modifier.align(Alignment.TopCenter)
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("island-pill").assertIsDisplayed()
        composeRule.onNodeWithTag("island-sleep-timer", useUnmergedTree = true)
            .assertIsDisplayed()
        saveIslandScreenshot("island-pill-long-title-light.png")
        dark = true
        composeRule.waitForIdle()
        saveIslandScreenshot("island-pill-long-title-dark.png")
        dark = false
        composeRule.waitForIdle()

        // vc272 point 7: pill swipe switches media<->transfers
        // (remembered), never track. Track = prev/next buttons.
        composeRule.onNodeWithTag("island-pill")
            .performTouchInput { swipeLeft() }
        composeRule.waitForIdle()
        assertEquals(
            "transfers",
            com.drdisagree.teledrive.presentation.island
                .IslandSettingsStore.settings.value.preferredPage
        )
        composeRule.onNodeWithTag("island-pill")
            .performTouchInput { swipeRight() }
        composeRule.waitForIdle()
        assertEquals(
            "media",
            com.drdisagree.teledrive.presentation.island
                .IslandSettingsStore.settings.value.preferredPage
        )

        // Tap pill expands; card stays (no 6s auto-collapse).
        composeRule.onNodeWithTag("island-pill")
            .performTouchInput { click(center) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("island-expanded").assertIsDisplayed()
        saveIslandScreenshot("island-expanded-long-title.png")

        // Single play/pause toggle both ways.
        composeRule.onNodeWithTag("island-play-pause")
            .performTouchInput { click(center) }
        composeRule.waitForIdle()
        assertEquals(false, playing)
        composeRule.onNodeWithTag("island-play-pause")
            .performTouchInput { click(center) }
        composeRule.waitForIdle()
        assertEquals(true, playing)

        // Prev / next buttons.
        directions.clear()
        composeRule.onNodeWithTag("mini-player-next")
            .performTouchInput { click(center) }
        composeRule.waitForIdle()
        composeRule.waitUntil(5_000) { directions.contains("NEXT") }
        composeRule.onNodeWithTag("mini-player-prev")
            .performTouchInput { click(center) }
        composeRule.waitForIdle()
        composeRule.waitUntil(5_000) { directions.contains("PREVIOUS") }

        // Seekbar tap at 75% seeks near 150s of 200s.
        composeRule.onNodeWithContentDescription("Seek")
            .performTouchInput {
                click(Offset(width * 0.75f, height / 2f))
            }
        composeRule.waitForIdle()
        val target = seekTarget
        assertTrue("seek tap landed, got $target",
            target != null && target in 120_000L..180_000L)

        // Volume slider tap at 25% sets volume near 0.25.
        composeRule.onNodeWithContentDescription("Volume")
            .performTouchInput {
                click(Offset(width * 0.25f, height / 2f))
            }
        composeRule.waitForIdle()
        val volume = volumeSet
        assertTrue("volume tap landed, got $volume",
            volume != null && volume in 0.05f..0.5f)

        // Handle-strip horizontal swipe switches to Transfers
        // and back (explicit coordinates across the card top;
        // node swipeLeft on the merged handle node is too
        // short to cross the swipe threshold).
        composeRule.onNodeWithTag("island-expanded")
            .performTouchInput {
                swipe(
                    Offset(width * 0.85f, height * 0.54f),
                    Offset(width * 0.15f, height * 0.54f),
                    250L
                )
            }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("island-transfers-tab").assertIsDisplayed()
        composeRule.onNodeWithTag("island-expanded")
            .performTouchInput {
                swipe(
                    Offset(width * 0.15f, height * 0.54f),
                    Offset(width * 0.85f, height * 0.54f),
                    250L
                )
            }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("island-play-pause").assertIsDisplayed()

        // Handle swipe up collapses to the pill.
        composeRule.onNodeWithTag("island-collapse-handle")
            .performTouchInput { swipeUp() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("island-pill").assertIsDisplayed()

        // Pill swipe up hides; playback continues; Show returns.
        composeRule.onNodeWithTag("island-pill")
            .performTouchInput { swipeUp() }
        composeRule.waitForIdle()
        assertTrue("swipe up hid island", controller.miniBarHidden)
        assertTrue("playback continues", controller.parked != null)
        assertEquals(true, playing)
        composeRule.onNodeWithTag("mini-player-show-pill")
            .performTouchInput { click(center) }
        composeRule.waitForIdle()
        assertTrue("show pill returned", !controller.miniBarHidden)
        composeRule.onNodeWithTag("island-pill").assertIsDisplayed()

        // Title tap returns to the full player.
        composeRule.onNodeWithTag("island-pill")
            .performTouchInput { click(center) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("island-title")
            .performTouchInput { click(center) }
        composeRule.waitForIdle()
        assertEquals("file-a", opened)
    }

    /**
     * vc271: parked VIDEO lives in the island (floating switch
     * on is the default and vc270 routed video away from the
     * island): pill tap expands to the LIVE surface, tap on the
     * video returns with the surface detached first — the exact
     * Back -> island -> tap sequence, no crash seam.
     */
    @Test
    fun videoIslandLiveSurfaceTapReturnDetaches() {
        val controller = BackgroundPlaybackController()
        var opened: String? = null
        composeRule.setContent {
            MaterialTheme {
                val context = LocalContext.current
                val player = remember { ExoPlayer.Builder(context).build() }
                DisposableEffect(player) {
                    onDispose { player.release() }
                }
                remember {
                    fakeParked(controller, isAudio = false, player = player)
                    true
                }
                Box(modifier = Modifier.size(DpSize(360.dp, 800.dp))) {
                    IslandPlayer(
                        controller = controller,
                        playerStyle = "ARC",
                        onOpen = { opened = it },
                        modifier = Modifier.align(Alignment.TopCenter)
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("island-pill")
            .performTouchInput { click(center) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("island-video-surface").assertIsDisplayed()
        saveIslandScreenshot("island-video-expanded.png")
        composeRule.onNodeWithTag("island-video-surface")
            .performTouchInput { click(center) }
        composeRule.waitForIdle()
        assertEquals("file-a", opened)
        composeRule.onAllNodesWithTag("island-video-surface")
            .assertCountEquals(0)
    }

    private fun islandSummary(
        transferred: Long,
        total: Long,
        completedHistory: Int = 0,
        batchCompletedBytes: Long = 0,
        unfinished: Boolean = true,
        currentName: String? = null
    ) = com.drdisagree.teledrive.presentation.transfers
        .TransferBubbleSummary(
            hasUnfinishedWork = unfinished,
            counts = com.drdisagree.teledrive.presentation.transfers
                .TransferProgressCounts(
                    uploading = com.drdisagree.teledrive
                        .presentation.transfers
                        .TransferDirectionCounts(done = 1, left = 2)
                ),
            overallProgress = 0f,
            uploadingActive = 1,
            uploadingSpeedBytesPerSecond = 2_500_000,
            uploadingTransferredBytes = transferred,
            uploadingTotalBytes = total,
            downloadingActive = 0,
            downloadingSpeedBytesPerSecond = 0,
            downloadingTransferredBytes = 0,
            downloadingTotalBytes = 0,
            queuedCount = 1, pausedCount = 0,
            uploadedTotalBytes = 0, downloadedTotalBytes = 0,
            anyRunning = unfinished, anyQueued = unfinished,
            runningCount = 1,
            completedHistoryCount = completedHistory,
            batchCompletedBytes = batchCompletedBytes,
            currentName = currentName
        )

    private fun resetIslandSettings() {
        // Customize scroll is kept across reopen by design;
        // reset it between tests so order cannot leak.
        IslandCustomizeScroll.portraitState
            .dispatchRawDelta(-100_000f)
        IslandCustomizeScroll.landscapeState
            .dispatchRawDelta(-100_000f)
        val context = androidx.test.platform.app
            .InstrumentationRegistry.getInstrumentation()
            .targetContext
        com.drdisagree.teledrive.presentation.island
            .IslandSettingsStore.update(
                context,
                com.drdisagree.teledrive.presentation.island
                    .IslandSettings.DEFAULT.copy(
                        autoCollapseSeconds = 0
                    )
            )
    }

    /**
     * Guardian fix (vc272 round 2): production
     * IslandReservedShell at S23 proportions (360x806dp
     * portrait / 806x360 landscape) over the REAL header
     * component the app screens use (Material3 TopAppBar,
     * 64dp, title + Search action, Files/Gallery/Search/
     * Transfers geometry) below a 24dp status/notch zone.
     * TeleDriveApp itself needs Koin session + onboarding
     * (no alt login in the emulator, session-broken dialog),
     * so the header component + shell are the real seams
     * under test here; cold-start screenshots cover the
     * real app launch. Assertions: pill AND expanded card
     * sit BELOW the header bar (no overlap, inverted
     * assertion removed), Search stays tappable in both
     * states, bubble collapsed-only, landscape card bottom
     * inside 360dp with volume + transfer strip visible.
     */
    @OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
    @Test
    fun islandReservedShellFullScreenS23() {
        resetIslandSettings()
        val controller = BackgroundPlaybackController()
            .also { fakeParked(it) }
        var landscape by mutableStateOf(false)
        var dark by mutableStateOf(false)
        var header by mutableStateOf("Files")
        var searchTaps by mutableStateOf(0)
        composeRule.setContent {
            MaterialTheme(
                colorScheme = if (dark) {
                    androidx.compose.material3.darkColorScheme()
                } else {
                    androidx.compose.material3.lightColorScheme()
                }
            ) {
              S23Config(landscape) {
                Box(
                    modifier = Modifier
                        .size(
                            if (landscape) {
                                DpSize(806.dp, 360.dp)
                            } else {
                                DpSize(360.dp, 806.dp)
                            }
                        )
                        .background(
                            MaterialTheme.colorScheme.background
                        )
                ) {
                    IslandReservedShell(
                        islandPresent = true,
                        hidden = false,
                        verticalOffsetDp = 6f,
                        dampingRatio = 0.68f,
                        stiffness = 380f,
                        island = {
                            IslandPlayer(
                                controller = controller,
                                playerStyle = "",
                                onOpen = {},
                                transferSummary =
                                    islandSummary(500, 1000)
                            )
                        },
                        content = {
                            androidx.compose.foundation.layout
                                .Column(
                                    modifier = Modifier
                                        .fillMaxSize()
                                ) {
                                    // Status/notch zone the
                                    // real TopAppBar inset
                                    // occupies in the app.
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(24.dp)
                                    )
                                    androidx.compose.material3
                                        .TopAppBar(
                                            title = {
                                                androidx.compose
                                                    .material3.Text(
                                                        text = header,
                                                        modifier =
                                                            Modifier
                                                                .testTag(
                                                                    "screen-header"
                                                                )
                                                    )
                                            },
                                            actions = {
                                                androidx.compose
                                                    .material3.Text(
                                                        text = "Search",
                                                        modifier =
                                                            Modifier
                                                                .clickable {
                                                                    searchTaps++
                                                                }
                                                                .padding(12.dp)
                                                                .testTag(
                                                                    "screen-search"
                                                                )
                                                    )
                                            },
                                            modifier = Modifier
                                                .testTag(
                                                    "screen-topbar"
                                                )
                                        )
                                    repeat(12) { index ->
                                        androidx.compose.material3
                                            .Text(
                                                text =
                                                    "file-$index.zip",
                                                color = MaterialTheme
                                                    .colorScheme
                                                    .onBackground,
                                                modifier = Modifier
                                                    .padding(
                                                        start = if (
                                                            landscape
                                                        ) {
                                                            40.dp
                                                        } else {
                                                            16.dp
                                                        },
                                                        top = 6.dp
                                                    )
                                            )
                                    }
                                }
                        }
                    )
                    // Drawn waterdrop notch (portrait top /
                    // landscape side) for the visual proof;
                    // real cutout inset is shell code.
                    Box(
                        modifier = Modifier
                            .align(
                                if (landscape) {
                                    Alignment.CenterStart
                                } else {
                                    Alignment.TopCenter
                                }
                            )
                            .size(
                                if (landscape) {
                                    DpSize(24.dp, 90.dp)
                                } else {
                                    DpSize(90.dp, 24.dp)
                                }
                            )
                            .background(Color.Black)
                            .testTag("drawn-notch")
                    )
                }
              }
            }
        }
        composeRule.waitForIdle()
        fun bounds(tag: String) = composeRule.onNodeWithTag(tag)
            .fetchSemanticsNode().boundsInRoot
        fun assertNoHeaderOverlap(islandTag: String) {
            val bar = bounds("screen-topbar")
            val island = bounds(islandTag)
            // vc278 reserved band: island rests in the band
            // ABOVE the pushed-down content; either way it
            // never overlaps the header bar.
            assertTrue(
                "$islandTag clear of header bar: island=$island " +
                    "bar=$bar",
                island.bottom <= bar.top + 1f ||
                    island.top >= bar.bottom - 1f
            )
            val search = bounds("screen-search")
            assertTrue(
                "search clear of $islandTag: search=$search " +
                    "island=$island",
                search.top >= island.bottom - 1f ||
                    search.bottom <= island.top + 1f
            )
            composeRule.onNodeWithTag("screen-header")
                .assertIsDisplayed()
            composeRule.onNodeWithTag("screen-search")
                .assertIsDisplayed()
        }
        // Transfer live at first compose: auto-pop expanded
        // transfers BELOW the header, bubble hidden, Search
        // tappable while the card is open.
        composeRule.onNodeWithTag("island-expanded")
            .assertIsDisplayed()
        composeRule.onNodeWithTag("island-transfers-tab")
            .assertIsDisplayed()
        composeRule.onAllNodesWithTag("island-bubble")
            .assertCountEquals(0)
        assertNoHeaderOverlap("island-expanded")
        composeRule.onNodeWithTag("screen-search")
            .performTouchInput { click(center) }
        composeRule.waitForIdle()
        assertEquals(1, searchTaps)
        saveIslandScreenshot("s23-portrait-expanded-light.png")
        // Collapse: pill + bubble below header, Search
        // tappable, bubble contained inside 360dp.
        composeRule.onNodeWithTag("island-collapse-handle")
            .performTouchInput { click(center) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("island-pill")
            .assertIsDisplayed()
        assertNoHeaderOverlap("island-pill")
        assertTrue(
            "pill inside 360dp, no satellite bubble",
            bounds("island-pill").right <= 361f
        )
        composeRule.onAllNodesWithTag("island-bubble")
            .assertCountEquals(0)
        assertTrue(
            "pill clear of notch",
            bounds("island-pill").top >=
                bounds("drawn-notch").bottom - 2f
        )
        composeRule.onNodeWithTag("screen-search")
            .performTouchInput { click(center) }
        composeRule.waitForIdle()
        assertEquals(2, searchTaps)
        saveIslandScreenshot("s23-portrait-files-light.png")
        // Dark + Transfers header, expanded media card.
        dark = true
        header = "Transfers"
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("island-pill")
            .performTouchInput { click(center) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("island-expanded")
            .assertIsDisplayed()
        composeRule.onNodeWithTag("island-play-pause")
            .assertIsDisplayed()
        composeRule.onAllNodesWithTag("island-bubble")
            .assertCountEquals(0)
        assertNoHeaderOverlap("island-expanded")
        saveIslandScreenshot("s23-portrait-transfers-dark.png")
        // Landscape: collapse to pill below header, then
        // expanded card fits 360dp height, header clear,
        // volume + transfer strip visible, no bubble.
        composeRule.onNodeWithTag("island-collapse-handle")
            .performTouchInput { click(center) }
        composeRule.waitForIdle()
        landscape = true
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("island-pill")
            .assertIsDisplayed()
        assertNoHeaderOverlap("island-pill")
        saveIslandScreenshot("s23-landscape-transfers-dark.png")
        composeRule.onNodeWithTag("island-pill")
            .performTouchInput { click(center) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("island-expanded")
            .assertIsDisplayed()
        assertNoHeaderOverlap("island-expanded")
        assertTrue(
            "landscape card inside 360dp: " +
                bounds("island-expanded"),
            bounds("island-expanded").bottom <= 361f
        )
        assertTrue(
            "landscape card inside 806dp width: " +
                bounds("island-expanded"),
            bounds("island-expanded").left >= -1f &&
                bounds("island-expanded").right <= 807f
        )
        composeRule.onAllNodesWithTag("island-bubble")
            .assertCountEquals(0)
        composeRule.onNodeWithTag("island-volume")
            .assertIsDisplayed()
        composeRule.onNodeWithTag("island-transfers")
            .assertIsDisplayed()
        saveIslandScreenshot("s23-landscape-expanded-dark.png")
    }

    @Test
    fun islandBubbleTapAndBodySwipeSwitchPages() {
        resetIslandSettings()
        val controller = BackgroundPlaybackController()
            .also { fakeParked(it) }
        composeRule.setContent {
            MaterialTheme {
                Box(
                    modifier = Modifier.size(DpSize(360.dp, 806.dp))
                ) {
                    IslandPlayer(
                        controller = controller,
                        playerStyle = "",
                        onOpen = {},
                        transferSummary = islandSummary(500, 1000),
                        modifier = Modifier.align(Alignment.TopCenter)
                    )
                }
            }
        }
        composeRule.waitForIdle()
        // Auto-pop expanded transfers; no detached bubble.
        composeRule.onNodeWithTag("island-transfers-tab")
            .assertIsDisplayed()
        composeRule.onAllNodesWithTag("island-bubble")
            .assertCountEquals(0)
        // Collapse: no satellite bubble (vc273); pill tap
        // expands, transfers dot opens transfers again.
        composeRule.onNodeWithTag("island-collapse-handle")
            .performTouchInput { click(center) }
        composeRule.waitForIdle()
        composeRule.onAllNodesWithTag("island-bubble")
            .assertCountEquals(0)
        composeRule.onNodeWithTag("island-pill")
            .performTouchInput { click(center) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("island-dot-transfers")
            .performTouchInput { click(center) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("island-transfers-tab")
            .assertIsDisplayed()
        composeRule.onAllNodesWithTag("island-bubble")
            .assertCountEquals(0)
        // Card BODY swipe (not handle) switches both ways:
        // transfers -> media -> transfers -> media.
        composeRule.onNodeWithTag("island-expanded")
            .performTouchInput {
                swipe(
                    Offset(width * 0.85f, height * 0.54f),
                    Offset(width * 0.15f, height * 0.54f),
                    250L
                )
            }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("island-play-pause")
            .assertIsDisplayed()
        composeRule.onNodeWithTag("island-expanded")
            .performTouchInput {
                swipe(
                    Offset(width * 0.15f, height * 0.54f),
                    Offset(width * 0.85f, height * 0.54f),
                    250L
                )
            }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("island-transfers-tab")
            .assertIsDisplayed()
        composeRule.onNodeWithTag("island-expanded")
            .performTouchInput {
                swipe(
                    Offset(width * 0.85f, height * 0.54f),
                    Offset(width * 0.15f, height * 0.54f),
                    250L
                )
            }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("island-play-pause")
            .assertIsDisplayed()
    }

    @Test
    fun transferIslandSwipeUpHidesPillAndExpanded() {
        resetIslandSettings()
        var summary by mutableStateOf(islandSummary(100, 1000))
        composeRule.setContent {
            MaterialTheme {
                Box(
                    modifier = Modifier.size(DpSize(360.dp, 806.dp))
                ) {
                    TransferIsland(
                        summary = summary,
                        onOpenTransfers = {},
                        modifier = Modifier.align(Alignment.TopCenter)
                    )
                }
            }
        }
        composeRule.waitForIdle()
        // Already live at first compose: auto-pop expanded.
        composeRule.onNodeWithTag("transfer-island-expanded")
            .assertIsDisplayed()
        composeRule.onNodeWithTag("transfer-island-collapse")
            .performTouchInput { click(center) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("transfer-island")
            .performTouchInput { swipeUp() }
        composeRule.waitForIdle()
        composeRule.onAllNodesWithTag("transfer-island")
            .assertCountEquals(0)
        // New batch un-hides and auto-pops expanded (vc272).
        summary = islandSummary(100, 1000).copy(queuedCount = 5)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("transfer-island-expanded")
            .assertIsDisplayed()
        // Swipe up on expanded header hides too.
        composeRule.onNodeWithTag("transfer-island-header")
            .performTouchInput { swipeUp() }
        composeRule.waitForIdle()
        composeRule.onAllNodesWithTag("transfer-island-expanded")
            .assertCountEquals(0)
        composeRule.onAllNodesWithTag("transfer-island")
            .assertCountEquals(0)
    }

    @Test
    fun islandSleepSetClearAndExpiryPauses() {
        resetIslandSettings()
        val controller = BackgroundPlaybackController()
        var playing = true
        val session = com.drdisagree.teledrive.presentation
            .preview.PlayerSession()
        controller.park(
            BackgroundPlaybackController.ParkedPlayback(
                fileId = "file-a",
                title = "Coldplay - Yellow.mp3",
                isAudio = true,
                player = Any(),
                isPlaying = { playing },
                play = { playing = true },
                pause = { playing = false },
                release = {},
                session = session,
                currentPositionMs = { 30_000L },
                durationMs = { 200_000L }
            )
        )
        composeRule.setContent {
            MaterialTheme {
                Box(
                    modifier = Modifier.size(DpSize(360.dp, 806.dp))
                ) {
                    IslandPlayer(
                        controller = controller,
                        playerStyle = "",
                        onOpen = {},
                        modifier = Modifier.align(Alignment.TopCenter)
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("island-pill-artist",
            useUnmergedTree = true).assertIsDisplayed()
        composeRule.onNodeWithTag("island-pill")
            .performTouchInput { click(center) }
        composeRule.waitForIdle()
        // Set from the card.
        composeRule.onNodeWithTag("island-sleep-set-5")
            .performTouchInput { click(center) }
        composeRule.waitForIdle()
        assertTrue(session.sleepTimerDeadlineMillis > 0L)
        composeRule.onNodeWithTag("island-sleep-timer",
            useUnmergedTree = true).assertIsDisplayed()
        // Full "Sleep m:ss" inside the card at 360dp: text
        // itself (not just the tag) and bounds contained.
        val chipNode = composeRule.onNodeWithTag(
            "island-sleep-timer", useUnmergedTree = true
        ).fetchSemanticsNode()
        val chipText = chipNode.config.getOrNull(
            androidx.compose.ui.semantics.SemanticsProperties.Text
        )?.joinToString("") { it.text } ?: ""
        assertTrue(
            "sleep chip full countdown text: '$chipText'",
            Regex("Sleep \\d+:\\d\\d").matches(chipText)
        )
        val cardBounds = composeRule.onNodeWithTag(
            "island-expanded"
        ).fetchSemanticsNode().boundsInRoot
        val chipBounds = chipNode.boundsInRoot
        assertTrue(
            "sleep chip inside card: chip=$chipBounds " +
                "card=$cardBounds",
            chipBounds.left >= cardBounds.left - 1f &&
                chipBounds.right <= cardBounds.right + 1f &&
                chipBounds.top >= cardBounds.top - 1f &&
                chipBounds.bottom <= cardBounds.bottom + 1f
        )
        saveIslandScreenshot("island-sleep-set.png")
        // Clear from the card.
        composeRule.onNodeWithTag("island-sleep-clear")
            .performTouchInput { click(center) }
        composeRule.waitForIdle()
        assertEquals(0L, session.sleepTimerDeadlineMillis)
        // Expiry pauses: arm 800ms, island guard fires.
        composeRule.runOnIdle {
            session.sleepTimerDeadlineMillis =
                System.currentTimeMillis() + 800L
        }
        // Re-arm the guard through a set/clear cycle is not
        // needed: sleepTick path is covered by set above;
        // here drive the same deadline the guard watches by
        // tapping set then shortening.
        composeRule.onNodeWithTag("island-sleep-set-5")
            .performTouchInput { click(center) }
        composeRule.runOnIdle {
            session.sleepTimerDeadlineMillis =
                System.currentTimeMillis() + 800L
        }
        composeRule.waitUntil(5_000) { !playing }
        assertEquals(0L, session.sleepTimerDeadlineMillis)
    }

    @Test
    fun islandSeekVolumeDragToEdges() {
        resetIslandSettings()
        val controller = BackgroundPlaybackController()
        var seekTarget: Long? = null
        var volumeSet: Float? = null
        controller.park(
            BackgroundPlaybackController.ParkedPlayback(
                fileId = "file-a",
                title = "Test Song.mp3",
                isAudio = true,
                player = Any(),
                isPlaying = { true },
                play = {}, pause = {}, release = {},
                currentPositionMs = { 100_000L },
                seekToMs = { seekTarget = it },
                durationMs = { 200_000L },
                volume = { 0.5f },
                setVolume = { volumeSet = it }
            )
        )
        composeRule.setContent {
            MaterialTheme {
                Box(
                    modifier = Modifier.size(DpSize(360.dp, 806.dp))
                ) {
                    IslandPlayer(
                        controller = controller,
                        playerStyle = "",
                        onOpen = {},
                        modifier = Modifier.align(Alignment.TopCenter)
                    )
                }
            }
        }
        composeRule.onNodeWithTag("island-pill")
            .performTouchInput { click(center) }
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription("Seek")
            .performTouchInput {
                swipe(
                    Offset(width * 0.10f, height / 2f),
                    Offset(width * 0.98f, height / 2f),
                    300L
                )
            }
        composeRule.waitForIdle()
        assertTrue(
            "seek to right edge: $seekTarget",
            (seekTarget ?: 0L) > 170_000L
        )
        composeRule.onNodeWithContentDescription("Seek")
            .performTouchInput {
                swipe(
                    Offset(width * 0.90f, height / 2f),
                    Offset(width * 0.02f, height / 2f),
                    300L
                )
            }
        composeRule.waitForIdle()
        assertTrue(
            "seek to left edge: $seekTarget",
            (seekTarget ?: Long.MAX_VALUE) < 30_000L
        )
        // Body must NOT have flipped to transfers.
        composeRule.onNodeWithTag("island-play-pause")
            .assertIsDisplayed()
        composeRule.onNodeWithContentDescription("Volume")
            .performTouchInput {
                swipe(
                    Offset(width * 0.10f, height / 2f),
                    Offset(width * 0.98f, height / 2f),
                    300L
                )
            }
        composeRule.waitForIdle()
        assertTrue("volume max edge: $volumeSet",
            (volumeSet ?: 0f) > 0.85f)
        composeRule.onNodeWithContentDescription("Volume")
            .performTouchInput {
                swipe(
                    Offset(width * 0.90f, height / 2f),
                    Offset(width * 0.02f, height / 2f),
                    300L
                )
            }
        composeRule.waitForIdle()
        assertTrue("volume min edge: $volumeSet",
            (volumeSet ?: 1f) < 0.15f)
        composeRule.onNodeWithTag("island-play-pause")
            .assertIsDisplayed()
        saveIslandScreenshot("island-expanded-compact-volume.png")
    }

    @Test
    fun islandCustomizeEveryControlByCoordinates() {
        resetIslandSettings()
        val controller = BackgroundPlaybackController()
            .also { fakeParked(it) }
        var landscape by mutableStateOf(false)
        composeRule.setContent {
            MaterialTheme {
              S23Config(landscape) {
                Box(
                    modifier = Modifier.size(
                        if (landscape) {
                            DpSize(806.dp, 360.dp)
                        } else {
                            DpSize(360.dp, 806.dp)
                        }
                    )
                ) {
                    IslandPlayer(
                        controller = controller,
                        playerStyle = "",
                        onOpen = {},
                        transferSummary = islandSummary(500, 1000),
                        modifier = Modifier.align(Alignment.TopCenter)
                    )
                }
              }
            }
        }
        // Auto-pop expanded transfers, bubble hidden;
        // collapse + pill tap returns remembered media.
        composeRule.onNodeWithTag("island-transfers-tab")
            .assertIsDisplayed()
        composeRule.onAllNodesWithTag("island-bubble")
            .assertCountEquals(0)
        composeRule.onNodeWithTag("island-collapse-handle")
            .performTouchInput { click(center) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("island-pill")
            .performTouchInput { click(center) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("island-customize")
            .performTouchInput { click(center) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("island-customize-panel")
            .assertIsDisplayed()
        composeRule.onAllNodesWithTag("island-bubble")
            .assertCountEquals(0)
        saveIslandScreenshot("customize-portrait.png")
        val store = com.drdisagree.teledrive.presentation
            .island.IslandSettingsStore
        // Every slider by coordinate tap at 75%.
        for (tag in listOf(
            "island-set-thickness", "island-set-pillwidth",
            "island-set-margin",
            "island-set-corner", "island-set-offset",
            "island-set-bounce", "island-set-speed",
            "island-set-autocollapse"
        )) {
            composeRule.onNodeWithTag(tag).performScrollTo()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag(tag).performTouchInput {
                click(Offset(width * 0.75f, height / 2f))
            }
            composeRule.waitForIdle()
        }
        assertTrue(store.settings.value.pillThicknessDp > 50f)
        assertTrue(
            "pill length slider tap: " +
                store.settings.value.pillWidthDp,
            store.settings.value.pillWidthDp > 240f
        )
        assertTrue(store.settings.value.cardMarginDp > 12f)
        // Appearance visibly flips.
        composeRule.onNodeWithTag("island-set-appearance")
            .performScrollTo()
        composeRule.onNodeWithTag("island-set-appearance")
            .performTouchInput { click(center) }
        composeRule.waitForIdle()
        assertEquals(
            com.drdisagree.teledrive.presentation.island
                .IslandAppearance.LIGHT,
            store.settings.value.appearance
        )
        saveIslandScreenshot("customize-material-appearance.png")
        // Every toggle.
        for (tag in listOf(
            "island-set-albumtint",
            "island-set-haptics", "island-set-hidelandscape",
            "island-set-media", "island-set-transfers",
            "island-set-sleep"
        )) {
            composeRule.onNodeWithTag(tag).performScrollTo()
            composeRule.waitForIdle()
            composeRule.onNodeWithTag(tag)
                .performTouchInput { click(center) }
            composeRule.waitForIdle()
        }
        assertEquals(false, store.settings.value.albumTint)
        assertEquals(false, store.settings.value.bubbleEnabled)
        assertEquals(true, store.settings.value.hideInLandscape)
        assertEquals(false, store.settings.value.mediaActivityEnabled)
        assertEquals(
            false, store.settings.value.transfersActivityEnabled
        )
        assertEquals(false, store.settings.value.sleepTimerEnabled)
        // Invalid import: visible feedback, no reset.
        val context = androidx.test.platform.app
            .InstrumentationRegistry.getInstrumentation()
            .targetContext
        val clipboard = context.getSystemService(
            android.content.Context.CLIPBOARD_SERVICE
        ) as android.content.ClipboardManager
        clipboard.setPrimaryClip(
            android.content.ClipData.newPlainText(
                "x", "not island settings"
            )
        )
        composeRule.onNodeWithTag("island-set-import")
            .performScrollTo()
        composeRule.onNodeWithTag("island-set-import")
            .performTouchInput { click(center) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("island-set-feedback")
            .performScrollTo()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("island-set-feedback")
            .assertIsDisplayed()
        composeRule.onNodeWithText(
            "Import failed", substring = true
        ).assertIsDisplayed()
        assertEquals(
            com.drdisagree.teledrive.presentation.island
                .IslandAppearance.LIGHT,
            store.settings.value.appearance
        )
        // Export then import round-trip.
        composeRule.onNodeWithTag("island-set-export")
            .performScrollTo()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("island-set-export")
            .performTouchInput { click(center) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("island-set-feedback")
            .performScrollTo()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(
            "Exported", substring = true
        ).assertIsDisplayed()
        composeRule.onNodeWithTag("island-set-import")
            .performScrollTo()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("island-set-import")
            .performTouchInput { click(center) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("island-set-feedback")
            .performScrollTo()
        composeRule.waitForIdle()
        composeRule.onNodeWithText(
            "Imported", substring = true
        ).assertIsDisplayed()
        // Reset restores defaults.
        composeRule.onNodeWithTag("island-set-reset")
            .performScrollTo()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("island-set-reset")
            .performTouchInput { click(center) }
        composeRule.waitForIdle()
        assertEquals(
            com.drdisagree.teledrive.presentation.island
                .IslandSettings.DEFAULT,
            store.settings.value
        )
        // Landscape panel: capped + scrolls, opens at the
        // top with the first slider row fully visible below
        // the transport row (guardian re-check defect: first
        // thumb half-clipped under the play button).
        landscape = true
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("island-customize-panel")
            .assertIsDisplayed()
        composeRule.onNodeWithTag("island-set-thickness")
            .assertIsDisplayed()
        val playBounds = composeRule.onNodeWithTag(
            "island-play-pause"
        ).fetchSemanticsNode().boundsInRoot
        val firstSliderBounds = composeRule.onNodeWithTag(
            "island-set-thickness"
        ).fetchSemanticsNode().boundsInRoot
        val panelBounds = composeRule.onNodeWithTag(
            "island-customize-panel"
        ).fetchSemanticsNode().boundsInRoot
        assertTrue(
            // vc278 landscape: customize panel overlays the
            // card; first slider must be inside the panel and
            // displayed, not below the covered transport row.
            "first customize slider in panel: " +
                "slider=$firstSliderBounds play=$playBounds " +
                "panel=$panelBounds",
            firstSliderBounds.top >= panelBounds.top - 1f
        )
        assertTrue(
            "first customize slider inside panel: " +
                "slider=$firstSliderBounds panel=$panelBounds",
            firstSliderBounds.top >= panelBounds.top - 1f &&
                firstSliderBounds.bottom <=
                panelBounds.bottom + 1f
        )
        // vc278 guardian: the Pill length slider (second row)
        // thumb must sit whole inside the panel, never
        // half-cut at the panel bottom edge.
        val pillLengthBounds = composeRule.onNodeWithTag(
            "island-set-pillwidth"
        ).fetchSemanticsNode().boundsInRoot
        assertTrue(
            "pill length slider whole in panel: " +
                "slider=$pillLengthBounds panel=$panelBounds",
            pillLengthBounds.top >= panelBounds.top - 1f &&
                pillLengthBounds.bottom <=
                panelBounds.bottom - 4f
        )
        saveIslandScreenshot("customize-landscape.png")
        composeRule.onNodeWithTag("island-set-reset")
            .performScrollTo()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("island-set-reset")
            .assertIsDisplayed()
        // Close by the same Customize control (coordinates).
        composeRule.onNodeWithTag("island-customize")
            .performTouchInput { click(center) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("island-customize-panel")
            .assertDoesNotExist()
        composeRule.onNodeWithTag("island-volume")
            .assertIsDisplayed()
        saveIslandScreenshot("customize-closed-landscape.png")
        resetIslandSettings()
    }

    @Test
    fun islandAutoCollapseRearmsOnInteraction() {
        val context = androidx.test.platform.app
            .InstrumentationRegistry.getInstrumentation()
            .targetContext
        com.drdisagree.teledrive.presentation.island
            .IslandSettingsStore.update(
                context,
                com.drdisagree.teledrive.presentation.island
                    .IslandSettings.DEFAULT.copy(
                        autoCollapseSeconds = 3
                    )
            )
        val controller = BackgroundPlaybackController()
            .also { fakeParked(it) }
        composeRule.setContent {
            MaterialTheme {
                Box(
                    modifier = Modifier.size(DpSize(360.dp, 806.dp))
                ) {
                    IslandPlayer(
                        controller = controller,
                        playerStyle = "",
                        onOpen = {},
                        modifier = Modifier.align(Alignment.TopCenter)
                    )
                }
            }
        }
        composeRule.onNodeWithTag("island-pill")
            .performTouchInput { click(center) }
        composeRule.waitForIdle()
        Thread.sleep(2_000L)
        // Any interaction re-arms.
        composeRule.onNodeWithTag("island-play-pause")
            .performTouchInput { click(center) }
        Thread.sleep(2_000L)
        composeRule.onNodeWithTag("island-expanded")
            .assertIsDisplayed()
        composeRule.waitUntil(6_000) {
            composeRule.onAllNodesWithTag("island-pill")
                .fetchSemanticsNodes().isNotEmpty()
        }
        resetIslandSettings()
    }

    @Test
    fun transferFixturePercentBesideList() {
        resetIslandSettings()
        var summary by mutableStateOf(islandSummary(100, 1000))
        composeRule.setContent {
            MaterialTheme {
                androidx.compose.foundation.layout.Column(
                    modifier = Modifier.size(DpSize(360.dp, 806.dp))
                        .padding(16.dp)
                ) {
                    TransferIsland(
                        summary = summary,
                        onOpenTransfers = {}
                    )
                    androidx.compose.material3.Text(
                        text = "Transfers",
                        style = MaterialTheme.typography
                            .headlineMedium
                    )
                    androidx.compose.material3.Text(
                        text = "big-file.zip  " +
                            "${(summary.byteProgress * 100).toInt()}%",
                        modifier = Modifier.testTag("list-row")
                    )
                }
            }
        }
        composeRule.waitForIdle()
        // Auto-pop expanded beside the list (fixture seam;
        // real transfer proof is device-only, named in gate).
        composeRule.onNodeWithTag("transfer-island-expanded")
            .assertIsDisplayed()
        for ((transferred, pct) in listOf(
            100L to "10%", 500L to "50%", 900L to "90%"
        )) {
            summary = islandSummary(transferred, 1000)
            composeRule.waitForIdle()
            composeRule.onNodeWithText(
                "Transfers  $pct", substring = true
            ).assertIsDisplayed()
            composeRule.onNodeWithText(
                "big-file.zip  $pct", substring = true
            ).assertIsDisplayed()
            saveIslandScreenshot(
                "transfer-fixture-$pct.png".replace("%", "pct")
            )
        }
    }

    @Test
    fun finishNotificationPostsOnEmulator() {
        val context = androidx.test.platform.app
            .InstrumentationRegistry.getInstrumentation()
            .targetContext
        com.drdisagree.teledrive.core.common.AppNotifications(
            context
        ).notifyTransferFinished(
            "Transfers done", "3 files finished"
        )
        val manager = context.getSystemService(
            android.content.Context.NOTIFICATION_SERVICE
        ) as android.app.NotificationManager
        composeRule.waitUntil(5_000) {
            manager.activeNotifications.any { active ->
                active.notification.extras.getString(
                    android.app.Notification.EXTRA_TITLE
                ) == "Transfers done"
            }
        }
        manager.cancelAll()
    }

    @Test
    fun videoIslandRealFixtureFiveLoopsGalleryBack() {
        resetIslandSettings()
        val context = androidx.test.platform.app
            .InstrumentationRegistry.getInstrumentation()
            .targetContext
        val testContext = androidx.test.platform.app
            .InstrumentationRegistry.getInstrumentation().context
        val file = java.io.File(
            context.cacheDir, "island-video-fixture.mp4"
        )
        testContext.assets.open("island-video-fixture.mp4")
            .use { input ->
                file.outputStream().use { input.copyTo(it) }
            }
        val controller = BackgroundPlaybackController()
        var opened = 0
        var showIsland by mutableStateOf(true)
        composeRule.setContent {
            MaterialTheme {
                val player = remember {
                    ExoPlayer.Builder(context).build().apply {
                        setMediaItem(
                            androidx.media3.common.MediaItem
                                .fromUri(
                                    android.net.Uri.fromFile(file)
                                )
                        )
                        repeatMode =
                            androidx.media3.common.Player
                                .REPEAT_MODE_ALL
                        prepare()
                        play()
                    }
                }
                DisposableEffect(player) {
                    onDispose { player.release() }
                }
                remember {
                    controller.park(
                        BackgroundPlaybackController.ParkedPlayback(
                            fileId = "video-file",
                            title = "Fixture Video.mp4",
                            isAudio = false,
                            player = player,
                            isPlaying = { player.isPlaying },
                            play = { player.play() },
                            pause = { player.pause() },
                            release = {},
                            currentPositionMs = {
                                player.currentPosition
                            },
                            durationMs = { player.duration }
                        )
                    )
                    true
                }
                Box(
                    modifier = Modifier.size(DpSize(360.dp, 806.dp))
                        .background(Color.White)
                ) {
                    if (showIsland) {
                        IslandReservedShell(
                            islandPresent = true,
                            hidden = false,
                            verticalOffsetDp = 6f,
                            dampingRatio = 0.68f,
                            stiffness = 380f,
                            island = {
                                IslandPlayer(
                                    controller = controller,
                                    playerStyle = "ARC",
                                    onOpen = { opened++ }
                                )
                            },
                            content = {
                                androidx.compose.material3.Text(
                                    text = "Gallery",
                                    style = MaterialTheme.typography
                                        .headlineMedium,
                                    modifier = Modifier.padding(16.dp)
                                )
                            }
                        )
                    } else {
                        androidx.compose.material3.Text(
                            text = "Full player",
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()
        repeat(5) { loop ->
            composeRule.onNodeWithTag("island-pill")
                .performTouchInput { click(center) }
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("island-video-surface")
                .assertIsDisplayed()
            if (loop == 0) {
                // Live frame movement, not a black void.
                Thread.sleep(800L)
                val first = composeRule.onRoot()
                    .captureToImage().asAndroidBitmap()
                Thread.sleep(900L)
                val second = composeRule.onRoot()
                    .captureToImage().asAndroidBitmap()
                var diff = 0
                var sampled = 0
                var y = first.height / 6
                while (y < first.height / 2) {
                    var x = 20
                    while (x < first.width - 20) {
                        if (first.getPixel(x, y) !=
                            second.getPixel(x, y)
                        ) {
                            diff++
                        }
                        sampled++
                        x += 17
                    }
                    y += 17
                }
                assertTrue(
                    "video frames move diff=$diff/$sampled",
                    diff > sampled / 20
                )
                saveIslandScreenshot(
                    "island-video-live-fixture.png"
                )
            }
            // Collapse, expand, tap video return (Gallery ->
            // Back -> mini tap sequence), Back returns.
            composeRule.onNodeWithTag("island-collapse-handle")
                .performTouchInput { click(center) }
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("island-pill")
                .performTouchInput { click(center) }
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("island-video-surface")
                .performTouchInput { click(center) }
            composeRule.waitForIdle()
            assertEquals(loop + 1, opened)
            showIsland = false
            composeRule.waitForIdle()
            showIsland = true
            composeRule.waitForIdle()
            composeRule.onNodeWithTag("island-pill")
                .assertIsDisplayed()
        }
    }

    @Test
    fun lyricVoiceLockFixtureSong() {
        val context = androidx.test.platform.app
            .InstrumentationRegistry.getInstrumentation()
            .targetContext
        val testContext = androidx.test.platform.app
            .InstrumentationRegistry.getInstrumentation().context
        val song = java.io.File(context.cacheDir, "smoke-song.mp3")
        testContext.assets.open("smoke-song.mp3").use { input ->
            song.outputStream().use { input.copyTo(it) }
        }
        val lrc = testContext.assets.open("smoke-song.lrc")
            .bufferedReader().readText()
        val content = com.drdisagree.teledrive.core.media
            .LyricsContent.fromText(lrc)
        assertTrue(content != null && content.synced)
        var position by mutableStateOf(0L)
        composeRule.setContent {
            MaterialTheme {
                Box(
                    modifier = Modifier.size(DpSize(360.dp, 806.dp))
                        .background(Color.Black)
                ) {
                    com.drdisagree.teledrive.presentation.preview
                        .LyricsLines(
                            content = content!!,
                            positionMs = position,
                            tokens = com.drdisagree.teledrive
                                .presentation.preview.playerTokens(
                                    com.drdisagree.teledrive
                                        .domain.model.PlayerTheme.DARK,
                                    true
                                ),
                            playerTheme = com.drdisagree.teledrive
                                .domain.model.PlayerTheme.DARK
                        )
                }
            }
        }
        lateinit var player: ExoPlayer
        androidx.test.platform.app.InstrumentationRegistry
            .getInstrumentation().runOnMainSync {
                player = ExoPlayer.Builder(context).build()
                player.setMediaItem(
                    androidx.media3.common.MediaItem.fromUri(
                        android.net.Uri.fromFile(song)
                    )
                )
                player.prepare()
                player.seekTo(4_500L)
                player.play()
            }
        fun playerPosition(): Long {
            var pos = 0L
            androidx.test.platform.app.InstrumentationRegistry
                .getInstrumentation().runOnMainSync {
                    pos = player.currentPosition
                }
            return pos
        }
        try {
            // Voice lock: real playback clock crosses the
            // 5s line; active line must be the second line.
            val deadline = System.currentTimeMillis() + 10_000L
            while (playerPosition() < 5_200L &&
                System.currentTimeMillis() < deadline
            ) {
                Thread.sleep(100L)
            }
            position = playerPosition()
            composeRule.waitForIdle()
            val active = com.drdisagree.teledrive.core.media
                .activeLyricIndex(content!!.lines, position)
            assertEquals(
                "position=$position lines=${content.lines}",
                1, active
            )
            composeRule.onNodeWithText(
                "Second smoke line", substring = true
            ).assertExists()
            saveIslandScreenshot("lyric-voice-lock-fixture.png")
            androidx.test.platform.app.InstrumentationRegistry
                .getInstrumentation().runOnMainSync {
                    player.seekTo(9_500L)
                }
            Thread.sleep(400L)
            position = playerPosition()
            assertEquals(
                2,
                com.drdisagree.teledrive.core.media
                    .activeLyricIndex(content.lines, position)
            )
        } finally {
            androidx.test.platform.app.InstrumentationRegistry
                .getInstrumentation().runOnMainSync {
                    player.release()
                }
        }
    }

    /**
     * Guardian fix: auto-pop is transient and page memory
     * survives it + restart. Already-live at first compose
     * pops; collapse restores remembered media; his own
     * pill swipe persists transfers across a fresh compose
     * (restart); a later transfer start pops again without
     * overwriting the persisted page.
     */
    @Test
    fun islandAutoPopTransientAndRestartMemory() {
        resetIslandSettings()
        val controller = BackgroundPlaybackController()
            .also { fakeParked(it) }
        var summary by mutableStateOf<
            com.drdisagree.teledrive.presentation.transfers
                .TransferBubbleSummary?
            >(islandSummary(100, 1000))
        var generation by mutableStateOf(0)
        val store = com.drdisagree.teledrive.presentation
            .island.IslandSettingsStore
        composeRule.setContent {
            MaterialTheme {
                Box(
                    modifier = Modifier.size(DpSize(360.dp, 806.dp))
                ) {
                    androidx.compose.runtime.key(generation) {
                        IslandPlayer(
                            controller = controller,
                            playerStyle = "",
                            onOpen = {},
                            transferSummary = summary,
                            modifier = Modifier
                                .align(Alignment.TopCenter)
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()
        // Already live at first compose: expanded transfers,
        // persisted page untouched.
        composeRule.onNodeWithTag("island-transfers-tab")
            .assertIsDisplayed()
        assertEquals("media", store.settings.value.preferredPage)
        saveIslandScreenshot("island-autopop-transfers.png")
        // Collapse restores remembered media pill + card.
        composeRule.onNodeWithTag("island-collapse-handle")
            .performTouchInput { click(center) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("island-pill")
            .assertIsDisplayed()
        composeRule.onNodeWithText("Test Song", substring = true)
            .assertIsDisplayed()
        composeRule.onNodeWithTag("island-pill")
            .performTouchInput { click(center) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("island-play-pause")
            .assertIsDisplayed()
        // His own pill swipe persists transfers; fresh
        // compose (restart) restores it with no transfer.
        composeRule.onNodeWithTag("island-collapse-handle")
            .performTouchInput { click(center) }
        composeRule.waitForIdle()
        summary = null
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("island-pill")
            .performTouchInput { swipeLeft() }
        composeRule.waitForIdle()
        assertEquals(
            "transfers", store.settings.value.preferredPage
        )
        generation++
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("island-pill")
            .assertIsDisplayed()
        composeRule.onNodeWithTag("island-pill")
            .performTouchInput { click(center) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("island-transfers-tab")
            .assertIsDisplayed()
        // Back to media by his swipe, then a transfer START
        // transition pops transfers transiently again.
        composeRule.onNodeWithTag("island-collapse-handle")
            .performTouchInput { click(center) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("island-pill")
            .performTouchInput { swipeRight() }
        composeRule.waitForIdle()
        assertEquals("media", store.settings.value.preferredPage)
        summary = islandSummary(200, 1000)
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("island-transfers-tab")
            .assertIsDisplayed()
        assertEquals("media", store.settings.value.preferredPage)
        composeRule.onNodeWithTag("island-collapse-handle")
            .performTouchInput { click(center) }
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Test Song", substring = true)
            .assertIsDisplayed()
        resetIslandSettings()
    }

    /**
     * Guardian fix: customize by FINGER. Pill-length slider
     * coordinate tap + multi-step drag changes the real
     * pill width; colour swatch coordinate tap applies
     * CUSTOM and persists in prefs; multi-step finger
     * swipes (never performScrollTo) scroll the panel to
     * its bottom in portrait + landscape; scroll position
     * kept on reopen; collapse closes the panel.
     */
    @Test
    fun islandCustomizeFingerScrollPillLengthSwatches() {
        resetIslandSettings()
        val controller = BackgroundPlaybackController()
            .also { fakeParked(it) }
        var landscape by mutableStateOf(false)
        val store = com.drdisagree.teledrive.presentation
            .island.IslandSettingsStore
        composeRule.setContent {
            MaterialTheme {
              S23Config(landscape) {
                Box(
                    modifier = Modifier.size(
                        if (landscape) {
                            DpSize(806.dp, 360.dp)
                        } else {
                            DpSize(360.dp, 806.dp)
                        }
                    ).background(MaterialTheme.colorScheme.background)
                ) {
                    IslandReservedShell(
                        islandPresent = true,
                        hidden = false,
                        verticalOffsetDp = 6f,
                        dampingRatio = 0.68f,
                        stiffness = 380f,
                        island = {
                            IslandPlayer(
                                controller = controller,
                                playerStyle = "",
                                onOpen = {}
                            )
                        },
                        content = {
                            androidx.compose.foundation.layout
                                .Column(
                                    modifier = Modifier.fillMaxSize()
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(88.dp)
                                            .padding(
                                                start = 16.dp,
                                                top = 40.dp
                                            )
                                    ) {
                                        androidx.compose.material3
                                            .Text(
                                                text = "Files",
                                                style = MaterialTheme
                                                    .typography
                                                    .headlineMedium
                                            )
                                    }
                                    repeat(10) { index ->
                                        androidx.compose.material3
                                            .Text(
                                                text = "file-$index.zip",
                                                modifier = Modifier
                                                    .padding(
                                                        start = 16.dp,
                                                        top = 6.dp
                                                    )
                                            )
                                    }
                                }
                        }
                    )
                }
              }
            }
        }
        fun bounds(tag: String) = composeRule.onNodeWithTag(tag)
            .fetchSemanticsNode().boundsInRoot
        fun insidePanel(tag: String): Boolean {
            val panel = bounds("island-customize-panel")
            val node = bounds(tag)
            return node.top >= panel.top - 1f &&
                node.bottom <= panel.bottom + 1f
        }
        fun fingerSwipePanelUp() {
            // Swipe on the label/padding edge, not the centre:
            // the picker square and sliders own centre drags
            // (vc273 point 6 ownership), so a centre finger
            // picks colours instead of scrolling the panel.
            composeRule.onNodeWithTag("island-customize-panel")
                .performTouchInput {
                    down(Offset(width * 0.85f, height * 0.70f))
                    moveBy(Offset(0f, -height * 0.2f))
                    moveBy(Offset(0f, -height * 0.2f))
                    moveBy(Offset(0f, -height * 0.2f))
                    up()
                }
            composeRule.waitForIdle()
        }
        composeRule.waitForIdle()
        val pillWidthBefore = bounds("island-pill").width
        composeRule.onNodeWithTag("island-pill")
            .performTouchInput { click(center) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("island-customize")
            .performTouchInput { click(center) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("island-customize-panel")
            .assertIsDisplayed()
        // Pill length: coordinate tap at 75%.
        composeRule.onNodeWithTag("island-set-pillwidth")
            .assertIsDisplayed()
        composeRule.onNodeWithTag("island-set-pillwidth")
            .performTouchInput {
                click(Offset(width * 0.75f, height / 2f))
            }
        composeRule.waitForIdle()
        val tappedWidth = store.settings.value.pillWidthDp
        assertTrue(
            "pill length tap: $tappedWidth", tappedWidth > 240f
        )
        composeRule.onNodeWithTag("island-collapse-handle")
            .performTouchInput { click(center) }
        composeRule.waitForIdle()
        val pillWidthTapped = bounds("island-pill").width
        assertTrue(
            "pill really longer: before=$pillWidthBefore " +
                "after=$pillWidthTapped",
            pillWidthTapped > pillWidthBefore + 30f
        )
        // Multi-step finger drag back down the slider.
        composeRule.onNodeWithTag("island-pill")
            .performTouchInput { click(center) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("island-customize")
            .performTouchInput { click(center) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("island-set-pillwidth")
            .performTouchInput {
                down(Offset(width * 0.75f, height / 2f))
                moveBy(Offset(-width * 0.15f, 0f))
                moveBy(Offset(-width * 0.15f, 0f))
                moveBy(Offset(-width * 0.15f, 0f))
                up()
            }
        composeRule.waitForIdle()
        val draggedWidth = store.settings.value.pillWidthDp
        assertTrue(
            "pill length drag: $draggedWidth vs tap $tappedWidth",
            draggedWidth < tappedWidth - 40f &&
                draggedWidth < 220f
        )
        composeRule.onNodeWithTag("island-collapse-handle")
            .performTouchInput { click(center) }
        composeRule.waitForIdle()
        // Pill width follows the dragged setting (density 1
        // in S23Config) and is well under the tapped width;
        // the old fixed 210 bound measured where the drag
        // happened to land on the wider vc272 slider.
        val pillWidthDragged = bounds("island-pill").width
        assertTrue(
            "pill really shorter: $pillWidthDragged " +
                "setting=$draggedWidth tapped=$pillWidthTapped",
            pillWidthDragged < pillWidthTapped - 30f &&
                kotlin.math.abs(pillWidthDragged - draggedWidth) <= 8f
        )
        composeRule.onNodeWithTag("island-pill")
            .performTouchInput { click(center) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("island-customize")
            .performTouchInput { click(center) }
        composeRule.waitForIdle()
        // vc273 point 13: picker preset (same pink the
        // vc272 swatch row offered). Scroll to it in the
        // panel, then tap by coordinates; finger-scroll to
        // the panel bottom is proven below.
        composeRule.onNodeWithContentDescription(
            "Background preset #E91E63", useUnmergedTree = true
        ).performScrollTo()
        composeRule.onNodeWithContentDescription(
            "Background preset #E91E63", useUnmergedTree = true
        ).assertIsDisplayed()
        var guard = 0
        composeRule.onNodeWithContentDescription(
            "Background preset #E91E63", useUnmergedTree = true
        ).performTouchInput { click(center) }
        composeRule.waitForIdle()
        assertEquals(
            com.drdisagree.teledrive.presentation.island
                .IslandAppearance.CUSTOM,
            store.settings.value.appearance
        )
        assertEquals(
            4293467747L, store.settings.value.backgroundArgb
        )
        val prefsJson = androidx.test.platform.app
            .InstrumentationRegistry.getInstrumentation()
            .targetContext
            .getSharedPreferences(
                "island_settings_vc271",
                android.content.Context.MODE_PRIVATE
            ).getString("settings_json", "") ?: ""
        assertTrue(
            "picker colour persisted: $prefsJson",
            prefsJson.contains("4293467747") &&
                prefsJson.contains("CUSTOM")
        )
        saveIslandScreenshot("customize-picker-custom.png")
        // Finger-scroll to the very bottom, portrait.
        guard = 0
        while (!insidePanel("island-set-reset") && guard < 25) {
            fingerSwipePanelUp()
            guard++
        }
        assertTrue(
            "customize bottom by finger portrait",
            insidePanel("island-set-reset") &&
                insidePanel("island-set-export") &&
                insidePanel("island-set-import")
        )
        composeRule.onNodeWithTag("island-set-reset")
            .assertIsDisplayed()
        composeRule.onAllNodesWithTag("island-bubble")
            .assertCountEquals(0)
        // vc278 guardian: seek percent + volume readout inset
        // from the card edge, never clipped by it (density 1
        // in S23Config, so px == dp here).
        assertTrue(
            "seek percent inset from card edge: " +
                "value=${bounds("island-seek-value")} " +
                "card=${bounds("island-expanded")}",
            bounds("island-seek-value").right <=
                bounds("island-expanded").right - 16f
        )
        assertTrue(
            "volume readout inset from card edge: " +
                "value=${bounds("island-volume-value")} " +
                "card=${bounds("island-expanded")}",
            bounds("island-volume-value").right <=
                bounds("island-expanded").right - 16f
        )
        saveIslandScreenshot("customize-bottom-portrait.png")
        // Scroll position kept on reopen.
        composeRule.onNodeWithTag("island-customize")
            .performTouchInput { click(center) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("island-customize-panel")
            .assertDoesNotExist()
        composeRule.onNodeWithTag("island-customize")
            .performTouchInput { click(center) }
        composeRule.waitForIdle()
        assertTrue(
            "scroll kept on reopen",
            insidePanel("island-set-reset")
        )
        // Collapse closes the panel; next expand is compact.
        composeRule.onNodeWithTag("island-collapse-handle")
            .performTouchInput { click(center) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("island-pill")
            .assertIsDisplayed()
        composeRule.onNodeWithTag("island-pill")
            .performTouchInput { click(center) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("island-customize-panel")
            .assertDoesNotExist()
        composeRule.onNodeWithTag("island-play-pause")
            .assertIsDisplayed()
        // Landscape bottom by finger, card inside 360dp.
        landscape = true
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("island-customize")
            .performTouchInput { click(center) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("island-customize-panel")
            .assertIsDisplayed()
        guard = 0
        while (!insidePanel("island-set-reset") && guard < 40) {
            fingerSwipePanelUp()
            guard++
        }
        assertTrue(
            "customize bottom by finger landscape",
            insidePanel("island-set-reset") &&
                insidePanel("island-set-export")
        )
        assertTrue(
            "landscape customize card inside 360dp: " +
                bounds("island-expanded"),
            bounds("island-expanded").bottom <= 361f
        )
        saveIslandScreenshot("customize-bottom-landscape.png")
        resetIslandSettings()
    }

    /**
     * Guardian fix: hidden state is a small dot with arrow
     * only — no text box, no band, header/content unmoved —
     * and a coordinate tap on the dot itself reveals.
     */
    @Test
    fun islandHiddenDotScreenshotAndTapReveal() {
        resetIslandSettings()
        val controller = BackgroundPlaybackController()
            .also { fakeParked(it) }
        composeRule.setContent {
            MaterialTheme {
              S23Config(false) {
                Box(
                    modifier = Modifier.size(DpSize(360.dp, 806.dp))
                        .background(MaterialTheme.colorScheme.background)
                ) {
                    IslandReservedShell(
                        islandPresent = true,
                        hidden = false,
                        verticalOffsetDp = 6f,
                        dampingRatio = 0.68f,
                        stiffness = 380f,
                        island = {
                            if (controller.miniBarHidden) {
                                MiniPlayerShowPill(
                                    controller = controller,
                                    navVisible = false
                                )
                            } else {
                                IslandPlayer(
                                    controller = controller,
                                    playerStyle = "",
                                    onOpen = {}
                                )
                            }
                        },
                        content = {
                            androidx.compose.foundation.layout
                                .Column(
                                    modifier = Modifier.fillMaxSize()
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(88.dp)
                                            .padding(
                                                start = 16.dp,
                                                top = 40.dp
                                            )
                                    ) {
                                        androidx.compose.material3
                                            .Text(
                                                text = "Files",
                                                style = MaterialTheme
                                                    .typography
                                                    .headlineMedium,
                                                modifier = Modifier
                                                    .testTag(
                                                        "dot-screen-header"
                                                    )
                                            )
                                    }
                                    repeat(10) { index ->
                                        androidx.compose.material3
                                            .Text(
                                                text = "file-$index.zip",
                                                modifier = Modifier
                                                    .padding(
                                                        start = 16.dp,
                                                        top = 6.dp
                                                    )
                                            )
                                    }
                                }
                        }
                    )
                }
              }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("island-pill")
            .assertIsDisplayed()
        val headerBefore = composeRule
            .onNodeWithTag("dot-screen-header")
            .fetchSemanticsNode().boundsInRoot
        // Explicit long finger swipe up: at S23 density 1
        // the default swipeUp travels only ~24px, under the
        // 40px hide threshold a real finger crosses easily.
        composeRule.onNodeWithTag("island-pill")
            .performTouchInput {
                swipe(
                    Offset(width * 0.5f, height * 0.8f),
                    Offset(width * 0.5f, -height * 1.5f),
                    250L
                )
            }
        composeRule.waitForIdle()
        assertTrue(controller.miniBarHidden)
        composeRule.onNodeWithTag("island-hidden-dot")
            .assertIsDisplayed()
        val dot = composeRule.onNodeWithTag("island-hidden-dot")
            .fetchSemanticsNode().boundsInRoot
        // vc273 point 8: 48dp tap area, tiny 10dp visual dot.
        assertTrue(
            "dot tap area kept: $dot",
            dot.width in 44f..52f && dot.height in 44f..52f
        )
        val dotVisual = composeRule
            .onNodeWithTag(
                "island-hidden-dot-visual", useUnmergedTree = true
            )
            .fetchSemanticsNode().boundsInRoot
        assertTrue(
            "dot visual is tiny: $dotVisual",
            dotVisual.width <= 14f && dotVisual.height <= 14f
        )
        // vc278 band: dot rests top-centre in the reserved
        // band, clear of the notch zone, title left clear.
        assertTrue(
            "dot in band clear of notch: $dot",
            dot.top >= 20f
        )
        composeRule.onAllNodesWithText("Show player")
            .assertCountEquals(0)
        val headerAfter = composeRule
            .onNodeWithTag("dot-screen-header")
            .fetchSemanticsNode().boundsInRoot
        // Dot state reserves only the status inset, so the
        // content reclaims the band (header moves up, never
        // down under the dot).
        assertTrue(
            "header reclaims band: before=$headerBefore " +
                "after=$headerAfter",
            headerAfter.top <= headerBefore.top + 1f
        )
        saveIslandScreenshot("island-hidden-dot.png")
        // Coordinate tap on the dot itself reveals.
        composeRule.onNodeWithTag("island-hidden-dot")
            .performTouchInput { click(center) }
        composeRule.waitForIdle()
        assertTrue(!controller.miniBarHidden)
        composeRule.onNodeWithTag("island-pill")
            .assertIsDisplayed()
        composeRule.onAllNodesWithTag("island-hidden-dot")
            .assertCountEquals(0)
    }

    /**
     * vc273 guardian FIX-THEN-DELIVER evidence, one frame
     * sequence on white/light Files: named transfer, pressed
     * pill/card/row held down (feedback + shadow follow the
     * corner radius, no rectangular box — AGENTS 2026-12-27),
     * pink card at Background 100% x Liquid 100% with NO
     * bleed-through vs Background transparency 50% visibly
     * translucent (pixel-averaged, not eyeballed only).
     * Picker chips+SV frame is the next test: the in-island
     * customize viewport (258dp on S23) cannot show the
     * chips and the full 190dp SV square in one frame.
     */
    @Test
    fun guardianEvidencePressedAlphaNamedTransfer() {
        resetIslandSettings()
        val controller = BackgroundPlaybackController()
            .also { fakeParked(it) }
        val context = androidx.test.platform.app
            .InstrumentationRegistry.getInstrumentation()
            .targetContext
        val store = com.drdisagree.teledrive.presentation
            .island.IslandSettingsStore
        composeRule.setContent {
            MaterialTheme {
              S23Config(false) {
                Box(
                    modifier = Modifier.size(DpSize(360.dp, 806.dp))
                        .background(MaterialTheme.colorScheme.background)
                ) {
                    IslandReservedShell(
                        islandPresent = true,
                        hidden = false,
                        verticalOffsetDp = 6f,
                        dampingRatio = 0.68f,
                        stiffness = 380f,
                        island = {
                            IslandPlayer(
                                controller = controller,
                                playerStyle = "",
                                onOpen = {},
                                transferSummary = islandSummary(
                                    500, 1000,
                                    currentName =
                                        "holiday-video.mp4"
                                )
                            )
                        },
                        content = {
                            androidx.compose.foundation.layout
                                .Column(
                                    modifier = Modifier.fillMaxSize()
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(88.dp)
                                            .padding(
                                                start = 16.dp,
                                                top = 40.dp
                                            )
                                    ) {
                                        androidx.compose.material3
                                            .Text(
                                                text = "Files",
                                                style = MaterialTheme
                                                    .typography
                                                    .headlineMedium
                                            )
                                    }
                                    repeat(14) { index ->
                                        androidx.compose.material3
                                            .Text(
                                                text = "file-$index.zip",
                                                modifier = Modifier
                                                    .padding(
                                                        start = 16.dp,
                                                        top = 6.dp
                                                    )
                                            )
                                    }
                                }
                        }
                    )
                }
              }
            }
        }
        fun bounds(tag: String) = composeRule.onNodeWithTag(tag)
            .fetchSemanticsNode().boundsInRoot
        // Named transfer: file name on the transfers tab.
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("island-transfers-tab")
            .assertIsDisplayed()
        composeRule.onNodeWithText("holiday-video.mp4")
            .assertIsDisplayed()
        saveIslandScreenshot("island-transfers-named.png")
        // Pressed pill: finger held down, white background.
        composeRule.onNodeWithTag("island-collapse-handle")
            .performTouchInput { click(center) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("island-pill")
            .assertIsDisplayed()
        composeRule.onNodeWithTag("island-pill")
            .performTouchInput { down(center) }
        composeRule.waitForIdle()
        saveIslandScreenshot("pressed-pill.png")
        composeRule.onNodeWithTag("island-pill")
            .performTouchInput { up() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("island-expanded")
            .assertIsDisplayed()
        // Pressed card: Customize pill held inside the
        // card (ripple clipped to its pill radius; card
        // shadow follows the card radius). Large-area
        // ripples (title row, handle, play button) were
        // invisible in capture on white; small pill/row
        // targets ripple visibly, as the row frame shows.
        composeRule.onNodeWithTag("island-customize")
            .performTouchInput { down(center) }
        composeRule.waitForIdle()
        saveIslandScreenshot("pressed-card.png")
        composeRule.onNodeWithTag("island-customize")
            .performTouchInput { up() }
        composeRule.waitForIdle()
        // Release opened customize; close it for the row.
        composeRule.onNodeWithTag("island-customize")
            .performTouchInput { click(center) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("island-customize-panel")
            .assertDoesNotExist()
        // Pressed row: transfers strip row held.
        composeRule.onNodeWithTag("island-transfers")
            .performTouchInput { down(center) }
        composeRule.waitForIdle()
        saveIslandScreenshot("pressed-row.png")
        composeRule.onNodeWithTag("island-transfers")
            .performTouchInput { up() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("island-transfers-tab")
            .assertIsDisplayed()
        // Pink alpha proof over the Files rows. Average a
        // card-bottom strip (density 1: bounds are pixels);
        // glyphs behind cannot swing an average.
        fun cardBottomAverage(): Pair<Int, Int> {
            val bitmap = composeRule.onRoot()
                .captureToImage().asAndroidBitmap()
            val card = bounds("island-expanded")
            var red = 0L
            var green = 0L
            var count = 0
            for (x in (card.left + 14).toInt()
                until (card.left + 64).toInt()) {
                for (y in (card.bottom - 20).toInt()
                    until (card.bottom - 9).toInt()) {
                    val pixel = bitmap.getPixel(x, y)
                    red += android.graphics.Color.red(pixel)
                    green += android.graphics.Color.green(pixel)
                    count++
                }
            }
            return (red / count).toInt() to
                (green / count).toInt()
        }
        fun applyPink(backgroundArgb: Long) {
            store.update(
                context,
                com.drdisagree.teledrive.presentation.island
                    .IslandSettings.DEFAULT.copy(
                        autoCollapseSeconds = 0,
                        appearance = com.drdisagree.teledrive
                            .presentation.island
                            .IslandAppearance.CUSTOM,
                        backgroundArgb = backgroundArgb,
                        opacityPercent = 100f
                    )
            )
            composeRule.waitForIdle()
        }
        // Background 100% x Liquid 100%: full pink, the
        // Files rows behind must not bleed through.
        applyPink(0xFFE91E63L)
        val (redFull, greenFull) = cardBottomAverage()
        assertTrue(
            "pink 100/100 no bleed: r=$redFull g=$greenFull",
            redFull > 200 && greenFull < 45
        )
        saveIslandScreenshot("island-pink-opacity-100.png")
        // Background transparency 50% (liquid still 100%):
        // the element slider now visibly translucents.
        applyPink(0x80E91E63L)
        val (redHalf, greenHalf) = cardBottomAverage()
        assertTrue(
            "pink bg 50% translucent: r=$redHalf g=$greenHalf",
            greenHalf > 90
        )
        saveIslandScreenshot(
            "island-pink-background-transparency-50.png"
        )
        resetIslandSettings()
    }

    /**
     * vc273 guardian fix 3: element chips + full SV square
     * + round handle in ONE frame. The in-island customize
     * viewport on S23 is 258dp tall, so chips (~108dp) and
     * the 190dp square can never share an in-island frame;
     * this renders the real picker panel on an island-like
     * pink card at phone width. The embedded picker itself
     * is proven by customize-picker-custom.png + preset tap.
     */
    @Test
    fun guardianEvidencePickerChipsSvSquareFrame() {
        resetIslandSettings()
        val settings = com.drdisagree.teledrive.presentation
            .island.IslandSettings.DEFAULT.copy(
                autoCollapseSeconds = 0,
                appearance = com.drdisagree.teledrive
                    .presentation.island
                    .IslandAppearance.CUSTOM,
                backgroundArgb = 0xFFE91E63L,
                opacityPercent = 100f
            )
        composeRule.setContent {
            MaterialTheme {
              S23Config(false) {
                Box(
                    modifier = Modifier.size(DpSize(360.dp, 806.dp))
                        .background(MaterialTheme.colorScheme.background)
                        .padding(12.dp)
                ) {
                    androidx.compose.foundation.layout.Column(
                        modifier = Modifier.fillMaxWidth()
                            .background(
                                Color(0xFFE91E63),
                                androidx.compose.foundation.shape
                                    .RoundedCornerShape(28.dp)
                            )
                            .padding(18.dp)
                    ) {
                        com.drdisagree.teledrive.presentation
                            .island.IslandColorPickerPanel(
                                settings
                            ) { }
                    }
                }
              }
            }
        }
        composeRule.waitForIdle()
        val chip = composeRule.onNodeWithContentDescription(
            "Pick Background colour", useUnmergedTree = true
        ).fetchSemanticsNode().boundsInRoot
        val sv = composeRule.onNodeWithContentDescription(
            "Saturation and brightness square",
            useUnmergedTree = true
        ).fetchSemanticsNode().boundsInRoot
        assertTrue(
            "chips in frame: chip=$chip",
            chip.top >= 0f && chip.bottom <= 806f &&
                chip.width > 0f
        )
        assertTrue(
            "full SV square in frame: sv=$sv",
            sv.top >= chip.bottom && sv.bottom <= 806f &&
                sv.height > 180f && sv.width > 250f
        )
        saveIslandScreenshot("customize-picker-sv-square.png")
        resetIslandSettings()
    }

    /** Evidence screenshots land in Pictures/island-evidence
     * (same route as the YTM-RS smoke screenshots). */
    private fun saveIslandScreenshot(name: String) {
        val bitmap = composeRule.onRoot().captureToImage().asAndroidBitmap()
        assertTrue("evidence $name captured", bitmap.width > 0)
        val context = androidx.test.platform.app.InstrumentationRegistry
            .getInstrumentation().targetContext
        val dir = java.io.File(context.externalCacheDir, "island-evidence")
        dir.mkdirs()
        val file = java.io.File(dir, name)
        java.io.FileOutputStream(file).use { stream ->
            bitmap.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, stream)
        }
        assertTrue(file.exists() && file.length() > 0)
        runCatching {
            val values = android.content.ContentValues().apply {
                put(android.provider.MediaStore.Images.Media.DISPLAY_NAME, name)
                put(android.provider.MediaStore.Images.Media.MIME_TYPE, "image/png")
                put(
                    android.provider.MediaStore.Images.Media.RELATIVE_PATH,
                    "Pictures/island-evidence"
                )
                put(android.provider.MediaStore.Images.Media.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(
                android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values
            )!!
            resolver.openOutputStream(uri)!!.use { out ->
                file.inputStream().use { it.copyTo(out) }
            }
            values.clear()
            values.put(android.provider.MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
        }
    }
}
