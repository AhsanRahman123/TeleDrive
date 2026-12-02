package com.drdisagree.teledrive.core.media

class BufferedMediaByteSource(
    private val source: MediaByteSource,
    private val chunkSize: Int = DEFAULT_CHUNK_SIZE
) : MediaByteSource {

    private var buffer = ByteArray(0)
    private var bufferStart = -1L

    private val pulled = java.util.concurrent.atomic.AtomicLong(0L)

    /**
     * Total bytes this source has pulled from its underlying source so far
     * (vc191, S12): the WIRE-side count — every chunk fetched at
     * [chunkSize] rounding, including bytes a seek later evicts unread.
     * The partial-poster wire budget charges the delta of this counter
     * across each of its reads, which is what makes the budget bind real
     * Telegram traffic instead of logical bytes served from the buffer.
     */
    val totalPulledBytes: Long
        get() = pulled.get()

    override suspend fun size(): Long = source.size()

    override suspend fun read(position: Long, count: Int): ByteArray {
        if (count <= 0) return ByteArray(0)
        if (!holds(position)) {
            val chunk = source.read(position, maxOf(count, chunkSize))
            pulled.addAndGet(chunk.size.toLong())
            if (chunk.isEmpty()) return chunk
            buffer = chunk
            bufferStart = position
        }
        val from = (position - bufferStart).toInt()
        return buffer.copyOfRange(from, minOf(from + count, buffer.size))
    }

    private fun holds(position: Long): Boolean =
        bufferStart >= 0 && position >= bufferStart && position < bufferStart + buffer.size

    override fun close() {
        buffer = ByteArray(0)
        bufferStart = -1L
        source.close()
    }

    private companion object {
        const val DEFAULT_CHUNK_SIZE = 512 * 1024
    }
}
