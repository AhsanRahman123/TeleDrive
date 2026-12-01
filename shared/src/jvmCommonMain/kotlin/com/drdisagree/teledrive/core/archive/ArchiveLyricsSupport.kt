package com.drdisagree.teledrive.core.archive

/**
 * The synced-lyrics companion lookup (vc189, Note 37 .lrc leg): a `.lrc`
 * entry with the SAME base name in the SAME folder of the SAME archive as
 * a playing audio entry carries that entry's synced lyrics. Pure listing
 * logic — the caller reads the found entry through the archive's existing
 * entry-read path (the thumbnail session's extraction).
 */
object ArchiveLyricsSupport {

    /**
     * The listing index of the `.lrc` companion for the audio entry named
     * [audioEntryName], or null when the archive has none. Matching is on
     * the full path: same directory prefix, same file base name, extension
     * `.lrc` in any case. A `.lrc` in a different folder, or for a
     * different song, never matches.
     */
    fun lrcEntryIndex(entries: List<ZipEntryInfo>, audioEntryName: String): Int? {
        val target = companionBase(audioEntryName) ?: return null
        return entries.indexOfFirst { entry ->
            !entry.isDirectory && companionBase(entry.name) == target &&
                entry.name.substringAfterLast('.', "")
                    .equals("lrc", ignoreCase = true)
        }.takeIf { it >= 0 }
    }

    /** Directory prefix + base name (no extension), or null for a nameless entry. */
    private fun companionBase(path: String): String? {
        val fileName = path.substringAfterLast('/').substringAfterLast('\\')
        val base = fileName.substringBeforeLast('.', fileName)
        if (base.isBlank()) return null
        val directory = path.dropLast(fileName.length)
        return directory + base
    }
}
