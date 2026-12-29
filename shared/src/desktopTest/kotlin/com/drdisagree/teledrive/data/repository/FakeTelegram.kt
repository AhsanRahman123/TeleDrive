package com.drdisagree.teledrive.data.repository

import com.drdisagree.teledrive.core.telegram.BackupChannelInfo
import com.drdisagree.teledrive.core.telegram.ForwardedMessage
import com.drdisagree.teledrive.core.telegram.MessageChange
import com.drdisagree.teledrive.core.telegram.RemoteDocument
import com.drdisagree.teledrive.core.telegram.RemoteDocumentPage
import com.drdisagree.teledrive.core.telegram.TelegramAuthState
import com.drdisagree.teledrive.core.telegram.TelegramClient
import com.drdisagree.teledrive.core.telegram.TelegramException
import com.drdisagree.teledrive.core.telegram.TelegramDownloadEvent
import com.drdisagree.teledrive.core.telegram.TelegramUploadEvent
import com.drdisagree.teledrive.core.telegram.TelegramFileInfo
import com.drdisagree.teledrive.data.remote.telegram.IndexSnapshotFile
import com.drdisagree.teledrive.data.remote.telegram.RemoteFolderState
import com.drdisagree.teledrive.testing.unused
import java.io.File
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.serialization.json.Json

internal class FakeTelegram : TelegramClient by unused() {
    override val authState: StateFlow<TelegramAuthState> =
        MutableStateFlow(TelegramAuthState.Ready)
    var documents: List<RemoteDocument> = emptyList()
    val editedCaptions = mutableMapOf<Long, String>()
    val uploads = mutableListOf<Pair<String, String>>()
    val deletedMessages = mutableListOf<Long>()
    val managedDownloadRemovalRequests = mutableListOf<String>()
    var failManagedDownloadRemoval = false
    var failResolveFile = false
    var failDownloads = false
    val resolvedLocalPaths = mutableMapOf<String, String?>()
    val changes = MutableSharedFlow<MessageChange>(extraBufferCapacity = 1_000)
    var openedChats = 0
    var closedChats = 0
    private var nextMessageId = 2_000_000L
    var uploadDateSeconds = 100
    var onFetch: suspend (fromMessageId: Long) -> Unit = {}
    private val stateFiles = mutableListOf<File>()
    private var folderStateDocument: RemoteDocument? = null
    private var folderStateFile: File? = null
    private val storedFiles = mutableMapOf<RemoteDocument, File>()

    fun publishFolderState(state: RemoteFolderState, messageId: Long = 1_000_000) {
        val file = File.createTempFile("folders", ".json").also { stateFiles += it }
        file.writeText(Json.encodeToString(RemoteFolderState.serializer(), state))
        folderStateFile = file
        folderStateDocument = RemoteDocument(
            chatId = TEST_CHAT,
            messageId = messageId,
            remoteFileId = "folder-state",
            uniqueFileId = "folder-state-$messageId",
            fileName = RemoteFolderState.FILE_NAME,
            mimeType = "application/json",
            sizeBytes = file.length(),
            caption = RemoteFolderState.MARKER,
            dateSeconds = 100
        )
    }

    fun addOlderFolderState(json: String, messageId: Long, dateSeconds: Int) {
        val file = File.createTempFile("folders", ".json").also { stateFiles += it }
        file.writeText(json)
        storedFiles[
            RemoteDocument(
                chatId = TEST_CHAT,
                messageId = messageId,
                remoteFileId = "folder-state-$messageId",
                uniqueFileId = "folder-state-$messageId",
                fileName = RemoteFolderState.FILE_NAME,
                mimeType = "application/json",
                sizeBytes = file.length(),
                caption = RemoteFolderState.MARKER,
                dateSeconds = dateSeconds
            )
        ] = file
    }

    fun publishRawFolderState(json: String, messageId: Long = 1_000_000) {
        publishFolderState(RemoteFolderState(), messageId)
        folderStateFile!!.writeText(json)
    }

