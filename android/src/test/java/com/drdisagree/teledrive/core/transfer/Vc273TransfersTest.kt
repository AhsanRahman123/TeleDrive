package com.drdisagree.teledrive.core.transfer

import com.drdisagree.teledrive.core.archive.ArchiveExtractionJobs
import com.drdisagree.teledrive.core.crypto.StreamCrypto
import com.drdisagree.teledrive.core.dispatchers.DispatcherProvider
import com.drdisagree.teledrive.core.files.AppStoragePaths
import com.drdisagree.teledrive.core.files.FileImporter
import com.drdisagree.teledrive.core.files.Hashing
import com.drdisagree.teledrive.core.files.ImportSource
import com.drdisagree.teledrive.core.files.ImportedFile
import com.drdisagree.teledrive.core.files.StorageInspector
import com.drdisagree.teledrive.core.files.WorkingCopyDecision
import com.drdisagree.teledrive.core.files.workingCopyDecision
import com.drdisagree.teledrive.core.media.ThumbnailStore
import com.drdisagree.teledrive.core.network.NetworkMonitor
import com.drdisagree.teledrive.core.network.NetworkStatus
import com.drdisagree.teledrive.core.power.PowerMonitor
import com.drdisagree.teledrive.core.telegram.RemoteDocument
import com.drdisagree.teledrive.core.telegram.TelegramClient
import com.drdisagree.teledrive.core.telegram.TelegramLimits
import com.drdisagree.teledrive.core.telegram.TelegramUploadEvent
import com.drdisagree.teledrive.core.telegram.UploadWaitReason
import com.drdisagree.teledrive.data.local.dao.FileDao
import com.drdisagree.teledrive.data.local.dao.FilePartDao
import com.drdisagree.teledrive.data.local.entity.FileEntity
import com.drdisagree.teledrive.data.local.entity.TransferEntity
import com.drdisagree.teledrive.data.remote.telegram.ManifestCodec
import com.drdisagree.teledrive.data.repository.ActiveChannel
import com.drdisagree.teledrive.data.repository.FolderPathResolver
import com.drdisagree.teledrive.data.repository.TransferRepositoryImpl
import com.drdisagree.teledrive.domain.model.BackupState
import com.drdisagree.teledrive.domain.model.FileCategory
import com.drdisagree.teledrive.domain.model.TransferState
import com.drdisagree.teledrive.domain.model.TransferTask
import com.drdisagree.teledrive.domain.model.TransferTotals
import com.drdisagree.teledrive.domain.model.TransferType
import com.drdisagree.teledrive.domain.model.UserPreferences
import com.drdisagree.teledrive.domain.repository.SettingsRepository
import com.drdisagree.teledrive.domain.usecase.ValidateUploadUseCase
import com.drdisagree.teledrive.presentation.platform.isUploadPickerHidden
import com.drdisagree.teledrive.presentation.transfers.TransferProgressSession
import com.drdisagree.teledrive.testing.FakeTransferDao
import com.drdisagree.teledrive.testing.unused
import java.io.File
import java.lang.reflect.Proxy
import java.nio.file.Files
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc273 slice C: transfers/uploads/notification/scroll/picker.
 * Timed mixed batch (big + small, max 6), resume/restart wake,
 * speed truth, monotonic percent, preparing counts, picker
 * system folders, working-copy gate, notification text.
 */
class Vc273TransfersTest {

    private val workDir: File = Files.createTempDirectory("vc273").toFile()

    // ------------------------------------------------------------ harness

    private class Settings(initial: UserPreferences) : SettingsRepository by unused() {
        private val state = MutableStateFlow(initial)
        override val preferences: Flow<UserPreferences> = state
        override suspend fun update(transform: (UserPreferences) -> UserPreferences) {
            state.value = transform(state.value)
        }
    }

    private class Network : NetworkMonitor {
        private val state = MutableStateFlow(NetworkStatus.UNMETERED)
        override val status: Flow<NetworkStatus> = state
        override fun currentStatus(): NetworkStatus = state.value
    }

    private class Power : PowerMonitor {
        private val state = MutableStateFlow(true)
        override val charging: Flow<Boolean> = state
        override fun isCharging(): Boolean = state.value
    }

    private class SessionTracker : BackupSessionTracker {
        override suspend fun refreshActive() = Unit
        override suspend fun refresh(sessionId: String?) = Unit
    }

