package com.drdisagree.teledrive.presentation.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.drdisagree.teledrive.domain.model.BackupState
import com.drdisagree.teledrive.domain.model.DriveFile
import com.drdisagree.teledrive.domain.model.DriveFolder
import com.drdisagree.teledrive.domain.model.FileCategory
import com.drdisagree.teledrive.presentation.theme.TeleDriveTheme
import java.io.File
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc280 Note 86 visual proof at phone width: comfortable rows, the
 * collapsed-by-default filter strip naming its active kind, slim
 * chips when expanded, the small scroll pill, and the last row
 * resting clear of FAB + bottom nav. Real row/strip/chip/pill
 * composables; PNGs land in ui/build/breathing-screenshots.
 */
class Vc280BreathingRenderTest {

    private fun file(id: String, name: String) = DriveFile(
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
        trashedAt = null,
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

    @Composable
    private fun FilesBreathing(expanded: Boolean) {
        Column(modifier = Modifier.fillMaxSize()) {
            Text(
                "Pranto Drive 2",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)
            )
            FiltersStrip(
                collapsed = !expanded,
                onToggle = {},
                activeLabel = "Videos · 1,204"
            )
            if (expanded) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SlimFilterChip(selected = false, onClick = {}, label = "All 4,774")
                    SlimFilterChip(selected = true, onClick = {}, label = "Videos 1,204")
                    SlimFilterChip(selected = false, onClick = {}, label = "Photos 2,031")
                    SlimFilterChip(selected = false, onClick = {}, label = "This folder")
                }
            }
            Box(modifier = Modifier.fillMaxSize()) {
                val listState = rememberLazyListState()
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize().padding(end = 10.dp),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(
                        start = 8.dp,
                        end = 8.dp,
                        top = UiBreathing.scrollPillTopClearanceDp().dp,
                        bottom = UiBreathing.listBottomClearanceDp(
                            bottomBarInsetDp = 88,
                            bubbleClearanceDp = 0
                        ).dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    item {
                        FolderRow(
                            number = 1,
                            folder = folder("moved", "Moved folders (new parent)", 4_583),
                            onClick = {}
                        )
                    }
                    item {
                        FolderRow(
                            number = 2,
                            folder = folder(
                                "long",
                                "A very long folder name that must ellipsize " +
                                    "cleanly at phone width",
                                191
                            ),
                            onClick = {}
                        )
                    }
                    item {
                        FileListItem(
                            number = 3,
                            file = file("f1", "pasted-image-2026-12-21.webp"),
                            selected = false,
                            selectionMode = false,
                            onClick = {},
                            onLongClick = {}
                        )
                    }
                    item {
                        FileListItem(
                            number = 4,
                            file = file("f2", "large-upload-today.bin"),
                            selected = true,
                            selectionMode = true,
                            onClick = {},
                            onLongClick = {}
                        )
                    }
                    item {
                        FileDetailsItem(
                            number = 5,
                            file = file("f3", "details-row-example.mp4"),
                            selected = false,
                            selectionMode = false,
                            onClick = {},
                            onLongClick = {},
                            onToggleSelection = {}
                        )
                    }
                }
                DesktopScrollEdgeControls(
                    state = listState,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(end = 14.dp, top = 8.dp)
                )
            }
        }
    }

    private fun render(
        name: String,
        width: Int,
        height: Int,
        dark: Boolean,
        expanded: Boolean
    ) {
        val scene = ImageComposeScene(width, height) {
            TeleDriveTheme(darkTheme = dark, dynamicColor = false) {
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
                        FilesBreathing(expanded)
                        // FAB + bottom-nav fixture: the last row's
                        // clearance must keep it clear of both.
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier
                                .align(Alignment.BottomEnd)
                                .offset(x = (-16).dp, y = (-100).dp)
                                .size(56.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text("+", style = MaterialTheme.typography.titleLarge)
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
            val dir = File("build/breathing-screenshots").apply { mkdirs() }
            File(dir, "$name.png").writeBytes(data!!.bytes)
        } finally {
            scene.close()
        }
    }

    @Test
    fun collapsedPortraitLight() =
        render("vc280-files-collapsed-light", 720, 1600, dark = false, expanded = false)

    @Test
    fun collapsedPortraitDark() =
        render("vc280-files-collapsed-dark", 720, 1600, dark = true, expanded = false)

    @Test
    fun expandedPortraitLight() =
        render("vc280-files-expanded-light", 720, 1600, dark = false, expanded = true)

    @Test
    fun collapsedLandscapeLight() =
        render("vc280-files-collapsed-landscape", 1280, 900, dark = false, expanded = false)
}
