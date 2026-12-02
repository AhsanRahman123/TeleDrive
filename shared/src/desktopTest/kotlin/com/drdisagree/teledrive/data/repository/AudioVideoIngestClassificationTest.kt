package com.drdisagree.teledrive.data.repository

import com.drdisagree.teledrive.core.common.AppResult
import com.drdisagree.teledrive.core.crypto.StreamCrypto
import com.drdisagree.teledrive.core.crypto.WrappedKeyRepository
import com.drdisagree.teledrive.core.dispatchers.DispatcherProvider
import com.drdisagree.teledrive.core.files.AppStoragePaths
import com.drdisagree.teledrive.core.files.FileImporter
import com.drdisagree.teledrive.core.files.LocalCleanup
import com.drdisagree.teledrive.core.files.LocalCopyDeleter
import com.drdisagree.teledrive.core.files.NoteStore
import com.drdisagree.teledrive.core.files.StorageInspector
import com.drdisagree.teledrive.core.media.MediaInfo
import com.drdisagree.teledrive.core.media.MediaMetadataExtractor
import com.drdisagree.teledrive.core.telegram.TelegramClient
import com.drdisagree.teledrive.core.telegram.TelegramLimits
import com.drdisagree.teledrive.core.transfer.CountingBackupSessionTracker
import com.drdisagree.teledrive.core.transfer.TransferScheduler
import com.drdisagree.teledrive.domain.model.BackupTrigger
import com.drdisagree.teledrive.domain.model.FileCategory
import com.drdisagree.teledrive.domain.repository.ChannelRepository
import com.drdisagree.teledrive.domain.repository.ExclusionRepository
import com.drdisagree.teledrive.domain.model.Exclusion
import com.drdisagree.teledrive.domain.usecase.DecideBackupActionUseCase
import com.drdisagree.teledrive.domain.usecase.EvaluateExclusionsUseCase
import com.drdisagree.teledrive.domain.usecase.ValidateUploadUseCase
import com.drdisagree.teledrive.testing.unused
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc190 Note 3 ingest: both local doors (backup registration and manual
 * import) probe the container before stamping a category, so an MP4 named
 * `.m4a` that carries a video track is stored as VIDEO, while genuine audio
 * and unprobeable files keep the name-derived AUDIO stamp.
 */
class AudioVideoIngestClassificationTest {

    private val harness = SyncHarness()
    private val database = harness.database
    private val root: File = Files.createTempDirectory("ingest-classification").toFile()
    private val media = File(root, "Media").apply { mkdirs() }

    @After
    fun tearDown() {
        harness.close()
        root.deleteRecursively()
    }

    /** Probe answers by file name, standing in for the container contents. */
    private val probe = object : MediaMetadataExtractor {
        override fun extract(file: File, mimeType: String): MediaInfo = when (file.name) {
            "reel.m4a" -> MediaInfo(1080, 1920, 4_000, hasVideoTrack = true)
            "song.m4a", "song.mp3" -> MediaInfo(null, null, 200_000, hasVideoTrack = false)
            else -> MediaInfo(null, null, null, hasVideoTrack = null)
        }
    }

    @Test
    fun `backup registration stores a video-carrying m4a as video and real audio as audio`() =
        runBlocking {
            File(media, "reel.m4a").writeText("reel")
            File(media, "song.m4a").writeText("song")
            File(media, "mystery.m4a").writeText("mystery")

            backups().startBackup(BackupTrigger.MANUAL)

            val reel = database.fileDao().byLocalPath(File(media, "reel.m4a").absolutePath, TEST_CHAT)!!
            assertEquals(FileCategory.VIDEO, reel.category)
            assertEquals("video/mp4", reel.mimeType)

            val song = database.fileDao().byLocalPath(File(media, "song.m4a").absolutePath, TEST_CHAT)!!
            assertEquals(FileCategory.AUDIO, song.category)
            assertEquals("audio/mp4", song.mimeType)

            // Probe could not answer: never guess, the stamped pair stands.
            val mystery = database.fileDao()
                .byLocalPath(File(media, "mystery.m4a").absolutePath, TEST_CHAT)!!
            assertEquals(FileCategory.AUDIO, mystery.category)
            assertEquals("audio/mp4", mystery.mimeType)
        }

