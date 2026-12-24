package com.drdisagree.teledrive

import android.app.Application
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import com.drdisagree.teledrive.core.common.AppNotifications
import com.drdisagree.teledrive.core.common.SafeLog
import com.drdisagree.teledrive.core.logging.AppCrashHandler
import com.drdisagree.teledrive.core.logging.DebugLogController
import com.drdisagree.teledrive.core.logging.DebugLogRecorder
import com.drdisagree.teledrive.core.proxy.ProxyFailover
import com.drdisagree.teledrive.core.publish.PublishScheduler
import com.drdisagree.teledrive.core.telegram.TelegramClient
import com.drdisagree.teledrive.core.telegram.TelegramConnectionState
import com.drdisagree.teledrive.core.transfer.MaintenanceScheduler
import com.drdisagree.teledrive.core.transfer.MediaStoreWatcher
import com.drdisagree.teledrive.core.transfer.TransferQueueDrainer
import com.drdisagree.teledrive.core.transfer.UploadCopyCleanupService
import com.drdisagree.teledrive.di.appModules
import com.drdisagree.teledrive.data.repository.FolderOwnershipRepair
import com.drdisagree.teledrive.data.repository.MediaCategoryRepair
import com.drdisagree.teledrive.domain.repository.CacheRepository
import com.drdisagree.teledrive.domain.repository.FileRepository
import com.drdisagree.teledrive.domain.repository.SettingsRepository
import com.drdisagree.teledrive.domain.repository.TransferRepository
import com.drdisagree.teledrive.domain.repository.TrashRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.koin.android.ext.android.inject
import org.koin.android.ext.koin.androidContext
import org.koin.androidx.workmanager.koin.workManagerFactory
import org.koin.core.context.startKoin

class TeleDriveApplication : Application(), SingletonImageLoader.Factory {

    private val imageLoader: ImageLoader by inject()

    private val appNotifications: AppNotifications by inject()

    private val maintenanceScheduler: MaintenanceScheduler by inject()

    private val settingsRepository: SettingsRepository by inject()

    private val cacheRepository: CacheRepository by inject()

    private val transferRepository: TransferRepository by inject()

    private val fileRepository: FileRepository by inject()

    private val uploadCopyCleanup: UploadCopyCleanupService by inject()

    private val transferQueueDrainer: TransferQueueDrainer by inject()

    private val telegramClient: TelegramClient by inject()

    private val folderOwnershipRepair: FolderOwnershipRepair by inject()
    private val mediaCategoryRepair: MediaCategoryRepair by inject()

    private val trashRepository: TrashRepository by inject()

    private val mediaStoreWatcher: MediaStoreWatcher by inject()

    private val publishScheduler: PublishScheduler by inject()

    private val proxyFailover: ProxyFailover by inject()

    private val debugLogController: DebugLogController by inject()

    private val debugLogRecorder: DebugLogRecorder by inject()

    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun newImageLoader(context: PlatformContext): ImageLoader = imageLoader

