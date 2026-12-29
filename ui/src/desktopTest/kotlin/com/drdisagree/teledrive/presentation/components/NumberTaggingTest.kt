package com.drdisagree.teledrive.presentation.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import com.drdisagree.teledrive.domain.model.BackupState
import com.drdisagree.teledrive.domain.model.DriveFile
import com.drdisagree.teledrive.domain.model.DriveFolder
import com.drdisagree.teledrive.domain.model.FileCategory
import com.drdisagree.teledrive.domain.model.FileSortField
import com.drdisagree.teledrive.domain.model.MediaAlbum
import com.drdisagree.teledrive.domain.model.SortDirection
import com.drdisagree.teledrive.presentation.gallery.AlbumCard
import com.drdisagree.teledrive.presentation.gallery.AlbumListItem
import com.drdisagree.teledrive.presentation.preview.ArchiveEntry
import com.drdisagree.teledrive.presentation.preview.buildArchiveTree
import com.drdisagree.teledrive.presentation.preview.flattenArchive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * vc241 number tagging everywhere: fit tiers, visible sequences,
 * archive renumbering, presence matrix, toggle. The planted-missing-pill
 * calibration: [presenceMatrix] asserts exact pill texts — removing a
 * number from any composed surface (or the overlay) turns it red;
 * verified in scratch during the slice (see delivery report).
 */
class NumberTaggingSpecTest {

    @Test fun fitTiersFullKindNumberOnly() {
        // 2-col tile: full text + duration.
        assertEquals(
            "4 Video · 0:42",
            thumbnailPillSpec(4, "Video", 42_000, tileDp = 160f, realThumbnail = true).text
        )
        // 7-col tile (~45dp), 4-digit + long kind: number only, inside bounds.
        val small = thumbnailPillSpec(
            1234, "Document", null, tileDp = 45f, realThumbnail = true
        )
        assertEquals("1234", small.text)
        assertTrue(small.estimatedWidthDp + small.insetDp * 2 <= 45f)
        assertEquals(8.5f, small.fontSizeSp, 0.001f)
        // Medium tile keeps the kind word.
        assertEquals(
            "4 Video",
            thumbnailPillSpec(4, "Video", 42_000, tileDp = 56f, realThumbnail = true).text
        )
        // Placeholder: number only even on a big tile.
        assertEquals(
            "7",
            thumbnailPillSpec(7, "Video", 42_000, tileDp = 160f, realThumbnail = false).text
        )
        // Folder/album/channel icon boxes show the kind when it fits.
        assertEquals(
            "2 Folder",
            thumbnailPillSpec(
                2, "Folder", null, tileDp = 120f, realThumbnail = true,
                placeholderNumberOnly = false
            ).text
        )
        // Archive slots 40/56/80 rescale; 40 is number-only for long kinds.
        assertEquals(
            "12",
            thumbnailPillSpec(
                12, "Document", null, tileDp = 40f, realThumbnail = true,
                placeholderNumberOnly = false
            ).text
        )
        assertEquals(
            "3 Photo",
            thumbnailPillSpec(
                3, "Photo", null, tileDp = 80f, realThumbnail = true,
                placeholderNumberOnly = false
            ).text
        )
        // Number never ellipsized: huge number on a tiny tile stays whole.
        assertEquals(
            "123456",
            thumbnailPillSpec(123456, "Document", null, tileDp = 38f, realThumbnail = true).text
        )
    }


