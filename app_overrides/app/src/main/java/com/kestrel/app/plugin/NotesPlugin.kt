package com.kestrel.app.plugin

import com.kestrel.app.data.NoteDao
import com.kestrel.app.data.NoteEntity
import com.kestrel.app.model.RiskLevel
import com.kestrel.app.model.ToolDefinition
import com.kestrel.app.model.ToolResult
import com.kestrel.app.tools.Tool
import com.kestrel.app.tools.ToolRegistry
import kotlinx.serialization.json.jsonPrimitive
import java.util.UUID

data class PluginToolInfo(val name: String, val description: String, val risk: String)
interface HarnessPlugin {
    val id: String
    val name: String
    val version: String
    fun tools(): List<PluginToolInfo>
    fun register(registry: ToolRegistry)
}

class NotesPlugin(private val dao: NoteDao) : HarnessPlugin {
    override val id = "notes"
    override val name = "Notes"
    override val version = "1.0"

    override fun tools() = listOf(
        PluginToolInfo("save_note", "Save a note on this device.", "WRITE"),
        PluginToolInfo("search_notes", "Search notes by title or body.", "READ"),
        PluginToolInfo("list_notes", "List saved notes.", "READ"),
        PluginToolInfo("delete_note", "Delete a note by its ID.", "WRITE")
    )

    override fun register(registry: ToolRegistry) {
        registry.register(Tool(
            ToolDefinition(
                "save_note",
                "Save a note locally on this device. Requires a title and body.",
                RiskLevel.WRITE,
                """{"type":"object","properties":{"title":{"type":"string"},"body":{"type":"string"}},"required":["title","body"]}"""
            )
        ) { args, _ ->
            val title = args["title"]?.jsonPrimitive?.content.orEmpty()
            val body = args["body"]?.jsonPrimitive?.content.orEmpty()
            if (title.isBlank() || body.isBlank()) ToolResult("A title and body are required.", true)
            else {
                save(title, body)
                ToolResult("Saved local note '$title'.")
            }
        })

        registry.register(Tool(
            ToolDefinition(
                "search_notes",
                "Search local notes by a text query.",
                RiskLevel.READ,
                """{"type":"object","properties":{"query":{"type":"string"}},"required":["query"]}"""
            )
        ) { args, _ ->
            val query = args["query"]?.jsonPrimitive?.content.orEmpty()
            val rows = search(query)
            ToolResult(rows.joinToString("\n") { "[${it.id}] ${it.title}: ${it.body.take(500)}" }.ifBlank { "No matching notes." })
        })

        registry.register(Tool(
            ToolDefinition("list_notes", "List all locally saved notes.", RiskLevel.READ)
        ) { _, _ ->
            val rows = dao.search("")
            ToolResult(rows.joinToString("\n") { "[${it.id}] ${it.title}" }.ifBlank { "No notes have been saved." })
        })

        registry.register(Tool(
            ToolDefinition(
                "delete_note",
                "Delete a local note by its ID.",
                RiskLevel.WRITE,
                """{"type":"object","properties":{"id":{"type":"string"}},"required":["id"]}"""
            )
        ) { args, _ ->
            val id = args["id"]?.jsonPrimitive?.content.orEmpty()
            if (id.isBlank()) ToolResult("A note ID is required.", true)
            else {
                dao.delete(id)
                ToolResult("Deleted note $id if it existed.")
            }
        })
    }

    suspend fun save(title: String, body: String) {
        val now = System.currentTimeMillis()
        dao.upsert(NoteEntity(UUID.randomUUID().toString(), title, body, now, now))
    }

    suspend fun search(query: String) = dao.search(query)
}
