package com.drdisagree.teledrive.presentation.preview

import com.drdisagree.teledrive.core.files.FileKind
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
    /** vc265: see Route.Preview.showHidden. */
    val showHidden: Boolean = false,
    val showArchived: Boolean = false,
    val sortField: FileSortField = FileSortField.NAME,
    val sortDirection: SortDirection = SortDirection.ASCENDING,
    /** Note 37: play this sequence shuffled, starting from the opened file. */
    val shuffleQueue: Boolean = false,
    /** vc235 items 12/17: explicit queue scope. When set, switching can
     * never land outside this kind, whatever the query returned. */
    val kind: FileKind? = null,
    /** vc235 item 17: queue gathers the folder subtree (kind filter). */
    val folderSubtree: Boolean = false,
    /**
     * vc235 item 23: an explicit ordered queue (Recent) — the exact file
     * ids the listing showed, in listing order. Paging stays inside this
     * list; no query is re-derived. Empty for every query sequence.
     */
    val orderedFileIds: List<String> = emptyList()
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
        showHidden = showHidden,
        showArchived = showArchived,
        sortField = sortField.name,
        sortDescending = sortDirection == SortDirection.DESCENDING,
        shuffleQueue = shuffleQueue,
        kind = kind?.name,
        folderSubtree = folderSubtree,
        orderedFileIds = routeOrderedFileIds(orderedFileIds)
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

/**
 * vc273 (vc272 point 15, title-tap crash): a remembered Gallery queue
 * holds thousands of ids (7,746 in the captured crash). Joining them
 * into the navigation route put a several-hundred-KB string into the
 * destination arguments / saved state on the island return tap — the
 * one navigation that built its route from [PreviewQueueMemory] —
 * and the app died with "keeps stopping" before the player opened.
 * The first Gallery open never carried the ids (query sequence), so
 * only the return path crashed, and only on huge queues.
 *
 * Fix: routes carry at most [MAX_ROUTE_ORDERED_IDS_CHARS] of ids.
 * A larger queue stays in [PreviewQueueMemory] (in-process, where it
 * already lived) and the route carries [QUEUE_MEMORY_MARKER];
 * PreviewViewModel resolves the marker back to the exact queue.
 * Process death loses the memory: the marker then resolves to
 * nothing and the reopen fails closed to the target's own category
 * in its folder (the bare-route rule) — same file, never a wrong
 * item and never a giant route.
 */
const val QUEUE_MEMORY_MARKER = "\u0000queue-memory"
const val MAX_ROUTE_ORDERED_IDS_CHARS = 8_192

internal fun isQueueMemoryMarker(value: String?): Boolean =
    value == QUEUE_MEMORY_MARKER

/** The route form of an ordered queue: ids inline when small, else marker. */
internal fun routeOrderedFileIds(ids: List<String>): String? {
    if (ids.isEmpty()) return null
    val joined = ids.joinToString(ORDERED_ID_SEPARATOR)
    if (joined.length <= MAX_ROUTE_ORDERED_IDS_CHARS) return joined
    PreviewQueueMemory.remember(ids)
    return QUEUE_MEMORY_MARKER
}

/**
 * Resolve a route's ordered-ids value back to queue ids: the marker
 * reads [PreviewQueueMemory]; null means "marker, but the memory is
 * gone" (process death) and the caller must fail closed, never walk
 * an unrelated query. A plain value splits as before.
 */
internal fun resolveRouteOrderedIds(value: String?): List<String>? = when {
    value.isNullOrBlank() -> emptyList()
    isQueueMemoryMarker(value) ->
        PreviewQueueMemory.snapshotIds().takeIf { it.isNotEmpty() }
    else -> value.split(ORDERED_ID_SEPARATOR).filter { it.isNotBlank() }
}

const val CATEGORY_SEPARATOR = ","

/** Newline: file ids never contain one, unlike commas in imported names. */
const val ORDERED_ID_SEPARATOR = "\n"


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


/**
 * vc235 items 12/17: enforce the queue scope at switch time. [categories]
 * empty historically meant "every kind", which is how a Gallery audio queue
 * could land on an HTML file when the sequence scope was lost. Now: an
 * explicit [kind] wins; otherwise a non-empty [categories] list binds; the
 * opened [targetId] is always kept (it is what he tapped), everything else
 * outside scope is dropped from the queue entirely — next/previous, shuffle,
 * auto-advance and the queue sheet all walk this one filtered list.
 */
internal fun enforceQueueScope(
    files: List<DriveFile>,
    targetId: String,
    kind: FileKind?,
    categories: List<FileCategory>
): List<DriveFile> {
    if (kind == null && categories.isEmpty()) return files
    return files.filter { file ->
        file.id == targetId ||
            (kind?.matches(file) ?: (file.category in categories))
    }
}

/**
 * vc238 item 6: a BARE preview route carries no listing at all — the
 * mini-player / floating player / notification / Transfers reopen paths
 * build `Route.Preview(fileId)` and nothing else. Every listing route
 * carries at least its sort (PreviewSequence.routeFor always writes it),
 * its categories, or its ordered ids, so "no sort, no categories, no
 * ordered ids, not mediaOnly" identifies exactly the scope-losing routes.
 */
internal fun isBarePreviewRoute(route: Route.Preview): Boolean =
    route.sortField == null && !route.mediaOnly &&
        route.categories.isNullOrBlank() && route.orderedFileIds.isNullOrBlank() &&
        route.kind == null

/**
 * vc238 item 6: fail closed on a bare route. A media target (image /
 * video / audio) scopes to its own category inside its folder, so a
 * reopened Videos queue can never walk onto audio or documents. A
 * non-media target keeps the mixed folder listing it would have come
 * from (empty = mixed, the Files/Collections behaviour). The original
 * sequence, when [PreviewQueueMemory] still holds it, wins over both.
 */
internal fun bareRouteQueueCategories(targetCategory: FileCategory): List<FileCategory> =
    when (targetCategory) {
        FileCategory.IMAGE, FileCategory.VIDEO, FileCategory.AUDIO ->
            listOf(targetCategory)
        else -> emptyList()
    }

/**
 * vc238 item 6: the last viewer queue, remembered so background park /
 * reopen (mini-player, floating player, notification, Transfers) walks
 * the ORIGINAL sequence — Videos-only stays Videos-only — instead of
 * re-deriving a wider folder queue from a bare route. Process death
 * loses it; that reopen falls back to the fail-closed bare scope above,
 * never to everything. One queue at a time, matching the one parked
 * player the background controller holds.
 */
internal object PreviewQueueMemory {
    @Volatile
    private var queueIds: List<String> = emptyList()

    fun remember(ids: List<String>) {
        if (ids.isNotEmpty()) queueIds = ids.distinct()
    }

    /** The remembered sequence iff [fileId] belongs to it. */
    fun recall(fileId: String): PreviewSequence? =
        queueIds.takeIf { fileId in it }?.let { PreviewSequence(orderedFileIds = it) }

    /** The remembered queue ids, for resolving [QUEUE_MEMORY_MARKER]. */
    fun snapshotIds(): List<String> = queueIds

    fun clear() {
        queueIds = emptyList()
    }
}
