package com.drdisagree.teledrive.core.archive

import com.drdisagree.teledrive.core.media.MediaByteSource
import com.drdisagree.teledrive.core.media.SeekableByteChannelMediaByteSource
import java.io.OutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.apache.commons.compress.archivers.sevenz.SevenZArchiveEntry
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import org.apache.commons.compress.archivers.sevenz.SevenZMethod

/**
 * Reads a 7z archive through ranged reads only (vc189, Note 2) — the remote
 * sibling of [ZipArchiveReader], built on the same Commons Compress stack as
 * the local 7z reader ([SevenZFile] over a [SeekableByteChannelMediaByteSource]
 * adapter on the caller's byte source). Listing costs two small ranged reads
 * (the 32-byte signature header plus the header it points to); extraction
 * reads only the ranges of the entry's compressed block.
 *
 * Entries are mapped onto the ZIP path's [ZipEntryInfo] record so the
 * thumbnail session/store/policy and the preview UI need no new types:
 * - `compressedBytes = 0` (unknown — Commons Compress does not expose it
 *   publicly; parity with the local reader). The archive header's "packed"
 *   summary therefore shows 0 saved for 7z, and no rule may gate on it
 *   (vc189 Note 19 removed the one that did).
 * - `crc32 = 0` and `localHeaderOffset = 0` (unused by this backend —
 *   Commons Compress verifies its own CRCs while decoding and throws on a
 *   mismatch, which surfaces here as a typed CORRUPT failure).
 * - `method = 0` (the "extractable" sentinel the thumbnail policy accepts).
 *   Whether an entry can actually be decoded is decided at extraction: an
 *   entry whose coders the library lacks fails then, typed, never silently.
 * - `isEncrypted`: Commons Compress 1.28 exposes no flag on the entry, so an
 *   entry counts as encrypted when its content methods include
 *   AES256SHA256. Header-encrypted archives fail at listing (the library
 *   cannot read their header without a password) with the same typed failure.
 *
 * Identity is the LISTING INDEX, exactly like the local readers: 7z has no
 * name+occurrence extraction route in Commons Compress, and duplicate names
 * must each extract their own bytes.
 *
 * SOLID ARCHIVES: 7z's default layout packs entries into shared solid blocks,
 * so extracting an entry deep in a block decompresses-and-discards everything
 * before it in that block — per-entry cost is O(block offset + entry size),
 * not O(entry size). The bounds are the local path's: a 128 MiB in-memory cap
 * (the library refuses rather than allocating past it), the callers'
 * free-space preflights, and a chunked extraction loop that checks coroutine
 * cancellation between chunks, so a stop or a supersede lands within one
 * chunk instead of hanging.
 *
 * All calls must happen on a background IO thread (the channel adapter's
 * documented precondition).
 */
