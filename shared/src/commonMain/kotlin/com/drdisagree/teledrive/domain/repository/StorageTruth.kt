package com.drdisagree.teledrive.domain.repository

/**
 * vc278 Notes 50/51: storage truth rules, pure so the fixture checks
 * plant Pranto's real scale (181 copies, Android 4.92 GB, 107 queued
 * thumbnails) and prove each class closed.
 *
 * The failures these close:
 *  - Select-all picked 170 of 181 copies; tapping again (expecting
 *    the other 11) dropped the selection to 0.
 *  - Android said 4.92 GB while the page headlined 4.0/4.6 GB, so no
 *    number on the page could be trusted against the phone.
 *  - "Cache cleared" was announced even when nothing (or 33.9 MB of
 *    4.8 GB) was freed and the totals never moved.
 *  - Upload copies sat at 3.9 GB forever: stranded listing was
 *    blocked by ANY unfinished transfer, and confirmed copies were
 *    only ever listed, never auto-cleared.
 *  - Thumbnail generation ran one job at a time ("107 waiting,
 *    1 generating") despite a 3-permit gate only on-demand tiles used.
 */

/**
 * Select-all that sticks. Tapping select-all selects every selectable
 * row; it only toggles OFF when every row is selectable AND selected.
 * When some rows cannot be selected (unverified copies), a second tap
 * keeps the selection instead of dropping it to zero, and rows that
 * become selectable later (hash check finishing) grow the selection.
 */
fun nextSelectAllSelection(
    selected: Set<String>,
    selectable: Set<String>,
    totalRows: Int
): Set<String> =
    if (totalRows > 0 && selectable.size == totalRows && selected == selectable) {
        emptySet()
    } else {
        selectable
    }

/** The one headline total, and the named system gap inside it. */
data class StorageHeadline(
    val totalBytes: Long,
    /** Android-counted bytes the app cannot see (compiled code etc.). */
    val systemGapBytes: Long,
    /** True when [totalBytes] IS Android's own figure. */
    val agreesWithAndroid: Boolean
)

/**
 * Note 50: one true number agreeing with Android. When the platform's
 * own accounting is readable it IS the headline; the app's measured
 * breakdown reconciles up to it with the gap named, never hidden.
 * Without platform stats (desktop) the measured total stands alone.
 */
fun storageHeadline(
    platform: PlatformStorageStats?,
    measuredTotalBytes: Long
): StorageHeadline =
    if (platform != null && platform.totalBytes > 0L) {
        StorageHeadline(
            totalBytes = platform.totalBytes,
            systemGapBytes = platform.totalBytes - measuredTotalBytes,
            agreesWithAndroid = true
        )
    } else {
        StorageHeadline(
            totalBytes = measuredTotalBytes,
            systemGapBytes = 0L,
            agreesWithAndroid = false
        )
    }

/**
 * Note 50: a clear reports exactly what it freed and what remains.
 * "Cache cleared" with 4.8 GB still sitting there is a fake clear;
 * the message must carry both numbers, and a zero-free clear must
 * say nothing was freed and why.
 */
fun honestClearMessage(
    label: String,
    freedBytes: Long,
    remainingBytes: Long,
    skippedReason: String?,
    formatBytes: (Long) -> String
): String = when {
    freedBytes <= 0L -> buildString {
        append("Nothing was freed from $label")
        if (remainingBytes > 0L) {
            append(" — ${formatBytes(remainingBytes)} is still there")
        }
        append(".")
        if (!skippedReason.isNullOrBlank()) append(" $skippedReason")
    }
    remainingBytes > 0L ->
        "$label: freed ${formatBytes(freedBytes)}. " +
            "${formatBytes(remainingBytes)} remains" +
            (skippedReason?.takeIf { it.isNotBlank() }?.let { " — $it" } ?: ".")
    else -> "$label cleared · freed ${formatBytes(freedBytes)}."
}

/**
 * Note 50: everything the user can clear from the storage page, in
 * one scope — cache piles, other/code cache, AND confirmed local
 * upload copies. A pile outside this figure is a pile that grows
 * forever while the page claims the total is clearable.
 */
fun clearableStorageBytes(
    pileBytes: Long,
    otherCacheBytes: Long,
    codeCacheBytes: Long,
    localCopyBytes: Long
): Long = pileBytes + otherCacheBytes + codeCacheBytes + localCopyBytes

/**
 * Note 51: parallel thumbnail workers. Generation is mostly waiting
 * on bounded remote fetches, so even a 2-core phone runs 4 at once;
 * capped at 8 so a big queue cannot flood Telegram or the decoder.
 * The old serial loop showed "107 waiting, 1 generating" forever.
 */
fun thumbnailWorkerCount(availableProcessors: Int): Int =
    availableProcessors.coerceIn(4, 8)


/**
 * vc280 Note 50 / upstream 1.8.0: cache limit and old-trash clearing
 * are enforced, not just displayed. Android runs them from its
 * daily workers; desktop had neither, so its cache and trash grew
 * past the user's own settings forever. This plan is the one
 * decision both platforms share: a non-positive setting means the
 * user turned that enforcement off, never a zero-byte wipe.
 */
data class StorageMaintenancePlan(
    /** Cache ceiling to enforce, or null when enforcement is off. */
    val cacheLimitBytes: Long?,
    /** Trash age in days to clear past, or null when off. */
    val trashAutoClearDays: Int?
)

fun storageMaintenancePlan(
    maxCacheSizeMb: Int,
    trashAutoClearDays: Int
): StorageMaintenancePlan = StorageMaintenancePlan(
    cacheLimitBytes = maxCacheSizeMb.takeIf { it > 0 }
        ?.let { it.toLong() * 1024L * 1024L },
    trashAutoClearDays = trashAutoClearDays.takeIf { it > 0 }
)

/**
 * vc280 Note 50: emptying the trash reports the measured count that
 * was actually deleted. An already-empty trash says so instead of
 * announcing a clear that never happened.
 */
fun honestTrashEmptyMessage(deletedCount: Int): String = when {
    deletedCount <= 0 -> "Trash is already empty."
    deletedCount == 1 -> "Trash emptied · 1 item deleted permanently."
    else -> "Trash emptied · $deletedCount items deleted permanently."
}
