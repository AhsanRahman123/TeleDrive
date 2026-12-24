package com.drdisagree.teledrive.data.repository

import com.drdisagree.teledrive.core.common.SafeLog
import kotlinx.coroutines.CancellationException

/**
 * vc244: what one cache-limit enforcement run actually did, measured
 * before and after. The UI's over-limit state and the retry decision
 * both read this — enforcement is never silent again.
 */
data class CacheEnforcementOutcome(
    val limitBytes: Long,
    /** Non-thumbnail cache bytes before enforcement. */
    val beforeBytes: Long,
    /** Non-thumbnail cache bytes re-measured after enforcement. */
    val afterBytes: Long,
    /** Telegram's pile was left alone because transfers are unfinished. */
    val deferredByTransfers: Boolean = false,
    val unfinishedTransfers: Int = 0,
    /** The bound handed to TDLib's storage control, when it was called. */
    val telegramBoundBytes: Long? = null,
    /** vc263: TDLib's own pile accounting at enforcement time, when read. */
    val telegramStatsBytes: Long? = null,
    val retryScheduled: Boolean = false
) {
    val stillOverLimit: Boolean get() = afterBytes > limitBytes
}

/**
 * vc244: cache-limit enforcement as one testable unit with injected
 * effects (fake Telegram client / scheduler in tests).
 *
 * The vc243 hole: when transfers were unfinished, the Telegram-pile
 * step was skipped silently — no log, no retry, no post-check — so a
 * 597 MB cache sat over a 256 MB limit forever while every screen
 * implied the limit held. Now:
 *  - the guard block is logged with the unfinished-transfer count;
 *  - a one-time retry is scheduled (existing WorkManager route on
 *    Android; desktop has no background scheduler and reports
 *    retryScheduled=false honestly) when enforcement was deferred
 *    or the re-measure is still over;
 *  - before/after bytes are re-measured and logged against the limit;
 *  - retries are capped ([MAX_RETRY_ATTEMPTS]) so a pile that cannot
 *    shrink does not schedule worker runs forever — the daily cleanup
 *    and the Free up space over-limit Clear action remain.
 *
 * The transfer guard itself is NOT narrowed and tdlib files are never
 * deleted directly: the only route into Telegram's pile stays TDLib's
 * own storage control (OptimizeStorage) via [enforceTelegramLimit].
 * There is no clean transfer-drain hook to hang this on (the transfer
 * engine owns its lifecycle), so the retry worker is the mechanism.
 */
