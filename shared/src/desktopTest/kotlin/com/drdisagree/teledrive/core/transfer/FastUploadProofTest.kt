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
        assertFalse(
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
}
