package com.drdisagree.teledrive.domain.model

/**
 * vc243 cache-limit migration. vc242 changed only the DEFAULT limit to
 * 256 MB; a stored 1024 MB (the old default, written by any earlier
 * settings save) kept winning, so the daily worker and the slider both
 * still bounded Telegram's downloaded pile at 1 GB and the total grew
 * to 1.19 GB. This one-time migration clamps a stored over-256 limit to
 * 256 exactly once, records that it ran, and leaves a plain note for
 * the slider. After it has run, the limit is the user's again: raising
 * the slider past 256 is respected forever.
 */
const val CACHE_LIMIT_MIGRATED_MB: Int = 256

data class CacheLimitMigrationResult(
    val preferences: UserPreferences,
    /** True when the stored limit was actually clamped down. */
    val clamped: Boolean,
    /** True when anything must be persisted (clamp or first-run flag). */
    val changed: Boolean
)

fun migrateCacheLimitOnce(prefs: UserPreferences): CacheLimitMigrationResult {
    if (prefs.cacheLimit256MigrationDone) {
        return CacheLimitMigrationResult(prefs, clamped = false, changed = false)
    }
    return if (prefs.maxCacheSizeMb > CACHE_LIMIT_MIGRATED_MB) {
        CacheLimitMigrationResult(
            preferences = prefs.copy(
                maxCacheSizeMb = CACHE_LIMIT_MIGRATED_MB,
                cacheLimit256MigrationDone = true,
                cacheLimitMigrationNotePending = true
            ),
            clamped = true,
            changed = true
        )
    } else {
        // Already at or under 256: just record that the migration ran,
        // so a later deliberate raise is never mistaken for the old
        // stored default and clamped.
        CacheLimitMigrationResult(
            preferences = prefs.copy(cacheLimit256MigrationDone = true),
            clamped = false,
            changed = true
        )
    }
}
