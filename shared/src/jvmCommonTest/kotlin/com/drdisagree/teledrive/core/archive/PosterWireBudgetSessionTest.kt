package com.drdisagree.teledrive.core.archive

import com.drdisagree.teledrive.core.media.BufferedMediaByteSource
import com.drdisagree.teledrive.core.media.MediaByteSource
import com.drdisagree.teledrive.core.media.PosterWireBudget
import java.io.ByteArrayOutputStream
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * vc191 (S12), level 2: the real [ArchiveThumbnailSession] over a real
 * buffered source — the session charges the reader with the buffered
 * source's actual pulled delta, so a seek that pulls a second 512 KiB
 * chunk trips BUDGET there too, and the abort hook fires.
 */
class PosterWireBudgetSessionTest {

    private fun patternByte(position: Long): Byte = ((position * 31 + 7) % 251).toByte()

    private companion object {
        const val CHUNK: Int = 512 * 1024
    }

    private class CountingSource(private val bytes: ByteArray) : MediaByteSource {
        override suspend fun size(): Long = bytes.size.toLong()
        override suspend fun read(position: Long, count: Int): ByteArray {
            if (position >= bytes.size) return ByteArray(0)
            val end = minOf(position + count, bytes.size.toLong()).toInt()
            return bytes.copyOfRange(position.toInt(), end)
        }
        override fun close() = Unit
    }

    private fun storedZip(name: String, data: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            val entry = ZipEntry(name)
            entry.method = ZipEntry.STORED
            entry.size = data.size.toLong()
            entry.compressedSize = data.size.toLong()
            val crc = CRC32(); crc.update(data); entry.crc = crc.value
            zip.putNextEntry(entry)
            zip.write(data)
            zip.closeEntry()
        }
        return out.toByteArray()
    }

    @Test
    fun `session range reader charges the buffered sources actual pulled bytes`() = runBlocking {
        // A 4 MiB STORED entry; a 600 KiB wire budget: ONE 512 KiB chunk
        // pull fits, the second crosses it and must trip BUDGET.
        val data = ByteArray(4 * 1024 * 1024) { patternByte(it.toLong()) }
        val zip = storedZip("movie.mkv", data)
        val buffered = BufferedMediaByteSource(CountingSource(zip))
        var aborts = 0
        val session = ArchiveThumbnailSession(
            buffered,
            pulledBytes = { buffered.totalPulledBytes },
            abortDownloads = { aborts++ }
        )
        try {
            val info = session.entries().single()
            val budget = PosterWireBudget(600L * 1024)
            val reader = session.entryRangeReader(info, budget)
                ?: error("ZIP session refused a range reader")
            val buffer = ByteArray(8192)
            // Head read: served by the first pulled chunk.
            assertEquals(8192, reader.readAt(0, buffer, 0, 8192))
            // A far seek: a second chunk pull crosses the wire budget.
            try {
                reader.readAt(3L * 1024 * 1024, buffer, 0, 8192)
                fail("second chunk pull was not refused by the wire budget")
            } catch (expected: PartialFetchException) {
                assertEquals(PartialFetchFailure.BUDGET, expected.failure)
            }
            // Slack covers the session's own central-directory parse pulls
            // (not charged to the poster) plus the header/read chunks.
            assertTrue(
                "pulled ${buffered.totalPulledBytes} beyond budget + parse slack",
                buffered.totalPulledBytes <= 600L * 1024 + 4L * CHUNK
            )
            assertTrue("abort never fired", aborts >= 1)
            assertTrue(budget.isExhausted)
        } finally {
            session.close()
        }
    }
}
