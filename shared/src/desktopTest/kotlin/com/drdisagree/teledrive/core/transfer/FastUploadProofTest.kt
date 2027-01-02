package com.drdisagree.teledrive.core.transfer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FastUploadProofTest {

    @Test
    fun `lanes snap to proof set`() {
        assertEquals(1, FastUploadProof.sanitizeLanes(1))
        assertEquals(2, FastUploadProof.sanitizeLanes(2))
        assertEquals(4, FastUploadProof.sanitizeLanes(4))
        assertEquals(8, FastUploadProof.sanitizeLanes(8))
        assertEquals(4, FastUploadProof.sanitizeLanes(3))
        assertEquals(4, FastUploadProof.sanitizeLanes(0))
    }

    @Test
    fun `proxy hard-disables and account mismatch blocks`() {
        assertEquals(
            FastUploadProof.BlockReason.PROXY_ON,
            FastUploadProof.blockReason(
                enabled = true, proxyEnabled = true, hasSession = true,
                boundUserId = 7L, currentUserId = 7L, nativeAvailable = true
            )
        )
        assertEquals(
            FastUploadProof.BlockReason.ACCOUNT_MISMATCH,
            FastUploadProof.blockReason(
                enabled = true, proxyEnabled = false, hasSession = true,
                boundUserId = 7L, currentUserId = 8L, nativeAvailable = true
            )
        )
        assertNull(
            FastUploadProof.blockReason(
                enabled = true, proxyEnabled = false, hasSession = true,
                boundUserId = 7L, currentUserId = 7L, nativeAvailable = true
            )
        )
    }

    @Test
    fun `resume identity must match exactly including random id`() {
        val identity = FastUploadProof.ResumeIdentity(
            sizeBytes = 100, mtimeMs = 5, fileName = "a.bin",
            chatId = -1001, randomId = 42
        )
        assertTrue(FastUploadProof.resumeMatches(identity, identity))
        // Staging files are recreated per attempt: mtime drift
        // alone must not discard a valid resume.
        assertTrue(
            FastUploadProof.resumeMatches(
                identity, identity.copy(mtimeMs = 6)
            )
        )
        assertFalse(
            FastUploadProof.resumeMatches(
                identity.copy(randomId = 0), identity.copy(randomId = 0)
            )
        )
        assertFalse(FastUploadProof.resumeMatches(null, identity))
    }

    @Test
    fun `kill bars use sustained medians`() {
        val mib = 1024L * 1024
        val file = FastUploadProof.MIN_PROOF_FILE_BYTES
        // 8 lanes fast and >2x 1-lane: pass.
        assertEquals(
            FastUploadProof.ProofVerdict.PASS,
            FastUploadProof.verdict(
                file,
                listOf(1 * mib, 1 * mib),
                listOf(9 * mib, 10 * mib)
            )
        )
        // 8-lane median under 4 MiB/s: kill.
        assertEquals(
            FastUploadProof.ProofVerdict.KILL,
            FastUploadProof.verdict(
                file,
                listOf(1 * mib, 1 * mib),
                listOf(3 * mib, 3 * mib)
            )
        )
        // 8 lanes not double 1-lane: kill.
        assertEquals(
            FastUploadProof.ProofVerdict.KILL,
            FastUploadProof.verdict(
                file,
                listOf(4 * mib, 4 * mib),
                listOf(7 * mib, 7 * mib)
            )
        )
        // Small file or single runs: inconclusive, never pass.
        assertEquals(
            FastUploadProof.ProofVerdict.INCONCLUSIVE,
            FastUploadProof.verdict(
                128 * mib,
                listOf(1 * mib, 1 * mib),
                listOf(9 * mib, 9 * mib)
            )
        )
        assertEquals(
            FastUploadProof.ProofVerdict.KILL,
            FastUploadProof.verdict(
                file,
                listOf(1 * mib, 1 * mib),
                listOf(9 * mib, 9 * mib),
                safetyFailure = true
            )
        )
    }

    @Test
    fun `guardian reconcile raw id shifts and verifies`() {
        assertEquals(12345L shl 20, FastUploadProof.tdlibMessageId(12345L))
        assertTrue(
            FastUploadProof.reconcileMatches(
                -1001, 99L shl 20, 500, -1001, 99, 500
            )
        )
        // Raw id unshifted, neighbour, wrong size/chat all reject.
        assertFalse(
            FastUploadProof.reconcileMatches(-1001, 99, 500, -1001, 99, 500)
        )
        assertFalse(
            FastUploadProof.reconcileMatches(
                -1001, 100L shl 20, 500, -1001, 99, 500
            )
        )
        assertFalse(
            FastUploadProof.reconcileMatches(
                -1001, 99L shl 20, 501, -1001, 99, 500
            )
        )
    }

    @Test
    fun `guardian DONE pipe separator keeps endpoint colon`() {
        val done = FastUploadProof.parseDone(
            "DONE|99|2|149.154.167.51:443|268435456|30000|8|1"
        )
        assertEquals(99L, done?.rawMessageId)
        assertEquals("149.154.167.51:443", done?.mediaEndpoint)
        assertEquals(268435456L, done?.ackedBytes)
        assertEquals(8, done?.lanes)
        assertEquals(1, done?.floodWaits)
        assertNull(FastUploadProof.parseDone("DONE:99:2:1.2.3.4:443:1:1:8:1"))
        assertNull(FastUploadProof.parseDone("DONE|99|2"))
        assertNull(FastUploadProof.parseDone("ERROR:X"))
    }

    @Test
    fun `vc286 DONE carries window endpoints and lane stats`() {
        val done = FastUploadProof.parseDone(
            "DONE|99|2|149.154.167.51:443|134217728|24000|4|0|4|2|" +
                "lane0:ep=149.154.167.51:443:connMs=120:ack=64:" +
                "p50=180:p95=420:rec=0:flood=0"
        )
        assertEquals(4, done?.lanes)
        assertEquals(4, done?.windowPerConnection)
        assertEquals(2, done?.endpointCount)
        assertTrue(done?.laneStats?.contains("ack=64") == true)
        // Actual live lanes are never sanitized to the request.
        assertEquals(
            "Fast upload \u00b7 3 lanes \u00b7 12 in flight",
            FastUploadProof.routeLabel(
                FastUploadProof.routeFastLive(3, 4)
            )
        )
        assertEquals(
            "Fast upload \u00b7 4 lanes \u00b7 16 in flight",
            FastUploadProof.routeLabel(
                FastUploadProof.routeFastLive(4, 4)
            )
        )
        // Guardian D2: in-flight capped by parts remaining, and
        // routes persisted before the cap still parse.
        assertEquals(
            "Fast upload \u00b7 2 lanes \u00b7 2 in flight",
            FastUploadProof.routeLabel(
                FastUploadProof.routeFastLive(2, 4, 2)
            )
        )
        assertEquals(
            "Fast upload \u00b7 1 lanes \u00b7 1 in flight",
            FastUploadProof.routeLabel(
                FastUploadProof.routeFastLive(1, 4, 1)
            )
        )
        assertEquals(
            "Fast upload \u00b7 4 lanes \u00b7 16 in flight",
            FastUploadProof.routeLabel("FAST:4w4")
        )
    }

    @Test
    fun `vc288 DONE and marker name endpoint kind`() {
        val done = FastUploadProof.parseDone(
            "DONE|99|5|91.108.56.100:443|134217728|24000|4|0|4|2|" +
                "lane0:ack=64|main"
        )
        assertEquals("main", done?.endpointKind)
        assertEquals(2, done?.endpointCount)
        assertEquals(
            "Fast upload \u00b7 4 lanes \u00b7 16 in flight " +
                "\u00b7 main server",
            FastUploadProof.routeLabel(
                FastUploadProof.routeFastLive(4, 4, 16, "main")
            )
        )
        assertEquals(
            "Fast upload \u00b7 4 lanes \u00b7 16 in flight " +
                "\u00b7 media server",
            FastUploadProof.routeLabel(
                FastUploadProof.routeFastLive(4, 4, 16, "media")
            )
        )
        // Unknown kind never renders; old routes unchanged.
        assertEquals(
            "FAST:4w4i16",
            FastUploadProof.routeFastLive(4, 4, 16, "bogus")
        )
    }

    @Test
    fun `vc289 endpoint decline carries diagnostic counts`() {
        val route = FastUploadProof.fallbackRouteCode(
            "ERROR:NO_UPLOAD_ENDPOINT:diag=" +
                "home5.this2.total40.homeopts0.thisopts8.main0." +
                "media0.tcpo1.cdn0.secret0.badport0.host0.sess0." +
                "auththis0"
        )
        assertTrue(route.startsWith("native-no-upload-endpoint["))
        val label = FastUploadProof.routeLabel(
            FastUploadProof.routeNormal(route)
        )
        assertEquals(
            "Normal upload \u2014 no fast upload server was " +
                "offered for this account (vc289 home DC 5, " +
                "server DC 2, main 0 media 0 of 40 servers, " +
                "session 0)",
            label
        )
        assertEquals(
            "Fast upload \u00b7 4 lanes \u00b7 16 in flight " +
                "\u00b7 session server",
            FastUploadProof.routeLabel(
                FastUploadProof.routeFastLive(4, 4, 16, "session")
            )
        )
    }

    @Test
    fun `vc290 pacing cap and waiting marker`() {
        assertEquals(8, FastUploadProof.cappedLanes(8, false))
        assertEquals(8, FastUploadProof.cappedLanes(8, true))
        assertEquals(2, FastUploadProof.cappedLanes(2, false))
        assertEquals(4, FastUploadProof.cappedLanes(4, false))
        assertEquals(
            "Fast upload \u00b7 4 lanes \u00b7 16 in flight " +
                "\u00b7 main server \u00b7 capped from 8 " +
                "(free account)",
            FastUploadProof.routeLabel(
                FastUploadProof.routeFastLive(
                    4, 4, 16, "main", cappedFrom = 8
                )
            )
        )
        assertEquals(
            "Fast upload \u00b7 4 lanes \u00b7 16 in flight " +
                "\u00b7 main server \u00b7 capped from 8 " +
                "(free account) \u00b7 1 lane waiting",
            FastUploadProof.routeLabel(
                FastUploadProof.routeFastLive(
                    4, 4, 16, "main", cappedFrom = 8,
                    waitingLanes = 1
                )
            )
        )
        // Premium 8 lanes: window 2, still 16 in flight, no cap note.
        assertEquals(
            "Fast upload \u00b7 8 lanes \u00b7 16 in flight " +
                "\u00b7 main server",
            FastUploadProof.routeLabel(
                FastUploadProof.routeFastLive(
                    8, 2, 16, "main", cappedFrom = 8
                )
            )
        )
    }

    @Test
    fun `vc291 temp key marker and decline`() {
        assertEquals(
            // vc292: temp key first, truncation-proof.
            "Fast upload \u00b7 temp key \u00b7 4 lanes " +
                "\u00b7 16 in flight \u00b7 main server " +
                "\u00b7 capped from 8 (free account)",
            FastUploadProof.routeLabel(
                FastUploadProof.routeFastLive(
                    4, 4, 16, "main-temp", cappedFrom = 8
                )
            )
        )
        assertEquals(
            "Normal upload \u2014 fast lane could not set up " +
                "its temp key (vc291)",
            FastUploadProof.routeLabel(
                FastUploadProof.routeNormal("native-temp-key-bind")
            )
        )
    }

    @Test
    fun `vc293 flood token first on every composed surface`() {
        // vc292 video: island/row prepended the long plain
        // wait phrase, truncation hid the exact token. The
        // marker now leads with it and composition drops the
        // redundant phrase during flood.
        val premium = FastUploadProof.routeLabel(
            FastUploadProof.routeFastLive(
                4, 4, 16, "main-temp", cappedFrom = 8,
                waitingLanes = 4, floodSeconds = 15,
                floodPremium = true, apiClass = "own"
            )
        )!!
        assertEquals(
            "FLOOD_PREMIUM_WAIT_15 \u00b7 own api id " +
                "\u00b7 Fast upload \u00b7 temp key " +
                "\u00b7 4 lanes \u00b7 16 in flight " +
                "\u00b7 main server " +
                "\u00b7 capped from 8 (free account) " +
                "\u00b7 4 lanes waiting",
            premium
        )
        // Island composition (stage phrase + marker).
        val island = FastUploadProof.composeStageRoute(
            "Telegram asked us to wait \u2014 then this file sends",
            premium
        )!!
        assertTrue(island.startsWith("FLOOD_PREMIUM_WAIT_15"))
        assertTrue("own api id" in island.take(40))
        // Row composition (wait base + marker).
        val row = FastUploadProof.composeStageRoute(
            "Waiting \u2014 Telegram asked us to wait", premium
        )!!
        assertTrue(row.startsWith("FLOOD_PREMIUM_WAIT_15"))
        // Plain flood + sample class, token first.
        val plain = FastUploadProof.routeLabel(
            FastUploadProof.routeFastLive(
                4, 4, 16, "main-temp",
                floodSeconds = 15, floodPremium = false,
                apiClass = "sample"
            )
        )!!
        assertTrue(plain.startsWith("FLOOD_WAIT_15"))
        assertTrue("FLOOD_PREMIUM" !in plain)
        assertTrue("sample api id" in plain.take(40))
        // Non-flood: stage then marker, api class explicit.
        val moving = FastUploadProof.routeLabel(
            FastUploadProof.routeFastLive(
                4, 4, 16, "main-temp", apiClass = "own"
            )
        )!!
        assertEquals(
            "Fast upload \u00b7 temp key \u00b7 own api id " +
                "\u00b7 4 lanes \u00b7 16 in flight " +
                "\u00b7 main server",
            moving
        )
        assertEquals(
            "Preparing \u00b7 $moving",
            FastUploadProof.composeStageRoute("Preparing", moving)
        )
        assertEquals(
            moving,
            FastUploadProof.composeStageRoute(null, moving)
        )
        assertEquals(
            "Preparing",
            FastUploadProof.composeStageRoute("Preparing", null)
        )
        // Unknown api class stays silent, never guessed.
        val unknown = FastUploadProof.routeLabel(
            FastUploadProof.routeFastLive(4, 4, 16, "main-temp")
        )!!
        assertTrue("api id" !in unknown)
        assertTrue(FastUploadProof.apiIdIsSample(17349))
        assertTrue(!FastUploadProof.apiIdIsSample(1234567))
    }

    @Test
    fun `vc293 flood label sequence partial then resume`() {
        // Checker D1xD2 sequence: partial flood, other-lane
        // ack must keep token; resume to zero clears it.
        val state = FastUploadProof.FloodLabelState()
        assertTrue(state.onWait(15, false, 1))
        assertTrue(state.active)
        assertTrue(state.onAck())
        assertTrue(state.active)
        assertEquals(15L, state.seconds)
        assertEquals(1, state.waiting)
        // One lane resumes, another still waits: token kept.
        assertTrue(state.onWait(15, true, 2))
        assertTrue(state.onWait(0, false, 1))
        assertTrue(state.active)
        assertEquals(15L, state.seconds)
        assertTrue(state.premium)
        // Last lane resumes: label clears, row speed returns.
        assertTrue(!state.onWait(0, false, 0))
        assertTrue(!state.active)
        assertEquals(0L, state.seconds)
    }

    @Test
    fun `guardian fresh random id on identity mismatch`() {
        val stored = FastUploadProof.ResumeIdentity(
            sizeBytes = 100, mtimeMs = 5, fileName = "a.bin",
            chatId = -1001, randomId = 42
        )
        // Same file, staging mtime drifted: reuse random_id.
        assertEquals(
            42L,
            FastUploadProof.chooseIdentity(
                stored, 100, 999, "a.bin", -1001, freshRandomId = 77
            ).randomId
        )
        // Different file: fresh random_id, never the stored one.
        assertEquals(
            77L,
            FastUploadProof.chooseIdentity(
                stored, 101, 5, "a.bin", -1001, freshRandomId = 77
            ).randomId
        )
        assertEquals(
            77L,
            FastUploadProof.chooseIdentity(
                null, 100, 5, "a.bin", -1001, freshRandomId = 77
            ).randomId
        )
    }

    @Test
    fun `guardian mismatch outranks disabled and proxy`() {
        assertEquals(
            FastUploadProof.BlockReason.ACCOUNT_MISMATCH,
            FastUploadProof.blockReason(
                enabled = false, proxyEnabled = true, hasSession = true,
                boundUserId = 7L, currentUserId = 8L, nativeAvailable = true
            )
        )
        assertEquals(
            FastUploadProof.BlockReason.DISABLED,
            FastUploadProof.blockReason(
                enabled = false, proxyEnabled = true, hasSession = true,
                boundUserId = 7L, currentUserId = 7L, nativeAvailable = true
            )
        )
    }

    @Test
    fun `guardian qr success must equal current account`() {
        assertTrue(FastUploadProof.qrSuccessMatches(7L, 7L))
        assertFalse(FastUploadProof.qrSuccessMatches(0L, 7L))
        assertFalse(FastUploadProof.qrSuccessMatches(null, 7L))
        assertFalse(FastUploadProof.qrSuccessMatches(8L, 7L))
    }

    @Test
    fun `watcher2 transient unknown never mismatch, corrupt binding re-enables`() {
        // HIGH3: GetMe transient null is ACCOUNT_UNKNOWN, not a
        // mismatch that wipes the session.
        assertEquals(
            FastUploadProof.BlockReason.ACCOUNT_UNKNOWN,
            FastUploadProof.blockReason(
                enabled = true, proxyEnabled = false, hasSession = true,
                boundUserId = 7L, currentUserId = null, nativeAvailable = true
            )
        )
        // HIGH2: corrupt binding routes to ensureEnabled repair.
        assertEquals(
            FastUploadProof.BlockReason.NO_SESSION,
            FastUploadProof.blockReason(
                enabled = true, proxyEnabled = false, hasSession = true,
                boundUserId = null, currentUserId = 7L, nativeAvailable = true
            )
        )
    }

    @Test
    fun `watcher2 split parts named by manifest caption`() {
        // HIGH4: plain split part pc>1; whole-file manifest omits pc.
        assertTrue(FastUploadProof.isSplitPart(
            "td1:{\"v\":2,\"pc\":8,\"pi\":0}", "movie.mkv.001"))
        assertFalse(FastUploadProof.isSplitPart(
            "td1:{\"v\":1,\"n\":\"movie.mkv\"}", "movie.mkv"))
        assertFalse(FastUploadProof.isSplitPart(
            "td1:{\"pc\":1}", "movie.mkv"))
        // Encrypted split part: opaque caption + .NNN name.
        assertTrue(FastUploadProof.isSplitPart("tde1:abc", "id.003"))
        assertFalse(FastUploadProof.isSplitPart("tde1:abc", "id.tde"))
        // No manifest caption: a real file named *.001 is whole.
        assertFalse(FastUploadProof.isSplitPart("", "archive.001"))
    }
}


