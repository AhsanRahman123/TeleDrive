package com.drdisagree.teledrive.presentation.preview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc191 S14 — profile-aware HEVC Main-10 selection + PlayerPlayback log
 * formatting. The three mandated capability scenarios:
 *  hw 8-bit only -> software Main-10; hw Main-10 -> hardware;
 *  no Main-10 anywhere -> honest error route.
 */
class HevcMain10SelectionTest {

    private val hw8Bit = DecoderCandidate("c2.unisoc.hevc.decoder", isSoftware = false, supportsMain10 = false)
    private val hwMain10 = DecoderCandidate("c2.unisoc.hevc.decoder", isSoftware = false, supportsMain10 = true)
    private val swMain10 = DecoderCandidate("c2.android.hevc.decoder", isSoftware = true, supportsMain10 = true)
    private val sw8Bit = DecoderCandidate("OMX.google.hevc.decoder", isSoftware = true, supportsMain10 = false)

    @Test fun hardwareEightBitOnlyChoosesSoftwareMain10() {
        val inventory = listOf(hw8Bit, swMain10)
        assertEquals(
            HevcPlaybackRoute.SOFTWARE_MAIN10,
            decideHevcRoute(isMain10 = true, candidates = inventory)
        )
        assertEquals(swMain10, selectedDecoderForRoute(HevcPlaybackRoute.SOFTWARE_MAIN10, inventory))
        // Selector list: the verified software decoder ONLY — the 8-bit
        // hardware decoder is not offered for Main-10 content again.
        assertEquals(listOf(swMain10), orderDecodersForRoute(inventory, HevcPlaybackRoute.SOFTWARE_MAIN10))
    }

    @Test fun hardwareMain10PresentChoosesHardware() {
        val inventory = listOf(hwMain10, swMain10)
        assertEquals(
            HevcPlaybackRoute.HARDWARE_MAIN10,
            decideHevcRoute(isMain10 = true, candidates = inventory)
        )
        assertEquals(hwMain10, selectedDecoderForRoute(HevcPlaybackRoute.HARDWARE_MAIN10, inventory))
        assertEquals(
            listOf(hwMain10, swMain10),
            orderDecodersForRoute(inventory, HevcPlaybackRoute.HARDWARE_MAIN10)
        )
    }

    @Test fun noMain10AnywhereIsTheHonestErrorRoute() {
        val inventory = listOf(hw8Bit, sw8Bit)
        assertEquals(
            HevcPlaybackRoute.NO_MAIN10_DECODER,
            decideHevcRoute(isMain10 = true, candidates = inventory)
        )
        assertNull(selectedDecoderForRoute(HevcPlaybackRoute.NO_MAIN10_DECODER, inventory))
        assertEquals(
            HevcPlaybackRoute.NO_MAIN10_DECODER,
            decideHevcRoute(isMain10 = true, candidates = emptyList())
        )
    }

    @Test fun nonMain10ContentKeepsDefaultRoute() {
        assertEquals(
            HevcPlaybackRoute.DEFAULT,
            decideHevcRoute(isMain10 = false, candidates = listOf(hw8Bit, swMain10))
        )
        val inventory = listOf(hw8Bit, swMain10)
        assertEquals(inventory, orderDecodersForRoute(inventory, HevcPlaybackRoute.DEFAULT))
    }

    @Test fun forcedSoftwareSkipsLyingHardware() {
        // Watchdog case: hardware advertised Main 10 but rendered no frame.
        val inventory = listOf(hwMain10, swMain10)
        assertEquals(
            HevcPlaybackRoute.SOFTWARE_MAIN10,
            decideHevcRoute(isMain10 = true, candidates = inventory, forceSoftware = true)
        )
        // Forced software with no software Main-10 is the honest end.
        assertEquals(
            HevcPlaybackRoute.NO_MAIN10_DECODER,
            decideHevcRoute(isMain10 = true, candidates = listOf(hwMain10), forceSoftware = true)
        )
    }

    @Test fun sdrMain10DetectedFromPlatformProfile() {
        // vc189 missed exactly this: SDR (no HDR transfer), no codecs string,
        // but the platform probe reports a Main 10 profile.
        assertTrue(
            isMain10Hevc(
                codecs = null, mimeType = "video/hevc",
                colorTransfer = 3 /* SDR */, profileIsMain10 = true
            )
        )
        assertFalse(
            isMain10Hevc(
                codecs = null, mimeType = "video/hevc",
                colorTransfer = 3, profileIsMain10 = false
            )
        )
        assertFalse(
            isMain10Hevc(
                codecs = null, mimeType = "video/avc",
                colorTransfer = 3, profileIsMain10 = true
            )
        )
    }

    @Test fun playbackLogLinesCarryDecoderFormatAndChain() {
        val attempt = PlayerPlaybackLog.attemptLine(
            "streamed", HevcPlaybackRoute.SOFTWARE_MAIN10, listOf(hw8Bit, swMain10)
        )
        assertTrue(attempt.contains("c2.android.hevc.decoder"))
        assertTrue(attempt.contains("main10=yes"))
        assertTrue(attempt.contains("route=SOFTWARE_MAIN10"))

        val track = PlayerPlaybackLog.trackLine(
            codecs = "hvc1.2.4.L120.B0", mimeType = "video/hevc",
            colorTransfer = 3, width = 1280, height = 720, isMain10 = true
        )
        assertTrue(track.contains("profile=Main10"))
        assertTrue(track.contains("bitDepth=10"))
        assertTrue(track.contains("size=1280x720"))

        val decoder = PlayerPlaybackLog.decoderLine("c2.android.hevc.decoder", swMain10)
        assertTrue(decoder.contains("kind=software"))
        assertTrue(decoder.contains("main10Capable=true"))

        val boom = IllegalStateException("renderer failed", RuntimeException("codec configure failed"))
        val error = PlayerPlaybackLog.errorLine(4003, "ERROR_CODE_DECODING_FAILED", boom)
        assertTrue(error.contains("IllegalStateException: renderer failed"))
        assertTrue(error.contains("RuntimeException: codec configure failed"))
        assertEquals("PlayerPlayback", PlayerPlaybackLog.TAG)
    }
}
