package com.drdisagree.teledrive.presentation.settings

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxHeight
import com.drdisagree.teledrive.presentation.components.DesktopVerticalScrollbar
import com.drdisagree.teledrive.presentation.components.DesktopScrollEdgeControls
import kotlinx.coroutines.launch
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.IconButton
import androidx.compose.material3.Switch
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import com.drdisagree.teledrive.core.media.LyricsSourcePrefs
import com.drdisagree.teledrive.resources.settings_fast_upload
import com.drdisagree.teledrive.resources.settings_fast_upload_lanes
import com.drdisagree.teledrive.resources.settings_fast_upload_subtitle
import com.drdisagree.teledrive.resources.settings_lyrics_romanization
import com.drdisagree.teledrive.resources.storage_by_kind_subtitle
import com.drdisagree.teledrive.resources.storage_by_kind_title
import com.drdisagree.teledrive.resources.settings_lyrics_romanization_chinese
import com.drdisagree.teledrive.resources.settings_lyrics_romanization_japanese
import com.drdisagree.teledrive.resources.settings_lyrics_romanization_korean
import com.drdisagree.teledrive.resources.settings_lyrics_romanization_subtitle
import com.drdisagree.teledrive.resources.settings_lyrics_sources
import com.drdisagree.teledrive.resources.settings_lyrics_timing_offset
import com.drdisagree.teledrive.resources.settings_lyrics_timing_offset_reset
import com.drdisagree.teledrive.resources.settings_lyrics_timing_offset_subtitle
import com.drdisagree.teledrive.resources.settings_lyrics_sources_subtitle
import com.drdisagree.teledrive.resources.settings_lyrics_source_move_down
import com.drdisagree.teledrive.resources.settings_lyrics_source_move_up
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import com.drdisagree.teledrive.presentation.components.TooltipIconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import com.drdisagree.teledrive.presentation.components.SwipeDismissSnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.OutlinedTextField
import com.drdisagree.teledrive.resources.settings_player_style
import com.drdisagree.teledrive.resources.settings_player_style_arc
import com.drdisagree.teledrive.resources.settings_video_player_style
import com.drdisagree.teledrive.resources.settings_video_player_style_arc
import com.drdisagree.teledrive.resources.settings_video_player_style_stock
import com.drdisagree.teledrive.resources.settings_player_style_classic
import com.drdisagree.teledrive.resources.settings_player_style_expressive
import com.drdisagree.teledrive.resources.settings_player_style_immersive
import com.drdisagree.teledrive.resources.settings_player_style_metrolist
import com.drdisagree.teledrive.resources.settings_player_style_stock
import com.drdisagree.teledrive.resources.settings_player_style_ytm_rs
import com.drdisagree.teledrive.resources.settings_player_pill
import com.drdisagree.teledrive.resources.settings_image_filmstrip
import com.drdisagree.teledrive.resources.settings_image_filmstrip_subtitle
import com.drdisagree.teledrive.resources.settings_player_icon_color
import com.drdisagree.teledrive.resources.settings_player_icon_color_black
import com.drdisagree.teledrive.resources.settings_player_icon_color_theme
import com.drdisagree.teledrive.resources.settings_player_icon_color_white
import com.drdisagree.teledrive.resources.settings_player_pill_subtitle
import com.drdisagree.teledrive.resources.settings_player_theme_transparent
import com.drdisagree.teledrive.resources.settings_double_tap_seek
import com.drdisagree.teledrive.resources.settings_double_tap_seek_seconds
import com.drdisagree.teledrive.resources.settings_double_tap_seek_custom
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import org.jetbrains.compose.resources.StringArrayResource
import org.jetbrains.compose.resources.stringArrayResource
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.unit.dp
import org.koin.compose.koinInject
import org.koin.compose.viewmodel.koinViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.drdisagree.teledrive.domain.model.AccentColor
import com.drdisagree.teledrive.domain.model.AccentLevel
import com.drdisagree.teledrive.domain.model.AppLanguage
import com.drdisagree.teledrive.resources.settings_delete_after_upload
import com.drdisagree.teledrive.resources.settings_keep_folder_structure
import com.drdisagree.teledrive.resources.settings_keep_folder_structure_summary
import com.drdisagree.teledrive.resources.settings_delete_after_upload_summary
import com.drdisagree.teledrive.resources.settings_auto_remove_managed_copies
import com.drdisagree.teledrive.resources.settings_auto_remove_managed_copies_summary
import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.language_english
import com.drdisagree.teledrive.resources.language_labels
import com.drdisagree.teledrive.resources.language_chinese
import com.drdisagree.teledrive.resources.language_spanish
import com.drdisagree.teledrive.resources.language_portuguese_br
import com.drdisagree.teledrive.resources.language_russian
import com.drdisagree.teledrive.resources.language_system
import com.drdisagree.teledrive.resources.settings_language
import com.drdisagree.teledrive.resources.backup_folder_remove_message
import com.drdisagree.teledrive.resources.backup_folder_subtitle
import com.drdisagree.teledrive.resources.backup_interval_labels
import com.drdisagree.teledrive.resources.backup_interval_with_sweep
import com.drdisagree.teledrive.resources.backup_size_limit_labels
import com.drdisagree.teledrive.resources.common_back
import com.drdisagree.teledrive.resources.common_clear
import com.drdisagree.teledrive.resources.common_storage_channels
import com.drdisagree.teledrive.resources.lock_timeout_labels
import com.drdisagree.teledrive.resources.rebuild_indexed_files
import com.drdisagree.teledrive.resources.settings_add_another_folder
import com.drdisagree.teledrive.resources.settings_app_lock
import com.drdisagree.teledrive.resources.settings_archived_shortcut
import com.drdisagree.teledrive.resources.settings_reset_remembered_state
import com.drdisagree.teledrive.resources.settings_reset_remembered_state_subtitle
import com.drdisagree.teledrive.resources.settings_thumbnail_pills
import com.drdisagree.teledrive.resources.settings_thumbnail_pills_subtitle
import com.drdisagree.teledrive.resources.settings_auto_clear_trash
import com.drdisagree.teledrive.resources.settings_auto_lock
import com.drdisagree.teledrive.resources.settings_automatic_backup
import com.drdisagree.teledrive.resources.settings_back_new_media_instantly
import com.drdisagree.teledrive.resources.settings_background_playback
import com.drdisagree.teledrive.resources.settings_pdf_engine
import com.drdisagree.teledrive.resources.preview_pdf_engine_builtin
import com.drdisagree.teledrive.resources.preview_pdf_engine_pdfium
import com.drdisagree.teledrive.resources.settings_preview_background
import com.drdisagree.teledrive.resources.settings_preview_background_theme
import com.drdisagree.teledrive.resources.settings_preview_background_black
import com.drdisagree.teledrive.resources.settings_player_theme
import com.drdisagree.teledrive.resources.settings_player_theme_dark
import com.drdisagree.teledrive.resources.settings_player_theme_light
import com.drdisagree.teledrive.resources.settings_backup_folders_title
import com.drdisagree.teledrive.resources.settings_backup_interval
import com.drdisagree.teledrive.resources.settings_backup_results
import com.drdisagree.teledrive.resources.settings_block_screenshots
import com.drdisagree.teledrive.resources.settings_cache_current_size
import com.drdisagree.teledrive.resources.settings_cache_limit
import com.drdisagree.teledrive.resources.settings_change_passphrase
import com.drdisagree.teledrive.resources.settings_choose_folder_device
import com.drdisagree.teledrive.resources.settings_compact_layout
import com.drdisagree.teledrive.resources.settings_confirm_removing_lock
import com.drdisagree.teledrive.resources.settings_debug_logging
import com.drdisagree.teledrive.resources.settings_dynamic_color
import com.drdisagree.teledrive.resources.settings_accent_color
import com.drdisagree.teledrive.resources.settings_accent_level
import com.drdisagree.teledrive.resources.settings_refresh_rate
import com.drdisagree.teledrive.resources.settings_refresh_rate_summary
import com.drdisagree.teledrive.resources.settings_refresh_rate_unsupported_title
import com.drdisagree.teledrive.resources.settings_refresh_rate_unsupported
import com.drdisagree.teledrive.resources.accent_color_labels
import com.drdisagree.teledrive.resources.accent_level_labels
import com.drdisagree.teledrive.resources.settings_encrypt_thumbnails
import com.drdisagree.teledrive.resources.settings_encrypt_uploads
import com.drdisagree.teledrive.resources.settings_encryption_stays_off
import com.drdisagree.teledrive.resources.settings_exclusions
import com.drdisagree.teledrive.resources.settings_failures
import com.drdisagree.teledrive.resources.settings_files_folders_skipped_backup
import com.drdisagree.teledrive.resources.settings_files_sealed_leaving_device
import com.drdisagree.teledrive.resources.settings_files_stay_telegram_channel
import com.drdisagree.teledrive.resources.settings_folder_unreadable
import com.drdisagree.teledrive.resources.settings_free_up_space_title
import com.drdisagree.teledrive.resources.settings_gallery_grid_columns
import com.drdisagree.teledrive.resources.settings_gallery_grid_view
import com.drdisagree.teledrive.resources.settings_grid_columns
import com.drdisagree.teledrive.resources.settings_grid_view
import com.drdisagree.teledrive.resources.settings_hidden_shortcut
import com.drdisagree.teledrive.resources.settings_hides_app_screenshots_screen
import com.drdisagree.teledrive.resources.settings_key_backup_stored
import com.drdisagree.teledrive.resources.settings_link_previews
import com.drdisagree.teledrive.resources.settings_link_previews_subtitle
import com.drdisagree.teledrive.resources.settings_local_copies_files_already
import com.drdisagree.teledrive.resources.settings_log
import com.drdisagree.teledrive.resources.settings_log_telegram
import com.drdisagree.teledrive.resources.settings_no_folders_selected
import com.drdisagree.teledrive.resources.settings_no_recovery_passphrase
import com.drdisagree.teledrive.resources.settings_only_charging
import com.drdisagree.teledrive.resources.settings_parallel_transfers
import com.drdisagree.teledrive.resources.settings_play_videos_load_instead
import com.drdisagree.teledrive.resources.settings_protects_cached_previews_device
import com.drdisagree.teledrive.resources.settings_proxy
import com.drdisagree.teledrive.resources.settings_proxy_subtitle
import com.drdisagree.teledrive.resources.settings_reading_channel
import com.drdisagree.teledrive.resources.settings_rebuild_index_telegram
import com.drdisagree.teledrive.resources.settings_recent_files
import com.drdisagree.teledrive.resources.settings_recent_files_subtitle
import com.drdisagree.teledrive.resources.settings_remove
import com.drdisagree.teledrive.resources.settings_remove_backup_folder
import com.drdisagree.teledrive.resources.settings_removes_session_stored_api
import com.drdisagree.teledrive.resources.settings_require_fingerprint_screen_lock
import com.drdisagree.teledrive.resources.settings_required_before_encrypt
import com.drdisagree.teledrive.resources.settings_restore_encryption_key
import com.drdisagree.teledrive.resources.settings_restores_file_list
import com.drdisagree.teledrive.resources.settings_retry_attempts
import com.drdisagree.teledrive.resources.settings_set
import com.drdisagree.teledrive.resources.settings_set_passphrase
import com.drdisagree.teledrive.resources.settings_share_debug_log
import com.drdisagree.teledrive.resources.settings_share_debug_log_subtitle
import com.drdisagree.teledrive.resources.settings_shown_channels_private_owned
import com.drdisagree.teledrive.resources.settings_shows_archived_collection_home
import com.drdisagree.teledrive.resources.settings_shows_hidden_collection_home
import com.drdisagree.teledrive.resources.settings_skip_files_larger_than
import com.drdisagree.teledrive.resources.settings_state_connected
import com.drdisagree.teledrive.resources.settings_state_connecting
import com.drdisagree.teledrive.resources.settings_state_syncing
import com.drdisagree.teledrive.resources.settings_state_waiting_network
import com.drdisagree.teledrive.resources.settings_stream_downloading
import com.drdisagree.teledrive.resources.settings_switch_drives_create_another
import com.drdisagree.teledrive.resources.settings_telegram_account
import com.drdisagree.teledrive.resources.settings_theme
import com.drdisagree.teledrive.resources.settings_tighter_list_rows_without
import com.drdisagree.teledrive.resources.settings_transfers_wi_fi_only
import com.drdisagree.teledrive.resources.settings_transfers_wi_fi_only_summary
import com.drdisagree.teledrive.resources.settings_turn_off_app_lock
import com.drdisagree.teledrive.resources.settings_unlock_files_encrypted_earlier
import com.drdisagree.teledrive.resources.settings_uploads_photos_videos_soon
import com.drdisagree.teledrive.resources.settings_uploads_stay_unencrypted_set
import com.drdisagree.teledrive.resources.settings_use_wallpaper_colors_available
import com.drdisagree.teledrive.resources.settings_wi_fi_only
import com.drdisagree.teledrive.resources.settings_wi_fi_only_summary
import com.drdisagree.teledrive.resources.theme_dark
import com.drdisagree.teledrive.resources.theme_labels
import com.drdisagree.teledrive.resources.theme_light
import com.drdisagree.teledrive.resources.theme_system
import com.drdisagree.teledrive.resources.trash_clear_labels
import com.drdisagree.teledrive.core.telegram.TelegramConnectionState
import com.drdisagree.teledrive.domain.model.AppTheme
import com.drdisagree.teledrive.domain.model.PlayerIconColor
import com.drdisagree.teledrive.domain.model.PlayerBackingStrength
import com.drdisagree.teledrive.domain.model.PlayerTheme
import com.drdisagree.teledrive.domain.model.PdfEngine
import com.drdisagree.teledrive.domain.model.PreviewBackgroundMode
import com.drdisagree.teledrive.domain.model.LayoutDensity
import com.drdisagree.teledrive.domain.model.ViewMode
import com.drdisagree.teledrive.presentation.platform.LocalDownloadLocationConfigurable
import com.drdisagree.teledrive.presentation.theme.space
import com.drdisagree.teledrive.core.transfer.FastUploadLoginDetail
import com.drdisagree.teledrive.core.transfer.FastUploadLoginState
import com.drdisagree.teledrive.presentation.platform.LocalDisplayRefreshRateController
import com.drdisagree.teledrive.presentation.platform.LocalFastUploadController
import androidx.compose.ui.text.input.PasswordVisualTransformation
import com.drdisagree.teledrive.resources.settings_download_location
import com.drdisagree.teledrive.resources.settings_download_location_default
import com.drdisagree.teledrive.resources.settings_download_location_reset
import com.drdisagree.teledrive.presentation.platform.LocalDeleteConsentLauncher
import com.drdisagree.teledrive.presentation.platform.LocalStandardFolders
import com.drdisagree.teledrive.presentation.platform.LocalDeviceOwnerGate
import com.drdisagree.teledrive.presentation.platform.LocalFileSharer
import com.drdisagree.teledrive.presentation.platform.LocalFolderPicker
import com.drdisagree.teledrive.presentation.platform.LocalPlatformCapabilities
import com.drdisagree.teledrive.presentation.platform.LocalTransferBubblePreference
import com.drdisagree.teledrive.presentation.platform.PickResult
import com.drdisagree.teledrive.presentation.common.UiText
import com.drdisagree.teledrive.presentation.common.CollectSnackbarMessages
import com.drdisagree.teledrive.presentation.common.Formatters
import com.drdisagree.teledrive.presentation.components.ChoiceDialog
import com.drdisagree.teledrive.presentation.components.ConfirmDialog
import com.drdisagree.teledrive.presentation.components.LoadingState
import com.drdisagree.teledrive.presentation.components.liftedTopAppBarColors
import com.drdisagree.teledrive.presentation.components.rememberToolbarLift

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SettingsSectionScreen(
    section: SettingsSectionType,
    onOpenChannels: () -> Unit,
    onBack: () -> Unit,
    onOpenExclusions: () -> Unit,
    onOpenProxy: () -> Unit,
    onOpenCacheManager: (String) -> Unit,
    onOpenDownloadedFiles: () -> Unit = {},
    onOpenStorageByKind: () -> Unit = {},
    onLoggedOut: () -> Unit,
    viewModel: SettingsViewModel = koinViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var confirmLogout by remember { mutableStateOf(false) }

    val deleteConsentLauncher = LocalDeleteConsentLauncher.current

    CollectSnackbarMessages(viewModel.messages, snackbarHostState)
    val fileSharer = LocalFileSharer.current
    val logChooserTitle = stringResource(Res.string.settings_share_debug_log)
    LaunchedEffect(Unit) {
        viewModel.shareRequests.collect { request ->
            fileSharer.share(request.paths, request.mimeType, logChooserTitle)
        }
    }
    LaunchedEffect(Unit) {
        viewModel.deleteConsentRequests.collect { request ->
            deleteConsentLauncher.launch(request) { granted ->
                if (granted) viewModel.freeUpSpace()
            }
        }
    }

    val scrollState = rememberScrollState()
    val lifted by rememberToolbarLift(scrollState)

    Scaffold(
        snackbarHost = { SwipeDismissSnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                colors = liftedTopAppBarColors(lifted),
                title = {
                    Text(
                        when (section) {
                            SettingsSectionType.THUMBNAILS -> "Thumbnail manager"
                            SettingsSectionType.STORAGE_EXPLORER -> "Storage Explorer"
                            else -> stringResource(section.titleRes)
                        }
                    )
                },
                navigationIcon = {
                    TooltipIconButton(tooltip = stringResource(Res.string.common_back), onClick = onBack) {
                        Icon(
                            Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(Res.string.common_back)
                        )
                    }
                }
            )
        }
    ) { padding ->
        if (state.loading) {
            LoadingState(modifier = Modifier.padding(padding))
            return@Scaffold
        }
        if (section == SettingsSectionType.THUMBNAILS) {
            ThumbnailManagerScreen(
                onBack = onBack,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = padding.calculateTopPadding())
            )
        } else if (section == SettingsSectionType.STORAGE_EXPLORER) {
            StorageExplorerScreen(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = padding.calculateTopPadding())
            )
        } else {
            Box(modifier = Modifier.fillMaxSize()) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(end = 10.dp)
                        .padding(top = padding.calculateTopPadding())
                        .verticalScroll(scrollState)
                ) {
                    Spacer(Modifier.height(space.sm))
                    when (section) {
                        SettingsSectionType.ACCOUNT -> AccountSection(
                            onPickChannel = onOpenChannels,
                            state = state,
                            viewModel = viewModel,
                            onLogout = { confirmLogout = true }
                        )

                        SettingsSectionType.BACKUP -> BackupSection(
                            state = state,
                            viewModel = viewModel,
                            onOpenExclusions = onOpenExclusions
                        )

                        SettingsSectionType.STORAGE -> StorageSection(
                            state = state,
                            viewModel = viewModel,
                            onOpenCacheManager = onOpenCacheManager,
                            onOpenDownloadedFiles = onOpenDownloadedFiles,
                            onOpenStorageByKind = onOpenStorageByKind
                        )

                        SettingsSectionType.THUMBNAILS -> Unit
                        SettingsSectionType.STORAGE_EXPLORER -> Unit

                        SettingsSectionType.PERMISSIONS ->
                            PermissionsSection(viewModel.permissionChecker)

                        SettingsSectionType.SECURITY -> SecuritySection(state, viewModel)
                        SettingsSectionType.APPEARANCE -> AppearanceSection(state, viewModel)
                        SettingsSectionType.PLAYBACK -> PlaybackSection(state, viewModel)
                        SettingsSectionType.NOTIFICATIONS -> NotificationsSection(state, viewModel)
                        SettingsSectionType.ADVANCED -> AdvancedSection(
                            state = state,
                            viewModel = viewModel,
                            onOpenProxy = onOpenProxy
                        )
                        SettingsSectionType.ABOUT -> AboutSection(state, viewModel)
                    }
                    Spacer(Modifier.height(space.xl + padding.calculateBottomPadding()))
                }
                    DesktopScrollEdgeControls(
                        state = scrollState,
                        modifier = Modifier.align(Alignment.TopEnd).padding(top = 8.dp, end = 14.dp)
                    )
                DesktopVerticalScrollbar(
                    state = scrollState,
                    modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight()
                )
            }
        }
    }

    if (confirmLogout) {
        ConfirmDialog(
            title = stringResource(Res.string.settings_log_telegram),
            message = stringResource(Res.string.settings_files_stay_telegram_channel),
            confirmLabel = stringResource(Res.string.settings_log),
            destructive = true,
            onConfirm = {
                confirmLogout = false
                viewModel.logout(onLoggedOut)
            },
            onDismiss = { confirmLogout = false }
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun AccountSection(
    state: SettingsUiState,
    viewModel: SettingsViewModel,
    onPickChannel: () -> Unit,
    onLogout: () -> Unit
) {
    val indexedSoFar by viewModel.indexedSoFar.collectAsStateWithLifecycle()

    SettingsGroup {
        add {
            // vc240 item 17: account identity is information, not a
            // dead button.
            SettingsInfoRow(
                title = state.user?.let {
                    listOf(it.firstName, it.lastName).filter(String::isNotBlank)
                        .joinToString(" ")
                } ?: stringResource(Res.string.settings_telegram_account),
                subtitle = buildString {
                    state.user?.phoneNumber?.let { append("+$it · ") }
                    append(
                        when (state.connection) {
                            TelegramConnectionState.READY -> stringResource(Res.string.settings_state_connected)
                            TelegramConnectionState.UPDATING -> stringResource(Res.string.settings_state_syncing)
                            TelegramConnectionState.CONNECTING -> stringResource(Res.string.settings_state_connecting)
                            TelegramConnectionState.WAITING_FOR_NETWORK ->
                                stringResource(Res.string.settings_state_waiting_network)
                        }
                    )
                    if (state.user?.isPremium == true) append(" · Premium (4 GB uploads)")
                }
            )
        }
        add {
            SettingsClickRow(
                title = stringResource(Res.string.settings_rebuild_index_telegram),
                subtitle = when {
                    state.syncing && indexedSoFar > 0 -> pluralStringResource(
                        Res.plurals.rebuild_indexed_files,
                        indexedSoFar,
                        indexedSoFar
                    )
                    state.syncing -> stringResource(Res.string.settings_reading_channel)
                    else -> stringResource(Res.string.settings_restores_file_list)
                },
                onClick = { if (!state.syncing) viewModel.resync() },
                trailing = if (state.syncing) {
                    { LoadingIndicator(modifier = Modifier.size(24.dp)) }
                } else null
            )
        }
        add {
            SettingsClickRow(
                title = stringResource(Res.string.common_storage_channels),
                subtitle = stringResource(Res.string.settings_switch_drives_create_another),
                onClick = onPickChannel
            )
        }
        add {
            SettingsClickRow(
                title = stringResource(Res.string.settings_log),
                subtitle = stringResource(Res.string.settings_removes_session_stored_api),
                titleColor = MaterialTheme.colorScheme.error,
                onClick = onLogout
            )
        }
    }
}

@Composable
private fun BackupSection(
    state: SettingsUiState,
    viewModel: SettingsViewModel,
    onOpenExclusions: () -> Unit
) {
    val prefs = state.preferences
    var folderToRemove by remember { mutableStateOf<String?>(null) }
    val folderUnreadableMessage = UiText.Resource(Res.string.settings_folder_unreadable)
    val folderPicker = LocalFolderPicker.current
    val onPickBackupFolder = {
        folderPicker.pick { result ->
            when (result) {
                is PickResult.Canceled -> Unit
                is PickResult.Unreadable -> viewModel.notify(folderUnreadableMessage)
                is PickResult.Picked -> viewModel.addBackupFolder(result.path)
            }
        }
    }
    var showIntervalDialog by remember { mutableStateOf(false) }
    var showSizeLimitDialog by remember { mutableStateOf(false) }

    if (showIntervalDialog) {
        ChoiceDialog(
            title = stringResource(Res.string.settings_backup_interval),
            options = intervalOptions.map { it to intervalLabel(it) },
            selected = prefs.backupIntervalHours,
            onSelect = { hours ->
                showIntervalDialog = false
                viewModel.update { it.copy(backupIntervalHours = hours) }
            },
            onDismiss = { showIntervalDialog = false }
        )
    }
    if (showSizeLimitDialog) {
        ChoiceDialog(
            title = stringResource(Res.string.settings_skip_files_larger_than),
            options = sizeLimitOptions.map { it to sizeLimitLabel(it) },
            selected = prefs.backupMaxFileSizeMb,
            onSelect = { limit ->
                showSizeLimitDialog = false
                viewModel.update { it.copy(backupMaxFileSizeMb = limit) }
            },
            onDismiss = { showSizeLimitDialog = false }
        )
    }

    folderToRemove?.let { folder ->
        ConfirmDialog(
            title = stringResource(Res.string.settings_remove_backup_folder),
            message = stringResource(Res.string.backup_folder_remove_message, folder),
            confirmLabel = stringResource(Res.string.settings_remove),
            destructive = true,
            onConfirm = {
                folderToRemove = null
                viewModel.removeBackupFolder(folder)
            },
            onDismiss = { folderToRemove = null }
        )
    }

    SettingsGroup {
        add {
            SettingsSwitchRow(
                title = stringResource(Res.string.settings_automatic_backup),
                checked = prefs.autoBackupEnabled,
                onChange = { value ->
                    viewModel.update { it.copy(autoBackupEnabled = value) }
                }
            )
        }
        add(visible = prefs.autoBackupEnabled) {
            SettingsSwitchRow(
                title = stringResource(Res.string.settings_back_new_media_instantly),
                subtitle = stringResource(Res.string.settings_uploads_photos_videos_soon),
                checked = prefs.instantBackupEnabled,
                onChange = { value ->
                    viewModel.update { it.copy(instantBackupEnabled = value) }
                }
            )
        }
        add {
            SettingsClickRow(
                title = stringResource(Res.string.settings_backup_interval),
                subtitle = if (prefs.instantBackupEnabled && prefs.autoBackupEnabled) {
                    stringResource(
                        Res.string.backup_interval_with_sweep,
                        intervalLabel(prefs.backupIntervalHours)
                    )
                } else {
                    intervalLabel(prefs.backupIntervalHours)
                },
                onClick = { showIntervalDialog = true }
            )
        }
        add {
            SettingsSwitchRow(
                title = stringResource(Res.string.settings_wi_fi_only),
                subtitle = stringResource(Res.string.settings_wi_fi_only_summary),
                checked = prefs.backupWifiOnly,
                onChange = { value -> viewModel.update { it.copy(backupWifiOnly = value) } }
            )
        }
        add {
            SettingsSwitchRow(
                title = stringResource(Res.string.settings_only_charging),
                checked = prefs.backupChargingOnly,
                onChange = { value ->
                    viewModel.update { it.copy(backupChargingOnly = value) }
                }
            )
        }
        add {
            SettingsClickRow(
                title = stringResource(Res.string.settings_skip_files_larger_than),
                subtitle = sizeLimitLabel(prefs.backupMaxFileSizeMb),
                onClick = { showSizeLimitDialog = true }
            )
        }
        add {
            SettingsClickRow(
                title = stringResource(Res.string.settings_exclusions),
                subtitle = stringResource(Res.string.settings_files_folders_skipped_backup),
                onClick = onOpenExclusions
            )
        }
    }
    Spacer(Modifier.height(16.dp))
    SettingsSectionTitle(stringResource(Res.string.settings_backup_folders_title))

    val backupFolders by viewModel.backupFolders.collectAsStateWithLifecycle()

    if (prefs.autoBackupEnabled && backupFolders.isEmpty()) {
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.errorContainer,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp)
        ) {
            Text(
                text = stringResource(Res.string.settings_no_folders_selected),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.padding(16.dp)
            )
        }
        Spacer(Modifier.height(8.dp))
    }

    val standardFolders = LocalStandardFolders.current
    val standardPaths = standardFolders.map { it.path }.toSet()
    val customFolders = backupFolders.filterNot { it in standardPaths }
    SettingsGroup {
        standardFolders.forEach { folder ->
            add {
                SettingsSwitchRow(
                    title = stringResource(folder.label),
                    subtitle = folder.path,
                    checked = folder.path in backupFolders,
                    onChange = { checked ->
                        if (checked) {
                            viewModel.addBackupFolder(folder.path)
                        } else {
                            viewModel.removeBackupFolder(folder.path)
                        }
                    }
                )
            }
        }
        customFolders.forEach { folder ->
            add {
                SettingsClickRow(
                    title = folder.substringAfterLast('/'),
                    subtitle = stringResource(Res.string.backup_folder_subtitle, folder),
                    onClick = { folderToRemove = folder }
                )
            }
        }
        add {
            SettingsClickRow(
                title = stringResource(Res.string.settings_add_another_folder),
                subtitle = stringResource(Res.string.settings_choose_folder_device),
                onClick = { onPickBackupFolder() }
            )
        }
    }
}

