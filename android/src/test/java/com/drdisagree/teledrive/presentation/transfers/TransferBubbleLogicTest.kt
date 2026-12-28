package com.drdisagree.teledrive.presentation.transfers

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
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
                task("up275a", TransferType.UPLOAD, TransferState.RUNNING, 200, 50, speed = 10, updatedAt = now),
                task("down275a", TransferType.DOWNLOAD, TransferState.RUNNING, 300, 150, speed = 20, updatedAt = now),
                task("stale275a", TransferType.DOWNLOAD, TransferState.RUNNING, 100, 10, speed = 99, updatedAt = now - 60_000),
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
        // vc275: speed is truth-engine byte deltas, never the
        // stored column. Baseline one second earlier, then the
        // same rows advanced by their speed.
        summarizeTransfers(
            state.copy(
                active = listOf(
                    task("up275a", TransferType.UPLOAD, TransferState.RUNNING, 200, 40, updatedAt = now - 1_000),
                    task("down275a", TransferType.DOWNLOAD, TransferState.RUNNING, 300, 130, updatedAt = now - 1_000),
                    task("stale275a", TransferType.DOWNLOAD, TransferState.RUNNING, 100, 10, updatedAt = now - 60_000)
                )
            ),
            now - 1_000
        )
        val summary = summarizeTransfers(state, now)
        assertTrue(summary.hasUnfinishedWork)
        assertEquals(1, summary.uploadingActive)
        assertEquals(2, summary.downloadingActive)
        assertEquals(10L, summary.uploadingSpeedBytesPerSecond)
        // The stale running task contributes 0 speed (bytes frozen).
        assertEquals(20L, summary.downloadingSpeedBytesPerSecond)
        assertEquals(1, summary.queuedCount)
        assertEquals(1, summary.pausedCount)
        assertEquals(500L, summary.uploadedTotalBytes)
        assertEquals(700L, summary.downloadedTotalBytes)
        assertTrue(summary.anyRunning)
        assertTrue(summary.anyQueued)
        assertTrue(summary.anyCancellable)
        // vc234: overall progress is the batch count fraction, not the old
        // unfinished-only byte ratio (250/800 here) that sat at 0% through
        // most of a large batch. No counts were supplied, so it is 0.
        assertEquals(0f, summary.overallProgress, 0.0001f)
    }

    @Test
    fun `archive download rows count as downloads, not uploads`() {
        // vc181 A2: ARCHIVE_DOWNLOAD is report-only with isIncoming == false, so the
        // old predicate bucketed it as uploading. It must land in the downloading
        // bucket while active and in downloadedTotalBytes when completed.
        val now = 100_000L
        val state = TransfersUiState(
            active = listOf(
                task("arch275b", TransferType.ARCHIVE_DOWNLOAD, TransferState.RUNNING, 400, 100, speed = 30, updatedAt = now),
                task("up275b", TransferType.UPLOAD, TransferState.RUNNING, 200, 50, speed = 10, updatedAt = now)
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
        summarizeTransfers(
            state.copy(
                active = listOf(
                    task("arch275b", TransferType.ARCHIVE_DOWNLOAD, TransferState.RUNNING, 400, 70, updatedAt = now - 1_000),
                    task("up275b", TransferType.UPLOAD, TransferState.RUNNING, 200, 40, updatedAt = now - 1_000)
                )
            ),
            now - 1_000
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
        // vc234: overall progress derives from batch counts (none supplied
        // here), not the old unfinished-only byte ratio (150/600).
        assertEquals(0f, summary.overallProgress, 0.0001f)
    }

    @Test
    fun `summary of an idle state reports no progress and is not cancellable`() {
        // vc212: idle used to report overallProgress 1f ("complete"), which the
        // face rendered as a stale "100%" over an empty queue. Idle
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
        assertEquals(BubbleVisibility.SHOW, bubbleVisibility(true, false, true))
        assertEquals(BubbleVisibility.FACE, bubbleVisibility(true, false, false))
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
    fun `fullscreen hides the widget even when the user had it collapsed to the Show pill`() {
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
        // Partly inside: clamped into view, not reset. vc238 slice E: the
        // clamp also reserves the queued badge's top/right overhang, so
        // the extreme is the badge fully on screen, not the box alone.
        val partly = TransferBubbleLayout.sanitizePosition(BubbleOffset(390f, 10f), 400f, 800f)
        assertEquals(
            400f - TransferBubbleLayout.BUBBLE_SIZE_DP - TransferBubbleFit.BADGE_OVERHANG_DP,
            partly.x, 0.001f
        )
        assertEquals(TransferBubbleFit.BADGE_OVERHANG_DP, partly.y, 0.001f)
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

    // --- vc214: circular bubble restored — no dock, no pill, no hidden resting form ---
    //
    // Pranto rejected the vc211 edge-docked pill: the resting widget is the
    // full 64 dp circle again, at its free (user-parked) position. The six
    // vc211 dock tests are removed with the geometry they pinned
    // (dockedOffset / dockedPillOffset / DOCK_* no longer exist); these pins
    // hold the circular spec instead.

    @Test
    fun `resting bubble is the full circle at its free position`() {
        // The resting geometry is the vc210 circle: 64 dp, square footprint.
        assertEquals(64f, TransferBubbleLayout.BUBBLE_SIZE_DP, 0.001f)
        // A stored free position is applied as-is (sanitize only heals
        // corruption / out-of-window values): a mid-screen spot stays
        // mid-screen — nothing snaps it to an edge or shrinks it.
        val stored = TransferBubbleLayout.sanitizePosition(
            BubbleOffset(150f, 300f), 400f, 800f
        )
        assertEquals(BubbleOffset(150f, 300f), stored)
        // The default first-run spot is a free in-window position for the
        // full circle (inside the window, circle fully on screen).
        val def = TransferBubbleLayout.defaultOffset(400f, 800f)
        assertTrue(def.x >= 0f && def.x + TransferBubbleLayout.BUBBLE_SIZE_DP <= 400f)
        assertTrue(def.y >= 0f && def.y + TransferBubbleLayout.BUBBLE_SIZE_DP <= 800f)
    }

    @Test
    fun `a drag release keeps the free offset with no edge snap`() {
        // The shell persists the drag's final offset directly (vc210 path):
        // movedBy from the default spot to a mid-screen spot, and the value
        // that would be persisted is that spot itself — neither edge.
        val start = TransferBubbleLayout.defaultOffset(400f, 800f)
        val moved = TransferBubbleLayout.movedBy(start, -160f, -200f, 400f, 800f)
        assertTrue(moved.x > 0f && moved.x < 400f - TransferBubbleLayout.BUBBLE_SIZE_DP)
        assertEquals(moved, TransferBubbleLayout.sanitizePosition(moved, 400f, 800f))
        // And it round-trips: re-applying the persisted value on the next
        // launch lands the circle exactly where the user parked it.
        val reapplied = TransferBubbleLayout.sanitizePosition(moved, 400f, 800f)
        assertEquals(moved, reapplied)
    }


    @Test
    fun `store migrates family state once and clears family keys`() = runBlocking {
        val storeDispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        val scope = CoroutineScope(storeDispatcher + SupervisorJob())
        try {
            val dataStore = PreferenceDataStoreFactory.createWithPath(scope = scope) {
                File(folder.newFolder(), "settings.preferences_pb").toOkioPath()
            }
            // Seed vc263 family state: Capsule + Clean Card enabled,
            // Capsule hidden, Clean Card visible low-centre, green card.
            dataStore.edit { prefs ->
                prefs[AndroidTransferBubbleStore.KEY_FAMILY_ENABLED] =
                    "CLEAN_CARD,CAPSULE"
                prefs[AndroidTransferBubbleStore.KEY_FAMILY_PLACEMENTS] =
                    "CAPSULE=0.8,0.7,1;CLEAN_CARD=0.5,0.92,0"
                prefs[AndroidTransferBubbleStore.KEY_FAMILY_COLOURS] =
                    "CLEAN_CARD=4,0,0,AUTO"
            }
            val store = AndroidTransferBubbleStore(dataStore, scope)
            withTimeout(STORE_ROUND_TRIP_TIMEOUT_MS) {
                store.loaded.first { it }
            }
            // Visible Clean Card wins over hidden Capsule: strip,
            // shown, green.
            assertEquals(TransferWidgetStyle.BOTTOM_STRIP, store.widgetStyle())
            assertEquals(TransferWidgetColor.GREEN, store.widgetColor())
            assertFalse(store.hidden.value)
            assertTrue(store.isEnabled())
            // Family keys cleared so they cannot re-override.
            withTimeout(STORE_ROUND_TRIP_TIMEOUT_MS) {
                dataStore.data.first { prefs ->
                    prefs[AndroidTransferBubbleStore.KEY_FAMILY_ENABLED] == null &&
                        prefs[AndroidTransferBubbleStore.KEY_FAMILY_PLACEMENTS] == null &&
                        prefs[AndroidTransferBubbleStore.KEY_FAMILY_COLOURS] == null
                }
            }
            // Hidden persists, and turning the master switch on
            // shows the face again.
            store.setHidden(true)
            withTimeout(STORE_ROUND_TRIP_TIMEOUT_MS) {
                store.hidden.first { it }
            }
            val fresh = AndroidTransferBubbleStore(dataStore, scope)
            withTimeout(STORE_ROUND_TRIP_TIMEOUT_MS) {
                fresh.loaded.first { it }
                fresh.hidden.first { it }
            }
            fresh.setEnabled(true)
            assertFalse(fresh.hidden.value)
        } finally {
            scope.cancel()
            storeDispatcher.close()
        }
    }
}
