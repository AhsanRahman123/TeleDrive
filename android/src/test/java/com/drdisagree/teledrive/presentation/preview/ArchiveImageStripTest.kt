package com.drdisagree.teledrive.presentation.preview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** vc278 Note 72: archive image strip scope/visibility. */
class ArchiveImageStripTest {

    @Test
    fun stripPositionsAreImageEntriesInPagerOrder() {
        val names = listOf("a.jpg", "readme.txt", "b.PNG", "c.mp4", "d.webp")
        assertEquals(
            listOf(0, 2, 4),
            archiveImageStripPositions(listOf(0, 1, 2, 3, 4), names)
        )
        // Pager subset (sorted/filtered) keeps pager positions.
        assertEquals(
            listOf(1, 2),
            archiveImageStripPositions(listOf(3, 4, 0), names)
        )
        assertEquals(
            emptyList<Int>(),
            archiveImageStripPositions(listOf(1, 3), names)
        )
    }

    @Test
    fun stripVisibleOnlyForImagePreviewWithSettingOn() {
        assertTrue(archiveImageStripVisible(true, previewIsImage = true, imageCount = 16))
        assertFalse(archiveImageStripVisible(false, previewIsImage = true, imageCount = 16))
        assertFalse(archiveImageStripVisible(true, previewIsImage = false, imageCount = 16))
        assertFalse(archiveImageStripVisible(true, previewIsImage = true, imageCount = 1))
    }
}
