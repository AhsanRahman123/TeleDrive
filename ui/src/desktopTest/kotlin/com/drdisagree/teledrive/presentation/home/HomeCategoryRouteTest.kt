package com.drdisagree.teledrive.presentation.home

import com.drdisagree.teledrive.domain.model.FileCategory
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc277 SORT (Note 82): the homepage Videos section shows a list like
 * Audio/Documents — it must not jump straight into Gallery. Photos keep
 * opening Gallery (unchanged); every other tile opens its list section.
 */
class HomeCategoryRouteTest {

    @Test fun videosTileOpensListSectionNotGallery() {
        assertFalse(homeCategoryOpensGallery(FileCategory.VIDEO))
    }

    @Test fun photosTileStillOpensGallery() {
        assertTrue(homeCategoryOpensGallery(FileCategory.IMAGE))
    }

    @Test fun documentAudioArchiveTilesOpenListSections() {
        assertFalse(homeCategoryOpensGallery(FileCategory.DOCUMENT))
        assertFalse(homeCategoryOpensGallery(FileCategory.AUDIO))
        assertFalse(homeCategoryOpensGallery(FileCategory.ARCHIVE))
        assertFalse(homeCategoryOpensGallery(FileCategory.OTHER))
    }
}
