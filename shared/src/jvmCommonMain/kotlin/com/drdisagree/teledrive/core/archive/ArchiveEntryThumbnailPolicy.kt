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
 * vc189 (Note 35): the whole-entry cap rises again to 500 MiB, and the class
 * ABOVE it (up to [MAX_PARTIAL_VIDEO_ENTRY_BYTES]) gets posters ONLY from the
 * partial-fetch path ([isPartialVideoEligible]) — ranged reads through the
 * archive's byte source, never a whole-entry download, in any trigger mode.
 */
/** vc240: how one entry's thumbnail is produced (see [ArchiveEntryThumbnailPolicy.routeByListing]). */
enum class ArchiveThumbRoute {
    /** Whole-entry extraction, then decode. Images and small (<=8 MiB) videos. */
    WHOLE,
    /** Video poster from ranged reads only, budget-bounded; never a whole download. */
    PARTIAL_VIDEO,
    /** Audio cover art from ranged head reads only, budget-bounded. */
    PARTIAL_AUDIO,
    /** No thumbnail is generated for this entry. */
    INELIGIBLE
}

object ArchiveEntryThumbnailPolicy {

    /** Entries larger than this never get a thumbnail: the fetch downloads the whole entry. */
    const val MAX_ENTRY_BYTES: Long = 20L * 1024 * 1024

    /**
     * Video entries larger than this never get a poster frame from the
     * WHOLE-ENTRY path (vc189 Note 19: 50 MiB -> 200 MiB; vc189 Note 35:
     * 200 MiB -> 500 MiB, uncompressed size ONLY). 500 MiB is sized to
     * Pranto's real library (367 MB TV episodes, a 457.9 MB screen
     * recording) while still bounding the one-time whole-entry extraction
     * cost — a cost Note 34's persistent cache makes him pay exactly once
     * per entry. The compressed size is deliberately NOT capped (vc189):
     * for real video codecs it tracks the uncompressed size, so a second
     * cap only ever removed posters the first cap had already allowed.
     * Entries above this cap are NOT refused outright any more: they fall
     * to the partial-fetch class below.
     */
    const val MAX_VIDEO_ENTRY_BYTES: Long = 500L * 1024 * 1024

    /**
     * The partial-fetch poster class (vc189, Note 35 extension): a video
     * entry larger than [MAX_VIDEO_ENTRY_BYTES] and at most this size can
     * still get a poster, but ONLY by partial fetch — the frame is grabbed
     * from ranged reads over the entry's bytes (the player-streaming
     * principle), bounded by [PARTIAL_POSTER_FETCH_BUDGET_BYTES]. Pranto's
     * hard rule: thumbnail generation NEVER downloads a whole large file,
     * in any path, not even as a deliberate selection action. 2 GiB covers
     * his stated 1-2 GB library range; above it even the container metadata
     * (an MP4 moov grows with the file) stops being a sane ranged read for
     * one list-row image, so those entries keep the placeholder.
     */
    const val MAX_PARTIAL_VIDEO_ENTRY_BYTES: Long = 2L * 1024 * 1024 * 1024

    /**
     * Fetched-bytes budget for ONE partial-fetch poster (vc189, Note 35):
     * the total archive bytes the range reader may pull for a single
     * >500 MiB entry before giving up (placeholder + PARTIAL_BUDGET reason).
     * 32 MiB covers the real access pattern with wide headroom — the
     * container index (moov, typically well under 10 MiB even for a 2 GiB
     * file) plus the first seconds of sample data the frame grab touches —
     * while at his ~3 MB/s it bounds one poster's worst case to ~11 s of
     * transfer, comparable to the per-range patience the byte source
     * already uses. vc191 (S12): the budget now binds WIRE bytes — it is
     * charged, via [com.drdisagree.teledrive.core.media.PosterWireBudget],
     * with bytes actually pulled from Telegram across ALL ranges and ALL
     * attempts of one poster (512 KiB chunk rounding and seek re-fetches
     * included), and exhausting it cancels the underlying TDLib download.
     * The vc189 logical counter alone did not bind the wire: a 1.3 GB MKV
     * poster burned ~190 MB in a minute without tripping it (Note 14).
     */
    const val PARTIAL_POSTER_FETCH_BUDGET_BYTES: Long = 32L * 1024 * 1024

