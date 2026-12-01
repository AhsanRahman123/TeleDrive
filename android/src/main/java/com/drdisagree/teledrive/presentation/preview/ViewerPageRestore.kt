package com.drdisagree.teledrive.presentation.preview

/**
 * vc189 Note 6 — pure page-restore logic for the Files viewer, kept free of
 * Compose state so the unit tests pin the exact functions the screen calls.
 *
 * The defect these guard against: `PreviewUiState.initialIndex` is the
 * index of the file the viewer was OPENED on, forever — swiping never
 * updates it. The viewer's reseat effect therefore must follow only a
 * GENUINE republication of that index (first load, a move's reseat), never
 * a mere re-composition of the same destination (returning from the note
 * editor disposes and recreates the composition, which restarts effects
 * regardless of their keys).
 */

/**
 * Whether the reseat effect may scroll the pager to [publishedInitialIndex]:
 * only when it differs from [lastAppliedInitialIndex], the last value this
 * composition lineage already applied (-1 before the first application, so
 * first open always applies). An equal value means "re-entry, not a new
 * instruction" — the pager's own restored page stands.
 */
fun shouldApplyViewerInitialIndex(
    lastAppliedInitialIndex: Int,
    publishedInitialIndex: Int
): Boolean = publishedInitialIndex != lastAppliedInitialIndex

/**
 * The page a recreated viewer should open on, resolved from the settled-page
 * record (vc189 Note 6 part 2): the index of [settledFileId] — the file the
 * user last settled on, recorded in the ViewModel's SavedStateHandle so it
 * survives process death behind a pushed destination — inside [fileIds],
 * or null when there is no record or the recorded file is no longer in the
 * list (the caller then falls back to the published initial index).
 */
fun viewerSettledPageIndex(settledFileId: String?, fileIds: List<String>): Int? {
    if (settledFileId == null) return null
    return fileIds.indexOfFirst { it == settledFileId }.takeIf { it >= 0 }
}
