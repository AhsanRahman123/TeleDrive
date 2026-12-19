package com.drdisagree.teledrive.data.repository

import com.drdisagree.teledrive.core.common.SafeLog
import com.drdisagree.teledrive.core.telegram.TelegramClient
import com.drdisagree.teledrive.core.telegram.TelegramException
import com.drdisagree.teledrive.data.local.dao.BackupLinkDao
import com.drdisagree.teledrive.data.local.dao.BackupOutboxDao
import com.drdisagree.teledrive.data.local.dao.FileDao
import com.drdisagree.teledrive.data.local.dao.FilePartDao
import com.drdisagree.teledrive.data.local.dao.StorageChannelDao
import com.drdisagree.teledrive.data.local.entity.BackupLinkEntity
import com.drdisagree.teledrive.data.local.entity.BackupLinkPartEntity
import com.drdisagree.teledrive.data.local.entity.BackupOutboxEntity
import com.drdisagree.teledrive.data.local.entity.FileEntity
import com.drdisagree.teledrive.data.local.entity.FilePartEntity
import com.drdisagree.teledrive.data.local.entity.StorageChannelEntity
import com.drdisagree.teledrive.data.remote.telegram.ManifestCodec
import com.drdisagree.teledrive.data.remote.telegram.RemoteFileManifest
import com.drdisagree.teledrive.domain.model.BackupState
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
    private val manifestCodec: ManifestCodec,
    private val folderPathResolver: FolderPathResolver,
    private val activeChannel: ActiveChannel? = null
) : BackupDriveRepository {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val queueState = MutableStateFlow(BackupQueueState())
    private val drainMutex = Mutex()
    @Volatile private var drainJob: Job? = null
    @Volatile private var paused = false

    init {
        // Process-death resume: pending outbox jobs drain on app start.
        scope.launch { if (outboxDao.count() > 0) kickDrain() }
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
                        mainFiles = counts.firstOrNull { it.chatId == mainChatId }?.count ?: 0,
                        pendingJobs = jobs.filter { it.backupChatId == channel.chatId }
                            .distinctBy { it.sourceFileId }.size,
                        failedJobs = links.count {
                            it.backupChatId == channel.chatId &&
                                it.state == BackupLinkEntity.STATE_FAILED
                        }
                    )
                }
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
                    mainFiles = 0,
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

    override suspend fun adoptExisting(): Int {
        val found = runCatching { telegramClient.listAdoptableBackupChannels() }
            .getOrDefault(emptyList())
        val channels = channelDao.all()
        val mains = channels.filter { it.kind != StorageChannelEntity.KIND_BACKUP }
        var adopted = 0
        for (info in found) {
            if (info.chatId == activeChannel?.id()) continue // never convert active drive
            val existing = channelDao.byId(info.chatId)
            if (existing?.kind == StorageChannelEntity.KIND_BACKUP) continue
            val main = matchMain(info.title, mains)
            if (existing == null) {
                channelDao.upsert(
                    StorageChannelEntity(
                        chatId = info.chatId,
                        title = info.title,
                        kind = StorageChannelEntity.KIND_BACKUP,
                        backupOfChatId = main?.chatId,
                        addedAt = System.currentTimeMillis(),
                        lastOpenedAt = System.currentTimeMillis()
                    )
                )
            } else {
                channelDao.setKind(
                    info.chatId,
                    StorageChannelEntity.KIND_BACKUP,
                    main?.chatId ?: existing.backupOfChatId
                )
            }
            // Light index: drop any heavy history index for this chat.
            runCatching {
                channelDao.deleteFiles(info.chatId)
                channelDao.deleteFolders(info.chatId)
            }
            adopted++
            if (main != null) syncNow(info.chatId)
        }
        SafeLog.d(TAG, "BackupDrives: adopted $adopted backup channels")
        return adopted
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
        val mainChatId = backup.backupOfChatId ?: return
        val files = fileDao.boundRowsInChat(mainChatId)
            .filter { it.messageId != null && it.trashedAt == null }
        for (file in files) enqueue(file, backupChatId)
        kickDrain()
    }

    override suspend fun enqueueForFile(fileId: String) {
        val file = fileDao.byId(fileId) ?: return
        val chatId = file.chatId ?: return
        if (file.messageId == null) return
        val source = channelDao.byId(chatId) ?: return
        if (source.kind == StorageChannelEntity.KIND_BACKUP) return // never clone a clone
        val backups = channelDao.all().filter {
            it.kind == StorageChannelEntity.KIND_BACKUP && it.backupOfChatId == chatId
        }
        if (backups.isEmpty()) return
        for (backup in backups) enqueue(file, backup.chatId)
        kickDrain()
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
        if (type == BackupOutboxEntity.JOB_CLONE) {
            outboxDao.delete(file.id, backupChatId, BackupOutboxEntity.JOB_MIRROR)
        }
        outboxDao.enqueue(
            BackupOutboxEntity(
                sourceFileId = file.id,
                backupChatId = backupChatId,
                jobType = type,
                createdAt = System.currentTimeMillis()
            )
        )
    }

    override suspend fun pauseQueue() {
        paused = true
        queueState.value = queueState.value.copy(paused = true)
    }

    override suspend fun resumeQueue() {
        paused = false
        queueState.value = queueState.value.copy(paused = false)
        kickDrain()
    }

    override suspend fun cancelQueue() {
        outboxDao.deleteAll()
        drainJob?.cancel()
        drainJob = null
        paused = false
        queueState.value = BackupQueueState()
    }

    private fun kickDrain() {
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
        val parts = filePartDao.partsOf(file.id)
        val manifests = partManifests(file, cloneFileId, folderPath, parts, folderIdOverride, useFolderIdOverride)
        val linkParts = linkDao.partsFor(file.id, link.backupChatId)
            .sortedBy { it.partIndex }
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
        linkDao.upsert(
            link.copy(
                name = file.name,
                folderPath = folderPath,
                sizeBytes = file.sizeBytes,
                contentHash = file.contentHash,
                mirroredBase = fingerprint(file),
                state = BackupLinkEntity.STATE_DONE,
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
                val cloneFileId = UUID.randomUUID().toString()
                val folderPath = folderPathOverride
                    ?: folderPathResolver.pathOf(file.folderId)
                telegramClient.editCaption(
                    backupChatId,
                    match.messageId,
                    manifestCodec.encode(
                        manifestFor(file, cloneFileId, folderPath),
                        file.isEncrypted
                    )
                )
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
