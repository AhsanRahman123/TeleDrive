package com.drdisagree.teledrive.presentation.preview

import com.drdisagree.teledrive.domain.model.BackupState
import com.drdisagree.teledrive.domain.model.DriveFile
import com.drdisagree.teledrive.domain.model.FileCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc242 filmstrip pure logic: scope is the images of the current viewer
 * sequence only (PC FolderImageScope parity), pager<->strip mapping,
 * visibility truth table, tap-jump mode, centre offset, tray hug width,
 * landscape arrow lift and bottom-chrome inset. Each rule is pinned so a
 * planted mutation (scope leak, off-by-one, wrong jump) goes red.
 */
class FilmstripLogicTest {

    private fun file(id: String, mimeType: String) = DriveFile(
        id = id,
        folderId = null,
        name = "$id.bin",
        sizeBytes = 1L,
        mimeType = mimeType,
        category = FileCategory.fromMimeType(mimeType),
        localPath = null,
        contentHash = null,
        chatId = 1L,
        messageId = 1L,
        remoteFileId = "remote-$id",
        remoteUniqueId = "unique-$id",
        backupState = BackupState.BACKED_UP,
        isHidden = false,
        isArchived = false,
        isFavorite = false,
        isEncrypted = false,
        width = null,
        height = null,
        durationMs = null,
        trashedAt = null,
        createdAt = 0,
        modifiedAt = 0,
        addedAt = 0
    )

    private fun image(id: String) = file(id, "image/jpeg")
    private fun video(id: String) = file(id, "video/mp4")

    // ---- scope ----

    @Test
    fun `scope is images only in sequence order with pager indices kept`() {
        val files = listOf(
            image("a"), video("v"), file("s", "audio/mpeg"),
            image("b"), file("d", "application/pdf"),
            file("z", "application/zip"), image("c")
        )
        val entries = filmstripEntries(files)
        assertEquals(listOf("a", "b", "c"), entries.map { it.file.id })
        assertEquals(listOf(0, 3, 6), entries.map { it.pagerIndex })
    }

    @Test
    fun `scope empty and all-image sequences`() {
        assertTrue(filmstripEntries(emptyList()).isEmpty())
        assertTrue(filmstripEntries(listOf(video("v"))).isEmpty())
        val all = (1..5).map { image("i$it") }
        assertEquals((0..4).toList(), filmstripEntries(all).map { it.pagerIndex })
    }

    @Test
    fun `gif and svg are in scope, image-like non-images are not`() {
        val files = listOf(
            file("g", "image/gif"), file("s", "image/svg+xml"),
            file("x", "application/x-image"), image("j")
        )
        assertEquals(listOf("g", "s", "j"), filmstripEntries(files).map { it.file.id })
    }

    @Test
    fun `shuffle order is preserved exactly as the pager carries it`() {
        val shuffled = listOf(image("c"), video("v"), image("a"), image("b"))
        assertEquals(listOf("c", "a", "b"), filmstripEntries(shuffled).map { it.file.id })
    }

    @Test
    fun `1892 image scope maps first middle and last`() {
        val files = (0 until 1892).map { image("img$it") }
        val entries = filmstripEntries(files)
        assertEquals(1892, entries.size)
        assertEquals(0, entries.first().pagerIndex)
        assertEquals(1500, entries[1500].pagerIndex)
        assertEquals(1891, entries.last().pagerIndex)
    }

    // ---- pager <-> strip mapping ----

    @Test
    fun `strip index for pager page, non-image page is minus one`() {
        val entries = filmstripEntries(listOf(image("a"), video("v"), image("b")))
        assertEquals(0, filmstripIndexForPagerPage(entries, 0))
        assertEquals(-1, filmstripIndexForPagerPage(entries, 1))
        assertEquals(1, filmstripIndexForPagerPage(entries, 2))
        assertEquals(-1, filmstripIndexForPagerPage(entries, 99))
        assertEquals(-1, filmstripIndexForPagerPage(entries, -1))
        assertEquals(-1, filmstripIndexForPagerPage(emptyList(), 0))
    }

    // ---- visibility truth table ----

