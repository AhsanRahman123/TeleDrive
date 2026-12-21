package com.drdisagree.teledrive.data.repository

import com.drdisagree.teledrive.core.common.AppResult
import com.drdisagree.teledrive.core.crypto.SecureFileDeleter
import com.drdisagree.teledrive.core.crypto.StreamCrypto
import com.drdisagree.teledrive.core.crypto.WrappedKeyRepository
import com.drdisagree.teledrive.core.files.FileImporter
import com.drdisagree.teledrive.core.files.LocalCleanup
import com.drdisagree.teledrive.core.files.LocalCopyDeleter
import com.drdisagree.teledrive.core.files.NoteStore
import com.drdisagree.teledrive.core.media.MediaInfo
import com.drdisagree.teledrive.core.media.MediaMetadataExtractor
import com.drdisagree.teledrive.core.publish.PublishOutboxDrainer
import com.drdisagree.teledrive.data.local.FileQueryBuilder
import com.drdisagree.teledrive.data.local.dao.FileDao
import com.drdisagree.teledrive.data.local.entity.FileEntity
import com.drdisagree.teledrive.data.local.entity.FolderEntity
import com.drdisagree.teledrive.data.local.entity.StorageChannelEntity
import com.drdisagree.teledrive.domain.model.BackupState
import com.drdisagree.teledrive.domain.model.FileCategory
import com.drdisagree.teledrive.domain.model.FileQuerySpec
import com.drdisagree.teledrive.domain.repository.TransferRepository
import com.drdisagree.teledrive.testing.unused
import java.io.File
import java.lang.reflect.Proxy
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc253 hotfix proof rows (2026-12-21 phone failures):
 * 1. CursorWindow crash reading the Drive 2 root list (4,774 rows) after a
 *    trash — list observation must never carry heavy/unbounded columns.
 * 2. Folder move marking 4,583 descendants pendingPublish and the drain
 *    rewriting every caption — folder move/rename is folder-record only,
 *    and first open quarantines path-only rows with zero caption edits
 *    while genuine changes stay pending and publish.
 * 3. Unguarded trash actions throwing out of the repository.
 * 4. Trashed files creating backup links.
 */
class Vc253HotfixTest {

    private fun file(
        id: String,
        folderId: String? = null,
        messageId: Long = 1,
        name: String = "$id.jpg",
        pendingPublish: Boolean = false,
        remoteBase: String? = null,
        trashedAt: Long? = null,
        manifestExtra: String? = null,
        lastPublishError: String? = null,
        partCount: Int = 0,
        addedAt: Long = 1_000
    ) = FileEntity(
        id = id,
        folderId = folderId,
        name = name,
        sizeBytes = 10,
        mimeType = "image/jpeg",
        category = FileCategory.IMAGE,
        localPath = null,
        contentHash = null,
        chatId = TEST_CHAT,
        messageId = messageId,
        remoteFileId = "remote-$messageId",
        remoteUniqueId = "unique-$messageId",
        backupState = BackupState.BACKED_UP,
        trashedAt = trashedAt,
        preTrashFolderId = if (trashedAt != null) folderId else null,
        pendingPublish = pendingPublish,
        partCount = partCount,
        createdAt = 1_000,
        modifiedAt = 1_000,
        addedAt = addedAt,
        manifestExtra = manifestExtra,
        remoteBase = remoteBase,
        lastPublishError = lastPublishError
    )

    private fun folder(id: String, parentId: String? = null) = FolderEntity(
        id = id,
        chatId = TEST_CHAT,
        parentId = parentId,
        name = id,
        createdAt = 1_000,
        modifiedAt = 1_000,
        changedAt = 1_000
    )

    private fun drainer(h: SyncHarness) = PublishOutboxDrainer(
        fileDao = h.database.fileDao(),
        folderDao = h.database.folderDao(),
        pendingDeleteDao = h.database.pendingDeleteDao(),
        telegramClient = h.telegram,
        manifestPublisher = FileManifestPublisher(
            h.telegram, h.codec, h.folderPaths, h.database.filePartDao()
        ),
        folderStateSynchronizer = h.folderState,
        tombstoneDao = h.database.folderTombstoneDao(),
        database = h.database,
        transferDao = h.database.transferDao()
    )

