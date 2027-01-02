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
        assertTrue(rust.contains("select_upload_endpoints"))
        assertFalse(rust.contains("ERROR:NO_MEDIA_ONLY_ENDPOINT"))
        assertFalse(rust.contains("InvokeWithoutUpdates")) // vc295 plain parts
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
    fun version284() {
        val gradle = source("android/build.gradle.kts")
        assertTrue(gradle.contains("versionCode = 295"))
        assertTrue(gradle.contains("1.5.0-vc295"))
    }

    @Test
    fun guardianDefectsWiring() {
        val manager = source(
            "android/src/main/java/com/drdisagree/teledrive/" +
                "core/fastupload/FastUploadManager.kt"
        )
        val rust = source("native/fastupload/src/lib.rs")
        // 1 reconcile shl20 + verify, 2 DONE pipe separator.
        assertTrue(manager.contains("tdlibMessageId(rawMessageId)"))
        assertTrue(manager.contains("reconcileMatches("))
        assertTrue(manager.contains("parseDone(outcome)"))
        // vc286 appended window/endpoints/laneStats fields.
        assertTrue(rust.contains("\"DONE|{}|{}|{}|{}|{}|{}|{}|{}|{}|{}|{}\""))
        // 3 fresh random_id choice, 5 prefs recheck inside mutex.
        assertTrue(manager.contains("chooseIdentity("))
        val mutexAt = manager.indexOf("uploadMutex.withLock")
        val recheckAt = manager.indexOf("prefsNow", mutexAt)
        assertTrue(recheckAt > mutexAt)
        // 4 checked dual logout with retries.
        assertTrue(manager.contains("LOGOUT_ATTEMPTS"))
        assertTrue(manager.contains("server logout confirmed="))
        // 6 SUCCESS exact + corrupt wipe.
        assertTrue(manager.contains("qrSuccessMatches(userId, currentUserId)"))
        assertTrue(manager.contains("corrupt session store"))
        // Flood cap + lane timeouts.
        assertTrue(rust.contains("MAX_FLOOD_WAIT_SECONDS: u64 = 180"))
        assertTrue(rust.contains("LANE_PART_TIMEOUT"))
        assertTrue(rust.contains("LANE_CONNECT_TIMEOUT"))
    }

    @Test
    fun everyUploadGapSiteHasParityFields() {
        val executor = source(
            "shared/src/jvmCommonMain/kotlin/com/drdisagree/" +
                "teledrive/core/transfer/TransferExecutor.kt"
        )
        val sites = executor.split("\"UPLOAD_GAP").drop(1)
        assertTrue("expected 3 GAP sites, got ${sites.size}", sites.size == 3)
        sites.forEachIndexed { index, tail ->
            val window = tail.take(900)
            assertTrue("site $index gapMs", window.contains("gapMs="))
            assertTrue(
                "site $index ongoing", window.contains("ongoing=")
            )
            assertTrue(
                "site $index signals",
                window.contains("uploadSignalsSinceIncrease=")
            )
            assertTrue(
                "site $index network",
                window.contains("networkDeclarations=")
            )
            assertTrue(
                "site $index signalAge",
                window.contains("lastUploadSignalAgeMs=")
            )
        }
    }
    @Test
    fun watcher2HighDefectsWiring() {
        val manager = source(
            "android/src/main/java/com/drdisagree/teledrive/" +
                "core/fastupload/FastUploadManager.kt"
        )
        val rust = source("native/fastupload/src/lib.rs")
        val executor = source(
            "shared/src/jvmCommonMain/kotlin/com/drdisagree/" +
                "teledrive/core/transfer/TransferExecutor.kt"
        )
        // HIGH1 main-pool timeouts + cancel before send.
        assertTrue(rust.contains("MAIN_RPC_TIMEOUT"))
        assertTrue(rust.contains("SEND_MEDIA_TIMEOUT"))
        assertTrue(rust.contains("LOGOUT_TIMEOUT"))
        assertTrue(rust.contains("GET_DIALOGS_TIMEOUT"))
        // HIGH5 claimed part requeues for surviving lanes.
        assertTrue(rust.contains("push_back(index)"))
        assertTrue(rust.contains("lane_error"))
        // HIGH2/HIGH3 session repair, transient keeps session.
        assertTrue(manager.contains("session-unready"))
        assertTrue(manager.contains("AuthState.Unauthorized"))
        assertTrue(manager.contains("keeping session"))
        assertTrue(manager.contains("account-unknown"))
        // HIGH4 split parts excluded, whole file unsplit when on,
        // queued waiting event before the mutex.
        assertTrue(manager.contains("isSplitPart(caption, fileName)"))
        assertTrue(executor.contains("prefs.fastUploadEnabled"))
        val queued = manager.indexOf("Queued behind")
        val mutex = manager.indexOf("uploadMutex.withLock")
        assertTrue(queued in 0 until mutex)
    }

    @Test
    fun guardianD1D2D3Wiring() {
        val manager = source(
            "android/src/main/java/com/drdisagree/teledrive/" +
                "core/fastupload/FastUploadManager.kt"
        )
        val executor = source(
            "shared/src/jvmCommonMain/kotlin/com/drdisagree/" +
                "teledrive/core/transfer/TransferExecutor.kt"
        )
        val rust = source("native/fastupload/src/lib.rs")
        // D1 distinct queued reason, watchdog suspended.
        assertTrue(manager.contains("QueuedBehindFastUpload"))
        assertTrue(executor.contains("QueuedBehindFastUpload"))
        assertTrue(executor.contains("false to true"))
        // D2 generation guard on persist/resume/wipe/logout.
        assertTrue(manager.contains("SessionGenerationGuard"))
        assertTrue(manager.contains("sessionGuard.invalidate()"))
        assertTrue(manager.contains("runIfCurrent(generation)"))
        assertTrue(manager.contains("invalidateAndRun"))
        // D3 requeue on drop + named panic fatal.
        assertTrue(rust.contains("impl Drop for ClaimedPart"))
        assertTrue(rust.contains("ERROR:LANE_PANICKED"))
        assertFalse(rust.contains("let _ = task.await"))
    }
}
