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
 * vc191 S1 / vc192 self-heal tests. H1/H3/H5 plant the vc191 shape: a row
 * whose messageId is right but whose chatId points at the FIRST channel
 * while the message carrying its manifest lives in the SECOND; the heal
 * must re-point it and publish in the same drain.
 *
 * H6–H9 plant the PROVEN vc192 field configuration
 * (teledrive-log_9_g347.txt): the stuck rows' chatId was RIGHT — their
 * manifests live in the row's own chat at the row's own messageId — and
 * TDLib refused the edit because the message was not loaded in its local
 * DB. The vc191 heal could never help: it excluded the row's own chat from
 * its candidates, probed only the other channel, found a stranger's
 * manifest at the same number, and correctly refused (0 heals in 2,435
 * attempts, by construction). vc192 probes the own chat first: the probe
 * verifies the pointer AND loads the message, so the publish retry lands.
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
        // vc192: probing is own-chat-first now — the row's own chat (CHAT_A,
        // empty caption) is probed before the other known chat (CHAT_B,
        // foreign manifest). Exactly those two probes, in that order.
        assertEquals(listOf(CHAT_A to 5L, CHAT_B to 5L), telegram.getDocumentCalls)
        // The caption-search fallback also ran, in candidate order, and its
        // text hits (none here decode to this file) changed nothing.
        assertEquals(
            listOf(CHAT_A to FILE_ID, CHAT_B to FILE_ID),
            telegram.captionSearchCalls
        )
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
        telegram.captionSearchCalls.clear()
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
        assertTrue("CHAT_NOT_FOUND is not healable; no searching", telegram.captionSearchCalls.isEmpty())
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

        // vc192: the row's own chat is a candidate too, and it comes FIRST;
        // nothing is excluded, duplicates collapse.
        assertEquals(
            listOf(111L, 222L, 333L),
            ChatHealDecision.candidateChats(111L, listOf(111L, 222L, 333L, 222L))
        )
        assertEquals(listOf(111L), ChatHealDecision.candidateChats(111L, listOf(111L)))
        assertEquals(listOf(111L), ChatHealDecision.candidateChats(111L, emptyList()))
        assertEquals(
            listOf(111L, 222L),
            ChatHealDecision.candidateChats(111L, listOf(222L))
        )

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

        // Search hits match at ANY messageId in the searched chat (that is
        // the point of the fallback), but still only on a decoded own id.
        val searchHit = documentIn(CHAT_B, 9, "caption")
        assertTrue(ChatHealDecision.matchesAt(FILE_ID, CHAT_B, searchHit, FILE_ID))
        assertFalse(ChatHealDecision.matchesAt(FILE_ID, CHAT_B, searchHit, "someone-else"))
        assertFalse(ChatHealDecision.matchesAt(FILE_ID, CHAT_A, searchHit, FILE_ID))
        assertFalse(ChatHealDecision.matchesAt(FILE_ID, CHAT_B, null, FILE_ID))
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

    /**
     * vc192 T1 — THE FIELD CONFIGURATION. Registry holds both chats; the
     * row's chatId (CHAT_B) and messageId (5) are CORRECT: its own manifest
     * sits at (CHAT_B, 5) and a stranger's manifest sits at (CHAT_A, 5).
     * FakeTelegram models TDLib's load-then-edit behaviour: editing
     * (CHAT_B, 5) is refused with MESSAGE_ID_INVALID until the message has
     * been loaded by a getDocument probe, then it succeeds.
     *
     * On vc191 logic this test FAILS: the heal's candidates excluded the
     * row's own chat, so it probed only (CHAT_A, 5), found the stranger's
     * manifest, refused to re-point, and the row burned an attempt.
     */
    @Test
    fun `H6 field config - own chat and messageId were right, the probe loads the message and the retry publishes`() =
        runBlocking {
            seedChannels()
            folders.upsert(folder("fld"))
            files.upsert(
                file(FILE_ID).copy(chatId = CHAT_B, messageId = 5, pendingPublish = true)
            )
            telegram.documents = listOf(
                documentIn(CHAT_B, 5, harness.caption(manifest(FILE_ID, "f.jpg"))),
                documentIn(CHAT_A, 5, harness.caption(manifest("someone-else", "x.jpg")))
            )
            telegram.onEditCaptionInChat = { chatId, _ ->
                if (chatId == CHAT_B && (CHAT_B to 5L) !in telegram.getDocumentCalls) {
                    throw TelegramException(400, "Bad Request: MESSAGE_ID_INVALID")
                }
            }

            val outcome = drainer().drainOutcome(isStopped = { false })

            assertTrue(outcome.drained)
            assertEquals(1, outcome.published)
            val row = files.byId(FILE_ID)!!
            assertEquals(
                "the pointer was right all along; the row must NOT be re-pointed",
                CHAT_B, row.chatId
            )
            assertEquals(5L, row.messageId)
            assertFalse(row.pendingPublish)
            assertEquals("a verified-in-place publish must not burn a failure attempt", 0, row.publishAttempts)
            assertEquals(
                "the probe sequence is exactly the own-chat verification",
                listOf(CHAT_B to 5L),
                telegram.getDocumentCalls
            )
            assertEquals(
                "publish attempted once, refused, then retried once after the probe — same address",
                listOf(CHAT_B to 5L, CHAT_B to 5L),
                telegram.editedCaptionTargets
            )
            assertTrue(
                "verified in place on the first probe; no caption search needed",
                telegram.captionSearchCalls.isEmpty()
            )
        }

    /**
     * vc192 T3 — SEARCH FALLBACK. The row's messageId is ALSO wrong: its
     * manifest lives at (CHAT_B, 9) while the row says (CHAT_B, 5).
     * Same-number probes find an empty caption in CHAT_B and a stranger in
     * CHAT_A; the caption search in the row's own chat finds message 9.
     */
    @Test
    fun `H7 search fallback - manifest at a different messageId is found by caption search and re-pointed`() =
        runBlocking {
            seedChannels()
            folders.upsert(folder("fld"))
            files.upsert(
                file(FILE_ID).copy(chatId = CHAT_B, messageId = 5, pendingPublish = true)
            )
            telegram.documents = listOf(
                documentIn(CHAT_B, 5, ""),
                documentIn(CHAT_A, 5, harness.caption(manifest("someone-else", "x.jpg"))),
                documentIn(CHAT_B, 9, harness.caption(manifest(FILE_ID, "f.jpg")))
            )
            telegram.onEditCaptionInChat = { chatId, messageId ->
                if (chatId == CHAT_B && messageId == 5L) {
                    throw TelegramException(400, "Bad Request: MESSAGE_ID_INVALID")
                }
            }

            val outcome = drainer().drainOutcome(isStopped = { false })

            assertTrue(outcome.drained)
            assertEquals(1, outcome.published)
            val row = files.byId(FILE_ID)!!
            assertEquals(CHAT_B, row.chatId)
            assertEquals("search-heal re-points the messageId too", 9L, row.messageId)
            assertFalse(row.pendingPublish)
            assertEquals(0, row.publishAttempts)
            assertEquals(
                "search stops at the first verified hit: own chat first, CHAT_A never searched",
                listOf(CHAT_B to FILE_ID),
                telegram.captionSearchCalls
            )
            assertEquals(
                listOf(CHAT_B to 5L, CHAT_B to 9L),
                telegram.editedCaptionTargets
            )
        }

    /**
     * vc192 T4 — CANDIDATE SOURCE (upstream #34 shape). The registry knows
     * only CHAT_A; CHAT_B is missing from it. A second, healthy row proves
     * CHAT_B exists by pointing at it, so the file-row candidate source
     * must carry CHAT_B into the poison row's candidate set.
     */
    @Test
    fun `H8 candidate source - a chat missing from the registry still heals via the file-row source`() =
        runBlocking {
            // Registry: CHAT_A only.
            val now = 1_000L
            database.storageChannelDao().upsert(
                StorageChannelEntity(chatId = CHAT_A, title = "First", addedAt = now, lastOpenedAt = now)
            )
            folders.upsert(folder("fld"))
            // The healthy row carrying CHAT_B as first-hand evidence.
            files.upsert(
                file("healthy-1").copy(chatId = CHAT_B, messageId = 7, pendingPublish = false)
            )
            // The poison row, field configuration as in H6.
            files.upsert(
                file(FILE_ID).copy(chatId = CHAT_B, messageId = 5, pendingPublish = true)
            )
            telegram.documents = listOf(
                documentIn(CHAT_B, 5, harness.caption(manifest(FILE_ID, "f.jpg"))),
                documentIn(CHAT_A, 5, harness.caption(manifest("someone-else", "x.jpg")))
            )
            telegram.onEditCaptionInChat = { chatId, _ ->
                if (chatId == CHAT_B && (CHAT_B to 5L) !in telegram.getDocumentCalls) {
                    throw TelegramException(400, "Bad Request: MESSAGE_ID_INVALID")
                }
            }

            val outcome = drainer().drainOutcome(isStopped = { false })

            assertTrue(outcome.drained)
            assertEquals(1, outcome.published)
            assertTrue(
                "CHAT_B must be probed even though the registry lacks it",
                (CHAT_B to 5L) in telegram.getDocumentCalls
            )
            val row = files.byId(FILE_ID)!!
            assertEquals(CHAT_B, row.chatId)
            assertFalse(row.pendingPublish)
            assertEquals(0, row.publishAttempts)
        }

    /**
     * vc192 T5 — SAFETY. Foreign manifests everywhere: same-number probes
     * miss, and the caption search DOES return a text hit in CHAT_B — a
     * foreign manifest whose file NAME mentions this file's id, so the
     * caption text contains the query but decodes to someone else's id.
     * Text alone must never re-point: no re-point, failure recorded.
     */
    @Test
    fun `H9 safety - a foreign caption-search text hit never re-points the row`() = runBlocking {
        seedChannels()
        seedWrongChatRow()
        telegram.documents = listOf(
            documentIn(CHAT_A, 5, ""),
            documentIn(CHAT_B, 5, harness.caption(manifest("someone-else", "x.jpg"))),
            documentIn(CHAT_B, 9, harness.caption(manifest("someone-else", "$FILE_ID.jpg")))
        )
        telegram.onEditCaptionInChat = { _, _ ->
            throw TelegramException(400, "Bad Request: MESSAGE_ID_INVALID")
        }

        val outcome = drainer().drainOutcome(isStopped = { false })

        assertFalse(outcome.drained)
        val row = files.byId(FILE_ID)!!
        assertEquals("no proven home, no re-point", CHAT_A, row.chatId)
        assertEquals("no proven home, no message re-point", 5L, row.messageId)
        assertTrue(row.pendingPublish)
        assertEquals("the unhealed failure is recorded as before", 1, row.publishAttempts)
        assertEquals(
            "the search ran in candidate order and its foreign hit was rejected on decode",
            listOf(CHAT_A to FILE_ID, CHAT_B to FILE_ID),
            telegram.captionSearchCalls
        )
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