    private class ResumeScheduler : BackupResumeScheduler {
        override fun resumeWhen(chargingOnly: Boolean, wifiOnly: Boolean) = Unit
    }

    private class NoThumbnails : ThumbnailStore {
        override suspend fun thumbnailBytes(fileId: String): ByteArray? = null
        override suspend fun uploadThumbnailFile(fileId: String): File? = null
    }

    /** Big file takes [bigMs], small files [smallMs]; records overlap. */
    private class TimedTelegram(
        private val bigMs: Long,
        private val smallMs: Long
    ) : TelegramClient by unused() {
        val starts = CopyOnWriteArrayList<String>()
        val finishes = CopyOnWriteArrayList<String>()
        val inFlight = AtomicInteger(0)
        val maxInFlight = AtomicInteger(0)

        override suspend fun getLimits(): TelegramLimits = TelegramLimits.REGULAR
        override suspend fun ensureStorageChat(knownChatId: Long?): Long =
            knownChatId ?: 1L

        override fun uploadDocument(
            chatId: Long,
            localPath: String,
            fileName: String,
            mimeType: String,
            caption: String,
            thumbnailPath: String?
        ): Flow<TelegramUploadEvent> = flow {
            val size = File(localPath).length()
            starts += fileName
            val now = inFlight.incrementAndGet()
            maxInFlight.updateAndGet { maxOf(it, now) }
            try {
                emit(TelegramUploadEvent.Progress(size / 2, size))
                delay(if (fileName.startsWith("big")) bigMs else smallMs)
                emit(TelegramUploadEvent.Progress(size, size))
                finishes += fileName
                emit(
                    TelegramUploadEvent.Completed(
                        RemoteDocument(
                            chatId = chatId,
                            messageId = 42L,
                            remoteFileId = "remote-$fileName",
                            uniqueFileId = "unique-$fileName",
                            fileName = fileName,
                            mimeType = mimeType,
                            sizeBytes = size,
                            caption = caption,
                            dateSeconds = 0
                        )
                    )
                )
            } finally {
                inFlight.decrementAndGet()
            }
        }
    }

    /**
     * vc274: the vc273 phone fault at the executor seam — bytes
     * reach 100%, Progress keeps repeating at the same byte
     * count, and Completed never arrives (the dropped
     * UpdateMessageSendSucceeded). The row must settle Failed
     * (uploadStalled), never sit RUNNING at 100% forever.
     */
    private class StuckAt100Telegram : TelegramClient by unused() {
        override suspend fun getLimits(): TelegramLimits = TelegramLimits.REGULAR
        override suspend fun ensureStorageChat(knownChatId: Long?): Long =
            knownChatId ?: 1L

        override fun uploadDocument(
            chatId: Long,
            localPath: String,
            fileName: String,
            mimeType: String,
            caption: String,
            thumbnailPath: String?
        ): Flow<TelegramUploadEvent> = flow {
            val size = File(localPath).length()
            emit(TelegramUploadEvent.Started(7L))
            while (true) {
                emit(TelegramUploadEvent.Progress(size, size))
                delay(100)
            }
        }
    }

    /**
     * vc283 guardian D1: queued behind another fast upload
     * for far longer than the stall watchdog (production:
     * >180 s queue at concurrency >= 2 while the upload ahead
     * runs; here stall=1.5 s, queue=4 s, same ratio shape),
     * then Connecting, progress, Completed. Must settle
     * COMPLETED, never stall-failed while queued.
     */
    private class QueuedBehindFastUploadTelegram :
        TelegramClient by unused() {
        override suspend fun getLimits(): TelegramLimits =
            TelegramLimits.REGULAR
        override suspend fun ensureStorageChat(
            knownChatId: Long?
        ): Long = knownChatId ?: 1L

        override fun uploadDocument(
            chatId: Long,
            localPath: String,
            fileName: String,
            mimeType: String,
            caption: String,
            thumbnailPath: String?
        ): Flow<TelegramUploadEvent> = flow {
            val size = File(localPath).length()
            emit(
                TelegramUploadEvent.Waiting(
                    UploadWaitReason.QueuedBehindFastUpload
                )
            )
            delay(4_000)
            emit(
                TelegramUploadEvent.Waiting(
                    UploadWaitReason.Connecting
                )
            )
            emit(TelegramUploadEvent.Progress(size, size))
            emit(
                TelegramUploadEvent.Completed(
                    RemoteDocument(
                        chatId = chatId,
                        messageId = 42L,
                        remoteFileId = "remote-$fileName",
                        uniqueFileId = "unique-$fileName",
                        fileName = fileName,
                        mimeType = mimeType,
                        sizeBytes = size,
                        caption = caption,
                        dateSeconds = 0
                    )
                )
            )
        }
    }