    @Test
    fun `list observation of 4774 rows carries no heavy columns and survives trash refresh`() =
        runBlocking {
            SyncHarness().use { h ->
                val files = h.database.fileDao()
                val huge = "x".repeat(3_000_000)
                val rows = (0 until 4_774).map { index ->
                    file(
                        id = "f%04d".format(index),
                        messageId = index + 1L,
                        name = if (index == 712) "n".repeat(100_000) + ".jpg" else "f%04d.jpg".format(index),
                        manifestExtra = if (index == 712) huge else null,
                        remoteBase = if (index == 713) huge else null,
                        lastPublishError = if (index == 714) huge else null,
                        addedAt = 1_000L + index
                    )
                }
                rows.chunked(500).forEach { files.upsertAll(it) }

                val spec = FileQuerySpec(chatId = TEST_CHAT, filterByFolder = true, folderId = null)
                val listed = files.observeList(FileQueryBuilder.build(spec)).first()
                assertEquals(4_774, listed.size)
                val heavy = listed.first { it.id == "f0712" }
                assertNull("manifestExtra must not ride list rows", heavy.manifestExtra)
                assertTrue("name capped for list rows", heavy.name.length <= 2_048)
                assertNull(listed.first { it.id == "f0713" }.remoteBase)
                assertTrue(
                    (listed.first { it.id == "f0714" }.lastPublishError?.length ?: 0) <= 512
                )
                // Full row still intact by id — projection is list-only.
                assertEquals(3_000_000, files.byId("f0712")!!.manifestExtra!!.length)

                // The exact crash path: trash one file, list refreshes.
                files.moveToTrashAndMarkPendingPublish(listOf("f0001"), 2_000)
                val refreshed = files.observeList(FileQueryBuilder.build(spec)).first()
                assertEquals(4_773, refreshed.size)

                // Trash roots use the same projection.
                files.upsert(
                    file(
                        id = "trashed-huge",
                        messageId = 99_999,
                        trashedAt = 3_000,
                        manifestExtra = huge
                    )
                )
                val trash = files.observeTrashRoots(TEST_CHAT).first()
                assertNull(trash.first { it.id == "trashed-huge" }.manifestExtra)
            }
        }

