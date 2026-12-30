package com.drdisagree.teledrive.core.transfer

import com.drdisagree.teledrive.core.telegram.DeclaredNetworkKind
import com.drdisagree.teledrive.core.telegram.NetworkDeclarationDecision
import com.drdisagree.teledrive.core.telegram.NetworkTypeDeclarationPolicy
import com.drdisagree.teledrive.core.telegram.SpeedLimitNotice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc277 RED (vc276 phone FAIL, Note 49): upload burst
 * ~9.2 MB/s then frozen bytes, average decaying to
 * ~1.2 MB/s, banner "Telegram signalled an account-level
 * upload speed limit".
 *
 * Proven in code/docs before this test:
 * - The banner can only come from TDLib's real
 *   updateSpeedLimitNotification(is_upload=true): the
 *   server answered a saveFilePart with
 *   FLOOD_PREMIUM_WAIT_X (core.telegram.org/api/files),
 *   ordering the client to repeat the part after X
 *   seconds. No app code infers or throttles it.
 * - The app then latched that one notice forever
 *   (replay=1 flow, no expiry/clear), so the banner
 *   outlived the limit window and replayed to every
 *   Transfers visit.
 * - vc276's new network callback used an empty
 *   NetworkRequest (every network, not the default),
 *   recomputed the type from activeNetwork on any
 *   network's available/lost/capabilities event, and
 *   declared every computed class flip at once.
 *   SetNetworkType forces ALL TDLib connections to
 *   reopen, so a transient none/other/wifi flip
 *   mid-upload kills in-flight parts and compounds
 *   the server wait into wait-burst-wait.
 * - Equal TDLib preliminary priority is documented
 *   FIFO ("first one called will be uploaded first"),
 *   so vc276's one shared priority defeated the byte
 *   gate's small-file overtake inside TDLib.
 */
class Vc277UploadMovementTest {

    // A transient flip away and back inside the settle
    // window must never declare: no connection reopen
    // mid-upload for a network that never really left.
    @Test
    fun transientNetworkFlipNeverDeclares() {
        val policy = NetworkTypeDeclarationPolicy()
        assertEquals(
            NetworkDeclarationDecision.Declare,
            policy.observe(DeclaredNetworkKind.WIFI, "wifi-1", 0L)
        )
        assertTrue(
            policy.observe(DeclaredNetworkKind.NONE, null, 10_000L)
                is NetworkDeclarationDecision.Wait
        )
        assertEquals(
            NetworkDeclarationDecision.Suppress,
            policy.observe(DeclaredNetworkKind.WIFI, "wifi-1", 10_400L)
        )
        // Still suppressed long after: nothing was declared.
        assertEquals(
            NetworkDeclarationDecision.Suppress,
            policy.observe(DeclaredNetworkKind.WIFI, "wifi-1", 60_000L)
        )
    }

    // A real, sustained switch declares exactly once,
    // after the settle window, not on first sight.
    @Test
    fun sustainedSwitchDeclaresOnceAfterSettle() {
        val policy = NetworkTypeDeclarationPolicy()
        policy.observe(DeclaredNetworkKind.WIFI, "wifi-1", 0L)
        assertTrue(
            policy.observe(DeclaredNetworkKind.MOBILE, "cell-1", 5_000L)
                is NetworkDeclarationDecision.Wait
        )
        assertTrue(
            policy.observe(DeclaredNetworkKind.MOBILE, "cell-1", 5_500L)
                is NetworkDeclarationDecision.Wait
        )
        assertEquals(
            NetworkDeclarationDecision.Declare,
            policy.observe(
                DeclaredNetworkKind.MOBILE, "cell-1",
                5_000L + NetworkTypeDeclarationPolicy.SETTLE_MS
            )
        )
        assertEquals(
            NetworkDeclarationDecision.Suppress,
            policy.observe(DeclaredNetworkKind.MOBILE, "cell-1", 30_000L)
        )
    }

