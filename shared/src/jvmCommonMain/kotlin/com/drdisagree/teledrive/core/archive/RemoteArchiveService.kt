package com.drdisagree.teledrive.core.archive

import com.drdisagree.teledrive.core.files.DownloadWriter
import com.drdisagree.teledrive.core.files.MimeTypes
import com.drdisagree.teledrive.core.media.BufferedMediaByteSource
import com.drdisagree.teledrive.core.media.MediaByteSource
import com.drdisagree.teledrive.core.media.TelegramMediaByteSource
import com.drdisagree.teledrive.core.telegram.TelegramClient
import com.drdisagree.teledrive.data.local.dao.FilePartDao
import com.drdisagree.teledrive.data.repository.FolderPathResolver
import com.drdisagree.teledrive.domain.model.DriveFile
import kotlinx.coroutines.sync.withLock

/**
 * Browses and extracts single files from a ZIP — or, since vc189 (Note 2), a
 * 7z — that exists only as a remote Telegram copy.
 *
 * Everything goes through ranged reads ([TelegramMediaByteSource]); the whole archive is never
 * downloaded to list or extract. Files Pranto Drive itself split or encrypted at upload are
 * refused up front, because their Telegram bytes are not one readable archive.
 */
class RemoteArchiveService(
    private val telegramClient: TelegramClient,
    private val filePartDao: FilePartDao,
    private val downloadWriter: DownloadWriter,
    private val folderPathResolver: FolderPathResolver
) {

    suspend fun listEntries(file: DriveFile): List<ZipEntryInfo> {
        val sevenZ = isSevenZArchive(file)
        checkReadable(file, archiveLabel = if (sevenZ) SEVEN_Z_LABEL else ZIP_LABEL)
        val source = openSource(file).buffered
        try {
            return if (sevenZ) {
                SevenZRemoteArchiveReader(source).entries()
            } else {
                ZipArchiveReader(source).entries()
            }
        } finally {
            source.close()
        }
    }

    /**
     * Opens a thumbnail session over ONE byte source for [file] (vc182 item 6): the
     * central directory is parsed once for the whole session and single entries are
     * extracted from their [ZipEntryInfo] without re-parsing or re-listing, which is
     * what makes per-row archive-entry thumbnails affordable. The caller owns the
     * session and must [ArchiveThumbnailSession.close] it. Nothing is fetched at open
     * time — the directory parse happens lazily on the first entries() call.
     */
    suspend fun openThumbnailSession(file: DriveFile): ArchiveThumbnailSession {
        val sevenZ = isSevenZArchive(file)
        checkReadable(file, archiveLabel = if (sevenZ) SEVEN_Z_LABEL else ZIP_LABEL)
        val opened = openSource(file, thumbnailBuffering = true)
        return ArchiveThumbnailSession(
            opened.buffered,
            isSevenZ = sevenZ,
            pulledBytes = { opened.buffered.totalPulledBytes },
            abortDownloads = { opened.telegram.cancelActiveDownload() }
        )
    }

    /**
     * Extracts the [occurrence]-th entry named [entryName] (duplicate names keep their own data)
     * and saves it through the normal download writer, under the entry's file name, in the folder
     * that mirrors the ZIP's library folder. Returns the writer's saved location.
     */
    /**
     * [subFolderPath], when given, is appended to the ZIP's library folder so a download
     * that belongs to a folder inside the ZIP recreates that folder structure under
     * Downloads — the same tree recreation the normal folder download performs.
     */
    suspend fun extractEntry(
        file: DriveFile,
        entryName: String,
        occurrence: Int = 0,
        subFolderPath: String? = null,
        onProgress: ((transferredBytes: Long) -> Unit)? = null
    ): String {
        // Progress covers the extraction (network) phase only: the temp -> Downloads
        // copy below is a local file copy and is deliberately unreported.
        val temp = extractEntryToTempFile(file, entryName, occurrence, onProgress)
        return saveExtractedTemp(file, temp, entryName, subFolderPath)
    }

    /**
     * The 7z download route (vc189, Note 2): extracts the entry at [entryIndex]
     * in the listing — 7z identity is the index, like the local readers — and
     * saves it exactly like [extractEntry] saves a ZIP entry.
     */
    suspend fun extractEntryByIndex(
        file: DriveFile,
        entryIndex: Int,
        subFolderPath: String? = null,
        onProgress: ((transferredBytes: Long) -> Unit)? = null
    ): String {
        val (temp, entry) = extractSevenZToTemp(file, entryIndex, onProgress)
        return saveExtractedTemp(file, temp, entry.name, subFolderPath)
    }

    /** Saves an extracted [temp] through the download writer and deletes it. */
    private suspend fun saveExtractedTemp(
        file: DriveFile,
        temp: java.io.File,
        entryName: String,
        subFolderPath: String?
    ): String {
        try {
            val fileName = entryName.substringAfterLast('/').substringAfterLast('\\')
                .ifBlank { "unnamed" }
            val libraryPath = folderPathResolver.pathOf(file.folderId)
            val folderPath = listOf(libraryPath, subFolderPath.orEmpty())
                .filter { it.isNotBlank() }
                .joinToString("/")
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

    /**
     * Extracts the [occurrence]-th entry named [entryName] to a fresh temp file in the
     * system temp/cache directory, with the same produced-length and CRC-32 verification
     * as a download: [ZipArchiveReader.extract] only returns once both checks pass, so a
     * returned file is always the verified entry bytes. The file keeps the entry's own
     * name (plus a uniqueness marker) so image loaders and media players see the right
     * extension. The CALLER owns the returned file and must delete it when done. Nothing
     * is written to Downloads here — this is the preview/playback path.
     */
    suspend fun extractEntryToTempFile(
        file: DriveFile,
        entryName: String,
        occurrence: Int = 0,
        onProgress: ((transferredBytes: Long) -> Unit)? = null
    ): java.io.File {
        checkReadable(file)
        val source = openSource(file).buffered
        try {
            val reader = ZipArchiveReader(source)
            // Occurrence counts only non-directory entries with this name; the preview view
            // model counts the same way, so both sides pick the same entry.
            val matches = reader.entries().filter { it.name == entryName && !it.isDirectory }
            val entry = matches.getOrNull(occurrence)
                ?: throw ArchiveException(
                    ArchiveErrorKind.ENTRY_NOT_FOUND,
                    "\"$entryName\" is no longer in this archive. Reopen the ZIP and try again."
                )
            val fileName = entry.name.substringAfterLast('/').substringAfterLast('\\')
                .ifBlank { "unnamed" }
            val temp = createEntryTempFile(fileName)
            try {
                temp.outputStream().buffered().use { output ->
                    if (onProgress == null) {
                        reader.extract(entry, output)
                    } else {
                        reader.extract(entry, CountingOutputStream(output, onProgress))
                    }
                }
            } catch (failure: Throwable) {
                // vc203: Throwable, not Exception — a decoder Error
                // (OutOfMemoryError) must still delete its partial temp
                // on the way out; the reader has already converted it
                // to a typed ArchiveException by here, and anything
                // else is rethrown untouched.
                temp.delete()
                throw failure
            }
            return temp
        } finally {
            source.close()
        }
    }

    /**
     * The 7z preview route (vc189, Note 2): extracts the entry at [entryIndex]
     * in the listing to a fresh temp file, with the same produced-length
     * verification contract as [extractEntryToTempFile]. The CALLER owns the
     * returned file and must delete it when done.
     */
    suspend fun extractEntryToTempFileByIndex(
        file: DriveFile,
        entryIndex: Int,
        onProgress: ((transferredBytes: Long) -> Unit)? = null
    ): java.io.File = extractSevenZToTemp(file, entryIndex, onProgress).first

    /** Extracts one 7z entry to a temp file; returns the temp and its listing record. */
    private suspend fun extractSevenZToTemp(
        file: DriveFile,
        entryIndex: Int,
        onProgress: ((transferredBytes: Long) -> Unit)?
    ): Pair<java.io.File, ZipEntryInfo> {
        checkReadable(file, archiveLabel = SEVEN_Z_LABEL)
        val source = openSource(file).buffered
        try {
            val reader = SevenZRemoteArchiveReader(source)
            // vc207: ONE archive parse per tap, under an overall deadline.
            // The vc206 route listed the whole archive first (a full parse
            // over ranged Telegram reads) and then extracted, which parses
            // it again inside the reader — and nothing in the chain had a
            // deadline, so a slow solid-block decode spun the UI forever
            // with no error. Here the extraction runs once, returns the
            // entry record from its own parse, and is bounded by
            // [SEVEN_Z_ENTRY_TIMEOUT_MS]: past the bound the load ends
            // with the honest typed failure below instead of an endless
            // spinner. (The deadline is observed between decoder reads;
            // a single blocking read is itself bounded by the byte
            // source's own coverage timeout.)
            val rawTemp = createEntryTempFile("entry.tmp")
            val entry = try {
                rawTemp.outputStream().buffered().use { output ->
                    val stream = if (onProgress == null) {
                        output
                    } else {
                        CountingOutputStream(output, onProgress)
                    }
                    try {
                        kotlinx.coroutines.withTimeout(SEVEN_Z_ENTRY_TIMEOUT_MS) {
                            reader.extractWithEntry(entryIndex, stream)
                        }
                    } catch (timeout: kotlinx.coroutines.TimeoutCancellationException) {
                        throw ArchiveException(
                            ArchiveErrorKind.CORRUPT,
                            "Opening this 7z entry took too long and was stopped. " +
                                "The archive's solid compression makes this entry " +
                                "expensive to reach online — downloading the entry, " +
                                "or the whole archive, may work better."
                        )
                    }
                }
            } catch (failure: Throwable) {
                // vc203: see extractEntryToTempFile — temp cleanup on
                // ANY failure kind, Errors included.
                rawTemp.delete()
                throw failure
            }
            // The extraction wrote to a generic temp because the entry's
            // own name only became known from the extraction's parse.
            // Rename it to an entry-named temp now, so image loaders and
            // media players downstream see the right extension, exactly
            // as the ZIP route's temp does.
            val fileName = entry.name.substringAfterLast('/').substringAfterLast('\\')
                .ifBlank { "unnamed" }
            val namedTemp = createEntryTempFile(fileName)
            if (!rawTemp.renameTo(namedTemp)) {
                try {
                    rawTemp.inputStream().buffered().use { input ->
                        namedTemp.outputStream().buffered().use { output ->
                            input.copyTo(output)
                        }
                    }
                    rawTemp.delete()
                } catch (failure: Throwable) {
                    namedTemp.delete()
                    rawTemp.delete()
                    throw failure
                }
            }
            return namedTemp to entry
        } finally {
            source.close()
        }
    }

    private fun createEntryTempFile(fileName: String): java.io.File {
        val extension = fileName.substringAfterLast('.', "")
            .takeIf { it.isNotEmpty() && it.length <= MAX_EXTENSION_LENGTH }
            ?.let { ".$it" } ?: ".tmp"
        val base = fileName.removeSuffix(extension).ifBlank { "entry" }
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
            .take(MAX_TEMP_BASE_LENGTH)
        // createTempFile inserts its random marker between prefix and suffix, so the
        // result is "<base>-<marker><ext>": unique, and the entry name stays readable.
        return java.io.File.createTempFile("$TEMP_PREFIX$base-", extension)
    }

    private suspend fun checkReadable(file: DriveFile, archiveLabel: String = ZIP_LABEL) {
        if (file.isEncrypted) {
            throw ArchiveException(
                ArchiveErrorKind.ENCRYPTED_FILE,
                "This $archiveLabel was encrypted by Pranto Drive when it was uploaded, so its contents " +
                    "cannot be browsed online. Download the whole file to open it."
            )
        }
        if (filePartDao.partsOf(file.id).isNotEmpty()) {
            throw ArchiveException(
                ArchiveErrorKind.SPLIT_FILE,
                "This file was split by Pranto Drive into multiple Telegram parts when it was " +
                    "uploaded, so it is not a single file online and cannot be browsed here. " +
                    "Download the whole file to open it."
            )
        }
        if (!file.hasRemoteCopy || file.remoteFileId == null) {
            throw ArchiveException(
                ArchiveErrorKind.NO_REMOTE_COPY,
                "This $archiveLabel has not been uploaded yet, so there is no online copy to browse."
            )
        }
    }

    /**
     * Counts the bytes the extractor produces and reports the running total after each write.
     * Extends OutputStream directly with an explicit delegate: FilterOutputStream's
     * write(byte[], off, len) loops through write(int) on some platforms, which would
     * count those bytes twice.
     */
    private class CountingOutputStream(
        private val delegate: java.io.OutputStream,
        private val onProgress: (transferredBytes: Long) -> Unit
    ) : java.io.OutputStream() {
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
        /**
         * vc207: the overall deadline for one remote 7z entry extraction
         * (preview or download). Generous next to the byte source's 30 s
         * per-read coverage timeout, but finite: an entry that cannot be
         * reached in this bound ends with an honest error, never an
         * endless spinner.
         */
        const val SEVEN_Z_ENTRY_TIMEOUT_MS = 120_000L

        const val TEMP_PREFIX = "zip-entry-"
        const val MAX_EXTENSION_LENGTH = 16
        const val MAX_TEMP_BASE_LENGTH = 48

        // checkReadable's message nouns: "This ZIP was encrypted…" /
        // "This 7z archive was encrypted…" — one function, both formats.
        const val ZIP_LABEL = "ZIP"
        const val SEVEN_Z_LABEL = "7z archive"
        const val SEVEN_Z_MIME = "application/x-7z-compressed"
    }

    /** Whether [file] is a 7z archive, by stored MIME or by extension (the resolver's rule). */
    private fun isSevenZArchive(file: DriveFile): Boolean =
        file.mimeType == SEVEN_Z_MIME || file.extension.equals("7z", ignoreCase = true)

    /** One opened byte source: the buffered reader plus the Telegram source beneath it. */
    private class OpenedSource(
        val buffered: BufferedMediaByteSource,
        val telegram: TelegramMediaByteSource
    )

    private fun openSource(file: DriveFile, thumbnailBuffering: Boolean = false): OpenedSource {
        val telegram = TelegramMediaByteSource(
            telegramClient = telegramClient,
            remoteFileId = file.remoteFileId!!,
            chatId = file.chatId,
            messageId = file.messageId,
            // Never prime a whole-file download from byte 0: ranged reads request the
            // exact offsets they need.
            primeFromStart = false
        )
        return OpenedSource(
            if (thumbnailBuffering) {
                // vc240 (speed F): thumbnail-session reads buffer
                // 1 MiB x 2 chunks so retriever head/tail hops do not
                // re-pull. Every other archive/player source keeps the
                // 512 KiB x 1 default.
                BufferedMediaByteSource(
                    telegram,
                    chunkSize = BufferedMediaByteSource.ARCHIVE_THUMB_CHUNK_SIZE,
                    maxChunks = BufferedMediaByteSource.ARCHIVE_THUMB_MAX_CHUNKS
                )
            } else {
                BufferedMediaByteSource(telegram)
            },
            telegram
        )
    }
}

/**
 * One open byte source over a remote ZIP (or 7z, vc189), shared by every thumbnail fetch for that
 * archive (vc182 item 6). The central directory (7z: the header) is parsed lazily on the first
 * [entries] call and then cached for the session's lifetime, so N thumbnail
 * extractions cost ONE directory parse — unlike [RemoteArchiveService.extractEntryToTempFile],
 * which re-parses per call and is therefore forbidden on the per-row path.
 *
 * All reads are serialized on an internal mutex: the shared byte source keeps a
 * single read buffer, so concurrent extractions must not interleave on it.
 */
class ArchiveThumbnailSession internal constructor(
    private val source: MediaByteSource,
    /**
     * vc189 (Note 2): true when the archive is a remote 7z, read through
     * [SevenZRemoteArchiveReader] instead of the ZIP reader. The store reads
     * this to give 7z image fetches the solid-block timeout protection.
     */
    val isSevenZ: Boolean = false,
    /**
     * vc191 (S12): the byte source's total WIRE bytes pulled from Telegram
     * so far (the buffered source's pulled counter). The partial-poster
     * wire budget charges the delta of this across each range read, so
     * chunk rounding and seek re-fetches count. Defaults to a zero counter
     * for directly constructed (local/test) sessions, whose range reads
     * then charge their returned size instead.
     */
    private val pulledBytes: () -> Long = { 0L },
    /**
     * vc191 (S12): cancels the archive file's active TDLib download
     * without closing the source — the hard stop behind the poster wire
     * budget's abort action. No-op for local/test sessions.
     */
    private val abortDownloads: () -> Unit = {}
) : AutoCloseable {

    private val reader = ZipArchiveReader(source)
    private val sevenZReader by lazy { SevenZRemoteArchiveReader(source) }
    /** vc240: measured wire bytes pulled through this session so far. */
    fun totalPulledBytes(): Long = pulledBytes()

    private val mutex = kotlinx.coroutines.sync.Mutex()
    private var cachedEntries: List<ZipEntryInfo>? = null

    @Volatile
    private var closed = false

    /** The archive's entries, parsed from the central directory on first call only. */
    suspend fun entries(): List<ZipEntryInfo> = mutex.withLock {
        check(!closed) { "Archive thumbnail session is closed." }
        cachedEntries ?: loadEntries().also { cachedEntries = it }
    }

    /** Parses the listing with the session's backend. Call only under [mutex]. */
    private suspend fun loadEntries(): List<ZipEntryInfo> =
        if (isSevenZ) sevenZReader.entries() else reader.entries()

    /**
     * Extracts [info] (an entry previously returned by [entries]) to [out], with the
     * reader's usual produced-length and CRC-32 verification. The caller owns [out].
     * For a 7z session the entry is located by listing index — identity first
     * (the store passes the exact instance [entries] returned), then equality —
     * because the 7z backend extracts by index, not by record.
     */
    suspend fun extractEntry(
        info: ZipEntryInfo,
        out: java.io.File,
        sevenZMaxMemoryLimitKiB: Int? = null
    ) {
        mutex.withLock {
            check(!closed) { "Archive thumbnail session is closed." }
            if (isSevenZ) {
                val entries = cachedEntries ?: loadEntries().also { cachedEntries = it }
                val index = entries.indexOfFirst { it === info }.takeIf { it >= 0 }
                    ?: entries.indexOf(info)
                check(index >= 0) { "Entry is not part of this thumbnail session's listing." }
                out.outputStream().buffered().use { output ->
                    sevenZReader.extract(index, output, sevenZMaxMemoryLimitKiB)
                }
            } else {
                out.outputStream().buffered().use { output -> reader.extract(info, output) }
            }
        }
    }

    /**
     * A partial-fetch range reader over [info]'s entry bytes (vc189, Note 35),
     * or null for a 7z session — 7z records carry sentinel method/offset
     * values and solid blocks make random access meaningless, so the partial
     * poster path is ZIP-only. The reader's every archive read is serialized
     * on this session's mutex (the shared source's single read buffer stays
     * safe), and the reader never closes the source: this session remains
     * its owner and closer, exactly as with extraction.
     */
    suspend fun entryRangeReader(
        info: ZipEntryInfo,
        fetchBudgetBytes: Long
    ): ZipEntryRangeReader? = entryRangeReader(
        info, com.drdisagree.teledrive.core.media.PosterWireBudget(fetchBudgetBytes)
    )

    /**
     * The wire-budgeted form (vc191, S12): every archive read this reader
     * issues is charged to [wireBudget] with the bytes ACTUALLY pulled from
     * the underlying Telegram source — measured as the buffered source's
     * pulled-bytes delta across the read, taken inside this session's mutex
     * so no other session read can interleave into the delta. A read issued
     * while the budget is exhausted is refused BEFORE it is issued; a read
     * whose pulled bytes cross the budget throws
     * [PartialFetchFailure.BUDGET] (and the budget's abort action cancels
     * the file's TDLib download, which a ranged read may have started as a
     * download-to-EOF). The reader's own logical budget stays as a second
     * guard at the same cap.
     */
    suspend fun entryRangeReader(
        info: ZipEntryInfo,
        wireBudget: com.drdisagree.teledrive.core.media.PosterWireBudget
    ): ZipEntryRangeReader? {
        if (isSevenZ) return null
        wireBudget.bindAbortAction(abortDownloads)
        // The local-header read that locates the entry's data is part of
        // this poster's cost: charge its pulled delta to the same budget.
        val pulledBeforeHeader = pulledBytes()
        val dataStart = mutex.withLock {
            check(!closed) { "Archive thumbnail session is closed." }
            reader.entryDataStart(info)
        }
        val headerDelta = pulledBytes() - pulledBeforeHeader
        if (headerDelta > 0L) wireBudget.charge(headerDelta)
        return ZipEntryRangeReader(
            entrySizeBytes = info.sizeBytes,
            entryCompressedBytes = info.compressedBytes,
            method = info.method,
            dataStart = dataStart,
            fetchBudgetBytes = wireBudget.budgetBytes,
            rangeRead = { position, count ->
                mutex.withLock {
                    check(!closed) { "Archive thumbnail session is closed." }
                    if (wireBudget.isExhausted) {
                        throw PartialFetchException(
                            PartialFetchFailure.BUDGET,
                            "Partial poster wire budget of ${wireBudget.budgetBytes} bytes " +
                                "already exhausted (${wireBudget.wireBytes} wire bytes spent)."
                        )
                    }
                    val pulledBefore = pulledBytes()
                    val chunk = source.read(position, count)
                    val pulledDelta = pulledBytes() - pulledBefore
                    // A session without a pulled counter (local/test)
                    // charges the returned size; a live session charges
                    // what Telegram actually gave up for this read.
                    val wireCharge = if (pulledDelta > 0L) pulledDelta else chunk.size.toLong()
                    if (!wireBudget.charge(wireCharge)) {
                        throw PartialFetchException(
                            PartialFetchFailure.BUDGET,
                            "Partial poster wire budget of ${wireBudget.budgetBytes} bytes " +
                                "exhausted (${wireBudget.wireBytes} wire bytes spent)."
                        )
                    }
                    chunk
                }
            },
            wireBudget = wireBudget
        )
    }

    override fun close() {
        if (!closed) {
            closed = true
            source.close()
        }
    }
}
