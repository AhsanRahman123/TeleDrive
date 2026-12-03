package com.drdisagree.teledrive.core.common

object NotificationDestinations {
    const val TRANSFERS = "transfers"
    const val FILES = "files"
    const val NOTE = "note"
    const val UPDATE = "update"

    /**
     * vc200 Item 8: the mini-player's tap-to-reopen route — a destination
     * of the form `preview:<fileId>` opens the full player for that file
     * (which reclaims the parked player in MediaPlayer).
     */
    const val PREVIEW_PREFIX = "preview:"

    fun preview(fileId: String): String = PREVIEW_PREFIX + fileId
}
