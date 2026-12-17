package com.kestrel.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.kestrel.app.R
import com.kestrel.app.model.ChatMessage
import com.kestrel.app.model.ChatRequest
import com.kestrel.app.model.MessageRole
import com.kestrel.app.model.PermissionMode
import com.kestrel.app.model.RiskLevel
import com.kestrel.app.model.ToolContext
import com.kestrel.app.agent.AgentLoop
import com.kestrel.app.agent.PromptContext
import com.kestrel.app.agent.SystemPromptBuilder
import com.kestrel.app.security.PermissionManager
import com.kestrel.app.settings.AppSettingsStore
import com.kestrel.app.tools.BuiltInTools
import com.kestrel.app.tools.DeviceTools
import com.kestrel.app.tools.ToolRegistry
import com.kestrel.app.plugin.PluginManager
import com.kestrel.app.workspace.WorkspaceStore
import com.kestrel.app.workspace.WorkspaceFileTools
import com.kestrel.app.workspace.WorkspaceInstructionLoader
import com.kestrel.app.workspace.SkillCommandRepository
import com.kestrel.app.memory.MemoryTools
import com.kestrel.app.provider.FallbackModelProvider
import com.kestrel.app.provider.ProviderCandidate
import com.kestrel.app.hooks.HookEngine
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CancellationException
import java.time.ZonedDateTime
import java.util.TimeZone
import com.kestrel.app.provider.ProviderSettingsStore
import com.kestrel.app.automation.AutomationTools
import com.kestrel.app.mcp.McpServerRegistry
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.collect

private val Indigo = Color(0xFF565FCF)

@Composable
fun KestrelTheme(content: @Composable () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val appearance = remember { com.kestrel.app.settings.AppSettingsStore(context).appearance() }
    val dark = when (appearance) {
        "dark" -> true
        "light" -> false
        else -> isSystemInDarkTheme()
    }
    val scheme = if (android.os.Build.VERSION.SDK_INT >= 31) {
        if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
    } else if (dark) {
        darkColorScheme(primary = Indigo)
    } else {
        lightColorScheme(primary = Indigo)
    }
    MaterialTheme(colorScheme = scheme, content = content)
}

