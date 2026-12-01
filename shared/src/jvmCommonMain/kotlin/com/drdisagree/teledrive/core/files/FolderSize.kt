package com.drdisagree.teledrive.core.files

import java.io.File

/**
 * The calculated size of a folder: the total of everything inside it,
 * measured with the app's one ruler ([allocatedBytes] — see Note 13).
 *
 * This is the single folder-size walk: [StorageInspector.directorySize]
 * delegates here, and the upload file picker (vc189 Note 16) uses it too, so
 * a folder's size means the same number everywhere. The walk reads file
 * metadata only (no content), but a big tree still costs real time — callers
 * must run it off the UI thread and cache the result.
 */
fun folderSizeBytes(root: File): Long {
    if (!root.exists()) return 0L
    return root.walkTopDown()
        .filter { it.isFile }
        .sumOf { allocatedBytes(it) }
}
