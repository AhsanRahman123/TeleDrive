package com.drdisagree.teledrive.core.archive

import com.drdisagree.teledrive.core.media.BufferedMediaByteSource
import com.drdisagree.teledrive.core.media.MediaByteSource
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** vc240 thumb slice: funnel counts, partial routing/budgets, pipeline gate, buffer, benchmark model. */
class Vc240ThumbPolicyTest {

    private val mib = 1024L * 1024L

    @Test
    fun `video over 8 MiB routes partial in every mode and never whole`() {
        assertEquals(
            ArchiveThumbRoute.WHOLE,
            ArchiveEntryThumbnailPolicy.routeByListing("a.mp4", 8 * mib, false)
        )
        assertEquals(
            ArchiveThumbRoute.PARTIAL_VIDEO,
            ArchiveEntryThumbnailPolicy.routeByListing("a.mp4", 8 * mib + 1, false)
        )
        assertEquals(
            ArchiveThumbRoute.PARTIAL_VIDEO,
            ArchiveEntryThumbnailPolicy.routeByListing("a.mkv", 40 * mib, false)
        )
        assertEquals(
            ArchiveThumbRoute.PARTIAL_VIDEO,
            ArchiveEntryThumbnailPolicy.routeByListing("a.mp4", 1500 * mib, false)
        )
        assertEquals(
            ArchiveThumbRoute.INELIGIBLE,
            ArchiveEntryThumbnailPolicy.routeByListing("a.mp4", 3L * 1024 * mib, false)
        )
        // 7z keeps whole-entry extraction (partial unsupported there).
        assertEquals(
            ArchiveThumbRoute.WHOLE,
            ArchiveEntryThumbnailPolicy.routeByListing("a.mp4", 40 * mib, false, sevenZ = true)
        )
        assertEquals(
            ArchiveThumbRoute.PARTIAL_AUDIO,
            ArchiveEntryThumbnailPolicy.routeByListing("a.opus", 4 * mib, false)
        )
        assertEquals(
            ArchiveThumbRoute.WHOLE,
            ArchiveEntryThumbnailPolicy.routeByListing("a.jpg", 2 * mib, false)
        )
        assertEquals(
            ArchiveThumbRoute.INELIGIBLE,
            ArchiveEntryThumbnailPolicy.routeByListing("a.txt", 2 * mib, false)
        )
    }

    @Test
    fun `budgets are head bounded for audio and partial posters`() {
        val p = ArchiveEntryThumbnailPolicy
        assertEquals(2 * mib, p.partialPosterBudgetBytes(deliberate = false, sizeBytes = 4 * mib, audio = true))
        assertEquals(8 * mib, p.partialPosterBudgetBytes(deliberate = true, sizeBytes = 4 * mib, audio = true))
        // Video 9..500 MiB: AUTO head 8 + tail 4 = 12; deliberate 32.
        assertEquals(12 * mib, p.partialPosterBudgetBytes(deliberate = false, sizeBytes = 40 * mib, audio = false))
        assertEquals(32 * mib, p.partialPosterBudgetBytes(deliberate = true, sizeBytes = 40 * mib, audio = false))
        // >500 MiB class keeps the proven ledgers.
        assertEquals(32 * mib, p.partialPosterBudgetBytes(deliberate = false, sizeBytes = 900 * mib, audio = false))
        assertEquals(128 * mib, p.partialPosterBudgetBytes(deliberate = true, sizeBytes = 900 * mib, audio = false))
        assertEquals(8 * mib to 4 * mib, p.posterWindowBytes(40 * mib))
        assertEquals(64 * mib to 32 * mib, p.posterWindowBytes(900 * mib))
    }

