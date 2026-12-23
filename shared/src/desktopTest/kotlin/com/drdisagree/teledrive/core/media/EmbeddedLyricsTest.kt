package com.drdisagree.teledrive.core.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EmbeddedLyricsTest {

    @Test
    fun `id3v2 uslt utf8 lyrics are read`() {
        val content = EmbeddedLyrics.parse(id3v23Uslt("Hello lyrics\nSecond line"))
        assertEquals("Hello lyrics\nSecond line", content?.plainText)
        assertFalse(content!!.synced)
    }

    @Test
    fun `id3v2 uslt carrying lrc text becomes synced`() {
        val content = EmbeddedLyrics.parse(id3v23Uslt("[00:01.00]One\n[00:02.50]Two"))
        assertTrue(content!!.synced)
        assertEquals(listOf(1000L, 2500L), content.lines.map { it.timeMs })
        assertEquals(listOf("One", "Two"), content.lines.map { it.text })
    }

    @Test
    fun `id3v24 sylt gives synced lines in order`() {
        val content = EmbeddedLyrics.parse(id3v24Sylt())
        assertTrue(content!!.synced)
        assertEquals(
            listOf(1000L to "First", 2500L to "Second"),
            content.lines.map { it.timeMs to it.text }
        )
    }

    @Test
    fun `flac vorbis comment lyrics are read`() {
        val content = EmbeddedLyrics.parse(flacWithLyrics("Flac line"))
        assertEquals("Flac line", content?.plainText)
        assertFalse(content!!.synced)
    }

    @Test
    fun `mp4 lyr item is read and mp4 signature detected`() {
        val bytes = mp4WithLyrics("Mp4 line")
        assertTrue(EmbeddedLyrics.looksLikeMp4(bytes))
        assertEquals("Mp4 line", EmbeddedLyrics.parse(bytes)?.plainText)
    }

    @Test
    fun `files without lyrics yield null`() {
        assertNull(EmbeddedLyrics.parse(ByteArray(64) { it.toByte() }))
        assertNull(EmbeddedLyrics.parse(id3v23Frame("TIT2", "Just a title".encodeToByteArray())))
        assertNull(LyricsContent.fromText("   "))
    }

    @Test
    fun `lrc metadata tags are not lyric lines and offset shifts times`() {
        val content = LyricsContent.fromText(
            "[ti:Some title]\n[ar:Some artist]\n[offset:500]\n[00:01.00]One"
        )
        assertTrue(content!!.synced)
        assertEquals(listOf(500L to "One"), content.lines.map { it.timeMs to it.text })
    }

    /**
     * vc257: the `[offset:]` tag is case-insensitive. Before vc257 the
     * line was recognised case-insensitively but the value was stripped
     * with case-sensitive prefixes, so `[Offset:500]` silently parsed
     * as offset 0 and the lines stayed unshifted.
     */
    @Test
    fun `mixed case offset tag shifts times`() {
        val content = LyricsContent.fromText("[Offset:500]\n[00:01.00]One\n[00:02.50]Two")
        assertTrue(content!!.synced)
        assertEquals(listOf(500L, 2000L), content.lines.map { it.timeMs })
    }

    /**
     * vc257: the `[offset:]` tag applies to every line in the file,
     * wherever the tag sits — before vc257 only lines after the tag
     * shifted, so a tag written at the end (some editors do) shifted
     * nothing. Word tags shift with their lines.
     */
    @Test
    fun `offset tag after the lines shifts every line and word`() {
        val content = LyricsContent.fromText(
            "[00:01.00]<00:01.00>One <00:01.50>word\n[00:02.50]Two\n[offset:500]"
        )
        assertTrue(content!!.synced)
        assertEquals(listOf(500L, 2000L), content.lines.map { it.timeMs })
        assertEquals(
            listOf(500L, 1000L),
            content.lines[0].words!!.map { it.startMs }
        )
    }

    /**
     * vc257 regression lock: offset 0 changes nothing, and negative
     * offsets (-0.5 s, -10 s — lines later) land on exact boundaries:
     * the shifted line becomes active at its shifted time, not 1 ms
     * before. Sign convention unchanged: positive tag = earlier.
     */
    @Test
    fun `zero and negative offsets honour exact boundaries`() {
        val unshifted = LyricsContent.fromText("[offset:0]\n[00:10.00]One")!!
        assertEquals(listOf(10_000L), unshifted.lines.map { it.timeMs })

        val halfSecondLate = LyricsContent.fromText("[offset:-500]\n[00:10.00]One")!!
        assertEquals(listOf(10_500L), halfSecondLate.lines.map { it.timeMs })
        assertEquals(-1, activeLyricIndex(halfSecondLate.lines, 10_499L))
        assertEquals(0, activeLyricIndex(halfSecondLate.lines, 10_500L))

        val tenSecondsLate = LyricsContent.fromText("[offset:-10000]\n[00:10.00]One")!!
        assertEquals(listOf(20_000L), tenSecondsLate.lines.map { it.timeMs })
        assertEquals(-1, activeLyricIndex(tenSecondsLate.lines, 19_999L))
        assertEquals(0, activeLyricIndex(tenSecondsLate.lines, 20_000L))
    }

    @Test
    fun `active line selection honours exact boundaries`() {
        val lines = listOf(
            LyricLine(1000L, "One"),
            LyricLine(2500L, "Two"),
            LyricLine(4000L, "Three")
        )
        assertEquals(-1, activeLyricIndex(lines, 0L))
        assertEquals(-1, activeLyricIndex(lines, 999L))
        assertEquals(0, activeLyricIndex(lines, 1000L))
        assertEquals(0, activeLyricIndex(lines, 2499L))
        assertEquals(1, activeLyricIndex(lines, 2500L))
        assertEquals(2, activeLyricIndex(lines, 60_000L))
        assertEquals(-1, activeLyricIndex(listOf(LyricLine(null, "x")), 5000L))
    }

    // ---- vc200 Item 3: tag identity (TIT2/TPE1, TITLE/ARTIST, ©nam/aART) ----

    @Test
    fun `id3v2 identity frames are read`() {
        val bytes = id3v23Tag(
            listOf(
                "TIT2" to textFramePayload("Yellow"),
                "TPE1" to textFramePayload("Coldplay"),
                "USLT" to (byteArrayOf(3) + "eng".encodeToByteArray() + byteArrayOf(0) +
                    "words".encodeToByteArray())
            )
        )
        val identity = EmbeddedLyrics.parseTagIdentity(bytes)
        assertEquals("Yellow", identity.title)
        assertEquals("Coldplay", identity.artist)
    }

    @Test
    fun `flac vorbis identity fields are read`() {
        val bytes = flacWithFields(
            listOf("TITLE=Yellow", "ARTIST=Coldplay", "LYRICS=Flac line")
        )
        val identity = EmbeddedLyrics.parseTagIdentity(bytes)
        assertEquals("Yellow", identity.title)
        assertEquals("Coldplay", identity.artist)
        // The lyrics path shares the same field walk.
        assertEquals("Flac line", EmbeddedLyrics.parse(bytes)?.plainText)
    }

    @Test
    fun `opus tags identity and lyrics are read`() {
        // His library is largely opus: the comment packet is "OpusTags" +
        // the Vorbis comment layout, which the pre-vc200 reader missed.
        val entry1 = "TITLE=Yellow".encodeToByteArray()
        val entry2 = "ARTIST=Coldplay".encodeToByteArray()
        val entry3 = "LYRICS=Opus line".encodeToByteArray()
        val comment = le32(0) + le32(3) +
            le32(entry1.size) + entry1 + le32(entry2.size) + entry2 +
            le32(entry3.size) + entry3
        val bytes = "OpusTags".encodeToByteArray() + comment
        val identity = EmbeddedLyrics.parseTagIdentity(bytes)
        assertEquals("Yellow", identity.title)
        assertEquals("Coldplay", identity.artist)
        assertEquals("Opus line", EmbeddedLyrics.parse(bytes)?.plainText)
    }

    @Test
    fun `mp4 identity items are read`() {
        val bytes = mp4WithItems(
            listOf(
                byteArrayOf(0xA9.toByte(), 'n'.code.toByte(), 'a'.code.toByte(), 'm'.code.toByte()) to "Yellow",
                "aART".encodeToByteArray() to "Coldplay",
                byteArrayOf(0xA9.toByte(), 'l'.code.toByte(), 'y'.code.toByte(), 'r'.code.toByte()) to "Mp4 line"
            )
        )
        val identity = EmbeddedLyrics.parseTagIdentity(bytes)
        assertEquals("Yellow", identity.title)
        assertEquals("Coldplay", identity.artist)
        assertEquals("Mp4 line", EmbeddedLyrics.parse(bytes)?.plainText)
    }

    @Test
    fun `files without identity tags yield an empty identity`() {
        assertTrue(EmbeddedLyrics.parseTagIdentity(ByteArray(64) { it.toByte() }).isEmpty)
        assertTrue(EmbeddedLyrics.parseTagIdentity(id3v23Uslt("words")).isEmpty)
    }

    private fun textFramePayload(text: String): ByteArray =
        byteArrayOf(3) + text.encodeToByteArray()

    private fun id3v23Tag(frames: List<Pair<String, ByteArray>>): ByteArray {
        var tag = ByteArray(0)
        for ((id, payload) in frames) {
            tag += id.encodeToByteArray() + be32(payload.size) + byteArrayOf(0, 0) + payload
        }
        return "ID3".encodeToByteArray() + byteArrayOf(3, 0, 0) + syncsafe(tag.size) + tag
    }

    private fun flacWithFields(fields: List<String>): ByteArray {
        var comment = le32(0) + le32(fields.size)
        for (field in fields) {
            val entry = field.encodeToByteArray()
            comment += le32(entry.size) + entry
        }
        val blockHeader = byteArrayOf(
            4,
            ((comment.size shr 16) and 0xFF).toByte(),
            ((comment.size shr 8) and 0xFF).toByte(),
            (comment.size and 0xFF).toByte()
        )
        return "fLaC".encodeToByteArray() + blockHeader + comment
    }

    private fun mp4WithItems(items: List<Pair<ByteArray, String>>): ByteArray {
        var ilst = ByteArray(0)
        for ((name, text) in items) {
            val textBytes = text.encodeToByteArray()
            val dataAtom = be32(textBytes.size + 16) + "data".encodeToByteArray() +
                be32(1) + be32(0) + textBytes
            ilst += be32(dataAtom.size + 8) + name + dataAtom
        }
        val ftyp = be32(24) + "ftyp".encodeToByteArray() + "M4A ".encodeToByteArray() +
            ByteArray(12)
        return ftyp + ilst
    }

    // ---- fixture builders ---------------------------------------------------

    private fun syncsafe(size: Int): ByteArray = byteArrayOf(
        ((size shr 21) and 0x7F).toByte(),
        ((size shr 14) and 0x7F).toByte(),
        ((size shr 7) and 0x7F).toByte(),
        (size and 0x7F).toByte()
    )

    private fun be32(value: Int): ByteArray = byteArrayOf(
        ((value shr 24) and 0xFF).toByte(),
        ((value shr 16) and 0xFF).toByte(),
        ((value shr 8) and 0xFF).toByte(),
        (value and 0xFF).toByte()
    )

    private fun id3v23Frame(id: String, payload: ByteArray): ByteArray {
        val frame = id.encodeToByteArray() + be32(payload.size) + byteArrayOf(0, 0) + payload
        return "ID3".encodeToByteArray() + byteArrayOf(3, 0, 0) + syncsafe(frame.size) + frame
    }

    private fun id3v23Uslt(text: String): ByteArray {
        val payload = byteArrayOf(3) + "eng".encodeToByteArray() + byteArrayOf(0) +
            text.encodeToByteArray()
        return id3v23Frame("USLT", payload)
    }

    private fun id3v24Sylt(): ByteArray {
        val entries = "First".encodeToByteArray() + byteArrayOf(0) + be32(1000) +
            "Second".encodeToByteArray() + byteArrayOf(0) + be32(2500)
        val payload = byteArrayOf(3) + "eng".encodeToByteArray() +
            byteArrayOf(2, 0, 0) + entries
        val frame = "SYLT".encodeToByteArray() + syncsafe(payload.size) +
            byteArrayOf(0, 0) + payload
        return "ID3".encodeToByteArray() + byteArrayOf(4, 0, 0) + syncsafe(frame.size) + frame
    }

    private fun le32(value: Int): ByteArray = byteArrayOf(
        (value and 0xFF).toByte(),
        ((value shr 8) and 0xFF).toByte(),
        ((value shr 16) and 0xFF).toByte(),
        ((value shr 24) and 0xFF).toByte()
    )

    private fun flacWithLyrics(text: String): ByteArray {
        val entry = "LYRICS=$text".encodeToByteArray()
        val comment = le32(0) + le32(1) + le32(entry.size) + entry
        val blockHeader = byteArrayOf(
            4,
            ((comment.size shr 16) and 0xFF).toByte(),
            ((comment.size shr 8) and 0xFF).toByte(),
            (comment.size and 0xFF).toByte()
        )
        return "fLaC".encodeToByteArray() + blockHeader + comment
    }

    private fun mp4WithLyrics(text: String): ByteArray {
        val textBytes = text.encodeToByteArray()
        val dataAtom = be32(textBytes.size + 16) + "data".encodeToByteArray() +
            be32(1) + be32(0) + textBytes
        val item = be32(dataAtom.size + 8) +
            byteArrayOf(0xA9.toByte(), 'l'.code.toByte(), 'y'.code.toByte(), 'r'.code.toByte()) +
            dataAtom
        val ftyp = be32(24) + "ftyp".encodeToByteArray() + "M4A ".encodeToByteArray() +
            ByteArray(12)
        return ftyp + item
    }
}
