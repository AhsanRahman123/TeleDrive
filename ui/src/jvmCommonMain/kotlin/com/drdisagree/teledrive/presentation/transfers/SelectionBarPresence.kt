package com.drdisagree.teledrive.presentation.transfers

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * vc189 Note 8 — "a bottom selection action bar is showing" as a lift signal
 * for the Android transfer bottom strip.
 *
 * The strip is an overlay composed outside the NavHost (in
 * ProvidePlatformActions, on top of the whole app content), so it cannot see
 * the Files screen's selection state; the Files screen acquires a claim here
 * for exactly as long as its touch selection action bar is composed, and the
 * strip shell displaces itself upward by [liftDp] for that span. The strip's
 * own behaviour (content, tap, panel, hide-to-tab, hidden over media viewers)
 * is untouched — only its stacking position in Files changes.
 *
 * Claims are token-keyed and carry a lift in dp; the effective lift is the
 * MAXIMUM of the active claims, and releasing the same token twice is a
 * no-op — the same discipline as the media-viewer presence counter.
 */
class SelectionBarLiftCounter {

    private val claims = mutableMapOf<Any, Float>()

    private val _liftDp = MutableStateFlow(0f)

    /** Upward displacement the strip must apply right now, in dp. */
    val liftDp: StateFlow<Float> = _liftDp.asStateFlow()

    /** Takes a claim for [liftDp] and returns its token; pass it to [release]. */
    @Synchronized
    fun acquire(liftDp: Float): Any {
        val token = Any()
        claims[token] = liftDp.coerceAtLeast(0f)
        publish()
        return token
    }

    /** Drops the claim held by [token]; an unknown token is a no-op. */
    @Synchronized
    fun release(token: Any) {
        if (claims.remove(token) != null) publish()
    }

    private fun publish() {
        _liftDp.value = claims.values.maxOrNull() ?: 0f
    }
}

/**
 * The app-scoped [SelectionBarLiftCounter] the Files screen acquires from and
 * the Android transfer strip reads.
 */
object SelectionBarPresence {

    private val counter = SelectionBarLiftCounter()

    val liftDp: StateFlow<Float> get() = counter.liftDp

    fun acquire(liftDp: Float): Any = counter.acquire(liftDp)

    fun release(token: Any) = counter.release(token)
}

/**
 * How far the transfer strip lifts while the Files touch selection action bar
 * is showing: the bar itself is ~56 dp tall (21 dp icon + label + 2×8 dp
 * vertical padding, plus its surface padding) and sits 8 dp above the bottom
 * bar inset; 64 dp clears its top edge with a small breathing gap, so the
 * strip stacks directly above the bar instead of overlapping it.
 */
const val FILES_SELECTION_BAR_LIFT_DP = 64f

/**
 * vc238: "the mini-player bar is showing" as a lift signal for the
 * Android transfer bubble/strip, same discipline as
 * [SelectionBarPresence] but a separate claim: the mini-player and
 * the Files selection bar stack (selection bar above mini-player),
 * so their lifts ADD — a max() claim shared with the selection bar
 * would under-lift the strip by one layer. MainActivity sets this
 * while the mini-player overlay is visible; the shells subtract
 * [MINI_PLAYER_LIFT_DP] from their layout height, so bubble, strip,
 * panel and hidden tab all clear the mini-player. Desktop never
 * sets it (no mini-player), so desktop stacking is unchanged.
 */
object MiniPlayerPresence {

    private val _visible = MutableStateFlow(false)

    val visible: StateFlow<Boolean> get() = _visible.asStateFlow()

    fun setVisible(visible: Boolean) {
        _visible.value = visible
    }
}

/** Mini-player height (104dp since vc257's volume row) + its 8dp gap. */
const val MINI_PLAYER_LIFT_DP = 112f

/**
 * vc275 (Notes 40+44): "the island host is composed in the main
 * UI" — always true post-onboarding, dot included. The old
 * bubble/strip returns early on this (one island, no satellite),
 * while [MiniPlayerPresence] keeps its exact meaning (pill/card
 * actually showing, not dot) for bottom lift/inset, so the dot
 * reserves no permanent space. Desktop never sets it.
 */
object IslandOverlayPresence {

    private val _visible = MutableStateFlow(false)

    val visible: StateFlow<Boolean> get() = _visible.asStateFlow()

    fun setVisible(visible: Boolean) {
        _visible.value = visible
    }
}
