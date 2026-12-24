package com.drdisagree.teledrive.presentation.preview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * vc257: a visible, live volume slider on EVERY audio player
 * surface. These source pins follow the AltLoopRowTest pattern:
 * each surface must render its shared volume row wired to the one
 * volume state, so a future edit cannot quietly drop a surface
 * back to sheet-only volume (the pre-vc257 state: Classic/
 * Expressive More-sheet only, Immersive Lyrics/Queue none at all,
 * Arc overflow only, stock adjustments sheet only, mini none).
 * The band/landscape arithmetic itself is pinned in
 * AudioPlayerLayoutTest; the mini height/insets in
 * BottomStackInsetTest.
 */
class VolumeSliderSurfacesTest {

    private fun source(relative: String): String {
        val roots = listOf(File("src/main/java"), File("android/src/main/java"))
        val dir = roots.firstOrNull { it.isDirectory }
            ?: error("sources not found from ${File(".").absolutePath}")
        return File(dir, relative).readText()
    }

    private fun preview(name: String): String =
        source("com/drdisagree/teledrive/presentation/preview/$name")

    private fun occurrences(text: String, marker: String): Int =
        text.split(marker).size - 1

    @Test
    fun altStylesRenderSharedLiveVolumeRow() {
        // The shared row is a live Material slider with a percent
        // readout and a spoken description, in a 44dp touch row.
        val common = preview("AltPlayerCommon.kt")
        assertTrue(common.contains("internal fun AltVolumeRow("))
        assertTrue(common.contains("ALT_VOLUME_ROW_TAG"))
        assertTrue(common.contains("contentDescription = \"Volume\""))
        assertTrue(common.contains("volumePercentLabel(volume)"))
        // Classic + Expressive fixed clusters, and the More sheet
        // renders the same row (one state, no drift).
        assertTrue(preview("AltPlayerClassic.kt").contains("AltVolumeRow("))
        assertTrue(preview("AltPlayerExpressive.kt").contains("AltVolumeRow("))
        assertTrue(common.contains("AltVolumeRow(\n                volume = state.volume"))
    }

    @Test
    fun immersiveVolumeRowIsSharedByAllThreeViews() {
        val immersive = preview("AltPlayerImmersive.kt")
        assertTrue(immersive.contains("AltVolumeRow("))
        // The row sits after the shared transport and BEFORE the
        // Player-only utility block — Lyrics/Queue show it too.
        val transport = immersive.indexOf("ImmersiveTransport(state = state")
        val row = immersive.indexOf("AltVolumeRow(")
        val utility = immersive.indexOf("vc240 utility row")
        assertTrue(transport in 0 until row)
        assertTrue(row in 0 until utility)
        // The release-only 18dp volume ThinSeekBar is gone.
        assertFalse(immersive.contains("onSeekFraction = { actions.onSetVolume(it) }"))
    }

    @Test
    fun arcBothStacksAndSheetsRenderVolumeRow() {
        val layout = preview("ArcAudioPlayerLayout.kt")
        // Portrait stack + landscape stack + lyrics sheet header.
        assertEquals(3, occurrences(layout, "ArcVolumeRow(\n"))
        // Queue sheet and lyrics sheet header are wired.
        assertTrue(layout.contains("volume = state.volume"))
        assertTrue(layout.contains("header = {"))
        val sheets = preview("ArcPlayerSheets.kt")
        assertTrue(sheets.contains("internal fun ArcVolumeRow("))
        assertTrue(sheets.contains("ARC_VOLUME_ROW_TAG"))
        // The queue sheet renders the row when volume is wired.
        assertTrue(sheets.contains("if (volume != null && onSetVolume != null)"))
        // vc257 hunter fix: Timer / Speed / Favorites / Equalizer
        // modal sheets carry the same pinned volume header row —
        // queue + those four = five rows in the sheets file
        // (+ the composable's own definition), and both Arc
        // layouts (audio + video) wire every one.
        assertEquals(6, occurrences(sheets, "ArcVolumeRow(\n"))
        for (name in listOf(
            "ArcTimerSheet", "ArcSpeedSheet",
            "ArcAddToPlaylistSheet", "ArcEqualizerSheet"
        )) {
            assertTrue(name, sheets.contains("internal fun $name("))
        }
        // Portrait + landscape stacks, queue, lyrics header, and
        // the four modal sheets above.
        assertEquals(
            8,
            occurrences(layout, "volume = state.volume,")
        )
        val video = preview("ArcVideoPlayerLayout.kt")
        assertEquals(4, occurrences(video, "volume = volume,"))
    }

    @Test
    fun stockBandAndModalSheetsRenderVolumeRow() {
        val controls = preview("PlayerControls.kt")
        // Band VOLUME region + queue/lyrics footers + Sleep /
        // lyrics-offset / Speed / audio-track modal sheets
        // (+ the composable's own definition) = 8.
        assertEquals(8, occurrences(controls, "StockVolumeRow(\n"))
        // The audio-track sheet gets its row through TrackPicker's
        // footer slot; the subtitle sheet keeps no footer.
        assertTrue(preview("TrackPicker.kt").contains("footer?.invoke()"))
        assertTrue(controls.contains("AUDIO_VOLUME_REGION_TAG"))
        assertTrue(controls.contains("AUDIO_SHEET_VOLUME_TAG"))
        // The Volume chip stays (protected layout) and still opens
        // the adjustments sheet; every surface writes applyVolume.
        assertTrue(controls.contains("onVolume = { onInteraction(); showAdjustments = true }"))
        assertTrue(occurrences(controls, "applyVolume(it)") >= 4)
        // Unmute restores the previous volume, never a forced 100%.
        assertTrue(controls.contains("unmutedVolume(previousVolume)"))
        assertFalse(controls.contains("player.volume = if (muted) 0f else 1f"))
    }

    @Test
    fun miniPlayerAndParkSitesWireVolume() {
        val main = source("com/drdisagree/teledrive/presentation/MainActivity.kt")
        assertTrue(main.contains("mini-player-volume"))
        assertTrue(main.contains("parked.setVolume(volume)"))
        // vc257 hunter fix: a cancelled mini-slider gesture (or
        // disposal mid-drag) clears the drag flag so the volume
        // poll resumes instead of stranding on a stale value.
        assertTrue(main.contains("onDispose { volumeDragging = false }"))
        assertTrue(main.contains("PointerEventType.Release"))
        assertTrue(main.contains("MiniPlayerVolumeRowHeight"))
        // vc260: both park sites share parkedPlaybackFor, which wires
        // the real player's volume in one place.
        for (name in listOf("MediaPlayer.kt", "AltAudioPlayer.kt")) {
            val text = preview(name)
            assertTrue(name, text.contains("parkedPlaybackFor("))
            assertTrue(name, text.contains("activePlaybackFor(activePlayer"))
        }
        val advance = preview("BackgroundAdvance.kt")
        assertTrue(advance.contains("volume = { player.volume }"))
        assertTrue(advance.contains("setVolume = { value -> player.volume = value.coerceIn(0f, 1f) }"))
        val background = preview("BackgroundPlayback.kt")
        assertTrue(background.contains("val volume: () -> Float"))
        assertTrue(background.contains("val setVolume: (Float) -> Unit"))
    }
}
