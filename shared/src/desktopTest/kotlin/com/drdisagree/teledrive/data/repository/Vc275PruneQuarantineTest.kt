package com.drdisagree.teledrive.data.repository

import com.drdisagree.teledrive.core.common.AppResult
import com.drdisagree.teledrive.data.local.entity.FileEntity
import com.drdisagree.teledrive.data.local.entity.FolderEntity
import com.drdisagree.teledrive.domain.model.BackupState
import com.drdisagree.teledrive.domain.model.FileCategory
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * vc275 Note 6: a complete sync scan that no longer sees a file's
 * message must NOT hard-delete it silently (test-a.txt vanishing
 * from folderA). It moves to Trash with its pre-trash folder,
 * restorable, and a removal notice is announced.
 */
class Vc275PruneQuarantineTest {

    private val harness = SyncHarness()
    private val telegram = harness.telegram
    private val files = harness.database.fileDao()
    private val folders = harness.database.folderDao()

    @After
    fun tearDown() = harness.close()

    private suspend fun seedFolderA() {
        folders.upsert(
            FolderEntity(
                id = "folderA",
                chatId = TEST_CHAT,
                parentId = null,
                name = "folderA",
                createdAt = 1_000,
                modifiedAt = 1_000,
                changedAt = 1_000
            )
        )
        files.upsert(
            FileEntity(
                id = "test-a",
                folderId = "folderA",
                name = "test-a.txt",
                sizeBytes = 20,
                mimeType = "text/plain",
                category = FileCategory.DOCUMENT,
                localPath = null,
                contentHash = null,
                chatId = TEST_CHAT,
                messageId = 40,
                remoteFileId = "remote-40",
                remoteUniqueId = "unique-40",
                backupState = BackupState.BACKED_UP,
                createdAt = 1_000,
                modifiedAt = 1_000,
                addedAt = 1_000
            )
        )
    }

    @Test
    fun `pruned file goes to trash with notice not hard delete`() =
        runBlocking<Unit> {
            seedFolderA()
            // Complete scan of the chat does not return message 40.
            telegram.documents = listOf(
                document(41, harness.caption(manifest("other", "other.txt")))
            )
            val sync = harness.newSync()
            val notice = async {
                withTimeoutOrNull(10_000) { sync.removalNotices.first { it > 0 } }
            }
            val result = sync.fullResync()
            assertEquals(
                1,
                (result as AppResult.Success).value.detachedFromRemote
            )
            val row = files.byId("test-a")
            assertNotNull("row must survive in Trash", row)
            assertNotNull("row must be trashed", row!!.trashedAt)
            assertEquals("folderA", row.preTrashFolderId)
            assertNull(row.folderId)
            // Trash mutation must mark pendingPublish atomically
            // or reconciliation restores the old folder state.
            assertEquals(true, row.pendingPublish)
            assertEquals(1, notice.await())
        }

    @Test
    fun `seen file is untouched and no notice`() = runBlocking<Unit> {
        seedFolderA()
        telegram.documents = listOf(
            document(
                40,
                harness.caption(
                    manifest("test-a", "test-a.txt", folderId = "folderA")
                )
            )
        )
        val sync = harness.newSync()
        val result = sync.fullResync()
        assertEquals(
            0,
            (result as AppResult.Success).value.detachedFromRemote
        )
        val row = files.byId("test-a")
        assertNotNull(row)
        assertNull(row!!.trashedAt)
        assertEquals("folderA", row.folderId)
    }

    @Test
    fun `removal notice survives prune before UI collects`() =
        runBlocking<Unit> {
            seedFolderA()
            telegram.documents = listOf(
                document(41, harness.caption(manifest("other", "other.txt")))
            )
            val sync = harness.newSync()
            // Prune happens BEFORE any collector exists.
            sync.fullResync()
            val late = withTimeoutOrNull(5_000) {
                sync.removalNotices.first { it > 0 }
            }
            assertEquals(1, late)
        }
}
