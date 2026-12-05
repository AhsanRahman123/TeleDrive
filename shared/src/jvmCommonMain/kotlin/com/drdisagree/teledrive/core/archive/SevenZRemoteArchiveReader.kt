package com.drdisagree.teledrive.core.archive

import com.drdisagree.teledrive.core.media.MediaByteSource
import com.drdisagree.teledrive.core.media.OnlineReadException
import com.drdisagree.teledrive.core.media.SeekableByteChannelMediaByteSource
import java.io.OutputStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import org.apache.commons.compress.MemoryLimitException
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
 * - `compressedBytes`: vc209 — the real packed size, recovered from the
 *   archive's folder/pack-stream metadata (see [sevenZPackedSizes]).
 *   Commons Compress 1.28 exposes no public per-entry packed size (the
 *   entry's own `getCompressedSize` is package-private and is never
 *   populated by the reader — verified by reflection against the shipped
 *   jar: it returns 0 for every entry), so the sizes are read from the
 *   parsed header structures the library already built. 7z stores packed
 *   bytes PER FOLDER (pack stream), not per file: a folder holding one
 *   streamed entry gives that entry its exact packed size; a SOLID folder
 *   holding several entries has its packed total distributed across its
 *   entries in proportion to their unpacked sizes (largest-remainder, so
 *   the per-folder sum is EXACT — the header total the UI computes by
 *   summing entries therefore equals the archive's true packed total).
 *   A solid entry's individual figure is thus an honest share of its
 *   block, not a measured per-file byte count. If the header structures
 *   cannot be read (a future library shape change), the mapping falls
 *   back to the pre-vc209 0 rather than failing the listing. No rule may
 *   gate on this value (vc189 Note 19 removed the one that did).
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
 * not O(entry size). The bounds are the callers' free-space preflights, a
 * chunked extraction loop that checks coroutine cancellation between chunks,
 * so a stop or a supersede lands within one chunk instead of hanging, and
 * the memory-limit ladder ([SevenZMemoryLimitLadder], vc200/vc205): the
 * library's LZMA/LZMA2 estimate gate starts at the proven 128 MiB cap and
 * climbs in steps to the deliberate-open ceiling when an archive's
 * dictionary demands it, instead of refusing every large-dictionary archive
 * outright (the vc194 field failure: listing worked — the header estimate
 * is small — while every entry open/download died at the decoder's
 * dictionary gate).
 *
 * vc191 (S10): extraction over the live Telegram source is hardened to the
 * ZIP path's discipline — the channel adapter retries transient empty/failed
 * ranged reads instead of reporting a false EOF, the copy loop tolerates
 * momentary zero-length reads like the local reader's copyTo, and failures
 * are classified by [sevenZFailureMessage] so the user sees the true reason
 * (unsupported method, encryption, memory limit, integrity, online read)
 * instead of one generic guess.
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
            return SevenZMemoryLimitLadder.withRetry { limitKiB ->
                openArchive(limitKiB).use { archive ->
                    val rawEntries = archive.entries.toList()
                    if (rawEntries.size > maxEntries) {
                        throw ArchiveException(
                            ArchiveErrorKind.CORRUPT,
                            "This 7z archive has too many entries to open here " +
                                "(more than $maxEntries)."
                        )
                    }
                    val packedSizes = sevenZPackedSizes(archive, rawEntries)
                    rawEntries.mapIndexed { index, entry ->
                        mapEntry(entry, packedSizes.getOrElse(index) { 0L })
                    }
                }
            }
        } catch (failure: ArchiveException) {
            throw failure
        } catch (failure: CancellationException) {
            // vc183 rule: cancellation is not corruption.
            throw failure
        } catch (failure: Exception) {
            throw ArchiveException(
                ArchiveErrorKind.CORRUPT,
                sevenZFailureMessage(failure, opening = true),
                failure
            )
        } catch (failure: Error) {
            // vc203: an Error (above all OutOfMemoryError from a
            // large-dictionary decoder allocation on the DELIBERATE
            // ladder) is not an Exception and escaped every catch on
            // this path — the vc202 entry-open force-close. Convert it
            // to the same typed failure so the caller shows an error
            // for THIS entry and the process lives.
            throw ArchiveException(
                ArchiveErrorKind.CORRUPT,
                sevenZFailureMessage(failure, opening = true),
                failure
            )
        }
    }

    /**
     * Writes the bytes of the entry at [entryIndex] (in [entries] order) to
     * [out], verifying the produced length against the entry's recorded size
     * before returning (Commons Compress additionally verifies its own CRCs
     * while decoding). Cancellation between chunks propagates unwrapped.
     *
     * vc200: the whole attempt runs under [SevenZMemoryLimitLadder]. A
     * [MemoryLimitException] is retried at the next rung ONLY while nothing
     * has been written to [out] yet (the LZMA/LZMA2 gate in Commons Compress
     * fires when the decoder is constructed, before any byte is produced);
     * once bytes have flowed, a memory failure is converted to the honest
     * typed failure instead of retrying into duplicated output.
     *
     * [maxMemoryLimitKiB] caps the ladder for this extraction (vc202):
     * the thumbnail session passes the thumbnail cap so its unprompted
     * batch never allocates a large-dictionary decoder; deliberate opens
     * pass nothing and keep the full ladder. See
     * [ArchiveEntryThumbnailPolicy.THUMBNAIL_SEVENZ_MEMORY_LIMIT_KIB].
     */
    suspend fun extract(
        entryIndex: Int,
        out: OutputStream,
        maxMemoryLimitKiB: Int? = null
    ) {
        runExtraction(entryIndex, out, maxMemoryLimitKiB)
    }

    /**
     * vc207: the same extraction as [extract], but returns the extracted
     * entry's listing record from the SAME archive parse that produced
     * the bytes. Callers that previously listed the archive first only
     * to learn the entry's name/size (the remote service's preview and
     * download routes) can now parse the archive ONCE per tap instead
     * of twice — every parse over the remote source costs ranged
     * Telegram reads, and the double parse was part of why a small
     * entry's open felt endless.
     */
    suspend fun extractWithEntry(
        entryIndex: Int,
        out: OutputStream,
        maxMemoryLimitKiB: Int? = null
    ): ZipEntryInfo = runExtraction(entryIndex, out, maxMemoryLimitKiB)

    private suspend fun runExtraction(
        entryIndex: Int,
        out: OutputStream,
        maxMemoryLimitKiB: Int?
    ): ZipEntryInfo {
        try {
            return SevenZMemoryLimitLadder.withRetry(maxMemoryLimitKiB) { limitKiB ->
                extractOnce(entryIndex, out, limitKiB)
            }
        } catch (failure: ArchiveException) {
            throw failure
        } catch (failure: CancellationException) {
            // vc183 rule: cancellation is not corruption.
            throw failure
        } catch (failure: Exception) {
            throw ArchiveException(
                ArchiveErrorKind.CORRUPT,
                sevenZFailureMessage(failure, opening = false),
                failure
            )
        } catch (failure: Error) {
            // vc203: see entries() — an Error from the decoder (a
            // large-dictionary OutOfMemoryError above all) must land as
            // THIS entry's typed failure, never as a process kill. This
            // is the deliberate-open twin of the vc202 thumbnail fix,
            // which contained OOM only inside the thumbnail batch.
            throw ArchiveException(
                ArchiveErrorKind.CORRUPT,
                sevenZFailureMessage(failure, opening = false),
                failure
            )
        }
    }

    private suspend fun extractOnce(
        entryIndex: Int,
        out: OutputStream,
        limitKiB: Int
    ): ZipEntryInfo {
        var produced = 0L
        return try {
            openArchive(limitKiB).use { archive ->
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
                        "This 7z entry has no readable data stream in the archive."
                    )
                var consecutiveZeroReads = 0
                stream.use { input ->
                    val buffer = ByteArray(CHUNK_BYTES)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val count = input.read(buffer)
                        when {
                            count < 0 -> break
                            // Local-path parity (vc191 S10): the local 7z
                            // reader copies with copyTo, which tolerates a
                            // stream that momentarily produces nothing; the
                            // old remote loop failed the whole entry on the
                            // FIRST zero read with the generic message. Only
                            // a stream that stays silent is a failure, and
                            // it says so.
                            count == 0 -> {
                                consecutiveZeroReads++
                                if (consecutiveZeroReads > MAX_ZERO_READS) {
                                    throw ArchiveException(
                                        ArchiveErrorKind.CORRUPT,
                                        "The 7z decoder stopped producing data for " +
                                            "\"${entry.name}\". The online copy may be " +
                                            "incomplete \u2014 try again."
                                    )
                                }
                            }
                            else -> {
                                consecutiveZeroReads = 0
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
                val packedSizes = sevenZPackedSizes(archive, entries)
                mapEntry(entry, packedSizes.getOrElse(entryIndex) { 0L })
            }
        } catch (failure: MemoryLimitException) {
            // Retryable only before the first byte: see [extract].
            if (produced > 0L) {
                throw ArchiveException(
                    ArchiveErrorKind.CORRUPT,
                    sevenZFailureMessage(failure, opening = false),
                    failure
                )
            }
            throw failure
        }
    }

    private fun openArchive(limitKiB: Int): SevenZFile = SevenZFile.builder()
        .setSeekableByteChannel(
            // The reader does not own the source: the service/session that
            // handed it in closes it, so per-parse channels must not.
            SeekableByteChannelMediaByteSource(source, ownsSource = false)
        )
        // vc200: the current ladder rung (see SevenZMemoryLimitLadder). The
        // first rung is the local path's proven 128 MiB cap; a
        // MemoryLimitException climbs it instead of failing the entry.
        .setMaxMemoryLimitKiB(limitKiB)
        .get()

    /**
     * vc209: the packed (compressed) sizes for [entries], recovered from
     * the header structures Commons Compress parsed into [archive]. The
     * library keeps those structures in private/package-private fields
     * (`SevenZFile.archive` → `Archive.packSizes` + `Archive.streamMap`),
     * so they are read reflectively; ANY mismatch or failure returns all
     * zeros (the pre-vc209 behaviour) instead of failing the listing —
     * packed size is display data, never worth losing an archive over.
     * The reflective shapes were verified against the shipped
     * commons-compress 1.28.0 jar on both a non-solid fixture (one folder
     * per entry: packSizes [39, 91, 5] for three entries) and the real
     * solid CLI fixture in the tests (one folder, packSizes [301] shared
     * by four streamed entries, `fileFolderIndex` [-1, 0, 0, 0, 0]).
     */
    private fun sevenZPackedSizes(
        archive: SevenZFile,
        entries: List<SevenZArchiveEntry>
    ): List<Long> = runCatching {
        val archiveObj = reflectiveField(archive, "archive")
        val packSizes = reflectiveField(archiveObj, "packSizes") as LongArray
        val streamMap = reflectiveField(archiveObj, "streamMap")
        val folderFirstPack =
            reflectiveField(streamMap, "folderFirstPackStreamIndex") as IntArray
        val fileFolderIndex =
            reflectiveField(streamMap, "fileFolderIndex") as IntArray
        require(fileFolderIndex.size == entries.size)
        require(folderFirstPack.isNotEmpty())
        val folderPacked = List(folderFirstPack.size) { folder ->
            val start = folderFirstPack[folder]
            val end = if (folder + 1 < folderFirstPack.size) {
                folderFirstPack[folder + 1]
            } else {
                packSizes.size
            }
            require(start in 0..end && end <= packSizes.size)
            (start until end).sumOf { packSizes[it] }
        }
        attributeSevenZPackedSizes(
            folderPackedSizes = folderPacked,
            entryFolderIndices = fileFolderIndex.toList(),
            entrySizes = entries.map { it.size.coerceAtLeast(0L) },
            entryHasStream = entries.map { it.hasStream() }
        )
    }.getOrElse { List(entries.size) { 0L } }

    /** One reflective field read, forced accessible (library-internal header data). */
    private fun reflectiveField(target: Any, name: String): Any {
        val field = target.javaClass.getDeclaredField(name)
        field.isAccessible = true
        return field.get(target)!!
    }

    private fun mapEntry(entry: SevenZArchiveEntry, compressedBytes: Long = 0L): ZipEntryInfo {
        // Size provenance (vc200 investigation of the field report that
        // some entries of the large-dictionary archive listed as 0 B while
        // the same files carry real sizes elsewhere): Commons Compress
        // 1.28's SevenZFile.readFilesInfo assigns an entry's size ONLY
        // from the header's SubStreamsInfo unpack sizes, and only for
        // entries the header flags as having a stream; an entry flagged
        // empty-stream (no stream bit in FilesInfo) is explicitly
        // setSize(0) by the library, and a streamed entry's recorded
        // unpack size can itself be 0. This mapping therefore cannot
        // invent or lose a size: a 0 B listing means the archive's own
        // header records no stream / no bytes for that entry (an
        // empty-stream placeholder or anti-item in the split set), not a
        // reader bug — so no code change is made for it here; fabricating
        // a size would corrupt the produced-length check in [extract].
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
            compressedBytes = compressedBytes.coerceAtLeast(0L),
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

        /**
         * First rung of [SevenZMemoryLimitLadder] (vc200): the historical
         * 128 MiB cap. Kept as the named starting value both readers used
         * before the ladder existed.
         */
        const val MAX_MEMORY_LIMIT_KIB: Int = 128 * 1024

        private const val CHUNK_BYTES: Int = 512 * 1024

        /** Consecutive zero-length entry-stream reads tolerated before giving up. */
        private const val MAX_ZERO_READS: Int = 10

        /** The thumbnail policy's "extractable" sentinel (its METHOD_STORED). */
        private const val METHOD_STORED_SENTINEL: Int = 0
    }
}

/**
 * vc209: attributes 7z folder packed sizes to individual entries — the
 * pure half of the packed-size fix, host-testable without the library's
 * header structures. 7z records packed bytes per FOLDER (one pack stream
 * sequence per folder), never per file:
 * - an entry with no stream (directory, empty-stream placeholder) gets 0;
 * - a folder with exactly ONE streamed entry gives it the folder's whole
 *   packed total — that figure is exact, not an estimate;
 * - a SOLID folder with several streamed entries distributes its packed
 *   total in proportion to the entries' unpacked sizes, by largest
 *   remainder, so the distributed shares sum EXACTLY to the folder total
 *   (any UI that sums entry packed sizes — the archive header does —
 *   therefore shows the archive's true packed total). A folder whose
 *   streamed entries are all zero-size gives its whole total to its first
 *   streamed entry, keeping the same sum invariant.
 * Out-of-range folder indices and negative totals are treated as absent
 * (0), never as failures: this is display data.
 */
fun attributeSevenZPackedSizes(
    folderPackedSizes: List<Long>,
    entryFolderIndices: List<Int>,
    entrySizes: List<Long>,
    entryHasStream: List<Boolean>
): List<Long> {
    val result = LongArray(entrySizes.size)
    val byFolder = HashMap<Int, MutableList<Int>>()
    for (index in entrySizes.indices) {
        if (entryHasStream.getOrElse(index) { false }) {
            val folder = entryFolderIndices.getOrElse(index) { -1 }
            if (folder in folderPackedSizes.indices) {
                byFolder.getOrPut(folder) { mutableListOf() } += index
            }
        }
    }
    for ((folder, members) in byFolder) {
        val total = folderPackedSizes[folder].coerceAtLeast(0L)
        if (total == 0L) continue
        if (members.size == 1) {
            result[members[0]] = total
            continue
        }
        val sizeSum = members.sumOf { entrySizes[it].coerceAtLeast(0L) }
        if (sizeSum <= 0L) {
            result[members[0]] = total
            continue
        }
        // Largest remainder: floor shares first, then hand the leftover
        // bytes one by one to the largest fractional parts (earlier
        // listing order wins ties), so shares sum exactly to [total].
        val shares = LongArray(members.size)
        val remainders = LongArray(members.size)
        var distributed = 0L
        for ((slot, index) in members.withIndex()) {
            val numerator = total * entrySizes[index].coerceAtLeast(0L)
            shares[slot] = numerator / sizeSum
            remainders[slot] = numerator % sizeSum
            distributed += shares[slot]
        }
        var leftover = total - distributed
        val order = members.indices.sortedWith(
            compareByDescending<Int> { remainders[it] }.thenBy { it }
        )
        var cursor = 0
        while (leftover > 0L && order.isNotEmpty()) {
            shares[order[cursor % order.size]] += 1L
            leftover -= 1L
            cursor += 1
        }
        for ((slot, index) in members.withIndex()) {
            result[index] = shares[slot]
        }
    }
    return result.toList()
}

/**
 * The TRUE reason a remote 7z open/extract failed (vc191 S10), classified
 * from the failure's cause chain. The pre-fix code reported one generic
 * guess ("may be encrypted, or use a compression method this app cannot
 * read") for every failure — including plain online-read failures, which
 * have nothing to do with encryption or compression. Each branch below
 * names the actual cause the library/transport reported; the fallback
 * appends the deepest reported detail instead of guessing.
 */
fun sevenZFailureMessage(failure: Throwable, opening: Boolean): String {
    val chain = generateSequence(failure) { it.cause }.toList()
    val messages = chain.mapNotNull { it.message?.takeIf { m -> m.isNotBlank() } }
    if (chain.any { it is MemoryLimitException }) {
        return "This 7z archive was compressed with settings that need more memory " +
            "than this app can use to open it. Download the whole file and open it " +
            "with a full archiver instead."
    }
    if (chain.any { it is OutOfMemoryError }) {
        // vc203: the decoder's dictionary allocation itself ran the
        // process out of memory (the ladder's estimate gate passed, the
        // real allocation did not fit this device's heap). Same honest
        // remedy as the estimate-gate refusal above.
        return "This 7z archive needs more memory to open than this device can " +
            "give the app. Download the whole file and open it with a full " +
            "archiver instead."
    }
    val unsupported = messages.firstOrNull {
        it.contains("Unsupported compression method", ignoreCase = true)
    }
    if (unsupported != null) {
        return if (opening) {
            "This 7z archive uses a compression method this app cannot read ($unsupported)."
        } else {
            "This 7z entry uses a compression method this app cannot read ($unsupported)."
        }
    }
    if (messages.any {
            it.contains("password", ignoreCase = true) ||
                it.contains("encrypted", ignoreCase = true)
        }
    ) {
        return "This 7z archive is encrypted and needs a password, which this app " +
            "cannot enter. Download the whole file and open it with a full " +
            "archiver instead."
    }
    if (chain.any { it is OnlineReadException }) {
        return "The online copy of this 7z could not be read completely. " +
            "Check the connection and try again."
    }
    if (messages.any {
            it.contains("CRC", ignoreCase = true) ||
                it.contains("checksum", ignoreCase = true)
        }
    ) {
        return if (opening) {
            "This 7z archive failed its integrity check, so the online copy may " +
                "be damaged or incomplete."
        } else {
            "This 7z entry failed its integrity check in the archive, so the " +
                "online copy may be damaged or incomplete."
        }
    }
    val detail = messages.lastOrNull()
    val base = if (opening) {
        "This 7z archive could not be opened."
    } else {
        "This 7z entry could not be extracted."
    }
    return if (detail != null) "$base $detail" else base
}

/**
 * The adaptive memory-limit ladder for Commons Compress 7z opens (vc200 —
 * the fix for the vc194 field failure in which entries of a
 * large-dictionary archive neither opened nor downloaded while listing
 * worked; vc205 — the ceiling raise below, for the report-84 recurrence).
 *
 * Proven mechanism (Commons Compress 1.28.0 sources, SevenZFile /
 * LZMADecoder / LZMA2Decoder): the max-memory limit is an ESTIMATE gate,
 * checked before any dictionary is allocated. At listing time the gate is
 * the header statistics estimate (SevenZFile.ArchiveStatistics
 * .assertValidity — entry/folder bookkeeping, a few hundred bytes per
 * entry), which a 128 MiB cap passes for any realistic archive. At
 * extraction time the LZMA/LZMA2 decoder additionally compares
 * `LZMA(2)InputStream.getMemoryUsage(dictSize)` against the same limit and
 * throws [MemoryLimitException] while CONSTRUCTING the decoder — before a
 * single output byte exists. Desktop 7z defaults and common custom
 * settings (-mx9 with a 64–256 MiB dictionary, archivers shipped with
 * -md=256m) therefore sailed through listing and died on every entry open
 * at the fixed 128 MiB cap both readers used.
 *
 * vc205 ROOT CAUSE (report 84 note 4 — even 11–15 KB entries of
 * "TeleDrive Project.7z" refused with the memory toast): the cost that
 * refuses an entry is NOT the entry's size and cannot be reduced by
 * streaming its output in smaller chunks. XZ for Java's
 * `LZMA(2)InputStream.getMemoryUsage(dictSize)` is
 * `104 + dictSize/1024` KiB — the ESTIMATE is, to within ~104 KiB, the
 * dictionary itself — and the decoder then allocates exactly that
 * dictionary as ONE heap buffer (`LZDecoder`'s dictionary array) when the
 * entry stream is CONSTRUCTED, before a single output byte exists. The
 * dictionary is a property of the archive's solid FOLDER, shared by every
 * entry in the block, so a project-backup 7z written with a large custom
 * dictionary (7-Zip allows up to 1.5 GiB for LZMA2; `-md=512m`/`-md=1g`
 * class settings are common for one-shot backups) makes EVERY entry —
 * README.md and LICENSE included — pay the same dictionary cost. Two
 * refusal shapes follow, both seen in the field:
 * - dictionary need above the old 512 MiB ladder ceiling: the estimate
 *   gate itself refuses ([MemoryLimitException], ladder exhausted);
 * - dictionary need at or below 512 MiB but above the heap the app could
 *   actually grow into (the app shipped without `largeHeap`, so the
 *   default Android heap growth limit — a few hundred MiB on the field
 *   phone — was the binding constraint, not the gate): the gate passed
 *   at a climbed rung, the dictionary allocation then threw
 *   [OutOfMemoryError], and vc203's Error containment surfaced exactly
 *   the reported toast ("needs more memory to open than this device can
 *   give the app").
 * Commons Compress offers no reduced-memory decode mode (SevenZFile's
 * builder exposes only the memory limit, a password and recovery/name
 * flags), and XZ always allocates the full recorded dictionary, so the
 * honest fix is on the permission side, in two halves: (1) this ladder's
 * DELIBERATE ceiling now covers the largest dictionary a 7z LZMA2 folder
 * can record (1.5 GiB), so a deliberate open is never refused by OUR
 * estimate ceiling for an archive the format itself allows; (2) the
 * Android app declares `largeHeap` so a deliberate dictionary allocation
 * can actually use the device RAM it needs. What remains refused is only
 * what is genuinely not allocatable: a need above 1.5 GiB (an LZMA1
 * folder recording a >1.5 GiB dictionary), or an allocation the device
 * still cannot satisfy, which surfaces as the same honest OOM message —
 * for THAT entry, with the process alive (vc203). Unprompted work is
 * unchanged: the thumbnail path still caps its ladder at the first rung
 * ([ArchiveEntryThumbnailPolicy.THUMBNAIL_SEVENZ_MEMORY_LIMIT_KIB]), so
 * no batch ever makes these allocations.
 *
 * The ladder starts at that proven 128 MiB rung and, on
 * [MemoryLimitException], retries the open at the next rung, jumping
 * straight to the smallest rung that covers the exception's reported
 * `memoryNeededKiB` when it names one. Past the ceiling the retry stops
 * and the caller's existing honest memory-limit message stands.
 *
 * Shared home: this object lives in :shared because BOTH 7z readers need
 * it — the remote reader here and the local reader in :ui, whose module
 * already depends on :shared. There is deliberately no second copy to
 * keep in step.
 */
object SevenZMemoryLimitLadder {

    /**
     * The rungs, in KiB, ascending. First rung = the pre-vc200 fixed cap;
     * the last is the vc205 deliberate-open ceiling: 1.5 GiB, the largest
     * dictionary an LZMA2 folder can record in a 7z archive.
     */
    val LIMITS_KIB: List<Int> =
        listOf(128 * 1024, 256 * 1024, 512 * 1024, 1024 * 1024, 1536 * 1024)

    /** The first (default) rung, in KiB. */
    val FIRST_LIMIT_KIB: Int get() = LIMITS_KIB.first()

    /** The ceiling rung, in KiB: no open is ever attempted above this. */
    val MAX_LIMIT_KIB: Int get() = LIMITS_KIB.last()

    /**
     * The next rung above [currentKiB] that also covers [memoryNeededKiB]
     * (the failing gate's own estimate, 0 when unknown), or null when the
     * ladder is exhausted — including when the reported need is above the
     * ceiling, in which case no rung is wasted re-asking.
     */
    fun nextLimitKiB(currentKiB: Int, memoryNeededKiB: Long = 0L): Int? =
        LIMITS_KIB.firstOrNull { it > currentKiB && it.toLong() >= memoryNeededKiB }

    /** The [MemoryLimitException] in [failure]'s cause chain, or null when there is none. */
    fun memoryLimitInChain(failure: Throwable): MemoryLimitException? =
        generateSequence(failure) { it.cause }
            .filterIsInstance<MemoryLimitException>()
            .firstOrNull()

    /**
     * Runs [block] at the first rung; on a [MemoryLimitException] (direct
     * or anywhere in the cause chain) retries at [nextLimitKiB] until a
     * rung succeeds or the ladder is exhausted, when the last memory
     * failure is rethrown. Every other failure — including
     * [ArchiveException] and [CancellationException] — propagates
     * immediately, unretried. Callers whose block has side effects (an
     * extraction writing to a stream) must make a mid-stream memory
     * failure non-retryable themselves before it reaches this helper (the
     * readers convert it to [ArchiveException] once bytes have flowed).
     *
     * vc202: [maxLimitKiB] caps the climb when a caller sets it (the
     * thumbnail path caps it at the first rung — see
     * [ArchiveEntryThumbnailPolicy.THUMBNAIL_SEVENZ_MEMORY_LIMIT_KIB] —
     * so an unprompted batch can never allocate a large-dictionary
     * decoder); a memory failure at the cap is rethrown for the caller
     * to classify, exactly like exhaustion at the ceiling. Null = the
     * full ladder.
     */
    suspend fun <T> withRetry(
        maxLimitKiB: Int? = null,
        block: suspend (limitKiB: Int) -> T
    ): T {
        var limitKiB = FIRST_LIMIT_KIB
        while (true) {
            try {
                return block(limitKiB)
            } catch (failure: CancellationException) {
                throw failure
            } catch (failure: ArchiveException) {
                throw failure
            } catch (failure: Exception) {
                val memoryLimit = memoryLimitInChain(failure) ?: throw failure
                val next = nextLimitKiB(limitKiB, memoryLimit.memoryNeededInKb)
                if (next == null || (maxLimitKiB != null && next > maxLimitKiB)) {
                    throw memoryLimit
                }
                limitKiB = next
            }
        }
    }

    /** The non-suspending twin of [withRetry], for the local reader's blocking API. */
    fun <T> withRetryBlocking(
        maxLimitKiB: Int? = null,
        block: (limitKiB: Int) -> T
    ): T {
        var limitKiB = FIRST_LIMIT_KIB
        while (true) {
            try {
                return block(limitKiB)
            } catch (failure: ArchiveException) {
                throw failure
            } catch (failure: Exception) {
                val memoryLimit = memoryLimitInChain(failure) ?: throw failure
                val next = nextLimitKiB(limitKiB, memoryLimit.memoryNeededInKb)
                if (next == null || (maxLimitKiB != null && next > maxLimitKiB)) {
                    throw memoryLimit
                }
                limitKiB = next
            }
        }
    }
}
