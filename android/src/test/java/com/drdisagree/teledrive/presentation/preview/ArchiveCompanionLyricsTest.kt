package com.drdisagree.teledrive.presentation.preview

import com.drdisagree.teledrive.domain.model.FileCategory
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * vc189 Note 37 glue (S17) — the in-zip `.lrc` COMPANION leg, driven
 * through the REAL [PreviewViewModel.loadLyricsForPath] overload the
 * Android overlay calls: the companion supplier stands in for
 * `ArchiveEntryThumbnailStore.syncedLyricsText` (its own read-once /
 * sidecar behaviour is covered by ArchiveEntryThumbnailStoreTest), and
 * the audio side is a real extracted-temp file on disk, exactly what an
 * in-zip audio entry plays from.
 *
 * The priority pinned here is the one S14's reader implements for local
 * files with a sidecar `.lrc`: embedded synced lyrics in the audio file
 * itself first, then the companion `.lrc`, then embedded plain lyrics;
 * a null companion leaves the temp-file flow untouched.
 */
class ArchiveCompanionLyricsTest {

    @get:Rule
    val folder = TemporaryFolder()

    private val mainDispatcher = UnconfinedTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(mainDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun viewModel(): PreviewViewModel = buildPreviewViewModel(
        file = previewDriveFile(
            id = "zip-lyrics",
            name = "songs.zip",
            mimeType = "application/zip",
            category = FileCategory.ARCHIVE,
            sizeBytes = 4096
        ),
        rootDir = folder.root
    )

    private fun tempAudio(bytes: ByteArray): File =
        folder.newFile("entry.mp3").apply { writeBytes(bytes) }

    private suspend fun awaitLyrics(
        viewModel: PreviewViewModel,
        description: String
    ): LyricsState {
        awaitPreviewCondition(description) {
            viewModel.lyricsState.value !is LyricsState.Idle &&
                viewModel.lyricsState.value !is LyricsState.Loading
        }
        return viewModel.lyricsState.value
    }

    @Test
    fun `companion lrc is consulted for an archive entry and beats embedded plain lyrics`() =
        runVmTest {
            val viewModel = viewModel()
            val audio = tempAudio(id3v23Uslt("Embedded plain line"))
            val consulted = AtomicBoolean(false)
            viewModel.loadLyricsForPath("archive-0", audio.absolutePath) {
                consulted.set(true)
                "[00:01.00]Companion one\n[00:02.50]Companion two"
            }
            val state = awaitLyrics(viewModel, "companion lyrics settle")
            assertTrue("companion supplier must be consulted", consulted.get())
            val found = state as LyricsState.Found
            assertTrue("companion LRC text is synced", found.content.synced)
            assertEquals(
                listOf(1000L to "Companion one", 2500L to "Companion two"),
                found.content.lines.map { it.timeMs to it.text }
            )
        }

    @Test
    fun `embedded synced lyrics in the audio file win over the companion`() =
        runVmTest {
            val viewModel = viewModel()
            val audio = tempAudio(id3v23Uslt("[00:03.00]Embedded synced"))
            viewModel.loadLyricsForPath("archive-1", audio.absolutePath) {
                "[00:01.00]Companion one"
            }
            val state = awaitLyrics(viewModel, "embedded synced lyrics settle")
            val found = state as LyricsState.Found
            assertTrue(found.content.synced)
            assertEquals(
                listOf(3000L to "Embedded synced"),
                found.content.lines.map { it.timeMs to it.text }
            )
        }

    @Test
    fun `null companion leaves the temp file flow untouched`() = runVmTest {
        val viewModel = viewModel()
        val audio = tempAudio(id3v23Uslt("Embedded plain line"))
        val consulted = AtomicInteger(0)
        viewModel.loadLyricsForPath("archive-2", audio.absolutePath) {
            consulted.incrementAndGet()
            null
        }
        val state = awaitLyrics(viewModel, "embedded plain lyrics settle")
        assertEquals(1, consulted.get())
        val found = state as LyricsState.Found
        assertFalse("embedded USLT text stays unsynced", found.content.synced)
        assertEquals("Embedded plain line", found.content.plainText)
    }

    @Test
    fun `no embedded lyrics and no companion is the plain no-lyrics state`() =
        runVmTest {
            val viewModel = viewModel()
            val audio = tempAudio(ByteArray(64) { it.toByte() })
            viewModel.loadLyricsForPath("archive-3", audio.absolutePath) { null }
            val state = awaitLyrics(viewModel, "no-lyrics state settles")
            assertEquals(LyricsState.None, state)
        }

    @Test
    fun `unsynced companion text displays as unsynced lyrics`() = runVmTest {
        val viewModel = viewModel()
        val audio = tempAudio(ByteArray(64) { it.toByte() })
        viewModel.loadLyricsForPath("archive-4", audio.absolutePath) {
            "Companion plain one\nCompanion plain two"
        }
        val state = awaitLyrics(viewModel, "unsynced companion settles")
        val found = state as LyricsState.Found
        assertFalse("plain companion text is never fake-synced", found.content.synced)
        assertEquals(
            "Companion plain one\nCompanion plain two",
            found.content.plainText
        )
    }

    // ---- fixture builders (mirrors EmbeddedLyricsTest's ID3 writer) -------

    private fun syncsafe(size: Int): ByteArray = byteArrayOf(
        ((size shr 21) and 0x7F).toByte(),
        ((size shr 14) and 0x7F).toByte(),
        ((size shr 7) and 0x7F).toByte(),
        (size and 0x7F).toByte()
    )

    private fun be32(value: Int): ByteArray = byteArrayOf(
        ((value shr 24) and 0xFF).toByte(),
        ((value shr 16) and 0xFF).toByte(),
        ((value shr 8) and 0xFF).toByte(),
        (value and 0xFF).toByte()
    )

    private fun id3v23Uslt(text: String): ByteArray {
        val payload = byteArrayOf(3) + "eng".encodeToByteArray() + byteArrayOf(0) +
            text.encodeToByteArray()
        val frame = "USLT".encodeToByteArray() + be32(payload.size) +
            byteArrayOf(0, 0) + payload
        return "ID3".encodeToByteArray() + byteArrayOf(3, 0, 0) +
            syncsafe(frame.size) + frame
    }
}
