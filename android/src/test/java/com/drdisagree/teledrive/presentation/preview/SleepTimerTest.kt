package com.drdisagree.teledrive.presentation.preview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** vc191 Note 17 pure-logic pins: custom sleep-timer minutes parsing/conversion. */
class SleepTimerTest {

    @Test fun customParsingValid() {
        assertEquals(1, parseSleepTimerMinutes("1"))
        assertEquals(7, parseSleepTimerMinutes("7"))
        assertEquals(45, parseSleepTimerMinutes("45"))
        assertEquals(200, parseSleepTimerMinutes("200")) // beyond the largest preset
        assertEquals(MAX_SLEEP_TIMER_MINUTES, parseSleepTimerMinutes("1440")) // 24 h ceiling itself
        assertEquals(30, parseSleepTimerMinutes(" 30 ")) // surrounding whitespace tolerated
    }

    @Test fun customParsingInvalid() {
        assertNull(parseSleepTimerMinutes("0")) // must be positive
        assertNull(parseSleepTimerMinutes("-15"))
        assertNull(parseSleepTimerMinutes("1441")) // one past the 24 h ceiling
        assertNull(parseSleepTimerMinutes("100000"))
        assertNull(parseSleepTimerMinutes(""))
        assertNull(parseSleepTimerMinutes("abc"))
        assertNull(parseSleepTimerMinutes("1.5")) // whole minutes only
        assertNull(parseSleepTimerMinutes("99999999999999999999")) // overflow is invalid, not a crash
    }

    @Test fun deadlineConversion() {
        assertEquals(1_900_000L, sleepTimerDeadlineFor(1_000_000L, 15))
        assertEquals(60_000L, sleepTimerDeadlineFor(0L, 1))
        assertEquals(86_400_000L, sleepTimerDeadlineFor(0L, MAX_SLEEP_TIMER_MINUTES))
    }

    @Test fun presetsUnchanged() {
        assertEquals(listOf(15, 30, 45, 60, 90, 120), SLEEP_TIMER_PRESET_MINUTES)
        assertTrue(SLEEP_TIMER_PRESET_MINUTES.all { parseSleepTimerMinutes(it.toString()) == it })
    }
}
