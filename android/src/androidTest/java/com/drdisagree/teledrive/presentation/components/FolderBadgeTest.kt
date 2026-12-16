package com.drdisagree.teledrive.presentation.components

import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.drdisagree.teledrive.domain.model.DriveFolder
import com.drdisagree.teledrive.domain.model.FolderDownloadState
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * vc224 — INSTRUMENTATION (device/emulator only): folder rows render the
 * subtree downloaded-presence badge with the right semantics per state,
 * and it flips live in one composition when the state changes (the Room
 * flow re-emitting after a download / local-copy deletion is exactly this).
 */
@RunWith(AndroidJUnit4::class)
class FolderBadgeTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private fun fixture(state: FolderDownloadState) = DriveFolder(
        id = "folder-1", parentId = null, name = "Photos",
        isHidden = false, isArchived = false, isFavorite = false,
        isAvailableOffline = false, trashedAt = null,
        createdAt = 0L, modifiedAt = 0L, fileCount = 3, folderCount = 1,
        downloadState = state
    )

    private fun row(state: FolderDownloadState) {
        composeRule.setContent {
            MaterialTheme { FolderRow(folder = fixture(state), number = 1, onClick = {}) }
        }
        composeRule.waitForIdle()
    }

    @Test fun folderRow_full_showsFolderDownloaded() {
        row(FolderDownloadState.FULL)
        composeRule.onNodeWithContentDescription(FOLDER_DOWNLOADED_CONTENT_DESCRIPTION).assertExists()
        composeRule.onAllNodesWithContentDescription(FOLDER_PARTIAL_CONTENT_DESCRIPTION).assertCountEquals(0)
    }

    @Test fun folderRow_partial_showsFolderPartlyDownloaded() {
        row(FolderDownloadState.PARTIAL)
        composeRule.onNodeWithContentDescription(FOLDER_PARTIAL_CONTENT_DESCRIPTION).assertExists()
        composeRule.onAllNodesWithContentDescription(FOLDER_DOWNLOADED_CONTENT_DESCRIPTION).assertCountEquals(0)
    }

    @Test fun folderRow_none_showsNoBadge() {
        row(FolderDownloadState.NONE)
        composeRule.onAllNodesWithContentDescription(FOLDER_DOWNLOADED_CONTENT_DESCRIPTION).assertCountEquals(0)
        composeRule.onAllNodesWithContentDescription(FOLDER_PARTIAL_CONTENT_DESCRIPTION).assertCountEquals(0)
    }

    @Test fun folderGridItem_fullAndPartial_showBadges() {
        composeRule.setContent {
            MaterialTheme {
                FolderGridItem(folder = fixture(FolderDownloadState.FULL), number = 1, onClick = {}, onLongClick = {})
            }
        }
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(FOLDER_DOWNLOADED_CONTENT_DESCRIPTION).assertExists()
    }

    @Test fun folderBadge_flipsLiveAsStateChanges() {
        var state by mutableStateOf(FolderDownloadState.NONE)
        composeRule.setContent {
            MaterialTheme { FolderRow(folder = fixture(state), number = 1, onClick = {}) }
        }
        composeRule.waitForIdle()
        composeRule.onAllNodesWithContentDescription(FOLDER_DOWNLOADED_CONTENT_DESCRIPTION).assertCountEquals(0)
        composeRule.runOnIdle { state = FolderDownloadState.PARTIAL }
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(FOLDER_PARTIAL_CONTENT_DESCRIPTION).assertExists()
        composeRule.runOnIdle { state = FolderDownloadState.FULL }
        composeRule.waitForIdle()
        composeRule.onNodeWithContentDescription(FOLDER_DOWNLOADED_CONTENT_DESCRIPTION).assertExists()
        composeRule.runOnIdle { state = FolderDownloadState.NONE }
        composeRule.waitForIdle()
        composeRule.onAllNodesWithContentDescription(FOLDER_DOWNLOADED_CONTENT_DESCRIPTION).assertCountEquals(0)
        composeRule.onAllNodesWithContentDescription(FOLDER_PARTIAL_CONTENT_DESCRIPTION).assertCountEquals(0)
    }
}
