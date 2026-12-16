package com.drdisagree.teledrive.core.archive

import com.drdisagree.teledrive.core.media.MediaByteSource
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * vc182 item 6: the pure seams of on-demand archive-entry thumbnails — eligibility,
 * cache keys, and the one-parse-per-session guarantee the per-row path relies on.
 * vc188 (Note 9): video eligibility under the size caps and the
 * retriever-supported extension set — including the deliberate reversal of the
 * vc182 `clip.mp4` ineligibility pin below (Pranto approved the feature
 * 2026-12-01; an in-set video is eligible now, an out-of-set one is not).
 * vc189 (Note 19): the video cap is 200 MiB UNCOMPRESSED only — the compressed
 * half is deliberately gone (pinned below), because the 50 MiB double cap is
 * what silently removed posters for ordinary phone videos in the field.
 * vc189 (Note 35): the whole-entry cap is 500 MiB, and the class above it
 * (to 2 GiB) is partial-fetch-eligible ONLY — never whole-entry eligible.
 */
class ArchiveEntryThumbnailTest {

    private fun info(
        name: String = "photos/cat.jpg",
        isDirectory: Boolean = false,
        sizeBytes: Long = 100_000,
        compressedBytes: Long = 90_000,
        method: Int = ArchiveEntryThumbnailPolicy.METHOD_DEFLATE,
        isEncrypted: Boolean = false
    ) = ZipEntryInfo(
        name = name,
        isDirectory = isDirectory,
        sizeBytes = sizeBytes,
        compressedBytes = compressedBytes,
        method = method,
        crc32 = 0,
        localHeaderOffset = 0,
        isEncrypted = isEncrypted,
        modifiedAtMillis = 1234
    )

    // ---- eligibility ----

    @Test
    fun `stored and deflated images are eligible`() {
        assertTrue(ArchiveEntryThumbnailPolicy.isEligible(info(method = ArchiveEntryThumbnailPolicy.METHOD_STORED)))
        assertTrue(ArchiveEntryThumbnailPolicy.isEligible(info(method = ArchiveEntryThumbnailPolicy.METHOD_DEFLATE)))
        assertTrue(ArchiveEntryThumbnailPolicy.isEligible(info(name = "a/b/pic.PNG")))
        assertTrue(ArchiveEntryThumbnailPolicy.isEligible(info(name = "pic.webp")))
    }

    @Test
    fun `directories and non-media are not eligible`() {
        assertFalse(ArchiveEntryThumbnailPolicy.isEligible(info(name = "photos/", isDirectory = true)))
        assertFalse(ArchiveEntryThumbnailPolicy.isEligible(info(name = "notes.txt")))
        assertFalse(ArchiveEntryThumbnailPolicy.isEligible(info(name = "noextension")))
    }

    // ---- video eligibility (vc188 Note 9) ----

    @Test
    fun `retriever-supported video extensions are eligible`() {
        // vc188 reversal: vc182 pinned clip.mp4 as ineligible ("video posters
        // are deliberately NOT eligible"); Note 9 makes in-set videos eligible
        // under the video caps. This is Pranto's approved feature, not a drift.
        assertTrue(ArchiveEntryThumbnailPolicy.isEligible(info(name = "clip.mp4")))
        assertTrue(ArchiveEntryThumbnailPolicy.isEligible(info(name = "movie.mkv")))
        assertTrue(ArchiveEntryThumbnailPolicy.isEligible(info(name = "clip.webm")))
        assertTrue(ArchiveEntryThumbnailPolicy.isEligible(info(name = "a/b/clip.MOV")))
        assertTrue(ArchiveEntryThumbnailPolicy.isEligible(info(name = "clip.m2ts")))
        assertTrue(ArchiveEntryThumbnailPolicy.isEligible(info(name = "clip.3gp")))
        assertTrue(ArchiveEntryThumbnailPolicy.isVideoEntryName("clip.mp4"))
        assertFalse(ArchiveEntryThumbnailPolicy.isVideoEntryName("pic.jpg"))
        assertFalse(ArchiveEntryThumbnailPolicy.isVideoEntryName("song.mp3"))
    }

