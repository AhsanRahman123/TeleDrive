package com.drdisagree.teledrive.presentation.preview

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.drdisagree.teledrive.domain.model.PlayerIconColor
import com.drdisagree.teledrive.domain.model.PlayerTheme

/**
 * vc189 Note 32 precedence: an explicit icon-colour choice (BLACK/WHITE)
 * wins for the player controls' glyph colour over the theme's content
 * colour; THEME_DEFAULT returns null here, meaning "use the theme's".
 */
fun PlayerIconColor.glyphColorOrNull(): Color? = when (this) {
    PlayerIconColor.THEME_DEFAULT -> null
    PlayerIconColor.BLACK -> Color.Black
    PlayerIconColor.WHITE -> Color.White
}

/** Which player token variant to resolve (design-system spec §3.6). */
enum class PlayerTokenVariant {
    DARK,
    LIGHT,

    /** Dark glass (vc189 Note 4): translucent dark chrome, white content. */
    TRANSPARENT,

    /** Light glass (vc189 note4 matrix): the dark glass's mirror — same alphas, light surfaces, dark content. */
    TRANSPARENT_LIGHT
}

/**
 * The single preference → variant resolution (design-system spec §7).
 * Pure and total: every [PlayerTheme] maps to exactly one variant, and
 * DARK maps to the variant carrying today's player look. Slice 10's
 * player screens consume tokens only through this mapping (directly, or
 * via [PlayerTokens.forTheme] / [playerTokens]).
 */
fun PlayerTheme.toPlayerTokenVariant(): PlayerTokenVariant = when (this) {
    PlayerTheme.DARK -> PlayerTokenVariant.DARK
    PlayerTheme.LIGHT -> PlayerTokenVariant.LIGHT
    PlayerTheme.TRANSPARENT -> PlayerTokenVariant.TRANSPARENT
}

/**
 * The media player's colour tokens (design-system spec §3.6).
 *
 * Consumed since Slice 10: PlayerControls/MediaPlayer resolve tokens via
 * [playerTokens] from the persisted PlayerTheme preference and the old
 * private colour helpers delegate to these values (spec R1 branch kept).
 *
 * Representation choice: the scrims are single alpha-bearing [Color]s, the
 * same form PlayerControls.kt uses today (`Color.Black.copy(alpha =
 * TOP_SCRIM_ALPHA)` as the first stop of a vertical gradient fading to
 * transparent), rather than a gradient/Brush type — a consumer builds the
 * gradient from the token exactly as the current code does. Likewise
 * [surface] already carries the transport-surface alpha in the DARK variant
 * (today's `SURFACE_ALPHA` applied at the call sites).
 *
 * Variants are resolved against a [ColorScheme] parameter (see
 * [PlayerTokens.forVariant]) because several roles are scheme colours at
 * runtime (`primary`, `surface`, `onSurface`, …); [playerTokens] is the
 * composable convenience form of the same resolution.
 */
