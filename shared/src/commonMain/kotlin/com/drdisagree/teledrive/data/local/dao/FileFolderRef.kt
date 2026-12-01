package com.drdisagree.teledrive.data.local.dao

/** A file's current folder (pre-trash folder for trashed files), for snapshot indexing. */
data class FileFolderRef(
    val id: String,
    val folderId: String?
)
