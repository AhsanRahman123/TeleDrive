package com.drdisagree.teledrive.core.publish

import com.drdisagree.teledrive.core.common.SafeLog
import com.drdisagree.teledrive.data.local.dao.FileDao
import com.drdisagree.teledrive.data.local.entity.FileEntity
import com.drdisagree.teledrive.data.repository.FileBase
import kotlinx.coroutines.CancellationException

/**
 * vc199: the user-initiated resolution actions for a durably parked row
 * (see [FileEntity.publishParked]). Retry now and Remove live in the UI
 * layer (FileDao.unparkPublish + a scheduler kick; TrashRepository's
 * permanent delete). Replace from a local copy needs the publish
 * machinery, so it lives here: it runs the parked row through
 * [ManifestPostReplacer.replaceFromLocalCopy] — the replacer's own
 * verified-local-copy gate and the tested finishReplacement tail — and
 * seals the row exactly the way the drainer seals a publish.
 *
 * Nothing here runs automatically: this class is only invoked from the
 * file's details surface when the user taps the action.
 */
class ParkedPublishActions(
    private val fileDao: FileDao,
    private val postReplacer: ManifestPostReplacer
) {

    /**
     * Replace the parked row's dead post with a fresh manifested upload
     * of its verified local copy. Returns the replacer's outcome, or
     * null when the row does not exist or is not parked (the action is
     * only offered on parked rows; a stale tap is a no-op, never a
     * publish of a healthy row through the replace path).
     */
    suspend fun replaceFromLocalCopy(id: String): ReplacePostResult? {
        val entity = fileDao.byId(id) ?: return null
        if (!entity.publishParked) {
            SafeLog.w(
                TAG,
                "Replace-from-local-copy ignored for '${entity.name}' (${entity.id}): " +
                    "the row is not parked"
            )
            return null
        }
        return try {
            postReplacer.replaceFromLocalCopy(entity) { replaced -> sealReplaced(replaced) }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            SafeLog.e(
                TAG,
                "Replace-from-local-copy failed for '${entity.name}' (${entity.id})",
                e
            )
            ReplacePostResult.Failed
        }
    }

    /**
     * The seal [ManifestPostReplacer.replaceFromLocalCopy] hands its
     * verified replacement to: re-point the row's remote base at the
     * fresh post, reset its failure state, and clear the pending flag
     * (which also lifts the park) — guarded by the same
     * publisher-owned-fields comparison the drainer's clearIfUnchanged
     * uses, so a user edit that landed while the upload ran is never
     * sealed over. Unlike the drainer's seal this does not run inside a
     * database transaction: it is a single user action on a single row,
     * and every write is idempotent and keyed by the row id.
     */
    private suspend fun sealReplaced(replaced: FileEntity) {
        val current = fileDao.byId(replaced.id) ?: return
        if (replaced.messageId != null) {
            fileDao.setRemoteBase(replaced.id, FileBase.of(replaced).toText())
            fileDao.resetPublishFailure(replaced.id)
        }
        val unchanged = FileBase.of(current) == FileBase.of(replaced) &&
            current.contentHash == replaced.contentHash &&
            current.width == replaced.width &&
            current.height == replaced.height &&
            current.durationMs == replaced.durationMs
        if (unchanged) {
            fileDao.clearPendingPublish(replaced.id)
        } else {
            SafeLog.d(
                TAG,
                "Replace seal deferred for ${replaced.id}: a publisher-owned field " +
                    "changed while the replacement was uploading"
            )
        }
    }

    private companion object {
        const val TAG = "ParkedPublishActions"
    }
}
