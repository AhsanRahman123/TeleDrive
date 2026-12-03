package com.drdisagree.teledrive.data.repository

import com.drdisagree.teledrive.core.files.Hashing
import com.drdisagree.teledrive.core.crypto.SecureFileDeleter
import com.drdisagree.teledrive.core.publish.ManifestChatHealer
import com.drdisagree.teledrive.core.publish.ManifestPostReplacer
import com.drdisagree.teledrive.core.publish.ParkedPublishActions
import com.drdisagree.teledrive.core.publish.PublishOutboxDrainer
import com.drdisagree.teledrive.core.publish.ReplacePostResult
import com.drdisagree.teledrive.core.telegram.RemoteDocument
import com.drdisagree.teledrive.core.telegram.TelegramException
import com.drdisagree.teledrive.data.local.entity.FileEntity
import com.drdisagree.teledrive.data.local.entity.FolderEntity
import com.drdisagree.teledrive.data.local.entity.StorageChannelEntity
import com.drdisagree.teledrive.domain.model.BackupState
import com.drdisagree.teledrive.domain.model.FileCategory
import com.drdisagree.teledrive.domain.repository.TransferRepository
import com.drdisagree.teledrive.testing.unused
import java.io.File
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc199 durable-park tests. The park keys on failure CLASS, never on a
 * file's name or id: BB1/BB3/BB4 use the proven-terminal shape from
 * reports 73–75 (a post at the row's address whose bytes cannot be
 * obtained on managed, direct or clear-and-retry, with no byte ever
 * moving — the FakeTelegram zero-stall seam the AA suite proved), BB6
 * uses the corridor-judged cap, and BB2/BB5/BB7/BB8 pin the park's
 * contract with Sync now, the banner counts, trash/restore and the
 * per-file user actions.
 */
class PublishOutboxParkTest {

    private val harness = SyncHarness()
    private val database = harness.database
    private val files = database.fileDao()
    private val folders = database.folderDao()
    private val telegram = harness.telegram
    private val tempFiles = mutableListOf<File>()

    @After
    fun tearDown() {
        harness.close()
        tempFiles.forEach { it.delete() }
    }

    @Test
    fun `BB1 terminal produced-nothing shape parks in the first drain - the next drain skips it and finishes`() =
        runBlocking {
            seedChannels()
            seedZeroByteRow()
            rejectAllEdits()

            val progressTotals = mutableListOf<Int>()
            val outcome = withTimeoutOrNull(15_000) {
                drainer().drainOutcome(
                    isStopped = { false },
                    onProgress = { _, total -> progressTotals += total }
                )
            }
            assertNotNull("the drain must finish", outcome)
            val result = outcome!!
            assertFalse(result.drained)
            assertEquals(0, result.published)
            assertEquals(0, result.deadLettered)
            assertEquals(
                mapOf(ManifestPostReplacer.REASON_DOWNLOAD_FAILED to 1),
                result.stopReasons
            )
            // The notification contract (report 76): the drain reported
            // its real total — 1 — so the worker posts "0 of 1" progress
            // for a single-file drain now that the >= 10 gate is gone.
            assertTrue(
                "a single-file drain must report total=1 to onProgress",
                progressTotals.contains(1)
            )
            val row = files.byId(FILE_ID)!!
            assertTrue("the row is parked durably", row.publishParked)
            assertEquals(
                "the failure is recorded exactly as vc198 recorded it",
                1, row.publishAttempts
            )
            assertTrue(row.pendingPublish)
            assertTrue(
                "the park reason is recorded on the row",
                row.lastPublishError!!.contains("vc199: parked")
            )
            assertEquals(listOf(5L), telegram.probeCalls.map { it.second })

            val callsBefore = telegram.downloadCalls.size
            val second = drainer().drainOutcome(isStopped = { false })
            assertTrue("a drain whose only pending row is parked finishes drained", second.drained)
            assertEquals(0, second.published)
            assertEquals(
                "a parked row is never re-attempted by a later drain",
                callsBefore, telegram.downloadCalls.size
            )
            assertTrue(files.byId(FILE_ID)!!.publishParked)
        }

