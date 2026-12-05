package com.drdisagree.teledrive.presentation.transfers

import com.drdisagree.teledrive.domain.model.TransferState
import com.drdisagree.teledrive.domain.model.TransferTask
import com.drdisagree.teledrive.domain.model.TransferType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The finished-row menu model behind "Open in Pranto Drive" / "Open with…".
 * The vc179 regression: report-only ARCHIVE_DOWNLOAD rows carry a localPath on
 * completion but have no fileId and are not isIncoming, so the old wiring
 * (fileId for in-app, isIncoming for open-with) left their menu with only
 * Details.
 */
class TransferOpenActionsTest {

    private fun task(
        type: TransferType = TransferType.DOWNLOAD,
        state: TransferState = TransferState.COMPLETED,
        fileId: String? = "file-1",
        localPath: String? = "/storage/emulated/0/Download/song.mp3"
    ) = TransferTask(
        id = "transfer-1",
        type = type,
        fileId = fileId,
        displayName = "song.mp3",
        sizeBytes = 100,
        transferredBytes = 100,
        state = state,
        priority = 0,
        errorMessage = null,
        speedBytesPerSecond = 0,
        createdAt = 0,
        updatedAt = 0,
        completedAt = 0,
        localPath = localPath
    )

    @Test
    fun `completed download with file and local path offers both open actions`() {
        assertEquals(
            setOf(TransferOpenAction.OPEN_IN_APP, TransferOpenAction.OPEN_WITH),
            completedTransferOpenActions(task(), fileOpenerAvailable = true)
        )
    }

    @Test
    fun `completed archive download offers open with from its local path`() {
        // Report-only record: no fileId (nothing for the id-based preview to
        // resolve), but the extracted file is on disk, so Open with… must show.
        // Since vc181 it also offers Open in Pranto Drive, routed to the
        // local-path preview instead of the id-based one.
        val actions = completedTransferOpenActions(
            task(type = TransferType.ARCHIVE_DOWNLOAD, fileId = null),
            fileOpenerAvailable = true
        )
        assertEquals(
            setOf(TransferOpenAction.OPEN_IN_APP, TransferOpenAction.OPEN_WITH),
            actions
        )
    }

    @Test
    fun `completed archive download without a local path still offers open with`() {
        // vc210: presence is deterministic — the item always shows for a
        // completed entry; the missing path is a TAP-time failure, not a
        // reason to hide the item (that gate was the intermittent vanish).
        // OPEN_IN_APP still needs its target, so it stays absent here.
        assertEquals(
            setOf(TransferOpenAction.OPEN_WITH),
            completedTransferOpenActions(
                task(type = TransferType.ARCHIVE_DOWNLOAD, fileId = null, localPath = null),
                fileOpenerAvailable = true
            )
        )
        assertEquals(
            setOf(TransferOpenAction.OPEN_WITH),
            completedTransferOpenActions(
                task(type = TransferType.ARCHIVE_DOWNLOAD, fileId = null, localPath = "  "),
                fileOpenerAvailable = true
            )
        )
    }

    // --- vc181 row-tap target matrix ---

    @Test
    fun `completed normal download row tap opens in app by file id`() {
        assertEquals(
            TransferRowTapTarget.InApp("file-1"),
            completedTransferRowTap(task())
        )
    }

    @Test
    fun `completed archive row tap opens local preview from its saved path`() {
        assertEquals(
            TransferRowTapTarget.LocalPreview(
                "/storage/emulated/0/Download/song.mp3",
                "song.mp3"
            ),
            completedTransferRowTap(
                task(type = TransferType.ARCHIVE_DOWNLOAD, fileId = null)
            )
        )
    }

    @Test
    fun `completed archive row tap with blank or missing local path is none`() {
        assertEquals(
            TransferRowTapTarget.None,
            completedTransferRowTap(
                task(type = TransferType.ARCHIVE_DOWNLOAD, fileId = null, localPath = null)
            )
        )
        assertEquals(
            TransferRowTapTarget.None,
            completedTransferRowTap(
                task(type = TransferType.ARCHIVE_DOWNLOAD, fileId = null, localPath = "  ")
            )
        )
    }

    @Test
    fun `non-completed row taps are none`() {
        for (state in listOf(
            TransferState.RUNNING,
            TransferState.PAUSED,
            TransferState.FAILED,
            TransferState.QUEUED
        )) {
            assertEquals(TransferRowTapTarget.None, completedTransferRowTap(task(state = state)))
            assertEquals(
                TransferRowTapTarget.None,
                completedTransferRowTap(
                    task(type = TransferType.ARCHIVE_DOWNLOAD, fileId = null, state = state)
                )
            )
        }
    }

