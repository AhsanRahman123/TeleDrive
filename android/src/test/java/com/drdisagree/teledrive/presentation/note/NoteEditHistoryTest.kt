package com.drdisagree.teledrive.presentation.note

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc189 (Note 5): the note editor's undo/redo history — round-trips,
 * coalescing, the cap, redo invalidation, and selection-only moves.
 */
class NoteEditHistoryTest {

    private fun snap(text: String, caret: Int = text.length) =
        NoteEditSnapshot(text, caret, caret)

    @Test
    fun `undo redo round trip restores text and selection`() {
        val history = NoteEditHistory(snap("a", 1))
        history.record(snap("ab", 2), group = null, nowMs = 0)
        history.record(snap("abc", 3), group = null, nowMs = 10)
        assertTrue(history.canUndo)
        assertFalse(history.canRedo)
        assertEquals(snap("ab", 2), history.undo())
        assertEquals(snap("a", 1), history.undo())
        assertNull(history.undo())
        assertEquals(snap("ab", 2), history.redo())
        assertEquals(snap("abc", 3), history.redo())
        assertNull(history.redo())
    }

    @Test
    fun `typing burst within the window coalesces into one step`() {
        val history = NoteEditHistory(snap(""))
        history.record(snap("h"), NoteEditHistory.GROUP_TYPING, nowMs = 0)
        history.record(snap("he"), NoteEditHistory.GROUP_TYPING, nowMs = 200)
        history.record(snap("hel"), NoteEditHistory.GROUP_TYPING, nowMs = 900)
        assertEquals(1, history.undoDepth)
        assertEquals(snap(""), history.undo())
        assertEquals(snap("hel"), history.redo())
    }

    @Test
    fun `coalescing window is anchored at the group start and does not slide`() {
        val history = NoteEditHistory(snap(""))
        history.record(snap("a"), NoteEditHistory.GROUP_TYPING, nowMs = 0)
        history.record(snap("ab"), NoteEditHistory.GROUP_TYPING, nowMs = 900)
        // 1_100 ms after the group STARTED: a new step even though the last
        // keystroke was only 200 ms ago.
        history.record(snap("abc"), NoteEditHistory.GROUP_TYPING, nowMs = 1_100)
        assertEquals(2, history.undoDepth)
    }

    @Test
    fun `a discrete action between typing bursts starts a new step`() {
        val history = NoteEditHistory(snap(""))
        history.record(snap("a"), NoteEditHistory.GROUP_TYPING, nowMs = 0)
        history.record(snap("**a**", 3), group = null, nowMs = 100)
        history.record(snap("**a**b"), NoteEditHistory.GROUP_TYPING, nowMs = 200)
        assertEquals(3, history.undoDepth)
    }

    @Test
    fun `a new edit clears the redo stack`() {
        val history = NoteEditHistory(snap("a", 1))
        history.record(snap("ab", 2), group = null, nowMs = 0)
        history.undo()
        assertTrue(history.canRedo)
        history.record(snap("ax", 2), group = null, nowMs = 10)
        assertFalse(history.canRedo)
        assertNull(history.redo())
    }

    @Test
    fun `history is capped and drops the oldest steps`() {
        val history = NoteEditHistory(snap("0", 1), maxEntries = 3)
        for (i in 1..6) {
            history.record(snap(i.toString(), 1), group = null, nowMs = i.toLong())
        }
        assertEquals(3, history.undoDepth)
        assertEquals(snap("5", 1), history.undo())
        assertEquals(snap("4", 1), history.undo())
        assertEquals(snap("3", 1), history.undo())
        assertNull(history.undo())
    }

    @Test
    fun `selection only changes are not undo steps`() {
        val history = NoteEditHistory(NoteEditSnapshot("hello", 5, 5))
        history.record(NoteEditSnapshot("hello", 0, 5), group = null, nowMs = 0)
        assertFalse(history.canUndo)
        assertEquals(NoteEditSnapshot("hello", 0, 5), history.current)
    }

    @Test
    fun `recording the identical snapshot is a no-op`() {
        val history = NoteEditHistory(snap("a", 1))
        history.record(snap("a", 1), group = null, nowMs = 0)
        assertFalse(history.canUndo)
    }
}
