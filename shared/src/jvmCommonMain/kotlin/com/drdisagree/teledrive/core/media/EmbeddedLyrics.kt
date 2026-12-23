package com.drdisagree.teledrive.core.media

/**
 * vc215: one word of a word-timed (karaoke) lyrics line. [startMs] is the
 * word's real timestamp from the source; [endMs] is its real end when the
 * source carries one (Limusic / LyricsPlus / Unison TTML do), or null
 * when only starts are known (enhanced-LRC `<mm:ss.xx>` tags) — an end is
 * never estimated here; the renderer treats the next word's start (or the
 * line's end) as the sweep boundary.
 */
data class LyricWord(
    val startMs: Long,
    val endMs: Long?,
    val text: String
)

/** One lyrics line; [timeMs] is null for untimed (unsynced) lyrics. */
data class LyricLine(
    val timeMs: Long?,
    val text: String,
    /**
     * vc215: the line's word timings when the source is word-timed
     * (Limusic, Unison, LyricsPlus, Lrc.Red, or an enhanced-LRC file with
     * `<mm:ss.xx>` word tags). Null for line-synced and unsynced lyrics —
     * word timings are never fabricated from line timings.
     */
    val words: List<LyricWord>? = null
)

/**
 * Lyrics for one audio file. [synced] is true only when real timestamps
 * exist (ID3 SYLT, or LRC `[mm:ss.xx]` tags in the lyrics text) — untimed
 * lyrics are never given estimated timings (Note 37 hard rule).
 */
