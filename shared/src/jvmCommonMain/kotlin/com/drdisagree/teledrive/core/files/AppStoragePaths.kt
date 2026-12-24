package com.drdisagree.teledrive.core.files

import com.drdisagree.teledrive.domain.repository.PlatformStorageStats
import java.io.File

interface AppStoragePaths {

    val filesDir: File

    val cacheDir: File

    val externalCacheDir: File?

    val externalStorageRoot: File?

    /** Complete private app data root, including files, databases, preferences and cache. */
    val dataDir: File
        get() = filesDir.parentFile ?: filesDir

    /** App-specific external files roots on all mounted volumes. */
    val externalFilesDirs: List<File>
        get() = emptyList()

    /** App-specific external cache roots on all mounted volumes. */
    val externalCacheDirs: List<File>
        get() = listOfNotNull(externalCacheDir)

    /**
     * App-specific external media roots (`Android/media/<pkg>`) on all
     * mounted volumes. Android's App info counts these as app data just
     * like [externalFilesDirs]; empty where the platform has none.
     */
    val externalMediaDirs: List<File>
        get() = emptyList()

    /** Runtime/code cache that Android can safely recreate. */
    val codeCacheDir: File?
        get() = null

    /**
     * Android opts into removing only Pranto Drive-managed local copies after a confirmed upload.
     * Desktop keeps its existing user-controlled delete-after-upload behaviour.
     */
    val autoRemoveManagedCopiesAfterUpload: Boolean
        get() = false

    /** Installed APK and split APK files; these are inventory-only, never deletable here. */
    val appCodeFiles: List<File>
        get() = emptyList()

    /**
     * vc263: the platform's own storage accounting for this app
     * (Android StorageStatsManager). Null where the platform has
     * no per-app accounting to cross-check against (desktop) —
     * the Free up space page then names that absence honestly
     * instead of inventing a number.
     */
    fun platformStorageStats(): PlatformStorageStats? = null
}
