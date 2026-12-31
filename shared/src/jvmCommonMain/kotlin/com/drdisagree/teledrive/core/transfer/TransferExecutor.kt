package com.drdisagree.teledrive.core.transfer

import com.drdisagree.teledrive.core.common.SafeLog
import com.drdisagree.teledrive.core.crypto.CryptoKeys
import com.drdisagree.teledrive.core.crypto.KeyUnavailableException
import com.drdisagree.teledrive.core.crypto.StreamCrypto
import com.drdisagree.teledrive.core.crypto.WrappedKeyRepository
import com.drdisagree.teledrive.core.files.AppStoragePaths
import com.drdisagree.teledrive.core.files.DownloadWriter
import com.drdisagree.teledrive.core.files.FileImporter
import com.drdisagree.teledrive.core.files.HashAccumulator
import com.drdisagree.teledrive.core.files.Hashing
import com.drdisagree.teledrive.core.files.LocalCopyDeleter
import com.drdisagree.teledrive.core.files.PartialDownload
import com.drdisagree.teledrive.core.media.ThumbnailStore
import com.drdisagree.teledrive.core.telegram.TelegramClient
import com.drdisagree.teledrive.core.telegram.TelegramDownloadEvent
import com.drdisagree.teledrive.core.telegram.TelegramException
import com.drdisagree.teledrive.core.telegram.TelegramLimits
import com.drdisagree.teledrive.core.telegram.TelegramUploadEvent
import com.drdisagree.teledrive.core.telegram.UploadWaitReason
import com.drdisagree.teledrive.data.local.dao.BackupDao
import com.drdisagree.teledrive.data.local.dao.FileDao
import com.drdisagree.teledrive.data.local.dao.FilePartDao
import com.drdisagree.teledrive.data.local.dao.TransferDao
import com.drdisagree.teledrive.data.local.entity.BackupRecordEntity
import com.drdisagree.teledrive.data.local.entity.FileEntity
import com.drdisagree.teledrive.data.local.entity.TransferEntity
import com.drdisagree.teledrive.data.remote.telegram.ManifestCodec
import com.drdisagree.teledrive.data.remote.telegram.RemoteFileManifest
import com.drdisagree.teledrive.data.repository.FileBase
import com.drdisagree.teledrive.data.repository.FolderPathResolver
import com.drdisagree.teledrive.domain.model.BackupState
import com.drdisagree.teledrive.domain.model.FileCategory
import com.drdisagree.teledrive.domain.model.TransferStage
import com.drdisagree.teledrive.domain.model.TransferState
import com.drdisagree.teledrive.domain.model.TransferType
import com.drdisagree.teledrive.domain.repository.FileRepository
import com.drdisagree.teledrive.domain.repository.SettingsRepository
import com.drdisagree.teledrive.core.common.AppResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.io.FilterOutputStream
import java.io.OutputStream
import java.util.UUID
import kotlin.time.Duration.Companion.milliseconds

/**
 * Pause and cancel are cooperative: the row is checked on each progress event and TDLib is stopped
 * by aborting collection.
 */
