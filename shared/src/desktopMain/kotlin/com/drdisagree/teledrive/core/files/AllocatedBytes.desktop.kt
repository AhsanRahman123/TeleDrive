package com.drdisagree.teledrive.core.files

import java.io.File
import java.nio.file.Files

internal actual fun platformAllocatedBytes(file: File): Long? {
    // The JDK's unix attribute view exposes dev/ino but NOT st_blocks (verified
    // on JDK 17 and 25 in this VM), and production code does not shell out to
    // `stat`. Desktop therefore keeps the logical-length fallback, exactly as
    // the Note 13 plan specifies for non-Android platforms; the sparse-temp
    // semantics being fixed live on Android, whose actual uses Os.stat.
    return null
}

internal actual fun platformFileIdentity(file: File): String? = runCatching {
    val dev = Files.getAttribute(file.toPath(), "unix:dev") as? Number ?: return null
    val ino = Files.getAttribute(file.toPath(), "unix:ino") as? Number ?: return null
    "${dev.toLong()}:${ino.toLong()}"
}.getOrNull()
