package com.drdisagree.teledrive.core.files

/**
 * vc235 item 20: the universal last-position memory, kept as ONE small
 * string in preferences so it is written continuously (DataStore survives
 * force stop / crash / battery death) and reset in one tap from Settings.
 *
 * Format: one `key=value` per line; keys and values are percent-escaped for
 * `%`, `=` and newline so folder ids / search queries can never corrupt the
 * map. Decoding is forgiving: malformed lines are skipped, never a crash —
 * a remembered place that no longer parses simply restores to root.
 *
 * Keys in use (writers/readers own their namespace):
 *  - `files.kind.<place>` / `files.subtree.<place>` — item 17 per place
 *  - `files.scroll.<place>` — "index,offset" first visible item
 *  - `nav.section` — last top-level section
 *  - `search.query` — last search text
 *  - `viewer.<fileId>` — "page,zoomPercent" where safe
 *  - `sort.<surface>` / `scroll.<surface>` / `place.<surface>` — vc277
 *    per-surface sort + scroll + place memory (see SortMemory)
 */
object BrowsingState {

    fun decode(raw: String): Map<String, String> {
        if (raw.isBlank()) return emptyMap()
        val result = LinkedHashMap<String, String>()
        raw.split('\n').forEach { line ->
            val eq = line.indexOf('=')
            if (eq <= 0) return@forEach
            val key = unescape(line.substring(0, eq))
            val value = unescape(line.substring(eq + 1))
            if (key.isNotEmpty()) result[key] = value
        }
        return result
    }

    fun encode(state: Map<String, String>): String =
        state.entries
            .sortedBy { it.key }
            .joinToString("\n") { "${escape(it.key)}=${escape(it.value)}" }

    /** [raw] with [key] set to [value], or removed when [value] is null/blank. */
    fun put(raw: String, key: String, value: String?): String {
        val state = decode(raw).toMutableMap()
        if (value.isNullOrBlank()) state.remove(key) else state[key] = value
        return encode(state)
    }

    fun get(raw: String, key: String): String? = decode(raw)[key]

    private fun escape(value: String): String = buildString(value.length) {
        value.forEach { c ->
            when (c) {
                '%' -> append("%25")
                '=' -> append("%3D")
                '\n' -> append("%0A")
                '\r' -> append("%0D")
                else -> append(c)
            }
        }
    }

    private fun unescape(value: String): String {
        if ('%' !in value) return value
        val out = StringBuilder(value.length)
        var i = 0
        while (i < value.length) {
            val hex = if (value[i] == '%' && i + 2 < value.length) {
                value.substring(i + 1, i + 3)
            } else {
                null
            }
            val decoded = hex?.toIntOrNull(16)?.toChar()
            if (decoded != null) {
                out.append(decoded)
                i += 3
            } else {
                out.append(value[i])
                i++
            }
        }
        return out.toString()
    }
}
