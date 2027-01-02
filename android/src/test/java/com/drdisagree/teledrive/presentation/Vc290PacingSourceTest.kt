package com.drdisagree.teledrive.presentation

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

/** vc290: official pacing cap + per-lane flood backoff. */
class Vc290PacingSourceTest {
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
    private val manager get() = source(
        "android/src/main/java/com/drdisagree/teledrive/core/" +
            "fastupload/FastUploadManager.kt"
    )

    @Test
    fun pacingCapFreePremium() {
        assertTrue(lib.contains("pub fn pacing("))
        assertTrue(lib.contains("MAX_IN_FLIGHT: usize = 16"))
        assertTrue(lib.contains("MAX_LANES_FREE: usize = 4"))
        assertTrue(lib.contains("MAX_LANES_PREMIUM: usize = 8"))
        assertTrue(lib.contains("pub premium: bool"))
        assertTrue(proof.contains("fun cappedLanes("))
        assertTrue(manager.contains("host.isPremium()"))
    }

    @Test
    fun floodPausesOnlyThatLane() {
        assertTrue(lib.contains("flood_pause_until"))
        assertTrue(lib.contains("!lane_paused && inflight.len() < ctx.window"))
        assertTrue(lib.contains("waiting_lanes"))
        assertTrue(proof.contains(";wait"))
        assertTrue(proof.contains("capped from"))
        // Whole-file flood label only when every lane waits.
        assertTrue(manager.contains("waitingLanes >= totalLanes"))
    }

    @Test
    fun versionIsVc290() {
        val gradle = source("android/build.gradle.kts")
        assertTrue(gradle.contains("versionCode = 295"))
        assertTrue(gradle.contains("1.5.0-vc295"))
    }
}
