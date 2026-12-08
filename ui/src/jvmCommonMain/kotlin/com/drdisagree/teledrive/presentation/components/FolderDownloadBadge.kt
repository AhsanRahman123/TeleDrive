package com.drdisagree.teledrive.presentation.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.DownloadDone
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.drdisagree.teledrive.domain.model.FolderDownloadState

/** vc224 semantics labels (tests / accessibility read the state by these). */
const val FOLDER_DOWNLOADED_CONTENT_DESCRIPTION = "Folder downloaded"
const val FOLDER_PARTIAL_CONTENT_DESCRIPTION = "Folder partly downloaded"

private val BADGE_SCRIM = Color.Black.copy(alpha = 0.45f)

/**
 * vc224: the folder counterpart of the vc222 file badge, drawn at the
 * bottom-left of a folder's icon/thumbnail area — the one corner no other
 * overlay uses there (grid selection checkbox is TopEnd, name-line
 * star/pin icons live outside the icon area). Pure overlay: no size,
 * padding or layout changes when it appears.
 * FULL = dark circle + white DownloadDone tick (identical to the file badge).
 * PARTIAL = same circle + white Download down-arrow. NONE = nothing.
 */
@Composable
fun FolderDownloadBadge(
    state: FolderDownloadState,
    modifier: Modifier = Modifier,
    size: Dp = 16.dp
) {
    if (state == FolderDownloadState.NONE) return
    val (icon, description) = when (state) {
        FolderDownloadState.FULL -> Icons.Filled.DownloadDone to FOLDER_DOWNLOADED_CONTENT_DESCRIPTION
        FolderDownloadState.PARTIAL -> Icons.Filled.Download to FOLDER_PARTIAL_CONTENT_DESCRIPTION
        FolderDownloadState.NONE -> return
    }
    Box(
        modifier = modifier
            .size(size)
            .background(color = BADGE_SCRIM, shape = CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = description,
            modifier = Modifier.size(size * 0.66f),
            tint = Color.White
        )
    }
}
