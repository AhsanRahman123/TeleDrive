package com.drdisagree.teledrive.core.media

/** One lyrics line; [timeMs] is null for untimed (unsynced) lyrics. */
data class LyricLine(
    val timeMs: Long?,
    val text: String
)

/**
 * Lyrics for one audio file. [synced] is true only when real timestamps
 * exist (ID3 SYLT, or LRC `[mm:ss.xx]` tags in the lyrics text) — untimed
 * lyrics are never given estimated timings (Note 37 hard rule).
 */
data class LyricsContent(
    val lines: List<LyricLine>,
    val synced: Boolean
) {
    val plainText: String get() = lines.joinToString("\n") { it.text }

    companion object {
        /**
         * Builds content from raw lyrics text (an embedded USLT/Vorbis/MP4
         * value, a sidecar `.lrc` file, or an in-zip tag read): LRC time
         * tags make it synced; otherwise the text is kept line-for-line as
         * unsynced lyrics. Blank input yields null.
         */
        fun fromText(raw: String): LyricsContent? {
            val text = raw.trim('\u0000').trim()
            if (text.isBlank()) return null
            var offsetMs = 0L
            val timed = mutableListOf<LyricLine>()
            val plain = mutableListOf<LyricLine>()
            for (line in text.lines()) {
                val trimmed = line.trim()
                if (trimmed.startsWith("[offset:", ignoreCase = true)) {
                    offsetMs = trimmed.removePrefix("[offset:").removePrefix("[OFFSET:")
                        .substringBefore(']').trim().toLongOrNull() ?: 0L
                    continue
                }
                val matches = LRC_TAG.findAll(trimmed).toList()
                if (matches.isEmpty()) {
                    if (trimmed.isNotEmpty() && !LRC_META.matches(trimmed)) {
                        plain += LyricLine(null, trimmed)
                    }
                    continue
                }
                val lyricText = trimmed.substring(matches.last().range.last + 1).trim()
                for (match in matches) {
                    val minutes = match.groupValues[1].toLong()
                    val seconds = match.groupValues[2].toLong()
                    val fraction = match.groupValues[3]
                    val fractionMs = when (fraction.length) {
                        0 -> 0L
                        1 -> fraction.toLong() * 100L
                        2 -> fraction.toLong() * 10L
                        else -> fraction.take(3).toLong()
                    }
                    timed += LyricLine(
                        (minutes * 60_000L + seconds * 1_000L + fractionMs - offsetMs)
                            .coerceAtLeast(0L),
                        lyricText
                    )
                }
            }
            return if (timed.isNotEmpty()) {
                LyricsContent(timed.sortedBy { it.timeMs }, synced = true)
            } else if (plain.isNotEmpty()) {
                LyricsContent(plain, synced = false)
            } else {
                null
            }
        }

        private val LRC_TAG = Regex("""\[(\d+):(\d{1,2})(?:[.:](\d{1,3}))?]""")
        private val LRC_META = Regex("""\[[a-zA-Z#]+:.*]""")
    }
}

/**
 * The index of the line being sung at [positionMs]: the last timed line at
 * or before the position, or -1 before the first line / for unsynced lines.
 */
fun activeLyricIndex(lines: List<LyricLine>, positionMs: Long): Int {
    var result = -1
    var low = 0
    var high = lines.lastIndex
    while (low <= high) {
        val mid = (low + high) ushr 1
        val time = lines[mid].timeMs ?: return -1
        if (time <= positionMs) {
            result = mid
            low = mid + 1
        } else {
            high = mid - 1
        }
    }
    return result
}

