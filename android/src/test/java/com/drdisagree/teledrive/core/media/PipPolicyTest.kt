package com.drdisagree.teledrive.core.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc202 W7 (note 12): the PiP window could not be kept bigger — it grew
 * for a moment, then snapped back to the small default size. AOSP
 * computes PiP bounds (default AND maximum) from the aspect ratio the
 * app currently publishes, and a params update carrying a changed
 * aspect ratio recomputes the bounds toward the default size. The
 * defence is param discipline: publish only on a GENUINE ratio change.
 * These tests pin that pure logic (Int pairs, no android.util.Rational,
 * so they run on the plain JVM).
 *
 * vc203 Notes 10-11 PLANTED FAILURES: dropping the rotation swap in
 * PipAspectRatio.displayedSize reddens the 90/270 tests; returning
 * the clamped ratio from expandedRatio (the vc202 call) reddens the
 * in-range-null tests; building the seek selection as prev + rewind
 * + play/pause + fast-forward + next (5 actions) reddens the cap
 * test; hard-coding 10 in PipSeek reddens the 5 and custom-45 pins.
 */
class PipPolicyTest {

    // --- aspect-ratio clamping: the system rejects anything outside
    // 1:2.39 .. 2.39:1, so out-of-range ratios clamp to the bound. ---

    @Test
    fun `in-range ratio passes through unchanged`() {
        assertEquals(1920 to 1080, PipAspectRatio.clamped(1920, 1080))
        assertEquals(1080 to 1920, PipAspectRatio.clamped(1080, 1920))
        assertEquals(1000 to 1000, PipAspectRatio.clamped(1000, 1000))
    }

    @Test
    fun `too-wide ratio clamps to 239 to 100`() {
        assertEquals(239 to 100, PipAspectRatio.clamped(3000, 1080))
        assertEquals(239 to 100, PipAspectRatio.clamped(3840, 1000))
        // 2560x1080 is 2.370:1 — wide, but inside the 2.39 bound.
        assertEquals(2560 to 1080, PipAspectRatio.clamped(2560, 1080))
    }

    @Test
    fun `too-tall ratio clamps to 100 to 239`() {
        assertEquals(100 to 239, PipAspectRatio.clamped(1080, 3000))
        assertEquals(100 to 239, PipAspectRatio.clamped(1000, 3840))
        // 1080x2560 is 0.4219:1 — tall, but inside the 1:2.39 bound.
        assertEquals(1080 to 2560, PipAspectRatio.clamped(1080, 2560))
    }

    @Test
    fun `ratios exactly at the bounds pass through`() {
        assertEquals(239 to 100, PipAspectRatio.clamped(239, 100))
        assertEquals(100 to 239, PipAspectRatio.clamped(100, 239))
    }

    @Test
    fun `non-positive dimensions have no PiP ratio`() {
        assertNull(PipAspectRatio.clamped(0, 1080))
        assertNull(PipAspectRatio.clamped(1920, 0))
        assertNull(PipAspectRatio.clamped(-1, 1080))
    }

    // --- ratio equality is by value, not by the raw numbers: a stream
    // re-reporting the same picture at a different coded size must NOT
    // count as a change (that is what used to reset the window). ---

    @Test
    fun `same ratio at different coded sizes is the same ratio`() {
        assertTrue(PipAspectRatio.sameRatio(1920 to 1080, 1280 to 720))
        assertTrue(PipAspectRatio.sameRatio(640 to 480, 1024 to 768))
        assertFalse(PipAspectRatio.sameRatio(1920 to 1080, 1440 to 1080))
    }

    // --- publish discipline: only a genuine change may push new
    // PictureInPictureParams to the system while PiP is up. ---

