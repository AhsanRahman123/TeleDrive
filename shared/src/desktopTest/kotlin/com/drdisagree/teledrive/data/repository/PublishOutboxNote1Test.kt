package com.drdisagree.teledrive.data.repository

import com.drdisagree.teledrive.core.crypto.SecureFileDeleter
import com.drdisagree.teledrive.core.publish.PublishOutboxDrainer
import com.drdisagree.teledrive.core.telegram.TelegramException
import com.drdisagree.teledrive.data.local.entity.FileEntity
import com.drdisagree.teledrive.data.local.entity.FolderEntity
import com.drdisagree.teledrive.data.local.entity.PendingDeleteEntity
import com.drdisagree.teledrive.domain.model.BackupState
import com.drdisagree.teledrive.domain.model.FileCategory
import com.drdisagree.teledrive.domain.repository.TransferRepository
import com.drdisagree.teledrive.testing.unused
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc189 Note 1 regression tests (diagnosis plan (d)): the 362-file restore
 * reproduction, the poison pill, MESSAGE_NOT_MODIFIED, clear-under-concurrent
 * sync, pending-delete isolation, and the dead-letter cap + manual retry.
 */
class PublishOutboxNote1Test {

    private val harness = SyncHarness()
    private val database = harness.database
    private val files = database.fileDao()
    private val folders = database.folderDao()
    private val telegram = harness.telegram

    @After
    fun tearDown() = harness.close()

    @Test
    fun `bulk restore of 362 files drains to zero in one run`() = runBlocking {
        seedRemoteFiles(362)
        val ids = (0 until 362).map { fileId(it) }
        trash().moveFilesToTrash(ids)
        assertEquals(362, files.pendingPublishCount())

        // vc253: capture before restore — restore is what kicks the
        // scheduler; the drain itself does not. Capturing after restore
        // made this assertion a race (failed on vc252 code in CI).
        val kicksBefore = harness.scheduler.kicks
        trash().restoreFiles(ids)
        assertEquals(362, files.pendingPublishCount())

        val drained = drainer().drain(isStopped = { false })

        assertTrue(drained)
        assertEquals(0, files.pendingPublishCount())
        assertEquals(362, telegram.editedCaptions.size)
        // Every published caption carries the restored state: not trashed,
        // back in its pre-trash folder.
        for (index in 0 until 362) {
            val manifest = harness.codec.decode(telegram.editedCaptions.getValue(index + 1L))!!
            assertNull("file $index still trashed in caption", manifest.trashedAt)
            assertEquals("fld", manifest.folderId)
        }
        assertTrue(harness.scheduler.kicks > kicksBefore)
    }

    @Test
    fun `one poison row cannot block the other 361 files`() = runBlocking {
        seedRemoteFiles(362)
        val ids = (0 until 362).map { fileId(it) }
        trash().moveFilesToTrash(ids)
        trash().restoreFiles(ids)
        val baselineBefore = files.byId(fileId(0))!!.remoteBase
        // First file in deterministic batch order (addedAt, id) is the poison.
        telegram.onEditCaption = { messageId ->
            if (messageId == 1L) throw TelegramException(400, "MESSAGE_ID_INVALID")
        }

        val drained = drainer().drain(isStopped = { false })

        assertFalse(drained)
        assertEquals(1, files.pendingPublishCount())
        assertEquals(361, telegram.editedCaptions.size)
        val poison = files.byId(fileId(0))!!
        assertTrue(poison.pendingPublish)
        assertEquals(1, poison.publishAttempts)
        assertTrue(poison.lastPublishError!!.contains("MESSAGE_ID_INVALID"))
        assertEquals(baselineBefore, poison.remoteBase)

        // A second drain attempts only the poison row and still does not spin
        // or lose it; after the cap it is dead-lettered out of the fetch.
        drainer().drain(isStopped = { false })
        assertEquals(2, files.byId(fileId(0))!!.publishAttempts)
        drainer().drain(isStopped = { false })
        assertEquals(3, files.byId(fileId(0))!!.publishAttempts)
        assertEquals(1, files.failedPublishCount())
        assertTrue(files.pendingPublish(100).isEmpty())
        // Still pending and counted — never silently dropped.
        assertEquals(1, files.pendingPublishCount())

        // Manual retry (Home failed-items surface) resets it to full priority.
        files.resetFailedPublishAttempts()
        assertEquals(0, files.byId(fileId(0))!!.publishAttempts)
        assertEquals(1, files.pendingPublish(100).size)
    }

    @Test
    fun `message not modified is treated as a successful publish`() = runBlocking {
        seedRemoteFiles(1)
        files.markPendingPublish(listOf(fileId(0)))
        telegram.onEditCaption = {
            throw TelegramException(400, "Bad Request: MESSAGE_NOT_MODIFIED")
        }

        val drained = drainer().drain(isStopped = { false })

        assertTrue(drained)
        val row = files.byId(fileId(0))!!
        assertFalse(row.pendingPublish)
        assertNotNull(row.remoteBase)
        assertEquals(0, row.publishAttempts)
    }