    @Test
    fun `BB2 the bulk attempt reset - Sync now and the drainer fallback - cannot revive a parked row`() =
        runBlocking {
            seedChannels()
            seedZeroByteRow()
            rejectAllEdits()
            drainer().drainOutcome(isStopped = { false })
            assertTrue(files.byId(FILE_ID)!!.publishParked)
            // Drive the parked row to the attempt cap (unpark, one retry
            // drain, re-park at 3): at the cap, ONLY the park predicate
            // can protect it from the bulk reset — the exact plant this
            // test exists to catch.
            assertEquals(1, files.unparkPublish(FILE_ID))
            val retryDrain = withTimeoutOrNull(15_000) {
                drainer().drainOutcome(isStopped = { false })
            }
            assertNotNull("the retry drain must finish", retryDrain)
            val atCap = files.byId(FILE_ID)!!
            assertTrue(atCap.publishParked)
            assertEquals(3, atCap.publishAttempts)

            // A second, capped but UNPARKED row: the bulk reset must keep
            // its exact vc198 behaviour for this row.
            files.upsert(
                file(sizeBytes = 10, contentHash = null, localPath = null)
                    .copy(id = OTHER_ID, publishAttempts = 3)
            )

            // The one call Sync now, Retry failed and the drainer's
            // revival fallback all share.
            files.resetFailedPublishAttempts()

            val parked = files.byId(FILE_ID)!!
            assertTrue("the parked row stays parked", parked.publishParked)
            assertEquals("the parked row's counter is untouched", 3, parked.publishAttempts)
            val capped = files.byId(OTHER_ID)!!
            assertFalse(capped.publishParked)
            assertEquals("the capped unparked row is reset as in vc198", 0, capped.publishAttempts)

            val fetchableIds = files.pendingPublish(10).map { it.id }
            assertEquals(
                "only the reset row is fetchable; the parked row stays excluded",
                listOf(OTHER_ID), fetchableIds
            )
            assertEquals(0, files.unparkPublish("no-such-row"))
        }

    @Test
    fun `BB3 explicit Retry now revives the parked row exactly once - a terminal failure re-parks it in the same drain`() =
        runBlocking {
            seedChannels()
            seedZeroByteRow()
            rejectAllEdits()
            drainer().drainOutcome(isStopped = { false })
            assertTrue(files.byId(FILE_ID)!!.publishParked)

            assertEquals("one parked row is un-parked", 1, files.unparkPublish(FILE_ID))
            val lifted = files.byId(FILE_ID)!!
            assertFalse(lifted.publishParked)
            assertEquals(
                "the retry starts one recorded failure below the cap",
                2, lifted.publishAttempts
            )

            val outcome = withTimeoutOrNull(15_000) {
                drainer().drainOutcome(isStopped = { false })
            }
            assertNotNull("the retry drain must finish", outcome)
            assertFalse(outcome!!.drained)
            val row = files.byId(FILE_ID)!!
            assertTrue("a terminal failure re-parks in the same drain", row.publishParked)
            assertEquals(3, row.publishAttempts)
            assertTrue(row.pendingPublish)
            assertEquals(
                "the retry ran the full corridor exactly once more",
                listOf(
                    "download-managed", "download-direct", "clear", "download-managed",
                    "download-managed", "download-direct", "clear", "download-managed"
                ),
                telegram.downloadClearSequence
            )
            assertEquals(2, telegram.managedDownloadRemovalRequests.size)
        }

    @Test
    fun `BB4 explicit Retry now succeeds once the post serves bytes again - row seals and un-parks`() =
        runBlocking {
            seedChannels()
            seedZeroByteRow()
            rejectAllEdits()
            drainer().drainOutcome(isStopped = { false })
            assertTrue(files.byId(FILE_ID)!!.publishParked)

            // The server-side copy is deliverable again (the fake's
            // healthy-download path serves the planted bytes).
            telegram.stallZeroDownloadsUntilClear = false
            telegram.zeroStallPersistsAfterClear = false
            assertEquals(1, files.unparkPublish(FILE_ID))

            val outcome = drainer().drainOutcome(isStopped = { false })
            assertTrue(outcome.drained)
            assertEquals(1, outcome.published)
            val row = files.byId(FILE_ID)!!
            assertFalse(row.pendingPublish)
            assertFalse("success un-parks the row", row.publishParked)
            assertEquals(0, row.publishAttempts)
            assertEquals(FIRST_UPLOAD_MESSAGE_ID, row.messageId)
            assertEquals(listOf(ROW_NAME to CONTENT), telegram.uploads)
            assertEquals(listOf(5L), telegram.deletedMessages)
        }

