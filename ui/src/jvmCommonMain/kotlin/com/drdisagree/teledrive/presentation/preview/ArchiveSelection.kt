package com.drdisagree.teledrive.presentation.preview

import com.drdisagree.teledrive.core.files.MimeTypes
import com.drdisagree.teledrive.domain.model.FileSortField
import com.drdisagree.teledrive.domain.model.SortDirection

/**
 * Pure decision logic for the ZIP viewer's richer interactions (in-archive image/audio/text
 * preview, multi-selection, folder download, search filter). Everything here is keyed by
 * LISTING INDEX — the position of an entry in the archive's central-directory listing —
 * never by name, so duplicate names, re-sorting and filtering can never retarget an action
 * onto a different entry than the one the user saw. The listing itself is never reordered;
 * sorting and filtering only change which rows are displayed and in what order.
 */

/** What a tap on a file row does. Video plays in-archive on tap only (vc181 B11); it is never a pager page. */
enum class ArchiveEntryTapAction {
    PREVIEW_IMAGE, PLAY_AUDIO, PREVIEW_TEXT, PREVIEW_PDF, PREVIEW_DOCUMENT, PLAY_VIDEO, DOWNLOAD
}

/**
 * Basenames (lowercase, extension-less) that are text by near-universal
 * convention. An archive entry's tap action is decided from the listing
 * alone — no bytes are available to sniff at that point — so an
 * extension-less `README` inside a ZIP can only be recognised by name
 * (X1, vc186). The Files route is not limited to this list: it sniffs the
 * local copy's bytes, so any extension-less text file opens there.
 */
private val EXTENSIONLESS_TEXT_BASENAMES = setOf(
    "readme", "license", "licence", "copying", "copyright", "authors",
    "notice", "changelog", "changes", "history", "news", "todo",
    "install", "makefile", "dockerfile", "jenkinsfile", "vagrantfile",
    "gemfile", "rakefile", "procfile"
)

/** True when [entryName]'s basename is an extension-less known text name (see above). */
fun isExtensionlessTextEntryName(entryName: String): Boolean {
    val base = entryName.substringAfterLast('/').substringAfterLast('\\')
    if (base.contains('.')) return false
    return base.lowercase() in EXTENSIONLESS_TEXT_BASENAMES
}

/**
 * vc241: every archive FILE row is actionable — tap previews or extracts,
 * the trailing button extracts — whether the listing came from the online
 * copy or a local copy on this device. This was gated on `archive.remote`
 * in the Android list, which made every local archive row literally
 * unclickable. Folder rows expand/collapse instead. Pure so the regression
 * is pinned by a unit test, not only by a phone tap.
 */
fun archiveFileRowActionable(isDirectory: Boolean): Boolean = !isDirectory

fun archiveEntryTapAction(entry: ArchiveEntry): ArchiveEntryTapAction {
    if (entry.isDirectory) return ArchiveEntryTapAction.DOWNLOAD
    val mimeType = MimeTypes.fromFileName(entry.name)
    return when {
        MimeTypes.isImage(mimeType) -> ArchiveEntryTapAction.PREVIEW_IMAGE
        MimeTypes.isAudio(mimeType) -> ArchiveEntryTapAction.PLAY_AUDIO
        MimeTypes.isPdf(mimeType) -> ArchiveEntryTapAction.PREVIEW_PDF
        // EPUB and the OOXML trio extract to readable text from the extracted temp file.
        MimeTypes.isEpub(mimeType) || MimeTypes.isOoxml(mimeType) ->
            ArchiveEntryTapAction.PREVIEW_DOCUMENT
        // Video plays in-archive on tap (vc181 B11) via the same verified
        // temp extraction as audio — but it is NOT pager-previewable below.
        MimeTypes.isVideo(mimeType) -> ArchiveEntryTapAction.PLAY_VIDEO
        // The app's own text classification (MimeTypes.isText) decides what counts as text.
        MimeTypes.isText(mimeType) -> ArchiveEntryTapAction.PREVIEW_TEXT
        // X1 (vc186): an extension-less known text name (README & friends)
        // previews as text instead of being download-only.
        isExtensionlessTextEntryName(entry.name) -> ArchiveEntryTapAction.PREVIEW_TEXT
        // Everything else stays download-only.
        else -> ArchiveEntryTapAction.DOWNLOAD
    }
}