    // Capability churn on the same default network (the
    // guardian defect-2 shape) never re-declares, and a
    // same-type new network still declares once settled
    // (TDLib: call whenever the network changed, even
    // if the type remains the same).
    @Test
    fun sameNetworkChurnSuppressesNewNetworkDeclares() {
        val policy = NetworkTypeDeclarationPolicy()
        policy.observe(DeclaredNetworkKind.WIFI, "wifi-1", 0L)
        repeat(20) { i ->
            assertEquals(
                NetworkDeclarationDecision.Suppress,
                policy.observe(
                    DeclaredNetworkKind.WIFI, "wifi-1", 1_000L + i * 100L
                )
            )
        }
        assertTrue(
            policy.observe(DeclaredNetworkKind.WIFI, "wifi-2", 10_000L)
                is NetworkDeclarationDecision.Wait
        )
        assertEquals(
            NetworkDeclarationDecision.Declare,
            policy.observe(
                DeclaredNetworkKind.WIFI, "wifi-2",
                10_000L + NetworkTypeDeclarationPolicy.SETTLE_MS
            )
        )
    }

    // Sustained loss of network is real and declares
    // none once settled (vc280: the longer loss window,
    // so a handover NONE gap never declares); the return
    // declares again after the short settle.
    @Test
    fun sustainedNoneDeclaresAndReturnDeclares() {
        val policy = NetworkTypeDeclarationPolicy()
        policy.observe(DeclaredNetworkKind.MOBILE, "cell-1", 0L)
        assertTrue(
            policy.observe(DeclaredNetworkKind.NONE, null, 2_000L)
                is NetworkDeclarationDecision.Wait
        )
        assertEquals(
            NetworkDeclarationDecision.Declare,
            policy.observe(
                DeclaredNetworkKind.NONE, null,
                2_000L + NetworkTypeDeclarationPolicy.NONE_SETTLE_MS
            )
        )
        assertTrue(
            policy.observe(DeclaredNetworkKind.MOBILE, "cell-1", 20_000L)
                is NetworkDeclarationDecision.Wait
        )
        assertEquals(
            NetworkDeclarationDecision.Declare,
            policy.observe(
                DeclaredNetworkKind.MOBILE, "cell-1",
                20_000L + NetworkTypeDeclarationPolicy.SETTLE_MS
            )
        )
    }

    // The speed-limit banner is a notice with a lifetime,
    // not a latch: fresh inside its window, stale after,
    // so a passed limit cannot keep accusing Telegram
    // (or hiding a later, different-direction notice).
    @Test
    fun speedLimitNoticeExpires() {
        val notice = SpeedLimitNotice(isUpload = true, receivedAtMs = 1_000L)
        assertTrue(notice.isFresh(1_000L))
        assertTrue(notice.isFresh(1_000L + SpeedLimitNotice.TTL_MS - 1L))
        assertFalse(notice.isFresh(1_000L + SpeedLimitNotice.TTL_MS))
        assertFalse(notice.isFresh(1_000L + SpeedLimitNotice.TTL_MS * 4L))
    }

    // Small files overtake queued large files inside
    // TDLib by exactly one priority step (equal priority
    // is FIFO, so vc276's shared 24 made the gate's
    // overtake a lie); every large file stays equal so
    // no large file starves another, and internal
    // decoration stays lowest, never above user bytes.
    @Test
    fun smallUploadOvertakesByOnePriorityStep() {
        val small = UploadPriority.tdlibPriority(500_000L)
        val smallEdge = UploadPriority.tdlibPriority(10L * 1024 * 1024)
        val medium = UploadPriority.tdlibPriority(50_000_000L)
        val big = UploadPriority.tdlibPriority(1_800_000_000L)
        assertEquals(small, smallEdge)
        assertEquals(medium, big)
        assertEquals(big + 1, small)
        assertTrue(
            UploadPriority.internalTdlibPriority() < big
        )
    }
}
