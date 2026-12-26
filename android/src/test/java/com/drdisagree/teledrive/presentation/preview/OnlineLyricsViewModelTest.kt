package com.drdisagree.teledrive.presentation.preview

import com.drdisagree.teledrive.core.media.InMemoryOnlineLyricsCache
import com.drdisagree.teledrive.core.media.LyricsQuery
import com.drdisagree.teledrive.core.media.OnlineLyricsCandidate
import com.drdisagree.teledrive.core.media.OnlineLyricsLookup
import com.drdisagree.teledrive.core.media.OnlineLyricsSource
import com.drdisagree.teledrive.domain.model.FileCategory
import com.drdisagree.teledrive.domain.model.UserPreferences
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.first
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

    private fun viewModel(
        source: OnlineLyricsSource,
        mediaMetadataExtractor: com.drdisagree.teledrive.core.media.MediaMetadataExtractor? = null
    ): PreviewViewModel =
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
            ),
            mediaMetadataExtractor = mediaMetadataExtractor
        )

    /** vc257: a duration probe answering a fixed length for any file. */
    private fun durationProbe(durationMs: Long) =
        object : com.drdisagree.teledrive.core.media.MediaMetadataExtractor {
            override fun extract(
                file: File,
                mimeType: String
            ): com.drdisagree.teledrive.core.media.MediaInfo =
                com.drdisagree.teledrive.core.media.MediaInfo(null, null, durationMs)
        }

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
        // vc265: synced acceptance needs a duration-proven match;
        // probe the file at the candidate's 269s.
        val viewModel = viewModel(source, durationProbe(269_000))
        val audio = folder.newFile("Coldplay - Yellow.mp3")
            .apply { writeBytes(ByteArray(64) { it.toByte() }) }
        viewModel.loadLyricsForPath("online-0", audio.absolutePath)
        val found = awaitLyrics(viewModel) as LyricsState.Found
        assertEquals(LyricsOrigin.ONLINE, found.origin)
        assertEquals("Lyrics from LRCLIB", found.sourceLabel)
        assertTrue("synced online lyrics feed the synced display", found.content.synced)
        assertEquals("Look at the stars", found.content.lines.first().text)
        assertEquals(
            LyricsQuery("Yellow", "Coldplay", 269),
            source.queries.single()
        )
    }

    /**
     * vc257: the archive/local route probes the temp file's real
     * duration and carries it in the online query, exactly like the
     * Files route carries `file.durationMs` — before vc257 this route
     * queried durationless, skipping LRCLIB's exact get and all
     * duration ranking, so a wrong recording's lyrics could win.
     */
    @Test
    fun `archive path query carries the probed duration`() = runVmTest {
        val source = FakeSource { listOf(yellowCandidate) }
        val viewModel = viewModel(source, durationProbe(269_000))
        val audio = folder.newFile("Coldplay - Yellow.mp3")
            .apply { writeBytes(ByteArray(64) { it.toByte() }) }
        viewModel.loadLyricsForPath("online-dur-0", audio.absolutePath)
        val found = awaitLyrics(viewModel) as LyricsState.Found
        assertEquals(LyricsOrigin.ONLINE, found.origin)
        assertEquals(
            LyricsQuery("Yellow", "Coldplay", 269),
            source.queries.single()
        )
    }

    /** vc257: the companion-`.lrc` archive overload probes duration too. */
    @Test
    fun `companion archive path query carries the probed duration`() = runVmTest {
        val source = FakeSource { listOf(yellowCandidate) }
        val viewModel = viewModel(source, durationProbe(269_000))
        val audio = folder.newFile("extracted-entry-0")
            .apply { writeBytes(ByteArray(64) { it.toByte() }) }
        viewModel.loadLyricsForPath(
            "online-dur-1",
            audio.absolutePath,
            displayName = "Coldplay - Yellow.mp3"
        ) { null }
        val found = awaitLyrics(viewModel) as LyricsState.Found
        assertEquals(LyricsOrigin.ONLINE, found.origin)
        assertEquals(
            LyricsQuery("Yellow", "Coldplay", 269),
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
        // vc258: embedded Found now carries its origin label so the
        // always-visible source entry can say "From file" (before
        // vc258 it was null and no source option existed at all).
        assertEquals("From file", found.sourceLabel)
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

    /**
     * vc200 Item 3 (b): an embedded read that THROWS must not abort the
     * whole lyrics load — before the fix, startLyricsLoad's runCatching
     * settled the load as None and the online lookup never ran.
     */
    @Test
    fun `embedded read failure still falls through to the online lookup`() = runVmTest {
        val source = FakeSource { listOf(yellowCandidate) }
        val viewModel = viewModel(source)
        val throwingSource = object : com.drdisagree.teledrive.core.media.MediaByteSource {
            override suspend fun size(): Long = throw IllegalStateException("planted: unreadable tag block")
            override suspend fun read(position: Long, count: Int): ByteArray =
                throw IllegalStateException("planted: unreadable tag block")
            override fun close() = Unit
        }
        viewModel.loadLyricsFromSource(
            "online-throw",
            throwingSource,
            query = LyricsQuery("Yellow", "Coldplay", 269)
        )
        val found = awaitLyrics(viewModel) as LyricsState.Found
        assertEquals(LyricsOrigin.ONLINE, found.origin)
        assertEquals("Lyrics from LRCLIB", found.sourceLabel)
        assertEquals(1, source.calls.get())
    }

    /**
     * vc200 Item 3 (d): the lookup identity comes from the file's own
     * tags when they exist — this file's NAME derives a wrong query
     * ("Random" / "Garbage Name"), its TIT2/TPE1 tags carry the truth.
     */
    @Test
    fun `tag identity is preferred over the filename for the lookup`() = runVmTest {
        val source = FakeSource { listOf(yellowCandidate) }
        val viewModel = viewModel(source)
        val audio = folder.newFile("Random - Garbage Name.mp3")
            .apply { writeBytes(id3v23TaggedIdentity("Yellow", "Coldplay")) }
        viewModel.loadLyricsForPath("online-tag", audio.absolutePath)
        val found = awaitLyrics(viewModel) as LyricsState.Found
        assertEquals(LyricsOrigin.ONLINE, found.origin)
        assertEquals(
            LyricsQuery("Yellow", "Coldplay", null),
            source.queries.single()
        )
    }

    // ---- vc211: manual per-song source pick (lyrics view picker) ----

    private class LabelledSource(
        override val label: String,
        val behaviour: (LyricsQuery) -> List<OnlineLyricsCandidate>
    ) : OnlineLyricsSource {
        val calls = AtomicInteger(0)
        override suspend fun search(query: LyricsQuery): List<OnlineLyricsCandidate> {
            calls.incrementAndGet()
            return behaviour(query)
        }
    }

    private fun viewModel(
        sources: List<OnlineLyricsSource>,
        prefs: UserPreferences = UserPreferences(),
        settings: PreviewFakeSettings = PreviewFakeSettings(prefs),
        // vc265: duration-proven automatic pick stops the bench walk,
        // so a manual pick's call counts stay exact.
        mediaMetadataExtractor: com.drdisagree.teledrive.core.media.MediaMetadataExtractor? =
            durationProbe(269_000)
    ): PreviewViewModel = buildPreviewViewModel(
        file = previewDriveFile(
            id = "online-lyrics-manual",
            name = "songs.zip",
            mimeType = "application/zip",
            category = FileCategory.ARCHIVE,
            sizeBytes = 4096
        ),
        rootDir = folder.root,
        prefs = prefs,
        settings = settings,
        onlineLyricsLookup = OnlineLyricsLookup(
            InMemoryOnlineLyricsCache(),
            sources
        ),
        mediaMetadataExtractor = mediaMetadataExtractor
    )

    private fun garbageAudio(name: String): File =
        folder.newFile(name).apply { writeBytes(ByteArray(64) { it.toByte() }) }

    @Test
    fun `manual pick refetches from the picked source only and relabels`() = runVmTest {
        val lrcLib = LabelledSource("LRCLIB") { listOf(yellowCandidate) }
        val netEase = LabelledSource("NetEase") {
            listOf(yellowCandidate.copy(plainLyrics = "NetEase words", syncedLyrics = null))
        }
        val viewModel = viewModel(listOf(lrcLib, netEase))
        viewModel.loadLyricsForPath("manual-0", garbageAudio("Coldplay - Yellow.mp3").absolutePath)
        val automatic = awaitLyrics(viewModel) as LyricsState.Found
        assertEquals("Lyrics from LRCLIB", automatic.sourceLabel)

        viewModel.fetchLyricsFromSource("NetEase")
        val manual = awaitLyrics(viewModel) as LyricsState.Found
        assertEquals(LyricsOrigin.ONLINE, manual.origin)
        assertEquals("Lyrics from NetEase", manual.sourceLabel)
        assertEquals("NetEase words", manual.content.lines.first().text)
        assertEquals("the automatic winner is not re-queried by a manual pick", 1, lrcLib.calls.get())
        assertEquals(1, netEase.calls.get())
    }

    @Test
    fun `manual pick miss is honest about the picked source and never falls back`() = runVmTest {
        val lrcLib = LabelledSource("LRCLIB") { listOf(yellowCandidate) }
        val netEase = LabelledSource("NetEase") { emptyList() }
        val viewModel = viewModel(listOf(lrcLib, netEase))
        viewModel.loadLyricsForPath("manual-1", garbageAudio("Coldplay - Yellow.mp3").absolutePath)
        awaitLyrics(viewModel)

        viewModel.fetchLyricsFromSource("NetEase")
        val miss = awaitLyrics(viewModel)
        assertEquals(
            LyricsState.NotFoundOnSource("NetEase", failed = false),
            miss
        )
        assertEquals("no silent fallback to the source that has the song", 1, lrcLib.calls.get())
        assertEquals(1, netEase.calls.get())
    }

    @Test
    fun `manual pick never rewrites the persisted source prefs`() = runVmTest {
        // PLANTED-FAILURE PIN: any settingsRepository.update in the
        // manual path (e.g. persisting the pick as the new global
        // order) changes the fake's state and fails this test.
        val prefs = UserPreferences(
            lyricsSourceOrder = "NetEase,LRCLIB",
            lyricsDisabledSources = setOf("KuGou")
        )
        val settings = PreviewFakeSettings(prefs)
        val lrcLib = LabelledSource("LRCLIB") { listOf(yellowCandidate) }
        val netEase = LabelledSource("NetEase") { listOf(yellowCandidate) }
        val viewModel = viewModel(listOf(lrcLib, netEase), prefs, settings)
        viewModel.loadLyricsForPath("manual-2", garbageAudio("Coldplay - Yellow.mp3").absolutePath)
        awaitLyrics(viewModel)

        viewModel.fetchLyricsFromSource("LRCLIB")
        awaitLyrics(viewModel)
        assertEquals(prefs, settings.preferences.first())
    }

    @Test
    fun `picker options are the enabled sources in the user order only`() = runVmTest {
        val prefs = UserPreferences(
            lyricsSourceOrder = "KuGou,LRCLIB",
            lyricsDisabledSources = setOf("NetEase", "QQ Music")
        )
        val viewModel = viewModel(
            listOf(LabelledSource("LRCLIB") { emptyList() }),
            prefs
        )
        val options = async { viewModel.lyricsSourceOptions.first { it.isNotEmpty() } }
        // vc215: the appended vc215 labels are enabled picker entries
        // too (parseOrder appends known labels missing from the saved
        // order); NetEase and QQ Music stay out — they are disabled.
        assertEquals(
            listOf(
                // vc271 synced-first default order appends
                // word sources before plain-only Lyrics.ovh.
                "KuGou", "LRCLIB", "Unison", "Limusic",
                "LyricsPlus", "Lrc.Red", "YouTube", "Lyrics.ovh"
            ),
            options.await()
        )
    }

    @Test
    fun `manual pick of a disabled source is refused and the automatic result stands`() =
        runVmTest {
            val prefs = UserPreferences(lyricsDisabledSources = setOf("NetEase"))
            val lrcLib = LabelledSource("LRCLIB") { listOf(yellowCandidate) }
            val netEase = LabelledSource("NetEase") { listOf(yellowCandidate) }
            val viewModel = viewModel(listOf(lrcLib, netEase), prefs)
            viewModel.loadLyricsForPath(
                "manual-3", garbageAudio("Coldplay - Yellow.mp3").absolutePath
            )
            val automatic = awaitLyrics(viewModel) as LyricsState.Found
            assertEquals("Lyrics from LRCLIB", automatic.sourceLabel)

            viewModel.fetchLyricsFromSource("NetEase")
            val settled = awaitLyrics(viewModel) as LyricsState.Found
            assertEquals("Lyrics from LRCLIB", settled.sourceLabel)
            assertEquals("a disabled source is never fetched, even manually", 0, netEase.calls.get())
        }

    /** ID3v2.3 tag carrying TIT2/TPE1 text frames and no lyrics frame. */
    private fun id3v23TaggedIdentity(title: String, artist: String): ByteArray {
        fun frame(id: String, text: String): ByteArray {
            val payload = byteArrayOf(3) + text.encodeToByteArray()
            return id.encodeToByteArray() + be32(payload.size) + byteArrayOf(0, 0) + payload
        }
        val frames = frame("TIT2", title) + frame("TPE1", artist)
        return "ID3".encodeToByteArray() + byteArrayOf(3, 0, 0) +
            syncsafe(frames.size) + frames + ByteArray(64)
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
