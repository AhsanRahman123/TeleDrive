package com.drdisagree.teledrive.core.files

import java.io.File

/**
 * vc254 multi-folder upload planning.
 *
 * Pure, iterative (no recursion: deep trees cannot blow the stack) helpers
 * shared by the Android picker preview and the import pipeline:
 * - [minimalFolderRoots]: parent + child both selected keeps the parent only,
 *   so child files upload once.
 * - [countFolderSelection]: truthful files/bytes/folders preview over the
 *   deduped roots, cancellable, with progress callbacks; zero-byte files are
 *   counted separately because the uploader skips them (existing behaviour).
 * - [planImportSources]: dedupes expanded sources and renames same-named top
 *   folders coming from different parents inside one batch ("Alpha",
 *   "Alpha (2)") so two different folders never merge silently.
 */

data class FolderSelectionCount(
    val folders: Int = 0,
    val files: Int = 0,
    val bytes: Long = 0L,
    val emptyFiles: Int = 0,
    val unreadable: Int = 0
)

fun minimalFolderRoots(paths: List<String>): List<String> {
    val normalized = paths
        .map { it.trimEnd('/') }
        .filter { it.isNotEmpty() }
        .distinct()
        .sortedBy { it.length }
    val kept = mutableListOf<String>()
    for (path in normalized) {
        if (kept.none { parent -> path == parent || path.startsWith("$parent/") }) {
            kept += path
        }
    }
    // Keep the caller's order for display stability.
    val order = paths.map { it.trimEnd('/') }
    return kept.sortedBy { order.indexOf(it) }
}

fun countFolderSelection(
    paths: List<String>,
    isCancelled: () -> Boolean,
    onProgress: (FolderSelectionCount) -> Unit
): FolderSelectionCount? {
    var count = FolderSelectionCount()
    var sinceProgress = 0
    val visitedDirs = HashSet<String>()
    val stack = ArrayDeque<File>()
    for (root in minimalFolderRoots(paths)) {
        val dir = File(root)
        if (dir.isDirectory) stack.addLast(dir) else count = count.copy(unreadable = count.unreadable + 1)
    }
    while (stack.isNotEmpty()) {
        if (isCancelled()) return null
        val dir = stack.removeLast()
        val canonical = runCatching { dir.canonicalPath }.getOrNull() ?: dir.absolutePath
        if (!visitedDirs.add(canonical)) continue
        count = count.copy(folders = count.folders + 1)
        val children = runCatching { dir.listFiles() }.getOrNull()
        if (children == null) {
            count = count.copy(unreadable = count.unreadable + 1)
            continue
        }
        for (child in children) {
            if (isCancelled()) return null
            when {
                child.isDirectory -> stack.addLast(child)
                child.isFile -> {
                    val size = child.length()
                    count = if (size > 0L) {
                        count.copy(files = count.files + 1, bytes = count.bytes + size)
                    } else {
                        count.copy(emptyFiles = count.emptyFiles + 1)
                    }
                    if (++sinceProgress >= 200) {
                        sinceProgress = 0
                        onProgress(count)
                    }
                }
            }
        }
    }
    onProgress(count)
    return count
}

fun planImportSources(sources: List<ImportSource>): List<ImportSource> {
    if (sources.isEmpty()) return sources
    // Assign a unique top-folder name per picked root, in first-seen order.
    val topByRoot = LinkedHashMap<String, String>()
    val takenTops = HashSet<String>()
    for (source in sources) {
        val top = source.relativeFolder.substringBefore('/')
        if (top.isEmpty()) continue
        val rootKey = source.rootReference.ifEmpty { top }
        if (rootKey in topByRoot) continue
        var candidate = top
        var suffix = 2
        while (candidate.lowercase() in takenTops) {
            candidate = "$top (${suffix++})"
        }
        takenTops += candidate.lowercase()
        topByRoot[rootKey] = candidate
    }
    val renamed = sources.map { source ->
        val top = source.relativeFolder.substringBefore('/')
        if (top.isEmpty()) return@map source
        val replacement = topByRoot[source.rootReference.ifEmpty { top }] ?: top
        if (replacement == top) source
        else source.copy(
            relativeFolder = replacement + source.relativeFolder.removePrefix(top)
        )
    }
    val seenFiles = HashSet<String>()
    val seenFolders = HashSet<String>()
    return renamed.filter { source ->
        if (source.folderOnly) {
            seenFolders.add(source.relativeFolder.lowercase())
        } else {
            seenFiles.add(source.reference)
        }
    }
}

