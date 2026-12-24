package com.drdisagree.teledrive.data.repository

import com.drdisagree.teledrive.core.telegram.BackupChannelInfo
import com.drdisagree.teledrive.core.telegram.RemoteDocument
import com.drdisagree.teledrive.data.local.entity.BackupLinkEntity
import com.drdisagree.teledrive.data.local.entity.BackupOutboxEntity
import com.drdisagree.teledrive.data.local.entity.FileEntity
import com.drdisagree.teledrive.data.local.entity.StorageChannelEntity
import com.drdisagree.teledrive.data.remote.telegram.RemoteFileManifest
import com.drdisagree.teledrive.domain.model.BackupState
import com.drdisagree.teledrive.domain.model.FileCategory
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

/**
 * vc251 planted-defect rows for the 2026-12-21 phone failure:
 * 4/12 adopted, false 0 files, false Caught up 0/0, "Message can't be
 * edited" loop, pending growth with 0 done, Pause not stopping,
 * stale vc250 queue auto-resuming on open. Each row fails on the
 * vc250 behaviour it names.
 */
class BackupDriveVc251Test {

    private fun file(id: String, chatId: Long, messageId: Long) = FileEntity(
        id = id,
        folderId = null,
        name = "$id.mkv",
        sizeBytes = 1000,
        mimeType = "video/x-matroska",
        category = FileCategory.VIDEO,
        localPath = null,
        contentHash = "hash-$id",
        chatId = chatId,
        messageId = messageId,
        remoteFileId = "remote-$id",
        remoteUniqueId = "unique-$id",
        backupState = BackupState.BACKED_UP,
        createdAt = 1,
        modifiedAt = 2,
        addedAt = 3
    )

    private fun doc(chatId: Long, messageId: Long, caption: String) = RemoteDocument(
        chatId = chatId,
        messageId = messageId,
        remoteFileId = "remote-$messageId",
        uniqueFileId = "unique-$messageId",
        fileName = "movie.mkv",
        mimeType = "video/x-matroska",
        sizeBytes = 1000,
        caption = caption,
        dateSeconds = 100
    )

    private fun manifest(fileId: String) = RemoteFileManifest(
        fileId = fileId,
        name = "$fileId.mkv",
        folderPath = "",
        mimeType = "video/x-matroska",
        sizeBytes = 1000,
        contentHash = "hash-$fileId",
        createdAt = 1,
        modifiedAt = 2
    )

    private fun repo(h: SyncHarness) = BackupDriveRepositoryImpl(
        telegramClient = h.telegram,
        channelDao = h.database.storageChannelDao(),
        fileDao = h.database.fileDao(),
        filePartDao = h.database.filePartDao(),
        linkDao = h.database.backupLinkDao(),
        outboxDao = h.database.backupOutboxDao(),
        queueStateDao = h.database.backupQueueStateDao(),
        scanStateDao = h.database.backupScanStateDao(),
        manifestCodec = h.codec,
        folderPathResolver = h.folderPaths
    ).also {
        it.jobPacingMillis = { 0 }
        it.scanPagePacingMillis = 0
    }

    private suspend fun awaitQueue(
        repo: BackupDriveRepositoryImpl,
        predicate: (com.drdisagree.teledrive.domain.repository.BackupQueueState) -> Boolean
    ) = withTimeout(15_000) {
        while (true) {
            val state = repo.observeQueue().first()
            if (predicate(state)) return@withTimeout state
            delay(50)
        }
        error("unreachable")
    }

    private suspend fun seedMain(
        h: SyncHarness,
        chatId: Long,
        title: String,
        remoteFileCount: Int = 0,
        lastOpenedAt: Long = 1
    ) {
        h.database.storageChannelDao().upsert(
            StorageChannelEntity(
                chatId, title,
                remoteFileCount = remoteFileCount,
                addedAt = 1, lastOpenedAt = lastOpenedAt
            )
        )
    }

    private suspend fun seedBackup(
        h: SyncHarness,
        chatId: Long,
        title: String,
        mainChatId: Long
    ) {
        h.database.storageChannelDao().upsert(
            StorageChannelEntity(
                chatId, title,
                kind = StorageChannelEntity.KIND_BACKUP,
                backupOfChatId = mainChatId,
                addedAt = 1, lastOpenedAt = 1
            )
        )
    }

