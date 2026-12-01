package com.drdisagree.teledrive.presentation.transfers

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * vc188 Note 8 — "a media viewer is open" as a presence signal for the transfer
 * widget. The widget overlay is composed outside the NavHost (in
 * ProvidePlatformActions, on top of the whole app content), so it cannot see
 * the current route; the viewer screens themselves acquire a claim here for
 * exactly as long as they are composed, and the widget shells read [isOpen].
 *
 * Claims are token-keyed (a simple refcount over distinct tokens): one viewer
 * screen disposing can never clear another screen's claim, and releasing the
 * same token twice is a no-op. Pure logic over a [StateFlow], unit-testable
 * without Compose like [bubbleVisibility].
 */
class ViewerPresenceCounter {

    private val tokens = mutableSetOf<Any>()

    private val _isOpen = MutableStateFlow(false)

    /** True while at least one viewer screen holds a claim. */
    val isOpen: StateFlow<Boolean> = _isOpen.asStateFlow()

    /** Takes a claim and returns its token; pass that exact token to [release]. */
    @Synchronized
    fun acquire(): Any {
        val token = Any()
        tokens += token
        _isOpen.value = true
        return token
    }

    /** Drops the claim held by [token]; an unknown or already-released token is a no-op. */
    @Synchronized
    fun release(token: Any) {
        if (tokens.remove(token)) {
            _isOpen.value = tokens.isNotEmpty()
        }
    }
}

/**
 * The app-scoped [ViewerPresenceCounter] the viewer screens acquire from and
 * the transfer widget reads. Acquired by PreviewScreen (which also covers the
 * in-zip entry overlay, composed inside it) and LocalPreviewScreen.
 */
object MediaViewerPresence {

    private val counter = ViewerPresenceCounter()

    val isOpen: StateFlow<Boolean> get() = counter.isOpen

    fun acquire(): Any = counter.acquire()

    fun release(token: Any) = counter.release(token)
}
