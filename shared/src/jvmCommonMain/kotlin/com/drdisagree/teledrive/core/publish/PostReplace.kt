package com.drdisagree.teledrive.core.publish

import com.drdisagree.teledrive.core.transfer.OutgoingUploadLane
import com.drdisagree.teledrive.core.common.SafeLog
import com.drdisagree.teledrive.core.files.Hashing
import com.drdisagree.teledrive.core.telegram.RemoteDocument
import com.drdisagree.teledrive.core.telegram.TelegramClient
import com.drdisagree.teledrive.core.telegram.TelegramDownloadEvent
import com.drdisagree.teledrive.core.telegram.TelegramUploadEvent
import com.drdisagree.teledrive.data.local.dao.FileDao
import com.drdisagree.teledrive.data.local.entity.FileEntity
import com.drdisagree.teledrive.data.remote.telegram.ManifestCodec
import com.drdisagree.teledrive.data.remote.telegram.RemoteFileManifest
import com.drdisagree.teledrive.data.repository.FileManifestPublisher
import com.drdisagree.teledrive.domain.model.BackupState
import java.io.File
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.channels.ClosedReceiveChannelException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.produceIn
import kotlinx.coroutines.withTimeoutOrNull

/**
 * vc193 replace-post escalation: the last resort for a publish the vc192
 * heal has already proven hopeless as a caption edit.
 *
 * Proven at the Telegram level (2026-12-02 bridge probes, see MEMORY
 * "FINAL PROOF AT THE TELEGRAM LEVEL"): some manifest posts are
 * PERMANENTLY uneditable — EditMessageCaption returns 400
 * MESSAGE_ID_INVALID / "Message can't be edited" forever, from any
 * client, with full admin rights — while a genuinely FRESH upload into
 * the same chat is editable. A by-reference copy of an uneditable post
 * inherits the uneditability, so the replacement must be a real
 * re-upload of the file's bytes, never a copyDocument/forward.
 *
 * The drainer calls this ONLY on the proven pattern: the publish was
 * rejected with a healable 400, the heal verified the row's manifest post
 * present (verified in place, re-pointed, or found by caption search),
 * and the healed retry was still rejected with the same healable 400.
 * Everything else — transient errors, rate limits, timeouts, rows whose
 * posts edit fine, rows with no proven post — never reaches this class.
 *
 * Safety contract (every step ordered, every failure total):
 *  1. The file's bytes are obtained (local copy, or a download of the
 *     old post through the existing download path).
 *  2. The bytes are uploaded as a genuinely NEW post in the SAME chat
 *     (the chat the heal verified), captioned with exactly the manifest
 *     [FileManifestPublisher] would publish for the row today.
 *  3. The new post is read back and verified: its caption must decode
 *     to a manifest whose file id is this row's id.
 *  4. Only then is the row re-pointed at the new post (chat, message,
 *     remote ids) and sealed through the caller's normal publish seal.
 *  5. Only after the re-point is the old post deleted. A failed delete
 *     leaves an orphan that is logged by file name/id and never blocks
 *     the queue.
 * A failure at any step before the re-point leaves the row and the old
 * post exactly as they were; an unverified replacement post is deleted
 * again (it is provably ours — this call just created it) so the channel
 * never accumulates duplicate manifests.
 *
 * Multi-part files are OUT OF SCOPE, deliberately: the manifest rides
 * part 1's post, and that post carries part 1's BYTES (up to
 * [com.drdisagree.teledrive.core.transfer.FileParts.PART_SIZE]), not just
 * a caption. Downloads of a multi-part file resolve every part through
 * its `file_parts` row (TransferExecutor.downloadInParts), never through
 * the file row, so re-pointing only the file row — the only repoint
 * machinery that exists — and then deleting the old post would strand
 * part 1 on a deleted message and destroy the first part of the file.
 * A faithful multi-part replacement would need part 1's stored bytes
 * (a re-seal for encrypted files, or a part-sized download) plus an
 * atomic dual re-point of the file row AND the part-0 `file_parts` row;
 * neither exists today. Multi-part rows are logged by name and left
 * exactly as they were.
 */
sealed interface ReplacePostResult {
    /** Replacement verified, row re-pointed and sealed, old post deleted or orphan-logged. */
    data object Replaced : ReplacePostResult

    /** Multi-part file: escalation not applicable; the row was left untouched. */
    data object SkippedMultiPart : ReplacePostResult

    /** Some step failed before the re-point; the row and the old post are untouched. */
    data object Failed : ReplacePostResult

    /**
     * vc194 empty-caption repair only: no document post at the row's
     * address and no usable local copy — the file's bytes exist nowhere
     * the app can reach. The caller dead-letters the row (by name, counted
     * separately in the drain summary); it is never silently dropped.
     */
    data object DeadLettered : ReplacePostResult

    /**
     * vc199 empty-caption repair only: a document post IS at the row's
     * address and passed the size/name gates, but its bytes could not be
     * obtained on ANY route the verification corridor has — managed,
     * direct, and (when the zero-byte gate earned it) the clear-and-retry
     * — and no byte of it ever moved. That is the proven-terminal class
     * (the EP26 shape, reports 73–75): the caller parks the row durably
     * for a user decision instead of letting every future drain re-burn
     * the full corridor on it. Any other verification stop (a mismatch, a
     * thrown download, byte progress before a stall) stays [Failed]:
     * bytes moving, or a post that is provably a different file, are not
     * this class.
     */
    data object DownloadProducedNothing : ReplacePostResult
}