/**
 * Whether [entry] can appear in the in-zip preview pager at all: it must open in place
 * (image / audio / text / pdf / document / video) rather than download. Since vc210
 * no entry size removes a previewable type from the pager (see the vc210 note at
 * [archiveEntryTextPreviewable]).
 *
 * vc183 (Pranto's vc182 field order): video IS a pager page now — the unified
 * sequence is the Files-pager model, one page per previewable entry of every
 * type, so swipe and prev/next can cross image↔video in both directions.
 * Inclusion in the sequence does NOT mean a swipe extracts the video: a video
 * page first publishes only [ArchiveEntryPreview.VideoPlaceholder] (no
 * extraction, no free-space preflight), and the whole-file extraction runs
 * only on the deliberate Play tap on that page (see PreviewViewModel). That
 * is the closest in-zip mirror of the Files pager, where a video page exists
 * for every video but its player is only created/prepared once the page is
 * the active one — except that Files can stream, while an archive entry can
 * only be extracted whole, so the deliberate step is a Play button instead
 * of autoplay-on-settle.
 */
fun archiveEntryPreviewable(entry: ArchiveEntry): Boolean =
    when (archiveEntryTapAction(entry)) {
        ArchiveEntryTapAction.PREVIEW_IMAGE,
        ArchiveEntryTapAction.PLAY_AUDIO,
        ArchiveEntryTapAction.PLAY_VIDEO -> true
        ArchiveEntryTapAction.PREVIEW_TEXT -> archiveEntryTextPreviewable(entry)
        ArchiveEntryTapAction.PREVIEW_PDF -> archiveEntryPdfPreviewable(entry)
        ArchiveEntryTapAction.PREVIEW_DOCUMENT -> archiveEntryDocumentPreviewable(entry)
        ArchiveEntryTapAction.DOWNLOAD -> false
    }

/** True when [entry] is an in-archive video (its pager page is a placeholder until Play). */
fun archiveEntryIsVideo(entry: ArchiveEntry): Boolean =
    archiveEntryTapAction(entry) == ArchiveEntryTapAction.PLAY_VIDEO

/**
 * Legacy vc181/vc182 helper, kept for compatibility: the single-entry overlay
 * sequence a tapped video used to publish. vc183 no longer uses it — a tapped
 * or swiped-to video publishes its position in the unified sequence
 * ([archivePreviewPagerIndices]) instead.
 */
fun archiveVideoPreviewSequence(entryIndex: Int): List<Int> = listOf(entryIndex)

/** Headroom kept free beyond an in-archive video's own temp file. */
const val ARCHIVE_VIDEO_SPACE_MARGIN_BYTES: Long = 16L * 1024 * 1024

/**
 * The free-space preflight for in-archive video (vc181 B11): the entry's
 * exact uncompressed size (from the listing) plus a fixed margin must fit
 * in [freeBytes] (the temp dir's usable space) BEFORE extraction starts.
 * Extraction streams ranged reads to the temp file, so peak extra usage is
 * the temp itself plus small buffers — the margin covers the buffers.
 * Without this, a disk-full mid-extraction would surface as archive
 * corruption, which it is not. Written subtraction-first so no size can
 * overflow it.
 */
fun archiveVideoFitsInFreeSpace(entrySizeBytes: Long, freeBytes: Long): Boolean =
    entrySizeBytes >= 0 &&
        freeBytes - entrySizeBytes >= ARCHIVE_VIDEO_SPACE_MARGIN_BYTES

/**
 * The in-zip preview pager sequence — THE unified sequence (vc183): the LISTING
 * INDICES of the previewable entries of [listing], in the order the archive list
 * shows them — the archive tree flattened with every folder expanded under the
 * remembered archive sort, i.e. the rows of the fully expanded list with the
 * download-only rows removed. Every previewable type is in it (image, audio,
 * video, text, PDF, document), in display order, matching the Files pager,
 * whose sequence is built from the browsed query and simply contains no page
 * for a file that is not in it. This one sequence drives the swipe pager, the
 * image pager's steps and the video player's prev/next buttons alike.
 * Identity stays the listing index, so duplicate names each keep their own
 * page and extraction.
 */