    @Test
    fun `auto eligibility excludes big videos but keeps partial class under ceiling`() {
        val p = ArchiveEntryThumbnailPolicy
        assertTrue(p.isAutoEligibleByListing("a.mp4", 40 * mib, false))
        assertFalse(p.isAutoEligibleByListing("a.mp4", 51 * mib, false))
        assertFalse(p.isAutoEligibleByListing("a.mp4", 900 * mib, false))
        assertTrue(p.isAutoEligibleByListing("a.opus", 900 * mib, false))
        assertTrue(p.isAutoEligibleByListing("a.jpg", 20 * mib, false))
        assertFalse(p.isAutoEligibleByListing("a.jpg", 21 * mib, false))
        assertFalse(p.isAutoEligibleByListing("a.txt", 1 * mib, false))
    }

    @Test
    fun `funnel counter settles each key exactly once and sums to total`() {
        val counter = ArchiveThumbRunCounter(
            total = 10, baseDone = 2, baseFailed = 1, baseSkipped = 0,
            targetKeys = (0 until 7).map { "k$it" }.toSet()
        )
        assertEquals(7, counter.left)
        assertTrue(counter.settle("k0", ArchiveThumbOutcome.DONE))
        assertFalse(counter.settle("k0", ArchiveThumbOutcome.DONE)) // double settle refused
        assertFalse(counter.settle("other", ArchiveThumbOutcome.DONE))
        assertTrue(counter.settle("k1", ArchiveThumbOutcome.FAILED))
        assertTrue(counter.settle("k2", ArchiveThumbOutcome.SKIPPED))
        assertEquals(3, counter.done)
        assertEquals(2, counter.failed)
        assertEquals(1, counter.skipped)
        assertEquals(4, counter.left)
        assertEquals(counter.total, counter.done + counter.failed + counter.skipped + counter.left)
        for (i in 3 until 7) counter.settle("k$i", ArchiveThumbOutcome.DONE)
        assertEquals(0, counter.left)
        assertTrue(counter.isComplete)
    }

    @Test
    fun `snapshot left and settled derive from funnel counts`() {
        val snap = ArchiveThumbJobSnapshot(
            archiveId = "a", done = 12, failed = 3, skipped = 1, total = 59,
            status = ArchiveThumbJobStatus.RUNNING
        )
        assertEquals(43, snap.left)
        assertEquals(16, snap.settled)
        assertEquals(43, snap.remaining)
        assertTrue(snap.countsSumToTotal)
    }

    @Test
    fun `skipped tags are the settled-without-fetch classes`() {
        assertTrue(archiveThumbFailureIsSkipped("INELIGIBLE"))
        assertTrue(archiveThumbFailureIsSkipped("INELIGIBLE:encrypted"))
        assertTrue(archiveThumbFailureIsSkipped("OVER_CAP"))
        assertTrue(archiveThumbFailureIsSkipped("PARTIAL_UNSUPPORTED"))
        assertFalse(archiveThumbFailureIsSkipped("NO_ART"))
        assertFalse(archiveThumbFailureIsSkipped("PARTIAL_BUDGET"))
        assertFalse(archiveThumbFailureIsSkipped("DECODE_NULL"))
    }

    @Test
    fun `stall threshold is strictly above the per-target deadline`() {
        assertTrue(ARCHIVE_THUMB_STALL_THRESHOLD_MS > 180_000L)
        val running = ArchiveThumbJobSnapshot(
            archiveId = "a", done = 0, total = 59,
            status = ArchiveThumbJobStatus.RUNNING, lastProgressAtMillis = 10_000L
        )
        assertFalse(archiveThumbStallDetected(running, 10_000L + 180_000L))
        assertTrue(
            archiveThumbStallDetected(running, 10_000L + ARCHIVE_THUMB_STALL_THRESHOLD_MS)
        )
    }

    @Test
    fun `rate is measured wire over elapsed and zero before a second`() {
        assertEquals(0L, archiveThumbRateBytesPerSecond(3 * mib, 500L))
        assertEquals(3 * mib, archiveThumbRateBytesPerSecond(6 * mib, 2_000L))
        assertEquals(0L, archiveThumbRateBytesPerSecond(0L, 10_000L))
    }

