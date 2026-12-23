package com.drdisagree.teledrive.data.repository

import com.drdisagree.teledrive.core.common.AppError
import com.drdisagree.teledrive.core.common.AppResult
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
import com.drdisagree.teledrive.domain.repository.SyncRepository
import java.util.UUID
import kotlin.random.Random
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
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
    private val activeChannel: ActiveChannel? = null,
    /**
     * vc257: main-drive sync before a full check, so files uploaded
     * from the PC enter the index before missing is judged. Null only
     * in older tests; production wiring always injects it.
     */
    private val syncRepository: SyncRepository? = null
) : BackupDriveRepository {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val queueState = MutableStateFlow(BackupQueueState(paused = true))
    private val drainMutex = Mutex()
    /** vc257: serialises queue-state persists so a finishing run's
     * re-pause write can never land after a racing Resume's write
     * with a stale paused value (fields are read inside the lock). */
    private val persistMutex = Mutex()
    /** vc257: bumped by every Pause/Resume/Sync/Cancel tap, so a
     * slow Cancel finishing after a newer tap cannot clobber the
     * newer action's queue state. */
    @Volatile private var actionEpoch = 0L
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
    // vc257 visible flood wait + scope notice, published on observeQueue().
    @Volatile private var floodWaitSeconds: Int? = null
    @Volatile private var floodWaitReason: String? = null
    @Volatile private var notice: String? = null
    // vc252 pending work scope merged while the coordinator runs.
    // vc257: full-check is per drive, never merged across drives.
    private val pendingScope = LinkedHashMap<Long, Boolean>()
    /**
     * vc257 cancel generation: Cancel bumps it before touching the
     * queue, and every enqueue/requeue captured under an older
     * generation is dropped (and removed if it landed in the race),
     * so a cancelled chunk can never leave pending rows behind.
     */
    @Volatile private var generation = 0L
    /**
     * vc257 scope restriction: Sync-now from Paused runs only this
     * drive; every other backup stays paused, and the queue returns
     * to Paused when the restricted run finishes. Resume clears it.
     */
    @Volatile private var onlyDriveChatId: Long? = null
    @Volatile private var onlyDriveTitle: String? = null
    /**
     * vc257: backup work starts only from his tap (Resume/Sync/
     * Create/Adopt) in this process. Files a main-drive sync discovers
     * before that are remembered as pending links only — opening the
     * app never starts copying by itself.
     */
    @Volatile private var explicitlyStarted = false
    /** vc257: true while the coordinator itself is syncing a main. */
    @Volatile private var mainSyncInFlight = false
    /**
     * vc257: remote document count at the last completed main sync
     * per main drive. Remote greater than local beyond this proof
     * means the index may be missing PC uploads: not caught up.
     */
    private val mainVerifiedRemote = HashMap<Long, Int>()
    /** Mains already synced in this coordinator run (several backups
     * can share one main; sync it once per run, never across runs). */
    private val mainsSyncedThisRun = HashSet<Long>()
    private val countsVersion = MutableStateFlow(0)
    /** vc257: consecutive transient failures per job in this run. */
    private val transientCounts = HashMap<Pair<String, Long>, Int>()
    private val floodCounts = HashMap<Pair<String, Long>, Int>()
    // Folder-path cache for scan/missing passes at 2294-5157 scale:
    // one resolver walk per folder, not per file.
    private val folderPathCache = HashMap<String?, String>()

    private suspend fun cachedPathOf(folderId: String?): String =
        folderPathCache.getOrPut(folderId) { folderPathResolver.pathOf(folderId) }

    /** Test seam: pacing between copy jobs (production jitter). */
    internal var jobPacingMillis: () -> Long = { Random.nextLong(300, 1200) }
    /** Test seam: pacing between linking-scan pages. */
    internal var scanPagePacingMillis: Long = 100
    /** Test seam: backoff before a transient-failure retry. */
    internal var transientBackoffMillis: (attempt: Int) -> Long = { attempt ->
        when (attempt) {
            1 -> 2_000L
            2 -> 5_000L
            else -> 10_000L
        }
    }
    /** Test seam: linking-scan batch bound (auto-continues past it). */
    internal var scanRunBoundOverride: Int? = null
    /** Test seam: run in runWork's finally after the atomic
     * restart/re-pause decision, planting a startWork in the exact
     * finish window the hunter found stranding scope. */
    internal var onCoordinatorFinishing: () -> Unit = {}

    init {
        // vc257: files a main-drive sync discovers (PC uploads) reach
        // backup through this bounded, pause-aware listener.
        syncRepository?.setSyncedFilesListener { chatId, fileIds ->
            onSyncedFiles(chatId, fileIds)
        }
        scope.launch { initialize() }
    }

    /**
     * vc257 sync-insert hook. While paused, before his first
     * Resume/Sync tap this process, during the coordinator's own main
     * sync, or for drives outside a restricted Sync-now run: pending
     * links only, no jobs, no network. Otherwise small batches queue
     * directly and large batches go through the bounded full-check
     * chunking, so pending can never explode from a sync discovery.
     */
    private suspend fun onSyncedFiles(chatId: Long, fileIds: List<String>) {
        if (!initialized) initDone.await()
        val backups = channelDao.all().filter {
            it.kind == StorageChannelEntity.KIND_BACKUP &&
                it.backupOfChatId == chatId &&
                it.backupAccess != StorageChannelEntity.ACCESS_NEEDS_ATTENTION
        }
        if (backups.isEmpty() || fileIds.isEmpty()) return
        val only = onlyDriveChatId
        val inScope = if (only == null) backups else backups.filter { it.chatId == only }
        val rememberOnly = paused || !explicitlyStarted || mainSyncInFlight ||
            inScope.isEmpty()
        if (rememberOnly) {
            for (fileId in fileIds) {
                val file = fileDao.byId(fileId) ?: continue
                if (file.trashedAt != null || file.chatId != chatId) continue
                for (backup in backups) rememberPendingLink(file, backup.chatId)
            }
            return
        }
        if (fileIds.size <= COPY_CHUNK) {
            for (fileId in fileIds) enqueueForFile(fileId)
        } else {
            for (fileId in fileIds) {
                val file = fileDao.byId(fileId) ?: continue
                if (file.trashedAt != null || file.chatId != chatId) continue
                for (backup in inScope) rememberPendingLink(file, backup.chatId)
            }
            startWork(inScope.map { it.chatId }, fullCheck = true)
        }
    }

    /**
     * vc252 first-launch quarantine + cold-start safety.
     *
     * First vc252 launch over the stale vc251 queue (~5505 rows on
     * Pranto's phone): heal locally BEFORE any backup network work.
     * Per Pranto's 2026-12-21 order, ALL pending backup job rows are
     * cleaned (jobs only — links, files, channels and copies stay;
     * Resume later re-derives work by checking existing copies), then
     * stay Paused with a truthful removed/kept summary until explicit
     * Resume/Sync. Nothing is copied or deleted here.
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
                    // vc257: a Pause/Cancel tap that already landed
                    // during initialize wins over the quarantine
                    // message; the queue simply stays paused.
                    quarantined = !userPauseOverride
                    healMessage = if (userPauseOverride) {
                        null
                    } else {
                        "Old backup queue cleaned: $removed stale " +
                            "job${if (removed == 1) "" else "s"} removed, $kept kept. " +
                            "Nothing was copied or deleted. " +
                            "Press Resume or Sync now to continue."
                    }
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
            // vc257: a Pause tap during initialize persists even when
            // initialize itself failed partway.
            if (userPauseOverride) {
                paused = true
                runCatching { persistQueueState() }
            }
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
        // Pranto order 2026-12-21: clean ALL pending backup job rows
        // on first vc252 open. Jobs only — backup links stay (they
        // are the light index Resume re-derives work from), files,
        // channels and copies in backup drives are never touched.
        val removed = outboxDao.count()
        outboxDao.deleteAll()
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
        return removed to 0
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
            copyDone = copyDone,
            floodWaitSeconds = if (paused) null else floodWaitSeconds,
            floodWaitReason = if (paused) null else floodWaitReason,
            notice = notice
        )
    }

    private suspend fun persistQueueState() = persistMutex.withLock {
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
                    val main = mainChatId?.let { byId[it] }
                    val localCount = counts.firstOrNull {
                        it.chatId == mainChatId
                    }?.count ?: 0
                    // vc257: remote documents beyond the local index,
                    // past the last completed main-sync proof, mean
                    // PC uploads may be missing from the index: the
                    // backup must not claim caught up. (Remote counts
                    // include split parts/trashed documents, which is
                    // why a completed main sync records its proof
                    // instead of comparing raw counts forever.)
                    val remoteCount = main?.remoteFileCount ?: 0
                    val verifiedRemote = mainChatId?.let {
                        synchronized(mainVerifiedRemote) { mainVerifiedRemote[it] }
                    }
                    val mainUnchecked = backup && main != null &&
                        remoteCount > localCount &&
                        (verifiedRemote == null || remoteCount > verifiedRemote)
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
                            main = main,
                            localCount = localCount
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
                        scanChecked = scanById[channel.chatId]?.scannedCount ?: 0,
                        mainUnchecked = mainUnchecked,
                        unmatched = backup && channel.backupOfChatId == null
                    )
                }
        }.combine(countsVersion) { drives, _ -> drives }
            .distinctUntilChanged()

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
            } else if (existing?.backupOfChatId == null) {
                // vc257: title-only matching kept, but an unmatched
                // backup is needs-attention, never silently counted.
                needsAttention++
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
            explicitlyStarted = true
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
        actionEpoch++
        initDone.await()
        val backup = channelDao.byId(backupChatId)
        if (backup == null) {
            queueState.value = queueState.value.copy(
                lastError = "That backup drive is no longer listed."
            )
            publishQueueState()
            return
        }
        if (backup.backupAccess == StorageChannelEntity.ACCESS_NEEDS_ATTENTION) {
            // vc257: never a silent no-op, and never unpauses anything.
            queueState.value = queueState.value.copy(
                lastError = "${backup.title} needs attention: " +
                    (backup.backupAccessReason ?: "this account cannot administer it") +
                    ". Sync cannot run until access is fixed."
            )
            publishQueueState()
            SafeLog.w(TAG, "vc257 sync skipped needs-attention backup")
            return
        }
        if (backup.backupOfChatId == null) {
            queueState.value = queueState.value.copy(
                lastError = "${backup.title} could not be matched to a main " +
                    "drive, so there is nothing to sync. Adopt existing " +
                    "backups again, or create a new backup drive."
            )
            publishQueueState()
            SafeLog.w(TAG, "vc257 sync skipped unmatched backup")
            return
        }
        explicitlyStarted = true
        // vc257 scope: Sync-now from Paused runs ONLY this drive.
        // Other backups stay paused, the UI says so plainly, and the
        // queue returns to Paused when this run finishes. Resume is
        // the one action that runs every backup.
        if (paused || quarantined) {
            paused = false
            userPauseOverride = false
            quarantined = false
            healMessage = null
            onlyDriveChatId = backupChatId
            onlyDriveTitle = backup.title
            notice = "Syncing only ${backup.title}. Other backups stay " +
                "paused — press Resume to run all backups."
            persistQueueState()
            SafeLog.w(TAG, "vc257 sync-now restricted run drive=$backupChatId")
        } else if (onlyDriveChatId != null && onlyDriveChatId != backupChatId) {
            onlyDriveChatId = backupChatId
            onlyDriveTitle = backup.title
            notice = "Syncing only ${backup.title}. Other backups stay " +
                "paused — press Resume to run all backups."
            publishQueueState()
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
        // vc253: a trashed file never creates backup links/jobs. The
        // publish drainer calls this after a trash caption lands;
        // cloning a trashed file into backups is pure waste and grows
        // the pending queue the user is trying to drain.
        if (file.trashedAt != null) return
        val chatId = file.chatId ?: return
        if (file.messageId == null) return
        val source = channelDao.byId(chatId) ?: return
        if (source.kind == StorageChannelEntity.KIND_BACKUP) return // never clone a clone
        val backups = channelDao.all().filter {
            it.kind == StorageChannelEntity.KIND_BACKUP && it.backupOfChatId == chatId &&
                it.backupAccess != StorageChannelEntity.ACCESS_NEEDS_ATTENTION
        }
        if (backups.isEmpty()) return
        val gen = generation
        val only = onlyDriveChatId
        val runnable = mutableListOf<Long>()
        for (backup in backups) {
            if (paused || (only != null && backup.chatId != only)) {
                // vc251/vc257: Pause (or a restricted Sync-now run for
                // another drive) halts pending growth for this backup.
                // Remember the link as PENDING; Resume re-queues it.
                // No outbox row is added while held.
                rememberPendingLink(file, backup.chatId)
            } else {
                enqueue(file, backup.chatId, gen)
                runnable += backup.chatId
            }
        }
        if (runnable.isNotEmpty()) {
            startWork(runnable, fullCheck = false)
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
        // vc257: never overwrite hash/size on a link that already has
        // a clone. The clone's fingerprint is the proof of what is
        // backed up; overwriting it while paused made a stale clone
        // read as DONE after a content change. Name/folder may move
        // (mirror-able); content change is detected on Resume
        // against the preserved fingerprint and re-cloned.
        val hasClone = link?.cloneMessageId != null
        linkDao.upsert(
            (link ?: BackupLinkEntity(
                sourceFileId = file.id,
                backupChatId = backupChatId,
                sourceChatId = file.chatId ?: 0
            )).copy(
                sourceChatId = file.chatId ?: 0,
                name = file.name,
                folderPath = folderPathResolver.pathOf(file.folderId),
                sizeBytes = if (hasClone) link!!.sizeBytes else file.sizeBytes,
                contentHash = if (hasClone) link!!.contentHash else file.contentHash,
                state = BackupLinkEntity.STATE_PENDING,
                updatedAt = System.currentTimeMillis()
            )
        )
    }

    private suspend fun enqueue(
        file: FileEntity,
        backupChatId: Long,
        expectedGeneration: Long = generation
    ) {
        // vc257: a Cancel that landed before this enqueue drops it;
        // one that lands during it is caught by the recheck below.
        if (paused || expectedGeneration != generation) return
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
        var insertedId = -1L
        if (existingJob == null) {
            insertedId = outboxDao.enqueue(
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
        if (expectedGeneration != generation && insertedId > 0) {
            // Cancel raced this enqueue: remove only the row THIS
            // call inserted, by its own id. A row a post-Cancel
            // Resume/hook queued for the same file is a different
            // row and must survive (vc257 hunter finding).
            outboxDao.deleteById(insertedId)
        }
    }

    override suspend fun pauseQueue() {
        actionEpoch++
        // vc252: Pause lands immediately, in every stage, even while
        // initialize() or a Resume/Sync call is still in flight. The
        // coordinator checks this flag before every scan page, queue
        // chunk and copy job, so work halts within the in-flight
        // batch. It persists across reopen/process death; only an
        // explicit Resume/Sync clears it.
        paused = true
        userPauseOverride = true
        onlyDriveChatId = null
        onlyDriveTitle = null
        // vc257: a restricted-run notice must not outlive the Pause
        // that superseded the run it described.
        notice = null
        floodWaitSeconds = null
        floodWaitReason = null
        stage = BackupStage.IDLE
        publishQueueState()
        if (initialized) persistQueueState()
        SafeLog.w(TAG, "vc252 queue paused pending=${outboxDao.count()}")
    }

    override suspend fun resumeQueue() {
        actionEpoch++
        initDone.await()
        explicitlyStarted = true
        paused = false
        userPauseOverride = false
        quarantined = false
        healMessage = null
        onlyDriveChatId = null
        onlyDriveTitle = null
        notice = null
        persistQueueState()
        val scopeIds = channelDao.all()
            .filter {
                it.kind == StorageChannelEntity.KIND_BACKUP &&
                    it.backupAccess != StorageChannelEntity.ACCESS_NEEDS_ATTENTION &&
                    it.backupOfChatId != null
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
        // vc257: bump the generation first so any enqueue/requeue
        // captured before this Cancel is dropped, stop the
        // coordinator and wait for it, and only then delete job
        // rows — the old order let a chunk enqueue land after
        // deleteAll and survive the Cancel. NonCancellable so a
        // Cancel issued from inside the coordinator still completes.
        // Hunter fix: delete only the row ids captured at Cancel
        // start (this generation's queue). A Resume/upload hook
        // that lands while the coordinator is joining queues
        // NEW-generation rows; deleteAll wiped those too. Rows an
        // old-generation enqueue lands after the snapshot remove
        // themselves by id in enqueue's generation recheck.
        val epoch = ++actionEpoch
        // Capture the caller's job BEFORE withContext(NonCancellable):
        // NonCancellable replaces the Job element in the context, so
        // reading currentCoroutineContext()[Job] inside that block
        // never equals the coordinator job and a Cancel issued from
        // inside the coordinator took the cancelAndJoin branch —
        // joining itself inside NonCancellable, a permanent deadlock
        // (vc257 CI: cancel-during-copy timeout).
        val callerJob = currentCoroutineContext()[Job]
        generation++
        paused = true
        userPauseOverride = true
        onlyDriveChatId = null
        onlyDriveTitle = null
        notice = null
        floodWaitSeconds = null
        floodWaitReason = null
        stage = BackupStage.IDLE
        publishQueueState()
        withContext(NonCancellable) {
            if (initialized) persistQueueState()
            val ownRowIds = outboxDao.all().map { it.id }
            val job = workJob
            workJob = null
            synchronized(pendingScope) { pendingScope.clear() }
            if (job != null) {
                // Self (or a child of the coordinator): cancel only,
                // never join — the coordinator cannot complete while
                // it is the one waiting in this call. It unwinds via
                // the paused/generation checks and cancellation.
                val fromCoordinator = generateSequence(callerJob) { it?.parent }
                    .any { it == job }
                if (fromCoordinator) {
                    job.cancel()
                } else {
                    job.cancelAndJoin()
                }
            }
            // Chunked: a stale queue can hold thousands of rows.
            ownRowIds.chunked(500).forEach { outboxDao.deleteByIds(it) }
            transientCounts.clear()
            floodCounts.clear()
        }
        // A newer Pause/Resume/Sync tap during the join owns the
        // visible state now; this Cancel must not clear it.
        if (actionEpoch == epoch) {
            queueState.value = queueState.value.copy(
                running = false,
                currentLabel = null,
                lastError = null
            )
            publishQueueState()
        }
        SafeLog.w(TAG, "vc257 queue cancelled pendingJobsRemoved=true paused=true")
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
            for (id in scopeIds) {
                // Per-scope full-check: a hook drain for one drive
                // never upgrades (or downgrades) another drive's check.
                pendingScope[id] = (pendingScope[id] ?: false) || fullCheck
            }
            if (workJob?.isActive == true) return
            workJob = scope.launch { runWork() }
        }
    }

    private suspend fun runWork(): Unit = drainMutex.withLock {
        val gen = generation
        val ranDrives = HashSet<Long>()
        doneThisRun = 0
        linkedThisRun = 0
        transientCounts.clear()
        floodCounts.clear()
        mainsSyncedThisRun.clear()
        queueState.value = queueState.value.copy(running = true, lastError = null)
        publishQueueState()
        try {
            while (!paused && gen == generation) {
                val batch: List<Pair<Long, Boolean>>
                synchronized(pendingScope) {
                    val only = onlyDriveChatId
                    batch = pendingScope.entries
                        .filter { only == null || it.key == only }
                        .map { it.key to it.value }
                    batch.forEach { pendingScope.remove(it.first) }
                }
                if (batch.isEmpty()) break
                for ((backupChatId, full) in batch) {
                    if (paused || gen != generation) break
                    try {
                        workBackup(backupChatId, full, gen) {
                            ranDrives += backupChatId
                        }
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
            floodWaitSeconds = null
            floodWaitReason = null
            // vc257 hunter fix: the restart/re-pause decision and
            // the workJob handover happen atomically under the same
            // lock startWork merges scope under. Before, a startWork
            // landing after the restart check but before this job
            // completed saw workJob still active, launched nothing,
            // and its scope stranded while the queue re-paused with
            // a false "Synced only" notice. Now: pending scope that
            // can run restarts the coordinator (workJob swapped in
            // the lock); otherwise workJob is cleared in the lock,
            // so a startWork a moment later launches a fresh
            // coordinator instead of merging into a dead one. A
            // newer coordinator (Resume racing a Cancel) is never
            // clobbered: only this job may hand over its own slot.
            // The restricted notice is posted only when the
            // restricted drive actually ran in this run.
            val selfJob = currentCoroutineContext()[Job]
            var repause = false
            synchronized(pendingScope) {
                if (workJob == selfJob) {
                    val only = onlyDriveChatId
                    val runnablePending = pendingScope.keys.any {
                        only == null || it == only
                    }
                    if (runnablePending && !paused && gen == generation) {
                        workJob = scope.launch { runWork() }
                    } else {
                        workJob = null
                        if (only != null && !paused && gen == generation &&
                            only in ranDrives
                        ) {
                            notice = "Synced only " +
                                "${onlyDriveTitle ?: "one backup drive"}. " +
                                "Other backups stayed paused — press " +
                                "Resume to run all backups."
                            onlyDriveChatId = null
                            onlyDriveTitle = null
                            paused = true
                            repause = true
                        }
                    }
                }
            }
            onCoordinatorFinishing()
            if (workJob == null) {
                queueState.value = queueState.value.copy(
                    running = false,
                    currentLabel = null
                )
            }
            publishQueueState()
            if (repause) {
                withContext(NonCancellable) {
                    runCatching { persistQueueState() }
                }
            }
        }
    }

    private suspend fun workBackup(
        backupChatId: Long,
        fullCheck: Boolean,
        gen: Long,
        onStarted: () -> Unit = {}
    ) {
        val backup = channelDao.byId(backupChatId) ?: return
        if (backup.kind != StorageChannelEntity.KIND_BACKUP) return
        if (backup.backupAccess == StorageChannelEntity.ACCESS_NEEDS_ATTENTION) return
        val mainChatId = backup.backupOfChatId ?: return
        // Past validation: this drive actually ran (the restricted
        // "Synced only" notice is gated on it).
        onStarted()
        stageDriveTitle = backup.title
        stageDriveChatId = backupChatId

        // vc257: sync the main drive BEFORE judging missing on a full
        // check, so files uploaded from the PC are in the index and
        // get backed up instead of a false "Caught up" over the
        // stale local index. Pause is checked before and after; a
        // failed or partial main sync queues no new copies and never
        // claims caught up (already-queued jobs still drain below,
        // because process() probes for an existing copy first).
        var mainSyncOk = true
        if (fullCheck) {
            if (paused || gen != generation) return
            stage = BackupStage.SYNCING_MAIN
            copyTotal = null
            copyDone = 0
            publishQueueState()
            mainSyncOk = syncMainDrive(backup, mainChatId)
            if (paused || gen != generation) return
        }

        val mainFiles = fileDao.boundRowsInChat(mainChatId)
            .filter { it.messageId != null && it.trashedAt == null }

        var scanComplete = scanStateDao.byId(backupChatId)?.complete ?: false
        if (fullCheck && mainSyncOk && mainFiles.isNotEmpty() && !scanComplete) {
            scanComplete = scanBackup(backup, mainFiles)
            if (paused) return
        }
        if (mainFiles.isEmpty()) {
            // Proven-empty main (All Google Drive): nothing to check
            // or copy; caught-up stands. Drain any stale jobs only.
            // Only proven when the main sync completed (vc257): an
            // empty local index over a non-empty remote channel is
            // not proof of empty.
            if (fullCheck && mainSyncOk) {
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
        val missing = if (fullCheck && mainSyncOk && scanComplete) {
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

        drainJobsForBackup(backupChatId, gen)
        if (paused || gen != generation) return

        for (chunk in unqueuedMissing.chunked(COPY_CHUNK)) {
            if (paused || gen != generation) return
            stage = BackupStage.QUEUEING_MISSING
            publishQueueState()
            for (file in chunk) {
                if (paused || gen != generation) return
                enqueue(file, backupChatId, gen)
            }
            stage = BackupStage.COPYING
            publishQueueState()
            drainJobsForBackup(backupChatId, gen)
            if (paused || gen != generation) return
        }
        SafeLog.w(
            TAG,
            "vc252 backup work done drive=$backupChatId scanComplete=$scanComplete " +
                "copyTotal=$copyTotal copyDone=$copyDone pending=${outboxDao.count()}"
        )
    }

    /**
     * vc257: one bounded main-drive sync before a full check. True
     * only when the scan provably completed, which also records the
     * remote-count proof the counts use. Any failure or partial scan
     * leaves a plain-words lastError and returns false.
     */
    private suspend fun syncMainDrive(
        backup: StorageChannelEntity,
        mainChatId: Long
    ): Boolean {
        if (mainChatId in mainsSyncedThisRun) return true
        val main = channelDao.byId(mainChatId)
        val remoteCount = main?.remoteFileCount ?: 0
        val sync = syncRepository
        if (sync == null) {
            val localCount = fileDao.boundRowsInChat(mainChatId)
                .count { it.messageId != null && it.trashedAt == null }
            if (remoteCount > localCount) {
                queueState.value = queueState.value.copy(
                    lastError = "The main drive ${main?.title ?: ""} has " +
                        "not been checked for new files, so " +
                        "${backup.title} cannot be called caught up yet."
                )
                publishQueueState()
                return false
            }
            return true
        }
        if (!awaitAuth()) return false
        mainSyncInFlight = true
        val result = try {
            sync.syncChat(mainChatId) { !paused }
        } finally {
            mainSyncInFlight = false
        }
        if (paused) return false
        return when (result) {
            is AppResult.Success -> {
                val stats = result.value
                when {
                    !stats.complete -> {
                        queueState.value = queueState.value.copy(
                            lastError = "Checking the main drive " +
                                "${main?.title ?: ""} stopped before it " +
                                "finished, so ${backup.title} is not " +
                                "proven caught up. Press Resume to retry."
                        )
                        publishQueueState()
                        false
                    }
                    stats.lockedFiles > 0 -> {
                        queueState.value = queueState.value.copy(
                            lastError = "${stats.lockedFiles} encrypted " +
                                "file${if (stats.lockedFiles == 1) "" else "s"} " +
                                "in the main drive ${main?.title ?: ""} " +
                                "could not be read yet, so ${backup.title} " +
                                "is not proven caught up."
                        )
                        publishQueueState()
                        false
                    }
                    else -> {
                        mainsSyncedThisRun += mainChatId
                        synchronized(mainVerifiedRemote) {
                            mainVerifiedRemote[mainChatId] = remoteCount
                        }
                        countsVersion.value++
                        SafeLog.w(
                            TAG,
                            "vc257 main sync complete main=$mainChatId " +
                                "inserted=${stats.inserted} updated=${stats.updated} " +
                                "remoteCount=$remoteCount"
                        )
                        true
                    }
                }
            }
            is AppResult.Failure -> {
                val reason = when (val error = result.error) {
                    is AppError.RateLimited ->
                        "Telegram flood wait (${error.retryAfterSeconds}s)"
                    is AppError.TelegramError -> error.message
                    else -> error.toString()
                }
                queueState.value = queueState.value.copy(
                    lastError = "Could not check the main drive " +
                        "${main?.title ?: ""} for new files: $reason. " +
                        "${backup.title} is not proven caught up. " +
                        "Press Resume to retry."
                )
                publishQueueState()
                SafeLog.w(TAG, "vc257 main sync failed main=$mainChatId: $reason")
                false
            }
        }
    }

    /**
     * vc257 flood wait: visible countdown in plain words, sliced so
     * Pause interrupts it within a quarter second. False when Pause
     * landed during the wait.
     */
    private suspend fun awaitFloodWait(seconds: Int, what: String): Boolean {
        var remainingMs = (seconds + 1) * 1000L
        floodWaitReason = "Telegram flood wait while $what — " +
            "waiting so Telegram does not block the account. " +
            "Pause stops this at once."
        while (remainingMs > 0) {
            if (paused) {
                floodWaitSeconds = null
                floodWaitReason = null
                publishQueueState()
                return false
            }
            floodWaitSeconds = ((remainingMs + 999) / 1000).toInt()
            publishQueueState()
            val slice = minOf(250L, remainingMs)
            delay(slice)
            remainingMs -= slice
        }
        floodWaitSeconds = null
        floodWaitReason = null
        publishQueueState()
        return !paused
    }

    /** Sliced delay; false when Pause landed during it. */
    private suspend fun delayUnlessPaused(millis: Long): Boolean {
        var remaining = millis
        while (remaining > 0) {
            if (paused) return false
            val slice = minOf(250L, remaining)
            delay(slice)
            remaining -= slice
        }
        return !paused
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
     * only when the scan provably finished: channel end reached
     * (next cursor 0, or a page holding only the cursor document),
     * or every main file linked. An empty-documents page with a
     * live cursor is a page of non-document messages, never the end.
     * The per-batch bound only checkpoints and publishes progress;
     * while unpaused the scan auto-continues in the next batch
     * instead of stopping silently. No caption is edited here —
     * copies are adopted exactly as found, so a can't-edit copy can
     * never error or loop.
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
        // vc257: link intent written before a forward records the
        // clone id, so a crash between forward and link completion
        // still matches deterministically by that id.
        val sourceByCloneId = links.values
            .filter { it.cloneFileId != null && it.sourceFileId in unlinked }
            .associate { it.cloneFileId!! to it.sourceFileId }
        val runBound = scanRunBoundOverride ?: maxOf(2_000, mainFiles.size * 2)
        var scannedThisRun = 0
        var complete = false
        while (!paused && unlinked.isNotEmpty()) {
            if (!awaitAuth()) break
            val page = fetchScanPage(backupChatId, cursor) ?: break
            if (paused) break
            if (page.documents.isEmpty()) {
                // vc257: complete only when the cursor is exhausted.
                // A page of non-document messages maps to zero
                // documents with a live cursor — keep paging.
                if (page.nextFromMessageId == 0L) {
                    complete = true
                    scanStateDao.upsert(
                        BackupScanStateEntity(
                            backupChatId = backupChatId,
                            cursorMessageId = 0,
                            scannedCount = scanned,
                            complete = true,
                            updatedAt = System.currentTimeMillis()
                        )
                    )
                    break
                }
                if (cursor != 0L && page.nextFromMessageId >= cursor) {
                    queueState.value = queueState.value.copy(
                        lastError = "Checking existing copies stopped: " +
                            "Telegram returned the same page twice. " +
                            "Progress is kept; press Resume to retry."
                    )
                    break
                }
                cursor = page.nextFromMessageId
                scannedThisRun += SCAN_PAGE_SIZE
                scanStateDao.upsert(
                    BackupScanStateEntity(
                        backupChatId = backupChatId,
                        cursorMessageId = cursor,
                        scannedCount = scanned,
                        complete = false,
                        updatedAt = System.currentTimeMillis()
                    )
                )
                checkedCount = scanned
                publishQueueState()
                if (scannedThisRun >= runBound) scannedThisRun = 0
                if (scanPagePacingMillis > 0) delay(scanPagePacingMillis)
                continue
            }
            val linkedNow = mutableListOf<BackupLinkEntity>()
            for (doc in page.documents) {
                val decoded = manifestCodec.decode(doc.caption)
                val td1File = decoded?.fileId?.let { unlinked[it] }
                    ?: decoded?.fileId?.let { sourceByCloneId[it] }
                        ?.let { unlinked[it] }
                // vc257: fresh-id app clones carry a clone id that is
                // not the source id, so the unique-id fallback must
                // run whenever the decoded id is not an unlinked
                // source — not only when the caption fails to decode.
                // Exactly one unlinked file may share the identity,
                // and size (and hash, when present) must agree.
                val file = td1File ?: if (decoded?.isPart == true) {
                    null
                } else {
                    byUnique[doc.uniqueFileId]
                        ?.takeIf { it.id in unlinked && doc.sizeBytes == it.sizeBytes }
                } ?: continue
                if (decoded != null &&
                    (decoded.sizeBytes != file.sizeBytes ||
                        (file.contentHash != null &&
                            decoded.contentHash != null &&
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
            // vc257: a page holding only the cursor document is the
            // channel end wearing an anchor, not another page.
            val cursorOnlyPage = cursor != 0L &&
                page.documents.size == 1 &&
                page.documents[0].messageId == cursor
            val progressed = nextCursor != 0L &&
                (cursor == 0L || nextCursor < cursor)
            cursor = nextCursor
            if (unlinked.isEmpty() || cursor == 0L || cursorOnlyPage) {
                complete = true
            }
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
                // vc257: the bound is a batch checkpoint with live
                // progress, never a silent stop. While unpaused the
                // scan auto-continues in the next batch; Pause is
                // re-checked at the top of every page.
                SafeLog.w(
                    TAG,
                    "vc257 scan batch bound drive=$backupChatId scanned=$scanned " +
                        "cursor=$cursor unlinked=${unlinked.size} continuing=true"
                )
                scannedThisRun = 0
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
                    if (!awaitFloodWait(
                            error.retryAfterSeconds ?: 5,
                            "checking existing copies"
                        )
                    ) {
                        return null
                    }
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
                if (!delayUnlessPaused(2_000L * failures)) return null
            } catch (error: Exception) {
                if (++failures >= 3) {
                    queueState.value = queueState.value.copy(
                        lastError = "Checking existing copies stopped: " +
                            (error.message ?: error.javaClass.simpleName) +
                            ". Progress is kept; press Resume to retry."
                    )
                    return null
                }
                if (!delayUnlessPaused(2_000L * failures)) return null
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
    private suspend fun drainJobsForBackup(backupChatId: Long, gen: Long) {
        while (!paused && gen == generation) {
            val job = outboxDao.oldestForBackup(backupChatId) ?: return
            if (!awaitAuth()) return
            if (runJob(job, gen)) {
                copyDone++
                publishQueueState()
            }
            if (!paused && gen == generation) {
                val pacing = jobPacingMillis()
                if (pacing > 0) delayUnlessPaused(pacing)
            }
        }
    }

    /**
     * Run one queued job. Returns true when the job left the queue
     * (done or terminal), so copy progress can advance truthfully.
     */
    private suspend fun runJob(job: BackupOutboxEntity, gen: Long): Boolean {
        val file = fileDao.byId(job.sourceFileId)
        // vc257: recheck at run time — a file trashed or moved to
        // another drive after its job was queued is never cloned.
        // The job is dropped; files, clones and links stay as they are.
        if (file != null && file.chatId != null && file.messageId != null) {
            val link = linkDao.byKey(job.sourceFileId, job.backupChatId)
            val backup = channelDao.byId(job.backupChatId)
            val moved = (link != null && link.sourceChatId != 0L &&
                file.chatId != link.sourceChatId) ||
                (backup?.backupOfChatId != null &&
                    file.chatId != backup.backupOfChatId)
            if (file.trashedAt != null || moved) {
                SafeLog.w(
                    TAG,
                    "vc257 job dropped trashed=${file.trashedAt != null} " +
                        "moved=$moved file=${file.id}"
                )
                outboxDao.deleteById(job.id)
                return true
            }
        }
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
            if (!process(file, job.backupChatId, job.jobType)) {
                // Paused mid-copy: job row stays queued, link state
                // is consistent for Resume, nothing counts as done.
                publishQueueState()
                return false
            }
            outboxDao.deleteById(job.id)
            transientCounts.remove(job.sourceFileId to job.backupChatId)
            floodCounts.remove(job.sourceFileId to job.backupChatId)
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
                    // vc257: bounded consecutive retries with backoff,
                    // then park with a visible error. The old shape
                    // slept 15s and retried the same oldest job
                    // forever, wedging every other drive.
                    parkTransient(job, file, error.message, gen)
                }
                error.isRateLimit -> {
                    val key = job.sourceFileId to job.backupChatId
                    val floods = (floodCounts[key] ?: 0) + 1
                    floodCounts[key] = floods
                    if (floods > MAX_FLOOD_WAITS) {
                        parkTransient(
                            job, file,
                            "Telegram kept flood-waiting this copy",
                            gen, forcePark = true
                        )
                    } else {
                        awaitFloodWait(
                            error.retryAfterSeconds ?: 5,
                            "copying ${file.name}"
                        )
                        false // same job, checkpoint kept
                    }
                }
                else -> {
                    failJob(job, error.message, gen)
                    job.attempts >= MAX_ATTEMPTS
                }
            }
        } catch (error: Exception) {
            failJob(job, error.message ?: error.javaClass.simpleName, gen)
            job.attempts >= MAX_ATTEMPTS
        }
    }

    /**
     * vc257 transient-failure parking: count the attempt durably,
     * show it, move the job to the back so other files and drives
     * proceed, and after [MAX_TRANSIENT_ATTEMPTS] consecutive
     * failures this run remove the job and park the link as PENDING
     * with its lastError — the next Resume re-derives it. Returns
     * true when the job left the queue.
     */
    private suspend fun parkTransient(
        job: BackupOutboxEntity,
        file: FileEntity,
        reason: String,
        gen: Long,
        forcePark: Boolean = false
    ): Boolean {
        val key = job.sourceFileId to job.backupChatId
        val attempts = (transientCounts[key] ?: 0) + 1
        transientCounts[key] = attempts
        val park = forcePark || attempts >= MAX_TRANSIENT_ATTEMPTS
        val message = "Copying ${file.name} stopped after $attempts " +
            "attempt${if (attempts == 1) "" else "s"} this run: $reason. " +
            (if (park) {
                "It is parked for now and will retry on the next " +
                    "Resume; other files and drives keep going."
            } else {
                "Retrying after a short wait; other files go first."
            })
        linkDao.byKey(job.sourceFileId, job.backupChatId)?.let {
            linkDao.upsert(
                it.copy(
                    state = BackupLinkEntity.STATE_PENDING,
                    attempts = it.attempts + 1,
                    lastError = message,
                    updatedAt = System.currentTimeMillis()
                )
            )
        }
        queueState.value = queueState.value.copy(lastError = message)
        publishQueueState()
        outboxDao.deleteById(job.id)
        if (park) {
            SafeLog.w(TAG, "vc257 transient job parked attempts=$attempts")
            return true
        }
        if (gen == generation && !paused) {
            val requeuedId = outboxDao.enqueue(
                job.copy(
                    id = 0,
                    attempts = job.attempts + 1,
                    createdAt = System.currentTimeMillis()
                )
            )
            if (gen != generation && requeuedId > 0) {
                // Cancel raced the requeue: drop only this row, by
                // id — never a post-Cancel row for the same file.
                outboxDao.deleteById(requeuedId)
                return true
            }
        }
        delayUnlessPaused(transientBackoffMillis(attempts))
        return false
    }

    private suspend fun failJob(
        job: BackupOutboxEntity,
        message: String,
        gen: Long = generation
    ) {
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
            // vc257: never requeue across a Cancel generation.
            outboxDao.deleteById(job.id)
            if (gen == generation) {
                val requeuedId = outboxDao.enqueue(
                    job.copy(
                        id = 0,
                        attempts = job.attempts + 1,
                        createdAt = System.currentTimeMillis()
                    )
                )
                if (gen != generation && requeuedId > 0) {
                    outboxDao.deleteById(requeuedId)
                }
            }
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

    /** True when the job completed; false when Pause stopped it
     * mid-copy and the job must stay queued for Resume. */
    private suspend fun process(
        file: FileEntity,
        backupChatId: Long,
        jobType: String
    ): Boolean {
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
            return true
        }
        val contentMismatch = link != null &&
            (link.contentHash != file.contentHash || link.sizeBytes != file.sizeBytes)
        if (link?.cloneMessageId != null && !contentMismatch) {
            // A copy is already known: mirror it, never forward a
            // duplicate — whatever the job type says.
            return mirrorCaption(file, link)
        }
        return clone(file, backupChatId, link, folderPathOverride = null)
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

    private suspend fun mirrorCaption(
        file: FileEntity,
        link: BackupLinkEntity
    ): Boolean {
        if (paused) return false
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
                    for ((index, part) in linkParts.withIndex()) {
                        // Pause between split-part caption edits:
                        // edits so far are idempotent, Resume
                        // re-mirrors the whole set.
                        if (paused) return false
                        part.cloneMessageId?.let { messageId ->
                            telegramClient.editCaption(
                                link.backupChatId,
                                messageId,
                                manifestCodec.encode(manifests[index], file.isEncrypted)
                            )
                        }
                    }
                } else {
                    if (paused) return false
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
        return true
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
        useFolderIdOverride: Boolean = false,
        /** Backup copies honour Pause mid-copy; a manual
         * copy-to-drive the user just tapped does not. */
        respectPause: Boolean = false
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
                if (respectPause && paused) {
                    // Between split-part forward chunks: a partial
                    // set is cleaned up whole, so Resume forwards
                    // the complete set once — never a duplicate
                    // partial plus a second complete set.
                    cleanup(destChatId, landed)
                    landed.clear()
                    throw PausedMidCopy(emptyList())
                }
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
                if (respectPause && paused) {
                    // Every part landed; keep the set and hand its
                    // ids back so the link records them and Resume
                    // only labels/mirrors — no re-forward.
                    throw PausedMidCopy(finalIds.map { it to docs[it] })
                }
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
            for ((index, messageId) in finalIds.withIndex()) {
                if (respectPause && paused) {
                    throw PausedMidCopy(finalIds.map { it to docs[it] })
                }
                telegramClient.editCaption(
                    destChatId,
                    messageId,
                    manifestCodec.encode(manifests[index], file.isEncrypted)
                )
            }
            return finalIds.map { it to docs[it] }
        } catch (error: PausedMidCopy) {
            // Landed set is either complete (kept for Resume) or
            // already cleaned up above; never delete it here.
            throw error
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

    /** True when the clone completed (or an existing copy was
     * adopted); false when Pause stopped it mid-copy with the link
     * left consistent for Resume. */
    private suspend fun clone(
        file: FileEntity,
        backupChatId: Long,
        existing: BackupLinkEntity?,
        folderPathOverride: String?,
        respectPause: Boolean = true
    ): Boolean {
        if (respectPause && paused) return false
        // Adopt an already-forwarded copy (external mirror kept the source td1):
        // find by caption probe, retag to a fresh clone id, never re-copy bytes.
        if (!file.isEncrypted && existing?.cloneMessageId == null &&
            filePartDao.partsOf(file.id).size <= 1) {
            // vc257: a fresh-id app clone's caption contains neither
            // the source id nor the unique id, so probing by source
            // id alone could never find it. Probe also by the link
            // intent clone id, the content hash and the name (all in
            // the caption), then let identity checks decide. The
            // name query stays: when the content hash is unknown it
            // is the only searchable caption field that can surface
            // a fresh-id copy for the unique-id identity check.
            // Hunter fix: a probe SEARCH FAILURE (flood, transient)
            // is not "no copy exists". OrThrow propagates it to
            // runJob, which flood-waits / parks the job bounded
            // with a visible lastError — forwarding on a failed
            // probe is exactly how duplicates are made.
            val queries = listOfNotNull(
                file.id,
                existing?.cloneFileId,
                file.contentHash,
                file.name.takeIf { it.isNotBlank() }
            ).distinct()
            val found = queries.flatMap { query ->
                telegramClient.searchDocumentsByCaptionOrThrow(backupChatId, query)
            }.distinctBy { it.messageId }
            fun decodedOf(doc: com.drdisagree.teledrive.core.telegram.RemoteDocument) =
                manifestCodec.decode(doc.caption)
            val td1Match = found.firstOrNull { doc ->
                val decoded = decodedOf(doc)
                (decoded?.fileId == file.id ||
                    (existing?.cloneFileId != null &&
                        decoded?.fileId == existing.cloneFileId)) &&
                    decoded.sizeBytes == file.sizeBytes &&
                    (file.contentHash == null ||
                        decoded.contentHash == null ||
                        decoded.contentHash == file.contentHash)
            }
            // A copy the app itself retagged carries a fresh td1 id;
            // its Telegram unique id still proves it is this file's
            // copy, so it is adopted, never duplicated — but only
            // when exactly one candidate matches, with size and
            // (when present) hash agreeing.
            val uniqueMatches = found.filter { doc ->
                val decoded = decodedOf(doc)
                file.remoteUniqueId != null &&
                    doc.uniqueFileId == file.remoteUniqueId &&
                    doc.sizeBytes == file.sizeBytes &&
                    decoded?.isPart != true &&
                    (decoded == null ||
                        (decoded.sizeBytes == file.sizeBytes &&
                            (file.contentHash == null ||
                                decoded.contentHash == null ||
                                decoded.contentHash == file.contentHash)))
            }
            val match = td1Match ?: uniqueMatches.singleOrNull()
            if (match != null) {
                // vc251: adopt the forwarded copy as-is. Its td1 caption
                // already identifies the file; retagging to a fresh id
                // is optional and must never fail adoption — copies
                // forwarded by another account refuse caption edits
                // ("Message can't be edited", the vc250 loop). On a
                // refused edit the copy is kept exactly as found.
                if (respectPause && paused) return false
                var cloneFileId = existing?.cloneFileId
                    ?: UUID.randomUUID().toString()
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
                    // Keep the identity the copy already carries.
                    cloneFileId = manifestCodec.decode(match.caption)?.fileId
                        ?: file.id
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
                return true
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
        // vc257 link intent: record the clone identity BEFORE the
        // forward, so a crash between forward/label and the final
        // link write still links deterministically (scan matches the
        // intent clone id, probe searches it) instead of duplicating.
        // A link that already has a clone keeps its old hash/size
        // fingerprint until the replacement is verified landed.
        val hasClone = existing?.cloneMessageId != null
        linkDao.upsert(
            (existing ?: BackupLinkEntity(
                sourceFileId = file.id,
                backupChatId = backupChatId,
                sourceChatId = file.chatId ?: 0
            )).copy(
                sourceChatId = file.chatId ?: 0,
                cloneFileId = cloneFileId,
                name = file.name,
                folderPath = folderPath,
                sizeBytes = if (hasClone) existing!!.sizeBytes else file.sizeBytes,
                contentHash = if (hasClone) existing!!.contentHash else file.contentHash,
                state = BackupLinkEntity.STATE_PENDING,
                updatedAt = System.currentTimeMillis()
            )
        )
        if (respectPause && paused) return false
        val landed = try {
            forwardAndLabel(
                file, backupChatId, cloneFileId, folderPath,
                respectPause = respectPause
            )
        } catch (pausedMidCopy: PausedMidCopy) {
            val landedSet = pausedMidCopy.landed
            if (landedSet.isNotEmpty() && supersededIds.isEmpty()) {
                // Complete set landed before Pause: record its ids
                // on the link (still PENDING) so Resume mirrors
                // captions instead of forwarding a duplicate.
                // NonCancellable: when Cancel (not Pause) stopped the
                // copy, the coordinator job is already cancelled and
                // a plain Room upsert would throw CancellationException
                // before writing — losing the only proof of the
                // unlabelled landed copy and duplicating it on Resume.
                withContext(NonCancellable) {
                    linkDao.upsert(
                        BackupLinkEntity(
                            sourceFileId = file.id,
                            backupChatId = backupChatId,
                            sourceChatId = file.chatId ?: 0,
                            cloneFileId = cloneFileId,
                            cloneMessageId = landedSet.first().first,
                            cloneRemoteUniqueId = landedSet.first().second,
                            name = file.name,
                            folderPath = folderPath,
                            sizeBytes = file.sizeBytes,
                            contentHash = file.contentHash,
                            state = BackupLinkEntity.STATE_PENDING,
                            updatedAt = System.currentTimeMillis()
                        )
                    )
                    if (landedSet.size > 1) {
                        linkDao.upsertParts(
                            landedSet.mapIndexed { index, (messageId, uniqueId) ->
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
            } else if (landedSet.isNotEmpty()) {
                // Replacement copy landed but the superseded clone
                // is still the linked one: clean the replacement
                // up and let Resume redo the replacement whole,
                // rather than orphaning the old clone unlinked.
                cleanup(backupChatId, landedSet.map { it.first })
            }
            return false
        } ?: throw IllegalStateException("Forward into backup did not land")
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
        return true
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
                clone(
                    file, destChatId, linkDao.byKey(file.id, destChatId),
                    destFolderPath, respectPause = false
                )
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

    /**
     * vc257: Pause landed mid-copy. [landed] holds the complete
     * forwarded set when every part already landed (settle/label
     * stage — keep it, persist its ids, Resume mirrors captions);
     * empty when Pause stopped between forward chunks (the partial
     * set was cleaned up, Resume re-forwards whole). Never a
     * failure: the job row stays queued.
     */
    private class PausedMidCopy(
        val landed: List<Pair<Long, String?>>
    ) : Exception()

    private companion object {
        const val TAG = "BackupDrives"
        const val MAX_ATTEMPTS = 5
        /** vc257: consecutive transient retries per job per run. */
        const val MAX_TRANSIENT_ATTEMPTS = 3
        /** vc257: consecutive flood waits per job per run before parking. */
        const val MAX_FLOOD_WAITS = 5
        /** Linking-scan page size (same paging Sync uses). */
        const val SCAN_PAGE_SIZE = 100
        /** Proven-missing files queued per chunk before copying. */
        const val COPY_CHUNK = 10
    }
}
