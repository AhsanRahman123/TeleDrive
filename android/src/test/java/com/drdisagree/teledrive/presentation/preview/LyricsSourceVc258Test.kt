package com.drdisagree.teledrive.presentation.preview

import com.drdisagree.teledrive.core.media.InMemoryLyricsChoiceStore
import com.drdisagree.teledrive.core.media.InMemoryOnlineLyricsCache
import com.drdisagree.teledrive.core.media.LyricsContent
import com.drdisagree.teledrive.core.media.LyricsQuery
import com.drdisagree.teledrive.core.media.OnlineLyricsCandidate
import com.drdisagree.teledrive.core.media.OnlineLyricsLookup
import com.drdisagree.teledrive.core.media.OnlineLyricsSource
import com.drdisagree.teledrive.domain.model.FileCategory
import com.drdisagree.teledrive.presentation.components.scrollbarScrollOffsetForThumb
import com.drdisagree.teledrive.presentation.components.scrollbarThumbGeometry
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
 * vc258: the SHEESH-shaped failure driven through the real
 * [PreviewViewModel] — junk embedded lyrics must fall through to
 * online, the source entry must exist in every state, wrong-lyrics
 * rejection must refetch excluding the rejected fingerprint, undo
 * must restore, and a remembered pick must survive a fresh ViewModel.
 * Plus the draggable-scrollbar thumb math (10 and 10,000 items).
 */
class LyricsSourceVc258Test {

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

    private val cleanCandidate = OnlineLyricsCandidate(
        trackName = "SHEESH",
        artistName = "BABYMONSTER",
        durationSeconds = 170.0,
        plainLyrics = (1..16).joinToString("\n") { "Real SHEESH line $it" },
        syncedLyrics = null
    )

    private val sheeshJunk = buildString {
        appendLine("This is AI generated content")
        repeat(12) { appendLine("[음악]") }
        append("One real line")
    }

