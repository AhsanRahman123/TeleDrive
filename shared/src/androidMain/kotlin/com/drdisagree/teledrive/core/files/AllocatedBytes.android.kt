package com.drdisagree.teledrive.core.files

import android.system.Os
import java.io.File

internal actual fun platformAllocatedBytes(file: File): Long? = runCatching {
    // st_blocks is counted in 512-byte units on Android/Linux.
    Os.stat(file.absolutePath).st_blocks * 512L
}.getOrNull()

internal actual fun platformFileIdentity(file: File): String? = runCatching {
    val stat = Os.stat(file.absolutePath)
    "${stat.st_dev}:${stat.st_ino}"
}.getOrNull()
