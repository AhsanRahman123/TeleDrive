package com.drdisagree.teledrive.presentation.transfers

import com.drdisagree.teledrive.presentation.platform.TransferWidgetColor
import com.drdisagree.teledrive.presentation.platform.TransferWidgetStyle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc264 widget revert, red-first checks: the saved vc261-vc263
 * family state (Clean Card / Capsule / Pranto Island) migrates
 * onto the restored bubble / bottom-strip pair with no crash,
 * no invisible widget and no stuck-hidden state; the bubble
 * badge counts uploading + waiting uncapped; the safe-area
 * clamp keeps the pair clear of the nav / + button zone.
 */
class Vc264WidgetRevertTest {

    private fun migrate(
        enabled: String = "",
        colours: String = "",
        placements: String = "",
        legacyStyle: TransferWidgetStyle = TransferWidgetStyle.BUBBLE,
        legacyColor: TransferWidgetColor = TransferWidgetColor.APP_ACCENT,
        legacyEnabled: Boolean = true,
        legacyHidden: Boolean = false,
        legacyBubble: BubbleOffset? = null,
        legacyStrip: BubbleOffset? = null
    ): FamilyWidgetMigration = migrateFamilyWidgetState(
        familyEnabled = enabled,
        familyColours = colours,
        familyPlacements = placements,
        legacyStyle = legacyStyle,
        legacyColor = legacyColor,
        legacyEnabled = legacyEnabled,
        legacyHidden = legacyHidden,
        legacyBubblePosition = legacyBubble,
        legacyStripDelta = legacyStrip
    )

    @Test
    fun `blank family state leaves legacy pair unchanged`() {
        val bubble = BubbleOffset(120f, 300f)
        val result = migrate(
            legacyStyle = TransferWidgetStyle.BOTTOM_STRIP,
            legacyColor = TransferWidgetColor.PURPLE,
            legacyBubble = bubble,
            legacyStrip = BubbleOffset(0f, -40f)
        )
        assertEquals(TransferWidgetStyle.BOTTOM_STRIP, result.style)
        assertEquals(TransferWidgetColor.PURPLE, result.color)
        assertTrue(result.enabled)
        assertFalse(result.hidden)
        assertEquals(bubble, result.bubblePosition)
        assertEquals(BubbleOffset(0f, -40f), result.stripDelta)
        assertFalse(result.clearFamilyState)
    }

    @Test
    fun `capsule and island migrate to bubble, clean card to strip`() {
        assertEquals(
            TransferWidgetStyle.BUBBLE,
            migrate(enabled = "CAPSULE").style
        )
        assertEquals(
            TransferWidgetStyle.BUBBLE,
            migrate(enabled = "ISLAND").style
        )
        assertEquals(
            TransferWidgetStyle.BOTTOM_STRIP,
            migrate(enabled = "CLEAN_CARD").style
        )
    }

    @Test
    fun `none turns master off and clears hidden`() {
        val result = migrate(
            enabled = "NONE",
            legacyStyle = TransferWidgetStyle.BOTTOM_STRIP,
            legacyHidden = true
        )
        assertFalse(result.enabled)
        assertFalse(result.hidden)
        assertEquals(TransferWidgetStyle.BOTTOM_STRIP, result.style)
        assertTrue(result.clearFamilyState)
    }

    @Test
    fun `multiple enabled prefer visible kind by precedence`() {
        // Capsule hidden, Island visible: Island wins over the
        // higher-precedence but hidden Capsule.
        val result = migrate(
            enabled = "CLEAN_CARD,CAPSULE,ISLAND",
            placements = "CAPSULE=0.8,0.7,1;ISLAND=0.5,0.1,0;" +
                "CLEAN_CARD=0.5,0.9,0"
        )
        assertEquals(TransferWidgetStyle.BUBBLE, result.style)
        assertFalse(result.hidden)
        // Island anchor (0.5, 0.1) becomes the bubble spot.
        val pos = result.bubblePosition!!
        assertTrue(pos.x in 100f..200f)
        assertTrue(pos.y in 0f..120f)
    }

    @Test
    fun `all enabled hidden stays hidden with highest precedence`() {
        val result = migrate(
            enabled = "CLEAN_CARD,ISLAND",
            placements = "ISLAND=0.5,0.1,1;CLEAN_CARD=0.5,0.9,1"
        )
        // Island outranks Clean Card, so the bubble is the pair
        // member that comes back, hidden until Show is tapped.
        assertEquals(TransferWidgetStyle.BUBBLE, result.style)
        assertTrue(result.hidden)
        assertTrue(result.clearFamilyState)
    }

