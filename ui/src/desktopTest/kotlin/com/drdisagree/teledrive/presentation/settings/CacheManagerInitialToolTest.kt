package com.drdisagree.teledrive.presentation.settings

import com.drdisagree.teledrive.presentation.navigation.Route
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * vc203 Note 5: in Storage settings, tapping "Manage thumbnail cache"
 * landed on the Free up space screen's CACHE section instead of the
 * Thumbnails section. The route argument ("THUMBNAIL") was fed only
 * to the Cache section's type filter while the section state always
 * started on "CACHE". [cacheManagerInitialTool] is the seed the
 * screen's section state now starts from; these tests pin the whole
 * mapping, mirroring GalleryInitialTabTest's route-seed pins (there
 * is no composable-construction harness in this codebase to mirror).
 *
 * PLANTED FAILURE: mapping "THUMBNAIL" back to "CACHE" (the vc202
 * behaviour) reddens the thumbnail-row test; mapping "ALL" anywhere
 * but "CACHE" reddens the Manage-cache regression pin.
 */
class CacheManagerInitialToolTest {

    @Test
    fun `thumbnail row argument opens the thumbnails section`() {
        assertEquals(
            "THUMBNAILS",
            cacheManagerInitialTool(Route.CacheManager("THUMBNAIL").initialFilter)
        )
    }

    @Test
    fun `manage cache argument still opens the cache section`() {
        assertEquals(
            "CACHE",
            cacheManagerInitialTool(Route.CacheManager("ALL").initialFilter)
        )
        // The plain route (default argument) lands on Cache too.
        assertEquals("CACHE", cacheManagerInitialTool(Route.CacheManager().initialFilter))
    }

    @Test
    fun `copies row argument opens the copies section`() {
        assertEquals("LOCAL_COPIES", cacheManagerInitialTool("LOCAL_COPIES"))
    }

    @Test
    fun `cache type filters and unknown values open the cache section`() {
        for (filter in listOf("PREVIEW", "STREAM", "TEMP", "NOT_A_SECTION", "", null)) {
            assertEquals("CACHE", cacheManagerInitialTool(filter))
        }
    }

    @Test
    fun `type filter seed keeps real cache filters and drops section arguments`() {
        assertEquals("THUMBNAIL", cacheManagerInitialTypeFilter("THUMBNAIL"))
        assertEquals("ALL", cacheManagerInitialTypeFilter("ALL"))
        assertEquals("PREVIEW", cacheManagerInitialTypeFilter("PREVIEW"))
        assertEquals("STREAM", cacheManagerInitialTypeFilter("STREAM"))
        assertEquals("TEMP", cacheManagerInitialTypeFilter("TEMP"))
        // A section argument is not a type filter the repository can
        // match; it must fall back to ALL instead of filtering the
        // Cache section to nothing.
        assertEquals("ALL", cacheManagerInitialTypeFilter("LOCAL_COPIES"))
        assertEquals("ALL", cacheManagerInitialTypeFilter("QUEUE"))
        assertEquals("ALL", cacheManagerInitialTypeFilter("NOT_A_FILTER"))
        assertEquals("ALL", cacheManagerInitialTypeFilter(null))
    }
}
