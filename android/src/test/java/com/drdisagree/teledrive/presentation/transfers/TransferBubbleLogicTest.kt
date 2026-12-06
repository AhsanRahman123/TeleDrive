package com.drdisagree.teledrive.presentation.transfers

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.drdisagree.teledrive.domain.model.TransferState
import com.drdisagree.teledrive.domain.model.TransferTask
import com.drdisagree.teledrive.domain.model.TransferType
import com.drdisagree.teledrive.presentation.platform.TransferWidgetColor
import com.drdisagree.teledrive.presentation.platform.TransferWidgetStyle
import java.io.File
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okio.Path.Companion.toOkioPath
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * Wait budget for this file's DataStore round-trip assertions, and the
 * dispatcher isolation that makes the budget meaningful.
 *
 * History: these waits intermittently burned exactly their full bound
 * in CI (5_000 ms, then 30_000 ms after a previous change raised the
 * bound — the burn simply grew to fill it), with the victim rotating
 * between the DataStore test files from run to run (this file's strip
 * drag delta round-trip in one of them). The JUnit XML from the
 * failing runs rules out a store defect and rules out general runner
 * slowness: in the same class, same JVM, seconds apart, the sibling
 * round-trip test completes in 0.017 s while one wait starves for its
 * whole bound, and the rest of the ~700-test suite runs at full speed
 * throughout. What the starved waits share is that the value they
 * await is delivered by coroutines running on the JVM-wide shared
 * Dispatchers.IO pool — DataStore's write actor and data flow, this
 * store's edits and init collector — a pool every other test in the
 * fork also queues work on. A wait whose delivery depends on that
 * pool measures the fork's pool weather, not the store.
 *
 * The fix is isolation, not a bigger budget: each store test now
 * builds its scope on a single-thread dispatcher the test itself owns
 * and closes, so the whole round trip executes on a thread no other
 * test can starve. (A single thread is safe here: DataStore's write
 * path re-enters the caller's context only through same-dispatcher
 * fast paths, which run inline.) The bound is back to the original
 * 5_000 ms: a healthy round trip measures ~0.015 s, so 5 s is
 * headroom, not a target. Every assertion is as it was; only the
 * dispatcher the store runs on changed.
 */
private const val STORE_ROUND_TRIP_TIMEOUT_MS = 5_000L

/**
 * The Android transfer widget's pure logic (item 3): summary math over the Transfers
 * screen's own state, layout clamping/sanitizing, the drag-session persist-once /
 * restore-on-cancel contract, and the DataStore-backed preference store.
 */
class TransferBubbleLogicTest {

    @get:Rule
    val folder = TemporaryFolder()

    private fun task(
        id: String,
        type: TransferType,
        state: TransferState,
        size: Long = 100,
        transferred: Long = 0,
        speed: Long = 0,
        updatedAt: Long = 0
    ) = TransferTask(
        id = id,
        type = type,
        fileId = "file-$id",
        displayName = id,
        sizeBytes = size,
        transferredBytes = transferred,
        state = state,
        priority = 0,
        errorMessage = null,
        speedBytesPerSecond = speed,
        createdAt = 0,
        updatedAt = updatedAt,
        completedAt = null
    )

    @Test
    fun `summary counts directions, queue and stale speeds like the transfers screen`() {
        val now = 100_000L
        val state = TransfersUiState(
            active = listOf(
                task("up", TransferType.UPLOAD, TransferState.RUNNING, 200, 50, speed = 10, updatedAt = now),
                task("down", TransferType.DOWNLOAD, TransferState.RUNNING, 300, 150, speed = 20, updatedAt = now),
                task("stale", TransferType.DOWNLOAD, TransferState.RUNNING, 100, 10, speed = 99, updatedAt = now - 60_000),
                task("queued", TransferType.UPLOAD, TransferState.QUEUED, 100, 0)
            ),
            paused = listOf(task("paused", TransferType.DOWNLOAD, TransferState.PAUSED, 100, 40)),
            completed = listOf(
                task("doneUp", TransferType.UPLOAD, TransferState.COMPLETED, 500, 500),
                task("doneDown", TransferType.DOWNLOAD, TransferState.COMPLETED, 700, 700)
            ),
            activeTotal = 4,
            pausedTotal = 1,
            completedTotal = 2,
            loading = false
        )
        val summary = summarizeTransfers(state, now)
        assertTrue(summary.hasUnfinishedWork)
        assertEquals(1, summary.uploadingActive)
        assertEquals(2, summary.downloadingActive)
        assertEquals(10L, summary.uploadingSpeedBytesPerSecond)
        // The stale running task contributes 0 speed, exactly like the Transfers screen.
        assertEquals(20L, summary.downloadingSpeedBytesPerSecond)
        assertEquals(1, summary.queuedCount)
        assertEquals(1, summary.pausedCount)
        assertEquals(500L, summary.uploadedTotalBytes)
        assertEquals(700L, summary.downloadedTotalBytes)
        assertTrue(summary.anyRunning)
        assertTrue(summary.anyQueued)
        assertTrue(summary.anyCancellable)
        // Unfinished: 200+300+100+100 active + 100 paused = 800 total, 250 transferred.
        assertEquals(250f / 800f, summary.overallProgress, 0.0001f)
    }