    @Test
    fun `clean card placement becomes strip delta near its centre`() {
        val result = migrate(
            enabled = "CLEAN_CARD",
            placements = "CLEAN_CARD=0.5,0.92,0"
        )
        assertEquals(TransferWidgetStyle.BOTTOM_STRIP, result.style)
        val delta = result.stripDelta!!
        // Centred card: no sideways displacement; low on screen:
        // small upward delta from the strip home, never wild.
        assertTrue(delta.x in -30f..30f)
        assertTrue(delta.y in -80f..10f)
    }

    @Test
    fun `colour comes from chosen kind when present else legacy`() {
        // Capsule green preset 4.
        assertEquals(
            TransferWidgetColor.GREEN,
            migrate(
                enabled = "CAPSULE",
                colours = "CAPSULE=4,0,0,AUTO",
                legacyColor = TransferWidgetColor.PURPLE
            ).color
        )
        // No entry for the chosen kind: legacy colour survives.
        assertEquals(
            TransferWidgetColor.PURPLE,
            migrate(
                enabled = "CAPSULE",
                colours = "ISLAND=0,0,0,AUTO",
                legacyColor = TransferWidgetColor.PURPLE
            ).color
        )
        // A custom colour maps to the nearest old preset.
        assertEquals(
            TransferWidgetColor.BLUE,
            migrate(
                enabled = "ISLAND",
                colours = "ISLAND=-1,${0xFF2563EB.toInt()},0,AUTO"
            ).color
        )
    }

    @Test
    fun `garbage family state never crashes or hides the widget`() {
        val result = migrate(
            enabled = "WHAT,IS,THIS",
            colours = ";;;=,,",
            placements = "CAPSULE=NaN,Infinity,9;;;",
            legacyStyle = TransferWidgetStyle.BOTTOM_STRIP
        )
        assertEquals(TransferWidgetStyle.BOTTOM_STRIP, result.style)
        assertTrue(result.enabled)
        assertFalse(result.hidden)
        assertTrue(result.clearFamilyState)
    }

    @Test
    fun `blank enabled with hidden placement stays hidden`() {
        // vc263 hide wrote only the family placement hidden=1;
        // the enabled list could still be blank (never chosen).
        // The placement is the truth then — resurrecting the
        // face would undo the user's hide on upgrade.
        val bubble = migrate(
            enabled = "",
            placements = "CAPSULE=0.8,0.7,1",
            legacyStyle = TransferWidgetStyle.BUBBLE,
            legacyHidden = false
        )
        assertTrue(bubble.hidden)
        val strip = migrate(
            enabled = "",
            placements = "CLEAN_CARD=0.5,0.9,1",
            legacyStyle = TransferWidgetStyle.BOTTOM_STRIP,
            legacyHidden = false
        )
        assertTrue(strip.hidden)
        // Garbage enabled behaves like blank.
        val garbage = migrate(
            enabled = "WHAT,IS,THIS",
            placements = "CAPSULE=0.8,0.7,1",
            legacyHidden = false
        )
        assertTrue(garbage.hidden)
        // A visible placement wins over a stale legacy hidden,
        // and no placement at all falls back to legacy hidden.
        assertFalse(
            migrate(
                enabled = "",
                placements = "CAPSULE=0.8,0.7,0",
                legacyHidden = true
            ).hidden
        )
        assertTrue(migrate(enabled = "", legacyHidden = true).hidden)
    }

    @Test
    fun `show pill travels full width in strip style`() {
        // 360dp phone: strip is 328dp wide, so its own left
        // edge only travels 0..32 — clamping the 68dp Show
        // pill by the strip width pinned it to that sliver.
        val safe = WidgetSafeArea(0f, 24f, 360f, 664f)
        val stripWidth = TransferStripLayout.stripWidth(safe.width)
        assertEquals(328f, stripWidth, 0.01f)
        // Centred strip -> centred pill.
        val centred = ShowPillLayout.pillOffsetForFace(
            BubbleOffset(16f, 600f), stripWidth,
            TransferStripLayout.BAR_HEIGHT_DP, safe
        )
        assertEquals(146f, centred.x, 0.01f)
        assertEquals(600f, centred.y, 0.01f)
        // Pill hard left / hard right -> strip hard left / right.
        val left = ShowPillLayout.faceOffsetForPill(
            BubbleOffset(0f, 600f), stripWidth,
            TransferStripLayout.BAR_HEIGHT_DP, safe
        )
        assertEquals(0f, left.x, 0.01f)
        val right = ShowPillLayout.faceOffsetForPill(
            BubbleOffset(360f - ShowPillLayout.WIDTH_DP, 600f),
            stripWidth, TransferStripLayout.BAR_HEIGHT_DP, safe
        )
        assertEquals(32f, right.x, 0.01f)
        // Round trip keeps the relative spot.
        val back = ShowPillLayout.pillOffsetForFace(
            right, stripWidth, TransferStripLayout.BAR_HEIGHT_DP, safe
        )
        assertEquals(360f - ShowPillLayout.WIDTH_DP, back.x, 0.01f)
        // The pill itself clamps by its own 68x36 size.
        val clamped = ShowPillLayout.clampPill(
            BubbleOffset(900f, -50f), safe
        )
        assertEquals(360f - ShowPillLayout.WIDTH_DP, clamped.x, 0.01f)
        assertEquals(24f, clamped.y, 0.01f)
    }

