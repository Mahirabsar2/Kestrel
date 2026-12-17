package com.kestrel.app.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.BatteryManager
import android.os.Build
import android.os.StatFs
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.kestrel.app.R
import com.kestrel.app.provider.ProviderSettingsStore
import com.kestrel.app.workspace.WorkspaceInstructionLoader
import com.kestrel.app.workspace.WorkspaceStore
import kotlinx.coroutines.launch
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.time.ZonedDateTime

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DiagnosticsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val providerStore = remember { ProviderSettingsStore(context) }
    val workspaceStore = remember { WorkspaceStore(context) }
    val scope = rememberCoroutineScope()
    var providerStatus by remember { mutableStateOf("Not tested") }
    var workspaceWarnings by remember { mutableStateOf<List<String>>(emptyList()) }
    var checking by remember { mutableStateOf(false) }
    var copiedStatus by remember { mutableStateOf<String?>(null) }

    val batteryManager = context.getSystemService(Context.BATTERY_SERVICE) as BatteryManager
    val battery = if (Build.VERSION.SDK_INT >= 21) batteryManager.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) else -1
    val stats = StatFs(context.filesDir.absolutePath)
    val freeBytes = stats.availableBlocksLong * stats.blockSizeLong
    val connectivity = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    val caps = connectivity.activeNetwork?.let { connectivity.getNetworkCapabilities(it) }
    val network = when {
        caps == null -> "Offline"
        caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
        caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Cellular"
        caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
        else -> "Connected"
    }
    val notificationAllowed = Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    val workspace = remember { workspaceStore.initialize() }
    val workspaceReconnect = workspaceStore.reconnectRequired(workspace)

    fun runDiagnostics() {
        scope.launch {
            checking = true
            try {
                val active = providerStore.active()
                providerStatus = if (active == null) {
                    "No active provider. Add one in Providers."
                } else {
                    runCatching { providerStore.provider(active).ping().message }
                        .getOrElse { it.message ?: "Provider check failed. Review the URL, key and model." }
                }
                val report = WorkspaceInstructionLoader(context, workspace).load("")
                workspaceWarnings = report.warnings
            } finally {
                checking = false
            }
        }
    }

    val snapshot = remember(providerStatus, workspaceWarnings, freeBytes, battery, network, notificationAllowed, workspaceReconnect) {
        buildJsonObject {
            put("app", "Kestrel")
            put("timestamp", ZonedDateTime.now().toString())
            put("device", "${Build.MANUFACTURER} ${Build.MODEL}")
            put("android", Build.VERSION.RELEASE ?: "unknown")
            put("sdk", Build.VERSION.SDK_INT)
            put("freeStorageBytes", freeBytes)
            put("batteryPercent", battery)
            put("network", network)
            put("notificationPermission", notificationAllowed)
            put("workspace", workspace.name)
            put("workspaceReconnectRequired", workspaceReconnect)
            put("providerStatus", providerStatus)
            put("workspaceWarnings", kotlinx.serialization.json.JsonArray(workspaceWarnings.map { kotlinx.serialization.json.JsonPrimitive(it) }))
        }.toString()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.diagnostics)) },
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
            Text("Device", style = MaterialTheme.typography.titleLarge)
            DiagnosticRow("Device", "${Build.MANUFACTURER} ${Build.MODEL}")
            DiagnosticRow("Android", "${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})")
            DiagnosticRow("Free storage", "${freeBytes / (1024 * 1024)} MB")
            DiagnosticRow("Battery", if (battery >= 0) "$battery%" else "Unavailable")
            DiagnosticRow("Network", network)
            DiagnosticRow("Notifications", if (notificationAllowed) "Allowed" else "Not allowed")

            Divider()
            Text("Workspace", style = MaterialTheme.typography.titleLarge)
            DiagnosticRow("Active workspace", workspace.name)
            DiagnosticRow("Folder permission", if (workspaceReconnect) "Reconnect required" else "Available")
            if (workspaceWarnings.isNotEmpty()) {
                workspaceWarnings.forEach { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
            } else {
                Text("Run diagnosis to check instruction files and imports.", style = MaterialTheme.typography.bodySmall)
            }

            Divider()
            Text("Provider", style = MaterialTheme.typography.titleLarge)
            DiagnosticRow("Connection", providerStatus)
            Button(onClick = { runDiagnostics() }, enabled = !checking, modifier = Modifier.fillMaxWidth()) {
                Text(if (checking) "Checking…" else "Run diagnosis")
            }
            OutlinedButton(
                onClick = {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    clipboard.setPrimaryClip(ClipData.newPlainText("Kestrel diagnostic snapshot", snapshot))
                    copiedStatus = "Sanitized diagnostic snapshot copied. It contains no API keys or workspace file contents."
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("Copy snapshot") }
            copiedStatus?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
        }
    }
}

@Composable
private fun DiagnosticRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.width(12.dp))
        Text(value, style = MaterialTheme.typography.bodyMedium)
    }
}
