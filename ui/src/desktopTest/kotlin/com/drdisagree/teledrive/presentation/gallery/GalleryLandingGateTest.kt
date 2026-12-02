package com.drdisagree.teledrive.presentation.gallery

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc191 Note 6: the Home tile landing delay lived in Gallery's load gates
 * (D-tile-delay.md). These tests pin the pure seams the fix is built from:
 * the per-value debounce timeouts (no 250 ms floor under a fresh entry's
 * first load, full debounce for typed changes), and the initial uiState
 * (seeded tab visible from the first frame, both load gates honestly
 * closed until their loads land). There is no ViewModel-construction test
 * harness in this codebase, so — like [GalleryInitialTabTest] — the pure
 * functions the ViewModel is wired from are pinned directly.
 */
class GalleryLandingGateTest {

    @Test
    fun `initial blank search query pays no debounce`() {
        assertEquals(0L, gallerySearchDebounceMillis(""))
    }

    @Test
    fun `typed search queries pay the full debounce`() {
        assertEquals(GALLERY_SEARCH_DEBOUNCE_MS, gallerySearchDebounceMillis("a"))
        assertEquals(GALLERY_SEARCH_DEBOUNCE_MS, gallerySearchDebounceMillis("photo"))
        assertEquals(250L, GALLERY_SEARCH_DEBOUNCE_MS)
    }

    @Test
    fun `initial default filters pay no debounce`() {
        assertEquals(0L, galleryFilterDebounceMillis(GalleryFilters()))
    }

    @Test
    fun `changed filters pay the full debounce`() {
        assertEquals(
            GALLERY_SEARCH_DEBOUNCE_MS,
            galleryFilterDebounceMillis(GalleryFilters(favoritesOnly = true))
        )
        assertEquals(
            GALLERY_SEARCH_DEBOUNCE_MS,
            galleryFilterDebounceMillis(GalleryFilters(mediaType = GalleryMediaType.PHOTOS))
        )
        assertEquals(
            GALLERY_SEARCH_DEBOUNCE_MS,
            galleryFilterDebounceMillis(GalleryFilters(extensionQuery = "jpg"))
        )
    }

    @Test
    fun `initial ui state carries the seeded photos tab with both gates closed`() {
        val initial = galleryInitialUiState(GalleryTab.PHOTOS, isAlbumView = false, albumTitle = null)
        assertEquals(GalleryTab.PHOTOS, initial.tab)
        assertFalse(initial.isAlbumView)
        assertNull(initial.albumTitle)
        // Neither load has landed yet: the screen must show its loading
        // state, not content — the seeded tab is selection state, not data.
        assertFalse(initial.loaded)
        assertFalse(initial.albumsLoaded)
        assertTrue(initial.albums.isEmpty())
    }

    @Test
    fun `initial ui state carries the seeded videos tab`() {
        val initial = galleryInitialUiState(GalleryTab.VIDEOS, isAlbumView = false, albumTitle = null)
        assertEquals(GalleryTab.VIDEOS, initial.tab)
        assertFalse(initial.loaded)
        assertFalse(initial.albumsLoaded)
    }

    @Test
    fun `initial ui state for an album view keeps its title and stuck-all tab`() {
        val initial = galleryInitialUiState(GalleryTab.ALL, isAlbumView = true, albumTitle = "Camera")
        assertEquals(GalleryTab.ALL, initial.tab)
        assertTrue(initial.isAlbumView)
        assertEquals("Camera", initial.albumTitle)
    }

    @Test
    fun `media gate and albums gate are independent`() {
        // The post-fix landing state: the media combine has emitted
        // (loaded) while the albums pipeline has not (albumsLoaded) —
        // a Photos/Videos tab must be able to render in exactly this
        // state, and the Albums tab must still be gated in it.
        val landed = GalleryUiState(tab = GalleryTab.PHOTOS, loaded = true, albumsLoaded = false)
        assertTrue(landed.loaded)
        assertFalse(landed.albumsLoaded)

        val albumsArrived = landed.copy(albumsLoaded = true)
        assertTrue(albumsArrived.albumsLoaded)
        assertTrue(albumsArrived.loaded)
    }

    @Test
    fun `plain gallery ui state defaults keep both gates closed`() {
        val state = GalleryUiState()
        assertFalse(state.loaded)
        assertFalse(state.albumsLoaded)
    }
}