@Composable
private fun StorageSection(
    state: SettingsUiState,
    viewModel: SettingsViewModel,
    onOpenCacheManager: (String) -> Unit,
    onOpenDownloadedFiles: () -> Unit = {},
    onOpenStorageByKind: () -> Unit = {}
) {
    val prefs = state.preferences
    val strandedCopies by viewModel.strandedUploadCopies.collectAsStateWithLifecycle()
    // vc244: re-measure on every Storage section entry; the last
    // numbers stay visible while the fresh measure runs.
    LaunchedEffect(Unit) { viewModel.refreshCacheStats() }
    // vc202 (notes 7+8): the whole public download folder, counted on its
    // own — this row's number is the folder total, never added into the
    // cache total or the Android App-info comparison.
    val storageExplorer = koinInject<com.drdisagree.teledrive.domain.repository.StorageExplorerRepository>()
    var downloadedTotal by remember { mutableStateOf<Long?>(null) }
    var downloadedCount by remember { mutableStateOf(0) }
    LaunchedEffect(Unit) {
        val inventory = storageExplorer.downloadedFiles()
        downloadedTotal = inventory.totalBytes
        downloadedCount = inventory.fileCount
    }
    var showTrashDialog by remember { mutableStateOf(false) }

    if (showTrashDialog) {
        ChoiceDialog(
            title = stringResource(Res.string.settings_auto_clear_trash),
            options = trashDayOptions.map { it to trashDaysLabel(it) },
            selected = prefs.trashAutoClearDays,
            onSelect = { days ->
                showTrashDialog = false
                viewModel.update { it.copy(trashAutoClearDays = days) }
            },
            onDismiss = { showTrashDialog = false }
        )
    }

    val downloadLocationConfigurable = LocalDownloadLocationConfigurable.current
    val downloadFolderPicker = LocalFolderPicker.current
    val autoRemoveManagedCopies = LocalPlatformCapabilities.current.supportsAutoBackup
    SettingsGroup {
        add(visible = downloadLocationConfigurable) {
            SettingsClickRow(
                title = stringResource(Res.string.settings_download_location),
                subtitle = prefs.downloadDirectory
                    ?: stringResource(Res.string.settings_download_location_default),
                onClick = {
                    downloadFolderPicker.pick { result ->
                        when (result) {
                            is PickResult.Picked ->
                                viewModel.update { it.copy(downloadDirectory = result.path) }
                            // vc240 item 17: unreadable pick is said.
                            is PickResult.Unreadable -> viewModel.notify(
                                UiText.Resource(Res.string.settings_folder_unreadable)
                            )
                            is PickResult.Canceled -> Unit
                        }
                    }
                }
            )
        }
        add(visible = downloadLocationConfigurable && prefs.downloadDirectory != null) {
            SettingsClickRow(
                title = stringResource(Res.string.settings_download_location_reset),
                subtitle = stringResource(Res.string.settings_download_location_default),
                onClick = { viewModel.update { it.copy(downloadDirectory = null) } }
            )
        }
        add {
            // vc280: flat downloads option, beside download location.
            SettingsSwitchRow(
                title = stringResource(Res.string.settings_keep_folder_structure),
                subtitle = stringResource(Res.string.settings_keep_folder_structure_summary),
                checked = prefs.keepFolderStructure,
                onChange = { value ->
                    viewModel.update { it.copy(keepFolderStructure = value) }
                }
            )
        }
        add(visible = !autoRemoveManagedCopies) {
            SettingsSwitchRow(
                title = stringResource(Res.string.settings_delete_after_upload),
                subtitle = stringResource(Res.string.settings_delete_after_upload_summary),
                checked = prefs.deleteAfterUpload,
                onChange = { value ->
                    viewModel.update { it.copy(deleteAfterUpload = value) }
                }
            )
        }
        add(visible = autoRemoveManagedCopies) {
            SettingsSwitchRow(
                title = stringResource(Res.string.settings_auto_remove_managed_copies),
                subtitle = stringResource(Res.string.settings_auto_remove_managed_copies_summary),
                checked = true,
                onChange = {},
                enabled = false
            )
        }
        add {
            // vc202 (note 7): Pranto's two-row model. This row is the whole
            // download folder and opens the downloaded-files section —
            // NOT the cache screen. Cache lives only behind Manage cache.
            SettingsClickRow(
                title = "Files you've downloaded",
                subtitle = downloadedTotal?.let { total ->
                    "${Formatters.bytes(total)} · $downloadedCount files in your Downloads folder"
                } ?: "Counting your Downloads folder…",
                onClick = { onOpenDownloadedFiles() }
            )
        }
        add {
            // vc188 Note 6 §3: permanent counter — shown even at 0, so a
            // stranded upload copy can never again hide behind silence.
            // Tapping opens the Local copies tab, whose existing consent
            // flow handles CONSENT_REQUIRED copies.
            SettingsClickRow(
                title = strandedCopies?.let { "Copies left after upload: ${it.count}" }
                    ?: "Copies left after upload: counting…",
                subtitle = when {
                    strandedCopies == null -> "Counting copies left after upload…"
                    strandedCopies!!.count > 0 ->
                        "${Formatters.bytes(strandedCopies!!.measuredBytes)} still on this device — tap to review"
                    else -> "No uploaded copies are waiting to be removed"
                },
                onClick = { onOpenCacheManager("LOCAL_COPIES") }
            )
        }
        add {
            // vc235 item 22: per-channel space by kind, from the index.
            SettingsClickRow(
                title = stringResource(Res.string.storage_by_kind_title),
                subtitle = stringResource(Res.string.storage_by_kind_subtitle),
                onClick = { onOpenStorageByKind() }
            )
        }
        add {
            SettingsClickRow(
                title = "Manage cache",
                // vc243: never 0 B as fact before the first measure lands.
                subtitle = if (state.cacheStats.measured) {
                    // vc263: piles AND total — never the piles figure
                    // alone beside Android's App-info total. Cache
                    // here is everything clearable (piles + other
                    // cache + code cache).
                    "${Formatters.bytes(state.cacheStats.clearableCacheBytes)} cache · " +
                        "${Formatters.bytes(state.cacheStats.totalOnPhoneBytes)} on this phone" +
                        if (state.cacheStats.partial) {
                            " (partial count — part could not be read)"
                        } else {
                            ""
                        }
                } else {
                    "Measuring storage…"
                },
                onClick = { onOpenCacheManager("ALL") }
            )
        }
        add {
            SettingsClickRow(
                title = "Manage thumbnail cache",
                subtitle = if (state.cacheStats.measured) {
                    Formatters.bytes(state.cacheStats.thumbnailBytes)
                } else {
                    "Measuring storage…"
                },
                onClick = { onOpenCacheManager("THUMBNAIL") }
            )
        }
        add {
            // vc202 (note 9): the limit explains itself, and changing it
            // enforces it straight away (the daily cleanup keeps it true
            // after that). It covers the whole cache — preview copies,
            // streamed parts and Telegram's downloaded copies — because
            // that is the cache that grows.
            Column {
                SettingsSliderRow(
                    title = stringResource(Res.string.settings_cache_limit),
                    value = prefs.maxCacheSizeMb / 256,
                    range = 1..16,
                    onChange = { value ->
                        viewModel.update { it.copy(maxCacheSizeMb = value * 256) }
                        viewModel.enforceCacheLimitNow(value * 256L * 1024 * 1024)
                    },
                    valueLabel = { Formatters.bytes(it * 256L * 1024 * 1024) }
                )
                Text(
                    "The most the counted cache may take: copies kept so files reopen fast — previews, " +
                        "streamed parts and Telegram's downloaded copies. Past this, the oldest go first. " +
                        "Old copies also expire on their own. Thumbnails are not counted in this limit — " +
                        "they have their own limit and their own row above. " +
                        "Files in your Downloads folder are not counted here either.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = space.lg, vertical = 4.dp)
                )
                if (prefs.cacheLimitMigrationNotePending) {
                    // vc243 plain note: the stored 1 GB limit from before
                    // was set to 256 MB once, so the cache stays light.
                    // The slider above already shows 256 MB; moving it
                    // is respected and never clamped again.
                    Row(
                        modifier = Modifier.padding(horizontal = space.lg, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "Your cache limit was set to 256 MB in this update " +
                                "(it was stored as 1 GB from before, so downloads " +
                                "kept growing). You can raise it again with the " +
                                "slider — your choice will stay.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(
                            onClick = {
                                viewModel.update {
                                    it.copy(cacheLimitMigrationNotePending = false)
                                }
                            }
                        ) { Text("Got it") }
                    }
                }
            }
        }
        add {
            SettingsClickRow(
                title = stringResource(Res.string.settings_auto_clear_trash),
                subtitle = trashDaysLabel(prefs.trashAutoClearDays),
                onClick = { showTrashDialog = true }
            )
        }
    }
}

