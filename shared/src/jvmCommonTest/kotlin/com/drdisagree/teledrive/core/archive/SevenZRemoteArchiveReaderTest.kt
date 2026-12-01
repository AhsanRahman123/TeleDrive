package com.drdisagree.teledrive.core.archive

import com.drdisagree.teledrive.core.media.MediaByteSource
import java.io.ByteArrayOutputStream
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.apache.commons.compress.archivers.sevenz.SevenZArchiveEntry
import org.apache.commons.compress.archivers.sevenz.SevenZMethod
import org.apache.commons.compress.archivers.sevenz.SevenZOutputFile
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * vc189 (Note 2): the remote 7z reader over a counting fake byte source —
 * the ZIP-reader test plan mirrored onto the 7z backend. Fixtures are real
 * 7z archives built with Commons Compress (COPY and LZMA2), so listing,
 * extraction, solid-cost and failure behaviour are pinned against the actual
 * library the app ships, not a mock of it.
 *
 * Not covered here (stated plainly): encrypted fixtures — SevenZOutputFile
 * cannot WRITE encrypted archives, so the encrypted-entry and
 * header-encrypted cases (typed CORRUPT at extraction/listing) are
 * CI/device-only. A truly SOLID fixture (several entries sharing one block)
 * is likewise beyond SevenZOutputFile's writer; the solid cost model is
 * pinned indirectly by the listing-economics test (header-only reads) and
 * the reader's chunked, cancellation-checked extraction loop.
 */
class SevenZRemoteArchiveReaderTest {

    /** In-memory source recording every read, like ZipArchiveReaderTest's fakes. */
    private class CountingSource(
        private val bytes: ByteArray,
        private val delayMs: Long = 0
    ) : MediaByteSource {
        var readCalls = 0
        var bytesServed = 0L

        override suspend fun size(): Long = bytes.size.toLong()

        override suspend fun read(position: Long, count: Int): ByteArray {
            readCalls++
            bytesServed += count
            if (delayMs > 0) delay(delayMs)
            if (position >= bytes.size) return ByteArray(0)
            val end = minOf(position + count, bytes.size.toLong()).toInt()
            return bytes.copyOfRange(position.toInt(), end)
        }

        override fun close() = Unit
    }

    private fun build7z(
        entries: List<Pair<String, ByteArray>>,
        method: SevenZMethod?,
        directories: List<String> = emptyList()
    ): ByteArray {
        val file = File.createTempFile("sevenz-fixture-", ".7z")
        try {
            SevenZOutputFile(file).use { out ->
                if (method != null) out.setContentCompression(method)
                for (dir in directories) {
                    val entry = SevenZArchiveEntry()
                    entry.name = dir
                    entry.isDirectory = true
                    out.putArchiveEntry(entry)
                    out.closeArchiveEntry()
                }
                for ((name, data) in entries) {
                    val entry = SevenZArchiveEntry()
                    entry.name = name
                    entry.size = data.size.toLong()
                    out.putArchiveEntry(entry)
                    out.write(data)
                    out.closeArchiveEntry()
                }
            }
            return file.readBytes()
        } finally {
            file.delete()
        }
    }

    private suspend fun extract(
        reader: SevenZRemoteArchiveReader,
        entryIndex: Int
    ): ByteArray {
        val out = ByteArrayOutputStream()
        reader.extract(entryIndex, out)
        return out.toByteArray()
    }

    private fun expectKind(kind: ArchiveErrorKind, block: suspend () -> Unit) = runBlocking {
        try {
            block()
            fail("Expected ArchiveException($kind)")
        } catch (failure: ArchiveException) {
            assertEquals(kind, failure.kind)
        }
    }

    private val first = "first file content".toByteArray()
    private val second = ByteArray(300_000) { (it % 251).toByte() }
    private val third = "third".toByteArray()

    private fun copyFixture(): ByteArray = build7z(
        listOf(
            "a.txt" to first,
            "dir/b.bin" to second,
            "dup.txt" to "one".toByteArray(),
            "dup.txt" to "two-two".toByteArray(),
            "c.txt" to third
        ),
        method = SevenZMethod.COPY,
        directories = listOf("dir/")
    )

    @Test
    fun `listing returns entries in archive order with the zip record mapping`() = runBlocking {
        val listing = SevenZRemoteArchiveReader(CountingSource(copyFixture())).entries()
        assertEquals(
            listOf("dir/", "a.txt", "dir/b.bin", "dup.txt", "dup.txt", "c.txt"),
            listing.map { it.name }
        )
        assertTrue(listing[0].isDirectory)
        assertFalse(listing[1].isDirectory)
        assertEquals(first.size.toLong(), listing[1].sizeBytes)
        assertEquals(second.size.toLong(), listing[2].sizeBytes)
        // The documented ZipEntryInfo mapping for the 7z backend: compressed
        // size unknown (0), CRC and header offset unused (0), method is the
        // extractable sentinel, nothing reports encrypted.
        assertTrue(
            listing.all {
                it.compressedBytes == 0L && it.crc32 == 0L &&
                    it.localHeaderOffset == 0L && it.method == 0 && !it.isEncrypted
            }
        )
    }

