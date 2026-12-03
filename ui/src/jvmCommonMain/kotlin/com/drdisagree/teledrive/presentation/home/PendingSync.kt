package com.drdisagree.teledrive.presentation.home

data class PendingSync(
    val files: Int = 0,
    val folders: Boolean = false,
    /** vc189 Note 1: dead-lettered rows — still counted in [files], shown distinctly. */
    val failedFiles: Int = 0
) {
    /**
     * vc199: [files] now counts only rows still awaiting automatic
     * publishing (parked rows are excluded at the DAO). A state whose
     * only remainder is failed/parked files must still show the card —
     * as the attention row alone — or a parked file would go invisible
     * the moment sync honestly finishes everything else.
     */
    val visible: Boolean get() = files > 0 || folders || failedFiles > 0
}
