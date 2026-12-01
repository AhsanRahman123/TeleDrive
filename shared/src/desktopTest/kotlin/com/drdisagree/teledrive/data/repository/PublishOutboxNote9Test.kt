package com.drdisagree.teledrive.data.repository

import com.drdisagree.teledrive.core.publish.PublishOutboxDrainer
import com.drdisagree.teledrive.core.telegram.TelegramException
import com.drdisagree.teledrive.data.local.entity.FileEntity
import com.drdisagree.teledrive.data.local.entity.FolderEntity
import com.drdisagree.teledrive.domain.model.BackupState
import com.drdisagree.teledrive.domain.model.FileCategory
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc190 Note 9 regression tests (diagnosis D-note9-sync T1–T5): the vc189
 * dead-letter total stall. A shared failure in the permanent band burned one
 * attempt on every row per drain; after 3 drains the fetch returned empty
 * while the banner kept counting all rows, and neither automatic retry nor
 * "Sync now" could revive the queue.
 *
 * T1 is red on vc189 logic by construction: the synthetic 408 (the app's own
 * 45 s TDLib request timeout) sat inside the 400..499 permanent band, so
 * three all-timeout drains dead-lettered every row and the recovery drain
 * published 0 of 129.
 */
class PublishOutboxNote9Test {

    private val harness = SyncHarness()
    private val database = harness.database
    private val files = database.fileDao()
    private val folders = database.folderDao()
    private val telegram = harness.telegram

    @After
    fun tearDown() = harness.close()

    @Test
    fun `T1 shared 408 timeouts never burn attempts and the queue fully publishes after recovery`() =
        runBlocking {
            seedRemoteFiles(129)
            files.markPendingPublish((0 until 129).map { fileId(it) })
            telegram.onEditCaption = {
                throw TelegramException(408, "Telegram did not answer EditMessageCaption")
            }

            // Three drains under a total TDLib stall: the timeout is
            // transient, so no row may gain a publish attempt or dead-letter.
            repeat(3) {
                val outcome = drainer().drainOutcome(isStopped = { false })
                assertFalse(outcome.drained)
                assertEquals(0, outcome.published)
            }
            assertEquals(129, files.pendingPublishCount())
            assertEquals(0, files.failedPublishCount())
            for (index in 0 until 129) {
                assertEquals(
                    "row $index burned an attempt on a timeout",
                    0, files.byId(fileId(index))!!.publishAttempts
                )
            }
            // Still fully fetchable — the vc189 fetch-exclusion trap is gone.
            assertEquals(100, files.pendingPublish(100).size)

            // Telegram recovers: one drain publishes the whole queue.
            telegram.onEditCaption = {}
            val outcome = drainer().drainOutcome(isStopped = { false })

            assertTrue(outcome.drained)
            assertEquals(129, outcome.published)
            assertEquals(0, files.pendingPublishCount())
            assertEquals(129, telegram.editedCaptions.size)
        }

    @Test
    fun `T2 shared true 400 still records failures while it lasts and revives once restored`() =
        runBlocking {
            seedRemoteFiles(129)
            files.markPendingPublish((0 until 129).map { fileId(it) })
            telegram.onEditCaption = {
                throw TelegramException(400, "Bad Request: CHAT_NOT_FOUND")
            }

            // A genuine permanent error keeps vc189 behaviour: one recorded
            // attempt per row per drain, dead-lettered at the cap.
            repeat(3) { drainer().drain(isStopped = { false }) }
            assertEquals(129, files.pendingPublishCount())
            assertEquals(129, files.failedPublishCount())
            assertTrue(files.pendingPublish(100).isEmpty())
            for (index in 0 until 129) {
                val row = files.byId(fileId(index))!!
                assertEquals(3, row.publishAttempts)
                assertTrue(row.lastPublishError!!.contains("CHAT_NOT_FOUND"))
            }

            // The chat is restored. The next drain finds the fetch empty but
            // rows pending, resets the dead-letter once and refetches inside
            // the same drain (fix 2b) — the queue self-heals without the
            // user finding the separate Retry failed button.
            telegram.onEditCaption = {}
            val outcome = drainer().drainOutcome(isStopped = { false })

            assertTrue(outcome.drained)
            assertEquals(0, files.pendingPublishCount())
            assertEquals(129, telegram.editedCaptions.size)
        }