class ManifestPostReplacer(
    private val telegramClient: TelegramClient,
    private val manifestPublisher: FileManifestPublisher,
    private val manifestCodec: ManifestCodec,
    private val fileDao: FileDao
) {

    /**
     * vc196: how long the empty-caption verification download may go
     * without ANY event (neither progress nor completion) before the
     * attempt is treated as stalled and abandoned. Tests shrink it;
     * production uses [DOWNLOAD_STALL_WINDOW_MS]. A property, not a
     * constructor parameter: production DI builds this class with
     * `singleOf(::ManifestPostReplacer)`.
     */
    var downloadStallWindowMs: Long = DOWNLOAD_STALL_WINDOW_MS

    /**
     * vc197: minimum interval between verification-download progress
     * log lines (see [attemptDownload]). A property for the same DI
     * reason as [downloadStallWindowMs]; production uses
     * [DOWNLOAD_PROGRESS_LOG_INTERVAL_MS].
     */
    var downloadProgressLogIntervalMs: Long = DOWNLOAD_PROGRESS_LOG_INTERVAL_MS

    /**
     * Replaces [entity]'s manifest post in place-value: [entity] must be
     * the HEALED row (its chatId/messageId are the verified home of its
     * manifest). [seal] is the drainer's normal publish seal, invoked
     * with the re-pointed row after the re-point write and before the
     * old post is deleted, so a replaced row ends in exactly the state a
     * successful caption publish would have left it in.
     */
    suspend fun replace(
        entity: FileEntity,
        onStopReason: (String) -> Unit = {},
        seal: suspend (FileEntity) -> Unit
    ): ReplacePostResult {
        val chatId = entity.chatId ?: run {
            onStopReason(REASON_REPLACE_POST_FAILED)
            return ReplacePostResult.Failed
        }
        val messageId = entity.messageId ?: run {
            onStopReason(REASON_REPLACE_POST_FAILED)
            return ReplacePostResult.Failed
        }

        val manifest = manifestPublisher.buildManifest(entity)
        if (isMultiPartSkipped(entity, manifest, onStopReason)) {
            return ReplacePostResult.SkippedMultiPart
        }
        // Exactly the caption FileManifestPublisher.publish would write:
        // same manifest object, same codec, same encryption flag.
        val caption = manifestCodec.encode(manifest, entity.isEncrypted)

        val contentPath = obtainContent(entity, chatId, messageId) ?: run {
            SafeLog.w(
                TAG,
                "Replace-post failed for '${entity.name}' (${entity.id}): no local " +
                    "copy and the download of its post (chat $chatId, message " +
                    "$messageId) produced nothing; row and old post untouched"
            )
            onStopReason(REASON_REPLACE_POST_FAILED)
            return ReplacePostResult.Failed
        }

        val replaced = finishReplacement(
            entity = entity,
            chatId = chatId,
            contentPath = contentPath,
            caption = caption,
            oldMessageId = messageId,
            seal = seal
        )
        if (!replaced) onStopReason(REASON_REPLACE_POST_FAILED)
        return if (replaced) ReplacePostResult.Replaced else ReplacePostResult.Failed
    }

    /**
     * vc194 widened repair for the OTHER stuck family (vc193 field log,
     * teledrive-log_31): rows whose heal ends [HealResult.NotFound] —
     * at the row's own (chatId, messageId) the manifest is absent, the
     * other chat holds a stranger's manifest at that number, caption
     * search finds nothing, and the publish is rejected with "Message
     * can't be edited". The 2026-12-02 bridge diagnosis proved these are
     * content posts whose manifest caption NEVER landed (empty captions):
     * the file's BYTES should still sit at the row's address as a document
     * post with an empty/broken caption. The vc193 escalation can never
     * fire for them — its trigger requires a heal-proven manifest post —
     * so this entry point runs instead, in this exact order:
     *
     *  1. Probe the row's OWN address for a document post
     *     ([TelegramClient.probeDocumentPost] — any media post, whatever
     *     its caption; the caption is precisely what is broken here).
     *  2. A post exists there → first the vc196 eligibility gate: this
     *     corridor is only for posts whose caption does NOT decode to a
     *     manifest — a post carrying any file's decodable manifest at
     *     the row's address is refused untouched (reason
     *     [REASON_POST_CARRIES_MANIFEST]) before any download is
     *     attempted. Then verify it is this file, and proceed
     *     through the unchanged vc193 tail ([finishReplacement]): fresh
     *     upload with the current manifest, read-back verify, re-point +
     *     seal, ONLY THEN delete the old post. No caption edit is ever
     *     attempted on the old post (the log proves edits there are
     *     rejected). Verification has two paths (vc195):
     *     - HASHED row (the row carries a SHA-256): download THE POST AT
     *       THE ADDRESS (the probed document's remote id, not the row's
     *       possibly stale one) and require size AND SHA-256 to both
     *       equal the row's known size/hash — exactly the vc194 rule.
     *     - HASH-LESS row (the row carries no SHA-256 — the vc194 field
     *       log's 56 stuck rows, whose verification stopped at "the row
     *       carries no SHA-256"): the post is verified by the triple —
     *       probed size equals the row's size exactly, the probed
     *       document's file name equals the row's name exactly, and the
     *       downloaded bytes' length equals the row's size — and the
     *       SHA-256 computed over those downloaded bytes then HEALS the
     *       row: the replacement post's manifest is built from a copy of
     *       the row carrying the computed hash, and the computed hash is
     *       persisted on the row after the replacement succeeds. Any
     *       element of the triple failing leaves the row and the post
     *       exactly as they were; an unverifiable post is still never
     *       replaced.
     *  3. No post at the address, but a usable local copy exists → the
     *     same fresh upload from the local bytes, re-point, seal. There
     *     is no old post, so nothing is deleted.
     *  4. Neither → [ReplacePostResult.DeadLettered]: the caller
     *     dead-letters the row with the file named in the log and counted
     *     separately in the drain summary. Never silently dropped, never
     *     retried forever.
     *
     * Multi-part rows keep the vc193 exclusion and its by-name logging,
     * checked before any probing. Encrypted rows can only ever pass
     * step 2 by exception: their row size/hash describe the PLAINTEXT
     * (TransferExecutor hashes the source file before sealing), while the
     * post holds sealed bytes, so verification fails and the row stays
     * untouched — the safe direction; their local copy is likewise
     * unusable in step 3 for the vc193 reason (plaintext is not the
     * stored bytes). vc195: a hash-less ENCRYPTED row is stopped
     * explicitly in step 2 — the triple (address + size + name) must
     * never verify an encrypted row, because its size describes the
     * plaintext, not the sealed bytes at the address; the size step
     * already stops such rows in practice (sealed length differs), and
     * the explicit guard closes the coincidental-equal-length case.
     *
     * [onStopReason] (vc195) is invoked at each stop point with one of
     * the REASON_* constants, so the drainer can report WHY rows stopped
     * with counts; it defaults to a no-op so existing callers and tests
     * stay source-compatible.
     */
    suspend fun repairEmptyCaption(
        entity: FileEntity,
        onStopReason: (String) -> Unit = {},
        seal: suspend (FileEntity) -> Unit
    ): ReplacePostResult {
        val chatId = entity.chatId ?: run {
            onStopReason(REASON_REPLACE_POST_FAILED)
            return ReplacePostResult.Failed
        }
        val messageId = entity.messageId ?: run {
            onStopReason(REASON_REPLACE_POST_FAILED)
            return ReplacePostResult.Failed
        }

        val manifest = manifestPublisher.buildManifest(entity)
        if (isMultiPartSkipped(entity, manifest, onStopReason)) {
            return ReplacePostResult.SkippedMultiPart
        }
        // Exactly the caption FileManifestPublisher.publish would write.
        val caption = manifestCodec.encode(manifest, entity.isEncrypted)

        // Step 1: probe the row's OWN address for a document post.
        val probed = try {
            telegramClient.probeDocumentPost(chatId, messageId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            SafeLog.w(
                TAG,
                "Empty-caption probe threw for '${entity.name}' (${entity.id}) " +
                    "at chat $chatId, message $messageId; row left untouched",
                e
            )
            onStopReason(REASON_PROBE_FAILED)
            null
        }
        if (probed != null) {
            // Step 2 gate (vc196): the empty-caption corridor is only for
            // posts whose caption does NOT decode to a manifest. Until
            // vc196 eligibility was only implicit (via the heal ending
            // NotFound); a post carrying ANY file's decodable manifest at
            // the row's address is not an empty-caption post and must
            // never be replaced through this corridor.
            val probedManifest = manifestCodec.decode(probed.caption)
            if (probedManifest != null) {
                SafeLog.w(
                    TAG,
                    "Empty-caption repair refused for '${entity.name}' (${entity.id}): " +
                        "the post at chat $chatId, message $messageId carries a " +
                        "decodable manifest for file ${probedManifest.fileId}; this " +
                        "corridor only replaces posts whose caption carries no " +
                        "manifest — row and post untouched, nothing downloaded"
                )
                onStopReason(REASON_POST_CARRIES_MANIFEST)
                return ReplacePostResult.Failed
            }
            // Step 2: verify the bytes at the address before anything moves.
            val verified = when (
                val verification = verifyProbedPost(entity, probed, chatId, messageId, onStopReason)
            ) {
                is VerifyOutcome.Verified -> verification.post
                // vc199: the post's bytes could not be obtained on any
                // route and no byte ever moved — the proven-terminal
                // class; the caller parks the row for a user decision.
                VerifyOutcome.ProducedNothing -> return ReplacePostResult.DownloadProducedNothing
                VerifyOutcome.Failed -> return ReplacePostResult.Failed
            }
            // vc195 hash-less heal: when verification computed the file's
            // hash from the downloaded bytes, the replacement post's
            // manifest/caption must be rebuilt from the healed copy so
            // the sealed manifest carries that hash, and the healed copy
            // is what finishReplacement re-points and seals. The hashed
            // path (computedHash == null) keeps the top-built caption and
            // the original entity, unchanged from vc194.
            val computedHash = verified.computedHash
            val effectiveEntity = if (computedHash != null) {
                entity.copy(contentHash = computedHash)
            } else {
                entity
            }
            val effectiveCaption = if (computedHash != null) {
                manifestCodec.encode(
                    manifestPublisher.buildManifest(effectiveEntity),
                    entity.isEncrypted
                )
            } else {
                caption
            }
            // The drainer's seal compares the row's contentHash against
            // the sealed entity's (publisher-owned fields): persisting
            // the computed hash just before the real seal runs keeps that
            // comparison from vetoing the clear as a concurrent change.
            // This write is best-effort here — the authoritative persist
            // after finishReplacement below retries it, guarded.
            val effectiveSeal: suspend (FileEntity) -> Unit = if (computedHash != null) {
                { replaced ->
                    try {
                        fileDao.setContentHash(entity.id, computedHash)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        SafeLog.w(
                            TAG,
                            "Empty-caption hash heal for '${entity.name}' (${entity.id}): " +
                                "persisting the computed SHA-256 before the seal failed; " +
                                "the post-replacement persist will retry it",
                            e
                        )
                    }
                    seal(replaced)
                }
            } else {
                seal
            }
            val replaced = finishReplacement(
                entity = effectiveEntity,
                chatId = chatId,
                contentPath = verified.path,
                caption = effectiveCaption,
                oldMessageId = messageId,
                seal = effectiveSeal
            )
            if (!replaced) {
                onStopReason(REASON_REPLACE_POST_FAILED)
                return ReplacePostResult.Failed
            }
            if (computedHash != null) {
                // Placement: AFTER finishReplacement succeeds, so the hash
                // is only written to the row once the replacement post —
                // whose manifest already carries this hash — is verified,
                // the row is re-pointed and the seal has run. Guarded: a
                // failed row write must not un-seal anything (the manifest
                // on the new post is the durable copy of the hash; the row
                // write is retried by the next drain's normal paths).
                try {
                    fileDao.setContentHash(entity.id, computedHash)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    SafeLog.w(
                        TAG,
                        "Empty-caption hash heal for '${entity.name}' (${entity.id}): " +
                            "the replacement succeeded and its manifest carries the " +
                            "computed SHA-256, but persisting that hash on the row " +
                            "failed; the row keeps no hash and nothing is un-sealed",
                        e
                    )
                }
            }
            return ReplacePostResult.Replaced
        }

        // Step 3: no post at the address — a usable local copy is the
        // only remaining source of this file's bytes.
        val localPath = verifiedLocalCopy(entity)
        if (localPath != null) {
            SafeLog.w(
                TAG,
                "Empty-caption repair for '${entity.name}' (${entity.id}): no " +
                    "document post at chat $chatId, message $messageId; " +
                    "uploading a fresh post from the local copy"
            )
            val replaced = finishReplacement(
                entity = entity,
                chatId = chatId,
                contentPath = localPath,
                caption = caption,
                oldMessageId = null,
                seal = seal
            )
            if (!replaced) onStopReason(REASON_REPLACE_POST_FAILED)
            return if (replaced) ReplacePostResult.Replaced else ReplacePostResult.Failed
        }

        // Step 4: the bytes exist nowhere the app can reach.
        SafeLog.w(
            TAG,
            "Empty-caption repair dead-lettered '${entity.name}' (${entity.id}): " +
                "no document post at its address (chat $chatId, message " +
                "$messageId) and no usable local copy; the file's bytes exist " +
                "nowhere the app can reach — row dead-lettered by name, " +
                "not dropped, not retried"
        )
        return ReplacePostResult.DeadLettered
    }

    /**
     * vc199 user action "Replace from a local copy": the parked row's
     * local copy is re-uploaded as a fresh manifested post through the
     * exact [finishReplacement] machinery [replace] and
     * [repairEmptyCaption] already use — upload, read-back caption
     * verification, re-point, seal, and only then delete the old post
     * (here: the dead one the park was judging). No new upload machinery.
     *
     * The local copy must pass the same strict verification as the
     * repair corridor's step 3 ([verifiedLocalCopy]: unencrypted only,
     * present on disk, and size + SHA-256 matching when the row carries
     * a hash) — a copy that is not provably this file never reaches an
     * upload. Any other stop is [ReplacePostResult.Failed] with the row
     * untouched and still parked; the user keeps the Retry now / Remove
     * options.
     */
    suspend fun replaceFromLocalCopy(
        entity: FileEntity,
        onStopReason: (String) -> Unit = {},
        seal: suspend (FileEntity) -> Unit
    ): ReplacePostResult {
        try {
            val chatId = entity.chatId
            if (chatId == null) {
                SafeLog.w(
                    TAG,
                    "Replace-from-local-copy refused for '${entity.name}' (${entity.id}): " +
                        "the row has no Telegram chat address to publish into"
                )
                onStopReason(REASON_REPLACE_POST_FAILED)
                return ReplacePostResult.Failed
            }
            val manifest = manifestPublisher.buildManifest(entity)
            if (isMultiPartSkipped(entity, manifest, onStopReason)) {
                return ReplacePostResult.SkippedMultiPart
            }
            val localPath = verifiedLocalCopy(entity)
            if (localPath == null) {
                SafeLog.w(
                    TAG,
                    "Replace-from-local-copy failed for '${entity.name}' (${entity.id}): " +
                        "no verified local copy exists (unencrypted, present, and " +
                        "size/hash-matching) — row and post untouched, row stays parked"
                )
                onStopReason(REASON_REPLACE_POST_FAILED)
                return ReplacePostResult.Failed
            }
            // Exactly the caption FileManifestPublisher.publish would
            // write: same manifest object, same codec, same flag.
            val caption = manifestCodec.encode(manifest, entity.isEncrypted)
            val replaced = finishReplacement(
                entity = entity,
                chatId = chatId,
                contentPath = localPath,
                caption = caption,
                oldMessageId = entity.messageId,
                seal = seal
            )
            if (!replaced) onStopReason(REASON_REPLACE_POST_FAILED)
            return if (replaced) ReplacePostResult.Replaced else ReplacePostResult.Failed
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            SafeLog.e(TAG, "Replace-from-local-copy failed for '${entity.name}' (${entity.id})", e)
            onStopReason(REASON_REPLACE_POST_FAILED)
            return ReplacePostResult.Failed
        }
    }

    /**
     * The vc193 multi-part exclusion, shared by [replace] and
     * [repairEmptyCaption]: the publisher's own part computation decides,
     * and the skip is logged by file name/id. Returns true when the row
     * is multi-part and must be left exactly as it was.
     */
    private fun isMultiPartSkipped(
        entity: FileEntity,
        manifest: RemoteFileManifest,
        onStopReason: (String) -> Unit = {}
    ): Boolean {
        if (!manifest.isPart) return false
        onStopReason(REASON_MULTI_PART_SKIPPED)
        SafeLog.w(
            TAG,
            "Replace-post skipped for '${entity.name}' (${entity.id}): multi-part " +
                "file (partCount=${manifest.partCount}) — the manifest post carries " +
                "part 1's bytes and downloads resolve parts through file_parts, so " +
                "a file-row-only replacement would strand part 1; row left untouched"
        )
        return true
    }

    /** A probed post that passed verification: the verified bytes to carry, plus the healed hash. */
    private data class VerifiedProbedPost(
        val path: String,
        /** vc195: the SHA-256 computed from the downloaded bytes for a hash-less row; null on the hashed path. */
        val computedHash: String?
    )

    /**
     * vc199: [verifyProbedPost]'s verdict, split so the caller can tell
     * the one proven-terminal stop from every other stop without reading
     * stop-reason strings (a thrown download records the same
     * REASON_DOWNLOAD_FAILED as a produced-nothing one, so the reason
     * channel cannot carry this distinction).
     */
    private sealed interface VerifyOutcome {
        /** The post is this file; [post] carries the verified bytes. */
        data class Verified(val post: VerifiedProbedPost) : VerifyOutcome

        /**
         * The verification download produced nothing AND no byte of the
         * post ever moved on any route — the terminal class the caller
         * reports as [ReplacePostResult.DownloadProducedNothing].
         */
        data object ProducedNothing : VerifyOutcome

        /** Every other stop: a mismatch, a refusal, a thrown download. */
        data object Failed : VerifyOutcome
    }

    /**
     * Step 2 of [repairEmptyCaption]: proves the post actually sitting at
     * the row's address is this file. The size check runs FIRST for both
     * paths (probed size must equal the row's size exactly). Then:
     * - HASHED row: download the post at the address and require the
     *   downloaded bytes' length to equal the row's size AND their
     *   SHA-256 to equal the row's content hash — the vc194 rule,
     *   unchanged, with no name check added.
     * - HASH-LESS row (vc195): require the probed document's file name to
     *   equal the row's name exactly (checked BEFORE any download),
     *   download the post, require the downloaded length to equal the
     *   row's size, and compute the SHA-256 of the downloaded bytes —
     *   that computed hash becomes the file's hash (the caller seals it
     *   into the replacement manifest and persists it on the row). An
     *   encrypted hash-less row is stopped explicitly: its row size
     *   describes the plaintext, not the sealed bytes at the address, so
     *   address+size+name must never verify it.
     * Any mismatch (or a failed download) returns null with the reason
     * logged by file name and reported through [onStopReason]; the row
     * and the post stay untouched. On success returns the downloaded
     * file's path: those verified bytes are what the replacement post
     * will carry.
     *
     * vc196: the download itself is stall-bounded with one direct-path
     * fallback (see [downloadForVerification]) — a download that goes
     * silent (no event, no completion, no throw: the vc195 EP26 shape)
     * is abandoned instead of hanging this verification, and with it
     * the whole drain, forever.
     */
    private suspend fun verifyProbedPost(
        entity: FileEntity,
        probed: RemoteDocument,
        chatId: Long,
        messageId: Long,
        onStopReason: (String) -> Unit = {}
    ): VerifyOutcome {
        if (probed.sizeBytes != entity.sizeBytes) {
            SafeLog.w(
                TAG,
                "Empty-caption verification failed for '${entity.name}' " +
                    "(${entity.id}): the post at chat $chatId, message " +
                    "$messageId is ${probed.sizeBytes} bytes, the row expects " +
                    "${entity.sizeBytes}; not this file — row and post untouched"
            )
            onStopReason(REASON_SIZE_MISMATCH)
            return VerifyOutcome.Failed
        }
        val expectedHash = entity.contentHash
        if (expectedHash == null) {
            // vc195 hash-less path: the triple replaces the vc194 hard stop.
            if (entity.isEncrypted) {
                SafeLog.w(
                    TAG,
                    "Empty-caption verification failed for '${entity.name}' " +
                        "(${entity.id}): the row is encrypted and carries no " +
                        "SHA-256; its size describes the plaintext, not the " +
                        "sealed bytes at chat $chatId, message $messageId, so " +
                        "address+size+name can never verify it — row and post untouched"
                )
                onStopReason(REASON_ENCRYPTED_HASHLESS)
                return VerifyOutcome.Failed
            }
            if (probed.fileName.isBlank() || probed.fileName != entity.name) {
                SafeLog.w(
                    TAG,
                    "Empty-caption verification failed for '${entity.name}' " +
                        "(${entity.id}): the post at chat $chatId, message " +
                        "$messageId is named '${probed.fileName}', the row's " +
                        "name is '${entity.name}'; not this file — row and " +
                        "post untouched, nothing downloaded"
                )
                onStopReason(REASON_NAME_MISMATCH)
                return VerifyOutcome.Failed
            }
        }
        // vc199: whether the download's produced-nothing was the
        // no-byte-ever-moved class (see VerificationDownload.ProducedNothing).
        var producedNothingNoBytes = false
        val downloadedPath = when (
            val download = downloadForVerification(entity, probed, chatId, messageId, onStopReason)
        ) {
            is VerificationDownload.Downloaded -> download.path
            // Already logged and reported by the download helper; the
            // row and the post stay untouched, exactly as a throw did.
            VerificationDownload.HandledFailure -> return VerifyOutcome.Failed
            // Nothing arrived: the "produced nothing" handling below
            // logs and reports it, unchanged from vc194/vc195.
            is VerificationDownload.ProducedNothing -> {
                producedNothingNoBytes = download.noBytesEverMoved
                null
            }
        }
        val downloaded = downloadedPath?.let { File(it) }?.takeIf { it.isFile } ?: run {
            SafeLog.w(
                TAG,
                "Empty-caption verification failed for '${entity.name}' " +
                    "(${entity.id}): downloading the post at chat $chatId, " +
                    "message $messageId produced nothing; row and post untouched"
            )
            onStopReason(REASON_DOWNLOAD_FAILED)
            return if (producedNothingNoBytes) {
                VerifyOutcome.ProducedNothing
            } else {
                VerifyOutcome.Failed
            }
        }
        if (downloaded.length() != entity.sizeBytes) {
            SafeLog.w(
                TAG,
                "Empty-caption verification failed for '${entity.name}' " +
                    "(${entity.id}): downloaded ${downloaded.length()} bytes " +
                    "from chat $chatId, message $messageId, the row expects " +
                    "${entity.sizeBytes}; row and post untouched"
            )
            onStopReason(REASON_DOWNLOADED_LENGTH_MISMATCH)
            return VerifyOutcome.Failed
        }
        if (expectedHash != null) {
            val actualHash = Hashing.sha256(downloaded)
            if (actualHash == null || !actualHash.equals(expectedHash, ignoreCase = true)) {
                SafeLog.w(
                    TAG,
                    "Empty-caption verification failed for '${entity.name}' " +
                        "(${entity.id}): SHA-256 of the post at chat $chatId, " +
                        "message $messageId does not match the row's hash; not " +
                        "this file — row and post untouched"
                )
                onStopReason(REASON_HASH_MISMATCH)
                return VerifyOutcome.Failed
            }
            SafeLog.w(
                TAG,
                "Empty-caption verification passed for '${entity.name}' (${entity.id}): " +
                    "the post at chat $chatId, message $messageId matches the row's " +
                    "size and SHA-256; replacing it with a manifested fresh post"
            )
            return VerifyOutcome.Verified(
                VerifiedProbedPost(downloaded.absolutePath, computedHash = null)
            )
        }
        // Hash-less path, triple complete: the computed hash heals the row.
        val computedHash = Hashing.sha256(downloaded) ?: run {
            SafeLog.w(
                TAG,
                "Empty-caption verification failed for '${entity.name}' " +
                    "(${entity.id}): could not compute a SHA-256 for the " +
                    "downloaded post at chat $chatId, message $messageId; " +
                    "row and post untouched"
            )
            onStopReason(REASON_HASH_COMPUTATION_FAILED)
            return VerifyOutcome.Failed
        }
        SafeLog.w(
            TAG,
            "Empty-caption hash heal for '${entity.name}' (${entity.id}): the row " +
                "carried no SHA-256; the post at chat $chatId, message $messageId " +
                "matched by address, size (${entity.sizeBytes} bytes) and name " +
                "('${entity.name}'); computed SHA-256 $computedHash from the " +
                "downloaded bytes — it will be sealed into the replacement " +
                "manifest and persisted on the row"
        )
        return VerifyOutcome.Verified(
            VerifiedProbedPost(downloaded.absolutePath, computedHash = computedHash)
        )
    }

    /** The outcome of the vc196 stall-bounded verification download (see [downloadForVerification]). */
    private sealed interface VerificationDownload {
        /** The download completed; [path] is the downloaded file. */
        data class Downloaded(val path: String) : VerificationDownload

        /**
         * The download failed in a way that is already fully logged and
         * reported through onStopReason; the caller just returns null.
         */
        data object HandledFailure : VerificationDownload

        /**
         * The download produced nothing usable; the caller runs its
         * long-standing "produced nothing" handling (log + reason + null).
         * vc199: [noBytesEverMoved] is true only when every attempt the
         * corridor ran ended with a highest downloaded size of at most 0
         * — no byte of the post ever moved on any route. That precision
         * is what separates the proven-terminal class (park) from a
         * download that was merely interrupted after real progress.
         */
        data class ProducedNothing(val noBytesEverMoved: Boolean) : VerificationDownload
    }

    /** One stall-bounded download attempt's outcome (see [attemptDownload]). */
    private sealed interface DownloadAttempt {
        /** The flow emitted Completed with the downloaded file's [path]. */
        data class Completed(val path: String) : DownloadAttempt

        /**
         * No byte progress (vc197: strictly increasing downloaded size)
         * within the stall window. [highestBytes] is the highest
         * downloaded size seen in this attempt: exactly 0 when a
         * Progress event reported 0 and no byte ever followed (the
         * vc198 clear-and-retry gate's shape), -1 when no event ever
         * arrived.
         */
        data class Stalled(val highestBytes: Long) : DownloadAttempt

        /** The flow threw; the throw is already logged. */
        data object Threw : DownloadAttempt

        /**
         * The flow ended without ever emitting a Completed event.
         * [highestBytes] is the highest downloaded size seen before it
         * ended (-1 when no event ever arrived): vc199 keys the durable
         * park on "no byte ever moved", so this outcome must carry it
         * just like [Stalled] does.
         */
        data class EndedWithoutCompletion(val highestBytes: Long) : DownloadAttempt
    }

    /**
     * vc196: the verification download for [verifyProbedPost], bounded
     * against the EP26 stall (vc195 field log teledrive-log_5_t74c.txt).
     * The managed-queue download of that post starts — the TdLib log
     * shows the download resolved from the source message — and then
     * never emits another event: no Completed, no error, no traffic,
     * because no UpdateFile for the downloads-list entry ever arrives.
     * vc195 collected that flow with no timeout, so the drain job hung
     * forever and no drain containing the file ever finished.
     *
     * Attempt 1 is the existing managed call (chat + message given).
     * ONLY a stall — never a hard failure — earns attempt 2: the direct
     * path (no chat/message), whose TdLib client branch drives
     * DownloadFile with its own resumer loop instead of waiting on the
     * managed queue. Attempt 2 keeps the exact pre-vc196 failure
     * semantics: a throw is logged as before and reported as
     * [REASON_DOWNLOAD_FAILED]; a flow that ends with nothing hands
     * back [VerificationDownload.ProducedNothing] so the caller's
     * existing "produced nothing" handling logs, reports and returns
     * null.
     *
     * vc198: the vc197 device run (teledrive-log_10/11) proved EP26's
     * post downloads ZERO bytes on BOTH routes — the stall is not a
     * slow download, the file's TDLib download state never starts
     * moving, and it survives drains and app restarts because the
     * managed path only ever re-attaches to the same entry (report 73
     * §1). So when BOTH attempts have stalled AND the highest
     * downloaded size seen on each is exactly 0 bytes (a Progress
     * event reported 0 and no byte ever followed — no partial copy
     * exists anywhere, so nothing of value can be lost) — the file's
     * local download state is cleared ONCE through the client's
     * existing source-aware clear
     * ([com.drdisagree.teledrive.core.telegram.TelegramClient.removeManagedDownload]:
     * RemoveFileFromDownloads + DeleteFile, verified by a GetFile
     * re-check) and the managed download is retried ONCE from the
     * clean entry. The clear touches only TDLib's local state for
     * this one file — never the remote post, never the row, never
     * any other file. ANY byte progress on either route forbids the
     * clear entirely (a stalled-after-progress download is resumable
     * and its partial copy is valuable). A clear that itself fails
     * is logged and falls through to the same ProducedNothing outcome
     * as a plain double stall — no new failure mode. The retry's
     * outcome is final and maps exactly like attempt 2's.
     */
    private suspend fun downloadForVerification(
        entity: FileEntity,
        probed: RemoteDocument,
        chatId: Long,
        messageId: Long,
        onStopReason: (String) -> Unit
    ): VerificationDownload {
        val managedHighestBytes: Long
        when (val managed = attemptDownload(entity, probed.remoteFileId, chatId, messageId)) {
            is DownloadAttempt.Completed -> return VerificationDownload.Downloaded(managed.path)
            DownloadAttempt.Threw -> {
                onStopReason(REASON_DOWNLOAD_FAILED)
                return VerificationDownload.HandledFailure
            }
            is DownloadAttempt.EndedWithoutCompletion -> return VerificationDownload.ProducedNothing(
                noBytesEverMoved = managed.highestBytes <= 0
            )
            is DownloadAttempt.Stalled -> managedHighestBytes = managed.highestBytes
        }
        SafeLog.w(
            TAG,
            "Empty-caption verification download for '${entity.name}' (${entity.id}): " +
                "the managed download of the post at chat $chatId, message $messageId " +
                "stalled with no progress for $downloadStallWindowMs ms; trying the " +
                "direct download path"
        )
        val directHighestBytes: Long
        when (val direct = attemptDownload(entity, probed.remoteFileId, null, null)) {
            is DownloadAttempt.Completed -> return VerificationDownload.Downloaded(direct.path)
            DownloadAttempt.Threw -> {
                onStopReason(REASON_DOWNLOAD_FAILED)
                return VerificationDownload.HandledFailure
            }
            is DownloadAttempt.EndedWithoutCompletion -> return VerificationDownload.ProducedNothing(
                noBytesEverMoved = managedHighestBytes <= 0 && direct.highestBytes <= 0
            )
            is DownloadAttempt.Stalled -> directHighestBytes = direct.highestBytes
        }
        // vc198 clear-and-retry gate: BOTH routes stalled (the only
        // way to reach here) AND the highest size seen on EACH is
        // exactly 0 bytes — a Progress event reported 0 and no byte
        // ever followed (the vc197 device shape: "0 of 143168804
        // bytes" on both routes). Any byte progress at all keeps
        // vc197 behaviour exactly (that partial copy is resumable),
        // and so does an attempt that never emitted anything
        // (highest -1: the download never even reported an attach,
        // a different unknown than a proven zero-byte wedge) — no
        // clear, no retry, the plain ProducedNothing outcome.
        if (managedHighestBytes != 0L || directHighestBytes != 0L) {
            return VerificationDownload.ProducedNothing(
                noBytesEverMoved = managedHighestBytes <= 0 && directHighestBytes <= 0
            )
        }
        SafeLog.w(
            TAG,
            "Empty-caption verification download for '${entity.name}' (${entity.id}): " +
                "both download routes stalled with 0 bytes downloaded for the post " +
                "at chat $chatId, message $messageId; clearing that file's local " +
                "download state once and retrying the managed download"
        )
        val cleared = try {
            telegramClient.removeManagedDownload(probed.remoteFileId, chatId, messageId)
            true
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            SafeLog.w(
                TAG,
                "Empty-caption verification download for '${entity.name}' (${entity.id}): " +
                    "clearing the local download state of the post at chat $chatId, " +
                    "message $messageId failed; giving up without a retry",
                e
            )
            false
        }
        // The gate above already proved both routes sat at exactly 0
        // bytes, so a failed clear is still the no-byte-ever-moved class.
        if (!cleared) return VerificationDownload.ProducedNothing(noBytesEverMoved = true)
        SafeLog.d(
            TAG,
            "Empty-caption verification download for '${entity.name}' (${entity.id}): " +
                "local download state cleared for the post at chat $chatId, message " +
                "$messageId; retrying the managed download once"
        )
        return when (val retry = attemptDownload(entity, probed.remoteFileId, chatId, messageId)) {
            is DownloadAttempt.Completed -> VerificationDownload.Downloaded(retry.path)
            DownloadAttempt.Threw -> {
                onStopReason(REASON_DOWNLOAD_FAILED)
                VerificationDownload.HandledFailure
            }
            is DownloadAttempt.EndedWithoutCompletion -> VerificationDownload.ProducedNothing(
                noBytesEverMoved = retry.highestBytes <= 0
            )
            is DownloadAttempt.Stalled -> VerificationDownload.ProducedNothing(
                noBytesEverMoved = retry.highestBytes <= 0
            )
        }
    }

    /**
     * One download attempt watched for stalls: the flow's events are
     * received one at a time through a channel.
     *
     * vc196 bounded each receive by [downloadStallWindowMs], so ANY
     * event restarted the window. The vc196 device run
     * (teledrive-log_8_a5ql.txt) proved that defeats the watchdog on
     * the direct path: TdLibTelegramClient's direct branch re-issues
     * DownloadFile from a 15 s resumer whenever the file is not
     * actively downloading, and each re-issue / GetFile cycle can
     * produce an UpdateFile that the client forwards as a Progress
     * event even when no new bytes arrived — so a wedged direct
     * download emitted Progress traffic for 7+ minutes, the window
     * restarted forever, and no outcome was ever recorded.
     *
     * vc197: the window is a BYTE-progress window. It restarts only
     * when a Progress event's transferredBytes is strictly greater
     * than the highest size seen so far in this attempt; events with
     * an equal or smaller size are consumed without extending the
     * deadline, which is computed from the last byte-progress moment
     * rather than from the last event. A silent flow behaves exactly
     * as in vc196. A flow that throws is [DownloadAttempt.Threw]
     * (logged here, with the pre-vc196 message); a flow that ends
     * without a Completed event is
     * [DownloadAttempt.EndedWithoutCompletion].
     *
     * Byte progress is also logged (throttled by
     * [downloadProgressLogIntervalMs]) so a device log can tell
     * "slow but moving" from "wedged at N bytes" — vc196 logged no
     * progress at all, which made its direct attempt undiagnosable.
     */
    private suspend fun attemptDownload(
        entity: FileEntity,
        remoteFileId: String,
        chatId: Long?,
        messageId: Long?
    ): DownloadAttempt = coroutineScope {
        val route = if (chatId != null && messageId != null) "managed" else "direct"
        // vc198: log the attach-time file state once per attempt — the
        // state report 73 §1 showed the client resolves at attach and
        // then discards (active? completed? prefix size?), which is
        // exactly what distinguishes a wedged downloads-list entry
        // from a live one in a device log.
        logDownloadAttachState(entity, remoteFileId, chatId, messageId, route)
        val events = telegramClient.downloadDocument(
            remoteFileId = remoteFileId,
            chatId = chatId,
            messageId = messageId
        ).produceIn(this)
        var outcome: DownloadAttempt = DownloadAttempt.EndedWithoutCompletion(-1)
        // vc199: hoisted out of the try so the ended-without-completion
        // outcome can carry it (see DownloadAttempt.EndedWithoutCompletion).
        var highestBytes = -1L
        try {
            var totalBytes = 0L
            var lastByteProgressAtMs = System.currentTimeMillis()
            var lastProgressLogAtMs = 0L
            var awaitingEvent = true
            while (awaitingEvent) {
                val remainingMs = downloadStallWindowMs -
                    (System.currentTimeMillis() - lastByteProgressAtMs)
                if (remainingMs <= 0) {
                    outcome = DownloadAttempt.Stalled(highestBytes)
                    awaitingEvent = false
                    continue
                }
                val event = withTimeoutOrNull(remainingMs) { events.receive() }
                when {
                    event == null -> {
                        outcome = DownloadAttempt.Stalled(highestBytes)
                        awaitingEvent = false
                    }
                    event is TelegramDownloadEvent.Completed -> {
                        outcome = DownloadAttempt.Completed(event.localPath)
                        awaitingEvent = false
                    }
                    event is TelegramDownloadEvent.Progress -> {
                        if (event.totalBytes > 0) totalBytes = event.totalBytes
                        if (event.transferredBytes > highestBytes) {
                            // Real byte progress: the ONLY event that
                            // restarts the stall window.
                            highestBytes = event.transferredBytes
                            val nowMs = System.currentTimeMillis()
                            lastByteProgressAtMs = nowMs
                            if (nowMs - lastProgressLogAtMs >= downloadProgressLogIntervalMs) {
                                lastProgressLogAtMs = nowMs
                                SafeLog.d(
                                    TAG,
                                    "Empty-caption verification download progress for " +
                                        "'${entity.name}' (${entity.id}): $highestBytes of " +
                                        "$totalBytes bytes via the $route path"
                                )
                            }
                        }
                        // Equal/smaller size: resumer-poke traffic, not
                        // progress — the deadline above is unchanged.
                    }
                    else -> Unit
                }
            }
            if (outcome is DownloadAttempt.Stalled) {
                SafeLog.w(
                    TAG,
                    "Empty-caption verification download for '${entity.name}' " +
                        "(${entity.id}): no byte progress for $downloadStallWindowMs ms " +
                        "via the $route path; last downloaded size $highestBytes of " +
                        "$totalBytes bytes"
                )
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: ClosedReceiveChannelException) {
            outcome = DownloadAttempt.EndedWithoutCompletion(highestBytes)
        } catch (e: Exception) {
            SafeLog.w(
                TAG,
                "Empty-caption download threw for '${entity.name}' (${entity.id})",
                e
            )
            outcome = DownloadAttempt.Threw
        } finally {
            events.cancel()
        }
        outcome
    }

    /**
     * vc198 (report 73 §1/§5 option 3): logs the file state the client
     * resolves when a verification-download attempt attaches — whether
     * TDLib considers the file actively downloading or completed, how
     * much of its prefix it already holds, and whether a local path is
     * present. The TDLib file id and the remote file id are logged
     * too: the library holds several same-name duplicate posts of the
     * same file (EP26 has at least two), and a device log can then
     * establish whether two posts resolve to the SAME TDLib file —
     * i.e. whether the wedge is shared across duplicates or is
     * per-post. Resolved the same way the attempt itself resolves
     * (source-aware for the managed route, by remote id for the
     * direct route), once per attempt. Purely diagnostic: a resolve
     * failure is logged and the attempt proceeds exactly as before —
     * this line can never change an attempt's outcome.
     */
    private suspend fun logDownloadAttachState(
        entity: FileEntity,
        remoteFileId: String,
        chatId: Long?,
        messageId: Long?,
        route: String
    ) {
        val info = try {
            telegramClient.resolveFile(remoteFileId, chatId, messageId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            SafeLog.w(
                TAG,
                "Empty-caption verification download attach state for '${entity.name}' " +
                    "(${entity.id}) via the $route path could not be read: ${e.message}"
            )
            return
        }
        SafeLog.d(
            TAG,
            "Empty-caption verification download attach state for '${entity.name}' " +
                "(${entity.id}) via the $route path: fileId=${info.fileId}, " +
                "remoteFileId=$remoteFileId, sizeBytes=${info.sizeBytes}, " +
                "isDownloadingActive=${info.isDownloadingActive}, " +
                "isDownloadingCompleted=${info.isDownloadingCompleted}, " +
                "downloadedPrefixSize=${info.downloadedPrefixSize}, " +
                "downloadOffset=${info.downloadOffset}, " +
                "localPathPresent=${!info.localPath.isNullOrEmpty()}, " +
                "canBeDeleted=${info.canBeDeleted}"
        )
    }

    /**
     * Step 3 of [repairEmptyCaption]: the local copy is usable only when
     * it can stand in for the file's stored bytes — the file is
     * unencrypted (an encrypted file's local copy is plaintext, never the
     * stored bytes: the vc193 rule) and the file exists on disk. When the
     * row carries a hash, the copy must also match size AND hash: a local
     * file that is not this file's bytes is no copy at all, and uploading
     * it under this file's manifest would corrupt the file's identity.
     */
    private fun verifiedLocalCopy(entity: FileEntity): String? {
        if (entity.isEncrypted) return null
        val localPath = entity.localPath ?: return null
        val file = File(localPath)
        if (!file.isFile) return null
        val expectedHash = entity.contentHash ?: return localPath
        if (file.length() == entity.sizeBytes &&
            Hashing.sha256(file)?.equals(expectedHash, ignoreCase = true) == true
        ) {
            return localPath
        }
        SafeLog.w(
            TAG,
            "Empty-caption repair for '${entity.name}' (${entity.id}): the " +
                "local copy at $localPath does not match the row's size/hash; " +
                "not uploading unverified bytes under this file's manifest"
        )
        return null
    }

    /**
     * The vc193 replace-post tail, shared unchanged by [replace] and
     * [repairEmptyCaption]: upload [contentPath] as a genuinely fresh post
     * in [chatId] carrying [caption], read it back and verify its caption
     * decodes to this row's file id, re-point the row and [seal] it, and
     * only then delete the old post ([oldMessageId], when there is one —
     * the empty-caption local-upload path has no post at the old address,
     * so nothing is deleted there). Returns true only when the row is
     * sealed on the verified new post. Any failure before the re-point
     * leaves the row and the old post exactly as they were; an unverified
     * replacement is deleted again (it is provably ours).
     */
    private suspend fun finishReplacement(
        entity: FileEntity,
        chatId: Long,
        contentPath: String,
        caption: String,
        oldMessageId: Long?,
        seal: suspend (FileEntity) -> Unit
    ): Boolean {
        val uploaded = uploadReplacement(entity, chatId, contentPath, caption) ?: run {
            SafeLog.w(
                TAG,
                "Replace-post failed for '${entity.name}' (${entity.id}): the " +
                    "replacement upload into chat $chatId did not complete; row " +
                    "and old address (message $oldMessageId) untouched"
            )
            return false
        }

        // Read the new post back and verify BEFORE anything moves: the
        // caption must decode to THIS file's manifest. The upload event
        // alone proves nothing about what Telegram stored.
        val readBack = try {
            telegramClient.getDocument(uploaded.chatId, uploaded.messageId)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            SafeLog.w(
                TAG,
                "Replace-post verification read-back threw for '${entity.name}' " +
                    "(${entity.id}) at new message ${uploaded.messageId}",
                e
            )
            null
        }
        val verifiedFileId = readBack?.let { manifestCodec.decode(it.caption)?.fileId }
        if (readBack == null || verifiedFileId != entity.id) {
            SafeLog.w(
                TAG,
                "Replace-post verification failed for '${entity.name}' (${entity.id}): " +
                    "new post ${uploaded.messageId} in chat ${uploaded.chatId} read " +
                    "back as ${verifiedFileId ?: "no decodable manifest"}; deleting " +
                    "the unverified replacement, row and old post (message " +
                    "$oldMessageId) untouched"
            )
            // The replacement is provably ours (this call created it) and
            // it is unverified: never leave a duplicate manifest behind.
            runCatching {
                telegramClient.deleteMessages(uploaded.chatId, listOf(uploaded.messageId))
            }.onFailure {
                SafeLog.w(
                    TAG,
                    "Replace-post cleanup failed for '${entity.name}' (${entity.id}): " +
                        "unverified replacement at chat ${uploaded.chatId}, message " +
                        "${uploaded.messageId} could not be deleted",
                    it
                )
            }
            return false
        }

        // Verified: re-point the row at the new post (chat, message and
        // remote ids move together, exactly as an upload completion
        // writes them), then seal it like a successful publish.
        fileDao.setRemoteMapping(
            id = entity.id,
            chatId = uploaded.chatId,
            messageId = uploaded.messageId,
            remoteFileId = uploaded.remoteFileId,
            remoteUniqueId = uploaded.uniqueFileId,
            state = BackupState.BACKED_UP,
            iconFileId = null,
            modifiedAt = 0
        )
        val replaced = entity.copy(
            chatId = uploaded.chatId,
            messageId = uploaded.messageId,
            remoteFileId = uploaded.remoteFileId,
            remoteUniqueId = uploaded.uniqueFileId
        )
        seal(replaced)

        if (oldMessageId == null) {
            // The empty-caption local-upload path: no post existed at the
            // old address, so there is nothing to delete — the row simply
            // gains its first manifested post.
            SafeLog.w(
                TAG,
                "Replace-post succeeded for '${entity.name}' (${entity.id}): fresh " +
                    "post at chat $chatId, message ${uploaded.messageId} uploaded " +
                    "from the local copy and verified; no post existed at the " +
                    "old address, nothing to delete"
            )
            return true
        }

        // ONLY NOW may the old post go. If the delete fails the row is
        // already safe on the new post: log the orphan by name/id and
        // let the drain continue — an orphan costs channel space, a
        // blocked queue costs every file behind this one.
        try {
            telegramClient.deleteMessages(chatId, listOf(oldMessageId))
            SafeLog.w(
                TAG,
                "Replace-post succeeded for '${entity.name}' (${entity.id}): old post " +
                    "at chat $chatId, message $oldMessageId replaced by verified new " +
                    "post at message ${uploaded.messageId}; old post deleted"
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            SafeLog.w(
                TAG,
                "Replace-post orphan for '${entity.name}' (${entity.id}): the row now " +
                    "lives on verified new post chat ${uploaded.chatId}, message " +
                    "${uploaded.messageId}, but deleting the old post at chat " +
                    "$chatId, message $oldMessageId failed; orphan left in place, " +
                    "drain continues",
                e
            )
        }
        return true
    }

    /**
     * The bytes the replacement post must carry. An unencrypted file's
     * local copy IS its stored bytes, so it is used directly. An
     * encrypted file's local copy is PLAINTEXT while its post holds the
     * sealed bytes — re-uploading plaintext under a sealed manifest
     * would corrupt the file — so encrypted files, and files with no
     * local copy, are downloaded from the old post through the existing
     * download path: the stored bytes come back byte-identical.
     */
    private suspend fun obtainContent(
        entity: FileEntity,
        chatId: Long,
        messageId: Long
    ): String? {
        if (!entity.isEncrypted) {
            val localPath = entity.localPath
            if (localPath != null && File(localPath).isFile) return localPath
        }
        val remoteFileId = entity.remoteFileId ?: return null
        var downloadedPath: String? = null
        try {
            telegramClient.downloadDocument(
                remoteFileId = remoteFileId,
                chatId = chatId,
                messageId = messageId
            ).collect { event ->
                if (event is TelegramDownloadEvent.Completed) {
                    downloadedPath = event.localPath
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            SafeLog.w(
                TAG,
                "Replace-post download threw for '${entity.name}' (${entity.id})",
                e
            )
            return null
        }
        return downloadedPath
    }

    /**
     * A genuinely fresh upload — never a server-side copy (a copy of an
     * uneditable post inherits the uneditability, proven 2026-12-02).
     * Name/mime mirror the original single-file upload in
     * TransferExecutor: encrypted files travel as `<fileId>.tde` octet
     * streams, plain files under their own name and mime type.
     */
    private suspend fun uploadReplacement(
        entity: FileEntity,
        chatId: Long,
        contentPath: String,
        caption: String
    ): RemoteDocument? {
        var document: RemoteDocument? = null
        // vc281 guardian: internal permit held for the
        // replacement upload duration; publish bytes never
        // compete with a user outgoing.
        return OutgoingUploadLane.shared.withInternal("post-replace") {
            try {
                telegramClient.uploadDocument(
                    chatId = chatId,
                    localPath = contentPath,
                    fileName = if (entity.isEncrypted) {
                        "${entity.id}.tde"
                    } else {
                        entity.name
                    },
                    mimeType = if (entity.isEncrypted) {
                        OCTET_STREAM
                    } else {
                        entity.mimeType
                    },
                    caption = caption,
                    thumbnailPath = null
                ).collect { event ->
                    if (event is TelegramUploadEvent.Completed) {
                        document = event.document
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                SafeLog.w(
                    TAG,
                    "Replace-post upload threw for " +
                        "'${entity.name}' (${entity.id})",
                    e
                )
                return@withInternal null
            }
            document
        }
    }

    companion object {
        const val TAG = "PublishOutbox"
        const val OCTET_STREAM = "application/octet-stream"

        // vc195 stop-reason buckets: the single place the replacer's stop
        // reasons are defined. The drainer aggregates them by these exact
        // strings (thread-safe counts) and prints the non-zero buckets in
        // its "Drain finished" line, so a drain reports WHY rows stopped
        // instead of one lump explanation.
        const val REASON_SIZE_MISMATCH = "size mismatch"
        const val REASON_NAME_MISMATCH = "name mismatch"
        const val REASON_HASH_MISMATCH = "hash mismatch"
        const val REASON_DOWNLOADED_LENGTH_MISMATCH = "downloaded-length mismatch"
        const val REASON_DOWNLOAD_FAILED = "download failed"
        const val REASON_HASH_COMPUTATION_FAILED = "hash computation failed"
        const val REASON_ENCRYPTED_HASHLESS = "encrypted hash-less row"
        const val REASON_PROBE_FAILED = "probe failed"
        const val REASON_REPLACE_POST_FAILED = "replace-post failure"
        const val REASON_MULTI_PART_SKIPPED = "multi-part skip"

        /** vc196: the probed post's caption DOES decode to a manifest (see the repairEmptyCaption gate). */
        const val REASON_POST_CARRIES_MANIFEST = "post carries a manifest"

        /** vc196: production stall window for the verification download (see [downloadStallWindowMs]). */
        const val DOWNLOAD_STALL_WINDOW_MS = 120_000L

        /** vc197: production progress-log throttle for the verification download (see [downloadProgressLogIntervalMs]). */
        const val DOWNLOAD_PROGRESS_LOG_INTERVAL_MS = 30_000L
    }
}
