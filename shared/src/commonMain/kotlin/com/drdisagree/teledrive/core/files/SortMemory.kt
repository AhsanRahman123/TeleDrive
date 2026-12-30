package com.drdisagree.teledrive.core.files

/**
 * vc277 SORT (Notes 82/2/64/25/69): the last sort field + direction,
 * scroll position and place of every surface, remembered per surface in
 * the persisted [BrowsingState] string until he changes it — across
 * closing the surface and restarting/force-stopping the app.
 *
 * One codec for every surface so no surface invents a second format:
 *  - `sort.<surface>`   = "FIELD|DIRECTION" (enum names, surface's own)
 *  - `scroll.<surface>` = "index,offset" first visible item
 *  - `place.<surface>`  = folder id / path the surface was left in
 *  - `filters.<surface>` = "collapsed" / "expanded" (vc280 Note 86:
 *    filter bars open collapsed by default and stay as he left them)
 *
 * Decoding is forgiving: a malformed or stale value decodes to null and
 * the surface falls back to its default — never a crash, never a blank.
 */
object SortMemory {

    fun filtersKey(surface: String): String = "filters.$surface"
    fun sortKey(surface: String): String = "sort.$surface"
    fun scrollKey(surface: String): String = "scroll.$surface"
    fun placeKey(surface: String): String = "place.$surface"

    /** Remembered (field, direction) enum names for [surface], or null. */
    fun sort(raw: String, surface: String): Pair<String, String>? {
        val value = BrowsingState.get(raw, sortKey(surface)) ?: return null
        val parts = value.split('|')
        if (parts.size != 2 || parts[0].isBlank() || parts[1].isBlank()) return null
        return parts[0] to parts[1]
    }

    fun putSort(raw: String, surface: String, field: String, direction: String): String =
        BrowsingState.put(raw, sortKey(surface), "$field|$direction")

    /** Remembered (firstVisibleIndex, firstVisibleOffset) for [surface]. */
    fun scroll(raw: String, surface: String): Pair<Int, Int>? {
        val value = BrowsingState.get(raw, scrollKey(surface)) ?: return null
        val parts = value.split(',')
        if (parts.size != 2) return null
        val index = parts[0].toIntOrNull() ?: return null
        val offset = parts[1].toIntOrNull() ?: return null
        return index.coerceAtLeast(0) to offset.coerceAtLeast(0)
    }

    fun putScroll(raw: String, surface: String, index: Int, offset: Int): String =
        BrowsingState.put(
            raw,
            scrollKey(surface),
            "${index.coerceAtLeast(0)},${offset.coerceAtLeast(0)}"
        )

    /** Remembered folder id / path for [surface], or null for its root. */
    fun place(raw: String, surface: String): String? =
        BrowsingState.get(raw, placeKey(surface))?.takeIf { it.isNotBlank() }

    fun putPlace(raw: String, surface: String, place: String?): String =
        BrowsingState.put(raw, placeKey(surface), place)

    /**
     * vc280 Note 86: whether [surface]'s filter bar is put away.
     * No stored choice (or a malformed one) means collapsed — the
     * list gets the screen first, filters are one tap away on the
     * strip, and whatever he chooses is remembered per surface.
     */
    fun filtersCollapsed(raw: String, surface: String): Boolean =
        BrowsingState.get(raw, filtersKey(surface)) != "expanded"

    fun putFiltersCollapsed(raw: String, surface: String, collapsed: Boolean): String =
        BrowsingState.put(
            raw,
            filtersKey(surface),
            if (collapsed) "collapsed" else "expanded"
        )
}
