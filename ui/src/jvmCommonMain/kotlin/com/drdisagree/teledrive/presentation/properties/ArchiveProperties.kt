package com.drdisagree.teledrive.presentation.properties

import com.drdisagree.teledrive.core.files.MimeTypes
import com.drdisagree.teledrive.domain.model.FileCategory
import com.drdisagree.teledrive.domain.model.PropertiesContentItem
import com.drdisagree.teledrive.domain.model.PropertiesDriveSlice
import com.drdisagree.teledrive.domain.model.PropertiesTopFile
import com.drdisagree.teledrive.domain.model.PropertiesTypeBucket
import com.drdisagree.teledrive.domain.model.PropertiesTypeSlice
import com.drdisagree.teledrive.domain.model.SelectionProperties
import com.drdisagree.teledrive.domain.model.SingleItemProperties
import com.drdisagree.teledrive.presentation.preview.ArchiveEntry

/**
 * vc255 Properties for an archive viewer's selection, computed from the
 * in-memory listing (uncompressed sizes — what extraction would write).
 * Selected folders cover their entries; overlaps count once, exactly as
 * drive selections do. No entry is fetched or extracted to count it.
 */
fun archiveSelectionProperties(
    archiveName: String?,
    entries: List<ArchiveEntry>,
    selectedEntryIndices: Set<Int>,
    selectedFolderPaths: Set<String>
): SelectionProperties {
    fun underSelectedFolder(name: String): Boolean =
        selectedFolderPaths.any { folder ->
            val prefix = folder.trimEnd('/') + "/"
            name.startsWith(prefix)
        }

    val covered = entries.withIndex().filter { (index, entry) ->
        !entry.isDirectory &&
            (index in selectedEntryIndices || underSelectedFolder(entry.name))
    }
    val totalBytes = covered.sumOf { it.value.sizeBytes }

    fun categoryOf(name: String): FileCategory =
        FileCategory.fromMimeType(MimeTypes.fromFileName(name.substringAfterLast('/')))

    val content = buildList {
        for (folder in selectedFolderPaths) {
            val prefix = folder.trimEnd('/') + "/"
            val inside = entries.filter { !it.isDirectory && it.name.startsWith(prefix) }
            val subFolders = entries.count {
                it.isDirectory && it.name.startsWith(prefix)
            }
            add(
                PropertiesContentItem(
                    id = "folder:$folder",
                    name = folder.trimEnd('/').substringAfterLast('/'),
                    isFolder = true,
                    fileCount = inside.size.toLong(),
                    folderCount = subFolders.toLong() + 1,
                    sizeBytes = inside.sumOf { it.sizeBytes },
                    category = null
                )
            )
        }
        for (index in selectedEntryIndices) {
            val entry = entries.getOrNull(index) ?: continue
            if (entry.isDirectory) continue
            add(
                PropertiesContentItem(
                    id = "entry:$index",
                    name = entry.name.substringAfterLast('/'),
                    isFolder = false,
                    fileCount = 1,
                    folderCount = 0,
                    sizeBytes = entry.sizeBytes,
                    category = categoryOf(entry.name)
                )
            )
        }
    }.sortedWith(
        compareByDescending<PropertiesContentItem> { it.sizeBytes }
            .thenBy { it.name.lowercase() }
    )

    val types = covered
        .groupBy { PropertiesTypeBucket.of(categoryOf(it.value.name)) }
        .map { (bucket, group) ->
            PropertiesTypeSlice(
                bucket = bucket,
                fileCount = group.size.toLong(),
                sizeBytes = group.sumOf { it.value.sizeBytes }
            )
        }
        .sortedByDescending { it.sizeBytes }

    val topFiles = covered
        .sortedWith(
            compareByDescending<IndexedValue<ArchiveEntry>> { it.value.sizeBytes }
                .thenBy { it.value.name.lowercase() }
        )
        .take(20)
        .map { (index, entry) ->
            PropertiesTopFile(
                id = "entry:$index",
                name = entry.name.substringAfterLast('/'),
                sizeBytes = entry.sizeBytes,
                category = categoryOf(entry.name),
                location = entry.name.substringBeforeLast('/', "")
                    .ifEmpty { null }
            )
        }

    val archiveTotalBytes = entries.filter { !it.isDirectory }.sumOf { it.sizeBytes }
    val archiveTotalFiles = entries.count { !it.isDirectory }.toLong()
    val driveName = archiveName ?: "This archive"

    val singleEntry = if (selectedEntryIndices.size == 1 && selectedFolderPaths.isEmpty()) {
        entries.getOrNull(selectedEntryIndices.single())?.takeIf { !it.isDirectory }
    } else {
        null
    }

    return SelectionProperties(
        selectedCount = selectedEntryIndices.size + selectedFolderPaths.size,
        selectedFiles = selectedEntryIndices.size,
        selectedFolders = selectedFolderPaths.size,
        missingCount = 0,
        totalBytes = totalBytes,
        recursiveFiles = covered.size.toLong(),
        // vc256: distinct covered folder paths, so selecting a parent
        // and its child counts each folder once (bytes/files already did).
        recursiveFolders = buildSet {
            for (folder in selectedFolderPaths) {
                add(folder.trimEnd('/'))
                val prefix = folder.trimEnd('/') + "/"
                for (entry in entries) {
                    if (entry.isDirectory && entry.name.startsWith(prefix)) {
                        add(entry.name.trimEnd('/'))
                    }
                }
            }
        }.size.toLong(),
        content = content,
        types = types,
        topFiles = topFiles,
        drives = listOf(
            PropertiesDriveSlice(
                chatId = null,
                driveName = driveName,
                selectedBytes = totalBytes,
                selectedFiles = covered.size.toLong(),
                driveTotalBytes = archiveTotalBytes,
                driveTotalFiles = archiveTotalFiles
            )
        ),
        locationLabel = driveName,
        parentLabel = null,
        oldestModifiedAt = covered.map { it.value.modifiedAtMillis }
            .filter { it > 0 }.minOrNull(),
        newestModifiedAt = covered.map { it.value.modifiedAtMillis }
            .filter { it > 0 }.maxOrNull(),
        single = singleEntry?.let { entry ->
            SingleItemProperties(
                name = entry.name.substringAfterLast('/'),
                isFolder = false,
                mimeType = MimeTypes.fromFileName(entry.name.substringAfterLast('/')),
                category = categoryOf(entry.name),
                sizeBytes = entry.sizeBytes,
                createdAt = 0,
                modifiedAt = entry.modifiedAtMillis,
                addedAt = null,
                contentHash = null,
                partCount = 0,
                width = null,
                height = null,
                durationMs = null,
                isFavorite = false,
                isHidden = false,
                isArchived = false,
                isAvailableOffline = false,
                isEncrypted = false,
                hasLocalCopy = false,
                trashedAt = null
            )
        }
    )
}
