package com.drdisagree.teledrive.core.transfer

import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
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
 * vc281 (Android original = source of truth): exactly
 * ONE outgoing moves bytes at a time at every user
 * maximum, small files included. A small file wins
 * claim priority ahead of a waiting large (claim order
 * in the drainer), but never moves bytes beside a
 * running outgoing — upstream claims one outgoing at a
 * time and lets downloads use the other 1-6 slots.
 * Admission is FIFO otherwise. Downloads do not pass
 * this gate.
 */
class UploadByteGate {

    class Permit internal constructor(
        private val gate: UploadByteGate,
        private val sizeBytes: Long = 0L
    ) {
        private var released = false

        suspend fun release() {
            if (released) return
            released = true
            gate.release(sizeBytes)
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
    private var activeLarge = 0
    private var nextSeq = 0L
    private val waiters = mutableListOf<Waiter>()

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
            withContext(NonCancellable) { mutex.withLock {
                if (waiters.remove(waiter)) {
                    // Never admitted; nothing to hand back.
                } else if (waiter.admitted.isCompleted) {
                    active--
                    if (waiter.sizeBytes > SMALL_FILE_BYTES) {
                        activeLarge--
                    }
                    admitLocked()
                }
            } }
            throw error
        }
        return Permit(this, sizeBytes)
    }

    private suspend fun release(sizeBytes: Long) {
        withContext(NonCancellable) { mutex.withLock {
            active--
            if (sizeBytes > SMALL_FILE_BYTES) activeLarge--
            admitLocked()
        } }
    }

    /**
     * Admit the oldest waiter into an empty lane. FIFO:
     * the next outgoing starts the moment the lane frees,
     * and no waiter ever runs beside another.
     */
    private fun admitLocked() {
        // vc282: one large byte lane; small files move beside
        // it within the user maximum, so a folder of smalls
        // never queues one-by-one behind a large file.
        while (true) {
            val next = waiters.sortedBy { it.seq }.firstOrNull {
                canAdmit(active, activeLarge, it.sizeBytes, it.userMax)
            } ?: return
            waiters.remove(next)
            active++
            if (next.sizeBytes > SMALL_FILE_BYTES) activeLarge++
            next.admitted.complete(Unit)
        }
    }

    companion object {
        /** One gate for the process, across executor instances. */
        val shared: UploadByteGate = UploadByteGate()

        /** Large uploads moving bytes at once: exactly one. */
        const val MAX_BYTE_SLOTS: Int = 1

        /** Claim-priority small threshold (drainer order only). */
        const val SMALL_FILE_BYTES: Long = 10L * 1024 * 1024

        private const val CONTROL_POLL_MS: Long = 250L

        fun byteCap(userMax: Int): Int = MAX_BYTE_SLOTS

        fun canAdmit(
            active: Int,
            sizeBytes: Long,
            userMax: Int
        ): Boolean = canAdmit(active, 0, sizeBytes, userMax)

        fun canAdmit(
            active: Int,
            activeLarge: Int,
            sizeBytes: Long,
            userMax: Int
        ): Boolean {
            val max = userMax.coerceIn(1, 6)
            if (active >= max) return false
            // One large lane; smalls beside within max.
            return sizeBytes <= SMALL_FILE_BYTES || activeLarge == 0
        }
    }
}
