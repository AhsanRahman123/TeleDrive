package com.drdisagree.teledrive.presentation

import java.io.File
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc285 wiring guards: the second-login row is never a
 * dead tap. Pranto's 2026-12-31 23:00 recording tapped it
 * in Settings Advanced and nothing happened (Ready hit the
 * eager early-return, Enabling was a literal no-op). The
 * row now always opens a detail sheet with state, account,
 * device name, a real recheck and a confirmed remove.
 */
class Vc285SecondLoginSourceTest {

    private fun source(relative: String): String {
        var dir: File? = File(System.getProperty("user.dir")).absoluteFile
        while (dir != null) {
            val candidate = File(dir, relative)
            if (candidate.isFile) return candidate.readText()
            dir = dir.parentFile
        }
        error("source not found walking up from user.dir: $relative")
    }

    private val screen get() = source(
        "ui/src/jvmCommonMain/kotlin/com/drdisagree/teledrive/" +
            "presentation/settings/SettingsSectionScreen.kt"
    )
    private val sheet get() = source(
        "ui/src/jvmCommonMain/kotlin/com/drdisagree/teledrive/" +
            "presentation/settings/FastUploadLoginSheet.kt"
    )
    private val manager get() = source(
        "android/src/main/java/com/drdisagree/teledrive/core/" +
            "fastupload/FastUploadManager.kt"
    )
    private val controller get() = source(
        "android/src/main/java/com/drdisagree/teledrive/core/" +
            "fastupload/AndroidFastUploadController.kt"
    )

    @Test
    fun rowTapAlwaysOpensDetailSheet() {
        assertTrue(screen.contains("showLoginDetail = true"))
        assertTrue(screen.contains("FastUploadSecondLoginRow"))
        assertTrue(screen.contains("FastUploadLoginDetailSheet"))
        // The vc284 dead taps are gone.
        assertFalse(screen.contains(".Enabling -> Unit"))
        // Row also reachable with toggle off but session saved,
        // so a stored login can always be inspected/removed.
        assertTrue(screen.contains("loginDetail.hasStoredSession"))
    }

    @Test
    fun sheetShowsStateAccountDeviceAndWorkingActions() {
        assertTrue(sheet.contains("ModalBottomSheet"))
        assertTrue(sheet.contains("\"Account\""))
        assertTrue(sheet.contains("\"Device name\""))
        assertTrue(sheet.contains("detail.accountName"))
        assertTrue(sheet.contains("detail.deviceName"))
        assertTrue(sheet.contains("Recheck second login"))
        assertTrue(sheet.contains("Remove second login"))
        assertTrue(sheet.contains("Remove second login?"))
        assertTrue(sheet.contains("Set up second login"))
        assertTrue(sheet.contains("Enter 2FA password"))
        // Animated progress + state transitions.
        assertTrue(sheet.contains("CircularProgressIndicator"))
        assertTrue(sheet.contains("AnimatedContent"))
        assertTrue(sheet.contains("animateColorAsState"))
    }

    @Test
    fun pressedFeedbackFollowsRowCornerRadius() {
        assertTrue(sheet.contains("clip(RoundedCornerShape(16.dp))"))
        assertTrue(sheet.contains("collectIsPressedAsState"))
        assertTrue(sheet.contains("indication = ripple()"))
    }

    @Test
    fun recheckReallyVerifiesAndRemoveIsGuarded() {
        // Recheck bypasses the eager Ready early-return.
        val recheck = manager.substringAfter("suspend fun recheck(")
        assertTrue(recheck.contains("ensureEnabled(host, eager = false)"))
        assertTrue(recheck.contains("BusyUploading"))
        // Remove: checked logout/wipe, refused while lanes run
        // or setup is in flight, never kills an upload.
        val remove = manager.substringAfter("suspend fun removeLogin()")
        assertTrue(remove.contains("disableAndLogout()"))
        assertTrue(remove.contains("BusyUploading"))
        assertTrue(remove.contains("BusyEnabling"))
        assertTrue(manager.contains("nativeLogout"))
        // Toggle turns off only after removal really landed,
        // so toggle/row/sheet never disagree and the next
        // upload cannot silently re-create the removed login.
        val done = controller.substringAfter("val outcome = manager.removeLogin()")
        assertTrue(
            done.indexOf("DetailActionOutcome.Done") in
                0 until done.indexOf("fastUploadEnabled = false")
        )
        // Re-enable path from the sheet.
        assertTrue(screen.contains("it.copy(fastUploadEnabled = true)"))
        assertTrue(screen.contains("onSetUp"))
    }

    @Test
    fun versionIsVc286() {
        val gradle = source("android/build.gradle.kts")
        assertTrue(gradle.contains("versionCode = 286"))
        assertTrue(gradle.contains("1.5.0-vc286"))
    }
}
