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
}
