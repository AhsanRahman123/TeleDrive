package com.drdisagree.teledrive.presentation.gallery

/**
 * vc265 audio-folder presentation decisions. Audio-only: Albums is
 * locked ground (photos/videos only, no redesign), so nothing here is
 * consulted by Albums surfaces and the Albums badge/label is unchanged.
 */

/** Subfolders inside an audio folder: Albums-style 2-column grid. */
const val AUDIO_SUBFOLDER_COLUMNS = 2

fun <T> audioSubfolderGridRows(children: List<T>): List<List<T>> =
    children.chunked(AUDIO_SUBFOLDER_COLUMNS)

/** Audio folder cards carry no "N Album" badge. */
fun audioFolderCardKindLabel(): String? = null

/**
 * Play all / Shuffle are enabled whenever the folder truly has songs,
 * direct or in subfolders — never disabled over real contents.
 */
fun audioFolderPlayEnabled(directSongs: Int, subtreeSongs: Int): Boolean =
    directSongs > 0 || subtreeSongs > 0

/**
 * The empty state shows only for a loaded, truly empty folder: no
 * direct songs, no subfolders, nothing in the subtree. Loading and
 * populated folders never read "No media" (the ".adult" false-empty).
 */
fun audioFolderShowsEmpty(
    loaded: Boolean,
    directSongs: Int,
    subfolderCount: Int,
    subtreeSongs: Int
): Boolean =
    loaded && directSongs == 0 && subfolderCount == 0 && subtreeSongs == 0

// Separation (Albums photos/videos only, Audio songs only) is
// enforced by the GalleryViewModel query categories and pinned by
// GalleryRouteSeparationTest / QueueScopeTruthTest on the real
// sequence builders — not by test-only row predicates (H8).
