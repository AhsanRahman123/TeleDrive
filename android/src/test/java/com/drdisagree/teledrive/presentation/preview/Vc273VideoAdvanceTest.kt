package com.drdisagree.teledrive.presentation.preview

import com.drdisagree.teledrive.core.media.LyricsContent
import com.drdisagree.teledrive.core.media.LyricsJunkFilter
import com.drdisagree.teledrive.domain.model.FileCategory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc273 never-repeat rows for vc272 points 14 + 18b/d.
 *
 * Point 14: island video next/prev were dead pressable buttons —
 * the advance identity was audio-only, so every video request
 * returned IGNORED and Previous fell back to restart (seek looping
 * to 0:00). These tests pin video manual advance acceptance,
 * same-kind swap rules, no-next truth, and the stale-pill guard.
 */
class Vc273VideoAdvanceTest {

    private fun controller(): BackgroundPlaybackController =
        BackgroundPlaybackController(
            scope = CoroutineScope(Dispatchers.Unconfined)
        )

    private fun parkedVideo(
        fileId: String,
        player: Any = Any()
    ): BackgroundPlaybackController.ParkedPlayback =
        BackgroundPlaybackController.ParkedPlayback(
            fileId = fileId,
            title = fileId,
            isAudio = false,
            player = player,
            isPlaying = { true },
            play = {},
            pause = {},
            release = {},
            currentPositionMs = { 3_000L },
            durationMs = { 14_000L }
        )

    private fun handler(
        directions: MutableList<AdvanceDirection>,
        hasNext: Boolean = true
    ): QueueAdvanceHandler = QueueAdvanceHandler(
        queueFileIds = setOf("vid1", "vid2", "vid3"),
        currentFileId = { "vid1" },
        advance = { direction ->
            directions += direction
            AdvanceOutcome.ADVANCED
        },
        hasNext = { hasNext },
        hasPrevious = { true }
    )

    @Test
    fun `island video next and previous are accepted, never dead`() {
        val controller = controller()
        val directions = mutableListOf<AdvanceDirection>()
        controller.park(parkedVideo("vid1"), startService = false)
        controller.registerAdvanceHandler(handler(directions))
        assertTrue(controller.canAdvanceNext())
        assertTrue(controller.canAdvancePrevious())
        assertEquals(
            AdvanceRequestResult.ACCEPTED, controller.requestNext()
        )
        assertEquals(
            AdvanceRequestResult.ACCEPTED, controller.requestPrevious()
        )
        assertEquals(
            listOf(AdvanceDirection.NEXT, AdvanceDirection.PREVIOUS),
            directions
        )
    }

    @Test
    fun `video finished stays audio-only locked behaviour`() {
        val controller = controller()
        val directions = mutableListOf<AdvanceDirection>()
        controller.park(parkedVideo("vid1"), startService = false)
        controller.registerAdvanceHandler(handler(directions))
        assertEquals(
            AdvanceRequestResult.IGNORED,
            controller.requestAdvance(AdvanceDirection.FINISHED)
        )
        assertTrue(directions.isEmpty())
    }

    @Test
    fun `no next at queue end reads false for the greyed button`() {
        val controller = controller()
        controller.park(parkedVideo("vid3"), startService = false)
        controller.registerAdvanceHandler(
            handler(mutableListOf(), hasNext = false)
        )
        assertFalse(controller.canAdvanceNext())
    }

    @Test
    fun `same-kind swaps only, cross-kind keeps pager path`() {
        val video = PreviewContent.StreamedMedia("r1", isAudio = false)
        val audio = PreviewContent.StreamedMedia("r2", isAudio = true)
        assertTrue(advanceSwapAllowed(FileCategory.VIDEO, video))
        assertTrue(advanceSwapAllowed(FileCategory.AUDIO, audio))
        assertFalse(advanceSwapAllowed(FileCategory.VIDEO, audio))
        assertFalse(advanceSwapAllowed(FileCategory.AUDIO, video))
        assertFalse(
            advanceSwapAllowed(
                FileCategory.VIDEO, PreviewContent.Pdf("/tmp/x.pdf")
            )
        )
    }

