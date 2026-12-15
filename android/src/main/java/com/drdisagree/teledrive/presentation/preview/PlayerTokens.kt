package com.drdisagree.teledrive.presentation.preview

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import com.drdisagree.teledrive.domain.model.PlayerBackingStrength
import com.drdisagree.teledrive.domain.model.PlayerCustomColorsCodec
import com.drdisagree.teledrive.domain.model.PlayerIconColor
import com.drdisagree.teledrive.domain.model.PlayerTheme
import com.drdisagree.teledrive.domain.model.compositeArgbOver
import com.drdisagree.teledrive.domain.model.ensureReadableArgb
import com.drdisagree.teledrive.domain.model.glyphReadsOnAnyScene
import com.drdisagree.teledrive.domain.model.readableGlyphArgb

/**
 * vc189 Note 32 precedence, vc235 item 4 guard: an explicit icon-colour
 * choice (BLACK/WHITE) is the user's glyph colour, but it is only applied
 * where it reads on the control's own backing — see
 * [guardedGlyphColor]. THEME_DEFAULT returns null ("use the theme's").
 */
fun PlayerIconColor.glyphColorOrNull(): Color? = when (this) {
    PlayerIconColor.THEME_DEFAULT -> null
    PlayerIconColor.BLACK -> Color.Black
    PlayerIconColor.WHITE -> Color.White
}

/**
 * Item 4 contrast guard: [requested] (explicit icon colour or custom
 * colour) is kept only while it reads on [surface] over BOTH a pure white
 * and a pure black scene; otherwise [fallback] (the token content colour,
 * which is guaranteed by construction) is used. No combination of theme,
 * pill, icon colour and preview background can produce black-on-black or
 * white-on-white again.
 */
fun guardedGlyphColor(requested: Color?, surface: Color, fallback: Color): Color {
    if (requested == null) return fallback
    val surfaceArgb = surface.toArgb().toLong() and 0xFFFFFFFFL
    val requestedArgb = requested.toArgb().toLong() and 0xFFFFFFFFL
    return if (glyphReadsOnAnyScene(requestedArgb, surfaceArgb)) requested else fallback
}

/** Which player token variant to resolve (design-system spec §3.6). */
enum class PlayerTokenVariant {
    DARK,
    LIGHT,

    /** Dark glass: translucent dark chrome, white content. */
    TRANSPARENT,

    /** Light glass: the dark glass's mirror — same alphas, light surfaces, dark content. */
    TRANSPARENT_LIGHT
}

/**
 * Pure theme → variant mapping. AUTO has no scheme-free answer, so it maps
 * to DARK here; [PlayerTokens.forTheme] / [PlayerTokens.forModeAndPill]
 * resolve AUTO against the actual app colour scheme.
 */
fun PlayerTheme.toPlayerTokenVariant(): PlayerTokenVariant = when (this) {
    PlayerTheme.DARK -> PlayerTokenVariant.DARK
    PlayerTheme.LIGHT -> PlayerTokenVariant.LIGHT
    PlayerTheme.TRANSPARENT -> PlayerTokenVariant.TRANSPARENT
    PlayerTheme.AUTO -> PlayerTokenVariant.DARK
}

/** Item 8: AUTO follows the app theme; TRANSPARENT is the dark glass form. */
fun resolvePlayerTheme(theme: PlayerTheme, colorScheme: ColorScheme): PlayerTheme = when (theme) {
    PlayerTheme.AUTO ->
        if (colorScheme.surface.luminance() > 0.5f) PlayerTheme.LIGHT else PlayerTheme.DARK
    PlayerTheme.TRANSPARENT -> PlayerTheme.DARK
    else -> theme
}

/**
 * The media player's colour tokens.
 *
 * vc235 items 4/8/11: every control carries its own surface-backed glass.
 * The glass alphas are chosen so the content glyph reads at WCAG 4.5:1 on
 * the surface composited over a pure white scene AND a pure black scene
 * (pinned by PlayerContrastTest), the [border] edge keeps the glass shape
 * visible on the scene extreme where the fill blends in, and the fill
 * stays translucent (never a solid block) so it reads as glass. This is
 * the static strong-backing route — no per-frame scene sampling, zero
 * playback cost (item 8 performance guardrail).
 */
