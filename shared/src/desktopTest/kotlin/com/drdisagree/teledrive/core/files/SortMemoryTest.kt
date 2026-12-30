package com.drdisagree.teledrive.core.files

import com.drdisagree.teledrive.domain.model.LayoutDensity
import com.drdisagree.teledrive.domain.model.UserPreferences
import com.drdisagree.teledrive.domain.model.migrateGalleryHeaderDefaultOnce
import com.drdisagree.teledrive.domain.model.migrateShowHiddenDefaultOnce
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc277 SORT (Notes 82/2/64/25/69): last sort field + direction + scroll
 * per surface resumes until he changes it, surviving restart. The memory
 * lives in the persisted BrowsingState string; these tests pin the codec
 * every surface shares.
 */
class SortMemoryTest {

    @Test fun sortRoundTripsPerSurfaceWithoutClobberingNeighbours() {
        var raw = ""
        raw = SortMemory.putSort(raw, "picker.file", "MODIFIED", "DESCENDING")
        raw = SortMemory.putSort(raw, "search.DOCUMENT", "SIZE", "ASCENDING")
        raw = SortMemory.putSort(raw, "search.AUDIO", "NAME", "ASCENDING")
        // A neighbour key (Files scroll memory) must survive untouched.
        raw = BrowsingState.put(raw, "files.scrolls", "root:3,0")

        assertEquals("MODIFIED" to "DESCENDING", SortMemory.sort(raw, "picker.file"))
        assertEquals("SIZE" to "ASCENDING", SortMemory.sort(raw, "search.DOCUMENT"))
        assertEquals("NAME" to "ASCENDING", SortMemory.sort(raw, "search.AUDIO"))
        assertEquals("root:3,0", BrowsingState.get(raw, "files.scrolls"))
        assertNull(SortMemory.sort(raw, "search.VIDEO"))
    }

    @Test fun changingSortReplacesOnlyThatSurface() {
        var raw = SortMemory.putSort("", "picker.folder", "NAME", "ASCENDING")
        raw = SortMemory.putSort(raw, "picker.folder", "MODIFIED", "DESCENDING")
        assertEquals("MODIFIED" to "DESCENDING", SortMemory.sort(raw, "picker.folder"))
    }

    @Test fun malformedSortMemoryDecodesToNullNeverCrashes() {
        assertNull(SortMemory.sort("", "picker.file"))
        assertNull(SortMemory.sort("sort.picker.file=garbage", "picker.file"))
        assertNull(SortMemory.sort("sort.picker.file=|DESCENDING", "picker.file"))
        assertNull(SortMemory.sort("sort.picker.file=MODIFIED|", "picker.file"))
    }

    @Test fun scrollRoundTripsAndClampsNegative() {
        val raw = SortMemory.putScroll("", "search.AUDIO", 42, 17)
        assertEquals(42 to 17, SortMemory.scroll(raw, "search.AUDIO"))
        assertNull(SortMemory.scroll(raw, "search.DOCUMENT"))
        val clamped = SortMemory.putScroll("", "picker.file", -3, -9)
        assertEquals(0 to 0, SortMemory.scroll(clamped, "picker.file"))
        assertNull(SortMemory.scroll("scroll.x=abc,def", "x"))
    }

    @Test fun placeRoundTripsPathsWithSeparators() {
        // Folder paths/ids may contain '=' and '%'; BrowsingState escaping
        // must carry them whole.
        val raw = SortMemory.putPlace("", "picker.file", "/storage/emulated/0/Movies=a%b")
        assertEquals("/storage/emulated/0/Movies=a%b", SortMemory.place(raw, "picker.file"))
        assertNull(SortMemory.place(raw, "picker.folder"))
    }

    @Test fun filtersAreCollapsedByDefaultAndRememberedPerSurface() {
        // vc280 Note 86: no stored choice = collapsed, on every surface.
        assertTrue(SortMemory.filtersCollapsed("", "files"))
        assertTrue(SortMemory.filtersCollapsed("", "search"))
        assertTrue(SortMemory.filtersCollapsed("filters.files=garbage", "files"))

        var raw = SortMemory.putFiltersCollapsed("", "files", collapsed = false)
        raw = SortMemory.putFiltersCollapsed(raw, "recent", collapsed = true)
        // Neighbour memory (sort/scroll) must survive untouched.
        raw = SortMemory.putSort(raw, "files", "NAME", "ASCENDING")

        assertFalse(SortMemory.filtersCollapsed(raw, "files"))
        assertTrue(SortMemory.filtersCollapsed(raw, "recent"))
        // A surface he never touched still opens collapsed.
        assertTrue(SortMemory.filtersCollapsed(raw, "search"))
        assertEquals("NAME" to "ASCENDING", SortMemory.sort(raw, "files"))

        // Collapsing again replaces only that surface's choice.
        raw = SortMemory.putFiltersCollapsed(raw, "files", collapsed = true)
        assertTrue(SortMemory.filtersCollapsed(raw, "files"))
    }

    @Test fun galleryHeaderIsCollapsedByDefaultAndMigrationRunsOnce() {
        assertTrue(UserPreferences().galleryHeaderCollapsed)

        // His stored false is the old expanded default written by any
        // settings save, not a choice: collapse once, record that it ran.
        val migrated = migrateGalleryHeaderDefaultOnce(
            UserPreferences(galleryHeaderCollapsed = false)
        )
        assertTrue(migrated.galleryHeaderCollapsed)
        assertTrue(migrated.galleryHeaderDefaultMigrationDone)

        // After the migration his strip tap is his again, forever.
        val expandedAgain = migrated.copy(galleryHeaderCollapsed = false)
        assertFalse(
            migrateGalleryHeaderDefaultOnce(expandedAgain).galleryHeaderCollapsed
        )
    }

    @Test fun comfortableDensityIsTheDefault() {
        assertEquals(LayoutDensity.COMFORTABLE, UserPreferences().layoutDensity)
    }

    @Test fun hiddenFilesAreOffByDefault() {
        assertFalse(UserPreferences().showHiddenFiles)
    }

    @Test fun storedShowHiddenTrueIsTurnedOffExactlyOnceThenToggleRespected() {
        // His stored true is the old default written by any settings save,
        // not a choice: turn it off once, record that it ran.
        val stored = UserPreferences(showHiddenFiles = true)
        val migrated = migrateShowHiddenDefaultOnce(stored)
        assertFalse(migrated.showHiddenFiles)
        assertTrue(migrated.showHiddenDefaultMigrationDone)

        // After the migration his toggle is his again, forever.
        val turnedBackOn = migrated.copy(showHiddenFiles = true)
        assertTrue(migrateShowHiddenDefaultOnce(turnedBackOn).showHiddenFiles)
    }
}
