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

/** Albums cards keep their badge exactly as before (locked ground). */
fun albumCardKindLabel(): String = "Album"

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

/**
 * Separation contract the UI renders by: Albums folder rows are
 * photos/videos only (no audio in a mixed folder); Audio folder rows
 * are songs only (no photos/videos). The query/restore cause belongs
 * to the logic slice; this pins what presentation may show.
 */
fun albumFolderRowVisible(isPhotoOrVideo: Boolean, isAudio: Boolean): Boolean =
    isPhotoOrVideo && !isAudio

fun audioFolderRowVisible(isPhotoOrVideo: Boolean, isAudio: Boolean): Boolean =
    isAudio && !isPhotoOrVideo