@Composable
private fun SecuritySection(state: SettingsUiState, viewModel: SettingsViewModel) {
    val encryptionOffMessage = UiText.Resource(Res.string.settings_encryption_stays_off)
    val prefs = state.preferences
    val deviceOwnerGate = LocalDeviceOwnerGate.current
    val keyBackupWorking by viewModel.keyBackupWorking.collectAsStateWithLifecycle()
    val lockPromptTitle = stringResource(Res.string.settings_turn_off_app_lock)
    val lockPromptSubtitle = stringResource(Res.string.settings_confirm_removing_lock)
    var showLockTimeoutDialog by remember { mutableStateOf(false) }
    var showKeyBackupDialog by remember { mutableStateOf(false) }
    var showKeyRestoreDialog by remember { mutableStateOf(false) }
    val keyHint by viewModel.keyHint.collectAsStateWithLifecycle()
    var enablingEncryption by remember { mutableStateOf(false) }

    if (showKeyBackupDialog) {
        KeyBackupDialog(
            working = keyBackupWorking,
            onConfirm = { passphrase, hint ->
                showKeyBackupDialog = false
                viewModel.backUpEncryptionKey(passphrase, hint, enablingEncryption)
                enablingEncryption = false
            },
            onDismiss = {
                showKeyBackupDialog = false
                if (enablingEncryption) {
                    enablingEncryption = false
                    viewModel.notify(encryptionOffMessage)
                }
            }
        )
    }
    if (showKeyRestoreDialog) {
        KeyRestoreDialog(
            working = keyBackupWorking,
            hint = keyHint,
            onShowHint = viewModel::loadKeyHint,
            onConfirm = { passphrase ->
                showKeyRestoreDialog = false
                viewModel.restoreEncryptionKey(passphrase)
            },
            onDismiss = { showKeyRestoreDialog = false }
        )
    }

    if (prefs.encryptFiles && !prefs.keyBackupCreated) {
        KeyBackupWarning(
            onSetPassphrase = {
                enablingEncryption = false
                showKeyBackupDialog = true
            }
        )
        Spacer(Modifier.height(12.dp))
    }

    if (showLockTimeoutDialog) {
        ChoiceDialog(
            title = stringResource(Res.string.settings_auto_lock),
            options = lockTimeoutOptions.map { it to lockTimeoutLabel(it) },
            selected = prefs.autoLockTimeoutMinutes,
            onSelect = { minutes ->
                showLockTimeoutDialog = false
                viewModel.update { it.copy(autoLockTimeoutMinutes = minutes) }
            },
            onDismiss = { showLockTimeoutDialog = false }
        )
    }

    val capabilities = LocalPlatformCapabilities.current
    SettingsGroup {
        add(visible = capabilities.supportsAppLock) {
            SettingsSwitchRow(
                title = stringResource(Res.string.settings_app_lock),
                subtitle = stringResource(Res.string.settings_require_fingerprint_screen_lock),
                checked = prefs.appLockEnabled,
                onChange = { value ->
                    if (value) {
                        viewModel.update { it.copy(appLockEnabled = true) }
                    } else {
                        deviceOwnerGate.require(
                            title = lockPromptTitle,
                            subtitle = lockPromptSubtitle,
                            onDenied = { error ->
                                error?.let { viewModel.notify(UiText.Plain(it)) }
                            }
                        ) {
                            viewModel.update { it.copy(appLockEnabled = false) }
                        }
                    }
                }
            )
        }
        add(visible = capabilities.supportsAppLock && prefs.appLockEnabled) {
            SettingsClickRow(
                title = stringResource(Res.string.settings_auto_lock),
                subtitle = lockTimeoutLabel(prefs.autoLockTimeoutMinutes),
                onClick = { showLockTimeoutDialog = true }
            )
        }
        add(visible = capabilities.supportsScreenCaptureBlocking) {
            SettingsSwitchRow(
                title = stringResource(Res.string.settings_block_screenshots),
                subtitle = stringResource(Res.string.settings_hides_app_screenshots_screen),
                checked = prefs.blockScreenCapture,
                onChange = { value ->
                    viewModel.update { it.copy(blockScreenCapture = value) }
                }
            )
        }
        add {
            SettingsSwitchRow(
                title = stringResource(Res.string.settings_encrypt_uploads),
                subtitle = stringResource(Res.string.settings_files_sealed_leaving_device),
                checked = prefs.encryptFiles,
                onChange = { value ->
                    if (value) {
                        if (prefs.keyBackupCreated) {
                            viewModel.enableEncryption()
                        } else {
                            enablingEncryption = true
                            showKeyBackupDialog = true
                        }
                    } else {
                        viewModel.disableEncryption()
                    }
                }
            )
        }
        add(visible = prefs.encryptFiles) {
            SettingsClickRow(
                title = if (prefs.keyBackupCreated) {
                    stringResource(Res.string.settings_change_passphrase)
                } else {
                    stringResource(Res.string.settings_set_passphrase)
                },
                subtitle = if (prefs.keyBackupCreated) {
                    stringResource(Res.string.settings_key_backup_stored)
                } else {
                    stringResource(Res.string.settings_required_before_encrypt)
                },
                onClick = {
                    enablingEncryption = false
                    showKeyBackupDialog = true
                }
            )
        }
        add {
            SettingsClickRow(
                title = stringResource(Res.string.settings_restore_encryption_key),
                subtitle = stringResource(Res.string.settings_unlock_files_encrypted_earlier),
                onClick = { showKeyRestoreDialog = true }
            )
        }
        add {
            SettingsSwitchRow(
                title = stringResource(Res.string.settings_encrypt_thumbnails),
                subtitle = stringResource(Res.string.settings_protects_cached_previews_device),
                checked = prefs.encryptThumbnails,
                onChange = { value ->
                    viewModel.update { it.copy(encryptThumbnails = value) }
                }
            )
        }
    }
}