    /** vc274: direct-send shape — 100% then Completed settles. */
    private class CompletingTelegram : TelegramClient by unused() {
        override suspend fun getLimits(): TelegramLimits = TelegramLimits.REGULAR
        override suspend fun ensureStorageChat(knownChatId: Long?): Long =
            knownChatId ?: 1L

        override fun uploadDocument(
            chatId: Long,
            localPath: String,
            fileName: String,
            mimeType: String,
            caption: String,
            thumbnailPath: String?
        ): Flow<TelegramUploadEvent> = flow {
            val size = File(localPath).length()
            emit(TelegramUploadEvent.Started(7L))
            emit(TelegramUploadEvent.Progress(size, size))
            emit(
                TelegramUploadEvent.Completed(
                    RemoteDocument(
                        chatId = chatId,
                        messageId = 42L,
                        remoteFileId = "remote-$fileName",
                        uniqueFileId = "unique-$fileName",
                        fileName = fileName,
                        mimeType = mimeType,
                        sizeBytes = size,
                        caption = caption,
                        dateSeconds = 0
                    )
                )
            )
        }
    }

    private class UploadFileDao : FileDao by unused() {
        val files = ConcurrentHashMap<String, FileEntity>()
        override suspend fun byId(id: String): FileEntity? = files[id]
        override suspend fun upsert(file: FileEntity) {
            files[file.id] = file
        }
        override suspend fun setBackupState(id: String, state: BackupState) {
            files.computeIfPresent(id) { _, f -> f.copy(backupState = state) }
        }
        override suspend fun setBackupStateIfLocalOnly(id: String, state: BackupState) = Unit
        override suspend fun setRemoteMapping(
            id: String,
            chatId: Long?,
            messageId: Long?,
            remoteFileId: String?,
            remoteUniqueId: String?,
            state: BackupState,
            iconFileId: String?,
            modifiedAt: Long
        ) {
            files.computeIfPresent(id) { _, f ->
                f.copy(
                    chatId = chatId, messageId = messageId,
                    remoteFileId = remoteFileId, remoteUniqueId = remoteUniqueId,
                    backupState = state
                )
            }
        }
        override suspend fun setRemoteBase(id: String, remoteBase: String?) = Unit
        override suspend fun setLocalPath(id: String, localPath: String?) {
            files.computeIfPresent(id) { _, f -> f.copy(localPath = localPath) }
        }
        override suspend fun repairBackedUpStates(): Int = 0
        override suspend fun clearStaleQueuedStates(): Int = 0
        override suspend fun clearStaleFailedStates(): Int = 0
        override suspend fun deleteCancelledBackupEntries(): Int = 0
    }

    private object NoParts : FilePartDao by unused() {
        override suspend fun countOf(fileId: String): Int = 0
    }

    private class NotStagedImporter : FileImporter by unused() {
        override fun isStaged(path: String): Boolean = false
        override fun import(reference: String): ImportedFile? = null
        override fun expand(reference: String): List<ImportSource> = emptyList()
        override fun discard(imported: ImportedFile) = Unit
        override fun sweepOrphans(referencedPaths: Set<String>) = Unit
    }

    private fun paths(): AppStoragePaths = object : AppStoragePaths {
        override val filesDir: File = workDir
        override val cacheDir: File = workDir
        override val externalCacheDir: File? = null
        override val externalStorageRoot: File? = null
    }

