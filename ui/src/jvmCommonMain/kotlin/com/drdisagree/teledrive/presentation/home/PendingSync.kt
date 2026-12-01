package com.drdisagree.teledrive.presentation.home

data class PendingSync(
    val files: Int = 0,
    val folders: Boolean = false,
    /** vc189 Note 1: dead-lettered rows — still counted in [files], shown distinctly. */
    val failedFiles: Int = 0
) {
    val visible: Boolean get() = files > 0 || folders
}