    @Test
    fun `extraction returns byte-identical content for first middle and last entries`() =
        runBlocking {
            val reader = SevenZRemoteArchiveReader(CountingSource(copyFixture()))
            assertArrayEquals(first, extract(reader, 1))
            assertArrayEquals(second, extract(reader, 2))
            assertArrayEquals(third, extract(reader, 5))
        }

    @Test
    fun `duplicate names extract their own bytes by listing index`() = runBlocking {
        val reader = SevenZRemoteArchiveReader(CountingSource(copyFixture()))
        assertArrayEquals("one".toByteArray(), extract(reader, 3))
        assertArrayEquals("two-two".toByteArray(), extract(reader, 4))
    }

    @Test
    fun `lzma2 archive lists and extracts byte-identically`() = runBlocking {
        val bytes = build7z(
            listOf("x.txt" to first, "y.bin" to second, "z.txt" to third),
            method = SevenZMethod.LZMA2
        )
        val reader = SevenZRemoteArchiveReader(CountingSource(bytes))
        assertEquals(listOf("x.txt", "y.bin", "z.txt"), reader.entries().map { it.name })
        assertArrayEquals(first, extract(reader, 0))
        assertArrayEquals(second, extract(reader, 1))
        assertArrayEquals(third, extract(reader, 2))
    }

    @Test
    fun `listing a large stored archive reads only head and header ranges`() = runBlocking {
        // The 7z listing economics the feature relies on: with a 2 MiB stored
        // entry, listing must serve a tiny fraction of the archive (the
        // signature header plus the header block) — never the packed data.
        val big = ByteArray(2 * 1024 * 1024) { (it * 31 % 256).toByte() }
        val bytes = build7z(
            listOf("big.bin" to big, "small.txt" to first),
            method = SevenZMethod.COPY
        )
        val source = CountingSource(bytes)
        val listing = SevenZRemoteArchiveReader(source).entries()
        assertEquals(2, listing.size)
        assertTrue(
            "listing served ${source.bytesServed} of ${bytes.size} bytes",
            source.bytesServed < bytes.size / 4
        )
    }

    @Test
    fun `directory and out-of-range extraction are entry-not-found`() {
        val reader = SevenZRemoteArchiveReader(CountingSource(copyFixture()))
        expectKind(ArchiveErrorKind.ENTRY_NOT_FOUND) { extract(reader, 0) }
        expectKind(ArchiveErrorKind.ENTRY_NOT_FOUND) { extract(reader, 99) }
    }

    @Test
    fun `truncated and garbage archives fail typed corrupt, never hang`() {
        val fixture = copyFixture()
        expectKind(ArchiveErrorKind.CORRUPT) {
            SevenZRemoteArchiveReader(
                CountingSource(fixture.copyOf(fixture.size / 2))
            ).entries()
        }
        expectKind(ArchiveErrorKind.CORRUPT) {
            SevenZRemoteArchiveReader(
                CountingSource("not an archive at all".toByteArray())
            ).entries()
        }
    }

    @Test
    fun `entry count cap refuses the listing with a typed failure`() {
        expectKind(ArchiveErrorKind.CORRUPT) {
            SevenZRemoteArchiveReader(CountingSource(copyFixture()), maxEntries = 2).entries()
        }
    }

    @Test
    fun `cancellation mid-extraction propagates unwrapped, never as corrupt`() = runBlocking {
        val bytes = build7z(
            listOf("slow.bin" to ByteArray(8 * 1024 * 1024) { (it % 253).toByte() }),
            method = SevenZMethod.COPY
        )
        val reader = SevenZRemoteArchiveReader(CountingSource(bytes, delayMs = 40))
        val job = async {
            val out = ByteArrayOutputStream()
            reader.extract(0, out)
            out.size()
        }
        delay(200)
        job.cancel()
        try {
            job.await()
            fail("extraction completed despite cancellation")
        } catch (expected: CancellationException) {
            // The vc183 rule: a supersede/stop is not archive corruption.
        } catch (failure: ArchiveException) {
            fail("cancellation was wrapped as ArchiveException(${failure.kind})")
        }
    }

    @Test
    fun `thumbnail session over 7z parses the header once and closes idempotently`() =
        runBlocking {
            val source = CountingSource(copyFixture())
            val session = ArchiveThumbnailSession(source, isSevenZ = true)
            try {
                assertTrue(session.isSevenZ)
                val entries = session.entries()
                assertEquals(6, entries.size)
                val readsAfterFirstParse = source.readCalls
                assertTrue("listing read nothing", readsAfterFirstParse > 0)

                // A second listing is served from the session cache: zero new reads.
                assertEquals(entries, session.entries())
                assertEquals(readsAfterFirstParse, source.readCalls)

                // Extractions return verified bytes through the shared session.
                val outB = File.createTempFile("thumb-session-7z-b", ".bin")
                val outC = File.createTempFile("thumb-session-7z-c", ".bin")
                try {
                    session.extractEntry(entries[2], outB)
                    session.extractEntry(entries[5], outC)
                    assertArrayEquals(second, outB.readBytes())
                    assertArrayEquals(third, outC.readBytes())
                } finally {
                    outB.delete()
                    outC.delete()
                }
            } finally {
                session.close()
                session.close() // close is idempotent, like the ZIP session
            }
        }
}
