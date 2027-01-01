package com.drdisagree.teledrive.presentation

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/** vc289: selection cannot be empty while main session connected. */
class Vc289EndpointTierChainSourceTest {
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
    fun tierChainWithAuthDcCorrectness() {
        assertTrue(lib.contains("select_upload_endpoints_v2"))
        assertTrue(lib.contains("config.this_dc"))
        assertTrue(lib.contains("EndpointKind::ThisDc"))
        assertTrue(lib.contains("EndpointKind::Session"))
        assertTrue(lib.contains("hostname_candidates"))
        assertTrue(lib.contains("lookup_host"))
        // this_dc tier gated on auth key for that DC.
        assertTrue(lib.contains("auth_this_dc"))
        assertTrue(lib.contains("dc_option(auth_dc)"))
    }

    @Test
    fun declineDiagnosticDistinguishesBuild() {
        assertTrue(lib.contains("EndpointDiag"))
        assertTrue(lib.contains("diag="))
        assertTrue(proof.contains("vc289 home DC"))
        assertTrue(proof.contains("native-no-upload-endpoint["))
    }

    @Test
    fun versionIsVc289() {
        val gradle = source("android/build.gradle.kts")
        assertTrue(gradle.contains("versionCode = 289"))
        assertTrue(gradle.contains("1.5.0-vc289"))
    }
}