class TransferExecutor(
    private val messages: TransferErrorMessages,
    private val storagePaths: AppStoragePaths,
    private val telegramClient: TelegramClient,
    private val transferDao: TransferDao,
    private val fileDao: FileDao,
    private val fileRepository: FileRepository,
    private val backupDao: BackupDao,
    private val manifestCodec: ManifestCodec,
    private val folderPathResolver: FolderPathResolver,
    private val thumbnailStore: ThumbnailStore,
    private val streamCrypto: StreamCrypto,
    private val wrappedKeyRepository: WrappedKeyRepository,
    private val downloadWriter: DownloadWriter,
    private val fileImporter: FileImporter,
    private val settingsRepository: SettingsRepository,
    private val filePartDao: FilePartDao,
    private val partUploader: PartUploader,
    private val partDownloader: PartDownloader,
    private val apkIconUploader: ApkIconUploader,
    private val localCopyDeleter: LocalCopyDeleter,
    // vc188 Note 6 §3: Koin always supplies the real service in production;
    // the default only keeps direct test constructions compiling, and those
    // fall back to the pre-vc188 single-attempt behaviour below.
    private val uploadCopyCleanup: UploadCopyCleanupService? = null,
    private val backupDrives: com.drdisagree.teledrive.domain.repository.BackupDriveRepository? = null
) {

    // vc274: stall watchdog timeout. Production stays 180 s;
    // tests inject a short value to prove a stuck-at-100% row
    // settles Failed instead of hanging RUNNING. A property, not
    // a constructor parameter, so Koin singleOf never tries to
    // resolve a Long.
    var stallTimeoutMs: Long = STALL_TIMEOUT_MS

    /**
     * A dead connection stops emitting without an error, which would leave the row RUNNING forever.
     */
    private fun <T> Flow<T>.failWhenIdle(
        transferId: String,
        message: String,
        // Upload sites pass their transfer id: the evidence
        // track is seeded here and polled below, so a
        // zero-progress-event stall still leaves an
        // ongoing-gap record. Downloads pass null.
        evidenceKey: String? = null,
        progressState: (T) -> Pair<Boolean, Boolean> = { true to true }
    ): Flow<T> = channelFlow {
        evidenceKey?.let {
            UploadEvidenceRecorder.shared.begin(
                it, System.currentTimeMillis()
            )
        }
        val relay = Channel<T>(Channel.BUFFERED)
        val producer = launch {
            try {
                collect { relay.send(it) }
                relay.close()
            } catch (e: Throwable) {
                relay.close(e)
            }
        }
        var lastProgressAt = System.currentTimeMillis()
        var monitorForStall = true
        try {
            while (true) {
                // Pause/cancel/resume must release a worker even when TDLib has stopped
                // emitting progress. Poll independently of network progress instead of
                // waiting for the long network-idle timeout.
                checkControl(transferId)
                val received = withTimeoutOrNull(CONTROL_POLL_MS.milliseconds) {
                    relay.receiveCatching()
                }
                if (received == null) {
                    evidenceKey?.let { key ->
                        UploadEvidenceRecorder.shared
                            .checkOngoingGap(
                                key, System.currentTimeMillis()
                            )?.let { gap ->
                                SafeLog.w(
                                    "TransferDiagnostics",
                                    "UPLOAD_GAP transferId=$key " +
                                        "gapMs=${gap.gapMs} " +
                                        "ongoing=${gap.ongoing} " +
                                        "zeroEvent=true " +
                                        "lastUploadSignalAgeMs=" +
                                        "${gap.lastUploadSignalAgeMs ?: "never"} " +
                                        "networkDeclarations=" +
                                        "${gap.networkDeclarations} " +
                                        "uploadSignalsSinceIncrease=" +
                                        "${gap.uploadSignalsSinceIncrease}"
                                )
                            }
                    }
                    if (
                        monitorForStall &&
                        System.currentTimeMillis() - lastProgressAt >= stallTimeoutMs
                    ) {
                        throw TelegramException(STALL_CODE, message)
                    }
                    continue
                }
                received.exceptionOrNull()?.let { throw it }
                if (received.isClosed) break

                val value = received.getOrThrow()
                val (shouldMonitor, madeProgress) = progressState(value)
                monitorForStall = shouldMonitor
                if (madeProgress) {
                    lastProgressAt = System.currentTimeMillis()
                } else if (
                    monitorForStall &&
                    System.currentTimeMillis() - lastProgressAt >= stallTimeoutMs
                ) {
                    // vc274: events can keep arriving without any
                    // byte movement (repeated 100% progress), so
                    // the stall check must run here too, not only
                    // when the relay goes quiet.
                    throw TelegramException(STALL_CODE, message)
                }
                send(value)
            }
        } finally {
            // The parent drain can itself be cancelled by Pause All. Keep cleanup non-cancellable
            // so the TDLib flow's awaitClose handler finishes before this worker slot is released.
            withContext(NonCancellable) {
                producer.cancelAndJoin()
            }
        }
    }

    /**
     * A dead connection stops emitting without an error, which would leave the row RUNNING forever.
     * This overload intentionally matches upstream for downloads: it only observes TDLib events
     * and uses the same native event cadence and stall timeout as the original implementation.
     */
    private fun <T> Flow<T>.failWhenIdle(message: String): Flow<T> = channelFlow {
        val relay = Channel<T>(Channel.BUFFERED)
        launch {
            try {
                collect { relay.send(it) }
                relay.close()
            } catch (e: Throwable) {
                relay.close(e)
            }
        }
        while (true) {
            val received =
                withTimeoutOrNull(stallTimeoutMs.milliseconds) { relay.receiveCatching() }
                    ?: throw TelegramException(STALL_CODE, message)
            received.exceptionOrNull()?.let { throw it }
            if (received.isClosed) break
            send(received.getOrThrow())
        }
    }

    suspend fun execute(transfer: TransferEntity): TransferOutcome = try {
        SafeLog.d(
            TAG,
            "Transfer execution started: id=${transfer.id} type=${transfer.type} " +
                "name=${transfer.displayName} size=${transfer.sizeBytes}"
        )
        when (transfer.type) {
            TransferType.UPLOAD, TransferType.BACKUP -> executeUpload(transfer)
            TransferType.DOWNLOAD, TransferType.RESTORE -> executeDownload(transfer)
            TransferType.ARCHIVE_DOWNLOAD -> TransferOutcome.Failed("Archive downloads are handled by the archive viewer and are never run by the transfer queue.")
        }
    } catch (_: KeyUnavailableException) {
        TransferOutcome.Failed(messages.keyMissing)
    } catch (cancelled: CancellationException) {
        // vc189 Note 17 (L2): cancellation is control flow, never a failure —
        // Pause/Cancel/pause-all depend on it propagating untouched.
        throw cancelled
    } catch (control: TransferControlException) {
        // A control signal that escaped a path without its own conversion
        // keeps its exact semantics instead of becoming a spurious failure.
        if (control.paused) TransferOutcome.Paused else TransferOutcome.Canceled
    } catch (error: TelegramException) {
        // vc189 Note 17 §5.1.1: preparation (chat resolution, hashing,
        // thumbnail, icon, manifest, staging) used to run outside every
        // TelegramException conversion, so one throw escaped execute()
        // entirely, killed the whole drain and left the row QUEUED forever
        // with no error anywhere. It is now one per-transfer failure.
        SafeLog.e(
            TAG,
            "Transfer execution failed: id=${transfer.id} name=${transfer.displayName}",
            error
        )
        TransferOutcome.Failed(error.message, error.retryAfterSeconds)
    } catch (error: Exception) {
        SafeLog.e(
            TAG,
            "Transfer execution failed: id=${transfer.id} name=${transfer.displayName}",
            error
        )
        TransferOutcome.Failed(error.message ?: error::class.simpleName ?: "Transfer failed")
    } catch (error: Throwable) {
        // vc280 (upstream 27d131aa seam): a stuck transfer
        // dying with a Throwable that is not an Exception
        // (native/linkage Error) used to escape execute(),
        // cancel every sibling slot in the drainer's
        // coroutineScope and kill the whole queue. It now
        // fails alone; CancellationException and control
        // signals above keep their exact semantics.
        SafeLog.e(
            TAG,
            "Transfer execution failed unexpectedly: id=${transfer.id} name=${transfer.displayName}",
            error
        )
        TransferOutcome.Failed(messages.unexpected)
    }

    private suspend fun cacheOrQueueUploadedThumbnail(
        file: FileEntity,
        temporaryPreviewPath: String?
    ) {
        if (!supportsThumbnail(file)) return
        val cached = try {
            temporaryPreviewPath?.let {
                thumbnailStore.cacheUploadedThumbnail(file.id, it)
            } ?: false
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            false
        }
        if (!cached) {
            try {
                thumbnailStore.enqueueAfterUpload(file.id)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // A cache/queue failure must not turn an already completed Telegram upload into
                // a failed transfer. The file remains available and can be prepared manually.
            }
        }
    }

    private fun supportsThumbnail(file: FileEntity): Boolean =
        file.category == FileCategory.IMAGE ||
            file.category == FileCategory.VIDEO ||
            file.mimeType.startsWith("text/", ignoreCase = true) ||
            file.mimeType.equals("application/vnd.android.package-archive", ignoreCase = true)

    private suspend fun executeUpload(transfer: TransferEntity): TransferOutcome {
        val fileId = transfer.fileId
            ?: return TransferOutcome.Failed(messages.noFileReference)
        val entity = fileDao.byId(fileId)
            ?: return TransferOutcome.Failed(messages.fileRecordMissing)
        val localPath = entity.localPath
            ?: return TransferOutcome.Failed(messages.noLocalCopy)
        val sourceFile = File(localPath)
        if (!sourceFile.exists()) return TransferOutcome.Failed(messages.localFileGone)

        // Preparation (hashing, the APK icon upload, encryption staging) used to be
        // unreachable by Pause/Cancel: control was only polled inside the main upload
        // loop, so a transfer parked in preparation ignored Cancel forever and never
        // even failed. The body now polls checkControl between preparation steps, and
        // a control exception thrown there lands in this catch with exactly the
        // in-loop semantics — paused stays queued-paused, cancelled ends CANCELLED.
        // vc281: one user outgoing owns prep + bytes.
        // The drainer claim already serialises claimed
        // uploads; the lane also holds internal/icon/
        // publish bypassers behind this transfer and
        // serialises any direct executor caller.
        val lanePrefs = settingsRepository.preferences.first()
        val lanePermit = OutgoingUploadLane.shared.acquireUser(
            entity.id,
            sizeBytes = entity.sizeBytes,
            userMax = lanePrefs.transferConcurrency
        ) { checkControl(transfer.id) }
        return try {
            executeUploadBody(transfer, entity, localPath, sourceFile)
        } catch (e: TransferControlException) {
            fileDao.setBackupStateIfLocalOnly(
                entity.id,
                if (e.paused) BackupState.QUEUED else BackupState.NONE
            )
            // vc280: preparation cancel bypassed the split
            // path's part handling, so a cancelled first
            // upload kept orphan parts in the channel. A
            // re-upload of a file already in the channel
            // keeps its parts (upstream 4f829594).
            if (!e.paused) discardPartsIfFirstUpload(entity.id)
            if (e.paused) TransferOutcome.Paused else TransferOutcome.Canceled
        } finally {
            lanePermit.release()
        }
    }

    /**
     * vc280: cancelling a first upload drops the parts it
     * already sent; cancelling a re-upload of a file that
     * is already in the channel keeps them, so the stored
     * copy stays whole. Best-effort: a cleanup failure
     * must never turn a cancel into a failure.
     */
    private suspend fun discardPartsIfFirstUpload(fileId: String) {
        if (fileDao.byId(fileId)?.messageId != null) return
        runCatching {
            withContext(NonCancellable) { partUploader.discardParts(fileId) }
        }.onFailure {
            SafeLog.w(TAG, "Could not drop cancelled upload parts for $fileId", it)
        }
    }

    private suspend fun executeUploadBody(
        transfer: TransferEntity,
        entity: FileEntity,
        localPath: String,
        sourceFile: File
    ): TransferOutcome {
        val preparationStartedAtMs = System.currentTimeMillis()
        checkControl(transfer.id)
        // vc260: the slot is RUNNING from the claim, but no bytes can move
        // until hashing / thumbnail / APK icon / encryption staging are
        // done. Say so (stage PREPARING) instead of sitting at a bare
        // "Running · 0%"; the stage clears when the send is issued
        // (Started / first progress) and on every state transition.
        transferDao.setStage(
            transfer.id, TransferStage.PREPARING, System.currentTimeMillis()
        )
        val prefs = settingsRepository.preferences.first()
        val chatId = transfer.chatId
            ?: entity.chatId
            ?: telegramClient.ensureStorageChat(prefs.storageChatId).also { resolved ->
                if (resolved != prefs.storageChatId) {
                    settingsRepository.update { it.copy(storageChatId = resolved) }
                }
            }

        val encrypt = prefs.encryptFiles && prefs.keyBackupCreated
        val uploadSize = sourceFile.length()
        val sizeChanged = entity.sizeBytes != uploadSize
        // vc276 (Note 75): never whole-file hash a large
        // non-split upload before its first byte. Import
        // already hashes during copy up to the eager limit;
        // above it the manifest hash is nullable and split
        // uploads hash while staging parts. A stale hash from
        // a changed size is cleared, never carried forward.
        val hashUpFront = uploadSize <= PRE_UPLOAD_HASH_LIMIT
        val contentHash = when {
            hashUpFront && sizeChanged -> Hashing.sha256(sourceFile)
            hashUpFront -> entity.contentHash ?: Hashing.sha256(sourceFile)
            sizeChanged -> null
            else -> entity.contentHash
        }
        if (sizeChanged || contentHash != entity.contentHash) {
            fileDao.upsert(entity.copy(sizeBytes = uploadSize, contentHash = contentHash))
        }
        val supersededMessageId = entity.messageId
            ?.takeIf { entity.chatId == chatId && filePartDao.countOf(entity.id) == 0 }

        // vc260: thumbnail generation is decoration on the BACKGROUND
        // lane; it must not hold the byte critical path hostage behind
        // other files' thumbnails. Bounded wait: if generation has not
        // produced a file within THUMBNAIL_WAIT_MS, upload without one —
        // cacheOrQueueUploadedThumbnail queues durable preparation after
        // the upload completes, so the tile still gets its thumbnail.
        // Cancellation is safe: the generation gate drops this caller
        // and cancels a generation nobody else is waiting for.
        val rawIconPath = withTimeoutOrNull(THUMBNAIL_WAIT_MS.milliseconds) {
            thumbnailStore.uploadThumbnailFile(entity.id)?.absolutePath
        }
        checkControl(transfer.id)
        // The icon uploader reuses the file resolved above instead of
        // generating a second time (and never re-enters an unbounded
        // generation after the bounded wait just gave up on it).
        val iconFileId = apkIconUploader.uploadIconIfApk(
            entity, chatId, encrypt,
            checkControl = { checkControl(transfer.id) },
            preResolvedIconPath = rawIconPath,
            iconLookupDone = true
        )
        checkControl(transfer.id)
        val previewPath = if (encrypt) null else rawIconPath

        val manifest = RemoteFileManifest(
            fileId = entity.id,
            name = entity.name,
            folderPath = folderPathResolver.pathOf(entity.folderId),
            folderId = entity.folderId,
            mimeType = entity.mimeType,
            sizeBytes = uploadSize,
            contentHash = contentHash,
            hidden = entity.isHidden,
            archived = entity.isArchived,
            encrypted = encrypt,
            createdAt = entity.createdAt,
            modifiedAt = entity.modifiedAt,
            width = entity.width,
            height = entity.height,
            durationMs = entity.durationMs,
            iconFileId = iconFileId
        )
        val caption = manifestCodec.encode(manifest, encrypt)

        fileDao.setBackupState(entity.id, BackupState.UPLOADING)
        checkControl(transfer.id)

        // vc276 (Note 49): all preparation above (hash,
        // thumbnail, icon, manifest) held no byte slot, and
        // single-file encryption staging is preparation too:
        // sealing a whole file inside the gate would park a
        // byte slot with zero network movement and delay the
        // first byte. Split files still stage one 512 MiB
        // part at a time inside PartUploader (named limit).
        val splitDecision = splitsIntoParts(entity, sourceFile, encrypt)
        val splits = splitDecision.splits
        // vc284: name the engine on the row at preparation.
        // Split = Normal with the named blocker (encryption /
        // proxy / already-split / fast off) instead of vc283's
        // silent 4-part diversion. Whole-file fast-eligible
        // clears any stale marker; the client emits the true
        // Route (Fast lanes or Normal reason) before bytes.
        // Known-Normal whole files (fast off, small, encrypted)
        // are named now so desktop/small rows are honest too.
        val initialRoute = when {
            splits -> FastUploadProof.routeNormal(
                splitDecision.normalReason ?: "split-parts"
            )
            !prefs.fastUploadEnabled ->
                FastUploadProof.routeNormal("fast-off")
            encrypt -> FastUploadProof.routeNormal("encryption")
            prefs.proxyEnabled ->
                FastUploadProof.routeNormal("proxy")
            uploadSize <= 10L * 1024 * 1024 ->
                FastUploadProof.routeNormal("small")
            else -> null
        }
        transferDao.setUploadRoute(
            transfer.id, initialRoute, System.currentTimeMillis()
        )
        var stagingFile: File? = null
        val (preparedUploadPath, preparedUploadName) =
            if (encrypt && !splits) {
                val staging = File(stagingDir(), "${entity.id}.tde")
                val key = wrappedKeyRepository
                    .getOrCreate(CryptoKeys.CONTENT)
                sourceFile.inputStream().use { input ->
                    staging.outputStream().buffered().use { output ->
                        streamCrypto.encryptStream(key, input, output)
                    }
                }
                stagingFile = staging
                staging.absolutePath to "${entity.id}.tde"
            } else {
                sourceFile.absolutePath to entity.name
            }
        checkControl(transfer.id)

        // Only the byte phase passes the admission gate:
        // one outgoing moves bytes at a time (the
        // upstream serial lane that sustained full line
        // speed in the 2026-12-30 proof), small files
        // included; they win claim order, never a second
        // byte lane. The gate caps in-flight outgoing
        // files, never bytes/second.
        // vc276 (Note 75): preparation is done. Waiting for a
        // byte slot is its own truthful state, not Preparing
        // and not Waiting for Telegram (nothing is issued yet).
        val preparedAtMs = System.currentTimeMillis()
        transferDao.setStage(
            transfer.id, TransferStage.WAITING_SLOT, preparedAtMs
        )
        SafeLog.w(
            "TransferDiagnostics",
            "UPLOAD_PREPARED transferId=${transfer.id} " +
                "preparationMs=${preparedAtMs - preparationStartedAtMs} " +
                "sizeBytes=$uploadSize"
        )
        return try {
            val bytePermit = UploadByteGate.shared.acquire(
                sizeBytes = uploadSize,
                userMax = prefs.transferConcurrency
            ) { checkControl(transfer.id) }
            val slotAdmittedAtMs = System.currentTimeMillis()
            SafeLog.w(
                "TransferDiagnostics",
                "UPLOAD_SLOT_ADMITTED transferId=${transfer.id} " +
                    "slotWaitMs=${slotAdmittedAtMs - preparedAtMs} " +
                    "preparationMs=${preparedAtMs - preparationStartedAtMs}"
            )
            try {
                transferDao.setStage(transfer.id, null, slotAdmittedAtMs)
                executeUploadBytes(
                    transfer = transfer,
                    entity = entity,
                    localPath = localPath,
                    sourceFile = sourceFile,
                    chatId = chatId,
                    manifest = manifest,
                    encrypt = encrypt,
                    contentHash = contentHash,
                    supersededMessageId = supersededMessageId,
                    previewPath = previewPath,
                    rawIconPath = rawIconPath,
                    iconFileId = iconFileId,
                    caption = caption,
                    uploadSize = uploadSize,
                    splits = splits,
                    preparedUploadPath = preparedUploadPath,
                    preparedUploadName = preparedUploadName,
                    preparationStartedAtMs = preparationStartedAtMs,
                    slotAdmittedAtMs = slotAdmittedAtMs
                )
            } finally {
                bytePermit.release()
            }
        } finally {
            stagingFile?.delete()
            rawIconPath?.let { File(it).delete() }
        }
    }

    /**
     * vc283: exactly one terminal evidence line per upload, both
     * paths, every outcome. The split path emitted no UPLOAD_DONE
     * and never forgot its recorder track; pause/fail/cancel on
     * either path also leaked the track into the next aggregate.
     * Idempotent: a second call finds no track and stays silent.
     */
    private fun closeUploadEvidence(
        transferId: String,
        outcomeLabel: String,
        parts: Boolean
    ) {
        if (!UploadEvidenceRecorder.shared.hasTrack(transferId)) return
        val snapshot = UploadEvidenceRecorder.shared
            .snapshotFor(transferId)
        val label = if (outcomeLabel == "completed") {
            "UPLOAD_DONE"
        } else {
            "UPLOAD_END"
        }
        SafeLog.w(
            "TransferDiagnostics",
            "$label transferId=$transferId outcome=$outcomeLabel " +
                "parts=$parts " +
                snapshot.summaryLine(System.currentTimeMillis())
        )
        UploadEvidenceRecorder.shared.forget(transferId)
    }

    /** Byte phase of an upload, inside the admission gate. */
    private suspend fun executeUploadBytes(
        transfer: TransferEntity,
        entity: FileEntity,
        localPath: String,
        sourceFile: File,
        chatId: Long,
        manifest: RemoteFileManifest,
        encrypt: Boolean,
        contentHash: String?,
        supersededMessageId: Long?,
        previewPath: String?,
        rawIconPath: String?,
        iconFileId: String?,
        caption: String,
        uploadSize: Long,
        splits: Boolean,
        preparedUploadPath: String,
        preparedUploadName: String,
        preparationStartedAtMs: Long,
        slotAdmittedAtMs: Long
    ): TransferOutcome {
        if (splits) {
            try {
                val result = uploadInParts(
                    transfer = transfer,
                    entity = entity,
                    sourceFile = sourceFile,
                    localPath = localPath,
                    chatId = chatId,
                    manifest = manifest,
                    encrypt = encrypt,
                    contentHash = contentHash,
                    supersededMessageId = supersededMessageId,
                    previewPath = previewPath,
                    preparationStartedAtMs = preparationStartedAtMs,
                    slotAdmittedAtMs = slotAdmittedAtMs
                )
                if (result == TransferOutcome.Completed) {
                    cacheOrQueueUploadedThumbnail(entity, rawIconPath)
                }
                return result
            } finally {
                rawIconPath?.let { File(it).delete() }
            }
        }

        checkControl(transfer.id)
        // Encryption staging already happened before the gate.
        val uploadPath = preparedUploadPath
        val uploadName = preparedUploadName

        val ticker = ProgressTicker()
        val writeGate = ProgressWriteGate()
        val stallWatchdog = StallWatchdog()
        var tickerStarted = false
        var lastControlCheckAt = 0L
        var lastWaitReason: UploadWaitReason? = null
        var stageIsWaiting = false
        var stageIsFinishing = false
        var stageClearedForMovement = false
        var firstByteLogged = false

        return try {
            var outcome: TransferOutcome =
                TransferOutcome.Failed(messages.uploadEnded)
            telegramClient.uploadDocument(
                chatId = chatId,
                localPath = uploadPath,
                fileName = uploadName,
                mimeType = if (encrypt) "application/octet-stream" else entity.mimeType,
                caption = caption,
                thumbnailPath = previewPath
            ).failWhenIdle(transfer.id, messages.uploadStalled, evidenceKey = transfer.id) { event ->
                // vc274: repeated same-byte progress is not life.
                // vc275: a CHANGED waiting reason is life (the wait
                // is progressing through named states); the same
                // reason repeated is not, so a zero-byte wait is
                // bounded by the watchdog.
                when (event) {
                    is TelegramUploadEvent.Progress ->
                        true to stallWatchdog.madeProgress(
                            event.transferredBytes
                        )
                    is TelegramUploadEvent.Waiting -> {
                        val changed = event.reason != lastWaitReason
                        lastWaitReason = event.reason
                        if (
                            event.reason is
                                UploadWaitReason.QueuedBehindFastUpload
                        ) {
                            // vc283 guardian D1: queued behind
                            // another fast upload is a healthy
                            // queue wait, not a stall. Suspend
                            // the 180 s watchdog (monitor=false)
                            // and reset its clock, so a queue
                            // longer than 180 s at concurrency
                            // >= 2 is never stall-failed. The
                            // next reason (Connecting/Progress)
                            // re-arms monitoring with a fresh
                            // clock via the changed-reason rule.
                            false to true
                        } else {
                            true to changed
                        }
                    }
                    else -> true to true
                }
            }.collect { event ->
                currentCoroutineContext().ensureActive()
                when (event) {
                    is TelegramUploadEvent.Route -> {
                        // vc284: persist Fast/Normal marker; a
                        // mid-flow fallback flips it honestly.
                        transferDao.setUploadRoute(
                            transfer.id,
                            event.route,
                            System.currentTimeMillis()
                        )
                    }
                    is TelegramUploadEvent.Started -> {
                        // vc275: Started no longer clears the stage
                        // to a generic label; until the first byte
                        // lands the row reads the named wait.
                        if (!tickerStarted) {
                            stageIsWaiting = true
                            transferDao.setStage(
                                transfer.id,
                                TransferStage.WAITING_TELEGRAM,
                                System.currentTimeMillis()
                            )
                        }
                    }
                    is TelegramUploadEvent.Waiting -> {
                        val stage = when (event.reason) {
                            is UploadWaitReason.QueuedInTelegram ->
                                TransferStage.WAITING_TELEGRAM
                            is UploadWaitReason.QueuedBehindFastUpload ->
                                TransferStage.WAITING_TELEGRAM
                            is UploadWaitReason.Connecting ->
                                TransferStage.CONNECTING
                            is UploadWaitReason.FloodWait ->
                                TransferStage.FLOOD_WAIT
                            is UploadWaitReason.SendingMessage ->
                                TransferStage.FINISHING
                            is UploadWaitReason.Finishing ->
                                TransferStage.FINISHING
                            is UploadWaitReason.EnablingFastUpload ->
                                TransferStage.ENABLING_FAST_UPLOAD
                        }
                        stageIsWaiting = stage != TransferStage.FINISHING
                        stageIsFinishing = stage == TransferStage.FINISHING
                        transferDao.setStage(
                            transfer.id, stage, System.currentTimeMillis()
                        )
                    }
                    is TelegramUploadEvent.Progress -> {
                        val now = System.currentTimeMillis()
                        // vc278 (Note 83): gap evidence at
                        // warning level, so it reaches the
                        // exported log without debug logging
                        // having been on (SafeLog.d did not).
                        // The recorder measures between byte
                        // increases and stamps the newest
                        // Telegram signal's age beside the gap,
                        // so blame is checkable per pause.
                        UploadEvidenceRecorder.shared.recordProgress(
                            transfer.id, event.transferredBytes, now
                        )?.let { gap ->
                            SafeLog.w(
                                "TransferDiagnostics",
                                "UPLOAD_GAP transferId=${transfer.id} " +
                                    "gapMs=${gap.gapMs} " +
                                    "bytes=${event.transferredBytes} " +
                                    "total=$uploadSize " +
                                    "lastUploadSignalAgeMs=" +
                                    "${gap.lastUploadSignalAgeMs ?: "never"} " +
                                    "networkDeclarations=" +
                                    "${gap.networkDeclarations} " +
                                    "ongoing=${gap.ongoing} " +
                                    "uploadSignalsSinceIncrease=" +
                                    "${gap.uploadSignalsSinceIncrease}"
                            )
                        }
                        if (!firstByteLogged &&
                            event.transferredBytes > 0L
                        ) {
                            firstByteLogged = true
                            SafeLog.w(
                                "TransferDiagnostics",
                                "UPLOAD_FIRST_BYTE " +
                                    "transferId=${transfer.id} " +
                                    "claimToFirstByteMs=" +
                                    "${now - preparationStartedAtMs} " +
                                    "slotToFirstByteMs=" +
                                    "${now - slotAdmittedAtMs} " +
                                    "bytes=${event.transferredBytes} " +
                                    "total=$uploadSize"
                            )
                        }
                        if (!tickerStarted) {
                            ticker.start(event.transferredBytes, now)
                            tickerStarted = true
                            transferDao.updateProgress(
                                transfer.id, event.transferredBytes, 0L, now
                            )
                        } else {
                            // vc273: bytes persist through the
                            // write gate (200 ms / 256 KB / done) —
                            // live without waking every collector
                            // on every TDLib event. The ticker
                            // only publishes speed.
                            if (writeGate.shouldWrite(
                                    event.transferredBytes, entity.sizeBytes, now
                                )
                            ) {
                                transferDao.updateTransferredBytes(
                                    transfer.id, event.transferredBytes, now
                                )
                            }
                            ticker.tick(event.transferredBytes, now)?.let { speed ->
                                transferDao.updateProgress(
                                    transfer.id, event.transferredBytes, speed, now
                                )
                                SafeLog.d(
                                    "TransferDiagnostics",
                                    "UPLOAD_SAMPLE transferId=${transfer.id} bytes=${event.transferredBytes} " +
                                        "total=$uploadSize bytesPerSecond=$speed"
                                )
                            }
                        }
                        // vc275: stage clears on the first byte;
                        // at full bytes it latches FINISHING so a
                        // restart mid-finishing reads the same.
                        if (uploadSize > 0L &&
                            event.transferredBytes >= uploadSize &&
                            !stageIsFinishing
                        ) {
                            stageIsFinishing = true
                            stageIsWaiting = false
                            transferDao.setStage(
                                transfer.id, TransferStage.FINISHING, now
                            )
                        } else if (event.transferredBytes > 0L &&
                            !stageClearedForMovement
                        ) {
                            // vc276: progress delivery is
                            // conflated, so Started/Waiting may
                            // be superseded by Progress; moving
                            // bytes always clear the wait stage.
                            stageIsWaiting = false
                            stageClearedForMovement = true
                            transferDao.setStage(transfer.id, null, now)
                        }
                        // vc276: control poll throttled to
                        // 250 ms (failWhenIdle also polls), so a
                        // progress burst cannot queue a Room
                        // query per event behind the collector.
                        if (now - lastControlCheckAt >=
                            CONTROL_POLL_MS
                        ) {
                            lastControlCheckAt = now
                            checkControl(transfer.id)
                        }
                    }

                    is TelegramUploadEvent.Completed -> {
                        val document = event.document
                        fileDao.setRemoteMapping(
                            id = entity.id,
                            chatId = document.chatId,
                            messageId = document.messageId,
                            remoteFileId = document.remoteFileId,
                            remoteUniqueId = document.uniqueFileId,
                            state = BackupState.BACKED_UP,
                            iconFileId = iconFileId,
                            modifiedAt = System.currentTimeMillis()
                        )
                        fileDao.setRemoteBase(entity.id, FileBase.of(manifest).toText())
                        runCatching { backupDrives?.enqueueForFile(entity.id) }
                        if (transfer.type == TransferType.BACKUP) {
                            backupDao.upsertRecord(
                                BackupRecordEntity(
                                    id = UUID.randomUUID().toString(),
                                    sourcePath = localPath,
                                    fileId = entity.id,
                                    sizeBytes = uploadSize,
                                    modifiedAt = sourceFile.lastModified(),
                                    contentHash = contentHash,
                                    backedUpAt = System.currentTimeMillis(),
                                    chatId = document.chatId
                                )
                            )
                        }
                        supersededMessageId
                            ?.takeIf { it != document.messageId }
                            ?.let { stale ->
                                runCatching {
                                    telegramClient.deleteMessages(chatId, listOf(stale))
                                }
                            }
                        releaseLocalCopy(transfer.type, entity, localPath, contentHash)
                        transferDao.setCompleted(transfer.id, System.currentTimeMillis())
                        // vc278/vc283: one exportable evidence
                        // summary per finished upload, attributed
                        // to this transfer only, then drop the track.
                        closeUploadEvidence(
                            transfer.id, "completed", parts = false
                        )
                        outcome = TransferOutcome.Completed
                    }
                }
            }
            if (outcome == TransferOutcome.Completed) {
                cacheOrQueueUploadedThumbnail(entity, rawIconPath)
            }
            outcome
        } catch (e: TransferControlException) {
            closeUploadEvidence(
                transfer.id,
                if (e.paused) "paused" else "canceled",
                parts = false
            )
            fileDao.setBackupStateIfLocalOnly(
                entity.id,
                if (e.paused) BackupState.QUEUED else BackupState.NONE
            )
            if (e.paused) TransferOutcome.Paused else TransferOutcome.Canceled
        } catch (e: TelegramException) {
            closeUploadEvidence(transfer.id, "failed", parts = false)
            fileDao.setBackupStateIfLocalOnly(entity.id, BackupState.FAILED)
            TransferOutcome.Failed(e.message, e.retryAfterSeconds)
        } finally {
            // Any other throw still closes the evidence track.
            closeUploadEvidence(transfer.id, "error", parts = false)
            // Staging cleanup is owned by executeUploadBody,
            // which created it before the byte gate.
            rawIconPath?.let { File(it).delete() }
        }
    }

    /**
     * A file already split stays split; the limit is checked against the sealed size, which grows
     * by a frame header per megabyte.
     */
    /** vc284: split verdict plus the named Normal reason. */
    private data class SplitDecision(
        val splits: Boolean,
        val normalReason: String?
    )

    private suspend fun splitsIntoParts(
        entity: FileEntity,
        source: File,
        encrypt: Boolean
    ): SplitDecision {
        val prefs = settingsRepository.preferences.first()
        if (filePartDao.countOf(entity.id) > 0) {
            return SplitDecision(
                splits = true,
                normalReason = FastUploadProof.splitNormalReason(
                    alreadySplit = true,
                    encrypt = encrypt,
                    proxyEnabled = prefs.proxyEnabled,
                    fastEnabled = prefs.fastUploadEnabled,
                    overAccountLimit = false
                )
            )
        }
        val limit = runCatching { telegramClient.getLimits() }
            .getOrDefault(TelegramLimits.REGULAR)
            .maxFileBytes
        val plainSize = source.length()
        val uploadSize = if (encrypt) streamCrypto.storedSize(plainSize) else plainSize
        // vc283 HIGH4: while fast upload is enabled, a whole
        // plain file within the account limit goes as ONE upload
        // so the media lanes carry it; splitting it into 32 MiB
        // pieces would serialize on the fast-upload mutex and
        // contaminate the proof. Already-split files (above) and
        // encrypted files keep the split path; if the fast lane
        // declines, the single-file TDLib path runs.
        if (!encrypt && uploadSize <= limit) {
            if (prefs.fastUploadEnabled && !prefs.proxyEnabled) {
                return SplitDecision(splits = false, normalReason = null)
            }
        }
        val splits = FileParts.splits(uploadSize, limit)
        return SplitDecision(
            splits = splits,
            normalReason = if (splits) {
                FastUploadProof.splitNormalReason(
                    alreadySplit = false,
                    encrypt = encrypt,
                    proxyEnabled = prefs.proxyEnabled,
                    fastEnabled = prefs.fastUploadEnabled,
                    overAccountLimit = uploadSize > limit
                )
            } else {
                null
            }
        )
    }

    private suspend fun uploadInParts(
        transfer: TransferEntity,
        entity: FileEntity,
        sourceFile: File,
        localPath: String,
        chatId: Long,
        manifest: RemoteFileManifest,
        encrypt: Boolean,
        contentHash: String?,
        supersededMessageId: Long?,
        previewPath: String?,
        preparationStartedAtMs: Long = System.currentTimeMillis(),
        slotAdmittedAtMs: Long = preparationStartedAtMs
    ): TransferOutcome {
        val ticker = ProgressTicker()
        val writeGate = ProgressWriteGate()
        val stallWatchdog = StallWatchdog()
        var tickerStarted = false
        var firstByteLogged = false
        var outcome: TransferOutcome =
            TransferOutcome.Failed(messages.uploadEnded)

        return try {
            partUploader.upload(
                entity, sourceFile, chatId, manifest, encrypt, previewPath,
                checkControl = { checkControl(transfer.id) },
                iconUploadAttempted = true
            )
                // vc240 item 8: part uploads had NO stall timeout and
                // pause was only seen when an event arrived — a dead
                // connection wedged the row RUNNING and Pause did
                // nothing. Same watchdog as single upload/download;
                // sealing is local work, so stall monitoring suspends
                // (and resets) while it runs, pause polling does not.
                .failWhenIdle(transfer.id, messages.uploadStalled, evidenceKey = transfer.id) { event ->
                    when (event) {
                        is PartUploadEvent.Sealing -> true to true // vc282 monitor stays on
                        // vc274: repeated same-byte progress is not life.
                        is PartUploadEvent.Progress ->
                            true to stallWatchdog.madeProgress(event.transferredBytes)
                        else -> true to true
                    }
                }
                .collect { event ->
                    currentCoroutineContext().ensureActive()
                    when (event) {
                        is PartUploadEvent.Progress -> {
                            val now = System.currentTimeMillis()
                            UploadEvidenceRecorder.shared.recordProgress(
                                transfer.id, event.transferredBytes, now
                            )?.let { gap ->
                                SafeLog.w(
                                    "TransferDiagnostics",
                                    "UPLOAD_GAP transferId=${transfer.id} " +
                                        "gapMs=${gap.gapMs} " +
                                        "bytes=${event.transferredBytes} " +
                                        "total=${entity.sizeBytes} parts=true " +
                                        "lastUploadSignalAgeMs=" +
                                        "${gap.lastUploadSignalAgeMs ?: "never"} " +
                                        "networkDeclarations=" +
                                        "${gap.networkDeclarations} " +
                                        "ongoing=${gap.ongoing} " +
                                        "uploadSignalsSinceIncrease=" +
                                        "${gap.uploadSignalsSinceIncrease}"
                                )
                            }
                            if (!firstByteLogged &&
                                event.transferredBytes > 0L
                            ) {
                                firstByteLogged = true
                                SafeLog.w(
                                    "TransferDiagnostics",
                                    "UPLOAD_FIRST_BYTE " +
                                        "transferId=${transfer.id} " +
                                        "claimToFirstByteMs=" +
                                        "${now - preparationStartedAtMs} " +
                                        "slotToFirstByteMs=" +
                                        "${now - slotAdmittedAtMs} " +
                                        "bytes=${event.transferredBytes} " +
                                        "total=${entity.sizeBytes} parts=true"
                                )
                            }
                            if (!tickerStarted) {
                                ticker.start(event.transferredBytes, now)
                                tickerStarted = true
                                // Preparation is over (a Sealing stage
                                // for the next part overwrites this).
                                transferDao.setStage(transfer.id, null, now)
                                transferDao.updateProgress(
                                    transfer.id, event.transferredBytes, 0L, now
                                )
                            } else {
                                // vc273: gated byte writes, ticker
                                // only for speed (see single upload).
                                if (writeGate.shouldWrite(
                                        event.transferredBytes, entity.sizeBytes, now
                                    )
                                ) {
                                    transferDao.updateTransferredBytes(
                                        transfer.id, event.transferredBytes, now
                                    )
                                }
                                ticker.tick(event.transferredBytes, now)?.let { speed ->
                                    transferDao.updateProgress(
                                        transfer.id, event.transferredBytes, speed, now
                                    )
                                    SafeLog.d(
                                        "TransferDiagnostics",
                                        "PART_UPLOAD_SAMPLE transferId=${transfer.id} bytes=${event.transferredBytes} " +
                                            "total=${entity.sizeBytes} bytesPerSecond=$speed"
                                    )
                                }
                            }
                            checkControl(transfer.id)
                        }

                        is PartUploadEvent.Sealing -> {
                            transferDao.setStage(
                                transfer.id,
                                TransferStage.SEALING,
                                System.currentTimeMillis()
                            )
                            checkControl(transfer.id)
                        }

                        is PartUploadEvent.PartDone -> {
                            // vc283: per-part evidence at warning
                            // level (was debug-only samples), so
                            // the exported log shows each part.
                            UploadEvidenceRecorder.shared.recordPart(
                                transfer.id,
                                event.partIndex,
                                event.partCount,
                                System.currentTimeMillis()
                            )
                            SafeLog.w(
                                "TransferDiagnostics",
                                "UPLOAD_PART transferId=${transfer.id} " +
                                    "part=${event.partIndex + 1}/${event.partCount} " +
                                    "parts=true"
                            )
                            transferDao.setStage(transfer.id, null, System.currentTimeMillis())
                            checkControl(transfer.id)
                        }

                        is PartUploadEvent.Completed -> {
                            val first = event.parts.firstOrNull()
                                ?: error("Upload finished with no parts")
                            val finalHash = event.contentHash ?: contentHash
                            if (finalHash != null || first.plainHash != null) {
                                val firstChatId = first.chatId ?: chatId
                                val firstMessageId = first.messageId
                                    ?: error("First part has no Telegram message")
                                val remoteCaption = telegramClient.getDocument(firstChatId, firstMessageId)
                                    ?.let { manifestCodec.decode(it.caption) } ?: manifest
                                val durableCaption = remoteCaption.copy(
                                    version = RemoteFileManifest.PART_VERSION,
                                    partCount = event.parts.size,
                                    partIndex = first.partIndex,
                                    partOffset = first.plainOffset,
                                    partSize = first.plainSize,
                                    contentHash = finalHash ?: remoteCaption.contentHash,
                                    partHash = first.plainHash ?: remoteCaption.partHash
                                )
                                if (durableCaption.contentHash != remoteCaption.contentHash ||
                                    durableCaption.partHash != remoteCaption.partHash
                                ) {
                                    telegramClient.editCaption(
                                        firstChatId,
                                        firstMessageId,
                                        manifestCodec.encode(durableCaption, encrypt)
                                    )
                                }
                            }
                            if (finalHash != null && finalHash != entity.contentHash) {
                                fileDao.setContentHash(entity.id, finalHash)
                            }
                            fileDao.setPartCount(entity.id, event.parts.size)
                            fileDao.setRemoteMapping(
                                id = entity.id,
                                chatId = first.chatId,
                                messageId = first.messageId,
                                remoteFileId = first.remoteFileId,
                                remoteUniqueId = first.remoteUniqueId,
                                state = BackupState.BACKED_UP,
                                iconFileId = manifest.iconFileId,
                                modifiedAt = System.currentTimeMillis()
                            )
                            fileDao.setRemoteBase(entity.id, FileBase.of(manifest).toText())
                            runCatching { backupDrives?.enqueueForFile(entity.id) }
                            if (transfer.type == TransferType.BACKUP) {
                                backupDao.upsertRecord(
                                    BackupRecordEntity(
                                        id = UUID.randomUUID().toString(),
                                        sourcePath = localPath,
                                        fileId = entity.id,
                                        sizeBytes = manifest.sizeBytes,
                                        modifiedAt = sourceFile.lastModified(),
                                        contentHash = finalHash,
                                        backedUpAt = System.currentTimeMillis(),
                                        chatId = first.chatId
                                    )
                                )
                            }
                            supersededMessageId?.let { stale ->
                                runCatching {
                                    telegramClient.deleteMessages(chatId, listOf(stale))
                                }
                            }
                            releaseLocalCopy(transfer.type, entity, localPath, finalHash)
                            transferDao.setCompleted(transfer.id, System.currentTimeMillis())
                            // vc283: split path now emits the same
                            // UPLOAD_DONE evidence + forget as the
                            // single path (it emitted neither).
                            closeUploadEvidence(
                                transfer.id, "completed", parts = true
                            )
                            outcome = TransferOutcome.Completed
                        }
                    }
                }
            outcome
        } catch (e: PartSourceChangedException) {
            closeUploadEvidence(transfer.id, "failed", parts = true)
            fileDao.setBackupStateIfLocalOnly(entity.id, BackupState.FAILED)
            TransferOutcome.Failed(messages.verifyFailed)
        } catch (e: TransferControlException) {
            closeUploadEvidence(
                transfer.id,
                if (e.paused) "paused" else "canceled",
                parts = true
            )
            fileDao.setBackupStateIfLocalOnly(
                entity.id,
                if (e.paused) BackupState.QUEUED else BackupState.NONE
            )
            if (!e.paused) discardPartsIfFirstUpload(entity.id)
            if (e.paused) TransferOutcome.Paused else TransferOutcome.Canceled
        } catch (e: TelegramException) {
            closeUploadEvidence(transfer.id, "failed", parts = true)
            fileDao.setBackupStateIfLocalOnly(entity.id, BackupState.FAILED)
            TransferOutcome.Failed(e.message, e.retryAfterSeconds)
        } finally {
            closeUploadEvidence(transfer.id, "error", parts = true)
        }
    }

    private suspend fun executeDownload(transfer: TransferEntity): TransferOutcome {
        val fileId = transfer.fileId
            ?: return TransferOutcome.Failed(messages.noFileReference)
        val entity = fileDao.byId(fileId)
            ?: return TransferOutcome.Failed(messages.fileRecordMissing)

        // vc280: an identical copy already in the download folder is
        // reused instead of downloading the whole file again. A partial
        // already in progress (localPath set) always resumes instead.
        if (transfer.localPath == null) {
            reuseExistingCopy(transfer, entity)?.let { return it }
        }

        if (filePartDao.countOf(entity.id) > 1) return downloadInParts(transfer, entity)

        val remoteFileId = entity.remoteFileId
            ?: return TransferOutcome.Failed(messages.noRemoteCopy)
        val sourceChatId = entity.chatId ?: transfer.chatId
        val sourceMessageId = entity.messageId ?: transfer.messageId
        val managedDownload = sourceChatId != null && sourceMessageId != null

        // vc184 A2: honest download speed — a cumulative rate over this
        // execution's own post-attach movement (DownloadRateMeter), never a
        // windowed division of TDLib's replayed per-file counter.
        val meter = DownloadRateMeter()
        val writeGate = ProgressWriteGate()
        var meterStarted = false

        return try {
            var outcome: TransferOutcome =
                TransferOutcome.Failed(messages.downloadEnded)
            telegramClient.downloadDocument(
                remoteFileId = remoteFileId,
                chatId = sourceChatId,
                messageId = sourceMessageId,
                queuePriority = if (managedDownload) {
                    managedDownloadQueuePriority(transfer)
                } else {
                    DEFAULT_TDLIB_DOWNLOAD_PRIORITY
                }
            )
                // Poll transfer state as well as TDLib events so Pause/Cancel can update the
                // persistent TDLib queue even while Telegram is temporarily not emitting bytes.
                .failWhenIdle(transfer.id, messages.downloadStalled)
                .collect { event ->
                    currentCoroutineContext().ensureActive()
                    when (event) {
                        is TelegramDownloadEvent.Progress -> {
                            val now = System.currentTimeMillis()
                            if (!meterStarted) {
                                // Seed the meter from the first value TDLib reports.
                                // The write goes through updateProgress, whose MAX()
                                // guard keeps the row's bytes monotonic: the old
                                // absolute first write (updateTransferredBytes) let a
                                // re-attached execution whose TDLib counter had
                                // restarted drag the displayed percentage backwards.
                                meter.start(event.transferredBytes, now)
                                meterStarted = true
                                transferDao.updateProgress(
                                    transfer.id, event.transferredBytes, 0L, now
                                )
                            } else {
                                // vc273: gated byte writes
                                // (monotonic MAX guard in the DAO),
                                // the meter only publishes speed.
                                if (writeGate.shouldWrite(
                                        event.transferredBytes, entity.sizeBytes, now
                                    )
                                ) {
                                    transferDao.updateTransferredBytes(
                                        transfer.id, event.transferredBytes, now
                                    )
                                }
                                val speed = meter.speedAt(event.transferredBytes, now)
                                if (speed != null) {
                                    transferDao.updateProgress(
                                        transfer.id, event.transferredBytes, speed, now
                                    )
                                    SafeLog.d(
                                        "TransferDiagnostics",
                                        "DOWNLOAD_SAMPLE transferId=${transfer.id} bytes=${event.transferredBytes} " +
                                            "total=${entity.sizeBytes} bytesPerSecond=$speed"
                                    )
                                }
                            }
                            checkControl(transfer.id)
                        }

                        is TelegramDownloadEvent.Completed -> {
                            outcome = finalizeDownload(transfer, entity.id, event.localPath)
                            if (outcome == TransferOutcome.Completed) {
                                runCatching {
                                    if (managedDownload) {
                                        // Source-aware (vc186 A2): remove the entry
                                        // under the same message-attached file this
                                        // execution added it with.
                                        telegramClient.removeManagedDownload(
                                            remoteFileId, sourceChatId, sourceMessageId
                                        )
                                    } else {
                                        telegramClient.deleteLocalCopy(remoteFileId)
                                    }
                                }
                            }
                        }
                    }
                }
            outcome
        } catch (e: TransferControlException) {
            if (managedDownload) {
                // The repository pauses TDLib before stopping the worker. There is one startup
                // race, however: this flow may add its native queue entry just after that pause.
                // Reconcile the native queue after collection has stopped so the new entry cannot
                // continue in the background. Only pause it while the app row is still PAUSED or
                // QUEUED (the latter is a preempted job); if a new worker already owns RUNNING,
                // leave its native request alone.
                withContext(NonCancellable) {
                    val currentState = transferDao.byId(transfer.id)?.state
                    when {
                        e.paused && currentState in setOf(
                            TransferState.PAUSED,
                            TransferState.QUEUED
                        ) -> runCatching {
                            // Source-aware (vc186 A2), like the repository's
                            // pause: the reconcile must pause the entry this
                            // execution added, under its message-attached file.
                            telegramClient.pauseManagedDownload(
                                remoteFileId, sourceChatId, sourceMessageId
                            )
                        }
                        !e.paused -> runCatching {
                            telegramClient.removeManagedDownload(
                                remoteFileId, sourceChatId, sourceMessageId
                            )
                        }
                    }
                }
            }
            if (e.paused) TransferOutcome.Paused else TransferOutcome.Canceled
        } catch (e: TelegramException) {
            TransferOutcome.Failed(e.message, e.retryAfterSeconds)
        }
    }

    /**
     * TDLib breaks equal-priority ties in favour of the most recently added file. Give each
     * currently running incoming transfer a distinct native priority in TeleDrive queue order,
     * so a restart or re-attachment cannot reverse the app's order.
     */
    private suspend fun managedDownloadQueuePriority(transfer: TransferEntity): Int {
        val active = transferDao.runningIncomingTransfers()
        val position = active.indexOfFirst { it.id == transfer.id }.coerceAtLeast(0)
        return (MAX_TDLIB_DOWNLOAD_PRIORITY - position).coerceAtLeast(1)
    }

    private suspend fun downloadInParts(
        transfer: TransferEntity,
        entity: FileEntity
    ): TransferOutcome {
        val folderPath = downloadFolderOf(entity)
        val target = downloadWriter.openPartial(
            fileName = entity.name,
            mimeType = entity.mimeType,
            folderPath = folderPath,
            token = transfer.localPath
        ) ?: return TransferOutcome.Failed(messages.saveFailed)
        transferDao.setLocalPath(transfer.id, target.token)

        val needed = entity.sizeBytes - target.length()
        val free = downloadWriter.freeBytes(folderPath)
        if (free != null && free < needed + SPACE_MARGIN_BYTES) {
            return TransferOutcome.Failed(messages.destinationFull(needed))
        }
        val recordedPartSize = filePartDao.partsOf(entity.id)
            .maxOfOrNull { it.plainSize } ?: FileParts.PART_SIZE
        val cacheNeeded = recordedPartSize + SPACE_MARGIN_BYTES
        if (storagePaths.filesDir.usableSpace in 1 until cacheNeeded) {
            return TransferOutcome.Failed(messages.cacheFull(cacheNeeded))
        }
        // vc280: the parallel part window is sized by the cache space that
        // actually exists — full window when there is room for that many
        // part copies ahead of the join, narrower (never failing) when
        // storage is tight, exactly the old sequential behaviour at 1.
        val usableCache = storagePaths.filesDir.usableSpace
        val parallelParts = if (usableCache <= 0L) {
            PartDownloader.MAX_PARALLEL_PARTS
        } else {
            ((usableCache - SPACE_MARGIN_BYTES) / recordedPartSize)
                .toInt()
                .coerceIn(1, PartDownloader.MAX_PARALLEL_PARTS)
        }

        // vc184 A2: same honest rate meter as the single-file download path.
        val meter = DownloadRateMeter()
        val writeGate = ProgressWriteGate()
        var meterStarted = false
        var joiningStageShown = false
        var outcome: TransferOutcome =
            TransferOutcome.Failed(messages.downloadEnded)

        return try {
            partDownloader.download(entity.id, entity.isEncrypted, target, parallelParts)
                .failWhenIdle(transfer.id, messages.downloadStalled)
                .collect { event ->
                    currentCoroutineContext().ensureActive()
                    when (event) {
                        is PartDownloadEvent.Progress -> {
                            val now = System.currentTimeMillis()
                            if (!meterStarted) {
                                // The first progress event includes any complete parts already
                                // present in the resumable target. Seed the rate meter from it;
                                // the write is monotonic (updateProgress MAX guard), as on the
                                // single-file path.
                                meter.start(event.transferredBytes, now)
                                meterStarted = true
                                transferDao.setStage(transfer.id, null, now)
                                transferDao.updateProgress(
                                    transfer.id, event.transferredBytes, 0L, now
                                )
                            } else {
                                // vc273: gated byte writes (see the
                                // single-file download); a Joining stage
                                // clears on the first progress after it,
                                // not at the next speed publish.
                                if (joiningStageShown) {
                                    joiningStageShown = false
                                    transferDao.setStage(transfer.id, null, now)
                                }
                                if (writeGate.shouldWrite(
                                        event.transferredBytes, entity.sizeBytes, now
                                    )
                                ) {
                                    transferDao.updateTransferredBytes(
                                        transfer.id, event.transferredBytes, now
                                    )
                                }
                                val speed = meter.speedAt(event.transferredBytes, now)
                                if (speed != null) {
                                    transferDao.updateProgress(
                                        transfer.id, event.transferredBytes, speed, now
                                    )
                                    SafeLog.d(
                                        "TransferDiagnostics",
                                        "PART_DOWNLOAD_SAMPLE transferId=${transfer.id} bytes=${event.transferredBytes} " +
                                            "total=${entity.sizeBytes} bytesPerSecond=$speed"
                                    )
                                }
                            }
                            checkControl(transfer.id)
                        }

                        is PartDownloadEvent.Joining -> {
                            joiningStageShown = true
                            transferDao.setStage(
                                transfer.id,
                                TransferStage.JOINING,
                                System.currentTimeMillis()
                            )
                            checkControl(transfer.id)
                        }

                        is PartDownloadEvent.Completed -> {
                            outcome = finishParts(transfer, entity, target)
                        }
                    }
                }
            outcome
        } catch (e: TransferControlException) {
            if (!e.paused) {
                target.discard()
                transferDao.setLocalPath(transfer.id, null)
            }
            if (e.paused) TransferOutcome.Paused else TransferOutcome.Canceled
        } catch (e: PartIntegrityException) {
            transferDao.setStage(transfer.id, null, System.currentTimeMillis())
            TransferOutcome.Failed(messages.verifyFailed)
        } catch (e: TelegramException) {
            TransferOutcome.Failed(e.message, e.retryAfterSeconds)
        }
    }

    private suspend fun finishParts(
        transfer: TransferEntity,
        entity: FileEntity,
        target: PartialDownload
    ): TransferOutcome {
        transferDao.setStage(transfer.id, TransferStage.VERIFYING, System.currentTimeMillis())
        val intact = withContext(Dispatchers.IO) {
            target.length() == entity.sizeBytes && (
                    entity.contentHash == null ||
                            Hashing.sha256(target.read()) == entity.contentHash
                    )
        }
        transferDao.setStage(transfer.id, null, System.currentTimeMillis())
        if (!intact) {
            target.discard()
            transferDao.setLocalPath(transfer.id, null)
            return TransferOutcome.Failed(messages.verifyFailed)
        }
        val savedPath = target.finish() ?: return TransferOutcome.Failed(messages.saveFailed)
        // The transfer row's localPath pointed at the partial download; the
        // finished row is back-filled from the file row's path instead.
        transferDao.setLocalPath(transfer.id, null)
        fileDao.setLocalPath(entity.id, savedPath)
        transferDao.setCompleted(transfer.id, System.currentTimeMillis())
        refreshDownloadedMediaThumbnail(entity)
        return TransferOutcome.Completed
    }

    private suspend fun finalizeDownload(
        transfer: TransferEntity,
        fileId: String,
        tdlibPath: String,
        alreadyPlain: Boolean = false
    ): TransferOutcome {
        val entity = fileDao.byId(fileId)
            ?: return TransferOutcome.Failed(messages.fileRecordMissing)
        val source = File(tdlibPath)
        if (!source.exists()) return TransferOutcome.Failed(messages.downloadedMissing)

        val key = if (entity.isEncrypted && !alreadyPlain) {
            wrappedKeyRepository.get(CryptoKeys.CONTENT)
                ?: return TransferOutcome.Failed(messages.keyMissing)
        } else {
            null
        }

        // vc280: the copy being written is verified as it lands — byte
        // count against the recorded size (even with no hash on record)
        // and SHA-256 against the content hash when there is one. A
        // mismatch fails honestly as verifyFailed and the writer removes
        // the partial copy, so a damaged download never looks finished.
        // (This replaces the old pre-write hash pass over the TDLib file,
        // which never checked the written copy or the size at all.)
        val accumulator = entity.contentHash?.let { HashAccumulator() }
        var writtenBytes = 0L
        var verificationFailed = false

        val folderPath = downloadFolderOf(entity)
        val savedPath = downloadWriter.write(
            fileName = entity.name,
            mimeType = entity.mimeType,
            folderPath = folderPath
        ) { output ->
            val counted = CountingOutputStream(output) { writtenBytes += it }
            val tracked = accumulator?.wrap(counted) ?: counted
            source.inputStream().buffered().use { input ->
                if (key != null) {
                    streamCrypto.decryptStream(key, input, tracked)
                } else {
                    input.copyTo(tracked)
                }
            }
            tracked.flush()
            val sizeMismatch = entity.sizeBytes > 0 && writtenBytes != entity.sizeBytes
            val hashMismatch = accumulator != null &&
                accumulator.result()?.equals(entity.contentHash, ignoreCase = true) != true
            if (sizeMismatch || hashMismatch) {
                verificationFailed = true
                error("Downloaded content does not match")
            }
        }
        if (savedPath == null) {
            // A pause/cancel landing mid-write is swallowed by the writer;
            // surface it as control, not as a save failure.
            currentCoroutineContext().ensureActive()
            return TransferOutcome.Failed(
                when {
                    verificationFailed -> messages.verifyFailed
                    entity.isEncrypted -> messages.decryptionFailed
                    else -> messages.saveFailed
                }
            )
        }

        fileDao.setLocalPath(fileId, savedPath)
        transferDao.setCompleted(transfer.id, System.currentTimeMillis())
        refreshDownloadedMediaThumbnail(entity)
        return TransferOutcome.Completed
    }

    /** vc280: drive folder tree, or flat when the setting says so. */
    private suspend fun downloadFolderOf(entity: FileEntity): String? =
        if (settingsRepository.preferences.first().keepFolderStructure) {
            folderPathResolver.pathOf(entity.folderId)
        } else {
            null
        }

    /**
     * vc280: if an identical copy (name, size, SHA-256) already sits in
     * the download destination, adopt it and finish without downloading.
     * Only with a content hash on record — size+name alone never proves
     * identity.
     */
    private suspend fun reuseExistingCopy(
        transfer: TransferEntity,
        entity: FileEntity
    ): TransferOutcome? {
        val contentHash = entity.contentHash ?: return null
        val existing = withContext(Dispatchers.IO) {
            downloadWriter.findCopy(
                fileName = entity.name,
                folderPath = downloadFolderOf(entity),
                sizeBytes = entity.sizeBytes,
                contentHash = contentHash
            )
        } ?: return null
        fileDao.setLocalPath(entity.id, existing)
        transferDao.setCompleted(transfer.id, System.currentTimeMillis())
        refreshDownloadedMediaThumbnail(entity)
        return TransferOutcome.Completed
    }

    /**
     * A completed original can replace a low-resolution remote thumbnail with a sharp local
     * thumbnail. This is cache maintenance only: it never changes or recompresses the original.
     * Keep thumbnail refresh best-effort so it cannot turn a successful download into a failure.
     */
    private suspend fun refreshDownloadedMediaThumbnail(entity: FileEntity) {
        if (entity.category != FileCategory.IMAGE && entity.category != FileCategory.VIDEO) return
        withContext(NonCancellable) {
            runCatching {
                thumbnailStore.refreshCachedThumbnailFromLocalOriginal(entity.id)
            }.onFailure { error ->
                SafeLog.w(
                    "TransferExecutor",
                    "Could not queue a local-original thumbnail refresh for ${entity.id}",
                    error
                )
            }
        }
    }

    /**
     * The user's own file only goes when the setting asks, it is not kept offline, and it still
     * hashes to what was uploaded.
     */
    private suspend fun releaseLocalCopy(
        type: TransferType,
        entity: FileEntity,
        localPath: String,
        contentHash: String?
    ) {
        if (storagePaths.autoRemoveManagedCopiesAfterUpload) {
            // Android imports user-selected files into Pranto Drive-owned storage. After a
            // successful Telegram upload, the guarded cleanup verifies the remote mapping,
            // respects Available Offline pins, and only removes paths inside Pranto
            // Drive-managed roots. vc188 Note 6 §3: the cleanup service first writes a
            // durable pending-cleanup record (this call happens before the transfer is
            // marked completed at both upload trigger points), then attempts with the
            // full gate set; any non-full outcome stays recorded, counted and retried
            // on state changes instead of degrading to a log line.
            val cleanupService = uploadCopyCleanup
            if (cleanupService == null) {
                releaseLocalCopyLegacy(entity, localPath, contentHash)
                return
            }
            try {
                cleanupService.recordAndAttempt(entity.id, localPath, contentHash)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                // A cleanup problem must never turn a successful Telegram upload into a failed one.
                SafeLog.w(TAG, "Automatic local-copy cleanup failed after upload.", error)
            }
            return
        }

        // Preserve the existing desktop behaviour. Legacy staged imports are temporary and can
        // still be removed after completion; ordinary desktop uploads remain user-controlled.
        if (fileImporter.isStaged(localPath)) {
            File(localPath).delete()
            fileDao.setLocalPath(entity.id, null)
            return
        }
        if (type != TransferType.BACKUP) return
        if (!settingsRepository.preferences.first().deleteAfterUpload) return
        if (fileDao.isKeptOffline(entity.id)) return

        val source = File(localPath)
        if (!source.isFile || source.length() != entity.sizeBytes) return
        if (source.length() <= EAGER_HASH_LIMIT &&
            (contentHash == null || Hashing.sha256(source) != contentHash)
        ) {
            return
        }
        val cleanup = localCopyDeleter.delete(listOf(localPath))
        if (cleanup.deletedCount > 0) fileDao.setLocalPath(entity.id, null)
    }

    /**
     * Pre-vc188 single-attempt cleanup, kept only for direct test
     * constructions that do not supply an [UploadCopyCleanupService].
     * Production always goes through the durable, retried service.
     */
    private suspend fun releaseLocalCopyLegacy(
        entity: FileEntity,
        localPath: String,
        contentHash: String?
    ) {
        val latest = fileDao.byId(entity.id) ?: return
        if (
            latest.localPath != localPath ||
            latest.messageId == null ||
            latest.remoteFileId == null ||
            latest.backupState != BackupState.BACKED_UP
        ) {
            return
        }
        val source = File(localPath)
        if (!source.isFile || source.length() != latest.sizeBytes) return
        if (source.length() <= EAGER_HASH_LIMIT &&
            (contentHash == null || Hashing.sha256(source) != contentHash)
        ) {
            return
        }
        try {
            when (val result = fileRepository.deleteLocalCopy(listOf(entity.id))) {
                is AppResult.Success -> {
                    val cleanup = result.value
                    if (cleanup.consentRequest != null) {
                        SafeLog.w(
                            TAG,
                            "Automatic local-copy cleanup needs Android confirmation; the copy was retained."
                        )
                    }
                    if (cleanup.failedCount > 0 || cleanup.unverifiedCount > 0) {
                        SafeLog.w(
                            TAG,
                            "Automatic local-copy cleanup was incomplete; remaining files were retained."
                        )
                    }
                }
                is AppResult.Failure -> {
                    SafeLog.w(TAG, "Automatic local-copy cleanup was skipped after upload.")
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            SafeLog.w(TAG, "Automatic local-copy cleanup failed after upload.", error)
        }
    }

    private suspend fun checkControl(transferId: String) {
        when (transferDao.byId(transferId)?.state) {
            TransferState.RUNNING -> Unit
            TransferState.PAUSED,
            TransferState.QUEUED -> throw TransferControlException(paused = true)
            TransferState.CANCELLED,
            TransferState.COMPLETED,
            TransferState.FAILED,
            null -> throw TransferControlException(paused = false)
        }
    }

    private fun stagingDir(): File =
        File(storagePaths.cacheDir, "staging").apply { mkdirs() }

    companion object {
        private const val TAG = "TransferExecutor"
        private const val DEFAULT_TDLIB_DOWNLOAD_PRIORITY = 16
        private const val MAX_TDLIB_DOWNLOAD_PRIORITY = 32
        private const val EAGER_HASH_LIMIT = 512L * 1024 * 1024

        // vc280: whole-file hashing before the first byte is
        // a preparation hold (a 409 MB file hashed fully
        // before moving). Above this, the manifest hash
        // stays null exactly as it already did above
        // 512 MiB; split uploads hash while staging parts.
        // EAGER_HASH_LIMIT above still guards local-copy
        // deletion verification and is unchanged.
        private const val PRE_UPLOAD_HASH_LIMIT = 64L * 1024 * 1024
        private const val SPACE_MARGIN_BYTES = 256L * 1024 * 1024
        private const val CONTROL_POLL_MS = 250L
        // vc276 (Note 75): decoration gets only a short grace
        // period before first bytes; missing thumbnails queue
        // after upload instead of delaying the send.
        private const val THUMBNAIL_WAIT_MS = 750L
        private const val STALL_TIMEOUT_MS = 180_000L
        private const val STALL_CODE = 408
    }
}

/** vc280: counts bytes actually written, for download size verification. */
private class CountingOutputStream(
    output: OutputStream,
    private val onBytes: (Long) -> Unit
) : FilterOutputStream(output) {

    override fun write(b: Int) {
        out.write(b)
        onBytes(1)
    }

    override fun write(b: ByteArray, off: Int, len: Int) {
        out.write(b, off, len)
        if (len > 0) onBytes(len.toLong())
    }
}
