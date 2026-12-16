package com.drdisagree.teledrive.presentation.preview

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc241 fixer blockers 3+4 (pure rules behind the Compose wiring):
 * local archive thumbnails report loaded at parity with remote, and a
 * cancelled local extraction reports saved of total.
 */
class LocalArchiveFixerTest {

    @Test fun localThumbLoadedOnlyWhenReadyAndNotFailed() {
        assertTrue(localArchiveThumbLoaded(ready = true, failed = false))
        assertFalse(localArchiveThumbLoaded(ready = false, failed = false))
        assertFalse(localArchiveThumbLoaded(ready = true, failed = true))
        assertFalse(localArchiveThumbLoaded(ready = false, failed = true))
    }

    @Test fun cancelledExtractionReportsSavedOfTotal() {
        assertEquals(
            "Extraction cancelled. 3 of 10 saved.",
            localExtractionCancelledMessage(saved = 3, total = 10)
        )
        assertEquals(
            "Extraction cancelled. 0 of 1 saved.",
            localExtractionCancelledMessage(saved = 0, total = 1)
        )
        assertEquals(
            "Extraction cancelled. 10 of 10 saved.",
            localExtractionCancelledMessage(saved = 10, total = 10)
        )
    }
}
