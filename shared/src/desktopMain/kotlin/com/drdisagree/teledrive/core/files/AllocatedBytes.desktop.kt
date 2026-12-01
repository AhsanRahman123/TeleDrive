package com.drdisagree.teledrive.core.files

import java.io.File
import java.nio.file.Files

internal actual fun platformAllocatedBytes(file: File): Long? = runCatching {
    // POSIX desktops expose the same block accounting as Android; where the
    // attribute is unavailable (e.g. Windows) return null so the caller
    // falls back to the logical length, as before.
    (Files.getAttribute(file.toPath(), "unix:blocks") as? Number)?.toLong()?.times(512L)
}.getOrNull()

internal actual fun platformFileIdentity(file: File): String? = runCatching {
    val dev = Files.getAttribute(file.toPath(), "unix:dev") as? Number ?: return null
    val ino = Files.getAttribute(file.toPath(), "unix:ino") as? Number ?: return null
    "${dev.toLong()}:${ino.toLong()}"
}.getOrNull()
