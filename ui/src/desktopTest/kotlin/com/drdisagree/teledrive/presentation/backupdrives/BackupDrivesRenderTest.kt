package com.drdisagree.teledrive.presentation.backupdrives

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.drdisagree.teledrive.domain.repository.BackupDriveInfo
import com.drdisagree.teledrive.domain.repository.BackupQueueState
import com.drdisagree.teledrive.presentation.theme.TeleDriveTheme
import java.io.File
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc251 visual proof: renders the Backup cards at phone width
 * (portrait 720px, landscape 1280px) with real-scale counts
 * (2294/4775/5157, 1751 pending) in quarantined, paused,
 * needs-attention, unknown-count and caught-up states. PNGs land in
 * ui/build/backup-screenshots for the delivery gate.
 */
class BackupDrivesRenderTest {

    private fun render(name: String, width: Int, height: Int, dark: Boolean) {
        val scene = ImageComposeScene(width, height) {
            TeleDriveTheme(darkTheme = dark, dynamicColor = false) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background)
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    QueueCard(
                        queue = BackupQueueState(
                            paused = true,
                            quarantined = true,
                            pending = 1751,
                            doneThisRun = 0,
                            healMessage = "Old backup queue cleaned: 875 stale " +
                                "jobs removed, 876 kept. Nothing was copied " +
                                "or deleted. Press Resume or Sync now to continue."
                        ),
                        busy = false,
                        onPause = {},
                        onResume = {},
                        onCancel = {}
                    )
                    MainDriveCard(
                        drive = BackupDriveInfo(
                            chatId = 101,
                            title = "TeleDrive Pranto Drive 2",
                            backupOfChatId = null,
                            backupOfTitle = null,
                            linkedFiles = 0,
                            mainFiles = 4775,
                            pendingJobs = 0,
                            failedJobs = 0
                        ),
                        backupCount = 3,
                        creating = false,
                        onCreateBackup = {}
                    )
                    MainDriveCard(
                        drive = BackupDriveInfo(
                            chatId = 103,
                            title = "TeleDrive All Google Drive",
                            backupOfChatId = null,
                            backupOfTitle = null,
                            linkedFiles = 0,
                            mainFiles = null,
                            pendingJobs = 0,
                            failedJobs = 0
                        ),
                        backupCount = 3,
                        creating = false,
                        onCreateBackup = {}
                    )
                    BackupDriveCard(
                        drive = BackupDriveInfo(
                            chatId = 200,
                            title = "TeleDrive Pranto Drive 1 Backup 1",
                            backupOfChatId = 100,
                            backupOfTitle = "TeleDrive Pranto Drive 1",
                            linkedFiles = 543,
                            mainFiles = 2294,
                            pendingJobs = 1751,
                            failedJobs = 0
                        ),
                        queue = BackupQueueState(paused = true, pending = 1751),
                        expanded = false,
                        syncing = false,
                        onSyncNow = {},
                        onToggleFiles = {}
                    )
                    BackupDriveCard(
                        drive = BackupDriveInfo(
                            chatId = 201,
                            title = "TeleDrive Pranto Drive 3 Backup 2",
                            backupOfChatId = 102,
                            backupOfTitle = "TeleDrive Pranto Drive 3",
                            linkedFiles = 5157,
                            mainFiles = 5157,
                            pendingJobs = 0,
                            failedJobs = 0
                        ),
                        queue = BackupQueueState(),
                        expanded = false,
                        syncing = false,
                        onSyncNow = {},
                        onToggleFiles = {}
                    )
                    BackupDriveCard(
                        drive = BackupDriveInfo(
                            chatId = 202,
                            title = "TeleDrive Pranto Drive 2 Backup 3",
                            backupOfChatId = 101,
                            backupOfTitle = "TeleDrive Pranto Drive 2",
                            linkedFiles = 0,
                            mainFiles = 4775,
                            pendingJobs = 0,
                            failedJobs = 2,
                            accessState = "NEEDS_ATTENTION",
                            accessReason = "This account is not an administrator " +
                                "of this backup channel"
                        ),
                        queue = BackupQueueState(),
                        expanded = false,
                        syncing = false,
                        onSyncNow = {},
                        onToggleFiles = {}
                    )
                }
            }
        }
        try {
            val image = scene.render()
            val data = image.encodeToData(EncodedImageFormat.PNG)
            assertTrue("render produced no PNG for $name", data != null && data.size > 1000)
            val dir = File("build/backup-screenshots").apply { mkdirs() }
            File(dir, "$name.png").writeBytes(data!!.bytes)
        } finally {
            scene.close()
        }
    }

    @Test
    fun backupCardsPortraitLight() = render("backup-portrait-light", 720, 2200, dark = false)

    @Test
    fun backupCardsPortraitDark() = render("backup-portrait-dark", 720, 2200, dark = true)

    @Test
    fun backupCardsLandscapeLight() = render("backup-landscape-light", 1280, 1400, dark = false)
}
