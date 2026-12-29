package com.drdisagree.teledrive.data.repository

/**
 * Note 50: upload copies auto-clear once the upload is confirmed.
 * Only confirmed copies go; a live transfer's copy, an Available
 * Offline copy, and an unconfirmed copy (possibly the only one) are
 * never touched. This is the app-owned staging copy, never the
 * user's original file in its real place.
 */
fun planAutoClearUploadCopies(
    candidates: List<LocalCopyCandidate>
): List<LocalCopyCandidate> = candidates.filter { candidate ->
    candidate.confirmedUpload && !candidate.liveTransfer && !candidate.keptOffline
}

