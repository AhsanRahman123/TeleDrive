package com.drdisagree.teledrive.presentation.files

import org.junit.Test
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue

/** vc191 Note 4: the manager control header yields on genuine scroll only. */
class ManagerHeaderCollapseTest {

    @Test
    fun `header stays at the very top`() {
        assertFalse(managerHeaderCollapsed(firstVisibleItemIndex = 0, firstVisibleItemScrollOffset = 0))
    }

    @Test
    fun `small bounce below the threshold keeps the header`() {
        assertFalse(
            managerHeaderCollapsed(
                firstVisibleItemIndex = 0,
                firstVisibleItemScrollOffset = MANAGER_HEADER_COLLAPSE_OFFSET_PX
            )
        )
    }

    @Test
    fun `scrolling the first item past the threshold collapses the header`() {
        assertTrue(
            managerHeaderCollapsed(
                firstVisibleItemIndex = 0,
                firstVisibleItemScrollOffset = MANAGER_HEADER_COLLAPSE_OFFSET_PX + 1
            )
        )
    }

    @Test
    fun `any later first visible item collapses the header`() {
        assertTrue(managerHeaderCollapsed(firstVisibleItemIndex = 1, firstVisibleItemScrollOffset = 0))
        assertTrue(managerHeaderCollapsed(firstVisibleItemIndex = 25, firstVisibleItemScrollOffset = 0))
    }
}