    @Test
    fun `video extensions the retriever cannot decode stay ineligible`() {
        // MimeTypes maps these to a video mime type, but stock Android frame APIs cannot
        // decode them: they keep the generic icon at zero reads.
        assertFalse(ArchiveEntryThumbnailPolicy.isEligible(info(name = "clip.rmvb")))
        assertFalse(ArchiveEntryThumbnailPolicy.isEligible(info(name = "clip.flv")))
        assertFalse(ArchiveEntryThumbnailPolicy.isEligible(info(name = "clip.wmv")))
        assertFalse(ArchiveEntryThumbnailPolicy.isVideoEntryName("clip.rmvb"))
        assertFalse(
            ArchiveEntryThumbnailPolicy.isEligibleByListing("clip.rmvb", 1_000, isDirectory = false)
        )
    }

    @Test
    fun `video size cap boundary is inclusive at five hundred mebibytes`() {
        // vc189 (Note 35): 500 MiB, raised from Note 19's 200 MiB (itself up
        // from vc188's 50 MiB) — sized to his real library (367 MB episodes,
        // a 457.9 MB screen recording). PLANTED-FAILURE NOTE: reverting
        // MAX_VIDEO_ENTRY_BYTES to 200 MiB fails the value pin on the next
        // line, and the 457.9 MB field case below goes back to ineligible.
        val max = ArchiveEntryThumbnailPolicy.MAX_VIDEO_ENTRY_BYTES
        assertEquals(500L * 1024 * 1024, max)
        assertTrue(ArchiveEntryThumbnailPolicy.isEligible(info(name = "clip.mp4", sizeBytes = max)))
        assertFalse(ArchiveEntryThumbnailPolicy.isEligible(info(name = "clip.mp4", sizeBytes = max + 1)))
        assertFalse(ArchiveEntryThumbnailPolicy.isEligible(info(name = "clip.mp4", sizeBytes = 0)))
        // A typical 1-minute 1080p phone clip (between the vc188 and Note 19
        // caps) is eligible — the exact field case vc188 dropped.
        assertTrue(
            ArchiveEntryThumbnailPolicy.isEligible(
                info(name = "clip.mp4", sizeBytes = 120L * 1024 * 1024)
            )
        )
        // The Note 35 field case: his 457.9 MB screen recording, placeholder
        // under every earlier cap, is whole-entry eligible now.
        assertTrue(
            ArchiveEntryThumbnailPolicy.isEligible(
                info(name = "screen.mp4", sizeBytes = (457.9 * 1024 * 1024).toLong())
            )
        )
        // The listing-level pre-check agrees, so oversize video rows never open a session.
        assertTrue(ArchiveEntryThumbnailPolicy.isEligibleByListing("clip.mp4", max, isDirectory = false))
        assertFalse(ArchiveEntryThumbnailPolicy.isEligibleByListing("clip.mp4", max + 1, isDirectory = false))
    }