    @Test
    fun `show pill reaches the top in bubble style`() {
        val safe = WidgetSafeArea(0f, 24f, 360f, 664f)
        val size = TransferBubbleLayout.BUBBLE_SIZE_DP
        val reserve = TransferBubbleFit.BADGE_OVERHANG_DP
        // Bubble parked at its highest (badge reserve below the
        // safe top): the pill sits flush at the safe top.
        val pill = ShowPillLayout.pillOffsetForFace(
            BubbleOffset(286f, 24f + reserve), size, size, safe,
            faceTopReserveDp = reserve, faceRightReserveDp = reserve
        )
        assertEquals(24f, pill.y, 0.01f)
        assertEquals(360f - ShowPillLayout.WIDTH_DP, pill.x, 0.01f)
        // And back: pill at the top -> bubble at badge reserve.
        val face = ShowPillLayout.faceOffsetForPill(
            pill, size, size, safe,
            faceTopReserveDp = reserve, faceRightReserveDp = reserve
        )
        assertEquals(24f + reserve, face.y, 0.01f)
        assertEquals(286f, face.x, 0.01f)
    }

    @Test
    fun `paused and failed face text fit-scales inside the ring`() {
        // "1000 paused" at labelSmall bold measures roughly
        // 72dp — wider than the chord inside the 64dp circle.
        val scale = TransferBubbleFit.statusFaceScale(
            textWidthDp = 72f, textHeightDp = 16f
        )
        assertTrue("large count must shrink, was $scale", scale < 1f)
        val total = 20f + 2f + 16f
        val textCentre = -total / 2f + 20f + 2f + 8f
        assertTrue(
            72f * scale <=
                TransferBubbleFit.chordWidthDp(textCentre) + 0.01f
        )
        // A short count keeps full size.
        assertEquals(
            1f,
            TransferBubbleFit.statusFaceScale(
                textWidthDp = 30f, textHeightDp = 16f
            ),
            0.001f
        )
    }

    @Test
    fun `strip stage label keeps the counts`() {
        assertEquals(
            "Preparing… · 2 running · 119 waiting",
            stripHeadlineLabel(
                stageLabel = "Preparing…",
                running = 2, waiting = 119, paused = 0, failed = 0
            )
        )
        assertEquals(
            "2 running · 119 waiting",
            stripHeadlineLabel(
                stageLabel = null,
                running = 2, waiting = 119, paused = 0, failed = 0
            )
        )
        assertEquals(
            "Sealing…",
            stripHeadlineLabel(
                stageLabel = "Sealing…",
                running = 0, waiting = 0, paused = 0, failed = 0
            )
        )
    }

    @Test
    fun `master off stays off when a family kind was enabled`() {
        val result = migrate(enabled = "CAPSULE", legacyEnabled = false)
        assertFalse(result.enabled)
        assertEquals(TransferWidgetStyle.BUBBLE, result.style)
    }

    @Test
    fun `badge counts uploading plus waiting uncapped`() {
        val summary = summary(running = 6, queued = 1234)
        assertEquals(1240, summary.badgeCount)
        assertEquals(0, summary(running = 0, queued = 0).badgeCount)
    }

    @Test
    fun `bubble face is tick only when nothing unfinished or failed`() {
        assertEquals(
            BubbleFace.TICK,
            bubbleFace(summary(running = 0, queued = 0))
        )
        assertEquals(
            BubbleFace.COUNTS,
            bubbleFace(summary(running = 2, queued = 3))
        )
        assertEquals(
            BubbleFace.PAUSED,
            bubbleFace(summary(running = 0, queued = 0, paused = 4))
        )
        assertEquals(
            BubbleFace.FAILED,
            bubbleFace(summary(running = 0, queued = 0, failed = 2))
        )
        // Failed beside live work keeps the counts face; the
        // strip label carries the failed count in words.
        assertEquals(
            BubbleFace.COUNTS,
            bubbleFace(summary(running = 1, queued = 0, failed = 2))
        )
    }

