package com.drdisagree.teledrive.desktop.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.SavedStateHandle
import com.drdisagree.teledrive.core.archive.ArchiveDownloadQueueControl
import com.drdisagree.teledrive.core.archive.ArchiveDownloadReporter
import com.drdisagree.teledrive.core.archive.ArchiveDownloadTracker
import com.drdisagree.teledrive.core.archive.ArchiveExtractionJobs
import com.drdisagree.teledrive.core.archive.LocalArchiveService
import com.drdisagree.teledrive.core.archive.RemoteArchiveService
import com.drdisagree.teledrive.core.crypto.StreamCrypto
import com.drdisagree.teledrive.core.crypto.WrappedKeyRepository
import com.drdisagree.teledrive.core.dispatchers.DefaultDispatcherProvider
import com.drdisagree.teledrive.core.files.AppStoragePaths
import com.drdisagree.teledrive.core.files.DownloadWriter
import com.drdisagree.teledrive.core.files.PartialDownload
import com.drdisagree.teledrive.core.telegram.TelegramCredentials
import com.drdisagree.teledrive.data.local.dao.CacheDao
import com.drdisagree.teledrive.data.local.dao.FilePartDao
import com.drdisagree.teledrive.data.local.dao.FolderDao
import com.drdisagree.teledrive.data.local.dao.FolderTombstoneDao
import com.drdisagree.teledrive.data.local.dao.TransferDao
import com.drdisagree.teledrive.data.local.entity.FilePartEntity
import com.drdisagree.teledrive.data.local.entity.TransferEntity
import com.drdisagree.teledrive.data.repository.ActiveChannel
import com.drdisagree.teledrive.data.repository.FolderPathResolver
import com.drdisagree.teledrive.domain.model.BackupState
import com.drdisagree.teledrive.domain.model.DriveFile
import com.drdisagree.teledrive.domain.model.FileCategory
import com.drdisagree.teledrive.domain.model.TransferState
import com.drdisagree.teledrive.domain.model.TransferType
import com.drdisagree.teledrive.domain.model.UserPreferences
import com.drdisagree.teledrive.domain.repository.FileRepository
import com.drdisagree.teledrive.domain.repository.SettingsRepository
import com.drdisagree.teledrive.domain.repository.TransferRepository
import com.drdisagree.teledrive.domain.repository.TrashRepository
import com.drdisagree.teledrive.presentation.common.UiText
import com.drdisagree.teledrive.presentation.preview.PreviewContentResolver
import com.drdisagree.teledrive.presentation.preview.PreviewViewModel
import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.preview_archive_entry_saving
import com.drdisagree.teledrive.resources.preview_archive_entry_saved
import com.drdisagree.teledrive.resources.preview_archive_local_only
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * Ported from PC 1.6.24's DesktopArchiveQueueTest (notes 2 + 5), ViewModel
 * level: while one in-ZIP download is running, further downloads
 * (single-entry AND Download-selected batches) must be STARTABLE — they
 * queue in acceptance order and run one at a time after the running one,
 * instead of being dropped by the old `archiveEntryBusyIndex` early-return.
 * And the download-start message (the one carrying the View -> Transfers
 * action) must be emitted at acceptance time, not only at completion.
 *
 * Adaptations for this tree's divergence: the start message is this tree's
 * existing `preview_archive_entry_saving` (already a transfer message since
 * vc180 — the PC tree introduced its own `…_entry_downloading` string for
 * the same slot); the ViewModel constructor takes this tree's extra
 * LocalArchiveService; the content resolver here has no thumbnailStore
 * parameter. Two tests are added below for the second-pass fixes: MF-2
 * (a reporter whose first begin() throws must not strand the queue) and
 * MF-1's download axis (a preview tap while a download holds the
 * extraction gate does not start). MF-1's preview-held axis is NOT pinned
 * here: holding a preview extraction in flight needs the PC harness's
 * suspending coverage-wait fake, which this tree's TDLib byte source does
 * not have; the gate code itself is the ported mutex, shared by both axes.
 *
 * The first extraction is held inside the fake DownloadWriter so "while one
 * is running" is a controlled state, not a race. Transfers records are
 * created QUEUED at acceptance (vc189 Note 28, superseding the
 * records-at-start design of reports 49/52): a queued request's row is
 * visible in Transfers from the tap, and flips to RUNNING only when its
 * extraction actually starts.
 */
@OptIn(ExperimentalTestApi::class)
class AndroidArchiveQueueTest {

    // Only present so the Compose desktop Main dispatcher exists for
    // viewModelScope, exactly as in DesktopArchivePaneTest's environment.
    @get:Rule
    val rule = createComposeRule()

    private val entryData = listOf(
        "one.bin" to ByteArray(64) { 1 },
        "two.bin" to ByteArray(64) { 2 },
        "three.bin" to ByteArray(64) { 3 }
    )

    private class GatingDownloadWriter : DownloadWriter {
        val writtenNames = CopyOnWriteArrayList<String>()
        val firstWriteEntered = CountDownLatch(1)
        val releaseFirstWrite = CountDownLatch(1)
        private val writes = AtomicInteger(0)

        override fun write(
            fileName: String,
            mimeType: String,
            folderPath: String?,
            body: (OutputStream) -> Unit
        ): String {
            if (writes.incrementAndGet() == 1) {
                firstWriteEntered.countDown()
                // Hold the first extraction open until the test releases it.
                releaseFirstWrite.await(60, TimeUnit.SECONDS)
            }
            val out = ByteArrayOutputStream()
            body(out)
            writtenNames += fileName
            return "/Downloads/$fileName"
        }

        override fun openPartial(
            fileName: String,
            mimeType: String,
            folderPath: String?,
            token: String?
        ): PartialDownload? = null

        override fun freeBytes(folderPath: String?): Long? = null
    }

    private class FakeSettingsRepository : SettingsRepository {
        private val prefs = MutableStateFlow(UserPreferences())
        override val preferences: Flow<UserPreferences> = prefs
        override suspend fun update(transform: (UserPreferences) -> UserPreferences) {
            prefs.value = transform(prefs.value)
        }

        override suspend fun getTelegramCredentials(): TelegramCredentials? = null
        override suspend fun setTelegramCredentials(credentials: TelegramCredentials) = Unit
        override suspend fun hasStoredTelegramCredentials(): Boolean = false
        override suspend fun clearTelegramCredentials() = Unit
    }