data class PlayerTokens(
    val scrimTop: Color,
    val scrimBottom: Color,
    /** Transport pill / cluster surface, including its alpha. */
    val surface: Color,
    /** Stronger disc surface for individual buttons/chips. */
    val discSurface: Color,
    /** Glass edge highlight so the shape shows on white and black alike. */
    val border: Color,
    /** Icons and time text on the player chrome. */
    val content: Color,
    /** Artist, duration and inactive icons. */
    val secondary: Color,
    /** Slider thumb, active toggles and selected rows in sheets. */
    val accent: Color,
    /** Glyph colour guaranteed readable on [accent] / [activeSurface]. */
    val onAccent: Color,
    /** Active toggle chip surface (near-opaque accent, never a wash). */
    val activeSurface: Color,
    val seekTrack: Color,
    val seekThumb: Color,
    /** True for the light player form (drives per-form custom colours). */
    val lightForm: Boolean,
    /** Audio page background behind the artwork. */
    val stageBackground: Color,
    /** Bottom-sheet container. */
    val sheetContainer: Color
) {
    companion object {
        // Plain (pill OFF) dark form.
        private const val DARK_TOP_SCRIM_ALPHA = 0.55f
        private const val DARK_BOTTOM_SCRIM_ALPHA = 0.65f
        private const val DARK_SURFACE_ALPHA = 0.62f

        // Light-wash scrim alphas for the LIGHT variant.
        private const val LIGHT_TOP_SCRIM_ALPHA = 0.85f
        private const val LIGHT_BOTTOM_SCRIM_ALPHA = 0.9f

        // Glass (pill ON) alphas, mirrored dark/light. Surface 0.58 is the
        // weakest fill whose content glyph still passes 4.5:1 over both
        // scene extremes; scrims back the top/bottom bands the same way.
        private const val GLASS_TOP_SCRIM_ALPHA = 0.55f
        private const val GLASS_BOTTOM_SCRIM_ALPHA = 0.60f
        private const val GLASS_SURFACE_ALPHA = 0.58f
        private const val GLASS_STAGE_ALPHA = 0.55f

        private const val SECONDARY_ALPHA = 0.85f

        fun forVariant(variant: PlayerTokenVariant, colorScheme: ColorScheme): PlayerTokens =
            when (variant) {
                PlayerTokenVariant.DARK -> dark(colorScheme)
                PlayerTokenVariant.LIGHT -> light(colorScheme)
                PlayerTokenVariant.TRANSPARENT -> transparent(colorScheme)
                PlayerTokenVariant.TRANSPARENT_LIGHT -> transparentLight(colorScheme)
            }

        /**
         * Mode x pill resolution: pill ON = the mode's glass form, pill
         * OFF = the mode's plain tokens. AUTO resolves from the app
         * scheme; a stored TRANSPARENT resolves as the dark glass.
         * [backing] and [customColors] are the item 8 user choices; every
         * custom colour passes the readable-glyph guard before use.
         */
        fun forModeAndPill(
            theme: PlayerTheme,
            pillEnabled: Boolean,
            colorScheme: ColorScheme,
            backing: PlayerBackingStrength = PlayerBackingStrength.SOFT,
            customColors: Map<String, Long> = emptyMap()
        ): PlayerTokens {
            val resolved = resolvePlayerTheme(theme, colorScheme)
            val lightForm = resolved == PlayerTheme.LIGHT
            val glass = pillEnabled || theme == PlayerTheme.TRANSPARENT
            return build(lightForm, glass, colorScheme, backing, customColors)
        }

        /** Resolve tokens straight from the persisted [PlayerTheme] preference. */
        fun forTheme(theme: PlayerTheme, colorScheme: ColorScheme): PlayerTokens =
            if (theme == PlayerTheme.AUTO) {
                forModeAndPill(theme, pillEnabled = false, colorScheme)
            } else {
                forVariant(theme.toPlayerTokenVariant(), colorScheme)
            }

        fun dark(colorScheme: ColorScheme): PlayerTokens =
            build(lightForm = false, glass = false, colorScheme, PlayerBackingStrength.SOFT, emptyMap())

        fun light(colorScheme: ColorScheme): PlayerTokens =
            build(lightForm = true, glass = false, colorScheme, PlayerBackingStrength.SOFT, emptyMap())

        fun transparent(colorScheme: ColorScheme): PlayerTokens =
            build(lightForm = false, glass = true, colorScheme, PlayerBackingStrength.SOFT, emptyMap())

        fun transparentLight(colorScheme: ColorScheme): PlayerTokens =
            build(lightForm = true, glass = true, colorScheme, PlayerBackingStrength.SOFT, emptyMap())

        private fun build(
            lightForm: Boolean,
            glass: Boolean,
            colorScheme: ColorScheme,
            backing: PlayerBackingStrength,
            customColors: Map<String, Long>
        ): PlayerTokens {
            val strong = backing == PlayerBackingStrength.STRONG
            fun boosted(alpha: Float, strongAlpha: Float): Float =
                if (strong) strongAlpha else alpha

            val baseSurface: Color
            val scrimTop: Color
            val scrimBottom: Color
            when {
                glass && !lightForm -> {
                    baseSurface = Color.Black.copy(alpha = boosted(GLASS_SURFACE_ALPHA, 0.78f))
                    scrimTop = Color.Black.copy(alpha = boosted(GLASS_TOP_SCRIM_ALPHA, 0.68f))
                    scrimBottom = Color.Black.copy(alpha = boosted(GLASS_BOTTOM_SCRIM_ALPHA, 0.74f))
                }
                glass && lightForm -> {
                    baseSurface = Color.White.copy(alpha = boosted(GLASS_SURFACE_ALPHA, 0.78f))
                    scrimTop = Color.White.copy(alpha = boosted(GLASS_TOP_SCRIM_ALPHA, 0.68f))
                    scrimBottom = Color.White.copy(alpha = boosted(GLASS_BOTTOM_SCRIM_ALPHA, 0.74f))
                }
                !lightForm -> {
                    baseSurface = Color.Black.copy(alpha = boosted(DARK_SURFACE_ALPHA, 0.80f))
                    scrimTop = Color.Black.copy(alpha = boosted(DARK_TOP_SCRIM_ALPHA, 0.68f))
                    scrimBottom = Color.Black.copy(alpha = boosted(DARK_BOTTOM_SCRIM_ALPHA, 0.78f))
                }
                else -> {
                    baseSurface = colorScheme.surfaceContainerHigh
                    scrimTop = colorScheme.surface.copy(alpha = boosted(LIGHT_TOP_SCRIM_ALPHA, 0.92f))
                    scrimBottom = colorScheme.surface.copy(alpha = boosted(LIGHT_BOTTOM_SCRIM_ALPHA, 0.95f))
                }
            }

            fun custom(role: String): Color? =
                customColors[PlayerCustomColorsCodec.themeKey(lightForm, role)]
                    ?.let { Color(it) }

            // Custom disc/pill colour: alpha is floored at the backing
            // strength and capped below opaque, so the glass guarantee and
            // the see-through look both survive any pick.
            val surface = custom("surface")?.let { picked ->
                picked.copy(alpha = picked.alpha.coerceIn(baseSurface.alpha, 0.88f))
            } ?: baseSurface
            val discSurface = surface.copy(
                alpha = maxOf(surface.alpha + 0.12f, 0.90f).coerceAtMost(0.92f)
            )

            val surfaceArgb = surface.toArgb().toLong() and 0xFFFFFFFFL
            val defaultContent = if (lightForm) {
                if (glass) Color.Black else colorScheme.onSurface
            } else {
                Color.White
            }
            // A custom surface can flip which glyph reads (light pick in
            // the dark form): fall back to the readable black/white.
            val guardedDefault = if (glyphReadsOnAnyScene(
                    defaultContent.toArgb().toLong() and 0xFFFFFFFFL, surfaceArgb
                )
            ) {
                defaultContent
            } else {
                Color(readableGlyphArgb(compositeArgbOver(surfaceArgb, 0xFF808080L)))
            }
            val content = guardedGlyphColor(custom("icon"), surface, guardedDefault)

            val accent = custom("accent")?.copy(alpha = 1f) ?: colorScheme.primary
            val onAccent = Color(
                readableGlyphArgb(accent.toArgb().toLong() and 0xFFFFFFFFL)
            )
            val seekTrack = custom("seekTrack")?.let { picked ->
                Color(
                    ensureReadableArgb(
                        picked.toArgb().toLong() and 0xFFFFFFFFL,
                        compositeArgbOver(surfaceArgb, 0xFF808080L),
                        minRatio = 3.0
                    )
                )
            } ?: content.copy(alpha = 0.55f)
            val seekThumb = custom("seekThumb")?.let { picked ->
                Color(
                    ensureReadableArgb(
                        picked.toArgb().toLong() and 0xFFFFFFFFL,
                        compositeArgbOver(surfaceArgb, 0xFF808080L),
                        minRatio = 3.0
                    )
                )
            } ?: accent

            return PlayerTokens(
                scrimTop = scrimTop,
                scrimBottom = scrimBottom,
                surface = surface,
                discSurface = discSurface,
                border = if (content.luminance() > 0.5f) {
                    Color.White.copy(alpha = 0.55f)
                } else {
                    Color.Black.copy(alpha = 0.38f)
                },
                content = content,
                secondary = content.copy(alpha = SECONDARY_ALPHA),
                accent = accent,
                onAccent = onAccent,
                activeSurface = accent.copy(alpha = 0.92f),
                seekTrack = seekTrack,
                seekThumb = seekThumb,
                lightForm = lightForm,
                stageBackground = if (glass) {
                    colorScheme.surfaceContainerLow.copy(alpha = GLASS_STAGE_ALPHA)
                } else {
                    colorScheme.surfaceContainerLow
                },
                sheetContainer = colorScheme.surfaceContainerLow
            )
        }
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

/** Composable form of the mode x pill resolution, with item 8 choices. */
@Composable
fun playerTokens(
    theme: PlayerTheme,
    pillEnabled: Boolean,
    backing: PlayerBackingStrength = PlayerBackingStrength.SOFT,
    customColors: String = ""
): PlayerTokens = PlayerTokens.forModeAndPill(
    theme,
    pillEnabled,
    MaterialTheme.colorScheme,
    backing,
    PlayerCustomColorsCodec.parse(customColors)
)
