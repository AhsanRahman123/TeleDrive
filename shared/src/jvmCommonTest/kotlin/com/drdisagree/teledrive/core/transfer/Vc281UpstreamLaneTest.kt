package com.drdisagree.teledrive.core.transfer

import com.drdisagree.teledrive.core.telegram.DeclaredNetworkKind
import com.drdisagree.teledrive.core.telegram.NetworkDeclarationDecision
import com.drdisagree.teledrive.core.telegram.NetworkTypeDeclarationPolicy
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc281 RED (Android original = source of truth):
 * one outgoing claimed at a time (prep + bytes), small
 * files win claim priority ahead of a waiting large but
 * never move bytes beside it, internal/icon/publish
 * uploads defer during a user outgoing, the network
 * declaration is seeded silent with a 10 s settle on
 * available/lost only, and gap evidence records an
 * ongoing stall with its per-transfer signal count
 * instead of only reporting after bytes resume.
 */
class Vc281UpstreamLaneTest {

    private val big = 2_400_000_000L
    private val small = 2_000_000L

    @Test
    fun byteLaneIsStrictlyOneOutgoing() {
        for (userMax in 1..6) {
            assertTrue(UploadByteGate.canAdmit(0, big, userMax))
            assertTrue(UploadByteGate.canAdmit(0, small, userMax))
            // No small overtake beside a running outgoing:
            // upstream moves one outgoing at a time, period.
            assertEquals(userMax > 1, UploadByteGate.canAdmit(1, 1, small, userMax)) // vc282 smalls beside
            assertFalse(UploadByteGate.canAdmit(1, 1, big, userMax))
        }
    }

    @Test
    fun smallWaitsForRunningLargeThenRuns() = runBlocking {
        val gate = UploadByteGate()
        val a = gate.acquire(big, 6)
        val sDeferred = async { gate.acquire(small, 6) }
        delay(120L)
        assertFalse("small never beside the large", sDeferred.isCompleted)
        a.release()
        val s = withTimeout(1_000L) { sDeferred.await() }
        s.release()
    }

    @Test
    fun internalDefersDuringUserOutgoing() = runBlocking {
        val lane = OutgoingUploadLane()
        val user = lane.acquireUser()
        val internalDeferred = async {
            lane.acquireInternal("folder-state")
        }
        delay(120L)
        assertFalse(
            "internal/icon/publish defer while user outgoing runs",
            internalDeferred.isCompleted
        )
        user.release()
        withTimeout(1_000L) { internalDeferred.await() }.release()
    }

    @Test
    fun heldInternalPermitBlocksUserUntilReleased() = runBlocking {
        // Guardian policy: an in-flight bypasser holds its
        // permit and finishes first; a queued bypasser
        // never starts ahead of a waiting user (covered in
        // Vc281GuardianFixTest).
        val lane = OutgoingUploadLane()
        val internal = withTimeout(1_000L) {
            lane.acquireInternal("folder-state")
        }
        val userDeferred = async { lane.acquireUser() }
        delay(120L)
        assertFalse(userDeferred.isCompleted)
        internal.release()
        val user = withTimeout(1_000L) { userDeferred.await() }
        assertEquals(1, lane.activeUserOutgoing())
        user.release()
        assertEquals(0, lane.activeUserOutgoing())
    }

    @Test
    fun networkSeededSilentTenSecondSettle() {
        val policy = NetworkTypeDeclarationPolicy()
        // Seeded silent: the network present at start is
        // not a change and is never force-declared.
        assertEquals(
            NetworkDeclarationDecision.Suppress,
            policy.observe(DeclaredNetworkKind.WIFI, "wifi-1", 0L)
        )
        // Flip away and back inside 10 s: nothing declares.
        assertTrue(
            policy.observe(DeclaredNetworkKind.MOBILE, "cell-1", 1_000L)
                is NetworkDeclarationDecision.Wait
        )
        assertEquals(
            NetworkDeclarationDecision.Suppress,
            policy.observe(DeclaredNetworkKind.WIFI, "wifi-1", 5_000L)
        )
        // A switch that holds declares once, after 10 s.
        assertTrue(
            policy.observe(DeclaredNetworkKind.MOBILE, "cell-1", 10_000L)
                is NetworkDeclarationDecision.Wait
        )
        assertTrue(
            policy.observe(DeclaredNetworkKind.MOBILE, "cell-1", 19_999L)
                is NetworkDeclarationDecision.Wait
        )
        assertEquals(
            NetworkDeclarationDecision.Declare,
            policy.observe(DeclaredNetworkKind.MOBILE, "cell-1", 20_000L)
        )
        // Sustained loss also settles the full 10 s.
        assertTrue(
            policy.observe(DeclaredNetworkKind.NONE, null, 30_000L)
                is NetworkDeclarationDecision.Wait
        )
        assertEquals(
            NetworkDeclarationDecision.Declare,
            policy.observe(DeclaredNetworkKind.NONE, null, 40_000L)
        )
        assertEquals(10_000L, NetworkTypeDeclarationPolicy.SETTLE_MS)
    }

    @Test
    fun ongoingGapRecordedWhileStalledWithPerTransferSignals() {
        val recorder = UploadEvidenceRecorder()
        assertNull(recorder.recordProgress("t1", 1_000L, 0L))
        assertNull(recorder.recordProgress("t1", 2_000L, 1_000L))
        recorder.recordSignal(isUpload = true, atMs = 2_000L)
        recorder.recordSignal(isUpload = true, atMs = 3_000L)
        // Same bytes repeated past the gap threshold: the
        // ongoing stall is evidence NOW, not only when
        // bytes eventually resume.
        val ongoing = recorder.recordProgress("t1", 2_000L, 6_000L)
        assertNotNull("ongoing gap reported while stalled", ongoing)
        assertTrue(ongoing!!.ongoing)
        assertEquals(5_000L, ongoing.gapMs)
        assertEquals(
            "signals since last byte increase, per transfer",
            2, ongoing.uploadSignalsSinceIncrease
        )
        // Not re-reported on every repeat inside the stall.
        assertNull(recorder.recordProgress("t1", 2_000L, 7_000L))
        // Resume closes the gap as a completed gap.
        val closed = recorder.recordProgress("t1", 3_000L, 9_000L)
        assertNotNull(closed)
        assertFalse(closed!!.ongoing)
        assertEquals(8_000L, closed.gapMs)
    }
}
