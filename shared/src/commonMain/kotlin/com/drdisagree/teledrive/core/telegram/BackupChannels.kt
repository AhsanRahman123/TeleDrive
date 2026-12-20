package com.drdisagree.teledrive.core.telegram

/**
 * vc242 backup-channel identification (Pranto ruling 2026-12-17: do what
 * is best, total under 600 MB). The backup mirrors are hidden channels:
 * no `#teledrive-storage` marker (the app never discovers them as
 * drives) and a title ending in "Backup 1/2/3". Their message history
 * is what inflates the local Telegram database on this phone, even
 * though the app never reads them.
 *
 * A channel is only ever offered for the leave+forget flow when every
 * guard holds: backup title pattern, no storage marker, private
 * channel, this account is creator or administrator, at least one
 * other member remains, and at least one OTHER administrator remains
 * (vc243 hardening: memberCount >= 2 alone could leave a channel whose
 * only other member is a plain subscriber with no admin at all, which
 * would make the confirm dialog's "another admin can add it back"
 * untrue) — so leaving can never orphan or delete the channel, and
 * the server copy plus other admins stay untouched.
 * Nothing leaves automatically; the UI confirms with the list first.
 */
data class BackupChannelInfo(
    val chatId: Long,
    val title: String,
    val memberCount: Int,
    val isCreator: Boolean,
    /** Administrators including this account; always >= 2 when offered. */
    val administratorCount: Int = 0,
    /**
     * vc251: false when a marked backup channel was found but this
     * account is not its creator/administrator. It is still reported
     * (with [accessReason]) so the UI lists it as needs-attention
     * instead of silently missing it. Leave-eligibility listings
     * never include inaccessible channels.
     */
    val accessible: Boolean = true,
    val accessReason: String? = null
)

private val BACKUP_CHANNEL_TITLE = Regex("""^TeleDrive .+ Backup \d+$""")

fun isBackupChannelTitle(title: String): Boolean =
    BACKUP_CHANNEL_TITLE.matches(title.trim())

fun backupChannelEligible(
    title: String,
    hasStorageMarker: Boolean,
    isChannel: Boolean,
    isPrivate: Boolean,
    isCreatorOrAdministrator: Boolean,
    memberCount: Int,
    administratorCount: Int = 0
): Boolean =
    isBackupChannelTitle(title) &&
        !hasStorageMarker &&
        isChannel &&
        isPrivate &&
        isCreatorOrAdministrator &&
        memberCount >= 2 &&
        // vc243: this account is one of the administrators (guard
        // above), so >= 2 proves another admin remains after leaving.
        administratorCount >= 2
