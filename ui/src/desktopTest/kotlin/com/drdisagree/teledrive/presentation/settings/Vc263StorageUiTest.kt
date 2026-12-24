package com.drdisagree.teledrive.presentation.settings

import com.drdisagree.teledrive.domain.repository.AppDataBreakdownRow
import com.drdisagree.teledrive.domain.repository.AppDataKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** vc263 storage slice UI rules: honest measuring, expanded breakdown, deferred limit. */
class Vc263StorageUiTest {

    @Test
    fun `explorer partial is measuring so far never headline`() {
        assertEquals(
            ExplorerHeadline.MEASURING,
            explorerHeadline(hasSnapshot = false, complete = true, loading = true)
        )
        assertEquals(
            ExplorerHeadline.PARTIAL_SO_FAR,
            explorerHeadline(hasSnapshot = true, complete = false, loading = true)
        )
        assertEquals(
            ExplorerHeadline.LAST_SCAN,
            explorerHeadline(hasSnapshot = true, complete = true, loading = true)
        )
        assertEquals(
            ExplorerHeadline.LANDED,
            explorerHeadline(hasSnapshot = true, complete = true, loading = false)
        )
    }

    @Test
    fun `breakdown expands when a non-pile row passes 50MB`() {
        assertFalse(
            breakdownExpandedByDefault(
                listOf(AppDataBreakdownRow(AppDataKind.OTHER_CACHE, 1_000_000, 1))
            )
        )
        assertTrue(
            breakdownExpandedByDefault(
                listOf(AppDataBreakdownRow(AppDataKind.LOCAL_COPIES, 2_500_000_000, 9))
            )
        )
    }

    @Test
    fun `android gap significant past five percent or 100MB`() {
        assertFalse(androidStorageGapSignificant(1_050_000_000, 1_040_000_000))
        assertTrue(androidStorageGapSignificant(3_670_000_000, 1_100_000_000))
        assertTrue(androidStorageGapSignificant(10_000_000_000, 9_850_000_000))
    }

    @Test
    fun `deferred text names unfinished count only when deferred`() {
        assertNull(cacheLimitDeferredText(0))
        assertTrue(cacheLimitDeferredText(3)!!.contains("3 unfinished"))
    }
}
