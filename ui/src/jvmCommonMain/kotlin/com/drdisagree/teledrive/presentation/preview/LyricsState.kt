package com.drdisagree.teledrive.presentation.preview

import com.drdisagree.teledrive.core.media.LyricsContent

/** Where a [LyricsState.Found] payload came from — online lyrics are labelled, never passed off as embedded. */
enum class LyricsOrigin {
    /** From the file itself (embedded tags), a sidecar `.lrc`, or an in-zip companion `.lrc`. */
    EMBEDDED,

    /** Fetched online (vc191 S8) after the file itself yielded no lyrics. */
    ONLINE
}

/**
 * Note 37: state of the lyrics read for the audio now playing.
 * [None] means the file was read, carries no lyrics, and (vc191 S8) the
 * online lookup also found none / could not run; [Unavailable] means
 * no plaintext byte source exists (e.g. an encrypted remote copy) — the two
 * are never conflated in the UI.
 */
sealed interface LyricsState {
    data object Idle : LyricsState
    data object Loading : LyricsState

    /**
     * [sourceLabel] is the honest UI marker for online lyrics, e.g.
     * "Lyrics from LRCLIB"; it is null for embedded lyrics, which need
     * no marker. [origin] defaults to [LyricsOrigin.EMBEDDED] so every
     * pre-S8 construction keeps its exact meaning.
     */
    data class Found(
        val content: LyricsContent,
        val origin: LyricsOrigin = LyricsOrigin.EMBEDDED,
        val sourceLabel: String? = null
    ) : LyricsState

    data object None : LyricsState
    data object Unavailable : LyricsState
}

/**
 * vc200 Item 9: the audio player's stage is the lyrics' home — the
 * content the stage renders inline, or null when the stage must show
 * artwork/title only (and reserve NO space for lyrics, so a track with
 * no lyrics leaves no empty void). Pure decision, unit-tested.
 */
fun stageLyricsContent(state: LyricsState?): LyricsContent? =
    (state as? LyricsState.Found)?.content

/** Whether the stage's inline lyrics region exists at all for [state]. */
fun stageShowsLyrics(state: LyricsState?): Boolean = stageLyricsContent(state) != null
