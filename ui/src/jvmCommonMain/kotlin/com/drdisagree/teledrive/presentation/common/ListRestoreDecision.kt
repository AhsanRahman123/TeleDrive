package com.drdisagree.teledrive.presentation.common

/**
 * vc189 Note 22 — the pure restore decision behind every `rememberPosition`
 * overload in [ListPosition]. Kept free of Compose state so the unit tests
 * pin the exact function the effects call.
 *
 * The grid/list row plan this is built for is the one the real screens use:
 * folders first, then files, with NO header, spacer or banner items inside
 * the lazy layout (the chrome lives outside it), so an index+offset pair
 * saved from the layout is directly comparable on restore and (0, 0) is
 * exactly "the first row, fully at the top".
 */
sealed interface ListRestoreDecision {

    /** Nothing loaded yet — no scroll, restore stays pending. */
    data object Wait : ListRestoreDecision

    /**
     * Scroll to ([index], [offset]). When [completesRestore] is true the
     * restore is finished once the layout visibly reads that pair, and only
     * then may the write-back collector go live. When false this is a
     * step-down scroll to the last loaded item, whose job is to make paging
     * ask for the next page; the restore stays pending.
     */
    data class ScrollTo(
        val index: Int,
        val offset: Int,
        val completesRestore: Boolean
    ) : ListRestoreDecision
}

/**
 * Decide the restore step for a stored ([targetIndex], [targetOffset]) given
 * the [itemCount] loaded so far and whether paging has reached the end
 * ([endOfPagination]).
 *
 * Rules (vc189 Note 22):
 * - A stored (0, 0) is an ACTIVE restore: scroll to (0, 0) and complete. It
 *   must never be a no-op — whatever position a state saver restored into
 *   the layout before this effect ran is foreign and has to be overwritten,
 *   or it survives and the write-back collector cements it as the folder's
 *   stored position.
 * - A target inside the loaded count restores exactly and completes.
 * - A target at/past the loaded count waits (stepping down to the last
 *   loaded item) while more pages may still come, but once pagination has
 *   ended the folder has shrunk since the position was saved: clamp to the
 *   last item and COMPLETE, so write-back goes live for this visit and a
 *   manual scroll (e.g. to the top) is actually saved.
 */
fun listRestoreDecision(
    targetIndex: Int,
    targetOffset: Int,
    itemCount: Int,
    endOfPagination: Boolean
): ListRestoreDecision {
    if (itemCount <= 0) return ListRestoreDecision.Wait
    if (targetIndex <= 0 && targetOffset <= 0) {
        return ListRestoreDecision.ScrollTo(index = 0, offset = 0, completesRestore = true)
    }
    if (targetIndex < itemCount) {
        return ListRestoreDecision.ScrollTo(
            index = targetIndex,
            offset = targetOffset,
            completesRestore = true
        )
    }
    return if (endOfPagination) {
        ListRestoreDecision.ScrollTo(
            index = itemCount - 1,
            offset = 0,
            completesRestore = true
        )
    } else {
        ListRestoreDecision.ScrollTo(
            index = itemCount - 1,
            offset = 0,
            completesRestore = false
        )
    }
}
