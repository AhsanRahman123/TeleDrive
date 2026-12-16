package com.drdisagree.teledrive.core.archive

import com.drdisagree.teledrive.core.media.LocalFileByteSource
import com.drdisagree.teledrive.presentation.preview.ArchiveEntry
import kotlinx.coroutines.runBlocking
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.CompressorStreamFactory
import java.io.File
import java.io.OutputStream

/**
 * The archive formats this app can open from a LOCAL copy. ZIP/CBZ joined in
 * vc241: a local-only ZIP previously listed its entries but every row was
 * dead (no local extraction route was registered for it), while 7z/TAR rows
 * were wired in the view model but unreachable from the Android list. All
 * formats now extract by listing index through [localArchiveReader]. RAR is
 * held (junrar is a separate, deliberate dependency decision).
 */
enum class LocalArchiveFormat {
    ZIP,
    CBZ,
    SEVEN_Z,
    TAR,
    TAR_COMPRESSED;

    /** The [com.drdisagree.teledrive.presentation.preview.PreviewContent.Archive] format label. */
    val archiveLabel: String
        get() = when (this) {
            ZIP -> "ZIP"
            CBZ -> "CBZ"
            SEVEN_Z -> "7Z"
            TAR -> "TAR"
            TAR_COMPRESSED -> "TAR (compressed)"
        }

    companion object {
        fun fromMimeType(mimeType: String): LocalArchiveFormat? = when (mimeType) {
            "application/zip" -> ZIP
            "application/vnd.comicbook+zip" -> CBZ
            "application/x-7z-compressed" -> SEVEN_Z
            "application/x-tar" -> TAR
            "application/x-compressed-tar" -> TAR_COMPRESSED
            else -> null
        }

        fun fromArchiveLabel(label: String): LocalArchiveFormat? = when (label) {
            "ZIP" -> ZIP
            "CBZ" -> CBZ
            "7Z" -> SEVEN_Z
            "TAR" -> TAR
            "TAR (compressed)" -> TAR_COMPRESSED
            else -> null
        }
    }
}

/**
 * Lists and extracts a local archive file. Identity is the LISTING INDEX —
 * the position in [list]'s result — exactly like the ZIP viewer's model, so
 * duplicate names each extract their own bytes. Implementations are stateless
 * and reopen the file per call.
 */
interface LocalArchiveReader {
    fun list(file: File): List<ArchiveEntry>

    /**
     * vc240 item 16: listing plus whether a cap cut it short — a
     * silently truncated listing reads as the whole archive.
     */
    fun listListing(file: File): ArchiveListing = ArchiveListing(list(file), truncated = false)

    /**
     * Writes the bytes of the entry at [entryIndex] in [list]'s order to [output].
     *
     * vc206: [shouldAbort] is polled between copy chunks (never mid-chunk),
     * so a superseded or dismissed preview load stops instead of copying to
     * the end of the entry once data is flowing. One phase is beyond its
     * reach by construction: for an entry deep in a 7z solid block, Commons
     * Compress decompresses-and-discards the block prefix INSIDE
     * getInputStream, before the first copy chunk — the library offers no
     * hook there. That phase is bounded by the block prefix and the caller
     * runs it off the UI thread (see PreviewViewModel vc206), so it can
     * never wedge the app; an abandoned load's late result is discarded by
     * the caller's supersede guard. When the probe fires, extraction
     * throws [kotlinx.coroutines.CancellationException], which every caller
     * on this surface already treats as cancellation, not corruption. The
     * default never aborts (downloads keep their existing
     * run-to-completion semantics).
     */
    fun extract(
        file: File,
        entryIndex: Int,
        output: OutputStream,
        // vc241: when the listing the user tapped came from a different
        // lister than this reader (local ZIP lists via zip4j first), the
        // caller passes the tapped entry's name and extraction refuses —
        // honestly, never silently extracting a neighbour — if the entry
        // at [entryIndex] in this reader's own listing is not that entry.
        // Declared before [shouldAbort] so trailing-lambda callers keep
        // binding to the abort probe.
        expectedEntryName: String? = null,
        shouldAbort: () -> Boolean = { false }
    )
}

