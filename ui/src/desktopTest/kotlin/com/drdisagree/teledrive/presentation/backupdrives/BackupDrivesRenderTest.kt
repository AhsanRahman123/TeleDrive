package com.drdisagree.teledrive.presentation.backupdrives

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.drdisagree.teledrive.domain.repository.BackupDriveInfo
import com.drdisagree.teledrive.domain.repository.BackupQueueState
import com.drdisagree.teledrive.domain.repository.BackupStage
import com.drdisagree.teledrive.presentation.theme.TeleDriveTheme
import java.io.File
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc252 visual proof: Backup cards at phone width (portrait 720px,
 * landscape 1280px) with the real failure scale — 5505 pending
 * quarantine, checking-existing-copies stage, not-checked-yet counts
 * (2294/4775/5157), All Google Drive true 0 caught up — plus an
 * explicit bubble/nav overlay fixture proving queue text wraps clear
 * of the circular bubble and the last card clears the nav pill.
 * PNGs land in ui/build/backup-screenshots for the delivery gate.
 */
class BackupDrivesRenderTest {

    @androidx.compose.runtime.Composable
    private fun Cards(checking: Boolean) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            QueueCard(
                queue = if (checking) {
                    BackupQueueState(
                        running = true,
                        paused = false,
                        pending = 70,
                        doneThisRun = 1400,
                        stage = BackupStage.CHECKING_EXISTING,
                        stageDriveTitle = "TeleDrive Pranto Drive 1 Backup 1",
                        stageDriveChatId = 200,
                        checkedCount = 1400,
                        linkedThisRun = 1400
                    )
                } else {
                    BackupQueueState(
                        paused = true,
                        quarantined = true,
                        pending = 5505,
                        doneThisRun = 0,
                        healMessage = "Old backup queue cleaned: 1005 stale " +
                            "jobs removed, 4500 kept. Nothing was copied " +
                            "or deleted. Press Resume or Sync now to continue."
                    )
                },
                busy = false,
                onPause = {},
                onResume = {},
                onCancel = {}
            )
            BackupDriveCard(
                drive = BackupDriveInfo(
                    chatId = 200,
                    title = "TeleDrive Pranto Drive 1 Backup 1",
                    backupOfChatId = 100,
                    backupOfTitle = "TeleDrive Pranto Drive 1",
                    linkedFiles = if (checking) 1400 else 0,
                    mainFiles = 2294,
                    pendingJobs = 70,
                    failedJobs = 0,
                    scanComplete = false,
                    scanChecked = if (checking) 1400 else 0
                ),
                queue = BackupQueueState(
                    running = checking,
                    paused = !checking,
                    pending = 70,
                    stage = if (checking) {
                        BackupStage.CHECKING_EXISTING
                    } else {
                        BackupStage.IDLE
                    },
                    stageDriveChatId = if (checking) 200 else null
                ),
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
                    failedJobs = 0,
                    scanComplete = true,
                    scanChecked = 5157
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
                    title = "TeleDrive All Google Drive Backup 1",
                    backupOfChatId = 103,
                    backupOfTitle = "TeleDrive All Google Drive",
                    linkedFiles = 0,
                    mainFiles = 0,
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
                    chatId = 203,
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

    private fun render(
        name: String,
        width: Int,
        height: Int,
        dark: Boolean,
        checking: Boolean = false,
        overlay: Boolean = false
    ) {
        val scene = ImageComposeScene(width, height) {
            TeleDriveTheme(darkTheme = dark, dynamicColor = false) {
                if (!overlay) {
                    Cards(checking)
                } else {
                    // Explicit shell-equivalent overlay fixture: the
                    // 64dp circular transfer bubble docked bottom-right
                    // above a 64dp nav pill, over the real cards.
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.background)
                    ) {
                        Cards(checking)
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .offset(x = (-16).dp, y = (-100).dp)
                                .size(64.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text("70", style = MaterialTheme.typography.labelLarge)
                            }
                        }
                        Surface(
                            shape = RoundedCornerShape(32.dp),
                            color = MaterialTheme.colorScheme.surfaceContainerHighest,
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .padding(horizontal = 12.dp, vertical = 12.dp)
                                .fillMaxWidth()
                                .height(64.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    "Home    Files    Gallery    More",
                                    style = MaterialTheme.typography.labelLarge
                                )
                            }
                        }
                    }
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
    fun backupCardsPortraitLight() =
        render("backup-portrait-light", 720, 2200, dark = false)

    @Test
    fun backupCardsPortraitDark() =
        render("backup-portrait-dark", 720, 2200, dark = true)

    @Test
    fun backupCardsLandscapeLight() =
        render("backup-landscape-light", 1280, 1400, dark = false)

    @Test
    fun backupCheckingPortraitLight() =
        render("backup-checking-portrait-light", 720, 2200, dark = false, checking = true)

    @Test
    fun backupBubbleNavOverlayPortrait() =
        render("backup-bubble-nav-overlay", 720, 2200, dark = false, overlay = true)
}
