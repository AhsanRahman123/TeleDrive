package com.drdisagree.teledrive.core.fastupload

import com.drdisagree.teledrive.core.telegram.TelegramClient
import com.drdisagree.teledrive.core.transfer.FastUploadController
import com.drdisagree.teledrive.core.transfer.FastUploadLoginDetail
import com.drdisagree.teledrive.core.transfer.FastUploadLoginState
import com.drdisagree.teledrive.domain.repository.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * vc284: Settings-facing controller. Toggle-on calls
 * [enableNow] so the second login is set up eagerly with a
 * visible state, instead of vc283's lazy creation hidden
 * inside the first eligible upload.
 *
 * vc285: also carries the detail-sheet model. The vc284
 * state row was a dead tap (Ready early-return, Enabling
 * no-op); the row now opens a sheet fed by [detail], with
 * working recheck and remove actions whose progress and
 * plain-words result land back in [detail].
 */
class AndroidFastUploadController(
    private val manager: FastUploadManager,
    private val telegramClient: TelegramClient,
    private val settingsRepository: SettingsRepository
) : FastUploadController {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override val state: StateFlow<FastUploadLoginState> =
        manager.loginState

    private val _detail = MutableStateFlow(
        FastUploadLoginDetail(
            deviceName = manager.declaredDeviceModel()
        )
    )
    override val detail: StateFlow<FastUploadLoginDetail> =
        _detail.asStateFlow()

    init {
        // Keep the sheet model in step with every state the
        // manager publishes (setup attempts, ready, failure),
        // including changes that start outside the sheet.
        scope.launch {
            manager.loginState.collect { loginState ->
                _detail.update {
                    it.copy(
                        state = loginState,
                        hasStoredSession = manager.hasBoundSession()
                    )
                }
            }
        }
    }

    private fun host() = FastUploadManager.Host(
        confirmQr = { link ->
            telegramClient.confirmQrCodeAuthentication(link)
        },
        currentUserId = {
            runCatching { telegramClient.getCurrentUser().id }
                .getOrNull()
        },
        getDocument = { chatId, messageId ->
            telegramClient.getDocument(chatId, messageId)
        },
        isPremium = {
            runCatching { telegramClient.getCurrentUser().isPremium }
                .getOrDefault(false)
        }
    )

    private suspend fun refreshAccountName() {
        val name = runCatching {
            val user = telegramClient.getCurrentUser()
            val full = listOf(user.firstName, user.lastName)
                .filter { it.isNotBlank() }
                .joinToString(" ")
            when {
                full.isNotBlank() && !user.username.isNullOrBlank() ->
                    "$full (@${user.username})"
                full.isNotBlank() -> full
                !user.username.isNullOrBlank() -> "@${user.username}"
                else -> null
            }
        }.getOrNull()
        if (name != null) {
            _detail.update { it.copy(accountName = name) }
        }
    }

    private fun publish(
        busy: Boolean = _detail.value.busy,
        message: String? = _detail.value.actionMessage
    ) {
        _detail.update {
            it.copy(
                state = manager.loginState.value,
                hasStoredSession = manager.hasBoundSession(),
                busy = busy,
                actionMessage = message
            )
        }
    }

    override fun enableNow() {
        if (state.value is FastUploadLoginState.Enabling) return
        scope.launch {
            refreshAccountName()
            runCatching { manager.ensureEnabled(host(), eager = true) }
            publish()
        }
    }

    override fun recheck() {
        if (_detail.value.busy) return
        scope.launch {
            publish(busy = true, message = null)
            refreshAccountName()
            val outcome = runCatching { manager.recheck(host()) }
                .getOrElse {
                    publish(
                        busy = false,
                        message = "Check did not finish — " +
                            "try again in a moment."
                    )
                    return@launch
                }
            val message = when (outcome) {
                is FastUploadManager.DetailActionOutcome.Done ->
                    when (outcome.enable) {
                        FastUploadManager.EnableOutcome.Ready ->
                            "Checked just now — the second login " +
                                "is ready and bound to this account."
                        FastUploadManager.EnableOutcome.NeedsPassword ->
                            "Checked just now — the second login " +
                                "needs your 2FA password to finish."
                        is FastUploadManager.EnableOutcome.Failed ->
                            "Check finished — setup did not " +
                                "complete. The reason is shown above."
                        is FastUploadManager.EnableOutcome.Blocked ->
                            "Check finished — fast upload is " +
                                "blocked right now. The reason " +
                                "is shown above."
                    }
                FastUploadManager.DetailActionOutcome.BusyUploading ->
                    "A fast upload is running right now, so " +
                        "the second login is in use and working. " +
                        "Recheck again after it finishes."
                FastUploadManager.DetailActionOutcome.BusyEnabling ->
                    "Setup is already running — wait for it " +
                        "to finish, then recheck."
            }
            publish(busy = false, message = message)
        }
    }

    override fun removeLogin() {
        if (_detail.value.busy) return
        scope.launch {
            publish(busy = true, message = null)
            val outcome = runCatching { manager.removeLogin() }
                .getOrElse {
                    publish(
                        busy = false,
                        message = "Remove did not finish — " +
                            "the second login is still saved. " +
                            "Try again in a moment."
                    )
                    return@launch
                }
            if (outcome is
                FastUploadManager.DetailActionOutcome.Done
            ) {
                // Toggle off only once removal really landed,
                // so a refused removal (upload running) never
                // leaves toggle, row and sheet disagreeing.
                // Next large upload also cannot silently
                // re-create the login the user just removed.
                settingsRepository.update {
                    it.copy(fastUploadEnabled = false)
                }
            }
            val message = when (outcome) {
                is FastUploadManager.DetailActionOutcome.Done ->
                    "Second login removed from this phone and " +
                        "logged out. Fast upload is off; set it " +
                        "up again any time below."
                FastUploadManager.DetailActionOutcome.BusyUploading ->
                    "A fast upload is running right now, so " +
                        "the second login was not removed. " +
                        "Try again after it finishes."
                FastUploadManager.DetailActionOutcome.BusyEnabling ->
                    "Setup is running right now, so the second " +
                        "login was not removed. Wait for setup " +
                        "to finish, then remove it."
            }
            publish(busy = false, message = message)
        }
    }

    override fun submitPassword(password: String) {
        if (password.isEmpty()) return
        scope.launch {
            runCatching { manager.submitPassword(host(), password) }
            publish()
        }
    }

    override fun refresh() {
        scope.launch {
            manager.refreshLoginState()
            refreshAccountName()
            publish()
        }
    }
}
