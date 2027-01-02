package com.drdisagree.teledrive.presentation

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc288 wiring guards: Pranto's vc287 phone test read "no fast
 * upload server was offered for this account" — his home DC
 * offers no media-only endpoint and the native filter failed
 * closed. Official clients upload over main endpoints
 * (media-only is a download preference), so main endpoints
 * carry the lanes and the marker/DONE name the tier used.
 */
class Vc288EndpointFallbackSourceTest {

    private fun source(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir")).absoluteFile
        while (dir != null) {
            val candidate = File(dir, relative)
            if (candidate.isFile) return candidate.readText()
            dir = dir.parentFile
        }
        error("source not found walking up from user.dir: $relative")
    }

    private val lib get() = source("native/fastupload/src/lib.rs")
    private val proof get() = source(
        "shared/src/commonMain/kotlin/com/drdisagree/teledrive/" +
            "core/transfer/FastUploadProof.kt"
    )
    private val manager get() = source(
        "android/src/main/java/com/drdisagree/teledrive/core/" +
            "fastupload/FastUploadManager.kt"
    )

    @Test
    fun mainEndpointsFirstNeverFailClosedOnMediaOnly() {
        assertTrue(lib.contains("fn select_upload_endpoints"))
        assertTrue(lib.contains("EndpointKind::MediaOnly"))
        assertTrue(lib.contains("EndpointKind::Main"))
        assertFalse(lib.contains("ERROR:NO_MEDIA_ONLY_ENDPOINT"))
        assertTrue(lib.contains("ERROR:NO_UPLOAD_ENDPOINT"))
        // Unusable options stay excluded in both tiers.
        assertTrue(lib.contains("!o.tcpo_only"))
        assertTrue(lib.contains("Ipv6Addr")) // vc289: IPv6 parsed, not excluded
        assertTrue(lib.contains("!o.cdn"))
        assertTrue(lib.contains("o.secret.is_none()"))
    }

    @Test
    fun endpointKindNamedInMarkerAndDone() {
        assertTrue(lib.contains("endpoint_kind.temp_str()"))
        assertTrue(proof.contains("endpointKind"))
        assertTrue(proof.contains("\"main server\"") ||
            proof.contains("main server"))
        assertTrue(manager.contains("endpointKind=\$endpointKind"))
        assertTrue(manager.contains("endpointKind=\${done.endpointKind}"))
        assertTrue(proof.contains("\"native-no-upload-endpoint\""))
    }

    @Test
    fun versionIsVc290() {
        val gradle = source("android/build.gradle.kts")
        assertTrue(gradle.contains("versionCode = 293"))
        assertTrue(gradle.contains("1.5.0-vc293"))
    }
}
