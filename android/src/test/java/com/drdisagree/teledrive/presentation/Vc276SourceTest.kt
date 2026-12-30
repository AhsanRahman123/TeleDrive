package com.drdisagree.teledrive.presentation

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc276 RED wiring guards (Notes 47/48/49): the pure-logic
 * tests cannot see cross-surface ownership, so these lock the
 * production seams — one counts owner, DB-total denominator,
 * pending-import bytes, byte-slot admission, conflated
 * progress, network-type/speed-limit handling, no REPLACE
 * cancel of a running drain, and island header clearance.
 */
class Vc276SourceTest {

    private fun source(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir")).absoluteFile
        while (dir != null) {
            val candidate = File(dir, relative)
            if (candidate.isFile) return candidate.readText()
            dir = dir.parentFile
        }
        error("source not found walking up from user.dir: $relative")
    }

    private fun main(relative: String): String = source(
        "android/src/main/java/com/drdisagree/teledrive/$relative"
    )

    // R5: notification counts come from the same session the
    // Transfers screen/island render — one counts owner.
    @Test
    fun r5WorkerCountsFromSharedSession() {
        val worker = main("core/transfer/TransferQueueWorker.kt")
        assertTrue(worker.contains("TransferProgressSession"))
        assertFalse(
            "worker still derives done from the SQL window alone",
            worker.contains(
                "val doneCount = totals.uploadingBatchCompletedCount"
            )
        )
    }

    // R2/R3/R4: island percent denominator is DB totals plus
    // pending-import bytes, never the filtered row list.
    @Test
    fun r2IslandDenominatorIsDbTotalsPlusPending() {
        val bubble = main(
            "presentation/transfers/TransferBubbleLogic.kt"
        )
        assertTrue(bubble.contains("pendingBytes"))
        assertTrue(bubble.contains("aggregateDoneBytes"))
        val counts = source(
            "ui/src/jvmCommonMain/kotlin/com/drdisagree/" +
                "teledrive/presentation/transfers/" +
                "TransferProgressCounts.kt"
        )
        assertTrue(counts.contains("pendingBytes"))
        val files = source(
            "ui/src/jvmCommonMain/kotlin/com/drdisagree/" +
                "teledrive/presentation/files/FilesViewModel.kt"
        )
        assertTrue(files.contains("addPendingImports"))
        assertTrue(files.contains("sizeBytes"))
    }

    // T1/T2/T3: byte-moving uploads are admission-capped in
    // the executor after preparation; internal uploads run at
    // the lowest TDLib priority, never above user bytes.
    @Test
    fun t2ByteSlotGateAndInternalPriority() {
        val executor = source(
            "shared/src/jvmCommonMain/kotlin/com/drdisagree/" +
                "teledrive/core/transfer/TransferExecutor.kt"
        )
        assertTrue(executor.contains("UploadByteGate"))
        val client = source(
            "shared/src/commonMain/kotlin/com/drdisagree/" +
                "teledrive/core/telegram/TelegramClient.kt"
        )
        assertTrue(client.contains("uploadInternalDocument"))
        val folderState = source(
            "shared/src/jvmCommonMain/kotlin/com/drdisagree/" +
                "teledrive/data/repository/FolderStateSynchronizer.kt"
        )
        assertTrue(folderState.contains("uploadInternalDocument"))
    }

    // Speed target (Pranto 2026-12-29): his network uploads
    // in the 10–11 MB/s class; no 1 MB/s-class limit may be
    // baked in. vc280: admission is one large byte lane
    // (upstream serial shape, 2026-12-30 proof),
    // never bytes per second, and single-file encryption
    // staging happens before a byte slot is taken.
    @Test
    fun t1SpeedTargetNoBakedRateCap() {
        val gate = source(
            "shared/src/jvmCommonMain/kotlin/com/drdisagree/" +
                "teledrive/core/transfer/UploadByteGate.kt"
        )
        assertTrue(gate.contains("MAX_BYTE_SLOTS: Int = 1"))
        assertTrue(gate.contains("10.4-11.3 MB/s"))
        assertFalse(gate.contains("bytesPerSecond"))
        val executor = source(
            "shared/src/jvmCommonMain/kotlin/com/drdisagree/" +
                "teledrive/core/transfer/TransferExecutor.kt"
        )
        assertTrue(
            executor.indexOf("streamCrypto.encryptStream") <
                executor.indexOf("UploadByteGate.shared.acquire")
        )
        val tdlib = main("core/telegram/TdLibTelegramClient.kt")
        assertFalse(tdlib.contains("SetOption"))
    }

    // T1: progress delivery is conflated latest-bytes, the
    // upload session logs Telegram's speed limit, and the
    // network type is declared at start/on change.
    @Test
    fun t1ConflatedProgressSpeedLimitNetworkType() {
        val tdlib = main("core/telegram/TdLibTelegramClient.kt")
        assertTrue(tdlib.contains("Channel.CONFLATED"))
        assertTrue(tdlib.contains("speedLimitNotifications"))
        assertTrue(tdlib.contains("registerNetworkCallback"))
    }