@Composable
private fun KeyBackupWarning(onSetPassphrase: () -> Unit) {
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.errorContainer,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Filled.Warning,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onErrorContainer
            )
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(Res.string.settings_no_recovery_passphrase),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onErrorContainer
                )
                Text(
                    text = stringResource(Res.string.settings_uploads_stay_unencrypted_set),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer
                )
            }
            Spacer(Modifier.width(12.dp))
            TextButton(onClick = onSetPassphrase) {
                Text(
                    text = stringResource(Res.string.settings_set),
                    color = MaterialTheme.colorScheme.onErrorContainer
                )
            }
        }
    }
}

@Composable
private fun AppearanceSection(state: SettingsUiState, viewModel: SettingsViewModel) {
    val prefs = state.preferences
    val capabilities = LocalPlatformCapabilities.current
    var showThemeDialog by remember { mutableStateOf(false) }
    var showAccentColorDialog by remember { mutableStateOf(false) }
    var showAccentLevelDialog by remember { mutableStateOf(false) }
    var showDisplayRefreshRateDialog by remember { mutableStateOf(false) }
    var unsupportedDisplayRefreshRate by remember { mutableStateOf<Int?>(null) }
    val displayRefreshRateController = LocalDisplayRefreshRateController.current
    val transferBubblePreference = LocalTransferBubblePreference.current
    val supportedRefreshRatesLabel = displayRefreshRateController?.supportedRates()
        ?.sorted()?.joinToString(" / ") { "$it Hz" }?.ifBlank { "none detected" } ?: "none detected"
    var showLanguageDialog by remember { mutableStateOf(false) }

    if (showThemeDialog) {
        ChoiceDialog(
            title = stringResource(Res.string.settings_theme),
            options = AppTheme.entries.zip(stringArrayResource(Res.array.theme_labels)),
            selected = prefs.theme,
            onSelect = { choice ->
                showThemeDialog = false
                viewModel.update { it.copy(theme = choice) }
            },
            onDismiss = { showThemeDialog = false }
        )
    }

    if (showAccentColorDialog) {
        ChoiceDialog(
            title = stringResource(Res.string.settings_accent_color),
            options = AccentColor.entries.zip(stringArrayResource(Res.array.accent_color_labels)),
            selected = prefs.accentColor,
            onSelect = { choice ->
                showAccentColorDialog = false
                viewModel.update { it.copy(accentColor = choice, dynamicColor = false) }
            },
            onDismiss = { showAccentColorDialog = false }
        )
    }

    if (showAccentLevelDialog) {
        ChoiceDialog(
            title = stringResource(Res.string.settings_accent_level),
            options = AccentLevel.entries.zip(stringArrayResource(Res.array.accent_level_labels)),
            selected = prefs.accentLevel,
            onSelect = { choice ->
                showAccentLevelDialog = false
                viewModel.update { it.copy(accentLevel = choice, dynamicColor = false) }
            },
            onDismiss = { showAccentLevelDialog = false }
        )
    }

    if (showDisplayRefreshRateDialog && displayRefreshRateController != null) {
        ChoiceDialog(
            title = stringResource(Res.string.settings_refresh_rate),
            options = listOf(60 to "60 Hz", 90 to "90 Hz", 120 to "120 Hz"),
            selected = prefs.displayRefreshRate,
            onSelect = { rate ->
                if (displayRefreshRateController.requestRefreshRate(rate)) {
                    showDisplayRefreshRateDialog = false
                    viewModel.update { it.copy(displayRefreshRate = rate) }
                } else {
                    unsupportedDisplayRefreshRate = rate
                }
            },
            onDismiss = { showDisplayRefreshRateDialog = false }
        )
    }

    unsupportedDisplayRefreshRate?.let { rate ->
        AlertDialog(
            onDismissRequest = { unsupportedDisplayRefreshRate = null },
            title = { Text(stringResource(Res.string.settings_refresh_rate_unsupported_title)) },
            text = {
                Text(
                    stringResource(
                        Res.string.settings_refresh_rate_unsupported,
                        rate,
                        supportedRefreshRatesLabel
                    )
                )
            },
            confirmButton = {
                TextButton(onClick = { unsupportedDisplayRefreshRate = null }) {
                    Text("OK")
                }
            }
        )
    }

    if (showLanguageDialog) {
        ChoiceDialog(
            title = stringResource(Res.string.settings_language),
            options = AppLanguage.entries.zip(stringArrayResource(Res.array.language_labels)),
            selected = prefs.language,
            onSelect = { choice ->
                showLanguageDialog = false
                viewModel.update { it.copy(language = choice) }
            },
            onDismiss = { showLanguageDialog = false }
        )
    }

    SettingsGroup {
        add {
            SettingsClickRow(
                title = stringResource(Res.string.settings_theme),
                subtitle = when (prefs.theme) {
                    AppTheme.LIGHT -> stringResource(Res.string.theme_light)
                    AppTheme.DARK -> stringResource(Res.string.theme_dark)
                    AppTheme.SYSTEM -> stringResource(Res.string.theme_system)
                },
                onClick = { showThemeDialog = true }
            )
        }
        add {
            SettingsClickRow(
                title = stringResource(Res.string.settings_accent_color),
                subtitle = stringArrayResource(Res.array.accent_color_labels)[prefs.accentColor.ordinal],
                onClick = { showAccentColorDialog = true }
            )
        }
        add {
            SettingsClickRow(
                title = stringResource(Res.string.settings_accent_level),
                subtitle = stringArrayResource(Res.array.accent_level_labels)[prefs.accentLevel.ordinal],
                onClick = { showAccentLevelDialog = true }
            )
        }
        add(visible = displayRefreshRateController != null) {
            SettingsClickRow(
                title = stringResource(Res.string.settings_refresh_rate),
                subtitle = stringResource(
                    Res.string.settings_refresh_rate_summary,
                    prefs.displayRefreshRate,
                    supportedRefreshRatesLabel
                ),
                onClick = { showDisplayRefreshRateDialog = true }
            )
        }
        // The floating transfer widget (bubble / bottom strip):
        // master switch, style and colour. The platform hook is
        // null on platforms without the widget, so the rows
        // never render there. Choices apply live.
        if (transferBubblePreference != null) {
            transferWidgetRows(transferBubblePreference)
        }
        add {
            SettingsClickRow(
                title = stringResource(Res.string.settings_language),
                subtitle = when (prefs.language) {
                    AppLanguage.SYSTEM -> stringResource(Res.string.language_system)
                    AppLanguage.ENGLISH -> stringResource(Res.string.language_english)
                    AppLanguage.RUSSIAN -> stringResource(Res.string.language_russian)
                    AppLanguage.PORTUGUESE_BR -> stringResource(Res.string.language_portuguese_br)
                    AppLanguage.CHINESE_SIMPLIFIED -> stringResource(Res.string.language_chinese)
                    AppLanguage.SPANISH -> stringResource(Res.string.language_spanish)
                },
                onClick = { showLanguageDialog = true }
            )
        }
        add(visible = capabilities.supportsDynamicColor) {
            SettingsSwitchRow(
                title = stringResource(Res.string.settings_dynamic_color),
                subtitle = stringResource(Res.string.settings_use_wallpaper_colors_available),
                checked = prefs.dynamicColor,
                onChange = { value -> viewModel.update { it.copy(dynamicColor = value) } }
            )
        }
        add {
            SettingsSwitchRow(
                title = stringResource(Res.string.settings_grid_view),
                checked = prefs.viewMode == ViewMode.GRID,
                onChange = { value ->
                    viewModel.update {
                        it.copy(viewMode = if (value) ViewMode.GRID else ViewMode.LIST)
                    }
                }
            )
        }
        add(visible = prefs.viewMode == ViewMode.GRID) {
            SettingsSliderRow(
                title = stringResource(Res.string.settings_grid_columns),
                value = prefs.gridSize,
                range = 2..6,
                onChange = { value -> viewModel.update { it.copy(gridSize = value) } }
            )
        }
        add {
            SettingsSwitchRow(
                title = stringResource(Res.string.settings_gallery_grid_view),
                checked = prefs.galleryViewMode == ViewMode.GRID,
                onChange = { value ->
                    viewModel.update {
                        it.copy(galleryViewMode = if (value) ViewMode.GRID else ViewMode.LIST)
                    }
                }
            )
        }
        add(visible = prefs.galleryViewMode == ViewMode.GRID) {
            SettingsSliderRow(
                title = stringResource(Res.string.settings_gallery_grid_columns),
                value = prefs.galleryGridSize,
                range = 2..6,
                onChange = { value -> viewModel.update { it.copy(galleryGridSize = value) } }
            )
        }
        // vc190 Note 5: this row must ALWAYS be present. It used to be gated on
        // Files/Gallery being in LIST mode, so with both in GRID/DETAILS the row
        // vanished while a persisted layoutDensity = COMPACT kept applying
        // app-wide — a one-way trap with no way to turn compact off. Compact's
        // consumers (FileListItem / FileDetailsItem / FolderRow) render in
        // every view mode, so no view-mode state justifies hiding its switch.
        add {
            SettingsSwitchRow(
                title = stringResource(Res.string.settings_compact_layout),
                subtitle = stringResource(Res.string.settings_tighter_list_rows_without),
                checked = prefs.layoutDensity == LayoutDensity.COMPACT,
                onChange = { value ->
                    viewModel.update {
                        it.copy(
                            layoutDensity = if (value) LayoutDensity.COMPACT
                            else LayoutDensity.COMFORTABLE
                        )
                    }
                }
            )
        }
        add {
            SettingsSwitchRow(
                title = stringResource(Res.string.settings_link_previews),
                subtitle = stringResource(Res.string.settings_link_previews_subtitle),
                checked = prefs.linkPreviews,
                onChange = { value -> viewModel.update { it.copy(linkPreviews = value) } }
            )
        }
        add {
            SettingsSwitchRow(
                title = stringResource(Res.string.settings_recent_files),
                subtitle = stringResource(Res.string.settings_recent_files_subtitle),
                checked = prefs.showRecentFiles,
                onChange = { value -> viewModel.update { it.copy(showRecentFiles = value) } }
            )
        }
        add {
            SettingsSwitchRow(
                title = stringResource(Res.string.settings_hidden_shortcut),
                subtitle = stringResource(Res.string.settings_shows_hidden_collection_home),
                checked = prefs.showHiddenFiles,
                onChange = { value -> viewModel.update { it.copy(showHiddenFiles = value) } }
            )
        }
        add {
            SettingsSwitchRow(
                title = stringResource(Res.string.settings_archived_shortcut),
                subtitle = stringResource(Res.string.settings_shows_archived_collection_home),
                checked = prefs.showArchivedFiles,
                onChange = { value ->
                    viewModel.update { it.copy(showArchivedFiles = value) }
                }
            )
        }
        add {
            SettingsSwitchRow(
                title = stringResource(Res.string.settings_thumbnail_pills),
                subtitle = stringResource(Res.string.settings_thumbnail_pills_subtitle),
                checked = prefs.showThumbnailPills,
                onChange = { value ->
                    viewModel.update { it.copy(showThumbnailPills = value) }
                }
            )
        }
        add {
            SettingsClickRow(
                title = stringResource(Res.string.settings_reset_remembered_state),
                subtitle = stringResource(
                    Res.string.settings_reset_remembered_state_subtitle
                ),
                onClick = { viewModel.update { it.copy(browsingState = "") } }
            )
        }
    }
}

