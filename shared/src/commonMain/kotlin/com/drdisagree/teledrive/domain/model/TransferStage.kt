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

    /**
     * vc276 (Note 75): local preparation is done and the file is
     * waiting for a byte-moving slot — not preparing, and not
     * yet issued to Telegram. The row/island/notification must
     * say exactly that instead of stretching "Preparing…".
     */
    WAITING_SLOT,
    SEALING,
    JOINING,
    VERIFYING,

    /** vc275: bytes issued to Telegram, waiting for its queue. */
    WAITING_TELEGRAM,

    /** vc275: Telegram is reconnecting; the file starts by itself. */
    CONNECTING,

    /** vc275: Telegram asked us to wait (flood wait). */
    FLOOD_WAIT,

    /** vc275: all bytes sent, the message is being finished. */
    FINISHING,

    /** vc284: fast-upload second login is being set up. */
    ENABLING_FAST_UPLOAD
}
