package com.drdisagree.teledrive.presentation.platform

import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf

interface PlatformScreens {

    @Composable
    fun Preview(
        onBack: () -> Unit,
        onEditNote: (String, String) -> Unit,
        // vc191 S2 (Note 7): the viewers' "Open containing folder" action —
        // (folderId, fileId) of the viewed file, routed by the NavHost to
        // Route.Files(folderId, fileId), the exact seam Search's existing
        // action uses.
        onOpenContainingFolder: (String?, String) -> Unit
    )

    @Composable
    fun LocalPreview(localPath: String, displayName: String, onBack: () -> Unit)
}

val LocalPlatformScreens = staticCompositionLocalOf<PlatformScreens> {
    error("PlatformScreens is not provided")
}