    @Test
    fun `strip label carries failed and paused truthfully`() {
        assertEquals(
            "2 running · 3 waiting · 1 paused · 4 failed",
            transferRunningWaitingLabel(
                running = 2, waiting = 3, paused = 1, failed = 4
            )
        )
        assertEquals(
            "4 failed",
            transferRunningWaitingLabel(
                running = 0, waiting = 0, paused = 0, failed = 4
            )
        )
        assertEquals(
            "No active transfers",
            transferRunningWaitingLabel(
                running = 0, waiting = 0, paused = 0, failed = 0
            )
        )
    }

    @Test
    fun `safe clamp keeps bubble clear of nav and plus zone`() {
        // 360x800 phone, status inset 24, system nav inset 48
        // (3-button), app nav pill zone 88 above it.
        val safe = WidgetSafeArea(
            left = 0f, top = 24f, right = 360f, bottom = 800f - 48f - 88f
        )
        // Dropped bottom-right corner: must not sit on the +
        // button zone or below the safe bottom.
        val placed = clampWidgetInSafeArea(
            BubbleOffset(400f, 900f), widthDp = 64f, heightDp = 64f,
            safe = safe
        )
        assertTrue(placed.x + 64f <= safe.right + 0.01f)
        assertTrue(placed.y + 64f <= safe.bottom + 0.01f)
        val fab = fabObstacleRect(safe)
        val overlapsFab = placed.x < fab.right &&
            fab.left < placed.x + 64f &&
            placed.y < fab.bottom &&
            fab.top < placed.y + 64f
        assertFalse("bubble rests on the + zone: $placed vs $fab", overlapsFab)
        // Dropped top-left: clamped inside, stays where dropped.
        val parked = clampWidgetInSafeArea(
            BubbleOffset(40f, 200f), widthDp = 64f, heightDp = 64f,
            safe = safe
        )
        assertEquals(BubbleOffset(40f, 200f), parked)
    }

    @Test
    fun `safe clamp lifts wide strip above plus zone`() {
        val safe = WidgetSafeArea(
            left = 0f, top = 24f, right = 360f, bottom = 664f
        )
        val stripWidth = TransferStripLayout.stripWidth(360f)
        val placed = clampWidgetInSafeArea(
            BubbleOffset(16f, safe.bottom - 36f),
            widthDp = stripWidth, heightDp = 36f, safe = safe
        )
        val fab = fabObstacleRect(safe)
        assertTrue(
            "strip bottom ${placed.y + 36f} must clear + zone top ${fab.top}",
            placed.y + 36f <= fab.top
        )
        assertTrue(placed.y >= safe.top)
    }

    @Test
    fun `landscape safe area still fits bubble and strip`() {
        // 800x360 landscape, side insets, nav zone at bottom.
        val safe = WidgetSafeArea(
            left = 48f, top = 0f, right = 752f, bottom = 360f - 88f
        )
        val bubble = clampWidgetInSafeArea(
            BubbleOffset(700f, 300f), 64f, 64f, safe
        )
        assertTrue(bubble.x >= safe.left)
        assertTrue(bubble.y + 64f <= safe.bottom + 0.01f)
        val strip = clampWidgetInSafeArea(
            BubbleOffset(100f, 300f),
            TransferStripLayout.stripWidth(safe.width), 36f, safe
        )
        assertTrue(strip.y + 36f <= safe.bottom + 0.01f)
        assertNull(null)
    }

    private fun summary(
        running: Int,
        queued: Int,
        paused: Int = 0,
        failed: Int = 0
    ): TransferBubbleSummary = TransferBubbleSummary(
        hasUnfinishedWork = running + queued + paused > 0,
        counts = TransferProgressCounts(),
        overallProgress = 0f,
        uploadingActive = running,
        uploadingSpeedBytesPerSecond = 0L,
        uploadingTransferredBytes = 0L,
        uploadingTotalBytes = 0L,
        downloadingActive = 0,
        downloadingSpeedBytesPerSecond = 0L,
        downloadingTransferredBytes = 0L,
        downloadingTotalBytes = 0L,
        queuedCount = queued,
        pausedCount = paused,
        uploadedTotalBytes = 0L,
        downloadedTotalBytes = 0L,
        anyRunning = running > 0,
        anyQueued = queued > 0,
        runningCount = running,
        failedCount = failed
    )
}
