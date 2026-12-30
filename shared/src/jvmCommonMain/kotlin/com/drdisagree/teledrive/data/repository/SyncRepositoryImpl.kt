package com.drdisagree.teledrive.data.repository

import com.drdisagree.teledrive.core.common.AppError
import com.drdisagree.teledrive.core.common.AppResult
import com.drdisagree.teledrive.core.common.SafeLog
import com.drdisagree.teledrive.core.crypto.KeyBackupCodec
import com.drdisagree.teledrive.core.files.MimeTypes
import com.drdisagree.teledrive.core.media.MediaClassification
import com.drdisagree.teledrive.core.media.MediaMetadataExtractor
import com.drdisagree.teledrive.core.publish.PublishScheduler
import com.drdisagree.teledrive.core.telegram.RemoteDocument
import com.drdisagree.teledrive.core.telegram.TelegramClient
import com.drdisagree.teledrive.core.telegram.TelegramException
import com.drdisagree.teledrive.core.transfer.FileParts
import com.drdisagree.teledrive.data.local.dao.FileDao
import com.drdisagree.teledrive.data.local.dao.FilePartDao
import com.drdisagree.teledrive.data.local.dao.FolderDao
import com.drdisagree.teledrive.data.local.dao.PendingDeleteDao
import com.drdisagree.teledrive.data.local.database.TeleDriveDatabase
import com.drdisagree.teledrive.data.local.database.inImmediateTransaction
import com.drdisagree.teledrive.data.local.entity.FileEntity
import com.drdisagree.teledrive.data.local.entity.FilePartEntity
import com.drdisagree.teledrive.data.remote.telegram.ExtraFields
import com.drdisagree.teledrive.data.remote.telegram.IndexSnapshotFile
import com.drdisagree.teledrive.data.remote.telegram.ManifestCodec
import com.drdisagree.teledrive.data.remote.telegram.RemoteFileManifest
import com.drdisagree.teledrive.data.remote.telegram.RemoteFolderState
import com.drdisagree.teledrive.domain.model.BackupState
import com.drdisagree.teledrive.domain.model.FileCategory
import com.drdisagree.teledrive.domain.repository.SettingsRepository
import com.drdisagree.teledrive.domain.repository.SyncRepository
import com.drdisagree.teledrive.domain.repository.SyncStats
import java.io.File
import java.util.UUID
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * The chat is the source of truth for remote-backed files; after a local wipe this rebuilds the
 * whole drive.
 */