    private fun drainer(
        dao: FakeTransferDao,
        fileDao: UploadFileDao,
        telegram: TelegramClient,
        settings: Settings,
        stallTimeoutMs: Long? = null
    ): TransferQueueDrainer {
        val codec = ManifestCodec(StreamCrypto(), unused())
        val thumbnails = NoThumbnails()
        val apkIcons = ApkIconUploader(
            telegram, unused(), StreamCrypto(), thumbnails, paths()
        )
        val executor = TransferExecutor(
            messages = Proxy.newProxyInstance(
                TransferErrorMessages::class.java.classLoader,
                arrayOf(TransferErrorMessages::class.java)
            ) { _, method, _ -> method.name } as TransferErrorMessages,
            storagePaths = paths(),
            telegramClient = telegram,
            transferDao = dao,
            fileDao = fileDao,
            fileRepository = unused(),
            backupDao = unused(),
            manifestCodec = codec,
            folderPathResolver = FolderPathResolver(
                unused(), ActiveChannel(settings), unused()
            ),
            thumbnailStore = thumbnails,
            streamCrypto = StreamCrypto(),
            wrappedKeyRepository = unused(),
            downloadWriter = unused(),
            fileImporter = NotStagedImporter(),
            settingsRepository = settings,
            filePartDao = NoParts,
            partUploader = PartUploader(
                paths(), telegram, NoParts, codec, StreamCrypto(), unused(),
                thumbnails, unused<DispatcherProvider>(), apkIcons
            ),
            partDownloader = PartDownloader(
                unused(), unused(), StreamCrypto(), unused(), unused()
            ),
            apkIconUploader = apkIcons,
            localCopyDeleter = unused()
        )
        // vc274: injected short stall timeout for the stuck test.
        if (stallTimeoutMs != null) executor.stallTimeoutMs = stallTimeoutMs
        return TransferQueueDrainer(
            transferDao = dao,
            fileDao = fileDao,
            transferExecutor = executor,
            backupSessionTracker = SessionTracker(),
            settingsRepository = settings,
            networkMonitor = Network(),
            powerMonitor = Power(),
            backupResumeScheduler = ResumeScheduler()
        )
    }

    private fun addUpload(
        fileDao: UploadFileDao,
        dao: FakeTransferDao,
        id: String,
        createdAt: Long
    ) = runBlocking {
        val source = File(workDir, "$id.bin").apply {
            writeBytes(ByteArray(8192) { 7 })
        }
        fileDao.files[id] = FileEntity(
            id = id,
            folderId = null,
            name = "$id.bin",
            sizeBytes = source.length(),
            mimeType = "application/octet-stream",
            category = FileCategory.OTHER,
            localPath = source.absolutePath,
            contentHash = Hashing.sha256(source),
            chatId = 1L,
            messageId = null,
            remoteFileId = null,
            remoteUniqueId = null,
            backupState = BackupState.NONE,
            partCount = 0,
            createdAt = createdAt,
            modifiedAt = createdAt,
            addedAt = createdAt
        )
        dao.upsert(
            TransferEntity(
                id = "t-$id",
                type = TransferType.UPLOAD,
                fileId = id,
                displayName = "$id.bin",
                localPath = null,
                chatId = 1L,
                messageId = null,
                remoteFileId = null,
                sizeBytes = source.length(),
                state = TransferState.QUEUED,
                createdAt = createdAt,
                updatedAt = createdAt
            )
        )
    }

    // ------------------------------------------------------------ tests

    @Test
    fun `timed mixed batch - smalls beside large vc282`() =
        runBlocking {
            val dao = FakeTransferDao()
            val fileDao = UploadFileDao()
            val telegram = TimedTelegram(bigMs = 2_500, smallMs = 200)
            val settings = Settings(UserPreferences(transferConcurrency = 6))
            // Big first, then seven small: queue order is FIFO.
            addUpload(fileDao, dao, "big", createdAt = 1)
            for (i in 1..7) addUpload(fileDao, dao, "small$i", createdAt = 1L + i)

            val startedAt = System.currentTimeMillis()
            drainer(dao, fileDao, telegram, settings).drain(
                isStopped = { false },
                onTerminalFailure = {}
            )
            val elapsed = System.currentTimeMillis() - startedAt

            // vc281 (upstream Android): one outgoing claimed
            // at a time, so the batch is serial — big plus
            // seven smalls in one lane, each starting the
            // moment the previous finishes. All eight
            // completed, none starved or stranded.
            for (id in listOf("big") + (1..7).map { "small$it" }) {
                assertEquals(
                    TransferState.COMPLETED, dao.byId("t-$id")!!.state
                )
            }
            assertTrue("elapsed ${elapsed}ms", elapsed < 6_500)
            // vc282: smalls move beside the large within
            // user max 6; big still finishes last.
            assertTrue(
                "max in flight ${telegram.maxInFlight.get()}",
                telegram.maxInFlight.get() > 1
            )
            assertEquals("big.bin", telegram.starts.first())
            assertEquals("big.bin", telegram.finishes.last())
            Unit
        }

