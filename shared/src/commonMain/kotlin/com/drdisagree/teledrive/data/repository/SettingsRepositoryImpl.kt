package com.drdisagree.teledrive.data.repository

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import com.drdisagree.teledrive.core.crypto.CredentialCipher
import kotlin.io.encoding.Base64
import com.drdisagree.teledrive.core.telegram.TelegramCredentials
import com.drdisagree.teledrive.data.local.preferences.PreferenceKeys
import com.drdisagree.teledrive.domain.model.AlbumSortField
import com.drdisagree.teledrive.domain.model.AudioGalleryMode
import com.drdisagree.teledrive.domain.model.AppLanguage
import com.drdisagree.teledrive.domain.model.UserPreferences
import com.drdisagree.teledrive.domain.model.migrateCacheLimitOnce
import com.drdisagree.teledrive.domain.model.migrateGalleryHeaderDefaultOnce
import com.drdisagree.teledrive.domain.model.migrateShowHiddenDefaultOnce
import com.drdisagree.teledrive.domain.model.PdfEngine
import com.drdisagree.teledrive.domain.model.PlayerBackingStrength
import com.drdisagree.teledrive.domain.model.PlayerTheme
import com.drdisagree.teledrive.domain.model.PreviewBackgroundMode
import com.drdisagree.teledrive.domain.repository.SettingsRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlin.concurrent.Volatile

