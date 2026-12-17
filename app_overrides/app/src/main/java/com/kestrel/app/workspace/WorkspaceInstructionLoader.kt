package com.kestrel.app.workspace

import android.content.Context
import java.io.File

data class LoadedInstruction(
    val path: String,
    val scope: String,
    val tokenCount: Int,
    val content: String
)

data class InstructionLoadResult(
    val instructions: String,
    val activeFiles: List<LoadedInstruction>,
    val warnings: List<String>,
    val tokenCount: Int
)

class WorkspaceInstructionLoader(
    context: Context,
    private val workspace: WorkspaceRecord,
    private val access: WorkspaceFileAccess = WorkspaceFileAccess(context, workspace)
) {
    private val globalFile = File(context.filesDir, "global-instructions.md")
    private val recognizedRoot = setOf(
        "CLAUDE.md", "CLAUDE.local.md", "AGENTS.md", "KESTREL.md", "HARNESS.md", "GEMINI.md",
        ".cursorrules", ".windsurfrules", ".clinerules", "CONVENTIONS.md",
        ".github/copilot-instructions.md"
    )
    private val secretPattern = Regex(
        "(?i)(sk-[A-Za-z0-9_-]{12,}|gh[pousr]_[A-Za-z0-9]{20,}|-----BEGIN PRIVATE KEY-----)"
    )
    private val pathPattern = Regex("""[A-Za-z0-9_.-]+(?:/[A-Za-z0-9_.-]+)+""")

    fun load(userPrompt: String, sessionOverride: String = ""): InstructionLoadResult {
        val warnings = mutableListOf<String>()
        val active = mutableListOf<LoadedInstruction>()

        if (globalFile.isFile) {
            val loaded = runCatching { loadImports(globalFile.readText(), null, 0, linkedSetOf(), warnings) }
                .getOrElse {
                    warnings += "Global instructions could not be loaded: ${it.message ?: "read failed"}"
                    ""
                }
            if (loaded.isNotBlank()) active += LoadedInstruction(
                "global-instructions.md", "global", loaded.length / 4, loaded
            )
        }

        val allFiles = runCatching { access.walk().filter { !it.isDirectory }.map { it.path }.toList() }
            .getOrElse {
                warnings += "Workspace instruction discovery failed: ${it.message ?: "workspace unavailable"}"
                emptyList()
            }

        val candidates = allFiles.filter { path ->
            val name = path.substringAfterLast('/')
            name in recognizedRoot ||
                (name == "copilot-instructions.md" && path.startsWith(".github/")) ||
                (name.endsWith(".mdc") && path.startsWith(".cursor/rules/")) ||
                path.startsWith(".kestrel/instructions/") && name.endsWith(".md")
        }.sorted()

        val referencedPaths = pathPattern.findAll(userPrompt).map { it.value }.toSet()
        val candidateFiles = candidates.mapNotNull { path ->
            val content = runCatching { access.readFile(path) }.getOrElse {
                warnings += "Instruction file '$path' could not be read: ${it.message ?: "read failed"}"
                return@mapNotNull null
            }
            val isNested = path.contains('/')
            val parent = path.substringBeforeLast('/', "")
            val isMdc = path.endsWith(".mdc")
            val parsed = parseFrontMatter(content)
            val always = parsed.metadata["alwaysApply"]?.equals("true", true) == true
            val description = parsed.metadata["description"].orEmpty()
            val globs = parsed.globs
            val fileMatch = referencedPaths.any { referenced ->
                globs.any { glob -> globMatches(glob, referenced) }
            }
            val mentioned = description.isNotBlank() && userPrompt.contains(description, ignoreCase = true)
            val nestedActive = !isNested || referencedPaths.any { it.startsWith("$parent/") } ||
                userPrompt.contains(parent, ignoreCase = true)
            val ruleActive = !isMdc || always || fileMatch || mentioned
            if (!nestedActive || !ruleActive) return@mapNotNull null
            val expanded = runCatching {
                loadImports(parsed.body, path, 0, linkedSetOf(path), warnings)
            }.getOrElse {
                warnings += "Instruction imports in '$path' could not be resolved: ${it.message ?: "import failed"}"
                parsed.body
            }
            val scope = if (isNested) "nested:$parent" else "workspace"
            LoadedInstruction(path, scope, expanded.length / 4, expanded)
        }
        active += candidateFiles

        if (sessionOverride.isNotBlank()) {
            active += LoadedInstruction("session override", "session", sessionOverride.length / 4, sessionOverride)
        }

        val totalTokens = active.sumOf { it.tokenCount }
        if (totalTokens > DEFAULT_BUDGET) {
            val largest = active.maxByOrNull { it.tokenCount }
            warnings += "Active instructions use about $totalTokens tokens, above the $DEFAULT_BUDGET-token budget. Review or disable the largest file: ${largest?.path ?: "unknown"}."
        }

        active.forEach { file ->
            val match = secretPattern.find(file.content) ?: return@forEach
            val line = file.content.take(match.range.first).count { it == '\n' } + 1
            warnings += "Possible secret in ${file.path} at line $line. Value masked; move it to encrypted settings."
        }

        val paragraphs = mutableMapOf<String, String>()
        active.forEach { file ->
            file.content.split(Regex("""\n\s*\n""")).map { it.trim() }.filter { it.length >= 40 }.forEach { paragraph ->
                val previous = paragraphs.putIfAbsent(paragraph, file.path)
                if (previous != null && previous != file.path) {
                    warnings += "Similar instruction text appears in $previous and ${file.path}; review which rule should take precedence."
                }
            }
        }

        val text = active.joinToString("\n\n") { item ->
            "[${item.scope}: ${item.path}]\n${item.content}"
        }
        return InstructionLoadResult(text, active, warnings.distinct(), totalTokens)
    }

    private fun loadImports(
        content: String,
        currentPath: String?,
        depth: Int,
        seen: MutableSet<String>,
        warnings: MutableList<String>
    ): String {
        if (depth > MAX_IMPORT_DEPTH) {
            warnings += "Instruction import depth exceeded $MAX_IMPORT_DEPTH near ${currentPath ?: "global instructions"}."
            return content
        }
        val pattern = Regex("""(?m)^\s*@([\w./-]+\.md)\s*$""")
        return pattern.replace(content) { match ->
            val requested = match.groupValues[1]
            val parent = currentPath?.substringBeforeLast('/', "")?.takeIf { it.isNotBlank() }
            val joined = if (parent == null) requested else "$parent/$requested"
            val safe = runCatching { access.safeRelativePath(joined) }.getOrElse {
                warnings += "Blocked instruction import from ${currentPath ?: "global instructions"} to '$requested': path leaves the workspace."
                return@replace "[Blocked import: $requested]"
            }
            if (!seen.add(safe)) {
                warnings += "Instruction import cycle detected at '$safe'."
                return@replace "[Import cycle: $safe]"
            }
            val imported = runCatching { access.readFile(safe) }.getOrElse {
                warnings += "Instruction import '$safe' was not found or could not be read."
                return@replace "[Missing import: $safe]"
            }
            val expanded = loadImports(imported, safe, depth + 1, seen, warnings)
            seen.remove(safe)
            "[Imported $safe]\n$expanded\n[End import $safe]"
        }
    }

    private data class ParsedFrontMatter(
        val metadata: Map<String, String>,
        val globs: List<String>,
        val body: String
    )

    private fun parseFrontMatter(content: String): ParsedFrontMatter {
        val lines = content.lines()
        if (lines.firstOrNull()?.trim() != "---") return ParsedFrontMatter(emptyMap(), emptyList(), content)
        val end = (1 until lines.size).firstOrNull { lines[it].trim() == "---" }
            ?: return ParsedFrontMatter(emptyMap(), emptyList(), content)
        val metadata = linkedMapOf<String, String>()
        val globs = mutableListOf<String>()
        var activeKey = ""
        lines.subList(1, end).forEach { line ->
            val trimmed = line.trim()
            if (trimmed.startsWith("-")) {
                val value = trimmed.removePrefix("-").trim().trim('"', '\'')
                if (activeKey == "globs" && value.isNotBlank()) globs += value
            } else {
                val split = trimmed.indexOf(':')
                if (split > 0) {
                    val key = trimmed.substring(0, split).trim()
                    val value = trimmed.substring(split + 1).trim().trim('"', '\'')
                    activeKey = key
                    if (key == "globs") {
                        if (value.isNotBlank() && value != "[]") {
                            globs += value.trim('[', ']').split(',').map { it.trim().trim('"', '\'') }.filter { it.isNotBlank() }
                        }
                    } else metadata[key] = value
                }
            }
        }
        return ParsedFrontMatter(metadata, globs, lines.drop(end + 1).joinToString("\n"))
    }

    private fun globMatches(glob: String, path: String): Boolean {
        val regex = glob.trim().replace(".", "\\.").replace("**", ".*").replace("*", "[^/]*").replace("?", ".")
        return runCatching { Regex("^$regex$", RegexOption.IGNORE_CASE).matches(path) }.getOrDefault(false)
    }

    companion object {
        const val DEFAULT_BUDGET = 6000
        const val MAX_IMPORT_DEPTH = 5
    }
}
