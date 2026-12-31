package com.drdisagree.teledrive.core.fastupload

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc283 guardian D2: disableAndLogout/wipeSession must win
 * against an in-flight persistSession/saveResume. A writer
 * captured before the wipe is a no-op after it; a writer
 * captured after (fresh enable) still writes.
 */
class SessionGenerationGuardTest {

    @Test
    fun `stale persist after wipe does not resurrect session`() {
        val guard = SessionGenerationGuard()
        val store = mutableMapOf<String, String>()
        // Upload in flight captures generation, then logout wipes.
        val inFlight = guard.current()
        guard.invalidateAndRun { store.clear() }
        val wrote = guard.runIfCurrent(inFlight) {
            store["session"] = "resurrected-blob"
        }
        assertFalse(wrote)
        assertTrue(store.isEmpty())
    }

    @Test
    fun `stale saveResume after logout invalidate is no-op`() {
        val guard = SessionGenerationGuard()
        val resume = mutableMapOf<String, String>()
        val inFlight = guard.current()
        // disableAndLogout invalidates before its retries.
        guard.invalidate()
        assertFalse(
            guard.runIfCurrent(inFlight) {
                resume["k"] = "stale-resume"
            }
        )
        assertTrue(resume.isEmpty())
    }

    @Test
    fun `fresh generation after wipe writes normally`() {
        val guard = SessionGenerationGuard()
        val store = mutableMapOf<String, String>()
        val afterWipe = guard.invalidateAndRun { store.clear() }
        assertEquals(afterWipe, guard.current())
        assertTrue(
            guard.runIfCurrent(afterWipe) {
                store["session"] = "fresh-blob"
            }
        )
        assertEquals("fresh-blob", store["session"])
    }
}
