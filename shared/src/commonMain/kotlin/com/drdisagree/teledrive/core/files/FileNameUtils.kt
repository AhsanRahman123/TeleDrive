package com.drdisagree.teledrive.core.files

object FileNameUtils {

    private val invalidChars = Regex("[\\\\/:*?\"<>|\\x00-\\x1F]")

    fun sanitize(name: String): String {
        // vc240 item 6: a dot-only name (".", "..", "...") is a path
        // segment, not a file name — as a folder segment it traverses
        // out of the download root. It becomes the placeholder instead.
        // ".hidden" is a real name and stays.
        val cleaned = invalidChars.replace(name.trim(), "_").take(255)
            .trimEnd('.', ' ')
        return cleaned.ifEmpty { "unnamed" }
    }

    /**
     * vc240 item 6: the safe segments of a relative folder path.
     * Dot segments are dropped (never resolved), every other segment
     * is sanitized, so joining the result under a root cannot escape
     * that root — however the path was spelled ("/" or "\\").
     */
    fun safeRelativeSegments(path: String?): List<String> =
        path?.split('/', '\\')
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() && it != "." && it != ".." }
            ?.map { sanitize(it) }
            .orEmpty()

    fun extensionOf(name: String): String = name.substringAfterLast('.', "")

    fun baseNameOf(name: String): String = name.substringBeforeLast('.', name)

    /** Produces "name (1).ext", "name (2).ext", ... until [exists] returns false. */
    fun uniqueName(desired: String, exists: (String) -> Boolean): String {
        if (!exists(desired)) return desired
        val base = baseNameOf(desired)
        val ext = extensionOf(desired)
        var index = 1
        while (true) {
            val candidate = if (ext.isEmpty()) "$base ($index)" else "$base ($index).$ext"
            if (!exists(candidate)) return candidate
            index++
        }
    }
}
