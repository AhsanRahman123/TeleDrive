package com.drdisagree.teledrive.desktop.files

import com.drdisagree.teledrive.core.telegram.TelegramCredentials
import com.drdisagree.teledrive.domain.model.UserPreferences
import com.drdisagree.teledrive.domain.repository.SettingsRepository
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** vc280: a failed download write (verification included) leaves no partial copy. */
class DesktopDownloadWriterTest {

    private val workDir: File = Files.createTempDirectory("desktop-writer").toFile()

    @After
    fun tearDown() {
        workDir.deleteRecursively()
    }

    private fun writer(): DesktopDownloadWriter {
        val settings = object : SettingsRepository {
            override val preferences: Flow<UserPreferences> =
                MutableStateFlow(UserPreferences(downloadDirectory = workDir.absolutePath))

            override suspend fun update(transform: (UserPreferences) -> UserPreferences) = Unit
            override suspend fun getTelegramCredentials(): TelegramCredentials? = null
            override suspend fun setTelegramCredentials(credentials: TelegramCredentials) = Unit
            override suspend fun hasStoredTelegramCredentials(): Boolean = false
            override suspend fun clearTelegramCredentials() = Unit
        }
        return DesktopDownloadWriter(settings)
    }

    @Test
    fun `a body that fails mid-write leaves no partial file`() {
        val saved = writer().write("movie.mkv", "video/x-matroska", null) { output ->
            output.write(ByteArray(1024) { 7 })
            error("Downloaded content does not match")
        }

        assertNull(saved)
        val root = File(workDir, "TeleDrive")
        assertTrue(root.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun `a good body is saved under the download root`() {
        val saved = writer().write("movie.mkv", "video/x-matroska", "Trips") { output ->
            output.write(byteArrayOf(1, 2, 3))
        }

        assertEquals(
            File(workDir, "TeleDrive/Trips/movie.mkv").absolutePath,
            saved
        )
        assertEquals(3, File(saved!!).length())
    }
}
