package com.drdisagree.teledrive.data.repository

import com.drdisagree.teledrive.core.files.AppStoragePaths
import com.drdisagree.teledrive.domain.repository.SettingsRepository
import java.io.File
import kotlinx.coroutines.flow.first

/**
 * The Pranto Drive-managed roots a local copy may be auto-deleted from.
 * Anything outside these roots is treated as the user's original file in its
 * real place and is preserved. This is the single definition shared by
 * [FileRepositoryImpl.deleteLocalCopy] and the vc188 upload-copy cleanup
 * service, so the retry path can never apply a different (weaker) root set
 * than the first attempt did.
 */
internal suspend fun managedLocalCopyRoots(
    storagePaths: AppStoragePaths,
    settingsRepository: SettingsRepository
): List<File> {
    val preferences = settingsRepository.preferences.first()
    val defaultDownloads = File(System.getProperty("user.home").orEmpty(), "Downloads")
    val configuredDownloads = preferences.downloadDirectory?.let(::File) ?: defaultDownloads
    return buildList {
        add(File(storagePaths.filesDir, "local-copies"))
        add(File(storagePaths.filesDir, "imports")) // legacy staged import directory
        add(File(storagePaths.filesDir, "notes"))
        add(File(File(storagePaths.filesDir, "tdlib"), "files"))
        add(File(configuredDownloads, "TeleDrive"))
        storagePaths.externalStorageRoot?.let { add(File(it, "Download/TeleDrive")) }
    }
}

/** Canonical-path check, evaluated at delete time — never cached from an earlier attempt. */
internal fun isWithinManagedRoots(path: String, roots: List<File>): Boolean {
    val candidate = runCatching { File(path).canonicalFile.toPath() }.getOrNull()
        ?: return false
    return roots.any { root ->
        val normalizedRoot = runCatching { root.canonicalFile.toPath() }.getOrNull()
            ?: return@any false
        candidate.startsWith(normalizedRoot)
    }
}
