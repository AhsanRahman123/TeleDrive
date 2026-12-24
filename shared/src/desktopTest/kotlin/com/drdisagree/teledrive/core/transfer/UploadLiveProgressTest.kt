package com.drdisagree.teledrive.core.transfer

import com.drdisagree.teledrive.core.crypto.StreamCrypto
import com.drdisagree.teledrive.core.dispatchers.DispatcherProvider
import com.drdisagree.teledrive.core.files.AppStoragePaths
import com.drdisagree.teledrive.core.files.DownloadWriter
import com.drdisagree.teledrive.core.files.FileImporter
import com.drdisagree.teledrive.core.files.ImportSource
import com.drdisagree.teledrive.core.files.ImportedFile
import com.drdisagree.teledrive.core.media.ThumbnailStore
import com.drdisagree.teledrive.core.network.NetworkStatus
import com.drdisagree.teledrive.core.telegram.RemoteDocument
import com.drdisagree.teledrive.core.telegram.TelegramClient
import com.drdisagree.teledrive.core.telegram.TelegramDownloadEvent
import com.drdisagree.teledrive.core.telegram.TelegramUploadEvent
import com.drdisagree.teledrive.data.local.entity.FileEntity
import com.drdisagree.teledrive.data.local.entity.TransferEntity
import com.drdisagree.teledrive.data.remote.telegram.ManifestCodec
import com.drdisagree.teledrive.data.repository.ActiveChannel
import com.drdisagree.teledrive.data.repository.FakeSettings
import com.drdisagree.teledrive.data.repository.FolderPathResolver
import com.drdisagree.teledrive.data.repository.SyncHarness
import com.drdisagree.teledrive.domain.model.BackupState
import com.drdisagree.teledrive.domain.model.FileCategory
import com.drdisagree.teledrive.domain.model.TransferStage
import com.drdisagree.teledrive.domain.model.TransferState
import com.drdisagree.teledrive.domain.model.TransferType
import com.drdisagree.teledrive.domain.model.UserPreferences
import com.drdisagree.teledrive.testing.unused
import java.io.File
import java.io.OutputStream
import java.nio.file.Files
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger
import kotlin.time.Duration.Companion.milliseconds
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc260 slice A: upload live progress.
 *
 * The field shape: several RUNNING rows sat at 0% while one moved.
 * Proven causes fixed here — preparation (hash/thumbnail/icon) ran
 * inside the claimed slot with no label, thumbnail generation on the
 * BACKGROUND lane could block the send unboundedly, and transferred
 * bytes were only persisted when the 1 s speed ticker completed, so
 * sub-second movement was discarded. These tests pin: bytes persist
 * on every progress event, PREPARING is shown then cleared at send,
 * the thumbnail wait is bounded, and drainer slots truly overlap at
 * concurrency 2/3/6 with queue order and refill intact.
 */
class UploadLiveProgressTest {

    private val harness = SyncHarness()
    private val database = harness.database
    private val transfers get() = database.transferDao()
    private val workDir: File = Files.createTempDirectory("live-progress").toFile()

    @After
    fun tearDown() {
        harness.close()
        workDir.deleteRecursively()
    }

