package com.drdisagree.teledrive.core.archive

import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * vc240 (speed D/E): a small priority permit gate for the thumbnail
 * pipeline. One gate instance is the NETWORK permit (1 holder: the
 * archive session is one pipe and TDLib keeps one download per file, so
 * parallel ranged downloads of the same archive only thrash offsets);
 * another is the DECODE permit (2 holders: inflate tail / decode / JPEG
 * of entry N overlaps the transfer of N+1 on the weak phone without
 * heating it). Higher [Ticket.priority] waiters are granted first
 * (lazy visible rows preempt queued batch work), FIFO inside one
 * priority; a queued ticket can be [Ticket.boost]ed when its row becomes
 * visible. A holder is never preempted — restarting an in-flight
 * transfer costs more than finishing it.
 *
 * Tickets are taken non-suspendingly ([acquireTicket]) so the store can
 * register and boost a fetch's ticket before it parks in [Ticket.await].
 * Cancelling the awaiting coroutine removes the ticket (or releases the
 * permit when the grant raced the cancellation).
 */
class PriorityPermitGate(private val permits: Int) {

    init {
        require(permits >= 1) { "permits must be >= 1" }
    }

    private val lock = Any()
    private var available = permits
    private var sequence = 0L
    private val waiters = mutableListOf<Ticket>()

    inner class Ticket internal constructor(priority: Int) {
        @Volatile
        var priority: Int = priority
            private set

        internal var order: Long = 0L
        internal var granted: Boolean = false
        internal var released: Boolean = false
        internal var continuation: CancellableContinuation<Unit>? = null

        /** Parks until this ticket holds a permit. */
        suspend fun await() {
            synchronized(lock) {
                if (granted) return
            }
            suspendCancellableCoroutine { cont ->
                var resumeNow = false
                synchronized(lock) {
                    if (granted) {
                        resumeNow = true
                    } else {
                        continuation = cont
                    }
                }
                cont.invokeOnCancellation {
                    val resumes = synchronized(lock) {
                        waiters.remove(this@Ticket)
                        continuation = null
                        if (granted && !released) {
                            // Grant raced the cancellation: hand the
                            // permit on instead of leaking it.
                            released = true
                            available += 1
                            grantLocked()
                        } else {
                            emptyList()
                        }
                    }
                    resumes.forEach { it.resume(Unit) }
                }
                if (resumeNow) cont.resume(Unit)
            }
        }

        /** Raises this queued ticket's priority (visible-row preemption). No-op once granted. */
        fun boost(newPriority: Int) {
            synchronized(lock) {
                if (!granted && newPriority > priority) priority = newPriority
            }
        }

        /** Returns the permit. Idempotent; safe before [await] completes only after grant. */
        fun release() {
            val resumes = synchronized(lock) {
                if (released) {
                    emptyList()
                } else {
                    released = true
                    waiters.remove(this)
                    if (granted) {
                        available += 1
                        grantLocked()
                    } else {
                        emptyList()
                    }
                }
            }
            resumes.forEach { it.resume(Unit) }
        }

        val isGranted: Boolean get() = synchronized(lock) { granted }
    }

    /** Registers a ticket; call [Ticket.await] to park until granted. */
    fun acquireTicket(priority: Int): Ticket {
        val ticket = Ticket(priority)
        val resumes = synchronized(lock) {
            ticket.order = sequence++
            waiters += ticket
            grantLocked()
        }
        resumes.forEach { it.resume(Unit) }
        return ticket
    }

    /**
     * Grants permits to the best waiters while any are available. Call
     * under [lock]; returns continuations to resume AFTER the lock is
     * dropped, so a resumed waiter never runs inside the gate's lock.
     */
    private fun grantLocked(): List<CancellableContinuation<Unit>> {
        val resumes = mutableListOf<CancellableContinuation<Unit>>()
        while (available > 0) {
            val next = waiters
                .filter { !it.granted && !it.released }
                .minWithOrNull(
                    compareByDescending<Ticket> { it.priority }.thenBy { it.order }
                ) ?: break
            waiters.remove(next)
            next.granted = true
            available -= 1
            next.continuation?.let { resumes += it }
            next.continuation = null
        }
        return resumes
    }
}
