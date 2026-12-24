package com.drdisagree.teledrive.data.repository

import com.drdisagree.teledrive.core.crypto.StreamCrypto
import com.drdisagree.teledrive.core.crypto.WrappedKeyRepository
import com.drdisagree.teledrive.core.files.FileImporter
import com.drdisagree.teledrive.core.files.LocalCleanup
import com.drdisagree.teledrive.core.files.LocalCopyDeleter
import com.drdisagree.teledrive.core.files.NoteStore
import com.drdisagree.teledrive.core.media.MediaInfo
import com.drdisagree.teledrive.core.media.MediaMetadataExtractor
import com.drdisagree.teledrive.data.local.dao.FolderDao
import com.drdisagree.teledrive.data.local.entity.FileEntity
import com.drdisagree.teledrive.data.local.entity.FolderEntity
import com.drdisagree.teledrive.data.local.entity.TransferEntity
import com.drdisagree.teledrive.domain.model.BackupState
import com.drdisagree.teledrive.domain.model.FileCategory
import com.drdisagree.teledrive.domain.model.TransferState
import com.drdisagree.teledrive.domain.model.TransferType
import com.drdisagree.teledrive.testing.unused
import java.io.File
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc262: recursive folder totals moved from gating per-row CTEs to
 * one shared decoration pass. These tests pin (a) the decoration
 * numbers preserve the old recursive semantics on a tricky tree
 * (verified against the old CTE queries before their removal), and
 * (b) folder rows paint with direct counts while decoration is
 * still computing.
 */
class Vc262FolderDecorationTest {

    private val harness = SyncHarness()
    private val folders = harness.database.folderDao()
    private val files = harness.database.fileDao()

    @After fun tearDown() = harness.close()

    private suspend fun seedTrickyTree() {
        // root
        // ├─ plain (2 files, 1 local, 1 uploading, 1 zero-byte)
        // │   └─ deep (3 files)
        // ├─ hiddenDir (hidden; 1 visible file + 1 hidden file)
        // ├─ archivedDir (archived; 2 files, 1 archived file)
        // ├─ fav (favorite; 1 file) └─ favChild (1 file)
        // └─ trashedDir (trashed; 5 files — never count)
        folders.upsert(folder("root"))
        folders.upsert(folder("plain", "root"))
        folders.upsert(folder("deep", "plain"))
        folders.upsert(folder("hiddenDir", "root", hidden = true))
        folders.upsert(folder("archivedDir", "root", archived = true))
        folders.upsert(folder("fav", "root", favorite = true))
        folders.upsert(folder("favChild", "fav"))
        folders.upsert(folder("trashedDir", "root", trashedAt = 9L))
        files.upsert(file("p1", "plain", local = true, size = 100))
        files.upsert(file("p2", "plain", size = 0)) // zero-byte placeholder
        repeat(3) { files.upsert(file("d$it", "deep", size = 10)) }
        files.upsert(file("h1", "hiddenDir", size = 7))
        files.upsert(file("h2", "hiddenDir", size = 7, hidden = true))
        files.upsert(file("a1", "archivedDir", size = 5))
        files.upsert(file("a2", "archivedDir", size = 5, archived = true))
        files.upsert(file("f1", "fav", size = 3))
        files.upsert(file("f2", "favChild", size = 3, local = true))
        repeat(5) { files.upsert(file("t$it", "trashedDir", size = 999)) }
        files.upsert(file("trashFile", "plain", size = 999, trashedAt = 9L))
        harness.database.transferDao().upsert(
            TransferEntity(
                id = "up1", type = TransferType.UPLOAD, fileId = "p1",
                displayName = "p1", localPath = null, chatId = TEST_CHAT,
                messageId = null, remoteFileId = null, sizeBytes = 100,
                state = TransferState.RUNNING, createdAt = 1_000, updatedAt = 1_000
            )
        )
    }