    override suspend fun ensureStorageChat(knownChatId: Long?): Long = TEST_CHAT

    /** vc252: every history page fetch, as (chatId, fromMessageId). */
    val fetchCalls = mutableListOf<Pair<Long, Long>>()
    /** vc252: hook run inside a page fetch (pause-mid-scan plants). */
    var onFetchChat: suspend (chatId: Long, fromMessageId: Long) -> Unit = { _, _ -> }

    /**
     * vc257: full page override (empty-but-not-end pages, cursor-only
     * pages, fetch failures). Return null to fall through to normal
     * paging; throw to plant a fetch error.
     */
    var fetchPageOverride:
        (suspend (chatId: Long, fromMessageId: Long, limit: Int) -> RemoteDocumentPage?)? =
        null

    override suspend fun fetchDocuments(
        chatId: Long,
        fromMessageId: Long,
        limit: Int
    ): RemoteDocumentPage {
        fetchCalls += chatId to fromMessageId
        onFetch(fromMessageId)
        onFetchChat(chatId, fromMessageId)
        fetchPageOverride?.invoke(chatId, fromMessageId, limit)?.let { return it }
        // Per-chat paging, like TDLib SearchChatMessages: a page only
        // ever contains documents from the requested chat.
        val newestFirst = (documents + listOfNotNull(folderStateDocument) + storedFiles.keys)
            .filter { it.chatId == chatId }
            .sortedByDescending { it.messageId }
            .filter { fromMessageId == 0L || it.messageId < fromMessageId }
            .take(limit)
        return RemoteDocumentPage(
            documents = newestFirst,
            nextFromMessageId = newestFirst.lastOrNull()?.messageId ?: 0L
        )
    }

    fun uploadedFolderState(): RemoteFolderState = Json { ignoreUnknownKeys = true }
        .decodeFromString(
            RemoteFolderState.serializer(),
            uploads.last { it.first == RemoteFolderState.FILE_NAME }.second
        )

    /** vc193 replace-post seams: uploads land here so getDocument can read them back. */
    val uploadedDocuments = mutableListOf<RemoteDocument>()

    /** vc193: when true, uploads never complete (the flow emits nothing). */
    var failUploads = false

    /**
     * vc193: transforms the caption of the STORED uploaded document only —
     * the Completed event still reports the caption the caller sent, so a
     * test can plant a read-back that fails verification.
     */
    var uploadCaptionTransform: (String) -> String = { it }

    override fun uploadDocument(
        chatId: Long,
        localPath: String,
        fileName: String,
        mimeType: String,
        caption: String,
        thumbnailPath: String?
    ): Flow<TelegramUploadEvent> {
        if (failUploads) return flowOf()
        val content = File(localPath).readText()
        uploads += fileName to content
        val messageId = nextMessageId++
        val uploaded = RemoteDocument(
            chatId = chatId,
            messageId = messageId,
            remoteFileId = "uploaded-$messageId",
            uniqueFileId = "uploaded-unique-$messageId",
            fileName = fileName,
            mimeType = mimeType,
            sizeBytes = content.length.toLong(),
            caption = caption,
            dateSeconds = uploadDateSeconds
        )
        uploadedDocuments += uploaded.copy(caption = uploadCaptionTransform(caption))
        if (fileName == RemoteFolderState.FILE_NAME) {
            publishRawFolderState(content, messageId)
        }
        if (fileName == IndexSnapshotFile.FILE_NAME) {
            val copy = File.createTempFile("index", ".gz").also { stateFiles += it }
            File(localPath).copyTo(copy, overwrite = true)
            storedFiles[uploaded] = copy
        }
        return flowOf(TelegramUploadEvent.Completed(uploaded))
    }

    // vc276: interface delegation would otherwise forward this
    // default method to unused(), bypassing the fake upload.
    override fun uploadInternalDocument(
        chatId: Long,
        localPath: String,
        fileName: String,
        mimeType: String,
        caption: String
    ): Flow<TelegramUploadEvent> = uploadDocument(
        chatId, localPath, fileName, mimeType, caption, null
    )

