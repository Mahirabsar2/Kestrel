package com.kestrel.app.mcp

import android.content.Context
import com.kestrel.app.model.RiskLevel
import com.kestrel.app.model.ToolContext
import com.kestrel.app.model.ToolDefinition
import com.kestrel.app.model.ToolResult
import com.kestrel.app.security.SecretsStore
import com.kestrel.app.tools.Tool
import com.kestrel.app.tools.ToolRegistry
import kotlinx.serialization.json.*
import java.util.UUID

data class SavedMcpServer(
    val id: String,
    val name: String,
    val url: String,
    val authHeaderName: String = "Authorization",
    val enabled: Boolean = true,
    val allowInsecureLocal: Boolean = false
)

data class McpLoadIssue(val serverName: String, val message: String)

class McpServerRegistry(context: Context, private val client: McpClient = McpClient()) {
    private val prefs = context.getSharedPreferences("kestrel_mcp_settings", Context.MODE_PRIVATE)
    private val secrets = SecretsStore(context)
    private val json = Json { ignoreUnknownKeys = true }

    fun all(): List<SavedMcpServer> = runCatching {
        val rows = json.parseToJsonElement(prefs.getString("servers", "[]").orEmpty()) as? JsonArray
            ?: return emptyList()
        rows.mapNotNull { row ->
            val item = row as? JsonObject ?: return@mapNotNull null
            SavedMcpServer(
                id = item["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null,
                name = item["name"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null,
                url = item["url"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null,
                authHeaderName = item["authHeaderName"]?.jsonPrimitive?.contentOrNull ?: "Authorization",
                enabled = item["enabled"]?.jsonPrimitive?.booleanOrNull ?: true,
                allowInsecureLocal = item["allowInsecureLocal"]?.jsonPrimitive?.booleanOrNull ?: false
            )
        }
    }.getOrDefault(emptyList())

    fun save(
        id: String? = null,
        name: String,
        url: String,
        authHeaderName: String = "Authorization",
        authHeaderValue: String = "",
        enabled: Boolean = true,
        allowInsecureLocal: Boolean = false
    ): SavedMcpServer {
        require(name.isNotBlank()) { "Enter a name for this MCP server." }
        require(isAllowedUrl(url, allowInsecureLocal)) {
            "Use HTTPS for MCP servers. To use HTTP on localhost or a private network, enable the explicit local HTTP option."
        }
        require(authHeaderName.isNotBlank()) { "Enter an authentication header name." }
        val serverId = id ?: UUID.randomUUID().toString()
        val saved = SavedMcpServer(serverId, name.trim(), url.trim(), authHeaderName.trim(), enabled, allowInsecureLocal)
        val updated = all().filterNot { it.id == serverId } + saved
        prefs.edit().putString("servers", JsonArray(updated.map { item ->
            buildJsonObject {
                put("id", item.id)
                put("name", item.name)
                put("url", item.url)
                put("authHeaderName", item.authHeaderName)
                put("enabled", item.enabled)
                put("allowInsecureLocal", item.allowInsecureLocal)
            }
        }).toString()).apply()
        if (authHeaderValue.isNotBlank()) secrets.put(secretKey(serverId), authHeaderValue)
        return saved
    }

    fun setEnabled(id: String, enabled: Boolean) {
        val item = all().firstOrNull { it.id == id } ?: return
        val changed = item.copy(enabled = enabled)
        val updated = all().map { if (it.id == id) changed else it }
        prefs.edit().putString("servers", JsonArray(updated.map { row ->
            buildJsonObject {
                put("id", row.id); put("name", row.name); put("url", row.url)
                put("authHeaderName", row.authHeaderName); put("enabled", row.enabled)
                put("allowInsecureLocal", row.allowInsecureLocal)
            }
        }).toString()).apply()
    }

    fun delete(id: String) {
        secrets.remove(secretKey(id))
        val updated = all().filterNot { it.id == id }
        prefs.edit().putString("servers", JsonArray(updated.map { row ->
            buildJsonObject {
                put("id", row.id); put("name", row.name); put("url", row.url)
                put("authHeaderName", row.authHeaderName); put("enabled", row.enabled)
                put("allowInsecureLocal", row.allowInsecureLocal)
            }
        }).toString()).apply()
    }

    fun config(server: SavedMcpServer): McpServerConfig = McpServerConfig(
        name = server.name,
        url = server.url,
        authHeader = secrets.get(secretKey(server.id)),
        authHeaderName = server.authHeaderName,
        enabled = server.enabled,
        allowInsecureLocal = server.allowInsecureLocal
    )

    fun importConfigJson(source: String): List<String> {
        val root = json.parseToJsonElement(source) as? JsonObject
            ?: throw IllegalArgumentException("MCP config must be a JSON object.")
        val servers = root["mcpServers"] as? JsonObject
            ?: throw IllegalArgumentException("MCP config does not contain an 'mcpServers' object.")
        val imported = mutableListOf<String>()
        servers.forEach { (name, raw) ->
            val item = raw as? JsonObject ?: return@forEach
            val url = item["url"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                ?: return@forEach
            val headers = item["headers"] as? JsonObject
            val headerName = headers?.keys?.firstOrNull() ?: "Authorization"
            val hasHeaderValue = headers?.isNotEmpty() == true
            save(
                name = name,
                url = url,
                authHeaderName = headerName,
                authHeaderValue = "",
                allowInsecureLocal = false
            )
            imported += if (hasHeaderValue) {
                "$name (authentication value not imported; enter it in encrypted settings)"
            } else name
        }
        return imported
    }

    suspend fun test(server: SavedMcpServer): JsonObject = client.initialize(config(server))

    suspend fun registerTools(registry: ToolRegistry): List<McpLoadIssue> {
        val issues = mutableListOf<McpLoadIssue>()
        all().filter { it.enabled }.forEach { server ->
            val serverConfig = config(server)
            try {
                client.initialize(serverConfig)
                val tools = client.listAllTools(serverConfig)
                tools.forEach { raw ->
                    val item = raw as? JsonObject ?: return@forEach
                    val remoteName = item["name"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                        ?: return@forEach
                    val localName = "mcp__${sanitize(server.name)}__${sanitize(remoteName)}"
                    val description = item["description"]?.jsonPrimitive?.contentOrNull
                        ?.takeIf { it.isNotBlank() } ?: "MCP tool $remoteName from ${server.name}."
                    val schema = item["inputSchema"] as? JsonObject ?: buildJsonObject { put("type", "object") }
                    registry.register(
                        Tool(
                            ToolDefinition(
                                name = localName,
                                description = description,
                                risk = RiskLevel.EXTERNAL,
                                parametersJson = schema.toString()
                            )
                        ) { arguments, _ ->
                            val result = client.callTool(serverConfig, remoteName, arguments)
                            val isError = result["isError"]?.jsonPrimitive?.booleanOrNull ?: false
                            val output = (result["content"] as? JsonArray)?.joinToString("\n") { block ->
                                val content = block as? JsonObject
                                content?.get("text")?.jsonPrimitive?.contentOrNull
                                    ?: content?.toString()
                                    ?: block.toString()
                            } ?: result.toString()
                            ToolResult(output.take(12_000), isError)
                        }
                    )
                }
            } catch (error: Exception) {
                issues += McpLoadIssue(
                    server.name,
                    error.message ?: "MCP tools could not be loaded. Check the server URL and authentication."
                )
            }
        }
        return issues
    }

    private fun sanitize(value: String): String =
        value.lowercase().replace(Regex("[^a-z0-9_-]"), "_").trim('_').ifBlank { "server" }

    private fun secretKey(id: String) = "mcp_auth_header_$id"

    private fun isAllowedUrl(value: String, allowInsecureLocal: Boolean): Boolean {
        val uri = runCatching { java.net.URI(value.trim()) }.getOrNull() ?: return false
        val scheme = uri.scheme?.lowercase() ?: return false
        val host = uri.host?.lowercase() ?: return false
        if (uri.userInfo != null) return false
        if (scheme == "https") return true
        if (scheme != "http" || !allowInsecureLocal) return false
        if (host == "localhost") return true
        val octets = host.split('.')
        if (octets.size != 4 || octets.any { it.isEmpty() || it.length > 3 || it.any { c -> !c.isDigit() } }) return false
        val ip = octets.map { it.toIntOrNull()?.takeIf { n -> n in 0..255 } ?: return false }
        return ip[0] == 10 ||
            (ip[0] == 192 && ip[1] == 168) ||
            (ip[0] == 172 && ip[1] in 16..31) ||
            ip[0] == 127
    }

}