    @Test
    fun `decoration totals match the old recursive semantics on a tricky tree`() =
        runBlocking {
            seedTrickyTree()
            val decoration = computeFolderDecoration(
                folders.decorationFolders(TEST_CHAT),
                folders.decorationFileAggregates(TEST_CHAT),
                folders.decorationUploadingAggregates(TEST_CHAT)
            )

            // Root: hidden/archived subtrees prune per visibility combo.
            val root = decoration.getValue("root")
            assertEquals(7, root.fileCount(showHidden = false, showArchived = false))
            assertEquals(4, root.folderCount(showHidden = false, showArchived = false))
            assertEquals(9, root.fileCount(showHidden = true, showArchived = false))
            assertEquals(5, root.folderCount(showHidden = true, showArchived = false))
            assertEquals(9, root.fileCount(showHidden = false, showArchived = true))
            assertEquals(5, root.folderCount(showHidden = false, showArchived = true))
            assertEquals(11, root.fileCount(showHidden = true, showArchived = true))
            assertEquals(6, root.folderCount(showHidden = true, showArchived = true))
            // Favorites semantics: unpruned tree, visible files only.
            assertEquals(9, root.favoriteFileCount)
            assertEquals(6, root.favoriteFolderCount)
            assertEquals(160L, root.totalSizeBytes)
            assertEquals(
                com.drdisagree.teledrive.domain.model.FolderDownloadState.PARTIAL,
                root.downloadState
            )
            assertEquals(1, root.uploadingCount)

            val plain = decoration.getValue("plain")
            assertEquals(5, plain.fileCount(false, false)) // incl. zero-byte
            assertEquals(1, plain.folderCount(false, false))
            assertEquals(130L, plain.totalSizeBytes)
            assertEquals(1, plain.uploadingCount)

            val hidden = decoration.getValue("hiddenDir")
            assertEquals(1, hidden.fileCount(false, false))
            assertEquals(2, hidden.fileCount(true, false))
            assertEquals(14L, hidden.totalSizeBytes)

            val archived = decoration.getValue("archivedDir")
            assertEquals(1, archived.fileCount(false, false))
            assertEquals(2, archived.fileCount(false, true))
            assertEquals(10L, archived.totalSizeBytes)

            val fav = decoration.getValue("fav")
            assertEquals(2, fav.favoriteFileCount)
            assertEquals(1, fav.favoriteFolderCount)
            assertEquals(6L, fav.totalSizeBytes)
            assertEquals(
                com.drdisagree.teledrive.domain.model.FolderDownloadState.PARTIAL,
                fav.downloadState
            )
            assertEquals(
                com.drdisagree.teledrive.domain.model.FolderDownloadState.FULL,
                decoration.getValue("favChild").downloadState
            )
            // Trashed folder decorates nothing.
            assertTrue("trashedDir" !in decoration)
        }

    @Test
    fun `rows paint with direct counts while decoration is slow, totals land after`() =
        runBlocking {
            seedTrickyTree()
            val slowFolders = object : FolderDao by folders {
                override suspend fun decorationFolders(chatId: Long?) =
                    delay(3_000).let { folders.decorationFolders(chatId) }
            }
            val repository = fileRepository(slowFolders)

            val startedAt = System.currentTimeMillis()
            val timed = withTimeout(10_000) {
                repository.observeFolders(parentId = null, showHidden = false, showArchived = false)
                    .take(2)
                    .map { rows -> (System.currentTimeMillis() - startedAt) to rows }
                    .toList()
            }
            val firstPaintMs = timed.first().first
            val emissions = timed.map { it.second }
            // First emission is the rows alone (direct counts), well
            // before the 3 s decoration compute finishes.
            val firstRoot = emissions.first().single { it.id == "root" }
            assertEquals(0, firstRoot.fileCount) // direct: no files in root itself
            assertTrue(
                "first paint ${firstPaintMs}ms must not wait for 3s decoration",
                firstPaintMs < 2_000
            )
            // Second emission carries the recursive totals.
            val decoratedRoot = emissions.last().single { it.id == "root" }
            assertTrue(
                "recursive count ${decoratedRoot.fileCount} exceeds direct",
                decoratedRoot.fileCount > firstRoot.fileCount
            )
            assertTrue(decoratedRoot.totalSizeBytes > 0)
        }

