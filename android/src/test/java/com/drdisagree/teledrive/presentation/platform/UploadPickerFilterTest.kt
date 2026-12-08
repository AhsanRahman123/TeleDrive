package com.drdisagree.teledrive.presentation.platform

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc224 item 4 — the upload picker's APK filter. The predicate is the
 * picker's own [matchesUploadPickerFilter]; the classification is the
 * app's own (MimeTypes.isApk: a file whose name ends in .apk).
 */
class UploadPickerFilterTest {

    private fun entry(name: String, isDirectory: Boolean = false) = UploadPickerEntry(
        file = File("/storage/emulated/0/Download/$name"),
        isDirectory = isDirectory,
        size = 1_000,
        modified = 1_000
    )

    @Test
    fun `APKs filter lists apk files only`() {
        assertTrue(matchesUploadPickerFilter(entry("teledrive.apk"), UploadPickerFilter.APKS))
        assertTrue(matchesUploadPickerFilter(entry("App.APK"), UploadPickerFilter.APKS))
        assertFalse(matchesUploadPickerFilter(entry("photo.jpg"), UploadPickerFilter.APKS))
        assertFalse(matchesUploadPickerFilter(entry("backup.zip"), UploadPickerFilter.APKS))
        assertFalse(matchesUploadPickerFilter(entry("notes.pdf"), UploadPickerFilter.APKS))
        assertFalse(matchesUploadPickerFilter(entry("song.mp3"), UploadPickerFilter.APKS))
        assertFalse(matchesUploadPickerFilter(entry("apps.apk", isDirectory = true), UploadPickerFilter.FILES))
    }

    @Test
    fun `apk stays in All and Files, and does not move into Archives`() {
        val apk = entry("teledrive.apk")
        assertTrue(matchesUploadPickerFilter(apk, UploadPickerFilter.ALL))
        assertTrue(matchesUploadPickerFilter(apk, UploadPickerFilter.FILES))
        // Archives is an extension list (zip/7z/rar/...) that has never
        // included apk, even though an apk is a zip container.
        assertFalse(matchesUploadPickerFilter(apk, UploadPickerFilter.ARCHIVES))
        assertTrue(matchesUploadPickerFilter(entry("backup.zip"), UploadPickerFilter.ARCHIVES))
    }

    @Test
    fun `Other is the complement of the named sets, apk included`() {
        // Before vc224, .apk fell into Other because it was in no named
        // set. With APKS named, Other (defined as the complement of all
        // named sets) excludes it — the same rule every other type
        // follows. It does not vanish: All and Files above still list it.
        assertFalse(matchesUploadPickerFilter(entry("teledrive.apk"), UploadPickerFilter.OTHER))
        assertTrue(matchesUploadPickerFilter(entry("mystery.xyz"), UploadPickerFilter.OTHER))
        assertFalse(matchesUploadPickerFilter(entry("photo.jpg"), UploadPickerFilter.OTHER))
    }
}
