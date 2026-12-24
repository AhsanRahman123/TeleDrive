package com.drdisagree.teledrive.core.files

import android.app.usage.StorageStatsManager
import android.content.Context
import android.os.Environment
import android.os.Process
import android.os.storage.StorageManager
import com.drdisagree.teledrive.core.common.SafeLog
import com.drdisagree.teledrive.domain.repository.PlatformStorageStats
import java.io.File

class AndroidStoragePaths(
    private val context: Context
) : AppStoragePaths {

    override val filesDir: File
        get() = context.filesDir

    override val cacheDir: File
        get() = context.cacheDir

    override val externalCacheDir: File?
        get() = context.externalCacheDir

    override val externalStorageRoot: File?
        get() = Environment.getExternalStorageDirectory()

    override val dataDir: File
        get() = context.dataDir

    override val externalFilesDirs: List<File>
        get() = context.getExternalFilesDirs(null).filterNotNull()

    override val externalCacheDirs: List<File>
        get() = context.externalCacheDirs.filterNotNull()

    override val externalMediaDirs: List<File>
        get() = context.externalMediaDirs.filterNotNull()

    override val codeCacheDir: File
        get() = context.codeCacheDir

    override val autoRemoveManagedCopiesAfterUpload: Boolean = true

    override val appCodeFiles: List<File>
        get() = buildList {
            context.applicationInfo.sourceDir?.let { add(File(it)) }
            context.applicationInfo.splitSourceDirs?.forEach { add(File(it)) }
        }

    /**
     * vc263: Android's own App-info accounting, read beside the
     * app's measured total on Free up space. queryStatsForUid needs
     * no permission for the app's own uid. Failure returns null and
     * the page says the cross-check is unavailable — never a guess.
     */
    override fun platformStorageStats(): PlatformStorageStats? = runCatching {
        val manager = context.getSystemService(StorageStatsManager::class.java)
            ?: return null
        val stats = manager.queryStatsForUid(
            StorageManager.UUID_DEFAULT,
            Process.myUid()
        )
        PlatformStorageStats(
            appBytes = stats.appBytes,
            dataBytes = stats.dataBytes,
            cacheBytes = stats.cacheBytes
        )
    }.onFailure {
        SafeLog.w("AndroidStoragePaths", "StorageStatsManager read failed", it)
    }.getOrNull()
}
