package com.drdisagree.teledrive.core.transfer

import java.util.Locale

/**
 * vc273 (finding 19): the live transfer notification, in the
 * LocalSend shape Pranto named — live percent, done/total
 * size, time left counting down, live speed — for uploads and
 * downloads alike, from the same byte totals the island and
 * Transfers screen show, so the numbers agree everywhere.
 * Pure text building; the worker owns throttling and posting.
 */
data class TransferNotificationContent(
    val title: String,
    val text: String,
    val bigText: String,
    val percent: Int
)

fun transferNotificationContent(
    uploading: Boolean,
    downloading: Boolean,
    currentName: String?,
    doneBytes: Long,
    totalBytes: Long,
    speedBytesPerSecond: Long,
    runningCount: Int,
    queuedCount: Int,
    doneCount: Int,
    totalCount: Int
): TransferNotificationContent {
    val percent = if (totalBytes > 0L) {
        (doneBytes.coerceIn(0L, totalBytes) * 100L / totalBytes).toInt()
    } else {
        0
    }
    val verb = when {
        uploading && downloading -> "Transferring"
        uploading -> "Uploading"
        else -> "Downloading"
    }
    val title = if (totalCount > 1) {
        "$verb $percent% · $doneCount of $totalCount done"
    } else {
        "$verb $percent%"
    }
    val remaining = (totalBytes - doneBytes).coerceAtLeast(0L)
    val eta = if (speedBytesPerSecond > 0L && remaining > 0L) {
        formatEta((remaining + speedBytesPerSecond - 1L) / speedBytesPerSecond)
    } else {
        null
    }
    val detail = buildString {
        append("${formatBytes(doneBytes)} of ${formatBytes(totalBytes)}")
        if (speedBytesPerSecond > 0L) {
            append(" · ${formatBytes(speedBytesPerSecond)}/s")
        }
        if (eta != null) append(" · $eta left")
        if (runningCount > 0) append(" · $runningCount running")
        if (queuedCount > 0) append(" · $queuedCount waiting")
    }
    val text = if (!currentName.isNullOrBlank()) {
        "$currentName · $detail"
    } else {
        detail
    }
    return TransferNotificationContent(
        title = title,
        text = text,
        bigText = text,
        percent = percent
    )
}

internal fun formatBytes(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val units = arrayOf("KB", "MB", "GB", "TB")
    var value = bytes.toDouble()
    var unit = -1
    while (value >= 1024.0 && unit < units.lastIndex) {
        value /= 1024.0
        unit += 1
    }
    return if (unit < 0) {
        "$bytes B"
    } else {
        String.format(Locale.US, "%.1f %s", value, units[unit])
    }
}

internal fun formatEta(totalSeconds: Long): String {
    val seconds = totalSeconds.coerceAtLeast(0L)
    val hours = seconds / 3600L
    val minutes = (seconds % 3600L) / 60L
    val rest = seconds % 60L
    return when {
        hours > 0L -> "${hours}h ${minutes}m"
        minutes > 0L -> "${minutes}m ${rest}s"
        else -> "${rest}s"
    }
}
