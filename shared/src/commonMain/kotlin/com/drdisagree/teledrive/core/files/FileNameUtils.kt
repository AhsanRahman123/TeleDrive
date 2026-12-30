package com.drdisagree.teledrive.core.files

object FileNameUtils {

    private val invalidChars = Regex("[\\\\/:*?\"<>|\\x00-\\x1F]")

    fun sanitize(name: String): String {
        // vc240 item 6: a dot-only name (".", "..", "...") is a path
        // segment, not a file name — as a folder segment it traverses
        // out of the download root. It becomes the placeholder instead.
        // ".hidden" is a real name and stays.
        val cleaned = truncateToByteLimit(
            invalidChars.replace(name.trim(), "_")
        ).trimEnd('.', ' ')
        return cleaned.ifEmpty { "unnamed" }
    }

    /**
     * Plain notice when [name] cannot be used as typed
     * (2026-12-24): "11598/5" silently became "11598_5".
     * Null when the name is fine as-is.
     */
    fun sanitizedNameNotice(name: String): String? {
        val trimmed = name.trim()
        if (trimmed.isEmpty()) return null
        val clean = sanitize(trimmed)
        if (clean == trimmed) return null
        return "Names cannot contain / \\ : * ? \" < > | — " +
            "this will be saved as \"$clean\""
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

    /** Filesystems cap one name at 255 BYTES; 255 Bengali/emoji chars
     * is 3-4x that and file creation simply fails. Truncate by UTF-8
     * bytes, keeping the extension, never splitting a code point. */
    fun truncateToByteLimit(name: String, maxBytes: Int = 255): String {
        if (utf8Length(name) <= maxBytes) return name
        val ext = extensionOf(name)
        val suffix = if (ext.isNotEmpty() && utf8Length(ext) + 1 < maxBytes) ".$ext" else ""
        val base = if (suffix.isEmpty()) name else baseNameOf(name)
        val budget = maxBytes - utf8Length(suffix)
        val out = StringBuilder()
        var used = 0
        var i = 0
        while (i < base.length) {
            // Pure-Kotlin code point walk (commonMain has no java.lang).
            val pair = base[i].isHighSurrogate() &&
                i + 1 < base.length && base[i + 1].isLowSurrogate()
            val cpBytes = if (pair) 4 else utf8Length(base[i].code)
            if (used + cpBytes > budget) break
            out.append(base[i])
            if (pair) out.append(base[i + 1])
            used += cpBytes
            i += if (pair) 2 else 1
        }
        return out.toString().trimEnd('.', ' ') + suffix
    }

    private fun utf8Length(text: String): Int =
        text.sumOf { ch ->
            when {
                ch.code < 0x80 -> 1
                ch.code < 0x800 -> 2
                ch.isHighSurrogate() || ch.isLowSurrogate() -> 2 // pair = 4
                else -> 3
            }
        }

    private fun utf8Length(codePoint: Int): Int = when {
        codePoint < 0x80 -> 1
        codePoint < 0x800 -> 2
        codePoint < 0x10000 -> 3
        else -> 4
    }

    fun extensionOf(name: String): String = name.substringAfterLast('.', "")

    fun baseNameOf(name: String): String = name.substringBeforeLast('.', name)

    /** True for [desired] itself and its "name (n).ext" unique-name copies. */
    fun isCopyOf(name: String, desired: String): Boolean {
        if (name == desired) return true
        val base = baseNameOf(desired)
        val ext = extensionOf(desired)
        val suffix = if (ext.isEmpty()) ")" else ").$ext"
        if (!name.startsWith("$base (") || !name.endsWith(suffix)) return false
        val start = base.length + 2
        val end = name.length - suffix.length
        if (start >= end) return false
        return name.substring(start, end).all { it.isDigit() }
    }

    /** Produces "name (1).ext", "name (2).ext", ... until [exists] returns false. */
    fun uniqueName(desired: String, exists: (String) -> Boolean): String {
        if (!exists(desired)) return desired
        val base = baseNameOf(desired)
        val ext = extensionOf(desired)
        var index = 1
        while (true) {
            // Truncate the base, never the counter: cutting the counter
            // would yield the same candidate forever.
            val suffix = if (ext.isEmpty()) " ($index)" else " ($index).$ext"
            val fittedBase = truncateToByteLimit(base, 255 - utf8Length(suffix))
            val candidate = fittedBase + suffix
            if (!exists(candidate)) return candidate
            index++
        }
    }
}
