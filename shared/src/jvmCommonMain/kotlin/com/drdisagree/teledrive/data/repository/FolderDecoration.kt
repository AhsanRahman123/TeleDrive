package com.drdisagree.teledrive.data.repository

import com.drdisagree.teledrive.data.local.dao.DecorationFileAggregate
import com.drdisagree.teledrive.data.local.dao.DecorationFolderRow
import com.drdisagree.teledrive.data.local.dao.DecorationUploadingAggregate
import com.drdisagree.teledrive.domain.model.FolderDownloadState
import com.drdisagree.teledrive.domain.model.folderDownloadState

/**
 * vc262: recursive folder totals as decoration, computed in ONE
 * in-memory tree pass over lightweight aggregates.
 *
 * Before this, every folder listing gated its first paint on a
 * recursive per-row CTE, and three more whole-drive recursive CTEs
 * (total sizes, download counts, uploading counts) re-ran per screen
 * on every files/folders write. On a large library that starved the
 * Room executor and no section painted inside the load timeout.
 *
 * Now listings paint from direct rows first; this decoration lands
 * after and is merged in. The numbers preserve the old queries'
 * semantics:
 * - [fileCounts]/[folderCounts] per visibility combination match
 *   observeChildrenWithCountsScoped: the tree walk prunes child
 *   folders failing the hidden/archived filter, files are filtered
 *   the same way, trashed folders/files never count.
 * - [favoriteFileCount]/[favoriteFolderCount] match the old
 *   observeFavorites counts: tree prunes trashed only, files count
 *   only when neither hidden nor archived.
 * - [totalSizeBytes], [downloadState] and [uploadingCount] match
 *   observeFolderTotalSizes / observeFolderDownloadCounts /
 *   observeFolderUploadingCounts: tree prunes trashed only, files
 *   unfiltered.
 *
 * One deliberate narrowing: the old size/download/uploading CTEs did
 * not check a child folder's chatId, so a tangled cross-chat child
 * folder's files counted toward this chat's ancestors. Decoration is
 * computed per chat from that chat's folders only, so such a child
 * now counts in its own chat. Normal libraries (child folders share
 * the parent's chat) are unaffected.
 */
data class FolderDecoration(
    /** Index: (showHidden ? 2 : 0) + (showArchived ? 1 : 0). */
    val fileCounts: IntArray,
    val folderCounts: IntArray,
    val favoriteFileCount: Int,
    val favoriteFolderCount: Int,
    val totalSizeBytes: Long,
    val downloadState: FolderDownloadState,
    val uploadingCount: Int
) {
    fun fileCount(showHidden: Boolean, showArchived: Boolean): Int =
        fileCounts[comboIndex(showHidden, showArchived)]

    fun folderCount(showHidden: Boolean, showArchived: Boolean): Int =
        folderCounts[comboIndex(showHidden, showArchived)]

    // IntArray fields: identity equals would defeat distinctUntilChanged
    // on the merged listings, re-emitting identical rows every refresh.
    override fun equals(other: Any?): Boolean =
        other is FolderDecoration &&
            fileCounts.contentEquals(other.fileCounts) &&
            folderCounts.contentEquals(other.folderCounts) &&
            favoriteFileCount == other.favoriteFileCount &&
            favoriteFolderCount == other.favoriteFolderCount &&
            totalSizeBytes == other.totalSizeBytes &&
            downloadState == other.downloadState &&
            uploadingCount == other.uploadingCount

    override fun hashCode(): Int {
        var result = fileCounts.contentHashCode()
        result = 31 * result + folderCounts.contentHashCode()
        result = 31 * result + favoriteFileCount
        result = 31 * result + favoriteFolderCount
        result = 31 * result + totalSizeBytes.hashCode()
        result = 31 * result + downloadState.hashCode()
        result = 31 * result + uploadingCount
        return result
    }

    companion object {
        fun comboIndex(showHidden: Boolean, showArchived: Boolean): Int =
            (if (showHidden) 2 else 0) + (if (showArchived) 1 else 0)
    }
}

/** Mutable accumulator for one folder during the post-order pass. */
private class DecorationAccumulator {
    val fileCounts = IntArray(4)
    val folderCounts = IntArray(4)
    var favoriteFileCount = 0
    var favoriteFolderCount = 0
    var totalFiles = 0
    var localFiles = 0
    var totalBytes = 0L
    var uploading = 0
}

/**
 * Accumulates [fileAggregates] and [uploadingAggregates] up the
 * folder tree described by [folders]. Trashed folders are excluded
 * from every total (their subtree contributes nothing to ancestors),
 * matching the old CTEs; a non-trashed folder whose parent is
 * missing, trashed or in another chat is treated as a root so its
 * own totals still compute. Parent cycles cannot loop: each folder
 * is accumulated at most once.
 */
