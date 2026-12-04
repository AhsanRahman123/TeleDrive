package com.drdisagree.teledrive.core.archive

import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.CRC32
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * vc206: the committed solid-block fixture (`solid-7z-fixture.7z` in the
 * test resources) through the PRODUCTION local 7z reader.
 *
 * The fixture was built with the 7-Zip CLI (`7zz a -ms=on -m0=LZMA2`):
 * a `src` folder entry, 384 filler files of 4 MiB each and
 * `src/zz-readme.txt` — all 386 entries in ONE solid block (verified
 * with `7zz l -slt`: every entry reports Block = 0), ~1.5 GiB unpacked
 * behind a 3.4 MB archive. A real solid fixture cannot be generated
 * in-test: Commons Compress' SevenZOutputFile writes one folder per
 * entry (its 1.28 source writes one writeFolder per entry; a listing
 * of a writer-built archive confirms Block = 0, 1, 2, …), so a
 * writer-built "solid" fixture silently tests nothing about solid
 * blocks — the exact trap this resource exists to avoid.
 *
 * The readme sits LAST in the block, so extracting it through the
 * reader decompresses-and-discards the whole ~1.5 GiB prefix first —
 * the cost shape of Pranto's field archive (README.md inside a 167 MB
 * solid 7z). These tests pin the reader's correctness on that shape;
 * the responsiveness contract on top of it is
 * SevenZEntryOpenResponsivenessTest's.
 */
class SolidSevenZFixtureTest {

    @get:Rule
    val folder = TemporaryFolder()

    private fun fixtureFile(): File {
        val target = File(folder.root, "solid-7z-fixture.7z")
        val stream = javaClass.getResourceAsStream("/solid-7z-fixture.7z")
            ?: error("solid-7z-fixture.7z missing from test resources")
        stream.use { input -> target.outputStream().use { input.copyTo(it) } }
        return target
    }

    private fun extract(reader: LocalArchiveReader, file: File, index: Int): ByteArray {
        val out = ByteArrayOutputStream()
        reader.extract(file, index, out)
        return out.toByteArray()
    }

    @Test
    fun `the fixture lists every entry with the readme last`() {
        val listing = localArchiveReader(LocalArchiveFormat.SEVEN_Z).list(fixtureFile())
        assertEquals(386, listing.size)
        assertEquals("src", listing.first().name)
        assertTrue(listing.first().isDirectory)
        assertEquals("src/zz-readme.txt", listing.last().name)
        assertEquals(4_194_304L, listing[1].sizeBytes)
    }

    @Test
    fun `the entry behind the whole solid block extracts its exact bytes`() {
        val file = fixtureFile()
        val reader = localArchiveReader(LocalArchiveFormat.SEVEN_Z)
        val listing = reader.list(file)
        val text = String(extract(reader, file, listing.lastIndex), Charsets.UTF_8)
        assertEquals(
            "# TeleDrive Project\n\nvc206 solid 7z gate fixture readme.\nUNIQUE-MARKER-206\n",
            text
        )
    }

    @Test
    fun `a filler entry extracts its recorded size and content crc`() {
        val file = fixtureFile()
        val reader = localArchiveReader(LocalArchiveFormat.SEVEN_Z)
        val bytes = extract(reader, file, 1)
        assertEquals(4_194_304, bytes.size)
        val crc = CRC32()
        crc.update(bytes)
        // The fixture's file-0000.txt CRC32, measured at generation time;
        // the fixture is committed, so this is a fact about the resource.
        assertEquals(0x828cd99b, crc.value)
    }
}
