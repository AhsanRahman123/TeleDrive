package com.drdisagree.teledrive.presentation.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.drdisagree.teledrive.core.files.FileKind
import com.drdisagree.teledrive.domain.model.DriveFile
import com.drdisagree.teledrive.presentation.common.Formatters

/**
 * vc235 items 13/14: a non-viewable file names its kind plainly — large type
 * icon/thumbnail (cached only; opening this downloads nothing), the kind in
 * words ("XAPK app package", "ZIP archive", "XYZ file"), name, extension,
 * size and downloaded state. Horizontal padding clears the prev/next arrows
 * at every width, so text never runs under them (his screenshot).
 */
@Composable
fun KindPlaceholder(
    file: DriveFile,
    description: String,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    val kind = FileKind.of(file)
    val extension = FileKind.extensionOf(file.name)
    Column(
        modifier = modifier
            .fillMaxSize()
            // Arrow clearance: prev/next discs sit at the side edges.
            .padding(horizontal = 76.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        FileThumbnail(
            file = file,
            // Single-file viewer placeholder, not a listing: no number.
            number = null,
            modifier = Modifier.size(104.dp),
            showDownloadedBadge = false
        )
        Spacer(Modifier.height(20.dp))
        Text(
            text = FileKind.placeholderTitle(file.name, file.mimeType, file.category),
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = file.name,
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = buildString {
                if (extension != null) append(".${extension} · ")
                append(Formatters.bytes(file.sizeBytes))
                append(" · ")
                append(if (file.hasLocalCopy) "Downloaded" else "Not downloaded")
                if (kind == FileKind.OTHER && extension == null) {
                    append(" · Unknown kind")
                }
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = description,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(20.dp))
            Button(onClick = onAction, shapes = ButtonDefaults.shapes()) {
                Text(actionLabel)
            }
        }
    }
}