data class LyricsContent(
    val lines: List<LyricLine>,
    val synced: Boolean,
    /**
     * vc215: an attribution line a source's terms ask to be shown with
     * its lyrics (Unison: the community submitter's credit), or null.
     * Display-only: it is never part of [lines] and never affects sync.
     */
    val credit: String? = null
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
            // vc257: two-pass [offset:] handling. The tag is
            // case-insensitive ([Offset:500] counts — before vc257 the
            // value strip was case-sensitive, so a mixed-case tag
            // silently parsed as offset 0) and it applies to EVERY
            // line in the file wherever it sits (before vc257 only
            // lines after the tag shifted, so a tag written at the end
            // shifted nothing). Sign convention unchanged: a positive
            // tag moves lines earlier (subtracted below). If a file
            // carries several offset tags the last valid one wins,
            // matching the old sequential read's final value.
            var offsetMs = 0L
            for (line in text.lines()) {
                OFFSET_TAG.find(line.trim())?.let { match ->
                    match.groupValues[1].toLongOrNull()?.let { offsetMs = it }
                }
            }
            val timed = mutableListOf<LyricLine>()
            val plain = mutableListOf<LyricLine>()
            for (line in text.lines()) {
                val trimmed = line.trim()
                if (trimmed.startsWith("[offset:", ignoreCase = true)) {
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
                // vc215: enhanced-LRC word tags (`<mm:ss.xx>word …`) make
                // the line word-timed. Parsed once; a line repeated by
                // several [time] tags only carries its words on the first
                // copy (the tags' absolute times belong to that singing —
                // the repeat's word times are not known and not guessed).
                val parsedWords = parseWordTags(lyricText, offsetMs)
                val lineText = parsedWords?.let { words ->
                    words.joinToString("") { it.text }.trim()
                } ?: lyricText
                matches.forEachIndexed { index, match ->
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
                        lineText,
                        words = if (index == 0) parsedWords else null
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

        /**
         * vc215: serialise word-timed [lines] as enhanced LRC — the text
         * form [fromText] reads back with identical line and word times
         * (round-trip pinned in tests). Word-timed online sources
         * (Limusic, Unison, LyricsPlus) convert their native formats to
         * this, so the candidate/cache pipeline stays text-based exactly
         * as before and word timings survive the on-disk cache. A line
         * without words serialises as a plain timed line; the last word's
         * known end becomes the trailing end tag.
         */
        fun enhancedLrcText(lines: List<LyricLine>): String {
            fun stamp(ms: Long): String {
                val totalSeconds = ms / 1000
                val remainder = ms % 1000
                // Centiseconds when the value is exact in them (the
                // common eLRC look), full milliseconds otherwise — the
                // sources' millisecond precision is never rounded away.
                val fraction = if (remainder % 10 == 0L) {
                    ".%02d".format(remainder / 10)
                } else {
                    ".%03d".format(remainder)
                }
                return "%02d:%02d%s".format(totalSeconds / 60, totalSeconds % 60, fraction)
            }
            return lines.mapNotNull { line ->
                val start = line.timeMs ?: return@mapNotNull null
                val words = line.words
                if (words.isNullOrEmpty()) {
                    "[${stamp(start)}]${line.text}"
                } else {
                    buildString {
                        append('[').append(stamp(start)).append(']')
                        for (word in words) {
                            append('<').append(stamp(word.startMs)).append('>')
                            append(word.text)
                        }
                        words.last().endMs?.let { end ->
                            append('<').append(stamp(end)).append('>')
                        }
                    }
                }
            }.joinToString("\n")
        }

        private val LRC_TAG = Regex("""\[(\d+):(\d{1,2})(?:[.:](\d{1,3}))?]""")
        private val LRC_META = Regex("""\[[a-zA-Z#]+:.*]""")

        /** vc257: the LRC `[offset:<ms>]` tag, any case, signed value. */
        private val OFFSET_TAG =
            Regex("""^\[offset:\s*([+-]?\d+)\s*]""", RegexOption.IGNORE_CASE)

        /** vc215: one enhanced-LRC word tag, `<mm:ss.xx>` (angle brackets). */
        private val WORD_TAG = Regex("""<(\d+):(\d{1,2})(?:[.:](\d{1,3}))?>""")

        /**
         * vc215: the words of one enhanced-LRC line, or null when the line
         * carries no word tags. Format semantics (the Lrc.Red / eLRC
         * convention): a word runs from its tag to the next tag; a final
         * tag with no text after it is the last word's explicit end.
         * [offsetMs] (the file's `[offset:]` shift) applies to word times
         * exactly as it does to line times. Text that merely contains a
         * "<" (a heart, a comparison) never matches [WORD_TAG]'s strict
         * timestamp shape, so plain lines are untouched.
         */
        private fun parseWordTags(lyricText: String, offsetMs: Long): List<LyricWord>? {
            val tags = WORD_TAG.findAll(lyricText).toList()
            if (tags.isEmpty()) return null
            fun tagMs(match: MatchResult): Long {
                val minutes = match.groupValues[1].toLong()
                val seconds = match.groupValues[2].toLong()
                val fraction = match.groupValues[3]
                val fractionMs = when (fraction.length) {
                    0 -> 0L
                    1 -> fraction.toLong() * 100L
                    2 -> fraction.toLong() * 10L
                    else -> fraction.take(3).toLong()
                }
                return (minutes * 60_000L + seconds * 1_000L + fractionMs - offsetMs)
                    .coerceAtLeast(0L)
            }
            val words = mutableListOf<LyricWord>()
            var endMarkerMs: Long? = null
            tags.forEachIndexed { index, match ->
                val segmentEnd = tags.getOrNull(index + 1)?.range?.first ?: lyricText.length
                val segment = lyricText.substring(match.range.last + 1, segmentEnd)
                if (segment.isEmpty() && index == tags.lastIndex && words.isNotEmpty()) {
                    endMarkerMs = tagMs(match)
                } else {
                    words += LyricWord(startMs = tagMs(match), endMs = null, text = segment)
                }
            }
            if (words.isEmpty()) return null
            return words.mapIndexed { index, word ->
                word.copy(
                    endMs = words.getOrNull(index + 1)?.startMs
                        ?: endMarkerMs
                        ?: word.endMs
                )
            }
        }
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
 * vc200 Item 3: a track's identity as carried by its own tags — the title
 * and artist the file itself declares. The online lyrics lookup used to
 * derive its query from the FILE NAME only, so a tagged file whose name
 * is not "Artist - Title" (his opus/mp3 library) was looked up under the
 * wrong identity and LRCLIB honestly found nothing. Either field may be
 * absent; a blank field is treated as absent by consumers.
 */
data class TagIdentity(
    val title: String? = null,
    val artist: String? = null
) {
    val isEmpty: Boolean get() = title.isNullOrBlank() && artist.isNullOrBlank()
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

    /**
     * vc200 Item 3: the tag identity (title/artist) from the SAME head
     * bytes [parse] already reads — ID3v2 TIT2/TPE1 (v2.2 TT2/TP1),
     * Vorbis TITLE/ARTIST (FLAC blocks, Ogg Vorbis and Ogg Opus comment
     * packets), MP4 ©nam / aART (©ART accepted as the older spelling).
     * Malformed or absent tags yield an empty identity, never a guess.
     */
    fun parseTagIdentity(bytes: ByteArray): TagIdentity =
        parseId3v2Identity(bytes).takeIf { !it.isEmpty }
            ?: parseVorbisIdentity(bytes).takeIf { !it.isEmpty }
            ?: parseMp4Identity(bytes)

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

    /** ID3v2 identity frames: TIT2 (title) and TPE1 (artist), v2.2 TT2/TP1. */
    private fun parseId3v2Identity(bytes: ByteArray): TagIdentity {
        if (bytes.size < 10) return TagIdentity()
        if (bytes[0] != 'I'.code.toByte() || bytes[1] != 'D'.code.toByte() ||
            bytes[2] != '3'.code.toByte()
        ) return TagIdentity()
        val major = bytes[3].toInt() and 0xFF
        if (major !in 2..4) return TagIdentity()
        val tagEnd = (10 + syncsafe(bytes, 6)).coerceAtMost(bytes.size)
        var title: String? = null
        var artist: String? = null
        var offset = 10
        while (offset < tagEnd && (title == null || artist == null)) {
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
                "TIT2", "TT2" -> if (title == null) {
                    title = parseTextFrame(bytes, offset + headerSize, size)
                }
                "TPE1", "TP1" -> if (artist == null) {
                    artist = parseTextFrame(bytes, offset + headerSize, size)
                }
            }
            offset += headerSize + size
        }
        return TagIdentity(title, artist)
    }

    /** A plain ID3 text frame: one encoding byte, then the text. */
    private fun parseTextFrame(bytes: ByteArray, start: Int, size: Int): String? {
        val end = (start + size).coerceAtMost(bytes.size)
        if (start + 1 > end) return null
        val encoding = bytes[start].toInt() and 0xFF
        if (start + 1 >= end) return null
        return decode(bytes.copyOfRange(start + 1, end), encoding).trim().ifBlank { null }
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
        val fields = parseVorbisCommentFields(bytes) ?: return null
        val lyrics = fields["LYRICS"] ?: fields["UNSYNCEDLYRICS"] ?: return null
        return lyrics.trim().ifBlank { null }?.let { LyricsContent.fromText(it) }
    }

    private fun parseVorbisIdentity(bytes: ByteArray): TagIdentity {
        val fields = parseVorbisCommentFields(bytes) ?: return TagIdentity()
        return TagIdentity(
            title = fields["TITLE"]?.trim()?.ifBlank { null },
            artist = fields["ARTIST"]?.trim()?.ifBlank { null }
        )
    }

    /**
     * All fields of the Vorbis comment block in [bytes] (first value per
     * key wins, keys upper-cased per the spec's case-insensitivity).
     * Sources: a FLAC metadata block, an Ogg Vorbis `\x03vorbis` packet,
     * or an Ogg Opus `OpusTags` packet — the Opus layout after its magic
     * is byte-identical to the Vorbis one, and his library is largely
     * opus, whose tags the lyrics-only reader never reached before.
     */
    private fun parseVorbisCommentFields(bytes: ByteArray): Map<String, String>? {
        val (start, length) = vorbisCommentBlockRange(bytes) ?: return null
        val end = (start.toLong() + length).coerceAtMost(bytes.size.toLong()).toInt()
        var cursor = start
        val vendorLength = le32(bytes, cursor) ?: return null
        cursor += 4 + vendorLength
        val count = le32(bytes, cursor) ?: return null
        cursor += 4
        val fields = mutableMapOf<String, String>()
        repeat(count.coerceAtMost(4096)) {
            // A malformed TRAILING entry keeps the fields already read
            // (the pre-vc200 reader returned on its first match without
            // ever looking further); only a broken block header is a
            // hard failure, handled above.
            val entryLength = le32(bytes, cursor) ?: return fields.takeIf { it.isNotEmpty() }
            cursor += 4
            if (entryLength < 0 || cursor + entryLength > end) {
                return fields.takeIf { it.isNotEmpty() }
            }
            val entry = runCatching {
                String(bytes.copyOfRange(cursor, cursor + entryLength), Charsets.UTF_8)
            }.getOrElse { return fields.takeIf { it.isNotEmpty() } }
            cursor += entryLength
            val equals = entry.indexOf('=')
            if (equals > 0) {
                val key = entry.substring(0, equals).uppercase()
                if (key !in fields) fields[key] = entry.substring(equals + 1)
            }
        }
        return fields
    }

    /** Locates the Vorbis comment block's data range inside [bytes]. */
    private fun vorbisCommentBlockRange(bytes: ByteArray): Pair<Int, Int>? {
        if (bytes.size >= 4 && ascii(bytes, 0, 4) == "fLaC") {
            var offset = 4
            while (offset + 4 <= bytes.size) {
                val header = bytes[offset].toInt() and 0xFF
                val type = header and 0x7F
                val last = header and 0x80 != 0
                val length = be24(bytes, offset + 1)
                val dataStart = offset + 4
                if (type == 4) return dataStart to length
                offset = dataStart + length
                if (last) break
            }
            return null
        }
        val vorbisSignature = byteArrayOf(
            3, 'v'.code.toByte(), 'o'.code.toByte(), 'r'.code.toByte(),
            'b'.code.toByte(), 'i'.code.toByte(), 's'.code.toByte()
        )
        val vorbisAt = indexOf(bytes, vorbisSignature)
        if (vorbisAt >= 0) {
            val start = vorbisAt + vorbisSignature.size
            return start to (bytes.size - start)
        }
        val opusSignature = "OpusTags".encodeToByteArray()
        val opusAt = indexOf(bytes, opusSignature)
        if (opusAt >= 0) {
            val start = opusAt + opusSignature.size
            return start to (bytes.size - start)
        }
        return null
    }

    // ---- MP4 / M4A ---------------------------------------------------------

    private fun parseMp4Identity(bytes: ByteArray): TagIdentity {
        val titleName = byteArrayOf(0xA9.toByte(), 'n'.code.toByte(), 'a'.code.toByte(), 'm'.code.toByte())
        val albumArtistName = "aART".encodeToByteArray()
        val artistName = byteArrayOf(0xA9.toByte(), 'A'.code.toByte(), 'R'.code.toByte(), 'T'.code.toByte())
        return TagIdentity(
            title = parseMp4ItemText(bytes, titleName),
            artist = parseMp4ItemText(bytes, albumArtistName)
                ?: parseMp4ItemText(bytes, artistName)
        )
    }

    private fun parseMp4Lyrics(bytes: ByteArray): LyricsContent? {
        // The ©lyr item: size(4) + 0xA9 'l' 'y' 'r', then a data atom:
        // size(4) + "data" + type(4) + locale(4) + text.
        val name = byteArrayOf(0xA9.toByte(), 'l'.code.toByte(), 'y'.code.toByte(), 'r'.code.toByte())
        return parseMp4ItemText(bytes, name)?.let { LyricsContent.fromText(it) }
    }

    /** The text of one MP4 metadata item ([name] is its 4-byte item name). */
    private fun parseMp4ItemText(bytes: ByteArray, name: ByteArray): String? {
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
                return text.trim().ifBlank { null }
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
