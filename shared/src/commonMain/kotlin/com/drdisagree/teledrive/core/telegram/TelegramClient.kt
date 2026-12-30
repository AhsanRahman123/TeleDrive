package com.drdisagree.teledrive.core.telegram

import com.drdisagree.teledrive.domain.model.Country
import com.drdisagree.teledrive.domain.model.LinkMetadata
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.StateFlow

/**
 * Metadata needed to create a server-side copy of an existing Telegram document.
 * The caption is the individual TeleDrive manifest for the new document.
 */
data class TelegramDocumentCopyRequest(
    val remoteFileId: String,
    val fileName: String,
    val mimeType: String,
    val caption: String
)

/** Individual result for a document in a possibly partially successful batch. */
data class TelegramDocumentCopyResult(
    val document: RemoteDocument? = null,
    val error: TelegramException? = null
)

/**
 * Telegram signalled an account-level speed restriction
 * (TDLib updateSpeedLimitNotification, raised when the
 * server answers a file part with FLOOD_PREMIUM_WAIT_X:
 * the part must be repeated after X seconds because the
 * account has no Premium subscription; only possible
 * after tens of gigabytes transferred). A notice, not a
 * state: it is fresh for [TTL_MS], then stale, so one
 * signal cannot latch a banner for the process lifetime
 * (vc276) or hide a later notice in the other direction.
 */
data class SpeedLimitNotice(
    val isUpload: Boolean,
    val receivedAtMs: Long,
    /** Signals in this direction this session, including this one (vc278). */
    val signalCount: Int = 1,
    /** Read-only premium_*_speedup option value, once TDLib answers. */
    val premiumSpeedup: Long? = null
) {
    fun isFresh(nowMs: Long): Boolean =
        nowMs - receivedAtMs in 0 until TTL_MS

    companion object {
        /**
         * How long a notice stays shown. The limit itself
         * is re-signalled by Telegram while it binds, so a
         * still-limited transfer re-notices; a passed limit
         * stops being announced within this window.
         */
        const val TTL_MS: Long = 15L * 60L * 1000L
    }
}

/** No TDLib types cross this boundary. */
interface TelegramClient {

    val authState: StateFlow<TelegramAuthState>
    val connectionState: StateFlow<TelegramConnectionState>

    /**
     * The latest Telegram speed-limit notice, or null when
     * none is fresh. Platforms without TDLib speed
     * diagnostics emit nothing.
     */
    val speedLimitNotifications: Flow<SpeedLimitNotice?> get() = emptyFlow()

    /** Safe to call repeatedly. */
    suspend fun start(credentials: TelegramCredentials)

    /** Scanning every chat is skipped once a name search finds all of [knownChatIds]. */
    suspend fun listStorageChannels(knownChatIds: List<Long> = emptyList()): List<StorageChannel>

    suspend fun createStorageChannel(label: String): StorageChannel

    /** Replaces a message's document in place, keeping its id and manifest. */
    suspend fun editDocument(
        chatId: Long,
        messageId: Long,
        localPath: String,
        caption: String
    ): RemoteDocument

    /** Link metadata fetched by Telegram, so the device never calls the site. */
    suspend fun linkPreview(url: String, withImage: Boolean): LinkMetadata?

    suspend fun renameStorageChannel(chatId: Long, label: String): String

    /** Deletes the channel and everything in it, for every member. */
    suspend fun deleteStorageChannel(chatId: Long)

    /**
     * vc242: hidden backup-mirror channels this account belongs to
     * (Backup 1/2/3 title, no storage marker, other members remain).
     * Identification only — nothing is left or forgotten here.
     */
    suspend fun listBackupChannels(): List<BackupChannelInfo> = emptyList()

    /**
     * Creates a private backup channel with exactly [title] — no drive-title
     * prefixing or trimming — and the description `#teledrive-backup`. It
     * deliberately does NOT carry the `#teledrive-storage` marker, so it is
     * never discovered as a drive; the backup marker is how
     * [listAdoptableBackupChannels] finds it again. The default cannot
     * create one, so simple/test clients keep compiling.
     */
    suspend fun createBackupChannel(title: String): StorageChannel =
        throw TelegramException(501, "Creating a backup channel is not supported by this client")

