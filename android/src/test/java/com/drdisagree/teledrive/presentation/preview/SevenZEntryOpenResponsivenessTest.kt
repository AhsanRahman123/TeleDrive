package com.drdisagree.teledrive.presentation.preview

import androidx.lifecycle.viewModelScope
import com.drdisagree.teledrive.core.archive.LocalArchiveFormat
import com.drdisagree.teledrive.core.archive.localArchiveReader
import com.drdisagree.teledrive.domain.model.FileCategory
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * vc206 — the ANR gate for 7z entry open (vc205 field note 6).
 *
 * Pranto's field failure: tapping README.md (15.4 KB) inside his 167 MB /
 * 4,636-file solid 7z froze the whole app until Android showed "isn't
 * responding". Root cause (code-proven): [PreviewViewModel.loadArchivePreview]
 * ran in viewModelScope — the MAIN thread — and called the extraction
 * inline. A local 7z extraction is a fully blocking solid-block decode
 * with no suspension point, and the remote 7z byte channel bridges its
 * reads with runBlocking (documented precondition: a background IO
 * thread). The main thread was occupied for the entire block decode.
 *
 * The fixture is a REAL solid-block 7z committed as a test resource
 * (`solid-7z-fixture.7z`, built with the 7-Zip CLI: 384 filler files +
 * a folder + `zz-readme.txt`, ALL in ONE solid LZMA2 block — verified
 * with `7zz l -slt`: every entry reports Block = 0; ~1.5 GiB unpacked
 * behind a 3.4 MB archive, the readme LAST in the block, so opening it
 * decompresses-and-discards the whole block prefix first, exactly like
 * the field archive). Commons Compress' own SevenZOutputFile cannot
 * build this — it writes one folder per entry (proven against its
 * 1.28 source and by listing), which is why the fixture is a resource
 * and not generated in-test.
 *
 * The test drives the REAL view model through its production entry
 * points (the [PreviewVmHarness] pattern: real resolver, real
 * LocalArchiveService, real readers). Dispatchers.Main is a REAL
 * single-thread dispatcher standing in for the Android main thread, and
 * a heartbeat coroutine on it measures the worst stall while the
 * tap-open runs. Assertions are RATIO-based so they hold on any
 * hardware speed: the load's own duration is measured, the fixture's
 * raw decode cost is calibrated with the production reader, and the
 * main thread's worst gap must stay under half the load time (on the
 * old code the gap EQUALS the load time — the ANR signature). A marker
 * task posted to the main thread mid-load must also run BEFORE the
 * preview publishes (on the old code it can only run after the blocked
 * load job vacates the thread — i.e. after the publish).
 *
 * PLANTED FAILURE: on the vc205 code (extraction inline on the main
 * thread) the heartbeat gap equals the whole solid-block decode and
 * the marker runs after the publish — both assertions fail. The reader
 * layer of this gate was verified standalone in the build VM (the
 * fixture's last entry extracts in ~1.2 s vs ~0.2 s for the first
 * entry through the production reader); the full VM gate runs in CI's
 * :android:testDebugUnitTest like the other PreviewVmHarness tests.
 */
class SevenZEntryOpenResponsivenessTest {

    @get:Rule
    val folder = TemporaryFolder()

