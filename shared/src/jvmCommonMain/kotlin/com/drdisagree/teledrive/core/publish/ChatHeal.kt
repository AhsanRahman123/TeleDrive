package com.drdisagree.teledrive.core.publish

import com.drdisagree.teledrive.core.common.SafeLog
import com.drdisagree.teledrive.core.telegram.RemoteDocument
import com.drdisagree.teledrive.core.telegram.TelegramClient
import com.drdisagree.teledrive.data.local.dao.FileDao
import com.drdisagree.teledrive.data.local.dao.StorageChannelDao
import com.drdisagree.teledrive.data.local.entity.FileEntity
import com.drdisagree.teledrive.data.remote.telegram.ManifestCodec

/**
 * vc191 S1: pure decision logic for the caption-publish self-heal.
 *
 * Proven root cause (vc190 field log, 2026-12-02): rows restored from trash
 * carry the right messageId but the WRONG chatId — the file's message lives
 * in another storage channel, so every EditMessageCaption is rejected with
 * 400 MESSAGE_ID_INVALID / "Message can't be edited" and the drain never
 * moves. The heal re-points the row at the chat where the message carrying
 * this file's own manifest actually lives, then the publish is retried.
 *
 * Kept pure (no TDLib, no DAO) so the decision/matching rules are unit
 * tested directly; [ManifestChatHealer] is the thin effectful shell.
 */
object ChatHealDecision {

    /**
     * Only the two proven wrong-address rejections are healable. Any other
     * 400 (CHAT_NOT_FOUND, MESSAGE_NOT_MODIFIED handled earlier, …) is a
     * genuine permanent failure and must not trigger probing.
     */
    fun isHealableFailure(code: Int, message: String): Boolean =
        code == 400 && (
            message.contains("MESSAGE_ID_INVALID", ignoreCase = true) ||
                message.contains("message can't be edited", ignoreCase = true) ||
                message.contains("message cannot be edited", ignoreCase = true)
            )

    /** The chats worth probing: every known storage chat except the row's current one. */
    fun candidateChats(currentChatId: Long, knownChatIds: Collection<Long>): List<Long> =
        knownChatIds.distinct().filter { it != currentChatId }

    /**
     * A probed document is this file's real home only when ALL of these hold:
     * it sits in the probed chat, at the row's own messageId, and its caption
     * decodes to a manifest whose file id is this file's id. A same-numbered
     * message belonging to another file (empty or foreign caption) never
     * matches — that is exactly the collision that created the damage.
     */
    fun matches(
        fileId: String,
        messageId: Long,
        candidateChatId: Long,
        document: RemoteDocument?,
        manifestFileId: String?
    ): Boolean =
        document != null &&
            document.chatId == candidateChatId &&
            document.messageId == messageId &&
            manifestFileId != null &&
            manifestFileId == fileId
}

/**
 * Effectful shell for [ChatHealDecision]: probes the account's other known
 * storage chats for the message carrying this file's manifest, re-points
 * the row when found, and returns the healed entity for a publish retry.
 *
 * Bounds: candidates come only from the local storage-channel registry
 * (never a chat scan), each (file, chat) miss is recorded in the caller's
 * per-drain [missedProbes] set so a drain probes any pair at most once,
 * and the caller attempts the heal at most once per row per drain.
 */
class ManifestChatHealer(
    private val telegramClient: TelegramClient,
    private val manifestCodec: ManifestCodec,
    private val fileDao: FileDao,
    private val storageChannelDao: StorageChannelDao
) {

    /**
     * Returns the entity re-pointed at the chat where its manifest lives,
     * or null when no known chat carries it (row left exactly as it was).
     */
    suspend fun heal(
        entity: FileEntity,
        missedProbes: MutableSet<Pair<String, Long>>
    ): FileEntity? {
        val currentChatId = entity.chatId ?: return null
        val messageId = entity.messageId ?: return null
        val candidates = ChatHealDecision.candidateChats(
            currentChatId,
            storageChannelDao.all().map { it.chatId }
        )
        if (candidates.isEmpty()) {
            SafeLog.d(
                TAG,
                "Heal for ${entity.id}: no other storage chat is known; cannot probe"
            )
            return null
        }
        for (chatId in candidates) {
            if (!missedProbes.add(entity.id to chatId)) {
                SafeLog.d(
                    TAG,
                    "Heal for ${entity.id}: chat $chatId already probed this drain; skipping"
                )
                continue
            }
            val document = runCatching { telegramClient.getDocument(chatId, messageId) }
                .onFailure {
                    SafeLog.w(TAG, "Heal probe of chat $chatId for ${entity.id} failed", it)
                }
                .getOrNull()
            val manifestFileId = document?.let { manifestCodec.decode(it.caption)?.fileId }
            if (ChatHealDecision.matches(entity.id, messageId, chatId, document, manifestFileId)) {
                fileDao.repointChat(entity.id, chatId)
                SafeLog.w(
                    TAG,
                    "Healed ${entity.id}: message $messageId lives in chat $chatId, " +
                        "not $currentChatId; row re-pointed, publish will retry"
                )
                return entity.copy(chatId = chatId)
            }
            SafeLog.d(
                TAG,
                "Heal for ${entity.id}: message $messageId in chat $chatId is not this " +
                    "file's manifest (found ${manifestFileId ?: "none"}); not re-pointing"
            )
        }
        return null
    }

    private companion object {
        const val TAG = "PublishOutbox"
    }
}