    @Test
    fun `adopt registers all 12 backups before queueing any files`() = runBlocking {
        SyncHarness().use { h ->
            val mains = listOf(
                100L to "TeleDrive Pranto Drive 1",
                101L to "TeleDrive Pranto Drive 2",
                102L to "TeleDrive Pranto Drive 3",
                103L to "TeleDrive All Google Drive"
            )
            for ((id, title) in mains) seedMain(h, id, title)
            // A large first main: vc250 blocked registration behind its
            // whole-drive enqueue, so only the first 4 backups appeared.
            for (i in 1..300) {
                h.database.fileDao().upsert(file("f$i", 100L, i.toLong()))
            }
            var nextId = 200L
            val found = mutableListOf<BackupChannelInfo>()
            for ((_, title) in mains) {
                for (n in 1..3) {
                    found += BackupChannelInfo(
                        chatId = nextId++,
                        title = "$title Backup $n",
                        memberCount = 6,
                        isCreator = n == 1,
                        administratorCount = 6,
                        // One marked backup this account cannot administer:
                        // listed as needs-attention, never silently missing.
                        accessible = !(title.endsWith("Drive 2") && n == 3),
                        accessReason = if (title.endsWith("Drive 2") && n == 3) {
                            "This account is not an administrator of this backup channel"
                        } else {
                            null
                        }
                    )
                }
            }
            h.telegram.adoptableBackupChannels = found.sortedBy { it.title }
            val repo = repo(h)
            awaitQueue(repo) { !it.paused }
            val result = repo.adoptExisting()
            assertEquals(12, result.found)
            assertEquals(12, result.adopted)
            assertEquals(1, result.needsAttention)
            val backups = repo.observeBackupDrives().first()
            assertEquals(12, backups.size)
            assertEquals(1, backups.count { it.needsAttention })
            for ((mainId, _) in mains) {
                assertEquals(3, backups.count { it.backupOfChatId == mainId })
            }
            // Re-adopt is a no-op: still 12, none newly adopted.
            val again = repo.adoptExisting()
            assertEquals(0, again.adopted)
            assertEquals(12, repo.observeBackupDrives().first().size)
        }
    }

    @Test
    fun `unknown main count is never zero and never caught up`() = runBlocking {
        SyncHarness().use { h ->
            // All Google Drive shape: never opened, no local rows, no
            // remote count -> not counted yet, not 0, not caught up.
            seedMain(h, 103L, "TeleDrive All Google Drive", lastOpenedAt = 0)
            seedBackup(h, 203L, "TeleDrive All Google Drive Backup 1", 103L)
            // Remote count known from discovery -> shown truthfully.
            seedMain(h, 101L, "TeleDrive Pranto Drive 2", remoteFileCount = 4775, lastOpenedAt = 0)
            seedBackup(h, 201L, "TeleDrive Pranto Drive 2 Backup 1", 101L)
            // Proven empty: opened/indexed, zero rows -> 0 is truthful.
            seedMain(h, 104L, "TeleDrive Empty Drive", lastOpenedAt = 5)
            seedBackup(h, 204L, "TeleDrive Empty Drive Backup 1", 104L)
            val repo = repo(h)
            val mains = repo.observeMainDrives().first().associateBy { it.chatId }
            assertNull(mains[103L]?.mainFiles)
            assertEquals(4775, mains[101L]?.mainFiles)
            assertEquals(0, mains[104L]?.mainFiles)
            val backups = repo.observeBackupDrives().first().associateBy { it.chatId }
            assertNull(backups[203L]?.mainFiles)
            assertFalse(backups[203L]?.caughtUp ?: true)
            assertEquals(4775, backups[201L]?.mainFiles)
            assertFalse(backups[201L]?.caughtUp ?: true)
            assertTrue(backups[204L]?.caughtUp ?: false)
        }
    }