    override fun onCreate() {
        super.onCreate()
        SafeLog.verbose = BuildConfig.DEBUG
        startKoin {
            androidContext(this@TeleDriveApplication)
            workManagerFactory()
            modules(appModules)
        }
        // vc193 crash capture: write the crash stack straight into the
        // DebugLogRecorder — the file DebugLogRecorder.export() reads —
        // instead of routing through SafeLog, whose sink is attached
        // later (asynchronously, by DebugLogController) and only while
        // debug logging is enabled. Recorder.write appends synchronously
        // under its lock, throwable included (stackTraceToString, so the
        // full cause chain lands in the log), before AppCrashHandler
        // delegates to the previous default handler and the process dies
        // as before.
        AppCrashHandler.install { threadName, throwable ->
            debugLogRecorder.write(
                'E',
                AppCrashHandler.TAG,
                "Uncaught exception on thread '$threadName'",
                throwable
            )
        }
        // vc263: enforce the cache limit when the transfer queue
        // drains — async in the application scope, so uploads are
        // never blocked or stalled by enforcement.
        transferQueueDrainer.onQueueDrained = {
            applicationScope.launch {
                runCatching {
                    val maxMb = settingsRepository.preferences.first()
                        .maxCacheSizeMb
                    cacheRepository.enforceLimit(maxMb.toLong() * 1024 * 1024)
                }
            }
        }
        appNotifications.createChannels()
        mediaStoreWatcher.start()
        // vc188 Note 6 §3: TDLib becoming ready is a retry trigger — the
        // transient UNVERIFIED_TDLIB strand clears when resolveFile can
        // succeed again. StateFlow only emits on change, so this fires on
        // transitions into READY, not on a polling loop.
        applicationScope.launch {
            var cacheLimitEnforcedOnReady = false
            telegramClient.connectionState
                .collect { state ->
                    if (state == TelegramConnectionState.READY) {
                        runCatching { uploadCopyCleanup.retryPending("tdlib-ready") }
                        // vc243: once TDLib is live, bound its downloaded
                        // pile at the (migrated) cache limit. Before
                        // READY there is no client to hand OptimizeStorage
                        // to, which is how a stored 1 GB limit kept the
                        // pile growing between daily worker runs.
                        if (!cacheLimitEnforcedOnReady) {
                            cacheLimitEnforcedOnReady = true
                            runCatching {
                                settingsRepository.migrateCacheLimitOnce()
                                val maxMb = settingsRepository.preferences.first()
                                    .maxCacheSizeMb
                                cacheRepository.enforceLimit(
                                    maxMb.toLong() * 1024 * 1024
                                )
                            }
                        }
                    }
                }
        }
        proxyFailover.start(applicationScope)
        debugLogController.start(applicationScope, alwaysVerbose = BuildConfig.DEBUG)
        applicationScope.launch {
            // Sweep orphaned in-archive preview temps (vc181 B11): a preview
            // temp is deleted on dismiss/swap, but process death mid-preview
            // orphans it in the cache dir — and a video temp can be gigabytes.
            // At app start no preview is open yet, so every zip-entry- temp
            // present is an orphan. vc263: local-entry-*/td-duplicate-*
            // orphans join the sweep age-gated (an hour-old temp is
            // nobody's live job). Best-effort only.
            runCatching {
                val now = System.currentTimeMillis()
                cacheDir.listFiles()
                    ?.filter {
                        com.drdisagree.teledrive.data.repository
                            .isStartupSweepTemp(it, now)
                    }
                    ?.forEach { it.delete() }
            }
            transferRepository.recoverOrphanedTransfers()
            fileRepository.sweepImportOrphans()
            // vc188 Note 6 §3: app start is a retry trigger for durable
            // pending upload-copy cleanups (covers process death between
            // upload completion and cleanup — the row was written first).
            runCatching { uploadCopyCleanup.retryPending("app-start") }
            folderOwnershipRepair.runOnce()
            folderOwnershipRepair.refileStrayFiles()
            // vc190 Note 3: heal rows stored as AUDIO whose local file is
            // really an MP4 with a video track. Bounded and idempotent;
            // runs inside this background startup scope, never on a UI path.
            runCatching { mediaCategoryRepair.repairMisclassifiedAudio() }
            publishScheduler.kick()
            trashRepository.repairTrashTree()
            // vc243: persist the one-time cache-limit clamp at startup,
            // before anything reads the limit for the slider or worker.
            runCatching { settingsRepository.migrateCacheLimitOnce() }
            val prefs = settingsRepository.preferences.first()
            maintenanceScheduler.scheduleAll(
                backupEnabled = prefs.autoBackupEnabled && prefs.backupIntervalHours > 0,
                backupIntervalHours = prefs.backupIntervalHours,
                wifiOnly = prefs.backupWifiOnly,
                chargingOnly = prefs.backupChargingOnly,
                instantBackup = prefs.instantBackupEnabled,
                updateChecks = prefs.updateCheckEnabled
            )
        }
    }
}
