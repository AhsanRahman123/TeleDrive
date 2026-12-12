package com.drdisagree.teledrive.domain.model

/**
 * vc235 item 23: the Recent section's remembered state and ordering rules.
 *
 * Recent is "recently opened, and recently added". Opened history is ours
 * to remember ([RecentState.opened]); added comes from the file index
 * itself (DriveFile.addedAt), so a fresh install still shows what was
 * added lately before anything is opened here.
 *
 * Clearing must clear BOTH halves honestly: the opened list empties, and
 * [RecentState.clearedAtEpochMs] becomes a watermark — files added at or
 * before it stay out, files added or opened after it come back. Removing
 * one file works the same way per file ([RecentState.dismissed]): it stays
 * out until it is opened again or re-added after the dismissal.
 *
 * The whole state serialises to one string so it lives in the DataStore
 * settings store — which means the item 21 settings backup carries it as
 * remembered state with no extra work.
 */
data class RecentEntry(
    val fileId: String,
    val openedAtEpochMs: Long
)

data class RecentState(
    /** Most recently opened first, one entry per file, capped. */
    val opened: List<RecentEntry> = emptyList(),
    /** Files added at or before this moment do not show as recently added. */
    val clearedAtEpochMs: Long = 0L,
    /** fileId -> dismissal time; re-opening after it brings the file back. */
    val dismissed: Map<String, Long> = emptyMap()
) {
    fun recordOpened(fileId: String, nowEpochMs: Long): RecentState = copy(
        opened = (listOf(RecentEntry(fileId, nowEpochMs)) +
            opened.filterNot { it.fileId == fileId }).take(MAX_OPENED),
        dismissed = dismissed - fileId
    )

    fun dismiss(fileIds: Collection<String>, nowEpochMs: Long): RecentState = copy(
        opened = opened.filterNot { it.fileId in fileIds },
        dismissed = (dismissed + fileIds.associateWith { nowEpochMs })
            .entries.sortedByDescending { it.value }
            .take(MAX_DISMISSED)
            .associate { it.key to it.value }
    )

    fun cleared(nowEpochMs: Long): RecentState = RecentState(
        opened = emptyList(),
        clearedAtEpochMs = nowEpochMs,
        dismissed = emptyMap()
    )

    companion object {
        const val MAX_OPENED = 200
        const val MAX_DISMISSED = 200
    }
}

/**
 * One row of the Recent listing: the file, when it last became recent
 * (opened or added, whichever is later), and which of the two that was.
 */
data class RecentFile(
    val file: DriveFile,
    val recentAtEpochMs: Long,
    val wasOpened: Boolean
)

/**
 * Merges opened history with recently added files into the Recent listing,
 * newest first. Pure: the caller supplies the files it could resolve
 * (opened ids may point at files that no longer exist — those simply do
 * not appear) and the recently-added candidates from the index.
 *
 * Trashed, hidden and archived files never show, matching the Home recent
 * strip: Recent must not become a back door into places the user put away.
 */
fun mergeRecentFiles(
    state: RecentState,
    openedFiles: List<DriveFile>,
    recentlyAdded: List<DriveFile>,
    limit: Int = RecentState.MAX_OPENED
): List<RecentFile> {
    val openedAtById = state.opened.associate { it.fileId to it.openedAtEpochMs }
    val byId = LinkedHashMap<String, DriveFile>()
    (openedFiles + recentlyAdded).forEach { file -> if (file.id !in byId) byId[file.id] = file }
    return byId.values
        .filter { file -> file.trashedAt == null && !file.isHidden && !file.isArchived }
        .mapNotNull { file ->
            val openedAt = openedAtById[file.id]
            val dismissedAt = state.dismissed[file.id]
            val addedCounts = file.addedAt > state.clearedAtEpochMs &&
                (dismissedAt == null || file.addedAt > dismissedAt)
            val recentAt = maxOf(
                openedAt ?: Long.MIN_VALUE,
                if (addedCounts) file.addedAt else Long.MIN_VALUE
            )
            if (recentAt == Long.MIN_VALUE) {
                null
            } else {
                RecentFile(
                    file = file,
                    recentAtEpochMs = recentAt,
                    wasOpened = openedAt != null && openedAt >= file.addedAt
                )
            }
        }
        .sortedWith(
            compareByDescending<RecentFile> { it.recentAtEpochMs }
                .thenBy { it.file.name.lowercase() }
        )
        .take(limit)
}

/** Serialises [RecentState] for the settings store. Tolerant on read: a
 * damaged line is skipped, never a crash and never a wiped history. */
object RecentStateCodec {

    private const val HEADER = "recent-v1"

    fun encode(state: RecentState): String = buildString {
        append(HEADER).append('\n')
        append("cleared\t").append(state.clearedAtEpochMs).append('\n')
        state.opened.forEach { entry ->
            append("opened\t").append(entry.openedAtEpochMs).append('\t')
                .append(escape(entry.fileId)).append('\n')
        }
        state.dismissed.forEach { (fileId, at) ->
            append("dismissed\t").append(at).append('\t').append(escape(fileId)).append('\n')
        }
    }

    fun decode(text: String?): RecentState {
        if (text.isNullOrBlank()) return RecentState()
        val lines = text.lineSequence().iterator()
        if (!lines.hasNext() || lines.next() != HEADER) return RecentState()
        var clearedAt = 0L
        val opened = mutableListOf<RecentEntry>()
        val seenOpened = mutableSetOf<String>()
        val dismissed = LinkedHashMap<String, Long>()
        lines.forEach { line ->
            val parts = line.split('\t')
            if (parts.size < 2) return@forEach
            when (parts[0]) {
                "cleared" -> clearedAt = parts[1].toLongOrNull() ?: clearedAt
                "opened" -> {
                    val at = parts.getOrNull(1)?.toLongOrNull() ?: return@forEach
                    val id = parts.getOrNull(2)?.let(::unescape)?.takeIf { it.isNotEmpty() }
                        ?: return@forEach
                    if (seenOpened.add(id)) opened += RecentEntry(id, at)
                }
                "dismissed" -> {
                    val at = parts.getOrNull(1)?.toLongOrNull() ?: return@forEach
                    val id = parts.getOrNull(2)?.let(::unescape)?.takeIf { it.isNotEmpty() }
                        ?: return@forEach
                    dismissed[id] = at
                }
            }
        }
        return RecentState(
            opened = opened.sortedByDescending { it.openedAtEpochMs }
                .take(RecentState.MAX_OPENED),
            clearedAtEpochMs = clearedAt,
            dismissed = dismissed.entries.sortedByDescending { it.value }
                .take(RecentState.MAX_DISMISSED)
                .associate { it.key to it.value }
        )
    }

    private fun escape(value: String): String =
        value.replace("\\", "\\\\").replace("\t", "\\t").replace("\n", "\\n")

    private fun unescape(value: String): String {
        if ('\\' !in value) return value
        val out = StringBuilder(value.length)
        var i = 0
        while (i < value.length) {
            val c = value[i]
            if (c == '\\' && i + 1 < value.length) {
                when (value[i + 1]) {
                    't' -> out.append('\t')
                    'n' -> out.append('\n')
                    '\\' -> out.append('\\')
                    else -> out.append(value[i + 1])
                }
                i += 2
            } else {
                out.append(c)
                i++
            }
        }
        return out.toString()
    }
}
