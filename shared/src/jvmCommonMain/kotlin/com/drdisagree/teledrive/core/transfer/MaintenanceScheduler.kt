package com.drdisagree.teledrive.core.transfer

interface MaintenanceScheduler {

    fun scheduleUpdateCheck(enabled: Boolean)

    /**
     * vc244: one-time cache-limit enforcement retry, scheduled when a
     * run was deferred by unfinished transfers or the cache was still
     * over its limit after enforcement. [attempt] counts retries so
     * they can be capped. Default: no background scheduler (desktop) —
     * enforcement then happens on the next explicit trigger.
     */
    fun scheduleCacheLimitRetry(attempt: Int) {
    }

    fun scheduleAll(
        backupEnabled: Boolean,
        backupIntervalHours: Int,
        wifiOnly: Boolean,
        chargingOnly: Boolean,
        instantBackup: Boolean = false,
        updateChecks: Boolean = true
    )
}
