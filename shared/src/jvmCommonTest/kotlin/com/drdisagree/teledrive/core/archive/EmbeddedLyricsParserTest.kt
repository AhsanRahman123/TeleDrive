package com.drdisagree.teledrive.core.archive

import java.io.ByteArrayOutputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * vc189 (Note 37 lyrics leg): the embedded-lyrics tag parser over the
 * partial range reader, plus the .lrc companion finder. Fixtures are
 * hand-built tag blocks for the three formats; every read goes through a
 * STORED range reader over the fixture bytes, exactly as the store serves
 * a real entry. A file with no lyrics frame/field/item must yield null —
 * the explicit "none" the store persists — never a guess.
 */
class EmbeddedLyricsParserTest {

    private fun readerFor(bytes: ByteArray): ZipEntryRangeReader = ZipEntryRangeReader(
        entrySizeBytes = bytes.size.toLong(),
        entryCompressedBytes = bytes.size.toLong(),
        method = ArchiveEntryThumbnailPolicy.METHOD_STORED,
        dataStart = 0,
        fetchBudgetBytes = ArchiveEntryThumbnailPolicy.PARTIAL_POSTER_FETCH_BUDGET_BYTES,
        rangeRead = { position, count ->
            if (position >= bytes.size) ByteArray(0)
            else bytes.copyOfRange(
                position.toInt(),
                minOf(position + count, bytes.size.toLong()).toInt()
            )
        }
    )

    // ---- ID3v2.4 USLT ----

    private fun id3v4WithUslt(lyrics: String): ByteArray {
        val textBytes = lyrics.toByteArray(Charsets.UTF_8)
        // USLT body: encoding 3 (UTF-8) + "eng" + empty descriptor + text.
        val body = byteArrayOf(3) + "eng".toByteArray(Charsets.US_ASCII) +
            byteArrayOf(0) + textBytes
        val frame = ByteArrayOutputStream().apply {
            write("USLT".toByteArray(Charsets.US_ASCII))
            // v2.4 frame size is synchsafe.
            val size = body.size
            write((size shr 21) and 0x7F); write((size shr 14) and 0x7F)
            write((size shr 7) and 0x7F); write(size and 0x7F)
            write(0); write(0) // flags
            write(body)
        }.toByteArray()
        val header = ByteArrayOutputStream().apply {
            write("ID3".toByteArray(Charsets.US_ASCII))
            write(4); write(0) // version 2.4
            write(0) // flags
            val size = frame.size
            write((size shr 21) and 0x7F); write((size shr 14) and 0x7F)
            write((size shr 7) and 0x7F); write(size and 0x7F)
        }.toByteArray()
        return header + frame + ByteArray(64) // trailing "audio" bytes
    }

    @Test
    fun `id3 uslt lyrics are extracted`() = runBlocking {
        val lyrics = "[00:01.00]Hello darkness\n[00:05.00]my old friend"
        assertEquals(lyrics, EmbeddedLyricsParser.extractLyrics(readerFor(id3v4WithUslt(lyrics))))
    }

    @Test
    fun `id3 without a uslt frame yields none`() = runBlocking {
        val bytes = id3v4WithUslt("x").copyOf(10) + ByteArray(32) // header only, no frames fit
        assertNull(EmbeddedLyricsParser.extractLyrics(readerFor(bytes)))
    }

    // ---- FLAC Vorbis comment ----

    private fun flacWithComment(entries: List<String>): ByteArray {
        val comment = ByteArrayOutputStream().apply {
            fun le32(value: Int) {
                write(value and 0xFF); write((value shr 8) and 0xFF)
                write((value shr 16) and 0xFF); write((value shr 24) and 0xFF)
            }
            val vendor = "test".toByteArray(Charsets.UTF_8)
            le32(vendor.size); write(vendor)
            le32(entries.size)
            for (entry in entries) {
                val bytes = entry.toByteArray(Charsets.UTF_8)
                le32(bytes.size); write(bytes)
            }
        }.toByteArray()
        val out = ByteArrayOutputStream().apply {
            write("fLaC".toByteArray(Charsets.US_ASCII))
            write(0x84) // last block, type 4 (vorbis comment)
            write((comment.size shr 16) and 0xFF)
            write((comment.size shr 8) and 0xFF)
            write(comment.size and 0xFF)
            write(comment)
            write(ByteArray(128)) // audio frames follow
        }
        return out.toByteArray()
    }

    @Test
    fun `flac vorbis lyrics field is extracted case-insensitively`() = runBlocking {
        val bytes = flacWithComment(listOf("TITLE=Song", "Lyrics=line one\nline two"))
        assertEquals("line one\nline two", EmbeddedLyricsParser.extractLyrics(readerFor(bytes)))
    }

    @Test
    fun `flac without a lyrics field yields none`() = runBlocking {
        val bytes = flacWithComment(listOf("TITLE=Song", "ARTIST=Someone"))
        assertNull(EmbeddedLyricsParser.extractLyrics(readerFor(bytes)))
    }

    // ---- MP4 ©lyr, with moov at the TAIL (mdat first) ----

    private fun box(type: String, content: ByteArray): ByteArray {
        val size = content.size + 8
        return ByteArrayOutputStream().apply {
            write((size shr 24) and 0xFF); write((size shr 16) and 0xFF)
            write((size shr 8) and 0xFF); write(size and 0xFF)
            write(type.toByteArray(Charsets.ISO_8859_1))
            write(content)
        }.toByteArray()
    }

