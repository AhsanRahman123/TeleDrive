package com.drdisagree.teledrive.core.archive

import java.io.ByteArrayOutputStream
import java.util.zip.Deflater
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * vc189 (Note 35 extension): the partial-fetch range reader. The headline
 * evidence is the first test: a synthetic 1 GiB STORED entry served through
 * a procedural (counting) archive source — a retriever-style access pattern
 * (tail index, head, one frame range) must cost a few MiB of fetched bytes,
 * never the entry. DEFLATE reads run through a forward inflate cursor with
 * a retained window; the budget is a hard ceiling on issued reads.
 * PLANTED FAILURE: constructing any reader here with a zero budget makes
 * its first read throw BUDGET — the budget test pins exactly that.
 */
class ZipEntryRangeReaderTest {

    /** Deterministic archive byte at [position] — no backing array, any size is free. */
    private fun patternByte(position: Long): Byte = ((position * 31 + 7) % 251).toByte()

    private fun pattern(position: Long, count: Int): ByteArray =
        ByteArray(count) { patternByte(position + it) }

    private fun storedReader(
        entrySize: Long,
        dataStart: Long = 1_000L,
        budget: Long = ArchiveEntryThumbnailPolicy.PARTIAL_POSTER_FETCH_BUDGET_BYTES
    ): ZipEntryRangeReader = ZipEntryRangeReader(
        entrySizeBytes = entrySize,
        entryCompressedBytes = entrySize,
        method = ArchiveEntryThumbnailPolicy.METHOD_STORED,
        dataStart = dataStart,
        fetchBudgetBytes = budget,
        rangeRead = { position, count -> pattern(position, count) }
    )

    @Test
    fun `stored one-gibibyte entry serves a retriever pattern for a few mebibytes`() = runBlocking {
        val entrySize = 1024L * 1024 * 1024 // 1 GiB
        val dataStart = 1_000L
        val reader = storedReader(entrySize, dataStart)
        val buffer = ByteArray(4 * 1024 * 1024)

        // The retriever's pattern for a tail-moov MP4: read the tail index,
        // then the head, then the first frame's sample range near the start.
        val tailPos = entrySize - 4L * 1024 * 1024
        assertEquals(buffer.size, reader.readAt(tailPos, buffer, 0, buffer.size))
        assertArrayEquals(pattern(dataStart + tailPos, buffer.size), buffer)

        assertEquals(8192, reader.readAt(0, buffer, 0, 8192))
        assertArrayEquals(pattern(dataStart, 8192), buffer.copyOf(8192))

        val framePos = 1024L * 1024
        assertEquals(2 * 1024 * 1024, reader.readAt(framePos, buffer, 0, 2 * 1024 * 1024))
        assertArrayEquals(
            pattern(dataStart + framePos, 2 * 1024 * 1024),
            buffer.copyOf(2 * 1024 * 1024)
        )

        // The whole point: ~6 MiB fetched for a 1 GiB entry.
        assertTrue(
            "fetched ${reader.fetchedBytes} bytes for a 1 GiB entry",
            reader.fetchedBytes <= 7L * 1024 * 1024
        )
        assertEquals(entrySize, reader.sizeBytes)
    }

    @Test
    fun `stored reads clamp at the entry end and report eof`() = runBlocking {
        val reader = storedReader(entrySize = 100)
        val buffer = ByteArray(64)
        assertEquals(10, reader.readAt(90, buffer, 0, 64))
        assertArrayEquals(pattern(1_000 + 90, 10), buffer.copyOf(10))
        assertEquals(-1, reader.readAt(100, buffer, 0, 64))
        assertEquals(-1, reader.readAt(10_000, buffer, 0, 64))
        assertEquals(0, reader.readAt(0, buffer, 0, 0))
    }

