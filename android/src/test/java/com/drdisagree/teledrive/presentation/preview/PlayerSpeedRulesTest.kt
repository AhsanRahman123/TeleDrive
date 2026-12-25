package com.drdisagree.teledrive.presentation.preview

import com.drdisagree.teledrive.core.media.LyricLine
import com.drdisagree.teledrive.core.media.LyricWord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/**
 * vc265 speed-rules pass (ytm-rs mechanisms, clean-room own code):
 * frame-budget states, latency-corrected never-backwards lyric clock,
 * bounded caches + generation stale-drop, tiny blurred cover wash,
 * cached lyric layout. Written first: red on c10fcf92 (none of these
 * existed — 100 ms poll ran even paused, full-size cover was blurred
 * full-screen, the sweep rebuilt an AnnotatedString every poll).
 */
class PlayerSpeedRulesTest {

    // ---- (1) frame-budget states / poll gating ----

    @Test
    fun hiddenAndPausedDrawNothingAndPollNoPosition() {
        val hidden = playerFrameBudget(
            visible = false, playing = true, buffering = false,
            lyricWordFilling = true, miniBar = false
        )
        assertEquals(PlayerFrameBudget.HIDDEN, hidden)
        assertEquals(0, hidden.targetFps)
        assertNull(hidden.positionPollMs)

        val paused = playerFrameBudget(
            visible = true, playing = false, buffering = false,
            lyricWordFilling = true, miniBar = false
        )
        assertEquals(PlayerFrameBudget.PAUSED, paused)
        assertEquals(0, paused.targetFps)
        // No position poll while paused; a slow state check only, so a
        // resume from the notification is still noticed on the mini bar.
        assertNull(paused.positionPollMs)
        assertEquals(1_000L, paused.stateCheckMs)
    }

    @Test
    fun playingBudgetsCheapBrowsingMediumPlayerFullOnlyWhileWordFills() {
        assertEquals(
            PlayerFrameBudget.BUFFERING,
            playerFrameBudget(true, playing = false, buffering = true, lyricWordFilling = false, miniBar = false)
        )
        assertEquals(250L, PlayerFrameBudget.BUFFERING.positionPollMs)

        val mini = playerFrameBudget(true, playing = true, buffering = false, lyricWordFilling = true, miniBar = true)
        assertEquals(PlayerFrameBudget.BROWSING, mini)
        assertEquals(500L, mini.positionPollMs)

        val player = playerFrameBudget(true, playing = true, buffering = false, lyricWordFilling = false, miniBar = false)
        assertEquals(PlayerFrameBudget.PLAYER, player)
        assertEquals(100L, player.positionPollMs)

        val fill = playerFrameBudget(true, playing = true, buffering = false, lyricWordFilling = true, miniBar = false)
        assertEquals(PlayerFrameBudget.LYRIC_FILL, fill)
        assertEquals(60, fill.targetFps)
        // Truth still polled at 100 ms; frames between polls come from
        // the extrapolated clock, not from hammering the player.
        assertEquals(100L, fill.positionPollMs)
    }

    @Test
    fun sixtySecondRepaintCountsPerBudget() {
        fun pollsPerMinute(budget: PlayerFrameBudget): Long =
            budget.positionPollMs?.let { 60_000L / it } ?: 0L
        assertEquals(0L, pollsPerMinute(PlayerFrameBudget.HIDDEN))
        assertEquals(0L, pollsPerMinute(PlayerFrameBudget.PAUSED))
        assertEquals(240L, pollsPerMinute(PlayerFrameBudget.BUFFERING))
        assertEquals(120L, pollsPerMinute(PlayerFrameBudget.BROWSING))
        assertEquals(600L, pollsPerMinute(PlayerFrameBudget.PLAYER))
        println(
            "speed-evidence polls/min hidden=0 paused=0 buffering=240 " +
                "mini=120 player=600 lyricFillTruth=600 frames=3600(active line only)"
        )
    }

    // ---- (4) latency-corrected never-backwards clock ----

    @Test
    fun clockExtrapolatesBetweenPollsAndCaps() {
        val clock = LyricsPositionClock(presentationLeadMs = 0L)
        clock.onTruth(positionMs = 10_000L, nowMs = 1_000L, playing = true)
        assertEquals(10_000L, clock.displayMs(1_000L))
        assertEquals(10_050L, clock.displayMs(1_050L))
        assertEquals(10_100L, clock.displayMs(1_100L))
        // Extrapolation cap: a stalled truth feed freezes the sweep
        // instead of running ahead of the voice.
        assertEquals(10_000L + LYRICS_EXTRAPOLATION_CAP_MS, clock.displayMs(5_000L))
        assertEquals(10_000L + LYRICS_EXTRAPOLATION_CAP_MS, clock.displayMs(9_000L))
    }

