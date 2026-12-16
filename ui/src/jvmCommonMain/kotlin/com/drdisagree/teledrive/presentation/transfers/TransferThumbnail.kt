package com.drdisagree.teledrive.presentation.transfers

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import com.drdisagree.teledrive.core.files.MimeTypes
import com.drdisagree.teledrive.core.media.ThumbnailModel
import com.drdisagree.teledrive.domain.model.FileCategory
import com.drdisagree.teledrive.domain.model.TransferTask
import com.drdisagree.teledrive.presentation.components.FileTypePlaceholder
import com.drdisagree.teledrive.presentation.components.NumberPillOverlay
import com.drdisagree.teledrive.core.files.FileKind
import com.drdisagree.teledrive.presentation.components.typeLabelFontSizeSp
import com.drdisagree.teledrive.presentation.components.typePlaceholderIconSizeDp

/** The category comes from the file name because a transfer can outlive its file record. */
@Composable
fun TransferThumbnail(
    transfer: TransferTask,
    modifier: Modifier = Modifier,
    /** vc241: 1-based position in the visible sectioned transfers listing. */
    number: Int
) {
    val mimeType = remember(transfer.displayName) { MimeTypes.fromFileName(transfer.displayName) }
    val category = remember(mimeType) { FileCategory.fromMimeType(mimeType) }
    val canHaveThumbnail = transfer.fileId != null &&
            (category == FileCategory.IMAGE || category == FileCategory.VIDEO || MimeTypes.isApk(mimeType, transfer.displayName))
    var failed by remember(transfer.fileId) { mutableStateOf(false) }
    var loaded by remember(transfer.fileId) { mutableStateOf(false) }

    Box(
        modifier = modifier
            .size(44.dp)
            .clip(MaterialTheme.shapes.medium)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest),
        contentAlignment = Alignment.Center
    ) {
        val fileId = transfer.fileId
        if (canHaveThumbnail && fileId != null && !failed) {
            AsyncImage(
                model = ThumbnailModel(fileId),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                onError = { failed = true },
                onSuccess = { loaded = true }
            )
        } else {
            // vc189 Note 18: same shared TypeLabelSizing rule as every other
            // layout, keyed on this 44 dp slot (was a fixed 9 sp).
            FileTypePlaceholder(
                name = transfer.displayName,
                mimeType = mimeType,
                category = category,
                iconSize = typePlaceholderIconSizeDp(44f).dp,
                labelSize = (typeLabelFontSizeSp(44f) ?: 12f).sp,
                showLabel = typeLabelFontSizeSp(44f) != null
            )
        }
        NumberPillOverlay(
            number = number,
            kindLabel = FileKind.of(transfer.displayName, mimeType, category).label,
            tileDp = 44f,
            realThumbnail = loaded
        )
    }
}
