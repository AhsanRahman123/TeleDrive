package com.drdisagree.teledrive.presentation.properties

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
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.drdisagree.teledrive.domain.model.DuplicateUploadItem
import com.drdisagree.teledrive.domain.model.FileCategory
import com.drdisagree.teledrive.domain.model.PropertiesContentItem
import com.drdisagree.teledrive.domain.model.PropertiesDriveSlice
import com.drdisagree.teledrive.domain.model.PropertiesTopFile
import com.drdisagree.teledrive.domain.model.PropertiesTypeBucket
import com.drdisagree.teledrive.domain.model.PropertiesTypeSlice
import com.drdisagree.teledrive.domain.model.SelectionProperties
import com.drdisagree.teledrive.presentation.files.DuplicateUploadContent
import com.drdisagree.teledrive.presentation.theme.TeleDriveTheme
import java.io.File
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc255 visual proof at phone width: the REAL PropertiesContent (all four
 * tabs) and DuplicateUploadContent composables with a Solid-scale fixture
 * (13 items, 102 folders, 5,067 files, long names), portrait/landscape,
 * light/dark, bubble + nav pill overlaid like the device.
 */
class Vc255RenderTest {

    private fun fixture(): SelectionProperties {
        val total = 115_719_401L
        return SelectionProperties(
            selectedCount = 13,
            selectedFiles = 4,
            selectedFolders = 9,
            missingCount = 0,
            totalBytes = total,
            recursiveFiles = 5_067,
            recursiveFolders = 102,
            content = listOf(
                PropertiesContentItem(
                    "f1",
                    "Pranto TV anime folder with a very long name that must wrap cleanly",
                    true, 88, 12, 52_428_800, null
                ),
                PropertiesContentItem(
                    "f2", "Download", true, 4_900, 80, 40_000_000, null
                ),
                PropertiesContentItem(
                    "v1", "episode-01-final-1080p-very-long-release-name.mp4",
                    false, 1, 0, 5_537_000, FileCategory.VIDEO
                ),
                PropertiesContentItem(
                    "i1", "poster.jpg", false, 1, 0, 900_000, FileCategory.IMAGE
                ),
                PropertiesContentItem(
                    "z1", "zero.bin", false, 1, 0, 0, FileCategory.OTHER
                )
            ),
            types = listOf(
                PropertiesTypeSlice(PropertiesTypeBucket.VIDEOS, 3_900, 90_000_000),
                PropertiesTypeSlice(PropertiesTypeBucket.IMAGES, 1_000, 20_000_000),
                PropertiesTypeSlice(PropertiesTypeBucket.DOCUMENTS, 100, 3_000_000),
                PropertiesTypeSlice(PropertiesTypeBucket.ARCHIVES, 50, 2_000_000),
                PropertiesTypeSlice(PropertiesTypeBucket.AUDIO, 16, 700_000),
                PropertiesTypeSlice(PropertiesTypeBucket.OTHER, 1, 19_401)
            ),
            topFiles = listOf(
                PropertiesTopFile(
                    "t1", "biggest-movie-file-with-a-long-name-2160p.mkv",
                    30_000_000, FileCategory.VIDEO,
                    "Pranto Drive 2 / Movies / 2026"
                ),
                PropertiesTopFile(
                    "t2", "episode-01.mp4", 5_537_000, FileCategory.VIDEO,
                    "Pranto Drive 2 / Anime / Season 1"
                ),
                PropertiesTopFile(
                    "t3", "backup.zip", 2_000_000, FileCategory.ARCHIVE,
                    "Pranto Drive 2 / Drive root"
                )
            ),
            drives = listOf(
                PropertiesDriveSlice(
                    chatId = 77L,
                    driveName = "Pranto Drive 2",
                    selectedBytes = total,
                    selectedFiles = 5_067,
                    driveTotalBytes = 117_000_000_000L,
                    driveTotalFiles = 9_932
                )
            ),
            locationLabel = "Pranto Drive 2 / Anime",
            parentLabel = "Anime",
            oldestModifiedAt = 1_700_000_000_000,
            newestModifiedAt = 1_765_000_000_000,
            single = null
        )
    }

