package com.kestrel.app.memory

import com.kestrel.app.data.MemoryDao
import com.kestrel.app.model.RiskLevel
import com.kestrel.app.model.ToolDefinition
import com.kestrel.app.model.ToolResult
import com.kestrel.app.tools.Tool
import com.kestrel.app.tools.ToolRegistry
import kotlinx.serialization.json.jsonPrimitive

class MemoryTools(private val dao: MemoryDao) {
    private val store = MemoryStore(dao)

    fun register(registry: ToolRegistry) {
        registry.register(Tool(
            ToolDefinition(
                "remember",
                "Save a user-approved stable fact or preference in local memory. Never store passwords, API keys, or one-time codes.",
                RiskLevel.WRITE,
                """{"type":"object","properties":{"scope":{"type":"string","enum":["user","workspace","session"]},"name":{"type":"string"},"type":{"type":"string","enum":["user","feedback","project","reference"]},"description":{"type":"string"},"body":{"type":"string"}},"required":["scope","name","type","description","body"]}"""
            )
        ) { args, _ ->
            val scope = args["scope"]?.jsonPrimitive?.content.orEmpty()
            val name = args["name"]?.jsonPrimitive?.content.orEmpty()
            val type = args["type"]?.jsonPrimitive?.content.orEmpty()
            val description = args["description"]?.jsonPrimitive?.content.orEmpty()
            val body = args["body"]?.jsonPrimitive?.content.orEmpty()
            require(name.isNotBlank() && description.isNotBlank() && body.isNotBlank()) {
                "Memory name, description and content are required."
            }
            require(!looksLikeSecret("$name\n$description\n$body")) {
                "This looks like a password, API key or private key. Kestrel will not save it to memory."
            }
            store.remember(scope, name, type, description, body)
            ToolResult("Saved '$name' to local $scope memory.")
        })

        registry.register(Tool(
            ToolDefinition(
                "search_memory",
                "Search local memory by keyword in names, descriptions and content.",
                RiskLevel.READ,
                """{"type":"object","properties":{"query":{"type":"string"}},"required":["query"]}"""
            )
        ) { args, _ ->
            val query = args["query"]?.jsonPrimitive?.content.orEmpty()
            val results = store.search(query)
            ToolResult(results.take(50).joinToString("\n") {
                "[${it.id}] ${it.scope}/${it.name} (${it.type}): ${it.description}"
            }.ifBlank { "No matching memories." })
        })

        registry.register(Tool(
            ToolDefinition(
                "read_memory",
                "Read the full body of a local memory item by its exact ID or name.",
                RiskLevel.READ,
                """{"type":"object","properties":{"id_or_name":{"type":"string"}},"required":["id_or_name"]}"""
            )
        ) { args, _ ->
            val target = args["id_or_name"]?.jsonPrimitive?.content.orEmpty()
            val matches = store.search(target)
            val item = matches.firstOrNull { it.id == target } ?: matches.firstOrNull { it.name.equals(target, true) }
            if (item == null) ToolResult("No memory item matched '$target'.", true)
            else ToolResult(
                "Name: ${item.name}\nScope: ${item.scope}\nType: ${item.type}\nDescription: ${item.description}\n\n${item.body}"
            )
        })

        registry.register(Tool(
            ToolDefinition(
                "forget",
                "Delete a local memory item by its exact ID or name. Requires user approval.",
                RiskLevel.WRITE,
                """{"type":"object","properties":{"id_or_name":{"type":"string"}},"required":["id_or_name"]}"""
            )
        ) { args, _ ->
            val target = args["id_or_name"]?.jsonPrimitive?.content.orEmpty()
            val matches = store.search(target)
            val item = matches.firstOrNull { it.id == target } ?: matches.firstOrNull { it.name.equals(target, true) }
            if (item == null) ToolResult("No memory item matched '$target'.", true)
            else {
                dao.delete(item.id)
                ToolResult("Deleted local memory '${item.name}'.")
            }
        })
    }

    suspend fun index(): String = store.renderIndex(store.search("").take(200))

    private fun looksLikeSecret(value: String): Boolean =
        Regex("""(?i)(sk-[A-Za-z0-9_-]{12,}|gh[pousr]_[A-Za-z0-9]{20,}|-----BEGIN PRIVATE KEY-----|password\s*[:=])""")
            .containsMatchIn(value)
}