    private fun mp4WithLyricsAtTail(lyrics: String): ByteArray {
        val dataAtom = box(
            "data",
            ByteArray(8) + lyrics.toByteArray(Charsets.UTF_8) // type/flags + locale, then text
        )
        val ilst = box("ilst", box("©lyr", dataAtom))
        val meta = box("meta", ByteArray(4) + ilst) // version/flags precede children
        val moov = box("moov", box("udta", meta))
        val ftyp = box("ftyp", "isom".toByteArray(Charsets.US_ASCII) + ByteArray(12))
        val mdat = box("mdat", ByteArray(4096))
        return ftyp + mdat + moov
    }

    @Test
    fun `mp4 clyr is found with moov at the tail`() = runBlocking {
        val bytes = mp4WithLyricsAtTail("tail-parked lyrics")
        val reader = readerFor(bytes)
        assertEquals("tail-parked lyrics", EmbeddedLyricsParser.extractLyrics(reader))
        // The tail park costs header skips + the moov range only — the
        // 4 KiB mdat is skipped by arithmetic, never read.
        assertTrue(reader.fetchedBytes < bytes.size.toLong())
    }

    @Test
    fun `unrecognised bytes yield none`() = runBlocking {
        assertNull(EmbeddedLyricsParser.extractLyrics(readerFor(ByteArray(256) { 7 })))
        assertNull(EmbeddedLyricsParser.extractLyrics(readerFor(ByteArray(0))))
    }

    // ---- vc200 Item 3: tag identity over the same ranged reads ----

    private fun id3v4WithIdentity(title: String, artist: String): ByteArray {
        fun textFrame(id: String, text: String): ByteArray {
            val body = byteArrayOf(3) + text.toByteArray(Charsets.UTF_8)
            return ByteArrayOutputStream().apply {
                write(id.toByteArray(Charsets.US_ASCII))
                write((body.size shr 21) and 0x7F); write((body.size shr 14) and 0x7F)
                write((body.size shr 7) and 0x7F); write(body.size and 0x7F)
                write(0); write(0)
                write(body)
            }.toByteArray()
        }
        val frames = textFrame("TIT2", title) + textFrame("TPE1", artist)
        val header = ByteArrayOutputStream().apply {
            write("ID3".toByteArray(Charsets.US_ASCII))
            write(4); write(0); write(0)
            write((frames.size shr 21) and 0x7F); write((frames.size shr 14) and 0x7F)
            write((frames.size shr 7) and 0x7F); write(frames.size and 0x7F)
        }.toByteArray()
        return header + frames + ByteArray(64)
    }

    @Test
    fun `id3 identity frames are extracted`() = runBlocking {
        val identity = EmbeddedLyricsParser.extractTagIdentity(
            readerFor(id3v4WithIdentity("Yellow", "Coldplay"))
        )
        assertEquals("Yellow", identity.title)
        assertEquals("Coldplay", identity.artist)
    }

    @Test
    fun `flac identity fields are extracted`() = runBlocking {
        val identity = EmbeddedLyricsParser.extractTagIdentity(
            readerFor(flacWithComment(listOf("TITLE=Yellow", "ARTIST=Coldplay")))
        )
        assertEquals("Yellow", identity.title)
        assertEquals("Coldplay", identity.artist)
    }

    @Test
    fun `mp4 identity items are extracted with moov at the tail`() = runBlocking {
        val namData = box("data", ByteArray(8) + "Yellow".toByteArray(Charsets.UTF_8))
        val artData = box("data", ByteArray(8) + "Coldplay".toByteArray(Charsets.UTF_8))
        val ilst = box("ilst", box("©nam", namData) + box("aART", artData))
        val meta = box("meta", ByteArray(4) + ilst)
        val moov = box("moov", box("udta", meta))
        val ftyp = box("ftyp", "isom".toByteArray(Charsets.US_ASCII) + ByteArray(12))
        val bytes = ftyp + box("mdat", ByteArray(2048)) + moov
        val identity = EmbeddedLyricsParser.extractTagIdentity(readerFor(bytes))
        assertEquals("Yellow", identity.title)
        assertEquals("Coldplay", identity.artist)
    }

    @Test
    fun `identity is empty when the tags carry none`() = runBlocking {
        assertTrue(
            EmbeddedLyricsParser.extractTagIdentity(readerFor(ByteArray(256) { 7 })).isEmpty
        )
        assertTrue(
            EmbeddedLyricsParser.extractTagIdentity(
                readerFor(flacWithComment(listOf("LYRICS=only words")))
            ).isEmpty
        )
    }

    private fun assertTrue(condition: Boolean) = org.junit.Assert.assertTrue(condition)

    // ---- .lrc companion finder ----

    private fun info(name: String) = ZipEntryInfo(
        name = name, isDirectory = false, sizeBytes = 100, compressedBytes = 90,
        method = 0, crc32 = 0, localHeaderOffset = 0, isEncrypted = false, modifiedAtMillis = 0
    )

    @Test
    fun `lrc companion matches same folder and base name in any case`() {
        val entries = listOf(
            info("Music/other.mp3"),
            info("Music/song.mp3"),
            info("Music/song.LRC"),
            info("Other/song.lrc")
        )
        assertEquals(2, ArchiveLyricsSupport.lrcEntryIndex(entries, "Music/song.mp3"))
        // A different folder's .lrc never matches.
        assertNull(ArchiveLyricsSupport.lrcEntryIndex(entries, "Elsewhere/song.mp3"))
        // Dotted base names keep their full base.
        val dotted = listOf(info("a/my.song.mp3"), info("a/my.song.lrc"))
        assertEquals(1, ArchiveLyricsSupport.lrcEntryIndex(dotted, "a/my.song.mp3"))
        // No companion at all.
        assertNull(ArchiveLyricsSupport.lrcEntryIndex(listOf(info("a/x.mp3")), "a/x.mp3"))
    }
}
