package com.drdisagree.teledrive.presentation.island

import org.junit.Assert.assertEquals
import org.junit.Test

/** vc275 Notes 40+44+45: presence is a total function with a DOT floor. */
class IslandPresenceTest {

    private fun input(
        mediaPillVisible: Boolean = false,
        mediaHiddenToDot: Boolean = false,
        transferLive: Boolean = false,
        transferDoneFlash: Boolean = false,
        userHidToDot: Boolean = false,
        lastHiddenSurface: IslandPresenceSurface? = null,
        fullPlayerOpen: Boolean = false
    ) = IslandPresenceInput(
        mediaPillVisible = mediaPillVisible,
        mediaHiddenToDot = mediaHiddenToDot,
        transferLive = transferLive,
        transferDoneFlash = transferDoneFlash,
        userHidToDot = userHidToDot,
        lastHiddenSurface = lastHiddenSurface,
        fullPlayerOpen = fullPlayerOpen
    )

    @Test
    fun idleColdStartIsDot() {
        assertEquals(
            IslandPresence.DOT, resolveIslandPresence(input()).presence
        )
    }

    @Test
    fun everyToggleOffStillDot() {
        assertEquals(
            IslandPresence.DOT,
            resolveIslandPresence(
                input(fullPlayerOpen = true)
            ).presence
        )
    }

    @Test
    fun mediaPillWins() {
        assertEquals(
            IslandPresence.MEDIA,
            resolveIslandPresence(
                input(mediaPillVisible = true, transferLive = true)
            ).presence
        )
    }

    @Test
    fun transferLivePopsWhenNoMedia() {
        assertEquals(
            IslandPresence.TRANSFERS,
            resolveIslandPresence(input(transferLive = true)).presence
        )
    }

    @Test
    fun transferLivePopsOverFullPlayerAndMediaDot() {
        assertEquals(
            IslandPresence.TRANSFERS,
            resolveIslandPresence(
                input(
                    mediaHiddenToDot = true,
                    transferLive = true,
                    fullPlayerOpen = true
                )
            ).presence
        )
    }

    @Test
    fun userHidToDotStaysDotUntilAutoPopClears() {
        assertEquals(
            IslandPresence.DOT,
            resolveIslandPresence(
                input(transferLive = true, userHidToDot = true)
            ).presence
        )
    }

    @Test
    fun doneFlashThenDot() {
        assertEquals(
            IslandPresence.DONE_FLASH,
            resolveIslandPresence(
                input(transferDoneFlash = true)
            ).presence
        )
        assertEquals(
            IslandPresence.DOT, resolveIslandPresence(input()).presence
        )
    }

    @Test
    fun dotTapRevealsLastHiddenSurface() {
        val media = resolveIslandPresence(
            input(
                mediaHiddenToDot = true,
                lastHiddenSurface = IslandPresenceSurface.MEDIA
            )
        )
        assertEquals(IslandPresence.DOT, media.presence)
        assertEquals(IslandPresenceSurface.MEDIA, media.dotTapTarget)
        val transfers = resolveIslandPresence(
            input(
                transferLive = true,
                userHidToDot = true,
                lastHiddenSurface = IslandPresenceSurface.TRANSFERS
            )
        )
        assertEquals(
            IslandPresenceSurface.TRANSFERS, transfers.dotTapTarget
        )
        val idle = resolveIslandPresence(input())
        assertEquals(IslandPresenceSurface.IDLE, idle.dotTapTarget)
    }

    @Test
    fun autoPopTriggerRisesOnly() {
        assertEquals(
            true,
            islandAutoPopTriggered(
                previousLive = false, live = true,
                previousBadge = 0, badge = 1,
                previousLeft = 0, left = 1, enabled = true
            )
        )
        assertEquals(
            true,
            islandAutoPopTriggered(
                previousLive = true, live = true,
                previousBadge = 1, badge = 2,
                previousLeft = 1, left = 2, enabled = true
            )
        )
        // Progress-only emission: no rise, no pop.
        assertEquals(
            false,
            islandAutoPopTriggered(
                previousLive = true, live = true,
                previousBadge = 1, badge = 1,
                previousLeft = 1, left = 1, enabled = true
            )
        )
        // Paused-only batch: badge may not rise, left does.
        assertEquals(
            true,
            islandAutoPopTriggered(
                previousLive = true, live = true,
                previousBadge = 0, badge = 0,
                previousLeft = 0, left = 1, enabled = true
            )
        )
        assertEquals(
            false,
            islandAutoPopTriggered(
                previousLive = false, live = true,
                previousBadge = 0, badge = 1,
                previousLeft = 0, left = 1, enabled = false
            )
        )
    }

    @Test
    fun displayNameMiddleEllipsisKeepsExtensionWhole() {
        val shown = islandFileDisplayName(
            "a-very-long-recording-file-name-2026-12-28.mp4"
        )
        assertEquals("shown=$shown len=${shown.length}", true, shown.length <= 40)
        assertEquals(true, shown.endsWith(".mp4"))
        assertEquals(true, shown.contains("…"))
        assertEquals(
            "short.mp4", islandFileDisplayName("short.mp4")
        )
    }
}