    /**
     * The DELIBERATE (selection-based Generate) partial-fetch budget
     * (vc200 — the fix for the vc194 field failure in which Generate on a
     * 1.3 GB zip poster ended PARTIAL_BUDGET with "no image found within
     * budget"). Two proven defects made the deliberate tap inherit the
     * automatic path's fate: (1) the store kept ONE 32 MiB wire budget per
     * cache key across ALL attempts and modes, so wire bytes burned by
     * earlier lazy/automatic attempts — every seek hop of the retriever's
     * index-at-end walk evicts the buffered source's one 512 KiB chunk and
     * re-pulls it — left the deliberate attempt starting from an exhausted
     * or nearly-exhausted ledger, short-circuiting to PARTIAL_BUDGET with
     * zero reads; (2) 32 MiB is sized for an unprompted row, not for a
     * deliberate tap on a 1–2 GiB container whose index alone (MKV cues /
     * MP4 moov) plus seek-hop chunk waste can legitimately exceed it.
     *
     * The deliberate action therefore gets its OWN per-poster ledger at
     * this larger cap, separate from the automatic ledger: automatic/lazy
     * attempts can never poison it, and it can never be spent by anything
     * but the deliberate tap. 128 MiB is 4× the automatic cap — wide
     * headroom over a 2 GiB file's index (tens of MiB at the extreme) plus
     * hundreds of seek-hop chunk re-pulls — while remaining hard-bounded
     * and always far below the partial class's smallest entry (>500 MiB),
     * so Pranto's rule holds unchanged: even a deliberate tap NEVER
     * downloads the whole large file, and there is no whole-entry
     * fallback. At his ~3 MB/s field speed the worst case is ~43 s of
     * transfer for a tap he explicitly made, versus ~11 s for the
     * unprompted cap.
     */
    const val DELIBERATE_PARTIAL_POSTER_FETCH_BUDGET_BYTES: Long = 128L * 1024 * 1024

    /**
     * Which partial-fetch wire budget a poster attempt draws from
     * (vc200): the deliberate SELECTION Generate action draws the
     * deliberate ledger ([DELIBERATE_PARTIAL_POSTER_FETCH_BUDGET_BYTES]);
     * every automatic/lazy attempt draws the shared automatic ledger
     * ([PARTIAL_POSTER_FETCH_BUDGET_BYTES]), whose 32 MiB discipline is
     * unchanged. Pure, so the mode decision is host-testable.
     */
    fun partialPosterBudgetBytes(deliberate: Boolean): Long =
        if (deliberate) {
            DELIBERATE_PARTIAL_POSTER_FETCH_BUDGET_BYTES
        } else {
            PARTIAL_POSTER_FETCH_BUDGET_BYTES
        }

    /**
     * vc240: the wire budget for one partial attempt, sized by kind and
     * entry size. Audio: [AUDIO_AUTO_BUDGET_BYTES] /
     * [AUDIO_DELIBERATE_BUDGET_BYTES]. Video up to the whole-entry cap
     * (the new >8 MiB partial class): [AUTO_PARTIAL_POSTER_BUDGET_BYTES]
     * (head 8 + tail 4) automatic, deliberate
     * [DELIBERATE_SMALL_PARTIAL_POSTER_BUDGET_BYTES]. Video above the
     * cap (the vc189 >500 MiB class): the proven 32/128 MiB ledgers.
     */
    fun partialPosterBudgetBytes(deliberate: Boolean, sizeBytes: Long, audio: Boolean): Long =
        when {
            audio -> if (deliberate) AUDIO_DELIBERATE_BUDGET_BYTES else AUDIO_AUTO_BUDGET_BYTES
            sizeBytes > MAX_VIDEO_ENTRY_BYTES -> partialPosterBudgetBytes(deliberate)
            deliberate -> DELIBERATE_SMALL_PARTIAL_POSTER_BUDGET_BYTES
            else -> AUTO_PARTIAL_POSTER_BUDGET_BYTES
        }

    /**
     * vc240: DEFLATE head/tail window sizes for one partial video poster:
     * head 8 MiB + tail 4 MiB for the >8 MiB..500 MiB class, the proven
     * 64/32 MiB windows above it.
     */
    fun posterWindowBytes(sizeBytes: Long): Pair<Long, Long> =
        if (sizeBytes > MAX_VIDEO_ENTRY_BYTES) {
            PARTIAL_POSTER_PREFIX_BYTES to PARTIAL_POSTER_TAIL_BYTES
        } else {
            PARTIAL_POSTER_HEAD_BYTES to PARTIAL_POSTER_TAIL_SMALL_BYTES
        }

