package com.drdisagree.teledrive.presentation.settings

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.Spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.drdisagree.teledrive.core.transfer.FastUploadLoginDetail
import com.drdisagree.teledrive.core.transfer.FastUploadLoginState
import com.drdisagree.teledrive.presentation.theme.space

/**
 * vc285: the second-login row is never a dead tap again.
 * vc284 wired the row to enableNow(), which early-returns
 * when Ready, and to a literal no-op while Enabling, so
 * Pranto's tap changed nothing on screen. The row now
 * always opens this detail sheet: state in plain words,
 * account and device name, a recheck that really verifies,
 * and a remove action with confirmation. Every control
 * here works; nothing is for show.
 */

internal fun fastUploadStateTitle(
    state: FastUploadLoginState,
    proxyEnabled: Boolean
): String = when {
    proxyEnabled -> "Blocked — proxy is on"
    state is FastUploadLoginState.Enabling ->
        "Setting up second login…"
    state is FastUploadLoginState.Ready -> "Second login ready"
    state is FastUploadLoginState.NeedsPassword ->
        "Needs your 2FA password"
    state is FastUploadLoginState.Failed -> "Second login failed"
    state is FastUploadLoginState.Blocked -> "Blocked"
    else -> "Second login not set up"
}

internal fun fastUploadStateDescription(
    state: FastUploadLoginState,
    proxyEnabled: Boolean,
    encryptFiles: Boolean
): String = when {
    proxyEnabled ->
        "Fast upload cannot run while a proxy is on. " +
            "Turn the proxy off, then recheck."
    state is FastUploadLoginState.Enabling ->
        "Telegram is confirming the second login" +
            if (state.attempt > 0) {
                " (try ${state.attempt})"
            } else {
                ""
            } +
            ". This usually takes a few seconds."
    state is FastUploadLoginState.Ready ->
        "Large uploads will show “Fast upload” with the " +
            "lane count." +
            if (encryptFiles) {
                " Encryption is on, so large encrypted " +
                    "files still use Normal upload."
            } else {
                ""
            }
    state is FastUploadLoginState.NeedsPassword ->
        "Telegram asks for your two-step verification " +
            "password to finish the second login."
    state is FastUploadLoginState.Failed -> state.reason
    state is FastUploadLoginState.Blocked -> state.reason
    else ->
        "Set it up now so large uploads can use the " +
            "fast lanes. Until then they use Normal upload."
}

/**
 * The Settings row. Pressed feedback is clipped to the
 * row's own 16 dp corners (background colour animates and
 * the row settles slightly) — never a rectangular flash.
 */
@Composable
internal fun FastUploadSecondLoginRow(
    subtitle: String,
    onClick: () -> Unit,
    interactionSource: MutableInteractionSource =
        remember { MutableInteractionSource() }
) {
    val pressed by interactionSource.collectIsPressedAsState()
    val container by animateColorAsState(
        targetValue = if (pressed) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        },
        animationSpec = spring(stiffness = Spring.StiffnessMedium),
        label = "secondLoginRowContainer"
    )
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.985f else 1f,
        animationSpec = spring(stiffness = Spring.StiffnessMedium),
        label = "secondLoginRowScale"
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = space.md, vertical = space.xs)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .clip(RoundedCornerShape(16.dp))
            .background(container)
            .clickable(
                interactionSource = interactionSource,
                indication = ripple(),
                role = Role.Button,
                onClick = onClick
            )
            .padding(horizontal = space.lg, vertical = space.md),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                "Fast upload second login",
                style = MaterialTheme.typography.bodyLarge
            )
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.width(space.md))
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun FastUploadLoginDetailSheet(
    detail: FastUploadLoginDetail,
    proxyEnabled: Boolean,
    encryptFiles: Boolean,
    fastUploadEnabled: Boolean,
    onDismiss: () -> Unit,
    onRecheck: () -> Unit,
    onSetUp: () -> Unit,
    onEnterPassword: () -> Unit,
    onRemove: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(
            skipPartiallyExpanded = true
        )
    ) {
        FastUploadLoginDetailContent(
            detail = detail,
            proxyEnabled = proxyEnabled,
            encryptFiles = encryptFiles,
            fastUploadEnabled = fastUploadEnabled,
            onDismiss = onDismiss,
            onRecheck = onRecheck,
            onSetUp = onSetUp,
            onEnterPassword = onEnterPassword,
            onRemove = onRemove
        )
    }
}

