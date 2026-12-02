package com.drdisagree.teledrive.core.publish

import com.drdisagree.teledrive.core.common.SafeLog
import com.drdisagree.teledrive.core.telegram.RemoteDocument
import com.drdisagree.teledrive.core.telegram.TelegramClient
import com.drdisagree.teledrive.data.local.dao.FileDao
import com.drdisagree.teledrive.data.local.dao.StorageChannelDao
import com.drdisagree.teledrive.data.local.entity.FileEntity
import com.drdisagree.teledrive.data.remote.telegram.ManifestCodec
import java.util.Collections
import java.util.WeakHashMap

/**
 * vc191 S1 / vc192: pure decision logic for the caption-publish self-heal.
 *
 * vc191 root cause (vc190 field log, 2026-12-02): rows restored from trash
 * carry the right messageId but the WRONG chatId — the file's message lives
 * in another storage channel, so every EditMessageCaption is rejected with
 * 400 MESSAGE_ID_INVALID / "Message can't be edited" and the drain never
 * moves. The vc191 heal re-pointed the row at the chat where the message
 * carrying this file's own manifest actually lives.
 *
 * vc192 correction (vc191 field log teledrive-log_9_g347.txt): the stuck
 * rows' chatId was RIGHT all along — the heal's candidate set excluded the
 * row's own chat by construction, so it only ever probed the OTHER channel,
 * found a stranger's manifest at the same number, and correctly refused to
 * re-point (0 heals in 2,435 attempts). The real TDLib refusal at the
 * correct address is consistent with the message not being loaded in
 * TDLib's local DB: EditMessageCaption does not fetch from the server,
 * GetMessage does. So vc192 probes the row's OWN chat first — a verified
 * own-chat probe both proves the pointer was right and loads the message,
 * after which the publish retry can succeed — and only then the other
 * chats. A caption-search fallback covers rows whose messageId is wrong
 * too. The pair (chat, message) is what is suspect, never the chat alone.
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

    /**
     * The chats worth probing, in probe order: the row's OWN chat first (the
     * vc192 field rows live there; probing it also loads the message into
     * TDLib's local DB), then every other known chat, deduped. Nothing is
     * excluded — the (chat, message) pair is suspect, not the chat.
     */
    fun candidateChats(currentChatId: Long, knownChatIds: Collection<Long>): List<Long> =
        (listOf(currentChatId) + knownChatIds).distinct()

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

    /**
     * A caption-search hit is this file's manifest when it sits in the
     * searched chat and its caption decodes to this file's id — at ANY
     * messageId (the search exists for rows whose messageId is wrong too).
     */
    fun matchesAt(
        fileId: String,
        candidateChatId: Long,
        document: RemoteDocument?,
        manifestFileId: String?
    ): Boolean =
        document != null &&
            document.chatId == candidateChatId &&
            manifestFileId != null &&
            manifestFileId == fileId
}

/**
 * vc192: what one heal attempt proved. The drainer retries the publish once
 * for every non-[NotFound] outcome — against the ORIGINAL entity for
 * [VerifiedInPlace] (no re-point; the probe loaded the message into TDLib's
 * local DB), against the re-pointed entity for the other two.
 */
sealed interface HealResult {
    /** The row's own chat at its own messageId carries its manifest: pointer was right. */
    data class VerifiedInPlace(val entity: FileEntity) : HealResult

    /** Another chat at the same messageId carries the manifest; row re-pointed (chat only). */
    data class Repointed(val entity: FileEntity) : HealResult

    /** Caption search found the manifest at a different messageId; row re-pointed (chat + message). */
    data class RepointedBySearch(val entity: FileEntity) : HealResult

    /** No candidate chat carries the manifest; the row is left exactly as it was. */
    data object NotFound : HealResult
}

/**
 * Effectful shell for [ChatHealDecision]: probes the candidate chats for
 * the message carrying this file's manifest — the row's own chat first,
 * then the others — falls back to a caption search when no same-number
 * probe matches, re-points the row when a home is proven, and reports the
 * outcome for a publish retry.
 *
 * Bounds: candidates come only from the local storage-channel registry
 * plus the chatIds local file rows already point at (never a chat scan),
 * each (file, other-chat) miss is recorded in the caller's per-drain
 * [missedProbes] set so a drain probes any such pair at most once (the
 * own-chat probe is never cached: verifying it is what loads the message,
 * and it must stay available to every row), and the caller attempts the
 * heal at most once per row per drain.
 */
