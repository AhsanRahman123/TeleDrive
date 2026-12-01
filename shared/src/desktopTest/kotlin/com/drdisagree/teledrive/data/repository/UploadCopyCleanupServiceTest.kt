package com.drdisagree.teledrive.data.repository

import com.drdisagree.teledrive.core.common.AppResult
import com.drdisagree.teledrive.core.crypto.StreamCrypto
import com.drdisagree.teledrive.core.crypto.WrappedKeyRepository
import com.drdisagree.teledrive.core.files.AppStoragePaths
import com.drdisagree.teledrive.core.files.DeleteConsentRequest
import com.drdisagree.teledrive.core.files.FileImporter
import com.drdisagree.teledrive.core.files.Hashing
import com.drdisagree.teledrive.core.files.LocalCleanup
import com.drdisagree.teledrive.core.files.LocalCopyDeleter
import com.drdisagree.teledrive.core.files.NoteStore
import com.drdisagree.teledrive.core.media.MediaInfo
import com.drdisagree.teledrive.core.media.MediaMetadataExtractor
import com.drdisagree.teledrive.core.transfer.UploadCleanupAttemptResult
import com.drdisagree.teledrive.core.transfer.UploadCopyCleanupService
import com.drdisagree.teledrive.data.local.entity.FileEntity
import com.drdisagree.teledrive.data.local.entity.PendingUploadCleanupEntity
import com.drdisagree.teledrive.data.local.entity.UploadCleanupOutcome
import com.drdisagree.teledrive.domain.model.BackupState
import com.drdisagree.teledrive.domain.model.FileCategory
import com.drdisagree.teledrive.domain.repository.FileRepository
import com.drdisagree.teledrive.testing.unused
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc188 Note 6 §3 (diagnosis checks T-B1–B7, T-B9) against the real Room DB,
 * the real [FileRepositoryImpl.deleteLocalCopy] gate set and a fake TDLib.
 * T-B3's Android consent *UI* and T-B8's executor-level parted trigger cannot
 * run on desktop: T-B3 is covered here at the outcome-mapping seam (a
 * consent-carrying LocalCleanup becomes a durable CONSENT_REQUIRED row), and
 * both upload trigger points funnel through the same
 * TransferExecutor.releaseLocalCopy → recordAndAttempt path by construction.
 */
class UploadCopyCleanupServiceTest {

    private val harness = SyncHarness()
    private val fileDao = harness.database.fileDao()
    private val pendingDao = harness.database.pendingUploadCleanupDao()

    @After
    fun tearDown() = harness.close()

    private val localCopyDeleter = object : LocalCopyDeleter {
        override fun delete(paths: List<String>): LocalCleanup {
            var deleted = 0
            for (path in paths) {
                val file = File(path)
                if (!file.exists() || file.delete()) deleted++
            }
            return LocalCleanup(deletedCount = deleted)
        }

        override fun isGone(path: String): Boolean = !File(path).exists()
    }

    private fun repository() = FileRepositoryImpl(
        fileDao = fileDao,
        folderDao = harness.database.folderDao(),
        filePartDao = harness.database.filePartDao(),
        publishScheduler = harness.scheduler,
        localCopyDeleter = localCopyDeleter,
        telegramClient = harness.telegram,
        manifestCodec = harness.codec,
        folderPathResolver = harness.folderPaths,
        activeChannel = harness.activeChannel,
        noteStore = NoteStore(object : AppStoragePaths by harness.storagePaths {
            override val filesDir: File = harness.storagePaths.cacheDir
        }),
        streamCrypto = StreamCrypto(),
        wrappedKeyRepository = unused<WrappedKeyRepository>(),
        settingsRepository = harness.settings,
        fileImporter = unused<FileImporter>(),
        storagePaths = harness.storagePaths,
        mediaMetadataExtractor = object : MediaMetadataExtractor {
            override fun extract(file: File, mimeType: String) = MediaInfo(null, null, null)
        }
    )

    private fun service(fileRepository: FileRepository = repository()) = UploadCopyCleanupService(
        fileDao = fileDao,
        pendingDao = pendingDao,
        fileRepository = fileRepository,
        settingsRepository = harness.settings,
        storagePaths = harness.storagePaths
    )

    private fun localFile(): File {
        val directory = File(harness.storagePaths.filesDir, "local-copies").apply { mkdirs() }
        return File.createTempFile("teledrive-local-copy", ".bin", directory).apply {
            writeBytes(byteArrayOf(1, 2, 3, 4))
        }
    }