/** vc240 item 16: entries plus the honest truncation flag. */
data class ArchiveListing(
    val entries: List<ArchiveEntry>,
    val truncated: Boolean
)

fun localArchiveReader(format: LocalArchiveFormat): LocalArchiveReader = when (format) {
    LocalArchiveFormat.ZIP, LocalArchiveFormat.CBZ -> ZipLocalArchiveReader
    LocalArchiveFormat.SEVEN_Z -> SevenZLocalArchiveReader
    LocalArchiveFormat.TAR -> TarLocalArchiveReader(compressed = false)
    LocalArchiveFormat.TAR_COMPRESSED -> TarLocalArchiveReader(compressed = true)
}

object SevenZLocalArchiveReader : LocalArchiveReader {

    /** vc241: listing cap with honest truncation, ZIP-reader parity. */
    const val MAX_SEVEN_Z_ENTRIES = 200_000

    /** vc206: decode chunk for the abort-polled copy loop (see extractOnce). */
    private const val EXTRACT_CHUNK_BYTES: Int = 512 * 1024

    /** vc206: bounded zero-read tolerance, mirroring the remote reader's vc191 S10 bound. */
    private const val MAX_ZERO_READS: Int = 10

    override fun list(file: File): List<ArchiveEntry> = listListing(file).entries

    override fun listListing(file: File): ArchiveListing =
        // vc200: the shared memory-limit ladder (see SevenZMemoryLimitLadder
        // in :shared) — a header whose statistics estimate exceeds a rung
        // retries at the next instead of failing the listing. Size mapping
        // is the library's own: Commons Compress assigns 0 exactly to
        // entries the header flags as empty-stream (see the remote
        // reader's mapEntry note) — proven header data, not a reader bug.
        SevenZMemoryLimitLadder.withRetryBlocking { limitKiB ->
            open(file, limitKiB).use { archive ->
                val rawEntries = archive.entries.toList()
                // vc210: real packed sizes from the SHARED recovery in
                // :shared (SevenZPackedSizes.kt) — the same code the
                // remote reader uses since vc209. Commons Compress
                // exposes no public per-entry packed size; the recovery
                // reads the parsed header's pack streams and attributes
                // folder totals to entries (solid shares sum exactly to
                // the folder total, so the header the UI sums from these
                // entries shows the archive's true packed total). Any
                // recovery failure falls back to all-zeros inside the
                // shared function, never to a failed listing. Extraction
                // below is untouched — this changes size reporting only.
                val packedSizes = sevenZPackedSizes(archive, rawEntries)
                val shown = rawEntries.take(MAX_SEVEN_Z_ENTRIES)
                val entries = shown.mapIndexed { index, header ->
                    ArchiveEntry(
                        name = header.name.orEmpty(),
                        sizeBytes = header.size.coerceAtLeast(0L),
                        compressedBytes = packedSizes.getOrElse(index) { 0L }
                            .coerceAtLeast(0L),
                        isDirectory = header.isDirectory
                    )
                }
                ArchiveListing(entries, truncated = rawEntries.size > shown.size)
            }
        }