    /**
     * vc240: the production route for one entry, from listing data alone.
     * ZIP video above [PARTIAL_VIDEO_THRESHOLD_BYTES] is always
     * [ArchiveThumbRoute.PARTIAL_VIDEO] (no whole-entry fallback in any
     * mode); 7z video keeps whole-entry extraction up to the cap and is
     * ineligible above it (partial fetch is ZIP-only). Audio is always
     * partial (the store settles 7z audio as skipped/PARTIAL_UNSUPPORTED).
     */
    fun routeByListing(
        entryName: String,
        sizeBytes: Long,
        isDirectory: Boolean,
        sevenZ: Boolean = false
    ): ArchiveThumbRoute = when {
        isDirectory || sizeBytes < 1 -> ArchiveThumbRoute.INELIGIBLE
        isImageEntryName(entryName) ->
            if (sizeBytes <= MAX_ENTRY_BYTES) ArchiveThumbRoute.WHOLE
            else ArchiveThumbRoute.INELIGIBLE
        isVideoEntryName(entryName) -> when {
            sizeBytes > MAX_PARTIAL_VIDEO_ENTRY_BYTES -> ArchiveThumbRoute.INELIGIBLE
            sevenZ ->
                if (sizeBytes <= MAX_VIDEO_ENTRY_BYTES) ArchiveThumbRoute.WHOLE
                else ArchiveThumbRoute.INELIGIBLE
            sizeBytes > PARTIAL_VIDEO_THRESHOLD_BYTES -> ArchiveThumbRoute.PARTIAL_VIDEO
            else -> ArchiveThumbRoute.WHOLE
        }
        isAudioEntryName(entryName) -> ArchiveThumbRoute.PARTIAL_AUDIO
        else -> ArchiveThumbRoute.INELIGIBLE
    }

    /**
     * vc240: whether the unprompted AUTO pass may generate this entry:
     * a real route and, for video, at most [AUTO_BATCH_MAX_ENTRY_BYTES]
     * (bigger posters stay lazy-row / SELECTION work and are NAMED in
     * the header as outside the automatic set, never silently absent).
     * Audio has no size ceiling: its cost is the 2 MiB head budget.
     */
    fun isAutoEligibleByListing(entryName: String, sizeBytes: Long, isDirectory: Boolean): Boolean {
        val route = routeByListing(entryName, sizeBytes, isDirectory)
        if (route == ArchiveThumbRoute.INELIGIBLE) return false
        if (isVideoEntryName(entryName) && sizeBytes > AUTO_BATCH_MAX_ENTRY_BYTES) return false
        return true
    }

    /**
     * The 7z decoder memory cap for THUMBNAIL extraction (vc202 — the fix
     * for the vc200 field crash in which the AUTO thumbnail pass inside a
     * 167 MB solid 7z killed the app while ZIP thumbnails in the same
     * session worked). Two vc200 facts collide here: the shared
     * [SevenZMemoryLimitLadder] deliberately climbs to a 1.5 GiB estimate
     * for a user-deliberate entry OPEN (vc205), and an LZMA/LZMA2 decoder
     * allocates its declared dictionary (up to hundreds of MiB for
     * archives written with a custom -md) in one heap allocation when the
     * entry stream is constructed. That is a defensible cost for ONE
     * deliberate open; it is not defensible inside an unprompted batch
     * that walks dozens of entries on a phone whose whole app heap is a
     * few hundred MiB — one such allocation (or the OutOfMemoryError it
     * raises) must never be the batch's to make. Thumbnail extraction
     * therefore runs the ladder CAPPED at its first rung — the pre-vc200
     * proven 128 MiB cap, which still covers every stock 7-Zip preset
     * (the highest preset dictionary is 64 MiB) — and an entry whose
     * dictionary needs more simply fails THAT thumbnail with the honest
     * memory reason while the batch continues with the next entry. This
     * mirrors the established hardening pattern for archive scanners
     * (cap coder memory; a refused entry is a per-entry warning, never a
     * fatal stop). The deliberate open/download path keeps the full
     * ladder unchanged.
     */
    const val THUMBNAIL_SEVENZ_MEMORY_LIMIT_KIB: Int = 128 * 1024

