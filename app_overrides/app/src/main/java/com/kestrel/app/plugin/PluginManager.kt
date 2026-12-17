package com.kestrel.app.plugin

import android.content.Context
import com.kestrel.app.data.NoteDao
import com.kestrel.app.tools.ToolRegistry

data class PluginSummary(
    val id: String,
    val name: String,
    val version: String,
    val enabled: Boolean,
    val tools: List<PluginToolInfo>
)

/** Built-in plugin manager. Local-file installation can register additional implementations later. */
class PluginManager(context: Context, noteDao: NoteDao) {
    private val prefs = context.getSharedPreferences("kestrel_plugin_settings", Context.MODE_PRIVATE)
    private val plugins: Map<String, HarnessPlugin> = mapOf(
        "notes" to NotesPlugin(noteDao)
    )

    fun summaries(): List<PluginSummary> = plugins.values.map { plugin ->
        PluginSummary(
            id = plugin.id,
            name = plugin.name,
            version = plugin.version,
            enabled = prefs.getBoolean("enabled_${plugin.id}", true),
            tools = plugin.tools()
        )
    }

    fun setEnabled(id: String, enabled: Boolean) {
        require(plugins.containsKey(id)) { "Unknown plugin '$id'." }
        prefs.edit().putBoolean("enabled_$id", enabled).apply()
    }

    fun registerEnabled(registry: ToolRegistry): List<PluginSummary> {
        val loaded = mutableListOf<PluginSummary>()
        plugins.values.forEach { plugin ->
            if (prefs.getBoolean("enabled_${plugin.id}", true)) {
                plugin.register(registry)
                loaded += PluginSummary(plugin.id, plugin.name, plugin.version, true, plugin.tools())
            }
        }
        return loaded
    }
}
