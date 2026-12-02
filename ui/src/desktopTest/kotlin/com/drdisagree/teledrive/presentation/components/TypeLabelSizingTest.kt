package com.drdisagree.teledrive.presentation.components

import org.junit.Test
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue

/** vc189 Note 18: the shared type-label sizing rule for every layout. */
class TypeLabelSizingTest {

    @Test
    fun `slots under 40 dp carry no label`() {
        assertNull(typeLabelFontSizeSp(0f))
        assertNull(typeLabelFontSizeSp(38f)) // the compact list thumb
        assertNull(typeLabelFontSizeSp(39.9f))
    }

    @Test
    fun `the label grows with the slot`() {
        val small = typeLabelFontSizeSp(40f)!!
        val list = typeLabelFontSizeSp(56f)!!
        val big = typeLabelFontSizeSp(80f)!!
        val grid = typeLabelFontSizeSp(112f)!!
        assertTrue(small < list && list < big && big < grid)
    }

    @Test
    fun `known slots land on the expected sizes`() {
        assertEquals(12f, typeLabelFontSizeSp(40f)) // in-zip Small slot, was 8 sp
        assertEquals(12.32f, typeLabelFontSizeSp(56f)!!, 0.001f) // list / in-zip Medium
        assertEquals(17.6f, typeLabelFontSizeSp(80f)!!, 0.001f) // prominent list / in-zip Big
        assertEquals(12f, typeLabelFontSizeSp(44f)) // transfer row slot, was 9 sp
    }

    @Test
    fun `the label is clamped so huge tiles stay in proportion`() {
        assertEquals(22f, typeLabelFontSizeSp(100f))
        assertEquals(22f, typeLabelFontSizeSp(400f))
    }

    @Test
    fun `the icon scales with the slot and is clamped`() {
        assertEquals(16f, typePlaceholderIconSizeDp(40f))
        assertEquals(28f, typePlaceholderIconSizeDp(80f), 0.001f)
        assertEquals(40f, typePlaceholderIconSizeDp(200f))
        assertTrue(typePlaceholderIconSizeDp(56f) < typePlaceholderIconSizeDp(112f))
    }

    @Test
    fun `icon plus label fits inside its slot`() {
        // Rough line height 1.4x the font plus chip padding ~0.24x the font.
        for (slot in listOf(40f, 44f, 56f, 80f, 112f, 160f)) {
            val label = typeLabelFontSizeSp(slot)!!
            val total = typePlaceholderIconSizeDp(slot) + label * 1.64f
            assertTrue("slot $slot: placeholder $total overflows", total <= slot)
        }
    }
}