    @Test
    fun `publish only on a genuine ratio change`() {
        assertFalse(PipPolicy.shouldPublish(null, null))
        assertTrue(PipPolicy.shouldPublish(null, 1920 to 1080))
        assertTrue(PipPolicy.shouldPublish(1920 to 1080, null))
        assertFalse(PipPolicy.shouldPublish(1920 to 1080, 1920 to 1080))
        // Same picture, re-reported at a different coded size: no publish.
        assertFalse(PipPolicy.shouldPublish(1920 to 1080, 1280 to 720))
        // A real change of picture shape: publish.
        assertTrue(PipPolicy.shouldPublish(1920 to 1080, 1080 to 1920))
        assertTrue(PipPolicy.shouldPublish(1920 to 1080, 1440 to 1080))
    }

    // --- vc203 Note 10: the DISPLAYED size — rotation metadata swaps
    // the axes, so a portrait picture publishes a portrait ratio. ---

    @Test
    fun `displayed size applies pixel aspect without rotation`() {
        assertEquals(1920 to 1080, PipAspectRatio.displayedSize(1920, 1080, 1f, 0))
        assertEquals(1080 to 1920, PipAspectRatio.displayedSize(1080, 1920, 1f, 0))
        // Anamorphic: coded width stretches by the pixel aspect.
        assertEquals(1920 to 1080, PipAspectRatio.displayedSize(1440, 1080, 4f / 3f, 0))
        // 180 degrees is a flip, not an axis swap.
        assertEquals(1920 to 1080, PipAspectRatio.displayedSize(1920, 1080, 1f, 180))
    }

    @Test
    fun `displayed size swaps axes for 90 and 270 degree rotation`() {
        // The common phone-recording shape: coded landscape, rotation
        // metadata makes the DISPLAYED picture portrait. vc202
        // published 1920x1080 (landscape) for this — the PiP window
        // took the wrong orientation class and could not be enlarged
        // as the portrait picture it showed.
        assertEquals(1080 to 1920, PipAspectRatio.displayedSize(1920, 1080, 1f, 90))
        assertEquals(1080 to 1920, PipAspectRatio.displayedSize(1920, 1080, 1f, 270))
        assertEquals(1080 to 1920, PipAspectRatio.displayedSize(1920, 1080, 1f, -90))
        // A portrait-coded video with rotation is landscape on screen.
        assertEquals(1920 to 1080, PipAspectRatio.displayedSize(1080, 1920, 1f, 90))
        // Pixel aspect applies BEFORE the swap (it belongs to the
        // coded width): 1440x1080 at 4:3 PAR displays 1920x1080,
        // rotated that is 1080x1920.
        assertEquals(1080 to 1920, PipAspectRatio.displayedSize(1440, 1080, 4f / 3f, 90))
    }

    @Test
    fun `displayed size is null without a coded size`() {
        assertNull(PipAspectRatio.displayedSize(0, 1080, 1f, 90))
        assertNull(PipAspectRatio.displayedSize(1920, 0, 1f, 0))
        assertNull(PipAspectRatio.displayedSize(-1, 1080, 1f, 0))
    }

    @Test
    fun `portrait displayed ratio passes the clamp unchanged and publishes by value`() {
        // End-to-end policy for a rotated portrait recording: the
        // published (clamped) ratio is portrait, and re-reporting the
        // same picture at another coded size is NOT a change (the
        // vc202 publish discipline must not regress).
        val first = PipAspectRatio.displayedSize(1920, 1080, 1f, 90)!!
        val clampedFirst = PipAspectRatio.clamped(first.first, first.second)
        assertEquals(1080 to 1920, clampedFirst)
        val second = PipAspectRatio.displayedSize(1280, 720, 1f, 90)!!
        val clampedSecond = PipAspectRatio.clamped(second.first, second.second)
        assertFalse(PipPolicy.shouldPublish(clampedFirst, clampedSecond))
        // Rotating the SAME coded size to landscape IS a genuine change.
        val landscape = PipAspectRatio.displayedSize(1920, 1080, 1f, 0)!!
        assertTrue(
            PipPolicy.shouldPublish(
                clampedFirst,
                PipAspectRatio.clamped(landscape.first, landscape.second)
            )
        )
    }

