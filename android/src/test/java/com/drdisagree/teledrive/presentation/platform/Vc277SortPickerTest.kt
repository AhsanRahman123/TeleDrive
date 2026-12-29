package com.drdisagree.teledrive.presentation.platform

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc277 SORT (Notes 25/81/82, vc276 FAIL): with Show hidden off the
 * picker must not list hidden/system folders — including the Android
 * system folder and LOST.DIR, which carry no dot/dollar prefix.
 * His real folders stay listed.
 */
class Vc277SortPickerTest {

    @Test
    fun `picker hides android system folders when show hidden is off`() {
        for (name in listOf("Android", "android", "LOST.DIR", "lost.dir")) {
            assertTrue(name, isUploadPickerHidden(File("/storage/emulated/0/$name")))
        }
    }

    @Test
    fun `picker still lists his real folders`() {
        for (name in listOf("Download", "DCIM", "Movies", "Documents", "Android-notes")) {
            assertFalse(name, isUploadPickerHidden(File("/storage/emulated/0/$name")))
        }
    }
}