    @Test
    fun `budget is a hard ceiling refused before the read is issued`() = runBlocking {
        // PLANTED FAILURE shape: a zero budget must refuse the very first read.
        val broke = storedReader(entrySize = 1_000_000, budget = 0)
        val buffer = ByteArray(128)
        try {
            broke.readAt(0, buffer, 0, 128)
            fail("zero-budget read was not refused")
        } catch (expected: PartialFetchException) {
            assertEquals(PartialFetchFailure.BUDGET, expected.failure)
        }
        assertEquals(0L, broke.fetchedBytes)

        // A real budget: reads up to it succeed, the one past it is refused
        // and the counter never crosses the ceiling.
        val reader = storedReader(entrySize = 1_000_000, budget = 300)
        assertEquals(128, reader.readAt(0, buffer, 0, 128))
        assertEquals(128, reader.readAt(500_000, buffer, 0, 128))
        try {
            reader.readAt(900_000, buffer, 0, 128)
            fail("over-budget read was not refused")
        } catch (expected: PartialFetchException) {
            assertEquals(PartialFetchFailure.BUDGET, expected.failure)
        }
        assertEquals(256L, reader.fetchedBytes)
    }

    /** Raw-deflates [data] the way a ZIP DEFLATE entry stores it. */
    private fun deflateRaw(data: ByteArray): ByteArray {
        val deflater = Deflater(Deflater.DEFAULT_COMPRESSION, true)
        deflater.setInput(data)
        deflater.finish()
        val out = ByteArrayOutputStream()
        val chunk = ByteArray(64 * 1024)
        while (!deflater.finished()) {
            val n = deflater.deflate(chunk)
            out.write(chunk, 0, n)
        }
        deflater.end()
        return out.toByteArray()
    }

    @Test
    fun `deflate entry reads forward, skips, and serves small backward reads from the window`() =
        runBlocking {
            // 3 MiB of patterned (compressible) data.
            val data = ByteArray(3 * 1024 * 1024) { patternByte(it.toLong()) }
            val compressed = deflateRaw(data)
            val archive = ByteArray(500 + compressed.size) { patternByte(it.toLong()) }
            compressed.copyInto(archive, 500)
            val reader = ZipEntryRangeReader(
                entrySizeBytes = data.size.toLong(),
                entryCompressedBytes = compressed.size.toLong(),
                method = ArchiveEntryThumbnailPolicy.METHOD_DEFLATE,
                dataStart = 500,
                fetchBudgetBytes = ArchiveEntryThumbnailPolicy.PARTIAL_POSTER_FETCH_BUDGET_BYTES,
                rangeRead = { position, count ->
                    if (position >= archive.size) ByteArray(0)
                    else archive.copyOfRange(
                        position.toInt(),
                        minOf(position + count, archive.size.toLong()).toInt()
                    )
                }
            )
            val buffer = ByteArray(1024 * 1024)

            // Head read.
            assertEquals(4096, reader.readAt(0, buffer, 0, 4096))
            assertArrayEquals(data.copyOf(4096), buffer.copyOf(4096))

            // Forward skip to 1 MiB, read there — bytes must be exact.
            val mid = 1024 * 1024
            assertEquals(8192, reader.readAt(mid.toLong(), buffer, 0, 8192))
            assertArrayEquals(
                data.copyOfRange(mid, mid + 8192), buffer.copyOf(8192)
            )

            // Small backward read (4 KiB behind the cursor): the window serves it.
            val back = mid - 4096
            assertEquals(4096, reader.readAt(back.toLong(), buffer, 0, 4096))
            assertArrayEquals(
                data.copyOfRange(back, back + 4096), buffer.copyOf(4096)
            )

            // The tail: inflating forward to it stays exact, and the fetched
            // (compressed) total stays far below the uncompressed size.
            val tail = data.size - 2048
            assertEquals(2048, reader.readAt(tail.toLong(), buffer, 0, 4096))
            assertArrayEquals(data.copyOfRange(tail, data.size), buffer.copyOf(2048))
            assertEquals(-1, reader.readAt(data.size.toLong(), buffer, 0, 16))
            assertTrue(
                "deflate fetch pulled ${reader.fetchedBytes} of ${compressed.size} compressed bytes",
                reader.fetchedBytes <= compressed.size.toLong()
            )
        }

