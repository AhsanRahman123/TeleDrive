package com.drdisagree.teledrive.core.archive

/**
 * Reads the EMBEDDED LYRICS of one audio entry through a [ZipEntryRangeReader]
 * (vc189, Note 37 lyrics leg, on the Note 36 tag-read path): the lyrics live
 * in the same tag block as the cover art, so the same partial ranged reads
 * that fetch the art fetch the lyrics — NEVER a whole-entry download, and
 * a file with no embedded lyrics yields an explicit null (the caller
 * records "none"; lyrics are never fabricated and never fetched online).
 *
 * Formats covered, each bounded and defensive (a malformed tag is a null,
 * never a crash and never an unbounded read):
 * - ID3v2.3 / ID3v2.4 (MP3 and friends): the USLT frame — encoding byte,
 *   3-byte language, null-terminated descriptor, then the text.
 * - FLAC: the Vorbis comment block's LYRICS field (key matched
 *   case-insensitively, per the Vorbis comment spec).
 * - MP4/M4A: the ©lyr item under moov/udta/meta/ilst — the box walk skips
 *   other top-level boxes (mdat included) by size arithmetic alone, so a
 *   container that parks its metadata at the file TAIL still costs only
 *   header reads plus the moov range itself.
 *
 * Everything is read through the range reader, so the policy's
 * fetched-bytes budget bounds the total cost exactly as it bounds a poster
 * grab; a budget refusal surfaces as the reader's [PartialFetchException].
 */
object EmbeddedLyricsParser {

    /** Largest tag block parsed in memory; real ID3/Vorbis tags are far below this. */
    private const val MAX_TAG_BYTES: Int = 4 * 1024 * 1024

    /** Box-walk guard: more boxes than this at one level means the file is not what it claims. */
    private const val MAX_BOXES_PER_LEVEL: Int = 128

    suspend fun extractLyrics(reader: ZipEntryRangeReader): String? {
        val head = readRange(reader, 0, 4) ?: return null
        return when {
            head.size >= 3 && head[0] == 'I'.code.toByte() &&
                head[1] == 'D'.code.toByte() && head[2] == '3'.code.toByte() ->
                id3Lyrics(reader)
            head.contentEquals(FLAC_MAGIC) -> flacLyrics(reader)
            head.size >= 4 -> mp4Lyrics(reader)
            else -> null
        }
    }

    // ---- shared ranged-read helpers ----

    /** Reads exactly [count] bytes at [position] (fewer at EOF); null when nothing could be read. */
    private suspend fun readRange(
        reader: ZipEntryRangeReader,
        position: Long,
        count: Int
    ): ByteArray? {
        if (count <= 0) return ByteArray(0)
        val out = ByteArray(count)
        var filled = 0
        while (filled < count) {
            val read = reader.readAt(position + filled, out, filled, count - filled)
            if (read <= 0) break
            filled += read
        }
        return when {
            filled == count -> out
            filled == 0 -> null
            else -> out.copyOf(filled)
        }
    }

    private fun u32be(bytes: ByteArray, offset: Int): Long =
        ((bytes[offset].toLong() and 0xFF) shl 24) or
            ((bytes[offset + 1].toLong() and 0xFF) shl 16) or
            ((bytes[offset + 2].toLong() and 0xFF) shl 8) or
            (bytes[offset + 3].toLong() and 0xFF)

    private fun u32le(bytes: ByteArray, offset: Int): Long =
        (bytes[offset].toLong() and 0xFF) or
            ((bytes[offset + 1].toLong() and 0xFF) shl 8) or
            ((bytes[offset + 2].toLong() and 0xFF) shl 16) or
            ((bytes[offset + 3].toLong() and 0xFF) shl 24)

    // ---- ID3v2 USLT ----

    private suspend fun id3Lyrics(reader: ZipEntryRangeReader): String? {
        val header = readRange(reader, 0, 10) ?: return null
        val major = header[3].toInt()
        if (major != 3 && major != 4) return null
        // Tag size is synchsafe (7 bits per byte) in both versions' headers.
        val tagSize = ((header[6].toInt() and 0x7F) shl 21) or
            ((header[7].toInt() and 0x7F) shl 14) or
            ((header[8].toInt() and 0x7F) shl 7) or
            (header[9].toInt() and 0x7F)
        if (tagSize <= 0 || tagSize > MAX_TAG_BYTES) return null
        val tag = readRange(reader, 10, tagSize) ?: return null
        var pos = 0
        while (pos + 10 <= tag.size) {
            val frameId = String(tag, pos, 4, Charsets.ISO_8859_1)
            if (frameId.all { it == '\u0000' }) break // padding
            val frameSize = if (major == 4) {
                ((tag[pos + 4].toInt() and 0x7F) shl 21) or
                    ((tag[pos + 5].toInt() and 0x7F) shl 14) or
                    ((tag[pos + 6].toInt() and 0x7F) shl 7) or
                    (tag[pos + 7].toInt() and 0x7F)
            } else {
                u32be(tag, pos + 4).toInt()
            }
            if (frameSize < 0 || pos + 10 + frameSize > tag.size) break
            if (frameId == "USLT" && frameSize >= 5) {
                return decodeId3TextFrame(tag, pos + 10, frameSize)
            }
            pos += 10 + frameSize
        }
        return null
    }

