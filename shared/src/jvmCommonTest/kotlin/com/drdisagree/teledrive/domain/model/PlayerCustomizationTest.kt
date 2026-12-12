package com.drdisagree.teledrive.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** vc235 items 7/8: top-row codec, custom-colour codec, contrast guard. */
class PlayerCustomizationTest {

    @Test fun blankTopRowIsItem7Default() {
        assertEquals(PlayerTopRowCodec.DEFAULT, PlayerTopRowCodec.parse(""))
        assertEquals(
            listOf(
                PlayerTopRowButton.SPEED,
                PlayerTopRowButton.AUDIO_TRACK,
                PlayerTopRowButton.SUBTITLES,
                PlayerTopRowButton.FIT,
                PlayerTopRowButton.SHUFFLE,
                PlayerTopRowButton.REPEAT_ALL,
                PlayerTopRowButton.REPEAT_ONE,
                PlayerTopRowButton.SLEEP_TIMER,
                PlayerTopRowButton.PIP,
                PlayerTopRowButton.LOCK,
                PlayerTopRowButton.MORE
            ),
            PlayerTopRowCodec.DEFAULT
        )
    }

    @Test fun topRowRoundTripDropsUnknownAndDupes() {
        val parsed = PlayerTopRowCodec.parse("MORE,SPEED,MORE,NOPE,LOCK")
        assertEquals(
            listOf(PlayerTopRowButton.MORE, PlayerTopRowButton.SPEED, PlayerTopRowButton.LOCK),
            parsed
        )
        assertEquals("MORE,SPEED,LOCK", PlayerTopRowCodec.serialize(parsed))
        assertEquals(parsed, PlayerTopRowCodec.parse(PlayerTopRowCodec.serialize(parsed)))
    }

    @Test fun topRowToggleAndMoveAreTwoWay() {
        val start = PlayerTopRowCodec.DEFAULT
        val unpinned = PlayerTopRowCodec.toggle(start, PlayerTopRowButton.MORE)
        assertFalse(PlayerTopRowButton.MORE in unpinned)
        val repinned = PlayerTopRowCodec.toggle(unpinned, PlayerTopRowButton.MORE)
        assertTrue(PlayerTopRowButton.MORE in repinned)
        val moved = PlayerTopRowCodec.move(start, PlayerTopRowButton.SPEED, +1)
        assertEquals(PlayerTopRowButton.AUDIO_TRACK, moved[0])
        assertEquals(PlayerTopRowButton.SPEED, moved[1])
        // Ends are stable, never wrap or drop.
        assertEquals(start, PlayerTopRowCodec.move(start, PlayerTopRowButton.SPEED, -1))
        assertEquals(start, PlayerTopRowCodec.move(start, PlayerTopRowButton.MORE, +1))
    }

    @Test fun customColorsRoundTripAndReset() {
        val stored = PlayerCustomColorsCodec.withValue("", "dark.accent", 0xFF1E7A46L)
        val stored2 = PlayerCustomColorsCodec.withValue(
            stored,
            PlayerCustomColorsCodec.buttonKey(PlayerTopRowButton.SPEED, active = true),
            0xFFB3261EL
        )
        val parsed = PlayerCustomColorsCodec.parse(stored2)
        assertEquals(0xFF1E7A46L, parsed["dark.accent"])
        assertEquals(0xFFB3261EL, parsed["buttonActive.SPEED"])
        val reset = PlayerCustomColorsCodec.withValue(stored2, "dark.accent", null)
        assertFalse("dark.accent" in PlayerCustomColorsCodec.parse(reset))
        assertEquals(emptyMap<String, Long>(), PlayerCustomColorsCodec.parse(""))
        assertEquals(emptyMap<String, Long>(), PlayerCustomColorsCodec.parse("garbage"))
    }

    @Test fun readableGuardSubstitutesOnlyWhenNeeded() {
        // White on black already reads: kept.
        assertEquals(ARGB_WHITE, ensureReadableArgb(ARGB_WHITE, ARGB_BLACK))
        // White on white: substituted with black.
        assertEquals(ARGB_BLACK, ensureReadableArgb(ARGB_WHITE, ARGB_WHITE))
        assertEquals(ARGB_WHITE, readableGlyphArgb(ARGB_BLACK))
        assertEquals(ARGB_BLACK, readableGlyphArgb(ARGB_WHITE))
    }

    @Test fun glyphReadsOnAnySceneNeedsBothExtremes() {
        // Strong dark glass: white reads over white and black scenes.
        assertTrue(glyphReadsOnAnyScene(ARGB_WHITE, 0xB3000000L))
        // Weak glass (the old 0.14 alpha): white fails over a white scene.
        assertFalse(glyphReadsOnAnyScene(ARGB_WHITE, 0x24000000L))
        // Strong light glass: black reads both ways.
        assertTrue(glyphReadsOnAnyScene(ARGB_BLACK, 0xB3FFFFFFL))
    }
}