    @Test
    fun `deflate read behind the retained window is refused, not silently wrong`() = runBlocking {
        val data = ByteArray(5 * 1024 * 1024) { patternByte(it.toLong()) }
        val compressed = deflateRaw(data)
        val reader = ZipEntryRangeReader(
            entrySizeBytes = data.size.toLong(),
            entryCompressedBytes = compressed.size.toLong(),
            method = ArchiveEntryThumbnailPolicy.METHOD_DEFLATE,
            dataStart = 0,
            fetchBudgetBytes = ArchiveEntryThumbnailPolicy.PARTIAL_POSTER_FETCH_BUDGET_BYTES,
            rangeRead = { position, count ->
                if (position >= compressed.size) ByteArray(0)
                else compressed.copyOfRange(
                    position.toInt(),
                    minOf(position + count, compressed.size.toLong()).toInt()
                )
            }
        )
        val buffer = ByteArray(8192)
        // Advance the cursor past the 2 MiB window, then ask for byte 0.
        assertEquals(8192, reader.readAt(4L * 1024 * 1024, buffer, 0, 8192))
        try {
            reader.readAt(0, buffer, 0, 8192)
            fail("read behind the window was not refused")
        } catch (expected: PartialFetchException) {
            assertEquals(PartialFetchFailure.SEEK_BACK, expected.failure)
        }
    }

    // ---- vc202: bounded head-prefix copy (the DEFLATE partial-poster fix) ----

    private fun deflateReader(
        data: ByteArray,
        budget: Long = ArchiveEntryThumbnailPolicy.PARTIAL_POSTER_FETCH_BUDGET_BYTES
    ): Pair<ZipEntryRangeReader, ByteArray> {
        val compressed = deflateRaw(data)
        val reader = ZipEntryRangeReader(
            entrySizeBytes = data.size.toLong(),
            entryCompressedBytes = compressed.size.toLong(),
            method = ArchiveEntryThumbnailPolicy.METHOD_DEFLATE,
            dataStart = 0,
            fetchBudgetBytes = budget,
            rangeRead = { position, count ->
                if (position >= compressed.size) ByteArray(0)
                else compressed.copyOfRange(
                    position.toInt(),
                    minOf(position + count, compressed.size.toLong()).toInt()
                )
            }
        )
        return reader to compressed
    }

    @Test
    fun `prefix copy stops at the cap without pulling the whole compressed stream`() =
        runBlocking {
            // 8 MiB of near-incompressible data (a fixed-seed random span:
            // DEFLATE's 32 KiB window finds almost nothing to reference, so
            // compressed ≈ uncompressed and "pulled" is measurable); ask
            // for a 1 MiB prefix. The copy must stop at the cap and must
            // NOT have pulled the compressed bytes that produce the
            // remaining 7 MiB (early stop is the whole point: a poster
            // needs only the head of the stream).
            val data = ByteArray(8 * 1024 * 1024)
            java.util.Random(2026).nextBytes(data)
            val (reader, compressed) = deflateReader(data)
            val out = ByteArrayOutputStream()
            val written = reader.copyPrefixTo(1024L * 1024) { bytes, count ->
                out.write(bytes, 0, count)
            }
            assertEquals(1024L * 1024, written)
            assertArrayEquals(data.copyOf(1024 * 1024), out.toByteArray())
            assertTrue(
                "prefix pulled ${reader.fetchedBytes} of ${compressed.size} compressed bytes",
                reader.fetchedBytes < compressed.size.toLong()
            )
        }

    @Test
    fun `prefix copy shorter than the cap ends at the entry end`() = runBlocking {
        val data = ByteArray(300_000) { patternByte(it.toLong()) }
        val (reader, _) = deflateReader(data)
        val out = ByteArrayOutputStream()
        val written = reader.copyPrefixTo(1024L * 1024) { bytes, count ->
            out.write(bytes, 0, count)
        }
        assertEquals(data.size.toLong(), written)
        assertArrayEquals(data, out.toByteArray())
    }

