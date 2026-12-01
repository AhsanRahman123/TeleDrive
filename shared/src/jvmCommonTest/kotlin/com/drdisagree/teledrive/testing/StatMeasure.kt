package com.drdisagree.teledrive.testing

import java.io.File
import org.junit.Assume.assumeTrue

/**
 * vc189 Note 13 test ruler: allocated bytes via the OS `stat(1)` tool
 * (st_blocks × 512 on Linux). The diagnosis suggested the JDK's
 * `unix:blocks` attribute as the oracle, but that attribute does not exist
 * in the JDK's unix view (verified on JDK 17 and 25 — the supported keys
 * are dev/ino/mode/uid/gid/size/times, no blocks), so tests read the same
 * kernel figure through `stat` instead. This is independent of the
 * production measure (Android `Os.stat`, desktop length fallback).
 */
fun statAllocatedBytes(file: File): Long {
    val blocks = ProcessBuilder("stat", "-c", "%b", file.absolutePath)
        .redirectErrorStream(true)
        .start()
        .inputStream.bufferedReader().readText().trim().toLong()
    return blocks * 512L
}

/** Skip the calling test when the `stat`-backed ruler is unavailable. */
fun assumeStatMeasureAvailable() {
    val linux = System.getProperty("os.name").contains("Linux", ignoreCase = true)
    val works = linux && runCatching {
        statAllocatedBytes(File.createTempFile("stat-probe", ".tmp").apply { deleteOnExit() })
    }.isSuccess
    assumeTrue("stat(1) allocated-bytes ruler unavailable on this host", works)
}
