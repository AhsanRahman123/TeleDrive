package com.drdisagree.teledrive.data.repository

import com.drdisagree.teledrive.core.telegram.RemoteDocument
import com.drdisagree.teledrive.core.telegram.RemoteDocumentPage
import com.drdisagree.teledrive.core.telegram.TelegramException
import com.drdisagree.teledrive.data.local.entity.BackupLinkEntity
import com.drdisagree.teledrive.data.local.entity.BackupOutboxEntity
import com.drdisagree.teledrive.data.local.entity.BackupScanStateEntity
import com.drdisagree.teledrive.data.local.entity.FileEntity
import com.drdisagree.teledrive.data.local.entity.StorageChannelEntity
import com.drdisagree.teledrive.data.remote.telegram.RemoteFileManifest
import com.drdisagree.teledrive.domain.model.BackupState
import com.drdisagree.teledrive.domain.model.FileCategory
import com.drdisagree.teledrive.domain.repository.BackupQueueState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

/**
 * vc257 planted-defect rows for the backup investigation: PC-upload
 * blindness / false caught-up, scan false-complete on empty pages,
 * fresh-id clones unlinkable without a link row, content change while
 * paused, unbounded transient retry wedging the coordinator,
 * non-interruptible flood wait, silent scan bound, queued job cloning
 * a trashed/moved file, cancel/pause races, and scope leaks where
 * syncing one drive unpaused every drive. Replay shapes from
 * vc250/vc251 (queue rising with 0 done, false caught-up, adopt
 * completing, can't-edit terminal) stay covered by
 * BackupDriveVc252Test / BackupDriveVc251Test and are re-proven here
 * where the fix changed the path.
 */
class BackupDriveVc257Test {

    private fun file(
        id: String,
        chatId: Long,
        messageId: Long,
        sizeBytes: Long = 1000,
        contentHash: String = "hash-$id",
        trashedAt: Long? = null
    ) = FileEntity(
        id = id,
        folderId = null,
        name = "$id.mkv",
        sizeBytes = sizeBytes,
        mimeType = "video/x-matroska",
        category = FileCategory.VIDEO,
        localPath = null,
        contentHash = contentHash,
        chatId = chatId,
        messageId = messageId,
        remoteFileId = "remote-$id",
        remoteUniqueId = "unique-$id",
        backupState = BackupState.BACKED_UP,
        trashedAt = trashedAt,
        createdAt = 1,
        modifiedAt = 2,
        addedAt = 3
    )

    private fun doc(
        chatId: Long,
        messageId: Long,
        caption: String,
        uniqueFileId: String = "unique-$messageId",
        sizeBytes: Long = 1000
    ) = RemoteDocument(
        chatId = chatId,
        messageId = messageId,
        remoteFileId = "remote-$messageId",
        uniqueFileId = uniqueFileId,
        fileName = "movie.mkv",
        mimeType = "video/x-matroska",
        sizeBytes = sizeBytes,
        caption = caption,
        dateSeconds = 100
    )

    private fun manifest(
        fileId: String,
        sizeBytes: Long = 1000,
        contentHash: String = "hash-$fileId",
        trashedAt: Long? = null
    ) = RemoteFileManifest(
        fileId = fileId,
        name = "$fileId.mkv",
        folderPath = "",
        mimeType = "video/x-matroska",
        sizeBytes = sizeBytes,
        contentHash = contentHash,
        trashedAt = trashedAt,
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
        folderPathResolver = h.folderPaths,
        syncRepository = h.newSync()
    ).also {
        it.jobPacingMillis = { 0 }
        it.scanPagePacingMillis = 0
        it.transientBackoffMillis = { 0 }
    }

    private suspend fun awaitQueue(
        repo: BackupDriveRepositoryImpl,
        timeoutMs: Long = 30_000,
        predicate: (BackupQueueState) -> Boolean
    ): BackupQueueState = withTimeout(timeoutMs) {
        while (true) {
            val state = repo.observeQueue().first()
            if (predicate(state)) return@withTimeout state
            delay(50)
        }
        error("unreachable")
    }

    private suspend fun awaitBackup(
        repo: BackupDriveRepositoryImpl,
        chatId: Long,
        timeoutMs: Long = 30_000,
        predicate: (com.drdisagree.teledrive.domain.repository.BackupDriveInfo) -> Boolean
    ) = withTimeout(timeoutMs) {
        while (true) {
            val info = repo.observeBackupDrives().first().single { it.chatId == chatId }
            if (predicate(info)) return@withTimeout info
            delay(50)
        }
        error("unreachable")
    }

    private suspend fun seedMain(
        h: SyncHarness,
        chatId: Long,
        title: String,
        remoteFileCount: Int = 0
    ) {
        h.database.storageChannelDao().upsert(
            StorageChannelEntity(
                chatId, title,
                remoteFileCount = remoteFileCount,
                addedAt = 1, lastOpenedAt = 1
            )
        )
    }