    // Guardian defect 2 + vc281: the network callback must
    // not churn SetNetworkType/reconnect on capability
    // change mid-upload, and start no longer force-
    // declares either — seeded silent, available/lost
    // only, 10 s settle (upstream watcher shape).
    @Test
    fun guardianNetworkCallbackDeclaresOnlyOnTypeChange() {
        val tdlib = main("core/telegram/TdLibTelegramClient.kt")
        assertTrue(tdlib.contains("lastDeclaredNetworkType"))
        assertTrue(tdlib.contains("declareNetworkTypeIfChanged"))
        assertTrue(
            tdlib.contains("== lastDeclaredNetworkType")
        )
        val callback = tdlib.substring(
            tdlib.indexOf("private fun registerNetworkCallback"),
            tdlib.indexOf("private fun currentNetworkKindAndKey")
        )
        assertTrue(callback.contains("declareNetworkTypeIfChanged"))
        assertFalse(
            "network callback still reconnects unconditionally",
            callback.contains("reconnect()")
        )
        // vc281: no unconditional reconnect launch at all;
        // parameters-ready seeds silently instead.
        assertEquals(
            0,
            tdlib.split("scope.launch { reconnect() }").size - 1
        )
        assertTrue(tdlib.contains("seedNetworkDeclaration"))
        assertFalse(callback.contains("onCapabilitiesChanged"))
    }

    // T4: opening Transfers / changing concurrency must not
    // REPLACE-cancel a running drain (preliminary cancel +
    // re-preparation gap).
    @Test
    fun t4RekickNeverReplacesRunningDrain() {
        val scheduler = main("core/transfer/WorkTransferScheduler.kt")
        assertTrue(scheduler.contains("transferWorkPolicy"))
        assertFalse(
            scheduler.contains(
                "enqueue(allowMetered, ExistingWorkPolicy.REPLACE"
            )
        )
    }

    // R8/R9/R10: island anchor clears the real header (Home
    // large bar expanded/collapsed) and the expanded card
    // pushes Transfers search/filters clear instead of
    // covering them.
    @Test
    fun r8IslandHeaderClearanceReported() {
        val activity = main("presentation/MainActivity.kt")
        assertTrue(activity.contains("IslandClearance"))
        val home = source(
            "ui/src/jvmCommonMain/kotlin/com/drdisagree/" +
                "teledrive/presentation/home/HomeScreen.kt"
        )
        assertTrue(home.contains("IslandClearance"))
        val transfers = source(
            "ui/src/jvmCommonMain/kotlin/com/drdisagree/" +
                "teledrive/presentation/transfers/TransfersScreen.kt"
        )
        assertTrue(transfers.contains("IslandClearance"))
    }

    // Note 75: first bytes must not wait behind picker order,
    // a whole-file large hash, or long decoration waits; the
    // preparing/slot/first-byte timeline is logged for the
    // device proof (tap-to-first-bytes <= 5 s on his phone).
    @Test
    fun note75FirstBytesAndPreparingTruth() {
        val files = source(
            "ui/src/jvmCommonMain/kotlin/com/drdisagree/" +
                "teledrive/presentation/files/FilesViewModel.kt"
        )
        assertTrue(files.contains("orderImportSourcesForFirstBytes"))
        val executor = source(
            "shared/src/jvmCommonMain/kotlin/com/drdisagree/" +
                "teledrive/core/transfer/TransferExecutor.kt"
        )
        assertTrue(executor.contains("TransferStage.WAITING_SLOT"))
        assertTrue(executor.contains("UPLOAD_PREPARED"))
        assertTrue(executor.contains("UPLOAD_SLOT_ADMITTED"))
        assertTrue(executor.contains("UPLOAD_FIRST_BYTE"))
        assertTrue(
            executor.contains(
                "val hashUpFront = uploadSize <= PRE_UPLOAD_HASH_LIMIT"
            )
        )
        assertFalse(executor.contains("THUMBNAIL_WAIT_MS = 3_000L"))
        val icon = source(
            "shared/src/jvmCommonMain/kotlin/com/drdisagree/" +
                "teledrive/core/transfer/ApkIconUploader.kt"
        )
        assertFalse(icon.contains("ICON_UPLOAD_TIMEOUT_MS = 30_000L"))
        val bubble = main(
            "presentation/transfers/TransferBubbleLogic.kt"
        )
        assertTrue(bubble.contains("Waiting for a free upload slot"))
        val worker = main("core/transfer/TransferQueueWorker.kt")
        assertTrue(worker.contains("waiting for a free upload slot"))
    }

    // R7: a running row with no recent movement says so in
    // plain words with sustained speed/ETA, never blank.
    @Test
    fun r7RowNeverBlankWhileRunning() {
        val transfers = source(
            "ui/src/jvmCommonMain/kotlin/com/drdisagree/" +
                "teledrive/presentation/transfers/TransfersScreen.kt"
        )
        assertTrue(transfers.contains("No movement"))
    }
}
