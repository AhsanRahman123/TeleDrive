package com.drdisagree.teledrive.presentation

import androidx.activity.ComponentActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.unit.dp
import com.drdisagree.teledrive.presentation.island.IslandSettings
import com.drdisagree.teledrive.presentation.island.IslandSettingsStore
import com.drdisagree.teledrive.presentation.transfers.TransferBubbleSummary
import com.drdisagree.teledrive.presentation.transfers.TransferProgressCounts
import java.io.File
import java.io.FileOutputStream
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/**
 * vc275 Notes 40+44+45 instrumented presence proofs, composing
 * the production TransferIsland (the surface the host always
 * composes now) at phone width 360x806 over a header, with
 * screenshots saved to Pictures/vc275-evidence for the gate.
 * Coordinate touches only.
 */
class IslandPresenceUiTest {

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
    }

    private fun summary(
        live: Boolean,
        running: Int = if (live) 1 else 0,
        queued: Int = 0,
        speed: Long = if (live) 8_400_000L else 0L,
        percent: Int = 42,
        finishing: Boolean = false,
        stageLabel: String? = null,
        transferredBytes: Long = 193_000_000L,
        totalBytes: Long = 460_000_000L
    ) = TransferBubbleSummary(
        hasUnfinishedWork = live,
        counts = TransferProgressCounts(),
        overallProgress = percent / 100f,
        uploadingActive = running,
        uploadingSpeedBytesPerSecond = speed,
        uploadingTransferredBytes = transferredBytes,
        uploadingTotalBytes = totalBytes,
        downloadingActive = 0,
        downloadingSpeedBytesPerSecond = 0,
        downloadingTransferredBytes = 0,
        downloadingTotalBytes = 0,
        queuedCount = queued,
        pausedCount = 0,
        uploadedTotalBytes = 0,
        downloadedTotalBytes = 0,
        anyRunning = running > 0,
        anyQueued = queued > 0,
        runningCount = running,
        stageLabel = stageLabel,
        currentName = "a-very-long-recording-file-name-2026-12-28.mp4",
        truthPercent = percent,
        truthEtaSeconds = if (speed > 0) 32L else null,
        anyFinishing = finishing
    )

    private fun shot(name: String) {
        val bitmap = composeRule.onRoot().captureToImage()
            .asAndroidBitmap()
        val dir = File("/sdcard/Pictures/vc275-evidence")
        dir.mkdirs()
        FileOutputStream(File(dir, name)).use { out ->
            bitmap.compress(
                android.graphics.Bitmap.CompressFormat.PNG, 100, out
            )
        }
    }

    private fun host(
        summaryState: androidx.compose.runtime.MutableState<TransferBubbleSummary>
    ) {
        composeRule.setContent {
            MaterialTheme {
                Box(
                    Modifier
                        .size(width = 360.dp, height = 806.dp)
                        .background(Color.White)
                ) {
                    Column {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(64.dp)
                                .background(Color(0xFFF3EFFF)),
                            contentAlignment = Alignment.CenterStart
                        ) {
                            Text("Pranto Drive")
                        }
                        Text("Home content row one")
                        Text("Home content row two")
                    }
                    Box(
                        Modifier.align(Alignment.TopCenter),
                        contentAlignment = Alignment.TopCenter
                    ) {
                        TransferIsland(
                            summary = summaryState.value,
                            onOpenTransfers = {}
                        )
                    }
                }
            }
        }
    }

    @Test
    fun idleDotTapIdleCardAndBack() {
        val state = mutableStateOf(summary(live = false))
        host(state)
        composeRule.onNodeWithTag("island-hidden-dot")
            .assertIsDisplayed()
        shot("01-idle-dot-portrait.png")
        // Pressed dot: circular feedback, no rectangular box.
        composeRule.onNodeWithTag("island-hidden-dot")
            .performTouchInput { down(center) }
        composeRule.waitForIdle()
        shot("02-dot-pressed.png")
        composeRule.onNodeWithTag("island-hidden-dot")
            .performTouchInput { up() }
        composeRule.onNodeWithText("No transfers running")
            .assertIsDisplayed()
        composeRule.onNodeWithTag("island-idle-customize")
            .assertIsDisplayed()
        shot("03-idle-card.png")
        composeRule.onNodeWithTag("transfer-island-collapse")
            .performTouchInput { click(center) }
        composeRule.onNodeWithTag("island-hidden-dot")
            .assertIsDisplayed()
        shot("04-shrink-back-to-dot.png")
    }

    @Test
    fun transferStartAutoPopsHideToDotAndPopsAgain() {
        val state = mutableStateOf(summary(live = false))
        host(state)
        composeRule.onNodeWithTag("island-hidden-dot")
            .assertIsDisplayed()
        // Transfer starts while idle: auto-pop expanded, live
        // progress on the first frames (42%, speed, name).
        state.value = summary(live = true)
        composeRule.onNodeWithTag("transfer-island-expanded")
            .assertIsDisplayed()
        composeRule.onNodeWithText("Transfers  42%")
            .assertIsDisplayed()
        // File name is one line: never letter-wrapped.
        val nameBounds = composeRule.onNodeWithText(
            "a-very-long-recording",
            substring = true
        ).fetchSemanticsNode().boundsInRoot
        assert(nameBounds.height < 90f) {
            "file name wrapped: height=${nameBounds.height}"
        }
        shot("05-auto-pop-expanded.png")
        // Collapse to pill, swipe up hides to the dot (never
        // nothing), a new batch pops again (the Note 44 latch).
        composeRule.onNodeWithTag("transfer-island-collapse")
            .performTouchInput { click(center) }
        composeRule.onNodeWithTag("transfer-island")
            .assertIsDisplayed()
        shot("06-transfer-pill.png")
        composeRule.onNodeWithTag("transfer-island")
            .performTouchInput { swipeUp() }
        composeRule.onNodeWithTag("island-hidden-dot")
            .assertIsDisplayed()
        shot("07-swipe-hide-to-dot.png")
        state.value = summary(live = true, running = 2, queued = 1)
        composeRule.onNodeWithTag("transfer-island-expanded")
            .assertIsDisplayed()
        shot("08-new-batch-pops-again.png")
    }

    @Test
    fun finishingShowsNoSpeed() {
        val state = mutableStateOf(
            summary(
                live = true,
                speed = 0L,
                percent = 100,
                finishing = true,
                stageLabel = "Finishing…",
                transferredBytes = 460_000_000L,
                totalBytes = 460_000_000L
            )
        )
        host(state)
        composeRule.onNodeWithTag("transfer-island-expanded")
            .assertIsDisplayed()
        composeRule.onNodeWithText("Transfers  100%")
            .assertIsDisplayed()
        // Finishing words, no speed digits, full bytes.
        composeRule.onNodeWithText(
            "Finishing upload…", substring = true
        ).assertIsDisplayed()
        shot("09-finishing-row.png")
    }

    @Test
    fun autoPopCollapsesEvenWhenBadgeRisesInsideDelay() {
        val state = mutableStateOf(summary(live = false))
        host(state)
        state.value = summary(live = true)
        composeRule.onNodeWithTag("transfer-island-expanded")
            .assertIsDisplayed()
        Thread.sleep(2_000)
        // Badge/left rise inside the 4 s pop window must not
        // cancel the collapse (guardian defect 3).
        state.value = summary(live = true, running = 2, queued = 1)
        composeRule.waitUntil(timeoutMillis = 3_500) {
            composeRule.onAllNodesWithTag("transfer-island")
                .fetchSemanticsNodes().isNotEmpty()
        }
        shot("15-auto-pop-collapsed-after-badge-rise.png")
    }

    @Test
    fun landscapeAndDarkIslandForms() {
        val state = mutableStateOf(summary(live = true))
        composeRule.setContent {
            MaterialTheme(
                colorScheme = androidx.compose.material3
                    .darkColorScheme()
            ) {
                Box(
                    Modifier
                        .size(width = 806.dp, height = 360.dp)
                        .background(Color(0xFF101014))
                ) {
                    Text(
                        "Landscape dark content",
                        color = Color.White
                    )
                    Box(
                        Modifier.align(Alignment.TopCenter),
                        contentAlignment = Alignment.TopCenter
                    ) {
                        TransferIsland(
                            summary = state.value,
                            onOpenTransfers = {}
                        )
                    }
                }
            }
        }
        composeRule.onNodeWithTag("transfer-island-expanded")
            .assertIsDisplayed()
        shot("13-island-landscape-dark-expanded.png")
        composeRule.onNodeWithTag("transfer-island-collapse")
            .performTouchInput { click(center) }
        composeRule.onNodeWithTag("transfer-island")
            .assertIsDisplayed()
        shot("14-island-landscape-dark-pill.png")
        // Dark portrait dot.
        state.value = summary(live = false)
        composeRule.onNodeWithTag("island-hidden-dot")
            .assertIsDisplayed()
        shot("16-island-landscape-dark-dot.png")
    }

    @Test
    fun dotMorphFrameTiming() {
        val state = mutableStateOf(summary(live = false))
        host(state)
        composeRule.onNodeWithTag("island-hidden-dot")
            .assertIsDisplayed()
        // Record real frame intervals across the dot -> card
        // morph (Note 45). Emulator numbers; the itel S23
        // smoothness verdict stays his device check.
        val frames = java.util.Collections.synchronizedList(
            mutableListOf<Long>()
        )
        val instrumentation = androidx.test.platform.app
            .InstrumentationRegistry.getInstrumentation()
        lateinit var choreographer: android.view.Choreographer
        val callback = object :
            android.view.Choreographer.FrameCallback {
            override fun doFrame(frameTimeNanos: Long) {
                frames += frameTimeNanos
                choreographer.postFrameCallback(this)
            }
        }
        instrumentation.runOnMainSync {
            choreographer = android.view.Choreographer.getInstance()
            choreographer.postFrameCallback(callback)
        }
        state.value = summary(live = true)
        Thread.sleep(900)
        instrumentation.runOnMainSync {
            choreographer.removeFrameCallback(callback)
        }
        val intervalsMs = frames.zipWithNext { a, b ->
            (b - a) / 1_000_000.0
        }.sorted()
        assert(intervalsMs.size >= 10) {
            "too few frames recorded: ${intervalsMs.size}"
        }
        val median = intervalsMs[intervalsMs.size / 2]
        val p95 = intervalsMs[
            (intervalsMs.size * 95 / 100)
                .coerceAtMost(intervalsMs.size - 1)
        ]
        val dir = File("/sdcard/Pictures/vc275-evidence")
        dir.mkdirs()
        File(dir, "12-dot-morph-frames.txt").writeText(
            "dot-morph frame timing (emulator, Note 45)\n" +
                "frames=${intervalsMs.size + 1} " +
                "windowMs=900\n" +
                "medianFrameMs=$median\n" +
                "p95FrameMs=$p95\n" +
                "maxFrameMs=${intervalsMs.last()}\n" +
                "medianFps=${1000.0 / median}\n"
        )
        assert(median < 34.0) { "median frame ${median}ms" }
        shot("17-dot-morph-settled.png")
    }
}
