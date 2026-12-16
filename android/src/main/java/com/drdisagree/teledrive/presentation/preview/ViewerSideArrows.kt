package com.drdisagree.teledrive.presentation.preview

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalMinimumInteractiveComponentSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.drdisagree.teledrive.presentation.theme.space
import com.drdisagree.teledrive.resources.Res
import com.drdisagree.teledrive.resources.preview_next
import com.drdisagree.teledrive.resources.preview_previous
import org.jetbrains.compose.resources.stringResource

/**
 * vc208 NAV — the Previous/Next FILE arrows inside the viewer itself, one
 * at each screen edge, vertically centred (Pranto, 2026-12-05: the header
 * < > pair is "very hard to reach and control"). Left steps to the
 * previous file, right to the next — the same direction as the pager's
 * swipe-left/swipe-right file navigation, and the call sites wire them to
 * the exact step action the header buttons use (viewerStepTarget, linear,
 * no wrap), never to the media player's own skip-track buttons.
 *
 * Gesture safety is structural, not negotiated:
 *  - The arrows exist only while [visible] (see sideArrowsVisible): when
 *    the surface's controls are hidden the arrows are NOT composed, so
 *    they hold no touch target at all and cannot steal a pinch, a pan or
 *    a tap meant for the content (e.g. a PDF page's gestures).
 *  - Each arrow is a plain IconButton — standard clickable tap handling,
 *    no gesture detectors — so it only ever consumes a tap that lands on
 *    its own 40dp circle at the screen edge.
 *  - End behaviour mirrors the header buttons exactly: with no file on a
 *    side, that side's arrow stays composed but disabled (the header pair
 *    does the same), and when neither side has a file (a single-file
 *    sequence) nothing is composed at all, like the header pair being
 *    omitted for one file.
 *
 * Hitbox (vc209 ITEM 3): the tap target is exactly the visible 40dp
 * circle — harm reduction inside Pranto's spec (edge-centred, ~40dp,
 * tap-to-show/hide with the chrome), not a redesign. In the HTML viewer
 * the arrows float over real page links, so every tappable pixel beyond
 * the drawn circle is a link tap stolen (vc208 field test §4.2: the <
 * arrow covered the "G" of a "Google Play ↗" link). Audited sources of
 * beyond-circle target, and their removal:
 *  - The button's layout bounds are a 40dp SQUARE; the corners outside
 *    the circle were tappable even though nothing is drawn there. The
 *    button is now clipped to CircleShape ahead of its clickable, so a
 *    tap in a corner falls through to the content beneath.
 *  - Material 3's IconButton asks for a 48dp minimum interactive
 *    component size; the old chain was held at 40dp only because the
 *    Surface's tight size(40.dp) coerced it back down. The minimum is
 *    now switched off explicitly (LocalMinimumInteractiveComponentSize
 *    = Dp.Unspecified), so 40dp is exact by construction.
 *  - Nothing else reaches for touches: the outer fillMaxSize Box carries
 *    no pointer input (it only positions the two buttons), and the
 *    space.sm padding sits OUTSIDE each button's bounds — it positions
 *    the circle 8dp off the edge and holds no target of its own.
 *
 * The caller supplies [modifier] for placement inside its stage Box; the
 * arrows fill that stage so the two circles can anchor to its left/right
 * edges at vertical centre, clear of the top bar and of any bottom player
 * controls.
 */
@Composable
fun ViewerSideArrows(
    visible: Boolean,
    hasPrevious: Boolean,
    hasNext: Boolean,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier,
    // vc242: landscape filmstrip lift; 0 keeps vc241 geometry exact.
    verticalOffset: Dp = 0.dp
) {
    if (!sideArrowsVisible(visible)) return
    if (!hasPrevious && !hasNext) return
    Box(modifier = modifier.fillMaxSize()) {
        ViewerSideArrowButton(
            icon = Icons.AutoMirrored.Filled.KeyboardArrowLeft,
            contentDescription = stringResource(Res.string.preview_previous),
            onClick = onPrevious,
            enabled = hasPrevious,
            modifier = Modifier
                .align(Alignment.CenterStart)
                .offset(y = -verticalOffset)
                .padding(start = space.sm)
        )
        ViewerSideArrowButton(
            icon = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = stringResource(Res.string.preview_next),
            onClick = onNext,
            enabled = hasNext,
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .offset(y = -verticalOffset)
                .padding(end = space.sm)
        )
    }
}

/**
 * One side arrow: a ~40dp circle in the theme surface colour at the same
 * translucency as the in-zip header chrome (surface at 0.92 alpha), so it
 * reads as part of the viewer's existing chrome over any content. A
 * disabled arrow dims through IconButton's own disabled content colour,
 * exactly like the header IconButtons at the sequence ends.
 */
@Composable
private fun ViewerSideArrowButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    enabled: Boolean,
    modifier: Modifier = Modifier
) {
    // vc209 ITEM 3: exact-40dp hitbox (see the file KDoc). M3's 48dp
    // minimum interactive size is opted out for this button only, and
    // the button is clipped to its circle before its clickable so the
    // square bounds' corners take no taps.
    CompositionLocalProvider(LocalMinimumInteractiveComponentSize provides Dp.Unspecified) {
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
            contentColor = MaterialTheme.colorScheme.onSurface,
            tonalElevation = 4.dp,
            modifier = modifier.size(40.dp)
        ) {
            IconButton(
                onClick = onClick,
                enabled = enabled,
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
            ) {
                Icon(icon, contentDescription = contentDescription)
            }
        }
    }
}
