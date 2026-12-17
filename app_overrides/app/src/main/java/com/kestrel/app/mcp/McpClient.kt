package com.kestrel.app.mcp

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.ConnectException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import javax.net.ssl.SSLHandshakeException

data class McpServerConfig(
    val name: String,
    val url: String,
    val authHeader: String? = null,
    val authHeaderName: String = "Authorization",
    val enabled: Boolean = true,
    val allowInsecureLocal: Boolean = false
)

data class McpToolDescriptor(
    val name: String,
    val description: String,
    val inputSchema: JsonObject,
    val serverName: String,
    val risk: String = "EXTERNAL"
)

class McpException(message: String, cause: Throwable? = null) : Exception(message, cause)

/**
 * MCP Streamable HTTP client with SSE response support.
 * Credentials are passed in from the encrypted settings store and are never included in errors.
 */
class McpClient(
    private val connectTimeoutSeconds: Long = 15,
    private val readTimeoutSeconds: Long = 60,
    private val callTimeoutSeconds: Long = 120
) {
    private val ids = AtomicLong(1)
    private val sessions = ConcurrentHashMap<String, String>()
    private val client = OkHttpClient.Builder()
        .connectTimeout(connectTimeoutSeconds, TimeUnit.SECONDS)
        .readTimeout(readTimeoutSeconds, TimeUnit.SECONDS)
        .callTimeout(callTimeoutSeconds, TimeUnit.SECONDS)
        .build()
    private val mediaType = "application/json".toMediaType()

    suspend fun initialize(config: McpServerConfig): JsonObject =
        request(config, "initialize", buildJsonObject {
            put("protocolVersion", "2024-11-05")
            put("capabilities", buildJsonObject { })
            put("clientInfo", buildJsonObject {
                put("name", "Kestrel")
                put("version", "0.1.0")
            })
        }).also {
            notify(config, "notifications/initialized")
        }

    suspend fun listTools(config: McpServerConfig): JsonArray =
        request(config, "tools/list", buildJsonObject { })["tools"] as? JsonArray ?: JsonArray(emptyList())

    suspend fun listAllTools(config: McpServerConfig, maxPages: Int = 20): JsonArray {
        val all = mutableListOf<JsonElement>()
        var cursor: String? = null
        repeat(maxPages.coerceIn(1, 100)) {
            val params = buildJsonObject { if (cursor != null) put("cursor", cursor!!) }
            val result = request(config, "tools/list", params)
            (result["tools"] as? JsonArray)?.let { all.addAll(it) }
            cursor = result["nextCursor"]?.jsonPrimitive?.contentOrNull
            if (cursor.isNullOrBlank()) return JsonArray(all)
        }
        throw McpException("The MCP server returned too many tool pages. Check the server configuration.")
    }

    suspend fun callTool(config: McpServerConfig, name: String, arguments: JsonObject): JsonObject =
        request(config, "tools/call", buildJsonObject {
            put("name", name)
            put("arguments", arguments)
        })

    suspend fun listResources(config: McpServerConfig): JsonArray =
        request(config, "resources/list", buildJsonObject { })["resources"] as? JsonArray ?: JsonArray(emptyList())

    suspend fun readResource(config: McpServerConfig, uri: String): JsonObject =
        request(config, "resources/read", buildJsonObject { put("uri", uri) })

    suspend fun listPrompts(config: McpServerConfig): JsonArray =
        request(config, "prompts/list", buildJsonObject { })["prompts"] as? JsonArray ?: JsonArray(emptyList())

    suspend fun getPrompt(config: McpServerConfig, name: String, arguments: JsonObject = JsonObject(emptyMap())): JsonObject =
        request(config, "prompts/get", buildJsonObject {
            put("name", name)
            put("arguments", arguments)
        })

    private suspend fun request(
        config: McpServerConfig,
        method: String,
        params: JsonObject
    ): JsonObject = withContext(Dispatchers.IO) {
        ensureConfigured(config)
        val id = ids.getAndIncrement()
        val requestJson = buildJsonObject {
            put("jsonrpc", "2.0")
            put("id", id)
            put("method", method)
            put("params", params)
        }.toString()
        try {
            val builder = Request.Builder()
                .url(config.url)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json, text/event-stream")
                .header("User-Agent", "Kestrel/0.1.0 (Android)")
                .header("MCP-Protocol-Version", "2024-11-05")
                .post(requestJson.toRequestBody(mediaType))
            sessions[config.url]?.let { builder.header("Mcp-Session-Id", it) }
            config.authHeader?.takeIf { it.isNotBlank() }?.let {
                builder.header(config.authHeaderName, it)
            }
            client.newCall(builder.build()).execute().use { response ->
                response.header("Mcp-Session-Id")?.takeIf { it.isNotBlank() }?.let { sessions[config.url] = it }
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val detail = when (response.code) {
                        401 -> "The MCP server rejected its authentication header. Re-enter the token in encrypted settings."
                        403 -> "The MCP server denied access. Check the account permissions."
                        404 -> "The MCP endpoint was not found. Check the server URL and path."
                        429 -> "The MCP server is rate-limiting requests. Wait and retry."
                        in 500..599 -> "The MCP server had a server-side problem. Retry later."
                        else -> "The MCP server returned HTTP ${response.code}. Check its URL and configuration."
                    }
                    throw McpException(detail)
                }
                val responseObject = parseResponse(body, response.header("Content-Type"), id)
                responseObject["error"]?.let { error ->
                    val message = (error as? JsonObject)?.get("message")?.jsonPrimitive?.contentOrNull
                    throw McpException(message ?: "The MCP server reported a JSON-RPC error.")
                }
                responseObject["result"] as? JsonObject
                    ?: throw McpException("The MCP server response did not contain a result object.")
            }
        } catch (e: McpException) {
            throw e
        } catch (e: UnknownHostException) {
            throw McpException("The MCP server host could not be found. Check the server URL and network.", e)
        } catch (e: ConnectException) {
            throw McpException("The MCP server refused the connection. Check that the server is running.", e)
        } catch (e: SSLHandshakeException) {
            throw McpException("The MCP server certificate could not be verified. Check its HTTPS certificate.", e)
        } catch (e: java.net.SocketTimeoutException) {
            throw McpException("The MCP server took too long to respond. Raise the timeout or retry.", e)
        } catch (e: IOException) {
            throw McpException("Kestrel could not reach the MCP server. Check the network and endpoint.", e)
        } catch (e: Exception) {
            throw McpException("The MCP response could not be read. Check that the server implements Streamable HTTP or SSE.", e)
        }
    }

    private fun parseResponse(body: String, contentType: String?, expectedId: Long): JsonObject {
        if (body.isBlank()) throw McpException("The MCP server returned an empty response.")
        val eventStream = contentType?.contains("text/event-stream", ignoreCase = true) == true
        val payloads = if (eventStream) {
            body.lineSequence()
                .map { it.trimStart() }
                .filter { it.startsWith("data:") }
                .map { it.removePrefix("data:").trimStart() }
                .filter { it.isNotBlank() && it != "[DONE]" }
                .mapNotNull { runCatching { Json.parseToJsonElement(it).jsonObject }.getOrNull() }
                .toList()
        } else {
            listOf(runCatching { Json.parseToJsonElement(body).jsonObject }
                .getOrElse { throw McpException("The MCP server returned invalid JSON. Check its endpoint and response format.") })
        }
        return payloads.firstOrNull { it["id"]?.jsonPrimitive?.longOrNull == expectedId }
            ?: payloads.lastOrNull()
            ?: throw McpException("The MCP server did not send a JSON-RPC response for the request.")
    }

    private suspend fun notify(config: McpServerConfig, method: String) = withContext(Dispatchers.IO) {
        ensureConfigured(config)
        val requestJson = buildJsonObject {
            put("jsonrpc", "2.0")
            put("method", method)
        }.toString()
        try {
            val builder = Request.Builder()
                .url(config.url)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json, text/event-stream")
                .header("User-Agent", "Kestrel/0.1.0 (Android)")
                .header("MCP-Protocol-Version", "2024-11-05")
                .post(requestJson.toRequestBody(mediaType))
            sessions[config.url]?.let { builder.header("Mcp-Session-Id", it) }
            config.authHeader?.takeIf { it.isNotBlank() }?.let { builder.header(config.authHeaderName, it) }
            client.newCall(builder.build()).execute().use { response ->
                if (!response.isSuccessful && response.code != 202) {
                    throw McpException("The MCP server did not accept the initialization notification. Check server compatibility.")
                }
            }
        } catch (e: McpException) {
            throw e
        } catch (e: Exception) {
            throw McpException("Kestrel could not finish MCP initialization. Check the server connection.", e)
        }
    }

    private fun ensureConfigured(config: McpServerConfig) {
        require(config.enabled) { "This MCP server is disabled in Kestrel settings." }
        require(config.name.isNotBlank()) { "Enter a name for this MCP server." }
        val uri = runCatching { java.net.URI(config.url) }.getOrNull()
        val host = uri?.host?.lowercase()
        val secure = uri?.scheme.equals("https", ignoreCase = true) && !host.isNullOrBlank()
        require(secure || (config.allowInsecureLocal && isLocalHttp(uri))) {
            "Use HTTPS for MCP servers. To use HTTP on a trusted local endpoint, enable the explicit local HTTP option."
        }
    }

    private fun isLocalHttp(uri: java.net.URI?): Boolean {
        if (uri == null || !uri.scheme.equals("http", ignoreCase = true) || uri.userInfo != null) return false
        val host = uri.host?.lowercase() ?: return false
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
