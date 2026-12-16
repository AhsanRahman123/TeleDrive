package com.drdisagree.teledrive.core.archive

import java.util.zip.Inflater

/** Why a partial-fetch read gave up; the store maps these onto its failure reason tags. */
enum class PartialFetchFailure {
    /** The fetched-bytes budget for one poster is exhausted. */
    BUDGET,

    /** A DEFLATE read asked for bytes behind the retained window (inflate cannot rewind). */
    SEEK_BACK
}

/** A partial-fetch read failure that is NOT archive corruption: the poster is refused, the entry is fine. */
class PartialFetchException(val failure: PartialFetchFailure, message: String) :
    Exception(message)

/**
 * Random-access reads over ONE ZIP entry's uncompressed bytes, served from
 * ranged reads of the archive (vc189, Note 35 extension) — the machinery
 * behind partial-fetch posters for the >500 MiB video class. Pranto's hard
 * rule governs this class: a poster NEVER downloads the whole entry, in any
 * trigger path; this reader is how the frame grab gets its bytes instead.
 *
 * How reads are served:
 * - STORED entries: an entry position maps directly onto an archive offset
 *   ([dataStart] + position), so every read is one ranged archive read of
 *   exactly the requested size — head, tail (moov) and frame ranges all
 *   cost only what they touch.
 * - DEFLATE entries: inflate is a forward-only stream, so the reader keeps
 *   a cursor: reads at or ahead of the cursor inflate forward (discarding
 *   the skipped span), and reads behind it are served from a small retained
 *   window of the most recently produced bytes ([WINDOW_BYTES]). A read
 *   behind the window throws [PartialFetchFailure.SEEK_BACK]. Reaching a
 *   tail index in a deflated entry therefore costs inflating up to it —
 *   which is exactly what the budget below exists to refuse.
 *
 * Every archive byte pulled through [rangeRead] is counted in
 * [fetchedBytes]; a read that would push the total over [fetchBudgetBytes]
 * throws [PartialFetchFailure.BUDGET] instead of fetching. Corrupt archive
 * data surfaces as the reader's usual typed [ArchiveException]
 * ([ArchiveErrorKind.CORRUPT]).
 *
 * NOT thread-safe and NOT re-entrant: the caller serializes reads (the
 * Android MediaDataSource adapter synchronizes on its own lock, and each
 * [rangeRead] call is itself serialized on the archive session's mutex).
 * This reader never closes anything — the archive byte source stays owned
 * by the session that created it (the ownsSource discipline of the 7z
 * channel adapter: closing a shared Telegram source would cancel the
 * shared file's download for every other fetch).
 */
