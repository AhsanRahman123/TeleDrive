package com.drdisagree.teledrive.data.repository

import com.drdisagree.teledrive.core.files.allocatedBytes
import com.drdisagree.teledrive.domain.repository.AppDataBreakdownRow
import com.drdisagree.teledrive.domain.repository.AppDataKind
import com.drdisagree.teledrive.core.files.fileIdentityKey
import java.io.File
import java.io.IOException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes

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
    val appDataDirectories: Int = 0,
    /**
     * vc242: [appDataBytes] bucketed by what it is, in the same walk.
     * Σ row bytes == [appDataBytes] and Σ row entries == [appDataEntries]
     * by construction (directory-entry bytes land in their folder's row).
     */
    val breakdown: List<AppDataBreakdownRow> = emptyList(),
    /**
     * vc263: unreadable nodes skipped by the remainder walk. The
     * old walk swallowed them with no count and no partial flag —
     * a silent-undercount channel. Summary partial covers BOTH
     * walks now.
     */
    val skippedNodes: Int = 0,
    /** vc263: per-root bytes/entries/skips, for the gap log line. */
    val rootStats: List<CacheRootStat> = emptyList()
) {
    val totalBytes: Long get() = appItselfBytes + appDataBytes
    val partial: Boolean get() = skippedNodes > 0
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
 * Roots the breakdown classifier needs to name what a remainder file is.
 *
 * vc243: every root is canonicalised ONCE here, at construction, into a
 * string prefix. Classification is then a pure string-prefix test on the
 * already-canonical path [measureStorageRemainder] computed for dedupe —
 * zero `canonicalPath` (realpath) calls per file. vc242 re-canonicalised
 * the file and every root on every call (~12 realpath chains × 5,588
 * files on his phone), which is why the Free up space summary effectively
 * never landed and the page sat on its initial 0 B.
 */
data class AppDataRoots(
    val dataDir: File,
    val filesDir: File,
    val cacheDir: File,
    val codeCacheDir: File?,
    val externalCacheDirs: List<File>,
    val externalFilesDirs: List<File>,
    val externalMediaDirs: List<File>
) {
    // Everything TDLib keeps except its files pile (snapshot-measured
    // and already excluded): db, binlog, session state. Never deleted.
    internal val telegramDatabasePrefix: String =
        canonicalPrefix(File(filesDir, "tdlib"))
    internal val driveIndexPrefix: String =
        canonicalPrefix(File(dataDir, "databases"))
    internal val localCopiesPrefix: String =
        canonicalPrefix(File(filesDir, "local-copies"))
    internal val importsNotesPrefixes: List<String> = listOf(
        canonicalPrefix(File(filesDir, "imports")),
        canonicalPrefix(File(filesDir, "notes"))
    )
    internal val codeCachePrefixes: List<String> = listOfNotNull(
        codeCacheDir?.let { canonicalPrefix(it) },
        canonicalPrefix(File(dataDir, "code_cache"))
    )
    internal val otherCachePrefixes: List<String> =
        listOf(canonicalPrefix(cacheDir)) +
            externalCacheDirs.map { canonicalPrefix(it) }
    internal val externalAppFilesPrefixes: List<String> =
        externalFilesDirs.map { canonicalPrefix(it) } +
            externalMediaDirs.map { canonicalPrefix(it) }
    internal val tdlibFilesPrefix: String =
        canonicalPrefix(File(File(filesDir, "tdlib"), "files"))
    // vc263: measured-pile directories. Their own directory-entry
    // bytes are NOT other-cache clearable scope (Clear other cache
    // never deletes the previews/thumbnails/working dirs), so they
    // must not land in the OTHER_CACHE row — measured = clearable.
    internal val pileDirPrefixes: List<String> = listOf(
        "previews", "thumbnails", "archive-thumbs",
        "staging", "parts", "assembly"
    ).map { canonicalPrefix(File(cacheDir, it)) }
    internal val cacheRootPath: String = cacheDir.canonicalOrAbsolute()
    internal val settingsKeysPrefixes: List<String> = listOf(
        canonicalPrefix(File(dataDir, "shared_prefs")),
        canonicalPrefix(File(filesDir, "datastore")),
        canonicalPrefix(File(filesDir, "keys")),
        canonicalPrefix(File(filesDir, "duplicate-manager"))
    )
}

private fun File.canonicalOrAbsolute(): String =
    runCatching { canonicalPath }.getOrElse { absolutePath }

/** Canonical root path as a prefix that always ends with the separator. */
private fun canonicalPrefix(root: File): String {
    val path = root.canonicalOrAbsolute()
    return if (path.endsWith(File.separator)) path else path + File.separator
}

/** [path] is the prefix's root itself or lives under it. Pure string test. */
private fun isUnderPrefix(path: String, prefix: String): Boolean =
    path.startsWith(prefix) || path + File.separator == prefix

/**
 * vc242/vc243: name one remainder file by its ALREADY-CANONICAL path.
 * Order matters: the Telegram database and the Drive index are protected
 * account data, local copies/imports are managed user copies, forgotten
 * cache piles and code cache are the clearable rows, settings/keys are
 * protected, anything else is Other — never silently lumped into a
 * guess-label again. No filesystem call happens here.
 */
fun appDataKindForPath(canonicalPath: String, roots: AppDataRoots): AppDataKind =
    when {
        isUnderPrefix(canonicalPath, roots.telegramDatabasePrefix) ->
            AppDataKind.TELEGRAM_DATABASE
        isUnderPrefix(canonicalPath, roots.driveIndexPrefix) ->
            AppDataKind.DRIVE_INDEX
        isUnderPrefix(canonicalPath, roots.localCopiesPrefix) ->
            AppDataKind.LOCAL_COPIES
        roots.importsNotesPrefixes.any { isUnderPrefix(canonicalPath, it) } ->
            AppDataKind.IMPORTS_NOTES
        roots.codeCachePrefixes.any { isUnderPrefix(canonicalPath, it) } ->
            AppDataKind.CODE_CACHE
        roots.otherCachePrefixes.any { isUnderPrefix(canonicalPath, it) } ->
            AppDataKind.OTHER_CACHE
        roots.externalAppFilesPrefixes.any { isUnderPrefix(canonicalPath, it) } ->
            AppDataKind.EXTERNAL_APP_FILES
        roots.settingsKeysPrefixes.any { isUnderPrefix(canonicalPath, it) } ->
            AppDataKind.SETTINGS_KEYS
        else -> AppDataKind.OTHER
    }

/** Convenience for callers holding a [File]: canonicalises that file once. */
fun appDataKindFor(file: File, roots: AppDataRoots): AppDataKind =
    appDataKindForPath(file.canonicalOrAbsolute(), roots)

/**
 * vc263: classify a DIRECTORY entry's own bytes. Directory bytes
 * under tdlib/files are Telegram folder structure (protected, named
 * in the Telegram database row wording), never other-cache; pile
 * directory bytes and the cache root itself are Other, because no
 * Clear button removes them and the OTHER_CACHE row must equal its
 * clearable scope.
 */
fun appDataKindForDirectory(canonicalPath: String, roots: AppDataRoots): AppDataKind =
    when {
        isUnderPrefix(canonicalPath, roots.tdlibFilesPrefix) ->
            AppDataKind.TELEGRAM_DATABASE
        roots.pileDirPrefixes.any { isUnderPrefix(canonicalPath, it) } ->
            AppDataKind.OTHER
        canonicalPath == roots.cacheRootPath -> AppDataKind.OTHER
        else -> appDataKindForPath(canonicalPath, roots)
    }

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
    directoryMeasure: (File) -> Long = { 0L },
    // vc243: classify receives the canonical path countOnce already
    // computed — a pure string test, never another canonicalPath call.
    classify: (canonicalPath: String) -> AppDataKind = { AppDataKind.OTHER },
    /**
     * vc263: inode identities the snapshot already counted. Seeding
     * the identity set with them stops a hardlink's second name
     * under a remainder root being counted again.
     */
    alreadyMeasuredIdentities: Set<String> = emptySet(),
    /** vc263: directory-entry classifier; defaults to [classify]. */
    classifyDirectory: (canonicalPath: String) -> AppDataKind = classify
): StorageRemainder {
    fun canonical(file: File): String =
        runCatching { file.canonicalPath }.getOrElse { file.absolutePath }

    val seenPaths = mutableSetOf<String>()
    val countedIdentities = alreadyMeasuredIdentities.toMutableSet()

    // Returns (measured size, canonical path) when this call is the one
    // that counts the file, or null when the file must contribute
    // nothing (already counted by the snapshot, a duplicate path, or a
    // second hardlinked name). The path rides along so classification
    // never re-canonicalises.
    fun countOnce(file: File): Pair<Long, String>? {
        val path = canonical(file)
        if (path in alreadyMeasuredPaths) return null
        if (!seenPaths.add(path)) return null
        val identity = fileIdentityKey(file)
        if (identity != null && !countedIdentities.add(identity)) return null
        return measure(file) to path
    }

    var appDataBytes = 0L
    var appDataEntries = 0
    var appDataDirectories = 0
    val breakdownBytes = mutableMapOf<AppDataKind, Long>()
    val breakdownEntries = mutableMapOf<AppDataKind, Int>()
    fun bucket(canonicalPath: String, bytes: Long, isEntry: Boolean) {
        val kind = if (isEntry) classify(canonicalPath)
            else classifyDirectory(canonicalPath)
        breakdownBytes[kind] = (breakdownBytes[kind] ?: 0L) + bytes
        if (isEntry) breakdownEntries[kind] = (breakdownEntries[kind] ?: 0) + 1
    }
    fun countFile(file: File) {
        countOnce(file)?.let { (bytes, path) ->
            appDataBytes += bytes
            appDataEntries++
            bucket(path, bytes, isEntry = true)
        }
    }
    val seenDirectories = mutableSetOf<String>()
    fun countDirectory(dir: File) {
        val path = canonical(dir)
        if (!seenDirectories.add(path)) return
        val bytes = runCatching { directoryMeasure(dir) }.getOrDefault(0L).coerceAtLeast(0L)
        if (bytes > 0L) {
            appDataBytes += bytes
            appDataDirectories++
            bucket(path, bytes, isEntry = false)
        }
    }
    var skippedNodes = 0
    val rootStats = mutableListOf<CacheRootStat>()
    for (root in remainderRoots) {
        val rootBytesBefore = appDataBytes
        val rootEntriesBefore = appDataEntries
        val rootSkippedBefore = skippedNodes
        if (!root.exists()) {
            rootStats += CacheRootStat(canonical(root), 0L, 0, 0)
            continue
        }
        if (root.isFile) {
            countFile(root)
            rootStats += CacheRootStat(
                canonical(root),
                appDataBytes - rootBytesBefore,
                appDataEntries - rootEntriesBefore,
                skippedNodes - rootSkippedBefore
            )
            continue
        }
        // vc243: walkFileTree with continue-on-fail, like the Explorer's
        // walk — one unreadable node is skipped, it never kills the
        // whole summary silently (vc242 walkTopDown had no onFail and
        // the UI had no catch). Attributes come from the walk itself,
        // so no extra isFile/isDirectory stat per node either.
        runCatching {
            Files.walkFileTree(
                root.toPath(),
                object : SimpleFileVisitor<Path>() {
                    override fun preVisitDirectory(
                        dir: Path,
                        attrs: BasicFileAttributes
                    ): FileVisitResult {
                        countDirectory(dir.toFile())
                        return FileVisitResult.CONTINUE
                    }

                    override fun visitFile(
                        file: Path,
                        attrs: BasicFileAttributes
                    ): FileVisitResult {
                        // A symlinked regular file counts as the file it
                        // points at (canonical dedupe still applies); a
                        // symlinked directory is not descended into, so
                        // a link cycle can never loop the walk.
                        if (attrs.isRegularFile ||
                            (attrs.isSymbolicLink && file.toFile().isFile)
                        ) {
                            countFile(file.toFile())
                        }
                        return FileVisitResult.CONTINUE
                    }

                    override fun visitFileFailed(
                        file: Path,
                        exc: IOException
                    ): FileVisitResult {
                        // vc263: counted, never swallowed — the
                        // summary partial flag covers this walk too.
                        skippedNodes++
                        return FileVisitResult.CONTINUE
                    }

                    override fun postVisitDirectory(
                        dir: Path,
                        exc: IOException?
                    ): FileVisitResult {
                        if (exc != null) skippedNodes++
                        return FileVisitResult.CONTINUE
                    }
                }
            )
        }.onFailure {
            // Whole-root failure is a skip too, never a silent zero.
            skippedNodes++
        }
        rootStats += CacheRootStat(
            canonical(root),
            appDataBytes - rootBytesBefore,
            appDataEntries - rootEntriesBefore,
            skippedNodes - rootSkippedBefore
        )
    }

    var appItselfBytes = 0L
    for (codeFile in appCodeFiles) {
        if (!codeFile.isFile) continue
        countOnce(codeFile)?.let { (bytes, _) -> appItselfBytes += bytes }
    }

    return StorageRemainder(
        appItselfBytes = appItselfBytes,
        appDataBytes = appDataBytes,
        appDataEntries = appDataEntries,
        appDataDirectories = appDataDirectories,
        breakdown = AppDataKind.entries
            .map { kind ->
                AppDataBreakdownRow(
                    kind = kind,
                    bytes = breakdownBytes[kind] ?: 0L,
                    entries = breakdownEntries[kind] ?: 0
                )
            }
            .filter { it.bytes > 0L || it.entries > 0 }
            .sortedByDescending { it.bytes },
        skippedNodes = skippedNodes,
        rootStats = rootStats
    )
}
