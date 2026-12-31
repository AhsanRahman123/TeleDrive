package com.drdisagree.teledrive.core.telegram

import com.drdisagree.teledrive.core.fastupload.AndroidFastUploadController
import com.drdisagree.teledrive.core.fastupload.FastUploadManager
import com.drdisagree.teledrive.core.transfer.FastUploadController
import org.koin.core.module.dsl.singleOf
import org.koin.dsl.bind
import org.koin.dsl.module

val telegramModule = module {
    // vc283: second-login fast-upload proof manager (Android only).
    singleOf(::FastUploadManager)
    singleOf(::TdLibTelegramClient) bind TelegramClient::class
    // vc284: eager second-login setup + visible state for Settings.
    singleOf(::AndroidFastUploadController) bind FastUploadController::class
    singleOf(::TelegramPacer)
}
