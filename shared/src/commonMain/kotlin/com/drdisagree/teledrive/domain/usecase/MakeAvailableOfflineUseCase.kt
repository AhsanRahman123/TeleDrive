package com.drdisagree.teledrive.domain.usecase

import com.drdisagree.teledrive.core.common.AppResult
import com.drdisagree.teledrive.domain.model.BatchEnqueueOutcome
import com.drdisagree.teledrive.domain.repository.FileRepository
import com.drdisagree.teledrive.domain.repository.TransferRepository
import kotlinx.coroutines.flow.first

class MakeAvailableOfflineUseCase(
    private val fileRepository: FileRepository,
    private val transferRepository: TransferRepository
) {

    /**
     * Does not reconcile first: File.exists() is false for paths this process cannot see,
     * so it would re-download copies already on the device.
     */
    suspend operator fun invoke(
        fileIds: List<String>,
        folderIds: List<String> = emptyList(),
        available: Boolean
    ): BatchEnqueueOutcome {
        if (fileIds.isNotEmpty()) fileRepository.setFilesAvailableOffline(fileIds, available)
        folderIds.forEach { fileRepository.setFolderAvailableOffline(it, available) }
        if (!available) return BatchEnqueueOutcome()

        val ids = (fileIds + folderIds.flatMap { fileRepository.fileIdsInTree(it) }).distinct()
        if (ids.isEmpty()) return BatchEnqueueOutcome()
        val missing = fileRepository.filesByIds(ids)
            .filter { it.hasRemoteCopy && !it.hasLocalCopy }
        // vc241: enqueue failures are counted with reasons, not silently
        // reported as queued (the old code returned missing.size either way).
        var queued = 0
        val errors = mutableListOf<com.drdisagree.teledrive.core.common.AppError>()
        missing.forEach { file ->
            when (val result = transferRepository.enqueueDownload(file.id)) {
                is AppResult.Success -> queued++
                is AppResult.Failure -> errors += result.error
            }
        }
        return BatchEnqueueOutcome.fromErrors(queued, errors)
    }

    suspend fun downloadMissing(): BatchEnqueueOutcome {
        var queued = 0
        val errors = mutableListOf<com.drdisagree.teledrive.core.common.AppError>()
        fileRepository.observeAvailableOfflineMissingIds().first().forEach { id ->
            when (val result = transferRepository.enqueueDownload(id)) {
                is AppResult.Success -> queued++
                is AppResult.Failure -> errors += result.error
            }
        }
        return BatchEnqueueOutcome.fromErrors(queued, errors)
    }
}
