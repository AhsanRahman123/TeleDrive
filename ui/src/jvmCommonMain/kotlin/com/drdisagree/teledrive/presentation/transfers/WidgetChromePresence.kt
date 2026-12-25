package com.drdisagree.teledrive.presentation.transfers

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * App chrome reporting itself to the transfer widget, so the
 * pair yields instead of stacking under/over it: while a
 * snackbar is showing it wins the bottom zone and the
 * widget's safe area lifts by [snackbarLiftDp].
 *
 * Token-claim discipline matches SelectionBarPresence:
 * releasing the same token twice is a no-op.
 */
object WidgetChromePresence {

    private val snackbarClaims = mutableMapOf<Any, Float>()
    private val _snackbarLiftDp = MutableStateFlow(0f)
    val snackbarLiftDp: StateFlow<Float> = _snackbarLiftDp.asStateFlow()

    @Synchronized
    fun acquireSnackbar(liftDp: Float): Any {
        val token = Any()
        snackbarClaims[token] = liftDp.coerceAtLeast(0f)
        _snackbarLiftDp.value = snackbarClaims.values.maxOrNull() ?: 0f
        return token
    }

    @Synchronized
    fun releaseSnackbar(token: Any) {
        if (snackbarClaims.remove(token) != null) {
            _snackbarLiftDp.value =
                snackbarClaims.values.maxOrNull() ?: 0f
        }
    }
}

/** Snackbar height + air the widget yields when one is showing. */
const val WIDGET_SNACKBAR_LIFT_DP = 76f