    @Test
    fun clockNeverRunsBackwardsUnderPollJitter() {
        val clock = LyricsPositionClock(presentationLeadMs = 0L)
        clock.onTruth(10_000L, nowMs = 0L, playing = true)
        var last = clock.displayMs(0L)
        // Truth polls jitter behind the extrapolated display.
        val truths = listOf(10_070L, 10_150L, 10_190L, 10_260L, 10_330L, 10_430L)
        truths.forEachIndexed { i, truth ->
            val now = (i + 1) * 100L
            clock.onTruth(truth, nowMs = now, playing = true)
            repeat(6) { step ->
                val shown = clock.displayMs(now + step * 16L)
                assertTrue("backwards at $now+$step: $shown < $last", shown >= last)
                last = shown
            }
        }
    }

    @Test
    fun clockSnapsOnlyOnSeekOrPastThresholdAndOnPause() {
        val clock = LyricsPositionClock(presentationLeadMs = 0L)
        clock.onTruth(10_000L, nowMs = 0L, playing = true)
        assertEquals(10_100L, clock.displayMs(100L))
        // Small backwards truth (<= threshold): no snap, display holds.
        clock.onTruth(10_050L, nowMs = 100L, playing = true)
        assertTrue(clock.displayMs(100L) >= 10_100L)
        // Large jump past threshold: snap (seek / stall recovery).
        clock.onTruth(20_000L, nowMs = 200L, playing = true)
        assertEquals(20_000L, clock.displayMs(200L))
        // Explicit seek backwards, however small: snap.
        clock.onTruth(19_900L, nowMs = 300L, playing = true, seek = true)
        assertEquals(19_900L, clock.displayMs(300L))
        // Pause: display settles on the audible truth, not extrapolation.
        clock.onTruth(19_950L, nowMs = 400L, playing = true)
        clock.displayMs(500L)
        clock.onTruth(19_960L, nowMs = 500L, playing = false)
        assertEquals(19_960L, clock.displayMs(500L))
        assertEquals(19_960L, clock.displayMs(5_000L))
    }

    @Test
    fun clockAppliesNamedOutputLatencyAllowanceAndSpeed() {
        val clock = LyricsPositionClock(outputLatencyAllowanceMs = 40L, presentationLeadMs = 0L)
        clock.onTruth(10_000L, nowMs = 0L, playing = true, speed = 2f)
        assertEquals(9_960L, clock.displayMs(0L))
        assertEquals(9_960L + 100L, clock.displayMs(50L))
        // The shipped allowance is named; ExoPlayer's position already
        // tracks the rendered stream and no per-device latency is
        // measured yet, so it ships at zero rather than a guessed lag.
        assertEquals(0L, LYRICS_OUTPUT_LATENCY_ALLOWANCE_MS)
    }

    @Test
    fun fastVerseSweepErrorBoundedAgainstJitteredPolls() {
        // Rap-God-class fixture: a word every 90 ms, truth polled every
        // 100 ms with deterministic jitter, frames sampled every 16 ms.
        val words = (0 until 120).map { i ->
            LyricWord(startMs = i * 90L, endMs = (i + 1) * 90L, text = "word ")
        }
        val line = LyricLine(timeMs = 0L, text = words.joinToString("") { it.text }, words = words)
        val layout = buildLyricLineLayouts(listOf(line)).single()
        val jitter = longArrayOf(25, -20, 15, -30, 10, -5, 20, -25)
        val clock = LyricsPositionClock()
        var pollIndex = 0
        var heldPosition = 0L // baseline: poll value held between polls
        var maxClockError = 0L
        var maxHeldError = 0L
        var maxCharError = 0f
        var lastShown = 0L
        var t = 0L
        var nextPollMs = 0L
        while (t <= 10_000L) {
            if (t >= nextPollMs) {
                // Truth sample taken at the poll instant, delivered at
                // this frame: position = poll time + jitter.
                val truth = (nextPollMs + jitter[pollIndex % jitter.size])
                    .coerceAtLeast(0L)
                clock.onTruth(truth, nowMs = t, playing = true)
                heldPosition = truth
                pollIndex++
                nextPollMs += 100L
            }
            val shown = clock.displayMs(t)
            assertTrue("clock backwards at $t", shown >= lastShown)
            lastShown = shown
            if (t >= 500L) { // settled
                maxClockError = maxOf(maxClockError, abs(shown - (t + LYRICS_PRESENTATION_LEAD_MS)))
                maxHeldError = maxOf(maxHeldError, abs(heldPosition - t))
                val charShown = lyricSweepCharPosition(layout, shown)
                val charTrue = lyricSweepCharPosition(layout, t + LYRICS_PRESENTATION_LEAD_MS)
                maxCharError = maxOf(maxCharError, abs(charShown - charTrue))
            }
            t += 16L
        }
        println(
            "speed-evidence fast-verse word=90ms poll=100ms jitter=+-30ms " +
                "clockMaxErrorMs=$maxClockError heldPollMaxErrorMs=$maxHeldError " +
                "sweepMaxCharError=$maxCharError"
        )
        assertTrue("clock error $maxClockError", maxClockError <= 45L)
        assertTrue(
            "clock $maxClockError vs held $maxHeldError",
            maxClockError * 2 <= maxHeldError
        )
        assertTrue("char error $maxCharError", maxCharError <= 2.6f)
    }