class SyncRepositoryImpl(
    private val telegramClient: TelegramClient,
    private val fileDao: FileDao,
    private val manifestCodec: ManifestCodec,
    private val pendingDeleteDao: PendingDeleteDao,
    private val filePartDao: FilePartDao,
    private val folderDao: FolderDao,
    private val folderPathResolver: FolderPathResolver,
    private val activeChannel: ActiveChannel,
    private val channelOwnership: ChannelOwnership,
    private val folderStateSynchronizer: FolderStateSynchronizer,
    private val folderMerger: FolderMerger,
    private val indexSnapshot: IndexSnapshot,
    private val publishScheduler: PublishScheduler,
    private val settingsRepository: SettingsRepository,
    private val database: TeleDriveDatabase,
    private val mediaMetadataExtractor: MediaMetadataExtractor
) : SyncRepository {

    private val _syncing = MutableStateFlow(false)
    override val syncing: Flow<Boolean> = _syncing

    private val _indexedSoFar = MutableStateFlow(0)
    override val indexedSoFar: Flow<Int> = _indexedSoFar

    // Guardian fix: held count, not a no-replay SharedFlow.
    // A prune that lands before the UI collects is still
    // announced; the UI acknowledges to clear it.
    private val _removalNotices = MutableStateFlow(0)
    override val removalNotices: Flow<Int> = _removalNotices

    override fun acknowledgeRemovalNotices() {
        _removalNotices.value = 0
    }
    private val syncMutex = Mutex()
    private val captionRepairsQueued = mutableSetOf<String>()

    // Remember how many pending rows this repository instance has already scheduled.
    // A new instance starts at zero so work left pending across an app restart is kicked once.
    private var lastScheduledPendingPublishCount = 0

    @Volatile
    private var lastFullSyncAt = 0L

    /** vc257: backup hook for files that arrived from another device. */
    @Volatile
    private var syncedFilesListener:
        (suspend (chatId: Long, fileIds: List<String>) -> Unit)? = null

    override fun setSyncedFilesListener(
        listener: (suspend (chatId: Long, fileIds: List<String>) -> Unit)?
    ) {
        syncedFilesListener = listener
    }

    private data class SyncOutcome(
        val result: AppResult<SyncStats>,
        val chatId: Long,
        val changedFileIds: List<String>
    )

    private suspend fun notifySyncedFiles(outcome: SyncOutcome) {
        val listener = syncedFilesListener ?: return
        if (outcome.changedFileIds.isEmpty()) return
        try {
            listener(outcome.chatId, outcome.changedFileIds)
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            SafeLog.w(TAG, "Synced-files listener failed", e)
        }
    }

    override suspend fun fullResync(): AppResult<SyncStats> =
        runSync(incremental = false)

    override suspend fun incrementalSync(): AppResult<SyncStats> =
        runSync(incremental = true)

    override suspend fun syncOnStart(): AppResult<SyncStats> {
        fileDao.repairBackedUpStates()
        return runSync(incremental = fileDao.fileCount(activeChannel.id()) > 0)
    }

    override suspend fun catchUpWithRemote(): AppResult<SyncStats>? {
        if (syncMutex.isLocked) return null
        val since = System.currentTimeMillis() - lastFullSyncAt
        if (since in 0 until CATCH_UP_INTERVAL_MS) return null
        return runSync(incremental = false, quiet = true)
    }

    private suspend fun runSync(
        incremental: Boolean,
        quiet: Boolean = false
    ): AppResult<SyncStats> {
        var outcome: SyncOutcome? = null
        val result = syncMutex.withLock {
            if (!quiet) {
                _syncing.value = true
                _indexedSoFar.value = 0
            }
            try {
                val syncOutcome = doSync(incremental, quiet)
                outcome = syncOutcome
                syncOutcome.result.also { result ->
                    if (!incremental && result is AppResult.Success) {
                        lastFullSyncAt = System.currentTimeMillis()
                    }
                    val pendingNow = fileDao.pendingPublishCount()
                    // Kick once when pending work first appears in this instance, including
                    // work left over from a previous process. Do not re-kick unchanged rows
                    // on every full resync.
                    if (pendingNow > lastScheduledPendingPublishCount) {
                        publishScheduler.kick()
                    }
                    lastScheduledPendingPublishCount = pendingNow
                }
            } catch (e: TelegramException) {
                AppResult.Failure(
                    if (e.isRateLimit) AppError.RateLimited(e.retryAfterSeconds ?: 0)
                    else AppError.TelegramError(e.code, e.message)
                )
            } finally {
                if (!quiet) _syncing.value = false
            }
        }
        // Outside the sync lock: the listener may enqueue backup work.
        outcome?.let { notifySyncedFiles(it) }
        return result
    }

    /**
     * vc257: full scan of one named main drive for Backup, reusing the
     * reconcile path. Never switches the active drive, never pulls
     * folder state or snapshots (no download-to-cache), and stops at
     * the next page boundary when [shouldContinue] goes false (Backup
     * Pause), reporting a partial result instead of a false proof.
     */
    override suspend fun syncChat(
        chatId: Long,
        shouldContinue: () -> Boolean
    ): AppResult<SyncStats> {
        // Wait for a foreground sync in slices so Backup Pause stays
        // fast instead of wedging behind a long active-drive scan.
        while (!syncMutex.tryLock()) {
            if (!shouldContinue()) {
                return AppResult.Success(
                    SyncStats(0, 0, 0, complete = false)
                )
            }
            delay(250.milliseconds)
        }
        var outcome: SyncOutcome? = null
        val result = try {
            try {
                val syncOutcome = doSync(
                    incremental = false,
                    quiet = true,
                    namedChatId = chatId,
                    shouldContinue = shouldContinue
                )
                outcome = syncOutcome
                syncOutcome.result
            } catch (e: TelegramException) {
                AppResult.Failure(
                    if (e.isRateLimit) AppError.RateLimited(e.retryAfterSeconds ?: 0)
                    else AppError.TelegramError(e.code, e.message)
                )
            }
        } finally {
            syncMutex.unlock()
        }
        outcome?.let { notifySyncedFiles(it) }
        return result
    }

    private suspend fun forgetChat(chatId: Long) {
        val removed = fileDao.deleteRemoteOnlyInChat(chatId)
        val detached = fileDao.detachChat(chatId)
        SafeLog.d(TAG, "Storage chat changed: dropped $removed, detached $detached")
    }

    private suspend fun doSync(
        incremental: Boolean,
        quiet: Boolean,
        namedChatId: Long? = null,
        shouldContinue: () -> Boolean = { true }
    ): SyncOutcome {
        val chatId: Long
        if (namedChatId != null) {
            // vc257 named main-drive scan: no active-drive switch, no
            // claiming unowned rows (they belong to the active drive),
            // no folder-state pull or snapshot download.
            chatId = namedChatId
        } else {
            val prefs = settingsRepository.preferences.first()
            chatId = telegramClient.ensureStorageChat(prefs.storageChatId)
            channelOwnership.claimUnowned(chatId)
            if (chatId != prefs.storageChatId) {
                prefs.storageChatId?.let { previous -> forgetChat(previous) }
                settingsRepository.update { it.copy(storageChatId = chatId) }
            }
        }

        var fromSnapshot = 0
        if (!incremental) {
            if (namedChatId == null) {
                if (folderDao.pendingPublishCount() > 0) publishScheduler.kick()
                runCatching { folderStateSynchronizer.pull() }
                    .onFailure { SafeLog.w(TAG, "Folder state pull failed", it) }
            }
            folderMerger.mergeDuplicates(chatId)
            runCatching { mergeDuplicateMessageRows(chatId) }
                .onFailure { SafeLog.w(TAG, "Message-row merge failed", it) }
            if (namedChatId == null) {
                if (folderDao.pendingPublishCount() > 0) publishScheduler.kick()
                if (fileDao.fileCount(chatId) == 0) {
                    fromSnapshot = applySnapshot(chatId, quiet)
                }
            }
        }

        val pendingDeletes = pendingDeleteDao.messageIdsIn(chatId).toSet()
        val mappedBeforeScan = if (incremental) {
            emptyMap()
        } else {
            fileDao.filesWithRemote().associate { it.id to it.messageId }
        }
        val folderCache = mutableMapOf<String, String?>()
        SafeLog.d(TAG, "Sync start chat=$chatId incremental=$incremental")
        var inserted = fromSnapshot
        var updated = 0
        var locked = 0
        val changedFileIds = LinkedHashSet<String>()
        val seenMessageIds = mutableSetOf<Long>()
        val channelDocuments = mutableListOf<RemoteDocument>()
        val snapshots = mutableListOf<RemoteDocument>()
        var fromMessageId = 0L
        var pages = 0
        // vc240 item 7: prune (finishSync partial=false) is only safe
        // when the scan PROVABLY reached the end of the channel. The
        // page cap and flood-wait retries used to exhaust the loop
        // and still prune every unseen row.
        var scanComplete = false

        var stoppedByCaller = false
        while (pages++ < MAX_PAGES) {
            // vc257: Backup Pause stops a named main scan at the next
            // page boundary; the result stays partial, never proof.
            if (!shouldContinue()) {
                stoppedByCaller = true
                break
            }
            val page = try {
                telegramClient.fetchDocuments(chatId, fromMessageId, PAGE_SIZE)
            } catch (e: TelegramException) {
                if (e.isRateLimit) {
                    // Flood wait in slices so Pause interrupts it fast.
                    var remainingMs = ((e.retryAfterSeconds ?: 5) + 1) * 1000L
                    while (remainingMs > 0 && shouldContinue()) {
                        val slice = minOf(250L, remainingMs)
                        delay(slice.milliseconds)
                        remainingMs -= slice
                    }
                    if (!shouldContinue()) {
                        stoppedByCaller = true
                        break
                    }
                    // A flood-wait retry is not a fetched page; it must
                    // not eat the page budget (vc240 item 7).
                    pages--
                    continue
                }
                throw e
            }
            SafeLog.d(TAG, "Sync page ${page.documents.size} documents")
            if (page.documents.isEmpty() && page.nextFromMessageId == 0L) {
                scanComplete = true
                break
            }

            var reachedKnown = false
            val known = existingForPage(page.documents)
            database.inImmediateTransaction {
                for (document in page.documents) {
                    seenMessageIds.add(document.messageId)
                    // Still in the chat, but a delete is owed for it.
                    if (document.messageId in pendingDeletes) continue
                    if (indexSnapshot.isSnapshot(document)) snapshots += document
                    if (isInternalDocument(document)) continue
                    channelDocuments += document
                    if (manifestCodec.isLocked(document.caption)) {
                        locked++
                        continue
                    }
                    if (incremental && !isNewToLocal(document, known)) {
                        reachedKnown = true
                        break
                    }
                    when (reconcile(document, folderCache, known)) {
                        ReconcileResult.INSERTED -> {
                            inserted++
                            if (!quiet) _indexedSoFar.value = inserted
                            known.manifests[document]?.fileId
                                ?.let { changedFileIds += it }
                        }

                        ReconcileResult.UPDATED -> {
                            updated++
                            known.manifests[document]?.fileId
                                ?.let { changedFileIds += it }
                        }

                        ReconcileResult.UNCHANGED -> Unit
                    }
                }
            }
            if (reachedKnown) {
                return SyncOutcome(
                    finishSync(
                        chatId, seenMessageIds, mappedBeforeScan,
                        inserted, updated, locked,
                        partial = true, complete = false
                    ),
                    chatId,
                    changedFileIds.toList()
                )
            }
            if (page.nextFromMessageId == 0L) {
                scanComplete = true
                break
            }
            if (page.nextFromMessageId == fromMessageId && fromMessageId != 0L) {
                // Paging made no progress; stop partial rather than spin.
                SafeLog.w(TAG, "Sync scan paging made no progress at $fromMessageId")
                break
            }
            fromMessageId = page.nextFromMessageId
        }

        if (!scanComplete) {
            SafeLog.w(
                TAG,
                "Sync scan incomplete after $pages pages " +
                    "stoppedByCaller=$stoppedByCaller; " +
                    "skipping prune and snapshot refresh"
            )
        }
        val result = finishSync(
            chatId, seenMessageIds, mappedBeforeScan, inserted, updated, locked,
            partial = syncIsPartial(incremental, scanComplete),
            complete = scanComplete
        )
        if (namedChatId == null && !incremental && scanComplete) {
            runCatching { indexSnapshot.refresh(chatId, channelDocuments, snapshots) }
                .onFailure { SafeLog.w(TAG, "Index snapshot refresh failed", it) }
        }
        return SyncOutcome(result, chatId, changedFileIds.toList())
    }

    private suspend fun applySnapshot(chatId: Long, quiet: Boolean): Int {
        val documents = runCatching { indexSnapshot.load(chatId) }
            .onFailure { SafeLog.w(TAG, "Index snapshot load failed", it) }
            .getOrNull()
            .orEmpty()
            .filter { !isInternalDocument(it) && !manifestCodec.isLocked(it.caption) }
        if (documents.isEmpty()) return 0
        val folderCache = mutableMapOf<String, String?>()
        var inserted = 0
        documents.sortedByDescending { it.messageId }.chunked(PAGE_SIZE).forEach { page ->
            val known = existingForPage(page)
            database.inImmediateTransaction {
                for (document in page) {
                    if (reconcile(document, folderCache, known) == ReconcileResult.INSERTED) {
                        inserted++
                    }
                }
            }
            if (!quiet) _indexedSoFar.value = inserted
        }
        SafeLog.d(TAG, "Index snapshot added $inserted files")
        return inserted
    }

    private suspend fun finishSync(
        chatId: Long,
        seenMessageIds: Set<Long>,
        mappedBeforeScan: Map<String, Long?>,
        inserted: Int,
        updated: Int,
        locked: Int,
        partial: Boolean,
        complete: Boolean = !partial
    ): AppResult<SyncStats> {
        var detached = 0
        // Locked files count as seen, so pruning needs no restored key. Uploads that finish
        // mid-scan are newer than the pages read.
        if (!partial) {
            val stale = fileDao.filesWithRemote().filter { entity ->
                val messageId = entity.messageId
                messageId != null && entity.chatId == chatId && messageId !in seenMessageIds &&
                        mappedBeforeScan[entity.id] == messageId
            }
            detached = detach(stale, provenGone = false)
        }
        SafeLog.d(TAG, "Sync done: +$inserted ~$updated -$detached, $locked locked")
        return AppResult.Success(
            SyncStats(inserted, updated, detached, locked, complete = complete)
        )
    }

    /**
     * vc259: a row whose message is proven gone from the channel
     * (permanent delete seen live, or a complete full scan that no
     * longer sees it) leaves its folder, counts and filters
     * (vc275: into Trash, recoverable — see detach). The old partition kept rows with a local copy as
     * detached local rows, so a trashed-then-deleted README with a
     * working copy stayed in its folder forever (5 items shown,
     * channel had 4). Only the database row goes; the file on disk
     * is never touched here, and pending uploads have no message id
     * yet, so they can never be in this set.
     */
    private suspend fun detach(
        stale: List<FileEntity>,
        provenGone: Boolean
    ): Int {
        if (provenGone) {
            // A permanent deletion seen live is proven: the row
            // leaves everywhere, Trash included (vc259).
            if (stale.isEmpty()) return 0
            database.inImmediateTransaction {
                stale.map { it.id }.chunked(400).forEach { batch ->
                    fileDao.deleteByIds(batch)
                }
            }
            return stale.size
        }
        // vc275 (Note 6): a complete scan no longer seeing a
        // message is NOT proof of deletion (the test-a.txt
        // vanish). Never hard-delete silently: the row leaves
        // its folder (vc259 guarantee kept) by moving to Trash
        // with its pre-trash folder recorded, recoverable and
        // restorable, and a removal notice is announced. Rows
        // already in Trash stay untouched (no repeat notice on
        // every sync). Every pruned row is logged so the next
        // vanish is provable from the log alone.
        val live = stale.filter { it.trashedAt == null }
        if (live.isEmpty()) return 0
        val now = System.currentTimeMillis()
        // Guardian fix: atomic trash + pendingPublish, or
        // reconciliation restores the old folder state from
        // the still-current manifest (FileDao contract).
        fileDao.moveToTrashAndMarkPendingPublish(
            live.map { it.id }, now
        )
        live.forEach { entity ->
            SafeLog.w(
                TAG,
                "Sync prune to Trash: id=${entity.id} " +
                    "name=${entity.name} messageId=${entity.messageId} " +
                    "chatId=${entity.chatId} folderId=${entity.folderId}"
            )
        }
        _removalNotices.value += live.size
        return live.size
    }

    /**
     * Collapses the duplicate rows the caption-less adoption churn accumulated:
     * several local rows bound to the SAME channel message, re-inserted pass after
     * pass because a label-less document could never be matched back to the row an
     * earlier pass created for it. Only rows sharing an exact message id are merged —
     * rows that merely share a content (unique) id are distinct messages, true
     * duplicate uploads, and stay distinct. The keeper is the most complete row: one
     * carrying a manifest baseline first, else the oldest created. Idempotent: once
     * merged, later full syncs find nothing to do. Rows bound to messages that have
     * since left the channel need no help from this sweep — [finishSync]'s prune
     * already removes a bound row whose message a full scan no longer sees (deleting
     * it when it has no local copy, detaching it when it has).
     */
    private suspend fun mergeDuplicateMessageRows(chatId: Long) {
        val duplicateGroups = fileDao.boundRowsInChat(chatId)
            .groupBy { it.messageId!! }
            .values.filter { it.size > 1 }
        var merged = 0
        if (duplicateGroups.isNotEmpty()) {
            database.inImmediateTransaction {
                for (rows in duplicateGroups) {
                    val keeper = rows.sortedWith(
                        compareBy(
                            { it.remoteBase == null },
                            { it.createdAt },
                            { it.addedAt },
                            { it.id }
                        )
                    ).first()
                    val losers = rows.filter { it.id != keeper.id }
                    filePartDao.deleteFor(losers.map { it.id })
                    fileDao.deleteByIds(losers.map { it.id })
                    merged += losers.size
                }
            }
        }
        SafeLog.d(TAG, "Message-row merge: collapsed $merged duplicate rows")
    }

    override suspend fun followRemoteChanges() {
        activeChannel.observe().filterNotNull().collectLatest { chatId ->
            runCatching { telegramClient.openChat(chatId) }
            try {
                ChangeBatcher(LIVE_BATCH_MS).run(telegramClient.messageChanges(chatId)) { updated, deleted ->
                    applyRemoteChanges(chatId, updated, deleted)
                }
            } finally {
                withContext(NonCancellable) { runCatching { telegramClient.closeChat(chatId) } }
            }
        }
    }

    /**
     * Only writes the local database, so applying another device's edit never publishes it back.
     */
    internal suspend fun applyRemoteChanges(
        chatId: Long,
        updated: Set<Long>,
        deleted: Set<Long>
    ) {
        val changedFileIds = LinkedHashSet<String>()
        syncMutex.withLock {
        try {
            val pendingDeletes = pendingDeleteDao.messageIdsIn(chatId).toSet()
            val documents = updated.sortedDescending()
                .filter { it !in pendingDeletes }
                .mapNotNull { telegramClient.getDocument(chatId, it) }

            if (documents.any { it.isFolderState() }) {
                runCatching { folderStateSynchronizer.pull() }
                    .onFailure { SafeLog.w(TAG, "Folder state pull failed", it) }
                if (folderDao.pendingPublishCount() > 0) publishScheduler.kick()
            }

            val files = documents.filter {
                !isInternalDocument(it) && !manifestCodec.isLocked(it.caption)
            }
            if (files.isNotEmpty()) {
                val repairsBefore = captionRepairsQueued.size
                val known = existingForPage(files)
                val folderCache = mutableMapOf<String, String?>()
                database.inImmediateTransaction {
                    files.forEach { document ->
                        if (reconcile(document, folderCache, known) !=
                            ReconcileResult.UNCHANGED
                        ) {
                            known.manifests[document]?.fileId
                                ?.let { changedFileIds += it }
                        }
                    }
                }
                if (
                    captionRepairsQueued.size > repairsBefore ||
                    fileDao.pendingPublishCount() > 0
                ) {
                    publishScheduler.kick()
                }
            }

            val gone = deleted - pendingDeletes
            if (gone.isNotEmpty()) {
                detach(
                    fileDao.filesWithRemote().filter {
                        it.chatId == chatId && it.messageId in gone
                    },
                    provenGone = true
                )
            }
        } catch (e: TelegramException) {
            SafeLog.w(TAG, "Applying remote changes failed: ${e.code}")
        }
        }
        // vc257: files arriving live from another device reach backup
        // through the same bounded, pause-aware listener as scans.
        if (changedFileIds.isNotEmpty()) {
            notifySyncedFiles(
                SyncOutcome(
                    AppResult.Success(SyncStats(0, 0, 0)),
                    chatId,
                    changedFileIds.toList()
                )
            )
        }
    }

    private fun RemoteDocument.isFolderState(): Boolean =
        fileName == RemoteFolderState.FILE_NAME || caption.startsWith(RemoteFolderState.MARKER)

    /** App-managed bookkeeping documents must never surface as user files. */
    private fun isInternalDocument(document: RemoteDocument): Boolean =
        document.fileName == RemoteFolderState.FILE_NAME ||
                document.fileName == KeyBackupCodec.BACKUP_FILE_NAME ||
                document.fileName == IndexSnapshotFile.FILE_NAME ||
                document.caption.startsWith(RemoteFolderState.MARKER) ||
                document.caption.startsWith(IndexSnapshotFile.MARKER) ||
                document.caption.startsWith(KEY_BACKUP_MARKER) ||
                document.caption.startsWith(ICON_MARKER)

    private fun isNewToLocal(document: RemoteDocument, known: KnownRows): Boolean {
        val existing = known.byUniqueId[document.uniqueFileId] ?: return true
        return existing.messageId != document.messageId
    }

    private suspend fun existingForPage(documents: List<RemoteDocument>): KnownRows {
        val manifests = documents.associateWith { manifestCodec.decode(it.caption) }
        val fileIds = manifests.values.mapNotNull { it?.fileId }.distinct()
        val uniqueIds = documents.map { it.uniqueFileId }.distinct()
        val byId = if (fileIds.isEmpty()) {
            emptyMap()
        } else {
            fileDao.byIds(fileIds).associateBy { it.id }
        }
        val byUniqueId = if (uniqueIds.isEmpty()) {
            emptyMap()
        } else {
            fileDao.byRemoteUniqueIds(uniqueIds).mapNotNull { entity ->
                entity.remoteUniqueId?.let { it to entity }
            }.toMap()
        }
        // Rows bound to the page's exact messages. Duplicate rows can share one
        // message id (the accumulated damage the merge sweep collapses); when they
        // do, a row carrying a manifest baseline wins the map slot, as it is the
        // most complete representative of the message.
        // vc191 S1: the map stays keyed by (chatId, messageId). Message ids
        // are per-chat — flattening to messageId alone let a row bound to a
        // message in one channel be matched to the same-numbered message in
        // another, and reconcile then re-stamped the row with the scanned
        // chat (the wrong-chatId shape behind the stuck 129).
        val byMessageId = documents.groupBy { it.chatId }
            .flatMap { (chatId, chatDocuments) ->
                fileDao.byMessageIds(chatId, chatDocuments.map { it.messageId }.distinct())
            }
            .sortedBy { it.remoteBase != null }
            .associateBy { it.chatId!! to it.messageId!! }
        val parts = if (fileIds.isEmpty()) emptyList() else filePartDao.partsOfAll(fileIds)
        return KnownRows(
            manifests = manifests,
            byId = byId,
            byUniqueId = byUniqueId,
            byMessageId = byMessageId,
            splitCounts = splitCounts(manifests.values, byId, parts),
            firstPartStored = parts.filter { it.partIndex == 0 }.map { it.fileId }.toSet()
        )
    }

    private fun splitCounts(
        manifests: Collection<RemoteFileManifest?>,
        byId: Map<String, FileEntity>,
        parts: List<FilePartEntity>
    ): Map<String, Int> {
        val counts = mutableMapOf<String, Int>()
        fun note(fileId: String, count: Int) {
            if (count > 1) counts[fileId] = maxOf(counts[fileId] ?: 0, count)
        }
        manifests.forEach { manifest ->
            if (manifest?.isPart == true) note(manifest.fileId, manifest.partCount)
        }
        byId.values.forEach { entity -> note(entity.id, entity.partCount) }
        parts.groupBy { it.fileId }
            .forEach { (fileId, stored) -> note(fileId, stored.maxOf { it.partIndex } + 1) }
        return counts
    }

    /**
     * A part 0 caption can lose its part fields; its siblings, part rows or recorded count still
     * prove the split.
     */
    private fun splitCountOfDamagedFirstPart(document: RemoteDocument, known: KnownRows): Int? {
        val manifest = known.manifests[document] ?: return null
        if (manifest.isPart) return null
        return known.splitCounts[manifest.fileId]
    }

    /**
     * Paths are only a fallback: two folders can share a name, and a trashed file must not recreate
     * its folder.
     */
    private suspend fun resolveFolder(
        manifest: RemoteFileManifest,
        cache: MutableMap<String, String?>,
        chatId: Long,
        messageId: Long
    ): String? {
        manifest.folderId?.let { id ->
            if (cache.containsValue(id)) return id
            if (folderPathResolver.exists(id, chatId)) {
                cache[manifest.folderPath] = id
                return id
            }
        }
        if (cache.containsKey(manifest.folderPath)) return cache[manifest.folderPath]
        val resolved = if (manifest.trashedAt != null) {
            folderPathResolver.resolveExisting(manifest.folderPath, chatId)
        } else {
            folderPathResolver.resolveExisting(manifest.folderPath, chatId)
                ?: folderPathResolver.resolveOrCreate(
                    manifest.folderPath,
                    manifest.folderId,
                    chatId = chatId
                ).also { created ->
                    // vc193 Item 1c: a blank path legitimately resolves to
                    // root (null) for root-level files; logging it on every
                    // full sync drowned the field logs in noise. Only a
                    // non-blank path that had to be recreated is news.
                    if (manifest.folderPath.isNotBlank()) {
                        SafeLog.d(
                            TAG,
                            "Message $messageId recreated its folder path as $created " +
                                    "(part ${manifest.partIndex} of ${manifest.partCount})"
                        )
                    }
                }
        }
        cache[manifest.folderPath] = resolved
        return resolved
    }

    private suspend fun reconcile(
        document: RemoteDocument,
        folderCache: MutableMap<String, String?>,
        known: KnownRows
    ): ReconcileResult {
        if (InFlightForwardedCopies.isRegistered(document.chatId, document.messageId)) {
            // A copy operation owns this message right now: it was forwarded moments
            // ago and is still caption-less, and the copy will either relabel and
            // record it or delete it. Adopting it here would file it as a stray root
            // duplicate of its source — the failure that once created ~200 stray
            // rows from a single copy. Leave it entirely alone for this pass.
            return ReconcileResult.UNCHANGED
        }
        val manifest = known.manifests[document]
        // A row bound to this exact message IS this document's row — the strongest
        // identity there is, and the only one a caption-less document can be matched
        // by reliably. Matching it first is what lets an adopted orphan settle after
        // one pass: the unique-id route below squeezes every row sharing a content
        // id into a single map entry and then refuses any row bound to a different
        // message, so an orphan whose content duplicates its source's could never
        // match the row a previous pass created for it and was re-inserted fresh,
        // with a new random id, on every pass forever.
        val indexedExisting = known.byMessageId[document.chatId to document.messageId]
            ?: manifest?.let { known.byId[it.fileId] }
            ?: known.byUniqueId[document.uniqueFileId]?.takeIf { row ->
                // A row bound to a different live message is a duplicate upload of the
                // same content (both messages share a Telegram unique id), not this
                // document's row. Claiming it deletes the twin's row and rewrites both
                // rows on every sync, forever. Only adopt a unique-id match when it is
                // unbound or bound to this very message (a re-registered upload).
                // vc191 S1: the binding is the (chatId, messageId) PAIR — the
                // same message number in another chat is a different message.
                (row.messageId == null || row.messageId == document.messageId) &&
                    (row.chatId == null || row.chatId == document.chatId)
            }
        // existingForPage() is read before the page transaction begins. A user can move a
        // file in that gap. Re-read the current row inside the transaction so pendingPublish
        // and the latest folderId cannot be lost to the older sync snapshot.
        val existing = indexedExisting?.let { indexed ->
            fileDao.byId(indexed.id) ?: indexed
        }

        // vc191 S1: a row already bound to a message in ANOTHER chat is that
        // chat's file, however it was matched (manifest id / unique id).
        // Rebuilding it from this document would re-stamp its chatId with
        // this chat — the exact wrong-address rewrite behind the stuck
        // restore queue. The publish self-heal is the one sanctioned
        // re-pointer, and it demands caption proof.
        //
        // vc193 Item 1c: S1 PRESERVED such rows untouched, forever — the
        // field DB's cross-chat-tangled rows survived every sync and stayed
        // loaded traps for the folder / Preview / trash seams. Repair
        // instead, in the safe direction only: never re-point the row at
        // this document (that would be stealing it on suspicion), but clear
        // its stale remote binding with the same partition finishSync's
        // prune applies — a row with a local copy is detached (local row
        // intact, binding cleared, so a later pass can re-home it by
        // manifest identity); a remote-only row is removed (a later pass
        // re-indexes the scanned chat's own document fresh). A row with a
        // publish in flight is exempt: the self-heal owns it and detaching
        // would strand the publish.
        if (existing != null && existing.chatId != null &&
            existing.chatId != document.chatId && existing.messageId != null
        ) {
            if (existing.pendingPublish) {
                SafeLog.w(
                    TAG,
                    "Reconcile skipped file ${existing.id}: bound to chat " +
                        "${existing.chatId} message ${existing.messageId}, document is in " +
                        "chat ${document.chatId}; publish in flight, preserving the row"
                )
                return ReconcileResult.UNCHANGED
            }
            SafeLog.w(
                TAG,
                "Reconcile repairing file ${existing.id}: bound to chat " +
                    "${existing.chatId} message ${existing.messageId}, document is in " +
                    "chat ${document.chatId}; clearing the stale remote binding"
            )
            // Inline the detach() partition rather than calling detach():
            // reconcile already runs inside the caller's transaction, and
            // detach() would open a nested one.
            if (existing.localPath == null) {
                fileDao.deleteByIds(listOf(existing.id))
            } else {
                fileDao.detachRemote(existing.id)
            }
            return ReconcileResult.UPDATED
        }

        val publishedBase = FileBase.fromText(existing?.remoteBase)
        val incomingBase = manifest?.let { FileBase.of(it) }
        val currentBase = existing?.let { FileBase.of(it) }

        val stalePublishedManifest = existing != null &&
            !existing.pendingPublish &&
            publishedBase != null &&
            incomingBase != null &&
            incomingBase != publishedBase &&
            // vc259: the row already matches the published baseline, so
            // an older differing manifest is a delayed pre-edit event,
            // not news. (This compared !=, which let exactly that stale
            // caption revert a published move/trash.)
            currentBase == publishedBase &&
            manifest.modifiedAt < existing.modifiedAt
        if (stalePublishedManifest) {
            // A delayed Telegram update can deliver the pre-move caption after the local
            // publish succeeded. Ignore the stale remote event; a genuine local delta is
            // protected by its own pendingPublish marker, set atomically by every writer.
            return ReconcileResult.UNCHANGED
        }

        val damagedSplitCount = splitCountOfDamagedFirstPart(document, known)
        if (manifest != null && manifest.isPart) {
            recordPart(document, manifest)
        } else if (manifest != null && damagedSplitCount != null &&
            manifest.fileId !in known.firstPartStored
        ) {
            recordPart(
                document,
                FileParts.asFirstPart(
                    manifest, damagedSplitCount,
                    // Encrypted document size is sealed size,
                    // not plain: never record it as plainSize.
                    recordedPartSize = if (manifest.encrypted) {
                        null
                    } else {
                        document.sizeBytes
                            .takeIf { it in 1 until manifest.sizeBytes }
                    }
                )
            )
        }
        val queueCaptionRepair = manifest != null && damagedSplitCount != null &&
                existing?.pendingPublish != true && captionRepairsQueued.add(manifest.fileId)

        val laterPart = manifest != null && manifest.isPart && manifest.partIndex != 0
        if (laterPart && existing != null) return ReconcileResult.UNCHANGED

        // vc259: a local edit whose pendingPublish marker was missed
        // (row differs from the published baseline, marker clear) is
        // still a local edit: keep it and re-mark it for publish
        // instead of letting the still-current manifest revert it —
        // a trashed file reappearing in its folder was this shape.
        val recoveredLocalEdit = existing != null && !existing.pendingPublish &&
            publishedBase != null && currentBase != publishedBase &&
            incomingBase == publishedBase
        val local = existing?.takeIf { it.pendingPublish || recoveredLocalEdit }
        val hasPendingLocalMoveWithoutBaseline = local != null &&
            existing?.remoteBase.isNullOrBlank() &&
            manifest != null &&
            local.folderId != manifest.folderId
        val choice = FieldChoice(
            local = local?.let { FileBase.of(it) },
            remote = manifest?.let { FileBase.of(it) },
            base = FileBase.fromText(existing?.remoteBase),
            localIsNewer = local != null &&
                (manifest == null || local.modifiedAt >= manifest.modifiedAt)
        )

        val folderId = when {
            local != null && (
                hasPendingLocalMoveWithoutBaseline ||
                    choice.keepsLocal { it.folderId }
                ) ->
                local.folderId ?: local.preTrashFolderId

            manifest == null -> existing?.folderId
            laterPart -> manifest.folderId?.takeIf {
                folderPathResolver.exists(it, document.chatId)
            } ?: existing?.folderId
            // An unresolved folder reference must not silently demote a file
            // that already has a folder to the root listing: when the manifest
            // actually names a folder but resolution fails (e.g. a trashed
            // manifest whose path no longer resolves), keep the current
            // placement. A manifest that names no folder legitimately means
            // root, and a remote move back to root must still apply.
            else -> resolveFolder(manifest, folderCache, document.chatId, document.messageId)
                ?: existing?.folderId?.takeIf {
                    // vc193 Item 1c: the fallback must pass the same existence
                    // check the laterPart branch applies — an existing folderId
                    // naming a folder that is gone (or owned by another chat)
                    // is unresolved, not a placement: keeping it would leave
                    // the row pointing at a ghost folder no listing can reach.
                    (manifest.folderId != null || manifest.folderPath.isNotBlank()) &&
                        folderPathResolver.exists(it, document.chatId)
                }
        }
        val folderTrashedAt = folderId?.let { folderDao.byId(it)?.trashedAt }

        val name = local?.name?.takeIf { choice.keepsLocal { it.name } }
            ?: manifest?.name ?: existing?.name
            ?: document.fileName.ifBlank { "file-${document.messageId}" }
        // Telegram can label arbitrary uploaded documents as application/octet-stream.
        // A manifest or Telegram MIME value that is generic must not hide a known extension:
        // otherwise valid audio/video/image files are indexed as OTHER and never reach their
        // native preview path.
        val mime = MimeTypes.resolve(name, manifest?.mimeType, document.mimeType)

        // vc190 Note 3: a remote file cannot be probed, so the resolved MIME
        // stands — UNLESS this row already has a local copy on disk. Then the
        // container itself is the ground truth: probe it and correct an
        // MP4-family audio stamp that hides a video track. Without this, every
        // sync would re-stamp AUDIO over a locally healed row. Rows with no
        // local copy keep the manifest/document classification until a copy
        // arrives (download or backup registration probes it then).
        val localProbe = if (FileCategory.fromMimeType(mime) == FileCategory.AUDIO) {
            existing?.localPath
                ?.let { path -> File(path).takeIf { it.isFile } }
                ?.let { file ->
                    runCatching { mediaMetadataExtractor.extract(file, mime) }.getOrNull()
                }
        } else {
            null
        }
        val (effectiveMime, effectiveCategory) =
            MediaClassification.correct(mime, localProbe?.hasVideoTrack)

        val now = System.currentTimeMillis()
        val trashedAt = when {
            local != null && choice.keepsLocal { it.trashedAt } -> local.trashedAt
            manifest != null && choice.remoteChanged { it.trashedAt } ->
                manifest.trashedAt ?: folderTrashedAt

            else -> manifest?.trashedAt ?: folderTrashedAt ?: existing?.trashedAt
        }
        // The baseline is the published state as this client understands it. When the
        // manifest was adopted and its folderId names a folder that no longer exists
        // here (merged away), resolveFolder adopted the file into the surviving folder
        // by path — recording the raw dead id as the baseline would diverge from the
        // adopted row forever and read as an unpublished local move. With a local edit
        // in flight the baseline stays the raw published state: the recovery check and
        // the outbox keep measuring the edit against what is actually on Telegram.
        val adoptedBase = manifest?.let { published ->
            val base = FileBase.of(published)
            if (local != null) {
                base
            } else {
                base.copy(
                    folderId = if (trashedAt != null) {
                        folderId ?: existing?.preTrashFolderId
                    } else {
                        folderId
                    }
                )
            }
        }
        val entity = FileEntity(
            id = manifest?.fileId ?: existing?.id ?: UUID.randomUUID().toString(),
            folderId = if (trashedAt != null) null else folderId,
            name = name,
            sizeBytes = manifest?.sizeBytes ?: document.sizeBytes,
            mimeType = effectiveMime,
            category = effectiveCategory,
            localPath = existing?.localPath,
            contentHash = manifest?.contentHash ?: existing?.contentHash,
            chatId = document.chatId,
            messageId = document.messageId,
            remoteFileId = document.remoteFileId,
            remoteUniqueId = document.uniqueFileId,
            backupState = BackupState.BACKED_UP,
            isHidden = local?.isHidden?.takeIf { choice.keepsLocal { it.hidden } }
                ?: manifest?.hidden ?: existing?.isHidden ?: false,
            isArchived = local?.isArchived?.takeIf { choice.keepsLocal { it.archived } }
                ?: manifest?.archived ?: existing?.isArchived ?: false,
            isFavorite = local?.isFavorite?.takeIf { choice.keepsLocal { it.favorite } }
                ?: manifest?.favorite ?: existing?.isFavorite ?: false,
            isAvailableOffline = existing?.isAvailableOffline == true,
            isEncrypted = manifest?.encrypted
                ?: manifestCodec.isEncryptedManifest(document.caption),
            width = manifest?.width ?: document.width ?: existing?.width ?: localProbe?.width,
            height = manifest?.height ?: document.height ?: existing?.height ?: localProbe?.height,
            // Telegram's own duration fills the gap for files
            // uploaded outside the app (2026-12-24).
            durationMs = manifest?.durationMs ?: document.durationMs
                ?: existing?.durationMs ?: localProbe?.durationMs,
            trashedAt = trashedAt,
            preTrashFolderId = if (trashedAt != null) {
                folderId ?: existing?.preTrashFolderId
            } else {
                existing?.preTrashFolderId
            },
            pendingPublish = existing?.pendingPublish == true || recoveredLocalEdit ||
                queueCaptionRepair,
            createdAt = manifest?.createdAt ?: existing?.createdAt
            ?: (document.dateSeconds * 1000L),
            modifiedAt = maxOf(
                local?.modifiedAt ?: Long.MIN_VALUE,
                manifest?.modifiedAt ?: Long.MIN_VALUE,
                existing?.modifiedAt ?: Long.MIN_VALUE
            ).let { latest ->
                if (latest == Long.MIN_VALUE) document.dateSeconds * 1000L else latest
            },
            addedAt = existing?.addedAt ?: now,
            partCount = damagedSplitCount ?: manifest?.partCount ?: existing?.partCount ?: 0,
            iconFileId = manifest?.iconFileId ?: existing?.iconFileId,
            manifestExtra = if (manifest != null) {
                ExtraFields.toText(manifest.extra)
            } else {
                existing?.manifestExtra
            },
            remoteBase = adoptedBase?.toText() ?: existing?.remoteBase
        )

        if (laterPart) {
            fileDao.upsert(
                entity.copy(
                    chatId = null,
                    messageId = null,
                    remoteFileId = null,
                    remoteUniqueId = null
                )
            )
            return ReconcileResult.INSERTED
        }

        return when {
            existing == null -> {
                fileDao.upsert(entity)
                ReconcileResult.INSERTED
            }

            existing.id != entity.id -> {
                fileDao.deleteByIds(listOf(existing.id))
                fileDao.upsert(entity)
                ReconcileResult.UPDATED
            }

            existing != entity.keepingRemoteIdOf(existing) -> {
                fileDao.upsert(entity)
                ReconcileResult.UPDATED
            }

            else -> ReconcileResult.UNCHANGED
        }
    }

    private fun FileEntity.keepingRemoteIdOf(existing: FileEntity): FileEntity =
        if (remoteUniqueId != null && remoteUniqueId == existing.remoteUniqueId) {
            copy(remoteFileId = existing.remoteFileId)
        } else {
            this
        }

    private suspend fun recordPart(document: RemoteDocument, manifest: RemoteFileManifest) {
        val existing = filePartDao.byPart(manifest.fileId, manifest.partIndex)
        val sameRemotePart = existing != null &&
                existing.chatId == document.chatId &&
                existing.messageId == document.messageId &&
                existing.remoteUniqueId == document.uniqueFileId
        filePartDao.upsert(
            FilePartEntity(
                fileId = manifest.fileId,
                partIndex = manifest.partIndex,
                chatId = document.chatId,
                messageId = document.messageId,
                remoteFileId = document.remoteFileId,
                remoteUniqueId = document.uniqueFileId,
                plainOffset = manifest.partOffset,
                plainSize = manifest.partSize,
                storedSize = document.sizeBytes,
                uploadedAt = document.dateSeconds * 1000L,
                plainHash = manifest.partHash ?: existing?.plainHash?.takeIf { sameRemotePart }
            )
        )
    }

    companion object {
        private const val TAG = "SyncRepository"
        private const val KEY_BACKUP_MARKER = "#teledrive-keybackup"
        private const val ICON_MARKER = "#teledrive-icon"
        private const val PAGE_SIZE = 100
        private const val MAX_PAGES = 2000
        private const val CATCH_UP_INTERVAL_MS = 60_000L
        private const val LIVE_BATCH_MS = 2_000L
    }
}


/**
 * vc240 item 7: a sync may prune only after a complete full scan.
 * Incremental scans and cap/flood-truncated scans are partial.
 */
internal fun syncIsPartial(incremental: Boolean, scanComplete: Boolean): Boolean =
    incremental || !scanComplete
