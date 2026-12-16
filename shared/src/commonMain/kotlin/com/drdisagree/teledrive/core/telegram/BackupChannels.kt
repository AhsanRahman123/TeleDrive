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
 * channel, this account is creator or administrator, and at least one
 * other member remains — so leaving can never orphan or delete the
 * channel, and the server copy plus other admins stay untouched.
 * Nothing leaves automatically; the UI confirms with the list first.
 */
data class BackupChannelInfo(
    val chatId: Long,
    val title: String,
    val memberCount: Int,
    val isCreator: Boolean
)

private val BACKUP_CHANNEL_TITLE = Regex("""^TeleDrive .+ Backup [123]$""")

fun isBackupChannelTitle(title: String): Boolean =
    BACKUP_CHANNEL_TITLE.matches(title.trim())

fun backupChannelEligible(
    title: String,
    hasStorageMarker: Boolean,
    isChannel: Boolean,
    isPrivate: Boolean,
    isCreatorOrAdministrator: Boolean,
    memberCount: Int
): Boolean =
    isBackupChannelTitle(title) &&
        !hasStorageMarker &&
        isChannel &&
        isPrivate &&
        isCreatorOrAdministrator &&
        memberCount >= 2
