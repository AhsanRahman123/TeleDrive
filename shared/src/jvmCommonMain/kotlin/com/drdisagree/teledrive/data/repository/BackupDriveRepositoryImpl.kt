package com.drdisagree.teledrive.data.repository

import com.drdisagree.teledrive.core.common.SafeLog
import com.drdisagree.teledrive.core.telegram.TelegramClient
import com.drdisagree.teledrive.core.telegram.TelegramException
import com.drdisagree.teledrive.data.local.dao.BackupLinkDao
import com.drdisagree.teledrive.data.local.dao.BackupOutboxDao
import com.drdisagree.teledrive.data.local.dao.BackupQueueStateDao
import com.drdisagree.teledrive.data.local.dao.FileDao
import com.drdisagree.teledrive.data.local.dao.FilePartDao
import com.drdisagree.teledrive.data.local.dao.StorageChannelDao
import com.drdisagree.teledrive.data.local.entity.BackupLinkEntity
import com.drdisagree.teledrive.data.local.entity.BackupLinkPartEntity
import com.drdisagree.teledrive.data.local.entity.BackupOutboxEntity
import com.drdisagree.teledrive.data.local.entity.BackupQueueStateEntity
import com.drdisagree.teledrive.data.local.entity.FileEntity
import com.drdisagree.teledrive.data.local.entity.FilePartEntity
import com.drdisagree.teledrive.data.local.entity.StorageChannelEntity
import com.drdisagree.teledrive.data.remote.telegram.ManifestCodec
import com.drdisagree.teledrive.data.remote.telegram.RemoteFileManifest
import com.drdisagree.teledrive.domain.model.BackupState
import com.drdisagree.teledrive.domain.repository.AdoptResult
import com.drdisagree.teledrive.domain.repository.BackupDriveInfo
import com.drdisagree.teledrive.domain.repository.BackupDriveRepository
import com.drdisagree.teledrive.domain.repository.BackupLinkInfo
import com.drdisagree.teledrive.domain.repository.BackupQueueState
import java.util.UUID
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * vc250 Backup Drives engine (Pranto design 2026-12-18).
 *
 * Light index only: a clone is a forwarded message in the backup channel plus
 * one [BackupLinkEntity] row. Backup channels are never history-synced, never
 * opened, never searched except the one caption probe that adopts an existing
 * forwarded copy instead of re-copying it. Delete is per-channel and never
 * enqueues anything: there is no delete job type.
 */