    @Test
    fun `BB5 parked-only end state - automatic counts reach zero while the row stays visible as failed`() =
        runBlocking {
            seedChannels()
            seedZeroByteRow()
            rejectAllEdits()
            drainer().drainOutcome(isStopped = { false })

            assertEquals(
                "nothing awaits automatic publishing anymore",
                0, files.pendingPublishCount()
            )
            assertEquals(1, files.parkedPublishCount())
            assertEquals(
                "the parked row still counts in the Home needs-attention surface",
                1, files.failedPublishCount()
            )
            assertEquals(
                "and is listed there by name, never silently hidden",
                listOf(FILE_ID), files.failedPublish().map { it.id }
            )
            val outcome = drainer().drainOutcome(isStopped = { false })
            assertTrue(outcome.drained)
            assertEquals(0, outcome.published)
        }

    @Test
    fun `BB6 corridor-judged failures park at the cap - healer-less permanent failures never park and still revive`() =
        runBlocking {
            seedChannels()
            // X4 shape: the post downloads fine but its length disagrees
            // with the row — a corridor verdict, not produced-nothing.
            val rowSize = CONTENT.length.toLong()
            seedHashlessRow(
                sizeBytes = rowSize,
                rowName = "f.jpg",
                documentFileName = "f.jpg"
            )
            telegram.downloadableFiles["remote-$CHAT_B-5"] = tempFileWith("short")
            rejectAllEdits()

            repeat(2) { drainer().drainOutcome(isStopped = { false }) }
            var row = files.byId(FILE_ID)!!
            assertEquals(2, row.publishAttempts)
            assertFalse("below the cap the row is not parked yet", row.publishParked)

            drainer().drainOutcome(isStopped = { false })
            row = files.byId(FILE_ID)!!
            assertEquals(3, row.publishAttempts)
            assertTrue(
                "the cap reached on a corridor-judged failure parks the row",
                row.publishParked
            )
            val callsBefore = telegram.downloadCalls.size
            val fourth = drainer().drainOutcome(isStopped = { false })
            assertTrue(fourth.drained)
            assertEquals(callsBefore, telegram.downloadCalls.size)

            // Boundary: the same cap reached WITHOUT the corridor (a
            // healer-less drainer, a non-healable permanent error) keeps
            // the exact vc198 behaviour — no park, and the drainer
            // fallback still revives the row inside one drain.
            files.upsert(
                file(sizeBytes = 10, contentHash = sha256("gone-bytes!"), localPath = null)
                    .copy(id = OTHER_ID)
            )
            files.markPendingPublish(listOf(OTHER_ID))
            telegram.onEditCaptionInChat = { _, _ ->
                throw TelegramException(400, "Bad Request: CHAT_NOT_FOUND")
            }
            repeat(3) { drainerWithoutCorridor().drainOutcome(isStopped = { false }) }
            val legacy = files.byId(OTHER_ID)!!
            assertEquals(3, legacy.publishAttempts)
            assertFalse(
                "a healer-less drainer must never park (Note 9's contract)",
                legacy.publishParked
            )
            telegram.onEditCaptionInChat = null
            val revived = drainerWithoutCorridor().drainOutcome(isStopped = { false })
            assertTrue(revived.drained)
            assertFalse(files.byId(OTHER_ID)!!.pendingPublish)
        }

    @Test
    fun `BB7 a parked row that is trashed and restored loses its park and publishes normally`() =
        runBlocking {
            seedChannels()
            seedZeroByteRow()
            rejectAllEdits()
            drainer().drainOutcome(isStopped = { false })
            assertTrue(files.byId(FILE_ID)!!.publishParked)

            trash().moveFilesToTrash(listOf(FILE_ID))
            assertNotNull(files.byId(FILE_ID)!!.trashedAt)
            trash().restoreFiles(listOf(FILE_ID))

            val restored = files.byId(FILE_ID)!!
            assertNull(restored.trashedAt)
            assertTrue(restored.pendingPublish)
            assertFalse(
                "restore is a fresh user decision on the file: the park is lifted",
                restored.publishParked
            )
            assertEquals(0, restored.publishAttempts)

            // Healthy corridor again: the restored row publishes through
            // the normal repair path and seals.
            telegram.stallZeroDownloadsUntilClear = false
            telegram.zeroStallPersistsAfterClear = false
            val outcome = drainer().drainOutcome(isStopped = { false })
            assertTrue(outcome.drained)
            val row = files.byId(FILE_ID)!!
            assertFalse(row.pendingPublish)
            assertFalse(row.publishParked)
            assertEquals(FIRST_UPLOAD_MESSAGE_ID, row.messageId)
        }

