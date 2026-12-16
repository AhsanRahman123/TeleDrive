package com.drdisagree.teledrive.presentation.preview

import com.drdisagree.teledrive.core.files.MimeTypes
import com.drdisagree.teledrive.core.files.archiveTextReadLimitBytes
import com.drdisagree.teledrive.core.files.formatPreviewText
import java.io.File

/**
 * vc241: builds the in-archive preview for an already-extracted entry temp
 * file. Extracted verbatim from PreviewViewModel.loadArchivePreview so the
 * local-archive browser (LocalPreviewScreen, no DriveFile) renders entries
 * through the exact same kind dispatch as the Files route — image / audio /
 * video / PDF keep the temp file (caller deletes it with the preview),
 * document and text read bounded content out of it and delete it here.
 * Runs on the caller's IO thread; never call on the main thread.
 */
fun buildArchiveEntryPreview(
    action: ArchiveEntryTapAction,
    entry: ArchiveEntry,
    entryIndex: Int,
    temp: File
): ArchiveEntryPreview {
    val displayName = archiveEntryDisplayName(entry)
    return when (action) {
        ArchiveEntryTapAction.PREVIEW_IMAGE ->
            ArchiveEntryPreview.Image(displayName, temp.absolutePath, entryIndex)
        ArchiveEntryTapAction.PLAY_AUDIO ->
            ArchiveEntryPreview.Audio(displayName, temp.absolutePath, entryIndex)
        ArchiveEntryTapAction.PREVIEW_PDF ->
            ArchiveEntryPreview.Pdf(displayName, temp.absolutePath, entryIndex)
        ArchiveEntryTapAction.PREVIEW_DOCUMENT -> {
            val extraction = try {
                extractDocumentText(temp)
            } finally {
                temp.delete()
            }
            when (extraction) {
                is DocumentExtraction.Text -> ArchiveEntryPreview.Text(
                    displayName,
                    extraction.text,
                    entryIndex,
                    truncated = extraction.truncated
                )
                DocumentExtraction.DrmProtected -> throw DocumentPreviewException(
                    "\"$displayName\" is DRM-protected and cannot be opened here."
                )
                DocumentExtraction.Failed -> throw DocumentPreviewException(
                    "Could not read \"$displayName\"."
                )
            }
        }
        ArchiveEntryTapAction.PLAY_VIDEO ->
            ArchiveEntryPreview.Video(displayName, temp.absolutePath, entryIndex)
        ArchiveEntryTapAction.PREVIEW_TEXT -> {
            val entryMime = MimeTypes.fromFileName(entry.name)
            // vc203: bounded read, mirroring
            // PreviewContentResolver.readTextBytes — never the whole entry
            // into the heap. vc214: an HTML entry reads at the standalone
            // HTML route's budget (see archiveTextReadLimitBytes).
            val isHtmlEntry = MimeTypes.isHtml(entryMime)
            val readLimit = archiveTextReadLimitBytes(isHtmlEntry)
            val truncated = temp.length() > readLimit
            val rawText = try {
                temp.inputStream().use { stream ->
                    val buffer = ByteArray(readLimit)
                    var read = 0
                    while (read < readLimit) {
                        val count = stream.read(buffer, read, readLimit - read)
                        if (count <= 0) break
                        read += count
                    }
                    buffer.copyOf(read).toString(Charsets.UTF_8)
                }
            } finally {
                // Also on a failed read: the temp never outlives the build.
                temp.delete()
            }
            val text = formatPreviewText(rawText, entryMime)
            ArchiveEntryPreview.Text(
                displayName,
                text,
                entryIndex,
                isMarkdown = MimeTypes.isMarkdown(entryMime),
                isHtml = MimeTypes.isHtml(entryMime),
                truncated = truncated
            )
        }
        ArchiveEntryTapAction.DOWNLOAD -> error("unreachable")
    }
}

/** Deletes the temp file a preview owns, if it owns one. */
fun deleteArchiveEntryPreviewTemp(preview: ArchiveEntryPreview) {
    when (preview) {
        is ArchiveEntryPreview.Image -> File(preview.path).delete()
        is ArchiveEntryPreview.Audio -> File(preview.path).delete()
        is ArchiveEntryPreview.Pdf -> File(preview.path).delete()
        is ArchiveEntryPreview.Video -> File(preview.path).delete()
        is ArchiveEntryPreview.VideoPlaceholder -> Unit
        is ArchiveEntryPreview.Text -> Unit
    }
}