    // A real single thread as "the Android main thread": unlike an
    // Unconfined test dispatcher, work queued here genuinely cannot run
    // while a blocking call occupies the thread — which is the whole
    // point of the gate.
    private val mainExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "sevenz-gate-main")
    }
    private val mainDispatcher = mainExecutor.asCoroutineDispatcher()

    // Every view model this class builds, registered so [tearDown] can
    // stop the class's own Main traffic deterministically (below).
    private val viewModels = mutableListOf<PreviewViewModel>()

    @Before
    fun setUp() {
        Dispatchers.setMain(mainDispatcher)
    }

    @After
    fun tearDown() {
        // vc210 CI flake (run 47559224805, 745 tests / 1 failed — this
        // class's dismiss test, in this method, after its body had
        // passed): resetMain() threw IllegalStateException
        // "Dispatchers.Main is used concurrently with setting it".
        // coroutines-test 1.11 stores the Main delegate in a
        // concurrency-guarded cell: a set (setMain/resetMain) throws if
        // any thread is inside a get at that instant, with the getter's
        // marker Throwable as the cause (TestMainDispatcher.kt:76).
        // The dismiss test legitimately leaves such a reader in flight:
        // dismissArchivePreview clears the busy index SYNCHRONOUSLY
        // while the cancelled load's blocking solid-block decode is
        // still unwinding on Dispatchers.IO, and that coroutine's
        // completion still posts a final resume to Main after the test
        // body has returned. Whether the read lands inside the reset's
        // check window is scheduling luck — the sibling test, which
        // waits for its load to publish (nothing left in flight),
        // passed in the same run. The remedy is the vc208 per-class
        // isolation shape (see TransfersSortMemoryTest): this class's
        // own Main consumers are stopped BEFORE the reset — view-model
        // scopes cancelled, then the class-owned main executor drained
        // — so no class-owned dispatch can race the write. No assertion
        // in either test is touched.
        for (viewModel in viewModels) {
            viewModel.viewModelScope.cancel()
        }
        mainExecutor.shutdownNow()
        mainExecutor.awaitTermination(MAIN_DRAIN_TIMEOUT_SECONDS, TimeUnit.SECONDS)
        Dispatchers.resetMain()
    }

    /** Copies the committed solid fixture out of the test resources. */
    private fun fixtureFile(): File {
        val target = File(folder.root, "TeleDrive Project.7z")
        val stream = javaClass.getResourceAsStream("/solid-7z-fixture.7z")
            ?: error("solid-7z-fixture.7z missing from test resources")
        stream.use { input -> target.outputStream().use { input.copyTo(it) } }
        return target
    }

    /**
     * The fixture's raw cost: extracting the readme (last entry, behind
     * the whole solid block) with the production reader on a background
     * thread. This is the number a main-thread extraction would stall
     * the UI for, measured — not assumed.
     */
    private fun measureFixtureDecodeMs(fixture: File): Long = runBlocking {
        withContext(Dispatchers.IO) {
            val reader = localArchiveReader(LocalArchiveFormat.SEVEN_Z)
            val listing = reader.list(fixture)
            assertEquals(FIXTURE_ENTRIES, listing.size)
            val start = System.nanoTime()
            reader.extract(fixture, listing.lastIndex, ByteArrayOutputStream())
            (System.nanoTime() - start) / 1_000_000
        }
    }

    private fun localSevenZFile(fixture: File) =
        previewDriveFile(
            id = "sevenz-1",
            name = "TeleDrive Project.7z",
            mimeType = "application/x-7z-compressed",
            category = FileCategory.ARCHIVE,
            sizeBytes = fixture.length()
        ).copy(
            // A LOCAL-only copy: no remote ids, so the resolver keeps the
            // listing local and the tap extracts through LocalArchiveService
            // (the remote twin of this defect is fixed by the same
            // withContext in loadArchivePreview; it cannot be driven here
            // without a Telegram byte source whose reads take real time).
            localPath = fixture.absolutePath,
            chatId = null,
            messageId = null,
            remoteFileId = null,
            remoteUniqueId = null
        )

    /** Worst gap (ms) a 25 ms heartbeat on Dispatchers.Main observed. */
    private class Heartbeat {
        @Volatile var maxGapMs: Long = 0
        @Volatile var ticks: Long = 0
    }

    private fun CoroutineScope.launchHeartbeat(heartbeat: Heartbeat): Job =
        launch(Dispatchers.Main) {
            var last = System.nanoTime()
            while (isActive) {
                delay(HEARTBEAT_MS)
                val now = System.nanoTime()
                val gapMs = (now - last) / 1_000_000
                if (gapMs > heartbeat.maxGapMs) heartbeat.maxGapMs = gapMs
                heartbeat.ticks++
                last = now
            }
        }

    @Test
    fun `opening a text entry deep in a solid 7z renders it and never stalls the main thread`() =
        runVmTest {
            val fixture = fixtureFile()
            val decodeMs = measureFixtureDecodeMs(fixture)
            assertTrue(
                "self-validation: the fixture's solid-block decode must cost " +
                    "at least $MIN_DECODE_MS ms (measured $decodeMs ms) — a " +
                    "cheaper fixture could not convict a main-thread extraction",
                decodeMs >= MIN_DECODE_MS
            )
            val file = localSevenZFile(fixture)
            val viewModel = buildPreviewViewModel(file, folder.root)
            viewModels += viewModel
            val contentJob = launch { viewModel.contentFor(file).collect {} }
            awaitPreviewCondition("the local 7z listing is stored") {
                viewModel.uiState.value.archiveListings[file.id]?.size == FIXTURE_ENTRIES
            }
            val readmeIndex = FIXTURE_ENTRIES - 1 // zz-readme.txt is the last entry.

            val heartbeat = Heartbeat()
            val heartbeatJob = launchHeartbeat(heartbeat)
            // The heartbeat must be PROVABLY ticking on the main thread
            // before the tap: if its clock only started after a block
            // ended, the stall it exists to measure would be invisible.
            awaitPreviewCondition("the heartbeat is ticking on the main thread") {
                heartbeat.ticks >= 2
            }
            val loadStart = System.nanoTime()
            viewModel.onArchiveEntryTap(file, readmeIndex)
            // A marker posted to the main thread while the load is in
            // flight: on a healthy main thread it runs almost at once,
            // long before the IO extraction lands; on the vc205 code it
            // is stuck behind the blocked load job and can only run
            // after that job — publish included — has finished.
            awaitPreviewCondition("the extraction is in flight (busy entry set)") {
                viewModel.uiState.value.archiveEntryBusyIndex != null
            }
            val markerRan = java.util.concurrent.atomic.AtomicBoolean(false)
            val markerJob = launch(Dispatchers.Main) { markerRan.set(true) }
            var markerBeforePublish = false
            awaitPreviewCondition("the README text preview is published", timeoutMs = 120_000) {
                if (markerRan.get() && viewModel.uiState.value.archivePreview == null) {
                    markerBeforePublish = true
                }
                viewModel.uiState.value.archivePreview is ArchiveEntryPreview.Text
            }
            val loadMs = (System.nanoTime() - loadStart) / 1_000_000
            // Let the heartbeat record any stall the load caused before
            // reading its worst gap (a queued resume records the gap
            // only when it finally runs).
            val ticksAtPublish = heartbeat.ticks
            awaitPreviewCondition("the heartbeat ticked past the load") {
                heartbeat.ticks >= ticksAtPublish + 2
            }
            heartbeatJob.cancelAndJoin()
            markerJob.cancel()
            contentJob.cancel()

            val preview = viewModel.uiState.value.archivePreview as ArchiveEntryPreview.Text
            assertTrue(
                "the published preview must be the tapped entry's own text",
                preview.text.contains("UNIQUE-MARKER-206")
            )
            assertTrue(
                "a main-thread task posted mid-load must run BEFORE the " +
                    "preview publishes (it ran after — the main thread was " +
                    "occupied by the extraction itself)",
                markerBeforePublish
            )
            assertTrue(
                "the main thread must never stall: worst heartbeat gap was " +
                    "${heartbeat.maxGapMs} ms during a $loadMs ms load " +
                    "(fixture decode $decodeMs ms; on the old code the gap " +
                    "equals the whole decode — the ANR signature)",
                heartbeat.maxGapMs < loadMs / 2
            )
        }

    @Test
    fun `dismissing mid-extraction never stalls the main thread and publishes nothing`() =
        runVmTest {
            val fixture = fixtureFile()
            val decodeMs = measureFixtureDecodeMs(fixture)
            val file = localSevenZFile(fixture)
            val viewModel = buildPreviewViewModel(file, folder.root)
            viewModels += viewModel
            val contentJob = launch { viewModel.contentFor(file).collect {} }
            awaitPreviewCondition("the local 7z listing is stored") {
                viewModel.uiState.value.archiveListings[file.id]?.size == FIXTURE_ENTRIES
            }

            val heartbeat = Heartbeat()
            val heartbeatJob = launchHeartbeat(heartbeat)
            awaitPreviewCondition("the heartbeat is ticking on the main thread") {
                heartbeat.ticks >= 2
            }
            viewModel.onArchiveEntryTap(file, FIXTURE_ENTRIES - 1)
            awaitPreviewCondition("the extraction is in flight (busy entry set)") {
                viewModel.uiState.value.archiveEntryBusyIndex != null
            }
            viewModel.dismissArchivePreview()
            awaitPreviewCondition("the busy state clears after dismiss", timeoutMs = 120_000) {
                viewModel.uiState.value.archiveEntryBusyIndex == null
            }
            // A marker posted right after the dismiss must run promptly
            // — within half the fixture's decode cost. On the vc205 code
            // the main thread is still inside the extraction at this
            // point, so the marker waits out the remaining decode.
            val markerRan = java.util.concurrent.atomic.AtomicBoolean(false)
            val markerStart = System.nanoTime()
            val markerJob = launch(Dispatchers.Main) { markerRan.set(true) }
            awaitPreviewCondition("the post-dismiss main-thread marker runs", timeoutMs = 120_000) {
                markerRan.get()
            }
            val markerDelayMs = (System.nanoTime() - markerStart) / 1_000_000
            val ticksAtDismiss = heartbeat.ticks
            awaitPreviewCondition("the heartbeat ticked past the dismiss") {
                heartbeat.ticks >= ticksAtDismiss + 2
            }
            heartbeatJob.cancelAndJoin()
            markerJob.cancel()
            contentJob.cancel()

            assertNull(
                "a dismissed load must never publish a preview",
                viewModel.uiState.value.archivePreview
            )
            assertTrue(
                "the main thread must answer promptly after a dismiss: the " +
                    "marker waited $markerDelayMs ms (fixture decode " +
                    "$decodeMs ms; on the old code it waits out the decode)",
                markerDelayMs < decodeMs / 2
            )
            assertTrue(
                "the main thread must never stall around a dismiss: worst " +
                    "heartbeat gap was ${heartbeat.maxGapMs} ms (fixture " +
                    "decode $decodeMs ms)",
                heartbeat.maxGapMs < decodeMs / 2
            )
        }

    private companion object {
        const val HEARTBEAT_MS: Long = 25

        /** Bound for draining the class's main executor in [tearDown]. */
        const val MAIN_DRAIN_TIMEOUT_SECONDS: Long = 5

        /** Folder + 384 fillers + zz-readme.txt, per the fixture doc above. */
        const val FIXTURE_ENTRIES: Int = 386

        /** A fixture cheaper than this cannot convict a main-thread extraction. */
        // Fixture-validity floor only: the decode must be an order of
        // magnitude above the ~4 ms signature of a NON-solid fixture
        // (the trap this fixture exists to avoid) and at least two
        // heartbeat periods, so a main-thread extraction would leave a
        // measurable stall. The conviction itself is ratio-based (gap
        // vs the load's own duration) and machine-independent; an
        // absolute floor sized for one machine's speed false-fires on
        // faster CI runners (vc206 CI attempt 3: the runner decoded
        // below the original 200 ms floor while the ratio assertions
        // themselves were never reached).
        const val MIN_DECODE_MS: Long = 50
    }
}
