package com.drdisagree.teledrive.presentation
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
class Vc295TelegraphRouteSourceTest {
    private fun read(path: String): String {
        var dir: File? = File(System.getProperty("user.dir"))
        while (dir != null) { val f = File(dir, path); if (f.exists()) return f.readText(); dir = dir.parentFile }
        error("not found $path")
    }
    @Test fun telegraphPremiumRouteParity() {
        val client = read("android/src/main/java/com/drdisagree/teledrive/core/telegram/TdLibTelegramClient.kt")
        assertTrue(client.contains("manager.tryUpload"))
        val mgr = read("android/src/main/java/com/drdisagree/teledrive/core/fastupload/FastUploadManager.kt")
        assertTrue(mgr.contains("val requestedLanes = 8"))
        assertTrue(mgr.contains("longVersionCode"))
        assertTrue(mgr.contains("initParams()"))
        val lib = read("native/fastupload/src/lib.rs")
        assertTrue(lib.contains("params: init_params_value(init_params)"))
        assertTrue(lib.contains("lang_pack: \"android\""))
        assertTrue(lib.contains("TEMP_KEY_CACHE"))
        assertFalse(lib.split("fn enqueue_part")[1].split("fn ")[0].contains("InvokeWithoutUpdates"))
        val gradle = read("android/build.gradle.kts")
        assertTrue(gradle.contains("versionCode = 295"))
        assertTrue(gradle.contains("1.5.0-vc295"))
    }
}
