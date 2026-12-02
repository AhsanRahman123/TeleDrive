package com.drdisagree.teledrive.data.repository

import com.drdisagree.teledrive.core.publish.ManifestChatHealer
import com.drdisagree.teledrive.core.publish.ManifestPostReplacer
import com.drdisagree.teledrive.core.publish.PublishOutboxDrainer
import com.drdisagree.teledrive.core.telegram.RemoteDocument
import com.drdisagree.teledrive.core.telegram.TelegramException
import com.drdisagree.teledrive.data.local.entity.FileEntity
import com.drdisagree.teledrive.data.local.entity.FilePartEntity
import com.drdisagree.teledrive.data.local.entity.FolderEntity
import com.drdisagree.teledrive.data.local.entity.StorageChannelEntity
import com.drdisagree.teledrive.domain.model.BackupState
import com.drdisagree.teledrive.domain.model.FileCategory
import java.io.File
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc193 replace-post escalation tests. Every test plants the PROVEN field
 * configuration (bridge probes, 2026-12-02): the row's manifest post is
 * present and verified by the vc192 heal, yet every caption edit — the
 * first attempt and the healed retry alike — is rejected with the
 * healable 400, because the post is permanently uneditable at the
 * Telegram level. The drainer must then replace the post with a genuinely
 * fresh upload, re-point the row, and delete the old post only after the
 * replacement verifies.
 *
 * FakeTelegram models a fresh upload as editable-by-construction: the
 * replacement is born carrying the publisher's caption, so no edit of the
 * new post is ever needed (editedCaptionTargets proves none happens).
 */
class PublishOutboxReplacePostTest {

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
    fun `R1 verified-in-place but uneditable - post replaced from the local copy, row re-pointed, old post deleted after verification`() =
        runBlocking {
            seedChannels()
            val local = tempFileWith("replacement-bytes")
            seedUneditableRow(localPath = local.absolutePath)
            telegram.onEditCaptionInChat = { _, _ ->
                throw TelegramException(400, "Bad Request: MESSAGE_ID_INVALID")
            }

            val outcome = drainer().drainOutcome(isStopped = { false })

            assertTrue(outcome.drained)
            assertEquals(1, outcome.published)
            val row = files.byId(FILE_ID)!!
            assertEquals(CHAT_B, row.chatId)
            assertEquals(
                "row must be re-pointed at the fresh post",
                FIRST_UPLOAD_MESSAGE_ID, row.messageId
            )
            assertEquals("uploaded-$FIRST_UPLOAD_MESSAGE_ID", row.remoteFileId)
            assertEquals("uploaded-unique-$FIRST_UPLOAD_MESSAGE_ID", row.remoteUniqueId)
            assertFalse(row.pendingPublish)
            assertEquals("a replaced publish must not burn a failure attempt", 0, row.publishAttempts)
            assertEquals(
                "the replacement upload carries the file's own bytes under its own name",
                listOf("f.jpg" to "replacement-bytes"),
                telegram.uploads
            )
            assertEquals(
                "the old post is deleted exactly once, after verification",
                listOf(5L),
                telegram.deletedMessages
            )
            assertEquals(
                "no caption edit is ever aimed at the new post: initial attempt + healed retry only",
                listOf(CHAT_B to 5L, CHAT_B to 5L),
                telegram.editedCaptionTargets
            )
            assertEquals(
                "probe order: heal verifies the old post, replacer reads the new post back",
                listOf(CHAT_B to 5L, CHAT_B to FIRST_UPLOAD_MESSAGE_ID),
                telegram.getDocumentCalls
            )
            val stored = telegram.getDocument(CHAT_B, FIRST_UPLOAD_MESSAGE_ID)!!
            assertEquals(FILE_ID, harness.codec.decode(stored.caption)?.fileId)
        }

