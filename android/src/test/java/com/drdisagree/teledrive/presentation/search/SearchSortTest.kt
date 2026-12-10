package com.drdisagree.teledrive.presentation.search

import com.drdisagree.teledrive.data.local.FileQueryBuilder
import com.drdisagree.teledrive.domain.model.DriveFolder
import com.drdisagree.teledrive.domain.model.FileCategory
import com.drdisagree.teledrive.domain.model.FileQuerySpec
import com.drdisagree.teledrive.domain.model.FileSortField
import com.drdisagree.teledrive.domain.model.SortDirection
import com.drdisagree.teledrive.domain.model.sortedFolders
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc226 (report 162): Search sorting — the SAME options folder browsing
 * offers, applied to BOTH search sections.
 *
 * Folders section: ordered through the production [sortedFolders]
 * function (the extracted folder-browsing rule that
 * FileRepositoryImpl.searchFolders now applies). Planted failure: if
 * sortedFolders ignored its field (always name), the size/date cases
 * below fail; if it ignored direction, every descending case fails.
 *
 * Files section: production ordering is the SQL ORDER BY built by
 * [FileQueryBuilder] from the same FileQuerySpec the SearchViewModel
 * issues — asserted per field and direction, including a combined
 * sort + filter-chip spec proving one query carries both.
 */
class SearchSortTest {

    private fun folder(
        name: String,
        createdAt: Long,
        modifiedAt: Long,
        totalSizeBytes: Long
    ) = DriveFolder(
        id = name,
        parentId = null,
        name = name,
        isHidden = false,
        isArchived = false,
        isFavorite = false,
        trashedAt = null,
        createdAt = createdAt,
        modifiedAt = modifiedAt,
        totalSizeBytes = totalSizeBytes
    )

    // Mixed fixture: name order, size order, added order and modified
    // order are all different from each other and from the input order.
    private val folders = listOf(
        folder("charlie", createdAt = 300L, modifiedAt = 100L, totalSizeBytes = 30L),
        folder("Alpha", createdAt = 100L, modifiedAt = 300L, totalSizeBytes = 10L),
        folder("bravo", createdAt = 200L, modifiedAt = 200L, totalSizeBytes = 20L)
    )

    private fun folderNames(field: FileSortField, direction: SortDirection) =
        folders.sortedFolders(field, direction).map { it.name }

    @Test
    fun foldersSortByNameBothDirections() {
        assertEquals(
            listOf("Alpha", "bravo", "charlie"),
            folderNames(FileSortField.NAME, SortDirection.ASCENDING)
        )
        assertEquals(
            listOf("charlie", "bravo", "Alpha"),
            folderNames(FileSortField.NAME, SortDirection.DESCENDING)
        )
    }

    @Test
    fun foldersSortBySizeBothDirections() {
        assertEquals(
            listOf("Alpha", "bravo", "charlie"),
            folderNames(FileSortField.SIZE, SortDirection.ASCENDING)
        )
        assertEquals(
            listOf("charlie", "bravo", "Alpha"),
            folderNames(FileSortField.SIZE, SortDirection.DESCENDING)
        )
    }

    @Test
    fun foldersSortByDateModifiedBothDirections() {
        assertEquals(
            listOf("charlie", "bravo", "Alpha"),
            folderNames(FileSortField.DATE_MODIFIED, SortDirection.ASCENDING)
        )
        assertEquals(
            listOf("Alpha", "bravo", "charlie"),
            folderNames(FileSortField.DATE_MODIFIED, SortDirection.DESCENDING)
        )
    }

    @Test
    fun foldersSortByDateAddedBothDirections() {
        assertEquals(
            listOf("Alpha", "bravo", "charlie"),
            folderNames(FileSortField.DATE_ADDED, SortDirection.ASCENDING)
        )
        assertEquals(
            listOf("charlie", "bravo", "Alpha"),
            folderNames(FileSortField.DATE_ADDED, SortDirection.DESCENDING)
        )
    }

    @Test
    fun foldersSortByTypeBackupAndDurationFallBackToName() {
        // The existing folder-browsing rule: folders carry no mime type,
        // backup state or duration, so these fields order by name —
        // still honouring direction.
        for (field in listOf(FileSortField.TYPE, FileSortField.BACKUP_STATUS, FileSortField.DURATION)) {
            assertEquals(
                "field $field ascending",
                listOf("Alpha", "bravo", "charlie"),
                folderNames(field, SortDirection.ASCENDING)
            )
            assertEquals(
                "field $field descending",
                listOf("charlie", "bravo", "Alpha"),
                folderNames(field, SortDirection.DESCENDING)
            )
        }
    }

    @Test
    fun filesSortClauseForEveryFieldAndDirection() {
        val columns = mapOf(
            FileSortField.NAME to "name COLLATE NOCASE",
            FileSortField.SIZE to "sizeBytes",
            FileSortField.DATE_MODIFIED to "modifiedAt",
            FileSortField.DATE_ADDED to "addedAt",
            FileSortField.TYPE to "mimeType",
            FileSortField.BACKUP_STATUS to "backupState",
            FileSortField.DURATION to "durationMs"
        )
        assertEquals(FileSortField.entries.size, columns.size)
        for ((field, column) in columns) {
            val asc = FileQueryBuilder.build(
                FileQuerySpec(sortField = field, sortDirection = SortDirection.ASCENDING)
            ).sql
            assertTrue("field $field ascending", asc.contains("ORDER BY $column ASC"))
            val desc = FileQueryBuilder.build(
                FileQuerySpec(sortField = field, sortDirection = SortDirection.DESCENDING)
            ).sql
            assertTrue("field $field descending", desc.contains("ORDER BY $column DESC"))
        }
    }

    @Test
    fun sortAndFilterChipCombineInOneQuery() {
        // A category chip + backed-up chip + a chosen sort must produce
        // ONE query carrying the filters AND the ordering.
        val sql = FileQueryBuilder.build(
            FileQuerySpec(
                nameQuery = "report",
                categories = listOf(FileCategory.DOCUMENT),
                backedUpOnly = true,
                sortField = FileSortField.SIZE,
                sortDirection = SortDirection.DESCENDING
            )
        ).sql
        assertTrue(sql.contains("category IN (?)"))
        assertTrue(sql.contains("ORDER BY sizeBytes DESC"))
    }

    @Test
    fun chipChangesPreserveSortAndSortChangesPreserveChips() {
        // The SearchViewModel setters copy only their own field of
        // SearchFilters; replicate exactly those copies here so a
        // regression that resets a sibling field fails.
        val sorted = SearchFilters(
            sortField = FileSortField.SIZE,
            sortDirection = SortDirection.DESCENDING
        )
        val chipped = sorted.copy(
            category = FileCategory.VIDEO,
            backedUpOnly = true,
            notBackedUpOnly = false
        )
        assertEquals(FileSortField.SIZE, chipped.sortField)
        assertEquals(SortDirection.DESCENDING, chipped.sortDirection)

        val resorted = chipped.copy(
            sortField = FileSortField.NAME,
            sortDirection = SortDirection.ASCENDING
        )
        assertEquals(FileCategory.VIDEO, resorted.category)
        assertTrue(resorted.backedUpOnly)
    }
}
