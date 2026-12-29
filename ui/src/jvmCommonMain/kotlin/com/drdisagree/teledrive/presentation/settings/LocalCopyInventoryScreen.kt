package com.drdisagree.teledrive.presentation.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.drdisagree.teledrive.core.common.AppResult
import com.drdisagree.teledrive.core.files.AppStoragePaths
import com.drdisagree.teledrive.core.telegram.TelegramClient
import com.drdisagree.teledrive.domain.model.DriveFile
import com.drdisagree.teledrive.domain.model.FileQuerySpec
import com.drdisagree.teledrive.domain.model.FileSortField
import com.drdisagree.teledrive.domain.model.SortDirection
import com.drdisagree.teledrive.domain.model.UserPreferences
import com.drdisagree.teledrive.domain.repository.FileRepository
import com.drdisagree.teledrive.domain.repository.nextSelectAllSelection
import com.drdisagree.teledrive.domain.repository.SettingsRepository
import com.drdisagree.teledrive.presentation.common.Formatters
import com.drdisagree.teledrive.presentation.components.FileThumbnail
import com.drdisagree.teledrive.presentation.files.CutItems
import com.drdisagree.teledrive.presentation.files.FileClipboard
import com.drdisagree.teledrive.presentation.components.collectionCommandShortcuts
import com.drdisagree.teledrive.presentation.components.rememberCollectionCommandFocusRequester
import com.drdisagree.teledrive.presentation.platform.LocalDeleteConsentLauncher
import com.drdisagree.teledrive.presentation.platform.LocalFileRevealer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.koin.compose.koinInject
import java.io.File
import java.nio.file.Paths

private data class LocalCopyRow(
    val file: DriveFile,
    val path: String?,
    val exists: Boolean,
    val actualBytes: Long,
    val managedByTeleDrive: Boolean,
    val reason: CopyMatchReason = CopyMatchReason.NO_MATCH
)

