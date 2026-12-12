package com.drdisagree.teledrive.presentation

import com.drdisagree.teledrive.data.local.preferences.AndroidExtraSettingsStores
import com.drdisagree.teledrive.domain.repository.ExtraSettingsStores
import com.drdisagree.teledrive.presentation.di.sharedUiModule
import org.koin.android.ext.koin.androidContext
import com.drdisagree.teledrive.presentation.platform.AndroidPlatformCapabilities
import com.drdisagree.teledrive.presentation.platform.AndroidStandardFolderPaths
import com.drdisagree.teledrive.presentation.platform.PlatformCapabilities
import com.drdisagree.teledrive.presentation.platform.StandardFolderPaths
import org.koin.core.module.dsl.singleOf
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.bind
import org.koin.dsl.module

val presentationModule = module {
    singleOf(::AndroidStandardFolderPaths) bind StandardFolderPaths::class
    singleOf(::AndroidPlatformCapabilities) bind PlatformCapabilities::class
    // vc235 item 21: subtitle appearance + playback resume stores join the
    // settings backup on Android.
    single<ExtraSettingsStores> { AndroidExtraSettingsStores(androidContext()) }
    includes(sharedUiModule)
}
