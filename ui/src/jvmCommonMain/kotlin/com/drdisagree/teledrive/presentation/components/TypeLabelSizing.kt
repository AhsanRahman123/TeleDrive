package com.drdisagree.teledrive.presentation.components

/**
 * vc189 Note 18 — the ONE sizing rule for a file tile's type label ("zip",
 * "mp4", ...), shared by every layout: Files/Gallery grid and list, in-zip
 * rows and transfer rows all derive their label size from the size of the
 * thumbnail slot the placeholder sits in, so the label is as big as the
 * tile's empty space reasonably allows everywhere, under the same rule.
 *
 * The rule: the label font grows linearly with the slot's shortest side
 * (22% of it), clamped to [12, 22] sp. Below a 40 dp slot there is no room
 * for a readable label at all and the placeholder keeps the plain icon
 * (the compact 38 dp list thumb is the case in point). The icon grows with
 * the slot too (35% of it, clamped to [16, 40] dp), so icon and label stay
 * in proportion and the pair stays centred in the tile.
 *
 * Pure functions over dp/sp numbers so the rule is unit-testable without
 * Compose; callers convert to Dp/TextUnit at the call site.
 */

/** Smallest slot (dp, shortest side) that can carry a readable type label. */
const val TYPE_LABEL_MIN_SLOT_DP = 40f

/** The label's font size in sp for a slot of [slotDp] dp, or null when the slot is too small for a label. */
fun typeLabelFontSizeSp(slotDp: Float): Float? {
    if (slotDp < TYPE_LABEL_MIN_SLOT_DP) return null
    return (slotDp * 0.22f).coerceIn(12f, 22f)
}

/** The placeholder icon size in dp that pairs with the label for a slot of [slotDp] dp. */
fun typePlaceholderIconSizeDp(slotDp: Float): Float =
    (slotDp * 0.35f).coerceIn(16f, 40f)