class SettingsRepositoryImpl(
    private val dataStore: DataStore<Preferences>,
    private val credentialCipher: CredentialCipher
) : SettingsRepository {

    // vc277 guardian fix: warm BrowsingState cache for first-paint sort
    // seeding (see SettingsRepository.cachedBrowsingState). Updated on
    // every preferences emission and every write through this instance
    // (the DI singleton), so by the time he opens a sort surface the
    // remembered sort is already in hand.
    @Volatile
    override var cachedBrowsingState: String? = null
        private set

    override val preferences: Flow<UserPreferences> = dataStore.data.map { stored ->
        stored.toUserPreferences().also { cachedBrowsingState = it.browsingState }
    }

    override suspend fun update(transform: (UserPreferences) -> UserPreferences) {
        dataStore.edit { mutable ->
            val updated = transform(mutable.toUserPreferences())
            mutable.write(updated)
            cachedBrowsingState = updated.browsingState
        }
    }

    override suspend fun hasStoredTelegramCredentials(): Boolean {
        val data = dataStore.data.first()
        return data[PreferenceKeys.API_ID_ENCRYPTED] != null &&
                data[PreferenceKeys.API_HASH_ENCRYPTED] != null
    }

    override suspend fun getTelegramCredentials(): TelegramCredentials? {
        val data = dataStore.data.first()
        val apiIdEnc = data[PreferenceKeys.API_ID_ENCRYPTED] ?: return null
        val apiHashEnc = data[PreferenceKeys.API_HASH_ENCRYPTED] ?: return null
        return runCatching {
            TelegramCredentials(
                apiId = credentialCipher.decrypt(Base64.decode(apiIdEnc))
                    .decodeToString()
                    .toInt(),
                apiHash = credentialCipher.decrypt(Base64.decode(apiHashEnc)).decodeToString()
            )
        }.getOrNull()
    }

    override suspend fun setTelegramCredentials(credentials: TelegramCredentials) {
        val apiIdEnc = Base64.encode(credentialCipher.encrypt(credentials.apiId.toString().encodeToByteArray()))
        val apiHashEnc = Base64.encode(credentialCipher.encrypt(credentials.apiHash.encodeToByteArray()))
        dataStore.edit {
            it[PreferenceKeys.API_ID_ENCRYPTED] = apiIdEnc
            it[PreferenceKeys.API_HASH_ENCRYPTED] = apiHashEnc
        }
    }

    override suspend fun clearTelegramCredentials() {
        dataStore.edit {
            it.remove(PreferenceKeys.API_ID_ENCRYPTED)
            it.remove(PreferenceKeys.API_HASH_ENCRYPTED)
        }
    }

    private fun Preferences.toUserPreferences(): UserPreferences {
        val defaults = UserPreferences()
        // vc243: clamp a stored pre-vc242 limit on read as well, so the
        // slider and the cleanup worker can never act on the old 1024
        // even before migrateCacheLimitOnce() persists the flag. The
        // next write (any settings save) persists clamp + flag + note.
        // vc277: same read-side pattern for the show-hidden default —
        // a stored pre-vc277 true reads as off until the next write
        // persists the migration flag; his toggle then wins forever.
        // vc280 Note 86: same read-side pattern for the Gallery header
        // default — a stored pre-vc280 false (expanded) reads as
        // collapsed until the next write persists the migration flag;
        // his strip tap then wins forever.
        return migrateGalleryHeaderDefaultOnce(
            migrateShowHiddenDefaultOnce(migrateCacheLimitOnce(UserPreferences(
            onboardingComplete = this[PreferenceKeys.ONBOARDING_COMPLETE]
                ?: defaults.onboardingComplete,
            storageChatId = this[PreferenceKeys.STORAGE_CHAT_ID],
            autoBackupEnabled = this[PreferenceKeys.AUTO_BACKUP_ENABLED]
                ?: defaults.autoBackupEnabled,
            instantBackupEnabled = this[PreferenceKeys.INSTANT_BACKUP_ENABLED]
                ?: defaults.instantBackupEnabled,
            backupFolders = this[PreferenceKeys.BACKUP_FOLDERS] ?: defaults.backupFolders,
            backupWifiOnly = this[PreferenceKeys.BACKUP_WIFI_ONLY] ?: defaults.backupWifiOnly,
            downloadDirectory = this[PreferenceKeys.DOWNLOAD_DIRECTORY],
            keepFolderStructure = this[PreferenceKeys.KEEP_FOLDER_STRUCTURE]
                ?: defaults.keepFolderStructure,
            backupChargingOnly = this[PreferenceKeys.BACKUP_CHARGING_ONLY]
                ?: defaults.backupChargingOnly,
            backupIntervalHours = this[PreferenceKeys.BACKUP_INTERVAL_HOURS]
                ?: defaults.backupIntervalHours,
            backupMaxFileSizeMb = this[PreferenceKeys.BACKUP_MAX_FILE_SIZE_MB]
                ?: defaults.backupMaxFileSizeMb,
            maxCacheSizeMb = this[PreferenceKeys.MAX_CACHE_SIZE_MB] ?: defaults.maxCacheSizeMb,
            cacheLimit256MigrationDone = this[PreferenceKeys.CACHE_LIMIT_256_MIGRATION_DONE]
                ?: defaults.cacheLimit256MigrationDone,
            cacheLimitMigrationNotePending =
                this[PreferenceKeys.CACHE_LIMIT_MIGRATION_NOTE_PENDING]
                    ?: defaults.cacheLimitMigrationNotePending,
            trashAutoClearDays = this[PreferenceKeys.TRASH_AUTO_CLEAR_DAYS]
                ?: defaults.trashAutoClearDays,
            blockScreenCapture = this[PreferenceKeys.BLOCK_SCREEN_CAPTURE]
                ?: defaults.blockScreenCapture,
            appLockEnabled = this[PreferenceKeys.APP_LOCK_ENABLED] ?: defaults.appLockEnabled,
            autoLockTimeoutMinutes = this[PreferenceKeys.AUTO_LOCK_TIMEOUT_MINUTES]
                ?: defaults.autoLockTimeoutMinutes,
            encryptFiles = this[PreferenceKeys.ENCRYPT_FILES] ?: defaults.encryptFiles,
            deleteAfterUpload = this[PreferenceKeys.DELETE_AFTER_UPLOAD]
                ?: defaults.deleteAfterUpload,
            encryptThumbnails = this[PreferenceKeys.ENCRYPT_THUMBNAILS]
                ?: defaults.encryptThumbnails,
            folderOwnershipRepaired = this[PreferenceKeys.FOLDER_OWNERSHIP_REPAIRED]
                ?: defaults.folderOwnershipRepaired,
            keyBackupCreated = this[PreferenceKeys.KEY_BACKUP_CREATED]
                ?: defaults.keyBackupCreated,
            theme = enumOrDefault(this[PreferenceKeys.THEME], defaults.theme),
            language = AppLanguage.fromCode(this[PreferenceKeys.LANGUAGE]),
            dynamicColor = this[PreferenceKeys.DYNAMIC_COLOR] ?: defaults.dynamicColor,
            accentColor = enumOrDefault(this[PreferenceKeys.ACCENT_COLOR], defaults.accentColor),
            accentLevel = enumOrDefault(this[PreferenceKeys.ACCENT_LEVEL], defaults.accentLevel),
            displayRefreshRate = this[PreferenceKeys.DISPLAY_REFRESH_RATE]
                ?: defaults.displayRefreshRate,
            viewMode = enumOrDefault(this[PreferenceKeys.VIEW_MODE], defaults.viewMode),
            galleryViewMode = enumOrDefault(
                this[PreferenceKeys.GALLERY_VIEW_MODE],
                enumOrDefault(this[PreferenceKeys.VIEW_MODE], defaults.galleryViewMode)
            ),
            galleryGridSize = this[PreferenceKeys.GALLERY_GRID_SIZE]
                ?: this[PreferenceKeys.GRID_SIZE]
                ?: defaults.galleryGridSize,
            gridSize = this[PreferenceKeys.GRID_SIZE] ?: defaults.gridSize,
            albumGridSize = this[PreferenceKeys.ALBUM_GRID_SIZE] ?: defaults.albumGridSize,
            galleryHeaderCollapsed = this[PreferenceKeys.GALLERY_HEADER_COLLAPSED]
                ?: defaults.galleryHeaderCollapsed,
            galleryHeaderDefaultMigrationDone =
                this[PreferenceKeys.GALLERY_HEADER_DEFAULT_MIGRATION_DONE]
                    ?: defaults.galleryHeaderDefaultMigrationDone,
            layoutDensity = enumOrDefault(
                this[PreferenceKeys.LAYOUT_DENSITY],
                defaults.layoutDensity
            ),
            showHiddenFiles = this[PreferenceKeys.SHOW_HIDDEN_FILES] ?: defaults.showHiddenFiles,
            showHiddenDefaultMigrationDone =
                this[PreferenceKeys.SHOW_HIDDEN_DEFAULT_MIGRATION_DONE]
                    ?: defaults.showHiddenDefaultMigrationDone,
            showArchivedFiles = this[PreferenceKeys.SHOW_ARCHIVED_FILES]
                ?: defaults.showArchivedFiles,
            showRecentFiles = this[PreferenceKeys.SHOW_RECENT_FILES] ?: defaults.showRecentFiles,
            linkPreviews = this[PreferenceKeys.LINK_PREVIEWS] ?: defaults.linkPreviews,
            showThumbnailPills = this[PreferenceKeys.SHOW_THUMBNAIL_PILLS]
                ?: defaults.showThumbnailPills,
            browsingState = this[PreferenceKeys.BROWSING_STATE] ?: defaults.browsingState,
            updateCheckEnabled = this[PreferenceKeys.UPDATE_CHECK_ENABLED]
                ?: defaults.updateCheckEnabled,
            lastUpdateCheckAt = this[PreferenceKeys.LAST_UPDATE_CHECK_AT]
                ?: defaults.lastUpdateCheckAt,
            notifiedUpdateVersion = this[PreferenceKeys.NOTIFIED_UPDATE_VERSION]
                ?: defaults.notifiedUpdateVersion,
            skippedUpdateVersion = this[PreferenceKeys.SKIPPED_UPDATE_VERSION]
                ?: defaults.skippedUpdateVersion,
            proxyEnabled = this[PreferenceKeys.PROXY_ENABLED] ?: defaults.proxyEnabled,
            activeProxyId = this[PreferenceKeys.ACTIVE_PROXY_ID] ?: defaults.activeProxyId,
            fastUploadEnabled = this[PreferenceKeys.FAST_UPLOAD_ENABLED]
                ?: defaults.fastUploadEnabled,
            fastUploadLanes = this[PreferenceKeys.FAST_UPLOAD_LANES]
                ?: defaults.fastUploadLanes,
            textPreviewScale = this[PreferenceKeys.TEXT_PREVIEW_SCALE]
                ?: defaults.textPreviewScale,
            previewBackgroundMode = enumOrDefault(
                this[PreferenceKeys.PREVIEW_BACKGROUND_MODE],
                defaults.previewBackgroundMode
            ),
            imageFilmstripEnabled = this[PreferenceKeys.IMAGE_FILMSTRIP_ENABLED]
                ?: defaults.imageFilmstripEnabled,
            // vc189 note4 matrix migration: the pre-matrix TRANSPARENT
            // theme value is superseded by mode x pill — a stored
            // TRANSPARENT resolves to DARK + pill ON, exactly the dark
            // glass the user has been seeing. The write path then persists
            // the migrated pair, so the migration runs once.
            playerTheme = when (
                val stored = enumOrDefault(
                    this[PreferenceKeys.PLAYER_THEME],
                    defaults.playerTheme
                )
            ) {
                PlayerTheme.TRANSPARENT -> PlayerTheme.DARK
                else -> stored
            },
            playerPillEnabled = (this[PreferenceKeys.PLAYER_PILL_ENABLED]
                ?: defaults.playerPillEnabled) ||
                this[PreferenceKeys.PLAYER_THEME] == PlayerTheme.TRANSPARENT.name,
            playerStyle = this[PreferenceKeys.PLAYER_STYLE] ?: defaults.playerStyle,
            videoPlayerStyle = this[PreferenceKeys.VIDEO_PLAYER_STYLE]
                ?: defaults.videoPlayerStyle,
            playerIconColor = enumOrDefault(
                this[PreferenceKeys.PLAYER_ICON_COLOR],
                defaults.playerIconColor
            ),
            doubleTapSeekSeconds = (this[PreferenceKeys.DOUBLE_TAP_SEEK_SECONDS]
                ?: defaults.doubleTapSeekSeconds).coerceAtLeast(1),
            playerBackingStrength = enumOrDefault(
                this[PreferenceKeys.PLAYER_BACKING_STRENGTH],
                defaults.playerBackingStrength
            ),
            playerCustomColors = this[PreferenceKeys.PLAYER_CUSTOM_COLORS]
                ?: defaults.playerCustomColors,
            playerTopRowButtons = this[PreferenceKeys.PLAYER_TOP_ROW_BUTTONS]
                ?: defaults.playerTopRowButtons,
            playerPinchZoomEnabled = this[PreferenceKeys.PLAYER_PINCH_ZOOM_ENABLED]
                ?: defaults.playerPinchZoomEnabled,
            playerPinchZoomKeepOpen = this[PreferenceKeys.PLAYER_PINCH_ZOOM_KEEP_OPEN]
                ?: defaults.playerPinchZoomKeepOpen,
            sortField = enumOrDefault(this[PreferenceKeys.SORT_FIELD], defaults.sortField),
            sortDirection = enumOrDefault(
                this[PreferenceKeys.SORT_DIRECTION],
                defaults.sortDirection
            ),
            gallerySortField = enumOrDefault(
                this[PreferenceKeys.GALLERY_SORT_FIELD],
                defaults.gallerySortField
            ),
            gallerySortDirection = enumOrDefault(
                this[PreferenceKeys.GALLERY_SORT_DIRECTION],
                defaults.gallerySortDirection
            ),
            // vc189 Note 46: until an albums sort is stored under its own
            // keys, seed it from the gallery sort the Albums tab used to
            // share, so an existing user's album order does not change on
            // upgrade. The write path persists the seeded pair under the
            // album keys, so the seed runs once.
            albumSortField = this[PreferenceKeys.ALBUM_SORT_FIELD]?.let { stored ->
                enumOrDefault(stored, defaults.albumSortField)
            } ?: AlbumSortField.fromFileSortField(
                enumOrDefault(this[PreferenceKeys.GALLERY_SORT_FIELD], defaults.gallerySortField)
            ),
            albumSortDirection = this[PreferenceKeys.ALBUM_SORT_DIRECTION]?.let { stored ->
                enumOrDefault(stored, defaults.albumSortDirection)
            } ?: enumOrDefault(
                this[PreferenceKeys.GALLERY_SORT_DIRECTION],
                defaults.albumSortDirection
            ),
            audioGalleryMode = enumOrDefault(
                this[PreferenceKeys.AUDIO_GALLERY_MODE], defaults.audioGalleryMode
            ),
            audioFolderSortField = enumOrDefault(
                this[PreferenceKeys.AUDIO_FOLDER_SORT_FIELD],
                defaults.audioFolderSortField
            ),
            audioFolderSortDirection = enumOrDefault(
                this[PreferenceKeys.AUDIO_FOLDER_SORT_DIRECTION],
                defaults.audioFolderSortDirection
            ),
            archiveThumbnailSize = enumOrDefault(
                this[PreferenceKeys.ARCHIVE_THUMBNAIL_SIZE],
                defaults.archiveThumbnailSize
            ),
            archiveSortField = enumOrDefault(
                this[PreferenceKeys.ARCHIVE_SORT_FIELD],
                defaults.archiveSortField
            ),
            archiveSortDirection = enumOrDefault(
                this[PreferenceKeys.ARCHIVE_SORT_DIRECTION],
                defaults.archiveSortDirection
            ),
            backgroundPlayback = this[PreferenceKeys.BACKGROUND_PLAYBACK]
                ?: defaults.backgroundPlayback,
            pictureInPicture = this[PreferenceKeys.PICTURE_IN_PICTURE]
                ?: defaults.pictureInPicture,
            floatingWindow = this[PreferenceKeys.FLOATING_WINDOW]
                ?: defaults.floatingWindow,
            audioMiniBar = this[PreferenceKeys.AUDIO_MINI_BAR]
                ?: defaults.audioMiniBar,
            lyricsTextScale = this[PreferenceKeys.LYRICS_TEXT_SCALE]
                ?: defaults.lyricsTextScale,
            lyricsFontWeight = this[PreferenceKeys.LYRICS_FONT_WEIGHT]
                ?: defaults.lyricsFontWeight,
            lyricsFontFamily = this[PreferenceKeys.LYRICS_FONT_FAMILY]
                ?: defaults.lyricsFontFamily,
            playbackShuffle = this[PreferenceKeys.PLAYBACK_SHUFFLE]
                ?: defaults.playbackShuffle,
            playbackRepeatAll = this[PreferenceKeys.PLAYBACK_REPEAT_ALL]
                ?: defaults.playbackRepeatAll,
            queueAutoplay = this[PreferenceKeys.QUEUE_AUTOPLAY]
                ?: defaults.queueAutoplay,
            adaptColorsToArtwork = this[
                PreferenceKeys.ADAPT_COLORS_TO_ARTWORK
            ] ?: defaults.adaptColorsToArtwork,
            showLyrics = this[PreferenceKeys.SHOW_LYRICS]
                ?: defaults.showLyrics,
            lyricsSyncOffsetMs = this[PreferenceKeys.LYRICS_SYNC_OFFSET_MS]
                ?: defaults.lyricsSyncOffsetMs,
            lyricsSourceOrder = this[PreferenceKeys.LYRICS_SOURCE_ORDER]
                ?: defaults.lyricsSourceOrder,
            lyricsDisabledSources = this[PreferenceKeys.LYRICS_DISABLED_SOURCES]
                ?: defaults.lyricsDisabledSources,
            pdfEngine = enumOrDefault(
                this[PreferenceKeys.PDF_ENGINE],
                defaults.pdfEngine
            ),
            lyricsRomanizationLanguages = this[PreferenceKeys.LYRICS_ROMANIZATION_LANGUAGES]
                ?: defaults.lyricsRomanizationLanguages,
            streamBeforeDownload = this[PreferenceKeys.STREAM_BEFORE_DOWNLOAD]
                ?: defaults.streamBeforeDownload,
            preferredAudioLanguage = this[PreferenceKeys.PREFERRED_AUDIO_LANGUAGE]
                ?: defaults.preferredAudioLanguage,
            preferredSubtitleLanguage = this[PreferenceKeys.PREFERRED_SUBTITLE_LANGUAGE]
                ?: defaults.preferredSubtitleLanguage,
            backupNotifications = this[PreferenceKeys.BACKUP_NOTIFICATIONS]
                ?: defaults.backupNotifications,
            failureNotifications = this[PreferenceKeys.FAILURE_NOTIFICATIONS]
                ?: defaults.failureNotifications,
            transferConcurrency = this[PreferenceKeys.TRANSFER_CONCURRENCY]
                ?: defaults.transferConcurrency,
            transferRetryCount = this[PreferenceKeys.TRANSFER_RETRY_COUNT]
                ?: defaults.transferRetryCount,
            transfersSortOrder = this[PreferenceKeys.TRANSFERS_SORT_ORDER]
                ?: defaults.transfersSortOrder,
            transfersPauseHeld = this[PreferenceKeys.TRANSFERS_PAUSE_HELD]
                ?: defaults.transfersPauseHeld,
            allowMeteredTransfers = this[PreferenceKeys.ALLOW_METERED_TRANSFERS]
                ?: defaults.allowMeteredTransfers,
            debugLogging = this[PreferenceKeys.DEBUG_LOGGING] ?: defaults.debugLogging
        )).preferences))
    }

    private fun androidx.datastore.preferences.core.MutablePreferences.write(prefs: UserPreferences) {
        this[PreferenceKeys.ONBOARDING_COMPLETE] = prefs.onboardingComplete
        prefs.storageChatId?.let { this[PreferenceKeys.STORAGE_CHAT_ID] = it }
            ?: remove(PreferenceKeys.STORAGE_CHAT_ID)
        this[PreferenceKeys.AUTO_BACKUP_ENABLED] = prefs.autoBackupEnabled
        this[PreferenceKeys.INSTANT_BACKUP_ENABLED] = prefs.instantBackupEnabled
        this[PreferenceKeys.BACKUP_FOLDERS] = prefs.backupFolders
        this[PreferenceKeys.BACKUP_WIFI_ONLY] = prefs.backupWifiOnly
        prefs.downloadDirectory?.let { this[PreferenceKeys.DOWNLOAD_DIRECTORY] = it }
            ?: remove(PreferenceKeys.DOWNLOAD_DIRECTORY)
        this[PreferenceKeys.KEEP_FOLDER_STRUCTURE] = prefs.keepFolderStructure
        this[PreferenceKeys.BACKUP_CHARGING_ONLY] = prefs.backupChargingOnly
        this[PreferenceKeys.BACKUP_INTERVAL_HOURS] = prefs.backupIntervalHours
        this[PreferenceKeys.BACKUP_MAX_FILE_SIZE_MB] = prefs.backupMaxFileSizeMb
        this[PreferenceKeys.MAX_CACHE_SIZE_MB] = prefs.maxCacheSizeMb
        this[PreferenceKeys.CACHE_LIMIT_256_MIGRATION_DONE] = prefs.cacheLimit256MigrationDone
        this[PreferenceKeys.CACHE_LIMIT_MIGRATION_NOTE_PENDING] =
            prefs.cacheLimitMigrationNotePending
        this[PreferenceKeys.TRASH_AUTO_CLEAR_DAYS] = prefs.trashAutoClearDays
        this[PreferenceKeys.BLOCK_SCREEN_CAPTURE] = prefs.blockScreenCapture
        this[PreferenceKeys.APP_LOCK_ENABLED] = prefs.appLockEnabled
        this[PreferenceKeys.AUTO_LOCK_TIMEOUT_MINUTES] = prefs.autoLockTimeoutMinutes
        this[PreferenceKeys.ENCRYPT_FILES] = prefs.encryptFiles
        this[PreferenceKeys.DELETE_AFTER_UPLOAD] = prefs.deleteAfterUpload
        this[PreferenceKeys.ENCRYPT_THUMBNAILS] = prefs.encryptThumbnails
        this[PreferenceKeys.KEY_BACKUP_CREATED] = prefs.keyBackupCreated
        this[PreferenceKeys.FOLDER_OWNERSHIP_REPAIRED] = prefs.folderOwnershipRepaired
        this[PreferenceKeys.THEME] = prefs.theme.name
        this[PreferenceKeys.LANGUAGE] = prefs.language.code
        this[PreferenceKeys.DYNAMIC_COLOR] = prefs.dynamicColor
        this[PreferenceKeys.ACCENT_COLOR] = prefs.accentColor.name
        this[PreferenceKeys.ACCENT_LEVEL] = prefs.accentLevel.name
        this[PreferenceKeys.DISPLAY_REFRESH_RATE] = prefs.displayRefreshRate
        this[PreferenceKeys.VIEW_MODE] = prefs.viewMode.name
        this[PreferenceKeys.GALLERY_VIEW_MODE] = prefs.galleryViewMode.name
        this[PreferenceKeys.GALLERY_GRID_SIZE] = prefs.galleryGridSize
        this[PreferenceKeys.GRID_SIZE] = prefs.gridSize
        this[PreferenceKeys.ALBUM_GRID_SIZE] = prefs.albumGridSize
        this[PreferenceKeys.GALLERY_HEADER_COLLAPSED] = prefs.galleryHeaderCollapsed
        this[PreferenceKeys.GALLERY_HEADER_DEFAULT_MIGRATION_DONE] =
            prefs.galleryHeaderDefaultMigrationDone
        this[PreferenceKeys.LAYOUT_DENSITY] = prefs.layoutDensity.name
        this[PreferenceKeys.SHOW_HIDDEN_FILES] = prefs.showHiddenFiles
        this[PreferenceKeys.SHOW_HIDDEN_DEFAULT_MIGRATION_DONE] =
            prefs.showHiddenDefaultMigrationDone
        this[PreferenceKeys.SHOW_ARCHIVED_FILES] = prefs.showArchivedFiles
        this[PreferenceKeys.SHOW_RECENT_FILES] = prefs.showRecentFiles
        this[PreferenceKeys.LINK_PREVIEWS] = prefs.linkPreviews
        this[PreferenceKeys.SHOW_THUMBNAIL_PILLS] = prefs.showThumbnailPills
        this[PreferenceKeys.BROWSING_STATE] = prefs.browsingState
        this[PreferenceKeys.UPDATE_CHECK_ENABLED] = prefs.updateCheckEnabled
        this[PreferenceKeys.LAST_UPDATE_CHECK_AT] = prefs.lastUpdateCheckAt
        this[PreferenceKeys.NOTIFIED_UPDATE_VERSION] = prefs.notifiedUpdateVersion
        this[PreferenceKeys.SKIPPED_UPDATE_VERSION] = prefs.skippedUpdateVersion
        this[PreferenceKeys.PROXY_ENABLED] = prefs.proxyEnabled
        this[PreferenceKeys.ACTIVE_PROXY_ID] = prefs.activeProxyId
        this[PreferenceKeys.FAST_UPLOAD_ENABLED] = prefs.fastUploadEnabled
        this[PreferenceKeys.FAST_UPLOAD_LANES] =
            when (prefs.fastUploadLanes) { 1, 2, 4, 8 -> prefs.fastUploadLanes else -> 4 }
        this[PreferenceKeys.TEXT_PREVIEW_SCALE] = prefs.textPreviewScale
        this[PreferenceKeys.PREVIEW_BACKGROUND_MODE] = prefs.previewBackgroundMode.name
        this[PreferenceKeys.IMAGE_FILMSTRIP_ENABLED] = prefs.imageFilmstripEnabled
        this[PreferenceKeys.PLAYER_THEME] = prefs.playerTheme.name
        this[PreferenceKeys.PLAYER_STYLE] = prefs.playerStyle
        this[PreferenceKeys.VIDEO_PLAYER_STYLE] = prefs.videoPlayerStyle
        this[PreferenceKeys.PLAYER_PILL_ENABLED] = prefs.playerPillEnabled
        this[PreferenceKeys.PLAYER_ICON_COLOR] = prefs.playerIconColor.name
        this[PreferenceKeys.DOUBLE_TAP_SEEK_SECONDS] = prefs.doubleTapSeekSeconds.coerceAtLeast(1)
        this[PreferenceKeys.PLAYER_BACKING_STRENGTH] = prefs.playerBackingStrength.name
        this[PreferenceKeys.PLAYER_CUSTOM_COLORS] = prefs.playerCustomColors
        this[PreferenceKeys.PLAYER_TOP_ROW_BUTTONS] = prefs.playerTopRowButtons
        this[PreferenceKeys.PLAYER_PINCH_ZOOM_ENABLED] = prefs.playerPinchZoomEnabled
        this[PreferenceKeys.PLAYER_PINCH_ZOOM_KEEP_OPEN] = prefs.playerPinchZoomKeepOpen
        this[PreferenceKeys.SORT_FIELD] = prefs.sortField.name
        this[PreferenceKeys.SORT_DIRECTION] = prefs.sortDirection.name
        this[PreferenceKeys.GALLERY_SORT_FIELD] = prefs.gallerySortField.name
        this[PreferenceKeys.GALLERY_SORT_DIRECTION] = prefs.gallerySortDirection.name
        this[PreferenceKeys.ALBUM_SORT_FIELD] = prefs.albumSortField.name
        this[PreferenceKeys.ALBUM_SORT_DIRECTION] = prefs.albumSortDirection.name
        this[PreferenceKeys.AUDIO_GALLERY_MODE] = prefs.audioGalleryMode.name
        this[PreferenceKeys.AUDIO_FOLDER_SORT_FIELD] = prefs.audioFolderSortField.name
        this[PreferenceKeys.AUDIO_FOLDER_SORT_DIRECTION] =
            prefs.audioFolderSortDirection.name
        this[PreferenceKeys.ARCHIVE_THUMBNAIL_SIZE] = prefs.archiveThumbnailSize.name
        this[PreferenceKeys.ARCHIVE_SORT_FIELD] = prefs.archiveSortField.name
        this[PreferenceKeys.ARCHIVE_SORT_DIRECTION] = prefs.archiveSortDirection.name
        this[PreferenceKeys.BACKGROUND_PLAYBACK] = prefs.backgroundPlayback
        this[PreferenceKeys.PICTURE_IN_PICTURE] = prefs.pictureInPicture
        this[PreferenceKeys.FLOATING_WINDOW] = prefs.floatingWindow
        this[PreferenceKeys.AUDIO_MINI_BAR] = prefs.audioMiniBar
        this[PreferenceKeys.LYRICS_TEXT_SCALE] = prefs.lyricsTextScale
        this[PreferenceKeys.LYRICS_FONT_WEIGHT] = prefs.lyricsFontWeight
        this[PreferenceKeys.LYRICS_FONT_FAMILY] = prefs.lyricsFontFamily
        this[PreferenceKeys.PLAYBACK_SHUFFLE] = prefs.playbackShuffle
        this[PreferenceKeys.PLAYBACK_REPEAT_ALL] = prefs.playbackRepeatAll
        this[PreferenceKeys.QUEUE_AUTOPLAY] = prefs.queueAutoplay
        this[PreferenceKeys.ADAPT_COLORS_TO_ARTWORK] =
            prefs.adaptColorsToArtwork
        this[PreferenceKeys.SHOW_LYRICS] = prefs.showLyrics
        this[PreferenceKeys.LYRICS_SYNC_OFFSET_MS] = prefs.lyricsSyncOffsetMs
        this[PreferenceKeys.LYRICS_SOURCE_ORDER] = prefs.lyricsSourceOrder
        this[PreferenceKeys.LYRICS_DISABLED_SOURCES] = prefs.lyricsDisabledSources
        this[PreferenceKeys.PDF_ENGINE] = prefs.pdfEngine.name
        this[PreferenceKeys.LYRICS_ROMANIZATION_LANGUAGES] = prefs.lyricsRomanizationLanguages
        this[PreferenceKeys.STREAM_BEFORE_DOWNLOAD] = prefs.streamBeforeDownload
        this[PreferenceKeys.PREFERRED_AUDIO_LANGUAGE] = prefs.preferredAudioLanguage
        this[PreferenceKeys.PREFERRED_SUBTITLE_LANGUAGE] = prefs.preferredSubtitleLanguage
        this[PreferenceKeys.BACKUP_NOTIFICATIONS] = prefs.backupNotifications
        this[PreferenceKeys.FAILURE_NOTIFICATIONS] = prefs.failureNotifications
        this[PreferenceKeys.TRANSFER_CONCURRENCY] = prefs.transferConcurrency
        this[PreferenceKeys.TRANSFER_RETRY_COUNT] = prefs.transferRetryCount
        this[PreferenceKeys.TRANSFERS_SORT_ORDER] = prefs.transfersSortOrder
        this[PreferenceKeys.TRANSFERS_PAUSE_HELD] = prefs.transfersPauseHeld
        this[PreferenceKeys.ALLOW_METERED_TRANSFERS] = prefs.allowMeteredTransfers
        this[PreferenceKeys.DEBUG_LOGGING] = prefs.debugLogging
    }

    private inline fun <reified T : Enum<T>> enumOrDefault(name: String?, default: T): T =
        name?.let { runCatching { enumValueOf<T>(it) }.getOrNull() } ?: default
}
