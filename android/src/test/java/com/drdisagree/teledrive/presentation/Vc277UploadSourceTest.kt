package com.drdisagree.teledrive.presentation

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc277 RED wiring guards (vc276 upload FAIL): the pure
 * policy tests cannot see the Android/TDLib seams, so
 * these lock them — default-network callback only (no
 * empty NetworkRequest matching every network), settled
 * declaration policy in the loop, timed declaration and
 * speed-limit logs, an expiring speed-limit notice, and
 * the premium speed-up magnitude read from TDLib so the
 * next device record proves the server limit's size
 * instead of guessing it.
 */
class Vc277UploadSourceTest {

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

    @Test
    fun networkCallbackIsDefaultOnlyAndSettled() {
        val tdlib = main("core/telegram/TdLibTelegramClient.kt")
        assertTrue(tdlib.contains("registerDefaultNetworkCallback"))
        assertFalse(
            "empty NetworkRequest matches every network and " +
                "reopens TDLib connections on transient flips",
            tdlib.contains("NetworkRequest.Builder().build()")
        )
        assertTrue(tdlib.contains("NetworkTypeDeclarationPolicy"))
        assertTrue(tdlib.contains("NETWORK_TYPE_DECLARED"))
        assertTrue(tdlib.contains("NETWORK_TYPE_SUPPRESSED"))
    }

    @Test
    fun speedLimitNoticeExpiresAndLogsMagnitude() {
        val tdlib = main("core/telegram/TdLibTelegramClient.kt")
        assertTrue(tdlib.contains("SpeedLimitNotice"))
        assertTrue(tdlib.contains("TELEGRAM_SPEED_LIMIT"))
        assertTrue(tdlib.contains("premium_upload_speedup"))
        assertTrue(tdlib.contains("premium_download_speedup"))
        val client = source(
            "shared/src/commonMain/kotlin/com/drdisagree/" +
                "teledrive/core/telegram/TelegramClient.kt"
        )
        assertTrue(client.contains("Flow<SpeedLimitNotice?>"))
        assertFalse(
            "Boolean notice can never clear, so the banner latches",
            client.contains("Flow<Boolean>")
        )
    }
}