data class PlayerTokens(
    /** Top gradient scrim colour, including its alpha. */
    val scrimTop: Color,
    /** Bottom gradient scrim colour, including its alpha. */
    val scrimBottom: Color,
    /** Transport cluster / button surface, including its alpha where the variant has one. */
    val surface: Color,
    /** Icons and time text on the player chrome. */
    val content: Color,
    /** Artist, duration and inactive icons, including its alpha where the variant has one. */
    val secondary: Color,
    /** Slider thumb, active toggles and selected rows in sheets. */
    val accent: Color,
    /** Audio page background behind the artwork (fallback when there is no artwork tint). */
    val stageBackground: Color,
    /** Bottom-sheet container: the theme ModalBottomSheet default in both variants. */
    val sheetContainer: Color
) {
    companion object {
        // The current PlayerControls.kt constants, formalised for the DARK variant.
        private const val TOP_SCRIM_ALPHA = 0.5f
        private const val BOTTOM_SCRIM_ALPHA = 0.55f
        private const val SURFACE_ALPHA = 0.35f
        private const val SECONDARY_ALPHA = 0.7f

        // Light-wash scrim alphas for the LIGHT variant (spec §3.6).
        private const val LIGHT_TOP_SCRIM_ALPHA = 0.85f
        private const val LIGHT_BOTTOM_SCRIM_ALPHA = 0.9f

        fun forVariant(variant: PlayerTokenVariant, colorScheme: ColorScheme): PlayerTokens =
            when (variant) {
                PlayerTokenVariant.DARK -> dark(colorScheme)
                PlayerTokenVariant.LIGHT -> light(colorScheme)
                PlayerTokenVariant.TRANSPARENT -> transparent(colorScheme)
                PlayerTokenVariant.TRANSPARENT_LIGHT -> transparentLight(colorScheme)
            }

        /**
         * vc189 note4 matrix resolution: mode (theme) x pill. Pill ON =
         * the mode's glass (transparent) form; pill OFF = the mode's plain
         * tokens, byte-identical to before. A stored TRANSPARENT (the
         * pre-matrix single glass value) resolves as the dark glass —
         * SettingsRepositoryImpl also migrates it to DARK + pill ON.
         */
        fun forModeAndPill(
            theme: PlayerTheme,
            pillEnabled: Boolean,
            colorScheme: ColorScheme
        ): PlayerTokens = when (theme) {
            PlayerTheme.DARK -> if (pillEnabled) transparent(colorScheme) else dark(colorScheme)
            PlayerTheme.LIGHT -> if (pillEnabled) transparentLight(colorScheme) else light(colorScheme)
            PlayerTheme.TRANSPARENT -> transparent(colorScheme)
        }

        /** Resolve tokens straight from the persisted [PlayerTheme] preference. */
        fun forTheme(theme: PlayerTheme, colorScheme: ColorScheme): PlayerTokens =
            forVariant(theme.toPlayerTokenVariant(), colorScheme)

        /** DARK variant: today's over-video values, formalised (spec §3.6). */
        fun dark(colorScheme: ColorScheme): PlayerTokens = PlayerTokens(
            scrimTop = Color.Black.copy(alpha = TOP_SCRIM_ALPHA),
            scrimBottom = Color.Black.copy(alpha = BOTTOM_SCRIM_ALPHA),
            surface = Color.Black.copy(alpha = SURFACE_ALPHA),
            content = Color.White,
            secondary = Color.White.copy(alpha = SECONDARY_ALPHA),
            accent = colorScheme.primary,
            stageBackground = colorScheme.surfaceContainerLow,
            sheetContainer = colorScheme.surfaceContainerLow
        )

        // vc189 Note 4: TRANSPARENT alphas — deliberately below DARK's so the
        // video reads through the chrome (glass), while content stays white.
        private const val TRANSPARENT_TOP_SCRIM_ALPHA = 0.18f
        private const val TRANSPARENT_BOTTOM_SCRIM_ALPHA = 0.22f
        private const val TRANSPARENT_SURFACE_ALPHA = 0.14f
        private const val TRANSPARENT_SECONDARY_ALPHA = 0.75f
        private const val TRANSPARENT_STAGE_ALPHA = 0.55f

        /**
         * TRANSPARENT variant (vc189 Note 4): translucent scrims/surface over
         * the video. DARK and LIGHT values above are protected and unchanged.
         */
        fun transparent(colorScheme: ColorScheme): PlayerTokens = PlayerTokens(
            scrimTop = Color.Black.copy(alpha = TRANSPARENT_TOP_SCRIM_ALPHA),
            scrimBottom = Color.Black.copy(alpha = TRANSPARENT_BOTTOM_SCRIM_ALPHA),
            surface = Color.Black.copy(alpha = TRANSPARENT_SURFACE_ALPHA),
            content = Color.White,
            secondary = Color.White.copy(alpha = TRANSPARENT_SECONDARY_ALPHA),
            accent = colorScheme.primary,
            stageBackground = colorScheme.surfaceContainerLow.copy(alpha = TRANSPARENT_STAGE_ALPHA),
            sheetContainer = colorScheme.surfaceContainerLow
        )

        /**
         * TRANSPARENT_LIGHT variant (vc189 note4 matrix): the dark glass's
         * full mirror — the SAME alpha structure (0.18 / 0.22 / 0.14 / 0.75 /
         * 0.55) on light surfaces, with dark content. Same components, same
         * layout, same behaviour; only the glass colour family differs.
         */
        fun transparentLight(colorScheme: ColorScheme): PlayerTokens = PlayerTokens(
            scrimTop = Color.White.copy(alpha = TRANSPARENT_TOP_SCRIM_ALPHA),
            scrimBottom = Color.White.copy(alpha = TRANSPARENT_BOTTOM_SCRIM_ALPHA),
            surface = Color.White.copy(alpha = TRANSPARENT_SURFACE_ALPHA),
            content = Color.Black,
            secondary = Color.Black.copy(alpha = TRANSPARENT_SECONDARY_ALPHA),
            accent = colorScheme.primary,
            stageBackground = colorScheme.surfaceContainerLow.copy(alpha = TRANSPARENT_STAGE_ALPHA),
            sheetContainer = colorScheme.surfaceContainerLow
        )

        /** LIGHT variant: light surface wash with dark content (spec §3.6). */
        fun light(colorScheme: ColorScheme): PlayerTokens = PlayerTokens(
            scrimTop = colorScheme.surface.copy(alpha = LIGHT_TOP_SCRIM_ALPHA),
            scrimBottom = colorScheme.surface.copy(alpha = LIGHT_BOTTOM_SCRIM_ALPHA),
            surface = colorScheme.surfaceContainerHigh,
            content = colorScheme.onSurface,
            secondary = colorScheme.onSurfaceVariant,
            accent = colorScheme.primary,
            stageBackground = colorScheme.surfaceContainerLow,
            sheetContainer = colorScheme.surfaceContainerLow
        )
    }
}

/** Composable form of [PlayerTokens.forVariant] against the current theme. */
@Composable
fun playerTokens(variant: PlayerTokenVariant): PlayerTokens =
    PlayerTokens.forVariant(variant, MaterialTheme.colorScheme)

/** Composable form of [PlayerTokens.forTheme] against the current theme. */
@Composable
fun playerTokens(theme: PlayerTheme): PlayerTokens =
    PlayerTokens.forTheme(theme, MaterialTheme.colorScheme)

/** Composable form of the vc189 note4 matrix resolution (mode x pill). */
@Composable
fun playerTokens(theme: PlayerTheme, pillEnabled: Boolean): PlayerTokens =
    PlayerTokens.forModeAndPill(theme, pillEnabled, MaterialTheme.colorScheme)