    @Test
    fun `partial-fetch class covers above the whole-entry cap up to two gibibytes`() {
        // vc189 (Note 35 extension): the >500 MiB class is partial-fetch
        // ONLY. It must never become whole-entry eligible (Pranto's hard
        // rule: no whole-file download for one thumbnail, in any path),
        // and above the 2 GiB partial ceiling even partial fetch stops.
        val wholeMax = ArchiveEntryThumbnailPolicy.MAX_VIDEO_ENTRY_BYTES
        val partialMax = ArchiveEntryThumbnailPolicy.MAX_PARTIAL_VIDEO_ENTRY_BYTES
        assertEquals(2L * 1024 * 1024 * 1024, partialMax)
        assertEquals(32L * 1024 * 1024, ArchiveEntryThumbnailPolicy.PARTIAL_POSTER_FETCH_BUDGET_BYTES)
        assertEquals(50L * 1024 * 1024, ArchiveEntryThumbnailPolicy.AUTO_BATCH_MAX_ENTRY_BYTES)

        // Just above the whole-entry cap: partial yes, whole-entry NO.
        assertTrue(
            ArchiveEntryThumbnailPolicy.isPartialVideoEligible(
                info(name = "movie.mp4", sizeBytes = wholeMax + 1)
            )
        )
        assertFalse(ArchiveEntryThumbnailPolicy.isEligible(info(name = "movie.mp4", sizeBytes = wholeMax + 1)))
        assertFalse(
            ArchiveEntryThumbnailPolicy.isEligibleByListing("movie.mp4", wholeMax + 1, isDirectory = false)
        )
        // His 1-2 GB library class, inclusive at the ceiling.
        assertTrue(
            ArchiveEntryThumbnailPolicy.isPartialVideoEligible(
                info(name = "movie.mp4", sizeBytes = 1_500L * 1024 * 1024)
            )
        )
        assertTrue(
            ArchiveEntryThumbnailPolicy.isPartialVideoEligible(
                info(name = "movie.mp4", sizeBytes = partialMax)
            )
        )
        // Above the partial ceiling: neither path.
        assertFalse(
            ArchiveEntryThumbnailPolicy.isPartialVideoEligible(
                info(name = "movie.mp4", sizeBytes = partialMax + 1)
            )
        )
        // vc240: the partial class starts above 8 MiB — a 500 MiB video
        // is partial-fetch, never a whole-entry download for its poster.
        assertTrue(
            ArchiveEntryThumbnailPolicy.isPartialVideoEligible(
                info(name = "clip.mp4", sizeBytes = wholeMax)
            )
        )
        assertFalse(
            ArchiveEntryThumbnailPolicy.isPartialVideoEligible(
                info(
                    name = "clip.mp4",
                    sizeBytes = ArchiveEntryThumbnailPolicy.PARTIAL_VIDEO_THRESHOLD_BYTES
                )
            )
        )
        // The listing rule agrees with the full rule's listing half.
        assertTrue(
            ArchiveEntryThumbnailPolicy.isPartialVideoEligibleByListing(
                "movie.mp4", wholeMax + 1, isDirectory = false
            )
        )
        assertFalse(
            ArchiveEntryThumbnailPolicy.isPartialVideoEligibleByListing(
                "movie.mp4", partialMax + 1, isDirectory = false
            )
        )
        // Format still gates: an undecodable extension is not partial-eligible.
        assertFalse(
            ArchiveEntryThumbnailPolicy.isPartialVideoEligible(
                info(name = "movie.rmvb", sizeBytes = wholeMax + 1)
            )
        )
        // Images never enter the partial class, whatever their size.
        assertFalse(
            ArchiveEntryThumbnailPolicy.isPartialVideoEligible(
                info(name = "huge.jpg", sizeBytes = wholeMax + 1)
            )
        )
        // The parsed-record tail rules still apply to the partial class.
        assertFalse(
            ArchiveEntryThumbnailPolicy.isPartialVideoEligible(
                info(name = "movie.mp4", sizeBytes = wholeMax + 1, isEncrypted = true)
            )
        )
        assertFalse(
            ArchiveEntryThumbnailPolicy.isPartialVideoEligible(
                info(name = "movie.mp4", sizeBytes = wholeMax + 1, method = 9)
            )
        )
        assertFalse(
            ArchiveEntryThumbnailPolicy.isPartialVideoEligible(
                info(name = "movies/", sizeBytes = wholeMax + 1, isDirectory = true)
            )
        )
    }

    @Test
    fun `video compressed size no longer disqualifies`() {
        // vc189 (Note 19) deliberate reversal of the vc188 pin: the compressed
        // half of the double cap is REMOVED. Compressed size above the cap —
        // even above the uncompressed size — must not remove eligibility, in
        // the full check or the listing pre-check. (For 7z entries the
        // compressed size is not even known: the remote reader records 0.)
        val max = ArchiveEntryThumbnailPolicy.MAX_VIDEO_ENTRY_BYTES
        assertTrue(
            ArchiveEntryThumbnailPolicy.isEligible(
                info(name = "clip.mp4", sizeBytes = 1_000, compressedBytes = max + 1)
            )
        )
        assertTrue(
            ArchiveEntryThumbnailPolicy.isEligibleByListing(
                "clip.mp4", sizeBytes = 1_000, compressedBytes = max + 1, isDirectory = false
            )
        )
        assertTrue(
            ArchiveEntryThumbnailPolicy.isEligible(
                info(name = "clip.mp4", sizeBytes = max, compressedBytes = Long.MAX_VALUE)
            )
        )
    }

