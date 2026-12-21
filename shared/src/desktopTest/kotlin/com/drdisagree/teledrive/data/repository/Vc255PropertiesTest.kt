package com.drdisagree.teledrive.data.repository

import com.drdisagree.teledrive.data.local.entity.FileEntity
import com.drdisagree.teledrive.data.local.entity.FolderEntity
import com.drdisagree.teledrive.data.local.entity.StorageChannelEntity
import com.drdisagree.teledrive.domain.model.BackupState
import com.drdisagree.teledrive.domain.model.FileCategory
import com.drdisagree.teledrive.domain.model.PropertiesTypeBucket
import com.drdisagree.teledrive.domain.model.propertiesExactBytes
import com.drdisagree.teledrive.domain.model.propertiesPercentLabel
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc255 Properties counting: recursive folders/files, split files counted
 * once, overlaps once, mixed drives truthful, trash/hidden rules, empty
 * and zero-byte, percent honesty, type buckets, Top 20 order, header
 * total. Aggregate/projected queries only (vc253 CursorWindow rule).
 */
class Vc255PropertiesTest {

    private fun repo(h: SyncHarness) = PropertiesRepositoryImpl(
        fileDao = h.database.fileDao(),
        folderDao = h.database.folderDao(),
        storageChannelDao = h.database.storageChannelDao()
    )

    private fun folder(
        id: String,
        name: String,
        parentId: String? = null,
        chatId: Long? = TEST_CHAT,
        trashedAt: Long? = null
    ) = FolderEntity(
        id = id,
        chatId = chatId,
        parentId = parentId,
        name = name,
        trashedAt = trashedAt,
        preTrashParentId = if (trashedAt != null) parentId else null,
        createdAt = 1_000,
        modifiedAt = 2_000,
        changedAt = 1_000
    )

    private fun file(
        id: String,
        folderId: String?,
        name: String,
        size: Long,
        category: FileCategory = FileCategory.VIDEO,
        chatId: Long? = TEST_CHAT,
        trashedAt: Long? = null,
        hidden: Boolean = false,
        partCount: Int = 0,
        hash: String? = null,
        modifiedAt: Long = 3_000
    ) = FileEntity(
        id = id,
        folderId = folderId,
        name = name,
        sizeBytes = size,
        mimeType = "video/mp4",
        category = category,
        localPath = null,
        contentHash = hash,
        chatId = chatId,
        messageId = 7,
        remoteFileId = "r-$id",
        remoteUniqueId = "u-$id",
        backupState = BackupState.BACKED_UP,
        isHidden = hidden,
        trashedAt = trashedAt,
        preTrashFolderId = if (trashedAt != null) folderId else null,
        partCount = partCount,
        createdAt = 1_000,
        modifiedAt = modifiedAt,
        addedAt = 1_500
    )

    private suspend fun seed(h: SyncHarness) {
        h.database.storageChannelDao().upsert(
            StorageChannelEntity(TEST_CHAT, "Pranto Drive 2", addedAt = 1, lastOpenedAt = 1)
        )
        h.database.storageChannelDao().upsert(
            StorageChannelEntity(88L, "Pranto Drive 3", addedAt = 1, lastOpenedAt = 1)
        )
        val folders = h.database.folderDao()
        folders.upsert(folder("movies", "Movies"))
        folders.upsert(folder("season", "Season 1", parentId = "movies"))
        folders.upsert(folder("empty", "Empty", parentId = "movies"))
        folders.upsert(folder("other-drive", "Elsewhere", chatId = 88L))
        val files = h.database.fileDao()
        files.upsert(file("ep1", "season", "ep1.mp4", 1_000))
        files.upsert(file("ep2", "season", "ep2.mp4", 2_000, partCount = 3, hash = "abc"))
        files.upsert(file("poster", "movies", "poster.jpg", 100, FileCategory.IMAGE))
        files.upsert(file("zero", "movies", "zero.bin", 0, FileCategory.OTHER))
        files.upsert(file("hidden", "movies", "hidden.mp4", 500, hidden = true))
        files.upsert(file("trashed-in-live", "movies", "gone.mp4", 9_999, trashedAt = 5_000))
        files.upsert(file("root-file", null, "root.txt", 50, FileCategory.DOCUMENT))
        files.upsert(file("drive3", "other-drive", "x.zip", 700, FileCategory.ARCHIVE, chatId = 88L))
    }