/**
 * Note 37: embedded-lyrics reader. Pure byte-level parsing of an audio
 * file's tag block — the same place Note 36's cover art lives. The caller
 * supplies a bounded byte window obtained with partial ranged reads (the
 * file head; for MP4 files whose moov atom sits at the end, the tail works
 * too because the MP4 scan is position-independent). Supports:
 *
 * - ID3v2 (MP3 etc.): USLT text (v2.2 `ULT`, v2.3/v2.4 `USLT`) and SYLT
 *   synchronised lyrics (millisecond timestamp format)
 * - Vorbis comments (FLAC metadata blocks, Ogg Vorbis comment packet):
 *   `LYRICS` / `UNSYNCEDLYRICS` fields
 * - MP4/M4A `©lyr` item
 *
 * Anything malformed or absent yields null — never a fabricated value.
 * Android's MediaMetadataRetriever exposes no lyrics key (checked against
 * API 31), which is why this small reader exists.
 */
object EmbeddedLyrics {

    fun parse(bytes: ByteArray): LyricsContent? =
        parseId3v2(bytes) ?: parseVorbisComment(bytes) ?: parseMp4Lyrics(bytes)

    /** True when the window starts an MP4-family file (ftyp box), whose
     * metadata may live at the tail — the caller may retry with tail bytes. */
    fun looksLikeMp4(bytes: ByteArray): Boolean =
        bytes.size >= 8 &&
            bytes[4] == 'f'.code.toByte() && bytes[5] == 't'.code.toByte() &&
            bytes[6] == 'y'.code.toByte() && bytes[7] == 'p'.code.toByte()

    // ---- ID3v2 ------------------------------------------------------------

    private fun parseId3v2(bytes: ByteArray): LyricsContent? {
        if (bytes.size < 10) return null
        if (bytes[0] != 'I'.code.toByte() || bytes[1] != 'D'.code.toByte() ||
            bytes[2] != '3'.code.toByte()
        ) return null
        val major = bytes[3].toInt() and 0xFF
        if (major !in 2..4) return null
        val tagEnd = (10 + syncsafe(bytes, 6)).coerceAtMost(bytes.size)
        var uslt: LyricsContent? = null
        var offset = 10
        while (offset < tagEnd) {
            val headerSize: Int
            val id: String
            val size: Int
            if (major == 2) {
                if (offset + 6 > tagEnd) break
                headerSize = 6
                id = ascii(bytes, offset, 3)
                size = be24(bytes, offset + 3)
            } else {
                if (offset + 10 > tagEnd) break
                headerSize = 10
                id = ascii(bytes, offset, 4)
                size = if (major == 4) syncsafe(bytes, offset + 4) else be32(bytes, offset + 4)
            }
            if (size <= 0) break
            when (id) {
                "SYLT" -> parseSylt(bytes, offset + headerSize, size)?.let { return it }
                "USLT", "ULT" -> if (uslt == null) {
                    uslt = parseUslt(bytes, offset + headerSize, size)
                        ?.let { LyricsContent.fromText(it) }
                }
            }
            offset += headerSize + size
        }
        return uslt
    }

    /** USLT payload: encoding byte, 3-byte language, terminated descriptor, text. */
    private fun parseUslt(bytes: ByteArray, start: Int, size: Int): String? {
        val end = (start + size).coerceAtMost(bytes.size)
        if (start + 4 > end) return null
        val encoding = bytes[start].toInt() and 0xFF
        val cursor = skipDescriptor(bytes, start + 4, end, encoding) ?: return null
        if (cursor >= end) return null
        return decode(bytes.copyOfRange(cursor, end), encoding).trim().ifBlank { null }
    }

    /**
     * SYLT payload: encoding, language, timestamp format (2 = milliseconds),
     * content type, descriptor, then (terminated text, BE32 timestamp)
     * pairs. Frame-based timestamps (format 1) cannot be converted to
     * milliseconds honestly, so they yield the texts as unsynced lines.
     */
    private fun parseSylt(bytes: ByteArray, start: Int, size: Int): LyricsContent? {
        val end = (start + size).coerceAtMost(bytes.size)
        if (start + 6 > end) return null
        val encoding = bytes[start].toInt() and 0xFF
        val timestampFormat = bytes[start + 4].toInt() and 0xFF
        var cursor = skipDescriptor(bytes, start + 6, end, encoding) ?: return null
        val lines = mutableListOf<LyricLine>()
        while (cursor < end) {
            val textEnd = findTerminator(bytes, cursor, end, encoding) ?: break
            val text = decode(bytes.copyOfRange(cursor, textEnd), encoding)
            val stampAt = textEnd + terminatorSize(encoding)
            if (stampAt + 4 > end) break
            val stamp = be32(bytes, stampAt).toLong() and 0xFFFF_FFFFL
            lines += LyricLine(
                if (timestampFormat == 2) stamp else null,
                text.trim()
            )
            cursor = stampAt + 4
        }
        if (lines.isEmpty()) return null
        val synced = timestampFormat == 2 && lines.all { it.timeMs != null }
        return LyricsContent(
            if (synced) lines.sortedBy { it.timeMs } else lines,
            synced
        )
    }

