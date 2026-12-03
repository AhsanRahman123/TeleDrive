package com.drdisagree.teledrive.core.archive

import com.drdisagree.teledrive.core.media.LocalFileByteSource
import java.io.File
import java.io.RandomAccessFile
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * vc203 harness for the moov-at-tail poster fix — NOT a CI test: it
 * runs only when a synthetic fixture and ffmpeg are present, and is
 * skipped (JUnit assumption) everywhere else.
 *
 * The fixture (regenerable in seconds): a 5 s testsrc2 MP4 muxed the
 * standard way (moov at the END), its mdat box extended with ~96 MiB of
 * zero padding INSIDE mdat after the samples (sample offsets unchanged,
 * moov lands at ~97.3 MiB — beyond the 64 MiB head bound), zipped with
 * DEFLATE. Generation (bash + python3 + ffmpeg):
 *   ffmpeg -f lavfi -i testsrc2=size=640x360:rate=30:duration=5 \
 *     -c:v libx264 -preset ultrafast -b:v 2M base.mp4
 *   # python: rebuild boxes, mdat size += 96 MiB, append zero padding
 *   # inside mdat, keep moov last -> padded.mp4 (~102,003,090 bytes)
 *   # python zipfile: ZIP_DEFLATED, arcname movie.mp4 -> poster.zip
 *
 * Run with the fixture path as a test-JVM system property, e.g.:
 *   JAVA_TOOL_OPTIONS=-Dposter.moov.zip=/path/to/poster.zip \
 *     ./gradlew :shared:desktopTest --tests "*PosterMoovTailHarnessTest*"
 *
 * What it proves, using the PRODUCTION [ZipEntryRangeReader] and ffmpeg
 * as the stand-in for Android's MediaMetadataRetriever (both are
 * box-walking MP4 parsers with the same head/index/sample access
 * pattern):
 * 1. The vc202 serve (head prefix only, written as a plain file) FAILS
 *    on the fixture, and fails with "moov atom not found" — the
 *    hypothesised mechanism, not a generic decode error.
 * 2. The vc203 serve (head + tail windows at true offsets in a sparse
 *    file of the entry's full length) yields a frame, byte-identical
 *    to the frame grabbed from the fully extracted entry.
 * 3. PLANTED FAILURE: the same window copy with the tail window
 *    disabled (tailMaxBytes = 0) fails again — the tail window is the
 *    active ingredient.
 */
class PosterMoovTailHarnessTest {

    private fun ffmpegGrab(input: File, frameOut: File): Pair<Int, String> {
        val process = ProcessBuilder(
            "ffmpeg", "-y", "-i", input.absolutePath,
            "-frames:v", "1", frameOut.absolutePath
        ).redirectErrorStream(true).start()
        val output = process.inputStream.readBytes().toString(Charsets.UTF_8)
        check(process.waitFor(120, TimeUnit.SECONDS)) { "ffmpeg timed out" }
        return process.exitValue() to output
    }

    private fun ffmpegAvailable(): Boolean = try {
        ProcessBuilder("ffmpeg", "-version").start().waitFor() == 0
    } catch (failure: Exception) {
        false
    }

    @Test
    fun `moov at tail - prefix fails, two windows succeed, tail disabled fails again`() {
        val zipPath = System.getProperty("poster.moov.zip")
        assumeTrue("poster.moov.zip not set — harness skipped", !zipPath.isNullOrBlank())
        val zipFile = File(zipPath!!)
        assumeTrue("fixture missing: $zipPath", zipFile.isFile)
        assumeTrue("ffmpeg not available — harness skipped", ffmpegAvailable())

        val workDir = File.createTempFile("moov-harness-", "").let {
            it.delete(); it.mkdirs(); it
        }
        try {
            runBlocking {
                val source = LocalFileByteSource(zipFile)
                try {
                    val zipReader = ZipArchiveReader(source)
                    val entry = zipReader.entries().single { !it.isDirectory }
                    assertEquals("movie.mp4", entry.name)
                    assertEquals(ArchiveEntryThumbnailPolicy.METHOD_DEFLATE, entry.method)
                    assertTrue(
                        "fixture entry must exceed the 64 MiB head bound",
                        entry.sizeBytes > ArchiveEntryThumbnailPolicy.PARTIAL_POSTER_PREFIX_BYTES
                    )
                    val dataStart = zipReader.entryDataStart(entry)
                    fun newReader() = ZipEntryRangeReader(
                        entrySizeBytes = entry.sizeBytes,
                        entryCompressedBytes = entry.compressedBytes,
                        method = entry.method,
                        dataStart = dataStart,
                        fetchBudgetBytes =
                            ArchiveEntryThumbnailPolicy.DELIBERATE_PARTIAL_POSTER_FETCH_BUDGET_BYTES,
                        rangeRead = { position, count -> source.read(position, count) }
                    )

                    // (1) vc202 serve: head prefix only, as a plain file.
                    val prefixFile = File(workDir, "prefix.mp4")
                    prefixFile.outputStream().buffered().use { out ->
                        newReader().copyPrefixTo(
                            ArchiveEntryThumbnailPolicy.PARTIAL_POSTER_PREFIX_BYTES
                        ) { bytes, count -> out.write(bytes, 0, count) }
                    }
                    val (prefixExit, prefixLog) = ffmpegGrab(
                        prefixFile, File(workDir, "prefix-frame.png")
                    )
                    assertTrue("prefix serve unexpectedly decoded", prefixExit != 0)
                    assertTrue(
                        "prefix failure must be the moov mechanism, log was: $prefixLog",
                        prefixLog.contains("moov atom not found")
                    )

                    // (2) vc203 serve: head + tail windows, sparse, true offsets.
                    val windowsFile = File(workDir, "windows.mp4")
                    RandomAccessFile(windowsFile, "rw").use { sparse ->
                        sparse.setLength(entry.sizeBytes)
                        newReader().copyHeadAndTailTo(
                            ArchiveEntryThumbnailPolicy.PARTIAL_POSTER_PREFIX_BYTES,
                            ArchiveEntryThumbnailPolicy.PARTIAL_POSTER_TAIL_BYTES
                        ) { offset, bytes, start, count ->
                            sparse.seek(offset)
                            sparse.write(bytes, start, count)
                        }
                    }
                    assertEquals(entry.sizeBytes, windowsFile.length())
                    val windowsFrame = File(workDir, "windows-frame.png")
                    val (windowsExit, windowsLog) = ffmpegGrab(windowsFile, windowsFrame)
                    assertTrue(
                        "two-window serve failed to decode: $windowsLog",
                        windowsExit == 0 && windowsFrame.length() > 0
                    )

                    // The grabbed frame must be THE frame: identical to
                    // the one from the fully extracted entry.
                    val fullFile = File(workDir, "full.mp4")
                    fullFile.outputStream().buffered().use { out ->
                        zipReader.extract(entry, out)
                    }
                    val fullFrame = File(workDir, "full-frame.png")
                    val (fullExit, _) = ffmpegGrab(fullFile, fullFrame)
                    assertTrue("full entry failed to decode", fullExit == 0)
                    assertTrue(
                        "two-window frame differs from the full-entry frame",
                        windowsFrame.readBytes().contentEquals(fullFrame.readBytes())
                    )

                    // (3) PLANTED FAILURE: tail window disabled -> red again.
                    val plantedFile = File(workDir, "planted.mp4")
                    RandomAccessFile(plantedFile, "rw").use { sparse ->
                        sparse.setLength(entry.sizeBytes)
                        newReader().copyHeadAndTailTo(
                            ArchiveEntryThumbnailPolicy.PARTIAL_POSTER_PREFIX_BYTES,
                            tailMaxBytes = 0L
                        ) { offset, bytes, start, count ->
                            sparse.seek(offset)
                            sparse.write(bytes, start, count)
                        }
                    }
                    val (plantedExit, _) = ffmpegGrab(
                        plantedFile, File(workDir, "planted-frame.png")
                    )
                    assertTrue("tail-disabled serve unexpectedly decoded", plantedExit != 0)
                } finally {
                    source.close()
                }
            }
        } finally {
            workDir.deleteRecursively()
        }
    }
}
