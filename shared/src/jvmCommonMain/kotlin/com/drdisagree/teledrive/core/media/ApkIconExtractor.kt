package com.drdisagree.teledrive.core.media

import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipFile

internal expect fun platformApkIconBytes(file: File): ByteArray?

object ApkIconExtractor {

    /**
     * The platform renders the true adaptive icon where it can; elsewhere the best-scoring image in
     * the archive stands in.
     */
    fun extractIconBytes(file: File): ByteArray? {
        if (!file.exists() || !file.isFile) return null
        platformApkIconBytes(file)?.takeIf { it.isNotEmpty() }?.let { return it }
        return zipEntryIconBytes(file)
    }

    private fun zipEntryIconBytes(file: File): ByteArray? = runCatching {
        ZipFile(file).use { zip ->
            var bestEntry: ZipEntry? = null
            var maxScore = -1L
            val entries = zip.entries()
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                val name = entry.name.lowercase()
                val isImage = name.endsWith(".png") || name.endsWith(".webp") ||
                        name.endsWith(".jpg") || name.endsWith(".jpeg")
                if (!isImage) continue

                val priority = when {
                    name.contains("ic_launcher") -> 100
                    name.contains("app_icon") -> 50
                    name.contains("icon") -> 20
                    name.contains("res/mipmap") || name.contains("res/drawable") -> 10
                    else -> 1
                }
                val score = priority * 1_000_000L + entry.size
                if (score > maxScore) {
                    maxScore = score
                    bestEntry = entry
                }
            }
            bestEntry?.let { entry ->
                // vc189 Note 17 §5.1.4: cap the read — the old unbounded
                // readBytes() let a huge/corrupt image entry OOM the upload
                // preparation. An icon larger than this is not an icon.
                if (entry.size > MAX_ICON_BYTES) return@let null
                zip.getInputStream(entry).use { stream ->
                    val out = java.io.ByteArrayOutputStream()
                    val buffer = ByteArray(64 * 1024)
                    var total = 0
                    while (true) {
                        val read = stream.read(buffer)
                        if (read < 0) break
                        total += read
                        if (total > MAX_ICON_BYTES) return@let null
                        out.write(buffer, 0, read)
                    }
                    out.toByteArray()
                }
            }
        }
    }.getOrNull()

    /** Sane upper bound for a launcher icon read out of an APK (vc189 Note 17). */
    private const val MAX_ICON_BYTES = 4 * 1024 * 1024
}