    // ---- (5) hard cache budgets + generation stale-drop ----

    @Test
    fun boundedCacheEvictsLruByEntriesAndBytesAndRejectsOversize() {
        val cache = BoundedCache<String, Long>(maxEntries = 3, maxBytes = 100L) { it }
        cache.put("a", 10L); cache.put("b", 10L); cache.put("c", 10L)
        cache.get("a") // a is now most-recently used
        cache.put("d", 10L)
        assertEquals(listOf("c", "a", "d"), cache.keysSnapshot())
        assertEquals(1L, cache.evictions)
        // Byte budget evicts even under the entry cap.
        cache.put("e", 95L)
        assertTrue(cache.currentBytes <= 100L)
        assertEquals(listOf("e"), cache.keysSnapshot())
        // A single oversize value is never stored.
        assertFalse(cache.put("huge", 101L))
        assertNull(cache.get("huge"))
        // Replacing a key re-accounts its bytes.
        cache.put("e", 40L)
        assertEquals(40L, cache.currentBytes)
        assertEquals(1, cache.size)
    }

    @Test
    fun generationGateDropsStaleWork() {
        val gate = GenerationGate()
        val songA = gate.next()
        assertTrue(gate.isCurrent(songA))
        val songB = gate.next() // song change
        assertFalse(gate.isCurrent(songA)) // stale decode/lyrics die
        assertTrue(gate.isCurrent(songB))
        gate.invalidate()
        assertFalse(gate.isCurrent(songB))
    }

    // ---- (2) tiny blurred cover wash / bounded decode ----

    @Test
    fun coverWashInputIsTinyAndNeverUpscaled() {
        assertEquals(64 to 43, coverWashSize(3000, 2000))
        assertEquals(43 to 64, coverWashSize(2000, 3000))
        assertEquals(50 to 50, coverWashSize(50, 50))
        assertEquals(64 to 1, coverWashSize(4000, 10))
        val (w, h) = coverWashSize(3000, 3000)
        assertTrue(w * h * 4 <= 64 * 64 * 4)
        println("speed-evidence washInput=${w}x$h bytes=${w * h * 4} (was full cover, full-screen blur)")
    }

    @Test
    fun artworkDecodeSampleSizeBoundsTheCover() {
        assertEquals(1, artworkDecodeSampleSize(800, 800))
        assertEquals(2, artworkDecodeSampleSize(2048, 2048))
        assertEquals(4, artworkDecodeSampleSize(3000, 2000))
        assertEquals(1, artworkDecodeSampleSize(0, 0))
    }

    @Test
    fun boxBlurKeepsUniformColourAndSpreadsImpulse() {
        val uniform = IntArray(64 * 64) { 0xFF336699.toInt() }
        val blurredUniform = boxBlurArgb(uniform, 64, 64, radius = 6, passes = 2)
        assertTrue(blurredUniform.all { it == 0xFF336699.toInt() })

        val impulse = IntArray(15 * 15) { 0xFF000000.toInt() }
        impulse[7 * 15 + 7] = 0xFFFFFFFF.toInt()
        val blurred = boxBlurArgb(impulse, 15, 15, radius = 3, passes = 1)
        val centre = blurred[7 * 15 + 7] and 0xFF
        val neighbour = blurred[7 * 15 + 8] and 0xFF
        val far = blurred[0] and 0xFF
        assertTrue(centre in 1..254)
        assertTrue(neighbour > 0)
        assertEquals(0, far)
    }

