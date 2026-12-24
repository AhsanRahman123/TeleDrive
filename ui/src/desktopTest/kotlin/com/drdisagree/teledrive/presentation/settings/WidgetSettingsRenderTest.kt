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
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import com.drdisagree.teledrive.domain.model.TransferWidgetKind
import com.drdisagree.teledrive.domain.model.WidgetColourSpec
import com.drdisagree.teledrive.domain.model.defaultWidgetColour
import com.drdisagree.teledrive.presentation.platform.TransferBubblePreference
import com.drdisagree.teledrive.presentation.theme.TeleDriveTheme
import java.io.File
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.jetbrains.skia.EncodedImageFormat
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

/**
 * vc263 Settings UI proof at phone width: the hidden state is
 * said out loud with a Show button (the vc262 trap), Reset place
 * exists, and the colour sheet shows the painted-face preview
 * with the Face control above the fold.
 */
@OptIn(ExperimentalTestApi::class)
class WidgetSettingsRenderTest {

    @get:Rule
    val rule = createComposeRule()

    private class FakePreference : TransferBubblePreference {
        val enabledKinds = TransferWidgetKind.entries.toMutableSet()
        val hiddenKinds = mutableSetOf(TransferWidgetKind.CAPSULE)
        val colours = mutableMapOf<TransferWidgetKind, WidgetColourSpec>()
        val revision = MutableStateFlow(0)
        var resetKind: TransferWidgetKind? = null

        override fun isEnabled(): Boolean = true
        override fun setEnabled(value: Boolean) {}
        override fun supportsWidgetFamily(): Boolean = true
        override fun enabledWidgetKinds(): Set<TransferWidgetKind> =
            enabledKinds.toSet()

        override fun setWidgetKindEnabled(
            kind: TransferWidgetKind,
            enabled: Boolean
        ) {
            if (enabled) {
                enabledKinds += kind
                hiddenKinds -= kind
            } else {
                enabledKinds -= kind
            }
            revision.value++
        }

        override fun widgetColour(kind: TransferWidgetKind): WidgetColourSpec =
            colours[kind] ?: defaultWidgetColour(kind)

        override fun setWidgetColour(
            kind: TransferWidgetKind,
            spec: WidgetColourSpec
        ) {
            colours[kind] = spec
            revision.value++
        }

        override fun setWidgetColourForAll(spec: WidgetColourSpec) {
            TransferWidgetKind.entries.forEach { colours[it] = spec }
            revision.value++
        }

        override fun widgetHidden(kind: TransferWidgetKind): Boolean =
            kind in hiddenKinds

        override fun setWidgetHidden(
            kind: TransferWidgetKind,
            hidden: Boolean
        ) {
            if (hidden) hiddenKinds += kind else hiddenKinds -= kind
            revision.value++
        }

        override fun resetWidgetPlacement(kind: TransferWidgetKind) {
            resetKind = kind
            hiddenKinds -= kind
            revision.value++
        }

        override fun widgetFamilyRevision(): StateFlow<Int> = revision
    }

    @Test
    fun hiddenStateIsSaidOutLoudWithShowAndReset() {
        val preference = FakePreference()
        rule.setContent {
            TeleDriveTheme(darkTheme = false, dynamicColor = false) {
                Surface(
                    color = MaterialTheme.colorScheme.background,
                    modifier = Modifier.fillMaxSize()
                ) {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        SettingsGroup {
                            transferWidgetFamilyRows(preference)
                        }
                    }
                }
            }
        }
        rule.onNodeWithText(
            "Hidden — Show brings it back", substring = true
        ).assertIsDisplayed()
        rule.onNodeWithText("Show").assertIsDisplayed()
        rule.onNodeWithText("Show").performClick()
        rule.runOnIdle {
            assertFalse(
                TransferWidgetKind.CAPSULE in preference.hiddenKinds
            )
        }
        rule.onAllNodesWithText("Reset place", substring = true)
            .onFirst().assertIsDisplayed()
    }

    @Test
    fun colourSheetShowsPreviewAndFaceAboveFold() {
        val preference = FakePreference()
        rule.setContent {
            TeleDriveTheme(darkTheme = false, dynamicColor = false) {
                Surface(
                    color = MaterialTheme.colorScheme.background,
                    modifier = Modifier.fillMaxSize()
                ) {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        SettingsGroup {
                            transferWidgetFamilyRows(preference)
                        }
                    }
                }
            }
        }
        rule.onNodeWithText("Capsule colour").performClick()
        rule.onNodeWithText("Face").assertIsDisplayed()
        rule.onNodeWithText("App theme").assertIsDisplayed()
        rule.onNodeWithText("when idle").assertIsDisplayed()
        rule.onNodeWithText("Uploading").assertIsDisplayed()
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
            height = 1600,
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
                            transferWidgetFamilyRows(preference)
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