fun archivePreviewPagerIndices(
    listing: List<ArchiveEntry>,
    sortField: FileSortField = FileSortField.NAME,
    sortDirection: SortDirection = SortDirection.ASCENDING
): List<Int> {
    if (listing.isEmpty()) return emptyList()
    val root = buildArchiveTreeIndexed(
        listing.mapIndexed { index, entry -> IndexedArchiveEntry(index, entry) }
    )
    val rows = flattenArchive(root, allFolderPaths(root), sortField, sortDirection)
    return rows.mapNotNull { row ->
        val entryIndex = row.node.entryIndex ?: return@mapNotNull null
        entryIndex.takeIf { archiveEntryPreviewable(listing[entryIndex]) }
    }
}

/** The unified sequence, under its vc183 name — exactly [archivePreviewPagerIndices]. */
fun archiveUnifiedPreviewIndices(
    listing: List<ArchiveEntry>,
    sortField: FileSortField = FileSortField.NAME,
    sortDirection: SortDirection = SortDirection.ASCENDING
): List<Int> = archivePreviewPagerIndices(listing, sortField, sortDirection)

/**
 * Whether the pager page at [position] in [pagerIndices] is a video entry of
 * [listing] — the pure decision the view model uses to publish a video
 * placeholder (no extraction) instead of extracting on a swipe/step.
 */
fun archivePagerPageIsVideo(
    listing: List<ArchiveEntry>,
    pagerIndices: List<Int>,
    position: Int
): Boolean {
    val entryIndex = pagerIndices.getOrNull(position) ?: return false
    val entry = listing.getOrNull(entryIndex) ?: return false
    return archiveEntryIsVideo(entry)
}

/**
 * The video-only subsequence of the unified sequence: the LISTING INDICES of
 * the archive's video entries, in the same flattened display order as
 * [archivePreviewPagerIndices], filtered to PLAY_VIDEO entries. In vc182 this
 * queue drove the player's SkipPrevious/SkipNext buttons; in vc183 those
 * buttons follow the unified sequence instead (they can step onto images and
 * every other previewable type), and this helper remains as the pure
 * video-subsequence view of that sequence. Identity stays the listing index,
 * so duplicate names each keep their own slot.
 */
fun archiveVideoQueueIndices(
    listing: List<ArchiveEntry>,
    sortField: FileSortField = FileSortField.NAME,
    sortDirection: SortDirection = SortDirection.ASCENDING
): List<Int> {
    if (listing.isEmpty()) return emptyList()
    val root = buildArchiveTreeIndexed(
        listing.mapIndexed { index, entry -> IndexedArchiveEntry(index, entry) }
    )
    val rows = flattenArchive(root, allFolderPaths(root), sortField, sortDirection)
    return rows.mapNotNull { row ->
        val entryIndex = row.node.entryIndex ?: return@mapNotNull null
        entryIndex.takeIf {
            archiveEntryTapAction(listing[entryIndex]) == ArchiveEntryTapAction.PLAY_VIDEO
        }
    }
}

/**
 * Natural ordering for archive paths: digit runs compare by numeric value, so
 * `page2.jpg` sorts before `page10.jpg` (the archive list's plain lexicographic
 * NAME sort gives 1, 10, 11, 2, … — unusable for comic pages). Non-digit runs
 * compare case-insensitively. Digit runs compare by stripped-of-leading-zeros
 * length, then lexicographically, so absurdly long runs cannot overflow.
 * Numerically equal runs (zero-padded variants like `001.jpg` vs `1.jpg`) fall
 * through to the remaining characters; the caller adds a listing-index
 * tie-break, so the overall order is always deterministic.
 */
fun compareNaturalPaths(a: String, b: String): Int {
    var i = 0
    var j = 0
    while (i < a.length && j < b.length) {
        val ca = a[i]
        val cb = b[j]
        if (ca.isDigit() && cb.isDigit()) {
            var endA = i
            while (endA < a.length && a[endA].isDigit()) endA++
            var endB = j
            while (endB < b.length && b[endB].isDigit()) endB++
            val runA = a.substring(i, endA).trimStart('0')
            val runB = b.substring(j, endB).trimStart('0')
            if (runA.length != runB.length) return runA.length - runB.length
            val byDigits = runA.compareTo(runB)
            if (byDigits != 0) return byDigits
            i = endA
            j = endB
        } else {
            val byChar = ca.lowercaseChar().compareTo(cb.lowercaseChar())
            if (byChar != 0) return byChar
            i++
            j++
        }
    }
    return (a.length - i) - (b.length - j)
}

