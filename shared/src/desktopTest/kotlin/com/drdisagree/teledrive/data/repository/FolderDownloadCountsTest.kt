package com.drdisagree.teledrive.data.repository

import com.drdisagree.teledrive.data.local.entity.FileEntity
import com.drdisagree.teledrive.data.local.entity.FolderEntity
import com.drdisagree.teledrive.domain.model.BackupState
import com.drdisagree.teledrive.domain.model.FileCategory
import com.drdisagree.teledrive.domain.model.FolderDownloadState
import com.drdisagree.teledrive.domain.model.folderDownloadState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * vc224 — DAO-level test of the recursive folder download counts, using the
 * same real (file-backed, BundledSQLiteDriver) Room DB pattern as
 * FolderTotalSizeTest / SyncHarness — the project's existing DAO test pattern.
 */
class FolderDownloadCountsTest {

    private val harness = SyncHarness()
    private val folders = harness.database.folderDao()
    private val files = harness.database.fileDao()

    @After fun tearDown() = harness.close()

    private suspend fun states(): Map<String, FolderDownloadState> =
        folders.folderDownloadCounts(TEST_CHAT)
            .associate { it.folderId to folderDownloadState(it.totalFiles, it.localFiles) }

    @Test
    fun `grandchild local file makes grandparent partial, all local makes full, deleting local copy returns to none`() = runBlocking {
        folders.upsert(folder("root")); folders.upsert(folder("mid", "root")); folders.upsert(folder("leaf", "mid"))
        folders.upsert(folder("empty"))
        files.upsert(file("a", "leaf", local = true))
        files.upsert(file("b", "leaf", local = false))

        var s = states()
        assertEquals(FolderDownloadState.PARTIAL, s["root"])
        assertEquals(FolderDownloadState.PARTIAL, s["mid"])
        assertEquals(FolderDownloadState.PARTIAL, s["leaf"])
        assertEquals(FolderDownloadState.NONE, s["empty"])

        // Make the remaining file local -> whole subtree FULL.
        files.upsert(file("b", "leaf", local = true))
        s = states()
        assertEquals(FolderDownloadState.FULL, s["root"])
        assertEquals(FolderDownloadState.FULL, s["leaf"])

        // Delete both local copies (localPath -> null) -> back to NONE.
        files.upsert(file("a", "leaf", local = false))
        files.upsert(file("b", "leaf", local = false))
        s = states()
        assertEquals(FolderDownloadState.NONE, s["root"])
        assertEquals(FolderDownloadState.NONE, s["leaf"])
    }

    @Test
    fun `trashed files and trashed folders are excluded and flow emits live`() = runBlocking {
        folders.upsert(folder("root"))
        files.upsert(file("a", "root", local = true))
        files.upsert(file("t", "root", local = true).copy(trashedAt = 5L))
        val counts = folders.observeFolderDownloadCounts(TEST_CHAT).first()
            .associate { it.folderId to (it.totalFiles to it.localFiles) }
        assertEquals(1 to 1, counts["root"])
    }

    private fun folder(id: String, parentId: String? = null) = FolderEntity(
        id = id, chatId = TEST_CHAT, parentId = parentId, name = id,
        createdAt = 1_000, modifiedAt = 1_000, changedAt = 1_000
    )

    private fun file(id: String, folderId: String, local: Boolean) = FileEntity(
        id = id, folderId = folderId, name = "$id.jpg", sizeBytes = 10,
        mimeType = "image/jpeg", category = FileCategory.IMAGE,
        localPath = if (local) "/data/$id.jpg" else null,
        contentHash = null, chatId = TEST_CHAT, messageId = null,
        remoteFileId = null, remoteUniqueId = null, backupState = BackupState.NONE,
        createdAt = 1_000, modifiedAt = 1_000, addedAt = 1_000
    )
}