    private suspend fun seedBackup(
        h: SyncHarness,
        chatId: Long,
        title: String,
        mainChatId: Long?,
        needsAttention: Boolean = false
    ) {
        h.database.storageChannelDao().upsert(
            StorageChannelEntity(
                chatId, title,
                kind = StorageChannelEntity.KIND_BACKUP,
                backupOfChatId = mainChatId,
                addedAt = 1, lastOpenedAt = 1,
                backupAccess = if (needsAttention) {
                    StorageChannelEntity.ACCESS_NEEDS_ATTENTION
                } else {
                    StorageChannelEntity.ACCESS_OK
                },
                backupAccessReason = if (needsAttention) "not an administrator" else null
            )
        )
    }

    /** Local rows plus their main-channel documents (main sync truth). */
    private suspend fun seedFiles(h: SyncHarness, mainChatId: Long, count: Int) {
        (1..count).map { file("f$it", mainChatId, it.toLong()) }
            .chunked(500)
            .forEach { h.database.fileDao().upsertAll(it) }
        h.telegram.documents = h.telegram.documents + (1..count).map {
            doc(
                mainChatId, it.toLong(), h.caption(manifest("f$it")),
                uniqueFileId = "unique-f$it"
            )
        }
    }

    private fun seedCopies(h: SyncHarness, backupChatId: Long, count: Int) {
        h.telegram.documents = h.telegram.documents + (1..count).map {
            doc(
                backupChatId, 900_000L + it, h.caption(manifest("f$it")),
                uniqueFileId = "unique-f$it"
            )
        }
    }

    private suspend fun seedScanComplete(h: SyncHarness, backupChatId: Long) {
        h.database.backupScanStateDao().upsert(
            BackupScanStateEntity(
                backupChatId = backupChatId,
                complete = true,
                updatedAt = 1
            )
        )
    }

    @Test
    fun `remote greater than local is not caught up and sync before check copies pc file`(): Unit =
        runBlocking {
            SyncHarness().use { h ->
                // Phone index knows f1 only; the PC uploaded f2 into the
                // main channel. Discovery counted 2 remote documents.
                seedMain(h, 100L, "TeleDrive Pranto Drive 1", remoteFileCount = 2)
                seedBackup(h, 200L, "TeleDrive Pranto Drive 1 Backup 1", 100L)
                seedFiles(h, 100L, 1)
                h.telegram.documents = h.telegram.documents + doc(
                    100L, 2L, h.caption(manifest("f2")),
                    uniqueFileId = "unique-f2"
                )
                seedCopies(h, 200L, 1)
                h.database.backupLinkDao().upsert(
                    BackupLinkEntity(
                        sourceFileId = "f1",
                        backupChatId = 200L,
                        sourceChatId = 100L,
                        cloneFileId = "f1",
                        cloneMessageId = 900_001L,
                        name = "f1.mkv",
                        sizeBytes = 1000,
                        contentHash = "hash-f1",
                        state = BackupLinkEntity.STATE_DONE,
                        updatedAt = 1
                    )
                )
                seedScanComplete(h, 200L)
                val repo = repo(h)
                awaitQueue(repo) { !it.paused }
                val before = repo.observeBackupDrives().first().single()
                assertFalse("false caught-up over a PC upload", before.caughtUp)
                assertTrue(before.notCheckedYet)
                assertTrue(before.mainUnchecked)

                repo.resumeQueue()
                val after = awaitBackup(repo, 200L) { it.caughtUp }
                assertEquals(2, after.mainFiles)
                assertEquals(2, after.linkedFiles)
                assertFalse(after.mainUnchecked)
                // Only the PC file was copied; f1 was never re-forwarded.
                assertEquals(
                    listOf(2L),
                    h.telegram.forwardedCalls.flatMap { it.third }
                )
                assertEquals(0, h.database.backupOutboxDao().count())
            }
        }

    @Test
    fun `main sync failure shows honest state and copies nothing`(): Unit = runBlocking {
        SyncHarness().use { h ->
            seedMain(h, 100L, "TeleDrive Pranto Drive 1", remoteFileCount = 2)
            seedBackup(h, 200L, "TeleDrive Pranto Drive 1 Backup 1", 100L)
            seedFiles(h, 100L, 1)
            seedCopies(h, 200L, 1)
            h.database.backupLinkDao().upsert(
                BackupLinkEntity(
                    sourceFileId = "f1",
                    backupChatId = 200L,
                    sourceChatId = 100L,
                    cloneMessageId = 900_001L,
                    name = "f1.mkv",
                    sizeBytes = 1000,
                    contentHash = "hash-f1",
                    state = BackupLinkEntity.STATE_DONE,
                    updatedAt = 1
                )
            )
            seedScanComplete(h, 200L)
            h.telegram.fetchPageOverride = { chatId, _, _ ->
                if (chatId == 100L) throw TelegramException(500, "boom")
                null
            }
            val repo = repo(h)
            awaitQueue(repo) { !it.paused }
            repo.resumeQueue()
            val state = awaitQueue(repo) { !it.running && it.lastError != null }
            assertTrue(state.lastError!!.contains("main drive", ignoreCase = true))
            val info = repo.observeBackupDrives().first().single()
            assertFalse(info.caughtUp)
            assertTrue(info.mainUnchecked)
            assertTrue(h.telegram.forwardedCalls.isEmpty())
            assertEquals(0, h.database.backupOutboxDao().count())
        }
    }

