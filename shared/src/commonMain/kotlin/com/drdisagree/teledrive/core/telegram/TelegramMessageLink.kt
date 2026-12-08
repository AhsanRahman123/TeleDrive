package com.drdisagree.teledrive.core.telegram

import com.drdisagree.teledrive.domain.model.DriveFile

/**
 * vc224 item 5 — builds the public-style `https://t.me/c/<internal>/<message>`
 * link for a stored file, purely from its recorded remote refs
 * ([DriveFile.chatId] / [DriveFile.messageId], which are TDLib ids).
 *
 * Two conversions, both grounded in this project's own records:
 * - TDLib channel ids have the form `-100xxxxxxxxxx`; the channel's internal
 *   id (the number `t.me/c/` expects) is `-chatId - 1_000_000_000_000`.
 *   Ground truth: the "TeleDrive" channel is stored as chatId
 *   -1004381296065 → internal id 4381296065.
 * - TDLib message ids pack the server message id in the high bits; the
 *   server message id is `messageId shr 20`. Ground truth (phone-log
 *   analysis, report 107): TDLib id 2181038080 >> 20 = server message 2080
 *   in channel 4381296065.
 *
 * Split/multi-part files need no parts lookup: the publish path records the
 * FIRST part's chat/message as the file's own remote mapping
 * (TransferExecutor: `fileDao.setRemoteMapping(chatId = first.chatId,
 * messageId = first.messageId)`), so the file-level refs already point at
 * the first message of the file.
 *
 * Returns null — never a fabricated link — when either ref is absent, when
 * [chatId] is not a `-100` channel id (internal id <= 0), or when the server
 * message id is <= 0.
 */
fun telegramMessageLink(chatId: Long?, messageId: Long?): String? {
    val chat = chatId ?: return null
    val message = messageId ?: return null
    val internalChatId = -chat - 1_000_000_000_000L
    if (internalChatId <= 0L) return null
    val serverMessageId = message shr 20
    if (serverMessageId <= 0L) return null
    return "https://t.me/c/$internalChatId/$serverMessageId"
}

/** The [telegramMessageLink] for this file's own stored remote refs. */
fun DriveFile.telegramMessageLink(): String? = telegramMessageLink(chatId, messageId)
