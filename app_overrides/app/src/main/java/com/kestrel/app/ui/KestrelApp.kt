package com.kestrel.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.style.TextAlign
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
import androidx.compose.ui.unit.sp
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
    val rootContext = androidx.compose.ui.platform.LocalContext.current
    val nav = rememberNavController()
    var drawer by remember { mutableStateOf(false) }
    var drawerQuery by remember { mutableStateOf("") }
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    LaunchedEffect(drawer) {
        if (drawer) drawerState.open() else drawerState.close()
    }
    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet(
                drawerContainerColor = Color(0xFFF5F3EE),
                drawerContentColor = Color(0xFF292722)
            ) {
                Column(
                    Modifier.fillMaxHeight().padding(horizontal = 16.dp, vertical = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        Modifier.fillMaxWidth().padding(bottom = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = Color(0xFF292722),
                            modifier = Modifier.size(42.dp)
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = Color(0xFFF6F1E8))
                            }
                        }
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text("Kestrel", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                            Text(stringResource(R.string.drawer_subtitle), style = MaterialTheme.typography.labelSmall, color = Color(0xFF77736A))
                        }
                    }
                    NavigationDrawerItem(
                        label = { Text(stringResource(R.string.new_chat), fontWeight = FontWeight.SemiBold) },
                        selected = true,
                        onClick = { nav.navigate("chat") { launchSingleTop = true }; drawer = false },
                        icon = { Icon(Icons.Default.Add, contentDescription = null) },
                        shape = RoundedCornerShape(14.dp),
                        colors = NavigationDrawerItemDefaults.colors(
                            selectedContainerColor = Color(0xFFE7E2D8),
                            selectedTextColor = Color(0xFF292722),
                            selectedIconColor = Color(0xFF292722)
                        )
                    )
                    OutlinedTextField(
                        value = drawerQuery,
                        onValueChange = { drawerQuery = it },
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                        singleLine = true,
                        placeholder = { Text(stringResource(R.string.search)) },
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                        shape = RoundedCornerShape(14.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = Color(0xFFB9684E),
                            unfocusedBorderColor = Color(0xFFE4DED5)
                        )
                    )
                    Text(
                        stringResource(R.string.drawer_section_workspace),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF8B867C),
                        modifier = Modifier.padding(start = 14.dp, top = 14.dp, bottom = 2.dp)
                    )
                    listOf(
                        R.string.workspace_files to "files",
                        R.string.memory to "memory"
                    ).filter { drawerQuery.isBlank() || rootContext.getString(it.first).contains(drawerQuery, true) }
                        .forEach { (label, route) ->
                            NavigationDrawerItem(
                                label = { Text(stringResource(label)) },
                                selected = false,
                                onClick = { nav.navigate(route); drawer = false; drawerQuery = "" },
                                icon = {
                                    Icon(
                                        if (route == "files") Icons.Default.FolderOpen else Icons.Default.BookmarkBorder,
                                        contentDescription = null
                                    )
                                },
                                shape = RoundedCornerShape(12.dp)
                            )
                        }
                    Text(
                        stringResource(R.string.drawer_section_tools),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF8B867C),
                        modifier = Modifier.padding(start = 14.dp, top = 14.dp, bottom = 2.dp)
                    )
                    listOf(
                        R.string.skills to "skills",
                        R.string.commands to "commands",
                        R.string.plugins to "plugins",
                        R.string.mcp to "mcp",
                        R.string.schedules to "schedules",
                        R.string.diagnostics to "diagnostics",
                        R.string.providers to "providers",
                        R.string.settings to "settings",
                        R.string.hooks to "hooks"
                    ).filter { drawerQuery.isBlank() || rootContext.getString(it.first).contains(drawerQuery, true) }
                        .forEach { (label, route) ->
                            NavigationDrawerItem(
                                label = { Text(stringResource(label)) },
                                selected = false,
                                onClick = { nav.navigate(route); drawer = false; drawerQuery = "" },
                                shape = RoundedCornerShape(12.dp)
                            )
                        }
                    Spacer(Modifier.weight(1f))
                    Text(
                        "Custom models · Local workspace",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFF8B867C),
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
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
        containerColor = Color(0xFFFAF9F6),
        topBar = {
            Surface(color = Color(0xFFFAF9F6)) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = onMenu, modifier = Modifier.size(42.dp)) {
                            Icon(Icons.Default.Menu, contentDescription = stringResource(R.string.settings), tint = Color(0xFF403D37))
                        }
                        Spacer(Modifier.width(4.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Kestrel", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold, color = Color(0xFF292722))
                            Text(stringResource(R.string.chat_subtitle), style = MaterialTheme.typography.labelSmall, color = Color(0xFF878278))
                        }
                        IconButton(onClick = {
                            currentJob?.cancel()
                            sent = emptyList()
                            streamingText = ""
                            message = ""
                            attachmentName = null
                            attachmentUri = null
                        }, modifier = Modifier.size(42.dp)) {
                            Icon(Icons.Default.Edit, contentDescription = stringResource(R.string.new_chat), tint = Color(0xFF625E55))
                        }
                        IconButton(onClick = onSettings, modifier = Modifier.size(42.dp)) {
                            Icon(Icons.Default.Tune, contentDescription = stringResource(R.string.providers), tint = Color(0xFF625E55))
                        }
                    }
                    Row(
                        Modifier.fillMaxWidth().padding(start = 4.dp, top = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AssistChip(
                            onClick = { showWorkspacePicker = true },
                            label = { Text(workspace, maxLines = 1) },
                            leadingIcon = { Icon(Icons.Default.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp)) },
                            shape = RoundedCornerShape(12.dp),
                            colors = AssistChipDefaults.assistChipColors(
                                containerColor = Color(0xFFF0EEE8),
                                labelColor = Color(0xFF58544C),
                                leadingIconContentColor = Color(0xFF777168)
                            )
                        )
                        AssistChip(
                            onClick = onSettings,
                            label = { Text(model, maxLines = 1) },
                            leadingIcon = { Icon(Icons.Default.Memory, contentDescription = null, modifier = Modifier.size(16.dp)) },
                            shape = RoundedCornerShape(12.dp),
                            colors = AssistChipDefaults.assistChipColors(
                                containerColor = Color(0xFFF0EEE8),
                                labelColor = Color(0xFF58544C),
                                leadingIconContentColor = Color(0xFF777168)
                            )
                        )
                        Spacer(Modifier.weight(1f))
                        if (sending) {
                            Text(stringResource(R.string.working_label), style = MaterialTheme.typography.labelSmall, color = Color(0xFF8A6C45))
                        }
                    }
                }
            }
        },
        bottomBar = {
            Surface(color = Color(0xFFFAF9F6)) {
                Column(
                    Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Surface(
                        modifier = Modifier.fillMaxWidth().border(1.dp, Color(0xFFE7E3DC), RoundedCornerShape(26.dp)),
                        shape = RoundedCornerShape(26.dp),
                        color = Color.White,
                        shadowElevation = 2.dp
                    ) {
                        Column(Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
                            attachmentName?.let {
                                Row(
                                    Modifier.fillMaxWidth().padding(start = 8.dp, end = 4.dp, bottom = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Default.AttachFile, contentDescription = null, modifier = Modifier.size(15.dp), tint = Color(0xFF817B70))
                                    Text(it, modifier = Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, color = Color(0xFF625E55), maxLines = 1)
                                    IconButton(onClick = { attachmentName = null; attachmentUri = null }, modifier = Modifier.size(28.dp)) {
                                        Icon(Icons.Default.Close, contentDescription = stringResource(R.string.cancel), modifier = Modifier.size(16.dp))
                                    }
                                }
                            }
                            TextField(
                                value = message,
                                onValueChange = { message = it },
                                modifier = Modifier.fillMaxWidth().heightIn(min = 46.dp),
                                placeholder = { Text(stringResource(R.string.message_hint), color = Color(0xFF99948A)) },
                                maxLines = 5,
                                colors = TextFieldDefaults.colors(
                                    focusedContainerColor = Color.Transparent,
                                    unfocusedContainerColor = Color.Transparent,
                                    disabledContainerColor = Color.Transparent,
                                    errorContainerColor = Color.Transparent,
                                    focusedIndicatorColor = Color.Transparent,
                                    unfocusedIndicatorColor = Color.Transparent,
                                    disabledIndicatorColor = Color.Transparent
                                )
                            )
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                IconButton(onClick = { attachmentPicker.launch(arrayOf("*/*")) }) {
                                    Icon(Icons.Default.Add, contentDescription = stringResource(R.string.attach), tint = Color(0xFF716C62))
                                }
                                Spacer(Modifier.weight(1f))
                                IconButton(
                                    onClick = {
                                        if (sending) currentJob?.cancel() else submit(message)
                                    },
                                    enabled = sending || message.isNotBlank(),
                                    modifier = Modifier.size(42.dp).clip(CircleShape).background(
                                        if (sending || message.isNotBlank()) Color(0xFF292722) else Color(0xFFE7E4DE)
                                    )
                                ) {
                                    Icon(
                                        if (sending) Icons.Default.Stop else Icons.Default.ArrowUpward,
                                        contentDescription = stringResource(if (sending) R.string.stop else R.string.send),
                                        tint = if (sending || message.isNotBlank()) Color.White else Color(0xFF9B978E)
                                    )
                                }
                            }
                        }
                    }
                    Text(
                        stringResource(R.string.chat_disclaimer),
                        modifier = Modifier.padding(top = 8.dp),
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFF9A958B)
                    )
                }
            }
        }
    ) { padding ->
        Column(
            Modifier.fillMaxSize().background(Color(0xFFFAF9F6)).padding(padding)
        ) {
            if (sent.isEmpty()) {
                KestrelWelcome { id -> submit(context.getString(id)) }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(20.dp),
                    contentPadding = PaddingValues(horizontal = 18.dp, vertical = 20.dp)
                ) {
                    items(sent) { item -> KestrelMessageRow(item) }
                    if (sending && streamingText.isNotBlank()) {
                        item { KestrelMessageRow(ChatMessage(MessageRole.ASSISTANT, streamingText + " ▍")) }
                    }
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

@Composable
private fun KestrelWelcome(onSuggestion: (Int) -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(horizontal = 22.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Spacer(Modifier.weight(1.05f))
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = Color(0xFFECE8DF),
            modifier = Modifier.size(58.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = Color(0xFF705B42), modifier = Modifier.size(28.dp))
            }
        }
        Spacer(Modifier.height(20.dp))
        Text(
            stringResource(R.string.no_messages),
            style = MaterialTheme.typography.headlineMedium,
            textAlign = TextAlign.Center,
            fontWeight = FontWeight.Medium,
            color = Color(0xFF302D27)
        )
        Spacer(Modifier.height(8.dp))
        Text(
            stringResource(R.string.chat_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            textAlign = TextAlign.Center,
            color = Color(0xFF8A857B)
        )
        Spacer(Modifier.height(30.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            KestrelSuggestion(R.string.suggestion_1, Icons.Default.FolderOpen, Modifier.weight(1f)) { onSuggestion(R.string.suggestion_1) }
            KestrelSuggestion(R.string.suggestion_2, Icons.Default.EditNote, Modifier.weight(1f)) { onSuggestion(R.string.suggestion_2) }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            KestrelSuggestion(R.string.suggestion_3, Icons.Default.Description, Modifier.weight(1f)) { onSuggestion(R.string.suggestion_3) }
            KestrelSuggestion(R.string.suggestion_4, Icons.Default.HealthAndSafety, Modifier.weight(1f)) { onSuggestion(R.string.suggestion_4) }
        }
        Spacer(Modifier.weight(1.35f))
    }
}

@Composable
private fun KestrelSuggestion(label: Int, icon: androidx.compose.ui.graphics.vector.ImageVector, modifier: Modifier, onClick: () -> Unit) {
    Surface(
        modifier = modifier.padding(vertical = 5.dp).heightIn(min = 76.dp).border(1.dp, Color(0xFFE9E5DE), RoundedCornerShape(17.dp)).clickable(onClick = onClick),
        shape = RoundedCornerShape(17.dp),
        color = Color(0xFFFFFEFC)
    ) {
        Column(Modifier.padding(horizontal = 13.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Icon(icon, contentDescription = null, tint = Color(0xFF88745B), modifier = Modifier.size(18.dp))
            Text(stringResource(label), style = MaterialTheme.typography.labelLarge, color = Color(0xFF4D4941))
        }
    }
}

@Composable
private fun KestrelMessageRow(item: ChatMessage) {
    when (item.role) {
        MessageRole.USER -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            Surface(
                modifier = Modifier.fillMaxWidth(0.88f),
                shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp, bottomStart = 20.dp, bottomEnd = 6.dp),
                color = Color(0xFFEDEAE3)
            ) {
                Text(item.content, Modifier.padding(horizontal = 17.dp, vertical = 13.dp), color = Color(0xFF302D27), style = MaterialTheme.typography.bodyLarge)
            }
        }
        MessageRole.ASSISTANT -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Start, verticalAlignment = Alignment.Top) {
            Surface(shape = CircleShape, color = Color(0xFFECE8DF), modifier = Modifier.size(30.dp)) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(Icons.Default.AutoAwesome, contentDescription = null, tint = Color(0xFF806B4F), modifier = Modifier.size(17.dp))
                }
            }
            Spacer(Modifier.width(11.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.assistant_label), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = Color(0xFF8A857B))
                Spacer(Modifier.height(5.dp))
                KestrelMessageBody(item.content)
            }
        }
        MessageRole.TOOL -> {
            var expanded by remember(item.toolCallId, item.content) { mutableStateOf(false) }
            Surface(
                modifier = Modifier.fillMaxWidth().clickable { expanded = !expanded },
                shape = RoundedCornerShape(16.dp),
                color = Color(0xFFF0EEE9)
            ) {
                Column(Modifier.padding(13.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Terminal, contentDescription = null, tint = Color(0xFF827A6E), modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.tool_result_label), style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = Color(0xFF777168))
                        Spacer(Modifier.weight(1f))
                        Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore, contentDescription = null, tint = Color(0xFF777168))
                    }
                    if (expanded) {
                        Spacer(Modifier.height(10.dp))
                        Text(item.content, style = MaterialTheme.typography.bodySmall, color = Color(0xFF555149))
                    }
                }
            }
        }
        MessageRole.SYSTEM -> Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            Icon(Icons.Default.Info, contentDescription = null, tint = Color(0xFF978B78), modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(9.dp))
            Text(item.content, style = MaterialTheme.typography.bodySmall, color = Color(0xFF827C71), lineHeight = 19.sp)
        }
    }
}