    private fun fileEntity(local: File, hash: String? = null) = FileEntity(
        id = "file-1",
        folderId = null,
        name = "file.bin",
        sizeBytes = local.length(),
        mimeType = "application/octet-stream",
        category = FileCategory.OTHER,
        localPath = local.absolutePath,
        contentHash = hash,
        chatId = TEST_CHAT,
        messageId = 100L,
        remoteFileId = "remote-1",
        remoteUniqueId = "unique-1",
        backupState = BackupState.BACKED_UP,
        createdAt = 1L,
        modifiedAt = 1L,
        addedAt = 1L
    )

    @Test
    fun `T-B1 happy path deletes the copy in the first attempt and leaves no pending row`() =
        runBlocking {
            val local = localFile()
            val hash = Hashing.sha256(local)
            fileDao.upsert(fileEntity(local, hash))

            // T-B9 sentinels: protected app data must be byte-identical afterwards.
            val tdlibDb = File(harness.storagePaths.filesDir, "tdlib/db/db.sqlite")
                .apply { parentFile.mkdirs(); writeBytes(byteArrayOf(7, 7, 7)) }
            val appDb = File(harness.storagePaths.filesDir, "teledrive.db")
                .apply { writeBytes(byteArrayOf(8, 8)) }

            val result = service().recordAndAttempt("file-1", local.absolutePath, hash)

            assertEquals(UploadCleanupAttemptResult.CLEANED, result)
            assertFalse(local.exists())
            assertNull(fileDao.byId("file-1")?.localPath)
            assertNull(pendingDao.byFileId("file-1"))
            assertEquals(0, service().strandedCopies().count)
            assertTrue(tdlibDb.readBytes().contentEquals(byteArrayOf(7, 7, 7)))
            assertTrue(appDb.readBytes().contentEquals(byteArrayOf(8, 8)))
            Unit
        }

    @Test
    fun `T-B2 transient TDLib unverified strands visibly, then a state-change retry cleans it`() =
        runBlocking {
            val local = localFile()
            val hash = Hashing.sha256(local)
            fileDao.upsert(fileEntity(local, hash))
            harness.telegram.failResolveFile = true

            val first = service().recordAndAttempt("file-1", local.absolutePath, hash)

            assertEquals(UploadCleanupAttemptResult.PENDING, first)
            assertTrue(local.isFile) // retained, not force-deleted
            val row = pendingDao.byFileId("file-1")
            assertEquals(UploadCleanupOutcome.UNVERIFIED_TDLIB.name, row?.lastOutcome)
            val stranded = service().strandedCopies()
            assertEquals(1, stranded.count)
            assertEquals(local.length(), stranded.measuredBytes) // measured, not DB size

            harness.telegram.failResolveFile = false
            service().retryPending("tdlib-ready")

            assertFalse(local.exists())
            assertNull(pendingDao.byFileId("file-1"))
            assertEquals(0, service().strandedCopies().count)
            Unit
        }

    @Test
    fun `T-B3 consent-required outcome is recorded and counted, not silently dropped`() =
        runBlocking {
            val local = localFile()
            val hash = Hashing.sha256(local)
            fileDao.upsert(fileEntity(local, hash))
            val consentingRepository = object : FileRepository by unused() {
                override suspend fun deleteLocalCopy(ids: List<String>): AppResult<LocalCleanup> =
                    AppResult.Success(
                        LocalCleanup(deletedCount = 0, consentRequest = DeleteConsentRequest())
                    )
            }

            val result = service(consentingRepository)
                .recordAndAttempt("file-1", local.absolutePath, hash)

            assertEquals(UploadCleanupAttemptResult.PENDING, result)
            assertTrue(local.isFile) // nothing deleted without consent
            assertEquals(
                UploadCleanupOutcome.CONSENT_REQUIRED.name,
                pendingDao.byFileId("file-1")?.lastOutcome
            )
            assertEquals(1, service().strandedCopies().count)
            Unit
        }

    @Test
    fun `T-B4 an external original path is preserved and never counted as stranded`() =
        runBlocking {
            val original = File.createTempFile("user-original", ".bin").apply {
                writeBytes(byteArrayOf(9, 8, 7, 6))
            }
            val hash = Hashing.sha256(original)
            fileDao.upsert(fileEntity(original, hash))

            val result = service().recordAndAttempt("file-1", original.absolutePath, hash)

            assertEquals(UploadCleanupAttemptResult.UNMANAGED_PRESERVED, result)
            assertTrue(original.isFile)
            assertEquals(original.absolutePath, fileDao.byId("file-1")?.localPath)
            assertNull(pendingDao.byFileId("file-1"))
            assertEquals(0, service().strandedCopies().count)
            original.delete()
            Unit
        }

