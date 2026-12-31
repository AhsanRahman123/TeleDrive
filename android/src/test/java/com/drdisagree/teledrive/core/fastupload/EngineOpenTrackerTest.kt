package com.drdisagree.teledrive.core.fastupload

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc284 guardian D1: a second concurrent large upload (or
 * toggle off/on during an upload) must not reopen the
 * native engine for the session it is already open for —
 * nativeOpen replaces the Rust engine and quits its pool
 * under running lanes. Wipe/close resets, so the next
 * session opens for real.
 */
class EngineOpenTrackerTest {

    @Test
    fun `second open for same bound session is a no-op`() {
        val tracker = EngineOpenTracker()
        assertFalse(tracker.isOpenFor(42L))
        tracker.markOpen(42L)
        // Second concurrent ensureEnabled / toggle re-on.
        assertTrue(tracker.isOpenFor(42L))
    }

    @Test
    fun `different bound session is not covered`() {
        val tracker = EngineOpenTracker()
        tracker.markOpen(42L)
        assertFalse(tracker.isOpenFor(43L))
    }

    @Test
    fun `wipe close resets so fresh session opens`() {
        val tracker = EngineOpenTracker()
        tracker.markOpen(42L)
        tracker.markClosed()
        assertFalse(tracker.isOpenFor(42L))
        tracker.markOpen(42L)
        assertTrue(tracker.isOpenFor(42L))
    }
}
