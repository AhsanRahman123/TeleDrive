package com.drdisagree.teledrive.presentation.gallery

import com.drdisagree.teledrive.core.files.FileKind
import com.drdisagree.teledrive.domain.model.AlbumSortField
import com.drdisagree.teledrive.domain.model.DriveFolder
import com.drdisagree.teledrive.domain.model.FileCategory
import com.drdisagree.teledrive.domain.model.FileSortField
import com.drdisagree.teledrive.domain.model.MediaAlbum
import com.drdisagree.teledrive.domain.model.SortDirection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc263 Gallery Audio Folders: tree/prune/subtree reconciliation, root-audio
 * pinning, flat folder search, and the single queue-sequence builder.
 * Exclusions (trashed/hidden/archived/other-drive) are inherited from the
 * observeAlbums(categories=[AUDIO]) aggregate and proven at the DAO layer;
 * here a folder whose aggregate row is absent (e.g. its last song was
 * trashed) must vanish from the tree entirely.
 */
class AudioFoldersTest {

    private fun folder(id: String, parentId: String?, name: String) = DriveFolder(
        id = id, parentId = parentId, name = name,
        isHidden = false, isArchived = false, isFavorite = false,
        trashedAt = null, createdAt = 0, modifiedAt = 0
    )

    private fun album(folderId: String?, name: String?, count: Int, latest: Long = 0) =
        MediaAlbum(
            folderId = folderId, name = name, itemCount = count,
            coverFileId = "cover-$folderId", latestAt = latest,
            totalBytes = count * 100L, latestAddedAt = latest
        )

    // Music(2 direct) > Rock(3) > Live(4); Music > Jazz(1); Empty branch
    // Photos>2024 has no audio; root audio 5.
    private val folders = listOf(
        folder("music", null, "Music"),
        folder("rock", "music", "Rock"),
        folder("live", "rock", "Live"),
        folder("jazz", "music", "Jazz"),
        folder("photos", null, "Photos"),
        folder("y2024", "photos", "2024"),
        folder("solo", null, "Solo")
    )
    private val albums = listOf(
        album(null, null, 5),
        album("music", "Music", 2),
        album("rock", "Rock", 3),
        album("live", "Live", 4),
        album("jazz", "Jazz", 1),
        album("solo", "Solo", 7)
    )

    @Test
    fun `roots are top-level audio branches with drive root pinned first`() {
        val tree = buildAudioFolderTree(albums, folders)
        assertEquals(
            listOf(null, "music", "solo"),
            tree.roots.map { it.folderId }
        )
        assertTrue(tree.roots.first().isDriveRoot)
        assertEquals(5, tree.roots.first().directCount)
        assertEquals(5, tree.roots.first().subtreeCount)
    }

    @Test
    fun `branches without audio are pruned`() {
        val tree = buildAudioFolderTree(albums, folders)
        assertNull(tree.byId["photos"])
        assertNull(tree.byId["y2024"])
    }

    @Test
    fun `subtree counts reconcile direct plus child subtrees`() {
        val tree = buildAudioFolderTree(albums, folders)
        for (node in tree.byId.values) {
            val childSum = node.childIds.sumOf { tree.byId.getValue(it).subtreeCount }
            assertEquals(
                "node ${node.folderId}",
                node.directCount + childSum, node.subtreeCount
            )
        }
        assertEquals(10, tree.byId.getValue("music").subtreeCount)
        assertEquals(7, tree.byId.getValue("rock").subtreeCount)
        // Root audio is never folded into a real folder.
        assertEquals(22, tree.roots.sumOf { it.subtreeCount })
    }

    @Test
    fun `ancestor without direct audio still appears as a branch`() {
        val tree = buildAudioFolderTree(
            albums.filter { it.folderId != "music" }, folders
        )
        val music = tree.byId.getValue("music")
        assertEquals(0, music.directCount)
        assertEquals(8, music.subtreeCount)
        assertEquals(listOf("jazz", "rock"), music.childIds.sorted())
    }

    @Test
    fun `folder whose aggregate row vanished leaves the tree`() {
        // Trashing Live's last song removes its aggregate row upstream.
        val tree = buildAudioFolderTree(
            albums.filter { it.folderId != "live" }, folders
        )
        assertNull(tree.byId["live"])
        assertEquals(3, tree.byId.getValue("rock").subtreeCount)
    }