    @Test
    fun `video entries obey the same encryption method and directory tail rules`() {
        assertFalse(ArchiveEntryThumbnailPolicy.isEligible(info(name = "clip.mp4", isEncrypted = true)))
        assertFalse(ArchiveEntryThumbnailPolicy.isEligible(info(name = "clip.mp4", method = 9))) // BZIP2
        assertFalse(ArchiveEntryThumbnailPolicy.isEligible(info(name = "clip.mp4", method = 14))) // LZMA
        assertFalse(
            ArchiveEntryThumbnailPolicy.isEligible(info(name = "clips/", isDirectory = true))
        )
        assertTrue(
            ArchiveEntryThumbnailPolicy.isEligible(
                info(name = "clip.mp4", method = ArchiveEntryThumbnailPolicy.METHOD_STORED)
            )
        )
    }

    @Test
    fun `the video cap does not leak into the image rule`() {
        // An image between the two caps is still ineligible: the video cap is
        // video-only.
        val betweenCaps = ArchiveEntryThumbnailPolicy.MAX_ENTRY_BYTES + 1
        assertTrue(betweenCaps <= ArchiveEntryThumbnailPolicy.MAX_VIDEO_ENTRY_BYTES)
        assertFalse(ArchiveEntryThumbnailPolicy.isEligible(info(name = "big.jpg", sizeBytes = betweenCaps)))
        assertFalse(
            ArchiveEntryThumbnailPolicy.isEligibleByListing("big.jpg", betweenCaps, isDirectory = false)
        )
    }

    // ---- vc202 bounds: thumbnail 7z cap + DEFLATE poster prefix ----

    @Test
    fun `thumbnail sevenz cap is the ladder first rung and the poster prefix is a head never the entry`() {
        // PLANTED FAILURE: letting thumbnails climb the ladder (the vc200
        // shape) breaks the first pin; letting the prefix reach the
        // smallest partial-class entry size breaks the second — a prefix
        // that big would be a whole-entry download wearing a prefix name.
        assertEquals(
            SevenZMemoryLimitLadder.FIRST_LIMIT_KIB,
            ArchiveEntryThumbnailPolicy.THUMBNAIL_SEVENZ_MEMORY_LIMIT_KIB
        )
        assertEquals(
            64L * 1024 * 1024,
            ArchiveEntryThumbnailPolicy.PARTIAL_POSTER_PREFIX_BYTES
        )
        assertTrue(
            ArchiveEntryThumbnailPolicy.PARTIAL_POSTER_PREFIX_BYTES <
                ArchiveEntryThumbnailPolicy.MAX_VIDEO_ENTRY_BYTES
        )
        // vc203: the tail window is pinned the same way — a real window
        // (a moov for the partial class fits in it), and head + tail
        // together still never reach the smallest partial-class entry,
        // so the two-window serve can never become a whole-entry pull
        // wearing a window name.
        assertEquals(
            32L * 1024 * 1024,
            ArchiveEntryThumbnailPolicy.PARTIAL_POSTER_TAIL_BYTES
        )
        assertTrue(
            ArchiveEntryThumbnailPolicy.PARTIAL_POSTER_PREFIX_BYTES +
                ArchiveEntryThumbnailPolicy.PARTIAL_POSTER_TAIL_BYTES <
                ArchiveEntryThumbnailPolicy.MAX_VIDEO_ENTRY_BYTES
        )
    }

    // ---- deliberate partial-fetch budget (vc200) ----

