package com.drdisagree.teledrive.data.repository

import com.drdisagree.teledrive.core.files.allocatedBytes
import com.drdisagree.teledrive.core.files.fileIdentityKey
import com.drdisagree.teledrive.domain.repository.CacheFolderUsage
import java.io.File

/**
 * vc188 Note 5: ONE measured on-disk snapshot for every cache number.
 *
 * Before this, the Cache Manager headline added DB-recorded `sizeBytes` sums
 * (recorded at write time, never re-validated) to a live disk walk of
 * `tdlib/files` with no overlap exclusion, while the per-folder rows came from
 * a third, incompatible DB-only accounting — so a folder row could exceed the
 * total and the total could exceed the whole app's size in Android App info.
 *
 * The snapshot walks each measured root exactly once and classifies every
 * real file on disk into exactly one bucket by path. The DB is used only as
 * an *index* (which bucket a path belongs to, which folder a file belongs
 * to), never as the *measure*: a DB row whose file is gone contributes
 * 0 bytes and is counted as a stale index row instead.
 *
 * Invariants that hold by construction:
 *  - `totalBytes == Σ bucket bytes` (the total is the buckets' sum, nothing else)
 *  - every measured file is counted exactly once, at its measured ALLOCATED
 *    size (vc189 Note 13: `allocatedBytes`, `st_blocks × 512` on Android —
 *    sparse TDLib temp partials count only the blocks they really occupy,
 *    never their logical length; two hardlinked names of one inode also
 *    count once)
 *  - folder rows derive from the same snapshot, so `row ≤ total` for every row
 *
 * The measured roots are an explicit list. This code never walks `filesDir`
 * as a whole, so `tdlib/db`, `teledrive.db`, keys and settings are never
 * measured here — and nothing in this file deletes anything.
 */
enum class CacheBucket {
    THUMBNAIL,
    PREVIEW,
    STREAM,
    TEMP,
    UNTRACKED_WORKING,
    UNTRACKED_TDLIB;

    val isTracked: Boolean
        get() = this == THUMBNAIL || this == PREVIEW || this == STREAM || this == TEMP
}

/** One real file found on disk during the single inventory pass. */
data class MeasuredCacheFile(
    val path: String,
    val sizeBytes: Long,
    val lastModified: Long,
    val bucket: CacheBucket,
    val fileId: String?,
    val folderId: String?,
    /** vc244: false when the index row's file no longer exists in the drive index. */
    val fileKnown: Boolean = true,
    /** vc244: true for in-zip thumbnails (part of the THUMBNAIL bucket). */
    val archiveThumbnail: Boolean = false,
    /** vc263: logical length; [sizeBytes] stays the allocated ruler. */
    val logicalBytes: Long = 0L
)

/** vc244: one measured root's contribution, for the per-root measure log. */
data class CacheRootStat(
    val rootPath: String,
    val bytes: Long,
    val entries: Int,
    /** Nodes under this root that could not be read and were skipped. */
    val skippedNodes: Int
)

/** A DB index row: which bucket a path claims, and which file/folder it belongs to. */
data class IndexedCacheFile(
    val path: String,
    val bucket: CacheBucket,
    val fileId: String?,
    val folderId: String?,
    /** vc244: false when [fileId] has no row in the drive index (orphaned). */
    val fileKnown: Boolean = true
)

/** Folder-tree node for deriving folder rows from the snapshot. */
data class CacheFolderNode(
    val id: String,
    val name: String,
    val parentId: String?,
    val trashed: Boolean
)