    @Test
    fun `clear survives a concurrent reconcile touching only unrelated fields`() = runBlocking {
        seedRemoteFiles(1)
        files.markPendingPublish(listOf(fileId(0)))
        var rewritten = false
        telegram.onEditCaption = {
            if (!rewritten) {
                rewritten = true
                // The way SyncRepositoryImpl.reconcile upserts a whole new row:
                // same manifest-relevant fields, different unrelated ones.
                val current = files.byId(fileId(0))!!
                files.upsert(
                    current.copy(remoteFileId = "remote-changed", remoteUniqueId = "unique-changed")
                )
            }
        }

        drainer().drain(isStopped = { false })

        assertFalse(files.byId(fileId(0))!!.pendingPublish)
    }

    @Test
    fun `clear is deferred when a publisher-owned field changes mid-publish`() = runBlocking {
        folders.upsert(folder("other"))
        seedRemoteFiles(1)
        files.markPendingPublish(listOf(fileId(0)))
        var moved = false
        telegram.onEditCaption = {
            if (!moved) {
                moved = true
                val current = files.byId(fileId(0))!!
                files.upsert(current.copy(folderId = "other"))
            }
        }

        drainer().drain(isStopped = { false })

        val row = files.byId(fileId(0))!!
        assertTrue(row.pendingPublish)
        assertEquals("other", row.folderId)
    }

    @Test
    fun `a failing pending delete group does not block file publishing`() = runBlocking {
        seedRemoteFiles(2)
        files.markPendingPublish(listOf(fileId(0), fileId(1)))
        database.pendingDeleteDao().upsertAll(
            listOf(PendingDeleteEntity(TEST_CHAT, 9_999L, fileId(0)))
        )
        telegram.failDeletesWith = TelegramException(500, "Internal error")

        val drained = drainer().drain(isStopped = { false })

        assertTrue(drained)
        assertEquals(0, files.pendingPublishCount())
        assertEquals(2, telegram.editedCaptions.size)
        // The delete stays queued for the next drain.
        assertEquals(
            listOf(9_999L),
            database.pendingDeleteDao().messageIdsIn(TEST_CHAT)
        )
    }

    @Test
    fun `local-only and split rows in the mix defer without blocking others`() = runBlocking {
        seedRemoteFiles(3)
        files.upsert(
            file(100, folderId = "fld").copy(
                chatId = null, messageId = null, pendingPublish = true
            )
        )
        files.upsert(
            file(101, folderId = "fld").copy(partCount = 3, pendingPublish = true)
        )
        files.markPendingPublish(listOf(fileId(0), fileId(1), fileId(2)))

        val drained = drainer().drain(isStopped = { false })

        // The local-only row remains (deferred), so the drain is not complete,
        // but every publishable row — including the split file — published.
        assertFalse(drained)
        assertEquals(1, files.pendingPublishCount())
        assertTrue(files.byId(fileId(100))!!.pendingPublish)
        assertFalse(files.byId(fileId(101))!!.pendingPublish)
    }

    private suspend fun seedRemoteFiles(count: Int) {
        folders.upsert(folder("fld"))
        files.upsertAll((0 until count).map { file(it, folderId = "fld") })
    }

    private fun fileId(index: Int) = "f%03d".format(index)

    private fun file(index: Int, folderId: String?) = FileEntity(
        id = fileId(index),
        folderId = folderId,
        name = "${fileId(index)}.jpg",
        sizeBytes = 10,
        mimeType = "image/jpeg",
        category = FileCategory.IMAGE,
        localPath = null,
        contentHash = null,
        chatId = if (index % 2 == 0) TEST_CHAT else TEST_CHAT + 1,
        messageId = index + 1L,
        remoteFileId = "remote-${index + 1}",
        remoteUniqueId = "unique-${index + 1}",
        backupState = BackupState.BACKED_UP,
        createdAt = 1_000,
        modifiedAt = 1_000,
        addedAt = 1_000L + index
    )

    private fun folder(id: String) = FolderEntity(
        id = id,
        chatId = TEST_CHAT,
        parentId = null,
        name = id,
        createdAt = 1_000,
        modifiedAt = 1_000,
        changedAt = 1_000
    )

    private fun drainer() = PublishOutboxDrainer(
        fileDao = files,
        folderDao = folders,
        pendingDeleteDao = database.pendingDeleteDao(),
        telegramClient = telegram,
        manifestPublisher = FileManifestPublisher(
            telegram, harness.codec, harness.folderPaths, database.filePartDao()
        ),
        folderStateSynchronizer = harness.folderState,
        tombstoneDao = database.folderTombstoneDao(),
        database = database
    )

    private fun trash() = TrashRepositoryImpl(
        storagePaths = harness.storagePaths,
        fileDao = files,
        folderDao = folders,
        backupDao = database.backupDao(),
        thumbnailDao = database.thumbnailDao(),
        telegramClient = telegram,
        secureFileDeleter = SecureFileDeleter(),
        publishScheduler = harness.scheduler,
        pendingDeleteDao = database.pendingDeleteDao(),
        filePartDao = database.filePartDao(),
        activeChannel = harness.activeChannel,
        transferRepository = unused<TransferRepository>(),
        tombstoneDao = database.folderTombstoneDao()
    )
}
