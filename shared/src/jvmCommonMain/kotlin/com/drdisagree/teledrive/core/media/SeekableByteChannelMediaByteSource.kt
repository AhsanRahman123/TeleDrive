package com.drdisagree.teledrive.core.media

import java.nio.ByteBuffer
import java.nio.channels.NonWritableChannelException
import java.nio.channels.SeekableByteChannel
import kotlinx.coroutines.runBlocking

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

    override fun read(dst: ByteBuffer): Int {
        checkOpen()
        if (!dst.hasRemaining()) return 0
        val remaining = size() - position
        if (remaining <= 0) return -1
        val want = minOf(dst.remaining().toLong(), remaining).toInt()
        val bytes = runBlocking { source.read(position, want) }
        if (bytes.isEmpty()) return -1
        val count = minOf(bytes.size, dst.remaining())
        dst.put(bytes, 0, count)
        position += count
        return count
    }

    override fun write(src: ByteBuffer): Int = throw NonWritableChannelException()

    override fun truncate(size: Long): SeekableByteChannel =
        throw NonWritableChannelException()

    private fun checkOpen() {
        check(open) { "Seekable byte channel is closed." }
    }
}
