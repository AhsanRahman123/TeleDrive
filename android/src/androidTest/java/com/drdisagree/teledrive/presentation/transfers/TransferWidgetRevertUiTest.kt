package com.drdisagree.teledrive.presentation.transfers

import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.assertHasClickAction
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.drdisagree.teledrive.presentation.platform.TransferWidgetStyle
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okio.Path.Companion.toOkioPath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * vc264: the restored bubble / bottom-strip pair, driven with
 * real finger injection (performTouchInput swipe — the input
 * class vc261-vc263 never tested, which is how a mouse-button
 * drag gate shipped and the widgets could not be moved by
 * touch). Drag moves and persists, tap opens Transfers
 * directly, long-press hides to the Show pill at the same
 * anchor, the strip hide button never opens Transfers, and a
 * viewer hides the pair until it leaves.
 */
class TransferWidgetRevertUiTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    @get:Rule
    val folder = TemporaryFolder()

    private var fileIndex = 0

    private fun newStore(): AndroidTransferBubbleStore {
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val name = "widgets-${fileIndex++}.preferences_pb"
        val dataStore = PreferenceDataStoreFactory.createWithPath(
            scope = scope,
            produceFile = { File(folder.root, name).toOkioPath() }
        )
        val store = AndroidTransferBubbleStore(dataStore, scope)
        runBlocking {
            withTimeout(5_000) { store.loaded.first { it } }
        }
        return store
    }

    private fun summary(
        running: Int = 2,
        queued: Int = 5,
        paused: Int = 0,
        failed: Int = 0
    ): TransferBubbleSummary = TransferBubbleSummary(
        hasUnfinishedWork = running + queued + paused > 0,
        counts = TransferProgressCounts(
            uploading = TransferDirectionCounts(done = 3, left = 7)
        ),
        overallProgress = 0.3f,
        uploadingActive = running,
        uploadingSpeedBytesPerSecond = 1_500_000L,
        uploadingTransferredBytes = 0L,
        uploadingTotalBytes = 0L,
        downloadingActive = 0,
        downloadingSpeedBytesPerSecond = 0L,
        downloadingTransferredBytes = 0L,
        downloadingTotalBytes = 0L,
        queuedCount = queued,
        pausedCount = paused,
        uploadedTotalBytes = 0L,
        downloadedTotalBytes = 0L,
        anyRunning = running > 0,
        anyQueued = queued > 0,
        runningCount = running,
        failedCount = failed
    )

    private fun setShell(
        store: AndroidTransferBubbleStore,
        mediaViewerOpen: Boolean = false,
        onOpenTransfers: () -> Unit = {}
    ) {
        composeRule.setContent {
            MaterialTheme {
                Surface(Modifier.fillMaxSize()) {
                    Box(Modifier.fillMaxSize()) {
                        Text("Files", Modifier.padding(16.dp))
                        TransferWidgetShell(
                            store = store,
                            summary = summary(),
                            mediaViewerOpen = mediaViewerOpen,
                            onOpenTransfers = onOpenTransfers
                        )
                    }
                }
            }
        }
        composeRule.waitForIdle()
    }

    @Test
    fun bubbleDragsByFingerAndPersists() {
        val store = newStore()
        store.setWidgetStyle(TransferWidgetStyle.BUBBLE)
        store.savePosition(200f, 300f)
        setShell(store)
        val bubble = composeRule.onNodeWithContentDescription(
            "Transfer widget bubble", substring = true
        )
        bubble.assertIsDisplayed()
        val before = bubble.fetchSemanticsNode().boundsInRoot
        bubble.performTouchInput {
            swipe(
                start = center,
                end = center + Offset(-160f, -220f),
                durationMillis = 400
            )
        }
        composeRule.waitForIdle()
        val after = composeRule.onNodeWithContentDescription(
            "Transfer widget bubble", substring = true
        ).fetchSemanticsNode().boundsInRoot
        assertTrue(
            "bubble must move with the finger: $before -> $after",
            after.left < before.left - 40f && after.top < before.top - 40f
        )
        val saved = store.position.value
        assertNotNull("drag release persists the spot", saved)
        assertTrue(saved!!.x < 200f && saved.y < 300f)
    }

    @Test
    fun bubbleTapOpensTransfersDirectly() {
        val store = newStore()
        store.setWidgetStyle(TransferWidgetStyle.BUBBLE)
        var opened = 0
        setShell(store, onOpenTransfers = { opened++ })
        composeRule.onNodeWithContentDescription(
            "Transfer widget bubble", substring = true
        ).performClick()
        composeRule.waitForIdle()
        assertEquals(1, opened)
    }

    @Test
    fun stripDragsByFingerTapOpensAndHideButtonHides() {
        val store = newStore()
        store.setWidgetStyle(TransferWidgetStyle.BOTTOM_STRIP)
        var opened = 0
        setShell(store, onOpenTransfers = { opened++ })
        val strip = composeRule.onNodeWithContentDescription(
            "Transfer widget strip", substring = true
        )
        strip.assertIsDisplayed()
        val before = strip.fetchSemanticsNode().boundsInRoot
        strip.performTouchInput {
            swipe(
                start = center,
                end = center + Offset(0f, -260f),
                durationMillis = 400
            )
        }
        composeRule.waitForIdle()
        val after = composeRule.onNodeWithContentDescription(
            "Transfer widget strip", substring = true
        ).fetchSemanticsNode().boundsInRoot
        assertTrue(
            "strip must move with the finger: $before -> $after",
            after.top < before.top - 60f
        )
        assertNotNull(store.stripPosition.value)
        assertEquals("a drag is not a tap", 0, opened)

        // Tap the face: straight to Transfers, no panel.
        composeRule.onNodeWithContentDescription(
            "Transfer widget strip", substring = true
        ).performClick()
        composeRule.waitForIdle()
        assertEquals(1, opened)

        // The hide button hides without opening Transfers; the
        // Show pill takes the strip's place.
        composeRule.onNodeWithContentDescription("Hide transfer widget")
            .performClick()
        composeRule.waitForIdle()
        assertEquals(1, opened)
        assertTrue(store.hidden.value)
        composeRule.onNodeWithText("Show").assertIsDisplayed()
        composeRule.onNodeWithContentDescription(
            "Transfer widget strip", substring = true
        ).assertDoesNotExist()

        // Show brings the strip back; hidden state clears.
        composeRule.onNodeWithContentDescription(
            "Show transfer widget", substring = true
        ).performClick()
        composeRule.waitForIdle()
        assertFalse(store.hidden.value)
        composeRule.onNodeWithContentDescription(
            "Transfer widget strip", substring = true
        ).assertIsDisplayed()
    }

    @Test
    fun showPillDragMovesTheStripAnchor() {
        val store = newStore()
        store.setWidgetStyle(TransferWidgetStyle.BOTTOM_STRIP)
        store.setHidden(true)
        setShell(store)
        val show = composeRule.onNodeWithContentDescription(
            "Show transfer widget", substring = true
        )
        show.assertIsDisplayed()
        val before = show.fetchSemanticsNode().boundsInRoot
        show.performTouchInput {
            swipe(
                start = center,
                end = center + Offset(0f, -300f),
                durationMillis = 400
            )
        }
        composeRule.waitForIdle()
        val moved = composeRule.onNodeWithContentDescription(
            "Show transfer widget", substring = true
        ).fetchSemanticsNode().boundsInRoot
        assertTrue(
            "Show pill must drag: $before -> $moved",
            moved.top < before.top - 60f
        )
        // Tapping Show opens the strip at the pill's place.
        composeRule.onNodeWithContentDescription(
            "Show transfer widget", substring = true
        ).performClick()
        composeRule.waitForIdle()
        val strip = composeRule.onNodeWithContentDescription(
            "Transfer widget strip", substring = true
        ).fetchSemanticsNode().boundsInRoot
        assertTrue(
            "strip opens where Show was: pill $moved strip $strip",
            kotlin.math.abs(strip.top - moved.top) < 24f
        )
    }

    @Test
    fun showPillTravelsSidewaysInStripStyle() {
        // The 328dp strip's left edge only travels 0..32dp on
        // a phone; the pill must drag by its own 68dp size
        // across the full width, then convert back so Show
        // opens the strip at the matching side.
        val store = newStore()
        store.setWidgetStyle(TransferWidgetStyle.BOTTOM_STRIP)
        store.setHidden(true)
        setShell(store)
        val show = composeRule.onNodeWithContentDescription(
            "Show transfer widget", substring = true
        )
        show.assertIsDisplayed()
        show.assertHasClickAction()
        val before = show.fetchSemanticsNode().boundsInRoot
        show.performTouchInput {
            swipe(
                start = center,
                end = center + Offset(900f, 0f),
                durationMillis = 500
            )
        }
        composeRule.waitForIdle()
        val moved = composeRule.onNodeWithContentDescription(
            "Show transfer widget", substring = true
        ).fetchSemanticsNode().boundsInRoot
        assertTrue(
            "Show pill must travel sideways: $before -> $moved",
            moved.left > before.left + 100f
        )
        composeRule.onNodeWithContentDescription(
            "Show transfer widget", substring = true
        ).performClick()
        composeRule.waitForIdle()
        assertFalse(store.hidden.value)
        composeRule.onNodeWithContentDescription(
            "Transfer widget strip", substring = true
        ).assertIsDisplayed()
        // Pill hard right converts to the strip's rightmost
        // delta (positive, past centre).
        val delta = store.stripPosition.value
        assertNotNull(delta)
        assertTrue("strip delta past centre: $delta", delta!!.x > 0f)
    }

    @Test
    fun facesExposeClickActionForTalkBack() {
        val store = newStore()
        store.setWidgetStyle(TransferWidgetStyle.BUBBLE)
        var opened = 0
        setShell(store, onOpenTransfers = { opened++ })
        composeRule.onNodeWithContentDescription(
            "Transfer widget bubble", substring = true
        ).assertHasClickAction()
        store.setWidgetStyle(TransferWidgetStyle.BOTTOM_STRIP)
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(
            "Transfer widget strip", substring = true
        ).assertHasClickAction()
        composeRule.onNodeWithContentDescription("Hide transfer widget")
            .assertHasClickAction()
        store.setHidden(true)
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(
            "Show transfer widget", substring = true
        ).assertHasClickAction()
        assertEquals(0, opened)
    }

    @Test
    fun longPressHidesBubbleToShowPill() {
        val store = newStore()
        store.setWidgetStyle(TransferWidgetStyle.BUBBLE)
        store.savePosition(200f, 300f)
        var opened = 0
        setShell(store, onOpenTransfers = { opened++ })
        composeRule.onNodeWithContentDescription(
            "Transfer widget bubble", substring = true
        ).performTouchInput {
            down(center)
            advanceEventTime(700)
            up()
        }
        composeRule.waitForIdle()
        assertEquals("long-press is not a tap", 0, opened)
        assertTrue(store.hidden.value)
        composeRule.onNodeWithText("Show").assertIsDisplayed()
    }

    @Test
    fun viewerHidesPairAndItReturns() {
        val store = newStore()
        store.setWidgetStyle(TransferWidgetStyle.BUBBLE)
        var viewerOpen by mutableStateOf(true)
        composeRule.setContent {
            MaterialTheme {
                Surface(Modifier.fillMaxSize()) {
                    TransferWidgetShell(
                        store = store,
                        summary = summary(),
                        mediaViewerOpen = viewerOpen,
                        onOpenTransfers = {}
                    )
                }
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(
            "Transfer widget bubble", substring = true
        ).assertDoesNotExist()
        viewerOpen = false
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(
            "Transfer widget bubble", substring = true
        ).assertIsDisplayed()
    }

    @Test
    fun styleChangeWhileHiddenRevealsNewStyleFromShow() {
        val store = newStore()
        store.setWidgetStyle(TransferWidgetStyle.BUBBLE)
        store.setHidden(true)
        setShell(store)
        composeRule.onNodeWithText("Show").assertIsDisplayed()
        store.setWidgetStyle(TransferWidgetStyle.BOTTOM_STRIP)
        composeRule.waitForIdle()
        // Still hidden (Show pill), no stuck bubble.
        composeRule.onNodeWithText("Show").assertIsDisplayed()
        composeRule.onNodeWithContentDescription(
            "Transfer widget bubble", substring = true
        ).assertDoesNotExist()
        composeRule.onNodeWithContentDescription(
            "Show transfer widget", substring = true
        ).performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(
            "Transfer widget strip", substring = true
        ).assertIsDisplayed()
    }

    /**
     * vc270 motion proof: the bubble sits at its stored spot from
     * the first settled frame and does not move across frames or
     * when transient chrome (a snackbar claim) comes and goes —
     * the ghost/flicker/misbehave class. Bounds sampled over
     * time must be identical.
     */
    @Test
    fun bubbleStableAcrossFramesAndSnackbarClaim() {
        val store = newStore()
        store.setWidgetStyle(TransferWidgetStyle.BUBBLE)
        store.savePosition(200f, 300f)
        setShell(store)
        fun bounds() = composeRule.onNodeWithContentDescription(
            "Transfer widget bubble", substring = true
        ).fetchSemanticsNode().boundsInRoot
        val first = bounds()
        val samples = mutableListOf(first)
        repeat(5) {
            composeRule.mainClock.advanceTimeBy(250L)
            composeRule.waitForIdle()
            samples += bounds()
        }
        val token = com.drdisagree.teledrive.presentation.transfers
            .WidgetChromePresence.acquireSnackbar(76f)
        composeRule.waitForIdle()
        samples += bounds()
        com.drdisagree.teledrive.presentation.transfers
            .WidgetChromePresence.releaseSnackbar(token)
        composeRule.waitForIdle()
        samples += bounds()
        samples.forEach { sample ->
            assertEquals(
                "bubble must never move: $first vs $sample",
                first.left, sample.left, 0.5f
            )
            assertEquals(first.top, sample.top, 0.5f)
        }
    }
}
