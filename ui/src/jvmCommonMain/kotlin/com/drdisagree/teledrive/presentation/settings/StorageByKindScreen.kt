package com.drdisagree.teledrive.presentation.settings

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.drdisagree.teledrive.domain.model.ChannelStorageUsage
import com.drdisagree.teledrive.domain.model.aggregateStorageByKind
import com.drdisagree.teledrive.domain.model.visibleStorageByKind
import com.drdisagree.teledrive.domain.repository.ChannelRepository
import com.drdisagree.teledrive.domain.repository.FileRepository
import com.drdisagree.teledrive.presentation.common.Formatters
import com.drdisagree.teledrive.presentation.components.EmptyState
import com.drdisagree.teledrive.presentation.components.LoadingState
import com.drdisagree.teledrive.presentation.components.TooltipIconButton
import com.drdisagree.teledrive.presentation.components.chartColor
import com.drdisagree.teledrive.presentation.components.label
import com.drdisagree.teledrive.presentation.components.liftedTopAppBarColors
import com.drdisagree.teledrive.presentation.navigation.LocalBottomBarInset
import com.drdisagree.teledrive.presentation.theme.space
import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.common_back
import com.drdisagree.teledrive.resources.file_count
import com.drdisagree.teledrive.resources.storage_by_kind_active_channel
import com.drdisagree.teledrive.resources.storage_by_kind_empty
import com.drdisagree.teledrive.resources.storage_by_kind_explainer
import com.drdisagree.teledrive.resources.storage_by_kind_local_only
import com.drdisagree.teledrive.resources.storage_by_kind_local_only_detail
import com.drdisagree.teledrive.resources.storage_by_kind_not_indexed
import com.drdisagree.teledrive.resources.storage_by_kind_row_detail
import com.drdisagree.teledrive.resources.storage_by_kind_title
import com.drdisagree.teledrive.resources.storage_by_kind_total
import com.drdisagree.teledrive.resources.storage_by_kind_trash
import com.drdisagree.teledrive.resources.storage_by_kind_unknown_channel
import com.drdisagree.teledrive.resources.storage_by_kind_unknown_channel_detail
import kotlin.math.roundToInt
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import org.koin.compose.viewmodel.koinViewModel

/**
 * vc235 item 22: space used per channel by file kind — video, audio,
 * photo, document, archive, other — with counts and sizes, counted from
 * the local index. Nothing is downloaded to build this page.
 */
class StorageByKindViewModel(
    fileRepository: FileRepository,
    channelRepository: ChannelRepository
) : ViewModel() {

    /** Null while the first index aggregate is still loading. */
    val channels: StateFlow<List<ChannelStorageUsage>?> = combine(
        fileRepository.observeStorageByChannelAndKind(),
        channelRepository.observeChannels()
    ) { rows, channels -> visibleStorageByKind(aggregateStorageByKind(rows, channels)) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StorageByKindScreen(
    onBack: () -> Unit,
    viewModel: StorageByKindViewModel = koinViewModel()
) {
    val channels by viewModel.channels.collectAsStateWithLifecycle()

    Scaffold(
        topBar = {
            TopAppBar(
                colors = liftedTopAppBarColors(false),
                title = { Text(stringResource(Res.string.storage_by_kind_title)) },
                navigationIcon = {
                    TooltipIconButton(
                        tooltip = stringResource(Res.string.common_back),
                        onClick = onBack
                    ) {
                        androidx.compose.material3.Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(Res.string.common_back)
                        )
                    }
                }
            )
        }
    ) { padding ->
        val list = channels
        when {
            list == null -> LoadingState(modifier = Modifier.padding(padding))
            list.isEmpty() -> EmptyState(
                icon = Icons.Filled.Storage,
                title = stringResource(Res.string.storage_by_kind_title),
                description = stringResource(Res.string.storage_by_kind_empty),
                modifier = Modifier.padding(padding)
            )
            else -> LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = padding.calculateTopPadding())
                    .padding(horizontal = space.lg),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(
                    top = space.sm,
                    bottom = space.xl + padding.calculateBottomPadding() +
                        LocalBottomBarInset.current
                )
            ) {
                item(key = "scope") {
                    // vc278 Note 80: every count names its scope; zero
                    // channels/kinds are not rendered as tables.
                    Text(
                        text = "All drives on Telegram: " +
                            Formatters.bytes(list.sumOf { it.totalBytes }) +
                            " · " + list.sumOf { it.totalFiles } +
                            " files indexed on this phone. " +
                            "Each card below is one drive only.",
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.padding(bottom = space.sm)
                    )
                }
                item(key = "explainer") {
                    Text(
                        text = stringResource(Res.string.storage_by_kind_explainer),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = space.md)
                    )
                }
                itemsIndexed(list, key = { _, it -> it.chatId?.toString() ?: "local" }) { index, usage ->
                    ChannelStorageCard(usage, number = index + 1)
                    Spacer(Modifier.height(space.md))
                }
            }
        }
    }
}

@Composable
private fun ChannelStorageCard(usage: ChannelStorageUsage, number: Int) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
        ),
        shape = MaterialTheme.shapes.extraLarge
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            val title = when {
                usage.isLocalOnly -> stringResource(Res.string.storage_by_kind_local_only)
                usage.channel != null -> usage.channel!!.displayName
                else -> stringResource(
                    Res.string.storage_by_kind_unknown_channel,
                    usage.chatId ?: 0L
                )
            }
            com.drdisagree.teledrive.presentation.components.NumberPill(
                number = number,
                kindLabel = "Channel"
            )
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.semantics { heading() }
            )
            val subtitle = when {
                usage.channel?.isActive == true ->
                    stringResource(Res.string.storage_by_kind_active_channel)
                usage.isLocalOnly ->
                    stringResource(Res.string.storage_by_kind_local_only_detail)
                usage.channel == null ->
                    stringResource(Res.string.storage_by_kind_unknown_channel_detail)
                else -> null
            }
            subtitle?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary
                )
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = stringResource(
                    Res.string.storage_by_kind_total,
                    Formatters.bytes(usage.totalBytes),
                    pluralStringResource(
                        Res.plurals.file_count,
                        usage.totalFiles,
                        usage.totalFiles
                    )
                ),
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (usage.indexMayBeIncomplete) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = stringResource(Res.string.storage_by_kind_not_indexed),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(12.dp))
            usage.kinds.forEachIndexed { kindIndex, kind ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(12.dp)
                            .clip(CircleShape)
                            .background(kind.category.chartColor())
                    )
                    Spacer(Modifier.width(12.dp))
                    com.drdisagree.teledrive.presentation.components.NumberPill(
                        number = kindIndex + 1
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = kind.category.label(),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = stringResource(
                                Res.string.storage_by_kind_row_detail,
                                pluralStringResource(
                                    Res.plurals.file_count,
                                    kind.fileCount,
                                    kind.fileCount
                                ),
                                (kind.shareOf(usage.totalBytes) * 100).roundToInt()
                            ),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Text(
                        text = Formatters.bytes(kind.totalBytes),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1
                    )
                }
            }
            if (usage.trashedFiles > 0) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = stringResource(
                        Res.string.storage_by_kind_trash,
                        Formatters.bytes(usage.trashedBytes),
                        pluralStringResource(
                            Res.plurals.file_count,
                            usage.trashedFiles,
                            usage.trashedFiles
                        )
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}
