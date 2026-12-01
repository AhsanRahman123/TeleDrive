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
 * [List] is the recovered compact spec: the values FileListItem's plain
 * (non-prominent) branch carried before 2e362dfd — 48 dp thumbnail /
 * 8 dp vertical padding / 14 dp spacer / bodyLarge title / bodySmall
 * subtitle — with the thumbnail at 56 dp, the size vc184 P7 deliberately
 * set for that same branch ("Files LIST (48->56)"). It is also the spec
 * Gallery, Search and Collection rows still render with today.
 *
 * [Details] is the current spacious FileDetailsItem rendering, unchanged.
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
        thumbnailDp = 56,
        horizontalPaddingDp = 12,
        verticalPaddingDp = 8,
        thumbnailSpacerDp = 14
    )

    val Details = FileRowSpec(
        thumbnailDp = 80,
        horizontalPaddingDp = 12,
        verticalPaddingDp = 10,
        thumbnailSpacerDp = 16
    )
}
