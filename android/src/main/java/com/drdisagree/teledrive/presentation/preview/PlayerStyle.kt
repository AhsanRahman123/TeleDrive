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

    fun isAlternate(style: String): Boolean =
        style == CLASSIC || style == M3_EXPRESSIVE || style == IMMERSIVE
}