@Composable
private fun PlaybackSection(state: SettingsUiState, viewModel: SettingsViewModel) {
    val prefs = state.preferences
    val isAndroid = LocalPlatformCapabilities.current.supportsTouchSelectionActionBar
    var showPdfEngineDialog by remember { mutableStateOf(false) }
    val pdfEngineOptions = listOf(
        PdfEngine.BUILTIN to stringResource(Res.string.preview_pdf_engine_builtin),
        PdfEngine.PDFIUM to stringResource(Res.string.preview_pdf_engine_pdfium)
    )
    if (showPdfEngineDialog) {
        ChoiceDialog(
            title = stringResource(Res.string.settings_pdf_engine),
            options = pdfEngineOptions,
            selected = prefs.pdfEngine,
            onSelect = { engine ->
                showPdfEngineDialog = false
                viewModel.update { it.copy(pdfEngine = engine) }
            },
            onDismiss = { showPdfEngineDialog = false }
        )
    }
    var showPreviewBackgroundDialog by remember { mutableStateOf(false) }
    val previewBackgroundOptions = listOf(
        PreviewBackgroundMode.THEME to stringResource(Res.string.settings_preview_background_theme),
        PreviewBackgroundMode.BLACK to stringResource(Res.string.settings_preview_background_black)
    )
    if (showPreviewBackgroundDialog) {
        ChoiceDialog(
            title = stringResource(Res.string.settings_preview_background),
            options = previewBackgroundOptions,
            selected = prefs.previewBackgroundMode,
            onSelect = { mode ->
                showPreviewBackgroundDialog = false
                viewModel.update { it.copy(previewBackgroundMode = mode) }
            },
            onDismiss = { showPreviewBackgroundDialog = false }
        )
    }
    var showDoubleTapSeekDialog by remember { mutableStateOf(false) }
    if (showDoubleTapSeekDialog) {
        DoubleTapSeekDialog(
            current = prefs.doubleTapSeekSeconds,
            onSelect = { seconds ->
                showDoubleTapSeekDialog = false
                viewModel.update { it.copy(doubleTapSeekSeconds = seconds.coerceAtLeast(1)) }
            },
            onDismiss = { showDoubleTapSeekDialog = false }
        )
    }
    var showPlayerIconColorDialog by remember { mutableStateOf(false) }
    val playerIconColorOptions = listOf(
        PlayerIconColor.THEME_DEFAULT to stringResource(Res.string.settings_player_icon_color_theme),
        PlayerIconColor.BLACK to stringResource(Res.string.settings_player_icon_color_black),
        PlayerIconColor.WHITE to stringResource(Res.string.settings_player_icon_color_white)
    )
    if (showPlayerIconColorDialog) {
        ChoiceDialog(
            title = stringResource(Res.string.settings_player_icon_color),
            options = playerIconColorOptions,
            selected = prefs.playerIconColor,
            onSelect = { color ->
                showPlayerIconColorDialog = false
                viewModel.update { it.copy(playerIconColor = color) }
            },
            onDismiss = { showPlayerIconColorDialog = false }
        )
    }
    var showPlayerStyleDialog by remember { mutableStateOf(false) }
    // vc216: the audio-player UI choice — the stock player plus the three
    // Limusic-style players, Limusic's own Settings-picker pattern. The
    // stock value is "" so an unset preference is the stock player.
    val playerStyleOptions = listOf(
        "" to stringResource(Res.string.settings_player_style_stock),
        "CLASSIC" to stringResource(Res.string.settings_player_style_classic),
        "M3_EXPRESSIVE" to stringResource(Res.string.settings_player_style_expressive),
        "IMMERSIVE" to stringResource(Res.string.settings_player_style_immersive),
        "ARC" to stringResource(Res.string.settings_player_style_arc),
        "YTM_RS" to stringResource(Res.string.settings_player_style_ytm_rs),
        "METROLIST" to stringResource(Res.string.settings_player_style_metrolist)
    )
    if (showPlayerStyleDialog) {
        ChoiceDialog(
            title = stringResource(Res.string.settings_player_style),
            options = playerStyleOptions,
            selected = prefs.playerStyle,
            onSelect = { style ->
                showPlayerStyleDialog = false
                viewModel.update { it.copy(playerStyle = style) }
            },
            onDismiss = { showPlayerStyleDialog = false }
        )
    }
    var showVideoPlayerStyleDialog by remember { mutableStateOf(false) }
    // vc235: the video-player UI choice — the stock player plus the Arc
    // player, same picker pattern as the audio style above. The stock
    // value is "" so an unset preference is the stock player.
    val videoPlayerStyleOptions = listOf(
        "" to stringResource(Res.string.settings_video_player_style_stock),
        "ARC" to stringResource(Res.string.settings_video_player_style_arc)
    )
    if (showVideoPlayerStyleDialog) {
        ChoiceDialog(
            title = stringResource(Res.string.settings_video_player_style),
            options = videoPlayerStyleOptions,
            selected = prefs.videoPlayerStyle,
            onSelect = { style ->
                showVideoPlayerStyleDialog = false
                viewModel.update { it.copy(videoPlayerStyle = style) }
            },
            onDismiss = { showVideoPlayerStyleDialog = false }
        )
    }
    var showPlayerThemeDialog by remember { mutableStateOf(false) }
    // vc189 note4 matrix: the theme choice is the MODE (Dark / Light); the
    // transparency form is the pill option below (mode x pill). The old
    // TRANSPARENT value is migrated by the repository to Dark + pill ON.
    val playerThemeOptions = listOf(
        PlayerTheme.AUTO to "Auto (follows app theme)",
        PlayerTheme.DARK to stringResource(Res.string.settings_player_theme_dark),
        PlayerTheme.LIGHT to stringResource(Res.string.settings_player_theme_light)
    )
    if (showPlayerThemeDialog) {
        ChoiceDialog(
            title = stringResource(Res.string.settings_player_theme),
            options = playerThemeOptions,
            selected = prefs.playerTheme,
            onSelect = { theme ->
                showPlayerThemeDialog = false
                viewModel.update { it.copy(playerTheme = theme) }
            },
            onDismiss = { showPlayerThemeDialog = false }
        )
    }
    // vc235 item 8: backing strength, colours, top-row picker.
    var showPlayerBackingDialog by remember { mutableStateOf(false) }
    if (showPlayerBackingDialog) {
        ChoiceDialog(
            title = "Player control backing",
            options = listOf(
                PlayerBackingStrength.SOFT to "Soft glass",
                PlayerBackingStrength.STRONG to "Strong glass"
            ),
            selected = prefs.playerBackingStrength,
            onSelect = { strength ->
                showPlayerBackingDialog = false
                viewModel.update { it.copy(playerBackingStrength = strength) }
            },
            onDismiss = { showPlayerBackingDialog = false }
        )
    }
    var showPlayerColorsDialog by remember { mutableStateOf(false) }
    if (showPlayerColorsDialog) {
        PlayerColorsDialog(
            stored = prefs.playerCustomColors,
            onChange = { value ->
                viewModel.update { it.copy(playerCustomColors = value) }
            },
            onDismiss = { showPlayerColorsDialog = false }
        )
    }
    var showPlayerTopRowDialog by remember { mutableStateOf(false) }
    if (showPlayerTopRowDialog) {
        PlayerTopRowPickerDialog(
            stored = prefs.playerTopRowButtons,
            onChange = { value ->
                viewModel.update { it.copy(playerTopRowButtons = value) }
            },
            onDismiss = { showPlayerTopRowDialog = false }
        )
    }
    SettingsGroup {
        add(visible = isAndroid) {
            SettingsClickRow(
                title = stringResource(Res.string.settings_pdf_engine),
                subtitle = when (prefs.pdfEngine) {
                    PdfEngine.BUILTIN -> stringResource(Res.string.preview_pdf_engine_builtin)
                    PdfEngine.PDFIUM -> stringResource(Res.string.preview_pdf_engine_pdfium)
                },
                onClick = { showPdfEngineDialog = true }
            )
        }
        add(visible = isAndroid) {
            SettingsClickRow(
                title = stringResource(Res.string.settings_preview_background),
                subtitle = when (prefs.previewBackgroundMode) {
                    PreviewBackgroundMode.THEME -> stringResource(Res.string.settings_preview_background_theme)
                    PreviewBackgroundMode.BLACK -> stringResource(Res.string.settings_preview_background_black)
                },
                onClick = { showPreviewBackgroundDialog = true }
            )
        }
        add(visible = isAndroid) {
            // vc242: Android image-viewer filmstrip only — PC strip has
            // no toggle (parity), so no dead row there.
            SettingsSwitchRow(
                title = stringResource(Res.string.settings_image_filmstrip),
                subtitle = stringResource(Res.string.settings_image_filmstrip_subtitle),
                checked = prefs.imageFilmstripEnabled,
                onChange = { value ->
                    viewModel.update { it.copy(imageFilmstripEnabled = value) }
                }
            )
        }
        add(visible = isAndroid) {
            SettingsClickRow(
                title = stringResource(Res.string.settings_player_style),
                subtitle = when (prefs.playerStyle) {
                    "CLASSIC" -> stringResource(Res.string.settings_player_style_classic)
                    "M3_EXPRESSIVE" -> stringResource(Res.string.settings_player_style_expressive)
                    "IMMERSIVE" -> stringResource(Res.string.settings_player_style_immersive)
                    "ARC" -> stringResource(Res.string.settings_player_style_arc)
                    "YTM_RS" -> stringResource(Res.string.settings_player_style_ytm_rs)
                    "METROLIST" -> stringResource(Res.string.settings_player_style_metrolist)
                    else -> stringResource(Res.string.settings_player_style_stock)
                },
                onClick = { showPlayerStyleDialog = true }
            )
        }
        add(visible = isAndroid) {
            SettingsClickRow(
                title = stringResource(Res.string.settings_video_player_style),
                subtitle = when (prefs.videoPlayerStyle) {
                    "ARC" -> stringResource(Res.string.settings_video_player_style_arc)
                    else -> stringResource(Res.string.settings_video_player_style_stock)
                },
                onClick = { showVideoPlayerStyleDialog = true }
            )
        }
        add(visible = isAndroid) {
            SettingsClickRow(
                title = stringResource(Res.string.settings_player_theme),
                subtitle = when (prefs.playerTheme) {
                    PlayerTheme.AUTO -> "Auto (follows app theme)"
                    PlayerTheme.DARK -> stringResource(Res.string.settings_player_theme_dark)
                    PlayerTheme.LIGHT -> stringResource(Res.string.settings_player_theme_light)
                    // Unreachable after the repository migration; kept for exhaustiveness.
                    PlayerTheme.TRANSPARENT -> stringResource(Res.string.settings_player_theme_dark)
                },
                onClick = { showPlayerThemeDialog = true }
            )
        }
        add(visible = isAndroid) {
            SettingsClickRow(
                title = stringResource(Res.string.settings_player_icon_color),
                subtitle = when (prefs.playerIconColor) {
                    PlayerIconColor.THEME_DEFAULT -> stringResource(Res.string.settings_player_icon_color_theme)
                    PlayerIconColor.BLACK -> stringResource(Res.string.settings_player_icon_color_black)
                    PlayerIconColor.WHITE -> stringResource(Res.string.settings_player_icon_color_white)
                },
                onClick = { showPlayerIconColorDialog = true }
            )
        }
        add(visible = isAndroid) {
            SettingsSwitchRow(
                title = stringResource(Res.string.settings_player_pill),
                subtitle = stringResource(Res.string.settings_player_pill_subtitle),
                checked = prefs.playerPillEnabled,
                onChange = { value ->
                    viewModel.update { it.copy(playerPillEnabled = value) }
                }
            )
        }
        add(visible = isAndroid) {
            SettingsClickRow(
                title = "Player control backing",
                subtitle = when (prefs.playerBackingStrength) {
                    PlayerBackingStrength.SOFT -> "Soft glass"
                    PlayerBackingStrength.STRONG -> "Strong glass"
                },
                onClick = { showPlayerBackingDialog = true }
            )
        }
        add(visible = isAndroid) {
            SettingsClickRow(
                title = "Player colours",
                subtitle = if (prefs.playerCustomColors.isBlank()) {
                    "Theme colours"
                } else {
                    "Custom colours"
                },
                onClick = { showPlayerColorsDialog = true }
            )
        }
        add(visible = isAndroid) {
            SettingsClickRow(
                title = "Player tray buttons",
                subtitle = "Pin, unpin and reorder the video control tray",
                onClick = { showPlayerTopRowDialog = true }
            )
        }
        add(visible = isAndroid) {
            SettingsSwitchRow(
                title = "Pinch to zoom video",
                subtitle = "Pinch the video to zoom in, drag to look around",
                checked = prefs.playerPinchZoomEnabled,
                onChange = { value ->
                    viewModel.update { it.copy(playerPinchZoomEnabled = value) }
                }
            )
        }
        add(visible = isAndroid) {
            SettingsSwitchRow(
                title = "Keep zoom open",
                subtitle = "Zoom stays until you pinch back, double-tap or press Back. " +
                    "Off: it springs back when you let go",
                checked = prefs.playerPinchZoomKeepOpen,
                onChange = { value ->
                    viewModel.update { it.copy(playerPinchZoomKeepOpen = value) }
                }
            )
        }
        add(visible = isAndroid) {
            SettingsClickRow(
                title = stringResource(Res.string.settings_double_tap_seek),
                subtitle = stringResource(Res.string.settings_double_tap_seek_seconds, prefs.doubleTapSeekSeconds),
                onClick = { showDoubleTapSeekDialog = true }
            )
        }
        add {
            SettingsSwitchRow(
                title = stringResource(Res.string.settings_stream_downloading),
                subtitle = stringResource(Res.string.settings_play_videos_load_instead),
                checked = prefs.streamBeforeDownload,
                onChange = { value ->
                    viewModel.update { it.copy(streamBeforeDownload = value) }
                }
            )
        }
        add {
            SettingsSwitchRow(
                title = stringResource(Res.string.settings_background_playback),
                // Bug-hunt H7: the gate is explicit, never silent —
                // both parked surfaces below need this on.
                // vc271 guardian fix: island wording is
                // Android-only; PC has no island, so the
                // subtitle must not promise one there.
                subtitle = if (isAndroid) {
                    "Keep playing when you leave the player. " +
                        "The video and audio islands below only " +
                        "appear while this is on"
                } else {
                    "Keep playing when you leave the player"
                },
                checked = prefs.backgroundPlayback,
                onChange = { value ->
                    viewModel.update { it.copy(backgroundPlayback = value) }
                }
            )
        }
        // vc238: floating window on Back from video. Same persisted
        // switch as the in-player settings; Android-only surface
        // (desktop has no floating window / mini-player).
        add(visible = isAndroid) {
            SettingsSwitchRow(
                title = "Video island",
                subtitle = "Back from a video keeps it playing in " +
                    "the island at the top; tap it to expand the " +
                    "live video and controls. Off: it keeps " +
                    "playing with no island. Needs Background " +
                    "playback on; the audio island switch never " +
                    "changes this",
                checked = prefs.floatingWindow,
                onChange = { value ->
                    viewModel.update { it.copy(floatingWindow = value) }
                }
            )
        }
        // vc265: the audio bar's own switch, independent of the video
        // floating window above. Off hides the bar while the song
        // keeps playing; the notification (or reopening the song)
        // brings the player back, and turning this on shows the bar
        // again immediately, mid-song.
        add(visible = isAndroid) {
            SettingsSwitchRow(
                title = "Audio island",
                subtitle = "The player island at the top while a " +
                    "song plays in the background; tap it for " +
                    "controls. Off: the song keeps playing with " +
                    "no island; use the notification or open the " +
                    "song again to return. Needs Background " +
                    "playback on; the video island switch never " +
                    "changes this",
                checked = prefs.audioMiniBar,
                onChange = { value ->
                    viewModel.update { it.copy(audioMiniBar = value) }
                }
            )
        }
        add(visible = isAndroid) {
            SettingsSwitchRow(
                title = "Adapt colors to artwork",
                subtitle = "While a song plays, the player colours " +
                    "come from its cover. Off: the theme colour " +
                    "stays for every song",
                checked = prefs.adaptColorsToArtwork,
                onChange = { value ->
                    viewModel.update {
                        it.copy(adaptColorsToArtwork = value)
                    }
                }
            )
        }
    }
    // vc278 Note 52: lyrics appearance — size, line weight and font
    // in one section with the sources below. Same prefs the players
    // read (lyricsTextScale / lyricsFontWeight / lyricsFontFamily);
    // the Aa control in the player writes the same size value.
    SettingsSectionTitle("Lyrics appearance")
    SettingsGroup {
        add {
            val scales = listOf(0.85f, 1.0f, 1.15f, 1.3f)
            val scaleIndex = scales.indices.minByOrNull {
                kotlin.math.abs(scales[it] - prefs.lyricsTextScale)
            } ?: 1
            SettingsSliderRow(
                title = "Lyrics text size",
                value = scaleIndex,
                range = 0..scales.lastIndex,
                onChange = { index ->
                    viewModel.update {
                        it.copy(lyricsTextScale = scales[index])
                    }
                },
                valueLabel = { index ->
                    "${kotlin.math.round(scales[index] * 100f).toInt()}%"
                }
            )
        }
        add {
            LyricsChoiceRow(
                title = "Lyrics line weight",
                choices = listOf("Normal", "Medium", "SemiBold", "Bold"),
                selected = prefs.lyricsFontWeight,
                onPick = { choice ->
                    viewModel.update { it.copy(lyricsFontWeight = choice) }
                }
            )
        }
        add {
            LyricsChoiceRow(
                title = "Lyrics font",
                choices = listOf("Sans", "Serif", "Mono", "Cursive"),
                selected = prefs.lyricsFontFamily,
                onPick = { choice ->
                    viewModel.update { it.copy(lyricsFontFamily = choice) }
                }
            )
        }
        add {
            Text(
                text = "The current line sings like this",
                style = MaterialTheme.typography.titleLarge.copy(
                    fontSize = MaterialTheme.typography.titleLarge.fontSize *
                        prefs.lyricsTextScale,
                    fontWeight = when (prefs.lyricsFontWeight) {
                        "Normal" -> androidx.compose.ui.text.font
                            .FontWeight.Normal
                        "Medium" -> androidx.compose.ui.text.font
                            .FontWeight.Medium
                        "Bold" -> androidx.compose.ui.text.font
                            .FontWeight.Bold
                        else -> androidx.compose.ui.text.font
                            .FontWeight.SemiBold
                    },
                    fontFamily = when (prefs.lyricsFontFamily) {
                        "Serif" -> androidx.compose.ui.text.font
                            .FontFamily.Serif
                        "Mono" -> androidx.compose.ui.text.font
                            .FontFamily.Monospace
                        "Cursive" -> androidx.compose.ui.text.font
                            .FontFamily.Cursive
                        else -> androidx.compose.ui.text.font
                            .FontFamily.SansSerif
                    }
                ),
                modifier = Modifier.padding(
                    horizontal = space.lg, vertical = 10.dp
                )
            )
        }
    }
    // vc210: the user's own online-lyrics source control — enable/disable
    // each source and change the try-order; persisted via
    // lyricsSourceOrder / lyricsDisabledSources and honoured by the
    // lookup (PreviewViewModel reads the prefs fresh per song).
    SettingsSectionTitle(stringResource(Res.string.settings_lyrics_sources))
    val lyricsOrder = LyricsSourcePrefs.parseOrder(prefs.lyricsSourceOrder)
    SettingsGroup {
        add {
            Text(
                text = stringResource(Res.string.settings_lyrics_sources_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = space.lg, vertical = 10.dp)
            )
        }
        lyricsOrder.forEachIndexed { index, label ->
            add {
                LyricsSourceRow(
                    label = label,
                    enabled = label !in prefs.lyricsDisabledSources,
                    canMoveUp = index > 0,
                    canMoveDown = index < lyricsOrder.lastIndex,
                    onEnabledChange = { enabled ->
                        viewModel.update {
                            it.copy(
                                lyricsDisabledSources =
                                    if (enabled) it.lyricsDisabledSources - label
                                    else it.lyricsDisabledSources + label
                            )
                        }
                    },
                    onMove = { delta ->
                        val swapped = lyricsOrder.toMutableList()
                        val target = index + delta
                        if (target in swapped.indices) {
                            val moved = swapped.removeAt(index)
                            swapped.add(target, moved)
                            viewModel.update {
                                it.copy(
                                    lyricsSourceOrder =
                                        LyricsSourcePrefs.serializeOrder(swapped)
                                )
                            }
                        }
                    }
                )
            }
        }
    }
    // vc215: Limusic's other two lyrics options — romanization (a
    // Latin-script reading under each line, per language) and the
    // lyrics timing offset as a Settings-level value.
    SettingsSectionTitle(stringResource(Res.string.settings_lyrics_romanization))
    SettingsGroup {
        add {
            Text(
                text = stringResource(Res.string.settings_lyrics_romanization_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = space.lg, vertical = 10.dp)
            )
        }
        add {
            SettingsSwitchRow(
                title = stringResource(Res.string.settings_lyrics_romanization_chinese),
                checked = "zh" in prefs.lyricsRomanizationLanguages,
                onChange = { value ->
                    viewModel.update {
                        it.copy(
                            lyricsRomanizationLanguages =
                                if (value) it.lyricsRomanizationLanguages + "zh"
                                else it.lyricsRomanizationLanguages - "zh"
                        )
                    }
                }
            )
        }
        add {
            SettingsSwitchRow(
                title = stringResource(Res.string.settings_lyrics_romanization_japanese),
                checked = "ja" in prefs.lyricsRomanizationLanguages,
                onChange = { value ->
                    viewModel.update {
                        it.copy(
                            lyricsRomanizationLanguages =
                                if (value) it.lyricsRomanizationLanguages + "ja"
                                else it.lyricsRomanizationLanguages - "ja"
                        )
                    }
                }
            )
        }
        add {
            SettingsSwitchRow(
                title = stringResource(Res.string.settings_lyrics_romanization_korean),
                checked = "ko" in prefs.lyricsRomanizationLanguages,
                onChange = { value ->
                    viewModel.update {
                        it.copy(
                            lyricsRomanizationLanguages =
                                if (value) it.lyricsRomanizationLanguages + "ko"
                                else it.lyricsRomanizationLanguages - "ko"
                        )
                    }
                }
            )
        }
    }
    SettingsSectionTitle(stringResource(Res.string.settings_lyrics_timing_offset))
    SettingsGroup {
        add {
            LyricsTimingOffsetRow(
                offsetMs = prefs.lyricsSyncOffsetMs,
                onOffsetChange = { value ->
                    viewModel.update { it.copy(lyricsSyncOffsetMs = value) }
                }
            )
        }
    }
}

