package com.drdisagree.teledrive.presentation.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import com.drdisagree.teledrive.presentation.platform.TransferBubblePreference
import com.drdisagree.teledrive.presentation.platform.TransferWidgetColor
import com.drdisagree.teledrive.presentation.platform.TransferWidgetStyle
import com.drdisagree.teledrive.presentation.theme.TeleDriveTheme
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * vc264 Settings proof at phone width: only the restored pair
 * is offered — master switch, Bubble / Bottom strip style,
 * colour preset — every row works, and no family name appears
 * anywhere user-visible.
 */
@OptIn(ExperimentalTestApi::class)
class WidgetSettingsRenderTest {

    @get:Rule
    val rule = createComposeRule()

    private class FakePreference : TransferBubblePreference {
        var enabledState = true
        var style = TransferWidgetStyle.BUBBLE
        var color = TransferWidgetColor.APP_ACCENT
        val revision = MutableStateFlow(0)

        override fun isEnabled(): Boolean = enabledState
        override fun setEnabled(value: Boolean) {
            enabledState = value
        }

        override fun widgetStyle(): TransferWidgetStyle = style
        override fun setWidgetStyle(style: TransferWidgetStyle) {
            this.style = style
        }

        override fun widgetColor(): TransferWidgetColor = color
        override fun setWidgetColor(color: TransferWidgetColor) {
            this.color = color
        }

        override fun widgetRevision(): StateFlow<Int> = revision
    }

    @Test
    fun onlyOldPairRowsAndEveryRowWorks() {
        val preference = FakePreference()
        rule.setContent {
            TeleDriveTheme(darkTheme = false, dynamicColor = false) {
                Surface(
                    color = MaterialTheme.colorScheme.background,
                    modifier = Modifier.fillMaxSize()
                ) {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        SettingsGroup {
                            transferWidgetRows(preference)
                        }
                    }
                }
            }
        }
        rule.onNodeWithText("Show transfer widget").assertIsDisplayed()
        rule.onNodeWithText("Transfer widget style").assertIsDisplayed()
        rule.onNodeWithText("Bubble").assertIsDisplayed()
        rule.onNodeWithText("Transfer widget color").assertIsDisplayed()
        // No family names anywhere user-visible.
        rule.onNodeWithText("Clean Card", substring = true)
            .assertDoesNotExist()
        rule.onNodeWithText("Capsule", substring = true)
            .assertDoesNotExist()
        rule.onNodeWithText("Pranto Island", substring = true)
            .assertDoesNotExist()

        // Style dialog offers exactly the pair and applies.
        rule.onNodeWithText("Transfer widget style").performClick()
        rule.onNodeWithText("Bottom strip").assertIsDisplayed()
        rule.onNodeWithText("Bottom strip").performClick()
        rule.runOnIdle {
            assertEquals(
                TransferWidgetStyle.BOTTOM_STRIP, preference.style
            )
        }
        // Colour dialog applies a preset.
        rule.onNodeWithText("Transfer widget color").performClick()
        rule.onNodeWithText("Green").assertIsDisplayed()
        rule.onNodeWithText("Green").performClick()
        rule.runOnIdle {
            assertEquals(TransferWidgetColor.GREEN, preference.color)
        }
        // Master switch toggles.
        rule.onNodeWithText("Show transfer widget").performClick()
        rule.runOnIdle {
            assertEquals(false, preference.enabledState)
        }
    }

    @Test
    fun renderSettingsPhoneWidthLightDark() {
        render("widget-settings-360-light", dark = false)
        render("widget-settings-360-dark", dark = true)
    }

    private fun render(name: String, dark: Boolean) {
        val preference = FakePreference()
        val scene = ImageComposeScene(
            width = 720,
            height = 900,
            density = Density(2f)
        ) {
            TeleDriveTheme(darkTheme = dark, dynamicColor = false) {
                Surface(
                    color = MaterialTheme.colorScheme.background,
                    contentColor = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.fillMaxSize()
                ) {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        SettingsGroup {
                            transferWidgetRows(preference)
                        }
                    }
                }
            }
        }
        try {
            val data = scene.render().encodeToData(EncodedImageFormat.PNG)
            assertTrue("render produced no PNG for $name", data != null)
            val dir = File(
                System.getenv("WIDGET_SHOT_DIR")
                    ?: "build/widget-screenshots"
            ).apply { mkdirs() }
            File(dir, "$name.png").writeBytes(data!!.bytes)
        } finally {
            scene.close()
        }
    }
}
