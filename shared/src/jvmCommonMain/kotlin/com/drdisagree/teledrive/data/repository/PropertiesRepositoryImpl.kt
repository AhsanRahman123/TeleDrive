package com.drdisagree.teledrive.data.repository

import com.drdisagree.teledrive.data.local.dao.FileDao
import com.drdisagree.teledrive.data.local.dao.FilePropertiesRow
import com.drdisagree.teledrive.data.local.dao.FolderDao
import com.drdisagree.teledrive.data.local.dao.FolderPropertiesRow
import com.drdisagree.teledrive.data.local.dao.StorageChannelDao
import com.drdisagree.teledrive.domain.model.PropertiesContentItem
import com.drdisagree.teledrive.domain.model.PropertiesDriveSlice
import com.drdisagree.teledrive.domain.model.PropertiesTopFile
import com.drdisagree.teledrive.domain.model.PropertiesTypeBucket
import com.drdisagree.teledrive.domain.model.PropertiesTypeSlice
import com.drdisagree.teledrive.domain.model.SelectionProperties
import com.drdisagree.teledrive.domain.model.SingleItemProperties
import com.drdisagree.teledrive.domain.repository.PropertiesRepository

/**
 * vc255 Properties counting. Index aggregates only; id lists are chunked
 * under SQLite's variable limit so a whole-drive select-all (thousands of
 * ids) is a handful of aggregate queries, never a row-by-row scan and
 * never full rows. Overlaps (file inside selected folder, folder inside
 * selected folder) count once in every total.
 */
