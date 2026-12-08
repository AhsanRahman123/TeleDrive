package com.drdisagree.teledrive.presentation.components

import com.drdisagree.teledrive.domain.model.FolderDownloadState
import com.drdisagree.teledrive.domain.model.folderDownloadState
import org.junit.Assert.assertEquals
import org.junit.Test

/** vc224 — JVM unit tests for the pure folder download-state derivation. */
class FolderDownloadStateTest {
    @Test fun emptyFolder_isNone() = assertEquals(FolderDownloadState.NONE, folderDownloadState(0, 0))
    @Test fun noLocalCopies_isNone() = assertEquals(FolderDownloadState.NONE, folderDownloadState(5, 0))
    @Test fun allLocal_isFull() = assertEquals(FolderDownloadState.FULL, folderDownloadState(5, 5))
    @Test fun singleFileLocal_isFull() = assertEquals(FolderDownloadState.FULL, folderDownloadState(1, 1))
    @Test fun someLocal_isPartial() = assertEquals(FolderDownloadState.PARTIAL, folderDownloadState(5, 2))
    @Test fun oneLocalOfMany_isPartial() = assertEquals(FolderDownloadState.PARTIAL, folderDownloadState(9, 1))
    @Test fun localExceedingTotal_clampsToFull() = assertEquals(FolderDownloadState.FULL, folderDownloadState(2, 3))
    @Test fun negativeInputs_areNone() = assertEquals(FolderDownloadState.NONE, folderDownloadState(-1, -1))
}