    /** vc189 Note 1 test seam: when set, delete replays fail with this error. */
    var failDeletesWith: TelegramException? = null

    override suspend fun deleteMessages(chatId: Long, messageIds: List<Long>) {
        failDeletesWith?.let { throw it }
        deletedMessages += messageIds
        storedFiles.keys.removeAll { it.messageId in messageIds }
        uploadedDocuments.removeAll { it.chatId == chatId && it.messageId in messageIds }
    }

    /** vc191 S1: every probe, as (chatId, messageId), so heal tests can bound probing. */
    val getDocumentCalls = mutableListOf<Pair<Long, Long>>()

    override suspend fun getDocument(chatId: Long, messageId: Long): RemoteDocument? {
        getDocumentCalls += chatId to messageId
        // vc191 S1: match the chat too — message ids are per-chat, and the
        // self-heal tests place same-numbered messages in two chats.
        // vc193: uploaded documents are readable too (replace-post verifies
        // its fresh post by reading it back).
        return (documents + uploadedDocuments + listOfNotNull(folderStateDocument) + storedFiles.keys)
            .firstOrNull { it.messageId == messageId && it.chatId == chatId }
    }

    /** vc194: every empty-caption existence probe, as (chatId, messageId). */
    val probeCalls = mutableListOf<Pair<Long, Long>>()

    override suspend fun probeDocumentPost(chatId: Long, messageId: Long): RemoteDocument? {
        probeCalls += chatId to messageId
        // Existence only, like the real getDocument mapping: a document is
        // returned whatever its caption — empty captions included, which
        // is exactly the vc194 field shape.
        return (documents + uploadedDocuments + listOfNotNull(folderStateDocument) + storedFiles.keys)
            .firstOrNull { it.messageId == messageId && it.chatId == chatId }
    }

    /** vc192: every caption search, as (chatId, query), so heal tests can bound searching. */
    val captionSearchCalls = mutableListOf<Pair<Long, String>>()

    /** vc257: when set, caption searches fail with this error
     * (flood/transient probe-failure plants). */
    var captionSearchFailure: TelegramException? = null

    override suspend fun searchDocumentsByCaption(
        chatId: Long,
        query: String
    ): List<RemoteDocument> {
        captionSearchCalls += chatId to query
        captionSearchFailure?.let { throw it }
        // Text match only, like TDLib caption search: a document is a hit
        // when its caption TEXT contains the query, whatever it decodes to.
        return (documents + listOfNotNull(folderStateDocument) + storedFiles.keys)
            .filter { it.chatId == chatId && it.caption.contains(query) }
    }

    // Interface defaults are not reached through the unused() proxy.
    override suspend fun searchDocumentsByCaptionOrThrow(
        chatId: Long,
        query: String
    ): List<RemoteDocument> = searchDocumentsByCaption(chatId, query)

    override fun messageChanges(chatId: Long): Flow<MessageChange> = changes

    override suspend fun openChat(chatId: Long) {
        openedChats++
    }

    override suspend fun closeChat(chatId: Long) {
        closedChats++
    }

    /** vc193: downloadable content by remoteFileId, for the replace-post download path. */
    val downloadableFiles = mutableMapOf<String, File>()

    /** vc196: every downloadDocument call, as (remoteFileId, chatId, messageId), in order. */
    val downloadCalls = mutableListOf<Triple<String, Long?, Long?>>()

    /**
     * vc196: when true, MANAGED downloads (chatId != null) return a flow
     * that never emits and never completes — the EP26 stall shape.
     * Direct downloads (chatId == null) keep their normal behaviour.
     */
    var stallManagedDownloads = false

    /** vc196: when true, EVERY downloadDocument call returns the never-emitting flow. */
    var stallAllDownloads = false

