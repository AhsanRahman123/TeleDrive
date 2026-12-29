package com.drdisagree.teledrive.presentation.home

import com.drdisagree.teledrive.core.network.NetworkStatus
import com.drdisagree.teledrive.core.permissions.AppPermission
import com.drdisagree.teledrive.core.telegram.TelegramConnectionState
import com.drdisagree.teledrive.domain.model.BackupHold
import com.drdisagree.teledrive.domain.model.BackupSession
import com.drdisagree.teledrive.domain.model.DriveChannel

internal data class HomeMisc(
    val syncing: Boolean,
    val session: BackupSession?,
    val connection: TelegramConnectionState,
    val network: NetworkStatus,
    val missing: List<AppPermission>,
    val activeDrive: DriveChannel?,
    val autoBackupEnabled: Boolean,
    val appLockEnabled: Boolean,
    val showArchivedSection: Boolean,
    val showHiddenSection: Boolean,
    val showRecentSection: Boolean,
    val backupHold: BackupHold?
)

/** vc279 Note 27: which freshness line the backup card shows. */
internal enum class BackupFreshnessKind { AUTO_OFF, ALL_IN_TELEGRAM, NEVER, AGE }

/**
 * All files safe outranks the schedule state: "Backed up" over
 * "Automatic backup is off" read as a contradiction. The off
 * state is the news only while files still wait.
 */
internal fun backupFreshnessKind(
    autoBackupEnabled: Boolean,
    lastBackupAt: Long?,
    totalFiles: Int,
    backedUpCount: Int
): BackupFreshnessKind = when {
    totalFiles > 0 && backedUpCount >= totalFiles ->
        BackupFreshnessKind.ALL_IN_TELEGRAM
    !autoBackupEnabled -> BackupFreshnessKind.AUTO_OFF
    lastBackupAt == null -> BackupFreshnessKind.NEVER
    else -> BackupFreshnessKind.AGE
}
