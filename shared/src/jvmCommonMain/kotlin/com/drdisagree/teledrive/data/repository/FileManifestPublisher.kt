package com.drdisagree.teledrive.data.repository

import com.drdisagree.teledrive.core.common.AppError
import com.drdisagree.teledrive.core.common.AppResult
import com.drdisagree.teledrive.core.telegram.TelegramClient
import com.drdisagree.teledrive.core.telegram.TelegramException
import com.drdisagree.teledrive.core.transfer.FileParts
import com.drdisagree.teledrive.data.local.dao.FilePartDao
import com.drdisagree.teledrive.data.local.entity.FileEntity
import com.drdisagree.teledrive.data.remote.telegram.ExtraFields
import com.drdisagree.teledrive.data.remote.telegram.ManifestCodec
import com.drdisagree.teledrive.data.remote.telegram.RemoteFileManifest

/** Local rows are the fast path; the caption is the durable copy that survives a wipe. */
class FileManifestPublisher(
    private val telegramClient: TelegramClient,
    private val manifestCodec: ManifestCodec,
    private val folderPathResolver: FolderPathResolver,
    private val filePartDao: FilePartDao
) {

    suspend fun publish(entity: FileEntity): AppResult<Unit> {
        // A local-only file has no channel message whose caption could carry
        // its manifest, so there is nothing to publish *yet*. Reporting success
        // here used to seal the row (pending cleared, baseline adopted) while
        // Telegram still held the old caption — a move of such files looked
        // published and never was. The drainer defers these rows instead.
        val chatId = entity.chatId ?: return AppResult.Failure(
            AppError.TelegramError(LOCAL_ONLY_CODE, "File has no channel message yet")
        )
        val messageId = entity.messageId ?: return AppResult.Failure(
            AppError.TelegramError(LOCAL_ONLY_CODE, "File has no channel message yet")
        )
        val manifest = buildManifest(entity)
        return try {
            telegramClient.editCaption(
                chatId,
                messageId,
                manifestCodec.encode(manifest, entity.isEncrypted)
            )
            AppResult.Success(Unit)
        } catch (e: TelegramException) {
            // vc189 Note 1 (H1b): Telegram already holds exactly this caption.
            // That is the desired end state, so it is a success — treating it
            // as a permanent failure poisoned every later drain of the row.
            if (isNotModified(e.code, e.message)) {
                AppResult.Success(Unit)
            } else {
                AppResult.Failure(
                    if (e.isRateLimit) AppError.RateLimited(e.retryAfterSeconds ?: 0)
                    else AppError.TelegramError(e.code, e.message)
                )
            }
        }
    }

    /**
     * vc193 replace-post: the manifest [publish] would send for [entity]
     * right now, including the multi-part first-part wrap. The replace-post
     * escalation uploads a genuinely new post carrying exactly this
     * manifest, so the caption a fresh post is born with and the caption a
     * caption-edit would have written can never drift apart.
     */
    suspend fun buildManifest(entity: FileEntity): RemoteFileManifest {
        val fileManifest = RemoteFileManifest(
            fileId = entity.id,
            name = entity.name,
            folderPath = folderPathResolver.pathOf(entity.folderId ?: entity.preTrashFolderId),
            folderId = entity.folderId ?: entity.preTrashFolderId,
            mimeType = entity.mimeType,
            sizeBytes = entity.sizeBytes,
            contentHash = entity.contentHash,
            hidden = entity.isHidden,
            archived = entity.isArchived,
            favorite = entity.isFavorite,
            trashedAt = entity.trashedAt,
            encrypted = entity.isEncrypted,
            createdAt = entity.createdAt,
            modifiedAt = entity.modifiedAt,
            width = entity.width,
            height = entity.height,
            durationMs = entity.durationMs,
            iconFileId = entity.iconFileId,
            extra = ExtraFields.fromText(entity.manifestExtra)
        )
        val partCount = maxOf(filePartDao.countOf(entity.id), entity.partCount)
        return if (partCount > 1) {
            FileParts.asFirstPart(
                fileManifest, partCount,
                recordedPartSize = filePartDao.partsOf(entity.id)
                    .let { parts ->
                        parts.firstOrNull { it.partIndex > 0 }
                            ?.let { it.plainOffset / it.partIndex }
                            ?: parts.firstOrNull()?.plainSize
                    }
            )
        } else {
            fileManifest
        }
    }

    companion object {
        /** Synthetic code: the file has no channel message to caption-edit yet. */
        const val LOCAL_ONLY_CODE = -1

        /**
         * Only the exact not-modified wording counts (vc189 diagnosis (e)):
         * any other 400-class error stays a real permanent failure.
         */
        fun isNotModified(code: Int, message: String): Boolean =
            code in 400..499 && (
                message.contains("MESSAGE_NOT_MODIFIED", ignoreCase = true) ||
                    message.contains("message is not modified", ignoreCase = true) ||
                    message.contains("message not modified", ignoreCase = true)
                )
    }
}