    @Test
    fun `preparing stage shows during preparation then clears at send and bytes persist per event`() =
        runBlocking {
            recordFile("f1", size = 1_000)
            queueUpload("t1", "f1", createdAt = 1)
            transfers.setState("t1", TransferState.RUNNING, 2)

            val releaseSend = CompletableDeferred<Unit>()
            val telegram = object : TelegramClient by unused() {
                override fun uploadDocument(
                    chatId: Long, localPath: String, fileName: String,
                    mimeType: String, caption: String, thumbnailPath: String?
                ): Flow<TelegramUploadEvent> = flow {
                    emit(TelegramUploadEvent.Started(10))
                    releaseSend.await()
                    // A sub-second burst: all three events land well
                    // inside one 1 s ticker window.
                    emit(TelegramUploadEvent.Progress(100, 1_000))
                    emit(TelegramUploadEvent.Progress(200, 1_000))
                    emit(TelegramUploadEvent.Progress(300, 1_000))
                    delay(60_000)
                }
            }
            val thumbnails = object : ThumbnailStore {
                override suspend fun thumbnailBytes(fileId: String): ByteArray? = null
                override suspend fun uploadThumbnailFile(fileId: String): File? {
                    delay(600)
                    return null
                }
            }
            val running = async(Dispatchers.Default) {
                executor(telegram, thumbnails).execute(transfers.byId("t1")!!)
            }
            try {
                // During thumbnail preparation the row says PREPARING.
                val preparing = awaitRow("t1") { it.stage == TransferStage.PREPARING }
                assertEquals(0L, preparing.transferredBytes)

                // Send issued, no bytes yet: stage cleared (the row
                // reads "Waiting for Telegram…"), still zero bytes.
                val waiting = awaitRow("t1") { it.stage == null }
                assertEquals(TransferState.RUNNING, waiting.state)
                assertEquals(0L, waiting.transferredBytes)

                releaseSend.complete(Unit)
                // The burst's last value is persisted immediately, not
                // at the next 1 s ticker completion.
                val burst = withTimeout(900.milliseconds) {
                    awaitRow("t1") { it.transferredBytes == 300L }
                }
                assertEquals(300L, burst.transferredBytes)
            } finally {
                running.cancel()
            }
        }

    @Test
    fun `slow thumbnail generation does not block the send and queues after upload`() =
        runBlocking {
            recordFile("f1", size = 100)
            queueUpload("t1", "f1", createdAt = 1)
            transfers.setState("t1", TransferState.RUNNING, 2)

            val queuedAfter = ConcurrentLinkedQueue<String>()
            val thumbnails = object : ThumbnailStore {
                override suspend fun thumbnailBytes(fileId: String): ByteArray? = null
                override suspend fun uploadThumbnailFile(fileId: String): File? {
                    delay(60_000)
                    return null
                }

                override suspend fun enqueueAfterUpload(fileId: String) {
                    queuedAfter += fileId
                }
            }
            val telegram = completingTelegram()
            val startedAt = System.currentTimeMillis()
            val outcome = withTimeout(20.seconds) {
                executor(telegram, thumbnails).execute(transfers.byId("t1")!!)
            }
            val elapsed = System.currentTimeMillis() - startedAt
            assertEquals(TransferOutcome.Completed, outcome)
            // Bounded ~3 s wait, nowhere near the 60 s generation.
            assertTrue("elapsed ${elapsed}ms", elapsed < 10_000)
            assertEquals(listOf("f1"), queuedAfter.toList())
            val row = transfers.byId("t1")!!
            assertEquals(TransferState.COMPLETED, row.state)
            assertNull(row.stage)
        }

    @Test
    fun `download bytes persist on every progress event`() = runBlocking {
        val downloaded = File(workDir, "downloaded.bin").apply {
            writeBytes(ByteArray(1_000) { 3 })
        }
        recordFile("f1", size = 1_000, localPath = null, remoteFileId = "r1")
        transfers.upsert(
            TransferEntity(
                id = "t1", type = TransferType.DOWNLOAD, fileId = "f1",
                displayName = "f1.bin", localPath = null, chatId = null,
                messageId = null, remoteFileId = "r1", sizeBytes = 1_000,
                state = TransferState.RUNNING, createdAt = 1, updatedAt = 1
            )
        )
        val release = CompletableDeferred<Unit>()
        val telegram = object : TelegramClient by unused() {
            override fun downloadDocument(
                remoteFileId: String, chatId: Long?, messageId: Long?, queuePriority: Int
            ): Flow<TelegramDownloadEvent> = flow {
                emit(TelegramDownloadEvent.Progress(100, 1_000))
                emit(TelegramDownloadEvent.Progress(450, 1_000))
                release.await()
                emit(TelegramDownloadEvent.Completed(downloaded.absolutePath, 1_000))
            }

            override suspend fun deleteLocalCopy(remoteFileId: String) = Unit
        }
        val writer = object : DownloadWriter {
            override fun write(
                fileName: String, mimeType: String, folderPath: String?,
                body: (OutputStream) -> Unit
            ): String {
                val target = File(workDir, "saved-$fileName")
                target.outputStream().buffered().use(body)
                return target.absolutePath
            }

            override fun openPartial(
                fileName: String, mimeType: String, folderPath: String?, token: String?
            ) = null

            override fun freeBytes(folderPath: String?): Long? = null
        }
        val running = async(Dispatchers.Default) {
            executor(telegram, nullThumbnails(), writer).execute(transfers.byId("t1")!!)
        }
        // Inside the meter's settle/publish cadence, bytes are already
        // on the row.
        val burst = withTimeout(900.milliseconds) {
            awaitRow("t1") { it.transferredBytes == 450L }
        }
        assertEquals(450L, burst.transferredBytes)
        release.complete(Unit)
        assertEquals(TransferOutcome.Completed, withTimeout(10.seconds) { running.await() })
    }