    @Test
    fun `cant-edit forwarded copy is adopted as-is and queue proceeds`() = runBlocking {
        SyncHarness().use { h ->
            seedMain(h, 100L, "TeleDrive Pranto Drive 1")
            seedBackup(h, 200L, "TeleDrive Pranto Drive 1 Backup 1", 100L)
            h.database.fileDao().upsert(file("file-1", 100L, 10))
            h.database.fileDao().upsert(file("file-2", 100L, 11))
            // Forwarded copies already in the backup, carrying source td1.
            h.telegram.documents = listOf(
                doc(100L, 10, h.caption(manifest("file-1"))),
                doc(100L, 11, h.caption(manifest("file-2"))),
                doc(200L, 900, h.caption(manifest("file-1"))),
                doc(200L, 901, h.caption(manifest("file-2")))
            )
            // Telegram refuses caption edits on both forwarded copies.
            h.telegram.nonEditableMessageIds += setOf(900L, 901L)
            val repo = repo(h)
            awaitQueue(repo) { !it.paused }
            repo.syncNow(200L)
            withTimeout(20_000) {
                while (
                    listOf("file-1", "file-2").any {
                        h.database.backupLinkDao().byKey(it, 200L)?.state !=
                            BackupLinkEntity.STATE_DONE
                    }
                ) {
                    delay(100)
                }
            }
            assertEquals(0, h.database.backupOutboxDao().count())
            for (id in listOf("file-1", "file-2")) {
                val link = h.database.backupLinkDao().byKey(id, 200L)
                assertEquals(BackupLinkEntity.STATE_DONE, link?.state)
                assertEquals(false, link?.captionEditable)
                assertEquals(id, link?.cloneFileId)
            }
            // No re-copy, no error loop: sync again queues nothing.
            assertTrue(h.telegram.forwardedCalls.isEmpty())
            repo.syncNow(200L)
            delay(500)
            assertEquals(0, h.database.backupOutboxDao().count())
            val backup = repo.observeBackupDrives().first().single()
            assertTrue(backup.caughtUp)
        }
    }

    @Test
    fun `repeated sync and reopen keep pending stable`() = runBlocking {
        SyncHarness().use { h ->
            seedMain(h, 100L, "TeleDrive Pranto Drive 1")
            seedBackup(h, 200L, "TeleDrive Pranto Drive 1 Backup 1", 100L)
            for (i in 1..50) h.database.fileDao().upsert(file("f$i", 100L, i.toLong()))
            // No source documents: copies fail terminally after bounded
            // attempts. vc252 queues proven-missing files in chunks of
            // 10, so pending can never explode to the whole drive.
            h.telegram.documents = emptyList()
            val repo = repo(h)
            awaitQueue(repo) { !it.paused }
            repo.pauseQueue()
            repeat(3) {
                repo.syncNow(200L)
                // Sample pending while it runs: bounded by one chunk
                // plus jobs already kept, never 50 at once.
                repeat(20) {
                    val pending = h.database.backupOutboxDao().count()
                    assertTrue("pending exploded to $pending", pending <= 10)
                    delay(25)
                }
                repo.pauseQueue()
                // Pause lands as a flag the coordinator checks
                // between jobs (vc252): the one in-flight job may
                // still finish and leave the queue after Pause
                // returns, so pending is only frozen once the
                // coordinator has actually stopped. Wait for that
                // quiescence, then require exact stability.
                awaitQueue(repo) { it.paused && !it.running }
                val frozen = h.database.backupOutboxDao().count()
                delay(500)
                assertEquals(frozen, h.database.backupOutboxDao().count())
            }
            // Duplicate enqueue of one file is one row at most.
            repo.enqueueForFile("f1")
            val jobs = h.database.backupOutboxDao().all()
            assertEquals(jobs.size, jobs.distinctBy { it.sourceFileId to it.backupChatId }.size)
        }
    }

    @Test
    fun `pause halts pending growth and persists across reopen`() = runBlocking {
        SyncHarness().use { h ->
            seedMain(h, 100L, "TeleDrive Pranto Drive 1")
            seedBackup(h, 200L, "TeleDrive Pranto Drive 1 Backup 1", 100L)
            h.database.fileDao().upsert(file("file-1", 100L, 10))
            h.telegram.documents = listOf(doc(100L, 10, h.caption(manifest("file-1"))))
            val repo = repo(h)
            awaitQueue(repo) { !it.paused }
            repo.pauseQueue()
            // Auto-backup hook while paused adds no pending row.
            repo.enqueueForFile("file-1")
            assertEquals(0, h.database.backupOutboxDao().count())
            assertEquals(
                BackupLinkEntity.STATE_PENDING,
                h.database.backupLinkDao().byKey("file-1", 200L)?.state
            )
            // Reopen (new repository over the same DB): still paused,
            // no drain, no telegram work.
            val reopened = repo(h)
            val state = awaitQueue(reopened) { it.paused }
            assertTrue(state.paused)
            delay(500)
            assertTrue(h.telegram.forwardedCalls.isEmpty())
            assertEquals(0, h.database.backupOutboxDao().count())
            // Explicit resume re-queues the remembered link and drains.
            reopened.resumeQueue()
            withTimeout(20_000) {
                while (
                    h.database.backupLinkDao().byKey("file-1", 200L)?.state !=
                    BackupLinkEntity.STATE_DONE
                ) {
                    delay(100)
                }
            }
        }
    }

