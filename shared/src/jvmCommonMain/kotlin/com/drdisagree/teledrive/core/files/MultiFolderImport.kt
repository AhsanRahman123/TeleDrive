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
 * vc254 guardian fix: Keep-both renames must avoid the batch's own top names
 * too, not just existing drive folders — drive Alpha + batch Alpha/Alpha (2)
 * renames the clashing Alpha to Alpha (3), never merging into Alpha (2).
 */
fun planKeepBothRenames(
    clashes: List<String>,
    existingNames: List<String>,
    batchTopNames: List<String>
): Map<String, String> {
    val taken = (existingNames + batchTopNames).mapTo(mutableSetOf()) { it.lowercase() }
    return clashes.associateWith { name ->
        generateSequence(2) { it + 1 }
            .map { "$name ($it)" }
            .first { it.lowercase() !in taken }
            .also { taken += it.lowercase() }
    }
}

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
    if (growth <= capBytes && usableBytes >= sourceSize + reserveBytes) {
        return WorkingCopyDecision.READY
    }
    if (growth == 0L) {
        return if (fits) WorkingCopyDecision.READY else WorkingCopyDecision.NO_SPACE
    }
    if (noProgressMs >= noProgressLimitMs) {
        return if (fits) WorkingCopyDecision.READY else WorkingCopyDecision.NO_SPACE
    }
    return WorkingCopyDecision.WAIT
}
