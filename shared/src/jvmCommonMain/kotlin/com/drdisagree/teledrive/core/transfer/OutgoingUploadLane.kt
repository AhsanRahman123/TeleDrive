package com.drdisagree.teledrive.core.transfer

import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.CoroutineContext
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * vc281 (Android original = source of truth): one user
 * outgoing transfer owns preparation + bytes at a time
 * (upstream TransferQueueDrainer claims with
 * includeUploads = !uploading; downloads use the other
 * 1-6 slots). The drainer claim is the first lock; this
 * lane is the second, covering the upload paths that
 * bypass the queue — internal decoration (folder state,
 * index snapshot, key backup), the APK icon and
 * publish/PostReplace replacement uploads.
 *
 * Guardian fix: a bypasser no longer checks the lane and
 * then uploads unheld (check-then-act let a user
 * arriving after the check, a bypasser that started
 * first, and multiple bypassers all move bytes beside
 * each other). Every bypasser now HOLDS an internal
 * permit for the whole upload duration, and exactly one
 * internal permit exists at a time.
 *
 * User-arrival policy, defined: an in-flight bypasser
 * finishes (its bytes are already moving; decoration
 * uploads are small and the folder-state/icon ones are
 * time-bounded), but no queued bypasser may start ahead
 * of a waiting user, and no bypasser starts while a user
 * outgoing runs. The one exception is the running
 * transfer's own icon ([acquireInternal] exceptOwner):
 * it is part of that transfer's preparation, jumps the
 * bypasser queue, and never waits for its own transfer
 * (that would deadlock — the transfer is waiting for
 * the icon).
 */
class OutgoingUploadLane {

    class Permit internal constructor(
        private val releaseAction: suspend () -> Unit
    ) {
        private val released = AtomicBoolean(false)

        /**
         * Idempotent and NonCancellable: releasing from a
         * cancelled coroutine (pause/cancel of the owning
         * transfer) must still free the lane, never wedge
         * every later outgoing behind a permit nobody
         * holds. The flag flips only via compareAndSet,
         * so a second release is a no-op rather than a
         * second decrement.
         */
        suspend fun release() {
            if (!released.compareAndSet(false, true)) return
            withContext(NonCancellable) { releaseAction() }
        }
    }

    /** Marks a coroutine already inside [withInternal] on this lane. */
    private inner class InternalContext(
        val lane: OutgoingUploadLane,
        val token: Long
    ) : CoroutineContext.Element {
        override val key: CoroutineContext.Key<*> = InternalContextKey
    }

    private object InternalContextKey :
        CoroutineContext.Key<InternalContext>

    private val mutex = Mutex()

    // Bumped on every state change; waiters re-check under
    // the mutex, so grants are decided atomically.
    private val version = MutableStateFlow(0L)

    // User owners with refcounts: the same transfer may
    // re-enter (its own preparation), and one release
    // must not open the lane while another same-owner
    // permit is still held.
    private val userOwners = mutableMapOf<String, Pair<Int, Long>>()
    private val waitingUsers = ArrayDeque<Long>()

    private var internalToken: Long? = null
    private var internalExceptOwner: String? = null
    private var internalRefCount = 0
    private val waitingInternal = ArrayDeque<Long>()

    private var nextTicket = 1L

    /**
     * Claim the user outgoing lane for [owner] (a file id,
     * so the transfer's own icon upload can recognise
     * itself). Waits for another user outgoing and for an
     * in-flight bypasser that is not its own icon; queued
     * bypassers never start ahead of it.
     */
    suspend fun acquireUser(
        owner: String = DEFAULT_OWNER,
        sizeBytes: Long = Long.MAX_VALUE,
        userMax: Int = 6,
        controlCheck: (suspend () -> Unit)? = null
    ): Permit {
        var ticket: Long? = null
        try {
            while (true) {
                val seen = version.value
                val granted = mutex.withLock {
                    if (canGrantUserLocked(owner, ticket, sizeBytes, userMax)) {
                        ticket?.let { waitingUsers.remove(it) }
                        ticket = null
                        val prev = userOwners[owner]
                        userOwners[owner] =
                            ((prev?.first ?: 0) + 1) to sizeBytes
                        activeUsers = userOwners.size
                        bumpLocked()
                        true
                    } else {
                        if (ticket == null) {
                            val queued = nextTicket++
                            ticket = queued
                            waitingUsers.addLast(queued)
                            bumpLocked()
                        }
                        false
                    }
                }
                if (granted) {
                    return Permit { releaseUserLocked(owner) }
                }
                // vc282: pause/cancel reachable while waiting.
                val waited = kotlinx.coroutines.withTimeoutOrNull(250L) {
                    version.first { it != seen }
                }
                if (waited == null) controlCheck?.invoke()
            }
        } finally {
            // A cancelled waiter leaves the queue, so it
            // cannot block bypassers or later users forever.
            ticket?.let { queued ->
                withContext(NonCancellable) {
                    mutex.withLock {
                        if (waitingUsers.remove(queued)) bumpLocked()
                    }
                }
            }
        }
    }

    /**
     * Hold the internal/bypasser permit for one upload's
     * whole duration. [owner] names the bypasser for
     * diagnostics; each acquisition is its own permit, so
     * two bypassers with the same name still serialise.
     * [exceptOwner] is the running transfer whose own
     * icon this is: granted beside that transfer only.
     */
    suspend fun acquireInternal(
        owner: String,
        exceptOwner: String? = null
    ): Permit {
        val token = acquireInternalToken(exceptOwner)
        return Permit { releaseInternalLocked(token) }
    }

