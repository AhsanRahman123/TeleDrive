package com.drdisagree.teledrive.data.repository

import com.drdisagree.teledrive.core.publish.ChatHealDecision
import com.drdisagree.teledrive.core.publish.ManifestChatHealer
import com.drdisagree.teledrive.core.publish.PublishOutboxDrainer
import com.drdisagree.teledrive.core.telegram.RemoteDocument
import com.drdisagree.teledrive.core.telegram.TelegramException
import com.drdisagree.teledrive.data.local.entity.FileEntity
import com.drdisagree.teledrive.data.local.entity.FolderEntity
import com.drdisagree.teledrive.data.local.entity.StorageChannelEntity
import com.drdisagree.teledrive.domain.model.BackupState
import com.drdisagree.teledrive.domain.model.FileCategory
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc191 S1 self-heal tests. The planted failure is the proven vc190 field
 * shape: a row whose messageId is right but whose chatId points at the
 * FIRST channel while the message carrying its manifest lives in the
 * SECOND. On vc190 logic the row burns one attempt per drain and
 * dead-letters; the heal must re-point it and publish in the same drain.
 */
class PublishOutboxHealTest {

    private val harness = SyncHarness()
    private val database = harness.database
    private val files = database.fileDao()
    private val folders = database.folderDao()
    private val telegram = harness.telegram

    @After
    fun tearDown() = harness.close()

    @Test
    fun `H1 planted wrong-chatId row is re-pointed by the heal and publishes in the same drain`() =
        runBlocking {
            seedChannels()
            seedWrongChatRow()
            // The file's manifest lives in CHAT_B at message 5; CHAT_A's
            // message 5 belongs to another file (foreign caption).
            telegram.documents = listOf(
                documentIn(CHAT_B, 5, harness.caption(manifest(FILE_ID, "f.jpg"))),
                documentIn(CHAT_A, 5, harness.caption(manifest("someone-else", "x.jpg")))
            )
            telegram.onEditCaptionInChat = { chatId, _ ->
                if (chatId == CHAT_A) {
                    throw TelegramException(400, "Bad Request: MESSAGE_ID_INVALID")
                }
            }

            val outcome = drainer().drainOutcome(isStopped = { false })

            assertTrue(outcome.drained)
            assertEquals(1, outcome.published)
            val row = files.byId(FILE_ID)!!
            assertEquals("row must be re-pointed at the chat carrying its manifest", CHAT_B, row.chatId)
            assertFalse(row.pendingPublish)
            assertEquals("a healed publish must not burn a failure attempt", 0, row.publishAttempts)
            assertEquals(
                "publish must be retried once, in the healed chat",
                listOf(CHAT_A to 5L, CHAT_B to 5L),
                telegram.editedCaptionTargets
            )
        }

    @Test
    fun `H2 a foreign manifest in the other chat never re-points the row`() = runBlocking {
        seedChannels()
        seedWrongChatRow()
        // CHAT_B's message 5 carries ANOTHER file's manifest; CHAT_A's is empty.
        telegram.documents = listOf(
            documentIn(CHAT_B, 5, harness.caption(manifest("someone-else", "x.jpg"))),
            documentIn(CHAT_A, 5, "")
        )
        telegram.onEditCaptionInChat = { _, _ ->
            throw TelegramException(400, "Bad Request: MESSAGE_ID_INVALID")
        }

        val outcome = drainer().drainOutcome(isStopped = { false })

        assertFalse(outcome.drained)
        val row = files.byId(FILE_ID)!!
        assertEquals("no proven home, no re-point", CHAT_A, row.chatId)
        assertTrue(row.pendingPublish)
        assertEquals("the unhealed failure is recorded as before", 1, row.publishAttempts)
        // Bounded probing: exactly one probe, of the one other known chat.
        assertEquals(listOf(CHAT_B to 5L), telegram.getDocumentCalls)
    }