class CacheSnapshot(
    val files: List<MeasuredCacheFile>,
    /** Index rows whose file was not found on disk; they contribute 0 bytes. */
    val staleIndexRows: Int,
    /**
     * vc191 Note 18: the part of the THUMBNAIL bucket that lives in the
     * in-zip (archive) thumbnail store, measured in the same walk. The
     * library store is the rest of the bucket ([libraryThumbnailBytes] /
     * [libraryThumbnailEntries]). Both thumbnail surfaces must report the
     * WHOLE bucket; this split exists only so the page can say in words
     * that in-zip thumbnails are included.
     */
    val archiveThumbnailBytes: Long = 0L,
    val archiveThumbnailEntries: Int = 0,
    /** vc244: thumbnail index rows whose file is gone (0 bytes everywhere). */
    val staleThumbnailFileIds: List<String> = emptyList(),
    /** vc244: per-root measured bytes/entries/skips, roots in walk order. */
    val rootStats: List<CacheRootStat> = emptyList(),
    /** vc244: when this snapshot was taken (epoch ms). */
    val measuredAt: Long = 0L,
    /**
     * vc244 fixer: ordering sequence captured when the snapshot
     * STARTED. measuredAt is stamped at the end, so a slow older
     * scan finishing after a newer one looked fresher and overwrote
     * its figures; publishers compare this instead (see
     * [SnapshotPublishGate]). 0 = unsequenced (tests/fixtures).
     */
    val sequence: Long = 0L,
    /**
     * vc263: inode identities counted here. The remainder walk seeds
     * its identity set with these, so a hardlink's second name under
     * a remainder root is not counted again (the old fresh set
     * double-counted and mislabelled it).
     */
    val countedIdentities: Set<String> = emptySet()
) {
    /** vc244: true when any root had unreadable nodes; figures are a floor. */
    val partial: Boolean get() = rootStats.any { it.skippedNodes > 0 }

    /**
     * vc244: library-thumbnail sub-rows measured from THIS snapshot's
     * files — never DB aggregates. A stale row (file gone) contributes
     * nothing, so unfiled + orphaned can never exceed the headline
     * thumbnail total (the DB sums could, and did).
     */
    val unfiledThumbnailBytes: Long
        get() = files.filter {
            it.bucket == CacheBucket.THUMBNAIL && !it.archiveThumbnail &&
                it.fileId != null && it.fileKnown && it.folderId == null
        }.sumOf { it.sizeBytes }
    val unfiledThumbnailEntries: Int
        get() = files.count {
            it.bucket == CacheBucket.THUMBNAIL && !it.archiveThumbnail &&
                it.fileId != null && it.fileKnown && it.folderId == null
        }
    val orphanedThumbnailBytes: Long
        get() = files.filter {
            it.bucket == CacheBucket.THUMBNAIL && !it.archiveThumbnail &&
                it.fileId != null && !it.fileKnown
        }.sumOf { it.sizeBytes }
    val orphanedThumbnailEntries: Int
        get() = files.count {
            it.bucket == CacheBucket.THUMBNAIL && !it.archiveThumbnail &&
                it.fileId != null && !it.fileKnown
        }

    val totalBytes: Long = files.sumOf { it.sizeBytes }

    fun bucketBytes(bucket: CacheBucket): Long =
        files.filter { it.bucket == bucket }.sumOf { it.sizeBytes }

    /**
     * vc189 Note 47: the ENTRY COUNT paired with [bucketBytes] for the same
     * bucket. This is a count over the very same [files] list the bytes are
     * summed from — the files the single walk/measure pass measured, after
     * the same canonical-path and hardlink-inode dedupe — so a pile's count
     * can never disagree with its size: a hardlinked second name contributes
     * neither bytes nor an entry, a sparse file contributes one entry
     * however large its holes are, and a stale DB index row (no file on
     * disk) contributes neither. There is no second traversal and no
     * DB-derived count anywhere: every bucket here is walk-measured, so
     * every count is a walk count of measured files.
     */
    fun bucketCount(bucket: CacheBucket): Int =
        files.count { it.bucket == bucket }

    val thumbnailBytes: Long get() = bucketBytes(CacheBucket.THUMBNAIL)
    val previewBytes: Long get() = bucketBytes(CacheBucket.PREVIEW)
    val streamBytes: Long get() = bucketBytes(CacheBucket.STREAM)
    val tempBytes: Long get() = bucketBytes(CacheBucket.TEMP)
    val untrackedWorkingBytes: Long get() = bucketBytes(CacheBucket.UNTRACKED_WORKING)
    val untrackedTdlibBytes: Long get() = bucketBytes(CacheBucket.UNTRACKED_TDLIB)
    val untrackedBytes: Long get() = untrackedWorkingBytes + untrackedTdlibBytes

    /**
     * vc263: the tdlib pile counting unfinished downloads at full
     * (logical) size, beside [untrackedTdlibBytes] allocated. The
     * row shows both; neither ruler hides the other.
     */
    val tdlibLogicalBytes: Long
        get() = files.filter { it.bucket == CacheBucket.UNTRACKED_TDLIB }
            .sumOf { it.logicalBytes }

    /** Distinct measured files in the tracked buckets (cache entries + thumbnails). */
    val entryCount: Int get() = files.count { it.bucket.isTracked }
    val thumbnailEntries: Int get() = bucketCount(CacheBucket.THUMBNAIL)
    /** Measured thumbnails in the library store only (bucket minus the in-zip store). */
    val libraryThumbnailBytes: Long get() = thumbnailBytes - archiveThumbnailBytes
    val libraryThumbnailEntries: Int get() = thumbnailEntries - archiveThumbnailEntries
    val previewEntries: Int get() = bucketCount(CacheBucket.PREVIEW)
    val streamEntries: Int get() = bucketCount(CacheBucket.STREAM)
    val tempEntries: Int get() = bucketCount(CacheBucket.TEMP)
    val untrackedWorkingEntries: Int get() = bucketCount(CacheBucket.UNTRACKED_WORKING)
    val untrackedTdlibEntries: Int get() = bucketCount(CacheBucket.UNTRACKED_TDLIB)
    /** Files behind the Free up space "Downloaded & streamed files" pile. */
    val untrackedEntries: Int get() = untrackedWorkingEntries + untrackedTdlibEntries

    /** Measured tracked bytes whose file has no folder (or an unknown one). */
    val unfiledTrackedBytes: Long
        get() = files.filter { it.bucket.isTracked && it.folderId == null }.sumOf { it.sizeBytes }

    /**
     * Folder rows derived from this same snapshot: a row's bytes are the sum of
     * measured sizes of tracked files whose folder is in that folder's subtree.
     * Untracked buckets belong to no folder row, so
     * `Σ top-level rows + unfiled tracked + untracked == totalBytes` whenever the
     * folder tree covers every filed tracked file exactly once.
     */
    fun folderUsage(
        folders: List<CacheFolderNode>,
        parentId: String?,
        sortOrder: String
    ): List<CacheFolderUsage> {
        val byId = folders.associateBy { it.id }
        val children = folders.groupBy { it.parentId }
        val directBytes = mutableMapOf<String, Pair<Long, Int>>()
        for (file in files) {
            if (!file.bucket.isTracked) continue
            val folderId = file.folderId ?: continue
            if (folderId !in byId) continue
            val previous = directBytes[folderId] ?: (0L to 0)
            directBytes[folderId] = (previous.first + file.sizeBytes) to (previous.second + 1)
        }

        fun subtreeTotals(rootId: String): Pair<Long, Int> {
            var bytes = 0L
            var count = 0
            val visited = mutableSetOf<String>()
            val stack = mutableListOf(rootId)
            while (stack.isNotEmpty()) {
                val current = stack.removeAt(stack.lastIndex)
                if (!visited.add(current)) continue // folder cycle guard: count once
                directBytes[current]?.let { (b, c) -> bytes += b; count += c }
                children[current].orEmpty().forEach { stack += it.id }
            }
            return bytes to count
        }

        val rows = folders
            .filter { it.parentId == parentId && !it.trashed }
            .map { folder ->
                val (bytes, count) = subtreeTotals(folder.id)
                CacheFolderUsage(
                    id = folder.id,
                    name = folder.name,
                    parentId = folder.parentId,
                    totalBytes = bytes,
                    entryCount = count
                )
            }
            .filter { it.totalBytes > 0L }
        return when (sortOrder) {
            "SMALLEST" -> rows.sortedWith(
                compareBy<CacheFolderUsage> { it.totalBytes }.thenBy { it.name.lowercase() }
            )
            else -> rows.sortedWith(
                compareByDescending<CacheFolderUsage> { it.totalBytes }
                    .thenBy { it.name.lowercase() }
            )
        }
    }
}