    @Test
    fun `T-B5a a copy kept Available Offline before completion is never deleted`() = runBlocking {
        val local = localFile()
        val hash = Hashing.sha256(local)
        fileDao.upsert(fileEntity(local, hash).copy(isAvailableOffline = true))

        val result = service().recordAndAttempt("file-1", local.absolutePath, hash)

        assertEquals(UploadCleanupAttemptResult.KEPT_OFFLINE, result)
        assertTrue(local.isFile)
        assertNull(pendingDao.byFileId("file-1"))
        Unit
    }

    @Test
    fun `T-B5b a stranded copy pinned Available Offline before retry is preserved and cleared`() =
        runBlocking {
            val local = localFile()
            val hash = Hashing.sha256(local)
            fileDao.upsert(fileEntity(local, hash))
            harness.telegram.failResolveFile = true
            service().recordAndAttempt("file-1", local.absolutePath, hash)
            assertEquals(1, service().strandedCopies().count)

            fileDao.setAvailableOffline(listOf("file-1"), true)
            harness.telegram.failResolveFile = false
            service().retryPending("app-start")

            assertTrue(local.isFile)
            assertNull(pendingDao.byFileId("file-1")) // terminal KEPT_OFFLINE, not stranded
            assertEquals(0, service().strandedCopies().count)
            Unit
        }

    @Test
    fun `T-B6 a corrupted copy is blocked visibly and retries do not storm or bypass`() =
        runBlocking {
            val local = localFile()
            val hash = Hashing.sha256(local)
            fileDao.upsert(fileEntity(local, hash))
            local.writeBytes(byteArrayOf(5, 5, 5, 5)) // same length, different bytes

            val result = service().recordAndAttempt("file-1", local.absolutePath, hash)

            assertEquals(UploadCleanupAttemptResult.BLOCKED, result)
            assertTrue(local.isFile)
            val row = pendingDao.byFileId("file-1")
            assertEquals(UploadCleanupOutcome.HASH_MISMATCH.name, row?.lastOutcome)
            assertEquals(true, row?.blocked)
            assertEquals(1, service().strandedCopies().count) // visible, counted

            service().retryPending("app-start")
            service().retryPending("tdlib-ready")
            assertEquals(1, pendingDao.byFileId("file-1")?.attempts) // no retry storm
            assertTrue(local.isFile) // never bypassed
            Unit
        }

    @Test
    fun `T-B6b a size mismatch is blocked, and fixing the file lets a later retry proceed`() =
        runBlocking {
            val local = localFile()
            val hash = Hashing.sha256(local)
            fileDao.upsert(fileEntity(local, hash))
            local.writeBytes(byteArrayOf(1, 2, 3, 4, 5)) // grew after upload

            val result = service().recordAndAttempt("file-1", local.absolutePath, hash)
            assertEquals(UploadCleanupAttemptResult.BLOCKED, result)
            assertEquals(
                UploadCleanupOutcome.SIZE_MISMATCH.name,
                pendingDao.byFileId("file-1")?.lastOutcome
            )

            // The file changes back to the uploaded bytes: the block re-checks.
            local.writeBytes(byteArrayOf(1, 2, 3, 4))
            service().retryPending("app-start")
            assertFalse(local.exists())
            assertNull(pendingDao.byFileId("file-1"))
            Unit
        }

    @Test
    fun `T-B7 a row written before process death is cleaned by the next start's pass`() =
        runBlocking {
            val local = localFile()
            val hash = Hashing.sha256(local)
            fileDao.upsert(fileEntity(local, hash))
            // Exactly what recordAndAttempt writes before the transfer is
            // marked completed; then the "process" dies before any attempt.
            pendingDao.upsert(
                PendingUploadCleanupEntity(
                    fileId = "file-1",
                    localPath = local.absolutePath,
                    expectedSizeBytes = local.length(),
                    contentHash = hash,
                    createdAt = System.currentTimeMillis()
                )
            )

            // A fresh service instance stands in for the new process.
            service().retryPending("app-start")

            assertFalse(local.exists())
            assertNull(pendingDao.byFileId("file-1"))
            assertEquals(0, service().strandedCopies().count)
            Unit
        }
}
