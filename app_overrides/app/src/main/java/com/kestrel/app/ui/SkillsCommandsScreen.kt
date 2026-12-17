package com.kestrel.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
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
import com.kestrel.app.R
import com.kestrel.app.workspace.*
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SkillsCommandsScreen(initialTab: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val workspace = remember { WorkspaceStore(context).initialize() }
    val access = remember { WorkspaceFileAccess(context, workspace) }
    val repository = remember { SkillCommandRepository(context, access) }
    val scope = rememberCoroutineScope()
    var tab by remember { mutableStateOf(initialTab) }
    var search by remember { mutableStateOf("") }
    var skills by remember { mutableStateOf(repository.listSkills()) }
    var commands by remember { mutableStateOf(repository.listCommands()) }
    var selectedText by remember { mutableStateOf<Pair<String, String>?>(null) }
    var status by remember { mutableStateOf<String?>(null) }

    fun refresh() {
        skills = repository.listSkills()
        commands = repository.listCommands()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(if (tab == "skills") stringResource(R.string.skills) else stringResource(R.string.commands)) },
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
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                SegmentedButton(
                    selected = tab == "skills",
                    onClick = { tab = "skills"; selectedText = null; refresh() },
                    shape = SegmentedButtonDefaults.itemShape(0, 2)
                ) { Text("Skills") }
                SegmentedButton(
                    selected = tab == "commands",
                    onClick = { tab = "commands"; selectedText = null; refresh() },
                    shape = SegmentedButtonDefaults.itemShape(1, 2)
                ) { Text("Commands") }
            }
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                label = { Text("Search") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    scope.launch {
                        try {
                            if (tab == "skills") {
                                access.writeFile(
                                    ".kestrel/skills/summarize-notes/SKILL.md",
                                    """---
name: summarize-notes
description: Summarize a collection of notes into themes and action items.
---
# Summarize notes
1. Use search_notes to find relevant notes.
2. Group related ideas into themes.
3. Produce a concise summary and a separate action-item list.
Do not delete or modify notes unless the user explicitly asks.
"""
                                )
                                status = "Added the summarize-notes skill to this workspace."
                            } else {
                                access.writeFile(
                                    ".kestrel/commands/daily-plan.md",
                                    """---
description: Create a practical daily plan from the user's priorities.
argument-hint: [priorities]
---
Create a realistic daily plan using these priorities: $""" + "ARGUMENTS" + """
Include a short ordered task list and breaks. Ask for missing constraints instead of inventing them.
"""
                                )
                                status = "Added the /daily-plan command to this workspace."
                            }
                            refresh()
                        } catch (error: Exception) {
                            status = error.message ?: "The starter file could not be created."
                        }
                    }
                }) { Text(if (tab == "skills") "Add sample skill" else "Add sample command") }
                TextButton(onClick = { refresh(); status = null }) { Text("Refresh") }
            }
            status?.let { Text(it, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.bodySmall) }

            if (selectedText != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(selectedText!!.first, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                    TextButton(onClick = { selectedText = null }) { Text("Back to list") }
                }
                Divider()
                Text(
                    selectedText!!.second,
                    Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
                    style = MaterialTheme.typography.bodySmall
                )
            } else if (tab == "skills") {
                val filtered = skills.filter {
                    it.name.contains(search, true) || it.description.contains(search, true)
                }
                LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(filtered, key = { it.path }) { skill ->
                        ListItem(
                            headlineContent = { Text(skill.name) },
                            supportingContent = { Text(skill.description.ifBlank { "No description provided." }) },
                            trailingContent = { Text("Open") },
                            modifier = Modifier.clickable {
                                selectedText = skill.name to skill.body
                            }
                        )
                        Divider()
                    }
                    if (filtered.isEmpty()) item { Text("No matching skills. Add a starter skill or create SKILL.md in .kestrel/skills/.") }
                }
            } else {
                val filtered = commands.filter {
                    it.name.contains(search, true) || it.description.contains(search, true)
                }
                LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(filtered, key = { it.path }) { command ->
                        ListItem(
                            headlineContent = { Text("/${command.name}") },
                            supportingContent = {
                                Text(
                                    listOf(command.description, command.argumentHint).filter { it.isNotBlank() }.joinToString(" · ")
                                )
                            },
                            trailingContent = { Text("Open") },
                            modifier = Modifier.clickable {
                                selectedText = "/${command.name}" to command.template
                            }
                        )
                        Divider()
                    }
                    if (filtered.isEmpty()) item { Text("No matching commands. Add a starter command or create a Markdown file in .kestrel/commands/.") }
                }
            }
        }
    }
}
