package com.drdisagree.teledrive.presentation.preview

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import com.drdisagree.teledrive.core.archive.LocalArchiveFormat
import com.drdisagree.teledrive.core.archive.localArchiveReader
import java.io.File
import java.security.MessageDigest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/**
 * vc241: where a local archive's entry thumbnails extract from — the archive
 * file on this device plus its format. Remote archives keep the existing
 * [com.drdisagree.teledrive.core.media.ArchiveEntryThumbnailStore] (vc240
 * counts/speed untouched); this is only for listings with no remote store.
 */
data class LocalArchiveThumbSource(
    val archivePath: String,
    val format: LocalArchiveFormat
)

/** Image entries larger than this keep the generic icon (bounded extraction). */
internal const val LOCAL_ARCHIVE_THUMB_MAX_ENTRY_BYTES = 32L * 1024 * 1024

/** At most this many cached local thumbnails are kept on disk. */
private const val LOCAL_ARCHIVE_THUMB_MAX_FILES = 500

/**
 * vc263: byte cap beside the count cap — 500 full-size extracted
 * images can be GBs. Mirrors LOCAL_ARCHIVE_THUMB_CAP_BYTES in
 * CacheMaintenance enforcement; the writer prunes to it directly.
 */
private const val LOCAL_ARCHIVE_THUMB_MAX_BYTES = 64L * 1024 * 1024

/** Bounded concurrent extractions, however fast the list scrolls. */
private val localThumbSemaphore = Semaphore(2)

/** Pure eligibility, host-testable: image entries under the size cap only. */
internal fun localArchiveThumbEligible(entryName: String, sizeBytes: Long): Boolean =
    sizeBytes in 1..LOCAL_ARCHIVE_THUMB_MAX_ENTRY_BYTES &&
        com.drdisagree.teledrive.core.archive.ArchiveEntryThumbnailPolicy
            .isImageEntryName(entryName)

/**
 * One local archive row's thumbnail: extracts the image entry to a bounded
 * cache file (keyed by archive path + listing index + entry identity, so a
 * replaced archive never serves a stale thumb) and shows it; until then —
 * and on any failure — [placeholder] shows, exactly like the remote row.
 * Extraction is abort-probed by composition disposal and semaphore-bounded.
 * Video/audio entries keep the generic icon here: whole-entry extraction
 * for a poster/cover is the remote store's partial-fetch job, and doing it
 * whole-entry locally would make scrolling a video archive extract gigabytes.
 */
@Composable
internal fun LocalArchiveEntryThumbnail(
    source: LocalArchiveThumbSource,
    entryIndex: Int,
    entryName: String,
    sizeBytes: Long,
    compressedBytes: Long,
    modifiedAtMillis: Long,
    placeholder: @Composable () -> Unit,
    // vc241 fixer: loaded reporting at parity with the remote
    // ArchiveEntryThumbnail — the row's number pill must move from
    // top-left number-only to bottom-left "N Kind" once the real
    // local thumbnail is showing, and back on failure.
    onLoadedChange: (Boolean) -> Unit = {}
) {
    val context = LocalContext.current
    val cacheFile = remember(
        source.archivePath, entryIndex, entryName, sizeBytes, compressedBytes, modifiedAtMillis
    ) {
        val archiveFile = File(source.archivePath)
        val identity = listOf(
            source.archivePath,
            archiveFile.length().toString(),
            archiveFile.lastModified().toString(),
            entryIndex.toString(),
            entryName,
            sizeBytes.toString(),
            compressedBytes.toString(),
            modifiedAtMillis.toString()
        ).joinToString("|")
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(identity.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        // Alphanumeric only: a hostile entry name ("a.b/c") must not turn
        // the cache file name into a path.
        val extension = entryName.substringAfterLast('.', "")
            .takeIf { it.isNotEmpty() && it.length <= 8 && it.all(Char::isLetterOrDigit) }
            ?.let { ".$it" } ?: ".img"
        File(File(context.cacheDir, "local-archive-thumbs"), "$digest$extension")
    }
    var ready by remember(cacheFile) {
        mutableStateOf(cacheFile.isFile && cacheFile.length() > 0)
    }
    var failed by remember(cacheFile) { mutableStateOf(false) }
    LaunchedEffect(cacheFile) {
        if (ready) return@LaunchedEffect
        val job = kotlinx.coroutines.currentCoroutineContext()[kotlinx.coroutines.Job]
        try {
            withContext(Dispatchers.IO) {
                localThumbSemaphore.withPermit {
                    if (cacheFile.isFile && cacheFile.length() > 0) return@withPermit
                    cacheFile.parentFile?.mkdirs()
                    val partial = File.createTempFile(cacheFile.name + "-", ".part", cacheFile.parentFile)
                    try {
                        partial.outputStream().buffered().use { output ->
                            localArchiveReader(source.format).extract(
                                File(source.archivePath),
                                entryIndex,
                                output,
                                // Composition disposal cancels this job;
                                // the probe stops extraction chunk-wise.
                                shouldAbort = { job?.isActive != true },
                                expectedEntryName = entryName
                            )
                        }
                        if (!partial.renameTo(cacheFile)) {
                            partial.copyTo(cacheFile, overwrite = true)
                            partial.delete()
                        }
                        pruneLocalThumbCache(cacheFile.parentFile)
                    } catch (failure: Throwable) {
                        partial.delete()
                        throw failure
                    }
                }
            }
            ready = cacheFile.isFile && cacheFile.length() > 0
            if (!ready) failed = true
        } catch (failure: CancellationException) {
            throw failure
        } catch (failure: Throwable) {
            // Corrupt/password/unsupported entry: generic icon, honest row
            // tap still reports the real reason when opened.
            failed = true
        }
    }
    LaunchedEffect(ready, failed) {
        onLoadedChange(localArchiveThumbLoaded(ready, failed))
    }
    if (ready && !failed) {
        AsyncImage(
            model = remember(cacheFile) {
                ImageRequest.Builder(context)
                    .data(cacheFile)
                    .crossfade(false)
                    .build()
            },
            contentDescription = null,
            contentScale = ContentScale.Crop,
            onError = { failed = true },
            modifier = Modifier.fillMaxSize()
        )
    } else {
        placeholder()
    }
}

/**
 * Keeps the cache bounded: oldest files go first past the count
 * cap AND the vc263 byte cap, whichever bites first.
 */
private fun pruneLocalThumbCache(dir: File?) {
    val files = dir?.listFiles()?.filter { it.isFile && !it.name.endsWith(".part") }
        ?: return
    var remainingBytes = files.sumOf { it.length() }
    var remainingFiles = files.size
    for (file in files.sortedBy { it.lastModified() }) {
        if (remainingFiles <= LOCAL_ARCHIVE_THUMB_MAX_FILES &&
            remainingBytes <= LOCAL_ARCHIVE_THUMB_MAX_BYTES
        ) {
            break
        }
        val size = file.length()
        if (file.delete()) {
            remainingBytes -= size
            remainingFiles--
        }
    }
}

/** Pure loaded rule, host-testable: real thumb showing = ready and not failed. */
internal fun localArchiveThumbLoaded(ready: Boolean, failed: Boolean): Boolean =
    ready && !failed
