package com.kestrel.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.kestrel.app.KestrelApplication
import com.kestrel.app.R
import com.kestrel.app.data.MemoryEntity
import com.kestrel.app.memory.MemoryStore
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MemoryScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext as KestrelApplication
    val dao = app.database.memories()
    val store = remember { MemoryStore(dao) }
    val scope = rememberCoroutineScope()
    var entries by remember { mutableStateOf<List<MemoryEntity>>(emptyList()) }
    var query by remember { mutableStateOf("") }
    var memoryScope by remember { mutableStateOf("user") }
    var memoryType by remember { mutableStateOf("user") }
    var name by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var body by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<MemoryEntity?>(null) }
    var status by remember { mutableStateOf<String?>(null) }
    var working by remember { mutableStateOf(false) }

    fun refresh() {
        scope.launch {
            runCatching {
                if (query.isBlank()) {
                    listOf("user", "workspace", "session").flatMap { dao.byScope(it) }
                        .sortedByDescending { it.updatedAt }
                } else store.search(query)
            }.onSuccess { entries = it }
                .onFailure { status = it.message ?: "Memory could not be loaded." }
        }
    }
    LaunchedEffect(query) { refresh() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.memory)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, contentDescription = stringResource(R.string.cancel))
                    }
                }
            )
        }
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            OutlinedTextField(
                value = query, onValueChange = { query = it },
                label = { Text("Search memories") }, modifier = Modifier.fillMaxWidth(), singleLine = true
            )
            if (selected != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(selected!!.name, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    TextButton(onClick = { selected = null }) { Text("Close") }
                }
                Text("${selected!!.scope} · ${selected!!.type}", style = MaterialTheme.typography.labelSmall)
                Text(selected!!.description, style = MaterialTheme.typography.bodyMedium)
                Divider()
                Text(
                    selected!!.body,
                    Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                    style = MaterialTheme.typography.bodySmall
                )
                TextButton(onClick = {
                    scope.launch {
                        dao.delete(selected!!.id)
                        selected = null
                        refresh()
                        status = "Memory deleted."
                    }
                }) {
                    Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.delete))
                    Spacer(Modifier.width(6.dp))
                    Text("Delete memory")
                }
            } else {
                Text("Add memory", style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    var scopeExpanded by remember { mutableStateOf(false) }
                    var typeExpanded by remember { mutableStateOf(false) }
                    Box(Modifier.weight(1f)) {
                        OutlinedButton(onClick = { scopeExpanded = true }, modifier = Modifier.fillMaxWidth()) {
                            Text(memoryScope)
                        }
                        DropdownMenu(expanded = scopeExpanded, onDismissRequest = { scopeExpanded = false }) {
                            listOf("user", "workspace", "session").forEach {
                                DropdownMenuItem(text = { Text(it) }, onClick = { memoryScope = it; scopeExpanded = false })
                            }
                        }
                    }
                    Box(Modifier.weight(1f)) {
                        OutlinedButton(onClick = { typeExpanded = true }, modifier = Modifier.fillMaxWidth()) {
                            Text(memoryType)
                        }
                        DropdownMenu(expanded = typeExpanded, onDismissRequest = { typeExpanded = false }) {
                            listOf("user", "feedback", "project", "reference").forEach {
                                DropdownMenuItem(text = { Text(it) }, onClick = { memoryType = it; typeExpanded = false })
                            }
                        }
                    }
                }
                OutlinedTextField(
                    value = name, onValueChange = { name = it },
                    label = { Text("Name") }, modifier = Modifier.fillMaxWidth(), singleLine = true
                )
                OutlinedTextField(
                    value = description, onValueChange = { description = it },
                    label = { Text("Description") }, modifier = Modifier.fillMaxWidth(), singleLine = true
                )
                OutlinedTextField(
                    value = body, onValueChange = { body = it },
                    label = { Text("Memory content") }, modifier = Modifier.fillMaxWidth(), minLines = 2
                )
                Button(
                    enabled = !working && name.isNotBlank() && description.isNotBlank() && body.isNotBlank(),
                    onClick = {
                        scope.launch {
                            working = true
                            try {
                                store.remember(memoryScope, name, memoryType, description, body)
                                name = ""; description = ""; body = ""
                                status = "Memory saved on this device."
                                refresh()
                            } catch (error: Exception) {
                                status = error.message ?: "Memory could not be saved."
                            } finally {
                                working = false
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text(if (working) "Saving…" else "Save memory") }

                status?.let { Text(it, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall) }
                Divider()
                Text("Saved memories (${entries.size})", style = MaterialTheme.typography.titleMedium)
                LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(entries, key = { it.id }) { item ->
                        ListItem(
                            headlineContent = { Text(item.name) },
                            supportingContent = { Text("${item.scope} · ${item.type} · ${item.description}") },
                            modifier = Modifier.clickable { selected = item }
                        )
                        Divider()
                    }
                    if (entries.isEmpty()) item { Text("No matching memories.") }
                }
            }
        }
    }
}
