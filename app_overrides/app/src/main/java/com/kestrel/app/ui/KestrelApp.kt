package com.kestrel.app.ui

import androidx.compose.foundation.isSystemInDarkTheme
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

private val Indigo = Color(0xFF565FCF)

@Composable
fun KestrelTheme(content: @Composable () -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val dark = isSystemInDarkTheme()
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
            }
        },
        gesturesEnabled = drawer
    ) {
        NavHost(navController = nav, startDestination = "chat") {
            composable("chat") {
                ChatScreen(onMenu = { drawer = true }, onSettings = { nav.navigate("providers") })
            }
            composable("providers") { ProvidersScreen(onBack = { nav.popBackStack() }) }
            composable("settings") {
                SimpleScreen(stringResource(R.string.settings), onBack = { nav.popBackStack() })
            }
            composable("files") {
                SimpleScreen(
                    stringResource(R.string.workspace_files),
                    onBack = { nav.popBackStack() },
                    detail = stringResource(R.string.check_files)
                )
            }
            composable("memory") {
                SimpleScreen(stringResource(R.string.memory), onBack = { nav.popBackStack() })
            }
            composable("skills") {
                SimpleScreen(stringResource(R.string.skills), onBack = { nav.popBackStack() })
            }
            composable("commands") {
                SimpleScreen(stringResource(R.string.commands), onBack = { nav.popBackStack() })
            }
            composable("plugins") {
                SimpleScreen(stringResource(R.string.plugins), onBack = { nav.popBackStack() })
            }
            composable("mcp") {
                SimpleScreen(stringResource(R.string.mcp), onBack = { nav.popBackStack() })
            }
            composable("schedules") {
                SimpleScreen(stringResource(R.string.schedules), onBack = { nav.popBackStack() })
            }
            composable("diagnostics") {
                SimpleScreen(
                    stringResource(R.string.diagnostics),
                    onBack = { nav.popBackStack() },
                    detail = stringResource(R.string.workspace_health)
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ChatScreen(onMenu: () -> Unit, onSettings: () -> Unit) {
    var message by remember { mutableStateOf("") }
    val context = androidx.compose.ui.platform.LocalContext.current
    var workspace by remember { mutableStateOf(context.getString(R.string.workspace_empty)) }
    var model by remember { mutableStateOf(context.getString(R.string.provider_unconfigured)) }
    var sent by remember { mutableStateOf(listOf<Pair<Boolean, String>>()) }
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
                Row(
                    Modifier.fillMaxWidth().padding(10.dp),
                    verticalAlignment = Alignment.Bottom
                ) {
                    IconButton(onClick = {}) {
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
                            if (message.isNotBlank()) {
                                sent = sent + (true to message)
                                message = ""
                            }
                        }
                    ) {
                        Icon(
                            Icons.Default.Send,
                            contentDescription = stringResource(R.string.send),
                            tint = MaterialTheme.colorScheme.primary
                        )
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
                    onClick = {},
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
                        onClick = { sent = sent + (true to context.getString(id)) },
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
                        if (item.first) {
                            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                                Surface(
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    shape = RoundedCornerShape(20.dp)
                                ) {
                                    Text(item.second, Modifier.padding(14.dp))
                                }
                            }
                        }
                    }
                }
            }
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