    @Test
    fun `archive download rows count as downloads, not uploads`() {
        // vc181 A2: ARCHIVE_DOWNLOAD is report-only with isIncoming == false, so the
        // old predicate bucketed it as uploading. It must land in the downloading
        // bucket while active and in downloadedTotalBytes when completed.
        val now = 100_000L
        val state = TransfersUiState(
            active = listOf(
                task("arch", TransferType.ARCHIVE_DOWNLOAD, TransferState.RUNNING, 400, 100, speed = 30, updatedAt = now),
                task("up", TransferType.UPLOAD, TransferState.RUNNING, 200, 50, speed = 10, updatedAt = now)
            ),
            completed = listOf(
                task("archDone", TransferType.ARCHIVE_DOWNLOAD, TransferState.COMPLETED, 900, 900),
                task("upDone", TransferType.UPLOAD, TransferState.COMPLETED, 500, 500)
            ),
            activeTotal = 2,
            pausedTotal = 0,
            completedTotal = 2,
            loading = false
        )
        val summary = summarizeTransfers(state, now)
        assertEquals(1, summary.downloadingActive)
        assertEquals(1, summary.uploadingActive)
        assertEquals(30L, summary.downloadingSpeedBytesPerSecond)
        assertEquals(10L, summary.uploadingSpeedBytesPerSecond)
        assertEquals(100L, summary.downloadingTransferredBytes)
        assertEquals(400L, summary.downloadingTotalBytes)
        assertEquals(50L, summary.uploadingTransferredBytes)
        assertEquals(200L, summary.uploadingTotalBytes)
        assertEquals(900L, summary.downloadedTotalBytes)
        assertEquals(500L, summary.uploadedTotalBytes)
        // Overall progress is direction-neutral and unchanged by the re-bucket.
        assertEquals(150f / 600f, summary.overallProgress, 0.0001f)
    }

    @Test
    fun `summary of an idle state reports no progress and is not cancellable`() {
        // vc212: idle used to report overallProgress 1f ("complete"), which the
        // panel header rendered as a stale "100%" over an empty queue. Idle
        // now reports 0f and hasOverallProgress false, so the header shows
        // no percentage at all.
        val summary = summarizeTransfers(TransfersUiState(loading = false), nowMillis = 0)
        assertFalse(summary.hasUnfinishedWork)
        assertEquals(0f, summary.overallProgress, 0.0001f)
        assertFalse(summary.hasOverallProgress)
        assertFalse(summary.anyCancellable)
    }

    @Test
    fun `summary of a completed-only state is idle, not one hundred percent`() {
        // vc212: finished work in the completed list (the vc211 screenshot's
        // session totals) must not resurrect the idle "100%": with nothing
        // unfinished, overall progress is 0 and no percentage is shown, while
        // the completed totals themselves still feed the queue line.
        val state = TransfersUiState(
            completed = listOf(
                task("doneUp", TransferType.UPLOAD, TransferState.COMPLETED, 500, 500),
                task("doneDown", TransferType.DOWNLOAD, TransferState.COMPLETED, 700, 700)
            ),
            completedTotal = 2,
            loading = false
        )
        val summary = summarizeTransfers(state, nowMillis = 0)
        assertFalse(summary.hasUnfinishedWork)
        assertFalse(summary.hasOverallProgress)
        assertEquals(0f, summary.overallProgress, 0.0001f)
        assertEquals(500L, summary.uploadedTotalBytes)
        assertEquals(700L, summary.downloadedTotalBytes)
    }

    @Test
    fun `visibility priority is switch, then fullscreen, then user hide`() {
        assertEquals(BubbleVisibility.GONE, bubbleVisibility(false, false, false))
        assertEquals(BubbleVisibility.GONE, bubbleVisibility(true, true, false))
        assertEquals(BubbleVisibility.TAB, bubbleVisibility(true, false, true))
        assertEquals(BubbleVisibility.BUBBLE, bubbleVisibility(true, false, false))
    }

    @Test
    fun `panel open hides the bubble - exactly one overall surface`() {
        // vc191 S11 (Note 13): with the panel open the visibility decision is
        // PANEL (panel only) — never BUBBLE, which previously composed panel AND
        // bubble together, the bubble drawn over the panel's controls.
        assertEquals(
            BubbleVisibility.PANEL,
            bubbleVisibility(enabled = true, fullscreen = false, userHidden = false, panelOpen = true)
        )
        // The higher priorities still win over an open panel.
        assertEquals(
            BubbleVisibility.GONE,
            bubbleVisibility(enabled = false, fullscreen = false, userHidden = false, panelOpen = true)
        )
        assertEquals(
            BubbleVisibility.GONE,
            bubbleVisibility(enabled = true, fullscreen = true, userHidden = false, panelOpen = true)
        )
        assertEquals(
            BubbleVisibility.TAB,
            bubbleVisibility(enabled = true, fullscreen = false, userHidden = true, panelOpen = true)
        )
        // Panel closed: unchanged pre-vc191 behaviour.
        assertEquals(
            BubbleVisibility.BUBBLE,
            bubbleVisibility(enabled = true, fullscreen = false, userHidden = false, panelOpen = false)
        )
    }

