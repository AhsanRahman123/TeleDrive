package com.drdisagree.teledrive.core.archive

import com.drdisagree.teledrive.presentation.preview.ArchiveEntry
import org.apache.commons.compress.archivers.sevenz.SevenZFile
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.CompressorStreamFactory
import java.io.File
import java.io.OutputStream

/**
 * The non-ZIP archive formats this app can open from a LOCAL copy, via the
 * commons-compress copy already shipped for listing them. ZIP is deliberately
 * absent: ZIP keeps its own zip4j / [ZipArchiveReader] path (local and remote)
 * and nothing here touches it. RAR is held (junrar is a separate, deliberate
 * dependency decision), and remote browsing of these formats is held by
 * design — they have no ranged central directory, so the honest route stays
 * "download the whole archive, then open the local copy".
 */
enum class LocalArchiveFormat {
    SEVEN_Z,
    TAR,
    TAR_COMPRESSED;

    /** The [com.drdisagree.teledrive.presentation.preview.PreviewContent.Archive] format label. */
    val archiveLabel: String
        get() = when (this) {
            SEVEN_Z -> "7Z"
            TAR -> "TAR"
            TAR_COMPRESSED -> "TAR (compressed)"
        }

    companion object {
        fun fromMimeType(mimeType: String): LocalArchiveFormat? = when (mimeType) {
            "application/x-7z-compressed" -> SEVEN_Z
            "application/x-tar" -> TAR
            "application/x-compressed-tar" -> TAR_COMPRESSED
            else -> null
        }

        fun fromArchiveLabel(label: String): LocalArchiveFormat? = when (label) {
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

    /** Writes the bytes of the entry at [entryIndex] in [list]'s order to [output]. */
    fun extract(file: File, entryIndex: Int, output: OutputStream)
}

fun localArchiveReader(format: LocalArchiveFormat): LocalArchiveReader = when (format) {
    LocalArchiveFormat.SEVEN_Z -> SevenZLocalArchiveReader
    LocalArchiveFormat.TAR -> TarLocalArchiveReader(compressed = false)
    LocalArchiveFormat.TAR_COMPRESSED -> TarLocalArchiveReader(compressed = true)
}

object SevenZLocalArchiveReader : LocalArchiveReader {

    override fun list(file: File): List<ArchiveEntry> =
        // vc200: the shared memory-limit ladder (see SevenZMemoryLimitLadder
        // in :shared) — a header whose statistics estimate exceeds a rung
        // retries at the next instead of failing the listing. Size mapping
        // is the library's own: Commons Compress assigns 0 exactly to
        // entries the header flags as empty-stream (see the remote
        // reader's mapEntry note) — proven header data, not a reader bug.
        SevenZMemoryLimitLadder.withRetryBlocking { limitKiB ->
            open(file, limitKiB).use { archive ->
                archive.entries.map { header ->
                    ArchiveEntry(
                        name = header.name.orEmpty(),
                        sizeBytes = header.size.coerceAtLeast(0L),
                        // Commons Compress does not expose this 7z value publicly.
                        compressedBytes = 0L,
                        isDirectory = header.isDirectory
                    )
                }
            }
        }

    override fun extract(file: File, entryIndex: Int, output: OutputStream) {
        try {
            // vc200: same ladder as the remote reader. A memory failure is
            // retried at the next rung ONLY while nothing has been written
            // yet (the decoder gate fires at stream construction); once
            // bytes have flowed it is converted to the typed failure below
            // instead of retrying into duplicated output.
            SevenZMemoryLimitLadder.withRetryBlocking { limitKiB ->
                extractOnce(file, entryIndex, output, limitKiB)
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
        limitKiB: Int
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
                val stream = archive.getInputStream(entry)
                    ?: throw ArchiveException(
                        ArchiveErrorKind.CORRUPT,
                        "This 7z entry could not be read."
                    )
                stream.use { it.copyTo(counting) }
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

    override fun list(file: File): List<ArchiveEntry> = open(file).use { archive ->
        buildList {
            while (size < MAX_TAR_ENTRIES) {
                val entry = archive.nextEntry ?: break
                add(
                    ArchiveEntry(
                        name = entry.name,
                        sizeBytes = entry.size.coerceAtLeast(0L),
                        compressedBytes = 0L,
                        isDirectory = entry.isDirectory
                    )
                )
            }
        }
    }

    override fun extract(file: File, entryIndex: Int, output: OutputStream) {
        try {
            open(file).use { archive ->
                // TAR has no index: extraction is a sequential scan to the
                // target entry, so cost is O(position). The stream bounds
                // reads to the current entry, so copyTo stops at its end.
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
                        archive.copyTo(output)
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
    }
}