    @Test
    fun `deliberate partial budget is separate larger and still never whole-file`() {
        // PLANTED FAILURE: reverting the deliberate action to the shared
        // 32 MiB ledger (the vc194 field failure — Generate on a 1.3 GB
        // zip ending PARTIAL_BUDGET with zero reads once earlier attempts
        // had spent the shared budget) fails the deliberate pins below.
        assertEquals(
            32L * 1024 * 1024,
            ArchiveEntryThumbnailPolicy.PARTIAL_POSTER_FETCH_BUDGET_BYTES
        )
        assertEquals(
            128L * 1024 * 1024,
            ArchiveEntryThumbnailPolicy.DELIBERATE_PARTIAL_POSTER_FETCH_BUDGET_BYTES
        )
        // The mode decision: automatic/lazy attempts keep the 32 MiB
        // discipline exactly; only the deliberate tap draws the larger cap.
        assertEquals(
            ArchiveEntryThumbnailPolicy.PARTIAL_POSTER_FETCH_BUDGET_BYTES,
            ArchiveEntryThumbnailPolicy.partialPosterBudgetBytes(deliberate = false)
        )
        assertEquals(
            ArchiveEntryThumbnailPolicy.DELIBERATE_PARTIAL_POSTER_FETCH_BUDGET_BYTES,
            ArchiveEntryThumbnailPolicy.partialPosterBudgetBytes(deliberate = true)
        )
        // His hard rule, pinned arithmetically: even the deliberate budget
        // is far below the smallest partial-class entry (>500 MiB), so a
        // deliberate fetch can never become a whole-file download.
        assertTrue(
            ArchiveEntryThumbnailPolicy.DELIBERATE_PARTIAL_POSTER_FETCH_BUDGET_BYTES <
                ArchiveEntryThumbnailPolicy.MAX_VIDEO_ENTRY_BYTES
        )
    }

    // ---- audio cover art (vc189 Note 36) ----

    @Test
    fun `audio entries are eligible for partial-fetch cover art at any size`() {
        // In-zip audios generate from their embedded artwork by PARTIAL
        // FETCH ONLY — the tags sit at the file head, the budget bounds the
        // cost, so there is no size cap (a 300 MB audiobook chapter is as
        // eligible as a 3 MB song) and the whole-entry rules never apply.
        assertTrue(ArchiveEntryThumbnailPolicy.isAudioEligible(info(name = "song.mp3", sizeBytes = 3_000_000)))
        assertTrue(
            ArchiveEntryThumbnailPolicy.isAudioEligible(
                info(name = "chapter.m4b", sizeBytes = 300L * 1024 * 1024)
            )
        )
        assertTrue(ArchiveEntryThumbnailPolicy.isAudioEntryName("a/b/track.FLAC"))
        assertTrue(
            ArchiveEntryThumbnailPolicy.isAudioEligibleByListing("song.ogg", 1, isDirectory = false)
        )
        assertFalse(
            ArchiveEntryThumbnailPolicy.isAudioEligibleByListing("song.mp3", 0, isDirectory = false)
        )
        assertFalse(
            ArchiveEntryThumbnailPolicy.isAudioEligibleByListing("music/", 100, isDirectory = true)
        )
        // The parsed-record tail rules still apply.
        assertFalse(
            ArchiveEntryThumbnailPolicy.isAudioEligible(
                info(name = "song.mp3", sizeBytes = 100, isEncrypted = true)
            )
        )
        assertFalse(
            ArchiveEntryThumbnailPolicy.isAudioEligible(
                info(name = "song.mp3", sizeBytes = 100, method = 9)
            )
        )
        // Audio is NOT whole-entry eligible and NOT in the video classes:
        // exactly one route (partial fetch) owns it.
        assertFalse(ArchiveEntryThumbnailPolicy.isEligible(info(name = "song.mp3", sizeBytes = 3_000_000)))
        assertFalse(
            ArchiveEntryThumbnailPolicy.isEligibleByListing("song.mp3", 3_000_000, isDirectory = false)
        )
        assertFalse(
            ArchiveEntryThumbnailPolicy.isPartialVideoEligible(
                info(name = "song.mp3", sizeBytes = 600L * 1024 * 1024)
            )
        )
    }

    // ---- video free-space preflight (vc188) ----

