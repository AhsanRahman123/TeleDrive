package com.drdisagree.teledrive.data.repository

import com.drdisagree.teledrive.core.files.allocatedBytes
import com.drdisagree.teledrive.core.files.fileIdentityKey
import java.io.File

/**
 * vc191 Note 18: the NON-cache remainder that makes Free up space reconcile
 * with Android App info.
 *
 * The [CacheSnapshot] deliberately measures only the cache piles (its doc
 * says why: `tdlib/db`, `teledrive.db`, keys and settings are never cache).
 * But Android Settings → Apps → Pranto Drive → "Storage & cache" counts
 * EVERYTHING: the installed app itself plus all of the app's private data.
 * On his vc190 phone the piles added up to ≈3.9 GB while App info said
 * 4.75 GB — the ≈0.85 GB gap is exactly this remainder, and before this
 * slice it appeared nowhere on the page, so the page's headline claim
 * ("Everything Pranto Drive keeps locally in its cache") could never
 * reconcile with App info.
 *
 * This measurer walks the rest of the app's own data ONCE, with the same
 * ruler ([allocatedBytes]) and the same dedupe rules as the snapshot
 * (canonical path counted once, one inode counted once), and EXCLUDES
 * every path the snapshot already measured — so, by construction:
 *
 *   snapshot.totalBytes + remainder.totalBytes == everything measured
 *   under the app's data roots + the installed app files, each file once.
 *
 * The remainder is INFORMATION ONLY. Nothing here deletes anything, and
 * the UI must never offer a Clear action for it: the app databases and
 * the Telegram (TDLib) database are the account itself, not cache.
 */
data class StorageRemainder(
    /** Installed app files (APK + splits) measured on disk; 0 where unobtainable (desktop). */
    val appItselfBytes: Long = 0L,
    /** Everything else under the app's data roots that the cache snapshot did not measure. */
    val appDataBytes: Long = 0L,
    /** Files counted in [appDataBytes]; the app-itself files are not included in this count. */
    val appDataEntries: Int = 0,
    /** Folder (directory) entries counted in [appDataBytes] (vc202, note 5). */
    val appDataDirectories: Int = 0
) {
    val totalBytes: Long get() = appItselfBytes + appDataBytes
}

/** Cache piles + remainder: the page total that is compared with Android App info. */
data class StorageReconciliation(
    val cacheBytes: Long,
    val remainder: StorageRemainder
) {
    val totalOnPhoneBytes: Long get() = cacheBytes + remainder.totalBytes
}

fun reconcileStorage(snapshot: CacheSnapshot, remainder: StorageRemainder): StorageReconciliation =
    StorageReconciliation(cacheBytes = snapshot.totalBytes, remainder = remainder)

/**
 * Measures the remainder.
 *
 * @param remainderRoots roots walked for app data: every app-owned root
 *   Android App info attributes to the app — the internal `dataDir` (which
 *   already covers files/, cache/, databases/, shared_prefs/ and
 *   code_cache/), the app-specific external cache dirs, the app-specific
 *   external FILES dirs (`Android/data/<pkg>/files`) and the external media
 *   dirs (`Android/media/<pkg>`). vc200: the external files/media dirs were
 *   missing from this list until now, which is the proven part of the
 *   vc194 shortfall vs App info. A file under two roots is counted once.
 *   One Android-counted bucket stays unreachable from inside the app: the
 *   compiled-code artefacts (oat/odex/vdex) the runtime generates next to
 *   the installed APK under `/data/app` — [appCodeFiles] resolves only to
 *   `applicationInfo.sourceDir` + split source dirs, and stock Android
 *   gives the app no read access to that parent directory, so those bytes
 *   are honestly absent here rather than estimated.
 * @param appCodeFiles installed app files (APK + splits), measured
 *   separately because they do not live under the data roots.
 * @param alreadyMeasuredPaths canonical paths the [CacheSnapshot] already
 *   counted (its `files.map { it.path }`); they are skipped here so no
 *   file is ever counted in both the piles and the remainder.
 * @param measure the one ruler; tests inject an independent measure, as
 *   with [buildCacheSnapshot].
 * @param directoryMeasure ruler for folder (directory) entries. vc202
 *   (report 79, note 5): Android's App-info accounting includes the
 *   blocks a folder itself occupies, but both walks here used to filter
 *   to regular files only, so every folder inside and around the TDLib
 *   tree was counted nowhere — a miss that grows with the Downloaded &
 *   streamed pile's folder tree. Production passes [allocatedBytes];
 *   the default keeps the pure seam file-only for older checks.
 */
fun measureStorageRemainder(
    remainderRoots: List<File>,
    appCodeFiles: List<File>,
    alreadyMeasuredPaths: Set<String>,
    measure: (File) -> Long = ::allocatedBytes,
    directoryMeasure: (File) -> Long = { 0L }
): StorageRemainder {
    fun canonical(file: File): String =
        runCatching { file.canonicalPath }.getOrElse { file.absolutePath }

    val seenPaths = mutableSetOf<String>()
    val countedIdentities = mutableSetOf<String>()

    // Returns the measured size when this call is the one that counts the
    // file, or null when the file must contribute nothing (already counted
    // by the snapshot, a duplicate path, or a second hardlinked name).
    fun countOnce(file: File): Long? {
        val path = canonical(file)
        if (path in alreadyMeasuredPaths) return null
        if (!seenPaths.add(path)) return null
        val identity = fileIdentityKey(file)
        if (identity != null && !countedIdentities.add(identity)) return null
        return measure(file)
    }

    var appDataBytes = 0L
    var appDataEntries = 0
    var appDataDirectories = 0
    val seenDirectories = mutableSetOf<String>()
    fun countDirectory(dir: File) {
        if (!seenDirectories.add(canonical(dir))) return
        val bytes = runCatching { directoryMeasure(dir) }.getOrDefault(0L).coerceAtLeast(0L)
        if (bytes > 0L) {
            appDataBytes += bytes
            appDataDirectories++
        }
    }
    for (root in remainderRoots) {
        if (!root.exists()) continue
        if (root.isFile) {
            countOnce(root)?.let { appDataBytes += it; appDataEntries++ }
            continue
        }
        root.walkTopDown()
            .forEach { node ->
                when {
                    node.isDirectory -> countDirectory(node)
                    node.isFile -> countOnce(node)?.let { appDataBytes += it; appDataEntries++ }
                }
            }
    }

    var appItselfBytes = 0L
    for (codeFile in appCodeFiles) {
        if (!codeFile.isFile) continue
        countOnce(codeFile)?.let { appItselfBytes += it }
    }

    return StorageRemainder(
        appItselfBytes = appItselfBytes,
        appDataBytes = appDataBytes,
        appDataEntries = appDataEntries,
        appDataDirectories = appDataDirectories
    )
}