/**
 * vc215: the Settings door to the lyrics timing offset. It edits the
 * SAME [com.drdisagree.teledrive.domain.model.UserPreferences.lyricsSyncOffsetMs]
 * value the player's More-sheet stepper edits — one offset, two doors,
 * never two offsets that stack. The stepper shape (±0.1s / ±0.5s,
 * reset) and the ±30s clamp mirror the player's sheet exactly (the
 * player's own constants live in the android module's
 * AudioPlayerLayout; the values are duplicated here deliberately).
 */
@Composable
private fun LyricsTimingOffsetRow(
    offsetMs: Long,
    onOffsetChange: (Long) -> Unit
) {
    fun clamp(value: Long): Long = value.coerceIn(-30_000L, 30_000L)
    Column(modifier = Modifier.fillMaxWidth().padding(horizontal = space.lg, vertical = 10.dp)) {
        Text(
            text = stringResource(Res.string.settings_lyrics_timing_offset_subtitle),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            TextButton(onClick = { onOffsetChange(clamp(offsetMs - 500L)) }) { Text("-0.5s") }
            TextButton(onClick = { onOffsetChange(clamp(offsetMs - 100L)) }) { Text("-0.1s") }
            Text(
                text = lyricsTimingOffsetLabel(offsetMs),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.weight(1f),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
            TextButton(onClick = { onOffsetChange(clamp(offsetMs + 100L)) }) { Text("+0.1s") }
            TextButton(onClick = { onOffsetChange(clamp(offsetMs + 500L)) }) { Text("+0.5s") }
        }
        if (offsetMs != 0L) {
            TextButton(
                onClick = { onOffsetChange(0L) },
                modifier = Modifier.fillMaxWidth()
            ) { Text(stringResource(Res.string.settings_lyrics_timing_offset_reset)) }
        }
    }
}

/** The player's own offset label shape ("0.0s", "+0.5s", "-1.2s"). */
private fun lyricsTimingOffsetLabel(offsetMs: Long): String {
    val tenths = (offsetMs + if (offsetMs >= 0) 50 else -50) / 100
    val sign = when {
        tenths > 0 -> "+"
        tenths < 0 -> "-"
        else -> ""
    }
    val abs = kotlin.math.abs(tenths)
    return "$sign${abs / 10}.${abs % 10}s"
}

/**
 * vc210: one row of the online-lyrics source control — the source name, a
 * switch for enabled/disabled, and up/down buttons for the try-order.
 * Mirrors [SettingsSwitchRow]'s layout and semantics.
 */
@Composable
private fun LyricsSourceRow(
    label: String,
    enabled: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onEnabledChange: (Boolean) -> Unit,
    onMove: (Int) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(
                value = enabled,
                role = Role.Switch,
                onValueChange = onEnabledChange
            )
            .padding(horizontal = space.lg, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.weight(1f)
        )
        IconButton(
            onClick = { onMove(-1) },
            enabled = canMoveUp
        ) {
            Icon(
                imageVector = Icons.Filled.KeyboardArrowUp,
                contentDescription = stringResource(Res.string.settings_lyrics_source_move_up)
            )
        }
        IconButton(
            onClick = { onMove(1) },
            enabled = canMoveDown
        ) {
            Icon(
                imageVector = Icons.Filled.KeyboardArrowDown,
                contentDescription = stringResource(Res.string.settings_lyrics_source_move_down)
            )
        }
        Spacer(Modifier.width(space.md))
        Switch(checked = enabled, onCheckedChange = null)
    }
}

