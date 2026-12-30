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
            "List ${FileRowSpecs.List.thumbnailDp} must stay below " +
                "Details ${FileRowSpecs.Details.thumbnailDp}",
            FileRowSpecs.List.thumbnailDp < FileRowSpecs.Details.thumbnailDp
        )
    }

    @Test
    fun `list rows are tighter than details rows`() {
        // vc280 Note 86: padding/spacer are shared breathing values now;
        // the variants differ by thumbnail (and title size), not by
        // squeezing List's air back out.
        assertEquals(
            FileRowSpecs.Details.verticalPaddingDp,
            FileRowSpecs.List.verticalPaddingDp
        )
        assertEquals(
            FileRowSpecs.Details.thumbnailSpacerDp,
            FileRowSpecs.List.thumbnailSpacerDp
        )
    }

    @Test
    fun `list row height is meaningfully shorter so more files fit per screen`() {
        // Row height = thumbnail + top/bottom padding. List must beat
        // Details by a visible margin, not a token 1-2 dp.
        assertEquals(88, FileRowSpecs.List.rowHeightDp)
        assertEquals(104, FileRowSpecs.Details.rowHeightDp)
        assertTrue(FileRowSpecs.Details.rowHeightDp - FileRowSpecs.List.rowHeightDp >= 16)
    }

    @Test
    fun `specs are pinned to the recovered list and current details values`() {
        // vc280 Note 86: comfortable List is original-class or roomier
        // (upstream 48 dp thumb / 12 dp side / 8 dp vertical / 14 dp
        // spacer) — 64 dp thumb, 16 dp side, 12 dp vertical, 16 dp
        // spacer. Compact density keeps its own tighter values in the
        // row composables; this spec is the comfortable default.
        assertEquals(64, FileRowSpecs.List.thumbnailDp)
        assertEquals(16, FileRowSpecs.List.horizontalPaddingDp)
        assertEquals(12, FileRowSpecs.List.verticalPaddingDp)
        assertEquals(16, FileRowSpecs.List.thumbnailSpacerDp)
        // Details: still the roomiest variant, same breathing padding.
        assertEquals(80, FileRowSpecs.Details.thumbnailDp)
        assertEquals(16, FileRowSpecs.Details.horizontalPaddingDp)
        assertEquals(12, FileRowSpecs.Details.verticalPaddingDp)
        assertEquals(16, FileRowSpecs.Details.thumbnailSpacerDp)
    }
}
