package com.drdisagree.teledrive.presentation.preview

import com.drdisagree.teledrive.domain.model.BackupState
import com.drdisagree.teledrive.domain.model.FileCategory
import java.io.File
import kotlinx.coroutines.launch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc241: local-only archive rows were dead on Android — the list installed
 * no click handler for them and local ZIP/CBZ listings were never stored,
 * so tap/download/extract could not run. These drive the real
 * [PreviewViewModel] over a local-only ZIP and CBZ on disk: listing stored,
 * row tap previews, row download extracts, Extract all saves every entry.
 */
class LocalArchiveRowsVmTest {

    private fun localOnlyFile(
        name: String,
        mimeType: String,
        bytes: ByteArray,
        root: File
    ): Pair<com.drdisagree.teledrive.domain.model.DriveFile, File> {
        val local = File(root, name).apply { writeBytes(bytes) }
        val file = previewDriveFile(
            id = "local-$name",
            name = name,
            mimeType = mimeType,
            category = FileCategory.ARCHIVE,
            sizeBytes = bytes.size.toLong()
        ).copy(
            localPath = local.absolutePath,
            chatId = null,
            messageId = null,
            remoteFileId = null,
            remoteUniqueId = null,
            backupState = BackupState.NONE
        )
        return file to local
    }

    @Test
    fun `local only zip rows preview download and extract all`() = runVmTest {
        val root = createTempDir("vc241-local-zip")
        val entries = listOf(
            "pic.jpg" to ByteArray(64) { 9 },
            "notes.txt" to "hello local".toByteArray(),
            "dir/data.bin" to ByteArray(32) { 3 }
        )
        val (file, _) = localOnlyFile(
            "local.zip", "application/zip", buildZipBytes(entries), root
        )
        val writer = PreviewFakeDownloadWriter()
        val viewModel = buildPreviewViewModel(file, root, downloadWriter = writer)
        val collectJob = launch { viewModel.contentFor(file).collect {} }
        try {
            awaitPreviewCondition("local listing stored") {
                viewModel.uiState.value.archiveListings.containsKey(file.id)
            }
            assertEquals(
                entries.map { it.first },
                viewModel.uiState.value.archiveListings.getValue(file.id).map { it.name }
            )

            viewModel.onArchiveEntryTap(file, 0)
            awaitPreviewCondition("local image preview published") {
                viewModel.uiState.value.archivePreview?.entryIndex == 0
            }
            assertTrue(
                viewModel.uiState.value.archivePreview is ArchiveEntryPreview.Image
            )
            viewModel.dismissArchivePreview()

            viewModel.downloadArchiveEntry(file, 1)
            awaitPreviewCondition("local entry extracted") {
                writer.writtenNames == listOf("notes.txt")
            }

            viewModel.extractAllArchiveEntries(file)
            awaitPreviewCondition("extract all saved every entry") {
                writer.writtenNames.sorted() ==
                    listOf("data.bin", "notes.txt", "notes.txt", "pic.jpg")
            }
            awaitPreviewCondition("busy cleared after extract all") {
                viewModel.uiState.value.archiveEntryBusyIndex == null &&
                    viewModel.uiState.value.archiveBatchProgress == null
            }
        } finally {
            collectJob.cancel()
        }
    }

    @Test
    fun `local only cbz rows preview comic pages in order`() = runVmTest {
        val root = createTempDir("vc241-local-cbz")
        val entries = listOf(
            "001.jpg" to ByteArray(64) { 1 },
            "002.jpg" to ByteArray(64) { 2 }
        )
        val (file, _) = localOnlyFile(
            "comic.cbz",
            "application/vnd.comicbook+zip",
            buildZipBytes(entries),
            root
        )
        val viewModel = buildPreviewViewModel(file, root)
        val collectJob = launch { viewModel.contentFor(file).collect {} }
        try {
            awaitPreviewCondition("local cbz listing stored") {
                viewModel.uiState.value.archiveListings.containsKey(file.id)
            }
            viewModel.onArchiveEntryTap(file, 1)
            awaitPreviewCondition("local cbz page preview published") {
                viewModel.uiState.value.archivePreview?.entryIndex == 1
            }
            assertEquals(listOf(0, 1), viewModel.uiState.value.archivePreviewEntries)
        } finally {
            collectJob.cancel()
        }
    }

    private fun createTempDir(prefix: String): File =
        java.nio.file.Files.createTempDirectory(prefix).toFile()
            .apply { deleteOnExit() }
}
