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
    val rootReference: String = "",
    /**
     * vc276: size known at pick/expand time (0 when unknown,
     * e.g. a content URI with no size column). Feeds the
     * pending-import denominator so batch percent is true
     * before the file reaches the transfer queue.
     */
    val sizeBytes: Long = 0L
)