class UploadEvidenceVc283Test {

    @Test
    fun `per-transfer attribution and per-part records`() {
        val recorder = UploadEvidenceRecorder()
        recorder.begin("a", 0)
        recorder.begin("b", 0)
        recorder.recordProgress("a", 1_000_000, 1_000)
        recorder.recordProgress("b", 10_000, 1_000)
        recorder.recordProgress("a", 2_000_000, 2_000)
        recorder.recordPart("a", 0, 4, 2_000)
        recorder.recordPart("a", 1, 4, 2_100)

        val a = recorder.snapshotFor("a")
        val b = recorder.snapshotFor("b")
        assertEquals(2, a.partsDone)
        assertEquals(4, a.partsTotal)
        assertEquals(1, a.lastPartIndex)
        assertEquals(0, b.partsDone)
        assertTrue(a.movedBytes > b.movedBytes)
        assertTrue(a.summaryLine(3_000).contains("partsDone=2"))

        recorder.forget("a")
        assertFalse(recorder.hasTrack("a"))
        assertTrue(recorder.hasTrack("b"))
    }

    @Test
    fun `gap counted on the stalled transfer only`() {
        val recorder = UploadEvidenceRecorder()
        recorder.begin("a", 0)
        recorder.begin("b", 0)
        recorder.recordProgress("a", 100, 100)
        recorder.recordProgress("b", 100, 100)
        // a stalls 10s, b keeps moving every 2s.
        recorder.recordProgress("b", 200, 2_100)
        recorder.recordProgress("b", 300, 4_100)
        recorder.recordProgress("b", 400, 6_100)
        recorder.recordProgress("b", 500, 8_100)
        val gap = recorder.recordProgress("a", 200, 10_100)
        assertTrue(gap != null && gap.gapMs > 3_000)
        assertEquals(1, recorder.snapshotFor("a").gaps)
        assertEquals(0, recorder.snapshotFor("b").gaps)
    }