    @Test
    fun `completed upload row tap keeps in app route and upload without file id is none`() {
        assertEquals(
            TransferRowTapTarget.InApp("file-1"),
            completedTransferRowTap(task(type = TransferType.UPLOAD))
        )
        // An upload's localPath is its source file, not a Transfers download
        // to preview, so a file-less upload row tap stays a no-op.
        assertEquals(
            TransferRowTapTarget.None,
            completedTransferRowTap(task(type = TransferType.UPLOAD, fileId = null))
        )
    }

    @Test
    fun `open with presence no longer needs a local path or a platform opener`() {
        // vc210: neither a not-yet-resolved local path nor a missing platform
        // opener may hide the item at composition time — both are tap-time
        // resolutions (see the resolveOpenWith matrix below).
        assertTrue(
            TransferOpenAction.OPEN_WITH in completedTransferOpenActions(
                task(localPath = null),
                fileOpenerAvailable = true
            )
        )
        assertEquals(
            setOf(TransferOpenAction.OPEN_IN_APP, TransferOpenAction.OPEN_WITH),
            completedTransferOpenActions(
                task(type = TransferType.ARCHIVE_DOWNLOAD, fileId = null),
                fileOpenerAvailable = false
            )
        )
        assertTrue(
            TransferOpenAction.OPEN_WITH in completedTransferOpenActions(
                task(localPath = "  "),
                fileOpenerAvailable = true
            )
        )
    }

    // --- vc210 tap-time resolution matrix ---

    @Test
    fun `resolve open with is ready only with an opener and a real path`() {
        assertEquals(
            OpenWithResolution.Ready("/storage/emulated/0/Download/song.mp3"),
            resolveOpenWith(task(), fileOpenerAvailable = true)
        )
        assertEquals(
            OpenWithResolution.NoLocalFile,
            resolveOpenWith(task(localPath = null), fileOpenerAvailable = true)
        )
        assertEquals(
            OpenWithResolution.NoLocalFile,
            resolveOpenWith(task(localPath = "  "), fileOpenerAvailable = true)
        )
        assertEquals(
            OpenWithResolution.NoFileOpener,
            resolveOpenWith(task(), fileOpenerAvailable = false)
        )
        // The opener check wins: with no opener there is nothing to resolve for.
        assertEquals(
            OpenWithResolution.NoFileOpener,
            resolveOpenWith(task(localPath = null), fileOpenerAvailable = false)
        )
    }

    @Test
    fun `open with failure messages are honest and ready has none`() {
        assertEquals(null, openWithFailureMessage(OpenWithResolution.Ready("/x")))
        assertEquals(
            "No local file for this transfer on this device yet",
            openWithFailureMessage(OpenWithResolution.NoLocalFile)
        )
        assertEquals(
            "Opening with other apps is not available on this device",
            openWithFailureMessage(OpenWithResolution.NoFileOpener)
        )
        assertEquals(
            "No app found to open this file",
            OPEN_WITH_NO_HANDLER_MESSAGE
        )
    }

    @Test
    fun `non-completed records offer no open actions`() {
        assertTrue(
            completedTransferOpenActions(
                task(state = TransferState.RUNNING),
                fileOpenerAvailable = true
            ).isEmpty()
        )
        assertTrue(
            completedTransferOpenActions(
                task(type = TransferType.ARCHIVE_DOWNLOAD, fileId = null, state = TransferState.FAILED),
                fileOpenerAvailable = true
            ).isEmpty()
        )
    }

    @Test
    fun `completed upload offers both open actions`() {
        // vc210 supersedes the old rule: an upload's localPath is its source
        // file, which is a real file on this device that other apps can open —
        // excluding UPLOAD/BACKUP from OPEN_WITH was one of the type gates
        // that made the item intermittently missing.
        assertEquals(
            setOf(TransferOpenAction.OPEN_IN_APP, TransferOpenAction.OPEN_WITH),
            completedTransferOpenActions(
                task(type = TransferType.UPLOAD),
                fileOpenerAvailable = true
            )
        )
        assertEquals(
            OpenWithResolution.Ready("/storage/emulated/0/Download/song.mp3"),
            resolveOpenWith(task(type = TransferType.UPLOAD), fileOpenerAvailable = true)
        )
    }
}
