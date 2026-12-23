package com.drdisagree.teledrive.core.media

import androidx.media3.common.util.UnstableApi
import com.drdisagree.teledrive.presentation.preview.BackgroundPlaybackController
import coil3.ImageLoader
import coil3.disk.DiskCache
import java.io.File
import okio.Path.Companion.toPath
import coil3.key.Keyer
import coil3.request.Options
import coil3.request.crossfade
import coil3.svg.SvgDecoder
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.dsl.factoryOf
import org.koin.core.module.dsl.singleOf
import org.koin.dsl.bind
import org.koin.dsl.module

@UnstableApi
val mediaModule = module {
    single {
        ImageLoader.Builder(androidContext())
            .components {
                addAnimatedImageDecoder()
                // SVG decode (vc181 B4): registered AFTER the animated decoder,
                // whose registration stays byte-identical to vc180. The claim sets
                // are disjoint — the animated factories claim only GIF / animated
                // WebP / HEIF headers, SvgDecoder only sources containing the
                // <svg marker — so neither path's precedence changes. List
                // thumbnails are unaffected: the fetcher below serves pre-rendered
                // JPEG bytes, which the SVG decoder never claims.
                add(SvgDecoder.Factory())
                add(ThumbnailFetcherFactory(get<ThumbnailStore>()))
                add(Keyer<ThumbnailModel> { data, _: Options -> thumbnailCacheKey(data.fileId) })
            }
            .crossfade(true)
            // vc242: Coil's disk cache is bounded explicitly (32 MB)
            // instead of its percent-of-disk default — no unbounded
            // cache anywhere; it lives in the Other cache breakdown row.
            .diskCache {
                DiskCache.Builder()
                    .directory(File(androidContext().cacheDir, "image_cache").absolutePath.toPath())
                    .maxSizeBytes(32L * 1024 * 1024)
                    .build()
            }
            .build()
    }
    singleOf(::AndroidThumbnailStore) bind ThumbnailStore::class
    // vc182 item 6: on-demand archive-entry thumbnails. Explicit lambda because
    // the store's public constructor is its (Context, RemoteArchiveService) one
    // while the primary constructor takes the resolved cache dir (test seam).
    single {
        ArchiveEntryThumbnailStore(androidContext(), get()).also { store ->
            // vc210 (Note 20): the generation notification follows the
            // store's per-archive snapshots; the notifier throttles and
            // clears the banner on terminal states.
            val notifier = ArchiveThumbnailNotifier(get())
            store.generationListener = { generation -> notifier.onSnapshot(generation) }
        }
    }
    singleOf(::AndroidMediaMetadataExtractor) bind MediaMetadataExtractor::class
    factoryOf(::TelegramDataSourceFactory)
    single<ThumbnailMemoryCache> { CoilThumbnailMemoryCache(get()) }
    single { PipController(androidContext()) }
    // vc200 Item 8: the app-level background-playback controller (parked
    // player + mini-player state), adopted/released by MediaPlayer and
    // read by MainActivity's mini-player bar.
    // vc241: explicit lambda — the controller's constructor carries
    // defaulted test seams (scope/clock) Koin must not try to resolve.
    single {
        BackgroundPlaybackController(
            serviceStarter =
                com.drdisagree.teledrive.presentation.preview.AndroidPlaybackServiceStarter(
                    androidContext()
                )
        )
    }
}