    @Test
    fun `empty documents page with cursor continues scan and links zero forwards`(): Unit =
        runBlocking {
            SyncHarness().use { h ->
                seedMain(h, 100L, "TeleDrive Pranto Drive 1")
                seedBackup(h, 200L, "TeleDrive Pranto Drive 1 Backup 1", 100L)
                seedFiles(h, 100L, 2)
                val copyF2 = doc(
                    200L, 900_002L, h.caption(manifest("f2")),
                    uniqueFileId = "unique-f2"
                )
                val copyF1 = doc(
                    200L, 900_001L, h.caption(manifest("f1")),
                    uniqueFileId = "unique-f1"
                )
                h.telegram.documents = h.telegram.documents + copyF2 + copyF1
                // A page of non-document messages maps to zero documents
                // but still carries a cursor: the scan must keep paging.
                h.telegram.fetchPageOverride = { chatId, from, _ ->
                    if (chatId != 200L) {
                        null
                    } else {
                        when (from) {
                            0L -> RemoteDocumentPage(listOf(copyF2), 555L)
                            555L -> RemoteDocumentPage(emptyList(), 444L)
                            else -> RemoteDocumentPage(listOf(copyF1), 0L)
                        }
                    }
                }
                val repo = repo(h)
                awaitQueue(repo) { !it.paused }
                repo.resumeQueue()
                val after = awaitBackup(repo, 200L) { it.caughtUp }
                assertEquals(2, after.linkedFiles)
                assertTrue(after.scanComplete)
                assertTrue(h.telegram.forwardedCalls.isEmpty())
            }
        }

    @Test
    fun `fresh id copy links via unique id in scan zero forwards`(): Unit = runBlocking {
        SyncHarness().use { h ->
            seedMain(h, 100L, "TeleDrive Pranto Drive 1")
            seedBackup(h, 200L, "TeleDrive Pranto Drive 1 Backup 1", 100L)
            seedFiles(h, 100L, 1)
            // App-made clone: caption carries a fresh clone id, no link
            // row survived. Only the Telegram unique id proves it.
            h.telegram.documents = h.telegram.documents + doc(
                200L, 900_001L,
                h.caption(manifest("clone-xyz", contentHash = "hash-f1")),
                uniqueFileId = "unique-f1"
            )
            val repo = repo(h)
            awaitQueue(repo) { !it.paused }
            repo.resumeQueue()
            val after = awaitBackup(repo, 200L) { it.caughtUp }
            assertEquals(1, after.linkedFiles)
            assertTrue(h.telegram.forwardedCalls.isEmpty())
            assertEquals(
                "clone-xyz",
                h.database.backupLinkDao().byKey("f1", 200L)?.cloneFileId
            )
        }
    }

    @Test
    fun `fresh id copy adopted by probe via hash search zero forwards`(): Unit = runBlocking {
        SyncHarness().use { h ->
            seedMain(h, 100L, "TeleDrive Pranto Drive 1")
            seedBackup(h, 200L, "TeleDrive Pranto Drive 1 Backup 1", 100L)
            seedFiles(h, 100L, 1)
            seedScanComplete(h, 200L)
            h.telegram.documents = h.telegram.documents + doc(
                200L, 900_001L,
                h.caption(manifest("clone-xyz", contentHash = "hash-f1")),
                uniqueFileId = "unique-f1"
            )
            val repo = repo(h)
            awaitQueue(repo) { !it.paused }
            repo.syncNow(200L)
            awaitBackup(repo, 200L) { it.caughtUp }
            assertTrue(h.telegram.forwardedCalls.isEmpty())
            assertEquals(
                BackupLinkEntity.STATE_DONE,
                h.database.backupLinkDao().byKey("f1", 200L)?.state
            )
        }
    }

