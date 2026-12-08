package com.drdisagree.teledrive.domain.model

/** vc224: recursive downloaded-presence state of a folder's whole subtree. */
enum class FolderDownloadState { NONE, PARTIAL, FULL }

/**
 * Pure derivation (unit-tested): FULL when every non-trashed file in the
 * subtree has a local copy, PARTIAL when at least one does, NONE otherwise
 * (including empty folders and folders whose files are all remote-only).
 */
fun folderDownloadState(totalFiles: Int, localFiles: Int): FolderDownloadState = when {
    totalFiles <= 0 || localFiles <= 0 -> FolderDownloadState.NONE
    localFiles >= totalFiles -> FolderDownloadState.FULL
    else -> FolderDownloadState.PARTIAL
}