    @Test
    fun `queue totals parts carry the field values and no text arrows`() {
        // vc212 garble root cause: the fragments in every field recording of
        // this line ("ij 331.5 MB ʹ 46.8 MB" in vc191, "ij 9.9 GB ′ 167.4 MB"
        // in vc211) sit at the positions of the unicode arrows U+2191/U+2193
        // the old queueTotalsLine embedded as TEXT — the widget's only
        // text-drawn arrows; all Icon arrows render cleanly on the same
        // screens. The totals path therefore supplies byte strings ONLY:
        // both field values intact, and no arrow glyph for the text layout
        // to break (the composable draws the arrows as Material Icons).
        val uploaded = 347_634_176L // exactly 331.5 MiB
        val downloaded = 49_073_357L // 46.8 MiB to one decimal
        val (up, down) = queueTotalsParts(uploaded, downloaded)
        assertEquals("331.5 MB", up)
        assertEquals("46.8 MB", down)
        // Zero and GB-scale values go through the same path cleanly.
        assertEquals("0 B" to "0 B", queueTotalsParts(0L, 0L))
        assertEquals(
            "1.0 GB" to "512.0 MB",
            queueTotalsParts(1_073_741_824L, 536_870_912L)
        )
        // The vc211 screenshot's own totals, byte-exact through the path.
        assertEquals(
            "9.9 GB" to "167.4 MB",
            queueTotalsParts(10_630_000_000L, 175_500_000L)
        )
        // No text arrow can reach the line from this path, at any magnitude.
        for (value in listOf(0L, 1L, 999L, 1_048_576L, 10_630_000_000L)) {
            val (u, d) = queueTotalsParts(value, value)
            assertFalse(u.contains('↑'))
            assertFalse(u.contains('↓'))
            assertFalse(d.contains('↑'))
            assertFalse(d.contains('↓'))
        }
    }

    @Test
    fun `strip bar is never composed while its panel is open`() {
        // vc212: the strip shell follows the bubble shell's PANEL rule —
        // panel open means the bar is not composed at all, so the bar can
        // never draw over the panel's "Open Transfers" button (the vc211
        // screenshot's cut-in-half button).
        assertFalse(TransferStripLayout.stripBarVisible(panelOpen = true, userHidden = false))
        assertFalse(TransferStripLayout.stripBarVisible(panelOpen = true, userHidden = true))
        assertFalse(TransferStripLayout.stripBarVisible(panelOpen = false, userHidden = true))
        assertTrue(TransferStripLayout.stripBarVisible(panelOpen = false, userHidden = false))
    }

    @Test
    fun `strip panel stays above the strip band anchored and dragged`() {
        // vc212 geometry pin: with the panel budget the strip shell hands
        // the panel (panelWindowHeight), the panel's bottom edge — anchored
        // OR dragged fully down against its clamp — stays at or above the
        // strip's top edge minus the panel gap, at every window size. The
        // same drag under the OLD full-height budget lands the panel's
        // bottom at windowHeight - margin, INSIDE the strip band: that
        // contrast is the defect, pinned so it cannot silently return.
        val margin = TransferBubbleLayout.PANEL_MARGIN_DP
        for (windowHeight in listOf(500f, 620f, 720f, 900f)) {
            val windowWidth = 400f
            val strip = TransferStripLayout.stripOffset(windowWidth, windowHeight)
            val panelWidth = TransferStripLayout.stripWidth(windowWidth)
            val budget = TransferStripLayout.panelWindowHeight(windowHeight)
            assertEquals(
                windowHeight - TransferStripLayout.BAR_HEIGHT_DP -
                    TransferStripLayout.BOTTOM_MARGIN_DP - TransferStripLayout.PANEL_GAP_DP,
                budget, 0.001f
            )
            for (panelHeight in listOf(200f, 341f, budget - 2 * margin)) {
                val anchor = TransferStripLayout.panelOffset(
                    strip = strip, panelWidth = panelWidth, panelHeight = panelHeight,
                    windowWidth = windowWidth, windowHeight = windowHeight
                )
                // Anchored: bottom sits exactly one gap above the strip.
                assertEquals(
                    strip.y - TransferStripLayout.PANEL_GAP_DP,
                    anchor.y + panelHeight, 0.001f
                )
                // Dragged down against its clamp under the vc212 budget:
                // still disjoint. (The delta is a realistic drag distance —
                // an absurd one is rejected by sanitizePanelDelta to the
                // anchor, which is disjoint by the assertion above.)
                val dragged = TransferPanelLayout.resolvePanelOffset(
                    anchor = anchor, delta = BubbleOffset(0f, 100f),
                    panelWidth = panelWidth, panelHeight = panelHeight,
                    windowWidth = windowWidth, windowHeight = budget
                )
                assertTrue(dragged.y + panelHeight <= strip.y - TransferStripLayout.PANEL_GAP_DP)
                // Planted-failure contrast: the pre-vc212 full-height budget
                // lets the same drag put the panel bottom inside the strip
                // band (bottom = windowHeight - margin > strip top).
                val draggedOld = TransferPanelLayout.resolvePanelOffset(
                    anchor = anchor, delta = BubbleOffset(0f, 100f),
                    panelWidth = panelWidth, panelHeight = panelHeight,
                    windowWidth = windowWidth, windowHeight = windowHeight
                )
                assertEquals(windowHeight - margin, draggedOld.y + panelHeight, 0.001f)
                assertTrue(draggedOld.y + panelHeight > strip.y)
            }
        }
    }

    @Test
    fun `panel row order is stable while progress changes`() {
        // vc191 S11: the shared state arrives progress-descending (the Transfers
        // screen's order), so as progress ticks the panel's rows reshuffled.
        // panelListedTasks must keep (createdAt, id) order regardless of the
        // progress values in the incoming lists.
        fun stateWith(upTransferred: Long, downTransferred: Long) = TransfersUiState(
            active = listOf(
                task("down", TransferType.DOWNLOAD, TransferState.RUNNING, 300, downTransferred)
                    .copy(createdAt = 2),
                task("up", TransferType.UPLOAD, TransferState.RUNNING, 200, upTransferred)
                    .copy(createdAt = 1)
            ),
            paused = listOf(
                task("paused", TransferType.DOWNLOAD, TransferState.PAUSED, 100, 40)
                    .copy(createdAt = 3)
            ),
            activeTotal = 2,
            pausedTotal = 1,
            completedTotal = 0,
            loading = false
        )
        val early = panelListedTasks(stateWith(upTransferred = 10, downTransferred = 290))
        val late = panelListedTasks(stateWith(upTransferred = 190, downTransferred = 20))
        assertEquals(listOf("up", "down", "paused"), early.map { it.id })
        assertEquals(early.map { it.id }, late.map { it.id })
        // Content is complete: nothing dropped, nothing added.
        assertEquals(3, early.size)
    }

