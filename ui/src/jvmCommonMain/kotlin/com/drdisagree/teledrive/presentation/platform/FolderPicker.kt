package com.drdisagree.teledrive.presentation.platform

import androidx.compose.runtime.staticCompositionLocalOf

interface FolderPicker {

    fun pick(onPicked: (PickResult) -> Unit)

    /**
     * vc254: pick several folders for upload. Empty list means cancelled.
     * Default falls back to the single-folder pick.
     */
    fun pickMultiple(onPicked: (List<String>) -> Unit) {
        pick { result ->
            onPicked(
                when (result) {
                    is PickResult.Picked -> listOf(result.path)
                    else -> emptyList()
                }
            )
        }
    }
}

val LocalFolderPicker = staticCompositionLocalOf<FolderPicker> {
    error("FolderPicker is not provided")
}
