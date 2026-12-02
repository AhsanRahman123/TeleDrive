package com.drdisagree.teledrive.presentation.preview

import com.drdisagree.teledrive.core.media.InMemoryOnlineLyricsCache
import com.drdisagree.teledrive.core.media.LyricsQuery
import com.drdisagree.teledrive.core.media.OnlineLyricsCandidate
import com.drdisagree.teledrive.core.media.OnlineLyricsLookup
import com.drdisagree.teledrive.core.media.OnlineLyricsSource
import com.drdisagree.teledrive.domain.model.FileCategory
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

/**
 * vc191 S8: the online fallthrough, driven through the REAL
 * [PreviewViewModel] lyrics entry points (the same ones the player and
 * the in-zip overlay call), with a fake source — no live network.
 *
 * Pinned behaviour:
 * - a file with NO embedded lyrics falls through to the online lookup and
 *   the result is labelled ONLINE / "Lyrics from LRCLIB";
 * - embedded lyrics always win and the source is never consulted;
 * - no match / source error settle into the honest [LyricsState.None];
 * - the in-zip seam ([PreviewViewModel.loadLyricsFromText] with a query)
 *   falls through the same way when the tag read found none.
 */
class OnlineLyricsViewModelTest {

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

    private class FakeSource(
        val behaviour: (LyricsQuery) -> List<OnlineLyricsCandidate>
    ) : OnlineLyricsSource {
        override val label = "LRCLIB"
        val calls = AtomicInteger(0)
        val queries = mutableListOf<LyricsQuery>()

        override suspend fun search(query: LyricsQuery): List<OnlineLyricsCandidate> {
            calls.incrementAndGet()
            queries += query
            return behaviour(query)
        }
    }

    private val yellowCandidate = OnlineLyricsCandidate(
        trackName = "Yellow",
        artistName = "Coldplay",
        durationSeconds = 269.0,
        plainLyrics = "Look at the stars",
        syncedLyrics = "[00:01.00] Look at the stars\n[00:06.00] Look how they shine for you"
    )

    private fun viewModel(source: OnlineLyricsSource): PreviewViewModel =
        buildPreviewViewModel(
            file = previewDriveFile(
                id = "online-lyrics",
                name = "songs.zip",
                mimeType = "application/zip",
                category = FileCategory.ARCHIVE,
                sizeBytes = 4096
            ),
            rootDir = folder.root,
            onlineLyricsLookup = OnlineLyricsLookup(
                InMemoryOnlineLyricsCache(),
                listOf(source)
            )
        )

    private suspend fun awaitLyrics(viewModel: PreviewViewModel): LyricsState {
        awaitPreviewCondition("lyrics settle") {
            viewModel.lyricsState.value !is LyricsState.Idle &&
                viewModel.lyricsState.value !is LyricsState.Loading
        }
        return viewModel.lyricsState.value
    }

    @Test
    fun `no embedded lyrics falls through online and is labelled`() = runVmTest {
        val source = FakeSource { listOf(yellowCandidate) }
        val viewModel = viewModel(source)
        val audio = folder.newFile("Coldplay - Yellow.mp3")
            .apply { writeBytes(ByteArray(64) { it.toByte() }) }
        viewModel.loadLyricsForPath("online-0", audio.absolutePath)
        val found = awaitLyrics(viewModel) as LyricsState.Found
        assertEquals(LyricsOrigin.ONLINE, found.origin)
        assertEquals("Lyrics from LRCLIB", found.sourceLabel)
        assertTrue("synced online lyrics feed the synced display", found.content.synced)
        assertEquals("Look at the stars", found.content.lines.first().text)
        assertEquals(
            LyricsQuery("Yellow", "Coldplay", null),
            source.queries.single()
        )
    }

    @Test
    fun `embedded lyrics win and the source is never consulted`() = runVmTest {
        val source = FakeSource { listOf(yellowCandidate) }
        val viewModel = viewModel(source)
        val audio = folder.newFile("Coldplay - Yellow.mp3")
            .apply { writeBytes(id3v23Uslt("[00:03.00]Embedded synced")) }
        viewModel.loadLyricsForPath("online-1", audio.absolutePath)
        val found = awaitLyrics(viewModel) as LyricsState.Found
        assertEquals(LyricsOrigin.EMBEDDED, found.origin)
        assertNull(found.sourceLabel)
        assertEquals("Embedded synced", found.content.plainText)
        assertEquals(0, source.calls.get())
    }

    @Test
    fun `online no match settles into the honest none state`() = runVmTest {
        val viewModel = viewModel(FakeSource { emptyList() })
        val audio = folder.newFile("Nobody - Nothing.mp3")
            .apply { writeBytes(ByteArray(64) { it.toByte() }) }
        viewModel.loadLyricsForPath("online-2", audio.absolutePath)
        assertEquals(LyricsState.None, awaitLyrics(viewModel))
    }

    @Test
    fun `online source error settles into the honest none state`() = runVmTest {
        val viewModel = viewModel(FakeSource { throw IllegalStateException("planted: offline") })
        val audio = folder.newFile("Coldplay - Yellow.mp3")
            .apply { writeBytes(ByteArray(64) { it.toByte() }) }
        viewModel.loadLyricsForPath("online-3", audio.absolutePath)
        assertEquals(LyricsState.None, awaitLyrics(viewModel))
    }

    @Test
    fun `in-zip tag-read seam falls through online when the tag read found none`() =
        runVmTest {
            val source = FakeSource { listOf(yellowCandidate) }
            val viewModel = viewModel(source)
            viewModel.loadLyricsFromText(
                "archive-entry-0",
                null,
                LyricsQuery("Yellow", "Coldplay", 269)
            )
            val found = awaitLyrics(viewModel) as LyricsState.Found
            assertEquals(LyricsOrigin.ONLINE, found.origin)
            assertEquals("Lyrics from LRCLIB", found.sourceLabel)
        }

    @Test
    fun `in-zip tag-read seam keeps embedded text without consulting the source`() =
        runVmTest {
            val source = FakeSource { listOf(yellowCandidate) }
            val viewModel = viewModel(source)
            viewModel.loadLyricsFromText(
                "archive-entry-1",
                "[00:02.00]From the zip tag",
                LyricsQuery("Yellow", "Coldplay", 269)
            )
            val found = viewModel.lyricsState.value as LyricsState.Found
            assertEquals(LyricsOrigin.EMBEDDED, found.origin)
            assertEquals("From the zip tag", found.content.plainText)
            assertEquals(0, source.calls.get())
        }

    private fun be32(value: Int): ByteArray = byteArrayOf(
        (value ushr 24).toByte(), (value ushr 16).toByte(),
        (value ushr 8).toByte(), value.toByte()
    )

    private fun syncsafe(value: Int): ByteArray = byteArrayOf(
        ((value ushr 21) and 0x7F).toByte(), ((value ushr 14) and 0x7F).toByte(),
        ((value ushr 7) and 0x7F).toByte(), (value and 0x7F).toByte()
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
