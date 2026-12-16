package com.drdisagree.teledrive.data.repository

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * vc240 item 7: prune eligibility. Only a complete full scan may prune;
 * incremental and cap/flood-truncated scans are partial.
 */
class SyncPartialTest {

    @Test
    fun completeFullScanMayPrune() {
        assertFalse(syncIsPartial(incremental = false, scanComplete = true))
    }

    @Test
    fun truncatedFullScanIsPartial() {
        assertTrue(syncIsPartial(incremental = false, scanComplete = false))
    }

    @Test
    fun incrementalScanIsAlwaysPartial() {
        assertTrue(syncIsPartial(incremental = true, scanComplete = true))
        assertTrue(syncIsPartial(incremental = true, scanComplete = false))
    }
}
