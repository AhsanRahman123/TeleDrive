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

    // ---- vc200 Item 11: visible countdown ----

    @Test fun remainingIsDeadlineMinusNowClampedAtZero() {
        assertEquals(90_000L, sleepTimerRemainingMillis(190_000L, 100_000L))
        assertEquals(0L, sleepTimerRemainingMillis(100_000L, 100_000L))
        assertEquals(0L, sleepTimerRemainingMillis(50_000L, 100_000L)) // past deadline
        assertEquals(0L, sleepTimerRemainingMillis(0L, 100_000L)) // unset deadline
    }

    @Test fun remainingFormatsAsMmSsUnderAnHour() {
        assertEquals("0:00", formatSleepTimerRemaining(0L))
        assertEquals("00:01", formatSleepTimerRemaining(1L)) // armed until it fires
        assertEquals("00:01", formatSleepTimerRemaining(999L))
        assertEquals("00:59", formatSleepTimerRemaining(59_000L))
        assertEquals("01:00", formatSleepTimerRemaining(59_500L)) // rounds up, never early
        assertEquals("01:30", formatSleepTimerRemaining(90_000L))
        assertEquals("59:59", formatSleepTimerRemaining(3_599_000L))
    }

    @Test fun remainingFormatsAsHMmSsAtAnHourAndBeyond() {
        assertEquals("1:00:00", formatSleepTimerRemaining(3_600_000L))
        assertEquals("1:02:03", formatSleepTimerRemaining(3_723_000L))
        assertEquals("24:00:00", formatSleepTimerRemaining(86_400_000L))
    }

    @Test fun presetsUnchanged() {
        assertEquals(listOf(15, 30, 45, 60, 90, 120), SLEEP_TIMER_PRESET_MINUTES)
        assertTrue(SLEEP_TIMER_PRESET_MINUTES.all { parseSleepTimerMinutes(it.toString()) == it })
    }
}
