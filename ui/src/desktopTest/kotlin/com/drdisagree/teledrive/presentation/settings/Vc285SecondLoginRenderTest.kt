package com.drdisagree.teledrive.presentation.settings

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.dp
import com.drdisagree.teledrive.core.transfer.FastUploadLoginDetail
import com.drdisagree.teledrive.core.transfer.FastUploadLoginState
import com.drdisagree.teledrive.presentation.theme.TeleDriveTheme
import java.io.File
import kotlinx.coroutines.runBlocking
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc285 phone-width (360 dp) render proof: second-login row
 * resting, row pressed (feedback clipped to its 16 dp
 * corners), and the detail sheet content in Ready,
 * Enabling and removed/not-set-up states. Screenshots land
 * in build/backup-screenshots for the CI artifact.
 */
class Vc285SecondLoginRenderTest {

    private fun render(name: String, height: Int, content: @androidx.compose.runtime.Composable () -> Unit) {
        val scene = ImageComposeScene(360, height) {
            TeleDriveTheme(darkTheme = false, dynamicColor = false) {
                Surface(
                    color = MaterialTheme.colorScheme.background,
                    modifier = Modifier.fillMaxSize()
                ) { content() }
            }
        }
        try {
            val data = scene.render().encodeToData(EncodedImageFormat.PNG)
            assertTrue("$name render empty", data != null && data.size > 1000)
            val dir = File("build/backup-screenshots").apply { mkdirs() }
            File(dir, name).writeBytes(data!!.bytes)
        } finally {
            scene.close()
        }
    }

    @Test
    fun stateWordsCoverEveryState() {
        assertEquals(
            "Second login ready",
            fastUploadStateTitle(FastUploadLoginState.Ready, false)
        )
        assertEquals(
            "Setting up second login…",
            fastUploadStateTitle(FastUploadLoginState.Enabling(2), false)
        )
        assertEquals(
            "Blocked — proxy is on",
            fastUploadStateTitle(FastUploadLoginState.Ready, true)
        )
        assertEquals(
            "Needs your 2FA password",
            fastUploadStateTitle(
                FastUploadLoginState.NeedsPassword(null), false
            )
        )
        assertEquals(
            "Second login failed",
            fastUploadStateTitle(
                FastUploadLoginState.Failed("nope"), false
            )
        )
        assertEquals(
            "Second login not set up",
            fastUploadStateTitle(FastUploadLoginState.NotEnabled, false)
        )
        assertTrue(
            fastUploadStateDescription(
                FastUploadLoginState.Failed("plain reason"), false, false
            ).contains("plain reason")
        )
    }

    @Test
    fun rowRestingAndPressedPhoneWidth() {
        render("vc285-row-resting.png", 220) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    "Advanced",
                    style = MaterialTheme.typography.titleMedium
                )
                FastUploadSecondLoginRow(
                    subtitle = "Second login ready — large " +
                        "uploads will show “Fast upload” with " +
                        "the lane count.",
                    onClick = {}
                )
            }
        }
        val source = MutableInteractionSource()
        val scene = ImageComposeScene(360, 220) {
            TeleDriveTheme(darkTheme = false, dynamicColor = false) {
                Surface(
                    color = MaterialTheme.colorScheme.background,
                    modifier = Modifier.fillMaxSize()
                ) {
                    Column(modifier = Modifier.padding(16.dp)) {
                        Text(
                            "Advanced",
                            style = MaterialTheme.typography.titleMedium
                        )
                        FastUploadSecondLoginRow(
                            subtitle = "Second login ready — large " +
                                "uploads will show “Fast upload” " +
                                "with the lane count.",
                            onClick = {},
                            interactionSource = source
                        )
                    }
                }
            }
        }
        try {
            scene.render()
            runBlocking {
                source.emit(PressInteraction.Press(Offset(180f, 90f)))
            }
            // Advance the pressed colour/scale springs.
            var data = scene.render(500_000_000L)
                .encodeToData(EncodedImageFormat.PNG)
            data = scene.render(1_000_000_000L)
                .encodeToData(EncodedImageFormat.PNG)
            assertTrue(data != null && data.size > 1000)
            val dir = File("build/backup-screenshots").apply { mkdirs() }
            File(dir, "vc285-row-pressed.png").writeBytes(data!!.bytes)
        } finally {
            scene.close()
        }
    }

    @Test
    fun detailSheetStatesPhoneWidth() {
        render("vc285-detail-ready.png", 760) {
            FastUploadLoginDetailContent(
                detail = FastUploadLoginDetail(
                    state = FastUploadLoginState.Ready,
                    accountName = "Pranto (@pranto)",
                    hasStoredSession = true,
                    actionMessage = "Checked just now — the " +
                        "second login is ready and bound to " +
                        "this account."
                ),
                proxyEnabled = false,
                encryptFiles = false,
                fastUploadEnabled = true,
                onDismiss = {}, onRecheck = {}, onSetUp = {},
                onEnterPassword = {}, onRemove = {}
            )
        }
        render("vc285-detail-enabling.png", 760) {
            FastUploadLoginDetailContent(
                detail = FastUploadLoginDetail(
                    state = FastUploadLoginState.Enabling(2),
                    accountName = "Pranto (@pranto)",
                    hasStoredSession = true
                ),
                proxyEnabled = false,
                encryptFiles = false,
                fastUploadEnabled = true,
                onDismiss = {}, onRecheck = {}, onSetUp = {},
                onEnterPassword = {}, onRemove = {}
            )
        }
        render("vc285-detail-removed.png", 760) {
            FastUploadLoginDetailContent(
                detail = FastUploadLoginDetail(
                    state = FastUploadLoginState.NotEnabled,
                    accountName = "Pranto (@pranto)",
                    hasStoredSession = false,
                    actionMessage = "Second login removed from " +
                        "this phone and logged out. Fast upload " +
                        "is off; set it up again any time below."
                ),
                proxyEnabled = false,
                encryptFiles = false,
                fastUploadEnabled = false,
                onDismiss = {}, onRecheck = {}, onSetUp = {},
                onEnterPassword = {}, onRemove = {}
            )
        }
    }
}