    @Test
    fun `resume on a stuck running row requeues and restarts the worker`() = runBlocking {
        val dao = FakeTransferDao()
        dao.upsert(
            TransferEntity(
                id = "stuck",
                type = TransferType.UPLOAD,
                fileId = "f-stuck",
                displayName = "screen-recording.mp4",
                localPath = null,
                chatId = 1L,
                messageId = null,
                remoteFileId = null,
                sizeBytes = 3_000_000,
                state = TransferState.RUNNING,
                createdAt = 1,
                updatedAt = 1
            )
        )
        var resumes = 0
        val scheduler = object : TransferScheduler {
            override fun kick(allowMetered: Boolean) = Unit
            override fun rekick(allowMetered: Boolean) { resumes++ }
            override suspend fun pause() = Unit
            override fun resume(allowMetered: Boolean) { resumes++ }
            override fun isPauseHeld(): Boolean = false
        }
        val repository = TransferRepositoryImpl(
            transferDao = dao,
            fileDao = UploadFileDao(),
            telegramClient = unused(),
            transferScheduler = scheduler,
            settingsRepository = Settings(UserPreferences()),
            validateUpload = ValidateUploadUseCase(),
            storageInspector = StorageInspector(paths()),
            backupSessionTracker = SessionTracker(),
            archiveExtractionJobs = ArchiveExtractionJobs()
        )

        repository.resume("stuck")

        assertEquals(TransferState.QUEUED, dao.byId("stuck")!!.state)
        assertEquals(1, resumes)
        Unit
    }

    @Test
    fun `restart recovery requeues running rows and wakes the worker`() = runBlocking {
        val dao = FakeTransferDao()
        dao.upsert(
            TransferEntity(
                id = "orphan",
                type = TransferType.UPLOAD,
                fileId = "f-orphan",
                displayName = "orphan.bin",
                localPath = null,
                chatId = 1L,
                messageId = null,
                remoteFileId = null,
                sizeBytes = 10,
                state = TransferState.RUNNING,
                createdAt = 1,
                updatedAt = 1
            )
        )
        var resumes = 0
        var kicks = 0
        val scheduler = object : TransferScheduler {
            override fun kick(allowMetered: Boolean) { kicks++ }
            override fun rekick(allowMetered: Boolean) { resumes++ }
            override suspend fun pause() = Unit
            override fun resume(allowMetered: Boolean) { resumes++ }
            override fun isPauseHeld(): Boolean = false
        }
        val repository = TransferRepositoryImpl(
            transferDao = dao,
            fileDao = UploadFileDao(),
            telegramClient = unused(),
            transferScheduler = scheduler,
            settingsRepository = Settings(UserPreferences()),
            validateUpload = ValidateUploadUseCase(),
            storageInspector = StorageInspector(paths()),
            backupSessionTracker = SessionTracker(),
            archiveExtractionJobs = ArchiveExtractionJobs()
        )

        repository.recoverOrphanedTransfers()

        assertEquals(TransferState.QUEUED, dao.byId("orphan")!!.state)
        assertTrue("restart must wake expedited", resumes >= 1)
        Unit
    }

    @Test
    fun `speed truth is windowed and honest when bytes stop`() {
        // vc275: IslandTransferTruth deleted; the one truth
        // engine carries the same intent for every surface.
        val engine = TransferTruthEngine()
        fun row(bytes: Long, at: Long) = TransferTask(
            id = "a", type = TransferType.UPLOAD, fileId = "a",
            displayName = "f", sizeBytes = 10_000_000L,
            transferredBytes = bytes, state = TransferState.RUNNING,
            priority = 0, errorMessage = null,
            speedBytesPerSecond = 0L, createdAt = 0L,
            updatedAt = at, completedAt = null
        )
        assertEquals(
            0L,
            engine.update(listOf(row(0, 0)), 0, 1, 0)
                .aggregateSpeedBytesPerSecond
        )
        val moving = engine.update(
            listOf(row(1_000_000, 1_000)), 0, 1, 1_000
        )
        assertTrue(moving.aggregateSpeedBytesPerSecond > 0L)
        // vc276 Note 49: bytes stop — sustained speed decays
        // including the gap (1 MB over 3.6 s), never blank and
        // never the burst rate.
        val frozen = engine.update(
            listOf(row(1_000_000, 1_000)), 0, 1, 3_600
        )
        assertTrue(
            frozen.aggregateSpeedBytesPerSecond in
                200_000L..400_000L
        )
        assertTrue(frozen.aggregateEtaSeconds != null)
    }

