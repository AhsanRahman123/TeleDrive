package com.drdisagree.teledrive.presentation.components

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.drdisagree.teledrive.presentation.theme.space

/**
 * vc280 Note 74 (upstream 1.6.0 loading skeletons): a list that is
 * still opening shows the shape of what is coming — rounded rows
 * or tiles breathing gently — never a blank screen and never a
 * bare spinner over empty space. Light by construction: one alpha
 * pulse shared by every placeholder, no per-row animation, still
 * under reduced motion. Placeholders take no taps.
 */
@Composable
private fun skeletonAlpha(reducedMotion: Boolean): Float {
    if (reducedMotion) return 0.55f
    val transition = rememberInfiniteTransition(label = "skeleton")
    val alpha by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 0.75f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 900),
            repeatMode = RepeatMode.Reverse
        ),
        label = "skeleton-alpha"
    )
    return alpha
}

@Composable
private fun SkeletonBlock(
    modifier: Modifier = Modifier,
    color: Color,
    shape: RoundedCornerShape = RoundedCornerShape(8.dp)
) {
    Box(modifier.clip(shape).background(color))
}

/** File-list skeleton: thumbnail square + two text lines per row. */
@Composable
fun FileListSkeleton(
    modifier: Modifier = Modifier,
    rows: Int = 8,
    reducedMotion: Boolean = LocalReducedMotion.current
) {
    val alpha = skeletonAlpha(reducedMotion)
    val color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = alpha)
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(horizontal = space.md, vertical = space.sm)
            .semantics {
                liveRegion = LiveRegionMode.Polite
                contentDescription = "Loading"
            }
            .testTag("file-list-skeleton"),
        verticalArrangement = Arrangement.spacedBy(space.sm)
    ) {
        repeat(rows) { index ->
            Row(
                modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SkeletonBlock(
                    modifier = Modifier.size(48.dp),
                    color = color,
                    shape = RoundedCornerShape(12.dp)
                )
                Spacer(Modifier.width(space.md))
                Column(modifier = Modifier.weight(1f)) {
                    SkeletonBlock(
                        modifier = Modifier
                            .fillMaxWidth(if (index % 3 == 0) 0.62f else 0.82f)
                            .height(16.dp),
                        color = color
                    )
                    Spacer(Modifier.height(8.dp))
                    SkeletonBlock(
                        modifier = Modifier.fillMaxWidth(0.38f).height(12.dp),
                        color = color
                    )
                }
            }
        }
    }
}

/** Media-grid skeleton for Gallery's first load. */
@Composable
fun MediaGridSkeleton(
    modifier: Modifier = Modifier,
    columns: Int = 3,
    rows: Int = 5,
    reducedMotion: Boolean = LocalReducedMotion.current
) {
    val alpha = skeletonAlpha(reducedMotion)
    val color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = alpha)
    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(space.sm)
            .semantics {
                liveRegion = LiveRegionMode.Polite
                contentDescription = "Loading"
            }
            .testTag("media-grid-skeleton"),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        repeat(rows) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                repeat(columns) {
                    SkeletonBlock(
                        modifier = Modifier.weight(1f).aspectRatio(1f),
                        color = color,
                        shape = RoundedCornerShape(10.dp)
                    )
                }
            }
        }
    }
}
