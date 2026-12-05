package com.drdisagree.teledrive.core.archive

import org.apache.commons.compress.archivers.sevenz.SevenZArchiveEntry
import org.apache.commons.compress.archivers.sevenz.SevenZFile

/**
 * vc210: the ONE packed-size recovery for 7z listings, shared by both 7z
 * readers — the remote reader in this module ([SevenZRemoteArchiveReader],
 * vc209) and the local reader in :ui (`SevenZLocalArchiveReader`), whose
 * module already depends on :shared. vc209 landed the recovery in the
 * remote reader only, so on-device 7z files still listed every entry's
 * packed size as 0 ("0 B packed" in the archive header) while the same
 * archive browsed remotely showed real sizes; the recovery now lives
 * here so the two readers cannot drift apart again. There is deliberately
 * no second copy to keep in step (the [SevenZMemoryLimitLadder] precedent).
 */

/**
 * vc209: the packed (compressed) sizes for [entries], recovered from the
 * header structures Commons Compress parsed into [archive]. The library
 * keeps those structures in private/package-private fields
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
fun sevenZPackedSizes(
    archive: SevenZFile,
    entries: List<SevenZArchiveEntry>
): List<Long> = runCatching {
    val archiveObj = sevenZReflectiveField(archive, "archive")
    val packSizes = sevenZReflectiveField(archiveObj, "packSizes") as LongArray
    val streamMap = sevenZReflectiveField(archiveObj, "streamMap")
    val folderFirstPack =
        sevenZReflectiveField(streamMap, "folderFirstPackStreamIndex") as IntArray
    val fileFolderIndex =
        sevenZReflectiveField(streamMap, "fileFolderIndex") as IntArray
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
private fun sevenZReflectiveField(target: Any, name: String): Any {
    val field = target.javaClass.getDeclaredField(name)
    field.isAccessible = true
    return field.get(target)!!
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
