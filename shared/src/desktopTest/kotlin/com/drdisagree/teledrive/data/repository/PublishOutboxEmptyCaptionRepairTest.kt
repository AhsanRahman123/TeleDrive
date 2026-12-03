package com.drdisagree.teledrive.data.repository

import com.drdisagree.teledrive.core.common.SafeLog
import com.drdisagree.teledrive.core.files.Hashing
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
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc194 widened replace-post tests — the empty-caption family. Every test
 * plants the field configuration proven from Pranto's vc193 log
 * (teledrive-log_31): the row's publish is rejected with the healable 400
 * ("Message can't be edited"), the vc192 heal finds the manifest NOWHERE
 * (own chat: no decodable manifest at the row's number; other chat: a
 * stranger's manifest at the same number; caption search: nothing), so
 * the vc193 escalation — which requires a heal-proven manifest post —
 * can never fire. These are content posts whose manifest caption never
 * landed (empty captions, 2026-12-02 bridge diagnosis): the file's bytes
 * should still sit at the row's own address.
 *
 * The drainer must then, in order: probe the row's OWN address for a
 * document post; download-verify a found post against the row's size +
 * SHA-256 and only then run the vc193 replace-post path; fall back to a
 * fresh upload from a local copy when no post exists; and dead-letter
 * the row BY NAME, counted separately in the drain summary, when neither
 * source exists.
 */
class PublishOutboxEmptyCaptionRepairTest {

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
    fun `W1 document at the row's own address verified by size and SHA-256 - replaced via the vc193 path`() =
        runBlocking {
            seedChannels()
            val content = "verified-bytes"
            seedEmptyCaptionRow(
                sizeBytes = content.length.toLong(),
                contentHash = sha256(content),
                localPath = null
            )
            // The bytes actually sitting at the row's address, served by
            // the probed post's remote id ("remote-222-5").
            telegram.downloadableFiles["remote-$CHAT_B-5"] = tempFileWith(content)
            rejectAllEdits()

            val outcome = drainer().drainOutcome(isStopped = { false })

            assertTrue(outcome.drained)
            assertEquals(1, outcome.published)
            assertEquals("no dead-letters on the verified path", 0, outcome.deadLettered)
            assertEquals(0, outcome.permanentFailures)
            val row = files.byId(FILE_ID)!!
            assertEquals(CHAT_B, row.chatId)
            assertEquals(
                "row must be re-pointed at the fresh manifested post",
                FIRST_UPLOAD_MESSAGE_ID, row.messageId
            )
            assertEquals("uploaded-$FIRST_UPLOAD_MESSAGE_ID", row.remoteFileId)
            assertFalse(row.pendingPublish)
            assertEquals(0, row.publishAttempts)
            assertEquals(
                "the replacement carries the verified downloaded bytes",
                listOf("f.jpg" to content),
                telegram.uploads
            )
            assertEquals(
                "the old empty-caption post is deleted exactly once, after verification",
                listOf(5L),
                telegram.deletedMessages
            )
            assertEquals(
                "the probe went to the row's OWN address only",
                listOf(CHAT_B to 5L),
                telegram.probeCalls
            )
            assertEquals(
                "no caption edit is ever attempted on the new post, and the widened " +
                    "path adds no edit-attempt loop on the old one: the initial " +
                    "publish attempt is the only edit",
                listOf(CHAT_B to 5L),
                telegram.editedCaptionTargets
            )
            val stored = telegram.getDocument(CHAT_B, FIRST_UPLOAD_MESSAGE_ID)!!
            assertEquals(FILE_ID, harness.codec.decode(stored.caption)?.fileId)
        }

    @Test
    fun `W2 document at the address but SHA-256 mismatch - row and post untouched, failure recorded as before`() =
        runBlocking {
            seedChannels()
            // Same length as the downloaded bytes, so the size gate passes
            // and the SHA-256 check is the one that must refuse.
            val downloadedContent = "verified-bytes"
            val rowsOwnContent = "verified-byteX"
            seedEmptyCaptionRow(
                sizeBytes = downloadedContent.length.toLong(),
                contentHash = sha256(rowsOwnContent),
                localPath = null
            )
            telegram.downloadableFiles["remote-$CHAT_B-5"] = tempFileWith(downloadedContent)
            rejectAllEdits()

            val outcome = drainer().drainOutcome(isStopped = { false })

            assertFalse(outcome.drained)
            assertEquals(0, outcome.published)
            assertEquals(
                "a hash mismatch is a failed repair, NOT a dead-letter",
                0, outcome.deadLettered
            )
            val row = files.byId(FILE_ID)!!
            assertEquals(CHAT_B, row.chatId)
            assertEquals("a mismatched post never moves the row", 5L, row.messageId)
            assertEquals("remote-5", row.remoteFileId)
            assertTrue(row.pendingPublish)
            assertEquals(
                "the failure is recorded exactly like an unhealed rejection",
                1, row.publishAttempts
            )
            assertTrue(
                "unverified bytes are never re-uploaded",
                telegram.uploads.isEmpty()
            )
            assertTrue(
                "the post at the address is never deleted on a failed verification",
                telegram.deletedMessages.isEmpty()
            )
            assertEquals(listOf(CHAT_B to 5L), telegram.probeCalls)
        }

    @Test
    fun `W3 no document at the address but a local copy exists - fresh upload from local, nothing deleted`() =
        runBlocking {
            seedChannels()
            val content = "local-bytes"
            val local = tempFileWith(content)
            seedRowWithNoPostAtAddress(
                sizeBytes = content.length.toLong(),
                contentHash = sha256(content),
                localPath = local.absolutePath
            )
            rejectAllEdits()

            val outcome = drainer().drainOutcome(isStopped = { false })

            assertTrue(outcome.drained)
            assertEquals(1, outcome.published)
            assertEquals(0, outcome.deadLettered)
            val row = files.byId(FILE_ID)!!
            assertEquals(CHAT_B, row.chatId)
            assertEquals(FIRST_UPLOAD_MESSAGE_ID, row.messageId)
            assertFalse(row.pendingPublish)
            assertEquals(0, row.publishAttempts)
            assertEquals(
                "the fresh post carries the local copy's bytes",
                listOf("f.jpg" to content),
                telegram.uploads
            )
            assertTrue(
                "no post existed at the old address, so nothing is deleted",
                telegram.deletedMessages.isEmpty()
            )
            assertEquals(listOf(CHAT_B to 5L), telegram.probeCalls)
            val stored = telegram.getDocument(CHAT_B, FIRST_UPLOAD_MESSAGE_ID)!!
            assertEquals(FILE_ID, harness.codec.decode(stored.caption)?.fileId)
        }

    @Test
    fun `W4 neither a post at the address nor a local copy - row dead-lettered and counted separately`() =
        runBlocking {
            seedChannels()
            seedRowWithNoPostAtAddress(
                sizeBytes = 10,
                contentHash = sha256("gone-bytes!"),
                localPath = null
            )
            rejectAllEdits()

            val outcome = drainer().drainOutcome(isStopped = { false })

            assertFalse(outcome.drained)
            assertEquals(0, outcome.published)
            assertEquals(
                "dead-lettered rows are counted separately in the drain summary",
                1, outcome.deadLettered
            )
            assertEquals(
                "a dead-letter is not a permanent publish failure",
                0, outcome.permanentFailures
            )
            val row = files.byId(FILE_ID)!!
            assertTrue(
                "the row is never silently dropped: it stays pending, " +
                    "visible in the failed-items surface",
                row.pendingPublish
            )
            assertEquals(
                "attempts jump straight to the dead-letter cap so the row " +
                    "is never fetched for automatic publishing again",
                3, row.publishAttempts
            )
            assertNotNull("the dead-letter reason is recorded on the row", row.lastPublishError)
            assertTrue(row.lastPublishError!!.contains("vc194"))
            assertEquals("the row's address is left as it was", 5L, row.messageId)
            assertTrue(telegram.uploads.isEmpty())
            assertTrue(telegram.deletedMessages.isEmpty())
            assertEquals(listOf(CHAT_B to 5L), telegram.probeCalls)
        }

    @Test
    fun `W5 multi-part rows keep the vc193 exclusion - skipped by name, untouched, never probed or dead-lettered`() =
        runBlocking {
            seedChannels()
            val content = "verified-bytes"
            val local = tempFileWith(content)
            folders.upsert(folder("fld"))
            files.upsert(
                file(
                    sizeBytes = content.length.toLong(),
                    contentHash = sha256(content),
                    localPath = local.absolutePath
                ).copy(partCount = 2)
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
            // The empty-caption shape: a post IS at the address, but its
            // caption never landed — the widened path is reached and must
            // still refuse multi-part rows before probing anything.
            telegram.documents = listOf(
                documentIn(CHAT_B, 5, caption = "", sizeBytes = content.length.toLong()),
                documentIn(CHAT_A, 5, harness.caption(manifest("someone-else", "x.jpg")))
            )
            rejectAllEdits()

            val outcome = drainer().drainOutcome(isStopped = { false })

            assertFalse(outcome.drained)
            assertEquals(0, outcome.published)
            assertEquals(
                "multi-part rows are excluded, not dead-lettered",
                0, outcome.deadLettered
            )
            val row = files.byId(FILE_ID)!!
            assertEquals(CHAT_B, row.chatId)
            assertEquals(5L, row.messageId)
            assertEquals("remote-5", row.remoteFileId)
            assertTrue(row.pendingPublish)
            assertEquals(
                "the row takes the normal failure recording, not the dead-letter cap",
                1, row.publishAttempts
            )
            assertTrue(
                "the exclusion fires before any probing",
                telegram.probeCalls.isEmpty()
            )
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

    // ------------------------------------------------------------------
    // vc195: hash-less rows (the field log's 56: the row carries NO
    // SHA-256, so vc194's verification stopped before any download).
    // Verification is by the triple — own address + probed size == row
    // size + probed file name == row name — then the SHA-256 computed
    // from the downloaded bytes heals the row (sealed manifest + row).
    // ------------------------------------------------------------------

    @Test
    fun `X1 hash-less row, post at own address matching size and name - replaced, computed hash sealed and persisted`() =
        runBlocking {
            seedChannels()
            // Real census pair (channel-census-20261203.md row 4): the NAME
            // is the census name verbatim; the census size (139845719) is
            // NOT used — sizes must match the synthetic content in this
            // harness, so the row/post carry the content's small size.
            val censusName = "Take_My_Brother_Away_480P_S01_EP15 (1).mp4"
            val content = "hashless-bytes"
            val computedHash = sha256(content)
            seedHashlessRow(
                sizeBytes = content.length.toLong(),
                rowName = censusName,
                documentFileName = censusName
            )
            telegram.downloadableFiles["remote-$CHAT_B-5"] = tempFileWith(content)
            rejectAllEdits()

            val outcome = drainer().drainOutcome(isStopped = { false })

            assertTrue(outcome.drained)
            assertEquals(1, outcome.published)
            assertEquals(0, outcome.deadLettered)
            assertEquals(0, outcome.permanentFailures)
            assertEquals(
                "a healed row records no verification stop",
                emptyMap<String, Int>(), outcome.stopReasons
            )
            val row = files.byId(FILE_ID)!!
            assertEquals(CHAT_B, row.chatId)
            assertEquals(
                "row must be re-pointed at the fresh manifested post",
                FIRST_UPLOAD_MESSAGE_ID, row.messageId
            )
            assertEquals("uploaded-$FIRST_UPLOAD_MESSAGE_ID", row.remoteFileId)
            assertFalse(row.pendingPublish)
            assertEquals(0, row.publishAttempts)
            assertEquals(
                "the computed SHA-256 is persisted on the row after the repair",
                computedHash, row.contentHash
            )
            assertEquals(
                "the replacement carries the verified downloaded bytes",
                listOf(censusName to content),
                telegram.uploads
            )
            assertEquals(
                "the old empty-caption post is deleted exactly once, after verification",
                listOf(5L),
                telegram.deletedMessages
            )
            assertEquals(
                "the probe went to the row's OWN address only",
                listOf(CHAT_B to 5L),
                telegram.probeCalls
            )
            val stored = telegram.getDocument(CHAT_B, FIRST_UPLOAD_MESSAGE_ID)!!
            val sealedManifest = harness.codec.decode(stored.caption)
            assertNotNull(sealedManifest)
            assertEquals(FILE_ID, sealedManifest!!.fileId)
            assertEquals(
                "the sealed manifest carries the COMPUTED SHA-256 of the downloaded bytes",
                computedHash, sealedManifest.contentHash
            )
        }

    @Test
    fun `X2 hash-less row, post name mismatch - row and post untouched, nothing uploaded or deleted`() =
        runBlocking {
            seedChannels()
            val content = "hashless-bytes"
            seedHashlessRow(
                sizeBytes = content.length.toLong(),
                rowName = "f.jpg",
                documentFileName = "some-other-file.mp4"
            )
            // Even downloadable bytes are planted: a name mismatch must
            // stop before any download is used for a replacement.
            telegram.downloadableFiles["remote-$CHAT_B-5"] = tempFileWith(content)
            rejectAllEdits()

            val outcome = drainer().drainOutcome(isStopped = { false })

            assertFalse(outcome.drained)
            assertEquals(0, outcome.published)
            assertEquals("a name mismatch is a failed repair, NOT a dead-letter", 0, outcome.deadLettered)
            assertEquals(
                mapOf(ManifestPostReplacer.REASON_NAME_MISMATCH to 1),
                outcome.stopReasons
            )
            val row = files.byId(FILE_ID)!!
            assertEquals(CHAT_B, row.chatId)
            assertEquals("a mismatched post never moves the row", 5L, row.messageId)
            assertEquals("remote-5", row.remoteFileId)
            assertTrue(row.pendingPublish)
            assertEquals(null, row.contentHash)
            assertEquals(
                "the failure is recorded exactly like an unhealed rejection",
                1, row.publishAttempts
            )
            assertTrue("unverified bytes are never re-uploaded", telegram.uploads.isEmpty())
            assertTrue(
                "the post at the address is never deleted on a failed verification",
                telegram.deletedMessages.isEmpty()
            )
            assertEquals(listOf(CHAT_B to 5L), telegram.probeCalls)
        }

    @Test
    fun `X3 hash-less row, post size mismatch - row and post untouched`() =
        runBlocking {
            seedChannels()
            val content = "hashless-bytes"
            seedHashlessRow(
                sizeBytes = content.length.toLong(),
                rowName = "f.jpg",
                documentFileName = "f.jpg",
                documentSizeBytes = content.length.toLong() + 5
            )
            telegram.downloadableFiles["remote-$CHAT_B-5"] = tempFileWith(content)
            rejectAllEdits()

            val outcome = drainer().drainOutcome(isStopped = { false })

            assertFalse(outcome.drained)
            assertEquals(0, outcome.published)
            assertEquals(0, outcome.deadLettered)
            assertEquals(
                mapOf(ManifestPostReplacer.REASON_SIZE_MISMATCH to 1),
                outcome.stopReasons
            )
            val row = files.byId(FILE_ID)!!
            assertEquals(CHAT_B, row.chatId)
            assertEquals(5L, row.messageId)
            assertEquals("remote-5", row.remoteFileId)
            assertTrue(row.pendingPublish)
            assertEquals(null, row.contentHash)
            assertEquals(1, row.publishAttempts)
            assertTrue(telegram.uploads.isEmpty())
            assertTrue(telegram.deletedMessages.isEmpty())
            assertEquals(listOf(CHAT_B to 5L), telegram.probeCalls)
        }

    @Test
    fun `X4 hash-less row, name and size match but downloaded length differs - abort before any upload`() =
        runBlocking {
            seedChannels()
            val rowSize = "hashless-bytes".length.toLong()
            seedHashlessRow(
                sizeBytes = rowSize,
                rowName = "f.jpg",
                documentFileName = "f.jpg"
            )
            // The probed post CLAIMS the row's size and name, but the bytes
            // actually served for it are shorter — the length leg of the
            // triple must abort before any upload.
            telegram.downloadableFiles["remote-$CHAT_B-5"] = tempFileWith("short")
            rejectAllEdits()

            val outcome = drainer().drainOutcome(isStopped = { false })

            assertFalse(outcome.drained)
            assertEquals(0, outcome.published)
            assertEquals(0, outcome.deadLettered)
            assertEquals(
                mapOf(ManifestPostReplacer.REASON_DOWNLOADED_LENGTH_MISMATCH to 1),
                outcome.stopReasons
            )
            val row = files.byId(FILE_ID)!!
            assertEquals(CHAT_B, row.chatId)
            assertEquals(5L, row.messageId)
            assertEquals("remote-5", row.remoteFileId)
            assertTrue(row.pendingPublish)
            assertEquals("no hash is healed from unverified bytes", null, row.contentHash)
            assertEquals(1, row.publishAttempts)
            assertTrue("the abort happens before any upload", telegram.uploads.isEmpty())
            assertTrue(telegram.deletedMessages.isEmpty())
            assertEquals(listOf(CHAT_B to 5L), telegram.probeCalls)
        }

    @Test
    fun `X5 drain summary names the true stop reason and never lumps it under the dead-letter text`() =
        runBlocking {
            seedChannels()
            val content = "hashless-bytes"
            seedHashlessRow(
                sizeBytes = content.length.toLong(),
                rowName = "f.jpg",
                documentFileName = "some-other-file.mp4"
            )
            telegram.downloadableFiles["remote-$CHAT_B-5"] = tempFileWith(content)
            rejectAllEdits()

            // Capture the "Drain finished" line through SafeLog's sink seam.
            val finishedLines = mutableListOf<String>()
            val previousVerbose = SafeLog.verbose
            val previousSink = SafeLog.sink
            SafeLog.verbose = true
            SafeLog.sink = com.drdisagree.teledrive.core.common.LogSink { _, _, message, _ ->
                if (message.startsWith("Drain finished")) finishedLines += message
            }
            val outcome = try {
                drainer().drainOutcome(isStopped = { false })
            } finally {
                SafeLog.verbose = previousVerbose
                SafeLog.sink = previousSink
            }

            assertEquals(
                mapOf(ManifestPostReplacer.REASON_NAME_MISMATCH to 1),
                outcome.stopReasons
            )
            assertEquals("exactly one Drain finished line per drain", 1, finishedLines.size)
            val line = finishedLines.single()
            assertTrue(
                "the summary names the true stop reason with its count: $line",
                line.contains("${ManifestPostReplacer.REASON_NAME_MISMATCH}: 1")
            )
            assertTrue(
                "the summary reports the permanent publish failure count: $line",
                line.contains("permanent publish failures: 1")
            )
            assertFalse(
                "the old lump text must not explain a non-dead-letter stop: $line",
                line.contains("no post at the row's address")
            )
            assertFalse(
                "nothing was dead-lettered in this drain, so no dead-letter claim: $line",
                line.contains("dead-lettered")
            )
        }

    // ------------------------------------------------------------------
    // vc196: the EP26 stall (vc195 field log teledrive-log_5_t74c.txt).
    // The managed verification download of the post at the row's address
    // starts and then never emits — no Completed, no throw — so vc195's
    // unbounded collect hung every drain containing the file forever.
    // vc196 bounds each attempt by a stall watchdog (no event within the
    // window = stalled), falls back ONCE to the direct download path on
    // a stall, and gates the whole corridor on the probed post's caption
    // NOT decoding to a manifest.
    // ------------------------------------------------------------------

    @Test
    fun `Y1 vc196 EP26 reproduction - managed verification download stalls, direct fallback completes the repair`() =
        runBlocking {
            seedChannels()
            // The real census name of the vc195 stuck file, verbatim.
            val rowName = "Take_My_Brother_Away_480P_S01_EP26.mp4"
            val content = "hashless-bytes"
            val computedHash = sha256(content)
            seedHashlessRow(
                sizeBytes = content.length.toLong(),
                rowName = rowName,
                documentFileName = rowName
            )
            telegram.downloadableFiles["remote-$CHAT_B-5"] = tempFileWith(content)
            // The EP26 shape: the managed download never emits anything.
            telegram.stallManagedDownloads = true
            rejectAllEdits()

            // The 15 s bound is what turns the vc195 hang (this drain
            // never returned) into a clean failure instead of a stuck test.
            val outcome = withTimeoutOrNull(15_000) {
                drainer().drainOutcome(isStopped = { false })
            }

            assertNotNull(
                "the drain must finish: on vc195 the stalled managed download hung it forever",
                outcome
            )
            val result = outcome!!
            assertTrue(result.drained)
            assertEquals(1, result.published)
            assertEquals(0, result.deadLettered)
            assertEquals(0, result.permanentFailures)
            assertEquals(
                "the fallback repair records no verification stop",
                emptyMap<String, Int>(), result.stopReasons
            )
            val row = files.byId(FILE_ID)!!
            assertEquals(CHAT_B, row.chatId)
            assertEquals(
                "row must be re-pointed at the fresh manifested post",
                FIRST_UPLOAD_MESSAGE_ID, row.messageId
            )
            assertEquals("uploaded-$FIRST_UPLOAD_MESSAGE_ID", row.remoteFileId)
            assertFalse(row.pendingPublish)
            assertEquals(0, row.publishAttempts)
            assertEquals(
                "the computed SHA-256 is persisted on the row after the repair",
                computedHash, row.contentHash
            )
            assertEquals(
                "the replacement carries the verified downloaded bytes",
                listOf(rowName to content),
                telegram.uploads
            )
            assertEquals(
                "the old empty-caption post is deleted exactly once, after verification",
                listOf(5L),
                telegram.deletedMessages
            )
            assertEquals(
                "the probe went to the row's OWN address only",
                listOf(CHAT_B to 5L),
                telegram.probeCalls
            )
            assertEquals(
                "managed attempt first, direct fallback second, nothing else",
                listOf(
                    Triple<String, Long?, Long?>("remote-$CHAT_B-5", CHAT_B, 5L),
                    Triple<String, Long?, Long?>("remote-$CHAT_B-5", null, null)
                ),
                telegram.downloadCalls
            )
            val stored = telegram.getDocument(CHAT_B, FIRST_UPLOAD_MESSAGE_ID)!!
            val sealedManifest = harness.codec.decode(stored.caption)
            assertNotNull(sealedManifest)
            assertEquals(FILE_ID, sealedManifest!!.fileId)
            assertEquals(
                "the sealed manifest carries the COMPUTED SHA-256 of the downloaded bytes",
                computedHash, sealedManifest.contentHash
            )
        }

    @Test
    fun `Y2 vc196 manifest gate - post at the address carries another file's manifest, repair refused before any download`() =
        runBlocking {
            seedChannels()
            val content = "hashless-bytes"
            seedHashlessRow(
                sizeBytes = content.length.toLong(),
                rowName = "f.jpg",
                documentFileName = "f.jpg"
            )
            // Same address, same size AND same name as the row — size and
            // name would both pass, so only the gate may stop this: the
            // post's caption is ANOTHER file's decodable manifest.
            telegram.documents = listOf(
                documentIn(
                    CHAT_B, 5,
                    caption = harness.caption(manifest("someone-else", "x.jpg")),
                    sizeBytes = content.length.toLong()
                ).copy(fileName = "f.jpg"),
                documentIn(CHAT_A, 5, harness.caption(manifest("someone-else", "x.jpg")))
            )
            // Downloadable bytes are planted too: the gate must fire
            // before they are ever touched.
            telegram.downloadableFiles["remote-$CHAT_B-5"] = tempFileWith(content)
            rejectAllEdits()

            val outcome = drainer().drainOutcome(isStopped = { false })

            assertFalse(outcome.drained)
            assertEquals(0, outcome.published)
            assertEquals(
                "a manifest-carrying post is a failed repair, NOT a dead-letter",
                0, outcome.deadLettered
            )
            assertEquals(
                mapOf(ManifestPostReplacer.REASON_POST_CARRIES_MANIFEST to 1),
                outcome.stopReasons
            )
            val row = files.byId(FILE_ID)!!
            assertEquals(CHAT_B, row.chatId)
            assertEquals("a manifest-carrying post never moves the row", 5L, row.messageId)
            assertEquals("remote-5", row.remoteFileId)
            assertEquals("no hash is healed through the gate", null, row.contentHash)
            assertTrue(row.pendingPublish)
            assertEquals(
                "the failure is recorded exactly like an unhealed rejection",
                1, row.publishAttempts
            )
            assertTrue("a manifest-carrying post is never replaced", telegram.uploads.isEmpty())
            assertTrue(
                "the post at the address is never deleted by the gate",
                telegram.deletedMessages.isEmpty()
            )
            assertTrue(
                "the gate fires before any download is attempted",
                telegram.downloadCalls.isEmpty()
            )
            assertEquals(listOf(CHAT_B to 5L), telegram.probeCalls)
        }

    @Test
    fun `Y3 vc196 both download attempts stall - the drain still completes with the download-failed stop reason`() =
        runBlocking {
            seedChannels()
            val rowName = "Take_My_Brother_Away_480P_S01_EP26.mp4"
            val content = "hashless-bytes"
            seedHashlessRow(
                sizeBytes = content.length.toLong(),
                rowName = rowName,
                documentFileName = rowName
            )
            telegram.downloadableFiles["remote-$CHAT_B-5"] = tempFileWith(content)
            // BOTH paths stall: the watchdog must abandon each attempt
            // and the drain must still return with the failure recorded.
            telegram.stallAllDownloads = true
            rejectAllEdits()

            val outcome = withTimeoutOrNull(15_000) {
                drainer().drainOutcome(isStopped = { false })
            }

            assertNotNull(
                "the drain must finish even when both download attempts stall",
                outcome
            )
            val result = outcome!!
            assertFalse(result.drained)
            assertEquals(0, result.published)
            assertEquals(0, result.deadLettered)
            assertEquals(
                mapOf(ManifestPostReplacer.REASON_DOWNLOAD_FAILED to 1),
                result.stopReasons
            )
            val row = files.byId(FILE_ID)!!
            assertEquals(CHAT_B, row.chatId)
            assertEquals("a stalled-out verification never moves the row", 5L, row.messageId)
            assertEquals("remote-5", row.remoteFileId)
            assertEquals("no hash is healed from undownloaded bytes", null, row.contentHash)
            assertTrue("the row stays pending for the next drain", row.pendingPublish)
            assertEquals(
                "the failure is recorded exactly like an unhealed rejection",
                1, row.publishAttempts
            )
            assertTrue(telegram.uploads.isEmpty())
            assertTrue(telegram.deletedMessages.isEmpty())
            assertEquals(
                "both attempts were made and both were abandoned by the watchdog",
                listOf(
                    Triple<String, Long?, Long?>("remote-$CHAT_B-5", CHAT_B, 5L),
                    Triple<String, Long?, Long?>("remote-$CHAT_B-5", null, null)
                ),
                telegram.downloadCalls
            )
            assertEquals(listOf(CHAT_B to 5L), telegram.probeCalls)
        }

    @Test
    fun `Y4 vc196 healthy managed download - exactly one managed call, no direct fallback`() =
        runBlocking {
            seedChannels()
            // X1's shape with no stall flags: the managed download
            // completes instantly, so the direct path must never run.
            val censusName = "Take_My_Brother_Away_480P_S01_EP15 (1).mp4"
            val content = "hashless-bytes"
            seedHashlessRow(
                sizeBytes = content.length.toLong(),
                rowName = censusName,
                documentFileName = censusName
            )
            telegram.downloadableFiles["remote-$CHAT_B-5"] = tempFileWith(content)
            rejectAllEdits()

            val outcome = drainer().drainOutcome(isStopped = { false })

            assertEquals(1, outcome.published)
            assertEquals(
                "one managed call and no direct call on the healthy path",
                listOf(Triple<String, Long?, Long?>("remote-$CHAT_B-5", CHAT_B, 5L)),
                telegram.downloadCalls
            )
        }

    // ------------------------------------------------------------------
    // vc197: the direct-path byte stall (vc196 device log
    // teledrive-log_8_a5ql.txt). vc196's watchdog restarted its window
    // on ANY event; the direct client's 15 s resumer can surface as
    // Progress events with no new bytes, so the direct attempt ran 7+
    // minutes with no outcome at all. vc197 restarts the window ONLY
    // on strictly increasing transferredBytes.
    // ------------------------------------------------------------------

    @Test
    fun `Z1 vc197 direct path emits same-size progress forever - declared stalled, drain finishes with download-failed`() =
        runBlocking {
            seedChannels()
            val rowName = "Take_My_Brother_Away_480P_S01_EP26.mp4"
            val content = "hashless-bytes"
            seedHashlessRow(
                sizeBytes = content.length.toLong(),
                rowName = rowName,
                documentFileName = rowName
            )
            telegram.downloadableFiles["remote-$CHAT_B-5"] = tempFileWith(content)
            // Managed stalls silently (vc196 shape); the direct path
            // then pokes Progress(5, 14) every 20 ms forever — traffic
            // with zero byte progress, the exact device shape.
            telegram.stallManagedDownloads = true
            telegram.pokeDirectDownloadsWithSameSize = true
            rejectAllEdits()

            val outcome = withTimeoutOrNull(15_000) {
                drainer().drainOutcome(isStopped = { false })
            }

            assertNotNull(
                "the drain must finish: on vc196 the same-size progress traffic " +
                    "restarted the stall window forever and the direct attempt never ended",
                outcome
            )
            val result = outcome!!
            assertFalse(result.drained)
            assertEquals(0, result.published)
            assertEquals(0, result.deadLettered)
            assertEquals(
                mapOf(ManifestPostReplacer.REASON_DOWNLOAD_FAILED to 1),
                result.stopReasons
            )
            val row = files.byId(FILE_ID)!!
            assertEquals("a byte-stalled verification never moves the row", 5L, row.messageId)
            assertEquals("remote-5", row.remoteFileId)
            assertEquals(null, row.contentHash)
            assertTrue(row.pendingPublish)
            assertEquals(1, row.publishAttempts)
            assertTrue(telegram.uploads.isEmpty())
            assertTrue(telegram.deletedMessages.isEmpty())
            assertEquals(
                "managed attempt first, direct fallback second, nothing else",
                listOf(
                    Triple<String, Long?, Long?>("remote-$CHAT_B-5", CHAT_B, 5L),
                    Triple<String, Long?, Long?>("remote-$CHAT_B-5", null, null)
                ),
                telegram.downloadCalls
            )
            assertEquals(listOf(CHAT_B to 5L), telegram.probeCalls)
        }

    @Test
    fun `Z2 vc197 direct path slow but moving - increasing progress completes the repair past one window`() =
        runBlocking {
            seedChannels()
            val rowName = "Take_My_Brother_Away_480P_S01_EP26.mp4"
            val content = "hashless-bytes"
            val computedHash = sha256(content)
            seedHashlessRow(
                sizeBytes = content.length.toLong(),
                rowName = rowName,
                documentFileName = rowName
            )
            telegram.downloadableFiles["remote-$CHAT_B-5"] = tempFileWith(content)
            // Managed stalls; direct emits increasing sizes every
            // 150 ms (inside the 300 ms window) for ~900 ms total —
            // longer than one window, so only genuine byte progress
            // can keep this attempt alive to completion.
            telegram.stallManagedDownloads = true
            telegram.slowDirectDownloads = true
            rejectAllEdits()

            val outcome = withTimeoutOrNull(15_000) {
                drainer().drainOutcome(isStopped = { false })
            }

            assertNotNull("the drain must finish", outcome)
            val result = outcome!!
            assertTrue(result.drained)
            assertEquals(1, result.published)
            assertEquals(emptyMap<String, Int>(), result.stopReasons)
            val row = files.byId(FILE_ID)!!
            assertEquals(FIRST_UPLOAD_MESSAGE_ID, row.messageId)
            assertFalse(row.pendingPublish)
            assertEquals(computedHash, row.contentHash)
            assertEquals(listOf(5L), telegram.deletedMessages)
            assertEquals(
                "managed attempt first, direct fallback second, nothing else",
                listOf(
                    Triple<String, Long?, Long?>("remote-$CHAT_B-5", CHAT_B, 5L),
                    Triple<String, Long?, Long?>("remote-$CHAT_B-5", null, null)
                ),
                telegram.downloadCalls
            )
        }

    // ------------------------------------------------------------------
    // vc198: clear-and-retry (report 73 option 1). The vc197 device
    // run proved EP26's post downloads ZERO bytes on BOTH routes —
    // "0 of 143168804 bytes" managed and direct — so the wedge is the
    // file's TDLib download state, which every drain merely
    // re-attaches to. When both attempts stall with the highest size
    // seen exactly 0 on each, the repair clears that one file's local
    // download state ONCE via the existing source-aware
    // removeManagedDownload and retries the managed download ONCE.
    // Any byte progress on either route, or a clear that fails,
    // keeps vc197 behaviour exactly.
    // ------------------------------------------------------------------

    @Test
    fun `AA1 vc198 both routes stall at exactly 0 bytes - clear once, managed retry completes and seals`() =
        runBlocking {
            seedChannels()
            val rowName = "Take_My_Brother_Away_480P_S01_EP26.mp4"
            val content = "hashless-bytes"
            val computedHash = sha256(content)
            seedHashlessRow(
                sizeBytes = content.length.toLong(),
                rowName = rowName,
                documentFileName = rowName
            )
            telegram.downloadableFiles["remote-$CHAT_B-5"] = tempFileWith(content)
            // The vc197 device shape: both routes report 0 bytes and
            // then never move — until the clear, after which a managed
            // download completes normally.
            telegram.stallZeroDownloadsUntilClear = true
            rejectAllEdits()

            val outcome = withTimeoutOrNull(15_000) {
                drainer().drainOutcome(isStopped = { false })
            }

            assertNotNull("the drain must finish", outcome)
            val result = outcome!!
            assertTrue(result.drained)
            assertEquals(1, result.published)
            assertEquals(0, result.deadLettered)
            assertEquals(0, result.permanentFailures)
            assertEquals(
                "the clear-and-retry repair records no verification stop",
                emptyMap<String, Int>(), result.stopReasons
            )
            val row = files.byId(FILE_ID)!!
            assertEquals(CHAT_B, row.chatId)
            assertEquals(
                "row must be re-pointed at the fresh manifested post",
                FIRST_UPLOAD_MESSAGE_ID, row.messageId
            )
            assertEquals("uploaded-$FIRST_UPLOAD_MESSAGE_ID", row.remoteFileId)
            assertFalse(row.pendingPublish)
            assertEquals(0, row.publishAttempts)
            assertEquals(
                "the computed SHA-256 is persisted on the row after the repair",
                computedHash, row.contentHash
            )
            assertEquals(
                "the replacement carries the verified downloaded bytes",
                listOf(rowName to content),
                telegram.uploads
            )
            assertEquals(
                "the old empty-caption post is deleted exactly once, after verification",
                listOf(5L),
                telegram.deletedMessages
            )
            assertEquals(
                "the probe went to the row's OWN address only",
                listOf(CHAT_B to 5L),
                telegram.probeCalls
            )
            assertEquals(
                "the clear fired exactly once, for the probed post's remote id only",
                listOf("remote-$CHAT_B-5"),
                telegram.managedDownloadRemovalRequests
            )
            assertEquals(
                "managed attempt, direct attempt, the clear, then ONE managed retry",
                listOf(
                    Triple<String, Long?, Long?>("remote-$CHAT_B-5", CHAT_B, 5L),
                    Triple<String, Long?, Long?>("remote-$CHAT_B-5", null, null),
                    Triple<String, Long?, Long?>("remote-$CHAT_B-5", CHAT_B, 5L)
                ),
                telegram.downloadCalls
            )
            assertEquals(
                "the clear is recorded between the direct attempt and the retry",
                listOf("download-managed", "download-direct", "clear", "download-managed"),
                telegram.downloadClearSequence
            )
            val stored = telegram.getDocument(CHAT_B, FIRST_UPLOAD_MESSAGE_ID)!!
            val sealedManifest = harness.codec.decode(stored.caption)
            assertNotNull(sealedManifest)
            assertEquals(FILE_ID, sealedManifest!!.fileId)
            assertEquals(
                "the sealed manifest carries the COMPUTED SHA-256 of the downloaded bytes",
                computedHash, sealedManifest.contentHash
            )
        }

    @Test
    fun `AA2 vc198 direct route made byte progress before stalling - no clear, no retry`() =
        runBlocking {
            seedChannels()
            val rowName = "Take_My_Brother_Away_480P_S01_EP26.mp4"
            val content = "hashless-bytes"
            seedHashlessRow(
                sizeBytes = content.length.toLong(),
                rowName = rowName,
                documentFileName = rowName
            )
            telegram.downloadableFiles["remote-$CHAT_B-5"] = tempFileWith(content)
            // Managed stalls silently; the direct path reports 5 of 14
            // bytes forever (the Z1 poke shape). Those 5 bytes are a
            // real partial copy: the gate must NOT clear it away.
            telegram.stallManagedDownloads = true
            telegram.pokeDirectDownloadsWithSameSize = true
            rejectAllEdits()

            val outcome = withTimeoutOrNull(15_000) {
                drainer().drainOutcome(isStopped = { false })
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
            val row = files.byId(FILE_ID)!!
            assertEquals("a byte-progressed verification never moves the row", 5L, row.messageId)
            assertEquals("remote-5", row.remoteFileId)
            assertEquals(null, row.contentHash)
            assertTrue(row.pendingPublish)
            assertEquals(1, row.publishAttempts)
            assertTrue(telegram.uploads.isEmpty())
            assertTrue(telegram.deletedMessages.isEmpty())
            assertTrue(
                "byte progress on either route forbids the clear entirely",
                telegram.managedDownloadRemovalRequests.isEmpty()
            )
            assertEquals(
                "managed attempt and direct attempt only — no retry was earned",
                listOf(
                    Triple<String, Long?, Long?>("remote-$CHAT_B-5", CHAT_B, 5L),
                    Triple<String, Long?, Long?>("remote-$CHAT_B-5", null, null)
                ),
                telegram.downloadCalls
            )
            assertEquals(
                listOf("download-managed", "download-direct"),
                telegram.downloadClearSequence
            )
            assertEquals(listOf(CHAT_B to 5L), telegram.probeCalls)
        }

    @Test
    fun `AA3 vc198 the clear itself fails - existing produced-nothing outcome, no retry, no crash`() =
        runBlocking {
            seedChannels()
            val rowName = "Take_My_Brother_Away_480P_S01_EP26.mp4"
            val content = "hashless-bytes"
            seedHashlessRow(
                sizeBytes = content.length.toLong(),
                rowName = rowName,
                documentFileName = rowName
            )
            telegram.downloadableFiles["remote-$CHAT_B-5"] = tempFileWith(content)
            // Both routes wedge at 0 bytes, so the gate fires — but
            // the clear throws (the fake's simulated TDLib eviction
            // failure). The repair must fall back to exactly the
            // vc197 ProducedNothing outcome, not a new failure mode.
            telegram.stallZeroDownloadsUntilClear = true
            telegram.failManagedDownloadRemoval = true
            rejectAllEdits()

            val outcome = withTimeoutOrNull(15_000) {
                drainer().drainOutcome(isStopped = { false })
            }

            assertNotNull("the drain must finish even when the clear fails", outcome)
            val result = outcome!!
            assertFalse(result.drained)
            assertEquals(0, result.published)
            assertEquals(0, result.deadLettered)
            assertEquals(
                mapOf(ManifestPostReplacer.REASON_DOWNLOAD_FAILED to 1),
                result.stopReasons
            )
            val row = files.byId(FILE_ID)!!
            assertEquals(5L, row.messageId)
            assertEquals("remote-5", row.remoteFileId)
            assertEquals(null, row.contentHash)
            assertTrue(row.pendingPublish)
            assertEquals(
                "the failure is recorded exactly like an unhealed rejection",
                1, row.publishAttempts
            )
            assertTrue(telegram.uploads.isEmpty())
            assertTrue(telegram.deletedMessages.isEmpty())
            assertEquals(
                "the clear was attempted exactly once",
                listOf("remote-$CHAT_B-5"),
                telegram.managedDownloadRemovalRequests
            )
            assertEquals(
                "a failed clear earns NO retry download",
                listOf(
                    Triple<String, Long?, Long?>("remote-$CHAT_B-5", CHAT_B, 5L),
                    Triple<String, Long?, Long?>("remote-$CHAT_B-5", null, null)
                ),
                telegram.downloadCalls
            )
            assertEquals(
                listOf("download-managed", "download-direct", "clear"),
                telegram.downloadClearSequence
            )
            assertEquals(listOf(CHAT_B to 5L), telegram.probeCalls)
        }

    @Test
    fun `AA4 vc198 retry also stalls at 0 bytes - produced-nothing outcome, clear still exactly once`() =
        runBlocking {
            seedChannels()
            val rowName = "Take_My_Brother_Away_480P_S01_EP26.mp4"
            val content = "hashless-bytes"
            seedHashlessRow(
                sizeBytes = content.length.toLong(),
                rowName = rowName,
                documentFileName = rowName
            )
            telegram.downloadableFiles["remote-$CHAT_B-5"] = tempFileWith(content)
            // The refutation shape: the clear succeeds but the wedge
            // is below the entry — the managed retry reports 0 bytes
            // and stalls again. The repair must end in the existing
            // ProducedNothing outcome and must NOT clear a second time.
            telegram.stallZeroDownloadsUntilClear = true
            telegram.zeroStallPersistsAfterClear = true
            rejectAllEdits()

            val outcome = withTimeoutOrNull(15_000) {
                drainer().drainOutcome(isStopped = { false })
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
            val row = files.byId(FILE_ID)!!
            assertEquals(5L, row.messageId)
            assertEquals("remote-5", row.remoteFileId)
            assertEquals(null, row.contentHash)
            assertTrue(row.pendingPublish)
            assertEquals(1, row.publishAttempts)
            assertTrue(telegram.uploads.isEmpty())
            assertTrue(telegram.deletedMessages.isEmpty())
            assertEquals(
                "the clear fired exactly once — no clear loop",
                listOf("remote-$CHAT_B-5"),
                telegram.managedDownloadRemovalRequests
            )
            assertEquals(
                "managed attempt, direct attempt, and exactly ONE managed retry",
                listOf(
                    Triple<String, Long?, Long?>("remote-$CHAT_B-5", CHAT_B, 5L),
                    Triple<String, Long?, Long?>("remote-$CHAT_B-5", null, null),
                    Triple<String, Long?, Long?>("remote-$CHAT_B-5", CHAT_B, 5L)
                ),
                telegram.downloadCalls
            )
            assertEquals(
                listOf("download-managed", "download-direct", "clear", "download-managed"),
                telegram.downloadClearSequence
            )
            assertEquals(listOf(CHAT_B to 5L), telegram.probeCalls)
        }

    /**
     * vc195 hash-less shape: like [seedEmptyCaptionRow], but the row
     * carries NO content hash, and the document at the row's address
     * carries [documentFileName] as its file-name attribute (the triple's
     * name leg reads the probed document's name, not the caption).
     */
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

    /**
     * The proven empty-caption shape: the row points at (CHAT_B, 5), a post
     * IS there but its caption is empty (the manifest never landed), the
     * other chat holds a stranger's manifest at the same number, and every
     * caption edit is rejected — the heal ends NotFound.
     */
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

    /** Same heal outcome, but nothing at all sits at the row's address. */
    private suspend fun seedRowWithNoPostAtAddress(
        sizeBytes: Long,
        contentHash: String?,
        localPath: String?
    ) {
        folders.upsert(folder("fld"))
        files.upsert(
            file(sizeBytes = sizeBytes, contentHash = contentHash, localPath = localPath)
        )
        telegram.documents = listOf(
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
        File.createTempFile("empty-caption", ".bin").also {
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
            ).apply {
                // vc196: shrink the verification-download stall window so
                // the Y stall tests run in milliseconds; inert for the
                // instantly-completing fake downloads in the W/X tests.
                downloadStallWindowMs = 300
            }
        )
    }

    private companion object {
        const val FILE_ID = "empty-caption-file-1"
        const val CHAT_A = 111L
        const val CHAT_B = 222L

        /** FakeTelegram assigns uploaded posts message ids from 2_000_000 up. */
        const val FIRST_UPLOAD_MESSAGE_ID = 2_000_000L
    }
}
