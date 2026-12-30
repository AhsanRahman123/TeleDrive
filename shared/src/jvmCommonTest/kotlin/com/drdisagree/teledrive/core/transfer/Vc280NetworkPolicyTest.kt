package com.drdisagree.teledrive.core.transfer

import com.drdisagree.teledrive.core.telegram.DeclaredNetworkKind
import com.drdisagree.teledrive.core.telegram.NetworkDeclarationDecision
import com.drdisagree.teledrive.core.telegram.NetworkTypeDeclarationPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc280 RED (upstream 47ef4c5a + 0d03ce72 seam): a network
 * drop must reach TDLib once it is real, but the NONE gap
 * inside a wifi -> mobile handover must not be declared
 * on the way. SetNetworkType(None) then SetNetworkType
 * (Mobile) reopens every TDLib connection twice and
 * kills in-flight upload parts; upstream waits 10 s
 * before reconnecting on a loss. A real network arriving
 * still declares after the short settle, so a genuine
 * switch is not left stale.
 */
class Vc280NetworkPolicyTest {

    @Test
    fun noneGapInsideHandoverNeverDeclares() {
        val policy = NetworkTypeDeclarationPolicy()
        policy.observe(DeclaredNetworkKind.WIFI, "wifi-1", 0L)
        // Handover gap: no default network for 3 s (past
        // the short settle), then mobile appears.
        assertTrue(
            policy.observe(DeclaredNetworkKind.NONE, null, 10_000L)
                is NetworkDeclarationDecision.Wait
        )
        assertTrue(
            policy.observe(DeclaredNetworkKind.NONE, null, 13_000L)
                is NetworkDeclarationDecision.Wait
        )
        assertTrue(
            policy.observe(DeclaredNetworkKind.MOBILE, "cell-1", 13_100L)
                is NetworkDeclarationDecision.Wait
        )
        assertEquals(
            NetworkDeclarationDecision.Declare,
            policy.observe(
                DeclaredNetworkKind.MOBILE, "cell-1",
                13_100L + NetworkTypeDeclarationPolicy.SETTLE_MS
            )
        )
    }

    @Test
    fun briefDropAndReturnToSameNetworkNeverDeclares() {
        val policy = NetworkTypeDeclarationPolicy()
        policy.observe(DeclaredNetworkKind.WIFI, "wifi-1", 0L)
        assertTrue(
            policy.observe(DeclaredNetworkKind.NONE, null, 10_000L)
                is NetworkDeclarationDecision.Wait
        )
        assertTrue(
            policy.observe(DeclaredNetworkKind.NONE, null, 14_000L)
                is NetworkDeclarationDecision.Wait
        )
        assertEquals(
            NetworkDeclarationDecision.Suppress,
            policy.observe(DeclaredNetworkKind.WIFI, "wifi-1", 14_100L)
        )
    }

    @Test
    fun sustainedLossStillDeclaresNoneEventually() {
        val policy = NetworkTypeDeclarationPolicy()
        policy.observe(DeclaredNetworkKind.MOBILE, "cell-1", 0L)
        assertTrue(
            policy.observe(DeclaredNetworkKind.NONE, null, 2_000L)
                is NetworkDeclarationDecision.Wait
        )
        // Still waiting just before the loss window ends.
        assertTrue(
            policy.observe(
                DeclaredNetworkKind.NONE, null,
                2_000L + 10_000L - 1L
            ) is NetworkDeclarationDecision.Wait
        )
        assertEquals(
            NetworkDeclarationDecision.Declare,
            policy.observe(
                DeclaredNetworkKind.NONE, null,
                2_000L + 10_000L
            )
        )
        // Return of a real network declares after the
        // short settle, not the loss window.
        assertTrue(
            policy.observe(DeclaredNetworkKind.MOBILE, "cell-1", 30_000L)
                is NetworkDeclarationDecision.Wait
        )
        assertEquals(
            NetworkDeclarationDecision.Declare,
            policy.observe(
                DeclaredNetworkKind.MOBILE, "cell-1",
                30_000L + NetworkTypeDeclarationPolicy.SETTLE_MS
            )
        )
    }
}
