package com.drdisagree.teledrive.presentation.settings

import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.drdisagree.teledrive.presentation.components.ChoiceDialog
import com.drdisagree.teledrive.presentation.components.GroupedListScope
import com.drdisagree.teledrive.presentation.platform.TransferBubblePreference
import com.drdisagree.teledrive.presentation.platform.TransferWidgetColor
import com.drdisagree.teledrive.presentation.platform.TransferWidgetStyle
import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.settings_show_transfer_bubble
import com.drdisagree.teledrive.resources.settings_show_transfer_bubble_subtitle
import com.drdisagree.teledrive.resources.settings_transfer_widget_color
import com.drdisagree.teledrive.resources.settings_transfer_widget_style
import com.drdisagree.teledrive.resources.settings_transfer_widget_style_bubble
import com.drdisagree.teledrive.resources.settings_transfer_widget_style_strip
import com.drdisagree.teledrive.resources.settings_widget_color_app_accent
import com.drdisagree.teledrive.resources.settings_widget_color_blue
import com.drdisagree.teledrive.resources.settings_widget_color_graphite
import com.drdisagree.teledrive.resources.settings_widget_color_green
import com.drdisagree.teledrive.resources.settings_widget_color_orange
import com.drdisagree.teledrive.resources.settings_widget_color_purple
import org.jetbrains.compose.resources.stringResource

/**
 * Transfer-widget settings rows (vc264): the restored pair
 * only — master switch, Bubble / Bottom strip style, and the
 * colour preset both shells share. Every choice applies live,
 * including while the widget is hidden to its Show pill (the
 * pill then reveals the new style). No other widget choices
 * exist on Android.
 */
fun GroupedListScope.transferWidgetRows(
    preference: TransferBubblePreference
) {
    add {
        val revision = preference.widgetRevision()
            ?.collectAsState()?.value ?: 0
        var enabled by remember(revision) {
            mutableStateOf(preference.isEnabled())
        }
        SettingsSwitchRow(
            title = stringResource(Res.string.settings_show_transfer_bubble),
            subtitle = stringResource(
                Res.string.settings_show_transfer_bubble_subtitle
            ),
            checked = enabled,
            onChange = { value ->
                enabled = value
                preference.setEnabled(value)
            }
        )
    }
    add {
        val revision = preference.widgetRevision()
            ?.collectAsState()?.value ?: 0
        var style by remember(revision) {
            mutableStateOf(preference.widgetStyle())
        }
        var showDialog by remember { mutableStateOf(false) }
        SettingsClickRow(
            title = stringResource(Res.string.settings_transfer_widget_style),
            subtitle = when (style) {
                TransferWidgetStyle.BUBBLE -> stringResource(
                    Res.string.settings_transfer_widget_style_bubble
                )
                TransferWidgetStyle.BOTTOM_STRIP -> stringResource(
                    Res.string.settings_transfer_widget_style_strip
                )
            },
            onClick = { showDialog = true }
        )
        if (showDialog) {
            ChoiceDialog(
                title = stringResource(
                    Res.string.settings_transfer_widget_style
                ),
                options = listOf(
                    TransferWidgetStyle.BUBBLE to stringResource(
                        Res.string.settings_transfer_widget_style_bubble
                    ),
                    TransferWidgetStyle.BOTTOM_STRIP to stringResource(
                        Res.string.settings_transfer_widget_style_strip
                    )
                ),
                selected = style,
                onSelect = { choice ->
                    showDialog = false
                    style = choice
                    preference.setWidgetStyle(choice)
                },
                onDismiss = { showDialog = false }
            )
        }
    }
    add {
        val revision = preference.widgetRevision()
            ?.collectAsState()?.value ?: 0
        var color by remember(revision) {
            mutableStateOf(preference.widgetColor())
        }
        var showDialog by remember { mutableStateOf(false) }
        SettingsClickRow(
            title = stringResource(Res.string.settings_transfer_widget_color),
            subtitle = when (color) {
                TransferWidgetColor.APP_ACCENT -> stringResource(
                    Res.string.settings_widget_color_app_accent
                )
                TransferWidgetColor.ORANGE -> stringResource(
                    Res.string.settings_widget_color_orange
                )
                TransferWidgetColor.BLUE -> stringResource(
                    Res.string.settings_widget_color_blue
                )
                TransferWidgetColor.GREEN -> stringResource(
                    Res.string.settings_widget_color_green
                )
                TransferWidgetColor.PURPLE -> stringResource(
                    Res.string.settings_widget_color_purple
                )
                TransferWidgetColor.GRAPHITE -> stringResource(
                    Res.string.settings_widget_color_graphite
                )
            },
            onClick = { showDialog = true }
        )
        if (showDialog) {
            ChoiceDialog(
                title = stringResource(
                    Res.string.settings_transfer_widget_color
                ),
                options = listOf(
                    TransferWidgetColor.APP_ACCENT to stringResource(
                        Res.string.settings_widget_color_app_accent
                    ),
                    TransferWidgetColor.ORANGE to stringResource(
                        Res.string.settings_widget_color_orange
                    ),
                    TransferWidgetColor.BLUE to stringResource(
                        Res.string.settings_widget_color_blue
                    ),
                    TransferWidgetColor.GREEN to stringResource(
                        Res.string.settings_widget_color_green
                    ),
                    TransferWidgetColor.PURPLE to stringResource(
                        Res.string.settings_widget_color_purple
                    ),
                    TransferWidgetColor.GRAPHITE to stringResource(
                        Res.string.settings_widget_color_graphite
                    )
                ),
                selected = color,
                onSelect = { choice ->
                    showDialog = false
                    color = choice
                    preference.setWidgetColor(choice)
                },
                onDismiss = { showDialog = false }
            )
        }
    }
}
