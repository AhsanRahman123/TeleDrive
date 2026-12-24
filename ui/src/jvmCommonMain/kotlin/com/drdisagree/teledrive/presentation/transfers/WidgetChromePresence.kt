package com.drdisagree.teledrive.presentation.transfers

import com.drdisagree.teledrive.domain.model.TransferWidgetKind
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * vc263: app chrome reporting itself to the widget coordinator,
 * so widgets yield instead of stacking under/over it.
 *
 * - Snackbar: while one is showing it wins the bottom zone; the
 *   coordinator lifts its safe rect by [snackbarLiftDp].
 * - Live forms: the coordinator publishes each widget's current
 *   form so Settings can say "Hidden / moving now / quiet when
 *   idle" truthfully instead of guessing.
 *
 * Token-claim discipline matches SelectionBarPresence: releasing
 * the same token twice is a no-op.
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

    private val _forms =
        MutableStateFlow<Map<TransferWidgetKind, WidgetForm>>(emptyMap())
    val forms: StateFlow<Map<TransferWidgetKind, WidgetForm>> =
        _forms.asStateFlow()

    fun publishForms(forms: Map<TransferWidgetKind, WidgetForm>) {
        if (_forms.value != forms) _forms.value = forms
    }

    /**
     * List clearance derived from the widgets' actual visible
     * bounds (vc263): how far above the bottom-stack inset the
     * lowest bottom-zone widget reaches, so a list's last row can
     * scroll clear of it. Zero when nothing sits in the bottom
     * zone — the old fixed 168dp bubble-era reserve is gone.
     */
    private val _bottomClearanceDp = MutableStateFlow(0f)
    val bottomClearanceDp: StateFlow<Float> =
        _bottomClearanceDp.asStateFlow()

    fun publishBottomClearance(clearanceDp: Float) {
        val next = clearanceDp.coerceAtLeast(0f)
        if (_bottomClearanceDp.value != next) {
            _bottomClearanceDp.value = next
        }
    }
}

/** Snackbar height + air the widgets yield when one is showing. */
const val WIDGET_SNACKBAR_LIFT_DP = 76f
