package com.drdisagree.teledrive.core.transfer

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters

/**
 * vc188 Note 6 §3: a WorkManager pass over durable pending upload-copy
 * cleanups. Enqueued with a connected-network constraint, so "network
 * regained" is one of the state changes that re-runs full verification;
 * WorkManager's backoff only schedules this worker — the retry mechanism
 * itself is the re-verification in [UploadCopyCleanupService], not a timer.
 */
class UploadCleanupWorker(
    appContext: Context,
    params: WorkerParameters,
    private val uploadCopyCleanup: UploadCopyCleanupService
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        uploadCopyCleanup.retryPending("workmanager")
        return Result.success()
    }

    companion object {
        const val UNIQUE_NAME = "upload_cleanup"
    }
}
