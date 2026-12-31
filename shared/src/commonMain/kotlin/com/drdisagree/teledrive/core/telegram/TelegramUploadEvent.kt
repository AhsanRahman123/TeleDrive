package com.drdisagree.teledrive.core.telegram

sealed interface TelegramUploadEvent {

    data class Started(val temporaryMessageId: Long) : TelegramUploadEvent

    /**
     * vc275 (Note 5): the full plain reason bytes are not moving
     * yet, so the row/island/notification never show a generic
     * wait with no cause. Stage changes count as life for the
     * stall watchdog; repeated identical progress does not.
     */
    data class Waiting(val reason: UploadWaitReason) : TelegramUploadEvent

    data class Progress(val transferredBytes: Long, val totalBytes: Long) : TelegramUploadEvent

    data class Completed(val document: RemoteDocument) : TelegramUploadEvent
}

/** vc275: why an upload is waiting, in terms the app actually knows. */
sealed interface UploadWaitReason {
    /** Queued inside Telegram; [aheadCount] null = not knowable. */
    data class QueuedInTelegram(val aheadCount: Int?) : UploadWaitReason

    data object Connecting : UploadWaitReason

    /**
     * vc283 guardian D1: queued behind another fast upload on
     * the manager mutex (concurrency >= 2). This is a known,
     * healthy queue wait, NOT a stall: the 180 s watchdog must
     * not kill it while the upload ahead runs for minutes.
     * Distinct from [Connecting], which stays stall-monitored.
     */
    data object QueuedBehindFastUpload : UploadWaitReason

    data class FloodWait(val seconds: Long) : UploadWaitReason

    data object SendingMessage : UploadWaitReason

    data object Finishing : UploadWaitReason
}