    @Test
    fun `viewer presence is a token refcount - one release cannot clear another claim`() {
        // vc188 Note 8: the widget hides while ANY viewer screen holds a claim.
        val counter = ViewerPresenceCounter()
        assertFalse(counter.isOpen.value)
        val first = counter.acquire()
        assertTrue(counter.isOpen.value)
        val second = counter.acquire()
        assertTrue(counter.isOpen.value)
        counter.release(first)
        // The second viewer's claim still holds: presence stays open.
        assertTrue(counter.isOpen.value)
        counter.release(second)
        assertFalse(counter.isOpen.value)
        // Double-release and unknown tokens are no-ops, never a negative count.
        counter.release(second)
        counter.release(Any())
        assertFalse(counter.isOpen.value)
        // The counter still works after stray releases.
        val third = counter.acquire()
        assertTrue(counter.isOpen.value)
        counter.release(third)
        assertFalse(counter.isOpen.value)
    }

    @Test
    fun `fullscreen hides the widget even when the user had it collapsed to the tab`() {
        // vc188 Note 8: BubbleShell now feeds bubbleVisibility with the
        // viewer-presence signal as `fullscreen`; fullscreen must beat the
        // user-hide tab so no handle survives over a media viewer.
        assertEquals(BubbleVisibility.GONE, bubbleVisibility(true, true, true))
    }

    @Test
    fun `default offset sits above the fab and inside the window`() {
        val offset = TransferBubbleLayout.defaultOffset(400f, 800f)
        assertTrue(offset.x >= 0 && offset.y >= 0)
        assertTrue(offset.x + TransferBubbleLayout.BUBBLE_SIZE_DP <= 400f)
        assertTrue(offset.y + TransferBubbleLayout.BUBBLE_SIZE_DP <= 800f)
        // Clears the FAB: bubble bottom is at least the clearance above the FAB's top.
        val bubbleBottomFromBottom = 800f - (offset.y + TransferBubbleLayout.BUBBLE_SIZE_DP)
        assertTrue(bubbleBottomFromBottom >= TransferBubbleLayout.fabTopFromBottomDp)
    }

    @Test
    fun `clamp and movedBy never leave the window`() {
        val clamped = TransferBubbleLayout.clampOffset(-50f, 10_000f, 400f, 800f)
        assertEquals(0f, clamped.x, 0.001f)
        assertEquals(800f - TransferBubbleLayout.BUBBLE_SIZE_DP, clamped.y, 0.001f)
        val moved = TransferBubbleLayout.movedBy(clamped, -100f, 100f, 400f, 800f)
        assertEquals(0f, moved.x, 0.001f)
        assertEquals(clamped.y, moved.y, 0.001f)
    }

    @Test
    fun `sanitize heals corrupt or off-window positions to the default`() {
        val healed = TransferBubbleLayout.sanitizePosition(BubbleOffset(Float.NaN, 10f), 400f, 800f)
        assertEquals(TransferBubbleLayout.defaultOffset(400f, 800f), healed)
        val offWindow = TransferBubbleLayout.sanitizePosition(BubbleOffset(5_000f, 10f), 400f, 800f)
        assertEquals(TransferBubbleLayout.defaultOffset(400f, 800f), offWindow)
        // Partly inside: clamped into view, not reset.
        val partly = TransferBubbleLayout.sanitizePosition(BubbleOffset(390f, 10f), 400f, 800f)
        assertEquals(400f - TransferBubbleLayout.BUBBLE_SIZE_DP, partly.x, 0.001f)
    }

    @Test
    fun `drag session persists once on complete and restores on cancel`() {
        val session = BubbleDragSession()
        // Completing without a drag persists nothing.
        assertNull(session.complete(BubbleOffset(1f, 1f)))
        session.begin(BubbleOffset(10f, 10f))
        assertTrue(session.active)
        assertEquals(BubbleOffset(50f, 60f), session.complete(BubbleOffset(50f, 60f)))
        // A second complete is a no-op: the position persists exactly once.
        assertNull(session.complete(BubbleOffset(70f, 70f)))
        // Cancel returns the pre-drag offset and ends the session.
        session.begin(BubbleOffset(20f, 20f))
        assertEquals(BubbleOffset(20f, 20f), session.cancel())
        assertFalse(session.active)
        assertNull(session.cancel())
    }

    @Test
    fun `strip layout centres the bar and caps its width`() {
        assertEquals(360f, TransferStripLayout.stripWidth(392f), 0.001f)
        assertEquals(TransferStripLayout.MAX_WIDTH_DP, TransferStripLayout.stripWidth(1200f), 0.001f)
        val offset = TransferStripLayout.stripOffset(400f, 800f)
        assertEquals((400f - TransferStripLayout.stripWidth(400f)) / 2f, offset.x, 0.001f)
        assertEquals(
            800f - TransferStripLayout.BOTTOM_MARGIN_DP - TransferStripLayout.BAR_HEIGHT_DP,
            offset.y,
            0.001f
        )
    }