    /**
     * vc197: when true, DIRECT downloads (chatId == null) emit a Progress
     * event with the SAME transferredBytes forever, every 20 ms — the
     * resumer-poke shape from the vc196 device log (the direct client's
     * 15 s resumer re-issues DownloadFile and each cycle can surface as
     * a Progress event with no new bytes).
     */
    var pokeDirectDownloadsWithSameSize = false

    /**
     * vc197: when true, DIRECT downloads emit Progress events with
     * strictly increasing transferredBytes every 150 ms and then
     * complete with the downloadable file — slow but moving, with a
     * total duration longer than one (test-shrunk) stall window.
     */
    var slowDirectDownloads = false

    /**
     * vc198: the ordered download/clear sequence for the verification
     * corridor — "download-managed" / "download-direct" per
     * [downloadDocument] call and "clear" per [removeManagedDownload]
     * call, in call order, so a test can prove the clear lands between
     * the direct attempt and the managed retry.
     */
    val downloadClearSequence = mutableListOf<String>()

    /**
     * vc198: when true, downloads emit ONE Progress(0, total) event
     * and then never emit again — the zero-byte wedge shape vc197's
     * device log proved for EP26 ("0 of 143168804 bytes" on both
     * routes) — EXCEPT a managed download of a file that has since
     * been cleared via [removeManagedDownload]: that one falls
     * through to the normal completion behaviour, as if the clear
     * dislodged the wedged entry.
     */
    var stallZeroDownloadsUntilClear = false

    /**
     * vc198: with [stallZeroDownloadsUntilClear], when true the
     * zero-byte stall persists even after the clear — the retry
     * wedges at 0 too (the refutation shape: the wedge is below the
     * downloads-list entry).
     */
    var zeroStallPersistsAfterClear = false

    override fun downloadDocument(
        remoteFileId: String,
        chatId: Long?,
        messageId: Long?,
        queuePriority: Int
    ): Flow<TelegramDownloadEvent> {
        downloadCalls += Triple(remoteFileId, chatId, messageId)
        downloadClearSequence += if (chatId != null) "download-managed" else "download-direct"
        if (stallAllDownloads || (stallManagedDownloads && chatId != null)) {
            return flow { awaitCancellation() }
        }
        if (stallZeroDownloadsUntilClear &&
            (chatId == null || remoteFileId !in managedDownloadRemovalRequests ||
                zeroStallPersistsAfterClear)
        ) {
            val total = downloadableFiles[remoteFileId]?.length() ?: 14L
            return flow {
                emit(TelegramDownloadEvent.Progress(0L, total))
                awaitCancellation()
            }
        }
        if (chatId == null && pokeDirectDownloadsWithSameSize) {
            return flow {
                while (true) {
                    emit(TelegramDownloadEvent.Progress(5L, 14L))
                    delay(20)
                }
            }
        }
        if (chatId == null && slowDirectDownloads) {
            val target = downloadableFiles[remoteFileId]
            return flow {
                var size = 2L
                while (size <= 12L) {
                    emit(TelegramDownloadEvent.Progress(size, 14L))
                    delay(150)
                    size += 2L
                }
                if (target != null) {
                    emit(TelegramDownloadEvent.Completed(target.absolutePath, target.length()))
                }
            }
        }
        if (failDownloads) return flowOf()
        downloadableFiles[remoteFileId]?.let {
            return flowOf(TelegramDownloadEvent.Completed(it.absolutePath, it.length()))
        }
        val file = storedFiles.entries.firstOrNull { it.key.remoteFileId == remoteFileId }?.value
            ?: folderStateFile
            ?: return flowOf()
        return flowOf(TelegramDownloadEvent.Completed(file.absolutePath, file.length()))
    }

    override suspend fun pauseManagedDownload(remoteFileId: String) = Unit

    override suspend fun resolveFile(remoteFileId: String): TelegramFileInfo {
        if (failResolveFile) error("simulated TDLib resolve failure")
        return TelegramFileInfo(
            fileId = 1,
            sizeBytes = 4L,
            localPath = resolvedLocalPaths[remoteFileId],
            isDownloadingCompleted = false,
            isDownloadingActive = false,
            downloadOffset = 0L,
            downloadedPrefixSize = 0L
        )
    }

