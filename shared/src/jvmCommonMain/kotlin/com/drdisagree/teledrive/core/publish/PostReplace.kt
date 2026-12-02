package com.drdisagree.teledrive.core.publish

import com.drdisagree.teledrive.core.common.SafeLog
import com.drdisagree.teledrive.core.telegram.RemoteDocument
import com.drdisagree.teledrive.core.telegram.TelegramClient
import com.drdisagree.teledrive.core.telegram.TelegramDownloadEvent
import com.drdisagree.teledrive.core.telegram.TelegramUploadEvent
import com.drdisagree.teledrive.data.local.dao.FileDao
import com.drdisagree.teledrive.data.local.entity.FileEntity
import com.drdisagree.teledrive.data.remote.telegram.ManifestCodec
import com.drdisagree.teledrive.data.repository.FileManifestPublisher
import com.drdisagree.teledrive.domain.model.BackupState
import java.io.File
import kotlinx.coroutines.CancellationException

/**
 * vc193 replace-post escalation: the last resort for a publish the vc192
 * heal has already proven hopeless as a caption edit.
 *
 * Proven at the Telegram level (2026-12-02 bridge probes, see MEMORY
 * "FINAL PROOF AT THE TELEGRAM LEVEL"): some manifest posts are
 * PERMANENTLY uneditable — EditMessageCaption returns 400
 * MESSAGE_ID_INVALID / "Message can't be edited" forever, from any
 * client, with full admin rights — while a genuinely FRESH upload into
 * the same chat is editable. A by-reference copy of an uneditable post
 * inherits the uneditability, so the replacement must be a real
 * re-upload of the file's bytes, never a copyDocument/forward.
 *
 * The drainer calls this ONLY on the proven pattern: the publish was
 * rejected with a healable 400, the heal verified the row's manifest post
 * present (verified in place, re-pointed, or found by caption search),
 * and the healed retry was still rejected with the same healable 400.
 * Everything else — transient errors, rate limits, timeouts, rows whose
 * posts edit fine, rows with no proven post — never reaches this class.
 *
 * Safety contract (every step ordered, every failure total):
 *  1. The file's bytes are obtained (local copy, or a download of the
 *     old post through the existing download path).
 *  2. The bytes are uploaded as a genuinely NEW post in the SAME chat
 *     (the chat the heal verified), captioned with exactly the manifest
 *     [FileManifestPublisher] would publish for the row today.
 *  3. The new post is read back and verified: its caption must decode
 *     to a manifest whose file id is this row's id.
 *  4. Only then is the row re-pointed at the new post (chat, message,
 *     remote ids) and sealed through the caller's normal publish seal.
 *  5. Only after the re-point is the old post deleted. A failed delete
 *     leaves an orphan that is logged by file name/id and never blocks
 *     the queue.
 * A failure at any step before the re-point leaves the row and the old
 * post exactly as they were; an unverified replacement post is deleted
 * again (it is provably ours — this call just created it) so the channel
 * never accumulates duplicate manifests.
 *
 * Multi-part files are OUT OF SCOPE, deliberately: the manifest rides
 * part 1's post, and that post carries part 1's BYTES (up to
 * [com.drdisagree.teledrive.core.transfer.FileParts.PART_SIZE]), not just
 * a caption. Downloads of a multi-part file resolve every part through
 * its `file_parts` row (TransferExecutor.downloadInParts), never through
 * the file row, so re-pointing only the file row — the only repoint
 * machinery that exists — and then deleting the old post would strand
 * part 1 on a deleted message and destroy the first part of the file.
 * A faithful multi-part replacement would need part 1's stored bytes
 * (a re-seal for encrypted files, or a part-sized download) plus an
 * atomic dual re-point of the file row AND the part-0 `file_parts` row;
 * neither exists today. Multi-part rows are logged by name and left
 * exactly as they were.
 */
sealed interface ReplacePostResult {
    /** Replacement verified, row re-pointed and sealed, old post deleted or orphan-logged. */
    data object Replaced : ReplacePostResult

    /** Multi-part file: escalation not applicable; the row was left untouched. */
    data object SkippedMultiPart : ReplacePostResult