/**
 * Builds the snapshot: walks [previewDir], [thumbnailDir], each of
 * [workingDirs] and [tdlibFilesDir] exactly once (a path reached twice is
 * measured once), then classifies each file by precedence:
 *  1. a thumbnail index row for the path → THUMBNAIL
 *  2. a cache-entry index row for the path → that row's type
 *  3. under a working dir (staging / parts / assembly) → UNTRACKED_WORKING
 *  4. under `tdlib/files` → UNTRACKED_TDLIB
 *  5. otherwise by the root it was found under (thumbnails dir → THUMBNAIL,
 *     previews dir → PREVIEW)
 * Bucket bytes are always the measured on-disk ALLOCATED size, never the
 * DB value and never the file's logical length (vc189 Note 13).
 * vc189 (Note 34): [archiveThumbnailDir], when given, is measured as part
 * of the THUMBNAIL bucket — in-zip thumbnails belong to the one unified
 * thumbnail system, so their bytes are thumbnail bytes and Free up
 * space → Thumbnails is their clear route, not Temp's.
 */
fun buildCacheSnapshot(
    previewDir: File,
    thumbnailDir: File,
    workingDirs: List<File>,
    tdlibFilesDir: File,
    indexed: List<IndexedCacheFile>,
    archiveThumbnailDir: File? = null,
    // vc189 Note 13: the ruler. Production uses allocatedBytes (Android
    // Os.stat st_blocks x512); tests inject an independent allocated measure
    // because the desktop JVM cannot read st_blocks through the JDK.
    measure: (File) -> Long = ::allocatedBytes,
    /** Captured by the caller when the snapshot started; see [CacheSnapshot.sequence]. */
    sequence: Long = 0L
): CacheSnapshot {
    fun canonical(file: File): String =
        runCatching { file.canonicalPath }.getOrElse { file.absolutePath }

    fun canonical(path: String): String = canonical(File(path))

    // Thumbnail rows win over cache-entry rows for the same path (precedence 1 > 2).
    val indexedByPath = LinkedHashMap<String, IndexedCacheFile>()
    for (entry in indexed) {
        if (entry.bucket == CacheBucket.THUMBNAIL) {
            indexedByPath[canonical(entry.path)] = entry
        }
    }
    for (entry in indexed) {
        if (entry.bucket != CacheBucket.THUMBNAIL) {
            indexedByPath.putIfAbsent(canonical(entry.path), entry)
        }
    }

    val workingRoots = workingDirs.map { canonical(it) }
    val tdlibRoot = canonical(tdlibFilesDir)
    val thumbnailRoot = canonical(thumbnailDir)
    val archiveThumbnailRoot = archiveThumbnailDir?.let { canonical(it) }

    fun isUnder(path: String, root: String): Boolean =
        path == root || path.startsWith(root + File.separator)

    var archiveThumbBytes = 0L
    var archiveThumbEntries = 0
    val rootStats = mutableListOf<CacheRootStat>()
    val measured = LinkedHashMap<String, MeasuredCacheFile>()
    // Every path found on disk (including hardlink duplicates of an already
    // counted inode) is "present", so its index row is not stale — it is
    // simply not counted twice.
    val presentPaths = mutableSetOf<String>()
    val countedIdentities = mutableSetOf<String>()
    val roots = listOf(previewDir, thumbnailDir) + workingDirs + tdlibFilesDir +
        listOfNotNull(archiveThumbnailDir)
    for (root in roots) {
        if (!root.exists()) {
            rootStats += CacheRootStat(canonical(root), 0L, 0, 0)
            continue
        }
        // vc243: one unreadable node is skipped, never fatal to the
        // whole snapshot (same continue-on-fail rule as the Explorer).
        // vc244: skips are counted per root so a partial measure is
        // flagged and logged instead of reading as exact.
        var rootBytes = 0L
        var rootEntries = 0
        var rootSkipped = 0
        root.walkTopDown()
            .onFail { _, _ -> rootSkipped++ }
            .filter { it.isFile }
            .forEach { file ->
                val path = canonical(file)
                presentPaths += path
                if (path in measured) return@forEach // each real file exactly once
                // vc189 Note 13: a second hardlinked name of an inode that
                // was already counted contributes 0 additional bytes —
                // Android's block accounting counts the inode once too.
                val identity = fileIdentityKey(file)
                if (identity != null && !countedIdentities.add(identity)) return@forEach
                val indexEntry = indexedByPath[path]
                val bucket = when {
                    indexEntry != null -> indexEntry.bucket
                    archiveThumbnailRoot != null && isUnder(path, archiveThumbnailRoot) ->
                        CacheBucket.THUMBNAIL
                    workingRoots.any { isUnder(path, it) } -> CacheBucket.UNTRACKED_WORKING
                    isUnder(path, tdlibRoot) -> CacheBucket.UNTRACKED_TDLIB
                    isUnder(path, thumbnailRoot) -> CacheBucket.THUMBNAIL
                    else -> CacheBucket.PREVIEW
                }
                val sizeBytes = measure(file)
                val isArchiveThumb = bucket == CacheBucket.THUMBNAIL &&
                    archiveThumbnailRoot != null && isUnder(path, archiveThumbnailRoot)
                if (isArchiveThumb) {
                    archiveThumbBytes += sizeBytes
                    archiveThumbEntries++
                }
                rootBytes += sizeBytes
                rootEntries++
                measured[path] = MeasuredCacheFile(
                    path = path,
                    sizeBytes = sizeBytes,
                    lastModified = file.lastModified(),
                    bucket = bucket,
                    fileId = indexEntry?.fileId,
                    folderId = indexEntry?.folderId,
                    fileKnown = indexEntry?.fileKnown ?: true,
                    archiveThumbnail = isArchiveThumb,
                    logicalBytes = file.length()
                )
            }
        rootStats += CacheRootStat(canonical(root), rootBytes, rootEntries, rootSkipped)
    }

    val stale = indexedByPath.keys.count { it !in presentPaths }
    val staleThumbnailFileIds = indexedByPath.entries
        .filter { (path, entry) ->
            entry.bucket == CacheBucket.THUMBNAIL && path !in presentPaths
        }
        .mapNotNull { it.value.fileId }
    return CacheSnapshot(
        files = measured.values.toList(),
        staleIndexRows = stale,
        archiveThumbnailBytes = archiveThumbBytes,
        archiveThumbnailEntries = archiveThumbEntries,
        staleThumbnailFileIds = staleThumbnailFileIds,
        rootStats = rootStats,
        measuredAt = System.currentTimeMillis(),
        sequence = sequence,
        countedIdentities = countedIdentities.toSet()
    )
}

/**
 * vc244 fixer: latest-started-wins publishing for measured
 * snapshots. Concurrent scans (refreshStats, summary, enforcement)
 * finish out of order; without this a slow older scan overwrote a
 * newer scan's figures while carrying a fresher measuredAt.
 * [tryPublish] returns true (and records the sequence) only for a
 * snapshot that started after every snapshot already published.
 * Unsequenced snapshots (sequence 0, tests/fixtures) always publish
 * and never block a sequenced one.
 */
class SnapshotPublishGate {
    private var lastPublishedSequence = 0L

    @Synchronized
    fun tryPublish(sequence: Long): Boolean {
        if (sequence == 0L) return true
        if (sequence <= lastPublishedSequence) return false
        lastPublishedSequence = sequence
        return true
    }
}