    @Test
    fun `folder selection counts recursively with trash excluded and hidden included`(): Unit =
        runBlocking {
            SyncHarness().use { h ->
                seed(h)
                val props = repo(h).selectionProperties(emptySet(), setOf("movies"))
                // ep1+ep2+poster+zero+hidden; trashed file in live folder excluded.
                assertEquals(3_600L, props.totalBytes)
                assertEquals(5L, props.recursiveFiles)
                // Movies + Season 1 + Empty.
                assertEquals(3L, props.recursiveFolders)
                assertEquals("Pranto Drive 2 / Drive root", props.locationLabel)
                assertEquals("Drive root", props.parentLabel)
                val drive = props.singleDrive!!
                assertEquals("Pranto Drive 2", drive.driveName)
                // Whole drive non-trashed: 3600 + root-file 50.
                assertEquals(3_650L, drive.driveTotalBytes)
            }
        }

    @Test
    fun `overlaps count once in totals but content lists every selected item`(): Unit =
        runBlocking {
            SyncHarness().use { h ->
                seed(h)
                val props = repo(h).selectionProperties(
                    fileIds = setOf("ep1"),
                    folderIds = setOf("movies", "season")
                )
                assertEquals(3_600L, props.totalBytes)
                assertEquals(5L, props.recursiveFiles)
                assertEquals(3, props.content.size)
                // Content sorted by size desc: Movies, Season 1, ep1.
                assertEquals(listOf("Movies", "Season 1", "ep1.mp4"), props.content.map { it.name })
                assertEquals(3_000L, props.content[1].sizeBytes)
                assertEquals(2L, props.content[1].fileCount)
            }
        }

    @Test
    fun `split file logical size counted once and single details honest`(): Unit = runBlocking {
        SyncHarness().use { h ->
            seed(h)
            val props = repo(h).selectionProperties(setOf("ep2"), emptySet())
            assertEquals(2_000L, props.totalBytes)
            assertEquals(1L, props.recursiveFiles)
            assertEquals(0L, props.recursiveFolders)
            assertEquals("Pranto Drive 2 / Movies / Season 1", props.locationLabel)
            assertEquals("Season 1", props.parentLabel)
            val single = props.single!!
            assertEquals(3, single.partCount)
            assertEquals("abc", single.contentHash)
            // No recorded hash reads as not recorded, never invented.
            val noHash = repo(h).selectionProperties(setOf("ep1"), emptySet())
            assertNull(noHash.single!!.contentHash)
        }
    }

    @Test
    fun `mixed drives show multiple locations and per-drive breakdown`(): Unit = runBlocking {
        SyncHarness().use { h ->
            seed(h)
            val props = repo(h).selectionProperties(
                fileIds = setOf("root-file", "drive3"),
                folderIds = emptySet()
            )
            assertEquals(750L, props.totalBytes)
            assertEquals("Multiple locations", props.locationLabel)
            assertNull(props.parentLabel)
            assertNull(props.singleDrive)
            assertEquals(2, props.drives.size)
            assertEquals("Pranto Drive 3", props.drives[0].driveName)
            assertEquals(700L, props.drives[0].selectedBytes)
        }
    }

    @Test
    fun `trashed folder covers its trashed subtree`(): Unit = runBlocking {
        SyncHarness().use { h ->
            seed(h)
            h.database.folderDao().upsert(
                folder("bin", "Bin", trashedAt = 6_000)
            )
            h.database.fileDao().upsert(
                file("bin-file", "bin", "old.mp4", 400, trashedAt = 6_000)
            )
            val props = repo(h).selectionProperties(emptySet(), setOf("bin"))
            assertEquals(400L, props.totalBytes)
            assertEquals(1L, props.recursiveFiles)
            assertEquals(1L, props.recursiveFolders)
        }
    }

