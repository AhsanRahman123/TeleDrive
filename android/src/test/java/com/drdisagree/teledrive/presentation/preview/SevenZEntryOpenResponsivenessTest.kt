package com.drdisagree.teledrive.presentation.preview

import com.drdisagree.teledrive.domain.model.FileCategory
import java.io.File
import java.util.concurrent.Executors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.apache.commons.compress.archivers.sevenz.SevenZArchiveEntry
import org.apache.commons.compress.archivers.sevenz.SevenZMethod
import org.apache.commons.compress.archivers.sevenz.SevenZMethodConfiguration
import org.apache.commons.compress.archivers.sevenz.SevenZOutputFile
import org.junit.After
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
 * This test drives the REAL view model through its production entry
 * points (the [PreviewVmHarness] pattern: real resolver, real
 * LocalArchiveService, real readers) against a REAL solid-block 7z
 * fixture built in-test — many filler entries in one solid LZMA2 folder,
 * README.md last, so opening it pays the whole block prefix, exactly
 * like the field archive. Dispatchers.Main is a REAL single-thread
 * dispatcher standing in for the Android main thread, and a heartbeat
 * coroutine on it measures the worst stall while the tap-open runs:
 *
 *  1. the entry OPENS — the published preview is the README's text;
 *  2. the main thread stays responsive throughout — the worst heartbeat
 *     gap stays far below the 5 s ANR threshold while the load itself
 *     takes long enough that a main-thread extraction could not hide
 *     (the load-duration floor makes the gate self-validating: if the
 *     fixture ever stops being expensive, the test fails instead of
 *     passing vacuously);
 *  3. backing out mid-extraction (dismiss) also never stalls the main
 *     thread, publishes nothing, and the busy state clears.
 *
 * PLANTED FAILURE: on the vc205 code (extraction inline on the main
 * thread) test 1's heartbeat gap equals the whole solid-block decode
 * (seconds) and the gap assertion fails with the ANR signature; the
 * dismiss in test 2 cannot even be delivered until the decode ends.
 * Verified by running this test against the pre-fix tree — see the
 * vc206 slice report.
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

    @Before
    fun setUp() {
        Dispatchers.setMain(mainDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        mainExecutor.shutdownNow()
    }

    private val readmeText: String =
        "# TeleDrive Project\n\nvc206 solid 7z gate fixture readme.\n" +
            "UNIQUE-MARKER-206\n"

    /**
     * One solid LZMA2 folder: [fillerCount] seeded-random filler entries
     * (barely compressible, so decoding does real work per byte) with
     * README.md as the LAST entry — opening it decompresses-and-discards
     * the entire block prefix first, the field archive's shape.
     */
    private fun buildSolidFixture(fillerCount: Int, fillerBytes: Int): File {
        val file = File(folder.root, "TeleDrive Project.7z")
        val random = kotlin.random.Random(206)
        SevenZOutputFile(file).use { archive ->
            archive.setContentMethods(
                listOf(SevenZMethodConfiguration(SevenZMethod.LZMA2))
            )
            repeat(fillerCount) { index ->
                val data = ByteArray(fillerBytes)
                random.nextBytes(data)
                val entry = SevenZArchiveEntry()
                entry.name = "src/file-%04d.bin".format(index)
                entry.size = data.size.toLong()
                archive.putArchiveEntry(entry)
                archive.write(data)
                archive.closeArchiveEntry()
            }
            val entry = SevenZArchiveEntry()
            entry.name = "README.md"
            val bytes = readmeText.toByteArray()
            entry.size = bytes.size.toLong()
            archive.putArchiveEntry(entry)
            archive.write(bytes)
            archive.closeArchiveEntry()
        }
        return file
    }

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

    @Test
    fun `opening a text entry deep in a solid 7z renders it and never stalls the main thread`() =
        runVmTest {
            val fixture = buildSolidFixture(fillerCount = FILLER_COUNT, fillerBytes = FILLER_BYTES)
            val file = localSevenZFile(fixture)
            val viewModel = buildPreviewViewModel(file, folder.root)
            val contentJob = launch { viewModel.contentFor(file).collect {} }
            awaitPreviewCondition("the local 7z listing is stored") {
                viewModel.uiState.value.archiveListings[file.id]?.size == FILLER_COUNT + 1
            }
            val readmeIndex = FILLER_COUNT // README.md is the last entry.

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
            awaitPreviewCondition("the README text preview is published", timeoutMs = 120_000) {
                viewModel.uiState.value.archivePreview is ArchiveEntryPreview.Text
            }
            val loadMs = (System.nanoTime() - loadStart) / 1_000_000
            // Let the heartbeat record any stall the block caused before
            // reading its worst gap (a queued resume records the gap only
            // when it finally runs).
            val ticksAtPublish = heartbeat.ticks
            awaitPreviewCondition("the heartbeat ticked past the load") {
                heartbeat.ticks >= ticksAtPublish + 2
            }
            heartbeatJob.cancelAndJoin()
            contentJob.cancel()

            val preview = viewModel.uiState.value.archivePreview as ArchiveEntryPreview.Text
            assertTrue(
                "the published preview must be the tapped entry's own text",
                preview.text.contains("UNIQUE-MARKER-206")
            )
            assertTrue(
                "self-validation: the solid-block load must take at least " +
                    "${MIN_LOAD_MS} ms (took ${loadMs} ms) — a cheaper fixture " +
                    "could not convict a main-thread extraction",
                loadMs >= MIN_LOAD_MS
            )
            assertTrue(
                "the main thread must never stall: worst heartbeat gap was " +
                    "${heartbeat.maxGapMs} ms during a ${loadMs} ms load " +
                    "(ANR signature is a multi-second stall)",
                heartbeat.maxGapMs < MAX_GAP_MS
            )
        }

    @Test
    fun `dismissing mid-extraction never stalls the main thread and publishes nothing`() =
        runVmTest {
            val fixture = buildSolidFixture(fillerCount = FILLER_COUNT, fillerBytes = FILLER_BYTES)
            val file = localSevenZFile(fixture)
            val viewModel = buildPreviewViewModel(file, folder.root)
            val contentJob = launch { viewModel.contentFor(file).collect {} }
            awaitPreviewCondition("the local 7z listing is stored") {
                viewModel.uiState.value.archiveListings[file.id]?.size == FILLER_COUNT + 1
            }

            val heartbeat = Heartbeat()
            val heartbeatJob = launchHeartbeat(heartbeat)
            awaitPreviewCondition("the heartbeat is ticking on the main thread") {
                heartbeat.ticks >= 2
            }
            viewModel.onArchiveEntryTap(file, FILLER_COUNT)
            awaitPreviewCondition("the extraction is in flight (busy entry set)") {
                viewModel.uiState.value.archiveEntryBusyIndex != null
            }
            viewModel.dismissArchivePreview()
            awaitPreviewCondition("the busy state clears after dismiss", timeoutMs = 120_000) {
                viewModel.uiState.value.archiveEntryBusyIndex == null
            }
            // As in the open test: a stall is only recorded once the
            // heartbeat's queued resume finally runs, so wait for fresh
            // ticks before reading the worst gap.
            val ticksAtDismiss = heartbeat.ticks
            awaitPreviewCondition("the heartbeat ticked past the dismiss") {
                heartbeat.ticks >= ticksAtDismiss + 2
            }
            heartbeatJob.cancelAndJoin()
            contentJob.cancel()

            assertNull(
                "a dismissed load must never publish a preview",
                viewModel.uiState.value.archivePreview
            )
            assertTrue(
                "the main thread must never stall around a dismiss: worst " +
                    "heartbeat gap was ${heartbeat.maxGapMs} ms",
                heartbeat.maxGapMs < MAX_GAP_MS
            )
        }

    private companion object {
        const val HEARTBEAT_MS: Long = 25

        // 320 fillers x 256 KiB = 80 MiB of solid-block prefix before the
        // README — decode-dominated seconds on CI hardware, far past the
        // load floor below, while the fixture still builds in seconds.
        const val FILLER_COUNT: Int = 320
        const val FILLER_BYTES: Int = 256 * 1024

        /** A load cheaper than this cannot convict a main-thread extraction. */
        const val MIN_LOAD_MS: Long = 800

        /** Far above a healthy frame budget, far below the 5 s ANR line. */
        const val MAX_GAP_MS: Long = 1_000
    }
}
