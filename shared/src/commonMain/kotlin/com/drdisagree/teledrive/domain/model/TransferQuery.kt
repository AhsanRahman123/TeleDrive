package com.drdisagree.teledrive.domain.model

/**
 * vc241: the Transfers screen's search/filter/sort, applied in SQL over the
 * WHOLE transfers table instead of in memory over a 200-row window. Before
 * this, rows past the cap were unreachable and search reported false
 * negatives for anything outside the loaded window.
 */
enum class TransferTypeFilter {
    ALL,
    DOWNLOADS,
    UPLOADS,
    FAILED,
    COMPLETED
}

enum class TransferSort {
    PRIORITY,
    LARGEST,
    SMALLEST,
    NEWEST,
    OLDEST,
    NAME,
    STATUS;

    companion object {
        /** Stored preference values predate this enum; unknown values keep the old default. */
        fun fromStorage(value: String): TransferSort =
            entries.firstOrNull { it.name == value } ?: PRIORITY
    }
}
