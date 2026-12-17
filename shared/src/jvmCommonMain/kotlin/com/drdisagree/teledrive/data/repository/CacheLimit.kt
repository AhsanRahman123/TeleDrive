package com.drdisagree.teledrive.data.repository

/**
 * vc202 (report 79, note 9): the cache-limit plan.
 *
 * The old enforceLimit compared the limit against a total that INCLUDED
 * the Downloaded & streamed (TDLib) pile, but its only victims were
 * DB-indexed entries (preview / stream / temp). When those ran out it
 * simply stopped — so with the pile at 22.6 GB and the limit at 1.0 GB,
 * the limit governed almost nothing and the screen's claim was false.
 *
 * The plan is pure so the decision is testable without Android or TDLib:
 * indexed entries are evicted first (least recently used first, the order
 * the caller supplies), and if they cannot reach the limit on their own,
 * the plan hands the SAME limit to TDLib's own storage control
 * (OptimizeStorage) for the Downloaded & streamed pile. Whatever the UI
 * claims, this plan is what the code enforces.
 */
data class CacheLimitEntry(
    val path: String,
    val sizeBytes: Long
)

data class CacheLimitPlan(
    /** Indexed entry paths to delete, in eviction order. */
    val victimPaths: List<String>,
    /** True when indexed victims alone cannot reach the limit. */
    val needsTelegramLimit: Boolean,
    /** The limit to hand to TDLib's storage control when [needsTelegramLimit]. */
    val telegramLimitBytes: Long
)

fun planCacheLimitEviction(
    totalBytes: Long,
    maxBytes: Long,
    indexedEntries: List<CacheLimitEntry>,
    untrackedBytes: Long,
    untrackedTdlibBytes: Long = untrackedBytes
): CacheLimitPlan {
    if (totalBytes <= maxBytes) {
        return CacheLimitPlan(emptyList(), needsTelegramLimit = false, telegramLimitBytes = maxBytes)
    }
    var remaining = totalBytes
    val victims = mutableListOf<String>()
    for (entry in indexedEntries) {
        if (remaining <= maxBytes) break
        victims += entry.path
        remaining -= entry.sizeBytes
    }
    // Indexed eviction is exhausted. If bytes remain above the limit, they
    // can only be the untracked piles (Downloaded & streamed / working
    // files) — TDLib's own storage control must bound its pile, or the
    // limit does not govern the cache that actually grows.
    // vc243: the bound handed to TDLib is what brings the WHOLE cache to
    // the limit, not the limit itself: with 266 MB of Telegram downloads
    // plus other piles against a 256 MB limit, OptimizeStorage(256 MB)
    // would leave the total over. Telegram's pile shrinks by the excess.
    val excess = remaining - maxBytes
    val needsTelegram = excess > 0 && untrackedTdlibBytes > 0
    val telegramLimit = if (needsTelegram) {
        (untrackedTdlibBytes - excess).coerceIn(0L, maxBytes)
    } else {
        maxBytes
    }
    return CacheLimitPlan(
        victimPaths = victims,
        needsTelegramLimit = needsTelegram,
        telegramLimitBytes = telegramLimit
    )
}
