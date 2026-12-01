package com.drdisagree.teledrive.core.media

import android.media.MediaDataSource
import com.drdisagree.teledrive.core.archive.ArchiveException
import com.drdisagree.teledrive.core.archive.PartialFetchException
import com.drdisagree.teledrive.core.archive.PartialFetchFailure
import com.drdisagree.teledrive.core.archive.ZipEntryRangeReader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking

/**
 * Serves one archive entry's bytes to a [android.media.MediaMetadataRetriever]
 * from the partial-fetch range reader (vc189, Notes 35+36): the retriever
 * asks for exactly the ranges it needs (container index, frame samples,
 * metadata head) and the reader pulls only those from the archive's ranged
 * byte source, under its fetched-bytes budget.
 *
 * Discipline:
 * - Reads are serialized on a lock: the reader is a forward-cursor machine
 *   and the retriever's native side is not documented as single-threaded.
 * - [close] is a deliberate NO-OP: the reader borrows the archive session's
 *   shared byte source, and closing it would cancel the shared Telegram
 *   download for every other fetch of that file (the ownsSource discipline
 *   of the 7z channel adapter). The session owns and closes the source.
 * - A reader refusal (budget, unservable seek, corrupt data) is recorded
 *   in [failureTag] and reported to the retriever as end-of-stream, so the
 *   grab ends and the store can name the reason from the tag instead of
 *   guessing from a null frame. Once a refusal is recorded, every later
 *   read is EOF — the poster is over, no more bytes are spent on it.
 */
internal class ArchiveEntryMediaDataSource(
    private val reader: ZipEntryRangeReader
) : MediaDataSource() {

    /** The store's failure reason tag for this grab, or null while reads are healthy. */
    @Volatile
    var failureTag: String? = null
        private set

    private val lock = Any()

    override fun readAt(position: Long, buffer: ByteArray, offset: Int, size: Int): Int {
        if (failureTag != null) return -1
        return synchronized(lock) {
            try {
                runBlocking { reader.readAt(position, buffer, offset, size) }
            } catch (refusal: PartialFetchException) {
                failureTag = when (refusal.failure) {
                    PartialFetchFailure.BUDGET -> "PARTIAL_BUDGET"
                    PartialFetchFailure.SEEK_BACK -> "PARTIAL_SEEK"
                }
                -1
            } catch (failure: ArchiveException) {
                failureTag = "EXTRACT:${failure.kind}"
                -1
            } catch (cancelled: CancellationException) {
                -1
            } catch (failure: Exception) {
                // The byte source's own failures (Telegram errors, the
                // session closing mid-grab) end the grab as EOF; the store
                // falls back to its generic decode-failure tag.
                -1
            }
        }
    }

    override fun getSize(): Long = reader.sizeBytes

    override fun close() = Unit
}