    @Test
    fun `pending pager sync hides the island pill over lyrics`() {
        val controller = controller()
        val player = Any()
        val parked = parkedVideo("vid1", player)
        controller.park(parked, startService = false)
        assertTrue(controller.miniPlayerVisible(toggleOn = true))
        // vc278 split: pending hides only with a full player on
        // screen; island-origin advance stays visible (Notes 7/54,
        // pinned in Vc278VideoTest).
        controller.noteFullPlayerClaimed("vid1")
        controller.noteAdvanceTransferred(
            player = player,
            fileId = "vid2",
            title = "vid2",
            pagerIndex = 1,
            parkedPlayback = parkedVideo("vid2", player),
            backgroundToggleOn = false
        )
        // vc278 Note 84: no full player on screen, nothing
        // consumes the pending target, so the island must
        // stay on the new track (old assertFalse was the
        // vanishing-island bug). While a full player claims
        // the page, the stale pill stays hidden.
        assertTrue(controller.miniPlayerVisible(toggleOn = true))
        controller.noteFullPlayerClaimed("vid2")
        assertFalse(controller.miniPlayerVisible(toggleOn = true))
        controller.noteFullPlayerGone("vid2")
        controller.consumePendingPagerTarget()
        controller.noteFullPlayerGone("vid1")
        assertTrue(controller.miniPlayerVisible(toggleOn = true))
    }

    // ---- point 18b: junk auto-caption lyrics ----

    @Test
    fun `inline music tags are stripped and caption prose demoted`() {
        val papaoutaiShape = LyricsContent.fromText(
            "[00:01.00]Tell me where is your [music] dad?\n" +
                "[00:04.00]isn't it? Where is your [music] dad?\n" +
                "[00:07.00]Tell me where is your [music] dad?\n" +
                "[00:10.00]Without even having to [music] talk to him\n" +
                "[00:13.00]He knows what's wrong [music]\n" +
                "[00:16.00]Ah sacre papa [music]"
        )!!
        val assessment = LyricsJunkFilter.assess(papaoutaiShape)
        assertTrue(
            "caption-dominated must demote: $assessment",
            assessment.fillerDominated
        )
        val cleaned = assessment.cleanedContent!!
        assertTrue(cleaned.lines.none { it.text.contains("[music]") })
        assertEquals(
            "Tell me where is your dad?", cleaned.lines.first().text
        )
    }

    @Test
    fun `real lyrics with a section tag are never junk`() {
        val real = LyricsContent.fromText(
            "[00:01.00][Chorus] Wake me up inside\n" +
                "[00:04.00]Wake me up inside\n" +
                "[00:07.00]Call my name and save me from the dark\n" +
                "[00:10.00]Bid my blood to run"
        )!!
        val assessment = LyricsJunkFilter.assess(real)
        assertFalse(assessment.fillerDominated)
        assertEquals(4, assessment.cleanedContent!!.lines.size)
        assertTrue(
            assessment.cleanedContent!!.lines.first().text
                .contains("[Chorus]")
        )
    }

    @Test
    fun `one stray caption tag cleans without demoting the song`() {
        val mostlyReal = LyricsContent.fromText(
            (1..12).joinToString("\n") { index ->
                val tag = if (index == 6) " [music]" else ""
                "[00:${index.toString().padStart(2, '0')}.00]Real line $index$tag"
            }
        )!!
        val assessment = LyricsJunkFilter.assess(mostlyReal)
        assertFalse(assessment.fillerDominated)
        assertTrue(
            assessment.cleanedContent!!.lines.none {
                it.text.contains("[music]")
            }
        )
    }

    @Test
    fun `lyrics base size is one shared value across styles`() {
        assertEquals(22f, lyricsFontSizeSp(1.0f), 0.001f)
        assertEquals(22f * 1.3f, lyricsFontSizeSp(1.3f), 0.001f)
        assertEquals(30f, lyricsLineHeightSp(1.0f), 0.001f)
    }
}