class PropertiesRepositoryImpl(
    private val fileDao: FileDao,
    private val folderDao: FolderDao,
    private val storageChannelDao: StorageChannelDao
) : PropertiesRepository {

    override suspend fun selectionTotalBytes(
        fileIds: Set<String>,
        folderIds: Set<String>
    ): Long {
        if (fileIds.isEmpty() && folderIds.isEmpty()) return 0L
        val cover = cover(fileIds, folderIds)
        var total = 0L
        for (chunk in cover.minimalRoots.chunked(ID_CHUNK)) {
            total += folderDao.propertiesTreeAggregates(chunk).sumOf { it.totalBytes }
        }
        total += cover.directFiles.sumOf { it.sizeBytes }
        return total
    }

    override suspend fun selectionProperties(
        fileIds: Set<String>,
        folderIds: Set<String>
    ): SelectionProperties {
        val cover = cover(fileIds, folderIds)

        // Totals from disjoint minimal roots + uncovered direct files.
        var totalBytes = cover.directFiles.sumOf { it.sizeBytes }
        var recursiveFiles = cover.directFiles.size.toLong()
        var recursiveFolders = 0L
        var oldest = cover.directFiles.minOfOrNull { it.modifiedAt }
        var newest = cover.directFiles.maxOfOrNull { it.modifiedAt }
        val typeCounts = mutableMapOf<PropertiesTypeBucket, LongArray>()
        val driveCounts = mutableMapOf<Long?, LongArray>()
        val topCandidates = mutableListOf<PropertiesTopFile>()

        fun addType(bucket: PropertiesTypeBucket, count: Long, bytes: Long) {
            val slot = typeCounts.getOrPut(bucket) { longArrayOf(0, 0) }
            slot[0] += count
            slot[1] += bytes
        }

        fun addDrive(chatId: Long?, count: Long, bytes: Long) {
            val slot = driveCounts.getOrPut(chatId) { longArrayOf(0, 0) }
            slot[0] += count
            slot[1] += bytes
        }

        for (chunk in cover.minimalRoots.chunked(ID_CHUNK)) {
            for (aggregate in folderDao.propertiesTreeAggregates(chunk)) {
                totalBytes += aggregate.totalBytes
                recursiveFiles += aggregate.fileCount
                recursiveFolders += aggregate.folderCount
                oldest = minNullable(oldest, aggregate.oldestModifiedAt)
                newest = maxNullable(newest, aggregate.newestModifiedAt)
            }
            for (row in folderDao.propertiesTreeCategories(chunk)) {
                addType(PropertiesTypeBucket.of(row.category), row.fileCount, row.totalBytes)
            }
            for (row in folderDao.propertiesTreeDrives(chunk)) {
                addDrive(row.chatId, row.fileCount, row.totalBytes)
            }
            for (row in folderDao.propertiesTreeTopFiles(chunk, TOP_LIMIT)) {
                topCandidates += PropertiesTopFile(
                    id = row.id,
                    name = row.name,
                    sizeBytes = row.sizeBytes,
                    category = row.category,
                    location = cover.locationOf(row.chatId, row.folderId)
                )
            }
        }
        for (chunk in cover.directFiles.map { it.id }.chunked(ID_CHUNK)) {
            for (row in fileDao.propertiesDirectCategories(chunk)) {
                addType(PropertiesTypeBucket.of(row.category), row.fileCount, row.totalBytes)
            }
            for (row in fileDao.propertiesDirectDrives(chunk)) {
                addDrive(row.chatId, row.fileCount, row.totalBytes)
            }
        }
        for (file in cover.directFiles) {
            topCandidates += PropertiesTopFile(
                id = file.id,
                name = file.name,
                sizeBytes = file.sizeBytes,
                category = file.category,
                location = cover.locationOf(file.chatId, file.folderId)
            )
        }
        // A selected folder with no files still belongs to a drive; name it
        // in the breakdown with its true 0 so location never lies by omission.
        for (folder in cover.selectedFolders) {
            if (folder.chatId !in driveCounts) addDrive(folder.chatId, 0, 0)
        }

        // Content: every selected item with its own recursive size, even
        // when nested inside another selected folder (Solid shows each).
        val contentAggregates = mutableMapOf<String, com.drdisagree.teledrive.data.local.dao.FolderTreeAggregate>()
        for (chunk in cover.selectedFolders.map { it.id }.chunked(ID_CHUNK)) {
            for (aggregate in folderDao.propertiesTreeAggregates(chunk)) {
                contentAggregates[aggregate.rootId] = aggregate
            }
        }
        val content = buildList {
            for (folder in cover.selectedFolders) {
                val aggregate = contentAggregates[folder.id]
                add(
                    PropertiesContentItem(
                        id = folder.id,
                        name = folder.name,
                        isFolder = true,
                        fileCount = aggregate?.fileCount ?: 0,
                        folderCount = aggregate?.folderCount ?: 1,
                        sizeBytes = aggregate?.totalBytes ?: 0,
                        category = null
                    )
                )
            }
            for (file in cover.selectedFiles) {
                add(
                    PropertiesContentItem(
                        id = file.id,
                        name = file.name,
                        isFolder = false,
                        fileCount = 1,
                        folderCount = 0,
                        sizeBytes = file.sizeBytes,
                        category = file.category
                    )
                )
            }
        }.sortedWith(
            compareByDescending<PropertiesContentItem> { it.sizeBytes }
                .thenBy { it.name.lowercase() }
        )

        val types = PropertiesTypeBucket.entries.mapNotNull { bucket ->
            typeCounts[bucket]?.let { (count, bytes) ->
                PropertiesTypeSlice(bucket, count, bytes)
            }
        }.sortedByDescending { it.sizeBytes }

        val topFiles = topCandidates
            .distinctBy { it.id }
            .sortedWith(
                compareByDescending<PropertiesTopFile> { it.sizeBytes }
                    .thenBy { it.name.lowercase() }
            )
            .take(TOP_LIMIT)

        // Drive slices with whole-drive totals for the honest donut.
        val chatIds = driveCounts.keys.filterNotNull()
        val titles = if (chatIds.isEmpty()) {
            emptyMap()
        } else {
            storageChannelDao.propertiesDriveTitles(chatIds)
                .associate { it.chatId to it.title }
        }
        val driveTotals = mutableMapOf<Long?, Pair<Long, Long>>()
        if (chatIds.isNotEmpty()) {
            for (row in fileDao.propertiesDriveTotals(chatIds)) {
                driveTotals[row.chatId] = row.fileCount to row.totalBytes
            }
        }
        if (null in driveCounts) {
            val row = fileDao.propertiesNoDriveTotal()
            driveTotals[null] = row.fileCount to row.totalBytes
        }
        val drives = driveCounts.entries.map { (chatId, slot) ->
            val (totalFiles, totalDriveBytes) = driveTotals[chatId] ?: (0L to 0L)
            PropertiesDriveSlice(
                chatId = chatId,
                driveName = cover.driveName(chatId, titles),
                selectedBytes = slot[1],
                selectedFiles = slot[0],
                driveTotalBytes = totalDriveBytes,
                driveTotalFiles = totalFiles
            )
        }.sortedByDescending { it.selectedBytes }

        if (recursiveFiles == 0L) {
            // No files covered: date range falls back to the folders
            // themselves rather than vanishing.
            oldest = cover.selectedFolders.minOfOrNull { it.modifiedAt }
            newest = cover.selectedFolders.maxOfOrNull { it.modifiedAt }
        }

        return SelectionProperties(
            selectedCount = fileIds.size + folderIds.size,
            selectedFiles = fileIds.size,
            selectedFolders = folderIds.size,
            missingCount = cover.missingCount,
            totalBytes = totalBytes,
            recursiveFiles = recursiveFiles,
            recursiveFolders = recursiveFolders,
            content = content,
            types = types,
            topFiles = topFiles,
            drives = drives,
            locationLabel = cover.locationLabel(titles),
            parentLabel = cover.parentLabel(),
            oldestModifiedAt = oldest,
            newestModifiedAt = newest,
            single = cover.single(),
            includesTrashed = cover.selectedFiles.any { it.trashedAt != null } ||
                cover.selectedFolders.any { it.trashedAt != null }
        )
    }

    /**
     * Resolve the selection into disjoint minimal folder roots plus the
     * direct files no selected folder already covers. Ancestry walks are
     * cached per call, so select-all in one folder walks each distinct
     * parent chain once.
     */
    private suspend fun cover(
        fileIds: Set<String>,
        folderIds: Set<String>
    ): Cover {
        val folderCache = mutableMapOf<String, FolderPropertiesRow?>()

        suspend fun folderRow(id: String): FolderPropertiesRow? {
            if (id !in folderCache) {
                folderCache[id] = folderDao.propertiesFoldersByIds(listOf(id)).firstOrNull()
            }
            return folderCache[id]
        }

        suspend fun folderRows(ids: Collection<String>): List<FolderPropertiesRow> {
            val rows = mutableListOf<FolderPropertiesRow>()
            for (chunk in ids.chunked(ID_CHUNK)) {
                val found = folderDao.propertiesFoldersByIds(chunk)
                for (row in found) folderCache[row.id] = row
                rows += found
            }
            return rows
        }

        val selectedFolders = folderRows(folderIds)
        val selectedFiles = mutableListOf<FilePropertiesRow>()
        for (chunk in fileIds.chunked(ID_CHUNK)) {
            selectedFiles += fileDao.propertiesFilesByIds(chunk)
        }
        val missingCount =
            (folderIds.size - selectedFolders.size) + (fileIds.size - selectedFiles.size)

        // Ancestor ids of a folder (parent chain), cycle-guarded.
        suspend fun ancestorsOf(folder: FolderPropertiesRow): List<String> {
            val chain = mutableListOf<String>()
            var parentId = folder.parentId ?: folder.preTrashParentId
            val seen = mutableSetOf(folder.id)
            while (parentId != null && seen.add(parentId) && chain.size < MAX_DEPTH) {
                chain += parentId
                val parent = folderRow(parentId) ?: break
                parentId = parent.parentId ?: parent.preTrashParentId
            }
            return chain
        }

        val selectedFolderIds = selectedFolders.mapTo(mutableSetOf()) { it.id }
        val minimalRoots = mutableListOf<String>()
        val rootByFolderId = mutableMapOf<String, FolderPropertiesRow>()
        for (folder in selectedFolders) {
            val ancestors = ancestorsOf(folder)
            if (ancestors.none { it in selectedFolderIds }) {
                minimalRoots += folder.id
                rootByFolderId[folder.id] = folder
            }
        }
        // Map every selected folder to its minimal root for file coverage.
        for (folder in selectedFolders) {
            if (folder.id in rootByFolderId) continue
            val rootAncestor = ancestorsOf(folder)
                .lastOrNull { it in selectedFolderIds }
            val root = rootAncestor?.let { rootByFolderId[it] }
                ?: minimalRoots.firstOrNull()?.let { rootByFolderId[it] }
            if (root != null) rootByFolderId[folder.id] = root
        }

        // A direct file is already covered when a selected folder contains
        // it and the tree aggregate will count it: always for a trashed
        // root, only for a live file under a live root. A trashed file
        // selected directly under a live folder counts directly, once.
        val directFiles = mutableListOf<FilePropertiesRow>()
        for (file in selectedFiles) {
            var covered = false
            var cursorId = file.folderId
            val seen = mutableSetOf<String>()
            while (cursorId != null && seen.add(cursorId)) {
                if (cursorId in selectedFolderIds) {
                    val root = rootByFolderId[cursorId]
                    covered = root != null &&
                        (root.trashedAt != null || file.trashedAt == null)
                    break
                }
                val cursor = folderRow(cursorId) ?: break
                cursorId = cursor.parentId ?: cursor.preTrashParentId
            }
            if (!covered) directFiles += file
        }

        return Cover(
            selectedFiles = selectedFiles,
            selectedFolders = selectedFolders,
            directFiles = directFiles,
            minimalRoots = minimalRoots,
            missingCount = missingCount,
            folderRow = ::folderRow
        )
    }

    private inner class Cover(
        val selectedFiles: List<FilePropertiesRow>,
        val selectedFolders: List<FolderPropertiesRow>,
        val directFiles: List<FilePropertiesRow>,
        val minimalRoots: List<String>,
        val missingCount: Int,
        private val folderRow: suspend (String) -> FolderPropertiesRow?
    ) {
        fun driveName(chatId: Long?, titles: Map<Long, String>): String =
            if (chatId == null) "Not in a drive yet"
            else titles[chatId] ?: "Drive"

        /** "Drive / Folder / Sub" for one item, or null when unresolvable. */
        suspend fun locationOf(chatId: Long?, folderId: String?): String? {
            val segments = mutableListOf<String>()
            var cursorId = folderId
            val seen = mutableSetOf<String>()
            while (cursorId != null && seen.add(cursorId) && segments.size < MAX_DEPTH) {
                val row = folderRow(cursorId) ?: break
                segments += row.name
                cursorId = row.parentId ?: row.preTrashParentId
            }
            segments.reverse()
            val titles = if (chatId == null) {
                emptyMap()
            } else {
                storageChannelDao.propertiesDriveTitles(listOf(chatId))
                    .associate { it.chatId to it.title }
            }
            return (listOf(driveName(chatId, titles)) + segments).joinToString(" / ")
        }

        suspend fun locationLabel(titles: Map<Long, String>): String {
            val places = mutableSetOf<Pair<Long?, String?>>()
            for (file in selectedFiles) places += file.chatId to file.folderId
            for (folder in selectedFolders) {
                places += folder.chatId to (folder.parentId ?: folder.preTrashParentId)
            }
            if (places.size != 1) return "Multiple locations"
            val (chatId, parentId) = places.single()
            val segments = mutableListOf<String>()
            var cursorId = parentId
            val seen = mutableSetOf<String>()
            while (cursorId != null && seen.add(cursorId) && segments.size < MAX_DEPTH) {
                val row = folderRow(cursorId) ?: break
                segments += row.name
                cursorId = row.parentId ?: row.preTrashParentId
            }
            segments.reverse()
            val place = segments.ifEmpty { listOf("Drive root") }
            return (listOf(driveName(chatId, titles)) + place).joinToString(" / ")
        }

        suspend fun parentLabel(): String? {
            val parents = mutableSetOf<String?>()
            for (file in selectedFiles) parents += file.folderId
            for (folder in selectedFolders) {
                parents += folder.parentId ?: folder.preTrashParentId
            }
            if (parents.size != 1) return null
            val parentId = parents.single() ?: return "Drive root"
            return folderRow(parentId)?.name
        }

        fun single(): SingleItemProperties? {
            if (selectedFiles.size + selectedFolders.size != 1) return null
            selectedFiles.singleOrNull()?.let { file ->
                return SingleItemProperties(
                    name = file.name,
                    isFolder = false,
                    mimeType = file.mimeType,
                    category = file.category,
                    sizeBytes = file.sizeBytes,
                    createdAt = file.createdAt,
                    modifiedAt = file.modifiedAt,
                    addedAt = file.addedAt,
                    contentHash = file.contentHash,
                    partCount = file.partCount,
                    width = file.width,
                    height = file.height,
                    durationMs = file.durationMs,
                    isFavorite = file.isFavorite,
                    isHidden = file.isHidden,
                    isArchived = file.isArchived,
                    isAvailableOffline = file.isAvailableOffline,
                    isEncrypted = file.isEncrypted,
                    hasLocalCopy = file.hasLocalCopy,
                    trashedAt = file.trashedAt
                )
            }
            return selectedFolders.singleOrNull()?.let { folder ->
                SingleItemProperties(
                    name = folder.name,
                    isFolder = true,
                    mimeType = null,
                    category = null,
                    sizeBytes = 0,
                    createdAt = folder.createdAt,
                    modifiedAt = folder.modifiedAt,
                    addedAt = null,
                    contentHash = null,
                    partCount = 0,
                    width = null,
                    height = null,
                    durationMs = null,
                    isFavorite = folder.isFavorite,
                    isHidden = folder.isHidden,
                    isArchived = folder.isArchived,
                    isAvailableOffline = folder.isAvailableOffline,
                    isEncrypted = false,
                    hasLocalCopy = false,
                    trashedAt = folder.trashedAt
                )
            }
        }
    }

    private fun minNullable(a: Long?, b: Long?): Long? = when {
        a == null -> b
        b == null -> a
        else -> minOf(a, b)
    }

    private fun maxNullable(a: Long?, b: Long?): Long? = when {
        a == null -> b
        b == null -> a
        else -> maxOf(a, b)
    }

    private companion object {
        /** Under SQLite's 999-variable floor on older Android. */
        const val ID_CHUNK = 400
        const val TOP_LIMIT = 20
        const val MAX_DEPTH = 128
    }
}
