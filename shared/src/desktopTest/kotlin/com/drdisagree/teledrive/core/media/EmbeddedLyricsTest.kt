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
