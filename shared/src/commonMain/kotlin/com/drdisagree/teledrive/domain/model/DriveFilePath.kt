package com.drdisagree.teledrive.domain.model

/**
 * vc191 S2: pure derivation of a file's place in the Drive from its folder
 * ancestry — the strings the file info sheet shows as "Drive folder" and
 * "Full file path". The walk is over the library's real folder rows
 * ([DriveFolder.parentId] chains), never guessed from a file or folder name.
 *
 * Properties / invariants:
 * - A file with `folderId == null` lives at the root: its folder path is
 *   [ROOT_LABEL] ("Drive root", the same label Gallery already showed) and
 *   its full path is `ROOT_LABEL / <name>`.
 * - A nested file's folder path is its ancestors' names from the root down
 *   to its own folder, joined with [SEPARATOR]; the full path is that plus
 *   the file name.
 * - A missing parent (a folder id with no row in [foldersById]) ends the
 *   walk at the highest folder that does exist: the result is the path of
 *   the known ancestry only — no name is invented for the missing link.
 * - If the file's own folder has no row at all, the folder path is null
 *   (unknown), so callers can leave the row out instead of printing a
 *   fabricated location.
 * - A parent cycle cannot loop forever: each folder id is visited at most
 *   once, and the walk stops at the repeat.
 */
object DriveFilePath {

    const val ROOT_LABEL = "Drive root"
    const val SEPARATOR = " / "

    fun folderPath(folderId: String?, foldersById: Map<String, DriveFolder>): String? {
        if (folderId == null) return ROOT_LABEL
        val segments = ArrayDeque<String>()
        val visited = mutableSetOf<String>()
        var currentId: String? = folderId
        while (currentId != null && visited.add(currentId)) {
            val folder = foldersById[currentId] ?: break
            segments.addFirst(folder.name)
            currentId = folder.parentId
        }
        if (segments.isEmpty()) return null
        return segments.joinToString(SEPARATOR)
    }

    /** The full Drive path of [fileName] given its already-derived [folderPath]. */
    fun fullPath(folderPath: String, fileName: String): String =
        folderPath + SEPARATOR + fileName

    fun fullPath(
        folderId: String?,
        fileName: String,
        foldersById: Map<String, DriveFolder>
    ): String? = folderPath(folderId, foldersById)?.let { fullPath(it, fileName) }
}
