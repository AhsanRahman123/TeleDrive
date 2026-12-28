package com.drdisagree.teledrive.core.telegram

/**
 * vc275 (Note 5): order-safe matching for one preliminary-upload
 * session. Pure and TdApi-free; the Android adapter maps TDLib
 * updates to these events and funnels them through ONE inbox
 * coroutine, so this state machine is the single owner of the
 * session state (vc273 shared plain vars across coroutines).
 *
 * Two vc273 hang defects are designed out here:
 *  - Defect A (dropped completion): terminal/progress updates that
 *    arrive before registration are BUFFERED and replayed on
 *    registration, never dropped by an isCompleted check.
 *  - Defect B (readiness flag): Ready is judged by bytes
 *    (uploadedSize >= size) or an already-remote file, NEVER by
 *    waiting for isUploadingCompleted alone — TDLib only sets
 *    that after the file is sent in a message.
 */
sealed interface UploadMatcherEvent<out T> {
    data class PreliminaryRegistered(
        val fileId: Int,
        val sizeBytes: Long
    ) : UploadMatcherEvent<Nothing>

    data class FileProgress(
        val fileId: Int,
        val uploadedBytes: Long,
        val totalBytes: Long,
        val isUploadingCompleted: Boolean
    ) : UploadMatcherEvent<Nothing>

    data class MessageRegistered(
        val pendingMessageId: Long
    ) : UploadMatcherEvent<Nothing>

    data class SendSucceeded<T>(
        val chatId: Long,
        val oldMessageId: Long,
        val newMessageId: Long,
        val payload: T
    ) : UploadMatcherEvent<T>

    data class SendFailed(
        val chatId: Long,
        val oldMessageId: Long,
        val code: Int,
        val message: String
    ) : UploadMatcherEvent<Nothing>

    data object CancelRequested : UploadMatcherEvent<Nothing>

    data object PreliminaryRefused : UploadMatcherEvent<Nothing>
}

sealed interface UploadMatcherEffect<out T> {
    data class Progress(
        val transferredBytes: Long,
        val totalBytes: Long
    ) : UploadMatcherEffect<Nothing>

    data object Ready : UploadMatcherEffect<Nothing>

    data class Completed<T>(val payload: T) : UploadMatcherEffect<T>

    data class Failed(
        val code: Int,
        val message: String
    ) : UploadMatcherEffect<Nothing>

    /** Preliminary refused before any byte/message: direct-send. */
    data object FallbackDirect : UploadMatcherEffect<Nothing>

    data class CancelPreliminary(
        val fileId: Int
    ) : UploadMatcherEffect<Nothing>

    data class DeleteMessage(
        val messageId: Long
    ) : UploadMatcherEffect<Nothing>

    /** Success landed after cancel: delete it, no silent duplicate. */
    data class DeleteLanded(
        val messageId: Long
    ) : UploadMatcherEffect<Nothing>

    data object Canceled : UploadMatcherEffect<Nothing>
}

class UploadSessionMatcher<T>(private val chatId: Long) {

    private var preliminaryFileId: Int? = null
    private var sizeBytes: Long = -1L
    private var pendingMessageId: Long? = null
    private var maxUploadedBytes: Long = 0L
    private var readyEmitted: Boolean = false
    private var terminalEmitted: Boolean = false
    private var cancelRequested: Boolean = false
    private var fallbackEmitted: Boolean = false

    // Latest progress per file id seen before registration.
    private val bufferedProgress =
        mutableMapOf<Int, UploadMatcherEvent.FileProgress>()

    // Terminal updates seen before MessageRegistered.
    private val bufferedTerminal = mutableListOf<UploadMatcherEvent<T>>()

    val isTerminal: Boolean get() = terminalEmitted || cancelRequested

    fun onEvent(event: UploadMatcherEvent<T>): List<UploadMatcherEffect<T>> {
        if (cancelRequested) {
            // Guardian fix: cancel is not a wall registrations
            // bounce off. A preliminary upload or a sent message
            // that registers AFTER the cancel (cancel landed
            // while PreliminaryUploadFile / SendMessage was in
            // flight, ids still unknown) is cancelled/deleted
            // here, and a success that lands after cancel is
            // deleted, never a silent duplicate.
            return when (event) {
                is UploadMatcherEvent.PreliminaryRegistered -> {
                    preliminaryFileId = event.fileId
                    sizeBytes = event.sizeBytes
                    listOf(
                        UploadMatcherEffect.CancelPreliminary(event.fileId)
                    )
                }
                is UploadMatcherEvent.MessageRegistered -> {
                    pendingMessageId = event.pendingMessageId
                    val replay = bufferedTerminal.toList()
                    bufferedTerminal.clear()
                    val landed = replay.filterIsInstance<
                        UploadMatcherEvent.SendSucceeded<T>>()
                        .firstOrNull {
                            it.chatId == chatId &&
                                it.oldMessageId ==
                                event.pendingMessageId
                        }
                    if (landed != null) {
                        listOf(
                            UploadMatcherEffect.DeleteLanded(
                                landed.newMessageId
                            )
                        )
                    } else {
                        listOf(
                            UploadMatcherEffect.DeleteMessage(
                                event.pendingMessageId
                            )
                        )
                    }
                }
                is UploadMatcherEvent.SendSucceeded -> {
                    val pending = pendingMessageId
                    when {
                        event.chatId != chatId -> emptyList()
                        pending == null -> {
                            bufferedTerminal += event
                            emptyList()
                        }
                        event.oldMessageId == pending -> listOf(
                            UploadMatcherEffect.DeleteLanded(
                                event.newMessageId
                            )
                        )
                        else -> emptyList()
                    }
                }
                else -> emptyList()
            }
        }
        if (terminalEmitted) {
            // Exactly one terminal outcome; later duplicates ignored.
            return emptyList()
        }
        return when (event) {
            is UploadMatcherEvent.PreliminaryRegistered ->
                onPreliminaryRegistered(event)
            is UploadMatcherEvent.FileProgress -> onFileProgress(event)
            is UploadMatcherEvent.MessageRegistered ->
                onMessageRegistered(event)
            is UploadMatcherEvent.SendSucceeded -> onTerminal(event)
            is UploadMatcherEvent.SendFailed -> onTerminal(event)
            is UploadMatcherEvent.CancelRequested -> onCancel()
            is UploadMatcherEvent.PreliminaryRefused -> onRefused()
        }
    }