@Composable
internal fun FastUploadLoginDetailContent(
    detail: FastUploadLoginDetail,
    proxyEnabled: Boolean,
    encryptFiles: Boolean,
    fastUploadEnabled: Boolean,
    onDismiss: () -> Unit,
    onRecheck: () -> Unit,
    onSetUp: () -> Unit,
    onEnterPassword: () -> Unit,
    onRemove: () -> Unit
) {
    val state = detail.state
    val enabling = state is FastUploadLoginState.Enabling
    val working = detail.busy || enabling
    var showRemoveConfirm by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 8.dp)
            .navigationBarsPadding()
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Fast upload second login",
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = onDismiss) { Text("Close") }
        }
        Spacer(Modifier.height(space.md))

        // State card: colour, title and words animate
        // together whenever the login state changes.
        val dotColor by animateColorAsState(
            targetValue = when {
                proxyEnabled ||
                    state is FastUploadLoginState.Blocked ||
                    state is FastUploadLoginState.Failed ->
                    MaterialTheme.colorScheme.error
                state is FastUploadLoginState.Ready ->
                    MaterialTheme.colorScheme.primary
                enabling ||
                    state is FastUploadLoginState.NeedsPassword ->
                    MaterialTheme.colorScheme.tertiary
                else -> MaterialTheme.colorScheme.outline
            },
            animationSpec = spring(
                stiffness = Spring.StiffnessMediumLow
            ),
            label = "secondLoginDot"
        )
        val cardColor by animateColorAsState(
            targetValue = if (state is FastUploadLoginState.Ready &&
                !proxyEnabled
            ) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceContainerHigh
            },
            animationSpec = spring(
                stiffness = Spring.StiffnessMediumLow
            ),
            label = "secondLoginCard"
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(cardColor)
                .padding(space.lg)
        ) {
            AnimatedContent(
                targetState = fastUploadStateTitle(state, proxyEnabled) to
                    fastUploadStateDescription(
                        state, proxyEnabled, encryptFiles
                    ),
                transitionSpec = {
                    (fadeIn(spring(stiffness = Spring.StiffnessMedium)) +
                        slideInVertically(
                            spring(stiffness = Spring.StiffnessMedium)
                        ) { it / 3 }) togetherWith
                        (fadeOut() + slideOutVertically { -it / 3 })
                },
                label = "secondLoginStateText"
            ) { (title, description) ->
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            modifier = Modifier
                                .size(12.dp)
                                .clip(CircleShape)
                                .background(dotColor)
                        )
                        Spacer(Modifier.width(space.md))
                        Text(
                            title,
                            style = MaterialTheme.typography.titleMedium
                        )
                    }
                    Spacer(Modifier.height(space.xs))
                    Text(
                        description,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme
                            .colorScheme.onSurfaceVariant
                    )
                }
            }
            AnimatedVisibility(
                visible = working,
                enter = expandVertically(
                    spring(stiffness = Spring.StiffnessMediumLow)
                ) + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                Row(
                    modifier = Modifier.padding(top = space.md),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(20.dp),
                        strokeWidth = 2.5.dp
                    )
                    Spacer(Modifier.width(space.md))
                    Text(
                        if (enabling) {
                            "Setting up… keep this screen open " +
                                "or close it; setup continues."
                        } else {
                            "Working… checking with Telegram."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme
                            .colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        Spacer(Modifier.height(space.lg))
        DetailInfoRow(
            "Account",
            detail.accountName ?: "This Telegram account"
        )
        DetailInfoRow("Device name", detail.deviceName)
        DetailInfoRow(
            "On this phone",
            if (detail.hasStoredSession) {
                "Second login saved"
            } else {
                "No second login saved"
            }
        )
        DetailInfoRow(
            "Fast upload",
            if (fastUploadEnabled) "On" else "Off"
        )

        AnimatedVisibility(
            visible = detail.actionMessage != null,
            enter = expandVertically(
                spring(stiffness = Spring.StiffnessMediumLow)
            ) + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            Column {
                Spacer(Modifier.height(space.md))
                Text(
                    detail.actionMessage.orEmpty(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(
                            MaterialTheme.colorScheme.primaryContainer
                        )
                        .padding(space.lg)
                )
            }
        }

        Spacer(Modifier.height(space.lg))
        val primaryLabel: String
        val primaryAction: () -> Unit
        when {
            working -> {
                primaryLabel = if (enabling) {
                    "Setting up…"
                } else {
                    "Working…"
                }
                primaryAction = {}
            }
            state is FastUploadLoginState.NeedsPassword -> {
                primaryLabel = "Enter 2FA password"
                primaryAction = onEnterPassword
            }
            !fastUploadEnabled -> {
                primaryLabel = "Set up second login"
                primaryAction = onSetUp
            }
            state is FastUploadLoginState.NotEnabled -> {
                primaryLabel = "Set up second login"
                primaryAction = onRecheck
            }
            else -> {
                primaryLabel = "Recheck second login"
                primaryAction = onRecheck
            }
        }
        Button(
            onClick = primaryAction,
            enabled = !working,
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(52.dp)
        ) {
            if (working) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onPrimary
                )
                Spacer(Modifier.width(space.md))
            }
            Text(primaryLabel)
        }

        val canRemove = detail.hasStoredSession ||
            state is FastUploadLoginState.Ready ||
            state is FastUploadLoginState.NeedsPassword
        AnimatedVisibility(
            visible = canRemove,
            enter = expandVertically(
                spring(stiffness = Spring.StiffnessMediumLow)
            ) + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            Column {
                Spacer(Modifier.height(space.md))
                OutlinedButton(
                    onClick = { showRemoveConfirm = true },
                    enabled = !working,
                    shape = RoundedCornerShape(16.dp),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                ) {
                    Text("Remove second login")
                }
                if (enabling) {
                    Text(
                        "Remove becomes available when setup " +
                            "finishes.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme
                            .colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = space.xs)
                    )
                }
            }
        }
        Spacer(Modifier.height(space.lg))
    }

    if (showRemoveConfirm) {
        AlertDialog(
            onDismissRequest = { showRemoveConfirm = false },
            title = { Text("Remove second login?") },
            text = {
                Text(
                    "The second login (“${detail.deviceName}”) " +
                        "will be logged out and removed from " +
                        "this phone, and Fast upload will turn " +
                        "off. Uploads go back to Normal upload. " +
                        "You can set it up again any time.",
                    style = MaterialTheme.typography.bodyMedium
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showRemoveConfirm = false
                        onRemove()
                    },
                    colors = ButtonDefaults.textButtonColors(
                        contentColor = MaterialTheme.colorScheme.error
                    )
                ) { Text("Remove") }
            },
            dismissButton = {
                TextButton(
                    onClick = { showRemoveConfirm = false }
                ) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun DetailInfoRow(label: String, value: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(0.4f)
        )
        Text(
            value,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.weight(0.6f)
        )
    }
}
