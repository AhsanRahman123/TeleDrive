package com.drdisagree.teledrive.core.files

import com.drdisagree.teledrive.domain.model.DuplicateMatch
import com.drdisagree.teledrive.domain.model.DuplicateUploadItem

/**
 * vc255 duplicate pre-scan for one upload batch. Probes name+size first and
 * hashes a source only when its size collides with a drive candidate or
 * with another file in the batch, so a large folder upload pays no hashing
 * for files that cannot be duplicates. Nothing is copied during the scan:
 * the vc254 working-copy pacing in the import loop is untouched.
 *
 * A source that cannot be probed or hashed is simply not flagged — it
 * uploads exactly as before; detection failure must never block an upload.
 */
suspend fun scanUploadDuplicates(
    sources: List<ImportSource>,
    probe: (ImportSource) -> ImportedFile?,
    sha256: (ImportSource) -> String?,
    hasSizeCandidate: suspend (sizeBytes: Long) -> Boolean,
    match: suspend (sizeBytes: Long, sha256: String, displayName: String) -> DuplicateMatch?
): List<DuplicateUploadItem> {
    val probed = sources.map { source ->
        if (source.folderOnly) null else probe(source)
    }
    val batchSizeCounts = probed.filterNotNull()
        .groupingBy { it.sizeBytes }.eachCount()

    val items = mutableListOf<DuplicateUploadItem>()
    val firstByHash = mutableMapOf<String, Int>()
    for ((index, source) in sources.withIndex()) {
        val meta = probed[index] ?: continue
        if (meta.sizeBytes <= 0L) continue
        val collidesInBatch = (batchSizeCounts[meta.sizeBytes] ?: 0) > 1
        if (!collidesInBatch && !hasSizeCandidate(meta.sizeBytes)) continue
        val hash = sha256(source) ?: continue

        val driveMatch = match(meta.sizeBytes, hash, meta.name)
        if (driveMatch != null) {
            items += DuplicateUploadItem(
                sourceIndex = index,
                fileName = meta.name,
                sizeBytes = meta.sizeBytes,
                relativeFolder = source.relativeFolder,
                existingLocation = driveMatch.location,
                existingFolderId = driveMatch.existing.folderId,
                existingInTrash = driveMatch.trashed,
                repeatsBatchFile = false
            )
            // Later identical batch files still repeat this one; record the
            // first occurrence so they are flagged even if the drive match
            // lookup is the reason this one was flagged.
            firstByHash.putIfAbsent(hash, index)
            continue
        }
        val first = firstByHash[hash]
        if (first != null) {
            val firstMeta = probed[first]
            val firstSource = sources[first]
            val where = listOf(firstSource.relativeFolder, firstMeta?.name ?: meta.name)
                .filter { it.isNotEmpty() }.joinToString(" / ")
            items += DuplicateUploadItem(
                sourceIndex = index,
                fileName = meta.name,
                sizeBytes = meta.sizeBytes,
                relativeFolder = source.relativeFolder,
                existingLocation = "Also in this upload: $where",
                existingFolderId = null,
                existingInTrash = false,
                repeatsBatchFile = true
            )
        } else {
            firstByHash[hash] = index
        }
    }
    return items
}