    @Test
    fun `content change while paused re-clones on resume`(): Unit = runBlocking {
        SyncHarness().use { h ->
            seedMain(h, 100L, "TeleDrive Pranto Drive 1")
            seedBackup(h, 200L, "TeleDrive Pranto Drive 1 Backup 1", 100L)
            seedFiles(h, 100L, 1)
            seedCopies(h, 200L, 1)
            seedScanComplete(h, 200L)
            h.database.backupLinkDao().upsert(
                BackupLinkEntity(
                    sourceFileId = "f1",
                    backupChatId = 200L,
                    sourceChatId = 100L,
                    cloneFileId = "clone-1",
                    cloneMessageId = 900_001L,
                    name = "f1.mkv",
                    sizeBytes = 1000,
                    contentHash = "hash-f1",
                    state = BackupLinkEntity.STATE_DONE,
                    updatedAt = 1
                )
            )
            val repo = repo(h)
            awaitQueue(repo) { !it.paused }
            repo.pauseQueue()
            // Content replaced while paused (new hash and size).
            h.database.fileDao().upsert(
                file("f1", 100L, 1L, sizeBytes = 2000, contentHash = "hash-new")
            )
            h.telegram.documents = h.telegram.documents.map {
                if (it.chatId == 100L && it.messageId == 1L) {
                    it.copy(
                        caption = h.caption(
                            manifest("f1", sizeBytes = 2000, contentHash = "hash-new")
                        ),
                        sizeBytes = 2000
                    )
                } else {
                    it
                }
            }
            repo.enqueueForFile("f1")
            val held = h.database.backupLinkDao().byKey("f1", 200L)!!
            assertEquals(BackupLinkEntity.STATE_PENDING, held.state)
            // The stale clone fingerprint must not be overwritten, or
            // Resume would call the old copy done.
            assertEquals("hash-f1", held.contentHash)
            assertEquals(1000L, held.sizeBytes)
            assertTrue(h.telegram.forwardedCalls.isEmpty())

            repo.resumeQueue()
            awaitBackup(repo, 200L) { it.caughtUp }
            assertEquals(listOf(1L), h.telegram.forwardedCalls.flatMap { it.third })
            assertTrue(900_001L in h.telegram.deletedMessages)
            val link = h.database.backupLinkDao().byKey("f1", 200L)!!
            assertEquals("hash-new", link.contentHash)
            assertEquals(2000L, link.sizeBytes)
        }
    }

    @Test
    fun `transient 500 job parks with last error and other drive processed`(): Unit =
        runBlocking {
            SyncHarness().use { h ->
                seedMain(h, 100L, "TeleDrive Pranto Drive 1")
                seedBackup(h, 200L, "TeleDrive Pranto Drive 1 Backup 1", 100L)
                seedBackup(h, 201L, "TeleDrive Pranto Drive 1 Backup 2", 100L)
                seedFiles(h, 100L, 1)
                h.telegram.forwardFailure = { _, to, _ ->
                    if (to == 200L) {
                        TelegramException(500, "network timeout")
                    } else {
                        null
                    }
                }
                val repo = repo(h)
                awaitQueue(repo) { !it.paused }
                repo.resumeQueue()
                val state = awaitQueue(repo) { !it.running && it.lastError != null }
                // Bounded retries this run, then parked — never a wedge.
                assertEquals(
                    3,
                    h.telegram.forwardedCalls.count { it.second == 200L }
                )
                assertEquals(0, h.database.backupOutboxDao().countForBackup(200L))
                val parked = h.database.backupLinkDao().byKey("f1", 200L)!!
                assertEquals(BackupLinkEntity.STATE_PENDING, parked.state)
                assertTrue(parked.lastError!!.contains("attempt", ignoreCase = true))
                assertTrue(state.lastError!!.contains("attempt", ignoreCase = true))
                // The other backup still completed.
                val good = awaitBackup(repo, 201L) { it.caughtUp }
                assertEquals(1, good.linkedFiles)
            }
        }

    @Test
    fun `pause during flood wait stops fast and countdown is visible`(): Unit = runBlocking {
        SyncHarness().use { h ->
            seedMain(h, 100L, "TeleDrive Pranto Drive 1")
            seedBackup(h, 200L, "TeleDrive Pranto Drive 1 Backup 1", 100L)
            seedFiles(h, 100L, 1)
            seedScanComplete(h, 200L)
            h.telegram.forwardFailure = { _, _, _ ->
                TelegramException(429, "Too many requests: retry after 30", 30)
            }
            val repo = repo(h)
            awaitQueue(repo) { !it.paused }
            repo.syncNow(200L)
            val waiting = awaitQueue(repo) { it.floodWaitSeconds != null }
            assertTrue(waiting.floodWaitSeconds!! in 1..31)
            assertTrue(
                waiting.floodWaitReason!!.contains("flood", ignoreCase = true)
            )
            repo.pauseQueue()
            val stopped = awaitQueue(repo, timeoutMs = 5_000) {
                it.paused && !it.running
            }
            assertEquals(null, stopped.floodWaitSeconds)
            assertEquals(1, h.telegram.forwardedCalls.size)
            // Job kept for Resume; no retry storm after Pause.
            assertEquals(1, h.database.backupOutboxDao().count())
            delay(1000)
            assertEquals(1, h.telegram.forwardedCalls.size)
        }
    }

