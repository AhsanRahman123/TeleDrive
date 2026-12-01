package com.drdisagree.teledrive.presentation.gallery

import com.drdisagree.teledrive.domain.model.AlbumSortField
import com.drdisagree.teledrive.domain.model.FileSortField
import com.drdisagree.teledrive.domain.model.MediaAlbum
import com.drdisagree.teledrive.domain.model.SortDirection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * vc189 Note 46: Albums sort — five fields x both directions, item-count
 * ties, and the albums-scoped home of the ITEM_COUNT key.
 *
 * Fixture design: every field's primary key gives a distinct order, and
 * c/d tie on SIZE, DATE_MODIFIED and DATE_ADDED while a/b tie on
 * ITEM_COUNT, so the direction-independent secondary order (name, then
 * folderId) is exercised in both directions.
 */
class AlbumSortTest {

    private fun album(
        folderId: String,
        name: String,
        itemCount: Int,
        totalBytes: Long,
        latestAt: Long,
        latestAddedAt: Long
    ) = MediaAlbum(
        folderId = folderId,
        name = name,
        itemCount = itemCount,
        coverFileId = null,
        latestAt = latestAt,
        totalBytes = totalBytes,
        latestAddedAt = latestAddedAt
    )

    private val a = album("a", "bravo", itemCount = 5, totalBytes = 300, latestAt = 100, latestAddedAt = 50)
    private val b = album("b", "Alpha", itemCount = 5, totalBytes = 100, latestAt = 300, latestAddedAt = 10)
    private val c = album("c", "charlie", itemCount = 2, totalBytes = 200, latestAt = 200, latestAddedAt = 90)
    private val d = album("d", "delta", itemCount = 9, totalBytes = 200, latestAt = 200, latestAddedAt = 90)
    private val albums = listOf(d, a, c, b)

    private fun ids(field: AlbumSortField, direction: SortDirection): List<String?> =
        sortAlbums(albums, field, direction).map { it.folderId }

    @Test
    fun `albums sort set is exactly the five applicable fields`() {
        assertEquals(
            listOf(
                AlbumSortField.NAME,
                AlbumSortField.SIZE,
                AlbumSortField.DATE_MODIFIED,
                AlbumSortField.DATE_ADDED,
                AlbumSortField.ITEM_COUNT
            ),
            ALBUM_SORT_FIELDS
        )
    }

    @Test
    fun `item count is albums-scoped and does not pollute the file sort enum`() {
        assertFalse(FileSortField.entries.any { it.name == "ITEM_COUNT" })
    }

    @Test
    fun `name sorts case-insensitively in both directions`() {
        assertEquals(listOf("b", "a", "c", "d"), ids(AlbumSortField.NAME, SortDirection.ASCENDING))
        assertEquals(listOf("d", "c", "a", "b"), ids(AlbumSortField.NAME, SortDirection.DESCENDING))
    }

    @Test
    fun `size sorts by total bytes in both directions with name breaking ties`() {
        assertEquals(listOf("b", "c", "d", "a"), ids(AlbumSortField.SIZE, SortDirection.ASCENDING))
        assertEquals(listOf("a", "c", "d", "b"), ids(AlbumSortField.SIZE, SortDirection.DESCENDING))
    }

    @Test
    fun `date modified sorts by latest modification in both directions`() {
        assertEquals(
            listOf("a", "c", "d", "b"),
            ids(AlbumSortField.DATE_MODIFIED, SortDirection.ASCENDING)
        )
        assertEquals(
            listOf("b", "c", "d", "a"),
            ids(AlbumSortField.DATE_MODIFIED, SortDirection.DESCENDING)
        )
    }

    @Test
    fun `date added sorts by latest addition, distinct from date modified`() {
        assertEquals(
            listOf("b", "a", "c", "d"),
            ids(AlbumSortField.DATE_ADDED, SortDirection.ASCENDING)
        )
        assertEquals(
            listOf("c", "d", "a", "b"),
            ids(AlbumSortField.DATE_ADDED, SortDirection.DESCENDING)
        )
    }