@Composable
private fun KestrelMessageBody(content: String) {
    val codeFence = "```"
    val pattern = remember { Regex("(?s)" + codeFence + "([^\\n]*)\\n(.*?)" + codeFence) }
    val matches = remember(content) { pattern.findAll(content).toList() }
    if (matches.isEmpty()) {
        Text(content, color = Color(0xFF302D27), style = MaterialTheme.typography.bodyLarge, lineHeight = 25.sp)
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            var cursor = 0
            matches.forEach { match ->
                val before = content.substring(cursor, match.range.first)
                if (before.isNotBlank()) Text(before, color = Color(0xFF302D27), style = MaterialTheme.typography.bodyLarge, lineHeight = 25.sp)
                KestrelCodePanel(match.groupValues[1].trim().ifBlank { "Code" }, match.groupValues[2].trimEnd())
                cursor = match.range.last + 1
            }
            val after = content.substring(cursor)
            if (after.isNotBlank()) Text(after, color = Color(0xFF302D27), style = MaterialTheme.typography.bodyLarge, lineHeight = 25.sp)
        }
    }
}

@Composable
private fun KestrelCodePanel(language: String, code: String) {
    val clipboard = LocalClipboardManager.current
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(15.dp),
        color = Color(0xFFF2F0EB),
        border = androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFE7E2DA))
    ) {
        Column {
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Code, contentDescription = null, tint = Color(0xFF81796D), modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(7.dp))
                Text(language, style = MaterialTheme.typography.labelSmall, color = Color(0xFF777168), modifier = Modifier.weight(1f))
                TextButton(onClick = { clipboard.setText(AnnotatedString(code)) }, contentPadding = PaddingValues(horizontal = 7.dp, vertical = 0.dp)) {
                    Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.copy), style = MaterialTheme.typography.labelSmall)
                }
            }
            Divider(color = Color(0xFFE3DED5))
            Text(code, Modifier.fillMaxWidth().padding(13.dp), fontFamily = FontFamily.Monospace, fontSize = 12.sp, lineHeight = 18.sp, color = Color(0xFF37342F))
        }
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
