package com.drdisagree.teledrive.domain.model

enum class BackupDecision {
    BACKUP,
    SKIP_UNCHANGED,
    SKIP_EXCLUDED,
    SKIP_TOO_LARGE,
    SKIP_DUPLICATE,
    /** vc241: zero-byte file — counted as skipped, never silently invisible. */
    SKIP_EMPTY
}
