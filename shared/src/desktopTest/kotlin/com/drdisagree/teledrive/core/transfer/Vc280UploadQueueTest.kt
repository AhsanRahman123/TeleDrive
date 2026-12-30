package com.drdisagree.teledrive.core.transfer

import com.drdisagree.teledrive.core.crypto.StreamCrypto
import com.drdisagree.teledrive.core.dispatchers.DispatcherProvider
import com.drdisagree.teledrive.core.files.AppStoragePaths
import com.drdisagree.teledrive.core.media.ThumbnailStore
import com.drdisagree.teledrive.core.network.NetworkMonitor
import com.drdisagree.teledrive.core.network.NetworkStatus
import com.drdisagree.teledrive.core.telegram.TelegramClient
import com.drdisagree.teledrive.data.local.entity.FileEntity
import com.drdisagree.teledrive.data.local.entity.FilePartEntity
import com.drdisagree.teledrive.data.local.entity.TransferEntity
import com.drdisagree.teledrive.data.remote.telegram.ManifestCodec
import com.drdisagree.teledrive.data.repository.ActiveChannel
import com.drdisagree.teledrive.data.repository.FakeSettings
import com.drdisagree.teledrive.data.repository.FolderPathResolver
import com.drdisagree.teledrive.data.repository.SyncHarness
import com.drdisagree.teledrive.domain.model.BackupState
import com.drdisagree.teledrive.domain.model.FileCategory
import com.drdisagree.teledrive.domain.model.TransferState
import com.drdisagree.teledrive.domain.model.TransferType
import com.drdisagree.teledrive.domain.model.UserPreferences
import com.drdisagree.teledrive.testing.unused
import java.io.File
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.time.Duration.Companion.seconds
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc280 RED (upstream 27d131aa stuck-transfer seam +
 * 4f829594 cancelled-parts seam, on this fork's shape):
 *
 * - A transfer dying with a Throwable that is not an
 *   Exception (Error from a native/linkage failure)
 *   escaped execute() and the drainer's per-slot catch,
 *   cancelling every sibling slot and killing the queue.
 *   It must fail alone with the unexpected-error message
 *   and the queue must move on.
 * - A slot dying outside the executor (network monitor
 *   throwing an Error) must not kill the drain either.
 * - Cancelling during preparation bypassed the split
 *   path's part discard: a first upload kept orphan
 *   parts in the channel, while a re-upload of a file
 *   already in the channel must keep its parts.
 */
class Vc280UploadQueueTest {

    private val harness = SyncHarness()
    private val database = harness.database
    private val workDir: File = Files.createTempDirectory("vc280").toFile()
    private val source = File(workDir, "big.vhdx").apply { writeBytes(ByteArray(600) { 7 }) }
    private val deleted = mutableListOf<Long>()

    @After
    fun tearDown() {
        harness.close()
        workDir.deleteRecursively()
    }

    @Test
    fun `a transfer dying with an Error fails alone and the queue moves on`() = runBlocking {
        recordFile(messageId = null)
        queueTransfer("t1", fileId = "f1", createdAt = 1)
        queueTransfer("t2", fileId = null, createdAt = 2)
        val drainer = drainer(
            telegram = telegramClient(poisonEnsureChat = true),
            network = FakeNetworkMonitor(NetworkStatus.UNMETERED)
        )

        val result = withTimeout(30.seconds) {
            drainer.drain(isStopped = { false }, onTerminalFailure = {})
        }

        assertEquals(TransferDrainResult.COMPLETED, result)
        assertEquals(TransferState.FAILED, database.transferDao().byId("t1")!!.state)
        assertEquals(
            "getUnexpected",
            database.transferDao().byId("t1")!!.errorMessage
        )
        // The next queued transfer still ran (and failed
        // on its own missing file reference).
        assertEquals(TransferState.FAILED, database.transferDao().byId("t2")!!.state)
    }

    @Test
    fun `a slot dying with an Error outside the executor does not kill the drain`() = runBlocking {
        queueTransfer("t1", fileId = null, createdAt = 1)
        val poisonedOnce = AtomicBoolean(false)
        val network = object : NetworkMonitor {
            override val status: Flow<NetworkStatus> =
                MutableStateFlow(NetworkStatus.UNMETERED)

            override fun currentStatus(): NetworkStatus {
                if (poisonedOnce.compareAndSet(false, true)) {
                    throw AssertionError("network monitor exploded")
                }
                return NetworkStatus.UNMETERED
            }
        }
        val drainer = drainer(
            telegram = telegramClient(poisonEnsureChat = false),
            network = network
        )

        val result = withTimeout(30.seconds) {
            drainer.drain(isStopped = { false }, onTerminalFailure = {})
        }

        assertEquals(TransferDrainResult.COMPLETED, result)
        assertEquals(TransferState.FAILED, database.transferDao().byId("t1")!!.state)
    }

    @Test
    fun `cancelling a first upload during preparation drops its sent parts`() = runBlocking {
        recordFile(messageId = null)
        recordParts(1)
        queueTransfer("t1", fileId = "f1", createdAt = 1, state = TransferState.CANCELLED)

        val outcome = executor(telegramClient(poisonEnsureChat = false))
            .execute(database.transferDao().byId("t1")!!)

        assertEquals(TransferOutcome.Canceled, outcome)
        assertEquals(listOf(10L), deleted)
        assertTrue(database.filePartDao().partsOf("f1").isEmpty())
    }

    @Test
    fun `cancelling a re-upload during preparation keeps the channel parts`() = runBlocking {
        recordFile(messageId = 10L)
        recordParts(2)
        queueTransfer("t1", fileId = "f1", createdAt = 1, state = TransferState.CANCELLED)

        val outcome = executor(telegramClient(poisonEnsureChat = false))
            .execute(database.transferDao().byId("t1")!!)

        assertEquals(TransferOutcome.Canceled, outcome)
        assertTrue(deleted.isEmpty())
        assertEquals(2, database.filePartDao().partsOf("f1").size)
    }

    private suspend fun recordFile(messageId: Long?) {
        database.fileDao().upsert(
            FileEntity(
                id = "f1",
                folderId = null,
                name = "big.vhdx",
                sizeBytes = source.length(),
                mimeType = "application/octet-stream",
                category = FileCategory.OTHER,
                localPath = source.absolutePath,
                contentHash = null,
                chatId = if (messageId != null) 1 else null,
                messageId = messageId,
                remoteFileId = messageId?.let { "r0" },
                remoteUniqueId = messageId?.let { "u0" },
                backupState = if (messageId != null) {
                    BackupState.BACKED_UP
                } else {
                    BackupState.QUEUED
                },
                partCount = 2,
                createdAt = 1,
                modifiedAt = 1,
                addedAt = 1
            )
        )
    }

    private suspend fun recordParts(count: Int) {
        repeat(count) { index ->
            database.filePartDao().upsert(
                FilePartEntity(
                    fileId = "f1",
                    partIndex = index,
                    chatId = 1,
                    messageId = 10L + index,
                    remoteFileId = "r$index",
                    remoteUniqueId = "u$index",
                    plainOffset = index * 300L,
                    plainSize = 300,
                    storedSize = 300,
                    uploadedAt = 1
                )
            )
        }
    }

    private suspend fun queueTransfer(
        id: String,
        fileId: String?,
        createdAt: Long,
        state: TransferState = TransferState.QUEUED
    ) {
        database.transferDao().upsert(
            TransferEntity(
                id = id,
                type = TransferType.UPLOAD,
                fileId = fileId,
                displayName = id,
                localPath = null,
                chatId = null,
                messageId = null,
                remoteFileId = null,
                sizeBytes = source.length(),
                state = state,
                createdAt = createdAt,
                updatedAt = createdAt
            )
        )
    }

    private fun telegramClient(poisonEnsureChat: Boolean): TelegramClient =
        object : TelegramClient by unused() {
            override suspend fun deleteMessages(chatId: Long, messageIds: List<Long>) {
                deleted += messageIds
            }

            override suspend fun ensureStorageChat(knownChatId: Long?): Long {
                if (poisonEnsureChat) throw AssertionError("native layer exploded")
                return 1L
            }
        }

    private fun executor(telegram: TelegramClient): TransferExecutor {
        val settings = FakeSettings(
            UserPreferences(
                storageChatId = null,
                transferConcurrency = 1,
                transferRetryCount = 0
            )
        )
        val codec = ManifestCodec(StreamCrypto(), unused())
        val thumbnails = object : ThumbnailStore {
            override suspend fun thumbnailBytes(fileId: String): ByteArray? = null
            override suspend fun uploadThumbnailFile(fileId: String): File? = null
        }
        val paths = object : AppStoragePaths by unused() {
            override val filesDir: File = workDir
            override val cacheDir: File = workDir
        }
        val dispatchers = object : DispatcherProvider {
            override val main = Dispatchers.Unconfined
            override val io = Dispatchers.IO
            override val default = Dispatchers.Default
        }
        val icons = ApkIconUploader(unused(), unused(), StreamCrypto(), unused(), unused())
        return TransferExecutor(
            messages = namedErrorMessages(),
            storagePaths = paths,
            telegramClient = telegram,
            transferDao = database.transferDao(),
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
                database.folderDao(),
                ActiveChannel(settings),
                database.folderTombstoneDao()
            ),
            thumbnailStore = thumbnails,
            streamCrypto = StreamCrypto(),
            wrappedKeyRepository = unused(),
            downloadWriter = unused(),
            fileImporter = unused(),
            settingsRepository = settings,
            filePartDao = database.filePartDao(),
            partUploader = PartUploader(
                paths, telegram, database.filePartDao(), codec, StreamCrypto(), unused(),
                thumbnails, dispatchers, icons
            ),
            partDownloader = PartDownloader(
                telegram, database.filePartDao(), StreamCrypto(), unused(), dispatchers
            ),
            apkIconUploader = icons,
            localCopyDeleder = unused()
        )
    }

    private fun drainer(
        telegram: TelegramClient,
        network: NetworkMonitor
    ): TransferQueueDrainer {
        val settings = FakeSettings(
            UserPreferences(
                storageChatId = null,
                transferConcurrency = 1,
                transferRetryCount = 0
            )
        )
        return TransferQueueDrainer(
            transferDao = database.transferDao(),
            fileDao = database.fileDao(),
            transferExecutor = executor(telegram),
            backupSessionTracker = NoOpBackupSessionTracker(),
            settingsRepository = settings,
            networkMonitor = network,
            powerMonitor = FakePowerMonitor(true),
            backupResumeScheduler = RecordingBackupResumeScheduler()
        )
    }
}
