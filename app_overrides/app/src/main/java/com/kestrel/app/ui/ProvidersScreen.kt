package com.kestrel.app.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.kestrel.app.KestrelApplication
import com.kestrel.app.R
import com.kestrel.app.model.ModelInfo
import com.kestrel.app.provider.*
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProvidersScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val app = context.applicationContext as KestrelApplication
    val store = remember { ProviderSettingsStore(context) }
    val presets = app.providerPresets

    var savedProviders by remember { mutableStateOf(store.all()) }
    var selectedSavedId by remember { mutableStateOf<String?>(null) }
    var selectedPreset by remember { mutableStateOf(presets.firstOrNull()) }
    var presetMenu by remember { mutableStateOf(false) }
    var modelMenu by remember { mutableStateOf(false) }
    var models by remember { mutableStateOf<List<ModelInfo>>(emptyList()) }
    var name by remember { mutableStateOf(selectedPreset?.displayName.orEmpty()) }
    var type by remember { mutableStateOf(selectedPreset?.type ?: "openai") }
    var baseUrl by remember { mutableStateOf(selectedPreset?.defaultBaseUrl.orEmpty()) }
    var docsUrl by remember { mutableStateOf(selectedPreset?.docsUrl.orEmpty()) }
    var apiKey by remember { mutableStateOf("") }
    var model by remember { mutableStateOf(selectedPreset?.knownModels?.firstOrNull().orEmpty()) }
    var allowInsecureLocal by remember { mutableStateOf(false) }
    var working by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<String?>(app.providerPresetLoadError) }
    var diagnosis by remember { mutableStateOf<ProbeReport?>(null) }
    val scope = rememberCoroutineScope()

    fun providerForTest(): ModelProvider {
        val temporary = SavedProvider(
            id = selectedSavedId ?: "provider-probe",
            name = name,
            type = type,
            baseUrl = baseUrl,
            model = model,
            docsUrl = docsUrl,
            allowInsecureLocal = allowInsecureLocal
        )
        val key = apiKey.ifBlank { store.apiKey(temporary).orEmpty() }
        val config = ProviderConfig(
            baseUrl = baseUrl,
            apiKey = key,
            model = model,
            allowInsecureLocal = allowInsecureLocal
        )
        return if (type == "anthropic") AnthropicCompatibleProvider(config)
        else OpenAICompatibleProvider(config)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.providers)) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, contentDescription = stringResource(R.string.cancel))
                    }
                }
            )
        }
    ) { insets ->
        Column(
            Modifier.fillMaxSize().padding(insets).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(stringResource(R.string.add_provider), style = MaterialTheme.typography.titleLarge)

            Box {
                OutlinedButton(onClick = { presetMenu = true }, modifier = Modifier.fillMaxWidth()) {
                    Text(selectedPreset?.displayName ?: stringResource(R.string.add_provider))
                }
                DropdownMenu(expanded = presetMenu, onDismissRequest = { presetMenu = false }) {
                    presets.forEach { preset ->
                        DropdownMenuItem(
                            text = { Text(preset.displayName) },
                            onClick = {
                                selectedPreset = preset
                                selectedSavedId = null
                                name = preset.displayName
                                type = preset.type
                                baseUrl = preset.defaultBaseUrl
                                docsUrl = preset.docsUrl
                                model = preset.knownModels.firstOrNull().orEmpty()
                                allowInsecureLocal = preset.defaultBaseUrl.startsWith("http://")
                                apiKey = ""
                                models = emptyList()
                                status = null
                                presetMenu = false
                            }
                        )
                    }
                }
            }

            OutlinedTextField(
                value = name, onValueChange = { name = it }, label = { Text(stringResource(R.string.provider_name)) },
                modifier = Modifier.fillMaxWidth(), singleLine = true
            )
            OutlinedTextField(
                value = baseUrl, onValueChange = { baseUrl = it }, label = { Text(stringResource(R.string.base_url)) },
                modifier = Modifier.fillMaxWidth(), singleLine = true
            )
            OutlinedTextField(
                value = apiKey, onValueChange = { apiKey = it }, label = { Text(stringResource(R.string.api_key)) },
                modifier = Modifier.fillMaxWidth(), singleLine = true, visualTransformation = PasswordVisualTransformation()
            )
            OutlinedTextField(
                value = model, onValueChange = { model = it }, label = { Text(stringResource(R.string.model)) },
                modifier = Modifier.fillMaxWidth(), singleLine = true
            )
            if (models.isNotEmpty()) {
                Box {
                    OutlinedButton(onClick = { modelMenu = true }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.load_models) + " (${models.size})")
                    }
                    DropdownMenu(expanded = modelMenu, onDismissRequest = { modelMenu = false }) {
                        models.forEach { item ->
                            DropdownMenuItem(
                                text = { Text(item.id) },
                                onClick = { model = item.id; modelMenu = false }
                            )
                        }
                    }
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = allowInsecureLocal, onCheckedChange = { allowInsecureLocal = it })
                Text("Allow HTTP for a trusted local endpoint")
            }
            Text(
                text = "Provider type: $type",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (docsUrl.isNotBlank()) {
                Text(docsUrl, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    enabled = !working && baseUrl.isNotBlank() && model.isNotBlank() && (apiKey.isNotBlank() || selectedSavedId != null),
                    onClick = {
                        scope.launch {
                            working = true
                            status = null
                            try {
                                status = providerForTest().ping().message
                            } catch (e: Exception) {
                                status = e.message ?: "Connection test failed. Check the URL, key, and model."
                            } finally {
                                working = false
                            }
                        }
                    },
                    modifier = Modifier.weight(1f)
                ) { Text(if (working) stringResource(R.string.thinking) else stringResource(R.string.test_connection)) }

                OutlinedButton(
                    enabled = !working && baseUrl.isNotBlank() && (apiKey.isNotBlank() || selectedSavedId != null),
                    onClick = {
                        scope.launch {
                            working = true
                            status = null
                            try {
                                models = providerForTest().listModels()
                                status = if (models.isEmpty()) {
                                    "The provider did not return a model list. Enter the exact model name manually."
                                } else {
                                    "Loaded ${models.size} models."
                                }
                            } catch (e: Exception) {
                                status = e.message ?: "Models could not be loaded. Enter the model manually."
                            } finally {
                                working = false
                            }
                        }
                    },
                    modifier = Modifier.weight(1f)
                ) { Text(stringResource(R.string.load_models)) }
            }

            Button(
                enabled = name.isNotBlank() && baseUrl.isNotBlank() && model.isNotBlank(),
                onClick = {
                    try {
                        val saved = store.save(
                            id = selectedSavedId,
                            name = name,
                            type = type,
                            baseUrl = baseUrl,
                            model = model,
                            docsUrl = docsUrl,
                            apiKey = apiKey,
                            allowInsecureLocal = allowInsecureLocal
                        )
                        savedProviders = store.all()
                        store.setActive(saved.id)
                        selectedSavedId = saved.id
                        apiKey = ""
                        status = "Provider saved. Its API key is stored encrypted on this device."
                    } catch (e: Exception) {
                        status = e.message ?: "Provider could not be saved. Check the required fields."
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text(stringResource(R.string.save)) }

            OutlinedButton(
                enabled = !working && name.isNotBlank() && baseUrl.isNotBlank() && model.isNotBlank() &&
                    (apiKey.isNotBlank() || selectedSavedId != null),
                onClick = {
                    scope.launch {
                        working = true
                        status = null
                        diagnosis = null
                        try {
                            val saved = store.save(
                                id = selectedSavedId,
                                name = name,
                                type = type,
                                baseUrl = baseUrl,
                                model = model,
                                docsUrl = docsUrl,
                                apiKey = apiKey,
                                allowInsecureLocal = allowInsecureLocal
                            )
                            store.setActive(saved.id)
                            selectedSavedId = saved.id
                            savedProviders = store.all()
                            apiKey = ""
                            val storedKey = store.apiKey(saved).orEmpty()
                            val factory: (CapabilityProfile) -> ModelProvider = { testedProfile ->
                                val config = ProviderConfig(
                                    baseUrl = saved.baseUrl,
                                    apiKey = storedKey,
                                    model = saved.model,
                                    allowInsecureLocal = saved.allowInsecureLocal,
                                    profile = testedProfile
                                )
                                if (saved.type == "anthropic") AnthropicCompatibleProvider(config)
                                else OpenAICompatibleProvider(config)
                            }
                            val report = CapabilityProbeRunner(
                                provider = factory(CapabilityProfile()),
                                providerId = saved.id,
                                model = saved.model,
                                providerFactory = factory
                            ).run()
                            store.saveProfile(saved.id, saved.model, report.profile)
                            diagnosis = report
                            status = "Diagnosis completed. The capability profile was saved for this provider and model."
                        } catch (e: Exception) {
                            status = e.message ?: "Diagnosis could not finish. Check the provider settings and connection."
                        } finally {
                            working = false
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text("Run diagnosis") }

            diagnosis?.let { report ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Provider capability profile", style = MaterialTheme.typography.titleMedium)
                        Text("Fallback: ${report.fallback.name.replace('_', ' ')}")
                        report.checks.forEach { check ->
                            val label = when (check.passed) {
                                true -> "PASS"
                                false -> "NO"
                                null -> "NOT TESTED"
                            }
                            Text("$label · ${check.id}: ${check.detail}", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }

            status?.let { message ->
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                    Text(message, Modifier.padding(14.dp), color = MaterialTheme.colorScheme.onSecondaryContainer)
                }
            }

            if (savedProviders.isNotEmpty()) {
                Divider()
                Text(stringResource(R.string.providers), style = MaterialTheme.typography.titleLarge)
                savedProviders.forEach { saved ->
                    val active = store.active()?.id == saved.id
                    Card {
                        Row(
                            Modifier.fillMaxWidth().padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(saved.name, style = MaterialTheme.typography.titleMedium)
                                Text("${saved.type} · ${saved.model}", style = MaterialTheme.typography.bodySmall)
                                Text(saved.baseUrl, style = MaterialTheme.typography.bodySmall)
                            }
                            if (active) {
                                Icon(Icons.Default.Check, contentDescription = stringResource(R.string.done))
                            } else {
                                TextButton(onClick = {
                                    store.setActive(saved.id)
                                    status = "Active provider changed."
                                }) { Text("Use") }
                            }
                            IconButton(onClick = {
                                store.delete(saved.id)
                                savedProviders = store.all()
                                if (selectedSavedId == saved.id) selectedSavedId = null
                            }) {
                                Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.delete))
                            }
                        }
                    }
                }
            }
        }
    }
}