    @Test
    fun `strip clamp keeps the whole bar on screen at all four edges`() {
        // vc208 F3: the dragged bar must never leave any part of itself
        // off-screen, at any edge.
        val width = TransferStripLayout.stripWidth(400f)
        val topLeft = TransferStripLayout.clampStripOffset(-50f, -20f, 400f, 800f, width)
        assertEquals(0f, topLeft.x, 0.001f)
        assertEquals(0f, topLeft.y, 0.001f)
        val bottomRight = TransferStripLayout.clampStripOffset(10_000f, 10_000f, 400f, 800f, width)
        assertEquals(400f - width, bottomRight.x, 0.001f)
        assertEquals(800f - TransferStripLayout.BAR_HEIGHT_DP, bottomRight.y, 0.001f)
        // A drag step from an edge stays at that edge (no wrap, no escape).
        val moved = TransferStripLayout.stripMovedBy(bottomRight, 500f, 500f, 400f, 800f)
        assertEquals(bottomRight, moved)
        val movedBack = TransferStripLayout.stripMovedBy(topLeft, -500f, -500f, 400f, 800f)
        assertEquals(topLeft, movedBack)
    }

    @Test
    fun `strip zero or missing delta is exactly the default position`() {
        // vc208 F3: zero offset = today's default position behaviour, and
        // never-dragged (null) is the same spot.
        val default = TransferStripLayout.stripOffset(400f, 800f)
        assertEquals(default, TransferStripLayout.resolveStripOffset(null, 400f, 800f))
        assertEquals(
            default,
            TransferStripLayout.resolveStripOffset(BubbleOffset(0f, 0f), 400f, 800f)
        )
        assertEquals(
            BubbleOffset(0f, 0f),
            TransferStripLayout.sanitizeStripDelta(BubbleOffset(0f, 0f), 400f, 800f)
        )
    }

    @Test
    fun `strip stored delta beyond current bounds is re-clamped on restore`() {
        // vc208 F3: a delta saved on a bigger window (or dragged hard to an
        // edge) comes back fully on screen in the current window — partly
        // inside is clamped into view, wholly outside heals to the default.
        val partly = TransferStripLayout.resolveStripOffset(BubbleOffset(380f, 0f), 400f, 800f)
        assertEquals(400f - TransferStripLayout.stripWidth(400f), partly.x, 0.001f)
        assertEquals(TransferStripLayout.stripOffset(400f, 800f).y, partly.y, 0.001f)

        val default = TransferStripLayout.stripOffset(400f, 800f)
        val whollyOut = TransferStripLayout.resolveStripOffset(BubbleOffset(10_000f, 0f), 400f, 800f)
        assertEquals(default, whollyOut)
        val aboveOut = TransferStripLayout.resolveStripOffset(BubbleOffset(0f, -10_000f), 400f, 800f)
        assertEquals(default, aboveOut)
        // Corruption heals the same way.
        val corrupt = TransferStripLayout.resolveStripOffset(
            BubbleOffset(Float.NaN, 5f), 400f, 800f
        )
        assertEquals(default, corrupt)
    }

    @Test
    fun `strip delta round-trips through an effective offset`() {
        // vc208 F3: what a drag persists (deltaForOffset) must resolve back
        // to the very spot the user left the bar in.
        val delta = BubbleOffset(10f, -100f)
        val effective = TransferStripLayout.resolveStripOffset(delta, 400f, 800f)
        assertEquals(
            delta,
            TransferStripLayout.deltaForOffset(effective, 400f, 800f)
        )
        assertEquals(
            effective,
            TransferStripLayout.resolveStripOffset(
                TransferStripLayout.deltaForOffset(effective, 400f, 800f), 400f, 800f
            )
        )
    }

    @Test
    fun `strip panel follows the bar and matches the old anchor at the default spot`() {
        // vc208 F3: at the default spot the panel lands exactly where the
        // pre-drag placement put it; after a drag it follows the bar.
        val legacy = TransferStripLayout.panelOffset(300f, 300f, 400f, 800f)
        val atDefault = TransferStripLayout.panelOffset(
            strip = TransferStripLayout.stripOffset(400f, 800f),
            panelWidth = 300f, panelHeight = 300f,
            windowWidth = 400f, windowHeight = 800f
        )
        assertEquals(legacy, atDefault)
        val movedUp = TransferStripLayout.panelOffset(
            strip = BubbleOffset(16f, 400f),
            panelWidth = 300f, panelHeight = 300f,
            windowWidth = 400f, windowHeight = 800f
        )
        assertEquals(400f - TransferStripLayout.PANEL_GAP_DP - 300f, movedUp.y, 0.001f)
    }

    @Test
    fun `color presets resolve like windows`() {
        assertNull(widgetAccent(TransferWidgetColor.APP_ACCENT))
        assertEquals(
            androidx.compose.ui.graphics.Color(0xFFFF7000),
            widgetAccent(TransferWidgetColor.ORANGE)!!.accent
        )
    }