    private fun terminatorSize(encoding: Int): Int =
        if (encoding == 1 || encoding == 2) 2 else 1

    private fun findTerminator(bytes: ByteArray, start: Int, end: Int, encoding: Int): Int? {
        if (encoding == 1 || encoding == 2) {
            var i = start
            while (i + 1 < end) {
                if (bytes[i].toInt() == 0 && bytes[i + 1].toInt() == 0) return i
                i += 2
            }
            return null
        }
        var i = start
        while (i < end) {
            if (bytes[i].toInt() == 0) return i
            i++
        }
        return null
    }

    private fun skipDescriptor(bytes: ByteArray, start: Int, end: Int, encoding: Int): Int? {
        val terminator = findTerminator(bytes, start, end, encoding) ?: return null
        return terminator + terminatorSize(encoding)
    }

    private fun decode(bytes: ByteArray, encoding: Int): String {
        val charset = when (encoding) {
            1 -> Charsets.UTF_16
            2 -> Charsets.UTF_16BE
            3 -> Charsets.UTF_8
            else -> Charsets.ISO_8859_1
        }
        return runCatching { String(bytes, charset) }.getOrElse { String(bytes, Charsets.UTF_8) }
            .trim('\u0000')
    }

    // ---- Vorbis comments (FLAC / Ogg Vorbis) ------------------------------

    private fun parseVorbisComment(bytes: ByteArray): LyricsContent? {
        if (bytes.size >= 4 && ascii(bytes, 0, 4) == "fLaC") {
            var offset = 4
            while (offset + 4 <= bytes.size) {
                val header = bytes[offset].toInt() and 0xFF
                val type = header and 0x7F
                val last = header and 0x80 != 0
                val length = be24(bytes, offset + 1)
                val dataStart = offset + 4
                if (type == 4) {
                    return parseVorbisCommentBlock(bytes, dataStart, length)
                        ?.let { LyricsContent.fromText(it) }
                }
                offset = dataStart + length
                if (last) break
            }
            return null
        }
        val signature = byteArrayOf(
            3, 'v'.code.toByte(), 'o'.code.toByte(), 'r'.code.toByte(),
            'b'.code.toByte(), 'i'.code.toByte(), 's'.code.toByte()
        )
        val at = indexOf(bytes, signature)
        if (at >= 0) {
            return parseVorbisCommentBlock(bytes, at + signature.size, bytes.size)
                ?.let { LyricsContent.fromText(it) }
        }
        return null
    }

    private fun parseVorbisCommentBlock(bytes: ByteArray, start: Int, length: Int): String? {
        val end = (start.toLong() + length).coerceAtMost(bytes.size.toLong()).toInt()
        var cursor = start
        val vendorLength = le32(bytes, cursor) ?: return null
        cursor += 4 + vendorLength
        val count = le32(bytes, cursor) ?: return null
        cursor += 4
        repeat(count.coerceAtMost(4096)) {
            val entryLength = le32(bytes, cursor) ?: return null
            cursor += 4
            if (entryLength < 0 || cursor + entryLength > end) return null
            val entry = runCatching {
                String(bytes.copyOfRange(cursor, cursor + entryLength), Charsets.UTF_8)
            }.getOrElse { return null }
            cursor += entryLength
            val equals = entry.indexOf('=')
            if (equals > 0) {
                val key = entry.substring(0, equals).uppercase()
                if (key == "LYRICS" || key == "UNSYNCEDLYRICS") {
                    return entry.substring(equals + 1).trim().ifBlank { null }
                }
            }
        }
        return null
    }

