package com.drdisagree.teledrive.presentation.gallery

import androidx.lifecycle.SavedStateHandle
import androidx.navigation.toRoute
import com.drdisagree.teledrive.core.files.FileKind
import com.drdisagree.teledrive.domain.model.FileCategory
import com.drdisagree.teledrive.domain.model.FileSortField
import com.drdisagree.teledrive.domain.model.SortDirection
import com.drdisagree.teledrive.presentation.navigation.Route
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc265: Albums/Audio false-empty. GalleryViewModel parses both folder
 * routes from one SavedStateHandle. When GalleryAlbum and
 * GalleryAudioFolder shared argument names (folderId/title), BOTH parses
 * succeeded on either entry: an album entry also read as an audio folder
 * (media spec forced AUDIO-only, photos/videos vanished) and an audio
 * entry also read as an album (tab stuck ALL, "No media / Photos and
 * videos appear here" over a song folder, Play all/Shuffle dead).
 * Distinct argument names make the wrong parse fail.
 */
class GalleryRouteSeparationTest {

    @Test
    fun `album entry does not parse as audio folder`() {
        val handle = SavedStateHandle(
            mapOf<String, Any?>("folderId" to "mixed", "title" to "Mixed")
        )
        val album = runCatching { handle.toRoute<Route.GalleryAlbum>() }.getOrNull()
        val audio = runCatching { handle.toRoute<Route.GalleryAudioFolder>() }.getOrNull()
        assertEquals("mixed", album?.folderId)
        assertNull("album entry must not read as audio folder", audio)
    }

    @Test
    fun `audio entry does not parse as album`() {
        val handle = SavedStateHandle(
            mapOf<String, Any?>("audioFolderId" to ".adult-id", "audioTitle" to ".adult")
        )
        val audio = runCatching { handle.toRoute<Route.GalleryAudioFolder>() }.getOrNull()
        val album = runCatching { handle.toRoute<Route.GalleryAlbum>() }.getOrNull()
        assertEquals(".adult-id", audio?.audioFolderId)
        assertNull("audio entry must not read as album", album)
    }

    @Test
    fun `audio search queue is global songs only`() {
        val seq = audioSearchSequence(
            "blue", FileSortField.NAME, SortDirection.ASCENDING, shuffle = false
        )
        assertNull(seq.folderId)
        assertFalse(seq.filterByFolder)
        assertEquals("blue", seq.nameQuery)
        assertEquals(listOf(FileCategory.AUDIO), seq.categories)
        assertEquals(FileKind.AUDIO, seq.kind)
        assertFalse(seq.showHidden)
    }

    @Test
    fun `audio folder queue stays in folder and includes hidden contents`() {
        // Bug-hunt H4: hidden contents show only because the
        // explicitly opened folder itself is hidden (dot folder).
        val seq = audioFolderSequence(
            folderId = ".adult-id",
            sortField = FileSortField.NAME,
            sortDirection = SortDirection.ASCENDING,
            nameQuery = null,
            shuffle = false,
            subtree = false,
            showHidden = true,
            showArchived = false
        )
        assertEquals(".adult-id", seq.folderId)
        assertTrue(seq.filterByFolder)
        assertEquals(listOf(FileCategory.AUDIO), seq.categories)
        assertEquals(FileKind.AUDIO, seq.kind)
        assertTrue("explicitly opened dot folder queue shows its songs", seq.showHidden)
        assertFalse("hidden folder does not unhide archived", seq.showArchived)
        // Route round-trip carries the hidden scope to PreviewViewModel.
        val route = seq.routeFor("song1")
        assertTrue(route.showHidden)
        assertEquals(".adult-id", route.folderId)
        // A NORMAL folder's queue excludes hidden/archived exactly
        // as before this round (Albums/Audio listings unchanged).
        val normal = audioFolderSequence(
            folderId = "rock",
            sortField = FileSortField.NAME,
            sortDirection = SortDirection.ASCENDING,
            nameQuery = null,
            shuffle = false,
            subtree = false
        )
        assertFalse(normal.showHidden)
        assertFalse(normal.showArchived)
    }
}
