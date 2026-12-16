package com.drdisagree.teledrive.data.repository

/**
 * vc242 minimal-footprint maintenance (Pranto, 2026-12-17: everything
 * online, cache/offline he deletes himself, App info should show the
 * minimum). Every cache pile is bounded: a size cap and/or a TTL,
 * enforced in the background by the daily CacheCleanupWorker through
 * [CacheRepositoryImpl.enforceLimit]. Caps are generous for a session —
 * a 1,892-image folder's thumbnails fit, a week of previews/streams
 * fits — but nothing grows forever any more:
 *
 *  - preview/stream indexed copies: TTL 7 days + the user's cache limit
 *  - temp indexed copies: TTL 1 day (working dirs stay transfer-guarded)
 *  - Downloaded & streamed (TDLib files): user's cache limit via
 *    TDLib OptimizeStorage (size bound only; no TTL option is guessed)
 *  - library thumbnails: 192 MB LRU cap
 *  - in-zip thumbnails: 64 MB LRU cap (by file time)
 *  - other cache (upload/local-archive thumbs, settings-backup staging,
 *    Coil image cache, external cache): 32 MB LRU cap + 7-day TTL
 *  - code cache: cleared in the background past 64 MB (Android recreates)
 *
 * Entries used in the last hour are never evicted, so maintenance can
 * never pull a file from under a live stream/browse session.
 */

const val PREVIEW_STREAM_TTL_MS: Long = 7L * 24 * 3600 * 1000
const val TEMP_TTL_MS: Long = 24L * 3600 * 1000
const val OTHER_CACHE_TTL_MS: Long = 7L * 24 * 3600 * 1000
const val THUMBNAIL_CACHE_CAP_BYTES: Long = 192L * 1024 * 1024
const val ARCHIVE_THUMBNAIL_CACHE_CAP_BYTES: Long = 64L * 1024 * 1024
const val OTHER_CACHE_CAP_BYTES: Long = 32L * 1024 * 1024
const val CODE_CACHE_CLEAR_THRESHOLD_BYTES: Long = 64L * 1024 * 1024
const val RECENT_USE_PROTECT_MS: Long = 3600_000L

/** One maintainable cache entry; callers supply LRU-first order. */
data class MaintenanceEntry(
    val path: String,
    val sizeBytes: Long,
    val lastAccessAt: Long
)

fun isRecentlyUsed(lastAccessAt: Long, nowMs: Long): Boolean =
    lastAccessAt > nowMs - RECENT_USE_PROTECT_MS

/** Paths whose last use is older than [ttlMs] (strictly), LRU order kept. */
fun planTtlExpiry(
    entries: List<MaintenanceEntry>,
    nowMs: Long,
    ttlMs: Long
): List<String> = entries
    .filter { it.lastAccessAt < nowMs - ttlMs }
    .map { it.path }

/**
 * LRU-first victims until [totalBytes] fits [capBytes]. Protected paths
 * (recently used) are skipped even when they are the oldest.
 */
fun planCapEviction(
    entriesLruFirst: List<MaintenanceEntry>,
    totalBytes: Long,
    capBytes: Long,
    protectedPaths: Set<String> = emptySet()
): List<String> {
    if (totalBytes <= capBytes) return emptyList()
    var remaining = totalBytes
    val victims = mutableListOf<String>()
    for (entry in entriesLruFirst) {
        if (remaining <= capBytes) break
        if (entry.path in protectedPaths) continue
        victims += entry.path
        remaining -= entry.sizeBytes
    }
    return victims
}

/**
 * Whether the Drive index holds enough free pages that VACUUM is worth
 * its brief lock: at least ~1 MB of free pages and a tenth of the file.
 * Manual compaction from the breakdown row runs regardless (the WAL
 * checkpoint alone can free space); this is the honest "worth it" test.
 */
fun shouldCompactIndex(freePages: Long, pageCount: Long): Boolean =
    pageCount > 0 && freePages >= 256 && freePages * 10 >= pageCount
