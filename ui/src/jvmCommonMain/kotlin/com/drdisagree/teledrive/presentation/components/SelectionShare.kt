package com.drdisagree.teledrive.presentation.components

import com.drdisagree.teledrive.core.telegram.telegramMessageLink
import com.drdisagree.teledrive.domain.model.DriveFile

/**
 * vc235 item 1: the PC multi-select share/copy-link behaviour as pure logic,
 * shared by Files, Gallery, Search and Collections. Callers expand folders
 * to their file tree first (fileIdsInTree) and dedupe ids; this planner then
 * splits the files three ways and NEVER refuses the whole selection:
 *  - files with a local copy share as files,
 *  - files without one fall back to their t.me/c link (copied together,
 *    one per line),
 *  - files with neither are named as left out (partial message).
 * Share therefore never ends in silence.
 */
data class SelectionSharePlan(
    val localPaths: List<String>,
    val localMimeType: String,
    val links: List<String>,
    val leftOutNames: List<String>
) {
    val linksText: String get() = links.joinToString("\n")
    val hasAnything: Boolean get() = localPaths.isNotEmpty() || links.isNotEmpty()

    /** Plain-language result line; null only when there is nothing to say. */
    fun message(): String? {
        val parts = mutableListOf<String>()
        if (localPaths.isNotEmpty()) {
            parts += "Sharing ${localPaths.size} file(s)"
        }
        if (links.isNotEmpty()) {
            parts += "Copied ${links.size} link(s)"
        }
        if (leftOutNames.isNotEmpty()) {
            parts += leftOutText()
        }
        return parts.takeIf { it.isNotEmpty() }?.joinToString(". ")
    }

    fun leftOutText(): String {
        val shown = leftOutNames.take(3).joinToString(", ")
        val more = if (leftOutNames.size > 3) " and ${leftOutNames.size - 3} more" else ""
        return "${leftOutNames.size} left out (no local copy or link): $shown$more"
    }
}

fun planSelectionShare(files: List<DriveFile>): SelectionSharePlan {
    val distinct = files.distinctBy { it.id }
    val local = distinct.filter { it.localPath != null }
    val remoteOnly = distinct.filter { it.localPath == null }
    val links = remoteOnly.mapNotNull { it.telegramMessageLink() }.distinct()
    val leftOut = remoteOnly.filter { it.telegramMessageLink() == null }.map { it.name }
    return SelectionSharePlan(
        localPaths = local.mapNotNull { it.localPath },
        localMimeType = local.map { it.mimeType }.distinct().singleOrNull() ?: "*/*",
        links = links,
        leftOutNames = leftOut
    )
}

/** Copy-link plan: every selected file's link, deduped; the rest left out. */
data class CopyLinksPlan(
    val links: List<String>,
    val leftOutNames: List<String>
) {
    val linksText: String get() = links.joinToString("\n")

    fun message(): String = when {
        links.isEmpty() ->
            "No links to copy. ${leftOutNames.size} file(s) have no Telegram link yet."
        leftOutNames.isEmpty() ->
            if (links.size == 1) "Link copied" else "Copied ${links.size} links"
        else -> {
            val shown = leftOutNames.take(3).joinToString(", ")
            val more = if (leftOutNames.size > 3) " and ${leftOutNames.size - 3} more" else ""
            "Copied ${links.size} link(s). ${leftOutNames.size} left out " +
                "(no Telegram link): $shown$more"
        }
    }
}

fun planCopyLinks(files: List<DriveFile>): CopyLinksPlan {
    val distinct = files.distinctBy { it.id }
    return CopyLinksPlan(
        links = distinct.mapNotNull { it.telegramMessageLink() }.distinct(),
        leftOutNames = distinct.filter { it.telegramMessageLink() == null }.map { it.name }
    )
}