@Composable
fun KestrelApp() {
    val nav = rememberNavController()
    var drawer by remember { mutableStateOf(false) }
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    LaunchedEffect(drawer) {
        if (drawer) drawerState.open() else drawerState.close()
    }
    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet {
                Text(
                    stringResource(R.string.app_name),
                    style = MaterialTheme.typography.headlineMedium,
                    modifier = Modifier.padding(24.dp)
                )
                NavigationDrawerItem(
                    label = { Text(stringResource(R.string.new_chat)) },
                    selected = true,
                    onClick = { nav.navigate("chat") { launchSingleTop = true }; drawer = false },
                    icon = { Icon(Icons.Default.Add, contentDescription = stringResource(R.string.new_chat)) }
                )
                listOf(
                    R.string.providers to "providers",
                    R.string.workspace_files to "files",
                    R.string.memory to "memory",
                    R.string.skills to "skills",
                    R.string.commands to "commands",
                    R.string.plugins to "plugins",
                    R.string.mcp to "mcp",
                    R.string.schedules to "schedules",
                    R.string.diagnostics to "diagnostics",
                    R.string.settings to "settings"
                ).forEach { (label, route) ->
                    NavigationDrawerItem(
                        label = { Text(stringResource(label)) },
                        selected = false,
                        onClick = { nav.navigate(route); drawer = false },
                        modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding)
                    )
                }
                NavigationDrawerItem(
                    label = { Text("Hooks") },
                    selected = false,
                    onClick = { nav.navigate("hooks"); drawer = false },
                    modifier = Modifier.padding(NavigationDrawerItemDefaults.ItemPadding)
                )
            }
        },
        gesturesEnabled = drawer
    ) {
        NavHost(navController = nav, startDestination = "chat") {
            composable("chat") {
                ChatScreen(onMenu = { drawer = true }, onSettings = { nav.navigate("providers") })
            }
            composable("providers") { ProvidersScreen(onBack = { nav.popBackStack() }) }
            composable("settings") { SettingsScreen(onBack = { nav.popBackStack() }) }
            composable("files") { WorkspaceFilesScreen(onBack = { nav.popBackStack() }) }
            composable("memory") { MemoryScreen(onBack = { nav.popBackStack() }) }
            composable("skills") { SkillsCommandsScreen("skills", onBack = { nav.popBackStack() }) }
            composable("commands") { SkillsCommandsScreen("commands", onBack = { nav.popBackStack() }) }
            composable("plugins") { PluginsScreen(onBack = { nav.popBackStack() }) }
            composable("mcp") { McpScreen(onBack = { nav.popBackStack() }) }
            composable("schedules") { SchedulesScreen(onBack = { nav.popBackStack() }) }
            composable("hooks") { HooksScreen(onBack = { nav.popBackStack() }) }
            composable("diagnostics") { DiagnosticsScreen(onBack = { nav.popBackStack() }) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
private data class PendingToolApproval(
    val name: String,
    val risk: RiskLevel,
    val arguments: String,
    val result: CompletableDeferred<Boolean>
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChatScreen(onMenu: () -> Unit, onSettings: () -> Unit) {
    var message by remember { mutableStateOf("") }
    val context = androidx.compose.ui.platform.LocalContext.current
    val store = remember { ProviderSettingsStore(context) }
    val sessionId = remember { java.util.UUID.randomUUID().toString() }
    val workspaceStore = remember { WorkspaceStore(context) }
    val scope = rememberCoroutineScope()
    val appSettings = remember { AppSettingsStore(context) }
    val permissionManager = remember {
        PermissionManager(appSettings.permissionMode(), appSettings.alwaysAllowedTools())
    }
    var activeWorkspace by remember { mutableStateOf(workspaceStore.initialize()) }
    var workspaces by remember { mutableStateOf(workspaceStore.all()) }
    var showWorkspacePicker by remember { mutableStateOf(false) }
    var workspaceMessage by remember { mutableStateOf<String?>(null) }
    var activeProvider by remember { mutableStateOf(store.active()) }
    var workspace by remember { mutableStateOf(activeWorkspace.name) }
    var model by remember { mutableStateOf(activeProvider?.model ?: context.getString(R.string.provider_unconfigured)) }
    var sent by remember { mutableStateOf(listOf<ChatMessage>()) }
    var streamingText by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var currentJob by remember { mutableStateOf<Job?>(null) }
    var attachmentUri by remember { mutableStateOf<android.net.Uri?>(null) }
    var attachmentName by remember { mutableStateOf<String?>(null) }
    var pendingApproval by remember { mutableStateOf<PendingToolApproval?>(null) }

    val attachmentPicker = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
    ) { uri ->
        attachmentUri = uri
        attachmentName = uri?.lastPathSegment
    }

    val workspacePicker = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            runCatching { workspaceStore.addFolder(uri) }
                .onSuccess { selected ->
                    activeWorkspace = selected
                    workspace = selected.name
                    workspaces = workspaceStore.all()
                    workspaceMessage = "Workspace opened."
                }
                .onFailure { workspaceMessage = it.message ?: "The selected folder could not be opened." }
        }
    }

    fun submit(text: String) {
        val prompt = text.trim()
        if (prompt.isEmpty() || sending) return
        val userMessage = ChatMessage(MessageRole.USER, prompt)
        val history = sent + userMessage
        sent = history
        streamingText = ""
        message = ""
        permissionManager.mode = appSettings.permissionMode()
        val providerConfig = store.active()
        activeProvider = providerConfig
        model = providerConfig?.model ?: context.getString(R.string.provider_unconfigured)

        currentJob = scope.launch {
            sending = true
            try {
                if (providerConfig == null) {
                    sent = sent + ChatMessage(
                        MessageRole.ASSISTANT,
                        "No model provider is active. Open Providers, add a custom endpoint, and select its model."
                    )
                    return@launch
                }

                val primaryProvider = store.provider(providerConfig)
                val providerCandidates = store.fallbackChain().mapNotNull { saved ->
                    if (saved.id == providerConfig.id) {
                        ProviderCandidate(saved.name, saved.model, primaryProvider)
                    } else {
                        runCatching {
                            ProviderCandidate(saved.name, saved.model, store.provider(saved))
                        }.getOrNull()
                    }
                }
                val provider = FallbackModelProvider(providerCandidates)
                val application = context.applicationContext as com.kestrel.app.KestrelApplication
                val registry = ToolRegistry().also { BuiltInTools(it) }
                DeviceTools(context).register(registry)
                AutomationTools().register(registry)
                WorkspaceFileTools(context, activeWorkspace, application.database.checkpoints()).register(registry)
                val skillCommands = SkillCommandRepository(
                    context,
                    com.kestrel.app.workspace.WorkspaceFileAccess(context, activeWorkspace)
                )
                skillCommands.registerTools(registry)
                val availableSkills = skillCommands.listSkills()
                val availableCommands = skillCommands.listCommands()
                val hookEngine = HookEngine(application.database.generic())
                val memoryTools = MemoryTools(application.database.memories())
                memoryTools.register(registry)
                val memoryIndex = memoryTools.index()
                val pluginManager = PluginManager(context, application.database.notes())
                val loadedPlugins = pluginManager.registerEnabled(registry)
                val mcpRegistry = McpServerRegistry(context)
                val mcpIssues = mcpRegistry.registerTools(registry)
                mcpIssues.forEach { issue ->
                    sent = sent + ChatMessage(
                        MessageRole.SYSTEM,
                        "MCP server '" + issue.serverName + "' could not load tools: " + issue.message
                    )
                }
                val instructionLoad = WorkspaceInstructionLoader(context, activeWorkspace).load(prompt)
                instructionLoad.warnings.forEach { warning ->
                    sent = sent + ChatMessage(MessageRole.SYSTEM, warning)
                }
                val now = ZonedDateTime.now()
                val systemPrompt = SystemPromptBuilder.build(
                    PromptContext(
                        dateTime = now.toString(),
                        timezone = TimeZone.getDefault().id,
                        device = "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}",
                        androidVersion = android.os.Build.VERSION.RELEASE ?: "unknown",
                        workspace = activeWorkspace.name,
                        scope = if (activeWorkspace.isSandbox) "app sandbox" else "user-selected SAF folder",
                        permissionMode = permissionManager.mode.name,
                        planMode = permissionManager.mode == PermissionMode.PLAN,
                        replyLanguage = "Auto"
                    ),
                    tools = registry.list(),
                    skills = availableSkills.map { "${it.name}: ${it.description}" },
                    commands = availableCommands.map { "/${it.name}: ${it.description} ${it.argumentHint}" },
                    plugins = loadedPlugins.map { "${it.name} v${it.version}: ${it.tools.joinToString { tool -> tool.name }}" },
                    mcp = mcpRegistry.all().filter { it.enabled }.map { it.name + ": " + it.url },
                    memory = memoryIndex,
                    instructions = instructionLoad.instructions
                )
                val agentMessages = listOf(ChatMessage(MessageRole.SYSTEM, systemPrompt)) + history
                val agent = AgentLoop(
                    provider = provider,
                    registry = registry,
                    permission = { toolName, risk, arguments ->
                        val hookResult = hookEngine.beforeTool(toolName, arguments)
                        hookResult.notifications.forEach { notice ->
                            sent = sent + ChatMessage(MessageRole.SYSTEM, notice)
                        }
                        if (hookResult.blocked) {
                            sent = sent + ChatMessage(
                                MessageRole.SYSTEM,
                                "A before-tool hook blocked '$toolName'. Disable or edit the matching hook in Settings > Hooks to allow it."
                            )
                            false
                        } else if (permissionManager.decide(toolName, risk) && !hookResult.requireApproval) {
                            true
                        } else {
                            val decision = CompletableDeferred<Boolean>()
                            pendingApproval = PendingToolApproval(toolName, risk, arguments, decision)
                            try {
                                decision.await()
                            } finally {
                                pendingApproval = null
                            }
                        }
                    },
                    afterTool = { toolName, arguments, result ->
                        val hookResult = hookEngine.afterTool(toolName, arguments, result)
                        hookResult.notifications.forEach { notice ->
                            sent = sent + ChatMessage(MessageRole.SYSTEM, notice)
                        }
                        if (hookResult.blocked) {
                            sent = sent + ChatMessage(
                                MessageRole.SYSTEM,
                                "An after-tool hook matched '$toolName' and reported a block. The tool already ran; after-tool hooks cannot roll it back."
                            )
                        }
                    },
                    onStreamChunk = { chunk -> streamingText += chunk }
                )
                agent.run(
                    messages = agentMessages,
                    model = providerConfig.model,
                    context = ToolContext(
                        workspaceRoot = activeWorkspace.treeUri ?: workspaceStore.sandboxRoot(activeWorkspace)?.absolutePath,
                        sessionId = sessionId,
                        source = "chat"
                    )
                ).collect { event ->
                    if (event.role == MessageRole.ASSISTANT) streamingText = ""
                    sent = sent + event
                }
            } catch (cancelled: CancellationException) {
                sent = sent + ChatMessage(MessageRole.ASSISTANT, context.getString(R.string.stopped))
                throw cancelled
            } catch (error: Exception) {
                val suggestion = (error as? com.kestrel.app.provider.ProviderError)?.suggestion
                val explanation = error.message ?: "The provider request failed. Check the provider URL, key, model, and network."
                sent = sent + ChatMessage(
                    MessageRole.ASSISTANT,
                    if (suggestion.isNullOrBlank()) explanation else "$explanation\n\nSuggested fix: $suggestion"
                )
            } finally {
                sending = false
                currentJob = null
            }
        }
    }

    LaunchedEffect(activeProvider?.id) {
        model = activeProvider?.model ?: context.getString(R.string.provider_unconfigured)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(stringResource(R.string.app_name))
                        Text(workspace, style = MaterialTheme.typography.labelSmall)
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onMenu) {
                        Icon(Icons.Default.Menu, contentDescription = stringResource(R.string.settings))
                    }
                },
                actions = { TextButton(onClick = onSettings) { Text(model) } }
            )
        },
        bottomBar = {
            Surface(shadowElevation = 4.dp, tonalElevation = 3.dp) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp)) {
                    attachmentName?.let {
                        Text("Attached: $it", style = MaterialTheme.typography.labelSmall)
                    }
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
                        IconButton(onClick = { attachmentPicker.launch(arrayOf("*/*")) }) {
                            Icon(Icons.Default.AttachFile, contentDescription = stringResource(R.string.attach))
                        }
                        OutlinedTextField(
                            value = message,
                            onValueChange = { message = it },
                            modifier = Modifier.weight(1f),
                            placeholder = { Text(stringResource(R.string.message_hint)) },
                            maxLines = 5,
                            shape = RoundedCornerShape(24.dp)
                        )
                        IconButton(
                            onClick = {
                                if (sending) currentJob?.cancel()
                                else submit(message)
                            }
                        ) {
                            Icon(
                                if (sending) Icons.Default.Stop else Icons.Default.Send,
                                contentDescription = stringResource(if (sending) R.string.stop else R.string.send),
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }
        }
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp)) {
            Row(
                Modifier.fillMaxWidth().padding(vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AssistChip(
                    onClick = { showWorkspacePicker = true },
                    label = { Text(workspace) },
                    leadingIcon = { Icon(Icons.Default.FolderOpen, contentDescription = null) }
                )
                AssistChip(
                    onClick = onSettings,
                    label = { Text(model) },
                    leadingIcon = { Icon(Icons.Default.Memory, contentDescription = null) }
                )
                Spacer(Modifier.weight(1f))
                Text("0%", style = MaterialTheme.typography.labelSmall)
            }
            if (sent.isEmpty()) {
                Spacer(Modifier.weight(1f))
                Text(stringResource(R.string.no_messages), style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.height(16.dp))
                listOf(
                    R.string.suggestion_1,
                    R.string.suggestion_2,
                    R.string.suggestion_3,
                    R.string.suggestion_4
                ).forEach { id ->
                    SuggestionChip(
                        onClick = { submit(context.getString(id)) },
                        label = { Text(stringResource(id)) },
                        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)
                    )
                }
                Spacer(Modifier.weight(2f))
            } else {
                LazyColumn(
                    Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(vertical = 12.dp)
                ) {
                    items(sent) { item ->
                        when (item.role) {
                            MessageRole.USER -> Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                                Surface(
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    shape = RoundedCornerShape(20.dp)
                                ) { Text(item.content, Modifier.padding(14.dp)) }
                            }
                            MessageRole.ASSISTANT -> Text(item.content, Modifier.fillMaxWidth())
                            MessageRole.TOOL -> Card(Modifier.fillMaxWidth()) {
                                Text(item.content, Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall)
                            }
                            MessageRole.SYSTEM -> Text(item.content, Modifier.fillMaxWidth(), style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
                if (sending && streamingText.isNotBlank()) {
                    Text(
                        streamingText + " ▍",
                        Modifier.fillMaxWidth().padding(vertical = 12.dp),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }

    if (showWorkspacePicker) {
        ModalBottomSheet(onDismissRequest = { showWorkspacePicker = false }) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("Switch workspace", style = MaterialTheme.typography.titleLarge)
                workspaces.forEach { item ->
                    ListItem(
                        headlineContent = { Text(item.name) },
                        supportingContent = {
                            Text(if (item.isSandbox) "Stored inside Kestrel" else "System folder permission")
                        },
                        modifier = Modifier.fillMaxWidth().clickable {
                            runCatching { workspaceStore.switchTo(item.id) }
                                .onSuccess { selected ->
                                    activeWorkspace = selected
                                    workspace = selected.name
                                    workspaces = workspaceStore.all()
                                    workspaceMessage = null
                                    showWorkspacePicker = false
                                }
                                .onFailure { workspaceMessage = it.message ?: "Workspace could not be opened." }
                        }
                    )
                    Divider()
                }
                OutlinedButton(
                    onClick = { workspacePicker.launch(null) },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Open folder") }
                Button(
                    onClick = {
                        runCatching { workspaceStore.createSandbox("Workspace ${workspaces.size + 1}") }
                            .onSuccess { selected ->
                                activeWorkspace = selected
                                workspace = selected.name
                                workspaces = workspaceStore.all()
                                workspaceMessage = null
                                showWorkspacePicker = false
                            }
                            .onFailure { workspaceMessage = it.message ?: "Workspace could not be created." }
                    },
                    modifier = Modifier.fillMaxWidth()
                ) { Text("Create in app") }
                workspaceMessage?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                Spacer(Modifier.height(18.dp))
            }
        }
    }

    pendingApproval?.let { approval ->
        AlertDialog(
            onDismissRequest = { approval.result.complete(false) },
            title = { Text("Approve tool action?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Tool: ${approval.name}")
                    Text("Risk: ${approval.risk.name}")
                    Text("Arguments:")
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text(approval.arguments, Modifier.fillMaxWidth().padding(10.dp))
                    }
                    if (approval.risk == RiskLevel.EXTERNAL || approval.risk == RiskLevel.DANGEROUS) {
                        Text("This risk level always requires approval for every action.")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { approval.result.complete(true) }) { Text("Allow once") }
            },
            dismissButton = {
                Row {
                    if (approval.risk != RiskLevel.EXTERNAL && approval.risk != RiskLevel.DANGEROUS) {
                        TextButton(onClick = {
                            permissionManager.alwaysAllow(approval.name)
                            appSettings.addAlwaysAllowed(approval.name)
                            approval.result.complete(true)
                        }) { Text("Always allow this tool") }
                    }
                    TextButton(onClick = { approval.result.complete(false) }) { Text("Deny") }
                }
            }
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SimpleScreen(title: String, onBack: () -> Unit, detail: String? = null) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.Default.ArrowBack, contentDescription = title)
                    }
                }
            )
        }
    ) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            detail?.let { Card { Text(it, Modifier.padding(16.dp)) } }
            Text(title, style = MaterialTheme.typography.headlineSmall)
            Text(
                stringResource(R.string.provider_unconfigured),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}
