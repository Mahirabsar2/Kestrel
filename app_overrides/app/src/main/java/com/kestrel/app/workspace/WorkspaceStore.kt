package com.kestrel.app.workspace

import android.content.Context
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import java.io.File
import java.util.UUID
import kotlinx.serialization.json.*

data class WorkspaceRecord(
    val id: String,
    val name: String,
    val treeUri: String?,
    val lastOpenedAt: Long,
    val isSandbox: Boolean
)

class WorkspaceStore(private val context: Context) {
    private val prefs = context.getSharedPreferences("kestrel_workspaces", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }
    private val baseDir = File(context.filesDir, "workspaces")

    fun all(): List<WorkspaceRecord> = runCatching {
        val source = prefs.getString("workspaces", "[]").orEmpty()
        val rows = json.parseToJsonElement(source) as? JsonArray ?: return emptyList()
        rows.mapNotNull { row ->
            val item = row as? JsonObject ?: return@mapNotNull null
            WorkspaceRecord(
                id = item["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null,
                name = item["name"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null,
                treeUri = item["treeUri"]?.jsonPrimitive?.contentOrNull,
                lastOpenedAt = item["lastOpenedAt"]?.jsonPrimitive?.longOrNull ?: 0L,
                isSandbox = item["isSandbox"]?.jsonPrimitive?.booleanOrNull ?: false
            )
        }.sortedByDescending { it.lastOpenedAt }
    }.getOrDefault(emptyList())

    fun initialize(): WorkspaceRecord =
        current() ?: createSandbox("My Workspace")

    fun current(): WorkspaceRecord? {
        val id = prefs.getString("current_workspace_id", null) ?: return null
        return all().firstOrNull { it.id == id }
    }

    fun createSandbox(name: String): WorkspaceRecord {
        require(name.isNotBlank()) { "Enter a workspace name." }
        val id = UUID.randomUUID().toString()
        val directory = File(baseDir, id)
        require(directory.mkdirs() || directory.isDirectory) { "Kestrel could not create the workspace folder. Check device storage." }
        val now = System.currentTimeMillis()
        val saved = WorkspaceRecord(id, name.trim(), null, now, true)
        persist(all() + saved)
        prefs.edit().putString("current_workspace_id", id).apply()
        return saved
    }

    fun addFolder(uri: Uri): WorkspaceRecord {
        val flags = android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or
            android.content.Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        try {
            context.contentResolver.takePersistableUriPermission(uri, flags)
        } catch (_: SecurityException) {
            throw IllegalStateException("Android did not grant persistent access to this folder. Reopen it with the system folder picker.")
        }
        val root = DocumentFile.fromTreeUri(context, uri)
            ?: throw IllegalStateException("Android could not open the selected folder. Choose it again.")
        val name = root.name?.takeIf { it.isNotBlank() } ?: "Workspace"
        val now = System.currentTimeMillis()
        val saved = WorkspaceRecord(UUID.randomUUID().toString(), name, uri.toString(), now, false)
        persist(all() + saved)
        prefs.edit().putString("current_workspace_id", saved.id).apply()
        return saved
    }

    fun switchTo(id: String): WorkspaceRecord {
        val found = all().firstOrNull { it.id == id }
            ?: throw IllegalArgumentException("That workspace is no longer available.")
        val opened = found.copy(lastOpenedAt = System.currentTimeMillis())
        persist(all().map { if (it.id == id) opened else it })
        prefs.edit().putString("current_workspace_id", id).apply()
        return opened
    }

    fun sandboxRoot(workspace: WorkspaceRecord = current() ?: initialize()): File? {
        if (!workspace.isSandbox) return null
        return File(baseDir, workspace.id).canonicalFile
    }

    fun documentRoot(workspace: WorkspaceRecord = current() ?: initialize()): DocumentFile? {
        val value = workspace.treeUri ?: return null
        return DocumentFile.fromTreeUri(context, Uri.parse(value))
    }

    fun reconnectRequired(workspace: WorkspaceRecord = current() ?: initialize()): Boolean =
        !workspace.isSandbox && documentRoot(workspace)?.canRead() != true

    private fun persist(records: List<WorkspaceRecord>) {
        val data = JsonArray(records.map { item ->
            buildJsonObject {
                put("id", item.id)
                put("name", item.name)
                item.treeUri?.let { put("treeUri", it) }
                put("lastOpenedAt", item.lastOpenedAt)
                put("isSandbox", item.isSandbox)
            }
        })
        prefs.edit().putString("workspaces", data.toString()).apply()
    }
}
