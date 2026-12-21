package com.drdisagree.teledrive.data.repository

import com.drdisagree.teledrive.core.telegram.RemoteDocument
import com.drdisagree.teledrive.data.local.entity.BackupLinkEntity
import com.drdisagree.teledrive.data.local.entity.FileEntity
import com.drdisagree.teledrive.data.local.entity.StorageChannelEntity
import com.drdisagree.teledrive.data.remote.telegram.RemoteFileManifest
import com.drdisagree.teledrive.domain.model.BackupState
import com.drdisagree.teledrive.domain.model.FileCategory
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

/** vc250 proof rows: auto-backup clone, delete per-channel, cross-drive copy. */
class BackupDriveTest {

    private fun file(id: String = "file-1", chatId: Long = MAIN, messageId: Long = 10) =
        FileEntity(
            id = id,
            folderId = null,
            name = "movie.mkv",
            sizeBytes = 1000,
            mimeType = "video/x-matroska",
            category = FileCategory.VIDEO,
            localPath = null,
            contentHash = "hash-1",
            chatId = chatId,
            messageId = messageId,
            remoteFileId = "remote-1",
            remoteUniqueId = "unique-1",
            backupState = BackupState.BACKED_UP,
            createdAt = 1,
            modifiedAt = 2,
            addedAt = 3
        )

    private fun doc(chatId: Long, messageId: Long, caption: String) = RemoteDocument(
        chatId = chatId,
        messageId = messageId,
        remoteFileId = "remote-$messageId",
        uniqueFileId = "unique-$messageId",
        fileName = "movie.mkv",
        mimeType = "video/x-matroska",
        sizeBytes = 1000,
        caption = caption,
        dateSeconds = 100
    )

    private suspend fun seed(h: SyncHarness): BackupDriveRepositoryImpl {
        val db = h.database
        db.storageChannelDao().upsert(
            StorageChannelEntity(MAIN, "TeleDrive Pranto Drive 1", addedAt = 1, lastOpenedAt = 1)
        )
        db.storageChannelDao().upsert(
            StorageChannelEntity(
                BACKUP, "TeleDrive Pranto Drive 1 Backup 1",
                kind = StorageChannelEntity.KIND_BACKUP, backupOfChatId = MAIN,
                addedAt = 1, lastOpenedAt = 1
            )
        )
        db.fileDao().upsert(file())
        val manifest = RemoteFileManifest(
            fileId = "file-1", name = "movie.mkv", folderPath = "Movies",
            mimeType = "video/x-matroska", sizeBytes = 1000,
            contentHash = "hash-1", createdAt = 1, modifiedAt = 2
        )
        h.telegram.documents = listOf(doc(MAIN, 10, h.caption(manifest)))
        val repo = BackupDriveRepositoryImpl(
            telegramClient = h.telegram,
            channelDao = db.storageChannelDao(),
            fileDao = db.fileDao(),
            filePartDao = db.filePartDao(),
            linkDao = db.backupLinkDao(),
            outboxDao = db.backupOutboxDao(),
            queueStateDao = db.backupQueueStateDao(),
            scanStateDao = db.backupScanStateDao(),
            manifestCodec = h.codec,
            folderPathResolver = h.folderPaths
        ).also {
            it.jobPacingMillis = { 0 }
            it.scanPagePacingMillis = 0
        }
        // Wait for durable queue state to load (starts paused).
        withTimeout(15_000) {
            while (repo.observeQueue().first().paused) delay(50)
        }
        return repo
    }

    private suspend fun awaitLink(h: SyncHarness): BackupLinkEntity =
        withTimeout(15_000) {
            while (true) {
                val link = h.database.backupLinkDao().byKey("file-1", BACKUP)
                if (link?.state == BackupLinkEntity.STATE_DONE) return@withTimeout link
                delay(100)
            }
            error("unreachable")
        }

    @Test
    fun `auto-backup clones with fresh id and keeps folder`() = runBlocking {
        SyncHarness().use { h ->
            val repo = seed(h)
            repo.enqueueForFile("file-1")
            val link = awaitLink(h)
            assertNotEquals("file-1", link.cloneFileId)
            assertTrue(h.telegram.forwardedCalls.any { it.first == MAIN && it.second == BACKUP })
            val cloneDoc = h.telegram.documents.first { it.chatId == BACKUP }
            val decoded = h.codec.decode(cloneDoc.caption)
            assertEquals(link.cloneFileId, decoded?.fileId)
            assertEquals("", decoded?.folderPath) // root file: path preserved as-is
            // Dedupe: enqueue again, no second forward.
            val before = h.telegram.forwardedCalls.size
            repo.enqueueForFile("file-1")
            delay(2000)
            assertEquals(before, h.telegram.forwardedCalls.size)
        }
    }

    @Test
    fun `delete in main keeps backup clone, delete in backup keeps main`() = runBlocking {
        SyncHarness().use { h ->
            val repo = seed(h)
            repo.enqueueForFile("file-1")
            val link = awaitLink(h)
            // Main delete: jobs cancelled, link orphaned, clone message untouched.
            repo.onSourceDeleted(listOf("file-1"))
            val orphaned = h.database.backupLinkDao().byKey("file-1", BACKUP)
            assertEquals(BackupLinkEntity.STATE_ORPHANED, orphaned?.state)
            assertTrue(link.cloneMessageId !in h.telegram.deletedMessages)
            // Backup delete: clone message deleted, main row/message untouched.
            assertTrue(repo.deleteClone(BACKUP, "file-1"))
            assertTrue(link.cloneMessageId in h.telegram.deletedMessages)
            assertTrue(10L !in h.telegram.deletedMessages)
            assertEquals("file-1", h.database.fileDao().byId("file-1")?.id)
        }
    }

    @Test
    fun `cross-drive copy keeps folder and move deletes source only`() = runBlocking {
        SyncHarness().use { h ->
            val repo = seed(h)
            h.database.storageChannelDao().upsert(
                StorageChannelEntity(OTHER, "TeleDrive Pranto Drive 2", addedAt = 1, lastOpenedAt = 1)
            )
            assertEquals(1, repo.copyToDrive(listOf("file-1"), OTHER, "Movies/2026"))
            val copies = h.database.fileDao().boundRowsInChat(OTHER)
            assertEquals(1, copies.size)
            assertNotEquals("file-1", copies.first().id)
            val copyDoc = h.telegram.documents.first { it.chatId == OTHER }
            assertEquals("Movies/2026", h.codec.decode(copyDoc.caption)?.folderPath)
            assertEquals("file-1", h.database.fileDao().byId("file-1")?.id)

            assertEquals(1, repo.moveToDrive(listOf("file-1"), OTHER, "Moved"))
            assertEquals(null, h.database.fileDao().byId("file-1"))
            assertTrue(10L in h.telegram.deletedMessages)
            assertEquals(2, h.database.fileDao().boundRowsInChat(OTHER).size)
        }
    }

    private companion object {
        const val MAIN = 100L
        const val BACKUP = 200L
        const val OTHER = 300L
    }
}