/**
 * The CBZ comic pager sequence: the LISTING INDICES of the archive's page
 * entries, in reading order. Pages are IMAGE entries only, filtered by image
 * mime explicitly — a ZIP pager's text rule would turn `ComicInfo.xml` (XML
 * counts as text) into a page, and `.txt`/`.nfo`/`Thumbs.db`/nested archives
 * are not pages either. Order is the natural sort of the full normalized
 * path, so flat books and one-folder books both read 1, 2, …, 10; ties (and
 * duplicate names) break on the listing index, so every page keeps its own
 * listing-index identity for extraction. This is a separate sequence builder
 * on purpose: the plain-ZIP pager sequence and archive sort do not move.
 */
fun comicPageSequence(listing: List<ArchiveEntry>): List<Int> =
    listing.indices
        .filter { index ->
            val entry = listing[index]
            // macOS resource-fork junk carries real image extensions, so the
            // mime filter alone cannot keep it out of the page sequence.
            val segments = entry.name.replace('\\', '/').split('/')
            !entry.isDirectory && "__MACOSX" !in segments &&
                MimeTypes.isImage(MimeTypes.fromFileName(entry.name))
        }
        .sortedWith { first, second ->
            val byPath = compareNaturalPaths(
                listing[first].name.replace('\\', '/'),
                listing[second].name.replace('\\', '/')
            )
            if (byPath != 0) byPath else first - second
        }

/** The position of [entryIndex] in a pager sequence, or -1 when it has no page. */
fun archivePreviewPagerPosition(pagerIndices: List<Int>, entryIndex: Int): Int =
    pagerIndices.indexOf(entryIndex)

/**
 * Where one pager step lands: [position] moved by [delta] (negative = previous),
 * clamped to the sequence — no wrap-around, like the Files pager for image/text
 * pages. Null when the step would leave the sequence (already at that end), the
 * sequence is empty, or [position] is not a valid page, so callers can treat a
 * null as "stay".
 */
fun archivePreviewPagerTarget(pagerSize: Int, position: Int, delta: Int): Int? {
    if (pagerSize <= 0 || position !in 0 until pagerSize) return null
    return (position + delta).takeIf { it in 0 until pagerSize }
}

/**
 * vc210 (Notes 21 + 10a): the in-archive size caps are GONE. Text entries
 * were capped at 10 MiB (vc189, Note 27 — itself raised from 2 MiB after
 * Pranto hit that cap on a 6.0 MB in-zip JSON), PDFs at 50 MiB and
 * EPUB/OOXML documents at 20 MiB, each refusing with "Download it
 * instead". Entry size was never the real cost for any of them:
 * extraction streams the entry to a temp file on disk, a PDF then
 * renders page-at-a-time, document extraction output is char-capped,
 * and a text entry is read through the ViewModel's bounded read
 * (ARCHIVE_TEXT_PREVIEW_LIMIT — a truncated read with an on-screen
 * notice past it, never a refusal) and rendered by vc209's chunked
 * large-text renderer. Images, audio and video entries were already
 * previewable at any size here; text/PDF/document entries now match.
 * The three predicates below are therefore type checks only, kept as
 * named seams so call sites and host tests keep their shape.
 */

/** True when [entry] may be previewed as a PDF: right type, any size (vc210). */
fun archiveEntryPdfPreviewable(entry: ArchiveEntry): Boolean =
    archiveEntryTapAction(entry) == ArchiveEntryTapAction.PREVIEW_PDF

/** True when [entry] may be extracted as document text: right type, any size (vc210). */
fun archiveEntryDocumentPreviewable(entry: ArchiveEntry): Boolean =
    archiveEntryTapAction(entry) == ArchiveEntryTapAction.PREVIEW_DOCUMENT

/** True when [entry] may be previewed as text: right type, any size (vc210). */
fun archiveEntryTextPreviewable(entry: ArchiveEntry): Boolean =
    archiveEntryTapAction(entry) == ArchiveEntryTapAction.PREVIEW_TEXT

/** One planned download: the entry at [entryIndex], saved under [subFolderPath] ("" = flat). */
data class ArchiveDownloadStep(
    val entryIndex: Int,
    val entryName: String,
    val occurrence: Int,
    val subFolderPath: String = ""
)

/** The entry's file name (last path segment), as downloads and messages display it. */
fun archiveEntryDisplayName(entry: ArchiveEntry): String =
    entry.name.substringAfterLast('/').substringAfterLast('\\').ifBlank { entry.name }

/** The entry's in-archive parent folder path ("" at the archive root), '/'-separated. */
fun archiveEntryParentPath(entry: ArchiveEntry): String =
    entry.name.replace('\\', '/').substringBeforeLast('/', "")

