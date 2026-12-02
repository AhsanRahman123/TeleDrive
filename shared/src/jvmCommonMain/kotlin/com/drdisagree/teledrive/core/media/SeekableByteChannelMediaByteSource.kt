package com.drdisagree.teledrive.core.media

import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.NonWritableChannelException
import java.nio.channels.SeekableByteChannel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking

/**
 * A ranged read over the online copy failed even after the channel's bounded
 * retries (vc191 S10). Thrown by [SeekableByteChannelMediaByteSource] instead
 * of a bare EOF or a raw transport exception, so archive readers can tell an
 * online-read failure apart from archive damage and say so.
 */
class OnlineReadException(message: String, cause: Throwable? = null) :
    IOException(message, cause)

/**
 * Adapts a ranged [MediaByteSource] to the [SeekableByteChannel] that Apache
 * Commons Compress' `SevenZFile` reads through (vc189, Note 2) — the bridge
 * that lets a Telegram-backed 7z be listed and extracted with the same
 * ranged-read economics as a ZIP: the 7z header is two small reads, and
 * extraction reads only the entry's (solid) block ranges.
 *
 * THREADING PRECONDITION (must hold at every call site): all channel calls
 * happen on a background IO thread, because each one bridges the source's
 * suspending reads with [runBlocking]. The [runBlocking] is confined to this
 * adapter. Every current call site satisfies this: the preview resolver runs
 * on `dispatchers.io`, thumbnail fetches run on `Dispatchers.IO`, and the
 * view model's archive extractions run in IO-backed jobs. Never call this
 * channel from the main thread or from a thread another IO call depends on.
 *
 * The channel is read-only: [write] and [truncate] throw
 * [NonWritableChannelException]. [close] closes the underlying source (which
 * cancels its ranged download) unless this channel was created with
 * `ownsSource = false` — the archive readers open one channel per parse over
 * a source whose lifetime the service/session owns, so they pass false and
 * the owner closes the source.
 */
class SeekableByteChannelMediaByteSource(
    private val source: MediaByteSource,
    private val ownsSource: Boolean = true
) : SeekableByteChannel {

    private var position: Long = 0
    private var open: Boolean = true
    private var cachedSize: Long = -1

    override fun isOpen(): Boolean = open

    override fun close() {
        if (!open) return
        open = false
        if (ownsSource) source.close()
    }

    override fun size(): Long {
        checkOpen()
        if (cachedSize < 0) {
            // The archive behind a byte source is immutable for the source's
            // lifetime, so the size is fetched once and cached — SevenZFile
            // asks for it repeatedly while parsing.
            cachedSize = runBlocking { source.size() }
        }
        return cachedSize
    }

    override fun position(): Long {
        checkOpen()
        return position
    }

    override fun position(newPosition: Long): SeekableByteChannel {
        checkOpen()
        require(newPosition >= 0) { "Negative position: $newPosition" }
        position = newPosition
        return this
    }

    /**
     * FileChannel-like read semantics (vc191 S10): fill [dst] as far as the
     * source allows, and report -1 ONLY at the true end of the file
     * (position at or past [size]). The pre-fix implementation mapped any
     * single empty source answer to -1, so one transient Telegram answer
     * (TDLib's ReadFilePart errors when the requested bytes are not
     * available yet, and the byte source can then answer empty or throw
     * after its own single retry) became a false EOF inside the 7z
     * decoder and killed every entry of a solid archive with the generic
     * "could not be extracted" message — the ZIP reader never hits this
     * because its own read loop retries/awaits per chunk, and the local
     * 7z reader never hits it because a FileChannel read is exact.
     *
     * Here an empty answer or a source failure while data remains is
     * retried (each retry re-enters the byte source, which re-awaits
     * TDLib coverage for the range), bounded by [MAX_READ_FAILURES]
     * consecutive failures; past the bound the read throws
     * [OnlineReadException] carrying the last failure as its cause, so
     * the true reason survives instead of surfacing as archive damage.
     * Cancellation is never retried or wrapped (vc183 rule).
     */
    override fun read(dst: ByteBuffer): Int {
        checkOpen()
        if (!dst.hasRemaining()) return 0
        if (position >= size()) return -1
        var filled = 0
        var consecutiveFailures = 0
        var lastFailure: Exception? = null
        while (dst.hasRemaining() && position < size()) {
            val want = minOf(dst.remaining().toLong(), size() - position).toInt()
            val bytes = try {
                runBlocking { source.read(position, want) }
            } catch (failure: CancellationException) {
                throw failure
            } catch (failure: Exception) {
                lastFailure = failure
                null
            }
            if (bytes == null || bytes.isEmpty()) {
                consecutiveFailures++
                if (consecutiveFailures > MAX_READ_FAILURES) {
                    throw OnlineReadException(
                        "The online copy could not be read at offset $position.",
                        lastFailure
                    )
                }
                continue
            }
            consecutiveFailures = 0
            lastFailure = null
            val count = minOf(bytes.size, dst.remaining())
            dst.put(bytes, 0, count)
            position += count
            filled += count
        }
        return if (filled > 0) filled else -1
    }

    override fun write(src: ByteBuffer): Int = throw NonWritableChannelException()

    override fun truncate(size: Long): SeekableByteChannel =
        throw NonWritableChannelException()

    private fun checkOpen() {
        check(open) { "Seekable byte channel is closed." }
    }

    private companion object {
        /**
         * Consecutive empty/failed source answers tolerated per read before
         * the read gives up as an [OnlineReadException]. Each retry re-enters
         * the byte source's own await-and-retry discipline, so a handful of
         * retries spans several coverage waits without ever spinning hot.
         */
        const val MAX_READ_FAILURES: Int = 5
    }
}