    @Test
    fun `BB8 Replace from a local copy re-uploads the verified copy and seals - without one it fails and stays parked`() =
        runBlocking {
            seedChannels()
            val local = tempFileWith(CONTENT)
            seedEmptyCaptionRow(
                sizeBytes = CONTENT.length.toLong(),
                contentHash = sha256(CONTENT),
                localPath = local.absolutePath
            )
            files.parkPublish(FILE_ID, "vc199 test park")

            val actions = ParkedPublishActions(files, replacer())
            val result = actions.replaceFromLocalCopy(FILE_ID)
            assertEquals(ReplacePostResult.Replaced, result)
            val row = files.byId(FILE_ID)!!
            assertEquals(FIRST_UPLOAD_MESSAGE_ID, row.messageId)
            assertFalse(row.pendingPublish)
            assertFalse("a successful replace un-parks by sealing", row.publishParked)
            assertEquals(0, row.publishAttempts)
            assertEquals(listOf("f.jpg" to CONTENT), telegram.uploads)
            assertEquals(
                "the dead post is deleted only after the replacement verifies",
                listOf(5L), telegram.deletedMessages
            )

            // No verified local copy: the action fails, nothing uploads,
            // and the row stays parked for the other actions.
            seedEmptyCaptionRow(
                sizeBytes = CONTENT.length.toLong(),
                contentHash = sha256(CONTENT),
                localPath = null
            )
            files.parkPublish(FILE_ID, "vc199 test park")
            val failed = actions.replaceFromLocalCopy(FILE_ID)
            assertEquals(ReplacePostResult.Failed, failed)
            val stillParked = files.byId(FILE_ID)!!
            assertTrue(stillParked.publishParked)
            assertTrue(stillParked.pendingPublish)
            assertEquals(5L, stillParked.messageId)
            assertEquals("no second upload happened", 1, telegram.uploads.size)

            // Not parked: the action is a no-op, never a publish path
            // for a healthy row.
            files.unparkPublish(FILE_ID)
            assertNull(actions.replaceFromLocalCopy(FILE_ID))
        }

    // ── Seeds & harness (the AA suite's shapes, copied) ─────────────────

    /** The EP26 class: hash-less row, post at its address, zero-byte wedge. */
    private suspend fun seedZeroByteRow() {
        seedHashlessRow(
            sizeBytes = CONTENT.length.toLong(),
            rowName = ROW_NAME,
            documentFileName = ROW_NAME
        )
        telegram.downloadableFiles["remote-$CHAT_B-5"] = tempFileWith(CONTENT)
        telegram.stallZeroDownloadsUntilClear = true
        telegram.zeroStallPersistsAfterClear = true
    }

    private suspend fun seedHashlessRow(
        sizeBytes: Long,
        rowName: String,
        documentFileName: String,
        documentSizeBytes: Long = sizeBytes
    ) {
        folders.upsert(folder("fld"))
        files.upsert(
            file(sizeBytes = sizeBytes, contentHash = null, localPath = null)
                .copy(name = rowName)
        )
        telegram.documents = listOf(
            documentIn(CHAT_B, 5, caption = "", sizeBytes = documentSizeBytes)
                .copy(fileName = documentFileName),
            documentIn(CHAT_A, 5, harness.caption(manifest("someone-else", "x.jpg")))
        )
    }

    private suspend fun seedEmptyCaptionRow(
        sizeBytes: Long,
        contentHash: String?,
        localPath: String?
    ) {
        folders.upsert(folder("fld"))
        files.upsert(
            file(sizeBytes = sizeBytes, contentHash = contentHash, localPath = localPath)
        )
        telegram.documents = listOf(
            documentIn(CHAT_B, 5, caption = "", sizeBytes = sizeBytes),
            documentIn(CHAT_A, 5, harness.caption(manifest("someone-else", "x.jpg")))
        )
    }

    private fun rejectAllEdits() {
        telegram.onEditCaptionInChat = { _, _ ->
            throw TelegramException(400, "Bad Request: message can't be edited")
        }
    }

    private fun sha256(content: String): String =
        Hashing.sha256(content.byteInputStream())!!

