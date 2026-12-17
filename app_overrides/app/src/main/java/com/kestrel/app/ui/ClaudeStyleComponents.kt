package com.kestrel.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kestrel.app.R
import com.kestrel.app.model.ChatMessage
import com.kestrel.app.model.MessageRole

@Composable
fun KestrelDrawer(
    workspace: String,
    onWorkspace: () -> Unit,
    onNewChat: () -> Unit,
    onNavigate: (String) -> Unit
) {
    var query by remember { mutableStateOf("") }
    val groups = listOf(
        stringResource(R.string.drawer_tools) to listOf(
            Triple(R.string.workspace_files, "files", Icons.Outlined.FolderOpen),
            Triple(R.string.memory, "memory", Icons.Outlined.Psychology),
            Triple(R.string.skills, "skills", Icons.Outlined.AutoAwesome),
            Triple(R.string.commands, "commands", Icons.Outlined.Terminal),
            Triple(R.string.plugins, "plugins", Icons.Outlined.Extension),
            Triple(R.string.mcp, "mcp", Icons.Outlined.Hub),
            Triple(R.string.schedules, "schedules", Icons.Outlined.Schedule),
            Triple(R.string.diagnostics, "diagnostics", Icons.Outlined.MonitorHeart)
        ),
        stringResource(R.string.drawer_settings) to listOf(
            Triple(R.string.providers, "providers", Icons.Outlined.Tune),
            Triple(R.string.settings, "settings", Icons.Outlined.Settings)
        )
    )
    ModalDrawerSheet(
        modifier = Modifier.width(320.dp),
        drawerContainerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(Modifier.fillMaxSize().padding(horizontal = 18.dp)) {
            Row(
                Modifier.fillMaxWidth().padding(top = 24.dp, bottom = 22.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    modifier = Modifier.size(38.dp),
                    shape = RoundedCornerShape(13.dp),
                    color = MaterialTheme.colorScheme.primary
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text("K", color = MaterialTheme.colorScheme.onPrimary, fontSize = 21.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("Kestrel", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                    Text(stringResource(R.string.drawer_chat_title), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Icon(Icons.Outlined.MoreHoriz, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }

            Button(
                onClick = onNewChat,
                modifier = Modifier.fillMaxWidth().height(48.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
            ) {
                Icon(Icons.Outlined.Edit, contentDescription = null)
                Spacer(Modifier.width(9.dp))
                Text(stringResource(R.string.new_chat), fontWeight = FontWeight.Medium)
            }
            Spacer(Modifier.height(16.dp))
            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                placeholder = { Text(stringResource(R.string.drawer_search)) },
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                    focusedBorderColor = MaterialTheme.colorScheme.outline
                )
            )
            Spacer(Modifier.height(18.dp))
            Surface(
                modifier = Modifier.fillMaxWidth().clickable(onClick = onWorkspace),
                shape = RoundedCornerShape(15.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.62f)
            ) {
                Row(Modifier.padding(horizontal = 13.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.FolderOpen, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.workspace), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(workspace, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Icon(Icons.Default.ChevronRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Spacer(Modifier.height(22.dp))
            groups.forEach { (heading, destinations) ->
                Text(
                    heading.uppercase(),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontWeight = FontWeight.SemiBold,
                    letterSpacing = 1.1.sp,
                    modifier = Modifier.padding(start = 9.dp, bottom = 8.dp)
                )
                destinations.filter { query.isBlank() || stringResource(it.first).contains(query, true) }
                    .forEach { (label, route, icon) ->
                        NavigationDrawerItem(
                            label = { Text(stringResource(label), style = MaterialTheme.typography.bodyMedium) },
                            selected = false,
                            onClick = { onNavigate(route) },
                            icon = { Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp)) },
                            shape = RoundedCornerShape(13.dp),
                            modifier = Modifier.fillMaxWidth().height(48.dp).padding(vertical = 1.dp)
                        )
                    }
                Spacer(Modifier.height(12.dp))
            }
            Spacer(Modifier.weight(1f))
            Text(
                "Custom provider harness",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 9.dp, bottom = 18.dp)
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun KestrelChatTopBar(
    model: String,
    workspace: String,
    onMenu: () -> Unit,
    onNewChat: () -> Unit,
    onModel: () -> Unit
) {
    TopAppBar(
        title = {
            Column {
                Text("Kestrel", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(
                    model,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        navigationIcon = {
            IconButton(onClick = onMenu) {
                Icon(Icons.Outlined.Menu, contentDescription = stringResource(R.string.settings))
            }
        },
        actions = {
            TextButton(onClick = onModel, contentPadding = PaddingValues(horizontal = 8.dp)) {
                Text(workspace, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium)
                Icon(Icons.Default.ExpandMore, contentDescription = null)
            }
            IconButton(onClick = onNewChat) {
                Icon(Icons.Outlined.EditSquare, contentDescription = stringResource(R.string.new_chat))
            }
        },
        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background)
    )
}

@Composable
fun KestrelWelcome(onSuggestion: (Int) -> Unit) {
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp),
        verticalArrangement = Arrangement.spacedBy(0.dp)
    ) {
        Spacer(Modifier.weight(1f, fill = false))
        Text(
            stringResource(R.string.greeting_title),
            style = MaterialTheme.typography.headlineLarge,
            fontWeight = FontWeight.Medium,
            lineHeight = 39.sp,
            color = MaterialTheme.colorScheme.onBackground
        )
        Spacer(Modifier.height(9.dp))
        Text(
            stringResource(R.string.greeting_subtitle),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            lineHeight = 25.sp
        )
        Spacer(Modifier.height(28.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            WelcomeCard(R.string.suggestion_1, Icons.Outlined.FolderOpen, Modifier.weight(1f)) { onSuggestion(R.string.suggestion_1) }
            WelcomeCard(R.string.suggestion_2, Icons.Outlined.ListAlt, Modifier.weight(1f)) { onSuggestion(R.string.suggestion_2) }
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            WelcomeCard(R.string.suggestion_3, Icons.Outlined.Description, Modifier.weight(1f)) { onSuggestion(R.string.suggestion_3) }
            WelcomeCard(R.string.suggestion_4, Icons.Outlined.HealthAndSafety, Modifier.weight(1f)) { onSuggestion(R.string.suggestion_4) }
        }
        Spacer(Modifier.weight(1f))
    }
}

@Composable
private fun WelcomeCard(label: Int, icon: androidx.compose.ui.graphics.vector.ImageVector, modifier: Modifier, onClick: () -> Unit) {
    Surface(
        modifier = modifier.heightIn(min = 88.dp).clickable(onClick = onClick),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(20.dp))
            Text(stringResource(label), style = MaterialTheme.typography.labelLarge, lineHeight = 18.sp)
        }
    }
}

@Composable
fun KestrelComposer(
    message: String,
    attachmentName: String?,
    workspace: String,
    sending: Boolean,
    onMessageChange: (String) -> Unit,
    onAttach: () -> Unit,
    onClearAttachment: () -> Unit,
    onWorkspace: () -> Unit,
    onSend: () -> Unit
) {
    Surface(
        color = MaterialTheme.colorScheme.background,
        shadowElevation = 0.dp
    ) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 9.dp)) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(26.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                shadowElevation = 2.dp
            ) {
                Column(Modifier.padding(horizontal = 13.dp, vertical = 9.dp)) {
                    if (attachmentName != null) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant
                        ) {
                            Row(
                                Modifier.padding(start = 9.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Outlined.AttachFile, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(5.dp))
                                Text(attachmentName, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                                IconButton(onClick = onClearAttachment, modifier = Modifier.size(25.dp)) {
                                    Icon(Icons.Default.Close, contentDescription = stringResource(R.string.cancel), modifier = Modifier.size(15.dp))
                                }
                            }
                        }
                        Spacer(Modifier.height(5.dp))
                    }
                    TextField(
                        value = message,
                        onValueChange = onMessageChange,
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text(stringResource(R.string.message_hint), color = MaterialTheme.colorScheme.onSurfaceVariant) },
                        maxLines = 6,
                        colors = TextFieldDefaults.colors(
                            focusedContainerColor = Color.Transparent,
                            unfocusedContainerColor = Color.Transparent,
                            disabledContainerColor = Color.Transparent,
                            focusedIndicatorColor = Color.Transparent,
                            unfocusedIndicatorColor = Color.Transparent,
                            cursorColor = MaterialTheme.colorScheme.primary
                        )
                    )
                    Spacer(Modifier.height(4.dp))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        IconButton(onClick = onAttach, modifier = Modifier.size(40.dp)) {
                            Icon(Icons.Outlined.Add, contentDescription = stringResource(R.string.attach), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        TextButton(onClick = onWorkspace, contentPadding = PaddingValues(horizontal = 8.dp)) {
                            Icon(Icons.Outlined.FolderOpen, contentDescription = null, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(5.dp))
                            Text(workspace, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelSmall)
                        }
                        Spacer(Modifier.weight(1f))
                        FilledIconButton(
                            onClick = onSend,
                            enabled = sending || message.isNotBlank(),
                            modifier = Modifier.size(40.dp),
                            shape = CircleShape,
                            colors = IconButtonDefaults.filledIconButtonColors(
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                                disabledContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                                disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        ) {
                            Icon(if (sending) Icons.Default.Stop else Icons.AutoMirrored.Filled.ArrowUpward, contentDescription = stringResource(if (sending) R.string.stop else R.string.send))
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun KestrelMessageRow(item: ChatMessage) {
    when (item.role) {
        MessageRole.USER -> {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Surface(
                    modifier = Modifier.widthIn(max = 330.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp, bottomStart = 22.dp, bottomEnd = 6.dp)
                ) {
                    KestrelMessageBody(item.content, Modifier.padding(horizontal = 16.dp, vertical = 12.dp))
                }
            }
        }
        MessageRole.ASSISTANT -> {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
                Surface(
                    modifier = Modifier.size(30.dp),
                    shape = RoundedCornerShape(11.dp),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.AutoAwesome, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(17.dp))
                    }
                }
                Spacer(Modifier.width(11.dp))
                Column(Modifier.weight(1f)) {
                    Text("Kestrel", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                    Spacer(Modifier.height(5.dp))
                    KestrelMessageBody(item.content, Modifier.fillMaxWidth())
                }
            }
        }
        MessageRole.TOOL -> {
            var expanded by remember { mutableStateOf(false) }
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.58f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(Modifier.padding(12.dp)) {
                    Row(
                        Modifier.fillMaxWidth().clickable { expanded = !expanded },
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Outlined.Terminal, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.tool_result), style = MaterialTheme.typography.labelMedium, modifier = Modifier.weight(1f))
                        Icon(if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (expanded) {
                        Spacer(Modifier.height(9.dp))
                        KestrelMessageBody(item.content, Modifier.fillMaxWidth())
                    } else {
                        Text(item.content.take(140).replace("\n", " "), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 25.dp, top = 4.dp))
                    }
                }
            }
        }
        MessageRole.SYSTEM -> {
            Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.Top) {
                Icon(Icons.Outlined.Info, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(9.dp))
                Text(item.content, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
fun KestrelMessageBody(content: String, modifier: Modifier = Modifier) {
    val pattern = remember { Regex("(?s)\u0060\u0060\u0060([^\n]*)\n(.*?)\u0060\u0060\u0060") }
    val matches = remember(content) { pattern.findAll(content).toList() }
    if (matches.isEmpty()) {
        Text(content, modifier, style = MaterialTheme.typography.bodyLarge, lineHeight = 25.sp, color = MaterialTheme.colorScheme.onSurface)
    } else {
        Column(modifier, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            var cursor = 0
            matches.forEach { match ->
                val before = content.substring(cursor, match.range.first)
                if (before.isNotBlank()) Text(before, style = MaterialTheme.typography.bodyLarge, lineHeight = 25.sp)
                CodePanel(match.groupValues[1].trim().ifBlank { "Code" }, match.groupValues[2].trimEnd())
                cursor = match.range.last + 1
            }
            val after = content.substring(cursor)
            if (after.isNotBlank()) Text(after, style = MaterialTheme.typography.bodyLarge, lineHeight = 25.sp)
        }
    }
}

@Composable
private fun CodePanel(language: String, code: String) {
    val clipboard = LocalClipboardManager.current
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(15.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.78f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Icons.Outlined.Code, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(7.dp))
                Text(language, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                TextButton(onClick = { clipboard.setText(AnnotatedString(code)) }, contentPadding = PaddingValues(horizontal = 7.dp, vertical = 0.dp)) {
                    Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.copy), style = MaterialTheme.typography.labelSmall)
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Text(
                code,
                Modifier.fillMaxWidth().padding(13.dp),
                fontFamily = FontFamily.Monospace,
                fontSize = 12.sp,
                lineHeight = 18.sp,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}