    @Test
    fun `first open quarantines 4583 path-only rows, genuine rows still publish`() =
        runBlocking {
            SyncHarness().use { h ->
                val files = h.database.fileDao()
                val folders = h.database.folderDao()
                folders.upsert(folder("new-parent"))
                folders.upsert(folder("moved", parentId = "new-parent"))
                // 4,583 path-only rows: pending, but name/folder/trash/flags
                // identical to the last-published baseline — only the caption
                // "p" path is stale after the folder move.
                val pathOnly = (0 until 4_583).map { index ->
                    val row = file(
                        id = "p%04d".format(index),
                        folderId = "moved",
                        messageId = index + 1L,
                        pendingPublish = true,
                        addedAt = 1_000L + index
                    )
                    row.copy(remoteBase = FileBase.of(row).toText())
                }
                pathOnly.chunked(500).forEach { files.upsertAll(it) }
                // Genuine rows mixed in: rename, trash, no baseline, split file.
                val renamed = file(
                    id = "genuine-rename", folderId = "moved", messageId = 90_001,
                    name = "renamed.jpg", pendingPublish = true, addedAt = 9_001
                ).let { it.copy(remoteBase = FileBase.of(it.copy(name = "old.jpg")).toText()) }
                val trashed = file(
                    id = "genuine-trash", folderId = null, messageId = 90_002,
                    pendingPublish = true, trashedAt = 5_000, addedAt = 9_002
                ).let {
                    it.copy(
                        preTrashFolderId = "moved",
                        remoteBase = FileBase.of(
                            it.copy(folderId = "moved", trashedAt = null, preTrashFolderId = null)
                        ).toText()
                    )
                }
                val noBaseline = file(
                    id = "genuine-nobaseline", folderId = "moved", messageId = 90_003,
                    pendingPublish = true, addedAt = 9_003
                )
                val split = file(
                    id = "genuine-split", folderId = "moved", messageId = 90_004,
                    pendingPublish = true, partCount = 3, addedAt = 9_004
                ).let { it.copy(remoteBase = FileBase.of(it).toText()) }
                files.upsertAll(listOf(renamed, trashed, noBaseline, split))
                assertEquals(4_587, files.pendingPublishCount())

                val drained = drainer(h).drain(isStopped = { false })

                assertTrue(drained)
                assertEquals(0, files.pendingPublishCount())
                // Zero caption edits for path-only rows; exactly the 4 genuine.
                assertEquals(4, h.telegram.editedCaptions.size)
                assertEquals(
                    setOf(90_001L, 90_002L, 90_003L, 90_004L),
                    h.telegram.editedCaptions.keys
                )
                // Folder structure intact, nothing deleted.
                assertEquals("new-parent", folders.byId("moved")!!.parentId)
                assertEquals(4_587, files.fileCount(TEST_CHAT) + 1) // +1 trashed genuine
                // Idempotent: a second drain edits nothing.
                drainer(h).drain(isStopped = { false })
                assertEquals(4, h.telegram.editedCaptions.size)
            }
        }

    @Test
    fun `folder move and rename enqueue zero file publishes`() = runBlocking {
        SyncHarness().use { h ->
            val files = h.database.fileDao()
            val folders = h.database.folderDao()
            folders.upsert(folder("parent"))
            folders.upsert(folder("child", parentId = null))
            folders.upsert(folder("grandchild", parentId = "child"))
            val rows = (0 until 2_000).map { index ->
                file(
                    id = "m%04d".format(index),
                    folderId = if (index % 2 == 0) "child" else "grandchild",
                    messageId = index + 1L,
                    addedAt = 1_000L + index
                )
            }
            rows.chunked(500).forEach { files.upsertAll(it) }
            val repo = fileRepository(h)

            val moved = repo.moveFolder("child", "parent")
            assertTrue(moved is AppResult.Success)
            assertEquals("parent", folders.byId("child")!!.parentId)
            assertEquals(
                "folder move must not enqueue descendant caption edits",
                0, files.pendingPublishCount()
            )

            val renamed = repo.renameFolder("child", "child-renamed")
            assertTrue(renamed is AppResult.Success)
            assertEquals(
                "folder rename must not enqueue descendant caption edits",
                0, files.pendingPublishCount()
            )
        }
    }

    @Test
    fun `trash actions return failure instead of throwing`() = runBlocking {
        SyncHarness().use { h ->
            val throwingDao = Proxy.newProxyInstance(
                FileDao::class.java.classLoader,
                arrayOf(FileDao::class.java)
            ) { _, method, _ ->
                throw IllegalStateException("planted DAO failure in ${method.name}")
            } as FileDao
            val trash = TrashRepositoryImpl(
                storagePaths = h.storagePaths,
                fileDao = throwingDao,
                folderDao = h.database.folderDao(),
                backupDao = h.database.backupDao(),
                thumbnailDao = h.database.thumbnailDao(),
                telegramClient = h.telegram,
                secureFileDeleter = SecureFileDeleter(),
                publishScheduler = h.scheduler,
                pendingDeleteDao = h.database.pendingDeleteDao(),
                filePartDao = h.database.filePartDao(),
                activeChannel = h.activeChannel,
                transferRepository = unused<TransferRepository>(),
                tombstoneDao = h.database.folderTombstoneDao()
            )
            val filesResult = trash.moveFilesToTrash(listOf("f1"))
            assertTrue(filesResult is AppResult.Failure)
            val folderResult = trash.moveFolderToTrash("fld")
            assertTrue(folderResult is AppResult.Failure)
        }
    }

