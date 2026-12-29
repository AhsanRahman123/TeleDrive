package com.drdisagree.teledrive.presentation

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.drdisagree.teledrive.domain.model.MediaAlbum
import com.drdisagree.teledrive.presentation.common.Formatters
import com.drdisagree.teledrive.presentation.components.thumbnailPillSpec
import com.drdisagree.teledrive.presentation.gallery.AlbumCard
import com.drdisagree.teledrive.presentation.home.BackupFreshnessKind
import com.drdisagree.teledrive.presentation.home.backupFreshnessKind
import com.drdisagree.teledrive.presentation.search.SearchFilters
import com.drdisagree.teledrive.presentation.search.searchFileQuerySpec
import com.drdisagree.teledrive.presentation.theme.TeleDriveTheme
import java.io.File
import java.util.Calendar
import java.util.TimeZone
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** vc279 MISC red tests: Notes 68, 27, 71, 65 (+ screenshot proof). */
class Vc279MiscTest {

    private fun epochAt(hour: Int, minute: Int): Long =
        Calendar.getInstance(TimeZone.getDefault()).apply {
            set(2026, Calendar.DECEMBER, 30, hour, minute, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis

    @Test
    fun note68_timesAre12HourWithAmPm() {
        val night = Formatters.time(epochAt(22, 7))
        assertTrue("expected 10:07 PM, was $night", night.contains("10:07") && night.contains("PM"))
        val afterMidnight = Formatters.time(epochAt(0, 43))
        assertTrue(
            "expected 12:43 AM, was $afterMidnight",
            afterMidnight.contains("12:43") && afterMidnight.contains("AM")
        )
        val stamp = Formatters.dateTime(epochAt(22, 7))
        assertTrue("dateTime must be 12-hour, was $stamp", stamp.contains("PM"))
        assertFalse("dateTime must not show 22:, was $stamp", stamp.contains("22:"))
    }

    @Test
    fun note27_allBackedUpNeverReadsAsContradiction() {
        // Title says "Backed up"; subtitle must not lead with
        // "Automatic backup is off" when everything is already safe.
        assertEquals(
            BackupFreshnessKind.ALL_IN_TELEGRAM,
            backupFreshnessKind(
                autoBackupEnabled = false, lastBackupAt = null,
                totalFiles = 10, backedUpCount = 10
            )
        )
        assertEquals(
            BackupFreshnessKind.ALL_IN_TELEGRAM,
            backupFreshnessKind(
                autoBackupEnabled = false, lastBackupAt = 123L,
                totalFiles = 10, backedUpCount = 10
            )
        )
        // Files still waiting + auto off: the off state IS the news.
        assertEquals(
            BackupFreshnessKind.AUTO_OFF,
            backupFreshnessKind(
                autoBackupEnabled = false, lastBackupAt = null,
                totalFiles = 10, backedUpCount = 4
            )
        )
        assertEquals(
            BackupFreshnessKind.NEVER,
            backupFreshnessKind(
                autoBackupEnabled = true, lastBackupAt = null,
                totalFiles = 10, backedUpCount = 4
            )
        )
    }

    @Test
    fun note71_albumPillReadsAlbumNumber() {
        val spec = thumbnailPillSpec(
            number = 9, kindLabel = "Album", tileDp = 160f,
            realThumbnail = true, tileWidthDp = 160f,
            placeholderNumberOnly = false
        )
        assertEquals("Album #9", spec.text)
        // Other kinds keep the locked number-first tagging.
        val video = thumbnailPillSpec(
            number = 9, kindLabel = "Video", tileDp = 160f,
            realThumbnail = true, tileWidthDp = 160f,
            placeholderNumberOnly = false
        )
        assertTrue(video.text.startsWith("9 Video"))
    }

    @Test
    fun note65_namedSearchSpansEveryDriveAndHidden() {
        val spec = searchFileQuerySpec("sparkle", SearchFilters())
        assertTrue("named search must span drives", spec.allDrives)
        assertTrue("named search must find hidden-folder files", spec.showHidden)
        assertTrue(spec.showArchived)
        assertEquals("sparkle", spec.nameQuery)
        // A category section with no typed query stays on the
        // active drive (its counts are that drive's counts).
        val section = searchFileQuerySpec(
            "",
            SearchFilters(
                category = com.drdisagree.teledrive.domain.model.FileCategory.AUDIO
            )
        )
        assertFalse(section.allDrives)
        assertFalse(section.showHidden)
    }

    @Test
    fun screenshotAlbumPillAnd12HourPhoneWidth() {
        val scene = ImageComposeScene(720, 1100) {
            TeleDriveTheme(darkTheme = false, dynamicColor = false) {
                Surface(
                    color = MaterialTheme.colorScheme.background,
                    modifier = Modifier.fillMaxSize()
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            "Picker row date: " + Formatters.dateTime(epochAt(22, 7)),
                            style = MaterialTheme.typography.bodyLarge
                        )
                        Text(
                            "Backup card: Backed up · Every file is in Telegram",
                            style = MaterialTheme.typography.bodyLarge
                        )
                        Box(modifier = Modifier.width(320.dp).padding(top = 16.dp)) {
                            AlbumCard(
                                album = MediaAlbum("al9", "Trip photos", 128, null, 0L),
                                onClick = {},
                                number = 9
                            )
                        }
                    }
                }
            }
        }
        try {
            val data = scene.render().encodeToData(EncodedImageFormat.PNG)
            assertTrue(data != null && data.size > 1000)
            val dir = File("build/backup-screenshots").apply { mkdirs() }
            File(dir, "vc279-misc-album-12hour.png").writeBytes(data!!.bytes)
        } finally {
            scene.close()
        }
    }
}