    @Test
    fun `video thumbnail free-space preflight needs the entry plus the margin`() {
        val margin = ArchiveEntryThumbnailPolicy.VIDEO_THUMBNAIL_SPACE_MARGIN_BYTES
        assertEquals(16L * 1024 * 1024, margin)
        val size = 10L * 1024 * 1024
        assertTrue(ArchiveEntryThumbnailPolicy.videoThumbnailFitsInFreeSpace(size, size + margin))
        assertTrue(
            ArchiveEntryThumbnailPolicy.videoThumbnailFitsInFreeSpace(size, size + margin + 1)
        )
        assertTrue(ArchiveEntryThumbnailPolicy.videoThumbnailFitsInFreeSpace(0, margin))
        assertFalse(ArchiveEntryThumbnailPolicy.videoThumbnailFitsInFreeSpace(size, size))
        assertFalse(
            ArchiveEntryThumbnailPolicy.videoThumbnailFitsInFreeSpace(size, size + margin - 1)
        )
        assertFalse(ArchiveEntryThumbnailPolicy.videoThumbnailFitsInFreeSpace(size, 0))
        // Overflow safety, mirroring the playback predicate's pins.
        assertFalse(
            ArchiveEntryThumbnailPolicy.videoThumbnailFitsInFreeSpace(Long.MAX_VALUE, Long.MAX_VALUE)
        )
        assertFalse(
            ArchiveEntryThumbnailPolicy.videoThumbnailFitsInFreeSpace(-1, Long.MAX_VALUE)
        )
    }

    @Test
    fun `svg entries are skipped`() {
        assertFalse(ArchiveEntryThumbnailPolicy.isEligible(info(name = "icon.svg")))
        assertFalse(ArchiveEntryThumbnailPolicy.isImageEntryName("icon.svgz"))
    }

    @Test
    fun `size cap boundary is inclusive at twenty mebibytes`() {
        val max = ArchiveEntryThumbnailPolicy.MAX_ENTRY_BYTES
        assertTrue(ArchiveEntryThumbnailPolicy.isEligible(info(sizeBytes = max)))
        assertFalse(ArchiveEntryThumbnailPolicy.isEligible(info(sizeBytes = max + 1)))
        assertFalse(ArchiveEntryThumbnailPolicy.isEligible(info(sizeBytes = 0)))
        // The listing-level pre-check agrees, so oversize rows never open a session.
        assertTrue(ArchiveEntryThumbnailPolicy.isEligibleByListing("a.jpg", max, isDirectory = false))
        assertFalse(ArchiveEntryThumbnailPolicy.isEligibleByListing("a.jpg", max + 1, isDirectory = false))
    }

    @Test
    fun `encrypted entries and unsupported methods are not eligible`() {
        assertFalse(ArchiveEntryThumbnailPolicy.isEligible(info(isEncrypted = true)))
        assertFalse(ArchiveEntryThumbnailPolicy.isEligible(info(method = 9))) // BZIP2
        assertFalse(ArchiveEntryThumbnailPolicy.isEligible(info(method = 14))) // LZMA
    }

    // ---- decode size (vc183 item 6) ----

    @Test
    fun `decode target is pinned at 256 pixels for the bigger slot`() {
        // The rendered slot grew 40dp -> 56dp in vc183; the decode target grew
        // with it but stays at this small end so decode cost (and fling-scroll
        // smoothness, the praised vc182 baseline) does not regress.
        assertEquals(256, ArchiveEntryThumbnailPolicy.THUMBNAIL_SIZE_PX)
    }

    // ---- cache keys ----

    @Test
    fun `cache key is stable for the same entry`() {
        val a = ArchiveEntryThumbnailPolicy.cacheKey("file-1", 3, 100, 90, 1234)
        val b = ArchiveEntryThumbnailPolicy.cacheKey("file-1", 3, 100, 90, 1234)
        assertEquals(a, b)
    }

    @Test
    fun `duplicate names get distinct keys via the listing index`() {
        val first = ArchiveEntryThumbnailPolicy.cacheKey("file-1", 3, 100, 90, 1234)
        val second = ArchiveEntryThumbnailPolicy.cacheKey("file-1", 4, 100, 90, 1234)
        assertNotEquals(first, second)
    }