    @Test
    fun `percent never walks backwards when a second batch lands`() {
        // vc276 Note 48: the vc275 latch was the false-100 bug;
        // percent is raw true over the grown denominator.
        val engine = TransferTruthEngine()
        fun row(id: String, bytes: Long) = TransferTask(
            id = id, type = TransferType.UPLOAD, fileId = id,
            displayName = "f", sizeBytes = 1_000L,
            transferredBytes = bytes, state = TransferState.RUNNING,
            priority = 0, errorMessage = null,
            speedBytesPerSecond = 0L, createdAt = 0L,
            updatedAt = 0L, completedAt = null
        )
        assertEquals(
            80,
            engine.update(listOf(row("a", 800)), 0, 1, 0)
                .aggregatePercent
        )
        val grown = engine.update(
            listOf(row("a", 800), row("b", 0)), 0, 2, 1_000
        )
        assertEquals(40, grown.aggregatePercent)
        // Idle resets for the next batch.
        engine.update(emptyList(), 2, 0, 2_000)
        assertEquals(
            5,
            engine.update(listOf(row("c", 50)), 0, 1, 3_000)
                .aggregatePercent
        )
    }

    @Test
    fun `preparing counts never dip while enqueue totals catch up`() {
        val session = TransferProgressSession()
        var counts = session.addPendingImports(74)
        assertEquals(74, counts.uploading.total)
        assertEquals(74, counts.uploading.left)
        // Nine files enqueue; the DB totals emission has not
        // landed yet, so unfinished still reads 0.
        repeat(9) { counts = session.pendingImportEnqueued() }
        assertEquals(74, counts.uploading.total)
        assertEquals(74, counts.uploading.left)
        // Totals catch up: 9 unfinished, 65 still preparing.
        counts = session.update(
            TransferTotals(
                uploadingTransferredBytes = 0,
                uploadingTotalBytes = 0,
                downloadingTransferredBytes = 0,
                downloadingTotalBytes = 0,
                uploadingUnfinishedCount = 9
            )
        )
        assertEquals(74, counts.uploading.total)
        assertEquals(74, counts.uploading.left)
        // A dropped preparing file truthfully leaves the batch.
        counts = session.pendingImportDropped()
        assertEquals(73, counts.uploading.total)
    }

    @Test
    fun `picker hides system folders when show hidden is off`() {
        for (name in listOf(
            "\$recycle_bin\$", "\$Trash\$", ".AD", "seprivate",
            ".trash-storage", "System Volume Information", ".hidden"
        )) {
            assertTrue(name, isUploadPickerHidden(File("/storage/emulated/0/$name")))
        }
        for (name in listOf("Download", "DCIM", "Movies", "seprivate-notes")) {
            assertFalse(name, isUploadPickerHidden(File("/storage/emulated/0/$name")))
        }
    }

    @Test
    fun `small working copy never waits behind a big one`() {
        val mb = 1024L * 1024
        // Growth far over cap, usable space tight but the small
        // file fits with the minimum reserve.
        val decision = workingCopyDecision(
            copiesBytes = 900 * mb,
            baselineBytes = 0,
            sourceSize = 3 * mb,
            usableBytes = 40 * mb,
            capBytes = 192 * mb,
            reserveBytes = 96 * mb,
            minReserveBytes = 16 * mb,
            noProgressMs = 0,
            noProgressLimitMs = 120_000
        )
        assertEquals(WorkingCopyDecision.READY, decision)
    }