    @Test
    fun `visible only when setting chrome image count and no archive all hold`() {
        assertTrue(filmstripVisible(true, true, true, 2, false))
        assertTrue(filmstripVisible(true, true, true, 1892, false))
        assertFalse(filmstripVisible(false, true, true, 2, false)) // setting off
        assertFalse(filmstripVisible(true, false, true, 2, false)) // chrome hidden / PiP
        assertFalse(filmstripVisible(true, true, false, 2, false)) // settled non-image
        assertFalse(filmstripVisible(true, true, true, 1, false)) // single image
        assertFalse(filmstripVisible(true, true, true, 0, false))
        assertFalse(filmstripVisible(true, true, true, 2, true)) // archive overlay
    }

    // ---- tap jump ----

    @Test
    fun `tap current is no-op neighbour animates far jump is instant`() {
        assertEquals(FilmstripJump.NONE, filmstripJumpMode(5, 5))
        assertEquals(FilmstripJump.ANIMATE, filmstripJumpMode(5, 6))
        assertEquals(FilmstripJump.ANIMATE, filmstripJumpMode(5, 4))
        assertEquals(FilmstripJump.INSTANT, filmstripJumpMode(5, 7))
        assertEquals(FilmstripJump.INSTANT, filmstripJumpMode(5, 3))
        assertEquals(FilmstripJump.INSTANT, filmstripJumpMode(0, 1891))
        assertEquals(FilmstripJump.INSTANT, filmstripJumpMode(1891, 0))
    }

    // ---- centre offset ----

    @Test
    fun `centre offset centres the thumb in the viewport`() {
        // 360dp-wide phone, 16dp margins -> 328dp tray; 56dp thumb.
        assertEquals(-(328 - 56) / 2, filmstripCenterOffsetPx(328, 56))
        // Landscape tray ~708dp wide, 44dp thumb.
        assertEquals(-(708 - 44) / 2, filmstripCenterOffsetPx(708, 44))
        // Degenerate viewports never produce a positive (rightward) offset.
        assertEquals(0, filmstripCenterOffsetPx(56, 56))
        assertEquals(0, filmstripCenterOffsetPx(0, 56))
        assertEquals(0, filmstripCenterOffsetPx(40, 56))
    }

    // ---- tray hug width ----

    @Test
    fun `tray hugs few thumbs and caps at available width`() {
        // n thumbs: n*56 + (n-1)*6 spacing + 16 horizontal padding.
        assertEquals(2 * 56 + 6 + 16, filmstripTrayWidthDp(2, 56, 328))
        assertEquals(3 * 56 + 12 + 16, filmstripTrayWidthDp(3, 56, 328))
        assertEquals(328, filmstripTrayWidthDp(6, 56, 328)) // 6 thumbs overflow -> full
        assertEquals(328, filmstripTrayWidthDp(1892, 56, 328))
        assertEquals(708, filmstripTrayWidthDp(1892, 44, 708))
        // Narrow window: never wider than available, never negative.
        assertEquals(100, filmstripTrayWidthDp(3, 56, 100))
        assertEquals(0, filmstripTrayWidthDp(0, 56, 328))
    }

    // ---- arrow lift + inset ----

    @Test
    fun `arrows lift only in landscape with strip visible`() {
        assertEquals(0, filmstripArrowOffsetDp(isLandscape = false, stripVisible = true, trayHeightDp = 68))
        assertEquals(0, filmstripArrowOffsetDp(isLandscape = true, stripVisible = false, trayHeightDp = 56))
        assertEquals(32, filmstripArrowOffsetDp(isLandscape = true, stripVisible = true, trayHeightDp = 56))
    }

    @Test
    fun `bottom inset is tray plus gap when visible else zero`() {
        assertEquals(76, filmstripBottomInsetDp(stripVisible = true, isLandscape = false))
        assertEquals(64, filmstripBottomInsetDp(stripVisible = true, isLandscape = true))
        assertEquals(0, filmstripBottomInsetDp(stripVisible = false, isLandscape = false))
        assertEquals(0, filmstripBottomInsetDp(stripVisible = false, isLandscape = true))
    }

    @Test
    fun `thumb and tray geometry constants`() {
        assertEquals(56, FilmstripThumbPortraitDp)
        assertEquals(44, FilmstripThumbLandscapeDp)
        assertEquals(68, filmstripTrayHeightDp(isLandscape = false))
        assertEquals(56, filmstripTrayHeightDp(isLandscape = true))
    }
}
