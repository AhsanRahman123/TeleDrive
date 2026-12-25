package com.drdisagree.teledrive.presentation.preview

/**
 * vc216: the selectable audio-player UIs (Settings → Playback → Player
 * style, Limusic's own picker pattern). The stock Pranto Drive player is
 * the empty string — an unset preference is the stock player, which stays
 * the default and byte-untouched; the values below name ADDITIVE alternate
 * screens (AltAudioPlayer) rendered instead of it for audio pages only.
 */
object PlayerStyle {
    const val STOCK = ""
    const val CLASSIC = "CLASSIC"
    const val M3_EXPRESSIVE = "M3_EXPRESSIVE"
    const val IMMERSIVE = "IMMERSIVE"
    /** vc235: the Arc audio-player UI (Settings → Playback → Audio player theme). */
    const val ARC = "ARC"

    /** vc265: the YTM-RS audio-player UI, named exactly "YTM-RS" in
     * Settings (see YtmRsPlayerLogic). Audio only, never a video style. */
    const val YTM_RS = "YTM_RS"

    /** vc265: the Metrolist audio-player UI, beside the Limusic styles. */
    const val METROLIST = "METROLIST"

    fun isAlternate(style: String): Boolean =
        style == CLASSIC || style == M3_EXPRESSIVE || style == IMMERSIVE ||
            style == ARC || style == YTM_RS || style == METROLIST

    // vc235: the selectable video-player UIs (Settings → Playback → Video
    // player theme), persisted separately as videoPlayerStyle. The stock
    // Pranto Drive player is the empty string — an unset preference is the
    // stock player, which stays the default and byte-untouched.
    const val VIDEO_STOCK = ""
    const val VIDEO_ARC = "ARC"

    fun isArcVideo(style: String): Boolean = style == VIDEO_ARC
}
