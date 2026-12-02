package com.drdisagree.teledrive.presentation.di

import com.drdisagree.teledrive.core.archive.LocalArchiveService
import com.drdisagree.teledrive.core.archive.RemoteArchiveService
import com.drdisagree.teledrive.core.files.AppStoragePaths
import com.drdisagree.teledrive.core.media.FileOnlineLyricsCache
import com.drdisagree.teledrive.core.media.LrcLibSource
import com.drdisagree.teledrive.core.media.OnlineLyricsCache
import com.drdisagree.teledrive.core.media.OnlineLyricsLookup
import com.drdisagree.teledrive.core.media.OnlineLyricsSource
import com.drdisagree.teledrive.presentation.AppViewModel
import com.drdisagree.teledrive.presentation.channels.ChannelsViewModel
import com.drdisagree.teledrive.presentation.collection.CollectionViewModel
import com.drdisagree.teledrive.presentation.files.FileClipboard
import com.drdisagree.teledrive.presentation.files.FilesViewModel
import com.drdisagree.teledrive.presentation.files.FilesWorkspaceViewModel
import com.drdisagree.teledrive.presentation.gallery.GalleryViewModel
import com.drdisagree.teledrive.presentation.home.HomeViewModel
import com.drdisagree.teledrive.presentation.onboarding.OnboardingViewModel
import com.drdisagree.teledrive.presentation.note.NoteEditorViewModel
import com.drdisagree.teledrive.presentation.preview.PreviewContentResolver
import com.drdisagree.teledrive.presentation.preview.PreviewViewModel
import com.drdisagree.teledrive.presentation.proxy.ProxyViewModel
import com.drdisagree.teledrive.presentation.search.SearchViewModel
import com.drdisagree.teledrive.presentation.settings.ExclusionsViewModel
import com.drdisagree.teledrive.presentation.settings.SettingsViewModel
import com.drdisagree.teledrive.presentation.transfers.TransfersViewModel
import com.drdisagree.teledrive.presentation.trash.TrashViewModel
import org.koin.core.module.dsl.singleOf
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module

val sharedUiModule = module {
    singleOf(::RemoteArchiveService)
    singleOf(::LocalArchiveService)
    singleOf(::PreviewContentResolver)
    // vc191 S8: production online-lyrics lookup (LRCLIB + cache-dir cache),
    // injected into PreviewViewModel's defaulted lookup parameter. Wired as
    // constructor parts (FIX-CI1): the factory-lambda form failed Koin
    // verify (AppModulesTest) because the Lookup's constructor fields had
    // no definitions of their own.
    single<OnlineLyricsCache> { FileOnlineLyricsCache(get<AppStoragePaths>()) }
    single<OnlineLyricsSource> { LrcLibSource() }
    singleOf(::OnlineLyricsLookup)
    singleOf(::FileClipboard)
    viewModelOf(::AppViewModel)
    viewModelOf(::PreviewViewModel)
    viewModelOf(::ChannelsViewModel)
    viewModelOf(::CollectionViewModel)
    viewModelOf(::FilesViewModel)
    viewModelOf(::FilesWorkspaceViewModel)
    viewModelOf(::GalleryViewModel)
    viewModelOf(::HomeViewModel)
    viewModelOf(::OnboardingViewModel)
    viewModelOf(::NoteEditorViewModel)
    viewModelOf(::ProxyViewModel)
    viewModelOf(::SearchViewModel)
    viewModelOf(::SettingsViewModel)
    viewModelOf(::ExclusionsViewModel)
    viewModelOf(::TransfersViewModel)
    viewModelOf(::TrashViewModel)
}
