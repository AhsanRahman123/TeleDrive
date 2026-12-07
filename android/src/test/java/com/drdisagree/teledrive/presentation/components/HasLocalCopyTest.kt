package com.drdisagree.teledrive.presentation.components

import com.drdisagree.teledrive.domain.model.BackupState
import com.drdisagree.teledrive.domain.model.DriveFile
import com.drdisagree.teledrive.domain.model.FileCategory
import com.drdisagree.teledrive.presentation.preview.ArchiveEntry
import com.drdisagree.teledrive.presentation.preview.ArchiveNode
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc222 — JVM unit tests pinning the predicate the downloaded badge reads
 * and the archive honesty guard.
 *
 * The badge (FileThumbnail overlay + the PreviewScreen pager title marker)
 * reads exactly [DriveFile.hasLocalCopy]. These tests pin its semantics so
 * a future refactor cannot quietly change what "downloaded" means:
 * presence is a recorded localPath and nothing else — in particular it is
 * NOT isAvailableOffline (the user's pin intent, rendered separately).
 *
 * The archive guard mirrors OfflineBadgeTest.archiveModels_exposeNoPresenceProperty:
 * archive entries have no recorded presence state in vc222 (audit §3), so
 * ArchiveEntry/ArchiveNode must expose no localPath/presence property.
 * Runs in the standard `testDebugUnitTest` step of the android CI job.
 */
class HasLocalCopyTest {

    private fun fixture(
        localPath: String?,
        isAvailableOffline: Boolean = false
    ) = DriveFile(
        id = "unit-1",
        folderId = null,
        name = "report.pdf",
        sizeBytes = 2_048L,
        mimeType = "application/pdf",
        category = FileCategory.DOCUMENT,
        localPath = localPath,
        contentHash = null,
        chatId = 100L,
        messageId = 200L,
        remoteFileId = "remote-unit-1",
        remoteUniqueId = "unique-unit-1",
        backupState = BackupState.BACKED_UP,
        isHidden = false,
        isArchived = false,
        isFavorite = false,
        isAvailableOffline = isAvailableOffline,
        isEncrypted = false,
        width = null,
        height = null,
        durationMs = null,
        trashedAt = null,
        createdAt = 0L,
        modifiedAt = 0L,
        addedAt = 0L
    )

    @Test
    fun hasLocalCopy_nullLocalPath_isFalse() {
        assertFalse(fixture(localPath = null).hasLocalCopy)
    }

    @Test
    fun hasLocalCopy_nonNullLocalPath_isTrue() {
        assertTrue(
            fixture(localPath = "/storage/emulated/0/Download/TeleDrive/report.pdf")
                .hasLocalCopy
        )
    }

    @Test
    fun hasLocalCopy_pinIntentAlone_isNotPresence() {
        // A pinned-but-not-yet-downloaded file: the pin shows, the badge
        // must not — the two facts are different and both stay.
        assertFalse(
            fixture(localPath = null, isAvailableOffline = true).hasLocalCopy
        )
    }

    @Test
    fun archiveModels_exposeNoPresenceProperty() {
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
}
