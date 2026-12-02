package com.drdisagree.teledrive.presentation.files

/**
 * vc191 Note 4 — when a manager screen's control header (search field,
 * filter/sort rows, count line, select/action rows) folds away so its list
 * owns the screen.
 *
 * The header yields as soon as the list has genuinely scrolled: either a
 * later item is the first visible one, or the first item is scrolled past
 * [MANAGER_HEADER_COLLAPSE_OFFSET_PX]. It comes back only when the list is
 * back at the very top (index 0 at offset 0 is NOT required — any offset
 * below the threshold keeps it open, so a small overscroll bounce does not
 * flap the header). Pure scroll-position logic, unit-tested; the screens
 * feed it their LazyListState values.
 */
const val MANAGER_HEADER_COLLAPSE_OFFSET_PX = 48

fun managerHeaderCollapsed(firstVisibleItemIndex: Int, firstVisibleItemScrollOffset: Int): Boolean =
    firstVisibleItemIndex > 0 || firstVisibleItemScrollOffset > MANAGER_HEADER_COLLAPSE_OFFSET_PX
