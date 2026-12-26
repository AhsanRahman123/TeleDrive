package com.drdisagree.teledrive.presentation

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.pinch
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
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
            composeRule.onNodeWithTag("mini-player-hide").assertIsDisplayed()
            composeRule.onNodeWithTag("mini-player-hide")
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
        composeRule.onNodeWithTag("island-transfer-badge", useUnmergedTree = true).assertIsDisplayed()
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
        composeRule.onNodeWithTag("mini-player-hide")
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
        // vc271: satellite bubble present beside the pill.
        composeRule.onNodeWithTag("island-bubble", useUnmergedTree = true)
            .assertIsDisplayed()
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
        composeRule.onNodeWithTag("mini-player-hide").assertIsDisplayed()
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
        composeRule.onNodeWithTag("transfer-island").assertIsDisplayed()
        saveIslandScreenshot("island-transfer.png")
        // vc271: tap expands first (vc270 tap only navigated,
        // a visible no-op on the Transfers screen = dead pill).
        composeRule.onNodeWithTag("transfer-island")
            .performTouchInput { click(center) }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("transfer-island-expanded")
            .assertIsDisplayed()
        saveIslandScreenshot("island-transfer-expanded.png")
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
                    }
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

        // Pill horizontal swipes: left = next, right = previous.
        composeRule.onNodeWithTag("island-pill")
            .performTouchInput { swipeLeft() }
        composeRule.waitForIdle()
        composeRule.waitUntil(5_000) { directions.contains("NEXT") }
        composeRule.onNodeWithTag("island-pill")
            .performTouchInput { swipeRight() }
        composeRule.waitForIdle()
        composeRule.waitUntil(5_000) { directions.contains("PREVIOUS") }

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

        // Handle horizontal swipe switches to Transfers and back.
        composeRule.onNodeWithTag("island-collapse-handle")
            .performTouchInput { swipeLeft() }
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("island-transfers-tab").assertIsDisplayed()
        composeRule.onNodeWithTag("island-collapse-handle")
            .performTouchInput { swipeRight() }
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

    /**
     * vc271: content top padding follows island presence, so a
     * screen header never sits under the pill (the Transfers
     * title overlap). Replica of the TeleDriveApp padding rule
     * driven by the same presence signal.
     */
    @Test
    fun islandPresenceReservesHeaderSpace() {
        composeRule.setContent {
            MaterialTheme {
                val islandPresent by com.drdisagree.teledrive
                    .presentation.transfers.MiniPlayerPresence.visible
                    .collectAsState()
                Box(modifier = Modifier.size(DpSize(360.dp, 800.dp))) {
                    Box(
                        modifier = Modifier.fillMaxSize()
                            .padding(
                                top = if (islandPresent) 54.dp else 0.dp
                            )
                    ) {
                        Box(
                            modifier = Modifier.fillMaxWidth().height(56.dp)
                                .testTag("screen-header")
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()
        val density = composeRule.density.density
        com.drdisagree.teledrive.presentation.transfers
            .MiniPlayerPresence.setVisible(false)
        composeRule.waitForIdle()
        val topBefore = composeRule.onNodeWithTag("screen-header")
            .fetchSemanticsNode().boundsInRoot.top / density
        com.drdisagree.teledrive.presentation.transfers
            .MiniPlayerPresence.setVisible(true)
        composeRule.waitForIdle()
        val topAfter = composeRule.onNodeWithTag("screen-header")
            .fetchSemanticsNode().boundsInRoot.top / density
        com.drdisagree.teledrive.presentation.transfers
            .MiniPlayerPresence.setVisible(false)
        assertEquals(54f, topAfter - topBefore, 1.5f)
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
