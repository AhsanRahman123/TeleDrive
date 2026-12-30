package com.drdisagree.teledrive.presentation

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc283 wiring guards: second-login fast-upload proof beside
 * TDLib, split-evidence fix, and the safety rows (account
 * binding, QR token internal only, proxy hard-disable,
 * media-only lanes, backup-excluded Keystore session, dual
 * logout, persisted random_id, honest device name).
 */
class Vc283FastUploadSourceTest {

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
    fun splitEvidenceFixedBothPathsAllOutcomes() {
        val executor = source(
            "shared/src/jvmCommonMain/kotlin/com/drdisagree/" +
                "teledrive/core/transfer/TransferExecutor.kt"
        )
        assertTrue(executor.contains("closeUploadEvidence"))
        assertTrue(executor.contains("\"UPLOAD_DONE\""))
        assertTrue(executor.contains("\"UPLOAD_END\""))
        assertTrue(executor.contains("\"UPLOAD_PART"))
        assertTrue(executor.contains("recordPart("))
        assertTrue(executor.contains("snapshotFor("))
        // GAP parity on the split path.
        assertTrue(executor.contains("uploadSignalsSinceIncrease="))
        // Pause/fail/cancel close evidence on both paths.
        assertTrue(executor.contains("\"paused\""))
        assertTrue(executor.contains("\"canceled\""))
        assertTrue(executor.contains("\"failed\""))
        assertTrue(executor.contains("parts = true"))
        assertTrue(executor.contains("parts = false"))
    }

    @Test
    fun qrTokenInternalOnlyAndDualLogout() {
        val client = source(
            "android/src/main/java/com/drdisagree/teledrive/" +
                "core/telegram/TdLibTelegramClient.kt"
        )
        assertTrue(client.contains("ConfirmQrCodeAuthentication"))
        assertTrue(client.contains("disableAndLogout()"))
        val manager = source(
            "android/src/main/java/com/drdisagree/teledrive/" +
                "core/fastupload/FastUploadManager.kt"
        )
        // Token goes straight to TDLib confirm; never logged.
        assertFalse(manager.contains("TOKEN:\$"))
        assertFalse(Regex("SafeLog[^\\n]*token", RegexOption.IGNORE_CASE)
            .containsMatchIn(manager))
        assertTrue(manager.contains("account mismatch"))
        assertTrue(manager.contains("FastUploadFallbackException"))
    }

    @Test
    fun nativeEngineSafetyRows() {
        val rust = source("native/fastupload/src/lib.rs")
        assertTrue(rust.contains("Pranto Drive Upload"))
        assertTrue(rust.contains("media_only"))
        assertTrue(rust.contains("NO_MEDIA_ONLY_ENDPOINT"))
        assertTrue(rust.contains("InvokeWithoutUpdates"))
        assertTrue(rust.contains("SaveBigFilePart"))
        assertTrue(rust.contains("ExportLoginToken"))
        assertTrue(rust.contains("random_id"))
        // Never the TDLib key: no tdlib db access in the engine.
        assertFalse(rust.contains("tdlib/db"))
        val store = source(
            "android/src/main/java/com/drdisagree/teledrive/" +
                "core/fastupload/FastUploadSessionStore.kt"
        )
        assertTrue(store.contains("CredentialCipher"))
        assertTrue(store.contains("fastupload"))
        val proof = source(
            "shared/src/commonMain/kotlin/com/drdisagree/" +
                "teledrive/core/transfer/FastUploadProof.kt"
        )
        assertTrue(proof.contains("PROXY_ON"))
        assertTrue(proof.contains("KILL_FLOOR"))
    }

    @Test
    fun version283() {
        val gradle = source("android/build.gradle.kts")
        assertTrue(gradle.contains("versionCode = 283"))
        assertTrue(gradle.contains("1.5.0-vc283"))
    }
}