    @Test
    fun `scan bound auto continues to complete in one resume`(): Unit = runBlocking {
        SyncHarness().use { h ->
            seedMain(h, 100L, "TeleDrive Pranto Drive 1")
            seedBackup(h, 200L, "TeleDrive Pranto Drive 1 Backup 1", 100L)
            seedFiles(h, 100L, 250)
            seedCopies(h, 200L, 250)
            val repo = repo(h)
            repo.scanRunBoundOverride = 100
            awaitQueue(repo) { !it.paused }
            repo.resumeQueue()
            val after = awaitBackup(repo, 200L, timeoutMs = 60_000) { it.caughtUp }
            assertEquals(250, after.linkedFiles)
            assertTrue(after.scanComplete)
            assertTrue(h.telegram.forwardedCalls.isEmpty())
        }
    }

    @Test
    fun `trashed or moved after enqueue is never cloned`(): Unit = runBlocking {
        SyncHarness().use { h ->
            seedMain(h, 100L, "TeleDrive Pranto Drive 1")
            seedBackup(h, 200L, "TeleDrive Pranto Drive 1 Backup 1", 100L)
            seedFiles(h, 100L, 2)
            seedScanComplete(h, 200L)
            // Repository first, jobs after: jobs/links seeded before
            // the repository exists on a fresh DB are the vc252
            // first-launch quarantine shape — heal deletes the jobs
            // and pauses, so awaitQueue { !paused } never settles
            // (vc257 CI timeout). That shape is covered by the vc252
            // quarantine rows; this row is the run-time recheck.
            val repo = repo(h)
            awaitQueue(repo) { !it.paused }
            for (id in listOf("f1", "f2")) {
                h.database.backupLinkDao().upsert(
                    BackupLinkEntity(
                        sourceFileId = id,
                        backupChatId = 200L,
                        sourceChatId = 100L,
                        name = "$id.mkv",
                        sizeBytes = 1000,
                        contentHash = "hash-$id",
                        state = BackupLinkEntity.STATE_PENDING,
                        updatedAt = 1
                    )
                )
                h.database.backupOutboxDao().enqueue(
                    BackupOutboxEntity(
                        sourceFileId = id,
                        backupChatId = 200L,
                        jobType = BackupOutboxEntity.JOB_CLONE,
                        createdAt = 1
                    )
                )
            }
            // f1 trashed after its job was queued; f2 moved to
            // another drive after its job was queued (row re-pointed
            // and its main-channel document gone, as a real move
            // leaves it — keeping the document would let main sync
            // delete the foreign row and the moved recheck in
            // runJob would never be exercised).
            h.database.fileDao().upsert(file("f1", 100L, 1L, trashedAt = 123L))
            h.telegram.documents = h.telegram.documents.mapNotNull {
                when {
                    it.chatId == 100L && it.messageId == 1L ->
                        it.copy(caption = h.caption(manifest("f1", trashedAt = 123L)))
                    it.chatId == 100L && it.messageId == 2L -> null
                    else -> it
                }
            }
            h.database.fileDao().upsert(file("f2", 999L, 2L))
            repo.resumeQueue()
            // pending starts at 2, so this only settles once both
            // jobs were actually dropped and the coordinator ended.
            awaitQueue(repo) { !it.running && it.pending == 0 }
            delay(500)
            assertTrue(h.telegram.forwardedCalls.isEmpty())
            assertEquals(0, h.database.backupOutboxDao().count())
        }
    }

    @Test
    fun `cancel during copy chunk leaves zero pending`(): Unit = runBlocking {
        SyncHarness().use { h ->
            seedMain(h, 100L, "TeleDrive Pranto Drive 1")
            seedBackup(h, 200L, "TeleDrive Pranto Drive 1 Backup 1", 100L)
            seedFiles(h, 100L, 50)
            seedScanComplete(h, 200L)
            val repo = repo(h)
            awaitQueue(repo) { !it.paused }
            var forwards = 0
            h.telegram.onForward = {
                if (++forwards == 1) repo.cancelQueue()
            }
            repo.syncNow(200L)
            awaitQueue(repo) { it.paused && !it.running }
            delay(1000)
            assertEquals(0, h.database.backupOutboxDao().count())
            assertEquals(1, h.telegram.forwardedCalls.size)
            // Only the in-flight copy this run just made may be
            // cleaned up; no main-drive message is ever deleted.
            assertTrue(h.telegram.deletedMessages.all { it >= 2_000_000L })
            assertEquals(50, h.database.fileDao().boundRowsInChat(100L).size)
        }
    }

    @Test
    fun `duplicate enqueue planted stays one row`(): Unit = runBlocking {
        SyncHarness().use { h ->
            seedMain(h, 100L, "TeleDrive Pranto Drive 1")
            seedBackup(h, 200L, "TeleDrive Pranto Drive 1 Backup 1", 100L)
            seedFiles(h, 100L, 1)
            val repo = repo(h)
            awaitQueue(repo) { !it.paused }
            repo.pauseQueue()
            val job = BackupOutboxEntity(
                sourceFileId = "f1",
                backupChatId = 200L,
                jobType = BackupOutboxEntity.JOB_CLONE,
                createdAt = 1
            )
            h.database.backupOutboxDao().enqueue(job)
            // Planted duplicates: same row again, and the upload hook.
            h.database.backupOutboxDao().enqueue(job.copy(createdAt = 2))
            repo.enqueueForFile("f1")
            assertEquals(1, h.database.backupOutboxDao().count())
            assertEquals(
                1,
                repo.observeBackupDrives().first().single().pendingJobs
            )
        }
    }

