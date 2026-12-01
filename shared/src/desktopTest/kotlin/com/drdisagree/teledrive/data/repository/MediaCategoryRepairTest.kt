package com.drdisagree.teledrive.data.repository

import com.drdisagree.teledrive.core.media.MediaInfo
import com.drdisagree.teledrive.core.media.MediaMetadataExtractor
import com.drdisagree.teledrive.data.local.entity.FileEntity
import com.drdisagree.teledrive.domain.model.BackupState
import com.drdisagree.teledrive.domain.model.FileCategory
import java.io.File
import java.nio.file.Files
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * vc190 Note 3 heal pass: stored AUDIO rows whose local file probes with a
 * video track are reclassified to VIDEO; every other row is bit-identical.
 */
class MediaCategoryRepairTest {

    private val harness = SyncHarness()
    private val fileDao = harness.database.fileDao()
    private val root: File = Files.createTempDirectory("category-repair").toFile()

    @After
    fun tearDown() {
        harness.close()
        root.deleteRecursively()
    }

    /** Probe answers by file name, standing in for the container contents. */
    private val probe = object : MediaMetadataExtractor {
        override fun extract(file: File, mimeType: String): MediaInfo = when (file.name) {
            "reel.m4a" -> MediaInfo(1080, 1920, 4_000, hasVideoTrack = true)
            "song.m4a" -> MediaInfo(null, null, 200_000, hasVideoTrack = false)
            else -> MediaInfo(null, null, null, hasVideoTrack = null)
        }
    }

    private fun repair() = MediaCategoryRepair(fileDao, probe)

    private suspend fun row(
        id: String,
        name: String,
        localFile: File?,
        category: FileCategory = FileCategory.AUDIO,
        mimeType: String = "audio/mp4"
    ): FileEntity {
        val entity = FileEntity(
            id = id,
            folderId = null,
            name = name,
            sizeBytes = 10,
            mimeType = mimeType,
            category = category,
            localPath = localFile?.absolutePath,
            contentHash = null,
            chatId = TEST_CHAT,
            messageId = null,
            remoteFileId = null,
            remoteUniqueId = null,
            backupState = BackupState.NONE,
            createdAt = 1,
            modifiedAt = 1,
            addedAt = 1
        )
        fileDao.upsert(entity)
        return entity
    }

    private fun localFile(name: String): File =
        File(root, name).apply { writeText("x") }

    @Test
    fun `audio row whose file has a video track flips to video`() = runBlocking {
        row("reel", "reel.m4a", localFile("reel.m4a"))

        assertEquals(1, repair().repairMisclassifiedAudio())

        val healed = fileDao.byId("reel")!!
        assertEquals(FileCategory.VIDEO, healed.category)
        assertEquals("video/mp4", healed.mimeType)
        assertEquals(1080, healed.width)
        assertEquals(1920, healed.height)
    }

    @Test
    fun `genuine audio and unprobeable rows are untouched`() = runBlocking {
        val song = row("song", "song.m4a", localFile("song.m4a"))
        val unknown = row("unknown", "unknown.m4a", localFile("unknown.m4a"))
        val missing = row("missing", "reel.m4a", File(root, "not-on-disk.m4a"))
        val remoteOnly = row("remote", "reel.m4a", null)

        assertEquals(0, repair().repairMisclassifiedAudio())

        assertEquals(song, fileDao.byId("song"))
        assertEquals(unknown, fileDao.byId("unknown"))
        assertEquals(missing, fileDao.byId("missing"))
        assertEquals(remoteOnly, fileDao.byId("remote"))
    }

    @Test
    fun `the pass is idempotent`() = runBlocking {
        row("reel", "reel.m4a", localFile("reel.m4a"))

        assertEquals(1, repair().repairMisclassifiedAudio())
        assertEquals(0, repair().repairMisclassifiedAudio())
        assertEquals(FileCategory.VIDEO, fileDao.byId("reel")!!.category)
    }
}
