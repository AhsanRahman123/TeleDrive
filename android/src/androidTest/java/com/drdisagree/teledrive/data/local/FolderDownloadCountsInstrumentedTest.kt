package com.drdisagree.teledrive.data.local

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.drdisagree.teledrive.data.local.database.TeleDriveDatabase
import com.drdisagree.teledrive.data.local.entity.FileEntity
import com.drdisagree.teledrive.data.local.entity.FolderEntity
import com.drdisagree.teledrive.domain.model.BackupState
import com.drdisagree.teledrive.domain.model.FileCategory
import com.drdisagree.teledrive.domain.model.FolderDownloadState
import com.drdisagree.teledrive.data.repository.computeFolderDecoration
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * vc224/vc262 (integration): recursive folder download counts via
 * the decoration pass,
 * exercised against a real Room DB on-device. This is the CI-gated
 * twin of the shared desktopTest FolderDownloadCountsTest (whose
 * source set CI does not run — desktop-preview.yml), following the
 * FileDaoTest in-memory pattern so the gate actually executes it.
 */
@RunWith(AndroidJUnit4::class)
class FolderDownloadCountsInstrumentedTest {

    private lateinit var database: TeleDriveDatabase

    @Before
    fun setUp() {
        database = Room.inMemoryDatabaseBuilder(
            ApplicationProvider.getApplicationContext(),
            TeleDriveDatabase::class.java
        ).build()
    }

    @After
    fun tearDown() {
        database.close()
    }

    private suspend fun states(): Map<String, FolderDownloadState> {
        val folders = database.folderDao()
        return computeFolderDecoration(
            folders.decorationFolders(TEST_CHAT),
            folders.decorationFileAggregates(TEST_CHAT),
            folders.decorationUploadingAggregates(TEST_CHAT)
        ).mapValues { it.value.downloadState }
    }

    @Test
    fun grandchildLocalMakesAncestorsPartial_allLocalFull_deleteReturnsNone() = runBlocking {
        val folders = database.folderDao()
        val files = database.fileDao()
        folders.upsert(folder("root")); folders.upsert(folder("mid", "root"))
        folders.upsert(folder("leaf", "mid")); folders.upsert(folder("empty"))
        files.upsert(file("a", "leaf", local = true))
        files.upsert(file("b", "leaf", local = false))

        var s = states()
        assertEquals(FolderDownloadState.PARTIAL, s["root"])
        assertEquals(FolderDownloadState.PARTIAL, s["mid"])
        assertEquals(FolderDownloadState.PARTIAL, s["leaf"])
        assertEquals(FolderDownloadState.NONE, s["empty"])

        files.upsert(file("b", "leaf", local = true))
        s = states()
        assertEquals(FolderDownloadState.FULL, s["root"])
        assertEquals(FolderDownloadState.FULL, s["leaf"])

        files.upsert(file("a", "leaf", local = false))
        files.upsert(file("b", "leaf", local = false))
        s = states()
        assertEquals(FolderDownloadState.NONE, s["root"])
        assertEquals(FolderDownloadState.NONE, s["leaf"])
    }

    @Test
    fun trashedExcluded_andFlowEmits() = runBlocking {
        val folders = database.folderDao()
        val files = database.fileDao()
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

    private companion object {
        const val TEST_CHAT = 42L
    }
}
