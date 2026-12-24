package com.drdisagree.teledrive.domain.model

/**
 * No bytes move during these, so a speed reading would be stale rather than idle.
 *
 * Stored by name in the existing TEXT `stage` column (Room enum converter),
 * so adding a value needs no database migration; rows written by older
 * builds simply never carry the new name.
 */
enum class TransferStage {
    /**
     * vc260: an upload slot is claimed (RUNNING) but still doing local
     * preparation — hashing, thumbnail, APK icon, encryption staging —
     * before the send is issued. Cleared when the send starts (first
     * progress at the latest) and on every state transition, so a RUNNING
     * upload with no stage and zero bytes honestly means the send is
     * issued and Telegram has not moved bytes yet.
     */
    PREPARING,
    SEALING,
    JOINING,
    VERIFYING
}