    /**
     * Backup channels this account could adopt as a backup drive: a private
     * channel with no storage marker where this account is creator or
     * administrator and either the title matches the Backup 1/2/3 pattern or
     * the description contains `#teledrive-backup` (so a channel created by
     * [createBackupChannel] is found even under a different title). Unlike
     * [listBackupChannels] there is no member/administrator-count
     * requirement — adoption keeps the channel, so nobody needs to remain
     * behind — which also means this list must never drive the leave flow;
     * [leaveBackupChannel] keeps its own stricter eligibility.
     */
    suspend fun listAdoptableBackupChannels(): List<BackupChannelInfo> = emptyList()

    /**
     * vc242: forget one backup channel's local history
     * (DeleteChatHistory, local-only, revoke=false) and leave it
     * (LeaveChat). The channel, its files and other admins on the
     * server are untouched. Implementations re-verify eligibility
     * before acting and return false when it no longer holds.
     */
    suspend fun leaveBackupChannel(chatId: Long): Boolean = false

    /** True when the chat is reachable, false when gone, null when unclear. */
    suspend fun chatExists(chatId: Long): Boolean?

    /**
     * Null when the channel has no picture; failures throw so callers can tell that apart from
     * unreachable.
     */
    suspend fun fetchChannelPhoto(chatId: Long): String?

    suspend fun countries(): List<Country>

    suspend fun detectedCountryCode(): String?

    suspend fun submitPhoneNumber(phoneNumber: String)

    suspend fun requestQrCodeAuthentication()

    /**
     * vc283: confirm a QR login for the app's own second session
     * (fast-upload proof) from this already-authorized session.
     * [link] is the internal tg://login token link: it is passed
     * straight to TDLib, never shown, logged, or opened as a
     * deeplink. Default false keeps desktop/test clients unchanged.
     */
    suspend fun confirmQrCodeAuthentication(link: String): Boolean = false

    /** TDLib offers no way back from QR login, so the client is closed and started again. */
    suspend fun restartAuthentication()

    suspend fun submitEmailAddress(email: String)

    suspend fun submitEmailCode(code: String)

    suspend fun submitCode(code: String)

    suspend fun submitPassword(password: String)

    suspend fun resendCode()

    suspend fun logout()

    suspend fun getCurrentUser(): TelegramUser

    suspend fun getLimits(): TelegramLimits

    suspend fun applyProxy(proxy: TelegramProxy?)

    suspend fun testProxy(proxy: TelegramProxy)

    suspend fun reconnect()

    /**
     * Finds the channel again by its marker after a local wipe, creating one only when none exists.
     */
    suspend fun ensureStorageChat(knownChatId: Long?): Long

    /**
     * Cancelling the collection aborts the upload and deletes the pending message.
     *
     * vc281 (Android original = source of truth): direct
     * send on both platforms — InputFileLocal inside
     * SendMessage, no preliminary lane. Matching is
     * order-safe (UploadSessionMatcher buffers
     * terminal/progress updates until registration).
     * Waiting events name the full plain reason; the
     * executor's changed-bytes stall watchdog bounds
     * every wait. The staged path is uploaded as-is, so
     * encrypted files upload their sealed staging file,
     * never plaintext.
     */
    fun uploadDocument(
        chatId: Long,
        localPath: String,
        fileName: String,
        mimeType: String,
        caption: String,
        thumbnailPath: String? = null
    ): Flow<TelegramUploadEvent>

    /**
     * Internal decoration uploads (folder state, index
     * snapshot, key backup). vc281: callers defer behind
     * the user outgoing lane before issuing, so these
     * never compete with user bytes; the send itself is
     * the same direct path as [uploadDocument].
     */
    fun uploadInternalDocument(
        chatId: Long,
        localPath: String,
        fileName: String,
        mimeType: String,
        caption: String
    ): Flow<TelegramUploadEvent> = uploadDocument(
        chatId, localPath, fileName, mimeType, caption, null
    )

    /** Telegram stores one copy server side, so this costs no upload bandwidth. */
    suspend fun copyDocument(
        chatId: Long,
        remoteFileId: String,
        fileName: String,
        mimeType: String,
        caption: String
    ): RemoteDocument

    /**
     * Copies a group of existing remote documents. Platform clients may batch this into an
     * album; the default implementation preserves compatibility with simple/test clients.
     * Results are returned in the same order as [documents].
     */
    suspend fun copyDocuments(
        chatId: Long,
        documents: List<TelegramDocumentCopyRequest>
    ): List<TelegramDocumentCopyResult> = documents.map { request ->
        try {
            TelegramDocumentCopyResult(
                document = copyDocument(
                    chatId = chatId,
                    remoteFileId = request.remoteFileId,
                    fileName = request.fileName,
                    mimeType = request.mimeType,
                    caption = request.caption
                )
            )
        } catch (error: CancellationException) {
            throw error
        } catch (error: TelegramException) {
            TelegramDocumentCopyResult(error = error)
        }
    }