    override suspend fun removeManagedDownload(remoteFileId: String) {
        managedDownloadRemovalRequests += remoteFileId
        downloadClearSequence += "clear"
        if (failManagedDownloadRemoval) {
            error("simulated TDLib cache cleanup failure")
        }
        resolvedLocalPaths.remove(remoteFileId)
    }

    /**
     * vc198: the source-aware overload the repair calls, spelled out —
     * this class delegates the interface to a throwing proxy, so the
     * interface's own default (which would delegate to the 1-arg
     * override above) is never reached without an explicit override.
     */
    override suspend fun removeManagedDownload(
        remoteFileId: String,
        chatId: Long?,
        messageId: Long?
    ) = removeManagedDownload(remoteFileId)

    /** vc198: same proxy reason as [removeManagedDownload] above. */
    override suspend fun resolveFile(
        remoteFileId: String,
        chatId: Long?,
        messageId: Long?
    ): TelegramFileInfo = resolveFile(remoteFileId)

    var onEditCaption: suspend (messageId: Long) -> Unit = {}

    /** vc191 S1: chat-aware edit hook; when set it replaces [onEditCaption]. */
    var onEditCaptionInChat: (suspend (chatId: Long, messageId: Long) -> Unit)? = null

    /** vc191 S1: every edit attempt, as (chatId, messageId), in order. */
    val editedCaptionTargets = mutableListOf<Pair<Long, Long>>()

    override suspend fun editCaption(chatId: Long, messageId: Long, caption: String) {
        editedCaptionTargets += chatId to messageId
        if (messageId in nonEditableMessageIds) {
            throw TelegramException(400, "Message can't be edited")
        }
        onEditCaptionInChat?.invoke(chatId, messageId) ?: onEditCaption(messageId)
        editedCaptions[messageId] = caption
        documents = documents.map {
            if (it.chatId == chatId && it.messageId == messageId) it.copy(caption = caption) else it
        }
    }

    /** vc250: cross-chat forward seam; copies land caption-less in dest. */
    val forwardedCalls = mutableListOf<Triple<Long, Long, List<Long>>>()
    /** vc252: hook run inside a forward (pause-mid-copy plants). */
    var onForward: suspend () -> Unit = {}

    /** vc257: plant a forward failure (transient 500, flood wait). */
    var forwardFailure:
        (suspend (fromChatId: Long, toChatId: Long, messageIds: List<Long>) -> TelegramException?)? =
        null

    override suspend fun forwardDocuments(
        fromChatId: Long,
        toChatId: Long,
        messageIds: List<Long>
    ): List<ForwardedMessage?> {
        forwardedCalls += Triple(fromChatId, toChatId, messageIds)
        onForward()
        forwardFailure?.invoke(fromChatId, toChatId, messageIds)?.let { throw it }
        return messageIds.map { sourceId ->
            val source = documents.firstOrNull {
                it.chatId == fromChatId && it.messageId == sourceId
            } ?: return@map null
            val newId = nextMessageId++
            val copy = source.copy(
                chatId = toChatId,
                messageId = newId,
                caption = ""
            )
            documents = documents + copy
            ForwardedMessage(messageId = newId, document = copy)
        }
    }

    // Interface defaults are not reached through the unused() proxy.
    override suspend fun isMessageSettled(chatId: Long, messageId: Long): Boolean = true

    /** vc251: adoptable backup channels discovery seam. */
    var adoptableBackupChannels: List<BackupChannelInfo> = emptyList()
    var listAdoptableCalls = 0
    override suspend fun listAdoptableBackupChannels(): List<BackupChannelInfo> {
        listAdoptableCalls++
        return adoptableBackupChannels
    }

    /** vc251: message ids whose caption edit Telegram refuses. */
    val nonEditableMessageIds = mutableSetOf<Long>()

    fun cleanUp() {
        stateFiles.forEach { it.delete() }
    }
}
