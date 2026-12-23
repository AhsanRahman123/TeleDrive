package com.drdisagree.teledrive.presentation.backupdrives

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.drdisagree.teledrive.domain.repository.BackupDriveInfo
import com.drdisagree.teledrive.domain.repository.BackupDriveRepository
import com.drdisagree.teledrive.domain.repository.BackupLinkInfo
import com.drdisagree.teledrive.domain.repository.BackupQueueState
import com.drdisagree.teledrive.domain.repository.ChannelRepository
import com.drdisagree.teledrive.presentation.common.UiText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import com.drdisagree.teledrive.core.common.SafeLog
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * vc250 Backup Drives: main drives, their backup drives, and the clone
 * queue. All state comes from [BackupDriveRepository]'s flows; every
 * action is guarded by a busy key so a double tap cannot enqueue the
 * same work twice, and failures surface as a snackbar instead of
 * crashing the section.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class BackupDrivesViewModel(
    private val backupDriveRepository: BackupDriveRepository,
    private val channelRepository: ChannelRepository
) : ViewModel() {

    /** Null until the first emission, so "loading" never reads as "empty". */
    val mainDrives: StateFlow<List<BackupDriveInfo>?> =
        backupDriveRepository.observeMainDrives()
            .map { it as List<BackupDriveInfo>? }
            .catch { e -> logFlowFailure("main drives", e); emit(null) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val backupDrives: StateFlow<List<BackupDriveInfo>?> =
        backupDriveRepository.observeBackupDrives()
            .map { it as List<BackupDriveInfo>? }
            .catch { e -> logFlowFailure("backup drives", e); emit(null) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val queue: StateFlow<BackupQueueState> =
        backupDriveRepository.observeQueue()
            .catch { e ->
                logFlowFailure("backup queue", e)
                emit(BackupQueueState(paused = true))
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), BackupQueueState(paused = true))

    private val _expandedChatId = MutableStateFlow<Long?>(null)
    val expandedChatId: StateFlow<Long?> = _expandedChatId.asStateFlow()

    /**
     * Linked files of the expanded backup drive, tagged with its chat id
     * so a just-expanded drive never shows the previous drive's files
     * while its own list loads. Null while loading / nothing expanded.
     */
    val expandedLinks: StateFlow<Pair<Long, List<BackupLinkInfo>>?> = _expandedChatId
        .flatMapLatest { chatId ->
            if (chatId == null) flowOf(null)
            else backupDriveRepository.observeLinks(chatId).map { chatId to it }
        }
        .catch { e -> logFlowFailure("expanded links", e); emit(null) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Busy keys for in-flight actions ("adopt", "sync:<chatId>", …). */
    private val _busy = MutableStateFlow<Set<String>>(emptySet())
    val busy: StateFlow<Set<String>> = _busy.asStateFlow()

    private val _messages = MutableSharedFlow<UiText>(extraBufferCapacity = 4)
    val messages = _messages.asSharedFlow()

    // vc253: a backup state collector throw degrades to the loading/
    // paused state and is logged — it must never kill the process.
    private fun logFlowFailure(what: String, e: Throwable) {
        if (e is CancellationException) throw e
        SafeLog.w("BackupDrivesViewModel", "Backup $what flow failed", e)
    }

    init {
        // Make sure the channel list behind the drive flows is fresh;
        // a failure here must not block the section, the flows still show
        // whatever the index already knows.
        viewModelScope.launch {
            runCatching { channelRepository.refreshKnown() }
        }
    }

    fun toggleExpanded(chatId: Long) {
        _expandedChatId.update { if (it == chatId) null else chatId }
    }

    fun adoptExisting() = runAction(KEY_ADOPT) {
        val result = backupDriveRepository.adoptExisting()
        channelRepository.refreshKnown()
        _messages.tryEmit(
            UiText.Plain(
                when {
                    result.found == 0 -> "No existing backup drives found"
                    result.needsAttention > 0 ->
                        "Found ${result.found} backup drives; " +
                            "${result.needsAttention} need attention"
                    result.adopted == 0 ->
                        "All ${result.found} backup drives already listed"
                    else ->
                        "Adopted ${result.adopted} backup " +
                            "drive${if (result.adopted == 1) "" else "s"}"
                }
            )
        )
    }

    fun createBackupDrive(mainChatId: Long) = runAction("create:$mainChatId") {
        val created = backupDriveRepository.createBackupDrive(mainChatId)
        if (created == null) {
            _messages.tryEmit(UiText.Plain("Could not create the backup drive"))
        } else {
            channelRepository.refreshKnown()
            _messages.tryEmit(UiText.Plain("Backup drive created — syncing started"))
        }
    }

    fun syncNow(backupChatId: Long) = runAction("sync:$backupChatId") {
        // vc257: a needs-attention or unmatched drive explains itself
        // on tap instead of silently doing nothing.
        val drive = backupDrives.value?.firstOrNull { it.chatId == backupChatId }
        when {
            drive?.unmatched == true -> _messages.tryEmit(
                UiText.Plain(
                    "${drive.title} could not be matched to a main drive, " +
                        "so there is nothing to sync. Adopt existing " +
                        "backups again, or create a new backup drive."
                )
            )
            drive?.needsAttention == true -> _messages.tryEmit(
                UiText.Plain(
                    "${drive.title} needs attention: " +
                        (drive.accessReason ?: "this account cannot administer it") +
                        ". Sync cannot run until access is fixed."
                )
            )
        }
        backupDriveRepository.syncNow(backupChatId)
    }

    /**
     * vc252: Pause is never busy-gated. In vc251 it shared the queue
     * busy key with Resume, whose call suspended for the whole
     * mass-enqueue — so Pause taps during enqueue were silently
     * ignored. Pause now lands immediately in every stage.
     */
    fun pauseQueue() {
        viewModelScope.launch {
            runCatching { backupDriveRepository.pauseQueue() }
        }
    }

    fun resumeQueue() = runAction(KEY_RESUME) { backupDriveRepository.resumeQueue() }

    fun cancelQueue() = runAction(KEY_QUEUE) {
        backupDriveRepository.cancelQueue()
        _messages.tryEmit(UiText.Plain("Backup queue cancelled"))
    }

    fun deleteClone(backupChatId: Long, link: BackupLinkInfo) =
        runAction("delete:${link.sourceFileId}") {
            val deleted = backupDriveRepository.deleteClone(backupChatId, link.sourceFileId)
            _messages.tryEmit(
                UiText.Plain(
                    if (deleted) "Removed from backup: ${link.name}"
                    else "Could not remove ${link.name} from the backup"
                )
            )
        }

    private fun runAction(key: String, block: suspend () -> Unit) {
        if (key in _busy.value) return
        _busy.update { it + key }
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _messages.tryEmit(
                    UiText.Plain(e.message?.takeIf { it.isNotBlank() } ?: "Something went wrong")
                )
            } finally {
                _busy.update { it - key }
            }
        }
    }

    companion object {
        const val KEY_ADOPT = "adopt"
        const val KEY_QUEUE = "queue"
        const val KEY_RESUME = "resume"
    }
}
