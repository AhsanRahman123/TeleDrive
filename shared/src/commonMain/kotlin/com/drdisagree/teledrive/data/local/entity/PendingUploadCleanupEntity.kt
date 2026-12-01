package com.drdisagree.teledrive.data.local.entity

import androidx.room.Entity
import androidx.room.PrimaryKey

/** Machine-readable outcome of the last auto-delete attempt for an upload copy. */
enum class UploadCleanupOutcome {
    /** Recorded before the first attempt; no attempt has completed yet. */
    PENDING,
    PATH_CHANGED,
    NOT_BACKED_UP,
    SIZE_MISMATCH,
    HASH_MISMATCH,
    UNVERIFIED_TDLIB,
    CONSENT_REQUIRED,
    DELETE_FAILED,
    TDLIB_CACHE_FAILED
}

/**
 * vc188 Note 6 §3: a durable obligation to delete the Pranto Drive-managed
 * working copy of a completed upload. Written BEFORE the transfer is marked
 * completed, so process death cannot strand the copy silently the way the old
 * fire-and-forget cleanup did. One row per file (upsert semantics).
 *
 * Terminal correct outcomes (kept Available Offline, unmanaged/original path
 * preserved, copy already gone) delete the row instead of recording a reason:
 * they are the safety system working, not stranded copies.
 */
@Entity(tableName = "pending_upload_cleanups")
data class PendingUploadCleanupEntity(
    @PrimaryKey val fileId: String,
    val localPath: String,
    val expectedSizeBytes: Long,
    val contentHash: String?,
    val createdAt: Long,
    val attempts: Int = 0,
    val lastAttemptAt: Long? = null,
    val lastOutcome: String = UploadCleanupOutcome.PENDING.name,
    /** Terminal safety block (size/hash/path): never auto-retried, never bypassed. */
    val blocked: Boolean = false,
    /**
     * On-disk length observed when the block was recorded. A blocked row is
     * re-checked only when the file or entity actually changes (path, entity
     * size, or this length), so retries cannot storm on an unchanged block.
     */
    val blockedSizeBytes: Long? = null
)
