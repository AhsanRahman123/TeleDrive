package com.drdisagree.teledrive.presentation.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.drdisagree.teledrive.domain.repository.DownloadedFilesInventory
import com.drdisagree.teledrive.domain.repository.StorageExplorerRepository
import com.drdisagree.teledrive.presentation.common.Formatters
import com.drdisagree.teledrive.presentation.components.TooltipIconButton
import kotlinx.coroutines.launch
import org.koin.compose.koinInject

/**
 * vc202 (report 79, notes 7+8): the downloaded-files section behind the
 * Storage row "Files you've downloaded". It shows the public download
 * folder's own files and their total — and nothing else. These files are
 * the user's downloads in shared storage: not cache, and not part of the
 * app total Android shows, so they are never added into that number.
 *
 * Managing them follows the normal file-manager pattern (Files by
 * Google's Downloads section): biggest first, tick the ones you no
 * longer want, confirm with the exact amount that will be freed.
 * Deletion goes through [StorageExplorerRepository.delete], the
 * existing allowlist-guarded path — only files inside this folder can
 * be removed from here, and the Telegram cloud copies are never touched.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DownloadedFilesScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val repository = koinInject<StorageExplorerRepository>()
    val scope = rememberCoroutineScope()
    // vc244: null until the inventory lands (or the process cache has
    // one) — the header measures instead of rendering 0 B as fact, and
    // a refresh keeps the last numbers on screen.
    var inventoryState by remember {
        mutableStateOf<DownloadedFilesInventory?>(repository.lastDownloadedFiles())
    }
    val inventory = inventoryState ?: DownloadedFilesInventory()
    var loaded by remember { mutableStateOf(inventoryState != null) }
    var selectedPaths by remember { mutableStateOf(emptySet<String>()) }
    var confirmDelete by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var refreshKey by remember { mutableStateOf(0) }
    // vc244 fixer: a scan runs on entry (and after every delete)
    // even when the process cache already has numbers; while it
    // runs the header says so and selection/delete are gated, so
    // nothing acts on the previous scan's rows.
    var rescanning by remember { mutableStateOf(true) }

    LaunchedEffect(refreshKey) {
        rescanning = true
        try {
            val fresh = repository.downloadedFiles()
            inventoryState = fresh
            loaded = true
            // A selection may only name rows the fresh scan has.
            val freshPaths = fresh.entries.map { it.path }.toSet()
            selectedPaths = selectedPaths.intersect(freshPaths)
        } finally {
            rescanning = false
        }
    }

    val selectedEntries = inventory.entries.filter { it.path in selectedPaths }
    val selectedBytes = selectedEntries.sumOf { it.sizeBytes }

    Scaffold(
        modifier = modifier,
        topBar = {
            TopAppBar(
                title = { Text("Files you've downloaded") },
                navigationIcon = {
                    TooltipIconButton(tooltip = "Back", onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            )
        },
        bottomBar = {
            if (selectedPaths.isNotEmpty()) {
                Surface(tonalElevation = 3.dp) {
                    Row(
                        modifier = Modifier.fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 18.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                "${selectedPaths.size} files selected",
                                style = MaterialTheme.typography.labelLarge
                            )
                            Text(
                                "${Formatters.bytes(selectedBytes)} will be freed",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Button(
                            enabled = storageSelectionEnabled(rescanning, busy),
                            onClick = { confirmDelete = true }
                        ) { Text("Delete selected") }
                    }
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 18.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        if (inventoryState == null) {
                            "Measuring your Downloads folder…"
                        } else {
                            "${Formatters.bytes(inventory.totalBytes)} in your Downloads folder"
                        },
                        style = MaterialTheme.typography.headlineSmall
                    )
                    Text(
                        if (inventoryState == null) {
                            "Counting the files you downloaded with Pranto Drive…"
                        } else {
                            "${inventory.fileCount} files you downloaded with Pranto Drive. They sit in the " +
                            "Downloads folder on your phone, outside the app — Android does not count them " +
                                "as part of the app, and they are not cache. Your copies on Telegram are never " +
                                "deleted from here."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (rescanning && inventoryState != null) {
                        Text(
                            "Showing the last scan — rescanning now…",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    inventory.folderPath?.let { path ->
                        Text(
                            path,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            if (loaded && inventory.entries.isEmpty()) {
                Text(
                    "Nothing here yet. Files you download with Pranto Drive will appear in this list.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else if (inventory.entries.isNotEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Biggest first",
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.labelLarge
                    )
                    TextButton(
                        enabled = storageSelectionEnabled(rescanning, busy),
                        onClick = {
                            selectedPaths = if (selectedPaths.size == inventory.entries.size) {
                                emptySet()
                            } else {
                                inventory.entries.map { it.path }.toSet()
                            }
                        }
                    ) {
                        Text(
                            if (selectedPaths.size == inventory.entries.size) "Select none" else "Select all"
                        )
                    }
                }
                LazyColumn(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    itemsIndexed(inventory.entries, key = { _, it -> it.path }) { index, entry ->
                        Card(modifier = Modifier.fillMaxWidth()) {
                            Row(
                                modifier = Modifier.fillMaxWidth()
                                    .toggleable(
                                        value = entry.path in selectedPaths,
                                        enabled = storageSelectionEnabled(rescanning, busy),
                                        role = Role.Checkbox,
                                        onValueChange = { checked ->
                                            selectedPaths = if (checked) {
                                                selectedPaths + entry.path
                                            } else {
                                                selectedPaths - entry.path
                                            }
                                        }
                                    )
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Checkbox(
                                    checked = entry.path in selectedPaths,
                                    onCheckedChange = null
                                )
                                com.drdisagree.teledrive.presentation.components.NumberPill(number = index + 1, kindLabel = "File")
                                Column(Modifier.weight(1f)) {
                                    Text(
                                        entry.name,
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        Formatters.date(entry.lastModified),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Text(
                                    Formatters.bytes(entry.sizeBytes),
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete downloaded files?") },
            text = {
                Text(
                    "${selectedPaths.size} files · ${Formatters.bytes(selectedBytes)} will be freed. " +
                        "These are the copies in your Downloads folder — they are gone for good. " +
                        "Your copies on Telegram stay untouched, and you can download the files again."
                )
            },
            confirmButton = {
                Button(
                    enabled = storageSelectionEnabled(rescanning, busy),
                    onClick = {
                        confirmDelete = false
                        scope.launch {
                            busy = true
                            try {
                                repository.delete(selectedPaths.toList())
                                selectedPaths = emptySet()
                                refreshKey++
                            } finally {
                                busy = false
                            }
                        }
                    }
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("Cancel") }
            }
        )
    }
}