    @Test
    fun `R2 verified-in-place but uneditable, no local copy - content comes from downloading the old post`() =
        runBlocking {
            seedChannels()
            seedUneditableRow(localPath = null)
            val downloaded = tempFileWith("downloaded-bytes")
            telegram.downloadableFiles["remote-5"] = downloaded
            telegram.onEditCaptionInChat = { _, _ ->
                throw TelegramException(400, "Bad Request: message can't be edited")
            }

            val outcome = drainer().drainOutcome(isStopped = { false })

            assertTrue(outcome.drained)
            assertEquals(1, outcome.published)
            val row = files.byId(FILE_ID)!!
            assertEquals(FIRST_UPLOAD_MESSAGE_ID, row.messageId)
            assertFalse(row.pendingPublish)
            assertEquals(
                "the re-uploaded bytes are the downloaded stored bytes",
                listOf("f.jpg" to "downloaded-bytes"),
                telegram.uploads
            )
            assertEquals(listOf(5L), telegram.deletedMessages)
        }

    @Test
    fun `R3 replacement upload fails - row and old post untouched, failure recorded as before`() =
        runBlocking {
            seedChannels()
            val local = tempFileWith("replacement-bytes")
            seedUneditableRow(localPath = local.absolutePath)
            telegram.failUploads = true
            telegram.onEditCaptionInChat = { _, _ ->
                throw TelegramException(400, "Bad Request: MESSAGE_ID_INVALID")
            }

            val outcome = drainer().drainOutcome(isStopped = { false })

            assertFalse(outcome.drained)
            assertEquals(0, outcome.published)
            val row = files.byId(FILE_ID)!!
            assertEquals("failed replacement must not move the row", CHAT_B, row.chatId)
            assertEquals(5L, row.messageId)
            assertEquals("remote-5", row.remoteFileId)
            assertTrue(row.pendingPublish)
            assertEquals("the failure is recorded exactly like an unhealed rejection", 1, row.publishAttempts)
            assertTrue("no upload completed", telegram.uploads.isEmpty())
            assertTrue("the old post is never deleted on a failed replacement", telegram.deletedMessages.isEmpty())
        }

    @Test
    fun `R4 deleting the old post fails - row stays published on the new post and the drain continues`() =
        runBlocking {
            seedChannels()
            val local = tempFileWith("replacement-bytes")
            seedUneditableRow(localPath = local.absolutePath)
            // A second, healthy row behind the poisoned one.
            files.upsert(
                file("healthy-2").copy(chatId = CHAT_A, messageId = 7, pendingPublish = true)
            )
            telegram.failDeletesWith = TelegramException(400, "Bad Request: MESSAGE_ID_INVALID")
            telegram.onEditCaptionInChat = { _, messageId ->
                if (messageId == 5L) {
                    throw TelegramException(400, "Bad Request: MESSAGE_ID_INVALID")
                }
            }

            val outcome = drainer().drainOutcome(isStopped = { false })

            assertTrue(outcome.drained)
            assertEquals("both rows publish; the orphan never blocks the queue", 2, outcome.published)
            val row = files.byId(FILE_ID)!!
            assertEquals(FIRST_UPLOAD_MESSAGE_ID, row.messageId)
            assertFalse(row.pendingPublish)
            assertEquals(0, row.publishAttempts)
            assertFalse(files.byId("healthy-2")!!.pendingPublish)
            assertTrue(
                "the delete was attempted and failed, so nothing is recorded deleted",
                telegram.deletedMessages.isEmpty()
            )
        }

    @Test
    fun `R5 an editable row never escalates - heal plus retry publishes with no upload and no delete`() =
        runBlocking {
            seedChannels()
            folders.upsert(folder("fld"))
            files.upsert(
                file(FILE_ID).copy(chatId = CHAT_B, messageId = 5, pendingPublish = true)
            )
            telegram.documents = listOf(
                documentIn(CHAT_B, 5, harness.caption(manifest(FILE_ID, "f.jpg")))
            )
            // The vc192 field shape: the edit is refused until the heal's
            // probe has loaded the message, then it lands.
            telegram.onEditCaptionInChat = { chatId, _ ->
                if (chatId == CHAT_B && (CHAT_B to 5L) !in telegram.getDocumentCalls) {
                    throw TelegramException(400, "Bad Request: MESSAGE_ID_INVALID")
                }
            }

            val outcome = drainer().drainOutcome(isStopped = { false })

            assertTrue(outcome.drained)
            assertEquals(1, outcome.published)
            val row = files.byId(FILE_ID)!!
            assertEquals(CHAT_B, row.chatId)
            assertEquals("an editable post keeps its address", 5L, row.messageId)
            assertEquals("remote-5", row.remoteFileId)
            assertFalse(row.pendingPublish)
            assertTrue("no replacement upload for an editable row", telegram.uploads.isEmpty())
            assertTrue(telegram.uploadedDocuments.isEmpty())
            assertTrue("nothing is deleted for an editable row", telegram.deletedMessages.isEmpty())
        }

