package com.drdisagree.teledrive.presentation.files

/**
 * A share the screen performs: local [paths] go to the system share sheet;
 * [linksText] (vc235 item 1, files with no local copy) is copied to the
 * clipboard, one t.me/c link per line. Either half may be empty, never both
 * for a real selection — Share never ends in silence.
 */
data class ShareRequest(
    val paths: List<String>,
    val mimeType: String,
    val linksText: String? = null
)

/** vc235 item 1: copy these links (one per line) and say [message]. */
data class CopyLinksRequest(val linksText: String, val message: String)