    // --- vc203 Note 10: the expanded ratio is only ever the TRUE
    // ratio of out-of-range content; in-range content (both
    // orientations) gets none. vc202 passed the clamped ratio, which
    // the API contract forbids (it must NOT lie inside the range). ---

    @Test
    fun `expanded ratio is null for ordinary landscape and portrait content`() {
        assertNull(PipAspectRatio.expandedRatio(1920, 1080))
        assertNull(PipAspectRatio.expandedRatio(1080, 1920))
        assertNull(PipAspectRatio.expandedRatio(1000, 1000))
        // Exactly at the normal-range bounds is still IN range.
        assertNull(PipAspectRatio.expandedRatio(239, 100))
        assertNull(PipAspectRatio.expandedRatio(100, 239))
        assertNull(PipAspectRatio.expandedRatio(0, 1080))
    }

    @Test
    fun `expanded ratio is the unclamped ratio for out-of-range content`() {
        assertEquals(3840 to 1000, PipAspectRatio.expandedRatio(3840, 1000))
        assertEquals(1000 to 3840, PipAspectRatio.expandedRatio(1000, 3840))
    }

    // --- in-PiP actions: play/pause always; prev/next only when the
    // player actually has them; never more than the phone cap of 3. ---

    @Test
    fun `pip actions are prev, play-pause, next filtered by availability`() {
        assertEquals(
            listOf(PipPlaybackAction.PLAY_PAUSE),
            PipPolicy.actionSelection(hasPrevious = false, hasNext = false)
        )
        assertEquals(
            listOf(
                PipPlaybackAction.PREVIOUS,
                PipPlaybackAction.PLAY_PAUSE,
                PipPlaybackAction.NEXT
            ),
            PipPolicy.actionSelection(hasPrevious = true, hasNext = true)
        )
        assertEquals(
            listOf(PipPlaybackAction.PLAY_PAUSE, PipPlaybackAction.NEXT),
            PipPolicy.actionSelection(hasPrevious = false, hasNext = true)
        )
        assertEquals(
            listOf(PipPlaybackAction.PREVIOUS, PipPlaybackAction.PLAY_PAUSE),
            PipPolicy.actionSelection(hasPrevious = true, hasNext = false)
        )
    }

    // --- vc203 Note 11: with seek offered, rewind / play-pause /
    // fast-forward fill the 3 slots and prev/next give way (the cap
    // is the system's truncation limit — the selection must be built
    // to it, never over it, so the system never truncates play/pause
    // or an end action away). ---

    @Test
    fun `pip actions with seek are rewind, play-pause, fast-forward`() {
        val expected = listOf(
            PipPlaybackAction.REWIND,
            PipPlaybackAction.PLAY_PAUSE,
            PipPlaybackAction.FAST_FORWARD
        )
        assertEquals(
            expected,
            PipPolicy.actionSelection(hasPrevious = false, hasNext = false, hasSeek = true)
        )
        // Even with a full queue either side, seek keeps the slots:
        // prev/next give way rather than pushing the list over the cap.
        assertEquals(
            expected,
            PipPolicy.actionSelection(hasPrevious = true, hasNext = true, hasSeek = true)
        )
        assertEquals(
            expected,
            PipPolicy.actionSelection(hasPrevious = true, hasNext = false, hasSeek = true)
        )
    }

    @Test
    fun `pip action selection never exceeds the phone cap of three`() {
        for (prev in listOf(false, true)) {
            for (next in listOf(false, true)) {
                for (seek in listOf(false, true)) {
                    val actions = PipPolicy.actionSelection(prev, next, seek)
                    assertTrue(actions.size <= 3)
                    assertTrue(PipPlaybackAction.PLAY_PAUSE in actions)
                }
            }
        }
    }

    // --- vc203 Notes 11 + 12-addendum: the seek step is the player's
    // double-tap seek interval setting — the PiP titles show the set
    // value and the jumps land by the set value. ---

