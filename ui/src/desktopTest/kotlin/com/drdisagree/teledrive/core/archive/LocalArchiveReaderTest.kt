package com.drdisagree.teledrive.core.archive

import org.apache.commons.compress.archivers.sevenz.SevenZArchiveEntry
import org.apache.commons.compress.archivers.sevenz.SevenZMethod
import org.apache.commons.compress.archivers.sevenz.SevenZMethodConfiguration
import org.apache.commons.compress.archivers.sevenz.SevenZOutputFile
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Fixture round-trips for the local 7z/TAR readers (vc181 B10): archives are
 * built with commons-compress' own writers, then listed and extracted through
 * the readers, asserting bytes and listing-index identity (duplicate names
 * included). The 7z fixture uses the COPY method so the test needs no codec
 * beyond the reader path itself.
 */
class LocalArchiveReaderTest {

    private fun tempFile(suffix: String, bytes: ByteArray): File {
        val file = File.createTempFile("local-archive-reader-", suffix)
        file.writeBytes(bytes)
        file.deleteOnExit()
        return file
    }

    private fun buildTar(compress: Boolean, entries: List<Pair<String, ByteArray>>): ByteArray {
        val bytes = ByteArrayOutputStream()
        val sink = if (compress) GzipCompressorOutputStream(bytes) else bytes
        TarArchiveOutputStream(sink).use { tar ->
            for ((name, data) in entries) {
                val entry = TarArchiveEntry(name)
                entry.size = data.size.toLong()
                tar.putArchiveEntry(entry)
                tar.write(data)
                tar.closeArchiveEntry()
            }
        }
        return bytes.toByteArray()
    }

    private fun buildSevenZ(entries: List<Pair<String, ByteArray>>): File {
        val file = File.createTempFile("local-archive-reader-", ".7z")
        file.deleteOnExit()
        SevenZOutputFile(file).use { archive ->
            archive.setContentMethods(
                listOf(SevenZMethodConfiguration(SevenZMethod.COPY))
            )
            for ((name, data) in entries) {
                val entry = SevenZArchiveEntry()
                entry.name = name
                entry.size = data.size.toLong()
                archive.putArchiveEntry(entry)
                archive.write(data)
                archive.closeArchiveEntry()
            }
        }
        return file
    }

    private fun extractToBytes(reader: LocalArchiveReader, file: File, index: Int): ByteArray {
        val out = ByteArrayOutputStream()
        reader.extract(file, index, out)
        return out.toByteArray()
    }

    @Test
    fun `tar listing and extraction round trip with duplicate names`() {
        val entries = listOf(
            "dir/readme.txt" to "hello".toByteArray(),
            "dup.bin" to byteArrayOf(1, 2, 3),
            "dup.bin" to byteArrayOf(9, 8, 7, 6)
        )
        val file = tempFile(".tar", buildTar(compress = false, entries))
        val reader = localArchiveReader(LocalArchiveFormat.TAR)

        val listing = reader.list(file)
        assertEquals(entries.map { it.first }, listing.map { it.name })
        assertEquals(entries.map { it.second.size.toLong() }, listing.map { it.sizeBytes })

        // Listing-index identity: the second dup.bin extracts its own bytes.
        assertEquals("hello", String(extractToBytes(reader, file, 0)))
        assertTrue(byteArrayOf(1, 2, 3).contentEquals(extractToBytes(reader, file, 1)))
        assertTrue(byteArrayOf(9, 8, 7, 6).contentEquals(extractToBytes(reader, file, 2)))
    }

    @Test
    fun `tar gz listing and extraction round trip`() {
        val entries = listOf(
            "a.txt" to "first".toByteArray(),
            "b/c.txt" to "second".toByteArray()
        )
        val file = tempFile(".tar.gz", buildTar(compress = true, entries))
        val reader = localArchiveReader(LocalArchiveFormat.TAR_COMPRESSED)

        assertEquals(listOf("a.txt", "b/c.txt"), reader.list(file).map { it.name })
        assertEquals("second", String(extractToBytes(reader, file, 1)))
    }

