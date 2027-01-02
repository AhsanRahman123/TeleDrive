package com.drdisagree.teledrive.presentation
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
class Vc294MainSessionSourceTest {
    private fun read(path: String): String {
        var dir: File? = File(System.getProperty("user.dir"))
        while (dir != null) { val f = File(dir, path); if (f.exists()) return f.readText(); dir = dir.parentFile }
        error("not found $path")
    }
    @Test fun mainSessionRouteAndLanesNotEngaged() {
        val c = read("android/src/main/java/com/drdisagree/teledrive/core/telegram/TdLibTelegramClient.kt")
        assertTrue(c.contains("manager.tryUpload")) // vc295 lanes re-engaged
        assertFalse(c.contains("ROUTE_MAIN_SESSION"))
        val proof = read("shared/src/commonMain/kotlin/com/drdisagree/teledrive/core/transfer/FastUploadProof.kt")
        assertTrue(proof.contains("Main session upload"))
        val gradle = read("android/build.gradle.kts")
        assertTrue(gradle.contains("versionCode = 295"))
        assertTrue(gradle.contains("1.5.0-vc295"))
    }
}