/**
 * Plans downloads for directly selected file entries, in listing order, saved flat —
 * the same destination a single tap-download used before selection existed.
 * Directory and out-of-range indices are skipped.
 */
fun planArchiveDownloads(
    listing: List<ArchiveEntry>,
    entryIndices: Collection<Int>
): List<ArchiveDownloadStep> = entryIndices
    .distinct()
    .sorted()
    .mapNotNull { index ->
        val entry = listing.getOrNull(index) ?: return@mapNotNull null
        if (entry.isDirectory) return@mapNotNull null
        val occurrence = archiveEntryOccurrence(listing, index)
        if (occurrence < 0) null
        else ArchiveDownloadStep(index, entry.name, occurrence)
    }

/**
 * Every non-directory entry inside [folderPath] (an archive folder path as carried by the
 * tree, '/'-separated, no trailing slash), recursively, in listing order. Matching is by
 * path prefix on the normalized entry name, so nested folders are included and two
 * same-named folders in different parents never mix. The folder's own directory entry,
 * when the archive has one, is not a download and is excluded.
 */
fun expandArchiveFolder(listing: List<ArchiveEntry>, folderPath: String): List<Int> {
    val prefix = folderPath.replace('\\', '/').trim('/') + "/"
    return listing.indices.filter { index ->
        val entry = listing[index]
        !entry.isDirectory && entry.name.replace('\\', '/').startsWith(prefix)
    }
}

/**
 * Plans a folder download: every file under each folder in [folderPaths], each saved into
 * its in-archive parent folder so the folder structure is recreated under Downloads.
 * An entry reached through several selected folders is planned once.
 */
fun planArchiveFolderDownloads(
    listing: List<ArchiveEntry>,
    folderPaths: Collection<String>
): List<ArchiveDownloadStep> {
    val indices = folderPaths.flatMap { expandArchiveFolder(listing, it) }.distinct().sorted()
    return indices.mapNotNull { index ->
        val entry = listing.getOrNull(index) ?: return@mapNotNull null
        val occurrence = archiveEntryOccurrence(listing, index)
        if (occurrence < 0) null
        else ArchiveDownloadStep(
            entryIndex = index,
            entryName = entry.name,
            occurrence = occurrence,
            subFolderPath = archiveEntryParentPath(entry)
        )
    }
}

/**
 * vc241: Extract-all — every non-directory entry in listing order, each
 * saved into its in-archive parent folder so the whole structure is
 * recreated under Downloads (the folder-download destination rule applied
 * to the archive root). Directory entries themselves plan nothing.
 */
fun planArchiveExtractAll(listing: List<ArchiveEntry>): List<ArchiveDownloadStep> =
    listing.indices.mapNotNull { index ->
        val entry = listing[index]
        if (entry.isDirectory) return@mapNotNull null
        val occurrence = archiveEntryOccurrence(listing, index)
        if (occurrence < 0) null
        else ArchiveDownloadStep(
            entryIndex = index,
            entryName = entry.name,
            occurrence = occurrence,
            subFolderPath = archiveEntryParentPath(entry)
        )
    }

/**
 * Merges a direct file selection with folder selections into one plan. An entry covered
 * by a selected folder keeps the folder's structured destination; a directly selected
 * entry outside every selected folder is saved flat. One entry is never planned twice.
 */
fun planArchiveSelectionDownloads(
    listing: List<ArchiveEntry>,
    entryIndices: Collection<Int>,
    folderPaths: Collection<String>
): List<ArchiveDownloadStep> {
    val structured = planArchiveFolderDownloads(listing, folderPaths)
    val covered = structured.map { it.entryIndex }.toSet()
    val flat = planArchiveDownloads(listing, entryIndices.filter { it !in covered })
    return (structured + flat).sortedBy { it.entryIndex }
}

/** Toggle one entry in a selection set — the main browser's tap-to-toggle in selection mode. */
fun toggleArchiveSelection(selection: Set<Int>, entryIndex: Int): Set<Int> =
    if (entryIndex in selection) selection - entryIndex else selection + entryIndex

/** A selection over the archive tree: file entries by listing index, folders by path. */
data class ArchiveSelectionSet(
    val entryIndices: Set<Int> = emptySet(),
    val folderPaths: Set<String> = emptySet()
)

