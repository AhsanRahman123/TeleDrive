package com.drdisagree.teledrive.presentation.common

import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.files_import_preparing
import com.drdisagree.teledrive.resources.files_import_uploading
import com.drdisagree.teledrive.resources.files_import_uploading_copied
import com.drdisagree.teledrive.resources.files_import_uploading_duplicates
import com.drdisagree.teledrive.resources.files_import_uploading_failed
import com.drdisagree.teledrive.resources.files_import_uploading_restored
import com.drdisagree.teledrive.resources.files_queued_for_download
import com.drdisagree.teledrive.resources.files_queued_for_upload
import com.drdisagree.teledrive.resources.files_queued_partial
import com.drdisagree.teledrive.resources.message_download_queued
import com.drdisagree.teledrive.resources.message_upload_queued
import com.drdisagree.teledrive.resources.preview_archive_downloading_selected
import com.drdisagree.teledrive.resources.preview_archive_entries_saved
import com.drdisagree.teledrive.resources.preview_archive_entry_saved
import com.drdisagree.teledrive.resources.preview_archive_entry_saving
import com.drdisagree.teledrive.resources.snackbar_view_transfers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.collectLatest
import org.jetbrains.compose.resources.stringResource

/** Provided by AppNavHost so any screen can open Transfers from a snackbar action. */
val LocalOpenTransfers = staticCompositionLocalOf<(() -> Unit)?> { null }

/**
 * vc231: provided by a screen that owns a snackbar host (the preview
 * screens) so deep children — the HTML viewer's link-copy confirmation,
 * the archive list, the "Open with…" failure — can show a plain message
 * on that screen's swipe-dismissable snackbar instead of an
 * android.widget.Toast, which can never be swiped away. Same words,
 * same moment; only the surface changes. Null where no host exists.
 */
val LocalShowSnackbarMessage = staticCompositionLocalOf<((String) -> Unit)?> { null }

/**
 * vc231 duration policy, pinned explicitly instead of relying on the
 * Material3 default: a plain message gets the platform's standard
 * short duration and never overstays; only a message carrying an
 * action the user may need (View / View queue) gets the longer
 * action duration — and even that card can be swiped away.
 */
fun snackbarDurationFor(hasAction: Boolean): SnackbarDuration =
    // vc273 (extra 5): even action messages are Short. Long
    // kept "1 queued for download" / "Preparing files…" on
    // screen long after the transfer was already running —
    // stale words he could not trust. The View action is
    // still there for the short window, and Transfers is one
    // tap away in the island/notification anyway.
    SnackbarDuration.Short

/**
 * Replaces whatever is on screen: a queue would leave the newest result waiting behind stale text.
 * Transfer-related messages automatically get a View action when the app navigation is available.
 * Other messages may still expose one contextual action through [actionLabel].
 */
@Composable
fun CollectSnackbarMessages(
    messages: Flow<UiText>,
    hostState: SnackbarHostState,
    actionLabel: (UiText) -> String? = { null },
    onAction: (UiText) -> Unit = {}
) {
    val currentActionLabel = rememberUpdatedState(actionLabel)
    val currentOnAction = rememberUpdatedState(onAction)
    val currentOpenTransfers = rememberUpdatedState(LocalOpenTransfers.current)
    val viewTransfersLabel = stringResource(Res.string.snackbar_view_transfers)
    val currentViewTransfersLabel = rememberUpdatedState(viewTransfersLabel)

    LaunchedEffect(messages, hostState) {
        // vc273: collectLatest, never a launched queue. The old
        // scope.launch per message raced: a stale message could
        // win the host mutex and show after its replacement,
        // reading as current state. Now the newest message
        // cancels the previous show outright.
        messages.collectLatest { message ->
            val customLabel = currentActionLabel.value(message)
            val transferAction = message.isTransferMessage() && currentOpenTransfers.value != null
            val label = customLabel ?: if (transferAction) currentViewTransfersLabel.value else null
            hostState.currentSnackbarData?.dismiss()
            val dismissible = (message as? UiText.Plain)?.dismissible == true
            val result = hostState.showSnackbar(
                message = message.load(),
                actionLabel = label,
                withDismissAction = label != null || dismissible,
                duration = snackbarDurationFor(hasAction = label != null || dismissible)
            )
            if (result == SnackbarResult.ActionPerformed) {
                when {
                    customLabel != null -> currentOnAction.value(message)
                    transferAction -> currentOpenTransfers.value?.invoke()
                }
            }
        }
    }
}

fun UiText.isTransferMessage(): Boolean {
    // vc241: batch-enqueue summaries are plain text (grouped reasons have
    // no resource form) but keep the View -> Transfers action.
    if (this is UiText.Plain) return opensTransfers
    if (this !is UiText.Resource) return false
    return resource == Res.string.files_import_preparing ||
            resource == Res.string.files_import_uploading ||
            resource == Res.string.files_import_uploading_copied ||
            resource == Res.string.files_import_uploading_duplicates ||
            resource == Res.string.files_import_uploading_failed ||
            resource == Res.string.files_import_uploading_restored ||
            resource == Res.string.files_queued_for_upload ||
            resource == Res.string.files_queued_for_download ||
            resource == Res.string.files_queued_partial ||
            resource == Res.string.message_upload_queued ||
            resource == Res.string.message_download_queued ||
            // A file saved out of a ZIP lands in Downloads exactly like a normal
            // download, so its completion carries the same View -> Transfers action.
            resource == Res.string.preview_archive_entry_saved ||
            resource == Res.string.preview_archive_entries_saved ||
            // The same action from the moment an in-ZIP download starts, not
            // only when it finishes: the started messages are emitted at
            // download start (single entry and batch alike), mirroring the
            // queued message a normal Files download shows immediately.
            resource == Res.string.preview_archive_entry_saving ||
            resource == Res.string.preview_archive_downloading_selected
}