    @Test
    fun `transferred bytes are monotonic and stage clears on state transitions`() =
        runBlocking {
            queueUpload("t1", "f1", createdAt = 1)
            transfers.setState("t1", TransferState.RUNNING, 2)
            transfers.setStage("t1", TransferStage.PREPARING, 3)
            transfers.updateTransferredBytes("t1", 500, 4)
            transfers.updateTransferredBytes("t1", 200, 5)
            var row = transfers.byId("t1")!!
            assertEquals(500L, row.transferredBytes)
            assertEquals(TransferStage.PREPARING, row.stage)

            // Pause clears the stage; a late preparation write cannot
            // resurrect it on the paused row.
            transfers.setState("t1", TransferState.PAUSED, 6)
            transfers.setStage("t1", TransferStage.PREPARING, 7)
            row = transfers.byId("t1")!!
            assertEquals(TransferState.PAUSED, row.state)
            assertNull(row.stage)
            // Progress writes do not land on a non-running row either.
            transfers.updateTransferredBytes("t1", 900, 8)
            assertEquals(500L, transfers.byId("t1")!!.transferredBytes)
        }

    @Test
    fun `drainer slots overlap at concurrency 2 3 and 6 with live bytes on several rows`() =
        runBlocking {
            for (concurrency in listOf(2, 3, 6)) {
                val count = concurrency * 2
                val ids = (1..count).map { "c$concurrency-$it" }
                ids.forEachIndexed { index, id ->
                    recordFile("f-$id", size = 1_000)
                    queueUpload(id, "f-$id", createdAt = index + 1L)
                }
                val active = AtomicInteger(0)
                val maxActive = AtomicInteger(0)
                val starts = ConcurrentLinkedQueue<String>()
                val lastCompletedAt = java.util.concurrent.atomic.AtomicLong(0)
                val telegram = object : TelegramClient by unused() {
                    override fun uploadDocument(
                        chatId: Long, localPath: String, fileName: String,
                        mimeType: String, caption: String, thumbnailPath: String?
                    ): Flow<TelegramUploadEvent> = flow {
                        val now = active.incrementAndGet()
                        maxActive.updateAndGet { maxOf(it, now) }
                        starts += fileName
                        try {
                            emit(TelegramUploadEvent.Started(1))
                            emit(TelegramUploadEvent.Progress(400, 1_000))
                            delay(300)
                            emit(TelegramUploadEvent.Progress(1_000, 1_000))
                            lastCompletedAt.set(System.currentTimeMillis())
                            emit(TelegramUploadEvent.Completed(document(fileName)))
                        } finally {
                            active.decrementAndGet()
                        }
                    }
                }
                val drainer = drainer(telegram, concurrency)
                val startedAt = System.currentTimeMillis()
                val draining = async(Dispatchers.Default) {
                    drainer.drain(isStopped = { false }, onTerminalFailure = {})
                }
                // Timed sample mid-drain: several rows RUNNING with
                // bytes already persisted, not one mover and the rest
                // at zero.
                var sampledLiveRows = 0
                while (!draining.isCompleted) {
                    val live = ids.mapNotNull { transfers.byId(it) }
                        .count { it.state == TransferState.RUNNING && it.transferredBytes > 0 }
                    sampledLiveRows = maxOf(sampledLiveRows, live)
                    delay(25)
                }
                draining.await()
                val elapsed = lastCompletedAt.get() - startedAt
                assertEquals(
                    "concurrency $concurrency max overlap",
                    concurrency, maxActive.get()
                )
                assertTrue(
                    "concurrency $concurrency sampled live rows $sampledLiveRows",
                    sampledLiveRows >= minOf(concurrency, 2)
                )
                // Two waves of ~300 ms, far under serial count*300 ms.
                assertTrue(
                    "concurrency $concurrency elapsed ${elapsed}ms",
                    elapsed < count * 300L
                )
                ids.forEach { id ->
                    assertEquals(TransferState.COMPLETED, transfers.byId(id)!!.state)
                }
                // First wave starts in queue order (FIFO by createdAt).
                assertEquals(
                    ids.take(concurrency).map { "f-$it.bin" }.toSet(),
                    starts.take(concurrency).toSet()
                )
            }
        }

