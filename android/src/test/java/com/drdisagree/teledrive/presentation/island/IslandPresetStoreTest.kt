package com.drdisagree.teledrive.presentation.island

import java.io.File
import java.nio.file.Files
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** vc279 Note 63: multiple named island preset files. */
class IslandPresetStoreTest {

    @Test
    fun multiplePresetsSaveListLoadDelete() {
        val dir = Files.createTempDirectory("island-presets").toFile()
        try {
            val store = IslandPresetStore(dir)
            val wide = IslandSettings.DEFAULT.copy(pillWidthDp = 300f)
            val narrow = IslandSettings.DEFAULT.copy(pillWidthDp = 160f)
            assertEquals("Wide", store.save("Wide", wide))
            assertEquals("Narrow", store.save("Narrow", narrow))
            assertEquals(listOf("Narrow", "Wide"), store.list())
            assertEquals(300f, store.load("Wide")!!.pillWidthDp, 0.01f)
            assertEquals(160f, store.load("Narrow")!!.pillWidthDp, 0.01f)
            // Files on disk, one per preset.
            assertTrue(File(dir, "Wide.json").isFile)
            assertTrue(store.delete("Wide"))
            assertEquals(listOf("Narrow"), store.list())
            assertNull(store.load("Wide"))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun unreadableStorageNeverThrows() {
        // Guardian vc279: a preset path that is a plain file
        // (not a directory) must read as absent, never crash.
        val blocker = Files.createTempFile("island-presets", ".bin")
            .toFile()
        try {
            val store = IslandPresetStore(blocker)
            assertEquals(emptyList<String>(), store.list())
            assertNull(store.save("Preset 1", IslandSettings.DEFAULT))
            assertNull(store.load("Preset 1"))
            assertFalse(store.delete("Preset 1"))
            assertEquals("Preset 1", store.nextAutoName())
        } finally {
            blocker.delete()
        }
    }

    @Test
    fun autoNamesAndSanitize() {
        val dir = Files.createTempDirectory("island-presets").toFile()
        try {
            val store = IslandPresetStore(dir)
            assertEquals("Preset 1", store.nextAutoName())
            store.save(store.nextAutoName(), IslandSettings.DEFAULT)
            assertEquals("Preset 2", store.nextAutoName())
            assertEquals("a b", IslandPresetStore.sanitize("a/b"))
            assertEquals("Preset", IslandPresetStore.sanitize("../.."))
            assertFalse(store.load("missing") != null)
        } finally {
            dir.deleteRecursively()
        }
    }
}
