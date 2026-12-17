package com.drdisagree.teledrive.presentation

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc244 fault 7: on touch platforms the container drag-select owns the
 * long-press (it paints the range from the anchor's selected state),
 * so a row's own unguarded onLongClick toggle raced it and could
 * invert the gesture. Files and Gallery already guard with
 * `if (!touchRangeSelection)`; Search, Collection, Trash and Recent
 * were the surfaces that did not.
 *
 * The real screens need a Koin graph and their ViewModels to compose,
 * so this source half locks every production row on the four screens
 * to the exact guarded form (a future unguarded toggle, or a dropped
 * declaration, fails here) and runs in the Android unit gate; the
 * pointer half over the real rememberDragSelect lives in
 * ui desktopTest (Vc244LongPressGuardTest), following
 * AlbumSelectionPointerTest's precedent.
 */
class Vc244LongPressGuardSourceTest {

    private fun source(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir")).absoluteFile
        while (dir != null) {
            val candidate = File(dir, relative)
            if (candidate.isFile) return candidate.readText()
            dir = dir.parentFile
        }
        error("source not found walking up from user.dir: $relative")
    }

    private fun screenSource(name: String): String = source(
        "ui/src/jvmCommonMain/kotlin/com/drdisagree/teledrive/presentation/$name"
    )

    private fun assertGuarded(screen: String, vararg guardedSnippets: String) {
        val text = screenSource(screen)
        assertTrue(
            "$screen declares touchRangeSelection verbatim",
            text.contains(
                "val touchRangeSelection = " +
                    "LocalPlatformCapabilities.current.supportsTouchSelectionActionBar"
            )
        )
        assertTrue(
            "$screen imports LocalPlatformCapabilities",
            text.contains(
                "import com.drdisagree.teledrive.presentation.platform.LocalPlatformCapabilities"
            )
        )
        for (snippet in guardedSnippets) {
            assertTrue("$screen contains guarded row: $snippet", text.contains(snippet))
        }
        assertFalse(
            "$screen has no unguarded onLongClick toggle",
            Regex("""onLongClick\s*=\s*\{\s*viewModel\.toggle""").containsMatchIn(text)
        )
    }

    @Test
    fun searchCollectionTrashAndRecentRowsGuardTheLongPressToggle() {
        assertGuarded(
            "search/SearchScreen.kt",
            "onLongClick = { if (!touchRangeSelection) viewModel.toggleSelection(file.id) }"
        )
        assertGuarded(
            "collection/CollectionScreen.kt",
            "onLongClick = { if (!touchRangeSelection) viewModel.toggleFolderSelection(folder.id) }",
            "onLongClick = { if (!touchRangeSelection) viewModel.toggleSelection(file.id) }"
        )
        assertGuarded(
            "recent/RecentScreen.kt",
            "onLongClick = { if (!touchRangeSelection) viewModel.toggleSelection(item.file.id) }"
        )
        val trash = screenSource("trash/TrashScreen.kt")
        assertTrue(
            "trash declares touchRangeSelection verbatim",
            trash.contains(
                "val touchRangeSelection = " +
                    "LocalPlatformCapabilities.current.supportsTouchSelectionActionBar"
            )
        )
        assertTrue(
            "trash row toggle is guarded",
            trash.contains("if (!touchRangeSelection && row.selectable)")
        )
        assertFalse(
            "trash has no unguarded selectable toggle",
            Regex("""onLongClick\s*=\s*\{\s*if \(row\.selectable\)""").containsMatchIn(trash)
        )
    }

    @Test
    fun searchCategoryComesFromTheRouteInTheViewModelNotAScreenEffect() {
        val screen = screenSource("search/SearchScreen.kt")
        assertFalse("SearchScreen drops initialCategory", screen.contains("initialCategory"))
        val navHost = screenSource("navigation/AppNavHost.kt")
        assertFalse("AppNavHost stops passing initialCategory", navHost.contains("initialCategory"))
        val viewModel = screenSource("search/SearchViewModel.kt")
        assertTrue(
            "SearchViewModel parses Route.Search from SavedStateHandle",
            viewModel.contains("savedStateHandle.toRoute<Route.Search>()")
        )
    }

    @Test
    fun galleryFavoritesEmptyStateNamesFavoritesNotTheMediaSection() {
        val gallery = screenSource("gallery/GalleryScreen.kt")
        assertTrue(
            "favorites filter gets its own empty copy",
            gallery.contains("state.filters.favoritesOnly") &&
                gallery.contains("Res.string.gallery_no_favorite_media")
        )
    }
}