    @Test
    fun `queue order is priority then FIFO and a freed slot refills immediately`() =
        runBlocking {
            recordFile("f-a", size = 100)
            recordFile("f-b", size = 100)
            recordFile("f-c", size = 100)
            queueUpload("t-a", "f-a", createdAt = 1, priority = 0)
            queueUpload("t-b", "f-b", createdAt = 2, priority = 0)
            queueUpload("t-c", "f-c", createdAt = 3, priority = 10)
            val starts = ConcurrentLinkedQueue<String>()
            val telegram = object : TelegramClient by unused() {
                override fun uploadDocument(
                    chatId: Long, localPath: String, fileName: String,
                    mimeType: String, caption: String, thumbnailPath: String?
                ): Flow<TelegramUploadEvent> = flow {
                    starts += fileName
                    emit(TelegramUploadEvent.Started(1))
                    delay(200)
                    emit(TelegramUploadEvent.Completed(document(fileName)))
                }
            }
            withTimeout(20.seconds) {
                drainer(telegram, concurrency = 2)
                    .drain(isStopped = { false }, onTerminalFailure = {})
            }
            // Priority first wave {c, a}; b refills the first freed slot.
            assertEquals(setOf("f-c.bin", "f-a.bin"), starts.take(2).toSet())
            assertEquals("f-b.bin", starts.elementAt(2))
        }

    // -- harness -------------------------------------------------------

    private fun document(fileName: String) = RemoteDocument(
        chatId = 1, messageId = fileName.hashCode().toLong() and 0xFFFF,
        remoteFileId = "r-$fileName", uniqueFileId = "u-$fileName",
        fileName = fileName, mimeType = "application/octet-stream",
        sizeBytes = 1_000, caption = "", dateSeconds = 1
    )

    private fun completingTelegram(): TelegramClient = object : TelegramClient by unused() {
        override fun uploadDocument(
            chatId: Long, localPath: String, fileName: String,
            mimeType: String, caption: String, thumbnailPath: String?
        ): Flow<TelegramUploadEvent> = flow {
            emit(TelegramUploadEvent.Started(1))
            emit(TelegramUploadEvent.Progress(100, 100))
            emit(TelegramUploadEvent.Completed(document(fileName)))
        }
    }

    private fun nullThumbnails(): ThumbnailStore = object : ThumbnailStore {
        override suspend fun thumbnailBytes(fileId: String): ByteArray? = null
        override suspend fun uploadThumbnailFile(fileId: String): File? = null
    }

    private suspend fun recordFile(
        id: String,
        size: Long,
        localPath: String? = File(workDir, "$id.bin").apply {
            writeBytes(ByteArray(size.toInt()) { 7 })
        }.absolutePath,
        remoteFileId: String? = null
    ) {
        database.fileDao().upsert(
            FileEntity(
                id = id, folderId = null, name = "$id.bin", sizeBytes = size,
                mimeType = "video/mp4", category = FileCategory.VIDEO,
                localPath = localPath, contentHash = null, chatId = 1,
                messageId = null, remoteFileId = remoteFileId,
                remoteUniqueId = remoteFileId?.let { "u-$it" },
                backupState = BackupState.QUEUED,
                createdAt = 1, modifiedAt = 1, addedAt = 1
            )
        )
    }

