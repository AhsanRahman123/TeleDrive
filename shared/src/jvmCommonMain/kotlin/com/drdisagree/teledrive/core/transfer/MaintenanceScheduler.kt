package com.drdisagree.teledrive.core.transfer

interface MaintenanceScheduler {

    fun scheduleUpdateCheck(enabled: Boolean)

    /**
     * vc244: one-time cache-limit enforcement retry, scheduled when a
     * run was deferred by unfinished transfers or the cache was still
     * over its limit after enforcement. [attempt] counts retries so
     * they can be capped. Returns true only when a retry was actually
     * scheduled — the enforcer's outcome and logs must never promise
     * a retry that does not exist. Default: no background scheduler
     * (desktop) — enforcement then happens on the next explicit
     * trigger, and the UI wording says so.
     */
    fun scheduleCacheLimitRetry(attempt: Int): Boolean = false

    fun scheduleAll(
        backupEnabled: Boolean,
        backupIntervalHours: Int,
        wifiOnly: Boolean,
        chargingOnly: Boolean,
        instantBackup: Boolean = false,
        updateChecks: Boolean = true
    )
}
