package com.drdisagree.teledrive.presentation.transfers

import com.drdisagree.teledrive.domain.model.TransferState
import com.drdisagree.teledrive.domain.model.TransferTask

/** The "open" actions a finished Transfers row's menu can offer, in menu order. */
enum class TransferOpenAction {
    /** Open the file in the app's own viewer/player (the Files/preview machinery). */
    OPEN_IN_APP,

    /** Hand the local file to the Android system chooser for other apps. */
    OPEN_WITH
}

/**
 * Which open actions a transfer row may show. Only a COMPLETED record gets any:
 *
 * - [TransferOpenAction.OPEN_IN_APP] needs the drive [TransferTask.fileId],
 *   because the in-app preview resolves a file row by id — or, for a
 *   report-only archive row, a present [TransferTask.localPath], because the
 *   local preview (vc181) resolves the saved file by path instead.
 * - [TransferOpenAction.OPEN_WITH] is ALWAYS offered for a completed record
 *   (vc210). It used to be gated at menu-composition time on
 *   `fileOpenerAvailable && !localPath.isNullOrBlank() && (isIncoming ||
 *   isReportOnly)`, and that gate is exactly why the item intermittently
 *   vanished: a completed download's own [TransferTask.localPath] is never
 *   written by the transfer itself (the repository resolves it afterwards
 *   from the file row via fileId — see TransferRepositoryImpl
 *   `withFileLocalPaths` — and split completion even clears the transfer
 *   row's copy), so any row whose file-row path had not landed, was blank,
 *   or belonged to a type outside the incoming/report-only pair (completed
 *   UPLOAD / BACKUP rows carry a perfectly openable local source file)
 *   silently lost the menu item while keeping "Open in Pranto Drive".
 *   There is no intent-resolution step in this path at all (proved by
 *   search: no `queryIntentActivities` / `resolveActivity` anywhere in the
 *   transfers open-with wiring; the Android opener builds the chooser
 *   unconditionally and returns a Boolean). Presence is therefore now
 *   deterministic — the item always shows for a completed entry — and
 *   availability is resolved at TAP time by [resolveOpenWith], with an
 *   honest failure message ([openWithFailureMessage]) when there is truly
 *   nothing to hand to another app. [fileOpenerAvailable] is kept in the
 *   signature for call-site compatibility; it no longer gates presence.
 */
fun completedTransferOpenActions(
    transfer: TransferTask,
    fileOpenerAvailable: Boolean
): Set<TransferOpenAction> {
    if (transfer.state != TransferState.COMPLETED) return emptySet()
    val actions = mutableSetOf<TransferOpenAction>()
    if (transfer.fileId != null || transfer.hasLocalPreviewTarget()) {
        actions += TransferOpenAction.OPEN_IN_APP
    }
    actions += TransferOpenAction.OPEN_WITH
    return actions
}

/** The tap-time resolution of a completed row's "Open with…" action (vc210). */
sealed interface OpenWithResolution {
    /** A local file exists to hand to the platform opener. */
    data class Ready(val path: String) : OpenWithResolution

    /** The record carries no local file on this device to open externally. */
    data object NoLocalFile : OpenWithResolution

    /** This platform provides no external-app opener at all. */
    data object NoFileOpener : OpenWithResolution
}

/**
 * Resolve "Open with…" at TAP time — never at menu-composition time, so the
 * menu item's presence cannot flicker with data that arrives asynchronously
 * (a completed row's local path is patched in from the file row after the
 * row itself, per the [completedTransferOpenActions] history above).
 */
fun resolveOpenWith(
    transfer: TransferTask,
    fileOpenerAvailable: Boolean
): OpenWithResolution {
    if (!fileOpenerAvailable) return OpenWithResolution.NoFileOpener
    val path = transfer.localPath?.takeIf { it.isNotBlank() }
        ?: return OpenWithResolution.NoLocalFile
    return OpenWithResolution.Ready(path)
}

/**
 * The honest user-facing message for an "Open with…" tap that cannot open
 * anything, or null when the tap opened (or will open) the chooser. Shown by
 * the caller; never used to hide the menu item in advance.
 */
fun openWithFailureMessage(resolution: OpenWithResolution): String? = when (resolution) {
    is OpenWithResolution.Ready -> null
    OpenWithResolution.NoLocalFile ->
        "No local file for this transfer on this device yet"
    OpenWithResolution.NoFileOpener ->
        "Opening with other apps is not available on this device"
}

/** The honest message when the platform opener itself reports failure at tap time. */
const val OPEN_WITH_NO_HANDLER_MESSAGE = "No app found to open this file"

/**
 * Whether a completed row without a drive file id can still be opened in the
 * app's own viewer from the local file it carries: exactly the report-only
 * archive rows (and any incoming row in the same shape). Uploads are excluded —
 * their localPath is the source file, not a downloaded copy to preview from
 * Transfers.
 */
internal fun TransferTask.hasLocalPreviewTarget(): Boolean =
    state == TransferState.COMPLETED &&
        fileId == null &&
        !localPath.isNullOrBlank() &&
        (type.isIncoming || type.isReportOnly)

/** Where tapping a Transfers row should go. Pure, so the matrix is host-testable. */
sealed interface TransferRowTapTarget {
    /** Normal row: the existing in-app preview route, resolved by drive file id. */
    data class InApp(val fileId: String) : TransferRowTapTarget

    /** Archive (report-only) row: the in-app local preview, resolved by saved path. */
    data class LocalPreview(val localPath: String, val displayName: String) : TransferRowTapTarget

    /** Row tap does nothing, exactly as before vc181. */
    data object None : TransferRowTapTarget
}

/**
 * The row-tap target for [transfer]: COMPLETED rows only. A row with a
 * [TransferTask.fileId] keeps its exact existing route; a row without one but
 * with a usable local path opens that path in the local preview; everything
 * else (non-completed rows, uploads without a fileId, blank path) is [None].
 */
fun completedTransferRowTap(transfer: TransferTask): TransferRowTapTarget {
    if (transfer.state != TransferState.COMPLETED) return TransferRowTapTarget.None
    transfer.fileId?.let { return TransferRowTapTarget.InApp(it) }
    if (transfer.hasLocalPreviewTarget()) {
        return TransferRowTapTarget.LocalPreview(
            localPath = transfer.localPath.orEmpty(),
            displayName = transfer.displayName
        )
    }
    return TransferRowTapTarget.None
}