    @Test
    fun `pause during enqueue chunk stops pending growth and network`(): Unit = runBlocking {
        SyncHarness().use { h ->
            seedMain(h, 100L, "TeleDrive Pranto Drive 1")
            seedBackup(h, 200L, "TeleDrive Pranto Drive 1 Backup 1", 100L)
            seedFiles(h, 100L, 100)
            seedScanComplete(h, 200L)
            val repo = repo(h)
            awaitQueue(repo) { !it.paused }
            var forwards = 0
            h.telegram.onForward = {
                if (++forwards == 1) repo.pauseQueue()
            }
            repo.syncNow(200L)
            awaitQueue(repo) { it.paused && !it.running }
            val pending = h.database.backupOutboxDao().count()
            // vc257 hunter fix: Pause stops the in-flight copy in
            // its settle stage and its job stays queued, so the
            // whole first chunk (10) is still pending — and
            // nothing beyond the chunk was ever queued.
            assertTrue("pending grew past one chunk: $pending", pending <= 10)
            assertEquals(1, h.telegram.forwardedCalls.size)
            delay(1000)
            assertEquals(pending, h.database.backupOutboxDao().count())
            assertEquals(1, h.telegram.forwardedCalls.size)
        }
    }

    @Test
    fun `second resume after app made copies forwards nothing`(): Unit = runBlocking {
        SyncHarness().use { h ->
            seedMain(h, 100L, "TeleDrive Pranto Drive 1")
            seedBackup(h, 200L, "TeleDrive Pranto Drive 1 Backup 1", 100L)
            seedFiles(h, 100L, 5)
            val repo = repo(h)
            awaitQueue(repo) { !it.paused }
            repo.resumeQueue()
            awaitBackup(repo, 200L) { it.caughtUp }
            assertEquals(5, h.telegram.forwardedCalls.size)
            val edits = h.telegram.editedCaptionTargets.size
            repo.resumeQueue()
            repo.syncNow(200L)
            delay(1500)
            assertEquals(5, h.telegram.forwardedCalls.size)
            assertEquals(edits, h.telegram.editedCaptionTargets.size)
            assertEquals(0, h.database.backupOutboxDao().count())
            assertTrue(repo.observeBackupDrives().first().single().caughtUp)
        }
    }

    @Test
    fun `force stop simulation new repository paused counts true resume no duplicates`(): Unit =
        runBlocking {
            SyncHarness().use { h ->
                seedMain(h, 100L, "TeleDrive Pranto Drive 1")
                seedBackup(h, 200L, "TeleDrive Pranto Drive 1 Backup 1", 100L)
                seedFiles(h, 100L, 5)
                seedCopies(h, 200L, 3)
                val repo = repo(h)
                awaitQueue(repo) { !it.paused }
                var forwards = 0
                h.telegram.onForward = {
                    if (++forwards == 1) repo.pauseQueue()
                }
                repo.resumeQueue()
                awaitQueue(repo) { it.paused && !it.running }
                assertEquals(1, h.telegram.forwardedCalls.size)

                // Process death: a fresh repository over the same DB.
                h.telegram.onForward = {}
                val reopened = repo(h)
                val state = awaitQueue(reopened) { it.paused && !it.running }
                assertTrue(state.paused)
                val info = reopened.observeBackupDrives().first().single()
                assertEquals(5, info.mainFiles)
                // vc257 hunter fix: the copy forwarded before Pause
                // landed but was never labelled, so it is not
                // counted linked yet; its ids are on the link and
                // Resume mirrors it instead of re-forwarding.
                assertEquals(3, info.linkedFiles)
                // Both missing files (f4, f5) were queued as one
                // chunk before the first copy ran; Pause kept f4's
                // in-flight job and f5's untouched job, so 2 pending
                // is the truthful count (was asserted 1 — that
                // predated chunk queueing and never matched it).
                assertEquals(2, info.pendingJobs)
                assertFalse(info.caughtUp)
                delay(1000)
                assertEquals(1, h.telegram.forwardedCalls.size)

                reopened.resumeQueue()
                val after = awaitBackup(reopened, 200L) { it.caughtUp }
                assertEquals(5, after.linkedFiles)
                // Exactly the two missing files were ever forwarded.
                assertEquals(
                    setOf(4L, 5L),
                    h.telegram.forwardedCalls.flatMap { it.third }.toSet()
                )
                assertEquals(2, h.telegram.forwardedCalls.size)
                assertEquals(0, h.database.backupOutboxDao().count())
            }
        }

