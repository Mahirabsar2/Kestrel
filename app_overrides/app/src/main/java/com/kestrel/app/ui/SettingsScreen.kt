package com.kestrel.app.ui

import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.clickable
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
import com.kestrel.app.R
import com.kestrel.app.model.PermissionMode
import com.kestrel.app.settings.AppSettingsStore
import com.kestrel.app.settings.LocaleSettingsStore

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val store = remember { AppSettingsStore(context) }
    val localeStore = remember { LocaleSettingsStore(context) }
    var language by remember { mutableStateOf(localeStore.language()) }
    var languageExpanded by remember { mutableStateOf(false) }
    var permissionMode by remember { mutableStateOf(store.permissionMode()) }
    var allowedTools by remember { mutableStateOf(store.alwaysAllowedTools().toList().sorted()) }
    var appearance by remember { mutableStateOf(store.appearance()) }
    var autoMemory by remember { mutableStateOf(store.autoMemoryEnabled()) }
    val automationPrefs = remember { context.getSharedPreferences("kestrel_automation", android.content.Context.MODE_PRIVATE) }
    var automationEnabled by remember { mutableStateOf(automationPrefs.getBoolean("enabled", false)) }
    var status by remember { mutableStateOf<String?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings)) },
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
            Text(stringResource(R.string.language), style = MaterialTheme.typography.titleLarge)
            Box {
                OutlinedButton(onClick = { languageExpanded = true }, modifier = Modifier.fillMaxWidth()) {
                    Text(
                        when (language) {
                            "en" -> stringResource(R.string.language_english)
                            "bn" -> stringResource(R.string.language_bangla)
                            "ar" -> stringResource(R.string.language_arabic)
                            "hi" -> stringResource(R.string.language_hindi)
                            else -> stringResource(R.string.language_system)
                        }
                    )
                }
                DropdownMenu(expanded = languageExpanded, onDismissRequest = { languageExpanded = false }) {
                    listOf(
                        "system" to R.string.language_system,
                        "en" to R.string.language_english,
                        "bn" to R.string.language_bangla,
                        "ar" to R.string.language_arabic,
                        "hi" to R.string.language_hindi
                    ).forEach { (code, label) ->
                        DropdownMenuItem(
                            text = { Text(stringResource(label)) },
                            onClick = {
                                language = code
                                localeStore.setLanguage(code)
                                languageExpanded = false
                                status = context.getString(R.string.language_updated)
                            }
                        )
                    }
                }
            }

            Divider()
            Text("Permissions and tools", style = MaterialTheme.typography.titleLarge)
            Text("Choose which risk levels can run without asking. External and dangerous tools always ask for each action.")
            PermissionMode.values().forEach { mode ->
                Row(
                    Modifier.fillMaxWidth().clickable {
                        permissionMode = mode
                        store.setPermissionMode(mode)
                        status = "Permission mode updated. It applies to the next chat turn."
                    }.padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    RadioButton(
                        selected = permissionMode == mode,
                        onClick = {
                            permissionMode = mode
                            store.setPermissionMode(mode)
                            status = "Permission mode updated. It applies to the next chat turn."
                        }
                    )
                    Column(Modifier.weight(1f)) {
                        Text(
                            when (mode) {
                                PermissionMode.ASK -> "Ask every time"
                                PermissionMode.AUTO_READ -> "Auto-approve READ"
                                PermissionMode.AUTO_READ_WRITE -> "Auto-approve READ and WRITE"
                                PermissionMode.PLAN -> "Plan mode (READ only)"
                            }
                        )
                        Text(
                            when (mode) {
                                PermissionMode.ASK -> "Every tool call pauses for approval."
                                PermissionMode.AUTO_READ -> "Only read-only tools run automatically."
                                PermissionMode.AUTO_READ_WRITE -> "Local file and memory writes may run automatically."
                                PermissionMode.PLAN -> "Only read-only tools are allowed."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Divider()
            Text("Always-allow list", style = MaterialTheme.typography.titleLarge)
            if (allowedTools.isEmpty()) {
                Text("No tools have been added to the always-allow list.", style = MaterialTheme.typography.bodySmall)
            } else {
                allowedTools.forEach { name ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(name, Modifier.weight(1f))
                        TextButton(onClick = {
                            store.revokeAlwaysAllowed(name)
                            allowedTools = store.alwaysAllowedTools().toList().sorted()
                            status = "Allowlist entry revoked."
                        }) {
                            Icon(Icons.Default.Delete, contentDescription = "Revoke")
                            Spacer(Modifier.width(4.dp))
                            Text("Revoke")
                        }
                    }
                }
            }
            Text(
                "Saved allowlist entries apply only to ordinary READ and WRITE tools. EXTERNAL and DANGEROUS tools still require approval every time.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Divider()
            Text(stringResource(R.string.automation_title), style = MaterialTheme.typography.titleLarge)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.automation_enabled))
                    Text(
                        stringResource(R.string.automation_help),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = automationEnabled,
                    onCheckedChange = {
                        automationEnabled = it
                        automationPrefs.edit().putBoolean("enabled", it).apply()
                        status = context.getString(if (it) R.string.automation_status_enabled else R.string.automation_status_disabled)
                    }
                )
            }
            OutlinedButton(
                onClick = { context.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
                modifier = Modifier.fillMaxWidth()
            ) { Text(stringResource(R.string.automation_open_settings)) }

            Divider()
            Text("Appearance", style = MaterialTheme.typography.titleLarge)
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                listOf("system", "light", "dark").forEachIndexed { index, item ->
                    SegmentedButton(
                        selected = appearance == item,
                        onClick = {
                            appearance = item
                            store.setAppearance(item)
                            status = "Appearance updated."
                        },
                        shape = SegmentedButtonDefaults.itemShape(index, 3)
                    ) { Text(item.replaceFirstChar { it.uppercase() }) }
                }
            }

            Divider()
            Text("Memory", style = MaterialTheme.typography.titleLarge)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Automatic memory")
                    Text(
                        "When enabled, Kestrel may suggest stable facts to save and shows them for review.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = autoMemory,
                    onCheckedChange = {
                        autoMemory = it
                        store.setAutoMemoryEnabled(it)
                    }
                )
            }

            status?.let { Text(it, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall) }
        }
    }
}