    // vc284: engagement must be visible, never silent.
    @Test
    fun `route label names fast lanes and normal reason`() {
        assertEquals(
            "Fast upload \u00b7 8 lanes",
            FastUploadProof.routeLabel(FastUploadProof.routeFast(8))
        )
        assertEquals(
            "Normal upload \u2014 proxy is on",
            FastUploadProof.routeLabel(FastUploadProof.routeNormal("proxy"))
        )
        assertEquals(
            "Normal upload \u2014 encryption is on",
            FastUploadProof.routeLabel(
                FastUploadProof.routeNormal("encryption")
            )
        )
        assertTrue(
            FastUploadProof.routeLabel(FastUploadProof.ROUTE_ENABLING)!!
                .contains("setting up")
        )
        assertNull(FastUploadProof.routeLabel(null))
        // Every audit fallback code gets plain words, never raw code.
        for (code in listOf(
            "small", "split-part", "already-split", "fast-off",
            "disabled", "proxy_on", "native_missing", "no_session",
            "account_unknown", "account-mismatch", "session-unready",
            "enable-failed", "needs-password", "qr-failed",
            "too-large", "no-file"
        )) {
            val label = FastUploadProof.routeLabel(
                FastUploadProof.routeNormal(code)
            )!!
            assertTrue("$code -> $label", label.startsWith("Normal upload"))
            assertFalse("$code leaked raw", label.contains(code))
        }
    }

