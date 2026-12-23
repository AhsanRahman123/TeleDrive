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
import com.drdisagree.teledrive.core.media.ThumbnailStore
import com.drdisagree.teledrive.core.network.NetworkMonitor
import com.drdisagree.teledrive.core.network.NetworkStatus
import com.drdisagree.teledrive.core.power.PowerMonitor
import com.drdisagree.teledrive.core.telegram.RemoteDocument
import com.drdisagree.teledrive.core.telegram.TelegramClient
import com.drdisagree.teledrive.core.telegram.TelegramException
import com.drdisagree.teledrive.core.telegram.TelegramLimits
import com.drdisagree.teledrive.core.telegram.TelegramUploadEvent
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
import com.drdisagree.teledrive.domain.model.TransferTotals
import com.drdisagree.teledrive.domain.model.TransferType
import com.drdisagree.teledrive.domain.model.UserPreferences
import com.drdisagree.teledrive.domain.repository.SettingsRepository
import com.drdisagree.teledrive.domain.usecase.ValidateUploadUseCase
import com.drdisagree.teledrive.presentation.transfers.TransfersUiState
import com.drdisagree.teledrive.presentation.transfers.summarizeTransfers
import com.drdisagree.teledrive.presentation.transfers.transferHeaderCounts
import com.drdisagree.teledrive.domain.model.TransferTask
import com.drdisagree.teledrive.testing.FakeTransferDao
import com.drdisagree.teledrive.testing.unused
import java.io.File
import java.lang.reflect.Proxy
import java.nio.file.Files
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc189 Note 17 regression tests (diagnosis §7):
 *
 *  1. POISONED PREPARATION (core, planted failure): a thumbnail-preparation
 *     step that throws a plain RuntimeException for file B only must fail
 *     ONLY B; A and C complete and the drain returns normally. On the
 *     pre-fix code this test is RED BY DESIGN: B's throw escapes
 *     TransferExecutor.execute(), cancels the whole coroutineScope drain,
 *     the recovery requeues RUNNING→QUEUED and A/C never complete.
 *  2. Executor boundary: preparation throwing TelegramException and
 *     IllegalStateException both become TransferOutcome.Failed, never a throw.
 *  3. resume(id) on a QUEUED row kicks the worker exactly once (L6).
 *  4. Counter purity: stale RUNNING rows still count as running; upload rows
 *     never produce the word "downloading" (L8/L9).
 *  5. Totals source: summarizeTransfers uses the DB aggregate, not the
 *     capped section lists (L10).
 */
class TransferNote17RegressionTest {

    private val workDir: File = Files.createTempDirectory("note17").toFile()

    // ------------------------------------------------------------ harness

    private class N17Settings(initial: UserPreferences) : SettingsRepository by unused() {
        private val state = MutableStateFlow(initial)
        override val preferences: Flow<UserPreferences> = state
        override suspend fun update(transform: (UserPreferences) -> UserPreferences) {
            state.value = transform(state.value)
        }
    }

    private class N17Network : NetworkMonitor {
        private val state = MutableStateFlow(NetworkStatus.UNMETERED)
        override val status: Flow<NetworkStatus> = state
        override fun currentStatus(): NetworkStatus = state.value
    }

    private class N17Power : PowerMonitor {
        private val state = MutableStateFlow(true)
        override val charging: Flow<Boolean> = state
        override fun isCharging(): Boolean = state.value
    }

    private class N17SessionTracker : BackupSessionTracker {
        override suspend fun refreshActive() = Unit
        override suspend fun refresh(sessionId: String?) = Unit
    }

    private class N17ResumeScheduler : BackupResumeScheduler {
        override fun resumeWhen(chargingOnly: Boolean, wifiOnly: Boolean) = Unit
    }

    /** Throws a plain RuntimeException in preparation for [poisoned] file ids only. */
    private class PoisonThumbnailStore(private val poisoned: Set<String>) : ThumbnailStore {
        override suspend fun thumbnailBytes(fileId: String): ByteArray? = null
        override suspend fun uploadThumbnailFile(fileId: String): File? {
            if (fileId in poisoned) throw RuntimeException("poisoned thumbnail prep for $fileId")
            return null
        }
    }

