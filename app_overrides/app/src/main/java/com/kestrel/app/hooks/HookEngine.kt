package com.kestrel.app.hooks

import com.kestrel.app.data.GenericDao
import com.kestrel.app.data.HookEntity
import java.util.UUID

data class HookEvaluation(
    val blocked: Boolean = false,
    val requireApproval: Boolean = false,
    val notifications: List<String> = emptyList()
)

class HookEngine(private val dao: GenericDao) {
    suspend fun add(
        event: String,
        toolPattern: String,
        argumentRegex: String? = null,
        action: String,
        enabled: Boolean = true
    ): HookEntity {
        require(event in setOf("before-tool", "after-tool")) {
            "Hook event must be before-tool or after-tool."
        }
        require(action in setOf("block", "require_approval", "notify")) {
            "Hook action must be block, require_approval or notify."
        }
        require(toolPattern.isNotBlank()) { "Enter a tool name or pattern." }
        argumentRegex?.let { Regex(it) }
        val hook = HookEntity(
            id = UUID.randomUUID().toString(),
            event = event,
            toolPattern = toolPattern,
            argumentRegex = argumentRegex,
            action = action,
            enabled = enabled
        )
        dao.insertHook(hook)
        return hook
    }

    suspend fun all(): List<HookEntity> = dao.hooks()

    suspend fun delete(id: String) = dao.deleteHook(id)

    suspend fun beforeTool(toolName: String, arguments: String): HookEvaluation =
        evaluate("before-tool", toolName, arguments)

    suspend fun afterTool(toolName: String, arguments: String, result: String): HookEvaluation =
        evaluate("after-tool", toolName, "$arguments\n$result")

    private suspend fun evaluate(event: String, toolName: String, arguments: String): HookEvaluation {
        var blocked = false
        var requireApproval = false
        val notifications = mutableListOf<String>()
        dao.hooks().filter { it.enabled && it.event == event }.forEach { hook ->
            if (!matchesTool(hook.toolPattern, toolName)) return@forEach
            val argumentMatch = hook.argumentRegex?.let { pattern ->
                runCatching { Regex(pattern).containsMatchIn(arguments) }.getOrDefault(false)
            } ?: true
            if (!argumentMatch) return@forEach

            when (hook.action) {
                "block" -> blocked = true
                "require_approval" -> requireApproval = true
                "notify" -> notifications += "Hook matched $toolName ($event)."
            }
        }
        return HookEvaluation(blocked, requireApproval, notifications)
    }

    private fun matchesTool(pattern: String, name: String): Boolean {
        if (pattern == name || pattern == "*") return true
        val expression = buildString {
            append("^")
            pattern.forEach { character ->
                when (character) {
                    '*' -> append(".*")
                    '?' -> append(".")
                    else -> append(Regex.escape(character.toString()))
                }
            }
            append("$")
        }
        return runCatching { Regex(expression, RegexOption.IGNORE_CASE).matches(name) }
            .getOrDefault(pattern.equals(name, true))
    }
}
