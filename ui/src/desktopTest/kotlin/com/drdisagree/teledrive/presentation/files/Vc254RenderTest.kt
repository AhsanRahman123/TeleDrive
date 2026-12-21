package com.drdisagree.teledrive.presentation.files

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.drdisagree.teledrive.presentation.theme.TeleDriveTheme
import java.io.File
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc254 visual proof at phone width: multi-folder picker selection state
 * (checkboxes, long names, count/size preview, Upload N folders) and the
 * upload queue state, portrait/landscape, light/dark. The Android picker
 * dialog itself cannot render in desktop tests, so this fixture mirrors its
 * exact strings/layout rows; gate names that plainly.
 */
class Vc254RenderTest {

    @Composable
    private fun FolderPickRow(name: String, meta: String, checked: Boolean) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Checkbox(checked = checked, onCheckedChange = {})
            Box(
                modifier = Modifier.size(54.dp)
                    .background(
                        MaterialTheme.colorScheme.surfaceVariant,
                        RoundedCornerShape(10.dp)
                    ),
                contentAlignment = Alignment.Center
            ) { Text("▦", style = MaterialTheme.typography.titleMedium) }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    name,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    meta,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            TextButton(onClick = {}) { Text("Open") }
        }
    }

    @Composable
    private fun PickerSelection() {
        Column(
            modifier = Modifier.fillMaxSize()
                .background(MaterialTheme.colorScheme.surface)
                .padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            Text("Choose folders to upload", style = MaterialTheme.typography.titleLarge)
            Text(
                "/storage/emulated/0",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "3 folders selected",
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                TextButton(onClick = {}) { Text("Clear") }
                TextButton(onClick = {}) { Text("Select all") }
            }
            FolderPickRow("DCIM", "Folder · 4.2 GB", checked = true)
            FolderPickRow(
                "A very long junk folder name that must ellipsize cleanly at phone width",
                "Folder · 812 MB",
                checked = true
            )
            FolderPickRow("Download", "Folder · 1.1 GB", checked = true)
            FolderPickRow("Documents", "Folder · 96 MB", checked = false)
            FolderPickRow("Empty folder", "Folder · 0 B", checked = false)
            Spacer(Modifier.weight(1f))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
            ) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp))
                Text(
                    "Counting… 12,408 files · 6.1 GB · 214 folders · 3 empty files skipped",
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                TextButton(onClick = {}) { Text("Stop counting") }
            }
            Row(
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp)
            ) {
                OutlinedButton(onClick = {}, modifier = Modifier.weight(1f)) {
                    Text("Use Android picker", maxLines = 1)
                }
                Button(onClick = {}, modifier = Modifier.weight(1f)) {
                    Text("Upload 3 folders", maxLines = 1)
                }
            }
            Spacer(Modifier.height(88.dp))
        }
    }

    @Composable
    private fun Queue() {
        Column(
            modifier = Modifier.fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text("Transfers", style = MaterialTheme.typography.titleLarge)
            Text(
                "Uploading 1,204 of 12,408 files · 612 MB of 6.1 GB",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            LinearProgressIndicator(
                progress = { 0.1f },
                modifier = Modifier.fillMaxWidth()
            )
            Text("IMG_20261221_very_long_file_name_from_the_camera_folder.jpg")
            LinearProgressIndicator(
                progress = { 0.62f },
                modifier = Modifier.fillMaxWidth()
            )
            Text(
                "2 failed — tap Retry",
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium
            )
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = {}) { Text("Pause all") }
                OutlinedButton(onClick = {}) { Text("Cancel all") }
                Button(onClick = {}) { Text("Retry failed") }
            }
        }
    }

    private fun render(
        name: String,
        width: Int,
        height: Int,
        dark: Boolean,
        content: @Composable () -> Unit
    ) {
        val scene = ImageComposeScene(width, height) {
            TeleDriveTheme(darkTheme = dark, dynamicColor = false) {
                Surface(
                    color = MaterialTheme.colorScheme.background,
                    contentColor = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.fillMaxSize()
                ) {
                    Box(modifier = Modifier.fillMaxSize()) {
                        content()
                        Surface(
                            shape = CircleShape,
                            color = MaterialTheme.colorScheme.primaryContainer,
                            modifier = Modifier.align(Alignment.BottomEnd)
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
                            modifier = Modifier.align(Alignment.BottomCenter)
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
    fun pickerPortraitLight() =
        render("vc254-picker-portrait-light", 720, 1600, dark = false) { PickerSelection() }

    @Test
    fun pickerPortraitDark() =
        render("vc254-picker-portrait-dark", 720, 1600, dark = true) { PickerSelection() }

    @Test
    fun pickerLandscapeLight() =
        render("vc254-picker-landscape-light", 1280, 900, dark = false) { PickerSelection() }

    @Test
    fun pickerLandscapeDark() =
        render("vc254-picker-landscape-dark", 1280, 900, dark = true) { PickerSelection() }

    @Test
    fun queuePortraitLight() =
        render("vc254-queue-portrait-light", 720, 1600, dark = false) { Queue() }

    @Test
    fun queuePortraitDark() =
        render("vc254-queue-portrait-dark", 720, 1600, dark = true) { Queue() }
}
