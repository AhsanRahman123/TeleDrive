package com.drdisagree.teledrive.presentation.preview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * vc267 HIGH-2 (bug-hunt recheck): the local routes never threaded
 * queueAutoplay / lyricsTextScale / adaptColorsToArtwork into their
 * players, so the queue Autoplay switch toggled nothing (a finished
 * local-archive song always advanced, ignoring a global OFF), the Aa
 * lyrics-size stepper wrote a default no-op, and adapt-colours was
 * ignored. Both local hosts must pass the persisted prefs and real
 * writers, exactly like PreviewScreen does on the Drive routes.
 */
class LocalPlayerPrefsThreadingTest {

    private fun previewSource(name: String): String {
        val roots = listOf(
            File("src/main/java/com/drdisagree/teledrive/presentation/preview"),
            File("android/src/main/java/com/drdisagree/teledrive/presentation/preview")
        )
        val dir = roots.firstOrNull { it.isDirectory }
            ?: error("preview sources not found from ${File(".").absolutePath}")
        return File(dir, name).readText()
    }

    private fun occurrences(source: String, marker: String): Int =
        source.split(marker).size - 1

    @Test
    fun localArchiveOverlayReceivesAutoplayAaAndAdaptPrefsWithWriters() {
        val browser = previewSource("LocalArchiveBrowser.kt")
        // Values reach the overlay (its defaults are true / 1.0f / true,
        // which is exactly the dead-control defect).
        assertTrue(
            "overlay must receive prefs.queueAutoplay",
            browser.contains("queueAutoplay = prefs.queueAutoplay")
        )
        assertTrue(
            "overlay must receive prefs.lyricsTextScale",
            browser.contains("lyricsTextScale = prefs.lyricsTextScale")
        )
        assertTrue(
            "overlay must receive prefs.adaptColorsToArtwork",
            browser.contains("adaptColorsToArtwork = prefs.adaptColorsToArtwork")
        )
        // Writers persist through onPrefsChange, not the default {}.
        assertTrue(
            "Autoplay switch must persist",
            browser.contains("onQueueAutoplayChange") &&
                browser.contains("copy(queueAutoplay =")
        )
        assertTrue(
            "Aa stepper must persist",
            browser.contains("onLyricsTextScaleChange") &&
                browser.contains("copy(lyricsTextScale =")
        )
    }

    @Test
    fun localSingleFilePlayersReceiveAaAdaptAndAutoplayPrefsWithWriters() {
        val screen = previewSource("LocalPreviewScreen.kt")
        // Alt player: all three values.
        assertTrue(
            "Alt player must receive localPrefs.lyricsTextScale",
            screen.contains("lyricsTextScale = localPrefs.lyricsTextScale")
        )
        assertTrue(
            "Alt player must receive localPrefs.adaptColorsToArtwork",
            screen.contains("adaptColorsToArtwork = localPrefs.adaptColorsToArtwork")
        )
        assertTrue(
            "local players must receive localPrefs.queueAutoplay",
            occurrences(screen, "queueAutoplay = localPrefs.queueAutoplay") >= 2
        )
        // Both hosts (Alt + stock MediaPlayer) write Aa and Autoplay back
        // through settingsRepository, so the choice persists.
        assertTrue(
            "Aa writer must persist from both local players",
            occurrences(screen, "copy(lyricsTextScale =") >= 2
        )
        assertTrue(
            "Autoplay writer must persist from both local players",
            occurrences(screen, "copy(queueAutoplay =") >= 2
        )
    }

    @Test
    fun autoplayOffStopsArchiveAdvanceAndOnAdvances() {
        // The overlay's finished-entry path is the consumer: with the
        // threaded pref OFF it must not step to the next entry; ON steps.
        val preview = previewSource("PreviewScreen.kt")
        assertTrue(
            "finishedEntry must gate on queueAutoplay",
            preview.contains("if (queueAutoplay) stepToNextEntry()")
        )
    }

    @Test
    fun aaStepChangesLyricsScaleLiveAndClamps() {
        assertEquals(1.15f, lyricsTextScaleStep(1.0f, +1), 0.0001f)
        assertEquals(0.85f, lyricsTextScaleStep(1.0f, -1), 0.0001f)
        assertEquals(1.3f, lyricsTextScaleStep(1.3f, +1), 0.0001f)
        assertEquals(0.85f, lyricsTextScaleStep(0.85f, -1), 0.0001f)
    }

    @Test
    fun adaptColoursOffIsHonouredByAltPlayer() {
        val alt = previewSource("AltAudioPlayer.kt")
        assertTrue(
            "adapt OFF must skip artwork-derived accent",
            alt.contains("if (!adaptColorsToArtwork)")
        )
    }
}