    private class UploadTelegram : TelegramClient by unused() {
        override suspend fun getLimits(): TelegramLimits = TelegramLimits.REGULAR
        override suspend fun ensureStorageChat(knownChatId: Long?): Long = knownChatId ?: 1L
        override fun uploadDocument(
            chatId: Long,
            localPath: String,
            fileName: String,
            mimeType: String,
            caption: String,
            thumbnailPath: String?
        ): Flow<TelegramUploadEvent> = flow {
            val size = File(localPath).length()
            emit(TelegramUploadEvent.Progress(size, size))
            // Healthy uploads take a moment, so on the PRE-FIX code the
            // poisoned file's preparation throw (immediate) deterministically
            // lands while a sibling is still in flight and cancels it — the
            // planted-failure red state, not a race.
            delay(300)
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
    }

    private object N17FilePartDao : FilePartDao by unused() {
        override suspend fun countOf(fileId: String): Int = 0
    }

    private class NotStagedImporter : FileImporter by unused() {
        override fun isStaged(path: String): Boolean = false
        override fun import(reference: String): ImportedFile? = null
        override fun expand(reference: String): List<ImportSource> = emptyList()
        override fun discard(imported: ImportedFile) = Unit
        override fun sweepOrphans(referencedPaths: Set<String>) = Unit
    }

    private fun n17Paths(): AppStoragePaths = object : AppStoragePaths {
        override val filesDir: File = workDir
        override val cacheDir: File = workDir
        override val externalCacheDir: File? = null
        override val externalStorageRoot: File? = null
    }

    private fun executor(
        dao: FakeTransferDao,
        fileDao: UploadFileDao,
        telegram: TelegramClient,
        thumbnails: ThumbnailStore,
        settings: N17Settings
    ): TransferExecutor {
        val codec = ManifestCodec(StreamCrypto(), unused())
        val apkIcons = ApkIconUploader(telegram, unused(), StreamCrypto(), thumbnails, n17Paths())
        return TransferExecutor(
            messages = n17Messages(),
            storagePaths = n17Paths(),
            telegramClient = telegram,
            transferDao = dao,
            fileDao = fileDao,
            fileRepository = unused(),
            backupDao = unused(),
            manifestCodec = codec,
            folderPathResolver = FolderPathResolver(unused(), ActiveChannel(settings), unused()),
            thumbnailStore = thumbnails,
            streamCrypto = StreamCrypto(),
            wrappedKeyRepository = unused(),
            downloadWriter = unused(),
            fileImporter = NotStagedImporter(),
            settingsRepository = settings,
            filePartDao = N17FilePartDao,
            partUploader = PartUploader(
                n17Paths(), telegram, N17FilePartDao, codec, StreamCrypto(), unused(),
                thumbnails, unused<DispatcherProvider>(), apkIcons
            ),
            partDownloader = PartDownloader(unused(), unused(), StreamCrypto(), unused(), unused()),
            apkIconUploader = apkIcons,
            localCopyDeleter = unused()
        )
    }

