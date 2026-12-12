package com.drdisagree.teledrive.presentation.platform

import androidx.compose.runtime.staticCompositionLocalOf

/**
 * vc235 item 21: saving and opening one small text file (the settings
 * backup) through the platform's own file picker. Android uses
 * CreateDocument/OpenDocument, so the user chooses where the backup lives
 * (Downloads, Drive, anywhere) and can pick it back from the same place —
 * no storage permission, no fixed folder. Desktop uses its save/open
 * dialogs. Sharing goes through the existing [FileSharer].
 */
interface BackupFileActions {

    sealed interface SaveResult {
        data object Saved : SaveResult
        data object Canceled : SaveResult
        data class Failed(val message: String) : SaveResult
    }

    sealed interface OpenResult {
        data class Opened(val displayName: String, val text: String) : OpenResult
        data object Canceled : OpenResult
        data class Failed(val message: String) : OpenResult
    }

    fun saveTextFile(
        suggestedName: String,
        mimeType: String,
        text: String,
        onResult: (SaveResult) -> Unit
    )

    fun openTextFile(onResult: (OpenResult) -> Unit)
}

/** Null where a host does not provide it; the backup rows then stay hidden
 * instead of offering an action that cannot run. */
val LocalBackupFileActions = staticCompositionLocalOf<BackupFileActions?> { null }
