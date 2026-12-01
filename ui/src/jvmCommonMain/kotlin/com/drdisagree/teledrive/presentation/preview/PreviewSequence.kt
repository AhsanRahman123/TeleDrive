package com.drdisagree.teledrive.presentation.preview

import com.drdisagree.teledrive.domain.model.DriveFile
import com.drdisagree.teledrive.domain.model.FileCategory
import com.drdisagree.teledrive.domain.model.FileSortField
import com.drdisagree.teledrive.domain.model.SortDirection
import com.drdisagree.teledrive.presentation.navigation.Route

/** So paging sideways walks the same files in the same order, not a freshly guessed query. */
data class PreviewSequence(
    val folderId: String? = null,
    val filterByFolder: Boolean = false,
    val nameQuery: String? = null,
    val categories: List<FileCategory> = emptyList(),
    val favoritesOnly: Boolean = false,
    val availableOfflineOnly: Boolean = false,
    val backedUpOnly: Boolean = false,
    val notBackedUpOnly: Boolean = false,
    val missingThumbnailOnly: Boolean = false,
    val withThumbnailOnly: Boolean = false,
    val extension: String? = null,
    val minSizeBytes: Long? = null,
    val maxSizeBytes: Long? = null,
    val modifiedAfter: Long? = null,
    val modifiedBefore: Long? = null,
    val hiddenOnly: Boolean = false,
    val archivedOnly: Boolean = false,
    val sortField: FileSortField = FileSortField.NAME,
    val sortDirection: SortDirection = SortDirection.ASCENDING,
    /** Note 37: play this sequence shuffled, starting from the opened file. */
    val shuffleQueue: Boolean = false
) {

    fun routeFor(fileId: String): Route.Preview = Route.Preview(
        fileId = fileId,
        folderId = folderId,
        filterByFolder = filterByFolder,
        nameQuery = nameQuery,
        categories = categories.takeIf { it.isNotEmpty() }
            ?.joinToString(CATEGORY_SEPARATOR) { it.name },
        favoritesOnly = favoritesOnly,
        availableOfflineOnly = availableOfflineOnly,
        backedUpOnly = backedUpOnly,
        notBackedUpOnly = notBackedUpOnly,
        missingThumbnailOnly = missingThumbnailOnly,
        withThumbnailOnly = withThumbnailOnly,
        extension = extension,
        minSizeBytes = minSizeBytes,
        maxSizeBytes = maxSizeBytes,
        modifiedAfter = modifiedAfter,
        modifiedBefore = modifiedBefore,
        hiddenOnly = hiddenOnly,
        archivedOnly = archivedOnly,
        sortField = sortField.name,
        sortDescending = sortDirection == SortDirection.DESCENDING,
        shuffleQueue = shuffleQueue
    )
}

/**
 * The queue a shuffle entry point plays: the opened file first, the rest of
 * the sequence in random order. With [shuffle] off (every existing entry
 * point) the sequence is returned untouched. Pure and seedable for tests.
 */
internal fun applyShuffleQueue(
    files: List<DriveFile>,
    targetId: String,
    shuffle: Boolean,
    random: kotlin.random.Random = kotlin.random.Random.Default
): List<DriveFile> {
    if (!shuffle || files.size <= 1) return files
    val target = files.firstOrNull { it.id == targetId } ?: return files
    val rest = files.filterNot { it.id == targetId }.shuffled(random)
    return listOf(target) + rest
}

const val CATEGORY_SEPARATOR = ","


/** The viewer destination after a successful move, kept pure so the navigation rule is testable. */
internal data class PreviewMoveResult(
    val files: List<DriveFile>,
    val initialIndex: Int,
    val closeViewer: Boolean
)

internal fun previewAfterMove(
    currentFiles: List<DriveFile>,
    movedFile: DriveFile,
    currentIndex: Int
): PreviewMoveResult {
    val actualIndex = currentFiles.indexOfFirst { it.id == movedFile.id }
        .takeIf { it >= 0 }
        ?: currentIndex.coerceIn(0, (currentFiles.size - 1).coerceAtLeast(0))
    val remaining = currentFiles.filterNot { it.id == movedFile.id }
    val movedMedia = movedFile.category == FileCategory.IMAGE ||
        movedFile.category == FileCategory.VIDEO
    val nextFiles = if (movedMedia) {
        remaining.filter { it.category == FileCategory.IMAGE || it.category == FileCategory.VIDEO }
    } else {
        remaining
    }

    if (nextFiles.isEmpty()) {
        return PreviewMoveResult(emptyList(), 0, closeViewer = true)
    }

    val originalPositions = currentFiles.mapIndexed { index, file -> file.id to index }.toMap()
    val nextIndex = if (movedMedia) {
        nextFiles.indexOfFirst { (originalPositions[it.id] ?: -1) > actualIndex }
            .takeIf { it >= 0 }
            ?: nextFiles.indexOfLast { (originalPositions[it.id] ?: Int.MAX_VALUE) < actualIndex }
                .coerceAtLeast(0)
    } else {
        actualIndex.coerceIn(0, nextFiles.lastIndex)
    }

    return PreviewMoveResult(nextFiles, nextIndex, closeViewer = false)
}
