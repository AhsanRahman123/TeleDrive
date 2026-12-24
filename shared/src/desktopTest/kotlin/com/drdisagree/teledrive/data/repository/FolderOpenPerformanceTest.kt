package com.drdisagree.teledrive.data.repository

import com.drdisagree.teledrive.data.local.entity.FileEntity
import com.drdisagree.teledrive.data.local.entity.FolderEntity
import com.drdisagree.teledrive.domain.model.BackupState
import com.drdisagree.teledrive.domain.model.FileCategory
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * vc260 planted regression for the vc259 phone wedge (2026-12-24):
 * Files "%24bijoy" stuck on Opening…, Gallery/Home/Backup stuck too.
 *
 * Cause: vc259's recursive folder-count CTEs filtered the recursive
 * step with `child.chatId IS :chatId`, so SQLite picked the chatId
 * index and scanned every folder in the drive for every tree node,
 * twice per displayed row. At 2,000 folders that query took ~2.5 s
 * on desktop (13 ms with the parentId index forced); at his library
 * scale, re-run on every sync write, it effectively never emitted
 * and starved the other sections' queries.
 *
 * This test plants a large "%24bijoy"-shaped tree (5,000 folders,
 * 25,000 files) and opens it repeatedly. vc262 removed the gating
 * recursive CTE entirely: rows paint with direct counts and the
 * exact recursive totals come from the decoration pass.
 */
class FolderOpenPerformanceTest {

    private val harness = SyncHarness()
    private val folders = harness.database.folderDao()
    private val files = harness.database.fileDao()

    @After fun tearDown() = harness.close()

    @Test
    fun `large folder opens promptly with exact recursive counts, repeatedly`() = runBlocking {
        // "%24bijoy" at the drive root, 10 children, branching 5 below
        // them until ~5,000 folders; 5 files in every folder.
        val ids = mutableListOf("bijoy")
        folders.upsert(folder("bijoy", name = "%24bijoy"))
        var parents = listOf("bijoy")
        while (ids.size < 5_000) {
            val next = mutableListOf<String>()
            for (parent in parents) {
                val branch = if (parent == "bijoy") 10 else 5
                repeat(branch) {
                    if (ids.size >= 5_000) return@repeat
                    val id = "f${ids.size}"
                    folders.upsert(folder(id, parentId = parent))
                    ids += id
                    next += id
                }
            }
            parents = next
        }
        for (folderId in ids) {
            repeat(5) { n -> files.upsert(file("$folderId-$n", folderId)) }
        }

        // vc262: rows paint first (direct counts), recursive totals
        // come from the decoration pass. Each open must emit well
        // inside the timeout — the old per-row recursive CTE needed
        // tens of seconds here and >90 s on the 113k-file fixture.
        repeat(3) {
            val rootRows = withTimeout(5_000) {
                folders.observeChildrenRowsScoped(
                    parentId = null, chatId = TEST_CHAT,
                    showHidden = false, showArchived = false
                ).first()
            }
            val bijoyRow = rootRows.single { it.folder.id == "bijoy" }
            assertEquals(5, bijoyRow.fileCount)
            assertEquals(10, bijoyRow.folderCount)

            val childRows = withTimeout(5_000) {
                folders.observeChildrenRowsScoped(
                    parentId = "bijoy", chatId = TEST_CHAT,
                    showHidden = false, showArchived = false
                ).first()
            }
            assertEquals(10, childRows.size)
        }

        val decoration = withTimeout(5_000) {
            computeFolderDecoration(
                folders.decorationFolders(TEST_CHAT),
                folders.decorationFileAggregates(TEST_CHAT),
                folders.decorationUploadingAggregates(TEST_CHAT)
            )
        }
        val bijoy = decoration.getValue("bijoy")
        assertEquals(25_000, bijoy.fileCount(false, false))
        assertEquals(4_999, bijoy.folderCount(false, false))

        // Search-shaped open (observeMatchingRowsScoped) too.
        val found = withTimeout(5_000) {
            folders.observeMatchingRowsScoped(
                pattern = "%bijoy%", chatId = TEST_CHAT,
                showHidden = false, showArchived = false, limit = 50
            ).first()
        }
        assertEquals("bijoy", found.single().folder.id)
        assertEquals(
            25_000,
            decoration.getValue(found.single().folder.id).fileCount(false, false)
        )
    }

    private fun folder(id: String, parentId: String? = null, name: String = id) = FolderEntity(
        id = id, chatId = TEST_CHAT, parentId = parentId, name = name,
        createdAt = 1_000, modifiedAt = 1_000, changedAt = 1_000
    )

    private fun file(id: String, folderId: String) = FileEntity(
        id = id, folderId = folderId, name = "$id.jpg", sizeBytes = 10,
        mimeType = "image/jpeg", category = FileCategory.IMAGE,
        localPath = null, contentHash = null, chatId = TEST_CHAT,
        messageId = null, remoteFileId = null, remoteUniqueId = null,
        backupState = BackupState.NONE,
        createdAt = 1_000, modifiedAt = 1_000, addedAt = 1_000
    )
}