    @Test
    fun `path labels are always present and breadcrumbs walk ancestors`() {
        val tree = buildAudioFolderTree(albums, folders)
        assertEquals("Drive root", tree.byId.getValue("music").parentPathLabel)
        assertEquals("Music / Rock", tree.byId.getValue("live").parentPathLabel)
        assertEquals(
            listOf("music", "rock", "live"),
            tree.breadcrumb("live").map { it.folderId }
        )
        assertEquals(emptyList<String>(), tree.breadcrumb(null).map { it.folderId })
    }

    @Test
    fun `flat search jumps to deep folders by name at any depth`() {
        val tree = buildAudioFolderTree(albums, folders)
        val hits = tree.search("live")
        assertEquals(listOf("live"), hits.map { it.folderId })
        assertEquals(4, hits.single().directCount)
        assertTrue(tree.search("nope").isEmpty())
        assertTrue(tree.search("  ").isEmpty())
    }

    @Test
    fun `sort orders siblings but drive root stays pinned`() {
        val tree = buildAudioFolderTree(albums, folders)
        val byCount = sortAudioFolderNodes(
            tree.roots, AlbumSortField.ITEM_COUNT, SortDirection.DESCENDING
        )
        assertEquals(null, byCount.first().folderId)
        assertEquals(listOf("music", "solo"), byCount.drop(1).map { it.folderId })
        val byName = sortAudioFolderNodes(
            tree.roots, AlbumSortField.NAME, SortDirection.ASCENDING
        )
        assertEquals(listOf(null, "music", "solo"), byName.map { it.folderId })
    }

    @Test
    fun `undecorated first paint carries direct counts only`() {
        val tree = buildAudioFolderTree(albums, folders, decorateSubtree = false)
        assertEquals(2, tree.byId.getValue("music").subtreeCount)
        assertFalse(tree.decorated)
    }

    @Test
    fun `sequence builder scopes queue to folder audio only`() {
        val seq = audioFolderSequence(
            folderId = "rock",
            sortField = FileSortField.NAME,
            sortDirection = SortDirection.ASCENDING,
            nameQuery = null,
            shuffle = false,
            subtree = false
        )
        assertEquals("rock", seq.folderId)
        assertTrue(seq.filterByFolder)
        assertEquals(listOf(FileCategory.AUDIO), seq.categories)
        assertEquals(FileKind.AUDIO, seq.kind)
        assertFalse(seq.folderSubtree)
        assertFalse(seq.shuffleQueue)
    }

    @Test
    fun `subtree and shuffle only when explicitly requested`() {
        val seq = audioFolderSequence(
            folderId = null,
            sortField = FileSortField.DATE_MODIFIED,
            sortDirection = SortDirection.DESCENDING,
            nameQuery = "live",
            shuffle = true,
            subtree = true
        )
        assertNull(seq.folderId)
        assertTrue(seq.filterByFolder)
        assertTrue(seq.folderSubtree)
        assertTrue(seq.shuffleQueue)
        assertEquals("live", seq.nameQuery)
        assertEquals(listOf(FileCategory.AUDIO), seq.categories)
        assertEquals(FileKind.AUDIO, seq.kind)
    }

    @Test
    fun `albums queue never includes audio`() {
        // Pranto 2026-12-24: Albums is viewing photos/videos only; a mixed
        // folder opened from Albums shows photos/videos, never audio.
        assertEquals(
            listOf(FileCategory.IMAGE, FileCategory.VIDEO),
            galleryQueueCategories(GalleryTab.ALBUMS, GalleryMediaType.ALL, true)
        )
        assertEquals(
            listOf(FileCategory.IMAGE, FileCategory.VIDEO),
            galleryQueueCategories(GalleryTab.ALL, GalleryMediaType.AUDIO, true)
        )
        assertEquals(
            listOf(FileCategory.AUDIO),
            galleryQueueCategories(GalleryTab.AUDIO, GalleryMediaType.ALL, false)
        )
    }

    @Test
    fun `large library tree build stays linear and fast`() {
        // Fixture scale: 12,540 folders; audio in every 10th leaf.
        val manyFolders = (0 until 12_540).map { i ->
            folder("f$i", if (i == 0) null else "f${(i - 1) / 4}", "Folder $i")
        }
        val manyAlbums = (0 until 12_540 step 10).map { i ->
            album("f$i", "Folder $i", 3)
        }
        val started = System.nanoTime()
        val tree = buildAudioFolderTree(manyAlbums, manyFolders)
        val elapsedMs = (System.nanoTime() - started) / 1_000_000
        assertTrue("tree build ${elapsedMs}ms", elapsedMs < 500)
        val root = tree.roots.single()
        assertEquals(manyAlbums.size * 3, root.subtreeCount)
    }
}