    /** USLT body: encoding(1) + language(3) + descriptor(null-terminated) + text. */
    private fun decodeId3TextFrame(tag: ByteArray, offset: Int, size: Int): String? {
        val encoding = tag[offset].toInt()
        var cursor = offset + 4 // encoding + language
        val end = offset + size
        // Skip the descriptor: single-byte terminator for encodings 0/3,
        // double-byte for the UTF-16 encodings 1/2.
        if (encoding == 1 || encoding == 2) {
            while (cursor + 1 < end &&
                !(tag[cursor].toInt() == 0 && tag[cursor + 1].toInt() == 0)
            ) {
                cursor += 2
            }
            cursor += 2
        } else {
            while (cursor < end && tag[cursor].toInt() != 0) cursor++
            cursor += 1
        }
        if (cursor >= end) return null
        val text = when (encoding) {
            0 -> String(tag, cursor, end - cursor, Charsets.ISO_8859_1)
            1 -> String(tag, cursor, end - cursor, Charsets.UTF_16)
            2 -> String(tag, cursor, end - cursor, Charsets.UTF_16BE)
            else -> String(tag, cursor, end - cursor, Charsets.UTF_8)
        }
        return text.trimEnd('\u0000').ifBlank { null }
    }

    // ---- FLAC Vorbis comment ----

    private suspend fun flacLyrics(reader: ZipEntryRangeReader): String? {
        var position = 4L // past "fLaC"
        repeat(MAX_BOXES_PER_LEVEL) {
            val blockHeader = readRange(reader, position, 4) ?: return null
            val isLast = blockHeader[0].toInt() and 0x80 != 0
            val type = blockHeader[0].toInt() and 0x7F
            val length = ((blockHeader[1].toInt() and 0xFF) shl 16) or
                ((blockHeader[2].toInt() and 0xFF) shl 8) or
                (blockHeader[3].toInt() and 0xFF)
            if (length < 0 || length > MAX_TAG_BYTES) return null
            if (type == 4) {
                val block = readRange(reader, position + 4, length) ?: return null
                return vorbisCommentLyrics(block)
            }
            position += 4L + length
            if (isLast) return null
        }
        return null
    }

    /** Vorbis comment block: vendor length + vendor, count, then length-prefixed "KEY=value". */
    private fun vorbisCommentLyrics(block: ByteArray): String? {
        var cursor = 0
        fun nextLengthPrefixed(): ByteArray? {
            if (cursor + 4 > block.size) return null
            val length = u32le(block, cursor).toInt()
            cursor += 4
            if (length < 0 || cursor + length > block.size) return null
            val value = block.copyOfRange(cursor, cursor + length)
            cursor += length
            return value
        }
        nextLengthPrefixed() ?: return null // vendor string
        if (cursor + 4 > block.size) return null
        val count = u32le(block, cursor)
        cursor += 4
        var index = 0L
        while (index < count) {
            val entry = nextLengthPrefixed() ?: return null
            val text = String(entry, Charsets.UTF_8)
            val equals = text.indexOf('=')
            if (equals > 0 && text.substring(0, equals).equals("LYRICS", ignoreCase = true)) {
                return text.substring(equals + 1).ifBlank { null }
            }
            index++
        }
        return null
    }

    // ---- MP4 ©lyr ----

    /** One box: its content range (after the header) inside the entry. */
    private data class Box(val contentStart: Long, val contentSize: Long, val type: String)

    private suspend fun readBox(
        reader: ZipEntryRangeReader,
        position: Long,
        limit: Long
    ): Box? {
        if (position + 8 > limit) return null
        val header = readRange(reader, position, 8) ?: return null
        var size = u32be(header, 0)
        val type = String(header, 4, 4, Charsets.ISO_8859_1)
        var headerSize = 8L
        if (size == 1L) {
            val extended = readRange(reader, position + 8, 8) ?: return null
            size = (u32be(extended, 0) shl 32) or u32be(extended, 4)
            headerSize = 16L
        } else if (size == 0L) {
            size = limit - position // box extends to the end of its parent
        }
        if (size < headerSize || position + size > limit) return null
        return Box(position + headerSize, size - headerSize, type)
    }

    private suspend fun findChild(
        reader: ZipEntryRangeReader,
        parentStart: Long,
        parentSize: Long,
        type: String
    ): Box? {
        var position = parentStart
        val limit = parentStart + parentSize
        repeat(MAX_BOXES_PER_LEVEL) {
            val box = readBox(reader, position, limit) ?: return null
            if (box.type == type) return box
            position = box.contentStart + box.contentSize
            if (position >= limit) return null
        }
        return null
    }

    private suspend fun mp4Lyrics(reader: ZipEntryRangeReader): String? {
        val moov = findChild(reader, 0, reader.sizeBytes, "moov") ?: return null
        val udta = findChild(reader, moov.contentStart, moov.contentSize, "udta") ?: return null
        val meta = findChild(reader, udta.contentStart, udta.contentSize, "meta") ?: return null
        // meta carries 4 bytes of version/flags before its children.
        val ilst = findChild(reader, meta.contentStart + 4, meta.contentSize - 4, "ilst")
            ?: return null
        val lyr = findChild(reader, ilst.contentStart, ilst.contentSize, "©lyr") ?: return null
        val data = findChild(reader, lyr.contentStart, lyr.contentSize, "data") ?: return null
        if (data.contentSize <= 8 || data.contentSize > MAX_TAG_BYTES) return null
        // The data atom's payload follows 8 bytes of type/flags + locale.
        val payload = readRange(reader, data.contentStart + 8, (data.contentSize - 8).toInt())
            ?: return null
        return String(payload, Charsets.UTF_8).trimEnd('\u0000').ifBlank { null }
    }

    private val FLAC_MAGIC = byteArrayOf('f'.code.toByte(), 'L'.code.toByte(), 'a'.code.toByte(), 'C'.code.toByte())
}
