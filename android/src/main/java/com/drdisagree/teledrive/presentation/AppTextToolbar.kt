package com.drdisagree.teledrive.presentation

import android.os.Build
import android.view.ActionMode
import android.view.Menu
import android.view.MenuItem
import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.platform.LocalTextToolbar
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.TextToolbar
import androidx.compose.ui.platform.TextToolbarStatus

/**
 * vc214 (item 2) — the app's own [TextToolbar], provided at the
 * activity root via [ProvideAppTextToolbar]. See TextToolbarPolicy in
 * TextLinks.kt for the root cause: the app previously provided NO
 * TextToolbar, so selection menus came from the platform default,
 * whose ActionMode menu is created once from the callbacks captured
 * at the first showMenu and only invalidated afterwards — on a text
 * file's FIRST open that first creation offered ONLY "Select all"
 * (no Copy); after navigating away and back, Copy appeared. A menu
 * whose contents depend on composition history is the defect.
 *
 * This toolbar is deterministic by construction: the menu is REBUILT
 * from the live callbacks on every onCreateActionMode AND every
 * onPrepareActionMode (which the framework runs whenever the mode is
 * invalidated, and showMenu invalidates on every re-show), so Copy is
 * present whenever the selection layer supplies a copy callback —
 * first open included. Everything else mirrors the platform default:
 * a floating ActionMode (API 23+) anchored at the selection rect via
 * Callback2.onGetContentRect, falling back to the primary mode.
 */
class AppTextToolbar(private val view: View) : TextToolbar {

    private var actionMode: ActionMode? = null
    private var statusState by mutableStateOf(TextToolbarStatus.Hidden)

    override val status: TextToolbarStatus
        get() = statusState

    private var menuRect: Rect = Rect.Zero
    private var onCopy: (() -> Unit)? = null
    private var onPaste: (() -> Unit)? = null
    private var onCut: (() -> Unit)? = null
    private var onSelectAll: (() -> Unit)? = null
    private var onAutofill: (() -> Unit)? = null

    override fun showMenu(
        rect: Rect,
        onCopyRequested: (() -> Unit)?,
        onPasteRequested: (() -> Unit)?,
        onCutRequested: (() -> Unit)?,
        onSelectAllRequested: (() -> Unit)?,
        onAutofillRequested: (() -> Unit)?
    ) {
        menuRect = rect
        onCopy = onCopyRequested
        onPaste = onPasteRequested
        onCut = onCutRequested
        onSelectAll = onSelectAllRequested
        onAutofill = onAutofillRequested
        val existing = actionMode
        if (existing != null) {
            // Re-show: invalidate so onPrepareActionMode rebuilds the
            // menu from the callbacks just stored — never reuse a menu
            // built from an earlier composition's callbacks.
            existing.invalidate()
            return
        }
        val callback = ToolbarCallback()
        val started = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            view.startActionMode(callback, ActionMode.TYPE_FLOATING)
                ?: view.startActionMode(callback, ActionMode.TYPE_PRIMARY)
        } else {
            view.startActionMode(callback)
        }
        actionMode = started
        statusState = if (started != null) TextToolbarStatus.Shown else TextToolbarStatus.Hidden
    }

    /**
     * The BOM 2026.09.00 [TextToolbar] interface declares this
     * five-callback overload abstract alongside the six-callback one
     * above (the textsel slice implemented the six-callback form; CI
     * compile of the integrated tree surfaced the missing member —
     * the exact risk the slice flagged). It delegates to the same
     * deterministic menu path with no autofill callback.
     */
    override fun showMenu(
        rect: Rect,
        onCopyRequested: (() -> Unit)?,
        onPasteRequested: (() -> Unit)?,
        onCutRequested: (() -> Unit)?,
        onSelectAllRequested: (() -> Unit)?
    ) {
        showMenu(
            rect,
            onCopyRequested,
            onPasteRequested,
            onCutRequested,
            onSelectAllRequested,
            null
        )
    }

    override fun hide() {
        actionMode?.finish()
        actionMode = null
        statusState = TextToolbarStatus.Hidden
    }

    /** Rebuilds [menu] from the CURRENT callbacks (TextToolbarPolicy:
     *  rebuilt on create and on prepare; Copy whenever its callback
     *  is present). */
    private fun rebuildMenu(menu: Menu) {
        menu.clear()
        if (onCopy != null) {
            menu.add(Menu.NONE, ITEM_COPY, ORDER_COPY, android.R.string.copy)
        }
        if (onPaste != null) {
            menu.add(Menu.NONE, ITEM_PASTE, ORDER_PASTE, android.R.string.paste)
        }
        if (onCut != null) {
            menu.add(Menu.NONE, ITEM_CUT, ORDER_CUT, android.R.string.cut)
        }
        if (onSelectAll != null) {
            menu.add(Menu.NONE, ITEM_SELECT_ALL, ORDER_SELECT_ALL, android.R.string.selectAll)
        }
        if (onAutofill != null) {
            menu.add(Menu.NONE, ITEM_AUTOFILL, ORDER_AUTOFILL, android.R.string.autofill)
        }
    }

    private inner class ToolbarCallback : ActionMode.Callback2() {
        override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean {
            rebuildMenu(menu)
            return true
        }

        override fun onPrepareActionMode(mode: ActionMode, menu: Menu): Boolean {
            rebuildMenu(menu)
            return true
        }

        override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean {
            val callback = when (item.itemId) {
                ITEM_COPY -> onCopy
                ITEM_PASTE -> onPaste
                ITEM_CUT -> onCut
                ITEM_SELECT_ALL -> onSelectAll
                ITEM_AUTOFILL -> onAutofill
                else -> null
            } ?: return false
            callback()
            mode.finish()
            return true
        }

        override fun onDestroyActionMode(mode: ActionMode) {
            if (actionMode === mode) actionMode = null
            statusState = TextToolbarStatus.Hidden
        }

        override fun onGetContentRect(mode: ActionMode, view: View, outRect: android.graphics.Rect) {
            outRect.set(
                menuRect.left.toInt(),
                menuRect.top.toInt(),
                menuRect.right.toInt(),
                menuRect.bottom.toInt()
            )
        }
    }

    private companion object {
        const val ITEM_COPY = 1
        const val ITEM_PASTE = 2
        const val ITEM_CUT = 3
        const val ITEM_SELECT_ALL = 4
        const val ITEM_AUTOFILL = 5
        const val ORDER_COPY = 0
        const val ORDER_PASTE = 1
        const val ORDER_CUT = 2
        const val ORDER_SELECT_ALL = 3
        const val ORDER_AUTOFILL = 4
    }
}

/**
 * Provides [AppTextToolbar] as the composition's [LocalTextToolbar]
 * for everything under [content]. The toolbar is bound to the
 * composition's own view (LocalView), the same view the platform
 * default would have used.
 */
@Composable
fun ProvideAppTextToolbar(content: @Composable () -> Unit) {
    val view = LocalView.current
    val toolbar = remember(view) { AppTextToolbar(view) }
    CompositionLocalProvider(LocalTextToolbar provides toolbar) {
        content()
    }
}