    @Test
    fun `local import probes the file before stamping`() = runBlocking {
        val reelFile = File(root, "reel.m4a").apply { writeText("reel") }
        val songFile = File(root, "song.mp3").apply { writeText("song") }

        val reel = files().importLocalFile(reelFile.absolutePath, null, null)
        assertTrue(reel is AppResult.Success)
        val reelFile2 = (reel as AppResult.Success).value
        assertEquals(FileCategory.VIDEO, reelFile2.category)
        assertEquals("video/mp4", reelFile2.mimeType)

        val song = files().importLocalFile(songFile.absolutePath, null, null)
        assertTrue(song is AppResult.Success)
        val songDomain = (song as AppResult.Success).value
        assertEquals(FileCategory.AUDIO, songDomain.category)
        assertEquals("audio/mpeg", songDomain.mimeType)
    }

    private fun files() = FileRepositoryImpl(
        fileDao = database.fileDao(),
        folderDao = database.folderDao(),
        filePartDao = database.filePartDao(),
        publishScheduler = harness.scheduler,
        localCopyDeleter = object : LocalCopyDeleter {
            override fun delete(paths: List<String>): LocalCleanup {
                var deleted = 0
                for (path in paths) {
                    val file = File(path)
                    if (!file.exists() || file.delete()) deleted++
                }
                return LocalCleanup(deletedCount = deleted)
            }

            override fun isGone(path: String): Boolean = !File(path).exists()
        },
        telegramClient = harness.telegram,
        manifestCodec = harness.codec,
        folderPathResolver = harness.folderPaths,
        activeChannel = harness.activeChannel,
        noteStore = NoteStore(object : AppStoragePaths by harness.storagePaths {
            override val filesDir: File = harness.storagePaths.cacheDir
        }),
        streamCrypto = StreamCrypto(),
        wrappedKeyRepository = unused<WrappedKeyRepository>(),
        settingsRepository = harness.settings,
        fileImporter = unused<FileImporter>(),
        storagePaths = harness.storagePaths,
        mediaMetadataExtractor = probe
    )

    private fun transfers() = TransferRepositoryImpl(
        transferDao = database.transferDao(),
        fileDao = database.fileDao(),
        telegramClient = object : TelegramClient by unused() {
            override suspend fun getLimits() = TelegramLimits.REGULAR
        },
        transferScheduler = object : TransferScheduler {
            override fun kick(allowMetered: Boolean) = Unit
            override fun rekick(allowMetered: Boolean) = Unit
        },
        settingsRepository = harness.settings,
        validateUpload = ValidateUploadUseCase(),
        storageInspector = StorageInspector(paths),
        backupSessionTracker = CountingBackupSessionTracker(
            database.transferDao(),
            database.backupDao()
        ),
        archiveExtractionJobs = com.drdisagree.teledrive.core.archive.ArchiveExtractionJobs()
    )

    private val paths = object : AppStoragePaths by unused() {
        override val filesDir: File = root
        override val externalStorageRoot: File = root
    }

    private fun backups() = BackupRepositoryImpl(
        backupDao = database.backupDao(),
        fileDao = database.fileDao(),
        transferDao = database.transferDao(),
        transferRepository = transfers(),
        backupSessionTracker = CountingBackupSessionTracker(
            database.transferDao(),
            database.backupDao()
        ),
        exclusionRepository = object : ExclusionRepository by unused() {
            override suspend fun getEnabled() = emptyList<Exclusion>()
        },
        settingsRepository = harness.settings,
        decideBackupAction = DecideBackupActionUseCase(EvaluateExclusionsUseCase()),
        mediaMetadataExtractor = probe,
        folderPathResolver = harness.folderPaths,
        fileRepository = files(),
        channelRepository = object : ChannelRepository by unused() {
            override suspend fun backupFolders(chatId: Long) = setOf(media.absolutePath)
        },
        storagePaths = paths,
        dispatchers = object : DispatcherProvider {
            override val main = Dispatchers.Unconfined
            override val io = Dispatchers.IO
            override val default = Dispatchers.Default
        }
    )
}