    @Test
    fun `trashed file creates zero backup links`() = runBlocking {
        SyncHarness().use { h ->
            val db = h.database
            db.storageChannelDao().upsert(
                StorageChannelEntity(100L, "TeleDrive Pranto Drive 1", addedAt = 1, lastOpenedAt = 1)
            )
            db.storageChannelDao().upsert(
                StorageChannelEntity(
                    200L, "TeleDrive Pranto Drive 1 Backup 1",
                    kind = StorageChannelEntity.KIND_BACKUP, backupOfChatId = 100L,
                    addedAt = 1, lastOpenedAt = 1
                )
            )
            db.fileDao().upsert(
                file(id = "trashed-1", messageId = 10, trashedAt = 5_000)
                    .copy(chatId = 100L)
            )
            val repo = BackupDriveRepositoryImpl(
                telegramClient = h.telegram,
                channelDao = db.storageChannelDao(),
                fileDao = db.fileDao(),
                filePartDao = db.filePartDao(),
                linkDao = db.backupLinkDao(),
                outboxDao = db.backupOutboxDao(),
                queueStateDao = db.backupQueueStateDao(),
                scanStateDao = db.backupScanStateDao(),
                manifestCodec = h.codec,
                folderPathResolver = h.folderPaths
            )
            // Wait for durable queue state (starts paused) so the hook
            // runs its real path instead of the deferred-init path.
            withTimeout(15_000) {
                while (repo.observeQueue().first().paused) delay(50)
            }
            repo.enqueueForFile("trashed-1")
            delay(500)
            assertNull(db.backupLinkDao().byKey("trashed-1", 200L))
            assertEquals(0, db.backupOutboxDao().countForBackup(200L))
        }
    }

    @Test
    fun `bulk publish yields to active upload and resumes after`() = runBlocking {
        SyncHarness().use { h ->
            val files = h.database.fileDao()
            // 50 genuine pending rows (no baseline) = bulk backlog.
            files.upsertAll(
                (0 until 50).map { index ->
                    file(
                        id = "b%02d".format(index),
                        messageId = index + 1L,
                        pendingPublish = true,
                        addedAt = 1_000L + index
                    )
                }
            )
            // One active upload in the transfer queue.
            h.database.transferDao().upsert(
                com.drdisagree.teledrive.data.local.entity.TransferEntity(
                    id = "upload-1",
                    type = com.drdisagree.teledrive.domain.model.TransferType.UPLOAD,
                    state = com.drdisagree.teledrive.domain.model.TransferState.RUNNING,
                    fileId = null,
                    displayName = "big.bin",
                    localPath = null,
                    chatId = TEST_CHAT,
                    messageId = null,
                    remoteFileId = null,
                    sizeBytes = 1_000_000,
                    createdAt = 1,
                    updatedAt = 1
                )
            )
            val outcome = drainer(h).apply {
                uploadYieldMs = 200
                uploadYieldPollMs = 20
            }.drainOutcome(isStopped = { false })
            assertTrue("bulk drain must yield while upload runs", !outcome.drained)
            assertEquals("no caption edits while upload runs", 0, h.telegram.editedCaptions.size)
            assertEquals(50, files.pendingPublishCount())

            // Upload finishes: the same durable queue drains fully, nothing lost.
            h.database.transferDao().deleteByIds(listOf("upload-1"))
            val resumed = drainer(h).drain(isStopped = { false })
            assertTrue(resumed)
            assertEquals(0, files.pendingPublishCount())
            assertEquals(50, h.telegram.editedCaptions.size)
        }
    }

    private fun fileRepository(h: SyncHarness) = FileRepositoryImpl(
        fileDao = h.database.fileDao(),
        folderDao = h.database.folderDao(),
        filePartDao = h.database.filePartDao(),
        publishScheduler = h.scheduler,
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
        }
    )
}
