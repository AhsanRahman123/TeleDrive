package com.drdisagree.teledrive.core.archive

import com.drdisagree.teledrive.core.files.MimeTypes
import java.security.MessageDigest

/**
 * Pure eligibility and cache-key rules for on-demand archive-entry thumbnails
 * (vc182 item 6). Everything here is decided from data the ZIP listing already
 * carries — no byte-source reads, no I/O — so a row can be ruled out (and a cache
 * key computed) before any fetch machinery is touched.
 *
 * Scope: still images since vc182; video poster frames since vc188 (Note 9,
 * approved by Pranto 2026-12-01) under the separate, larger [MAX_VIDEO_ENTRY_BYTES]
 * cap and restricted to the extension set stock Android frame APIs can actually
 * decode. SVG entries are still skipped (they keep the generic icon). A video
 * poster costs a whole-entry download per row, which is why the video cap and
 * the store's decode timeout exist. vc189 (Note 19): the cap is 200 MiB on the
 * UNCOMPRESSED size only — the vc188 compressed-size half is gone, because
 * compressed ≈ uncompressed for every real video codec, so that half only
 * added a second silent way for an ordinary clip to lose its poster.
 */
object ArchiveEntryThumbnailPolicy {

    /** Entries larger than this never get a thumbnail: the fetch downloads the whole entry. */
    const val MAX_ENTRY_BYTES: Long = 20L * 1024 * 1024

    /**
     * Video entries larger than this never get a poster frame (vc189, Note 19:
     * raised 50 MiB -> 200 MiB, uncompressed size ONLY). The vc188 50 MiB cap
     * excluded the median real phone video (a 1-minute 1080p MP4 is typically
     * 100-200 MB), which made the poster feature invisible in the field while
     * photos in the same archive worked. 200 MiB covers ordinary phone clips
     * while still bounding the per-row whole-entry extraction cost; rows above
     * it keep the generic icon. The compressed size is deliberately NOT capped
     * (vc189): for real video codecs it tracks the uncompressed size, so a
     * second cap only ever removed posters the first cap had already allowed.
     */
    const val MAX_VIDEO_ENTRY_BYTES: Long = 200L * 1024 * 1024

    /**
     * Headroom kept free beyond a video entry's own extraction temp, for the
     * free-space preflight before a video thumbnail fetch. Parity copy of
     * ARCHIVE_VIDEO_SPACE_MARGIN_BYTES in the ui module's ArchiveSelection.kt
     * (the playback preflight's margin): the store lives in the android module
     * and the predicate must stay pure and host-testable here, so the value is
     * duplicated with this note — the codebase's established pattern for the
     * PDF/document caps. Keep the two in step.
     */
    const val VIDEO_THUMBNAIL_SPACE_MARGIN_BYTES: Long = 16L * 1024 * 1024

    /**
     * Decode target: thumbnails are generated at at most this many pixels per side.
     * vc183 item 6: raised 192 -> 256 alongside the row slot's 40dp -> 56dp, and
     * deliberately no higher — decode cost scales with this size and the smooth
     * vc182 scrolling baseline must not regress. Cached 192px JPEGs from vc182
     * stay valid under the same keys (they upscale marginally in the bigger
     * slot); only newly fetched thumbnails decode at the new size. Video poster
     * frames decode at the same 256 px (vc188), NOT the gallery store's 512.
     */
    const val THUMBNAIL_SIZE_PX: Int = 256

    /** Cache subdir (under the app cache dir) holding generated archive-entry thumbnails. */
    const val CACHE_DIR_NAME: String = "archive-thumbs"

    // ZIP compression methods, mirroring ZipArchiveReader's METHOD_STORED / METHOD_DEFLATE.
    const val METHOD_STORED: Int = 0
    const val METHOD_DEFLATE: Int = 8

    private const val SVG_MIME: String = "image/svg+xml"

    /**
     * Extensions the stock Android frame APIs (ThumbnailUtils /
     * MediaMetadataRetriever) can decode on stock Android. [MimeTypes] maps
     * many more types to a video mime type (rm/rmvb, flv, divx, vob, mxf, wmv, ...) that
     * those APIs cannot decode — fetching a whole entry to learn that is
     * exactly the waste the video cap exists to prevent, so out-of-set video
     * entries keep the generic icon at zero reads. Parity copy of
     * uploadPickerVideoExtensions in AndroidUploadPickerDialog.kt — keep the
     * two sets in step.
     */
    private val RETRIEVER_VIDEO_EXTENSIONS: Set<String> = setOf(
        "mp4", "mkv", "mov", "avi", "webm", "m4v", "3gp", "mpeg", "mpg", "ts", "m2ts"
    )

    /**
     * Whether [name] (a full entry path or just its last segment — only the
     * extension matters) names a still image other than SVG.
     */
    fun isImageEntryName(name: String): Boolean {
        val mimeType = MimeTypes.fromFileName(name)
        return MimeTypes.isImage(mimeType) && mimeType != SVG_MIME
    }