    /**
     * The head-prefix bound for DEFLATE partial-fetch posters (vc202):
     * when a partial-class video entry is DEFLATE-compressed, the poster
     * is decoded from a LOCAL COPY of at most this many UNCOMPRESSED head
     * bytes of the entry, produced by a forward inflate that STOPS as
     * soon as the prefix is complete (the frame grab then runs on the
     * local file, exactly like the whole-entry path). 64 MiB of head
     * covers the container headers plus the first cluster/GOP of every
     * real layout whose index or first frames live near the head
     * (faststart MP4, MKV/WebM first cluster, AVI head) — the layouts a
     * poster can honestly be made from without reading the entry's tail.
     * The WIRE cost stays bounded twice over: the prefix inflate pulls
     * compressed bytes only until the prefix is produced, and every pull
     * is charged to the poster's existing wire budget (32 MiB automatic /
     * 128 MiB deliberate), which refuses the attempt the moment it is
     * crossed — so the true ceiling on bytes pulled for one DEFLATE
     * poster is min(wire budget, compressed bytes needed for 64 MiB of
     * head), never the entry's size. A tail-index DEFLATE entry whose
     * first frame sits beyond the prefix fails DECODE_NULL honestly
     * instead of inflating ~the whole entry into PARTIAL_BUDGET.
     * vc203: the serve is now head + TAIL windows in one sparse file
     * (see [PARTIAL_POSTER_TAIL_BYTES]), so the common tail-index shape
     * (moov at the end, first frame near the head) decodes; the shapes
     * that still fail are named there.
     */
    const val PARTIAL_POSTER_PREFIX_BYTES: Long = 64L * 1024 * 1024

    /**
     * The TAIL window bound for partial-fetch posters (vc203 — the fix
     * for the vc202 residual above): the DEFLATE serve now assembles a
     * sparse local file from TWO windows of the entry — the head prefix
     * ([PARTIAL_POSTER_PREFIX_BYTES]) plus at most this many
     * UNCOMPRESSED tail bytes, written at their true offsets — so a
     * container whose index sits at the END of the entry (MP4 moov at
     * tail, the layout the vc202 head-only serve could never decode)
     * parses exactly like the real file, and the first frame's samples
     * (near the head in that layout) come from the head window. 32 MiB
     * of tail covers the index of every realistic file in the partial
     * class (a 2 GiB MP4's moov is typically well under 10 MiB, tens of
     * MiB at the extreme); an index larger than the tail window still
     * fails DECODE_NULL honestly. Bounds, all hard: memory is one
     * inflate scratch chunk plus the caller's file writes (the windows
     * live on disk, sparsely — only window blocks are allocated); the
     * WIRE cost for STORED entries is just the two window spans; for
     * DEFLATE entries the tail is produced by one forward inflate whose
     * every pull is charged to the same wire budget as before, so a
     * DEFLATE entry whose compressed size exceeds the remaining budget
     * (32 MiB automatic / 128 MiB deliberate) still fails — with
     * PARTIAL_BUDGET, the true reason — instead of DECODE_NULL.
     */
    const val PARTIAL_POSTER_TAIL_BYTES: Long = 32L * 1024 * 1024

    /**
     * Per-entry size ceiling for the AUTOMATIC batch that runs unprompted
     * when an archive is opened (vc189, Note 34 guardrail): an entry larger
     * than this is never fetched by the automatic pass, even when it is
     * whole-entry-eligible — one 400 MiB poster must not monopolise an
     * unprompted pass or turn opening a zip into a fetch storm. Entries
     * above the ceiling still generate from their visible row (the lazy
     * path, which is per-row demand) and from the selection-based Generate
     * action (Note 33), which is his deliberate tap. 50 MiB keeps the
     * automatic pass to the class that fills in in seconds at field speeds
     * (the Private.zip photos and clips that motivated Note 34 are all far
     * under it) while every larger entry remains one tap away.
     */
    const val AUTO_BATCH_MAX_ENTRY_BYTES: Long = 50L * 1024 * 1024

    /**
     * vc240 (speed A): a ZIP video entry larger than this gets its poster
     * by PARTIAL FETCH (ranged head/tail reads), never by whole-entry
     * download, in every trigger mode (AUTO, lazy row, SELECTION). Before
     * vc240 partial fetch started only above 500 MiB, so a 32 MiB screen
     * recording cost 32 MiB of wire for one 256px poster; now its poster
     * costs at most [AUTO_PARTIAL_POSTER_BUDGET_BYTES] of wire in AUTO and
     * typically the head+index ranges only. There is NO whole-entry
     * fallback when the partial grab fails: the entry settles failed with
     * its reason and a deliberate SELECTION retry gets the larger
     * deliberate budget. 7z sessions keep whole-entry extraction (solid
     * blocks make ranged reads meaningless there).
     */
    const val PARTIAL_VIDEO_THRESHOLD_BYTES: Long = 8L * 1024 * 1024