    @Test
    fun `seven z listing and extraction round trip with duplicate names`() {
        val entries = listOf(
            "page1.jpg" to byteArrayOf(10, 20),
            "page1.jpg" to byteArrayOf(30, 40, 50),
            "notes.txt" to "text".toByteArray()
        )
        val file = buildSevenZ(entries)
        val reader = localArchiveReader(LocalArchiveFormat.SEVEN_Z)

        val listing = reader.list(file)
        assertEquals(entries.map { it.first }, listing.map { it.name })
        assertEquals(entries.map { it.second.size.toLong() }, listing.map { it.sizeBytes })
        assertTrue(byteArrayOf(30, 40, 50).contentEquals(extractToBytes(reader, file, 1)))
        assertEquals("text", String(extractToBytes(reader, file, 2)))
    }

    @Test
    fun `extraction past the last entry is a specific not-found failure`() {
        val file = tempFile(".tar", buildTar(false, listOf("a.txt" to "x".toByteArray())))
        try {
            extractToBytes(localArchiveReader(LocalArchiveFormat.TAR), file, 5)
            fail("expected ArchiveException")
        } catch (failure: ArchiveException) {
            assertEquals(ArchiveErrorKind.ENTRY_NOT_FOUND, failure.kind)
        }
    }

    @Test
    fun `non archive bytes fail listing instead of returning garbage`() {
        val file = tempFile(".7z", "this is not an archive at all".toByteArray())
        try {
            localArchiveReader(LocalArchiveFormat.SEVEN_Z).list(file)
            fail("expected a listing failure")
        } catch (expected: Exception) {
            // Any hard failure is correct here; a silent empty/garbage listing is not.
        }
    }

    @Test
    fun `format mapping covers the resolver mime types and labels`() {
        assertEquals(
            LocalArchiveFormat.SEVEN_Z,
            LocalArchiveFormat.fromMimeType("application/x-7z-compressed")
        )
        assertEquals(LocalArchiveFormat.TAR, LocalArchiveFormat.fromMimeType("application/x-tar"))
        assertEquals(
            LocalArchiveFormat.TAR_COMPRESSED,
            LocalArchiveFormat.fromMimeType("application/x-compressed-tar")
        )
        assertEquals(null, LocalArchiveFormat.fromMimeType("application/zip"))
        for (format in LocalArchiveFormat.entries) {
            assertEquals(format, LocalArchiveFormat.fromArchiveLabel(format.archiveLabel))
        }
    }

    // ---- vc200: shared ladder + size provenance (local 7z) ----

    @Test
    fun `seven z reader draws its cap from the one shared ladder`() {
        // The local and remote readers must never drift apart on the cap:
        // both draw from SevenZMemoryLimitLadder in :shared, whose first
        // rung is the value this reader historically hard-coded.
        assertEquals(128 * 1024, SevenZMemoryLimitLadder.FIRST_LIMIT_KIB)
        // vc205: the shared deliberate ceiling is now 1536 MiB (the
        // largest dictionary a 7z LZMA2 folder can record); the local
        // reader climbs the same ladder as the remote one.
        assertEquals(1536 * 1024, SevenZMemoryLimitLadder.MAX_LIMIT_KIB)
        assertEquals(
            listOf(128 * 1024, 256 * 1024, 512 * 1024, 1024 * 1024, 1536 * 1024),
            SevenZMemoryLimitLadder.LIMITS_KIB
        )
    }

    @Test
    fun `seven z lzma2 listing and extraction round trip under the ladder`() {
        val file = File.createTempFile("local-archive-reader-lzma2-", ".7z")
        file.deleteOnExit()
        val entries = listOf(
            "a.txt" to "first".toByteArray(),
            "b.bin" to ByteArray(50_000) { (it % 241).toByte() }
        )
        SevenZOutputFile(file).use { archive ->
            archive.setContentMethods(
                listOf(SevenZMethodConfiguration(SevenZMethod.LZMA2))
            )
            for ((name, data) in entries) {
                val entry = SevenZArchiveEntry()
                entry.name = name
                entry.size = data.size.toLong()
                archive.putArchiveEntry(entry)
                archive.write(data)
                archive.closeArchiveEntry()
            }
        }
        val reader = localArchiveReader(LocalArchiveFormat.SEVEN_Z)
        assertEquals(entries.map { it.second.size.toLong() }, reader.list(file).map { it.sizeBytes })
        assertTrue(entries[1].second.contentEquals(extractToBytes(reader, file, 1)))
    }

    // ---- vc206: many-entry fixture + abort probe ----

