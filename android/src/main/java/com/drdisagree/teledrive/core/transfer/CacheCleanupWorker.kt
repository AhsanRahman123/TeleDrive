package com.drdisagree.teledrive.core.transfer

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.drdisagree.teledrive.domain.repository.CacheRepository
import com.drdisagree.teledrive.domain.repository.SettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.first

class CacheCleanupWorker(
    appContext: Context,
    params: WorkerParameters,
    private val cacheRepository: CacheRepository,
    private val settingsRepository: SettingsRepository
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result = try {
        // vc243: migrate a stored pre-vc242 limit (1024 -> 256) before
        // reading it, so this periodic run bounds Telegram downloads at
        // the migrated limit, not the old stored 1 GB.
        settingsRepository.migrateCacheLimitOnce()
        val maxBytes = settingsRepository.preferences.first().maxCacheSizeMb.toLong() * 1024 * 1024
        // vc244: a retry run carries its attempt count so retries cap
        // out instead of scheduling worker runs forever.
        val retryAttempt = inputData.getInt(KEY_RETRY_ATTEMPT, 0)
        cacheRepository.enforceLimit(maxBytes, retryAttempt)
        Result.success()
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Result.retry()
    }

    companion object {
        const val UNIQUE_NAME = "cache_cleanup"

        /** vc244: unique name for one-time deferred-enforcement retries. */
        const val RETRY_UNIQUE_NAME = "cache_limit_retry"
        const val KEY_RETRY_ATTEMPT = "cache_limit_retry_attempt"
    }
}
