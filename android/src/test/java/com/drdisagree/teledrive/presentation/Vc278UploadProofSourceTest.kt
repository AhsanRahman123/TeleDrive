package com.drdisagree.teledrive.presentation

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc278 wiring guards (Note 83): the pure evidence tests
 * cannot see the client/UI seams, so these lock them — the
 * old unproven banner absolutes stay gone, gap evidence is
 * warning-level so the exported log contains it without
 * debug logging, both clients record signals and read the
 * read-only speedup option, and no writable speed option
 * is invented (TDLib has none).
 */
class Vc278UploadProofSourceTest {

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
    fun bannerRemovedEntirely() {
        val screen = source(
            "ui/src/jvmCommonMain/kotlin/com/drdisagree/" +
                "teledrive/presentation/transfers/TransfersScreen.kt"
        )
        assertFalse(screen.contains("Telegram Premium lifts it"))
        assertFalse(screen.contains("not by Pranto Drive"))
        assertFalse(screen.contains("file parts wait between sends"))
        // vc280: no blame banner at all on the surface.
        assertFalse(screen.contains("speedLimitBanner"))
        assertFalse(screen.contains("speedLimitNotifications"))
    }

    @Test
    fun gapEvidenceReachesExportedLog() {
        val executor = source(
            "shared/src/jvmCommonMain/kotlin/com/drdisagree/" +
                "teledrive/core/transfer/TransferExecutor.kt"
        )
        assertTrue(executor.contains("UploadEvidenceRecorder.shared"))
        assertTrue(executor.contains("\"UPLOAD_GAP"))
        assertTrue(executor.contains("lastUploadSignalAgeMs="))
        assertTrue(executor.contains("\"UPLOAD_DONE"))
        // Gap lines must not go back behind the verbose gate.
        val gapIndex = executor.indexOf("\"UPLOAD_GAP")
        val before = executor.substring(
            maxOf(0, gapIndex - 200), gapIndex
        )
        assertTrue(before.contains("SafeLog.w"))
        assertFalse(before.contains("SafeLog.d"))
    }

    @Test
    fun bothClientsRecordSignalAndSpeedupNoInventedOption() {
        val android = source(
            "android/src/main/java/com/drdisagree/teledrive/" +
                "core/telegram/TdLibTelegramClient.kt"
        )
        val desktop = source(
            "shared/src/desktopMain/kotlin/com/drdisagree/" +
                "teledrive/core/telegram/DesktopTelegramClient.kt"
        )
        for (client in listOf(android, desktop)) {
            assertTrue(client.contains("recordSignal"))
            assertTrue(client.contains("premium_upload_speedup"))
            assertTrue(client.contains("premium_download_speedup"))
            assertFalse(
                "no writable TDLib speed/connection option exists",
                client.contains("SetOption")
            )
        }
        assertTrue(android.contains("recordNetworkDeclaration"))
    }
}