    /**
     * A many-entry LZMA2 archive (writer-built: Commons Compress'
     * SevenZOutputFile writes one folder per entry — it does NOT produce
     * solid blocks; the genuinely solid fixture lives in the android
     * host tests as a committed resource, see SolidSevenZFixtureTest).
     * This fixture pins the vc206 chunked copy loop over many entries:
     * a late entry's bytes must come out exact through the new loop.
     * Data is seeded-random (barely compressible), so the decode does
     * real work per byte.
     */
    private fun buildSolidSevenZ(
        fillerCount: Int,
        fillerBytes: Int,
        readme: ByteArray
    ): File {
        val file = File.createTempFile("local-archive-solid-", ".7z")
        file.deleteOnExit()
        val random = kotlin.random.Random(206)
        SevenZOutputFile(file).use { archive ->
            archive.setContentMethods(
                listOf(SevenZMethodConfiguration(SevenZMethod.LZMA2))
            )
            repeat(fillerCount) { index ->
                val data = ByteArray(fillerBytes)
                random.nextBytes(data)
                val entry = SevenZArchiveEntry()
                entry.name = "src/file-%04d.bin".format(index)
                entry.size = data.size.toLong()
                archive.putArchiveEntry(entry)
                archive.write(data)
                archive.closeArchiveEntry()
            }
            val entry = SevenZArchiveEntry()
            entry.name = "README.md"
            entry.size = readme.size.toLong()
            archive.putArchiveEntry(entry)
            archive.write(readme)
            archive.closeArchiveEntry()
        }
        return file
    }

    @Test
    fun `seven z many entry archive late entry extracts its exact bytes`() {
        val readme = "# TeleDrive Project\nfixture readme vc206\n".toByteArray()
        val file = buildSolidSevenZ(fillerCount = 24, fillerBytes = 256 * 1024, readme = readme)
        val reader = localArchiveReader(LocalArchiveFormat.SEVEN_Z)

        val listing = reader.list(file)
        assertEquals(25, listing.size)
        assertEquals("README.md", listing.last().name)
        // The chunked vc206 copy loop changed how bytes move, not which
        // bytes: the last of 25 entries still extracts exact.
        assertTrue(readme.contentEquals(extractToBytes(reader, file, listing.lastIndex)))
    }

    @Test
    fun `seven z extraction aborts promptly when the probe fires`() {
        // One large FIRST entry, so its own data flows for many chunks:
        // the probe flips after a few polls and the copy must stop with a
        // CancellationException instead of running to the entry's end.
        val big = ByteArray(16 * 1024 * 1024)
        kotlin.random.Random(7).nextBytes(big)
        val file = File.createTempFile("local-archive-abort-", ".7z")
        file.deleteOnExit()
        SevenZOutputFile(file).use { archive ->
            archive.setContentMethods(
                listOf(SevenZMethodConfiguration(SevenZMethod.LZMA2))
            )
            val entry = SevenZArchiveEntry()
            entry.name = "big.bin"
            entry.size = big.size.toLong()
            archive.putArchiveEntry(entry)
            archive.write(big)
            archive.closeArchiveEntry()
        }
        val reader = localArchiveReader(LocalArchiveFormat.SEVEN_Z)
        var polls = 0
        val out = ByteArrayOutputStream()
        try {
            reader.extract(file, 0, out) { ++polls > 3 }
            fail("expected CancellationException from the abort probe")
        } catch (expected: kotlinx.coroutines.CancellationException) {
            // The contract: cancellation, never a typed corruption failure
            // and never a silent truncation.
        }
        assertTrue("probe must have been polled", polls > 3)
        assertTrue(
            "copy must stop far short of the entry's ${big.size} bytes (wrote ${out.size()})",
            out.size() < big.size / 2
        )
    }

    @Test
    fun `seven z empty entry lists as zero bytes and real entries keep their size`() {
        // Same library provenance as the remote reader's pin: an
        // empty-stream entry is setSize(0) by Commons Compress itself.
        val entries = listOf(
            "empty.lib" to ByteArray(0),
            "real.lib" to "real bytes".toByteArray()
        )
        val file = buildSevenZ(entries)
        val listing = localArchiveReader(LocalArchiveFormat.SEVEN_Z).list(file)
        assertEquals(listOf(0L, 10L), listing.map { it.sizeBytes })
    }
}