class SevenZRemoteArchiveReader(
    private val source: MediaByteSource,
    private val maxEntries: Int = MAX_ENTRIES
) {

    suspend fun entries(): List<ZipEntryInfo> {
        currentCoroutineContext().ensureActive()
        try {
            openArchive().use { archive ->
                val result = ArrayList<ZipEntryInfo>()
                for (entry in archive.entries) {
                    if (result.size >= maxEntries) {
                        throw ArchiveException(
                            ArchiveErrorKind.CORRUPT,
                            "This 7z archive has too many entries to open here " +
                                "(more than $maxEntries)."
                        )
                    }
                    result += mapEntry(entry)
                }
                return result
            }
        } catch (failure: ArchiveException) {
            throw failure
        } catch (failure: CancellationException) {
            // vc183 rule: cancellation is not corruption.
            throw failure
        } catch (failure: Exception) {
            throw ArchiveException(ArchiveErrorKind.CORRUPT, OPEN_FAILED_MESSAGE, failure)
        }
    }

    /**
     * Writes the bytes of the entry at [entryIndex] (in [entries] order) to
     * [out], verifying the produced length against the entry's recorded size
     * before returning (Commons Compress additionally verifies its own CRCs
     * while decoding). Cancellation between chunks propagates unwrapped.
     */
    suspend fun extract(entryIndex: Int, out: OutputStream) {
        try {
            openArchive().use { archive ->
                val entries = archive.entries.toList()
                val entry = entries.getOrNull(entryIndex)
                    ?: throw ArchiveException(
                        ArchiveErrorKind.ENTRY_NOT_FOUND,
                        "That entry is no longer in this archive. Reopen it and try again."
                    )
                if (entry.isDirectory) {
                    throw ArchiveException(
                        ArchiveErrorKind.ENTRY_NOT_FOUND,
                        "That entry is a folder, not a file."
                    )
                }
                val stream = archive.getInputStream(entry)
                    ?: throw ArchiveException(
                        ArchiveErrorKind.CORRUPT,
                        EXTRACT_FAILED_MESSAGE
                    )
                var produced = 0L
                stream.use { input ->
                    val buffer = ByteArray(CHUNK_BYTES)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val count = input.read(buffer)
                        when {
                            count < 0 -> break
                            count == 0 -> throw ArchiveException(
                                ArchiveErrorKind.CORRUPT,
                                EXTRACT_FAILED_MESSAGE
                            )
                            else -> {
                                out.write(buffer, 0, count)
                                produced += count
                            }
                        }
                    }
                }
                if (produced != entry.size) {
                    throw ArchiveException(
                        ArchiveErrorKind.CORRUPT,
                        "\"${entry.name}\" produced $produced bytes but the archive " +
                            "records ${entry.size}."
                    )
                }
                out.flush()
            }
        } catch (failure: ArchiveException) {
            throw failure
        } catch (failure: CancellationException) {
            // vc183 rule: cancellation is not corruption.
            throw failure
        } catch (failure: Exception) {
            throw ArchiveException(ArchiveErrorKind.CORRUPT, EXTRACT_FAILED_MESSAGE, failure)
        }
    }

    private fun openArchive(): SevenZFile = SevenZFile.builder()
        .setSeekableByteChannel(
            // The reader does not own the source: the service/session that
            // handed it in closes it, so per-parse channels must not.
            SeekableByteChannelMediaByteSource(source, ownsSource = false)
        )
        // The local path's proven cap: solid archives can make extraction
        // decompress a whole block, so the library refuses past 128 MiB
        // instead of allocating.
        .setMaxMemoryLimitKiB(MAX_MEMORY_LIMIT_KIB)
        .get()

    private fun mapEntry(entry: SevenZArchiveEntry): ZipEntryInfo {
        // No isEncrypted accessor exists in Commons Compress 1.28: an entry
        // is encrypted exactly when AES is among its content methods.
        val encrypted = runCatching {
            entry.getContentMethods()?.any { configuration ->
                configuration.getMethod() == SevenZMethod.AES256SHA256
            } == true
        }.getOrDefault(false)
        return ZipEntryInfo(
            name = entry.name.orEmpty(),
            isDirectory = entry.isDirectory,
            sizeBytes = entry.size.coerceAtLeast(0L),
            compressedBytes = 0L,
            method = METHOD_STORED_SENTINEL,
            crc32 = 0L,
            localHeaderOffset = 0L,
            isEncrypted = encrypted,
            modifiedAtMillis = if (entry.getHasLastModifiedDate()) {
                runCatching { entry.getLastModifiedDate()?.time ?: 0L }.getOrDefault(0L)
            } else {
                0L
            }
        )
    }

    companion object {
        /** Listing cap, ZIP parity ([ZipArchiveReader]'s MAX_ENTRIES). */
        const val MAX_ENTRIES: Int = 200_000

        /** In-memory cap for header/block decoding, the local reader's value. */
        const val MAX_MEMORY_LIMIT_KIB: Int = 128 * 1024

        private const val CHUNK_BYTES: Int = 512 * 1024

        /** The thumbnail policy's "extractable" sentinel (its METHOD_STORED). */
        private const val METHOD_STORED_SENTINEL: Int = 0

        // Wording mirrors the local 7z reader's failures, so a remote 7z and
        // the same archive downloaded read identically to the user.
        private const val OPEN_FAILED_MESSAGE: String =
            "This 7z archive could not be opened. It may be encrypted, or use a " +
                "compression method this app cannot read."
        private const val EXTRACT_FAILED_MESSAGE: String =
            "This 7z entry could not be extracted. The archive may be " +
                "encrypted, or use a compression method this app cannot read."
    }
}
