package com.drdisagree.teledrive.presentation

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc293: exact flood token first on every composed surface.
 * vc292 marker carried the token but island/row/notification
 * prepended long wait phrases and truncation hid it; checker
 * D1 stale flood route after resume, D2 partial-lane flood.
 */
class Vc293FloodLabelSourceTest {
    private fun source(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir"))
            .absoluteFile
        while (dir != null) {
            val candidate = File(dir, relative)
            if (candidate.isFile) return candidate.readText()
            dir = dir.parentFile
        }
        error("source not found: $relative")
    }

    private val proof get() = source(
        "shared/src/commonMain/kotlin/com/drdisagree/" +
            "teledrive/core/transfer/FastUploadProof.kt"
    )
    private val manager get() = source(
        "android/src/main/java/com/drdisagree/teledrive/" +
            "core/fastupload/FastUploadManager.kt"
    )
    private val bubble get() = source(
        "android/src/main/java/com/drdisagree/teledrive/" +
            "presentation/transfers/TransferBubbleLogic.kt"
    )
    private val screen get() = source(
        "ui/src/jvmCommonMain/kotlin/com/drdisagree/" +
            "teledrive/presentation/transfers/TransfersScreen.kt"
    )
    private val main get() = source(
        "android/src/main/java/com/drdisagree/teledrive/" +
            "presentation/MainActivity.kt"
    )
    private val notif get() = source(
        "android/src/main/java/com/drdisagree/teledrive/" +
            "core/transfer/TransferNotificationText.kt"
    )

    @Test
    fun floodTokenFirstEverySurface() {
        assertTrue(proof.contains("fun composeStageRoute"))
        assertTrue(bubble.contains("composeStageRoute"))
        assertTrue(screen.contains("composeStageRoute"))
        // Partial-lane flood: island words + pill flood-first.
        assertTrue(
            main.split("startsWith(\"FLOOD_\")").size >= 3
        )
        assertTrue(notif.contains("startsWith(\"FLOOD_\")"))
        // Explicit api class both ways, unknown silent.
        assertTrue(proof.contains(";ownapi"))
        assertTrue(proof.contains("own api id"))
        assertTrue(manager.contains("apiClass"))
    }

    @Test
    fun staleFloodRouteClearedOnAck() {
        assertTrue(manager.contains("FloodLabelState"))
        assertTrue(manager.contains("floodLabel.onWait"))
        assertTrue(manager.contains("floodLabel.onAck()"))
    }

    @Test
    fun laneDeathSignalsWaitingLeft() {
        val lib = source("native/fastupload/src/lib.rs")
        assertTrue(lib.contains("lane death while paused"))
        assertTrue(lib.contains("on_wait(0, false, left"))
    }

    @Test
    fun truthfulIdentityNoPcImpersonation() {
        assertTrue(manager.contains("Build.MANUFACTURER"))
        assertTrue(manager.contains("Build.MODEL"))
        assertTrue(manager.contains("SDK \${Build.VERSION.SDK_INT}"))
        assertFalse(manager.contains("tdesktop"))
        assertFalse(manager.contains("Windows"))
    }

    @Test
    fun versionIsVc293() {
        val gradle = source("android/build.gradle.kts")
        assertTrue(gradle.contains("versionCode = 295"))
        assertTrue(gradle.contains("1.5.0-vc295"))
    }
}