    /** Some step failed before the re-point; the row and the old post are untouched. */
    data object Failed : ReplacePostResult
}

class ManifestPostReplacer(
    private val telegramClient: TelegramClient,
    private val manifestPublisher: FileManifestPublisher,
    private val manifestCodec: ManifestCodec,
    private val fileDao: FileDao
) {

    /**
     * Replaces [entity]'s manifest post in place-value: [entity] must be
     * the HEALED row (its chatId/messageId are the verified home of its
     * manifest). [seal] is the drainer's normal publish seal, invoked
     * with the re-pointed row after the re-point write and before the
     * old post is deleted, so a replaced row ends in exactly the state a
     * successful caption publish would have left it in.
     */
    suspend fun replace(
        entity: FileEntity,
        seal: suspend (FileEntity) -> Unit
    ): ReplacePostResult {
        val chatId = entity.chatId ?: return ReplacePostResult.Failed
        val messageId = entity.messageId ?: return ReplacePostResult.Failed

        val manifest = manifestPublisher.buildManifest(entity)
        if (manifest.isPart) {
            SafeLog.w(
                TAG,
                "Replace-post skipped for '${entity.name}' (${entity.id}): multi-part " +
                    "file (partCount=${manifest.partCount}) — the manifest post carries " +
                    "part 1's bytes and downloads resolve parts through file_parts, so " +
                    "a file-row-only replacement would strand part 1; row left untouched"
            )
            return ReplacePostResult.SkippedMultiPart
        }
        // Exactly the caption FileManifestPublisher.publish would write:
        // same manifest object, same codec, same encryption flag.
        val caption = manifestCodec.encode(manifest, entity.isEncrypted)

        val contentPath = obtainContent(entity, chatId, messageId) ?: run {
            SafeLog.w(
                TAG,
                "Replace-post failed for '${entity.name}' (${entity.id}): no local " +
                    "copy and the download of its post (chat $chatId, message " +
                    "$messageId) produced nothing; row and old post untouched"
            )
            return ReplacePostResult.Failed
        }

        val uploaded = uploadReplacement(entity, chatId, contentPath, caption) ?: run {
            SafeLog.w(
                TAG,
                "Replace-post failed for '${entity.name}' (${entity.id}): the " +
                    "replacement upload into chat $chatId did not complete; row " +
                    "and old post (message $messageId) untouched"
            )
            return ReplacePostResult.Failed
        }

        // Read the new post back and verify BEFORE anything moves: the
        // caption must decode to THIS file's manifest. The upload event
        // alone proves nothing about what Telegram stored.
        val readBack = try {
            telegramClient.getDocument(uploaded.chatId, uploaded.messageId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            SafeLog.w(
                TAG,
                "Replace-post verification read-back threw for '${entity.name}' " +
                    "(${entity.id}) at new message ${uploaded.messageId}",
                e
            )
            null
        }
        val verifiedFileId = readBack?.let { manifestCodec.decode(it.caption)?.fileId }
        if (readBack == null || verifiedFileId != entity.id) {
            SafeLog.w(
                TAG,
                "Replace-post verification failed for '${entity.name}' (${entity.id}): " +
                    "new post ${uploaded.messageId} in chat ${uploaded.chatId} read " +
                    "back as ${verifiedFileId ?: "no decodable manifest"}; deleting " +
                    "the unverified replacement, row and old post (message " +
                    "$messageId) untouched"
            )
            // The replacement is provably ours (this call created it) and
            // it is unverified: never leave a duplicate manifest behind.
            runCatching {
                telegramClient.deleteMessages(uploaded.chatId, listOf(uploaded.messageId))
            }.onFailure {
                SafeLog.w(
                    TAG,
                    "Replace-post cleanup failed for '${entity.name}' (${entity.id}): " +
                        "unverified replacement at chat ${uploaded.chatId}, message " +
                        "${uploaded.messageId} could not be deleted",
                    it
                )
            }
            return ReplacePostResult.Failed
        }

        // Verified: re-point the row at the new post (chat, message and
        // remote ids move together, exactly as an upload completion
        // writes them), then seal it like a successful publish.
        fileDao.setRemoteMapping(
            id = entity.id,
            chatId = uploaded.chatId,
            messageId = uploaded.messageId,
            remoteFileId = uploaded.remoteFileId,
            remoteUniqueId = uploaded.uniqueFileId,
            state = BackupState.BACKED_UP,
            iconFileId = null,
            modifiedAt = 0
        )
        val replaced = entity.copy(
            chatId = uploaded.chatId,
            messageId = uploaded.messageId,
            remoteFileId = uploaded.remoteFileId,
            remoteUniqueId = uploaded.uniqueFileId
        )
        seal(replaced)

        // ONLY NOW may the old post go. If the delete fails the row is
        // already safe on the new post: log the orphan by name/id and
        // let the drain continue — an orphan costs channel space, a
        // blocked queue costs every file behind this one.
        try {
            telegramClient.deleteMessages(chatId, listOf(messageId))
            SafeLog.w(
                TAG,
                "Replace-post succeeded for '${entity.name}' (${entity.id}): old post " +
                    "at chat $chatId, message $messageId replaced by verified new " +
                    "post at message ${uploaded.messageId}; old post deleted"
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            SafeLog.w(
                TAG,
                "Replace-post orphan for '${entity.name}' (${entity.id}): the row now " +
                    "lives on verified new post chat ${uploaded.chatId}, message " +
                    "${uploaded.messageId}, but deleting the old post at chat " +
                    "$chatId, message $messageId failed; orphan left in place, " +
                    "drain continues",
                e
            )
        }
        return ReplacePostResult.Replaced
    }

    /**
     * The bytes the replacement post must carry. An unencrypted file's
     * local copy IS its stored bytes, so it is used directly. An
     * encrypted file's local copy is PLAINTEXT while its post holds the
     * sealed bytes — re-uploading plaintext under a sealed manifest
     * would corrupt the file — so encrypted files, and files with no
     * local copy, are downloaded from the old post through the existing
     * download path: the stored bytes come back byte-identical.
     */
    private suspend fun obtainContent(
        entity: FileEntity,
        chatId: Long,
        messageId: Long
    ): String? {
        if (!entity.isEncrypted) {
            val localPath = entity.localPath
            if (localPath != null && File(localPath).isFile) return localPath
        }
        val remoteFileId = entity.remoteFileId ?: return null
        var downloadedPath: String? = null
        try {
            telegramClient.downloadDocument(
                remoteFileId = remoteFileId,
                chatId = chatId,
                messageId = messageId
            ).collect { event ->
                if (event is TelegramDownloadEvent.Completed) {
                    downloadedPath = event.localPath
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            SafeLog.w(
                TAG,
                "Replace-post download threw for '${entity.name}' (${entity.id})",
                e
            )
            return null
        }
        return downloadedPath
    }

    /**
     * A genuinely fresh upload — never a server-side copy (a copy of an
     * uneditable post inherits the uneditability, proven 2026-12-02).
     * Name/mime mirror the original single-file upload in
     * TransferExecutor: encrypted files travel as `<fileId>.tde` octet
     * streams, plain files under their own name and mime type.
     */
    private suspend fun uploadReplacement(
        entity: FileEntity,
        chatId: Long,
        contentPath: String,
        caption: String
    ): RemoteDocument? {
        var document: RemoteDocument? = null
        try {
            telegramClient.uploadDocument(
                chatId = chatId,
                localPath = contentPath,
                fileName = if (entity.isEncrypted) "${entity.id}.tde" else entity.name,
                mimeType = if (entity.isEncrypted) OCTET_STREAM else entity.mimeType,
                caption = caption,
                thumbnailPath = null
            ).collect { event ->
                if (event is TelegramUploadEvent.Completed) {
                    document = event.document
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            SafeLog.w(
                TAG,
                "Replace-post upload threw for '${entity.name}' (${entity.id})",
                e
            )
            return null
        }
        return document
    }

    private companion object {
        const val TAG = "PublishOutbox"
        const val OCTET_STREAM = "application/octet-stream"
    }
}
