package com.drdisagree.teledrive.core.transfer

/**
 * Measures bytes moved during a fixed window. A window with no new bytes reports zero
 * immediately; old throughput is never carried forward as if the transfer were still moving.
 */
class ProgressTicker(
    private val intervalMs: Long = INTERVAL_MS
) {

    private var lastBytes = 0L
    private var lastTick = 0L

    fun start(bytes: Long, now: Long) {
        lastBytes = bytes
        lastTick = now
    }

    fun tick(bytes: Long, now: Long): Long? {
        val elapsed = now - lastTick
        if (elapsed < intervalMs) return null

        val moved = bytes - lastBytes
        val measured = if (moved > 0L && elapsed > 0L) {
            (moved.toDouble() * 1_000.0 / elapsed.toDouble())
                .coerceAtMost(Long.MAX_VALUE.toDouble())
                .toLong()
        } else {
            0L
        }

        // Always advance the baseline after a completed window. This also safely re-seeds
        // the meter if TDLib resets its local downloaded-byte counter after a retry.
        lastBytes = bytes
        lastTick = now
        return measured
    }

    private companion object {
        const val INTERVAL_MS = 1_000L
    }
}

/**
 * vc273: bounds progress database writes. TDLib can emit many
 * progress events per second per file; writing every one woke
 * every totals/list/notification collector each time (battery
 * warning, scroll jank, ghost digits). Bytes now persist at
 * most every [MIN_INTERVAL_MS], sooner when a large chunk
 * landed, and always at completion — still far finer than the
 * old once-per-second jumps, and monotonicity stays with the
 * DAO's MAX() guard.
 */
class ProgressWriteGate(
    private val minIntervalMs: Long = MIN_INTERVAL_MS,
    private val minDeltaBytes: Long = MIN_DELTA_BYTES
) {
    private var lastWriteAt = Long.MIN_VALUE
    private var lastWriteBytes = Long.MIN_VALUE

    fun shouldWrite(bytes: Long, totalBytes: Long, now: Long): Boolean {
        // vc275 (Note 4): a same-byte event must never write, so
        // updatedAt means "bytes last moved" again. Repeated
        // same-byte writes refreshed updatedAt and flipped the
        // row Finishing<->Running at 100%.
        if (bytes == lastWriteBytes) return false
        val due = lastWriteAt == Long.MIN_VALUE ||
            now - lastWriteAt >= minIntervalMs ||
            bytes - lastWriteBytes >= minDeltaBytes ||
            (totalBytes > 0L && bytes >= totalBytes)
        if (due) {
            lastWriteAt = now
            lastWriteBytes = bytes
        }
        return due
    }

    private companion object {
        const val MIN_INTERVAL_MS = 200L
        const val MIN_DELTA_BYTES = 256L * 1024L
    }
}

/**
 * vc274: decides whether a progress event proves the transfer
 * is still alive for the stall watchdog. Only a CHANGED byte
 * count counts once bytes have started moving: vc273 repeated
 * 100% progress forever after completion was dropped, and every
 * repeat reset the 180 s watchdog, so the row hung RUNNING.
 * vc275 (Notes 5+10): repeated ZERO bytes are not life either;
 * a named Waiting stage counts as life in the executor, and a
 * zero-byte wait is bounded by the same watchdog so it settles
 * FAILED with a working retry instead of needing force-close.
 */
class StallWatchdog {
    private var lastBytes: Long? = null

    fun madeProgress(bytes: Long): Boolean {
        val changed = bytes != lastBytes
        lastBytes = bytes
        return changed
    }
}
