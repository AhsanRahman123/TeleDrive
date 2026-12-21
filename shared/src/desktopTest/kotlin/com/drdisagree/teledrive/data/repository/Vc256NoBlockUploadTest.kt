package com.drdisagree.teledrive.data.repository

import com.drdisagree.teledrive.core.common.AppResult
import com.drdisagree.teledrive.core.crypto.StreamCrypto
import com.drdisagree.teledrive.core.crypto.WrappedKeyRepository
import com.drdisagree.teledrive.core.files.FileImporter
import com.drdisagree.teledrive.core.files.Hashing
import com.drdisagree.teledrive.core.files.LocalCleanup
import com.drdisagree.teledrive.core.files.LocalCopyDeleter
import com.drdisagree.teledrive.core.files.NoteStore
import com.drdisagree.teledrive.core.media.MediaInfo
import com.drdisagree.teledrive.core.media.MediaMetadataExtractor
import com.drdisagree.teledrive.data.local.entity.FileEntity
import com.drdisagree.teledrive.data.local.entity.FolderEntity
import com.drdisagree.teledrive.data.local.entity.StorageChannelEntity
import com.drdisagree.teledrive.domain.model.BackupState
import com.drdisagree.teledrive.domain.model.FileCategory
import com.drdisagree.teledrive.testing.unused
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * vc256 (Pranto 2026-12-21 evening): uploads NEVER block on duplicates.
 * A huge folder sat at the vc255 duplicate sheet through dinner and
 * nothing uploaded. Every upload is a brand-new copy exactly as picked;
 * duplicates are cleaned later with the Duplicate Manager. Folder name
 * clash merges into the existing folder as-is. No sheet, no dialog, no
 * pre-scan, no silent skip / server-copy / trash-revive.
 */
class Vc256NoBlockUploadTest {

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
        localPath: String? = null
    ) = FileEntity(
        id = id,
        folderId = folderId,
        name = name,
        sizeBytes = size,
        mimeType = "video/mp4",
        category = FileCategory.VIDEO,
        localPath = localPath,
        contentHash = hash,
        chatId = TEST_CHAT,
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

    private suspend fun seedDrive(h: SyncHarness) {
        h.database.storageChannelDao().upsert(
            StorageChannelEntity(
                chatId = TEST_CHAT,
                title = "Pranto Drive 2",
                addedAt = 1,
                lastOpenedAt = 1
            )
        )
        h.database.folderDao().upsert(
            FolderEntity(
                id = "anime", chatId = TEST_CHAT, parentId = null, name = "Anime",
                createdAt = 1_000, modifiedAt = 1_000, changedAt = 1_000
            )
        )
    }

    @Test
    fun `re-uploading the same file twice keeps both copies`(): Unit = runBlocking {
        SyncHarness().use { h ->
            seedDrive(h)
            val local = File.createTempFile("ep1", ".mp4")
            local.writeBytes("episode-bytes".toByteArray())
            val repo = repository(h)
            val first = (repo.importLocalFileAsNew(local.absolutePath, "anime", "ep1.mp4")
                as AppResult.Success).value
            val second = (repo.importLocalFileAsNew(local.absolutePath, "anime", "ep1.mp4")
                as AppResult.Success).value
            assertNotEquals(first.id, second.id)
            assertEquals("anime", second.folderId)
            assertEquals("ep1.mp4", second.name)
            assertEquals(
                2,
                h.database.fileDao().byIds(listOf(first.id, second.id)).size
            )
            local.delete()
        }
    }

    @Test
    fun `duplicate of a live copy uploads as its own file same name same folder`(): Unit =
        runBlocking {
            SyncHarness().use { h ->
                seedDrive(h)
                val local = File.createTempFile("ep1", ".mp4")
                local.writeBytes("episode-bytes".toByteArray())
                val hash = Hashing.sha256(local)!!
                h.database.fileDao().upsert(
                    existingFile("old", "anime", "ep1.mp4", local.length(), hash)
                )
                val created = (repository(h)
                    .importLocalFileAsNew(local.absolutePath, "anime", "ep1.mp4")
                    as AppResult.Success).value
                assertNotEquals("old", created.id)
                assertNull(created.messageId)
                assertEquals(
                    2,
                    h.database.fileDao().byIds(listOf("old", created.id)).size
                )
                local.delete()
            }
        }

    @Test
    fun `duplicate of a trashed copy uploads new and trash stays untouched`(): Unit =
        runBlocking {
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
                assertEquals(5_000L, h.database.fileDao().byId("gone")?.trashedAt)
                local.delete()
            }
        }

    @Test
    fun `zero-byte duplicate still imports as a new file`(): Unit = runBlocking {
        SyncHarness().use { h ->
            seedDrive(h)
            val local = File.createTempFile("empty", ".bin")
            val created = (repository(h)
                .importLocalFileAsNew(local.absolutePath, "anime", "empty.bin")
                as AppResult.Success).value
            assertEquals(0L, created.sizeBytes)
            assertNull(created.trashedAt)
            local.delete()
        }
    }

    @Test
    fun `folder name clash merges into the existing folder as-is`(): Unit = runBlocking {
        SyncHarness().use { h ->
            seedDrive(h)
            val repo = repository(h)
            val first = repo.resolveImportFolder("Anime", null)
            val second = repo.resolveImportFolder("Anime", null)
            assertEquals("anime", first)
            assertEquals(first, second)
            val nested = repo.resolveImportFolder("Anime/Season 1", null)
            val nestedAgain = repo.resolveImportFolder("Anime/Season 1", null)
            assertEquals(nested, nestedAgain)
        }
    }

    @Test
    fun `trash properties donut never claims selection versus live drive`(): Unit =
        runBlocking {
            SyncHarness().use { h ->
                seedDrive(h)
                val files = h.database.fileDao()
                // Live drive total is small; the trashed selection is bigger.
                // vc255 donut divided trashed bytes by the live total and
                // could read 100% with rest 0. vc256 must not offer the
                // selection-vs-drive donut for a trashed selection at all.
                files.upsert(existingFile("live", "anime", "live.mp4", 100, null))
                files.upsert(
                    existingFile(
                        "gone", "anime", "gone.mp4", 9_999, null, trashedAt = 5_000
                    )
                )
                val props = PropertiesRepositoryImpl(
                    fileDao = h.database.fileDao(),
                    folderDao = h.database.folderDao(),
                    storageChannelDao = h.database.storageChannelDao()
                ).selectionProperties(setOf("gone"), emptySet())
                assertEquals(9_999L, props.totalBytes)
                assertNull(props.singleDrive)
            }
        }

    @Test
    fun `live properties donut still shows selection versus drive`(): Unit = runBlocking {
        SyncHarness().use { h ->
            seedDrive(h)
            val files = h.database.fileDao()
            files.upsert(existingFile("live", "anime", "live.mp4", 100, null))
            files.upsert(existingFile("other", "anime", "other.mp4", 900, null))
            val props = PropertiesRepositoryImpl(
                fileDao = h.database.fileDao(),
                folderDao = h.database.folderDao(),
                storageChannelDao = h.database.storageChannelDao()
            ).selectionProperties(setOf("live"), emptySet())
            assertEquals(1_000L, props.singleDrive?.driveTotalBytes)
        }
    }
}
