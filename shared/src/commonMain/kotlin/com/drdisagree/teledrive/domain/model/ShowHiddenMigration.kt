package com.drdisagree.teledrive.domain.model

/**
 * vc277 (Notes 25/81/82, vc276 FAIL): hidden/system folders were listed
 * in the picker by default. The old default was showHiddenFiles=true,
 * and any earlier settings save persisted that true — so changing the
 * default alone would never reach his phone. This one-time migration
 * turns a stored true off exactly once and records that it ran; after
 * that, his Show-hidden toggle is respected forever (turning it back on
 * is never forced off again). Mirrors migrateCacheLimitOnce.
 */
fun migrateShowHiddenDefaultOnce(prefs: UserPreferences): UserPreferences {
    if (prefs.showHiddenDefaultMigrationDone) return prefs
    return prefs.copy(
        showHiddenFiles = false,
        showHiddenDefaultMigrationDone = true
    )
}
