package com.drdisagree.teledrive.core.telegram

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** vc242: only hidden Backup 1/2/3 channels with other members qualify. */
class BackupChannelsTest {

    @Test
    fun `backup titles match, drive titles never do`() {
        assertTrue(isBackupChannelTitle("TeleDrive Pranto Drive 1 Backup 1"))
        assertTrue(isBackupChannelTitle("TeleDrive Pranto Drive 2 Backup 3"))
        assertTrue(isBackupChannelTitle("TeleDrive All Google Drive Backup 2"))
        assertFalse(isBackupChannelTitle("TeleDrive Pranto Drive 1"))
        assertFalse(isBackupChannelTitle("TeleDrive All Google Drive"))
        assertFalse(isBackupChannelTitle("TeleDrive"))
        assertFalse(isBackupChannelTitle("My Backup 1"))
        assertFalse(isBackupChannelTitle("TeleDrive Pranto Drive 1 Backup 4"))
        assertFalse(isBackupChannelTitle("TeleDrive Pranto Drive 1 Backup"))
    }

    @Test
    fun `every guard must hold before a channel is offered`() {
        fun eligible(
            title: String = "TeleDrive Pranto Drive 1 Backup 1",
            marker: Boolean = false,
            channel: Boolean = true,
            private: Boolean = true,
            admin: Boolean = true,
            members: Int = 6,
            administrators: Int = 6
        ) = backupChannelEligible(
            title, marker, channel, private, admin, members, administrators
        )

        assertTrue(eligible())
        assertFalse(eligible(marker = true)) // a real drive, never offered
        assertFalse(eligible(channel = false))
        assertFalse(eligible(private = false))
        assertFalse(eligible(admin = false))
        assertFalse(eligible(members = 1)) // leaving would orphan it
        assertFalse(eligible(members = 0))
        // vc243: another member is not enough — another admin must remain.
        assertFalse(eligible(members = 2, administrators = 1))
        assertFalse(eligible(administrators = 0))
        assertTrue(eligible(members = 2, administrators = 2))
        assertFalse(eligible(title = "TeleDrive Pranto Drive 1"))
    }
}