    // vc287: native ERROR codes keep their name in the marker.
    @Test
    fun `native fallback keeps its specific reason`() {
        assertEquals(
            "native-channel-not-found",
            FastUploadProof.fallbackRouteCode(
                "ERROR:CHANNEL_NOT_FOUND"
            )
        )
        assertEquals(
            "native-lane-init",
            FastUploadProof.fallbackRouteCode(
                "ERROR:LANE_INIT:AUTH_KEY_UNREGISTERED"
            )
        )
        assertEquals(
            "native-part",
            FastUploadProof.fallbackRouteCode(
                "ERROR:PART_12:FLOOD_WAIT_30"
            )
        )
        assertEquals(
            "proxy-on",
            FastUploadProof.fallbackRouteCode("proxy-on")
        )
        assertEquals(
            "enable-failed",
            FastUploadProof.fallbackRouteCode("")
        )
        for (outcome in listOf(
            "ERROR:CHANNEL_NOT_FOUND",
            "ERROR:NO_UPLOAD_ENDPOINT",
            "ERROR:NO_AUTH_KEY",
            "ERROR:LANE_CONNECT:io",
            "ERROR:GET_DIALOGS:FLOOD_WAIT_5",
            "ERROR:PART_TIMEOUT"
        )) {
            val label = FastUploadProof.routeLabel(
                FastUploadProof.routeNormal(
                    FastUploadProof.fallbackRouteCode(outcome)
                )
            )!!
            assertTrue("$outcome -> $label", label.startsWith("Normal upload"))
            assertFalse(
                "$outcome generic",
                label.contains("fast lane did not run")
            )
        }
    }