    @Test
    fun `sync now one drive does not unpause other drives`(): Unit = runBlocking {
        SyncHarness().use { h ->
            seedMain(h, 100L, "TeleDrive Pranto Drive 1")
            seedBackup(h, 200L, "TeleDrive Pranto Drive 1 Backup 1", 100L)
            seedBackup(h, 201L, "TeleDrive Pranto Drive 1 Backup 2", 100L)
            seedFiles(h, 100L, 1)
            val repo = repo(h)
            awaitQueue(repo) { !it.paused }
            repo.pauseQueue()
            repo.syncNow(200L)
            // Restricted run finishes and the queue is paused again:
            // the other backup never ran.
            val state = awaitQueue(repo) { it.paused && !it.running }
            assertTrue(
                state.notice!!.contains("only", ignoreCase = true)
            )
            val first = repo.observeBackupDrives().first()
                .single { it.chatId == 200L }
            val second = repo.observeBackupDrives().first()
                .single { it.chatId == 201L }
            assertTrue(first.caughtUp)
            assertEquals(0, second.linkedFiles)
            assertEquals(0, second.pendingJobs)
            assertTrue(h.telegram.forwardedCalls.all { it.second == 200L })

            repo.resumeQueue()
            awaitBackup(repo, 201L) { it.caughtUp }
        }
    }

    @Test
    fun `needs attention and unmatched sync shows message and stays paused`(): Unit =
        runBlocking {
            SyncHarness().use { h ->
                seedMain(h, 100L, "TeleDrive Pranto Drive 1")
                seedBackup(
                    h, 201L, "TeleDrive Pranto Drive 1 Backup 2", 100L,
                    needsAttention = true
                )
                seedBackup(h, 202L, "TeleDrive Mystery Backup 1", null)
                seedFiles(h, 100L, 1)
                val repo = repo(h)
                awaitQueue(repo) { !it.paused }
                repo.pauseQueue()

                repo.syncNow(201L)
                var state = repo.observeQueue().first()
                assertTrue(state.paused)
                assertTrue(
                    state.lastError!!.contains("needs attention", ignoreCase = true)
                )
                repo.syncNow(202L)
                state = repo.observeQueue().first()
                assertTrue(state.paused)
                assertTrue(
                    state.lastError!!.contains("match", ignoreCase = true)
                )
                val unmatched = repo.observeBackupDrives().first()
                    .single { it.chatId == 202L }
                assertTrue(unmatched.unmatched)
                assertFalse(unmatched.caughtUp)
                assertTrue(h.telegram.forwardedCalls.isEmpty())
                assertEquals(0, h.database.backupOutboxDao().count())
            }
        }

    @Test
    fun `start work in coordinator finish window runs and notice names it`(): Unit =
        runBlocking {
            SyncHarness().use { h ->
                seedMain(h, 100L, "TeleDrive Pranto Drive 1")
                seedBackup(h, 200L, "TeleDrive Pranto Drive 1 Backup 1", 100L)
                seedBackup(h, 201L, "TeleDrive Pranto Drive 1 Backup 2", 100L)
                seedFiles(h, 100L, 1)
                seedScanComplete(h, 200L)
                seedScanComplete(h, 201L)
                val repo = repo(h)
                awaitQueue(repo) { !it.paused }
                repo.pauseQueue()
                // Plant a Sync-now for the other drive in the exact
                // finish window: after the restricted run's
                // restart/re-pause decision, before its job ends.
                // Before the fix this scope stranded and the queue
                // re-paused claiming only Backup 1 had synced.
                var planted = false
                repo.onCoordinatorFinishing = {
                    if (!planted) {
                        planted = true
                        runBlocking { repo.syncNow(201L) }
                    }
                }
                repo.syncNow(200L)
                val state = awaitQueue(repo) {
                    it.paused && !it.running &&
                        it.notice?.contains("Backup 2") == true
                }
                assertTrue(state.notice!!.contains("Synced only"))
                assertTrue(
                    repo.observeBackupDrives().first()
                        .single { it.chatId == 200L }.caughtUp
                )
                assertTrue(
                    repo.observeBackupDrives().first()
                        .single { it.chatId == 201L }.caughtUp
                )
                assertEquals(
                    listOf(200L, 201L),
                    h.telegram.forwardedCalls.map { it.second }
                )
            }
        }