    private fun addUpload(
        fileDao: UploadFileDao,
        dao: FakeTransferDao,
        id: String,
        createdAt: Long
    ) = runBlocking {
        val source = File(workDir, "$id.apk").apply { writeBytes(ByteArray(4096) { 3 }) }
        fileDao.files[id] = FileEntity(
            id = id,
            folderId = null,
            name = "$id.apk",
            sizeBytes = source.length(),
            mimeType = "application/vnd.android.package-archive",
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
                displayName = "$id.apk",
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
    fun `poisoned preparation fails only that transfer and the drain continues`() = runBlocking {
        val dao = FakeTransferDao()
        val fileDao = UploadFileDao()
        val settings = N17Settings(UserPreferences(transferRetryCount = 0, transferConcurrency = 2))
        val telegram = UploadTelegram()
        val thumbnails = PoisonThumbnailStore(poisoned = setOf("b"))
        addUpload(fileDao, dao, "a", createdAt = 1)
        addUpload(fileDao, dao, "b", createdAt = 2)
        addUpload(fileDao, dao, "c", createdAt = 3)

        val drainer = TransferQueueDrainer(
            transferDao = dao,
            fileDao = fileDao,
            transferExecutor = executor(dao, fileDao, telegram, thumbnails, settings),
            backupSessionTracker = N17SessionTracker(),
            settingsRepository = settings,
            networkMonitor = N17Network(),
            powerMonitor = N17Power(),
            backupResumeScheduler = N17ResumeScheduler()
        )

        val terminalFailures = mutableListOf<String>()
        val result = drainer.drain(
            isStopped = { false },
            onTerminalFailure = { terminalFailures += it.id }
        )

        assertEquals(TransferDrainResult.COMPLETED, result)
        assertEquals(TransferState.COMPLETED, dao.byId("t-a")!!.state)
        assertEquals(TransferState.COMPLETED, dao.byId("t-c")!!.state)
        val b = dao.byId("t-b")!!
        assertEquals(TransferState.FAILED, b.state)
        assertTrue(
            "B must carry a visible error, was: ${b.errorMessage}",
            b.errorMessage?.contains("poisoned thumbnail prep") == true
        )
        // Exactly one terminal-failure notification: B's, once (no double writes).
        assertEquals(listOf("t-b"), terminalFailures)
        Unit
    }

    @Test
    fun `executor converts telegram and runtime preparation failures to Failed outcomes`() =
        runBlocking {
            val dao = FakeTransferDao()
            val fileDao = UploadFileDao()
            val settings = N17Settings(UserPreferences(transferRetryCount = 0))
            addUpload(fileDao, dao, "x", createdAt = 1)
            // The executor is only ever invoked on a RUNNING row in
            // production: TransferQueueDrainer sets RUNNING (its
            // setState call) immediately before execute(). Present the row
            // the same way here — a still-QUEUED row is a preempted job to
            // the executor's preparation checkControl poll, which converts
            // it to Paused before any preparation step runs, so the two
            // failure conversions below would never be exercised.
            dao.setState("t-x", TransferState.RUNNING, System.currentTimeMillis())
            val row = dao.byId("t-x")!!

            // TelegramException during preparation (thumbnail step).
            val telegramThrowing = object : ThumbnailStore {
                override suspend fun thumbnailBytes(fileId: String): ByteArray? = null
                override suspend fun uploadThumbnailFile(fileId: String): File? =
                    throw TelegramException(400, "chat resolution blew up", retryAfterSeconds = 7)
            }
            val outcome1 = executor(dao, fileDao, UploadTelegram(), telegramThrowing, settings)
                .execute(row)
            assertTrue(outcome1 is TransferOutcome.Failed)
            assertEquals("chat resolution blew up", (outcome1 as TransferOutcome.Failed).message)
            assertEquals(7, outcome1.retryAfterSeconds)

            // IllegalStateException during preparation.
            val stateThrowing = object : ThumbnailStore {
                override suspend fun thumbnailBytes(fileId: String): ByteArray? = null
                override suspend fun uploadThumbnailFile(fileId: String): File? =
                    throw IllegalStateException("icon decoder exploded")
            }
            val outcome2 = executor(dao, fileDao, UploadTelegram(), stateThrowing, settings)
                .execute(row)
            assertTrue(outcome2 is TransferOutcome.Failed)
            assertEquals("icon decoder exploded", (outcome2 as TransferOutcome.Failed).message)
            Unit
        }

    @Test
    fun `vc259 resume on a queued row restarts the worker exactly once`() = runBlocking {
        val dao = FakeTransferDao()
        dao.upsert(
            TransferEntity(
                id = "q1",
                type = TransferType.UPLOAD,
                fileId = "f-q1",
                displayName = "q1.apk",
                localPath = null,
                chatId = 1L,
                messageId = null,
                remoteFileId = null,
                sizeBytes = 10,
                state = TransferState.QUEUED,
                createdAt = 1,
                updatedAt = 1
            )
        )
        var kicks = 0
        var resumes = 0
        val scheduler = object : com.drdisagree.teledrive.core.transfer.TransferScheduler {
            override fun kick(allowMetered: Boolean) { kicks++ }
            override fun rekick(allowMetered: Boolean) { resumes++ }
            override suspend fun pause() = Unit
            override fun resume(allowMetered: Boolean) { resumes++ }
            override fun isPauseHeld(): Boolean = false
        }
        val fileDao = object : FileDao by unused() {
            override suspend fun setBackupStateIfLocalOnly(id: String, state: BackupState) = Unit
            override suspend fun repairBackedUpStates(): Int = 0
            override suspend fun clearStaleQueuedStates(): Int = 0
            override suspend fun clearStaleFailedStates(): Int = 0
            override suspend fun deleteCancelledBackupEntries(): Int = 0
        }
        val repository = TransferRepositoryImpl(
            transferDao = dao,
            fileDao = fileDao,
            telegramClient = unused(),
            transferScheduler = scheduler,
            settingsRepository = N17Settings(UserPreferences()),
            validateUpload = ValidateUploadUseCase(),
            storageInspector = StorageInspector(n17Paths()),
            backupSessionTracker = N17SessionTracker(),
            archiveExtractionJobs = ArchiveExtractionJobs()
        )

        repository.resume("q1")

        // vc259: explicit Play releases any stale hold and restarts
        // the worker (resume), it does not drop a kick that a hold
        // would swallow.
        assertEquals(0, kicks)
        assertEquals("QUEUED resume must restart the worker", 1, resumes)
        assertEquals(TransferState.QUEUED, dao.byId("q1")!!.state)
        Unit
    }

    @Test
    fun `header counts are state-only and never label uploads as downloading`() {
        fun task(id: String, type: TransferType, state: TransferState, updatedAt: Long) =
            TransferTask(
                id = id, type = type, fileId = "f-$id", displayName = id,
                sizeBytes = 100, transferredBytes = 0, state = state, priority = 0,
                errorMessage = null, speedBytesPerSecond = 0,
                createdAt = 0, updatedAt = updatedAt, completedAt = null
            )
        // A RUNNING upload whose last progress write is ancient: the old
        // staleness split would have reclassified it as "waiting".
        val counts = transferHeaderCounts(
            listOf(
                task("up", TransferType.UPLOAD, TransferState.RUNNING, updatedAt = 0),
                task("q1", TransferType.UPLOAD, TransferState.QUEUED, updatedAt = 0),
                task("q2", TransferType.BACKUP, TransferState.QUEUED, updatedAt = 0)
            )
        )
        assertEquals(1, counts.uploading)
        assertEquals(0, counts.downloading)
        assertEquals(2, counts.queued)
        val label = counts.label(maxConcurrency = 2)
        assertEquals("1 uploading · 2 queued · max 2", label)
        assertFalse(label.contains("downloading"))
    }

    @Test
    fun `strip totals come from the DB aggregate not the capped lists`() {
        // The visible lists hold 2 rows; the DB aggregate covers all 250.
        fun task(id: String, transferred: Long) = TransferTask(
            id = id, type = TransferType.UPLOAD, fileId = "f-$id", displayName = id,
            sizeBytes = 100, transferredBytes = transferred, state = TransferState.RUNNING,
            priority = 0, errorMessage = null, speedBytesPerSecond = 0,
            createdAt = 0, updatedAt = 0, completedAt = null
        )
        val state = TransfersUiState(
            active = listOf(task("a", 50), task("b", 50)),
            loading = false,
            unfinishedTotals = TransferTotals(
                uploadingTransferredBytes = 12_500,
                uploadingTotalBytes = 25_000,
                downloadingTransferredBytes = 0,
                downloadingTotalBytes = 0
            )
        )
        val summary = summarizeTransfers(state, nowMillis = 0)
        assertEquals(12_500L, summary.uploadingTransferredBytes)
        assertEquals(25_000L, summary.uploadingTotalBytes)
        // vc234: byte totals still come from the DB aggregate (above), but
        // overall progress is the batch count fraction — the unfinished-
        // only byte ratio (0.5f here) sat at 0% through most of a large
        // batch. No counts supplied, so overall progress is 0.
        assertEquals(0f, summary.overallProgress, 0.0001f)
    }
}

private fun n17Messages(): TransferErrorMessages = Proxy.newProxyInstance(
    TransferErrorMessages::class.java.classLoader,
    arrayOf(TransferErrorMessages::class.java)
) { _, method, _ -> method.name } as TransferErrorMessages
