package com.drdisagree.teledrive.domain.model

/**
 * Colour variant of the media players (design-system spec §3.6/§7).
 * DARK is the default because it preserves the players' current
 * over-video look for existing users until they choose otherwise.
 */
enum class PlayerTheme {
    DARK,
    LIGHT,

    /** vc235 item 8: follows the app theme (light app -> light player). */
    AUTO,

    /** vc189 Note 4: glass/translucent chrome over the video — the video shows through. */
    TRANSPARENT
}