    /**
     * PLANTED FAILURE for the never-delete-before-verify invariant: the
     * upload completes, but the read-back of the new post decodes to a
     * FOREIGN file id (uploadCaptionTransform corrupts the stored caption
     * only). Verification must fail, so the old post must survive and the
     * row must not move; the only delete allowed is the cleanup of the
     * unverified replacement itself. If the delete-old step ever moves
     * before verification, this test goes red.
     */
    @Test
    fun `R6 planted failure - read-back verifies a foreign manifest, old post is never deleted`() =
        runBlocking {
            seedChannels()
            val local = tempFileWith("replacement-bytes")
            seedUneditableRow(localPath = local.absolutePath)
            telegram.uploadCaptionTransform = {
                harness.caption(manifest("someone-else", "x.jpg"))
            }
            telegram.onEditCaptionInChat = { _, _ ->
                throw TelegramException(400, "Bad Request: MESSAGE_ID_INVALID")
            }

            val outcome = drainer().drainOutcome(isStopped = { false })

            assertFalse(outcome.drained)
            assertEquals(0, outcome.published)
            val row = files.byId(FILE_ID)!!
            assertEquals(CHAT_B, row.chatId)
            assertEquals("unverified replacement never moves the row", 5L, row.messageId)
            assertEquals("remote-5", row.remoteFileId)
            assertTrue(row.pendingPublish)
            assertEquals(1, row.publishAttempts)
            assertFalse(
                "INVARIANT: the old post is never deleted before its replacement verifies",
                5L in telegram.deletedMessages
            )
            assertEquals(
                "the only delete is the cleanup of the unverified replacement itself",
                listOf(FIRST_UPLOAD_MESSAGE_ID),
                telegram.deletedMessages
            )
        }

    @Test
    fun `R7 no proven post, no escalation - heal finds nothing and nothing is uploaded or deleted`() =
        runBlocking {
            seedChannels()
            folders.upsert(folder("fld"))
            files.upsert(
                file(FILE_ID).copy(chatId = CHAT_B, messageId = 5, pendingPublish = true)
            )
            // No documents anywhere: the heal cannot verify a post present.
            telegram.onEditCaptionInChat = { _, _ ->
                throw TelegramException(400, "Bad Request: MESSAGE_ID_INVALID")
            }

            val outcome = drainer().drainOutcome(isStopped = { false })

            assertFalse(outcome.drained)
            val row = files.byId(FILE_ID)!!
            assertEquals(5L, row.messageId)
            assertTrue(row.pendingPublish)
            // vc194 FIX-CI (test harness only): Item 2's widened repair owns
            // exactly this shape now — heal-NotFound, no post at the row's
            // address, no local copy — and dead-letters the row by design
            // (attempts straight to the cap, vc194 reason on the row, counted
            // separately; mirrored by W4 in
            // PublishOutboxEmptyCaptionRepairTest). R7's safety core is
            // unchanged: no upload, no delete, row never re-pointed.
            assertEquals(1, outcome.deadLettered)
            assertEquals(0, outcome.permanentFailures)
            assertEquals(3, row.publishAttempts)
            assertTrue(row.lastPublishError!!.contains("vc194"))
            assertTrue("escalation requires a verified-present post", telegram.uploads.isEmpty())
            assertTrue(telegram.deletedMessages.isEmpty())
        }

