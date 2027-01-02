package com.drdisagree.teledrive.presentation

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** vc291: one bound temp auth key shared by lanes (official PFS). */
class Vc291TempKeySourceTest {
    private fun source(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir")).absoluteFile
        while (dir != null) {
            val candidate = File(dir, relative)
            if (candidate.isFile) return candidate.readText()
            dir = dir.parentFile
        }
        error("source not found: $relative")
    }
    private val lib get() = source("native/fastupload/src/lib.rs")
    private val proof get() = source(
        "shared/src/commonMain/kotlin/com/drdisagree/teledrive/" +
            "core/transfer/FastUploadProof.kt"
    )

    @Test
    fun tempKeyGeneratedAndBound() {
        assertTrue(lib.contains("generate_temp_auth_key"))
        assertTrue(lib.contains("auth.bindTempAuthKey"))
        assertTrue(lib.contains("bind_auth_key_inner"))
        assertTrue(lib.contains("TEMP_KEY_EXPIRES_IN: i32 = 24 * 60 * 60"))
        assertTrue(lib.contains("create_bound_temp_auth_key"))
    }

    @Test
    fun lanesNeverUsePermanentKey() {
        assertTrue(lib.contains("temp_auth_key: [u8; 256]"))
        assertTrue(lib.contains("ctx.temp_auth_key"))
        assertFalse(lib.contains("ctx.auth_key"))
        // Marker names temp key truthfully.
        assertTrue(lib.contains("\"main-temp\""))
        assertTrue(proof.contains("main-temp"))
        assertTrue(proof.contains("temp key"))
        assertTrue(proof.contains("native-temp-key-bind"))
    }

    @Test
    fun versionIsVc291() {
        val gradle = source("android/build.gradle.kts")
        assertTrue(gradle.contains("versionCode = 293"))
        assertTrue(gradle.contains("1.5.0-vc293"))
    }
}
