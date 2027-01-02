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
    val percent: Int,
    /** vc275: "3 of 12" or empty — never a duplicated percent. */
    val subText: String = ""
)

/**
 * vc275 (Note 12): collapsed form carries the essentials in the
 * TITLE (LocalSend shape): "Uploading 42% · 8.4 MB/s · 32s left",
 * "Finishing upload… · 100%", "Uploading 0% · waiting for
 * Telegram" (no fake speed). Text carries filename, done/total
 * size, done/total counts, running/waiting. Percent appears once.
 * Speed/ETA/percent come from TransferTruthEngine via the worker,
 * the same snapshot row and island render.
 */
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
    totalCount: Int,
    finishing: Boolean = false,
    waitingReason: String? = null,
    percentOverride: Int? = null,
    etaSeconds: Long? = null,
    stalled: Boolean = false,
    // vc284: Fast/Normal marker, shown in every phase.
    routeLabel: String? = null
): TransferNotificationContent {
    // vc276: never 100 while bytes remain, even on the
    // fallback path; the engine override already obeys this.
    val rawPercent = percentOverride ?: if (totalBytes > 0L) {
        (doneBytes.coerceIn(0L, totalBytes) * 100L / totalBytes).toInt()
    } else {
        0
    }
    val percent = if (rawPercent >= 100 &&
        totalBytes > doneBytes
    ) {
        99
    } else {
        rawPercent
    }
    val verb = when {
        uploading && downloading -> "Transferring"
        uploading -> "Uploading"
        else -> "Downloading"
    }
    val remaining = (totalBytes - doneBytes).coerceAtLeast(0L)
    val eta = etaSeconds ?: if (speedBytesPerSecond > 0L && remaining > 0L) {
        (remaining + speedBytesPerSecond - 1L) / speedBytesPerSecond
    } else {
        null
    }
    val title = when {
        finishing -> {
            val what = when {
                uploading && downloading -> "Finishing transfers…"
                uploading -> "Finishing upload…"
                else -> "Finishing download…"
            }
            "$what · $percent%"
        }
        waitingReason != null && speedBytesPerSecond <= 0L ->
            "$verb $percent% · $waitingReason"
        else -> buildString {
            append("$verb $percent%")
            if (stalled) append(" · no movement right now")
            if (speedBytesPerSecond > 0L) {
                // Sustained rate including gaps (Note 49).
                append(
                    " · ${formatBytes(speedBytesPerSecond)}/s avg"
                )
            } else if (!stalled && waitingReason == null) {
                append(" · waiting to move")
            }
            if (eta != null) append(" · ${formatEta(eta)} left")
        }
    }
    // vc293: during flood the route marker leads with the
    // exact FLOOD token; drop the plain wait phrase from the
    // title so truncation cannot hide the token (vc292).
    val titleWithRoute = when {
        routeLabel == null -> title
        // Partial-lane flood too (checker D2): token leads
        // regardless of speed or waiting reason.
        routeLabel.startsWith("FLOOD_") ->
            "$verb $percent% \u00b7 $routeLabel"
        else -> "$title \u00b7 $routeLabel"
    }
    val detail = buildString {
        append("${formatBytes(doneBytes)} of ${formatBytes(totalBytes)}")
        if (totalCount > 1) append(" · $doneCount of $totalCount done")
        if (runningCount > 0) append(" · $runningCount running")
        if (queuedCount > 0) append(" · $queuedCount waiting")
    }
    val text = if (!currentName.isNullOrBlank()) {
        "$currentName · $detail"
    } else {
        detail
    }
    return TransferNotificationContent(
        title = titleWithRoute,
        text = text,
        bigText = text,
        percent = percent,
        subText = if (totalCount > 1) "$doneCount of $totalCount" else ""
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
