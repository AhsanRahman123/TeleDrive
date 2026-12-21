package com.drdisagree.teledrive.data.repository

import com.drdisagree.teledrive.core.telegram.RemoteDocument
import com.drdisagree.teledrive.data.local.entity.BackupLinkEntity
import com.drdisagree.teledrive.data.local.entity.BackupOutboxEntity
import com.drdisagree.teledrive.data.local.entity.BackupQueueStateEntity
import com.drdisagree.teledrive.data.local.entity.FileEntity
import com.drdisagree.teledrive.data.local.entity.StorageChannelEntity
import com.drdisagree.teledrive.data.remote.telegram.RemoteFileManifest
import com.drdisagree.teledrive.domain.model.BackupState
import com.drdisagree.teledrive.domain.model.FileCategory
import com.drdisagree.teledrive.domain.repository.BackupQueueState
import com.drdisagree.teledrive.domain.repository.BackupStage
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

/**
 * vc252 planted-defect rows for the 2026-12-21 vc251 phone failure:
 * Resume mass-enqueued 70 -> 5505 pending with 0 done while Waiting,
 * Pause taps during enqueue did nothing, existing forwarded copies
 * showed Behind-by-full-count with 0 linked, queue text clipped
 * behind the bubble. Each row fails on the vc251 behaviour it names.
 */
class BackupDriveVc252Test {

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

    private suspend fun seedMain(h: SyncHarness, chatId: Long, title: String) {
        h.database.storageChannelDao().upsert(
            StorageChannelEntity(chatId, title, addedAt = 1, lastOpenedAt = 1)
        )
    }