    @Test
    fun `H3 cant-be-edited wording also heals, other 400s never probe`() = runBlocking {
        seedChannels()
        seedWrongChatRow()
        telegram.documents = listOf(
            documentIn(CHAT_B, 5, harness.caption(manifest(FILE_ID, "f.jpg")))
        )
        telegram.onEditCaptionInChat = { chatId, _ ->
            if (chatId == CHAT_A) {
                throw TelegramException(400, "Bad Request: message can't be edited")
            }
        }
        assertTrue(drainer().drain(isStopped = { false }))
        assertEquals(CHAT_B, files.byId(FILE_ID)!!.chatId)

        // A different permanent 400 must not probe at all.
        telegram.getDocumentCalls.clear()
        telegram.editedCaptionTargets.clear()
        files.upsert(file(FILE_ID).copy(chatId = CHAT_A, messageId = 6, pendingPublish = true))
        telegram.documents = listOf(
            documentIn(CHAT_B, 6, harness.caption(manifest(FILE_ID, "f.jpg")))
        )
        telegram.onEditCaptionInChat = { _, _ ->
            throw TelegramException(400, "Bad Request: CHAT_NOT_FOUND")
        }
        drainer().drain(isStopped = { false })
        assertTrue("CHAT_NOT_FOUND is not healable; no probing", telegram.getDocumentCalls.isEmpty())
        assertEquals(CHAT_A, files.byId(FILE_ID)!!.chatId)
        assertEquals(1, files.byId(FILE_ID)!!.publishAttempts)
    }

    @Test
    fun `H4 decision logic - healable wording, candidates and caption matching`() {
        assertTrue(ChatHealDecision.isHealableFailure(400, "Bad Request: MESSAGE_ID_INVALID"))
        assertTrue(ChatHealDecision.isHealableFailure(400, "Bad Request: message can't be edited"))
        assertFalse(ChatHealDecision.isHealableFailure(400, "Bad Request: CHAT_NOT_FOUND"))
        assertFalse(ChatHealDecision.isHealableFailure(400, "Bad Request: MESSAGE_NOT_MODIFIED"))
        assertFalse(ChatHealDecision.isHealableFailure(403, "MESSAGE_ID_INVALID"))
        assertFalse(ChatHealDecision.isHealableFailure(429, "MESSAGE_ID_INVALID"))

        assertEquals(
            listOf(222L, 333L),
            ChatHealDecision.candidateChats(111L, listOf(111L, 222L, 333L, 222L))
        )
        assertTrue(ChatHealDecision.candidateChats(111L, listOf(111L)).isEmpty())

        val doc = documentIn(CHAT_B, 5, "caption")
        assertTrue(ChatHealDecision.matches(FILE_ID, 5, CHAT_B, doc, FILE_ID))
        assertFalse(ChatHealDecision.matches(FILE_ID, 5, CHAT_B, doc, "someone-else"))
        assertFalse(ChatHealDecision.matches(FILE_ID, 5, CHAT_B, doc, null))
        assertFalse(ChatHealDecision.matches(FILE_ID, 5, CHAT_B, null, FILE_ID))
        assertFalse(
            "same number, wrong chat is not a match",
            ChatHealDecision.matches(FILE_ID, 5, CHAT_A, doc, FILE_ID)
        )
        assertFalse(
            "same chat, wrong message is not a match",
            ChatHealDecision.matches(FILE_ID, 6, CHAT_B, doc, FILE_ID)
        )
    }

    @Test
    fun `H5 restore from trash preserves the file's own chatId`() = runBlocking {
        folders.upsert(folder("fld"))
        files.upsert(
            file(FILE_ID).copy(
                chatId = CHAT_B,
                trashedAt = 5_000,
                preTrashFolderId = "fld",
                folderId = null
            )
        )

        files.restoreAndMarkPendingPublish(listOf(FILE_ID), emptyList(), 6_000)

        val row = files.byId(FILE_ID)!!
        assertEquals("restore must never re-stamp the row with another chat", CHAT_B, row.chatId)
        assertNull(row.trashedAt)
        assertTrue(row.pendingPublish)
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

    private suspend fun seedWrongChatRow() {
        folders.upsert(folder("fld"))
        files.upsert(file(FILE_ID).copy(pendingPublish = true))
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

    private fun drainer() = PublishOutboxDrainer(
        fileDao = files,
        folderDao = folders,
        pendingDeleteDao = database.pendingDeleteDao(),
        telegramClient = telegram,
        manifestPublisher = FileManifestPublisher(
            telegram, harness.codec, harness.folderPaths, database.filePartDao()
        ),
        folderStateSynchronizer = harness.folderState,
        tombstoneDao = database.folderTombstoneDao(),
        database = database,
        chatHealer = ManifestChatHealer(
            telegram, harness.codec, files, database.storageChannelDao()
        )
    )

    private companion object {
        const val FILE_ID = "heal-file-1"
        const val CHAT_A = 111L
        const val CHAT_B = 222L
    }
}
