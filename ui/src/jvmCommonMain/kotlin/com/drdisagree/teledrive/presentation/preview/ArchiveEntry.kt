package com.drdisagree.teledrive.presentation.preview

data class ArchiveEntry(
    val name: String,
    val sizeBytes: Long,
    val compressedBytes: Long,
    val isDirectory: Boolean,
    /** Entry last-modified time as epoch millis, or 0 when the archive carries none. */
    val modifiedAtMillis: Long = 0L,
    /**
     * vc240: entry data offset in the archive file (ZIP local header
     * offset) for the thumbnail batch's forward sweep, or -1 when the
     * listing does not carry it (7z, tar, zip4j local listing).
     */
    val dataOffset: Long = -1L
)

/**
 * The occurrence of the entry at [entryIndex] in [listing]: how many non-directory entries
 * with the same name come before it. Resolved purely by position, never by entry equality,
 * so two identical duplicate entries still get distinct occurrences (0, 1, ...). This is the
 * same counting rule RemoteArchiveService uses to pick an entry, so both sides agree.
 * Returns -1 when [entryIndex] is out of bounds.
 */
fun archiveEntryOccurrence(listing: List<ArchiveEntry>, entryIndex: Int): Int {
    val entry = listing.getOrNull(entryIndex) ?: return -1
    return listing.subList(0, entryIndex).count { it.name == entry.name && !it.isDirectory }
}
