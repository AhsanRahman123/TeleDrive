package com.drdisagree.teledrive.presentation.preview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc189 Note 6 — pins the pure functions behind the viewer's reseat guard
 * and its settled-page record. The scenario these encode is the real one:
 * viewer opened on file 0 of 4+, swiped to a later note, Edit note pushed,
 * Back popped — the viewer must still be on the note.
 *
 * Planted-failure record (see the vc189 S4 slice record): making
 * [shouldApplyViewerInitialIndex] unconditional turns
 * `editor return does not reseat` red; dropping the settled-page record
 * turns the `viewerSettledPageIndex` cases red.
 */
class ViewerPageRestoreTest {

    @Test
    fun `first open applies the published index`() {
        // Nothing applied yet in this composition lineage (-1), so even an
        // initial index of 0 is a genuine instruction.
        assertTrue(shouldApplyViewerInitialIndex(lastAppliedInitialIndex = -1, publishedInitialIndex = 0))
        assertTrue(shouldApplyViewerInitialIndex(lastAppliedInitialIndex = -1, publishedInitialIndex = 3))
    }

    @Test
    fun `editor return does not reseat`() {
        // The composition was recreated by the pop back from the note
        // editor, but the published index is the one already applied when
        // the viewer was opened — the effect must be a no-op so the
        // pager's restored page (the note he swiped to) stands.
        assertFalse(shouldApplyViewerInitialIndex(lastAppliedInitialIndex = 0, publishedInitialIndex = 0))
        assertFalse(shouldApplyViewerInitialIndex(lastAppliedInitialIndex = 2, publishedInitialIndex = 2))
    }

    @Test
    fun `a move reseat applies because the published index changed`() {
        assertTrue(shouldApplyViewerInitialIndex(lastAppliedInitialIndex = 0, publishedInitialIndex = 2))
        assertTrue(shouldApplyViewerInitialIndex(lastAppliedInitialIndex = 2, publishedInitialIndex = 0))
    }

    @Test
    fun `trash republication does not reseat`() {
        // moveToTrash republishes the files list without touching the
        // initial index: same published value, so no snap back to the
        // opened item.
        assertFalse(shouldApplyViewerInitialIndex(lastAppliedInitialIndex = 1, publishedInitialIndex = 1))
    }

    @Test
    fun `settled page resolves by file id inside the current list`() {
        val ids = listOf("a", "b", "c", "d")
        assertEquals(2, viewerSettledPageIndex(settledFileId = "c", fileIds = ids))
        assertEquals(0, viewerSettledPageIndex(settledFileId = "a", fileIds = ids))
    }

    @Test
    fun `settled page falls back when there is no record or the file left the list`() {
        val ids = listOf("a", "b")
        assertNull(viewerSettledPageIndex(settledFileId = null, fileIds = ids))
        assertNull(viewerSettledPageIndex(settledFileId = "gone", fileIds = ids))
        assertNull(viewerSettledPageIndex(settledFileId = "a", fileIds = emptyList()))
    }
}
