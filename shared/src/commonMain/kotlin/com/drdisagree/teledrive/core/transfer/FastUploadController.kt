package com.drdisagree.teledrive.core.transfer

import kotlinx.coroutines.flow.StateFlow

/**
 * vc284: second-login state the Settings screen can show.
 * vc283 created the login lazily inside the first eligible
 * upload with no UI stage at all, so "toggle on" said nothing
 * about whether fast upload could ever engage. Every state
 * here is named in plain words on the Advanced screen.
 */
sealed interface FastUploadLoginState {
    /** Toggle off, or never set up. */
    data object NotEnabled : FastUploadLoginState

    /** Eager setup running (QR confirm attempts in flight). */
    data class Enabling(val attempt: Int) : FastUploadLoginState

    /** Second login bound to this account; lanes can engage. */
    data object Ready : FastUploadLoginState

    /**
     * Account has 2FA: setup is parked, session kept, waiting
     * for the password prompt. Never a wipe-loop (vc283 wiped
     * and fell back on every upload for 2FA accounts).
     */
    data class NeedsPassword(val hint: String?) : FastUploadLoginState

    /** Setup failed; [reason] is plain words for the screen. */
    data class Failed(val reason: String) : FastUploadLoginState

    /** Named blocker (proxy on, engine missing, ...). */
    data class Blocked(val reason: String) : FastUploadLoginState
}

/**
 * vc285: everything the second-login detail sheet shows.
 * Pranto tapped the vc284 state row and nothing happened
 * (Ready tap hit the eager early-return, Enabling tap was
 * a literal no-op), so the row now always opens a sheet
 * carrying this detail plus working recheck/remove actions.
 */
data class FastUploadLoginDetail(
    val state: FastUploadLoginState =
        FastUploadLoginState.NotEnabled,
    /** Signed-in account the second login is bound to. */
    val accountName: String? = null,
    /** Name the second login shows in Telegram Devices. */
    val deviceName: String = FastUploadProof.DEVICE_MODEL,
    /** A second-login session is stored on this phone. */
    val hasStoredSession: Boolean = false,
    /** Recheck/remove running: sheet shows animated progress. */
    val busy: Boolean = false,
    /** Plain-words result of the last recheck/remove. */
    val actionMessage: String? = null
)

/**
 * Android implements this over the fast-upload manager;
 * desktop provides null (rows hidden by capability flag).
 */
interface FastUploadController {
    val state: StateFlow<FastUploadLoginState>

    /** vc285 detail-sheet model, kept in step with [state]. */
    val detail: StateFlow<FastUploadLoginDetail>

    /** Eager setup on toggle-on / "Set up now", not inside an upload. */
    fun enableNow()

    /**
     * vc285: re-verify the second login for real (native
     * authorized check, not the eager Ready early-return),
     * or set it up if none is stored. Result lands in
     * [detail] state + actionMessage.
     */
    fun recheck()

    /**
     * vc285: log the second login out and wipe it. The
     * caller turns the Fast upload toggle off so toggle,
     * row and sheet all agree; re-enable is toggle-on or
     * "Set up" in the sheet.
     */
    fun removeLogin()

    /** 2FA password from the prompt; never stored or logged. */
    fun submitPassword(password: String)

    /** Re-read stored session/prefs into [state] (screen entry). */
    fun refresh()
}
