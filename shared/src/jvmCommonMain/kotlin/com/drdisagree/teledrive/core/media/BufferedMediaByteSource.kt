package com.drdisagree.teledrive.core.media

/**
 * Chunk-buffered [MediaByteSource]: a read that misses the retained
 * chunks pulls one [chunkSize] chunk (or the requested count, when
 * larger) from the underlying source and serves from it.
 *
 * vc240 (speed F): [maxChunks] > 1 keeps an LRU of chunks — the archive
 * thumbnail session uses 1 MiB x 2 so a retriever's head -> tail -> head
 * hops (container index at the tail, frame samples at the head) do not
 * re-pull the head chunk on every hop. The defaults (512 KiB x 1) are
 * the pre-vc240 behaviour and stay what the player data sources use.
 */
class BufferedMediaByteSource(
    private val source: MediaByteSource,
    private val chunkSize: Int = DEFAULT_CHUNK_SIZE,
    private val maxChunks: Int = 1
) : MediaByteSource {

    private class Chunk(val start: Long, val bytes: ByteArray)

    /** Retained chunks, most-recently-used first. Guarded by [lock]. */
    private val chunks = mutableListOf<Chunk>()
    private val lock = Any()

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
        synchronized(lock) {
            val hit = chunks.firstOrNull { holds(it, position) }
            if (hit != null) {
                // LRU touch: most-recently-used first.
                chunks.remove(hit)
                chunks.add(0, hit)
                return serve(hit, position, count)
            }
        }
        val chunk = source.read(position, maxOf(count, chunkSize))
        pulled.addAndGet(chunk.size.toLong())
        if (chunk.isEmpty()) return chunk
        val retained = Chunk(position, chunk)
        synchronized(lock) {
            chunks.removeAll { it.start == position }
            chunks.add(0, retained)
            while (chunks.size > maxChunks.coerceAtLeast(1)) {
                chunks.removeAt(chunks.lastIndex)
            }
        }
        return serve(retained, position, count)
    }

    private fun holds(chunk: Chunk, position: Long): Boolean =
        position >= chunk.start && position < chunk.start + chunk.bytes.size

    private fun serve(chunk: Chunk, position: Long, count: Int): ByteArray {
        val from = (position - chunk.start).toInt()
        return chunk.bytes.copyOfRange(from, minOf(from + count, chunk.bytes.size))
    }

    override fun close() {
        synchronized(lock) { chunks.clear() }
        source.close()
    }

    companion object {
        const val DEFAULT_CHUNK_SIZE = 512 * 1024

        /** vc240: archive thumbnail session buffering (1 MiB chunks, head+tail retained). */
        const val ARCHIVE_THUMB_CHUNK_SIZE = 1024 * 1024
        const val ARCHIVE_THUMB_MAX_CHUNKS = 2
    }
}