    @Test
    fun `item count sorts by the tile count in both directions`() {
        assertEquals(
            listOf("c", "b", "a", "d"),
            ids(AlbumSortField.ITEM_COUNT, SortDirection.ASCENDING)
        )
        assertEquals(
            listOf("d", "b", "a", "c"),
            ids(AlbumSortField.ITEM_COUNT, SortDirection.DESCENDING)
        )
    }

    @Test
    fun `item count ties keep the name order in both directions`() {
        // a ("bravo") and b ("Alpha") both have 5 items: Alpha first either way.
        val asc = sortAlbums(albums, AlbumSortField.ITEM_COUNT, SortDirection.ASCENDING)
        val desc = sortAlbums(albums, AlbumSortField.ITEM_COUNT, SortDirection.DESCENDING)
        assertEquals(listOf("b", "a"), asc.filter { it.itemCount == 5 }.map { it.folderId })
        assertEquals(listOf("b", "a"), desc.filter { it.itemCount == 5 }.map { it.folderId })
    }

    @Test
    fun `folderId is the final tiebreak when names also tie`() {
        val first = album("f1", "Same", itemCount = 3, totalBytes = 1, latestAt = 1, latestAddedAt = 1)
        val second = album("f2", "same", itemCount = 3, totalBytes = 1, latestAt = 1, latestAddedAt = 1)
        AlbumSortField.entries.forEach { field ->
            SortDirection.entries.forEach { direction ->
                assertEquals(
                    listOf("f1", "f2"),
                    sortAlbums(listOf(second, first), field, direction).map { it.folderId }
                )
            }
        }
    }

    @Test
    fun `choosing a field keeps the current direction`() {
        assertEquals(
            AlbumSortField.ITEM_COUNT to SortDirection.DESCENDING,
            albumSortFieldSelection(SortDirection.DESCENDING, AlbumSortField.ITEM_COUNT)
        )
        assertEquals(
            AlbumSortField.NAME to SortDirection.ASCENDING,
            albumSortFieldSelection(SortDirection.ASCENDING, AlbumSortField.NAME)
        )
    }

    @Test
    fun `choosing a direction keeps the current field`() {
        assertEquals(
            AlbumSortField.SIZE to SortDirection.ASCENDING,
            albumSortDirectionSelection(AlbumSortField.SIZE, SortDirection.ASCENDING)
        )
        assertEquals(
            AlbumSortField.DATE_ADDED to SortDirection.DESCENDING,
            albumSortDirectionSelection(AlbumSortField.DATE_ADDED, SortDirection.DESCENDING)
        )
    }

    @Test
    fun `every albums sort field has a distinct label`() {
        val labels = AlbumSortField.entries.map(::albumSortFieldLabelRes)
        assertEquals(AlbumSortField.entries.size, labels.toSet().size)
    }

    @Test
    fun `stored file sort seeds the albums sort, file-only fields fall back to date modified`() {
        assertEquals(AlbumSortField.NAME, AlbumSortField.fromFileSortField(FileSortField.NAME))
        assertEquals(AlbumSortField.SIZE, AlbumSortField.fromFileSortField(FileSortField.SIZE))
        assertEquals(
            AlbumSortField.DATE_MODIFIED,
            AlbumSortField.fromFileSortField(FileSortField.DATE_MODIFIED)
        )
        assertEquals(
            AlbumSortField.DATE_ADDED,
            AlbumSortField.fromFileSortField(FileSortField.DATE_ADDED)
        )
        assertEquals(
            AlbumSortField.DATE_MODIFIED,
            AlbumSortField.fromFileSortField(FileSortField.TYPE)
        )
        assertEquals(
            AlbumSortField.DATE_MODIFIED,
            AlbumSortField.fromFileSortField(FileSortField.BACKUP_STATUS)
        )
        assertEquals(
            AlbumSortField.DATE_MODIFIED,
            AlbumSortField.fromFileSortField(FileSortField.DURATION)
        )
    }
}
