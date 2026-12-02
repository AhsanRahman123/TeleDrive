package com.drdisagree.teledrive.presentation.components

import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue

/**
 * vc189 Note 40: the Files LIST and DETAILS densities must stay different.
 *
 * They collapsed once already: commit 2e362dfd pointed the Files LIST mode
 * at FileListItem's `prominent` variant, and d7601650 / 3a21d719 / vc184 P7
 * (15ce25bf) then raised both list variants to the same 80 dp thumbnail, so
 * List rendered exactly as tall as Details (~3 files per screen). These
 * tests pin the production constants both row composables read
 * (FileRowSpecs), so a future "enlarge the list" change that re-converges
 * the two specs fails here instead of shipping silently.
 */
class FileRowSpecTest {

    @Test
    fun `list thumbnail is smaller than details thumbnail`() {
        assertTrue(
            FileRowSpecs.List.thumbnailDp < FileRowSpecs.Details.thumbnailDp,
            "List ${FileRowSpecs.List.thumbnailDp} must stay below " +
                "Details ${FileRowSpecs.Details.thumbnailDp}"
        )
    }

    @Test
    fun `list rows are tighter than details rows`() {
        assertTrue(
            FileRowSpecs.List.verticalPaddingDp < FileRowSpecs.Details.verticalPaddingDp,
            "List vertical padding ${FileRowSpecs.List.verticalPaddingDp} must stay below " +
                "Details ${FileRowSpecs.Details.verticalPaddingDp}"
        )
        assertTrue(
            FileRowSpecs.List.thumbnailSpacerDp < FileRowSpecs.Details.thumbnailSpacerDp
        )
    }

    @Test
    fun `list row height is meaningfully shorter so more files fit per screen`() {
        // Row height = thumbnail + top/bottom padding. List must beat
        // Details by a visible margin, not a token 1-2 dp.
        assertEquals(72, FileRowSpecs.List.rowHeightDp)
        assertEquals(100, FileRowSpecs.Details.rowHeightDp)
        assertTrue(FileRowSpecs.Details.rowHeightDp - FileRowSpecs.List.rowHeightDp >= 20)
    }

    @Test
    fun `specs are pinned to the recovered list and current details values`() {
        // List: the recovered compact spec — FileListItem's plain branch
        // before 2e362dfd (48 dp thumb / 8 dp pad / 14 dp spacer), with the
        // thumbnail at the 56 dp vc184 P7 set for that branch.
        assertEquals(56, FileRowSpecs.List.thumbnailDp)
        assertEquals(8, FileRowSpecs.List.verticalPaddingDp)
        assertEquals(14, FileRowSpecs.List.thumbnailSpacerDp)
        // Details: the spacious rendering Pranto approved, unchanged.
        assertEquals(80, FileRowSpecs.Details.thumbnailDp)
        assertEquals(10, FileRowSpecs.Details.verticalPaddingDp)
        assertEquals(16, FileRowSpecs.Details.thumbnailSpacerDp)
    }
}