    private fun onPreliminaryRegistered(
        event: UploadMatcherEvent.PreliminaryRegistered
    ): List<UploadMatcherEffect<T>> {
        preliminaryFileId = event.fileId
        sizeBytes = event.sizeBytes
        val effects = mutableListOf<UploadMatcherEffect<T>>()
        bufferedProgress.remove(event.fileId)?.let { buffered ->
            effects += progressEffects(buffered)
        }
        if (event.sizeBytes == 0L) {
            effects += readyOnce()
        } else {
            effects += readinessFromBytes()
        }
        return effects
    }

    private fun onFileProgress(
        event: UploadMatcherEvent.FileProgress
    ): List<UploadMatcherEffect<T>> {
        val registered = preliminaryFileId
        if (registered == null) {
            bufferedProgress[event.fileId] = event
            return emptyList()
        }
        if (event.fileId != registered) return emptyList()
        return progressEffects(event)
    }

    private fun progressEffects(
        event: UploadMatcherEvent.FileProgress
    ): List<UploadMatcherEffect<T>> {
        if (event.uploadedBytes > maxUploadedBytes) {
            maxUploadedBytes = event.uploadedBytes
        }
        val total = when {
            sizeBytes > 0L -> sizeBytes
            event.totalBytes > 0L -> event.totalBytes
            else -> maxUploadedBytes
        }
        val effects = mutableListOf<UploadMatcherEffect<T>>(
            UploadMatcherEffect.Progress(maxUploadedBytes, total)
        )
        if (event.isUploadingCompleted) {
            effects += readyOnce()
        } else {
            effects += readinessFromBytes()
        }
        return effects
    }

    private fun readinessFromBytes(): List<UploadMatcherEffect<T>> =
        if (sizeBytes > 0L && maxUploadedBytes >= sizeBytes) {
            readyOnce()
        } else {
            emptyList()
        }

    private fun readyOnce(): List<UploadMatcherEffect<T>> =
        if (readyEmitted) {
            emptyList()
        } else {
            readyEmitted = true
            listOf(UploadMatcherEffect.Ready)
        }

    private fun onMessageRegistered(
        event: UploadMatcherEvent.MessageRegistered
    ): List<UploadMatcherEffect<T>> {
        pendingMessageId = event.pendingMessageId
        val replay = bufferedTerminal.toList()
        bufferedTerminal.clear()
        val effects = mutableListOf<UploadMatcherEffect<T>>()
        for (terminal in replay) {
            if (terminalEmitted) break
            effects += onTerminal(terminal)
        }
        return effects
    }

    private fun onTerminal(
        event: UploadMatcherEvent<T>
    ): List<UploadMatcherEffect<T>> {
        val (eventChatId, oldMessageId) = when (event) {
            is UploadMatcherEvent.SendSucceeded ->
                event.chatId to event.oldMessageId
            is UploadMatcherEvent.SendFailed ->
                event.chatId to event.oldMessageId
            else -> return emptyList()
        }
        if (eventChatId != chatId) return emptyList()
        val pending = pendingMessageId
        if (pending == null) {
            bufferedTerminal += event
            return emptyList()
        }
        if (oldMessageId != pending) return emptyList()
        terminalEmitted = true
        return when (event) {
            is UploadMatcherEvent.SendSucceeded ->
                if (cancelRequested) {
                    listOf(
                        UploadMatcherEffect.DeleteLanded(event.newMessageId)
                    )
                } else {
                    listOf(UploadMatcherEffect.Completed(event.payload))
                }
            is UploadMatcherEvent.SendFailed ->
                if (cancelRequested) {
                    emptyList()
                } else {
                    listOf(
                        UploadMatcherEffect.Failed(event.code, event.message)
                    )
                }
            else -> emptyList()
        }
    }

    private fun onCancel(): List<UploadMatcherEffect<T>> {
        if (cancelRequested) return emptyList()
        cancelRequested = true
        val effects = mutableListOf<UploadMatcherEffect<T>>()
        val pending = pendingMessageId
        val fileId = preliminaryFileId
        when {
            pending != null ->
                effects += UploadMatcherEffect.DeleteMessage(pending)
            fileId != null ->
                effects += UploadMatcherEffect.CancelPreliminary(fileId)
        }
        // Not terminalEmitted: late registrations after this
        // cancel must still be cancelled/deleted above.
        effects += UploadMatcherEffect.Canceled
        return effects
    }

    private fun onRefused(): List<UploadMatcherEffect<T>> {
        // Only safe before any byte/message exists: nothing to duplicate.
        if (fallbackEmitted || pendingMessageId != null ||
            maxUploadedBytes > 0L
        ) {
            return emptyList()
        }
        fallbackEmitted = true
        preliminaryFileId = null
        return listOf(UploadMatcherEffect.FallbackDirect)
    }
}
