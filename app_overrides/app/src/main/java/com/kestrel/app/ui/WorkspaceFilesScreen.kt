package com.kestrel.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import com.kestrel.app.R
import com.kestrel.app.workspace.WorkspaceFileAccess
import com.kestrel.app.workspace.WorkspaceFileEntry
import com.kestrel.app.workspace.WorkspaceStore

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WorkspaceFilesScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val store = remember { WorkspaceStore(context) }
    var workspace by remember { mutableStateOf(store.initialize()) }
    var path by remember { mutableStateOf("") }
    var entries by remember { mutableStateOf<List<WorkspaceFileEntry>>(emptyList()) }
    var preview by remember { mutableStateOf<Pair<String, String>?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }

    fun refresh() {
        try {
            entries = WorkspaceFileAccess(context, workspace).listDir(path)
            problem = null
        } catch (e: Exception) {
            entries = emptyList()
            problem = e.message ?: "The workspace folder could not be read. Reconnect it and try again."
        }
    }

    LaunchedEffect(workspace.id, path) { refresh() }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            runCatching { workspace = store.addFolder(uri); path = ""; preview = null }
                .onFailure { problem = it.message ?: "The folder could not be opened." }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(stringResource(R.string.workspace_files))
                        Text(
                            workspace.name + if (path.isBlank()) "" else " · $path",
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, contentDescription = stringResource(R.string.cancel))
                    }
                },
                actions = {
                    if (path.isNotBlank()) {
                        TextButton(onClick = {
                            path = path.substringBeforeLast('/', "")
                            preview = null
                        }) { Text("Up") }
                    }
                    IconButton(onClick = { refresh() }) {
                        Icon(Icons.Default.Refresh, contentDescription = stringResource(R.string.refresh))
                    }
                }
            )
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding)) {
            if (store.reconnectRequired(workspace)) {
                Card(
                    Modifier.fillMaxWidth().padding(12.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Text("Workspace permission was lost. Reconnect the folder to continue.")
                        TextButton(onClick = { picker.launch(null) }) { Text("Reconnect workspace") }
                    }
                }
            }
            problem?.let { message ->
                Text(
                    message,
                    Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                    color = MaterialTheme.colorScheme.error
                )
                if (workspace.treeUri != null) {
                    TextButton(onClick = { picker.launch(null) }) { Text("Reconnect workspace") }
                }
            }
            if (preview != null) {
                Column(Modifier.fillMaxSize().padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(preview!!.first, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                        TextButton(onClick = { preview = null }) { Text("Close") }
                    }
                    Divider()
                    Text(
                        preview!!.second,
                        Modifier.fillMaxSize().padding(top = 12.dp),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            } else {
                LazyColumn(
                    Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(12.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(entries, key = { it.path }) { entry ->
                        ListItem(
                            headlineContent = { Text(entry.name) },
                            supportingContent = {
                                Text(
                                    if (entry.isDirectory) "Folder" else "${entry.size} bytes",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            },
                            leadingContent = {
                                Icon(
                                    if (entry.isDirectory) Icons.Default.Folder else Icons.Default.InsertDriveFile,
                                    contentDescription = null
                                )
                            },
                            modifier = Modifier.clickable {
                                if (entry.isDirectory) path = entry.path
                                else {
                                    preview = runCatching {
                                        entry.path to WorkspaceFileAccess(context, workspace).readFile(entry.path).take(30_000)
                                    }.getOrElse { entry.path to (it.message ?: "This file could not be previewed.") }
                                }
                            }
                        )
                        Divider()
                    }
                    if (entries.isEmpty() && problem == null) {
                        item { Text("This folder is empty.", Modifier.padding(16.dp)) }
                    }
                }
            }
        }
    }
}
