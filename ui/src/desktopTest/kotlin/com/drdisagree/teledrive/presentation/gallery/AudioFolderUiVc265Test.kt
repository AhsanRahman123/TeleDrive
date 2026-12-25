package com.drdisagree.teledrive.presentation.gallery

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc265 audio-folder presentation checks (red on vc263): subfolders were
 * a sideways LazyRow, audio cards carried an "N Album" badge, Play
 * all/Shuffle could read disabled over real contents, and the empty
 * state could show over a populated folder. Albums is locked ground:
 * these rules are audio-only and must not change Albums behaviour.
 */
class AudioFolderUiVc265Test {

    @Test
    fun subfoldersChunkIntoTwoColumnGridRows() {
        val rows = audioSubfolderGridRows(listOf("a", "b", "c", "d", "e"))
        assertEquals(
            listOf(listOf("a", "b"), listOf("c", "d"), listOf("e")),
            rows
        )
        assertEquals(emptyList<List<String>>(), audioSubfolderGridRows(emptyList<String>()))
        assertEquals(2, AUDIO_SUBFOLDER_COLUMNS)
    }

    @Test
    fun audioCardsCarryNoAlbumBadge() {
        assertNull(audioFolderCardKindLabel())
        // Albums cards keep AlbumCard's default "Album" badge
        // (locked ground, untouched by this round).
    }

    @Test
    fun playAndShuffleEnabledWheneverContentsExist() {
        assertTrue(audioFolderPlayEnabled(directSongs = 3, subtreeSongs = 3))
        assertTrue(audioFolderPlayEnabled(directSongs = 0, subtreeSongs = 12))
        assertFalse(audioFolderPlayEnabled(directSongs = 0, subtreeSongs = 0))
    }

    @Test
    fun emptyStateOnlyWhenTrulyEmptyAndLoaded() {
        // Populated (direct or subfolders) never reads empty.
        assertFalse(
            audioFolderShowsEmpty(
                loaded = true, directSongs = 0, subfolderCount = 2, subtreeSongs = 9
            )
        )
        assertFalse(
            audioFolderShowsEmpty(
                loaded = true, directSongs = 4, subfolderCount = 0, subtreeSongs = 4
            )
        )
        // Still loading never reads empty (the ".adult" false-empty).
        assertFalse(
            audioFolderShowsEmpty(
                loaded = false, directSongs = 0, subfolderCount = 0, subtreeSongs = 0
            )
        )
        assertTrue(
            audioFolderShowsEmpty(
                loaded = true, directSongs = 0, subfolderCount = 0, subtreeSongs = 0
            )
        )
    }

}