    @Test
    fun `pip seek titles show the set value for presets and custom values`() {
        assertEquals("Rewind 5", PipSeek.title(forward = false, seekSeconds = 5))
        assertEquals("Forward 5", PipSeek.title(forward = true, seekSeconds = 5))
        assertEquals("Rewind 10", PipSeek.title(forward = false, seekSeconds = 10))
        assertEquals("Forward 10", PipSeek.title(forward = true, seekSeconds = 10))
        assertEquals("Rewind 45", PipSeek.title(forward = false, seekSeconds = 45))
        assertEquals("Forward 45", PipSeek.title(forward = true, seekSeconds = 45))
        // A degenerate stored value is sanitised to 1, like the gesture.
        assertEquals("Forward 1", PipSeek.title(forward = true, seekSeconds = 0))
    }

    @Test
    fun `pip seek target jumps by the set value and clamps to the media`() {
        // Preset 5 from the field note: 30s in, rewind lands on 25s.
        assertEquals(25_000L, PipSeek.targetMs(30_000L, 120_000L, 5, forward = false))
        assertEquals(35_000L, PipSeek.targetMs(30_000L, 120_000L, 5, forward = true))
        // Preset 10 and a custom value jump by exactly those values.
        assertEquals(40_000L, PipSeek.targetMs(30_000L, 120_000L, 10, forward = true))
        assertEquals(75_000L, PipSeek.targetMs(30_000L, 120_000L, 45, forward = true))
        // Clamps: never before 0, never past a known duration.
        assertEquals(0L, PipSeek.targetMs(3_000L, 120_000L, 10, forward = false))
        assertEquals(120_000L, PipSeek.targetMs(115_000L, 120_000L, 10, forward = true))
        // Unknown duration (streaming / TIME_UNSET): forward is
        // unclamped above, rewind still floors at 0.
        assertEquals(40_000L, PipSeek.targetMs(30_000L, -1L, 10, forward = true))
        assertEquals(0L, PipSeek.targetMs(3_000L, -1L, 10, forward = false))
    }

    // --- vc205 (report 84 note 8): the published ratio for the two
    // phone shapes Pranto recorded — a 9:16 portrait video publishes
    // 1080x1920 (0.5625, inside the legal range, unclamped) and a
    // 16:9 landscape video publishes 1920x1080. ---

    @Test
    fun `published ratio for portrait 9-16 and landscape 16-9 videos is unclamped`() {
        assertEquals(1080 to 1920, PipAspectRatio.clamped(1080, 1920))
        assertEquals(1920 to 1080, PipAspectRatio.clamped(1920, 1080))
        // Coded-portrait with no rotation displays portrait as-is.
        assertEquals(1080 to 1920, PipAspectRatio.displayedSize(1080, 1920, 1f, 0))
    }

    // --- vc205: the sourceRectHint is frozen while PiP is up. The
    // rects measured then are the PiP window's own bounds; accepting
    // one made the next params publish carry a PiP-sized hint, and
    // the window anchored/parked oddly at the edges. ---

    @Test
    fun `source rect hint is accepted only outside pip`() {
        assertTrue(PipPolicy.shouldAcceptSourceRect(inPipMode = false))
        assertFalse(PipPolicy.shouldAcceptSourceRect(inPipMode = true))
    }

    // --- vc205: a ratio-less publish while PiP is up is deferred —
    // a params object with no aspect ratio resets the window toward
    // the system's default bounds (the snap-back). Outside PiP, or
    // with a ratio present, nothing is deferred. PLANTED FAILURE:
    // returning false here (the vc203 behaviour of publishing the
    // intermediate clear) reddens the first assertion. ---

