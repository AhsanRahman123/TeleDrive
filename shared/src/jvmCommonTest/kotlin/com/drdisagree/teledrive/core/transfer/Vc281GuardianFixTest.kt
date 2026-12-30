package com.drdisagree.teledrive.core.transfer

import com.drdisagree.teledrive.core.telegram.DeclaredNetworkKind
import com.drdisagree.teledrive.core.telegram.NetworkDeclarationDecision
import com.drdisagree.teledrive.core.telegram.NetworkTypeDeclarationPolicy
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc281 guardian defects: bypasser deferral was
 * check-then-act (a user arriving after the check, or a
 * bypasser starting first, competed with the user
 * outgoing; multiple bypassers competed with each
 * other), lane permit release was neither
 * NonCancellable nor refcounted per owner, and a failed
 * network declaration was swallowed by the seeded-silent
 * path instead of retrying.
 */
class Vc281GuardianFixTest {

    @Test
    fun bypasserFirstUserWaitsForHeldInternalPermit() = runBlocking {
        val lane = OutgoingUploadLane()
        val internal = lane.acquireInternal("folder-state")
        val userDeferred = async { lane.acquireUser("file-1") }
        delay(120L)
        assertFalse(
            "user never competes with an in-flight bypasser",
            userDeferred.isCompleted
        )
        internal.release()
        val user = withTimeout(1_000L) { userDeferred.await() }
        user.release()
    }

    @Test
    fun multipleBypassersSerialize() = runBlocking {
        val lane = OutgoingUploadLane()
        val first = lane.acquireInternal("folder-state")
        val secondDeferred = async { lane.acquireInternal("index-snapshot") }
        val thirdDeferred = async { lane.acquireInternal("key-backup") }
        delay(120L)
        assertFalse(secondDeferred.isCompleted)
        assertFalse(thirdDeferred.isCompleted)
        first.release()
        val second = withTimeout(1_000L) { secondDeferred.await() }
        delay(60L)
        assertFalse("third waits for second", thirdDeferred.isCompleted)
        second.release()
        withTimeout(1_000L) { thirdDeferred.await() }.release()
    }

    @Test
    fun queuedBypasserNeverJumpsWaitingUser() = runBlocking {
        val lane = OutgoingUploadLane()
        val first = lane.acquireInternal("folder-state")
        val userDeferred = async { lane.acquireUser("file-1") }
        delay(60L)
        val queuedDeferred = async { lane.acquireInternal("index-snapshot") }
        delay(60L)
        first.release()
        val user = withTimeout(1_000L) { userDeferred.await() }
        delay(60L)
        assertFalse(
            "queued bypasser defers behind the waiting user",
            queuedDeferred.isCompleted
        )
        user.release()
        withTimeout(1_000L) { queuedDeferred.await() }.release()
    }

    @Test
    fun ownIconRunsDuringOwnTransferWithoutDeadlock() = runBlocking {
        val lane = OutgoingUploadLane()
        val user = lane.acquireUser("file-1")
        // A bypasser queued behind the user must not block
        // the transfer's own icon (that would deadlock:
        // bypasser waits user, user waits icon).
        val queuedDeferred = async { lane.acquireInternal("folder-state") }
        delay(60L)
        val icon = withTimeout(1_000L) {
            lane.acquireInternal("apk-icon", exceptOwner = "file-1")
        }
        icon.release()
        assertFalse(queuedDeferred.isCompleted)
        // Another transfer's icon still defers.
        val otherIconDeferred = async {
            lane.acquireInternal("apk-icon", exceptOwner = "file-2")
        }
        delay(60L)
        assertFalse(otherIconDeferred.isCompleted)
        user.release()
        withTimeout(1_000L) { queuedDeferred.await() }.release()
        withTimeout(1_000L) { otherIconDeferred.await() }.release()
    }

    @Test
    fun nestedInternalReentryDoesNotDeadlock() = runBlocking {
        val lane = OutgoingUploadLane()
        val result = withTimeout(1_000L) {
            lane.withInternal("index-snapshot") {
                lane.withInternal("folder-state") { "done" }
            }
        }
        assertEquals("done", result)
        // Permit fully released afterwards.
        val user = withTimeout(1_000L) { lane.acquireUser("file-1") }
        user.release()
    }

