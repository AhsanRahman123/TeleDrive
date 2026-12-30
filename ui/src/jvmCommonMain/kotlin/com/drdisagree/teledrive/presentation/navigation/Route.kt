package com.drdisagree.teledrive.presentation.navigation

import kotlinx.serialization.Serializable

sealed interface Route {

    @Serializable
    data object Onboarding : Route

    @Serializable
    data object Home : Route

    @Serializable
    data class Files(
        val folderId: String? = null,
        val focusFileId: String? = null
    ) : Route

    /**
     * Gallery, optionally opened on a specific tab (vc190 Note 2: the Home
     * Photos/Videos tiles open Gallery on their tab instead of always
     * landing on All). [tab] is a
     * [com.drdisagree.teledrive.presentation.gallery.GalleryTab] name, or
     * null for the plain Gallery, which opens on All — the bottom-bar /
     * rail Gallery entry keeps passing no tab, so it still lands on All.
     * Mirrors [Search.category]'s shape exactly.
     */
    @Serializable
    data class Gallery(val tab: String? = null) : Route

    @Serializable
    data class GalleryAlbum(val folderId: String?, val title: String) : Route

    /**
     * vc263: one audio folder (subfolders + its direct songs). Deliberately
     * NOT GalleryAlbum: that route's queue is image+video-guarded and its
     * tab is stuck at ALL; this route is audio-only by construction.
     * audioFolderId null = Drive root audio.
     *
     * vc265: argument names deliberately differ from GalleryAlbum's
     * (folderId/title). GalleryViewModel parses BOTH routes from the same
     * SavedStateHandle; with identical keys both parses succeeded on either
     * entry, so an album entry also looked like an audio folder (spec
     * forced AUDIO-only -> photos/videos false-empty) and an audio entry
     * also looked like an album (tab stuck ALL -> "No media / Photos and
     * videos appear here" over a song folder). Distinct keys make the
     * wrong parse fail, restoring Albums=photos/videos, Audio=songs.
     */
    @Serializable
    data class GalleryAudioFolder(val audioFolderId: String?, val audioTitle: String) : Route

    @Serializable
    /**
     * The fields besides [fileId] reproduce the grid's list, so paging sideways keeps the order the
     * user saw.
     */
    data class Preview(
        val fileId: String,
        val mediaOnly: Boolean = false,
        val folderId: String? = null,
        val filterByFolder: Boolean = false,
        val nameQuery: String? = null,
        val categories: String? = null,
        val favoritesOnly: Boolean = false,
        val availableOfflineOnly: Boolean = false,
        val backedUpOnly: Boolean = false,
        val notBackedUpOnly: Boolean = false,
        val missingThumbnailOnly: Boolean = false,
        val withThumbnailOnly: Boolean = false,
        val extension: String? = null,
        val minSizeBytes: Long? = null,
        val maxSizeBytes: Long? = null,
        val modifiedAfter: Long? = null,
        val modifiedBefore: Long? = null,
        val hiddenOnly: Boolean = false,
        val archivedOnly: Boolean = false,
        /** vc265: explicit folder opening (album/audio folder) shows its
         * real contents even under a dot/hidden folder; queue follows. */
        val showHidden: Boolean = false,
        val showArchived: Boolean = false,
        val sortField: String? = null,
        val sortDescending: Boolean = false,
        /** Note 37: start with the sequence shuffled (target first) — the
         * Gallery audio section's Shuffle-all entry point. */
        val shuffleQueue: Boolean = false,
        /** vc235 items 12/17: queue scope kind name (FileKind), enforced at switch. */
        val kind: String? = null,
        /** vc235 item 17: the queue gathers the folder subtree. */
        val folderSubtree: Boolean = false,
        /**
         * vc235 item 23: an explicit ordered queue — newline-joined file
         * ids exactly as the opening listing showed them (Recent). When
         * set, paging walks these files in this order and nothing else,
         * instead of re-deriving a query. Null for every query sequence.
         */
        val orderedFileIds: String? = null
    ) : Route

    /** In-app preview of a saved local file that has no drive file row (vc181 Transfers rows). */
    @Serializable
    data class LocalPreview(val localPath: String, val displayName: String) : Route

    @Serializable
    data object Transfers : Route

    /**
     * Search, optionally opened with a category filter already applied
     * (vc189 Note 12: a Home category tile opens Search filtered to that
     * category). [category] is a [com.drdisagree.teledrive.domain.model.FileCategory]
     * name, or null for the plain unfiltered Search.
     */
    @Serializable
    data class Search(
        val category: String? = null,
        /**
         * vc280: opened from inside a folder, search is scoped to
         * that folder's subtree. Distinct key names so no other
         * route parse on this entry can mistake it for its own
         * folder argument (the vc265 GalleryAlbum lesson).
         */
        val searchFolderId: String? = null,
        val searchFolderName: String? = null
    ) : Route

    @Serializable
    data object Trash : Route

    @Serializable
    data object Channels : Route

    /** vc250: Backup Drives section (main drives + their backup drives). */
    @Serializable
    data object BackupDrives : Route

    @Serializable
    data class NoteEditor(
        val fileId: String? = null,
        val folderId: String? = null,
        val title: String? = null,
        val sharedText: String? = null
    ) : Route

    @Serializable
    data class Collection(val type: String) : Route

    @Serializable
    data object Settings : Route

    @Serializable
    data class SettingsSection(val section: String) : Route

    @Serializable
    data class CacheManager(val initialFilter: String = "ALL") : Route

    @Serializable
    data object DownloadedFiles : Route

    /** vc235 item 22: per-channel space by file kind, from the index. */
    @Serializable
    data object StorageByKind : Route

    /** vc235 item 23: recently opened/added files across sections. */
    @Serializable
    data object Recent : Route

    @Serializable
    data object ThumbnailQueue : Route

    @Serializable
    data object Exclusions : Route

    @Serializable
    data object Proxy : Route
}