    override fun extract(
        file: File,
        entryIndex: Int,
        output: OutputStream,
        expectedEntryName: String?,
        shouldAbort: () -> Boolean
    ) {
        try {
            // vc200: same ladder as the remote reader. A memory failure is
            // retried at the next rung ONLY while nothing has been written
            // yet (the decoder gate fires at stream construction); once
            // bytes have flowed it is converted to the typed failure below
            // instead of retrying into duplicated output.
            SevenZMemoryLimitLadder.withRetryBlocking { limitKiB ->
                extractOnce(file, entryIndex, output, limitKiB, shouldAbort, expectedEntryName)
            }
        } catch (failure: ArchiveException) {
            throw failure
        } catch (failure: kotlinx.coroutines.CancellationException) {
            // vc183: cancellation is not corruption (see ZipArchiveReader).
            throw failure
        } catch (failure: Exception) {
            // Header-encrypted archives fail at open, content-encrypted
            // entries and unsupported codecs/filters fail here. vc200: the
            // message is the remote reader's classifier (now shared), so a
            // memory-limit refusal past the ladder's ceiling, an
            // unsupported method and encryption each name their true cause
            // instead of one generic guess.
            throw ArchiveException(
                ArchiveErrorKind.CORRUPT,
                sevenZFailureMessage(failure, opening = false),
                failure
            )
        } catch (failure: Error) {
            // vc203: the local twin of the remote reader's containment —
            // a decoder Error (large-dictionary OutOfMemoryError) becomes
            // this entry's typed failure, never a process kill.
            throw ArchiveException(
                ArchiveErrorKind.CORRUPT,
                sevenZFailureMessage(failure, opening = false),
                failure
            )
        }
    }

    private fun extractOnce(
        file: File,
        entryIndex: Int,
        output: OutputStream,
        limitKiB: Int,
        shouldAbort: () -> Boolean,
        expectedEntryName: String?
    ) {
        val counting = CountingOutputStream(output)
        try {
            open(file, limitKiB).use { archive ->
                val entry = archive.entries.toList().getOrNull(entryIndex)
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
                checkExpectedEntryName(expectedEntryName, entry.name.orEmpty())
                val stream = archive.getInputStream(entry)
                    ?: throw ArchiveException(
                        ArchiveErrorKind.CORRUPT,
                        "This 7z entry could not be read."
                    )
                // vc206: chunked copy instead of copyTo, for two reasons.
                // (1) The abort probe is polled per chunk, so a superseded
                // or dismissed load stops within one chunk once the
                // entry's own data is flowing (the library's prefix skip
                // inside getInputStream above is not probe-reachable —
                // see the interface doc). (2) A
                // decoder that stays silent forever is a typed failure
                // after a bounded run of zero reads (the remote reader's
                // vc191 S10 discipline), not an infinite spin — copyTo
                // tolerated zero reads without any bound.
                stream.use { input ->
                    val buffer = ByteArray(EXTRACT_CHUNK_BYTES)
                    var consecutiveZeroReads = 0
                    while (true) {
                        if (shouldAbort()) {
                            throw kotlinx.coroutines.CancellationException(
                                "7z entry extraction aborted by its caller."
                            )
                        }
                        val count = input.read(buffer)
                        when {
                            count < 0 -> break
                            count == 0 -> {
                                consecutiveZeroReads++
                                if (consecutiveZeroReads > MAX_ZERO_READS) {
                                    throw ArchiveException(
                                        ArchiveErrorKind.CORRUPT,
                                        "The 7z decoder stopped producing data for " +
                                            "\"${entry.name}\". The archive may be damaged."
                                    )
                                }
                            }
                            else -> {
                                consecutiveZeroReads = 0
                                // vc240 item 18: mirror ZIP — abort
                                // mid-write when output exceeds the
                                // recorded entry size (zip-bomb guard),
                                // instead of writing unbounded first.
                                // Empty-stream entries record 0 and
                                // produce 0; any byte from one is the
                                // same violation.
                                if (counting.bytesWritten + count > entry.size) {
                                    throw ArchiveException(
                                        ArchiveErrorKind.CORRUPT,
                                        "This 7z entry produced more data than " +
                                            "its recorded size. The archive may be damaged."
                                    )
                                }
                                counting.write(buffer, 0, count)
                            }
                        }
                    }
                }
                if (counting.bytesWritten != entry.size) {
                    throw ArchiveException(
                        ArchiveErrorKind.CORRUPT,
                        "This 7z entry produced ${counting.bytesWritten} of " +
                            "${entry.size} recorded bytes. The archive may be damaged."
                    )
                }
            }
        } catch (failure: org.apache.commons.compress.MemoryLimitException) {
            if (counting.bytesWritten > 0L) {
                throw ArchiveException(
                    ArchiveErrorKind.CORRUPT,
                    sevenZFailureMessage(failure, opening = false),
                    failure
                )
            }
            throw failure
        }
    }