    @Test
    fun sameOwnerReentryIsRefcounted() = runBlocking {
        val lane = OutgoingUploadLane()
        val first = lane.acquireUser("file-1")
        val second = withTimeout(1_000L) { lane.acquireUser("file-1") }
        first.release()
        val otherDeferred = async { lane.acquireUser("file-2") }
        val internalDeferred = async { lane.acquireInternal("folder-state") }
        delay(120L)
        assertFalse(
            "one release must not open the lane while a " +
                "same-owner permit is still held",
            otherDeferred.isCompleted
        )
        assertFalse(internalDeferred.isCompleted)
        second.release()
        withTimeout(1_000L) { otherDeferred.await() }.release()
        withTimeout(1_000L) { internalDeferred.await() }.release()
    }

    @Test
    fun cancelledReleaseStillFreesLane() = runBlocking {
        val lane = OutgoingUploadLane()
        val user = lane.acquireUser("file-1")
        val job = launch {
            try {
                delay(60_000L)
            } finally {
                // Release from a cancelled coroutine: the
                // lane must still be freed
                // (NonCancellable), never wedged for every
                // later outgoing.
                user.release()
            }
        }
        delay(60L)
        job.cancelAndJoin()
        val next = withTimeout(1_000L) { lane.acquireUser("file-2") }
        next.release()
        assertEquals(0, lane.activeUserOutgoing())
    }

    @Test
    fun cancelledInternalReleaseStillFreesLane() = runBlocking {
        val lane = OutgoingUploadLane()
        val internal = lane.acquireInternal("folder-state")
        val job = launch {
            try {
                delay(60_000L)
            } finally {
                internal.release()
            }
        }
        delay(60L)
        job.cancelAndJoin()
        val user = withTimeout(1_000L) { lane.acquireUser("file-1") }
        user.release()
    }

    @Test
    fun cancelledWaiterDoesNotBlockLane() = runBlocking {
        val lane = OutgoingUploadLane()
        val user = lane.acquireUser("file-1")
        val waiter = async { lane.acquireUser("file-2") }
        delay(60L)
        waiter.cancelAndJoin()
        user.release()
        // The cancelled waiting user must not keep
        // bypassers (or the next user) blocked forever.
        val internal = withTimeout(1_000L) {
            lane.acquireInternal("folder-state")
        }
        internal.release()
    }

    @Test
    fun networkDeclarationFailureRetriesOnNextObservation() {
        val policy = NetworkTypeDeclarationPolicy()
        // Seeded silent initial observation is preserved.
        assertEquals(
            NetworkDeclarationDecision.Suppress,
            policy.observe(DeclaredNetworkKind.WIFI, "wifi-1", 0L)
        )
        // Settled change declares; that declaration fails
        // to reach TDLib.
        assertTrue(
            policy.observe(DeclaredNetworkKind.MOBILE, "cell-1", 1_000L)
                is NetworkDeclarationDecision.Wait
        )
        assertEquals(
            NetworkDeclarationDecision.Declare,
            policy.observe(DeclaredNetworkKind.MOBILE, "cell-1", 11_000L)
        )
        policy.reset()
        // Next observation declares again — TDLib never
        // heard the failed one, so seeded-silent must not
        // swallow the retry.
        assertEquals(
            NetworkDeclarationDecision.Declare,
            policy.observe(DeclaredNetworkKind.MOBILE, "cell-1", 12_000L)
        )
        // And once declared, the same network suppresses.
        assertEquals(
            NetworkDeclarationDecision.Suppress,
            policy.observe(DeclaredNetworkKind.MOBILE, "cell-1", 13_000L)
        )
    }

    @Test
    fun networkForcedDeclarationFailureAlsoRetries() {
        val policy = NetworkTypeDeclarationPolicy()
        policy.observe(DeclaredNetworkKind.WIFI, "wifi-1", 0L)
        policy.declareNow(DeclaredNetworkKind.WIFI, "wifi-1")
        policy.reset()
        assertEquals(
            NetworkDeclarationDecision.Declare,
            policy.observe(DeclaredNetworkKind.WIFI, "wifi-1", 1_000L)
        )
    }

    @Test
    fun ongoingGapReportedWithZeroProgressEvents() {
        val recorder = UploadEvidenceRecorder()
        recorder.begin("t1", 0L)
        assertNull(recorder.checkOngoingGap("t1", 1_000L))
        val ongoing = recorder.checkOngoingGap("t1", 6_000L)
        assertNotNull("zero-event stall is evidence too", ongoing)
        assertTrue(ongoing!!.ongoing)
        assertEquals(6_000L, ongoing.gapMs)
        // Once only.
        assertNull(recorder.checkOngoingGap("t1", 7_000L))
    }
}
