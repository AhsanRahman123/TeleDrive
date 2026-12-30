package com.drdisagree.teledrive.core.telegram

import com.drdisagree.teledrive.core.fastupload.FastUploadManager
import org.koin.core.module.dsl.singleOf
import org.koin.dsl.bind
import org.koin.dsl.module

val telegramModule = module {
    // vc283: second-login fast-upload proof manager (Android only).
    singleOf(::FastUploadManager)
    singleOf(::TdLibTelegramClient) bind TelegramClient::class
    singleOf(::TelegramPacer)
}