/**
 * The selection bar's Select all: every row in the current folder view — the
 * flattened [rows] the list is showing right now, so an active search filter or
 * collapsed folders bound it exactly like Transfers' "Select visible" bounds
 * its list — merged onto the current selection. File rows contribute their
 * listing index; folder rows contribute their path (a selected folder downloads
 * its whole contents, so rows inside a collapsed folder are covered through it).
 */
fun selectAllArchiveVisible(
    rows: List<ArchiveRowState>,
    current: ArchiveSelectionSet
): ArchiveSelectionSet {
    // Accumulate into mutable sets: rebuilding with `set + element` per row is
    // O(n²) in set copies (~11k visible rows froze the UI thread).
    val entries = current.entryIndices.toMutableSet()
    val folders = current.folderPaths.toMutableSet()
    for (row in rows) {
        val node = row.node
        if (node.isDirectory) {
            folders.add(node.path)
        } else {
            node.entryIndex?.let { entries.add(it) }
        }
    }
    return ArchiveSelectionSet(entries, folders)
}

/**
 * The main browser's range-selection rule (FilesViewModel.extendRangeSelection): a drag
 * paints [rangeIndices] onto the snapshot taken when the drag started — selecting when
 * [shouldSelect], deselecting otherwise — never onto the live set, so moving the finger
 * back shrinks the painted range again instead of accumulating.
 */
fun applyArchiveRangeSelection(
    base: Set<Int>,
    rangeIndices: Collection<Int>,
    shouldSelect: Boolean
): Set<Int> = if (shouldSelect) base + rangeIndices else base - rangeIndices.toSet()

/**
 * Search matching for one entry, mirroring the main view's search: a case-insensitive
 * substring match on the file name. A file also matches when any of its ancestor folder
 * names matches, because the app's folder search returns the folder itself and the tree
 * must keep the path to it reachable.
 */
fun archiveEntryMatchesQuery(entry: ArchiveEntry, query: String): Boolean {
    val needle = query.trim().lowercase()
    if (needle.isEmpty()) return true
    val segments = entry.name.replace('\\', '/').split('/').filter { it.isNotEmpty() }
    return segments.any { it.lowercase().contains(needle) }
}

/**
 * The set of listing indices visible under [query]: every matching entry, plus — so the
 * tree can render the path — nothing else needs adding here because folder rows are
 * derived from the included entries' paths by the tree builder.
 */
fun archiveFilterIndices(listing: List<ArchiveEntry>, query: String): Set<Int> =
    listing.indices.filter { archiveEntryMatchesQuery(listing[it], query) }.toSet()

/**
 * Selection pruning under an active filter, mirroring SearchViewModel: when the results
 * change, the selection is intersected with what still matches — a selection cannot
 * outlive the result set it was made from.
 */
fun pruneArchiveSelection(selection: Set<Int>, visibleIndices: Set<Int>): Set<Int> =
    selection intersect visibleIndices

/** One step of the ZIP viewer's back navigation, in the order back must consume them. */
enum class ArchiveBackStep { CLOSE_PREVIEW, CLEAR_SEARCH, EXIT_SELECTION, COLLAPSE_FOLDER, EXIT_VIEWER }

/**
 * The ZIP viewer's back priority, shared by the on-screen back arrow and the system
 * back button so the two can never drift apart: close an open in-zip preview first,
 * then clear an active search, then exit selection mode, then go up one in-zip folder
 * level (collapse the deepest expanded folder), and only leave the viewer when none
 * of those apply.
 */
fun archiveBackStep(
    hasPreview: Boolean,
    searchActive: Boolean,
    selectionActive: Boolean,
    hasExpandedFolder: Boolean
): ArchiveBackStep = when {
    hasPreview -> ArchiveBackStep.CLOSE_PREVIEW
    searchActive -> ArchiveBackStep.CLEAR_SEARCH
    selectionActive -> ArchiveBackStep.EXIT_SELECTION
    hasExpandedFolder -> ArchiveBackStep.COLLAPSE_FOLDER
    else -> ArchiveBackStep.EXIT_VIEWER
}

/**
 * The folder one back step collapses: the deepest expanded folder (most path
 * segments). Ties break on the path itself so the choice is deterministic for a
 * given expansion set. Null when nothing is expanded (the viewer is at the zip root).
 */
fun deepestExpandedArchiveFolder(expanded: Collection<String>): String? =
    expanded.maxWithOrNull(
        compareBy<String> { path -> path.count { it == '/' } }.thenBy { it }
    )
