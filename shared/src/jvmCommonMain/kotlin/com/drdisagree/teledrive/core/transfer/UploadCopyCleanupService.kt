package com.drdisagree.teledrive.core.transfer

import com.drdisagree.teledrive.core.common.AppResult
import com.drdisagree.teledrive.core.common.SafeLog
import com.drdisagree.teledrive.core.files.AppStoragePaths
import com.drdisagree.teledrive.core.files.Hashing
import com.drdisagree.teledrive.data.local.dao.FileDao
import com.drdisagree.teledrive.data.local.dao.PendingUploadCleanupDao
import com.drdisagree.teledrive.data.local.entity.PendingUploadCleanupEntity
import com.drdisagree.teledrive.data.local.entity.UploadCleanupOutcome
import com.drdisagree.teledrive.data.repository.isWithinManagedRoots
import com.drdisagree.teledrive.data.repository.managedLocalCopyRoots
import com.drdisagree.teledrive.domain.model.BackupState
import com.drdisagree.teledrive.domain.repository.FileRepository
import com.drdisagree.teledrive.domain.repository.SettingsRepository
import com.drdisagree.teledrive.domain.repository.StrandedCopies
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

/** What one cleanup attempt decided. Terminal outcomes clear the pending row. */
enum class UploadCleanupAttemptResult {
    /** Copy deleted (or already gone and reconciled); obligation fulfilled. */
    CLEANED,

    /** Available Offline protection applies; copy preserved on purpose. */
    KEPT_OFFLINE,

    /** Path is outside the managed roots: the original file, preserved on purpose. */
    UNMANAGED_PRESERVED,

    /** Still owed; a later state-change retry may succeed. */
    PENDING,

    /** Terminal safety block (size/hash/path); surfaced, never bypassed, not auto-retried. */
    BLOCKED
}

/**
 * vc188 Note 6 §3: reliable auto-delete of upload working copies.
 *
 * The old path was a single fire-and-forget call after upload completion whose
 * every failure mode degraded to a log line. This service turns a failed
 * attempt into a durable, visible, retried obligation:
 *
 *  - [recordAndAttempt] writes the pending row BEFORE the caller marks the
 *    transfer completed, then attempts immediately; a full success deletes
 *    the row again in the same call (the common case is unchanged).
 *  - [retryPending] is invoked on state changes only (app start, TDLib
 *    connection ready, transfer queue idle, a WorkManager pass) — never on a
 *    sleep-polling loop — and every attempt re-reads the entity fresh and
 *    re-runs the full gate set. No gate is weakened or cached between attempts:
 *    path unchanged, remote ids present, BACKED_UP, size, hash (≤512 MiB),
 *    Available Offline re-check, managed-root canonical check at delete time,
 *    and [FileRepository.deleteLocalCopy]'s own live TDLib re-verification.
 *  - Terminal blocks (size/hash/path mismatch) are marked BLOCKED: visible in
 *    the stranded counter, excluded from automatic retry until the file or
 *    entity actually changes, and never force-deleted.
 *  - MediaStore-consent outcomes stay pending as CONSENT_REQUIRED; the
 *    storage page surfaces them and the Local copies tab's existing consent
 *    flow remains the way the user grants deletion.
 *
 * A cleanup failure never fails the upload: callers treat every result here
 * as non-fatal, exactly as the old code did — the difference is the
 * obligation no longer vanishes.
 */
