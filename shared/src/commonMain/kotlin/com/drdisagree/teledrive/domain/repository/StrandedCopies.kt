package com.drdisagree.teledrive.domain.repository

/**
 * vc188 Note 6 §3: copies that should already have been auto-deleted after a
 * successful upload but are still on disk. [measuredBytes] is the sum of the
 * files' real on-disk lengths at read time — never DB-recorded sizes.
 * [byReason] keys are `UploadCleanupOutcome` names.
 */
data class StrandedCopies(
    val count: Int = 0,
    val measuredBytes: Long = 0L,
    val byReason: Map<String, Int> = emptyMap()
)