    @Test
    fun `prefix copy is refused by the budget instead of overrunning it`() = runBlocking {
        // Incompressible-ish data under a tiny budget: producing the prefix
        // needs more compressed input than the budget allows, so the copy
        // must surface BUDGET (never silently pull past the ceiling).
        val random = java.util.Random(42)
        val data = ByteArray(1024 * 1024) { random.nextInt(256).toByte() }
        val (reader, _) = deflateReader(data, budget = 4096)
        try {
            reader.copyPrefixTo(512L * 1024) { _, _ -> }
            fail("prefix copy overran its budget")
        } catch (expected: PartialFetchException) {
            assertEquals(PartialFetchFailure.BUDGET, expected.failure)
        }
        assertTrue(reader.fetchedBytes <= 4096)
    }

    @Test
    fun `stored prefix copy reads sequentially from the entry head only`() = runBlocking {
        val entrySize = 5L * 1024 * 1024
        val readPositions = mutableListOf<Long>()
        val reader = ZipEntryRangeReader(
            entrySizeBytes = entrySize,
            entryCompressedBytes = entrySize,
            method = ArchiveEntryThumbnailPolicy.METHOD_STORED,
            dataStart = 1000,
            fetchBudgetBytes = ArchiveEntryThumbnailPolicy.PARTIAL_POSTER_FETCH_BUDGET_BYTES,
            rangeRead = { position, count ->
                readPositions += position
                pattern(position - 1000, count)
            }
        )
        val out = ByteArrayOutputStream()
        val written = reader.copyPrefixTo(1500L * 1024) { bytes, count ->
            out.write(bytes, 0, count)
        }
        assertEquals(1500L * 1024, written)
        assertArrayEquals(pattern(0, 1500 * 1024), out.toByteArray())
        // Every read starts inside the prefix span — no tail reads at all.
        assertTrue(readPositions.isNotEmpty())
        assertTrue(readPositions.all { it in 1000 until 1000 + 1500L * 1024 })
    }

    // ---- vc203: head + tail window copy (the moov-at-tail DEFLATE fix) ----

    /** Collects window writes into a sparse array of [size] filled with a sentinel. */
    private class SparseCollect(private val size: Int) {
        val bytes = ByteArray(size) { SENTINEL }
        var writeCalls = 0

        fun write(offset: Long, chunk: ByteArray, start: Int, count: Int) {
            writeCalls++
            chunk.copyInto(bytes, offset.toInt(), start, start + count)
        }

        companion object { const val SENTINEL: Byte = 0x5A }
    }

    @Test
    fun `deflate head and tail windows land at true offsets and the middle is never written`() =
        runBlocking {
            // 6 MiB patterned entry; head 1 MiB + tail 1 MiB windows.
            val data = ByteArray(6 * 1024 * 1024) { patternByte(it.toLong()) }
            val (reader, compressed) = deflateReader(data)
            val sparse = SparseCollect(data.size)
            val written = reader.copyHeadAndTailTo(
                headMaxBytes = 1024L * 1024,
                tailMaxBytes = 1024L * 1024,
                writeAt = sparse::write
            )
            assertEquals(2L * 1024 * 1024, written)
            // Head window: exact entry bytes at offset 0.
            assertArrayEquals(
                data.copyOf(1024 * 1024),
                sparse.bytes.copyOf(1024 * 1024)
            )
            // Tail window: exact entry bytes at the true tail offsets.
            assertArrayEquals(
                data.copyOfRange(data.size - 1024 * 1024, data.size),
                sparse.bytes.copyOfRange(data.size - 1024 * 1024, data.size)
            )
            // The middle was discarded as it streamed past: still sentinel.
            assertTrue(
                sparse.bytes.copyOfRange(1024 * 1024, data.size - 1024 * 1024)
                    .all { it == SparseCollect.SENTINEL }
            )
            // One forward pass: pulled exactly the compressed stream, once.
            assertEquals(compressed.size.toLong(), reader.fetchedBytes)
        }

