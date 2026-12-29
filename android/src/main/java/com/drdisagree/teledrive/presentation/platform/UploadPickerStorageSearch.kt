package com.drdisagree.teledrive.presentation.platform

import java.io.File

/**
 * vc209 Note 1 (universal format search): host-testable recursive walk used by the
 * upload picker when a type filter is active at a storage root.
 *
 * Pure `java.io.File` code — no Android / Compose types — so the walk+match core is
 * unit-tested on the host with temp-directory trees.
 *
 * Contract:
 * - [matches] is the caller's existing type classification (the dialog passes its
 *   own `matchesUploadPickerFilter` predicate); this file invents no second one.
 * - Hidden semantics mirror the picker's folder load: when [showHiddenFiles] is
 *   false, any entry whose name starts with "." or that reports `isHidden` is
 *   skipped, and hidden directories are not descended into.
 * - Results are delivered to [onBatch] in batches (never one call per file), so a
 *   huge tree produces incremental state updates, not a state write per file.
 * - [isCancelled] is polled regularly; when it reports true the walk stops
 *   promptly and returns without delivering a further batch.
 * - Directory symlink loops cannot recurse forever: each directory's canonical
 *   path is visited at most once. Unreadable directories (listFiles() == null or
 *   throwing) are skipped silently.
 */
data class UploadPickerSearchHit(
    val file: File,
    /** Absolute path of the folder containing [file] — the location context that
     *  lets two same-named matches in different folders be told apart. */
    val parentPath: String
)

const val UPLOAD_PICKER_SEARCH_BATCH_SIZE = 48

fun searchUploadPickerStorage(
    root: File,
    showHiddenFiles: Boolean,
    matches: (File) -> Boolean,
    isCancelled: () -> Boolean,
    onBatch: (List<UploadPickerSearchHit>) -> Unit
) {
    if (!root.isDirectory) return
    val visitedCanonicalDirs = mutableSetOf<String>()
    val pending = ArrayDeque<File>()
    pending.addLast(root)
    val batch = mutableListOf<UploadPickerSearchHit>()

    fun flush() {
        if (batch.isNotEmpty()) {
            onBatch(batch.toList())
            batch.clear()
        }
    }

    while (pending.isNotEmpty()) {
        if (isCancelled()) return
        val dir = pending.removeLast()
        val canonical = runCatching { dir.canonicalPath }.getOrNull() ?: dir.absolutePath
        if (!visitedCanonicalDirs.add(canonical)) continue
        val children = runCatching { dir.listFiles() }.getOrNull() ?: continue
        for (child in children) {
            if (isCancelled()) return
            if (!showHiddenFiles && isUploadPickerHidden(child)) continue
            val isDir = runCatching { child.isDirectory }.getOrDefault(false)
            if (isDir) {
                // A directory can itself be a match (e.g. the Folders filter) and
                // must still be descended into either way.
                if (matches(child)) {
                    batch += UploadPickerSearchHit(child, child.parentFile?.absolutePath ?: "")
                    if (batch.size >= UPLOAD_PICKER_SEARCH_BATCH_SIZE) flush()
                }
                pending.addLast(child)
            } else if (matches(child)) {
                batch += UploadPickerSearchHit(child, child.parentFile?.absolutePath ?: "")
                if (batch.size >= UPLOAD_PICKER_SEARCH_BATCH_SIZE) flush()
            }
        }
    }
    if (!isCancelled()) flush()
}

/**
 * System folders that carry no dot/dollar prefix, so the name
 * test below missed them and they showed with Show hidden off
 * (vc272 extra 6: seprivate beside $recycle_bin$, $Trash$,
 * .AD, .trash-storage). Lowercase; matched case-insensitively.
 */
private val SYSTEM_FOLDER_NAMES = setOf(
    "seprivate",
    "system volume information",
    "recycler",
    "lost+found",
    // vc277 (Notes 25/81): the Android system folder and LOST.DIR led
    // the picker root with Show hidden off.
    "android",
    "lost.dir",
    "\$recycle.bin",
    "\$recycle_bin\$",
    "\$trash\$"
)

/** The picker's existing hidden test, shared so search and browsing agree. */
fun isUploadPickerHidden(file: File): Boolean =
    file.name.startsWith(".") || file.name.startsWith("$") ||
        file.name.lowercase() in SYSTEM_FOLDER_NAMES ||
        runCatching { file.isHidden }.getOrDefault(false)