    /** Counts bytes written through to [delegate]; the ladder's produced-guard. */
    private class CountingOutputStream(
        private val delegate: OutputStream
    ) : OutputStream() {
        var bytesWritten: Long = 0L
            private set

        override fun write(b: Int) {
            delegate.write(b)
            bytesWritten++
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            delegate.write(b, off, len)
            bytesWritten += len
        }

        override fun flush() = delegate.flush()
    }

    private fun open(file: File, limitKiB: Int): SevenZFile = SevenZFile.builder()
        // vc200: the current rung of the shared ladder (128 MiB first —
        // the value this reader has always used — climbing to the
        // deliberate ceiling (1536 MiB since vc205) only when an archive's
        // dictionary demands it). The
        // ladder lives in :shared (SevenZMemoryLimitLadder); :ui depends
        // on :shared, so there is no second copy to keep in step.
        .setMaxMemoryLimitKiB(limitKiB)
        .setFile(file)
        .get()
}

class TarLocalArchiveReader(private val compressed: Boolean) : LocalArchiveReader {

    override fun list(file: File): List<ArchiveEntry> = listListing(file).entries

    override fun listListing(file: File): ArchiveListing = open(file).use { archive ->
        val entries = buildList {
            while (size < MAX_TAR_ENTRIES) {
                val entry = archive.nextEntry ?: break
                val sizeBytes = entry.size.coerceAtLeast(0L)
                add(
                    ArchiveEntry(
                        name = entry.name,
                        sizeBytes = sizeBytes,
                        // vc240 item 16: plain TAR stores entries
                        // uncompressed — stored == size, not 0 (the
                        // header claimed "0 B stored, 100% saved").
                        // Compressed TAR's per-entry packed size is
                        // genuinely unknown: 0, and the header says so.
                        compressedBytes = if (compressed) 0L else sizeBytes,
                        isDirectory = entry.isDirectory
                    )
                )
            }
        }
        // One probe past the cap: more entries exist than are shown.
        val truncated = entries.size >= MAX_TAR_ENTRIES && archive.nextEntry != null
        ArchiveListing(entries, truncated)
    }

    override fun extract(
        file: File,
        entryIndex: Int,
        output: OutputStream,
        expectedEntryName: String?,
        shouldAbort: () -> Boolean
    ) {
        try {
            open(file).use { archive ->
                // TAR has no index: extraction is a sequential scan to the
                // target entry, so cost is O(position). The stream bounds
                // reads to the current entry, so the chunk loop stops at
                // its end exactly like the copyTo it replaces.
                var index = -1
                while (true) {
                    val entry = archive.nextEntry
                        ?: throw ArchiveException(
                            ArchiveErrorKind.ENTRY_NOT_FOUND,
                            "That entry is no longer in this archive. Reopen it and try again."
                        )
                    index++
                    if (index == entryIndex) {
                        if (entry.isDirectory) {
                            throw ArchiveException(
                                ArchiveErrorKind.ENTRY_NOT_FOUND,
                                "That entry is a folder, not a file."
                            )
                        }
                        checkExpectedEntryName(expectedEntryName, entry.name)
                        // vc206: chunked copy with the abort probe polled
                        // per chunk, like the 7z reader — a TAR scan can
                        // also be long, and the preview caller must be able
                        // to stop it.
                        val buffer = ByteArray(EXTRACT_CHUNK_BYTES)
                        while (true) {
                            if (shouldAbort()) {
                                throw kotlinx.coroutines.CancellationException(
                                    "TAR entry extraction aborted by its caller."
                                )
                            }
                            val count = archive.read(buffer)
                            if (count < 0) break
                            if (count > 0) output.write(buffer, 0, count)
                        }
                        return
                    }
                }
            }
        } catch (failure: ArchiveException) {
            throw failure
        } catch (failure: kotlinx.coroutines.CancellationException) {
            // vc183: cancellation is not corruption (see ZipArchiveReader).
            throw failure
        } catch (failure: Exception) {
            throw ArchiveException(
                ArchiveErrorKind.CORRUPT,
                "This TAR entry could not be extracted. The archive may be damaged.",
                failure
            )
        }
    }

