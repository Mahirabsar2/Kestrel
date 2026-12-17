package com.kestrel.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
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
import com.kestrel.app.data.HookEntity
import com.kestrel.app.hooks.HookEngine
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HooksScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext as KestrelApplication
    val engine = remember { HookEngine(app.database.generic()) }
    val scope = rememberCoroutineScope()
    var hooks by remember { mutableStateOf<List<HookEntity>>(emptyList()) }
    var event by remember { mutableStateOf("before-tool") }
    var toolPattern by remember { mutableStateOf("*") }
    var argumentRegex by remember { mutableStateOf("") }
    var action by remember { mutableStateOf("require_approval") }
    var eventMenu by remember { mutableStateOf(false) }
    var actionMenu by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(null) }

    fun refresh() {
        scope.launch {
            runCatching { engine.all() }
                .onSuccess { hooks = it }
                .onFailure { status = it.message ?: "Hooks could not be loaded." }
        }
    }
    LaunchedEffect(Unit) { refresh() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Hooks") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, contentDescription = stringResource(R.string.cancel))
                    }
                }
            )
        }
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("Add hook rule", style = MaterialTheme.typography.titleLarge)
            Box {
                OutlinedButton(onClick = { eventMenu = true }, modifier = Modifier.fillMaxWidth()) {
                    Text(event)
                }
                DropdownMenu(expanded = eventMenu, onDismissRequest = { eventMenu = false }) {
                    listOf("before-tool", "after-tool").forEach {
                        DropdownMenuItem(text = { Text(it) }, onClick = { event = it; eventMenu = false })
                    }
                }
            }
            OutlinedTextField(
                value = toolPattern, onValueChange = { toolPattern = it },
                label = { Text("Tool name or glob (example: mcp__* or write_file)") },
                modifier = Modifier.fillMaxWidth(), singleLine = true
            )
            OutlinedTextField(
                value = argumentRegex, onValueChange = { argumentRegex = it },
                label = { Text("Optional argument regex") },
                modifier = Modifier.fillMaxWidth(), singleLine = true
            )
            Box {
                OutlinedButton(onClick = { actionMenu = true }, modifier = Modifier.fillMaxWidth()) {
                    Text(action)
                }
                DropdownMenu(expanded = actionMenu, onDismissRequest = { actionMenu = false }) {
                    listOf("block", "require_approval", "notify").forEach {
                        DropdownMenuItem(text = { Text(it) }, onClick = { action = it; actionMenu = false })
                    }
                }
            }
            Button(
                onClick = {
                    scope.launch {
                        runCatching {
                            engine.add(
                                event = event,
                                toolPattern = toolPattern,
                                argumentRegex = argumentRegex.takeIf { it.isNotBlank() },
                                action = action
                            )
                        }.onSuccess {
                            status = "Hook saved."
                            refresh()
                        }.onFailure {
                            status = it.message ?: "Hook could not be saved. Check the pattern and regex."
                        }
                    }
                },
                enabled = toolPattern.isNotBlank(),
                modifier = Modifier.fillMaxWidth()
            ) { Text("Save hook") }

            status?.let {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                    Text(it, Modifier.padding(12.dp), color = MaterialTheme.colorScheme.onSecondaryContainer)
                }
            }

            Divider()
            Text("Configured hooks", style = MaterialTheme.typography.titleLarge)
            if (hooks.isEmpty()) Text("No hooks configured.")
            hooks.forEach { hook ->
                Card(Modifier.fillMaxWidth()) {
                    Row(
                        Modifier.fillMaxWidth().padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(hook.toolPattern, style = MaterialTheme.typography.titleMedium)
                            Text("${hook.event} · ${hook.action}", style = MaterialTheme.typography.bodySmall)
                            hook.argumentRegex?.let { Text("Arguments: $it", style = MaterialTheme.typography.bodySmall) }
                        }
                        IconButton(onClick = {
                            scope.launch {
                                engine.delete(hook.id)
                                refresh()
                            }
                        }) {
                            Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.delete))
                        }
                    }
                }
            }
        }
    }
}