    @Test
    fun `store round-trips switch, style, color and position through datastore`() = runBlocking {
        val storeDispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        val scope = CoroutineScope(storeDispatcher + SupervisorJob())
        try {
            val dataStore = PreferenceDataStoreFactory.createWithPath(scope = scope) {
                File(folder.newFolder(), "settings.preferences_pb").toOkioPath()
            }
            val store = AndroidTransferBubbleStore(dataStore, scope)
            assertTrue(store.isEnabled())
            assertEquals(TransferWidgetStyle.BUBBLE, store.widgetStyle())

            store.setEnabled(false)
            store.setWidgetStyle(TransferWidgetStyle.BOTTOM_STRIP)
            store.setWidgetColor(TransferWidgetColor.PURPLE)
            store.savePosition(123f, 456f)

            withTimeout(STORE_ROUND_TRIP_TIMEOUT_MS) {
                store.enabled.first { !it }
                store.style.first { it == TransferWidgetStyle.BOTTOM_STRIP }
                store.color.first { it == TransferWidgetColor.PURPLE }
                store.position.first { it == BubbleOffset(123f, 456f) }
            }
            // A fresh store over the same DataStore sees the persisted values.
            val fresh = AndroidTransferBubbleStore(dataStore, scope)
            withTimeout(STORE_ROUND_TRIP_TIMEOUT_MS) {
                fresh.style.first { it == TransferWidgetStyle.BOTTOM_STRIP }
                fresh.position.first { it == BubbleOffset(123f, 456f) }
            }
            assertEquals(TransferWidgetStyle.BOTTOM_STRIP, fresh.widgetStyle())
            assertEquals(BubbleOffset(123f, 456f), fresh.loadPosition())
        } finally {
            scope.cancel()
            storeDispatcher.close()
        }
    }

    @Test
    fun `store round-trips the strip drag delta through datastore`() = runBlocking {
        // vc208 F3: the strip's persisted delta follows the bubble position's
        // mechanism exactly — same store, float keys, fresh-store restore.
        val storeDispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        val scope = CoroutineScope(storeDispatcher + SupervisorJob())
        try {
            val dataStore = PreferenceDataStoreFactory.createWithPath(scope = scope) {
                File(folder.newFolder(), "settings.preferences_pb").toOkioPath()
            }
            val store = AndroidTransferBubbleStore(dataStore, scope)
            assertNull(store.loadStripPosition())

            store.saveStripPosition(12f, -34f)
            withTimeout(STORE_ROUND_TRIP_TIMEOUT_MS) {
                store.stripPosition.first { it == BubbleOffset(12f, -34f) }
            }
            // A fresh store over the same DataStore sees the persisted delta.
            val fresh = AndroidTransferBubbleStore(dataStore, scope)
            withTimeout(STORE_ROUND_TRIP_TIMEOUT_MS) {
                fresh.stripPosition.first { it == BubbleOffset(12f, -34f) }
            }
            assertEquals(BubbleOffset(12f, -34f), fresh.loadStripPosition())
            // The bubble position and the strip delta are independent keys:
            // neither was disturbed by the other's save.
            assertNull(fresh.loadPosition())
            // A non-finite save is refused, like the bubble position's.
            store.saveStripPosition(Float.NaN, 0f)
            assertEquals(BubbleOffset(12f, -34f), store.loadStripPosition())
        } finally {
            scope.cancel()
            storeDispatcher.close()
        }
    }

    // --- vc210: the OPENED panel's own drag (TransferPanelLayout) ---

    private val panelAnchor = BubbleOffset(40f, 100f)

    @Test
    fun `panel clamp keeps the whole panel on screen at all four edges`() {
        val margin = TransferBubbleLayout.PANEL_MARGIN_DP
        val topLeft = TransferPanelLayout.clampPanelOffset(
            -500f, -500f, 300f, 400f, 400f, 800f
        )
        assertEquals(margin, topLeft.x, 0.001f)
        assertEquals(margin, topLeft.y, 0.001f)
        val bottomRight = TransferPanelLayout.clampPanelOffset(
            10_000f, 10_000f, 300f, 400f, 400f, 800f
        )
        assertEquals(400f - 300f - margin, bottomRight.x, 0.001f)
        assertEquals(800f - 400f - margin, bottomRight.y, 0.001f)
    }

    @Test
    fun `panel zero or missing delta is exactly the anchor`() {
        assertEquals(
            panelAnchor,
            TransferPanelLayout.resolvePanelOffset(
                panelAnchor, null, 300f, 400f, 400f, 800f
            )
        )
        assertEquals(
            panelAnchor,
            TransferPanelLayout.resolvePanelOffset(
                panelAnchor, BubbleOffset(0f, 0f), 300f, 400f, 400f, 800f
            )
        )
    }

    @Test
    fun `panel stored delta beyond current bounds is re-clamped on restore`() {
        val margin = TransferBubbleLayout.PANEL_MARGIN_DP
        // Partly inside: re-clamped so the whole panel is on screen.
        val partly = TransferPanelLayout.resolvePanelOffset(
            panelAnchor, BubbleOffset(200f, 0f), 300f, 400f, 400f, 800f
        )
        assertEquals(400f - 300f - margin, partly.x, 0.001f)
        assertEquals(panelAnchor.y, partly.y, 0.001f)
        // Wholly outside: falls back to the anchor, never stranded off-screen.
        val whollyOut = TransferPanelLayout.resolvePanelOffset(
            panelAnchor, BubbleOffset(10_000f, 0f), 300f, 400f, 400f, 800f
        )
        assertEquals(panelAnchor, whollyOut)
        // Corrupt (non-finite): falls back to the anchor too.
        val corrupt = TransferPanelLayout.resolvePanelOffset(
            panelAnchor, BubbleOffset(Float.NaN, Float.POSITIVE_INFINITY),
            300f, 400f, 400f, 800f
        )
        assertEquals(panelAnchor, corrupt)
    }

