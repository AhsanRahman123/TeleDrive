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
import com.drdisagree.teledrive.core.files.MimeTypes
import com.drdisagree.teledrive.domain.model.BackupState
import com.drdisagree.teledrive.domain.model.DriveFile
import com.drdisagree.teledrive.domain.model.FileCategory
import com.drdisagree.teledrive.presentation.preview.ArchiveEntry
import com.drdisagree.teledrive.presentation.preview.ArchiveNode
import com.drdisagree.teledrive.presentation.preview.buildArchiveTree
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * vc222 — INSTRUMENTATION (device/emulator only; CI smoke job): the
 * downloaded-presence badge.
 *
 * Presence is exactly one fact: [DriveFile.hasLocalCopy] (a recorded
 * localPath). The badge is an overlay inside the shared FileThumbnail, so
 * every row that renders a thumbnail — list, grid (normal and compact),
 * details — must show a node with contentDescription "Downloaded" when
 * localPath is set and no such node when it is null, and the badge must
 * flip live inside one composition when localPath changes (the Room flow
 * re-emitting the row after a download completes / a local copy is
 * deleted is exactly this state change).
 *
 * The fixture is a DOCUMENT whose mime type is neither text nor APK, so
 * FileThumbnail deterministically takes its FileTypePlaceholder branch —
 * the badge must render over that branch too (it lives in the outermost
 * box, over both branches). backupState is BACKED_UP so BackupStateBadge
 * draws nothing and cannot interfere; isAvailableOffline stays false so
 * the pin-intent icon cannot be confused with the presence badge.
 *
 * Archive honesty (audit §3): entries inside an archive have NO recorded
 * presence state — ArchiveRow is private to PreviewScreen and its host
 * needs the full preview ViewModel/graph, so the row itself cannot be
 * composed in isolation here. Instead this suite (a) composes the exact
 * public composable ArchiveRow renders for a non-thumbnail entry (its
 * generic-icon branch: FileTypePlaceholder for the entry's own name/mime)
 * and asserts no "Downloaded" node exists, and (b) pins at source level
 * that ArchiveEntry/ArchiveNode expose no localPath/presence property a
 * badge could ever read (mirrored as a JVM unit test in
 * HasLocalCopyTest). The archive FILE itself is a DriveFile and is
 * badged like any other file — only its entries are unbadged, by design.
 */
@RunWith(AndroidJUnit4::class)
class OfflineBadgeTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<ComponentActivity>()

    private fun fixture(localPath: String?) = DriveFile(
        id = "badge-1",
        folderId = null,
        name = "report.pdf",
        sizeBytes = 2_048L,
        mimeType = "application/pdf",
        category = FileCategory.DOCUMENT,
        localPath = localPath,
        contentHash = null,
        chatId = 100L,
        messageId = 200L,
        remoteFileId = "remote-badge-1",
        remoteUniqueId = "unique-badge-1",
        backupState = BackupState.BACKED_UP,
        isHidden = false,
        isArchived = false,
        isFavorite = false,
        isAvailableOffline = false,
        isEncrypted = false,
        width = null,
        height = null,
        durationMs = null,
        trashedAt = null,
        createdAt = 0L,
        modifiedAt = 0L,
        addedAt = 0L
    )

    private fun downloadedNodes() =
        composeRule.onAllNodesWithContentDescription(DOWNLOADED_CONTENT_DESCRIPTION)

    private fun assertBadgePresent() {
        composeRule.onNodeWithContentDescription(DOWNLOADED_CONTENT_DESCRIPTION)
            .assertExists()
    }

    private fun assertBadgeAbsent() {
        downloadedNodes().assertCountEquals(0)
    }

    // ---- (a) FileListItem ----

    @Test
    fun listItem_localCopy_showsDownloadedBadge() {
        composeRule.setContent {
            MaterialTheme {
                FileListItem(
                    file = fixture(localPath = LOCAL_PATH),
                    number = 1,
                    selected = false,
                    selectionMode = false,
                    onClick = {},
                    onLongClick = {}
                )
            }
        }
        composeRule.waitForIdle()
        assertBadgePresent()
    }

    @Test
    fun listItem_noLocalCopy_noDownloadedBadge() {
        composeRule.setContent {
            MaterialTheme {
                FileListItem(
                    file = fixture(localPath = null),
                    number = 1,
                    selected = false,
                    selectionMode = false,
                    onClick = {},
                    onLongClick = {}
                )
            }
        }
        composeRule.waitForIdle()
        assertBadgeAbsent()
    }

    // ---- (b) FileGridItem (normal + compact) and FileDetailsItem ----

    @Test
    fun gridItem_localCopy_showsDownloadedBadge() {
        composeRule.setContent {
            MaterialTheme {
                FileGridItem(
                    file = fixture(localPath = LOCAL_PATH),
                    number = 1,
                    selected = false,
                    onClick = {},
                    onLongClick = {}
                )
            }
        }
        composeRule.waitForIdle()
        assertBadgePresent()
    }

    @Test
    fun gridItem_noLocalCopy_noDownloadedBadge() {
        composeRule.setContent {
            MaterialTheme {
                FileGridItem(
                    file = fixture(localPath = null),
                    number = 1,
                    selected = false,
                    onClick = {},
                    onLongClick = {}
                )
            }
        }
        composeRule.waitForIdle()
        assertBadgeAbsent()
    }

    @Test
    fun gridItemCompact_localCopy_showsDownloadedBadge() {
        composeRule.setContent {
            MaterialTheme {
                FileGridItem(
                    file = fixture(localPath = LOCAL_PATH),
                    number = 1,
                    selected = false,
                    onClick = {},
                    onLongClick = {},
                    compact = true
                )
            }
        }
        composeRule.waitForIdle()
        assertBadgePresent()
    }

    @Test
    fun gridItemCompact_noLocalCopy_noDownloadedBadge() {
        composeRule.setContent {
            MaterialTheme {
                FileGridItem(
                    file = fixture(localPath = null),
                    number = 1,
                    selected = false,
                    onClick = {},
                    onLongClick = {},
                    compact = true
                )
            }
        }
        composeRule.waitForIdle()
        assertBadgeAbsent()
    }

    @Test
    fun detailsItem_localCopy_showsDownloadedBadge() {
        composeRule.setContent {
            MaterialTheme {
                FileDetailsItem(
                    file = fixture(localPath = LOCAL_PATH),
                    number = 1,
                    selected = false,
                    selectionMode = false,
                    onClick = {},
                    onLongClick = {},
                    onToggleSelection = {}
                )
            }
        }
        composeRule.waitForIdle()
        assertBadgePresent()
    }

    @Test
    fun detailsItem_noLocalCopy_noDownloadedBadge() {
        composeRule.setContent {
            MaterialTheme {
                FileDetailsItem(
                    file = fixture(localPath = null),
                    number = 1,
                    selected = false,
                    selectionMode = false,
                    onClick = {},
                    onLongClick = {},
                    onToggleSelection = {}
                )
            }
        }
        composeRule.waitForIdle()
        assertBadgeAbsent()
    }

    // ---- (c) live flip in one composition ----

    @Test
    fun badge_flipsLiveAsLocalPathChanges() {
        var file by mutableStateOf(fixture(localPath = null))
        composeRule.setContent {
            MaterialTheme {
                FileListItem(
                    file = file,
                    number = 1,
                    selected = false,
                    selectionMode = false,
                    onClick = {},
                    onLongClick = {}
                )
            }
        }
        composeRule.waitForIdle()
        assertBadgeAbsent()

        // A download completes: the row model re-emits with a localPath.
        composeRule.runOnIdle { file = fixture(localPath = LOCAL_PATH) }
        composeRule.waitForIdle()
        assertBadgePresent()

        // The local copy is deleted: the badge must go away again.
        composeRule.runOnIdle { file = fixture(localPath = null) }
        composeRule.waitForIdle()
        assertBadgeAbsent()
    }

    // ---- (d) archive entries: no badge, honestly ----

    @Test
    fun archiveEntryContent_noDownloadedBadge() {
        // The closest public archive-row content: ArchiveRow's generic-icon
        // branch renders exactly this FileTypePlaceholder for an entry with
        // no thumbnail (see the class doc for why ArchiveRow itself, being
        // private to PreviewScreen, cannot be composed here).
        val entry = ArchiveEntry(
            name = "inner-report.pdf",
            sizeBytes = 2_048L,
            compressedBytes = 1_024L,
            isDirectory = false
        )
        val node = buildArchiveTree(listOf(entry)).children.single()
        composeRule.setContent {
            MaterialTheme {
                FileTypePlaceholder(
                    name = node.name,
                    mimeType = MimeTypes.fromFileName(node.name),
                    category = FileCategory.fromMimeType(MimeTypes.fromFileName(node.name))
                )
            }
        }
        composeRule.waitForIdle()
        assertBadgeAbsent()
    }

    @Test
    fun archiveModels_exposeNoPresenceProperty() {
        // Source-level guard: if a future change ever adds a localPath /
        // presence property to the archive entry models, this fails and the
        // vc222 honesty rule (entries are never badged from a guess) has to
        // be revisited deliberately instead of silently.
        val presenceLike = Regex("local|download|presence|offline", RegexOption.IGNORE_CASE)
        val entryMembers = ArchiveEntry::class.java.declaredFields.map { it.name } +
            ArchiveEntry::class.java.declaredMethods.map { it.name }
        val nodeMembers = ArchiveNode::class.java.declaredFields.map { it.name } +
            ArchiveNode::class.java.declaredMethods.map { it.name }
        assertTrue(
            "ArchiveEntry must not expose a presence property, members: $entryMembers",
            entryMembers.none { presenceLike.containsMatchIn(it) }
        )
        assertTrue(
            "ArchiveNode must not expose a presence property, members: $nodeMembers",
            nodeMembers.none { presenceLike.containsMatchIn(it) }
        )
    }

    private companion object {
        const val LOCAL_PATH = "/storage/emulated/0/Download/TeleDrive/report.pdf"
    }
}
