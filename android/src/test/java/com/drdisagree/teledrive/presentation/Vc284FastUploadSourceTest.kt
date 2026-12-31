package com.drdisagree.teledrive.presentation

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc284 wiring guards: fast-upload engagement is visible.
 * Marker on row/island/notification, Settings second-login
 * state with eager enable, QR retry/re-confirm, named
 * blockers, 2FA prompt path. vc283 failed Pranto's phone
 * test with engagement unobservable; these guards keep
 * every decline named in the UI.
 */
class Vc284FastUploadSourceTest {

    private fun source(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir")).absoluteFile
        while (dir != null) {
            val candidate = File(dir, relative)
            if (candidate.isFile) return candidate.readText()
            dir = dir.parentFile
        }
        error("source not found walking up from user.dir: $relative")
    }

    @Test
    fun routeMarkerPersistedAndShownEverywhere() {
        val entity = source(
            "shared/src/commonMain/kotlin/com/drdisagree/" +
                "teledrive/data/local/entity/TransferEntity.kt"
        )
        assertTrue(entity.contains("uploadRoute"))
        val migrations = source(
            "shared/src/commonMain/kotlin/com/drdisagree/" +
                "teledrive/data/local/database/Migrations.kt"
        )
        assertTrue(migrations.contains("MIGRATION_26_27"))
        assertTrue(migrations.contains("uploadRoute"))
        val events = source(
            "shared/src/commonMain/kotlin/com/drdisagree/" +
                "teledrive/core/telegram/TelegramUploadEvent.kt"
        )
        assertTrue(events.contains("data class Route"))
        assertTrue(events.contains("EnablingFastUpload"))
        val executor = source(
            "shared/src/jvmCommonMain/kotlin/com/drdisagree/" +
                "teledrive/core/transfer/TransferExecutor.kt"
        )
        assertTrue(executor.contains("setUploadRoute"))
        assertTrue(executor.contains("splitNormalReason"))
        // Row, island, notification all read the marker.
        val screen = source(
            "ui/src/jvmCommonMain/kotlin/com/drdisagree/" +
                "teledrive/presentation/transfers/TransfersScreen.kt"
        )
        assertTrue(screen.contains("routeLabel"))
        val bubble = source(
            "android/src/main/java/com/drdisagree/teledrive/" +
                "presentation/transfers/TransferBubbleLogic.kt"
        )
        assertTrue(bubble.contains("routeLabel"))
        val worker = source(
            "android/src/main/java/com/drdisagree/teledrive/" +
                "core/transfer/TransferQueueWorker.kt"
        )
        assertTrue(worker.contains("routeLabel"))
    }

    @Test
    fun settingsStateEagerEnableAndPasswordPrompt() {
        val screen = source(
            "ui/src/jvmCommonMain/kotlin/com/drdisagree/" +
                "teledrive/presentation/settings/SettingsSectionScreen.kt"
        )
        assertTrue(screen.contains("LocalFastUploadController"))
        assertTrue(screen.contains("enableNow()"))
        assertTrue(screen.contains("NeedsPassword"))
        assertTrue(screen.contains("submitPassword"))
        val manager = source(
            "android/src/main/java/com/drdisagree/teledrive/" +
                "core/fastupload/FastUploadManager.kt"
        )
        assertTrue(manager.contains("FastUploadLoginState"))
        assertTrue(manager.contains("QrEnableMachine"))
        assertTrue(manager.contains("nativeCheckPassword"))
        // 2FA must not wipe-loop: session kept for the prompt.
        assertFalse(manager.contains("qr needs 2FA password: fallback"))
    }

    @Test
    fun guardianD1D2D3() {
        val manager = source(
            "android/src/main/java/com/drdisagree/teledrive/" +
                "core/fastupload/FastUploadManager.kt"
        )
        // D1: openEngine consults the tracker before any
        // nativeOpen, and wipe resets it.
        val openEngine = manager.substringAfter(
            "private suspend fun openEngine()"
        )
        assertTrue(
            openEngine.indexOf("isOpenFor") in
                0 until openEngine.indexOf("nativeOpen(")
        )
        assertTrue(manager.contains("engineTracker.markClosed()"))
        assertTrue(manager.contains("engineTracker.markOpen(bound)"))
        // D2: Unknown auth checks needsPassword before the
        // generic session-unready failure hides the prompt.
        val unknown = manager.substringAfter("AuthState.Unknown -> {")
        assertTrue(
            unknown.indexOf("needsPassword") in
                0 until unknown.indexOf("session-unready")
        )
        assertTrue(unknown.contains("EnableOutcome.NeedsPassword"))
        // D3: desktop rows carry no Fast/Normal marker.
        val screen = source(
            "ui/src/jvmCommonMain/kotlin/com/drdisagree/" +
                "teledrive/presentation/transfers/" +
                "TransfersScreen.kt"
        )
        val rate = screen.substringAfter("private fun transferRate(")
        assertTrue(
            rate.indexOf("supportsFastUploadProof") in
                0 until rate.indexOf("routeLabel")
        )
    }

    @Test
    fun nativePasswordCheckAndProgressKeep() {
        val rust = source("native/fastupload/src/lib.rs")
        assertTrue(rust.contains("nativeCheckPassword"))
        assertTrue(rust.contains("check_password"))
        val proguard = source("android/proguard-rules.pro")
        assertTrue(proguard.contains("FastUploadNative"))
        assertTrue(proguard.contains("onAcked"))
    }
}