    /**
     * Whether [name] names a video whose frame stock Android can actually
     * grab: a video mime type AND an extension in the retriever-supported
     * set (see [RETRIEVER_VIDEO_EXTENSIONS]).
     */
    fun isVideoEntryName(name: String): Boolean {
        if (!MimeTypes.isVideo(MimeTypes.fromFileName(name))) return false
        val extension = name.substringAfterLast('/').substringAfterLast('\\')
            .substringAfterLast('.', "").lowercase()
        return extension in RETRIEVER_VIDEO_EXTENSIONS
    }

    /** The image listing rule, unchanged since vc182. */
    fun isImageEligibleByListing(entryName: String, sizeBytes: Long, isDirectory: Boolean): Boolean =
        !isDirectory && isImageEntryName(entryName) && sizeBytes in 1..MAX_ENTRY_BYTES

    /** The video listing rule (vc188; cap raised in vc189): retriever-supported kind under the cap. */
    fun isVideoEligibleByListing(entryName: String, sizeBytes: Long, isDirectory: Boolean): Boolean =
        !isDirectory && isVideoEntryName(entryName) && sizeBytes in 1..MAX_VIDEO_ENTRY_BYTES

    /**
     * The cheap pre-check a caller can run from listing data alone (entry name +
     * uncompressed size), before opening any session: ineligible here means the
     * entry must not cause a single byte-source read. Dispatches by kind —
     * the image rule OR the video rule.
     */
    fun isEligibleByListing(entryName: String, sizeBytes: Long, isDirectory: Boolean): Boolean =
        isImageEligibleByListing(entryName, sizeBytes, isDirectory) ||
            isVideoEligibleByListing(entryName, sizeBytes, isDirectory)

    /**
     * The listing pre-check with the entry's compressed size available (vc188
     * signature, kept for callers that carry it). vc189 (Note 19): the
     * compressed size no longer participates in the decision at all — see
     * [MAX_VIDEO_ENTRY_BYTES] — so this overload is exactly the 3-arg rule.
     * The parameter stays because listing callers have the value at hand and
     * cache keys (a different concern) still record it.
     */
    @Suppress("UNUSED_PARAMETER") // vc189: kept in the signature, deliberately unused (see doc).
    fun isEligibleByListing(
        entryName: String,
        sizeBytes: Long,
        compressedBytes: Long,
        isDirectory: Boolean
    ): Boolean = isEligibleByListing(entryName, sizeBytes, isDirectory)

    /**
     * Full eligibility from the parsed central-directory record: the listing
     * pre-check for the entry's kind plus the fields only [ZipEntryInfo]
     * carries (compression method, encryption flag).
     */
    fun isEligible(info: ZipEntryInfo): Boolean {
        val listingOk = when {
            isImageEntryName(info.name) ->
                isImageEligibleByListing(info.name, info.sizeBytes, info.isDirectory)
            isVideoEntryName(info.name) ->
                isVideoEligibleByListing(info.name, info.sizeBytes, info.isDirectory)
            else -> false
        }
        return listingOk &&
            !info.isEncrypted &&
            (info.method == METHOD_STORED || info.method == METHOD_DEFLATE)
    }

    /**
     * The free-space preflight for a video thumbnail fetch (vc188): the
     * entry's exact uncompressed size plus [VIDEO_THUMBNAIL_SPACE_MARGIN_BYTES]
     * must fit in [freeBytes] — the usable space of the directory the
     * extraction temp will live in — BEFORE extraction starts. Written
     * subtraction-first so no size can overflow it. Pure mirror of the ui
     * module's archiveVideoFitsInFreeSpace (playback preflight), differing
     * only in which directory's space the caller passes.
     */
    fun videoThumbnailFitsInFreeSpace(entrySizeBytes: Long, freeBytes: Long): Boolean =
        entrySizeBytes >= 0 &&
            freeBytes - entrySizeBytes >= VIDEO_THUMBNAIL_SPACE_MARGIN_BYTES

    /**
     * Stable cache key for one entry of one archive. The listing [entryIndex] is
     * part of the key, so duplicate-named entries (same name, different listing
     * positions) get distinct keys, while the same entry always maps to the same
     * key; any change to the entry's recorded sizes or timestamp yields a new key
     * (a replaced archive never serves a stale thumbnail under the old key). The
     * key does not encode the entry kind — one entry is exactly one kind, so a
     * video key can never collide with an image key.
     */
    fun cacheKey(
        archiveFileId: String,
        entryIndex: Int,
        sizeBytes: Long,
        compressedBytes: Long,
        modifiedAtMillis: Long
    ): String {
        val raw = "$archiveFileId|$entryIndex|$sizeBytes|$compressedBytes|$modifiedAtMillis"
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(raw.toByteArray(Charsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it.toInt() and 0xFF) }
    }
}
