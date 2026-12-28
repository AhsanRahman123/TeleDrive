package com.drdisagree.teledrive.core.transfer

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.drdisagree.teledrive.core.common.AppNotifications
import com.drdisagree.teledrive.domain.repository.TransferRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/**
 * vc275 (Note 12): Pause all / Resume / Cancel all from the live
 * transfer notification, calling the same repository methods the
 * Transfers screen uses. Exported=false; only our own
 * PendingIntents reach it.
 */
class TransferActionReceiver : BroadcastReceiver(), KoinComponent {

    private val transferRepository: TransferRepository by inject()

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val pending = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                when (action) {
                    AppNotifications.ACTION_TRANSFER_PAUSE_ALL ->
                        transferRepository.pauseAll()
                    AppNotifications.ACTION_TRANSFER_RESUME_ALL ->
                        transferRepository.resumeAll()
                    AppNotifications.ACTION_TRANSFER_CANCEL_ALL ->
                        transferRepository.cancelAll()
                }
            } finally {
                pending.finish()
            }
        }
    }
}
