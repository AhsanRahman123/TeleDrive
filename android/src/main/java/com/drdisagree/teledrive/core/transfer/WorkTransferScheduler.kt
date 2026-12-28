package com.drdisagree.teledrive.core.transfer

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.WorkInfo
import androidx.work.WorkManager

class WorkTransferScheduler(
    private val context: Context,
    private val drainer: TransferQueueDrainer
) : TransferScheduler {

    /**
     * A request keeps its constraints for life, so anything not running is replaced, or Wi-Fi only
     * work would keep waiting after mobile data is allowed.
     *
     * While the drainer's Pause-all hold is set, kicks are dropped entirely:
     * Pause all must hold the whole queue until an explicit resume, so a new
     * enqueue, a wake, or a backup-resume must not restart the worker behind
     * the user's back (vc184 A2; the desktop scheduler's globallyPaused latch
     * is the same contract on that platform).
     */
    override fun kick(allowMetered: Boolean) {
        if (drainer.isPauseHeld()) return
        enqueueWhenKnown(allowMetered)
    }

    /**
     * vc276 (Note 49 T4): enqueue with a policy that never
     * cancels a RUNNING drain. REPLACE on a running worker
     * cancelled preliminary uploads mid-file and re-ran
     * preparation — a visible wait, then a burst. A chained
     * APPEND_OR_REPLACE run picks up anything the running
     * drain misses; constraints still refresh on the chained
     * request.
     */
    private fun enqueueWhenKnown(allowMetered: Boolean) {
        val workManager = WorkManager.getInstance(context)
        val pending = workManager.getWorkInfosForUniqueWork(TransferQueueWorker.UNIQUE_NAME)
        pending.addListener(
            {
                val states = runCatching { pending.get() }
                    .getOrNull()
                    .orEmpty()
                    .map { it.state }
                enqueue(
                    allowMetered = allowMetered,
                    policy = transferWorkPolicy(states),
                    expedited = true
                )
            },
            Runnable::run
        )
    }

    override fun rekick(allowMetered: Boolean) {
        if (drainer.isPauseHeld()) return
        // vc273: wakeWorker (Transfers opened, app restarted)
        // must actually wake a dead queue. vc276: but opening
        // Transfers mid-upload must not REPLACE-cancel the
        // running drain (Note 49 T4) — chain instead.
        enqueueWhenKnown(allowMetered)
    }

    /**
     * Pause all, at the scheduler level (vc184 A2): set the drainer's hold and
     * stop the running worker. Previously this was the interface's no-op
     * default, so nothing at the engine level ever latched — the repository's
     * row writes were the whole of Pause all. Cancelling the unique work also
     * ends any worker chained behind the running one by earlier kicks. Rows
     * were already written PAUSED by the repository before this is called, and
     * the cancelled drain's recovery only requeues RUNNING rows, so nothing
     * here can resurrect a paused row.
     */
    override suspend fun pause() {
        drainer.setPauseHold(true)
        WorkManager.getInstance(context).cancelUniqueWork(TransferQueueWorker.UNIQUE_NAME)
    }

    /**
     * Explicit resume: clear the hold first, then restart the worker.
     *
     * vc186 A2: the restart is EXPEDITED, like [kick]. It previously went
     * through [rekick]'s non-expedited REPLACE request, which WorkManager
     * may defer under battery optimisation / Doze — the user tapped Resume
     * and the paused rows sat QUEUED with no worker running, while on
     * desktop resume starts the in-process drain immediately. A user-tapped
     * resume is exactly what expedited work (with the non-expedited
     * fallback) exists for.
     */
    override fun resume(allowMetered: Boolean) {
        drainer.setPauseHold(false)
        enqueueWhenKnown(allowMetered)
    }

    override fun isPauseHeld(): Boolean = drainer.isPauseHeld()

    private fun enqueue(
        allowMetered: Boolean,
        policy: ExistingWorkPolicy,
        expedited: Boolean
    ) {
        val request = OneTimeWorkRequestBuilder<TransferQueueWorker>()
            .setConstraints(
                Constraints.Builder()
                    .setRequiredNetworkType(
                        if (allowMetered) NetworkType.CONNECTED else NetworkType.UNMETERED
                    )
                    .build()
            )
            .apply {
                if (expedited) setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            }
            .build()
        WorkManager.getInstance(context).enqueueUniqueWork(
            TransferQueueWorker.UNIQUE_NAME,
            policy,
            request
        )
    }
}

/**
 * vc276: unique-work policy by current states. BLOCKED keeps
 * the chain, RUNNING chains behind it (never cancels bytes in
 * flight), anything else replaces stale requests so new
 * constraints apply.
 */
internal fun transferWorkPolicy(
    states: Collection<WorkInfo.State>
): ExistingWorkPolicy = when {
    WorkInfo.State.BLOCKED in states -> ExistingWorkPolicy.KEEP
    WorkInfo.State.RUNNING in states ->
        ExistingWorkPolicy.APPEND_OR_REPLACE
    else -> ExistingWorkPolicy.REPLACE
}
