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
import com.kestrel.app.R
import com.kestrel.app.data.ScheduleEntity
import com.kestrel.app.schedule.ScheduleManager
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SchedulesScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val manager = remember { ScheduleManager(context) }
    val scope = rememberCoroutineScope()
    var schedules by remember { mutableStateOf<List<ScheduleEntity>>(emptyList()) }
    var name by remember { mutableStateOf("") }
    var prompt by remember { mutableStateOf("") }
    var time by remember { mutableStateOf("08:30") }
    var cadence by remember { mutableStateOf("daily") }
    var status by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }

    fun refresh() {
        scope.launch {
            runCatching { manager.all() }
                .onSuccess { schedules = it }
                .onFailure { status = it.message ?: "Schedules could not be loaded." }
        }
    }
    LaunchedEffect(Unit) { refresh() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.schedules)) },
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
            Text("Create a scheduled plan", style = MaterialTheme.typography.titleLarge)
            OutlinedTextField(
                value = name, onValueChange = { name = it },
                label = { Text("Schedule name") }, modifier = Modifier.fillMaxWidth(), singleLine = true
            )
            OutlinedTextField(
                value = prompt, onValueChange = { prompt = it },
                label = { Text("Prompt") }, modifier = Modifier.fillMaxWidth(), minLines = 3
            )
            OutlinedTextField(
                value = time, onValueChange = { time = it },
                label = { Text("Local time (24-hour, HH:mm)") }, modifier = Modifier.fillMaxWidth(), singleLine = true
            )
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = cadence == "daily",
                    onClick = { cadence = "daily" },
                    shape = SegmentedButtonDefaults.itemShape(0, 2)
                ) { Text("Daily") }
                SegmentedButton(
                    selected = cadence == "weekly",
                    onClick = { cadence = "weekly" },
                    shape = SegmentedButtonDefaults.itemShape(1, 2)
                ) { Text("Weekly") }
            }
            Button(
                enabled = !loading && name.isNotBlank() && prompt.isNotBlank(),
                onClick = {
                    scope.launch {
                        loading = true
                        try {
                            manager.create(name, prompt, time, cadence)
                            name = ""
                            prompt = ""
                            status = "Schedule saved. It runs in Plan mode and posts a notification with its result."
                            schedules = manager.all()
                        } catch (error: Exception) {
                            status = error.message ?: "Schedule could not be created. Check its time and prompt."
                        } finally {
                            loading = false
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) { Text(if (loading) "Saving…" else "Create schedule") }

            status?.let {
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
                    Text(it, Modifier.padding(14.dp), color = MaterialTheme.colorScheme.onSecondaryContainer)
                }
            }

            Divider()
            Text("Your schedules", style = MaterialTheme.typography.titleLarge)
            if (schedules.isEmpty()) Text("No schedules yet.")
            schedules.forEach { item ->
                Card(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(item.name, style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "${item.cadence} · ${item.model ?: "active provider model"}",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                            Switch(
                                checked = item.enabled,
                                onCheckedChange = { enabled ->
                                    scope.launch {
                                        runCatching { manager.setEnabled(item.id, enabled) }
                                            .onFailure { status = it.message ?: "Schedule setting could not be changed." }
                                        refresh()
                                    }
                                }
                            )
                        }
                        item.nextRunAt?.let { at ->
                            Text("Next run: ${DateFormat.getDateTimeInstance().format(Date(at))}")
                        }
                        manager.lastRun(item.id)?.let { Text("Last run: $it", style = MaterialTheme.typography.bodySmall) }
                        manager.lastResult(item.id)?.let {
                            Text("Last result: ${it.take(240)}", style = MaterialTheme.typography.bodySmall)
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = {
                                scope.launch {
                                    runCatching { manager.runNow(item.id) }
                                        .onSuccess { status = "Run queued. Its result will appear in notifications." }
                                        .onFailure { status = it.message ?: "The schedule could not be run." }
                                }
                            }) { Text("Run now") }
                            TextButton(onClick = {
                                scope.launch {
                                    manager.delete(item.id)
                                    refresh()
                                    status = "Schedule deleted."
                                }
                            }) {
                                Icon(Icons.Default.Delete, contentDescription = stringResource(R.string.delete))
                                Spacer(Modifier.width(4.dp))
                                Text("Delete")
                            }
                        }
                    }
                }
            }
            Text(
                "Scheduled tasks run in Plan mode: they can prepare text and plans but will not execute tools or external actions in the background.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