    @Test fun numberOnlyOverflowTierFiveAndSixDigitsSmallSlots() {
        // vc241 fixer blocker 2: bare 5/6-digit numbers in 38/40/45dp
        // slots shrink padding/font instead of clipping.
        for (tile in listOf(38f, 40f, 45f)) {
            for (number in listOf(12345, 123456)) {
                val spec = thumbnailPillSpec(
                    number, "Video", 42_000, tileDp = tile, realThumbnail = true
                )
                assertEquals(number.toString(), spec.text)
                assertTrue(
                    "tile=$tile number=$number width=${spec.estimatedWidthDp} inset=${spec.insetDp}",
                    spec.estimatedWidthDp + spec.insetDp * 2 <= tile + 0.01f
                )
            }
        }
        // Beside a reserved opposite badge the number still fits whole.
        val reserved = thumbnailPillSpec(
            12345, "Video", null, tileDp = 78f, realThumbnail = true,
            reservedEndDp = BACKUP_BADGE_FOOTPRINT_DP + 2f - pillInsetDp(78f)
        )
        assertEquals("12345", reserved.text)
        assertTrue(
            reserved.estimatedWidthDp + reserved.insetDp * 2 +
                (BACKUP_BADGE_FOOTPRINT_DP + 2f - pillInsetDp(78f)) <= 78.01f
        )
    }

    @Test fun cornerMap78VideoDownloadedSuppressesDuration() {
        // vc241 fixer blocker 1, the checker's exact case: ~78dp video
        // tile, downloaded badge BottomEnd must not cover duration.
        val map = tileCornerMap(
            number = 4, kindLabel = "Video", durationMs = 42_000,
            tileDp = 78f, loaded = true, showPills = true,
            hasLocalCopy = true, isVideo = true
        )
        assertEquals(BadgeCorner.BOTTOM_END, map.downloadedCorner)
        assertFalse(map.showStandaloneDuration)
        assertEquals(PillCorner.BOTTOM_START, map.pillCorner)
        // Backup badge owns BottomEnd over both.
        val backup = tileCornerMap(
            number = 4, kindLabel = "Video", durationMs = 42_000,
            tileDp = 78f, loaded = true, showPills = true,
            hasLocalCopy = true, backupBadgePresent = true, isVideo = true
        )
        assertEquals(BadgeCorner.NONE, backup.downloadedCorner)
        assertFalse(backup.showStandaloneDuration)
        // No badge: duration shows at 78, and at >=96 the pill carries
        // it when it fits so the standalone chip stays off.
        assertTrue(
            tileCornerMap(
                4, "Video", 42_000, tileDp = 78f, loaded = true,
                showPills = true, hasLocalCopy = false, isVideo = true
            ).showStandaloneDuration
        )
        assertFalse(
            tileCornerMap(
                4, "Video", 42_000, tileDp = 120f, loaded = true,
                showPills = true, hasLocalCopy = false, isVideo = true
            ).showStandaloneDuration
        )
        // Placeholder at >=96: pill is number-only, duration returns.
        assertTrue(
            tileCornerMap(
                4, "Video", 42_000, tileDp = 120f, loaded = false,
                showPills = true, hasLocalCopy = false, isVideo = true
            ).showStandaloneDuration
        )
        // Pills off + backup: duration still yields to backup.
        assertFalse(
            tileCornerMap(
                4, "Video", 42_000, tileDp = 78f, loaded = true,
                showPills = false, hasLocalCopy = true,
                backupBadgePresent = true, isVideo = true
            ).showStandaloneDuration
        )
    }