class ZipEntryRangeReader internal constructor(
    private val entrySizeBytes: Long,
    entryCompressedBytes: Long,
    private val method: Int,
    private val dataStart: Long,
    private val fetchBudgetBytes: Long,
    private val rangeRead: suspend (position: Long, count: Int) -> ByteArray,
    /**
     * The shared WIRE budget this reader's reads are charged against
     * (vc191, S12), when the session bound one: the session's rangeRead
     * charges it with bytes actually pulled from Telegram and throws
     * [PartialFetchFailure.BUDGET] once it is exhausted. Exposed so the
     * caller can settle it (cancel the underlying download) when the grab
     * ends. Null for direct/test construction, where [fetchBudgetBytes]
     * alone guards the reads.
     */
    val wireBudget: com.drdisagree.teledrive.core.media.PosterWireBudget? = null
) {

    /** Archive bytes pulled so far for this poster, counted as [rangeRead] returns them. */
    var fetchedBytes: Long = 0L
        private set

    /** The entry's uncompressed size — what a frame grab sees as the file size. */
    val sizeBytes: Long get() = entrySizeBytes

    // ---- DEFLATE cursor state (unused for STORED) ----
    private val inflater: Inflater? =
        if (method == ArchiveEntryThumbnailPolicy.METHOD_DEFLATE) Inflater(true) else null
    private var compressedPosition: Long = dataStart
    private var compressedRemaining: Long = entryCompressedBytes
    private var inflateInputExhausted: Boolean = false

    /** Uncompressed position of the next byte the inflater will produce. */
    private var producedPosition: Long = 0L

    // The retained window: window[i] is the entry byte at windowStart + i.
    private var window: ByteArray = ByteArray(0)
    private var windowStart: Long = 0L

    private val scratch = ByteArray(SCRATCH_BYTES)

    /**
     * Reads up to [size] entry bytes at [position] into [buffer] at [offset],
     * MediaDataSource-style: returns the byte count, 0 for a zero-size read,
     * or -1 at/after the end of the entry.
     */
    suspend fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
        require(offset >= 0 && size >= 0 && offset + size <= buffer.size) {
            "readAt range outside the buffer"
        }
        if (size == 0) return 0
        if (position < 0L) {
            throw PartialFetchException(
                PartialFetchFailure.SEEK_BACK, "Negative read position $position."
            )
        }
        if (position >= entrySizeBytes) return -1
        val count = minOf(size.toLong(), entrySizeBytes - position).toInt()
        return if (inflater == null) {
            val chunk = budgetedRead(dataStart + position, count)
            if (chunk.isEmpty()) -1 else {
                chunk.copyInto(buffer, offset, 0, minOf(chunk.size, count))
                minOf(chunk.size, count)
            }
        } else {
            readDeflated(position, buffer, offset, count)
        }
    }

    /**
     * Copies the entry's HEAD — at most [maxBytes] uncompressed bytes
     * starting at position 0 — to [write], sequentially, and returns how
     * many bytes were produced (less than [maxBytes] only when the entry
     * itself ends first). This is the DEFLATE partial-poster serve
     * (vc202): a frame grab over the random-access [readAt] path must
     * inflate forward to wherever the container index lives, which for a
     * tail-index DEFLATE entry means inflating ~the whole entry into the
     * budget refusal — while a poster only ever needs the head of the
     * stream (container header + first cluster/GOP). The prefix copy
     * therefore inflates FORWARD FROM THE HEAD WITH EARLY STOP: it ends
     * the moment the prefix is complete and never pulls a compressed
     * byte beyond that point. Every pull still goes through
     * [budgetedRead], so the fetched-bytes budget (and, on a live
     * session, the wire budget behind it) caps the copy exactly like any
     * other read: exhausting it surfaces [PartialFetchFailure.BUDGET]
     * mid-copy and the caller discards the partial prefix.
     *
     * [write] is invoked synchronously with the reader's internal
     * scratch buffer for DEFLATE entries: the callback must consume (or
     * copy) the [Int] count of bytes before returning, never retain the
     * array. STORED entries hand over freshly read chunks instead. One
     * reader serves one poster; the copy advances the DEFLATE cursor
     * like any forward read.
     */
    suspend fun copyPrefixTo(maxBytes: Long, write: (ByteArray, Int) -> Unit): Long {
        require(maxBytes > 0) { "Prefix size must be positive." }
        var producedTotal = 0L
        if (inflater == null) {
            // STORED: sequential ranged reads over the head span only.
            while (producedTotal < maxBytes && producedTotal < entrySizeBytes) {
                val want = minOf(
                    INPUT_CHUNK_BYTES.toLong(),
                    maxBytes - producedTotal,
                    entrySizeBytes - producedTotal
                ).toInt()
                val chunk = budgetedRead(dataStart + producedTotal, want)
                if (chunk.isEmpty()) break
                val take = minOf(chunk.size, want)
                write(chunk, take)
                producedTotal += take
                if (chunk.size < want) break
            }
            return producedTotal
        }
        while (producedTotal < maxBytes) {
            val produced = produceNext() ?: break
            val take = minOf(produced.toLong(), maxBytes - producedTotal).toInt()
            if (take > 0) {
                write(scratch, take)
                producedTotal += take
            }
        }
        return producedTotal
    }

    /**
     * Copies the entry's HEAD window and TAIL window — at most
     * [headMaxBytes] uncompressed bytes from position 0 and at most
     * [tailMaxBytes] uncompressed bytes ending at the entry's end — to
     * [writeAt] AT THEIR TRUE ENTRY OFFSETS, and returns how many bytes
     * were written. The caller assembles the windows into a sparse file
     * of the entry's full length (holes read back as zeros), which a
     * container parser can then walk exactly like the real entry: box /
     * chunk headers near the head, the index (MP4 moov / MKV cues) in
     * the tail window, and the first frame's samples — which sit near
     * the head in every layout that carries its index at the tail —
     * served from the head window (vc203, the fix for the vc202 residual
     * in which a head-prefix-only serve of a tail-index DEFLATE entry
     * failed DECODE_NULL by design: the parser never saw its moov).
     *
     * Cost discipline (the vc189 hard rule is unchanged — never a
     * whole-entry pull beyond the budget):
     * - STORED: exactly two ranged reads spans are pulled — the head
     *   span and the tail span, nothing between them.
     * - DEFLATE: the tail's uncompressed bytes exist only by inflating
     *   forward from the head, so ONE forward pass produces every byte
     *   in order; chunks overlapping a window are handed to [writeAt],
     *   chunks between the windows are discarded as they are produced
     *   (memory stays at one scratch chunk — the entry is never held).
     *   Every compressed pull still goes through [budgetedRead], so the
     *   fetched-bytes budget (and, on a live session, the wire budget
     *   behind it) caps the pass exactly like any other read: a DEFLATE
     *   entry whose compressed stream is larger than the remaining
     *   budget dies mid-pass with [PartialFetchFailure.BUDGET] instead
     *   of completing — that shape (tail-index DEFLATE, compressed size
     *   above the deliberate 128 MiB ledger) remains honestly excluded,
     *   now with the true reason tag instead of DECODE_NULL.
     *
     * When the two windows overlap or meet (entry no larger than
     * head + tail) the whole entry is written, once, with no gap.
     * [writeAt] is invoked synchronously with the reader's internal
     * scratch buffer for DEFLATE entries: the callback must consume (or
     * copy) the [count] bytes starting at [start] before returning,
     * never retain the array. STORED entries hand over freshly read
     * chunks (start = 0). One reader serves one poster; the copy
     * advances the DEFLATE cursor like any forward read.
     */
    suspend fun copyHeadAndTailTo(
        headMaxBytes: Long,
        tailMaxBytes: Long,
        writeAt: (offset: Long, bytes: ByteArray, start: Int, count: Int) -> Unit
    ): Long {
        require(headMaxBytes > 0) { "Head window size must be positive." }
        require(tailMaxBytes >= 0) { "Tail window size must not be negative." }
        if (entrySizeBytes <= 0L) return 0L
        val headSpan = minOf(headMaxBytes, entrySizeBytes)
        val tailStart = if (tailMaxBytes > 0L) {
            maxOf(headSpan, entrySizeBytes - tailMaxBytes)
        } else {
            entrySizeBytes
        }
        var written = 0L
        if (inflater == null) {
            // STORED: two independent ranged spans, head then tail.
            var position = 0L
            while (position < headSpan) {
                val want = minOf(INPUT_CHUNK_BYTES.toLong(), headSpan - position).toInt()
                val chunk = budgetedRead(dataStart + position, want)
                if (chunk.isEmpty()) return written
                val take = minOf(chunk.size, want)
                writeAt(position, chunk, 0, take)
                written += take
                position += take
                if (chunk.size < want) return written
            }
            var tailPosition = tailStart
            while (tailPosition < entrySizeBytes) {
                val want = minOf(
                    INPUT_CHUNK_BYTES.toLong(), entrySizeBytes - tailPosition
                ).toInt()
                val chunk = budgetedRead(dataStart + tailPosition, want)
                if (chunk.isEmpty()) return written
                val take = minOf(chunk.size, want)
                writeAt(tailPosition, chunk, 0, take)
                written += take
                tailPosition += take
                if (chunk.size < want) return written
            }
            return written
        }
        // DEFLATE: one forward pass; write only the spans that overlap a
        // window, discard the middle as it streams past.
        while (true) {
            val produced = produceNext() ?: break
            val chunkStart = producedPosition - produced
            val chunkEnd = chunkStart + produced
            // Head overlap: [chunkStart, min(chunkEnd, headSpan)).
            if (chunkStart < headSpan) {
                val take = (minOf(chunkEnd, headSpan) - chunkStart).toInt()
                if (take > 0) {
                    writeAt(chunkStart, scratch, 0, take)
                    written += take
                }
            }
            // Tail overlap: [max(chunkStart, tailStart), chunkEnd).
            if (chunkEnd > tailStart) {
                val from = maxOf(chunkStart, tailStart)
                val take = (chunkEnd - from).toInt()
                if (take > 0) {
                    writeAt(from, scratch, (from - chunkStart).toInt(), take)
                    written += take
                }
            }
        }
        return written
    }

    private suspend fun readDeflated(
        position: Long,
        buffer: ByteArray,
        offset: Int,
        count: Int
    ): Int {
        if (position < producedPosition) {
            // Behind the cursor: only the retained window can serve it.
            if (position < windowStart) {
                throw PartialFetchException(
                    PartialFetchFailure.SEEK_BACK,
                    "Read at $position is behind the retained window (starts $windowStart)."
                )
            }
            val available = minOf(count.toLong(), producedPosition - position).toInt()
            val from = (position - windowStart).toInt()
            window.copyInto(buffer, offset, from, from + available)
            return available
        }
        // At/ahead of the cursor: inflate forward, discarding the skipped
        // span into the window, then produce the requested span.
        var written = 0
        while (written < count) {
            val target = position + written
            val produced = produceNext()
                ?: break // the stream ended exactly at producedPosition
            val chunkStart = producedPosition - produced
            val skip = maxOf(0L, target - chunkStart).toInt()
            val take = minOf(produced - skip, count - written)
            if (take > 0) {
                scratch.copyInto(buffer, offset + written, skip, skip + take)
                written += take
            }
        }
        return if (written == 0) -1 else written
    }

    /**
     * Inflates the next chunk into [scratch], appends it to the window and
     * advances [producedPosition]; returns the chunk size, or null when the
     * deflate stream is finished and fully drained.
     */
    private suspend fun produceNext(): Int? {
        val inflater = inflater ?: return null
        while (true) {
            if (inflater.finished()) return null
            if (inflater.needsInput()) {
                if (!feedInflater()) return null
            }
            val count = inflater.inflate(scratch)
            when {
                count > 0 -> {
                    appendToWindow(scratch, count, producedPosition)
                    producedPosition += count
                    return count
                }
                inflater.finished() -> return null
                inflater.needsDictionary() -> throw ArchiveException(
                    ArchiveErrorKind.CORRUPT,
                    "The entry needs a preset dictionary and cannot be read."
                )
                inflater.needsInput() -> {
                    if (inflateInputExhausted) {
                        throw ArchiveException(
                            ArchiveErrorKind.CORRUPT,
                            "The compressed data of the entry is truncated."
                        )
                    }
                    // Loop: feed more input and retry.
                }
                else -> throw ArchiveException(
                    ArchiveErrorKind.CORRUPT,
                    "The compressed data of the entry is damaged."
                )
            }
        }
    }

    /** Feeds the inflater its next compressed chunk; false when no input remains. */
    private suspend fun feedInflater(): Boolean {
        if (compressedRemaining <= 0L) {
            inflateInputExhausted = true
            return false
        }
        val want = minOf(INPUT_CHUNK_BYTES.toLong(), compressedRemaining).toInt()
        val chunk = budgetedRead(compressedPosition, want)
        if (chunk.isEmpty()) {
            inflateInputExhausted = true
            return false
        }
        val consumed = minOf(chunk.size.toLong(), compressedRemaining).toInt()
        inflater!!.setInput(chunk, 0, consumed)
        compressedPosition += consumed
        compressedRemaining -= consumed
        return true
    }

    /** Appends [count] freshly produced bytes (at [chunkPosition]) to the retained window. */
    private fun appendToWindow(bytes: ByteArray, count: Int, chunkPosition: Long) {
        if (chunkPosition + count <= windowStart) return
        if (chunkPosition > windowStart + window.size) {
            // Disjoint production (should not happen with a forward cursor,
            // but never corrupt the window's position mapping): restart it.
            window = bytes.copyOf(count)
            windowStart = chunkPosition
        } else {
            val merged = ByteArray(window.size + count)
            window.copyInto(merged, 0)
            bytes.copyInto(merged, window.size, 0, count)
            window = merged
        }
        if (window.size > WINDOW_BYTES) {
            val drop = window.size - WINDOW_BYTES
            window = window.copyOfRange(drop, window.size)
            windowStart += drop
        }
    }

    /**
     * One archive read under the fetched-bytes budget: a read that would push
     * [fetchedBytes] over [fetchBudgetBytes] is refused BEFORE it is issued,
     * so the budget is a hard ceiling on issued reads, not an after-the-fact
     * observation.
     */
    private suspend fun budgetedRead(position: Long, count: Int): ByteArray {
        if (fetchedBytes + count > fetchBudgetBytes) {
            throw PartialFetchException(
                PartialFetchFailure.BUDGET,
                "Partial poster budget of $fetchBudgetBytes bytes exhausted " +
                    "($fetchedBytes already fetched, $count more requested)."
            )
        }
        val chunk = rangeRead(position, count)
        fetchedBytes += chunk.size
        return chunk
    }

    private companion object {
        /** Compressed input chunk: matches the thumbnail session's 1 MiB buffered chunking (vc240). */
        const val INPUT_CHUNK_BYTES: Int = 1024 * 1024

        /** Inflate output chunk, and the unit the DEFLATE cursor advances by. */
        const val SCRATCH_BYTES: Int = 512 * 1024

        /**
         * How much produced output the DEFLATE cursor retains for backward
         * reads. Frame grabs re-read small spans near the cursor (box
         * headers, the sample just parsed); 2 MiB covers those without
         * turning the reader into a cache of the entry.
         */
        const val WINDOW_BYTES: Int = 2 * 1024 * 1024
    }
}