    /** Minimal in-memory TransferDao serving only what ArchiveDownloadTracker calls. */
    private class FakeTransferDao {
        val rows = ConcurrentHashMap<String, TransferEntity>()
        val dao: TransferDao = archiveTestProxy { method, args ->
            when (method) {
                "upsert" -> {
                    val entity = args!![0] as TransferEntity
                    rows[entity.id] = entity
                    Unit
                }
                "byId" -> rows[args!![0] as String]
                "setLocalPath" -> {
                    val id = args!![0] as String
                    rows.computeIfPresent(id) { _, row -> row.copy(localPath = args[1] as String?) }
                    Unit
                }
                "setCompleted" -> {
                    val id = args!![0] as String
                    rows.computeIfPresent(id) { _, row ->
                        row.copy(
                            state = TransferState.COMPLETED,
                            transferredBytes = row.sizeBytes,
                            completedAt = args[1] as Long
                        )
                    }
                    Unit
                }
                "updateProgress" -> {
                    val id = args!![0] as String
                    rows.computeIfPresent(id) { _, row ->
                        row.copy(transferredBytes = args[1] as Long)
                    }
                    Unit
                }
                "setFailed" -> {
                    val id = args!![0] as String
                    rows.computeIfPresent(id) { _, row ->
                        row.copy(state = args[1] as TransferState, errorMessage = args[2] as String?)
                    }
                    Unit
                }
                "setState" -> {
                    val id = args!![0] as String
                    rows.computeIfPresent(id) { _, row -> row.copy(state = args[1] as TransferState) }
                    Unit
                }
                // MF-2 conditional terminal writes: apply only over a
                // still-RUNNING row, like the real DAO; return 1/0.
                "setCompletedIfRunning" -> {
                    val id = args!![0] as String
                    var applied = 0
                    rows.computeIfPresent(id) { _, row ->
                        if (row.state == TransferState.RUNNING) {
                            applied = 1
                            row.copy(
                                state = TransferState.COMPLETED,
                                localPath = args[1] as String?,
                                transferredBytes = row.sizeBytes,
                                completedAt = args[2] as Long
                            )
                        } else {
                            row
                        }
                    }
                    applied
                }
                "setFailedIfRunning" -> {
                    val id = args!![0] as String
                    var applied = 0
                    rows.computeIfPresent(id) { _, row ->
                        if (row.state == TransferState.RUNNING) {
                            applied = 1
                            row.copy(
                                state = args[1] as TransferState,
                                errorMessage = args[2] as String?
                            )
                        } else {
                            row
                        }
                    }
                    applied
                }
                "setStateIfRunning" -> {
                    val id = args!![0] as String
                    var applied = 0
                    rows.computeIfPresent(id) { _, row ->
                        if (row.state == TransferState.RUNNING) {
                            applied = 1
                            row.copy(state = args[1] as TransferState)
                        } else {
                            row
                        }
                    }
                    applied
                }
                // vc189 Note 28 conditional queued writes, like the real DAO.
                "setRunningIfQueued" -> {
                    val id = args!![0] as String
                    var applied = 0
                    rows.computeIfPresent(id) { _, row ->
                        if (row.state == TransferState.QUEUED) {
                            applied = 1
                            row.copy(state = TransferState.RUNNING)
                        } else {
                            row
                        }
                    }
                    applied
                }
                "setCancelledIfQueued" -> {
                    val id = args!![0] as String
                    var applied = 0
                    rows.computeIfPresent(id) { _, row ->
                        if (row.state == TransferState.QUEUED) {
                            applied = 1
                            row.copy(state = TransferState.CANCELLED)
                        } else {
                            row
                        }
                    }
                    applied
                }
                else -> throw UnsupportedOperationException(method)
            }
        }
    }

    private fun zipFile(zipBytes: ByteArray): DriveFile = DriveFile(
        id = "zip-file-queue",
        folderId = null,
        name = "queue.zip",
        sizeBytes = zipBytes.size.toLong(),
        mimeType = "application/zip",
        category = FileCategory.ARCHIVE,
        localPath = null,
        contentHash = null,
        chatId = 1L,
        messageId = 2L,
        remoteFileId = "remote-1",
        remoteUniqueId = "unique-1",
        backupState = BackupState.BACKED_UP,
        isHidden = false,
        isArchived = false,
        isFavorite = false,
        isEncrypted = false,
        width = null,
        height = null,
        durationMs = null,
        trashedAt = null,
        createdAt = 0L,
        modifiedAt = 0L,
        addedAt = 0L
    )

