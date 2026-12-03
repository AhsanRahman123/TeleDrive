package com.drdisagree.teledrive.data.repository

import com.drdisagree.teledrive.core.files.allocatedBytes
import com.drdisagree.teledrive.domain.repository.DownloadedFileEntry
import com.drdisagree.teledrive.domain.repository.DownloadedFilesInventory
import java.io.File

/**
 * vc202 (report 79, notes 7+8): the public download folder measure.
 *
 * Files the user downloaded through the app land in the public folder
 * (Download/TeleDrive, or the folder the user picked). Android does NOT
 * attribute that shared folder to the app, so these bytes deliberately
 * stay OUT of the App-info comparison total — but the user still wants
 * them counted somewhere: the "Files you've downloaded" row and its
 * section report exactly this walk, nothing else.
 *
 * Pure and injectable-measured like the other storage seams, so the
 * number on the row and the number on the section can never disagree.
 */
fun measureDownloadedFiles(
    folder: File?,
    measure: (File) -> Long = ::allocatedBytes
): DownloadedFilesInventory {
    if (folder == null || !folder.isDirectory) {
        return DownloadedFilesInventory(
            folderPath = folder?.absolutePath,
            totalBytes = 0L,
            fileCount = 0,
            entries = emptyList()
        )
    }
    val entries = mutableListOf<DownloadedFileEntry>()
    folder.walkTopDown()
        .filter { it.isFile }
        .forEach { file ->
            entries += DownloadedFileEntry(
                name = file.name,
                path = file.absolutePath,
                sizeBytes = measure(file),
                lastModified = file.lastModified()
            )
        }
    val sorted = entries.sortedWith(
        compareByDescending<DownloadedFileEntry> { it.sizeBytes }.thenBy { it.name.lowercase() }
    )
    return DownloadedFilesInventory(
        folderPath = folder.absolutePath,
        totalBytes = sorted.sumOf { it.sizeBytes },
        fileCount = sorted.size,
        entries = sorted
    )
}