    private fun duplicates(): List<DuplicateUploadItem> = listOf(
        DuplicateUploadItem(
            sourceIndex = 0,
            fileName = "episode-01-final-1080p-very-long-release-name.mp4",
            sizeBytes = 5_537_000,
            relativeFolder = "Pranto TV anime folder",
            existingLocation = "Pranto Drive 2 / Anime / Season 1",
            existingFolderId = "season",
            existingInTrash = false,
            repeatsBatchFile = false
        ),
        DuplicateUploadItem(
            sourceIndex = 1,
            fileName = "poster.jpg",
            sizeBytes = 900_000,
            relativeFolder = "Pranto TV anime folder",
            existingLocation = "Pranto Drive 2 / Anime (in Trash)",
            existingFolderId = "anime",
            existingInTrash = true,
            repeatsBatchFile = false
        ),
        DuplicateUploadItem(
            sourceIndex = 2,
            fileName = "poster-copy.jpg",
            sizeBytes = 900_000,
            relativeFolder = "Pranto TV anime folder",
            existingLocation = "Also in this upload: Pranto TV anime folder / poster.jpg",
            existingFolderId = null,
            existingInTrash = false,
            repeatsBatchFile = true
        )
    )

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
    fun propertiesInfoPortraitLight() =
        render("vc255-properties-info-portrait-light", 720, 1600, dark = false) {
            PropertiesContent(fixture(), onBack = {}, initialTab = 0)
        }

    @Test
    fun propertiesInfoPortraitDark() =
        render("vc255-properties-info-portrait-dark", 720, 1600, dark = true) {
            PropertiesContent(fixture(), onBack = {}, initialTab = 0)
        }

    @Test
    fun propertiesInfoLandscapeLight() =
        render("vc255-properties-info-landscape-light", 1280, 900, dark = false) {
            PropertiesContent(fixture(), onBack = {}, initialTab = 0)
        }

    @Test
    fun propertiesContentPortraitLight() =
        render("vc255-properties-content-portrait-light", 720, 1600, dark = false) {
            PropertiesContent(fixture(), onBack = {}, initialTab = 1)
        }

    @Test
    fun propertiesTypesPortraitDark() =
        render("vc255-properties-types-portrait-dark", 720, 1600, dark = true) {
            PropertiesContent(fixture(), onBack = {}, initialTab = 2)
        }

    @Test
    fun propertiesTopPortraitLight() =
        render("vc255-properties-top-portrait-light", 720, 1600, dark = false) {
            PropertiesContent(fixture(), onBack = {}, initialTab = 3)
        }

    @Test
    fun propertiesTopLandscapeDark() =
        render("vc255-properties-top-landscape-dark", 1280, 900, dark = true) {
            PropertiesContent(fixture(), onBack = {}, initialTab = 3)
        }

    @Test
    fun duplicateSheetPortraitLight() =
        render("vc255-duplicate-portrait-light", 720, 1600, dark = false) {
            Column(
                modifier = Modifier.fillMaxSize().padding(16.dp),
                verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center
            ) {
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    tonalElevation = 6.dp
                ) {
                    DuplicateUploadContent(
                        items = duplicates(),
                        restCount = 10,
                        onChoice = {},
                        onOpenExistingFolder = {}
                    )
                }
            }
        }

    @Test
    fun duplicateSheetPortraitDark() =
        render("vc255-duplicate-portrait-dark", 720, 1600, dark = true) {
            Column(
                modifier = Modifier.fillMaxSize().padding(16.dp),
                verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center
            ) {
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    tonalElevation = 6.dp
                ) {
                    DuplicateUploadContent(
                        items = duplicates(),
                        restCount = 10,
                        onChoice = {},
                        onOpenExistingFolder = {}
                    )
                }
            }
        }

    @Test
    fun duplicateSheetLandscapeLight() =
        render("vc255-duplicate-landscape-light", 1280, 900, dark = false) {
            Column(
                modifier = Modifier.fillMaxSize().padding(16.dp),
                verticalArrangement = androidx.compose.foundation.layout.Arrangement.Center
            ) {
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    tonalElevation = 6.dp
                ) {
                    DuplicateUploadContent(
                        items = duplicates(),
                        restCount = 0,
                        onChoice = {},
                        onOpenExistingFolder = {}
                    )
                }
            }
        }
}
