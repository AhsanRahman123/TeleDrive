package com.drdisagree.teledrive.presentation

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc281 RED: Android original is the source of truth.
 * Upstream Android uploadDocument sends directly
 * (InputFileLocal inside SendMessage, ownSend/sendingId
 * shape in newer upstream, plain SendMessage in the
 * 1.6.0 tree in hand) with no PreliminaryUploadFile lane;
 * ours pre-uploaded bytes at priority 24/25/1 first.
 * Upstream network watcher is seeded silent, listens to
 * available/lost only, settles 10 s, and never forces an
 * initial declaration; ours forced one at parameters-ready
 * and also reacted to capability churn. Upstream claims
 * one outgoing transfer at a time
 * (claimNextQueued includeUploads = !uploading) while
 * downloads use the other slots.
 */
class Vc281UpstreamAndroidSourceTest {

    private fun source(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir")).absoluteFile
        while (dir != null) {
            val candidate = File(dir, relative)
            if (candidate.isFile) return candidate.readText()
            dir = dir.parentFile
        }
        error("source not found walking up from user.dir: $relative")
    }

    private val androidClient by lazy {
        source(
            "android/src/main/java/com/drdisagree/teledrive/" +
                "core/telegram/TdLibTelegramClient.kt"
        )
    }

    @Test
    fun androidUploadIsDirectSendNoPreliminaryLane() {
        assertFalse(
            "no preliminary lane in Android upload",
            androidClient.contains("PreliminaryUploadFile")
        )
        assertFalse(androidClient.contains("CancelPreliminary"))
        assertFalse(androidClient.contains("InputFileId("))
        // Direct send: local file inside the message content.
        assertTrue(androidClient.contains("TdApi.InputFileLocal(localPath)"))
        assertTrue(androidClient.contains("TdApi.SendMessage("))
        // Matcher terminal/progress/cancel-delete stays.
        assertTrue(androidClient.contains("UploadSessionMatcher"))
        assertTrue(androidClient.contains("DeleteMessages"))
    }

    @Test
    fun networkWatcherUpstreamShape() {
        // Available/lost only: no capability-churn reactions.
        assertFalse(androidClient.contains("onCapabilitiesChanged"))
        // No forced initial declaration when parameters land.
        val paramsReady = androidClient.indexOf("parametersReady = true")
        assertTrue(paramsReady >= 0)
        val afterParams = androidClient.substring(
            paramsReady, minOf(androidClient.length, paramsReady + 600)
        )
        assertFalse(
            "no forced reconnect at parameters-ready",
            afterParams.contains("reconnect()")
        )
    }

    @Test
    fun drainerClaimsOneOutgoingDownloadsBeside() {
        val drainer = source(
            "shared/src/jvmCommonMain/kotlin/com/drdisagree/" +
                "teledrive/core/transfer/TransferQueueDrainer.kt"
        )
        assertTrue(drainer.contains("includeUploads"))
        assertTrue(drainer.contains("!uploading"))
        assertTrue(drainer.contains("isIncoming"))
    }

    @Test
    fun bypassersDeferDuringUserOutgoing() {
        val internal = listOf(
            "shared/src/jvmCommonMain/kotlin/com/drdisagree/" +
                "teledrive/data/repository/FolderStateSynchronizer.kt",
            "shared/src/jvmCommonMain/kotlin/com/drdisagree/" +
                "teledrive/data/repository/IndexSnapshot.kt",
            "shared/src/jvmCommonMain/kotlin/com/drdisagree/" +
                "teledrive/data/repository/KeyBackupRepositoryImpl.kt"
        )
        for (path in internal) {
            assertTrue(
                "$path defers behind the user outgoing lane",
                source(path).contains("OutgoingUploadLane")
            )
        }
        val postReplace = source(
            "shared/src/jvmCommonMain/kotlin/com/drdisagree/" +
                "teledrive/core/publish/PostReplace.kt"
        )
        assertTrue(postReplace.contains("OutgoingUploadLane"))
        val icon = source(
            "shared/src/jvmCommonMain/kotlin/com/drdisagree/" +
                "teledrive/core/transfer/ApkIconUploader.kt"
        )
        assertTrue(icon.contains("OutgoingUploadLane"))
    }

    @Test
    fun versionIsVc281() {
        val gradle = source("android/build.gradle.kts")
        assertTrue(gradle.contains("versionCode = 281"))
        assertTrue(gradle.contains("1.5.0-vc281"))
    }
}