    @Test
    fun `stored head and tail windows pull only the two window spans`() = runBlocking {
        val entrySize = 10L * 1024 * 1024
        val reader = storedReader(entrySize)
        val sparse = SparseCollect(entrySize.toInt())
        val written = reader.copyHeadAndTailTo(
            headMaxBytes = 2L * 1024 * 1024,
            tailMaxBytes = 3L * 1024 * 1024,
            writeAt = sparse::write
        )
        assertEquals(5L * 1024 * 1024, written)
        // Only the window spans were pulled — the middle cost nothing.
        assertEquals(5L * 1024 * 1024, reader.fetchedBytes)
        // storedReader's source patterns by ARCHIVE position (dataStart = 1000).
        assertArrayEquals(
            pattern(1000, 2 * 1024 * 1024),
            sparse.bytes.copyOf(2 * 1024 * 1024)
        )
        assertArrayEquals(
            pattern(1000 + entrySize - 3L * 1024 * 1024, 3 * 1024 * 1024),
            sparse.bytes.copyOfRange((entrySize - 3L * 1024 * 1024).toInt(), entrySize.toInt())
        )
        assertTrue(
            sparse.bytes.copyOfRange(2 * 1024 * 1024, (entrySize - 3L * 1024 * 1024).toInt())
                .all { it == SparseCollect.SENTINEL }
        )
    }

    @Test
    fun `windows that meet cover the whole entry exactly once`() = runBlocking {
        // 1.5 MiB entry, 1 MiB head + 1 MiB tail: windows overlap in
        // intent but must write every byte exactly once (written == size).
        val data = ByteArray(1536 * 1024) { patternByte(it.toLong()) }
        val (reader, _) = deflateReader(data)
        val sparse = SparseCollect(data.size)
        val written = reader.copyHeadAndTailTo(
            headMaxBytes = 1024L * 1024,
            tailMaxBytes = 1024L * 1024,
            writeAt = sparse::write
        )
        assertEquals(data.size.toLong(), written)
        assertArrayEquals(data, sparse.bytes)
    }

    @Test
    fun `zero tail window is exactly the old head-only serve`() = runBlocking {
        // PLANTED-FAILURE twin of the moov-at-tail fix: with the tail
        // window disabled the copy degenerates to the vc202 prefix —
        // the tail bytes (where a tail index lives) are never written.
        val data = ByteArray(4 * 1024 * 1024) { patternByte(it.toLong()) }
        val (reader, _) = deflateReader(data)
        val sparse = SparseCollect(data.size)
        val written = reader.copyHeadAndTailTo(
            headMaxBytes = 1024L * 1024,
            tailMaxBytes = 0L,
            writeAt = sparse::write
        )
        assertEquals(1024L * 1024, written)
        assertArrayEquals(data.copyOf(1024 * 1024), sparse.bytes.copyOf(1024 * 1024))
        assertTrue(
            sparse.bytes.copyOfRange(1024 * 1024, data.size)
                .all { it == SparseCollect.SENTINEL }
        )
    }

    @Test
    fun `deflate window copy is refused by the budget instead of overrunning it`() =
        runBlocking {
            // PLANTED FAILURE for the excluded shape: a tail-index DEFLATE
            // entry whose compressed stream exceeds the budget cannot be
            // served — the pass must die BUDGET, never pull past the cap.
            val random = java.util.Random(7)
            val data = ByteArray(2 * 1024 * 1024) { random.nextInt(256).toByte() }
            val (reader, _) = deflateReader(data, budget = 8192)
            try {
                reader.copyHeadAndTailTo(1024L * 1024, 1024L * 1024) { _, _, _, _ -> }
                fail("window copy overran its budget")
            } catch (expected: PartialFetchException) {
                assertEquals(PartialFetchFailure.BUDGET, expected.failure)
            }
            assertTrue(reader.fetchedBytes <= 8192)
        }
}