    @Test
    fun `cache keys are kind-blind and hold for a video entry`() {
        // vc188: keys do not encode kind — a video entry's key follows the same
        // stability / index-distinctness / metadata-sensitivity rules, and one
        // entry index is exactly one entry, so no image key can collide with it.
        val a = ArchiveEntryThumbnailPolicy.cacheKey("file-1", 5, 40_000_000, 38_000_000, 777)
        val b = ArchiveEntryThumbnailPolicy.cacheKey("file-1", 5, 40_000_000, 38_000_000, 777)
        assertEquals(a, b)
        assertNotEquals(a, ArchiveEntryThumbnailPolicy.cacheKey("file-1", 6, 40_000_000, 38_000_000, 777))
        assertNotEquals(a, ArchiveEntryThumbnailPolicy.cacheKey("file-1", 5, 40_000_001, 38_000_000, 777))
        assertNotEquals(a, ArchiveEntryThumbnailPolicy.cacheKey("file-1", 5, 40_000_000, 38_000_000, 778))
    }

    @Test
    fun `changed entry metadata or archive yields a new key`() {
        val base = ArchiveEntryThumbnailPolicy.cacheKey("file-1", 3, 100, 90, 1234)
        assertNotEquals(base, ArchiveEntryThumbnailPolicy.cacheKey("file-1", 3, 101, 90, 1234))
        assertNotEquals(base, ArchiveEntryThumbnailPolicy.cacheKey("file-1", 3, 100, 91, 1234))
        assertNotEquals(base, ArchiveEntryThumbnailPolicy.cacheKey("file-1", 3, 100, 90, 1235))
        assertNotEquals(base, ArchiveEntryThumbnailPolicy.cacheKey("file-2", 3, 100, 90, 1234))
    }

    // ---- session: one central-directory parse for N extractions ----

    private class CountingSource(private val bytes: ByteArray) : MediaByteSource {
        var reads = 0
        override suspend fun size(): Long = bytes.size.toLong()
        override suspend fun read(position: Long, count: Int): ByteArray {
            reads++
            if (position >= bytes.size) return ByteArray(0)
            val end = minOf(position + count, bytes.size.toLong()).toInt()
            return bytes.copyOfRange(position.toInt(), end)
        }
        override fun close() = Unit
    }

    private fun storedZip(entries: List<Pair<String, ByteArray>>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            for ((name, data) in entries) {
                val entry = ZipEntry(name)
                entry.method = ZipEntry.STORED
                entry.size = data.size.toLong()
                entry.compressedSize = data.size.toLong()
                val crc = CRC32(); crc.update(data); entry.crc = crc.value
                zip.putNextEntry(entry)
                zip.write(data)
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    @Test
    fun `one session parses the central directory once for many extractions`() = runBlocking {
        val first = "first image bytes".toByteArray()
        val second = "second image bytes".toByteArray()
        val third = "third image bytes".toByteArray()
        val zip = storedZip(
            listOf("a.jpg" to first, "b.jpg" to second, "c.jpg" to third)
        )
        val source = CountingSource(zip)
        val session = ArchiveThumbnailSession(source)
        try {
            val entries = session.entries()
            assertEquals(listOf("a.jpg", "b.jpg", "c.jpg"), entries.map { it.name })
            val readsAfterFirstParse = source.reads
            assertTrue("listing read nothing", readsAfterFirstParse > 0)

            // A second listing is served from the session cache: zero new reads.
            assertEquals(entries, session.entries())
            assertEquals(readsAfterFirstParse, source.reads)

            // Extractions read only their own entry ranges and return verified bytes.
            val outB = File.createTempFile("thumb-session-b", ".bin")
            val outC = File.createTempFile("thumb-session-c", ".bin")
            try {
                session.extractEntry(entries[1], outB)
                session.extractEntry(entries[2], outC)
                assertArrayEquals(second, outB.readBytes())
                assertArrayEquals(third, outC.readBytes())
            } finally {
                outB.delete()
                outC.delete()
            }
            // Extraction must not have re-parsed: total reads stay far below a
            // second full listing (tail + central directory) per extraction.
            assertTrue(
                "extractions re-parsed the directory: ${source.reads} reads",
                source.reads <= readsAfterFirstParse + 4
            )
        } finally {
            session.close()
            session.close() // close is idempotent
        }
    }
}
