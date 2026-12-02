package com.drdisagree.teledrive.data.repository

import com.drdisagree.teledrive.core.common.AppResult
import com.drdisagree.teledrive.data.local.entity.FileEntity
import com.drdisagree.teledrive.data.local.entity.FolderEntity
import com.drdisagree.teledrive.domain.model.BackupState
import com.drdisagree.teledrive.domain.model.FileCategory
import com.drdisagree.teledrive.domain.repository.SyncStats
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * vc193 Item 1c: reconcile must REPAIR rows bound to a non-active storage
 * chat (the vc191 S1 guard preserved them forever, leaving loaded traps for
 * the folder / Preview / trash seams), and must not keep a folderId that
 * names a folder which does not exist in the scanned chat.
 */
class ForeignChatRepairSyncTest {

    private val harness = SyncHarness()
    private val telegram = harness.telegram
    private val files = harness.database.fileDao()
    private val folders = harness.database.folderDao()

    @After
    fun tearDown() = harness.close()

    @Test
    fun `foreign chat row with a local copy is detached not preserved`() = runBlocking<Unit> {
        val localCopy = File.createTempFile("foreign-row", ".db").apply { writeText("local") }
        files.upsert(
            file(
                id = "f1",
                chatId = OTHER_CHAT,
                messageId = 40,
                localPath = localCopy.absolutePath
            )
        )
        // The same file (manifest id f1) is scanned in the ACTIVE chat at a
        // different message number — the cross-chat tangle from the field DB.
        telegram.documents = listOf(
            document(41, harness.caption(manifest("f1", "f1.db")))
        )

        stats(harness.newSync().fullResync())

        val repaired = files.byId("f1")
        assertNotNull("local row must survive the repair", repaired)
        assertEquals("f1.db", repaired!!.name)
        assertEquals(localCopy.absolutePath, repaired.localPath)
        assertNull("stale remote binding must be cleared", repaired.messageId)
        assertNull(repaired.remoteFileId)
        assertNull(repaired.remoteUniqueId)
        assertEquals(BackupState.NONE, repaired.backupState)

        // The next pass re-homes the detached row onto the active chat's
        // message via its manifest identity — it is never left preserved.
        stats(harness.newSync().fullResync())
        val rehomed = files.byId("f1")!!
        assertEquals(TEST_CHAT, rehomed.chatId)
        assertEquals(41L, rehomed.messageId)
        localCopy.delete()
    }

    @Test
    fun `foreign chat row without a local copy is removed then rehomed`() = runBlocking {
        files.upsert(file(id = "f1", chatId = OTHER_CHAT, messageId = 40, localPath = null))
        telegram.documents = listOf(
            document(41, harness.caption(manifest("f1", "f1.db")))
        )

        stats(harness.newSync().fullResync())
        assertNull(
            "remote-only foreign row must not be preserved as a loaded trap",
            files.byId("f1")
        )

        stats(harness.newSync().fullResync())
        val rehomed = files.byId("f1")
        assertNotNull("the active chat's document must be indexed fresh", rehomed)
        assertEquals(TEST_CHAT, rehomed!!.chatId)
        assertEquals(41L, rehomed.messageId)
    }

    @Test
    fun `row naming a non existent folder is rehomed to root`() = runBlocking {
        // The folder row must exist for the files.folderId foreign key to
        // accept the seed at all; the reachable field shape (and the one
        // reconcile's exists(id, chatId) gate is about) is a folder owned
        // by the OTHER chat — present in the table, absent for this chat.
        folders.upsert(
            FolderEntity(
                id = GHOST_FOLDER,
                chatId = OTHER_CHAT,
                parentId = null,
                name = "ghost",
                createdAt = 1_000,
                modifiedAt = 1_000,
                changedAt = 1_000
            )
        )
        files.upsert(
            file(id = "f2", chatId = TEST_CHAT, messageId = 42, localPath = null)
                .copy(folderId = GHOST_FOLDER)
        )
        telegram.documents = listOf(
            document(
                42,
                harness.caption(manifest("f2", "f2.db", folderId = GHOST_FOLDER))
            )
        )

        stats(harness.newSync().fullResync())

        val repaired = files.byId("f2")
        assertNotNull(repaired)
        assertNull("dead folderId must not be kept", repaired!!.folderId)
        assertEquals(TEST_CHAT, repaired.chatId)
        assertEquals(42L, repaired.messageId)
    }

    @Test
    fun `healthy same chat row passes through reconcile unchanged`() = runBlocking {
        telegram.documents = listOf(
            document(50, harness.caption(manifest("f3", "c.jpg")))
        )
        stats(harness.newSync().fullResync())
        val before = files.byId("f3")
        assertNotNull(before)

        val second = stats(harness.newSync().fullResync())

        assertEquals(0, second.inserted)
        assertEquals(0, second.updated)
        assertEquals(0, second.detachedFromRemote)
        assertEquals(before, files.byId("f3"))
    }

    private fun file(
        id: String,
        chatId: Long,
        messageId: Long,
        localPath: String?
    ) = FileEntity(
        id = id,
        folderId = null,
        name = "$id.db",
        sizeBytes = 10,
        mimeType = "application/octet-stream",
        category = FileCategory.OTHER,
        localPath = localPath,
        contentHash = null,
        chatId = chatId,
        messageId = messageId,
        remoteFileId = "remote-$messageId",
        remoteUniqueId = "unique-$messageId",
        backupState = BackupState.BACKED_UP,
        createdAt = 1_000,
        modifiedAt = 1_000,
        addedAt = 1_000
    )

    private fun stats(result: AppResult<SyncStats>): SyncStats =
        (result as AppResult.Success).value

    private companion object {
        const val OTHER_CHAT = 88L
        const val GHOST_FOLDER = "ghost-folder"
    }
}
