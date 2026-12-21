package com.drdisagree.teledrive.domain.repository

import com.drdisagree.teledrive.domain.model.SelectionProperties

/**
 * vc255: Properties counting over the local index only. Aggregate and
 * projected queries exclusively — never full rows (the vc253 CursorWindow
 * crash at 4,774 rows is a never-repeat case), never a network scan, never
 * a thumbnail fetch. Safe to call for a whole-drive select-all.
 */
interface PropertiesRepository {

    /**
     * Live total size of a selection for the selection header: recursive
     * for folders, overlaps counted once. Cheap enough to re-run on every
     * tick/untick (the UI debounces); cancellable by cancelling the caller.
     */
    suspend fun selectionTotalBytes(fileIds: Set<String>, folderIds: Set<String>): Long

    /** The full four-tab Properties model for a selection. */
    suspend fun selectionProperties(
        fileIds: Set<String>,
        folderIds: Set<String>
    ): SelectionProperties
}
