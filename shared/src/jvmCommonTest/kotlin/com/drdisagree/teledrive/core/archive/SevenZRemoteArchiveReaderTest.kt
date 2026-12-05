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
        // The documented ZipEntryInfo mapping for the 7z backend: CRC and
        // header offset unused (0), method is the extractable sentinel,
        // nothing reports encrypted. vc209: compressedBytes is now the
        // real packed size (see the packed-size tests below) — this COPY
        // fixture stores entries uncompressed, so every streamed entry's
        // packed size equals its unpacked size and the directory's is 0.
        assertTrue(
            listing.all {
                it.crc32 == 0L && it.localHeaderOffset == 0L &&
                    it.method == 0 && !it.isEncrypted
            }
        )
        assertEquals(0L, listing[0].compressedBytes)
        assertTrue(
            listing.drop(1).all { it.compressedBytes == it.sizeBytes }
        )
        assertEquals(
            listing.sumOf { it.sizeBytes },
            listing.sumOf { it.compressedBytes }
        )
    }

    // ---- vc209: packed (compressed) sizes ----

    @Test
    fun `non-solid lzma2 listing carries real per-entry packed sizes`() = runBlocking {
        // SevenZOutputFile writes one folder per entry, so each entry's
        // packed size is its folder's exact pack-stream size: positive,
        // smaller than the unpacked size for compressible content, and
        // the listing sum is the archive's true packed total.
        val bytes = build7z(
            listOf("x.txt" to first, "y.bin" to second, "z.txt" to third),
            method = SevenZMethod.LZMA2
        )
        val listing = SevenZRemoteArchiveReader(CountingSource(bytes)).entries()
        assertTrue(
            "packed sizes were ${listing.map { it.compressedBytes }}",
            listing.all { it.compressedBytes > 0L }
        )
        // The large patterned entry compresses well below its unpacked
        // size (a tiny entry's packed size can legitimately exceed it —
        // LZMA2 framing overhead — so the comparison uses the big entry).
        assertTrue(listing[1].compressedBytes < listing[1].sizeBytes)
        // The stored archive's data section is exactly the packed total
        // plus header bytes — the sum can never exceed the file itself.
        val packedTotal = listing.sumOf { it.compressedBytes }
        assertTrue(packedTotal < bytes.size.toLong())
    }

    @Test
    fun `solid listing packed shares sum exactly to the folder packed total`() =
        runBlocking {
            // The solid CLI fixture has ONE folder with packSizes [301]
            // (verified against commons-compress 1.28.0's parsed header):
            // the four streamed entries' shares must sum to exactly 301,
            // the directory (no stream) gets 0, and every streamed entry
            // with content gets a positive share.
            val listing = SevenZRemoteArchiveReader(CountingSource(solidFixture())).entries()
            assertEquals(301L, listing.sumOf { it.compressedBytes })
            assertEquals(0L, listing[0].compressedBytes)
            // The 6,000-byte entry dominates the block, so it takes nearly
            // the whole share; tiny entries may honestly round to 0.
            assertTrue(listing[3].compressedBytes > 250L)
            assertTrue(listing.drop(1).all { it.compressedBytes >= 0L })
        }

    @Test
    fun `packed attribution gives a single-entry folder its exact total`() {
        val attributed = attributeSevenZPackedSizes(
            folderPackedSizes = listOf(39L, 91L, 5L),
            entryFolderIndices = listOf(0, 1, 2),
            entrySizes = listOf(35L, 100_000L, 1L),
            entryHasStream = listOf(true, true, true)
        )
        assertEquals(listOf(39L, 91L, 5L), attributed)
    }

    @Test
    fun `packed attribution distributes a solid folder proportionally and exactly`() {
        // Sizes 18/5/6000/3 (the solid fixture's streamed entries) over a
        // large packed total: shares are proportional, the largest entry
        // takes the largest share, and the sum is exact to the byte.
        val attributed = attributeSevenZPackedSizes(
            folderPackedSizes = listOf(3_010_000L),
            entryFolderIndices = listOf(-1, 0, 0, 0, 0),
            entrySizes = listOf(0L, 18L, 5L, 6_000L, 3L),
            entryHasStream = listOf(false, true, true, true, true)
        )
        assertEquals(3_010_000L, attributed.sum())
        assertEquals(0L, attributed[0])
        assertTrue(attributed[3] > attributed[1])
        assertTrue(attributed[1] > attributed[2])
        assertTrue(attributed.drop(1).all { it > 0L })
    }

    @Test
    fun `packed attribution keeps the sum invariant for zero-size and streamless entries`() {
        // All streamed entries zero-size: the first streamed entry takes
        // the folder total so a summing UI still shows the true total.
        val zeroSizes = attributeSevenZPackedSizes(
            folderPackedSizes = listOf(50L),
            entryFolderIndices = listOf(0, 0),
            entrySizes = listOf(0L, 0L),
            entryHasStream = listOf(true, true)
        )
        assertEquals(listOf(50L, 0L), zeroSizes)
        // No streamed entries / out-of-range folders: everything stays 0.
        val none = attributeSevenZPackedSizes(
            folderPackedSizes = listOf(50L),
            entryFolderIndices = listOf(7, -1),
            entrySizes = listOf(10L, 10L),
            entryHasStream = listOf(true, false)
        )
        assertEquals(listOf(0L, 0L), none)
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

    // ---- vc191 (S10): solid archives + imperfect ranged sources ----
    //
    // The vc189 fixtures above are all NON-solid: SevenZOutputFile writes one
    // folder per entry (verified with the 7-Zip CLI: 3 entries -> Solid = -,
    // Blocks = 3), so the layout every real `7z a` produces — ONE solid
    // LZMA2 block shared by all entries — was never exercised, and the fake
    // sources never misbehave the way the Telegram source can (TDLib's
    // ReadFilePart errors when the requested bytes are not available yet;
    // the byte source can then answer a read empty, or let the transport
    // failure escape after its own single retry). The fixtures below are
    // real 7-Zip-CLI archives embedded as Base64 (the thumbnail test's
    // precedent), and the flaky sources model those two imperfections.

    /** A byte source with Telegram-like imperfections, keyed by position. */
    private class FlakySource(
        private val bytes: ByteArray,
        private val mode: Mode
    ) : MediaByteSource {
        enum class Mode { EMPTY_FIRST, THROW_FIRST, SHORT, ALWAYS_EMPTY }

        private val attempts = mutableMapOf<Long, Int>()

        override suspend fun size(): Long = bytes.size.toLong()

        override suspend fun read(position: Long, count: Int): ByteArray {
            val attempt = attempts.merge(position, 1, Int::plus)!!
            when (mode) {
                Mode.ALWAYS_EMPTY -> return ByteArray(0)
                Mode.EMPTY_FIRST -> if (attempt == 1) return ByteArray(0)
                Mode.THROW_FIRST -> if (attempt == 1) {
                    throw RuntimeException(
                        "TelegramException 400: File is not inside the cache"
                    )
                }
                Mode.SHORT -> {
                    if (position >= bytes.size) return ByteArray(0)
                    val capped = minOf(count, SHORT_READ_CAP)
                    return bytes.copyOfRange(
                        position.toInt(),
                        minOf(position + capped, bytes.size.toLong()).toInt()
                    )
                }
            }
            if (position >= bytes.size) return ByteArray(0)
            return bytes.copyOfRange(
                position.toInt(),
                minOf(position + count, bytes.size.toLong()).toInt()
            )
        }

        override fun close() = Unit

        private companion object {
            const val SHORT_READ_CAP: Int = 997
        }
    }

    // ---- vc200: the memory-limit ladder + the 0 B listing investigation ----

    @Test
    fun `ladder rungs are pinned at 128 256 512 1024 and 1536 mib`() {
        // PLANTED FAILURE: dropping the ceiling back to a single fixed
        // 128 MiB rung (the pre-vc200 behaviour) fails every line here,
        // and so does restoring the vc200 512 MiB ceiling (the vc205
        // report-84 failure: a deliberate open refused by OUR estimate
        // ceiling for a dictionary the 7z format itself allows).
        assertEquals(
            listOf(128 * 1024, 256 * 1024, 512 * 1024, 1024 * 1024, 1536 * 1024),
            SevenZMemoryLimitLadder.LIMITS_KIB
        )
        assertEquals(
            SevenZRemoteArchiveReader.MAX_MEMORY_LIMIT_KIB,
            SevenZMemoryLimitLadder.FIRST_LIMIT_KIB
        )
        assertEquals(1536 * 1024, SevenZMemoryLimitLadder.MAX_LIMIT_KIB)
    }

    @Test
    fun `ladder climbs one rung at a time when the need is unknown`() {
        assertEquals(256 * 1024, SevenZMemoryLimitLadder.nextLimitKiB(128 * 1024))
        assertEquals(512 * 1024, SevenZMemoryLimitLadder.nextLimitKiB(256 * 1024))
        assertEquals(1024 * 1024, SevenZMemoryLimitLadder.nextLimitKiB(512 * 1024))
        assertEquals(1536 * 1024, SevenZMemoryLimitLadder.nextLimitKiB(1024 * 1024))
        assertEquals(null, SevenZMemoryLimitLadder.nextLimitKiB(1536 * 1024))
    }

    @Test
    fun `ladder jumps straight to the rung covering the reported need`() {
        // The decoder's MemoryLimitException names its estimate: a
        // ~200 MiB need at the 128 rung lands on 256, a ~300 MiB need on
        // 512 — no rung is wasted re-asking a question already answered.
        assertEquals(
            256 * 1024,
            SevenZMemoryLimitLadder.nextLimitKiB(128 * 1024, memoryNeededKiB = 200L * 1024)
        )
        assertEquals(
            512 * 1024,
            SevenZMemoryLimitLadder.nextLimitKiB(128 * 1024, memoryNeededKiB = 300L * 1024)
        )
        // vc205: a ~600 MiB need — above the old 512 MiB ceiling, the
        // report-84 shape — lands on the 1024 rung, not on refusal.
        assertEquals(
            1024 * 1024,
            SevenZMemoryLimitLadder.nextLimitKiB(128 * 1024, memoryNeededKiB = 600L * 1024)
        )
        // A need above the deliberate ceiling exhausts the ladder immediately.
        assertEquals(
            null,
            SevenZMemoryLimitLadder.nextLimitKiB(128 * 1024, memoryNeededKiB = 2048L * 1024)
        )
    }

    @Test
    fun `deliberate ladder opens above the old 512 mib ceiling - fake opener`() {
        // vc205 (report 84 note 4): a deliberate open whose dictionary
        // need is ~600 MiB — refused outright by the vc200 ladder — must
        // climb past 512 and open at the rung covering the need. The fake
        // opener reproduces the library's exact failure shape (a
        // MemoryLimitException naming its need, thrown before any
        // output), as in the vc200 ladder tests above.
        val attempted = mutableListOf<Int>()
        val result = SevenZMemoryLimitLadder.withRetryBlocking { limitKiB ->
            attempted += limitKiB
            if (limitKiB < 1024 * 1024) {
                throw org.apache.commons.compress.MemoryLimitException(600L * 1024, limitKiB)
            }
            "opened"
        }
        assertEquals("opened", result)
        assertEquals(listOf(128 * 1024, 1024 * 1024), attempted)
    }

    @Test
    fun `suspending deliberate ladder climbs above 512 mib for the remote reader shape`() =
        runBlocking {
            val attempted = mutableListOf<Int>()
            val result = SevenZMemoryLimitLadder.withRetry { limitKiB ->
                attempted += limitKiB
                if (limitKiB < 1024 * 1024) {
                    throw org.apache.commons.compress.MemoryLimitException(900L * 1024, limitKiB)
                }
                "opened"
            }
            assertEquals("opened", result)
            assertEquals(listOf(128 * 1024, 1024 * 1024), attempted)
        }

    @Test
    fun `a need above the deliberate ceiling still refuses with the honest memory message`() {
        // vc205: the ceiling moved, it did not disappear. A ~2 GiB need
        // (an LZMA1 folder can record a dictionary this large; LZMA2
        // cannot) is above the 1536 MiB deliberate bound: the ladder must
        // not burn rungs re-asking, and the failure the callers classify
        // must still be the memory-limit one with its honest message.
        val attempted = mutableListOf<Int>()
        try {
            SevenZMemoryLimitLadder.withRetryBlocking { limitKiB ->
                attempted += limitKiB
                throw org.apache.commons.compress.MemoryLimitException(2048L * 1024, limitKiB)
            }
            fail("expected MemoryLimitException")
        } catch (expected: org.apache.commons.compress.MemoryLimitException) {
            assertEquals(listOf(128 * 1024), attempted)
            val message = sevenZFailureMessage(expected, opening = false)
            assertTrue("message was: $message", message.contains("more memory"))
            assertTrue("message was: $message", message.contains("full archiver"))
        }
    }

    @Test
    fun `ladder retry opens at the next rung and succeeds - fake opener`() {
        // Fixture note (stated plainly, per the vc200 brief): no 7z CLI
        // exists in this harness and building a REAL archive whose LZMA
        // dictionary exceeds 128 MiB would need the encoder to allocate a
        // >128 MiB dictionary (plus its far larger encoder tables) in the
        // test JVM, so the ladder is proven here against a fake opener
        // that reproduces the library's exact failure shape — a
        // MemoryLimitException naming its need, thrown before any output —
        // which is the shape LZMA/LZMA2 decoder construction throws.
        val attempted = mutableListOf<Int>()
        val result = SevenZMemoryLimitLadder.withRetryBlocking { limitKiB ->
            attempted += limitKiB
            if (limitKiB < 256 * 1024) {
                throw org.apache.commons.compress.MemoryLimitException(200L * 1024, limitKiB)
            }
            "opened"
        }
        assertEquals("opened", result)
        assertEquals(listOf(128 * 1024, 256 * 1024), attempted)
    }

    @Test
    fun `ladder retry rethrows the memory failure once the ceiling is reached`() {
        val attempted = mutableListOf<Int>()
        try {
            SevenZMemoryLimitLadder.withRetryBlocking { limitKiB ->
                attempted += limitKiB
                throw org.apache.commons.compress.MemoryLimitException(2048L * 1024, limitKiB)
            }
            fail("expected MemoryLimitException")
        } catch (expected: org.apache.commons.compress.MemoryLimitException) {
            // The reported need (2 GiB) is above the vc205 deliberate
            // ceiling: the ladder must not burn rungs re-asking — one
            // attempt, then the honest failure the callers map to the
            // memory-limit message.
            assertEquals(listOf(128 * 1024), attempted)
        }
    }

    @Test
    fun `ladder never retries archive exceptions or other failures`() {
        var archiveAttempts = 0
        try {
            SevenZMemoryLimitLadder.withRetryBlocking {
                archiveAttempts++
                throw ArchiveException(ArchiveErrorKind.CORRUPT, "nope")
            }
            fail("expected ArchiveException")
        } catch (expected: ArchiveException) {
            assertEquals(1, archiveAttempts)
        }
        var ioAttempts = 0
        try {
            SevenZMemoryLimitLadder.withRetryBlocking {
                ioAttempts++
                throw java.io.IOException("disk gone")
            }
            fail("expected IOException")
        } catch (expected: java.io.IOException) {
            assertEquals(1, ioAttempts)
        }
    }

    @Test
    fun `suspending ladder retry climbs for the remote reader shape`() = runBlocking {
        val attempted = mutableListOf<Int>()
        val result = SevenZMemoryLimitLadder.withRetry { limitKiB ->
            attempted += limitKiB
            if (attempted.size == 1) {
                throw java.io.IOException(
                    "wrapped",
                    org.apache.commons.compress.MemoryLimitException(400L * 1024, limitKiB)
                )
            }
            attempted.size
        }
        // A WRAPPED MemoryLimitException is still found in the chain, and
        // its 400 MiB need jumps the second attempt straight to 512.
        assertEquals(2, result)
        assertEquals(listOf(128 * 1024, 512 * 1024), attempted)
    }

    @Test
    fun `capped ladder never climbs past the caller cap - thumbnail shape`() {
        // vc202 (7z thumbnail crash): a thumbnail extraction runs the
        // ladder CAPPED at the first rung, so a large-dictionary archive
        // can fail one thumbnail honestly but can never make the thumbnail
        // path allocate a 256/512 MiB-estimate decoder. The fake opener
        // reproduces the library's failure shape (see the vc200 test).
        val attempted = mutableListOf<Int>()
        try {
            SevenZMemoryLimitLadder.withRetryBlocking(maxLimitKiB = 128 * 1024) { limitKiB ->
                attempted += limitKiB
                throw org.apache.commons.compress.MemoryLimitException(200L * 1024, limitKiB)
            }
            fail("expected MemoryLimitException")
        } catch (expected: org.apache.commons.compress.MemoryLimitException) {
            assertEquals(listOf(128 * 1024), attempted)
        }
    }

    @Test
    fun `capped ladder still climbs within the cap`() {
        val attempted = mutableListOf<Int>()
        val result = SevenZMemoryLimitLadder.withRetryBlocking(maxLimitKiB = 256 * 1024) { limitKiB ->
            attempted += limitKiB
            if (limitKiB < 256 * 1024) {
                throw org.apache.commons.compress.MemoryLimitException(200L * 1024, limitKiB)
            }
            "opened"
        }
        assertEquals("opened", result)
        assertEquals(listOf(128 * 1024, 256 * 1024), attempted)
    }

    @Test
    fun `thumbnail cap is unchanged by the vc205 deliberate ceiling raise`() {
        // vc205: raising the DELIBERATE ceiling must not move the
        // thumbnail path. Its cap is still the first rung, and a capped
        // run faced with the report-84 need (~600 MiB) still stops after
        // the single capped attempt — an unprompted batch never climbs
        // into large-dictionary allocations.
        assertEquals(
            SevenZMemoryLimitLadder.FIRST_LIMIT_KIB,
            ArchiveEntryThumbnailPolicy.THUMBNAIL_SEVENZ_MEMORY_LIMIT_KIB
        )
        val attempted = mutableListOf<Int>()
        try {
            SevenZMemoryLimitLadder.withRetryBlocking(
                maxLimitKiB = ArchiveEntryThumbnailPolicy.THUMBNAIL_SEVENZ_MEMORY_LIMIT_KIB
            ) { limitKiB ->
                attempted += limitKiB
                throw org.apache.commons.compress.MemoryLimitException(600L * 1024, limitKiB)
            }
            fail("expected MemoryLimitException")
        } catch (expected: org.apache.commons.compress.MemoryLimitException) {
            assertEquals(listOf(128 * 1024), attempted)
        }
    }

    @Test
    fun `empty-stream entries list as zero bytes while streamed entries keep real sizes`() =
        runBlocking {
            // The vc200 0 B investigation pin: Commons Compress assigns a
            // size only to entries the header flags as having a stream —
            // an empty file (empty-stream) is setSize(0) BY THE LIBRARY,
            // and the reader's mapping faithfully carries both. A reader
            // "fix" that invented sizes here would break extraction's
            // produced-length check.
            val bytes = build7z(
                listOf("empty.lib" to ByteArray(0), "real.lib" to first),
                method = SevenZMethod.COPY
            )
            val listing = SevenZRemoteArchiveReader(CountingSource(bytes)).entries()
            assertEquals(listOf("empty.lib", "real.lib"), listing.map { it.name })
            assertEquals(0L, listing[0].sizeBytes)
            assertEquals(first.size.toLong(), listing[1].sizeBytes)
            // And the streamed entry still extracts byte-identically.
            val reader = SevenZRemoteArchiveReader(CountingSource(bytes))
            assertArrayEquals(first, extract(reader, 1))
        }

    @Test
    fun `solid fixture listing carries the real recorded sizes`() = runBlocking {
        val listing = SevenZRemoteArchiveReader(CountingSource(solidFixture())).entries()
        assertEquals(
            listOf(0L, 18L, 5L, 6_000L, 3L),
            listing.map { it.sizeBytes }
        )
    }

    /**
     * A real SOLID archive from the 7-Zip CLI (`7zz a -m0=LZMA2`, one block):
     * dir/, a.txt ("first file content"), c.txt ("third"),
     * dir/b.bin (6,000 bytes, (i*7)%251), dup.txt ("one").
     */
    private fun solidFixture(): ByteArray =
        java.util.Base64.getDecoder().decode(SOLID_LZMA2_BASE64)

    /** The same entries as [solidFixture], compressed with PPMd instead. */
    private fun ppmdFixture(): ByteArray =
        java.util.Base64.getDecoder().decode(PPMD_BASE64)

    private fun solidMiddle(): ByteArray = ByteArray(6_000) { (it * 7 % 251).toByte() }

    @Test
    fun `solid lzma2 archive lists and extracts first middle and last byte-identically`() =
        runBlocking {
            val reader = SevenZRemoteArchiveReader(CountingSource(solidFixture()))
            val listing = reader.entries()
            assertEquals(
                listOf("dir", "a.txt", "c.txt", "dir/b.bin", "dup.txt"),
                listing.map { it.name }
            )
            assertTrue(listing[0].isDirectory)
            assertArrayEquals("first file content".toByteArray(), extract(reader, 1))
            assertArrayEquals("third".toByteArray(), extract(reader, 2))
            assertArrayEquals(solidMiddle(), extract(reader, 3))
            assertArrayEquals("one".toByteArray(), extract(reader, 4))
        }

    @Test
    fun `solid archive extracts through a source whose first read at each position is empty`() =
        runBlocking {
            // Pre-fix this fails: the channel mapped the empty answer to EOF
            // and the decoder died with the generic "could not be extracted".
            val reader = SevenZRemoteArchiveReader(
                FlakySource(solidFixture(), FlakySource.Mode.EMPTY_FIRST)
            )
            assertEquals(5, reader.entries().size)
            assertArrayEquals("first file content".toByteArray(), extract(reader, 1))
            assertArrayEquals(solidMiddle(), extract(reader, 3))
            assertArrayEquals("one".toByteArray(), extract(reader, 4))
        }

    @Test
    fun `solid archive extracts through a source whose first read at each position throws`() =
        runBlocking {
            val reader = SevenZRemoteArchiveReader(
                FlakySource(solidFixture(), FlakySource.Mode.THROW_FIRST)
            )
            assertEquals(5, reader.entries().size)
            assertArrayEquals(solidMiddle(), extract(reader, 3))
            assertArrayEquals("one".toByteArray(), extract(reader, 4))
        }

    @Test
    fun `solid archive extracts through a short-read source`() = runBlocking {
        val reader = SevenZRemoteArchiveReader(
            FlakySource(solidFixture(), FlakySource.Mode.SHORT)
        )
        assertArrayEquals(solidMiddle(), extract(reader, 3))
    }

    /** Runs [block] expecting an [ArchiveException] and returns it for message assertions. */
    private suspend fun captureArchiveException(block: suspend () -> Unit): ArchiveException {
        try {
            block()
        } catch (failure: ArchiveException) {
            return failure
        }
        fail("Expected ArchiveException")
        throw AssertionError("unreachable")
    }

    @Test
    fun `a source that never answers fails as an online read problem, not a format guess`() =
        runBlocking {
            val failure = captureArchiveException {
                SevenZRemoteArchiveReader(
                    FlakySource(solidFixture(), FlakySource.Mode.ALWAYS_EMPTY)
                ).entries()
            }
            assertEquals(ArchiveErrorKind.CORRUPT, failure.kind)
            assertTrue(failure.message!!.contains("online copy"))
            assertFalse(failure.message!!.contains("may be encrypted"))
        }

    @Test
    fun `ppmd entry fails with the unsupported method reason, not the generic guess`() =
        runBlocking {
            val reader = SevenZRemoteArchiveReader(CountingSource(ppmdFixture()))
            assertEquals(5, reader.entries().size)
            val failure = captureArchiveException { extract(reader, 1) }
            assertEquals(ArchiveErrorKind.CORRUPT, failure.kind)
            assertTrue(
                "message was: ${failure.message}",
                failure.message!!.contains("compression method this app cannot read")
            )
            assertFalse(failure.message!!.contains("may be encrypted"))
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

    // ---- vc203: entry-open Error containment (the vc202 force-close) ----

    /**
     * A byte source whose every read dies with [OutOfMemoryError] — the
     * shape of a large-dictionary decoder allocation failing on a phone
     * heap. OutOfMemoryError is an Error, NOT an Exception: pre-vc203
     * every catch on the entry-open path (reader, ladder, service, view
     * model) caught only Exception, so this escaped as a process kill.
     * These tests are the planted failure: against the pre-fix reader
     * they fail with the raw OutOfMemoryError escaping; with the fix the
     * failure lands as a typed ArchiveException naming memory.
     */
    private class OomSource : MediaByteSource {
        override suspend fun size(): Long = 1024L * 1024
        override suspend fun read(position: Long, count: Int): ByteArray =
            throw OutOfMemoryError("simulated: dictionary allocation failed")
        override fun close() = Unit
    }

    @Test
    fun `listing converts a decoder OutOfMemoryError into a typed failure`() {
        expectKind(ArchiveErrorKind.CORRUPT) {
            SevenZRemoteArchiveReader(OomSource()).entries()
        }
        val message = runBlocking {
            try {
                SevenZRemoteArchiveReader(OomSource()).entries()
                ""
            } catch (failure: ArchiveException) {
                failure.message ?: ""
            }
        }
        assertTrue("message should name memory: $message", message.contains("more memory"))
    }

    @Test
    fun `entry extract converts a decoder OutOfMemoryError into a typed failure`() {
        expectKind(ArchiveErrorKind.CORRUPT) {
            SevenZRemoteArchiveReader(OomSource()).extract(0, ByteArrayOutputStream())
        }
    }

    @Test
    fun `failure classifier names OutOfMemoryError as a memory failure`() {
        val message = sevenZFailureMessage(
            OutOfMemoryError("Failed to allocate a 268435472 byte allocation"),
            opening = false
        )
        assertTrue(message.contains("more memory"))
    }

    private companion object {
        // `7zz a -m0=LZMA2` over a.txt/dir/dup.txt/c.txt — Solid = +, Blocks = 1.
        const val SOLID_LZMA2_BASE64: String =
            "N3q8ryccAATYrNGKvAEAAAAAAAAjAAAAAAAAAAELJGHgF4kBJV0AMxpKrAxywc9JGeUFv8oZbYE7e61ecBHbs+rUTaDpIeYVhEGC8BmG9mSkibIkWDKukJFrt41dhlE99b/DlQPTIgWk7SGcunrvv+w+8hoGm6GhUr5iy9u7AOHKGziooEJiJEOCApQWEWGtR52Ilt06ScZlF/igyg4NegEbQ8GAmXagQyAG0yG5J/l0gnPbLyiNgVlNhGKmQK2Jts7JrBpCu+ON5EzKZw/X8YL27rVCbjj9YURv6XEbiv4YJDVm9SKKZSfFRSVbKABgT/GjHas3DpHL5FI28Ynr5DtaqrVTuEx11IdmU+2Nmpii6AdIwbfs79ak4NFQKnP/8egf9Cna79ioB3z5PONx9QdspI3YC+g6Bn/LJnujHXT62hp2JJYDomEkFv8AAACBMweuD9U40RhXJNP+s3AiCMv8CUERn2PanhsyE6s64n4cYOoJYrTahTa+wpE4Jbr20IZhmTU74jBrreg3loqQFY6KeisVGZ5PpoaQZISwVzYYCSruW1G1PEsEbGYrR28Ml69/7KctUvQYjLNHpXwryadiz9ABBWqZS6yf6E7A9NNGLpvAcAPzbqgAAAAXBoEtAQmAjwAHCwEAASMDAQEFXQAQAAAMgMoKAWkVm/oAAA=="

        // The same file set with `7zz a -m0=PPMd` — a method Commons Compress
        // cannot decode, for the true-reason error test.
        const val PPMD_BASE64: String =
            "N3q8ryccAAQeSdZy/gEAAAAAAAAjAAAAAAAAALv1tvgAZgVYJBVmpTF6TnvOqXVY0IYn2YptN8xNpLeHNo3loj7To4wGWnl3b13s1b9zKPRVO4EaIy0kJGNDJKK/l8PL06X4Uc7Y93a3ctH/E/xxbsvVShUAokVPRtIv3QtuYhi3Hs94p/XoebNsFeP+kRyiG/t2yD0pePLObVzfWOY65Uu1ioYI0tELDmj4sz6F/QO60aS5+ive5lnWvhP8m0pnmWRVgYfm46gF7WO8GgcGmGxyhCgQFI3hr4KrDdLKU1EMXJn6Hh57G4Z4psOhY1TzZ/9KQdkNJiNZzypPmHpuN+D6mLmm5DL5Q1/ohwtjkrNsOhz0mDs3+gaTsgIYOgZKqgaT4ZVlCJvbqshYxnDCSTaIo6PgtX3oRFcJiMiFWbM6Xm1hdhDh5eUFAkCf8oIDnP+P8vU0eS3nplNnWNBxIPL4AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAGNPiJbvRAAAACBMweuD9U6R4DXJNP+s34vmDJ4J7KCqQ/BqXcAsKMITjKEL8kpSHcsOPtALbYad3/2cqP77arpzruzNrUCy1FbYTsYC+PV+Fegi/MhGwFpLc3gLrDx1wZ1YdjEX6fF8Y+JGG/5kKxiZtbYmf/b7bK1npSEYPTheFvWUx5EmASkRFUwGowO9+DVqroAAAAXBoFvAQmAjwAHCwEAASMDAQEFXQAQAAAMgMoKAd4cWAMAAA=="
    }
}