    @Test
    fun `panel delta round-trips through an effective offset`() {
        val delta = BubbleOffset(20f, -30f)
        val effective = TransferPanelLayout.resolvePanelOffset(
            panelAnchor, delta, 300f, 400f, 400f, 800f
        )
        assertEquals(BubbleOffset(60f, 70f), effective)
        assertEquals(
            delta,
            TransferPanelLayout.deltaForPanelOffset(effective, panelAnchor)
        )
        assertEquals(
            effective,
            TransferPanelLayout.resolvePanelOffset(
                panelAnchor,
                TransferPanelLayout.deltaForPanelOffset(effective, panelAnchor),
                300f, 400f, 400f, 800f
            )
        )
        // A drag step lands on the effective offset and stays clamped.
        val moved = TransferPanelLayout.panelMovedBy(
            effective, 10f, 10f, 300f, 400f, 400f, 800f
        )
        assertEquals(BubbleOffset(70f, 80f), moved)
        val movedOut = TransferPanelLayout.panelMovedBy(
            effective, 10_000f, 10_000f, 300f, 400f, 400f, 800f
        )
        assertEquals(400f - 300f - TransferBubbleLayout.PANEL_MARGIN_DP, movedOut.x, 0.001f)
        assertEquals(800f - 400f - TransferBubbleLayout.PANEL_MARGIN_DP, movedOut.y, 0.001f)
    }

    @Test
    fun `store round-trips the panel drag delta through datastore`() = runBlocking {
        // vc210: the panel's persisted delta follows the strip delta's
        // mechanism exactly — same store, float keys, fresh-store restore.
        val storeDispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        val scope = CoroutineScope(storeDispatcher + SupervisorJob())
        try {
            val dataStore = PreferenceDataStoreFactory.createWithPath(scope = scope) {
                File(folder.newFolder(), "settings.preferences_pb").toOkioPath()
            }
            val store = AndroidTransferBubbleStore(dataStore, scope)
            assertNull(store.loadPanelDelta())

            store.savePanelDelta(-18f, 42f)
            withTimeout(STORE_ROUND_TRIP_TIMEOUT_MS) {
                store.panelDelta.first { it == BubbleOffset(-18f, 42f) }
            }
            val fresh = AndroidTransferBubbleStore(dataStore, scope)
            withTimeout(STORE_ROUND_TRIP_TIMEOUT_MS) {
                fresh.panelDelta.first { it == BubbleOffset(-18f, 42f) }
            }
            assertEquals(BubbleOffset(-18f, 42f), fresh.loadPanelDelta())
            // Independent keys: bubble position and strip delta undisturbed.
            assertNull(fresh.loadPosition())
            assertNull(fresh.loadStripPosition())
            // A non-finite save is refused, like the other positions'.
            store.savePanelDelta(0f, Float.NaN)
            assertEquals(BubbleOffset(-18f, 42f), store.loadPanelDelta())
        } finally {
            scope.cancel()
            storeDispatcher.close()
        }
    }

    // --- vc211: edge docking — the resting bubble can never cover content ---

    @Test
    fun `docked offset snaps flush to the nearest edge and keeps the clamped height`() {
        val size = TransferBubbleLayout.BUBBLE_SIZE_DP
        // Left half docks left, right half docks right; y is the user's,
        // only clamped.
        val left = TransferBubbleLayout.dockedOffset(BubbleOffset(40f, 300f), 400f, 800f)
        assertEquals(BubbleOffset(0f, 300f), left)
        val right = TransferBubbleLayout.dockedOffset(BubbleOffset(300f, 300f), 400f, 800f)
        assertEquals(BubbleOffset(400f - size, 300f), right)
        // Out-of-window y clamps exactly like clampOffset.
        val clamped = TransferBubbleLayout.dockedOffset(BubbleOffset(300f, 10_000f), 400f, 800f)
        assertEquals(800f - size, clamped.y, 0.001f)
        // The default first-run spot docks to the right edge at its own height.
        val def = TransferBubbleLayout.defaultOffset(400f, 800f)
        val dockedDefault = TransferBubbleLayout.dockedOffset(def, 400f, 800f)
        assertEquals(400f - size, dockedDefault.x, 0.001f)
        assertEquals(def.y, dockedDefault.y, 0.001f)
        // Idempotent: docking a docked offset changes nothing, either edge.
        assertEquals(left, TransferBubbleLayout.dockedOffset(left, 400f, 800f))
        assertEquals(right, TransferBubbleLayout.dockedOffset(right, 400f, 800f))
    }

    @Test
    fun `legacy free position docks on read instead of resting on content`() {
        // A position persisted before vc211 can sit anywhere — mid-screen
        // over list rows is exactly the reported defect. sanitize + dock
        // (the shell's read path) must land it flush on the nearest edge.
        val stored = TransferBubbleLayout.sanitizePosition(BubbleOffset(310f, 250f), 400f, 800f)
        val docked = TransferBubbleLayout.dockedOffset(stored, 400f, 800f)
        assertEquals(400f - TransferBubbleLayout.BUBBLE_SIZE_DP, docked.x, 0.001f)
        assertEquals(250f, docked.y, 0.001f)
        // Corruption still heals to the default first, then docks.
        val healed = TransferBubbleLayout.dockedOffset(
            TransferBubbleLayout.sanitizePosition(BubbleOffset(Float.NaN, 0f), 400f, 800f),
            400f, 800f
        )
        assertEquals(
            TransferBubbleLayout.dockedOffset(
                TransferBubbleLayout.defaultOffset(400f, 800f), 400f, 800f
            ),
            healed
        )
    }