    private fun tempFileWith(content: String): File =
        File.createTempFile("park", ".bin").also {
            it.writeText(content)
            tempFiles += it
        }

    private suspend fun seedChannels() {
        val now = 1_000L
        database.storageChannelDao().upsert(
            StorageChannelEntity(chatId = CHAT_A, title = "First", addedAt = now, lastOpenedAt = now)
        )
        database.storageChannelDao().upsert(
            StorageChannelEntity(chatId = CHAT_B, title = "Second", addedAt = now, lastOpenedAt = now)
        )
    }

    private fun documentIn(chatId: Long, messageId: Long, caption: String, sizeBytes: Long = 10) =
        RemoteDocument(
            chatId = chatId,
            messageId = messageId,
            remoteFileId = "remote-$chatId-$messageId",
            uniqueFileId = "unique-$chatId-$messageId",
            fileName = "file-$messageId",
            mimeType = "application/octet-stream",
            sizeBytes = sizeBytes,
            caption = caption,
            dateSeconds = 100
        )

    private fun file(
        sizeBytes: Long,
        contentHash: String?,
        localPath: String?
    ) = FileEntity(
        id = FILE_ID,
        folderId = "fld",
        name = "f.jpg",
        sizeBytes = sizeBytes,
        mimeType = "image/jpeg",
        category = FileCategory.IMAGE,
        localPath = localPath,
        contentHash = contentHash,
        chatId = CHAT_B,
        messageId = 5,
        remoteFileId = "remote-5",
        remoteUniqueId = "unique-5",
        backupState = BackupState.BACKED_UP,
        createdAt = 1_000,
        modifiedAt = 1_000,
        addedAt = 1_000,
        pendingPublish = true
    )

    private fun folder(id: String) = FolderEntity(
        id = id,
        chatId = CHAT_A,
        parentId = null,
        name = id,
        createdAt = 1_000,
        modifiedAt = 1_000,
        changedAt = 1_000
    )

    private fun publisher() = FileManifestPublisher(
        telegram, harness.codec, harness.folderPaths, database.filePartDao()
    )

    private fun replacer() = ManifestPostReplacer(
        telegram, publisher(), harness.codec, files
    ).apply { downloadStallWindowMs = 300 }

    private fun drainer(): PublishOutboxDrainer = PublishOutboxDrainer(
        fileDao = files,
        folderDao = folders,
        pendingDeleteDao = database.pendingDeleteDao(),
        telegramClient = telegram,
        manifestPublisher = publisher(),
        folderStateSynchronizer = harness.folderState,
        tombstoneDao = database.folderTombstoneDao(),
        database = database,
        chatHealer = ManifestChatHealer(
            telegram, harness.codec, files, database.storageChannelDao()
        ),
        postReplacer = replacer()
    )

    /** The Note 1 / Note 9 shape: no heal/repair corridor wired at all. */
    private fun drainerWithoutCorridor(): PublishOutboxDrainer = PublishOutboxDrainer(
        fileDao = files,
        folderDao = folders,
        pendingDeleteDao = database.pendingDeleteDao(),
        telegramClient = telegram,
        manifestPublisher = publisher(),
        folderStateSynchronizer = harness.folderState,
        tombstoneDao = database.folderTombstoneDao(),
        database = database
    )

    private fun trash() = TrashRepositoryImpl(
        storagePaths = harness.storagePaths,
        fileDao = files,
        folderDao = folders,
        backupDao = database.backupDao(),
        thumbnailDao = database.thumbnailDao(),
        telegramClient = telegram,
        secureFileDeleter = SecureFileDeleter(),
        publishScheduler = harness.scheduler,
        pendingDeleteDao = database.pendingDeleteDao(),
        filePartDao = database.filePartDao(),
        activeChannel = harness.activeChannel,
        transferRepository = unused<TransferRepository>(),
        tombstoneDao = database.folderTombstoneDao()
    )

    private companion object {
        const val FILE_ID = "park-file-1"
        const val OTHER_ID = "park-file-2"
        const val CHAT_A = 111L
        const val CHAT_B = 222L
        const val CONTENT = "hashless-bytes"
        const val ROW_NAME = "some-video.mp4"

        /** FakeTelegram assigns uploaded posts message ids from 2_000_000 up. */
        const val FIRST_UPLOAD_MESSAGE_ID = 2_000_000L
    }
}
