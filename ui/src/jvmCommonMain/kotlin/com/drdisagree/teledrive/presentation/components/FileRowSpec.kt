package com.drdisagree.teledrive.presentation.components

/**
 * vc189 Note 40: the density specs for the two Files list-variant rows.
 *
 * The Files view modes must use space DIFFERENTLY: List is the compact
 * middle ground (smaller thumbnails, tighter rows, more files per screen),
 * Details is the spacious one, Grid is its own tile layout. The two specs
 * collapsed once already — commit 2e362dfd ("Use larger desktop thumbnails
 * in the Files list view") pointed the Files LIST mode at FileListItem's
 * `prominent` variant, and the later enlargements (d7601650, 3a21d719,
 * vc184 P7 15ce25bf) raised both variants to the same 80 dp thumbnail, so
 * List and Details rendered at the same height. These constants are the
 * single source both row composables read, and FileRowSpecTest pins them
 * apart so the collapse cannot silently recur.
 *
 * [List] was the recovered compact spec (56 dp thumbnail / 8 dp
 * vertical padding). vc280 Note 86: Pranto put the original TeleDrive
 * beside ours and ours read compact and cluttered, so the comfortable
 * List spec is now original-class or roomier — 64 dp thumbnail /
 * 16 dp side padding / 12 dp vertical padding / 16 dp spacer. The
 * Compact density setting keeps its own tighter values in the row
 * composables and is not this spec. Gallery, Search, Recent and
 * Collection rows render with this same spec.
 *
 * [Details] stays the roomiest variant (80 dp thumbnail) with the
 * same breathing padding; the variants differ by thumbnail and title
 * size, never by squeezing List's air back out.
 */
data class FileRowSpec(
    val thumbnailDp: Int,
    val horizontalPaddingDp: Int,
    val verticalPaddingDp: Int,
    val thumbnailSpacerDp: Int
) {
    /** Total row height before list spacing: thumbnail + top/bottom padding. */
    val rowHeightDp: Int get() = thumbnailDp + 2 * verticalPaddingDp
}

object FileRowSpecs {
    val List = FileRowSpec(
        thumbnailDp = 64,
        horizontalPaddingDp = 16,
        verticalPaddingDp = 12,
        thumbnailSpacerDp = 16
    )

    val Details = FileRowSpec(
        thumbnailDp = 80,
        horizontalPaddingDp = 16,
        verticalPaddingDp = 12,
        thumbnailSpacerDp = 16
    )
}