class ManifestChatHealer(
    private val telegramClient: TelegramClient,
    private val manifestCodec: ManifestCodec,
    private val fileDao: FileDao,
    private val storageChannelDao: StorageChannelDao
) {

    /**
     * Drains (identified by their per-drain [missedProbes] set instance) for
     * which the candidate sources were already logged, so the candidate list
     * is logged once per drain, lazily at the first heal attempt. Weak keys:
     * the entry dies with the drain's set.
     */
    private val candidateSourcesLoggedFor: MutableSet<MutableSet<Pair<String, Long>>> =
        Collections.newSetFromMap(
            Collections.synchronizedMap(WeakHashMap<MutableSet<Pair<String, Long>>, Boolean>())
        )

    /**
     * Probes for the message carrying [entity]'s manifest and returns the
     * proven outcome; [HealResult.NotFound] leaves the row exactly as it was.
     */
    suspend fun heal(
        entity: FileEntity,
        missedProbes: MutableSet<Pair<String, Long>>
    ): HealResult {
        val currentChatId = entity.chatId ?: return HealResult.NotFound
        val messageId = entity.messageId ?: return HealResult.NotFound
        val registryChats = storageChannelDao.all().map { it.chatId }
        val fileRowChats = fileDao.distinctChatIds()
        if (candidateSourcesLoggedFor.add(missedProbes)) {
            SafeLog.d(
                TAG,
                "Heal candidates: registry=$registryChats, fileRows=$fileRowChats; " +
                    "probing order for a row = own chat first, then the others"
            )
        }
        val candidates = ChatHealDecision.candidateChats(
            currentChatId,
            registryChats + fileRowChats
        )
        val probed = mutableListOf<Long>()
        for (chatId in candidates) {
            val isOwnChat = chatId == currentChatId
            // The own-chat verification is never blocked by the miss cache:
            // it is per-row evidence (and the TDLib load), not a shared miss.
            if (!isOwnChat && !missedProbes.add(entity.id to chatId)) {
                SafeLog.d(
                    TAG,
                    "Heal for ${entity.id}: chat $chatId already probed this drain; skipping"
                )
                continue
            }
            probed += chatId
            val document = runCatching { telegramClient.getDocument(chatId, messageId) }
                .onFailure {
                    SafeLog.w(TAG, "Heal probe of chat $chatId for ${entity.id} failed", it)
                }
                .getOrNull()
            val manifestFileId = document?.let { manifestCodec.decode(it.caption)?.fileId }
            if (ChatHealDecision.matches(entity.id, messageId, chatId, document, manifestFileId)) {
                if (isOwnChat) {
                    SafeLog.w(
                        TAG,
                        "Heal outcome for ${entity.id}: verified in place — message " +
                            "$messageId in its own chat $chatId carries this file's " +
                            "manifest (probed $probed); the probe loaded the message, " +
                            "publish will retry against the original row"
                    )
                    return HealResult.VerifiedInPlace(entity)
                }
                fileDao.repointChat(entity.id, chatId)
                SafeLog.w(
                    TAG,
                    "Heal outcome for ${entity.id}: re-pointed — message $messageId " +
                        "lives in chat $chatId, not $currentChatId (probed $probed); " +
                        "row re-pointed, publish will retry"
                )
                return HealResult.Repointed(entity.copy(chatId = chatId))
            }
            SafeLog.d(
                TAG,
                "Heal for ${entity.id}: message $messageId in chat $chatId is not this " +
                    "file's manifest (found ${manifestFileId ?: "none"}); not re-pointing"
            )
        }
        // vc192 search fallback: the row's messageId may be wrong too, so no
        // same-number probe can match. The search query is the row's own file
        // id: plain manifests ("td1:" + JSON, see ManifestCodec) embed the id
        // as searchable text ("id":"<fileId>"), so TDLib caption search can
        // match it. Encrypted manifests ("tde1:" + base64 AES-GCM) contain
        // no searchable text, so search-heal covers plain rows only;
        // encrypted rows still get the same-number probes above, whose
        // decode works with the local key. A hit counts only when its
        // caption DECODES to this file's id — search text alone proves
        // nothing (another manifest can mention this id, e.g. in its name).
        for (chatId in candidates) {
            val hits = runCatching {
                telegramClient.searchDocumentsByCaption(chatId, entity.id)
            }.onFailure {
                SafeLog.w(TAG, "Heal caption search of chat $chatId for ${entity.id} failed", it)
            }.getOrDefault(emptyList())
            for (hit in hits) {
                val hitManifestFileId = manifestCodec.decode(hit.caption)?.fileId
                if (!ChatHealDecision.matchesAt(entity.id, chatId, hit, hitManifestFileId)) {
                    SafeLog.d(
                        TAG,
                        "Heal for ${entity.id}: caption-search hit at message " +
                            "${hit.messageId} in chat $chatId is not this file's " +
                            "manifest (found ${hitManifestFileId ?: "none"}); ignoring"
                    )
                    continue
                }
                if (hit.messageId == messageId) {
                    // Same address the probes just missed (e.g. getDocument
                    // raced the load): the search result itself is the proof.
                    if (chatId == currentChatId) {
                        SafeLog.w(
                            TAG,
                            "Heal outcome for ${entity.id}: verified in place — " +
                                "caption search found its manifest at message " +
                                "$messageId in its own chat $chatId (probed $probed); " +
                                "publish will retry against the original row"
                        )
                        return HealResult.VerifiedInPlace(entity)
                    }
                    fileDao.repointChat(entity.id, chatId)
                    SafeLog.w(
                        TAG,
                        "Heal outcome for ${entity.id}: re-pointed — caption search " +
                            "found its manifest at message $messageId in chat $chatId, " +
                            "not $currentChatId (probed $probed); row re-pointed, " +
                            "publish will retry"
                    )
                    return HealResult.Repointed(entity.copy(chatId = chatId))
                }
                fileDao.repoint(entity.id, chatId, hit.messageId)
                SafeLog.w(
                    TAG,
                    "Heal outcome for ${entity.id}: found by search at message " +
                        "${hit.messageId} in chat $chatId (same-number probes: " +
                        "$probed); row re-pointed, publish will retry"
                )
                return HealResult.RepointedBySearch(
                    entity.copy(chatId = chatId, messageId = hit.messageId)
                )
            }
        }
        SafeLog.w(
            TAG,
            "Heal outcome for ${entity.id}: not found — no candidate chat carries " +
                "its manifest (probed $probed at message $messageId, then " +
                "caption-searched $candidates); row left unchanged"
        )
        return HealResult.NotFound
    }

    private companion object {
        const val TAG = "PublishOutbox"
    }
}