fun computeFolderDecoration(
    folders: List<DecorationFolderRow>,
    fileAggregates: List<DecorationFileAggregate>,
    uploadingAggregates: List<DecorationUploadingAggregate>
): Map<String, FolderDecoration> {
    val live = folders.filter { it.trashedAt == null }
    if (live.isEmpty()) return emptyMap()
    val byId = live.associateBy { it.id }
    val children = HashMap<String, MutableList<DecorationFolderRow>>()
    val roots = mutableListOf<DecorationFolderRow>()
    for (folder in live) {
        val parent = folder.parentId?.takeIf { it in byId }
        if (parent == null) roots += folder
        else children.getOrPut(parent) { mutableListOf() } += folder
    }

    val own = HashMap<String, DecorationAccumulator>()
    fun accumulator(id: String) = own.getOrPut(id) { DecorationAccumulator() }
    for (aggregate in fileAggregates) {
        val folderId = aggregate.folderId ?: continue
        if (folderId !in byId) continue
        val acc = accumulator(folderId)
        // Combo index: (showHidden ? 2 : 0) + (showArchived ? 1 : 0).
        acc.fileCounts[0] += aggregate.visibleFiles
        acc.fileCounts[1] += aggregate.visibleFiles + aggregate.archivedFiles
        acc.fileCounts[2] += aggregate.visibleFiles + aggregate.hiddenFiles
        acc.fileCounts[3] += aggregate.fileCount
        acc.favoriteFileCount += aggregate.visibleFiles
        acc.totalFiles += aggregate.fileCount
        acc.localFiles += aggregate.localFiles
        acc.totalBytes += aggregate.totalBytes
    }
    for (aggregate in uploadingAggregates) {
        val folderId = aggregate.folderId ?: continue
        if (folderId !in byId) continue
        accumulator(folderId).uploading += aggregate.uploadingFiles
    }

    val result = HashMap<String, FolderDecoration>(live.size)
    val visited = HashSet<String>(live.size)

    // Iterative post-order so a deep tree cannot overflow the stack.
    fun accumulate(root: DecorationFolderRow) {
        val stack = ArrayDeque<Pair<DecorationFolderRow, Boolean>>()
        stack.addLast(root to false)
        while (stack.isNotEmpty()) {
            val (folder, expanded) = stack.removeLast()
            if (!expanded) {
                if (!visited.add(folder.id)) continue
                stack.addLast(folder to true)
                for (child in children[folder.id].orEmpty()) {
                    if (child.id !in visited) stack.addLast(child to false)
                }
                continue
            }
            val acc = accumulator(folder.id)
            for (child in children[folder.id].orEmpty()) {
                val childDecoration = result[child.id] ?: continue
                for (combo in 0..3) {
                    val showHidden = combo >= 2
                    val showArchived = combo % 2 == 1
                    if ((showHidden || !child.isHidden) &&
                        (showArchived || !child.isArchived)
                    ) {
                        acc.fileCounts[combo] += childDecoration.fileCounts[combo]
                        acc.folderCounts[combo] += 1 + childDecoration.folderCounts[combo]
                    }
                }
                acc.favoriteFileCount += childDecoration.favoriteFileCount
                acc.favoriteFolderCount += 1 + childDecoration.favoriteFolderCount
                acc.totalBytes += childDecoration.totalSizeBytes
                acc.uploading += childDecoration.uploadingCount
                // totalFiles/localFiles ride along in the accumulator of
                // the child; read them back through a side map below.
                val childAcc = own[child.id]
                if (childAcc != null) {
                    acc.totalFiles += childAcc.totalFiles
                    acc.localFiles += childAcc.localFiles
                }
            }
            result[folder.id] = FolderDecoration(
                fileCounts = acc.fileCounts.copyOf(),
                folderCounts = acc.folderCounts.copyOf(),
                favoriteFileCount = acc.favoriteFileCount,
                favoriteFolderCount = acc.favoriteFolderCount,
                totalSizeBytes = acc.totalBytes,
                downloadState = folderDownloadState(acc.totalFiles, acc.localFiles),
                uploadingCount = acc.uploading
            )
        }
    }
    for (root in roots) accumulate(root)
    // Folders trapped in a parent cycle are nobody's root; accumulate
    // each remaining one so its row still gets totals (the visited
    // guard keeps the cycle from looping).
    for (folder in live) {
        if (folder.id !in visited) accumulate(folder)
    }
    return result
}
