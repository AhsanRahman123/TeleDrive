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
 * Android implements this over the fast-upload manager;
 * desktop provides null (rows hidden by capability flag).
 */
interface FastUploadController {
    val state: StateFlow<FastUploadLoginState>

    /** Eager setup on toggle-on / "Set up now", not inside an upload. */
    fun enableNow()

    /** 2FA password from the prompt; never stored or logged. */
    fun submitPassword(password: String)

    /** Re-read stored session/prefs into [state] (screen entry). */
    fun refresh()
}
