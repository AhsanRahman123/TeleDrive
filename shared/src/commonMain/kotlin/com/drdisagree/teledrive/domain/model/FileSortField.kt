package com.drdisagree.teledrive.domain.model

enum class FileSortField {
    NAME,
    SIZE,
    DATE_MODIFIED,
    DATE_ADDED,
    TYPE,
    BACKUP_STATUS,

    /** Note 37: Musicolet-style duration sort for the Gallery audio section.
     * Appended last so existing entries keep their ordinals. Files without a
     * probed duration sort as null (first ascending, last descending). */
    DURATION
}
