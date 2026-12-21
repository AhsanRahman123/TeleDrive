package com.drdisagree.teledrive.data.repository

import com.drdisagree.teledrive.core.common.SafeLog
import com.drdisagree.teledrive.core.telegram.TelegramClient
import com.drdisagree.teledrive.core.telegram.TelegramException
import com.drdisagree.teledrive.data.local.dao.BackupLinkDao
import com.drdisagree.teledrive.data.local.dao.BackupOutboxDao
import com.drdisagree.teledrive.data.local.dao.BackupQueueStateDao
import com.drdisagree.teledrive.data.local.dao.BackupScanStateDao
import com.drdisagree.teledrive.data.local.dao.FileDao
import com.drdisagree.teledrive.data.local.dao.FilePartDao
import com.drdisagree.teledrive.data.local.dao.StorageChannelDao
import com.drdisagree.teledrive.data.local.entity.BackupLinkEntity
import com.drdisagree.teledrive.data.local.entity.BackupLinkPartEntity
import com.drdisagree.teledrive.data.local.entity.BackupOutboxEntity
import com.drdisagree.teledrive.data.local.entity.BackupQueueStateEntity
import com.drdisagree.teledrive.data.local.entity.BackupScanStateEntity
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
import com.drdisagree.teledrive.domain.repository.BackupStage
import java.util.UUID
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * vc250 Backup Drives engine (Pranto design 2026-12-18).
 *
 * Light index only: a clone is a forwarded message in the backup channel plus
 * one [BackupLinkEntity] row. Backup channels are never history-synced into
 * the file index; vc252 pages their captions only to link copies that
 * already exist (checkpointed, pausable), plus the one caption probe that
 * adopts an existing forwarded copy instead of re-copying it. Delete is
 * per-channel and never enqueues anything: there is no delete job type.
 */
