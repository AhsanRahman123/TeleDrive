package com.drdisagree.teledrive.core.files

/**
 * [relativeFolder] is empty for a plain pick, or the path under the picked folder so the drive can
 * mirror it. [folderOnly] marks a directory itself (vc254: empty folders are created, not dropped).
 * [rootReference] is the picked root this source came from, so same-named top folders picked from
 * different parents in one batch can be told apart instead of merging silently.
 */
data class ImportSource(
    val reference: String,
    val relativeFolder: String,
    val folderOnly: Boolean = false,
    val rootReference: String = ""
)
