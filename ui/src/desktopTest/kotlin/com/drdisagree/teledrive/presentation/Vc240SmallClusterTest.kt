package com.drdisagree.teledrive.presentation

import com.drdisagree.teledrive.presentation.common.Formatters
import com.drdisagree.teledrive.presentation.gallery.galleryDateInputInvalid
import com.drdisagree.teledrive.presentation.gallery.gallerySizeInputInvalid
import com.drdisagree.teledrive.presentation.gallery.galleryTabScrollTarget
import com.drdisagree.teledrive.presentation.preview.readBoundedBytes
import java.io.ByteArrayInputStream
import java.io.IOException
import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue

/** vc240 items 15-17 + parked DOCX/EPUB bound: pure-logic checks. */
class Vc240SmallClusterTest {

    @Test
    fun percentNeverRoundsUpTo100Early() {
        assertEquals("99%", Formatters.percent(0.996f))
        assertEquals("99%", Formatters.percent(0.999f))
        assertEquals("100%", Formatters.percent(1f))
        assertEquals("0%", Formatters.percent(0f))
        assertEquals("50%", Formatters.percent(0.5f))
    }

    @Test
    fun galleryFilterValidators() {
        assertFalse(gallerySizeInputInvalid(""))
        assertFalse(gallerySizeInputInvalid(" 12 "))
        assertTrue(gallerySizeInputInvalid("abc"))
        assertTrue(gallerySizeInputInvalid("-1"))
        assertTrue(gallerySizeInputInvalid("1.5"))
        assertFalse(galleryDateInputInvalid(""))
        assertFalse(galleryDateInputInvalid("2026-12-16"))
        assertTrue(galleryDateInputInvalid("16/12/2026"))
        assertTrue(galleryDateInputInvalid("2026-13-01"))
    }

    @Test
    fun galleryTabScrollCentresAndClamps() {
        // 5 segments of 100px, viewport 300, max scroll 200.
        assertEquals(0, galleryTabScrollTarget(0, 100, 300, 200))
        assertEquals(100, galleryTabScrollTarget(2, 100, 300, 200))
        assertEquals(200, galleryTabScrollTarget(4, 100, 300, 200))
        assertNull(galleryTabScrollTarget(4, 100, 0, 200))
        assertNull(galleryTabScrollTarget(4, 100, 500, 0))
    }

    @Test
    fun boundedEntryReadRefusesOversize() {
        val small = ByteArrayInputStream(ByteArray(10) { 1 })
        assertEquals(10, small.readBoundedBytes(maxBytes = 16).size)
        val big = ByteArrayInputStream(ByteArray(100) { 1 })
        try {
            big.readBoundedBytes(maxBytes = 16)
            org.junit.Assert.fail("expected IOException")
        } catch (expected: IOException) {
            // bounded read refused the oversize entry
        }
    }
}