    /**
     * Forwards existing messages into the same chat as clean copies: no reference to the
     * original sender and no caption, so each copy is born blank and its owner can relabel it
     * with its own manifest. [messageIds] must be in strictly increasing order (at most 100
     * per call). Results are returned in the same order as [messageIds]; a null entry marks a
     * slot Telegram created nothing for — including a forward whose send failed or whose
     * final id could not be resolved in time. A non-null entry always carries the new
     * message's FINAL id: a just-sent message starts under a temporary id that Telegram
     * retires when the send succeeds, so implementations resolve that mapping before
     * returning and report the temporary id separately (see [ForwardedMessage]), for
     * clean-up only. The entry's document can still be null while Telegram fills in the
     * forwarded file's remote identity — re-read it with [getDocument] rather than
     * treating the forward as failed. The default implementation cannot forward, so
     * simple/test clients keep compiling.
     */
    suspend fun forwardDocuments(
        chatId: Long,
        messageIds: List<Long>
    ): List<ForwardedMessage?> = forwardDocuments(chatId, chatId, messageIds)

    /**
     * Cross-chat form of [forwardDocuments]: forwards existing messages from
     * [fromChatId] into [toChatId] as clean copies (no reference to the
     * original sender, no caption). Slot semantics are identical to the
     * same-chat form — results in [messageIds] order, null for a slot
     * Telegram created nothing for, final ids resolved before returning —
     * and clean-up of a failed or unresolved forward deletes in [toChatId],
     * where the copy was being created, never in [fromChatId]. The default
     * implementation cannot forward, so simple/test clients keep compiling.
     */
    suspend fun forwardDocuments(
        fromChatId: Long,
        toChatId: Long,
        messageIds: List<Long>
    ): List<ForwardedMessage?> =
        throw TelegramException(501, "Forwarding is not supported by this client")

    /**
     * Downloads a Telegram message through TDLib's persistent download queue when the source
     * message identifiers are available. Null identifiers use the legacy single-file path.
     */
    fun downloadDocument(
        remoteFileId: String,
        chatId: Long? = null,
        messageId: Long? = null,
        queuePriority: Int = 16
    ): Flow<TelegramDownloadEvent>

    /** Re-applies the native queue priority without deleting the downloaded cache bytes. */
    suspend fun updateManagedDownloadPriority(
        remoteFileId: String,
        chatId: Long,
        messageId: Long,
        priority: Int
    )

    /** Pauses a file already submitted to TDLib's persistent download queue. */
    suspend fun pauseManagedDownload(remoteFileId: String)

    /**
     * Source-aware [pauseManagedDownload]: a managed download is added to
     * TDLib's list under the file object attached to its source message, and
     * a platform whose download path resolves that message-attached file
     * must pause the entry through the SAME resolution — the file id
     * obtained from the remote id alone can be a different TDLib file object
     * that owns no download-list entry, so toggling it silently leaves the
     * real entry downloading (vc186 A2: this was Android's Pause all /
     * Cancel all field failure — its download path resolves from the
     * message, its pause/remove resolved from the remote id only). The
     * default ignores the source ids, for platforms whose add and
     * pause/remove already resolve identically (desktop).
     */
    suspend fun pauseManagedDownload(
        remoteFileId: String,
        chatId: Long?,
        messageId: Long?
    ) = pauseManagedDownload(remoteFileId)

    /** Removes a file from TDLib's persistent download queue and deletes its TDLib cache copy. */
    suspend fun removeManagedDownload(remoteFileId: String)

    /** Source-aware [removeManagedDownload]; see [pauseManagedDownload]. */
    suspend fun removeManagedDownload(
        remoteFileId: String,
        chatId: Long?,
        messageId: Long?
    ) = removeManagedDownload(remoteFileId)

    /** Telegram's own generated preview, for files with no local copy; null when there is none. */
    suspend fun fetchThumbnail(chatId: Long, messageId: Long): ByteArray?

    suspend fun resolveFile(remoteFileId: String): TelegramFileInfo

    /**
     * Resolves a remote file and refreshes its session-specific ID from the original Telegram
     * message when the stored ID is no longer valid on this TDLib session.
     */
    /** Platforms can override this to refresh a session-specific remote ID from the source message. */
    suspend fun resolveFile(
        remoteFileId: String,
        chatId: Long?,
        messageId: Long?
    ): TelegramFileInfo = resolveFile(remoteFileId)

