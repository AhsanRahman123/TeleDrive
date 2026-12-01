package com.drdisagree.teledrive.presentation.preview

import com.drdisagree.teledrive.core.media.LyricsContent

/**
 * Note 37: state of the embedded-lyrics read for the audio now playing.
 * [None] means the file was read and carries no lyrics; [Unavailable] means
 * no plaintext byte source exists (e.g. an encrypted remote copy) — the two
 * are never conflated in the UI.
 */
sealed interface LyricsState {
    data object Idle : LyricsState
    data object Loading : LyricsState
    data class Found(val content: LyricsContent) : LyricsState
    data object None : LyricsState
    data object Unavailable : LyricsState
}