    private fun waitUntil(description: String, timeoutMs: Long = 15_000, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!condition()) {
            if (System.currentTimeMillis() > deadline) {
                throw AssertionError("Timed out waiting for: $description")
            }
            Thread.sleep(25)
        }
    }

    private fun startedMessages(messages: List<UiText>): List<String> =
        messages.filterIsInstance<UiText.Resource>()
            .filter { it.resource == Res.string.preview_archive_entry_saving }
            .map { it.args.first().toString() }

    private fun savedMessages(messages: List<UiText>): List<String> =
        messages.filterIsInstance<UiText.Resource>()
            .filter { it.resource == Res.string.preview_archive_entry_saved }
            .map { it.args.first().toString() }

    @Test
    fun `second single download and a batch queue behind a running download and complete in order`() {
        val zipBytes = archiveZipBytes(entryData)
        val file = zipFile(zipBytes)
        val telegram = archiveFakeTelegram(zipBytes)
        val downloadWriter = GatingDownloadWriter()
        val transferDao = FakeTransferDao()
        val tracker = ArchiveDownloadTracker(transferDao.dao, ArchiveExtractionJobs())
        val settings = FakeSettingsRepository()

        val filePartDao = archiveTestProxy<FilePartDao> { method, _ ->
            when (method) {
                "partsOf" -> emptyList<FilePartEntity>()
                "countOf" -> 0
                else -> throw UnsupportedOperationException(method)
            }
        }
        val folderPathResolver = FolderPathResolver(
            archiveTestProxy<FolderDao> { m, _ -> throw UnsupportedOperationException(m) },
            ActiveChannel(settings),
            archiveTestProxy<FolderTombstoneDao> { m, _ -> throw UnsupportedOperationException(m) }
        )
        val remoteArchiveService = RemoteArchiveService(
            telegram, filePartDao, downloadWriter, folderPathResolver
        )
        val storagePaths = object : AppStoragePaths {
            private val root = File.createTempFile("archive-queue", "").also {
                it.delete()
                it.mkdirs()
            }
            override val filesDir: File = File(root, "files").also { it.mkdirs() }
            override val cacheDir: File = File(root, "cache").also { it.mkdirs() }
            override val externalCacheDir: File? = null
            override val externalStorageRoot: File? = null
        }
        val resolver = PreviewContentResolver(
            storagePaths = storagePaths,
            telegramClient = telegram,
            streamCrypto = StreamCrypto(),
            wrappedKeyRepository = archiveTestProxy<WrappedKeyRepository> { m, _ ->
                throw UnsupportedOperationException(m)
            },
            cacheDao = archiveTestProxy<CacheDao> { m, _ -> throw UnsupportedOperationException(m) },
            filePartDao = filePartDao,
            settingsRepository = settings,
            dispatchers = DefaultDispatcherProvider(),
            remoteArchiveService = remoteArchiveService
        )
        val fileRepository = archiveTestProxy<FileRepository> { method, _ ->
            when (method) {
                "getFile" -> file
                "observeFiles" -> flowOf(listOf(file))
                "observeFile" -> flowOf(file)
                "getFolder" -> null
                else -> throw UnsupportedOperationException(method)
            }
        }
        val transferRepository = archiveTestProxy<TransferRepository> { method, _ ->
            when (method) {
                "observeActiveForFile" -> flowOf(null)
                else -> throw UnsupportedOperationException(method)
            }
        }
        val viewModel = PreviewViewModel(
            savedStateHandle = SavedStateHandle(mapOf("fileId" to file.id)),
            fileRepository = fileRepository,
            trashRepository = archiveTestProxy<TrashRepository> { m, _ ->
                throw UnsupportedOperationException(m)
            },
            transferRepository = transferRepository,
            settingsRepository = settings,
            contentResolver = resolver,
            remoteArchiveService = remoteArchiveService,
            localArchiveService = LocalArchiveService(downloadWriter, folderPathResolver),
            archiveDownloadReporter = tracker
        )

        rule.setContent { MaterialTheme { } }

        val messages = CopyOnWriteArrayList<UiText>()
        val scope = CoroutineScope(Dispatchers.Default)
        scope.launch { viewModel.messages.collect { messages += it } }
        scope.launch { viewModel.contentFor(file).collect {} }

        waitUntil("remote listing stored") {
            viewModel.uiState.value.archiveListings.containsKey(file.id)
        }
        val listing = viewModel.uiState.value.archiveListings.getValue(file.id)
        assertEquals(entryData.map { it.first }, listing.map { it.name })

        // Start the first download and wait until its extraction is genuinely
        // in flight (held inside the writer) with its Transfers record begun.
        viewModel.downloadArchiveEntry(file, 0)
        assertTrue(
            "first extraction never reached the writer",
            downloadWriter.firstWriteEntered.await(15, TimeUnit.SECONDS)
        )
        waitUntil("first download busy + record begun") {
            viewModel.uiState.value.archiveEntryBusyIndex == 0 &&
                transferDao.rows.values.any { it.displayName == "one.bin" }
        }
        // Note 5: the start message for the RUNNING download is already out.
        waitUntil("start message for one.bin") { startedMessages(messages) == listOf("one.bin") }

        // Note 2: a second single-entry download is startable while the first
        // runs — it queues (depth 1) and its start message fires NOW (note 5).
        // vc189 Note 28: its Transfers record exists from acceptance, as a
        // QUEUED row — visible in Transfers while it waits — while the busy
        // entry is still the actually-running one.
        viewModel.downloadArchiveEntry(file, 1)
        waitUntil("second download queued") {
            viewModel.uiState.value.archiveQueuedDownloads == 1
        }
        waitUntil("start message for two.bin while one.bin still running") {
            startedMessages(messages) == listOf("one.bin", "two.bin")
        }
        assertEquals(0, downloadWriter.writtenNames.size)
        waitUntil("queued download has a QUEUED Transfers record") {
            transferDao.rows.values.any {
                it.displayName == "two.bin" && it.state == TransferState.QUEUED
            }
        }
        assertEquals(0, viewModel.uiState.value.archiveEntryBusyIndex)

        // A Download-selected batch is equally startable and queues behind it.
        viewModel.downloadArchiveSelection(file, setOf(2), emptySet())
        waitUntil("batch queued") { viewModel.uiState.value.archiveQueuedDownloads == 2 }
        waitUntil("start message for three.bin batch") {
            startedMessages(messages) == listOf("one.bin", "two.bin", "three.bin")
        }
        // vc189 Note 28: the queued batch's step record also exists from
        // acceptance, as QUEUED.
        waitUntil("queued batch step has a QUEUED Transfers record") {
            transferDao.rows.values.any {
                it.displayName == "three.bin" && it.state == TransferState.QUEUED
            }
        }

        // Release the first extraction: everything drains serially, in
        // acceptance order, each with its own completed Transfers record.
        downloadWriter.releaseFirstWrite.countDown()
        waitUntil("all three downloads written in order") {
            downloadWriter.writtenNames == listOf("one.bin", "two.bin", "three.bin")
        }
        waitUntil("queue drained and busy cleared") {
            viewModel.uiState.value.archiveQueuedDownloads == 0 &&
                viewModel.uiState.value.archiveEntryBusyIndex == null &&
                viewModel.uiState.value.archiveBatchProgress == null
        }
        waitUntil("all records completed") {
            val completed = transferDao.rows.values.filter {
                it.type == TransferType.ARCHIVE_DOWNLOAD && it.state == TransferState.COMPLETED
            }
            completed.map { it.displayName }.sorted() == listOf("one.bin", "three.bin", "two.bin")
        }
        waitUntil("completion messages for all three") {
            savedMessages(messages).sorted() == listOf("one.bin", "three.bin", "two.bin")
        }
    }

    /** A DownloadWriter that never blocks; just records what was saved. */
    private class RecordingDownloadWriter : DownloadWriter {
        val writtenNames = CopyOnWriteArrayList<String>()

        override fun write(
            fileName: String,
            mimeType: String,
            folderPath: String?,
            body: (OutputStream) -> Unit
        ): String {
            val out = ByteArrayOutputStream()
            body(out)
            writtenNames += fileName
            return "/Downloads/$fileName"
        }

        override fun openPartial(
            fileName: String,
            mimeType: String,
            folderPath: String?,
            token: String?
        ): PartialDownload? = null

        override fun freeBytes(folderPath: String?): Long? = null
    }

    /** Reporter whose first begin() throws, as a failing Room insert would (MF-2). */
    private class ThrowingFirstBeginReporter : ArchiveDownloadReporter {
        private val begins = AtomicInteger(0)
        val completedNames = CopyOnWriteArrayList<String>()
        private val namesById = ConcurrentHashMap<String, String>()

        override suspend fun begin(displayName: String, sizeBytes: Long): String? {
            if (begins.incrementAndGet() == 1) {
                throw RuntimeException("simulated Room insert failure")
            }
            val id = "record-$displayName"
            namesById[id] = displayName
            return id
        }

        override fun attach(recordId: String?, job: Job) = Unit

        override fun progress(recordId: String?, transferredBytes: Long) = Unit

        override suspend fun complete(recordId: String?, localPath: String) {
            completedNames += namesById[recordId] ?: "?"
        }

        override suspend fun fail(recordId: String?, message: String?) = Unit

        // vc183 merge adaptation: ITEM 1 widened the interface with a
        // `cause` parameter (defaulted); the fake stays a no-op.
        override suspend fun ownerStopped(
            recordId: String?,
            cause: kotlinx.coroutines.CancellationException?
        ) = Unit
    }

    /** Builds a ViewModel over the in-memory fake Telegram client, like the queue test above. */
    private fun buildViewModel(
        zipBytes: ByteArray,
        downloadWriter: DownloadWriter,
        reporter: ArchiveDownloadReporter,
        telegram: com.drdisagree.teledrive.core.telegram.TelegramClient =
            archiveFakeTelegram(zipBytes),
        queueControl: ArchiveDownloadQueueControl = ArchiveDownloadQueueControl(),
        fileOverride: DriveFile? = null
    ): Pair<PreviewViewModel, DriveFile> {
        val file = fileOverride ?: zipFile(zipBytes)
        val settings = FakeSettingsRepository()
        val filePartDao = archiveTestProxy<FilePartDao> { method, _ ->
            when (method) {
                "partsOf" -> emptyList<FilePartEntity>()
                "countOf" -> 0
                else -> throw UnsupportedOperationException(method)
            }
        }
        val folderPathResolver = FolderPathResolver(
            archiveTestProxy<FolderDao> { m, _ -> throw UnsupportedOperationException(m) },
            ActiveChannel(settings),
            archiveTestProxy<FolderTombstoneDao> { m, _ -> throw UnsupportedOperationException(m) }
        )
        val remoteArchiveService = RemoteArchiveService(
            telegram, filePartDao, downloadWriter, folderPathResolver
        )
        val storagePaths = object : AppStoragePaths {
            private val root = File.createTempFile("archive-queue-extra", "").also {
                it.delete()
                it.mkdirs()
            }
            override val filesDir: File = File(root, "files").also { it.mkdirs() }
            override val cacheDir: File = File(root, "cache").also { it.mkdirs() }
            override val externalCacheDir: File? = null
            override val externalStorageRoot: File? = null
        }
        val resolver = PreviewContentResolver(
            storagePaths = storagePaths,
            telegramClient = telegram,
            streamCrypto = StreamCrypto(),
            wrappedKeyRepository = archiveTestProxy<WrappedKeyRepository> { m, _ ->
                throw UnsupportedOperationException(m)
            },
            cacheDao = archiveTestProxy<CacheDao> { m, _ -> throw UnsupportedOperationException(m) },
            filePartDao = filePartDao,
            settingsRepository = settings,
            dispatchers = DefaultDispatcherProvider(),
            remoteArchiveService = remoteArchiveService
        )
        val fileRepository = archiveTestProxy<FileRepository> { method, _ ->
            when (method) {
                "getFile" -> file
                "observeFiles" -> flowOf(listOf(file))
                "observeFile" -> flowOf(file)
                "getFolder" -> null
                else -> throw UnsupportedOperationException(method)
            }
        }
        val transferRepository = archiveTestProxy<TransferRepository> { method, _ ->
            when (method) {
                "observeActiveForFile" -> flowOf(null)
                else -> throw UnsupportedOperationException(method)
            }
        }
        val viewModel = PreviewViewModel(
            savedStateHandle = SavedStateHandle(mapOf("fileId" to file.id)),
            fileRepository = fileRepository,
            trashRepository = archiveTestProxy<TrashRepository> { m, _ ->
                throw UnsupportedOperationException(m)
            },
            transferRepository = transferRepository,
            settingsRepository = settings,
            contentResolver = resolver,
            remoteArchiveService = remoteArchiveService,
            localArchiveService = LocalArchiveService(downloadWriter, folderPathResolver),
            archiveDownloadReporter = reporter,
            archiveQueueControl = queueControl
        )
        return viewModel to file
    }

    private fun awaitListing(viewModel: PreviewViewModel, file: DriveFile) {
        val scope = CoroutineScope(Dispatchers.Default)
        scope.launch { viewModel.contentFor(file).collect {} }
        waitUntil("remote listing stored") {
            viewModel.uiState.value.archiveListings.containsKey(file.id)
        }
    }

    @Test
    fun `a reporter begin failure on the first request does not strand the queued second request`() {
        val zipBytes = archiveZipBytes(entryData.take(2))
        val writer = RecordingDownloadWriter()
        val reporter = ThrowingFirstBeginReporter()
        val (viewModel, file) = buildViewModel(zipBytes, writer, reporter)
        rule.setContent { MaterialTheme { } }
        awaitListing(viewModel, file)

        // Request 1's begin() throws inside its run; request 2 is queued
        // behind it. MF-2: the failure must fail request 1 only — the
        // processor continues and request 2 still completes.
        viewModel.downloadArchiveEntry(file, 0)
        viewModel.downloadArchiveEntry(file, 1)

        waitUntil("second request completed despite the first begin failure") {
            reporter.completedNames == listOf("two.bin")
        }
        assertEquals(listOf("two.bin"), writer.writtenNames.toList())
        waitUntil("queue drained and busy cleared after the failure") {
            viewModel.uiState.value.archiveQueuedDownloads == 0 &&
                viewModel.uiState.value.archiveEntryBusyIndex == null
        }
    }

    @Test
    fun `preview tap while a download holds the extraction gate does not start a preview`() {
        val entries = listOf(
            "one.bin" to ByteArray(64) { 1 },
            "pic.jpg" to ByteArray(64) { 9 }
        )
        val zipBytes = archiveZipBytes(entries)
        val downloadWriter = GatingDownloadWriter()
        val transferDao = FakeTransferDao()
        val tracker = ArchiveDownloadTracker(transferDao.dao, ArchiveExtractionJobs())
        val (viewModel, file) = buildViewModel(zipBytes, downloadWriter, tracker)
        rule.setContent { MaterialTheme { } }
        awaitListing(viewModel, file)

        // Hold a download extraction in flight, then tap the photo entry:
        // MF-1 — the preview must NOT start (no concurrent extraction); the
        // tap is dropped, exactly as the old busy gate dropped it.
        viewModel.downloadArchiveEntry(file, 0)
        assertTrue(
            "first extraction never reached the writer",
            downloadWriter.firstWriteEntered.await(15, TimeUnit.SECONDS)
        )
        viewModel.previewArchiveEntry(file, 1)
        Thread.sleep(750)
        assertEquals(null, viewModel.uiState.value.archivePreview)
        assertEquals(0, viewModel.uiState.value.archiveQueuedDownloads)

        downloadWriter.releaseFirstWrite.countDown()
        waitUntil("download completed and busy cleared") {
            downloadWriter.writtenNames == listOf("one.bin") &&
                viewModel.uiState.value.archiveEntryBusyIndex == null
        }
        // The dropped preview does not appear later either — it was a drop,
        // not a queue.
        assertEquals(null, viewModel.uiState.value.archivePreview)
    }

    @Test
    fun `dismiss while a preview load waits on the gate does not clear the running download busy mark`() {
        // Second-pass MF-1 regression, at the ViewModel seam. Interleaving:
        //  - preview load B holds the extraction gate, blocked mid-extraction
        //    (gated Telegram reads);
        //  - a download queues behind B (the queue processor waits on the
        //    gate, first in the mutex queue);
        //  - a step to page C supersedes B: load C registers (busy claim +
        //    loading published at registration) and waits on the gate BEHIND
        //    the download;
        //  - B is released: the download acquires the gate, marks busy with
        //    its own owner and runs (held in the gated writer), while C is
        //    still waiting.
        // In that window dismissing the preview must NOT wipe the download's
        // busy mark (pre-fix, dismiss wrote archiveEntryBusyIndex = null
        // whenever a preview load was in flight), the waiting load's state
        // must have been visible (archivePreviewLoading), and the dismissed
        // load must never pop in after the download finishes.
        val entries = listOf(
            "one.bin" to ByteArray(64) { 1 },
            "pic.jpg" to ByteArray(64) { 9 },
            "pic2.jpg" to ByteArray(64) { 8 },
            "pic3.jpg" to ByteArray(64) { 7 }
        )
        val zipBytes = archiveZipBytes(entries)
        val gateArmed = java.util.concurrent.atomic.AtomicBoolean(false)
        val readEntered = CountDownLatch(1)
        val releaseReads = CountDownLatch(1)
        val telegram = archiveFakeTelegram(zipBytes) {
            if (gateArmed.get()) {
                readEntered.countDown()
                releaseReads.await(60, TimeUnit.SECONDS)
            }
        }
        val downloadWriter = GatingDownloadWriter()
        val transferDao = FakeTransferDao()
        val tracker = ArchiveDownloadTracker(transferDao.dao, ArchiveExtractionJobs())
        val (viewModel, file) = buildViewModel(zipBytes, downloadWriter, tracker, telegram)
        rule.setContent { MaterialTheme { } }
        awaitListing(viewModel, file)

        // Open the first image so a preview (and its pager) is published.
        viewModel.previewArchiveEntry(file, 1)
        waitUntil("first image preview published") {
            viewModel.uiState.value.archivePreview?.entryIndex == 1
        }

        // Step to pic2.jpg: load B takes the gate and blocks in its reads.
        gateArmed.set(true)
        viewModel.stepArchivePreview(1)
        assertTrue(
            "preview load B never reached a gated read",
            readEntered.await(15, TimeUnit.SECONDS)
        )
        waitUntil("load B busy claim") {
            viewModel.uiState.value.archiveEntryBusyIndex == 2
        }

        // Queue a download behind B; the processor waits on the gate.
        viewModel.downloadArchiveEntry(file, 0)
        waitUntil("download queued behind the preview") {
            viewModel.uiState.value.archiveQueuedDownloads == 1
        }
        Thread.sleep(500)

        // Step on to pic3.jpg: load C supersedes B and registers. Its busy
        // claim and loading state are published NOW, before gate acquisition.
        viewModel.stepArchivePreview(2)
        waitUntil("load C registered its busy claim") {
            viewModel.uiState.value.archiveEntryBusyIndex == 3
        }
        Thread.sleep(500)

        // Release B: the download (ahead of C in the gate queue) acquires,
        // marks busy=0 with its own owner, and runs, held in the writer.
        // C is now a registered preview load WAITING on the gate behind a
        // running download — the MF-1 window.
        releaseReads.countDown()
        assertTrue(
            "download extraction never reached the writer",
            downloadWriter.firstWriteEntered.await(15, TimeUnit.SECONDS)
        )
        waitUntil("download busy mark published") {
            viewModel.uiState.value.archiveEntryBusyIndex == 0
        }
        assertEquals(
            "waiting preview load must be visible while it waits on the gate",
            true,
            viewModel.uiState.value.archivePreviewLoading
        )

        // Dismiss: the download's busy mark survives, the preview closes.
        viewModel.dismissArchivePreview()
        assertEquals(null, viewModel.uiState.value.archivePreview)
        assertEquals(false, viewModel.uiState.value.archivePreviewLoading)
        assertEquals(
            "dismiss wiped the running download's busy mark",
            0,
            viewModel.uiState.value.archiveEntryBusyIndex
        )

        // With the download's busy mark intact, a fresh preview tap is
        // refused (not silently queued behind the download).
        viewModel.previewArchiveEntry(file, 1)
        Thread.sleep(300)
        assertEquals(null, viewModel.uiState.value.archivePreview)

        // The download finishes; the dismissed waiting load never pops in.
        downloadWriter.releaseFirstWrite.countDown()
        waitUntil("download completed and busy cleared") {
            downloadWriter.writtenNames == listOf("one.bin") &&
                viewModel.uiState.value.archiveEntryBusyIndex == null &&
                viewModel.uiState.value.archiveQueuedDownloads == 0
        }
        Thread.sleep(300)
        assertEquals(null, viewModel.uiState.value.archivePreview)
    }

    // ---------------------------------------------------------------------
    // vc188 Note 4: bulk Pause all / Cancel all for the in-ZIP queue.
    //
    // The writer side (TransferRepositoryImpl.pauseAll/cancelAll/resumeAll
    // setting the control) is pinned in TransferRepositoryArchiveTest, and
    // the gate itself in ArchiveDownloadQueueControlTest; these tests drive
    // the shared control directly and pin the reader side — what the
    // ViewModel's drain loop and batch loop do with it. The bulk actions'
    // effect on the RUNNING step is reproduced faithfully: the repository
    // writes the step's row (PAUSED / CANCELLED) and cancels its job
    // through the registry, which is what the setState + jobs.cancel pairs
    // below model against this harness's fake DAO.
    // ---------------------------------------------------------------------

    /** The Transfers row id of the step currently reporting [displayName]. */
    private fun recordIdOf(transferDao: FakeTransferDao, displayName: String): String =
        transferDao.rows.values.first { it.displayName == displayName }.id

    @Test
    fun `batch pause all parks the remaining steps until resume all`() {
        val zipBytes = archiveZipBytes(entryData)
        val downloadWriter = GatingDownloadWriter()
        val transferDao = FakeTransferDao()
        val jobs = ArchiveExtractionJobs()
        val tracker = ArchiveDownloadTracker(transferDao.dao, jobs)
        val control = ArchiveDownloadQueueControl()
        val (viewModel, file) = buildViewModel(
            zipBytes, downloadWriter, tracker, queueControl = control
        )
        rule.setContent { MaterialTheme { } }
        awaitListing(viewModel, file)

        // A 3-step batch; step 1 runs, held inside the writer.
        viewModel.downloadArchiveSelection(file, setOf(0, 1, 2), emptySet())
        assertTrue(
            "first batch step never reached the writer",
            downloadWriter.firstWriteEntered.await(15, TimeUnit.SECONDS)
        )
        waitUntil("step 1 record begun") {
            transferDao.rows.values.any { it.displayName == "one.bin" }
        }

        // Pause all, exactly as the repository performs it for the running
        // step: latch first, row PAUSED, then the registry cancels the job.
        control.pauseAll()
        val step1Id = recordIdOf(transferDao, "one.bin")
        runBlocking { transferDao.dao.setState(step1Id, TransferState.PAUSED, 1L) }
        jobs.cancel(step1Id)
        downloadWriter.releaseFirstWrite.countDown()

        // Step 1 ends PAUSED (the tracker's guarded writes never overwrite
        // it) and the batch PARKS: steps 2 and 3 never start — no extract —
        // while the latch is set. Their records exist since acceptance
        // (vc189 Note 28) and stay QUEUED, visible in Transfers, for the
        // whole park.
        Thread.sleep(1_000)
        assertEquals(listOf("one.bin"), downloadWriter.writtenNames.toList())
        assertEquals(TransferState.PAUSED, transferDao.rows.getValue(step1Id).state)
        assertTrue(
            "parked steps' records must sit QUEUED, never started: ${transferDao.rows.values}",
            transferDao.rows.values.filter {
                it.displayName == "two.bin" || it.displayName == "three.bin"
            }.let { parked ->
                parked.size == 2 && parked.all { it.state == TransferState.QUEUED }
            }
        )
        assertEquals(
            "batch progress stays published, frozen after step 1",
            1,
            viewModel.uiState.value.archiveBatchProgress?.done
        )
        assertEquals(3, viewModel.uiState.value.archiveBatchProgress?.total)

        // Resume all releases the latch: the remaining steps run, in order.
        control.resumeAll()
        waitUntil("remaining steps complete after resume") {
            downloadWriter.writtenNames == listOf("one.bin", "two.bin", "three.bin")
        }
        waitUntil("batch finished and progress cleared") {
            viewModel.uiState.value.archiveBatchProgress == null &&
                viewModel.uiState.value.archiveEntryBusyIndex == null &&
                viewModel.uiState.value.archiveQueuedDownloads == 0
        }
        val completed = transferDao.rows.values
            .filter { it.state == TransferState.COMPLETED }
            .map { it.displayName }
            .sorted()
        assertEquals(listOf("three.bin", "two.bin"), completed)
        assertEquals(TransferState.PAUSED, transferDao.rows.getValue(step1Id).state)
    }

    @Test
    fun `batch cancel all aborts the remaining steps`() {
        val zipBytes = archiveZipBytes(entryData)
        val downloadWriter = GatingDownloadWriter()
        val transferDao = FakeTransferDao()
        val jobs = ArchiveExtractionJobs()
        val tracker = ArchiveDownloadTracker(transferDao.dao, jobs)
        val control = ArchiveDownloadQueueControl()
        val (viewModel, file) = buildViewModel(
            zipBytes, downloadWriter, tracker, queueControl = control
        )
        rule.setContent { MaterialTheme { } }
        awaitListing(viewModel, file)

        viewModel.downloadArchiveSelection(file, setOf(0, 1, 2), emptySet())
        assertTrue(
            "first batch step never reached the writer",
            downloadWriter.firstWriteEntered.await(15, TimeUnit.SECONDS)
        )
        waitUntil("step 1 record begun") {
            transferDao.rows.values.any { it.displayName == "one.bin" }
        }

        // Cancel all, as the repository performs it: generation bump, row
        // CANCELLED, registry cancels the running step's job.
        control.cancelAll()
        val step1Id = recordIdOf(transferDao, "one.bin")
        runBlocking { transferDao.dao.setState(step1Id, TransferState.CANCELLED, 1L) }
        jobs.cancel(step1Id)
        downloadWriter.releaseFirstWrite.countDown()

        // The batch aborts: steps 2 and 3 never extract; the finally still
        // clears the batch progress. Their acceptance-time records
        // (vc189 Note 28) are abandoned, landing CANCELLED — not deleted,
        // not left QUEUED.
        waitUntil("batch torn down after cancel all") {
            viewModel.uiState.value.archiveBatchProgress == null &&
                viewModel.uiState.value.archiveEntryBusyIndex == null &&
                viewModel.uiState.value.archiveQueuedDownloads == 0
        }
        Thread.sleep(750)
        assertEquals(listOf("one.bin"), downloadWriter.writtenNames.toList())
        assertEquals(TransferState.CANCELLED, transferDao.rows.getValue(step1Id).state)
        waitUntil("aborted steps' records abandoned to CANCELLED") {
            transferDao.rows.values.filter {
                it.displayName == "two.bin" || it.displayName == "three.bin"
            }.let { aborted ->
                aborted.size == 2 && aborted.all { it.state == TransferState.CANCELLED }
            }
        }
    }

    @Test
    fun `queued singles cancel all drops the queued request`() {
        val zipBytes = archiveZipBytes(entryData.take(2))
        val downloadWriter = GatingDownloadWriter()
        val transferDao = FakeTransferDao()
        val jobs = ArchiveExtractionJobs()
        val tracker = ArchiveDownloadTracker(transferDao.dao, jobs)
        val control = ArchiveDownloadQueueControl()
        val (viewModel, file) = buildViewModel(
            zipBytes, downloadWriter, tracker, queueControl = control
        )
        rule.setContent { MaterialTheme { } }
        awaitListing(viewModel, file)

        // First single runs (held in the writer); the second queues behind.
        viewModel.downloadArchiveEntry(file, 0)
        assertTrue(
            "first extraction never reached the writer",
            downloadWriter.firstWriteEntered.await(15, TimeUnit.SECONDS)
        )
        viewModel.downloadArchiveEntry(file, 1)
        waitUntil("second download queued") {
            viewModel.uiState.value.archiveQueuedDownloads == 1
        }

        // Cancel all while the second request exists only in the deque.
        control.cancelAll()
        val step1Id = recordIdOf(transferDao, "one.bin")
        runBlocking { transferDao.dao.setState(step1Id, TransferState.CANCELLED, 1L) }
        jobs.cancel(step1Id)
        downloadWriter.releaseFirstWrite.countDown()

        // The queued request is dropped: it never starts and the writer
        // never sees its file. Its acceptance-time record (vc189 Note 28)
        // is abandoned by the drop, landing CANCELLED.
        waitUntil("queue drained after cancel all") {
            viewModel.uiState.value.archiveQueuedDownloads == 0 &&
                viewModel.uiState.value.archiveEntryBusyIndex == null
        }
        Thread.sleep(750)
        assertEquals(listOf("one.bin"), downloadWriter.writtenNames.toList())
        waitUntil("dropped request's record abandoned to CANCELLED") {
            transferDao.rows.values.any {
                it.displayName == "two.bin" && it.state == TransferState.CANCELLED
            }
        }
    }

    @Test
    fun `per-record cancel of the running batch step lets the next step run`() {
        // Guard (diagnosis §5.1): the bulk gate must not leak into
        // per-record stops. Cancelling ONLY step 1's record — control
        // untouched — keeps the pre-fix behaviour: the batch continues.
        val zipBytes = archiveZipBytes(entryData.take(2))
        val downloadWriter = GatingDownloadWriter()
        val transferDao = FakeTransferDao()
        val jobs = ArchiveExtractionJobs()
        val tracker = ArchiveDownloadTracker(transferDao.dao, jobs)
        val control = ArchiveDownloadQueueControl()
        val (viewModel, file) = buildViewModel(
            zipBytes, downloadWriter, tracker, queueControl = control
        )
        rule.setContent { MaterialTheme { } }
        awaitListing(viewModel, file)

        viewModel.downloadArchiveSelection(file, setOf(0, 1), emptySet())
        assertTrue(
            "first batch step never reached the writer",
            downloadWriter.firstWriteEntered.await(15, TimeUnit.SECONDS)
        )
        waitUntil("step 1 record begun") {
            transferDao.rows.values.any { it.displayName == "one.bin" }
        }

        // Per-record cancel of step 1 only, as repository.cancel(id) does.
        val step1Id = recordIdOf(transferDao, "one.bin")
        runBlocking { transferDao.dao.setState(step1Id, TransferState.CANCELLED, 1L) }
        jobs.cancel(step1Id)
        downloadWriter.releaseFirstWrite.countDown()

        waitUntil("step 2 runs after the per-record stop of step 1") {
            downloadWriter.writtenNames == listOf("one.bin", "two.bin")
        }
        waitUntil("batch finished") {
            viewModel.uiState.value.archiveBatchProgress == null &&
                viewModel.uiState.value.archiveEntryBusyIndex == null
        }
        assertEquals(TransferState.CANCELLED, transferDao.rows.getValue(step1Id).state)
        assertEquals(
            TransferState.COMPLETED,
            transferDao.rows.values.first { it.displayName == "two.bin" }.state
        )
    }

    @Test
    fun `a download enqueued after cancel all still runs`() {
        // Generation capture (diagnosis §5.4): the bump kills work enqueued
        // BEFORE it, never work enqueued after it.
        val zipBytes = archiveZipBytes(entryData.take(1))
        val writer = RecordingDownloadWriter()
        val transferDao = FakeTransferDao()
        val tracker = ArchiveDownloadTracker(transferDao.dao, ArchiveExtractionJobs())
        val control = ArchiveDownloadQueueControl()
        control.cancelAll()
        val (viewModel, file) = buildViewModel(
            zipBytes, writer, tracker, queueControl = control
        )
        rule.setContent { MaterialTheme { } }
        awaitListing(viewModel, file)

        viewModel.downloadArchiveEntry(file, 0)

        waitUntil("post-cancel download completes") {
            writer.writtenNames == listOf("one.bin") &&
                transferDao.rows.values.any {
                    it.displayName == "one.bin" && it.state == TransferState.COMPLETED
                }
        }
    }

    /**
     * vc189 Note 28 regression — Pranto's field sequence, encoded:
     * (1) a large entry is tapped to VIEW and its extraction holds the
     * archive extraction gate; (2)/(3) while it loads, Download is tapped
     * on other entries (a generic .dat and an image — the failure was
     * universal across entry types); (4) the load is abandoned (the
     * preview is dismissed, as his Back presses did); (5) the downloads
     * must still arrive in Transfers and complete.
     *
     * The seam assertion is step (2): under the records-at-start design
     * the tapped downloads had NO Transfers row for as long as the gate
     * was held (and none ever, once the viewer went away) even though the
     * "Downloading…" toast had fired. With record-at-acceptance each tap
     * has a QUEUED row immediately, and after the abandon both downloads
     * run to COMPLETED.
     */
    @Test
    fun `downloads tapped during a long preview load are visible at once and complete after the load is abandoned`() {
        val entries = listOf(
            "big.png" to ByteArray(128 * 1024) { 7 },
            "small.dat" to ByteArray(64) { 1 },
            "pic.jpg" to ByteArray(64) { 2 }
        )
        val zipBytes = archiveZipBytes(entries)
        // Holds every remote read once armed, so the big entry's preview
        // extraction stays in flight — holding the extraction gate — for
        // exactly as long as the test wants.
        val readsArmed = AtomicBoolean(false)
        val readHeld = CountDownLatch(1)
        val releaseReads = CountDownLatch(1)
        val telegram = archiveFakeTelegram(zipBytes, onReadPart = {
            if (readsArmed.get()) {
                readHeld.countDown()
                releaseReads.await(30, TimeUnit.SECONDS)
            }
        })
        val writer = RecordingDownloadWriter()
        val transferDao = FakeTransferDao()
        val tracker = ArchiveDownloadTracker(transferDao.dao, ArchiveExtractionJobs())
        val (viewModel, file) = buildViewModel(
            zipBytes, writer, tracker, telegram = telegram
        )
        rule.setContent { MaterialTheme { } }
        val messages = CopyOnWriteArrayList<UiText>()
        val scope = CoroutineScope(Dispatchers.Default)
        scope.launch { viewModel.messages.collect { messages += it } }
        awaitListing(viewModel, file)

        // (1) View the large entry; its extraction goes in flight and holds.
        readsArmed.set(true)
        viewModel.previewArchiveEntry(file, 0)
        assertTrue(
            "preview extraction never reached a held read",
            readHeld.await(15, TimeUnit.SECONDS)
        )

        // (2)/(3) Download two other entries, of two different types,
        // while the load holds the gate.
        viewModel.downloadArchiveEntry(file, 1)
        viewModel.downloadArchiveEntry(file, 2)

        // Both taps are visible in Transfers AT ONCE, as QUEUED rows —
        // the assertion the old design fails (it created no row until a
        // download actually started, which the held gate prevented).
        waitUntil("both downloads have QUEUED records while the preview load holds the gate") {
            transferDao.rows.values.filter {
                it.displayName == "small.dat" || it.displayName == "pic.jpg"
            }.let { rows ->
                rows.size == 2 && rows.all { it.state == TransferState.QUEUED }
            }
        }
        waitUntil("start messages emitted after the records exist") {
            startedMessages(messages).containsAll(listOf("small.dat", "pic.jpg"))
        }
        assertEquals(emptyList<String>(), writer.writtenNames.toList())

        // (4) Abandon the load, as his Back presses did, and let the held
        // read return so the cancelled load can unwind and free the gate.
        viewModel.dismissArchivePreview()
        readsArmed.set(false)
        releaseReads.countDown()

        // (5) Both downloads now run, in tap order, to COMPLETED records.
        waitUntil("both downloads complete after the load was abandoned") {
            writer.writtenNames == listOf("small.dat", "pic.jpg") &&
                transferDao.rows.values.filter {
                    it.displayName == "small.dat" || it.displayName == "pic.jpg"
                }.all { it.state == TransferState.COMPLETED }
        }
    }

    /**
     * vc189 Note 28, the session leg: the bulk Pause-all latch is
     * process-singleton state that survives leaving and re-entering the
     * viewer (a fresh ViewModel over the same control). A download tapped
     * while latched used to vanish entirely — toast, no row, no start,
     * for the rest of the session. Now it sits QUEUED and visible in the
     * new viewer too, and Resume all lets it run.
     */
    @Test
    fun `download tapped while the pause latch is set stays visible across viewer re-entry and runs after resume`() {
        val zipBytes = archiveZipBytes(entryData.take(2))
        val writer = RecordingDownloadWriter()
        val transferDao = FakeTransferDao()
        val tracker = ArchiveDownloadTracker(transferDao.dao, ArchiveExtractionJobs())
        val control = ArchiveDownloadQueueControl()
        val (viewModel, file) = buildViewModel(
            zipBytes, writer, tracker, queueControl = control
        )
        rule.setContent { MaterialTheme { } }
        awaitListing(viewModel, file)

        // Pause all landed earlier in the session (the repository latches
        // the archive queue control before anything else).
        control.pauseAll()
        viewModel.downloadArchiveEntry(file, 0)
        waitUntil("latched download has a QUEUED record in the first viewer") {
            transferDao.rows.values.any {
                it.displayName == "one.bin" && it.state == TransferState.QUEUED
            }
        }
        Thread.sleep(500)
        assertEquals(emptyList<String>(), writer.writtenNames.toList())

        // Leave and re-enter: a FRESH viewer over the same process state.
        val (viewModel2, file2) = buildViewModel(
            zipBytes, writer, tracker, queueControl = control
        )
        awaitListing(viewModel2, file2)
        viewModel2.downloadArchiveEntry(file2, 1)
        waitUntil("latched download has a QUEUED record in the re-entered viewer") {
            transferDao.rows.values.any {
                it.displayName == "two.bin" && it.state == TransferState.QUEUED
            }
        }

        // Resume all releases the latch: the re-entered viewer's download runs.
        control.resumeAll()
        waitUntil("re-entered viewer's download completes after resume") {
            writer.writtenNames.contains("two.bin") &&
                transferDao.rows.values.any {
                    it.displayName == "two.bin" && it.state == TransferState.COMPLETED
                }
        }
    }

    /**
     * vc189 Note 28, the queued-row stop: a record that exists from
     * acceptance can be cancelled from Transfers BEFORE it starts. The
     * start flip then does not land and the download must not run — the
     * user's stop is honoured instead of the file being saved anyway.
     */
    @Test
    fun `a queued download cancelled from Transfers before it starts does not run`() {
        val zipBytes = archiveZipBytes(entryData.take(2))
        val downloadWriter = GatingDownloadWriter()
        val transferDao = FakeTransferDao()
        val tracker = ArchiveDownloadTracker(transferDao.dao, ArchiveExtractionJobs())
        val (viewModel, file) = buildViewModel(zipBytes, downloadWriter, tracker)
        rule.setContent { MaterialTheme { } }
        awaitListing(viewModel, file)

        // First download runs, held in the writer; the second queues.
        viewModel.downloadArchiveEntry(file, 0)
        assertTrue(
            "first extraction never reached the writer",
            downloadWriter.firstWriteEntered.await(15, TimeUnit.SECONDS)
        )
        viewModel.downloadArchiveEntry(file, 1)
        waitUntil("second download has its QUEUED record") {
            transferDao.rows.values.any {
                it.displayName == "two.bin" && it.state == TransferState.QUEUED
            }
        }

        // Cancel the queued row, exactly as the repository's per-record
        // cancel does for a report-only row (state write; no job exists
        // in the registry yet to cancel).
        val queuedId = recordIdOf(transferDao, "two.bin")
        runBlocking { transferDao.dao.setState(queuedId, TransferState.CANCELLED, 1L) }

        downloadWriter.releaseFirstWrite.countDown()
        waitUntil("first download completes and the queue drains") {
            downloadWriter.writtenNames == listOf("one.bin") &&
                viewModel.uiState.value.archiveQueuedDownloads == 0 &&
                viewModel.uiState.value.archiveEntryBusyIndex == null
        }
        Thread.sleep(500)
        assertEquals(listOf("one.bin"), downloadWriter.writtenNames.toList())
        assertEquals(
            TransferState.CANCELLED,
            transferDao.rows.getValue(queuedId).state
        )
    }

    // ---- vc241: local-only archive rows were dead ----

    @Test
    fun `local only zip rows preview download and extract all from the device copy`() {
        val entries = listOf(
            "pic.jpg" to ByteArray(64) { 9 },
            "notes.txt" to "hello local".toByteArray(),
            "dir/data.bin" to ByteArray(32) { 3 }
        )
        val zipBytes = archiveZipBytes(entries)
        val localFile = File.createTempFile("vc241-local-", ".zip")
        localFile.writeBytes(zipBytes)
        localFile.deleteOnExit()
        val writer = RecordingDownloadWriter()
        val tracker = ArchiveDownloadTracker(FakeTransferDao().dao, ArchiveExtractionJobs())
        val localOnly = zipFile(zipBytes).copy(
            name = "local.zip",
            localPath = localFile.absolutePath,
            chatId = null,
            messageId = null,
            remoteFileId = null,
            remoteUniqueId = null,
            backupState = BackupState.NONE
        )
        val (viewModel, file) = buildViewModel(
            zipBytes, writer, tracker, fileOverride = localOnly
        )
        rule.setContent { MaterialTheme { } }
        val messages = CopyOnWriteArrayList<UiText>()
        CoroutineScope(Dispatchers.Default).launch {
            viewModel.messages.collect { messages += it }
        }
        awaitListing(viewModel, file)
        assertEquals(
            entries.map { it.first },
            viewModel.uiState.value.archiveListings.getValue(file.id).map { it.name }
        )

        // Row tap previews the image from the local copy (was: dead row).
        viewModel.onArchiveEntryTap(file, 0)
        waitUntil("local image preview published") {
            viewModel.uiState.value.archivePreview?.entryIndex == 0
        }
        viewModel.dismissArchivePreview()

        // Row download extracts the text entry to Downloads.
        viewModel.downloadArchiveEntry(file, 1)
        waitUntil("local entry extracted") { writer.writtenNames == listOf("notes.txt") }

        // Extract all saves every entry, structure plan included.
        viewModel.extractAllArchiveEntries(file)
        waitUntil("extract all saved every entry") {
            writer.writtenNames.sorted() ==
                listOf("data.bin", "notes.txt", "notes.txt", "pic.jpg")
        }
        // The old local-only refusal never fired.
        assertTrue(
            messages.filterIsInstance<UiText.Resource>().none {
                it.resource ==
                    Res.string.preview_archive_local_only
            }
        )
    }

    @Test
    fun `local only cbz rows preview comic pages from the device copy`() {
        val entries = listOf(
            "001.jpg" to ByteArray(64) { 1 },
            "002.jpg" to ByteArray(64) { 2 }
        )
        val zipBytes = archiveZipBytes(entries)
        val localFile = File.createTempFile("vc241-local-", ".cbz")
        localFile.writeBytes(zipBytes)
        localFile.deleteOnExit()
        val writer = RecordingDownloadWriter()
        val tracker = ArchiveDownloadTracker(FakeTransferDao().dao, ArchiveExtractionJobs())
        val localOnly = zipFile(zipBytes).copy(
            name = "comic.cbz",
            mimeType = "application/vnd.comicbook+zip",
            localPath = localFile.absolutePath,
            chatId = null,
            messageId = null,
            remoteFileId = null,
            remoteUniqueId = null,
            backupState = BackupState.NONE
        )
        val (viewModel, file) = buildViewModel(
            zipBytes, writer, tracker, fileOverride = localOnly
        )
        rule.setContent { MaterialTheme { } }
        awaitListing(viewModel, file)
        viewModel.onArchiveEntryTap(file, 1)
        waitUntil("local cbz page preview published") {
            viewModel.uiState.value.archivePreview?.entryIndex == 1
        }
        assertEquals(
            listOf(0, 1),
            viewModel.uiState.value.archivePreviewEntries
        )
    }
}
