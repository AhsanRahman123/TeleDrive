package com.drdisagree.teledrive.presentation

import com.drdisagree.teledrive.domain.model.FileSortField
import com.drdisagree.teledrive.domain.model.SortDirection
import com.drdisagree.teledrive.domain.repository.honestTrashEmptyMessage
import com.drdisagree.teledrive.domain.repository.storageMaintenancePlan
import com.drdisagree.teledrive.presentation.search.SearchEmptyState
import com.drdisagree.teledrive.presentation.search.SearchFilters
import com.drdisagree.teledrive.presentation.search.SearchResultAction
import com.drdisagree.teledrive.presentation.search.folderInSearchScope
import com.drdisagree.teledrive.presentation.search.searchEmptyState
import com.drdisagree.teledrive.presentation.search.searchFileQuerySpec
import com.drdisagree.teledrive.presentation.search.searchIsActive
import com.drdisagree.teledrive.presentation.search.searchResultActions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** vc280 STORAGE+SEARCH red tests: Notes 50, 65, 74 (skeleton seam). */
class Vc280StorageSearchTest {

    // Note 65 / upstream 1.8: search inside the open folder.
    @Test
    fun folderScopedSearchStaysInsideFolderSubtree() {
        val spec = searchFileQuerySpec("sparkle", SearchFilters(), folderId = "folder-1")
        assertEquals("folder-1", spec.folderId)
        assertTrue(spec.filterByFolder)
        assertTrue(spec.folderSubtree)
        assertFalse("scoped search must not span drives", spec.allDrives)
        assertEquals("sparkle", spec.nameQuery)
    }

    @Test
    fun unscopedTypedSearchStillSpansDrives() {
        val spec = searchFileQuerySpec("sparkle", SearchFilters())
        assertTrue(spec.allDrives)
        assertFalse(spec.filterByFolder)
    }

    @Test
    fun folderResultsScopeKeepsDescendantsOnly() {
        val parents = mapOf(
            "child" to "root-scope",
            "grandchild" to "child",
            "elsewhere" to "other",
            "root-scope" to null,
            "other" to null
        )
        assertTrue(folderInSearchScope("child", "root-scope", parents))
        assertTrue(folderInSearchScope("grandchild", "root-scope", parents))
        assertFalse(folderInSearchScope("root-scope", "root-scope", parents))
        assertFalse(folderInSearchScope("elsewhere", "root-scope", parents))
        assertTrue(folderInSearchScope("elsewhere", null, parents))
        // A parent cycle must terminate, not hang the search.
        val cyclic = mapOf("a" to "b", "b" to "a")
        assertFalse(folderInSearchScope("a", "root-scope", cyclic))
    }

    // Note 65 false-empty: while either files or folders are still
    // loading, zero results is LOADING, never "No results".
    @Test
    fun searchingWithZeroResultsIsLoadingNeverEmpty() {
        assertEquals(
            SearchEmptyState.LOADING,
            searchEmptyState(searching = true, searched = true, resultCount = 0, folderCount = 0)
        )
        assertEquals(
            SearchEmptyState.EMPTY,
            searchEmptyState(searching = false, searched = true, resultCount = 0, folderCount = 0)
        )
        assertEquals(
            SearchEmptyState.IDLE,
            searchEmptyState(searching = false, searched = false, resultCount = 0, folderCount = 0)
        )
        assertEquals(
            SearchEmptyState.RESULTS,
            searchEmptyState(searching = false, searched = true, resultCount = 0, folderCount = 2)
        )
    }

    @Test
    fun sortOnlyChangeIsNotASearch() {
        val sortedOnly = SearchFilters(
            sortField = FileSortField.NAME,
            sortDirection = SortDirection.ASCENDING
        )
        assertFalse(searchIsActive("", sortedOnly))
        assertTrue(searchIsActive("x", sortedOnly))
        assertTrue(searchIsActive("", SearchFilters(backedUpOnly = true)))
    }

    // Upstream 1.8: full file actions in search results.
    @Test
    fun searchResultsCarryFullFileActions() {
        val single = searchResultActions(
            selectionCount = 1, hasContainingFolder = true, canDownload = true
        )
        assertEquals(
            listOf(
                SearchResultAction.OPEN_FOLDER,
                SearchResultAction.RENAME,
                SearchResultAction.COPY,
                SearchResultAction.CUT,
                SearchResultAction.DOWNLOAD,
                SearchResultAction.SHARE,
                SearchResultAction.COPY_LINK,
                SearchResultAction.FAVORITE,
                SearchResultAction.OFFLINE,
                SearchResultAction.HIDE,
                SearchResultAction.ARCHIVE,
                SearchResultAction.PROPERTIES,
                SearchResultAction.TRASH
            ),
            single
        )
        val many = searchResultActions(
            selectionCount = 3, hasContainingFolder = false, canDownload = false
        )
        assertFalse(SearchResultAction.RENAME in many)
        assertFalse(SearchResultAction.OPEN_FOLDER in many)
        assertFalse(SearchResultAction.DOWNLOAD in many)
        assertTrue(SearchResultAction.CUT in many)
        assertTrue(SearchResultAction.TRASH in many)
        assertTrue(
            searchResultActions(0, hasContainingFolder = false, canDownload = true).isEmpty()
        )
    }

    // Note 50 / upstream 1.8 desktop: cache limit + old trash are
    // enforced on every platform start, from the user's own settings.
    @Test
    fun maintenancePlanEnforcesCacheLimitAndTrashAge() {
        val plan = storageMaintenancePlan(maxCacheSizeMb = 256, trashAutoClearDays = 30)
        assertEquals(256L * 1024 * 1024, plan.cacheLimitBytes)
        assertEquals(30, plan.trashAutoClearDays)
        val off = storageMaintenancePlan(maxCacheSizeMb = 0, trashAutoClearDays = 0)
        assertEquals(null, off.cacheLimitBytes)
        assertEquals(null, off.trashAutoClearDays)
        val negative = storageMaintenancePlan(maxCacheSizeMb = -5, trashAutoClearDays = -1)
        assertEquals(null, negative.cacheLimitBytes)
        assertEquals(null, negative.trashAutoClearDays)
    }

    // Note 50: emptying trash reports the measured count, and an
    // already-empty trash never claims a clear happened.
    @Test
    fun trashEmptyMessageIsHonest() {
        assertEquals("Trash is already empty.", honestTrashEmptyMessage(0))
        assertEquals(
            "Trash emptied · 1 item deleted permanently.",
            honestTrashEmptyMessage(1)
        )
        assertEquals(
            "Trash emptied · 42 items deleted permanently.",
            honestTrashEmptyMessage(42)
        )
    }
}
