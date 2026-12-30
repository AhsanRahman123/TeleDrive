package com.drdisagree.teledrive.domain.model

/**
 * vc280 Note 86 (UI breathing): filter bars open collapsed by default
 * so the list gets the screen first. The Gallery header's old default
 * was expanded (galleryHeaderCollapsed=false), and any earlier
 * settings save persisted that false — so changing the default alone
 * would never reach his phone. This one-time migration collapses a
 * stored false exactly once and records that it ran; after that, his
 * strip tap is respected forever (expanding again is never forced
 * collapsed a second time). Mirrors migrateShowHiddenDefaultOnce.
 */
fun migrateGalleryHeaderDefaultOnce(prefs: UserPreferences): UserPreferences {
    if (prefs.galleryHeaderDefaultMigrationDone) return prefs
    return prefs.copy(
        galleryHeaderCollapsed = true,
        galleryHeaderDefaultMigrationDone = true
    )
}
