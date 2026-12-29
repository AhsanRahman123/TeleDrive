package com.drdisagree.teledrive.domain.model

/**
 * vc235 item 22: space used per channel, broken down by file kind.
 *
 * The numbers come from the local file index (the same rows every listing
 * reads) — counting them downloads nothing and scans no channel. That also
 * bounds their honesty: a channel that was never indexed on this device
 * can only report the files the index knows, which the screen says out
 * loud instead of presenting a partial count as the whole channel.
 *
 * Hidden and archived files count: they still occupy the channel. Trashed
 * files are reported separately — they occupy the channel until the trash
 * is emptied, but they are not part of the library the user is keeping.
 */

/** One raw index aggregate row: one channel (null = no channel), one kind. */
data class ChannelKindUsage(
    val chatId: Long?,
    val category: FileCategory,
    val fileCount: Int,
    val totalBytes: Long,
    val trashedCount: Int,
    val trashedBytes: Long
)

/** One kind's share of one channel, zero-filled so every kind always shows. */
data class KindUsage(
    val category: FileCategory,
    val fileCount: Int,
    val totalBytes: Long
) {
    /** Share of [channelBytes] in 0f..1f; 0 when the channel is empty. */
    fun shareOf(channelBytes: Long): Float =
        if (channelBytes <= 0L) 0f else (totalBytes.toFloat() / channelBytes).coerceIn(0f, 1f)
}

/** One channel's full breakdown, ready to render. */
data class ChannelStorageUsage(
    /** Null for files that belong to no channel (local-only rows). */
    val chatId: Long?,
    /** The registry entry when this channel is known; null for local-only
     * rows and for index rows whose channel is no longer registered. */
    val channel: DriveChannel?,
    /** Every kind, in [FileCategory] order, zeros included. */
    val kinds: List<KindUsage>,
    val totalFiles: Int,
    val totalBytes: Long,
    val trashedFiles: Int,
    val trashedBytes: Long
) {
    val isLocalOnly: Boolean get() = chatId == null

    /** True when the index may not know every file in this channel yet. */
    val indexMayBeIncomplete: Boolean
        get() = channel != null && !channel.isIndexed
}

/**
 * Groups raw [rows] per channel, joins the channel registry for names, and
 * orders the result: the active channel first, then the rest by size, with
 * the local-only bucket last. Registered channels with no indexed files
 * still appear (all zeros) so "this channel is empty here" is visible
 * instead of the channel silently missing.
 */
fun aggregateStorageByKind(
    rows: List<ChannelKindUsage>,
    channels: List<DriveChannel>
): List<ChannelStorageUsage> {
    val channelsById = channels.associateBy { it.chatId }
    val rowsByChat = rows.groupBy { it.chatId }
    val chatIds = (rowsByChat.keys + channelsById.keys).distinct()
    return chatIds
        .map { chatId ->
            val chatRows = rowsByChat[chatId].orEmpty()
            val kinds = FileCategory.entries.map { category ->
                val matching = chatRows.filter { it.category == category }
                KindUsage(
                    category = category,
                    fileCount = matching.sumOf { it.fileCount },
                    totalBytes = matching.sumOf { it.totalBytes }
                )
            }
            ChannelStorageUsage(
                chatId = chatId,
                channel = chatId?.let { channelsById[it] },
                kinds = kinds,
                totalFiles = kinds.sumOf { it.fileCount },
                totalBytes = kinds.sumOf { it.totalBytes },
                trashedFiles = chatRows.sumOf { it.trashedCount },
                trashedBytes = chatRows.sumOf { it.trashedBytes }
            )
        }
        .sortedWith(
            compareByDescending<ChannelStorageUsage> { it.channel?.isActive == true }
                .thenBy { it.isLocalOnly }
                .thenByDescending { it.totalBytes }
                .thenBy { it.channel?.displayName?.lowercase().orEmpty() }
        )
}

/**
 * vc278 Note 80: the renderable breakdown. Channels with no indexed
 * files (the all-zero "All Google Drive" table) and kinds with no
 * files are dropped instead of rendering zero rows beside the real
 * 12,077-file library; every remaining count is scope-labelled by
 * its channel card. An all-zero library stays empty so the screen
 * shows its honest empty state.
 */
fun visibleStorageByKind(
    channels: List<ChannelStorageUsage>
): List<ChannelStorageUsage> = channels
    .filter { it.totalFiles > 0 || it.trashedFiles > 0 }
    .map { usage ->
        usage.copy(kinds = usage.kinds.filter { it.fileCount > 0 })
    }
