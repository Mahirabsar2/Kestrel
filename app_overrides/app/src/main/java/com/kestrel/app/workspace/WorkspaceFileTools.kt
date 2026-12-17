package com.kestrel.app.workspace

import android.content.Context
import com.kestrel.app.checkpoints.CheckpointStore
import com.kestrel.app.data.CheckpointDao
import com.kestrel.app.model.RiskLevel
import com.kestrel.app.model.ToolDefinition
import com.kestrel.app.model.ToolResult
import com.kestrel.app.tools.Tool
import com.kestrel.app.tools.ToolRegistry
import kotlinx.serialization.json.jsonPrimitive

class WorkspaceFileTools(
    context: Context,
    workspace: WorkspaceRecord,
    checkpointDao: CheckpointDao
) {
    private val access = WorkspaceFileAccess(context, workspace)
    private val checkpoints = CheckpointStore(checkpointDao)

    fun register(registry: ToolRegistry) {
        registry.register(Tool(
            ToolDefinition(
                "list_dir",
                "List files and folders inside the selected workspace. Paths are relative to the workspace root.",
                RiskLevel.READ,
                """{"type":"object","properties":{"path":{"type":"string","description":"Relative folder path; empty means workspace root."}}}"""
            )
        ) { args, _ ->
            val path = args["path"]?.jsonPrimitive?.content.orEmpty()
            val entries = access.listDir(path)
            ToolResult(entries.joinToString("\n") { entry ->
                val kind = if (entry.isDirectory) "DIR" else "FILE"
                "$kind  ${entry.path}  ${entry.size} bytes"
            }.ifBlank { "This folder is empty." })
        })

        registry.register(Tool(
            ToolDefinition(
                "read_file",
                "Read a UTF-8 text file inside the selected workspace. Binary and oversized files are rejected.",
                RiskLevel.READ,
                """{"type":"object","properties":{"path":{"type":"string"}},"required":["path"]}"""
            )
        ) { args, _ ->
            val path = args["path"]?.jsonPrimitive?.content.orEmpty()
            ToolResult(access.readFile(path).take(12_000))
        })

        registry.register(Tool(
            ToolDefinition(
                "write_file",
                "Create or replace a UTF-8 text file inside the selected workspace. Requires user approval.",
                RiskLevel.WRITE,
                """{"type":"object","properties":{"path":{"type":"string"},"content":{"type":"string"}},"required":["path","content"]}"""
            )
        ) { args, toolContext ->
            val path = args["path"]?.jsonPrimitive?.content.orEmpty()
            val body = args["content"]?.jsonPrimitive?.content.orEmpty()
            val previous = runCatching { access.readFile(path) }.getOrNull()
            checkpoints.save(
                toolContext.sessionId,
                path,
                previous ?: CheckpointStore.NEW_FILE_MARKER
            )
            access.writeFile(path, body)
            ToolResult("Wrote ${body.length} characters to $path. A checkpoint was saved before the change.")
        })

        registry.register(Tool(
            ToolDefinition(
                "edit_file",
                "Replace one unique exact text range in a workspace file. Requires user approval.",
                RiskLevel.WRITE,
                """{"type":"object","properties":{"path":{"type":"string"},"old_text":{"type":"string"},"new_text":{"type":"string"}},"required":["path","old_text","new_text"]}"""
            )
        ) { args, toolContext ->
            val path = args["path"]?.jsonPrimitive?.content.orEmpty()
            val oldText = args["old_text"]?.jsonPrimitive?.content.orEmpty()
            val newText = args["new_text"]?.jsonPrimitive?.content.orEmpty()
            val previous = access.readFile(path)
            checkpoints.save(toolContext.sessionId, path, previous)
            access.editFile(path, oldText, newText)
            ToolResult("Updated the unique matching text in $path. A checkpoint was saved before the change.")
        })

        registry.register(Tool(
            ToolDefinition(
                "glob",
                "Find workspace files matching a glob such as '**/*.kt' or 'README*'.",
                RiskLevel.READ,
                """{"type":"object","properties":{"pattern":{"type":"string"},"base_path":{"type":"string"}},"required":["pattern"]}"""
            )
        ) { args, _ ->
            val pattern = args["pattern"]?.jsonPrimitive?.content.orEmpty()
            val base = args["base_path"]?.jsonPrimitive?.content.orEmpty()
            ToolResult(access.glob(pattern, base).joinToString("\n").ifBlank { "No matching files." })
        })

        registry.register(Tool(
            ToolDefinition(
                "grep",
                "Search UTF-8 workspace files for a literal text string and return file and line numbers.",
                RiskLevel.READ,
                """{"type":"object","properties":{"query":{"type":"string"},"base_path":{"type":"string"}},"required":["query"]}"""
            )
        ) { args, _ ->
            val query = args["query"]?.jsonPrimitive?.content.orEmpty()
            val base = args["base_path"]?.jsonPrimitive?.content.orEmpty()
            ToolResult(access.grep(query, base).joinToString("\n").ifBlank { "No matches found." })
        })

        registry.register(Tool(
            ToolDefinition(
                "file_info",
                "Get size, modification time and SHA-256 hash for a workspace file.",
                RiskLevel.READ,
                """{"type":"object","properties":{"path":{"type":"string"}},"required":["path"]}"""
            )
        ) { args, _ ->
            val path = args["path"]?.jsonPrimitive?.content.orEmpty()
            val info = access.fileInfo(path)
            val hash = if (info.isDirectory) "directory" else access.sha256(path)
            ToolResult("Path: ${info.path}\nType: ${if (info.isDirectory) "folder" else "file"}\nSize: ${info.size} bytes\nModified: ${info.modifiedAt}\nSHA-256: $hash")
        })

        registry.register(Tool(
            ToolDefinition(
                "undo_checkpoint",
                "Restore the previous contents of the latest checkpointed workspace file in this session. Requires user approval.",
                RiskLevel.WRITE,
                """{"type":"object","properties":{"checkpoint_id":{"type":"string","description":"Optional exact checkpoint ID. Defaults to the latest checkpoint."}}}"""
            )
        ) { args, context ->
            val selectedId = args["checkpoint_id"]?.jsonPrimitive?.content
            val checkpoint = if (selectedId.isNullOrBlank()) checkpoints.latest(context.sessionId)
                else checkpoints.all(context.sessionId).firstOrNull { it.id == selectedId }
            if (checkpoint == null) {
                ToolResult("No checkpoint was found for this session.", true)
            } else {
                if (checkpoint.previousContent == CheckpointStore.NEW_FILE_MARKER) {
                    access.deleteFile(checkpoint.path)
                } else {
                    access.writeFile(checkpoint.path, checkpoint.previousContent)
                }
                checkpoints.remove(checkpoint.id)
                ToolResult("Restored ${checkpoint.path} to its previous contents.")
            }
        })

        registry.register(Tool(
            ToolDefinition(
                "list_instruction_files",
                "List recognized instruction files in the workspace, including CLAUDE.md, AGENTS.md, KESTREL.md, GEMINI.md and .mdc rules.",
                RiskLevel.READ
            )
        ) { _, _ ->
            val recognized = setOf(
                "CLAUDE.md", "CLAUDE.local.md", "AGENTS.md", "KESTREL.md", "HARNESS.md",
                "GEMINI.md", ".cursorrules", ".windsurfrules", ".clinerules", "CONVENTIONS.md",
                "copilot-instructions.md"
            )
            val files = access.walk().filter { !it.isDirectory && (
                it.name in recognized ||
                    (it.name.endsWith(".mdc") && it.path.contains(".cursor/rules/")) ||
                    it.path.startsWith(".kestrel/instructions/") ||
                    it.path.startsWith(".github/") && it.name == "copilot-instructions.md"
                )
            }.map { it.path }
            ToolResult(files.joinToString("\n").ifBlank { "No recognized instruction files found." })
        })

        registry.register(Tool(
            ToolDefinition(
                "read_instruction_file",
                "Read an instruction file in the current workspace. Use only a path returned by list_instruction_files.",
                RiskLevel.READ,
                """{"type":"object","properties":{"path":{"type":"string"}},"required":["path"]}"""
            )
        ) { args, _ ->
            val path = args["path"]?.jsonPrimitive?.content.orEmpty()
            ToolResult(access.readFile(path).take(12_000))
        })

        registry.register(Tool(
            ToolDefinition(
                "create_instruction_file",
                "Create a starter CLAUDE.md, AGENTS.md or KESTREL.md instruction file. Requires user approval and does not overwrite existing files.",
                RiskLevel.WRITE,
                """{"type":"object","properties":{"path":{"type":"string"},"template":{"type":"string","enum":["AGENTS.md","CLAUDE.md","KESTREL.md"]}},"required":["path","template"]}"""
            )
        ) { args, _ ->
            val path = args["path"]?.jsonPrimitive?.content.orEmpty()
            val template = args["template"]?.jsonPrimitive?.content.orEmpty()
            val body = when (template) {
                "AGENTS.md" -> "# Agent instructions\n\n## Project overview\nDescribe this workspace and its conventions.\n\n## Build and test\nAdd the commands used to build and test this project.\n\n## Guidance\n- Read files before editing them.\n- Keep changes focused and explain important decisions.\n"
                "CLAUDE.md" -> "# Claude instructions\n\n## Project context\nDescribe this project.\n\n## Commands\nList build, test, and formatting commands.\n\n## Conventions\nDescribe coding and review conventions.\n"
                "KESTREL.md" -> "# Kestrel instructions\n\n## Workspace\nDescribe this project.\n\n## Rules\n- Keep file operations inside this workspace.\n- Ask before destructive or external actions.\n"
                else -> throw IllegalArgumentException("Choose AGENTS.md, CLAUDE.md or KESTREL.md as the template.")
            }
            require(runCatching { access.readFile(path) }.isFailure) { "The file already exists. Read it before editing." }
            access.writeFile(path, body)
            ToolResult("Created $path from the $template template.")
        })

        registry.register(Tool(
            ToolDefinition(
                "check_workspace_files",
                "Check recognized instruction files for empty content, instruction budget, and possible exposed secrets. Reports paths and line numbers only.",
                RiskLevel.READ
            )
        ) { _, _ ->
            val warnings = mutableListOf<String>()
            val recognized = setOf("CLAUDE.md", "CLAUDE.local.md", "AGENTS.md", "KESTREL.md", "HARNESS.md", "GEMINI.md", ".cursorrules", ".windsurfrules", ".clinerules", "CONVENTIONS.md")
            access.walk().filter { !it.isDirectory && (it.name in recognized || it.name.endsWith(".mdc")) }.forEach { file ->
                val text = runCatching { access.readFile(file.path) }.getOrNull() ?: return@forEach
                if (text.isBlank()) warnings += "WARNING ${file.path}: file is empty."
                if (text.length / 4 > 6000) warnings += "WARNING ${file.path}: file exceeds the 6,000-token instruction budget."
                val secret = Regex("(?i)(sk-[A-Za-z0-9_-]{12,}|gh[pousr]_[A-Za-z0-9]{20,}|-----BEGIN PRIVATE KEY-----)").find(text)
                if (secret != null) {
                    val line = text.take(secret.range.first).count { it == '\n' } + 1
                    warnings += "ERROR ${file.path}: possible secret at line $line; value masked."
                }
            }
            ToolResult(warnings.joinToString("\n").ifBlank { "Workspace instruction-file checks passed." })
        })
    }
}