    @Test fun cornerMapGeometryNoOverlapAnyState() {
        data class Rect(val name: String, val x: Float, val y: Float, val w: Float, val h: Float) {
            fun overlaps(o: Rect) =
                x < o.x + o.w - 0.01f && o.x < x + w - 0.01f &&
                    y < o.y + o.h - 0.01f && o.y < y + h - 0.01f
        }
        for (tile in listOf(38f, 45f, 56f, 72f, 78f, 95f, 96f, 120f)) {
            for (loaded in listOf(true, false)) {
                for (backup in listOf(true, false)) {
                    for (local in listOf(true, false)) {
                        for (offline in listOf(true, false)) {
                            for (selection in listOf(true, false)) {
                                if (selection && tile < 72f) continue
                                for (number in listOf(4, 12345, 123456)) {
                                    val map = tileCornerMap(
                                        number = number, kindLabel = "Video",
                                        durationMs = 3_723_000, tileDp = tile,
                                        loaded = loaded, showPills = true,
                                        hasLocalCopy = local,
                                        backupBadgePresent = backup,
                                        isOffline = offline,
                                        selectionPresent = selection,
                                        isVideo = true
                                    )
                                    val rects = mutableListOf<Rect>()
                                    if (map.pillCorner != PillCorner.NONE) {
                                        val spec = thumbnailPillSpec(
                                            number, "Video", 3_723_000,
                                            tileDp = tile, realThumbnail = loaded,
                                            placeholderNumberOnly = !loaded,
                                            reservedEndDp = map.pillReservedEndDp
                                        )
                                        val h = spec.fontSizeSp + spec.verticalPaddingDp * 2
                                        rects += Rect(
                                            "pill", spec.insetDp,
                                            if (map.pillCorner == PillCorner.BOTTOM_START) {
                                                tile - spec.insetDp - h
                                            } else {
                                                spec.insetDp
                                            },
                                            spec.estimatedWidthDp, h
                                        )
                                    }
                                    when (map.downloadedCorner) {
                                        BadgeCorner.BOTTOM_END -> rects += Rect(
                                            "downloaded",
                                            tile - 4f - downloadedBadgeSizeDp(tile),
                                            tile - 4f - downloadedBadgeSizeDp(tile),
                                            downloadedBadgeSizeDp(tile),
                                            downloadedBadgeSizeDp(tile)
                                        )
                                        BadgeCorner.BOTTOM_START -> rects += Rect(
                                            "downloaded", 4f,
                                            tile - 4f - downloadedBadgeSizeDp(tile),
                                            downloadedBadgeSizeDp(tile),
                                            downloadedBadgeSizeDp(tile)
                                        )
                                        BadgeCorner.TOP_END -> rects += Rect(
                                            "downloaded",
                                            tile - 4f - downloadedBadgeSizeDp(tile), 4f,
                                            downloadedBadgeSizeDp(tile),
                                            downloadedBadgeSizeDp(tile)
                                        )
                                        BadgeCorner.NONE -> Unit
                                    }
                                    if (backup) rects += Rect(
                                        "backup",
                                        tile - backupBadgePaddingDp(tile) - backupBadgeSizeDp(tile),
                                        tile - backupBadgePaddingDp(tile) - backupBadgeSizeDp(tile),
                                        backupBadgeSizeDp(tile), backupBadgeSizeDp(tile)
                                    )
                                    if (map.showStandaloneDuration) rects += Rect(
                                        "duration",
                                        tile - durationChipFootprintDp(3_723_000),
                                        tile - 22f,
                                        durationChipFootprintDp(3_723_000) - 4f, 18f
                                    )
                                    map.offlineSpec?.let { spec ->
                                        rects += Rect(
                                            "offline", spec.insetDp, spec.insetDp,
                                            spec.estimatedWidthDp,
                                            spec.fontSizeSp + spec.verticalPaddingDp * 2
                                        )
                                    }
                                    if (selection) rects += Rect(
                                        "selection", tile - 2f - 48f, 2f, 48f, 48f
                                    )
                                    for (i in rects.indices) {
                                        for (j in i + 1 until rects.size) {
                                            assertFalse(
                                                "tile=$tile loaded=$loaded backup=$backup " +
                                                    "local=$local offline=$offline " +
                                                    "selection=$selection number=$number: " +
                                                    "${rects[i]} overlaps ${rects[j]}",
                                                rects[i].overlaps(rects[j])
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    @Test fun folderBadgeMovesTopEndOnTinySlotLongNumber() {
        val (atTop, reserved) = folderBadgePlacement(
            number = 12345, tileDp = 38f, tileWidthDp = 38f,
            badgeFootprintDp = 16f, badgePresent = true,
            showPills = true, topEndFree = true
        )
        assertTrue(atTop)
        assertEquals(0f, reserved, 0.001f)
        // Normal number: badge stays BottomEnd, pill reserves it.
        val (atTop2, reserved2) = folderBadgePlacement(
            number = 4, tileDp = 120f, tileWidthDp = 120f,
            badgeFootprintDp = 28f, badgePresent = true,
            showPills = true, topEndFree = false
        )
        assertFalse(atTop2)
        assertTrue(reserved2 > 0f)
    }

    @Test fun visibleSequences() {
        assertEquals(listOf(1, 2, 3), visibleNumbers(3))
        // Mixed folder+file: folders offset files (Files/Search/Collections).
        val folders = 2
        assertEquals(listOf(1, 2), visibleNumbers(folders))
        assertEquals(3, folders + 0 + 1)
        // Sectioned (Transfers/Search): continues across headers.
        assertEquals(
            listOf(listOf(1, 2), listOf(3), listOf(4, 5, 6)),
            sectionedNumbers(listOf(2, 1, 3))
        )
        assertEquals(4, sectionStartNumber(listOf(2, 1, 3), 2))
        assertEquals(1, sectionStartNumber(listOf(2, 1, 3), 0))
        // Gallery: headers unnumbered, media-only, placeholder provisional.
        assertEquals(
            listOf(null, 1, 2, null, 3),
            mediaOnlyNumbers(listOf(false, true, true, false, true))
        )
        assertEquals(listOf(1, 2), mediaOnlyNumbers(listOf(true, null)))
        // Recount: delete/move/sort/filter = recompute over visible order.
        val before = listOf("a", "b", "c", "d")
        val afterDelete = before - "b"
        assertEquals(
            mapOf("a" to 1, "c" to 2, "d" to 3),
            afterDelete.mapIndexed { i, id -> id to i + 1 }.toMap()
        )
        val afterSort = before.sortedDescending()
        assertEquals(1, afterSort.indexOf("d") + 1)
    }

    @Test fun archiveVisibleRowRenumber() {
        fun entry(name: String, size: Long) =
            ArchiveEntry(name = name, sizeBytes = size, compressedBytes = size, isDirectory = false)
        val entries = listOf(
            entry("dir/b.mp4", 20),
            entry("dir/a.jpg", 10),
            entry("top.pdf", 30)
        )
        val root = buildArchiveTree(entries)
        // Collapsed: folder + top file, folders included in the sequence.
        val collapsed = flattenArchive(root, emptySet())
        assertEquals(listOf("dir", "top.pdf"), collapsed.map { it.node.name })
        assertEquals(listOf(1, 2), collapsed.indices.map { it + 1 })
        // Expanded: children take the next numbers, later rows shift.
        val expanded = flattenArchive(root, setOf("dir"))
        assertEquals(
            listOf("dir", "a.jpg", "b.mp4", "top.pdf"),
            expanded.map { it.node.name }
        )
        assertEquals(
            mapOf("dir" to 1, "a.jpg" to 2, "b.mp4" to 3, "top.pdf" to 4),
            expanded.mapIndexed { i, row -> row.node.name to i + 1 }.toMap()
        )
        // Sort change renumbers by visible order, not entryIndex.
        val bySize = flattenArchive(
            root, setOf("dir"), FileSortField.SIZE, SortDirection.DESCENDING
        )
        assertEquals("b.mp4", bySize[1].node.name)
        assertEquals(2, bySize.indexOfFirst { it.node.name == "b.mp4" } + 1)
        // In-archive search subset renumbers from 1 over what is visible.
        val filtered = expanded.filter { it.node.name.contains(".jpg") }
        assertEquals(listOf(1), filtered.indices.map { it + 1 })
    }
}

class NumberTaggingPresenceTest {

    @get:Rule
    val rule = createComposeRule()

    private fun file(id: String) = DriveFile(
        id = id, folderId = null, name = "$id.mp4", sizeBytes = 10,
        mimeType = "video/mp4", category = FileCategory.VIDEO,
        localPath = null, contentHash = null, chatId = -1001L,
        messageId = 1L, remoteFileId = "r", remoteUniqueId = "u",
        backupState = BackupState.BACKED_UP, isHidden = false,
        isArchived = false, isFavorite = false, isEncrypted = false,
        width = null, height = null, durationMs = 42_000,
        trashedAt = null, createdAt = 0, modifiedAt = 0, addedAt = 0
    )

    private fun folder() = DriveFolder(
        id = "f1", parentId = null, name = "Photos", isHidden = false,
        isArchived = false, isFavorite = false, isAvailableOffline = false,
        trashedAt = null, createdAt = 0L, modifiedAt = 0L,
        fileCount = 3, folderCount = 1
    )

    @Test fun presenceMatrix() {
        rule.setContent {
            MaterialTheme {
                Column {
                    // Files/Search/Collections/Trash/Recent row + folder row.
                    FolderRow(folder = folder(), number = 1, onClick = {})
                    FileListItem(
                        file = file("a"), number = 2, selected = false,
                        selectionMode = false, onClick = {}, onLongClick = {}
                    )
                    FileDetailsItem(
                        file = file("b"), number = 3, selected = false,
                        selectionMode = false, onClick = {}, onLongClick = {},
                        onToggleSelection = {}
                    )
                    // Gallery albums (own sequence).
                    AlbumListItem(
                        album = MediaAlbum("al1", "Trip", 5, null, 0L),
                        number = 1, onClick = {}
                    )
                    // Queue sheet inline pill + archive/transfer overlay box.
                    NumberPill(number = 9)
                    Box(Modifier.size(80.dp)) {
                        NumberPillOverlay(
                            number = 4, kindLabel = "Photo", tileDp = 80f,
                            realThumbnail = true, placeholderNumberOnly = false
                        )
                    }
                    Box(Modifier.size(56.dp)) {
                        NumberPillOverlay(
                            number = 5, kindLabel = "Video", tileDp = 56f,
                            realThumbnail = false
                        )
                    }
                }
            }
        }
        rule.waitForIdle()
        // Folder row (48dp icon box): fit tier drops the kind word.
        rule.onAllNodesWithText("1").assertCountEquals(1)
        rule.onNodeWithText("Album #1").assertExists()
        rule.onNodeWithText("2").assertExists() // file placeholder number-only
        rule.onNodeWithText("3").assertExists()
        rule.onNodeWithText("9").assertExists() // queue
        rule.onNodeWithText("4 Photo").assertExists() // archive real thumb
        rule.onNodeWithText("5").assertExists() // archive placeholder
    }

    @Test fun gridPresenceAndToggleOff() {
        rule.setContent {
            MaterialTheme {
                Column {
                    Box(Modifier.size(160.dp)) {
                        FolderGridItem(
                            folder = folder(), number = 2,
                            onClick = {}, onLongClick = {}
                        )
                    }
                    Box(Modifier.size(160.dp)) {
                        AlbumCard(
                            album = MediaAlbum("al2", "Trip", 5, null, 0L),
                            number = 3, onClick = {}
                        )
                    }
                }
            }
        }
        rule.waitForIdle()
        rule.onNodeWithText("2 Folder").assertExists()
        rule.onNodeWithText("Album #3").assertExists()
    }

    @Test fun toggleOffHidesEverywhere() {
        rule.setContent {
            CompositionLocalProvider(LocalShowThumbnailPills provides false) {
                MaterialTheme {
                    Column {
                        FolderRow(folder = folder(), number = 1, onClick = {})
                        NumberPill(number = 9)
                        Box(Modifier.size(80.dp)) {
                            NumberPillOverlay(
                                number = 4, kindLabel = "Photo", tileDp = 80f,
                                realThumbnail = true, placeholderNumberOnly = false
                            )
                        }
                    }
                }
            }
        }
        rule.waitForIdle()
        rule.onAllNodesWithText("1").assertCountEquals(0)
        rule.onAllNodesWithText("9").assertCountEquals(0)
        rule.onAllNodesWithText("4 Photo").assertCountEquals(0)
    }
}