    // ---- (3) cached lyric layout ----

    private fun sampleLines(): List<LyricLine> = listOf(
        LyricLine(
            timeMs = 0L, text = "hello brave world",
            words = listOf(
                LyricWord(0L, 300L, "hello "),
                LyricWord(300L, 600L, "brave "),
                LyricWord(600L, 900L, "world")
            )
        ),
        LyricLine(timeMs = 1000L, text = "second line", words = null)
    )

    @Test
    fun lyricLayoutCharRangesAndSweepPosition() {
        val layout = buildLyricLineLayouts(sampleLines()).first()
        assertEquals(listOf(0 to 6, 6 to 12, 12 to 17), layout.words.map { it.charStart to it.charEnd })
        assertEquals(0f, lyricSweepCharPosition(layout, -50L), 0.001f)
        assertEquals(3f, lyricSweepCharPosition(layout, 150L), 0.001f)
        assertEquals(6f, lyricSweepCharPosition(layout, 300L), 0.001f)
        assertEquals(14.5f, lyricSweepCharPosition(layout, 750L), 0.001f)
        assertEquals(17f, lyricSweepCharPosition(layout, 5_000L), 0.001f)
    }

    @Test
    fun lyricLayoutCacheHitsPerSongWidthScaleAndEvicts() {
        val cache = LyricLayoutCache(maxEntries = 2, maxBytes = 1_000_000L)
        val lines = sampleLines()
        val key = LyricLayoutKey(lyricSongKey(lines), widthPx = 720, textScaleBucket = lyricTextScaleBucket(1.0f))
        val (first, firstHit) = cache.getOrBuild(key, lines)
        val (second, secondHit) = cache.getOrBuild(key, lines)
        assertFalse(firstHit)
        assertTrue(secondHit)
        assertTrue(first === second)
        assertEquals(1L, cache.builds)
        // Width or text-size change is a different layout, rebuilt once.
        cache.getOrBuild(key.copy(widthPx = 1080), lines)
        cache.getOrBuild(key.copy(textScaleBucket = lyricTextScaleBucket(1.15f)), lines)
        assertEquals(3L, cache.builds)
        assertEquals(2, cache.size) // hard entry budget
        assertTrue(cache.currentBytes <= 1_000_000L)
        println("speed-evidence lyricLayout builds=${cache.builds} hits=${cache.hits} size=${cache.size}")
    }

    @Test
    fun wordFillingDetectionAndNextWordStart() {
        val lines = sampleLines()
        assertTrue(lyricWordFillingAt(lines, 150L))
        assertTrue(lyricWordFillingAt(lines, 750L))
        assertFalse(lyricWordFillingAt(lines, 950L)) // gap after the line
        assertFalse(lyricWordFillingAt(lines, 1_500L)) // line-synced only
        assertEquals(300L, nextLyricWordStartMs(lines, 150L))
        assertEquals(600L, nextLyricWordStartMs(lines, 300L))
        assertNull(nextLyricWordStartMs(lines, 950L))
    }

    @Test
    fun clockCompensatesPresentationLeadCappedAndScaledBySpeed() {
        // Metrolist piece: the sweep is rendered one frame ahead so it
        // lands on screen when the voice is heard; lead scales with
        // playback speed and is hard-capped.
        val clock = LyricsPositionClock(
            outputLatencyAllowanceMs = 0L,
            presentationLeadMs = 17L
        )
        clock.onTruth(10_000L, nowMs = 0L, playing = true)
        assertEquals(10_017L, clock.displayMs(0L))
        assertEquals(10_117L, clock.displayMs(100L))
        // Paused: no lead, the sweep settles on the truth.
        clock.onTruth(10_100L, nowMs = 100L, playing = false)
        assertEquals(10_100L, clock.displayMs(100L))
        // Speed scales the lead, cap wins at extreme speed/lead.
        val fast = LyricsPositionClock(presentationLeadMs = 100L)
        fast.onTruth(10_000L, nowMs = 0L, playing = true, speed = 2f)
        assertEquals(
            10_000L + LYRICS_PRESENTATION_LEAD_CAP_MS,
            fast.displayMs(0L)
        )
        assertEquals(17L, LYRICS_PRESENTATION_LEAD_MS)
        assertEquals(120L, LYRICS_PRESENTATION_LEAD_CAP_MS)
    }
}