    /** vc240: AUTO/lazy wire cap for one >8 MiB..500 MiB video poster: head 8 MiB + tail 4 MiB. */
    const val AUTO_PARTIAL_POSTER_BUDGET_BYTES: Long = 12L * 1024 * 1024

    /** vc240: DEFLATE window sizes for the >8 MiB..500 MiB poster class (head, tail). */
    const val PARTIAL_POSTER_HEAD_BYTES: Long = 8L * 1024 * 1024
    const val PARTIAL_POSTER_TAIL_SMALL_BYTES: Long = 4L * 1024 * 1024

    /** vc240: deliberate (SELECTION) wire cap for one >8 MiB..500 MiB video poster. */
    const val DELIBERATE_SMALL_PARTIAL_POSTER_BUDGET_BYTES: Long = 32L * 1024 * 1024

    /**
     * vc240 (speed B): audio cover art reads only the tag head. AUTO/lazy
     * attempts are capped at 2 MiB of wire (ID3v2/FLAC/Ogg comment+art
     * live in the first MiB in practice), so a no-art opus settles in
     * seconds instead of holding the session pipe while the retriever
     * scans; a deliberate SELECTION retry gets 8 MiB for art that sits
     * deeper. Before vc240 audio drew the 32/128 MiB poster ledgers.
     */
    const val AUDIO_AUTO_BUDGET_BYTES: Long = 2L * 1024 * 1024
    const val AUDIO_DELIBERATE_BUDGET_BYTES: Long = 8L * 1024 * 1024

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
     * The partial-fetch listing rule (vc189, Note 35): a retriever-supported
     * video whose size sits in the partial class — above the whole-entry cap,
     * at most [MAX_PARTIAL_VIDEO_ENTRY_BYTES]. Decided from listing data
     * alone, like the other listing rules.
     */
    fun isPartialVideoEligibleByListing(
        entryName: String,
        sizeBytes: Long,
        isDirectory: Boolean
    ): Boolean =
        !isDirectory && isVideoEntryName(entryName) &&
            sizeBytes > PARTIAL_VIDEO_THRESHOLD_BYTES &&
            sizeBytes <= MAX_PARTIAL_VIDEO_ENTRY_BYTES

    /** Whether [name] names an audio file (any audio mime type). */
    fun isAudioEntryName(name: String): Boolean =
        MimeTypes.isAudio(MimeTypes.fromFileName(name))

    /**
     * The audio listing rule (vc189, Note 36): an audio entry of any size is
     * eligible for a cover-art thumbnail — by PARTIAL FETCH ONLY (the tags
     * sit at the file head; the whole entry is never downloaded for its
     * cover, whatever its size). Cost is bounded by the partial-fetch
     * budget, not by the entry's size, so there is deliberately no size
     * cap here beyond non-empty.
     */
    fun isAudioEligibleByListing(entryName: String, sizeBytes: Long, isDirectory: Boolean): Boolean =
        !isDirectory && isAudioEntryName(entryName) && sizeBytes >= 1

    /**
     * Full audio eligibility from the parsed record: the listing rule plus
     * the encryption/method tail, same as the other kinds. ZIP backend
     * only — the store refuses the partial path on 7z sessions.
     */
    fun isAudioEligible(info: ZipEntryInfo): Boolean =
        isAudioEligibleByListing(info.name, info.sizeBytes, info.isDirectory) &&
            !info.isEncrypted &&
            (info.method == METHOD_STORED || info.method == METHOD_DEFLATE)

    /**
     * Full partial-fetch eligibility from the parsed record: the listing
     * rule plus the fields only [ZipEntryInfo] carries. The method tail is
     * the same STORED/DEFLATE pair as the whole-entry rule — those are the
     * two methods the range reader can serve (direct ranges, or a forward
     * inflate cursor). ZIP backend only: the store additionally refuses
     * partial fetch on a 7z session, whose records carry sentinel method /
     * offset values and whose solid blocks make random access meaningless.
     */
    fun isPartialVideoEligible(info: ZipEntryInfo): Boolean =
        isPartialVideoEligibleByListing(info.name, info.sizeBytes, info.isDirectory) &&
            !info.isEncrypted &&
            (info.method == METHOD_STORED || info.method == METHOD_DEFLATE)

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