    @Test
    fun `cancel removes pending jobs only and stays paused`() = runBlocking {
        SyncHarness().use { h ->
            seedMain(h, 100L, "TeleDrive Pranto Drive 1")
            seedBackup(h, 200L, "TeleDrive Pranto Drive 1 Backup 1", 100L)
            h.database.fileDao().upsert(file("file-1", 100L, 10))
            h.telegram.documents = listOf(doc(100L, 10, h.caption(manifest("file-1"))))
            val repo = repo(h)
            awaitQueue(repo) { !it.paused }
            repo.syncNow(200L)
            repo.pauseQueue()
            repo.cancelQueue()
            assertEquals(0, h.database.backupOutboxDao().count())
            // Nothing deleted: main file, channels and link all remain.
            assertNotNull(h.database.fileDao().byId("file-1"))
            assertEquals(2, h.database.storageChannelDao().all().size)
            assertTrue(h.telegram.deletedMessages.isEmpty())
            val state = awaitQueue(repo) { it.paused }
            assertTrue(state.paused)
            // Sync now can queue the work again.
            repo.syncNow(200L)
            withTimeout(20_000) {
                while (
                    h.database.backupLinkDao().byKey("file-1", 200L)?.state !=
                    BackupLinkEntity.STATE_DONE
                ) {
                    delay(100)
                }
            }
        }
    }

    @Test
    fun `stale vc250 queue is quarantined before any network work`() = runBlocking {
        SyncHarness().use { h ->
            seedMain(h, 100L, "TeleDrive Pranto Drive 1")
            seedBackup(h, 200L, "TeleDrive Pranto Drive 1 Backup 1", 100L)
            // Seed the vc250 failure shape BEFORE the repository exists:
            // 1750 pending rows (875 files x CLONE+MIRROR pairs collapse
            // to one row each under the vc251 unique index, so seed
            // 1750 distinct stale rows), half already DONE, some
            // exhausted, some stuck on can't-edit.
            val jobs = mutableListOf<BackupOutboxEntity>()
            for (i in 1..1750) {
                val id = "stale-$i"
                h.database.fileDao().upsert(file(id, 100L, i.toLong()))
                h.database.backupLinkDao().upsert(
                    BackupLinkEntity(
                        sourceFileId = id,
                        backupChatId = 200L,
                        sourceChatId = 100L,
                        cloneMessageId = if (i % 2 == 0) 5000L + i else null,
                        name = "$id.mkv",
                        sizeBytes = 1000,
                        contentHash = "hash-$id",
                        state = if (i % 2 == 0) {
                            BackupLinkEntity.STATE_DONE
                        } else {
                            BackupLinkEntity.STATE_PENDING
                        },
                        lastError = if (i % 5 == 0) "Message can't be edited" else null,
                        updatedAt = 1
                    )
                )
                jobs += BackupOutboxEntity(
                    sourceFileId = id,
                    backupChatId = 200L,
                    jobType = BackupOutboxEntity.JOB_CLONE,
                    createdAt = i.toLong(),
                    attempts = if (i % 7 == 0) 5 else 1
                )
            }
            jobs.chunked(500).forEach { h.database.backupOutboxDao().enqueueAll(it) }
            assertEquals(1750, h.database.backupOutboxDao().count())

            val repo = repo(h)
            val state = awaitQueue(repo) { it.quarantined }
            assertTrue(state.paused)
            assertNotNull(state.healMessage)
            assertTrue(state.healMessage!!.contains("Old backup queue cleaned"))
            // Zero network/edit work happened before or during heal.
            assertTrue(h.telegram.forwardedCalls.isEmpty())
            assertTrue(h.telegram.editedCaptionTargets.isEmpty())
            assertTrue(h.telegram.captionSearchCalls.isEmpty())
            // vc252 order: ALL pending job rows cleaned, none kept.
            val kept = h.database.backupOutboxDao().count()
            assertEquals(0, kept)
            delay(1000)
            assertEquals(kept, h.database.backupOutboxDao().count())
            assertTrue(h.telegram.forwardedCalls.isEmpty())
            // Reopen: quarantine pause persists, still no auto-resume.
            val reopened = repo(h)
            val state2 = awaitQueue(reopened) { it.paused }
            assertTrue(state2.paused)
            delay(500)
            assertTrue(h.telegram.forwardedCalls.isEmpty())
            assertEquals(kept, h.database.backupOutboxDao().count())
        }
    }
}
