package com.drdisagree.teledrive.presentation.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.drdisagree.teledrive.presentation.theme.space
import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.common_retry

/**
 * vc240: the legacy bare spinner now delegates to the shared
 * [FileLoading], so every existing caller tells its stage in plain
 * words instead of spinning unexplained. Callers that know the file
 * name / stage / progress should call [FileLoading] directly.
 */
@Composable
fun LoadingState(
    modifier: Modifier = Modifier,
    stage: LoadingStage = LoadingStage.OPENING,
    name: String? = null
) {
    FileLoading(
        state = FileLoadingState(stage = stage, name = name),
        modifier = modifier
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun EmptyState(
    icon: ImageVector,
    title: String,
    description: String? = null,
    modifier: Modifier = Modifier,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(space.xxl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(56.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(space.lg))
        Text(
            text = title,
            style = MaterialTheme.typography.titleLarge,
            textAlign = TextAlign.Center
        )
        description?.let {
            Spacer(Modifier.height(space.sm))
            Text(
                text = it,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(20.dp))
            Button(onClick = onAction, shapes = ButtonDefaults.shapes()) {
                Text(actionLabel)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ErrorState(
    message: String,
    modifier: Modifier = Modifier,
    onRetry: (() -> Unit)? = null
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(space.xxl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text(
            text = message,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.error,
            textAlign = TextAlign.Center
        )
        onRetry?.let {
            Spacer(Modifier.height(space.lg))
            Button(
                onClick = it,
                shapes = ButtonDefaults.shapes()
            ) { Text(stringResource(Res.string.common_retry)) }
        }
    }
}

/**
 * vc260: a first load that has not produced anything after this long
 * is treated as failed, not as "still opening". The vc259 folder-count
 * query could wedge Files/Gallery/Backup/Home on an endless Opening /
 * Loading screen with no way out; every section now swaps the spinner
 * for a plain error with Retry once this passes. Generous on purpose:
 * a cold start rebuilding the index on a slow phone is legitimately
 * slow, but it is not fifteen-seconds-with-nothing slow.
 */
const val LOAD_TIMEOUT_MS: Long = 15_000L

/** True once [loading] has stayed true for [LOAD_TIMEOUT_MS]. */
fun loadTimedOut(loading: Boolean, elapsedMs: Long): Boolean =
    loading && elapsedMs >= LOAD_TIMEOUT_MS

@Composable
fun rememberLoadTimedOut(loading: Boolean, retryKey: Any? = Unit): Boolean {
    var timedOut by remember(retryKey) { mutableStateOf(false) }
    LaunchedEffect(loading, retryKey) {
        if (loading) {
            delay(LOAD_TIMEOUT_MS)
            timedOut = true
        } else {
            timedOut = false
        }
    }
    return timedOut && loading
}
