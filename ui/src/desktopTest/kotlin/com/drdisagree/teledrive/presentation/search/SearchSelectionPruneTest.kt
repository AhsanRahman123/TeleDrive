package com.drdisagree.teledrive.presentation.search

import org.junit.Assert.assertEquals
import org.junit.Test

/** vc240 item 1: actions may only ever see ids still in the visible results. */
class SearchSelectionPruneTest {
    @Test
    fun `hidden selected ids are pruned`() {
        assertEquals(
            setOf("b"),
            visibleSelectionIds(setOf("a", "b", "c"), listOf("b", "d"))
        )
    }

    @Test
    fun `empty results prune everything`() {
        assertEquals(emptySet<String>(), visibleSelectionIds(setOf("a"), emptyList()))
    }
}