class BackupDriveRepositoryImpl(
    private val telegramClient: TelegramClient,
    private val channelDao: StorageChannelDao,
    private val fileDao: FileDao,
    private val filePartDao: FilePartDao,
    private val linkDao: BackupLinkDao,
    private val outboxDao: BackupOutboxDao,
    private val queueStateDao: BackupQueueStateDao,
    private val scanStateDao: BackupScanStateDao,
    private val manifestCodec: ManifestCodec,
    private val folderPathResolver: FolderPathResolver,
    private val activeChannel: ActiveChannel? = null
) : BackupDriveRepository {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val queueState = MutableStateFlow(BackupQueueState(paused = true))
    private val drainMutex = Mutex()
    @Volatile private var workJob: Job? = null
    // vc251: start paused until durable state is read, so a stale queue
    // can never drain (or edit a caption) before quarantine/heal runs.
    @Volatile private var paused = true
    @Volatile private var quarantined = false
    @Volatile private var healMessage: String? = null
    @Volatile private var initialized = false
    // vc252: actions that clear Pause wait for initialize() so a tap in
    // the first moments can never be overwritten by stored state; a
    // Pause tap lands immediately and initialize() must not undo it.
    private val initDone = CompletableDeferred<Unit>()
    @Volatile private var userPauseOverride = false
    @Volatile private var healedAtStored: Long? = null
    @Volatile private var healedVc252AtStored: Long? = null
    // vc252 visible stage/progress, published on observeQueue().
    @Volatile private var stage = BackupStage.IDLE
    @Volatile private var stageDriveTitle: String? = null
    @Volatile private var stageDriveChatId: Long? = null
    @Volatile private var checkedCount = 0
    @Volatile private var linkedThisRun = 0
    @Volatile private var doneThisRun = 0
    @Volatile private var copyTotal: Int? = null
    @Volatile private var copyDone = 0
    // vc252 pending work scope merged while the coordinator runs.
    private val pendingScope = LinkedHashSet<Long>()
    @Volatile private var pendingFullCheck = false
    // Folder-path cache for scan/missing passes at 2294-5157 scale:
    // one resolver walk per folder, not per file.
    private val folderPathCache = HashMap<String?, String>()

    private suspend fun cachedPathOf(folderId: String?): String =
        folderPathCache.getOrPut(folderId) { folderPathResolver.pathOf(folderId) }

    /** Test seam: pacing between copy jobs (production jitter). */
    internal var jobPacingMillis: () -> Long = { Random.nextLong(300, 1200) }
    /** Test seam: pacing between linking-scan pages. */
    internal var scanPagePacingMillis: Long = 100

    init {
        scope.launch { initialize() }
    }

    /**
     * vc252 first-launch quarantine + cold-start safety.
     *
     * First vc252 launch over the stale vc251 queue (~5505 rows on
     * Pranto's phone): heal locally BEFORE any backup network work —
     * dedupe jobs, drop jobs whose link is already DONE or whose
     * backup needs attention, terminal-fail exhausted jobs, adopt
     * can't-edit links as-is — then stay Paused with a truthful
     * removed/kept summary until explicit Resume/Sync. No file,
     * channel or copy is deleted and nothing is re-copied here.
     *
     * Every later cold start: the queue NEVER auto-resumes on open,
     * reopen or process death. If work remains (queued jobs, pending
     * links, an unfinished linking scan) the queue starts Paused and
     * only an explicit Resume/Sync (or a new auto-backup hook while
     * unpaused) starts work. With nothing waiting, the stored
     * unpaused state stands so auto-backup keeps working.
     */
    private suspend fun initialize() {
        try {
            val stored = queueStateDao.current()
            healedAtStored = stored?.healedAt
            healedVc252AtStored = stored?.healedVc252At
            val pendingBefore = outboxDao.count()
            if (stored?.healedVc252At == null) {
                val pendingLinks =
                    linkDao.countByStateAll(BackupLinkEntity.STATE_PENDING)
                if (pendingBefore > 0 || pendingLinks > 0) {
                    val (removed, kept) = healStaleQueue()
                    paused = true
                    quarantined = true
                    healMessage = "Old backup queue cleaned: $removed stale " +
                        "job${if (removed == 1) "" else "s"} removed, $kept kept. " +
                        "Nothing was copied or deleted. " +
                        "Press Resume or Sync now to continue."
                    SafeLog.w(
                        TAG,
                        "vc252 quarantine healed pendingBefore=$pendingBefore " +
                            "removed=$removed kept=$kept paused=true"
                    )
                } else {
                    paused = stored?.paused ?: false
                    quarantined = paused && stored?.healMessage != null
                    healMessage = stored?.healMessage
                    SafeLog.w(TAG, "vc252 queue state initialized paused=$paused")
                }
                healedVc252AtStored = System.currentTimeMillis()
                if (healedAtStored == null) healedAtStored = healedVc252AtStored
                persistQueueState()
            } else {
                paused = stored.paused
                quarantined = stored.paused && stored.healMessage != null
                healMessage = stored.healMessage
                if (!paused) {
                    val workWaiting = pendingBefore > 0 ||
                        linkDao.countByStateAll(BackupLinkEntity.STATE_PENDING) > 0 ||
                        scanStateDao.all().any { !it.complete }
                    if (workWaiting) {
                        paused = true
                        healMessage = "Paused — backup work is waiting. " +
                            "Press Resume to continue."
                        persistQueueState()
                        SafeLog.w(
                            TAG,
                            "vc252 cold start paused with work waiting " +
                                "pending=$pendingBefore"
                        )
                    }
                }
                SafeLog.w(
                    TAG,
                    "vc252 queue state restored paused=$paused quarantined=$quarantined"
                )
            }
            if (userPauseOverride && !paused) {
                paused = true
                persistQueueState()
            }
        } catch (error: CancellationException) {
            throw error
        } catch (error: Exception) {
            // Fail closed: stay paused rather than drain an unknown queue.
            paused = true
            SafeLog.w(TAG, "vc252 queue init failed; staying paused", error)
        } finally {
            initialized = true
            publishQueueState()
            initDone.complete(Unit)
        }
        // vc252: deliberately no drain/coordinator kick here. Work
        // starts only from explicit Resume/Sync/Adopt/Create or a new
        // auto-backup hook — never by opening the app.
    }

    /** Local-only heal; returns (removed, kept) job counts. */
    private suspend fun healStaleQueue(): Pair<Int, Int> {
        val jobs = outboxDao.all()
        val channelsById = channelDao.all().associateBy { it.chatId }
        val seen = HashSet<Pair<String, Long>>()
        var removed = 0
        var kept = 0
        for (job in jobs) {
            val key = job.sourceFileId to job.backupChatId
            val link = linkDao.byKey(job.sourceFileId, job.backupChatId)
            val backup = channelsById[job.backupChatId]
            val stale = !seen.add(key) ||
                link?.state == BackupLinkEntity.STATE_DONE ||
                job.attempts >= MAX_ATTEMPTS ||
                backup == null ||
                backup.kind != StorageChannelEntity.KIND_BACKUP ||
                backup.backupAccess == StorageChannelEntity.ACCESS_NEEDS_ATTENTION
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
            healMessage = healMessage,
            stage = if (paused) BackupStage.IDLE else stage,
            stageDriveTitle = stageDriveTitle,
            stageDriveChatId = stageDriveChatId,
            checkedCount = checkedCount,
            linkedThisRun = linkedThisRun,
            doneThisRun = doneThisRun,
            copyTotal = copyTotal,
            copyDone = copyDone
        )
    }

    private suspend fun persistQueueState() {
        queueStateDao.upsert(
            BackupQueueStateEntity(
                paused = paused,
                healedAt = healedAtStored ?: System.currentTimeMillis(),
                healMessage = healMessage,
                healedVc252At = healedVc252AtStored,
                updatedAt = System.currentTimeMillis()
            )
        )
        publishQueueState()
    }

    override fun observeQueue(): Flow<BackupQueueState> =
        combine(queueState, outboxDao.observeCount()) { state, pending ->
            state.copy(pending = pending)
        }.distinctUntilChanged()

    override fun observeBackupDrives(): Flow<List<BackupDriveInfo>> = observeDrives(backup = true)
    override fun observeMainDrives(): Flow<List<BackupDriveInfo>> = observeDrives(backup = false)

    private fun observeDrives(backup: Boolean): Flow<List<BackupDriveInfo>> =
        combine(
            channelDao.observeAll(),
            linkDao.observeAll(),
            outboxDao.observeAll(),
            fileDao.observeBoundCountsByChat(),
            scanStateDao.observeAll()
        ) { channels, links, jobs, counts, scans ->
            val byId = channels.associateBy { it.chatId }
            val scanById = scans.associateBy { it.backupChatId }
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
                        accessReason = channel.backupAccessReason,
                        scanComplete = scanById[channel.chatId]?.complete ?: false,
                        scanChecked = scanById[channel.chatId]?.scannedCount ?: 0
                    )
                }
        }.distinctUntilChanged()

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
        initDone.await()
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
            "vc252 adopt found=${found.size} adopted=$adopted " +
                "needsAttention=$needsAttention paused=$paused"
        )
        // vc252: checking/copying is bounded coordinator work, and
        // only when the queue is not paused. While paused, Adopt
        // registers drives and counts stay truthfully not-checked.
        if (!paused && toSync.isNotEmpty()) {
            startWork(toSync, fullCheck = true)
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
        initDone.await()
        val backup = channelDao.byId(backupChatId) ?: return
        if (backup.backupAccess == StorageChannelEntity.ACCESS_NEEDS_ATTENTION) {
            SafeLog.w(TAG, "vc252 sync skipped needs-attention backup")
            return
        }
        // Explicit user action: clears pause/quarantine for this run.
        // vc252 scope is this backup only — other drives' queued jobs
        // keep waiting, and Pause still halts everything.
        if (paused || quarantined) {
            paused = false
            userPauseOverride = false
            quarantined = false
            healMessage = null
            persistQueueState()
            SafeLog.w(TAG, "vc252 sync-now cleared pause/quarantine drive=$backupChatId")
        }
        startWork(listOf(backupChatId), fullCheck = true)
    }

    override suspend fun enqueueForFile(fileId: String) {
        // vc252 upload-first: this hook is awaited on upload paths,
        // so it must never block an upload completing. Before durable
        // queue state is known, defer the hook instead of waiting.
        if (!initialized) {
            scope.launch {
                initDone.await()
                runCatching { enqueueForFile(fileId) }
            }
            return
        }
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
        if (!paused) {
            startWork(backups.map { it.chatId }, fullCheck = false)
        }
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
        // vc252: Pause lands immediately, in every stage, even while
        // initialize() or a Resume/Sync call is still in flight. The
        // coordinator checks this flag before every scan page, queue
        // chunk and copy job, so work halts within the in-flight
        // batch. It persists across reopen/process death; only an
        // explicit Resume/Sync clears it.
        paused = true
        userPauseOverride = true
        stage = BackupStage.IDLE
        publishQueueState()
        if (initialized) persistQueueState()
        SafeLog.w(TAG, "vc252 queue paused pending=${outboxDao.count()}")
    }

    override suspend fun resumeQueue() {
        initDone.await()
        paused = false
        userPauseOverride = false
        quarantined = false
        healMessage = null
        persistQueueState()
        val scopeIds = channelDao.all()
            .filter {
                it.kind == StorageChannelEntity.KIND_BACKUP &&
                    it.backupAccess != StorageChannelEntity.ACCESS_NEEDS_ATTENTION
            }
            .map { it.chatId }
        SafeLog.w(
            TAG,
            "vc252 queue resumed backups=${scopeIds.size} " +
                "pending=${outboxDao.count()}"
        )
        startWork(scopeIds, fullCheck = true)
    }

    override suspend fun cancelQueue() {
        // Jobs only: queued rows are removed and the queue stays
        // paused. Files, channels, copies in backup drives and the
        // linking-scan checkpoint (progress already made) are kept.
        // Sync now / Resume can queue the work again.
        paused = true
        userPauseOverride = true
        stage = BackupStage.IDLE
        publishQueueState()
        if (initialized) persistQueueState()
        outboxDao.deleteAll()
        workJob?.cancel()
        workJob = null
        synchronized(pendingScope) { pendingScope.clear() }
        queueState.value = queueState.value.copy(
            running = false,
            currentLabel = null,
            lastError = null
        )
        publishQueueState()
        SafeLog.w(TAG, "vc252 queue cancelled pendingJobsRemoved=true paused=true")
    }

    /**
     * vc252 bounded worker. This replaces vc251's mass-enqueue paths
     * (resumeQueue re-queueing every PENDING link before draining —
     * pending 70 -> 5505 with 0 done — and syncNow enqueueing a whole
     * drive up front). Work now runs as one coordinator:
     *
     * 1. CHECKING_EXISTING: page the backup channel (100/page),
     *    decode td1 captions, link copies that already exist in
     *    batches. Checkpoint (cursor + scanned count) persists after
     *    every page, so Pause/process death resumes mid-scan.
     * 2. COPYING: drain already-queued jobs for the drive, then queue
     *    proven-missing files in chunks of [COPY_CHUNK] and copy each
     *    chunk before queueing the next. Pending can rise by at most
     *    one chunk; done/linked counts move from the first page/file.
     *
     * Pause is checked before every page, chunk and job. A drive
     * whose scan cannot complete (page failures, per-run scan bound)
     * never queues new copies — missing is unproven, and copying
     * could duplicate an existing copy. Already-queued jobs still
     * drain because process() probes for an existing copy first.
     */
    private fun startWork(scopeIds: List<Long>, fullCheck: Boolean) {
        if (!initialized || paused || scopeIds.isEmpty()) return
        synchronized(pendingScope) {
            pendingScope.addAll(scopeIds)
            if (fullCheck) pendingFullCheck = true
        }
        if (workJob?.isActive == true) return
        workJob = scope.launch { runWork() }
    }

    private suspend fun runWork() = drainMutex.withLock {
        doneThisRun = 0
        linkedThisRun = 0
        queueState.value = queueState.value.copy(running = true, lastError = null)
        publishQueueState()
        try {
            while (!paused) {
                val batch: List<Long>
                val full: Boolean
                synchronized(pendingScope) {
                    batch = pendingScope.toList()
                    pendingScope.clear()
                    full = pendingFullCheck
                    pendingFullCheck = false
                }
                if (batch.isEmpty()) break
                for (backupChatId in batch) {
                    if (paused) break
                    try {
                        workBackup(backupChatId, full)
                    } catch (error: CancellationException) {
                        throw error
                    } catch (error: Exception) {
                        // Per-drive isolation: one bad drive never
                        // wedges the rest.
                        queueState.value = queueState.value.copy(
                            lastError = error.message ?: error.javaClass.simpleName
                        )
                        SafeLog.w(TAG, "vc252 backup work failed drive=$backupChatId", error)
                    }
                }
            }
        } finally {
            stage = BackupStage.IDLE
            stageDriveTitle = null
            stageDriveChatId = null
            queueState.value = queueState.value.copy(
                running = false,
                currentLabel = null
            )
            publishQueueState()
        }
    }

    private suspend fun workBackup(backupChatId: Long, fullCheck: Boolean) {
        val backup = channelDao.byId(backupChatId) ?: return
        if (backup.kind != StorageChannelEntity.KIND_BACKUP) return
        if (backup.backupAccess == StorageChannelEntity.ACCESS_NEEDS_ATTENTION) return
        val mainChatId = backup.backupOfChatId ?: return
        stageDriveTitle = backup.title
        stageDriveChatId = backupChatId
        val mainFiles = fileDao.boundRowsInChat(mainChatId)
            .filter { it.messageId != null && it.trashedAt == null }

        var scanComplete = scanStateDao.byId(backupChatId)?.complete ?: false
        if (fullCheck && mainFiles.isNotEmpty() && !scanComplete) {
            scanComplete = scanBackup(backup, mainFiles)
            if (paused) return
        }
        if (mainFiles.isEmpty()) {
            // Proven-empty main (All Google Drive): nothing to check
            // or copy; caught-up stands. Drain any stale jobs only.
            if (fullCheck) {
                scanStateDao.upsert(
                    BackupScanStateEntity(
                        backupChatId = backupChatId,
                        complete = true,
                        updatedAt = System.currentTimeMillis()
                    )
                )
            }
        }

        // Copying stage. Total is known before the first copy: queued
        // jobs plus (only when missing is proven) unqueued missing.
        val queuedBefore = outboxDao.countForBackup(backupChatId)
        val missing = if (fullCheck && scanComplete) {
            val links = linkDao.forBackup(backupChatId)
                .associateBy { it.sourceFileId }
            mainFiles.filter { file ->
                !isDoneUnchanged(links[file.id], file)
            }
        } else {
            emptyList()
        }
        val queuedIds = if (missing.isEmpty()) {
            emptySet()
        } else {
            outboxDao.pendingForBackup(backupChatId, Int.MAX_VALUE)
                .map { it.sourceFileId }.toSet()
        }
        val unqueuedMissing = missing.filter { it.id !in queuedIds }
        copyTotal = queuedBefore + unqueuedMissing.size
        copyDone = 0
        stage = BackupStage.COPYING
        publishQueueState()

        drainJobsForBackup(backupChatId)
        if (paused) return

        for (chunk in unqueuedMissing.chunked(COPY_CHUNK)) {
            if (paused) return
            stage = BackupStage.QUEUEING_MISSING
            publishQueueState()
            for (file in chunk) enqueue(file, backupChatId)
            stage = BackupStage.COPYING
            publishQueueState()
            drainJobsForBackup(backupChatId)
            if (paused) return
        }
        SafeLog.w(
            TAG,
            "vc252 backup work done drive=$backupChatId scanComplete=$scanComplete " +
                "copyTotal=$copyTotal copyDone=$copyDone pending=${outboxDao.count()}"
        )
    }

    /** DONE and fingerprint-identical to the current source file. */
    private suspend fun isDoneUnchanged(
        link: BackupLinkEntity?,
        file: FileEntity
    ): Boolean = link != null &&
        link.state == BackupLinkEntity.STATE_DONE &&
        link.cloneMessageId != null &&
        link.contentHash == file.contentHash &&
        link.sizeBytes == file.sizeBytes &&
        link.name == file.name &&
        link.folderPath == cachedPathOf(file.folderId)

    /**
     * Page one backup channel linking existing copies. Returns true
     * only when the scan provably finished: channel end reached, or
     * every main file linked. Bounded per run by
     * [scanRunBound] documents; the persisted cursor lets the next
     * Resume continue instead of restarting. No caption is edited
     * here — copies are adopted exactly as found, so a can't-edit
     * copy can never error or loop.
     */
    private suspend fun scanBackup(
        backup: StorageChannelEntity,
        mainFiles: List<FileEntity>
    ): Boolean {
        val backupChatId = backup.chatId
        val existing = scanStateDao.byId(backupChatId)
        if (existing?.complete == true) return true
        val links = linkDao.forBackup(backupChatId).associateBy { it.sourceFileId }
        val unlinked = LinkedHashMap<String, FileEntity>()
        for (file in mainFiles) {
            if (!isDoneUnchanged(links[file.id], file)) unlinked[file.id] = file
        }
        var cursor = existing?.cursorMessageId ?: 0L
        var scanned = existing?.scannedCount ?: 0
        stage = BackupStage.CHECKING_EXISTING
        checkedCount = scanned
        copyTotal = null
        copyDone = 0
        publishQueueState()
        if (unlinked.isEmpty()) {
            scanStateDao.upsert(
                BackupScanStateEntity(
                    backupChatId = backupChatId,
                    cursorMessageId = cursor,
                    scannedCount = scanned,
                    complete = true,
                    updatedAt = System.currentTimeMillis()
                )
            )
            return true
        }
        // Unique-id fallback only when exactly one unlinked file has
        // that identity, so identical-content files can never share
        // one copy by mistake.
        val byUnique = unlinked.values
            .filter { it.remoteUniqueId != null }
            .groupBy { it.remoteUniqueId!! }
            .filterValues { it.size == 1 }
            .mapValues { it.value.single() }
        val runBound = maxOf(2_000, mainFiles.size * 2)
        var scannedThisRun = 0
        var complete = false
        while (!paused && unlinked.isNotEmpty()) {
            if (!awaitAuth()) break
            val page = fetchScanPage(backupChatId, cursor) ?: break
            if (paused) break
            if (page.documents.isEmpty()) {
                complete = true
                break
            }
            val linkedNow = mutableListOf<BackupLinkEntity>()
            for (doc in page.documents) {
                val decoded = manifestCodec.decode(doc.caption)
                val file = when {
                    decoded != null && decoded.fileId in unlinked ->
                        unlinked[decoded.fileId]
                    decoded == null -> byUnique[doc.uniqueFileId]
                        ?.takeIf { it.id in unlinked }
                    else -> null
                } ?: continue
                if (decoded != null &&
                    (decoded.sizeBytes != file.sizeBytes ||
                        (file.contentHash != null &&
                            decoded.contentHash != file.contentHash))
                ) {
                    continue
                }
                if (decoded?.isPart == true) {
                    linkDao.upsertPart(
                        BackupLinkPartEntity(
                            sourceFileId = file.id,
                            backupChatId = backupChatId,
                            partIndex = decoded.partIndex,
                            cloneMessageId = doc.messageId,
                            cloneRemoteUniqueId = doc.uniqueFileId
                        )
                    )
                    val parts = linkDao.partsFor(file.id, backupChatId)
                    if (parts.map { it.partIndex }.distinct().size < decoded.partCount) {
                        continue
                    }
                    val firstPart = parts.minByOrNull { it.partIndex }
                    linkedNow += scanLink(
                        file, backupChatId,
                        cloneFileId = decoded.fileId,
                        cloneMessageId = firstPart?.cloneMessageId ?: doc.messageId,
                        cloneUniqueId = firstPart?.cloneRemoteUniqueId
                    )
                } else {
                    linkedNow += scanLink(
                        file, backupChatId,
                        cloneFileId = decoded?.fileId ?: file.id,
                        cloneMessageId = doc.messageId,
                        cloneUniqueId = doc.uniqueFileId
                    )
                }
                unlinked.remove(file.id)
            }
            if (linkedNow.isNotEmpty()) {
                linkedNow.chunked(500).forEach { linkDao.upsertAll(it) }
                // Their queued jobs are proven unnecessary: jobs only,
                // copies untouched. Pending falls as linked rises.
                linkedNow.map { it.sourceFileId }.chunked(500).forEach { ids ->
                    outboxDao.deleteByFilesAndBackup(backupChatId, ids)
                }
                linkedThisRun += linkedNow.size
                doneThisRun += linkedNow.size
            }
            scanned += page.documents.size
            scannedThisRun += page.documents.size
            val nextCursor = page.nextFromMessageId
            val progressed = nextCursor != 0L && nextCursor != cursor
            cursor = nextCursor
            if (unlinked.isEmpty() || cursor == 0L) complete = true
            scanStateDao.upsert(
                BackupScanStateEntity(
                    backupChatId = backupChatId,
                    cursorMessageId = cursor,
                    scannedCount = scanned,
                    complete = complete,
                    updatedAt = System.currentTimeMillis()
                )
            )
            checkedCount = scanned
            publishQueueState()
            if (complete) break
            if (!progressed) {
                // Paging made no progress; keep the checkpoint and
                // stop rather than spin. Missing stays unproven.
                queueState.value = queueState.value.copy(
                    lastError = "Checking existing copies stopped: " +
                        "Telegram returned the same page twice. " +
                        "Progress is kept; press Resume to retry."
                )
                break
            }
            if (scannedThisRun >= runBound) {
                SafeLog.w(
                    TAG,
                    "vc252 scan run bound drive=$backupChatId scanned=$scanned " +
                        "cursor=$cursor unlinked=${unlinked.size}"
                )
                break
            }
            if (scanPagePacingMillis > 0) delay(scanPagePacingMillis)
        }
        SafeLog.w(
            TAG,
            "vc252 scan drive=$backupChatId complete=$complete scanned=$scanned " +
                "unlinked=${unlinked.size} paused=$paused"
        )
        return complete
    }

    private suspend fun scanLink(
        file: FileEntity,
        backupChatId: Long,
        cloneFileId: String,
        cloneMessageId: Long,
        cloneUniqueId: String?
    ): BackupLinkEntity = BackupLinkEntity(
        sourceFileId = file.id,
        backupChatId = backupChatId,
        sourceChatId = file.chatId ?: 0,
        cloneFileId = cloneFileId,
        cloneMessageId = cloneMessageId,
        cloneRemoteUniqueId = cloneUniqueId,
        name = file.name,
        folderPath = cachedPathOf(file.folderId),
        sizeBytes = file.sizeBytes,
        contentHash = file.contentHash,
        mirroredBase = fingerprint(file),
        state = BackupLinkEntity.STATE_DONE,
        // Adopted exactly as found; caption editability is unproven,
        // so never edit this caption (can't-edit can never loop).
        captionEditable = false,
        updatedAt = System.currentTimeMillis()
    )

    /** One scan page with flood-wait/network handling; null = stop scan. */
    private suspend fun fetchScanPage(
        backupChatId: Long,
        cursor: Long
    ): com.drdisagree.teledrive.core.telegram.RemoteDocumentPage? {
        var failures = 0
        while (!paused) {
            try {
                return telegramClient.fetchDocuments(backupChatId, cursor, SCAN_PAGE_SIZE)
            } catch (error: CancellationException) {
                throw error
            } catch (error: TelegramException) {
                if (error.isRateLimit) {
                    delay(((error.retryAfterSeconds ?: 5) + 1) * 1000L)
                    continue
                }
                if (++failures >= 3) {
                    queueState.value = queueState.value.copy(
                        lastError = "Checking existing copies stopped: " +
                            (error.message ?: "Telegram error") +
                            ". Progress is kept; press Resume to retry."
                    )
                    return null
                }
                delay(2_000L * failures)
            } catch (error: Exception) {
                if (++failures >= 3) {
                    queueState.value = queueState.value.copy(
                        lastError = "Checking existing copies stopped: " +
                            (error.message ?: error.javaClass.simpleName) +
                            ". Progress is kept; press Resume to retry."
                    )
                    return null
                }
                delay(2_000L * failures)
            }
        }
        return null
    }

    /** Wait for Telegram auth; false when Pause lands while waiting. */
    private suspend fun awaitAuth(): Boolean {
        while (!paused &&
            telegramClient.authState.value !is
            com.drdisagree.teledrive.core.telegram.TelegramAuthState.Ready
        ) {
            queueState.value = queueState.value.copy(
                currentLabel = "Waiting for Telegram connection"
            )
            delay(1_000)
        }
        return !paused
    }

    /** Drain queued jobs for one drive, oldest first, pause per job. */
    private suspend fun drainJobsForBackup(backupChatId: Long) {
        while (!paused) {
            val job = outboxDao.oldestForBackup(backupChatId) ?: return
            if (!awaitAuth()) return
            if (runJob(job)) {
                copyDone++
                publishQueueState()
            }
            if (!paused) {
                val pacing = jobPacingMillis()
                if (pacing > 0) delay(pacing)
            }
        }
    }

    /**
     * Run one queued job. Returns true when the job left the queue
     * (done or terminal), so copy progress can advance truthfully.
     */
    private suspend fun runJob(job: BackupOutboxEntity): Boolean {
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
            return true
        }
        queueState.value = queueState.value.copy(currentLabel = file.name)
        return try {
            process(file, job.backupChatId, job.jobType)
            outboxDao.deleteById(job.id)
            doneThisRun++
            publishQueueState()
            true
        } catch (error: CancellationException) {
            throw error
        } catch (error: TelegramException) {
            when {
                isCantEditMessage(error.message) -> {
                    // A caption Telegram will not let this account edit
                    // is terminal for this job — never an error loop.
                    failJobTerminal(job, error.message)
                    true
                }
                error.isNetworkFailure || error.code == 408 || error.code == 500 -> {
                    delay(15_000)
                    false
                }
                error.isRateLimit -> {
                    delay(((error.retryAfterSeconds ?: 5) + 1) * 1000L)
                    false // same job, checkpoint kept
                }
                else -> {
                    failJob(job, error.message)
                    job.attempts >= MAX_ATTEMPTS
                }
            }
        } catch (error: Exception) {
            failJob(job, error.message ?: error.javaClass.simpleName)
            job.attempts >= MAX_ATTEMPTS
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
        if (link?.mirroredBase == print && link.cloneMessageId != null) {
            // Fingerprint dedupe-skip. vc252: also restore DONE when a
            // cancel/fail path left the link PENDING with a matching
            // fingerprint, so it cannot sit Behind with zero jobs.
            if (link.state != BackupLinkEntity.STATE_DONE) {
                linkDao.upsert(
                    link.copy(
                        state = BackupLinkEntity.STATE_DONE,
                        lastError = null,
                        updatedAt = System.currentTimeMillis()
                    )
                )
            }
            return
        }
        val contentMismatch = link != null &&
            (link.contentHash != file.contentHash || link.sizeBytes != file.sizeBytes)
        if (link?.cloneMessageId != null && !contentMismatch) {
            // A copy is already known: mirror it, never forward a
            // duplicate — whatever the job type says.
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
                val td1Match = decoded?.fileId == file.id &&
                    decoded.sizeBytes == file.sizeBytes &&
                    (file.contentHash == null ||
                        decoded.contentHash == file.contentHash)
                // A copy the app itself retagged carries a fresh td1
                // id; its Telegram unique id still proves it is this
                // file's copy, so it is adopted, never duplicated.
                val uniqueMatch = file.remoteUniqueId != null &&
                    doc.uniqueFileId == file.remoteUniqueId &&
                    doc.sizeBytes == file.sizeBytes
                td1Match || uniqueMatch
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
        /** Linking-scan page size (same paging Sync uses). */
        const val SCAN_PAGE_SIZE = 100
        /** Proven-missing files queued per chunk before copying. */
        const val COPY_CHUNK = 10
    }
}
