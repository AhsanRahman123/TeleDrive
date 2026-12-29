package com.drdisagree.teledrive.core.transfer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc278 RED (Note 83): vc277 upload still ~1.2 MB/s average
 * with no-movement bursts (status bar 6.2/6.0 MB/s, zero
 * between) under a banner blaming Telegram/Premium that
 * Pranto could not check. The signal trigger was real, but
 * the wording outran it and the gap diagnostics were
 * verbose-gated out of his exported log.
 *
 * These lock the evidence chain: signals counted/timed with
 * the read-only speedup option, gaps measured between byte
 * increases (same-byte repeats cannot hide a stall), peak
 * burst rate kept beside the average, and banner/waiting
 * wording that claims only what was recorded.
 */
class Vc278UploadEvidenceTest {

    @Test
    fun burstThenFrozenRecordsGapPeakAndAverage() {
        val recorder = UploadEvidenceRecorder()
        // Burst: 18 MB in 3 s (6 MB/s class, his status bar).
        assertNull(recorder.recordProgress("t1", 0L, 0L))
        assertNull(recorder.recordProgress("t1", 6_000_000L, 1_000L))
        assertNull(recorder.recordProgress("t1", 12_000_000L, 2_000L))
        assertNull(recorder.recordProgress("t1", 18_000_000L, 3_000L))
        // Frozen: same-byte repeats must not reset the clock.
        assertNull(recorder.recordProgress("t1", 18_000_000L, 8_000L))
        assertNull(recorder.recordProgress("t1", 18_000_000L, 14_000L))
        // Movement resumes 15 s after the last increase.
        val gap = recorder.recordProgress("t1", 19_000_000L, 18_000L)
        assertNotNull(gap)
        assertEquals(15_000L, gap!!.gapMs)
        assertNull(
            "no signal recorded, so no Telegram age to claim",
            gap.lastUploadSignalAgeMs
        )
        val snap = recorder.snapshot()
        assertEquals(1, snap.gaps)
        assertEquals(1, snap.gapHistogram["10-20s"])
        assertEquals(15_000L, snap.longestGapMs)
        assertEquals(6_000_000L, snap.peakBytesPerSecond)
        // 19 MB over 18 s: the ~1 MB/s average beside the peak.
        assertTrue(snap.averageBytesPerSecond in 1_000_000L..1_100_000L)
        assertTrue(snap.summaryLine(18_000L).contains("uploadSignals=0"))
        assertTrue(
            snap.summaryLine(18_000L)
                .contains("lastUploadSignalAgeMs=never")
        )
        assertTrue(
            snap.summaryLine(18_000L)
                .contains("partSizeDcSessions=not-exposed-by-tdlib")
        )
    }

    @Test
    fun signalCountSpeedupAndGapCorrelation() {
        val recorder = UploadEvidenceRecorder()
        assertEquals(1, recorder.recordSignal(isUpload = true, atMs = 1_000L))
        assertEquals(2, recorder.recordSignal(isUpload = true, atMs = 20_000L))
        assertEquals(1, recorder.recordSignal(isUpload = false, atMs = 21_000L))
        recorder.recordSpeedup(isUpload = true, speedup = 4L)
        recorder.recordNetworkDeclaration(atMs = 22_000L)
        recorder.recordProgress("t1", 0L, 0L)
        recorder.recordProgress("t1", 1_000_000L, 1_000L)
        val gap = recorder.recordProgress("t1", 2_000_000L, 25_000L)
        assertNotNull(gap)
        // Gap ended 5 s after the newest upload signal.
        assertEquals(5_000L, gap!!.lastUploadSignalAgeMs)
        assertEquals(1, gap.networkDeclarations)
        val snap = recorder.snapshot()
        assertEquals(2, snap.uploadSignals)
        assertEquals(1, snap.downloadSignals)
        assertEquals(4L, snap.premiumUploadSpeedup)
        assertNull(snap.premiumDownloadSpeedup)
        val line = snap.summaryLine(30_000L)
        assertTrue(line.contains("premiumUploadSpeedup=4"))
        assertTrue(line.contains("premiumDownloadSpeedup=unknown"))
        assertTrue(line.contains("networkDeclarations=1"))
    }

    @Test
    fun bannerClaimsOnlyTheRecordedSignal() {
        val text = speedLimitBannerText(
            isUpload = true,
            receivedAtMs = 10_000L,
            signalCount = 3,
            premiumSpeedup = 4L,
            nowMs = 25_000L
        )
        assertTrue(text.contains("15s ago"))
        assertTrue(text.contains("3 signals this session"))
        assertTrue(text.contains("about 4x faster"))
        // The vc277 absolutes are gone.
        assertFalse(text.contains("not by Pranto Drive"))
        assertFalse(text.contains("Premium lifts it"))
        assertFalse(text.contains("parts wait between sends"))
        // Unknown speedup is omitted, never invented.
        val unknown = speedLimitBannerText(
            isUpload = false,
            receivedAtMs = 10_000L,
            signalCount = 1,
            premiumSpeedup = null,
            nowMs = 11_000L
        )
        assertFalse(unknown.contains("faster"))
        assertTrue(unknown.contains("download speed-limit signal"))
    }

    @Test
    fun noMovementWithoutSignalBlamesNobody() {
        val text = noMovementText(noMovementMs = 12_000L, uploadSignalCount = 0)
        assertTrue(text.contains("No movement for 12s"))
        assertTrue(text.contains("not proven"))
        assertFalse(text.contains("Telegram is limiting"))
        val withSignal =
            noMovementText(noMovementMs = 12_000L, uploadSignalCount = 2)
        assertTrue(withSignal.contains("2 upload speed-limit signal"))
    }
}
