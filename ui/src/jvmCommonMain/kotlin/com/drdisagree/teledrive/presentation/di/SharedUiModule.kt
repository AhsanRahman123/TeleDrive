package com.drdisagree.teledrive.presentation.di

import com.drdisagree.teledrive.core.archive.LocalArchiveService
import com.drdisagree.teledrive.core.archive.RemoteArchiveService
import com.drdisagree.teledrive.core.files.AppStoragePaths
import com.drdisagree.teledrive.core.media.FileLyricsChoiceStore
import com.drdisagree.teledrive.core.media.FileOnlineLyricsCache
import com.drdisagree.teledrive.core.media.LyricsChoiceStore
import com.drdisagree.teledrive.core.media.LrcLibSource
import com.drdisagree.teledrive.core.media.OnlineLyricsCache
import com.drdisagree.teledrive.core.media.OnlineLyricsLookup
import com.drdisagree.teledrive.core.media.OnlineLyricsSource
import com.drdisagree.teledrive.presentation.AppViewModel
import com.drdisagree.teledrive.presentation.backupdrives.BackupDrivesViewModel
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
import com.drdisagree.teledrive.presentation.recent.RecentViewModel
import com.drdisagree.teledrive.presentation.settings.ExclusionsViewModel
import com.drdisagree.teledrive.presentation.settings.StorageByKindViewModel
import com.drdisagree.teledrive.presentation.settings.SettingsViewModel
import com.drdisagree.teledrive.presentation.transfers.TransferProgressSession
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
    // vc258: per-song lyrics choice/rejections in app files (not cache).
    single<LyricsChoiceStore> { FileLyricsChoiceStore(get<AppStoragePaths>()) }
    single<OnlineLyricsSource> { LrcLibSource() }
    // vc194 Item 1: OnlineLyricsLookup's constructor takes
    // List<OnlineLyricsSource>; Koin does NOT synthesise a List definition
    // from the single OnlineLyricsSource binding, so without this line the
    // lookup singleton — and with it the PreviewViewModel factory — failed
    // at runtime with "No definition found for type 'java.util.List'"
    // (vc193 field crash on any file press). Koin verify() does not model
    // List constructor parameters, which is why CI stayed green vc191–193;
    // KoinGraphConstructionTest now constructs the graph at runtime.
    // vc209 (vc208 Note 4): multiple online sources with fallback — the
    // lookup tries them in this order until one returns a match:
    // LRCLIB, then NetEase, then KuGou (all keyless, all synced).
    // vc210: QQ Music (synced) and Lyrics.ovh (plain only) join the end
    // of the list, both live-verified; the USER's Settings order/disabled
    // choices are applied per lookup by PreviewViewModel, not here.
    // vc215: Limusic, Unison, LyricsPlus, Lrc.Red and YouTube join below
    // them — each admitted only after live tests returned correct
    // lyrics for his catalogue (the vc210 admission rule).
    single<List<OnlineLyricsSource>> {
        listOf(
            get<OnlineLyricsSource>(),
            com.drdisagree.teledrive.core.media.NetEaseSource(),
            com.drdisagree.teledrive.core.media.KuGouSource(),
            com.drdisagree.teledrive.core.media.QQMusicSource(),
            com.drdisagree.teledrive.core.media.LyricsOvhSource(),
            com.drdisagree.teledrive.core.media.LimusicSource(),
            com.drdisagree.teledrive.core.media.UnisonSource(),
            com.drdisagree.teledrive.core.media.LyricsPlusSource(),
            com.drdisagree.teledrive.core.media.LrcRedSource(),
            com.drdisagree.teledrive.core.media.YouTubeMusicSource()
        )
    }
    // vc215: explicit construction — the lookup's per-source budget
    // parameter carries a Kotlin default, which Koin's constructor
    // DSL (singleOf) cannot supply (it tried to resolve a Long).
    single {
        com.drdisagree.teledrive.core.media.OnlineLyricsLookup(
            cache = get(),
            sources = get()
        )
    }
    singleOf(::FileClipboard)
    // vc234: one batch-count session for every transfer surface (bubble,
    // panel, strip, Transfers screen) so their counts always agree.
    singleOf(::TransferProgressSession)
    viewModelOf(::AppViewModel)
    viewModelOf(::PreviewViewModel)
    viewModelOf(::ChannelsViewModel)
    viewModelOf(::BackupDrivesViewModel)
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
    viewModelOf(::StorageByKindViewModel)
    viewModelOf(::RecentViewModel)
    viewModelOf(::TransfersViewModel)
    viewModelOf(::TrashViewModel)
}
