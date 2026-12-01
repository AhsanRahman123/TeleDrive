package com.drdisagree.teledrive.presentation.common

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc189 Note 22 — pins [listRestoreDecision], the pure function every
 * `rememberPosition` restore effect calls. The row plan these cases are
 * built from is the real one the Files/Gallery layouts use: folders first,
 * then files, no header/spacer/banner items inside the lazy layout, so
 * (0, 0) is exactly the top.
 *
 * Planted-failure record (see the vc189 S4 slice record): making the (0, 0)
 * branch a no-op again turns `stored top is an active restore` red; making
 * the shrunken-folder branch never complete turns
 * `target past the end clamps and completes once pagination ended` red.
 */
class ListRestoreDecisionTest {

    @Test
    fun `nothing loaded waits`() {
        assertEquals(
            ListRestoreDecision.Wait,
            listRestoreDecision(targetIndex = 0, targetOffset = 0, itemCount = 0, endOfPagination = false)
        )
        assertEquals(
            ListRestoreDecision.Wait,
            listRestoreDecision(targetIndex = 5, targetOffset = 40, itemCount = 0, endOfPagination = true)
        )
    }

    @Test
    fun `stored top is an active restore to exactly zero zero`() {
        // Pranto's test case: the folder was left at the top, so re-entry
        // must actively scroll to (0, 0) — even while more pages are still
        // pending — instead of leaving whatever the state saver restored.
        val decision = listRestoreDecision(
            targetIndex = 0, targetOffset = 0, itemCount = 30, endOfPagination = false
        )
        assertEquals(ListRestoreDecision.ScrollTo(0, 0, completesRestore = true), decision)
    }

    @Test
    fun `deep target inside the loaded count restores exactly`() {
        assertEquals(
            ListRestoreDecision.ScrollTo(5, 40, completesRestore = true),
            listRestoreDecision(targetIndex = 5, targetOffset = 40, itemCount = 30, endOfPagination = false)
        )
    }

    @Test
    fun `top row with an offset restores that offset`() {
        assertEquals(
            ListRestoreDecision.ScrollTo(0, 24, completesRestore = true),
            listRestoreDecision(targetIndex = 0, targetOffset = 24, itemCount = 30, endOfPagination = false)
        )
    }

    @Test
    fun `target past the loaded count steps down and waits while paging continues`() {
        val decision = listRestoreDecision(
            targetIndex = 50, targetOffset = 40, itemCount = 30, endOfPagination = false
        )
        assertEquals(ListRestoreDecision.ScrollTo(29, 0, completesRestore = false), decision)
    }

    @Test
    fun `target past the end clamps and completes once pagination ended`() {
        // Shrunken folder: the visit must still end with write-back live, so
        // a manual scroll-to-top during it gets saved (ledger A6/A9).
        val decision = listRestoreDecision(
            targetIndex = 50, targetOffset = 40, itemCount = 30, endOfPagination = true
        )
        assertEquals(ListRestoreDecision.ScrollTo(29, 0, completesRestore = true), decision)
    }

    @Test
    fun `target exactly at the loaded count is past the end`() {
        assertTrue(
            listRestoreDecision(
                targetIndex = 30, targetOffset = 0, itemCount = 30, endOfPagination = true
            ) is ListRestoreDecision.ScrollTo
        )
        assertEquals(
            ListRestoreDecision.ScrollTo(29, 0, completesRestore = true),
            listRestoreDecision(targetIndex = 30, targetOffset = 0, itemCount = 30, endOfPagination = true)
        )
    }
}
