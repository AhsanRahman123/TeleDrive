package com.drdisagree.teledrive.core.transfer

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * vc281 (Android original = source of truth): one user
 * outgoing transfer owns preparation + bytes at a time
 * (upstream TransferQueueDrainer claims with
 * includeUploads = !uploading; downloads use the other
 * 1-6 slots). The drainer claim is the first lock; this
 * lane is the second, covering the upload paths that
 * bypass the queue — internal decoration (folder state,
 * index snapshot, key backup), the APK icon and
 * publish/PostReplace replacement uploads. Those defer
 * while a user outgoing runs and never block one: a user
 * claim is admitted the moment the previous user outgoing
 * finishes, whatever internal work is waiting.
 */
class OutgoingUploadLane {

    class Permit internal constructor(
        private val lane: OutgoingUploadLane,
        private val owner: String
    ) {
        private var released = false

        suspend fun release() {
            if (released) return
            released = true
            lane.releaseUser(owner)
        }
    }

    private val mutex = Mutex()
    private val userOwners = MutableStateFlow<Set<String>>(emptySet())

    /**
     * Claim the user outgoing lane for [owner] (a file id,
     * so the transfer's own icon upload can recognise
     * itself). Waits only for another user outgoing.
     */
    suspend fun acquireUser(owner: String = DEFAULT_OWNER): Permit {
        while (true) {
            val claimed = mutex.withLock {
                if (userOwners.value.isEmpty() ||
                    userOwners.value == setOf(owner)
                ) {
                    userOwners.value = userOwners.value + owner
                    true
                } else {
                    false
                }
            }
            if (claimed) return Permit(this, owner)
            userOwners.first { it.isEmpty() || it == setOf(owner) }
        }
    }

    /**
     * Internal/icon/publish turn: returns once no user
     * outgoing other than [exceptOwner] is running. The
     * icon belonging to the running transfer passes its
     * own file id and proceeds as part of that transfer's
     * preparation; every other bypasser waits.
     */
    suspend fun awaitInternalTurn(exceptOwner: String? = null) {
        userOwners.first { owners ->
            owners.all { it == exceptOwner }
        }
    }

    fun activeUserOutgoing(): Int = userOwners.value.size

    private suspend fun releaseUser(owner: String) {
        mutex.withLock {
            userOwners.value = userOwners.value - owner
        }
    }

    companion object {
        /** The one lane every outgoing path shares. */
        val shared: OutgoingUploadLane = OutgoingUploadLane()

        private const val DEFAULT_OWNER = "user-outgoing"
    }
}