    /**
     * [acquireInternal] around [block], re-entrant: a
     * bypasser started from inside another bypasser on
     * this lane (index snapshot pointing the folder state
     * at itself) shares the held permit by refcount
     * instead of deadlocking against itself.
     */
    suspend fun <T> withInternal(
        owner: String,
        exceptOwner: String? = null,
        block: suspend () -> T
    ): T {
        val held = currentCoroutineContext()[InternalContextKey]
        if (held != null && held.lane === this) {
            val token = mutex.withLock {
                check(internalToken == held.token) {
                    "internal permit released under its holder"
                }
                internalRefCount++
                held.token
            }
            try {
                return block()
            } finally {
                withContext(NonCancellable) {
                    mutex.withLock { releaseInternalLocked(token) }
                }
            }
        }
        val token = acquireInternalToken(exceptOwner)
        try {
            return withContext(InternalContext(this, token)) { block() }
        } finally {
            withContext(NonCancellable) {
                mutex.withLock { releaseInternalLocked(token) }
            }
        }
    }

    @Volatile
    private var activeUsers = 0

    fun activeUserOutgoing(): Int = activeUsers

    private suspend fun acquireInternalToken(
        exceptOwner: String?
    ): Long {
        var ticket: Long? = null
        try {
            while (true) {
                val seen = version.value
                var grantedToken: Long? = null
                mutex.withLock {
                    if (canGrantInternalLocked(exceptOwner, ticket)) {
                        ticket?.let { waitingInternal.remove(it) }
                        ticket = null
                        val token = nextTicket++
                        internalToken = token
                        internalExceptOwner = exceptOwner
                        internalRefCount = 1
                        bumpLocked()
                        grantedToken = token
                    } else if (ticket == null) {
                        val queued = nextTicket++
                        ticket = queued
                        waitingInternal.addLast(queued)
                        bumpLocked()
                    }
                }
                grantedToken?.let { return it }
                version.first { it != seen }
            }
        } finally {
            ticket?.let { queued ->
                withContext(NonCancellable) {
                    mutex.withLock {
                        if (waitingInternal.remove(queued)) {
                            bumpLocked()
                        }
                    }
                }
            }
        }
    }

    /** Caller holds [mutex]. */
    private fun canGrantUserLocked(
        owner: String,
        ticket: Long?,
        sizeBytes: Long = Long.MAX_VALUE,
        userMax: Int = 6
    ): Boolean {
        if (owner in userOwners) {
            // re-entry below still checks internal holder
        } else {
            // vc282: one large owner; small owners beside it
            // within the user maximum.
            if (userOwners.size >= userMax.coerceIn(1, 6)) return false
            val largeRunning = userOwners.values.any {
                it.second > UploadByteGate.SMALL_FILE_BYTES
            }
            if (sizeBytes > UploadByteGate.SMALL_FILE_BYTES &&
                largeRunning
            ) return false
            val small = sizeBytes <= UploadByteGate.SMALL_FILE_BYTES
            if (waitingUsers.isNotEmpty() &&
                waitingUsers.first() != ticket && !small
            ) {
                return false
            }
        }
        // An in-flight bypasser finishes first, unless it
        // is this transfer's own icon.
        val holderExcept = internalExceptOwner
        if (internalToken != null && holderExcept != owner) {
            return false
        }
        return true
    }

    /** Caller holds [mutex]. */
    private fun canGrantInternalLocked(
        exceptOwner: String?,
        ticket: Long?
    ): Boolean {
        if (internalToken != null) return false
        val ownTransferRunning = exceptOwner != null &&
            exceptOwner in userOwners
        if (!ownTransferRunning) {
            if (userOwners.isNotEmpty()) return false
            // A waiting user outranks every queued bypasser.
            if (waitingUsers.isNotEmpty()) return false
            // Bypassers otherwise run in arrival order. The
            // running transfer's own icon jumps this queue:
            // the queued bypassers wait for that transfer,
            // which waits for its icon.
            if (waitingInternal.isNotEmpty() &&
                waitingInternal.first() != ticket
            ) {
                return false
            }
        }
        return true
    }

    /** Caller holds [mutex] (via the permit's NonCancellable release). */
    private suspend fun releaseUserLocked(owner: String) {
        mutex.withLock {
            val entry = userOwners[owner]
            val count = entry?.first ?: 0
            if (count <= 1) {
                userOwners.remove(owner)
                activeUsers = userOwners.size
            } else {
                userOwners[owner] = (count - 1) to (entry?.second ?: 0L)
            }
            bumpLocked()
        }
    }

    /** Caller holds [mutex]. */
    private fun releaseInternalLocked(token: Long) {
        if (internalToken != token) return
        internalRefCount--
        if (internalRefCount <= 0) {
            internalToken = null
            internalExceptOwner = null
            internalRefCount = 0
            bumpLocked()
        }
    }

    /** Caller holds [mutex]. */
    private fun bumpLocked() {
        version.value += 1
    }

    companion object {
        /** The one lane every outgoing path shares. */
        val shared: OutgoingUploadLane = OutgoingUploadLane()

        private const val DEFAULT_OWNER = "user-outgoing"
    }
}