    @Test
    fun `null ratio publish is deferred only while in pip`() {
        assertTrue(PipPolicy.shouldDeferNullRatioPublish(inPipMode = true, nextRatio = null))
        assertFalse(
            PipPolicy.shouldDeferNullRatioPublish(inPipMode = true, nextRatio = 1920 to 1080)
        )
        assertFalse(PipPolicy.shouldDeferNullRatioPublish(inPipMode = false, nextRatio = null))
        assertFalse(
            PipPolicy.shouldDeferNullRatioPublish(inPipMode = false, nextRatio = 1080 to 1920)
        )
    }

    // --- vc206 (report 87 note 2): the published-params table. For
    // every orientation class, publishedSize (displayed size composed
    // with the legal-band clamp — the exact composition the publish
    // path performs) must (a) equal the intended mapping and
    // (b) lie inside the system's legal band 1:2.39 .. 2.39:1.
    // A 9:16 portrait video is NOT out of band: 0.5625 sits between
    // 0.4184 and 2.39, so it publishes unclamped — the platform
    // legally allows a true 9:16 PiP window. Only content taller
    // than 1:2.39 clamps, to the closest legal 100x239.
    // PLANTED FAILURE: dropping the rotation swap in displayedSize
    // reddens the rotated rows; widening the clamp band (e.g. to
    // 1:3) reddens the extreme rows and the in-band sweep. ---

    @Test
    fun `published size equals the intended mapping across orientations`() {
        // Landscape, unclamped.
        assertEquals(1920 to 1080, PipAspectRatio.publishedSize(1920, 1080, 1f, 0))
        assertEquals(2560 to 1080, PipAspectRatio.publishedSize(2560, 1080, 1f, 0))
        // Portrait 9:16, coded portrait and coded-landscape-rotated:
        // the SAME published portrait ratio, unclamped.
        assertEquals(1080 to 1920, PipAspectRatio.publishedSize(1080, 1920, 1f, 0))
        assertEquals(1080 to 1920, PipAspectRatio.publishedSize(1920, 1080, 1f, 90))
        assertEquals(1080 to 1920, PipAspectRatio.publishedSize(1920, 1080, 1f, 270))
        assertEquals(720 to 1280, PipAspectRatio.publishedSize(720, 1280, 1f, 0))
        // Square-ish and mild portrait, unclamped.
        assertEquals(1080 to 1080, PipAspectRatio.publishedSize(1080, 1080, 1f, 0))
        assertEquals(1080 to 1350, PipAspectRatio.publishedSize(1080, 1350, 1f, 0))
        // Tall but still in band: 9:21 (0.4286) and 1080x2560
        // (0.4219) both exceed 1:2.39 = 0.4184, so no clamp.
        assertEquals(1080 to 2520, PipAspectRatio.publishedSize(1080, 2520, 1f, 0))
        assertEquals(1080 to 2560, PipAspectRatio.publishedSize(1080, 2560, 1f, 0))
        // Beyond the band: closest legal ratio, both directions.
        assertEquals(100 to 239, PipAspectRatio.publishedSize(1000, 3840, 1f, 0))
        assertEquals(100 to 239, PipAspectRatio.publishedSize(1080, 3000, 1f, 0))
        assertEquals(239 to 100, PipAspectRatio.publishedSize(3840, 1000, 1f, 0))
        // Anamorphic portrait: PAR applies before the rotation swap.
        assertEquals(1080 to 1920, PipAspectRatio.publishedSize(1440, 1080, 4f / 3f, 90))
        // No size, no ratio.
        assertNull(PipAspectRatio.publishedSize(0, 1080, 1f, 0))
        assertNull(PipAspectRatio.publishedSize(1920, 0, 1f, 90))
    }

