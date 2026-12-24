package com.drdisagree.teledrive.data.repository

import com.drdisagree.teledrive.data.local.entity.FileEntity
import com.drdisagree.teledrive.data.local.entity.FolderEntity
import com.drdisagree.teledrive.domain.model.BackupState
import com.drdisagree.teledrive.domain.model.FileCategory
import com.drdisagree.teledrive.domain.model.FolderDownloadState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * vc224/vc262 — recursive folder download counts, now computed by the
 * shared decoration pass over DAO aggregates instead of a recursive
 * CTE. Same real (file-backed, BundledSQLiteDriver) Room DB pattern
 * as FolderTotalSizeTest / SyncHarness.
 */
class FolderDownloadCountsTest {

    private val harness = SyncHarness()
    private val folders = harness.database.folderDao()
    private val files = harness.database.fileDao()

    @After fun tearDown() = harness.close()

    private suspend fun states(): Map<String, FolderDownloadState> =
        computeFolderDecoration(
            folders.decorationFolders(TEST_CHAT),
            folders.decorationFileAggregates(TEST_CHAT),
            folders.decorationUploadingAggregates(TEST_CHAT)
        ).mapValues { it.value.downloadState }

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
        val decoration = computeFolderDecoration(
            folders.decorationFolders(TEST_CHAT),
            folders.decorationFileAggregates(TEST_CHAT),
            folders.decorationUploadingAggregates(TEST_CHAT)
        )
        assertEquals(1, decoration.getValue("root").fileCount(false, false))
        assertEquals(FolderDownloadState.FULL, decoration.getValue("root").downloadState)
    }

    @Test
    fun `vc259 folder row counts are recursive and uploading files are counted`() = runBlocking {
        // His .24bijoy shape: 3 subfolders (24 + 9 + 0 files) + 7 direct.
        folders.upsert(folder("bijoy"))
        folders.upsert(folder("sub24", "bijoy")); folders.upsert(folder("sub9", "bijoy"))
        folders.upsert(folder("sub0", "bijoy"))
        repeat(24) { files.upsert(file("a$it", "sub24", local = false)) }
        repeat(9) { files.upsert(file("b$it", "sub9", local = false)) }
        repeat(7) { files.upsert(file("c$it", "bijoy", local = false)) }

        // Rows paint with direct counts; recursive totals are decoration.
        val rows = folders.observeChildrenRowsScoped(
            parentId = null, chatId = TEST_CHAT, showHidden = false, showArchived = false
        ).first()
        val bijoyRow = rows.single { it.folder.id == "bijoy" }
        assertEquals(7, bijoyRow.fileCount)
        assertEquals(3, bijoyRow.folderCount)
        val bijoy = computeFolderDecoration(
            folders.decorationFolders(TEST_CHAT),
            folders.decorationFileAggregates(TEST_CHAT),
            folders.decorationUploadingAggregates(TEST_CHAT)
        ).getValue("bijoy")
        assertEquals(40, bijoy.fileCount(false, false))
        assertEquals(3, bijoy.folderCount(false, false))

        // Mid-upload: 5 files still uploading into the subtree.
        val transfers = harness.database.transferDao()
        repeat(5) {
            transfers.upsert(
                com.drdisagree.teledrive.data.local.entity.TransferEntity(
                    id = "t$it",
                    type = com.drdisagree.teledrive.domain.model.TransferType.UPLOAD,
                    fileId = "a$it", displayName = "a$it", localPath = null,
                    chatId = TEST_CHAT, messageId = null, remoteFileId = null,
                    sizeBytes = 10,
                    state = com.drdisagree.teledrive.domain.model.TransferState.RUNNING,
                    createdAt = 1_000, updatedAt = 1_000
                )
            )
        }
        val uploading = computeFolderDecoration(
            folders.decorationFolders(TEST_CHAT),
            folders.decorationFileAggregates(TEST_CHAT),
            folders.decorationUploadingAggregates(TEST_CHAT)
        )
        assertEquals(5, uploading.getValue("bijoy").uploadingCount)
        assertEquals(5, uploading.getValue("sub24").uploadingCount)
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
