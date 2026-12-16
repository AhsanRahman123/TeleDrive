package com.drdisagree.teledrive.core.archive

import org.apache.commons.compress.archivers.sevenz.SevenZArchiveEntry
import org.apache.commons.compress.archivers.sevenz.SevenZMethod
import org.apache.commons.compress.archivers.sevenz.SevenZMethodConfiguration
import org.apache.commons.compress.archivers.sevenz.SevenZOutputFile
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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

        // vc240 item 16: plain TAR stored size == entry size, not 0.
        assertEquals(listing.map { it.sizeBytes }, listing.map { it.compressedBytes })
        assertFalse(reader.listListing(file).truncated)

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
        // vc240 item 16: compressed TAR packed size is unknown (0).
        assertTrue(reader.list(file).all { it.compressedBytes == 0L })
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
        // vc241: local ZIP/CBZ are extractable local formats now.
        assertEquals(LocalArchiveFormat.ZIP, LocalArchiveFormat.fromMimeType("application/zip"))
        assertEquals(
            LocalArchiveFormat.CBZ,
            LocalArchiveFormat.fromMimeType("application/vnd.comicbook+zip")
        )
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
            reader.extract(file, 0, out, shouldAbort = { ++polls > 3 })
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

    // ---- vc210: packed (compressed) sizes on the local path ----
    //
    // The local reader hard-coded compressedBytes = 0 until vc210, so an
    // on-device 7z showed "0 B" per entry and "0 B packed" in the header
    // while the same archive browsed remotely (vc209) showed real sizes.
    // The fix uses the SHARED recovery in :shared (sevenZPackedSizes) —
    // these pins mirror the remote reader's vc209 packed-size tests.

    @Test
    fun `seven z copy listing carries packed sizes equal to unpacked sizes`() {
        // SevenZOutputFile writes one folder per entry and COPY stores
        // bytes uncompressed, so every streamed entry's packed size is
        // exactly its unpacked size (the remote reader's COPY pin).
        val entries = listOf(
            "page1.jpg" to byteArrayOf(10, 20),
            "page1.jpg" to byteArrayOf(30, 40, 50),
            "notes.txt" to "text".toByteArray()
        )
        val file = buildSevenZ(entries)
        val listing = localArchiveReader(LocalArchiveFormat.SEVEN_Z).list(file)
        assertEquals(entries.map { it.second.size.toLong() }, listing.map { it.compressedBytes })
        assertEquals(
            listing.sumOf { it.sizeBytes },
            listing.sumOf { it.compressedBytes }
        )
    }

    @Test
    fun `seven z lzma2 listing carries real per-entry packed sizes`() {
        val file = File.createTempFile("local-archive-reader-packed-", ".7z")
        file.deleteOnExit()
        val entries = listOf(
            "x.txt" to "first file content".toByteArray(),
            "y.bin" to ByteArray(300_000) { (it % 251).toByte() },
            "z.txt" to "third".toByteArray()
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
        val listing = localArchiveReader(LocalArchiveFormat.SEVEN_Z).list(file)
        assertTrue(
            "packed sizes were ${listing.map { it.compressedBytes }}",
            listing.all { it.compressedBytes > 0L }
        )
        // The large patterned entry compresses well below its unpacked
        // size (a tiny entry's packed size can legitimately exceed it —
        // LZMA2 framing overhead — so the comparison uses the big entry).
        assertTrue(listing[1].compressedBytes < listing[1].sizeBytes)
        // Header-total semantics: the UI header sums entry packed sizes,
        // and that sum is the archive's packed total — it can never
        // exceed the archive file itself.
        assertTrue(listing.sumOf { it.compressedBytes } < file.length())
    }

    @Test
    fun `seven z solid listing packed shares sum exactly to the folder packed total`() {
        // The same real SOLID CLI fixture the remote reader pins: ONE
        // folder with packSizes [301] (verified against commons-compress
        // 1.28.0's parsed header) shared by four streamed entries — the
        // shares must sum to exactly 301, the directory (no stream) gets
        // 0, and extraction through the local reader is unchanged.
        val file = tempFile(".7z", solidFixture())
        val reader = localArchiveReader(LocalArchiveFormat.SEVEN_Z)
        val listing = reader.list(file)
        assertEquals(
            listOf("dir", "a.txt", "c.txt", "dir/b.bin", "dup.txt"),
            listing.map { it.name }
        )
        assertEquals(301L, listing.sumOf { it.compressedBytes })
        assertEquals(0L, listing[0].compressedBytes)
        // The 6,000-byte entry dominates the block, so it takes nearly
        // the whole share; tiny entries may honestly round to 0.
        assertTrue(listing[3].compressedBytes > 250L)
        assertTrue(listing.drop(1).all { it.compressedBytes >= 0L })
        // Packed-size reporting changed; extraction did not.
        assertEquals("first file content", String(extractToBytes(reader, file, 1)))
        assertTrue(
            ByteArray(6_000) { (it * 7 % 251).toByte() }
                .contentEquals(extractToBytes(reader, file, 3))
        )
    }

    @Test
    fun `seven z empty-stream entry carries zero packed size while a streamed entry carries its own`() {
        val entries = listOf(
            "empty.lib" to ByteArray(0),
            "real.lib" to "real bytes".toByteArray()
        )
        val file = buildSevenZ(entries)
        val listing = localArchiveReader(LocalArchiveFormat.SEVEN_Z).list(file)
        assertEquals(listOf(0L, 10L), listing.map { it.compressedBytes })
    }

    /**
     * A real SOLID archive from the 7-Zip CLI (`7zz a -m0=LZMA2`, one
     * block) — the same Base64 fixture as SevenZRemoteArchiveReaderTest:
     * dir/, a.txt ("first file content"), c.txt ("third"),
     * dir/b.bin (6,000 bytes, (i*7)%251), dup.txt ("one").
     */
    private fun solidFixture(): ByteArray =
        java.util.Base64.getDecoder().decode(SOLID_LZMA2_BASE64)

    private companion object {
        const val SOLID_LZMA2_BASE64: String =
            "N3q8ryccAATYrNGKvAEAAAAAAAAjAAAAAAAAAAELJGHgF4kBJV0AMxpKrAxywc9JGeUFv8oZbYE7e61ecBHbs+rUTaDpIeYVhEGC8BmG9mSkibIkWDKukJFrt41dhlE99b/DlQPTIgWk7SGcunrvv+w+8hoGm6GhUr5iy9u7AOHKGziooEJiJEOCApQWEWGtR52Ilt06ScZlF/igyg4NegEbQ8GAmXagQyAG0yG5J/l0gnPbLyiNgVlNhGKmQK2Jts7JrBpCu+ON5EzKZw/X8YL27rVCbjj9YURv6XEbiv4YJDVm9SKKZSfFRSVbKABgT/GjHas3DpHL5FI28Ynr5DtaqrVTuEx11IdmU+2Nmpii6AdIwbfs79ak4NFQKnP/8egf9Cna79ioB3z5PONx9QdspI3YC+g6Bn/LJnujHXT62hp2JJYDomEkFv8AAACBMweuD9U40RhXJNP+s3AiCMv8CUERn2PanhsyE6s64n4cYOoJYrTahTa+wpE4Jbr20IZhmTU74jBrreg3loqQFY6KeisVGZ5PpoaQZISwVzYYCSruW1G1PEsEbGYrR28Ml69/7KctUvQYjLNHpXwryadiz9ABBWqZS6yf6E7A9NNGLpvAcAPzbqgAAAAXBoEtAQmAjwAHCwEAASMDAQEFXQAQAAAMgMoKAWkVm/oAAA=="
    }

    @Test
    fun `tar listing past the cap reports truncated`() {
        val many = (0..TarLocalArchiveReader.MAX_TAR_ENTRIES).map {
            "f$it.txt" to byteArrayOf(1)
        }
        val file = tempFile(".tar", buildTar(compress = false, many))
        val listing = localArchiveReader(LocalArchiveFormat.TAR).listListing(file)
        assertEquals(TarLocalArchiveReader.MAX_TAR_ENTRIES, listing.entries.size)
        assertTrue(listing.truncated)
    }

    // ---- vc241: local ZIP/CBZ rows were dead; the reader behind them ----

    private fun buildZip(entries: List<Pair<String, ByteArray>>): File {
        val file = File.createTempFile("local-archive-reader-", ".zip")
        file.deleteOnExit()
        java.util.zip.ZipOutputStream(file.outputStream()).use { zip ->
            for ((name, data) in entries) {
                zip.putNextEntry(java.util.zip.ZipEntry(name))
                zip.write(data)
                zip.closeEntry()
            }
        }
        return file
    }

    @Test
    fun `zip listing and extraction round trip with duplicate names and folders`() {
        val file = buildZip(
            listOf(
                "dir/" to ByteArray(0),
                "dir/readme.txt" to "hello".toByteArray(),
                "dup.bin" to byteArrayOf(1, 2, 3),
                "dup.bin" to byteArrayOf(9, 8, 7, 6),
                "../escape.txt" to "contained".toByteArray()
            )
        )
        val reader = localArchiveReader(LocalArchiveFormat.ZIP)
        val listing = reader.list(file)
        assertEquals(
            listOf("dir/", "dir/readme.txt", "dup.bin", "dup.bin", "../escape.txt"),
            listing.map { it.name }
        )
        assertTrue(listing[0].isDirectory)
        assertEquals("hello", String(extractToBytes(reader, file, 1)))
        assertTrue(byteArrayOf(1, 2, 3).contentEquals(extractToBytes(reader, file, 2)))
        assertTrue(byteArrayOf(9, 8, 7, 6).contentEquals(extractToBytes(reader, file, 3)))
        // Traversal name extracts as bytes to the caller's stream only;
        // destination containment is the download writer's sanitized path.
        assertEquals("contained", String(extractToBytes(reader, file, 4)))
        assertFalse(reader.listListing(file).truncated)
    }

    @Test
    fun `cbz uses the zip reader and empty zip lists empty`() {
        val empty = buildZip(emptyList())
        assertEquals(
            emptyList<Any>(),
            localArchiveReader(LocalArchiveFormat.CBZ).list(empty)
        )
        val comic = buildZip(listOf("001.jpg" to byteArrayOf(5, 6)))
        val reader = localArchiveReader(LocalArchiveFormat.CBZ)
        assertEquals(listOf("001.jpg"), reader.list(comic).map { it.name })
        assertTrue(byteArrayOf(5, 6).contentEquals(extractToBytes(reader, comic, 0)))
    }

    @Test
    fun `zip expected name guard refuses a changed archive instead of a neighbour`() {
        val file = buildZip(
            listOf("a.txt" to "a".toByteArray(), "b.txt" to "b".toByteArray())
        )
        val reader = localArchiveReader(LocalArchiveFormat.ZIP)
        try {
            reader.extract(
                file, 0, ByteArrayOutputStream(),
                expectedEntryName = "b.txt"
            )
            fail("expected identity refusal")
        } catch (expected: ArchiveException) {
            assertEquals(ArchiveErrorKind.ENTRY_NOT_FOUND, expected.kind)
        }
        // Matching name extracts normally.
        val out = ByteArrayOutputStream()
        reader.extract(file, 1, out, expectedEntryName = "b.txt")
        assertEquals("b", String(out.toByteArray()))
    }

    @Test
    fun `zip folder entry and out of range index refuse honestly`() {
        val file = buildZip(listOf("dir/" to ByteArray(0)))
        val reader = localArchiveReader(LocalArchiveFormat.ZIP)
        for (index in listOf(0, 5)) {
            try {
                extractToBytes(reader, file, index)
                fail("expected refusal for index $index")
            } catch (expected: ArchiveException) {
                assertEquals(ArchiveErrorKind.ENTRY_NOT_FOUND, expected.kind)
            }
        }
    }

    @Test
    fun `zip abort probe stops extraction as cancellation`() {
        val file = buildZip(listOf("big.bin" to ByteArray(200_000) { 7 }))
        val reader = localArchiveReader(LocalArchiveFormat.ZIP)
        try {
            reader.extract(
                file, 0, ByteArrayOutputStream(),
                shouldAbort = { true }
            )
            fail("expected cancellation")
        } catch (expected: kotlinx.coroutines.CancellationException) {
            // Cancellation, not corruption.
        }
    }

    @Test
    fun `password zip entry refuses with the password reason`() {
        val file = File.createTempFile("local-archive-reader-", ".zip")
        file.deleteOnExit()
        val params = net.lingala.zip4j.model.ZipParameters().apply {
            isEncryptFiles = true
            encryptionMethod = net.lingala.zip4j.model.enums.EncryptionMethod.AES
            fileNameInZip = "secret.txt"
        }
        net.lingala.zip4j.ZipFile(file, "pw".toCharArray()).use { zip ->
            zip.addStream("secret".toByteArray().inputStream(), params)
        }
        val reader = localArchiveReader(LocalArchiveFormat.ZIP)
        assertEquals(listOf("secret.txt"), reader.list(file).map { it.name })
        try {
            extractToBytes(reader, file, 0)
            fail("expected password refusal")
        } catch (expected: ArchiveException) {
            assertEquals(ArchiveErrorKind.ENCRYPTED_ENTRY, expected.kind)
            assertTrue(expected.message.orEmpty().contains("password-protected"))
        }
    }

    @Test
    fun `corrupt zip fails listing instead of returning garbage`() {
        val file = tempFile(".zip", "this is not a zip at all".toByteArray())
        try {
            localArchiveReader(LocalArchiveFormat.ZIP).list(file)
            fail("expected a listing failure")
        } catch (expected: ArchiveException) {
            assertEquals(ArchiveErrorKind.NOT_A_ZIP, expected.kind)
        }
    }
}