    @Test
    fun `R8 multi-part files are scoped out - logged, untouched, no upload, no delete`() =
        runBlocking {
            seedChannels()
            folders.upsert(folder("fld"))
            files.upsert(
                file(FILE_ID).copy(
                    chatId = CHAT_B, messageId = 5, pendingPublish = true, partCount = 2
                )
            )
            database.filePartDao().upsert(
                FilePartEntity(
                    fileId = FILE_ID, partIndex = 0, chatId = CHAT_B, messageId = 5,
                    remoteFileId = "remote-5", remoteUniqueId = "unique-5",
                    plainOffset = 0, plainSize = 10, storedSize = 10, uploadedAt = 1_000
                )
            )
            database.filePartDao().upsert(
                FilePartEntity(
                    fileId = FILE_ID, partIndex = 1, chatId = CHAT_B, messageId = 6,
                    remoteFileId = "remote-6", remoteUniqueId = "unique-6",
                    plainOffset = 10, plainSize = 10, storedSize = 10, uploadedAt = 1_000
                )
            )
            telegram.documents = listOf(
                documentIn(CHAT_B, 5, harness.caption(manifest(FILE_ID, "f.jpg")))
            )
            telegram.onEditCaptionInChat = { _, _ ->
                throw TelegramException(400, "Bad Request: MESSAGE_ID_INVALID")
            }

            val outcome = drainer().drainOutcome(isStopped = { false })

            assertFalse(outcome.drained)
            val row = files.byId(FILE_ID)!!
            assertEquals("multi-part rows are left exactly as they were", CHAT_B, row.chatId)
            assertEquals(5L, row.messageId)
            assertEquals("remote-5", row.remoteFileId)
            assertTrue(row.pendingPublish)
            assertEquals(1, row.publishAttempts)
            assertTrue("no replacement upload for a multi-part file", telegram.uploads.isEmpty())
            assertTrue(
                "part 1's post must survive: deleting it would destroy the file's first part",
                telegram.deletedMessages.isEmpty()
            )
            val parts = database.filePartDao().partsOf(FILE_ID)
            assertEquals(
                "file_parts rows are untouched too",
                listOf(5L, 6L),
                parts.map { it.messageId }
            )
        }

    /** The proven stuck shape: own chat + messageId right, manifest present, edits refused. */
    private suspend fun seedUneditableRow(localPath: String?) {
        folders.upsert(folder("fld"))
        files.upsert(
            file(FILE_ID).copy(
                chatId = CHAT_B,
                messageId = 5,
                pendingPublish = true,
                localPath = localPath
            )
        )
        telegram.documents = listOf(
            documentIn(CHAT_B, 5, harness.caption(manifest(FILE_ID, "f.jpg"))),
            documentIn(CHAT_A, 5, harness.caption(manifest("someone-else", "x.jpg")))
        )
    }

    private fun tempFileWith(content: String): File =
        File.createTempFile("replace-post", ".bin").also {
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

    private fun documentIn(chatId: Long, messageId: Long, caption: String) = RemoteDocument(
        chatId = chatId,
        messageId = messageId,
        remoteFileId = "remote-$chatId-$messageId",
        uniqueFileId = "unique-$chatId-$messageId",
        fileName = "file-$messageId",
        mimeType = "application/octet-stream",
        sizeBytes = 10,
        caption = caption,
        dateSeconds = 100
    )

    private fun file(id: String) = FileEntity(
        id = id,
        folderId = "fld",
        name = "f.jpg",
        sizeBytes = 10,
        mimeType = "image/jpeg",
        category = FileCategory.IMAGE,
        localPath = null,
        contentHash = null,
        chatId = CHAT_A,
        messageId = 5,
        remoteFileId = "remote-5",
        remoteUniqueId = "unique-5",
        backupState = BackupState.BACKED_UP,
        createdAt = 1_000,
        modifiedAt = 1_000,
        addedAt = 1_000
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

    private fun drainer(): PublishOutboxDrainer {
        val publisher = FileManifestPublisher(
            telegram, harness.codec, harness.folderPaths, database.filePartDao()
        )
        return PublishOutboxDrainer(
            fileDao = files,
            folderDao = folders,
            pendingDeleteDao = database.pendingDeleteDao(),
            telegramClient = telegram,
            manifestPublisher = publisher,
            folderStateSynchronizer = harness.folderState,
            tombstoneDao = database.folderTombstoneDao(),
            database = database,
            chatHealer = ManifestChatHealer(
                telegram, harness.codec, files, database.storageChannelDao()
            ),
            postReplacer = ManifestPostReplacer(
                telegram, publisher, harness.codec, files
            )
        )
    }

    private companion object {
        const val FILE_ID = "replace-file-1"
        const val CHAT_A = 111L
        const val CHAT_B = 222L

        /** FakeTelegram assigns uploaded posts message ids from 2_000_000 up. */
        const val FIRST_UPLOAD_MESSAGE_ID = 2_000_000L
    }
}