    @Test
    fun `priority gate lets a lazy waiter preempt queued batch work`() = runBlocking {
        val gate = PriorityPermitGate(permits = 1)
        val holder = gate.acquireTicket(priority = 0)
        holder.await()
        val order = mutableListOf<String>()
        val batch = async {
            val t = gate.acquireTicket(priority = 0); t.await(); order += "batch"; t.release()
        }
        delay(50)
        val lazy = async {
            val t = gate.acquireTicket(priority = 1); t.await(); order += "lazy"; t.release()
        }
        delay(50)
        holder.release()
        batch.await(); lazy.await()
        assertEquals(listOf("lazy", "batch"), order)
    }

    @Test
    fun `priority gate boost moves a queued ticket ahead and decode permits overlap`() = runBlocking {
        val gate = PriorityPermitGate(permits = 2)
        val a = gate.acquireTicket(0); a.await()
        val b = gate.acquireTicket(0); b.await()
        var thirdRan = false
        val third = async {
            val t = gate.acquireTicket(0); t.await(); thirdRan = true; t.release()
        }
        delay(50)
        assertFalse(thirdRan)
        a.release()
        third.await()
        assertTrue(thirdRan)
        b.release()

        val single = PriorityPermitGate(permits = 1)
        val hold = single.acquireTicket(0); hold.await()
        val order = mutableListOf<String>()
        val first = async {
            val t = single.acquireTicket(0); t.await(); order += "first"; t.release()
        }
        delay(50)
        val boostedTicket = single.acquireTicket(0)
        val boosted = async { boostedTicket.await(); order += "boosted"; boostedTicket.release() }
        delay(50)
        boostedTicket.boost(1)
        hold.release()
        first.await(); boosted.await()
        assertEquals(listOf("boosted", "first"), order)
    }

    private class CountingSource(private val bytes: ByteArray) : MediaByteSource {
        var pulled = 0L
        override suspend fun size(): Long = bytes.size.toLong()
        override suspend fun read(position: Long, count: Int): ByteArray {
            if (position >= bytes.size) return ByteArray(0)
            val end = minOf(position + count, bytes.size.toLong()).toInt()
            pulled += (end - position)
            return bytes.copyOfRange(position.toInt(), end)
        }
        override fun close() = Unit
    }

    @Test
    fun `two chunk buffer serves head tail head hops without re-pulling`() = runBlocking {
        val bytes = ByteArray(8 * 1024 * 1024) { (it % 251).toByte() }
        val inner = CountingSource(bytes)
        val buffered = BufferedMediaByteSource(inner, chunkSize = 1024 * 1024, maxChunks = 2)
        // Retriever pattern: head chunk sequential, tail hop (container
        // index), head again (frame samples). Two retained chunks serve
        // the return hop without re-pulling the head.
        var logical = 0L
        for (pos in 0 until 1024 * 1024 step 256 * 1024) {
            logical += buffered.read(pos.toLong(), 256 * 1024).size
        }
        logical += buffered.read(7L * 1024 * 1024, 256 * 1024).size
        logical += buffered.read(0L, 256 * 1024).size
        logical += buffered.read(512L * 1024, 256 * 1024).size
        // Unique bytes touched: 1 MiB head chunk + 1 MiB tail chunk.
        assertEquals(2L * 1024 * 1024, inner.pulled)
        assertEquals(inner.pulled, buffered.totalPulledBytes)
        assertTrue("wire/logical overhead", inner.pulled <= logical * 115 / 100 + 1024 * 1024)
    }

