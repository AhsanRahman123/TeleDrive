package com.drdisagree.teledrive.presentation.preview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** vc189 Notes 3/24/25 pure-logic pins (mirrors the standalone kotlinc harness). */
class PlayerDoubleTapAndMain10Test {

    @Test fun zoneBoundariesExact() {
        assertEquals(DoubleTapZone.LEFT, doubleTapZone(0.299))
        assertEquals(DoubleTapZone.CENTRE, doubleTapZone(0.30))
        assertEquals(DoubleTapZone.CENTRE, doubleTapZone(0.70))
        assertEquals(DoubleTapZone.RIGHT, doubleTapZone(0.701))
        assertEquals(DoubleTapZone.LEFT, doubleTapZone(0.0))
        assertEquals(DoubleTapZone.CENTRE, doubleTapZone(0.5))
        assertEquals(DoubleTapZone.RIGHT, doubleTapZone(1.0))
    }

    @Test fun intervalParsing() {
        assertEquals(5, parseDoubleTapSeekSeconds("5"))
        assertEquals(1, parseDoubleTapSeekSeconds("1"))
        assertEquals(999, parseDoubleTapSeekSeconds("999")) // no preset ceiling
        assertNull(parseDoubleTapSeekSeconds("0"))
        assertNull(parseDoubleTapSeekSeconds("-3"))
        assertNull(parseDoubleTapSeekSeconds("abc"))
        assertEquals(1, sanitizeDoubleTapSeekSeconds(0))
        assertTrue(DOUBLE_TAP_SEEK_PRESETS.containsAll(listOf(5, 10)))
    }

    @Test fun main10Detection() {
        assertTrue(isMain10Hevc("hvc1.2.4.L120.B0"))
        assertTrue(isMain10Hevc("hev1.2.4.L120.B0"))
        assertFalse(isMain10Hevc("hvc1.1.6.L120.B0"))
        assertFalse(isMain10Hevc(null))
        assertFalse(isMain10Hevc("avc1.640028"))
        assertTrue(isMain10Hevc(null, "video/hevc", COLOR_TRANSFER_ST2084))
        assertTrue(isMain10Hevc("hvc1.1.6.L120", "video/hevc", COLOR_TRANSFER_HLG))
        assertFalse(isMain10Hevc("avc1.640028", "video/avc", COLOR_TRANSFER_ST2084))
    }

    @Test fun softwareFirstOrdering() {
        val infos = listOf(
            DecoderCandidate("c2.vendor.hevc", false),
            DecoderCandidate("c2.android.hevc.decoder", true),
            DecoderCandidate("OMX.vendor2", false)
        )
        val ordered = orderDecodersForMain10(infos)
        assertEquals("c2.android.hevc.decoder", ordered.first().name)
        assertEquals(listOf("c2.vendor.hevc", "OMX.vendor2"), ordered.drop(1).map { it.name })
        assertTrue(isSoftwareDecoderName("c2.android.hevc.decoder"))
        assertTrue(isSoftwareDecoderName("OMX.google.hevc.decoder"))
        assertFalse(isSoftwareDecoderName("c2.qti.hevc.decoder"))
    }

    @Test fun watchdogStateMachine() {
        val w = FirstFrameWatchdog()
        assertEquals(WatchdogAction.REBUILD_SOFTWARE, w.onTimeout())
        assertEquals(WatchdogAction.SHOW_CODEC_ERROR, w.onTimeout())
        val w2 = FirstFrameWatchdog()
        w2.onFirstFrame()
        assertEquals(WatchdogAction.NONE, w2.onTimeout())
    }
}
