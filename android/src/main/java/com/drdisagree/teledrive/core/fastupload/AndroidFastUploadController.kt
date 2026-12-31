package com.drdisagree.teledrive.core.fastupload

import com.drdisagree.teledrive.core.telegram.TelegramClient
import com.drdisagree.teledrive.core.transfer.FastUploadController
import com.drdisagree.teledrive.core.transfer.FastUploadLoginState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * vc284: Settings-facing controller. Toggle-on calls
 * [enableNow] so the second login is set up eagerly with a
 * visible state, instead of vc283's lazy creation hidden
 * inside the first eligible upload.
 */
class AndroidFastUploadController(
    private val manager: FastUploadManager,
    private val telegramClient: TelegramClient
) : FastUploadController {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override val state: StateFlow<FastUploadLoginState> =
        manager.loginState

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
        }
    )

    override fun enableNow() {
        if (state.value is FastUploadLoginState.Enabling) return
        scope.launch {
            manager.ensureEnabled(host(), eager = true)
        }
    }

    override fun submitPassword(password: String) {
        if (password.isEmpty()) return
        scope.launch {
            manager.submitPassword(host(), password)
        }
    }

    override fun refresh() {
        scope.launch {
            manager.refreshLoginState()
        }
    }
}