    @Test
    fun `empty folder and zero byte file are truthful`(): Unit = runBlocking {
        SyncHarness().use { h ->
            seed(h)
            val empty = repo(h).selectionProperties(emptySet(), setOf("empty"))
            assertEquals(0L, empty.totalBytes)
            assertEquals(0L, empty.recursiveFiles)
            assertEquals(1L, empty.recursiveFolders)
            assertTrue(empty.types.isEmpty())
            assertTrue(empty.topFiles.isEmpty())
            val zero = repo(h).selectionProperties(setOf("zero"), emptySet())
            assertEquals(0L, zero.totalBytes)
            assertEquals(1L, zero.recursiveFiles)
            assertEquals(PropertiesTypeBucket.OTHER, zero.types.single().bucket)
            assertEquals(1L, zero.types.single().fileCount)
        }
    }

    @Test
    fun `type buckets and top files order`(): Unit = runBlocking {
        SyncHarness().use { h ->
            seed(h)
            val props = repo(h).selectionProperties(emptySet(), setOf("movies"))
            val byBucket = props.types.associateBy { it.bucket }
            assertEquals(3_500L, byBucket[PropertiesTypeBucket.VIDEOS]?.sizeBytes)
            assertEquals(3L, byBucket[PropertiesTypeBucket.VIDEOS]?.fileCount)
            assertEquals(100L, byBucket[PropertiesTypeBucket.IMAGES]?.sizeBytes)
            assertEquals(
                listOf("ep2.mp4", "ep1.mp4", "hidden.mp4", "poster.jpg", "zero.bin"),
                props.topFiles.map { it.name }
            )
            assertEquals(
                "Pranto Drive 2 / Movies / Season 1",
                props.topFiles.first().location
            )
        }
    }

    @Test
    fun `header total matches properties total for the same selection`(): Unit = runBlocking {
        SyncHarness().use { h ->
            seed(h)
            val repository = repo(h)
            val files = setOf("ep1", "root-file")
            val folders = setOf("season")
            assertEquals(
                repository.selectionProperties(files, folders).totalBytes,
                repository.selectionTotalBytes(files, folders)
            )
            assertEquals(0L, repository.selectionTotalBytes(emptySet(), emptySet()))
        }
    }

    @Test
    fun `missing ids are reported not silently dropped`(): Unit = runBlocking {
        SyncHarness().use { h ->
            seed(h)
            val props = repo(h).selectionProperties(setOf("ep1", "ghost"), setOf("nope"))
            assertEquals(2, props.missingCount)
            assertEquals(1_000L, props.totalBytes)
        }
    }

    @Test
    fun `percent labels never lie`() {
        assertEquals("0%", propertiesPercentLabel(0, 100))
        assertEquals("<1%", propertiesPercentLabel(1, 1_000))
        assertEquals("50%", propertiesPercentLabel(50, 100))
        assertEquals("99%", propertiesPercentLabel(996, 1_000))
        assertEquals("100%", propertiesPercentLabel(100, 100))
        assertEquals("0%", propertiesPercentLabel(5, 0))
        assertEquals("115,719,401", propertiesExactBytes(115_719_401))
        assertEquals("0", propertiesExactBytes(0))
    }

    @Test
    fun `whole drive select all thousands stays aggregate`(): Unit = runBlocking {
        SyncHarness().use { h ->
            seed(h)
            val files = h.database.fileDao()
            val ids = (1..2_500).map { i ->
                val id = "bulk-$i"
                files.upsert(file(id, "movies", "bulk-$i.mp4", 10))
                id
            }
            val repository = repo(h)
            val total = repository.selectionTotalBytes(ids.toSet(), setOf("movies"))
            // Bulk files are inside Movies: counted once via the folder.
            assertEquals(3_600L + 25_000L, total)
            val props = repository.selectionProperties(ids.toSet(), emptySet())
            assertEquals(25_000L, props.totalBytes)
            assertEquals(20, props.topFiles.size)
            assertEquals(2_500, props.content.size)
        }
    }
}