@Composable
private fun NotificationsSection(state: SettingsUiState, viewModel: SettingsViewModel) {
    val prefs = state.preferences
    SettingsGroup {
        add {
            SettingsSwitchRow(
                title = stringResource(Res.string.settings_backup_results),
                checked = prefs.backupNotifications,
                onChange = { value ->
                    viewModel.update { it.copy(backupNotifications = value) }
                }
            )
        }
        add {
            SettingsSwitchRow(
                title = stringResource(Res.string.settings_failures),
                checked = prefs.failureNotifications,
                onChange = { value ->
                    viewModel.update { it.copy(failureNotifications = value) }
                }
            )
        }
    }
}

@Composable
private fun AdvancedSection(
    state: SettingsUiState,
    viewModel: SettingsViewModel,
    onOpenProxy: () -> Unit
) {
    val prefs = state.preferences
    val supportsFastUpload =
        LocalPlatformCapabilities.current.supportsFastUploadProof
    SettingsGroup {
        add {
            SettingsClickRow(
                title = stringResource(Res.string.settings_proxy),
                subtitle = stringResource(Res.string.settings_proxy_subtitle),
                onClick = onOpenProxy
            )
        }
        add {
            SettingsSliderRow(
                title = stringResource(Res.string.settings_parallel_transfers),
                value = prefs.transferConcurrency,
                range = 1..6,
                onChange = { value ->
                    viewModel.update { it.copy(transferConcurrency = value) }
                }
            )
        }
        if (supportsFastUpload) {
            add {
                // vc284: eager setup + visible second-login
                // state. vc283 created the login lazily inside
                // the first upload with no state anywhere, so
                // toggle-on proved nothing.
                val fastController = LocalFastUploadController.current
                val loginState = fastController?.state
                    ?.collectAsStateWithLifecycle()?.value
                    ?: FastUploadLoginState.NotEnabled
                val loginDetail = fastController?.detail
                    ?.collectAsStateWithLifecycle()?.value
                    ?: FastUploadLoginDetail(state = loginState)
                var showPassword by remember { mutableStateOf(false) }
                var showLoginDetail by remember {
                    mutableStateOf(false)
                }
                LaunchedEffect(prefs.fastUploadEnabled) {
                    fastController?.refresh()
                }
                Column {
                    SettingsSwitchRow(
                        title = stringResource(
                            Res.string.settings_fast_upload
                        ),
                        subtitle = stringResource(
                            Res.string.settings_fast_upload_subtitle
                        ),
                        checked = prefs.fastUploadEnabled,
                        onChange = { value ->
                            viewModel.update {
                                it.copy(fastUploadEnabled = value)
                            }
                            if (value) {
                                fastController?.enableNow()
                            } else {
                                fastController?.refresh()
                            }
                        }
                    )
                    if (prefs.fastUploadEnabled ||
                        loginDetail.hasStoredSession
                    ) {
                        val stateText = when {
                            !prefs.fastUploadEnabled ->
                                "Saved on this phone \u2014 Fast " +
                                    "upload is off. Tap for details."
                            prefs.proxyEnabled ->
                                "Blocked \u2014 proxy is on. " +
                                    "Fast upload cannot run " +
                                    "while a proxy is on."
                            loginState is
                                FastUploadLoginState.Enabling ->
                                "Setting up second login\u2026" +
                                    if (loginState.attempt > 0) {
                                        " (try ${loginState.attempt})"
                                    } else {
                                        ""
                                    }
                            loginState is
                                FastUploadLoginState.Ready ->
                                "Second login ready \u2014 " +
                                    "large uploads will show " +
                                    "\u201cFast upload\u201d with " +
                                    "the lane count." +
                                    if (prefs.encryptFiles) {
                                        " Encryption is on, so " +
                                            "large encrypted files " +
                                            "still use Normal upload."
                                    } else {
                                        ""
                                    }
                            loginState is
                                FastUploadLoginState.NeedsPassword ->
                                "Second login needs your 2FA " +
                                    "password. Tap for details."
                            loginState is
                                FastUploadLoginState.Failed ->
                                "Second login failed \u2014 " +
                                    loginState.reason +
                                    " Tap for details."
                            loginState is
                                FastUploadLoginState.Blocked ->
                                "Blocked \u2014 " + loginState.reason
                            else ->
                                "Second login not set up yet. " +
                                    "Tap for details."
                        }
                        // vc285: every state opens the detail
                        // sheet. The vc284 tap was dead when
                        // Ready (eager early-return) and while
                        // Enabling (literal no-op).
                        FastUploadSecondLoginRow(
                            subtitle = stateText,
                            onClick = { showLoginDetail = true }
                        )
                    }
                }
                if (showPassword) {
                    var password by remember { mutableStateOf("") }
                    val hint = (loginState as?
                        FastUploadLoginState.NeedsPassword)?.hint
                    AlertDialog(
                        onDismissRequest = { showPassword = false },
                        title = {
                            Text("Enter your 2FA password")
                        },
                        text = {
                            Column {
                                Text(
                                    hint ?: (
                                        "Telegram asks for your " +
                                            "two-step verification " +
                                            "password to finish " +
                                            "the second login. It " +
                                            "is checked with " +
                                            "Telegram and never " +
                                            "stored."
                                        ),
                                    style = MaterialTheme
                                        .typography.bodyMedium
                                )
                                OutlinedTextField(
                                    value = password,
                                    onValueChange = {
                                        password = it
                                    },
                                    label = { Text("2FA password") },
                                    singleLine = true,
                                    visualTransformation =
                                        PasswordVisualTransformation(),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 12.dp)
                                )
                            }
                        },
                        confirmButton = {
                            TextButton(
                                onClick = {
                                    fastController
                                        ?.submitPassword(password)
                                    password = ""
                                    showPassword = false
                                },
                                enabled = password.isNotEmpty()
                            ) { Text("Confirm") }
                        },
                        dismissButton = {
                            TextButton(
                                onClick = {
                                    showPassword = false
                                }
                            ) { Text("Cancel") }
                        }
                    )
                }
                if (showLoginDetail) {
                    FastUploadLoginDetailSheet(
                        detail = loginDetail,
                        proxyEnabled = prefs.proxyEnabled,
                        encryptFiles = prefs.encryptFiles,
                        fastUploadEnabled = prefs.fastUploadEnabled,
                        onDismiss = { showLoginDetail = false },
                        onRecheck = { fastController?.recheck() },
                        onSetUp = {
                            viewModel.update {
                                it.copy(fastUploadEnabled = true)
                            }
                            fastController?.enableNow()
                        },
                        onEnterPassword = { showPassword = true },
                        onRemove = { fastController?.removeLogin() }
                    )
                }
            }
            if (prefs.fastUploadEnabled) {
                add {
                    // Proof lanes snap to 1/2/4/8 (ABAB test setting).
                    SettingsSliderRow(
                        title = stringResource(
                            Res.string.settings_fast_upload_lanes
                        ),
                        value = when (prefs.fastUploadLanes) {
                            1 -> 0
                            2 -> 1
                            8 -> 3
                            else -> 2
                        },
                        range = 0..3,
                        onChange = { index ->
                            val lanes = listOf(1, 2, 4, 8)[index]
                            viewModel.update {
                                it.copy(fastUploadLanes = lanes)
                            }
                        },
                        valueLabel = { index ->
                            listOf(1, 2, 4, 8)[index].toString()
                        }
                    )
                }
            }
        }
        add {
            SettingsSliderRow(
                title = stringResource(Res.string.settings_retry_attempts),
                value = prefs.transferRetryCount,
                range = 0..10,
                onChange = { value ->
                    viewModel.update { it.copy(transferRetryCount = value) }
                }
            )
        }
        add {
            SettingsSwitchRow(
                title = stringResource(Res.string.settings_transfers_wi_fi_only),
                subtitle = stringResource(Res.string.settings_transfers_wi_fi_only_summary),
                checked = !prefs.allowMeteredTransfers,
                onChange = { value ->
                    viewModel.update { it.copy(allowMeteredTransfers = !value) }
                }
            )
        }
        add {
            SettingsSwitchRow(
                title = stringResource(Res.string.settings_debug_logging),
                checked = prefs.debugLogging,
                onChange = { value -> viewModel.update { it.copy(debugLogging = value) } }
            )
        }
        if (prefs.debugLogging) {
            add {
                SettingsClickRow(
                    title = stringResource(Res.string.settings_share_debug_log),
                    subtitle = stringResource(Res.string.settings_share_debug_log_subtitle),
                    onClick = viewModel::shareDebugLog
                )
            }
        }
    }
    // vc235 item 21: settings backup export/share/import.
    SettingsBackupSection()
}

