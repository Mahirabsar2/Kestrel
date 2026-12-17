package com.kestrel.app.workspace

import android.content.Context
import com.kestrel.app.model.RiskLevel
import com.kestrel.app.model.ToolDefinition
import com.kestrel.app.model.ToolResult
import com.kestrel.app.tools.Tool
import com.kestrel.app.tools.ToolRegistry
import kotlinx.serialization.json.jsonPrimitive
import java.io.File

data class SkillDescriptor(
    val name: String,
    val description: String,
    val path: String,
    val apps: List<String>,
    val allowedTools: List<String>,
    val body: String
)

data class CommandDescriptor(
    val name: String,
    val description: String,
    val argumentHint: String,
    val path: String,
    val template: String
)

class SkillCommandRepository(
    context: Context,
    private val access: WorkspaceFileAccess
) {
    private val libraryRoot = File(context.filesDir, "skills")

    fun listSkills(): List<SkillDescriptor> {
        val result = mutableListOf<SkillDescriptor>()
        access.walk().filter { !it.isDirectory && it.name.equals("SKILL.md", true) }.forEach { item ->
            val raw = runCatching { access.readFile(item.path) }.getOrNull() ?: return@forEach
            val parsed = frontMatter(raw)
            val name = parsed.first["name"]?.takeIf { it.isNotBlank() }
                ?: item.path.substringBeforeLast('/').substringAfterLast('/')
            val description = parsed.first["description"].orEmpty()
            result += SkillDescriptor(
                name,
                description,
                item.path,
                parsed.first["apps"].orEmpty().split(',').map { it.trim() }.filter { it.isNotBlank() },
                parsed.first["allowed-tools"].orEmpty().split(',').map { it.trim() }.filter { it.isNotBlank() },
                parsed.second
            )
        }
        if (libraryRoot.isDirectory) {
            libraryRoot.walkTopDown().filter { it.isFile && it.name.equals("SKILL.md", true) }.forEach { file ->
                val raw = runCatching { file.readText() }.getOrNull() ?: return@forEach
                val parsed = frontMatter(raw)
                val name = parsed.first["name"]?.takeIf { it.isNotBlank() } ?: file.parentFile?.name.orEmpty()
                result += SkillDescriptor(
                    name, parsed.first["description"].orEmpty(),
                    "library:${file.relativeTo(libraryRoot).invariantSeparatorsPath}",
                    parsed.first["apps"].orEmpty().split(',').map { it.trim() }.filter { it.isNotBlank() },
                    parsed.first["allowed-tools"].orEmpty().split(',').map { it.trim() }.filter { it.isNotBlank() },
                    parsed.second
                )
            }
        }
        return result.distinctBy { it.name.lowercase() }.sortedBy { it.name.lowercase() }
    }

    fun loadSkill(name: String): SkillDescriptor {
        return listSkills().firstOrNull { it.name.equals(name, true) }
            ?: throw IllegalArgumentException("Skill '$name' was not found. Use list_skills to see available skills.")
    }

    fun listCommands(): List<CommandDescriptor> {
        return access.walk().filter { !it.isDirectory && it.name.endsWith(".md", true) &&
            (it.path.startsWith(".kestrel/commands/") || it.path.startsWith(".claude/commands/"))
        }.mapNotNull { item ->
            val raw = runCatching { access.readFile(item.path) }.getOrNull() ?: return@mapNotNull null
            val parsed = frontMatter(raw)
            val name = item.name.removeSuffix(".md")
            CommandDescriptor(
                name = name,
                description = parsed.first["description"].orEmpty(),
                argumentHint = parsed.first["argument-hint"].orEmpty(),
                path = item.path,
                template = parsed.second
            )
        }.sortedBy { it.name.lowercase() }
    }

    fun runCommand(name: String, arguments: String): String {
        val command = listCommands().firstOrNull { it.name.equals(name, true) }
            ?: throw IllegalArgumentException("Command '/$name' was not found. Use list_commands to see available commands.")
        val args = arguments.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        var rendered = command.template.replace("$" + "ARGUMENTS", arguments.trim())
        for (index in 1..9) {
            rendered = rendered.replace("$" + index, args.getOrNull(index - 1).orEmpty())
        }
        return "Custom command: /$name\nDescription: ${command.description}\n\n$rendered"
    }

    fun registerTools(registry: ToolRegistry) {
        registry.register(Tool(
            ToolDefinition(
                "list_skills",
                "List available workspace and app-library skills with descriptions. Load a matching skill before a task.",
                RiskLevel.READ
            )
        ) { _, _ ->
            val rows = listSkills()
            ToolResult(rows.joinToString("\n") { "- ${it.name}: ${it.description} (path: ${it.path})" }
                .ifBlank { "No skills are installed in this workspace or app library." })
        })

        registry.register(Tool(
            ToolDefinition(
                "load_skill",
                "Load the full instructions for a named skill. Use this before starting a matching task.",
                RiskLevel.READ,
                """{"type":"object","properties":{"name":{"type":"string"}},"required":["name"]}"""
            )
        ) { args, _ ->
            val name = args["name"]?.jsonPrimitive?.content.orEmpty()
            val skill = loadSkill(name)
            ToolResult(
                "Skill: ${skill.name}\nDescription: ${skill.description}\nAllowed tools: ${skill.allowedTools.joinToString()}\n\n${skill.body}".take(12_000)
            )
        })

        registry.register(Tool(
            ToolDefinition(
                "list_commands",
                "List custom slash commands available in .kestrel/commands and .claude/commands.",
                RiskLevel.READ
            )
        ) { _, _ ->
            val rows = listCommands()
            ToolResult(rows.joinToString("\n") { "- /${it.name}: ${it.description} ${it.argumentHint}" }
                .ifBlank { "No custom slash commands are configured." })
        })

        registry.register(Tool(
            ToolDefinition(
                "run_command",
                "Expand a custom slash-command prompt template. This does not execute shell commands or bypass approvals.",
                RiskLevel.READ,
                """{"type":"object","properties":{"name":{"type":"string"},"arguments":{"type":"string"}},"required":["name"]}"""
            )
        ) { args, _ ->
            val name = args["name"]?.jsonPrimitive?.content.orEmpty()
            val arguments = args["arguments"]?.jsonPrimitive?.content.orEmpty()
            ToolResult(runCommand(name, arguments).take(12_000))
        })
    }

    private fun frontMatter(content: String): Pair<Map<String, String>, String> {
        val lines = content.lines()
        if (lines.firstOrNull()?.trim() != "---") return emptyMap<String, String>() to content
        val end = (1 until lines.size).firstOrNull { lines[it].trim() == "---" } ?: return emptyMap<String, String>() to content
        val map = linkedMapOf<String, String>()
        lines.subList(1, end).forEach { line ->
            val split = line.indexOf(':')
            if (split > 0) {
                val key = line.substring(0, split).trim()
                val value = line.substring(split + 1).trim().trim('"', '\'')
                map[key] = value
            }
        }
        return map to lines.drop(end + 1).joinToString("\n")
    }
}