    private suspend fun seedBackup(
        h: SyncHarness,
        chatId: Long,
        title: String,
        mainChatId: Long,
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

    private suspend fun seedFiles(h: SyncHarness, mainChatId: Long, count: Int) {
        (1..count).map { file("f$it", mainChatId, it.toLong()) }
            .chunked(500)
            .forEach { h.database.fileDao().upsertAll(it) }
    }

    /** Forwarded copies of f1..f[count] already sitting in the backup. */
    private fun seedCopies(h: SyncHarness, backupChatId: Long, count: Int) {
        h.telegram.documents = h.telegram.documents + (1..count).map {
            doc(backupChatId, 900_000L + it, h.caption(manifest("f$it")))
        }
    }

    @Test
    fun `stale vc251 5505 queue quarantined zero network and never auto-resumes`() =
        runBlocking {
            SyncHarness().use { h ->
                seedMain(h, 102L, "TeleDrive Pranto Drive 3")
                for (n in 1..3) {
                    seedBackup(h, 200L + n, "TeleDrive Pranto Drive 3 Backup $n", 102L)
                }
                seedFiles(h, 102L, 5505)
                // vc251 shape: 5505 queued rows, 1005 of them for links
                // already DONE (stale), the rest kept.
                val links = (1..5505).map { i ->
                    BackupLinkEntity(
                        sourceFileId = "f$i",
                        backupChatId = 201L + (i % 3),
                        sourceChatId = 102L,
                        cloneMessageId = if (i <= 1005) 700_000L + i else null,
                        name = "f$i.mkv",
                        sizeBytes = 1000,
                        contentHash = "hash-f$i",
                        state = if (i <= 1005) {
                            BackupLinkEntity.STATE_DONE
                        } else {
                            BackupLinkEntity.STATE_PENDING
                        },
                        updatedAt = 1
                    )
                }
                links.chunked(500).forEach { h.database.backupLinkDao().upsertAll(it) }
                val jobs = (1..5505).map { i ->
                    BackupOutboxEntity(
                        sourceFileId = "f$i",
                        backupChatId = 201L + (i % 3),
                        jobType = BackupOutboxEntity.JOB_CLONE,
                        createdAt = i.toLong(),
                        attempts = 1
                    )
                }
                jobs.chunked(500).forEach { h.database.backupOutboxDao().enqueueAll(it) }
                assertEquals(5505, h.database.backupOutboxDao().count())

                val repo = repo(h)
                val state = awaitQueue(repo) { it.quarantined }
                assertTrue(state.paused)
                assertTrue(state.healMessage!!.contains("1005 stale jobs removed"))
                assertTrue(state.healMessage!!.contains("4500 kept"))
                assertEquals(4500, h.database.backupOutboxDao().count())
                // Zero network/copy/edit/search before explicit Resume.
                assertTrue(h.telegram.fetchCalls.isEmpty())
                assertTrue(h.telegram.forwardedCalls.isEmpty())
                assertTrue(h.telegram.editedCaptionTargets.isEmpty())
                assertTrue(h.telegram.captionSearchCalls.isEmpty())
                delay(1000)
                assertEquals(4500, h.database.backupOutboxDao().count())

                // Reopen (process death shape): still paused, pending
                // frozen, still zero network. Never auto-resumes.
                val reopened = repo(h)
                val state2 = awaitQueue(reopened) { it.paused }
                assertTrue(state2.paused)
                delay(1000)
                assertEquals(4500, h.database.backupOutboxDao().count())
                assertTrue(h.telegram.fetchCalls.isEmpty())
                assertTrue(h.telegram.forwardedCalls.isEmpty())
            }
        }

    @Test
    fun `resume links existing copies bounded pending never explodes no duplicate forward`() =
        runBlocking {
            SyncHarness().use { h ->
                // Drive 1 scale: 2294 files, all already forwarded.
                seedMain(h, 100L, "TeleDrive Pranto Drive 1")
                seedBackup(h, 200L, "TeleDrive Pranto Drive 1 Backup 1", 100L)
                seedFiles(h, 100L, 2294)
                seedCopies(h, 200L, 2294)
                // Remembered PENDING links with no jobs — the exact
                // vc251 mass-enqueue trigger.
                val links = (1..2294).map { i ->
                    BackupLinkEntity(
                        sourceFileId = "f$i",
                        backupChatId = 200L,
                        sourceChatId = 100L,
                        name = "f$i.mkv",
                        sizeBytes = 1000,
                        contentHash = "hash-f$i",
                        state = BackupLinkEntity.STATE_PENDING,
                        updatedAt = 1
                    )
                }
                links.chunked(500).forEach { h.database.backupLinkDao().upsertAll(it) }

                val repo = repo(h)
                awaitQueue(repo) { !it.paused || it.quarantined }
                // Cold start with pending links: paused, nothing queued.
                assertEquals(0, h.database.backupOutboxDao().count())
                // Counts truthful before checking: not Behind-by-full.
                val before = repo.observeBackupDrives().first().single()
                assertEquals(2294, before.mainFiles)
                assertEquals(0, before.linkedFiles)
                assertTrue(before.notCheckedYet)
                assertFalse(before.caughtUp)

                repo.resumeQueue()
                var maxPending = 0
                withTimeout(60_000) {
                    while (true) {
                        val pending = h.database.backupOutboxDao().count()
                        if (pending > maxPending) maxPending = pending
                        val backup = repo.observeBackupDrives().first().single()
                        if (backup.caughtUp) break
                        delay(50)
                    }
                }
                // Pending never exploded; done progressed by linking.
                assertTrue("pending exploded to $maxPending", maxPending <= 10)
                assertEquals(0, h.database.backupOutboxDao().count())
                // Duplicate-forward impossible: every copy existed.
                assertTrue(h.telegram.forwardedCalls.isEmpty())
                assertTrue(h.telegram.editedCaptionTargets.isEmpty())
                val after = repo.observeBackupDrives().first().single()
                assertEquals(2294, after.linkedFiles)
                assertTrue(after.scanComplete)
                assertTrue(after.caughtUp)
                val queue = repo.observeQueue().first()
                assertTrue(queue.doneThisRun >= 2294)
                assertTrue(queue.linkedThisRun >= 2294)

                // Re-resume / re-sync idempotent: no rows, no forwards.
                repo.resumeQueue()
                repo.syncNow(200L)
                delay(1000)
                assertEquals(0, h.database.backupOutboxDao().count())
                assertTrue(h.telegram.forwardedCalls.isEmpty())
            }
        }

    @Test
    fun `pause mid-scan freezes progress and resume continues from checkpoint`() =
        runBlocking {
            SyncHarness().use { h ->
                // Drive 2 scale: 4775 files, all already forwarded.
                seedMain(h, 101L, "TeleDrive Pranto Drive 2")
                seedBackup(h, 200L, "TeleDrive Pranto Drive 2 Backup 1", 101L)
                seedFiles(h, 101L, 4775)
                seedCopies(h, 200L, 4775)
                val repo = repo(h)
                awaitQueue(repo) { !it.paused }
                // Pause lands inside the 5th scan page fetch.
                var fetches = 0
                h.telegram.onFetchChat = { chatId, _ ->
                    if (chatId == 200L && ++fetches == 5) {
                        repo.pauseQueue()
                    }
                }
                repo.resumeQueue()
                val paused = awaitQueue(repo) { it.paused && !it.running }
                assertTrue(paused.paused)
                val scanAfterPause = h.database.backupScanStateDao().byId(200L)
                assertTrue(scanAfterPause != null)
                assertFalse(scanAfterPause!!.complete)
                assertTrue(scanAfterPause.scannedCount in 100..1000)
                val linkedAfterPause = repo.observeBackupDrives().first()
                    .single().linkedFiles
                assertTrue(linkedAfterPause in 1 until 4775)
                val fetchesAfterPause = h.telegram.fetchCalls.size
                val pendingAfterPause = h.database.backupOutboxDao().count()
                delay(1000)
                // Frozen: no more pages, no pending growth, no forwards.
                assertEquals(fetchesAfterPause, h.telegram.fetchCalls.size)
                assertEquals(pendingAfterPause, h.database.backupOutboxDao().count())
                assertEquals(
                    linkedAfterPause,
                    repo.observeBackupDrives().first().single().linkedFiles
                )
                assertTrue(h.telegram.forwardedCalls.isEmpty())

                // Resume continues from the checkpoint, not page one:
                // first fetch after resume uses the saved cursor.
                h.telegram.onFetchChat = { _, _ -> }
                val cursor = scanAfterPause.cursorMessageId
                val fetchesBeforeResume = h.telegram.fetchCalls.size
                repo.resumeQueue()
                withTimeout(60_000) {
                    while (!repo.observeBackupDrives().first().single().caughtUp) {
                        delay(50)
                    }
                }
                val firstResumeFetch = h.telegram.fetchCalls[fetchesBeforeResume]
                assertEquals(200L, firstResumeFetch.first)
                assertEquals(cursor, firstResumeFetch.second)
                assertTrue(h.telegram.forwardedCalls.isEmpty())
                assertEquals(
                    4775,
                    repo.observeBackupDrives().first().single().linkedFiles
                )
            }
        }

    @Test
    fun `pause mid-copy freezes queue and only missing files are copied`() =
        runBlocking {
            SyncHarness().use { h ->
                // Drive 3 scale shape, smaller: 5157 proven by scan in
                // the quarantine row; here 300 files, 290 copies exist,
                // 10 genuinely missing.
                seedMain(h, 102L, "TeleDrive Pranto Drive 3")
                seedBackup(h, 200L, "TeleDrive Pranto Drive 3 Backup 1", 102L)
                seedFiles(h, 102L, 300)
                h.telegram.documents = (1..300).map {
                    doc(102L, it.toLong(), h.caption(manifest("f$it")))
                }
                seedCopies(h, 200L, 290)
                val repo = repo(h)
                awaitQueue(repo) { !it.paused }
                // Pause lands inside the first copy forward.
                var forwards = 0
                h.telegram.onForward = {
                    if (++forwards == 1) repo.pauseQueue()
                }
                repo.syncNow(200L)
                val pausedState = awaitQueue(repo) { it.paused && !it.running }
                // Copy total was truthfully known: exactly 10 missing.
                assertEquals(10, pausedState.copyTotal)
                h.telegram.onForward = {}
                val forwardsAfterPause = h.telegram.forwardedCalls.size
                val pendingAfterPause = h.database.backupOutboxDao().count()
                delay(1000)
                assertEquals(forwardsAfterPause, h.telegram.forwardedCalls.size)
                assertEquals(pendingAfterPause, h.database.backupOutboxDao().count())
                // Resume finishes exactly the 10 missing, no duplicates
                // of the 290 existing copies.
                repo.resumeQueue()
                withTimeout(60_000) {
                    while (!repo.observeBackupDrives().first().single().caughtUp) {
                        delay(50)
                    }
                }
                val forwardedIds = h.telegram.forwardedCalls
                    .flatMap { it.third }
                assertEquals(10, forwardedIds.size)
                assertEquals(
                    (291L..300L).toSet(),
                    forwardedIds.toSet()
                )
            }
        }

    @Test
    fun `all google drive true empty stays caught up and sync queues nothing`() =
        runBlocking {
            SyncHarness().use { h ->
                seedMain(h, 103L, "TeleDrive All Google Drive")
                seedBackup(h, 200L, "TeleDrive All Google Drive Backup 1", 103L)
                val repo = repo(h)
                awaitQueue(repo) { !it.paused }
                val backup = repo.observeBackupDrives().first().single()
                assertEquals(0, backup.mainFiles)
                assertEquals(0, backup.linkedFiles)
                assertTrue(backup.caughtUp)
                assertFalse(backup.notCheckedYet)
                repo.syncNow(200L)
                repo.resumeQueue()
                delay(1000)
                assertEquals(0, h.database.backupOutboxDao().count())
                assertTrue(h.telegram.forwardedCalls.isEmpty())
                assertTrue(repo.observeBackupDrives().first().single().caughtUp)
            }
        }

    @Test
    fun `resume skips needs-attention backups and fingerprint restores done`() =
        runBlocking {
            SyncHarness().use { h ->
                seedMain(h, 100L, "TeleDrive Pranto Drive 1")
                seedBackup(h, 200L, "TeleDrive Pranto Drive 1 Backup 1", 100L)
                seedBackup(
                    h, 201L, "TeleDrive Pranto Drive 1 Backup 2", 100L,
                    needsAttention = true
                )
                seedFiles(h, 100L, 3)
                h.telegram.documents = (1..3).map {
                    doc(100L, it.toLong(), h.caption(manifest("f$it")))
                }
                seedCopies(h, 200L, 3)
                // PENDING link with matching fingerprint + clone (the
                // guardian minor): must restore DONE, never re-forward.
                val repo = repo(h)
                awaitQueue(repo) { !it.paused }
                repo.syncNow(200L)
                withTimeout(30_000) {
                    while (!repo.observeBackupDrives().first()
                            .single { it.chatId == 200L }.caughtUp
                    ) {
                        delay(50)
                    }
                }
                val link = h.database.backupLinkDao().byKey("f1", 200L)!!
                h.database.backupLinkDao().upsert(
                    link.copy(state = BackupLinkEntity.STATE_PENDING)
                )
                h.database.backupOutboxDao().enqueue(
                    BackupOutboxEntity(
                        sourceFileId = "f1",
                        backupChatId = 200L,
                        jobType = BackupOutboxEntity.JOB_CLONE,
                        createdAt = 1
                    )
                )
                // Needs-attention backup has a remembered pending link;
                // Resume must not queue or attempt it.
                h.database.backupLinkDao().upsert(
                    BackupLinkEntity(
                        sourceFileId = "f2",
                        backupChatId = 201L,
                        sourceChatId = 100L,
                        name = "f2.mkv",
                        sizeBytes = 1000,
                        contentHash = "hash-f2",
                        state = BackupLinkEntity.STATE_PENDING,
                        updatedAt = 1
                    )
                )
                val forwardsBefore = h.telegram.forwardedCalls.size
                repo.resumeQueue()
                withTimeout(30_000) {
                    while (
                        h.database.backupLinkDao().byKey("f1", 200L)?.state !=
                        BackupLinkEntity.STATE_DONE ||
                        h.database.backupOutboxDao().count() > 0
                    ) {
                        delay(50)
                    }
                }
                delay(500)
                assertEquals(forwardsBefore, h.telegram.forwardedCalls.size)
                assertEquals(
                    0,
                    h.database.backupOutboxDao().countForBackup(201L)
                )
                assertTrue(
                    h.telegram.fetchCalls.none { it.first == 201L }
                )
                val needsAttention = repo.observeBackupDrives().first()
                    .single { it.chatId == 201L }
                assertTrue(needsAttention.needsAttention)
                assertFalse(needsAttention.caughtUp)
            }
        }

    @Test
    fun `cancel keeps checking progress and stays paused`() = runBlocking {
        SyncHarness().use { h ->
            seedMain(h, 100L, "TeleDrive Pranto Drive 1")
            seedBackup(h, 200L, "TeleDrive Pranto Drive 1 Backup 1", 100L)
            seedFiles(h, 100L, 500)
            seedCopies(h, 200L, 500)
            val repo = repo(h)
            awaitQueue(repo) { !it.paused }
            var fetches = 0
            h.telegram.onFetchChat = { chatId, _ ->
                if (chatId == 200L && ++fetches == 3) {
                    repo.pauseQueue()
                }
            }
            repo.resumeQueue()
            awaitQueue(repo) { it.paused && !it.running }
            val scanBefore = h.database.backupScanStateDao().byId(200L)!!
            assertFalse(scanBefore.complete)
            repo.cancelQueue()
            val state = awaitQueue(repo) { it.paused }
            assertTrue(state.paused)
            assertEquals(0, h.database.backupOutboxDao().count())
            // Checkpoint and links kept; nothing deleted.
            val scanAfter = h.database.backupScanStateDao().byId(200L)!!
            assertEquals(scanBefore.cursorMessageId, scanAfter.cursorMessageId)
            assertEquals(scanBefore.scannedCount, scanAfter.scannedCount)
            assertTrue(h.telegram.deletedMessages.isEmpty())
            assertEquals(500, h.database.fileDao().boundRowsInChat(100L).size)
        }
    }

    @Test
    fun `stored unpaused queue with work waiting starts paused on cold start`() =
        runBlocking {
            SyncHarness().use { h ->
                seedMain(h, 100L, "TeleDrive Pranto Drive 1")
                seedBackup(h, 200L, "TeleDrive Pranto Drive 1 Backup 1", 100L)
                seedFiles(h, 100L, 5)
                // vc252 already healed once, user resumed, then the
                // process died mid-work with jobs still queued.
                h.database.backupQueueStateDao().upsert(
                    BackupQueueStateEntity(
                        paused = false,
                        healedAt = 1,
                        healedVc252At = 2,
                        updatedAt = 3
                    )
                )
                h.database.backupOutboxDao().enqueue(
                    BackupOutboxEntity(
                        sourceFileId = "f1",
                        backupChatId = 200L,
                        jobType = BackupOutboxEntity.JOB_CLONE,
                        createdAt = 1
                    )
                )
                val repo = repo(h)
                val state = awaitQueue(repo) { it.paused }
                assertTrue(state.paused)
                delay(1000)
                assertEquals(1, h.database.backupOutboxDao().count())
                assertTrue(h.telegram.fetchCalls.isEmpty())
                assertTrue(h.telegram.forwardedCalls.isEmpty())
            }
        }

    @Test
    fun `upload complete hook while paused is held pending unchanged no network`() =
        runBlocking {
            SyncHarness().use { h ->
                seedMain(h, 100L, "TeleDrive Pranto Drive 1")
                seedBackup(h, 200L, "TeleDrive Pranto Drive 1 Backup 1", 100L)
                seedBackup(h, 201L, "TeleDrive Pranto Drive 1 Backup 2", 100L)
                seedBackup(h, 202L, "TeleDrive Pranto Drive 1 Backup 3", 100L)
                seedFiles(h, 100L, 1)
                val repo = repo(h)
                awaitQueue(repo) { !it.paused }
                repo.pauseQueue()
                // Upload-completion hook: returns promptly, remembers a
                // held link per backup, queues nothing, calls nothing.
                withTimeout(5_000) { repo.enqueueForFile("f1") }
                assertEquals(0, h.database.backupOutboxDao().count())
                for (backupId in listOf(200L, 201L, 202L)) {
                    assertEquals(
                        BackupLinkEntity.STATE_PENDING,
                        h.database.backupLinkDao().byKey("f1", backupId)?.state
                    )
                }
                delay(500)
                assertEquals(0, h.database.backupOutboxDao().count())
                assertTrue(h.telegram.forwardedCalls.isEmpty())
                assertTrue(h.telegram.fetchCalls.isEmpty())
                assertTrue(repo.observeQueue().first().paused)
            }
        }
}
