package com.drdisagree.teledrive.core.archive

import com.drdisagree.teledrive.core.media.PosterWireBudget
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * vc191 (S12): the wire budget binding the fetch stack, end to end at the
 * layers that broke in the field (D-poster.md). The fake-source level:
 *
 * 1. A fake ranged source that models the REAL stack's wire behaviour —
 *    a one-slot buffered layer that pulls a full 512 KiB chunk per miss
 *    (the [BufferedMediaByteSource] shape) over a progressive download —
 *    driven through [ZipEntryRangeReader] with a retriever-style pattern
 *    (head, seek to the tail index, back to a head cluster, repeat: the
 *    index-at-end MKV walk). Logical bytes stay tiny; the WIRE budget must
 *    trip anyway, total wire must stay ≤ budget + one chunk, and the
 *    abort must fire. A second reader sharing the same budget (a retry)
 *    must be refused with ZERO additional wire bytes.
 *
 * The session-level companion (the real [ArchiveThumbnailSession]
 * charging the buffered source's actual pulled delta) is
 * PosterWireBudgetSessionTest.
 */
class PosterWireBudgetFetchTest {

    private companion object {
        const val CHUNK: Int = 512 * 1024
        const val BUDGET: Long = 2L * 1024 * 1024 // 2 MiB test budget
    }

    /**
     * A rangeRead with the field stack's wire shape: a read served from
     * the one retained chunk costs no wire; any other read pulls a full
     * chunk from "Telegram" (wire += max(count, CHUNK)) and evicts the
     * retained chunk. Charges go to [budget]; a refused charge throws
     * BUDGET before any bytes are served, exactly as the session's
     * wire-charged rangeRead does.
     */
    private class FakeWireSource(private val budget: PosterWireBudget) {
        private fun pattern(position: Long, count: Int): ByteArray =
            ByteArray(count) { (((position + it) * 31 + 7) % 251).toByte() }

        var wireBytes: Long = 0L
            private set
        private var chunkStart: Long = -1L
        private var chunkEnd: Long = -1L

        val rangeRead: suspend (Long, Int) -> ByteArray = { position, count ->
            if (budget.isExhausted) {
                throw PartialFetchException(
                    PartialFetchFailure.BUDGET, "wire budget already exhausted"
                )
            }
            val held = chunkStart >= 0 && position >= chunkStart && position < chunkEnd
            if (!held) {
                val pulled = maxOf(count, CHUNK)
                wireBytes += pulled
                chunkStart = position
                chunkEnd = position + pulled
                if (!budget.charge(pulled.toLong())) {
                    throw PartialFetchException(
                        PartialFetchFailure.BUDGET, "wire budget exhausted"
                    )
                }
            }
            pattern(position, count)
        }
    }

    private fun storedReader(
        entrySize: Long,
        budget: PosterWireBudget,
        source: FakeWireSource
    ): ZipEntryRangeReader = ZipEntryRangeReader(
        entrySizeBytes = entrySize,
        entryCompressedBytes = entrySize,
        method = ArchiveEntryThumbnailPolicy.METHOD_STORED,
        dataStart = 0L,
        fetchBudgetBytes = budget.budgetBytes,
        rangeRead = source.rangeRead,
        wireBudget = budget
    )

    @Test
    fun `seek-heavy retriever pattern trips the wire budget while logical bytes stay tiny`() =
        runBlocking {
            var aborts = 0
            val budget = PosterWireBudget(BUDGET) { aborts++ }
            val source = FakeWireSource(budget)
            // His file: one 1.3 GB MKV, STORED in the zip.
            val entrySize = 1_300_000_000L
            val reader = storedReader(entrySize, budget, source)
            val buffer = ByteArray(8192)

            // The index-at-end walk: head, tail cues, head cluster, tail
            // again... every hop evicts the one buffered chunk.
            val positions = listOf(
                0L,
                entrySize - 8192,
                4096L,
                entrySize - 1_000_000L,
                8192L,
                entrySize - 8192,
                2048L,
                entrySize - 500_000L
            )
            var tripped = false
            for (position in positions) {
                try {
                    reader.readAt(position, buffer, 0, buffer.size)
                } catch (expected: PartialFetchException) {
                    assertEquals(PartialFetchFailure.BUDGET, expected.failure)
                    tripped = true
                    break
                }
            }
            assertTrue("the wire budget never tripped", tripped)
            // The invariant: total wire ≤ budget + one chunk.
            assertTrue(
                "wire ${source.wireBytes} exceeded budget + one chunk",
                source.wireBytes <= BUDGET + CHUNK
            )
            // The divergence this slice fixes: logical bytes counted by
            // the reader are a few small reads — the old logical-only
            // budget would NOT have tripped here.
            assertTrue(
                "logical fetched ${reader.fetchedBytes} was not tiny",
                reader.fetchedBytes <= 64L * 1024
            )
            assertEquals("abort must fire exactly once", 1, aborts)
            assertTrue(budget.isExhausted)
        }

    @Test
    fun `a retry sharing the budget is refused with zero additional wire bytes`() = runBlocking {
        val budget = PosterWireBudget(BUDGET)
        val source = FakeWireSource(budget)
        val entrySize = 1_300_000_000L
        val buffer = ByteArray(8192)
        val first = storedReader(entrySize, budget, source)
        // Burn the budget with seek hops (each a fresh chunk pull).
        var spent = false
        for (hop in 0 until 16) {
            try {
                first.readAt(hop * 1_000_003L, buffer, 0, buffer.size)
            } catch (expected: PartialFetchException) {
                assertEquals(PartialFetchFailure.BUDGET, expected.failure)
                spent = true
                break
            }
        }
        assertTrue("first attempt never exhausted the budget", spent)
        val wireAfterFirstAttempt = source.wireBytes

        // The retry: a BRAND-NEW reader (fresh logical counter) over the
        // SAME per-poster wire budget — the store's ledger semantics.
        budget.beginAttempt()
        val retry = storedReader(entrySize, budget, source)
        try {
            retry.readAt(0, buffer, 0, buffer.size)
            fail("retry read was not refused by the shared wire budget")
        } catch (expected: PartialFetchException) {
            assertEquals(PartialFetchFailure.BUDGET, expected.failure)
        }
        assertEquals(
            "retry spent wire bytes on an exhausted budget",
            wireAfterFirstAttempt, source.wireBytes
        )
    }

    // ---- vc200: the deliberate ledger rescues a poisoned poster ----

    @Test
    fun `deliberate budget completes the index-at-end grab after the automatic budget is exhausted`() =
        runBlocking {
            val entrySize = 1_300_000_000L // his 1.3 GB zip entry
            val buffer = ByteArray(8192)

            // Phase 1 (the field failure, reproduced): automatic/lazy
            // attempts share ONE 32 MiB ledger; seek hops — each evicting
            // the one buffered chunk and re-pulling 512 KiB of wire — burn
            // it without the frame ever being found.
            val autoBudget = PosterWireBudget(
                ArchiveEntryThumbnailPolicy.partialPosterBudgetBytes(deliberate = false)
            )
            val autoSource = FakeWireSource(autoBudget)
            val autoReader = storedReader(entrySize, autoBudget, autoSource)
            var autoTripped = false
            for (hop in 0 until 200) {
                try {
                    autoReader.readAt(hop * 1_000_003L, buffer, 0, buffer.size)
                } catch (expected: PartialFetchException) {
                    assertEquals(PartialFetchFailure.BUDGET, expected.failure)
                    autoTripped = true
                    break
                }
            }
            assertTrue("automatic budget never tripped", autoTripped)
            assertTrue(autoBudget.isExhausted)
            // And an automatic retry is refused with zero new wire bytes —
            // the pre-vc200 fate the deliberate tap inherited.
            val wireAfterAuto = autoSource.wireBytes
            autoBudget.beginAttempt()
            try {
                storedReader(entrySize, autoBudget, autoSource)
                    .readAt(0, buffer, 0, buffer.size)
                fail("automatic retry was not refused by the exhausted shared budget")
            } catch (expected: PartialFetchException) {
                assertEquals(PartialFetchFailure.BUDGET, expected.failure)
            }
            assertEquals(wireAfterAuto, autoSource.wireBytes)

            // Phase 2 (the fix): the deliberate Generate action draws its
            // OWN ledger at the deliberate cap — untouched by phase 1 —
            // and the same index-at-end retriever walk (head, tail index,
            // head cluster, tail sample) now completes inside it.
            val deliberateBudget = PosterWireBudget(
                ArchiveEntryThumbnailPolicy.partialPosterBudgetBytes(deliberate = true)
            )
            val deliberateSource = FakeWireSource(deliberateBudget)
            val deliberateReader = storedReader(entrySize, deliberateBudget, deliberateSource)
            val positions = listOf(
                0L,
                entrySize - 8192,
                4096L,
                entrySize - 1_000_000L,
                8192L,
                entrySize - 8192,
                2048L,
                entrySize - 500_000L
            )
            for (position in positions) {
                val read = deliberateReader.readAt(position, buffer, 0, buffer.size)
                assertEquals("read at $position served no bytes", buffer.size, read)
            }
            assertFalse(deliberateBudget.isExhausted)
            assertTrue(
                "deliberate wire ${deliberateSource.wireBytes} exceeded its budget",
                deliberateSource.wireBytes <=
                    ArchiveEntryThumbnailPolicy.DELIBERATE_PARTIAL_POSTER_FETCH_BUDGET_BYTES
            )
            // Never the whole file: the deliberate grab spent a small
            // fraction of the 1.3 GB entry.
            assertTrue(
                "deliberate grab pulled ${deliberateSource.wireBytes} of $entrySize bytes",
                deliberateSource.wireBytes < entrySize / 100
            )
        }
}
