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
     * Admit the oldest waiter into an empty lane. FIFO:
     * the next outgoing starts the moment the lane frees,
     * and no waiter ever runs beside another.
     */
    private fun admitLocked() {
        if (active > 0) return
        val next = waiters.minByOrNull { it.seq } ?: return
        waiters.remove(next)
        active++
        next.admitted.complete(Unit)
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
        ): Boolean {
            // vc281: one outgoing byte lane at every user
            // maximum and every size. The user's 1-6
            // setting still bounds claimed slots (downloads
            // beside the one outgoing); it never admits a
            // second outgoing.
            @Suppress("UNUSED_PARAMETER")
            val max = userMax.coerceIn(1, 6)
            @Suppress("UNUSED_EXPRESSION")
            sizeBytes
            return active == 0
        }
    }
}
