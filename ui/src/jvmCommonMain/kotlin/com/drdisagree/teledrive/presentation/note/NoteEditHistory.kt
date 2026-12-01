package com.drdisagree.teledrive.presentation.note

/**
 * One editor state worth restoring: the body text plus the selection, the
 * exact pieces a `TextFieldValue` carries. Kept Compose-free so the history
 * logic is pure and host-testable; the editor converts at the boundary.
 */
data class NoteEditSnapshot(
    val text: String,
    val selectionStart: Int,
    val selectionEnd: Int
)

/**
 * vc189 (Note 5): undo/redo history for the note editor — the editor had no
 * undo anywhere before this. Pure, capped and coalescing:
 *
 * - [record] pushes the previous state onto the undo stack and clears redo.
 * - Records sharing a non-null `group` within [coalesceWindowMs] of the
 *   group's FIRST record coalesce into that one undo step (a burst of typing
 *   is one undo, not one per keystroke). The window is anchored at the group
 *   start and does not slide, so a long continuous burst still produces a
 *   new step every window.
 * - Selection-only changes update the current snapshot without a stack push.
 * - Both stacks are capped at [maxEntries]; the oldest steps drop first.
 * - [undo]/[redo] return the snapshot to show, or null when exhausted, and
 *   reset coalescing so the next edit always starts a fresh step.
 *
 * `nowMs` is injected so tests are deterministic; the editor passes the
 * wall clock.
 */
class NoteEditHistory(
    initial: NoteEditSnapshot,
    private val maxEntries: Int = MAX_ENTRIES,
    private val coalesceWindowMs: Long = COALESCE_WINDOW_MS
) {
    var current: NoteEditSnapshot = initial
        private set

    private val undoStack = ArrayDeque<NoteEditSnapshot>()
    private val redoStack = ArrayDeque<NoteEditSnapshot>()

    private var lastGroup: String? = null
    private var groupStartMs: Long = 0L

    val canUndo: Boolean get() = undoStack.isNotEmpty()
    val canRedo: Boolean get() = redoStack.isNotEmpty()
    val undoDepth: Int get() = undoStack.size
    val redoDepth: Int get() = redoStack.size

    fun record(next: NoteEditSnapshot, group: String? = null, nowMs: Long) {
        if (next == current) return
        if (next.text == current.text) {
            // Caret/selection moved only: follow it, but it is not an edit.
            current = next
            return
        }
        val coalesce = group != null && group == lastGroup &&
            nowMs - groupStartMs in 0 until coalesceWindowMs
        if (!coalesce) {
            pushCapped(undoStack, current)
            if (group != null) groupStartMs = nowMs
        }
        redoStack.clear()
        lastGroup = group
        current = next
    }

    fun undo(): NoteEditSnapshot? {
        if (undoStack.isEmpty()) return null
        pushCapped(redoStack, current)
        current = undoStack.removeLast()
        lastGroup = null
        return current
    }

    fun redo(): NoteEditSnapshot? {
        if (redoStack.isEmpty()) return null
        pushCapped(undoStack, current)
        current = redoStack.removeLast()
        lastGroup = null
        return current
    }

    private fun pushCapped(stack: ArrayDeque<NoteEditSnapshot>, value: NoteEditSnapshot) {
        stack.addLast(value)
        while (stack.size > maxEntries) stack.removeFirst()
    }

    companion object {
        const val MAX_ENTRIES = 100
        const val COALESCE_WINDOW_MS = 1_000L

        /** Coalescing group for ordinary typing in the body field. */
        const val GROUP_TYPING = "typing"
    }
}
