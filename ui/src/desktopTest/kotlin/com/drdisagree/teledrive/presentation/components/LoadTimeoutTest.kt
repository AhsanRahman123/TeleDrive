package com.drdisagree.teledrive.presentation.components

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc260: a first load still empty after [LOAD_TIMEOUT_MS] must swap
 * the endless Opening/Loading spinner for a plain error with Retry
 * (Files/Gallery/Backup/Home all gate on this predicate).
 */
class LoadTimeoutTest {

    @Test
    fun `loading inside the limit is not a failure`() {
        assertFalse(loadTimedOut(loading = true, elapsedMs = 0))
        assertFalse(loadTimedOut(loading = true, elapsedMs = LOAD_TIMEOUT_MS - 1))
    }

    @Test
    fun `loading at or past the limit is a failure`() {
        assertTrue(loadTimedOut(loading = true, elapsedMs = LOAD_TIMEOUT_MS))
        assertTrue(loadTimedOut(loading = true, elapsedMs = LOAD_TIMEOUT_MS * 4))
    }

    @Test
    fun `finished load never reads as timed out`() {
        assertFalse(loadTimedOut(loading = false, elapsedMs = LOAD_TIMEOUT_MS * 4))
    }
}