    @Test
    fun `docked pill is flush, inside the window, and centred on the bubble`() {
        val width = TransferBubbleLayout.DOCK_VISIBLE_WIDTH_DP
        val height = TransferBubbleLayout.DOCK_HEIGHT_DP
        for (windowWidth in listOf(320f, 360f, 400f, 480f)) {
            for (y in listOf(0f, 200f, 736f)) {
                for (docked in listOf(
                    TransferBubbleLayout.dockedOffset(BubbleOffset(10f, y), windowWidth, 800f),
                    TransferBubbleLayout.dockedOffset(BubbleOffset(9_999f, y), windowWidth, 800f)
                )) {
                    val pill = TransferBubbleLayout.dockedPillOffset(docked, windowWidth, 800f)
                    // Flush with the dock edge, never past the opposite one.
                    assertTrue(pill.x == 0f || pill.x == windowWidth - width)
                    assertTrue(pill.x >= 0f && pill.x + width <= windowWidth)
                    assertTrue(pill.y >= 0f && pill.y + height <= 800f)
                    // Centred on the bubble's centre whenever the window
                    // leaves room: the full circle a drag raises appears
                    // centred on the pill under the finger — no jump.
                    val centre = docked.y + TransferBubbleLayout.BUBBLE_SIZE_DP / 2f
                    if (centre - height / 2f >= 0f && centre + height / 2f <= 800f) {
                        assertEquals(centre, pill.y + height / 2f, 0.001f)
                    }
                }
            }
        }
    }

    @Test
    fun `docked pill cannot cover settings row content at any height`() {
        // Settings geometry (measured from the sources, see the vc211 note
        // in TransferBubbleLayout): group card inset 16 dp (GroupedList
        // horizontalPadding = space.lg) + row padding 16 dp
        // (SettingsComponents) put ALL row content — the "Double-tap seek
        // interval" title/subtitle and every trailing switch or value —
        // inside [32, windowWidth − 32] horizontally. The pill hugs an
        // edge, so horizontal disjointness settles it for every height and
        // every scroll position.
        val width = TransferBubbleLayout.DOCK_VISIBLE_WIDTH_DP
        assertTrue(width < 32f)
        for (windowWidth in listOf(320f, 360f, 400f, 480f, 600f)) {
            val leftPill = TransferBubbleLayout.dockedPillOffset(
                TransferBubbleLayout.dockedOffset(BubbleOffset(0f, 400f), windowWidth, 800f),
                windowWidth, 800f
            )
            assertTrue(leftPill.x + width <= 32f)
            val rightPill = TransferBubbleLayout.dockedPillOffset(
                TransferBubbleLayout.dockedOffset(BubbleOffset(9_999f, 400f), windowWidth, 800f),
                windowWidth, 800f
            )
            assertTrue(rightPill.x >= windowWidth - 32f)
        }
    }

    @Test
    fun `docked pill cannot cover the transfers first row menu at any height`() {
        // Transfers geometry (measured from the sources): list inset 16 dp
        // (contentPadding = space.lg) + card padding 14 dp put the first
        // entry card's ⋮ button (48 dp) at [windowWidth − 78,
        // windowWidth − 30] and its glyph at [windowWidth − 66,
        // windowWidth − 42]; card content on the left starts at x = 30.
        val width = TransferBubbleLayout.DOCK_VISIBLE_WIDTH_DP
        assertTrue(width < 30f)
        for (windowWidth in listOf(320f, 360f, 400f, 480f, 600f)) {
            val rightPill = TransferBubbleLayout.dockedPillOffset(
                TransferBubbleLayout.dockedOffset(BubbleOffset(9_999f, 100f), windowWidth, 800f),
                windowWidth, 800f
            )
            // The pill starts to the RIGHT of the ⋮ button's right edge:
            // disjoint from the button and its glyph, at any height.
            assertTrue(rightPill.x >= windowWidth - 30f)
            val leftPill = TransferBubbleLayout.dockedPillOffset(
                TransferBubbleLayout.dockedOffset(BubbleOffset(0f, 100f), windowWidth, 800f),
                windowWidth, 800f
            )
            assertTrue(leftPill.x + width <= 30f)
        }
        // The defect this fixes, pinned: the pre-vc211 full bubble at its
        // default right-hand spot DID overlap the ⋮ button's span.
        val def = TransferBubbleLayout.defaultOffset(400f, 800f)
        val bubbleRight = def.x + TransferBubbleLayout.BUBBLE_SIZE_DP
        val buttonLeft = 400f - 78f
        assertTrue(def.x < 400f - 30f && bubbleRight > buttonLeft)
    }

    @Test
    fun `a drag released anywhere re-docks and the dock round-trips`() {
        // Simulate a drag: from the right dock, movedBy steps to mid-screen,
        // then the release snap (the shell's onDragFinished path) must land
        // flush on the nearest edge — here the finger crossed the midline,
        // so it docks LEFT — and that docked value is a fixed point.
        var pos = TransferBubbleLayout.dockedOffset(
            TransferBubbleLayout.defaultOffset(400f, 800f), 400f, 800f
        )
        assertEquals(400f - TransferBubbleLayout.BUBBLE_SIZE_DP, pos.x, 0.001f)
        pos = TransferBubbleLayout.movedBy(pos, -260f, 120f, 400f, 800f)
        val snapped = TransferBubbleLayout.dockedOffset(pos, 400f, 800f)
        assertEquals(0f, snapped.x, 0.001f)
        assertEquals(pos.y, snapped.y, 0.001f)
        assertEquals(snapped, TransferBubbleLayout.dockedOffset(snapped, 400f, 800f))
        // A short drag that stays in the right half re-docks right.
        val shortDrag = TransferBubbleLayout.movedBy(
            TransferBubbleLayout.dockedOffset(
                TransferBubbleLayout.defaultOffset(400f, 800f), 400f, 800f
            ),
            -40f, 30f, 400f, 800f
        )
        assertEquals(
            400f - TransferBubbleLayout.BUBBLE_SIZE_DP,
            TransferBubbleLayout.dockedOffset(shortDrag, 400f, 800f).x,
            0.001f
        )
    }
}
