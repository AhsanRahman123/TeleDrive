package com.drdisagree.teledrive.data.local.dao

/** vc259: recursive still-uploading file count for one folder subtree. */
data class FolderUploadingCounts(
    val folderId: String,
    val uploadingFiles: Int
)