    private fun open(file: File): TarArchiveInputStream {
        val input = file.inputStream().buffered()
        val stream = if (compressed) {
            CompressorStreamFactory().createCompressorInputStream(input)
        } else {
            input
        }
        return TarArchiveInputStream(stream)
    }

    companion object {
        /** The listing cap the TAR path has always had (ZIP's reader cap is separate). */
        const val MAX_TAR_ENTRIES = 5_000

        /** vc206: copy chunk for the abort-polled extraction loop. */
        private const val EXTRACT_CHUNK_BYTES: Int = 512 * 1024
    }
}

/** vc241: the tapped-entry identity guard shared by every local reader. */
internal fun checkExpectedEntryName(expectedEntryName: String?, actualEntryName: String) {
    if (expectedEntryName != null && expectedEntryName != actualEntryName) {
        throw ArchiveException(
            ArchiveErrorKind.ENTRY_NOT_FOUND,
            "This archive changed since it was listed. Reopen it and try again."
        )
    }
}

/**
 * vc241: local ZIP/CBZ extraction through the app's own ranged
 * [ZipArchiveReader] over a [LocalFileByteSource] — the same reader, CRC and
 * produced-size verification, password and unsupported-method refusals as the
 * remote route, so a local-only ZIP behaves exactly like a remote one except
 * no bytes leave the device. The interface is synchronous and every caller
 * already extracts on an IO thread, so the reader's suspending ranged reads
 * are bridged with runBlocking over the local file source (which never
 * actually suspends). Listing identity is the central-directory index; the
 * [expectedEntryName] guard covers listings produced by zip4j.
 */
object ZipLocalArchiveReader : LocalArchiveReader {

    override fun list(file: File): List<ArchiveEntry> = listListing(file).entries

    override fun listListing(file: File): ArchiveListing {
        val source = LocalFileByteSource(file)
        try {
            val entries = runBlocking { ZipArchiveReader(source).entries() }
            return ArchiveListing(
                entries.map { entry ->
                    ArchiveEntry(
                        name = entry.name,
                        sizeBytes = entry.sizeBytes,
                        compressedBytes = entry.compressedBytes,
                        isDirectory = entry.isDirectory,
                        modifiedAtMillis = entry.modifiedAtMillis,
                        dataOffset = entry.localHeaderOffset
                    )
                },
                truncated = false
            )
        } finally {
            source.close()
        }
    }

    override fun extract(
        file: File,
        entryIndex: Int,
        output: OutputStream,
        expectedEntryName: String?,
        shouldAbort: () -> Boolean
    ) {
        val source = LocalFileByteSource(file)
        try {
            runBlocking {
                val reader = ZipArchiveReader(source)
                val entry = reader.entries().getOrNull(entryIndex)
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
                checkExpectedEntryName(expectedEntryName, entry.name)
                // The abort probe rides the output stream: the reader
                // writes in bounded chunks, so a superseded preview or a
                // cancelled extract stops within one chunk.
                reader.extract(entry, AbortCheckingOutputStream(output, shouldAbort))
            }
        } catch (failure: kotlinx.coroutines.CancellationException) {
            throw failure
        } finally {
            source.close()
        }
    }

    private class AbortCheckingOutputStream(
        private val delegate: OutputStream,
        private val shouldAbort: () -> Boolean
    ) : OutputStream() {
        override fun write(b: Int) {
            checkAbort()
            delegate.write(b)
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            checkAbort()
            delegate.write(b, off, len)
        }

        override fun flush() = delegate.flush()

        private fun checkAbort() {
            if (shouldAbort()) {
                throw kotlinx.coroutines.CancellationException(
                    "ZIP entry extraction aborted by its caller."
                )
            }
        }
    }
}