    /**
     * Synthetic benchmark model (spec gates): wire and wall time are
     * COMPUTED from the fixture shapes at the field link rate, not
     * measured on a device. Baseline = vc239 whole-entry downloads;
     * new = partial budgets with typical retriever touch (head 2 MiB +
     * tail 1 MiB for stored video, audio head 1 MiB), capped by the
     * AUTO budgets. The wire assertion that matters on the real path
     * (no whole >8 MiB AUTO) is the route test above plus the store
     * wire test; this model only sizes the expected gain.
     */
    @Test
    fun `benchmark model MIX-257 wire and wall gates`() {
        val linkBytesPerSecond = 3.0 * mib
        data class Entry(val name: String, val size: Long)
        val mix = buildList {
            repeat(150) { add(Entry("img$it.jpg", 2 * mib)) }
            repeat(80) { add(Entry("vid$it.mp4", 25 * mib)) }
            repeat(27) { add(Entry("aud$it.opus", 4 * mib)) }
        }
        assertEquals(257, mix.size)
        fun baselineWire(e: Entry): Long = when {
            e.name.endsWith(".opus") -> minOf(e.size, 32 * mib)
            else -> e.size
        }
        fun newWire(e: Entry): Long {
            val route = ArchiveEntryThumbnailPolicy.routeByListing(e.name, e.size, false)
            return when (route) {
                ArchiveThumbRoute.PARTIAL_VIDEO ->
                    minOf(3 * mib, ArchiveEntryThumbnailPolicy.partialPosterBudgetBytes(false, e.size, false))
                ArchiveThumbRoute.PARTIAL_AUDIO ->
                    minOf(1 * mib, ArchiveEntryThumbnailPolicy.partialPosterBudgetBytes(false, e.size, true))
                else -> e.size
            }
        }
        // No whole-entry download over 8 MiB in AUTO.
        for (e in mix) {
            val route = ArchiveEntryThumbnailPolicy.routeByListing(e.name, e.size, false)
            assertFalse(
                "whole >8MiB AUTO: ${e.name}",
                route == ArchiveThumbRoute.WHOLE && e.size > 8 * mib &&
                    ArchiveEntryThumbnailPolicy.isVideoEntryName(e.name)
            )
        }
        val baseWire = mix.sumOf { baselineWire(it) }
        val wire = mix.sumOf { newWire(it) }
        val baseWall = baseWire / linkBytesPerSecond
        val wall = wire / linkBytesPerSecond
        println(
            "MIX-257 model: baseline wire=${baseWire / mib}MiB wall=${baseWall.toInt()}s " +
                "new wire=${wire / mib}MiB wall=${wall.toInt()}s " +
                "wireRatio=${wire.toDouble() / baseWire} speedup=${baseWall / wall}"
        )
        assertTrue("wire <=45% baseline", wire <= baseWire * 45 / 100)
        assertTrue("wall >=2.5x faster", baseWall / wall >= 2.5)
        // Worst case: every partial poster burns its full AUTO budget.
        val worstWire = mix.sumOf { e ->
            when (ArchiveEntryThumbnailPolicy.routeByListing(e.name, e.size, false)) {
                ArchiveThumbRoute.PARTIAL_VIDEO ->
                    ArchiveEntryThumbnailPolicy.partialPosterBudgetBytes(false, e.size, false)
                ArchiveThumbRoute.PARTIAL_AUDIO ->
                    ArchiveEntryThumbnailPolicy.partialPosterBudgetBytes(false, e.size, true)
                else -> e.size
            }
        }
        println("MIX-257 worst-case wire=${worstWire / mib}MiB ratio=${worstWire.toDouble() / baseWire}")
        assertTrue("worst wire still below baseline", worstWire < baseWire)
    }

    @Test
    fun `benchmark model NAVELLA-59 audio head settles inside budget`() {
        // Audio-heavy: 59 opus, half no-art. Each AUTO attempt is capped
        // at the 2 MiB head budget, so max pipe hold per target at
        // 3 MiB/s is under a second of transfer.
        val cap = ArchiveEntryThumbnailPolicy.partialPosterBudgetBytes(false, 4 * mib, true)
        assertEquals(2 * mib, cap)
        val maxHoldSeconds = cap.toDouble() / (3.0 * mib)
        assertTrue(maxHoldSeconds < 20.0)
    }
}
