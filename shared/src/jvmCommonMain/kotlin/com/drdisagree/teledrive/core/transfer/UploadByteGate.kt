package com.drdisagree.teledrive.core.transfer

import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull

/**
 * vc276 (Note 49): admission for byte-moving uploads.
 *
 * Preparation (hash, thumbnail, icon, staging) runs in the
 * drainer's claimed slots without holding a byte slot. Only
 * the byte phase passes this gate, capped at [byteCap] large
 * uploads moving at once — enough to saturate the network
 * through TDLib's own per-file parallelism without six files
 * oversubscribing it into wait-burst-wait. A small file may
 * overtake up to the user's own concurrency maximum, so it
 * finishes in seconds beside a running big file; a running
 * upload is never preempted, so the big file's movement stays
 * continuous. Waiting files are admitted smallest-first when
 * a slot frees. Downloads do not pass this gate.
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

    /** Admit every waiter the policy allows, smallest first. */
    private fun admitLocked() {
        while (true) {
            val next = waiters
                .filter { canAdmit(active, it.sizeBytes, it.userMax) }
                .minWithOrNull(
                    compareBy<Waiter> { it.sizeBytes }
                        .thenBy { it.seq }
                ) ?: return
            waiters.remove(next)
            active++
            next.admitted.complete(Unit)
        }
    }

    companion object {
        /** One gate for the process, across executor instances. */
        val shared: UploadByteGate = UploadByteGate()

        /** Large uploads moving bytes at once, at most. */
        const val MAX_BYTE_SLOTS: Int = 2

        /** At or below this, a file may overtake the byte cap. */
        const val SMALL_FILE_BYTES: Long = 10L * 1024 * 1024

        private const val CONTROL_POLL_MS: Long = 250L

        fun byteCap(userMax: Int): Int =
            // Reserve one of the user's slots for a small file
            // to overtake beside a running big file. At user
            // max 1 the single slot is necessarily the big file;
            // at max 2 only one large file moves bytes, leaving
            // the second slot for small files; from max 3 up,
            // two large files may move together.
            (userMax - 1).coerceIn(1, MAX_BYTE_SLOTS)

        fun canAdmit(
            active: Int,
            sizeBytes: Long,
            userMax: Int
        ): Boolean {
            val max = userMax.coerceIn(1, 6)
            return active == 0 ||
                active < byteCap(max) ||
                (sizeBytes <= SMALL_FILE_BYTES && active < max)
        }
    }
}