class BackupDriveRepositoryImpl(
    private val telegramClient: TelegramClient,
    private val channelDao: StorageChannelDao,
    private val fileDao: FileDao,
    private val filePartDao: FilePartDao,
    private val linkDao: BackupLinkDao,
    private val outboxDao: BackupOutboxDao,
    private val queueStateDao: BackupQueueStateDao,
    private val manifestCodec: ManifestCodec,
    private val folderPathResolver: FolderPathResolver,
    private val activeChannel: ActiveChannel? = null
) : BackupDriveRepository {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val queueState = MutableStateFlow(BackupQueueState(paused = true))
    private val drainMutex = Mutex()
    @Volatile private var drainJob: Job? = null
    // vc251: start paused until durable state is read, so a stale queue
    // can never drain (or edit a caption) before quarantine/heal runs.
    @Volatile private var paused = true
    @Volatile private var quarantined = false
    @Volatile private var healMessage: String? = null
    @Volatile private var initialized = false

    init {
        scope.launch { initialize() }
    }

    /**
     * vc251 first-launch quarantine. On the first vc251 launch with a
     * pre-existing backup queue/index (the vc250 failure shape), heal
     * locally BEFORE any backup network work: dedupe jobs, drop jobs
     * whose link is already DONE, terminal-fail exhausted jobs, adopt
     * can't-edit links as-is, then stay Paused with a truthful summary
     * until the user explicitly resumes/syncs. No file, channel or
     * copy is deleted and nothing is re-copied here.
     */
    private suspend fun initialize() {
        runCatching {
            val stored = queueStateDao.current()
            if (stored == null) {
                val pendingBefore = outboxDao.count()
                val linksBefore = linkDao.totalCount()
                if (pendingBefore > 0) {
                    val (removed, kept) = healStaleQueue()
                    paused = true
                    quarantined = true
                    healMessage = "Old backup queue cleaned: $removed stale " +
                        "job${if (removed == 1) "" else "s"} removed, $kept kept. " +
                        "Nothing was copied or deleted. " +
                        "Press Resume or Sync now to continue."
                    queueStateDao.upsert(
                        BackupQueueStateEntity(
                            paused = true,
                            healedAt = System.currentTimeMillis(),
                            healMessage = healMessage,
                            updatedAt = System.currentTimeMillis()
                        )
                    )
                    SafeLog.w(
                        TAG,
                        "vc251 quarantine healed pendingBefore=$pendingBefore " +
                            "removed=$removed kept=$kept paused=true"
                    )
                } else {
                    paused = false
                    queueStateDao.upsert(
                        BackupQueueStateEntity(
                            paused = false,
                            healedAt = System.currentTimeMillis(),
                            updatedAt = System.currentTimeMillis()
                        )
                    )
                    SafeLog.w(TAG, "vc251 queue state initialized paused=false links=$linksBefore")
                }
            } else {
                paused = stored.paused
                quarantined = stored.paused && stored.healMessage != null
                healMessage = stored.healMessage
                SafeLog.w(
                    TAG,
                    "vc251 queue state restored paused=$paused quarantined=$quarantined"
                )
            }
        }.onFailure {
            // Fail closed: stay paused rather than drain an unknown queue.
            paused = true
            SafeLog.w(TAG, "vc251 queue init failed; staying paused", it)
        }
        initialized = true
        publishQueueState()
        if (!paused) {
            // Hooks that fired during startup remembered PENDING links
            // instead of queueing; queue them now that state is known.
            runCatching { requeuePendingLinks() }
            if (outboxDao.count() > 0) kickDrain()
        }
    }

    /** Local-only heal; returns (removed, kept) job counts. */
    private suspend fun healStaleQueue(): Pair<Int, Int> {
        val jobs = outboxDao.all()
        val seen = HashSet<Pair<String, Long>>()
        var removed = 0
        var kept = 0
        for (job in jobs) {
            val key = job.sourceFileId to job.backupChatId
            val link = linkDao.byKey(job.sourceFileId, job.backupChatId)
            val stale = !seen.add(key) ||
                link?.state == BackupLinkEntity.STATE_DONE ||
                job.attempts >= MAX_ATTEMPTS
            if (stale) {
                outboxDao.deleteById(job.id)
                removed++
                if (link != null && job.attempts >= MAX_ATTEMPTS &&
                    link.state != BackupLinkEntity.STATE_DONE
                ) {
                    linkDao.upsert(
                        link.copy(
                            state = BackupLinkEntity.STATE_FAILED,
                            updatedAt = System.currentTimeMillis()
                        )
                    )
                }
            } else {
                kept++
            }
        }
        // Links stuck on a can't-edit error with a clone already in
        // place are backed up as-is; never edit that caption again.
        for (link in linkDao.byState(BackupLinkEntity.STATE_PENDING)) {
            if (link.cloneMessageId != null && isCantEditMessage(link.lastError)) {
                linkDao.upsert(
                    link.copy(
                        state = BackupLinkEntity.STATE_DONE,
                        captionEditable = false,
                        lastError = null,
                        updatedAt = System.currentTimeMillis()
                    )
                )
            }
        }
        return removed to kept
    }

    private fun publishQueueState() {
        queueState.value = queueState.value.copy(
            paused = paused,
            quarantined = quarantined,
            healMessage = healMessage
        )
    }

    private suspend fun persistQueueState() {
        queueStateDao.upsert(
            BackupQueueStateEntity(
                paused = paused,
                healedAt = queueStateDao.current()?.healedAt
                    ?: System.currentTimeMillis(),
                healMessage = healMessage,
                updatedAt = System.currentTimeMillis()
            )
        )
        publishQueueState()
    }

    override fun observeQueue(): Flow<BackupQueueState> =
        combine(queueState, outboxDao.observeCount()) { state, pending ->
            state.copy(pending = pending)
        }

    override fun observeBackupDrives(): Flow<List<BackupDriveInfo>> = observeDrives(backup = true)
    override fun observeMainDrives(): Flow<List<BackupDriveInfo>> = observeDrives(backup = false)

    private fun observeDrives(backup: Boolean): Flow<List<BackupDriveInfo>> =
        combine(
            channelDao.observeAll(),
            linkDao.observeAll(),
            outboxDao.observeAll(),
            fileDao.observeBoundCountsByChat()
        ) { channels, links, jobs, counts ->
            val byId = channels.associateBy { it.chatId }
            channels
                .filter { (it.kind == StorageChannelEntity.KIND_BACKUP) == backup }
                .map { channel ->
                    val mainChatId = if (backup) channel.backupOfChatId else channel.chatId
                    BackupDriveInfo(
                        chatId = channel.chatId,
                        title = channel.title,
                        backupOfChatId = channel.backupOfChatId,
                        backupOfTitle = channel.backupOfChatId?.let { byId[it]?.title },
                        linkedFiles = links.count {
                            it.backupChatId == channel.chatId &&
                                it.state == BackupLinkEntity.STATE_DONE &&
                                (mainChatId == null || it.sourceChatId == mainChatId)
                        },
                        mainFiles = mainFileCount(
                            main = mainChatId?.let { byId[it] },
                            localCount = counts.firstOrNull {
                                it.chatId == mainChatId
                            }?.count ?: 0
                        ),
                        pendingJobs = jobs.filter { it.backupChatId == channel.chatId }
                            .distinctBy { it.sourceFileId }.size,
                        failedJobs = links.count {
                            it.backupChatId == channel.chatId &&
                                it.state == BackupLinkEntity.STATE_FAILED
                        },
                        accessState = channel.backupAccess,
                        accessReason = channel.backupAccessReason
                    )
                }
        }

    /**
     * vc251 truthful main count: the local index when it has rows, else
     * the remote document count from discovery, else 0 only when the
     * drive was opened (indexed) and proved empty, else null = not
     * counted yet. Unknown must never render as 0 / caught up.
     */
    private fun mainFileCount(
        main: StorageChannelEntity?,
        localCount: Int
    ): Int? = when {
        localCount > 0 -> localCount
        main == null -> null
        main.remoteFileCount > 0 -> main.remoteFileCount
        main.lastOpenedAt > 0 -> 0
        else -> null
    }

    override fun observeDestinationDrives(): Flow<List<BackupDriveInfo>> =
        channelDao.observeAll().map { channels ->
            val byId = channels.associateBy { it.chatId }
            channels.map { channel ->
                BackupDriveInfo(
                    chatId = channel.chatId,
                    title = channel.title,
                    backupOfChatId = channel.backupOfChatId,
                    backupOfTitle = channel.backupOfChatId?.let { byId[it]?.title },
                    linkedFiles = 0,
                    mainFiles = null,
                    pendingJobs = 0,
                    failedJobs = 0
                )
            }
        }

    override fun observeLinks(backupChatId: Long): Flow<List<BackupLinkInfo>> =
        linkDao.observeForBackup(backupChatId).map { links ->
            links.sortedBy { it.folderPath + it.name }.map {
                BackupLinkInfo(
                    sourceFileId = it.sourceFileId,
                    name = it.name,
                    folderPath = it.folderPath,
                    sizeBytes = it.sizeBytes,
                    state = it.state,
                    orphaned = it.state == BackupLinkEntity.STATE_ORPHANED
                )
            }
        }

    override suspend fun adoptExisting(): AdoptResult {
        val found = runCatching { telegramClient.listAdoptableBackupChannels() }
            .getOrDefault(emptyList())
        val channels = channelDao.all()
        val mains = channels.filter { it.kind != StorageChannelEntity.KIND_BACKUP }
        var adopted = 0
        var needsAttention = 0
        // vc251: register EVERY found backup first. vc250 awaited a
        // whole-drive syncNow inside this loop, so the first large main
        // (Drive 1, 2294 files) blocked registration of every backup
        // sorted after it — only 4 of 12 ever appeared and the Adopt
        // spinner never finished. Queueing happens after, in the
        // background, and only when the queue is not paused.
        val toSync = mutableListOf<Long>()
        for (info in found) {
            if (info.chatId == activeChannel?.id()) continue // never convert active drive
            val existing = channelDao.byId(info.chatId)
            val main = matchMain(info.title, mains)
            val access = if (info.accessible) {
                StorageChannelEntity.ACCESS_OK
            } else {
                StorageChannelEntity.ACCESS_NEEDS_ATTENTION
            }
            if (existing == null) {
                channelDao.upsert(
                    StorageChannelEntity(
                        chatId = info.chatId,
                        title = info.title,
                        kind = StorageChannelEntity.KIND_BACKUP,
                        backupOfChatId = main?.chatId,
                        addedAt = System.currentTimeMillis(),
                        lastOpenedAt = System.currentTimeMillis(),
                        backupAccess = access,
                        backupAccessReason = info.accessReason
                    )
                )
            } else {
                channelDao.setKind(
                    info.chatId,
                    StorageChannelEntity.KIND_BACKUP,
                    main?.chatId ?: existing.backupOfChatId
                )
                channelDao.setTitle(info.chatId, info.title)
                channelDao.setBackupAccess(info.chatId, access, info.accessReason)
            }
            if (existing?.kind != StorageChannelEntity.KIND_BACKUP) {
                // Light index: drop any heavy history index for this chat.
                runCatching {
                    channelDao.deleteFiles(info.chatId)
                    channelDao.deleteFolders(info.chatId)
                }
                adopted++
            }
            if (!info.accessible) {
                needsAttention++
            } else if (main != null) {
                toSync += info.chatId
            }
        }
        SafeLog.w(
            TAG,
            "vc251 adopt found=${found.size} adopted=$adopted " +
                "needsAttention=$needsAttention paused=$paused"
        )
        if (!paused && toSync.isNotEmpty()) {
            scope.launch {
                for (chatId in toSync) {
                    if (paused) break
                    runCatching { enqueueDrive(chatId) }
                }
                kickDrain()
            }
        }
        return AdoptResult(
            found = found.size,
            adopted = adopted,
            needsAttention = needsAttention
        )
    }

    private fun matchMain(
        backupTitle: String,
        mains: List<StorageChannelEntity>
    ): StorageChannelEntity? {
        val label = backupTitle.removePrefix("TeleDrive").trim()
            .replace(Regex("""\s+Backup\s+\d+$"""), "").trim()
        return mains.firstOrNull {
            it.title.removePrefix("TeleDrive").trim().equals(label, ignoreCase = true)
        }
    }

    override suspend fun createBackupDrive(mainChatId: Long): Long? {
        val main = channelDao.byId(mainChatId) ?: return null
        val existing = channelDao.all().count {
            it.kind == StorageChannelEntity.KIND_BACKUP && it.backupOfChatId == mainChatId
        }
        val label = main.title.removePrefix("TeleDrive").trim()
        val title = "TeleDrive ${label.ifEmpty { "Drive" }} Backup ${existing + 1}"
        val created = telegramClient.createBackupChannel(title)
        channelDao.upsert(
            StorageChannelEntity(
                chatId = created.chatId,
                title = created.title,
                kind = StorageChannelEntity.KIND_BACKUP,
                backupOfChatId = mainChatId,
                addedAt = System.currentTimeMillis(),
                lastOpenedAt = System.currentTimeMillis()
            )
        )
        syncNow(created.chatId)
        return created.chatId
    }

    override suspend fun syncNow(backupChatId: Long) {
        val backup = channelDao.byId(backupChatId) ?: return
        if (backup.backupAccess == StorageChannelEntity.ACCESS_NEEDS_ATTENTION) {
            SafeLog.w(TAG, "vc251 sync skipped needs-attention backup")
            return
        }
        // Explicit user action: clears pause/quarantine.
        if (paused || quarantined) {
            paused = false
            quarantined = false
            healMessage = null
            persistQueueState()
            SafeLog.w(TAG, "vc251 sync-now cleared pause/quarantine")
        }
        enqueueDrive(backupChatId)
        kickDrain()
    }

    /** Batch-queue one backup drive; idempotent and pause-aware. */
    private suspend fun enqueueDrive(backupChatId: Long) {
        val backup = channelDao.byId(backupChatId) ?: return
        val mainChatId = backup.backupOfChatId ?: return
        val files = fileDao.boundRowsInChat(mainChatId)
            .filter { it.messageId != null && it.trashedAt == null }
        enqueueAll(files, backupChatId)
    }

    override suspend fun enqueueForFile(fileId: String) {
        val file = fileDao.byId(fileId) ?: return
        val chatId = file.chatId ?: return
        if (file.messageId == null) return
        val source = channelDao.byId(chatId) ?: return
        if (source.kind == StorageChannelEntity.KIND_BACKUP) return // never clone a clone
        val backups = channelDao.all().filter {
            it.kind == StorageChannelEntity.KIND_BACKUP && it.backupOfChatId == chatId &&
                it.backupAccess != StorageChannelEntity.ACCESS_NEEDS_ATTENTION
        }
        if (backups.isEmpty()) return
        for (backup in backups) {
            if (paused) {
                // vc251: Pause halts pending growth. Remember the link
                // as PENDING; Resume re-queues it. No outbox row is
                // added while paused.
                rememberPendingLink(file, backup.chatId)
            } else {
                enqueue(file, backup.chatId)
            }
        }
        if (!paused) kickDrain()
    }

    private suspend fun rememberPendingLink(file: FileEntity, backupChatId: Long) {
        val link = linkDao.byKey(file.id, backupChatId)
        if (link?.state == BackupLinkEntity.STATE_DONE &&
            link.contentHash == file.contentHash && link.sizeBytes == file.sizeBytes &&
            link.name == file.name
        ) {
            return
        }
        linkDao.upsert(
            (link ?: BackupLinkEntity(
                sourceFileId = file.id,
                backupChatId = backupChatId,
                sourceChatId = file.chatId ?: 0
            )).copy(
                sourceChatId = file.chatId ?: 0,
                name = file.name,
                folderPath = folderPathResolver.pathOf(file.folderId),
                sizeBytes = file.sizeBytes,
                contentHash = file.contentHash,
                state = BackupLinkEntity.STATE_PENDING,
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    /**
     * vc251 batched idempotent enqueue: one link read for the drive,
     * chunked upserts/inserts, folder paths cached per folder. Files
     * already DONE and unchanged are not re-queued, so repeated
     * adopt/sync/reopen leaves the pending count stable.
     */
    private suspend fun enqueueAll(files: List<FileEntity>, backupChatId: Long) {
        if (files.isEmpty()) return
        val existingLinks = linkDao.forBackup(backupChatId)
            .associateBy { it.sourceFileId }
        val folderPaths = HashMap<String?, String>()
        suspend fun pathOf(folderId: String?): String =
            folderPaths.getOrPut(folderId) { folderPathResolver.pathOf(folderId) }
        val newLinks = mutableListOf<BackupLinkEntity>()
        val jobs = mutableListOf<BackupOutboxEntity>()
        val now = System.currentTimeMillis()
        for (file in files) {
            val link = existingLinks[file.id]
            val folderPath = pathOf(file.folderId)
            val unchanged = link != null &&
                link.state == BackupLinkEntity.STATE_DONE &&
                link.cloneMessageId != null &&
                link.contentHash == file.contentHash &&
                link.sizeBytes == file.sizeBytes &&
                link.name == file.name &&
                link.folderPath == folderPath
            if (unchanged) continue
            if (link == null) {
                newLinks += BackupLinkEntity(
                    sourceFileId = file.id,
                    backupChatId = backupChatId,
                    sourceChatId = file.chatId ?: 0,
                    name = file.name,
                    folderPath = folderPath,
                    sizeBytes = file.sizeBytes,
                    contentHash = file.contentHash,
                    state = BackupLinkEntity.STATE_PENDING,
                    updatedAt = now
                )
            }
            val contentChanged = link != null &&
                (link.contentHash != file.contentHash || link.sizeBytes != file.sizeBytes)
            val type = if (link?.cloneMessageId != null && !contentChanged) {
                BackupOutboxEntity.JOB_MIRROR
            } else {
                BackupOutboxEntity.JOB_CLONE
            }
            jobs += BackupOutboxEntity(
                sourceFileId = file.id,
                backupChatId = backupChatId,
                jobType = type,
                createdAt = now
            )
        }
        newLinks.chunked(500).forEach { linkDao.upsertAll(it) }
        // IGNORE on the (file, backup) unique index: re-enqueue is a no-op.
        jobs.chunked(500).forEach { outboxDao.enqueueAll(it) }
        SafeLog.w(
            TAG,
            "vc251 enqueueDrive files=${files.size} queued=${jobs.size} " +
                "skippedUnchanged=${files.size - jobs.size}"
        )
    }

    private suspend fun enqueue(file: FileEntity, backupChatId: Long) {
        val link = linkDao.byKey(file.id, backupChatId)
        if (link == null) {
            linkDao.upsert(
                BackupLinkEntity(
                    sourceFileId = file.id,
                    backupChatId = backupChatId,
                    sourceChatId = file.chatId ?: 0,
                    name = file.name,
                    folderPath = folderPathResolver.pathOf(file.folderId),
                    sizeBytes = file.sizeBytes,
                    contentHash = file.contentHash,
                    state = BackupLinkEntity.STATE_PENDING,
                    updatedAt = System.currentTimeMillis()
                )
            )
        }
        val contentChanged = link != null &&
            (link.contentHash != file.contentHash || link.sizeBytes != file.sizeBytes)
        val type = if (link?.cloneMessageId != null && !contentChanged) {
            BackupOutboxEntity.JOB_MIRROR
        } else {
            BackupOutboxEntity.JOB_CLONE
        }
        val existingJob = outboxDao.byFileAndBackup(file.id, backupChatId)
        if (existingJob == null) {
            outboxDao.enqueue(
                BackupOutboxEntity(
                    sourceFileId = file.id,
                    backupChatId = backupChatId,
                    jobType = type,
                    createdAt = System.currentTimeMillis()
                )
            )
        } else if (existingJob.jobType != type) {
            outboxDao.setJobType(existingJob.id, type)
        }
    }

    override suspend fun pauseQueue() {
        paused = true
        persistQueueState()
        SafeLog.w(TAG, "vc251 queue paused pending=${outboxDao.count()}")
    }

    override suspend fun resumeQueue() {
        paused = false
        quarantined = false
        healMessage = null
        persistQueueState()
        requeuePendingLinks()
        SafeLog.w(TAG, "vc251 queue resumed pending=${outboxDao.count()}")
        kickDrain()
    }

    /** Re-queue links remembered while paused (no outbox row yet). */
    private suspend fun requeuePendingLinks() {
        for (link in linkDao.byState(BackupLinkEntity.STATE_PENDING)) {
            if (outboxDao.byFileAndBackup(link.sourceFileId, link.backupChatId) == null) {
                val type = if (link.cloneMessageId != null) {
                    BackupOutboxEntity.JOB_MIRROR
                } else {
                    BackupOutboxEntity.JOB_CLONE
                }
                outboxDao.enqueue(
                    BackupOutboxEntity(
                        sourceFileId = link.sourceFileId,
                        backupChatId = link.backupChatId,
                        jobType = type,
                        createdAt = System.currentTimeMillis()
                    )
                )
            }
        }
    }

    override suspend fun cancelQueue() {
        // vc251 semantics: pending jobs only. The queue stays paused so
        // nothing restarts by itself; files, channels and copies in
        // backup drives are untouched. Sync now can queue work again.
        paused = true
        persistQueueState()
        outboxDao.deleteAll()
        drainJob?.cancel()
        drainJob = null
        queueState.value = queueState.value.copy(
            running = false,
            currentLabel = null,
            lastError = null
        )
        publishQueueState()
        SafeLog.w(TAG, "vc251 queue cancelled pendingJobsRemoved=true paused=true")
    }

    private fun kickDrain() {
        if (!initialized || paused) return
        if (drainJob?.isActive == true) return
        drainJob = scope.launch { drain() }
    }

    private suspend fun drain() = drainMutex.withLock {
        var done = 0
        queueState.value = queueState.value.copy(running = true, doneThisRun = 0)
        try {
            while (true) {
                if (paused) break
                if (telegramClient.authState.value !is
                    com.drdisagree.teledrive.core.telegram.TelegramAuthState.Ready
                ) {
                    delay(5_000)
                    if (outboxDao.count() == 0) break
                    continue
                }
                val job = outboxDao.oldest() ?: break
                val file = fileDao.byId(job.sourceFileId)
                if (file == null || file.chatId == null || file.messageId == null) {
                    // Source gone (per-channel delete): clone stays, link orphaned.
                    linkDao.byKey(job.sourceFileId, job.backupChatId)?.let {
                        linkDao.upsert(
                            it.copy(
                                state = BackupLinkEntity.STATE_ORPHANED,
                                updatedAt = System.currentTimeMillis()
                            )
                        )
                    }
                    outboxDao.deleteById(job.id)
                    continue
                }
                queueState.value = queueState.value.copy(currentLabel = file.name)
                try {
                    process(file, job.backupChatId, job.jobType)
                    outboxDao.deleteById(job.id)
                    done++
                    queueState.value = queueState.value.copy(doneThisRun = done)
                } catch (error: CancellationException) {
                    throw error
                } catch (error: TelegramException) {
                    if (isCantEditMessage(error.message)) {
                        // vc251: a caption Telegram will not let this
                        // account edit is terminal for this job — never
                        // an error loop, never blocks the queue.
                        failJobTerminal(job, error.message)
                        continue
                    }
                    if (error.isNetworkFailure || error.code == 408 || error.code == 500) {
                        delay(15_000)
                        continue
                    }
                    if (error.isRateLimit) {
                        delay(((error.retryAfterSeconds ?: 5) + 1) * 1000L)
                        continue // same job, checkpoint kept
                    }
                    failJob(job, error.message)
                } catch (error: Exception) {
                    failJob(job, error.message ?: error.javaClass.simpleName)
                }
                // Paced queue: human jitter between jobs on top of the pacer.
                delay(Random.nextLong(300, 1200))
            }
        } finally {
            queueState.value = queueState.value.copy(
                running = false,
                currentLabel = null,
                paused = paused
            )
        }
    }

    private suspend fun failJob(job: BackupOutboxEntity, message: String) {
        outboxDao.incrementAttempts(job.id)
        linkDao.byKey(job.sourceFileId, job.backupChatId)?.let {
            linkDao.upsert(
                it.copy(
                    state = if (job.attempts >= MAX_ATTEMPTS) {
                        BackupLinkEntity.STATE_FAILED
                    } else {
                        BackupLinkEntity.STATE_PENDING
                    },
                    attempts = it.attempts + 1,
                    lastError = message,
                    updatedAt = System.currentTimeMillis()
                )
            )
        }
        if (job.attempts >= MAX_ATTEMPTS) {
            outboxDao.deleteById(job.id)
        } else {
            // Move to back of queue so one bad file never wedges the rest.
            outboxDao.deleteById(job.id)
            outboxDao.enqueue(job.copy(id = 0, attempts = job.attempts + 1, createdAt = System.currentTimeMillis()))
        }
        queueState.value = queueState.value.copy(lastError = message)
    }

    /** Terminal failure: job removed once, link needs-attention, queue moves on. */
    private suspend fun failJobTerminal(job: BackupOutboxEntity, message: String) {
        linkDao.byKey(job.sourceFileId, job.backupChatId)?.let {
            linkDao.upsert(
                it.copy(
                    state = if (it.cloneMessageId != null) {
                        BackupLinkEntity.STATE_DONE
                    } else {
                        BackupLinkEntity.STATE_FAILED
                    },
                    captionEditable = false,
                    lastError = if (it.cloneMessageId != null) null else message,
                    updatedAt = System.currentTimeMillis()
                )
            )
        }
        outboxDao.deleteById(job.id)
        queueState.value = queueState.value.copy(lastError = message)
        SafeLog.w(TAG, "vc251 cant-edit terminal jobRemoved=true")
    }

    private fun isCantEditMessage(message: String?): Boolean {
        val text = message?.lowercase() ?: return false
        return "can't be edited" in text ||
            "cannot be edited" in text ||
            "can not be edited" in text ||
            "message_edit_time_expired" in text ||
            "edit_time_expired" in text
    }

    private suspend fun fingerprint(file: FileEntity): String =
        FileBase.of(file).toText() + "|" + (file.contentHash ?: "") + "|" +
            file.sizeBytes + "|" + file.messageId + "|" +
            folderPathResolver.pathOf(file.folderId)

    private suspend fun process(file: FileEntity, backupChatId: Long, jobType: String) {
        val link = linkDao.byKey(file.id, backupChatId)
        val print = fingerprint(file)
        if (link?.state == BackupLinkEntity.STATE_DONE &&
            link.mirroredBase == print && link.cloneMessageId != null
        ) {
            return // fingerprint dedupe-skip
        }
        val contentMismatch = link != null &&
            (link.contentHash != file.contentHash || link.sizeBytes != file.sizeBytes)
        if (jobType == BackupOutboxEntity.JOB_MIRROR && link?.cloneMessageId != null &&
            !contentMismatch
        ) {
            mirrorCaption(file, link)
            return
        }
        clone(file, backupChatId, link, folderPathOverride = null)
    }

    private suspend fun manifestFor(
        file: FileEntity,
        cloneFileId: String,
        folderPath: String,
        folderIdOverride: String? = null,
        useFolderIdOverride: Boolean = false
    ): RemoteFileManifest = RemoteFileManifest(
        fileId = cloneFileId,
        name = file.name,
        folderPath = folderPath,
        folderId = if (useFolderIdOverride) folderIdOverride else file.folderId,
        mimeType = file.mimeType,
        sizeBytes = file.sizeBytes,
        contentHash = file.contentHash,
        hidden = file.isHidden,
        archived = file.isArchived,
        favorite = file.isFavorite,
        trashedAt = file.trashedAt,
        encrypted = file.isEncrypted,
        createdAt = file.createdAt,
        modifiedAt = file.modifiedAt,
        width = file.width,
        height = file.height,
        durationMs = file.durationMs
    )

    private suspend fun partManifests(
        file: FileEntity,
        cloneFileId: String,
        folderPath: String,
        parts: List<FilePartEntity>,
        folderIdOverride: String? = null,
        useFolderIdOverride: Boolean = false
    ): List<RemoteFileManifest> {
        val base = manifestFor(file, cloneFileId, folderPath, folderIdOverride, useFolderIdOverride)
        if (parts.size <= 1) return listOf(base)
        return parts.sortedBy { it.partIndex }.map { part ->
            base.copy(
                version = RemoteFileManifest.PART_VERSION,
                partCount = parts.size,
                partIndex = part.partIndex,
                partOffset = part.plainOffset,
                partSize = part.plainSize,
                partHash = part.plainHash
            )
        }
    }

    private suspend fun mirrorCaption(file: FileEntity, link: BackupLinkEntity) {
        val cloneFileId = link.cloneFileId ?: return clone(
            file, link.backupChatId, link, folderPathOverride = null
        )
        val folderPath = folderPathResolver.pathOf(file.folderId)
        var captionEditable = link.captionEditable
        if (captionEditable) {
            val parts = filePartDao.partsOf(file.id)
            val manifests = partManifests(file, cloneFileId, folderPath, parts)
            val linkParts = linkDao.partsFor(file.id, link.backupChatId)
                .sortedBy { it.partIndex }
            try {
                if (linkParts.isNotEmpty() && linkParts.size == manifests.size) {
                    linkParts.forEachIndexed { index, part ->
                        part.cloneMessageId?.let { messageId ->
                            telegramClient.editCaption(
                                link.backupChatId,
                                messageId,
                                manifestCodec.encode(manifests[index], file.isEncrypted)
                            )
                        }
                    }
                } else {
                    link.cloneMessageId?.let { messageId ->
                        telegramClient.editCaption(
                            link.backupChatId,
                            messageId,
                            manifestCodec.encode(manifests.first(), file.isEncrypted)
                        )
                    }
                }
            } catch (error: TelegramException) {
                if (!isCantEditMessage(error.message)) throw error
                // Adopted copy forwarded by another account: keep it
                // as-is, update only the local index, never retry.
                captionEditable = false
                SafeLog.w(TAG, "vc251 mirror cant-edit adoptedAsIs=true")
            }
        }
        linkDao.upsert(
            link.copy(
                name = file.name,
                folderPath = folderPath,
                sizeBytes = file.sizeBytes,
                contentHash = file.contentHash,
                mirroredBase = fingerprint(file),
                state = BackupLinkEntity.STATE_DONE,
                captionEditable = captionEditable,
                lastError = null,
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    /**
     * Forward source messages into [destChatId], relabel with fresh-id td1.
     * Returns landed message ids in source order, or null (landed cleaned up).
     */
    private suspend fun forwardAndLabel(
        file: FileEntity,
        destChatId: Long,
        cloneFileId: String,
        folderPath: String,
        folderIdOverride: String? = null,
        useFolderIdOverride: Boolean = false
    ): List<Pair<Long, String?>>? {
        val sourceChatId = file.chatId ?: return null
        val parts = filePartDao.partsOf(file.id).sortedBy { it.partIndex }
        val sourceIds = if (parts.size > 1) {
            parts.map { it.messageId ?: return null }
        } else {
            listOf(file.messageId ?: return null)
        }
        val manifests = partManifests(file, cloneFileId, folderPath, parts, folderIdOverride, useFolderIdOverride)
        val landed = mutableListOf<Long>()
        try {
            val answers = mutableMapOf<Long, Long>()
            for (chunk in sourceIds.distinct().sorted().chunked(100)) {
                val forwarded = telegramClient.forwardDocuments(sourceChatId, destChatId, chunk)
                chunk.forEachIndexed { index, sourceId ->
                    forwarded.getOrNull(index)?.let {
                        answers[sourceId] = it.messageId
                        landed += it.messageId
                        it.temporaryMessageId?.takeIf { t -> t != it.messageId }
                            ?.let { t -> landed += t }
                    }
                }
            }
            val newIds = sourceIds.map { answers[it] }
            if (newIds.any { it == null }) {
                cleanup(destChatId, landed)
                return null
            }
            val finalIds = newIds.filterNotNull()
            // Settle re-read, bounded, never re-forward.
            var attempts = 0
            val docs = HashMap<Long, String?>()
            while (docs.size < finalIds.size && attempts++ < 40) {
                for (id in finalIds) {
                    if (id in docs) continue
                    val doc = telegramClient.getDocument(destChatId, id)
                    if (doc != null && telegramClient.isMessageSettled(destChatId, id)) {
                        docs[id] = doc.uniqueFileId
                    }
                }
                if (docs.size < finalIds.size) delay(250)
            }
            if (docs.size < finalIds.size) {
                cleanup(destChatId, landed)
                return null
            }
            finalIds.forEachIndexed { index, messageId ->
                telegramClient.editCaption(
                    destChatId,
                    messageId,
                    manifestCodec.encode(manifests[index], file.isEncrypted)
                )
            }
            return finalIds.map { it to docs[it] }
        } catch (error: CancellationException) {
            withContext(NonCancellable) { cleanup(destChatId, landed) }
            throw error
        } catch (error: Exception) {
            cleanup(destChatId, landed)
            throw error
        }
    }

    private suspend fun cleanup(chatId: Long, messageIds: List<Long>) {
        if (messageIds.isEmpty()) return
        runCatching { telegramClient.deleteMessages(chatId, messageIds.distinct()) }
    }

    private suspend fun clone(
        file: FileEntity,
        backupChatId: Long,
        existing: BackupLinkEntity?,
        folderPathOverride: String?
    ) {
        // Adopt an already-forwarded copy (external mirror kept the source td1):
        // find by caption probe, retag to a fresh clone id, never re-copy bytes.
        if (!file.isEncrypted && existing?.cloneMessageId == null &&
            filePartDao.partsOf(file.id).size <= 1) {
            val found = runCatching {
                telegramClient.searchDocumentsByCaption(backupChatId, file.id)
            }.getOrDefault(emptyList())
            val match = found.firstOrNull { doc ->
                val decoded = manifestCodec.decode(doc.caption)
                decoded?.fileId == file.id && decoded.sizeBytes == file.sizeBytes &&
                    (file.contentHash == null || decoded.contentHash == file.contentHash)
            }
            if (match != null) {
                // vc251: adopt the forwarded copy as-is. Its td1 caption
                // already identifies the file; retagging to a fresh id
                // is optional and must never fail adoption — copies
                // forwarded by another account refuse caption edits
                // ("Message can't be edited", the vc250 loop). On a
                // refused edit the copy is kept exactly as found.
                var cloneFileId = UUID.randomUUID().toString()
                var captionEditable = true
                val folderPath = folderPathOverride
                    ?: folderPathResolver.pathOf(file.folderId)
                try {
                    telegramClient.editCaption(
                        backupChatId,
                        match.messageId,
                        manifestCodec.encode(
                            manifestFor(file, cloneFileId, folderPath),
                            file.isEncrypted
                        )
                    )
                } catch (error: TelegramException) {
                    if (!isCantEditMessage(error.message)) throw error
                    cloneFileId = file.id
                    captionEditable = false
                    SafeLog.w(TAG, "vc251 adopt cant-edit adoptedAsIs=true")
                }
                linkDao.upsert(
                    BackupLinkEntity(
                        sourceFileId = file.id,
                        backupChatId = backupChatId,
                        sourceChatId = file.chatId ?: 0,
                        cloneFileId = cloneFileId,
                        cloneMessageId = match.messageId,
                        cloneRemoteUniqueId = match.uniqueFileId,
                        name = file.name,
                        folderPath = folderPath,
                        sizeBytes = file.sizeBytes,
                        contentHash = file.contentHash,
                        mirroredBase = fingerprint(file),
                        state = BackupLinkEntity.STATE_DONE,
                        captionEditable = captionEditable,
                        updatedAt = System.currentTimeMillis()
                    )
                )
                return
            }
        }
        val supersededIds = if (existing?.cloneMessageId != null) {
            buildList {
                existing.cloneMessageId?.let { add(it) }
                addAll(linkDao.partsFor(file.id, backupChatId).mapNotNull { it.cloneMessageId })
            }.distinct()
        } else {
            emptyList()
        }
        val cloneFileId = existing?.cloneFileId ?: UUID.randomUUID().toString()
        val folderPath = folderPathOverride ?: folderPathResolver.pathOf(file.folderId)
        val landed = forwardAndLabel(file, backupChatId, cloneFileId, folderPath)
            ?: throw IllegalStateException("Forward into backup did not land")
        // Replacement verified landed; only now delete superseded clone.
        cleanup(backupChatId, supersededIds - landed.map { it.first }.toSet())
        if (supersededIds.isNotEmpty()) linkDao.deleteParts(file.id, backupChatId)
        linkDao.upsert(
            BackupLinkEntity(
                sourceFileId = file.id,
                backupChatId = backupChatId,
                sourceChatId = file.chatId ?: 0,
                cloneFileId = cloneFileId,
                cloneMessageId = landed.first().first,
                cloneRemoteUniqueId = landed.first().second,
                name = file.name,
                folderPath = folderPath,
                sizeBytes = file.sizeBytes,
                contentHash = file.contentHash,
                mirroredBase = fingerprint(file),
                state = BackupLinkEntity.STATE_DONE,
                updatedAt = System.currentTimeMillis()
            )
        )
        if (landed.size > 1) {
            linkDao.upsertParts(
                landed.mapIndexed { index, (messageId, uniqueId) ->
                    BackupLinkPartEntity(
                        sourceFileId = file.id,
                        backupChatId = backupChatId,
                        partIndex = index,
                        cloneMessageId = messageId,
                        cloneRemoteUniqueId = uniqueId
                    )
                }
            )
        }
    }

    override suspend fun deleteClone(backupChatId: Long, sourceFileId: String): Boolean {
        val link = linkDao.byKey(sourceFileId, backupChatId) ?: return false
        val ids = buildList {
            link.cloneMessageId?.let { add(it) }
            addAll(linkDao.partsFor(sourceFileId, backupChatId).mapNotNull { it.cloneMessageId })
        }.distinct()
        if (ids.isNotEmpty()) telegramClient.deleteMessages(backupChatId, ids)
        linkDao.deleteParts(sourceFileId, backupChatId)
        linkDao.delete(sourceFileId, backupChatId)
        outboxDao.deleteByFileAndBackup(sourceFileId, backupChatId)
        return true
    }

    override suspend fun copyToDrive(
        fileIds: List<String>,
        destChatId: Long,
        destFolderPath: String
    ): Int {
        val dest = channelDao.byId(destChatId) ?: return 0
        var copied = 0
        for (fileId in fileIds) {
          try {
            val file = fileDao.byId(fileId) ?: continue
            if (file.chatId == null || file.messageId == null) continue
            if (file.chatId == destChatId) continue
            if (dest.kind == StorageChannelEntity.KIND_BACKUP) {
                clone(file, destChatId, linkDao.byKey(file.id, destChatId), destFolderPath)
                copied++
                continue
            }
            val cloneFileId = UUID.randomUUID().toString()
            val folderId = if (destFolderPath.isBlank()) {
                null
            } else {
                folderPathResolver.resolveOrCreate(destFolderPath, chatId = destChatId)
            }
            val landed = forwardAndLabel(
                file, destChatId, cloneFileId, destFolderPath,
                folderIdOverride = folderId, useFolderIdOverride = true
            ) ?: continue
            val now = System.currentTimeMillis()
            val copy = file.copy(
                id = cloneFileId,
                folderId = folderId,
                localPath = null,
                chatId = destChatId,
                messageId = landed.first().first,
                remoteFileId = null,
                remoteUniqueId = landed.first().second,
                backupState = BackupState.BACKED_UP,
                isAvailableOffline = false,
                iconFileId = null,
                pendingPublish = false,
                remoteBase = FileBase.of(file.copy(folderId = folderId)).toText(),
                publishAttempts = 0,
                lastPublishError = null,
                publishParked = false,
                addedAt = now,
                modifiedAt = now
            )
            fileDao.upsert(copy)
            if (landed.size > 1) {
                val sourceParts = filePartDao.partsOf(file.id).sortedBy { it.partIndex }
                landed.forEachIndexed { index, (messageId, uniqueId) ->
                    val sourcePart = sourceParts.getOrNull(index)
                    filePartDao.upsert(
                        FilePartEntity(
                            fileId = cloneFileId,
                            partIndex = index,
                            chatId = destChatId,
                            messageId = messageId,
                            remoteFileId = null,
                            remoteUniqueId = uniqueId,
                            plainOffset = sourcePart?.plainOffset ?: 0,
                            plainSize = sourcePart?.plainSize ?: 0,
                            storedSize = sourcePart?.storedSize ?: 0,
                            uploadedAt = now,
                            plainHash = sourcePart?.plainHash
                        )
                    )
                }
            }
            copied++
            enqueueForFile(cloneFileId)
          } catch (error: CancellationException) {
            throw error
          } catch (error: Exception) {
            SafeLog.d(TAG, "Cross-drive copy failed for $fileId: ${error.message}")
          }
        }
        return copied
    }

    override suspend fun moveToDrive(
        fileIds: List<String>,
        destChatId: Long,
        destFolderPath: String
    ): Int {
        var moved = 0
        for (fileId in fileIds) {
            val file = fileDao.byId(fileId) ?: continue
            if (file.chatId == destChatId) continue
            if (copyToDrive(listOf(fileId), destChatId, destFolderPath) != 1) continue
            // Verified copy landed; delete source message only (per-channel).
            val parts = filePartDao.partsOf(file.id)
            val ids = buildList {
                file.messageId?.let { add(it) }
                addAll(parts.mapNotNull { it.messageId })
            }.distinct()
            file.chatId?.let { chatId ->
                if (ids.isNotEmpty()) telegramClient.deleteMessages(chatId, ids)
            }
            filePartDao.deleteFor(listOf(file.id))
            fileDao.deleteByIds(listOf(file.id))
            onSourceDeleted(listOf(file.id))
            moved++
        }
        return moved
    }

    /** Called by permanent-delete paths: cancel jobs, orphan links, clone kept. */
    override suspend fun onSourceDeleted(fileIds: List<String>) {
        for (fileId in fileIds) {
            outboxDao.deleteByFile(fileId)
            for (link in linkDao.forFile(fileId)) {
                linkDao.upsert(
                    link.copy(
                        state = BackupLinkEntity.STATE_ORPHANED,
                        updatedAt = System.currentTimeMillis()
                    )
                )
            }
        }
    }

    private companion object {
        const val TAG = "BackupDrives"
        const val MAX_ATTEMPTS = 5
    }
}
