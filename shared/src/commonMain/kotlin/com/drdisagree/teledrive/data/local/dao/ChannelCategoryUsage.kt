package com.drdisagree.teledrive.data.local.dao

import com.drdisagree.teledrive.domain.model.FileCategory

/** vc235 item 22: one (channel, kind) aggregate row from the file index. */
data class ChannelCategoryUsage(
    val chatId: Long?,
    val category: FileCategory,
    val fileCount: Int,
    val totalBytes: Long,
    val trashedCount: Int,
    val trashedBytes: Long
)
