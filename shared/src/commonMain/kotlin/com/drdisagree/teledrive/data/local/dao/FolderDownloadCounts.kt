package com.drdisagree.teledrive.data.local.dao

/** vc224: recursive subtree file counts for one folder (see FolderDao.observeFolderDownloadCounts). */
data class FolderDownloadCounts(
    val folderId: String,
    val totalFiles: Int,
    val localFiles: Int
)