    @Test
    fun `split decision names its blocker`() {
        assertEquals(
            "already-split",
            FastUploadProof.splitNormalReason(
                alreadySplit = true, encrypt = false,
                proxyEnabled = false, fastEnabled = true,
                overAccountLimit = false
            )
        )
        assertEquals(
            "encryption",
            FastUploadProof.splitNormalReason(
                alreadySplit = false, encrypt = true,
                proxyEnabled = false, fastEnabled = true,
                overAccountLimit = false
            )
        )
        assertEquals(
            "proxy",
            FastUploadProof.splitNormalReason(
                alreadySplit = false, encrypt = false,
                proxyEnabled = true, fastEnabled = true,
                overAccountLimit = false
            )
        )
        assertEquals(
            "fast-off",
            FastUploadProof.splitNormalReason(
                alreadySplit = false, encrypt = false,
                proxyEnabled = false, fastEnabled = false,
                overAccountLimit = false
            )
        )
    }

    @Test
    fun `qr machine retries confirm and reconfirms rotation`() {
        val machine = FastUploadProof.QrEnableMachine(maxConfirmAttempts = 3)
        // First token: confirm. Same token again: wait, no re-confirm.
        assertEquals(
            FastUploadProof.QrAction.CONFIRM, machine.onToken("aaa")
        )
        assertEquals(
            FastUploadProof.QrAction.WAIT,
            machine.onConfirmResult(accepted = true)
        )
        assertEquals(
            FastUploadProof.QrAction.WAIT, machine.onToken("aaa")
        )
        // Rotated token after a successful confirm: confirm the new one.
        assertEquals(
            FastUploadProof.QrAction.CONFIRM, machine.onToken("bbb")
        )
        // One false (Reconnecting) never wipes: fresh token retry.
        assertEquals(
            FastUploadProof.QrAction.RETRY_FRESH,
            machine.onConfirmResult(accepted = false)
        )
        assertEquals(
            FastUploadProof.QrAction.CONFIRM, machine.onToken("ccc")
        )
        assertEquals(
            FastUploadProof.QrAction.RETRY_FRESH,
            machine.onConfirmResult(accepted = false)
        )
        assertEquals(
            FastUploadProof.QrAction.CONFIRM, machine.onToken("ddd")
        )
        // Attempts exhausted: only now give up.
        assertEquals(
            FastUploadProof.QrAction.GIVE_UP,
            machine.onConfirmResult(accepted = false)
        )
        assertTrue(
            FastUploadProof.isPasswordNeeded(
                "ERROR:SESSION_PASSWORD_NEEDED"
            )
        )
        assertFalse(FastUploadProof.isPasswordNeeded("TOKEN:abc"))
    }
}