    @Test
    fun `cancel racing resume keeps new generation rows`(): Unit = runBlocking {
        SyncHarness().use { h ->
            seedMain(h, 100L, "TeleDrive Pranto Drive 1")
            seedBackup(h, 200L, "TeleDrive Pranto Drive 1 Backup 1", 100L)
            seedBackup(h, 201L, "TeleDrive Pranto Drive 1 Backup 2", 100L)
            seedFiles(h, 100L, 1)
            seedScanComplete(h, 200L)
            seedScanComplete(h, 201L)
            val repo = repo(h)
            awaitQueue(repo) { !it.paused }
            var firstForward = true
            h.telegram.onForward = {
                if (firstForward) {
                    firstForward = false
                    // Hold the coordinator inside the forward so the
                    // Cancel join is still waiting when Resume lands.
                    withContext(NonCancellable) { delay(1_500) }
                } else {
                    delay(300)
                }
            }
            repo.syncNow(200L)
            withTimeout(10_000) {
                while (h.telegram.forwardedCalls.isEmpty()) delay(25)
            }
            val cancelJob = async { repo.cancelQueue() }
            delay(400)
            // Resume + an upload hook land during the Cancel join:
            // the Backup 2 row is new-generation and must survive.
            repo.resumeQueue()
            repo.enqueueForFile("f1")
            assertEquals(
                1,
                h.database.backupOutboxDao().countForBackup(201L)
            )
            cancelJob.await()
            assertEquals(
                "cancel wiped the new run's row",
                1,
                h.database.backupOutboxDao().countForBackup(201L)
            )
            awaitBackup(repo, 200L) { it.caughtUp }
            awaitBackup(repo, 201L) { it.caughtUp }
            assertEquals(
                1,
                h.telegram.forwardedCalls.count { it.second == 201L }
            )
            assertEquals(0, h.database.backupOutboxDao().count())
        }
    }

    @Test
    fun `caption probe failure parks job and forwards nothing`(): Unit = runBlocking {
        SyncHarness().use { h ->
            seedMain(h, 100L, "TeleDrive Pranto Drive 1")
            seedBackup(h, 200L, "TeleDrive Pranto Drive 1 Backup 1", 100L)
            seedFiles(h, 100L, 1)
            seedScanComplete(h, 200L)
            // A copy may already exist; the probe search failing
            // must never be read as "no copy" and forwarded over.
            h.telegram.captionSearchFailure =
                TelegramException(500, "search boom")
            val repo = repo(h)
            awaitQueue(repo) { !it.paused }
            repo.syncNow(200L)
            val state = awaitQueue(repo) {
                !it.running && it.lastError != null
            }
            assertTrue(state.lastError!!.contains("attempt", ignoreCase = true))
            assertTrue(
                "probe failure forwarded a possible duplicate",
                h.telegram.forwardedCalls.isEmpty()
            )
            // Bounded retries: one failed probe per attempt.
            assertEquals(3, h.telegram.captionSearchCalls.size)
            val parked = h.database.backupLinkDao().byKey("f1", 200L)!!
            assertEquals(BackupLinkEntity.STATE_PENDING, parked.state)
            assertTrue(parked.lastError != null)
            assertEquals(0, h.database.backupOutboxDao().count())

            // Search healthy again: Resume copies exactly once.
            h.telegram.captionSearchFailure = null
            repo.resumeQueue()
            awaitBackup(repo, 200L) { it.caughtUp }
            assertEquals(1, h.telegram.forwardedCalls.size)
        }
    }

    @Test
    fun `pause during settle keeps landed copy resume mirrors no duplicate`(): Unit =
        runBlocking {
            SyncHarness().use { h ->
                seedMain(h, 100L, "TeleDrive Pranto Drive 1")
                seedBackup(h, 200L, "TeleDrive Pranto Drive 1 Backup 1", 100L)
                seedFiles(h, 100L, 1)
                seedScanComplete(h, 200L)
                val repo = repo(h)
                awaitQueue(repo) { !it.paused }
                var forwards = 0
                h.telegram.onForward = {
                    if (++forwards == 1) repo.pauseQueue()
                }
                repo.syncNow(200L)
                awaitQueue(repo) { it.paused && !it.running }
                // Forward landed, settle stopped at Pause: no caption
                // edit yet, landed copy kept (not deleted), job and
                // link ids recorded for Resume.
                assertEquals(1, h.telegram.forwardedCalls.size)
                assertTrue(h.telegram.editedCaptionTargets.isEmpty())
                assertTrue(h.telegram.deletedMessages.isEmpty())
                assertEquals(1, h.database.backupOutboxDao().count())
                val held = h.database.backupLinkDao().byKey("f1", 200L)!!
                assertEquals(BackupLinkEntity.STATE_PENDING, held.state)
                assertTrue(held.cloneMessageId != null)
                delay(500)
                assertEquals(1, h.telegram.forwardedCalls.size)

                repo.resumeQueue()
                awaitBackup(repo, 200L) { it.caughtUp }
                // Resume only labelled the landed copy: still one
                // forward ever, exactly one caption edit.
                assertEquals(1, h.telegram.forwardedCalls.size)
                assertEquals(1, h.telegram.editedCaptionTargets.size)
                assertEquals(
                    BackupLinkEntity.STATE_DONE,
                    h.database.backupLinkDao().byKey("f1", 200L)?.state
                )
                assertEquals(0, h.database.backupOutboxDao().count())
            }
        }
}
