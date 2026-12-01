package com.drdisagree.teledrive.core.files

import java.io.File

/**
 * vc189 Note 13: the ONE ruler for every storage number.
 *
 * Storage screens claim physical space ("on this phone", "Physical storage
 * found"), so a file's size is its ALLOCATED bytes — the blocks it actually
 * occupies — never its logical length. TDLib's in-progress files under
 * `tdlib/files/temp` are sparse: ranged/streamed segment writes (the app's
 * own `DownloadFile(offset, limit)` seeks and ZIP-tail reads) set the length
 * to ≈ the full remote size while only the fetched segments occupy blocks.
 * Summing `length()` over those files counted ~9.9 GB of holes as bytes
 * against Android App info's 2.17 GB for the whole app.
 *
 * Platform actuals:
 *  - Android: `Os.stat(path).st_blocks * 512` — the same block accounting
 *    Android App info / `du` report.
 *  - Desktop: null — the JDK's unix attribute view exposes dev/ino but not
 *    st_blocks (verified JDK 17 + 25), so [allocatedBytes] falls back to
 *    `length()` there, as the Note 13 plan specifies off Android. Tests
 *    inject a `stat(1)`-backed measure to exercise the allocated ruler on
 *    the JVM (see CacheSnapshot's `measure` parameter).
 *
 * The DB is an index, never a measure: no DB `sizeBytes`, remote size or
 * TDLib progress figure may be substituted for this value anywhere.
 */

/** Allocated bytes for [file] on this platform, or null when unavailable. */
internal expect fun platformAllocatedBytes(file: File): Long?

/**
 * Stable identity of the underlying file object (device + inode), or null
 * when the platform cannot provide one. Two hardlinked names share one
 * identity and must be counted once, matching Android's accounting.
 */
internal expect fun platformFileIdentity(file: File): String?

/**
 * Allocated bytes for [file]; falls back to its logical length when the
 * platform cannot report allocation or the stat fails. Never negative,
 * never throws — a scan must complete even if individual stats fail.
 */
fun allocatedBytes(file: File): Long {
    val allocated = runCatching { platformAllocatedBytes(file) }.getOrNull()
    return (allocated ?: runCatching { file.length() }.getOrDefault(0L)).coerceAtLeast(0L)
}

/** Device+inode identity of [file], or null when unavailable. */
fun fileIdentityKey(file: File): String? =
    runCatching { platformFileIdentity(file) }.getOrNull()