    suspend fun getFileInfo(fileId: Int): TelegramFileInfo

    /** Non-blocking; re-targets a download already in progress. */
    suspend fun requestFileRange(fileId: Int, offset: Long, limit: Long)

    suspend fun readFilePart(fileId: Int, offset: Long, count: Long): ByteArray

    suspend fun cancelFileDownload(fileId: Int)

    suspend fun clearDownloadedFiles()

    /**
     * vc202 (report 79, note 9): ask TDLib to bound its own downloaded-file
     * storage at [maxBytes] total (TDLib OptimizeStorage with a size limit:
     * TDLib deletes its oldest downloaded files until the pile fits).
     * This is the only control that can bound the Downloaded & streamed
     * pile — those files are TDLib's, not app-indexed cache entries.
     */
    suspend fun enforceStorageLimit(maxBytes: Long)

    /**
     * vc263: TDLib's own accounting of its downloaded-file pile
     * (GetStorageStatistics size, logical ruler), or null when no
     * client is live / the platform cannot answer. The cache-limit
     * bound is computed in this ruler when available.
     */
    suspend fun storageStatisticsBytes(): Long? = null

    suspend fun deleteLocalCopy(remoteFileId: String)

    fun fileUpdates(fileId: Int): Flow<TelegramFileInfo>

    suspend fun fetchDocuments(chatId: Long, fromMessageId: Long, limit: Int): RemoteDocumentPage

    suspend fun getDocument(chatId: Long, messageId: Long): RemoteDocument?

    /**
     * Caption text search within one chat (vc192 publish self-heal): finds a
     * file's manifest message when the row's messageId is wrong too, which a
     * same-number [getDocument] probe cannot. Only plain-text caption
     * content is searchable, so encrypted manifests never match. The default
     * finds nothing, so simple/test clients keep compiling; the TDLib
     * clients override it with SearchChatMessages.
     */
    suspend fun searchDocumentsByCaption(chatId: Long, query: String): List<RemoteDocument> =
        emptyList()

    /**
     * vc257: caption search that THROWS on failure instead of
     * returning empty. The backup clone probe must distinguish
     * "searched, no copy exists" (safe to forward) from "search
     * failed" (a copy may exist — forwarding would duplicate it).
     * The default delegates to [searchDocumentsByCaption]; the
     * TDLib clients override it with the raw send, while their
     * [searchDocumentsByCaption] keeps the empty-on-error shape
     * the publish self-heal relies on.
     */
    suspend fun searchDocumentsByCaptionOrThrow(
        chatId: Long,
        query: String
    ): List<RemoteDocument> = searchDocumentsByCaption(chatId, query)

    /**
     * Existence probe for ANY media/document post at an exact address,
     * regardless of its caption (vc194 widened replace-post): the vc192 heal
     * rejects a post whose caption does not decode to the row's manifest,
     * which cannot tell an empty-caption content post (the manifest caption
     * never landed, but the file's bytes are still there) from no post at
     * all. This probe makes exactly that distinction — a non-null result
     * proves a post carrying bytes sits at (chatId, messageId); its caption
     * is meaningless here and must not be trusted either way. The default
     * delegates to [getDocument], whose TDLib mapping already returns every
     * media kind (document, audio, video, photo, …) whatever its caption,
     * so the platform clients need no new code; test clients may override
     * it to observe probes separately from heal reads.
     */
    suspend fun probeDocumentPost(chatId: Long, messageId: Long): RemoteDocument? =
        getDocument(chatId, messageId)

    /**
     * True when the message has finished sending — its sending state has cleared, the
     * same mark [messageChanges] uses to tell a settled message from one still going
     * out. A message that is still sending refuses caption edits, so work that must
     * relabel a just-created message (a forwarded copy) has to wait for this, not only
     * for the file's remote identity. The default cannot observe sending state and
     * reports settled, so simple/test clients keep compiling; the TDLib clients
     * override it with the real check.
     */
    suspend fun isMessageSettled(chatId: Long, messageId: Long): Boolean = true

    suspend fun editCaption(chatId: Long, messageId: Long, caption: String)

    suspend fun deleteMessages(chatId: Long, messageIds: List<Long>)

    /**
     * Leaves out this session's own sends, edits and deletions, unsent messages and cache-only
     * deletions.
     */
    fun messageChanges(chatId: Long): Flow<MessageChange>

    /** Telegram only pushes a channel's changes reliably while it is open. */
    suspend fun openChat(chatId: Long)

    suspend fun closeChat(chatId: Long)
}
