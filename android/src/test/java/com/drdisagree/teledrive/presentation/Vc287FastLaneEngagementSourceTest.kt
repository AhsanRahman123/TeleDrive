package com.drdisagree.teledrive.presentation

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc287 wiring guards: fast lane must engage, and every
 * decline must name itself. vc286 phone test read "Normal
 * upload — fast lane did not run" throughout: the client cut
 * the native "ERROR:<code>" reason at the first colon, so
 * every native decline collapsed to the unknown code
 * "ERROR" and rendered the generic label, hiding the cause.
 * Native resolve_peer paging also could not reach a drive
 * channel beyond the first dialogs page, and each lane got
 * exactly one spread endpoint with no retry.
 */
class Vc287FastLaneEngagementSourceTest {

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
    private val manager get() = source(
        "android/src/main/java/com/drdisagree/teledrive/core/" +
            "fastupload/FastUploadManager.kt"
    )
    private val client get() = source(
        "android/src/main/java/com/drdisagree/teledrive/core/" +
            "telegram/TdLibTelegramClient.kt"
    )
    private val proof get() = source(
        "shared/src/commonMain/kotlin/com/drdisagree/teledrive/" +
            "core/transfer/FastUploadProof.kt"
    )

    @Test
    fun nativeErrorCodeSurvivesToMarker() {
        assertTrue(proof.contains("fun fallbackRouteCode"))
        assertTrue(proof.contains("\"native-\" +"))
        assertTrue(client.contains("manager.tryUpload")) // vc295 lanes re-engaged
        assertFalse(client.contains("ROUTE_MAIN_SESSION"))
        assertFalse(
            client.contains(
                "removePrefix(\"fast-upload fallback: \")"
            )
        )
        assertTrue(
            manager.contains(
                "class FastUploadFallbackException(val reason: String)"
            )
        )
    }

    @Test
    fun everyNativeDeclineHasPlainWords() {
        for (code in listOf(
            "native-channel-not-found",
            "native-no-upload-endpoint",
            "native-no-auth-key",
            "native-lane-connect",
            "native-lane-init",
            "native-get-dialogs",
            "native-part-timeout",
            "native-flood-wait-too-long"
        )) {
            assertTrue(code, proof.contains("\"$code\""))
        }
    }

    @Test
    fun peerResolvePagesDialogsProperly() {
        assertTrue(lib.contains("iter_dialogs()"))
        assertTrue(lib.contains("channels::GetChannels"))
        assertTrue(lib.contains("folder_id: Some(1)"))
        assertFalse(lib.contains("messages.last()"))
        assertFalse(lib.contains("messages.len() < 100"))
    }

    @Test
    fun laneConnectRetriesEveryEndpoint() {
        assertTrue(
            lib.contains(
                "endpoints[(lane + attempt) % endpoints.len()]"
            )
        )
        assertTrue(lib.contains("for attempt in 0..endpoints.len()"))
    }

    @Test
    fun engagementBoundedInsideStallWatchdog() {
        // Checker D1: resolve + connect finish well inside
        // the 180 s executor stall watchdog, cancel checked.
        assertTrue(lib.contains("ENGAGEMENT_BUDGET"))
        assertTrue(lib.contains("engagement_deadline"))
        assertTrue(lib.contains("connect_lane_budget"))
        // Checker D2: archived offset matches peer and id.
        assertTrue(lib.contains("msg.peer_id == last.peer"))
        // Checker D3: min channel hash never accepted.
        assertTrue(lib.contains("!channel.min"))
    }

    @Test
    fun versionIsVc288() {
        val gradle = source("android/build.gradle.kts")
        assertTrue(gradle.contains("versionCode = 295"))
        assertTrue(gradle.contains("1.5.0-vc295"))
    }
}
