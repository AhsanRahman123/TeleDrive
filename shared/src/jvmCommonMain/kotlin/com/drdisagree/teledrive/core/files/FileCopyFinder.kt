package com.drdisagree.teledrive.core.files

import java.io.File

/** vc280: finds an identical already-downloaded copy in [directory]. */
object FileCopyFinder {

    fun find(directory: File, fileName: String, sizeBytes: Long, contentHash: String): String? =
        directory.listFiles().orEmpty()
            .filter { it.isFile && it.length() == sizeBytes && FileNameUtils.isCopyOf(it.name, fileName) }
            .sortedBy { it.name.length }
            .firstOrNull { Hashing.sha256(it)?.equals(contentHash, ignoreCase = true) == true }
            ?.absolutePath
}
