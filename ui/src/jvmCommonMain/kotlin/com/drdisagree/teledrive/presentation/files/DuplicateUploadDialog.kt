package com.drdisagree.teledrive.presentation.files

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.drdisagree.teledrive.domain.model.DuplicateUploadChoice
import com.drdisagree.teledrive.domain.model.DuplicateUploadItem
import com.drdisagree.teledrive.presentation.common.Formatters
import com.drdisagree.teledrive.presentation.theme.space

/**
 * vc255 P0: one sheet for every duplicate in an upload batch. Nothing is
 * skipped, copied instead, or revived silently — he sees each file and
 * where the existing copy lives, then chooses once for the whole batch.
 * Dismissing (back / tap outside) is Cancel: nothing uploads.
 */
@Composable
fun DuplicateUploadDialog(
    items: List<DuplicateUploadItem>,
    restCount: Int,
    onChoice: (DuplicateUploadChoice) -> Unit,
    onOpenExistingFolder: (String) -> Unit
) {
    Dialog(
        onDismissRequest = { onChoice(DuplicateUploadChoice.CANCEL) },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = space.lg, vertical = space.xl)
                .widthIn(max = 560.dp),
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 6.dp
        ) {
            DuplicateUploadContent(
                items = items,
                restCount = restCount,
                onChoice = onChoice,
                onOpenExistingFolder = onOpenExistingFolder
            )
        }
    }
}

/** Pure content, rendered directly by the vc255 screenshot proof. */
@Composable
fun DuplicateUploadContent(
    items: List<DuplicateUploadItem>,
    restCount: Int,
    onChoice: (DuplicateUploadChoice) -> Unit,
    onOpenExistingFolder: (String) -> Unit
) {
    Column(modifier = Modifier.padding(space.lg)) {
        Text(
            text = if (items.size == 1) {
                "1 file is already in this drive"
            } else {
                "${items.size} files are already in this drive"
            },
            style = MaterialTheme.typography.titleLarge
        )
        Spacer(Modifier.height(space.sm))
        Text(
            text = "Nothing has been uploaded yet. Upload anyway keeps both " +
                "copies — the duplicate scanner can clean up later. " +
                if (restCount > 0) {
                    "The other $restCount file" +
                        (if (restCount == 1) "" else "s") +
                        " in this batch upload" +
                        (if (restCount == 1) "s" else "") +
                        " either way, unless you cancel."
                } else {
                    "Cancelling uploads nothing from this batch."
                },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(space.md))
        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 320.dp),
            verticalArrangement = Arrangement.spacedBy(space.sm)
        ) {
            items(items, key = { it.sourceIndex }) { item ->
                Column(modifier = Modifier.fillMaxWidth()) {
                    Text(
                        text = item.fileName,
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    val where = buildString {
                        if (item.relativeFolder.isNotEmpty()) {
                            append("In this upload: ")
                            append(item.relativeFolder)
                            append(" · ")
                        }
                        append(Formatters.bytes(item.sizeBytes))
                    }
                    Text(
                        text = where,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val existingFolderId = item.existingFolderId
                    Text(
                        text = "Existing copy: ${item.existingLocation}" +
                            if (existingFolderId != null) "  (tap to open)" else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (existingFolderId != null) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = if (existingFolderId != null) {
                            Modifier.clickable { onOpenExistingFolder(existingFolderId) }
                                .padding(vertical = 2.dp)
                        } else {
                            Modifier.padding(vertical = 2.dp)
                        }
                    )
                }
            }
        }
        Spacer(Modifier.height(space.md))
        HorizontalDivider()
        Spacer(Modifier.height(space.md))
        Button(
            onClick = { onChoice(DuplicateUploadChoice.UPLOAD_ANYWAY) },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = if (items.size == 1) {
                    "Upload anyway — keep both"
                } else {
                    "Upload anyway — keep both copies of all ${items.size}"
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.height(space.sm))
        OutlinedButton(
            onClick = { onChoice(DuplicateUploadChoice.SKIP_DUPLICATES) },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(
                text = if (restCount > 0) {
                    "Skip duplicates — upload the other $restCount"
                } else {
                    "Skip duplicates — upload nothing"
                },
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = { onChoice(DuplicateUploadChoice.CANCEL) }) {
                Text("Cancel upload")
            }
        }
    }
}