    @Test
    fun `created folder opens empty at once and zero-byte placeholder counts`() =
        runBlocking {
            folders.upsert(folder("root"))
            val repository = fileRepository(folders)
            val created = repository.createFolder("root", "New Folder")
            val createdId = (created as com.drdisagree.teledrive.core.common.AppResult.Success)
                .value.id
            // Auto-enter target: first emission is the (empty) listing.
            val emptyListing = withTimeout(5_000) {
                repository.observeFolders(parentId = createdId, showHidden = false, showArchived = false).first()
            }
            assertTrue(emptyListing.isEmpty())

            files.upsert(file("zero", createdId, size = 0))
            val listing = withTimeout(5_000) {
                repository.observeFolders(parentId = "root", showHidden = false, showArchived = false)
                    .first { rows -> rows.any { it.id == createdId && it.fileCount == 1 } }
            }
            assertEquals(1, listing.single { it.id == createdId }.fileCount)
        }

    private fun fileRepository(folderDao: FolderDao) = FileRepositoryImpl(
        fileDao = harness.database.fileDao(),
        folderDao = folderDao,
        filePartDao = harness.database.filePartDao(),
        publishScheduler = harness.scheduler,
        localCopyDeleter = object : LocalCopyDeleter {
            override fun delete(paths: List<String>): LocalCleanup {
                var deleted = 0
                for (path in paths) {
                    val f = File(path)
                    if (!f.exists() || f.delete()) deleted++
                }
                return LocalCleanup(deletedCount = deleted)
            }

            override fun isGone(path: String): Boolean = !File(path).exists()
        },
        telegramClient = harness.telegram,
        manifestCodec = harness.codec,
        folderPathResolver = harness.folderPaths,
        activeChannel = harness.activeChannel,
        noteStore = NoteStore(harness.storagePaths),
        streamCrypto = StreamCrypto(),
        wrappedKeyRepository = unused<WrappedKeyRepository>(),
        settingsRepository = harness.settings,
        fileImporter = unused<FileImporter>(),
        storagePaths = harness.storagePaths,
        mediaMetadataExtractor = object : MediaMetadataExtractor {
            override fun extract(file: File, mimeType: String) = MediaInfo(null, null, null)
        },
        database = harness.database
    )

    private fun folder(
        id: String,
        parentId: String? = null,
        hidden: Boolean = false,
        archived: Boolean = false,
        favorite: Boolean = false,
        trashedAt: Long? = null
    ) = FolderEntity(
        id = id, chatId = TEST_CHAT, parentId = parentId, name = id,
        isHidden = hidden, isArchived = archived, isFavorite = favorite,
        trashedAt = trashedAt,
        createdAt = 1_000, modifiedAt = 1_000, changedAt = 1_000
    )

    private fun file(
        id: String,
        folderId: String,
        local: Boolean = false,
        size: Long = 10,
        hidden: Boolean = false,
        archived: Boolean = false,
        trashedAt: Long? = null
    ) = FileEntity(
        id = id, folderId = folderId, name = "$id.jpg", sizeBytes = size,
        mimeType = "image/jpeg", category = FileCategory.IMAGE,
        localPath = if (local) "/data/$id.jpg" else null,
        contentHash = null, chatId = TEST_CHAT, messageId = null,
        remoteFileId = null, remoteUniqueId = null, backupState = BackupState.NONE,
        isHidden = hidden, isArchived = archived, trashedAt = trashedAt,
        createdAt = 1_000, modifiedAt = 1_000, addedAt = 1_000
    )
}
