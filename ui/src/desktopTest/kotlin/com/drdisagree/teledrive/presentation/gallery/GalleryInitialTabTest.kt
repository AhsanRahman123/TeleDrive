package com.drdisagree.teledrive.presentation.gallery

import com.drdisagree.teledrive.presentation.navigation.Route
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * vc190 Note 2: the Home Photos/Videos tiles carry their Gallery tab in
 * [Route.Gallery.tab]; [GalleryViewModel] seeds its tab flow with
 * [galleryTabFromRouteName] at construction, so the first frame already
 * shows the requested tab. These tests pin the seeding parse the same way
 * [GalleryMediaCategoriesTest] pins the pure listing logic — there is no
 * ViewModel-construction test harness in this codebase to mirror.
 */
class GalleryInitialTabTest {

    @Test
    fun `photos tile seeds the photos tab`() {
        assertEquals(
            GalleryTab.PHOTOS,
            galleryTabFromRouteName(Route.Gallery(GalleryTab.PHOTOS.name).tab)
        )
    }

    @Test
    fun `videos tile seeds the videos tab`() {
        assertEquals(
            GalleryTab.VIDEOS,
            galleryTabFromRouteName(Route.Gallery(GalleryTab.VIDEOS.name).tab)
        )
    }

    @Test
    fun `plain gallery route carries no tab and seeds all`() {
        // The bottom-bar / rail entry (TopLevelDestination.GALLERY) navigates
        // with the default route, so it must keep landing on All.
        assertNull(Route.Gallery().tab)
        assertEquals(GalleryTab.ALL, galleryTabFromRouteName(Route.Gallery().tab))
        assertEquals(GalleryTab.ALL, galleryTabFromRouteName(null))
    }

    @Test
    fun `every tab name round-trips through the route seed`() {
        GalleryTab.entries.forEach { tab ->
            assertEquals(tab, galleryTabFromRouteName(tab.name))
        }
    }

    @Test
    fun `unknown or blank tab names fall back to all`() {
        assertEquals(GalleryTab.ALL, galleryTabFromRouteName("NOT_A_TAB"))
        assertEquals(GalleryTab.ALL, galleryTabFromRouteName(""))
        assertEquals(GalleryTab.ALL, galleryTabFromRouteName("photos"))
    }

    @Test
    fun `route seed reaches the first-frame ui state`() {
        // vc191 Note 6: the uiState StateFlow's initial value is built from
        // the same seed, so the first frame already selects the tile's tab
        // instead of flashing All until the first combined emission.
        GalleryTab.entries.forEach { tab ->
            val seeded = galleryTabFromRouteName(Route.Gallery(tab.name).tab)
            val initial = galleryInitialUiState(seeded, isAlbumView = false, albumTitle = null)
            assertEquals(tab, initial.tab)
        }
        val plain = galleryInitialUiState(
            galleryTabFromRouteName(Route.Gallery().tab),
            isAlbumView = false,
            albumTitle = null
        )
        assertEquals(GalleryTab.ALL, plain.tab)
    }
}