    @Test
    fun `T3 standing rate limit is bounded per file and the drain returns with rows fetchable`() =
        runBlocking {
            seedRemoteFiles(10)
            files.markPendingPublish((0 until 10).map { fileId(it) })
            val editCalls = AtomicInteger(0)
            telegram.onEditCaption = {
                editCalls.incrementAndGet()
                throw TelegramException(429, "Too Many Requests: retry after 1")
            }

            // On the unbounded vc189 loop this drain never returns. With the
            // per-file wait cap it ends as a not-drained, zero-progress run.
            val outcome = drainer().drainOutcome(isStopped = { false })

            assertFalse(outcome.drained)
            assertEquals(0, outcome.published)
            assertEquals(10, files.pendingPublishCount())
            assertEquals(0, files.failedPublishCount())
            // Bounded work: at most (1 initial + 3 waited retries) per file.
            assertTrue(
                "edit calls ${editCalls.get()} exceed the per-file bound",
                editCalls.get() <= 10 * 4
            )
            for (index in 0 until 10) {
                assertEquals(0, files.byId(fileId(index))!!.publishAttempts)
            }
            assertEquals(10, files.pendingPublish(100).size)
        }

    @Test
    fun `T4 a non-Telegram throw from publish is a recorded drain failure, not an escape`() =
        runBlocking {
            seedRemoteFiles(3)
            files.markPendingPublish((0 until 3).map { fileId(it) })
            // The publisher catches only TelegramException; this stands in
            // for a resolver/codec/DAO throw escaping publish() (diagnosis C5).
            telegram.onEditCaption = { throw IllegalStateException("resolver blew up") }

            // vc189: this exception escaped drainOutcome and the worker died
            // as a silent failure. Now the drain returns a failure outcome.
            val outcome = drainer().drainOutcome(isStopped = { false })

            assertFalse(outcome.drained)
            assertEquals(0, outcome.published)
            assertEquals(3, files.pendingPublishCount())
            assertEquals(0, files.failedPublishCount())
            for (index in 0 until 3) {
                assertEquals(0, files.byId(fileId(index))!!.publishAttempts)
            }

            telegram.onEditCaption = {}
            assertTrue(drainer().drain(isStopped = { false }))
            assertEquals(0, files.pendingPublishCount())
        }

    @Test
    fun `T5 a full batch of local-only rows defers in one drain without burning attempts`() =
        runBlocking {
            folders.upsert(folder("fld"))
            files.upsertAll(
                (0 until 129).map {
                    file(it, folderId = "fld").copy(
                        chatId = null, messageId = null, pendingPublish = true
                    )
                }
            )

            val outcome = drainer().drainOutcome(isStopped = { false })

            assertFalse(outcome.drained)
            assertEquals(0, outcome.published)
            assertEquals(129, files.pendingPublishCount())
            assertEquals(0, files.failedPublishCount())
            for (index in 0 until 129) {
                assertEquals(0, files.byId(fileId(index))!!.publishAttempts)
            }
        }

    private suspend fun seedRemoteFiles(count: Int) {
        folders.upsert(folder("fld"))
        files.upsertAll((0 until count).map { file(it, folderId = "fld") })
    }

    private fun fileId(index: Int) = "f%03d".format(index)

    private fun file(index: Int, folderId: String?) = FileEntity(
        id = fileId(index),
        folderId = folderId,
        name = "${fileId(index)}.jpg",
        sizeBytes = 10,
        mimeType = "image/jpeg",
        category = FileCategory.IMAGE,
        localPath = null,
        contentHash = null,
        chatId = TEST_CHAT,
        messageId = index + 1L,
        remoteFileId = "remote-${index + 1}",
        remoteUniqueId = "unique-${index + 1}",
        backupState = BackupState.BACKED_UP,
        createdAt = 1_000,
        modifiedAt = 1_000,
        addedAt = 1_000L + index
    )

    private fun folder(id: String) = FolderEntity(
        id = id,
        chatId = TEST_CHAT,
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
        database = database
    )
}