    @Test
    fun `published size is always inside the legal band`() {
        val sizes = listOf(
            320 to 240, 640 to 480, 720 to 1280, 1080 to 1920, 1920 to 1080,
            1080 to 1080, 1440 to 1080, 2560 to 1080, 1080 to 2560,
            1000 to 3840, 3840 to 1000, 480 to 854, 1080 to 2400, 720 to 720
        )
        for ((w, h) in sizes) {
            for (rotation in listOf(0, 90, 180, 270)) {
                val published = PipAspectRatio.publishedSize(w, h, 1f, rotation)!!
                assertTrue(
                    "published $published for ${w}x$h rot=$rotation must be in the legal band",
                    PipAspectRatio.isInLegalBand(published)
                )
            }
        }
        // The band edges themselves are legal; just outside is not
        // a publishable value (publishedSize never produces it —
        // the clamp rows above pin the mapping onto the edge).
        assertTrue(PipAspectRatio.isInLegalBand(100 to 239))
        assertTrue(PipAspectRatio.isInLegalBand(239 to 100))
        assertFalse(PipAspectRatio.isInLegalBand(100 to 240))
        assertFalse(PipAspectRatio.isInLegalBand(240 to 100))
        assertFalse(PipAspectRatio.isInLegalBand(0 to 100))
    }

    // --- vc206: the in-PiP ratio freeze. While PiP is up, a genuine
    // ratio change (the portrait rotation/PAR flip) is frozen — the
    // entry ratio stays published and the change flushes on exit.
    // Outside PiP, or when the value is the same ratio at another
    // coded size, nothing is frozen. PLANTED FAILURE: returning
    // false unconditionally (the vc205 behaviour of publishing a
    // genuine change live) reddens the first two assertions. ---

    @Test
    fun `ratio change is frozen only while in pip`() {
        // The vc205 portrait field case: PiP entered with the
        // pre-rotation landscape ratio, the track rotation then
        // makes the offered ratio portrait mid-session.
        assertTrue(
            PipPolicy.shouldFreezeRatioChange(
                inPipMode = true, published = 1920 to 1080, next = 1080 to 1920
            )
        )
        // A PAR correction on a coded-portrait file: also a change.
        assertTrue(
            PipPolicy.shouldFreezeRatioChange(
                inPipMode = true, published = 1080 to 1920, next = 1080 to 2040
            )
        )
        // Same ratio re-reported at another coded size: not a change.
        assertFalse(
            PipPolicy.shouldFreezeRatioChange(
                inPipMode = true, published = 1080 to 1920, next = 720 to 1280
            )
        )
        // Outside PiP the same flip publishes at once (pre-entry the
        // latest true ratio must reach the system).
        assertFalse(
            PipPolicy.shouldFreezeRatioChange(
                inPipMode = false, published = 1920 to 1080, next = 1080 to 1920
            )
        )
        // Nothing published yet, or the offer dropped: the freeze is
        // not what governs those (entry / the vc205 null deferral).
        assertFalse(
            PipPolicy.shouldFreezeRatioChange(
                inPipMode = true, published = null, next = 1080 to 1920
            )
        )
        assertFalse(
            PipPolicy.shouldFreezeRatioChange(
                inPipMode = true, published = 1080 to 1920, next = null
            )
        )
    }

    // --- entry gate: the user's PiP toggle is one of the conditions,
    // alongside system support, a non-secure window and a live video. ---

    @Test
    fun `enter requires toggle on, support, non-secure window and a video`() {
        assertTrue(
            PipPolicy.shouldEnter(
                userEnabled = true, systemSupported = true,
                secureWindow = false, hasVideo = true
            )
        )
        assertFalse(
            PipPolicy.shouldEnter(
                userEnabled = false, systemSupported = true,
                secureWindow = false, hasVideo = true
            )
        )
        assertFalse(
            PipPolicy.shouldEnter(
                userEnabled = true, systemSupported = false,
                secureWindow = false, hasVideo = true
            )
        )
        assertFalse(
            PipPolicy.shouldEnter(
                userEnabled = true, systemSupported = true,
                secureWindow = true, hasVideo = true
            )
        )
        assertFalse(
            PipPolicy.shouldEnter(
                userEnabled = true, systemSupported = true,
                secureWindow = false, hasVideo = false
            )
        )
    }
}