/**
 * vc276 (Note 75): import/enqueue order for first bytes. The
 * importer copies sequentially into managed storage, so picker
 * order alone could park every small file behind one large
 * copy for many seconds. Folder rows go first (cheap), then
 * known-size files smallest-first so the first picked bytes
 * reach Telegram quickly while larger copies continue.
 * Unknown-size sources (sizeBytes 0 from a provider with no
 * size column) go last: treating unknown as zero would let a
 * possibly-huge file jump the queue and recreate the delay.
 * Stable for equal sizes, so same-size picks keep picker order.
 */
fun orderImportSourcesForFirstBytes(
    sources: List<ImportSource>
): List<ImportSource> = sources.sortedWith(
    compareBy<ImportSource> {
        when {
            it.folderOnly -> -1L
            it.sizeBytes > 0L -> it.sizeBytes
            else -> Long.MAX_VALUE
        }
    }
)

enum class WorkingCopyDecision { READY, WAIT, NO_SPACE }

/**
 * vc254 guardian fix: pacing caps only the growth of managed working copies
 * above the baseline present when the batch started. Retained copies
 * (offline pins, old/downloaded copies, paused/failed) are in the baseline
 * and can never stall an import. A no-progress escape bounds the wait: if
 * waiting copies have not shrunk for [noProgressLimitMs], proceed when the
 * copy fits, else skip truthfully — the loop can never wait forever.
 */
fun workingCopyDecision(
    copiesBytes: Long,
    baselineBytes: Long,
    sourceSize: Long,
    usableBytes: Long,
    capBytes: Long,
    reserveBytes: Long,
    minReserveBytes: Long,
    noProgressMs: Long,
    noProgressLimitMs: Long
): WorkingCopyDecision {
    val growth = maxOf(0L, copiesBytes - baselineBytes)
    val fits = usableBytes >= sourceSize + minReserveBytes
    // vc259: pacing exists for a nearly-full phone, not as a queue gate.
    // When usable space covers this copy plus the reserve, importing
    // now cannot endanger storage — the next file is rechecked against
    // the then-current usable space, so a batch whose files fit fills
    // the configured upload slots instead of serialising behind
    // cleanup (Pranto, 2026-12-24: 337 MB .obb, then every file waited
    // despite max 6 slots). The cap still paces when usable space is
    // tight: growth over cap waits for finished copies to clear.
    // Growth alone never gates: usable space after this copy still
    // holds the reserve, and the next file rechecks. capBytes remains
    // the pacing threshold only in the tight-space branch below.
    if (usableBytes >= sourceSize + reserveBytes) {
        return WorkingCopyDecision.READY
    }
    // vc273: a small file that fits with the minimum reserve
    // never waits behind a big file's working copy. Pacing
    // exists to stop gigabytes of copies piling ahead of the
    // queue on a nearly full phone; a few megabytes cannot do
    // that, and making it wait starved small files behind one
    // large upload despite free slots (vc272 finding 17). The
    // next file is rechecked against the then-current space.
    if (fits && sourceSize <= SMALL_SOURCE_BYTES) {
        return WorkingCopyDecision.READY
    }
    if (growth == 0L || (growth <= capBytes && fits)) {
        return if (fits) WorkingCopyDecision.READY else WorkingCopyDecision.NO_SPACE
    }
    if (noProgressMs >= noProgressLimitMs) {
        return if (fits) WorkingCopyDecision.READY else WorkingCopyDecision.NO_SPACE
    }
    return WorkingCopyDecision.WAIT
}

/** vc273: at or below this size a working copy never paces. */
const val SMALL_SOURCE_BYTES: Long = 32L * 1024 * 1024
