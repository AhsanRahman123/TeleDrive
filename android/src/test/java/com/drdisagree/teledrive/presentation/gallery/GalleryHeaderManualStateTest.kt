package com.drdisagree.teledrive.presentation.gallery

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc233 — the Gallery header manual control, pinned pure. The vc232
 * scroll-driven auto-hide is gone: this state has no scroll input at all,
 * so scrolling the grid either direction, reaching the top, or switching
 * tabs cannot move the header. Only an explicit toggle/set changes it,
 * and every change is reported so the choice can be persisted and
 * restored on return to Gallery.
 */
class GalleryHeaderManualStateTest {

    @Test
    fun `starts expanded by default and only a toggle collapses it`() {
        val state = GalleryHeaderManualState()
        assertFalse("header starts shown", state.collapsed)
        state.toggle()
        assertTrue("one tap puts the header away", state.collapsed)
        state.toggle()
        assertFalse("the next tap brings it back", state.collapsed)
    }

    @Test
    fun `restores the persisted collapsed choice on return`() {
        val persisted = mutableListOf<Boolean>()
        val firstVisit = GalleryHeaderManualState(
            initialCollapsed = false,
            onCollapsedChange = { persisted += it }
        )
        firstVisit.toggle()
        assertEquals(listOf(true), persisted)

        // Leaving and returning to Gallery builds the state again from
        // the persisted value: still collapsed, with no tap needed.
        val returnVisit = GalleryHeaderManualState(
            initialCollapsed = persisted.last(),
            onCollapsedChange = { persisted += it }
        )
        assertTrue("collapsed holds across leaving and returning", returnVisit.collapsed)
        returnVisit.toggle()
        assertFalse(returnVisit.collapsed)
        assertEquals(listOf(true, false), persisted)
    }

    @Test
    fun `setting the same value again changes nothing and persists nothing`() {
        val persisted = mutableListOf<Boolean>()
        val state = GalleryHeaderManualState(
            initialCollapsed = true,
            onCollapsedChange = { persisted += it }
        )
        state.updateCollapsed(true)
        assertTrue(state.collapsed)
        assertTrue("no redundant persistence write", persisted.isEmpty())
        state.updateCollapsed(false)
        assertFalse(state.collapsed)
        assertEquals(listOf(false), persisted)
    }
}
