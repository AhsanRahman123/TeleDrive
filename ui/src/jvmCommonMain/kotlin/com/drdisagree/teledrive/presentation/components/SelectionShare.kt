package com.drdisagree.teledrive.presentation.components

import com.drdisagree.teledrive.core.files.MimeTypes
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

/**
 * vc238 item 8: the single-file player Share, planned by the same
 * doctrine as [planSelectionShare] — never silence. A local copy that
 * actually exists shares as a file (resolved mime); a remote-only file
 * (or a stale local path) shares its t.me/c link; a file with neither
 * produces an honest failure message for the snackbar. The existence
 * check is the caller's (platform file IO), the decision is pure here.
 */
enum class SingleShareKind { FILE, LINK, UNAVAILABLE }

data class SingleSharePlan(
    val kind: SingleShareKind,
    val localPath: String? = null,
    val mimeType: String = "*/*",
    val link: String? = null,
    val failureMessage: String? = null
)

fun planSingleShare(file: DriveFile, localFileExists: Boolean): SingleSharePlan {
    val localPath = file.localPath
    if (localPath != null && localFileExists) {
        val resolved = MimeTypes.resolve(file.name, file.mimeType)
        return SingleSharePlan(
            kind = SingleShareKind.FILE,
            localPath = localPath,
            mimeType = resolved.takeUnless { it == MimeTypes.GENERIC } ?: "*/*"
        )
    }
    // Reuse the selection planner for the link half so the two share
    // paths can never disagree about what a remote-only file shares.
    val link = planSelectionShare(listOf(file.copy(localPath = null))).links.firstOrNull()
    if (link != null) {
        return SingleSharePlan(kind = SingleShareKind.LINK, link = link)
    }
    return SingleSharePlan(
        kind = SingleShareKind.UNAVAILABLE,
        failureMessage = "Could not share ${file.name}: no local copy or Telegram link yet. " +
            "Download it first, then share."
    )
}
