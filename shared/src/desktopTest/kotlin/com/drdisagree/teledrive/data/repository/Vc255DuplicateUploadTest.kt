package com.drdisagree.teledrive.data.repository

import com.drdisagree.teledrive.core.common.AppResult
import com.drdisagree.teledrive.core.crypto.StreamCrypto
import com.drdisagree.teledrive.core.crypto.WrappedKeyRepository
import com.drdisagree.teledrive.core.files.FileImporter
import com.drdisagree.teledrive.core.files.Hashing
import com.drdisagree.teledrive.core.files.ImportSource
import com.drdisagree.teledrive.core.files.ImportedFile
import com.drdisagree.teledrive.core.files.LocalCleanup
import com.drdisagree.teledrive.core.files.LocalCopyDeleter
import com.drdisagree.teledrive.core.files.NoteStore
import com.drdisagree.teledrive.core.files.scanUploadDuplicates
import com.drdisagree.teledrive.core.media.MediaInfo
import com.drdisagree.teledrive.core.media.MediaMetadataExtractor
import com.drdisagree.teledrive.data.local.entity.FileEntity
import com.drdisagree.teledrive.data.local.entity.FolderEntity
import com.drdisagree.teledrive.data.local.entity.StorageChannelEntity
import com.drdisagree.teledrive.domain.model.BackupState
import com.drdisagree.teledrive.domain.model.FileCategory
import com.drdisagree.teledrive.testing.unused
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc255 P0 (Pranto 2026-12-21 13:22): uploading a file that already exists
 * in the drive was silently skipped ("Uploading 1, 1 already in your
 * drive") or silently copied/revived. Now the pre-scan names every
 * duplicate with its existing location and he chooses once per batch.
 */
class Vc255DuplicateUploadTest {

    private fun repository(h: SyncHarness) = FileRepositoryImpl(
        fileDao = h.database.fileDao(),
        folderDao = h.database.folderDao(),
        filePartDao = h.database.filePartDao(),
        publishScheduler = h.scheduler,
        localCopyDeleter = object : LocalCopyDeleter {
            override fun delete(paths: List<String>): LocalCleanup =
                LocalCleanup(deletedCount = paths.count { File(it).delete() })

            override fun isGone(path: String): Boolean = !File(path).exists()
        },
        telegramClient = h.telegram,
        manifestCodec = h.codec,
        folderPathResolver = h.folderPaths,
        activeChannel = h.activeChannel,
        noteStore = NoteStore(h.storagePaths),
        streamCrypto = StreamCrypto(),
        wrappedKeyRepository = unused<WrappedKeyRepository>(),
        settingsRepository = h.settings,
        fileImporter = unused<FileImporter>(),
        storagePaths = h.storagePaths,
        mediaMetadataExtractor = object : MediaMetadataExtractor {
            override fun extract(file: File, mimeType: String) = MediaInfo(null, null, null)
        },
        storageChannelDao = h.database.storageChannelDao()
    )

    private fun existingFile(
        id: String,
        folderId: String?,
        name: String,
        size: Long,
        hash: String?,
        trashedAt: Long? = null,
        chatId: Long? = TEST_CHAT
    ) = FileEntity(
        id = id,
        folderId = folderId,
        name = name,
        sizeBytes = size,
        mimeType = "video/mp4",
        category = FileCategory.VIDEO,
        localPath = null,
        contentHash = hash,
        chatId = chatId,
        messageId = 42,
        remoteFileId = "remote-$id",
        remoteUniqueId = "unique-$id",
        backupState = BackupState.BACKED_UP,
        trashedAt = trashedAt,
        preTrashFolderId = if (trashedAt != null) folderId else null,
        createdAt = 1_000,
        modifiedAt = 1_000,
        addedAt = 1_000
    )

    private fun folder(id: String, name: String, parentId: String? = null) = FolderEntity(
        id = id,
        chatId = TEST_CHAT,
        parentId = parentId,
        name = name,
        createdAt = 1_000,
        modifiedAt = 1_000,
        changedAt = 1_000
    )

    private suspend fun seedDrive(h: SyncHarness) {
        h.database.storageChannelDao().upsert(
            StorageChannelEntity(
                chatId = TEST_CHAT,
                title = "Pranto Drive 2",
                addedAt = 1,
                lastOpenedAt = 1
            )
        )
        h.database.folderDao().upsert(folder("anime", "Anime"))
        h.database.folderDao().upsert(folder("season", "Season 1", parentId = "anime"))
    }

    @Test
    fun `duplicate in another folder is found with its exact location`(): Unit = runBlocking {
        SyncHarness().use { h ->
            seedDrive(h)
            val content = "episode-bytes".toByteArray()
            val hash = Hashing.sha256(content.inputStream())!!
            h.database.fileDao().upsert(
                existingFile("old", "season", "ep1.mp4", content.size.toLong(), hash)
            )
            val repo = repository(h)
            assertTrue(repo.hasDuplicateSizeCandidate(content.size.toLong()))
            val match = repo.findDuplicateMatch(content.size.toLong(), hash, "ep1.mp4")
            assertEquals("old", match?.existing?.id)
            assertEquals("Pranto Drive 2 / Anime / Season 1", match?.location)
            assertEquals(false, match?.trashed)
            // Different content of the same size is not a duplicate.
            val otherHash = Hashing.sha256("episode-byteX".byteInputStream())!!
            assertNull(repo.findDuplicateMatch(content.size.toLong(), otherHash, "ep1.mp4"))
        }
    }

    @Test
    fun `trashed duplicate is a choice not a silent revive`(): Unit = runBlocking {
        SyncHarness().use { h ->
            seedDrive(h)
            val content = "trashed-bytes".toByteArray()
            val hash = Hashing.sha256(content.inputStream())!!
            h.database.fileDao().upsert(
                existingFile(
                    "gone", "anime", "ep2.mp4", content.size.toLong(), hash,
                    trashedAt = 5_000
                )
            )
            val match = repository(h)
                .findDuplicateMatch(content.size.toLong(), hash, "ep2.mp4")
            assertEquals(true, match?.trashed)
            assertEquals("Pranto Drive 2 / Anime (in Trash)", match?.location)
        }
    }

    @Test
    fun `upload anyway creates a second copy in the target folder`(): Unit = runBlocking {
        SyncHarness().use { h ->
            seedDrive(h)
            val local = File.createTempFile("ep1", ".mp4")
            local.writeBytes("episode-bytes".toByteArray())
            val hash = Hashing.sha256(local)!!
            h.database.fileDao().upsert(
                existingFile("old", "season", "ep1.mp4", local.length(), hash)
            )
            val repo = repository(h)
            // Same name, same folder as the existing copy: keep both.
            val result = repo.importLocalFileAsNew(local.absolutePath, "season", "ep1.mp4")
            val created = (result as AppResult.Success).value
            assertNotEquals("old", created.id)
            assertEquals("season", created.folderId)
            assertEquals("ep1.mp4", created.name)
            val inFolder = h.database.fileDao().byIds(listOf("old", created.id))
            assertEquals(2, inFolder.size)
            local.delete()
        }
    }

    @Test
    fun `upload anyway never revives the trashed copy`(): Unit = runBlocking {
        SyncHarness().use { h ->
            seedDrive(h)
            val local = File.createTempFile("ep2", ".mp4")
            local.writeBytes("trashed-bytes".toByteArray())
            val hash = Hashing.sha256(local)!!
            h.database.fileDao().upsert(
                existingFile(
                    "gone", "anime", "ep2.mp4", local.length(), hash,
                    trashedAt = 5_000
                )
            )
            val created = (repository(h)
                .importLocalFileAsNew(local.absolutePath, "anime", "ep2.mp4")
                as AppResult.Success).value
            assertNotEquals("gone", created.id)
            assertNull(created.trashedAt)
            val trashed = h.database.fileDao().byId("gone")
            assertEquals(5_000L, trashed?.trashedAt)
            local.delete()
        }
    }

    @Test
    fun `batch scan summarises duplicates once including batch repeats`(): Unit = runBlocking {
        SyncHarness().use { h ->
            seedDrive(h)
            val dir = Files.createTempDirectory("vc255-dup").toFile()
            val a = File(dir, "a.mp4").apply { writeBytes("same-content".toByteArray()) }
            val b = File(dir, "b.mp4").apply { writeBytes("same-content".toByteArray()) }
            val c = File(dir, "c.mp4").apply { writeBytes("fresh-content!".toByteArray()) }
            val hash = Hashing.sha256(a)!!
            h.database.fileDao().upsert(
                existingFile("old", "season", "a.mp4", a.length(), hash)
            )
            val repo = repository(h)
            val sources = listOf(
                ImportSource(a.absolutePath, "Show"),
                ImportSource(b.absolutePath, "Show"),
                ImportSource(c.absolutePath, "Show"),
                ImportSource(File(dir, "Empty").absolutePath, "Show/Empty", folderOnly = true)
            )
            val items = scanUploadDuplicates(
                sources = sources,
                probe = { source ->
                    val f = File(source.reference)
                    if (f.isFile) ImportedFile(source.reference, f.name, f.length()) else null
                },
                sha256 = { source -> Hashing.sha256(File(source.reference)) },
                hasSizeCandidate = { size -> repo.hasDuplicateSizeCandidate(size) },
                match = { size, sha, name -> repo.findDuplicateMatch(size, sha, name) }
            )
            // a duplicates the drive copy, b duplicates the drive copy too
            // (same content), c is fresh, the empty folder is not a file.
            assertEquals(listOf(0, 1), items.map { it.sourceIndex })
            assertEquals("Pranto Drive 2 / Anime / Season 1", items[0].existingLocation)
            assertEquals("Show", items[0].relativeFolder)
            dir.deleteRecursively()
        }
    }

    @Test
    fun `batch repeat without a drive copy is flagged once`(): Unit = runBlocking {
        val dir = Files.createTempDirectory("vc255-batch").toFile()
        val a = File(dir, "x.bin").apply { writeBytes("repeat-me".toByteArray()) }
        val b = File(dir, "y.bin").apply { writeBytes("repeat-me".toByteArray()) }
        val items = scanUploadDuplicates(
            sources = listOf(
                ImportSource(a.absolutePath, ""),
                ImportSource(b.absolutePath, "Sub")
            ),
            probe = { source ->
                val f = File(source.reference)
                ImportedFile(source.reference, f.name, f.length())
            },
            sha256 = { source -> Hashing.sha256(File(source.reference)) },
            hasSizeCandidate = { false },
            match = { _, _, _ -> null }
        )
        assertEquals(1, items.size)
        assertEquals(1, items[0].sourceIndex)
        assertTrue(items[0].repeatsBatchFile)
        assertEquals("Also in this upload: x.bin", items[0].existingLocation)
        dir.deleteRecursively()
    }

    @Test
    fun `unprobable source never blocks the upload`(): Unit = runBlocking {
        val items = scanUploadDuplicates(
            sources = listOf(ImportSource("content://gone", "")),
            probe = { null },
            sha256 = { null },
            hasSizeCandidate = { true },
            match = { _, _, _ -> error("must not be called") }
        )
        assertTrue(items.isEmpty())
    }
}