    private suspend fun queueUpload(
        id: String, fileId: String, createdAt: Long, priority: Int = 0
    ) {
        transfers.upsert(
            TransferEntity(
                id = id, type = TransferType.UPLOAD, fileId = fileId,
                displayName = "$fileId.bin", localPath = null, chatId = 1,
                messageId = null, remoteFileId = null, sizeBytes = 1_000,
                state = TransferState.QUEUED, priority = priority,
                createdAt = createdAt, updatedAt = createdAt
            )
        )
    }

    private suspend fun awaitRow(
        id: String, predicate: (TransferEntity) -> Boolean
    ): TransferEntity = withTimeout(15.seconds) {
        while (true) {
            val row = transfers.byId(id)!!
            if (predicate(row)) return@withTimeout row
            delay(20)
        }
        @Suppress("UNREACHABLE_CODE") transfers.byId(id)!!
    }

    private fun executor(
        telegram: TelegramClient,
        thumbnails: ThumbnailStore,
        writer: DownloadWriter = unused()
    ): TransferExecutor {
        val settings = FakeSettings(
            UserPreferences(storageChatId = 1, transferRetryCount = 0)
        )
        val codec = ManifestCodec(StreamCrypto(), unused())
        val paths = object : AppStoragePaths {
            override val filesDir: File = workDir
            override val cacheDir: File = workDir
            override val externalCacheDir: File? = null
            override val externalStorageRoot: File? = null
        }
        val dispatchers = object : DispatcherProvider {
            override val main = Dispatchers.Unconfined
            override val io = Dispatchers.IO
            override val default = Dispatchers.Default
        }
        val icons = ApkIconUploader(telegram, unused(), StreamCrypto(), thumbnails, paths)
        return TransferExecutor(
            messages = namedErrorMessages(),
            storagePaths = paths,
            telegramClient = telegram,
            transferDao = transfers,
            fileDao = database.fileDao(),
            fileRepository = object :
                com.drdisagree.teledrive.domain.repository.FileRepository by unused() {
                override suspend fun deleteLocalCopy(ids: List<String>) =
                    com.drdisagree.teledrive.core.common.AppResult.Success(
                        com.drdisagree.teledrive.core.files.LocalCleanup(deletedCount = 0)
                    )
            },
            backupDao = database.backupDao(),
            manifestCodec = codec,
            folderPathResolver = FolderPathResolver(
                database.folderDao(), ActiveChannel(settings),
                database.folderTombstoneDao()
            ),
            thumbnailStore = thumbnails,
            streamCrypto = StreamCrypto(),
            wrappedKeyRepository = unused(),
            downloadWriter = writer,
            fileImporter = object : FileImporter {
                override fun import(reference: String): ImportedFile? = null
                override fun expand(reference: String): List<ImportSource> =
                    listOf(ImportSource(reference, ""))
                override fun discard(imported: ImportedFile) = Unit
                override fun isStaged(path: String): Boolean = false
                override fun sweepOrphans(referencedPaths: Set<String>) = Unit
            },
            settingsRepository = settings,
            filePartDao = database.filePartDao(),
            partUploader = PartUploader(
                paths, telegram, database.filePartDao(), codec, StreamCrypto(),
                unused(), thumbnails, dispatchers, icons
            ),
            partDownloader = PartDownloader(
                telegram, database.filePartDao(), StreamCrypto(), unused(), dispatchers
            ),
            apkIconUploader = icons,
            localCopyDeleter = unused()
        )
    }

    private fun drainer(telegram: TelegramClient, concurrency: Int): TransferQueueDrainer {
        val settings = FakeSettings(
            UserPreferences(
                storageChatId = 1, transferRetryCount = 0,
                transferConcurrency = concurrency
            )
        )
        // Executor reads its own settings copy; concurrency lives in
        // the drainer's, which is the one under test.
        val exec = executor(telegram, nullThumbnails())
        return TransferQueueDrainer(
            transferDao = transfers,
            fileDao = database.fileDao(),
            transferExecutor = exec,
            backupSessionTracker = NoOpBackupSessionTracker(),
            settingsRepository = settings,
            networkMonitor = FakeNetworkMonitor(NetworkStatus.UNMETERED),
            powerMonitor = FakePowerMonitor(true),
            backupResumeScheduler = RecordingBackupResumeScheduler()
        )
    }
}