private val intervalOptions = listOf(1, 2, 4, 6, 12, 24, 48)

@Composable
private fun intervalLabel(hours: Int): String =
    labelFor(Res.array.backup_interval_labels, intervalOptions, hours) { "$it h" }

private val sizeLimitOptions = listOf(0, 100, 500, 1000, 2000, 4000)

@Composable
private fun sizeLimitLabel(mb: Int): String =
    labelFor(Res.array.backup_size_limit_labels, sizeLimitOptions, mb) { "$it MB" }

private val lockTimeoutOptions = listOf(0, 1, 5, 10, 15, 30)

@Composable
private fun lockTimeoutLabel(minutes: Int): String =
    labelFor(Res.array.lock_timeout_labels, lockTimeoutOptions, minutes) { "$it min" }

private val trashDayOptions = listOf(0, 1, 7, 30, 90, 365)

@Composable
private fun trashDaysLabel(days: Int): String =
    labelFor(Res.array.trash_clear_labels, trashDayOptions, days) { "$it d" }

/**
 * Labels live in arrays.xml so translations can reword them; a value outside the set shows as a
 * number.
 */
@Composable
private fun labelFor(
    arrayId: StringArrayResource,
    values: List<Int>,
    value: Int,
    fallback: (Int) -> String
): String {
    val labels = stringArrayResource(arrayId)
    val index = values.indexOf(value)
    return labels.getOrNull(index) ?: fallback(value)
}

@Composable
private fun ChannelCriteria() {
    Text(
        text = stringResource(Res.string.settings_shown_channels_private_owned),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

/**
 * vc189 Note 24: double-tap seek interval picker — 5s and 10s presets plus a
 * Custom free entry (any whole seconds value from 1 up, no ceiling). The
 * chosen value persists as UserPreferences.doubleTapSeekSeconds and is the
 * value the player's double-tap gesture reads.
 */
@Composable
private fun DoubleTapSeekDialog(
    current: Int,
    onSelect: (Int) -> Unit,
    onDismiss: () -> Unit
) {
    var customText by remember { mutableStateOf("") }
    var customError by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(Res.string.settings_double_tap_seek)) },
        text = {
            Column {
                listOf(5, 10).forEach { option ->
                    TextButton(onClick = { onSelect(option) }) {
                        Text(
                            text = stringResource(Res.string.settings_double_tap_seek_seconds, option) +
                                if (current == option) " ✓" else ""
                        )
                    }
                }
                if (current !in listOf(5, 10)) {
                    Text(
                        text = stringResource(Res.string.settings_double_tap_seek_seconds, current),
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(vertical = 8.dp)
                    )
                }
                OutlinedTextField(
                    value = customText,
                    onValueChange = { customText = it; customError = false },
                    label = { Text(stringResource(Res.string.settings_double_tap_seek_custom)) },
                    isError = customError,
                    singleLine = true
                )
                if (customError) {
                    Text(
                        text = "Enter a whole number of seconds, 1 or more",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val parsed = customText.trim().toIntOrNull()?.takeIf { it >= 1 }
                if (parsed == null) customError = true else onSelect(parsed)
            }) { Text(stringResource(Res.string.settings_double_tap_seek_custom)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}


@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LyricsChoiceRow(
    title: String,
    choices: List<String>,
    selected: String,
    onPick: (String) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = space.lg, vertical = 6.dp)
    ) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.padding(top = 6.dp)
        ) {
            choices.forEach { choice ->
                val isSelected = choice == selected
                Surface(
                    onClick = { onPick(choice) },
                    shape = androidx.compose.foundation.shape
                        .RoundedCornerShape(50),
                    color = if (isSelected) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    },
                    contentColor = if (isSelected) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                ) {
                    Text(
                        text = choice,
                        style = MaterialTheme.typography.labelLarge,
                        modifier = Modifier.padding(
                            horizontal = 14.dp, vertical = 8.dp
                        )
                    )
                }
            }
        }
    }
}
