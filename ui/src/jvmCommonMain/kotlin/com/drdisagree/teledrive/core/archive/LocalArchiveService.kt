package com.drdisagree.teledrive.core.archive

import com.drdisagree.teledrive.core.files.DownloadWriter
import com.drdisagree.teledrive.core.files.MimeTypes
import com.drdisagree.teledrive.data.repository.FolderPathResolver
import com.drdisagree.teledrive.domain.model.DriveFile
import java.io.File
import java.io.OutputStream

/**
 * Extracts single entries out of a LOCAL archive (ZIP/CBZ/7z/TAR since
 * vc241) — the sibling of [RemoteArchiveService] for copies already on this
 * device. Same contracts as the remote service: extraction for preview goes
 * to a caller-owned temp file (caller deletes), extraction for download is
 * saved through the normal download writer (whose sanitized folder segments
 * keep a hostile entry path inside the download root).
 */
class LocalArchiveService(
    private val downloadWriter: DownloadWriter,
    private val folderPathResolver: FolderPathResolver
) {

    /**
     * Extracts the entry at [entryIndex] (listing-index identity) to a fresh
     * temp file that keeps the entry's extension, so image loaders and media
     * players sniff it correctly. The CALLER owns the returned file and must
     * delete it when done. A failed extraction deletes its own partial temp.
     */
    fun extractEntryToTempFile(
        localPath: String,
        format: LocalArchiveFormat,
        entryIndex: Int,
        entryName: String,
        onProgress: ((transferredBytes: Long) -> Unit)? = null,
        // vc206: forwarded to the reader's chunk loop so a preview load
        // that is superseded or dismissed stops within one copy chunk
        // once entry data is flowing (see LocalArchiveReader.extract for
        // the one library-internal phase the probe cannot reach).
        shouldAbort: () -> Boolean = { false }
    ): File {
        val temp = createEntryTempFile(entryName)
        try {
            temp.outputStream().buffered().use { output ->
                val target = if (onProgress == null) {
                    output
                } else {
                    CountingOutputStream(output, onProgress)
                }
                localArchiveReader(format)
                    .extract(
                        File(localPath), entryIndex, target,
                        expectedEntryName = entryName,
                        shouldAbort = shouldAbort
                    )
            }
        } catch (failure: Throwable) {
            // vc203: Throwable, not Exception — temp cleanup on ANY
            // failure kind, decoder Errors included (the readers convert
            // them to typed ArchiveExceptions; anything else is rethrown
            // untouched).
            temp.delete()
            throw failure
        }
        return temp
    }

    /**
     * Extracts the entry at [entryIndex] and saves it through the normal
     * download writer, under the entry's file name, in the folder that
     * mirrors the archive's library folder. [subFolderPath], when given, is
     * appended so a folder download recreates the in-archive structure —
     * the same destination rule [RemoteArchiveService.extractEntry] applies.
     */
    suspend fun extractEntry(
        file: DriveFile,
        localPath: String,
        format: LocalArchiveFormat,
        entryIndex: Int,
        entryName: String,
        subFolderPath: String? = null,
        onProgress: ((transferredBytes: Long) -> Unit)? = null,
        shouldAbort: () -> Boolean = { false }
    ): String {
        val libraryPath = folderPathResolver.pathOf(file.folderId)
        val folderPath = listOf(libraryPath, subFolderPath.orEmpty())
            .filter { it.isNotBlank() }
            .joinToString("/")
        return extractEntryToFolder(
            localPath, format, entryIndex, entryName, folderPath, onProgress, shouldAbort
        )
    }

    /**
     * vc241: the no-DriveFile twin for an archive opened straight from
     * device storage (LocalPreviewScreen) — saved through the same download
     * writer, recreating [subFolderPath] under Downloads.
     */
    suspend fun extractEntryToDownloads(
        localPath: String,
        format: LocalArchiveFormat,
        entryIndex: Int,
        entryName: String,
        subFolderPath: String? = null,
        onProgress: ((transferredBytes: Long) -> Unit)? = null,
        shouldAbort: () -> Boolean = { false }
    ): String = extractEntryToFolder(
        localPath, format, entryIndex, entryName,
        subFolderPath.orEmpty(), onProgress, shouldAbort
    )

    private suspend fun extractEntryToFolder(
        localPath: String,
        format: LocalArchiveFormat,
        entryIndex: Int,
        entryName: String,
        folderPath: String,
        onProgress: ((transferredBytes: Long) -> Unit)?,
        shouldAbort: () -> Boolean
    ): String {
        val temp = extractEntryToTempFile(
            localPath, format, entryIndex, entryName, onProgress, shouldAbort
        )
        try {
            val fileName = entryName.substringAfterLast('/').substringAfterLast('\\')
                .ifBlank { "unnamed" }
            val savedPath = downloadWriter.write(
                fileName = fileName,
                mimeType = MimeTypes.fromFileName(fileName),
                folderPath = folderPath
            ) { output ->
                temp.inputStream().buffered().use { input -> input.copyTo(output) }
            }
            return savedPath ?: throw ArchiveException(
                ArchiveErrorKind.SAVE_FAILED,
                "The file could not be saved to Downloads."
            )
        } finally {
            temp.delete()
        }
    }

    private fun createEntryTempFile(entryName: String): File {
        val fileName = entryName.substringAfterLast('/').substringAfterLast('\\')
            .ifBlank { "unnamed" }
        val extension = fileName.substringAfterLast('.', "")
            .takeIf { it.isNotEmpty() && it.length <= MAX_EXTENSION_LENGTH }
            ?.let { ".$it" } ?: ".tmp"
        val base = fileName.removeSuffix(extension).ifBlank { "entry" }
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
            .take(MAX_TEMP_BASE_LENGTH)
        return File.createTempFile("$TEMP_PREFIX$base-", extension)
    }

    /** Same counting wrapper as the remote service's, for the same reason. */
    private class CountingOutputStream(
        private val delegate: OutputStream,
        private val onProgress: (transferredBytes: Long) -> Unit
    ) : OutputStream() {
        private var total = 0L

        override fun write(b: Int) {
            delegate.write(b)
            total += 1
            onProgress(total)
        }

        override fun write(b: ByteArray, off: Int, len: Int) {
            delegate.write(b, off, len)
            total += len
            onProgress(total)
        }

        override fun write(b: ByteArray) {
            write(b, 0, b.size)
        }

        override fun flush() {
            delegate.flush()
        }

        override fun close() {
            delegate.close()
        }
    }

    private companion object {
        const val TEMP_PREFIX = "local-entry-"
        const val MAX_EXTENSION_LENGTH = 16
        const val MAX_TEMP_BASE_LENGTH = 48
    }
}