    @Test
    fun `notification text carries percent size speed and time left`() {
        val content = transferNotificationContent(
            uploading = true,
            downloading = false,
            currentName = "screen-20261227.mp4",
            doneBytes = 193L * 1024 * 1024,
            totalBytes = 460L * 1024 * 1024,
            speedBytesPerSecond = 8_800_000,
            runningCount = 2,
            queuedCount = 0,
            doneCount = 0,
            totalCount = 2
        )
        assertEquals(41, content.percent)
        assertTrue(content.title.contains("Uploading 41%"))
        assertTrue(content.text.contains("screen-20261227.mp4"))
        assertTrue(content.text.contains("193.0 MB of 460.0 MB"))
        // vc275: speed + ETA live in the title (collapsed form).
        assertTrue(content.title.contains("/s"))
        assertTrue(content.title.contains("left"))
        assertTrue(content.text.contains("2 running"))
    }

    @Test
    fun `progress write gate bounds database writes`() {
        val gate = ProgressWriteGate()
        assertTrue(gate.shouldWrite(0, 1_000_000, 0))
        assertFalse(gate.shouldWrite(1_000, 1_000_000, 50))
        assertFalse(gate.shouldWrite(2_000, 1_000_000, 100))
        assertTrue(gate.shouldWrite(3_000, 1_000_000, 250))
        // A large chunk writes immediately.
        assertTrue(gate.shouldWrite(600_000, 1_000_000, 260))
        // Completion always writes.
        assertTrue(gate.shouldWrite(1_000_000, 1_000_000, 270))
    }

    @Test
    fun `vc274 upload stuck at 100 percent repeating progress settles failed not running`() =
        runBlocking {
            val dao = FakeTransferDao()
            val fileDao = UploadFileDao()
            // Retry count 0: production retries a stall failure
            // with backoff before the row reads FAILED; here the
            // terminal state itself is what must settle.
            val settings = Settings(
                UserPreferences(transferConcurrency = 1, transferRetryCount = 0)
            )
            addUpload(fileDao, dao, "stuck100", createdAt = 1)

            val settled = withTimeoutOrNull(10_000) {
                drainer(
                    dao, fileDao, StuckAt100Telegram(), settings,
                    stallTimeoutMs = 1_500
                ).drain(
                    isStopped = { false },
                    onTerminalFailure = {}
                )
                true
            }

            assertTrue(
                "drain never settled; row=${dao.byId("t-stuck100")}",
                settled == true
            )
            assertEquals(TransferState.FAILED, dao.byId("t-stuck100")!!.state)
            assertTrue(
                "error=${dao.byId("t-stuck100")!!.errorMessage}",
                dao.byId("t-stuck100")!!.errorMessage
                    ?.contains("UploadStalled") == true
            )
            Unit
        }

    @Test
    fun `vc274 upload reaching 100 percent then completed settles completed`() =
        runBlocking {
            val dao = FakeTransferDao()
            val fileDao = UploadFileDao()
            val settings = Settings(UserPreferences(transferConcurrency = 1))
            addUpload(fileDao, dao, "done100", createdAt = 1)

            val settled = withTimeoutOrNull(10_000) {
                drainer(dao, fileDao, CompletingTelegram(), settings).drain(
                    isStopped = { false },
                    onTerminalFailure = {}
                )
                true
            }

            assertTrue("drain never settled", settled == true)
            assertEquals(TransferState.COMPLETED, dao.byId("t-done100")!!.state)
            Unit
        }

    @Test
    fun `vc283 queued behind fast upload beyond stall timeout completes not stall-failed`() =
        runBlocking {
            val dao = FakeTransferDao()
            val fileDao = UploadFileDao()
            // Concurrency >= 2 is the D1 shape: two large
            // uploads admitted, one queues behind the other.
            val settings = Settings(
                UserPreferences(
                    transferConcurrency = 2,
                    transferRetryCount = 0
                )
            )
            addUpload(fileDao, dao, "queued1", createdAt = 1)
            addUpload(fileDao, dao, "queued2", createdAt = 2)

            val settled = withTimeoutOrNull(20_000) {
                drainer(
                    dao, fileDao,
                    QueuedBehindFastUploadTelegram(), settings,
                    stallTimeoutMs = 1_500
                ).drain(
                    isStopped = { false },
                    onTerminalFailure = {}
                )
                true
            }

            assertTrue(
                "drain never settled; rows=" +
                    "${dao.byId("t-queued1")} ${dao.byId("t-queued2")}",
                settled == true
            )
            assertEquals(
                TransferState.COMPLETED,
                dao.byId("t-queued1")!!.state
            )
            assertEquals(
                TransferState.COMPLETED,
                dao.byId("t-queued2")!!.state
            )
            Unit
        }
}
