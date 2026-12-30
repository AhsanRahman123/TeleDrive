package com.drdisagree.teledrive.domain.model

/** vc263: Gallery Audio tab mode. ALL = flat song list (default, unchanged
 * behaviour until chosen); FOLDERS = nested audio folder cards. */
enum class AudioGalleryMode { ALL, FOLDERS }

data class UserPreferences(
    val onboardingComplete: Boolean = false,
    val storageChatId: Long? = null,

    val autoBackupEnabled: Boolean = false,
    val instantBackupEnabled: Boolean = true,
    val backupFolders: Set<String> = emptySet(),
    val backupWifiOnly: Boolean = false,
    val downloadDirectory: String? = null,
    /** vc280: false = downloads land flat in the download folder,
     * without recreating the drive's folder tree. */
    val keepFolderStructure: Boolean = true,
    val backupChargingOnly: Boolean = false,
    val backupIntervalHours: Int = 24,
    val backupMaxFileSizeMb: Int = 0,

    /** vc242 minimal footprint: 256 MB default (was 1 GB); slider can raise it. */
    val maxCacheSizeMb: Int = 256,
    /**
     * vc243: the one-time clamp of a stored pre-vc242 limit (his stored
     * 1024 MB beat the new 256 MB default, so enforcement bounded
     * Telegram downloads at 1 GB). Once true, the slider is his again —
     * raising it past 256 is never clamped a second time.
     */
    val cacheLimit256MigrationDone: Boolean = false,
    /** vc243: plain note under the slider until he dismisses it. */
    val cacheLimitMigrationNotePending: Boolean = false,
    val trashAutoClearDays: Int = 30,

    val appLockEnabled: Boolean = false,
    val blockScreenCapture: Boolean = false,
    val autoLockTimeoutMinutes: Int = 5,
    val encryptFiles: Boolean = false,
    val deleteAfterUpload: Boolean = false,
    val encryptThumbnails: Boolean = false,
    val keyBackupCreated: Boolean = false,
    val folderOwnershipRepaired: Boolean = false,

    val theme: AppTheme = AppTheme.SYSTEM,
    val language: AppLanguage = AppLanguage.SYSTEM,
    val dynamicColor: Boolean = true,
    val accentColor: AccentColor = AccentColor.BLUE,
    val accentLevel: AccentLevel = AccentLevel.MEDIUM,
    val displayRefreshRate: Int = 60,
    val viewMode: ViewMode = ViewMode.GRID,
    val gridSize: Int = 3,
    val galleryViewMode: ViewMode = ViewMode.GRID,
    val galleryGridSize: Int = 3,
    val albumGridSize: Int = 3,
    /** vc233: the Gallery header stack (tabs/search/chips/advanced filters)
     * is put away by his tap on the strip under it and stays away — across
     * leaving/returning to Gallery and app restarts — until he taps the
     * strip again. Scrolling never changes it.
     * vc280 Note 86: default is now collapsed (filters put away, list
     * first); see migrateGalleryHeaderDefaultOnce for stored values. */
    val galleryHeaderCollapsed: Boolean = true,
    /** vc280 Note 86: one-time collapse of the stored pre-vc280 default
     * (false, written by any earlier settings save). Once true, the
     * strip tap is his again and is never forced collapsed a second
     * time. */
    val galleryHeaderDefaultMigrationDone: Boolean = false,
    val layoutDensity: LayoutDensity = LayoutDensity.COMFORTABLE,
    /** vc277 (Notes 25/81/82): hidden/system folders are not listed by
     * default; his Show-hidden toggle is respected once he sets it. */
    val showHiddenFiles: Boolean = false,
    /** vc277: one-time turn-off of the stored pre-vc277 default (true,
     * written by any earlier settings save). Once true, the toggle is
     * his again and is never forced off a second time. */
    val showHiddenDefaultMigrationDone: Boolean = false,
    val showArchivedFiles: Boolean = true,
    val showRecentFiles: Boolean = true,
    val linkPreviews: Boolean = true,
    /** vc235 item 15: number+kind frosted pill on thumbnails. Default on. */
    val showThumbnailPills: Boolean = true,
    /** vc235 item 20: universal last-position memory (see BrowsingState). */
    val browsingState: String = "",
    val textPreviewScale: Float = 1f,
    val previewBackgroundMode: PreviewBackgroundMode = PreviewBackgroundMode.THEME,
    /** vc242: bottom thumbnail filmstrip in the Android image viewer. Default on; PC strip has no toggle. */
    val imageFilmstripEnabled: Boolean = true,
    val playerTheme: PlayerTheme = PlayerTheme.DARK,
    /** vc216: selectable audio-player UI. "" = the stock Pranto Drive player
     * (default, untouched); other values name an alternate Limusic-style
     * player screen (see PlayerStyle in the android preview package). */
    val playerStyle: String = "",
    /** vc235: selectable video-player UI. "" = the stock Pranto Drive player
     * (default, untouched); "ARC" names the Arc video player screen (see
     * PlayerStyle in the android preview package). */
    val videoPlayerStyle: String = "",
    /** vc189 Note 31: transport buttons sit on the pill surface (true) or float over the scrim (false). */
    val playerPillEnabled: Boolean = true,
    /** vc189 Note 32: explicit player control glyph colour; THEME_DEFAULT keeps the theme's colour. */
    val playerIconColor: PlayerIconColor = PlayerIconColor.THEME_DEFAULT,
    /** vc235 item 8: glass backing strength behind player controls. */
    val playerBackingStrength: PlayerBackingStrength = PlayerBackingStrength.SOFT,
    /** vc235 item 8: custom player colours (PlayerCustomColorsCodec string; "" = theme defaults). */
    val playerCustomColors: String = "",
    /** vc235 items 7/8: pinned top-row buttons in order (PlayerTopRowCodec; "" = item 7 default set). */
    val playerTopRowButtons: String = "",
    /** vc235 item 9: pinch zoom on the video stage. */
    val playerPinchZoomEnabled: Boolean = true,
    /** vc235 item 9: ON = zoom stays open after letting go; OFF = springs back on release. */
    val playerPinchZoomKeepOpen: Boolean = true,
    /** vc189 Note 24: double-tap seek interval in seconds (>=1, no ceiling). */
    val doubleTapSeekSeconds: Int = 10,

    val sortField: FileSortField = FileSortField.NAME,
    val sortDirection: SortDirection = SortDirection.ASCENDING,
    val gallerySortField: FileSortField = FileSortField.DATE_MODIFIED,
    val gallerySortDirection: SortDirection = SortDirection.DESCENDING,
    /**
     * vc189 Note 46: the Albums tab's own remembered sort. Separate from the
     * gallery media sort because [AlbumSortField.ITEM_COUNT] is albums-only.
     * Defaults mirror the gallery media sort so a fresh install orders
     * albums exactly as before Note 46.
     */
    val albumSortField: AlbumSortField = AlbumSortField.DATE_MODIFIED,
    val albumSortDirection: SortDirection = SortDirection.DESCENDING,
    /** vc263: Audio tab All/Folders toggle, remembered per device. */
    val audioGalleryMode: AudioGalleryMode = AudioGalleryMode.ALL,
    /** vc263: audio folder cards' own sort, separate from Albums. */
    val audioFolderSortField: AlbumSortField = AlbumSortField.DATE_MODIFIED,
    val audioFolderSortDirection: SortDirection = SortDirection.DESCENDING,
    /** The ZIP viewer's own remembered sort, mirroring the gallery's per-view pair. */
    val archiveSortField: FileSortField = FileSortField.NAME,
    val archiveSortDirection: SortDirection = SortDirection.ASCENDING,
    /** The ZIP viewer's remembered thumbnail size step (vc184 P7). */
    val archiveThumbnailSize: ThumbnailSize = ThumbnailSize.MEDIUM,

    val backgroundPlayback: Boolean = false,
    /** vc202 W7 (note 12): the in-player PiP master switch. Default ON —
     * PiP already exists and is used; the toggle must not change
     * behaviour for anyone who never touches it. */
    val pictureInPicture: Boolean = true,
    /** vc238: floating window on Back from video (Android). ON +
     * Background Play ON + Back = resizable floating window; OFF =
     * audio mini bar above the nav pill. One persisted switch shown
     * in Settings > Playback and inside the player's settings.
     * Initial ON (he likes the floating window). System PiP on Home
     * is separate ([pictureInPicture]) and unchanged. */
    val floatingWindow: Boolean = true,
    /** vc265: the audio player's floating mini bar switch, independent
     * of [floatingWindow] (video). OFF hides the bar while playback
     * continues (notification / reopening the file returns); ON shows
     * it again immediately, mid-song. Settings-switch only. */
    val audioMiniBar: Boolean = true,
    /** vc265: lyrics Aa text-size scale (0.85 / 1.0 / 1.15 / 1.3). */
    val lyricsTextScale: Float = 1.0f,
    /** vc278 Note 52: lyrics line weight choice (Normal/Medium/
     * SemiBold/Bold), Settings -> Playback -> Lyrics appearance. */
    val lyricsFontWeight: String = "SemiBold",
    /** vc278 Note 52: lyrics font choice (Sans/Serif/Mono/Cursive). */
    val lyricsFontFamily: String = "Sans",
    /** vc278 Note 20: shuffle/repeat-all persist until he changes
     * them — navigate/restart must not silently turn them off. */
    val playbackShuffle: Boolean = false,
    val playbackRepeatAll: Boolean = false,
    /** vc265: queue Autoplay toggle. ON = the queue advances to the
     * next song on its own; OFF = playback stops at the end of the
     * current song (manual Next still works, repeat-one still
     * loops). Honoured in BackgroundPlaybackController.requestAdvance
     * + executeQueueAdvance (bug-hunt H1). */
    val queueAutoplay: Boolean = true,
    /** vc265: cover-driven accent + background wash ("Adapt colors
     * to artwork"). OFF keeps the theme accent for every song. */
    val adaptColorsToArtwork: Boolean = true,
    /** vc202 W2 note 3(d): show lyrics on the audio stage; persisted like the other player preferences. */
    val showLyrics: Boolean = true,
    /** vc203 (report 82 note 15): lyrics sync offset in ms, set from the
     * audio player's More sheet; persisted like the other player preferences. */
    val lyricsSyncOffsetMs: Long = 0L,
    /** vc210: the user's online-lyrics source try-order — source labels
     * joined with commas ("" = the built-in default order); parsed by
     * LyricsSourcePrefs in the media core. Set in Settings → Playback. */
    val lyricsSourceOrder: String = "",
    /** vc210: online-lyrics sources the user turned off in Settings →
     * Playback (source labels). Empty = every source enabled. */
    val lyricsDisabledSources: Set<String> = emptySet(),
    /** vc213: the PDF viewer's rendering engine (see [PdfEngine]);
     * BUILTIN (the framework PdfRenderer) stays the default. */
    val pdfEngine: PdfEngine = PdfEngine.BUILTIN,
    /** vc215: the languages whose lyrics get a Latin-script reading
     * under each line in the player's lyrics view (Limusic's
     * romanization option) — language codes "zh" (Chinese), "ja"
     * (Japanese), "ko" (Korean). Empty = romanization off. A display
     * transform only: stored lyrics are never rewritten. */
    val lyricsRomanizationLanguages: Set<String> = emptySet(),
    val streamBeforeDownload: Boolean = true,
    val preferredAudioLanguage: String = "",
    val preferredSubtitleLanguage: String = "",

    val backupNotifications: Boolean = true,
    val failureNotifications: Boolean = true,

    val transferConcurrency: Int = 2,
    val transferRetryCount: Int = 3,
    val transfersSortOrder: String = "PRIORITY",
    /** vc240 item 12: Pause-all hold survives process death. */
    val transfersPauseHeld: Boolean = false,
    val allowMeteredTransfers: Boolean = true,
    val debugLogging: Boolean = false,

    val updateCheckEnabled: Boolean = true,
    val lastUpdateCheckAt: Long = 0L,
    val notifiedUpdateVersion: String = "",
    val skippedUpdateVersion: String = "",

    val proxyEnabled: Boolean = false,
    val activeProxyId: String = "",

    /**
     * vc283 fast-upload proof (Android only, default OFF): a second
     * login with its own auth key uploads over parallel media lanes
     * beside TDLib. Turning this on is the one-tap enable; the
     * session is bound to the signed-in account and dies on account
     * switch, logout, proxy use, or revocation. TDLib stays fallback.
     */
    val fastUploadEnabled: Boolean = false,
    /** vc283 proof lanes: one of 1, 2, 4, 8 (test setting). */
    val fastUploadLanes: Int = 4
)