    // ---- MP4 / M4A ---------------------------------------------------------

    private fun parseMp4Lyrics(bytes: ByteArray): LyricsContent? {
        // The ©lyr item: size(4) + 0xA9 'l' 'y' 'r', then a data atom:
        // size(4) + "data" + type(4) + locale(4) + text.
        val name = byteArrayOf(0xA9.toByte(), 'l'.code.toByte(), 'y'.code.toByte(), 'r'.code.toByte())
        val nameAt = indexOf(bytes, name)
        if (nameAt < 0) return null
        val dataTag = byteArrayOf('d'.code.toByte(), 'a'.code.toByte(), 't'.code.toByte(), 'a'.code.toByte())
        val searchEnd = (nameAt + 64).coerceAtMost(bytes.size)
        var cursor = nameAt + name.size
        while (cursor + 4 <= searchEnd) {
            if (matches(bytes, cursor, dataTag)) {
                val atomStart = cursor - 4
                if (atomStart < 0) return null
                val atomSize = be32(bytes, atomStart)
                if (atomSize < 16) return null
                val type = be32(bytes, cursor + 4)
                val textStart = cursor + 12
                val textEnd = (atomStart + atomSize).coerceAtMost(bytes.size)
                if (textStart >= textEnd) return null
                val raw = bytes.copyOfRange(textStart, textEnd)
                val text = runCatching {
                    if (type == 2) String(raw, Charsets.UTF_16) else String(raw, Charsets.UTF_8)
                }.getOrNull() ?: return null
                return text.trim().ifBlank { null }?.let { LyricsContent.fromText(it) }
            }
            cursor++
        }
        return null
    }

    // ---- byte helpers ------------------------------------------------------

    private fun ascii(bytes: ByteArray, offset: Int, length: Int): String {
        if (offset < 0 || offset + length > bytes.size) return ""
        return String(bytes.copyOfRange(offset, offset + length), Charsets.ISO_8859_1)
    }

    private fun syncsafe(bytes: ByteArray, offset: Int): Int {
        if (offset + 4 > bytes.size) return 0
        return ((bytes[offset].toInt() and 0x7F) shl 21) or
            ((bytes[offset + 1].toInt() and 0x7F) shl 14) or
            ((bytes[offset + 2].toInt() and 0x7F) shl 7) or
            (bytes[offset + 3].toInt() and 0x7F)
    }

    private fun be32(bytes: ByteArray, offset: Int): Int {
        if (offset < 0 || offset + 4 > bytes.size) return 0
        return ((bytes[offset].toInt() and 0xFF) shl 24) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 8) or
            (bytes[offset + 3].toInt() and 0xFF)
    }

    private fun be24(bytes: ByteArray, offset: Int): Int {
        if (offset < 0 || offset + 3 > bytes.size) return 0
        return ((bytes[offset].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
            (bytes[offset + 2].toInt() and 0xFF)
    }

    private fun le32(bytes: ByteArray, offset: Int): Int? {
        if (offset < 0 || offset + 4 > bytes.size) return null
        return (bytes[offset].toInt() and 0xFF) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 3].toInt() and 0xFF) shl 24)
    }

    private fun indexOf(bytes: ByteArray, needle: ByteArray): Int {
        if (needle.isEmpty() || bytes.size < needle.size) return -1
        outer@ for (i in 0..bytes.size - needle.size) {
            for (j in needle.indices) {
                if (bytes[i + j] != needle[j]) continue@outer
            }
            return i
        }
        return -1
    }

    private fun matches(bytes: ByteArray, offset: Int, needle: ByteArray): Boolean {
        if (offset < 0 || offset + needle.size > bytes.size) return false
        for (j in needle.indices) {
            if (bytes[offset + j] != needle[j]) return false
        }
        return true
    }
}