    private fun viewModel(
        source: OnlineLyricsSource,
        choiceStore: InMemoryLyricsChoiceStore = InMemoryLyricsChoiceStore()
    ): PreviewViewModel =
        buildPreviewViewModel(
            file = previewDriveFile(
                id = "sheesh-file",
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
            lyricsChoiceStore = choiceStore
        )

    private suspend fun awaitSettled(viewModel: PreviewViewModel): LyricsState {
        awaitPreviewCondition("lyrics settle") {
            viewModel.lyricsState.value !is LyricsState.Idle &&
                viewModel.lyricsState.value !is LyricsState.Loading
        }
        return viewModel.lyricsState.value
    }

    @Test
    fun sheeshJunkEmbeddedFallsThroughToOnlineAndFileStaysPickable() = runVmTest {
        val source = FakeSource { listOf(cleanCandidate) }
        val viewModel = viewModel(source)
        viewModel.loadLyricsFromText(
            "sheesh-1",
            sheeshJunk,
            LyricsQuery("SHEESH", "BABYMONSTER", 170)
        )
        val found = awaitSettled(viewModel) as LyricsState.Found
        assertEquals(LyricsOrigin.ONLINE, found.origin)
        assertEquals("Lyrics from LRCLIB", found.sourceLabel)
        assertFalse(found.content.plainText.contains("AI generated"))
        assertEquals(1, source.calls.get())
        // "From file" remains in the picker even though it lost.
        val picker = viewModel.lyricsPickerState.value
        assertTrue(picker.hasFileLyrics)
        assertFalse(picker.fileLyricsIsCurrent)
        assertEquals("Lyrics from LRCLIB", picker.originLabel)
    }

    @Test
    fun cleanEmbeddedWinsButPickerStillExistsWithFromFileLabel() = runVmTest {
        val source = FakeSource { listOf(cleanCandidate) }
        val viewModel = viewModel(source)
        viewModel.loadLyricsFromText(
            "sheesh-2",
            // vc271 synced-first: clean embedded SYNCED wins
            // instantly/offline; embedded plain defers to
            // online synced (covered by the junk/plain path).
            (1..16).joinToString("\n") {
                "[00:%02d.00]Embedded line %d".format(it * 3, it)
            },
            LyricsQuery("SHEESH", "BABYMONSTER", 170)
        )
        val found = awaitSettled(viewModel) as LyricsState.Found
        assertEquals(LyricsOrigin.EMBEDDED, found.origin)
        assertEquals("From file", found.sourceLabel)
        assertEquals(0, source.calls.get())
        val picker = viewModel.lyricsPickerState.value
        assertTrue(picker.hasFileLyrics)
        assertTrue(picker.fileLyricsIsCurrent)
        assertEquals("SHEESH", picker.queryTrack)
        // Manual source fetch works even while embedded is showing
        // (before vc258 this no-oped: the query was never retained).
        viewModel.fetchLyricsFromSource("LRCLIB")
        awaitPreviewCondition("manual fetch settles online") {
            (viewModel.lyricsState.value as? LyricsState.Found)
                ?.origin == LyricsOrigin.ONLINE
        }
        assertEquals(1, source.calls.get())
    }

    @Test
    fun wrongLyricsRejectRefetchesExcludingRejectedAndUndoRestores() = runVmTest {
        val wrong = cleanCandidate.copy(
            plainLyrics = (1..16).joinToString("\n") { "Wrong line $it" }
        )
        val source = FakeSource { listOf(wrong, cleanCandidate) }
        val viewModel = viewModel(source)
        viewModel.loadLyricsFromText(
            "sheesh-3",
            null,
            LyricsQuery("SHEESH", "BABYMONSTER", 170)
        )
        val first = awaitSettled(viewModel) as LyricsState.Found
        assertTrue(first.content.plainText.contains("Wrong line"))

        viewModel.rejectCurrentLyrics()
        awaitPreviewCondition("reject refetch settles on clean") {
            val state = viewModel.lyricsState.value as? LyricsState.Found
            state != null && state.content.plainText.contains("Real SHEESH line")
        }
        assertTrue(viewModel.lyricsPickerState.value.canUndo)

        viewModel.undoLyricsChoice()
        awaitPreviewCondition("undo restores previous") {
            val state = viewModel.lyricsState.value as? LyricsState.Found
            state != null && state.content.plainText.contains("Wrong line")
        }
    }

    @Test
    fun rememberedPickSurvivesFreshViewModel() = runVmTest {
        val store = InMemoryLyricsChoiceStore()
        val source = FakeSource { listOf(cleanCandidate) }
        val first = viewModel(source, store)
        first.loadLyricsFromText(
            "sheesh-4",
            // vc271 synced-first: clean embedded SYNCED wins
            // instantly/offline; embedded plain defers to
            // online synced (covered by the junk/plain path).
            (1..16).joinToString("\n") {
                "[00:%02d.00]Embedded line %d".format(it * 3, it)
            },
            LyricsQuery("SHEESH", "BABYMONSTER", 170)
        )
        awaitSettled(first)
        first.fetchLyricsFromSource("LRCLIB")
        awaitPreviewCondition("manual pick settles") {
            (first.lyricsState.value as? LyricsState.Found)
                ?.origin == LyricsOrigin.ONLINE
        }

        // Reopen: a brand-new ViewModel with the same choice store
        // must serve the remembered pick, not the embedded text.
        val second = viewModel(source, store)
        second.loadLyricsFromText(
            "sheesh-4",
            // vc271 synced-first: clean embedded SYNCED wins
            // instantly/offline; embedded plain defers to
            // online synced (covered by the junk/plain path).
            (1..16).joinToString("\n") {
                "[00:%02d.00]Embedded line %d".format(it * 3, it)
            },
            LyricsQuery("SHEESH", "BABYMONSTER", 170)
        )
        val found = awaitSettled(second) as LyricsState.Found
        assertEquals(LyricsOrigin.ONLINE, found.origin)
        assertTrue(found.content.plainText.contains("Real SHEESH line"))
    }

    @Test
    fun noCandidatesStillLeavesManualSearchIdentity() = runVmTest {
        val source = FakeSource { emptyList() }
        val viewModel = viewModel(source)
        viewModel.loadLyricsFromText(
            "sheesh-5",
            null,
            LyricsQuery("SHEESH", "BABYMONSTER", 170)
        )
        assertEquals(LyricsState.None, awaitSettled(viewModel))
        viewModel.searchLyricsCandidates(null, "SHEESH", "BABYMONSTER")
        awaitPreviewCondition("candidate search settles empty") {
            val picker = viewModel.lyricsPickerState.value
            !picker.candidatesLoading && picker.candidatesSourceLabel != null
        }
        val picker = viewModel.lyricsPickerState.value
        assertTrue(picker.candidates.isEmpty())
        // Manual search fields stay prefilled/editable after a miss.
        assertEquals("SHEESH", picker.queryTrack)
        assertEquals("BABYMONSTER", picker.queryArtist)
    }

    @Test
    fun candidatePickAppliesImmediately() = runVmTest {
        val source = FakeSource { listOf(cleanCandidate) }
        val viewModel = viewModel(source)
        viewModel.loadLyricsFromText(
            "sheesh-6",
            // vc271 synced-first: clean embedded SYNCED wins
            // instantly/offline; embedded plain defers to
            // online synced (covered by the junk/plain path).
            (1..16).joinToString("\n") {
                "[00:%02d.00]Embedded line %d".format(it * 3, it)
            },
            LyricsQuery("SHEESH", "BABYMONSTER", 170)
        )
        awaitSettled(viewModel)
        viewModel.searchLyricsCandidates("LRCLIB", "SHEESH", "BABYMONSTER")
        awaitPreviewCondition("candidates listed") {
            viewModel.lyricsPickerState.value.candidates.isNotEmpty()
        }
        val option = viewModel.lyricsPickerState.value.candidates.first()
        viewModel.pickLyricsCandidate(option)
        awaitPreviewCondition("pick applies") {
            val state = viewModel.lyricsState.value as? LyricsState.Found
            state != null && state.content.plainText.contains("Real SHEESH line")
        }
    }

    // ---- missing-option matrix ----

    @Test
    fun sourceEntryLabelledInEveryState() {
        // Exact origin label per state — the entry row renders this
        // label at every site (Stock LyricsSheetContent, AltLyricsBody
        // for Classic/Expressive/Immersive/Arc, Local route); there is
        // no state whose label is blank or misleading.
        val content = LyricsContent.fromText("One line")!!
        val expected: List<Pair<LyricsState?, String>> = listOf(
            null to "None yet",
            LyricsState.Idle to "None yet",
            LyricsState.Loading to "Loading…",
            LyricsState.None to "None yet",
            LyricsState.Unavailable to "None yet",
            LyricsState.NotFoundOnSource("LRCLIB") to "None yet",
            LyricsState.NotFoundOnSource("LRCLIB", failed = true) to "None yet",
            LyricsState.Found(content, LyricsOrigin.EMBEDDED, "From file") to "From file",
            LyricsState.Found(content, LyricsOrigin.EMBEDDED, null) to "From file",
            LyricsState.Found(content, LyricsOrigin.ONLINE, "Lyrics from LRCLIB") to
                "Lyrics from LRCLIB",
            LyricsState.Found(content, LyricsOrigin.ONLINE, null) to "Lyrics from online"
        )
        for ((state, label) in expected) {
            assertEquals("label for $state", label, lyricsSourceEntryLabel(state))
        }
    }

    /**
     * Guardian planted test: junk embedded + online wins + Wrong
     * lyrics must refetch the NEXT online candidate, never resurrect
     * the junk as "From file" (re-settle used to pass the cleaned
     * one-real-line content, losing the filler verdict).
     */
    @Test
    fun junkEmbeddedRejectGoesToNextOnlineNotBackToJunk() = runVmTest {
        val wrong = cleanCandidate.copy(
            plainLyrics = (1..16).joinToString("\n") { "Wrong line $it" }
        )
        val source = FakeSource { listOf(wrong, cleanCandidate) }
        val viewModel = viewModel(source)
        viewModel.loadLyricsFromText(
            "sheesh-guardian-1",
            sheeshJunk,
            LyricsQuery("SHEESH", "BABYMONSTER", 170)
        )
        val first = awaitSettled(viewModel) as LyricsState.Found
        assertEquals(LyricsOrigin.ONLINE, first.origin)
        assertTrue(first.content.plainText.contains("Wrong line"))

        viewModel.rejectCurrentLyrics()
        awaitPreviewCondition("reject settles on next online candidate") {
            val state = viewModel.lyricsState.value as? LyricsState.Found
            state != null && state.origin == LyricsOrigin.ONLINE &&
                state.content.plainText.contains("Real SHEESH line")
        }
        val settled = viewModel.lyricsState.value as LyricsState.Found
        assertFalse(settled.content.plainText.contains("AI generated"))
        assertFalse(settled.content.plainText.contains("One real line"))

        // Undo restores the rejected online candidate, not the junk.
        viewModel.undoLyricsChoice()
        awaitPreviewCondition("undo restores rejected online") {
            val state = viewModel.lyricsState.value as? LyricsState.Found
            state != null && state.origin == LyricsOrigin.ONLINE &&
                state.content.plainText.contains("Wrong line")
        }
    }

    /** Guardian planted test: same resurrection via Search again. */
    @Test
    fun junkEmbeddedSearchAgainGoesToNextOnlineNotBackToJunk() = runVmTest {
        val wrong = cleanCandidate.copy(
            plainLyrics = (1..16).joinToString("\n") { "Wrong line $it" }
        )
        val source = FakeSource { listOf(wrong, cleanCandidate) }
        val viewModel = viewModel(source)
        viewModel.loadLyricsFromText(
            "sheesh-guardian-2",
            sheeshJunk,
            LyricsQuery("SHEESH", "BABYMONSTER", 170)
        )
        val first = awaitSettled(viewModel) as LyricsState.Found
        assertTrue(first.content.plainText.contains("Wrong line"))

        viewModel.searchAgainLyrics()
        awaitPreviewCondition("search again settles on next online") {
            val state = viewModel.lyricsState.value as? LyricsState.Found
            state != null && state.origin == LyricsOrigin.ONLINE &&
                state.content.plainText.contains("Real SHEESH line")
        }
        val settled = viewModel.lyricsState.value as LyricsState.Found
        assertFalse(settled.content.plainText.contains("One real line"))
    }

    // ---- scrollbar thumb math ----

    @Test
    fun scrollbarThumbMathTenItems() {
        // 10 items x 100px, viewport 500px: thumb half the track.
        val top = scrollbarThumbGeometry(1000, 500, 0)
        assertTrue(top.visible)
        assertEquals(0.5f, top.sizeFraction, 0.001f)
        assertEquals(0f, top.offsetFraction, 0.001f)
        val bottom = scrollbarThumbGeometry(1000, 500, 500)
        assertEquals(0.5f, bottom.offsetFraction, 0.001f)
        val middle = scrollbarThumbGeometry(1000, 500, 250)
        assertEquals(0.25f, middle.offsetFraction, 0.001f)
        // Drag inverse: thumb at bottom = max scroll offset.
        assertEquals(
            500f,
            scrollbarScrollOffsetForThumb(bottom.offsetFraction, bottom.sizeFraction, 1000, 500),
            0.5f
        )
        assertEquals(
            250f,
            scrollbarScrollOffsetForThumb(middle.offsetFraction, middle.sizeFraction, 1000, 500),
            0.5f
        )
    }

    @Test
    fun scrollbarThumbMathTenThousandItems() {
        // 10,000 items x 100px, viewport 500px: minimum thumb, still
        // proportional travel, drag to bottom reaches the true end.
        val top = scrollbarThumbGeometry(1_000_000, 500, 0)
        assertTrue(top.visible)
        assertEquals(0.08f, top.sizeFraction, 0.001f)
        val bottom = scrollbarThumbGeometry(1_000_000, 500, 999_500)
        assertEquals(0.92f, bottom.offsetFraction, 0.001f)
        assertEquals(
            999_500f,
            scrollbarScrollOffsetForThumb(
                bottom.offsetFraction, bottom.sizeFraction, 1_000_000, 500
            ),
            1f
        )
        val middle = scrollbarThumbGeometry(1_000_000, 500, 499_750)
        assertEquals(
            499_750f,
            scrollbarScrollOffsetForThumb(
                middle.offsetFraction, middle.sizeFraction, 1_000_000, 500
            ),
            1f
        )
    }

    @Test
    fun scrollbarHiddenForShortAndEmptyLists() {
        assertFalse(scrollbarThumbGeometry(400, 500, 0).visible)
        assertFalse(scrollbarThumbGeometry(500, 500, 0).visible)
        assertFalse(scrollbarThumbGeometry(0, 500, 0).visible)
        assertFalse(scrollbarThumbGeometry(1000, 0, 0).visible)
    }
}