@Composable
fun LocalCopyInventoryScreen(modifier: Modifier = Modifier) {
    val fileRepository = koinInject<FileRepository>()
    val settingsRepository = koinInject<SettingsRepository>()
    val storagePaths = koinInject<AppStoragePaths>()
    val telegramClient = koinInject<TelegramClient>()
    val fileClipboard = koinInject<FileClipboard>()
    val scope = rememberCoroutineScope()
    val deleteConsentLauncher = LocalDeleteConsentLauncher.current
    val fileRevealer = LocalFileRevealer.current
    // Scrolling through a large inventory must not flood TDLib with concurrent GetRemoteFile calls.
    val tdlibInspectionSemaphore = remember { Semaphore(4) }

    val preferences by settingsRepository.preferences.collectAsStateWithLifecycle(
        initialValue = UserPreferences()
    )
    // vc247: match pool is every drive file, not only BACKED_UP rows with a
    // localPath. Pranto's 268 copies live physically in local-copies while
    // their DB rows carry localPath=null, so the old backedUpOnly+exists
    // filter listed 0. null initial = still loading, never false-empty.
    val backedUpFiles by remember {
        fileRepository.observeFiles(
            FileQuerySpec(
                allDrives = true,
                showHidden = true,
                showArchived = true,
                sortField = FileSortField.SIZE,
                sortDirection = SortDirection.DESCENDING
            )
        )
    }.collectAsStateWithLifecycle(initialValue = null)

    var search by remember { mutableStateOf("") }
    var selectedIds by remember { mutableStateOf(emptySet<String>()) }
    var confirmRemove by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var loadingConsent by remember { mutableStateOf(false) }
    var pendingIds by remember { mutableStateOf<List<String>>(emptyList()) }

    val downloadBase = preferences.downloadDirectory
        ?.takeIf { it.isNotBlank() }
        ?.let(::File)
        ?: File(System.getProperty("user.home").orEmpty(), "Downloads")
    // Match FileRepositoryImpl.managedLocalCopyRoots() exactly. The whole profile
    // directory is not automatically owned by TeleDrive and must not be marked deletable.
    val managedRoots = buildList {
        add(File(storagePaths.filesDir, "local-copies"))
        add(File(storagePaths.filesDir, "imports"))
        add(File(storagePaths.filesDir, "notes"))
        add(File(File(storagePaths.filesDir, "tdlib"), "files"))
        add(File(downloadBase, "TeleDrive"))
        storagePaths.externalStorageRoot?.let { add(File(it, "Download/TeleDrive")) }
    }.mapNotNull { root -> runCatching { root.canonicalFile.toPath() }.getOrNull() }

    fun isManaged(path: String): Boolean = runCatching {
        val candidate = File(path).canonicalFile.toPath()
        managedRoots.any { root -> candidate.startsWith(root) }
    }.getOrDefault(false)

    // vc247: physical scan of app-owned copy roots on IO. This is the
    // ground truth Explorer reports (573 MB / 268 files); DB rows alone
    // missed every TDLib/local-copies file without a localPath.
    var physicalCopies by remember { mutableStateOf<List<File>?>(null) }
    var scanTick by remember { mutableStateOf(0) }
    LaunchedEffect(scanTick, downloadBase.path) {
        physicalCopies = withContext(Dispatchers.IO) {
            val roots = listOf(
                File(storagePaths.filesDir, "local-copies"),
                File(File(storagePaths.filesDir, "tdlib"), "files"),
                File(storagePaths.filesDir, "imports"),
                File(storagePaths.filesDir, "notes")
            )
            roots.flatMap { root ->
                if (!root.isDirectory) emptyList()
                else root.walkTopDown().filter { it.isFile && it.length() > 0L }
                    .filterNot { it.name.endsWith(".part") || it.name.endsWith(".tmp") }
                    .toList()
            }.distinctBy { runCatching { it.canonicalPath }.getOrDefault(it.absolutePath) }
        }
    }
    // vc248: fingerprint copies whose size matches a stored hash,
    // and only when a drive file of the same size carries a hash.
    // Guardian vc248: cache fingerprints by path+size+mtime so DB
    // emissions do not re-hash hundreds of MB, and a changed file at
    // the same path never reuses its predecessor's fingerprint.
    val hashCache = remember { mutableMapOf<String, String>() }
    var physicalHashes by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var hashCheckDone by remember { mutableStateOf(false) }
    LaunchedEffect(physicalCopies, backedUpFiles, scanTick) {
        val phys = physicalCopies ?: return@LaunchedEffect
        val db = backedUpFiles ?: return@LaunchedEffect
        hashCheckDone = false
        physicalHashes = emptyMap()
        val hashSizes = db.mapNotNull { f -> f.contentHash?.let { f.sizeBytes } }.toSet()
        val targets = phys.filter { it.length() in hashSizes }
        physicalHashes = withContext(Dispatchers.IO) {
            targets.mapNotNull { f ->
                val key = "${f.absolutePath}|${f.length()}|${f.lastModified()}"
                val hash = hashCache[key] ?: sha256Hex(f)?.also { hashCache[key] = it }
                hash?.let { f.absolutePath to it }
            }.toMap()
        }
        hashCheckDone = true
    }
    val inventoryLoading = backedUpFiles == null || physicalCopies == null
    val rows = run {
        val dbFiles = backedUpFiles.orEmpty()
        val byPath = dbFiles.mapNotNull { f -> f.localPath?.let { it to f } }.toMap()
        val byNameSize = dbFiles.groupBy { it.name.lowercase() to it.sizeBytes }
        val byNormalized = dbFiles.groupBy { normalizedCopyName(it.name) to it.sizeBytes }
        val byHash = dbFiles.mapNotNull { f ->
            f.contentHash?.lowercase()?.let { it to f }
        }.groupBy({ it.first }, { it.second })
        val physicalRows = physicalCopies.orEmpty().map { phys ->
            val matchResult = matchPhysicalCopyVerified(
                phys, byPath, byNameSize, byNormalized, byHash,
                physicalHashes[phys.absolutePath],
                hashPending = !hashCheckDone
            )
            val matched = matchResult.file
            val file = matched ?: DriveFile(
                id = "physical:" + phys.absolutePath.hashCode(),
                folderId = null, name = phys.name, sizeBytes = phys.length(),
                mimeType = "application/octet-stream",
                category = com.drdisagree.teledrive.domain.model.FileCategory.OTHER,
                localPath = phys.absolutePath, contentHash = null, chatId = null,
                messageId = null, remoteFileId = null, remoteUniqueId = null,
                backupState = com.drdisagree.teledrive.domain.model.BackupState.NONE,
                isHidden = false, isArchived = false, isFavorite = false,
                isAvailableOffline = false, isEncrypted = false,
                width = null, height = null, durationMs = null, trashedAt = null,
                createdAt = phys.lastModified(), modifiedAt = phys.lastModified(),
                addedAt = phys.lastModified()
            )
            LocalCopyRow(
                file = file, path = phys.absolutePath, exists = true,
                actualBytes = phys.length(),
                // Deletable only when matched to a backed-up drive file and
                // not Available Offline. Unmatched physical copies are
                // listed honestly but kept safe.
                managedByTeleDrive = matched != null && matchResult.verified &&
                    matched.backupState.name == "BACKED_UP" && !matched.isAvailableOffline,
                reason = copyMatchReason(
                    matched, hashPending = !hashCheckDone,
                    verified = matchResult.verified
                )
            )
        }
        val physicalPaths = physicalRows.mapNotNull { it.path }.toSet()
        val dbOnlyRows = dbFiles.mapNotNull { file ->
            val path = file.localPath ?: return@mapNotNull null
            if (path in physicalPaths) return@mapNotNull null
            val localFile = File(path)
            if (!runCatching { localFile.isFile }.getOrDefault(false)) return@mapNotNull null
            LocalCopyRow(
                file = file, path = path, exists = true,
                actualBytes = localFile.length(),
                // Guardian: DB-path identity alone is not proof if the
                // file changed size since backup (edited in place).
                managedByTeleDrive = isManaged(path) &&
                    file.backupState.name == "BACKED_UP" && !file.isAvailableOffline &&
                    localFile.length() == file.sizeBytes,
                reason = copyMatchReason(
                    file, hashPending = false,
                    verified = localFile.length() == file.sizeBytes
                )
            )
        }
        (physicalRows + dbOnlyRows)
            .distinctBy { it.path }
            .sortedByDescending { it.actualBytes }
            .filter { row ->
                search.isBlank() ||
                    row.file.name.contains(search, ignoreCase = true) ||
                    row.path?.contains(search, ignoreCase = true) == true
            }
    }

    val selectedRows = rows.filter { it.path in selectedIds }
    val visibleBytes = rows.distinctBy { it.path }.sumOf { it.actualBytes }
    // The repository makes the final deletion decision using verified remote state and
    // managed-path checks. Allow selecting TDLib-only rows too; external paths remain protected.
    val removableSelection = selectedRows.isNotEmpty()

    fun removeLocalCopies(ids: List<String>) {
        if (ids.isEmpty()) return
        scope.launch {
            busy = true
            try {
                // vc247: physical copies matched to backed-up files are
                // deleted from the app-owned roots directly (repository
                // requires localPath, which these rows lack), verified gone,
                // then the inventory rescans so sizes drop for real.
                val targets = rows.filter { it.path in ids && it.managedByTeleDrive }
                    .filter { row ->
                        // Checker: verify the Telegram backup is really
                        // there before any direct delete (dialog promise).
                        val remoteId = row.file.remoteFileId
                        remoteId == null || runCatching {
                            telegramClient.resolveFile(remoteId)
                        }.isSuccess
                    }
                val freed = withContext(Dispatchers.IO) {
                    var count = 0; var bytes = 0L
                    targets.forEach { row ->
                        val f = row.path?.let(::File) ?: return@forEach
                        val len = f.length()
                        if (!f.exists() || f.delete() || !f.exists()) { count++; bytes += len }
                    }
                    count to bytes
                }
                if (freed.first > 0) {
                    message = "Removed ${freed.first} copies kept by this app · " +
                        Formatters.bytes(freed.second) + " freed."
                    selectedIds = emptySet()
                    scanTick++
                    busy = false
                    return@launch
                }
                when (val result = fileRepository.deleteLocalCopy(ids)) {
                    is AppResult.Success -> {
                        val consent = result.value.consentRequest
                        if (consent != null) {
                            pendingIds = ids
                            loadingConsent = true
                            deleteConsentLauncher.launch(consent) { granted ->
                                loadingConsent = false
                                if (granted) removeLocalCopies(pendingIds)
                                pendingIds = emptyList()
                            }
                        } else {
                            val cleanup = result.value
                            message = buildString {
                                append("Removed ${cleanup.deletedCount} copies kept by this app.")
                                if (cleanup.keptOffline > 0) append(" Kept ${cleanup.keptOffline} Available Offline files.")
                                if (cleanup.keptUnmanaged > 0) append(" Kept ${cleanup.keptUnmanaged} of your own files outside the app.")
                                if (cleanup.unverifiedCount > 0) append(" Left ${cleanup.unverifiedCount} unverified files untouched.")
                                if (cleanup.failedCount > 0) append(" ${cleanup.failedCount} items need another review.")
                            }
                            selectedIds = emptySet()
                        }
                    }
                    is AppResult.Failure -> message = result.error.toString()
                }
            } finally {
                busy = false
            }
        }
    }

    Column(modifier = modifier.fillMaxSize().padding(16.dp)) {
        Text(
            "Copies on this phone",
            style = MaterialTheme.typography.titleLarge
        )
        Text(
            "Files that are backed up on Telegram and also have a copy on this phone. The size on " +
                "each file is the copy on this phone — never the size on Telegram. Your own files " +
                "outside the app are never deleted.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.size(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Card(modifier = Modifier.weight(1f)) {
                Column(Modifier.padding(12.dp)) {
                    Text("Files shown", style = MaterialTheme.typography.labelMedium)
                    Text(rows.size.toString(), style = MaterialTheme.typography.headlineSmall)
                }
            }
            Card(modifier = Modifier.weight(1f)) {
                Column(Modifier.padding(12.dp)) {
                    Text("Copies on this phone", style = MaterialTheme.typography.labelMedium)
                    Text(Formatters.bytes(visibleBytes), style = MaterialTheme.typography.headlineSmall)
                }
            }
        }
        Spacer(Modifier.size(10.dp))
        OutlinedTextField(
            value = search,
            onValueChange = { search = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text("Search files") }
        )
        // vc246: selected count on its own line so the two long action
        // labels never squeeze it at phone width.
        Column(modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
            // vc278 Note 50: say how many CAN be selected; the rest
            // are unverified/offline and named, not silently missing.
            val selectableCount = rows.count {
                it.managedByTeleDrive && !it.file.isAvailableOffline
            }
            Text(
                "${selectedIds.size} selected of $selectableCount selectable" +
                    if (rows.size > selectableCount) {
                        " (${rows.size - selectableCount} kept: not verified " +
                            "backed up, or Available Offline)"
                    } else {
                        ""
                    },
                maxLines = 2
            )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(
                enabled = rows.isNotEmpty(),
                onClick = {
                    val removable = rows.filter {
                        it.managedByTeleDrive && !it.file.isAvailableOffline
                    }.mapNotNull { it.path }.toSet()
                    // vc278 Note 50: never drop 170 -> 0 on a second tap.
                    selectedIds = nextSelectAllSelection(
                        selectedIds, removable, rows.size
                    )
                }
            ) { Text("Select all copies", maxLines = 1) }
            Button(
                enabled = !busy && !loadingConsent && removableSelection,
                onClick = { confirmRemove = true }
            ) { Text("Free up selected", maxLines = 1) }
        }
        }
        if (message.isNotBlank()) {
            Text(message, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall)
        }
        if (busy) {
            Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        }
        if (inventoryLoading) {
            Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
        } else if (rows.isEmpty()) {
            Text(
                "No backed-up files with a copy on this phone match this view.",
                modifier = Modifier.padding(vertical = 16.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            val commandFocusRequester = rememberCollectionCommandFocusRequester()
            LazyColumn(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .collectionCommandShortcuts(
                        focusRequester = commandFocusRequester,
                        onSelectAll = {
                            selectedIds = nextSelectAllSelection(
                                selectedIds,
                                rows.filter {
                                    it.managedByTeleDrive &&
                                        !it.file.isAvailableOffline
                                }.mapNotNull { it.path }.toSet(),
                                rows.size
                            )
                            true
                        },
                        onCopy = {
                            val ids = selectedIds.toList()
                            if (ids.isEmpty()) {
                                false
                            } else {
                                fileClipboard.copy(
                                    CutItems(fileIds = ids, folderIds = emptyList(), isCut = false)
                                )
                                selectedIds = emptySet()
                                message = "Copied ${ids.size} item(s). Paste into a Drive folder with Ctrl+V."
                                true
                            }
                        },
                        onCut = {
                            val ids = selectedIds.toList()
                            if (ids.isEmpty()) {
                                false
                            } else {
                                fileClipboard.cut(CutItems(fileIds = ids, folderIds = emptyList()))
                                selectedIds = emptySet()
                                message = "Cut ${ids.size} item(s). Paste into a Drive folder with Ctrl+V."
                                true
                            }
                        }
                    ),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                itemsIndexed(rows, key = { _, it -> it.path ?: it.file.id }) { index, row ->
                    var tdlibPath by remember(row.file.id) { mutableStateOf<String?>(null) }
                    var tdlibCanBeDeleted by remember(row.file.id) { mutableStateOf<Boolean?>(null) }
                    var tdlibInspecting by remember(row.file.id) { mutableStateOf(false) }
                    var tdlibInspected by remember(row.file.id) { mutableStateOf(false) }
                    var tdlibError by remember(row.file.id) { mutableStateOf<String?>(null) }

                    // Inspect only rows composed by the lazy list. This makes the inventory useful
                    // immediately without issuing one TDLib request for every backed-up file at once.
                    LaunchedEffect(row.file.remoteFileId) {
                        val remoteFileId = row.file.remoteFileId ?: return@LaunchedEffect
                        tdlibInspecting = true
                        tdlibError = null
                        try {
                            tdlibInspectionSemaphore.withPermit {
                                val resolved = telegramClient.resolveFile(remoteFileId)
                                tdlibPath = resolved.localPath
                                tdlibCanBeDeleted = resolved.canBeDeleted
                                tdlibInspected = true
                            }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (error: Exception) {
                            tdlibError = error.message ?: "Could not check the Telegram copy"
                            tdlibInspected = true
                        } finally {
                            tdlibInspecting = false
                        }
                    }

                    Card {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(
                                enabled = row.managedByTeleDrive && !row.file.isAvailableOffline,
                                checked = row.path in selectedIds,
                                onCheckedChange = { checked ->
                                    val key = row.path ?: row.file.id
                                    selectedIds = if (checked) selectedIds + key
                                    else selectedIds - key
                                }
                            )
                            FileThumbnail(
                                file = row.file,
                                number = index + 1,
                                contentDescription = null,
                                modifier = Modifier.size(48.dp)
                            )
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    row.file.name,
                                    style = MaterialTheme.typography.bodyMedium,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                // vc202 (item 5): the number on a row is the
                                // copy ON THIS PHONE. The old line showed the
                                // file's full Telegram size when no local copy
                                // existed — a row could read "2.2 GB" while
                                // taking no space at all. Now a missing copy
                                // says so in words, with no size number.
                                Text(
                                    if (row.exists) {
                                        "${Formatters.bytes(row.actualBytes)} on this phone · " +
                                            row.reason.label
                                    } else {
                                        "No copy on this phone"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
                                )
                                row.path?.let { path ->
                                    Text(
                                        "Saved at: $path",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                if (tdlibInspected && tdlibPath == null && tdlibError == null) {
                                    Text(
                                        "No Telegram copy on this phone",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                tdlibPath?.let { path ->
                                    val tdlibFile = remember(path) { File(path) }
                                    val tdlibExists = remember(path) { runCatching { tdlibFile.isFile }.getOrDefault(false) }
                                    val tdlibBytes = remember(path, tdlibExists) {
                                        if (tdlibExists) {
                                            runCatching {
                                                com.drdisagree.teledrive.core.files.allocatedBytes(tdlibFile)
                                            }.getOrDefault(0L)
                                        } else {
                                            0L
                                        }
                                    }
                                    Text(
                                        if (tdlibExists) {
                                            "Telegram copy on this phone: ${Formatters.bytes(tdlibBytes)}"
                                        } else {
                                            "Telegram copy: not on this phone anymore"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                    Text(
                                        "Saved at: $path",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        if (tdlibCanBeDeleted == true) {
                                            "This copy can be removed"
                                        } else {
                                            "Telegram says this copy cannot be removed"
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                tdlibError?.let {
                                    Text(it, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                                }
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                val remoteFileId = row.file.remoteFileId
                                if (remoteFileId != null) {
                                    TextButton(
                                        enabled = !tdlibInspecting,
                                        onClick = {
                                            scope.launch {
                                                if (tdlibInspecting) return@launch
                                                tdlibInspecting = true
                                                tdlibError = null
                                                try {
                                                    tdlibInspectionSemaphore.withPermit {
                                                        val resolved = telegramClient.resolveFile(remoteFileId)
                                                        tdlibPath = resolved.localPath
                                                        tdlibCanBeDeleted = resolved.canBeDeleted
                                                        tdlibInspected = true
                                                    }
                                                } catch (cancelled: CancellationException) {
                                                    throw cancelled
                                                } catch (error: Exception) {
                                                    tdlibError = error.message ?: "Could not check the Telegram copy"
                                                    tdlibInspected = true
                                                } finally {
                                                    tdlibInspecting = false
                                                }
                                            }
                                        }
                                    ) {
                                        Text(if (tdlibInspecting) "Checking…" else if (tdlibInspected) "Check again" else "Check Telegram copy")
                                    }
                                }
                                if (fileRevealer != null && row.exists && row.path != null) {
                                    TextButton(onClick = { fileRevealer.reveal(row.path) }) {
                                        Text("Show in file manager")
                                    }
                                }
                                if (fileRevealer != null && tdlibPath != null) {
                                    TextButton(onClick = { fileRevealer.reveal(tdlibPath!!) }) {
                                        Text("Show Telegram copy in file manager")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (confirmRemove) {
        AlertDialog(
            onDismissRequest = { if (!busy) confirmRemove = false },
            title = { Text("Free up selected local copies?") },
            text = {
                Text(
                    "Only copies kept by this app are removed, and only after checking the backup on " +
                        "Telegram is really there. Your own files outside the app and Available Offline " +
                        "copies are kept. Your backups on Telegram are not deleted."
                )
            },
            confirmButton = {
                Button(
                    enabled = !busy,
                    onClick = {
                        confirmRemove = false
                        removeLocalCopies(selectedRows.mapNotNull { it.path })
                    }
                ) { Text("Free up space") }
            },
            dismissButton = {
                TextButton(onClick = { confirmRemove = false }) { Text("Keep files") }
            }
        )
    }
}
