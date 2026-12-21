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
import com.drdisagree.teledrive.domain.model.BackupState
import com.drdisagree.teledrive.domain.repository.BackupQueueState
import com.drdisagree.teledrive.domain.model.DriveFile
import com.drdisagree.teledrive.domain.model.DriveFolder
import com.drdisagree.teledrive.domain.model.FileCategory
import com.drdisagree.teledrive.presentation.components.FileListItem
import com.drdisagree.teledrive.presentation.components.FolderRow
import com.drdisagree.teledrive.presentation.theme.TeleDriveTheme
import java.io.File
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc253 visual proof at phone width: Files root at Drive 2 scale
 * (4,774 items, long names, bubble clearance), Trash rows, and the
 * Backup queue card Paused with 0 pending. Real row/card composables;
 * PNGs land in ui/build/backup-screenshots for the delivery gate.
 */
class Vc253RenderTest {

    private fun file(id: String, name: String, trashedAt: Long? = null) = DriveFile(
        id = id,
        folderId = null,
        name = name,
        sizeBytes = 400_042,
        mimeType = "image/webp",
        category = FileCategory.IMAGE,
        localPath = null,
        contentHash = null,
        chatId = 101,
        messageId = 1,
        remoteFileId = "remote",
        remoteUniqueId = "unique",
        backupState = BackupState.BACKED_UP,
        isHidden = false,
        isArchived = false,
        isFavorite = false,
        isEncrypted = false,
        width = 1024,
        height = 1024,
        durationMs = null,
        trashedAt = trashedAt,
        createdAt = 1_000,
        modifiedAt = 1_000,
        addedAt = 1_000
    )

    private fun folder(id: String, name: String, count: Int) = DriveFolder(
        id = id,
        parentId = null,
        name = name,
        isHidden = false,
        isArchived = false,
        isFavorite = false,
        trashedAt = null,
        createdAt = 1_000,
        modifiedAt = 1_000,
        fileCount = count
    )

    @androidx.compose.runtime.Composable
    private fun FilesRoot() {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                "TeleDrive Pranto Drive 2",
                style = MaterialTheme.typography.titleLarge
            )
            Text(
                "4,774 items",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            FolderRow(
                number = 1,
                folder = folder("moved", "Moved folders (new parent)", 4_583),
                onClick = {}
            )
            FolderRow(
                number = 2,
                folder = folder("long", "A very long folder name that must ellipsize cleanly at phone width without clipping neighbours", 191),
                onClick = {}
            )
            FileListItem(
                number = 3,
                file = file("f1", "pasted-image-2026-12-21.webp"),
                selected = false,
                selectionMode = false,
                onClick = {},
                onLongClick = {}
            )
            FileListItem(
                number = 4,
                file = file(
                    "f2",
                    "media-generation-inspiration-glassmorphism-desi-0-d7e5364b-0be5-4843-a7d4-17de595fb217.webp"
                ),
                selected = true,
                selectionMode = true,
                onClick = {},
                onLongClick = {}
            )
            FileListItem(
                number = 5,
                file = file("f3", "large-upload-today.bin"),
                selected = false,
                selectionMode = false,
                onClick = {},
                onLongClick = {}
            )
        }
    }

    @androidx.compose.runtime.Composable
    private fun Trash() {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text("Trash", style = MaterialTheme.typography.titleLarge)
            Text(
                "1 item",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            FileListItem(
                number = 6,
                file = file("t1", "pasted-image-2026-12-21.webp", trashedAt = 2_000),
                selected = false,
                selectionMode = false,
                onClick = {},
                onLongClick = {}
            )
        }
    }

    @androidx.compose.runtime.Composable
    private fun BackupPaused() {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            QueueCard(
                queue = BackupQueueState(paused = true, pending = 0, doneThisRun = 0),
                busy = false,
                onPause = {},
                onResume = {},
                onCancel = {}
            )
        }
    }

    private fun render(
        name: String,
        width: Int,
        height: Int,
        dark: Boolean,
        content: @androidx.compose.runtime.Composable () -> Unit
    ) {
        val scene = ImageComposeScene(width, height) {
            TeleDriveTheme(darkTheme = dark, dynamicColor = false) {
              // Surface sets LocalContentColor like the real Scaffold;
              // a plain background Box left dark-theme text black.
              Surface(
                color = MaterialTheme.colorScheme.background,
                contentColor = MaterialTheme.colorScheme.onBackground,
                modifier = Modifier.fillMaxSize()
              ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.background)
                ) {
                    content()
                    // Bubble + nav clearance fixture, same as vc252.
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .offset(x = (-16).dp, y = (-100).dp)
                            .size(64.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text("0", style = MaterialTheme.typography.labelLarge)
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
    fun filesRootPortraitLight() =
        render("vc253-files-portrait-light", 720, 1600, dark = false) { FilesRoot() }

    @Test
    fun filesRootPortraitDark() =
        render("vc253-files-portrait-dark", 720, 1600, dark = true) { FilesRoot() }

    @Test
    fun filesRootLandscapeLight() =
        render("vc253-files-landscape-light", 1280, 900, dark = false) { FilesRoot() }

    @Test
    fun trashPortraitLight() =
        render("vc253-trash-portrait-light", 720, 1600, dark = false) { Trash() }

    @Test
    fun trashPortraitDark() =
        render("vc253-trash-portrait-dark", 720, 1600, dark = true) { Trash() }

    @Test
    fun backupPausedPortraitLight() =
        render("vc253-backup-portrait-light", 720, 1600, dark = false) { BackupPaused() }
}
