package com.drdisagree.teledrive.domain.model

/**
 * vc189 Note 32: the player control icons' colour as an explicit user
 * choice in Settings → Playback, independent of the player theme and of
 * the pill on/off choice. An explicit BLACK/WHITE wins for glyph colour
 * over whatever the theme would use; THEME_DEFAULT preserves the
 * pre-Note-32 behaviour (the theme token's content colour).
 */
enum class PlayerIconColor {
    THEME_DEFAULT,
    BLACK,
    WHITE
}
