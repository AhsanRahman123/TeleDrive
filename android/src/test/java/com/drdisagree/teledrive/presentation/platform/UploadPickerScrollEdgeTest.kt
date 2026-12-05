package com.drdisagree.teledrive.presentation.platform

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** vc210 Note 9: host tests for the search-results scroll pill visibility rule. */
class UploadPickerScrollEdgeTest {

    @Test
    fun browsingNeverShowsPill() {
        // Unfiltered folder browsing is untouched, however long the folder is.
        assertFalse(uploadPickerScrollPillVisible(false, canScrollBackward = false, canScrollForward = true))
        assertFalse(uploadPickerScrollPillVisible(false, canScrollBackward = true, canScrollForward = true))
        assertFalse(uploadPickerScrollPillVisible(false, canScrollBackward = true, canScrollForward = false))
        assertFalse(uploadPickerScrollPillVisible(false, canScrollBackward = false, canScrollForward = false))
    }

    @Test
    fun resultsFittingOneScreenShowNoPill() {
        // Neither direction can scroll: nothing to jump to.
        assertFalse(uploadPickerScrollPillVisible(true, canScrollBackward = false, canScrollForward = false))
    }

    @Test
    fun resultsAtTopWithMoreBelowShowPill() {
        assertTrue(uploadPickerScrollPillVisible(true, canScrollBackward = false, canScrollForward = true))
    }

    @Test
    fun resultsScrolledToMiddleShowPill() {
        assertTrue(uploadPickerScrollPillVisible(true, canScrollBackward = true, canScrollForward = true))
    }

    @Test
    fun resultsAtBottomShowPill() {
        assertTrue(uploadPickerScrollPillVisible(true, canScrollBackward = true, canScrollForward = false))
    }
}
