package com.drdisagree.teledrive.core.transfer

import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/**
 * vc280 (Note 83, proof 2026-12-30): admission for
 * byte-moving uploads.
 *
 * Preparation (hash, thumbnail, icon, staging) runs in the
 * drainer's claimed slots without holding a byte slot. Only
 * the byte phase passes this gate, and exactly ONE large
 * upload moves bytes at a time — the upstream shape
 * (serial uploads even at six configured slots) that
 * sustained 10.4-11.3 MB/s on Pranto's PC/network/account
 * in the original app. vc276 admitted three large files at
 * once; each extra large file multiplies in-flight
 * saveFilePart requests, the server answers parts with
 * FLOOD_PREMIUM_WAIT_X, and movement collapsed to
 * burst-wait-burst at 1.2 MB/s average. TDLib's own
 * per-file part parallelism saturates the line inside the
 * one large file; the gate never limits bytes per second.
 *
 * Inside the user's 1-6 active slots, a small file may
 * overtake beside the running big file (finishes in
 * seconds, never preempts it), bounded so an endless
 * small queue cannot starve the next large file: at most
 * userMax-1 smalls pass a waiting large, then smalls queue
 * behind it. Admission is FIFO otherwise, so the next
 * large starts the moment the lane frees. User max 1 is
 * fully serial by their choice. Downloads do not pass
 * this gate.
 */
class UploadByteGate {

    class Permit internal constructor(
        private val gate: UploadByteGate
    ) {
        private var released = false

        suspend fun release() {
            if (released) return
            released = true
            gate.release()
        }
    }

    private class Waiter(
        val sizeBytes: Long,
        val userMax: Int,
        val seq: Long,
        val admitted: CompletableDeferred<Unit> =
            CompletableDeferred()
    )

    private val mutex = Mutex()
    private var active = 0
    private var nextSeq = 0L
    private val waiters = mutableListOf<Waiter>()

    /** Smalls admitted past the oldest waiting large file. */
    private var overtakesPastLarge = 0

    /**
     * Wait for admission. [controlCheck] runs every 250 ms
     * while waiting and may throw (pause/cancel) to abandon
     * the wait without losing the row's place semantics.
     */
    suspend fun acquire(
        sizeBytes: Long,
        userMax: Int,
        controlCheck: suspend () -> Unit = {}
    ): Permit {
        val waiter = mutex.withLock {
            val w = Waiter(sizeBytes, userMax, nextSeq++)
            waiters += w
            admitLocked()
            w
        }
        try {
            while (!waiter.admitted.isCompleted) {
                val done = withTimeoutOrNull(
                    CONTROL_POLL_MS.milliseconds
                ) { waiter.admitted.await() }
                if (done == null) controlCheck()
            }
        } catch (error: Throwable) {
            mutex.withLock {
                if (waiters.remove(waiter)) {
                    // Never admitted; nothing to hand back.
                } else if (waiter.admitted.isCompleted) {
                    // Admitted in the same instant as the abort:
                    // hand the slot to the next waiter.
                    active--
                    admitLocked()
                }
            }
            throw error
        }
        return Permit(this)
    }

    private suspend fun release() {
        mutex.withLock {
            active--
            admitLocked()
        }
    }

    /**
     * Admit every waiter the policy allows, oldest first.
     * A small file may pass a waiting large file only
     * [overtakesPastLarge] times per large file, so the
     * next large is never starved by smalls and starts the
     * moment the lane frees.
     */
    private fun admitLocked() {
        while (true) {
            val oldestLarge = waiters
                .filter { it.sizeBytes > SMALL_FILE_BYTES }
                .minByOrNull { it.seq }
            val next = waiters
                .filter { canAdmit(active, it.sizeBytes, it.userMax) }
                .filter { waiter ->
                    val passingLarge = oldestLarge != null &&
                        waiter.sizeBytes <= SMALL_FILE_BYTES &&
                        waiter.seq > oldestLarge.seq
                    !passingLarge ||
                        overtakesPastLarge <
                        (waiter.userMax.coerceIn(1, 6) - 1)
                            .coerceAtLeast(0)
                }
                .minByOrNull { it.seq } ?: return
            waiters.remove(next)
            active++
            if (next.sizeBytes > SMALL_FILE_BYTES) {
                overtakesPastLarge = 0
            } else if (oldestLarge != null &&
                next.seq > oldestLarge.seq
            ) {
                overtakesPastLarge++
            }
            next.admitted.complete(Unit)
        }
    }

    companion object {
        /** One gate for the process, across executor instances. */
        val shared: UploadByteGate = UploadByteGate()

        /** Large uploads moving bytes at once: exactly one. */
        const val MAX_BYTE_SLOTS: Int = 1

        /** At or below this, a file may overtake the byte cap. */
        const val SMALL_FILE_BYTES: Long = 10L * 1024 * 1024

        private const val CONTROL_POLL_MS: Long = 250L

        fun byteCap(userMax: Int): Int = MAX_BYTE_SLOTS

        fun canAdmit(
            active: Int,
            sizeBytes: Long,
            userMax: Int
        ): Boolean {
            val max = userMax.coerceIn(1, 6)
            return if (sizeBytes <= SMALL_FILE_BYTES) {
                // Small files overtake beside the big file,
                // up to the user's own active maximum.
                active < max
            } else {
                // One large byte lane: admitted only into an
                // empty lane, at every user maximum.
                active == 0
            }
        }
    }
}