class UploadCopyCleanupService(
    private val fileDao: FileDao,
    private val pendingDao: PendingUploadCleanupDao,
    private val fileRepository: FileRepository,
    private val settingsRepository: SettingsRepository,
    private val storagePaths: AppStoragePaths
) {

    /**
     * Records the obligation for [fileId]'s copy at [localPath], then makes
     * the first attempt. Must be called before the transfer is marked
     * completed so a crash in between still leaves the durable row.
     */
    suspend fun recordAndAttempt(
        fileId: String,
        localPath: String,
        contentHash: String?
    ): UploadCleanupAttemptResult {
        val entity = fileDao.byId(fileId)
        val now = System.currentTimeMillis()
        pendingDao.upsert(
            PendingUploadCleanupEntity(
                fileId = fileId,
                localPath = localPath,
                expectedSizeBytes = entity?.sizeBytes ?: File(localPath).length(),
                contentHash = contentHash ?: entity?.contentHash,
                createdAt = pendingDao.byFileId(fileId)?.createdAt ?: now
            )
        )
        return attempt(fileId)
    }

    /**
     * One full-verification attempt for a recorded row. Safe to call for the
     * first attempt and for every retry; all gates are re-checked from fresh
     * state.
     */
    suspend fun attempt(fileId: String): UploadCleanupAttemptResult {
        val row = pendingDao.byFileId(fileId) ?: return UploadCleanupAttemptResult.CLEANED
        val now = System.currentTimeMillis()

        suspend fun record(outcome: UploadCleanupOutcome, blocked: Boolean): UploadCleanupAttemptResult {
            pendingDao.recordAttempt(
                fileId = fileId,
                attempts = row.attempts + 1,
                lastAttemptAt = now,
                lastOutcome = outcome.name,
                blocked = blocked,
                blockedSizeBytes = if (blocked) {
                    File(row.localPath).takeIf { it.isFile }?.length() ?: -1L
                } else {
                    null
                }
            )
            return if (blocked) {
                UploadCleanupAttemptResult.BLOCKED
            } else {
                UploadCleanupAttemptResult.PENDING
            }
        }

        suspend fun terminal(result: UploadCleanupAttemptResult): UploadCleanupAttemptResult {
            pendingDao.delete(fileId)
            return result
        }

        val latest = fileDao.byId(fileId)
            // The file record itself is gone; there is nothing left to protect or delete.
            ?: return terminal(UploadCleanupAttemptResult.CLEANED)

        // The copy was already removed by someone else (manual cleanup, a
        // previous attempt whose row delete was lost): reconcile and finish.
        if (latest.localPath == null) return terminal(UploadCleanupAttemptResult.CLEANED)

        // G1: the entity now points at a different file. Never delete the new
        // file under the old row's authority; surface as a terminal block.
        if (latest.localPath != row.localPath) {
            return record(UploadCleanupOutcome.PATH_CHANGED, blocked = true)
        }
        // G2–G4: remote mapping must still be complete.
        if (latest.messageId == null || latest.remoteFileId == null ||
            latest.backupState != BackupState.BACKED_UP
        ) {
            return record(UploadCleanupOutcome.NOT_BACKED_UP, blocked = false)
        }
        // G7: Available Offline (file flag or offline-folder subtree) is
        // re-checked on every attempt — a folder pinned after the upload
        // protects its copies from a pending retry.
        if (fileDao.isKeptOffline(fileId)) {
            return terminal(UploadCleanupAttemptResult.KEPT_OFFLINE)
        }
        // G10: the original file in its real place is never deleted. The
        // canonical managed-root check runs here, at attempt time, and again
        // inside deleteLocalCopy at delete time.
        val roots = managedLocalCopyRoots(storagePaths, settingsRepository)
        if (!isWithinManagedRoots(row.localPath, roots)) {
            return terminal(UploadCleanupAttemptResult.UNMANAGED_PRESERVED)
        }

        val source = File(row.localPath)
        if (!source.isFile) {
            // Already gone from disk: clear the stale DB path and finish.
            fileDao.setLocalPath(fileId, null)
            return terminal(UploadCleanupAttemptResult.CLEANED)
        }
        // G5: size gate, fail-closed.
        if (source.length() != latest.sizeBytes) {
            return record(UploadCleanupOutcome.SIZE_MISMATCH, blocked = true)
        }
        // G6: hash gate for files up to the eager limit, fail-closed — a null
        // hash strands the copy as a visible block, it does not skip the check.
        val expectedHash = row.contentHash ?: latest.contentHash
        if (source.length() <= EAGER_HASH_LIMIT &&
            (expectedHash == null || Hashing.sha256(source) != expectedHash)
        ) {
            return record(UploadCleanupOutcome.HASH_MISMATCH, blocked = true)
        }

        // G8–G12 run inside deleteLocalCopy, which re-verifies everything
        // independently (kept-offline, candidates, live TDLib resolveFile,
        // managed roots, TDLib-cache side, MediaStore consent).
        val result = try {
            fileRepository.deleteLocalCopy(listOf(fileId))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            SafeLog.w(TAG, "Upload-copy cleanup attempt failed; the copy was retained.", error)
            return record(UploadCleanupOutcome.DELETE_FAILED, blocked = false)
        }
        return when (result) {
            is AppResult.Failure ->
                record(UploadCleanupOutcome.DELETE_FAILED, blocked = false)
            is AppResult.Success -> {
                val cleanup = result.value
                when {
                    cleanup.consentRequest != null ->
                        record(UploadCleanupOutcome.CONSENT_REQUIRED, blocked = false)
                    cleanup.deletedCount > 0 ->
                        terminal(UploadCleanupAttemptResult.CLEANED)
                    cleanup.keptOffline > 0 ->
                        terminal(UploadCleanupAttemptResult.KEPT_OFFLINE)
                    cleanup.keptUnmanaged > 0 ->
                        terminal(UploadCleanupAttemptResult.UNMANAGED_PRESERVED)
                    cleanup.unverifiedCount > 0 ->
                        record(UploadCleanupOutcome.UNVERIFIED_TDLIB, blocked = false)
                    cleanup.failedCount > 0 -> record(
                        if (source.isFile) {
                            UploadCleanupOutcome.DELETE_FAILED
                        } else {
                            UploadCleanupOutcome.TDLIB_CACHE_FAILED
                        },
                        blocked = false
                    )
                    // deleteLocalCopy filtered the candidate out: the entity
                    // changed between our checks and its own. Stay pending.
                    else -> record(UploadCleanupOutcome.NOT_BACKED_UP, blocked = false)
                }
            }
        }
    }

    /**
     * Re-attempts every owed row. Called on state changes ([trigger] is a
     * diagnostic label only): app start, TDLib ready, queue idle, WorkManager.
     * BLOCKED rows are skipped unless the file or entity actually changed
     * (path, entity size, or on-disk length) since the block was recorded.
     */
    suspend fun retryPending(trigger: String) {
        val rows = pendingDao.all()
        if (rows.isEmpty()) return
        SafeLog.d(TAG, "Retrying ${rows.size} pending upload-copy cleanup(s): $trigger")
        for (row in rows) {
            try {
                if (row.blocked && !blockedRowChanged(row)) continue
                attempt(row.fileId)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                SafeLog.w(TAG, "Retry of upload-copy cleanup failed for ${row.fileId}.", error)
            }
        }
    }

    private suspend fun blockedRowChanged(row: PendingUploadCleanupEntity): Boolean {
        val entity = fileDao.byId(row.fileId) ?: return true // attempt() reconciles it
        if (entity.localPath != row.localPath) return true
        if (entity.sizeBytes != row.expectedSizeBytes) return true
        val file = File(row.localPath)
        val currentSize = if (file.isFile) file.length() else -1L
        return currentSize != (row.blockedSizeBytes ?: -1L)
    }

    /**
     * The permanent counter behind the storage page's
     * "Copies left after upload: X" line. A row counts only while its copy
     * still exists on disk inside a managed root, is BACKED_UP with remote
     * ids, and is not kept Available Offline. Bytes are measured on disk at
     * read time — never the DB-recorded remote size.
     */
    fun observeStrandedCopies(): Flow<StrandedCopies> =
        pendingDao.observeAll().map { rows ->
            withContext(Dispatchers.IO) { measureStranded(rows) }
        }

    /** One-shot snapshot of the same counter, for tests and diagnostics. */
    suspend fun strandedCopies(): StrandedCopies =
        withContext(Dispatchers.IO) { measureStranded(pendingDao.all()) }

    private suspend fun measureStranded(rows: List<PendingUploadCleanupEntity>): StrandedCopies {
        if (rows.isEmpty()) return StrandedCopies()
        val ids = rows.map { it.fileId }
        val entities = fileDao.byIds(ids).associateBy { it.id }
        val keptOffline = fileDao.keptOfflineIds(ids).toSet()
        val roots = managedLocalCopyRoots(storagePaths, settingsRepository)
        var count = 0
        var bytes = 0L
        val byReason = mutableMapOf<String, Int>()
        for (row in rows) {
            val entity = entities[row.fileId] ?: continue
            if (entity.localPath != row.localPath) continue
            if (entity.backupState != BackupState.BACKED_UP) continue
            if (entity.messageId == null || entity.remoteFileId == null) continue
            if (row.fileId in keptOffline) continue
            if (!isWithinManagedRoots(row.localPath, roots)) continue
            val file = File(row.localPath)
            if (!file.isFile) continue
            count++
            bytes += file.length()
            byReason[row.lastOutcome] = (byReason[row.lastOutcome] ?: 0) + 1
        }
        return StrandedCopies(count = count, measuredBytes = bytes, byReason = byReason)
    }

    companion object {
        private const val TAG = "UploadCopyCleanup"
        private const val EAGER_HASH_LIMIT = 512L * 1024 * 1024
    }
}