class CacheLimitEnforcer(
    private val maintenance: suspend () -> Unit,
    private val snapshot: suspend () -> CacheSnapshot,
    private val indexedEntries: suspend () -> List<CacheLimitEntry>,
    private val deleteIndexed: suspend (List<String>) -> Unit,
    private val unfinishedTransfers: suspend () -> Int,
    private val enforceTelegramLimit: suspend (Long) -> Unit,
    /** True only when a retry was actually scheduled (desktop: never). */
    private val scheduleRetry: (attempt: Int) -> Boolean,
    private val publish: (CacheSnapshot) -> Unit,
    /**
     * vc263: TDLib's own pile accounting (GetStorageStatistics).
     * The OptimizeStorage bound is computed in that ruler when
     * available; allocated is the fallback. Both are logged.
     */
    private val telegramStatsBytes: suspend () -> Long? = { null }
) {

    suspend fun enforce(maxBytes: Long, retryAttempt: Int = 0, userInitiated: Boolean = false): CacheEnforcementOutcome {
        maintenance()
        val before = snapshot()
        val beforeBytes = before.nonThumbnailBytes()
        if (beforeBytes <= maxBytes && before.untrackedTdlibBytes <= maxBytes) {
            publish(before)
            return CacheEnforcementOutcome(
                limitBytes = maxBytes,
                beforeBytes = beforeBytes,
                afterBytes = beforeBytes
            )
        }

        val plan = planCacheLimitEviction(
            totalBytes = beforeBytes,
            maxBytes = maxBytes,
            indexedEntries = indexedEntries(),
            untrackedBytes = before.untrackedBytes,
            untrackedTdlibBytes = before.untrackedTdlibBytes
        )
        if (plan.victimPaths.isNotEmpty()) {
            deleteIndexed(plan.victimPaths)
        }

        var deferred = false
        var unfinished = 0
        var telegramBound: Long? = null
        var tdlibStats: Long? = null
        if (plan.needsTelegramLimit || before.untrackedTdlibBytes > maxBytes) {
            // TDLib storage optimisation bound: size only, the proven
            // OptimizeStorage semantics; no TTL/count option is guessed.
            // vc243: hand TDLib the plan's bound (pile minus the excess
            // over the whole-cache limit), not the limit itself.
            // vc263: that excess is applied in TDLib's own accounting
            // when GetStorageStatistics answers — the allocated ruler
            // undercounts sparse partials TDLib counts at full size.
            val allocatedBound =
                if (plan.needsTelegramLimit) plan.telegramLimitBytes else maxBytes
            val excess = (before.untrackedTdlibBytes - allocatedBound)
                .coerceAtLeast(0L)
            tdlibStats = runCatching { telegramStatsBytes() }.getOrNull()
            val bound = telegramBoundBytes(
                tdlibStatsBytes = tdlibStats,
                allocatedBytes = before.untrackedTdlibBytes,
                excessBytes = excess
            )
            SafeLog.d(
                TAG,
                "Cache limit bound: tdlibStats=$tdlibStats " +
                    "allocated=${before.untrackedTdlibBytes} " +
                    "logical=${before.tdlibLogicalBytes} excess=$excess " +
                    "allocatedBound=$allocatedBound bound=$bound"
            )
            unfinished = unfinishedTransfers()
            if (unfinished > 0 && !userInitiated) {
                deferred = true
                SafeLog.w(
                    TAG,
                    "Cache limit $maxBytes not enforced on Telegram downloads " +
                        "(${before.untrackedTdlibBytes} bytes): $unfinished unfinished " +
                        "transfer(s) — deferred until they finish"
                )
            } else {
                telegramBound = bound
                SafeLog.d(
                    TAG,
                    "Enforcing cache limit $maxBytes: Telegram downloads " +
                        "${before.untrackedTdlibBytes} -> bound $bound"
                )
                try {
                    enforceTelegramLimit(bound)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    SafeLog.w(TAG, "Enforcing the cache limit on Telegram's storage failed", error)
                }
            }
        }

        // Post-verify: re-measure and say plainly where the cache stands
        // against the limit. OptimizeStorage shrinks asynchronously, so
        // still-over here schedules the retry that re-checks later.
        val after = snapshot()
        publish(after)
        val afterBytes = after.nonThumbnailBytes()
        val stillOver = afterBytes > maxBytes
        var retryScheduled = false
        if (deferred || stillOver) {
            if (retryAttempt < MAX_RETRY_ATTEMPTS) {
                // retryScheduled is true only when the scheduler
                // actually scheduled one (desktop has no background
                // scheduler and returns false); a scheduling failure
                // is logged, never reported as a scheduled retry,
                // and never escapes enforcement.
                retryScheduled = try {
                    scheduleRetry(retryAttempt + 1)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    SafeLog.w(
                        TAG,
                        "Scheduling the cache-limit retry failed; " +
                            "the next explicit trigger will enforce",
                        error
                    )
                    false
                }
                if (!retryScheduled) {
                    SafeLog.w(
                        TAG,
                        "Cache still over limit ($afterBytes > $maxBytes) and no " +
                            "retry was scheduled on this platform; the next " +
                            "explicit trigger will enforce"
                    )
                }
            } else {
                SafeLog.w(
                    TAG,
                    "Cache still over limit after $retryAttempt retries " +
                        "($afterBytes > $maxBytes); daily cleanup and the " +
                        "Free up space Clear action remain"
                )
            }
        }
        SafeLog.d(
            TAG,
            "Cache limit enforcement: before=$beforeBytes after=$afterBytes " +
                "limit=$maxBytes deferred=$deferred unfinished=$unfinished " +
                "telegramBound=$telegramBound stillOver=$stillOver " +
                "retryScheduled=$retryScheduled attempt=$retryAttempt"
        )
        return CacheEnforcementOutcome(
            limitBytes = maxBytes,
            beforeBytes = beforeBytes,
            afterBytes = afterBytes,
            deferredByTransfers = deferred,
            unfinishedTransfers = unfinished,
            telegramBoundBytes = telegramBound,
            telegramStatsBytes = tdlibStats,
            retryScheduled = retryScheduled
        )
    }

    companion object {
        private const val TAG = "CacheRepository"

        /** ~2 hours of 15-minute retries, then the daily worker owns it. */
        const val MAX_RETRY_ATTEMPTS = 8
    }
}

/** The cache the user's slider governs: every pile except thumbnails. */
fun CacheSnapshot.nonThumbnailBytes(): Long =
    previewBytes + streamBytes + tempBytes + untrackedBytes
