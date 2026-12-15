package com.drdisagree.teledrive.presentation.preview

import com.drdisagree.teledrive.core.files.FileKind
import com.drdisagree.teledrive.domain.model.BackupState
import com.drdisagree.teledrive.domain.model.DriveFile
import com.drdisagree.teledrive.domain.model.FileCategory
import com.drdisagree.teledrive.presentation.gallery.GalleryMediaType
import com.drdisagree.teledrive.presentation.gallery.GalleryTab
import com.drdisagree.teledrive.presentation.gallery.galleryQueueCategories
import com.drdisagree.teledrive.presentation.navigation.Route
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc238 slice B item 6: entry-path table over one mixed folder fixture.
 * Every route that opens the viewer must walk exactly the listing it came
 * from; scope-losing routes (mini/floating/notification/Transfers bare
 * route) fail closed instead of open.
 */
class QueueScopeTruthTest {

    private val mixed = listOf(
        file("img1", FileCategory.IMAGE, "a.jpg"),
        file("vid1", FileCategory.VIDEO, "b.mp4"),
        file("aud1", FileCategory.AUDIO, "c.mp3"),
        file("doc1", FileCategory.DOCUMENT, "d.pdf"),
        file("vid2", FileCategory.VIDEO, "e.mp4"),
        file("img2", FileCategory.IMAGE, "f.jpg"),
        file("arc1", FileCategory.ARCHIVE, "g.zip")
    )

    private fun ids(files: List<DriveFile>) = files.map { it.id }

    @Test
    fun `bare route media target scopes to its category in the folder`() {
        // Transfers / notification / mini-player reopen with no sequence:
        // a video must never walk onto audio, image or document neighbours.
        assertEquals(
            listOf("vid1", "vid2"),
            ids(enforceQueueScope(mixed, "vid1", null, bareRouteQueueCategories(FileCategory.VIDEO)))
        )
        assertEquals(
            listOf("aud1"),
            ids(enforceQueueScope(mixed, "aud1", null, bareRouteQueueCategories(FileCategory.AUDIO)))
        )
        assertEquals(
            listOf("img1", "img2"),
            ids(enforceQueueScope(mixed, "img1", null, bareRouteQueueCategories(FileCategory.IMAGE)))
        )
    }

    @Test
    fun `bare route non-media target stays mixed as its folder listing`() {
        assertEquals(
            ids(mixed),
            ids(enforceQueueScope(mixed, "doc1", null, bareRouteQueueCategories(FileCategory.DOCUMENT)))
        )
        assertEquals(
            ids(mixed),
            ids(enforceQueueScope(mixed, "arc1", null, bareRouteQueueCategories(FileCategory.ARCHIVE)))
        )
    }

    @Test
    fun `bare route detection separates scope-losing routes from listing routes`() {
        assertTrue(isBarePreviewRoute(Route.Preview(fileId = "vid1")))
        // Files mixed listing: sort is always carried, queue stays mixed.
        assertFalse(
            isBarePreviewRoute(
                PreviewSequence(folderId = "f", filterByFolder = true).routeFor("vid1")
            )
        )
        // Gallery Videos: categories carried.
        assertFalse(
            isBarePreviewRoute(
                PreviewSequence(categories = listOf(FileCategory.VIDEO)).routeFor("vid1")
            )
        )
        // Home/Search/Recent ordered ids carried.
        assertFalse(
            isBarePreviewRoute(
                PreviewSequence(orderedFileIds = listOf("vid1", "vid2")).routeFor("vid1")
            )
        )
        // Collections/Favorites: sort + flag carried, mixed-as-listing.
        assertFalse(
            isBarePreviewRoute(PreviewSequence(favoritesOnly = true).routeFor("vid1"))
        )
    }

    @Test
    fun `album All queue equals the listing image plus video, never audio`() {
        assertEquals(
            listOf(FileCategory.IMAGE, FileCategory.VIDEO),
            galleryQueueCategories(GalleryTab.ALL, GalleryMediaType.ALL, isAlbumView = true)
        )
        // A media-type chip inside the album still narrows to that type.
        assertEquals(
            listOf(FileCategory.AUDIO),
            galleryQueueCategories(GalleryTab.ALL, GalleryMediaType.AUDIO, isAlbumView = true)
        )
        assertEquals(
            listOf(FileCategory.VIDEO),
            galleryQueueCategories(GalleryTab.VIDEOS, GalleryMediaType.ALL, isAlbumView = false)
        )
    }

    @Test
    fun `files mixed stays mixed and files kind filter binds`() {
        assertEquals(ids(mixed), ids(enforceQueueScope(mixed, "vid1", null, emptyList())))
        assertEquals(
            listOf("vid1", "vid2"),
            ids(enforceQueueScope(mixed, "vid1", FileKind.VIDEO, emptyList()))
        )
        assertEquals(
            listOf("doc1"),
            ids(enforceQueueScope(mixed, "doc1", FileKind.PDF, emptyList()))
        )
    }

    @Test
    fun `original sequence is carried through park and reopen`() {
        PreviewQueueMemory.clear()
        // Opened from Gallery Videos: the queue is videos only.
        PreviewQueueMemory.remember(listOf("vid1", "vid2"))
        val reopened = PreviewQueueMemory.recall("vid2")
        assertEquals(listOf("vid1", "vid2"), reopened?.orderedFileIds)
        // The reopened route walks exactly those ids, nothing wider.
        assertEquals("vid1\nvid2", reopened?.routeFor("vid2")?.orderedFileIds)
        // A file outside the remembered queue gets no invented sequence:
        // it falls back to the fail-closed bare route.
        assertNull(PreviewQueueMemory.recall("aud1"))
        PreviewQueueMemory.clear()
        assertNull(PreviewQueueMemory.recall("vid1"))
    }

    @Test
    fun `home and search ordered ids are exactly the shown ids`() {
        val shown = listOf("vid2", "img1", "aud1")
        val route = PreviewSequence(orderedFileIds = shown).routeFor("img1")
        assertEquals(shown.joinToString("\n"), route.orderedFileIds)
    }

    private fun file(id: String, category: FileCategory, name: String) = DriveFile(
        id = id,
        folderId = "folder",
        name = name,
        sizeBytes = 1L,
        mimeType = when (category) {
            FileCategory.IMAGE -> "image/jpeg"
            FileCategory.VIDEO -> "video/mp4"
            FileCategory.AUDIO -> "audio/mpeg"
            FileCategory.DOCUMENT -> "application/pdf"
            FileCategory.ARCHIVE -> "application/zip"
            FileCategory.OTHER -> "application/octet-stream"
        },
        category = category,
        localPath = null,
        contentHash = null,
        chatId = null,
        messageId = null,
        remoteFileId = null,
        remoteUniqueId = null,
        backupState = BackupState.NONE,
        isHidden = false,
        isArchived = false,
        isFavorite = false,
        isEncrypted = false,
        width = null,
        height = null,
        durationMs = null,
        trashedAt = null,
        createdAt = 0L,
        modifiedAt = 0L,
        addedAt = 0L
    )
}
