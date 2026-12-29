package com.drdisagree.teledrive.presentation.preview

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.text
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.sp
import com.drdisagree.teledrive.core.media.LyricLine

/** vc278 Note 52: lyrics weight choice -> Compose weight. */
internal fun lyricsComposeFontWeight(choice: String): FontWeight =
    FontWeight(lyricsFontWeightValue(sanitizeLyricsFontWeight(choice)))

/** vc278 Note 52: lyrics font choice -> platform generic family. */
internal fun lyricsComposeFontFamily(choice: String): FontFamily =
    when (sanitizeLyricsFontFamily(choice)) {
        "Serif" -> FontFamily.Serif
        "Mono" -> FontFamily.Monospace
        "Cursive" -> FontFamily.Cursive
        else -> FontFamily.SansSerif
    }

/**
 * The Metrolist active-line animation, shared by EVERY player style
 * since vc278 (Note 52 decision): one glyph mask — the text is
 * measured once (cached per text/width/scale/weight/font), drawn
 * dim, then redrawn bright through a clip that advances across the
 * glyphs in reading order — partial-word fill with no per-frame
 * shaping. [textAlign] keeps each style's own look (Metrolist/YTM-RS
 * centred, stock/Classic/M3/Immersive/Arc start-aligned).
 */
@Composable
internal fun MetrolistGlyphMaskLine(
    line: LyricLine,
    nextLineStartMs: Long?,
    positionMs: Long,
    textScale: Float,
    brightColor: Color,
    dimColor: Color,
    fontWeight: FontWeight = FontWeight.SemiBold,
    fontFamily: FontFamily = FontFamily.SansSerif,
    textAlign: TextAlign = TextAlign.Center
) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val widthPx = with(density) { maxWidth.roundToPx() }
        val style = TextStyle(
            fontSize = lyricsFontSizeSp(textScale).sp,
            lineHeight = lyricsLineHeightSp(textScale).sp,
            fontWeight = fontWeight,
            fontFamily = fontFamily,
            textAlign = textAlign
        )
        val layout = remember(
            line.text, widthPx, textScale, fontWeight, fontFamily, textAlign
        ) {
            measurer.measure(
                text = line.text,
                style = style,
                constraints = Constraints(maxWidth = widthPx)
            )
        }
        val fraction = metrolistLineSweepFraction(
            line, nextLineStartMs, positionMs
        )
        val heightDp = with(density) { layout.size.height.toDp() }
        Canvas(
            modifier = Modifier.fillMaxWidth().height(heightDp)
                // vc278 integrator: real text semantics, not only a
                // description — the active line must be findable
                // as text (accessibility + tests), like every
                // inactive line's Text.
                .semantics {
                    contentDescription = line.text
                    text = AnnotatedString(line.text)
                }
        ) {
            drawText(layout, color = dimColor)
            if (fraction > 0f) {
                var totalWidth = 0f
                for (i in 0 until layout.lineCount) {
                    totalWidth += layout.getLineRight(i) -
                        layout.getLineLeft(i)
                }
                var litRemaining = fraction * totalWidth
                for (i in 0 until layout.lineCount) {
                    if (litRemaining <= 0f) break
                    val left = layout.getLineLeft(i)
                    val lineWidth = layout.getLineRight(i) - left
                    val lit = minOf(litRemaining, lineWidth)
                    clipRect(
                        left = left,
                        top = layout.getLineTop(i),
                        right = left + lit,
                        bottom = layout.getLineBottom(i)
                    ) {
                        drawText(layout, color = brightColor)
                    }
                    litRemaining -= lineWidth
                }
            }
        }
    }
}
