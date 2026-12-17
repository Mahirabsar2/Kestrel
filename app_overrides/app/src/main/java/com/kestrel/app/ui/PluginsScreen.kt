package com.kestrel.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.kestrel.app.KestrelApplication
import com.kestrel.app.R
import com.kestrel.app.plugin.PluginManager

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PluginsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext as KestrelApplication
    val manager = remember { PluginManager(context, app.database.notes()) }
    var plugins by remember { mutableStateOf(manager.summaries()) }
    var status by remember { mutableStateOf<String?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.plugins)) },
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
            Text("Installed plugins", style = MaterialTheme.typography.titleLarge)
            if (plugins.isEmpty()) Text("No plugins are installed.")
            plugins.forEach { plugin ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(plugin.name, style = MaterialTheme.typography.titleMedium)
                                Text("Version ${plugin.version} · ${plugin.id}", style = MaterialTheme.typography.bodySmall)
                            }
                            Switch(
                                checked = plugin.enabled,
                                onCheckedChange = { enabled ->
                                    runCatching { manager.setEnabled(plugin.id, enabled) }
                                        .onSuccess {
                                            plugins = manager.summaries()
                                            status = if (enabled) "Plugin enabled for new chat turns." else "Plugin disabled for new chat turns."
                                        }
                                        .onFailure {
                                            status = it.message ?: "Plugin setting could not be changed."
                                        }
                                }
                            )
                        }
                        plugin.tools.forEach { tool ->
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(tool.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    tool.risk,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(tool.description, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
            status?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
            Text(
                "Plugins run locally inside Kestrel. Their tools still pass through the configured permission policy. Third-party .kplugin installation is not enabled in this build.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
