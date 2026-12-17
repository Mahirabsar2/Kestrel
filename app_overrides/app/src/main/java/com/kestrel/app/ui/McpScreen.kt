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
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.kestrel.app.R
import com.kestrel.app.mcp.McpServerRegistry
import com.kestrel.app.workspace.WorkspaceStore
import com.kestrel.app.workspace.WorkspaceFileAccess
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun McpScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val store = remember { McpServerRegistry(context) }
    var servers by remember { mutableStateOf(store.all()) }
    var name by remember { mutableStateOf("") }
    var url by remember { mutableStateOf("") }
    var headerName by remember { mutableStateOf("Authorization") }
    var headerValue by remember { mutableStateOf("") }
    var allowInsecureLocal by remember { mutableStateOf(false) }
    var workingId by remember { mutableStateOf<String?>(null) }
    var status by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.mcp)) },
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
            Text("Add MCP server", style = MaterialTheme.typography.titleLarge)
            OutlinedTextField(
                value = name, onValueChange = { name = it },
                label = { Text("Server name") }, singleLine = true, modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = url, onValueChange = { url = it },
                label = { Text("Streamable HTTP endpoint URL") }, singleLine = true, modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = headerName, onValueChange = { headerName = it },
                label = { Text("Authentication header name") }, singleLine = true, modifier = Modifier.fillMaxWidth()
            )
            OutlinedTextField(
                value = headerValue, onValueChange = { headerValue = it },
                label = { Text("Authentication header value (stored encrypted)") },
                singleLine = true, visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth()
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = allowInsecureLocal, onCheckedChange = { allowInsecureLocal = it })
                Text("Allow HTTP only for a trusted local network")
            }
            Button(
                enabled = name.isNotBlank() && url.isNotBlank() && workingId == null,
                onClick = {
                    scope.launch {
                        try {
                            val saved = store.save(
                                name = name,
                                url = url,
                                authHeaderName = headerName,
                                authHeaderValue = headerValue,
                                allowInsecureLocal = allowInsecureLocal
                            )
                            servers = store.all()
                            headerValue = ""
                            name = ""
                            status = "MCP server saved. Its authentication value is stored encrypted."
                            workingId = saved.id
                            store.test(saved)
                            status = "MCP initialization succeeded for ${saved.name}."
                        } catch (error: Exception) {
                            status = error.message ?: "MCP server could not be saved or reached. Check its URL and authentication."
                        } finally {
                            workingId = null
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text(if (workingId == null) "Add and test server" else "Testing…") }

            status?.let {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                    Text(it, Modifier.padding(14.dp), color = MaterialTheme.colorScheme.onSecondaryContainer)
                }
            }

            OutlinedButton(
                onClick = {
                    try {
                        val workspace = WorkspaceStore(context).initialize()
                        val access = WorkspaceFileAccess(context, workspace)
                        val paths = listOf(".kestrel/mcp.json", ".mcp.json")
                        val imported = mutableListOf<String>()
                        val errors = mutableListOf<String>()
                        paths.forEach { path ->
                            runCatching { access.readFile(path) }
                                .onSuccess { source ->
                                    runCatching { store.importConfigJson(source) }
                                        .onSuccess { imported += it }
                                        .onFailure { errors += "$path: ${it.message}" }
                                }
                        }
                        servers = store.all()
                        status = when {
                            imported.isNotEmpty() -> "Imported: ${imported.joinToString()}. Any auth values were intentionally not imported; enter them encrypted here."
                            errors.isNotEmpty() -> errors.joinToString("\n")
                            else -> "No supported .kestrel/mcp.json or .mcp.json server definitions were found."
                        }
                    } catch (error: Exception) {
                        status = error.message ?: "Workspace MCP config could not be imported."
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("Import from workspace") }

            Divider()
            Text("Configured servers", style = MaterialTheme.typography.titleLarge)
            if (servers.isEmpty()) {
                Text("No MCP servers configured.")
            }
            servers.forEach { server ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(server.name, style = MaterialTheme.typography.titleMedium)
                                Text(server.url, style = MaterialTheme.typography.bodySmall)
                            }
                            IconButton(onClick = {
                                store.delete(server.id)
                                servers = store.all()
                            }) {
                                Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.delete))
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(
                                checked = server.enabled,
                                onCheckedChange = {
                                    store.setEnabled(server.id, it)
                                    servers = store.all()
                                }
                            )
                            Text("Enabled")
                            Spacer(Modifier.weight(1f))
                            TextButton(
                                enabled = workingId == null,
                                onClick = {
                                    scope.launch {
                                        workingId = server.id
                                        try {
                                            val config = store.config(server)
                                            val client = com.kestrel.app.mcp.McpClient()
                                            client.initialize(config)
                                            val tools = client.listAllTools(config)
                                            val resources = client.listResources(config)
                                            val prompts = client.listPrompts(config)
                                            status = "Connected to ${server.name}: ${tools.size} tools, ${resources.size} resources, ${prompts.size} prompts advertised. Tools are loaded when a chat starts."
                                        } catch (error: Exception) {
                                            status = error.message ?: "MCP connection failed. Check the endpoint and token."
                                        } finally {
                                            workingId = null
                                        }
                                    }
                                }
                            ) { Text(if (workingId == server.id) "Testing…" else "Test / inspect") }
                        }
                        Text(
                            "All server tools are EXTERNAL and require approval for every call.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}
